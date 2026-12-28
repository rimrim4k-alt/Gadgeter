package top.wsdx233.gadgeter.patcher

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * Pure-Kotlin, zero-ARSC Interactive Manifest & Component Radar parser.
 *
 * Reads binary `AndroidManifest.xml` (AXML) directly from any APK (including 1 GB+ games)
 * and extracts permissions (with risk tier), all components (Activity, Activity-Alias,
 * Service, Receiver, Provider), exported state, authorities, and intent-filter Deep Links.
 */
object ManifestRadarParser {

    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103

    private const val STRING_POOL_UTF8_FLAG = 0x00000100
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    private const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
    private const val RES_ID_NAME = 0x01010003
    private const val RES_ID_PERMISSION = 0x01010006
    private const val RES_ID_ENABLED = 0x0101000E
    private const val RES_ID_EXPORTED = 0x01010010
    private const val RES_ID_AUTHORITIES = 0x01010018
    private const val RES_ID_SCHEME = 0x01010027
    private const val RES_ID_HOST = 0x01010028
    private const val RES_ID_PATH_PREFIX = 0x0101002B
    private const val RES_ID_TARGET_ACTIVITY = 0x01010202
    private const val RES_ID_VERSION_NAME = 0x0101021C
    private const val RES_ID_MIN_SDK = 0x0101020C
    private const val RES_ID_TARGET_SDK = 0x01010270

    enum class ComponentKind {
        APPLICATION,
        ACTIVITY,
        SERVICE,
        RECEIVER,
        PROVIDER
    }

    enum class PermissionLevel {
        DANGEROUS,
        SENSITIVE,
        NORMAL
    }

    data class PermissionItem(
        val name: String,
        val shortName: String,
        val level: PermissionLevel
    )

    data class IntentFilterInfo(
        val actions: List<String>,
        val categories: List<String>,
        val deepLinks: List<String>
    )

    data class ComponentItem(
        val kind: ComponentKind,
        val name: String,
        val shortName: String,
        val exported: Boolean,
        val exportedExplicit: Boolean,
        val enabled: Boolean,
        val permission: String? = null,
        val authorities: String? = null,
        val targetActivity: String? = null,
        val isLauncher: Boolean = false,
        val intentFilters: List<IntentFilterInfo> = emptyList()
    ) {
        val deepLinks: List<String>
            get() = intentFilters.flatMap { it.deepLinks }.distinct()
    }

    data class RadarReport(
        val packageName: String,
        val versionName: String,
        val minSdk: String,
        val targetSdk: String,
        val permissions: List<PermissionItem>,
        val components: List<ComponentItem>,
        val deepLinks: List<String>,
        val error: String? = null
    ) {
        val exportedCount: Int get() = components.count { it.exported && it.kind != ComponentKind.APPLICATION }
        val dangerousPermissionCount: Int get() = permissions.count { it.level == PermissionLevel.DANGEROUS }
    }

    private data class ParsedAttr(
        val namespace: String,
        val name: String,
        val resId: Int,
        val value: String?,
        val boolValue: Boolean?,
        val intValue: Int?
    )

    private class MutableComponent(
        val kind: ComponentKind,
        val name: String,
        val exportedExplicit: Boolean,
        val exportedRaw: Boolean?,
        val enabled: Boolean,
        val permission: String?,
        val authorities: String?,
        val targetActivity: String?
    ) {
        val filters = ArrayList<IntentFilterInfo>()
    }

    private val DANGEROUS_PERMISSIONS = setOf(
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.READ_CALL_LOG",
        "android.permission.WRITE_CALL_LOG",
        "android.permission.READ_SMS",
        "android.permission.SEND_SMS",
        "android.permission.RECEIVE_SMS",
        "android.permission.READ_PHONE_STATE",
        "android.permission.CALL_PHONE",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.POST_NOTIFICATIONS",
        "android.permission.BODY_SENSORS",
        "android.permission.BLUETOOTH_CONNECT",
        "android.permission.BLUETOOTH_SCAN"
    )

    private val SENSITIVE_PERMISSIONS = setOf(
        "android.permission.SYSTEM_ALERT_WINDOW",
        "android.permission.REQUEST_INSTALL_PACKAGES",
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.QUERY_ALL_PACKAGES",
        "android.permission.BIND_ACCESSIBILITY_SERVICE",
        "android.permission.PACKAGE_USAGE_STATS",
        "android.permission.WRITE_SETTINGS"
    )

    fun parseFromApk(apkFile: File): RadarReport {
        if (!apkFile.exists() || !apkFile.isFile) {
            return RadarReport("", "", "", "", emptyList(), emptyList(), emptyList(), "APK not found")
        }
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry("AndroidManifest.xml")
                    ?: return RadarReport("", "", "", "", emptyList(), emptyList(), emptyList(), "AndroidManifest.xml missing")
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                parseBytes(bytes)
            }
        }.getOrElse { t ->
            RadarReport("", "", "", "", emptyList(), emptyList(), emptyList(), t.message ?: "Parse failed")
        }
    }

    fun parseBytes(data: ByteArray): RadarReport {
        if (data.size < 8) {
            return RadarReport("", "", "", "", emptyList(), emptyList(), emptyList(), "Truncated manifest")
        }
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if ((buf.getShort(0).toInt() and 0xFFFF) != RES_XML_TYPE) {
            return RadarReport("", "", "", "", emptyList(), emptyList(), emptyList(), "Not a binary AXML manifest")
        }

        val headerSize = (buf.getShort(2).toInt() and 0xFFFF).coerceAtLeast(8)
        val totalSize = buf.getInt(4).let { if (it in 8..data.size) it else data.size }

        var strings: List<String> = emptyList()
        var resIds = IntArray(0)
        var packageName = ""
        var versionName = ""
        var minSdk = ""
        var targetSdk = ""

        val perms = LinkedHashMap<String, PermissionItem>()
        val components = ArrayList<ComponentItem>()

        var currentComp: MutableComponent? = null
        var inFilter = false
        val filterActions = ArrayList<String>()
        val filterCats = ArrayList<String>()
        val filterLinks = ArrayList<String>()

        var offset = headerSize
        while (offset + 8 <= totalSize) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > totalSize) break

            when (chunkType) {
                RES_STRING_POOL_TYPE -> {
                    strings = readStringPool(data, offset, chunkSize)
                }
                RES_XML_RESOURCE_MAP_TYPE -> {
                    val mapStart = offset + chunkHeaderSize.coerceAtLeast(8)
                    val count = ((offset + chunkSize) - mapStart) / 4
                    if (count > 0) {
                        resIds = IntArray(count) { i -> buf.getInt(mapStart + i * 4) }
                    }
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    if (offset + chunkHeaderSize + 20 <= totalSize) {
                        val elemName = stringAt(strings, buf.getInt(offset + 20))
                        val attrStart = buf.getShort(offset + 24).toInt() and 0xFFFF
                        val attrSize = (buf.getShort(offset + 26).toInt() and 0xFFFF).coerceAtLeast(20)
                        val attrCount = buf.getShort(offset + 28).toInt() and 0xFFFF
                        val attrsBase = offset + 16 + attrStart

                        val attrs = ArrayList<ParsedAttr>(attrCount)
                        for (i in 0 until attrCount) {
                            val aOff = attrsBase + i * attrSize
                            if (aOff + 20 > offset + chunkSize) break
                            val ns = stringAt(strings, buf.getInt(aOff))
                            val aNameIdx = buf.getInt(aOff + 4)
                            val rawIdx = buf.getInt(aOff + 8)
                            val valType = buf.get(aOff + 15).toInt() and 0xFF
                            val valData = buf.getInt(aOff + 16)
                            val aName = stringAt(strings, aNameIdx)
                            val resId = if (aNameIdx in resIds.indices) resIds[aNameIdx] else 0

                            val strVal = when {
                                rawIdx >= 0 -> stringAt(strings, rawIdx).takeIf { it.isNotEmpty() }
                                valType == TYPE_STRING -> stringAt(strings, valData).takeIf { it.isNotEmpty() }
                                valType == TYPE_INT_DEC || valType == TYPE_INT_HEX -> valData.toString()
                                valType == TYPE_INT_BOOLEAN -> (valData != 0).toString()
                                else -> null
                            }
                            val boolVal = when (valType) {
                                TYPE_INT_BOOLEAN, TYPE_INT_DEC, TYPE_INT_HEX -> valData != 0
                                else -> strVal?.trim()?.lowercase()?.let {
                                    when (it) {
                                        "true", "1", "-1" -> true
                                        "false", "0" -> false
                                        else -> null
                                    }
                                }
                            }
                            val intVal = if (valType == TYPE_INT_DEC || valType == TYPE_INT_HEX) valData else strVal?.toIntOrNull()
                            attrs.add(ParsedAttr(ns, aName, resId, strVal, boolVal, intVal))
                        }

                        when (elemName) {
                            "manifest" -> {
                                attrs.firstOrNull { it.name == "package" }?.value?.let {
                                    if (it.isNotBlank()) packageName = it.trim()
                                }
                                attrs.findAttr("versionName", RES_ID_VERSION_NAME)?.value?.let {
                                    if (it.isNotBlank()) versionName = it
                                }
                            }
                            "uses-sdk" -> {
                                attrs.findAttr("minSdkVersion", RES_ID_MIN_SDK)?.let {
                                    minSdk = it.intValue?.toString() ?: it.value.orEmpty()
                                }
                                attrs.findAttr("targetSdkVersion", RES_ID_TARGET_SDK)?.let {
                                    targetSdk = it.intValue?.toString() ?: it.value.orEmpty()
                                }
                            }
                            "uses-permission", "uses-permission-sdk-23" -> {
                                val permName = attrs.findAttr("name", RES_ID_NAME)?.value?.trim().orEmpty()
                                if (permName.isNotEmpty() && permName !in perms) {
                                    perms[permName] = PermissionItem(
                                        name = permName,
                                        shortName = permName.substringAfterLast('.'),
                                        level = classifyPermission(permName)
                                    )
                                }
                            }
                            "application" -> {
                                val appName = resolveClassName(packageName, attrs.findAttr("name", RES_ID_NAME)?.value)
                                if (!appName.isNullOrBlank()) {
                                    components.add(
                                        ComponentItem(
                                            kind = ComponentKind.APPLICATION,
                                            name = appName,
                                            shortName = appName.substringAfterLast('.'),
                                            exported = false,
                                            exportedExplicit = false,
                                            enabled = true
                                        )
                                    )
                                }
                            }
                            "activity", "activity-alias", "service", "receiver", "provider" -> {
                                val kind = when (elemName) {
                                    "activity", "activity-alias" -> ComponentKind.ACTIVITY
                                    "service" -> ComponentKind.SERVICE
                                    "receiver" -> ComponentKind.RECEIVER
                                    else -> ComponentKind.PROVIDER
                                }
                                val name = resolveClassName(packageName, attrs.findAttr("name", RES_ID_NAME)?.value).orEmpty()
                                val targetAct = if (elemName == "activity-alias") {
                                    resolveClassName(packageName, attrs.findAttr("targetActivity", RES_ID_TARGET_ACTIVITY)?.value)
                                } else null
                                val expAttr = attrs.findAttr("exported", RES_ID_EXPORTED)
                                val enabled = attrs.findAttr("enabled", RES_ID_ENABLED)?.boolValue ?: true
                                val perm = attrs.findAttr("permission", RES_ID_PERMISSION)?.value?.takeIf { it.isNotBlank() }
                                val auth = attrs.findAttr("authorities", RES_ID_AUTHORITIES)?.value?.takeIf { it.isNotBlank() }
                                if (name.isNotBlank()) {
                                    currentComp = MutableComponent(
                                        kind = kind,
                                        name = name,
                                        exportedExplicit = expAttr != null,
                                        exportedRaw = expAttr?.boolValue,
                                        enabled = enabled,
                                        permission = perm,
                                        authorities = auth,
                                        targetActivity = targetAct
                                    )
                                }
                            }
                            "intent-filter" -> {
                                if (currentComp != null) {
                                    inFilter = true
                                    filterActions.clear()
                                    filterCats.clear()
                                    filterLinks.clear()
                                }
                            }
                            "action" -> {
                                if (inFilter) {
                                    attrs.findAttr("name", RES_ID_NAME)?.value?.let {
                                        if (it.isNotBlank()) filterActions.add(it)
                                    }
                                }
                            }
                            "category" -> {
                                if (inFilter) {
                                    attrs.findAttr("name", RES_ID_NAME)?.value?.let {
                                        if (it.isNotBlank()) filterCats.add(it)
                                    }
                                }
                            }
                            "data" -> {
                                if (inFilter) {
                                    val scheme = attrs.findAttr("scheme", RES_ID_SCHEME)?.value
                                    val host = attrs.findAttr("host", RES_ID_HOST)?.value
                                    val pathPrefix = attrs.findAttr("pathPrefix", RES_ID_PATH_PREFIX)?.value
                                    if (!scheme.isNullOrBlank()) {
                                        val link = buildString {
                                            append(scheme).append("://")
                                            append(host.orEmpty())
                                            if (!pathPrefix.isNullOrBlank()) append(pathPrefix)
                                        }
                                        filterLinks.add(link)
                                    }
                                }
                            }
                        }
                    }
                }
                RES_XML_END_ELEMENT_TYPE -> {
                    if (offset + 24 <= totalSize) {
                        val elemName = stringAt(strings, buf.getInt(offset + 20))
                        when (elemName) {
                            "intent-filter" -> {
                                val comp = currentComp
                                if (inFilter && comp != null) {
                                    comp.filters.add(
                                        IntentFilterInfo(
                                            actions = filterActions.toList(),
                                            categories = filterCats.toList(),
                                            deepLinks = filterLinks.toList()
                                        )
                                    )
                                }
                                inFilter = false
                            }
                            "activity", "activity-alias", "service", "receiver", "provider" -> {
                                val comp = currentComp
                                if (comp != null) {
                                    val implicitExported = comp.filters.isNotEmpty() && comp.kind != ComponentKind.PROVIDER
                                    val isExported = comp.exportedRaw ?: implicitExported
                                    val isLauncher = comp.filters.any { f ->
                                        "android.intent.action.MAIN" in f.actions &&
                                            ("android.intent.category.LAUNCHER" in f.categories ||
                                                "android.intent.category.LEANBACK_LAUNCHER" in f.categories)
                                    }
                                    val displayName = comp.name
                                    components.add(
                                        ComponentItem(
                                            kind = comp.kind,
                                            name = displayName,
                                            shortName = displayName.substringAfterLast('.'),
                                            exported = isExported,
                                            exportedExplicit = comp.exportedExplicit,
                                            enabled = comp.enabled,
                                            permission = comp.permission,
                                            authorities = comp.authorities,
                                            targetActivity = comp.targetActivity,
                                            isLauncher = isLauncher,
                                            intentFilters = comp.filters.toList()
                                        )
                                    )
                                }
                                currentComp = null
                                inFilter = false
                            }
                        }
                    }
                }
            }
            offset += chunkSize
        }

        val allDeepLinks = components.flatMap { it.deepLinks }.distinct().sorted()
        val sortedPerms = perms.values.sortedWith(
            compareBy({ it.level.ordinal }, { it.shortName })
        )
        val sortedComps = components.sortedWith(
            compareBy({ it.kind.ordinal }, { !it.isLauncher }, { !it.exported }, { it.shortName })
        )

        return RadarReport(
            packageName = packageName,
            versionName = versionName,
            minSdk = minSdk,
            targetSdk = targetSdk,
            permissions = sortedPerms,
            components = sortedComps,
            deepLinks = allDeepLinks
        )
    }

    private fun classifyPermission(name: String): PermissionLevel = when {
        name in DANGEROUS_PERMISSIONS -> PermissionLevel.DANGEROUS
        name in SENSITIVE_PERMISSIONS -> PermissionLevel.SENSITIVE
        else -> PermissionLevel.NORMAL
    }

    private fun List<ParsedAttr>.findAttr(localName: String, resId: Int): ParsedAttr? {
        firstOrNull { it.resId == resId && resId != 0 }?.let { return it }
        firstOrNull { it.namespace == ANDROID_NAMESPACE && it.name == localName }?.let { return it }
        return firstOrNull { it.name == localName || it.name == "android:$localName" }
    }

    private fun readStringPool(data: ByteArray, poolOffset: Int, poolSize: Int): List<String> {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        if (poolOffset + 28 > data.size) return emptyList()
        val stringCount = buf.getInt(poolOffset + 8)
        val flags = buf.getInt(poolOffset + 16)
        val stringsStart = buf.getInt(poolOffset + 20)
        val isUtf8 = (flags and STRING_POOL_UTF8_FLAG) != 0
        if (stringCount <= 0 || stringCount > 100_000) return emptyList()

        val offsetsBase = poolOffset + 28
        val dataBase = poolOffset + stringsStart
        val poolEnd = (poolOffset + poolSize).coerceAtMost(data.size)
        val result = ArrayList<String>(stringCount)

        for (i in 0 until stringCount) {
            val offPos = offsetsBase + i * 4
            if (offPos + 4 > poolEnd) break
            var strPos = dataBase + buf.getInt(offPos)
            if (strPos < dataBase || strPos >= poolEnd) {
                result.add("")
                continue
            }
            if (isUtf8) {
                val first = data[strPos].toInt() and 0xFF
                strPos = if ((first and 0x80) != 0) (strPos + 2).coerceAtMost(poolEnd) else (strPos + 1).coerceAtMost(poolEnd)
                if (strPos >= poolEnd) {
                    result.add("")
                    continue
                }
                val b0 = data[strPos].toInt() and 0xFF
                val (byteLen, byteStart) = if ((b0 and 0x80) != 0 && strPos + 1 < poolEnd) {
                    val b1 = data[strPos + 1].toInt() and 0xFF
                    (((b0 and 0x7F) shl 8) or b1) to (strPos + 2)
                } else {
                    b0 to (strPos + 1)
                }
                val end = (byteStart + byteLen).coerceAtMost(poolEnd)
                result.add(if (byteStart <= end) String(data, byteStart, end - byteStart, Charsets.UTF_8) else "")
            } else {
                if (strPos + 2 > poolEnd) {
                    result.add("")
                    continue
                }
                val first = buf.getShort(strPos).toInt() and 0xFFFF
                strPos += 2
                val charLen = if ((first and 0x8000) != 0 && strPos + 2 <= poolEnd) {
                    val low = buf.getShort(strPos).toInt() and 0xFFFF
                    strPos += 2
                    ((first and 0x7FFF) shl 16) or low
                } else first
                val end = (strPos + charLen * 2).coerceAtMost(poolEnd)
                result.add(if (strPos <= end) String(data, strPos, end - strPos, Charsets.UTF_16LE) else "")
            }
        }
        return result
    }

    private fun stringAt(strings: List<String>, index: Int): String =
        if (index in strings.indices) strings[index] else ""

    private fun resolveClassName(packageName: String, rawName: String?): String? {
        val name = rawName?.trim().orEmpty()
        if (name.isEmpty()) return null
        return when {
            name.startsWith(".") && packageName.isNotEmpty() -> packageName + name
            !name.contains(".") && packageName.isNotEmpty() -> "$packageName.$name"
            else -> name
        }
    }
}
