package top.wsdx233.gadgeter.patcher

import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.io.File

/**
 * Pure-JVM Smali Micro-Patcher Engine for Wave 2 Stage 1.
 *
 * Scans multi-DEX files via dexlib2, disassembles only affected DEX files,
 * applies register-safe built-in QA/diagnostic patches and custom find/replace
 * rules, records real before/after Smali diffs, and reassembles with rollback safety.
 */
object SmaliPatchEngine {

    const val MODULE_DISABLE_FLAG_SECURE = "disable_flag_secure"
    const val MODULE_DISABLE_SURFACE_SECURE = "disable_surface_secure"
    const val MODULE_ENABLE_WEBVIEW_DEBUG = "enable_webview_debug"
    const val MODULE_STARTUP_LOGCAT = "startup_logcat_beacon"

    private const val WINDOW_ADD_FLAGS = "Landroid/view/Window;->addFlags(I)V"
    private const val WINDOW_SET_FLAGS = "Landroid/view/Window;->setFlags(II)V"
    private const val SURFACE_SET_SECURE = "Landroid/view/SurfaceView;->setSecure(Z)V"
    private const val WEBVIEW_SET_DEBUG = "Landroid/webkit/WebView;->setWebContentsDebuggingEnabled(Z)V"
    private const val ANDROID_LOG_I = "Landroid/util/Log;->i(Ljava/lang/String;Ljava/lang/String;)I"

    enum class ModuleCategory {
        DEX_WIDE,
        STARTUP
    }

    data class BuiltInModule(
        val id: String,
        val title: String,
        val description: String,
        val category: ModuleCategory
    )

    val builtInModules: List<BuiltInModule> = listOf(
        BuiltInModule(
            id = MODULE_DISABLE_FLAG_SECURE,
            title = "Remove FLAG_SECURE",
            description = "Masks bit 0x2000 before Window.setFlags/addFlags calls across all DEX files.",
            category = ModuleCategory.DEX_WIDE
        ),
        BuiltInModule(
            id = MODULE_DISABLE_SURFACE_SECURE,
            title = "Unlock SurfaceView.setSecure",
            description = "Forces SurfaceView.setSecure(false) using a safe register across all DEX files.",
            category = ModuleCategory.DEX_WIDE
        ),
        BuiltInModule(
            id = MODULE_ENABLE_WEBVIEW_DEBUG,
            title = "Enable WebView Debugging",
            description = "Safely calls WebView.setWebContentsDebuggingEnabled(true) at app startup.",
            category = ModuleCategory.STARTUP
        ),
        BuiltInModule(
            id = MODULE_STARTUP_LOGCAT,
            title = "Startup Logcat Beacon",
            description = "Emits Log.i(\"Gadgeter\", message) when the hooked startup class loads.",
            category = ModuleCategory.STARTUP
        )
    )

    data class CustomSmaliRule(
        val id: String,
        val name: String,
        val classFilter: String = "",
        val findPattern: String,
        val replaceWith: String,
        val useRegex: Boolean = false,
        val enabled: Boolean = true
    )

    data class PatcherConfig(
        val enabledModuleIds: Set<String> = emptySet(),
        val startupLogTag: String = "Gadgeter",
        val startupLogMessage: String = "Smali patcher active",
        val customRules: List<CustomSmaliRule> = emptyList()
    ) {
        fun activeCount(): Int = enabledModuleIds.size + customRules.count { it.enabled && it.findPattern.isNotEmpty() }
        fun isEmpty(): Boolean = activeCount() == 0
    }

    data class DiffSnippet(
        val moduleId: String,
        val className: String,
        val beforeLine: String,
        val afterLine: String
    )

    data class ApplyOutcome(
        val modifiedDexCount: Int = 0,
        val totalChanges: Int = 0,
        val appliedByModule: Map<String, Int> = emptyMap(),
        val diffs: List<DiffSnippet> = emptyList(),
        val logs: List<String> = emptyList(),
        val warnings: List<String> = emptyList()
    )

    // --- Pure-JVM Escaped TSV Config Persistence ---

    fun serializeConfig(config: PatcherConfig): String {
        val sb = StringBuilder()
        sb.append("VERSION\t1\n")
        sb.append("MODULES\t").append(config.enabledModuleIds.sorted().joinToString(",")).append('\n')
        sb.append("LOG_TAG\t").append(escapeField(config.startupLogTag)).append('\n')
        sb.append("LOG_MSG\t").append(escapeField(config.startupLogMessage)).append('\n')
        for (rule in config.customRules) {
            sb.append("RULE\t")
                .append(escapeField(rule.id)).append('\t')
                .append(escapeField(rule.name)).append('\t')
                .append(escapeField(rule.classFilter)).append('\t')
                .append(escapeField(rule.findPattern)).append('\t')
                .append(escapeField(rule.replaceWith)).append('\t')
                .append(if (rule.useRegex) "1" else "0").append('\t')
                .append(if (rule.enabled) "1" else "0")
                .append('\n')
        }
        return sb.toString()
    }

    fun deserializeConfig(raw: String): PatcherConfig {
        val modules = LinkedHashSet<String>()
        var logTag = "Gadgeter"
        var logMsg = "Smali patcher active"
        val rules = mutableListOf<CustomSmaliRule>()

        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "MODULES" -> {
                    parts.getOrNull(1)?.split(',')
                        ?.map { it.trim() }
                        ?.filter { it.isNotEmpty() }
                        ?.forEach { modules.add(it) }
                }
                "LOG_TAG" -> logTag = unescapeField(parts.getOrNull(1).orEmpty()).ifBlank { "Gadgeter" }
                "LOG_MSG" -> logMsg = unescapeField(parts.getOrNull(1).orEmpty())
                "RULE" -> if (parts.size >= 8) {
                    rules.add(
                        CustomSmaliRule(
                            id = unescapeField(parts[1]),
                            name = unescapeField(parts[2]),
                            classFilter = unescapeField(parts[3]),
                            findPattern = unescapeField(parts[4]),
                            replaceWith = unescapeField(parts[5]),
                            useRegex = parts[6] == "1",
                            enabled = parts[7] == "1"
                        )
                    )
                }
            }
        }
        return PatcherConfig(
            enabledModuleIds = modules,
            startupLogTag = logTag,
            startupLogMessage = logMsg,
            customRules = rules
        )
    }

    fun saveConfig(configFile: File, config: PatcherConfig) {
        configFile.parentFile?.mkdirs()
        val tmp = File(configFile.parentFile, "${configFile.name}.tmp")
        tmp.writeText(serializeConfig(config), Charsets.UTF_8)
        if (!tmp.renameTo(configFile)) {
            tmp.copyTo(configFile, overwrite = true)
            tmp.delete()
        }
    }

    fun loadConfig(configFile: File): PatcherConfig {
        if (!configFile.exists() || !configFile.isFile) return PatcherConfig()
        return runCatching { deserializeConfig(configFile.readText(Charsets.UTF_8)) }
            .getOrDefault(PatcherConfig())
    }

    // --- Validation helper for UI ---

    fun validateCustomRule(rule: CustomSmaliRule): String? {
        if (rule.name.isBlank()) return "Rule name is required"
        if (rule.findPattern.isEmpty()) return "Find pattern is required"
        if (rule.useRegex) {
            try {
                Regex(rule.findPattern)
            } catch (e: Exception) {
                return "Invalid regex: ${e.message ?: "syntax error"}"
            }
        }
        return null
    }

    // --- Main Multi-DEX Execution Engine ---

    fun applyModulesToUnzippedApk(
        unzippedDir: File,
        workDir: File,
        startupClassName: String?,
        config: PatcherConfig,
        onLog: (String) -> Unit = {}
    ): ApplyOutcome {
        if (config.isEmpty()) return ApplyOutcome()

        val dexFiles = DexPatcher.listOrderedDexFiles(unzippedDir)
        if (dexFiles.isEmpty()) {
            return ApplyOutcome(warnings = listOf("No DEX files found for Smali micro-patching"))
        }

        val wantFlagSecure = MODULE_DISABLE_FLAG_SECURE in config.enabledModuleIds
        val wantSurfaceSecure = MODULE_DISABLE_SURFACE_SECURE in config.enabledModuleIds
        val wantWebViewDebug = MODULE_ENABLE_WEBVIEW_DEBUG in config.enabledModuleIds
        val wantLogcat = MODULE_STARTUP_LOGCAT in config.enabledModuleIds
        val activeRules = config.customRules.filter { it.enabled && it.findPattern.isNotEmpty() }

        val startupDescriptor = startupClassName?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "L${it.replace('.', '/')};" }

        val logs = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val diffs = mutableListOf<DiffSnippet>()
        val counts = LinkedHashMap<String, Int>()
        var modifiedDexCount = 0
        var totalChanges = 0
        var webViewInjected = false
        var logcatInjected = false

        val smaliWorkRoot = File(workDir, "smali_patcher_work").apply {
            deleteRecursively()
            mkdirs()
        }

        try {
            for (dexFile in dexFiles) {
                val dex = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
                val apiLevel = dex.opcodes.api

                // Determine if this DEX even needs disassembly
                val hasStartupClass = startupDescriptor != null && dex.classes.any { it.type == startupDescriptor }
                var needsFlagSecure = false
                var needsSurfaceSecure = false
                if (wantFlagSecure || wantSurfaceSecure) {
                    outer@ for (cls in dex.classes) {
                        for (method in cls.methods) {
                            val impl = method.implementation ?: continue
                            for (insn in impl.instructions) {
                                if (insn is ReferenceInstruction && insn.reference is MethodReference) {
                                    val ref = insn.reference.toString()
                                    if (wantFlagSecure && (ref == WINDOW_ADD_FLAGS || ref == WINDOW_SET_FLAGS)) {
                                        needsFlagSecure = true
                                    }
                                    if (wantSurfaceSecure && ref == SURFACE_SET_SECURE) {
                                        needsSurfaceSecure = true
                                    }
                                    if ((!wantFlagSecure || needsFlagSecure) && (!wantSurfaceSecure || needsSurfaceSecure)) {
                                        break@outer
                                    }
                                }
                            }
                        }
                    }
                }

                val needStartupHere = hasStartupClass && (
                    (wantWebViewDebug && !webViewInjected) || (wantLogcat && !logcatInjected)
                    )
                val needCustomHere = activeRules.isNotEmpty()

                if (!needsFlagSecure && !needsSurfaceSecure && !needStartupHere && !needCustomHere) {
                    continue
                }

                val dexOutDir = File(smaliWorkRoot, "src_${dexFile.nameWithoutExtension}").apply { mkdirs() }
                GadgetInjector.disassembleDex(dexFile, dexOutDir, apiLevel)

                var dexChanged = false

                // 1. Startup injections on hooked Application/Activity class
                if (needStartupHere) {
                    val targetClass = startupClassName ?: ""
                    val startupSmali = File(dexOutDir, targetClass.replace('.', '/') + ".smali")
                    if (startupSmali.exists()) {
                        var lines = startupSmali.readLines().toMutableList()
                        var startupModified = false

                        if (wantWebViewDebug && !webViewInjected) {
                            val res = injectSafeWebViewDebug(lines)
                            if (res.first) {
                                webViewInjected = true
                                startupModified = true
                                dexChanged = true
                                totalChanges++
                                counts[MODULE_ENABLE_WEBVIEW_DEBUG] = (counts[MODULE_ENABLE_WEBVIEW_DEBUG] ?: 0) + 1
                                diffs.add(
                                    DiffSnippet(
                                        moduleId = MODULE_ENABLE_WEBVIEW_DEBUG,
                                        className = targetClass,
                                        beforeLine = "// ${res.second} (no WebView debug)",
                                        afterLine = "WebView.setWebContentsDebuggingEnabled(true) [try/catch]"
                                    )
                                )
                            } else {
                                warnings.add("WebView debug skipped on $targetClass: ${res.second}")
                            }
                        }

                        if (wantLogcat && !logcatInjected) {
                            val res = injectStartupLogcat(
                                lines = lines,
                                tag = config.startupLogTag.ifBlank { "Gadgeter" },
                                message = config.startupLogMessage.ifBlank { "Smali patcher active" }
                            )
                            if (res.first) {
                                logcatInjected = true
                                startupModified = true
                                dexChanged = true
                                totalChanges++
                                counts[MODULE_STARTUP_LOGCAT] = (counts[MODULE_STARTUP_LOGCAT] ?: 0) + 1
                                diffs.add(
                                    DiffSnippet(
                                        moduleId = MODULE_STARTUP_LOGCAT,
                                        className = targetClass,
                                        beforeLine = "// ${res.second}",
                                        afterLine = "Log.i(\"${config.startupLogTag}\", \"${config.startupLogMessage}\")"
                                    )
                                )
                            } else {
                                warnings.add("Logcat beacon skipped on $targetClass: ${res.second}")
                            }
                        }

                        if (startupModified) {
                            startupSmali.writeText(lines.joinToString("\n"), Charsets.UTF_8)
                        }
                    }
                }

                // 2. DEX-wide scan for FLAG_SECURE, SurfaceView.setSecure, and custom rules
                val smaliFiles = dexOutDir.walkTopDown().filter { it.isFile && it.extension == "smali" }.toList()
                for (smaliFile in smaliFiles) {
                    val relClass = smaliFile.relativeTo(dexOutDir).path
                        .replace(File.separatorChar, '/')
                        .removeSuffix(".smali")
                        .replace('/', '.')

                    val matchingRules = activeRules.filter { rule ->
                        rule.classFilter.isBlank() || relClass.contains(rule.classFilter, ignoreCase = true)
                    }

                    if (!needsFlagSecure && !needsSurfaceSecure && matchingRules.isEmpty()) continue

                    val originalText = smaliFile.readText(Charsets.UTF_8)
                    val mightNeedFlag = needsFlagSecure &&
                        (originalText.contains(WINDOW_ADD_FLAGS) || originalText.contains(WINDOW_SET_FLAGS))
                    val mightNeedSurface = needsSurfaceSecure && originalText.contains(SURFACE_SET_SECURE)

                    if (!mightNeedFlag && !mightNeedSurface && matchingRules.isEmpty()) continue

                    var lines = originalText.lines().toMutableList()
                    var fileChanged = false

                    if (mightNeedFlag) {
                        val (changedCount, snippetList) = patchFlagSecureInSmali(lines, relClass)
                        if (changedCount > 0) {
                            fileChanged = true
                            dexChanged = true
                            totalChanges += changedCount
                            counts[MODULE_DISABLE_FLAG_SECURE] = (counts[MODULE_DISABLE_FLAG_SECURE] ?: 0) + changedCount
                            diffs.addAll(snippetList.take(20 - diffs.size.coerceAtMost(20)))
                        }
                    }

                    if (mightNeedSurface) {
                        val (changedCount, snippetList) = patchSurfaceSecureInSmali(lines, relClass)
                        if (changedCount > 0) {
                            fileChanged = true
                            dexChanged = true
                            totalChanges += changedCount
                            counts[MODULE_DISABLE_SURFACE_SECURE] = (counts[MODULE_DISABLE_SURFACE_SECURE] ?: 0) + changedCount
                            diffs.addAll(snippetList.take(20 - diffs.size.coerceAtMost(20)))
                        }
                    }

                    if (matchingRules.isNotEmpty()) {
                        var joined = lines.joinToString("\n")
                        for (rule in matchingRules) {
                            val (updated, hitCount, sampleBefore, sampleAfter) = applyCustomRule(joined, rule)
                            if (hitCount > 0) {
                                joined = updated
                                fileChanged = true
                                dexChanged = true
                                totalChanges += hitCount
                                val key = "custom:${rule.name}"
                                counts[key] = (counts[key] ?: 0) + hitCount
                                if (diffs.size < 25) {
                                    diffs.add(
                                        DiffSnippet(
                                            moduleId = key,
                                            className = relClass,
                                            beforeLine = sampleBefore.take(120),
                                            afterLine = sampleAfter.take(120)
                                        )
                                    )
                                }
                            }
                        }
                        if (fileChanged) {
                            lines = joined.lines().toMutableList()
                        }
                    }

                    if (fileChanged) {
                        smaliFile.writeText(lines.joinToString("\n"), Charsets.UTF_8)
                    }
                }

                // 3. Reassemble only if modified (into temp file first for rollback safety)
                if (dexChanged) {
                    val tempDex = File(smaliWorkRoot, "rebuilt_${dexFile.name}")
                    try {
                        GadgetInjector.reassembleDex(dexOutDir, tempDex, apiLevel)
                        tempDex.copyTo(dexFile, overwrite = true)
                        modifiedDexCount++
                        val msg = "Smali Patcher: updated ${dexFile.name} (API $apiLevel)"
                        logs.add(msg)
                        onLog(msg)
                    } catch (e: Exception) {
                        val warn = "Rollback ${dexFile.name}: Smali reassembly failed (${e.message ?: e.javaClass.simpleName})"
                        warnings.add(warn)
                        onLog("Warning: $warn")
                    }
                }
                dexOutDir.deleteRecursively()
            }
        } finally {
            smaliWorkRoot.deleteRecursively()
        }

        if (wantWebViewDebug && !webViewInjected) {
            warnings.add("WebView debug could not find startup class: ${startupClassName ?: "none"}")
        }
        if (wantLogcat && !logcatInjected) {
            warnings.add("Startup Logcat beacon could not find startup class: ${startupClassName ?: "none"}")
        }

        return ApplyOutcome(
            modifiedDexCount = modifiedDexCount,
            totalChanges = totalChanges,
            appliedByModule = counts,
            diffs = diffs,
            logs = logs,
            warnings = warnings
        )
    }

    /**
     * Masks FLAG_SECURE (0x2000) out of Window.addFlags(flags) and Window.setFlags(flags, mask)
     * using a single register-free `and-int/lit16 vFlags, vFlags, -0x2001` instruction.
     * Note: -0x2001 (-8193) fits cleanly in a signed 16-bit literal.
     */
    internal fun patchFlagSecureInSmali(
        lines: MutableList<String>,
        className: String
    ): Pair<Int, List<DiffSnippet>> {
        val invokeRegex = Regex(
            """^(\s*)invoke-virtual\s*\{\s*([vp]\d+)\s*,\s*([vp]\d+)(\s*,\s*[vp]\d+)?\s*\}\s*,\s*Landroid/view/Window;->(addFlags\(I\)V|setFlags\(II\)V)\s*$"""
        )
        var changes = 0
        val diffs = mutableListOf<DiffSnippet>()
        var currentMethodLocals = 0
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trim()
            if (trimmed.startsWith(".method ")) {
                currentMethodLocals = 0
            } else if (trimmed.startsWith(".locals ")) {
                currentMethodLocals = trimmed.substringAfter(".locals").trim().toIntOrNull() ?: 0
            } else if (trimmed.startsWith(".registers ")) {
                currentMethodLocals = -1 // Unknown param offset
            }
            val match = invokeRegex.matchEntire(line)
            if (match != null) {
                val indent = match.groupValues[1]
                val flagsReg = match.groupValues[3]
                val methodSig = match.groupValues[5]
                val prevNonBlank = (i - 1 downTo 0).firstOrNull { lines[it].isNotBlank() }?.let { lines[it].trim() }.orEmpty()
                val alreadyMasked = prevNonBlank == "and-int/lit16 $flagsReg, $flagsReg, -0x2001"
                val regNum = flagsReg.drop(1).toIntOrNull() ?: 99
                val fits4Bit = when {
                    flagsReg.startsWith("v") -> regNum <= 15
                    flagsReg.startsWith("p") -> currentMethodLocals >= 0 && (currentMethodLocals + regNum) <= 15
                    else -> false
                }
                if (!alreadyMasked && fits4Bit) {
                    val maskLine = "${indent}and-int/lit16 $flagsReg, $flagsReg, -0x2001"
                    lines.add(i, maskLine)
                    changes++
                    if (diffs.size < 20) {
                        diffs.add(
                            DiffSnippet(
                                moduleId = MODULE_DISABLE_FLAG_SECURE,
                                className = className,
                                beforeLine = line.trim(),
                                afterLine = "and-int/lit16 $flagsReg, $flagsReg, -0x2001; Window->$methodSig"
                            )
                        )
                    }
                    i += 2
                    continue
                }
            }
            i++
        }
        return changes to diffs
    }

    /**
     * Rewrites `SurfaceView.setSecure(flag)` calls to pass `false` (`0x0`) using a freshly
     * allocated local register so no caller register or shared flag is ever clobbered.
     */
    internal fun patchSurfaceSecureInSmali(
        lines: MutableList<String>,
        className: String
    ): Pair<Int, List<DiffSnippet>> {
        val invokeRegex = Regex(
            """^(\s*)invoke-virtual\s*\{\s*([vp]\d+)\s*,\s*([vp]\d+)\s*\}\s*,\s*Landroid/view/SurfaceView;->setSecure\(Z\)V\s*$"""
        )
        var changes = 0
        val diffs = mutableListOf<DiffSnippet>()

        var methodStart = -1
        var i = 0
        while (i < lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.startsWith(".method ")) {
                methodStart = i
            } else if (trimmed.startsWith(".end method")) {
                methodStart = -1
            } else {
                val match = invokeRegex.matchEntire(lines[i])
                if (match != null && methodStart != -1) {
                    val indent = match.groupValues[1]
                    val surfReg = match.groupValues[2]
                    val prevNonBlank = (i - 1 downTo methodStart).firstOrNull { lines[it].isNotBlank() }?.let { lines[it].trim() }.orEmpty()
                    if (!prevNonBlank.endsWith(", 0x0") || !prevNonBlank.startsWith("const/4 ")) {
                        val addedReg = allocateFreshLocal(lines, methodStart, i)
                        if (addedReg != null && addedReg.second <= 15) {
                            val tmpReg = addedReg.first
                            lines.add(i, "${indent}const/4 $tmpReg, 0x0")
                            val oldLine = lines[i + 1]
                            val newLine = "${indent}invoke-virtual {$surfReg, $tmpReg}, $SURFACE_SET_SECURE"
                            lines[i + 1] = newLine
                            changes++
                            if (diffs.size < 20) {
                                diffs.add(
                                    DiffSnippet(
                                        moduleId = MODULE_DISABLE_SURFACE_SECURE,
                                        className = className,
                                        beforeLine = oldLine.trim(),
                                        afterLine = "const/4 $tmpReg, 0x0; ${newLine.trim()}"
                                    )
                                )
                            }
                            i += 2
                            continue
                        }
                    }
                }
            }
            i++
        }
        return changes to diffs
    }

    internal fun injectSafeWebViewDebug(lines: MutableList<String>): Pair<Boolean, String> {
        if (lines.any { it.contains(WEBVIEW_SET_DEBUG) }) {
            return true to "already injected"
        }
        return injectIntoStartupMethod(lines) { reg, regIdx, suffix ->
            val invokeLine = if (regIdx <= 15) {
                "    invoke-static {$reg}, $WEBVIEW_SET_DEBUG"
            } else {
                "    invoke-static/range {$reg .. $reg}, $WEBVIEW_SET_DEBUG"
            }
            listOf(
                "    :try_start_gpatch_wv_$suffix",
                "    const/4 $reg, 0x1",
                invokeLine,
                "    :try_end_gpatch_wv_$suffix",
                "    .catch Ljava/lang/Throwable; {:try_start_gpatch_wv_$suffix .. :try_end_gpatch_wv_$suffix} :catch_gpatch_wv_$suffix",
                "    goto :after_gpatch_wv_$suffix",
                "    :catch_gpatch_wv_$suffix",
                "    move-exception $reg",
                "    :after_gpatch_wv_$suffix"
            )
        }
    }

    internal fun injectStartupLogcat(
        lines: MutableList<String>,
        tag: String,
        message: String
    ): Pair<Boolean, String> {
        val escTag = escapeSmaliString(tag)
        val escMsg = escapeSmaliString(message)
        if (lines.any { it.contains(ANDROID_LOG_I) && it.contains("\"$escMsg\"") }) {
            return true to "already injected"
        }
        return injectIntoStartupMethodPair(lines) { r1, r2, r1Idx, r2Idx, suffix ->
            val invokeLine = if (r1Idx <= 15 && r2Idx <= 15) {
                "    invoke-static {$r1, $r2}, $ANDROID_LOG_I"
            } else {
                "    invoke-static/range {$r1 .. $r2}, $ANDROID_LOG_I"
            }
            listOf(
                "    :try_start_gpatch_log_$suffix",
                "    const-string $r1, \"$escTag\"",
                "    const-string $r2, \"$escMsg\"",
                invokeLine,
                "    :try_end_gpatch_log_$suffix",
                "    .catch Ljava/lang/Throwable; {:try_start_gpatch_log_$suffix .. :try_end_gpatch_log_$suffix} :catch_gpatch_log_$suffix",
                "    goto :after_gpatch_log_$suffix",
                "    :catch_gpatch_log_$suffix",
                "    move-exception $r1",
                "    :after_gpatch_log_$suffix"
            )
        }
    }

    private fun injectIntoStartupMethod(
        lines: MutableList<String>,
        builder: (reg: String, regIdx: Int, suffix: String) -> List<String>
    ): Pair<Boolean, String> {
        val (startIdx, endIdx, methodName) = findOrCreateClinit(lines) ?: return false to "no suitable startup method"
        var regIdx = findLocalsLine(lines, startIdx, endIdx)
        val currentRegs: Int
        if (regIdx == -1) {
            regIdx = startIdx + 1
            lines.add(regIdx, "    .locals 1")
            currentRegs = 0
        } else {
            val line = lines[regIdx].trim()
            if (!line.startsWith(".locals ")) return false to "$methodName uses .registers"
            currentRegs = line.substringAfter(".locals").trim().toIntOrNull() ?: 0
            if (currentRegs >= 254) return false to "register overflow"
            lines[regIdx] = "    .locals ${currentRegs + 1}"
        }
        val insertIdx = findSafeInsertPoint(lines, regIdx + 1, endIdx)
        val suffix = findUniqueSuffix(lines, startIdx, endIdx)
        val reg = "v$currentRegs"
        lines.addAll(insertIdx, builder(reg, currentRegs, suffix))
        return true to methodName
    }

    private fun injectIntoStartupMethodPair(
        lines: MutableList<String>,
        builder: (r1: String, r2: String, r1Idx: Int, r2Idx: Int, suffix: String) -> List<String>
    ): Pair<Boolean, String> {
        val (startIdx, endIdx, methodName) = findOrCreateClinit(lines) ?: return false to "no suitable startup method"
        var regIdx = findLocalsLine(lines, startIdx, endIdx)
        val currentRegs: Int
        if (regIdx == -1) {
            regIdx = startIdx + 1
            lines.add(regIdx, "    .locals 2")
            currentRegs = 0
        } else {
            val line = lines[regIdx].trim()
            if (!line.startsWith(".locals ")) return false to "$methodName uses .registers"
            currentRegs = line.substringAfter(".locals").trim().toIntOrNull() ?: 0
            if (currentRegs >= 253) return false to "register overflow"
            lines[regIdx] = "    .locals ${currentRegs + 2}"
        }
        val insertIdx = findSafeInsertPoint(lines, regIdx + 1, endIdx)
        val suffix = findUniqueSuffix(lines, startIdx, endIdx)
        lines.addAll(insertIdx, builder("v$currentRegs", "v${currentRegs + 1}", currentRegs, currentRegs + 1, suffix))
        return true to methodName
    }

    private fun findOrCreateClinit(lines: MutableList<String>): Triple<Int, Int, String>? {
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
        if (startIdx != -1 && endIdx != -1) {
            return Triple(startIdx, endIdx, "<clinit>()V")
        }
        val base = lines.size
        lines.add("")
        lines.add(".method static constructor <clinit>()V")
        lines.add("    .locals 0")
        lines.add("    return-void")
        lines.add(".end method")
        return Triple(base + 1, base + 4, "<clinit>()V")
    }

    private fun findLocalsLine(lines: List<String>, startIdx: Int, endIdx: Int): Int {
        for (i in (startIdx + 1) until endIdx.coerceAtMost(lines.size)) {
            val t = lines[i].trim()
            if (t.startsWith(".locals ") || t.startsWith(".registers ")) return i
        }
        return -1
    }

    private fun findSafeInsertPoint(lines: List<String>, fromIdx: Int, endIdx: Int): Int {
        var insertIdx = fromIdx
        var inAnnotation = false
        for (i in fromIdx until endIdx.coerceAtMost(lines.size)) {
            val line = lines[i].trim()
            when {
                inAnnotation -> {
                    insertIdx = i + 1
                    if (line == ".end annotation") inAnnotation = false
                }
                line.startsWith(".annotation") -> {
                    inAnnotation = true
                    insertIdx = i + 1
                }
                line.isEmpty() || line.startsWith("#") || line.startsWith(".prologue") ||
                    line.startsWith(".line") || line.startsWith(".local") ||
                    line.startsWith(".param") || line.startsWith(".source") -> {
                    insertIdx = i + 1
                }
                else -> break
            }
        }
        return insertIdx
    }

    private fun allocateFreshLocal(lines: MutableList<String>, methodStart: Int, methodEnd: Int): Pair<String, Int>? {
        val regIdx = findLocalsLine(lines, methodStart, methodEnd)
        if (regIdx == -1) return null
        val t = lines[regIdx].trim()
        if (!t.startsWith(".locals ")) return null
        val cur = t.substringAfter(".locals").trim().toIntOrNull() ?: return null
        if (cur >= 16) return null
        lines[regIdx] = "    .locals ${cur + 1}"
        return "v$cur" to cur
    }

    private fun findUniqueSuffix(lines: List<String>, startIdx: Int, endIdx: Int): String {
        val body = lines.subList(startIdx, endIdx.coerceAtMost(lines.size)).joinToString("\n")
        var idx = 0
        while (body.contains("_gpatch_wv_$idx") || body.contains("_gpatch_log_$idx")) idx++
        return idx.toString()
    }

    internal data class RuleResult(val updated: String, val hits: Int, val before: String, val after: String)

    internal fun applyCustomRule(content: String, rule: CustomSmaliRule): RuleResult {
        return if (rule.useRegex) {
            val regex = try { Regex(rule.findPattern) } catch (_: Exception) { return RuleResult(content, 0, "", "") }
            val firstMatch = regex.find(content) ?: return RuleResult(content, 0, "", "")
            val count = regex.findAll(content).count()
            val updated = regex.replace(content, rule.replaceWith)
            val replacedSample = try { regex.replace(firstMatch.value, rule.replaceWith) } catch (_: Exception) { rule.replaceWith }
            RuleResult(updated, count, firstMatch.value.trim(), replacedSample.trim())
        } else {
            if (!content.contains(rule.findPattern)) return RuleResult(content, 0, "", "")
            var hits = 0
            var idx = 0
            while (true) {
                val found = content.indexOf(rule.findPattern, idx)
                if (found == -1) break
                hits++
                idx = found + rule.findPattern.length
            }
            val updated = content.replace(rule.findPattern, rule.replaceWith)
            RuleResult(updated, hits, rule.findPattern.trim(), rule.replaceWith.trim())
        }
    }

    private fun escapeSmaliString(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")

    private fun escapeField(value: String): String =
        value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unescapeField(value: String): String {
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
