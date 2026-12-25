package top.wsdx233.gadgeter

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.wsdx233.gadgeter.ui.theme.GadgeterTheme
import top.wsdx233.gadgeter.util.AppPreferences
import top.wsdx233.gadgeter.util.ThemeMode

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppPreferences.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppPreferences.init(this)
        enableEdgeToEdge()
        setContent {
            val themeMode by AppPreferences.themeMode.collectAsStateWithLifecycle()
            val languageCode by AppPreferences.languageCode.collectAsStateWithLifecycle()

            val useDarkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            val layoutDirection = if (AppPreferences.isRtlLanguage(languageCode)) {
                LayoutDirection.Rtl
            } else {
                LayoutDirection.Ltr
            }

            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                GadgeterTheme(darkTheme = useDarkTheme) {
                    AppNavigation(
                        onLanguageSelected = { code ->
                            val previous = AppPreferences.getSavedLanguage(this)
                            AppPreferences.setLanguage(this, code)
                            if (previous != code) {
                                recreate()
                            }
                        }
                    )
                }
            }
        }
    }
}