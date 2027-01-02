package top.wsdx233.gadgeter.patcher

import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import jadx.api.JavaClass
import java.io.Closeable
import java.io.File
import java.util.Locale

/**
 * Memory-safe on-device Java decompiler powered by JADX Core 1.5.6 + jadx-dex-input.
 * Runs single-threaded with resources skipped (ARSCLib handles resources separately)
 * and decompiles only one selected class at a time to protect mobile RAM.
 */
object JadxDecompilerEngine {

    private const val MAX_JAVA_CHARS = 36_000
    private const val MAX_LISTED_CLASSES = 180

    data class ClassSummary(
        val fullName: String,
        val shortName: String,
        val packageName: String
    )

    class DecompilerSession internal constructor(
        private val decompiler: JadxDecompiler,
        private val classIndex: Map<String, JavaClass>,
        val totalClasses: Int
    ) : Closeable {

        fun listClasses(query: String = "", limit: Int = MAX_LISTED_CLASSES): List<ClassSummary> {
            val norm = query.trim().lowercase(Locale.US)
            val results = ArrayList<ClassSummary>(limit.coerceAtMost(200))
            for ((fullName, jc) in classIndex) {
                if (norm.isNotEmpty() && !fullName.lowercase(Locale.US).contains(norm)) continue
                results.add(
                    ClassSummary(
                        fullName = fullName,
                        shortName = jc.name.orEmpty().ifBlank { fullName.substringAfterLast('.') },
                        packageName = jc.`package`.orEmpty()
                    )
                )
                if (results.size >= limit) break
            }
            return results
        }

        fun decompileClass(fullName: String): String {
            val target = classIndex[fullName] ?: return "// Class not found: $fullName"
            return try {
                val code = target.code.orEmpty()
                if (code.isBlank()) {
                    "// Empty decompiled output for $fullName"
                } else if (code.length > MAX_JAVA_CHARS) {
                    code.take(MAX_JAVA_CHARS) + "\n// ... truncated (${code.length} chars) for smooth viewing"
                } else {
                    code
                }
            } catch (t: Throwable) {
                "// Failed to decompile $fullName\n// ${t.message ?: t::class.java.simpleName}"
            }
        }

        override fun close() {
            runCatching { decompiler.close() }
        }
    }

    fun openSession(
        apkFile: File,
        cacheDir: File,
        preferredPackage: String = ""
    ): Result<DecompilerSession> {
        return runCatching {
            val outDir = File(cacheDir, "jadx_session").apply { mkdirs() }
            val args = JadxArgs().apply {
                setInputFile(apkFile)
                setOutDir(outDir)
                setThreadsCount(1)
                setSkipResources(true)
                setShowInconsistentCode(true)
                setDeobfuscationOn(false)
            }
            val decompiler = JadxDecompiler(args)
            decompiler.load()
            val pref = preferredPackage.trim()
            val sorted = decompiler.classes.orEmpty()
                .filter { !it.fullName.isNullOrBlank() }
                .sortedWith(
                    compareBy<JavaClass> {
                        if (pref.isNotEmpty() && it.fullName.startsWith(pref)) 0 else 1
                    }.thenBy { it.fullName }
                )
            val index = LinkedHashMap<String, JavaClass>(sorted.size)
            for (jc in sorted) {
                index[jc.fullName] = jc
            }
            DecompilerSession(decompiler, index, index.size)
        }
    }
}
