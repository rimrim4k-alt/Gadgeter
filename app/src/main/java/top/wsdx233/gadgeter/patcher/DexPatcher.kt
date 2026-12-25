package top.wsdx233.gadgeter.patcher

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import java.io.File

/**
 * Indexes multi-DEX files numerically, preserves per-DEX opcode API levels,
 * and filters out abstract/interface classes before invoking baksmali.
 */
object DexPatcher {

    data class DexClassLocation(
        val className: String,
        val descriptor: String,
        val dexFile: File,
        val apiLevel: Int,
        val hasClinit: Boolean,
        val methodCount: Int
    )

    data class DexIndexResult(
        val orderedDexFiles: List<File>,
        val totalClassCount: Int,
        val matchedCandidates: List<DexClassLocation>,
        val dexApiLevels: Map<File, Int>
    )

    fun listOrderedDexFiles(unzippedDir: File): List<File> {
        return unzippedDir.listFiles { _, name ->
            name.startsWith("classes") && name.endsWith(".dex")
        }?.sortedBy { file ->
            val num = file.name.removePrefix("classes").removeSuffix(".dex")
            if (num.isEmpty()) 1 else num.toIntOrNull() ?: Int.MAX_VALUE
        } ?: emptyList()
    }

    /**
     * Scans all DEX files in a single pass and returns ordered candidate locations
     * that actually exist and are concrete (non-interface, non-abstract) classes.
     */
    fun indexCandidates(unzippedDir: File, candidateClassNames: List<String>): DexIndexResult {
        val dexFiles = listOrderedDexFiles(unzippedDir)
        val descriptorMap = candidateClassNames.associateWith { "L${it.replace('.', '/')};" }
        val targetDescriptors = descriptorMap.values.toSet()

        val located = HashMap<String, DexClassLocation>()
        val apiLevels = HashMap<File, Int>()
        var totalClasses = 0

        for (dexFile in dexFiles) {
            val dex = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
            val api = dex.opcodes.api
            apiLevels[dexFile] = api
            var matchedInThisDex = false
            val dexMatches = mutableListOf<DexClassLocation>()

            for (cls in dex.classes) {
                totalClasses++
                if (cls.type in targetDescriptors && cls.type !in located) {
                    val flags = cls.accessFlags
                    val isConcrete = !AccessFlags.INTERFACE.isSet(flags) &&
                        !AccessFlags.ABSTRACT.isSet(flags) &&
                        !AccessFlags.ANNOTATION.isSet(flags)
                    if (!isConcrete) continue

                    val hasClinit = cls.methods.any { it.name == "<clinit>" && it.parameterTypes.isEmpty() }
                    val className = cls.type.removePrefix("L").removeSuffix(";").replace('/', '.')
                    val loc = DexClassLocation(
                        className = className,
                        descriptor = cls.type,
                        dexFile = dexFile,
                        apiLevel = api,
                        hasClinit = hasClinit,
                        methodCount = 0
                    )
                    located[cls.type] = loc
                    dexMatches.add(loc)
                    matchedInThisDex = true
                }
            }
            // Only count methods for the DEX that actually holds a matched target class
            if (matchedInThisDex) {
                val methodCount = dex.classes.sumOf { it.methods.count() }
                for (loc in dexMatches) {
                    located[loc.descriptor] = loc.copy(methodCount = methodCount)
                }
            }
            if (located.size == targetDescriptors.size) break
        }

        val orderedMatches = candidateClassNames.mapNotNull { className ->
            located[descriptorMap[className]]
        }

        return DexIndexResult(
            orderedDexFiles = dexFiles,
            totalClassCount = totalClasses,
            matchedCandidates = orderedMatches,
            dexApiLevels = apiLevels
        )
    }
}
