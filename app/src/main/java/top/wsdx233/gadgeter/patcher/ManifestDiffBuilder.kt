package top.wsdx233.gadgeter.patcher

import net.dongliu.apk.parser.parser.BinaryXmlParser
import net.dongliu.apk.parser.parser.XmlTranslator
import net.dongliu.apk.parser.struct.resource.ResourceTable
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Decodes binary AndroidManifest.xml before/after patching, computes a readable
 * line-level diff, and formats exportable TXT / JSON diagnostic reports.
 */
object ManifestDiffBuilder {

    enum class DiffKind { UNCHANGED, ADDED, REMOVED }

    data class DiffLine(
        val kind: DiffKind,
        val text: String,
        val oldLineNumber: Int? = null,
        val newLineNumber: Int? = null
    )

    data class ManifestDiffResult(
        val lines: List<DiffLine>,
        val addedCount: Int,
        val removedCount: Int,
        val beforeXml: String,
        val afterXml: String,
        val error: String? = null
    )

    data class DiagnosticPayload(
        val timestampMillis: Long,
        val success: Boolean,
        val errorMessage: String? = null,
        val packageName: String,
        val appLabel: String,
        val versionName: String,
        val hookedClass: String,
        val hookMethod: String,
        val dexName: String,
        val injectedAbis: List<String>,
        val bundleType: String,
        val mergedSplitNames: List<String>,
        val mergedDexCount: Int,
        val mergedLibCount: Int,
        val skippedConflicts: List<String>,
        val signatureSchemes: List<String>,
        val verified: Boolean,
        val logs: List<String>,
        val diff: ManifestDiffResult?
    )

    fun decodeBinaryXml(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return try {
            val translator = XmlTranslator()
            val parser = BinaryXmlParser(ByteBuffer.wrap(bytes), ResourceTable())
            parser.xmlStreamer = translator
            parser.parse()
            normalizeXmlLines(translator.xml).joinToString("\n")
        } catch (e: Exception) {
            "<!-- Failed to decode binary XML: ${e.message} -->"
        }
    }

    fun buildDiff(beforeBytes: ByteArray?, afterBytes: ByteArray?): ManifestDiffResult {
        if (beforeBytes == null || afterBytes == null || beforeBytes.isEmpty() || afterBytes.isEmpty()) {
            return ManifestDiffResult(
                lines = emptyList(),
                addedCount = 0,
                removedCount = 0,
                beforeXml = "",
                afterXml = "",
                error = "Manifest snapshot unavailable"
            )
        }
        val beforeXml = decodeBinaryXml(beforeBytes)
        val afterXml = decodeBinaryXml(afterBytes)
        val oldLines = if (beforeXml.isEmpty()) emptyList() else beforeXml.lines()
        val newLines = if (afterXml.isEmpty()) emptyList() else afterXml.lines()
        val diffLines = computeLineDiff(oldLines, newLines)
        val added = diffLines.count { it.kind == DiffKind.ADDED }
        val removed = diffLines.count { it.kind == DiffKind.REMOVED }
        return ManifestDiffResult(
            lines = diffLines,
            addedCount = added,
            removedCount = removed,
            beforeXml = beforeXml,
            afterXml = afterXml
        )
    }

    fun filterWithContext(lines: List<DiffLine>, contextLines: Int = 2): List<DiffLine> {
        if (lines.isEmpty()) return emptyList()
        val keep = BooleanArray(lines.size)
        for (i in lines.indices) {
            if (lines[i].kind != DiffKind.UNCHANGED) {
                val start = (i - contextLines).coerceAtLeast(0)
                val end = (i + contextLines).coerceAtMost(lines.lastIndex)
                for (j in start..end) keep[j] = true
            }
        }
        return lines.filterIndexed { idx, _ -> keep[idx] }
    }

    fun formatDiffAsText(diff: ManifestDiffResult, changesOnly: Boolean = true): String {
        val target = if (changesOnly) filterWithContext(diff.lines) else diff.lines
        if (target.isEmpty()) return "No manifest changes detected."
        return buildString {
            appendLine("--- AndroidManifest.xml (before)")
            appendLine("+++ AndroidManifest.xml (after)  [+${diff.addedCount} / -${diff.removedCount}]")
            for (line in target) {
                val prefix = when (line.kind) {
                    DiffKind.ADDED -> "+"
                    DiffKind.REMOVED -> "-"
                    DiffKind.UNCHANGED -> " "
                }
                append(prefix)
                append(' ')
                appendLine(line.text)
            }
        }.trimEnd()
    }

    fun formatDiagnosticText(payload: DiagnosticPayload): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(payload.timestampMillis))
        return buildString {
            appendLine("=========================================")
            appendLine("Gadgeter Patch Diagnostics Report")
            appendLine("=========================================")
            appendLine("Timestamp : $dateStr")
            appendLine("Status    : ${if (payload.success) "SUCCESS" else "FAILED"}")
            if (!payload.errorMessage.isNullOrBlank()) {
                appendLine("Error     : ${payload.errorMessage}")
            }
            appendLine("App       : ${payload.appLabel.ifBlank { "-" }} (${payload.packageName.ifBlank { "-" }})")
            appendLine("Version   : ${payload.versionName.ifBlank { "-" }}")
            if (payload.hookedClass.isNotBlank()) {
                appendLine("Hook      : ${payload.hookedClass}::${payload.hookMethod} (${payload.dexName})")
            }
            if (payload.injectedAbis.isNotEmpty()) {
                appendLine("ABIs      : ${payload.injectedAbis.joinToString(", ")}")
            }
            if (payload.signatureSchemes.isNotEmpty()) {
                appendLine("Signature : ${payload.signatureSchemes.joinToString("/")} (verified=${payload.verified})")
            }
            appendLine()
            appendLine("[Split APK Merge]")
            appendLine("Bundle Type : ${payload.bundleType}")
            appendLine("Split Count : ${payload.mergedSplitNames.size}")
            if (payload.mergedSplitNames.isNotEmpty()) {
                appendLine("Splits      : ${payload.mergedSplitNames.joinToString(", ")}")
                appendLine("Merged DEX  : +${payload.mergedDexCount}, Merged .so: +${payload.mergedLibCount}")
            }
            if (payload.skippedConflicts.isNotEmpty()) {
                appendLine("Skipped/Conflicts (${payload.skippedConflicts.size}):")
                payload.skippedConflicts.forEach { appendLine("  - $it") }
            }
            payload.diff?.let { diff ->
                appendLine()
                appendLine("[AndroidManifest.xml Diff]")
                appendLine(formatDiffAsText(diff, changesOnly = true))
            }
            appendLine()
            appendLine("[Console Log (${payload.logs.size} lines)]")
            payload.logs.forEach { appendLine("> $it") }
        }.trimEnd()
    }

    /**
     * Generates a strictly valid JSON report without depending on Android's org.json stubs,
     * so unit tests on pure JVM and on-device exports produce identical output.
     */
    fun formatDiagnosticJson(payload: DiagnosticPayload): String {
        val diff = payload.diff
        return buildString {
            appendLine("{")
            appendLine("  \"timestampMillis\": ${payload.timestampMillis},")
            appendLine("  \"success\": ${payload.success},")
            appendLine("  \"errorMessage\": ${jsonStringOrNull(payload.errorMessage)},")
            appendLine("  \"app\": {")
            appendLine("    \"packageName\": ${jsonString(payload.packageName)},")
            appendLine("    \"appLabel\": ${jsonString(payload.appLabel)},")
            appendLine("    \"versionName\": ${jsonString(payload.versionName)}")
            appendLine("  },")
            appendLine("  \"injection\": {")
            appendLine("    \"hookedClass\": ${jsonString(payload.hookedClass)},")
            appendLine("    \"hookMethod\": ${jsonString(payload.hookMethod)},")
            appendLine("    \"dexName\": ${jsonString(payload.dexName)},")
            appendLine("    \"injectedAbis\": ${jsonStringArray(payload.injectedAbis)},")
            appendLine("    \"signatureSchemes\": ${jsonStringArray(payload.signatureSchemes)},")
            appendLine("    \"verified\": ${payload.verified}")
            appendLine("  },")
            appendLine("  \"splitMerge\": {")
            appendLine("    \"bundleType\": ${jsonString(payload.bundleType)},")
            appendLine("    \"splitCount\": ${payload.mergedSplitNames.size},")
            appendLine("    \"splitNames\": ${jsonStringArray(payload.mergedSplitNames)},")
            appendLine("    \"mergedDexCount\": ${payload.mergedDexCount},")
            appendLine("    \"mergedLibCount\": ${payload.mergedLibCount},")
            appendLine("    \"skippedConflicts\": ${jsonStringArray(payload.skippedConflicts)}")
            appendLine("  },")
            appendLine("  \"manifestDiff\": {")
            appendLine("    \"addedCount\": ${diff?.addedCount ?: 0},")
            appendLine("    \"removedCount\": ${diff?.removedCount ?: 0},")
            appendLine("    \"unified\": ${jsonString(diff?.let { formatDiffAsText(it, changesOnly = true) }.orEmpty())}")
            appendLine("  },")
            appendLine("  \"logs\": ${jsonStringArray(payload.logs)}")
            append("}")
        }
    }

    private fun computeLineDiff(oldLines: List<String>, newLines: List<String>): List<DiffLine> {
        // Trim identical prefix and suffix so LCS only runs on the changed window
        var prefix = 0
        while (prefix < oldLines.size && prefix < newLines.size && oldLines[prefix] == newLines[prefix]) {
            prefix++
        }
        var oldEnd = oldLines.size
        var newEnd = newLines.size
        while (oldEnd > prefix && newEnd > prefix && oldLines[oldEnd - 1] == newLines[newEnd - 1]) {
            oldEnd--
            newEnd--
        }

        val result = ArrayList<DiffLine>(oldLines.size + (newLines.size - oldLines.size).coerceAtLeast(0))
        for (i in 0 until prefix) {
            result.add(DiffLine(DiffKind.UNCHANGED, oldLines[i], oldLineNumber = i + 1, newLineNumber = i + 1))
        }

        val midOld = oldLines.subList(prefix, oldEnd)
        val midNew = newLines.subList(prefix, newEnd)
        val n = midOld.size
        val m = midNew.size

        if (n == 0 && m > 0) {
            for (j in 0 until m) {
                result.add(DiffLine(DiffKind.ADDED, midNew[j], newLineNumber = prefix + j + 1))
            }
        } else if (m == 0 && n > 0) {
            for (i in 0 until n) {
                result.add(DiffLine(DiffKind.REMOVED, midOld[i], oldLineNumber = prefix + i + 1))
            }
        } else if (n.toLong() * m.toLong() <= 160_000L) {
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) {
                for (j in m - 1 downTo 0) {
                    dp[i][j] = if (midOld[i] == midNew[j]) {
                        dp[i + 1][j + 1] + 1
                    } else {
                        maxOf(dp[i + 1][j], dp[i][j + 1])
                    }
                }
            }
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    midOld[i] == midNew[j] -> {
                        result.add(DiffLine(DiffKind.UNCHANGED, midOld[i], oldLineNumber = prefix + i + 1, newLineNumber = prefix + j + 1))
                        i++
                        j++
                    }
                    dp[i + 1][j] >= dp[i][j + 1] -> {
                        result.add(DiffLine(DiffKind.REMOVED, midOld[i], oldLineNumber = prefix + i + 1))
                        i++
                    }
                    else -> {
                        result.add(DiffLine(DiffKind.ADDED, midNew[j], newLineNumber = prefix + j + 1))
                        j++
                    }
                }
            }
            while (i < n) {
                result.add(DiffLine(DiffKind.REMOVED, midOld[i], oldLineNumber = prefix + i + 1))
                i++
            }
            while (j < m) {
                result.add(DiffLine(DiffKind.ADDED, midNew[j], newLineNumber = prefix + j + 1))
                j++
            }
        } else {
            // Bounded fallback for gigantic manifests to keep UI responsive & memory safe
            for (i in 0 until n) {
                result.add(DiffLine(DiffKind.REMOVED, midOld[i], oldLineNumber = prefix + i + 1))
            }
            for (j in 0 until m) {
                result.add(DiffLine(DiffKind.ADDED, midNew[j], newLineNumber = prefix + j + 1))
            }
        }

        val suffixLen = oldLines.size - oldEnd
        for (k in 0 until suffixLen) {
            result.add(
                DiffLine(
                    DiffKind.UNCHANGED,
                    oldLines[oldEnd + k],
                    oldLineNumber = oldEnd + k + 1,
                    newLineNumber = newEnd + k + 1
                )
            )
        }
        return result
    }

    private fun normalizeXmlLines(xml: String): List<String> =
        xml.replace("\r\n", "\n")
            .replace("\r", "\n")
            .lines()
            .map { it.trimEnd() }
            .filter { it.isNotBlank() }

    private fun jsonStringOrNull(value: String?): String = if (value == null) "null" else jsonString(value)

    private fun jsonString(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }

    private fun jsonStringArray(items: List<String>): String =
        if (items.isEmpty()) "[]"
        else items.joinToString(prefix = "[", postfix = "]", separator = ", ") { jsonString(it) }
}
