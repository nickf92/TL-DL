package it.tldl.app.ui.theme

import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}

/** The theme and the colors chosen in the settings, for every screen of the app. */
class Appearance(context: Context) {

    companion object {
        /** Colors taken from the phone exist from Android 12: before, the app is always green. */
        val hasPhoneColors: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

        private const val KEY_THEME = "theme_mode"
        private const val KEY_PHONE_COLORS = "phone_colors"

        @Volatile private var instance: Appearance? = null

        fun get(context: Context): Appearance = instance ?: synchronized(this) {
            instance ?: Appearance(context.applicationContext).also { instance = it }
        }
    }

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("tldl_prefs", Context.MODE_PRIVATE)

    private val _themeMode = MutableStateFlow(
        ThemeMode.entries.firstOrNull { it.name == prefs.getString(KEY_THEME, null) } ?: ThemeMode.SYSTEM
    )
    val themeMode = _themeMode.asStateFlow()

    private val _usesPhoneColors = MutableStateFlow(prefs.getBoolean(KEY_PHONE_COLORS, true))
    val usesPhoneColors = _usesPhoneColors.asStateFlow()

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _themeMode.value = mode
        // Android 12+ remembers it too, so the window shown before the first frame already has the right color.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            appContext.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(
                when (mode) {
                    ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO // for an app: as the phone
                    ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
                    ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
                }
            )
        }
    }

    fun setUsesPhoneColors(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PHONE_COLORS, enabled).apply()
        _usesPhoneColors.value = enabled
    }
}

/** Whether the app is dark now: the user's choice, or the phone's. */
@Composable
fun isAppInDarkTheme(): Boolean {
    val mode by Appearance.get(LocalContext.current).themeMode.collectAsState()
    return mode.isDark(isSystemInDarkTheme())
}

/** [TLDLTheme] as chosen in the settings. */
@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val usesPhoneColors by Appearance.get(LocalContext.current).usesPhoneColors.collectAsState()
    TLDLTheme(darkTheme = isAppInDarkTheme(), dynamicColor = usesPhoneColors, content = content)
}
