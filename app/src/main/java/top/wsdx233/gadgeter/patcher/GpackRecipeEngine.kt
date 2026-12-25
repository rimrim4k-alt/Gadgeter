package top.wsdx233.gadgeter.patcher

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM Portable `.gpack` Recipe Engine & Sequential Batch Queue Orchestrator
 * for Wave 2 Stage 4.
 *
 * - Exports/imports complete Gadgeter configurations (Gadget JSON, Frida script,
 *   public CA cert, clone icon, Smali micro-patches, Payload Lab assets, Manifest
 *   Surgeon rules, and signing identity *metadata only* — never private keys).
 * - Blocks zip-slip traversal and enforces strict entry/byte limits on import.
 * - Orchestrates sequential batch execution with per-item failure isolation.
 */
object GpackRecipeEngine {

    const val FORMAT_VERSION = 1
    const val MAX_ENTRIES = 256
    const val MAX_TOTAL_BYTES = 128L * 1024L * 1024L // 128 MB uncompressed limit

    private const val ENTRY_RECIPE_TSV = "recipe.tsv"
    private const val ENTRY_GADGET_CONFIG = "gadget_config.json"
    private const val ENTRY_SCRIPT_JS = "script.js"
    private const val ENTRY_CA_PEM = "certs/gadgeter_ca.pem"
    private const val ENTRY_CLONE_ICON = "clone/custom_icon.png"
    private const val ENTRY_SMALI_DB = "smali_patcher/config.db"
    private const val ENTRY_PAYLOAD_DB = "payload_lab/config.db"
    private const val ENTRY_SURGEON_DB = "manifest_surgeon/config.db"
    private const val PAYLOAD_ASSETS_DIR = "payload_assets/"

    data class RecipeMeta(
        val formatVersion: Int = FORMAT_VERSION,
        val name: String = "Gadgeter Recipe",
        val description: String = "",
        val createdAtMillis: Long = System.currentTimeMillis(),
        val sourceType: Int = 0,
        val fridaVersion: String = "17.7.3",
        val rawSoName: String = "libfrida-gadget.so",
        val archMode: Int = 0,
        val manualArchs: List<String> = emptyList(),
        val forceExtractNativeLibs: Boolean = true,
        val enableDebuggable: Boolean = false,
        val trustUserCerts: Boolean = false,
        val nscDomainsText: String = "",
        val autoSslUnpin: Boolean = false,
        val clonePackageEnabled: Boolean = false,
        val clonePackageSuffix: String = ".gadget",
        val cloneAppLabel: String = "",
        val cloneVersionName: String = "",
        val cloneVersionCode: String = "",
        val cloneStripSharedUid: Boolean = true,
        val cloneIsolateTask: Boolean = true,
        val cloneIconBadge: String = "",
        val cloneIconTintArgb: Int? = null,
        val attachedScriptName: String = "",
        val preferredKeystoreLabel: String = "",
        val preferredKeystoreSha256: String = ""
    )

    data class RecipeBundle(
        val meta: RecipeMeta,
        val gadgetConfigJson: String = "",
        val scriptCode: String = "",
        val customCaPem: ByteArray? = null,
        val cloneIconPngBytes: ByteArray? = null,
        val smaliConfig: SmaliPatchEngine.PatcherConfig = SmaliPatchEngine.PatcherConfig(),
        val payloadConfig: PayloadLabEngine.PayloadLabConfig = PayloadLabEngine.PayloadLabConfig(),
        val surgeonConfig: ManifestSurgeonEngine.SurgeonConfig = ManifestSurgeonEngine.SurgeonConfig()
    )

    data class ImportResult(
        val bundle: RecipeBundle,
        val restoredPayloadFiles: Int,
        val skippedUnsafeEntries: Int,
        val warnings: List<String> = emptyList()
    )

    data class ExportSummary(
        val entryCount: Int,
        val includedPayloadFiles: Int,
        val archiveBytes: Long
    )

    // --- Pure-JVM Escaped TSV Metadata Codec ---

    fun serializeMeta(meta: RecipeMeta): String {
        val sb = StringBuilder()
        sb.append("FORMAT_VERSION\t").append(meta.formatVersion).append('\n')
        sb.append("NAME\t").append(esc(meta.name)).append('\n')
        sb.append("DESC\t").append(esc(meta.description)).append('\n')
        sb.append("CREATED_AT\t").append(meta.createdAtMillis).append('\n')
        sb.append("SOURCE_TYPE\t").append(meta.sourceType).append('\n')
        sb.append("FRIDA_VERSION\t").append(esc(meta.fridaVersion)).append('\n')
        sb.append("RAW_SO_NAME\t").append(esc(meta.rawSoName)).append('\n')
        sb.append("ARCH_MODE\t").append(meta.archMode).append('\n')
        sb.append("MANUAL_ARCHS\t").append(esc(meta.manualArchs.joinToString(","))).append('\n')
        sb.append("FORCE_EXTRACT\t").append(if (meta.forceExtractNativeLibs) "1" else "0").append('\n')
        sb.append("DEBUGGABLE\t").append(if (meta.enableDebuggable) "1" else "0").append('\n')
        sb.append("TRUST_USER_CERTS\t").append(if (meta.trustUserCerts) "1" else "0").append('\n')
        sb.append("NSC_DOMAINS\t").append(esc(meta.nscDomainsText)).append('\n')
        sb.append("AUTO_SSL_UNPIN\t").append(if (meta.autoSslUnpin) "1" else "0").append('\n')
        sb.append("CLONE_ENABLED\t").append(if (meta.clonePackageEnabled) "1" else "0").append('\n')
        sb.append("CLONE_SUFFIX\t").append(esc(meta.clonePackageSuffix)).append('\n')
        sb.append("CLONE_LABEL\t").append(esc(meta.cloneAppLabel)).append('\n')
        sb.append("CLONE_VER_NAME\t").append(esc(meta.cloneVersionName)).append('\n')
        sb.append("CLONE_VER_CODE\t").append(esc(meta.cloneVersionCode)).append('\n')
        sb.append("CLONE_STRIP_UID\t").append(if (meta.cloneStripSharedUid) "1" else "0").append('\n')
        sb.append("CLONE_ISOLATE_TASK\t").append(if (meta.cloneIsolateTask) "1" else "0").append('\n')
        sb.append("CLONE_ICON_BADGE\t").append(esc(meta.cloneIconBadge)).append('\n')
        sb.append("CLONE_ICON_TINT\t").append(meta.cloneIconTintArgb?.toString().orEmpty()).append('\n')
        sb.append("SCRIPT_NAME\t").append(esc(meta.attachedScriptName)).append('\n')
        sb.append("KS_LABEL\t").append(esc(meta.preferredKeystoreLabel)).append('\n')
        sb.append("KS_SHA256\t").append(esc(meta.preferredKeystoreSha256)).append('\n')
        return sb.toString()
    }

    fun deserializeMeta(raw: String): RecipeMeta {
        var meta = RecipeMeta()
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val idx = line.indexOf('\t')
            if (idx <= 0) continue
            val key = line.substring(0, idx)
            val value = line.substring(idx + 1)
            meta = when (key) {
                "FORMAT_VERSION" -> meta.copy(formatVersion = value.toIntOrNull() ?: FORMAT_VERSION)
                "NAME" -> meta.copy(name = unesc(value).ifBlank { "Gadgeter Recipe" })
                "DESC" -> meta.copy(description = unesc(value))
                "CREATED_AT" -> meta.copy(createdAtMillis = value.toLongOrNull() ?: meta.createdAtMillis)
                "SOURCE_TYPE" -> meta.copy(sourceType = value.toIntOrNull() ?: 0)
                "FRIDA_VERSION" -> meta.copy(fridaVersion = unesc(value).ifBlank { "17.7.3" })
                "RAW_SO_NAME" -> meta.copy(rawSoName = unesc(value).ifBlank { "libfrida-gadget.so" })
                "ARCH_MODE" -> meta.copy(archMode = value.toIntOrNull() ?: 0)
                "MANUAL_ARCHS" -> meta.copy(
                    manualArchs = unesc(value).split(',').map { it.trim() }.filter { it.isNotBlank() }
                )
                "FORCE_EXTRACT" -> meta.copy(forceExtractNativeLibs = value == "1")
                "DEBUGGABLE" -> meta.copy(enableDebuggable = value == "1")
                "TRUST_USER_CERTS" -> meta.copy(trustUserCerts = value == "1")
                "NSC_DOMAINS" -> meta.copy(nscDomainsText = unesc(value))
                "AUTO_SSL_UNPIN" -> meta.copy(autoSslUnpin = value == "1")
                "CLONE_ENABLED" -> meta.copy(clonePackageEnabled = value == "1")
                "CLONE_SUFFIX" -> meta.copy(clonePackageSuffix = unesc(value).ifBlank { ".gadget" })
                "CLONE_LABEL" -> meta.copy(cloneAppLabel = unesc(value))
                "CLONE_VER_NAME" -> meta.copy(cloneVersionName = unesc(value))
                "CLONE_VER_CODE" -> meta.copy(cloneVersionCode = unesc(value))
                "CLONE_STRIP_UID" -> meta.copy(cloneStripSharedUid = value == "1")
                "CLONE_ISOLATE_TASK" -> meta.copy(cloneIsolateTask = value == "1")
                "CLONE_ICON_BADGE" -> meta.copy(cloneIconBadge = unesc(value))
                "CLONE_ICON_TINT" -> meta.copy(cloneIconTintArgb = value.toIntOrNull())
                "SCRIPT_NAME" -> meta.copy(attachedScriptName = unesc(value))
                "KS_LABEL" -> meta.copy(preferredKeystoreLabel = unesc(value))
                "KS_SHA256" -> meta.copy(preferredKeystoreSha256 = unesc(value))
                else -> meta
            }
        }
        return meta
    }

    // --- `.gpack` Archive Exporter & Importer ---

    fun exportGpack(bundle: RecipeBundle, outputFile: File): ExportSummary {
        outputFile.parentFile?.mkdirs()
        val tmpFile = File(outputFile.parentFile, "${outputFile.name}.tmp")
        var entryCount = 0
        var payloadFilesIncluded = 0

        try {
            ZipOutputStream(FileOutputStream(tmpFile)).use { zos ->
                fun writeBytes(entryName: String, bytes: ByteArray) {
                    zos.putNextEntry(ZipEntry(entryName))
                    zos.write(bytes)
                    zos.closeEntry()
                    entryCount++
                }

                // 1. Metadata (no private keys or passwords ever serialized)
                writeBytes(ENTRY_RECIPE_TSV, serializeMeta(bundle.meta).toByteArray(Charsets.UTF_8))

                // 2. Gadget JSON config
                if (bundle.gadgetConfigJson.isNotBlank()) {
                    writeBytes(ENTRY_GADGET_CONFIG, bundle.gadgetConfigJson.toByteArray(Charsets.UTF_8))
                }

                // 3. Embedded Frida script
                if (bundle.scriptCode.isNotBlank()) {
                    writeBytes(ENTRY_SCRIPT_JS, bundle.scriptCode.toByteArray(Charsets.UTF_8))
                }

                // 4. Optional public CA certificate
                bundle.customCaPem?.takeIf { it.isNotEmpty() }?.let {
                    writeBytes(ENTRY_CA_PEM, it)
                }

                // 5. Optional clone icon PNG
                bundle.cloneIconPngBytes?.takeIf { it.isNotEmpty() }?.let {
                    writeBytes(ENTRY_CLONE_ICON, it)
                }

                // 6. Smali Micro-Patcher config
                if (!bundle.smaliConfig.isEmpty()) {
                    writeBytes(
                        ENTRY_SMALI_DB,
                        SmaliPatchEngine.serializeConfig(bundle.smaliConfig).toByteArray(Charsets.UTF_8)
                    )
                }

                // 7. Payload Lab config with embedded portable asset copies
                if (!bundle.payloadConfig.isEmpty()) {
                    val mappedSos = bundle.payloadConfig.extraSos.mapIndexed { idx, entry ->
                        val src = File(entry.storedPath)
                        if (src.exists() && src.isFile) {
                            val assetKey = "${PAYLOAD_ASSETS_DIR}so_${idx}_${sanitizeEntryName(entry.fileName)}"
                            writeBytes(assetKey, src.readBytes())
                            payloadFilesIncluded++
                            entry.copy(storedPath = assetKey)
                        } else {
                            entry.copy(storedPath = "")
                        }
                    }
                    val mappedDexes = bundle.payloadConfig.extraDexes.mapIndexed { idx, entry ->
                        val src = File(entry.storedPath)
                        if (src.exists() && src.isFile) {
                            val assetKey = "${PAYLOAD_ASSETS_DIR}dex_${idx}_${sanitizeEntryName(entry.fileName)}"
                            writeBytes(assetKey, src.readBytes())
                            payloadFilesIncluded++
                            entry.copy(storedPath = assetKey)
                        } else {
                            entry.copy(storedPath = "")
                        }
                    }
                    val mappedOverlays = bundle.payloadConfig.overlays.mapIndexed { idx, entry ->
                        if (entry.action == PayloadLabEngine.OverlayAction.ADD_OR_REPLACE) {
                            val src = File(entry.storedPath)
                            if (src.exists() && src.isFile) {
                                val baseName = sanitizeEntryName(entry.targetPath.substringAfterLast('/'))
                                val assetKey = "${PAYLOAD_ASSETS_DIR}ov_${idx}_$baseName"
                                writeBytes(assetKey, src.readBytes())
                                payloadFilesIncluded++
                                entry.copy(storedPath = assetKey)
                            } else {
                                entry.copy(storedPath = "")
                            }
                        } else {
                            entry
                        }
                    }
                    val portablePayload = bundle.payloadConfig.copy(
                        extraSos = mappedSos,
                        extraDexes = mappedDexes,
                        overlays = mappedOverlays
                    )
                    writeBytes(
                        ENTRY_PAYLOAD_DB,
                        PayloadLabEngine.serializeConfig(portablePayload).toByteArray(Charsets.UTF_8)
                    )
                }

                // 8. Manifest Surgeon config
                if (!bundle.surgeonConfig.isEmpty()) {
                    writeBytes(
                        ENTRY_SURGEON_DB,
                        ManifestSurgeonEngine.serializeConfig(bundle.surgeonConfig).toByteArray(Charsets.UTF_8)
                    )
                }
            }
            if (!tmpFile.renameTo(outputFile)) {
                tmpFile.copyTo(outputFile, overwrite = true)
                tmpFile.delete()
            }
            return ExportSummary(
                entryCount = entryCount,
                includedPayloadFiles = payloadFilesIncluded,
                archiveBytes = outputFile.length()
            )
        } catch (e: Exception) {
            tmpFile.delete()
            throw e
        }
    }

    fun importGpack(
        gpackFile: File,
        payloadExtractDir: File
    ): ImportResult {
        if (!gpackFile.exists() || !gpackFile.isFile) {
            throw IllegalArgumentException("Recipe file does not exist: ${gpackFile.name}")
        }
        payloadExtractDir.mkdirs()

        var meta: RecipeMeta? = null
        var gadgetConfigJson = ""
        var scriptCode = ""
        var customCaPem: ByteArray? = null
        var cloneIconBytes: ByteArray? = null
        var smaliConfig = SmaliPatchEngine.PatcherConfig()
        var rawPayloadConfig = PayloadLabEngine.PayloadLabConfig()
        var surgeonConfig = ManifestSurgeonEngine.SurgeonConfig()
        val extractedAssets = LinkedHashMap<String, File>()
        val warnings = mutableListOf<String>()
        var skippedUnsafe = 0
        var totalBytesRead = 0L
        var entryCounter = 0

        val canonicalExtractRoot = payloadExtractDir.canonicalPath + File.separator

        ZipFile(gpackFile).use { zip ->
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                entryCounter++
                if (entryCounter > MAX_ENTRIES) {
                    warnings.add("Entry count exceeded limit ($MAX_ENTRIES); remaining entries skipped.")
                    break
                }
                if (entry.isDirectory) continue

                val name = entry.name
                if (!isSafeArchiveEntryName(name)) {
                    skippedUnsafe++
                    continue
                }

                val bytes = readEntryBounded(zip, entry, MAX_TOTAL_BYTES - totalBytesRead)
                    ?: throw IllegalStateException("Recipe archive exceeds max allowed size (${MAX_TOTAL_BYTES / (1024 * 1024)} MB).")
                totalBytesRead += bytes.size

                when {
                    name == ENTRY_RECIPE_TSV -> {
                        meta = deserializeMeta(String(bytes, Charsets.UTF_8))
                    }
                    name == ENTRY_GADGET_CONFIG -> {
                        gadgetConfigJson = String(bytes, Charsets.UTF_8)
                    }
                    name == ENTRY_SCRIPT_JS -> {
                        scriptCode = String(bytes, Charsets.UTF_8)
                    }
                    name == ENTRY_CA_PEM -> {
                        customCaPem = bytes
                    }
                    name == ENTRY_CLONE_ICON -> {
                        cloneIconBytes = bytes
                    }
                    name == ENTRY_SMALI_DB -> {
                        smaliConfig = SmaliPatchEngine.deserializeConfig(String(bytes, Charsets.UTF_8))
                    }
                    name == ENTRY_PAYLOAD_DB -> {
                        rawPayloadConfig = PayloadLabEngine.deserializeConfig(String(bytes, Charsets.UTF_8))
                    }
                    name == ENTRY_SURGEON_DB -> {
                        surgeonConfig = ManifestSurgeonEngine.deserializeConfig(String(bytes, Charsets.UTF_8))
                    }
                    name.startsWith(PAYLOAD_ASSETS_DIR) -> {
                        val rel = name.removePrefix(PAYLOAD_ASSETS_DIR)
                        val dest = File(payloadExtractDir, sanitizeEntryName(rel))
                        if (!dest.canonicalPath.startsWith(canonicalExtractRoot)) {
                            skippedUnsafe++
                            continue
                        }
                        dest.parentFile?.mkdirs()
                        dest.writeBytes(bytes)
                        extractedAssets[name] = dest
                    }
                    else -> {
                        // Ignore unknown entries safely without writing to disk
                    }
                }
            }
        }

        val finalMeta = meta ?: throw IllegalArgumentException("Invalid .gpack recipe: missing $ENTRY_RECIPE_TSV")

        // Remap payload entries to freshly extracted local paths
        var restoredCount = 0
        val restoredSos = rawPayloadConfig.extraSos.mapNotNull { entry ->
            val extracted = extractedAssets[entry.storedPath]
            if (extracted != null && extracted.exists()) {
                restoredCount++
                entry.copy(storedPath = extracted.absolutePath)
            } else {
                warnings.add("Skipped missing .so asset in recipe: ${entry.fileName}")
                null
            }
        }
        val restoredDexes = rawPayloadConfig.extraDexes.mapNotNull { entry ->
            val extracted = extractedAssets[entry.storedPath]
            if (extracted != null && extracted.exists()) {
                restoredCount++
                entry.copy(storedPath = extracted.absolutePath)
            } else {
                warnings.add("Skipped missing DEX asset in recipe: ${entry.fileName}")
                null
            }
        }
        val restoredOverlays = rawPayloadConfig.overlays.mapNotNull { entry ->
            if (entry.action == PayloadLabEngine.OverlayAction.DELETE) {
                entry
            } else {
                val extracted = extractedAssets[entry.storedPath]
                if (extracted != null && extracted.exists()) {
                    restoredCount++
                    entry.copy(storedPath = extracted.absolutePath)
                } else {
                    warnings.add("Skipped missing overlay asset in recipe: ${entry.targetPath}")
                    null
                }
            }
        }

        val resolvedPayload = rawPayloadConfig.copy(
            extraSos = restoredSos,
            extraDexes = restoredDexes,
            overlays = restoredOverlays
        )

        return ImportResult(
            bundle = RecipeBundle(
                meta = finalMeta,
                gadgetConfigJson = gadgetConfigJson,
                scriptCode = scriptCode,
                customCaPem = customCaPem,
                cloneIconPngBytes = cloneIconBytes,
                smaliConfig = smaliConfig,
                payloadConfig = resolvedPayload,
                surgeonConfig = surgeonConfig
            ),
            restoredPayloadFiles = restoredCount,
            skippedUnsafeEntries = skippedUnsafe,
            warnings = warnings
        )
    }

    // --- Sequential Batch Queue Orchestrator ---

    enum class BatchItemStatus {
        QUEUED,
        RUNNING,
        SUCCESS,
        FAILED,
        CANCELLED
    }

    data class BatchQueueItem(
        val id: String,
        val displayName: String,
        val inputPath: String,
        val status: BatchItemStatus = BatchItemStatus.QUEUED,
        val progress: Float = 0f,
        val outputPath: String? = null,
        val packageName: String = "",
        val summary: String = "",
        val errorMessage: String = "",
        val durationMillis: Long = 0L
    )

    data class BatchOutcome(
        val success: Boolean,
        val outputPath: String? = null,
        val packageName: String = "",
        val summary: String = "",
        val errorMessage: String = ""
    )

    data class BatchSummary(
        val total: Int,
        val succeeded: Int,
        val failed: Int,
        val cancelled: Int,
        val totalDurationMillis: Long,
        val items: List<BatchQueueItem>
    )

    suspend fun runBatch(
        initialItems: List<BatchQueueItem>,
        onUpdate: (List<BatchQueueItem>) -> Unit,
        processor: suspend (BatchQueueItem, (Float, String) -> Unit) -> BatchOutcome
    ): BatchSummary {
        val working = initialItems.toMutableList()
        val batchStart = System.currentTimeMillis()
        var succeeded = 0
        var failed = 0
        var cancelled = 0

        for (index in working.indices) {
            try {
                currentCoroutineContext().ensureActive()
            } catch (ce: CancellationException) {
                for (rem in index until working.size) {
                    if (working[rem].status == BatchItemStatus.QUEUED || working[rem].status == BatchItemStatus.RUNNING) {
                        working[rem] = working[rem].copy(status = BatchItemStatus.CANCELLED, progress = 0f)
                        cancelled++
                    }
                }
                onUpdate(working.toList())
                throw ce
            }

            val item = working[index]
            if (item.status == BatchItemStatus.SUCCESS) {
                succeeded++
                continue
            }

            val itemStart = System.currentTimeMillis()
            working[index] = item.copy(
                status = BatchItemStatus.RUNNING,
                progress = 0.02f,
                errorMessage = "",
                summary = "Starting..."
            )
            onUpdate(working.toList())

            try {
                val outcome = processor(item) { p, label ->
                    working[index] = working[index].copy(
                        progress = p.coerceIn(0f, 1f),
                        summary = label
                    )
                    onUpdate(working.toList())
                }
                val elapsed = (System.currentTimeMillis() - itemStart).coerceAtLeast(0L)
                if (outcome.success) {
                    succeeded++
                    working[index] = working[index].copy(
                        status = BatchItemStatus.SUCCESS,
                        progress = 1f,
                        outputPath = outcome.outputPath,
                        packageName = outcome.packageName,
                        summary = outcome.summary.ifBlank { "OK" },
                        durationMillis = elapsed
                    )
                } else {
                    failed++
                    working[index] = working[index].copy(
                        status = BatchItemStatus.FAILED,
                        progress = 0f,
                        packageName = outcome.packageName,
                        errorMessage = outcome.errorMessage.ifBlank { "Failed" },
                        durationMillis = elapsed
                    )
                }
            } catch (ce: CancellationException) {
                working[index] = working[index].copy(status = BatchItemStatus.CANCELLED, progress = 0f)
                cancelled++
                for (rem in (index + 1) until working.size) {
                    if (working[rem].status == BatchItemStatus.QUEUED) {
                        working[rem] = working[rem].copy(status = BatchItemStatus.CANCELLED, progress = 0f)
                        cancelled++
                    }
                }
                onUpdate(working.toList())
                throw ce
            } catch (e: Exception) {
                failed++
                val elapsed = (System.currentTimeMillis() - itemStart).coerceAtLeast(0L)
                working[index] = working[index].copy(
                    status = BatchItemStatus.FAILED,
                    progress = 0f,
                    errorMessage = e.message ?: e.javaClass.simpleName,
                    durationMillis = elapsed
                )
            }
            onUpdate(working.toList())
        }

        val totalElapsed = (System.currentTimeMillis() - batchStart).coerceAtLeast(0L)
        return BatchSummary(
            total = working.size,
            succeeded = succeeded,
            failed = failed,
            cancelled = cancelled,
            totalDurationMillis = totalElapsed,
            items = working.toList()
        )
    }

    fun formatReport(summary: BatchSummary, recipeName: String = "Active Config"): String {
        val sb = StringBuilder()
        sb.append("Gadgeter Batch Report\n")
        sb.append("=====================\n")
        sb.append("Recipe: ").append(recipeName).append('\n')
        sb.append(
            String.format(
                Locale.US,
                "Total: %d | OK: %d | Failed: %d | Cancelled: %d | Time: %.1fs\n\n",
                summary.total,
                summary.succeeded,
                summary.failed,
                summary.cancelled,
                summary.totalDurationMillis / 1000.0
            )
        )
        summary.items.forEachIndexed { idx, item ->
            sb.append(idx + 1).append(". [").append(item.status.name).append("] ").append(item.displayName)
            if (item.packageName.isNotBlank()) sb.append(" (").append(item.packageName).append(")")
            sb.append(String.format(Locale.US, " — %.1fs\n", item.durationMillis / 1000.0))
            if (item.status == BatchItemStatus.SUCCESS && item.summary.isNotBlank()) {
                sb.append("   Summary: ").append(item.summary).append('\n')
            }
            if (item.status == BatchItemStatus.FAILED && item.errorMessage.isNotBlank()) {
                sb.append("   Error: ").append(item.errorMessage).append('\n')
            }
            if (!item.outputPath.isNullOrBlank()) {
                sb.append("   Output: ").append(File(item.outputPath).name).append('\n')
            }
        }
        return sb.toString()
    }

    // --- Safety & Encoding Helpers ---

    fun isSafeArchiveEntryName(rawName: String): Boolean {
        if (rawName.isBlank()) return false
        if (rawName.contains('\u0000')) return false
        if (rawName.startsWith("/") || rawName.startsWith("\\")) return false
        if (rawName.length >= 2 && rawName[1] == ':') return false
        val normalized = rawName.replace('\\', '/')
        val segments = normalized.split('/')
        return segments.none { it == ".." || it.isEmpty() }
    }

    fun sanitizeEntryName(raw: String): String {
        val base = raw.replace('\\', '/').substringAfterLast('/')
        return base.replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.', '_')
            .ifBlank { "asset.bin" }
            .take(80)
    }

    private fun readEntryBounded(zip: ZipFile, entry: ZipEntry, remainingBytes: Long): ByteArray? {
        if (remainingBytes <= 0L) return null
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var readTotal = 0L
        zip.getInputStream(entry).use { input ->
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                readTotal += n
                if (readTotal > remainingBytes) return null
                out.write(buf, 0, n)
            }
        }
        return out.toByteArray()
    }

    private fun esc(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

    private fun unesc(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    else -> {
                        out.append('\\')
                        out.append(s[i + 1])
                    }
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
