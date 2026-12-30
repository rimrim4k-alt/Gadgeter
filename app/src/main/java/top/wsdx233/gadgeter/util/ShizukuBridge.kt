package top.wsdx233.gadgeter.util

import android.content.Context
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 100% optional Shizuku privileged bridge.
 *
 * When Shizuku is absent or stopped, Gadgeter continues working identically via
 * standard Android APIs. When Shizuku is running and granted, unlocks silent
 * streamed `pm install` (with exact failure diagnostics), App Control Deck actions,
 * runtime permission inspection, and fast split APK extraction.
 */
object ShizukuBridge {

    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    const val REQUEST_CODE_PERMISSION = 4201
    private val PACKAGE_REGEX = Regex("^[a-zA-Z0-9._]+$")
    private val PERM_REGEX = Regex("^[a-zA-Z0-9._]+$")
    private val SESSION_ID_REGEX = Regex("\\[(\\d+)]")

    enum class Status {
        NOT_INSTALLED,
        NOT_RUNNING,
        PERMISSION_REQUIRED,
        READY
    }

    data class ShellResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String
    ) {
        val success: Boolean get() = exitCode == 0
        val combinedOutput: String
            get() = buildString {
                if (stdout.isNotBlank()) append(stdout.trim())
                if (stderr.isNotBlank()) {
                    if (isNotEmpty()) append('\n')
                    append(stderr.trim())
                }
            }
    }

    data class InstallOutcome(
        val success: Boolean,
        val rawOutput: String,
        val diagnosticMessage: String
    )

    data class RuntimePermissionState(
        val name: String,
        val granted: Boolean
    )

    fun detectStatus(context: Context): Status {
        val installed = runCatching {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        }.getOrDefault(false)
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!installed && !binderAlive) return Status.NOT_INSTALLED
        if (!binderAlive) return Status.NOT_RUNNING
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        return if (granted) Status.READY else Status.PERMISSION_REQUIRED
    }

    fun requestPermission(): Boolean = runCatching {
        if (!Shizuku.pingBinder()) return false
        if (Shizuku.shouldShowRequestPermissionRationale()) {
            Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
            true
        } else {
            Shizuku.requestPermission(REQUEST_CODE_PERMISSION)
            true
        }
    }.getOrDefault(false)

    suspend fun runShell(cmd: Array<String>, stdinFile: File? = null): ShellResult =
        withContext(Dispatchers.IO) {
            try {
                val method = Shizuku::class.java.getDeclaredMethod(
                    "newProcess",
                    Array<String>::class.java,
                    Array<String>::class.java,
                    String::class.java
                )
                method.isAccessible = true
                val process = method.invoke(null, cmd, null, null) as Process

                if (stdinFile != null && stdinFile.exists()) {
                    process.outputStream.use { out ->
                        FileInputStream(stdinFile).use { input ->
                            val buf = ByteArray(128 * 1024)
                            var read: Int
                            while (input.read(buf).also { read = it } != -1) {
                                out.write(buf, 0, read)
                            }
                            out.flush()
                        }
                    }
                } else {
                    runCatching { process.outputStream.close() }
                }

                val stdout = process.inputStream.bufferedReader().readText()
                val stderr = process.errorStream.bufferedReader().readText()
                val code = process.waitFor()
                ShellResult(code, stdout, stderr)
            } catch (t: Throwable) {
                ShellResult(-1, "", t.message ?: "Shizuku process error")
            }
        }

    suspend fun installApkSilent(
        apkFile: File,
        allowDowngrade: Boolean = true,
        grantPermissions: Boolean = false
    ): InstallOutcome = withContext(Dispatchers.IO) {
        if (!apkFile.exists() || !apkFile.isFile) {
            return@withContext InstallOutcome(false, "", "APK file not found: ${apkFile.name}")
        }
        val size = apkFile.length()
        val createArgs = buildList {
            add("pm")
            add("install-create")
            add("-r")
            if (allowDowngrade) add("-d")
            if (grantPermissions) add("-g")
            add("-S")
            add(size.toString())
        }.toTypedArray()

        val createRes = runShell(createArgs)
        val sessionId = parseSessionId(createRes.combinedOutput)
        if (!createRes.success || sessionId == null) {
            return@withContext InstallOutcome(
                success = false,
                rawOutput = createRes.combinedOutput,
                diagnosticMessage = explainInstallError(createRes.combinedOutput)
            )
        }

        val writeRes = runShell(
            cmd = arrayOf("pm", "install-write", "-S", size.toString(), sessionId, "base.apk", "-"),
            stdinFile = apkFile
        )
        if (!writeRes.success) {
            runShell(arrayOf("pm", "install-abandon", sessionId))
            return@withContext InstallOutcome(
                success = false,
                rawOutput = writeRes.combinedOutput,
                diagnosticMessage = explainInstallError(writeRes.combinedOutput)
            )
        }

        val commitRes = runShell(arrayOf("pm", "install-commit", sessionId))
        if (commitRes.success && commitRes.combinedOutput.contains("Success", ignoreCase = true)) {
            InstallOutcome(true, commitRes.combinedOutput, "Installed successfully via Shizuku")
        } else {
            InstallOutcome(
                success = false,
                rawOutput = commitRes.combinedOutput,
                diagnosticMessage = explainInstallError(commitRes.combinedOutput)
            )
        }
    }

    suspend fun forceStop(packageName: String): ShellResult {
        if (!isValidPackageName(packageName)) return ShellResult(-1, "", "Invalid package name")
        return runShell(arrayOf("am", "force-stop", packageName))
    }

    suspend fun clearCache(packageName: String): ShellResult {
        if (!isValidPackageName(packageName)) return ShellResult(-1, "", "Invalid package name")
        return runShell(arrayOf("pm", "clear", "--cache-only", packageName))
    }

    suspend fun launchPackage(packageName: String): ShellResult {
        if (!isValidPackageName(packageName)) return ShellResult(-1, "", "Invalid package name")
        return runShell(arrayOf("monkey", "-p", packageName, "-c", "android.intent.category.LAUNCHER", "1"))
    }

    suspend fun openDeepLink(uri: String): ShellResult {
        val cleaned = uri.trim()
        if (cleaned.isEmpty() || !cleaned.contains("://")) {
            return ShellResult(-1, "", "Invalid deep link URI")
        }
        return runShell(arrayOf("am", "start", "-a", "android.intent.action.VIEW", "-d", cleaned))
    }

    suspend fun listRuntimePermissions(packageName: String): List<RuntimePermissionState> {
        if (!isValidPackageName(packageName)) return emptyList()
        val res = runShell(arrayOf("dumpsys", "package", packageName))
        if (!res.success && res.stdout.isBlank()) return emptyList()
        return parseRuntimePermissions(res.stdout)
    }

    suspend fun setPermission(packageName: String, permission: String, grant: Boolean): ShellResult {
        if (!isValidPackageName(packageName) || !PERM_REGEX.matches(permission)) {
            return ShellResult(-1, "", "Invalid package or permission")
        }
        val verb = if (grant) "grant" else "revoke"
        return runShell(arrayOf("pm", verb, packageName, permission))
    }

    suspend fun listPackageApkPaths(packageName: String): List<String> {
        if (!isValidPackageName(packageName)) return emptyList()
        val res = runShell(arrayOf("pm", "path", packageName))
        if (!res.success) return emptyList()
        return parsePmPaths(res.stdout)
    }

    suspend fun measureAppPerformance(packageName: String): PerfBenchmarkStore.Sample? {
        if (!isValidPackageName(packageName)) return null
        val resolve = runShell(arrayOf("cmd", "package", "resolve-activity", "--brief", packageName))
        val component = resolve.stdout
            .lineSequence()
            .map { it.trim() }
            .lastOrNull { it.contains('/') && !it.startsWith("priority=") }
            ?: return null
        val startRes = runShell(arrayOf("am", "start", "-W", "-S", component))
        val coldMs = PerfBenchmarkStore.parseAmStartTimeMs(startRes.combinedOutput) ?: return null
        kotlinx.coroutines.delay(900L)
        val memRes = runShell(arrayOf("dumpsys", "meminfo", packageName))
        val pssMb = PerfBenchmarkStore.parseDumpsysPssMb(memRes.stdout) ?: 0
        return PerfBenchmarkStore.Sample(coldStartMs = coldMs, pssMb = pssMb)
    }

    suspend fun readCrashLog(packageName: String): CrashLogAnalyzer.CrashReport {
        val cleanPkg = packageName.trim().takeIf { isValidPackageName(it) }.orEmpty()
        val crashRes = runShell(arrayOf("logcat", "-d", "-b", "crash", "-t", "250"))
        val primary = CrashLogAnalyzer.analyze(crashRes.combinedOutput, cleanPkg)
        if (primary.cause != CrashLogAnalyzer.Cause.NONE_FOUND) {
            return primary
        }
        val mainRes = runShell(arrayOf("logcat", "-d", "-t", "300"))
        val secondary = CrashLogAnalyzer.analyze(mainRes.combinedOutput, cleanPkg)
        return if (secondary.cause != CrashLogAnalyzer.Cause.NONE_FOUND) secondary else primary
    }

    enum class SmokeStatus { ALIVE_OK, EXITED_EARLY, INVALID_PACKAGE }

    data class SmokeTestResult(
        val status: SmokeStatus,
        val aliveSeconds: Int,
        val crashReport: CrashLogAnalyzer.CrashReport? = null,
        val detail: String = ""
    )

    suspend fun runSmokeTest(packageName: String, waitSeconds: Int = 5): SmokeTestResult {
        val cleanPkg = packageName.trim()
        if (!isValidPackageName(cleanPkg)) {
            return SmokeTestResult(SmokeStatus.INVALID_PACKAGE, 0, detail = "Invalid package name")
        }
        val targetSeconds = waitSeconds.coerceIn(2, 12)
        forceStop(cleanPkg)
        kotlinx.coroutines.delay(250L)
        launchPackage(cleanPkg)

        var lastAliveSecond = 0
        var everSeenAlive = false
        for (sec in 1..targetSeconds) {
            kotlinx.coroutines.delay(1000L)
            val pidRes = runShell(arrayOf("pidof", cleanPkg))
            val alive = hasValidPid(pidRes.stdout)
            if (alive) {
                everSeenAlive = true
                lastAliveSecond = sec
            } else if (everSeenAlive || sec >= 2) {
                val report = readCrashLog(cleanPkg)
                val msg = if (report.cause != CrashLogAnalyzer.Cause.NONE_FOUND) {
                    report.headline
                } else {
                    "Process exited after ${lastAliveSecond}s"
                }
                return SmokeTestResult(
                    status = SmokeStatus.EXITED_EARLY,
                    aliveSeconds = lastAliveSecond,
                    crashReport = report,
                    detail = msg
                )
            }
        }
        return SmokeTestResult(
            status = SmokeStatus.ALIVE_OK,
            aliveSeconds = targetSeconds,
            detail = "Stayed alive for ${targetSeconds}s"
        )
    }

    fun hasValidPid(pidofOutput: String): Boolean = pidofOutput
        .trim()
        .split(Regex("\\s+"))
        .any { token -> token.toIntOrNull()?.let { it > 0 } == true }

    suspend fun pullPackageApks(packageName: String, destDir: File): List<File> =
        withContext(Dispatchers.IO) {
            val remotePaths = listPackageApkPaths(packageName)
            if (remotePaths.isEmpty()) return@withContext emptyList()
            destDir.mkdirs()
            val pulled = ArrayList<File>(remotePaths.size)
            for (remote in remotePaths) {
                val fileName = remote.substringAfterLast('/').ifBlank { "part_${pulled.size}.apk" }
                val outFile = File(destDir, fileName)
                val ok = copyRemoteFileViaShizuku(remote, outFile)
                if (ok && outFile.length() > 0L) {
                    pulled.add(outFile)
                }
            }
            pulled
        }

    private fun copyRemoteFileViaShizuku(remotePath: String, destFile: File): Boolean = runCatching {
        val method = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        method.isAccessible = true
        val process = method.invoke(null, arrayOf("cat", remotePath), null, null) as Process
        runCatching { process.outputStream.close() }
        process.inputStream.use { input ->
            FileOutputStream(destFile).use { output ->
                val buf = ByteArray(128 * 1024)
                var read: Int
                while (input.read(buf).also { read = it } != -1) {
                    output.write(buf, 0, read)
                }
            }
        }
        process.waitFor() == 0
    }.getOrDefault(false)

    // --- Pure testable helpers ---

    fun isValidPackageName(pkg: String): Boolean = pkg.isNotBlank() && PACKAGE_REGEX.matches(pkg)

    fun parseSessionId(output: String): String? =
        SESSION_ID_REGEX.find(output)?.groupValues?.getOrNull(1)

    fun parsePmPaths(stdout: String): List<String> = stdout
        .lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("package:") }
        .map { it.removePrefix("package:").trim() }
        .filter { it.isNotEmpty() }
        .toList()

    fun parseRuntimePermissions(dumpsysOutput: String): List<RuntimePermissionState> {
        val results = LinkedHashMap<String, RuntimePermissionState>()
        var inRuntime = false
        for (rawLine in dumpsysOutput.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("runtime permissions:")) {
                inRuntime = true
                continue
            }
            if (inRuntime) {
                if (line.isEmpty() || (line.endsWith(":") && !line.contains("granted="))) {
                    if (results.isNotEmpty()) break else continue
                }
                val match = Regex("^([a-zA-Z0-9._]+):\\s*granted=(true|false)").find(line) ?: continue
                val name = match.groupValues[1]
                val granted = match.groupValues[2] == "true"
                results[name] = RuntimePermissionState(name, granted)
            }
        }
        return results.values.sortedBy { it.name.substringAfterLast('.') }
    }

    fun explainInstallError(raw: String): String {
        val upper = raw.uppercase()
        return when {
            "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in upper ->
                "Signature mismatch with the installed version. Uninstall the original app or enable Deep Clone."
            "INSTALL_FAILED_VERSION_DOWNGRADE" in upper ->
                "Installed version is newer. Enable Downgrade (-d) or raise versionCode."
            "INSTALL_FAILED_NO_MATCHING_ABIS" in upper ->
                "No compatible CPU architecture (ABI) found for this device."
            "INSTALL_FAILED_INSUFFICIENT_STORAGE" in upper ->
                "Insufficient free storage on device to complete installation."
            "INSTALL_FAILED_INVALID_APK" in upper || "INSTALL_PARSE_FAILED" in upper ->
                "APK archive or manifest failed Android package verification."
            "INSTALL_FAILED_CONFLICTING_PROVIDER" in upper ->
                "ContentProvider authority conflict with an already installed app."
            "INSTALL_FAILED_SHARED_USER_INCOMPATIBLE" in upper ->
                "sharedUserId conflict with installed package."
            "INSTALL_FAILED_OLDER_SDK" in upper ->
                "APK requires a newer Android version than this device."
            "INSTALL_FAILED_TEST_ONLY" in upper ->
                "Package is flagged android:testOnly=true."
            else -> raw.trim().ifBlank { "Install failed without diagnostic output." }
        }
    }
}
