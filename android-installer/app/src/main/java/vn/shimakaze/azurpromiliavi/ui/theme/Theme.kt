package vn.shimakaze.azurpromiliavi.ui.theme

import android.app.Activity
import android.graphics.Typeface
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class ThemeMode(val title: String, val subtitle: String) {
    SYSTEM("Hệ thống", "Theo cài đặt thiết bị"),
    LIGHT("Sáng", "Giao diện sáng thanh nhã"),
    DARK("Tối", "Giao diện tối dịu mắt");

    companion object {
        fun fromKey(key: String?): ThemeMode =
            entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: DARK
    }
}

enum class ThemeAccent(
    val key: String,
    val title: String,
    val lightPrimary: Color,
    val darkPrimary: Color,
    val lightContainer: Color,
    val darkContainer: Color
) {
    BLUE(
        key = "blue",
        title = "Xanh dương",
        lightPrimary = Color(0xFF007AFF),
        darkPrimary = Color(0xFF0A84FF),
        lightContainer = Color(0xFFD6E4FF),
        darkContainer = Color(0xFF14243B)
    ),
    PURPLE(
        key = "purple",
        title = "Tím hoàng gia",
        lightPrimary = Color(0xFF9C27B0),
        darkPrimary = Color(0xFFBF5AF2),
        lightContainer = Color(0xFFF3E5F5),
        darkContainer = Color(0xFF331845)
    ),
    ORANGE(
        key = "orange",
        title = "Cam hoàng hôn",
        lightPrimary = Color(0xFFFF9500),
        darkPrimary = Color(0xFFFF9F0A),
        lightContainer = Color(0xFFFFE0B2),
        darkContainer = Color(0xFF3A240B)
    ),
    GREEN(
        key = "green",
        title = "Xanh lục bảo",
        lightPrimary = Color(0xFF34C759),
        darkPrimary = Color(0xFF30D158),
        lightContainer = Color(0xFFC8E6C9),
        darkContainer = Color(0xFF13331E)
    ),
    RED(
        key = "red",
        title = "Đỏ hồng ngọc",
        lightPrimary = Color(0xFFE91E63),
        darkPrimary = Color(0xFFFF375F),
        lightContainer = Color(0xFFFCE4EC),
        darkContainer = Color(0xFF3F1320)
    ),
    CYAN(
        key = "cyan",
        title = "Lam ngọc",
        lightPrimary = Color(0xFF00ACC1),
        darkPrimary = Color(0xFF64D2FF),
        lightContainer = Color(0xFFE0F7FA),
        darkContainer = Color(0xFF0D2E3B)
    );

    companion object {
        fun fromKey(key: String?): ThemeAccent =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: BLUE
    }
}

/**
 * Cohesive Semantic & Neutral Obsidian Design System Tokens (1:1 parity with TuLinh / Apple HIG).
 */
object TulColors {
    val Success     = Color(0xFF6ED796)
    val SuccessSoft = Color(0xFF16261C)
    val Warning     = Color(0xFFE1B45F)
    val WarningSoft = Color(0xFF282014)
    val Danger      = Color(0xFFF07373)
    val DangerSoft  = Color(0xFF2A1618)

    val BgSolid         = Color(0xFF101012)
    val PanelSolid      = Color(0xFF161619)
    val Card            = Color(0xFF1B1B1F)
    val CardElevated    = Color(0xFF212126)
    val CardBorder      = Color(0xFF2C2C32)
    val CardBorderHover = Color(0xFF3C3C44)
    val CardSelected    = Color(0xFF28282E)
    val InputFill       = Color(0xFF151518)
    val InputBorder     = Color(0xFF2A2A30)
    val AppleBlue       = Color(0xFF0A84FF)

    val Primary: Color
        @Composable
        get() = MaterialTheme.colorScheme.primary

    val TextPrimary: Color
        @Composable
        get() = MaterialTheme.colorScheme.onSurface

    val TextMuted: Color
        @Composable
        get() = MaterialTheme.colorScheme.onSurfaceVariant

    val TextFaint: Color
        @Composable
        get() = MaterialTheme.colorScheme.outline

    val Surface: Color
        @Composable
        get() = MaterialTheme.colorScheme.surface

    val SurfaceHigh: Color
        @Composable
        get() = MaterialTheme.colorScheme.surfaceContainerHigh

    val Border: Color
        @Composable
        get() = MaterialTheme.colorScheme.outlineVariant

    val Ink: Color = Color(0xFF000000)
}

private fun createCustomLightColorScheme(accent: ThemeAccent): ColorScheme {
    return lightColorScheme(
        primary = accent.lightPrimary,
        onPrimary = Color.White,
        primaryContainer = accent.lightContainer,
        onPrimaryContainer = accent.lightPrimary,
        secondary = Color(0xFF535F70),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFD7E3F7),
        onSecondaryContainer = Color(0xFF101C2B),
        background = Color(0xFFF8F9FA),
        onBackground = Color(0xFF1A1C1E),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF1A1C1E),
        surfaceVariant = Color(0xFFF1F3F5),
        onSurfaceVariant = Color(0xFF5F6368),
        outline = Color(0xFF74777F),
        outlineVariant = Color(0xFFE0E2E5),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF6F8FA),
        surfaceContainer = Color(0xFFF0F2F5),
        surfaceContainerHigh = Color(0xFFE9ECF0),
        surfaceContainerHighest = Color(0xFFE1E4E8),
        error = TulColors.Danger,
        onError = Color.White,
        errorContainer = Color(0xFFFFDAD6),
        onErrorContainer = Color(0xFF410002)
    )
}

private fun createCustomDarkColorScheme(accent: ThemeAccent): ColorScheme {
    return darkColorScheme(
        primary = accent.darkPrimary,
        onPrimary = Color.White,
        primaryContainer = accent.darkContainer,
        onPrimaryContainer = Color(0xFFE5EEFF),
        secondary = Color(0xFF9C9CA4),
        onSecondary = Color(0xFF101012),
        secondaryContainer = Color(0xFF212126),
        onSecondaryContainer = Color(0xFFF2F2F5),
        background = Color(0xFF101012),
        onBackground = Color(0xFFF2F2F5),
        surface = Color(0xFF161619),
        onSurface = Color(0xFFF2F2F5),
        surfaceVariant = Color(0xFF1B1B1F),
        onSurfaceVariant = Color(0xFF9C9CA4),
        outline = Color(0xFF6C6C74),
        outlineVariant = Color(0xFF2C2C32),
        surfaceContainerLowest = Color(0xFF101012),
        surfaceContainerLow = Color(0xFF161619),
        surfaceContainer = Color(0xFF1B1B1F),
        surfaceContainerHigh = Color(0xFF212126),
        surfaceContainerHighest = Color(0xFF28282E),
        error = TulColors.Danger,
        onError = Color.White,
        errorContainer = TulColors.DangerSoft,
        onErrorContainer = TulColors.Danger
    )
}

private fun applyAmoledOverrides(scheme: ColorScheme): ColorScheme {
    return scheme.copy(
        background = Color(0xFF000000),
        surface = Color(0xFF0C0C0E),
        surfaceContainerLowest = Color(0xFF000000),
        surfaceContainerLow = Color(0xFF0E0E11),
        surfaceContainer = Color(0xFF141417),
        surfaceContainerHigh = Color(0xFF1A1A1E),
        surfaceContainerHighest = Color(0xFF222226),
        surfaceVariant = Color(0xFF141417),
        onSurface = Color(0xFFF2F2F5),
        onSurfaceVariant = Color(0xFF9C9CA4),
        outline = Color(0xFF6C6C74),
        outlineVariant = Color(0xFF26262B)
    )
}

val TulShapes = Shapes(
    extraSmall = RoundedCornerShape(50),
    small      = RoundedCornerShape(10.dp),
    medium     = RoundedCornerShape(12.dp),
    large      = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

val CapsuleShape = RoundedCornerShape(50)

val GoogleSansFlexFamily: FontFamily = run {
    val tf = Typeface.create("google-sans-flex", Typeface.NORMAL)
    if (tf != Typeface.DEFAULT) {
        FontFamily(tf)
    } else {
        val tfSans = Typeface.create("google-sans", Typeface.NORMAL)
        if (tfSans != Typeface.DEFAULT) FontFamily(tfSans)
        else FontFamily.SansSerif
    }
}

private val DefaultTypography = Typography()
private val TulTypography = Typography(
    displayLarge = DefaultTypography.displayLarge.copy(fontFamily = GoogleSansFlexFamily),
    displayMedium = DefaultTypography.displayMedium.copy(fontFamily = GoogleSansFlexFamily),
    displaySmall = DefaultTypography.displaySmall.copy(fontFamily = GoogleSansFlexFamily),
    headlineLarge = DefaultTypography.headlineLarge.copy(fontFamily = GoogleSansFlexFamily),
    headlineMedium = DefaultTypography.headlineMedium.copy(fontFamily = GoogleSansFlexFamily),
    headlineSmall = DefaultTypography.headlineSmall.copy(fontFamily = GoogleSansFlexFamily),
    titleLarge = DefaultTypography.titleLarge.copy(fontFamily = GoogleSansFlexFamily),
    titleMedium = DefaultTypography.titleMedium.copy(fontFamily = GoogleSansFlexFamily),
    titleSmall = DefaultTypography.titleSmall.copy(fontFamily = GoogleSansFlexFamily),
    bodyLarge = DefaultTypography.bodyLarge.copy(fontFamily = GoogleSansFlexFamily),
    bodyMedium = DefaultTypography.bodyMedium.copy(fontFamily = GoogleSansFlexFamily),
    bodySmall = DefaultTypography.bodySmall.copy(fontFamily = GoogleSansFlexFamily),
    labelLarge = DefaultTypography.labelLarge.copy(fontFamily = GoogleSansFlexFamily),
    labelMedium = DefaultTypography.labelMedium.copy(fontFamily = GoogleSansFlexFamily),
    labelSmall = DefaultTypography.labelSmall.copy(
        fontFamily = GoogleSansFlexFamily,
        fontSize = 10.sp,
        lineHeight = 12.sp,
        letterSpacing = 0.1.sp
    )
)

@Composable
fun AzurViTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    useDynamicColor: Boolean = false,
    amoledMode: Boolean = false,
    accent: ThemeAccent = ThemeAccent.BLUE,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val supportsDynamic = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val canUseDynamic = useDynamicColor && supportsDynamic

    val baseScheme = when {
        canUseDynamic && isDark -> dynamicDarkColorScheme(context)
        canUseDynamic && !isDark -> dynamicLightColorScheme(context)
        !isDark -> createCustomLightColorScheme(accent)
        else -> createCustomDarkColorScheme(accent)
    }

    val finalScheme = if (isDark && amoledMode) {
        applyAmoledOverrides(baseScheme)
    } else {
        baseScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val bgArgb = finalScheme.background.toArgb()
            val navArgb = finalScheme.surfaceContainer.toArgb()
            window.statusBarColor = bgArgb
            window.navigationBarColor = navArgb
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bgArgb))
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !isDark
            insetsController.isAppearanceLightNavigationBars = !isDark
        }
    }

    MaterialTheme(
        colorScheme = finalScheme,
        typography  = TulTypography,
        shapes      = TulShapes,
        content     = content
    )
}
