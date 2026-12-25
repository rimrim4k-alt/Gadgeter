package top.wsdx233.gadgeter.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import top.wsdx233.gadgeter.patcher.PatchEngine
import java.util.UUID

data class PatchProfile(
    val id: String,
    val name: String,
    val sourceType: Int,
    val fridaVersion: String,
    val soName: String,
    val archMode: Int,
    val selectedArchs: List<String>,
    val forceExtractNativeLibs: Boolean,
    val enableDebuggable: Boolean,
    val jsonConfig: String
)

data class PatchHistoryEntry(
    val id: String,
    val timestampMs: Long,
    val appLabel: String,
    val packageName: String,
    val versionName: String,
    val hookedClass: String,
    val hookMethod: String,
    val dexName: String,
    val injectedAbis: List<String>,
    val mergedSplitCount: Int,
    val signatureSchemes: List<String>,
    val verified: Boolean,
    val outputFileName: String,
    val fileSizeBytes: Long
)

object PatchStorage {

    private const val PREFS_NAME = "gadgeter_storage"
    private const val KEY_PROFILES = "patch_profiles_json"
    private const val KEY_HISTORY = "patch_history_json"
    private const val MAX_HISTORY = 50

    fun getProfiles(context: Context): List<PatchProfile> {
        val raw = prefs(context).getString(KEY_PROFILES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    add(
                        PatchProfile(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            sourceType = o.optInt("sourceType", 0),
                            fridaVersion = o.optString("fridaVersion", "17.7.3"),
                            soName = o.optString("soName", "libfrida-gadget.so"),
                            archMode = o.optInt("archMode", 0),
                            selectedArchs = jsonArrayToList(o.optJSONArray("selectedArchs")),
                            forceExtractNativeLibs = o.optBoolean("forceExtractNativeLibs", true),
                            enableDebuggable = o.optBoolean("enableDebuggable", false),
                            jsonConfig = o.optString("jsonConfig", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveProfile(context: Context, profile: PatchProfile): List<PatchProfile> {
        val current = getProfiles(context).toMutableList()
        val withId = if (profile.id.isBlank()) profile.copy(id = UUID.randomUUID().toString()) else profile
        val existingIdx = current.indexOfFirst { it.id == withId.id || it.name.equals(withId.name, ignoreCase = true) }
        if (existingIdx >= 0) {
            current[existingIdx] = withId
        } else {
            current.add(0, withId)
        }
        persistProfiles(context, current)
        return current
    }

    fun deleteProfile(context: Context, profileId: String): List<PatchProfile> {
        val updated = getProfiles(context).filterNot { it.id == profileId }
        persistProfiles(context, updated)
        return updated
    }

    private fun persistProfiles(context: Context, profiles: List<PatchProfile>) {
        val array = JSONArray()
        profiles.forEach { p ->
            array.put(
                JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("sourceType", p.sourceType)
                    put("fridaVersion", p.fridaVersion)
                    put("soName", p.soName)
                    put("archMode", p.archMode)
                    put("selectedArchs", JSONArray(p.selectedArchs))
                    put("forceExtractNativeLibs", p.forceExtractNativeLibs)
                    put("enableDebuggable", p.enableDebuggable)
                    put("jsonConfig", p.jsonConfig)
                }
            )
        }
        prefs(context).edit().putString(KEY_PROFILES, array.toString()).apply()
    }

    fun getHistory(context: Context): List<PatchHistoryEntry> {
        val raw = prefs(context).getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    add(
                        PatchHistoryEntry(
                            id = o.optString("id"),
                            timestampMs = o.optLong("timestampMs", 0L),
                            appLabel = o.optString("appLabel"),
                            packageName = o.optString("packageName"),
                            versionName = o.optString("versionName"),
                            hookedClass = o.optString("hookedClass"),
                            hookMethod = o.optString("hookMethod"),
                            dexName = o.optString("dexName"),
                            injectedAbis = jsonArrayToList(o.optJSONArray("injectedAbis")),
                            mergedSplitCount = o.optInt("mergedSplitCount", 0),
                            signatureSchemes = jsonArrayToList(o.optJSONArray("signatureSchemes")),
                            verified = o.optBoolean("verified", false),
                            outputFileName = o.optString("outputFileName"),
                            fileSizeBytes = o.optLong("fileSizeBytes", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordReport(context: Context, report: PatchEngine.PatchReport) {
        val entry = PatchHistoryEntry(
            id = UUID.randomUUID().toString(),
            timestampMs = System.currentTimeMillis(),
            appLabel = report.appLabel,
            packageName = report.packageName,
            versionName = report.versionName,
            hookedClass = report.hookedClass,
            hookMethod = report.hookMethod,
            dexName = report.dexName,
            injectedAbis = report.injectedAbis,
            mergedSplitCount = report.mergedSplitCount,
            signatureSchemes = report.signatureSchemes,
            verified = report.verified,
            outputFileName = report.outputApk.name,
            fileSizeBytes = report.outputApk.length()
        )
        val updated = (listOf(entry) + getHistory(context)).take(MAX_HISTORY)
        val array = JSONArray()
        updated.forEach { e ->
            array.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("timestampMs", e.timestampMs)
                    put("appLabel", e.appLabel)
                    put("packageName", e.packageName)
                    put("versionName", e.versionName)
                    put("hookedClass", e.hookedClass)
                    put("hookMethod", e.hookMethod)
                    put("dexName", e.dexName)
                    put("injectedAbis", JSONArray(e.injectedAbis))
                    put("mergedSplitCount", e.mergedSplitCount)
                    put("signatureSchemes", JSONArray(e.signatureSchemes))
                    put("verified", e.verified)
                    put("outputFileName", e.outputFileName)
                    put("fileSizeBytes", e.fileSizeBytes)
                }
            )
        }
        prefs(context).edit().putString(KEY_HISTORY, array.toString()).apply()
    }

    fun getLatestReport(context: Context): PatchHistoryEntry? = getHistory(context).firstOrNull()

    fun clearHistory(context: Context) {
        prefs(context).edit().remove(KEY_HISTORY).apply()
    }

    private fun jsonArrayToList(array: JSONArray?): List<String> {
        if (array == null) return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.optString(i)
                if (item.isNotBlank()) add(item)
            }
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
