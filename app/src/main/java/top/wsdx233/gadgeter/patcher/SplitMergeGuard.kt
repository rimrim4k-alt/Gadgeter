package top.wsdx233.gadgeter.patcher

/**
 * Pure-Kotlin Smart Split APK Merge Guard (Phase 2).
 *
 * Detects incomplete Split APK sets before building so users receive clear warnings
 * instead of silent `Resources$NotFoundException` or `UnsatisfiedLinkError` crashes on launch.
 */
object SplitMergeGuard {

    data class SplitAuditResult(
        val warnings: List<String>
    ) {
        val hasWarnings: Boolean get() = warnings.isNotEmpty()
    }

    fun audit(
        requiresSplits: Boolean,
        requiredSplitTypes: String,
        mergedSplitCount: Int,
        existingAbis: Collection<String>,
        skippedConflicts: Collection<String>
    ): SplitAuditResult {
        val warnings = mutableListOf<String>()
        val typesLower = requiredSplitTypes.lowercase()

        if (requiresSplits && mergedSplitCount == 0) {
            val detail = if (requiredSplitTypes.isNotBlank()) " (requiredSplitTypes=$requiredSplitTypes)" else ""
            warnings.add(
                "This APK declares Split APK requirements$detail, but no split APKs were merged. " +
                    "Launching base.apk alone often crashes with Resources\$NotFoundException or UnsatisfiedLinkError. " +
                    "Select the full .apks / .xapk / .apkm bundle instead."
            )
        }

        if (typesLower.contains("abi") && existingAbis.isEmpty()) {
            warnings.add(
                "Manifest requires an ABI split, yet no native libraries (lib/*/*.so) were found. " +
                    "Include the matching split_config.<abi>.apk before patching."
            )
        }

        val arscConflicts = skippedConflicts.count { it.contains("resources.arsc", ignoreCase = true) }
        if (arscConflicts > 0) {
            warnings.add(
                "$arscConflicts split APK(s) contained extra resources.arsc tables (base kept). " +
                    "If the app crashes with Resources\$NotFoundException on launch, verify language/density splits."
            )
        }

        return SplitAuditResult(warnings = warnings)
    }
}
