package com.anyfilm.app.theme

import androidx.compose.ui.graphics.Color

// Single source of truth for color: raw hex values live only in this file.
// Everything else (Theme.kt, screens, components) consumes semantic tokens.

// ── Al Jazeera brand palette (DESIGN.md) ──────────────────────────────────
val JazeeraOrange = Color(0xFF3B82F6) // Cinema Electric Blue brand accent (legacy token name preserved)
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

// ── Semantic surfaces ────────────────────────────────────────────────────
// Flat editorial stack: no shadows, depth comes from these fills alone.
val SurfaceSunken = Color(0xFF101010)   // letterbox and below-canvas wells
val SurfaceLow = Color(0xFF141414)      // recessed rows
val SurfaceBase = CanvasDark           // page canvas
val SurfaceRaised = SurfaceDark        // cards, sheets, functional panels
val SurfaceOverlay = SurfaceHigher     // dialogs, popovers, sticky bars
val SurfaceHighest = Color(0xFF2E2E2E) // topmost chips and skeletons

// ── Semantic text ────────────────────────────────────────────────────────
val TextTertiary = Slate // timestamps, metadata, disabled labels

// ── Borders and dividers ─────────────────────────────────────────────────
val BorderSubtle = SurfaceHigher
val Border = HairlineDark
val BorderStrong = Slate
val BorderFocus = TextPrimary

// ── Overlay and scrim ────────────────────────────────────────────────────
val Scrim = Ink
val OverlaySoft = Color(0x33000000)
val Overlay = Color(0x99000000)
val OverlayStrong = Color(0xCC000000)

// ── Feedback ────────────────────────────────────────────────────────────
val Error = LiveRed
val OnError = Paper
val ErrorContainer = Color(0xFF3A0E15)
val OnErrorContainer = Color(0xFFFFD9DE)
val Success = Color(0xFF4CAF7D)
val OnSuccess = Ink
val SuccessContainer = Color(0xFF0D2A1B)
val OnSuccessContainer = Color(0xFFB7EACB)
val Warning = Amber
val OnWarning = Ink

// ── Cinema Electric Blue accent aliases ──────────────────────────────────
val TvCinemaBlue = Color(0xFF3B82F6)     // primary Cinema Electric Blue highlight / progress
val TvCinemaBlueSoft = Color(0x293B82F6) // soft Cinema Electric Blue pill / ambient tint
