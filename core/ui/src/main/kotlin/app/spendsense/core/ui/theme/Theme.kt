package app.spendsense.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val LightColors = lightColorScheme(
    primary = Color(0xFF0F6B4F),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA3F2D0),
    onPrimaryContainer = Color(0xFF002116),
    secondary = Color(0xFF4C6358),
    tertiary = Color(0xFF3E6374),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF87D6B4),
    onPrimary = Color(0xFF003827),
    primaryContainer = Color(0xFF00513A),
    onPrimaryContainer = Color(0xFFA3F2D0),
    secondary = Color(0xFFB3CCBF),
    tertiary = Color(0xFFA6CCE0),
    error = Color(0xFFFFB4AB),
)

/** Colours with a fixed financial meaning, used alongside the Material scheme. */
object FinanceColors {
    val Income = Color(0xFF2E7D32)
    val IncomeDark = Color(0xFF81C784)
    val Expense = Color(0xFFC62828)
    val ExpenseDark = Color(0xFFE57373)
}

@Composable
fun SpendSenseTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colorScheme, content = content)
}
