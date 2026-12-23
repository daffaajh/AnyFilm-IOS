package com.anyfilm.app.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Roboto is the design typeface. Static Roboto TTFs are not bundled yet, so the
// platform sans is used (SF Pro on iOS, Segoe UI on Windows). Drop Roboto TTFs
// into composeResources/font and swap AppFontFamily once available.
val AppFontFamily: FontFamily = FontFamily.SansSerif

/** Editorial styles from DESIGN.md, sized exactly as specified. */
object EditorialType {
    val headlineXl = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 40.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 48.sp,
    )
    val headlineLg = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 32.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 40.sp,
    )
    val headlineMd = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 24.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 31.sp,
    )
    val headlineSm = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 24.sp,
    )
    val eyebrow = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 24.sp,
        fontWeight = FontWeight.Light,
        lineHeight = 29.sp,
    )
    val labelBlack = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.Black,
        lineHeight = 14.sp,
    )
    val body = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 24.sp,
    )
    val bodySm = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp,
    )
    val caption = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 12.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 17.sp,
    )
    val button = TextStyle(
        fontFamily = AppFontFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 16.sp,
    )
}

// Every Material slot is mapped to an editorial style so no Roboto/400
// baseline leaks in. Slots the editorial scale does not define reuse the
// nearest editorial token instead of inventing new sizes.
fun anyFilmTypography(): Typography = Typography(
    displayLarge = EditorialType.headlineXl,
    displayMedium = EditorialType.headlineLg,
    displaySmall = EditorialType.headlineMd,
    headlineLarge = EditorialType.headlineXl,
    headlineMedium = EditorialType.headlineLg,
    headlineSmall = EditorialType.headlineMd,
    titleLarge = EditorialType.headlineSm,
    titleMedium = EditorialType.body,
    titleSmall = EditorialType.bodySm,
    bodyLarge = EditorialType.body,
    bodyMedium = EditorialType.bodySm,
    bodySmall = EditorialType.caption,
    labelLarge = EditorialType.button,
    labelMedium = EditorialType.bodySm,
    labelSmall = EditorialType.caption,
)
