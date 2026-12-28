package top.wsdx233.gadgeter.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ManifestRadarParser
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.theme.AmberWarning
import top.wsdx233.gadgeter.ui.theme.AmberWarningContainer
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccess
import top.wsdx233.gadgeter.ui.theme.EmeraldSuccessContainer
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale

private enum class RadarFilter {
    ALL, EXPORTED, ACTIVITY, SERVICE, RECEIVER, PROVIDER, PERMISSIONS, DEEPLINKS
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManifestRadarSheet(
    apkFile: File,
    onSelectTargetClass: ((String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var report by remember(apkFile) { mutableStateOf<ManifestRadarParser.RadarReport?>(null) }
    var loading by remember(apkFile) { mutableStateOf(true) }
    var filter by remember(apkFile) { mutableStateOf(RadarFilter.ALL) }
    var query by remember(apkFile) { mutableStateOf("") }
    val copiedMsg = stringResource(R.string.radar_copied)

    LaunchedEffect(apkFile) {
        loading = true
        report = withContext(Dispatchers.IO) { ManifestRadarParser.parseFromApk(apkFile) }
        loading = false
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
                .fillMaxHeight(0.92f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.radar_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    report?.let { r ->
                        Text(
                            text = "${r.components.size} comp · ${r.exportedCount} exp · ${r.permissions.size} perm",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("radar_close_button")) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.radar_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("radar_search_input")
            )

            Spacer(modifier = Modifier.height(8.dp))

            val chipLabels = listOf(
                RadarFilter.ALL to stringResource(R.string.elf_abi_all),
                RadarFilter.EXPORTED to stringResource(R.string.radar_tab_exported),
                RadarFilter.ACTIVITY to "ACT",
                RadarFilter.SERVICE to "SRV",
                RadarFilter.RECEIVER to "RCV",
                RadarFilter.PROVIDER to "PRV",
                RadarFilter.PERMISSIONS to stringResource(R.string.radar_tab_perms),
                RadarFilter.DEEPLINKS to stringResource(R.string.radar_tab_links)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                chipLabels.forEach { (f, label) ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                        )
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            val current = report
            when {
                loading || current == null -> {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                current.error != null -> {
                    Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text(current.error, color = MaterialTheme.colorScheme.error)
                    }
                }
                filter == RadarFilter.PERMISSIONS -> {
                    val q = query.trim().lowercase(Locale.US)
                    val perms = remember(current.permissions, q) {
                        if (q.isEmpty()) current.permissions
                        else current.permissions.filter { it.name.lowercase(Locale.US).contains(q) }
                    }
                    GroupedCard(modifier = Modifier.weight(1f)) {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(perms) { idx, p ->
                                val (bg, fg, tag) = when (p.level) {
                                    ManifestRadarParser.PermissionLevel.DANGEROUS ->
                                        Triple(AmberWarningContainer, AmberWarning, "HIGH")
                                    ManifestRadarParser.PermissionLevel.SENSITIVE ->
                                        Triple(MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.error, "SPEC")
                                    ManifestRadarParser.PermissionLevel.NORMAL ->
                                        Triple(EmeraldSuccessContainer, EmeraldSuccess, "NORM")
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 50.dp)
                                        .clickable {
                                            copyText(context, p.name, copiedMsg)
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(shape = RoundedCornerShape(5.dp), color = bg) {
                                        Text(
                                            text = tag,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = fg,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = p.shortName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = p.name,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (idx < perms.lastIndex) GroupedDivider()
                            }
                        }
                    }
                }
                filter == RadarFilter.DEEPLINKS -> {
                    val q = query.trim().lowercase(Locale.US)
                    val links = remember(current.deepLinks, q) {
                        if (q.isEmpty()) current.deepLinks
                        else current.deepLinks.filter { it.lowercase(Locale.US).contains(q) }
                    }
                    if (links.isEmpty()) {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.radar_no_links),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        GroupedCard(modifier = Modifier.weight(1f)) {
                            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                                itemsIndexed(links) { idx, link ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 50.dp)
                                            .clickable { copyText(context, link, copiedMsg) }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = link,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    if (idx < links.lastIndex) GroupedDivider()
                                }
                            }
                        }
                    }
                }
                else -> {
                    val q = query.trim().lowercase(Locale.US)
                    val comps = remember(current.components, filter, q) {
                        current.components.filter { c ->
                            val matchesTab = when (filter) {
                                RadarFilter.ALL -> true
                                RadarFilter.EXPORTED -> c.exported
                                RadarFilter.ACTIVITY -> c.kind == ManifestRadarParser.ComponentKind.ACTIVITY
                                RadarFilter.SERVICE -> c.kind == ManifestRadarParser.ComponentKind.SERVICE
                                RadarFilter.RECEIVER -> c.kind == ManifestRadarParser.ComponentKind.RECEIVER
                                RadarFilter.PROVIDER -> c.kind == ManifestRadarParser.ComponentKind.PROVIDER
                                else -> true
                            }
                            matchesTab && (q.isEmpty() || c.name.lowercase(Locale.US).contains(q))
                        }
                    }
                    GroupedCard(modifier = Modifier.weight(1f)) {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(comps) { idx, comp ->
                                val kindTag = when (comp.kind) {
                                    ManifestRadarParser.ComponentKind.APPLICATION -> "APP"
                                    ManifestRadarParser.ComponentKind.ACTIVITY -> if (comp.isLauncher) "LAUNCH" else "ACT"
                                    ManifestRadarParser.ComponentKind.SERVICE -> "SRV"
                                    ManifestRadarParser.ComponentKind.RECEIVER -> "RCV"
                                    ManifestRadarParser.ComponentKind.PROVIDER -> "PRV"
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 54.dp)
                                        .clickable {
                                            if (onSelectTargetClass != null &&
                                                (comp.kind == ManifestRadarParser.ComponentKind.APPLICATION ||
                                                    comp.kind == ManifestRadarParser.ComponentKind.ACTIVITY ||
                                                    comp.kind == ManifestRadarParser.ComponentKind.PROVIDER)
                                            ) {
                                                onSelectTargetClass(comp.targetActivity ?: comp.name)
                                                onDismiss()
                                            } else {
                                                copyText(context, comp.name, copiedMsg)
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(5.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
                                    ) {
                                        Text(
                                            text = kindTag,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = comp.shortName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val sub = buildString {
                                            append(comp.name)
                                            if (!comp.authorities.isNullOrBlank()) append(" · auth:${comp.authorities}")
                                        }
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (comp.exported) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Surface(
                                            shape = RoundedCornerShape(5.dp),
                                            color = AmberWarningContainer
                                        ) {
                                            Text(
                                                text = "EXP",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = AmberWarning,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                if (idx < comps.lastIndex) GroupedDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyText(context: Context, text: String, toastMsg: String) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText("Gadgeter", text))
    Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
}
