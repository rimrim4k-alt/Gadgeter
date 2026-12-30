package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import androidx.compose.ui.graphics.Color
import top.wsdx233.gadgeter.ui.components.PulseStatusDot
import top.wsdx233.gadgeter.ui.components.ToolHeroBanner
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.ConsoleText
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.util.CrashLogAnalyzer
import top.wsdx233.gadgeter.util.PerfBenchmarkStore
import top.wsdx233.gadgeter.util.ShizukuBridge
import top.wsdx233.gadgeter.util.SmartBuildProfileStore
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShizukuControlSheet(
    initialPackageName: String = "",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(ShizukuBridge.detectStatus(context)) }
    var packageName by remember(initialPackageName) { mutableStateOf(initialPackageName) }
    var deepLinkUri by remember { mutableStateOf("") }
    var outputLog by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var permissions by remember { mutableStateOf<List<ShizukuBridge.RuntimePermissionState>>(emptyList()) }
    var benchmark by remember(packageName) {
        mutableStateOf(PerfBenchmarkStore.load(context, packageName))
    }
    var crashReport by remember(packageName) {
        mutableStateOf<CrashLogAnalyzer.CrashReport?>(null)
    }
    var appliedFixNote by remember(packageName) { mutableStateOf("") }

    fun refreshStatus() {
        status = ShizukuBridge.detectStatus(context)
    }

    LaunchedEffect(Unit) { refreshStatus() }

    fun runAction(label: String, block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            val result = block()
            outputLog = "[$label]\n$result"
            busy = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val heroAccent = when (status) {
                ShizukuBridge.Status.READY -> EmeraldSuccess
                ShizukuBridge.Status.NOT_INSTALLED -> Color(0xFFB0B7BE)
                else -> AmberWarning
            }
            val heroEyebrow = when (status) {
                ShizukuBridge.Status.READY -> "BRIDGE · READY"
                ShizukuBridge.Status.PERMISSION_REQUIRED -> "BRIDGE · AUTH"
                ShizukuBridge.Status.NOT_RUNNING -> "BRIDGE · OFFLINE"
                ShizukuBridge.Status.NOT_INSTALLED -> "OPTIONAL BRIDGE"
            }
            ToolHeroBanner(
                imageRes = R.drawable.img_shizuku_deck_banner_1798628172165,
                eyebrow = heroEyebrow,
                title = stringResource(R.string.shizuku_title),
                subtitle = stringResource(R.string.shizuku_optional_note),
                accentColor = heroAccent,
                showPulseDot = status == ShizukuBridge.Status.READY,
                height = 112.dp
            ) {
                IconButton(onClick = { refreshStatus() }, modifier = Modifier.testTag("shizuku_refresh_button")) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("shizuku_close_button")) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel), tint = Color.White)
                }
            }

            // Status card
            val (badgeBg, badgeFg, statusLabel) = when (status) {
                ShizukuBridge.Status.READY -> Triple(EmeraldSuccessContainer, EmeraldSuccess, stringResource(R.string.shizuku_status_ready))
                ShizukuBridge.Status.PERMISSION_REQUIRED -> Triple(AmberWarningContainer, AmberWarning, stringResource(R.string.shizuku_status_perm))
                ShizukuBridge.Status.NOT_RUNNING -> Triple(AmberWarningContainer, AmberWarning, stringResource(R.string.shizuku_status_stopped))
                ShizukuBridge.Status.NOT_INSTALLED -> Triple(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, stringResource(R.string.shizuku_status_missing))
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = badgeBg
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        PulseStatusDot(active = status == ShizukuBridge.Status.READY, color = badgeFg)
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg
                        )
                    }
                    if (status == ShizukuBridge.Status.PERMISSION_REQUIRED) {
                        Button(
                            onClick = {
                                ShizukuBridge.requestPermission()
                                scope.launch {
                                    kotlinx.coroutines.delay(900L)
                                    refreshStatus()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("shizuku_grant_button")
                        ) {
                            Text(stringResource(R.string.shizuku_grant_btn), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (status == ShizukuBridge.Status.READY) {
                OutlinedTextField(
                    value = packageName,
                    onValueChange = { packageName = it.trim() },
                    label = { Text(stringResource(R.string.shizuku_pkg_label)) },
                    placeholder = { Text("com.example.app") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().testTag("shizuku_pkg_input")
                )

                // Quick actions grid
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runAction("LAUNCH") { ShizukuBridge.launchPackage(packageName).combinedOutput.ifBlank { "Launched" } }
                        },
                        enabled = packageName.isNotBlank() && !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.shizuku_action_launch), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            runAction("FORCE STOP") { ShizukuBridge.forceStop(packageName).combinedOutput.ifBlank { "Stopped $packageName" } }
                        },
                        enabled = packageName.isNotBlank() && !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.shizuku_action_stop), maxLines = 1)
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            runAction("CLEAR CACHE") { ShizukuBridge.clearCache(packageName).combinedOutput.ifBlank { "Cache cleared" } }
                        },
                        enabled = packageName.isNotBlank() && !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.shizuku_action_cache), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            runAction("PULL SPLITS") {
                                val dest = File(context.cacheDir, "pulled_$packageName")
                                val files = ShizukuBridge.pullPackageApks(packageName, dest)
                                if (files.isEmpty()) "No APKs pulled"
                                else "Pulled ${files.size} file(s) to ${dest.name}:\n" + files.joinToString("\n") { "· ${it.name} (${it.length() / 1024} KB)" }
                            }
                        },
                        enabled = packageName.isNotBlank() && !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.shizuku_action_pull), maxLines = 1)
                    }
                }

                // 5-second Post-Install Launch Smoke Test
                OutlinedButton(
                    onClick = {
                        runAction("SMOKE TEST") {
                            val sr = ShizukuBridge.runSmokeTest(packageName, waitSeconds = 5)
                            if (sr.status == ShizukuBridge.SmokeStatus.ALIVE_OK) {
                                val prev = SmartBuildProfileStore.getProfile(context.filesDir, packageName)
                                SmartBuildProfileStore.recordProfile(
                                    context.filesDir,
                                    (prev ?: SmartBuildProfileStore.BuildProfile(packageName = packageName)).copy(
                                        lastStatus = "VERIFIED_LAUNCH",
                                        lastCrashCause = "",
                                        updatedAtMillis = System.currentTimeMillis()
                                    )
                                )
                                "OK: $packageName stayed alive for ${sr.aliveSeconds}s"
                            } else {
                                crashReport = sr.crashReport
                                appliedFixNote = ""
                                val cause = sr.crashReport?.cause
                                if (cause != null && cause != CrashLogAnalyzer.Cause.NONE_FOUND) {
                                    SmartBuildProfileStore.recordCrash(context.filesDir, packageName, cause)
                                }
                                "EXITED EARLY (${sr.aliveSeconds}s): ${sr.detail}\n${sr.crashReport?.suggestion.orEmpty()}".trim()
                            }
                        }
                    },
                    enabled = packageName.isNotBlank() && !busy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("shizuku_smoke_test_button")
                ) {
                    Text(stringResource(R.string.smoke_test_btn), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                // Launch Crash Log Analyzer (reads crash buffer / logcat via Shizuku)
                Button(
                    onClick = {
                        runAction("CRASH LOG") {
                            val report = ShizukuBridge.readCrashLog(packageName)
                            crashReport = report
                            appliedFixNote = ""
                            if (packageName.isNotBlank() && report.cause != CrashLogAnalyzer.Cause.NONE_FOUND) {
                                SmartBuildProfileStore.recordCrash(context.filesDir, packageName, report.cause)
                            }
                            if (report.excerpt.isNotBlank()) {
                                "${report.headline}\n${report.suggestion}\n\n${report.excerpt}"
                            } else {
                                "${report.headline}\n${report.suggestion}"
                            }
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("shizuku_crash_log_button")
                ) {
                    Text(stringResource(R.string.crash_log_btn), fontWeight = FontWeight.SemiBold, maxLines = 1)
                }

                crashReport?.let { report ->
                    val isClean = report.cause == CrashLogAnalyzer.Cause.NONE_FOUND
                    val fixPreset = remember(report.cause) { SmartBuildProfileStore.suggestFix(report.cause) }
                    Surface(
                        modifier = Modifier.fillMaxWidth().testTag("shizuku_crash_card"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (isClean) EmeraldSuccessContainer else AmberWarningContainer,
                        border = BorderStroke(
                            1.dp,
                            if (isClean) EmeraldSuccess.copy(alpha = 0.35f) else AmberWarning.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = report.headline,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isClean) EmeraldSuccess else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = report.suggestion,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f)
                            )
                            if (fixPreset != null) {
                                OutlinedButton(
                                    onClick = {
                                        val applied = SmartBuildProfileStore.applyFixToCache(context.cacheDir, fixPreset)
                                        appliedFixNote = if (applied.isNotEmpty()) {
                                            applied.joinToString(" · ")
                                        } else {
                                            fixPreset.summary
                                        }
                                        outputLog = "[AUTO-FIX APPLIED]\n${fixPreset.summary}\n$appliedFixNote"
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("shizuku_apply_fix_button")
                                ) {
                                    Text(stringResource(R.string.crash_fix_apply_btn), fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                            if (appliedFixNote.isNotBlank()) {
                                Text(
                                    text = "${stringResource(R.string.crash_fix_applied)}: $appliedFixNote",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = EmeraldSuccess,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Deep link launcher
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = deepLinkUri,
                        onValueChange = { deepLinkUri = it },
                        placeholder = { Text("scheme://host/path") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            runAction("DEEP LINK") { ShizukuBridge.openDeepLink(deepLinkUri).combinedOutput.ifBlank { "Dispatched" } }
                        },
                        enabled = deepLinkUri.contains("://") && !busy,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 50.dp)
                    ) {
                        Text(stringResource(R.string.shizuku_action_open_link))
                    }
                }

                // Runtime permissions inspector
                OutlinedButton(
                    onClick = {
                        runAction("PERMISSIONS") {
                            val list = ShizukuBridge.listRuntimePermissions(packageName)
                            permissions = list
                            "Found ${list.size} runtime permission(s)"
                        }
                    },
                    enabled = packageName.isNotBlank() && !busy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.shizuku_action_perms))
                }

                if (permissions.isNotEmpty()) {
                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            permissions.take(15).forEachIndexed { idx, perm ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = perm.name.substringAfterLast('.'),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = perm.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Switch(
                                        checked = perm.granted,
                                        onCheckedChange = { wantGrant ->
                                            runAction(if (wantGrant) "GRANT" else "REVOKE") {
                                                val res = ShizukuBridge.setPermission(packageName, perm.name, wantGrant)
                                                if (res.success) {
                                                    permissions = permissions.map {
                                                        if (it.name == perm.name) it.copy(granted = wantGrant) else it
                                                    }
                                                }
                                                res.combinedOutput.ifBlank { if (res.success) "OK" else "Failed" }
                                            }
                                        }
                                    )
                                }
                                if (idx < permissions.take(15).lastIndex) GroupedDivider()
                            }
                        }
                    }
                }

                // Real Before / After Performance Benchmark
                GroupedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.bench_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.bench_baseline),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = benchmark.baseline?.let { "${it.coldStartMs}ms · ${it.pssMb}MB" } ?: "—",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.bench_patched),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = benchmark.patched?.let { "${it.coldStartMs}ms · ${it.pssMb}MB" } ?: "—",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        if (benchmark.startDeltaMs != null && benchmark.pssDeltaMb != null) {
                            val dMs = PerfBenchmarkStore.formatSignedDelta(benchmark.startDeltaMs!!, "ms")
                            val dMb = PerfBenchmarkStore.formatSignedDelta(benchmark.pssDeltaMb!!.toLong(), "MB")
                            Text(
                                text = "${stringResource(R.string.bench_delta)}: $dMs · $dMb",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldSuccess
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    runAction("BENCH BASELINE") {
                                        val s = ShizukuBridge.measureAppPerformance(packageName)
                                        if (s == null) "Could not measure $packageName"
                                        else {
                                            PerfBenchmarkStore.saveBaseline(context, packageName, s)
                                            benchmark = PerfBenchmarkStore.load(context, packageName)
                                            "Baseline: ${s.coldStartMs}ms · ${s.pssMb}MB PSS"
                                        }
                                    }
                                },
                                enabled = packageName.isNotBlank() && !busy,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.bench_save_base), maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    runAction("BENCH PATCHED") {
                                        val s = ShizukuBridge.measureAppPerformance(packageName)
                                        if (s == null) "Could not measure $packageName"
                                        else {
                                            PerfBenchmarkStore.savePatched(context, packageName, s)
                                            benchmark = PerfBenchmarkStore.load(context, packageName)
                                            "Patched: ${s.coldStartMs}ms · ${s.pssMb}MB PSS"
                                        }
                                    }
                                },
                                enabled = packageName.isNotBlank() && !busy,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.bench_measure_patched), maxLines = 1)
                            }
                        }
                    }
                }
            }

            if (busy) {
                Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }

            if (outputLog.isNotBlank()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = ConsoleBackground,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = outputLog,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = ConsoleText,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}
