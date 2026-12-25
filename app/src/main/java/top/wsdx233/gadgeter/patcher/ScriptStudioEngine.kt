package top.wsdx233.gadgeter.patcher

/**
 * Pure-Kotlin Frida JavaScript Studio engine:
 * - Curated ready-to-use Frida JS templates
 * - Balanced bracket/string/comment static syntax validator with line numbers
 * - Safe IIFE-isolated multi-script chainer/merger so top-level declarations never collide
 */
object ScriptStudioEngine {

    data class ScriptTemplate(
        val id: String,
        val title: String,
        val summary: String,
        val code: String
    )

    data class NamedScript(
        val name: String,
        val code: String
    )

    data class ScriptValidationResult(
        val isValid: Boolean,
        val lineCount: Int,
        val charCount: Int,
        val errorMessage: String? = null,
        val errorLine: Int? = null
    )

    val templates: List<ScriptTemplate> = listOf(
        ScriptTemplate(
            id = "ssl_unpinning",
            title = "SSL Unpinning",
            summary = "SSLContext, TrustManagerImpl & OkHttp3",
            code = """
                Java.perform(function () {
                    console.log("[Gadgeter] SSL Unpinning active");
                    try {
                        var X509TrustManager = Java.use("javax.net.ssl.X509TrustManager");
                        var SSLContext = Java.use("javax.net.ssl.SSLContext");
                        var TrustAll = Java.registerClass({
                            name: "dev.gadgeter.TrustAllManager",
                            implements: [X509TrustManager],
                            methods: {
                                checkClientTrusted: function (chain, authType) {},
                                checkServerTrusted: function (chain, authType) {},
                                getAcceptedIssuers: function () { return []; }
                            }
                        });
                        var init = SSLContext.init.overload(
                            "[Ljavax.net.ssl.KeyManager;",
                            "[Ljavax.net.ssl.TrustManager;",
                            "java.security.SecureRandom"
                        );
                        init.implementation = function (km, tm, sr) {
                            init.call(this, km, [TrustAll.${'$'}new()], sr);
                        };
                    } catch (e) {}

                    try {
                        var Pinner = Java.use("okhttp3.CertificatePinner");
                        Pinner.check.overload("java.lang.String", "java.util.List").implementation = function (h, p) {
                            return;
                        };
                    } catch (e) {}

                    try {
                        var TrustMgrImpl = Java.use("com.android.org.conscrypt.TrustManagerImpl");
                        TrustMgrImpl.verifyChain.implementation = function (untrusted) {
                            return untrusted;
                        };
                    } catch (e) {}
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "root_bypass",
            title = "Root Bypass",
            summary = "Hides common su/Magisk binaries & test-keys",
            code = """
                Java.perform(function () {
                    console.log("[Gadgeter] Root bypass active");
                    var blocked = ["/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/app/Superuser.apk"];
                    var FileCls = Java.use("java.io.File");
                    FileCls.exists.implementation = function () {
                        var p = this.getAbsolutePath();
                        for (var i = 0; i < blocked.length; i++) {
                            if (p === blocked[i]) return false;
                        }
                        return this.exists();
                    };
                    var Build = Java.use("android.os.Build");
                    if (Build.TAGS.value && Build.TAGS.value.indexOf("test-keys") !== -1) {
                        Build.TAGS.value = "release-keys";
                    }
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "anti_debug",
            title = "Anti-Debug",
            summary = "Forces Debug.isDebuggerConnected() to false",
            code = """
                Java.perform(function () {
                    console.log("[Gadgeter] Anti-Debug active");
                    try {
                        var Debug = Java.use("android.os.Debug");
                        Debug.isDebuggerConnected.implementation = function () { return false; };
                        Debug.waitingForDebugger.implementation = function () { return false; };
                    } catch (e) {}
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "log_tracer",
            title = "Log Tracer",
            summary = "Prints android.util.Log.d/e messages",
            code = """
                Java.perform(function () {
                    console.log("[Gadgeter] Log tracer active");
                    var Log = Java.use("android.util.Log");
                    Log.d.overload("java.lang.String", "java.lang.String").implementation = function (t, m) {
                        console.log("[D/" + t + "] " + m);
                        return this.d(t, m);
                    };
                    Log.e.overload("java.lang.String", "java.lang.String").implementation = function (t, m) {
                        console.log("[E/" + t + "] " + m);
                        return this.e(t, m);
                    };
                });
            """.trimIndent()
        )
    )

    fun findTemplate(id: String): ScriptTemplate? = templates.firstOrNull { it.id == id }

    /**
     * Merges multiple scripts safely inside isolated IIFE closures so top-level
     * variables/functions cannot collide inside Frida's QuickJS/V8 runtime.
     */
    fun mergeScripts(scripts: List<NamedScript>): String {
        val nonEmpty = scripts.filter { it.code.isNotBlank() }
        if (nonEmpty.isEmpty()) return ""
        if (nonEmpty.size == 1) {
            val s = nonEmpty.first()
            return buildString {
                appendLine("// === Gadgeter Script: ${s.name} ===")
                append(s.code.trimEnd())
            }
        }
        return buildString {
            appendLine("// === Gadgeter Chained Bundle (${nonEmpty.size} scripts) ===")
            nonEmpty.forEachIndexed { idx, script ->
                appendLine()
                appendLine("// --- [${idx + 1}/${nonEmpty.size}] ${script.name} ---")
                appendLine("(function () {")
                script.code.trimEnd().lines().forEach { line ->
                    if (line.isEmpty()) appendLine() else appendLine("  $line")
                }
                appendLine("})();")
            }
        }.trimEnd()
    }

    /**
     * Appends an extra script chunk onto existing editor content using safe IIFE isolation.
     */
    fun appendChainedScript(existing: String, name: String, addition: String): String {
        val cleanAdd = addition.trim()
        if (cleanAdd.isEmpty()) return existing
        if (existing.isBlank()) {
            return mergeScripts(listOf(NamedScript(name, cleanAdd)))
        }
        return buildString {
            appendLine(existing.trimEnd())
            appendLine()
            appendLine("// --- Chained: $name ---")
            appendLine("(function () {")
            cleanAdd.lines().forEach { line ->
                if (line.isEmpty()) appendLine() else appendLine("  $line")
            }
            appendLine("})();")
        }.trimEnd()
    }

    /**
     * Static lexer-level validator for JavaScript code:
     * verifies balanced (), {}, [], closed string literals, and closed block comments.
     */
    fun validateScript(source: String): ScriptValidationResult {
        val lines = if (source.isEmpty()) 0 else source.count { it == '\n' } + 1
        val chars = source.length
        if (source.isBlank()) {
            return ScriptValidationResult(
                isValid = false,
                lineCount = lines,
                charCount = chars,
                errorMessage = "Script is empty",
                errorLine = 1
            )
        }

        val stack = ArrayDeque<Pair<Char, Int>>()
        var i = 0
        var line = 1
        val len = source.length

        while (i < len) {
            val ch = source[i]
            val next = if (i + 1 < len) source[i + 1] else '\u0000'
            when {
                ch == '\n' -> {
                    line++
                    i++
                }
                ch == '/' && next == '/' -> {
                    i += 2
                    while (i < len && source[i] != '\n') i++
                }
                ch == '/' && next == '*' -> {
                    val startLine = line
                    i += 2
                    var closed = false
                    while (i + 1 < len) {
                        if (source[i] == '\n') line++
                        if (source[i] == '*' && source[i + 1] == '/') {
                            i += 2
                            closed = true
                            break
                        }
                        i++
                    }
                    if (!closed) {
                        return ScriptValidationResult(false, lines, chars, "Unclosed block comment /*", startLine)
                    }
                }
                ch == '\'' || ch == '"' || ch == '`' -> {
                    val quote = ch
                    val startLine = line
                    i++
                    var closed = false
                    while (i < len) {
                        val c = source[i]
                        if (c == '\\') {
                            if (i + 1 < len && source[i + 1] == '\n') line++
                            i += 2
                            continue
                        }
                        if (c == '\n') {
                            if (quote != '`') break
                            line++
                        }
                        if (c == quote) {
                            i++
                            closed = true
                            break
                        }
                        i++
                    }
                    if (!closed) {
                        return ScriptValidationResult(false, lines, chars, "Unclosed string literal $quote", startLine)
                    }
                }
                ch == '(' || ch == '{' || ch == '[' -> {
                    stack.addLast(ch to line)
                    i++
                }
                ch == ')' || ch == '}' || ch == ']' -> {
                    if (stack.isEmpty()) {
                        return ScriptValidationResult(false, lines, chars, "Unexpected '$ch'", line)
                    }
                    val (open, _) = stack.removeLast()
                    val expected = when (open) {
                        '(' -> ')'
                        '{' -> '}'
                        else -> ']'
                    }
                    if (ch != expected) {
                        return ScriptValidationResult(false, lines, chars, "Expected '$expected' but found '$ch'", line)
                    }
                    i++
                }
                else -> i++
            }
        }

        if (stack.isNotEmpty()) {
            val (open, openLine) = stack.last()
            return ScriptValidationResult(false, lines, chars, "Unclosed '$open'", openLine)
        }
        return ScriptValidationResult(isValid = true, lineCount = lines, charCount = chars)
    }
}
