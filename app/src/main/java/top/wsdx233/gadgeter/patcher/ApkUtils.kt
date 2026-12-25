package top.wsdx233.gadgeter.patcher

import net.dongliu.apk.parser.ApkFile
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.StringReader
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

object ApkUtils {
    interface ProgressListener {
        fun onProgress(msg: String, fraction: Float)
    }

    private const val IO_BUFFER_SIZE = 128 * 1024
    private const val LOCAL_HEADER_SIZE = 30
    private const val ALIGN_EXTRA_HEADER_ID = 0xD935
    private const val DEFAULT_STORED_ALIGN = 4
    private const val NATIVE_LIB_ALIGN = 16 * 1024 // Satisfies both 4KB and 16KB page-size devices

    private val STORED_EXTENSIONS = setOf(
        "so", "png", "jpg", "jpeg", "webp", "gif",
        "mp3", "mp4", "ogg", "wav", "m4a", "flac", "arsc"
    )

    private class CountingOutputStream(out: FileOutputStream) : FilterOutputStream(out) {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            bytesWritten += len
        }
    }

    fun unzip(zipFilePath: File, destDirectory: File, listener: ProgressListener) {
        if (!destDirectory.exists()) destDirectory.mkdirs()
        val canonicalDestPrefix = destDirectory.canonicalPath + File.separator

        ZipFile(zipFilePath).use { zip ->
            val entries = zip.entries()
            val total = zip.size().coerceAtLeast(1)
            var count = 0
            var lastReportedPercent = -1

            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val entryDestination = File(destDirectory, entry.name)
                val canonicalEntryPath = entryDestination.canonicalPath

                // Protect against Zip Slip path traversal
                if (canonicalEntryPath != destDirectory.canonicalPath &&
                    !canonicalEntryPath.startsWith(canonicalDestPrefix)
                ) {
                    throw SecurityException("Blocked unsafe ZIP entry path: ${entry.name}")
                }

                if (entry.isDirectory) {
                    entryDestination.mkdirs()
                } else {
                    entryDestination.parentFile?.mkdirs()
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(entryDestination).use { output ->
                            input.copyTo(output, IO_BUFFER_SIZE)
                        }
                    }
                }

                count++
                val percent = (count * 100) / total
                if (percent >= lastReportedPercent + 10 || count == total) {
                    lastReportedPercent = percent
                    listener.onProgress("Unpacking... $count / $total", count.toFloat() / total.toFloat())
                }
            }
            listener.onProgress("Unpacking complete", 1.0f)
        }
    }

    fun zip(sourceDirectory: File, zipFilePath: File, listener: ProgressListener) {
        val files = sourceDirectory.walkTopDown()
            .filter { it.isFile }
            .filterNot { file ->
                val rel = file.toRelativeString(sourceDirectory).replace("\\", "/")
                isOldSignatureFile(rel)
            }
            .sortedBy { it.toRelativeString(sourceDirectory).replace("\\", "/") }
            .toList()

        val total = files.size.coerceAtLeast(1)
        var count = 0
        var lastReportedPercent = -1

        val countingOut = CountingOutputStream(FileOutputStream(zipFilePath))
        ZipOutputStream(countingOut).use { zipOut ->
            zipOut.setLevel(Deflater.BEST_SPEED)
            for (file in files) {
                val name = file.toRelativeString(sourceDirectory).replace("\\", "/")
                val entry = ZipEntry(name)

                if (shouldStoreUncompressed(name)) {
                    val fileSize = file.length()
                    val crc = computeCrc32(file)
                    entry.method = ZipEntry.STORED
                    entry.size = fileSize
                    entry.compressedSize = fileSize
                    entry.crc = crc

                    // Align STORED data offset (4B for resources.arsc/media, 16KB for .so)
                    zipOut.flush()
                    val nameBytesLen = name.toByteArray(Charsets.UTF_8).size
                    val alignment = if (name.endsWith(".so", ignoreCase = true)) NATIVE_LIB_ALIGN else DEFAULT_STORED_ALIGN
                    val extra = buildAlignmentExtra(countingOut.bytesWritten + LOCAL_HEADER_SIZE + nameBytesLen, alignment)
                    if (extra != null) {
                        entry.extra = extra
                    }
                }

                zipOut.putNextEntry(entry)
                file.inputStream().use { it.copyTo(zipOut, IO_BUFFER_SIZE) }
                zipOut.closeEntry()

                count++
                val percent = (count * 100) / total
                if (percent >= lastReportedPercent + 10 || count == total) {
                    lastReportedPercent = percent
                    listener.onProgress("Repacking... $count / $total", count.toFloat() / total.toFloat())
                }
            }
            listener.onProgress("Repacking complete", 1.0f)
        }
    }

    private fun isOldSignatureFile(relativePath: String): Boolean {
        val upper = relativePath.uppercase()
        if (!upper.startsWith("META-INF/")) return false
        val fileName = upper.substringAfter("META-INF/")
        // Keep nested directories inside META-INF (e.g. META-INF/services/*)
        if (fileName.contains('/')) return false
        return fileName == "MANIFEST.MF" ||
            fileName.endsWith(".SF") ||
            fileName.endsWith(".RSA") ||
            fileName.endsWith(".DSA") ||
            fileName.endsWith(".EC")
    }

    private fun shouldStoreUncompressed(name: String): Boolean {
        if (name.equals("resources.arsc", ignoreCase = true)) return true
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in STORED_EXTENSIONS
    }

    private fun computeCrc32(file: File): Long {
        val crc = CRC32()
        val buffer = ByteArray(IO_BUFFER_SIZE)
        file.inputStream().use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
                crc.update(buffer, 0, read)
            }
        }
        return crc.value
    }

    /**
     * Generates a valid ZIP extra TLV record (header ID 0xD935) to align the entry data payload.
     */
    private fun buildAlignmentExtra(unalignedDataOffset: Long, alignment: Int): ByteArray? {
        val rem = (unalignedDataOffset % alignment).toInt()
        if (rem == 0) return null
        var pad = alignment - rem
        if (pad < 4) pad += alignment
        val payloadLen = pad - 4
        val extra = ByteArray(pad)
        extra[0] = (ALIGN_EXTRA_HEADER_ID and 0xFF).toByte()
        extra[1] = ((ALIGN_EXTRA_HEADER_ID ushr 8) and 0xFF).toByte()
        extra[2] = (payloadLen and 0xFF).toByte()
        extra[3] = ((payloadLen ushr 8) and 0xFF).toByte()
        return extra
    }

    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    private const val ACTION_MAIN = "android.intent.action.MAIN"
    private const val CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER"
    private const val CATEGORY_LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER"
    private const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"

    /**
     * Multi-tier AndroidManifest.xml analyzer:
     * 1. Zero-ARSC pure-Kotlin [BinaryAxmlManifestReader] (works on 4 GB+ games and obfuscated/corrupt resources.arsc).
     * 2. `net.dongliu.apk.parser.ApkFile` (wrapped in `catch (Throwable)` to survive OOM or parser bugs)
     *    for label/metadata enrichment or fallback parsing.
     */
    fun findAppConfig(apkPath: File, extractedManifestFile: File? = null): AppConfig {
        val primary = extractedManifestFile?.let { BinaryAxmlManifestReader.parseFromFile(it) }
            ?: BinaryAxmlManifestReader.parseFromApk(apkPath)

        var packageName = primary?.packageName.orEmpty()
        var appLabel = primary?.appLabel.orEmpty()
        var versionName = primary?.versionName.orEmpty()
        var minSdkVersion = primary?.minSdkVersion.orEmpty()
        var targetSdkVersion = primary?.targetSdkVersion.orEmpty()
        var applicationName: String? = primary?.applicationName
        val enabledLaunchers = LinkedHashSet<String>()
        val disabledLaunchers = LinkedHashSet<String>()
        val secondaryLaunchers = LinkedHashSet<String>()
        val otherActivities = LinkedHashSet<String>()
        var parseError: String? = null

        val primaryHasCandidates = !primary?.candidateClasses.isNullOrEmpty()
        val isHugeApk = apkPath.length() > 150L * 1024L * 1024L

        // Skip heavy ApkFile ARSC parsing on huge APKs if our zero-ARSC binary reader already found candidates!
        if (!primaryHasCandidates || !isHugeApk) {
            try {
                var manifestXml = ""
                var metaPackage = ""
                ApkFile(apkPath).use { apkFile ->
                    if (!primaryHasCandidates) {
                        manifestXml = apkFile.manifestXml
                    }
                    runCatching {
                        val meta = apkFile.apkMeta
                        metaPackage = meta.packageName.orEmpty()
                        if (appLabel.isBlank()) appLabel = meta.label.orEmpty()
                        if (versionName.isBlank()) versionName = meta.versionName.orEmpty()
                        if (minSdkVersion.isBlank()) minSdkVersion = meta.minSdkVersion.orEmpty()
                        if (targetSdkVersion.isBlank()) targetSdkVersion = meta.targetSdkVersion.orEmpty()
                        if (packageName.isBlank()) packageName = metaPackage
                    }
                }

                if (!primaryHasCandidates && manifestXml.isNotBlank()) {
                    val factory = XmlPullParserFactory.newInstance().apply {
                        isNamespaceAware = true
                    }
                    val parser = factory.newPullParser()
                    parser.setInput(StringReader(manifestXml))

                    var currentComponent: String? = null
                    var currentComponentEnabled = true
                    var insideActivityTag = false
                    var inIntentFilter = false
                    var hasMainAction = false
                    var hasLauncherCategory = false
                    var hasLeanbackOrDefault = false

                    var eventType = parser.eventType
                    while (eventType != XmlPullParser.END_DOCUMENT) {
                        when (eventType) {
                            XmlPullParser.START_TAG -> {
                                when (parser.name) {
                                    "manifest" -> {
                                        packageName = parser.getAttributeValue(null, "package")
                                            ?.takeIf { it.isNotBlank() }
                                            ?: metaPackage.ifBlank { packageName }
                                    }
                                    "application" -> {
                                        applicationName = resolveClassName(
                                            packageName,
                                            parser.getAndroidAttr("name")
                                        ) ?: applicationName
                                    }
                                    "activity" -> {
                                        val resolved = resolveClassName(packageName, parser.getAndroidAttr("name"))
                                        val enabled = parser.getAndroidBoolAttr("enabled", defaultValue = true)
                                        currentComponent = resolved
                                        currentComponentEnabled = enabled
                                        insideActivityTag = true
                                        if (enabled && !resolved.isNullOrBlank()) {
                                            otherActivities.add(resolved)
                                        }
                                    }
                                    "activity-alias" -> {
                                        val target = resolveClassName(packageName, parser.getAndroidAttr("targetActivity"))
                                        val aliasName = resolveClassName(packageName, parser.getAndroidAttr("name"))
                                        val enabled = parser.getAndroidBoolAttr("enabled", defaultValue = true)
                                        currentComponent = target ?: aliasName
                                        currentComponentEnabled = enabled
                                        insideActivityTag = true
                                    }
                                    "provider", "service", "receiver" -> {
                                        val resolved = resolveClassName(packageName, parser.getAndroidAttr("name"))
                                        val enabled = parser.getAndroidBoolAttr("enabled", defaultValue = true)
                                        if (enabled && !resolved.isNullOrBlank()) {
                                            otherActivities.add(resolved)
                                        }
                                    }
                                    "intent-filter" -> {
                                        if (insideActivityTag) {
                                            inIntentFilter = true
                                            hasMainAction = false
                                            hasLauncherCategory = false
                                            hasLeanbackOrDefault = false
                                        }
                                    }
                                    "action" -> {
                                        if (inIntentFilter && parser.getAndroidAttr("name") == ACTION_MAIN) {
                                            hasMainAction = true
                                        }
                                    }
                                    "category" -> {
                                        if (inIntentFilter) {
                                            when (parser.getAndroidAttr("name")) {
                                                CATEGORY_LAUNCHER -> hasLauncherCategory = true
                                                CATEGORY_LEANBACK_LAUNCHER, CATEGORY_DEFAULT -> hasLeanbackOrDefault = true
                                            }
                                        }
                                    }
                                }
                            }
                            XmlPullParser.END_TAG -> {
                                when (parser.name) {
                                    "intent-filter" -> {
                                        if (inIntentFilter && hasMainAction && !currentComponent.isNullOrBlank()) {
                                            when {
                                                hasLauncherCategory && currentComponentEnabled -> enabledLaunchers.add(currentComponent)
                                                hasLauncherCategory -> disabledLaunchers.add(currentComponent)
                                                hasLeanbackOrDefault && currentComponentEnabled -> secondaryLaunchers.add(currentComponent)
                                            }
                                        }
                                        inIntentFilter = false
                                        hasMainAction = false
                                        hasLauncherCategory = false
                                        hasLeanbackOrDefault = false
                                    }
                                    "activity", "activity-alias" -> {
                                        currentComponent = null
                                        currentComponentEnabled = true
                                        insideActivityTag = false
                                        inIntentFilter = false
                                    }
                                }
                            }
                        }
                        eventType = parser.next()
                    }
                }
            } catch (t: Throwable) {
                // Survive OutOfMemoryError / malformed resources.arsc gracefully when primary AXML already worked
                if (!primaryHasCandidates) {
                    parseError = t.message ?: t.javaClass.simpleName
                }
            }
        }

        if (primaryHasCandidates && primary != null) {
            return primary.copy(
                packageName = primary.packageName.ifBlank { packageName },
                appLabel = appLabel.ifBlank { primary.appLabel },
                versionName = primary.versionName.ifBlank { versionName },
                minSdkVersion = primary.minSdkVersion.ifBlank { minSdkVersion },
                targetSdkVersion = primary.targetSdkVersion.ifBlank { targetSdkVersion }
            )
        }

        val allLaunchers = (enabledLaunchers + secondaryLaunchers + disabledLaunchers).toList()
        val candidates = LinkedHashSet<String>()
        if (!applicationName.isNullOrBlank() && !isFrameworkClass(applicationName)) {
            candidates.add(applicationName)
        }
        candidates.addAll(enabledLaunchers)
        candidates.addAll(secondaryLaunchers)
        candidates.addAll(disabledLaunchers)
        candidates.addAll(otherActivities)
        if (!applicationName.isNullOrBlank()) {
            candidates.add(applicationName)
        }

        return AppConfig(
            applicationName = applicationName,
            mainActivityName = allLaunchers.firstOrNull() ?: otherActivities.firstOrNull(),
            packageName = packageName,
            launcherActivities = allLaunchers,
            candidateClasses = candidates.toList(),
            parseError = parseError,
            appLabel = appLabel,
            versionName = versionName,
            minSdkVersion = minSdkVersion,
            targetSdkVersion = targetSdkVersion
        )
    }

    /**
     * Last-resort Android PackageManager archive query when both AXML and ApkFile fail to find entry points.
     */
    fun findAppConfigFromPackageManager(context: android.content.Context, apkFile: File): AppConfig? {
        return runCatching {
            val pm = context.packageManager
            val flags = android.content.pm.PackageManager.GET_ACTIVITIES or
                android.content.pm.PackageManager.GET_PROVIDERS or
                android.content.pm.PackageManager.GET_SERVICES or
                android.content.pm.PackageManager.GET_RECEIVERS
            val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(apkFile.absolutePath, android.content.pm.PackageManager.PackageInfoFlags.of(flags.toLong()))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            } ?: return null

            val appInfo = info.applicationInfo?.apply {
                sourceDir = apkFile.absolutePath
                publicSourceDir = apkFile.absolutePath
            }
            val pkg = info.packageName.orEmpty()
            val label = runCatching { appInfo?.let { pm.getApplicationLabel(it)?.toString() } }.getOrNull().orEmpty()
            val appClass = appInfo?.className?.takeIf { it.isNotBlank() }

            val candidates = LinkedHashSet<String>()
            if (!appClass.isNullOrBlank() && !isFrameworkClass(appClass)) candidates.add(appClass)
            val activities = info.activities?.mapNotNull { it.name?.takeIf(String::isNotBlank) }.orEmpty()
            val providers = info.providers?.mapNotNull { it.name?.takeIf(String::isNotBlank) }.orEmpty()
            val services = info.services?.mapNotNull { it.name?.takeIf(String::isNotBlank) }.orEmpty()
            val receivers = info.receivers?.mapNotNull { it.name?.takeIf(String::isNotBlank) }.orEmpty()
            candidates.addAll(activities)
            candidates.addAll(providers)
            candidates.addAll(services)
            candidates.addAll(receivers)
            if (!appClass.isNullOrBlank()) candidates.add(appClass)

            AppConfig(
                applicationName = appClass,
                mainActivityName = activities.firstOrNull() ?: providers.firstOrNull() ?: services.firstOrNull(),
                packageName = pkg,
                launcherActivities = activities.take(1),
                candidateClasses = candidates.toList(),
                appLabel = label,
                versionName = info.versionName.orEmpty(),
                minSdkVersion = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
                    appInfo?.minSdkVersion?.toString().orEmpty()
                } else "",
                targetSdkVersion = appInfo?.targetSdkVersion?.toString().orEmpty()
            )
        }.getOrNull()
    }

    private fun isFrameworkClass(className: String): Boolean {
        return className == "android.app.Application" ||
            className.startsWith("android.app.") ||
            className == "androidx.multidex.MultiDexApplication" ||
            className == "android.support.multidex.MultiDexApplication"
    }

    private fun XmlPullParser.getAndroidAttr(localName: String): String? {
        for (i in 0 until attributeCount) {
            val ns = getAttributeNamespace(i)
            val attrName = getAttributeName(i)
            if (ns == ANDROID_NAMESPACE && attrName == localName) {
                return getAttributeValue(i)
            }
        }
        // Fallback for manifests missing explicit namespace URI declarations
        for (i in 0 until attributeCount) {
            val attrName = getAttributeName(i)
            if (attrName == localName || attrName == "android:$localName") {
                return getAttributeValue(i)
            }
        }
        return null
    }

    private fun XmlPullParser.getAndroidBoolAttr(localName: String, defaultValue: Boolean): Boolean {
        val raw = getAndroidAttr(localName)?.trim()?.lowercase() ?: return defaultValue
        return when (raw) {
            "true", "1", "0xffffffff", "-1" -> true
            "false", "0" -> false
            else -> defaultValue
        }
    }

    private fun resolveClassName(packageName: String, rawName: String?): String? {
        val name = rawName?.trim().orEmpty()
        if (name.isEmpty()) return null
        return when {
            name.startsWith(".") && packageName.isNotEmpty() -> packageName + name
            !name.contains(".") && packageName.isNotEmpty() -> "$packageName.$name"
            else -> name
        }
    }

    data class AppConfig(
        val applicationName: String?,
        val mainActivityName: String?,
        val packageName: String = "",
        val launcherActivities: List<String> = emptyList(),
        val candidateClasses: List<String> = emptyList(),
        val parseError: String? = null,
        val appLabel: String = "",
        val versionName: String = "",
        val minSdkVersion: String = "",
        val targetSdkVersion: String = ""
    )
}
