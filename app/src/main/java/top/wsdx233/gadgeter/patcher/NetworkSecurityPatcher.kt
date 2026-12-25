package top.wsdx233.gadgeter.patcher

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Configures an APK to trust user-installed CA certificates (e.g. Burp Suite / mitmproxy)
 * and permit cleartext HTTP traffic by generating a spec-accurate compiled binary XML
 * network_security_config and wiring it safely into AndroidManifest.xml + resources.arsc.
 */
object NetworkSecurityPatcher {

    private const val RES_TABLE_TYPE = 0x0002
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_TABLE_PACKAGE_TYPE = 0x0200
    private const val RES_TABLE_TYPE_TYPE = 0x0201
    private const val RES_TABLE_TYPE_SPEC_TYPE = 0x0202

    private const val RES_XML_TYPE = 0x0003
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103

    private const val STRING_POOL_SORTED_FLAG = 0x00000001
    private const val STRING_POOL_UTF8_FLAG = 0x00000100

    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_STRING = 0x03
    private const val TYPE_INT_BOOLEAN = 0x12
    private const val NO_ENTRY = -1

    private const val FLAG_SPARSE_OR_OFFSET16 = 0x03
    private const val ENTRY_FLAG_COMPLEX = 0x0001

    private const val GENERATED_RES_PATH = "res/xml/gadgeter_nsc.xml"
    private const val GENERATED_RES_NAME = "gadgeter_nsc"
    const val EMBEDDED_CA_RES_PATH = "res/raw/gadgeter_ca.pem"
    const val EMBEDDED_CA_RES_NAME = "gadgeter_ca"

    data class CustomCaInfo(
        val subjectDn: String,
        val commonName: String,
        val sha256: String,
        val validUntilMillis: Long,
        val pemBytes: ByteArray
    )

    data class NetworkSecurityOptions(
        val allowCleartext: Boolean = true,
        val customCaBytes: ByteArray? = null,
        val domains: List<String> = emptyList()
    )

    data class PatchOutcome(
        val appliedChanges: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val userCaConfigured: Boolean = false,
        val customCaEmbedded: Boolean = false,
        val configuredDomains: List<String> = emptyList()
    )

    /**
     * Parses raw `.pem`, `.crt`, or `.der` bytes as an X.509 certificate and normalizes
     * the certificate into standard PEM bytes suitable for Android `res/raw/`.
     */
    fun inspectAndNormalizeCertificate(rawBytes: ByteArray): Result<CustomCaInfo> {
        if (rawBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Certificate file is empty."))
        }
        return try {
            val factory = java.security.cert.CertificateFactory.getInstance("X.509")
            val cert = factory.generateCertificate(rawBytes.inputStream()) as? java.security.cert.X509Certificate
                ?: return Result.failure(IllegalArgumentException("Not a valid X.509 certificate."))
            val der = cert.encoded
            val b64 = encodeMimeBase64(der, lineLength = 64)
            val pem = "-----BEGIN CERTIFICATE-----\n$b64\n-----END CERTIFICATE-----\n"
                .toByteArray(Charsets.US_ASCII)
            val subject = cert.subjectX500Principal?.name.orEmpty()
            val cn = Regex("""CN=([^,]+)""").find(subject)?.groupValues?.getOrNull(1)?.trim()
                .orEmpty().ifBlank { subject.ifBlank { "Custom CA" } }
            val sha256 = java.security.MessageDigest.getInstance("SHA-256")
                .digest(der)
                .joinToString(":") { String.format(java.util.Locale.US, "%02X", it) }
            Result.success(
                CustomCaInfo(
                    subjectDn = subject,
                    commonName = cn,
                    sha256 = sha256,
                    validUntilMillis = cert.notAfter.time,
                    pemBytes = pem
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("Invalid certificate (.pem/.crt/.der): ${e.message ?: "parse error"}"))
        }
    }

    /**
     * Pure-JVM RFC 2045 Base64 encoder compatible with Android API 24+ and JUnit.
     */
    private fun encodeMimeBase64(input: ByteArray, lineLength: Int = 64): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder((input.size * 4 / 3) + (input.size / 48) + 8)
        var lineCount = 0
        var i = 0
        while (i < input.size) {
            val b0 = input[i].toInt() and 0xFF
            val has1 = i + 1 < input.size
            val has2 = i + 2 < input.size
            val b1 = if (has1) input[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) input[i + 2].toInt() and 0xFF else 0

            val c0 = b0 ushr 2
            val c1 = ((b0 and 0x03) shl 4) or (b1 ushr 4)
            val c2 = ((b1 and 0x0F) shl 2) or (b2 ushr 6)
            val c3 = b2 and 0x3F

            val chars = charArrayOf(
                alphabet[c0],
                alphabet[c1],
                if (has1) alphabet[c2] else '=',
                if (has2) alphabet[c3] else '='
            )
            for (ch in chars) {
                if (lineLength > 0 && lineCount == lineLength) {
                    sb.append('\n')
                    lineCount = 0
                }
                sb.append(ch)
                lineCount++
            }
            i += 3
        }
        return sb.toString()
    }

    /**
     * Normalizes user-entered domain overrides (strips schemes/paths, lowercases, deduplicates).
     */
    fun parseDomains(raw: String): List<String> {
        val seen = LinkedHashSet<String>()
        raw.split(',', '\n', ';', ' ')
            .map { token ->
                var d = token.trim().lowercase()
                d = d.removePrefix("https://").removePrefix("http://")
                d = d.substringBefore('/').substringBefore(':').trim()
                d = d.removePrefix("*.")
                d
            }
            .filter { d ->
                d.isNotEmpty() && d.matches(Regex("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)*$"))
            }
            .forEach { seen.add(it) }
        return seen.toList()
    }

    fun applyUserCaTrust(
        unzippedDir: File,
        manifestFile: File,
        options: NetworkSecurityOptions = NetworkSecurityOptions()
    ): PatchOutcome {
        val changes = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val arscFile = File(unzippedDir, "resources.arsc")
        val cleanDomains = options.domains.flatMap { parseDomains(it) }.distinct()

        var embeddedCaResId: Int? = null
        var customCaEmbedded = false

        // Optional Step 0: Embed validated custom CA into res/raw/gadgeter_ca.pem & resources.arsc
        if (options.customCaBytes != null && options.customCaBytes.isNotEmpty()) {
            if (!arscFile.exists()) {
                warnings.add("resources.arsc missing; custom CA could not be embedded")
            } else {
                val parsed = inspectAndNormalizeCertificate(options.customCaBytes)
                parsed.onSuccess { caInfo ->
                    try {
                        val originalArsc = arscFile.readBytes()
                        val appendRaw = appendTypedResourceSafely(
                            original = originalArsc,
                            typeName = "raw",
                            resPath = EMBEDDED_CA_RES_PATH,
                            resName = EMBEDDED_CA_RES_NAME
                        )
                        if (appendRaw != null) {
                            val (updatedArsc, rawResId) = appendRaw
                            val verifyPath = resolveResourceFilePath(updatedArsc, rawResId)
                            if (verifyPath == EMBEDDED_CA_RES_PATH && verifyArscChunks(updatedArsc)) {
                                val destCert = File(unzippedDir, EMBEDDED_CA_RES_PATH)
                                destCert.parentFile?.mkdirs()
                                destCert.writeBytes(caInfo.pemBytes)
                                writeAtomic(arscFile, updatedArsc)
                                embeddedCaResId = rawResId
                                customCaEmbedded = true
                                changes.add("Embedded custom CA \"${caInfo.commonName}\" at $EMBEDDED_CA_RES_PATH (0x${rawResId.toUInt().toString(16)})")
                            } else {
                                warnings.add("Skipped custom CA embedding (ARSC self-verification failed)")
                            }
                        } else {
                            warnings.add("Skipped custom CA embedding (unsupported resources.arsc format)")
                        }
                    } catch (e: Exception) {
                        warnings.add("Skipped custom CA embedding (${e.message ?: e.javaClass.simpleName})")
                    }
                }.onFailure { err ->
                    warnings.add("Custom CA ignored: ${err.message}")
                }
            }
        }

        val configAxml = buildUserCaConfigAxml(
            allowCleartext = options.allowCleartext,
            embeddedCaResId = embeddedCaResId,
            domains = cleanDomains
        )

        var userCaConfigured = false

        // Case A: Manifest already points to a compiled @xml/... networkSecurityConfig
        val existingRefId = AxmlPatcher.findNetworkSecurityConfigRefId(manifestFile)
        if (existingRefId != null && arscFile.exists()) {
            val resolvedPath = try {
                resolveResourceFilePath(arscFile.readBytes(), existingRefId)
            } catch (_: Exception) {
                null
            }
            if (!resolvedPath.isNullOrBlank() && resolvedPath.startsWith("res/") && !resolvedPath.contains("..")) {
                val targetXml = File(unzippedDir, resolvedPath)
                targetXml.parentFile?.mkdirs()
                targetXml.writeBytes(configAxml)
                userCaConfigured = true
                changes.add("Overwrote $resolvedPath with User CA trust config")
            } else {
                warnings.add("Could not resolve existing networkSecurityConfig (0x${existingRefId.toUInt().toString(16)})")
            }
        }

        // Case B: Inject a brand-new compiled res/xml/gadgeter_nsc.xml entry into resources.arsc
        var newRefIdToLink: Int? = null
        if (!userCaConfigured && arscFile.exists()) {
            try {
                val originalArsc = arscFile.readBytes()
                val appendResult = appendTypedResourceSafely(
                    original = originalArsc,
                    typeName = "xml",
                    resPath = GENERATED_RES_PATH,
                    resName = GENERATED_RES_NAME
                )
                if (appendResult != null) {
                    val (updatedArsc, newResId) = appendResult
                    // Self-verify round-trip before touching disk
                    val verifyPath = resolveResourceFilePath(updatedArsc, newResId)
                    if (verifyPath == GENERATED_RES_PATH && verifyArscChunks(updatedArsc)) {
                        val destXml = File(unzippedDir, GENERATED_RES_PATH)
                        destXml.parentFile?.mkdirs()
                        destXml.writeBytes(configAxml)
                        writeAtomic(arscFile, updatedArsc)
                        newRefIdToLink = newResId
                        userCaConfigured = true
                        changes.add("Added $GENERATED_RES_PATH (0x${newResId.toUInt().toString(16)})")
                    } else {
                        warnings.add("Skipped resources.arsc injection (self-verification failed)")
                    }
                } else {
                    warnings.add("Skipped resources.arsc injection (unsupported table format)")
                }
            } catch (e: Exception) {
                warnings.add("Skipped resources.arsc injection (${e.message ?: e.javaClass.simpleName})")
            }
        } else if (!userCaConfigured && !arscFile.exists()) {
            warnings.add("resources.arsc missing; User CA XML could not be registered")
        }

        // Always enable cleartext traffic and link new networkSecurityConfig ref if created
        val manifestRes = AxmlPatcher.patchNetworkSecurityManifest(
            manifestFile = manifestFile,
            enableCleartext = options.allowCleartext,
            networkSecurityConfigResId = newRefIdToLink
        )
        if (manifestRes.modified) {
            changes.addAll(manifestRes.appliedChanges)
        } else if (manifestRes.error != null) {
            warnings.add("Manifest network flag warning: ${manifestRes.error}")
        }

        return PatchOutcome(
            appliedChanges = changes,
            warnings = warnings,
            userCaConfigured = userCaConfigured,
            customCaEmbedded = customCaEmbedded,
            configuredDomains = cleanDomains
        )
    }

    /**
     * Generates a valid compiled binary Android XML (AXML) file representing:
     * <network-security-config>
     *   <base-config cleartextTrafficPermitted="true">
     *     <trust-anchors>
     *       <certificates src="system" />
     *       <certificates src="user" />
     *       [<certificates src="@raw/gadgeter_ca" />]
     *     </trust-anchors>
     *   </base-config>
     *   [<domain-config cleartextTrafficPermitted="true">
     *     <domain includeSubdomains="true">example.com</domain>
     *     <trust-anchors>...</trust-anchors>
     *   </domain-config>]
     *   <debug-overrides>
     *     <trust-anchors>
     *       <certificates src="user" />
     *       [<certificates src="@raw/gadgeter_ca" />]
     *     </trust-anchors>
     *   </debug-overrides>
     * </network-security-config>
     */
    fun buildUserCaConfigAxml(
        allowCleartext: Boolean = true,
        embeddedCaResId: Int? = null,
        domains: List<String> = emptyList()
    ): ByteArray {
        val cleanDomains = domains.flatMap { parseDomains(it) }.distinct()
        val strings = mutableListOf(
            "network-security-config",     // 0
            "base-config",                 // 1
            "cleartextTrafficPermitted",   // 2
            "trust-anchors",               // 3
            "certificates",                // 4
            "src",                         // 5
            "system",                      // 6
            "user",                        // 7
            "debug-overrides",             // 8
            "domain-config",               // 9
            "domain",                      // 10
            "includeSubdomains"            // 11
        )
        val domainStartIdx = strings.size
        cleanDomains.forEach { strings.add(it) }

        val stringPool = buildUtf16StringPool(strings)
        var line = 2
        val body = ByteArrayOutputStream().apply {
            fun writeCertAnchors(includeSystem: Boolean) {
                write(startElem(line = line++, nameIdx = 3, attrs = emptyList()))
                if (includeSystem) {
                    write(startElem(line = line, nameIdx = 4, attrs = listOf(RawAttr(5, 6, TYPE_STRING, 6))))
                    write(endElem(line = line++, nameIdx = 4))
                }
                write(startElem(line = line, nameIdx = 4, attrs = listOf(RawAttr(5, 7, TYPE_STRING, 7))))
                write(endElem(line = line++, nameIdx = 4))
                if (embeddedCaResId != null) {
                    write(startElem(line = line, nameIdx = 4, attrs = listOf(RawAttr(5, -1, TYPE_REFERENCE, embeddedCaResId))))
                    write(endElem(line = line++, nameIdx = 4))
                }
                write(endElem(line = line++, nameIdx = 3)) // </trust-anchors>
            }

            // <network-security-config>
            write(startElem(line = line++, nameIdx = 0, attrs = emptyList()))
            // <base-config cleartextTrafficPermitted="true">
            write(
                startElem(
                    line = line++,
                    nameIdx = 1,
                    attrs = listOf(
                        RawAttr(nameIdx = 2, rawValueIdx = -1, type = TYPE_INT_BOOLEAN, data = if (allowCleartext) -1 else 0)
                    )
                )
            )
            writeCertAnchors(includeSystem = true)
            write(endElem(line = line++, nameIdx = 1)) // </base-config>

            // Optional <domain-config> block for explicit host overrides
            if (cleanDomains.isNotEmpty()) {
                write(
                    startElem(
                        line = line++,
                        nameIdx = 9,
                        attrs = listOf(
                            RawAttr(nameIdx = 2, rawValueIdx = -1, type = TYPE_INT_BOOLEAN, data = if (allowCleartext) -1 else 0)
                        )
                    )
                )
                cleanDomains.forEachIndexed { idx, _ ->
                    val dIdx = domainStartIdx + idx
                    write(
                        startElem(
                            line = line,
                            nameIdx = 10,
                            attrs = listOf(
                                RawAttr(nameIdx = 11, rawValueIdx = -1, type = TYPE_INT_BOOLEAN, data = -1)
                            )
                        )
                    )
                    write(textNode(line = line, textIdx = dIdx))
                    write(endElem(line = line++, nameIdx = 10))
                }
                writeCertAnchors(includeSystem = true)
                write(endElem(line = line++, nameIdx = 9)) // </domain-config>
            }

            // <debug-overrides>
            write(startElem(line = line++, nameIdx = 8, attrs = emptyList()))
            writeCertAnchors(includeSystem = false)
            write(endElem(line = line++, nameIdx = 8))

            write(endElem(line = line, nameIdx = 0)) // </network-security-config>
        }.toByteArray()

        val totalSize = 8 + stringPool.size + body.size
        return ByteArrayOutputStream(totalSize).apply {
            val h = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
            h.putShort(RES_XML_TYPE.toShort())
            h.putShort(8.toShort())
            h.putInt(totalSize)
            write(h.array())
            write(stringPool)
            write(body)
        }.toByteArray()
    }

    private fun textNode(line: Int, textIdx: Int): ByteArray {
        return ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(0x0104.toShort()) // RES_XML_CDATA_TYPE
            putShort(16.toShort())
            putInt(28)
            putInt(line)
            putInt(-1) // comment
            putInt(textIdx) // data (string pool index)
            putShort(8.toShort()) // typedData size
            put(0.toByte()) // res0
            put(TYPE_STRING.toByte()) // dataType
            putInt(textIdx) // typedData.data
        }.array()
    }

    private data class RawAttr(val nameIdx: Int, val rawValueIdx: Int, val type: Int, val data: Int)

    private fun startElem(line: Int, nameIdx: Int, attrs: List<RawAttr>): ByteArray {
        val chunkSize = 36 + attrs.size * 20
        val buf = ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(RES_XML_START_ELEMENT_TYPE.toShort())
        buf.putShort(16.toShort()) // headerSize
        buf.putInt(chunkSize)
        buf.putInt(line)
        buf.putInt(-1) // comment
        buf.putInt(-1) // ns
        buf.putInt(nameIdx)
        buf.putShort(20.toShort()) // attributeStart
        buf.putShort(20.toShort()) // attributeSize
        buf.putShort(attrs.size.toShort()) // attributeCount
        buf.putShort(0.toShort()) // idIndex
        buf.putShort(0.toShort()) // classIndex
        buf.putShort(0.toShort()) // styleIndex
        for (a in attrs) {
            buf.putInt(-1) // ns
            buf.putInt(a.nameIdx)
            buf.putInt(a.rawValueIdx)
            buf.putShort(8.toShort()) // valueSize
            buf.put(0.toByte()) // res0
            buf.put(a.type.toByte())
            buf.putInt(a.data)
        }
        return buf.array()
    }

    private fun endElem(line: Int, nameIdx: Int): ByteArray {
        return ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(RES_XML_END_ELEMENT_TYPE.toShort())
            putShort(16.toShort())
            putInt(24)
            putInt(line)
            putInt(-1) // comment
            putInt(-1) // ns
            putInt(nameIdx)
        }.array()
    }

    private fun buildUtf16StringPool(strings: List<String>): ByteArray {
        val offsets = IntArray(strings.size)
        val stringsData = ByteArrayOutputStream()
        for ((i, s) in strings.withIndex()) {
            offsets[i] = stringsData.size()
            val u16 = s.toByteArray(Charsets.UTF_16LE)
            stringsData.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(s.length.toShort()).array())
            stringsData.write(u16)
            stringsData.write(0)
            stringsData.write(0)
        }
        while (stringsData.size() % 4 != 0) stringsData.write(0)
        val rawStrings = stringsData.toByteArray()
        val stringsStart = 28 + strings.size * 4
        val chunkSize = stringsStart + rawStrings.size

        return ByteArrayOutputStream(chunkSize).apply {
            val h = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
            h.putShort(RES_STRING_POOL_TYPE.toShort())
            h.putShort(28.toShort())
            h.putInt(chunkSize)
            h.putInt(strings.size)
            h.putInt(0) // styleCount
            h.putInt(0) // flags (UTF-16LE)
            h.putInt(stringsStart)
            h.putInt(0) // stylesStart
            write(h.array())
            offsets.forEach {
                write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(it).array())
            }
            write(rawStrings)
        }.toByteArray()
    }

    fun resolveResourceFilePath(arscBytes: ByteArray, resId: Int): String? {
        val targetPkg = (resId ushr 24) and 0xFF
        val targetType = (resId ushr 16) and 0xFF
        val targetEntry = resId and 0xFFFF
        val buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN)
        if (arscBytes.size < 12) return null
        if ((buf.getShort(0).toInt() and 0xFFFF) != RES_TABLE_TYPE) return null

        val headerSize = buf.getShort(2).toInt() and 0xFFFF
        var offset = headerSize
        var globalStrings: List<String>? = null

        while (offset + 8 <= arscBytes.size) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > arscBytes.size) return null

            if (chunkType == RES_STRING_POOL_TYPE && globalStrings == null) {
                globalStrings = readStringPool(arscBytes, offset)
            } else if (chunkType == RES_TABLE_PACKAGE_TYPE) {
                val pkgId = buf.getInt(offset + 8)
                if (pkgId == targetPkg && globalStrings != null) {
                    val pkgEnd = offset + chunkSize
                    var pOff = offset + chunkHeaderSize
                    while (pOff + 8 <= pkgEnd) {
                        val subType = buf.getShort(pOff).toInt() and 0xFFFF
                        val subHeader = buf.getShort(pOff + 2).toInt() and 0xFFFF
                        val subSize = buf.getInt(pOff + 4)
                        if (subSize < 8 || pOff + subSize > pkgEnd) break

                        if (subType == RES_TABLE_TYPE_TYPE && subHeader >= 20) {
                            val typeId = buf.get(pOff + 8).toInt() and 0xFF
                            val flags = buf.get(pOff + 9).toInt() and 0xFF
                            val entryCount = buf.getInt(pOff + 12)
                            val entriesStart = buf.getInt(pOff + 16)
                            if (typeId == targetType && (flags and FLAG_SPARSE_OR_OFFSET16) == 0 && targetEntry < entryCount) {
                                val entryRel = buf.getInt(pOff + subHeader + targetEntry * 4)
                                if (entryRel != NO_ENTRY) {
                                    val entryPos = pOff + entriesStart + entryRel
                                    if (entryPos + 16 <= pkgEnd) {
                                        val entryFlags = buf.getShort(entryPos + 2).toInt() and 0xFFFF
                                        if ((entryFlags and ENTRY_FLAG_COMPLEX) == 0) {
                                            val valPos = entryPos + (buf.getShort(entryPos).toInt() and 0xFFFF)
                                            if (valPos + 8 <= pkgEnd) {
                                                val dataType = buf.get(valPos + 3).toInt() and 0xFF
                                                val data = buf.getInt(valPos + 4)
                                                if (dataType == TYPE_STRING && data in globalStrings.indices) {
                                                    return globalStrings[data]
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        pOff += subSize
                    }
                }
            }
            offset += chunkSize
        }
        return null
    }

    /**
     * Resolves all file paths matching [resId] across all density/config chunks in resources.arsc
     * (useful as a fallback when replacing launcher icons across mipmap/drawable densities).
     */
    internal fun resolveAllResourceFilePaths(arscBytes: ByteArray, resId: Int): List<String> {
        val targetPkg = (resId ushr 24) and 0xFF
        val targetType = (resId ushr 16) and 0xFF
        val targetEntry = resId and 0xFFFF
        val buf = ByteBuffer.wrap(arscBytes).order(ByteOrder.LITTLE_ENDIAN)
        if (arscBytes.size < 12 || (buf.getShort(0).toInt() and 0xFFFF) != RES_TABLE_TYPE) return emptyList()

        val found = LinkedHashSet<String>()
        val headerSize = buf.getShort(2).toInt() and 0xFFFF
        var offset = headerSize
        var globalStrings: List<String>? = null

        while (offset + 8 <= arscBytes.size) {
            val chunkType = buf.getShort(offset).toInt() and 0xFFFF
            val chunkHeaderSize = buf.getShort(offset + 2).toInt() and 0xFFFF
            val chunkSize = buf.getInt(offset + 4)
            if (chunkSize < 8 || offset + chunkSize > arscBytes.size) break
            if (chunkType == RES_STRING_POOL_TYPE && globalStrings == null) {
                globalStrings = readStringPool(arscBytes, offset)
            } else if (chunkType == RES_TABLE_PACKAGE_TYPE) {
                val pkgId = buf.getInt(offset + 8)
                if (pkgId == targetPkg && globalStrings != null) {
                    val pkgEnd = offset + chunkSize
                    var pOff = offset + chunkHeaderSize
                    while (pOff + 8 <= pkgEnd) {
                        val subType = buf.getShort(pOff).toInt() and 0xFFFF
                        val subHeader = buf.getShort(pOff + 2).toInt() and 0xFFFF
                        val subSize = buf.getInt(pOff + 4)
                        if (subSize < 8 || pOff + subSize > pkgEnd) break
                        if (subType == RES_TABLE_TYPE_TYPE && subHeader >= 20) {
                            val typeId = buf.get(pOff + 8).toInt() and 0xFF
                            val flags = buf.get(pOff + 9).toInt() and 0xFF
                            val entryCount = buf.getInt(pOff + 12)
                            val entriesStart = buf.getInt(pOff + 16)
                            if (typeId == targetType && (flags and FLAG_SPARSE_OR_OFFSET16) == 0 && targetEntry < entryCount) {
                                val entryRel = buf.getInt(pOff + subHeader + targetEntry * 4)
                                if (entryRel != NO_ENTRY) {
                                    val entryPos = pOff + entriesStart + entryRel
                                    if (entryPos + 16 <= pkgEnd) {
                                        val entryFlags = buf.getShort(entryPos + 2).toInt() and 0xFFFF
                                        if ((entryFlags and ENTRY_FLAG_COMPLEX) == 0) {
                                            val valPos = entryPos + (buf.getShort(entryPos).toInt() and 0xFFFF)
                                            if (valPos + 8 <= pkgEnd) {
                                                val dataType = buf.get(valPos + 3).toInt() and 0xFF
                                                val data = buf.getInt(valPos + 4)
                                                if (dataType == TYPE_STRING && data in globalStrings.indices) {
                                                    val path = globalStrings[data]
                                                    if (path.startsWith("res/") && !path.contains("..")) {
                                                        found.add(path)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        pOff += subSize
                    }
                }
            }
            offset += chunkSize
        }
        return found.toList()
    }

    internal fun appendTypedResourceSafely(
        original: ByteArray,
        typeName: String,
        resPath: String,
        resName: String
    ): Pair<ByteArray, Int>? {
        val buf = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
        if (original.size < 12) return null
        if ((buf.getShort(0).toInt() and 0xFFFF) != RES_TABLE_TYPE) return null
        val tableHeaderSize = buf.getShort(2).toInt() and 0xFFFF
        val packageCount = buf.getInt(8)
        if (packageCount != 1) return null

        // Locate global string pool & single 0x7F package chunk
        var globalPoolOff = -1
        var globalPoolSize = -1
        var pkgOff = -1
        var pkgHeaderSize = -1
        var pkgSize = -1
        var scan = tableHeaderSize
        while (scan + 8 <= original.size) {
            val type = buf.getShort(scan).toInt() and 0xFFFF
            val hSize = buf.getShort(scan + 2).toInt() and 0xFFFF
            val cSize = buf.getInt(scan + 4)
            if (cSize < 8 || scan + cSize > original.size) return null
            if (type == RES_STRING_POOL_TYPE && globalPoolOff == -1) {
                globalPoolOff = scan
                globalPoolSize = cSize
            } else if (type == RES_TABLE_PACKAGE_TYPE) {
                val pkgId = buf.getInt(scan + 8)
                if (pkgId != 0x7F) return null
                pkgOff = scan
                pkgHeaderSize = hSize
                pkgSize = cSize
            }
            scan += cSize
        }
        if (globalPoolOff == -1 || pkgOff == -1) return null

        val typeStringsRel = buf.getInt(pkgOff + 268)
        val keyStringsRel = buf.getInt(pkgOff + 276)
        val typeIdOffset = if (pkgHeaderSize >= 288) buf.getInt(pkgOff + 284) else 0
        if (typeIdOffset != 0) return null

        // 1. Append resource path to global string pool
        val (newGlobalPool, newGlobalStrIdx) = appendStringToPool(original, globalPoolOff, globalPoolSize, resPath)
            ?: return null

        // Extract package bytes separately for surgical editing
        val pkgBytes = original.copyOfRange(pkgOff, pkgOff + pkgSize)
        val pBuf = ByteBuffer.wrap(pkgBytes).order(ByteOrder.LITTLE_ENDIAN)
        val typePoolSize = pBuf.getInt(typeStringsRel + 4)
        val typeStrings = readStringPool(pkgBytes, typeStringsRel)
        val existingTypeIdx = typeStrings.indexOf(typeName)

        var newPkgBytes = pkgBytes
        val targetTypeId: Int
        val isNewType: Boolean
        if (existingTypeIdx >= 0) {
            targetTypeId = existingTypeIdx + 1
            isNewType = false
        } else {
            // Append typeName (e.g. "xml" or "raw") to typeStringPool
            val (newTypePool, appendedIdx) = appendStringToPool(newPkgBytes, typeStringsRel, typePoolSize, typeName)
                ?: return null
            targetTypeId = appendedIdx + 1
            isNewType = true
            val delta = newTypePool.size - typePoolSize
            newPkgBytes = replaceRange(newPkgBytes, typeStringsRel, typePoolSize, newTypePool)
            val nb = ByteBuffer.wrap(newPkgBytes).order(ByteOrder.LITTLE_ENDIAN)
            nb.putInt(272, targetTypeId) // lastPublicType
            nb.putInt(276, keyStringsRel + delta) // keyStrings shifted
        }

        // 2. Append resource key name to keyStringPool
        val curPkgBuf = ByteBuffer.wrap(newPkgBytes).order(ByteOrder.LITTLE_ENDIAN)
        val curKeyOff = curPkgBuf.getInt(276)
        val curKeySize = curPkgBuf.getInt(curKeyOff + 4)
        val (newKeyPool, newKeyIdx) = appendStringToPool(newPkgBytes, curKeyOff, curKeySize, resName)
            ?: return null
        val keyDelta = newKeyPool.size - curKeySize
        newPkgBytes = replaceRange(newPkgBytes, curKeyOff, curKeySize, newKeyPool)
        val updatedKeyBuf = ByteBuffer.wrap(newPkgBytes).order(ByteOrder.LITTLE_ENDIAN)
        updatedKeyBuf.putInt(280, newKeyIdx + 1) // lastPublicKey

        // 3. Build or extend ResTable_typeSpec & ResTable_type for targetTypeId
        val newEntryId: Int
        if (isNewType) {
            newEntryId = 0
            val specChunk = buildSingleEntryTypeSpec(targetTypeId)
            val typeChunk = buildSingleEntryTypeChunk(targetTypeId, newKeyIdx, newGlobalStrIdx)
            val out = ByteArrayOutputStream(newPkgBytes.size + specChunk.size + typeChunk.size)
            out.write(newPkgBytes)
            out.write(specChunk)
            out.write(typeChunk)
            newPkgBytes = out.toByteArray()
        } else {
            // Walk subchunks inside package and extend targetTypeId's typeSpec + type chunks safely
            val rebuilt = ByteArrayOutputStream(newPkgBytes.size + 128)
            val headerEnd = curPkgBuf.getShort(2).toInt() and 0xFFFF
            rebuilt.write(newPkgBytes, 0, headerEnd)

            var foundSpec = false
            var foundType = false
            var addedToDefaultConfig = false
            var resolvedEntryId = -1
            var sub = headerEnd
            val nb = ByteBuffer.wrap(newPkgBytes).order(ByteOrder.LITTLE_ENDIAN)

            // Pre-select the best matching ResTable_type chunk (preferring all-zero default config)
            var bestTypeChunkOffset = -1
            var bestQualifierScore = Int.MAX_VALUE
            var preScan = headerEnd
            while (preScan + 8 <= newPkgBytes.size) {
                val st = nb.getShort(preScan).toInt() and 0xFFFF
                val sh = nb.getShort(preScan + 2).toInt() and 0xFFFF
                val ss = nb.getInt(preScan + 4)
                if (ss < 8 || preScan + ss > newPkgBytes.size) return null
                if (st == RES_TABLE_TYPE_TYPE && (nb.get(preScan + 8).toInt() and 0xFF) == targetTypeId) {
                    val flags = nb.get(preScan + 9).toInt() and 0xFF
                    if ((flags and FLAG_SPARSE_OR_OFFSET16) != 0) return null
                    val cfgSize = if (sh >= 24) nb.getInt(preScan + 20) else 0
                    val cfgEnd = (preScan + 20 + cfgSize).coerceAtMost(preScan + sh)
                    var nonZeroBytes = 0
                    for (idx in (preScan + 24) until cfgEnd) {
                        if (newPkgBytes[idx].toInt() != 0) nonZeroBytes++
                    }
                    if (nonZeroBytes < bestQualifierScore) {
                        bestQualifierScore = nonZeroBytes
                        bestTypeChunkOffset = preScan
                    }
                }
                preScan += ss
            }

            while (sub + 8 <= newPkgBytes.size) {
                val st = nb.getShort(sub).toInt() and 0xFFFF
                val sh = nb.getShort(sub + 2).toInt() and 0xFFFF
                val ss = nb.getInt(sub + 4)
                if (ss < 8 || sub + ss > newPkgBytes.size) return null

                when (st) {
                    RES_TABLE_TYPE_SPEC_TYPE -> {
                        val tid = nb.get(sub + 8).toInt() and 0xFF
                        if (tid == targetTypeId) {
                            val oldEntryCount = nb.getInt(sub + 12)
                            resolvedEntryId = oldEntryCount
                            val extended = ByteArrayOutputStream(ss + 4)
                            extended.write(newPkgBytes, sub, ss)
                            extended.write(ByteArray(4)) // 0 flags for new entry
                            val extArr = extended.toByteArray()
                            val eb = ByteBuffer.wrap(extArr).order(ByteOrder.LITTLE_ENDIAN)
                            eb.putInt(4, ss + 4)
                            eb.putInt(12, oldEntryCount + 1)
                            rebuilt.write(extArr)
                            foundSpec = true
                        } else {
                            rebuilt.write(newPkgBytes, sub, ss)
                        }
                    }
                    RES_TABLE_TYPE_TYPE -> {
                        val tid = nb.get(sub + 8).toInt() and 0xFF
                        val flags = nb.get(sub + 9).toInt() and 0xFF
                        if (tid == targetTypeId) {
                            if ((flags and FLAG_SPARSE_OR_OFFSET16) != 0) return null
                            val oldEntryCount = nb.getInt(sub + 12)
                            val oldEntriesStart = nb.getInt(sub + 16)
                            if (resolvedEntryId == -1) resolvedEntryId = oldEntryCount
                            if (oldEntryCount != resolvedEntryId) return null

                            val oldOffsets = newPkgBytes.copyOfRange(sub + sh, sub + sh + oldEntryCount * 4)
                            val gapSize = oldEntriesStart - (sh + oldEntryCount * 4)
                            val oldEntriesData = newPkgBytes.copyOfRange(sub + oldEntriesStart, sub + ss)

                            val includeEntry = !addedToDefaultConfig && (sub == bestTypeChunkOffset)
                            val newOffsetVal = if (includeEntry) oldEntriesData.size else NO_ENTRY
                            val newEntryBytes = if (includeEntry) {
                                addedToDefaultConfig = true
                                buildStringResEntry(newKeyIdx, newGlobalStrIdx)
                            } else {
                                ByteArray(0)
                            }

                            val newEntriesStart = sh + (oldEntryCount + 1) * 4 + gapSize.coerceAtLeast(0)
                            val newSize = newEntriesStart + oldEntriesData.size + newEntryBytes.size
                            val typeOut = ByteArrayOutputStream(newSize)
                            val typeHeader = newPkgBytes.copyOfRange(sub, sub + sh)
                            val thBuf = ByteBuffer.wrap(typeHeader).order(ByteOrder.LITTLE_ENDIAN)
                            thBuf.putInt(4, newSize)
                            thBuf.putInt(12, oldEntryCount + 1)
                            thBuf.putInt(16, newEntriesStart)
                            typeOut.write(typeHeader)
                            typeOut.write(oldOffsets)
                            typeOut.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(newOffsetVal).array())
                            if (gapSize > 0) typeOut.write(newPkgBytes, sub + sh + oldEntryCount * 4, gapSize)
                            typeOut.write(oldEntriesData)
                            typeOut.write(newEntryBytes)
                            rebuilt.write(typeOut.toByteArray())
                            foundType = true
                        } else {
                            rebuilt.write(newPkgBytes, sub, ss)
                        }
                    }
                    else -> rebuilt.write(newPkgBytes, sub, ss)
                }
                sub += ss
            }

            if (!foundSpec || !foundType || resolvedEntryId < 0 || !addedToDefaultConfig) return null
            newEntryId = resolvedEntryId
            newPkgBytes = rebuilt.toByteArray()
        }

        // Update package chunkSize
        ByteBuffer.wrap(newPkgBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, newPkgBytes.size)

        // Assemble final resources.arsc
        val finalOut = ByteArrayOutputStream(original.size + 256)
        finalOut.write(original, 0, globalPoolOff)
        finalOut.write(newGlobalPool)
        finalOut.write(original, globalPoolOff + globalPoolSize, pkgOff - (globalPoolOff + globalPoolSize))
        finalOut.write(newPkgBytes)
        finalOut.write(original, pkgOff + pkgSize, original.size - (pkgOff + pkgSize))
        val finalBytes = finalOut.toByteArray()
        ByteBuffer.wrap(finalBytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, finalBytes.size)

        val newResId = (0x7F shl 24) or (targetTypeId shl 16) or (newEntryId and 0xFFFF)
        return finalBytes to newResId
    }

    private fun buildSingleEntryTypeSpec(typeId: Int): ByteArray {
        return ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(RES_TABLE_TYPE_SPEC_TYPE.toShort())
            putShort(16.toShort())
            putInt(20)
            put(typeId.toByte())
            put(0.toByte())
            putShort(0.toShort())
            putInt(1) // entryCount
            putInt(0) // spec flag
        }.array()
    }

    private fun buildSingleEntryTypeChunk(typeId: Int, keyIdx: Int, globalStrIdx: Int): ByteArray {
        val configSize = 64 // standard modern ResTable_config size
        val headerSize = 20 + configSize
        val entriesStart = headerSize + 4
        val entryBytes = buildStringResEntry(keyIdx, globalStrIdx)
        val chunkSize = entriesStart + entryBytes.size
        return ByteBuffer.allocate(chunkSize).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(RES_TABLE_TYPE_TYPE.toShort())
            putShort(headerSize.toShort())
            putInt(chunkSize)
            put(typeId.toByte())
            put(0.toByte()) // flags
            putShort(0.toShort()) // reserved
            putInt(1) // entryCount
            putInt(entriesStart)
            putInt(configSize) // ResTable_config.size
            position(headerSize)
            putInt(0) // offset of entry 0
            put(entryBytes)
        }.array()
    }

    private fun buildStringResEntry(keyIdx: Int, globalStrIdx: Int): ByteArray {
        return ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(8.toShort()) // entry size
            putShort(0.toShort()) // flags
            putInt(keyIdx) // key.index
            putShort(8.toShort()) // Res_value.size
            put(0.toByte()) // Res_value.res0
            put(TYPE_STRING.toByte()) // dataType
            putInt(globalStrIdx) // data
        }.array()
    }

    private fun readStringPool(data: ByteArray, poolOff: Int): List<String> {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val count = buf.getInt(poolOff + 8)
        val flags = buf.getInt(poolOff + 16)
        val stringsStart = buf.getInt(poolOff + 20)
        val isUtf8 = (flags and STRING_POOL_UTF8_FLAG) != 0
        val base = poolOff + stringsStart
        val out = ArrayList<String>(count)
        for (i in 0 until count) {
            val rel = buf.getInt(poolOff + 28 + i * 4)
            var pos = base + rel
            if (isUtf8) {
                val u16Len = data[pos].toInt() and 0xFF
                pos += if ((u16Len and 0x80) != 0) 2 else 1
                var byteLen = data[pos].toInt() and 0xFF
                pos++
                if ((byteLen and 0x80) != 0) {
                    byteLen = ((byteLen and 0x7F) shl 8) or (data[pos].toInt() and 0xFF)
                    pos++
                }
                out.add(String(data, pos, byteLen, Charsets.UTF_8))
            } else {
                var charLen = buf.getShort(pos).toInt() and 0xFFFF
                pos += 2
                if ((charLen and 0x8000) != 0) {
                    val low = buf.getShort(pos).toInt() and 0xFFFF
                    pos += 2
                    charLen = ((charLen and 0x7FFF) shl 16) or low
                }
                out.add(String(data, pos, charLen * 2, Charsets.UTF_16LE))
            }
        }
        return out
    }

    private fun appendStringToPool(
        data: ByteArray,
        poolOff: Int,
        poolSize: Int,
        value: String
    ): Pair<ByteArray, Int>? {
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = buf.getShort(poolOff + 2).toInt() and 0xFFFF
        if (headerSize != 28) return null
        val oldCount = buf.getInt(poolOff + 8)
        val styleCount = buf.getInt(poolOff + 12)
        val oldFlags = buf.getInt(poolOff + 16) and STRING_POOL_SORTED_FLAG.inv()
        val isUtf8 = (oldFlags and STRING_POOL_UTF8_FLAG) != 0
        val oldStringsStart = buf.getInt(poolOff + 20)
        val oldStylesStart = buf.getInt(poolOff + 24)

        val oldStringOffsets = data.copyOfRange(poolOff + 28, poolOff + 28 + oldCount * 4)
        val oldStyleOffsets = if (styleCount > 0) {
            data.copyOfRange(poolOff + 28 + oldCount * 4, poolOff + 28 + oldCount * 4 + styleCount * 4)
        } else ByteArray(0)

        val oldStringsEnd = if (styleCount > 0 && oldStylesStart > 0) poolOff + oldStylesStart else poolOff + poolSize
        val oldStringsData = data.copyOfRange(poolOff + oldStringsStart, oldStringsEnd)
        val oldStylesData = if (styleCount > 0 && oldStylesStart > 0) {
            data.copyOfRange(poolOff + oldStylesStart, poolOff + poolSize)
        } else ByteArray(0)

        val encoded = encodePoolString(value, isUtf8)
        val newRelOffset = oldStringsData.size
        val newStringsData = ByteArrayOutputStream(oldStringsData.size + encoded.size + 4).apply {
            write(oldStringsData)
            write(encoded)
            while (size() % 4 != 0) write(0)
        }.toByteArray()

        val newCount = oldCount + 1
        val newStringsStart = 28 + newCount * 4 + styleCount * 4
        val newStylesStart = if (styleCount > 0) newStringsStart + newStringsData.size else 0
        val newChunkSize = newStringsStart + newStringsData.size + oldStylesData.size

        val out = ByteArrayOutputStream(newChunkSize).apply {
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
            write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(newRelOffset).array())
            write(oldStyleOffsets)
            write(newStringsData)
            write(oldStylesData)
        }.toByteArray()
        return out to oldCount
    }

    private fun encodePoolString(value: String, isUtf8: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        if (isUtf8) {
            val utf8 = value.toByteArray(Charsets.UTF_8)
            writeUtf8Len(out, value.length)
            writeUtf8Len(out, utf8.size)
            out.write(utf8)
            out.write(0)
        } else {
            out.write(ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(value.length.toShort()).array())
            out.write(value.toByteArray(Charsets.UTF_16LE))
            out.write(0)
            out.write(0)
        }
        return out.toByteArray()
    }

    private fun writeUtf8Len(out: ByteArrayOutputStream, len: Int) {
        if (len < 0x80) out.write(len) else {
            out.write(((len ushr 8) and 0x7F) or 0x80)
            out.write(len and 0xFF)
        }
    }

    private fun replaceRange(source: ByteArray, start: Int, oldLen: Int, replacement: ByteArray): ByteArray {
        return ByteArrayOutputStream(source.size - oldLen + replacement.size).apply {
            write(source, 0, start)
            write(replacement)
            write(source, start + oldLen, source.size - (start + oldLen))
        }.toByteArray()
    }

    internal fun verifyArscChunks(bytes: ByteArray): Boolean {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 12) return false
        if ((buf.getShort(0).toInt() and 0xFFFF) != RES_TABLE_TYPE) return false
        val total = buf.getInt(4)
        if (total != bytes.size) return false
        var off = buf.getShort(2).toInt() and 0xFFFF
        while (off < bytes.size) {
            if (off + 8 > bytes.size) return false
            val size = buf.getInt(off + 4)
            if (size < 8 || off + size > bytes.size) return false
            off += size
        }
        return off == bytes.size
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
