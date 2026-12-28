package top.wsdx233.gadgeter.util

import android.content.Context
import java.util.UUID

/**
 * One-tap Quick Patch Recipes library stored locally as clean JSON in SharedPreferences.
 *
 * Uses a self-contained pure-Kotlin JSON codec so it works identically on Android devices
 * and in plain JVM unit tests without extra dependencies or `org.json` stubs.
 */
object QuickRecipesStore {

    private const val PREFS_NAME = "gadgeter_quick_recipes"
    private const val KEY_RECIPES_JSON = "recipes_json_v1"
    private const val MAX_RECIPES = 40

    data class QuickRecipe(
        val id: String = UUID.randomUUID().toString(),
        val name: String,
        val createdAtMs: Long = System.currentTimeMillis(),
        val sourceType: Int = 0,
        val soName: String = "libfrida-gadget.so",
        val fridaVersion: String = "17.7.3",
        val archMode: Int = 0,
        val selectedArchs: List<String> = emptyList(),
        val forceExtractNativeLibs: Boolean = true,
        val enableDebuggable: Boolean = false,
        val trustUserCerts: Boolean = false,
        val autoSslUnpin: Boolean = false,
        val cloneEnabled: Boolean = false,
        val cloneSuffix: String = ".gadget",
        val cloneLabel: String = "",
        val cloneStripSharedUid: Boolean = true,
        val cloneIsolateTask: Boolean = true
    ) {
        fun activeFeatureTags(): List<String> = buildList {
            if (archMode == 1 && selectedArchs.isNotEmpty()) add(selectedArchs.joinToString("/"))
            if (enableDebuggable) add("DEBUG")
            if (trustUserCerts) add("NSC")
            if (autoSslUnpin) add("SSL")
            if (cloneEnabled) add("CLONE")
            if (forceExtractNativeLibs) add("EXTRACT")
        }
    }

    fun loadAll(context: Context): List<QuickRecipe> {
        val raw = context.getSharedPreferences(PREFS_NAME, 0)
            .getString(KEY_RECIPES_JSON, null)
            .orEmpty()
        return parseJsonArray(raw)
    }

    fun save(context: Context, recipe: QuickRecipe): List<QuickRecipe> {
        val current = loadAll(context).toMutableList()
        current.removeAll { it.id == recipe.id }
        current.add(0, recipe)
        val trimmed = current.take(MAX_RECIPES)
        persist(context, trimmed)
        return trimmed
    }

    fun delete(context: Context, id: String): List<QuickRecipe> {
        val updated = loadAll(context).filterNot { it.id == id }
        persist(context, updated)
        return updated
    }

    fun exportRecipeJson(recipe: QuickRecipe): String = encodeRecipe(recipe, pretty = true)

    fun importRecipeJson(rawJson: String): QuickRecipe? = runCatching {
        val parsed = MiniJsonParser(rawJson).parseValue() as? Map<*, *> ?: return null
        mapToRecipe(parsed)
    }.getOrNull()

    fun parseJsonArray(raw: String): List<QuickRecipe> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = MiniJsonParser(raw).parseValue() as? List<*> ?: return emptyList()
            arr.mapNotNull { item ->
                (item as? Map<*, *>)?.let { mapToRecipe(it) }
            }
        }.getOrDefault(emptyList())
    }

    fun serializeJsonArray(recipes: List<QuickRecipe>): String {
        return recipes.joinToString(prefix = "[", postfix = "]", separator = ",") {
            encodeRecipe(it, pretty = false)
        }
    }

    private fun persist(context: Context, recipes: List<QuickRecipe>) {
        context.getSharedPreferences(PREFS_NAME, 0)
            .edit()
            .putString(KEY_RECIPES_JSON, serializeJsonArray(recipes))
            .apply()
    }

    private fun encodeRecipe(r: QuickRecipe, pretty: Boolean): String {
        val nl = if (pretty) "\n  " else ""
        val sep = if (pretty) ": " else ":"
        val endNl = if (pretty) "\n" else ""
        val archJson = r.selectedArchs.joinToString(prefix = "[", postfix = "]", separator = ",") { quote(it) }
        val fields = listOf(
            "${quote("id")}$sep${quote(r.id)}",
            "${quote("name")}$sep${quote(r.name)}",
            "${quote("createdAtMs")}$sep${r.createdAtMs}",
            "${quote("sourceType")}$sep${r.sourceType}",
            "${quote("soName")}$sep${quote(r.soName)}",
            "${quote("fridaVersion")}$sep${quote(r.fridaVersion)}",
            "${quote("archMode")}$sep${r.archMode}",
            "${quote("selectedArchs")}$sep$archJson",
            "${quote("forceExtractNativeLibs")}$sep${r.forceExtractNativeLibs}",
            "${quote("enableDebuggable")}$sep${r.enableDebuggable}",
            "${quote("trustUserCerts")}$sep${r.trustUserCerts}",
            "${quote("autoSslUnpin")}$sep${r.autoSslUnpin}",
            "${quote("cloneEnabled")}$sep${r.cloneEnabled}",
            "${quote("cloneSuffix")}$sep${quote(r.cloneSuffix)}",
            "${quote("cloneLabel")}$sep${quote(r.cloneLabel)}",
            "${quote("cloneStripSharedUid")}$sep${r.cloneStripSharedUid}",
            "${quote("cloneIsolateTask")}$sep${r.cloneIsolateTask}"
        )
        return "{$nl${fields.joinToString(",$nl")}$endNl}"
    }

    private fun quote(s: String): String = buildString(s.length + 2) {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
            }
        }
        append('"')
    }

    private fun mapToRecipe(obj: Map<*, *>): QuickRecipe? {
        val name = (obj["name"] as? String)?.trim().orEmpty()
        if (name.isEmpty()) return null
        val archs = (obj["selectedArchs"] as? List<*>)
            ?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()
        return QuickRecipe(
            id = (obj["id"] as? String)?.ifBlank { null } ?: UUID.randomUUID().toString(),
            name = name,
            createdAtMs = (obj["createdAtMs"] as? Number)?.toLong() ?: System.currentTimeMillis(),
            sourceType = (obj["sourceType"] as? Number)?.toInt() ?: 0,
            soName = (obj["soName"] as? String)?.ifBlank { null } ?: "libfrida-gadget.so",
            fridaVersion = (obj["fridaVersion"] as? String)?.ifBlank { null } ?: "17.7.3",
            archMode = (obj["archMode"] as? Number)?.toInt() ?: 0,
            selectedArchs = archs,
            forceExtractNativeLibs = obj["forceExtractNativeLibs"] as? Boolean ?: true,
            enableDebuggable = obj["enableDebuggable"] as? Boolean ?: false,
            trustUserCerts = obj["trustUserCerts"] as? Boolean ?: false,
            autoSslUnpin = obj["autoSslUnpin"] as? Boolean ?: false,
            cloneEnabled = obj["cloneEnabled"] as? Boolean ?: false,
            cloneSuffix = (obj["cloneSuffix"] as? String)?.ifBlank { null } ?: ".gadget",
            cloneLabel = obj["cloneLabel"] as? String ?: "",
            cloneStripSharedUid = obj["cloneStripSharedUid"] as? Boolean ?: true,
            cloneIsolateTask = obj["cloneIsolateTask"] as? Boolean ?: true
        )
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) error("Unexpected EOF")
            return when (val c = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { consume("true"); true }
                'f' -> { consume("false"); false }
                'n' -> { consume("null"); null }
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected char '$c' at $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') {
                pos++; return map
            }
            while (pos < src.length) {
                skipWs()
                val key = parseString()
                skipWs()
                require(pos < src.length && src[pos] == ':')
                pos++
                val value = parseValue()
                map[key] = value
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++; continue
                }
                if (pos < src.length && src[pos] == '}') {
                    pos++; return map
                }
                error("Expected ',' or '}' at $pos")
            }
            error("Unterminated object")
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') {
                pos++; return list
            }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') {
                    pos++; continue
                }
                if (pos < src.length && src[pos] == ']') {
                    pos++; return list
                }
                error("Expected ',' or ']' at $pos")
            }
            error("Unterminated array")
        }

        private fun parseString(): String {
            require(pos < src.length && src[pos] == '"')
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) error("EOF in escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos] in '0'..'9') pos++
            var isDouble = false
            if (pos < src.length && src[pos] == '.') {
                isDouble = true; pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isDouble = true; pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val token = src.substring(start, pos)
            return if (isDouble) token.toDouble() else token.toLong()
        }

        private fun consume(word: String) {
            if (!src.startsWith(word, pos)) error("Expected $word at $pos")
            pos += word.length
        }

        private fun skipWs() {
            while (pos < src.length && src[pos] <= ' ') pos++
        }
    }
}
