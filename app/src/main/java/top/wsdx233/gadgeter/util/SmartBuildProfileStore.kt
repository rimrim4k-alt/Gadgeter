package top.wsdx233.gadgeter.util

import java.io.File

/**
 * Pure-Kotlin Smart Build Profile Memory & Crash-Feedback Fix Engine (Phase 3).
 *
 * Remembers the exact build settings used for each package (no `org.json` dependency so
 * it stays 100% JVM unit-testable) and translates `CrashLogAnalyzer.Cause` results into
 * safe, 1-tap rebuild presets (`Apply Recommended Fix`).
 */
object SmartBuildProfileStore {

    private const val STORE_FILE = "smart_build_profiles.tsv"
    private const val MAX_PROFILES = 64

    data class BuildProfile(
        val packageName: String,
        val preferredHookMethod: String = "auto",
        val safeLoadWrapper: Boolean = false,
        val forceExtractNativeLibs: Boolean = true,
        val archMode: Int = 0,
        val lastStatus: String = "BUILT",
        val lastCrashCause: String = "",
        val updatedAtMillis: Long = System.currentTimeMillis()
    )

    data class FixPreset(
        val cause: CrashLogAnalyzer.Cause,
        val summary: String,
        val setHookMethod: String? = null,
        val setSafeLoadWrapper: Boolean? = null,
        val setForceExtractNativeLibs: Boolean? = null,
        val setArchModeAuto: Boolean = false,
        val switchOnLoadToResume: Boolean = false
    ) {
        val hasChanges: Boolean
            get() = setHookMethod != null ||
                setSafeLoadWrapper != null ||
                setForceExtractNativeLibs != null ||
                setArchModeAuto ||
                switchOnLoadToResume
    }

    /**
     * Converts a detected launch crash cause into a concrete, safe rebuild preset.
     */
    fun suggestFix(cause: CrashLogAnalyzer.Cause): FixPreset? = when (cause) {
        CrashLogAnalyzer.Cause.ABI_MISMATCH -> FixPreset(
            cause = cause,
            summary = "Switch ABI mode to Auto + force extractNativeLibs + Safe Load Wrapper",
            setSafeLoadWrapper = true,
            setForceExtractNativeLibs = true,
            setArchModeAuto = true
        )
        CrashLogAnalyzer.Cause.MISSING_NATIVE_LIB -> FixPreset(
            cause = cause,
            summary = "Enable force extractNativeLibs + Safe Load Wrapper + Auto ABI",
            setSafeLoadWrapper = true,
            setForceExtractNativeLibs = true,
            setArchModeAuto = true
        )
        CrashLogAnalyzer.Cause.ALIGNMENT_16KB -> FixPreset(
            cause = cause,
            summary = "Enable force extractNativeLibs (avoids direct mmap page-size fault)",
            setForceExtractNativeLibs = true
        )
        CrashLogAnalyzer.Cause.CLASS_OR_DEX_ERROR -> FixPreset(
            cause = cause,
            summary = "Move hook from <clinit> to attachBaseContext + enable Safe Load Wrapper",
            setHookMethod = "attachBaseContext",
            setSafeLoadWrapper = true
        )
        CrashLogAnalyzer.Cause.NATIVE_SIGNAL -> FixPreset(
            cause = cause,
            summary = "Defer hook to attachBaseContext + Safe Load Wrapper + extractNativeLibs",
            setHookMethod = "attachBaseContext",
            setSafeLoadWrapper = true,
            setForceExtractNativeLibs = true
        )
        CrashLogAnalyzer.Cause.CONFIG_OR_SOCKET -> FixPreset(
            cause = cause,
            summary = "Switch gadget config on_load from \"wait\" to \"resume\"",
            switchOnLoadToResume = true
        )
        CrashLogAnalyzer.Cause.SECURITY_EXCEPTION -> FixPreset(
            cause = cause,
            summary = "Enable Safe Load Wrapper so optional library load errors do not exit launch",
            setSafeLoadWrapper = true
        )
        CrashLogAnalyzer.Cause.MISSING_RESOURCE,
        CrashLogAnalyzer.Cause.UNKNOWN_CRASH,
        CrashLogAnalyzer.Cause.NONE_FOUND -> null
    }

    /**
     * Applies a [FixPreset] directly to Gadgeter's live workshop cache files so the next
     * build automatically uses the safer settings. Returns the list of applied setting names.
     */
    fun applyFixToCache(cacheDir: File, preset: FixPreset): List<String> {
        if (!preset.hasChanges) return emptyList()
        cacheDir.mkdirs()
        val applied = mutableListOf<String>()

        preset.setHookMethod?.let { hook ->
            File(cacheDir, "gadget_preferred_hook.txt").writeText(hook)
            applied.add("hook=$hook")
        }
        preset.setSafeLoadWrapper?.let { safe ->
            File(cacheDir, "gadget_safe_wrapper.txt").writeText(safe.toString())
            applied.add("safeLoadWrapper=$safe")
        }
        preset.setForceExtractNativeLibs?.let { extract ->
            File(cacheDir, "gadget_force_extract_libs.txt").writeText(extract.toString())
            applied.add("extractNativeLibs=$extract")
        }
        if (preset.setArchModeAuto) {
            File(cacheDir, "gadget_arch_mode.txt").writeText("0")
            applied.add("archMode=auto")
        }
        if (preset.switchOnLoadToResume) {
            val cfgFile = File(cacheDir, "gadget_config.json")
            if (cfgFile.exists() && cfgFile.isFile) {
                val raw = cfgFile.readText(Charsets.UTF_8)
                val updated = rewriteOnLoadToResume(raw)
                if (updated != raw) {
                    cfgFile.writeText(updated, Charsets.UTF_8)
                    applied.add("on_load=resume")
                }
            }
        }
        return applied
    }

    fun rewriteOnLoadToResume(rawJson: String): String =
        rawJson.replace(Regex(""""on_load"\s*:\s*"wait""""), "\"on_load\": \"resume\"")

    // --- Pure-Kotlin TSV persistence ---

    fun recordProfile(storeDir: File, profile: BuildProfile) {
        if (profile.packageName.isBlank()) return
        runCatching {
            storeDir.mkdirs()
            val all = loadAll(storeDir).toMutableMap()
            all[profile.packageName] = profile
            val trimmed = all.values
                .sortedByDescending { it.updatedAtMillis }
                .take(MAX_PROFILES)
            File(storeDir, STORE_FILE).writeText(serialize(trimmed), Charsets.UTF_8)
        }
    }

    fun recordCrash(storeDir: File, packageName: String, cause: CrashLogAnalyzer.Cause) {
        if (packageName.isBlank() || cause == CrashLogAnalyzer.Cause.NONE_FOUND) return
        val existing = getProfile(storeDir, packageName) ?: BuildProfile(packageName = packageName)
        recordProfile(
            storeDir,
            existing.copy(
                lastStatus = "CRASHED",
                lastCrashCause = cause.name,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    fun getProfile(storeDir: File, packageName: String): BuildProfile? {
        if (packageName.isBlank()) return null
        return loadAll(storeDir)[packageName]
    }

    fun loadAll(storeDir: File): Map<String, BuildProfile> {
        val file = File(storeDir, STORE_FILE)
        if (!file.exists() || !file.isFile) return emptyMap()
        return runCatching {
            deserialize(file.readText(Charsets.UTF_8)).associateBy { it.packageName }
        }.getOrDefault(emptyMap())
    }

    fun serialize(profiles: Collection<BuildProfile>): String = buildString {
        for (p in profiles) {
            append(clean(p.packageName)).append('\t')
            append(clean(p.preferredHookMethod)).append('\t')
            append(p.safeLoadWrapper).append('\t')
            append(p.forceExtractNativeLibs).append('\t')
            append(p.archMode).append('\t')
            append(clean(p.lastStatus)).append('\t')
            append(clean(p.lastCrashCause)).append('\t')
            append(p.updatedAtMillis).append('\n')
        }
    }

    fun deserialize(raw: String): List<BuildProfile> {
        val result = ArrayList<BuildProfile>()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val cols = line.split('\t')
            if (cols.size < 8) continue
            val pkg = cols[0].trim()
            if (pkg.isEmpty()) continue
            result.add(
                BuildProfile(
                    packageName = pkg,
                    preferredHookMethod = cols[1].ifBlank { "auto" },
                    safeLoadWrapper = cols[2].toBooleanStrictOrNull() ?: false,
                    forceExtractNativeLibs = cols[3].toBooleanStrictOrNull() ?: true,
                    archMode = cols[4].toIntOrNull() ?: 0,
                    lastStatus = cols[5].ifBlank { "BUILT" },
                    lastCrashCause = cols[6],
                    updatedAtMillis = cols[7].toLongOrNull() ?: 0L
                )
            )
        }
        return result
    }

    private fun clean(s: String): String = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()
}
