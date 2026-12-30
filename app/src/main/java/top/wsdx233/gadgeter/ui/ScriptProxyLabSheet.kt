package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import top.wsdx233.gadgeter.util.ScriptTemplates
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScriptProxyLabSheet(
    onDismiss: () -> Unit,
    onScriptAttached: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("gadgeter_config", Context.MODE_PRIVATE) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var attachedId by remember {
        mutableStateOf(prefs.getString("attached_script_name", "")?.removeSuffix(".js").orEmpty())
    }
    var expandedId by remember { mutableStateOf<String?>(ScriptTemplates.all.firstOrNull()?.id) }
    var proxyHost by remember { mutableStateOf("127.0.0.1") }
    var proxyPort by remember { mutableStateOf("8080") }
    val caExists = remember {
        File(context.filesDir, "certs/gadgeter_ca.pem").let { it.exists() && it.length() > 0L }
    }
    var copiedMessage by remember { mutableStateOf<String?>(null) }

    fun copyText(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        copiedMessage = label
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
                .fillMaxHeight(0.88f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            ToolHeroBanner(
                imageRes = R.drawable.img_script_studio_banner_1797856053511,
                eyebrow = "FRIDA · PROXY",
                title = stringResource(R.string.lab_title),
                subtitle = "${stringResource(R.string.lab_tab_scripts)} · ${stringResource(R.string.lab_tab_proxy)}",
                accentColor = if (attachedId.isNotBlank()) EmeraldSuccess else Color(0xFFE5E7EB),
                showPulseDot = attachedId.isNotBlank(),
                height = 108.dp
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("lab_close_button")) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = Color.White
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground
            ) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text(stringResource(R.string.lab_tab_scripts), fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lab_tab_scripts")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text(stringResource(R.string.lab_tab_proxy), fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("lab_tab_proxy")
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (selectedTab == 0) {
                    ScriptTemplates.all.forEach { template ->
                        val isExpanded = expandedId == template.id
                        val isAttached = attachedId == template.id
                        GroupedCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 60.dp)
                                        .clickable {
                                            expandedId = if (isExpanded) null else template.id
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = template.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = if (isAttached) EmeraldSuccessContainer else MaterialTheme.colorScheme.background,
                                                border = BorderStroke(
                                                    1.dp,
                                                    if (isAttached) EmeraldSuccess.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
                                                )
                                            ) {
                                                Text(
                                                    text = if (isAttached) stringResource(R.string.lab_attached) else template.tag,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (isAttached) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = template.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }

                                AnimatedVisibility(visible = isExpanded) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Surface(
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(10.dp),
                                            color = ConsoleBackground,
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Text(
                                                text = template.code,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = ConsoleText,
                                                modifier = Modifier.padding(12.dp)
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            OutlinedButton(
                                                onClick = { copyText(template.title, template.code) },
                                                shape = RoundedCornerShape(10.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                            ) {
                                                Text(stringResource(R.string.lab_copy), maxLines = 1)
                                            }
                                            Button(
                                                onClick = {
                                                    ScriptTemplates.attachTemplate(context.cacheDir, prefs, template)
                                                    attachedId = template.id
                                                    onScriptAttached?.invoke("${template.id}.js")
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.primary,
                                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                                ),
                                                modifier = Modifier
                                                    .weight(1.3f)
                                                    .heightIn(min = 48.dp)
                                                    .testTag("lab_attach_${template.id}")
                                            ) {
                                                if (isAttached) {
                                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                }
                                                Text(
                                                    text = if (isAttached) stringResource(R.string.lab_attached) else stringResource(R.string.lab_attach),
                                                    maxLines = 1,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    val caBg = if (caExists) EmeraldSuccessContainer else AmberWarningContainer
                    val caFg = if (caExists) EmeraldSuccess else AmberWarning
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = caBg
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PulseStatusDot(active = caExists, color = caFg)
                            Text(
                                text = stringResource(if (caExists) R.string.lab_ca_present else R.string.lab_ca_missing),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = caFg
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedTextField(
                            value = proxyHost,
                            onValueChange = { proxyHost = it.trim() },
                            label = { Text(stringResource(R.string.lab_proxy_host)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1.6f)
                        )
                        OutlinedTextField(
                            value = proxyPort,
                            onValueChange = { proxyPort = it.filter(Char::isDigit).take(5) },
                            label = { Text(stringResource(R.string.lab_proxy_port)) },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        )
                    }

                    val endpoint = "$proxyHost:${proxyPort.ifBlank { "8080" }}"
                    val adbCmd = "adb shell settings put global http_proxy $endpoint"
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = ConsoleBackground,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = endpoint,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = ConsoleText
                            )
                            Text(
                                text = adbCmd,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = ConsoleText.copy(alpha = 0.78f)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { copyText("Proxy", endpoint) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text(stringResource(R.string.lab_copy), maxLines = 1)
                        }
                        Button(
                            onClick = { copyText("ADB Proxy", adbCmd) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) {
                            Text("ADB", fontFamily = JetBrainsMonoFontFamily, fontWeight = FontWeight.Bold)
                        }
                    }

                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.lab_proxy_guide),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            GroupedDivider()
                            ProxyChecklistRow("mitmproxy", "mitmweb --listen-port ${proxyPort.ifBlank { "8080" }}")
                            ProxyChecklistRow("Charles", "Proxy → SSL Proxying Settings → *:${proxyPort.ifBlank { "8080" }}")
                            ProxyChecklistRow("Burp Suite", "Proxy → Listeners → Bind $endpoint")
                        }
                    }
                }

                copiedMessage?.let { label ->
                    Text(
                        text = "$label ✓",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = EmeraldSuccess,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }
        }
    }
}

@Composable
private fun ProxyChecklistRow(tool: String, command: String) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = tool,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = command,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = JetBrainsMonoFontFamily,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
