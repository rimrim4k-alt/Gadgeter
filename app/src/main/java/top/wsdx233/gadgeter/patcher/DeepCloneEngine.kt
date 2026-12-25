package top.wsdx233.gadgeter.patcher

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-JVM Deep Clone Studio engine:
 * - Overrides app label (android:label on <application>)
 * - Overrides versionCode / versionName on <manifest>
 * - Strips conflicting android:sharedUserId & android:sharedUserLabel on <manifest>
 * - Isolates android:taskAffinity & global android:process names
 * - Replaces launcher icon (android:icon & android:roundIcon) with a custom PNG
 *   registered cleanly in resources.arsc (surviving adaptive-icon XMLs too).
 */
object DeepCloneEngine {

    const val CLONE_ICON_RES_PATH = "res/mipmap-xxxhdpi-v4/gadgeter_clone_icon.png"
    const val CLONE_ICON_RES_NAME = "gadgeter_clone_icon"

    private val componentTags = setOf(
        "application", "activity", "activity-alias", "service", "receiver", "provider"
    )

    private val PNG_MAGIC = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    )

    data class DeepCloneOptions(
        val suffix: String = ".gadget",
        val newAppLabel: String? = null,
        val newVersionName: String? = null,
        val newVersionCode: Int? = null,
        val stripSharedUserId: Boolean = true,
        val isolateTaskAndProcess: Boolean = true,
        val customIconPngBytes: ByteArray? = null
    )

    data class DeepCloneResult(
        val modified: Boolean,
        val appliedChanges: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val iconReplaced: Boolean = false,
        val strippedSharedUserId: Boolean = false,
        val isolatedAffinities: Int = 0,
        val isolatedProcesses: Int = 0
    )

    fun isValidPng(bytes: ByteArray): Boolean {
        if (bytes.size < 24) return false
        return PNG_MAGIC.indices.all { bytes[it] == PNG_MAGIC[it] }
    }

    /**
     * Applies deep clone metadata/conflict edits to [manifestFile] and optionally replaces
     * the APK launcher icon inside [unzippedDir].
     *
     * Call AFTER [PackageCloner.clonePackage] has updated the package name.
     */
    fun applyDeepClone(
        unzippedDir: File,
        manifestFile: File,
        oldPackageName: String,
        newPackageName: String,
        options: DeepCloneOptions
    ): DeepCloneResult {
        if (!manifestFile.exists() || !manifestFile.isFile) {
            return DeepCloneResult(modified = false, warnings = listOf("AndroidManifest.xml not found"))
        }

        val changes = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var strippedSharedUser = false
        var isolatedAffinities = 0
        var isolatedProcesses = 0
        var iconReplaced = false
        val safeSuffix = PackageCloner.normalizeSuffix(options.suffix) ?: ".gadget"

        try {
            var data = manifestFile.readBytes()
            val headerBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if (data.size < 8 || (headerBuf.getShort(0).toInt() and 0xFFFF) != AxmlPatcher.RES_XML_TYPE) {
                return DeepCloneResult(modified = false, warnings = listOf("Invalid binary AndroidManifest.xml"))
            }
            val fileHeaderSize = headerBuf.getShort(2).toInt() and 0xFFFF

            // 1. Strip android:sharedUserId & android:sharedUserLabel from <manifest>
            if (options.stripSharedUserId) {
                val (afterId, removedId) = removeAttrFromElement(
                    data, fileHeaderSize, "manifest", "sharedUserId", AxmlPatcher.RES_ID_SHARED_USER_ID
                )
                if (removedId) {
                    data = afterId
                    strippedSharedUser = true
                    changes.add("Removed android:sharedUserId")
                }
                val (afterLbl, removedLbl) = removeAttrFromElement(
                    data, fileHeaderSize, "manifest", "sharedUserLabel", AxmlPatcher.RES_ID_SHARED_USER_LABEL
                )
                if (removedLbl) {
                    data = afterLbl
                    changes.add("Removed android:sharedUserLabel")
                }
            }

            // 2. Collect strings to append for label / versionName / taskAffinity / process
            val pool0 = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                ?: return DeepCloneResult(modified = false, warnings = listOf("Missing string pool"))
            var strings = AxmlPatcher.readStrings(data, pool0.offset)
            val androidNsIdx = strings.indexOf(AxmlPatcher.ANDROID_NAMESPACE)
            if (androidNsIdx == -1) {
                return DeepCloneResult(modified = false, warnings = listOf("Missing Android namespace"))
            }
            val resMap0 = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            val resIds0 = if (resMap0 != null) AxmlPatcher.readResourceIds(data, resMap0.offset) else IntArray(0)

            val newLabel = options.newAppLabel?.trim()?.takeIf { it.isNotEmpty() }
            val newVersionName = options.newVersionName?.trim()?.takeIf { it.isNotEmpty() }
            val stringsToAdd = LinkedHashSet<String>()
            if (newLabel != null) {
                stringsToAdd.add(newLabel)
                stringsToAdd.add("label")
            }
            if (newVersionName != null) {
                stringsToAdd.add(newVersionName)
                stringsToAdd.add("versionName")
            }

            val affinityRewrites = LinkedHashMap<String, String>()
            val processRewrites = LinkedHashMap<String, String>()
            if (options.isolateTaskAndProcess) {
                scanStartElements(data, fileHeaderSize, strings) { elemOff, elemName ->
                    if (elemName in componentTags) {
                        val affOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOff, androidNsIdx, strings, resIds0, "taskAffinity", AxmlPatcher.RES_ID_TASK_AFFINITY
                        )
                        val affVal = affOff?.let { readStringAttr(data, it, strings) }
                        if (!affVal.isNullOrBlank() && !affVal.endsWith(safeSuffix)) {
                            val updated = rewriteScopedValue(affVal, oldPackageName, newPackageName, safeSuffix)
                            if (updated != affVal) {
                                affinityRewrites[affVal] = updated
                                stringsToAdd.add(updated)
                            }
                        }

                        val procOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOff, androidNsIdx, strings, resIds0, "process", AxmlPatcher.RES_ID_PROCESS
                        )
                        val procVal = procOff?.let { readStringAttr(data, it, strings) }
                        // Only global process names (not starting with ":") collide across packages
                        if (!procVal.isNullOrBlank() && !procVal.startsWith(":") && !procVal.endsWith(safeSuffix)) {
                            val updated = rewriteScopedValue(procVal, oldPackageName, newPackageName, safeSuffix)
                            if (updated != procVal) {
                                processRewrites[procVal] = updated
                                stringsToAdd.add(updated)
                            }
                        }
                    }
                }
            }

            // Append all new strings once so existing indices never shift
            val strIdx = HashMap<String, Int>(strings.size + stringsToAdd.size)
            strings.forEachIndexed { idx, s -> strIdx.putIfAbsent(s, idx) }
            for (candidate in stringsToAdd) {
                if (!strIdx.containsKey(candidate)) {
                    val pool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                        ?: return DeepCloneResult(modified = false, warnings = listOf("Lost string pool"))
                    val (updated, idx) = AxmlPatcher.appendString(data, pool, candidate)
                    data = updated
                    strIdx[candidate] = idx
                }
            }

            // Refresh references on finalized buffer
            val finalPool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)!!
            strings = AxmlPatcher.readStrings(data, finalPool.offset)
            val finalResMap = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            val finalResIds = if (finalResMap != null) AxmlPatcher.readResourceIds(data, finalResMap.offset) else IntArray(0)
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

            var labelNeedsInsertOnApp = false
            var appLabelInserted = false

            // 3. Apply in-place updates for versionCode, versionName, label, taskAffinity, process
            scanStartElements(data, fileHeaderSize, strings) { elemOff, elemName ->
                if (elemName == "manifest") {
                    if (options.newVersionCode != null && options.newVersionCode > 0) {
                        val vcOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOff, androidNsIdx, strings, finalResIds, "versionCode", AxmlPatcher.RES_ID_VERSION_CODE
                        )
                        if (vcOff != null) {
                            buf.putInt(vcOff + 8, -1)
                            buf.putShort(vcOff + 12, 8.toShort())
                            buf.put(vcOff + 14, 0.toByte())
                            buf.put(vcOff + 15, AxmlPatcher.TYPE_INT_DEC.toByte())
                            buf.putInt(vcOff + 16, options.newVersionCode)
                            changes.add("android:versionCode=${options.newVersionCode}")
                        }
                    }
                    if (newVersionName != null) {
                        val vnOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOff, androidNsIdx, strings, finalResIds, "versionName", AxmlPatcher.RES_ID_VERSION_NAME
                        )
                        val vnIdx = strIdx[newVersionName]
                        if (vnOff != null && vnIdx != null) {
                            writeStringAttr(buf, vnOff, vnIdx)
                            changes.add("android:versionName=\"$newVersionName\"")
                        }
                    }
                }

                if (elemName == "application" && newLabel != null) {
                    val lblOff = AxmlPatcher.findExistingAttributeOffset(
                        data, elemOff, androidNsIdx, strings, finalResIds, "label", AxmlPatcher.RES_ID_LABEL
                    )
                    val lblIdx = strIdx[newLabel]
                    if (lblOff != null && lblIdx != null) {
                        writeStringAttr(buf, lblOff, lblIdx)
                        appLabelInserted = true
                        changes.add("android:label=\"$newLabel\"")
                    } else {
                        labelNeedsInsertOnApp = true
                    }
                }

                if (elemName == "activity" && newLabel != null) {
                    val lblOff = AxmlPatcher.findExistingAttributeOffset(
                        data, elemOff, androidNsIdx, strings, finalResIds, "label", AxmlPatcher.RES_ID_LABEL
                    )
                    val lblIdx = strIdx[newLabel]
                    if (lblOff != null && lblIdx != null) {
                        writeStringAttr(buf, lblOff, lblIdx)
                    }
                }

                if (options.isolateTaskAndProcess && elemName in componentTags) {
                    val affOff = AxmlPatcher.findExistingAttributeOffset(
                        data, elemOff, androidNsIdx, strings, finalResIds, "taskAffinity", AxmlPatcher.RES_ID_TASK_AFFINITY
                    )
                    val affVal = affOff?.let { readStringAttr(data, it, strings) }
                    val newAff = affVal?.let { affinityRewrites[it] }
                    if (affOff != null && newAff != null) {
                        strIdx[newAff]?.let { idx ->
                            writeStringAttr(buf, affOff, idx)
                            isolatedAffinities++
                        }
                    }

                    val procOff = AxmlPatcher.findExistingAttributeOffset(
                        data, elemOff, androidNsIdx, strings, finalResIds, "process", AxmlPatcher.RES_ID_PROCESS
                    )
                    val procVal = procOff?.let { readStringAttr(data, it, strings) }
                    val newProc = procVal?.let { processRewrites[it] }
                    if (procOff != null && newProc != null) {
                        strIdx[newProc]?.let { idx ->
                            writeStringAttr(buf, procOff, idx)
                            isolatedProcesses++
                        }
                    }
                }
            }

            if (isolatedAffinities > 0) changes.add("Isolated $isolatedAffinities taskAffinity value(s)")
            if (isolatedProcesses > 0) changes.add("Isolated $isolatedProcesses global process name(s)")

            // Insert android:label onto <application> if it wasn't originally present
            if (labelNeedsInsertOnApp && !appLabelInserted && newLabel != null) {
                val lblIdx = strIdx[newLabel]
                val lblNameIdx = strIdx["label"]
                if (lblIdx != null && lblNameIdx != null) {
                    data = insertStringAttrOnApplication(data, fileHeaderSize, androidNsIdx, lblNameIdx, lblIdx)
                    changes.add("android:label=\"$newLabel\" (added)")
                }
            }

            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(4, data.size)
            writeAtomic(manifestFile, data)

            // 4. Custom Launcher Icon replacement (adaptive-safe!)
            val iconBytes = options.customIconPngBytes
            if (iconBytes != null && iconBytes.isNotEmpty()) {
                val iconRes = applyCustomLauncherIcon(unzippedDir, manifestFile, iconBytes)
                iconReplaced = iconRes.first
                if (iconRes.first) {
                    changes.add(iconRes.second)
                } else {
                    warnings.add(iconRes.second)
                }
            }

            return DeepCloneResult(
                modified = changes.isNotEmpty(),
                appliedChanges = changes,
                warnings = warnings,
                iconReplaced = iconReplaced,
                strippedSharedUserId = strippedSharedUser,
                isolatedAffinities = isolatedAffinities,
                isolatedProcesses = isolatedProcesses
            )
        } catch (e: Exception) {
            return DeepCloneResult(
                modified = changes.isNotEmpty(),
                appliedChanges = changes,
                warnings = warnings + (e.message ?: e.javaClass.simpleName),
                iconReplaced = iconReplaced,
                strippedSharedUserId = strippedSharedUser,
                isolatedAffinities = isolatedAffinities,
                isolatedProcesses = isolatedProcesses
            )
        }
    }

    /**
     * Replaces `<application android:icon>` and `android:roundIcon` with a newly registered
     * `res/mipmap-xxxhdpi-v4/gadgeter_clone_icon.png` resource (overrides adaptive XML icons too!).
     * Falls back to overwriting existing resolved mipmap/drawable PNGs if ARSC patching isn't supported.
     */
    fun applyCustomLauncherIcon(
        unzippedDir: File,
        manifestFile: File,
        iconPngBytes: ByteArray
    ): Pair<Boolean, String> {
        if (!isValidPng(iconPngBytes)) {
            return false to "Custom icon skipped (invalid PNG image)"
        }
        val arscFile = File(unzippedDir, "resources.arsc")
        if (!arscFile.exists()) {
            return false to "Custom icon skipped (resources.arsc missing)"
        }

        // Primary path: inject new mipmap entry & repoint android:icon + android:roundIcon
        try {
            val originalArsc = arscFile.readBytes()
            val appended = NetworkSecurityPatcher.appendTypedResourceSafely(
                original = originalArsc,
                typeName = "mipmap",
                resPath = CLONE_ICON_RES_PATH,
                resName = CLONE_ICON_RES_NAME
            )
            if (appended != null) {
                val (updatedArsc, newIconResId) = appended
                val verifiedPath = NetworkSecurityPatcher.resolveResourceFilePath(updatedArsc, newIconResId)
                if (verifiedPath == CLONE_ICON_RES_PATH && NetworkSecurityPatcher.verifyArscChunks(updatedArsc)) {
                    val destIcon = File(unzippedDir, CLONE_ICON_RES_PATH)
                    destIcon.parentFile?.mkdirs()
                    writeAtomic(destIcon, iconPngBytes)
                    writeAtomic(arscFile, updatedArsc)

                    val patchRes = AxmlPatcher.applyApplicationAttrs(
                        manifestFile,
                        listOf(
                            AxmlPatcher.AttrSpec.reference("icon", AxmlPatcher.RES_ID_ICON, newIconResId),
                            AxmlPatcher.AttrSpec.reference("roundIcon", AxmlPatcher.RES_ID_ROUND_ICON, newIconResId)
                        )
                    )
                    if (patchRes.modified) {
                        return true to "Replaced launcher icon ($CLONE_ICON_RES_PATH -> 0x${newIconResId.toUInt().toString(16)})"
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through to direct overwrite strategy
        }

        // Fallback path: overwrite existing resolved PNG/WebP icon files across density buckets
        val arscBytes = arscFile.readBytes()
        val refIds = listOfNotNull(
            AxmlPatcher.findApplicationAttrRefId(manifestFile, "icon", AxmlPatcher.RES_ID_ICON),
            AxmlPatcher.findApplicationAttrRefId(manifestFile, "roundIcon", AxmlPatcher.RES_ID_ROUND_ICON)
        ).distinct()

        var overwritten = 0
        for (refId in refIds) {
            val paths = NetworkSecurityPatcher.resolveAllResourceFilePaths(arscBytes, refId)
            for (relPath in paths) {
                if (relPath.endsWith(".png", ignoreCase = true) || relPath.endsWith(".webp", ignoreCase = true)) {
                    val target = File(unzippedDir, relPath)
                    target.parentFile?.mkdirs()
                    writeAtomic(target, iconPngBytes)
                    overwritten++
                }
            }
        }
        return if (overwritten > 0) {
            true to "Overwrote $overwritten existing launcher icon file(s)"
        } else {
            false to "Could not replace launcher icon (unsupported resources.arsc format)"
        }
    }

    private fun removeAttrFromElement(
        input: ByteArray,
        startOffset: Int,
        targetElement: String,
        attrName: String,
        attrResId: Int
    ): Pair<ByteArray, Boolean> {
        val pool = AxmlPatcher.findChunk(input, startOffset, AxmlPatcher.RES_STRING_POOL_TYPE) ?: return input to false
        val strings = AxmlPatcher.readStrings(input, pool.offset)
        val androidNsIdx = strings.indexOf(AxmlPatcher.ANDROID_NAMESPACE)
        if (androidNsIdx == -1) return input to false
        val resMap = AxmlPatcher.findChunk(input, startOffset, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
        val resIds = if (resMap != null) AxmlPatcher.readResourceIds(input, resMap.offset) else IntArray(0)

        val buf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        var offset = startOffset
        while (offset + 8 <= input.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > input.size) break
            if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && offset + 36 <= input.size) {
                val elemNameIdx = buf.getInt(offset + 20)
                if (elemNameIdx in strings.indices && strings[elemNameIdx] == targetElement) {
                    val attrOff = AxmlPatcher.findExistingAttributeOffset(
                        input, offset, androidNsIdx, strings, resIds, attrName, attrResId
                    ) ?: return input to false
                    val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                    val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                    val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                    val attrsBase = offset + headerSize + attrStart
                    val removedIndex1Based = ((attrOff - attrsBase) / attrSize) + 1

                    val out = ByteArrayOutputStream(input.size - attrSize)
                    out.write(input, 0, attrOff)
                    out.write(input, attrOff + attrSize, input.size - (attrOff + attrSize))
                    val result = out.toByteArray()
                    val rBuf = ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN)
                    rBuf.putInt(offset + 4, chunkSize - attrSize)
                    rBuf.putShort(offset + 28, (attrCount - 1).toShort())
                    // Adjust idIndex/classIndex/styleIndex if shifted
                    for (idxFieldOff in listOf(offset + 30, offset + 32, offset + 34)) {
                        val cur = rBuf.getShort(idxFieldOff).toInt() and 0xFFFF
                        if (cur == removedIndex1Based) rBuf.putShort(idxFieldOff, 0.toShort())
                        else if (cur > removedIndex1Based) rBuf.putShort(idxFieldOff, (cur - 1).toShort())
                    }
                    rBuf.putInt(4, result.size)
                    return result to true
                }
            }
            offset += chunkSize
        }
        return input to false
    }

    private fun insertStringAttrOnApplication(
        input: ByteArray,
        startOffset: Int,
        androidNsIdx: Int,
        attrNameIdx: Int,
        stringValueIdx: Int
    ): ByteArray {
        val pool = AxmlPatcher.findChunk(input, startOffset, AxmlPatcher.RES_STRING_POOL_TYPE) ?: return input
        val strings = AxmlPatcher.readStrings(input, pool.offset)
        val buf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        var offset = startOffset
        while (offset + 8 <= input.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val headerSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > input.size) break
            if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && offset + 36 <= input.size) {
                val elemNameIdx = buf.getInt(offset + 20)
                if (elemNameIdx in strings.indices && strings[elemNameIdx] == "application") {
                    val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                    val attrSize = buf.getShort(offset + 26).toInt() and 0xFFFF
                    val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                    val insertPos = offset + headerSize + attrStart + attrCount * attrSize
                    val newAttr = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
                        putInt(androidNsIdx)
                        putInt(attrNameIdx)
                        putInt(stringValueIdx) // rawValue
                        putShort(8.toShort()) // valueSize
                        put(0.toByte()) // res0
                        put(AxmlPatcher.TYPE_STRING.toByte())
                        putInt(stringValueIdx) // data
                    }.array()
                    val out = ByteArrayOutputStream(input.size + 20)
                    out.write(input, 0, insertPos)
                    out.write(newAttr)
                    out.write(input, insertPos, input.size - insertPos)
                    val res = out.toByteArray()
                    val rBuf = ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN)
                    rBuf.putInt(offset + 4, chunkSize + 20)
                    rBuf.putShort(offset + 28, (attrCount + 1).toShort())
                    rBuf.putInt(4, res.size)
                    return res
                }
            }
            offset += chunkSize
        }
        return input
    }

    private fun scanStartElements(
        data: ByteArray,
        startOffset: Int,
        strings: List<String>,
        onElement: (elemOffset: Int, elemName: String) -> Unit
    ) {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        var offset = startOffset
        while (offset + 8 <= data.size) {
            val type = buf.getShort(offset).toInt() and 0xFFFF
            val size = buf.getInt(offset + 4)
            if (size < 8 || offset + size > data.size) break
            if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && offset + 36 <= data.size) {
                val nameIdx = buf.getInt(offset + 20)
                if (nameIdx in strings.indices) {
                    onElement(offset, strings[nameIdx])
                }
            }
            offset += size
        }
    }

    private fun readStringAttr(data: ByteArray, attrOff: Int, strings: List<String>): String? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val valType = buf.get(attrOff + 15).toInt() and 0xFF
        val dataIdx = buf.getInt(attrOff + 16)
        if (valType == AxmlPatcher.TYPE_STRING && dataIdx in strings.indices) return strings[dataIdx]
        val rawIdx = buf.getInt(attrOff + 8)
        if (rawIdx in strings.indices) return strings[rawIdx]
        return null
    }

    private fun writeStringAttr(buf: ByteBuffer, attrOff: Int, stringIndex: Int) {
        buf.putInt(attrOff + 8, stringIndex)
        buf.putShort(attrOff + 12, 8.toShort())
        buf.put(attrOff + 14, 0.toByte())
        buf.put(attrOff + 15, AxmlPatcher.TYPE_STRING.toByte())
        buf.putInt(attrOff + 16, stringIndex)
    }

    private fun rewriteScopedValue(raw: String, oldPkg: String, newPkg: String, suffix: String): String {
        return when {
            raw == oldPkg -> newPkg
            raw.startsWith("$oldPkg.") -> "$newPkg.${raw.substring(oldPkg.length + 1)}"
            else -> "$raw$suffix"
        }
    }

    private fun writeAtomic(target: File, data: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}
