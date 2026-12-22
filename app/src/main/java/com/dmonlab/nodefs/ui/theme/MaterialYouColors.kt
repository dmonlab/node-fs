package com.dmonlab.nodefs.ui.theme

import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.dmonlab.nodefs.data.model.MaterialYouStyle
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.scheme.SchemeVibrant

internal const val DYNAMIC_COLOR_MIN_SDK = Build.VERSION_CODES.S

/**
 * Android 12+ exposes the wallpaper-derived accent palette as framework colour resources. Tone
 * 500 carries the wallpaper's source hue; Material Color Utilities variants then derive their own
 * tonal palettes from that seed.
 */
@RequiresApi(Build.VERSION_CODES.S)
internal fun systemSourceColor(context: Context): Int =
    runCatching { context.getColor(android.R.color.system_accent1_500) }
        .getOrElse { context.getColor(android.R.color.system_accent1_600) }

/**
 * Resolves a Material You scheme for [style]. System default uses the platform's exact dynamic
 * palette; the other styles rebuild an expressive Material 3 scheme from the wallpaper source.
 */
internal fun resolveMaterialYouScheme(
    context: Context,
    style: MaterialYouStyle,
    dark: Boolean,
): ColorScheme? {
    if (Build.VERSION.SDK_INT < DYNAMIC_COLOR_MIN_SDK) return null
    if (style == MaterialYouStyle.SYSTEM) {
        return if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    }
    return schemeForSourceColor(systemSourceColor(context), style, dark)
}

/** Pure, JVM-testable scheme builder for the Material You style choices. */
internal fun schemeForSourceColor(sourceArgb: Int, style: MaterialYouStyle, dark: Boolean): ColorScheme? {
    if (style == MaterialYouStyle.SYSTEM) return null
    val source = Hct.fromInt(sourceArgb)
    val scheme: DynamicScheme = when (style) {
        MaterialYouStyle.SYSTEM -> return null
        MaterialYouStyle.EXPRESSIVE -> SchemeExpressive(source, dark, 0.0)
        MaterialYouStyle.VIBRANT -> SchemeVibrant(source, dark, 0.0)
        MaterialYouStyle.TONAL_SPOT -> SchemeTonalSpot(source, dark, 0.0)
    }
    return scheme.toComposeColorScheme(dark)
}

private fun DynamicScheme.toComposeColorScheme(dark: Boolean): ColorScheme {
    val c = this
    return if (dark) {
        darkColorScheme(
            primary = Color(c.primary),
            onPrimary = Color(c.onPrimary),
            primaryContainer = Color(c.primaryContainer),
            onPrimaryContainer = Color(c.onPrimaryContainer),
            inversePrimary = Color(c.inversePrimary),
            secondary = Color(c.secondary),
            onSecondary = Color(c.onSecondary),
            secondaryContainer = Color(c.secondaryContainer),
            onSecondaryContainer = Color(c.onSecondaryContainer),
            tertiary = Color(c.tertiary),
            onTertiary = Color(c.onTertiary),
            tertiaryContainer = Color(c.tertiaryContainer),
            onTertiaryContainer = Color(c.onTertiaryContainer),
            background = Color(c.background),
            onBackground = Color(c.onBackground),
            surface = Color(c.surface),
            onSurface = Color(c.onSurface),
            surfaceVariant = Color(c.surfaceVariant),
            onSurfaceVariant = Color(c.onSurfaceVariant),
            surfaceTint = Color(c.surfaceTint),
            inverseSurface = Color(c.inverseSurface),
            inverseOnSurface = Color(c.inverseOnSurface),
            error = Color(c.error),
            onError = Color(c.onError),
            errorContainer = Color(c.errorContainer),
            onErrorContainer = Color(c.onErrorContainer),
            outline = Color(c.outline),
            outlineVariant = Color(c.outlineVariant),
            scrim = Color(c.scrim),
            surfaceBright = Color(c.surfaceBright),
            surfaceContainer = Color(c.surfaceContainer),
            surfaceContainerHigh = Color(c.surfaceContainerHigh),
            surfaceContainerHighest = Color(c.surfaceContainerHighest),
            surfaceContainerLow = Color(c.surfaceContainerLow),
            surfaceContainerLowest = Color(c.surfaceContainerLowest),
            surfaceDim = Color(c.surfaceDim),
            primaryFixed = Color(c.primaryFixed),
            primaryFixedDim = Color(c.primaryFixedDim),
            onPrimaryFixed = Color(c.onPrimaryFixed),
            onPrimaryFixedVariant = Color(c.onPrimaryFixedVariant),
            secondaryFixed = Color(c.secondaryFixed),
            secondaryFixedDim = Color(c.secondaryFixedDim),
            onSecondaryFixed = Color(c.onSecondaryFixed),
            onSecondaryFixedVariant = Color(c.onSecondaryFixedVariant),
            tertiaryFixed = Color(c.tertiaryFixed),
            tertiaryFixedDim = Color(c.tertiaryFixedDim),
            onTertiaryFixed = Color(c.onTertiaryFixed),
            onTertiaryFixedVariant = Color(c.onTertiaryFixedVariant),
        )
    } else {
        lightColorScheme(
            primary = Color(c.primary),
            onPrimary = Color(c.onPrimary),
            primaryContainer = Color(c.primaryContainer),
            onPrimaryContainer = Color(c.onPrimaryContainer),
            inversePrimary = Color(c.inversePrimary),
            secondary = Color(c.secondary),
            onSecondary = Color(c.onSecondary),
            secondaryContainer = Color(c.secondaryContainer),
            onSecondaryContainer = Color(c.onSecondaryContainer),
            tertiary = Color(c.tertiary),
            onTertiary = Color(c.onTertiary),
            tertiaryContainer = Color(c.tertiaryContainer),
            onTertiaryContainer = Color(c.onTertiaryContainer),
            background = Color(c.background),
            onBackground = Color(c.onBackground),
            surface = Color(c.surface),
            onSurface = Color(c.onSurface),
            surfaceVariant = Color(c.surfaceVariant),
            onSurfaceVariant = Color(c.onSurfaceVariant),
            surfaceTint = Color(c.surfaceTint),
            inverseSurface = Color(c.inverseSurface),
            inverseOnSurface = Color(c.inverseOnSurface),
            error = Color(c.error),
            onError = Color(c.onError),
            errorContainer = Color(c.errorContainer),
            onErrorContainer = Color(c.onErrorContainer),
            outline = Color(c.outline),
            outlineVariant = Color(c.outlineVariant),
            scrim = Color(c.scrim),
            surfaceBright = Color(c.surfaceBright),
            surfaceContainer = Color(c.surfaceContainer),
            surfaceContainerHigh = Color(c.surfaceContainerHigh),
            surfaceContainerHighest = Color(c.surfaceContainerHighest),
            surfaceContainerLow = Color(c.surfaceContainerLow),
            surfaceContainerLowest = Color(c.surfaceContainerLowest),
            surfaceDim = Color(c.surfaceDim),
            primaryFixed = Color(c.primaryFixed),
            primaryFixedDim = Color(c.primaryFixedDim),
            onPrimaryFixed = Color(c.onPrimaryFixed),
            onPrimaryFixedVariant = Color(c.onPrimaryFixedVariant),
            secondaryFixed = Color(c.secondaryFixed),
            secondaryFixedDim = Color(c.secondaryFixedDim),
            onSecondaryFixed = Color(c.onSecondaryFixed),
            onSecondaryFixedVariant = Color(c.onSecondaryFixedVariant),
            tertiaryFixed = Color(c.tertiaryFixed),
            tertiaryFixedDim = Color(c.tertiaryFixedDim),
            onTertiaryFixed = Color(c.onTertiaryFixed),
            onTertiaryFixedVariant = Color(c.onTertiaryFixedVariant),
        )
    }
}
