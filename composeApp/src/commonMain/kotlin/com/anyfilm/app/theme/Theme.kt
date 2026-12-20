package com.anyfilm.app.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Dark polarity of the Al Jazeera system: near-black canvas, mist text,
// orange kept for identity markers, live-red reserved for LIVE/breaking.
// Every slot is mapped explicitly so no Material baseline (purple) leaks in.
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
    tertiaryContainer = SurfaceDark,
    onTertiaryContainer = TextPrimary,
    background = CanvasDark,
    onBackground = TextPrimary,
    surface = CanvasDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceDark,
    onSurfaceVariant = TextSecondary,
    surfaceTint = CanvasDark,       // never tint surfaces
    inverseSurface = Soft,
    inverseOnSurface = Charcoal,
    error = LiveRed,               // the one semantic signal: errors/urgency
    onError = Paper,
    errorContainer = Color(0xFF3A0E15),
    onErrorContainer = Color(0xFFFFD9DE),
    outline = HairlineDark,
    outlineVariant = SurfaceHigher,
    scrim = Ink,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.xs),
    small = RoundedCornerShape(Radius.sm),
    medium = RoundedCornerShape(Radius.md),
    large = RoundedCornerShape(Radius.lg),
    extraLarge = RoundedCornerShape(Radius.xl),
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
