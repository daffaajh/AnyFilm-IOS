package com.anyfilm.app.theme

import androidx.compose.ui.graphics.Color

// ── Al Jazeera brand palette (DESIGN.md) ──────────────────────────────────
val JazeeraOrange = Color(0xFFFA9000) // identity only: logo block + eyebrow bar
val LiveRed = Color(0xFFC31833)       // live / breaking state only
val Ink = Color(0xFF000000)
val Charcoal = Color(0xFF333333)
val Slate = Color(0xFF595959)
val Paper = Color(0xFFFFFFFF)
val Soft = Color(0xFFF0F0F0)
val Hairline = Color(0xFFD8D8D8)
val Silver = Color(0xFFBEBEBE)
val Indigo = Color(0xFF272967)
val NightNavy = Color(0xFF100E2F)
val NetworkCanvas = Color(0xFF181818)
val Gold = Color(0xFFDBA200)
val Amber = Color(0xFFFFA000)
val SelectGold = Color(0xFFFFC500)
val RailTeal = Color(0xFF00CBCA)
val RailRed = Color(0xFFBC0000)
val Mist = Color(0xFFDDDDDD)
val Graphite = Color(0xFF323232)

// ── Dark polarity roles (the "network pages" side of the system) ────────
val CanvasDark = NetworkCanvas
val HairlineDark = Graphite
val TextHeadline = Mist // hierarchy on dark comes from size/weight, not white
val TextPrimary = Mist
val TextSecondary = Silver
val UtilityStrip = NightNavy
val HeroPanel = Indigo

// Documented extensions: neutral panel fills between network-canvas and graphite.
// Only functional panels (newsletter-equivalent blocks) may use them.
val SurfaceDark = Color(0xFF1F1F1F)
val SurfaceHigher = Color(0xFF262626)
