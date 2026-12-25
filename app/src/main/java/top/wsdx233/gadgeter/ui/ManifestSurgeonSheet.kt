package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine
import top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.DeepLinkRewrite
import top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine.TriStateFlag
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SectionHeader
import top.wsdx233.gadgeter.ui.components.WrapFlowRow
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManifestSurgeonSheet(
    initialConfig: ManifestSurgeonEngine.SurgeonConfig,
    onDismiss: () -> Unit,
    onSave: (ManifestSurgeonEngine.SurgeonConfig) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) } // 0=Flags/SDK, 1=Permissions, 2=Components

    var allowBackup by remember { mutableStateOf(initialConfig.allowBackup) }
    var cleartext by remember { mutableStateOf(initialConfig.usesCleartextTraffic) }
    var debuggable by remember { mutableStateOf(initialConfig.debuggable) }
    var minSdkText by remember { mutableStateOf(initialConfig.overrideMinSdk?.toString().orEmpty()) }
    var targetSdkText by remember { mutableStateOf(initialConfig.overrideTargetSdk?.toString().orEmpty()) }

    var removedPerms by remember { mutableStateOf(initialConfig.removedPermissions) }
    var addedPerms by remember { mutableStateOf(initialConfig.addedPermissions) }
    var customPermInput by remember { mutableStateOf("") }

    var exportAllActivities by remember { mutableStateOf(initialConfig.exportAllActivities) }
    var exportedOverrides by remember { mutableStateOf(initialConfig.exportedOverrides) }
    var componentInput by remember { mutableStateOf("") }
    var componentExportValue by remember { mutableStateOf(true) }

    var schemeRewrites by remember { mutableStateOf(initialConfig.deepLinkRewrites) }
    var fromSchemeInput by remember { mutableStateOf("") }
    var toSchemeInput by remember { mutableStateOf("") }

    val quickPermissions = remember {
        listOf(
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.READ_PHONE_STATE"
        )
    }

    val currentConfig = remember(
        allowBackup, cleartext, debuggable, minSdkText, targetSdkText,
        removedPerms, addedPerms, exportedOverrides, exportAllActivities, schemeRewrites
    ) {
        ManifestSurgeonEngine.SurgeonConfig(
            allowBackup = allowBackup,
            usesCleartextTraffic = cleartext,
            debuggable = debuggable,
            overrideMinSdk = minSdkText.toIntOrNull()?.takeIf { it in 1..40 },
            overrideTargetSdk = targetSdkText.toIntOrNull()?.takeIf { it in 1..40 },
            removedPermissions = removedPerms,
            addedPermissions = addedPerms,
            exportedOverrides = exportedOverrides,
            exportAllActivities = exportAllActivities,
            deepLinkRewrites = schemeRewrites
        )
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline
    )

    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        checkedTrackColor = MaterialTheme.colorScheme.primary,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
        uncheckedTrackColor = MaterialTheme.colorScheme.outline
    )

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(10.dp).size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.manifest_surgeon_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.manifest_surgeon_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (currentConfig.activeCount() > 0) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (currentConfig.activeCount() > 0) null
                    else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = "${currentConfig.activeCount()}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (currentConfig.activeCount() > 0) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Segmented Tabs
            val tabs = listOf(
                stringResource(R.string.manifest_surgeon_tab_flags),
                stringResource(R.string.manifest_surgeon_tab_perms),
                stringResource(R.string.manifest_surgeon_tab_components)
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    tabs.forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable { selectedTab = idx }
                                .testTag("manifest_surgeon_tab_$idx"),
                            shape = RoundedCornerShape(9.dp),
                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    GroupedCard {
                        Column {
                            TriStateRow(
                                title = "android:allowBackup",
                                value = allowBackup,
                                onSelect = { allowBackup = it }
                            )
                            GroupedDivider()
                            TriStateRow(
                                title = "android:usesCleartextTraffic",
                                value = cleartext,
                                onSelect = { cleartext = it }
                            )
                            GroupedDivider()
                            TriStateRow(
                                title = "android:debuggable",
                                value = debuggable,
                                onSelect = { debuggable = it }
                            )
                        }
                    }

                    SectionHeader(text = stringResource(R.string.manifest_surgeon_sdk_section))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minSdkText,
                            onValueChange = { minSdkText = it.filter(Char::isDigit).take(2) },
                            label = { Text("minSdkVersion") },
                            placeholder = { Text("24") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f).testTag("surgeon_min_sdk_input")
                        )
                        OutlinedTextField(
                            value = targetSdkText,
                            onValueChange = { targetSdkText = it.filter(Char::isDigit).take(2) },
                            label = { Text("targetSdkVersion") },
                            placeholder = { Text("35") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                            shape = RoundedCornerShape(12.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f).testTag("surgeon_target_sdk_input")
                        )
                    }
                }

                1 -> {
                    SectionHeader(text = stringResource(R.string.manifest_surgeon_quick_remove))
                    WrapFlowRow(
                        horizontalSpacing = 6.dp,
                        verticalSpacing = 6.dp
                    ) {
                        quickPermissions.forEach { perm ->
                            val short = perm.substringAfterLast('.')
                            val isRemoved = perm in removedPerms
                            Surface(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clickable {
                                        removedPerms = if (isRemoved) removedPerms - perm else removedPerms + perm
                                        addedPerms = addedPerms - perm
                                    },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isRemoved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (isRemoved) "− $short" else short,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isRemoved) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = customPermInput,
                        onValueChange = { customPermInput = it },
                        label = { Text(stringResource(R.string.manifest_surgeon_perm_input)) },
                        placeholder = { Text("android.permission.CAMERA") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                        shape = RoundedCornerShape(12.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth().testTag("surgeon_perm_input")
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val p = customPermInput.trim()
                                if (p.isNotEmpty()) {
                                    removedPerms = removedPerms + p
                                    addedPerms = addedPerms - p
                                    customPermInput = ""
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(stringResource(R.string.manifest_surgeon_remove_perm), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val p = customPermInput.trim()
                                if (p.isNotEmpty()) {
                                    addedPerms = addedPerms + p
                                    removedPerms = removedPerms - p
                                    customPermInput = ""
                                }
                            },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(stringResource(R.string.manifest_surgeon_add_perm), maxLines = 1)
                        }
                    }

                    if (removedPerms.isNotEmpty() || addedPerms.isNotEmpty()) {
                        GroupedCard {
                            Column {
                                val entries = removedPerms.map { "REM" to it } + addedPerms.map { "ADD" to it }
                                entries.forEachIndexed { idx, (badge, perm) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (badge == "REM") MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary
                                        ) {
                                            Text(
                                                text = badge,
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = if (badge == "REM") MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = perm,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        IconButton(
                                            onClick = {
                                                if (badge == "REM") removedPerms = removedPerms - perm
                                                else addedPerms = addedPerms - perm
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.keystore_remove), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (idx < entries.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }

                else -> {
                    GroupedCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .clickable { exportAllActivities = !exportAllActivities }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = stringResource(R.string.manifest_surgeon_export_all_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = stringResource(R.string.manifest_surgeon_export_all_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = exportAllActivities,
                                onCheckedChange = { exportAllActivities = it },
                                modifier = Modifier.testTag("surgeon_export_all_switch"),
                                colors = switchColors
                            )
                        }
                    }

                    SectionHeader(text = stringResource(R.string.manifest_surgeon_component_section))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = componentInput,
                            onValueChange = { componentInput = it },
                            placeholder = { Text(".SecretActivity") },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = { componentExportValue = !componentExportValue },
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (componentExportValue) "TRUE" else "FALSE", fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp)
                        }
                        IconButton(
                            onClick = {
                                val c = componentInput.trim()
                                if (c.isNotEmpty()) {
                                    exportedOverrides = exportedOverrides + (c to componentExportValue)
                                    componentInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.manifest_surgeon_add_perm))
                        }
                    }

                    if (exportedOverrides.isNotEmpty()) {
                        GroupedCard {
                            Column {
                                exportedOverrides.entries.forEachIndexed { idx, (comp, expVal) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = comp,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = if (expVal) "exported=true" else "exported=false",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                        IconButton(onClick = { exportedOverrides = exportedOverrides - comp }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.keystore_remove), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (idx < exportedOverrides.size - 1) GroupedDivider()
                                }
                            }
                        }
                    }

                    SectionHeader(text = stringResource(R.string.manifest_surgeon_scheme_section))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = fromSchemeInput,
                            onValueChange = { fromSchemeInput = it.filter { ch -> ch != ':' && ch != '/' } },
                            placeholder = { Text("myapp") },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        Text("→", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = toSchemeInput,
                            onValueChange = { toSchemeInput = it.filter { ch -> ch != ':' && ch != '/' } },
                            placeholder = { Text("myappclone") },
                            singleLine = true,
                            textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                            shape = RoundedCornerShape(10.dp),
                            colors = fieldColors,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                val f = fromSchemeInput.trim()
                                val t = toSchemeInput.trim()
                                if (f.isNotEmpty() && t.isNotEmpty()) {
                                    schemeRewrites = schemeRewrites + DeepLinkRewrite(f, t)
                                    fromSchemeInput = ""
                                    toSchemeInput = ""
                                }
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.manifest_surgeon_add_perm))
                        }
                    }

                    if (schemeRewrites.isNotEmpty()) {
                        GroupedCard {
                            Column {
                                schemeRewrites.forEachIndexed { idx, rw ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${rw.fromScheme}:// → ${rw.toScheme}://",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = { schemeRewrites = schemeRewrites.filterIndexed { i, _ -> i != idx } }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.keystore_remove), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (idx < schemeRewrites.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = { onSave(currentConfig) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("manifest_surgeon_save_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Text(text = stringResource(R.string.config_apply), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun TriStateRow(
    title: String,
    value: TriStateFlag,
    onSelect: (TriStateFlag) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(
                TriStateFlag.UNCHANGED to stringResource(R.string.manifest_surgeon_keep),
                TriStateFlag.FORCE_TRUE to "TRUE",
                TriStateFlag.FORCE_FALSE to "FALSE"
            ).forEach { (flag, label) ->
                val selected = value == flag
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clickable { onSelect(flag) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = if (flag == TriStateFlag.UNCHANGED) null else JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
