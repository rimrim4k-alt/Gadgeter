package top.wsdx233.gadgeter.patcher

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Surgical binary AndroidManifest.xml package cloner for Side-by-Side installation.
 *
 * Updates `<manifest package="...">`, expands relative component class names so they
 * keep resolving to the original DEX classes, and rewrites colliding `<provider android:authorities>`
 * and app-defined `<permission>` names without modifying unrelated class strings.
 */
object PackageCloner {

    private val componentTags = setOf(
        "application", "activity", "activity-alias", "service", "receiver", "provider"
    )

    private val segmentRegex = Regex("^[a-zA-Z][a-zA-Z0-9_]*$")

    data class CloneResult(
        val modified: Boolean,
        val oldPackageName: String = "",
        val newPackageName: String = "",
        val rewrittenAuthorities: Int = 0,
        val rewrittenPermissions: Int = 0,
        val expandedComponents: Int = 0,
        val error: String? = null
    )

    fun normalizeSuffix(rawSuffix: String): String? {
        val cleaned = rawSuffix.trim()
            .lowercase()
            .replace(Regex("[^a-z0-9._]"), "")
            .replace(Regex("\\.+"), ".")
            .trimEnd('.')
        if (cleaned.isBlank()) return null
        val withDot = if (cleaned.startsWith(".")) cleaned else ".$cleaned"
        val segments = withDot.removePrefix(".").split(".")
        if (segments.isEmpty() || segments.any { !segmentRegex.matches(it) }) return null
        return withDot
    }

    fun clonePackage(manifestFile: File, rawSuffix: String): CloneResult {
        if (!manifestFile.exists() || !manifestFile.isFile) {
            return CloneResult(modified = false, error = "AndroidManifest.xml not found")
        }
        val suffix = normalizeSuffix(rawSuffix)
            ?: return CloneResult(modified = false, error = "Invalid package suffix: \"$rawSuffix\"")

        return try {
            var data = manifestFile.readBytes()
            if (data.size < 8) return CloneResult(modified = false, error = "AXML too small")

            val headerBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if ((headerBuf.getShort(0).toInt() and 0xFFFF) != AxmlPatcher.RES_XML_TYPE) {
                return CloneResult(modified = false, error = "Not a valid binary XML file")
            }
            val fileHeaderSize = headerBuf.getShort(2).toInt() and 0xFFFF

            val initialPool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                ?: return CloneResult(modified = false, error = "Missing AXML string pool")
            var strings = AxmlPatcher.readStrings(data, initialPool.offset)
            val androidNsIdx = strings.indexOf(AxmlPatcher.ANDROID_NAMESPACE)
            if (androidNsIdx == -1) {
                return CloneResult(modified = false, error = "Missing Android namespace in manifest")
            }
            val resMap = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            val resIds = if (resMap != null) AxmlPatcher.readResourceIds(data, resMap.offset) else IntArray(0)

            // Pass 1: Read old package name & collect all strings we need to append
            var oldPackage = ""
            val stringsToAdd = LinkedHashSet<String>()
            val customPermRenames = LinkedHashMap<String, String>()

            scanStartElements(data, fileHeaderSize, strings) { elemOffset, elemName ->
                if (elemName == "manifest" && oldPackage.isBlank()) {
                    val pkgAttrOff = findUnnamespacedAttrOffset(data, elemOffset, strings, "package")
                    if (pkgAttrOff != null) {
                        oldPackage = readStringAttr(data, pkgAttrOff, strings).orEmpty()
                    }
                }
            }

            if (oldPackage.isBlank()) {
                return CloneResult(modified = false, error = "Could not find package attribute on <manifest>")
            }
            if (oldPackage.endsWith(suffix, ignoreCase = true)) {
                return CloneResult(modified = false, oldPackageName = oldPackage, newPackageName = oldPackage)
            }

            val newPackage = "$oldPackage$suffix"
            stringsToAdd.add(newPackage)

            // Collect custom <permission> names, <provider> authorities, and relative component names
            scanStartElements(data, fileHeaderSize, strings) { elemOffset, elemName ->
                when (elemName) {
                    "permission" -> {
                        val nameOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOffset, androidNsIdx, strings, resIds, "name", AxmlPatcher.RES_ID_NAME
                        )
                        val permName = nameOff?.let { readStringAttr(data, it, strings) }
                        if (!permName.isNullOrBlank() && (permName == oldPackage || permName.startsWith("$oldPackage."))) {
                            val newPerm = rewritePrefix(permName, oldPackage, newPackage)
                            customPermRenames[permName] = newPerm
                            stringsToAdd.add(newPerm)
                        }
                    }
                    "provider" -> {
                        val authOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOffset, androidNsIdx, strings, resIds, "authorities", AxmlPatcher.RES_ID_AUTHORITIES
                        )
                        val rawAuth = authOff?.let { readStringAttr(data, it, strings) }
                        if (!rawAuth.isNullOrBlank()) {
                            val updatedAuth = rewriteAuthorities(rawAuth, oldPackage, newPackage, suffix)
                            if (updatedAuth != rawAuth) {
                                stringsToAdd.add(updatedAuth)
                            }
                        }
                    }
                }

                if (elemName in componentTags) {
                    val nameOff = AxmlPatcher.findExistingAttributeOffset(
                        data, elemOffset, androidNsIdx, strings, resIds, "name", AxmlPatcher.RES_ID_NAME
                    )
                    val className = nameOff?.let { readStringAttr(data, it, strings) }
                    if (!className.isNullOrBlank()) {
                        val expanded = expandRelativeClassName(className, oldPackage)
                        if (expanded != null) stringsToAdd.add(expanded)
                    }
                    if (elemName == "activity-alias") {
                        val targetOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOffset, androidNsIdx, strings, resIds, "targetActivity", AxmlPatcher.RES_ID_TARGET_ACTIVITY
                        )
                        val targetClass = targetOff?.let { readStringAttr(data, it, strings) }
                        if (!targetClass.isNullOrBlank()) {
                            val expanded = expandRelativeClassName(targetClass, oldPackage)
                            if (expanded != null) stringsToAdd.add(expanded)
                        }
                    }
                }
            }

            // Append all new strings once so existing indices never shift
            val stringIndexMap = HashMap<String, Int>(strings.size + stringsToAdd.size)
            strings.forEachIndexed { idx, value -> stringIndexMap.putIfAbsent(value, idx) }

            for (candidate in stringsToAdd) {
                if (!stringIndexMap.containsKey(candidate)) {
                    val pool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                        ?: return CloneResult(modified = false, error = "Lost string pool during append")
                    val (updated, idx) = AxmlPatcher.appendString(data, pool, candidate)
                    data = updated
                    stringIndexMap[candidate] = idx
                }
            }

            // Refresh pool strings and resource IDs on the finalized buffer
            val finalPool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                ?: return CloneResult(modified = false, error = "Missing string pool after append")
            strings = AxmlPatcher.readStrings(data, finalPool.offset)
            val finalResMap = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            val finalResIds = if (finalResMap != null) AxmlPatcher.readResourceIds(data, finalResMap.offset) else IntArray(0)
            val finalBuf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)

            var authoritiesCount = 0
            var permissionsCount = 0
            var expandedCount = 0

            // Pass 2: Surgically repoint attribute values to their new string pool indices
            scanStartElements(data, fileHeaderSize, strings) { elemOffset, elemName ->
                when (elemName) {
                    "manifest" -> {
                        val pkgOff = findUnnamespacedAttrOffset(data, elemOffset, strings, "package")
                        if (pkgOff != null) {
                            stringIndexMap[newPackage]?.let { newIdx ->
                                writeStringAttr(finalBuf, pkgOff, newIdx)
                            }
                        }
                    }
                    "provider" -> {
                        val authOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOffset, androidNsIdx, strings, finalResIds, "authorities", AxmlPatcher.RES_ID_AUTHORITIES
                        )
                        val rawAuth = authOff?.let { readStringAttr(data, it, strings) }
                        if (authOff != null && !rawAuth.isNullOrBlank()) {
                            val updatedAuth = rewriteAuthorities(rawAuth, oldPackage, newPackage, suffix)
                            if (updatedAuth != rawAuth) {
                                stringIndexMap[updatedAuth]?.let { newIdx ->
                                    writeStringAttr(finalBuf, authOff, newIdx)
                                    authoritiesCount++
                                }
                            }
                        }
                    }
                    "permission", "uses-permission" -> {
                        val nameOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOffset, androidNsIdx, strings, finalResIds, "name", AxmlPatcher.RES_ID_NAME
                        )
                        val permName = nameOff?.let { readStringAttr(data, it, strings) }
                        val replacement = permName?.let { customPermRenames[it] }
                        if (nameOff != null && replacement != null) {
                            stringIndexMap[replacement]?.let { newIdx ->
                                writeStringAttr(finalBuf, nameOff, newIdx)
                                if (elemName == "permission") permissionsCount++
                            }
                        }
                    }
                }

                if (elemName in componentTags) {
                    val nameOff = AxmlPatcher.findExistingAttributeOffset(
                        data, elemOffset, androidNsIdx, strings, finalResIds, "name", AxmlPatcher.RES_ID_NAME
                    )
                    val className = nameOff?.let { readStringAttr(data, it, strings) }
                    val expanded = className?.let { expandRelativeClassName(it, oldPackage) }
                    if (nameOff != null && expanded != null) {
                        stringIndexMap[expanded]?.let { newIdx ->
                            writeStringAttr(finalBuf, nameOff, newIdx)
                            expandedCount++
                        }
                    }
                    if (elemName == "activity-alias") {
                        val targetOff = AxmlPatcher.findExistingAttributeOffset(
                            data, elemOffset, androidNsIdx, strings, finalResIds, "targetActivity", AxmlPatcher.RES_ID_TARGET_ACTIVITY
                        )
                        val targetClass = targetOff?.let { readStringAttr(data, it, strings) }
                        val expandedTarget = targetClass?.let { expandRelativeClassName(it, oldPackage) }
                        if (targetOff != null && expandedTarget != null) {
                            stringIndexMap[expandedTarget]?.let { newIdx ->
                                writeStringAttr(finalBuf, targetOff, newIdx)
                                expandedCount++
                            }
                        }
                    }
                }
            }

            // Update root AXML total size
            finalBuf.putInt(4, data.size)

            val tmp = File(manifestFile.parentFile, "${manifestFile.name}.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(manifestFile)) {
                tmp.copyTo(manifestFile, overwrite = true)
                tmp.delete()
            }

            CloneResult(
                modified = true,
                oldPackageName = oldPackage,
                newPackageName = newPackage,
                rewrittenAuthorities = authoritiesCount,
                rewrittenPermissions = permissionsCount,
                expandedComponents = expandedCount
            )
        } catch (e: Exception) {
            CloneResult(modified = false, error = e.message ?: e.javaClass.simpleName)
        }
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

    private fun findUnnamespacedAttrOffset(
        data: ByteArray,
        elemOffset: Int,
        strings: List<String>,
        attrName: String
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
            if (nsIdx == -1 && nameIdx in strings.indices && strings[nameIdx] == attrName) {
                return off
            }
        }
        return null
    }

    private fun readStringAttr(data: ByteArray, attrOff: Int, strings: List<String>): String? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val valType = buf.get(attrOff + 15).toInt() and 0xFF
        val dataIdx = buf.getInt(attrOff + 16)
        if (valType == AxmlPatcher.TYPE_STRING && dataIdx in strings.indices) {
            return strings[dataIdx]
        }
        val rawIdx = buf.getInt(attrOff + 8)
        if (rawIdx in strings.indices) return strings[rawIdx]
        return null
    }

    private fun writeStringAttr(buf: ByteBuffer, attrOff: Int, stringIndex: Int) {
        buf.putInt(attrOff + 8, stringIndex) // rawValue
        buf.putShort(attrOff + 12, 8.toShort()) // valueSize
        buf.put(attrOff + 14, 0.toByte()) // res0
        buf.put(attrOff + 15, AxmlPatcher.TYPE_STRING.toByte())
        buf.putInt(attrOff + 16, stringIndex) // data
    }

    private fun rewritePrefix(value: String, oldPkg: String, newPkg: String): String {
        return when {
            value == oldPkg -> newPkg
            value.startsWith("$oldPkg.") -> "$newPkg.${value.substring(oldPkg.length + 1)}"
            else -> value
        }
    }

    private fun rewriteAuthorities(raw: String, oldPkg: String, newPkg: String, suffix: String): String {
        return raw.split(";").joinToString(";") { segment ->
            val trimmed = segment.trim()
            when {
                trimmed.isEmpty() -> trimmed
                trimmed == oldPkg -> newPkg
                trimmed.startsWith("$oldPkg.") -> "$newPkg.${trimmed.substring(oldPkg.length + 1)}"
                else -> "$trimmed$suffix"
            }
        }
    }

    private fun expandRelativeClassName(className: String, oldPkg: String): String? {
        return when {
            className.startsWith(".") -> "$oldPkg$className"
            !className.contains(".") -> "$oldPkg.$className"
            else -> null
        }
    }
}
