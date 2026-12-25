package top.wsdx233.gadgeter.patcher

import android.content.Context
import android.util.Base64
import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import java.io.File
import java.io.FileOutputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Date

object ApkSignerUtil {

    private const val PREFS_NAME = "gadgeter_signer"
    private const val KEY_STORE_PASS = "ks_pass"
    private const val KEY_ACTIVE_MODE = "active_mode"
    private const val KEY_ACTIVE_PROFILE_ID = "active_profile_id"
    private const val KEY_CUSTOM_FILE = "custom_ks_file"
    private const val KEY_CUSTOM_DISPLAY_NAME = "custom_ks_name"
    private const val KEY_CUSTOM_TYPE = "custom_ks_type"
    private const val KEY_CUSTOM_STORE_PASS = "custom_ks_store_pass"
    private const val KEY_CUSTOM_ALIAS = "custom_ks_alias"
    private const val KEY_CUSTOM_KEY_PASS = "custom_ks_key_pass"

    const val MODE_DEFAULT = "default"
    const val MODE_CUSTOM = "custom"
    const val DEFAULT_PROFILE_ID = KeystoreProfileStore.DEFAULT_PROFILE_ID

    private const val DEFAULT_ALIAS = "gadgeter"
    private const val KEYSTORE_DIR = "signing"
    private const val DEFAULT_KEYSTORE_FILE = "gadgeter_signing.p12"

    @Volatile
    private var cachedProfileId: String? = null

    @Volatile
    private var cachedSigningIdentity: Pair<PrivateKey, X509Certificate>? = null

    data class VerificationResult(
        val isVerified: Boolean,
        val schemes: List<String> = emptyList(),
        val errors: List<String> = emptyList(),
        val warnings: List<String> = emptyList(),
        val v1Verified: Boolean = false,
        val v2Verified: Boolean = false,
        val v3Verified: Boolean = false,
        val v4Verified: Boolean = false,
        val signerCertSha256: String? = null,
        val signerSubjectDn: String? = null,
        val v4SupportedByApk: Boolean = false
    )

    data class SigningIdentityInfo(
        val mode: String,
        val profileId: String,
        val label: String,
        val alias: String,
        val subjectDn: String,
        val sha1: String,
        val sha256: String,
        val keySizeBits: Int,
        val hasCustomKeystore: Boolean,
        val customFileName: String?,
        val customAlias: String?,
        val validUntil: Date?
    )

    data class KeystoreSnapshot(
        val active: SigningIdentityInfo,
        val profiles: List<KeystoreProfileStore.SigningProfile>,
        val bindings: List<KeystoreProfileStore.PackageBinding>
    )

    fun signApk(context: Context, inputApk: File, outputApk: File, v4SignatureOutput: File? = null) {
        val identity = resolveIdentity(context.applicationContext, packageName = null, fallbackPackageName = null)
        signWithIdentity(inputApk, outputApk, identity.privateKey, identity.certificate, v4SignatureOutput)
    }

    /**
     * Signs an APK using the profile bound to [packageName] (or [fallbackPackageName]),
     * falling back to the globally active identity. Returns the resolved identity used.
     */
    fun signApkForPackage(
        context: Context,
        inputApk: File,
        outputApk: File,
        packageName: String?,
        fallbackPackageName: String? = null,
        v4SignatureOutput: File? = null
    ): KeystoreProfileStore.ResolvedIdentity {
        val identity = resolveIdentity(context.applicationContext, packageName, fallbackPackageName)
        signWithIdentity(inputApk, outputApk, identity.privateKey, identity.certificate, v4SignatureOutput)
        return identity
    }

    fun signApk(inputApk: File, outputApk: File, v4SignatureOutput: File? = null) {
        val (privateKey, cert) = cachedSigningIdentity ?: generateDefaultIdentityInMemory().also {
            cachedSigningIdentity = it
        }
        signWithIdentity(inputApk, outputApk, privateKey, cert, v4SignatureOutput)
    }

    fun verifyApk(apkFile: File, v4SignatureFile: File? = null): VerificationResult {
        return try {
            val builder = ApkVerifier.Builder(apkFile)
            val useV4 = v4SignatureFile != null && v4SignatureFile.exists() && v4SignatureFile.length() > 0L
            if (useV4) {
                builder.setV4SignatureFile(v4SignatureFile)
            }
            val result = builder.build().verify()
            val schemes = buildList {
                if (result.isVerifiedUsingV1Scheme) add("v1")
                if (result.isVerifiedUsingV2Scheme) add("v2")
                if (result.isVerifiedUsingV3Scheme) add("v3")
                if (result.isVerifiedUsingV4Scheme) add("v4")
            }
            val cert = result.signerCertificates.firstOrNull()
            val errors = result.errors.map { it.toString() }
            val warnings = result.warnings.map { it.toString() }
            VerificationResult(
                isVerified = result.isVerified,
                schemes = schemes,
                errors = errors,
                warnings = warnings,
                v1Verified = result.isVerifiedUsingV1Scheme,
                v2Verified = result.isVerifiedUsingV2Scheme,
                v3Verified = result.isVerifiedUsingV3Scheme,
                v4Verified = result.isVerifiedUsingV4Scheme,
                signerCertSha256 = cert?.let { KeystoreProfileStore.certFingerprint(it, "SHA-256") },
                signerSubjectDn = cert?.subjectX500Principal?.name,
                v4SupportedByApk = useV4 && result.isVerifiedUsingV4Scheme
            )
        } catch (e: Exception) {
            VerificationResult(
                isVerified = false,
                errors = listOf(e.message ?: "APK verification error")
            )
        }
    }

    fun getCertFingerprintSha256(context: Context): String {
        return try {
            val id = resolveIdentity(context.applicationContext, null, null)
            KeystoreProfileStore.certFingerprint(id.certificate, "SHA-256").take(23) + "…"
        } catch (_: Exception) {
            "unknown"
        }
    }

    fun getSigningSnapshot(context: Context): KeystoreSnapshot {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        val dir = signingDir(appCtx)
        val profiles = KeystoreProfileStore.listProfiles(dir)
        val bindings = KeystoreProfileStore.listBindings(dir)
        val active = getSigningInfo(appCtx)
        return KeystoreSnapshot(active = active, profiles = profiles, bindings = bindings)
    }

    fun getSigningInfo(context: Context): SigningIdentityInfo {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        val dir = signingDir(appCtx)
        val profiles = KeystoreProfileStore.listProfiles(dir)
        val resolved = resolveIdentity(appCtx, null, null)
        val matchedProfile = profiles.firstOrNull { it.id == resolved.profileId }
        val isCustom = matchedProfile != null
        val fallbackCustom = profiles.firstOrNull()

        return SigningIdentityInfo(
            mode = if (isCustom) MODE_CUSTOM else MODE_DEFAULT,
            profileId = resolved.profileId,
            label = resolved.label,
            alias = resolved.alias,
            subjectDn = resolved.certificate.subjectX500Principal?.name.orEmpty(),
            sha1 = KeystoreProfileStore.certFingerprint(resolved.certificate, "SHA-1"),
            sha256 = KeystoreProfileStore.certFingerprint(resolved.certificate, "SHA-256"),
            keySizeBits = KeystoreProfileStore.certKeySizeBits(resolved.certificate),
            hasCustomKeystore = profiles.isNotEmpty(),
            customFileName = matchedProfile?.fileName ?: fallbackCustom?.fileName,
            customAlias = matchedProfile?.alias ?: fallbackCustom?.alias,
            validUntil = resolved.certificate.notAfter
        )
    }

    fun getDefaultKeystoreFile(context: Context): File {
        val appCtx = context.applicationContext
        getOrCreateDefaultIdentity(appCtx)
        return File(signingDir(appCtx), DEFAULT_KEYSTORE_FILE)
    }

    fun getDefaultKeystorePassword(context: Context): String =
        String(getOrCreateStorePassword(context.applicationContext))

    fun getDefaultKeyAlias(): String = DEFAULT_ALIAS

    fun getProfileFile(context: Context, profile: KeystoreProfileStore.SigningProfile): File =
        KeystoreProfileStore.getProfileFile(signingDir(context.applicationContext), profile)

    fun listKeystoreAliases(file: File, storePassword: String): Result<Pair<String, List<String>>> {
        val types = candidateStoreTypes(file.name)
        var lastError: Exception? = null
        var sawUnsupportedType = false

        for (type in types) {
            try {
                val keyStore = KeyStore.getInstance(type)
                file.inputStream().use { input ->
                    keyStore.load(input, storePassword.toCharArray())
                }
                val aliases = keyStore.aliases().toList()
                    .filter { keyStore.isKeyEntry(it) }
                if (aliases.isNotEmpty()) {
                    return Result.success(type to aliases)
                }
                lastError = IllegalStateException("No private key entry found in keystore ($type).")
            } catch (e: java.security.KeyStoreException) {
                sawUnsupportedType = true
                lastError = e
            } catch (e: Exception) {
                lastError = e
            }
        }

        val message = if (sawUnsupportedType && file.name.endsWith(".jks", ignoreCase = true)) {
            "This Android runtime does not support JKS directly. Convert it to PKCS12 (.p12) with keytool."
        } else {
            lastError?.message ?: "Unable to read keystore file."
        }
        return Result.failure(IllegalArgumentException(message))
    }

    @Synchronized
    fun generateAndActivateProfile(
        context: Context,
        spec: KeystoreProfileStore.GeneratedKeySpec,
        activate: Boolean = true
    ): Result<KeystoreProfileStore.SigningProfile> {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        val profile = KeystoreProfileStore.generateAndSaveProfile(signingDir(appCtx), spec)
            .getOrElse { return Result.failure(it) }
        if (activate) {
            setActiveProfile(appCtx, profile.id)
        }
        return Result.success(profile)
    }

    @Synchronized
    fun importCustomKeystore(
        context: Context,
        sourceFile: File,
        displayName: String,
        storePassword: String,
        alias: String,
        keyPassword: String
    ): Result<SigningIdentityInfo> {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        val effectiveAlias = alias.trim()
        val effectiveKeyPass = if (keyPassword.isEmpty()) storePassword else keyPassword

        val detected = listKeystoreAliases(sourceFile, storePassword)
        val (storeType, availableAliases) = detected.getOrElse { return Result.failure(it) }

        val targetAlias = if (effectiveAlias.isBlank()) {
            availableAliases.firstOrNull()
                ?: return Result.failure(IllegalArgumentException("No key alias found in keystore."))
        } else {
            availableAliases.firstOrNull { it.equals(effectiveAlias, ignoreCase = true) }
                ?: return Result.failure(
                    IllegalArgumentException("Alias \"$effectiveAlias\" not found. Available: ${availableAliases.joinToString(", ")}")
                )
        }

        val profile = KeystoreProfileStore.importAndSaveProfile(
            signingDir = signingDir(appCtx),
            sourceFile = sourceFile,
            displayName = displayName,
            storeType = storeType,
            storePassword = storePassword,
            alias = targetAlias,
            keyPassword = effectiveKeyPass
        ).getOrElse { return Result.failure(it) }

        setActiveProfile(appCtx, profile.id)
        return Result.success(getSigningInfo(appCtx))
    }

    @Synchronized
    fun setActiveProfile(context: Context, profileId: String): Result<SigningIdentityInfo> {
        val appCtx = context.applicationContext
        val dir = signingDir(appCtx)
        if (profileId != DEFAULT_PROFILE_ID && KeystoreProfileStore.findProfile(dir, profileId) == null) {
            return Result.failure(IllegalStateException("Selected keystore profile not found."))
        }
        val mode = if (profileId == DEFAULT_PROFILE_ID) MODE_DEFAULT else MODE_CUSTOM
        appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putString(KEY_ACTIVE_PROFILE_ID, profileId)
            .putString(KEY_ACTIVE_MODE, mode)
            .apply()
        cachedProfileId = null
        cachedSigningIdentity = null
        return Result.success(getSigningInfo(appCtx))
    }

    @Synchronized
    fun setActiveMode(context: Context, useCustom: Boolean): Result<SigningIdentityInfo> {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        if (!useCustom) return setActiveProfile(appCtx, DEFAULT_PROFILE_ID)
        val firstCustom = KeystoreProfileStore.listProfiles(signingDir(appCtx)).firstOrNull()
            ?: return Result.failure(IllegalStateException("No custom keystore profile saved."))
        return setActiveProfile(appCtx, firstCustom.id)
    }

    @Synchronized
    fun deleteProfile(context: Context, profileId: String): Boolean {
        val appCtx = context.applicationContext
        val removed = KeystoreProfileStore.deleteProfile(signingDir(appCtx), profileId)
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val activeId = prefs.getString(KEY_ACTIVE_PROFILE_ID, DEFAULT_PROFILE_ID) ?: DEFAULT_PROFILE_ID
        if (removed && activeId == profileId) {
            prefs.edit()
                .putString(KEY_ACTIVE_PROFILE_ID, DEFAULT_PROFILE_ID)
                .putString(KEY_ACTIVE_MODE, MODE_DEFAULT)
                .apply()
            cachedProfileId = null
            cachedSigningIdentity = null
        }
        return removed
    }

    @Synchronized
    fun removeCustomKeystore(context: Context) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val dir = signingDir(appCtx)
        val activeId = prefs.getString(KEY_ACTIVE_PROFILE_ID, DEFAULT_PROFILE_ID) ?: DEFAULT_PROFILE_ID
        if (activeId != DEFAULT_PROFILE_ID) {
            KeystoreProfileStore.deleteProfile(dir, activeId)
        } else {
            KeystoreProfileStore.listProfiles(dir).forEach { KeystoreProfileStore.deleteProfile(dir, it.id) }
        }
        clearLegacyCustomPrefs(appCtx)
        prefs.edit()
            .putString(KEY_ACTIVE_PROFILE_ID, DEFAULT_PROFILE_ID)
            .putString(KEY_ACTIVE_MODE, MODE_DEFAULT)
            .apply()
        cachedProfileId = null
        cachedSigningIdentity = null
    }

    fun setPackageBinding(context: Context, packageName: String, profileId: String): Result<KeystoreProfileStore.PackageBinding> {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        return KeystoreProfileStore.setBinding(signingDir(appCtx), packageName, profileId)
    }

    fun removePackageBinding(context: Context, packageName: String): Boolean {
        return KeystoreProfileStore.removeBinding(signingDir(context.applicationContext), packageName)
    }

    @Synchronized
    fun resolveIdentity(
        context: Context,
        packageName: String?,
        fallbackPackageName: String? = null
    ): KeystoreProfileStore.ResolvedIdentity {
        val appCtx = context.applicationContext
        migrateLegacyCustomIfNeeded(appCtx)
        val dir = signingDir(appCtx)
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val storedActiveId = prefs.getString(KEY_ACTIVE_PROFILE_ID, null)
            ?: if (prefs.getString(KEY_ACTIVE_MODE, MODE_DEFAULT) == MODE_CUSTOM) {
                KeystoreProfileStore.listProfiles(dir).firstOrNull()?.id ?: DEFAULT_PROFILE_ID
            } else {
                DEFAULT_PROFILE_ID
            }

        val (targetProfileId, matchedPkg) = KeystoreProfileStore.resolveProfileIdForPackage(
            signingDir = dir,
            packageName = packageName,
            fallbackPackageName = fallbackPackageName,
            activeProfileId = storedActiveId
        )

        if (targetProfileId != DEFAULT_PROFILE_ID) {
            val profile = KeystoreProfileStore.findProfile(dir, targetProfileId)
            if (profile != null) {
                val loaded = if (cachedProfileId == profile.id && cachedSigningIdentity != null) {
                    cachedSigningIdentity
                } else {
                    runCatching {
                        KeystoreProfileStore.loadKeyEntry(
                            ksFile = KeystoreProfileStore.getProfileFile(dir, profile),
                            storeType = profile.storeType,
                            storePassword = profile.storePassword.toCharArray(),
                            alias = profile.alias,
                            keyPassword = profile.keyPassword.toCharArray()
                        )
                    }.getOrNull()
                }
                if (loaded != null) {
                    if (matchedPkg == null) {
                        cachedProfileId = profile.id
                        cachedSigningIdentity = loaded
                    }
                    return KeystoreProfileStore.ResolvedIdentity(
                        profileId = profile.id,
                        label = profile.label,
                        alias = profile.alias,
                        privateKey = loaded.first,
                        certificate = loaded.second,
                        matchedBindingPackage = matchedPkg
                    )
                }
            }
        }

        val defaultId = if (cachedProfileId == DEFAULT_PROFILE_ID && cachedSigningIdentity != null) {
            cachedSigningIdentity!!
        } else {
            getOrCreateDefaultIdentity(appCtx).also {
                cachedProfileId = DEFAULT_PROFILE_ID
                cachedSigningIdentity = it
            }
        }
        return KeystoreProfileStore.ResolvedIdentity(
            profileId = DEFAULT_PROFILE_ID,
            label = "Gadgeter Default",
            alias = DEFAULT_ALIAS,
            privateKey = defaultId.first,
            certificate = defaultId.second,
            matchedBindingPackage = matchedPkg
        )
    }

    private fun signingDir(context: Context): File =
        File(context.filesDir, KEYSTORE_DIR).apply { mkdirs() }

    @Synchronized
    private fun migrateLegacyCustomIfNeeded(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val legacyFileName = prefs.getString(KEY_CUSTOM_FILE, null) ?: return
        val dir = signingDir(context)
        val legacyFile = File(dir, legacyFileName)
        if (!legacyFile.exists() || legacyFile.length() == 0L) {
            clearLegacyCustomPrefs(context)
            return
        }
        val existing = KeystoreProfileStore.listProfiles(dir)
        val legacyAlias = prefs.getString(KEY_CUSTOM_ALIAS, "").orEmpty()
        val legacyName = prefs.getString(KEY_CUSTOM_DISPLAY_NAME, legacyFileName).orEmpty()
        val legacyType = prefs.getString(KEY_CUSTOM_TYPE, "PKCS12") ?: "PKCS12"
        val legacyStorePass = prefs.getString(KEY_CUSTOM_STORE_PASS, "").orEmpty()
        val legacyKeyPass = prefs.getString(KEY_CUSTOM_KEY_PASS, legacyStorePass).orEmpty()

        val migrated = if (existing.isEmpty()) {
            KeystoreProfileStore.importAndSaveProfile(
                signingDir = dir,
                sourceFile = legacyFile,
                displayName = legacyName,
                storeType = legacyType,
                storePassword = legacyStorePass,
                alias = legacyAlias,
                keyPassword = legacyKeyPass
            ).getOrNull()
        } else {
            null
        }
        if (migrated != null && prefs.getString(KEY_ACTIVE_MODE, MODE_DEFAULT) == MODE_CUSTOM) {
            prefs.edit().putString(KEY_ACTIVE_PROFILE_ID, migrated.id).apply()
        }
        legacyFile.delete()
        clearLegacyCustomPrefs(context)
    }

    private fun clearLegacyCustomPrefs(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .remove(KEY_CUSTOM_FILE)
            .remove(KEY_CUSTOM_DISPLAY_NAME)
            .remove(KEY_CUSTOM_TYPE)
            .remove(KEY_CUSTOM_STORE_PASS)
            .remove(KEY_CUSTOM_ALIAS)
            .remove(KEY_CUSTOM_KEY_PASS)
            .apply()
    }

    private fun candidateStoreTypes(fileName: String): List<String> {
        return when {
            fileName.endsWith(".bks", ignoreCase = true) -> listOf("BKS", "PKCS12")
            fileName.endsWith(".jks", ignoreCase = true) -> listOf("JKS", "PKCS12", "BKS")
            else -> listOf("PKCS12", "JKS", "BKS")
        }
    }

    private fun signWithIdentity(
        inputApk: File,
        outputApk: File,
        privateKey: PrivateKey,
        cert: X509Certificate,
        v4SignatureOutput: File? = null
    ) {
        val signerConfig = ApkSigner.SignerConfig.Builder(
            "GADGETER",
            privateKey,
            listOf(cert)
        ).build()

        val builder = ApkSigner.Builder(listOf(signerConfig))
            .setCreatedBy("Gadgeter")
            .setInputApk(inputApk)
            .setOutputApk(outputApk)
            .setV1SigningEnabled(true)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)

        if (v4SignatureOutput != null) {
            v4SignatureOutput.parentFile?.mkdirs()
            builder.setV4SigningEnabled(true)
            builder.setV4SignatureOutputFile(v4SignatureOutput)
        }
        builder.build().sign()
    }

    @Synchronized
    private fun getOrCreateDefaultIdentity(context: Context): Pair<PrivateKey, X509Certificate> {
        val dir = signingDir(context)
        val ksFile = File(dir, DEFAULT_KEYSTORE_FILE)
        val password = getOrCreateStorePassword(context)

        if (ksFile.exists()) {
            try {
                val loaded = KeystoreProfileStore.loadKeyEntry(ksFile, "PKCS12", password, DEFAULT_ALIAS, password)
                if (loaded != null) {
                    return loaded
                }
            } catch (_: Exception) {
                ksFile.delete()
            }
        }

        val generated = generateDefaultIdentityInMemory()
        saveDefaultKeystore(ksFile, password, generated.first, generated.second)
        return generated
    }

    private fun getOrCreateStorePassword(context: Context): CharArray {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existing = prefs.getString(KEY_STORE_PASS, null)
        if (!existing.isNullOrBlank()) {
            return existing.toCharArray()
        }
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val generated = Base64.encodeToString(bytes, Base64.NO_WRAP)
        prefs.edit().putString(KEY_STORE_PASS, generated).apply()
        return generated.toCharArray()
    }

    private fun saveDefaultKeystore(
        ksFile: File,
        password: CharArray,
        privateKey: PrivateKey,
        cert: X509Certificate
    ) {
        val keyStore = KeyStore.getInstance("PKCS12")
        keyStore.load(null, null)
        keyStore.setKeyEntry(DEFAULT_ALIAS, privateKey, password, arrayOf(cert))
        val tmpFile = File(ksFile.parentFile, "${ksFile.name}.tmp")
        FileOutputStream(tmpFile).use { output ->
            keyStore.store(output, password)
        }
        if (ksFile.exists()) ksFile.delete()
        if (!tmpFile.renameTo(ksFile)) {
            tmpFile.copyTo(ksFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun generateDefaultIdentityInMemory(): Pair<PrivateKey, X509Certificate> {
        val tmpSpec = KeystoreProfileStore.GeneratedKeySpec(
            label = "Gadgeter Default",
            alias = DEFAULT_ALIAS,
            commonName = "Gadgeter",
            keySizeBits = 2048,
            validityYears = 25,
            password = KeystoreProfileStore.generateRandomPassword(20)
        )
        val tmp = File.createTempFile("gadgeter_default_", ".p12")
        return try {
            val res = KeystoreProfileStore.generatePkcs12File(tmp, tmpSpec).getOrThrow()
            res.first to res.second
        } finally {
            tmp.delete()
        }
    }
}
