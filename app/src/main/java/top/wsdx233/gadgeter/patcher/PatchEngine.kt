package top.wsdx233.gadgeter.patcher

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.gadget.GadgetDownloader
import top.wsdx233.gadgeter.util.AppPreferences
import top.wsdx233.gadgeter.util.BuildTelemetry
import top.wsdx233.gadgeter.util.PatchDiagnosticsStore
import top.wsdx233.gadgeter.util.PatchStorage
import top.wsdx233.gadgeter.util.SmartBuildProfileStore
import java.io.File
import java.io.FileOutputStream
import java.util.Collections

/**
 * Unified, cancellable APK patching engine combining manifest analysis, Split APK merging,
 * multi-DEX candidate indexing, Smali multi-hook injection, ELF/ABI verification,
 * aligned repacking, persistent signing, and post-sign verification.
 */
object PatchEngine {

    data class PatchRequest(
        val apkPath: String,
        val sourceType: Int,
        val rawSoName: String,
        val fridaVersion: String,
        val archMode: Int,
        val manualArchs: List<String>,
        val localGadgetPath: String?,
        val jsonConfig: String,
        val forceExtractNativeLibs: Boolean = true,
        val enableDebuggable: Boolean = false,
        val preferredTargetClass: String? = null,
        val preferredHookMethod: String = "auto",
        val embeddedScriptPath: String? = null,
        val trustUserCerts: Boolean = false,
        val clonePackageEnabled: Boolean = false,
        val clonePackageSuffix: String = ".gadget",
        val safeLoadWrapper: Boolean = false,
        val customCaCertPath: String? = null,
        val nscDomains: List<String> = emptyList(),
        val autoBundleSslUnpinning: Boolean = false,
        val cloneAppLabel: String? = null,
        val cloneVersionName: String? = null,
        val cloneVersionCode: Int? = null,
        val cloneStripSharedUserId: Boolean = true,
        val cloneIsolateTaskProcess: Boolean = true,
        val cloneCustomIconPath: String? = null,
        val smaliPatchConfig: SmaliPatchEngine.PatcherConfig? = null,
        val payloadLabConfig: PayloadLabEngine.PayloadLabConfig? = null,
        val manifestSurgeonConfig: ManifestSurgeonEngine.SurgeonConfig? = null
    )

    data class PatchReport(
        val outputApk: File,
        val packageName: String,
        val appLabel: String,
        val versionName: String,
        val hookedClass: String,
        val hookMethod: String,
        val dexName: String,
        val injectedAbis: List<String>,
        val mergedSplitCount: Int,
        val signatureSchemes: List<String>,
        val verified: Boolean,
        val splitConflictsCount: Int = 0,
        val manifestAddedLines: Int = 0,
        val manifestRemovedLines: Int = 0,
        val turboModeUsed: Boolean = false,
        val skippedUntouchedBytes: Long = 0L
    )

    interface Listener {
        fun onStep(stepIndex: Int, progress: Float, taskLabel: String? = null)
        fun onLog(message: String)
    }

    fun loadRequestFromCache(context: Context, apkPath: String): PatchRequest {
        val cache = context.cacheDir
        val sourceType = File(cache, "gadget_source_type.txt").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0
        val soName = File(cache, "gadget_so_name.txt").takeIf { it.exists() }?.readText()?.trim().orEmpty().ifBlank { "libfrida-gadget.so" }
        val fridaVersion = File(cache, "gadget_version.txt").takeIf { it.exists() }?.readText()?.trim().orEmpty().ifBlank { "17.7.3" }
        val archMode = File(cache, "gadget_arch_mode.txt").takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull() ?: 0
        val manualArchs = File(cache, "gadget_arch_list.txt").takeIf { it.exists() }?.readText()
            ?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() } ?: emptyList()
        val localGadgetPath = File(cache, "gadget_local_path.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() }
        val jsonConfig = File(cache, "gadget_config.json").takeIf { it.exists() }?.readText().orEmpty()
        val forceExtract = File(cache, "gadget_force_extract_libs.txt").takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: true
        val enableDebuggable = File(cache, "gadget_enable_debuggable.txt").takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: false
        val preferredClass = File(cache, "gadget_preferred_class.txt").takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotBlank() }
        val preferredHook = File(cache, "gadget_preferred_hook.txt").takeIf { it.exists() }?.readText()?.trim().orEmpty().ifBlank { "auto" }
        val embeddedScript = File(cache, "gadget_script.js")
            .takeIf { it.exists() && it.isFile && it.length() > 0L }
            ?.absolutePath
        val trustUserCerts = File(cache, "gadget_trust_user_certs.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: false
        val cloneEnabled = File(cache, "gadget_clone_enabled.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: false
        val cloneSuffix = File(cache, "gadget_clone_suffix.txt")
            .takeIf { it.exists() }?.readText()?.trim().orEmpty().ifBlank { ".gadget" }
        val safeLoadWrapper = File(cache, "gadget_safe_wrapper.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: false
        val customCaCertPath = File(context.filesDir, "certs/gadgeter_ca.pem")
            .takeIf { it.exists() && it.isFile && it.length() > 0L }
            ?.absolutePath
        val nscDomains = File(cache, "gadget_nsc_domains.txt")
            .takeIf { it.exists() }?.readText()
            ?.let { NetworkSecurityPatcher.parseDomains(it) }
            .orEmpty()
        val autoBundleSslUnpinning = File(cache, "gadget_auto_ssl_unpin.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: false
        val cloneAppLabel = File(cache, "gadget_clone_label.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
        val cloneVersionName = File(cache, "gadget_clone_version_name.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.takeIf { it.isNotEmpty() }
        val cloneVersionCode = File(cache, "gadget_clone_version_code.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toIntOrNull()?.takeIf { it > 0 }
        val cloneStripSharedUserId = File(cache, "gadget_clone_strip_shared_uid.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: true
        val cloneIsolateTaskProcess = File(cache, "gadget_clone_isolate_task.txt")
            .takeIf { it.exists() }?.readText()?.trim()?.toBooleanStrictOrNull() ?: true
        val cloneCustomIconPath = File(context.filesDir, "clone/custom_icon.png")
            .takeIf { it.exists() && it.isFile && it.length() > 0L }
            ?.absolutePath
        val smaliPatchConfig = SmaliPatchEngine.loadConfig(
            File(context.filesDir, "smali_patcher/config.db")
        ).takeIf { !it.isEmpty() }
        val payloadLabConfig = PayloadLabEngine.loadConfig(
            File(context.filesDir, "payload_lab/config.db")
        ).takeIf { !it.isEmpty() }
        val manifestSurgeonConfig = ManifestSurgeonEngine.loadConfig(
            File(context.filesDir, "manifest_surgeon/config.db")
        ).takeIf { !it.isEmpty() }

        return PatchRequest(
            apkPath = apkPath,
            sourceType = sourceType,
            rawSoName = soName,
            fridaVersion = fridaVersion,
            archMode = archMode,
            manualArchs = manualArchs,
            localGadgetPath = localGadgetPath,
            jsonConfig = jsonConfig,
            forceExtractNativeLibs = forceExtract,
            enableDebuggable = enableDebuggable,
            preferredTargetClass = preferredClass,
            preferredHookMethod = preferredHook,
            embeddedScriptPath = embeddedScript,
            trustUserCerts = trustUserCerts,
            clonePackageEnabled = cloneEnabled,
            clonePackageSuffix = cloneSuffix,
            safeLoadWrapper = safeLoadWrapper,
            customCaCertPath = customCaCertPath,
            nscDomains = nscDomains,
            autoBundleSslUnpinning = autoBundleSslUnpinning,
            cloneAppLabel = cloneAppLabel,
            cloneVersionName = cloneVersionName,
            cloneVersionCode = cloneVersionCode,
            cloneStripSharedUserId = cloneStripSharedUserId,
            cloneIsolateTaskProcess = cloneIsolateTaskProcess,
            cloneCustomIconPath = cloneCustomIconPath,
            smaliPatchConfig = smaliPatchConfig,
            payloadLabConfig = payloadLabConfig,
            manifestSurgeonConfig = manifestSurgeonConfig
        )
    }

    suspend fun execute(
        context: Context,
        request: PatchRequest,
        externalListener: Listener
    ): PatchReport = withContext(Dispatchers.IO) {
        val inputFile = File(request.apkPath)
        if (!inputFile.exists() || !inputFile.isFile) {
            throw IllegalArgumentException("Input APK does not exist: ${request.apkPath}")
        }

        val workDir = File(context.cacheDir, "work_${System.currentTimeMillis()}")
        val unzippedDir = File(workDir, "unzipped")
        val bundleDir = File(workDir, "bundle")
        val smaliDir = File(workDir, "smali_out")

        val capturedLogs = Collections.synchronizedList(mutableListOf<String>())
        val listener = object : Listener {
            override fun onStep(stepIndex: Int, progress: Float, taskLabel: String?) {
                externalListener.onStep(stepIndex, progress, taskLabel)
            }
            override fun onLog(message: String) {
                capturedLogs.add(message)
                externalListener.onLog(message)
            }
        }
        val diagListener = listener

        var beforeManifestBytes: ByteArray? = null
        var afterManifestBytes: ByteArray? = null
        var capturedPackage = ""
        var capturedLabel = ""
        var capturedVersion = ""
        var capturedHookClass = ""
        var capturedHookMethod = ""
        var capturedDexName = ""
        var capturedAbis: List<String> = emptyList()
        var capturedBundleType = "single"
        var capturedSplitNames: List<String> = emptyList()
        var capturedMergedDex = 0
        var capturedMergedLib = 0
        var capturedConflicts: List<String> = emptyList()
        var turboModeUsed = false
        var turboExistingAbis: Set<String> = emptySet()
        var turboKeepAbis: Set<String>? = null
        var turboSkippedBytes = 0L
        var turboBaseApk: File = inputFile
        var turboSplitApks: List<File> = emptyList()

        try {
            BuildTelemetry.beginSession("PREPARE")
            val staleRemoved = TurboStreamingEngine.cleanupStaleWorkDirs(context.cacheDir, workDir.name)
            // Reclaim stale output APKs up front so huge multi-GB builds have maximum free disk space
            val staleOutputDir = File(context.cacheDir, "output")
            if (staleOutputDir.exists()) {
                runCatching {
                    staleOutputDir.listFiles()?.forEach { it.deleteRecursively() }
                }
            }
            if (staleRemoved > 0) {
                diagListener.onLog("Cleaned $staleRemoved stale temp workspace(s).")
            }
            workDir.mkdirs()

            val neededEstimate = TurboStreamingEngine.estimateRequiredBytes(inputFile)
            val usableSpace = context.cacheDir.usableSpace
            if (usableSpace > 0L && usableSpace < neededEstimate) {
                diagListener.onLog(
                    "Warning: Low free storage (${TurboStreamingEngine.formatBytes(usableSpace)} free, " +
                        "~${TurboStreamingEngine.formatBytes(neededEstimate)} recommended for ${inputFile.name})."
                )
            }

            // Pre-flight validation of library name & JSON configuration
            val libInfo = ConfigValidator.normalizeLibraryName(request.rawSoName)
            val configCheck = ConfigValidator.validateJsonConfig(request.jsonConfig)
            if (!configCheck.isValid) {
                throw IllegalArgumentException(configCheck.error ?: "Invalid JSON configuration")
            }
            diagListener.onLog("Library: ${libInfo.fileName} (load=\"${libInfo.loadLibraryName}\", config=${configCheck.summary})")
            currentCoroutineContext().ensureActive()

            // Step 1: Extract APK (or auto-merge Split APKs / .apks / .xapk / .apkm bundles)
            diagListener.onStep(0, 0.12f)
            var mergedSplitCount = 0
            val baseApkForManifest: File

            val needNsc = request.trustUserCerts || !request.customCaCertPath.isNullOrBlank() || request.nscDomains.isNotEmpty()
            val needIcon = !request.cloneCustomIconPath.isNullOrBlank()
            val needArsc = !request.cloneAppLabel.isNullOrBlank() || needIcon
            val selectiveOptions = TurboStreamingEngine.SelectiveOptions(
                extractResXml = needNsc,
                extractIconCandidates = needIcon,
                extractResourcesArsc = needArsc
            )

            when {
                SplitApkMerger.isApkBundleArchive(inputFile) -> {
                    diagListener.onLog("Detected bundle archive: ${inputFile.name}")
                    val extracted = SplitApkMerger.extractBundleApks(
                        bundleFile = inputFile,
                        bundleDir = bundleDir,
                        onLog = { diagListener.onLog(it) }
                    )
                    val selectiveStats = TurboStreamingEngine.extractSelectiveMultiWorkspace(
                        baseApk = extracted.baseApkFile,
                        splitApks = extracted.splitApks,
                        overlayDir = unzippedDir,
                        options = selectiveOptions
                    ) { msg, fraction ->
                        diagListener.onLog(msg)
                        diagListener.onStep(0, 0.12f + fraction * 0.12f)
                    }
                    mergedSplitCount = extracted.splitApks.size
                    capturedBundleType = extracted.bundleType
                    capturedSplitNames = extracted.splitApks.map { it.name }
                    capturedMergedDex = selectiveStats.mergedDexCount
                    capturedMergedLib = selectiveStats.mergedLibCount
                    capturedConflicts = selectiveStats.skippedConflicts
                    baseApkForManifest = extracted.baseApkFile
                    turboModeUsed = true
                    turboBaseApk = extracted.baseApkFile
                    turboSplitApks = extracted.splitApks
                    turboExistingAbis = selectiveStats.existingAbis
                    turboSkippedBytes = selectiveStats.skippedBytes
                    if (selectiveStats.skippedConflicts.isNotEmpty()) {
                        diagListener.onLog("Split conflicts resolved by keeping base (${selectiveStats.skippedConflicts.size} recorded).")
                    }
                    diagListener.onLog(
                        "Turbo Split Streaming ($capturedBundleType): $mergedSplitCount split(s), " +
                            "+${selectiveStats.mergedDexCount} DEX, +${selectiveStats.mergedLibCount} .so, " +
                            "skipped ${selectiveStats.skippedCount} untouched entry(s) " +
                            "(${TurboStreamingEngine.formatBytes(selectiveStats.skippedBytes)} saved on disk)"
                    )
                }
                else -> {
                    val installedSplits = SplitApkMerger.findInstalledSplitFiles(context, inputFile)
                    if (installedSplits.isNotEmpty()) {
                        diagListener.onLog("Detected ${installedSplits.size} installed Split APK(s). Streaming merge...")
                        val selectiveStats = TurboStreamingEngine.extractSelectiveMultiWorkspace(
                            baseApk = inputFile,
                            splitApks = installedSplits,
                            overlayDir = unzippedDir,
                            options = selectiveOptions
                        ) { msg, fraction ->
                            diagListener.onLog(msg)
                            diagListener.onStep(0, 0.12f + fraction * 0.12f)
                        }
                        mergedSplitCount = installedSplits.size
                        capturedBundleType = "installed"
                        capturedSplitNames = installedSplits.map { it.name }
                        capturedMergedDex = selectiveStats.mergedDexCount
                        capturedMergedLib = selectiveStats.mergedLibCount
                        capturedConflicts = selectiveStats.skippedConflicts
                        baseApkForManifest = inputFile
                        turboModeUsed = true
                        turboBaseApk = inputFile
                        turboSplitApks = installedSplits
                        turboExistingAbis = selectiveStats.existingAbis
                        turboSkippedBytes = selectiveStats.skippedBytes
                        if (selectiveStats.skippedConflicts.isNotEmpty()) {
                            diagListener.onLog("Split conflicts resolved by keeping base (${selectiveStats.skippedConflicts.size} recorded).")
                        }
                        diagListener.onLog(
                            "Turbo Split Streaming (installed): $mergedSplitCount split(s), " +
                                "+${selectiveStats.mergedDexCount} DEX, +${selectiveStats.mergedLibCount} .so, " +
                                "skipped ${selectiveStats.skippedCount} untouched entry(s) " +
                                "(${TurboStreamingEngine.formatBytes(selectiveStats.skippedBytes)} saved on disk)"
                        )
                    } else {
                        val selectiveStats = TurboStreamingEngine.extractSelectiveWorkspace(
                            sourceApk = inputFile,
                            overlayDir = unzippedDir,
                            options = selectiveOptions
                        ) { msg, fraction ->
                            diagListener.onLog(msg)
                            diagListener.onStep(0, 0.12f + fraction * 0.12f)
                        }
                        turboModeUsed = true
                        turboBaseApk = inputFile
                        turboSplitApks = emptyList()
                        turboExistingAbis = selectiveStats.existingAbis
                        turboSkippedBytes = selectiveStats.skippedBytes
                        diagListener.onLog(
                            "Turbo Zero-Unpack: extracted ${selectiveStats.extractedCount} editable file(s), " +
                                "skipped ${selectiveStats.skippedCount} untouched entry(s) " +
                                "(${TurboStreamingEngine.formatBytes(selectiveStats.skippedBytes)} saved on disk)"
                        )
                        baseApkForManifest = inputFile
                    }
                }
            }
            val manifestSnapshotFile = File(unzippedDir, "AndroidManifest.xml")
            if (manifestSnapshotFile.exists() && manifestSnapshotFile.isFile) {
                beforeManifestBytes = runCatching { manifestSnapshotFile.readBytes() }.getOrNull()
            }
            val preAxmlReport = beforeManifestBytes?.let { AxmlIntegrityValidator.validate(it) }
            if (preAxmlReport != null) {
                diagListener.onLog("Manifest scan: ${preAxmlReport.summaryLine}")
                preAxmlReport.warnings.forEach { w -> diagListener.onLog("Warning [AXML]: $w") }
                val splitAudit = SplitMergeGuard.audit(
                    requiresSplits = preAxmlReport.requiresSplits,
                    requiredSplitTypes = preAxmlReport.requiredSplitTypes,
                    mergedSplitCount = mergedSplitCount,
                    existingAbis = turboExistingAbis,
                    skippedConflicts = capturedConflicts
                )
                splitAudit.warnings.forEach { w -> diagListener.onLog("Warning [Split]: $w") }
            }
            val hasInternetPerm = beforeManifestBytes?.let { PatchSafetyGuard.manifestContainsInternetPermission(it) }
            val existingLibsByAbi = HashMap<String, MutableSet<String>>()
            var hasCompressedSo = false
            val detectedEngines = runCatching {
                val names = ArrayList<String>()
                fun scanLibNames(apk: File) {
                    java.util.zip.ZipFile(apk).use { z ->
                        val en = z.entries()
                        while (en.hasMoreElements()) {
                            val entry = en.nextElement()
                            val entryName = entry.name
                            if (entryName.startsWith("lib/") && entryName.endsWith(".so", ignoreCase = true)) {
                                if (entry.method != java.util.zip.ZipEntry.STORED) {
                                    hasCompressedSo = true
                                }
                                names.add(entryName)
                                val parts = entryName.split('/')
                                if (parts.size == 3 && parts[1].isNotBlank()) {
                                    existingLibsByAbi.getOrPut(parts[1]) { HashSet() }.add(parts[2])
                                }
                            }
                        }
                    }
                }
                scanLibNames(turboBaseApk)
                for (split in turboSplitApks) {
                    scanLibNames(split)
                }
                PatchSafetyGuard.detectEngines(names)
            }.getOrDefault(emptyList())
            if (detectedEngines.isNotEmpty()) {
                val autoTuneOn = AppPreferences.smartAutoTuneEnabled.value
                val wrapperHint = if (!request.safeLoadWrapper && !autoTuneOn) " (tip: enable Safe Load Wrapper for stability)" else ""
                diagListener.onLog("Detected engine: ${detectedEngines.joinToString(", ")}$wrapperHint")
            }
            currentCoroutineContext().ensureActive()

            // Step 2: Analyze AndroidManifest.xml (zero-ARSC binary AXML first + ApkFile + OS fallback)
            listener.onStep(1, 0.28f)
            listener.onLog("Parsing AndroidManifest.xml...")
            var manifestConfig = ApkUtils.findAppConfig(baseApkForManifest, manifestSnapshotFile.takeIf { it.exists() })
            if (manifestConfig.candidateClasses.isEmpty()) {
                listener.onLog("Retrying manifest scan via Android PackageManager...")
                val pmFallback = ApkUtils.findAppConfigFromPackageManager(context, baseApkForManifest)
                if (pmFallback != null && pmFallback.candidateClasses.isNotEmpty()) {
                    manifestConfig = pmFallback
                    listener.onLog("PackageManager fallback recovered ${pmFallback.candidateClasses.size} component(s).")
                }
            }
            capturedPackage = manifestConfig.packageName
            capturedLabel = manifestConfig.appLabel
            capturedVersion = manifestConfig.versionName
            if (manifestConfig.parseError != null) {
                diagListener.onLog("Warning: manifest parse error: ${manifestConfig.parseError}")
            }
            if (manifestConfig.packageName.isNotBlank()) {
                val sdkInfo = buildString {
                    if (manifestConfig.versionName.isNotBlank()) append(" v${manifestConfig.versionName}")
                    if (manifestConfig.minSdkVersion.isNotBlank()) append(" | minSdk=${manifestConfig.minSdkVersion}")
                    if (manifestConfig.targetSdkVersion.isNotBlank()) append(" | targetSdk=${manifestConfig.targetSdkVersion}")
                }
                listener.onLog("App: ${manifestConfig.packageName}$sdkInfo")
            }
            if (!manifestConfig.applicationName.isNullOrBlank()) {
                listener.onLog("Application: ${manifestConfig.applicationName}")
            }
            if (manifestConfig.launcherActivities.isNotEmpty()) {
                listener.onLog("MAIN/LAUNCHER: ${manifestConfig.launcherActivities.joinToString(", ")}")
            } else if (!manifestConfig.mainActivityName.isNullOrBlank()) {
                listener.onLog("Fallback component: ${manifestConfig.mainActivityName}")
            }

            val autoTuneEnabled = AppPreferences.smartAutoTuneEnabled.value
            val priorProfile = if (manifestConfig.packageName.isNotBlank()) {
                SmartBuildProfileStore.getProfile(context.filesDir, manifestConfig.packageName)
            } else null
            val priorCrashCause = AutoTuneEngine.parseCrashCauseOrNull(priorProfile?.lastCrashCause)
            val autoTune = AutoTuneEngine.compute(
                AutoTuneEngine.AutoTuneInput(
                    enabled = autoTuneEnabled,
                    baseSafeLoadWrapper = request.safeLoadWrapper,
                    baseHookMethod = request.preferredHookMethod,
                    baseForceExtractNativeLibs = request.forceExtractNativeLibs,
                    baseArchMode = request.archMode,
                    baseNormalizedConfigJson = configCheck.normalizedJson,
                    detectedEngines = detectedEngines,
                    hasMultiProcess = preAxmlReport?.hasMultiProcessComponents == true,
                    hasCompressedSo = hasCompressedSo,
                    priorCrashCause = priorCrashCause
                )
            )
            val effectiveSafeLoadWrapper = autoTune.safeLoadWrapper
            val effectiveHookMethod = autoTune.preferredHookMethod
            val effectiveForceExtract = autoTune.forceExtractNativeLibs
            val effectiveArchMode = autoTune.archMode
            val effectiveConfigJson = autoTune.normalizedConfigJson
            if (autoTune.modified) {
                diagListener.onLog(autoTune.summaryLine)
            } else if (autoTuneEnabled) {
                diagListener.onLog("Auto-Tune: defaults verified optimal")
            }
            val configRisks = PatchSafetyGuard.analyzeConfigRisks(effectiveConfigJson, hasInternetPerm)
            configRisks.forEach { risk ->
                diagListener.onLog("Warning [${risk.code}]: ${risk.message}")
            }

            val orderedCandidates = buildList {
                request.preferredTargetClass?.let { add(it) }
                manifestConfig.candidateClasses.forEach { cls ->
                    if (cls != request.preferredTargetClass) add(cls)
                }
            }
            if (!request.preferredTargetClass.isNullOrBlank()) {
                listener.onLog("Manual target override: ${request.preferredTargetClass} (hook=$effectiveHookMethod)")
            }

            if (orderedCandidates.isEmpty()) {
                val errSuffix = manifestConfig.parseError?.let { " ($it)" }.orEmpty()
                throw IllegalStateException("Could not find Application, Activity, or Provider in AndroidManifest.xml$errSuffix.")
            }

            val dexIndex = DexPatcher.indexCandidatesParallel(unzippedDir, orderedCandidates)
            if (dexIndex.orderedDexFiles.isEmpty()) {
                throw IllegalStateException("No DEX files found in APK!")
            }
            BuildTelemetry.update(engineTag = "PARALLEL DEX", progress = 0.35f, entriesTotal = dexIndex.totalClassCount)
            val scanMode = if (dexIndex.scannedInParallel) "parallel" else "direct"
            listener.onLog("Indexed ${dexIndex.orderedDexFiles.size} DEX file(s), ${dexIndex.totalClassCount} classes, ${dexIndex.matchedCandidates.size} concrete candidate(s) [$scanMode ${dexIndex.elapsedMs}ms].")
            if (dexIndex.matchedCandidates.isEmpty()) {
                throw IllegalStateException("No concrete target class from AndroidManifest.xml was found in any DEX file (app might be heavily packed).")
            }
            currentCoroutineContext().ensureActive()

            // Step 3: Fast direct dexlib2 injection (with automatic baksmali/smali fallback)
            listener.onStep(2, 0.42f)
            var hookedClass = ""
            var hookMethod = ""
            var injectedDexFile: File? = null
            var injectedApiLevel: Int? = null
            var usedFastDex = false

            // 3A. Fast path: in-memory dexlib2 patch (only for auto / <clinit> without safe try/catch wrapper)
            if (!effectiveSafeLoadWrapper && (effectiveHookMethod == "auto" || effectiveHookMethod == "clinit")) {
                for (candidate in dexIndex.matchedCandidates) {
                    currentCoroutineContext().ensureActive()
                    listener.onLog("Fast DEX inject: trying ${candidate.className} (${candidate.dexFile.name})...")
                    val tempOut = File(workDir, "fast_${candidate.dexFile.name}")
                    val fastResult = DexDirectInjector.injectIntoDex(
                        dexFile = candidate.dexFile,
                        targetClassName = candidate.className,
                        libName = libInfo.loadLibraryName,
                        apiLevel = candidate.apiLevel,
                        tempOutputDex = tempOut
                    )
                    if (fastResult.success) {
                        hookedClass = candidate.className
                        hookMethod = fastResult.hookMethod
                        injectedDexFile = candidate.dexFile
                        injectedApiLevel = candidate.apiLevel
                        usedFastDex = true
                        val tag = if (fastResult.alreadyInjected) "already present in" else "injected directly into"
                        listener.onLog("Fast DEX success: loadLibrary(\"${libInfo.loadLibraryName}\") $tag $hookedClass::$hookMethod")
                        break
                    } else {
                        listener.onLog("Fast DEX skipped ${candidate.className}: ${fastResult.reason}")
                    }
                }
            } else {
                val modeReason = if (effectiveSafeLoadWrapper) "safe try/catch wrapper enabled" else "preferred method: $effectiveHookMethod"
                listener.onLog("Using Smali multi-hook injector ($modeReason)")
            }

            // 3B. Targeted single-class Smali hook (instant on huge DEXes), with full baksmali fallback
            if (!usedFastDex) {
                listener.onLog("Trying targeted single-class Smali injector...")
                for (candidate in dexIndex.matchedCandidates) {
                    currentCoroutineContext().ensureActive()
                    val singleRes = GadgetInjector.patchSingleClassViaSmali(
                        dexFile = candidate.dexFile,
                        workDir = workDir,
                        targetClassName = candidate.className,
                        libName = libInfo.loadLibraryName,
                        apiLevel = candidate.apiLevel,
                        preferredMethod = effectiveHookMethod,
                        safeWrapper = effectiveSafeLoadWrapper
                    )
                    if (singleRes.success) {
                        hookedClass = candidate.className
                        hookMethod = singleRes.hookMethod
                        injectedDexFile = candidate.dexFile
                        injectedApiLevel = candidate.apiLevel
                        val statusTag = if (singleRes.alreadyInjected) "already present in" else "injected (targeted) into"
                        listener.onLog("Success: loadLibrary(\"${libInfo.loadLibraryName}\") $statusTag $hookedClass::$hookMethod")
                        break
                    } else {
                        listener.onLog("Targeted Smali skipped ${candidate.className}: ${singleRes.reason}")
                    }
                }
            }

            if (injectedDexFile == null) {
                listener.onLog("Running full Smali multi-hook fallback...")
                var disassembledDexFile: File? = null

                for (candidate in dexIndex.matchedCandidates) {
                    currentCoroutineContext().ensureActive()
                    if (disassembledDexFile != candidate.dexFile) {
                        listener.onLog("Disassembling ${candidate.dexFile.name} (API ${candidate.apiLevel}, ${candidate.methodCount} methods)...")
                        smaliDir.deleteRecursively()
                        smaliDir.mkdirs()
                        GadgetInjector.disassembleDex(candidate.dexFile, smaliDir, candidate.apiLevel)
                        disassembledDexFile = candidate.dexFile
                    }

                    val smaliPath = candidate.className.replace('.', '/') + ".smali"
                    val smaliFile = File(smaliDir, smaliPath)
                    if (!smaliFile.exists()) {
                        listener.onLog("Skipping ${candidate.className} (missing smali)")
                        continue
                    }

                    listener.onLog("Trying Smali hook on ${candidate.className} (${candidate.dexFile.name})...")
                    val result = GadgetInjector.injectLoadLibraryWithFallback(
                        smaliFile = smaliFile,
                        libName = libInfo.loadLibraryName,
                        preferredMethod = effectiveHookMethod,
                        safeWrapper = effectiveSafeLoadWrapper
                    )
                    if (result.success) {
                        hookedClass = candidate.className
                        hookMethod = result.hookMethod
                        injectedDexFile = candidate.dexFile
                        injectedApiLevel = candidate.apiLevel
                        val statusTag = if (result.alreadyInjected) "already present in" else "injected into"
                        listener.onLog("Success: loadLibrary(\"${libInfo.loadLibraryName}\") $statusTag $hookedClass::$hookMethod")
                        break
                    } else {
                        listener.onLog("Skipped ${candidate.className}: ${result.reason}")
                    }
                }

                if (injectedDexFile != null) {
                    currentCoroutineContext().ensureActive()
                    listener.onLog("Reassembling ${injectedDexFile.name} (API ${injectedApiLevel ?: "default"})...")
                    val outDex = File(workDir, injectedDexFile.name)
                    GadgetInjector.reassembleDex(smaliDir, outDex, injectedApiLevel)
                    outDex.copyTo(injectedDexFile, overwrite = true)
                    smaliDir.deleteRecursively()
                }
            }

            if (injectedDexFile == null) {
                throw IllegalStateException("Injection failed: Could not patch any candidate class in any DEX file.")
            }

            // Step 3C: Wave 2 Stage 1 — Smali Micro-Patcher Engine (DEX-wide & startup hooks)
            val smaliConfig = request.smaliPatchConfig
            if (smaliConfig != null && !smaliConfig.isEmpty()) {
                currentCoroutineContext().ensureActive()
                listener.onLog("Running Smali Micro-Patcher (${smaliConfig.activeCount()} active rule(s))...")
                val smaliOutcome = SmaliPatchEngine.applyModulesToUnzippedApk(
                    unzippedDir = unzippedDir,
                    workDir = workDir,
                    startupClassName = hookedClass,
                    config = smaliConfig,
                    onLog = { listener.onLog(it) }
                )
                if (smaliOutcome.totalChanges > 0) {
                    val summary = smaliOutcome.appliedByModule.entries.joinToString(", ") { "${it.key}=${it.value}" }
                    listener.onLog("Smali Patcher applied ${smaliOutcome.totalChanges} edit(s) across ${smaliOutcome.modifiedDexCount} DEX file(s) [$summary]")
                    smaliOutcome.diffs.take(5).forEach { d ->
                        listener.onLog("  diff [${d.className}]: ${d.afterLine}")
                    }
                } else {
                    listener.onLog("Smali Patcher: no matching instructions found.")
                }
                smaliOutcome.warnings.forEach { listener.onLog("Warning: $it") }
            }

            // Step 4: Prepare & ELF-validate Frida Gadget binaries
            listener.onStep(3, 0.6f)
            val libDir = File(unzippedDir, "lib").apply { mkdirs() }
            val existingAbis = if (turboModeUsed) {
                turboExistingAbis.toList()
            } else {
                libDir.listFiles()?.filter { it.isDirectory }?.map { it.name }.orEmpty()
            }

            val targetAbis = when {
                request.sourceType == 2 -> {
                    listener.onLog("Built-in mode: targeting armeabi-v7a only.")
                    turboKeepAbis = setOf("armeabi-v7a")
                    cleanupUnselectedAbiDirs(libDir, setOf("armeabi-v7a"), listener)
                    listOf("armeabi-v7a")
                }
                effectiveArchMode == 1 && request.manualArchs.isNotEmpty() -> {
                    listener.onLog("Manual architectures: ${request.manualArchs.joinToString(", ")}")
                    turboKeepAbis = request.manualArchs.toSet()
                    cleanupUnselectedAbiDirs(libDir, request.manualArchs.toSet(), listener)
                    request.manualArchs
                }
                existingAbis.isEmpty() -> {
                    listener.onLog("No existing native libs found; targeting all standard ABIs.")
                    listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
                }
                else -> {
                    listener.onLog("Auto-detected ABIs: ${existingAbis.joinToString(", ")}")
                    existingAbis
                }
            }

            val injectedAbis = mutableListOf<String>()
            for ((index, abi) in targetAbis.withIndex()) {
                currentCoroutineContext().ensureActive()
                val abiDir = File(libDir, abi).apply { mkdirs() }
                val targetLib = File(abiDir, libInfo.fileName)
                var readyFile: File? = null

                when (request.sourceType) {
                    2 -> {
                        listener.onLog("Extracting built-in gadget for $abi...")
                        val tempBuiltIn = File(workDir, "builtin_$abi.so")
                        try {
                            context.assets.open("frida-gadget-17.7.3-android-arm.so").use { input ->
                                FileOutputStream(tempBuiltIn).use { output -> input.copyTo(output) }
                            }
                            readyFile = tempBuiltIn
                        } catch (e: Exception) {
                            listener.onLog("Built-in asset unavailable for $abi: ${e.message}")
                        }
                    }
                    1 -> {
                        val localFile = request.localGadgetPath?.let { File(it) }
                        if (localFile != null && localFile.exists()) {
                            listener.onLog("Validating local gadget for $abi...")
                            readyFile = localFile
                        } else {
                            listener.onLog("Local gadget file missing: ${request.localGadgetPath}")
                        }
                    }
                    else -> {
                        listener.onLog("Preparing Frida Gadget ${request.fridaVersion} for $abi...")
                        val baseProgress = 0.6f + (0.2f * index / targetAbis.size.coerceAtLeast(1))
                        val slice = 0.2f / targetAbis.size.coerceAtLeast(1)
                        readyFile = GadgetDownloader.downloadGadget(context, abi, request.fridaVersion) { msg, fraction ->
                            listener.onLog(msg)
                            listener.onStep(3, baseProgress + fraction * slice)
                        }
                    }
                }

                if (readyFile != null && readyFile.exists()) {
                    val elfError = ElfValidator.validateForAbi(readyFile, abi)
                    if (elfError != null) {
                        listener.onLog("Rejected for $abi: $elfError")
                        continue
                    }

                    readyFile.copyTo(targetLib, overwrite = true)
                    injectedAbis.add(abi)
                    listener.onLog("ELF verified & added: lib/$abi/${libInfo.fileName}")
                    val elfReport = runCatching { ElfAnalyzer.analyze(readyFile, symbolLimit = 0) }.getOrNull()
                    if (elfReport != null && elfReport.isValidElf) {
                        if (!elfReport.is16KbAligned) {
                            listener.onLog("Warning [ELF 16KB]: ${libInfo.fileName} ($abi) PT_LOAD alignment is ${elfReport.minLoadAlign}B (below 16 KB).")
                        }
                        val bundledForAbi = existingLibsByAbi[abi].orEmpty() + libInfo.fileName
                        val missingDeps = ApkIntegrityVerifier.findMissingNeededDependencies(
                            neededLibraries = elfReport.neededLibraries,
                            bundledAbiLibNames = bundledForAbi
                        )
                        if (missingDeps.isNotEmpty()) {
                            listener.onLog(
                                "Warning [DT_NEEDED]: lib/$abi/${libInfo.fileName} requires missing lib(s): " +
                                    missingDeps.joinToString(", ")
                            )
                        }
                    }

                    val userScriptFile = request.embeddedScriptPath?.let { File(it) }
                        ?.takeIf { it.exists() && it.isFile && it.length() > 0L }
                    val effectiveScriptFile: File? = if (request.autoBundleSslUnpinning) {
                        val sslTpl = ScriptStudioEngine.templates.firstOrNull { it.id == "ssl_unpinning" }
                        if (sslTpl != null) {
                            val existingCode = runCatching { userScriptFile?.readText(Charsets.UTF_8) }.getOrNull().orEmpty()
                            val combined = if (existingCode.isBlank()) {
                                ScriptStudioEngine.appendChainedScript("", sslTpl.title, sslTpl.code)
                            } else if (existingCode.contains("SSL Unpinning active")) {
                                existingCode
                            } else {
                                ScriptStudioEngine.appendChainedScript(existingCode, sslTpl.title, sslTpl.code)
                            }
                            File(workDir, "auto_ssl_script.js").apply { writeText(combined, Charsets.UTF_8) }
                        } else {
                            userScriptFile
                        }
                    } else {
                        userScriptFile
                    }

                    val (finalConfigJson, shouldBundleScript) = ConfigValidator.prepareScriptConfig(
                        normalizedJson = effectiveConfigJson,
                        scriptFileName = libInfo.scriptFileName,
                        hasBundledScript = effectiveScriptFile != null
                    )

                    if (finalConfigJson.isNotEmpty()) {
                        File(abiDir, libInfo.configFileName).writeText(finalConfigJson)
                        listener.onLog("Added config: lib/$abi/${libInfo.configFileName}")
                    }
                    if (shouldBundleScript && effectiveScriptFile != null) {
                        val destScript = File(abiDir, libInfo.scriptFileName)
                        effectiveScriptFile.copyTo(destScript, overwrite = true)
                        val note = if (request.autoBundleSslUnpinning) " (includes SSL Unpinning)" else ""
                        listener.onLog("Bundled script: lib/$abi/${libInfo.scriptFileName} (${effectiveScriptFile.length()} bytes)$note")
                    }
                } else {
                    listener.onLog("Skipped $abi (no binary available)")
                }
            }

            if (injectedAbis.isEmpty()) {
                throw IllegalStateException("No valid Frida Gadget binary was injected (check source availability or ELF ABI match).")
            }
            val postAbiCheck = PatchSafetyGuard.checkPartialAbiCoverage(
                existingAbis = existingAbis,
                injectedAbis = injectedAbis,
                safeLoadWrapper = effectiveSafeLoadWrapper
            )
            if (!postAbiCheck.isSafe) {
                throw IllegalStateException(postAbiCheck.blockingError ?: "Injected ABI mismatch.")
            }
            if (postAbiCheck.warning != null) {
                listener.onLog(postAbiCheck.warning)
                if (!effectiveSafeLoadWrapper && existingAbis.isNotEmpty()) {
                    // Prevent Android from picking an unpatched preferred ABI (e.g. arm64-v8a) and throwing UnsatisfiedLinkError
                    val safeKeep = injectedAbis.toSet()
                    turboKeepAbis = safeKeep
                    cleanupUnselectedAbiDirs(libDir, safeKeep, listener)
                    listener.onLog("Trimmed unpatched ABI folder(s) so runtime stays aligned with [${safeKeep.sorted().joinToString(", ")}].")
                }
            }

            // Step 4B: Wave 2 Stage 2 — Universal Payload Lab (Multi-.so, Extra DEX, assets/res/raw overlays)
            val payloadCfg = request.payloadLabConfig
            if (payloadCfg != null && !payloadCfg.isEmpty()) {
                currentCoroutineContext().ensureActive()
                listener.onLog("Running Universal Payload Lab (${payloadCfg.activeCount()} item(s))...")
                val payloadOutcome = PayloadLabEngine.applyToUnzippedApk(
                    unzippedDir = unzippedDir,
                    workDir = workDir,
                    startupClassName = hookedClass,
                    config = payloadCfg,
                    onLog = { listener.onLog(it) }
                )
                listener.onLog(
                    "Payload Lab complete: +${payloadOutcome.injectedSoCount} .so, " +
                        "+${payloadOutcome.injectedDexCount} DEX, " +
                        "+${payloadOutcome.addedOverlayCount}/-${payloadOutcome.deletedOverlayCount} overlay(s)"
                )
                payloadOutcome.warnings.forEach { listener.onLog("Warning: $it") }
            }

            currentCoroutineContext().ensureActive()

            // Optional binary AXML manifest patching (<application> flags & split cleanup)
            val manifestFile = File(unzippedDir, "AndroidManifest.xml")
            if (mergedSplitCount > 0) {
                listener.onLog("Cleaning split APK enforcement flags in AndroidManifest.xml...")
                val splitClean = AxmlPatcher.cleanSplitRequirements(manifestFile)
                when {
                    splitClean.modified -> listener.onLog("Split flags cleaned: ${splitClean.appliedChanges.joinToString(", ")}")
                    splitClean.error != null -> listener.onLog("Warning: split flag cleanup skipped (${splitClean.error})")
                    else -> listener.onLog("No blocking split flags detected.")
                }
            }

            if (effectiveForceExtract || request.enableDebuggable) {
                listener.onLog("Checking binary AndroidManifest.xml flags...")
                val axmlResult = AxmlPatcher.patchApplicationFlags(
                    manifestFile = manifestFile,
                    forceExtractNativeLibs = effectiveForceExtract,
                    enableDebuggable = request.enableDebuggable
                )
                when {
                    axmlResult.modified -> {
                        listener.onLog("Manifest patched: ${axmlResult.appliedChanges.joinToString(", ")}")
                    }
                    axmlResult.error != null -> {
                        listener.onLog("Warning: AXML patch skipped (${axmlResult.error})")
                    }
                    else -> {
                        listener.onLog("Manifest flags already satisfy requested settings.")
                    }
                }
            }

            if (request.trustUserCerts || !request.customCaCertPath.isNullOrBlank() || request.nscDomains.isNotEmpty()) {
                listener.onLog("Applying Network Security Config (User CA + custom CA/domains)...")
                val caBytes = request.customCaCertPath
                    ?.let { File(it) }
                    ?.takeIf { it.exists() && it.isFile }
                    ?.let { runCatching { it.readBytes() }.getOrNull() }
                val nscOutcome = NetworkSecurityPatcher.applyUserCaTrust(
                    unzippedDir = unzippedDir,
                    manifestFile = manifestFile,
                    options = NetworkSecurityPatcher.NetworkSecurityOptions(
                        allowCleartext = true,
                        customCaBytes = caBytes,
                        domains = request.nscDomains
                    )
                )
                nscOutcome.appliedChanges.forEach { listener.onLog("Network config: $it") }
                nscOutcome.warnings.forEach { listener.onLog("Warning: $it") }
                if (nscOutcome.customCaEmbedded) {
                    listener.onLog("Embedded custom CA certificate into res/raw/gadgeter_ca.pem.")
                }
                if (nscOutcome.configuredDomains.isNotEmpty()) {
                    listener.onLog("Configured domain overrides: ${nscOutcome.configuredDomains.joinToString(", ")}")
                }
                if (nscOutcome.userCaConfigured) {
                    listener.onLog("User CA certificates trusted successfully.")
                }
            }

            var finalPackageName = manifestConfig.packageName
            var oldPkgForDeepClone = manifestConfig.packageName
            if (request.clonePackageEnabled && request.clonePackageSuffix.isNotBlank()) {
                listener.onLog("Cloning package with suffix \"${request.clonePackageSuffix}\"...")
                val cloneResult = PackageCloner.clonePackage(manifestFile, request.clonePackageSuffix)
                when {
                    cloneResult.modified -> {
                        oldPkgForDeepClone = cloneResult.oldPackageName.ifBlank { manifestConfig.packageName }
                        finalPackageName = cloneResult.newPackageName
                        listener.onLog(
                            "Cloned: ${cloneResult.oldPackageName} -> ${cloneResult.newPackageName} " +
                                "(providers=${cloneResult.rewrittenAuthorities}, perms=${cloneResult.rewrittenPermissions}, classes=${cloneResult.expandedComponents})"
                        )
                    }
                    cloneResult.error != null -> {
                        listener.onLog("Warning: package clone skipped (${cloneResult.error})")
                    }
                    else -> {
                        listener.onLog("Package already uses suffix ${request.clonePackageSuffix}.")
                    }
                }
            }

            val hasDeepCloneEdits = request.clonePackageEnabled ||
                !request.cloneAppLabel.isNullOrBlank() ||
                !request.cloneVersionName.isNullOrBlank() ||
                request.cloneVersionCode != null ||
                !request.cloneCustomIconPath.isNullOrBlank()
            if (hasDeepCloneEdits) {
                val customIconBytes = request.cloneCustomIconPath
                    ?.let { File(it) }
                    ?.takeIf { it.exists() && it.isFile }
                    ?.let { runCatching { it.readBytes() }.getOrNull() }
                val deepResult = DeepCloneEngine.applyDeepClone(
                    unzippedDir = unzippedDir,
                    manifestFile = manifestFile,
                    oldPackageName = oldPkgForDeepClone,
                    newPackageName = finalPackageName,
                    options = DeepCloneEngine.DeepCloneOptions(
                        suffix = request.clonePackageSuffix,
                        newAppLabel = request.cloneAppLabel,
                        newVersionName = request.cloneVersionName,
                        newVersionCode = request.cloneVersionCode,
                        stripSharedUserId = request.cloneStripSharedUserId,
                        isolateTaskAndProcess = request.cloneIsolateTaskProcess,
                        customIconPngBytes = customIconBytes
                    )
                )
                deepResult.appliedChanges.forEach { listener.onLog("Deep Clone: $it") }
                deepResult.warnings.forEach { listener.onLog("Warning: $it") }
                if (!request.cloneAppLabel.isNullOrBlank()) {
                    capturedLabel = request.cloneAppLabel
                }
                if (!request.cloneVersionName.isNullOrBlank()) {
                    capturedVersion = request.cloneVersionName
                }
            }

            // Wave 2 Stage 3 — Binary Manifest Surgeon & Privacy Editor (captured in Manifest Diff)
            val surgeonCfg = request.manifestSurgeonConfig
            if (surgeonCfg != null && !surgeonCfg.isEmpty()) {
                currentCoroutineContext().ensureActive()
                listener.onLog("Running Manifest Surgeon (${surgeonCfg.activeCount()} rule(s))...")
                val surgeonOutcome = ManifestSurgeonEngine.applyToManifest(manifestFile, surgeonCfg)
                surgeonOutcome.appliedChanges.forEach { listener.onLog("Manifest Surgeon: $it") }
                surgeonOutcome.warnings.forEach { listener.onLog("Warning: $it") }
            }

            if (manifestFile.exists() && manifestFile.isFile) {
                afterManifestBytes = runCatching { manifestFile.readBytes() }.getOrNull()
            }
            val postAxmlReport = afterManifestBytes?.let { AxmlIntegrityValidator.validate(it) }
            if (postAxmlReport != null) {
                if (!postAxmlReport.isValid && preAxmlReport?.isValid == true && beforeManifestBytes != null) {
                    diagListener.onLog("ERROR [AXML]: Manifest patch broke structure (${postAxmlReport.errors.joinToString("; ")}). Rolling back to original AndroidManifest.xml!")
                    manifestFile.writeBytes(beforeManifestBytes)
                    afterManifestBytes = beforeManifestBytes
                } else if (!postAxmlReport.isValid) {
                    diagListener.onLog("Warning [AXML]: Output manifest reported issue(s): ${postAxmlReport.errors.joinToString("; ")}")
                } else {
                    diagListener.onLog("Post-patch ${postAxmlReport.summaryLine}")
                }
            }
            val manifestDiff = ManifestDiffBuilder.buildDiff(beforeManifestBytes, afterManifestBytes)
            if (manifestDiff.addedCount > 0 || manifestDiff.removedCount > 0) {
                diagListener.onLog("Manifest diff: +${manifestDiff.addedCount} / -${manifestDiff.removedCount} line(s)")
            }

            // Step 5: Repackage APK with 4B/16KB alignment (Turbo Zero-Unpack streaming for single APKs)
            listener.onStep(4, 0.8f)
            val repackedZip = File(workDir, "repacked.apk")
            if (turboModeUsed) {
                diagListener.onLog("Turbo Max repack (256KB raw passthrough, 4B/16KB alignment)...")
                val deletedOverlays = request.payloadLabConfig?.overlays
                    ?.filter { it.action == PayloadLabEngine.OverlayAction.DELETE }
                    ?.map { it.targetPath }
                    ?.toSet()
                    .orEmpty()
                val repackStats = TurboStreamingEngine.repackMultiStreaming(
                    baseApk = turboBaseApk,
                    splitApks = turboSplitApks,
                    overlayDir = unzippedDir,
                    outputApk = repackedZip,
                    keepAbis = turboKeepAbis,
                    deletedEntryPaths = deletedOverlays
                ) { msg, fraction ->
                    diagListener.onLog(msg)
                    diagListener.onStep(4, 0.8f + fraction * 0.1f)
                }
                val modeTag = if (repackStats.usedRawPassthrough) "RAW-MAX" else "STREAM"
                BuildTelemetry.update(
                    engineTag = modeTag,
                    progress = 0.9f,
                    throughputMbPerSec = repackStats.throughputMbPerSec,
                    entriesProcessed = repackStats.copiedFromSourceCount + repackStats.replacedOrAddedCount,
                    entriesTotal = repackStats.copiedFromSourceCount + repackStats.replacedOrAddedCount
                )
                val rateLabel = if (repackStats.throughputMbPerSec > 0.0) {
                    String.format(java.util.Locale.US, "%.1f MB/s", repackStats.throughputMbPerSec)
                } else ""
                val savedLabel = if (repackStats.rawBytesSavedFromRecompress > 0L) {
                    ", ${TurboStreamingEngine.formatBytes(repackStats.rawBytesSavedFromRecompress)} zero-recompress"
                } else ""
                diagListener.onLog(
                    "[$modeTag ${repackStats.elapsedMs}ms $rateLabel] ${repackStats.copiedFromSourceCount} untouched + " +
                        "${repackStats.replacedOrAddedCount} patched (stripped ${repackStats.deletedOrStrippedCount}$savedLabel)"
                )
            } else {
                diagListener.onLog("Repacking APK with 16KB native lib alignment...")
                ApkUtils.zip(unzippedDir, repackedZip, object : ApkUtils.ProgressListener {
                    override fun onProgress(msg: String, fraction: Float) {
                        diagListener.onLog(msg)
                        diagListener.onStep(4, 0.8f + fraction * 0.1f)
                    }
                })
            }
            // Release extracted bundle APKs immediately before signing writes finalApk
            if (bundleDir.exists()) {
                runCatching { bundleDir.deleteRecursively() }
            }
            currentCoroutineContext().ensureActive()

            // Phase 1 Post-Build Integrity Verifier (alignment, duplicates, DEX magic, ABI coverage)
            val integrityReport = ApkIntegrityVerifier.verifyApk(
                apkFile = repackedZip,
                expectedLibFileName = libInfo.fileName,
                check16KbAlignment = true
            )
            diagListener.onLog(integrityReport.summaryLine)
            integrityReport.warnings.take(8).forEach { w ->
                diagListener.onLog("Warning [Integrity]: $w")
            }
            if (!integrityReport.isValid) {
                throw IllegalStateException(
                    "Post-build APK integrity check failed: ${integrityReport.errors.joinToString("; ")}"
                )
            }

            // Step 6: Sign with bound or active persistent identity & verify with ApkVerifier
            listener.onStep(5, 0.9f)
            val resolvedId = ApkSignerUtil.resolveIdentity(context, finalPackageName, manifestConfig.packageName)
            val fingerprint = KeystoreProfileStore.certFingerprint(resolvedId.certificate, "SHA-256").take(23) + "…"
            val bindingNote = resolvedId.matchedBindingPackage?.let { " [bound:$it]" }.orEmpty()
            diagListener.onLog("Signing APK with \"${resolvedId.label}\"$bindingNote (v1/v2/v3, cert=$fingerprint)...")

            val outputFileName = buildOutputFileName(manifestConfig)
            val outputDir = File(context.cacheDir, "output").apply { mkdirs() }
            outputDir.listFiles()?.forEach { it.delete() }
            val finalApk = File(outputDir, outputFileName)

            ApkSignerUtil.signApkForPackage(
                context = context,
                inputApk = repackedZip,
                outputApk = finalApk,
                packageName = finalPackageName,
                fallbackPackageName = manifestConfig.packageName
            )
            // Free intermediate unsigned repacked APK immediately to minimize peak disk usage
            if (repackedZip.exists()) {
                runCatching { repackedZip.delete() }
            }

            diagListener.onLog("Verifying output APK signature...")
            val verifyResult = ApkSignerUtil.verifyApk(finalApk)
            if (!verifyResult.isVerified) {
                throw IllegalStateException("APK signature verification failed: ${verifyResult.errors.joinToString("; ")}")
            }

            val sizeMb = finalApk.length() / (1024f * 1024f)
            diagListener.onLog(
                String.format(
                    java.util.Locale.US,
                    "Verified (%s) | Identity: %s | Output: %s (%.1f MB)",
                    verifyResult.schemes.joinToString("/").ifBlank { "signed" },
                    resolvedId.label,
                    finalApk.name,
                    sizeMb
                )
            )

            capturedPackage = finalPackageName
            capturedHookClass = hookedClass
            capturedHookMethod = hookMethod
            capturedDexName = injectedDexFile.name
            capturedAbis = injectedAbis.toList()

            PatchDiagnosticsStore.save(
                context,
                ManifestDiffBuilder.DiagnosticPayload(
                    timestampMillis = System.currentTimeMillis(),
                    success = true,
                    packageName = capturedPackage,
                    appLabel = capturedLabel,
                    versionName = capturedVersion,
                    hookedClass = capturedHookClass,
                    hookMethod = capturedHookMethod,
                    dexName = capturedDexName,
                    injectedAbis = capturedAbis,
                    bundleType = capturedBundleType,
                    mergedSplitNames = capturedSplitNames,
                    mergedDexCount = capturedMergedDex,
                    mergedLibCount = capturedMergedLib,
                    skippedConflicts = capturedConflicts,
                    signatureSchemes = verifyResult.schemes,
                    verified = verifyResult.isVerified,
                    logs = capturedLogs.toList(),
                    diff = manifestDiff
                )
            )

            BuildTelemetry.finish("DONE")
            listener.onStep(6, 1.0f)
            val report = PatchReport(
                outputApk = finalApk,
                packageName = finalPackageName,
                appLabel = capturedLabel,
                versionName = capturedVersion,
                hookedClass = hookedClass,
                hookMethod = hookMethod,
                dexName = injectedDexFile.name,
                injectedAbis = injectedAbis,
                mergedSplitCount = mergedSplitCount,
                signatureSchemes = verifyResult.schemes,
                verified = verifyResult.isVerified,
                splitConflictsCount = capturedConflicts.size,
                manifestAddedLines = manifestDiff.addedCount,
                manifestRemovedLines = manifestDiff.removedCount,
                turboModeUsed = turboModeUsed,
                skippedUntouchedBytes = turboSkippedBytes
            )
            PatchStorage.recordReport(context, report)
            SmartBuildProfileStore.recordProfile(
                storeDir = context.filesDir,
                profile = SmartBuildProfileStore.BuildProfile(
                    packageName = finalPackageName,
                    preferredHookMethod = effectiveHookMethod,
                    safeLoadWrapper = effectiveSafeLoadWrapper,
                    forceExtractNativeLibs = effectiveForceExtract,
                    archMode = effectiveArchMode,
                    lastStatus = "VERIFIED_OK",
                    lastCrashCause = ""
                )
            )
            report
        } catch (ce: CancellationException) {
            BuildTelemetry.finish("CANCELLED")
            diagListener.onLog("Operation cancelled by user.")
            throw ce
        } catch (e: Exception) {
            BuildTelemetry.finish("FAILED")
            capturedLogs.add("ERROR: ${e.message ?: e.javaClass.simpleName}")
            val manifestFile = File(unzippedDir, "AndroidManifest.xml")
            if (afterManifestBytes == null && manifestFile.exists() && manifestFile.isFile) {
                afterManifestBytes = runCatching { manifestFile.readBytes() }.getOrNull()
            }
            val partialDiff = if (beforeManifestBytes != null && afterManifestBytes != null) {
                runCatching { ManifestDiffBuilder.buildDiff(beforeManifestBytes, afterManifestBytes) }.getOrNull()
            } else null
            PatchDiagnosticsStore.save(
                context,
                ManifestDiffBuilder.DiagnosticPayload(
                    timestampMillis = System.currentTimeMillis(),
                    success = false,
                    errorMessage = e.message ?: e.javaClass.simpleName,
                    packageName = capturedPackage,
                    appLabel = capturedLabel,
                    versionName = capturedVersion,
                    hookedClass = capturedHookClass,
                    hookMethod = capturedHookMethod,
                    dexName = capturedDexName,
                    injectedAbis = capturedAbis,
                    bundleType = capturedBundleType,
                    mergedSplitNames = capturedSplitNames,
                    mergedDexCount = capturedMergedDex,
                    mergedLibCount = capturedMergedLib,
                    skippedConflicts = capturedConflicts,
                    signatureSchemes = emptyList(),
                    verified = false,
                    logs = capturedLogs.toList(),
                    diff = partialDiff
                )
            )
            throw e
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun cleanupUnselectedAbiDirs(
        libDir: File,
        keepAbis: Set<String>,
        listener: Listener
    ) {
        val dirs = libDir.listFiles()?.filter { it.isDirectory } ?: return
        for (dir in dirs) {
            if (dir.name !in keepAbis) {
                val removed = dir.deleteRecursively()
                if (removed) {
                    listener.onLog("Removed conflicting ABI folder: ${dir.name}")
                }
            }
        }
    }

    private fun buildOutputFileName(config: ApkUtils.AppConfig): String {
        val base = config.appLabel.ifBlank {
            config.packageName.substringAfterLast('.').ifBlank { "patched_app" }
        }
        val safeBase = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_').ifBlank { "patched_app" }
        val safeVer = config.versionName.replace(Regex("[^A-Za-z0-9._-]"), "_").trim('_')
        return if (safeVer.isNotBlank()) "${safeBase}_v${safeVer}_gadget.apk" else "${safeBase}_gadget.apk"
    }
}
