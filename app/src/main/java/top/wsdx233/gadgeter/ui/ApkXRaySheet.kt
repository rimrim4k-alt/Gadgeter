package top.wsdx233.gadgeter.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.wsdx233.gadgeter.R
import top.wsdx233.gadgeter.patcher.ApkXRayAnalyzer
import top.wsdx233.gadgeter.patcher.TurboStreamingEngine
import top.wsdx233.gadgeter.ui.components.GroupedCard
import top.wsdx233.gadgeter.ui.components.GroupedDivider
import top.wsdx233.gadgeter.ui.components.WrapFlowRow
import top.wsdx233.gadgeter.ui.theme.JetBrainsMonoFontFamily
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkXRaySheet(
    apkFile: File,
    onQueueDeletes: ((List<String>) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var report by remember(apkFile) { mutableStateOf<ApkXRayAnalyzer.XRayReport?>(null) }
    var loading by remember(apkFile) { mutableStateOf(true) }
    var selectedCategory by remember(apkFile) { mutableStateOf<ApkXRayAnalyzer.Category?>(null) }
    val selectedForDelete = remember(apkFile) { mutableStateListOf<String>() }

    LaunchedEffect(apkFile) {
        loading = true
        report = withContext(Dispatchers.IO) { ApkXRayAnalyzer.analyze(apkFile) }
        loading = false
    }

    val catLabels = mapOf(
        ApkXRayAnalyzer.Category.DEX to "DEX",
        ApkXRayAnalyzer.Category.NATIVE_LIBS to "SO / LIB",
        ApkXRayAnalyzer.Category.ASSETS to "ASSETS",
        ApkXRayAnalyzer.Category.RESOURCES to "RES",
        ApkXRayAnalyzer.Category.MEDIA to "MEDIA",
        ApkXRayAnalyzer.Category.OTHER to "OTHER"
    )

    val catColors = listOf(
        MaterialTheme.colorScheme.primary,
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.56f),
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
        MaterialTheme.colorScheme.outlineVariant
    )

    fun colorForCategory(cat: ApkXRayAnalyzer.Category): Color = when (cat) {
        ApkXRayAnalyzer.Category.NATIVE_LIBS -> catColors[0]
        ApkXRayAnalyzer.Category.DEX -> catColors[1]
        ApkXRayAnalyzer.Category.MEDIA -> catColors[2]
        ApkXRayAnalyzer.Category.ASSETS -> catColors[3]
        ApkXRayAnalyzer.Category.RESOURCES -> catColors[4]
        ApkXRayAnalyzer.Category.OTHER -> catColors[5]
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
                        text = stringResource(R.string.xray_title),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    report?.let { r ->
                        Text(
                            text = "${r.totalEntries} entries · ${TurboStreamingEngine.formatBytes(r.archiveFileBytes)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = JetBrainsMonoFontFamily,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                IconButton(onClick = onDismiss, modifier = Modifier.testTag("xray_close_button")) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cancel),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            val current = report
            when {
                loading || current == null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                }
                current.error != null -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(current.error, color = MaterialTheme.colorScheme.error)
                    }
                }
                else -> {
                    // Monochrome Proportional Treemap Strip
                    GroupedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val totalBytes = current.totalCompressedBytes.coerceAtLeast(1L).toFloat()
                            val gapPx = 3.dp
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(74.dp)
                            ) {
                                val gap = gapPx.toPx()
                                val w = size.width
                                val h = size.height
                                // Two-row proportional strip treemap (largest 2 on top, rest on bottom)
                                val topSlices = current.categories.take(2)
                                val botSlices = current.categories.drop(2)
                                val topRatio = if (botSlices.isEmpty()) 1f
                                else (topSlices.sumOf { it.compressedBytes }.toFloat() / totalBytes).coerceIn(0.45f, 0.72f)
                                val topH = (h - if (botSlices.isNotEmpty()) gap else 0f) * topRatio

                                fun drawRow(slices: List<ApkXRayAnalyzer.CategorySlice>, y: Float, rowH: Float) {
                                    val rowSum = slices.sumOf { it.compressedBytes }.coerceAtLeast(1L).toFloat()
                                    val usableW = (w - gap * (slices.size - 1).coerceAtLeast(0)).coerceAtLeast(1f)
                                    var x = 0f
                                    slices.forEachIndexed { idx, slice ->
                                        val segW = if (idx == slices.lastIndex) (w - x).coerceAtLeast(4f)
                                        else ((slice.compressedBytes.toFloat() / rowSum) * usableW).coerceAtLeast(6f)
                                        val baseCol = colorForCategory(slice.category)
                                        val dimmed = selectedCategory != null && selectedCategory != slice.category
                                        drawRoundRect(
                                            color = if (dimmed) baseCol.copy(alpha = 0.22f) else baseCol,
                                            topLeft = Offset(x, y),
                                            size = Size(segW.coerceAtMost(w - x), rowH),
                                            cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                                        )
                                        x += segW + gap
                                    }
                                }

                                if (topSlices.isNotEmpty()) drawRow(topSlices, 0f, topH)
                                if (botSlices.isNotEmpty()) drawRow(botSlices, topH + gap, h - topH - gap)
                            }

                            WrapFlowRow(horizontalSpacing = 6.dp, verticalSpacing = 6.dp) {
                                current.categories.forEach { slice ->
                                    val active = selectedCategory == slice.category
                                    Surface(
                                        onClick = {
                                            selectedCategory = if (active) null else slice.category
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                        border = BorderStroke(
                                            1.dp,
                                            if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.heightIn(min = 36.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = catLabels[slice.category] ?: slice.category.key,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontWeight = FontWeight.Bold,
                                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = String.format(Locale.US, "%.0f%% · %s", slice.sharePercent, TurboStreamingEngine.formatBytes(slice.compressedBytes)),
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = JetBrainsMonoFontFamily,
                                                color = if (active) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }

                            if (current.abiFootprints.isNotEmpty()) {
                                GroupedDivider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    current.abiFootprints.forEach { abi ->
                                        Text(
                                            text = "${abi.abi}: ${TurboStreamingEngine.formatBytes(abi.compressedBytes)} (${abi.libCount})",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Category filter chips row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text(stringResource(R.string.elf_abi_all)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                            )
                        )
                        current.categories.forEach { slice ->
                            FilterChip(
                                selected = selectedCategory == slice.category,
                                onClick = {
                                    selectedCategory = if (selectedCategory == slice.category) null else slice.category
                                },
                                label = { Text(catLabels[slice.category] ?: slice.category.key) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                )
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    val filtered = remember(current.allEntries, selectedCategory) {
                        if (selectedCategory == null) current.allEntries
                        else current.allEntries.filter { it.category == selectedCategory }
                    }

                    GroupedCard(modifier = Modifier.weight(1f)) {
                        LazyColumn(modifier = Modifier.fillMaxWidth()) {
                            itemsIndexed(filtered) { idx, entry ->
                                val checked = entry.path in selectedForDelete
                                val canDelete = onQueueDeletes != null && entry.isDeletable
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 52.dp)
                                        .let {
                                            if (canDelete) it.clickable {
                                                if (checked) selectedForDelete.remove(entry.path)
                                                else selectedForDelete.add(entry.path)
                                            } else it
                                        }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (canDelete) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = {
                                                if (it && entry.path !in selectedForDelete) selectedForDelete.add(entry.path)
                                                else selectedForDelete.remove(entry.path)
                                            }
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.fileName,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = entry.path,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = TurboStreamingEngine.formatBytes(entry.compressedSize),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (entry.isDeletable) stringResource(R.string.xray_deletable_tag) else (catLabels[entry.category] ?: ""),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (idx < filtered.lastIndex) GroupedDivider()
                            }
                        }
                    }

                    if (onQueueDeletes != null && selectedForDelete.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        val bytesSelected = current.allEntries
                            .filter { it.path in selectedForDelete }
                            .sumOf { it.compressedSize }
                        Button(
                            onClick = {
                                onQueueDeletes(selectedForDelete.toList())
                                onDismiss()
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 50.dp)
                                .testTag("xray_queue_delete_button")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    R.string.xray_queue_delete_fmt,
                                    selectedForDelete.size,
                                    TurboStreamingEngine.formatBytes(bytesSelected)
                                ),
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}
