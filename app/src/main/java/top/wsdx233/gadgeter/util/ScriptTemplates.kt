package top.wsdx233.gadgeter.util

import android.content.SharedPreferences
import java.io.File

/**
 * Curated library of legitimate QA and diagnostic Frida JavaScript templates
 * that attach directly into the Workshop script slot (`gadget_script.js`).
 */
object ScriptTemplates {

    data class ScriptTemplate(
        val id: String,
        val title: String,
        val tag: String,
        val summary: String,
        val code: String
    )

    val all: List<ScriptTemplate> = listOf(
        ScriptTemplate(
            id = "startup_trace",
            title = "Startup & Lifecycle Tracer",
            tag = "PERF",
            summary = "Logs Activity onCreate/onResume timing to measure cold start bottlenecks.",
            code = """
                Java.perform(function () {
                    var Activity = Java.use('android.app.Activity');
                    var startMap = {};
                    Activity.onCreate.overload('android.os.Bundle').implementation = function (bundle) {
                        var name = this.getClass().getName();
                        startMap[name] = Date.now();
                        console.log('[startup] onCreate -> ' + name);
                        return this.onCreate(bundle);
                    };
                    Activity.onResume.implementation = function () {
                        var name = this.getClass().getName();
                        var elapsed = startMap[name] ? (Date.now() - startMap[name]) + 'ms' : 'n/a';
                        console.log('[startup] onResume -> ' + name + ' (+' + elapsed + ')');
                        return this.onResume();
                    };
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "crash_catcher",
            title = "Uncaught Exception Logger",
            tag = "QA",
            summary = "Captures Java uncaught exceptions and prints full stack traces before exit.",
            code = """
                Java.perform(function () {
                    var Thread = Java.use('java.lang.Thread');
                    var Log = Java.use('android.util.Log');
                    var orig = Thread.dispatchUncaughtException;
                    orig.implementation = function (t) {
                        console.log('[crash] ' + Log.getStackTraceString(t));
                        return orig.call(this, t);
                    };
                    console.log('[crash] Uncaught exception watcher armed');
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "http_observer",
            title = "HTTP / OkHttp Request Logger",
            tag = "NET",
            summary = "Observes outgoing OkHttp3 request URLs and methods during QA testing.",
            code = """
                Java.perform(function () {
                    try {
                        var RealCall = Java.use('okhttp3.RealCall');
                        RealCall.execute.implementation = function () {
                            var req = this.request();
                            console.log('[http] ' + req.method() + ' ' + req.url().toString());
                            return this.execute();
                        };
                        console.log('[http] OkHttp3 execute logger ready');
                    } catch (e) {
                        console.log('[http] OkHttp3 not found: ' + e);
                    }
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "prefs_watch",
            title = "SharedPreferences Monitor",
            tag = "STATE",
            summary = "Prints string/boolean preference reads to verify feature flags and defaults.",
            code = """
                Java.perform(function () {
                    var Prefs = Java.use('android.app.SharedPreferencesImpl');
                    Prefs.getString.overload('java.lang.String', 'java.lang.String').implementation = function (k, d) {
                        var v = this.getString(k, d);
                        console.log('[prefs] getString ' + k + ' = ' + v);
                        return v;
                    };
                    Prefs.getBoolean.overload('java.lang.String', 'boolean').implementation = function (k, d) {
                        var v = this.getBoolean(k, d);
                        console.log('[prefs] getBoolean ' + k + ' = ' + v);
                        return v;
                    };
                });
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "so_watch",
            title = "Native Library Load Watcher",
            tag = "NATIVE",
            summary = "Logs every System.loadLibrary call in load order for ABI diagnostics.",
            code = """
                Java.perform(function () {
                    var Sys = Java.use('java.lang.System');
                    Sys.loadLibrary.implementation = function (lib) {
                        console.log('[native] loadLibrary(' + lib + ')');
                        return this.loadLibrary(lib);
                    };
                });
            """.trimIndent()
        )
    )

    fun findById(id: String): ScriptTemplate? = all.firstOrNull { it.id == id }

    fun attachTemplate(cacheDir: File, prefs: SharedPreferences, template: ScriptTemplate): File {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val scriptFile = File(cacheDir, "gadget_script.js")
        scriptFile.writeText(template.code, Charsets.UTF_8)
        prefs.edit().putString("attached_script_name", "${template.id}.js").apply()
        return scriptFile
    }
}
