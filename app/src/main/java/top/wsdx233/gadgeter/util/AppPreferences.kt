package top.wsdx233.gadgeter.util

import android.content.Context
import android.content.res.Configuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class ThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.key == key } ?: SYSTEM
    }
}

data class LanguageOption(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val countryCode: String
)

object AppPreferences {
    private const val PREFS_NAME = "gadgeter_settings"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_LANGUAGE = "app_language"
    private const val KEY_ONBOARDING_SEEN = "onboarding_seen"
    private const val KEY_PERMISSIONS_SETUP_SEEN = "permissions_setup_seen"
    private const val KEY_WORKSPACE_TREE_URI = "workspace_tree_uri"
    private const val KEY_DISMISSED_UPDATE_TAG = "dismissed_update_tag"
    private const val KEY_DEV_INSPECTOR = "dev_inspector_enabled"
    private const val KEY_SMART_AUTO_TUNE = "smart_auto_tune_enabled"

    val supportedLanguages: List<LanguageOption> = listOf(
        LanguageOption("system", "System Default", "Device language", "GLOBAL"),
        LanguageOption("ar", "العربية", "Arabic", "SA"),
        LanguageOption("en", "English", "English", "GB"),
        LanguageOption("zh", "中文", "Chinese", "CN"),
        LanguageOption("hi", "हिन्दी", "Hindi", "IN"),
        LanguageOption("id", "Bahasa Indonesia", "Indonesian", "ID"),
        LanguageOption("pt", "Português", "Portuguese", "PT"),
        LanguageOption("es", "Español", "Spanish", "ES"),
        LanguageOption("ja", "日本語", "Japanese", "JP"),
        LanguageOption("fr", "Français", "French", "FR"),
        LanguageOption("de", "Deutsch", "German", "DE"),
        LanguageOption("ru", "Русский", "Russian", "RU"),
        LanguageOption("tr", "Türkçe", "Turkish", "TR")
    )

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    private val _languageCode = MutableStateFlow("system")
    val languageCode: StateFlow<String> = _languageCode.asStateFlow()

    private val _onboardingSeen = MutableStateFlow(false)
    val onboardingSeen: StateFlow<Boolean> = _onboardingSeen.asStateFlow()

    private val _permissionsSetupSeen = MutableStateFlow(false)
    val permissionsSetupSeen: StateFlow<Boolean> = _permissionsSetupSeen.asStateFlow()

    private val _workspaceTreeUri = MutableStateFlow<String?>(null)
    val workspaceTreeUri: StateFlow<String?> = _workspaceTreeUri.asStateFlow()

    private val _devInspectorEnabled = MutableStateFlow(false)
    val devInspectorEnabled: StateFlow<Boolean> = _devInspectorEnabled.asStateFlow()

    private val _smartAutoTuneEnabled = MutableStateFlow(true)
    val smartAutoTuneEnabled: StateFlow<Boolean> = _smartAutoTuneEnabled.asStateFlow()

    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        _themeMode.value = ThemeMode.fromKey(prefs.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.key))
        _languageCode.value = prefs.getString(KEY_LANGUAGE, "system") ?: "system"
        _onboardingSeen.value = prefs.getBoolean(KEY_ONBOARDING_SEEN, false)
        _permissionsSetupSeen.value = prefs.getBoolean(KEY_PERMISSIONS_SETUP_SEEN, false)
        _workspaceTreeUri.value = prefs.getString(KEY_WORKSPACE_TREE_URI, null)
        _devInspectorEnabled.value = prefs.getBoolean(KEY_DEV_INSPECTOR, false)
        _smartAutoTuneEnabled.value = prefs.getBoolean(KEY_SMART_AUTO_TUNE, true)
        initialized = true
    }

    fun markOnboardingSeen(context: Context) {
        _onboardingSeen.value = true
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ONBOARDING_SEEN, true)
            .apply()
    }

    fun markPermissionsSetupSeen(context: Context) {
        _permissionsSetupSeen.value = true
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_PERMISSIONS_SETUP_SEEN, true)
            .apply()
    }

    fun setWorkspaceTreeUri(context: Context, uriString: String?) {
        _workspaceTreeUri.value = uriString
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .apply {
                if (uriString.isNullOrBlank()) remove(KEY_WORKSPACE_TREE_URI)
                else putString(KEY_WORKSPACE_TREE_URI, uriString)
            }
            .apply()
    }

    fun getDismissedUpdateTag(context: Context): String? =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DISMISSED_UPDATE_TAG, null)

    fun setDismissedUpdateTag(context: Context, tag: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DISMISSED_UPDATE_TAG, tag)
            .apply()
    }

    fun setDevInspectorEnabled(context: Context, enabled: Boolean) {
        _devInspectorEnabled.value = enabled
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DEV_INSPECTOR, enabled)
            .apply()
    }

    fun setSmartAutoTuneEnabled(context: Context, enabled: Boolean) {
        _smartAutoTuneEnabled.value = enabled
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SMART_AUTO_TUNE, enabled)
            .apply()
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        _themeMode.value = mode
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_THEME_MODE, mode.key)
            .apply()
    }

    fun setLanguage(context: Context, code: String) {
        _languageCode.value = code
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_LANGUAGE, code)
            .apply()
    }

    fun getSavedLanguage(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_LANGUAGE, "system") ?: "system"
    }

    fun findLanguage(code: String): LanguageOption =
        supportedLanguages.firstOrNull { it.code == code } ?: supportedLanguages.first()

    fun isRtlLanguage(code: String): Boolean {
        val effective = if (code == "system") Locale.getDefault().language else code
        return effective == "ar" || effective == "he" || effective == "fa" || effective == "ur"
    }

    fun wrapContext(base: Context): Context {
        val code = getSavedLanguage(base)
        if (code == "system") return base
        val locale = Locale.forLanguageTag(code)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration)
        config.setLocale(locale)
        config.setLayoutDirection(locale)
        return base.createConfigurationContext(config)
    }
}
