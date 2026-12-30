package top.wsdx233.gadgeter.patcher

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin structural validator for binary AndroidManifest.xml (AXML) files (Phase 2).
 *
 * Verifies chunk bounds, string pool offsets, balanced XML element stack, and detects
 * common launch-crash manifest issues:
 * - Split-APK enforcement flags (`isSplitRequired`, `requiredSplitTypes`, `splits.required`)
 * - Duplicate `<provider android:authorities>` entries
 * - Multi-process components (`android:process=":..."`)
 */
object AxmlIntegrityValidator {

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103

    private const val STRING_POOL_UTF8_FLAG = 0x00000100
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_BOOLEAN = 0x12

    private const val RES_ID_PROCESS = 0x01010011
    private const val RES_ID_AUTHORITIES = 0x01010018
    private const val RES_ID_NAME = 0x01010003
    private const val RES_ID_VALUE = 0x01010024
    private const val RES_ID_IS_SPLIT_REQUIRED = 0x01010591
    private const val RES_ID_REQUIRED_SPLIT_TYPES = 0x0101064E

    data class AxmlReport(
        val isValid: Boolean,
        val chunkCount: Int,
        val startElements: Int,
        val endElements: Int,
        val hasManifestTag: Boolean,
        val hasApplicationTag: Boolean,
        val requiresSplits: Boolean,
        val requiredSplitTypes: String,
        val duplicateAuthorities: List<String>,
        val hasMultiProcessComponents: Boolean,
        val errors: List<String>,
        val warnings: List<String>
    ) {
        val summaryLine: String
            get() = buildString {
                append(if (isValid) "AXML OK" else "AXML INVALID")
                append(": $chunkCount chunk(s), $startElements/$endElements elem")
                if (requiresSplits) append(" [splits-required]")
                if (hasMultiProcessComponents) append(" [multi-process]")
                if (duplicateAuthorities.isNotEmpty()) append(" [dup-auth=${duplicateAuthorities.size}]")
                if (errors.isNotEmpty()) append(", ${errors.size} error(s)")
            }
    }

    fun validate(data: ByteArray?): AxmlReport {
        if (data == null || data.size < 8) {
            return AxmlReport(
                isValid = false,
                chunkCount = 0,
                startElements = 0,
                endElements = 0,
                hasManifestTag = false,
                hasApplicationTag = false,
                requiresSplits = false,
                requiredSplitTypes = "",
                duplicateAuthorities = emptyList(),
                hasMultiProcessComponents = false,
                errors = listOf("AndroidManifest.xml is missing or smaller than 8 bytes."),
                warnings = emptyList()
            )
        }

        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

        val fileType = buf.getShort(0).toInt() and 0xFFFF
        val fileHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val totalSize = buf.getInt(4)

        if (fileType != RES_XML_TYPE) {
            errors.add("Invalid AXML file type: 0x${fileType.toString(16)} (expected 0x0003).")
            return AxmlReport(
                isValid = false, chunkCount = 0, startElements = 0, endElements = 0,
                hasManifestTag = false, hasApplicationTag = false, requiresSplits = false,
                requiredSplitTypes = "", duplicateAuthorities = emptyList(),
                hasMultiProcessComponents = false, errors = errors, warnings = warnings
            )
        }
        if (fileHeaderSize < 8 || fileHeaderSize > data.size) {
            errors.add("Invalid AXML header size: $fileHeaderSize.")
        }
        if (totalSize != data.size) {
            errors.add("AXML declared size ($totalSize) does not match file length (${data.size}).")
        }

        var strings: List<String> = emptyList()
        var resIds = IntArray(0)
        var chunkCount = 0
        var startElements = 0
        var endElements = 0
        var hasManifest = false
        var hasApplication = false
        var requiresSplits = false
        var requiredSplitTypes = ""
        var hasMultiProcess = false
        val seenAuthorities = HashSet<String>()
        val dupAuthorities = LinkedHashSet<String>()

        var offset = fileHeaderSize.coerceAtLeast(8)
        while (offset + 8 <= data.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val size = buf.getInt(offset + 4)
            if (size < 8 || headerSize < 8 || offset + size > data.size) {
                errors.add("Corrupt AXML chunk at offset $offset (type=0x${type.toString(16)}, size=$size).")
                break
            }
            chunkCount++

            when (type) {
                RES_STRING_POOL_TYPE -> {
                    val (parsed, poolErr) = readAndValidateStringPool(data, offset, size)
                    if (poolErr != null) {
                        errors.add(poolErr)
                    } else {
                        strings = parsed
                    }
                }
                RES_XML_RESOURCE_MAP_TYPE -> {
                    val mapStart = offset + headerSize
                    val mapBytes = (offset + size) - mapStart
                    if (mapBytes < 0 || (mapBytes % 4) != 0) {
                        errors.add("Invalid RES_XML_RESOURCE_MAP size ($mapBytes).")
                    } else {
                        val count = mapBytes / 4
                        resIds = IntArray(count) { i -> buf.getInt(mapStart + i * 4) }
                    }
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    startElements++
                    if (offset + headerSize + 20 > offset + size) {
                        errors.add("Truncated START_ELEMENT chunk at offset $offset.")
                    } else {
                        val nameIdx = buf.getInt(offset + 20)
                        val elemName = if (nameIdx in strings.indices) strings[nameIdx] else ""
                        if (elemName == "manifest") hasManifest = true
                        if (elemName == "application") hasApplication = true

                        val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                        val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                        val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                        val attrsBase = offset + 16 + attrStart

                        var metaName = ""
                        var metaBoolFalseOrTrue: Boolean? = null

                        if (attrSize >= 20 && attrCount > 0) {
                            for (i in 0 until attrCount) {
                                val aOff = attrsBase + i * attrSize
                                if (aOff + 20 > offset + size) {
                                    errors.add("Truncated attribute table in <$elemName>.")
                                    break
                                }
                                val aNameIdx = buf.getInt(aOff + 4)
                                val valType = buf.get(aOff + 15).toInt() and 0xFF
                                val valData = buf.getInt(aOff + 16)
                                val attrName = if (aNameIdx in strings.indices) strings[aNameIdx] else ""
                                val resId = if (aNameIdx in resIds.indices) resIds[aNameIdx] else 0

                                if (elemName == "manifest" && (resId == RES_ID_REQUIRED_SPLIT_TYPES || attrName == "requiredSplitTypes")) {
                                    if (valType == TYPE_STRING && valData in strings.indices) {
                                        val s = strings[valData].trim()
                                        if (s.isNotEmpty()) {
                                            requiredSplitTypes = s
                                            requiresSplits = true
                                        }
                                    }
                                }
                                if (elemName == "application" && (resId == RES_ID_IS_SPLIT_REQUIRED || attrName == "isSplitRequired")) {
                                    if (valType == TYPE_INT_BOOLEAN && valData != 0) {
                                        requiresSplits = true
                                    }
                                }
                                if (elemName == "meta-data") {
                                    if ((resId == RES_ID_NAME || attrName == "name") && valType == TYPE_STRING && valData in strings.indices) {
                                        metaName = strings[valData]
                                    }
                                    if ((resId == RES_ID_VALUE || attrName == "value") && valType == TYPE_INT_BOOLEAN) {
                                        metaBoolFalseOrTrue = valData != 0
                                    }
                                }
                                if (elemName == "provider" && (resId == RES_ID_AUTHORITIES || attrName == "authorities")) {
                                    if (valType == TYPE_STRING && valData in strings.indices) {
                                        val rawAuth = strings[valData].trim()
                                        for (part in rawAuth.split(';')) {
                                            val cleaned = part.trim()
                                            if (cleaned.isNotEmpty() && !seenAuthorities.add(cleaned)) {
                                                dupAuthorities.add(cleaned)
                                            }
                                        }
                                    }
                                }
                                if (resId == RES_ID_PROCESS || attrName == "process") {
                                    if (valType == TYPE_STRING && valData in strings.indices) {
                                        val proc = strings[valData].trim()
                                        if (proc.startsWith(":")) {
                                            hasMultiProcess = true
                                        }
                                    }
                                }
                            }
                        }

                        if (elemName == "meta-data" && metaName == "com.android.vending.splits.required" && metaBoolFalseOrTrue == true) {
                            requiresSplits = true
                        }
                    }
                }
                RES_XML_END_ELEMENT_TYPE -> {
                    endElements++
                }
            }

            offset += size
        }

        if (offset != data.size && errors.isEmpty()) {
            errors.add("Trailing bytes after last AXML chunk ($offset != ${data.size}).")
        }
        if (startElements != endElements) {
            errors.add("Unbalanced AXML elements: $startElements start vs $endElements end.")
        }
        if (!hasManifest) errors.add("Missing <manifest> start element.")
        if (!hasApplication) errors.add("Missing <application> start element.")

        if (dupAuthorities.isNotEmpty()) {
            warnings.add("Duplicate ContentProvider authority: ${dupAuthorities.take(3).joinToString(", ")}.")
        }
        if (hasMultiProcess) {
            warnings.add("App declares secondary process(es) (:name); Safe Load Wrapper is recommended.")
        }

        return AxmlReport(
            isValid = errors.isEmpty(),
            chunkCount = chunkCount,
            startElements = startElements,
            endElements = endElements,
            hasManifestTag = hasManifest,
            hasApplicationTag = hasApplication,
            requiresSplits = requiresSplits,
            requiredSplitTypes = requiredSplitTypes,
            duplicateAuthorities = dupAuthorities.toList(),
            hasMultiProcessComponents = hasMultiProcess,
            errors = errors,
            warnings = warnings
        )
    }

    private fun readAndValidateStringPool(
        data: ByteArray,
        poolOffset: Int,
        poolSize: Int
    ): Pair<List<String>, String?> {
        if (poolSize < 28) return emptyList<String>() to "String pool chunk too small ($poolSize bytes)."
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val stringCount = buf.getInt(poolOffset + 8)
        val styleCount = buf.getInt(poolOffset + 12)
        val flags = buf.getInt(poolOffset + 16)
        val stringsStart = buf.getInt(poolOffset + 20)
        if (stringCount < 0 || styleCount < 0) {
            return emptyList<String>() to "Negative string/style count in AXML string pool."
        }
        val offsetsEnd = 28L + stringCount.toLong() * 4L + styleCount.toLong() * 4L
        if (offsetsEnd > poolSize.toLong() || stringsStart < 28 || stringsStart > poolSize) {
            return emptyList<String>() to "Invalid AXML string pool header offsets."
        }
        val isUtf8 = (flags and STRING_POOL_UTF8_FLAG) != 0
        val stringsBase = poolOffset + stringsStart
        val poolEnd = poolOffset + poolSize
        val list = ArrayList<String>(stringCount.coerceAtMost(50_000))

        for (i in 0 until stringCount) {
            val rel = buf.getInt(poolOffset + 28 + i * 4)
            var pos = stringsBase + rel
            if (rel < 0 || pos >= poolEnd) {
                return emptyList<String>() to "AXML string pool index $i points out of bounds ($rel)."
            }
            if (isUtf8) {
                val u16Len = data[pos].toInt() and 0xFF
                pos += if ((u16Len and 0x80) != 0) 2 else 1
                if (pos >= poolEnd) {
                    return emptyList<String>() to "Truncated UTF-8 string length at index $i."
                }
                var byteLen = data[pos].toInt() and 0xFF
                pos++
                if ((byteLen and 0x80) != 0) {
                    if (pos >= poolEnd) return emptyList<String>() to "Truncated UTF-8 byte length at index $i."
                    byteLen = ((byteLen and 0x7F) shl 8) or (data[pos].toInt() and 0xFF)
                    pos++
                }
                if (pos + byteLen > poolEnd) {
                    return emptyList<String>() to "UTF-8 string at index $i exceeds pool bounds."
                }
                list.add(String(data, pos, byteLen, Charsets.UTF_8))
            } else {
                if (pos + 2 > poolEnd) {
                    return emptyList<String>() to "Truncated UTF-16 string length at index $i."
                }
                var charLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if ((charLen and 0x8000) != 0) {
                    if (pos + 2 > poolEnd) return emptyList<String>() to "Truncated UTF-16 extended length at index $i."
                    val low = buf.getShort(pos).toInt() and 0xFFFF
                    pos += 2
                    charLen = ((charLen and 0x7FFF) shl 16) or low
                }
                val byteCount = charLen * 2
                if (pos + byteCount > poolEnd) {
                    return emptyList<String>() to "UTF-16 string at index $i exceeds pool bounds."
                }
                list.add(String(data, pos, byteCount, Charsets.UTF_16LE))
            }
        }
        return list to null
    }
}
