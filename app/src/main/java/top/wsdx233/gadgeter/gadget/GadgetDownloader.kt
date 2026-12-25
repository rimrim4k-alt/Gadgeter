package top.wsdx233.gadgeter.gadget

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.tukaani.xz.XZInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

object GadgetDownloader {

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 5
    private const val MAX_ATTEMPTS = 2
    private const val BUFFER_SIZE = 16 * 1024

    suspend fun downloadGadget(
        context: Context,
        arch: String,
        version: String,
        onProgress: (String, Float) -> Unit
    ): File? = withContext(Dispatchers.IO) {
        val cleanVersion = version.trim().removePrefix("v").ifBlank { return@withContext null }
        val abi = when (arch) {
            "arm64-v8a" -> "arm64"
            "armeabi-v7a" -> "arm"
            "x86_64" -> "x86_64"
            "x86" -> "x86"
            else -> {
                onProgress("Unsupported architecture: $arch", 0f)
                return@withContext null
            }
        }

        val safeVersion = cleanVersion.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val cacheDir = File(context.cacheDir, "gadgets").apply { mkdirs() }
        val targetSo = File(cacheDir, "libfrida-gadget-$safeVersion-$abi.so")

        if (targetSo.exists() && targetSo.length() > 0L) {
            onProgress("Gadget already cached: ${targetSo.name}", 1.0f)
            return@withContext targetSo
        }
        // Clean up any stale 0-byte cache file
        if (targetSo.exists()) targetSo.delete()

        val url = "https://github.com/frida/frida/releases/download/$cleanVersion/frida-gadget-$cleanVersion-android-$abi.so.xz"
        val downloadedXz = File(cacheDir, "libfrida-gadget-$safeVersion-$abi.so.xz.tmp")
        val tempSo = File(cacheDir, "libfrida-gadget-$safeVersion-$abi.so.tmp")

        for (attempt in 1..MAX_ATTEMPTS) {
            var connection: HttpURLConnection? = null
            try {
                onProgress(
                    if (attempt == 1) "Downloading Frida Gadget $cleanVersion for $abi..."
                    else "Retrying download ($attempt/$MAX_ATTEMPTS) for $abi...",
                    0f
                )

                connection = openWithRedirects(url)
                val responseCode = connection.responseCode
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    onProgress("HTTP Error: $responseCode", 0f)
                    if (responseCode in setOf(408, 429, 500, 502, 503, 504) && attempt < MAX_ATTEMPTS) {
                        delay(600)
                        continue
                    }
                    return@withContext null
                }

                val totalSize = connection.contentLengthLong
                var downloaded = 0L
                var lastReportedPercent = -1
                var lastReportedBytes = 0L

                connection.inputStream.use { input ->
                    FileOutputStream(downloadedXz).use { output ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloaded += read

                            if (totalSize > 0L) {
                                val percent = ((downloaded * 100L) / totalSize).toInt().coerceIn(0, 100)
                                if (percent >= lastReportedPercent + 5 || downloaded == totalSize) {
                                    lastReportedPercent = percent
                                    val fraction = (downloaded.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f)
                                    val dlMb = downloaded / (1024f * 1024f)
                                    val totalMb = totalSize / (1024f * 1024f)
                                    onProgress(
                                        String.format("Downloading (%d%%)... %.1f / %.1f MB", percent, dlMb, totalMb),
                                        fraction * 0.85f
                                    )
                                }
                            } else if (downloaded - lastReportedBytes >= 512 * 1024L) {
                                lastReportedBytes = downloaded
                                val dlMb = downloaded / (1024f * 1024f)
                                onProgress(String.format("Downloading... %.1f MB", dlMb), 0.5f)
                            }
                        }
                    }
                }

                if (downloadedXz.length() == 0L) {
                    throw IOException("Downloaded archive is empty.")
                }

                onProgress("Extracting XZ archive for $abi...", 0.9f)
                XZInputStream(downloadedXz.inputStream()).use { xzInput ->
                    FileOutputStream(tempSo).use { soOutput ->
                        xzInput.copyTo(soOutput, BUFFER_SIZE)
                    }
                }

                if (tempSo.length() == 0L) {
                    throw IOException("Extracted library is empty.")
                }

                if (targetSo.exists()) targetSo.delete()
                if (!tempSo.renameTo(targetSo)) {
                    tempSo.copyTo(targetSo, overwrite = true)
                    tempSo.delete()
                }

                downloadedXz.delete()
                onProgress("Gadget $cleanVersion ($abi) ready.", 1.0f)
                return@withContext targetSo
            } catch (e: Exception) {
                downloadedXz.delete()
                tempSo.delete()
                if (attempt < MAX_ATTEMPTS) {
                    onProgress("Download interrupted (${e.message}), retrying...", 0f)
                    delay(600)
                } else {
                    onProgress("Error downloading gadget: ${e.message}", 0f)
                    return@withContext null
                }
            } finally {
                connection?.disconnect()
            }
        }
        null
    }

    private fun openWithRedirects(initialUrl: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Gadgeter-App")
                setRequestProperty("Accept", "application/octet-stream")
            }
            val code = conn.responseCode
            if (code in listOf(
                    HttpURLConnection.HTTP_MOVED_PERM,
                    HttpURLConnection.HTTP_MOVED_TEMP,
                    HttpURLConnection.HTTP_SEE_OTHER,
                    307,
                    308
                )
            ) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect response ($code) missing Location header.")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects while downloading gadget.")
    }

    data class CachedGadget(
        val file: File,
        val version: String,
        val abi: String,
        val androidAbi: String,
        val sizeBytes: Long,
        val sha256: String,
        val lastModified: Long,
        val is16KbAligned: Boolean = false,
        val minLoadAlignBytes: Long = 0L,
        val isCustomLib: Boolean = false
    )

    private val cachedNameRegex = Regex("^libfrida-gadget-(.+)-(arm64|arm|x86_64|x86)\\.so$")
    private const val VAULT_MANIFEST_NAME = "manifest_sha256.txt"

    fun listCachedGadgets(context: Context): List<CachedGadget> =
        listCachedGadgetsInDir(File(context.cacheDir, "gadgets"))

    fun listCachedGadgetsInDir(dir: File): List<CachedGadget> {
        if (!dir.exists() || !dir.isDirectory) return emptyList()
        val files = dir.listFiles { file ->
            file.isFile && file.name.endsWith(".so") && file.length() > 0L
        } ?: return emptyList()

        return files.map { file ->
            val match = cachedNameRegex.matchEntire(file.name)
            val elf = top.wsdx233.gadgeter.patcher.ElfValidator.inspect(file)
            val isCustom = match == null
            val version = match?.groupValues?.getOrNull(1).orEmpty().ifBlank {
                file.nameWithoutExtension.removePrefix("lib")
            }
            val abi = match?.groupValues?.getOrNull(2).orEmpty().ifBlank {
                when (elf.detectedAbi) {
                    "arm64-v8a" -> "arm64"
                    "armeabi-v7a" -> "arm"
                    "x86_64" -> "x86_64"
                    "x86" -> "x86"
                    else -> "unknown"
                }
            }
            val androidAbi = when (abi) {
                "arm64" -> "arm64-v8a"
                "arm" -> "armeabi-v7a"
                "x86_64" -> "x86_64"
                "x86" -> "x86"
                else -> elf.detectedAbi ?: "unknown"
            }
            CachedGadget(
                file = file,
                version = version,
                abi = abi,
                androidAbi = androidAbi,
                sizeBytes = file.length(),
                sha256 = computeSha256(file),
                lastModified = file.lastModified(),
                is16KbAligned = elf.is16KbAligned,
                minLoadAlignBytes = elf.minLoadAlign,
                isCustomLib = isCustom
            )
        }.sortedByDescending { it.lastModified }
    }

    fun importCustomSoToVault(
        context: Context,
        rawFileName: String,
        inputStream: java.io.InputStream
    ): Result<CachedGadget> = importCustomSoToDir(File(context.cacheDir, "gadgets"), rawFileName, inputStream)

    fun importCustomSoToDir(
        vaultDir: File,
        rawFileName: String,
        inputStream: java.io.InputStream
    ): Result<CachedGadget> {
        return try {
            vaultDir.mkdirs()
            val safeName = File(rawFileName).name
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .let { if (it.endsWith(".so", ignoreCase = true)) it else "$it.so" }
            val tmp = File(vaultDir, "$safeName.tmp")
            inputStream.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output, BUFFER_SIZE) }
            }
            val elf = top.wsdx233.gadgeter.patcher.ElfValidator.inspect(tmp)
            if (!elf.isValidElf) {
                tmp.delete()
                return Result.failure(IllegalArgumentException(elf.error ?: "Not a valid ELF .so binary"))
            }
            val dest = File(vaultDir, safeName)
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
            val created = listCachedGadgetsInDir(vaultDir).first { it.file.name == dest.name }
            Result.success(created)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun exportVaultToZip(context: Context, outputStream: java.io.OutputStream): Int =
        exportVaultDirToZip(File(context.cacheDir, "gadgets"), outputStream)

    fun exportVaultDirToZip(vaultDir: File, outputStream: java.io.OutputStream): Int {
        val files = vaultDir.listFiles { f -> f.isFile && f.name.endsWith(".so") && f.length() > 0L }
            ?.sortedBy { it.name }
            ?: emptyList()
        val manifest = StringBuilder()
        var exported = 0
        java.util.zip.ZipOutputStream(outputStream).use { zip ->
            for (file in files) {
                val sha = computeSha256(file)
                manifest.appendLine("$sha  ${file.name}")
                zip.putNextEntry(java.util.zip.ZipEntry(file.name))
                file.inputStream().use { it.copyTo(zip, BUFFER_SIZE) }
                zip.closeEntry()
                exported++
            }
            zip.putNextEntry(java.util.zip.ZipEntry(VAULT_MANIFEST_NAME))
            zip.write(manifest.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return exported
    }

    fun importVaultFromZip(context: Context, inputStream: java.io.InputStream): Pair<Int, Int> =
        importVaultZipToDir(File(context.cacheDir, "gadgets"), inputStream)

    /**
     * Imports .so entries from an offline Vault ZIP, validating ELF headers and verifying
     * SHA-256 digests when manifest_sha256.txt is included.
     * Returns Pair(importedCount, skippedCount).
     */
    fun importVaultZipToDir(vaultDir: File, inputStream: java.io.InputStream): Pair<Int, Int> {
        vaultDir.mkdirs()
        val expectedHashes = mutableMapOf<String, String>()
        val extracted = mutableListOf<File>()
        val canonicalPrefix = vaultDir.canonicalPath + File.separator
        var imported = 0
        var skipped = 0

        val staging = File(vaultDir, ".import_tmp_${System.nanoTime()}").apply { mkdirs() }
        try {
            java.util.zip.ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val safeName = File(entry.name.replace("\\", "/")).name
                        when {
                            safeName == VAULT_MANIFEST_NAME -> {
                                val text = zis.bufferedReader().readText()
                                text.lines().forEach { line ->
                                    val parts = line.trim().split(Regex("\\s+"), limit = 2)
                                    if (parts.size == 2 && parts[0].length == 64) {
                                        expectedHashes[parts[1].trim()] = parts[0].lowercase()
                                    }
                                }
                            }
                            safeName.endsWith(".so", ignoreCase = true) -> {
                                val staged = File(staging, safeName)
                                FileOutputStream(staged).use { out -> zis.copyTo(out, BUFFER_SIZE) }
                                extracted.add(staged)
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            for (staged in extracted) {
                val elf = top.wsdx233.gadgeter.patcher.ElfValidator.inspect(staged)
                val expectedSha = expectedHashes[staged.name]
                val shaOk = expectedSha == null || computeSha256(staged).equals(expectedSha, ignoreCase = true)
                val dest = File(vaultDir, staged.name)
                if (!elf.isValidElf || !shaOk || !dest.canonicalPath.startsWith(canonicalPrefix)) {
                    skipped++
                    continue
                }
                if (dest.exists()) dest.delete()
                if (!staged.renameTo(dest)) {
                    staged.copyTo(dest, overwrite = true)
                }
                imported++
            }
        } finally {
            staging.deleteRecursively()
        }
        return imported to skipped
    }

    fun deleteCachedGadget(file: File): Boolean {
        return try {
            file.exists() && file.delete()
        } catch (_: Exception) {
            false
        }
    }

    fun clearAllCachedGadgets(context: Context): Int {
        val dir = File(context.cacheDir, "gadgets")
        if (!dir.exists() || !dir.isDirectory) return 0
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.delete()) removed++
        }
        return removed
    }

    fun computeSha256(file: File): String {
        return try {
            val digest = java.security.MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(BUFFER_SIZE)
                var read: Int
                while (input.read(buffer).also { read = it } != -1) {
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            ""
        }
    }
}
