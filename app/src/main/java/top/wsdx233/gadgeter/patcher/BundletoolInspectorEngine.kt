package top.wsdx233.gadgeter.patcher

import android.os.Build
import com.android.tools.build.bundletool.model.AppBundle
import java.io.File
import java.util.zip.ZipFile

/**
 * Powered by official Google Bundletool 1.18.3.
 * Inspects Android App Bundles (.aab), split APK containers (.apks / .xapk),
 * and standard standalone APKs with device-ABI compatibility checks.
 */
object BundletoolInspectorEngine {

    enum class PackageFormat {
        APK,
        AAB,
        SPLIT_ARCHIVE,
        UNKNOWN
    }

    data class BundleSummary(
        val format: PackageFormat,
        val formatLabel: String,
        val packageName: String,
        val moduleCount: Int,
        val featureModuleCount: Int,
        val assetModuleCount: Int,
        val targetedAbis: List<String>,
        val deviceAbiCompatible: Boolean,
        val bundletoolVersion: String? = null,
        val dexMergingEnabled: Boolean = false
    )

    fun detectFormatByEntries(entryNames: Collection<String>, fileName: String): PackageFormat {
        val lowerName = fileName.lowercase()
        val hasBundleConfig = entryNames.any { it == "BundleConfig.pb" }
        if (hasBundleConfig || lowerName.endsWith(".aab")) return PackageFormat.AAB

        val hasManifestJson = entryNames.any { it == "manifest.json" || it == "toc.pb" }
        val innerApkCount = entryNames.count { it.endsWith(".apk", ignoreCase = true) }
        if (hasManifestJson || innerApkCount >= 2 || lowerName.endsWith(".apks") || lowerName.endsWith(".xapk")) {
            return PackageFormat.SPLIT_ARCHIVE
        }
        if (entryNames.any { it == "AndroidManifest.xml" } || lowerName.endsWith(".apk")) {
            return PackageFormat.APK
        }
        return PackageFormat.UNKNOWN
    }

    fun isAbiSetCompatible(targetedAbis: Collection<String>, deviceAbis: Collection<String>): Boolean {
        if (targetedAbis.isEmpty()) return true // universal / pure-DEX
        val normalizedTargets = targetedAbis.map { it.lowercase() }.toSet()
        return deviceAbis.any { it.lowercase() in normalizedTargets }
    }

    fun inspect(
        file: File,
        fallbackPackageName: String = "",
        deviceAbis: List<String> = currentDeviceAbis()
    ): BundleSummary {
        return runCatching {
            ZipFile(file).use { zip ->
                val names = ArrayList<String>()
                val en = zip.entries()
                while (en.hasMoreElements()) {
                    names.add(en.nextElement().name)
                }
                val format = detectFormatByEntries(names, file.name)
                if (format == PackageFormat.AAB) {
                    val bundle = AppBundle.buildFromZip(zip)
                    val abis = names
                        .filter { it.contains("/lib/") && it.endsWith(".so", ignoreCase = true) }
                        .mapNotNull { path ->
                            val afterLib = path.substringAfter("/lib/", "")
                            afterLib.substringBefore('/').takeIf { it.isNotBlank() }
                        }
                        .distinct()
                        .sorted()
                    val btVersion = runCatching {
                        val cfg = bundle.javaClass.getMethod("getBundleConfig").invoke(bundle)
                        val bt = cfg?.javaClass?.getMethod("getBundletool")?.invoke(cfg)
                        bt?.javaClass?.getMethod("getVersion")?.invoke(bt) as? String
                    }.getOrNull()?.takeIf { it.isNotBlank() }
                    BundleSummary(
                        format = PackageFormat.AAB,
                        formatLabel = "AAB",
                        packageName = bundle.packageName.orEmpty().ifBlank { fallbackPackageName },
                        moduleCount = bundle.modules.size,
                        featureModuleCount = bundle.featureModules.size,
                        assetModuleCount = bundle.assetModules.size,
                        targetedAbis = abis,
                        deviceAbiCompatible = isAbiSetCompatible(abis, deviceAbis),
                        bundletoolVersion = btVersion,
                        dexMergingEnabled = bundle.dexMergingEnabled()
                    )
                } else {
                    val abis = names
                        .filter { it.startsWith("lib/") && it.endsWith(".so", ignoreCase = true) }
                        .mapNotNull { it.split('/').getOrNull(1) }
                        .distinct()
                        .sorted()
                    val splitApks = names.count { it.endsWith(".apk", ignoreCase = true) }
                    BundleSummary(
                        format = format,
                        formatLabel = when (format) {
                            PackageFormat.SPLIT_ARCHIVE -> "SPLIT"
                            PackageFormat.APK -> "APK"
                            else -> "BIN"
                        },
                        packageName = fallbackPackageName,
                        moduleCount = if (format == PackageFormat.SPLIT_ARCHIVE) splitApks.coerceAtLeast(1) else 1,
                        featureModuleCount = 0,
                        assetModuleCount = 0,
                        targetedAbis = abis,
                        deviceAbiCompatible = isAbiSetCompatible(abis, deviceAbis)
                    )
                }
            }
        }.getOrElse {
            BundleSummary(
                format = PackageFormat.UNKNOWN,
                formatLabel = "BIN",
                packageName = fallbackPackageName,
                moduleCount = 0,
                featureModuleCount = 0,
                assetModuleCount = 0,
                targetedAbis = emptyList(),
                deviceAbiCompatible = true
            )
        }
    }

    private fun currentDeviceAbis(): List<String> = runCatching {
        Build.SUPPORTED_ABIS?.toList().orEmpty()
    }.getOrDefault(emptyList())
}
