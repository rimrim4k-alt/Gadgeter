package top.wsdx233.gadgeter.patcher

import top.wsdx233.gadgeter.util.CrashLogAnalyzer
import top.wsdx233.gadgeter.util.SmartBuildProfileStore

/**
 * Pure-Kotlin Pre-Build Smart Compatibility Checker.
 *
 * Evaluates APK / bundle structure, ABI overlap against the host device, binary manifest
 * health, split requirements, heavy game frameworks, compressed native libs, and past
 * crash history so users get a clear, honest compatibility score before building.
 */
object PreBuildCompatibilityChecker {

    enum class Level { HIGH, MODERATE, LIMITED }
    enum class Severity { OK, INFO, WARN, CRITICAL }

    data class Finding(
        val severity: Severity,
        val message: String
    )

    data class CompatibilityInput(
        val isBundle: Boolean,
        val splitCount: Int,
        val dexCount: Int,
        val existingAbis: List<String>,
        val deviceAbis: List<String>,
        val applicationClass: String?,
        val candidateCount: Int,
        val packerHint: String? = null,
        val frameworks: List<String> = emptyList(),
        val hasCompressedSo: Boolean = false,
        val axmlValid: Boolean = true,
        val hasMultiProcess: Boolean = false,
        val requiresSplits: Boolean = false,
        val duplicateAuthoritiesCount: Int = 0,
        val priorCrashCause: CrashLogAnalyzer.Cause? = null
    )

    data class CompatibilityReport(
        val score: Int,
        val level: Level,
        val findings: List<Finding>,
        val autoTuneNote: String
    ) {
        val levelName: String
            get() = when (level) {
                Level.HIGH -> "HIGH"
                Level.MODERATE -> "MEDIUM"
                Level.LIMITED -> "LOW"
            }
    }

    fun evaluate(input: CompatibilityInput): CompatibilityReport {
        var score = 95
        val findings = mutableListOf<Finding>()
        val autoActions = mutableListOf<String>()

        if (!input.axmlValid) {
            score -= 30
            findings.add(Finding(Severity.CRITICAL, "Binary AndroidManifest.xml has structural issues"))
        }

        if (!input.packerHint.isNullOrBlank()) {
            val isStrict = input.packerHint.contains("Pairip", ignoreCase = true)
            score -= if (isStrict) 45 else 35
            findings.add(Finding(Severity.WARN, "Protected/stub layout detected (${input.packerHint}) — compatibility may be limited"))
        }

        if (input.existingAbis.isNotEmpty() && input.deviceAbis.isNotEmpty()) {
            val overlap = input.existingAbis.intersect(input.deviceAbis.toSet())
            if (overlap.isEmpty()) {
                score -= 40
                findings.add(
                    Finding(
                        Severity.CRITICAL,
                        "ABI mismatch: APK has [${input.existingAbis.joinToString(", ")}], device expects [${input.deviceAbis.joinToString(", ")}]"
                    )
                )
            } else {
                findings.add(Finding(Severity.OK, "ABI match verified: ${overlap.sorted().joinToString(", ")}"))
            }
        } else if (input.existingAbis.isEmpty()) {
            findings.add(Finding(Severity.INFO, "No bundled native libs (pure Java/Kotlin APK)"))
        }

        if (input.requiresSplits && !input.isBundle && input.splitCount == 0) {
            score -= 25
            findings.add(Finding(Severity.WARN, "Manifest declares required Split APKs, but no splits were found"))
        } else if (input.isBundle || input.splitCount > 0) {
            score -= 4
            findings.add(Finding(Severity.INFO, "Split APKs detected (${input.splitCount}) — auto-merge enabled"))
        }

        if (!input.isBundle && input.dexCount == 0) {
            score -= 45
            findings.add(Finding(Severity.CRITICAL, "No root classes*.dex files detected"))
        }

        if (!input.isBundle && input.candidateCount == 0) {
            score -= 25
            findings.add(Finding(Severity.CRITICAL, "No launchable entry class found in manifest"))
        } else if (!input.isBundle && input.applicationClass.isNullOrBlank()) {
            score -= 6
            findings.add(Finding(Severity.INFO, "No custom Application class — Activity hook will be used"))
        }

        if (input.duplicateAuthoritiesCount > 0) {
            score -= 10
            findings.add(Finding(Severity.WARN, "${input.duplicateAuthoritiesCount} duplicate provider authority entry(s)"))
        }

        if (input.frameworks.isNotEmpty()) {
            val joined = input.frameworks.joinToString(", ")
            findings.add(Finding(Severity.INFO, "Engine/framework: $joined"))
            if (input.frameworks.any { it.contains("Unity", true) || it.contains("Flutter", true) || it.contains("Unreal", true) }) {
                score -= 5
            }
            autoActions.add("safeWrapper + attachBaseContext + extractNativeLibs")
        }

        if (input.hasMultiProcess) {
            findings.add(Finding(Severity.INFO, "Multi-process components detected"))
            autoActions.add("multi-process safe hook")
        }

        if (input.hasCompressedSo) {
            findings.add(Finding(Severity.INFO, "Compressed .so libraries detected"))
            autoActions.add("extractNativeLibs=on")
        }

        if (input.priorCrashCause != null && input.priorCrashCause != CrashLogAnalyzer.Cause.NONE_FOUND) {
            score -= 12
            val preset = SmartBuildProfileStore.suggestFix(input.priorCrashCause)
            findings.add(Finding(Severity.WARN, "Previous launch exit recorded: ${input.priorCrashCause.name}"))
            if (preset != null) {
                autoActions.add("auto-apply fix for ${input.priorCrashCause.name}")
            }
        }

        val clamped = score.coerceIn(5, 100)
        val level = when {
            clamped >= 75 -> Level.HIGH
            clamped >= 45 -> Level.MODERATE
            else -> Level.LIMITED
        }
        val autoNote = if (autoActions.isEmpty()) {
            "Autopilot ready: standard safe defaults apply"
        } else {
            "Autopilot will auto-apply: ${autoActions.distinct().joinToString(" · ")}"
        }

        return CompatibilityReport(
            score = clamped,
            level = level,
            findings = findings,
            autoTuneNote = autoNote
        )
    }
}
