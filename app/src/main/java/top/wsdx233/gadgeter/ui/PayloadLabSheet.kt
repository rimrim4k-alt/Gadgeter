package top.wsdx233.gadgeter.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ElfValidator
import top.wsdx233.gadgeter.patcher.PayloadLabEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SectionHeader
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PayloadLabSheet(
    initialConfig: PayloadLabEngine.PayloadLabConfig,
    onDismiss: () -> Unit,
    onSave: (PayloadLabEngine.PayloadLabConfig) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val baseDir = remember { File(context.filesDir, "payload_lab").apply { mkdirs() } }

    var selectedTab by remember { mutableIntStateOf(0) } // 0=SO, 1=DEX, 2=Overlay
    var extraSos by remember { mutableStateOf(initialConfig.extraSos) }
    var extraDexes by remember { mutableStateOf(initialConfig.extraDexes) }
    var overlays by remember { mutableStateOf(initialConfig.overlays) }
    var loadOrderMode by remember { mutableStateOf(initialConfig.loadOrderMode) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var editingDexHook by remember { mutableStateOf<PayloadLabEngine.ExtraDexEntry?>(null) }
    var pendingOverlayUri by remember { mutableStateOf<Pair<Uri, String>?>(null) }
    var showAddDeleteRuleDialog by remember { mutableStateOf(false) }

    val currentConfig = remember(extraSos, extraDexes, overlays, loadOrderMode) {
        PayloadLabEngine.PayloadLabConfig(
            extraSos = extraSos,
            extraDexes = extraDexes,
            overlays = overlays,
            loadOrderMode = loadOrderMode
        )
    }

    val invalidSoMsg = stringResource(R.string.payload_lab_invalid_so)
    val invalidDexMsg = stringResource(R.string.payload_lab_invalid_dex)
    val invalidPathMsg = stringResource(R.string.payload_lab_invalid_path)

    fun resolveDisplayName(uri: Uri, fallback: String): String {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: fallback
    }

    val pickSoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            errorMessage = null
            statusMessage = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val id = UUID.randomUUID().toString().take(8)
                    val displayName = resolveDisplayName(uri, "libcustom.so")
                    val soDir = File(baseDir, "so").apply { mkdirs() }
                    val dest = File(soDir, "${id}_$displayName")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Empty stream")
                    val info = ElfValidator.inspect(dest)
                    val abi = info.detectedAbi
                    if (!info.isValidElf || abi == null) {
                        dest.delete()
                        null
                    } else {
                        PayloadLabEngine.ExtraSoEntry(
                            id = id,
                            fileName = displayName,
                            abi = abi,
                            storedPath = dest.absolutePath,
                            autoLoad = true,
                            safeWrapper = true,
                            is16KbAligned = info.is16KbAligned
                        )
                    }
                }.getOrNull()
            }
            if (result != null) {
                extraSos = extraSos + result
                statusMessage = "${result.fileName} (${result.abi})"
            } else {
                errorMessage = invalidSoMsg
            }
        }
    }

    val pickDexLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            errorMessage = null
            statusMessage = null
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val id = UUID.randomUUID().toString().take(8)
                    val displayName = resolveDisplayName(uri, "extra.dex")
                    val dexDir = File(baseDir, "dex").apply { mkdirs() }
                    val dest = File(dexDir, "${id}_$displayName")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    } ?: error("Empty stream")
                    val check = PayloadLabEngine.inspectDexFile(dest)
                    if (!check.isValid) {
                        dest.delete()
                        null
                    } else {
                        PayloadLabEngine.ExtraDexEntry(
                            id = id,
                            fileName = displayName,
                            storedPath = dest.absolutePath,
                            enabled = true,
                            classCount = check.classCount
                        )
                    }
                }.getOrNull()
            }
            if (result != null) {
                extraDexes = extraDexes + result
                statusMessage = "${result.fileName} (${result.classCount} classes)"
            } else {
                errorMessage = invalidDexMsg
            }
        }
    }

    val pickOverlayFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        val name = resolveDisplayName(uri, "custom.bin")
        pendingOverlayUri = uri to name
    }

    val pickOverlayZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            errorMessage = null
            statusMessage = null
            val res = withContext(Dispatchers.IO) {
                val tmpZip = File(baseDir, "tmp_overlay.zip")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tmpZip.outputStream().use { out -> input.copyTo(out) }
                    } ?: return@withContext emptyList<PayloadLabEngine.OverlayEntry>() to 0
                    val ovDir = File(baseDir, "overlays").apply { mkdirs() }
                    PayloadLabEngine.importOverlayZip(tmpZip, ovDir) {
                        UUID.randomUUID().toString().take(8)
                    }
                } finally {
                    tmpZip.delete()
                }
            }
            if (res.first.isNotEmpty()) {
                overlays = overlays + res.first
                statusMessage = "+${res.first.size} file(s)" + if (res.second > 0) " (${res.second} skipped)" else ""
            } else {
                errorMessage = invalidPathMsg
            }
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(10.dp).size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.payload_lab_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.payload_lab_subtitle),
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

            // Segmented section selector
            val tabLabels = listOf(
                stringResource(R.string.payload_lab_tab_so) + " (${extraSos.size})",
                stringResource(R.string.payload_lab_tab_dex) + " (${extraDexes.size})",
                stringResource(R.string.payload_lab_tab_overlay) + " (${overlays.size})"
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    tabLabels.forEachIndexed { idx, label ->
                        val active = selectedTab == idx
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clickable { selectedTab = idx }
                                .testTag("payload_lab_tab_$idx"),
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

            if (errorMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer
                ) {
                    Text(
                        text = errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.fillMaxWidth().padding(10.dp)
                    )
                }
            } else if (statusMessage != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Text(
                        text = statusMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().padding(10.dp)
                    )
                }
            }

            when (selectedTab) {
                0 -> {
                    // Multi-.so Native Library Injector
                    OutlinedButton(
                        onClick = { pickSoLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("payload_lab_add_so_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.payload_lab_add_so),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    GroupedCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable {
                                    loadOrderMode = if (loadOrderMode == PayloadLabEngine.LoadOrderMode.GADGET_FIRST) {
                                        PayloadLabEngine.LoadOrderMode.CUSTOM_SO_FIRST
                                    } else {
                                        PayloadLabEngine.LoadOrderMode.GADGET_FIRST
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = stringResource(R.string.payload_lab_load_order_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (loadOrderMode == PayloadLabEngine.LoadOrderMode.CUSTOM_SO_FIRST) {
                                        stringResource(R.string.payload_lab_order_custom_first)
                                    } else {
                                        stringResource(R.string.payload_lab_order_gadget_first)
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = loadOrderMode == PayloadLabEngine.LoadOrderMode.CUSTOM_SO_FIRST,
                                onCheckedChange = { customFirst ->
                                    loadOrderMode = if (customFirst) PayloadLabEngine.LoadOrderMode.CUSTOM_SO_FIRST
                                    else PayloadLabEngine.LoadOrderMode.GADGET_FIRST
                                },
                                colors = switchColors
                            )
                        }
                    }

                    if (extraSos.isEmpty()) {
                        GroupedCard {
                            Text(
                                text = stringResource(R.string.payload_lab_empty_so),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            )
                        }
                    } else {
                        GroupedCard {
                            Column {
                                extraSos.forEachIndexed { idx, so ->
                                    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${idx + 1}. ${so.fileName}",
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Spacer(modifier = Modifier.padding(top = 2.dp))
                                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    BadgePill(text = so.abi, filled = false)
                                                    BadgePill(
                                                        text = if (so.is16KbAligned) "16KB OK" else "4KB",
                                                        filled = so.is16KbAligned
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (idx > 0) {
                                                        val copy = extraSos.toMutableList()
                                                        val tmp = copy[idx - 1]
                                                        copy[idx - 1] = copy[idx]
                                                        copy[idx] = tmp
                                                        extraSos = copy
                                                    }
                                                },
                                                enabled = idx > 0
                                            ) {
                                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.payload_lab_move_up), modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(
                                                onClick = {
                                                    if (idx < extraSos.lastIndex) {
                                                        val copy = extraSos.toMutableList()
                                                        val tmp = copy[idx + 1]
                                                        copy[idx + 1] = copy[idx]
                                                        copy[idx] = tmp
                                                        extraSos = copy
                                                    }
                                                },
                                                enabled = idx < extraSos.lastIndex
                                            ) {
                                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.payload_lab_move_down), modifier = Modifier.size(18.dp))
                                            }
                                            IconButton(
                                                onClick = {
                                                    runCatching { File(so.storedPath).delete() }
                                                    extraSos = extraSos.filterNot { it.id == so.id }
                                                }
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.keystore_remove), modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = stringResource(R.string.payload_lab_auto_load),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Switch(
                                                checked = so.autoLoad,
                                                onCheckedChange = { on ->
                                                    extraSos = extraSos.map { if (it.id == so.id) it.copy(autoLoad = on) else it }
                                                },
                                                colors = switchColors
                                            )
                                        }
                                    }
                                    if (idx < extraSos.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }

                1 -> {
                    // Extra classesN.dex Side-Loader
                    OutlinedButton(
                        onClick = { pickDexLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("payload_lab_add_dex_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.payload_lab_add_dex),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    if (extraDexes.isEmpty()) {
                        GroupedCard {
                            Text(
                                text = stringResource(R.string.payload_lab_empty_dex),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            )
                        }
                    } else {
                        GroupedCard {
                            Column {
                                extraDexes.forEachIndexed { idx, dex ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                            Text(
                                                text = dex.fileName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${dex.classCount} classes" + if (dex.startupClassName.isNotBlank()) " · ${dex.startupClassName}" else "",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { editingDexHook = dex }) {
                                            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.payload_lab_dex_hook_title), modifier = Modifier.size(18.dp))
                                        }
                                        Switch(
                                            checked = dex.enabled,
                                            onCheckedChange = { on ->
                                                extraDexes = extraDexes.map { if (it.id == dex.id) it.copy(enabled = on) else it }
                                            },
                                            colors = switchColors
                                        )
                                        IconButton(
                                            onClick = {
                                                runCatching { File(dex.storedPath).delete() }
                                                extraDexes = extraDexes.filterNot { it.id == dex.id }
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.keystore_remove), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (idx < extraDexes.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }

                else -> {
                    // assets/ & res/raw/ Overlay Injector
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { pickOverlayFileLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("payload_lab_add_overlay_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.payload_lab_add_file),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = { pickOverlayZipLauncher.launch(arrayOf("application/zip", "*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("payload_lab_import_zip_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Text(
                                text = stringResource(R.string.payload_lab_import_zip),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showAddDeleteRuleDialog = true },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.payload_lab_add_delete_rule),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    if (overlays.isEmpty()) {
                        GroupedCard {
                            Text(
                                text = stringResource(R.string.payload_lab_empty_overlay),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(14.dp)
                            )
                        }
                    } else {
                        GroupedCard {
                            Column {
                                overlays.forEachIndexed { idx, ov ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        BadgePill(
                                            text = if (ov.action == PayloadLabEngine.OverlayAction.DELETE) "DEL" else "ADD",
                                            filled = ov.action == PayloadLabEngine.OverlayAction.ADD_OR_REPLACE
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = ov.targetPath,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(
                                            onClick = {
                                                if (ov.storedPath.isNotBlank()) runCatching { File(ov.storedPath).delete() }
                                                overlays = overlays.filterNot { it.id == ov.id }
                                            }
                                        ) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.keystore_remove), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (idx < overlays.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }
            }

            SectionHeader(text = stringResource(R.string.payload_lab_hint_paths))

            Button(
                onClick = { onSave(currentConfig) },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("payload_lab_save_button"),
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

    // Dialog: configure optional startup hook for extra DEX
    editingDexHook?.let { entry ->
        var cls by remember(entry.id) { mutableStateOf(entry.startupClassName) }
        var method by remember(entry.id) { mutableStateOf(entry.startupMethodName.ifBlank { "init()V" }) }
        AlertDialog(
            onDismissRequest = { editingDexHook = null },
            title = { Text(stringResource(R.string.payload_lab_dex_hook_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = cls,
                        onValueChange = { cls = it },
                        label = { Text(stringResource(R.string.payload_lab_dex_hook_class)) },
                        placeholder = { Text("com.helper.Bootstrap") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = method,
                        onValueChange = { method = it },
                        label = { Text(stringResource(R.string.payload_lab_dex_hook_method)) },
                        placeholder = { Text("init()V") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        extraDexes = extraDexes.map {
                            if (it.id == entry.id) it.copy(startupClassName = cls.trim(), startupMethodName = method.trim())
                            else it
                        }
                        editingDexHook = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.config_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { editingDexHook = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    // Dialog: pick target path inside assets/ or res/raw/ for imported overlay file
    pendingOverlayUri?.let { (uri, displayName) ->
        var targetPath by remember(uri) { mutableStateOf("assets/$displayName") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { pendingOverlayUri = null },
            title = { Text(stringResource(R.string.payload_lab_target_path_label)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetPath,
                        onValueChange = { targetPath = it; err = null },
                        placeholder = { Text("assets/config.json") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) {
                        Text(err.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val safe = PayloadLabEngine.normalizeOverlayPath(targetPath)
                        if (safe == null) {
                            err = invalidPathMsg
                        } else {
                            scope.launch {
                                val entry = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val id = UUID.randomUUID().toString().take(8)
                                        val ovDir = File(baseDir, "overlays").apply { mkdirs() }
                                        val dest = File(ovDir, "${id}_${safe.substringAfterLast('/')}")
                                        context.contentResolver.openInputStream(uri)?.use { input ->
                                            dest.outputStream().use { out -> input.copyTo(out) }
                                        } ?: error("Empty stream")
                                        PayloadLabEngine.OverlayEntry(
                                            id = id,
                                            targetPath = safe,
                                            storedPath = dest.absolutePath,
                                            action = PayloadLabEngine.OverlayAction.ADD_OR_REPLACE
                                        )
                                    }.getOrNull()
                                }
                                if (entry != null) {
                                    overlays = overlays + entry
                                    statusMessage = "ADD ${entry.targetPath}"
                                }
                                pendingOverlayUri = null
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.config_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingOverlayUri = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    // Dialog: add DELETE overlay rule
    if (showAddDeleteRuleDialog) {
        var targetPath by remember { mutableStateOf("assets/") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showAddDeleteRuleDialog = false },
            title = { Text(stringResource(R.string.payload_lab_add_delete_rule)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = targetPath,
                        onValueChange = { targetPath = it; err = null },
                        placeholder = { Text("assets/old_config.json") },
                        singleLine = true,
                        textStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 12.sp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) {
                        Text(err.orEmpty(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val safe = PayloadLabEngine.normalizeOverlayPath(targetPath)
                        if (safe == null) {
                            err = invalidPathMsg
                        } else {
                            overlays = overlays + PayloadLabEngine.OverlayEntry(
                                id = UUID.randomUUID().toString().take(8),
                                targetPath = safe,
                                action = PayloadLabEngine.OverlayAction.DELETE
                            )
                            showAddDeleteRuleDialog = false
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text(stringResource(R.string.config_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showAddDeleteRuleDialog = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun BadgePill(text: String, filled: Boolean) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = if (filled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        border = if (filled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = if (filled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}
