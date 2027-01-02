package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.BundletoolInspectorEngine
import top.wsdx233.gadgeter.patcher.JadxDecompilerEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.SoraCodeSurface
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.ConsoleBackground
import top.wsdx233.gadgeter.ui.theme.CoralError
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File

@Composable
fun JadxJavaLabTabContent(
    apkFile: File,
    preferredPackage: String
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var session by remember(apkFile.absolutePath) { mutableStateOf<JadxDecompilerEngine.DecompilerSession?>(null) }
    var bundleSummary by remember(apkFile.absolutePath) { mutableStateOf<BundletoolInspectorEngine.BundleSummary?>(null) }
    var loadingSession by remember(apkFile.absolutePath) { mutableStateOf(true) }
    var errorMessage by remember(apkFile.absolutePath) { mutableStateOf<String?>(null) }

    var searchQuery by remember(apkFile.absolutePath) { mutableStateOf("") }
    var selectedClass by remember(apkFile.absolutePath) { mutableStateOf<String?>(null) }
    var decompiledCode by remember(apkFile.absolutePath) { mutableStateOf<String?>(null) }
    var loadingCode by remember(apkFile.absolutePath) { mutableStateOf(false) }
    var wrapCode by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(apkFile.absolutePath) {
        loadingSession = true
        errorMessage = null
        val loadedBundle = withContext(Dispatchers.IO) {
            BundletoolInspectorEngine.inspect(apkFile, fallbackPackageName = preferredPackage)
        }
        bundleSummary = loadedBundle

        val result = withContext(Dispatchers.IO) {
            JadxDecompilerEngine.openSession(apkFile, context.cacheDir, preferredPackage)
        }
        result.onSuccess { session = it }
            .onFailure { errorMessage = it.message ?: it::class.java.simpleName }
        loadingSession = false
    }

    DisposableEffect(session) {
        val current = session
        onDispose {
            current?.close()
        }
    }

    LaunchedEffect(selectedClass, session) {
        val target = selectedClass ?: run {
            decompiledCode = null
            return@LaunchedEffect
        }
        val activeSession = session ?: return@LaunchedEffect
        loadingCode = true
        copiedFeedback = false
        decompiledCode = withContext(Dispatchers.IO) {
            activeSession.decompileClass(target)
        }
        loadingCode = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // JADX + Bundletool Header Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = ConsoleBackground,
            border = BorderStroke(1.dp, EmeraldSuccess.copy(alpha = 0.28f))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "JADX 1.5.6 · BUNDLETOOL",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldSuccess
                    )
                    val subtitle = when {
                        loadingSession -> stringResource(R.string.jadx_loading_classes)
                        session != null -> "${session!!.totalClasses} classes indexed"
                        else -> errorMessage ?: stringResource(R.string.jadx_empty)
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = JetBrainsMonoFontFamily,
                        color = Color(0xFFB5C0CA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                bundleSummary?.let { bs ->
                    val badgeColor = if (bs.deviceAbiCompatible) EmeraldSuccess else AmberWarning
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = badgeColor.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "${bs.formatLabel} · ${if (bs.deviceAbiCompatible) "ABI OK" else "ABI !"}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (loadingSession) {
            Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(strokeWidth = 2.dp)
            }
            return@Column
        }

        val activeSession = session
        if (activeSession == null) {
            Text(
                text = errorMessage ?: stringResource(R.string.jadx_empty),
                style = MaterialTheme.typography.bodySmall,
                color = CoralError
            )
            return@Column
        }

        if (selectedClass != null) {
            // Single-class decompiled Java source view via Sora Editor
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { selectedClass = null },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("jadx_back_to_list")
                ) {
                    Text(stringResource(R.string.jadx_back_list), maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        decompiledCode?.let {
                            clipboard.setText(AnnotatedString(it))
                            copiedFeedback = true
                        }
                    },
                    enabled = !decompiledCode.isNullOrBlank(),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("jadx_copy_java_btn")
                ) {
                    Text(
                        text = stringResource(if (copiedFeedback) R.string.jadx_copied else R.string.jadx_copy_java),
                        maxLines = 1
                    )
                }
                FilterChip(
                    selected = wrapCode,
                    onClick = { wrapCode = !wrapCode },
                    label = { Text(stringResource(R.string.res_studio_wrap), maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }

            Text(
                text = selectedClass.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                fontFamily = JetBrainsMonoFontFamily,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (loadingCode) {
                Box(modifier = Modifier.fillMaxWidth().padding(28.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 2.dp)
                }
            } else {
                SoraCodeSurface(
                    code = decompiledCode.orEmpty(),
                    height = 400.dp,
                    editable = false,
                    wordWrap = wrapCode,
                    modifier = Modifier.testTag("jadx_java_editor")
                )
            }
        } else {
            // Searchable class browser
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.jadx_search_hint)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("jadx_class_search")
            )

            val list = remember(activeSession, searchQuery) {
                activeSession.listClasses(searchQuery)
            }
            if (list.isEmpty()) {
                Text(
                    text = stringResource(R.string.jadx_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            } else {
                GroupedCard(modifier = Modifier.fillMaxWidth().testTag("jadx_class_list")) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        list.take(80).forEachIndexed { idx, cls ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { selectedClass = cls.fullName }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = cls.shortName,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (cls.packageName.isNotBlank()) {
                                    Text(
                                        text = cls.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (idx < list.take(80).lastIndex) GroupedDivider()
                        }
                    }
                }
            }
        }
    }
}
