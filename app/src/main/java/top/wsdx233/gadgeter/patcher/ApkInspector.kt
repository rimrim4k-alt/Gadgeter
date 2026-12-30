package top.wsdx233.gadgeter.patcher

import android.content.Context
import android.os.Build
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.util.SmartBuildProfileStore
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Pre-flight inspector and anti-tamper/framework radar for APK / APKS / XAPK / APKM / Split APKs.
 * Reads metadata, ABIs, DEX count, signatures, frameworks, packer hints, feasibility score,
 * and allows browsing concrete classes directly from DEX entries without full unpacking.
 */
object ApkInspector {

    data class InspectionReport(
        val file: File,
        val displayName: String,
        val packageName: String,
        val versionName: String,
        val minSdkVersion: String,
        val targetSdkVersion: String,
        val fileSizeBytes: Long,
        val isBundleArchive: Boolean,
        val splitCount: Int,
        val dexCount: Int,
        val abis: List<String>,
        val signatureSchemes: List<String>,
        val isSignedValid: Boolean,
        val applicationClass: String?,
        val launcherActivities: List<String>,
        val candidateClasses: List<String>,
        val detectedPackerHint: String?,
        val detectedFrameworks: List<String> = emptyList(),
        val feasibilityScore: Int = 85,
        val feasibilityLevel: String = "HIGH",
        val radarNotes: List<String> = emptyList(),
        val compatibilityReport: PreBuildCompatibilityChecker.CompatibilityReport? = null
    )

    data class DexBrowseResult(
        val classes: List<String>,
        val totalScanned: Int,
        val error: String? = null
    )

    private val PACKER_LIB_HINTS = listOf(
        "libjiagu" to "Qihoo 360 Jiagu",
        "libDexHelper" to "Bangcle / SecNeo",
        "libshell" to "Tencent Legu",
        "libtup" to "Tencent MTP",
        "libpairipcore" to "Google Pairip",
        "libnesec" to "NetEase Yidun",
        "libnqshield" to "NQ Shield",
        "libsecexe" to "Bangcle",
        "libmobisec" to "Aliyun / Mobisec",
        "libprotectClass" to "360 Protect",
        "libkwscmm" to "Kingsoft Guard",
        "libdexprotector" to "DexProtector",
        "libijm" to "Ijiami",
        "libsophix" to "Alibaba Sophix"
    )

    private val FRAMEWORK_LIB_HINTS = listOf(
        "libflutter.so" to "Flutter",
        "libapp.so" to "Flutter",
        "libreactnativejni.so" to "React Native",
        "libhermes.so" to "React Native (Hermes)",
        "libil2cpp.so" to "Unity IL2CPP",
        "libunity.so" to "Unity",
        "libmonodroid.so" to "Xamarin / .NET MAUI",
        "libgodot_android.so" to "Godot",
        "libcocos2d" to "Cocos2d"
    )

    private val NOISY_PREFIXES = listOf(
        "androidx.",
        "android.support.",
        "kotlin.",
        "kotlinx.",
        "java.",
        "javax.",
        "com.google.android.material.",
        "com.google.android.gms.",
        "okhttp3.",
        "okio.",
        "org.jetbrains.",
        "org.intellij."
    )

    suspend fun inspect(context: Context, inputFile: File): InspectionReport = withContext(Dispatchers.IO) {
        val isBundle = SplitApkMerger.isApkBundleArchive(inputFile)
        val installedSplits = if (!isBundle) SplitApkMerger.findInstalledSplitFiles(context, inputFile) else emptyList()

        val abis = LinkedHashSet<String>()
        val frameworks = LinkedHashSet<String>()
        var dexCount = 0
        var packerHint: String? = null
        var hasCompressedSo = false
        var axmlReport: AxmlIntegrityValidator.AxmlReport? = null
        var manifestConfig = ApkUtils.AppConfig(applicationName = null, mainActivityName = null)
        var verifyResult = ApkSignerUtil.VerificationResult(isVerified = false)

        if (!isBundle) {
            manifestConfig = ApkUtils.findAppConfig(inputFile)
            axmlReport = runCatching {
                ZipFile(inputFile).use { zip ->
                    val entry = zip.getEntry("AndroidManifest.xml") ?: return@use null
                    zip.getInputStream(entry).use { it.readBytes() }
                }?.let { AxmlIntegrityValidator.validate(it) }
            }.getOrNull()
            verifyResult = if (inputFile.length() > 80L * 1024L * 1024L) {
                fastSignatureCheck(inputFile)
            } else {
                ApkSignerUtil.verifyApk(inputFile)
            }

            scanZipEntries(
                apkFile = inputFile,
                abis = abis,
                frameworks = frameworks,
                onDexCount = { dexCount += it },
                onPackerHint = { if (packerHint == null) packerHint = it },
                onCompressedSo = { hasCompressedSo = true }
            )
            for (split in installedSplits) {
                scanZipEntries(
                    apkFile = split,
                    abis = abis,
                    frameworks = frameworks,
                    onDexCount = { dexCount += it },
                    onPackerHint = { if (packerHint == null) packerHint = it },
                    onCompressedSo = { hasCompressedSo = true }
                )
            }
        } else {
            runCatching {
                ZipFile(inputFile).use { zip ->
                    val entries = zip.entries()
                    var count = 0
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (name.endsWith(".apk", ignoreCase = true) && !name.contains("__MACOSX")) {
                            count++
                            when {
                                name.contains("arm64", ignoreCase = true) -> abis.add("arm64-v8a")
                                name.contains("armeabi", ignoreCase = true) || name.contains("armv7", ignoreCase = true) -> abis.add("armeabi-v7a")
                                name.contains("x86_64", ignoreCase = true) -> abis.add("x86_64")
                                name.contains("x86", ignoreCase = true) -> abis.add("x86")
                            }
                        }
                    }
                    dexCount = count.coerceAtLeast(1)
                }
            }
        }

        val displayName = manifestConfig.appLabel.ifBlank { inputFile.nameWithoutExtension }
        val splitCount = if (isBundle) (dexCount - 1).coerceAtLeast(0) else installedSplits.size
        val realDexCount = if (isBundle) 0 else dexCount
        val sortedAbis = abis.sorted()
        val sortedFrameworks = frameworks.toList()

        val priorCrashCause = if (manifestConfig.packageName.isNotBlank()) {
            AutoTuneEngine.parseCrashCauseOrNull(
                SmartBuildProfileStore.getProfile(context.filesDir, manifestConfig.packageName)?.lastCrashCause
            )
        } else null
        val deviceAbis = runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())
        val compat = PreBuildCompatibilityChecker.evaluate(
            PreBuildCompatibilityChecker.CompatibilityInput(
                isBundle = isBundle,
                splitCount = splitCount,
                dexCount = realDexCount,
                existingAbis = sortedAbis,
                deviceAbis = deviceAbis,
                applicationClass = manifestConfig.applicationName,
                candidateCount = manifestConfig.candidateClasses.size,
                packerHint = packerHint,
                frameworks = sortedFrameworks,
                hasCompressedSo = hasCompressedSo,
                axmlValid = axmlReport?.isValid ?: true,
                hasMultiProcess = axmlReport?.hasMultiProcessComponents == true,
                requiresSplits = axmlReport?.requiresSplits == true,
                duplicateAuthoritiesCount = axmlReport?.duplicateAuthorities?.size ?: 0,
                priorCrashCause = priorCrashCause
            )
        )

        InspectionReport(
            file = inputFile,
            displayName = displayName,
            packageName = manifestConfig.packageName,
            versionName = manifestConfig.versionName,
            minSdkVersion = manifestConfig.minSdkVersion,
            targetSdkVersion = manifestConfig.targetSdkVersion,
            fileSizeBytes = inputFile.length() + installedSplits.sumOf { it.length() },
            isBundleArchive = isBundle,
            splitCount = splitCount,
            dexCount = realDexCount,
            abis = sortedAbis,
            signatureSchemes = verifyResult.schemes,
            isSignedValid = verifyResult.isVerified,
            applicationClass = manifestConfig.applicationName,
            launcherActivities = manifestConfig.launcherActivities,
            candidateClasses = manifestConfig.candidateClasses,
            detectedPackerHint = packerHint,
            detectedFrameworks = sortedFrameworks,
            feasibilityScore = compat.score,
            feasibilityLevel = compat.levelName,
            radarNotes = compat.findings.map { it.message },
            compatibilityReport = compat
        )
    }

    /**
     * Pure computation of Injection Feasibility Score (0..100) from inspection signals.
     */
    fun computeFeasibility(
        isBundle: Boolean,
        splitCount: Int,
        dexCount: Int,
        abis: List<String>,
        applicationClass: String?,
        candidateCount: Int,
        packerHint: String?,
        frameworks: List<String>
    ): Triple<Int, String, List<String>> {
        var score = 90
        val notes = mutableListOf<String>()

        if (!packerHint.isNullOrBlank()) {
            val isPairip = packerHint.contains("Pairip", ignoreCase = true)
            score -= if (isPairip) 45 else 35
            notes.add("Packer detected: $packerHint")
        }
        if (isBundle) {
            score -= 5
            notes.add("Bundle archive ($splitCount split(s)) — auto-merge enabled")
        } else if (splitCount > 0) {
            score -= 4
            notes.add("$splitCount installed split(s) — auto-merge enabled")
        }
        if (!isBundle && dexCount == 0) {
            score -= 50
            notes.add("No root DEX files detected")
        }
        if (!isBundle && candidateCount == 0) {
            score -= 25
            notes.add("No manifest entry point found")
        } else if (!isBundle && applicationClass.isNullOrBlank()) {
            score -= 8
            notes.add("No custom Application class (will hook Activity)")
        }
        if (abis.isEmpty()) {
            notes.add("No existing native libs (pure Java/Kotlin)")
        }
        if (frameworks.isNotEmpty()) {
            notes.add("Framework(s): ${frameworks.joinToString(", ")}")
            if (frameworks.any { it.contains("Unity IL2CPP") || it.contains("Flutter") }) {
                score -= 5
            }
        }

        val clamped = score.coerceIn(5, 100)
        val level = when {
            clamped >= 75 -> "HIGH"
            clamped >= 45 -> "MEDIUM"
            else -> "LOW"
        }
        return Triple(clamped, level, notes)
    }

    /**
     * Reads concrete classes directly from DEX entries inside an APK file using dexlib2.
     * Filters out interfaces, abstract/annotation classes, and noisy library namespaces
     * unless the user explicitly searches for them.
     */
    suspend fun browseDexClasses(
        apkFile: File,
        query: String = "",
        preferredPackage: String = "",
        maxResults: Int = 120,
        tempDir: File? = null
    ): DexBrowseResult = withContext(Dispatchers.IO) {
        if (!apkFile.exists() || !apkFile.isFile) {
            return@withContext DexBrowseResult(emptyList(), 0, "APK file not found")
        }
        val scratch = tempDir ?: File(apkFile.parentFile, "dex_browse_${System.nanoTime()}").apply { mkdirs() }
        var createdScratch = tempDir == null
        val q = query.trim().lowercase()
        val matched = LinkedHashSet<String>()
        var totalScanned = 0

        try {
            ZipFile(apkFile).use { zip ->
                val dexEntries = zip.entries().toList()
                    .filter { !it.isDirectory && !it.name.contains('/') && it.name.startsWith("classes") && it.name.endsWith(".dex") }
                    .sortedBy { entry ->
                        val suffix = entry.name.removePrefix("classes").removeSuffix(".dex")
                        if (suffix.isEmpty()) 1 else suffix.toIntOrNull() ?: 999
                    }

                for (entry in dexEntries) {
                    val tmpDex = File(scratch, entry.name)
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(tmpDex).use { output -> input.copyTo(output, 128 * 1024) }
                    }
                    val dex = DexFileFactory.loadDexFile(tmpDex, Opcodes.getDefault())
                    for (cls in dex.classes) {
                        totalScanned++
                        val flags = cls.accessFlags
                        if (AccessFlags.INTERFACE.isSet(flags) ||
                            AccessFlags.ABSTRACT.isSet(flags) ||
                            AccessFlags.ANNOTATION.isSet(flags) ||
                            AccessFlags.SYNTHETIC.isSet(flags)
                        ) continue

                        val dotName = cls.type.removePrefix("L").removeSuffix(";").replace('/', '.')
                        if (dotName.contains('$')) continue

                        if (q.isEmpty()) {
                            if (NOISY_PREFIXES.any { dotName.startsWith(it) }) continue
                            if (preferredPackage.isNotBlank() && !dotName.startsWith(preferredPackage) && matched.size >= maxResults / 2) {
                                continue
                            }
                        } else {
                            if (!dotName.lowercase().contains(q)) continue
                        }

                        if (matched.size < maxResults) {
                            matched.add(dotName)
                        }
                    }
                    tmpDex.delete()
                }
            }
            val sorted = matched.sortedWith(
                compareByDescending<String> { preferredPackage.isNotBlank() && it.startsWith(preferredPackage) }
                    .thenBy { it }
            )
            DexBrowseResult(classes = sorted, totalScanned = totalScanned)
        } catch (e: Exception) {
            DexBrowseResult(emptyList(), totalScanned, e.message ?: "Failed scanning DEX")
        } finally {
            if (createdScratch) scratch.deleteRecursively()
        }
    }

    private fun scanZipEntries(
        apkFile: File,
        abis: MutableSet<String>,
        frameworks: MutableSet<String>,
        onDexCount: (Int) -> Unit,
        onPackerHint: (String) -> Unit,
        onCompressedSo: () -> Unit
    ) {
        var localDex = 0
        runCatching {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    when {
                        !name.contains('/') && name.startsWith("classes") && name.endsWith(".dex") -> localDex++
                        name == "assets/index.android.bundle" -> frameworks.add("React Native")
                        name == "assets/www/cordova.js" -> frameworks.add("Cordova / Capacitor")
                        name.startsWith("assemblies/") && name.endsWith(".dll") -> frameworks.add("Xamarin / .NET MAUI")
                        name.startsWith("lib/") && name.endsWith(".so") -> {
                            if (entry.method != ZipEntry.STORED) {
                                onCompressedSo()
                            }
                            val parts = name.split('/')
                            if (parts.size >= 3) {
                                abis.add(parts[1])
                                val fileName = parts.last()
                                PACKER_LIB_HINTS.firstOrNull { fileName.startsWith(it.first, ignoreCase = true) }
                                    ?.let { onPackerHint(it.second) }
                                FRAMEWORK_LIB_HINTS.firstOrNull { fileName.startsWith(it.first, ignoreCase = true) }
                                    ?.let { frameworks.add(it.second) }
                            }
                        }
                    }
                }
            }
        }
        onDexCount(localDex)
    }

    /**
     * Ultra-fast (< 5 ms) signature scheme presence check for massive APKs (>80 MB) so
     * pre-flight verification never stalls hashing gigabytes of assets. Full cryptographic
     * verification still runs on the final signed APK at the end of PatchEngine.
     */
    private fun fastSignatureCheck(apkFile: File): ApkSignerUtil.VerificationResult {
        val schemes = mutableListOf<String>()
        runCatching {
            ZipFile(apkFile).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name.uppercase()
                    if (name.startsWith("META-INF/") && !name.substringAfter("META-INF/").contains('/')) {
                        if (name.endsWith(".RSA") || name.endsWith(".DSA") || name.endsWith(".EC")) {
                            schemes.add("v1")
                            break
                        }
                    }
                }
            }
        }
        val hasV2PlusBlock = runCatching {
            java.io.RandomAccessFile(apkFile, "r").use { raf ->
                val fileLen = raf.length()
                if (fileLen < 64L) return@use false
                val searchLen = fileLen.coerceAtMost(65_557L).toInt()
                val tail = ByteArray(searchLen)
                raf.seek(fileLen - searchLen)
                raf.readFully(tail)
                var eocdOffset = -1L
                for (i in tail.size - 22 downTo 0) {
                    if (tail[i] == 0x50.toByte() && tail[i + 1] == 0x4b.toByte() &&
                        tail[i + 2] == 0x05.toByte() && tail[i + 3] == 0x06.toByte()
                    ) {
                        eocdOffset = (fileLen - searchLen) + i
                        break
                    }
                }
                if (eocdOffset < 32L) return@use false
                val buf = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                raf.seek(eocdOffset + 16L)
                raf.readFully(buf.array())
                val cdOffset = buf.getInt(0).toLong() and 0xFFFFFFFFL
                if (cdOffset < 24L || cdOffset > fileLen) return@use false
                val magic = ByteArray(16)
                raf.seek(cdOffset - 16L)
                raf.readFully(magic)
                String(magic, Charsets.US_ASCII) == "APK Sig Block 42"
            }
        }.getOrDefault(false)
        if (hasV2PlusBlock) {
            schemes.add("v2/v3")
        }
        return ApkSignerUtil.VerificationResult(
            isVerified = schemes.isNotEmpty(),
            schemes = schemes,
            v1Verified = "v1" in schemes,
            v2Verified = hasV2PlusBlock
        )
    }
}
