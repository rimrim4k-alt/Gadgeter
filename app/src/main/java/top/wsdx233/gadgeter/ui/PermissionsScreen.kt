package top.wsdx233.gadgeter.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.ToolArtworkBadge
import top.wsdx233.gadgeter.ui.components.ToolHeroBanner
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.util.AppPreferences
import top.wsdx233.gadgeter.util.PermissionChecker
import top.wsdx233.gadgeter.util.ShizukuBridge

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PermissionsScreen(
    showBackButton: Boolean = false,
    onContinue: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var snap by remember { mutableStateOf(PermissionChecker.inspect(context)) }
    var notifAskedOnce by remember { mutableStateOf(false) }

    fun refresh() {
        snap = PermissionChecker.inspect(context)
    }

    // Live auto-refresh on return from system settings AND instant callback from Shizuku binder
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val shizukuListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
            refresh()
        }
        runCatching { Shizuku.addRequestPermissionResultListener(shizukuListener) }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { Shizuku.removeRequestPermissionResultListener(shizukuListener) }
        }
    }

    val installSourcesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { refresh() }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted && notifAskedOnce) {
            runCatching {
                installSourcesLauncher.launch(PermissionChecker.createNotificationSettingsIntent(context))
            }
        }
        notifAskedOnce = true
        refresh()
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            AppPreferences.setWorkspaceTreeUri(context, uri.toString())
        }
        refresh()
    }

    fun requestInstallSources() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                installSourcesLauncher.launch(PermissionChecker.createInstallSourcesIntent(context))
            }.onFailure {
                installSourcesLauncher.launch(PermissionChecker.createAppDetailsIntent(context))
            }
        }
    }

    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (notifAskedOnce) {
                runCatching {
                    installSourcesLauncher.launch(PermissionChecker.createNotificationSettingsIntent(context))
                }.onFailure {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            } else {
                notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun requestWorkspaceFolder() {
        runCatching { folderPickerLauncher.launch(null) }
    }

    fun requestShizuku() {
        when (snap.shizukuStatus) {
            ShizukuBridge.Status.PERMISSION_REQUIRED -> {
                ShizukuBridge.requestPermission()
                scope.launch {
                    delay(900L)
                    refresh()
                }
            }
            ShizukuBridge.Status.NOT_RUNNING -> {
                PermissionChecker.openShizukuApp(context)
            }
            else -> refresh()
        }
    }

    fun triggerNextMissingStep() {
        when (snap.nextStep) {
            PermissionChecker.NextStep.INSTALL_APPS -> requestInstallSources()
            PermissionChecker.NextStep.NOTIFICATIONS -> requestNotifications()
            PermissionChecker.NextStep.FILES_SAF -> requestWorkspaceFolder()
            PermissionChecker.NextStep.SHIZUKU_AUTH -> requestShizuku()
            PermissionChecker.NextStep.SHIZUKU_START -> requestShizuku()
            PermissionChecker.NextStep.ALL_DONE -> onContinue()
        }
    }

    val heroAccent = if (snap.allRecommendedGranted) EmeraldSuccess else AmberWarning
    val animatedProgress by animateFloatAsState(
        targetValue = snap.progressFraction,
        animationSpec = spring(stiffness = 280f),
        label = "permsProgress"
    )

    Scaffold(
        topBar = {
            if (showBackButton) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(
                            onClick = onContinue,
                            modifier = Modifier.testTag("permissions_back_button")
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
                            text = stringResource(R.string.perms_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    },
                    actions = {
                        IconButton(onClick = ::refresh, modifier = Modifier.testTag("permissions_refresh_button")) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.perms_refresh_cd),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .then(if (!showBackButton) Modifier.statusBarsPadding() else Modifier)
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ToolHeroBanner(
                        imageRes = R.drawable.img_shizuku_deck_banner_1798628172165,
                        eyebrow = if (showBackButton) {
                            "${snap.grantedCount} / ${snap.totalCount} READY"
                        } else {
                            stringResource(R.string.perms_step_eyebrow, snap.grantedCount, snap.totalCount)
                        },
                        title = stringResource(R.string.perms_title),
                        subtitle = stringResource(R.string.perms_subtitle),
                        accentColor = heroAccent,
                        showPulseDot = snap.allRecommendedGranted,
                        height = 122.dp
                    ) {
                        if (!showBackButton) {
                            IconButton(
                                onClick = ::refresh,
                                modifier = Modifier.testTag("permissions_refresh_hero_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.perms_refresh_cd),
                                    tint = Color.White
                                )
                            }
                        }
                    }

                    // Smooth readiness progress bar
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(animatedProgress.coerceIn(0f, 1f))
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(if (snap.allRecommendedGranted) EmeraldSuccess else AmberWarning)
                            )
                        }
                        if (snap.allRecommendedGranted) {
                            Text(
                                text = stringResource(R.string.perms_all_core_ready),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldSuccess,
                                modifier = Modifier.padding(horizontal = 2.dp)
                            )
                        }
                    }

                    // Section 1: Core & Files
                    Text(
                        text = stringResource(R.string.perms_group_core),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                    )

                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            PermissionActionRow(
                                imageRes = R.drawable.img_vault_banner_1797825095597,
                                title = stringResource(R.string.perms_install_title),
                                desc = stringResource(R.string.perms_install_desc),
                                badge = if (snap.canInstallPackages) stringResource(R.string.perms_state_granted) else stringResource(R.string.perms_tag_core),
                                granted = snap.canInstallPackages,
                                actionLabel = stringResource(R.string.perms_allow_btn),
                                testTag = "perm_install_button",
                                onAction = ::requestInstallSources
                            )

                            GroupedDivider()

                            PermissionActionRow(
                                imageRes = R.drawable.img_dev_inspector_thumb_1798628172061,
                                title = stringResource(R.string.perms_notif_title),
                                desc = stringResource(R.string.perms_notif_desc),
                                badge = if (snap.notificationsGranted) stringResource(R.string.perms_state_granted) else stringResource(R.string.perms_tag_optional),
                                granted = snap.notificationsGranted,
                                actionLabel = stringResource(R.string.perms_allow_btn),
                                testTag = "perm_notif_button",
                                onAction = ::requestNotifications
                            )

                            GroupedDivider()

                            val filesDesc = if (snap.hasWorkspaceFolder && snap.workspaceFolderLabel.isNotBlank()) {
                                "${stringResource(R.string.perms_files_selected, snap.workspaceFolderLabel)}"
                            } else {
                                stringResource(R.string.perms_files_desc)
                            }
                            PermissionActionRow(
                                imageRes = R.drawable.img_recipes_banner_1798628173898,
                                title = stringResource(R.string.perms_files_title),
                                desc = filesDesc,
                                badge = if (snap.hasWorkspaceFolder) stringResource(R.string.perms_state_granted) else "SAF",
                                granted = snap.hasWorkspaceFolder,
                                actionLabel = stringResource(
                                    if (snap.hasWorkspaceFolder) R.string.perms_change_btn else R.string.perms_select_folder_btn
                                ),
                                allowRepeatAction = true,
                                testTag = "perm_files_button",
                                onAction = ::requestWorkspaceFolder
                            )
                        }
                    }

                    // Section 2: Optional Power Bridge (Shizuku)
                    Text(
                        text = stringResource(R.string.perms_group_optional),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                    )

                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                        val shizukuReady = snap.shizukuStatus == ShizukuBridge.Status.READY
                        val shizukuBadge = when (snap.shizukuStatus) {
                            ShizukuBridge.Status.READY -> stringResource(R.string.perms_state_granted)
                            ShizukuBridge.Status.PERMISSION_REQUIRED -> "AUTH"
                            ShizukuBridge.Status.NOT_RUNNING -> "OFF"
                            ShizukuBridge.Status.NOT_INSTALLED -> stringResource(R.string.perms_tag_optional)
                        }
                        val shizukuDesc = when (snap.shizukuStatus) {
                            ShizukuBridge.Status.READY -> stringResource(R.string.shizuku_status_ready)
                            ShizukuBridge.Status.PERMISSION_REQUIRED -> stringResource(R.string.shizuku_status_perm)
                            ShizukuBridge.Status.NOT_RUNNING -> stringResource(R.string.shizuku_status_stopped)
                            ShizukuBridge.Status.NOT_INSTALLED -> stringResource(R.string.perms_shizuku_desc)
                        }
                        val shizukuAction = when (snap.shizukuStatus) {
                            ShizukuBridge.Status.PERMISSION_REQUIRED -> stringResource(R.string.shizuku_grant_btn)
                            ShizukuBridge.Status.NOT_RUNNING -> stringResource(R.string.perms_open_btn)
                            else -> stringResource(R.string.perms_allow_btn)
                        }
                        PermissionActionRow(
                            imageRes = R.drawable.img_shizuku_deck_banner_1798628172165,
                            title = stringResource(R.string.perms_shizuku_title),
                            desc = shizukuDesc,
                            badge = shizukuBadge,
                            granted = shizukuReady,
                            actionEnabled = snap.shizukuStatus != ShizukuBridge.Status.NOT_INSTALLED,
                            actionLabel = shizukuAction,
                            testTag = "perm_shizuku_button",
                            onAction = ::requestShizuku
                        )
                    }

                    Text(
                        text = stringResource(R.string.perms_privacy_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Guided one-tap button when any permission step is still pending
                if (snap.nextStep != PermissionChecker.NextStep.ALL_DONE) {
                    val guidedLabel = when (snap.nextStep) {
                        PermissionChecker.NextStep.INSTALL_APPS -> stringResource(R.string.perms_next_install)
                        PermissionChecker.NextStep.NOTIFICATIONS -> stringResource(R.string.perms_next_notif)
                        PermissionChecker.NextStep.FILES_SAF -> stringResource(R.string.perms_next_files)
                        PermissionChecker.NextStep.SHIZUKU_AUTH -> stringResource(R.string.perms_next_shizuku)
                        PermissionChecker.NextStep.SHIZUKU_START -> stringResource(R.string.perms_next_open_shizuku)
                        PermissionChecker.NextStep.ALL_DONE -> stringResource(R.string.perms_continue_btn)
                    }
                    Button(
                        onClick = ::triggerNextMissingStep,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("permissions_guided_next_button")
                    ) {
                        Text(
                            text = guidedLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }

                val isReadyPrimary = snap.nextStep == PermissionChecker.NextStep.ALL_DONE
                if (isReadyPrimary || snap.allRecommendedGranted) {
                    Button(
                        onClick = onContinue,
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isReadyPrimary) EmeraldSuccess else MaterialTheme.colorScheme.primary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("permissions_continue_button")
                    ) {
                        Text(
                            text = stringResource(
                                if (showBackButton) R.string.perms_done_btn else R.string.perms_continue_btn
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    TextButton(
                        onClick = onContinue,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .heightIn(min = 48.dp)
                            .testTag("permissions_skip_button")
                    ) {
                        Text(
                            text = stringResource(R.string.perms_later_btn),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionActionRow(
    imageRes: Int,
    title: String,
    desc: String,
    badge: String,
    granted: Boolean,
    actionLabel: String,
    testTag: String,
    actionEnabled: Boolean = true,
    allowRepeatAction: Boolean = false,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolArtworkBadge(
            imageRes = imageRes,
            contentDescription = title,
            size = 48.dp,
            borderColor = if (granted) EmeraldSuccess.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline,
            statusDotColor = if (granted) EmeraldSuccess else AmberWarning.copy(alpha = 0.85f),
            statusPulse = granted
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (granted) EmeraldSuccessContainer else MaterialTheme.colorScheme.background,
                    border = BorderStroke(
                        1.dp,
                        if (granted) EmeraldSuccess.copy(alpha = 0.4f) else MaterialTheme.colorScheme.outline
                    )
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = if (granted) EmeraldSuccess else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        maxLines = 1
                    )
                }
            }
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = desc,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted && !allowRepeatAction) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = EmeraldSuccessContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = badge,
                        tint = EmeraldSuccess,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        } else {
            OutlinedButton(
                onClick = onAction,
                enabled = actionEnabled,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(testTag)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}
