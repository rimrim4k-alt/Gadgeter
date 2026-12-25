package top.wsdx233.gadgeter.patcher

import org.json.JSONObject

/**
 * Normalizes gadget library names and validates optional Frida JSON configuration.
 */
object ConfigValidator {

    data class ConfigCheckResult(
        val isValid: Boolean,
        val normalizedJson: String = "",
        val summary: String = "",
        val error: String? = null
    )

    data class NormalizedLibName(
        val fileName: String,
        val baseWithoutExt: String,
        val loadLibraryName: String,
        val configFileName: String,
        val scriptFileName: String
    )

    fun normalizeLibraryName(rawSoName: String): NormalizedLibName {
        val trimmed = rawSoName.trim().ifBlank { "libfrida-gadget.so" }
        val fileName = if (trimmed.endsWith(".so", ignoreCase = true)) trimmed else "$trimmed.so"
        val baseWithoutExt = fileName.substring(0, fileName.length - 3)
        val loadName = if (baseWithoutExt.startsWith("lib") && baseWithoutExt.length > 3) {
            baseWithoutExt.substring(3)
        } else {
            baseWithoutExt
        }
        return NormalizedLibName(
            fileName = fileName,
            baseWithoutExt = baseWithoutExt,
            loadLibraryName = loadName,
            configFileName = "$baseWithoutExt.config.so",
            scriptFileName = "$baseWithoutExt.script.so"
        )
    }

    fun validateJsonConfig(rawConfig: String): ConfigCheckResult {
        val trimmed = rawConfig.trim()
        if (trimmed.isEmpty()) {
            return ConfigCheckResult(isValid = true, normalizedJson = "", summary = "Default (no config file)")
        }

        return try {
            val json = JSONObject(trimmed)
            val interactionType = json.optJSONObject("interaction")?.optString("type").orEmpty()
            val summary = if (interactionType.isNotBlank()) {
                "interaction=$interactionType"
            } else {
                "valid JSON (${json.length()} key(s))"
            }
            ConfigCheckResult(
                isValid = true,
                normalizedJson = json.toString(2),
                summary = summary
            )
        } catch (e: Exception) {
            ConfigCheckResult(
                isValid = false,
                error = "Invalid gadget JSON config: ${e.message}"
            )
        }
    }

    fun extractInteractionSummary(rawConfig: String): String? {
        return try {
            val interaction = JSONObject(rawConfig.trim()).optJSONObject("interaction") ?: return null
            val type = interaction.optString("type").ifBlank { return null }
            when (type) {
                "listen", "connect" -> {
                    val port = interaction.optInt("port", -1)
                    if (port > 0) "$type :$port" else type
                }
                "script" -> {
                    val path = interaction.optString("path")
                    if (path.isBlank() || path.endsWith(".script.so")) "script (bundled)" else "script"
                }
                else -> type
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * When using script interaction mode with an attached script file, ensures the JSON
     * config points to [scriptFileName] if the path is blank or relative.
     * Explicit absolute device paths (starting with '/') are preserved untouched.
     */
    fun prepareScriptConfig(
        normalizedJson: String,
        scriptFileName: String,
        hasBundledScript: Boolean
    ): Pair<String, Boolean> {
        if (normalizedJson.isBlank()) return normalizedJson to false
        return try {
            val root = JSONObject(normalizedJson)
            val interaction = root.optJSONObject("interaction") ?: return normalizedJson to false
            if (interaction.optString("type") != "script") return normalizedJson to false
            val currentPath = interaction.optString("path").trim()
            val shouldBundle = hasBundledScript && (currentPath.isEmpty() || !currentPath.startsWith("/"))
            if (shouldBundle) {
                interaction.put("path", scriptFileName)
                root.toString(2) to true
            } else {
                normalizedJson to false
            }
        } catch (_: Exception) {
            normalizedJson to false
        }
    }
}
