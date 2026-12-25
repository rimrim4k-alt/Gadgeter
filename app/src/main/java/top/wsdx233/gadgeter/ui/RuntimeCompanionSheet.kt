package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.RuntimeCompanionEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SectionHeader
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuntimeCompanionSheet(
    gadgetConfigJson: String,
    initialPackageName: String = "",
    scriptFileName: String = "hook.js",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val parsedEndpoint = remember(gadgetConfigJson) {
        RuntimeCompanionEngine.parseEndpointFromJson(gadgetConfigJson)
    }

    var hostInput by remember(parsedEndpoint.host) { mutableStateOf(parsedEndpoint.host) }
    var portInput by remember(parsedEndpoint.port) { mutableStateOf(parsedEndpoint.port.toString()) }
    var pkgInput by remember(initialPackageName) { mutableStateOf(initialPackageName) }
    var isProbing by remember { mutableStateOf(false) }
    var probeResult by remember { mutableStateOf<RuntimeCompanionEngine.ProbeResult?>(null) }
    var copiedId by remember { mutableStateOf<String?>(null) }

    val effectiveEndpoint = remember(parsedEndpoint, hostInput, portInput) {
        parsedEndpoint.copy(
            host = hostInput.trim().ifBlank { "127.0.0.1" },
            port = portInput.toIntOrNull()?.takeIf { it in 1..65535 } ?: parsedEndpoint.port
        )
    }

    val commands = remember(effectiveEndpoint, pkgInput, scriptFileName) {
        RuntimeCompanionEngine.buildCommands(
            endpoint = effectiveEndpoint,
            packageName = pkgInput,
            scriptFileName = scriptFileName.ifBlank { "hook.js" }
        )
    }

    val copyToClipboard: (String, String) -> Unit = { id, text ->
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("Gadgeter CLI", text))
        copiedId = id
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.companion_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.companion_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel))
                }
            }

            // Active mode pills
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Text(
                        text = "MODE: ${parsedEndpoint.interactionType.uppercase()}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = "on_load=${parsedEndpoint.onLoad}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Host / Port / Package inputs
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = hostInput,
                    onValueChange = { hostInput = it },
                    label = { Text(stringResource(R.string.companion_host_label)) },
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.weight(1.6f).testTag("companion_host_input")
                )
                OutlinedTextField(
                    value = portInput,
                    onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.companion_port_label)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors,
                    modifier = Modifier.weight(1f).testTag("companion_port_input")
                )
            }

            OutlinedTextField(
                value = pkgInput,
                onValueChange = { pkgInput = it },
                label = { Text(stringResource(R.string.companion_package_label)) },
                placeholder = { Text("com.example.app") },
                singleLine = true,
                textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                shape = RoundedCornerShape(12.dp),
                colors = fieldColors,
                modifier = Modifier.fillMaxWidth().testTag("companion_package_input")
            )

            // TCP Probe Card
            SectionHeader(text = stringResource(R.string.companion_probe_section))
            GroupedCard {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val badgeText = when {
                            isProbing -> "..."
                            probeResult == null -> stringResource(R.string.companion_status_idle)
                            probeResult!!.reachable -> stringResource(R.string.companion_status_online)
                            else -> stringResource(R.string.companion_status_offline)
                        }
                        val badgeBg = when {
                            probeResult?.reachable == true -> MaterialTheme.colorScheme.primary
                            probeResult != null && !probeResult!!.reachable -> MaterialTheme.colorScheme.errorContainer
                            else -> MaterialTheme.colorScheme.outline
                        }
                        val badgeFg = when {
                            probeResult?.reachable == true -> MaterialTheme.colorScheme.onPrimary
                            probeResult != null && !probeResult!!.reachable -> MaterialTheme.colorScheme.onErrorContainer
                            else -> MaterialTheme.colorScheme.onSurface
                        }
                        Surface(shape = RoundedCornerShape(6.dp), color = badgeBg) {
                            Text(
                                text = badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = badgeFg,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "${effectiveEndpoint.host}:${effectiveEndpoint.port}",
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Button(
                            onClick = {
                                if (isProbing) return@Button
                                isProbing = true
                                val h = hostInput.trim().ifBlank { "127.0.0.1" }
                                val p = portInput.toIntOrNull() ?: 0
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        RuntimeCompanionEngine.probeTcpPort(h, p, timeoutMs = 1500)
                                    }
                                    probeResult = res
                                    isProbing = false
                                }
                            },
                            enabled = !isProbing,
                            modifier = Modifier.heightIn(min = 48.dp).testTag("companion_probe_button"),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            if (isProbing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.companion_probe_btn), maxLines = 1)
                        }
                    }
                    probeResult?.let { res ->
                        val detail = if (res.reachable) {
                            stringResource(R.string.companion_probe_open_detail, res.latencyMillis)
                        } else {
                            stringResource(R.string.companion_probe_closed_detail, res.errorMessage.ifBlank { "unreachable" })
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = if (res.reachable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            // CLI Commands section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.companion_commands_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = {
                        copyToClipboard(
                            "all",
                            RuntimeCompanionEngine.formatAllCommands(effectiveEndpoint, pkgInput, scriptFileName)
                        )
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("companion_copy_all_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(
                        imageVector = if (copiedId == "all") Icons.Default.Check else Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (copiedId == "all") stringResource(R.string.companion_copied)
                        else stringResource(R.string.companion_copy_all),
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }

            GroupedCard {
                Column {
                    commands.forEachIndexed { idx, cmd ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = cmd.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = { copyToClipboard(cmd.id, cmd.command) },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = if (copiedId == cmd.id) stringResource(R.string.companion_copied)
                                        else stringResource(R.string.companion_copy),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = cmd.command,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                                )
                            }
                            if (cmd.note.isNotBlank()) {
                                Text(
                                    text = cmd.note,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (idx < commands.lastIndex) GroupedDivider()
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}
