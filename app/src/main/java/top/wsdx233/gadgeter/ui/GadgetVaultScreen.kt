package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.gadget.GadgetDownloader
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GadgetVaultScreen(
    onBack: () -> Unit,
    showBackButton: Boolean = true
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var items by remember { mutableStateOf<List<GadgetDownloader.CachedGadget>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var selectedAbiFilter by remember { mutableStateOf("all") }
    var showClearConfirm by remember { mutableStateOf(false) }
    var copiedPath by remember { mutableStateOf<String?>(null) }

    val itemDeletedFormat = stringResource(R.string.vault_item_deleted)
    val clearedFormat = stringResource(R.string.vault_cleared)
    val shaCopiedMsg = stringResource(R.string.vault_sha_copied)
    val soImportedFormat = stringResource(R.string.vault_so_imported)
    val zipExportedFormat = stringResource(R.string.vault_zip_exported)
    val zipImportedFormat = stringResource(R.string.vault_zip_imported)

    suspend fun reloadVault() {
        isLoading = true
        items = withContext(Dispatchers.IO) {
            GadgetDownloader.listCachedGadgets(context)
        }
        isLoading = false
    }

    val importSoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                    ?: uri.lastPathSegment?.substringAfterLast('/')
                    ?: "custom_lib.so"
                val result = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.let { stream ->
                        GadgetDownloader.importCustomSoToVault(context, displayName, stream)
                    } ?: Result.failure(IllegalStateException("Unable to read selected file"))
                }
                result.onSuccess { entry ->
                    reloadVault()
                    snackbarHostState.showSnackbar(String.format(soImportedFormat, entry.file.name, entry.androidAbi))
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Import failed")
                }
            }
        }
    }

    val exportZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.let { out ->
                            GadgetDownloader.exportVaultToZip(context, out)
                        } ?: throw IllegalStateException("Cannot open output stream")
                    }
                }
                res.onSuccess { count ->
                    snackbarHostState.showSnackbar(String.format(zipExportedFormat, count))
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Export failed")
                }
            }
        }
    }

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.let { input ->
                            GadgetDownloader.importVaultFromZip(context, input)
                        } ?: throw IllegalStateException("Cannot open ZIP stream")
                    }
                }
                res.onSuccess { (imported, skipped) ->
                    reloadVault()
                    snackbarHostState.showSnackbar(String.format(zipImportedFormat, imported, skipped))
                }.onFailure { err ->
                    snackbarHostState.showSnackbar(err.message ?: "Import failed")
                }
            }
        }
    }

    LaunchedEffect(Unit) { reloadVault() }

    val totalBytes = remember(items) { items.sumOf { it.sizeBytes } }
    val availableAbis = remember(items) {
        items.map { it.androidAbi }.distinct().sorted()
    }
    val filteredItems = remember(items, selectedAbiFilter) {
        if (selectedAbiFilter == "all") items else items.filter { it.androidAbi == selectedAbiFilter }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("vault_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.back),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.gadget_vault),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                actions = {
                    if (items.isNotEmpty()) {
                        IconButton(
                            onClick = { showClearConfirm = true },
                            modifier = Modifier.testTag("vault_clear_all_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = stringResource(R.string.vault_clear_all),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Hero banner image card
                item(key = "vault_banner") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(168.dp),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Image(
                                painter = painterResource(id = R.drawable.img_vault_banner_1797825095597),
                                contentDescription = stringResource(R.string.vault_banner_desc),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color(0xCC111317)
                                            )
                                        )
                                    )
                            )
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.vault_summary,
                                        items.size,
                                        formatVaultSize(totalBytes)
                                    ),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = stringResource(R.string.gadget_vault_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.82f)
                                )
                            }
                        }
                    }
                }

                // Offline actions bar: Import .so / Export ZIP / Import ZIP
                item(key = "vault_actions") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { importSoLauncher.launch(arrayOf("application/octet-stream", "*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("vault_import_so_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.vault_import_so),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        OutlinedButton(
                            onClick = { importZipLauncher.launch(arrayOf("application/zip", "*/*")) },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("vault_import_zip_button")
                        ) {
                            Text(
                                text = stringResource(R.string.vault_import_zip),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = { exportZipLauncher.launch("gadgeter_vault_backup.zip") },
                            enabled = items.isNotEmpty(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("vault_export_zip_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.vault_export_zip),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }

                // Filter chips row when multiple ABIs exist
                if (availableAbis.size > 1) {
                    item(key = "vault_filters") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VaultFilterChip(
                                label = stringResource(R.string.vault_filter_all),
                                selected = selectedAbiFilter == "all",
                                onClick = { selectedAbiFilter = "all" }
                            )
                            availableAbis.forEach { abi ->
                                VaultFilterChip(
                                    label = abi,
                                    selected = selectedAbiFilter == abi,
                                    onClick = { selectedAbiFilter = abi }
                                )
                            }
                        }
                    }
                }

                when {
                    isLoading -> {
                        item(key = "vault_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator(
                                    color = MaterialTheme.colorScheme.primary,
                                    strokeWidth = 2.5.dp
                                )
                            }
                        }
                    }
                    filteredItems.isEmpty() -> {
                        item(key = "vault_empty") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 18.dp, bottom = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                    modifier = Modifier.size(176.dp)
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.img_vault_empty_1797825095031),
                                        contentDescription = stringResource(R.string.vault_empty_img_desc),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Spacer(modifier = Modifier.height(16.dp))
                                Text(
                                    text = stringResource(R.string.vault_empty_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = stringResource(R.string.vault_empty_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 24.dp)
                                )
                            }
                        }
                    }
                    else -> {
                        items(filteredItems, key = { it.file.absolutePath }) { entry ->
                            val isCopied = copiedPath == entry.file.absolutePath
                            VaultGadgetCard(
                                entry = entry,
                                isCopied = isCopied,
                                onCopySha = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Gadget SHA-256", entry.sha256))
                                    copiedPath = entry.file.absolutePath
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar(shaCopiedMsg)
                                        delay(1800)
                                        if (copiedPath == entry.file.absolutePath) copiedPath = null
                                    }
                                },
                                onDelete = {
                                    coroutineScope.launch {
                                        val removed = withContext(Dispatchers.IO) {
                                            GadgetDownloader.deleteCachedGadget(entry.file)
                                        }
                                        if (removed) {
                                            items = items.filterNot { it.file.absolutePath == entry.file.absolutePath }
                                            if (selectedAbiFilter != "all" && items.none { it.androidAbi == selectedAbiFilter }) {
                                                selectedAbiFilter = "all"
                                            }
                                            snackbarHostState.showSnackbar(
                                                String.format(itemDeletedFormat, entry.file.name)
                                            )
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(
                    text = stringResource(R.string.vault_clear_confirm_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.vault_clear_confirm_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearConfirm = false
                        coroutineScope.launch {
                            val count = withContext(Dispatchers.IO) {
                                GadgetDownloader.clearAllCachedGadgets(context)
                            }
                            items = emptyList()
                            selectedAbiFilter = "all"
                            snackbarHostState.showSnackbar(String.format(clearedFormat, count))
                        }
                    },
                    modifier = Modifier.testTag("vault_confirm_clear_button")
                ) {
                    Text(
                        text = stringResource(R.string.vault_clear_all),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(text = stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun VaultGadgetCard(
    entry: GadgetDownloader.CachedGadget,
    isCopied: Boolean,
    onCopySha: () -> Unit,
    onDelete: () -> Unit
) {
    val shortSha = remember(entry.sha256) {
        if (entry.sha256.length >= 20) {
            "${entry.sha256.take(10)}…${entry.sha256.takeLast(8)}"
        } else {
            entry.sha256.ifBlank { "—" }
        }
    }

    GroupedCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AbiMicrochipBadge(androidAbi = entry.androidAbi)

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Frida ${entry.version}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = formatVaultSize(entry.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.androidAbi,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (entry.minLoadAlignBytes > 0L) {
                        val alignBg = if (entry.is16KbAligned) {
                            top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
                        } else {
                            top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
                        }
                        val alignFg = if (entry.is16KbAligned) {
                            top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
                        } else {
                            top.wsdx233.gadgeter.ui.theme.AmberWarning
                        }
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = alignBg
                        ) {
                            Text(
                                text = stringResource(
                                    if (entry.is16KbAligned) R.string.vault_badge_16kb else R.string.vault_badge_4kb
                                ),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = alignFg,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                    if (entry.isCustomLib) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                        ) {
                            Text(
                                text = stringResource(R.string.vault_badge_custom),
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "SHA-256: $shortSha",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("vault_delete_${entry.version}_${entry.abi}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.vault_delete_item),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                TextButton(
                    onClick = onCopySha,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("vault_copy_sha_${entry.version}_${entry.abi}")
                ) {
                    if (isCopied) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = stringResource(R.string.vault_sha_copied),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Text(
                            text = "SHA",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AbiMicrochipBadge(androidAbi: String) {
    val label = when (androidAbi) {
        "arm64-v8a" -> "A64"
        "armeabi-v7a" -> "A32"
        "x86_64" -> "X64"
        "x86" -> "X86"
        else -> "SO"
    }
    val container = MaterialTheme.colorScheme.primary
    val content = MaterialTheme.colorScheme.onPrimary
    val pinColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)

    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val bodyInset = w * 0.2f
            val bodySize = w - bodyInset * 2f
            val pinLen = w * 0.1f
            val stroke = 2.dp.toPx()

            // Microchip pins on all four sides
            for (i in 0..2) {
                val frac = 0.34f + i * 0.16f
                // Top & bottom pins
                drawLine(pinColor, Offset(w * frac, bodyInset - pinLen), Offset(w * frac, bodyInset), stroke)
                drawLine(pinColor, Offset(w * frac, h - bodyInset), Offset(w * frac, h - bodyInset + pinLen), stroke)
                // Left & right pins
                drawLine(pinColor, Offset(bodyInset - pinLen, h * frac), Offset(bodyInset, h * frac), stroke)
                drawLine(pinColor, Offset(w - bodyInset, h * frac), Offset(w - bodyInset + pinLen, h * frac), stroke)
            }

            // Solid die
            drawRoundRect(
                color = container,
                topLeft = Offset(bodyInset, bodyInset),
                size = Size(bodySize, bodySize),
                cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
            )
            // Subtle inner bezel
            drawRoundRect(
                color = content.copy(alpha = 0.22f),
                topLeft = Offset(bodyInset + 3.dp.toPx(), bodyInset + 3.dp.toPx()),
                size = Size(bodySize - 6.dp.toPx(), bodySize - 6.dp.toPx()),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                style = Stroke(width = 1.dp.toPx())
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = content
        )
    }
}

@Composable
private fun VaultFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
        )
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = if (label.contains("8") || label.contains("64")) JetBrainsMonoFontFamily else MaterialTheme.typography.labelMedium.fontFamily,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private fun formatVaultSize(bytes: Long): String {
    return when {
        bytes <= 0L -> "0 MB"
        bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024f)
        else -> String.format("%.1f MB", bytes / (1024f * 1024f))
    }
}
