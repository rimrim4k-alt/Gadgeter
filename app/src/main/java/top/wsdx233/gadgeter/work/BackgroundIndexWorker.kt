package top.wsdx233.gadgeter.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.data.BackgroundSearchIndexStore
import top.wsdx233.gadgeter.data.BackgroundSearchIndexStore.IndexedToken
import top.wsdx233.gadgeter.patcher.ArscResourceStudioEngine
import top.wsdx233.gadgeter.patcher.CommonsArchiveAuditor
import top.wsdx233.gadgeter.patcher.JelfNativeAnalyzer
import top.wsdx233.gadgeter.patcher.R8DexStudioEngine
import java.io.File

/**
 * Persistent background APK indexer powered by AndroidX WorkManager.
 * Combines Apache Commons Compress archive auditing, ARSCLib resource indexing,
 * JELF native symbol indexing, and R8/D8 marker extraction into one atomic SQLite FTS4 store.
 */
class BackgroundIndexWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val path = inputData.getString(KEY_APK_PATH).orEmpty()
        val file = File(path)
        if (path.isBlank() || !file.isFile) {
            return@withContext Result.failure(workDataOf(KEY_ERROR to "APK file not accessible"))
        }

        val startMs = System.currentTimeMillis()
        val apkKey = BackgroundSearchIndexStore.computeApkKey(file)
        val tokens = ArrayList<IndexedToken>(512)

        setProgress(workDataOf(KEY_PROGRESS to 12, KEY_STAGE to "ARCHIVE"))
        val audit = CommonsArchiveAuditor.audit(file)
        audit?.largestEntries?.forEach { desc ->
            tokens.add(IndexedToken("ARCHIVE", desc.substringBefore(" ("), desc))
        }
        audit?.duplicateSamples?.forEach { dup ->
            tokens.add(IndexedToken("ARCHIVE", "DUPLICATE: $dup", "Duplicate ZIP entry"))
        }

        setProgress(workDataOf(KEY_PROGRESS to 38, KEY_STAGE to "RES"))
        val resSnap = ArscResourceStudioEngine.scanResources(file, maxItems = 400)
        resSnap?.items?.forEach { item ->
            tokens.add(
                IndexedToken(
                    category = "RES",
                    title = "${item.typeName}/${item.name}",
                    detail = item.valuePreview.ifBlank { item.resourceIdHex }
                )
            )
        }

        setProgress(workDataOf(KEY_PROGRESS to 68, KEY_STAGE to "ELF"))
        val nativeLibs = JelfNativeAnalyzer.listNativeLibs(file)
        nativeLibs.take(6).forEach { lib ->
            tokens.add(IndexedToken("ELF", lib.fileName, "${lib.abi} · ${CommonsArchiveAuditor.formatSize(lib.sizeBytes)}"))
            val report = JelfNativeAnalyzer.inspectNativeLib(file, lib.entryPath)
            if (report != null) {
                val alignLabel = if (report.is16KbAligned) "16KB READY" else "4KB ONLY"
                tokens.add(IndexedToken("ELF", "${lib.fileName} [$alignLabel]", "${report.archLabel} · ${report.neededLibraries.joinToString(", ")}"))
                report.exportedSymbols.take(40).forEach { sym ->
                    tokens.add(IndexedToken("ELF", sym.name, "${lib.fileName} · ${sym.typeLabel} @ ${sym.addressHex}"))
                }
            }
        }

        setProgress(workDataOf(KEY_PROGRESS to 88, KEY_STAGE to "DEX"))
        val dexSuite = R8DexStudioEngine.scanDexSuite(file)
        dexSuite?.dexFiles?.forEach { dex ->
            tokens.add(
                IndexedToken(
                    category = "DEX",
                    title = "${dex.entryName} (v${dex.magicVersion})",
                    detail = "${dex.methodCount} methods · ${dex.classCount} classes · ${CommonsArchiveAuditor.formatSize(dex.sizeBytes.toLong())}"
                )
            )
        }
        dexSuite?.uniqueMarkers?.forEach { marker ->
            tokens.add(
                IndexedToken(
                    category = "DEX",
                    title = "${marker.tool} ${marker.version}",
                    detail = "${marker.modeLabel} · minApi ${marker.minApi ?: "?"}"
                )
            )
        }

        val elapsedMs = System.currentTimeMillis() - startMs
        val store = BackgroundSearchIndexStore(applicationContext)
        store.use {
            it.replaceIndex(
                apkKey = apkKey,
                tokens = tokens,
                totalEntries = audit?.totalEntries ?: 0,
                duplicateEntries = audit?.duplicateEntryCount ?: 0,
                encryptedEntries = audit?.encryptedEntryCount ?: 0,
                symlinkEntries = audit?.symlinkEntryCount ?: 0,
                compressionRatioPercent = audit?.compressionRatioPercent ?: 0,
                elapsedMs = elapsedMs
            )
        }

        setProgress(workDataOf(KEY_PROGRESS to 100, KEY_STAGE to "DONE"))
        Result.success(
            workDataOf(
                KEY_TOTAL_TOKENS to tokens.size,
                KEY_ELAPSED_MS to elapsedMs
            )
        )
    }

    companion object {
        const val KEY_APK_PATH = "apk_path"
        const val KEY_PROGRESS = "progress"
        const val KEY_STAGE = "stage"
        const val KEY_TOTAL_TOKENS = "total_tokens"
        const val KEY_ELAPSED_MS = "elapsed_ms"
        const val KEY_ERROR = "error"

        fun uniqueWorkName(apkKey: String): String = "gadgeter_bg_index_$apkKey"

        fun enqueue(context: Context, apkFile: File, force: Boolean = false): String {
            val apkKey = BackgroundSearchIndexStore.computeApkKey(apkFile)
            val data: Data = workDataOf(KEY_APK_PATH to apkFile.absolutePath)
            val req = OneTimeWorkRequestBuilder<BackgroundIndexWorker>()
                .setInputData(data)
                .build()
            val policy = if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(uniqueWorkName(apkKey), policy, req)
            return apkKey
        }

        fun observe(context: Context, apkKey: String): Flow<List<WorkInfo>> {
            return WorkManager.getInstance(context.applicationContext)
                .getWorkInfosForUniqueWorkFlow(uniqueWorkName(apkKey))
        }
    }
}
