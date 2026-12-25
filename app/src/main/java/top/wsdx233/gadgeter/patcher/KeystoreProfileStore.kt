package top.wsdx233.gadgeter.patcher

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPublicKey
import java.util.Date
import java.util.UUID

/**
 * Pure-JVM store for multi-identity PKCS12/JKS/BKS signing profiles, in-app
 * RSA 2048/4096 PKCS12 generation, and per-package signing identity bindings.
 *
 * Uses a simple escaped TSV file format so it has zero Android/org.json dependencies
 * and can be unit-tested directly on the JVM.
 */
object KeystoreProfileStore {

    const val DEFAULT_PROFILE_ID = "default"
    const val SOURCE_GENERATED = "generated"
    const val SOURCE_IMPORTED = "imported"

    private const val PROFILES_SUBDIR = "profiles"
    private const val PROFILES_DB_FILE = "profiles.db"
    private const val BINDINGS_DB_FILE = "bindings.db"
    private const val DB_HEADER = "#gadgeter_ks_profiles_v1"
    private const val BINDINGS_HEADER = "#gadgeter_ks_bindings_v1"

    data class GeneratedKeySpec(
        val label: String,
        val alias: String,
        val commonName: String,
        val organization: String = "",
        val country: String = "",
        val keySizeBits: Int = 2048,
        val validityYears: Int = 25,
        val password: String
    )

    data class SigningProfile(
        val id: String,
        val label: String,
        val fileName: String,
        val storeType: String,
        val storePassword: String,
        val alias: String,
        val keyPassword: String,
        val subjectDn: String,
        val keySizeBits: Int,
        val sha1: String,
        val sha256: String,
        val validUntilMillis: Long,
        val source: String,
        val createdAtMillis: Long
    )

    data class PackageBinding(
        val packageName: String,
        val profileId: String
    )

    data class ResolvedIdentity(
        val profileId: String,
        val label: String,
        val alias: String,
        val privateKey: PrivateKey,
        val certificate: X509Certificate,
        val matchedBindingPackage: String? = null
    )

    fun sanitizeDnValue(raw: String): String =
        raw.trim()
            .replace(",", " ")
            .replace("=", " ")
            .replace(";", " ")
            .replace("\n", " ")
            .replace("\r", " ")
            .trim()

    fun buildX500Dn(commonName: String, organization: String, country: String): String {
        val cn = sanitizeDnValue(commonName).ifBlank { "Gadgeter User" }
        val o = sanitizeDnValue(organization)
        val c = sanitizeDnValue(country).uppercase().filter { it in 'A'..'Z' }.take(2)
        return buildList {
            add("CN=$cn")
            if (o.isNotBlank()) add("O=$o")
            if (c.length == 2) add("C=$c")
        }.joinToString(", ")
    }

    fun generateRandomPassword(length: Int = 18): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789"
        val rnd = SecureRandom()
        return buildString(length) {
            repeat(length) {
                append(alphabet[rnd.nextInt(alphabet.length)])
            }
        }
    }

    fun validateSpec(spec: GeneratedKeySpec): String? {
        if (spec.label.trim().isEmpty()) return "Profile name is required."
        if (spec.commonName.trim().isEmpty()) return "Common Name (CN) is required."
        if (spec.alias.trim().isEmpty()) return "Key alias is required."
        if (spec.keySizeBits !in setOf(2048, 4096)) return "Key size must be 2048 or 4096 bits."
        if (spec.validityYears !in 1..50) return "Validity must be between 1 and 50 years."
        if (spec.password.length < 6) return "Password must be at least 6 characters."
        val c = spec.country.trim()
        if (c.isNotEmpty() && !c.matches(Regex("^[A-Za-z]{2}$"))) {
            return "Country code must be 2 letters (e.g. US, SA, CN)."
        }
        return null
    }

    /**
     * Generates a fresh RSA keypair and self-signed X.509v3 certificate, writing it
     * atomically as a PKCS12 keystore file.
     */
    fun generatePkcs12File(outFile: File, spec: GeneratedKeySpec): Result<Triple<PrivateKey, X509Certificate, String>> {
        validateSpec(spec)?.let { return Result.failure(IllegalArgumentException(it)) }
        return try {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(spec.keySizeBits, SecureRandom())
            val keyPair = kpg.generateKeyPair()

            val dnString = buildX500Dn(spec.commonName, spec.organization, spec.country)
            val issuer = X500Name(dnString)
            val now = System.currentTimeMillis()
            val serial = BigInteger(128, SecureRandom()).abs().add(BigInteger.ONE)
            val notBefore = Date(now - 86_400_000L)
            val notAfter = Date(now + 86_400_000L * 365L * spec.validityYears.toLong())

            val certBuilder = JcaX509v3CertificateBuilder(
                issuer, serial, notBefore, notAfter, issuer, keyPair.public
            )
            val signer = JcaContentSignerBuilder("SHA256WithRSAEncryption").build(keyPair.private)
            val certHolder = certBuilder.build(signer)
            val cert = JcaX509CertificateConverter().getCertificate(certHolder)

            val alias = spec.alias.trim()
            val passChars = spec.password.toCharArray()
            val ks = KeyStore.getInstance("PKCS12")
            ks.load(null, null)
            ks.setKeyEntry(alias, keyPair.private, passChars, arrayOf(cert))

            outFile.parentFile?.mkdirs()
            val tmpFile = File(outFile.parentFile, "${outFile.name}.tmp")
            FileOutputStream(tmpFile).use { ks.store(it, passChars) }
            if (outFile.exists()) outFile.delete()
            if (!tmpFile.renameTo(outFile)) {
                tmpFile.copyTo(outFile, overwrite = true)
                tmpFile.delete()
            }
            Result.success(Triple(keyPair.private, cert, dnString))
        } catch (e: Exception) {
            Result.failure(IllegalStateException(e.message ?: "Failed to generate PKCS12 keystore.", e))
        }
    }

    fun generateAndSaveProfile(signingDir: File, spec: GeneratedKeySpec): Result<SigningProfile> {
        validateSpec(spec)?.let { return Result.failure(IllegalArgumentException(it)) }
        val profilesDir = File(signingDir, PROFILES_SUBDIR).apply { mkdirs() }
        val id = "ks_" + UUID.randomUUID().toString().replace("-", "").take(12)
        val fileName = "$id.p12"
        val destFile = File(profilesDir, fileName)

        val generated = generatePkcs12File(destFile, spec).getOrElse {
            destFile.delete()
            return Result.failure(it)
        }
        val (_, cert, dnString) = generated
        val profile = SigningProfile(
            id = id,
            label = spec.label.trim(),
            fileName = fileName,
            storeType = "PKCS12",
            storePassword = spec.password,
            alias = spec.alias.trim(),
            keyPassword = spec.password,
            subjectDn = dnString,
            keySizeBits = certKeySizeBits(cert),
            sha1 = certFingerprint(cert, "SHA-1"),
            sha256 = certFingerprint(cert, "SHA-256"),
            validUntilMillis = cert.notAfter.time,
            source = SOURCE_GENERATED,
            createdAtMillis = System.currentTimeMillis()
        )
        val current = listProfiles(signingDir).toMutableList()
        current.add(0, profile)
        writeProfiles(signingDir, current)
        return Result.success(profile)
    }

    fun importAndSaveProfile(
        signingDir: File,
        sourceFile: File,
        displayName: String,
        storeType: String,
        storePassword: String,
        alias: String,
        keyPassword: String,
        existingId: String? = null
    ): Result<SigningProfile> {
        return try {
            val loaded = loadKeyEntry(sourceFile, storeType, storePassword.toCharArray(), alias, keyPassword.toCharArray())
                ?: return Result.failure(IllegalArgumentException("Alias \"$alias\" does not contain a valid private key and certificate."))
            val (_, cert) = loaded

            val profilesDir = File(signingDir, PROFILES_SUBDIR).apply { mkdirs() }
            val id = existingId?.takeIf { it.isNotBlank() }
                ?: ("ks_" + UUID.randomUUID().toString().replace("-", "").take(12))
            val ext = displayName.substringAfterLast('.', "p12").lowercase()
                .takeIf { it in setOf("p12", "pfx", "jks", "bks") } ?: "p12"
            val fileName = "$id.$ext"
            val destFile = File(profilesDir, fileName)
            val tmpFile = File(profilesDir, "$fileName.tmp")
            sourceFile.copyTo(tmpFile, overwrite = true)
            if (destFile.exists()) destFile.delete()
            if (!tmpFile.renameTo(destFile)) {
                tmpFile.copyTo(destFile, overwrite = true)
                tmpFile.delete()
            }

            val profile = SigningProfile(
                id = id,
                label = displayName.trim().ifBlank { alias },
                fileName = fileName,
                storeType = storeType,
                storePassword = storePassword,
                alias = alias,
                keyPassword = keyPassword,
                subjectDn = cert.subjectX500Principal?.name.orEmpty(),
                keySizeBits = certKeySizeBits(cert),
                sha1 = certFingerprint(cert, "SHA-1"),
                sha256 = certFingerprint(cert, "SHA-256"),
                validUntilMillis = cert.notAfter.time,
                source = SOURCE_IMPORTED,
                createdAtMillis = System.currentTimeMillis()
            )
            val current = listProfiles(signingDir).filterNot { it.id == id }.toMutableList()
            current.add(0, profile)
            writeProfiles(signingDir, current)
            Result.success(profile)
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException(e.message ?: "Failed to import keystore profile.", e))
        }
    }

    fun getProfileFile(signingDir: File, profile: SigningProfile): File =
        File(File(signingDir, PROFILES_SUBDIR), profile.fileName)

    fun listProfiles(signingDir: File): List<SigningProfile> {
        val dbFile = File(signingDir, PROFILES_DB_FILE)
        if (!dbFile.exists()) return emptyList()
        val result = mutableListOf<SigningProfile>()
        val profilesDir = File(signingDir, PROFILES_SUBDIR)
        runCatching {
            dbFile.readLines(Charsets.UTF_8).forEach { rawLine ->
                if (rawLine.isBlank() || rawLine.startsWith("#")) return@forEach
                val parts = rawLine.split('\t')
                if (parts.size < 14) return@forEach
                val fileName = unescape(parts[2])
                if (!File(profilesDir, fileName).exists()) return@forEach
                result.add(
                    SigningProfile(
                        id = unescape(parts[0]),
                        label = unescape(parts[1]),
                        fileName = fileName,
                        storeType = unescape(parts[3]),
                        storePassword = unescape(parts[4]),
                        alias = unescape(parts[5]),
                        keyPassword = unescape(parts[6]),
                        subjectDn = unescape(parts[7]),
                        keySizeBits = parts[8].toIntOrNull() ?: 2048,
                        sha1 = unescape(parts[9]),
                        sha256 = unescape(parts[10]),
                        validUntilMillis = parts[11].toLongOrNull() ?: 0L,
                        source = unescape(parts[12]),
                        createdAtMillis = parts[13].toLongOrNull() ?: 0L
                    )
                )
            }
        }
        return result
    }

    fun findProfile(signingDir: File, profileId: String): SigningProfile? =
        listProfiles(signingDir).firstOrNull { it.id == profileId }

    fun deleteProfile(signingDir: File, profileId: String): Boolean {
        val existing = listProfiles(signingDir)
        val target = existing.firstOrNull { it.id == profileId } ?: return false
        getProfileFile(signingDir, target).delete()
        writeProfiles(signingDir, existing.filterNot { it.id == profileId })
        // Remove any per-package bindings pointing to this deleted profile
        val bindings = listBindings(signingDir).filterNot { it.profileId == profileId }
        writeBindings(signingDir, bindings)
        return true
    }

    fun listBindings(signingDir: File): List<PackageBinding> {
        val file = File(signingDir, BINDINGS_DB_FILE)
        if (!file.exists()) return emptyList()
        val list = mutableListOf<PackageBinding>()
        runCatching {
            file.readLines(Charsets.UTF_8).forEach { rawLine ->
                if (rawLine.isBlank() || rawLine.startsWith("#")) return@forEach
                val parts = rawLine.split('\t')
                if (parts.size < 2) return@forEach
                val pkg = unescape(parts[0]).trim()
                val pid = unescape(parts[1]).trim()
                if (pkg.isNotEmpty() && pid.isNotEmpty()) {
                    list.add(PackageBinding(pkg, pid))
                }
            }
        }
        return list.sortedBy { it.packageName }
    }

    fun setBinding(signingDir: File, packageName: String, profileId: String): Result<PackageBinding> {
        val cleanPkg = packageName.trim()
        if (!cleanPkg.matches(Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$"))) {
            return Result.failure(IllegalArgumentException("Enter a valid package name (e.g. com.example.app)."))
        }
        if (profileId != DEFAULT_PROFILE_ID && findProfile(signingDir, profileId) == null) {
            return Result.failure(IllegalArgumentException("Selected signing profile no longer exists."))
        }
        val updated = listBindings(signingDir)
            .filterNot { it.packageName == cleanPkg }
            .toMutableList()
        val binding = PackageBinding(cleanPkg, profileId)
        updated.add(binding)
        writeBindings(signingDir, updated.sortedBy { it.packageName })
        return Result.success(binding)
    }

    fun removeBinding(signingDir: File, packageName: String): Boolean {
        val current = listBindings(signingDir)
        val filtered = current.filterNot { it.packageName == packageName.trim() }
        if (filtered.size == current.size) return false
        writeBindings(signingDir, filtered)
        return true
    }

    /**
     * Resolves which profile ID should be used for a given APK package.
     * Checks [packageName] first, then [fallbackPackageName] (e.g. pre-clone name),
     * then falls back to [activeProfileId].
     */
    fun resolveProfileIdForPackage(
        signingDir: File,
        packageName: String?,
        fallbackPackageName: String? = null,
        activeProfileId: String = DEFAULT_PROFILE_ID
    ): Pair<String, String?> {
        val bindings = listBindings(signingDir).associate { it.packageName to it.profileId }
        val profiles = listProfiles(signingDir).map { it.id }.toSet()

        fun isValidId(id: String): Boolean = id == DEFAULT_PROFILE_ID || id in profiles

        if (!packageName.isNullOrBlank()) {
            val bound = bindings[packageName]
            if (bound != null && isValidId(bound)) return bound to packageName
        }
        if (!fallbackPackageName.isNullOrBlank() && fallbackPackageName != packageName) {
            val bound = bindings[fallbackPackageName]
            if (bound != null && isValidId(bound)) return bound to fallbackPackageName
        }
        val effective = if (isValidId(activeProfileId)) activeProfileId else DEFAULT_PROFILE_ID
        return effective to null
    }

    fun loadKeyEntry(
        ksFile: File,
        storeType: String,
        storePassword: CharArray,
        alias: String,
        keyPassword: CharArray
    ): Pair<PrivateKey, X509Certificate>? {
        val ks = KeyStore.getInstance(storeType)
        FileInputStream(ksFile).use { ks.load(it, storePassword) }
        val key = ks.getKey(alias, keyPassword) as? PrivateKey ?: return null
        val cert = ks.getCertificate(alias) as? X509Certificate ?: return null
        return key to cert
    }

    fun certFingerprint(cert: X509Certificate, algorithm: String): String {
        val digest = MessageDigest.getInstance(algorithm).digest(cert.encoded)
        return digest.joinToString(":") { "%02X".format(it) }
    }

    fun certKeySizeBits(cert: X509Certificate): Int {
        return (cert.publicKey as? RSAPublicKey)?.modulus?.bitLength() ?: 2048
    }

    private fun writeProfiles(signingDir: File, profiles: List<SigningProfile>) {
        signingDir.mkdirs()
        val dbFile = File(signingDir, PROFILES_DB_FILE)
        val tmpFile = File(signingDir, "$PROFILES_DB_FILE.tmp")
        val content = buildString {
            appendLine(DB_HEADER)
            profiles.forEach { p ->
                append(escape(p.id)).append('\t')
                append(escape(p.label)).append('\t')
                append(escape(p.fileName)).append('\t')
                append(escape(p.storeType)).append('\t')
                append(escape(p.storePassword)).append('\t')
                append(escape(p.alias)).append('\t')
                append(escape(p.keyPassword)).append('\t')
                append(escape(p.subjectDn)).append('\t')
                append(p.keySizeBits).append('\t')
                append(escape(p.sha1)).append('\t')
                append(escape(p.sha256)).append('\t')
                append(p.validUntilMillis).append('\t')
                append(escape(p.source)).append('\t')
                append(p.createdAtMillis).append('\n')
            }
        }
        tmpFile.writeText(content, Charsets.UTF_8)
        if (dbFile.exists()) dbFile.delete()
        if (!tmpFile.renameTo(dbFile)) {
            tmpFile.copyTo(dbFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun writeBindings(signingDir: File, bindings: List<PackageBinding>) {
        signingDir.mkdirs()
        val dbFile = File(signingDir, BINDINGS_DB_FILE)
        val tmpFile = File(signingDir, "$BINDINGS_DB_FILE.tmp")
        val content = buildString {
            appendLine(BINDINGS_HEADER)
            bindings.forEach { b ->
                append(escape(b.packageName)).append('\t')
                append(escape(b.profileId)).append('\n')
            }
        }
        tmpFile.writeText(content, Charsets.UTF_8)
        if (dbFile.exists()) dbFile.delete()
        if (!tmpFile.renameTo(dbFile)) {
            tmpFile.copyTo(dbFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\n", "\\n")
            .replace("\r", "\\r")

    private fun unescape(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> out.append('\\')
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    else -> {
                        out.append(ch)
                        out.append(s[i + 1])
                    }
                }
                i += 2
            } else {
                out.append(ch)
                i++
            }
        }
        return out.toString()
    }
}
