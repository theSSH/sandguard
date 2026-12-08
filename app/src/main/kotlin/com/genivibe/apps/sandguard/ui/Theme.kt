package com.genivibe.apps.sandguard.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// The brand, fixed. Dynamic colour is deliberately not used: a screenshot of a
// session is a support artefact, and it should look the same on every phone.
private val brandBlue = Color(0xFF0B3D91)
private val brandTeal = Color(0xFF14807A)
private val brandTealBright = Color(0xFF2FB6A6)

private val darkScheme = darkColorScheme(
    primary = brandTealBright,
    onPrimary = Color(0xFF07120F),
    primaryContainer = Color(0xFF132520),
    onPrimaryContainer = Color(0xFFE6EAF0),
    secondary = brandBlue,
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFF0E1116),
    onBackground = Color(0xFFE6EAF0),
    surface = Color(0xFF161B22),
    onSurface = Color(0xFFE6EAF0),
    surfaceVariant = Color(0xFF1B222C),
    onSurfaceVariant = Color(0xFFC6CDD8),
    surfaceContainer = Color(0xFF161B22),
    surfaceContainerHigh = Color(0xFF1B222C),
    surfaceContainerLow = Color(0xFF12161D),
    surfaceContainerLowest = Color(0xFF0E1116),
    outline = Color(0xFF262E3A),
    outlineVariant = Color(0xFF1E2531),
    error = Color(0xFFE5726B),
    onError = Color(0xFF1A0F0F),
    errorContainer = Color(0xFF251C1C),
    onErrorContainer = Color(0xFFF2C7C4),
    scrim = Color(0xFF080A0E),
)

private val lightScheme = lightColorScheme(
    primary = brandBlue,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE4EBF7),
    onPrimaryContainer = Color(0xFF101620),
    secondary = brandTeal,
    onSecondary = Color(0xFFFFFFFF),
    background = Color(0xFFF4F6F8),
    onBackground = Color(0xFF101620),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101620),
    surfaceVariant = Color(0xFFF0F2F5),
    onSurfaceVariant = Color(0xFF3D4754),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFF0F2F5),
    surfaceContainerLow = Color(0xFFF8F9FB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    outline = Color(0xFFE1E5EA),
    outlineVariant = Color(0xFFDDE2E8),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFCE9E7),
    onErrorContainer = Color(0xFF5A1B17),
    scrim = Color(0xFF080A0E),
)

/**
 * The handful of roles Material 3 has no slot for: the colour a session's
 * chrome takes (teal in both themes, where primary is blue in light), the gold
 * a saved page is starred in, and the amber a "connected but silent" tunnel is
 * warned about in.
 */
data class SandGuardColors(
    val session: Color,
    val star: Color,
    val warning: Color,
    val warningContainer: Color,
    val warningOutline: Color,
    val onWarningContainer: Color,
    val navigation: Color,
    val faint: Color,
    val disabled: Color,
    val toast: Color,
    val onToast: Color,
    val onToastIcon: Color,
)

private val darkExtras = SandGuardColors(
    session = brandTealBright,
    star = Color(0xFFF0C46A),
    warning = Color(0xFFF0C46A),
    warningContainer = Color(0xFF231C13),
    warningOutline = Color(0xFF4A3A1E),
    onWarningContainer = Color(0xFFEBDCC0),
    navigation = Color(0xFF12161D),
    faint = Color(0xFF7C8695),
    disabled = Color(0xFF4A5563),
    toast = Color(0xFF0F2F2C),
    onToast = Color(0xFFDCF3EF),
    onToastIcon = Color(0xFF5FD8C7),
)

private val lightExtras = SandGuardColors(
    session = brandTeal,
    star = Color(0xFFC79A2B),
    warning = Color(0xFF8A6215),
    warningContainer = Color(0xFFFBF1DC),
    warningOutline = Color(0xFFE7D5AC),
    onWarningContainer = Color(0xFF473518),
    navigation = Color(0xFFFFFFFF),
    faint = Color(0xFF8A94A3),
    disabled = Color(0xFFBCC4CE),
    toast = Color(0xFF0F2F2C),
    onToast = Color(0xFFDCF3EF),
    onToastIcon = Color(0xFF5FD8C7),
)

private val LocalSandGuardColors = staticCompositionLocalOf { darkExtras }

/** Sizes and shapes the design fixes, so screens do not each invent their own. */
object SandGuardSpec {
    val screenPadding = 18.dp
    val cardPadding = 14.dp
    val cardShape = 16.dp
    val panelShape = 18.dp
    val fieldShape = 12.dp
    val buttonShape = 16.dp
    val buttonHeight = 52.dp
    val sessionBarHeight = 48.dp
    val sessionPillHeight = 36.dp
    val navigationHeight = 66.dp
}

private val typography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(
            fontSize = 19.sp,
            lineHeight = 25.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = (-0.01).em,
        ),
        titleMedium = titleMedium.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 14.sp),
        bodyMedium = bodyMedium.copy(fontSize = 13.sp),
        bodySmall = bodySmall.copy(fontSize = 11.sp),
        labelLarge = labelLarge.copy(fontSize = 13.sp),
        labelMedium = labelMedium.copy(fontSize = 12.sp),
        labelSmall = labelSmall.copy(fontSize = 10.sp),
    )
}

/**
 * Monospace, for anything the eye has to read as data rather than as prose:
 * addresses, timers, MTUs, TOTP codes, log lines.
 */
@Composable
@ReadOnlyComposable
fun monoStyle(style: TextStyle): TextStyle = style.copy(fontFamily = FontFamily.Monospace)

val sandGuardColors: SandGuardColors
    @Composable
    @ReadOnlyComposable
    get() = LocalSandGuardColors.current

@Composable
fun SandGuardTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalSandGuardColors provides if (darkTheme) darkExtras else lightExtras) {
        MaterialTheme(
            colorScheme = if (darkTheme) darkScheme else lightScheme,
            typography = typography,
            content = content,
        )
    }
}
