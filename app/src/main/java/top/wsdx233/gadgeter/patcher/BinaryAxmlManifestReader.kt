package top.wsdx233.gadgeter.patcher

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

/**
 * Pure-Kotlin, zero-ARSC, zero-OOM binary AndroidManifest.xml (AXML) reader.
 *
 * Designed specifically for massive APKs/games (500 MB–4 GB+), obfuscated/AndResGuard
 * resources.arsc tables, and manifests with missing namespaces or non-standard resource chunks
 * where third-party `apk-parser` fails or runs out of memory.
 */
object BinaryAxmlManifestReader {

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
    private const val RES_ID_ENABLED = 0x0101000E
    private const val RES_ID_TARGET_ACTIVITY = 0x01010202
    private const val RES_ID_MIN_SDK_VERSION = 0x0101020C
    private const val RES_ID_VERSION_NAME = 0x0101021C
    private const val RES_ID_TARGET_SDK_VERSION = 0x01010270

    private const val ACTION_MAIN = "android.intent.action.MAIN"
    private const val CATEGORY_LAUNCHER = "android.intent.category.LAUNCHER"
    private const val CATEGORY_LEANBACK_LAUNCHER = "android.intent.category.LEANBACK_LAUNCHER"
    private const val CATEGORY_DEFAULT = "android.intent.category.DEFAULT"

    private data class ParsedAttr(
        val namespace: String,
        val name: String,
        val resId: Int,
        val value: String?,
        val boolValue: Boolean?,
        val intValue: Int?
    )

    fun parseFromApk(apkFile: File): ApkUtils.AppConfig? {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry("AndroidManifest.xml") ?: return null
                // AndroidManifest.xml is always tiny (< a few MB even for 4 GB games)
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                parseBytes(bytes)
            }
        }.getOrNull()
    }

    fun parseFromFile(manifestFile: File): ApkUtils.AppConfig? {
        if (!manifestFile.exists() || !manifestFile.isFile) return null
        return runCatching {
            parseBytes(manifestFile.readBytes())
        }.getOrNull()
    }

    fun parseBytes(data: ByteArray): ApkUtils.AppConfig? {
        if (data.size < 8) return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.getShort(0).toInt() and 0xFFFF
        if (fileType != RES_XML_TYPE) return null

        val headerSize = (buf.getShort(2).toInt() and 0xFFFF).coerceAtLeast(8)
        val totalSize = buf.getInt(4).let { if (it in 8..data.size) it else data.size }

        var strings: List<String> = emptyList()
        var resIds = IntArray(0)

        var packageName = ""
        var versionName = ""
        var minSdkVersion = ""
        var targetSdkVersion = ""
        var applicationName: String? = null

        val enabledLaunchers = LinkedHashSet<String>()
        val disabledLaunchers = LinkedHashSet<String>()
        val secondaryLaunchers = LinkedHashSet<String>()
        val otherActivities = LinkedHashSet<String>()
        val providers = LinkedHashSet<String>()
        val servicesAndReceivers = LinkedHashSet<String>()

        var currentComponent: String? = null
        var currentComponentEnabled = true
        var insideActivityTag = false
        var inIntentFilter = false
        var hasMainAction = false
        var hasLauncherCategory = false
        var hasLeanbackOrDefault = false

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
                        resIds = IntArray(count) { i ->
                            buf.getInt(mapStart + i * 4)
                        }
                    }
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    if (offset + chunkHeaderSize + 20 <= totalSize) {
                        val nameIdx = buf.getInt(offset + 20)
                        val elemName = stringAt(strings, nameIdx)
                        val attrStart = (buf.getShort(offset + 24).toInt() and 0xFFFF)
                        val attrSize = (buf.getShort(offset + 26).toInt() and 0xFFFF).coerceAtLeast(20)
                        val attrCount = (buf.getShort(offset + 28).toInt() and 0xFFFF)
                        val attrsBase = offset + 16 + attrStart

                        val attrs = ArrayList<ParsedAttr>(attrCount)
                        for (i in 0 until attrCount) {
                            val aOff = attrsBase + i * attrSize
                            if (aOff + 20 > offset + chunkSize) break
                            val nsIdx = buf.getInt(aOff)
                            val aNameIdx = buf.getInt(aOff + 4)
                            val rawIdx = buf.getInt(aOff + 8)
                            val valType = buf.get(aOff + 15).toInt() and 0xFF
                            val valData = buf.getInt(aOff + 16)

                            val ns = stringAt(strings, nsIdx)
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
                                TYPE_INT_BOOLEAN -> valData != 0
                                TYPE_INT_DEC, TYPE_INT_HEX -> valData != 0
                                else -> strVal?.trim()?.lowercase()?.let {
                                    when (it) {
                                        "true", "1", "-1", "0xffffffff" -> true
                                        "false", "0" -> false
                                        else -> null
                                    }
                                }
                            }
                            val intVal = if (valType == TYPE_INT_DEC || valType == TYPE_INT_HEX) {
                                valData
                            } else {
                                strVal?.toIntOrNull()
                            }

                            attrs.add(ParsedAttr(ns, aName, resId, strVal, boolVal, intVal))
                        }

                        when (elemName) {
                            "manifest" -> {
                                val pkg = attrs.firstOrNull { it.name == "package" }?.value
                                if (!pkg.isNullOrBlank()) packageName = pkg.trim()
                                val ver = attrs.findAndroidAttr("versionName", RES_ID_VERSION_NAME)?.value
                                if (!ver.isNullOrBlank()) versionName = ver
                            }
                            "uses-sdk" -> {
                                val minSdk = attrs.findAndroidAttr("minSdkVersion", RES_ID_MIN_SDK_VERSION)
                                val targetSdk = attrs.findAndroidAttr("targetSdkVersion", RES_ID_TARGET_SDK_VERSION)
                                if (minSdk?.intValue != null) minSdkVersion = minSdk.intValue.toString()
                                else if (!minSdk?.value.isNullOrBlank()) minSdkVersion = minSdk!!.value!!
                                if (targetSdk?.intValue != null) targetSdkVersion = targetSdk.intValue.toString()
                                else if (!targetSdk?.value.isNullOrBlank()) targetSdkVersion = targetSdk!!.value!!
                            }
                            "application" -> {
                                applicationName = resolveClassName(
                                    packageName,
                                    attrs.findAndroidAttr("name", RES_ID_NAME)?.value
                                )
                            }
                            "activity" -> {
                                val resolved = resolveClassName(
                                    packageName,
                                    attrs.findAndroidAttr("name", RES_ID_NAME)?.value
                                )
                                val enabled = attrs.findAndroidAttr("enabled", RES_ID_ENABLED)?.boolValue ?: true
                                currentComponent = resolved
                                currentComponentEnabled = enabled
                                insideActivityTag = true
                                if (enabled && !resolved.isNullOrBlank()) {
                                    otherActivities.add(resolved)
                                }
                            }
                            "activity-alias" -> {
                                val target = resolveClassName(
                                    packageName,
                                    attrs.findAndroidAttr("targetActivity", RES_ID_TARGET_ACTIVITY)?.value
                                )
                                val alias = resolveClassName(
                                    packageName,
                                    attrs.findAndroidAttr("name", RES_ID_NAME)?.value
                                )
                                val enabled = attrs.findAndroidAttr("enabled", RES_ID_ENABLED)?.boolValue ?: true
                                currentComponent = target ?: alias
                                currentComponentEnabled = enabled
                                insideActivityTag = true
                            }
                            "provider" -> {
                                val resolved = resolveClassName(
                                    packageName,
                                    attrs.findAndroidAttr("name", RES_ID_NAME)?.value
                                )
                                val enabled = attrs.findAndroidAttr("enabled", RES_ID_ENABLED)?.boolValue ?: true
                                if (enabled && !resolved.isNullOrBlank()) {
                                    providers.add(resolved)
                                }
                            }
                            "service", "receiver" -> {
                                val resolved = resolveClassName(
                                    packageName,
                                    attrs.findAndroidAttr("name", RES_ID_NAME)?.value
                                )
                                val enabled = attrs.findAndroidAttr("enabled", RES_ID_ENABLED)?.boolValue ?: true
                                if (enabled && !resolved.isNullOrBlank()) {
                                    servicesAndReceivers.add(resolved)
                                }
                            }
                            "intent-filter" -> {
                                if (insideActivityTag) {
                                    inIntentFilter = true
                                    hasMainAction = false
                                    hasLauncherCategory = false
                                    hasLeanbackOrDefault = false
                                }
                            }
                            "action" -> {
                                if (inIntentFilter && attrs.findAndroidAttr("name", RES_ID_NAME)?.value == ACTION_MAIN) {
                                    hasMainAction = true
                                }
                            }
                            "category" -> {
                                if (inIntentFilter) {
                                    when (attrs.findAndroidAttr("name", RES_ID_NAME)?.value) {
                                        CATEGORY_LAUNCHER -> hasLauncherCategory = true
                                        CATEGORY_LEANBACK_LAUNCHER, CATEGORY_DEFAULT -> hasLeanbackOrDefault = true
                                    }
                                }
                            }
                        }
                    }
                }
                RES_XML_END_ELEMENT_TYPE -> {
                    if (offset + 24 <= totalSize) {
                        val nameIdx = buf.getInt(offset + 20)
                        val elemName = stringAt(strings, nameIdx)
                        when (elemName) {
                            "intent-filter" -> {
                                if (inIntentFilter && hasMainAction && !currentComponent.isNullOrBlank()) {
                                    when {
                                        hasLauncherCategory && currentComponentEnabled -> enabledLaunchers.add(currentComponent)
                                        hasLauncherCategory -> disabledLaunchers.add(currentComponent)
                                        hasLeanbackOrDefault && currentComponentEnabled -> secondaryLaunchers.add(currentComponent)
                                    }
                                }
                                inIntentFilter = false
                                hasMainAction = false
                                hasLauncherCategory = false
                                hasLeanbackOrDefault = false
                            }
                            "activity", "activity-alias" -> {
                                currentComponent = null
                                currentComponentEnabled = true
                                insideActivityTag = false
                                inIntentFilter = false
                            }
                        }
                    }
                }
            }

            offset += chunkSize
        }

        val allLaunchers = (enabledLaunchers + secondaryLaunchers + disabledLaunchers).toList()
        val candidates = LinkedHashSet<String>()
        if (!applicationName.isNullOrBlank() && !isFrameworkClass(applicationName)) {
            candidates.add(applicationName)
        }
        candidates.addAll(enabledLaunchers)
        candidates.addAll(secondaryLaunchers)
        candidates.addAll(disabledLaunchers)
        candidates.addAll(otherActivities)
        // ContentProviders run even before Application.onCreate() — ideal fallback when no launcher exists
        candidates.addAll(providers)
        candidates.addAll(servicesAndReceivers)
        if (!applicationName.isNullOrBlank()) {
            candidates.add(applicationName)
        }

        if (packageName.isBlank() && candidates.isEmpty()) {
            return null
        }

        return ApkUtils.AppConfig(
            applicationName = applicationName,
            mainActivityName = allLaunchers.firstOrNull()
                ?: otherActivities.firstOrNull()
                ?: providers.firstOrNull()
                ?: servicesAndReceivers.firstOrNull(),
            packageName = packageName,
            launcherActivities = allLaunchers,
            candidateClasses = candidates.toList(),
            parseError = null,
            appLabel = "",
            versionName = versionName,
            minSdkVersion = minSdkVersion,
            targetSdkVersion = targetSdkVersion
        )
    }

    private fun List<ParsedAttr>.findAndroidAttr(localName: String, resId: Int): ParsedAttr? {
        // 1. Exact resource ID match (resilient to obfuscated attribute names!)
        firstOrNull { it.resId == resId && resId != 0 }?.let { return it }
        // 2. Standard Android namespace + local name match
        firstOrNull { it.namespace == ANDROID_NAMESPACE && it.name == localName }?.let { return it }
        // 3. Fallback when namespace URI is omitted or stripped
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
            val relOff = buf.getInt(offPos)
            var strPos = dataBase + relOff
            if (strPos < dataBase || strPos >= poolEnd) {
                result.add("")
                continue
            }

            if (isUtf8) {
                // Skip UTF-16 char count length prefix (1 or 2 bytes)
                strPos = skipUtf8Length(data, strPos, poolEnd)
                // Read UTF-8 byte length (1 or 2 bytes)
                val (byteLen, byteStart) = readUtf8Length(data, strPos, poolEnd)
                val end = (byteStart + byteLen).coerceAtMost(poolEnd)
                result.add(
                    if (byteStart <= end) String(data, byteStart, end - byteStart, Charsets.UTF_8) else ""
                )
            } else {
                // UTF-16LE: char length (1 or 2 shorts)
                if (strPos + 2 > poolEnd) {
                    result.add("")
                    continue
                }
                val first = buf.getShort(strPos).toInt() and 0xFFFF
                strPos += 2
                val charLen = if ((first and 0x8000) != 0) {
                    if (strPos + 2 > poolEnd) {
                        result.add("")
                        continue
                    }
                    val low = buf.getShort(strPos).toInt() and 0xFFFF
                    strPos += 2
                    ((first and 0x7FFF) shl 16) or low
                } else {
                    first
                }
                val byteLen = charLen * 2
                val end = (strPos + byteLen).coerceAtMost(poolEnd)
                result.add(
                    if (strPos <= end) String(data, strPos, end - strPos, Charsets.UTF_16LE) else ""
                )
            }
        }
        return result
    }

    private fun skipUtf8Length(data: ByteArray, pos: Int, limit: Int): Int {
        if (pos >= limit) return limit
        val first = data[pos].toInt() and 0xFF
        return if ((first and 0x80) != 0) (pos + 2).coerceAtMost(limit) else (pos + 1).coerceAtMost(limit)
    }

    private fun readUtf8Length(data: ByteArray, pos: Int, limit: Int): Pair<Int, Int> {
        if (pos >= limit) return 0 to limit
        val first = data[pos].toInt() and 0xFF
        return if ((first and 0x80) != 0) {
            if (pos + 1 >= limit) return 0 to limit
            val second = data[pos + 1].toInt() and 0xFF
            (((first and 0x7F) shl 8) or second) to (pos + 2)
        } else {
            first to (pos + 1)
        }
    }

    private fun stringAt(strings: List<String>, index: Int): String =
        if (index in strings.indices) strings[index] else ""

    private fun isFrameworkClass(className: String): Boolean {
        return className == "android.app.Application" ||
            className.startsWith("android.app.") ||
            className == "androidx.multidex.MultiDexApplication" ||
            className == "android.support.multidex.MultiDexApplication"
    }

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
