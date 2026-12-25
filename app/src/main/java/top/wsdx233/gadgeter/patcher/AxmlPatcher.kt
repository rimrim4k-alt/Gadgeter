package top.wsdx233.gadgeter.patcher

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Surgical Android Binary XML (AXML) patcher for modifying <application> attributes
 * (android:extractNativeLibs, android:debuggable) without decompiling resources.
 */
object AxmlPatcher {

    internal const val RES_XML_TYPE = 0x0003
    internal const val RES_STRING_POOL_TYPE = 0x0001
    internal const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    internal const val RES_XML_START_ELEMENT_TYPE = 0x0102
    internal const val RES_XML_END_ELEMENT_TYPE = 0x0103

    private const val STRING_POOL_SORTED_FLAG = 0x00000001
    private const val STRING_POOL_UTF8_FLAG = 0x00000100

    internal const val TYPE_REFERENCE = 0x01
    internal const val TYPE_STRING = 0x03
    internal const val TYPE_INT_DEC = 0x10
    internal const val TYPE_INT_BOOLEAN = 0x12
    private const val NO_INDEX = -1 // 0xFFFFFFFF

    internal const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    const val RES_ID_LABEL = 0x01010001
    const val RES_ID_ICON = 0x01010002
    const val RES_ID_NAME = 0x01010003
    const val RES_ID_SHARED_USER_ID = 0x0101000B
    const val RES_ID_DEBUGGABLE = 0x0101000F
    const val RES_ID_EXPORTED = 0x01010010
    const val RES_ID_PROCESS = 0x01010011
    const val RES_ID_TASK_AFFINITY = 0x01010012
    const val RES_ID_AUTHORITIES = 0x01010018
    const val RES_ID_VALUE = 0x01010024
    const val RES_ID_SCHEME = 0x01010027
    const val RES_ID_HOST = 0x01010028
    const val RES_ID_TARGET_ACTIVITY = 0x01010202
    const val RES_ID_MIN_SDK_VERSION = 0x0101020C
    const val RES_ID_VERSION_CODE = 0x0101021B
    const val RES_ID_VERSION_NAME = 0x0101021C
    const val RES_ID_SHARED_USER_LABEL = 0x01010261
    const val RES_ID_TARGET_SDK_VERSION = 0x01010270
    const val RES_ID_ALLOW_BACKUP = 0x01010280
    const val RES_ID_EXTRACT_NATIVE_LIBS = 0x010104EA
    const val RES_ID_USES_CLEARTEXT_TRAFFIC = 0x010104EC
    const val RES_ID_NETWORK_SECURITY_CONFIG = 0x01010527
    const val RES_ID_ROUND_ICON = 0x0101052C
    const val RES_ID_IS_SPLIT_REQUIRED = 0x01010591
    const val RES_ID_REQUIRED_SPLIT_TYPES = 0x0101064E
    const val RES_ID_SPLIT_TYPES = 0x0101064F

    data class PatchResult(
        val modified: Boolean,
        val appliedChanges: List<String> = emptyList(),
        val error: String? = null
    )

    fun patchApplicationFlags(
        manifestFile: File,
        forceExtractNativeLibs: Boolean,
        enableDebuggable: Boolean
    ): PatchResult {
        if (!forceExtractNativeLibs && !enableDebuggable) {
            return PatchResult(modified = false)
        }
        if (!manifestFile.exists() || !manifestFile.isFile) {
            return PatchResult(modified = false, error = "AndroidManifest.xml not found")
        }

        val desired = mutableListOf<AttrSpec>()
        if (forceExtractNativeLibs) {
            desired.add(AttrSpec.bool("extractNativeLibs", RES_ID_EXTRACT_NATIVE_LIBS, true))
        }
        if (enableDebuggable) {
            desired.add(AttrSpec.bool("debuggable", RES_ID_DEBUGGABLE, true))
        }

        return applyApplicationAttrs(manifestFile, desired)
    }

    fun findNetworkSecurityConfigRefId(manifestFile: File): Int? =
        findApplicationAttrRefId(manifestFile, "networkSecurityConfig", RES_ID_NETWORK_SECURITY_CONFIG)

    internal fun findApplicationAttrRefId(manifestFile: File, attrName: String, resId: Int): Int? {
        if (!manifestFile.exists() || !manifestFile.isFile) return null
        return try {
            val data = manifestFile.readBytes()
            if (data.size < 8) return null
            val headerBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if ((headerBuf.getShort(0).toInt() and 0xFFFF) != RES_XML_TYPE) return null
            val fileHeaderSize = headerBuf.getShort(2).toInt() and 0xFFFF
            val poolChunk = findChunk(data, fileHeaderSize, RES_STRING_POOL_TYPE) ?: return null
            val strings = readStrings(data, poolChunk.offset)
            val androidNsIdx = strings.indexOf(ANDROID_NAMESPACE)
            if (androidNsIdx == -1) return null
            val appOffset = findApplicationElementOffset(data, fileHeaderSize, strings) ?: return null
            val resMapChunk = findChunk(data, fileHeaderSize, RES_XML_RESOURCE_MAP_TYPE)
            val resIds = if (resMapChunk != null) readResourceIds(data, resMapChunk.offset) else IntArray(0)
            val attrOff = findExistingAttributeOffset(
                data, appOffset, androidNsIdx, strings, resIds,
                attrName, resId
            ) ?: return null
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val valType = buf.get(attrOff + 15).toInt() and 0xFF
            val refId = buf.getInt(attrOff + 16)
            if (valType == TYPE_REFERENCE && refId != 0) refId else null
        } catch (_: Exception) {
            null
        }
    }

    fun patchNetworkSecurityManifest(
        manifestFile: File,
        enableCleartext: Boolean,
        networkSecurityConfigResId: Int?
    ): PatchResult {
        val desired = mutableListOf<AttrSpec>()
        if (enableCleartext) {
            desired.add(AttrSpec.bool("usesCleartextTraffic", RES_ID_USES_CLEARTEXT_TRAFFIC, true))
        }
        if (networkSecurityConfigResId != null && networkSecurityConfigResId != 0) {
            desired.add(AttrSpec.reference("networkSecurityConfig", RES_ID_NETWORK_SECURITY_CONFIG, networkSecurityConfigResId))
        }
        if (desired.isEmpty()) return PatchResult(modified = false)
        return applyApplicationAttrs(manifestFile, desired)
    }

    internal fun applyApplicationAttrs(manifestFile: File, desired: List<AttrSpec>): PatchResult {
        return try {
            val original = manifestFile.readBytes()
            val (patched, applied) = patchBytes(original, desired)
            if (applied.isNotEmpty()) {
                val tmp = File(manifestFile.parentFile, "${manifestFile.name}.tmp")
                tmp.writeBytes(patched)
                if (!tmp.renameTo(manifestFile)) {
                    tmp.copyTo(manifestFile, overwrite = true)
                    tmp.delete()
                }
                PatchResult(modified = true, appliedChanges = applied)
            } else {
                PatchResult(modified = false)
            }
        } catch (e: Exception) {
            PatchResult(modified = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Neutralizes Play Store split-APK enforcement flags in a merged APK's binary manifest:
     * - android:isSplitRequired="false" on <application>
     * - android:requiredSplitTypes="" / android:splitTypes="" on <manifest>
     * - <meta-data android:name="com.android.vending.splits.required" android:value="false"/>
     */
    fun cleanSplitRequirements(manifestFile: File): PatchResult {
        if (!manifestFile.exists() || !manifestFile.isFile) {
            return PatchResult(modified = false, error = "AndroidManifest.xml not found")
        }
        return try {
            var data = manifestFile.readBytes()
            if (data.size < 8) return PatchResult(modified = false, error = "AXML too small")
            val headerBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if ((headerBuf.getShort(0).toInt() and 0xFFFF) != RES_XML_TYPE) {
                return PatchResult(modified = false, error = "Not a valid binary XML file")
            }
            val fileHeaderSize = headerBuf.getShort(2).toInt() and 0xFFFF
            val applied = mutableListOf<String>()

            val poolChunk = findChunk(data, fileHeaderSize, RES_STRING_POOL_TYPE)
                ?: return PatchResult(modified = false, error = "Missing string pool")
            var strings = readStrings(data, poolChunk.offset)
            val androidNsIdx = strings.indexOf(ANDROID_NAMESPACE)
            if (androidNsIdx == -1) return PatchResult(modified = false)

            // Ensure empty string exists if we need to clear string attributes
            var emptyStrIdx = strings.indexOf("")

            val resMapChunk = findChunk(data, fileHeaderSize, RES_XML_RESOURCE_MAP_TYPE)
            val resIds = if (resMapChunk != null) readResourceIds(data, resMapChunk.offset) else IntArray(0)

            var offset = fileHeaderSize
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            val manifestStringClears = mutableListOf<Int>()

            while (offset + 8 <= data.size) {
                val type = buf.getShort(offset).toInt() and 0xFFFF
                val size = buf.getInt(offset + 4)
                if (size < 8 || offset + size > data.size) break
                if (type == RES_XML_START_ELEMENT_TYPE && offset + 36 <= data.size) {
                    val elemNameIdx = buf.getInt(offset + 20)
                    val elemName = if (elemNameIdx in strings.indices) strings[elemNameIdx] else ""
                    when (elemName) {
                        "application" -> {
                            val attrOff = findExistingAttributeOffset(
                                data, offset, androidNsIdx, strings, resIds,
                                "isSplitRequired", RES_ID_IS_SPLIT_REQUIRED
                            )
                            if (attrOff != null) {
                                val valType = buf.get(attrOff + 15).toInt() and 0xFF
                                val currentVal = buf.getInt(attrOff + 16)
                                if (valType != TYPE_INT_BOOLEAN || currentVal != 0) {
                                    buf.putInt(attrOff + 8, NO_INDEX)
                                    buf.putShort(attrOff + 12, 8.toShort())
                                    buf.put(attrOff + 14, 0.toByte())
                                    buf.put(attrOff + 15, TYPE_INT_BOOLEAN.toByte())
                                    buf.putInt(attrOff + 16, 0)
                                    applied.add("android:isSplitRequired=false")
                                }
                            }
                        }
                        "manifest" -> {
                            for ((name, resId) in listOf(
                                "requiredSplitTypes" to RES_ID_REQUIRED_SPLIT_TYPES,
                                "splitTypes" to RES_ID_SPLIT_TYPES
                            )) {
                                val attrOff = findExistingAttributeOffset(
                                    data, offset, androidNsIdx, strings, resIds, name, resId
                                )
                                if (attrOff != null) {
                                    manifestStringClears.add(attrOff)
                                    applied.add("android:$name=\"\"")
                                }
                            }
                        }
                        "meta-data" -> {
                            val nameAttrOff = findExistingAttributeOffset(
                                data, offset, androidNsIdx, strings, resIds, "name", RES_ID_NAME
                            )
                            if (nameAttrOff != null) {
                                val nameType = buf.get(nameAttrOff + 15).toInt() and 0xFF
                                val nameValIdx = buf.getInt(nameAttrOff + 16)
                                val metaName = if (nameType == TYPE_STRING && nameValIdx in strings.indices) strings[nameValIdx] else ""
                                if (metaName == "com.android.vending.splits.required") {
                                    val valAttrOff = findExistingAttributeOffset(
                                        data, offset, androidNsIdx, strings, resIds, "value", RES_ID_VALUE
                                    )
                                    if (valAttrOff != null) {
                                        val valType = buf.get(valAttrOff + 15).toInt() and 0xFF
                                        val currentVal = buf.getInt(valAttrOff + 16)
                                        if (valType != TYPE_INT_BOOLEAN || currentVal != 0) {
                                            buf.putInt(valAttrOff + 8, NO_INDEX)
                                            buf.putShort(valAttrOff + 12, 8.toShort())
                                            buf.put(valAttrOff + 14, 0.toByte())
                                            buf.put(valAttrOff + 15, TYPE_INT_BOOLEAN.toByte())
                                            buf.putInt(valAttrOff + 16, 0)
                                            applied.add("splits.required=false")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                offset += size
            }

            if (manifestStringClears.isNotEmpty()) {
                var sizeDelta = 0
                if (emptyStrIdx == -1) {
                    val oldSize = data.size
                    val (updated, idx) = appendString(data, poolChunk, "")
                    data = updated
                    emptyStrIdx = idx
                    sizeDelta = data.size - oldSize
                    strings = readStrings(data, poolChunk.offset)
                }
                val freshBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                for (origOff in manifestStringClears) {
                    val adjusted = origOff + sizeDelta
                    freshBuf.putInt(adjusted + 8, emptyStrIdx)
                    freshBuf.putShort(adjusted + 12, 8.toShort())
                    freshBuf.put(adjusted + 14, 0.toByte())
                    freshBuf.put(adjusted + 15, TYPE_STRING.toByte())
                    freshBuf.putInt(adjusted + 16, emptyStrIdx)
                }
                freshBuf.putInt(4, data.size)
            }

            if (applied.isNotEmpty()) {
                val tmp = File(manifestFile.parentFile, "${manifestFile.name}.tmp")
                tmp.writeBytes(data)
                if (!tmp.renameTo(manifestFile)) {
                    tmp.copyTo(manifestFile, overwrite = true)
                    tmp.delete()
                }
                PatchResult(modified = true, appliedChanges = applied)
            } else {
                PatchResult(modified = false)
            }
        } catch (e: Exception) {
            PatchResult(modified = false, error = e.message ?: e.javaClass.simpleName)
        }
    }

    internal data class AttrSpec(
        val name: String,
        val resId: Int,
        val valueType: Int,
        val intValue: Int,
        val displayValue: String
    ) {
        companion object {
            fun bool(name: String, resId: Int, value: Boolean) = AttrSpec(
                name = name,
                resId = resId,
                valueType = TYPE_INT_BOOLEAN,
                intValue = if (value) -1 else 0,
                displayValue = value.toString()
            )

            fun reference(name: String, resId: Int, refId: Int) = AttrSpec(
                name = name,
                resId = resId,
                valueType = TYPE_REFERENCE,
                intValue = refId,
                displayValue = "0x${refId.toUInt().toString(16)}"
            )

            fun intDec(name: String, resId: Int, value: Int) = AttrSpec(
                name = name,
                resId = resId,
                valueType = TYPE_INT_DEC,
                intValue = value,
                displayValue = value.toString()
            )
        }
    }

    private fun patchBytes(input: ByteArray, attrs: List<AttrSpec>): Pair<ByteArray, List<String>> {
        if (input.size < 8) throw IllegalArgumentException("AXML file too small")
        var data = input
        val headerBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = headerBuf.getShort(0).toInt() and 0xFFFF
        val fileHeaderSize = headerBuf.getShort(2).toInt() and 0xFFFF
        if (fileType != RES_XML_TYPE) {
            throw IllegalArgumentException("Not a valid binary XML file (type=0x${fileType.toString(16)})")
        }

        val applied = mutableListOf<String>()

        for (spec in attrs) {
            val poolChunk = findChunk(data, fileHeaderSize, RES_STRING_POOL_TYPE)
                ?: throw IllegalStateException("Missing AXML string pool chunk")
            val strings = readStrings(data, poolChunk.offset)
            val androidNsIdx = strings.indexOf(ANDROID_NAMESPACE)
            if (androidNsIdx == -1) {
                throw IllegalStateException("Android namespace string not found in manifest")
            }

            // Locate <application> start element
            val appElemOffset = findApplicationElementOffset(data, fileHeaderSize, strings)
                ?: throw IllegalStateException("<application> element not found in manifest")

            // Try to match existing attribute by resource ID or name
            val resMapChunk = findChunk(data, fileHeaderSize, RES_XML_RESOURCE_MAP_TYPE)
            val resIds = if (resMapChunk != null) readResourceIds(data, resMapChunk.offset) else IntArray(0)

            val existingAttrOffset = findExistingAttributeOffset(
                data = data,
                elemOffset = appElemOffset,
                androidNsIdx = androidNsIdx,
                strings = strings,
                resIds = resIds,
                targetName = spec.name,
                targetResId = spec.resId
            )

            if (existingAttrOffset != null) {
                val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                val valType = buf.get(existingAttrOffset + 15).toInt() and 0xFF
                val currentVal = buf.getInt(existingAttrOffset + 16)
                if (valType == spec.valueType && currentVal == spec.intValue) {
                    continue
                }
                val mutable = data.copyOf()
                val mBuf = ByteBuffer.wrap(mutable).order(ByteOrder.LITTLE_ENDIAN)
                mBuf.putInt(existingAttrOffset + 8, NO_INDEX) // rawValue
                mBuf.putShort(existingAttrOffset + 12, 8.toShort()) // valueSize
                mBuf.put(existingAttrOffset + 14, 0.toByte()) // res0
                mBuf.put(existingAttrOffset + 15, spec.valueType.toByte())
                mBuf.putInt(existingAttrOffset + 16, spec.intValue)
                data = mutable
                applied.add("android:${spec.name}=${spec.displayValue} (updated)")
            } else {
                // Need to insert a new attribute (and ensure string + resource map entry exist)
                var attrNameIdx = strings.indexOf(spec.name)
                if (attrNameIdx == -1 || attrNameIdx >= resIds.size || resIds[attrNameIdx] != spec.resId) {
                    // Append new string so no existing string indices shift
                    val (updatedData, newIdx) = appendString(data, poolChunk, spec.name)
                    data = updatedData
                    attrNameIdx = newIdx
                    data = setResourceIdAt(data, fileHeaderSize, attrNameIdx, spec.resId)
                }

                val freshPool = findChunk(data, fileHeaderSize, RES_STRING_POOL_TYPE)
                    ?: throw IllegalStateException("Missing string pool after update")
                val freshStrings = readStrings(data, freshPool.offset)
                val freshResMap = findChunk(data, fileHeaderSize, RES_XML_RESOURCE_MAP_TYPE)
                val freshResIds = if (freshResMap != null) readResourceIds(data, freshResMap.offset) else IntArray(0)
                val freshAppOffset = findApplicationElementOffset(data, fileHeaderSize, freshStrings)
                    ?: throw IllegalStateException("<application> lost after string pool update")

                data = insertTypedAttribute(
                    data = data,
                    elemOffset = freshAppOffset,
                    nsIdx = androidNsIdx,
                    nameIdx = attrNameIdx,
                    resId = spec.resId,
                    resIds = freshResIds,
                    valueType = spec.valueType,
                    intValue = spec.intValue
                )
                applied.add("android:${spec.name}=${spec.displayValue} (added)")
            }
        }

        // Update root AXML total size
        if (applied.isNotEmpty()) {
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(4, data.size)
        }
        return data to applied
    }

    internal data class ChunkInfo(val offset: Int, val headerSize: Int, val size: Int, val type: Int)

    internal fun findChunk(data: ByteArray, startOffset: Int, targetType: Int): ChunkInfo? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var offset = startOffset
        while (offset + 8 <= data.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val size = buf.getInt(offset + 4)
            if (size < 8 || offset + size > data.size) return null
            if (type == targetType) {
                return ChunkInfo(offset, headerSize, size, type)
            }
            offset += size
        }
        return null
    }

    private fun findApplicationElementOffset(data: ByteArray, startOffset: Int, strings: List<String>): Int? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var offset = startOffset
        while (offset + 8 <= data.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val size = buf.getInt(offset + 4)
            if (size < 8 || offset + size > data.size) return null
            if (type == RES_XML_START_ELEMENT_TYPE && offset + 36 <= data.size) {
                val nameIdx = buf.getInt(offset + 20)
                if (nameIdx in strings.indices && strings[nameIdx] == "application") {
                    return offset
                }
            }
            offset += size
        }
        return null
    }

    internal fun findExistingAttributeOffset(
        data: ByteArray,
        elemOffset: Int,
        androidNsIdx: Int,
        strings: List<String>,
        resIds: IntArray,
        targetName: String,
        targetResId: Int
    ): Int? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(elemOffset + 2).toInt() and 0xFFFF
        val attrStart = buf.getShort(elemOffset + 24).toInt() and 0xFFFF
        val attrSize = buf.getShort(elemOffset + 26).toInt() and 0xFFFF
        val attrCount = buf.getShort(elemOffset + 28).toInt() and 0xFFFF
        val attrsBase = elemOffset + headerSize + attrStart

        for (i in 0 until attrCount) {
            val off = attrsBase + i * attrSize
            if (off + 20 > data.size) break
            val nsIdx = buf.getInt(off)
            val nameIdx = buf.getInt(off + 4)
            val nameResId = if (nameIdx in resIds.indices) resIds[nameIdx] else 0
            val nameStr = if (nameIdx in strings.indices) strings[nameIdx] else ""
            if (nsIdx == androidNsIdx && (nameResId == targetResId || nameStr == targetName)) {
                return off
            }
        }
        return null
    }

    internal fun readResourceIds(data: ByteArray, offset: Int): IntArray {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
        val size = buf.getInt(offset + 4)
        val count = ((size - headerSize) / 4).coerceAtLeast(0)
        val ids = IntArray(count)
        for (i in 0 until count) {
            ids[i] = buf.getInt(offset + headerSize + i * 4)
        }
        return ids
    }

    internal fun readStrings(data: ByteArray, poolOffset: Int): List<String> {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val stringCount = buf.getInt(poolOffset + 8)
        val flags = buf.getInt(poolOffset + 16)
        val stringsStart = buf.getInt(poolOffset + 20)
        val isUtf8 = (flags and STRING_POOL_UTF8_FLAG) != 0
        val stringsBase = poolOffset + stringsStart
        val list = ArrayList<String>(stringCount)

        for (i in 0 until stringCount) {
            val rel = buf.getInt(poolOffset + 28 + i * 4)
            var pos = stringsBase + rel
            if (isUtf8) {
                // Skip UTF-16 char length (1 or 2 bytes)
                val u16Len = data[pos].toInt() and 0xFF
                pos += if ((u16Len and 0x80) != 0) 2 else 1
                // Read UTF-8 byte length (1 or 2 bytes)
                var byteLen = data[pos].toInt() and 0xFF
                pos++
                if ((byteLen and 0x80) != 0) {
                    byteLen = ((byteLen and 0x7F) shl 8) or (data[pos].toInt() and 0xFF)
                    pos++
                }
                list.add(String(data, pos, byteLen, Charsets.UTF_8))
            } else {
                var charLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if ((charLen and 0x8000) != 0) {
                    val low = buf.getShort(pos).toInt() and 0xFFFF
                    pos += 2
                    charLen = ((charLen and 0x7FFF) shl 16) or low
                }
                list.add(String(data, pos, charLen * 2, Charsets.UTF_16LE))
            }
        }
        return list
    }

    internal fun appendString(data: ByteArray, poolChunk: ChunkInfo, value: String): Pair<ByteArray, Int> {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val poolOff = poolChunk.offset
        val oldCount = buf.getInt(poolOff + 8)
        val styleCount = buf.getInt(poolOff + 12)
        val oldFlags = buf.getInt(poolOff + 16) and STRING_POOL_SORTED_FLAG.inv()
        val isUtf8 = (oldFlags and STRING_POOL_UTF8_FLAG) != 0
        val oldStringsStart = buf.getInt(poolOff + 20)
        val oldStylesStart = buf.getInt(poolOff + 24)

        val oldOffsetsEnd = poolOff + 28 + oldCount * 4 + styleCount * 4
        val oldStringsDataStart = poolOff + oldStringsStart
        val oldStringsDataEnd = if (styleCount > 0 && oldStylesStart > 0) {
            poolOff + oldStylesStart
        } else {
            poolOff + poolChunk.size
        }

        val oldStringOffsets = ByteArray(oldCount * 4)
        System.arraycopy(data, poolOff + 28, oldStringOffsets, 0, oldStringOffsets.size)

        val oldStyleOffsets = ByteArray(styleCount * 4)
        if (styleCount > 0) {
            System.arraycopy(data, poolOff + 28 + oldCount * 4, oldStyleOffsets, 0, oldStyleOffsets.size)
        }

        val oldStringsBytes = data.copyOfRange(oldStringsDataStart, oldStringsDataEnd)
        val oldStylesBytes = if (styleCount > 0 && oldStylesStart > 0) {
            data.copyOfRange(oldStylesStart + poolOff, poolOff + poolChunk.size)
        } else {
            ByteArray(0)
        }

        val encoded = encodePoolString(value, isUtf8)
        val newStringOffsetValue = oldStringsBytes.size

        val combinedStrings = ByteArrayOutputStream().apply {
            write(oldStringsBytes)
            write(encoded)
            while (size() % 4 != 0) write(0)
        }.toByteArray()

        val newCount = oldCount + 1
        val newStringsStart = 28 + newCount * 4 + styleCount * 4
        val newStylesStart = if (styleCount > 0) newStringsStart + combinedStrings.size else 0
        val newChunkSize = newStringsStart + combinedStrings.size + oldStylesBytes.size

        val newPool = ByteArrayOutputStream(newChunkSize).apply {
            val h = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
            h.putShort(RES_STRING_POOL_TYPE.toShort())
            h.putShort(28.toShort())
            h.putInt(newChunkSize)
            h.putInt(newCount)
            h.putInt(styleCount)
            h.putInt(oldFlags)
            h.putInt(newStringsStart)
            h.putInt(newStylesStart)
            write(h.array())
            write(oldStringOffsets)
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(newStringOffsetValue).array())
            write(oldStyleOffsets)
            // Keep alignment if original header had any gap between offsets and stringsStart
            val gap = oldStringsDataStart - oldOffsetsEnd
            if (gap > 0 && newStringsStart == 28 + newCount * 4 + styleCount * 4) {
                // No extra gap needed because newStringsStart starts immediately after offsets
            }
            write(combinedStrings)
            write(oldStylesBytes)
        }.toByteArray()

        val result = ByteArrayOutputStream(data.size - poolChunk.size + newPool.size).apply {
            write(data, 0, poolOff)
            write(newPool)
            write(data, poolOff + poolChunk.size, data.size - (poolOff + poolChunk.size))
        }.toByteArray()

        return result to oldCount
    }

    private fun encodePoolString(value: String, isUtf8: Boolean): ByteArray {
        return if (isUtf8) {
            val utf8 = value.toByteArray(Charsets.UTF_8)
            val out = ByteArrayOutputStream()
            writeUtf8Len(out, value.length)
            writeUtf8Len(out, utf8.size)
            out.write(utf8)
            out.write(0)
            out.toByteArray()
        } else {
            val utf16 = value.toByteArray(Charsets.UTF_16LE)
            val out = ByteArrayOutputStream()
            out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(value.length.toShort()).array())
            out.write(utf16)
            out.write(0)
            out.write(0)
            out.toByteArray()
        }
    }

    private fun writeUtf8Len(out: ByteArrayOutputStream, len: Int) {
        if (len < 0x80) {
            out.write(len)
        } else {
            out.write(((len ushr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        }
    }

    private fun setResourceIdAt(
        data: ByteArray,
        fileHeaderSize: Int,
        index: Int,
        resId: Int
    ): ByteArray {
        val existing = findChunk(data, fileHeaderSize, RES_XML_RESOURCE_MAP_TYPE)
        if (existing != null) {
            val oldIds = readResourceIds(data, existing.offset)
            val newIds = if (index < oldIds.size) {
                oldIds.copyOf().also { it[index] = resId }
            } else {
                IntArray(index + 1).also { arr ->
                    oldIds.copyInto(arr)
                    arr[index] = resId
                }
            }
            val newSize = 8 + newIds.size * 4
            val chunkBuf = ByteBuffer.allocate(newSize).order(ByteOrder.LITTLE_ENDIAN)
            chunkBuf.putShort(RES_XML_RESOURCE_MAP_TYPE.toShort())
            chunkBuf.putShort(8.toShort())
            chunkBuf.putInt(newSize)
            newIds.forEach { chunkBuf.putInt(it) }

            return ByteArrayOutputStream(data.size - existing.size + newSize).apply {
                write(data, 0, existing.offset)
                write(chunkBuf.array())
                write(data, existing.offset + existing.size, data.size - (existing.offset + existing.size))
            }.toByteArray()
        } else {
            // Insert new resource map immediately after string pool
            val pool = findChunk(data, fileHeaderSize, RES_STRING_POOL_TYPE)
                ?: throw IllegalStateException("Missing string pool for resource map insertion")
            val newIds = IntArray(index + 1).also { it[index] = resId }
            val newSize = 8 + newIds.size * 4
            val chunkBuf = ByteBuffer.allocate(newSize).order(ByteOrder.LITTLE_ENDIAN)
            chunkBuf.putShort(RES_XML_RESOURCE_MAP_TYPE.toShort())
            chunkBuf.putShort(8.toShort())
            chunkBuf.putInt(newSize)
            newIds.forEach { chunkBuf.putInt(it) }
            val insertPos = pool.offset + pool.size

            return ByteArrayOutputStream(data.size + newSize).apply {
                write(data, 0, insertPos)
                write(chunkBuf.array())
                write(data, insertPos, data.size - insertPos)
            }.toByteArray()
        }
    }

    private fun insertTypedAttribute(
        data: ByteArray,
        elemOffset: Int,
        nsIdx: Int,
        nameIdx: Int,
        resId: Int,
        resIds: IntArray,
        valueType: Int,
        intValue: Int
    ): ByteArray {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(elemOffset + 2).toInt() and 0xFFFF
        val oldElemSize = buf.getInt(elemOffset + 4)
        val attrStart = buf.getShort(elemOffset + 24).toInt() and 0xFFFF
        val attrSize = buf.getShort(elemOffset + 26).toInt() and 0xFFFF
        val attrCount = buf.getShort(elemOffset + 28).toInt() and 0xFFFF
        if (attrSize != 20) {
            throw IllegalStateException("Unsupported AXML attributeSize=$attrSize")
        }

        val attrsBase = elemOffset + headerSize + attrStart
        // Maintain ascending resource ID order required by Android's ResXMLParser
        var insertIndex = attrCount
        for (i in 0 until attrCount) {
            val attrNameIdx = buf.getInt(attrsBase + i * attrSize + 4)
            val existingResId = if (attrNameIdx in resIds.indices) resIds[attrNameIdx] else 0
            if (existingResId == 0 || existingResId > resId) {
                insertIndex = i
                break
            }
        }

        val newAttr = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(nsIdx)
            putInt(nameIdx)
            putInt(NO_INDEX) // rawValue
            putShort(8.toShort()) // valueSize
            put(0.toByte()) // res0
            put(valueType.toByte())
            putInt(intValue)
        }.array()

        val insertBytePos = attrsBase + insertIndex * 20
        val out = ByteArrayOutputStream(data.size + 20).apply {
            write(data, 0, insertBytePos)
            write(newAttr)
            write(data, insertBytePos, data.size - insertBytePos)
        }.toByteArray()

        val outBuf = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
        outBuf.putInt(elemOffset + 4, oldElemSize + 20)
        outBuf.putShort(elemOffset + 28, (attrCount + 1).toShort())

        // Adjust 1-based idIndex, classIndex, styleIndex if shifted by insertion
        for (idxFieldOffset in listOf(30, 32, 34)) {
            val oneBased = outBuf.getShort(elemOffset + idxFieldOffset).toInt() and 0xFFFF
            if (oneBased > insertIndex) {
                outBuf.putShort(elemOffset + idxFieldOffset, (oneBased + 1).toShort())
            }
        }

        return out
    }
}
