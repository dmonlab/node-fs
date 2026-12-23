package com.dmonlab.nodefs.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.ShapeDefaults
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.dmonlab.nodefs.data.model.MaterialYouStyle
import com.dmonlab.nodefs.data.model.ThemeMode

/**
 * True when the active theme is using Android 12+ Material You dynamic colour. In-app brand marks
 * show the original-colour icon only when this is false; otherwise they tint a monochrome mark
 * with the dynamic scheme.
 */
val LocalDynamicColorActive = compositionLocalOf { false }

/**
 * Node FS's static fallback palette, drawn from the launcher icon: indigo-navy primary,
 * periwinkle containers, aqua secondary containers and warm coral/peach tertiaries. Android 12+
 * devices use Material You dynamic colour by default (see [dynamicColor]); when dynamic colour is
 * disabled or unavailable this brand scheme keeps the app recognizable across devices.
 */
private val NodeFsLightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF34428A),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD9E1FF),
    onPrimaryContainer = Color(0xFF121C4D),
    inversePrimary = Color(0xFFB7C5FF),
    secondary = Color(0xFF006A68),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFA5F2EA),
    onSecondaryContainer = Color(0xFF00201F),
    tertiary = Color(0xFF914A34),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDAD1),
    onTertiaryContainer = Color(0xFF3B0A00),
    background = Color(0xFFFAF8FF),
    onBackground = Color(0xFF1A1B23),
    surface = Color(0xFFFAF8FF),
    onSurface = Color(0xFF1A1B23),
    surfaceVariant = Color(0xFFE2E1EC),
    onSurfaceVariant = Color(0xFF454652),
    surfaceTint = Color(0xFF34428A),
    outline = Color(0xFF767683),
    outlineVariant = Color(0xFFC6C5D3),
    inverseSurface = Color(0xFF2F3039),
    inverseOnSurface = Color(0xFFF1F0FA),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    surfaceBright = Color(0xFFFAF8FF),
    surfaceDim = Color(0xFFDAD9E4),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F2FB),
    surfaceContainer = Color(0xFFEDECF6),
    surfaceContainerHigh = Color(0xFFE7E6F0),
    surfaceContainerHighest = Color(0xFFE1E0EA),
)

private val NodeFsDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFB8C5FF),
    onPrimary = Color(0xFF172A65),
    primaryContainer = Color(0xFF303F7A),
    onPrimaryContainer = Color(0xFFD9E1FF),
    inversePrimary = Color(0xFF34428A),
    secondary = Color(0xFF88D9D2),
    onSecondary = Color(0xFF003735),
    secondaryContainer = Color(0xFF0E4F4D),
    onSecondaryContainer = Color(0xFFA5F2EA),
    tertiary = Color(0xFFFFB49E),
    onTertiary = Color(0xFF55200F),
    tertiaryContainer = Color(0xFF723522),
    onTertiaryContainer = Color(0xFFFFDAD1),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF11131C),
    onBackground = Color(0xFFE3E1EC),
    surface = Color(0xFF11131C),
    onSurface = Color(0xFFE3E1EC),
    surfaceVariant = Color(0xFF454652),
    onSurfaceVariant = Color(0xFFC6C5D3),
    outline = Color(0xFF90909E),
    outlineVariant = Color(0xFF454652),
    inverseSurface = Color(0xFFE3E1EC),
    inverseOnSurface = Color(0xFF2F3039),
    surfaceBright = Color(0xFF373846),
    surfaceDim = Color(0xFF11131C),
    surfaceContainerLowest = Color(0xFF0C0E16),
    surfaceContainerLow = Color(0xFF191B24),
    surfaceContainer = Color(0xFF1D1F28),
    surfaceContainerHigh = Color(0xFF272A33),
    surfaceContainerHighest = Color(0xFF32343E),
)

private val NodeFsShapes: Shapes = Shapes(
    extraSmall = ShapeDefaults.ExtraSmall,
    small = ShapeDefaults.Small,
    medium = ShapeDefaults.Medium,
    large = ShapeDefaults.Large,
    largeIncreased = ShapeDefaults.LargeIncreased,
    extraLarge = ShapeDefaults.ExtraLarge,
    extraLargeIncreased = ShapeDefaults.ExtraLargeIncreased,
    extraExtraLarge = ShapeDefaults.ExtraExtraLarge,
)

private val NodeFsTypography: Typography = Typography().let { base ->
    base.copy(
        displayLargeEmphasized = base.displayLargeEmphasized.copy(fontWeight = FontWeight.Bold, letterSpacing = (-1).sp),
        displayMediumEmphasized = base.displayMediumEmphasized.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        displaySmallEmphasized = base.displaySmallEmphasized.copy(fontWeight = FontWeight.Bold),
        headlineLargeEmphasized = base.headlineLargeEmphasized.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
        headlineMediumEmphasized = base.headlineMediumEmphasized.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        headlineSmallEmphasized = base.headlineSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
        titleLargeEmphasized = base.titleLargeEmphasized.copy(fontWeight = FontWeight.SemiBold),
        titleMediumEmphasized = base.titleMediumEmphasized.copy(fontWeight = FontWeight.SemiBold),
        titleSmallEmphasized = base.titleSmallEmphasized.copy(fontWeight = FontWeight.SemiBold),
        labelLargeEmphasized = base.labelLargeEmphasized.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun NodeFsTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = true,
    materialYouStyle: MaterialYouStyle = MaterialYouStyle.SYSTEM,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val dynamicActive = dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = when {
        dynamicActive ->
            resolveMaterialYouScheme(context, materialYouStyle, darkTheme)
                ?: if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> NodeFsDarkScheme
        else -> NodeFsLightScheme
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }
    CompositionLocalProvider(LocalDynamicColorActive provides dynamicActive) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            shapes = NodeFsShapes,
            typography = NodeFsTypography,
            content = content,
        )
    }
}
