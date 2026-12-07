package com.apkat.app.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Semantic status colors (info / success / danger / warning) with their tinted backgrounds. */
@Immutable
data class StatusColors(
    val info: Color, val infoBg: Color,
    val success: Color, val successBg: Color,
    val danger: Color, val dangerBg: Color,
    val warning: Color, val warningBg: Color,
    val neutral: Color, val neutralBg: Color,
)

val LocalStatusColors = staticCompositionLocalOf {
    StatusColors(
        Tokens.info, Tokens.Light.infoBg, Tokens.success, Tokens.Light.successBg,
        Tokens.danger, Tokens.Light.dangerBg, Tokens.warning, Tokens.Light.warningBg,
        Tokens.Light.ink2, Tokens.Light.soft,
    )
}

private val LightColors = lightColorScheme(
    primary = Tokens.Light.primary,
    onPrimary = Tokens.Light.onPrimary,
    primaryContainer = Tokens.Light.soft,
    onPrimaryContainer = Tokens.Light.ink,
    secondary = Tokens.Light.ink2,
    onSecondary = Tokens.Light.onPrimary,
    secondaryContainer = Tokens.Light.soft2,
    onSecondaryContainer = Tokens.Light.ink,
    tertiary = Tokens.info,
    onTertiary = Color.White,
    background = Tokens.Light.canvas,
    onBackground = Tokens.Light.ink,
    surface = Tokens.Light.surface,
    onSurface = Tokens.Light.ink,
    surfaceVariant = Tokens.Light.soft,
    onSurfaceVariant = Tokens.Light.ink2,
    surfaceContainerLowest = Tokens.Light.surface,
    surfaceContainerLow = Tokens.Light.surface,
    surfaceContainer = Tokens.Light.soft,
    surfaceContainerHigh = Tokens.Light.soft,
    surfaceContainerHighest = Tokens.Light.soft2,
    outline = Tokens.Light.borderStrong,
    outlineVariant = Tokens.Light.border,
    error = Tokens.danger,
    onError = Color.White,
    errorContainer = Tokens.Light.dangerBg,
    onErrorContainer = Tokens.danger,
    scrim = Tokens.Light.overlay,
    inverseSurface = Tokens.Light.ink,
    inverseOnSurface = Tokens.Light.canvas,
)

private val DarkColors = darkColorScheme(
    primary = Tokens.Dark.primary,
    onPrimary = Tokens.Dark.onPrimary,
    primaryContainer = Tokens.Dark.soft,
    onPrimaryContainer = Tokens.Dark.ink,
    secondary = Tokens.Dark.ink2,
    onSecondary = Tokens.Dark.onPrimary,
    secondaryContainer = Tokens.Dark.soft2,
    onSecondaryContainer = Tokens.Dark.ink,
    tertiary = Tokens.info,
    onTertiary = Color.White,
    background = Tokens.Dark.canvas,
    onBackground = Tokens.Dark.ink,
    surface = Tokens.Dark.surface,
    onSurface = Tokens.Dark.ink,
    surfaceVariant = Tokens.Dark.soft,
    onSurfaceVariant = Tokens.Dark.ink2,
    surfaceContainerLowest = Tokens.Dark.canvas,
    surfaceContainerLow = Tokens.Dark.surface,
    surfaceContainer = Tokens.Dark.surface,
    surfaceContainerHigh = Tokens.Dark.soft,
    surfaceContainerHighest = Tokens.Dark.soft2,
    outline = Tokens.Dark.borderStrong,
    outlineVariant = Tokens.Dark.border,
    error = Tokens.danger,
    onError = Color.White,
    errorContainer = Tokens.Dark.dangerBg,
    onErrorContainer = Tokens.danger,
    scrim = Tokens.Dark.overlay,
    inverseSurface = Tokens.Dark.ink,
    inverseOnSurface = Tokens.Dark.canvas,
)

// Radii from the tokens: r-md 8, r-xl 12, r-2xl 16, r-4xl 24. Buttons use a full pill.
private val ApkatShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun ApkatTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val status = if (darkTheme) {
        StatusColors(
            Tokens.info, Tokens.Dark.infoBg, Tokens.success, Tokens.Dark.successBg,
            Tokens.danger, Tokens.Dark.dangerBg, Tokens.warning, Tokens.Dark.warningBg,
            Tokens.Dark.ink2, Tokens.Dark.soft,
        )
    } else {
        StatusColors(
            Tokens.info, Tokens.Light.infoBg, Tokens.success, Tokens.Light.successBg,
            Tokens.danger, Tokens.Light.dangerBg, Tokens.warning, Tokens.Light.warningBg,
            Tokens.Light.ink2, Tokens.Light.soft,
        )
    }
    CompositionLocalProvider(LocalStatusColors provides status) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = ApkatTypography,
            shapes = ApkatShapes,
            content = content,
        )
    }
}
