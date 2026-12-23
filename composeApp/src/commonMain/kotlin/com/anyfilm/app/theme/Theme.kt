package com.anyfilm.app.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

// Dark polarity of the Al Jazeera system: near-black canvas, mist text,
// orange kept for identity markers, live-red reserved for LIVE/breaking.
// Every slot is mapped explicitly to a theme token so no Material baseline
// (purple, Roboto, default radii) leaks in.
private val DarkColors = darkColorScheme(
    primary = TextPrimary,          // actions are quiet pills; orange is identity-only
    onPrimary = Ink,
    primaryContainer = Graphite,
    onPrimaryContainer = TextPrimary,
    inversePrimary = Slate,
    secondary = TextSecondary,      // no orange/red as generic accents
    onSecondary = Ink,
    secondaryContainer = Graphite,
    onSecondaryContainer = TextPrimary,
    tertiary = TextPrimary,
    onTertiary = Ink,
    tertiaryContainer = SurfaceRaised,
    onTertiaryContainer = TextPrimary,
    background = SurfaceBase,
    onBackground = TextPrimary,
    surface = SurfaceBase,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceRaised,
    onSurfaceVariant = TextSecondary,
    surfaceTint = SurfaceBase,      // never tint surfaces
    inverseSurface = Soft,
    inverseOnSurface = Charcoal,
    error = Error,                 // the one semantic signal: errors/urgency
    onError = OnError,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,
    outline = Border,
    outlineVariant = BorderSubtle,
    scrim = Scrim,
    surfaceBright = SurfaceHighest,
    surfaceDim = SurfaceSunken,
    surfaceContainerLowest = SurfaceSunken,
    surfaceContainerLow = SurfaceLow,
    surfaceContainer = SurfaceRaised,
    surfaceContainerHigh = SurfaceOverlay,
    surfaceContainerHighest = SurfaceHighest,
    primaryFixed = TextPrimary,
    primaryFixedDim = TextSecondary,
    onPrimaryFixed = Ink,
    onPrimaryFixedVariant = Charcoal,
    secondaryFixed = Paper,
    secondaryFixedDim = Soft,
    onSecondaryFixed = Ink,
    onSecondaryFixedVariant = Slate,
    tertiaryFixed = Mist,
    tertiaryFixedDim = Silver,
    onTertiaryFixed = Ink,
    onTertiaryFixedVariant = Slate,
)

private val AppShapes = Shapes(
    extraSmall = BadgeShape,
    small = TagShape,
    medium = CardShape,
    large = PillShape,
    extraLarge = InputShape,
)

@Composable
fun AnyFilmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        typography = anyFilmTypography(),
        shapes = AppShapes,
        content = content,
    )
}
