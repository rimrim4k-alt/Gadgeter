package top.wsdx233.gadgeter.patcher

import top.wsdx233.gadgeter.util.CrashLogAnalyzer
import top.wsdx233.gadgeter.util.SmartBuildProfileStore

/**
 * Pure-Kotlin Zero-Config Smart Auto-Tune Autopilot.
 *
 * Automatically chooses the safest, highest-compatibility build settings for apps
 * and heavy games so ordinary users do not have to configure hook timing, safe wrappers,
 * native library extraction, or `on_load` flags manually.
 */
object AutoTuneEngine {

    data class AutoTuneInput(
        val enabled: Boolean,
        val baseSafeLoadWrapper: Boolean,
        val baseHookMethod: String,
        val baseForceExtractNativeLibs: Boolean,
        val baseArchMode: Int,
        val baseNormalizedConfigJson: String,
        val detectedEngines: List<String> = emptyList(),
        val hasMultiProcess: Boolean = false,
        val hasCompressedSo: Boolean = false,
        val priorCrashCause: CrashLogAnalyzer.Cause? = null
    )

    data class AutoTuneDecision(
        val safeLoadWrapper: Boolean,
        val preferredHookMethod: String,
        val forceExtractNativeLibs: Boolean,
        val archMode: Int,
        val normalizedConfigJson: String,
        val appliedRules: List<String>
    ) {
        val modified: Boolean get() = appliedRules.isNotEmpty()
        val summaryLine: String
            get() = if (appliedRules.isEmpty()) {
                "Auto-Tune: defaults already optimal"
            } else {
                "Auto-Tune applied: ${appliedRules.joinToString(" · ")}"
            }
    }

    fun compute(input: AutoTuneInput): AutoTuneDecision {
        if (!input.enabled) {
            return AutoTuneDecision(
                safeLoadWrapper = input.baseSafeLoadWrapper,
                preferredHookMethod = input.baseHookMethod,
                forceExtractNativeLibs = input.baseForceExtractNativeLibs,
                archMode = input.baseArchMode,
                normalizedConfigJson = input.baseNormalizedConfigJson,
                appliedRules = emptyList()
            )
        }

        var safeWrapper = input.baseSafeLoadWrapper
        var hookMethod = input.baseHookMethod.ifBlank { "auto" }
        var forceExtract = input.baseForceExtractNativeLibs
        var archMode = input.baseArchMode
        var configJson = input.baseNormalizedConfigJson
        val rules = mutableListOf<String>()

        val hasEngine = input.detectedEngines.isNotEmpty()
        val isAutoHook = hookMethod == "auto"

        // 1. Heavy game / cross-platform engine safety defaults
        if (hasEngine) {
            if (!safeWrapper) {
                safeWrapper = true
                rules.add("safeWrapper=on (${input.detectedEngines.first()})")
            }
            if (isAutoHook) {
                hookMethod = "attachBaseContext"
                rules.add("hook=attachBaseContext (engine)")
            }
            if (!forceExtract) {
                forceExtract = true
                rules.add("extractNativeLibs=on (engine)")
            }
        }

        // 2. Multi-process app safety defaults (:remote / :push / :webview)
        if (input.hasMultiProcess) {
            if (!safeWrapper) {
                safeWrapper = true
                rules.add("safeWrapper=on (multi-process)")
            }
            if (hookMethod == "auto") {
                hookMethod = "attachBaseContext"
                rules.add("hook=attachBaseContext (multi-process)")
            }
        }

        // 3. Compressed .so safety
        if (input.hasCompressedSo && !forceExtract) {
            forceExtract = true
            rules.add("extractNativeLibs=on (compressed .so)")
        }

        // 4. Prevent launch freeze / ANR caused by "on_load": "wait"
        if (configJson.isNotBlank() && Regex(""""on_load"\s*:\s*"wait"""").containsMatchIn(configJson)) {
            val rewritten = SmartBuildProfileStore.rewriteOnLoadToResume(configJson)
            if (rewritten != configJson) {
                configJson = rewritten
                rules.add("on_load=resume")
            }
        }

        // 5. Recall previous crash cause for this exact package and apply its safe preset automatically
        val priorPreset = input.priorCrashCause?.let { SmartBuildProfileStore.suggestFix(it) }
        if (priorPreset != null) {
            priorPreset.setHookMethod?.let { h ->
                if (hookMethod != h) {
                    hookMethod = h
                    rules.add("hook=$h (prior crash)")
                }
            }
            priorPreset.setSafeLoadWrapper?.let { s ->
                if (s && !safeWrapper) {
                    safeWrapper = true
                    rules.add("safeWrapper=on (prior crash)")
                }
            }
            priorPreset.setForceExtractNativeLibs?.let { e ->
                if (e && !forceExtract) {
                    forceExtract = true
                    rules.add("extractNativeLibs=on (prior crash)")
                }
            }
            if (priorPreset.setArchModeAuto && archMode != 0) {
                archMode = 0
                rules.add("archMode=auto (prior crash)")
            }
            if (priorPreset.switchOnLoadToResume && configJson.isNotBlank()) {
                val rewritten = SmartBuildProfileStore.rewriteOnLoadToResume(configJson)
                if (rewritten != configJson) {
                    configJson = rewritten
                    rules.add("on_load=resume (prior crash)")
                }
            }
        }

        return AutoTuneDecision(
            safeLoadWrapper = safeWrapper,
            preferredHookMethod = hookMethod,
            forceExtractNativeLibs = forceExtract,
            archMode = archMode,
            normalizedConfigJson = configJson,
            appliedRules = rules
        )
    }

    fun parseCrashCauseOrNull(rawName: String?): CrashLogAnalyzer.Cause? {
        if (rawName.isNullOrBlank()) return null
        return CrashLogAnalyzer.Cause.entries.firstOrNull { it.name == rawName.trim() }
            ?.takeIf { it != CrashLogAnalyzer.Cause.NONE_FOUND }
    }
}
