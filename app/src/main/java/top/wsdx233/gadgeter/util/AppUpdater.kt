package top.wsdx233.gadgeter.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Self-contained GitHub Releases updater that checks for new APKs published by GitHub Actions,
 * parses ordered release notes into categorized items, streams APK downloads with live
 * speed/ETA telemetry, and hands off safely to Android's package installer via FileProvider.
 */
object AppUpdater {
    const val REPO_OWNER = "rimrim4k-alt"
    const val REPO_NAME = "Gadgater"
    private const val API_LATEST_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    private const val API_RELEASES_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=10"

    data class ChangeItem(
        val tag: String,
        val text: String
    )

    data class UpdateInfo(
        val tagName: String,
        val versionName: String,
        val currentVersionName: String,
        val releaseTitle: String,
        val publishedDate: String,
        val apkDownloadUrl: String,
        val apkFileName: String,
        val apkSizeBytes: Long,
        val changes: List<ChangeItem>,
        val htmlUrl: String
    )

    sealed class UpdateState {
        data object Idle : UpdateState()
        data object Checking : UpdateState()
        data object UpToDate : UpdateState()
        data class Available(val info: UpdateInfo) : UpdateState()
        data class Downloading(
            val info: UpdateInfo,
            val downloadedBytes: Long,
            val totalBytes: Long,
            val speedBytesPerSec: Long,
            val etaSeconds: Long,
            val progress: Float
        ) : UpdateState()
        data class ReadyToInstall(val info: UpdateInfo, val apkFile: File) : UpdateState()
        data class Error(val info: UpdateInfo?, val message: String) : UpdateState()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _hasUpdateBadge = MutableStateFlow(false)
    val hasUpdateBadge: StateFlow<Boolean> = _hasUpdateBadge.asStateFlow()

    private var downloadJob: Job? = null
    private var hasAutoCheckedThisSession = false

    fun getCurrentVersionName(context: Context): String = runCatching {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
            ?.takeIf { it.isNotBlank() } ?: "0.1.2"
    }.getOrDefault("0.1.2")

    fun checkForUpdates(context: Context, manual: Boolean = false) {
        if (!manual && hasAutoCheckedThisSession) return
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        if (!manual) hasAutoCheckedThisSession = true

        val appContext = context.applicationContext
        val currentVersion = getCurrentVersionName(appContext)
        _state.value = UpdateState.Checking

        scope.launch {
            try {
                val releaseJson = fetchLatestReleaseJson()
                if (releaseJson == null) {
                    _hasUpdateBadge.value = false
                    _state.value = if (manual) UpdateState.UpToDate else UpdateState.Idle
                    return@launch
                }

                val info = parseReleaseInfo(releaseJson, currentVersion)
                if (info == null || info.apkDownloadUrl.isBlank()) {
                    _hasUpdateBadge.value = false
                    _state.value = if (manual) UpdateState.UpToDate else UpdateState.Idle
                    return@launch
                }

                val isNewer = isRemoteNewer(info.versionName, currentVersion)
                _hasUpdateBadge.value = isNewer

                if (!isNewer) {
                    _state.value = if (manual) UpdateState.UpToDate else UpdateState.Idle
                    return@launch
                }

                val dismissedTag = AppPreferences.getDismissedUpdateTag(appContext)
                if (!manual && dismissedTag == info.tagName) {
                    _state.value = UpdateState.Idle
                    return@launch
                }

                _state.value = UpdateState.Available(info)
            } catch (e: Exception) {
                _state.value = if (manual) {
                    UpdateState.Error(null, e.message ?: "Unable to reach GitHub Releases")
                } else {
                    UpdateState.Idle
                }
            }
        }
    }

    fun dismissForLater(context: Context) {
        val current = _state.value
        val tag = when (current) {
            is UpdateState.Available -> current.info.tagName
            is UpdateState.ReadyToInstall -> current.info.tagName
            is UpdateState.Error -> current.info?.tagName
            else -> null
        }
        if (!tag.isNullOrBlank()) {
            AppPreferences.setDismissedUpdateTag(context.applicationContext, tag)
        }
        _state.value = UpdateState.Idle
    }

    fun clearTransientState() {
        val current = _state.value
        if (current is UpdateState.UpToDate || current is UpdateState.Error) {
            _state.value = UpdateState.Idle
        }
    }

    fun cancelDownload() {
        val current = _state.value
        downloadJob?.cancel()
        downloadJob = null
        if (current is UpdateState.Downloading) {
            _state.value = UpdateState.Available(current.info)
        } else {
            _state.value = UpdateState.Idle
        }
    }

    fun downloadAndPrepareInstall(context: Context, info: UpdateInfo) {
        downloadJob?.cancel()
        val appContext = context.applicationContext
        _state.value = UpdateState.Downloading(
            info = info,
            downloadedBytes = 0L,
            totalBytes = info.apkSizeBytes,
            speedBytesPerSec = 0L,
            etaSeconds = -1L,
            progress = 0f
        )

        downloadJob = scope.launch {
            val updatesDir = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val safeName = info.apkFileName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .ifBlank { "Gadgeter-${info.tagName}.apk" }
            val targetFile = File(updatesDir, safeName)
            val tempFile = File(updatesDir, "$safeName.part")

            var conn: HttpURLConnection? = null
            try {
                // Clean old cached update APKs
                updatesDir.listFiles()?.forEach { f ->
                    if (f.absolutePath != targetFile.absolutePath && f.absolutePath != tempFile.absolutePath) {
                        f.delete()
                    }
                }

                // If exact APK already downloaded and matches size, jump straight to Ready
                if (targetFile.exists() && info.apkSizeBytes > 0L && targetFile.length() == info.apkSizeBytes) {
                    _state.value = UpdateState.ReadyToInstall(info, targetFile)
                    return@launch
                }

                conn = openFollowingRedirects(info.apkDownloadUrl)
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed (HTTP $code)")
                }

                val headerLen = conn.contentLengthLong
                val totalBytes = when {
                    headerLen > 0L -> headerLen
                    info.apkSizeBytes > 0L -> info.apkSizeBytes
                    else -> -1L
                }

                var downloaded = 0L
                val startTimeMs = System.currentTimeMillis()
                var lastEmitMs = startTimeMs
                var lastBytes = 0L
                var smoothedSpeed = 0.0

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastEmitMs
                            if (elapsedMs >= 100L) {
                                val deltaBytes = downloaded - lastBytes
                                val instantSpeed = (deltaBytes * 1000.0) / elapsedMs.coerceAtLeast(1L)
                                smoothedSpeed = if (smoothedSpeed == 0.0) instantSpeed else smoothedSpeed * 0.65 + instantSpeed * 0.35
                                val overallElapsed = (now - startTimeMs).coerceAtLeast(1L)
                                val effectiveSpeed = if (smoothedSpeed > 1.0) {
                                    smoothedSpeed.toLong()
                                } else {
                                    ((downloaded * 1000L) / overallElapsed)
                                }
                                val eta = if (totalBytes > 0L && effectiveSpeed > 0L) {
                                    ((totalBytes - downloaded).coerceAtLeast(0L) / effectiveSpeed)
                                } else {
                                    -1L
                                }
                                val progress = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }

                                _state.value = UpdateState.Downloading(
                                    info = info,
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = effectiveSpeed,
                                    etaSeconds = eta,
                                    progress = progress
                                )
                                lastEmitMs = now
                                lastBytes = downloaded
                            }
                        }
                    }
                }

                if (tempFile.length() < 100_000L) {
                    tempFile.delete()
                    throw IllegalStateException("Downloaded APK is incomplete")
                }

                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }

                _state.value = UpdateState.Downloading(
                    info = info,
                    downloadedBytes = targetFile.length(),
                    totalBytes = targetFile.length(),
                    speedBytesPerSec = 0L,
                    etaSeconds = 0L,
                    progress = 1f
                )
                _state.value = UpdateState.ReadyToInstall(info, targetFile)
            } catch (ce: CancellationException) {
                tempFile.delete()
                throw ce
            } catch (e: Exception) {
                tempFile.delete()
                _state.value = UpdateState.Error(info, e.message ?: "Download error")
            } finally {
                conn?.disconnect()
            }
        }
    }

    /**
     * Returns true if installer intent was launched, false if user must grant unknown-sources first.
     */
    fun launchInstaller(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return false
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(installIntent)
            true
        }.getOrDefault(false)
    }

    private suspend fun fetchLatestReleaseJson(): JSONObject? = withContext(Dispatchers.IO) {
        val latest = requestJson(API_LATEST_URL)
        if (latest != null) {
            return@withContext runCatching { JSONObject(latest) }.getOrNull()
        }
        // Fallback: check recent releases list (handles pre-releases or repos transitioning)
        val list = requestJson(API_RELEASES_URL) ?: return@withContext null
        runCatching {
            val arr = JSONArray(list)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                if (!obj.optBoolean("draft", false)) return@runCatching obj
            }
            null
        }.getOrNull()
    }

    private fun requestJson(urlString: String): String? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 9_000
            readTimeout = 10_000
            setRequestProperty("Accept", "application/vnd.github.v3+json")
            setRequestProperty("User-Agent", "Gadgeter-App-Updater")
        }
        return try {
            if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "Gadgeter-App-Updater")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = conn.responseCode
            if (code in setOf(301, 302, 303, 307, 308)) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Empty redirect location")
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    internal fun parseReleaseInfo(json: JSONObject, currentVersion: String): UpdateInfo? {
        val tagName = json.optString("tag_name").trim()
        if (tagName.isBlank()) return null
        val versionName = tagName.removePrefix("v").removePrefix("V").trim()
        val title = json.optString("name").ifBlank { "Gadgeter $tagName" }
        val publishedRaw = json.optString("published_at")
        val publishedDate = publishedRaw.take(10).ifBlank { "" }
        val htmlUrl = json.optString("html_url")
        val body = json.optString("body")

        val assets = json.optJSONArray("assets") ?: JSONArray()
        var apkUrl = ""
        var apkName = ""
        var apkSize = 0L
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name")
            if (name.lowercase().endsWith(".apk")) {
                apkUrl = asset.optString("browser_download_url")
                apkName = name
                apkSize = asset.optLong("size", 0L)
                break
            }
        }

        val changes = parseChangelog(body)
        return UpdateInfo(
            tagName = tagName,
            versionName = versionName,
            currentVersionName = currentVersion,
            releaseTitle = title,
            publishedDate = publishedDate,
            apkDownloadUrl = apkUrl,
            apkFileName = apkName,
            apkSizeBytes = apkSize,
            changes = changes,
            htmlUrl = htmlUrl
        )
    }

    internal fun parseChangelog(markdown: String): List<ChangeItem> {
        val items = mutableListOf<ChangeItem>()
        val lines = markdown.lines()
        var index = 1
        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.isBlank() || trimmed.startsWith("#")) continue
            val cleaned = when {
                trimmed.startsWith("- ") -> trimmed.removePrefix("- ").trim()
                trimmed.startsWith("* ") -> trimmed.removePrefix("* ").trim()
                trimmed.startsWith("• ") -> trimmed.removePrefix("• ").trim()
                Regex("^\\d+\\.\\s+").containsMatchIn(trimmed) -> trimmed.replaceFirst(Regex("^\\d+\\.\\s+"), "").trim()
                else -> continue
            }
            if (cleaned.isBlank()) continue
            val stripped = cleaned.replace("**", "").replace("`", "")
            val lower = stripped.lowercase()
            val tag = when {
                lower.startsWith("feat") || lower.startsWith("add") || lower.startsWith("new") || lower.contains("إضافة") -> "NEW"
                lower.startsWith("fix") || lower.startsWith("bug") || lower.contains("إصلاح") -> "FIX"
                lower.startsWith("ui") || lower.startsWith("design") || lower.startsWith("anim") || lower.contains("تصميم") || lower.contains("انيميشن") -> "UI"
                lower.startsWith("perf") || lower.startsWith("speed") || lower.startsWith("turbo") || lower.contains("تحسين") -> "PERF"
                else -> String.format(java.util.Locale.US, "%02d", index)
            }
            val displayText = stripped
                .replaceFirst(Regex("^(feat|fix|ui|perf|chore|refactor|docs|style)(\\([^)]*\\))?:\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
                .ifBlank { stripped }
            items.add(ChangeItem(tag = tag, text = displayText))
            index++
            if (items.size >= 12) break
        }
        if (items.isEmpty() && markdown.isNotBlank()) {
            items.add(ChangeItem(tag = "01", text = markdown.lineSequence().firstOrNull { it.isNotBlank() }?.take(140).orEmpty()))
        }
        return items
    }

    /**
     * Numeric segment-by-segment comparison supporting `0.1.2`, `0.1.2.15`, `v1.0.0-b4`.
     */
    internal fun isRemoteNewer(remoteVersion: String, localVersion: String): Boolean {
        val remoteParts = extractVersionParts(remoteVersion)
        val localParts = extractVersionParts(localVersion)
        val maxLen = maxOf(remoteParts.size, localParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val l = localParts.getOrElse(i) { 0 }
            if (r > l) return true
            if (r < l) return false
        }
        return false
    }

    private fun extractVersionParts(version: String): List<Int> {
        val clean = version.removePrefix("v").removePrefix("V").trim()
        return Regex("\\d+").findAll(clean).mapNotNull { it.value.toIntOrNull() }.toList()
    }
}
