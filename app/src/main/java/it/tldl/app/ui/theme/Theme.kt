package it.tldl.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

// Without dynamic colors: a Material palette built on the green of the logo (0xFF2ECC71).
private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF2ECC71),
    onPrimary = Color(0xFF003919),
    primaryContainer = Color(0xFF16512C),
    onPrimaryContainer = Color(0xFFB3F1BE),
    inversePrimary = Color(0xFF006D37),
    secondary = Color(0xFFB7CCB7),
    onSecondary = Color(0xFF223426),
    secondaryContainer = Color(0xFF394B3C),
    onSecondaryContainer = Color(0xFFD2E8D3),
    tertiary = Color(0xFFA2CED9),
    onTertiary = Color(0xFF01363F),
    tertiaryContainer = Color(0xFF204D56),
    onTertiaryContainer = Color(0xFFBDEAF5),
    background = Color(0xFF121212),
    onBackground = Color(0xFFE2E2E2),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFE2E2E2),
    surfaceVariant = Color(0xFF24272B),
    onSurfaceVariant = Color(0xFFC3C7CE),
    surfaceContainer = Color(0xFF1E1E1E),
    surfaceContainerHigh = Color(0xFF282828),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val AmoledDarkColorScheme = darkColorScheme(
    primary = Color(0xFF2ECC71),
    onPrimary = Color(0xFF003919),
    primaryContainer = Color(0xFF16512C),
    onPrimaryContainer = Color(0xFFB3F1BE),
    inversePrimary = Color(0xFF006D37),
    secondary = Color(0xFFB7CCB7),
    onSecondary = Color(0xFF223426),
    secondaryContainer = Color(0xFF1A241C),
    onSecondaryContainer = Color(0xFFD2E8D3),
    tertiary = Color(0xFFA2CED9),
    onTertiary = Color(0xFF01363F),
    tertiaryContainer = Color(0xFF12303A),
    onTertiaryContainer = Color(0xFFBDEAF5),
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF181818),
    onSurfaceVariant = Color(0xFFC3C7CE),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1E1E1E),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF5C0003),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF006D37),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB3F1BE),
    onPrimaryContainer = Color(0xFF16512C),
    inversePrimary = Color(0xFF2ECC71),
    secondary = Color(0xFF506352),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD2E8D3),
    onSecondaryContainer = Color(0xFF394B3C),
    tertiary = Color(0xFF3A656E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFBDEAF5),
    onTertiaryContainer = Color(0xFF204D56),
    background = Color(0xFFFAFAFA),
    onBackground = Color(0xFF1A1C1E),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFDDE5DA),
    onSurfaceVariant = Color(0xFF414941),
    surfaceContainer = Color(0xFFEBEFE7),
    surfaceContainerHigh = Color(0xFFE5EAE2),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002)
)

fun getAmoledDarkColorScheme(): ColorScheme = AmoledDarkColorScheme

fun getLightColorScheme(): ColorScheme = LightColorScheme

@Composable
fun TLDLTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    useAmoled: Boolean = true,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) {
                val baseDynamic = dynamicDarkColorScheme(context)
                if (useAmoled) {
                    baseDynamic.copy(background = Color.Black, surface = Color.Black)
                } else baseDynamic
            } else {
                dynamicLightColorScheme(context)
            }
        }
        darkTheme -> {
            if (useAmoled) AmoledDarkColorScheme else DarkColorScheme
        }
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
