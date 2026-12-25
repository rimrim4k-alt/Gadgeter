package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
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
import top.wsdx233.gadgeter.patcher.ApkSignerUtil
import top.wsdx233.gadgeter.patcher.KeystoreProfileStore
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SectionHeader
import top.wsdx233.gadgeter.ui.components.SelectionCheckIndicator
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeystoreScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var snapshot by remember { mutableStateOf<ApkSignerUtil.KeystoreSnapshot?>(null) }
    var isLoading by remember { mutableStateOf(true) }

    // Dialog states
    var showGenerateDialog by remember { mutableStateOf(false) }
    var showBindDialog by remember { mutableStateOf(false) }
    var pendingImportFile by remember { mutableStateOf<File?>(null) }
    var pendingImportName by remember { mutableStateOf("") }

    var credsTitle by remember { mutableStateOf("") }
    var credsAlias by remember { mutableStateOf("") }
    var credsPassword by remember { mutableStateOf("") }
    var showCredsDialog by remember { mutableStateOf(false) }

    var exportSourceFile by remember { mutableStateOf<File?>(null) }
    var verifyDialogData by remember { mutableStateOf<Pair<String, ApkSignerUtil.VerificationResult>?>(null) }

    val importedMsg = stringResource(R.string.keystore_imported)
    val generatedMsg = stringResource(R.string.keystore_generated)
    val deletedMsg = stringResource(R.string.keystore_profile_deleted)
    val exportedMsg = stringResource(R.string.keystore_profile_exported)
    val fingerprintCopiedMsg = stringResource(R.string.keystore_fingerprint_copied)
    val passwordCopiedMsg = stringResource(R.string.keystore_password_copied)
    val bindSavedMsg = stringResource(R.string.keystore_bind_saved)
    val bindRemovedMsg = stringResource(R.string.keystore_bind_removed)
    val defaultName = stringResource(R.string.keystore_default_name)

    suspend fun reloadSnapshot() {
        isLoading = true
        snapshot = withContext(Dispatchers.IO) { ApkSignerUtil.getSigningSnapshot(context) }
        isLoading = false
    }

    LaunchedEffect(Unit) { reloadSnapshot() }

    fun queryDisplayName(uri: Uri, fallback: String): String {
        return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }.orEmpty().ifBlank { fallback }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                val (displayName, tempFile) = withContext(Dispatchers.IO) {
                    val queriedName = queryDisplayName(uri, "custom_keystore.p12")
                    val ext = queriedName.substringAfterLast('.', "p12").lowercase()
                        .takeIf { it in setOf("p12", "pfx", "jks", "bks") } ?: "p12"
                    val target = File(context.cacheDir, "pending_import_ks.$ext")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output) }
                    }
                    queriedName to target
                }
                pendingImportName = displayName
                pendingImportFile = tempFile
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-pkcs12")
    ) { uri: Uri? ->
        val src = exportSourceFile
        exportSourceFile = null
        if (uri != null && src != null && src.exists()) {
            coroutineScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    try {
                        context.contentResolver.openOutputStream(uri)?.use { output ->
                            src.inputStream().use { input -> input.copyTo(output) }
                        }
                        true
                    } catch (_: Exception) {
                        false
                    }
                }
                if (ok) snackbarHostState.showSnackbar(exportedMsg)
            }
        }
    }

    val verifyApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                val (name, result) = withContext(Dispatchers.IO) {
                    val displayName = queryDisplayName(uri, "target.apk")
                    val tmpApk = File(context.cacheDir, "verify_audit_temp.apk")
                    try {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(tmpApk).use { output -> input.copyTo(output) }
                        }
                        displayName to ApkSignerUtil.verifyApk(tmpApk)
                    } finally {
                        tmpApk.delete()
                    }
                }
                verifyDialogData = name to result
            }
        }
    }

    fun copyToClipboard(label: String, text: String, msg: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        coroutineScope.launch { snackbarHostState.showSnackbar(msg) }
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()) }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("keystore_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.keystore_manager),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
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
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                // Hero banner card
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Image(
                            painter = painterResource(id = R.drawable.img_keystore_banner_1797825297872),
                            contentDescription = stringResource(R.string.keystore_banner_desc),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(Color.Transparent, Color(0xCC111317))
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(16.dp)
                        ) {
                            Text(
                                text = snapshot?.active?.label ?: defaultName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.keystore_manager_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.82f)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Primary action bar: Generate, Import, Verify APK
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showGenerateDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("keystore_generate_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.keystore_generate),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("keystore_import_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.keystore_import),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = { verifyApkLauncher.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("keystore_verify_apk_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = stringResource(R.string.keystore_verify_apk),
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.keystore_verify_apk),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                if (isLoading || snapshot == null) {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp
                        )
                    }
                } else {
                    val data = snapshot!!
                    val active = data.active

                    // Active Identity Summary Card
                    SectionHeader(text = stringResource(R.string.keystore_active_identity))
                    GroupedCard {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${stringResource(R.string.keystore_alias)}: ${active.alias} · RSA-${active.keySizeBits}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (active.validUntil != null) {
                                        Text(
                                            text = "${stringResource(R.string.keystore_valid_until)}: ${dateFormatter.format(active.validUntil)}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (active.subjectDn.isNotBlank()) {
                                        Text(
                                            text = active.subjectDn,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primary
                                ) {
                                    Text(
                                        text = if (active.mode == ApkSignerUtil.MODE_CUSTOM) "CUSTOM"
                                        else stringResource(R.string.keystore_badge_default),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            GroupedDivider(modifier = Modifier.padding(vertical = 12.dp))

                            FingerprintRow(
                                label = "SHA-256",
                                value = active.sha256,
                                onCopy = { copyToClipboard("SHA-256", active.sha256, fingerprintCopiedMsg) }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            FingerprintRow(
                                label = "SHA-1",
                                value = active.sha1,
                                onCopy = { copyToClipboard("SHA-1", active.sha1, fingerprintCopiedMsg) }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    // Multi-Identity Profiles List
                    SectionHeader(text = stringResource(R.string.keystore_profiles_section))
                    GroupedCard {
                        // Built-in default identity
                        IdentityProfileRow(
                            title = defaultName,
                            subtitle = stringResource(R.string.keystore_default_desc),
                            badgeText = stringResource(R.string.keystore_badge_default),
                            selected = active.profileId == ApkSignerUtil.DEFAULT_PROFILE_ID,
                            canDelete = false,
                            testTag = "keystore_select_default",
                            onSelect = {
                                coroutineScope.launch {
                                    withContext(Dispatchers.IO) {
                                        ApkSignerUtil.setActiveProfile(context, ApkSignerUtil.DEFAULT_PROFILE_ID)
                                    }.onSuccess {
                                        reloadSnapshot()
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.keystore_switched_profile, defaultName)
                                        )
                                    }
                                }
                            },
                            onExport = {
                                coroutineScope.launch {
                                    exportSourceFile = withContext(Dispatchers.IO) {
                                        ApkSignerUtil.getDefaultKeystoreFile(context)
                                    }
                                    exportLauncher.launch("gadgeter_signing.p12")
                                }
                            },
                            onViewCreds = {
                                credsTitle = defaultName
                                credsAlias = ApkSignerUtil.getDefaultKeyAlias()
                                credsPassword = ApkSignerUtil.getDefaultKeystorePassword(context)
                                showCredsDialog = true
                            },
                            onDelete = {}
                        )

                        data.profiles.forEach { profile ->
                            GroupedDivider()
                            val badge = if (profile.source == KeystoreProfileStore.SOURCE_GENERATED) {
                                stringResource(R.string.keystore_badge_generated)
                            } else {
                                stringResource(R.string.keystore_badge_imported)
                            }
                            IdentityProfileRow(
                                title = profile.label,
                                subtitle = "${profile.alias} · RSA-${profile.keySizeBits} · ${dateFormatter.format(Date(profile.validUntilMillis))}",
                                badgeText = badge,
                                selected = active.profileId == profile.id,
                                canDelete = true,
                                testTag = "keystore_profile_${profile.id}",
                                onSelect = {
                                    coroutineScope.launch {
                                        withContext(Dispatchers.IO) {
                                            ApkSignerUtil.setActiveProfile(context, profile.id)
                                        }.onSuccess {
                                            reloadSnapshot()
                                            snackbarHostState.showSnackbar(
                                                context.getString(R.string.keystore_switched_profile, profile.label)
                                            )
                                        }
                                    }
                                },
                                onExport = {
                                    exportSourceFile = ApkSignerUtil.getProfileFile(context, profile)
                                    val safeName = profile.label.replace(Regex("[^A-Za-z0-9._-]"), "_")
                                        .ifBlank { profile.id }
                                    exportLauncher.launch("$safeName.p12")
                                },
                                onViewCreds = {
                                    credsTitle = profile.label
                                    credsAlias = profile.alias
                                    credsPassword = profile.storePassword
                                    showCredsDialog = true
                                },
                                onDelete = {
                                    coroutineScope.launch {
                                        withContext(Dispatchers.IO) {
                                            ApkSignerUtil.deleteProfile(context, profile.id)
                                        }
                                        reloadSnapshot()
                                        snackbarHostState.showSnackbar(deletedMsg)
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    // Per-App Identity Bindings
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SectionHeader(
                            text = stringResource(R.string.keystore_bindings_section),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = { showBindDialog = true },
                            modifier = Modifier.heightIn(min = 48.dp).testTag("keystore_bind_add_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = stringResource(R.string.keystore_bind_add),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    GroupedCard {
                        if (data.bindings.isEmpty()) {
                            Text(
                                text = stringResource(R.string.keystore_bind_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp)
                            )
                        } else {
                            val profileLabels = remember(data.profiles, defaultName) {
                                buildMap {
                                    put(ApkSignerUtil.DEFAULT_PROFILE_ID, defaultName)
                                    data.profiles.forEach { put(it.id, it.label) }
                                }
                            }
                            data.bindings.forEachIndexed { idx, binding ->
                                if (idx > 0) GroupedDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 56.dp)
                                        .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = binding.packageName,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = profileLabels[binding.profileId] ?: binding.profileId,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                withContext(Dispatchers.IO) {
                                                    ApkSignerUtil.removePackageBinding(context, binding.packageName)
                                                }
                                                reloadSnapshot()
                                                snackbarHostState.showSnackbar(bindRemovedMsg)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Delete,
                                            contentDescription = stringResource(R.string.keystore_remove),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showGenerateDialog) {
        GenerateKeystoreDialog(
            onDismiss = { showGenerateDialog = false },
            onCreate = { spec, onError, onDone ->
                coroutineScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        ApkSignerUtil.generateAndActivateProfile(context, spec, activate = true)
                    }
                    onDone()
                    result.onSuccess {
                        showGenerateDialog = false
                        reloadSnapshot()
                        snackbarHostState.showSnackbar(generatedMsg)
                    }.onFailure { err ->
                        onError(err.message ?: "Generation failed")
                    }
                }
            }
        )
    }

    pendingImportFile?.let { file ->
        ImportKeystoreDialog(
            file = file,
            displayName = pendingImportName,
            onDismiss = {
                file.delete()
                pendingImportFile = null
            },
            onImport = { storePass, alias, keyPass, onError, onDone ->
                coroutineScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        ApkSignerUtil.importCustomKeystore(
                            context = context,
                            sourceFile = file,
                            displayName = pendingImportName,
                            storePassword = storePass,
                            alias = alias,
                            keyPassword = keyPass
                        )
                    }
                    onDone()
                    result.onSuccess {
                        file.delete()
                        pendingImportFile = null
                        reloadSnapshot()
                        snackbarHostState.showSnackbar(importedMsg)
                    }.onFailure { err ->
                        onError(err.message ?: "Import failed")
                    }
                }
            }
        )
    }

    if (showBindDialog) {
        BindPackageDialog(
            profiles = snapshot?.profiles.orEmpty(),
            defaultLabel = defaultName,
            onDismiss = { showBindDialog = false },
            onSave = { pkg, pid, onError ->
                coroutineScope.launch {
                    val res = withContext(Dispatchers.IO) {
                        ApkSignerUtil.setPackageBinding(context, pkg, pid)
                    }
                    res.onSuccess {
                        showBindDialog = false
                        reloadSnapshot()
                        snackbarHostState.showSnackbar(bindSavedMsg)
                    }.onFailure { err ->
                        onError(err.message ?: "Invalid binding")
                    }
                }
            }
        )
    }

    verifyDialogData?.let { (fileName, result) ->
        VerifyApkResultDialog(
            fileName = fileName,
            result = result,
            onCopySha256 = { sha -> copyToClipboard("APK Signer SHA-256", sha, fingerprintCopiedMsg) },
            onDismiss = { verifyDialogData = null }
        )
    }

    if (showCredsDialog) {
        AlertDialog(
            onDismissRequest = { showCredsDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Column {
                    Text(
                        text = stringResource(R.string.keystore_credentials_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = credsTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "${stringResource(R.string.keystore_alias)}: $credsAlias",
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = JetBrainsMonoFontFamily
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = credsPassword,
                            style = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        copyToClipboard("Keystore Password", credsPassword, passwordCopiedMsg)
                        showCredsDialog = false
                    }
                ) {
                    Text(stringResource(R.string.keystore_copy), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCredsDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun IdentityProfileRow(
    title: String,
    subtitle: String,
    badgeText: String,
    selected: Boolean,
    canDelete: Boolean,
    testTag: String,
    onSelect: () -> Unit,
    onExport: () -> Unit,
    onViewCreds: () -> Unit,
    onDelete: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 60.dp)
                .testTag(testTag)
                .clickable(onClick = onSelect)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (canDelete) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.keystore_remove),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            SelectionCheckIndicator(selected = selected)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onExport,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = stringResource(R.string.keystore_export_profile),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
            OutlinedButton(
                onClick = onViewCreds,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = stringResource(R.string.keystore_view_creds),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FingerprintRow(
    label: String,
    value: String,
    onCopy: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(modifier = Modifier.width(6.dp))
        TextButton(
            onClick = onCopy,
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text(
                text = stringResource(R.string.keystore_copy),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}
