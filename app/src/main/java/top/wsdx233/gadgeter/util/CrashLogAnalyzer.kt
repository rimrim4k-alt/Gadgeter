package top.wsdx233.gadgeter.util

/**
 * Pure-Kotlin Logcat crash analyzer.
 *
 * Inspects Android crash buffer / logcat output scoped to a target package and
 * classifies common post-build launch crash causes with clear engineering fixes.
 */
object CrashLogAnalyzer {

    enum class Cause {
        NONE_FOUND,
        ABI_MISMATCH,
        MISSING_NATIVE_LIB,
        ALIGNMENT_16KB,
        MISSING_RESOURCE,
        CLASS_OR_DEX_ERROR,
        CONFIG_OR_SOCKET,
        NATIVE_SIGNAL,
        SECURITY_EXCEPTION,
        UNKNOWN_CRASH
    }

    data class CrashReport(
        val cause: Cause,
        val headline: String,
        val suggestion: String,
        val excerpt: String,
        val matchedPackage: Boolean
    )

    private val CRASH_MARKERS = listOf(
        "FATAL EXCEPTION",
        "Fatal signal",
        "AndroidRuntime",
        "DEBUG   :",
        "UnsatisfiedLinkError",
        "dlopen failed",
        "VerifyError",
        "NoClassDefFoundError",
        "ClassNotFoundException",
        "Resources\$NotFoundException",
        "SecurityException",
        "SIGSEGV",
        "SIGABRT",
        "SIGBUS",
        "Process:"
    )

    fun analyze(rawLogcat: String, packageName: String = ""): CrashReport {
        val cleaned = rawLogcat.trim()
        if (cleaned.isEmpty()) {
            return CrashReport(
                cause = Cause.NONE_FOUND,
                headline = "No crash log captured",
                suggestion = "Open the app once so Android writes its crash trace, then tap Read Crash Log again.",
                excerpt = "",
                matchedPackage = false
            )
        }

        val lines = cleaned.lineSequence().toList()
        val pkg = packageName.trim()

        val selectedLines: List<String>
        val matchedPkg: Boolean
        if (pkg.isNotEmpty()) {
            val pkgHits = lines.indices.filter { idx -> lines[idx].contains(pkg, ignoreCase = true) }
            if (pkgHits.isNotEmpty()) {
                val lastHit = pkgHits.last()
                val start = (lastHit - 6).coerceAtLeast(0)
                val end = (lastHit + 24).coerceAtMost(lines.lastIndex)
                selectedLines = lines.subList(start, end + 1)
                matchedPkg = true
            } else {
                selectedLines = extractLatestCrashSlice(lines)
                matchedPkg = false
            }
        } else {
            selectedLines = extractLatestCrashSlice(lines)
            matchedPkg = false
        }

        val text = selectedLines.joinToString("\n")
        val lower = text.lowercase()
        val hasAnyCrash = CRASH_MARKERS.any { text.contains(it, ignoreCase = true) }

        if (!hasAnyCrash) {
            return CrashReport(
                cause = Cause.NONE_FOUND,
                headline = if (pkg.isNotEmpty()) "No crash found for $pkg" else "No fatal crash entries found",
                suggestion = "Launch the app and let it exit once, then refresh the log immediately.",
                excerpt = lines.takeLast(12).joinToString("\n"),
                matchedPackage = matchedPkg
            )
        }

        val (cause, headline, suggestion) = when {
            "is 32-bit instead of 64-bit" in lower ||
                "is 64-bit instead of 32-bit" in lower ||
                "em_aarch64" in lower ||
                "em_arm" in lower -> Triple(
                Cause.ABI_MISMATCH,
                "CPU architecture (ABI) mismatch",
                "Rebuild using Auto ABI or Download matching the device's architecture (usually arm64-v8a for modern games)."
            )

            "not aligned" in lower && ("load segment" in lower || "16 kb" in lower || "16kb" in lower || "page size" in lower) -> Triple(
                Cause.ALIGNMENT_16KB,
                "16 KB native library alignment error",
                "Update the injected .so binary to a 16 KB page-aligned build or enable Force extractNativeLibs."
            )

            "unsatisfiedlinkerror" in lower || "dlopen failed" in lower -> Triple(
                Cause.MISSING_NATIVE_LIB,
                "Missing native library (.so)",
                "Enable Force extractNativeLibs, merge all split_config ABI APKs, verify every ABI has the library, or enable Safe Load Wrapper."
            )

            "resources\$notfoundexception" in lower || "resource id #0x" in lower -> Triple(
                Cause.MISSING_RESOURCE,
                "Missing app resource",
                "This app likely uses Split APKs. Patch the complete .apks/.xapk/.apkm bundle instead of only base.apk."
            )

            "verifyerror" in lower ||
                "noclassdeffounderror" in lower ||
                "classnotfoundexception" in lower ||
                "nosuchmethoderror" in lower -> Triple(
                Cause.CLASS_OR_DEX_ERROR,
                "DEX / class hook verification error",
                "Switch the hook method to attachBaseContext or onCreate, or pick a different startup class in Launch Verify."
            )

            ("frida" in lower || "gadget" in lower) &&
                ("failed to listen" in lower || "bind" in lower || "address already in use" in lower || "permission denied" in lower) -> Triple(
                Cause.CONFIG_OR_SOCKET,
                "Gadget config or socket error",
                "Verify gadget_config.json uses valid JSON, change on_load to \"resume\", or check that the app has INTERNET permission."
            )

            "securityexception" in lower -> Triple(
                Cause.SECURITY_EXCEPTION,
                "Runtime SecurityException",
                "The app raised a permission or runtime security check error during startup. Check granted permissions and manifest flags."
            )

            "fatal signal" in lower || "sigsegv" in lower || "sigabrt" in lower || "sigbus" in lower -> Triple(
                Cause.NATIVE_SIGNAL,
                "Native crash (SIGSEGV / SIGABRT)",
                "The app crashed inside native code (often a game engine or incompatible hook timing). Try attachBaseContext / Safe Load Wrapper, or confirm the APK includes all split .so libraries."
            )

            else -> Triple(
                Cause.UNKNOWN_CRASH,
                "Runtime crash detected",
                "Review the stacktrace excerpt below for the exact exception class and line."
            )
        }

        val excerpt = selectedLines
            .filter { it.isNotBlank() }
            .take(26)
            .joinToString("\n")

        return CrashReport(
            cause = cause,
            headline = headline,
            suggestion = suggestion,
            excerpt = excerpt,
            matchedPackage = matchedPkg
        )
    }

    private fun extractLatestCrashSlice(lines: List<String>): List<String> {
        val lastCrashIdx = lines.indexOfLast { line ->
            line.contains("FATAL EXCEPTION", ignoreCase = true) ||
                line.contains("Fatal signal", ignoreCase = true) ||
                line.contains("UnsatisfiedLinkError", ignoreCase = true)
        }
        if (lastCrashIdx < 0) return lines.takeLast(24)
        val end = (lastCrashIdx + 24).coerceAtMost(lines.lastIndex)
        return lines.subList(lastCrashIdx, end + 1)
    }
}
