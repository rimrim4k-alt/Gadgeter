package top.wsdx233.gadgeter.patcher

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

/**
 * Pure-JVM Universal Payload Lab engine for Wave 2 Stage 2:
 * - Multi-.so native library injection (ELF + ABI + 16KB check, ordered loadLibrary, safe try/catch)
 * - Extra classesN.dex side-loading (DEX magic & dexlib2 validation + optional static startup hook)
 * - Safe assets/ and res/raw/ file overlay injection (add/replace/delete + ZIP overlay import)
 */
object PayloadLabEngine {

    enum class LoadOrderMode {
        GADGET_FIRST,
        CUSTOM_SO_FIRST
    }

    enum class OverlayAction {
        ADD_OR_REPLACE,
        DELETE
    }

    data class ExtraSoEntry(
        val id: String,
        val fileName: String,
        val abi: String,
        val storedPath: String,
        val autoLoad: Boolean = true,
        val safeWrapper: Boolean = true,
        val is16KbAligned: Boolean = false
    ) {
        val loadLibraryName: String
            get() = ConfigValidator.normalizeLibraryName(fileName).loadLibraryName
    }

    data class ExtraDexEntry(
        val id: String,
        val fileName: String,
        val storedPath: String,
        val enabled: Boolean = true,
        val classCount: Int = 0,
        val startupClassName: String = "",
        val startupMethodName: String = ""
    )

    data class OverlayEntry(
        val id: String,
        val targetPath: String,
        val storedPath: String = "",
        val action: OverlayAction = OverlayAction.ADD_OR_REPLACE
    )

    data class PayloadLabConfig(
        val extraSos: List<ExtraSoEntry> = emptyList(),
        val extraDexes: List<ExtraDexEntry> = emptyList(),
        val overlays: List<OverlayEntry> = emptyList(),
        val loadOrderMode: LoadOrderMode = LoadOrderMode.GADGET_FIRST
    ) {
        fun activeCount(): Int =
            extraSos.size + extraDexes.count { it.enabled } + overlays.size

        fun isEmpty(): Boolean = activeCount() == 0
    }

    data class PayloadOutcome(
        val injectedSoCount: Int = 0,
        val injectedDexCount: Int = 0,
        val addedOverlayCount: Int = 0,
        val deletedOverlayCount: Int = 0,
        val injectedSoNames: List<String> = emptyList(),
        val assignedDexNames: List<String> = emptyList(),
        val logs: List<String> = emptyList(),
        val warnings: List<String> = emptyList()
    )

    data class DexInspectResult(
        val isValid: Boolean,
        val classCount: Int = 0,
        val apiLevel: Int = 0,
        val error: String? = null
    )

    /**
     * Validates that an overlay relative path is strictly under `assets/` or `res/raw/`
     * with no traversal segments (`..`), backslashes, or leading slashes.
     */
    fun normalizeOverlayPath(raw: String): String? {
        val cleaned = raw.replace('\\', '/').trim().trimStart('/')
        if (cleaned.isEmpty()) return null
        val segments = cleaned.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null
        val normalized = segments.joinToString("/")
        val allowed = normalized.startsWith("assets/") || normalized.startsWith("res/raw/")
        return if (allowed && normalized.substringAfter('/').isNotEmpty()) normalized else null
    }

    fun inspectDexFile(dexFile: File): DexInspectResult {
        if (!dexFile.exists() || !dexFile.isFile) {
            return DexInspectResult(isValid = false, error = "DEX file does not exist")
        }
        if (dexFile.length() < 112L) {
            return DexInspectResult(isValid = false, error = "File too small to be a valid DEX binary")
        }
        return try {
            val magic = ByteArray(8)
            FileInputStream(dexFile).use { it.read(magic) }
            val magicStr = String(magic, Charsets.US_ASCII)
            if (!magicStr.startsWith("dex\n") || magic[7] != 0.toByte()) {
                return DexInspectResult(isValid = false, error = "Invalid DEX magic header")
            }
            val dex = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
            DexInspectResult(
                isValid = true,
                classCount = dex.classes.size,
                apiLevel = dex.opcodes.api
            )
        } catch (e: Exception) {
            DexInspectResult(isValid = false, error = e.message ?: "Unreadable DEX file")
        }
    }

    /**
     * Extracts safe `assets/` and `res/raw/` files from an overlay ZIP archive into [storageDir].
     */
    fun importOverlayZip(
        zipFile: File,
        storageDir: File,
        idGenerator: () -> String
    ): Pair<List<OverlayEntry>, Int> {
        storageDir.mkdirs()
        val imported = mutableListOf<OverlayEntry>()
        var skipped = 0
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val safeRel = normalizeOverlayPath(entry.name)
                    if (safeRel != null) {
                        val id = idGenerator()
                        val dest = File(storageDir, "${id}_${safeRel.substringAfterLast('/')}")
                        dest.outputStream().use { out -> zis.copyTo(out) }
                        imported.add(
                            OverlayEntry(
                                id = id,
                                targetPath = safeRel,
                                storedPath = dest.absolutePath,
                                action = OverlayAction.ADD_OR_REPLACE
                            )
                        )
                    } else {
                        skipped++
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return imported to skipped
    }

    // --- Pure-JVM Escaped TSV Persistence ---

    fun serializeConfig(config: PayloadLabConfig): String {
        val sb = StringBuilder()
        sb.append("VERSION\t1\n")
        sb.append("LOAD_ORDER\t").append(config.loadOrderMode.name).append('\n')
        for (so in config.extraSos) {
            sb.append("SO\t")
                .append(esc(so.id)).append('\t')
                .append(esc(so.fileName)).append('\t')
                .append(esc(so.abi)).append('\t')
                .append(esc(so.storedPath)).append('\t')
                .append(if (so.autoLoad) "1" else "0").append('\t')
                .append(if (so.safeWrapper) "1" else "0").append('\t')
                .append(if (so.is16KbAligned) "1" else "0")
                .append('\n')
        }
        for (dex in config.extraDexes) {
            sb.append("DEX\t")
                .append(esc(dex.id)).append('\t')
                .append(esc(dex.fileName)).append('\t')
                .append(esc(dex.storedPath)).append('\t')
                .append(if (dex.enabled) "1" else "0").append('\t')
                .append(dex.classCount).append('\t')
                .append(esc(dex.startupClassName)).append('\t')
                .append(esc(dex.startupMethodName))
                .append('\n')
        }
        for (ov in config.overlays) {
            sb.append("OV\t")
                .append(esc(ov.id)).append('\t')
                .append(esc(ov.targetPath)).append('\t')
                .append(esc(ov.storedPath)).append('\t')
                .append(ov.action.name)
                .append('\n')
        }
        return sb.toString()
    }

    fun deserializeConfig(raw: String): PayloadLabConfig {
        var order = LoadOrderMode.GADGET_FIRST
        val sos = mutableListOf<ExtraSoEntry>()
        val dexes = mutableListOf<ExtraDexEntry>()
        val overlays = mutableListOf<OverlayEntry>()

        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val p = line.split('\t')
            when (p.firstOrNull()) {
                "LOAD_ORDER" -> {
                    order = runCatching { LoadOrderMode.valueOf(p.getOrNull(1).orEmpty()) }
                        .getOrDefault(LoadOrderMode.GADGET_FIRST)
                }
                "SO" -> if (p.size >= 8) {
                    sos.add(
                        ExtraSoEntry(
                            id = unesc(p[1]),
                            fileName = unesc(p[2]),
                            abi = unesc(p[3]),
                            storedPath = unesc(p[4]),
                            autoLoad = p[5] == "1",
                            safeWrapper = p[6] == "1",
                            is16KbAligned = p[7] == "1"
                        )
                    )
                }
                "DEX" -> if (p.size >= 8) {
                    dexes.add(
                        ExtraDexEntry(
                            id = unesc(p[1]),
                            fileName = unesc(p[2]),
                            storedPath = unesc(p[3]),
                            enabled = p[4] == "1",
                            classCount = p[5].toIntOrNull() ?: 0,
                            startupClassName = unesc(p[6]),
                            startupMethodName = unesc(p[7])
                        )
                    )
                }
                "OV" -> if (p.size >= 5) {
                    val action = runCatching { OverlayAction.valueOf(p[4]) }
                        .getOrDefault(OverlayAction.ADD_OR_REPLACE)
                    overlays.add(
                        OverlayEntry(
                            id = unesc(p[1]),
                            targetPath = unesc(p[2]),
                            storedPath = unesc(p[3]),
                            action = action
                        )
                    )
                }
            }
        }
        return PayloadLabConfig(
            extraSos = sos,
            extraDexes = dexes,
            overlays = overlays,
            loadOrderMode = order
        )
    }

    fun saveConfig(file: File, config: PayloadLabConfig) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(serializeConfig(config), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    fun loadConfig(file: File): PayloadLabConfig {
        if (!file.exists() || !file.isFile) return PayloadLabConfig()
        return runCatching { deserializeConfig(file.readText(Charsets.UTF_8)) }
            .getOrDefault(PayloadLabConfig())
    }

    // --- Execution Pipeline ---

    fun applyToUnzippedApk(
        unzippedDir: File,
        workDir: File,
        startupClassName: String?,
        config: PayloadLabConfig,
        onLog: (String) -> Unit = {}
    ): PayloadOutcome {
        if (config.isEmpty()) return PayloadOutcome()

        val logs = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val injectedSoNames = mutableListOf<String>()
        val assignedDexNames = mutableListOf<String>()
        var injectedSoCount = 0
        var injectedDexCount = 0
        var addedOverlayCount = 0
        var deletedOverlayCount = 0

        val pendingSoLoads = mutableListOf<Pair<String, Boolean>>() // (loadLibName, safeWrapper)
        val pendingDexHooks = mutableListOf<Pair<String, String>>() // (className, methodSig)

        // 1. Multi-.so injection with ELF & ABI validation
        for (so in config.extraSos) {
            val src = File(so.storedPath)
            if (!src.exists() || !src.isFile) {
                val w = "Payload Lab: missing .so file ${so.fileName}"
                warnings.add(w)
                onLog("Warning: $w")
                continue
            }
            val elfErr = ElfValidator.validateForAbi(src, so.abi)
            if (elfErr != null) {
                val w = "Payload Lab rejected ${so.fileName}: $elfErr"
                warnings.add(w)
                onLog("Warning: $w")
                continue
            }
            val normalizedName = ConfigValidator.normalizeLibraryName(so.fileName).fileName
            val destDir = File(unzippedDir, "lib/${so.abi}").apply { mkdirs() }
            src.copyTo(File(destDir, normalizedName), overwrite = true)
            injectedSoCount++
            injectedSoNames.add("${so.abi}/$normalizedName")
            val msg = "Payload Lab: injected lib/${so.abi}/$normalizedName"
            logs.add(msg)
            onLog(msg)
            if (so.autoLoad) {
                val loadName = ConfigValidator.normalizeLibraryName(so.fileName).loadLibraryName
                if (pendingSoLoads.none { it.first == loadName }) {
                    pendingSoLoads.add(loadName to so.safeWrapper)
                }
            }
        }

        // 2. Extra classesN.dex side-loading
        val existingDexFiles = DexPatcher.listOrderedDexFiles(unzippedDir)
        var nextDexIndex = existingDexFiles.mapNotNull { f ->
            val n = f.name.removePrefix("classes").removeSuffix(".dex")
            if (n.isEmpty()) 1 else n.toIntOrNull()
        }.maxOrNull()?.plus(1) ?: 1

        for (dex in config.extraDexes) {
            if (!dex.enabled) continue
            val src = File(dex.storedPath)
            val check = inspectDexFile(src)
            if (!check.isValid) {
                val w = "Payload Lab rejected ${dex.fileName}: ${check.error}"
                warnings.add(w)
                onLog("Warning: $w")
                continue
            }
            val assignedName = if (nextDexIndex <= 1) "classes.dex" else "classes$nextDexIndex.dex"
            nextDexIndex++
            src.copyTo(File(unzippedDir, assignedName), overwrite = true)
            injectedDexCount++
            assignedDexNames.add(assignedName)
            val msg = "Payload Lab: side-loaded $assignedName (${dex.fileName}, ${check.classCount} classes)"
            logs.add(msg)
            onLog(msg)

            val hookCls = dex.startupClassName.trim()
            val hookMethod = dex.startupMethodName.trim().ifBlank { "init()V" }
            if (hookCls.isNotEmpty()) {
                val normalizedMethod = if (hookMethod.contains("(")) hookMethod else "$hookMethod()V"
                pendingDexHooks.add(hookCls to normalizedMethod)
            }
        }

        // 3. Inject startup loadLibrary & extra-DEX static bootstrap calls cleanly into hooked class
        if ((pendingSoLoads.isNotEmpty() || pendingDexHooks.isNotEmpty()) && !startupClassName.isNullOrBlank()) {
            val targetDex = DexPatcher.indexCandidates(unzippedDir, listOf(startupClassName))
                .matchedCandidates.firstOrNull()
            if (targetDex != null) {
                val payloadWork = File(workDir, "payload_lab_smali").apply {
                    deleteRecursively()
                    mkdirs()
                }
                try {
                    val srcDir = File(payloadWork, "src").apply { mkdirs() }
                    GadgetInjector.disassembleDex(targetDex.dexFile, srcDir, targetDex.apiLevel)
                    val smaliFile = File(srcDir, startupClassName.replace('.', '/') + ".smali")
                    if (smaliFile.exists()) {
                        var changed = false
                        // Inject custom .so loads in user order (prepend if CUSTOM_SO_FIRST is done via safe insertion)
                        val orderedLoads = if (config.loadOrderMode == LoadOrderMode.CUSTOM_SO_FIRST) {
                            pendingSoLoads.reversed()
                        } else {
                            pendingSoLoads
                        }
                        for ((libName, safeWrap) in orderedLoads) {
                            val res = GadgetInjector.injectLoadLibraryWithFallback(
                                smaliFile = smaliFile,
                                libName = libName,
                                preferredMethod = "clinit",
                                safeWrapper = safeWrap
                            )
                            if (res.success && !res.alreadyInjected) {
                                changed = true
                                val m = "Payload Lab: hooked loadLibrary(\"$libName\") in $startupClassName::${res.hookMethod}"
                                logs.add(m)
                                onLog(m)
                            } else if (!res.success) {
                                warnings.add("Could not hook loadLibrary(\"$libName\"): ${res.reason}")
                            }
                        }

                        // Inject extra DEX static zero-arg bootstrap calls safely inside try/catch Throwable
                        if (pendingDexHooks.isNotEmpty()) {
                            val lines = smaliFile.readLines().toMutableList()
                            for ((clsName, methodSig) in pendingDexHooks) {
                                val res = injectStaticBootstrapCall(lines, clsName, methodSig)
                                if (res.first) {
                                    changed = true
                                    val m = "Payload Lab: hooked $clsName->$methodSig on startup"
                                    logs.add(m)
                                    onLog(m)
                                } else {
                                    warnings.add("Could not hook $clsName->$methodSig: ${res.second}")
                                }
                            }
                            smaliFile.writeText(lines.joinToString("\n"), Charsets.UTF_8)
                        }

                        if (changed) {
                            val tempDex = File(payloadWork, "rebuilt_${targetDex.dexFile.name}")
                            GadgetInjector.reassembleDex(srcDir, tempDex, targetDex.apiLevel)
                            tempDex.copyTo(targetDex.dexFile, overwrite = true)
                        }
                    } else {
                        warnings.add("Payload Lab: startup smali missing for $startupClassName")
                    }
                } catch (e: Exception) {
                    warnings.add("Payload Lab rollback (${targetDex.dexFile.name}): ${e.message ?: e.javaClass.simpleName}")
                } finally {
                    payloadWork.deleteRecursively()
                }
            } else {
                warnings.add("Payload Lab: startup class $startupClassName not found for auto-load hooks")
            }
        }

        // 4. Safe assets/ and res/raw/ overlay operations
        for (ov in config.overlays) {
            val safeRel = normalizeOverlayPath(ov.targetPath)
            if (safeRel == null) {
                val w = "Payload Lab blocked unsafe overlay path: ${ov.targetPath}"
                warnings.add(w)
                onLog("Warning: $w")
                continue
            }
            val dest = File(unzippedDir, safeRel)
            when (ov.action) {
                OverlayAction.ADD_OR_REPLACE -> {
                    val src = File(ov.storedPath)
                    if (!src.exists() || !src.isFile) {
                        warnings.add("Payload Lab: missing overlay file for $safeRel")
                        continue
                    }
                    dest.parentFile?.mkdirs()
                    src.copyTo(dest, overwrite = true)
                    addedOverlayCount++
                    val m = "Payload Lab: overlay applied -> $safeRel"
                    logs.add(m)
                    onLog(m)
                }
                OverlayAction.DELETE -> {
                    if (dest.exists()) {
                        dest.deleteRecursively()
                        deletedOverlayCount++
                        val m = "Payload Lab: removed overlay target -> $safeRel"
                        logs.add(m)
                        onLog(m)
                    } else {
                        logs.add("Payload Lab: delete target not present ($safeRel)")
                    }
                }
            }
        }

        return PayloadOutcome(
            injectedSoCount = injectedSoCount,
            injectedDexCount = injectedDexCount,
            addedOverlayCount = addedOverlayCount,
            deletedOverlayCount = deletedOverlayCount,
            injectedSoNames = injectedSoNames,
            assignedDexNames = assignedDexNames,
            logs = logs,
            warnings = warnings
        )
    }

    internal fun injectStaticBootstrapCall(
        lines: MutableList<String>,
        targetClassName: String,
        methodSignature: String
    ): Pair<Boolean, String> {
        val descriptor = "L${targetClassName.trim().replace('.', '/')};->$methodSignature"
        if (lines.any { it.contains(descriptor) }) {
            return true to "already hooked"
        }

        var startIdx = -1
        var endIdx = -1
        for (i in lines.indices) {
            val line = lines[i].trim()
            if (startIdx == -1 && line.startsWith(".method") && line.contains("static") && line.contains("constructor <clinit>()V")) {
                startIdx = i
            } else if (startIdx != -1 && line.startsWith(".end method")) {
                endIdx = i
                break
            }
        }
        if (startIdx == -1 || endIdx == -1) {
            val base = lines.size
            lines.add("")
            lines.add(".method static constructor <clinit>()V")
            lines.add("    .locals 1")
            lines.add("    return-void")
            lines.add(".end method")
            startIdx = base + 1
            endIdx = base + 4
        }

        var regIdx = -1
        var currentLocals = 0
        for (i in (startIdx + 1) until endIdx) {
            val t = lines[i].trim()
            if (t.startsWith(".locals ")) {
                regIdx = i
                currentLocals = t.substringAfter(".locals").trim().toIntOrNull() ?: 0
                break
            } else if (t.startsWith(".registers ")) {
                return false to "<clinit> uses .registers"
            }
        }
        val excReg = if (currentLocals == 0) {
            if (regIdx != -1) lines[regIdx] = "    .locals 1"
            else {
                lines.add(startIdx + 1, "    .locals 1")
                regIdx = startIdx + 1
                endIdx++
            }
            "v0"
        } else {
            "v0"
        }

        var insertIdx = (if (regIdx != -1) regIdx else startIdx) + 1
        while (insertIdx < endIdx) {
            val t = lines[insertIdx].trim()
            if (t.isEmpty() || t.startsWith("#") || t.startsWith(".line") || t.startsWith(".prologue") || t.startsWith(".source")) {
                insertIdx++
            } else {
                break
            }
        }
        val body = lines.subList(startIdx, endIdx).joinToString("\n")
        var suffix = 0
        while (body.contains("_gp_dex_$suffix")) suffix++

        val snippet = listOf(
            "    :try_start_gp_dex_$suffix",
            "    invoke-static {}, $descriptor",
            "    :try_end_gp_dex_$suffix",
            "    .catch Ljava/lang/Throwable; {:try_start_gp_dex_$suffix .. :try_end_gp_dex_$suffix} :catch_gp_dex_$suffix",
            "    goto :after_gp_dex_$suffix",
            "    :catch_gp_dex_$suffix",
            "    move-exception $excReg",
            "    :after_gp_dex_$suffix"
        )
        lines.addAll(insertIdx, snippet)
        return true to "<clinit>()V"
    }

    private fun esc(value: String): String =
        value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(value[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
