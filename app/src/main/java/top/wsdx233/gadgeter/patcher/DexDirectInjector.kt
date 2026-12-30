package top.wsdx233.gadgeter.patcher

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.Opcodes
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction31c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.MethodImplementation
import com.android.tools.smali.dexlib2.iface.debug.DebugItem
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableDexFile
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction31c
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import java.io.File

/**
 * Fast in-memory DEX injector using dexlib2.
 * Patches only the target class's <clinit>()V without disassembling the whole DEX to smali files.
 * Falls back cleanly via result status when a class requires smali fallback hooks.
 */
object DexDirectInjector {

    private val LOAD_LIBRARY_REF = ImmutableMethodReference(
        "Ljava/lang/System;",
        "loadLibrary",
        listOf("Ljava/lang/String;"),
        "V"
    )

    data class DirectInjectResult(
        val success: Boolean,
        val hookMethod: String = "<clinit>()V",
        val alreadyInjected: Boolean = false,
        val reason: String? = null
    )

    fun injectIntoDex(
        dexFile: File,
        targetClassName: String,
        libName: String,
        apiLevel: Int? = null,
        tempOutputDex: File
    ): DirectInjectResult {
        return try {
            val opcodes = if (apiLevel != null && apiLevel > 0) Opcodes.forApi(apiLevel) else Opcodes.getDefault()
            val dex = DexFileFactory.loadDexFile(dexFile, opcodes)
            val targetDescriptor = "L${targetClassName.replace('.', '/')};"

            val targetClass = dex.classes.firstOrNull { it.type == targetDescriptor }
                ?: return DirectInjectResult(success = false, reason = "Class not found in ${dexFile.name}")

            val existingClinit = targetClass.directMethods.firstOrNull {
                it.name == "<clinit>" && it.parameterTypes.isEmpty() && it.returnType == "V"
            }

            if (existingClinit != null) {
                val impl = existingClinit.implementation
                if (impl != null && isAlreadyInjected(impl, libName)) {
                    return DirectInjectResult(success = true, hookMethod = "<clinit>()V", alreadyInjected = true)
                }
            }

            val useJumbo = shouldUseJumboString(dexFile)
            val newClinit = buildPatchedClinit(targetDescriptor, existingClinit, libName, useJumbo)
                ?: return DirectInjectResult(success = false, reason = "<clinit>()V register limit reached")

            val updatedDirectMethods = if (existingClinit != null) {
                targetClass.directMethods.map { method ->
                    if (method == existingClinit) newClinit else method
                }
            } else {
                targetClass.directMethods.toList() + newClinit
            }

            val allMethods = ArrayList<Method>(updatedDirectMethods.size + targetClass.virtualMethods.count()).apply {
                addAll(updatedDirectMethods)
                addAll(targetClass.virtualMethods)
            }

            val patchedClass: ClassDef = ImmutableClassDef(
                targetClass.type,
                targetClass.accessFlags,
                targetClass.superclass,
                targetClass.interfaces,
                targetClass.sourceFile,
                targetClass.annotations,
                targetClass.fields,
                allMethods
            )

            val updatedClasses = dex.classes.map { cls ->
                if (cls.type == targetDescriptor) patchedClass else cls
            }

            val outDex = ImmutableDexFile(dex.opcodes, updatedClasses)
            if (tempOutputDex.exists()) tempOutputDex.delete()
            DexFileFactory.writeDexFile(tempOutputDex.absolutePath, outDex)

            if (!tempOutputDex.exists() || tempOutputDex.length() < 112L) {
                return DirectInjectResult(success = false, reason = "Generated DEX file is empty or truncated")
            }
            if (!verifyWrittenDex(tempOutputDex)) {
                return DirectInjectResult(success = false, reason = "Generated DEX header verification failed")
            }

            tempOutputDex.copyTo(dexFile, overwrite = true)
            tempOutputDex.delete()
            DirectInjectResult(success = true, hookMethod = "<clinit>()V")
        } catch (e: Exception) {
            tempOutputDex.delete()
            DirectInjectResult(success = false, reason = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Selects CONST_STRING_JUMBO when a DEX file's string_ids_size approaches the 16-bit
     * index limit (65,535), preventing overflow failures on huge game/super-app DEX files.
     */
    fun selectConstStringOpcode(stringIdCount: Int): Opcode =
        if (stringIdCount >= 65_000) Opcode.CONST_STRING_JUMBO else Opcode.CONST_STRING

    private fun shouldUseJumboString(dexFile: File): Boolean {
        return runCatching {
            java.io.RandomAccessFile(dexFile, "r").use { raf ->
                if (raf.length() < 64L) return@use false
                val hdr = ByteArray(64)
                raf.readFully(hdr)
                // DEX header offset 56 (0x38): uint32 string_ids_size (little-endian)
                val count = (hdr[56].toInt() and 0xFF) or
                    ((hdr[57].toInt() and 0xFF) shl 8) or
                    ((hdr[58].toInt() and 0xFF) shl 16) or
                    ((hdr[59].toInt() and 0xFF) shl 24)
                selectConstStringOpcode(count) == Opcode.CONST_STRING_JUMBO
            }
        }.getOrDefault(false)
    }

    private fun verifyWrittenDex(dexFile: File): Boolean {
        return runCatching {
            java.io.RandomAccessFile(dexFile, "r").use { raf ->
                if (raf.length() < 112L) return@use false
                val magic = ByteArray(8)
                raf.readFully(magic)
                ApkIntegrityVerifier.hasValidDexMagic(magic)
            }
        }.getOrDefault(false)
    }

    private fun buildPatchedClinit(
        definingClass: String,
        existingClinit: Method?,
        libName: String,
        useJumbo: Boolean
    ): Method? {
        val libStrRef = ImmutableStringReference(libName)

        if (existingClinit == null || existingClinit.implementation == null) {
            val constInst = if (useJumbo) {
                ImmutableInstruction31c(Opcode.CONST_STRING_JUMBO, 0, libStrRef)
            } else {
                ImmutableInstruction21c(Opcode.CONST_STRING, 0, libStrRef)
            }
            val newImpl = ImmutableMethodImplementation(
                1,
                listOf(
                    constInst,
                    ImmutableInstruction35c(Opcode.INVOKE_STATIC, 1, 0, 0, 0, 0, 0, LOAD_LIBRARY_REF),
                    ImmutableInstruction10x(Opcode.RETURN_VOID)
                ),
                emptyList(),
                emptyList()
            )
            return ImmutableMethod(
                definingClass,
                "<clinit>",
                emptyList(),
                "V",
                existingClinit?.accessFlags ?: (AccessFlags.STATIC.value or AccessFlags.CONSTRUCTOR.value),
                existingClinit?.annotations ?: emptySet(),
                existingClinit?.hiddenApiRestrictions ?: emptySet(),
                newImpl
            )
        }

        val existingImpl = existingClinit.implementation!!
        val oldRegCount = existingImpl.registerCount
        if (oldRegCount >= 255) {
            return null
        }

        val targetReg = oldRegCount
        val mutable = MutableMethodImplementation(existingImpl)
        val invokeInst = if (targetReg <= 15) {
            BuilderInstruction35c(Opcode.INVOKE_STATIC, 1, targetReg, 0, 0, 0, 0, LOAD_LIBRARY_REF)
        } else {
            BuilderInstruction3rc(Opcode.INVOKE_STATIC_RANGE, targetReg, 1, LOAD_LIBRARY_REF)
        }
        val constBuilder = if (useJumbo) {
            BuilderInstruction31c(Opcode.CONST_STRING_JUMBO, targetReg, libStrRef)
        } else {
            BuilderInstruction21c(Opcode.CONST_STRING, targetReg, libStrRef)
        }

        // Insert in order so instruction 0 is const-string(/jumbo) and instruction 1 is invoke-static
        mutable.addInstruction(0, invokeInst)
        mutable.addInstruction(0, constBuilder)

        val expandedImpl = object : MethodImplementation {
            override fun getRegisterCount(): Int = oldRegCount + 1
            override fun getInstructions(): Iterable<Instruction> = mutable.instructions
            override fun getTryBlocks() = mutable.tryBlocks
            override fun getDebugItems(): Iterable<DebugItem> = mutable.debugItems
        }

        return ImmutableMethod(
            existingClinit.definingClass,
            existingClinit.name,
            existingClinit.parameters,
            existingClinit.returnType,
            existingClinit.accessFlags,
            existingClinit.annotations,
            existingClinit.hiddenApiRestrictions,
            expandedImpl
        )
    }

    private fun isAlreadyInjected(impl: MethodImplementation, libName: String): Boolean {
        val list = impl.instructions.toList()
        for (i in list.indices) {
            val inst = list[i]
            if ((inst.opcode == Opcode.CONST_STRING || inst.opcode == Opcode.CONST_STRING_JUMBO) &&
                inst is ReferenceInstruction &&
                (inst.reference as? StringReference)?.string == libName
            ) {
                val next = list.getOrNull(i + 1)
                if (next is ReferenceInstruction) {
                    val mRef = next.reference as? MethodReference
                    if (mRef != null &&
                        mRef.definingClass == "Ljava/lang/System;" &&
                        mRef.name == "loadLibrary" &&
                        mRef.parameterTypes.size == 1 &&
                        mRef.parameterTypes[0] == "Ljava/lang/String;"
                    ) {
                        return true
                    }
                }
            }
        }
        return false
    }
}
