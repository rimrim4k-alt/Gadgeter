package top.wsdx233.gadgeter.patcher

/**
 * Pure-Kotlin pre-flight safety guard for APK/game patching reliability.
 *
 * Prevents silent ABI mismatches, half-patched multi-ABI archives, and
 * misconfigured startup settings that commonly cause immediate launch crashes.
 */
object PatchSafetyGuard {

    data class AbiCheckResult(
        val isSafe: Boolean,
        val blockingError: String? = null,
        val warning: String? = null
    )

    data class ConfigRisk(
        val code: String,
        val message: String
    )

    private val GAME_ENGINE_SIGNATURES = listOf(
        "libil2cpp.so" to "Unity IL2CPP",
        "libunity.so" to "Unity",
        "libUE4.so" to "Unreal Engine 4",
        "libUnreal.so" to "Unreal Engine 5",
        "libgodot_android.so" to "Godot",
        "libcocos2djs.so" to "Cocos2d-JS",
        "libcocos2dcpp.so" to "Cocos2d-x",
        "libflutter.so" to "Flutter",
        "libreactnativejni.so" to "React Native"
    )

    /**
     * Checks that [targetAbis] will not wipe out every native ABI shipped by the APK.
     */
    fun evaluateAbiCompatibility(
        existingAbis: Collection<String>,
        targetAbis: Collection<String>
    ): AbiCheckResult {
        val existing = existingAbis.filter { it.isNotBlank() }.toSet()
        val target = targetAbis.filter { it.isNotBlank() }.toSet()
        if (existing.isEmpty() || target.isEmpty()) {
            return AbiCheckResult(isSafe = true)
        }
        val overlap = existing intersect target
        if (overlap.isEmpty()) {
            return AbiCheckResult(
                isSafe = false,
                blockingError = "ABI mismatch blocked: target APK only contains native libraries for " +
                    "[${existing.sorted().joinToString(", ")}], while selected mode targets " +
                    "[${target.sorted().joinToString(", ")}]. Switch to Auto/Download matching ABI " +
                    "or select one of the APK's existing ABIs to prevent an instant launch crash."
            )
        }
        val dropped = existing - target
        val warning = if (dropped.isNotEmpty()) {
            "Selected ABI mode drops existing native folder(s): [${dropped.sorted().joinToString(", ")}]. " +
                "Devices requiring those ABIs may fail to launch."
        } else null
        return AbiCheckResult(isSafe = true, warning = warning)
    }

    /**
     * Checks whether some native ABIs present in the APK did not receive the injected library.
     * Leaving an unpatched preferred ABI (e.g. arm64-v8a) guarantees UnsatisfiedLinkError on 64-bit phones.
     */
    fun checkPartialAbiCoverage(
        existingAbis: Collection<String>,
        injectedAbis: Collection<String>,
        safeLoadWrapper: Boolean
    ): AbiCheckResult {
        val existing = existingAbis.filter { it.isNotBlank() }.toSet()
        val injected = injectedAbis.filter { it.isNotBlank() }.toSet()
        if (injected.isEmpty()) {
            return AbiCheckResult(isSafe = false, blockingError = "No valid native library was injected.")
        }
        val missing = existing - injected
        if (missing.isEmpty()) return AbiCheckResult(isSafe = true)

        val overlap = existing intersect injected
        if (overlap.isEmpty()) {
            return AbiCheckResult(
                isSafe = false,
                blockingError = "Injected ABI(s) [${injected.sorted().joinToString(", ")}] do not match " +
                    "any existing APK ABI [${existing.sorted().joinToString(", ")}]."
            )
        }

        val hint = if (safeLoadWrapper) {
            "Uninjected ABI folder(s) [${missing.sorted().joinToString(", ")}] were left untouched; safe try/catch wrapper is ON."
        } else {
            "WARNING: Uninjected ABI folder(s) [${missing.sorted().joinToString(", ")}] were skipped! " +
                "On devices preferring ${missing.sorted().joinToString("/")}, launching without the library " +
                "will throw UnsatisfiedLinkError unless stripped or rebuilt with all ABIs."
        }
        return AbiCheckResult(isSafe = true, warning = hint)
    }

    /**
     * Detects known game or cross-platform engines from a list of APK entry names (e.g. lib/.../libunity.so).
     */
    fun detectEngines(entryNames: Collection<String>): List<String> {
        if (entryNames.isEmpty()) return emptyList()
        val found = LinkedHashSet<String>()
        for (raw in entryNames) {
            val fileName = raw.substringAfterLast('/')
            for ((sig, label) in GAME_ENGINE_SIGNATURES) {
                if (fileName.equals(sig, ignoreCase = true)) {
                    found.add(label)
                }
            }
        }
        return found.toList()
    }

    /**
     * Flags gadget config or manifest combinations known to cause launch hangs/crashes.
     */
    fun analyzeConfigRisks(
        normalizedJson: String,
        hasInternetPermission: Boolean?
    ): List<ConfigRisk> {
        if (normalizedJson.isBlank()) return emptyList()
        val risks = mutableListOf<ConfigRisk>()
        val typeMatch = Regex(""""type"\s*:\s*"([^"]+)"""").find(normalizedJson)
            ?.groupValues?.getOrNull(1)?.lowercase()
        val onLoadMatch = Regex(""""on_load"\s*:\s*"([^"]+)"""").find(normalizedJson)
            ?.groupValues?.getOrNull(1)?.lowercase()

        if (onLoadMatch == "wait") {
            risks.add(
                ConfigRisk(
                    code = "ON_LOAD_WAIT",
                    message = "Config uses \"on_load\": \"wait\" — the app will pause on launch until a client attaches, " +
                        "which looks like a freeze or ANR exit. Use \"resume\" for normal launches."
                )
            )
        }
        if ((typeMatch == "listen" || typeMatch == "connect") && hasInternetPermission == false) {
            risks.add(
                ConfigRisk(
                    code = "MISSING_INTERNET",
                    message = "Config uses interaction=\"$typeMatch\", but android.permission.INTERNET was not detected " +
                        "in AndroidManifest.xml. The listener socket may fail to bind on launch."
                )
            )
        }
        return risks
    }

    /**
     * Fast binary-safe scan for android.permission.INTERNET inside raw binary AndroidManifest.xml bytes.
     * Supports both UTF-8 and UTF-16LE string pools used by AXML.
     */
    fun manifestContainsInternetPermission(manifestBytes: ByteArray?): Boolean {
        if (manifestBytes == null || manifestBytes.isEmpty()) return false
        val needle = "android.permission.INTERNET"
        val utf8 = needle.toByteArray(Charsets.UTF_8)
        val utf16 = needle.toByteArray(Charsets.UTF_16LE)
        return containsBytes(manifestBytes, utf8) || containsBytes(manifestBytes, utf16)
    }

    private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        outer@ for (i in 0..(haystack.size - needle.size)) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
