package top.wsdx233.gadgeter.patcher

import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.DexFileFactory
import com.android.tools.smali.dexlib2.Opcodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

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
        val dexApiLevels: Map<File, Int>,
        val elapsedMs: Long = 0L,
        val scannedInParallel: Boolean = false
    )

    private data class SingleDexScan(
        val dexFile: File,
        val apiLevel: Int,
        val classCount: Int,
        val matches: List<DexClassLocation>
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
        val startNs = System.nanoTime()
        val dexFiles = listOrderedDexFiles(unzippedDir)
        val descriptorMap = candidateClassNames.associateWith { "L${it.replace('.', '/')};" }
        val targetDescriptors = descriptorMap.values.toSet()

        val located = HashMap<String, DexClassLocation>()
        val apiLevels = HashMap<File, Int>()
        var totalClasses = 0

        for (dexFile in dexFiles) {
            val scan = scanSingleDex(dexFile, targetDescriptors)
            apiLevels[dexFile] = scan.apiLevel
            totalClasses += scan.classCount
            for (loc in scan.matches) {
                located.putIfAbsent(loc.descriptor, loc)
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
            dexApiLevels = apiLevels,
            elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L),
            scannedInParallel = false
        )
    }

    /**
     * Turbo Max parallel multi-DEX indexer using bounded CPU-core concurrency.
     * Falls back cleanly to sequential scanning for tiny single-DEX APKs.
     */
    suspend fun indexCandidatesParallel(
        unzippedDir: File,
        candidateClassNames: List<String>,
        maxParallelism: Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
    ): DexIndexResult {
        val dexFiles = listOrderedDexFiles(unzippedDir)
        if (dexFiles.size <= 1) {
            return indexCandidates(unzippedDir, candidateClassNames)
        }

        val startNs = System.nanoTime()
        val descriptorMap = candidateClassNames.associateWith { "L${it.replace('.', '/')};" }
        val targetDescriptors = descriptorMap.values.toSet()
        val primaryFoundAll = AtomicBoolean(false)
        val foundDescriptors = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val semaphore = Semaphore(maxParallelism)

        val scans = coroutineScope {
            dexFiles.map { dexFile ->
                async(Dispatchers.IO) {
                    semaphore.withPermit {
                        if (primaryFoundAll.get()) {
                            return@withPermit null
                        }
                        val scan = scanSingleDex(dexFile, targetDescriptors)
                        for (loc in scan.matches) {
                            foundDescriptors.add(loc.descriptor)
                        }
                        if (targetDescriptors.isNotEmpty() && foundDescriptors.size >= targetDescriptors.size) {
                            primaryFoundAll.set(true)
                        }
                        scan
                    }
                }
            }.awaitAll().filterNotNull()
        }

        val located = HashMap<String, DexClassLocation>()
        val apiLevels = HashMap<File, Int>()
        var totalClasses = 0

        for (scan in scans) {
            apiLevels[scan.dexFile] = scan.apiLevel
            totalClasses += scan.classCount
            for (loc in scan.matches) {
                located.putIfAbsent(loc.descriptor, loc)
            }
        }

        val orderedMatches = candidateClassNames.mapNotNull { className ->
            located[descriptorMap[className]]
        }

        return DexIndexResult(
            orderedDexFiles = dexFiles,
            totalClassCount = totalClasses,
            matchedCandidates = orderedMatches,
            dexApiLevels = apiLevels,
            elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L),
            scannedInParallel = true
        )
    }

    private fun scanSingleDex(dexFile: File, targetDescriptors: Set<String>): SingleDexScan {
        val dex = DexFileFactory.loadDexFile(dexFile, Opcodes.getDefault())
        val api = dex.opcodes.api
        val dexMatches = mutableListOf<DexClassLocation>()
        var classCount = 0
        val foundInDex = HashSet<String>()

        for (cls in dex.classes) {
            classCount++
            if (cls.type in targetDescriptors && foundInDex.add(cls.type)) {
                val flags = cls.accessFlags
                val isConcrete = !AccessFlags.INTERFACE.isSet(flags) &&
                    !AccessFlags.ABSTRACT.isSet(flags) &&
                    !AccessFlags.ANNOTATION.isSet(flags)
                if (!isConcrete) continue

                val hasClinit = cls.methods.any { it.name == "<clinit>" && it.parameterTypes.isEmpty() }
                val className = cls.type.removePrefix("L").removeSuffix(";").replace('/', '.')
                dexMatches.add(
                    DexClassLocation(
                        className = className,
                        descriptor = cls.type,
                        dexFile = dexFile,
                        apiLevel = api,
                        hasClinit = hasClinit,
                        methodCount = 0
                    )
                )
            }
        }

        val finalized = if (dexMatches.isNotEmpty()) {
            val methodCount = dex.classes.sumOf { it.methods.count() }
            dexMatches.map { it.copy(methodCount = methodCount) }
        } else {
            dexMatches
        }

        return SingleDexScan(
            dexFile = dexFile,
            apiLevel = api,
            classCount = classCount,
            matches = finalized
        )
    }
}
