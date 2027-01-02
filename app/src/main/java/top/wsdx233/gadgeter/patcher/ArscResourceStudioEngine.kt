package top.wsdx233.gadgeter.patcher

import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ValueType
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Powered by REAndroid ARSCLib (aapt2-free binary resources.arsc & AXML engine).
 * Provides fast, read-only exploration of decoded resource tables (types, strings,
 * colors with live ARGB values) and full binary XML decoding directly from APKs.
 */
object ArscResourceStudioEngine {

    data class ResourceTypeSummary(
        val typeName: String,
        val entryCount: Int
    )

    data class ResourceItem(
        val resourceIdHex: String,
        val typeName: String,
        val name: String,
        val valuePreview: String,
        val colorArgb: Int? = null,
        val configCount: Int = 1
    )

    data class ResourceTableSnapshot(
        val packageName: String,
        val totalTypes: Int,
        val totalEntries: Int,
        val types: List<ResourceTypeSummary>,
        val items: List<ResourceItem>,
        val xmlEntries: List<String>
    )

    private const val MAX_ITEMS_PER_QUERY = 160
    private const val MAX_XML_ENTRIES = 40
    private const val MAX_XML_CHARS = 18_000

    fun scanResources(
        apkFile: File,
        filterType: String = "",
        query: String = "",
        maxItems: Int = MAX_ITEMS_PER_QUERY
    ): ResourceTableSnapshot? {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val xmlEntries = ArrayList<String>()
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    val name = en.nextElement().name
                    if (name == "AndroidManifest.xml" ||
                        (name.startsWith("res/") && name.endsWith(".xml", ignoreCase = true))
                    ) {
                        xmlEntries.add(name)
                    }
                }
                xmlEntries.sortWith(
                    compareBy<String> { if (it == "AndroidManifest.xml") 0 else 1 }
                        .thenBy { it }
                )

                val arscEntry = zip.getEntry("resources.arsc")
                    ?: return ResourceTableSnapshot(
                        packageName = "",
                        totalTypes = 0,
                        totalEntries = 0,
                        types = emptyList(),
                        items = emptyList(),
                        xmlEntries = xmlEntries.take(MAX_XML_ENTRIES)
                    )

                val table = zip.getInputStream(arscEntry).use { input ->
                    TableBlock.load(input)
                }

                val pkg = table.listPackages().firstOrNull()
                    ?: return ResourceTableSnapshot(
                        packageName = "",
                        totalTypes = 0,
                        totalEntries = 0,
                        types = emptyList(),
                        items = emptyList(),
                        xmlEntries = xmlEntries.take(MAX_XML_ENTRIES)
                    )

                val pkgName = pkg.name.orEmpty()
                val typeSummaries = ArrayList<ResourceTypeSummary>()
                val collected = ArrayList<ResourceItem>(maxItems.coerceAtMost(200))
                val normFilterType = filterType.trim().lowercase(Locale.US)
                val normQuery = query.trim().lowercase(Locale.US)
                var totalEntries = 0

                val typesIter = pkg.types
                while (typesIter.hasNext()) {
                    val resType = typesIter.next()
                    val tName = resType.name.orEmpty()
                    if (tName.isBlank()) continue
                    val count = resType.size()
                    totalEntries += count
                    typeSummaries.add(ResourceTypeSummary(tName, count))

                    val typeMatches = normFilterType.isEmpty() ||
                        tName.equals(normFilterType, ignoreCase = true)
                    if (!typeMatches || collected.size >= maxItems) continue

                    val entryIter = resType.iterator()
                    while (entryIter.hasNext() && collected.size < maxItems) {
                        val resEntry = entryIter.next()
                        if (resEntry.isEmpty) continue
                        val eName = resEntry.name.orEmpty()
                        val defaultVal = resEntry.get() ?: resEntry.any()
                        val resVal = defaultVal?.resValue
                        val vType = resVal?.valueType

                        var colorArgb: Int? = null
                        val preview = when {
                            vType == ValueType.COLOR_ARGB8 ||
                                vType == ValueType.COLOR_RGB8 ||
                                vType == ValueType.COLOR_ARGB4 ||
                                vType == ValueType.COLOR_RGB4 -> {
                                colorArgb = resVal.data
                                String.format(Locale.US, "#%08X", resVal.data)
                            }
                            vType == ValueType.STRING -> {
                                val strIter = resEntry.stringValues
                                if (strIter.hasNext()) strIter.next().orEmpty().replace('\n', ' ').take(96)
                                else ""
                            }
                            vType == ValueType.BOOLEAN -> if (resVal.data != 0) "true" else "false"
                            vType == ValueType.DEC || vType == ValueType.HEX -> "${resVal.data}"
                            vType == ValueType.REFERENCE -> String.format(Locale.US, "@0x%08x", resVal.data)
                            else -> resVal?.valueType?.name ?: ""
                        }

                        if (normQuery.isNotEmpty() &&
                            !eName.lowercase(Locale.US).contains(normQuery) &&
                            !preview.lowercase(Locale.US).contains(normQuery) &&
                            !tName.lowercase(Locale.US).contains(normQuery)
                        ) {
                            continue
                        }

                        collected.add(
                            ResourceItem(
                                resourceIdHex = String.format(Locale.US, "0x%08x", resEntry.resourceId),
                                typeName = tName,
                                name = eName,
                                valuePreview = preview,
                                colorArgb = colorArgb,
                                configCount = resEntry.configsCount
                            )
                        )
                    }
                }

                typeSummaries.sortByDescending { it.entryCount }
                ResourceTableSnapshot(
                    packageName = pkgName,
                    totalTypes = typeSummaries.size,
                    totalEntries = totalEntries,
                    types = typeSummaries,
                    items = collected,
                    xmlEntries = xmlEntries.take(MAX_XML_ENTRIES)
                )
            }
        }.getOrNull()
    }

    fun decodeBinaryXml(apkFile: File, entryName: String): String? {
        return runCatching {
            ZipFile(apkFile).use { zip ->
                val entry = zip.getEntry(entryName) ?: return null
                val xmlDoc = ResXmlDocument()
                zip.getInputStream(entry).use { input ->
                    xmlDoc.readBytes(input)
                }

                // Attach the APK's resource package so @string/@color/@id references resolve cleanly.
                val arscEntry = zip.getEntry("resources.arsc")
                val pkg = if (arscEntry != null) {
                    runCatching {
                        zip.getInputStream(arscEntry).use { input ->
                            TableBlock.load(input).listPackages().firstOrNull()
                        }
                    }.getOrNull()
                } else {
                    null
                }
                if (pkg != null) {
                    xmlDoc.setPackageBlock(pkg)
                }

                val text = runCatching {
                    val writer = java.io.StringWriter()
                    val serializer = com.reandroid.xml.XMLFactory.newSerializer(writer)
                    xmlDoc.serialize(serializer, pkg != null)
                    serializer.flush()
                    writer.flush()
                    writer.toString()
                }.getOrElse {
                    runCatching {
                        xmlDoc.toXml(false).toText(true, false)
                    }.getOrDefault("")
                }

                if (text.isBlank()) return null

                if (text.length > MAX_XML_CHARS) {
                    text.take(MAX_XML_CHARS) + "\n<!-- truncated (${text.length} chars) -->"
                } else {
                    text
                }
            }
        }.getOrNull()
    }

    fun formatTypeBadgeLabel(typeName: String, count: Int): String = "$typeName ($count)"
}
