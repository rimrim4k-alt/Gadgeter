package top.wsdx233.gadgeter.patcher

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-JVM Binary AndroidManifest.xml Surgeon & Privacy Editor for Wave 2 Stage 3.
 *
 * Performs surgical binary AXML edits without resource decompilation:
 * - Tri-state <application> flags (allowBackup, usesCleartextTraffic, debuggable)
 * - <uses-sdk> minSdkVersion / targetSdkVersion overrides
 * - Remove or insert <uses-permission> declarations
 * - Toggle or insert android:exported on components (exact name or all activities)
 * - Rewrite deep-link <data android:scheme="..."> values
 */
object ManifestSurgeonEngine {

    private const val NO_INDEX = -1
    private val componentTags = setOf("activity", "activity-alias", "service", "receiver", "provider")

    enum class TriStateFlag {
        UNCHANGED,
        FORCE_TRUE,
        FORCE_FALSE
    }

    data class DeepLinkRewrite(
        val fromScheme: String,
        val toScheme: String
    )

    data class SurgeonConfig(
        val allowBackup: TriStateFlag = TriStateFlag.UNCHANGED,
        val usesCleartextTraffic: TriStateFlag = TriStateFlag.UNCHANGED,
        val debuggable: TriStateFlag = TriStateFlag.UNCHANGED,
        val overrideMinSdk: Int? = null,
        val overrideTargetSdk: Int? = null,
        val removedPermissions: Set<String> = emptySet(),
        val addedPermissions: Set<String> = emptySet(),
        val exportedOverrides: Map<String, Boolean> = emptyMap(),
        val exportAllActivities: Boolean = false,
        val deepLinkRewrites: List<DeepLinkRewrite> = emptyList()
    ) {
        fun activeCount(): Int {
            var c = 0
            if (allowBackup != TriStateFlag.UNCHANGED) c++
            if (usesCleartextTraffic != TriStateFlag.UNCHANGED) c++
            if (debuggable != TriStateFlag.UNCHANGED) c++
            if (overrideMinSdk != null) c++
            if (overrideTargetSdk != null) c++
            c += removedPermissions.size
            c += addedPermissions.size
            c += exportedOverrides.size
            if (exportAllActivities) c++
            c += deepLinkRewrites.count { it.fromScheme.isNotBlank() && it.toScheme.isNotBlank() }
            return c
        }

        fun isEmpty(): Boolean = activeCount() == 0
    }

    data class ComponentSnapshot(
        val tag: String,
        val name: String,
        val exported: Boolean?
    )

    data class ManifestSnapshot(
        val packageName: String = "",
        val minSdkVersion: Int? = null,
        val targetSdkVersion: Int? = null,
        val allowBackup: Boolean? = null,
        val usesCleartextTraffic: Boolean? = null,
        val permissions: List<String> = emptyList(),
        val components: List<ComponentSnapshot> = emptyList(),
        val deepLinkSchemes: List<String> = emptyList()
    )

    data class SurgeonOutcome(
        val modified: Boolean = false,
        val appliedChanges: List<String> = emptyList(),
        val removedPermCount: Int = 0,
        val addedPermCount: Int = 0,
        val toggledExportedCount: Int = 0,
        val rewrittenSchemesCount: Int = 0,
        val warnings: List<String> = emptyList()
    )

    // --- Pure-JVM Escaped TSV Persistence ---

    fun serializeConfig(config: SurgeonConfig): String {
        val sb = StringBuilder()
        sb.append("VERSION\t1\n")
        sb.append("BACKUP\t").append(config.allowBackup.name).append('\n')
        sb.append("CLEARTEXT\t").append(config.usesCleartextTraffic.name).append('\n')
        sb.append("DEBUG\t").append(config.debuggable.name).append('\n')
        sb.append("MIN_SDK\t").append(config.overrideMinSdk?.toString().orEmpty()).append('\n')
        sb.append("TARGET_SDK\t").append(config.overrideTargetSdk?.toString().orEmpty()).append('\n')
        sb.append("EXPORT_ALL_ACT\t").append(if (config.exportAllActivities) "1" else "0").append('\n')
        config.removedPermissions.sorted().forEach { sb.append("RM_PERM\t").append(esc(it)).append('\n') }
        config.addedPermissions.sorted().forEach { sb.append("ADD_PERM\t").append(esc(it)).append('\n') }
        config.exportedOverrides.toSortedMap().forEach { (k, v) ->
            sb.append("EXP\t").append(esc(k)).append('\t').append(if (v) "1" else "0").append('\n')
        }
        config.deepLinkRewrites.forEach { r ->
            sb.append("SCHEME\t").append(esc(r.fromScheme)).append('\t').append(esc(r.toScheme)).append('\n')
        }
        return sb.toString()
    }

    fun deserializeConfig(raw: String): SurgeonConfig {
        var allowBackup = TriStateFlag.UNCHANGED
        var cleartext = TriStateFlag.UNCHANGED
        var debuggable = TriStateFlag.UNCHANGED
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var exportAllAct = false
        val rmPerms = LinkedHashSet<String>()
        val addPerms = LinkedHashSet<String>()
        val expMap = LinkedHashMap<String, Boolean>()
        val rewrites = mutableListOf<DeepLinkRewrite>()

        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            val p = line.split('\t')
            when (p.firstOrNull()) {
                "BACKUP" -> allowBackup = parseFlag(p.getOrNull(1))
                "CLEARTEXT" -> cleartext = parseFlag(p.getOrNull(1))
                "DEBUG" -> debuggable = parseFlag(p.getOrNull(1))
                "MIN_SDK" -> minSdk = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..40 }
                "TARGET_SDK" -> targetSdk = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..40 }
                "EXPORT_ALL_ACT" -> exportAllAct = p.getOrNull(1) == "1"
                "RM_PERM" -> p.getOrNull(1)?.let { unesc(it) }?.takeIf { it.isNotBlank() }?.let { rmPerms.add(it) }
                "ADD_PERM" -> p.getOrNull(1)?.let { unesc(it) }?.takeIf { it.isNotBlank() }?.let { addPerms.add(it) }
                "EXP" -> if (p.size >= 3) {
                    val comp = unesc(p[1]).trim()
                    if (comp.isNotEmpty()) expMap[comp] = p[2] == "1"
                }
                "SCHEME" -> if (p.size >= 3) {
                    val from = unesc(p[1]).trim()
                    val to = unesc(p[2]).trim()
                    if (from.isNotEmpty() && to.isNotEmpty()) rewrites.add(DeepLinkRewrite(from, to))
                }
            }
        }
        return SurgeonConfig(
            allowBackup = allowBackup,
            usesCleartextTraffic = cleartext,
            debuggable = debuggable,
            overrideMinSdk = minSdk,
            overrideTargetSdk = targetSdk,
            removedPermissions = rmPerms,
            addedPermissions = addPerms,
            exportedOverrides = expMap,
            exportAllActivities = exportAllAct,
            deepLinkRewrites = rewrites
        )
    }

    fun saveConfig(file: File, config: SurgeonConfig) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(serializeConfig(config), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    fun loadConfig(file: File): SurgeonConfig {
        if (!file.exists() || !file.isFile) return SurgeonConfig()
        return runCatching { deserializeConfig(file.readText(Charsets.UTF_8)) }
            .getOrDefault(SurgeonConfig())
    }

    // --- Binary AXML Inspector ---

    fun inspectManifest(manifestBytes: ByteArray): ManifestSnapshot {
        return try {
            if (manifestBytes.size < 8) return ManifestSnapshot()
            val header = ByteBuffer.wrap(manifestBytes).order(ByteOrder.LITTLE_ENDIAN)
            if ((header.getShort(0).toInt() and 0xFFFF) != AxmlPatcher.RES_XML_TYPE) return ManifestSnapshot()
            val fileHeaderSize = header.getShort(2).toInt() and 0xFFFF
            val pool = AxmlPatcher.findChunk(manifestBytes, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                ?: return ManifestSnapshot()
            val strings = AxmlPatcher.readStrings(manifestBytes, pool.offset)
            val nsIdx = strings.indexOf(AxmlPatcher.ANDROID_NAMESPACE)
            val resMap = AxmlPatcher.findChunk(manifestBytes, fileHeaderSize, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            val resIds = if (resMap != null) AxmlPatcher.readResourceIds(manifestBytes, resMap.offset) else IntArray(0)

            var pkg = ""
            var minSdk: Int? = null
            var targetSdk: Int? = null
            var allowBackup: Boolean? = null
            var cleartext: Boolean? = null
            val perms = LinkedHashSet<String>()
            val comps = mutableListOf<ComponentSnapshot>()
            val schemes = LinkedHashSet<String>()

            val buf = ByteBuffer.wrap(manifestBytes).order(ByteOrder.LITTLE_ENDIAN)
            var offset = fileHeaderSize
            while (offset + 8 <= manifestBytes.size) {
                val type = buf.getShort(offset).toInt() and 0xFFFF
                val size = buf.getInt(offset + 4)
                if (size < 8 || offset + size > manifestBytes.size) break
                if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && offset + 36 <= manifestBytes.size) {
                    val elemName = strings.getOrNull(buf.getInt(offset + 20)).orEmpty()
                    when (elemName) {
                        "manifest" -> {
                            pkg = readAttrStringByName(manifestBytes, offset, -1, strings, "package").orEmpty()
                        }
                        "uses-sdk" -> if (nsIdx != -1) {
                            minSdk = readIntAttr(manifestBytes, offset, nsIdx, strings, resIds, "minSdkVersion", AxmlPatcher.RES_ID_MIN_SDK_VERSION)
                            targetSdk = readIntAttr(manifestBytes, offset, nsIdx, strings, resIds, "targetSdkVersion", AxmlPatcher.RES_ID_TARGET_SDK_VERSION)
                        }
                        "application" -> if (nsIdx != -1) {
                            allowBackup = readBoolAttr(manifestBytes, offset, nsIdx, strings, resIds, "allowBackup", AxmlPatcher.RES_ID_ALLOW_BACKUP)
                            cleartext = readBoolAttr(manifestBytes, offset, nsIdx, strings, resIds, "usesCleartextTraffic", AxmlPatcher.RES_ID_USES_CLEARTEXT_TRAFFIC)
                        }
                        "uses-permission" -> if (nsIdx != -1) {
                            val nameOff = AxmlPatcher.findExistingAttributeOffset(manifestBytes, offset, nsIdx, strings, resIds, "name", AxmlPatcher.RES_ID_NAME)
                            nameOff?.let { readStringAtOffset(manifestBytes, it, strings) }?.takeIf { it.isNotBlank() }?.let { perms.add(it) }
                        }
                        "data" -> if (nsIdx != -1) {
                            val schemeOff = AxmlPatcher.findExistingAttributeOffset(manifestBytes, offset, nsIdx, strings, resIds, "scheme", AxmlPatcher.RES_ID_SCHEME)
                            schemeOff?.let { readStringAtOffset(manifestBytes, it, strings) }?.takeIf { it.isNotBlank() }?.let { schemes.add(it) }
                        }
                        in componentTags -> if (nsIdx != -1) {
                            val nameOff = AxmlPatcher.findExistingAttributeOffset(manifestBytes, offset, nsIdx, strings, resIds, "name", AxmlPatcher.RES_ID_NAME)
                            val compName = nameOff?.let { readStringAtOffset(manifestBytes, it, strings) }.orEmpty()
                            val expVal = readBoolAttr(manifestBytes, offset, nsIdx, strings, resIds, "exported", AxmlPatcher.RES_ID_EXPORTED)
                            if (compName.isNotEmpty()) {
                                comps.add(ComponentSnapshot(elemName, compName, expVal))
                            }
                        }
                    }
                }
                offset += size
            }
            ManifestSnapshot(
                packageName = pkg,
                minSdkVersion = minSdk,
                targetSdkVersion = targetSdk,
                allowBackup = allowBackup,
                usesCleartextTraffic = cleartext,
                permissions = perms.toList(),
                components = comps,
                deepLinkSchemes = schemes.toList()
            )
        } catch (_: Exception) {
            ManifestSnapshot()
        }
    }

    // --- Surgical Binary AXML Patcher ---

    fun applyToManifest(manifestFile: File, config: SurgeonConfig): SurgeonOutcome {
        if (config.isEmpty()) return SurgeonOutcome()
        if (!manifestFile.exists() || !manifestFile.isFile) {
            return SurgeonOutcome(warnings = listOf("AndroidManifest.xml not found"))
        }

        val changes = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        var removedPermCount = 0
        var addedPermCount = 0
        var toggledExportedCount = 0
        var rewrittenSchemesCount = 0

        try {
            // 1. Apply <application> tri-state flags via AxmlPatcher
            val appAttrs = mutableListOf<AxmlPatcher.AttrSpec>()
            when (config.allowBackup) {
                TriStateFlag.FORCE_TRUE -> appAttrs.add(AxmlPatcher.AttrSpec.bool("allowBackup", AxmlPatcher.RES_ID_ALLOW_BACKUP, true))
                TriStateFlag.FORCE_FALSE -> appAttrs.add(AxmlPatcher.AttrSpec.bool("allowBackup", AxmlPatcher.RES_ID_ALLOW_BACKUP, false))
                TriStateFlag.UNCHANGED -> Unit
            }
            when (config.usesCleartextTraffic) {
                TriStateFlag.FORCE_TRUE -> appAttrs.add(AxmlPatcher.AttrSpec.bool("usesCleartextTraffic", AxmlPatcher.RES_ID_USES_CLEARTEXT_TRAFFIC, true))
                TriStateFlag.FORCE_FALSE -> appAttrs.add(AxmlPatcher.AttrSpec.bool("usesCleartextTraffic", AxmlPatcher.RES_ID_USES_CLEARTEXT_TRAFFIC, false))
                TriStateFlag.UNCHANGED -> Unit
            }
            when (config.debuggable) {
                TriStateFlag.FORCE_TRUE -> appAttrs.add(AxmlPatcher.AttrSpec.bool("debuggable", AxmlPatcher.RES_ID_DEBUGGABLE, true))
                TriStateFlag.FORCE_FALSE -> appAttrs.add(AxmlPatcher.AttrSpec.bool("debuggable", AxmlPatcher.RES_ID_DEBUGGABLE, false))
                TriStateFlag.UNCHANGED -> Unit
            }
            if (appAttrs.isNotEmpty()) {
                val res = AxmlPatcher.applyApplicationAttrs(manifestFile, appAttrs)
                if (res.modified) changes.addAll(res.appliedChanges)
                res.error?.let { warnings.add(it) }
            }

            // Work on binary bytes for the remaining surgical edits
            var data = manifestFile.readBytes()
            val header = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if (data.size < 8 || (header.getShort(0).toInt() and 0xFFFF) != AxmlPatcher.RES_XML_TYPE) {
                return SurgeonOutcome(modified = changes.isNotEmpty(), appliedChanges = changes, warnings = warnings + "Invalid binary AXML")
            }
            val fileHeaderSize = header.getShort(2).toInt() and 0xFFFF

            // 2. Remove matching <uses-permission> elements
            if (config.removedPermissions.isNotEmpty()) {
                val rmSet = config.removedPermissions.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                val (afterRemove, count) = removeUsesPermissions(data, fileHeaderSize, rmSet)
                if (count > 0) {
                    data = afterRemove
                    removedPermCount = count
                    changes.add("Removed $count permission(s)")
                }
            }

            // 3. Ensure required strings exist in pool before inserting permissions / exported / schemes
            var pool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)
                ?: return SurgeonOutcome(warnings = warnings + "Missing string pool")
            var strings = AxmlPatcher.readStrings(data, pool.offset)
            val nsIdx = strings.indexOf(AxmlPatcher.ANDROID_NAMESPACE)
            if (nsIdx == -1) return SurgeonOutcome(warnings = warnings + "Missing android namespace")

            val existingPerms = inspectManifest(data).permissions.toSet()
            val permsToAdd = config.addedPermissions.map { it.trim() }
                .filter { it.isNotEmpty() && it !in existingPerms && it !in config.removedPermissions }
                .distinct()

            val stringsNeeded = LinkedHashSet<String>()
            if (permsToAdd.isNotEmpty()) {
                stringsNeeded.add("uses-permission")
                stringsNeeded.add("name")
                stringsNeeded.addAll(permsToAdd)
            }
            if (config.exportedOverrides.isNotEmpty() || config.exportAllActivities) {
                stringsNeeded.add("exported")
            }
            val activeRewrites = config.deepLinkRewrites.filter { it.fromScheme.isNotBlank() && it.toScheme.isNotBlank() }
            activeRewrites.forEach { stringsNeeded.add(it.toScheme.trim()) }

            val strIdx = HashMap<String, Int>()
            strings.forEachIndexed { idx, s -> strIdx.putIfAbsent(s, idx) }
            for (s in stringsNeeded) {
                if (!strIdx.containsKey(s)) {
                    pool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)!!
                    val (updated, idx) = AxmlPatcher.appendString(data, pool, s)
                    data = updated
                    strIdx[s] = idx
                }
            }

            // 4. Refresh pool & resource map; ensure exported/name resIDs exist when inserting attrs
            if (config.exportedOverrides.isNotEmpty() || config.exportAllActivities) {
                val (withRes, _) = ensureResIdMapped(data, fileHeaderSize, strIdx["exported"]!!, AxmlPatcher.RES_ID_EXPORTED)
                data = withRes
            }
            if (permsToAdd.isNotEmpty()) {
                val (withRes, _) = ensureResIdMapped(data, fileHeaderSize, strIdx["name"]!!, AxmlPatcher.RES_ID_NAME)
                data = withRes
            }

            pool = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_STRING_POOL_TYPE)!!
            strings = AxmlPatcher.readStrings(data, pool.offset)
            val resMap = AxmlPatcher.findChunk(data, fileHeaderSize, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            val resIds = if (resMap != null) AxmlPatcher.readResourceIds(data, resMap.offset) else IntArray(0)

            // 5. Update <uses-sdk> minSdkVersion / targetSdkVersion in place
            if (config.overrideMinSdk != null || config.overrideTargetSdk != null) {
                val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                var off = fileHeaderSize
                while (off + 8 <= data.size) {
                    val type = buf.getShort(off).toInt() and 0xFFFF
                    val size = buf.getInt(off + 4)
                    if (size < 8 || off + size > data.size) break
                    if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && off + 36 <= data.size) {
                        if (strings.getOrNull(buf.getInt(off + 20)) == "uses-sdk") {
                            config.overrideMinSdk?.let { v ->
                                val attrOff = AxmlPatcher.findExistingAttributeOffset(
                                    data, off, nsIdx, strings, resIds, "minSdkVersion", AxmlPatcher.RES_ID_MIN_SDK_VERSION
                                )
                                if (attrOff != null) {
                                    writeIntDecAttr(buf, attrOff, v)
                                    changes.add("android:minSdkVersion=$v")
                                }
                            }
                            config.overrideTargetSdk?.let { v ->
                                val attrOff = AxmlPatcher.findExistingAttributeOffset(
                                    data, off, nsIdx, strings, resIds, "targetSdkVersion", AxmlPatcher.RES_ID_TARGET_SDK_VERSION
                                )
                                if (attrOff != null) {
                                    writeIntDecAttr(buf, attrOff, v)
                                    changes.add("android:targetSdkVersion=$v")
                                }
                            }
                            break
                        }
                    }
                    off += size
                }
            }

            // 6. Rewrite deep-link <data android:scheme="...">
            if (activeRewrites.isNotEmpty()) {
                val rewriteMap = activeRewrites.associate { it.fromScheme.trim() to it.toScheme.trim() }
                val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                var off = fileHeaderSize
                while (off + 8 <= data.size) {
                    val type = buf.getShort(off).toInt() and 0xFFFF
                    val size = buf.getInt(off + 4)
                    if (size < 8 || off + size > data.size) break
                    if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && off + 36 <= data.size) {
                        if (strings.getOrNull(buf.getInt(off + 20)) == "data") {
                            val attrOff = AxmlPatcher.findExistingAttributeOffset(
                                data, off, nsIdx, strings, resIds, "scheme", AxmlPatcher.RES_ID_SCHEME
                            )
                            val cur = attrOff?.let { readStringAtOffset(data, it, strings) }
                            val replacement = cur?.let { rewriteMap[it] }
                            val repIdx = replacement?.let { strIdx[it] }
                            if (attrOff != null && repIdx != null) {
                                buf.putInt(attrOff + 8, repIdx)
                                buf.putShort(attrOff + 12, 8.toShort())
                                buf.put(attrOff + 14, 0.toByte())
                                buf.put(attrOff + 15, AxmlPatcher.TYPE_STRING.toByte())
                                buf.putInt(attrOff + 16, repIdx)
                                rewrittenSchemesCount++
                            }
                        }
                    }
                    off += size
                }
                if (rewrittenSchemesCount > 0) {
                    changes.add("Rewrote $rewrittenSchemesCount deep-link scheme(s)")
                }
            }

            // 7. Toggle / insert android:exported on components
            if (config.exportedOverrides.isNotEmpty() || config.exportAllActivities) {
                val expNameIdx = strIdx["exported"]!!
                val inserts = mutableListOf<Pair<Int, Boolean>>() // elementOffset -> desiredBool
                val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                var off = fileHeaderSize
                while (off + 8 <= data.size) {
                    val type = buf.getShort(off).toInt() and 0xFFFF
                    val size = buf.getInt(off + 4)
                    if (size < 8 || off + size > data.size) break
                    if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && off + 36 <= data.size) {
                        val tag = strings.getOrNull(buf.getInt(off + 20)).orEmpty()
                        if (tag in componentTags) {
                            val nameOff = AxmlPatcher.findExistingAttributeOffset(
                                data, off, nsIdx, strings, resIds, "name", AxmlPatcher.RES_ID_NAME
                            )
                            val compName = nameOff?.let { readStringAtOffset(data, it, strings) }.orEmpty()
                            val override = config.exportedOverrides[compName]
                                ?: if (config.exportAllActivities && (tag == "activity" || tag == "activity-alias")) true else null
                            if (override != null) {
                                val expOff = AxmlPatcher.findExistingAttributeOffset(
                                    data, off, nsIdx, strings, resIds, "exported", AxmlPatcher.RES_ID_EXPORTED
                                )
                                if (expOff != null) {
                                    writeBoolAttr(buf, expOff, override)
                                    toggledExportedCount++
                                } else {
                                    inserts.add(off to override)
                                }
                            }
                        }
                    }
                    off += size
                }
                // Apply insertions from bottom to top so earlier offsets never shift
                for ((elemOff, desiredBool) in inserts.sortedByDescending { it.first }) {
                    data = insertBoolAttrAtElement(data, elemOff, nsIdx, expNameIdx, desiredBool)
                    toggledExportedCount++
                }
                if (toggledExportedCount > 0) {
                    changes.add("Updated android:exported on $toggledExportedCount component(s)")
                }
            }

            // 8. Insert missing <uses-permission> elements right after <manifest> START_ELEMENT
            if (permsToAdd.isNotEmpty()) {
                val tagIdx = strIdx["uses-permission"]!!
                val nameAttrIdx = strIdx["name"]!!
                val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
                var off = fileHeaderSize
                var insertPos = -1
                while (off + 8 <= data.size) {
                    val type = buf.getShort(off).toInt() and 0xFFFF
                    val size = buf.getInt(off + 4)
                    if (size < 8 || off + size > data.size) break
                    if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && off + 36 <= data.size) {
                        if (strings.getOrNull(buf.getInt(off + 20)) == "manifest") {
                            insertPos = off + size
                            break
                        }
                    }
                    off += size
                }
                if (insertPos != -1) {
                    val block = ByteArrayOutputStream()
                    for (perm in permsToAdd) {
                        val valIdx = strIdx[perm] ?: continue
                        block.write(buildUsesPermissionStart(tagIdx, nsIdx, nameAttrIdx, valIdx))
                        block.write(buildEndElement(tagIdx))
                        addedPermCount++
                    }
                    if (addedPermCount > 0) {
                        val insertedBytes = block.toByteArray()
                        val out = ByteArrayOutputStream(data.size + insertedBytes.size)
                        out.write(data, 0, insertPos)
                        out.write(insertedBytes)
                        out.write(data, insertPos, data.size - insertPos)
                        data = out.toByteArray()
                        changes.add("Added $addedPermCount permission(s)")
                    }
                }
            }

            // Finalize total AXML chunk size and write atomically
            ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).putInt(4, data.size)
            writeAtomic(manifestFile, data)

            return SurgeonOutcome(
                modified = changes.isNotEmpty(),
                appliedChanges = changes,
                removedPermCount = removedPermCount,
                addedPermCount = addedPermCount,
                toggledExportedCount = toggledExportedCount,
                rewrittenSchemesCount = rewrittenSchemesCount,
                warnings = warnings
            )
        } catch (e: Exception) {
            return SurgeonOutcome(
                modified = changes.isNotEmpty(),
                appliedChanges = changes,
                warnings = warnings + (e.message ?: e.javaClass.simpleName)
            )
        }
    }

    // --- Binary AXML Helpers ---

    private fun removeUsesPermissions(
        input: ByteArray,
        startOffset: Int,
        targets: Set<String>
    ): Pair<ByteArray, Int> {
        val pool = AxmlPatcher.findChunk(input, startOffset, AxmlPatcher.RES_STRING_POOL_TYPE) ?: return input to 0
        val strings = AxmlPatcher.readStrings(input, pool.offset)
        val nsIdx = strings.indexOf(AxmlPatcher.ANDROID_NAMESPACE)
        if (nsIdx == -1) return input to 0
        val resMap = AxmlPatcher.findChunk(input, startOffset, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
        val resIds = if (resMap != null) AxmlPatcher.readResourceIds(input, resMap.offset) else IntArray(0)

        val buf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        val out = ByteArrayOutputStream(input.size)
        out.write(input, 0, startOffset)

        var off = startOffset
        var skipDepth = 0
        var removed = 0
        while (off + 8 <= input.size) {
            val type = buf.getShort(off).toInt() and 0xFFFF
            val size = buf.getInt(off + 4)
            if (size < 8 || off + size > input.size) {
                out.write(input, off, input.size - off)
                break
            }
            if (skipDepth > 0) {
                if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE) skipDepth++
                else if (type == AxmlPatcher.RES_XML_END_ELEMENT_TYPE) skipDepth--
                off += size
                continue
            }
            if (type == AxmlPatcher.RES_XML_START_ELEMENT_TYPE && off + 36 <= input.size) {
                val tag = strings.getOrNull(buf.getInt(off + 20)).orEmpty()
                if (tag == "uses-permission") {
                    val nameOff = AxmlPatcher.findExistingAttributeOffset(input, off, nsIdx, strings, resIds, "name", AxmlPatcher.RES_ID_NAME)
                    val permName = nameOff?.let { readStringAtOffset(input, it, strings) }.orEmpty()
                    if (permName in targets) {
                        skipDepth = 1
                        removed++
                        off += size
                        continue
                    }
                }
            }
            out.write(input, off, size)
            off += size
        }
        val result = out.toByteArray()
        ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).putInt(4, result.size)
        return result to removed
    }

    private fun ensureResIdMapped(
        input: ByteArray,
        startOffset: Int,
        stringIndex: Int,
        resId: Int
    ): Pair<ByteArray, Boolean> {
        val resMap = AxmlPatcher.findChunk(input, startOffset, AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE)
            ?: return input to false
        val existingIds = AxmlPatcher.readResourceIds(input, resMap.offset)
        if (stringIndex < existingIds.size && existingIds[stringIndex] == resId) {
            return input to false
        }
        val needed = (stringIndex + 1).coerceAtLeast(existingIds.size)
        if (needed == existingIds.size) {
            val copy = input.clone()
            val buf = ByteBuffer.wrap(copy).order(ByteOrder.LITTLE_ENDIAN)
            if (buf.getInt(resMap.offset + 8 + stringIndex * 4) == 0) {
                buf.putInt(resMap.offset + 8 + stringIndex * 4, resId)
            }
            return copy to true
        }
        // Only expand resource map if stringIndex is right after end (otherwise leave name-lookup fallback)
        if (needed - existingIds.size > 64) return input to false
        val newMapSize = 8 + needed * 4
        val newMap = ByteBuffer.allocate(newMapSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(AxmlPatcher.RES_XML_RESOURCE_MAP_TYPE.toShort())
            putShort(8.toShort())
            putInt(newMapSize)
            for (i in 0 until needed) {
                val id = when {
                    i == stringIndex -> resId
                    i < existingIds.size -> existingIds[i]
                    else -> 0
                }
                putInt(id)
            }
        }.array()
        val out = ByteArrayOutputStream(input.size + (newMapSize - resMap.size))
        out.write(input, 0, resMap.offset)
        out.write(newMap)
        out.write(input, resMap.offset + resMap.size, input.size - (resMap.offset + resMap.size))
        val res = out.toByteArray()
        ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN).putInt(4, res.size)
        return res to true
    }

    private fun insertBoolAttrAtElement(
        input: ByteArray,
        elemOff: Int,
        nsIdx: Int,
        attrNameIdx: Int,
        value: Boolean
    ): ByteArray {
        val buf = ByteBuffer.wrap(input).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(elemOff + 2).toInt() and 0xFFFF
        val chunkSize = buf.getInt(elemOff + 4)
        val attrStart = buf.getShort(elemOff + 24).toInt() and 0xFFFF
        val attrSize = buf.getShort(elemOff + 26).toInt() and 0xFFFF
        val attrCount = buf.getShort(elemOff + 28).toInt() and 0xFFFF
        val insertPos = elemOff + headerSize + attrStart + attrCount * attrSize

        val attrBytes = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(nsIdx)
            putInt(attrNameIdx)
            putInt(NO_INDEX)
            putShort(8.toShort())
            put(0.toByte())
            put(AxmlPatcher.TYPE_INT_BOOLEAN.toByte())
            putInt(if (value) -1 else 0)
        }.array()

        val out = ByteArrayOutputStream(input.size + 20)
        out.write(input, 0, insertPos)
        out.write(attrBytes)
        out.write(input, insertPos, input.size - insertPos)
        val res = out.toByteArray()
        val rBuf = ByteBuffer.wrap(res).order(ByteOrder.LITTLE_ENDIAN)
        rBuf.putInt(elemOff + 4, chunkSize + 20)
        rBuf.putShort(elemOff + 28, (attrCount + 1).toShort())
        rBuf.putInt(4, res.size)
        return res
    }

    private fun buildUsesPermissionStart(tagIdx: Int, nsIdx: Int, nameAttrIdx: Int, valueIdx: Int): ByteArray =
        ByteBuffer.allocate(36 + 20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(AxmlPatcher.RES_XML_START_ELEMENT_TYPE.toShort())
            putShort(16.toShort())
            putInt(56)
            putInt(1)
            putInt(NO_INDEX)
            putInt(NO_INDEX)
            putInt(tagIdx)
            putShort(20.toShort())
            putShort(20.toShort())
            putShort(1.toShort())
            putShort(0.toShort())
            putShort(0.toShort())
            putShort(0.toShort())
            // android:name="<value>"
            putInt(nsIdx)
            putInt(nameAttrIdx)
            putInt(valueIdx)
            putShort(8.toShort())
            put(0.toByte())
            put(AxmlPatcher.TYPE_STRING.toByte())
            putInt(valueIdx)
        }.array()

    private fun buildEndElement(tagIdx: Int): ByteArray =
        ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(AxmlPatcher.RES_XML_END_ELEMENT_TYPE.toShort())
            putShort(16.toShort())
            putInt(24)
            putInt(1)
            putInt(NO_INDEX)
            putInt(NO_INDEX)
            putInt(tagIdx)
        }.array()

    private fun writeIntDecAttr(buf: ByteBuffer, attrOff: Int, value: Int) {
        buf.putInt(attrOff + 8, NO_INDEX)
        buf.putShort(attrOff + 12, 8.toShort())
        buf.put(attrOff + 14, 0.toByte())
        buf.put(attrOff + 15, AxmlPatcher.TYPE_INT_DEC.toByte())
        buf.putInt(attrOff + 16, value)
    }

    private fun writeBoolAttr(buf: ByteBuffer, attrOff: Int, value: Boolean) {
        buf.putInt(attrOff + 8, NO_INDEX)
        buf.putShort(attrOff + 12, 8.toShort())
        buf.put(attrOff + 14, 0.toByte())
        buf.put(attrOff + 15, AxmlPatcher.TYPE_INT_BOOLEAN.toByte())
        buf.putInt(attrOff + 16, if (value) -1 else 0)
    }

    private fun readAttrStringByName(data: ByteArray, elemOff: Int, nsIdx: Int, strings: List<String>, attrName: String): String? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(elemOff + 2).toInt() and 0xFFFF
        val attrStart = buf.getShort(elemOff + 24).toInt() and 0xFFFF
        val attrSize = buf.getShort(elemOff + 26).toInt() and 0xFFFF
        val attrCount = buf.getShort(elemOff + 28).toInt() and 0xFFFF
        val base = elemOff + headerSize + attrStart
        for (i in 0 until attrCount) {
            val aOff = base + i * attrSize
            if (aOff + 20 > data.size) break
            val aNs = buf.getInt(aOff)
            val aName = strings.getOrNull(buf.getInt(aOff + 4))
            if (aNs == nsIdx && aName == attrName) return readStringAtOffset(data, aOff, strings)
        }
        return null
    }

    private fun readIntAttr(data: ByteArray, elemOff: Int, nsIdx: Int, strings: List<String>, resIds: IntArray, name: String, resId: Int): Int? {
        val attrOff = AxmlPatcher.findExistingAttributeOffset(data, elemOff, nsIdx, strings, resIds, name, resId) ?: return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        return if ((buf.get(attrOff + 15).toInt() and 0xFF) == AxmlPatcher.TYPE_INT_DEC) buf.getInt(attrOff + 16) else null
    }

    private fun readBoolAttr(data: ByteArray, elemOff: Int, nsIdx: Int, strings: List<String>, resIds: IntArray, name: String, resId: Int): Boolean? {
        val attrOff = AxmlPatcher.findExistingAttributeOffset(data, elemOff, nsIdx, strings, resIds, name, resId) ?: return null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        return if ((buf.get(attrOff + 15).toInt() and 0xFF) == AxmlPatcher.TYPE_INT_BOOLEAN) buf.getInt(attrOff + 16) != 0 else null
    }

    private fun readStringAtOffset(data: ByteArray, attrOff: Int, strings: List<String>): String? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val t = buf.get(attrOff + 15).toInt() and 0xFF
        val d = buf.getInt(attrOff + 16)
        if (t == AxmlPatcher.TYPE_STRING && d in strings.indices) return strings[d]
        val raw = buf.getInt(attrOff + 8)
        return if (raw in strings.indices) strings[raw] else null
    }

    private fun parseFlag(raw: String?): TriStateFlag =
        runCatching { TriStateFlag.valueOf(raw.orEmpty()) }.getOrDefault(TriStateFlag.UNCHANGED)

    private fun writeAtomic(target: File, data: ByteArray) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeBytes(data)
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun esc(value: String): String =
        value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r")

    private fun unesc(value: String): String {
        val sb = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            if (ch == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    '\\' -> sb.append('\\')
                    't' -> sb.append('\t')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    else -> sb.append(value[i + 1])
                }
                i += 2
            } else {
                sb.append(ch)
                i++
            }
        }
        return sb.toString()
    }
}
