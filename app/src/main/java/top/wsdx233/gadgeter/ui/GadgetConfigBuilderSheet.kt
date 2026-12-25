package top.wsdx233.gadgeter.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ConfigValidator
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GadgetConfigBuilderSheet(
    currentConfigJson: String,
    soName: String,
    attachedScriptName: String?,
    attachedScriptSizeBytes: Long,
    onPickScript: () -> Unit,
    onClearScript: () -> Unit,
    onScriptSaved: (name: String, sizeBytes: Long) -> Unit = { _, _ -> },
    onApply: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val libInfo = remember(soName) { ConfigValidator.normalizeLibraryName(soName) }

    val initialInteraction = remember(currentConfigJson) {
        try {
            JSONObject(currentConfigJson.trim()).optJSONObject("interaction")
        } catch (_: Exception) {
            null
        }
    }

    var mode by remember {
        val rawType = initialInteraction?.optString("type").orEmpty()
        mutableStateOf(if (rawType in listOf("listen", "connect", "script")) rawType else "listen")
    }
    var address by remember {
        mutableStateOf(initialInteraction?.optString("address")?.ifBlank { "127.0.0.1" } ?: "127.0.0.1")
    }
    var portText by remember {
        val p = initialInteraction?.optInt("port", 27042) ?: 27042
        mutableStateOf(if (p in 1..65535) p.toString() else "27042")
    }
    var onLoad by remember {
        val raw = initialInteraction?.optString("on_load").orEmpty()
        mutableStateOf(if (raw == "wait" || raw == "resume") raw else "resume")
    }
    var onPortConflict by remember {
        val raw = initialInteraction?.optString("on_port_conflict").orEmpty()
        mutableStateOf(if (raw == "pick-next" || raw == "fail") raw else "fail")
    }
    var onChange by remember {
        val raw = initialInteraction?.optString("on_change").orEmpty()
        mutableStateOf(if (raw == "reload" || raw == "ignore") raw else "ignore")
    }
    var useBundledScript by remember {
        val existingPath = initialInteraction?.optString("path").orEmpty().trim()
        mutableStateOf(!existingPath.startsWith("/"))
    }
    var deviceScriptPath by remember {
        val existingPath = initialInteraction?.optString("path").orEmpty().trim()
        mutableStateOf(if (existingPath.startsWith("/")) existingPath else "/data/local/tmp/script.js")
    }
    var errorText by remember { mutableStateOf<String?>(null) }
    var showScriptStudio by remember { mutableStateOf(false) }

    val invalidPortMsg = stringResource(R.string.config_invalid_port_error)
    val missingScriptMsg = stringResource(R.string.config_script_missing_error)

    val previewJson = remember(
        mode, address, portText, onLoad, onPortConflict, onChange,
        useBundledScript, deviceScriptPath, libInfo.scriptFileName
    ) {
        val interaction = JSONObject()
        interaction.put("type", mode)
        when (mode) {
            "listen" -> {
                interaction.put("address", address.trim().ifBlank { "127.0.0.1" })
                interaction.put("port", portText.toIntOrNull()?.coerceIn(1, 65535) ?: 27042)
                if (onPortConflict != "fail") {
                    interaction.put("on_port_conflict", onPortConflict)
                }
                interaction.put("on_load", onLoad)
            }
            "connect" -> {
                interaction.put("address", address.trim().ifBlank { "127.0.0.1" })
                interaction.put("port", portText.toIntOrNull()?.coerceIn(1, 65535) ?: 27042)
            }
            "script" -> {
                val resolvedPath = if (useBundledScript) {
                    libInfo.scriptFileName
                } else {
                    deviceScriptPath.trim().ifBlank { "/data/local/tmp/script.js" }
                }
                interaction.put("path", resolvedPath)
                if (onChange != "ignore") {
                    interaction.put("on_change", onChange)
                }
            }
        }
        JSONObject().put("interaction", interaction).toString(2)
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.config_builder_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = stringResource(R.string.config_builder_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("config_builder_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Mode selector: listen / connect / script
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BuilderOptionChip(
                    label = stringResource(R.string.config_mode_listen),
                    selected = mode == "listen",
                    onClick = {
                        mode = "listen"
                        errorText = null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("builder_mode_listen")
                )
                BuilderOptionChip(
                    label = stringResource(R.string.config_mode_connect),
                    selected = mode == "connect",
                    onClick = {
                        mode = "connect"
                        errorText = null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("builder_mode_connect")
                )
                BuilderOptionChip(
                    label = stringResource(R.string.config_mode_script),
                    selected = mode == "script",
                    onClick = {
                        mode = "script"
                        errorText = null
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("builder_mode_script")
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Listen / Connect options
            AnimatedVisibility(visible = mode == "listen" || mode == "connect") {
                GroupedCard {
                    Column(modifier = Modifier.padding(14.dp)) {
                        OutlinedTextField(
                            value = address,
                            onValueChange = { address = it },
                            label = { Text(stringResource(R.string.config_address)) },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 14.sp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("builder_address_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors
                        )

                        Spacer(modifier = Modifier.height(8.dp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BuilderOptionChip(
                                label = "127.0.0.1",
                                selected = address.trim() == "127.0.0.1",
                                onClick = { address = "127.0.0.1" },
                                modifier = Modifier.weight(1f)
                            )
                            BuilderOptionChip(
                                label = "0.0.0.0",
                                selected = address.trim() == "0.0.0.0",
                                onClick = { address = "0.0.0.0" },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = portText,
                            onValueChange = { input ->
                                if (input.all { it.isDigit() } && input.length <= 5) {
                                    portText = input
                                    errorText = null
                                }
                            },
                            label = { Text(stringResource(R.string.config_port)) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 14.sp
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("builder_port_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors
                        )

                        if (mode == "listen") {
                            GroupedDivider(modifier = Modifier.padding(vertical = 12.dp))

                            Text(
                                text = stringResource(R.string.config_on_load),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BuilderOptionChip(
                                    label = "resume",
                                    selected = onLoad == "resume",
                                    onClick = { onLoad = "resume" },
                                    modifier = Modifier.weight(1f)
                                )
                                BuilderOptionChip(
                                    label = "wait",
                                    selected = onLoad == "wait",
                                    onClick = { onLoad = "wait" },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))

                            Text(
                                text = stringResource(R.string.config_port_conflict),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BuilderOptionChip(
                                    label = "fail",
                                    selected = onPortConflict == "fail",
                                    onClick = { onPortConflict = "fail" },
                                    modifier = Modifier.weight(1f)
                                )
                                BuilderOptionChip(
                                    label = "pick-next",
                                    selected = onPortConflict == "pick-next",
                                    onClick = { onPortConflict = "pick-next" },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Script mode options
            AnimatedVisibility(visible = mode == "script") {
                GroupedCard {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = stringResource(R.string.config_script_source),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BuilderOptionChip(
                                label = stringResource(R.string.config_script_bundled),
                                selected = useBundledScript,
                                onClick = {
                                    useBundledScript = true
                                    errorText = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                            BuilderOptionChip(
                                label = stringResource(R.string.config_script_device_path),
                                selected = !useBundledScript,
                                onClick = {
                                    useBundledScript = false
                                    errorText = null
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        if (useBundledScript) {
                            if (!attachedScriptName.isNullOrBlank()) {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = attachedScriptName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = formatScriptSize(attachedScriptSizeBytes),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(
                                            onClick = onClearScript,
                                            modifier = Modifier.testTag("builder_remove_script_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Delete,
                                                contentDescription = stringResource(R.string.config_remove_script),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        errorText = null
                                        onPickScript()
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("builder_pick_script_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(
                                            if (attachedScriptName.isNullOrBlank()) R.string.config_attach_js
                                            else R.string.config_replace_js
                                        ),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1
                                    )
                                }

                                Button(
                                    onClick = {
                                        errorText = null
                                        showScriptStudio = true
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("builder_open_studio_button"),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.script_studio_open),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.config_script_dest_hint, libInfo.scriptFileName),
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            OutlinedTextField(
                                value = deviceScriptPath,
                                onValueChange = {
                                    deviceScriptPath = it
                                    errorText = null
                                },
                                label = { Text(stringResource(R.string.config_script_path_label)) },
                                singleLine = true,
                                textStyle = TextStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 13.sp
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("builder_script_path_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = fieldColors
                            )
                        }

                        GroupedDivider(modifier = Modifier.padding(vertical = 12.dp))

                        Text(
                            text = stringResource(R.string.config_on_change),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BuilderOptionChip(
                                label = "ignore",
                                selected = onChange == "ignore",
                                onClick = { onChange = "ignore" },
                                modifier = Modifier.weight(1f)
                            )
                            BuilderOptionChip(
                                label = "reload",
                                selected = onChange == "reload",
                                onClick = { onChange = "reload" },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live JSON preview
            Text(
                text = stringResource(R.string.config_preview),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Text(
                    text = previewJson,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(12.dp)
                )
            }

            if (errorText != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = errorText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    if (mode == "listen" || mode == "connect") {
                        val port = portText.toIntOrNull()
                        if (port == null || port !in 1..65535) {
                            errorText = invalidPortMsg
                            return@Button
                        }
                    } else if (mode == "script") {
                        if (useBundledScript && attachedScriptName.isNullOrBlank()) {
                            errorText = missingScriptMsg
                            return@Button
                        }
                        if (!useBundledScript && deviceScriptPath.isBlank()) {
                            errorText = missingScriptMsg
                            return@Button
                        }
                    }
                    onApply(previewJson)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("builder_apply_config_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.config_apply),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }

    if (showScriptStudio) {
        ScriptStudioSheet(
            onSaveAndAttach = { fileName, sizeBytes ->
                showScriptStudio = false
                useBundledScript = true
                onScriptSaved(fileName, sizeBytes)
            },
            onDismiss = { showScriptStudio = false }
        )
    }
}

@Composable
private fun BuilderOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatScriptSize(bytes: Long): String {
    return when {
        bytes < 1024L -> "$bytes B"
        else -> String.format("%.1f KB", bytes / 1024f)
    }
}
