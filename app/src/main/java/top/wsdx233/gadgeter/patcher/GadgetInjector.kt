package top.wsdx233.gadgeter.patcher

import com.android.tools.smali.baksmali.Baksmali
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.smali.Smali
import com.android.tools.smali.smali.SmaliOptions
import java.io.File

object GadgetInjector {

    private const val LOAD_LIBRARY_REF = "Ljava/lang/System;->loadLibrary(Ljava/lang/String;)V"

    data class InjectionResult(
        val success: Boolean,
        val hookMethod: String = "",
        val alreadyInjected: Boolean = false,
        val reason: String? = null
    )

    fun disassembleDex(dexFile: File, outputDir: File, apiLevel: Int? = null) {
        val opcodes = if (apiLevel != null && apiLevel > 0) Opcodes.forApi(apiLevel) else Opcodes.getDefault()
        val dex = DexFileFactory.loadDexFile(dexFile, opcodes)
        val options = BaksmaliOptions().apply {
            localsDirective = true
        }
        Baksmali.disassembleDexFile(dex, outputDir, 4, options)
    }

    fun reassembleDex(smaliDir: File, outputDex: File, apiLevel: Int? = null) {
        val options = SmaliOptions()
        if (apiLevel != null && apiLevel > 0) {
            options.apiLevel = apiLevel
        }
        options.outputDexFile = outputDex.absolutePath
        Smali.assemble(options, listOf(smaliDir.absolutePath))
    }

    /**
     * Fast targeted Smali hook for huge DEX files: disassembles, patches, and reassembles
     * ONLY [targetClassName] and swaps the resulting ClassDef back into [dexFile],
     * avoiding writing thousands of untouched .smali files to flash storage.
     */
    fun patchSingleClassViaSmali(
        dexFile: File,
        workDir: File,
        targetClassName: String,
        libName: String,
        apiLevel: Int? = null,
        preferredMethod: String = "auto",
        safeWrapper: Boolean = false
    ): InjectionResult {
        val tempDir = File(workDir, "single_smali_${System.nanoTime()}").apply { mkdirs() }
        val singleOutDex = File(workDir, "single_out_${System.nanoTime()}.dex")
        val mergedOutDex = File(workDir, "merged_out_${System.nanoTime()}.dex")
        return try {
            val opcodes = if (apiLevel != null && apiLevel > 0) Opcodes.forApi(apiLevel) else Opcodes.getDefault()
            val dex = DexFileFactory.loadDexFile(dexFile, opcodes)
            val targetDescriptor = "L${targetClassName.replace('.', '/')};"
            val targetClass = dex.classes.firstOrNull { it.type == targetDescriptor }
                ?: return InjectionResult(success = false, reason = "Class not found in ${dexFile.name}")

            val singleDex = com.android.tools.smali.dexlib2.immutable.ImmutableDexFile(
                dex.opcodes,
                listOf(targetClass)
            )
            val bakOptions = BaksmaliOptions().apply {
                localsDirective = true
            }
            Baksmali.disassembleDexFile(singleDex, tempDir, 1, bakOptions)

            val smaliFile = File(tempDir, targetClassName.replace('.', '/') + ".smali")
            if (!smaliFile.exists()) {
                return InjectionResult(success = false, reason = "Targeted smali file missing")
            }

            val injectRes = injectLoadLibraryWithFallback(
                smaliFile = smaliFile,
                libName = libName,
                preferredMethod = preferredMethod,
                safeWrapper = safeWrapper
            )
            if (!injectRes.success || injectRes.alreadyInjected) {
                return injectRes
            }

            reassembleDex(tempDir, singleOutDex, apiLevel ?: dex.opcodes.api)
            val patchedSingleDex = DexFileFactory.loadDexFile(singleOutDex, dex.opcodes)
            val patchedClass = patchedSingleDex.classes.firstOrNull { it.type == targetDescriptor }
                ?: return InjectionResult(success = false, reason = "Patched class missing after reassembly")

            val updatedClasses = dex.classes.map { cls ->
                if (cls.type == targetDescriptor) patchedClass else cls
            }
            val mergedDex = com.android.tools.smali.dexlib2.immutable.ImmutableDexFile(dex.opcodes, updatedClasses)
            DexFileFactory.writeDexFile(mergedOutDex.absolutePath, mergedDex)
            if (!mergedOutDex.exists() || mergedOutDex.length() == 0L) {
                return InjectionResult(success = false, reason = "Merged DEX is empty")
            }
            mergedOutDex.copyTo(dexFile, overwrite = true)
            injectRes
        } catch (e: Exception) {
            InjectionResult(success = false, reason = "Targeted smali failed: ${e.message}")
        } finally {
            tempDir.deleteRecursively()
            singleOutDex.delete()
            mergedOutDex.delete()
        }
    }

    fun injectLoadLibrary(smaliFile: File, libName: String = "frida-gadget"): Boolean {
        return injectLoadLibraryWithFallback(smaliFile, libName).success
    }

    /**
     * Injects System.loadLibrary(libName) using the earliest safe hook point:
     * 1. Static initializer <clinit>()V (preferred)
     * 2. attachBaseContext(Landroid/content/Context;)V (fallback if <clinit> overflows registers)
     * 3. onCreate()V (fallback)
     */
    fun injectLoadLibraryWithFallback(
        smaliFile: File,
        libName: String = "frida-gadget",
        preferredMethod: String = "auto",
        safeWrapper: Boolean = false
    ): InjectionResult {
        if (!smaliFile.exists()) {
            return InjectionResult(success = false, reason = "Smali file not found")
        }
        val escapedLibName = escapeSmaliString(libName)
        val lines = smaliFile.readLines().toMutableList()

        val orderedHooks = when (preferredMethod) {
            "attachBaseContext" -> listOf("attachBaseContext", "onCreate", "clinit")
            "onCreate" -> listOf("onCreate", "attachBaseContext", "clinit")
            else -> listOf("clinit", "attachBaseContext", "onCreate")
        }

        var lastReason: String? = null
        for (hook in orderedHooks) {
            val result = when (hook) {
                "clinit" -> tryInjectIntoMethod(
                    lines = lines,
                    escapedLibName = escapedLibName,
                    methodName = "<clinit>()V",
                    isStatic = true,
                    allowCreateIfMissing = true,
                    safeWrapper = safeWrapper
                )
                "attachBaseContext" -> tryInjectIntoMethod(
                    lines = lines,
                    escapedLibName = escapedLibName,
                    methodName = "attachBaseContext(Landroid/content/Context;)V",
                    isStatic = false,
                    allowCreateIfMissing = false,
                    safeWrapper = safeWrapper
                )
                else -> {
                    val appOnCreate = tryInjectIntoMethod(
                        lines = lines,
                        escapedLibName = escapedLibName,
                        methodName = "onCreate()V",
                        isStatic = false,
                        allowCreateIfMissing = false,
                        safeWrapper = safeWrapper
                    )
                    if (appOnCreate.success) {
                        appOnCreate
                    } else {
                        tryInjectIntoMethod(
                            lines = lines,
                            escapedLibName = escapedLibName,
                            methodName = "onCreate(Landroid/os/Bundle;)V",
                            isStatic = false,
                            allowCreateIfMissing = false,
                            safeWrapper = safeWrapper
                        )
                    }
                }
            }
            if (result.success) {
                if (!result.alreadyInjected) {
                    smaliFile.writeText(lines.joinToString("\n"))
                }
                return result
            }
            lastReason = result.reason
        }

        return InjectionResult(
            success = false,
            reason = lastReason ?: "No patchable hook method found"
        )
    }

    private fun tryInjectIntoMethod(
        lines: MutableList<String>,
        escapedLibName: String,
        methodName: String,
        isStatic: Boolean,
        allowCreateIfMissing: Boolean,
        safeWrapper: Boolean
    ): InjectionResult {
        var startIdx = -1
        var endIdx = -1
        for (i in lines.indices) {
            val line = lines[i].trim()
            val matches = if (isStatic) {
                line.startsWith(".method") && line.contains("static") && line.contains("constructor $methodName")
            } else {
                line.startsWith(".method") && !line.contains("static") && !line.contains("abstract") &&
                    !line.contains("native") && line.endsWith(methodName)
            }
            if (startIdx == -1 && matches) {
                startIdx = i
            } else if (startIdx != -1 && line.startsWith(".end method")) {
                endIdx = i
                break
            }
        }

        if (startIdx == -1) {
            if (!allowCreateIfMissing) {
                return InjectionResult(success = false, reason = "$methodName not declared")
            }
            lines.add("")
            lines.add(".method static constructor <clinit>()V")
            lines.add("    .locals 1")
            lines.addAll(buildLoadSnippet("v0", 0, escapedLibName, safeWrapper, suffix = "0"))
            lines.add("    return-void")
            lines.add(".end method")
            return InjectionResult(success = true, hookMethod = methodName)
        }

        if (isAlreadyInjected(lines, startIdx, endIdx, escapedLibName)) {
            return InjectionResult(success = true, hookMethod = methodName, alreadyInjected = true)
        }

        var regIdx = -1
        var isLocals = true
        var currentRegs = 0
        for (i in (startIdx + 1) until endIdx) {
            val line = lines[i].trim()
            if (line.startsWith(".locals ")) {
                regIdx = i
                isLocals = true
                currentRegs = line.substringAfter(".locals").trim().toIntOrNull() ?: 0
                break
            } else if (line.startsWith(".registers ")) {
                regIdx = i
                isLocals = false
                currentRegs = line.substringAfter(".registers").trim().toIntOrNull() ?: 0
                break
            }
        }

        if (!isStatic && !isLocals) {
            // Avoid shifting p0/p1 parameter indices on instance methods using .registers
            return InjectionResult(success = false, reason = "$methodName uses .registers directive")
        }

        if (regIdx == -1) {
            regIdx = startIdx + 1
            lines.add(regIdx, "    .locals 1")
            isLocals = true
            currentRegs = 0
            endIdx++
        }

        if (currentRegs >= 255) {
            return InjectionResult(success = false, reason = "$methodName register overflow ($currentRegs)")
        }

        val newRegs = currentRegs + 1
        val targetReg = "v$currentRegs"
        lines[regIdx] = if (isLocals) "    .locals $newRegs" else "    .registers $newRegs"

        var insertIdx = regIdx + 1
        var inAnnotation = false

        for (i in (regIdx + 1) until endIdx) {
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
                line.isEmpty() ||
                    line.startsWith("#") ||
                    line.startsWith(".prologue") ||
                    line.startsWith(".line") ||
                    line.startsWith(".local") ||
                    line.startsWith(".param") ||
                    line.startsWith(".source") -> {
                    insertIdx = i + 1
                }
                else -> break
            }
        }

        val labelSuffix = findUniqueLabelSuffix(lines, startIdx, endIdx)
        val snippet = buildLoadSnippet(targetReg, currentRegs, escapedLibName, safeWrapper, labelSuffix)
        lines.addAll(insertIdx, snippet)
        return InjectionResult(success = true, hookMethod = methodName)
    }

    private fun buildLoadSnippet(
        targetReg: String,
        regIndex: Int,
        escapedLibName: String,
        safeWrapper: Boolean,
        suffix: String
    ): List<String> {
        val constLine = "    const-string $targetReg, \"$escapedLibName\""
        val invokeLine = if (regIndex <= 15) {
            "    invoke-static {$targetReg}, $LOAD_LIBRARY_REF"
        } else {
            "    invoke-static/range {$targetReg .. $targetReg}, $LOAD_LIBRARY_REF"
        }
        if (!safeWrapper) return listOf(constLine, invokeLine)
        return listOf(
            "    :try_start_gadgeter_$suffix",
            constLine,
            invokeLine,
            "    :try_end_gadgeter_$suffix",
            "    .catch Ljava/lang/UnsatisfiedLinkError; {:try_start_gadgeter_$suffix .. :try_end_gadgeter_$suffix} :catch_gadgeter_$suffix",
            "    goto :after_gadgeter_$suffix",
            "    :catch_gadgeter_$suffix",
            "    move-exception $targetReg",
            "    :after_gadgeter_$suffix"
        )
    }

    private fun findUniqueLabelSuffix(lines: List<String>, startIdx: Int, endIdx: Int): String {
        val slice = lines.subList(startIdx, endIdx).joinToString("\n")
        var n = 0
        while (slice.contains("gadgeter_$n")) n++
        return n.toString()
    }

    private fun isAlreadyInjected(
        lines: List<String>,
        startIdx: Int,
        endIdx: Int,
        escapedLibName: String
    ): Boolean {
        val needle = "\"$escapedLibName\""
        for (i in startIdx until endIdx) {
            val line = lines[i].trim()
            if (line.startsWith("const-string") && line.endsWith(needle)) {
                val reg = line.substringAfter(" ").substringBefore(",").trim()
                var seen = 0
                var j = i + 1
                while (j < endIdx && seen < 3) {
                    val next = lines[j].trim()
                    if (next.isNotEmpty() && !next.startsWith(".line") && !next.startsWith("#")) {
                        seen++
                        if (next.contains(LOAD_LIBRARY_REF) && next.contains(reg)) {
                            return true
                        }
                    }
                    j++
                }
            }
        }
        return false
    }

    private fun escapeSmaliString(value: String): String =
        value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
}
