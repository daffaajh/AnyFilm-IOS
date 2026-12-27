package com.anyfilm.app.data

enum class SubtitleColor { White, Yellow, Cyan }

/**
 * User-tunable look of the subtitle text drawn by the native player.
 *
 * [fontSize] is the text size in points, [bold] toggles a bold typeface,
 * [backgroundAlpha] is the opacity of the black box behind the text,
 * [color] is the text colour and [bottomPaddingDp] is the vertical offset from
 * the bottom edge of the video surface in dp (clamped 4..140).
 */
data class SubtitleStyle(
    val fontSize: Int = 15,
    val bold: Boolean = true,
    val backgroundAlpha: Float = 0.55f,
    val color: SubtitleColor = SubtitleColor.White,
    val bottomPaddingDp: Int = 16,
)

/** Persists the user's subtitle look across launches. */
object SubtitleStyleStore {
    private const val KEY = "subtitle_style"

    fun load(): SubtitleStyle {
        val raw = AppStorage.getString(KEY) ?: return SubtitleStyle()
        val parts = raw.split('|')
        return SubtitleStyle(
            fontSize = parts.getOrNull(0)?.toIntOrNull() ?: 15,
            bold = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true,
            backgroundAlpha = parts.getOrNull(2)?.toFloatOrNull() ?: 0.55f,
            color = parts.getOrNull(3)
                ?.let { name -> SubtitleColor.entries.firstOrNull { it.name == name } }
                ?: SubtitleColor.White,
            bottomPaddingDp = (parts.getOrNull(4)?.toIntOrNull() ?: 16).coerceIn(4, 140),
        )
    }

    fun save(style: SubtitleStyle) {
        AppStorage.putString(
            KEY,
            "${style.fontSize}|${style.bold}|${style.backgroundAlpha}|${style.color.name}|${style.bottomPaddingDp.coerceIn(4, 140)}",
        )
    }
}
