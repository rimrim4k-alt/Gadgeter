package top.wsdx233.gadgeter.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkInspector
import top.wsdx233.gadgeter.patcher.ConfigValidator
import top.wsdx233.gadgeter.patcher.GpackRecipeEngine
import top.wsdx233.gadgeter.patcher.ManifestSurgeonEngine
import top.wsdx233.gadgeter.patcher.PayloadLabEngine
import top.wsdx233.gadgeter.patcher.RuntimeCompanionEngine
import top.wsdx233.gadgeter.patcher.SmaliPatchEngine
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.wsdx233.gadgeter.ui.components.GadgeterMotion
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.LaunchVerifyOverlay
import top.wsdx233.gadgeter.ui.components.PickerHubCard
import top.wsdx233.gadgeter.ui.components.SelectedTargetBanner
import top.wsdx233.gadgeter.ui.components.SelectionCheckIndicator
import top.wsdx233.gadgeter.ui.components.StaggeredReveal
import top.wsdx233.gadgeter.ui.components.TargetVerifyOverlay
import top.wsdx233.gadgeter.ui.components.WorkshopReviewSummaryCard
import top.wsdx233.gadgeter.ui.components.WorkshopStepNavFooter
import top.wsdx233.gadgeter.ui.components.WorkshopStepper
import top.wsdx233.gadgeter.ui.components.pressScale
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import top.wsdx233.gadgeter.ui.theme.OnAmberWarningContainer
import top.wsdx233.gadgeter.util.ActiveTargetIconStore
import top.wsdx233.gadgeter.util.AppExtractor
import top.wsdx233.gadgeter.util.AppInfo
import top.wsdx233.gadgeter.util.PatchProfile
import top.wsdx233.gadgeter.util.PatchStorage
import top.wsdx233.gadgeter.ui.components.PulseStatusDot
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.util.QuickRecipesStore
import top.wsdx233.gadgeter.util.ShizukuBridge
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val PREFS_NAME = "gadgeter_config"
private const val KEY_GADGET_CONFIG = "gadget_config_json"
private const val KEY_FORCE_EXTRACT_LIBS = "force_extract_native_libs"
private const val KEY_ENABLE_DEBUGGABLE = "enable_debuggable"
private const val KEY_TRUST_USER_CERTS = "trust_user_certs"
private const val KEY_CLONE_ENABLED = "clone_package_enabled"
private const val KEY_CLONE_SUFFIX = "clone_package_suffix"
private const val KEY_ATTACHED_SCRIPT_NAME = "attached_script_name"
private const val KEY_NSC_DOMAINS = "nsc_domains_text"
private const val KEY_AUTO_SSL_UNPIN = "auto_ssl_unpin"
private const val KEY_CLONE_LABEL = "clone_app_label"
private const val KEY_CLONE_VERSION_NAME = "clone_version_name"
private const val KEY_CLONE_VERSION_CODE = "clone_version_code"
private const val KEY_CLONE_STRIP_UID = "clone_strip_shared_uid"
private const val KEY_CLONE_ISOLATE_TASK = "clone_isolate_task"
private const val KEY_CLONE_ICON_BADGE = "clone_icon_badge"
private const val KEY_CLONE_ICON_TINT = "clone_icon_tint"

private enum class HomeStage {
    PICKER,
    WORKSHOP
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onStartProcessing: (String) -> Unit,
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isLoadingApps by remember { mutableStateOf(false) }
    var installedApps by remember { mutableStateOf(emptyList<AppInfo>()) }
    var showAppDialog by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    val defaultConfig = remember {
        """
{
  "interaction": {
    "type": "listen",
    "address": "127.0.0.1",
    "port": 27042,
    "on_load": "resume"
  }
}
        """.trimIndent()
    }
    val initialPrefs = remember { context.getSharedPreferences(PREFS_NAME, 0) }
    var gadgetConfig by remember {
        mutableStateOf(
            initialPrefs.getString(KEY_GADGET_CONFIG, null)?.takeIf { it.isNotBlank() } ?: defaultConfig
        )
    }

    var selectedTab by remember { mutableIntStateOf(0) }
    var workshopStep by remember { mutableIntStateOf(0) }
    var fridaVersion by remember { mutableStateOf("17.7.3") }
    var fridaVersions by remember { mutableStateOf(emptyList<String>()) }
    var isFetchingVersions by remember { mutableStateOf(false) }
    var showVersionsDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }

    var isAdvancedVisible by remember { mutableStateOf(true) }
    var fridaLocalPath by remember { mutableStateOf("") }
    var customSoName by remember { mutableStateOf("libfrida-gadget.so") }
    var forceExtractNativeLibs by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_FORCE_EXTRACT_LIBS, true))
    }
    var enableDebuggable by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_ENABLE_DEBUGGABLE, false))
    }
    var trustUserCerts by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_TRUST_USER_CERTS, false))
    }
    var nscDomainsText by remember {
        mutableStateOf(initialPrefs.getString(KEY_NSC_DOMAINS, "").orEmpty())
    }
    var autoSslUnpin by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_AUTO_SSL_UNPIN, false))
    }
    var hasCustomCaCert by remember {
        mutableStateOf(File(context.filesDir, "certs/gadgeter_ca.pem").let { it.exists() && it.length() > 0L })
    }
    var showNetworkKitSheet by remember { mutableStateOf(false) }
    var clonePackageEnabled by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_CLONE_ENABLED, false))
    }
    var clonePackageSuffix by remember {
        mutableStateOf(initialPrefs.getString(KEY_CLONE_SUFFIX, ".gadget") ?: ".gadget")
    }
    var cloneAppLabel by remember {
        mutableStateOf(initialPrefs.getString(KEY_CLONE_LABEL, "").orEmpty())
    }
    var cloneVersionName by remember {
        mutableStateOf(initialPrefs.getString(KEY_CLONE_VERSION_NAME, "").orEmpty())
    }
    var cloneVersionCode by remember {
        mutableStateOf(initialPrefs.getString(KEY_CLONE_VERSION_CODE, "").orEmpty())
    }
    var cloneStripSharedUid by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_CLONE_STRIP_UID, true))
    }
    var cloneIsolateTask by remember {
        mutableStateOf(initialPrefs.getBoolean(KEY_CLONE_ISOLATE_TASK, true))
    }
    var cloneIconBadge by remember {
        mutableStateOf(initialPrefs.getString(KEY_CLONE_ICON_BADGE, "").orEmpty())
    }
    var cloneIconTint by remember {
        mutableStateOf(
            if (initialPrefs.contains(KEY_CLONE_ICON_TINT)) initialPrefs.getInt(KEY_CLONE_ICON_TINT, 0)
            else null
        )
    }
    var hasCustomCloneIcon by remember {
        mutableStateOf(File(context.filesDir, "clone/custom_icon.png").let { it.exists() && it.length() > 0L })
    }
    var showDeepCloneSheet by remember { mutableStateOf(false) }

    // Architecture selection: 0 = auto-detect, 1 = manual
    var archMode by remember { mutableIntStateOf(0) }
    val allArchitectures = remember { listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
    val selectedArchitectures = remember { mutableStateListOf<String>() }
    var appSearchQuery by remember { mutableStateOf("") }

    // Dialog states
    var showSoNameWarningDialog by remember { mutableStateOf(false) }
    var pendingApkPath by remember { mutableStateOf<String?>(null) }
    var soNameCorrected by remember { mutableStateOf("") }
    var showProfilesSheet by remember { mutableStateOf(false) }
    var savedProfiles by remember { mutableStateOf(PatchStorage.getProfiles(context)) }
    var homeStage by remember { mutableStateOf(HomeStage.PICKER) }
    var selectedTargetApkPath by remember { mutableStateOf<String?>(null) }
    var verifyOverlayApkPath by remember { mutableStateOf<String?>(null) }
    var launchOverlayApkPath by remember { mutableStateOf<String?>(null) }
    var showInspectorSheet by remember { mutableStateOf(false) }
    var isInspecting by remember { mutableStateOf(false) }
    var inspectionReport by remember { mutableStateOf<ApkInspector.InspectionReport?>(null) }
    var inspectedApkPath by remember { mutableStateOf<String?>(null) }
    val targetIconSnap by ActiveTargetIconStore.snapshot.collectAsStateWithLifecycle()

    BackHandler(enabled = homeStage == HomeStage.WORKSHOP) {
        homeStage = HomeStage.PICKER
    }
    var showConfigBuilderSheet by remember { mutableStateOf(false) }
    val smaliPatchConfigFile = remember { File(context.filesDir, "smali_patcher/config.db") }
    var smaliPatchConfig by remember {
        mutableStateOf(SmaliPatchEngine.loadConfig(smaliPatchConfigFile))
    }
    var showSmaliPatcherSheet by remember { mutableStateOf(false) }
    val payloadLabConfigFile = remember { File(context.filesDir, "payload_lab/config.db") }
    var payloadLabConfig by remember {
        mutableStateOf(PayloadLabEngine.loadConfig(payloadLabConfigFile))
    }
    var showPayloadLabSheet by remember { mutableStateOf(false) }
    val manifestSurgeonConfigFile = remember { File(context.filesDir, "manifest_surgeon/config.db") }
    var manifestSurgeonConfig by remember {
        mutableStateOf(ManifestSurgeonEngine.loadConfig(manifestSurgeonConfigFile))
    }
    var showManifestSurgeonSheet by remember { mutableStateOf(false) }
    var showRecipeBatchSheet by remember { mutableStateOf(false) }
    var showQuickRecipesSheet by remember { mutableStateOf(false) }
    var showWorkshopLabSheet by remember { mutableStateOf(false) }
    var showWorkshopShizukuSheet by remember { mutableStateOf(false) }
    var workshopShizukuStatus by remember { mutableStateOf(ShizukuBridge.detectStatus(context)) }
    LaunchedEffect(homeStage) {
        if (homeStage == HomeStage.WORKSHOP) {
            workshopShizukuStatus = ShizukuBridge.detectStatus(context)
        }
    }
    var quickRecipes by remember { mutableStateOf(QuickRecipesStore.loadAll(context)) }
    var showRuntimeCompanionSheet by remember { mutableStateOf(false) }
    val cachedScriptFile = remember { File(context.cacheDir, "gadget_script.js") }
    var attachedScriptName by remember {
        mutableStateOf(
            if (cachedScriptFile.exists() && cachedScriptFile.length() > 0L) {
                initialPrefs.getString(KEY_ATTACHED_SCRIPT_NAME, null)?.takeIf { it.isNotBlank() } ?: "script.js"
            } else {
                null
            }
        )
    }
    var attachedScriptSizeBytes by remember {
        mutableStateOf(if (cachedScriptFile.exists()) cachedScriptFile.length() else 0L)
    }

    // Entrance stagger state
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }

    val configSavedMsg = stringResource(R.string.config_saved)
    val configLoadedMsg = stringResource(R.string.config_loaded)
    val configResetMsg = stringResource(R.string.config_reset)
    val noSavedConfigMsg = stringResource(R.string.no_saved_config)
    val cacheClearedMsg = stringResource(R.string.cache_cleared)
    val cacheClearFailedMsg = stringResource(R.string.cache_clear_failed)
    val fetchVersionsFailedMsg = stringResource(R.string.fetch_versions_failed)
    val configAppliedMsg = stringResource(R.string.config_applied)
    val scriptAttachedMsgFormat = stringResource(R.string.config_script_attached)

    val summaryAuto = stringResource(R.string.summary_auto)
    val summaryManual = stringResource(R.string.summary_manual, selectedArchitectures.size)
    val summaryLocal = stringResource(R.string.summary_local)
    val summaryBuiltin = stringResource(R.string.summary_builtin)

    val activeSoName = customSoName.ifBlank { "libfrida-gadget.so" }
    val summaryText = when (selectedTab) {
        2 -> "$summaryBuiltin · $activeSoName"
        1 -> {
            val archLabel = if (archMode == 0) summaryAuto else summaryManual
            "$summaryLocal · $archLabel · $activeSoName"
        }
        else -> {
            val archLabel = if (archMode == 0) summaryAuto else summaryManual
            "${fridaVersion.ifBlank { "—" }} · $archLabel · $activeSoName"
        }
    }

    fun validateAndCorrectSoName(name: String): String {
        var corrected = name
        if (!corrected.startsWith("lib")) corrected = "lib$corrected"
        if (!corrected.endsWith(".so")) corrected = "$corrected.so"
        return corrected
    }

    fun isSoNameValid(name: String): Boolean =
        name.startsWith("lib") && name.endsWith(".so")

    fun flushCurrentConfigToCache() {
        val soName = customSoName.ifBlank { "libfrida-gadget.so" }
        File(context.cacheDir, "gadget_config.json").writeText(gadgetConfig)
        File(context.cacheDir, "gadget_version.txt").writeText(fridaVersion)
        File(context.cacheDir, "gadget_so_name.txt").writeText(soName)
        File(context.cacheDir, "gadget_source_type.txt").writeText(selectedTab.toString())

        File(context.cacheDir, "gadget_arch_mode.txt").writeText(archMode.toString())
        val archListFile = File(context.cacheDir, "gadget_arch_list.txt")
        if (archMode == 1 && selectedArchitectures.isNotEmpty()) {
            archListFile.writeText(selectedArchitectures.joinToString(","))
        } else if (archListFile.exists()) {
            archListFile.delete()
        }

        val gFile = File(context.cacheDir, "gadget_local_path.txt")
        if (selectedTab == 1 && fridaLocalPath.isNotBlank()) {
            gFile.writeText(fridaLocalPath)
        } else if (gFile.exists()) {
            gFile.delete()
        }

        File(context.cacheDir, "gadget_force_extract_libs.txt").writeText(forceExtractNativeLibs.toString())
        File(context.cacheDir, "gadget_enable_debuggable.txt").writeText(enableDebuggable.toString())
        File(context.cacheDir, "gadget_trust_user_certs.txt").writeText(trustUserCerts.toString())
        File(context.cacheDir, "gadget_nsc_domains.txt").writeText(nscDomainsText)
        File(context.cacheDir, "gadget_auto_ssl_unpin.txt").writeText(autoSslUnpin.toString())
        File(context.cacheDir, "gadget_clone_enabled.txt").writeText(clonePackageEnabled.toString())
        File(context.cacheDir, "gadget_clone_suffix.txt").writeText(clonePackageSuffix.trim().ifBlank { ".gadget" })
        File(context.cacheDir, "gadget_clone_label.txt").writeText(cloneAppLabel.trim())
        File(context.cacheDir, "gadget_clone_version_name.txt").writeText(cloneVersionName.trim())
        File(context.cacheDir, "gadget_clone_version_code.txt").writeText(cloneVersionCode.trim())
        File(context.cacheDir, "gadget_clone_strip_shared_uid.txt").writeText(cloneStripSharedUid.toString())
        File(context.cacheDir, "gadget_clone_isolate_task.txt").writeText(cloneIsolateTask.toString())
    }

    fun writeConfigAndStart(apkPath: String) {
        coroutineScope.launch {
            flushCurrentConfigToCache()
            onStartProcessing(apkPath)
        }
    }

    fun openInspectorFor(apkPath: String) {
        inspectedApkPath = apkPath
        showInspectorSheet = true
        if (inspectionReport?.file?.absolutePath != apkPath) {
            inspectionReport = null
            isInspecting = true
            coroutineScope.launch {
                inspectionReport = ApkInspector.inspect(context, File(apkPath))
                isInspecting = false
            }
        }
    }

    fun startTargetVerification(apkPath: String) {
        inspectedApkPath = apkPath
        inspectionReport = null
        isInspecting = true
        verifyOverlayApkPath = apkPath
        coroutineScope.launch {
            inspectionReport = ApkInspector.inspect(context, File(apkPath))
            isInspecting = false
        }
    }

    fun beginLaunchSequence(apkPath: String) {
        val soName = customSoName.ifBlank { "libfrida-gadget.so" }
        if (!isSoNameValid(soName)) {
            soNameCorrected = validateAndCorrectSoName(soName)
            pendingApkPath = apkPath
            showSoNameWarningDialog = true
            return
        }
        launchOverlayApkPath = apkPath
    }

    fun processWithConfig(apkPath: String) {
        beginLaunchSequence(apkPath)
    }

    suspend fun requestVersionList(endpoint: String, fieldName: String): Pair<Int, List<String>?> {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 12_000
            setRequestProperty("Accept", "application/vnd.github.v3+json")
            setRequestProperty("User-Agent", "Gadgeter-App")
        }
        return try {
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_OK) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val jsonArray = JSONArray(text)
                val versions = buildList {
                    for (i in 0 until jsonArray.length()) {
                        val value = jsonArray.getJSONObject(i).optString(fieldName)
                        if (value.isNotBlank()) add(value)
                    }
                }
                code to versions
            } else {
                code to null
            }
        } finally {
            conn.disconnect()
        }
    }

    fun fetchFridaVersions() {
        if (fridaVersions.isNotEmpty()) {
            showVersionsDialog = true
            return
        }
        isFetchingVersions = true
        coroutineScope.launch(Dispatchers.IO) {
            // GitHub REST API caps per_page at 100 (per_page=1000 triggers 504 timeouts).
            val attempts = listOf(
                "https://api.github.com/repos/frida/frida/releases?per_page=100" to "tag_name",
                "https://api.github.com/repos/frida/frida/releases?per_page=30" to "tag_name",
                "https://api.github.com/repos/frida/frida/tags?per_page=100" to "name"
            )
            var loadedVersions: List<String>? = null
            var lastCode = -1

            for ((index, attempt) in attempts.withIndex()) {
                val (endpoint, field) = attempt
                try {
                    val (code, result) = requestVersionList(endpoint, field)
                    lastCode = code
                    if (result != null && result.isNotEmpty()) {
                        loadedVersions = result
                        break
                    }
                    Log.w("HomeScreen", "fetchFridaVersions attempt ${index + 1} returned HTTP $code")
                    if (code !in setOf(408, 429, 500, 502, 503, 504)) {
                        break
                    }
                    delay(400)
                } catch (e: Exception) {
                    Log.w("HomeScreen", "fetchFridaVersions attempt ${index + 1} error: ${e.message}")
                    if (index < attempts.lastIndex) delay(400)
                }
            }

            withContext(Dispatchers.Main) {
                isFetchingVersions = false
                if (loadedVersions != null) {
                    fridaVersions = loadedVersions
                    showVersionsDialog = true
                } else {
                    Log.e("HomeScreen", "fetchFridaVersions failed after fallbacks (last HTTP $lastCode)")
                    snackbarHostState.showSnackbar(fetchVersionsFailedMsg)
                }
            }
        }
    }

    fun buildWorkshopTagsSnapshot(): List<String> = buildList {
        add(
            when (selectedTab) {
                2 -> "built-in"
                1 -> "local .so"
                else -> "Frida v${fridaVersion.ifBlank { "—" }}"
            }
        )
        add(if (archMode == 0 && selectedTab != 2) "auto-abi" else if (selectedTab == 2) "armeabi-v7a" else "${selectedArchitectures.size} ABIs")
        if (enableDebuggable) add("debuggable")
        if (trustUserCerts || hasCustomCaCert || nscDomainsText.isNotBlank() || autoSslUnpin) add("NSC/SSL")
        if (clonePackageEnabled) add("clone:${clonePackageSuffix.ifBlank { ".gadget" }}")
        val smaliCount = smaliPatchConfig.activeCount()
        val payloadCount = payloadLabConfig.activeCount()
        val surgeonCount = manifestSurgeonConfig.activeCount()
        if (smaliCount > 0) add("Smali ($smaliCount)")
        if (payloadCount > 0) add("Payload ($payloadCount)")
        if (surgeonCount > 0) add("Manifest ($surgeonCount)")
        if (!attachedScriptName.isNullOrBlank()) add("JS")
        add("TURBO")
    }

    val fileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                val (cacheFile, extractedIcon, extractedLabel, customIcon) = withContext(Dispatchers.IO) {
                    val displayName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }.orEmpty()
                    val ext = displayName.substringAfterLast('.', "").lowercase()
                        .takeIf { it in setOf("apk", "apks", "xapk", "apkm") } ?: "apk"
                    // Free previous huge target APK/bundle before copying the new one
                    context.cacheDir.listFiles { f -> f.isFile && f.name.startsWith("selected_app.") }
                        ?.forEach { it.delete() }
                    val target = File(context.cacheDir, "selected_app.$ext")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output, 128 * 1024) }
                    }
                    val (icon, label) = ActiveTargetIconStore.extractFromApkFile(context, target.absolutePath)
                    val cloneBmp = ActiveTargetIconStore.loadCustomCloneIcon(context, clonePackageEnabled)
                    listOf(target, icon, label ?: displayName.ifBlank { target.name }, cloneBmp)
                }
                val fileObj = cacheFile as File
                ActiveTargetIconStore.update(
                    originalIcon = extractedIcon as? android.graphics.Bitmap,
                    customIcon = customIcon as? android.graphics.Bitmap,
                    appLabel = (extractedLabel as? String).orEmpty(),
                    packageName = fileObj.name,
                    activeTags = buildWorkshopTagsSnapshot()
                )
                startTargetVerification(fileObj.absolutePath)
            }
        }
    }

    val gadgetLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                val cacheFile = File(context.cacheDir, "custom_gadget.so")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(cacheFile).use { output -> input.copyTo(output) }
                }
                fridaLocalPath = cacheFile.absolutePath
            }
        }
    }

    val scriptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            coroutineScope.launch {
                val (displayName, sizeBytes) = withContext(Dispatchers.IO) {
                    val queriedName = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                        ?.use { cursor ->
                            if (cursor.moveToFirst()) cursor.getString(0) else null
                        }.orEmpty().ifBlank { "script.js" }
                    val target = File(context.cacheDir, "gadget_script.js")
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        FileOutputStream(target).use { output -> input.copyTo(output) }
                    }
                    queriedName to target.length()
                }
                if (sizeBytes > 0L) {
                    attachedScriptName = displayName
                    attachedScriptSizeBytes = sizeBytes
                    context.getSharedPreferences(PREFS_NAME, 0)
                        .edit()
                        .putString(KEY_ATTACHED_SCRIPT_NAME, displayName)
                        .apply()
                    snackbarHostState.showSnackbar(String.format(scriptAttachedMsgFormat, displayName))
                }
            }
        }
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
        focusedBorderColor = MaterialTheme.colorScheme.primary,
        unfocusedBorderColor = MaterialTheme.colorScheme.outline,
        focusedLabelColor = MaterialTheme.colorScheme.primary,
        unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        cursorColor = MaterialTheme.colorScheme.primary
    )

    val localApkInteraction = remember { MutableInteractionSource() }
    val installedAppInteraction = remember { MutableInteractionSource() }
    val chevronRotation by animateFloatAsState(
        targetValue = if (isAdvancedVisible) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "advancedChevron"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (homeStage == HomeStage.WORKSHOP) {
                        IconButton(
                            onClick = { homeStage = HomeStage.PICKER },
                            modifier = Modifier.testTag("workshop_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.change_target),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    } else {
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier.testTag("open_settings_menu_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Menu,
                                contentDescription = stringResource(R.string.menu),
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                },
                title = {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                actions = {
                    if (homeStage == HomeStage.WORKSHOP) {
                        IconButton(
                            onClick = { showWorkshopLabSheet = true },
                            modifier = Modifier.testTag("open_workshop_lab_button")
                        ) {
                            Text(
                                text = "JS",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        IconButton(
                            onClick = {
                                workshopShizukuStatus = ShizukuBridge.detectStatus(context)
                                showWorkshopShizukuSheet = true
                            },
                            modifier = Modifier.testTag("open_workshop_shizuku_button")
                        ) {
                            PulseStatusDot(
                                active = workshopShizukuStatus == ShizukuBridge.Status.READY,
                                color = when (workshopShizukuStatus) {
                                    ShizukuBridge.Status.READY -> EmeraldSuccess
                                    ShizukuBridge.Status.NOT_INSTALLED -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> AmberWarning
                                }
                            )
                        }
                        TextButton(
                            onClick = { showQuickRecipesSheet = true },
                            modifier = Modifier.testTag("open_quick_recipes_button")
                        ) {
                            Text(
                                text = stringResource(R.string.recipes_short),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            coroutineScope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
                                    }
                                    snackbarHostState.showSnackbar(cacheClearedMsg)
                                } catch (_: Exception) {
                                    snackbarHostState.showSnackbar(cacheClearFailedMsg)
                                }
                            }
                        },
                        modifier = Modifier.testTag("clear_cache_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = stringResource(R.string.clear_cache),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
            )
        },
        bottomBar = {
            if (homeStage == HomeStage.WORKSHOP && selectedTargetApkPath != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MaterialTheme.colorScheme.background,
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outline)
                        Column(
                            modifier = Modifier
                                .widthIn(max = 600.dp)
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Surface(
                                shape = RoundedCornerShape(99.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                AnimatedContent(
                                    targetState = summaryText,
                                    transitionSpec = {
                                        fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                                    },
                                    label = "liveSummary"
                                ) { text ->
                                    Text(
                                        text = text,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 7.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(10.dp))

                            Button(
                                onClick = {
                                    selectedTargetApkPath?.let(::beginLaunchSequence)
                                },
                                interactionSource = localApkInteraction,
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 56.dp)
                                    .pressScale(localApkInteraction)
                                    .testTag("inject_now_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.inject_now),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        val isRtlRoot = LocalLayoutDirection.current == LayoutDirection.Rtl
        AnimatedContent(
            targetState = homeStage,
            transitionSpec = {
                val forward = targetState == HomeStage.WORKSHOP
                (slideInHorizontally(
                    initialOffsetX = {
                        GadgeterMotion.directionalOffsetPx(it, 0.16f, forward = forward, isRtl = isRtlRoot)
                    },
                    animationSpec = tween(GadgeterMotion.SCREEN_SLIDE_MS)
                ) + fadeIn(tween(GadgeterMotion.SCREEN_FADE_MS))) togetherWith
                    (slideOutHorizontally(
                        targetOffsetX = {
                            GadgeterMotion.directionalOffsetPx(it, 0.08f, forward = !forward, isRtl = isRtlRoot)
                        },
                        animationSpec = tween(GadgeterMotion.SCREEN_FADE_MS)
                    ) + fadeOut(tween(140)))
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            label = "homeStageTransition"
        ) { stage ->
            if (stage == HomeStage.PICKER) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 460.dp)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        StaggeredReveal(visible = entered, delayMillis = 0) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = stringResource(R.string.inject_gadget_title),
                                    style = MaterialTheme.typography.displaySmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.inject_gadget_desc),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(34.dp))

                        StaggeredReveal(visible = entered, delayMillis = 70) {
                            PickerHubCard(
                                title = stringResource(R.string.btn_local_apk),
                                subtitle = stringResource(R.string.home_local_apk_desc),
                                icon = Icons.Default.AddCircle,
                                isPrimary = true,
                                testTag = "select_local_apk_button",
                                onClick = {
                                    fileLauncher.launch(
                                        arrayOf(
                                            "application/vnd.android.package-archive",
                                            "application/octet-stream",
                                            "application/zip",
                                            "*/*"
                                        )
                                    )
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        StaggeredReveal(visible = entered, delayMillis = 130) {
                            PickerHubCard(
                                title = stringResource(R.string.btn_installed_app),
                                subtitle = stringResource(R.string.home_installed_app_desc),
                                icon = Icons.AutoMirrored.Filled.List,
                                isPrimary = false,
                                testTag = "extract_device_app_button",
                                onClick = {
                                    isLoadingApps = true
                                    showAppDialog = true
                                    coroutineScope.launch {
                                        installedApps = AppExtractor.getInstalledApps(context)
                                        isLoadingApps = false
                                    }
                                }
                            )
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 600.dp)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.Top,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val reportSnap = inspectionReport
                        SelectedTargetBanner(
                            originalIcon = targetIconSnap.originalIcon,
                            customIcon = targetIconSnap.customIcon,
                            showCustomIcon = clonePackageEnabled && hasCustomCloneIcon,
                            appLabel = targetIconSnap.appLabel.ifBlank { reportSnap?.displayName.orEmpty() },
                            packageName = reportSnap?.packageName?.ifBlank { targetIconSnap.packageName }
                                ?: targetIconSnap.packageName,
                            fileSizeBytes = reportSnap?.fileSizeBytes
                                ?: selectedTargetApkPath?.let { File(it).length() } ?: 0L,
                            abis = reportSnap?.abis.orEmpty(),
                            dexCount = reportSnap?.dexCount ?: 0,
                            splitCount = reportSnap?.splitCount ?: 0,
                            onInspect = { selectedTargetApkPath?.let(::openInspectorFor) },
                            onChange = { homeStage = HomeStage.PICKER }
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                // Workshop step labels & live Pro module indicators
                val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
                val stepLabels = listOf(
                    stringResource(R.string.workshop_step_setup),
                    stringResource(R.string.workshop_step_lab),
                    stringResource(R.string.workshop_step_review)
                )
                val networkActive = trustUserCerts || hasCustomCaCert || nscDomainsText.isNotBlank() || autoSslUnpin
                val smaliCount = smaliPatchConfig.activeCount()
                val payloadCount = payloadLabConfig.activeCount()
                val surgeonCount = manifestSurgeonConfig.activeCount()
                val activeLabTags = remember(
                    enableDebuggable, networkActive, clonePackageEnabled, clonePackageSuffix,
                    smaliCount, payloadCount, surgeonCount, attachedScriptName
                ) {
                    buildList {
                        if (enableDebuggable) add("debuggable")
                        if (networkActive) add("NSC/SSL")
                        if (clonePackageEnabled) add("clone:${clonePackageSuffix.ifBlank { ".gadget" }}")
                        if (smaliCount > 0) add("Smali ($smaliCount)")
                        if (payloadCount > 0) add("Payload ($payloadCount)")
                        if (surgeonCount > 0) add("Manifest ($surgeonCount)")
                        if (!attachedScriptName.isNullOrBlank()) add("JS: $attachedScriptName")
                    }
                }
                val activeLabCount = activeLabTags.size
                val reviewSourceSummary = when (selectedTab) {
                    2 -> summaryBuiltin
                    1 -> fridaLocalPath.substringAfterLast('/').ifBlank { summaryLocal }
                    else -> "v${fridaVersion.ifBlank { "—" }}"
                }
                val reviewArchSummary = when {
                    selectedTab == 2 -> "armeabi-v7a"
                    archMode == 0 -> summaryAuto
                    else -> summaryManual
                }
                val reviewConfigCheck = remember(gadgetConfig) {
                    ConfigValidator.validateJsonConfig(gadgetConfig)
                }

                StaggeredReveal(visible = entered, delayMillis = 40) {
                    WorkshopStepper(
                        stepLabels = stepLabels,
                        selectedStep = workshopStep,
                        onSelectStep = { target ->
                            workshopStep = target
                            if (target == 1) isAdvancedVisible = true
                        },
                        labBadgeCount = activeLabCount
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                AnimatedContent(
                    targetState = workshopStep,
                    transitionSpec = {
                        val forward = targetState > initialState
                        (slideInHorizontally(
                            initialOffsetX = {
                                GadgeterMotion.directionalOffsetPx(it, 0.14f, forward = forward, isRtl = isRtl)
                            },
                            animationSpec = tween(GadgeterMotion.SCREEN_SLIDE_MS)
                        ) + fadeIn(tween(GadgeterMotion.SCREEN_FADE_MS))) togetherWith
                            (slideOutHorizontally(
                                targetOffsetX = {
                                    GadgeterMotion.directionalOffsetPx(it, 0.08f, forward = !forward, isRtl = isRtl)
                                },
                                animationSpec = tween(GadgeterMotion.SCREEN_FADE_MS)
                            ) + fadeOut(tween(140)))
                    },
                    label = "workshopStepTransition"
                ) { step ->
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        when (step) {
                            0 -> {
                // 2. Sliding-pill horizontal segmented tabs (stagger 60ms)
                val tabs = listOf(
                    stringResource(R.string.remote_download),
                    stringResource(R.string.manual_specification),
                    stringResource(R.string.built_in_app)
                )
                StaggeredReveal(visible = entered, delayMillis = 60) {
                    SlidingSegmentedTabs(
                        tabs = tabs,
                        selectedIndex = selectedTab,
                        onSelect = { selectedTab = it }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 3. Source input content (stagger 110ms)
                StaggeredReveal(visible = entered, delayMillis = 110) {
                    AnimatedContent(
                        targetState = selectedTab,
                        transitionSpec = {
                            if (targetState > initialState) {
                                slideInHorizontally(initialOffsetX = { it / 2 }) + fadeIn(tween(220)) togetherWith
                                    slideOutHorizontally(targetOffsetX = { -it / 2 }) + fadeOut(tween(180))
                            } else {
                                slideInHorizontally(initialOffsetX = { -it / 2 }) + fadeIn(tween(220)) togetherWith
                                    slideOutHorizontally(targetOffsetX = { it / 2 }) + fadeOut(tween(180))
                            }
                        },
                        label = "sourceTabContent"
                    ) { tab ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            when (tab) {
                                0 -> {
                                    OutlinedTextField(
                                        value = fridaVersion,
                                        onValueChange = { fridaVersion = it },
                                        label = { Text(stringResource(R.string.select_frida_version)) },
                                        placeholder = { Text(stringResource(R.string.frida_version_hint)) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("frida_version_input"),
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { fetchFridaVersions() },
                                                modifier = Modifier.testTag("fetch_versions_button")
                                            ) {
                                                if (isFetchingVersions) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(20.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                } else {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.List,
                                                        contentDescription = stringResource(R.string.fetch_versions),
                                                        tint = MaterialTheme.colorScheme.onSurface
                                                    )
                                                }
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = textFieldColors
                                    )
                                }
                                1 -> {
                                    OutlinedTextField(
                                        value = fridaLocalPath,
                                        onValueChange = { fridaLocalPath = it },
                                        label = { Text(stringResource(R.string.local_gadget_path)) },
                                        placeholder = { Text(stringResource(R.string.local_path_hint)) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("local_gadget_path_input"),
                                        trailingIcon = {
                                            IconButton(
                                                onClick = { gadgetLauncher.launch("*/*") },
                                                modifier = Modifier.testTag("pick_local_gadget_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Search,
                                                    contentDescription = stringResource(R.string.select_local_gadget),
                                                    tint = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        },
                                        singleLine = true,
                                        shape = RoundedCornerShape(14.dp),
                                        colors = textFieldColors
                                    )
                                }
                                2 -> {
                                    GroupedCard {
                                        Column(modifier = Modifier.padding(16.dp)) {
                                            Text(
                                                text = stringResource(R.string.builtin_info),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Row(
                                                verticalAlignment = Alignment.Top,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(AmberWarningContainer)
                                                    .padding(12.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Info,
                                                    contentDescription = null,
                                                    tint = AmberWarning,
                                                    modifier = Modifier
                                                        .padding(top = 1.dp)
                                                        .size(18.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Text(
                                                    text = stringResource(R.string.builtin_cleanup_message),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = OnAmberWarningContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. Architecture Selection (stagger 160ms)
                StaggeredReveal(visible = entered, delayMillis = 160) {
                    AnimatedVisibility(
                        visible = selectedTab != 2,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Spacer(modifier = Modifier.height(20.dp))
                            Text(
                                text = stringResource(R.string.arch_selection_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.padding(start = 2.dp, bottom = 8.dp)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                ArchToggleButton(
                                    label = stringResource(R.string.arch_auto_detect),
                                    selected = archMode == 0,
                                    onClick = { archMode = 0 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("arch_auto_button")
                                )
                                ArchToggleButton(
                                    label = stringResource(R.string.arch_manual_select),
                                    selected = archMode == 1,
                                    onClick = { archMode = 1 },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("arch_manual_button")
                                )
                            }

                            AnimatedVisibility(
                                visible = archMode == 1,
                                enter = fadeIn(tween(220)) + expandVertically(spring(dampingRatio = 0.85f)),
                                exit = fadeOut(tween(160)) + shrinkVertically()
                            ) {
                                GroupedCard(modifier = Modifier.padding(top = 10.dp)) {
                                    allArchitectures.forEachIndexed { index, arch ->
                                        val isSelected = selectedArchitectures.contains(arch)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .clickable {
                                                    if (isSelected) selectedArchitectures.remove(arch)
                                                    else selectedArchitectures.add(arch)
                                                }
                                                .padding(horizontal = 16.dp, vertical = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = arch,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.weight(1f)
                                            )
                                            SelectionCheckIndicator(selected = isSelected)
                                        }
                                        if (index < allArchitectures.lastIndex) {
                                            GroupedDivider()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                WorkshopStepNavFooter(
                    showBack = false,
                    showNext = true,
                    backLabel = stringResource(R.string.workshop_step_back),
                    nextLabel = stringResource(R.string.workshop_step_lab),
                    onBack = {},
                    onNext = {
                        workshopStep = 1
                        isAdvancedVisible = true
                    }
                )
                            }
                            1 -> {
                // 5. Collapsible Advanced Options (.so Name + JSON Config, stagger 210ms)
                StaggeredReveal(visible = entered, delayMillis = 60) {
                    GroupedCard {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .testTag("toggle_advanced_options_button")
                                .clickable { isAdvancedVisible = !isAdvancedVisible }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.background),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.advanced_options),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = activeSoName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.rotate(chevronRotation)
                            )
                        }

                        AnimatedVisibility(
                            visible = isAdvancedVisible,
                            enter = fadeIn(tween(220)) + expandVertically(spring(dampingRatio = 0.85f)),
                            exit = fadeOut(tween(160)) + shrinkVertically()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                            ) {
                                GroupedDivider(modifier = Modifier.padding(bottom = 14.dp))

                                // Patch Profiles quick button
                                Surface(
                                    onClick = {
                                        savedProfiles = PatchStorage.getProfiles(context)
                                        showProfilesSheet = true
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 14.dp)
                                        .testTag("open_profiles_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.background,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.profiles),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.profiles_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Text(
                                            text = "${savedProfiles.size}",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                OutlinedTextField(
                                    value = customSoName,
                                    onValueChange = { customSoName = it },
                                    label = { Text(stringResource(R.string.custom_so_name)) },
                                    placeholder = { Text(stringResource(R.string.default_so_name)) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("custom_so_name_input"),
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = textFieldColors
                                )

                                Spacer(modifier = Modifier.height(14.dp))

                                // Binary AXML manifest toggles
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable {
                                            forceExtractNativeLibs = !forceExtractNativeLibs
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_FORCE_EXTRACT_LIBS, forceExtractNativeLibs)
                                                .apply()
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = stringResource(R.string.extract_native_libs_title),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.extract_native_libs_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = forceExtractNativeLibs,
                                        onCheckedChange = { checked ->
                                            forceExtractNativeLibs = checked
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_FORCE_EXTRACT_LIBS, checked)
                                                .apply()
                                        },
                                        modifier = Modifier.testTag("toggle_extract_native_libs"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }

                                GroupedDivider(modifier = Modifier.padding(vertical = 8.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable {
                                            enableDebuggable = !enableDebuggable
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_ENABLE_DEBUGGABLE, enableDebuggable)
                                                .apply()
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = stringResource(R.string.enable_debuggable_title),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.enable_debuggable_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = enableDebuggable,
                                        onCheckedChange = { checked ->
                                            enableDebuggable = checked
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_ENABLE_DEBUGGABLE, checked)
                                                .apply()
                                        },
                                        modifier = Modifier.testTag("toggle_enable_debuggable"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }

                                GroupedDivider(modifier = Modifier.padding(vertical = 8.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable {
                                            trustUserCerts = !trustUserCerts
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_TRUST_USER_CERTS, trustUserCerts)
                                                .apply()
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = stringResource(R.string.trust_user_certs_title),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.trust_user_certs_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = trustUserCerts,
                                        onCheckedChange = { checked ->
                                            trustUserCerts = checked
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_TRUST_USER_CERTS, checked)
                                                .apply()
                                        },
                                        modifier = Modifier.testTag("toggle_trust_user_certs"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }

                                AnimatedVisibility(visible = trustUserCerts || hasCustomCaCert || nscDomainsText.isNotBlank() || autoSslUnpin) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp, bottom = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        OutlinedButton(
                                            onClick = { showNetworkKitSheet = true },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("open_network_kit_button"),
                                            shape = RoundedCornerShape(10.dp),
                                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.network_kit_configure),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        if (hasCustomCaCert) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.network_kit_badge_ca),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                        if (autoSslUnpin) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = MaterialTheme.colorScheme.surfaceVariant,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.network_kit_badge_unpin),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                GroupedDivider(modifier = Modifier.padding(vertical = 8.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .clickable {
                                            clonePackageEnabled = !clonePackageEnabled
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_CLONE_ENABLED, clonePackageEnabled)
                                                .apply()
                                        },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                        Text(
                                            text = stringResource(R.string.clone_package_title),
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.clone_package_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = clonePackageEnabled,
                                        onCheckedChange = { checked ->
                                            clonePackageEnabled = checked
                                            context.getSharedPreferences(PREFS_NAME, 0)
                                                .edit()
                                                .putBoolean(KEY_CLONE_ENABLED, checked)
                                                .apply()
                                        },
                                        modifier = Modifier.testTag("toggle_clone_package"),
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                                            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            uncheckedTrackColor = MaterialTheme.colorScheme.outline
                                        )
                                    )
                                }

                                AnimatedVisibility(visible = clonePackageEnabled) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedTextField(
                                            value = clonePackageSuffix,
                                            onValueChange = { value ->
                                                clonePackageSuffix = value
                                                context.getSharedPreferences(PREFS_NAME, 0)
                                                    .edit()
                                                    .putString(KEY_CLONE_SUFFIX, value)
                                                    .apply()
                                            },
                                            label = { Text(stringResource(R.string.clone_package_suffix_label)) },
                                            placeholder = { Text(".gadget") },
                                            singleLine = true,
                                            textStyle = TextStyle(
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontSize = 13.sp
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = 8.dp)
                                                .testTag("clone_package_suffix_input"),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = textFieldColors
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedButton(
                                                onClick = { showDeepCloneSheet = true },
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("open_deep_clone_studio_button"),
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.clone_studio_open),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            if (hasCustomCloneIcon) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.primary
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.clone_studio_badge_icon),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onPrimary,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                            if (cloneAppLabel.isNotBlank()) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                                ) {
                                                    Text(
                                                        text = stringResource(R.string.clone_studio_badge_name),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontFamily = JetBrainsMonoFontFamily,
                                                        fontWeight = FontWeight.Bold,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                val interactionSummary = remember(gadgetConfig) {
                                    ConfigValidator.extractInteractionSummary(gadgetConfig)
                                }
                                Surface(
                                    onClick = { showConfigBuilderSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("open_config_builder_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Settings,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.config_builder_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.config_builder_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (!interactionSummary.isNullOrBlank()) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = interactionSummary,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                val smaliActiveCount = smaliPatchConfig.activeCount()
                                Surface(
                                    onClick = { showSmaliPatcherSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("open_smali_patcher_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Build,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.smali_patcher_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.smali_patcher_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (smaliActiveCount > 0) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = "$smaliActiveCount ON",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                val payloadActiveCount = payloadLabConfig.activeCount()
                                Surface(
                                    onClick = { showPayloadLabSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("open_payload_lab_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AddCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.payload_lab_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.payload_lab_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (payloadActiveCount > 0) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = "$payloadActiveCount ON",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                val surgeonActiveCount = manifestSurgeonConfig.activeCount()
                                Surface(
                                    onClick = { showManifestSurgeonSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("open_manifest_surgeon_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.manifest_surgeon_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.manifest_surgeon_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (surgeonActiveCount > 0) {
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = "$surgeonActiveCount ON",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontFamily = JetBrainsMonoFontFamily,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                Surface(
                                    onClick = { showRecipeBatchSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("open_recipe_batch_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Share,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.gpack_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.gpack_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.outline
                                        ) {
                                            Text(
                                                text = ".GPACK",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                val companionEndpoint = remember(gadgetConfig) {
                                    RuntimeCompanionEngine.parseEndpointFromJson(gadgetConfig)
                                }
                                Surface(
                                    onClick = { showRuntimeCompanionSheet = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .testTag("open_runtime_companion_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Info,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.companion_title),
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = stringResource(R.string.companion_subtitle),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = MaterialTheme.colorScheme.outline
                                        ) {
                                            Text(
                                                text = if (companionEndpoint.isListenMode) ":${companionEndpoint.port}"
                                                else companionEndpoint.interactionType.uppercase(),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))

                                OutlinedTextField(
                                    value = gadgetConfig,
                                    onValueChange = { gadgetConfig = it },
                                    label = { Text(stringResource(R.string.config_json)) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(160.dp)
                                        .testTag("gadget_config_input"),
                                    textStyle = TextStyle(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 12.sp,
                                        lineHeight = 18.sp
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = textFieldColors
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val prefs = context.getSharedPreferences(PREFS_NAME, 0)
                                            prefs.edit().putString(KEY_GADGET_CONFIG, gadgetConfig).apply()
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar(configSavedMsg)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("save_config_button"),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(Icons.Default.Done, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(stringResource(R.string.save_config), maxLines = 1)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            val prefs = context.getSharedPreferences(PREFS_NAME, 0)
                                            val saved = prefs.getString(KEY_GADGET_CONFIG, null)
                                            if (saved != null) {
                                                gadgetConfig = saved
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(configLoadedMsg)
                                                }
                                            } else {
                                                coroutineScope.launch {
                                                    snackbarHostState.showSnackbar(noSavedConfigMsg)
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("load_config_button"),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Icon(
                                            Icons.Default.Refresh,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurface,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            stringResource(R.string.load_config),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1
                                        )
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            gadgetConfig = defaultConfig
                                            coroutineScope.launch {
                                                snackbarHostState.showSnackbar(configResetMsg)
                                            }
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("reset_config_button"),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                    ) {
                                        Icon(
                                            Icons.Default.Clear,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            stringResource(R.string.default_config),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                WorkshopStepNavFooter(
                    showBack = true,
                    showNext = true,
                    backLabel = stringResource(R.string.workshop_step_setup),
                    nextLabel = stringResource(R.string.workshop_step_review),
                    onBack = { workshopStep = 0 },
                    onNext = { workshopStep = 2 }
                )
                            }
                            else -> {
                                WorkshopReviewSummaryCard(
                                    sourceSummary = reviewSourceSummary,
                                    archSummary = reviewArchSummary,
                                    soName = activeSoName,
                                    activeTags = activeLabTags,
                                    configValid = reviewConfigCheck.isValid,
                                    configSummary = if (reviewConfigCheck.isValid) {
                                        reviewConfigCheck.summary
                                    } else {
                                        reviewConfigCheck.error ?: "Invalid JSON"
                                    },
                                    onJumpToSetup = { workshopStep = 0 },
                                    onJumpToLab = {
                                        workshopStep = 1
                                        isAdvancedVisible = true
                                    }
                                )
                                WorkshopStepNavFooter(
                                    showBack = true,
                                    showNext = false,
                                    backLabel = stringResource(R.string.workshop_step_lab),
                                    nextLabel = "",
                                    onBack = {
                                        workshopStep = 1
                                        isAdvancedVisible = true
                                    },
                                    onNext = {}
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
    }

    if (showSoNameWarningDialog) {
        SoNameWarningDialog(
            currentSoName = customSoName,
            onDismiss = { showSoNameWarningDialog = false },
            onAutoCorrect = {
                customSoName = soNameCorrected
                showSoNameWarningDialog = false
                pendingApkPath?.let { launchOverlayApkPath = it }
                pendingApkPath = null
            },
            onKeepAsIs = {
                showSoNameWarningDialog = false
                pendingApkPath?.let { launchOverlayApkPath = it }
                pendingApkPath = null
            }
        )
    }

    if (showVersionsDialog) {
        VersionsBottomSheet(
            versions = fridaVersions,
            selectedVersion = fridaVersion,
            searchQuery = searchQuery,
            onSearchQueryChange = { searchQuery = it },
            onSelectVersion = { ver ->
                fridaVersion = ver
                showVersionsDialog = false
            },
            onDismiss = { showVersionsDialog = false }
        )
    }

    if (showAppDialog) {
        InstalledAppsBottomSheet(
            apps = installedApps,
            isLoading = isLoadingApps,
            searchQuery = appSearchQuery,
            onSearchQueryChange = { appSearchQuery = it },
            onSelectApp = { app ->
                showAppDialog = false
                coroutineScope.launch {
                    val (origBmp, customBmp) = withContext(Dispatchers.IO) {
                        ActiveTargetIconStore.drawableToBitmap(app.icon, 192) to
                            ActiveTargetIconStore.loadCustomCloneIcon(context, clonePackageEnabled)
                    }
                    ActiveTargetIconStore.update(
                        originalIcon = origBmp,
                        customIcon = customBmp,
                        appLabel = app.name,
                        packageName = app.packageName,
                        activeTags = buildWorkshopTagsSnapshot()
                    )
                    startTargetVerification(app.sourceDir)
                }
            },
            onDismiss = { showAppDialog = false }
        )
    }

    val activeVerifyPath = verifyOverlayApkPath
    if (activeVerifyPath != null) {
        TargetVerifyOverlay(
            appLabel = targetIconSnap.appLabel,
            packageName = targetIconSnap.packageName,
            fileSizeBytes = inspectionReport?.fileSizeBytes ?: File(activeVerifyPath).length(),
            originalIcon = targetIconSnap.originalIcon,
            customIcon = targetIconSnap.customIcon,
            report = inspectionReport,
            isInspecting = isInspecting,
            onTransitionComplete = {
                verifyOverlayApkPath = null
                selectedTargetApkPath = activeVerifyPath
                workshopStep = 0
                homeStage = HomeStage.WORKSHOP
            }
        )
    }

    val activeLaunchPath = launchOverlayApkPath
    if (activeLaunchPath != null) {
        val networkActiveNow = trustUserCerts || hasCustomCaCert || nscDomainsText.isNotBlank() || autoSslUnpin
        val smaliCountNow = smaliPatchConfig.activeCount()
        val payloadCountNow = payloadLabConfig.activeCount()
        val surgeonCountNow = manifestSurgeonConfig.activeCount()
        val isSmartAutoMode = selectedTab == 0 &&
            fridaVersion == "17.7.3" &&
            archMode == 0 &&
            (customSoName.isBlank() || customSoName == "libfrida-gadget.so") &&
            forceExtractNativeLibs &&
            !enableDebuggable &&
            !networkActiveNow &&
            !clonePackageEnabled &&
            smaliCountNow == 0 &&
            payloadCountNow == 0 &&
            surgeonCountNow == 0 &&
            attachedScriptName.isNullOrBlank() &&
            gadgetConfig.trim() == defaultConfig.trim()

        val detectedAbisText = inspectionReport?.abis?.takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "auto"
        val launchItems = buildList {
            add(
                stringResource(R.string.workshop_metric_source) to when (selectedTab) {
                    2 -> summaryBuiltin
                    1 -> fridaLocalPath.substringAfterLast('/').ifBlank { summaryLocal }
                    else -> "Frida v${fridaVersion.ifBlank { "17.7.3" }}"
                }
            )
            add(
                stringResource(R.string.workshop_metric_arch) to when {
                    selectedTab == 2 -> "armeabi-v7a"
                    archMode == 0 -> "auto ($detectedAbisText)"
                    else -> selectedArchitectures.joinToString(", ").ifBlank { "auto" }
                }
            )
            add(stringResource(R.string.workshop_metric_library) to customSoName.ifBlank { "libfrida-gadget.so" })
            if (enableDebuggable) add("Debuggable" to "enabled")
            if (networkActiveNow) add("Network / SSL Kit" to "active")
            if (clonePackageEnabled) add("Deep Clone" to clonePackageSuffix.ifBlank { ".gadget" })
            if (smaliCountNow > 0) add("Smali Patcher" to "$smaliCountNow rules")
            if (payloadCountNow > 0) add("Payload Lab" to "$payloadCountNow rules")
            if (surgeonCountNow > 0) add("Manifest Surgeon" to "$surgeonCountNow ops")
            if (!attachedScriptName.isNullOrBlank()) add("JS Script" to attachedScriptName.orEmpty())
            add("Turbo Streaming" to "zero-unpack · 16KB align")
        }

        LaunchVerifyOverlay(
            appLabel = targetIconSnap.appLabel,
            packageName = inspectionReport?.packageName?.ifBlank { targetIconSnap.packageName }
                ?: targetIconSnap.packageName,
            originalIcon = targetIconSnap.originalIcon,
            customIcon = targetIconSnap.customIcon,
            isSmartAutoMode = isSmartAutoMode,
            items = launchItems,
            onLaunchBuild = {
                launchOverlayApkPath = null
                writeConfigAndStart(activeLaunchPath)
            }
        )
    }

    if (showProfilesSheet) {
        val profileSavedMsg = stringResource(R.string.profile_saved)
        val profileAppliedMsg = stringResource(R.string.profile_applied)
        ProfilesBottomSheet(
            profiles = savedProfiles,
            onSaveProfile = { name ->
                val newProfile = PatchProfile(
                    id = "",
                    name = name,
                    sourceType = selectedTab,
                    fridaVersion = fridaVersion,
                    soName = customSoName.ifBlank { "libfrida-gadget.so" },
                    archMode = archMode,
                    selectedArchs = selectedArchitectures.toList(),
                    forceExtractNativeLibs = forceExtractNativeLibs,
                    enableDebuggable = enableDebuggable,
                    jsonConfig = gadgetConfig
                )
                savedProfiles = PatchStorage.saveProfile(context, newProfile)
                coroutineScope.launch { snackbarHostState.showSnackbar(profileSavedMsg) }
            },
            onApplyProfile = { profile ->
                selectedTab = profile.sourceType.coerceIn(0, 2)
                fridaVersion = profile.fridaVersion
                customSoName = profile.soName
                archMode = profile.archMode.coerceIn(0, 1)
                selectedArchitectures.clear()
                selectedArchitectures.addAll(profile.selectedArchs)
                forceExtractNativeLibs = profile.forceExtractNativeLibs
                enableDebuggable = profile.enableDebuggable
                if (profile.jsonConfig.isNotBlank()) gadgetConfig = profile.jsonConfig
                context.getSharedPreferences(PREFS_NAME, 0).edit()
                    .putBoolean(KEY_FORCE_EXTRACT_LIBS, forceExtractNativeLibs)
                    .putBoolean(KEY_ENABLE_DEBUGGABLE, enableDebuggable)
                    .apply()
                showProfilesSheet = false
                coroutineScope.launch { snackbarHostState.showSnackbar(profileAppliedMsg) }
            },
            onDeleteProfile = { id ->
                savedProfiles = PatchStorage.deleteProfile(context, id)
            },
            onDismiss = { showProfilesSheet = false }
        )
    }

    if (showInspectorSheet) {
        ApkInspectorBottomSheet(
            report = inspectionReport,
            isLoading = isInspecting,
            onStartPatching = { preferredClass, preferredHook, safeWrapper ->
                showInspectorSheet = false
                val targetPath = inspectedApkPath ?: return@ApkInspectorBottomSheet
                val classFile = File(context.cacheDir, "gadget_preferred_class.txt")
                if (!preferredClass.isNullOrBlank()) {
                    classFile.writeText(preferredClass)
                } else if (classFile.exists()) {
                    classFile.delete()
                }
                File(context.cacheDir, "gadget_preferred_hook.txt").writeText(preferredHook)
                File(context.cacheDir, "gadget_safe_wrapper.txt").writeText(safeWrapper.toString())
                writeConfigAndStart(targetPath)
            },
            onQueueXRayDeletes = { paths ->
                val newEntries = paths.mapNotNull { raw ->
                    val norm = PayloadLabEngine.normalizeOverlayPath(raw) ?: return@mapNotNull null
                    if (payloadLabConfig.overlays.any { it.targetPath == norm && it.action == PayloadLabEngine.OverlayAction.DELETE }) {
                        null
                    } else {
                        PayloadLabEngine.OverlayEntry(
                            id = java.util.UUID.randomUUID().toString(),
                            targetPath = norm,
                            storedPath = "",
                            action = PayloadLabEngine.OverlayAction.DELETE
                        )
                    }
                }
                if (newEntries.isNotEmpty()) {
                    val updated = payloadLabConfig.copy(overlays = payloadLabConfig.overlays + newEntries)
                    payloadLabConfig = updated
                    PayloadLabEngine.saveConfig(payloadLabConfigFile, updated)
                    coroutineScope.launch {
                        snackbarHostState.showSnackbar("Queued ${newEntries.size} file(s) for removal")
                    }
                }
            },
            onDismiss = { showInspectorSheet = false }
        )
    }

    if (showQuickRecipesSheet) {
        QuickRecipesSheet(
            recipes = quickRecipes,
            onSaveCurrent = { name ->
                val recipe = QuickRecipesStore.QuickRecipe(
                    name = name,
                    sourceType = selectedTab,
                    soName = customSoName.ifBlank { "libfrida-gadget.so" },
                    fridaVersion = fridaVersion,
                    archMode = archMode,
                    selectedArchs = selectedArchitectures.toList(),
                    forceExtractNativeLibs = forceExtractNativeLibs,
                    enableDebuggable = enableDebuggable,
                    trustUserCerts = trustUserCerts,
                    autoSslUnpin = autoSslUnpin,
                    cloneEnabled = clonePackageEnabled,
                    cloneSuffix = clonePackageSuffix,
                    cloneLabel = cloneAppLabel,
                    cloneStripSharedUid = cloneStripSharedUid,
                    cloneIsolateTask = cloneIsolateTask
                )
                quickRecipes = QuickRecipesStore.save(context, recipe)
            },
            onApplyRecipe = { recipe ->
                selectedTab = recipe.sourceType
                customSoName = recipe.soName
                fridaVersion = recipe.fridaVersion
                archMode = recipe.archMode
                selectedArchitectures.clear()
                selectedArchitectures.addAll(recipe.selectedArchs)
                forceExtractNativeLibs = recipe.forceExtractNativeLibs
                enableDebuggable = recipe.enableDebuggable
                trustUserCerts = recipe.trustUserCerts
                autoSslUnpin = recipe.autoSslUnpin
                clonePackageEnabled = recipe.cloneEnabled
                clonePackageSuffix = recipe.cloneSuffix
                cloneAppLabel = recipe.cloneLabel
                cloneStripSharedUid = recipe.cloneStripSharedUid
                cloneIsolateTask = recipe.cloneIsolateTask
                coroutineScope.launch {
                    snackbarHostState.showSnackbar(configLoadedMsg)
                }
            },
            onDeleteRecipe = { id ->
                quickRecipes = QuickRecipesStore.delete(context, id)
            },
            onDismiss = { showQuickRecipesSheet = false }
        )
    }

    if (showWorkshopLabSheet) {
        ScriptProxyLabSheet(
            onDismiss = { showWorkshopLabSheet = false },
            onScriptAttached = { fileName ->
                attachedScriptName = fileName
                attachedScriptSizeBytes = cachedScriptFile.takeIf { it.exists() }?.length() ?: 0L
            }
        )
    }

    if (showWorkshopShizukuSheet) {
        ShizukuControlSheet(
            initialPackageName = inspectionReport?.packageName.orEmpty(),
            onDismiss = {
                showWorkshopShizukuSheet = false
                workshopShizukuStatus = ShizukuBridge.detectStatus(context)
            }
        )
    }

    if (showConfigBuilderSheet) {
        GadgetConfigBuilderSheet(
            currentConfigJson = gadgetConfig,
            soName = customSoName.ifBlank { "libfrida-gadget.so" },
            attachedScriptName = attachedScriptName,
            attachedScriptSizeBytes = attachedScriptSizeBytes,
            onPickScript = {
                scriptLauncher.launch(arrayOf("text/*", "application/javascript", "application/x-javascript", "application/octet-stream", "*/*"))
            },
            onClearScript = {
                if (cachedScriptFile.exists()) cachedScriptFile.delete()
                attachedScriptName = null
                attachedScriptSizeBytes = 0L
                context.getSharedPreferences(PREFS_NAME, 0)
                    .edit()
                    .remove(KEY_ATTACHED_SCRIPT_NAME)
                    .apply()
            },
            onScriptSaved = { name, sizeBytes ->
                attachedScriptName = name
                attachedScriptSizeBytes = sizeBytes
                context.getSharedPreferences(PREFS_NAME, 0)
                    .edit()
                    .putString(KEY_ATTACHED_SCRIPT_NAME, name)
                    .apply()
            },
            onApply = { newJson ->
                gadgetConfig = newJson
                context.getSharedPreferences(PREFS_NAME, 0)
                    .edit()
                    .putString(KEY_GADGET_CONFIG, newJson)
                    .apply()
                showConfigBuilderSheet = false
                coroutineScope.launch { snackbarHostState.showSnackbar(configAppliedMsg) }
            },
            onDismiss = { showConfigBuilderSheet = false }
        )
    }

    if (showNetworkKitSheet) {
        NetworkKitSheet(
            initialDomainsText = nscDomainsText,
            initialAutoUnpin = autoSslUnpin,
            onDismiss = {
                hasCustomCaCert = File(context.filesDir, "certs/gadgeter_ca.pem").let { it.exists() && it.length() > 0L }
                showNetworkKitSheet = false
            },
            onSave = { domains, unpin, hasCa ->
                nscDomainsText = domains
                autoSslUnpin = unpin
                hasCustomCaCert = hasCa
                if (hasCa || domains.isNotBlank() || unpin) {
                    trustUserCerts = true
                }
                context.getSharedPreferences(PREFS_NAME, 0)
                    .edit()
                    .putString(KEY_NSC_DOMAINS, domains)
                    .putBoolean(KEY_AUTO_SSL_UNPIN, unpin)
                    .putBoolean(KEY_TRUST_USER_CERTS, trustUserCerts)
                    .apply()
                showNetworkKitSheet = false
                coroutineScope.launch { snackbarHostState.showSnackbar(configAppliedMsg) }
            }
        )
    }

    if (showDeepCloneSheet) {
        DeepCloneStudioSheet(
            initialState = DeepCloneFormState(
                appLabel = cloneAppLabel,
                versionName = cloneVersionName,
                versionCode = cloneVersionCode,
                stripSharedUserId = cloneStripSharedUid,
                isolateTaskProcess = cloneIsolateTask,
                iconBadgeText = cloneIconBadge,
                iconTintArgb = cloneIconTint,
                hasCustomIcon = hasCustomCloneIcon
            ),
            onDismiss = {
                hasCustomCloneIcon = File(context.filesDir, "clone/custom_icon.png").let { it.exists() && it.length() > 0L }
                showDeepCloneSheet = false
            },
            onApply = { updated ->
                cloneAppLabel = updated.appLabel
                cloneVersionName = updated.versionName
                cloneVersionCode = updated.versionCode
                cloneStripSharedUid = updated.stripSharedUserId
                cloneIsolateTask = updated.isolateTaskProcess
                cloneIconBadge = updated.iconBadgeText
                cloneIconTint = updated.iconTintArgb
                hasCustomCloneIcon = updated.hasCustomIcon
                if (updated.hasCustomIcon || updated.appLabel.isNotBlank() ||
                    updated.versionName.isNotBlank() || updated.versionCode.isNotBlank()
                ) {
                    clonePackageEnabled = true
                }
                context.getSharedPreferences(PREFS_NAME, 0).edit().apply {
                    putBoolean(KEY_CLONE_ENABLED, clonePackageEnabled)
                    putString(KEY_CLONE_LABEL, updated.appLabel)
                    putString(KEY_CLONE_VERSION_NAME, updated.versionName)
                    putString(KEY_CLONE_VERSION_CODE, updated.versionCode)
                    putBoolean(KEY_CLONE_STRIP_UID, updated.stripSharedUserId)
                    putBoolean(KEY_CLONE_ISOLATE_TASK, updated.isolateTaskProcess)
                    putString(KEY_CLONE_ICON_BADGE, updated.iconBadgeText)
                    if (updated.iconTintArgb != null) putInt(KEY_CLONE_ICON_TINT, updated.iconTintArgb)
                    else remove(KEY_CLONE_ICON_TINT)
                    apply()
                }
                showDeepCloneSheet = false
                coroutineScope.launch { snackbarHostState.showSnackbar(configAppliedMsg) }
            }
        )
    }

    if (showSmaliPatcherSheet) {
        SmaliPatcherSheet(
            initialConfig = smaliPatchConfig,
            onDismiss = { showSmaliPatcherSheet = false },
            onSave = { updated ->
                smaliPatchConfig = updated
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        SmaliPatchEngine.saveConfig(smaliPatchConfigFile, updated)
                    }
                    showSmaliPatcherSheet = false
                    snackbarHostState.showSnackbar(configAppliedMsg)
                }
            }
        )
    }

    if (showPayloadLabSheet) {
        PayloadLabSheet(
            initialConfig = payloadLabConfig,
            onDismiss = { showPayloadLabSheet = false },
            onSave = { updated ->
                payloadLabConfig = updated
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        PayloadLabEngine.saveConfig(payloadLabConfigFile, updated)
                    }
                    showPayloadLabSheet = false
                    snackbarHostState.showSnackbar(configAppliedMsg)
                }
            }
        )
    }

    if (showManifestSurgeonSheet) {
        ManifestSurgeonSheet(
            initialConfig = manifestSurgeonConfig,
            onDismiss = { showManifestSurgeonSheet = false },
            onSave = { updated ->
                manifestSurgeonConfig = updated
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        ManifestSurgeonEngine.saveConfig(manifestSurgeonConfigFile, updated)
                    }
                    showManifestSurgeonSheet = false
                    snackbarHostState.showSnackbar(configAppliedMsg)
                }
            }
        )
    }

    if (showRecipeBatchSheet) {
        RecipeAndBatchSheet(
            buildCurrentBundle = { name, desc ->
                val caBytes = File(context.filesDir, "certs/gadgeter_ca.pem")
                    .takeIf { it.exists() && it.isFile && it.length() > 0L }
                    ?.let { runCatching { it.readBytes() }.getOrNull() }
                val iconBytes = File(context.filesDir, "clone/custom_icon.png")
                    .takeIf { it.exists() && it.isFile && it.length() > 0L }
                    ?.let { runCatching { it.readBytes() }.getOrNull() }
                val scriptText = cachedScriptFile
                    .takeIf { it.exists() && it.isFile && it.length() > 0L }
                    ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
                    .orEmpty()
                GpackRecipeEngine.RecipeBundle(
                    meta = GpackRecipeEngine.RecipeMeta(
                        name = name,
                        description = desc,
                        sourceType = selectedTab,
                        fridaVersion = fridaVersion,
                        rawSoName = customSoName.ifBlank { "libfrida-gadget.so" },
                        archMode = archMode,
                        manualArchs = selectedArchitectures.toList(),
                        forceExtractNativeLibs = forceExtractNativeLibs,
                        enableDebuggable = enableDebuggable,
                        trustUserCerts = trustUserCerts,
                        nscDomainsText = nscDomainsText,
                        autoSslUnpin = autoSslUnpin,
                        clonePackageEnabled = clonePackageEnabled,
                        clonePackageSuffix = clonePackageSuffix,
                        cloneAppLabel = cloneAppLabel,
                        cloneVersionName = cloneVersionName,
                        cloneVersionCode = cloneVersionCode,
                        cloneStripSharedUid = cloneStripSharedUid,
                        cloneIsolateTask = cloneIsolateTask,
                        cloneIconBadge = cloneIconBadge,
                        cloneIconTintArgb = cloneIconTint,
                        attachedScriptName = attachedScriptName.orEmpty()
                    ),
                    gadgetConfigJson = gadgetConfig,
                    scriptCode = scriptText,
                    customCaPem = caBytes,
                    cloneIconPngBytes = iconBytes,
                    smaliConfig = smaliPatchConfig,
                    payloadConfig = payloadLabConfig,
                    surgeonConfig = manifestSurgeonConfig
                )
            },
            onApplyImportedBundle = { imported ->
                val b = imported.bundle
                val m = b.meta
                selectedTab = m.sourceType.coerceIn(0, 2)
                fridaVersion = m.fridaVersion
                customSoName = m.rawSoName
                archMode = m.archMode.coerceIn(0, 1)
                selectedArchitectures.clear()
                selectedArchitectures.addAll(m.manualArchs)
                if (b.gadgetConfigJson.isNotBlank()) gadgetConfig = b.gadgetConfigJson
                forceExtractNativeLibs = m.forceExtractNativeLibs
                enableDebuggable = m.enableDebuggable
                trustUserCerts = m.trustUserCerts
                nscDomainsText = m.nscDomainsText
                autoSslUnpin = m.autoSslUnpin
                clonePackageEnabled = m.clonePackageEnabled
                clonePackageSuffix = m.clonePackageSuffix
                cloneAppLabel = m.cloneAppLabel
                cloneVersionName = m.cloneVersionName
                cloneVersionCode = m.cloneVersionCode
                cloneStripSharedUid = m.cloneStripSharedUid
                cloneIsolateTask = m.cloneIsolateTask
                cloneIconBadge = m.cloneIconBadge
                cloneIconTint = m.cloneIconTintArgb
                smaliPatchConfig = b.smaliConfig
                payloadLabConfig = b.payloadConfig
                manifestSurgeonConfig = b.surgeonConfig

                val hasImportedCa = b.customCaPem != null && b.customCaPem.isNotEmpty()
                val hasImportedIcon = b.cloneIconPngBytes != null && b.cloneIconPngBytes.isNotEmpty()
                val hasImportedScript = b.scriptCode.isNotBlank()
                if (hasImportedCa) hasCustomCaCert = true
                if (hasImportedIcon) hasCustomCloneIcon = true
                if (hasImportedScript) {
                    attachedScriptName = m.attachedScriptName.ifBlank { "script.js" }
                    attachedScriptSizeBytes = b.scriptCode.toByteArray(Charsets.UTF_8).size.toLong()
                }
                coroutineScope.launch {
                    withContext(Dispatchers.IO) {
                        if (hasImportedCa) {
                            val caFile = File(context.filesDir, "certs/gadgeter_ca.pem")
                            caFile.parentFile?.mkdirs()
                            caFile.writeBytes(b.customCaPem!!)
                        }
                        if (hasImportedIcon) {
                            val iconFile = File(context.filesDir, "clone/custom_icon.png")
                            iconFile.parentFile?.mkdirs()
                            iconFile.writeBytes(b.cloneIconPngBytes!!)
                        }
                        if (hasImportedScript) {
                            cachedScriptFile.writeText(b.scriptCode, Charsets.UTF_8)
                        }
                        SmaliPatchEngine.saveConfig(smaliPatchConfigFile, b.smaliConfig)
                        PayloadLabEngine.saveConfig(payloadLabConfigFile, b.payloadConfig)
                        ManifestSurgeonEngine.saveConfig(manifestSurgeonConfigFile, b.surgeonConfig)
                        context.getSharedPreferences(PREFS_NAME, 0).edit().apply {
                            putString(KEY_GADGET_CONFIG, gadgetConfig)
                            putBoolean(KEY_FORCE_EXTRACT_LIBS, forceExtractNativeLibs)
                            putBoolean(KEY_ENABLE_DEBUGGABLE, enableDebuggable)
                            putBoolean(KEY_TRUST_USER_CERTS, trustUserCerts)
                            putString(KEY_NSC_DOMAINS, nscDomainsText)
                            putBoolean(KEY_AUTO_SSL_UNPIN, autoSslUnpin)
                            putBoolean(KEY_CLONE_ENABLED, clonePackageEnabled)
                            putString(KEY_CLONE_SUFFIX, clonePackageSuffix)
                            putString(KEY_CLONE_LABEL, cloneAppLabel)
                            putString(KEY_CLONE_VERSION_NAME, cloneVersionName)
                            putString(KEY_CLONE_VERSION_CODE, cloneVersionCode)
                            putBoolean(KEY_CLONE_STRIP_UID, cloneStripSharedUid)
                            putBoolean(KEY_CLONE_ISOLATE_TASK, cloneIsolateTask)
                            putString(KEY_CLONE_ICON_BADGE, cloneIconBadge)
                            if (cloneIconTint != null) putInt(KEY_CLONE_ICON_TINT, cloneIconTint!!)
                            else remove(KEY_CLONE_ICON_TINT)
                            if (!attachedScriptName.isNullOrBlank()) putString(KEY_ATTACHED_SCRIPT_NAME, attachedScriptName)
                            apply()
                        }
                        flushCurrentConfigToCache()
                    }
                    snackbarHostState.showSnackbar(configAppliedMsg)
                }
            },
            onFlushCurrentConfigToCache = { flushCurrentConfigToCache() },
            onDismiss = { showRecipeBatchSheet = false }
        )
    }

    if (showRuntimeCompanionSheet) {
        val latestPkg = remember {
            PatchStorage.getLatestReport(context)?.packageName.orEmpty()
        }
        RuntimeCompanionSheet(
            gadgetConfigJson = gadgetConfig,
            initialPackageName = latestPkg,
            scriptFileName = attachedScriptName ?: "hook.js",
            onDismiss = { showRuntimeCompanionSheet = false }
        )
    }
}

@Composable
private fun SlidingSegmentedTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp)
        ) {
            val tabCount = tabs.size.coerceAtLeast(1)
            val tabWidth = maxWidth / tabCount
            val indicatorOffset by animateDpAsState(
                targetValue = tabWidth * selectedIndex,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                label = "tabIndicatorOffset"
            )

            // Smoothly gliding solid black active pill
            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(tabWidth)
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )

            Row(modifier = Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { index, title ->
                    val isSelected = selectedIndex == index
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        animationSpec = tween(180),
                        label = "tabTextColor"
                    )
                    val testTag = when (index) {
                        0 -> "source_remote_tab"
                        1 -> "source_manual_tab"
                        else -> "source_builtin_tab"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .testTag(testTag)
                            .clickable { onSelect(index) }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 15.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArchToggleButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.surfaceVariant,
        animationSpec = tween(180),
        label = "archBg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.outline,
        animationSpec = tween(180),
        label = "archBorder"
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary
        else MaterialTheme.colorScheme.onSurface,
        animationSpec = tween(180),
        label = "archContent"
    )

    Surface(
        onClick = onClick,
        interactionSource = interactionSource,
        modifier = modifier
            .heightIn(min = 48.dp)
            .pressScale(interactionSource),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(width = 1.dp, color = borderColor)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            AnimatedVisibility(
                visible = selected,
                enter = scaleIn(spring(dampingRatio = 0.6f)) + fadeIn(),
                exit = fadeOut(tween(120))
            ) {
                Row {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
