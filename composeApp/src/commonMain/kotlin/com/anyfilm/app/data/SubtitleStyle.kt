package com.anyfilm.app.data

enum class SubtitleColor { White, Yellow, Cyan }

/**
 * User-tunable look of the subtitle text drawn by the native player.
 *
 * [fontSize] is the text size in points, [bold] toggles a bold typeface,
 * [backgroundAlpha] is the opacity of the black box behind the text and
 * [color] is the text colour.
 */
data class SubtitleStyle(
    val fontSize: Int = 15,
    val bold: Boolean = true,
    val backgroundAlpha: Float = 0.55f,
    val color: SubtitleColor = SubtitleColor.White,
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
        )
    }

    fun save(style: SubtitleStyle) {
        AppStorage.putString(
            KEY,
            "${style.fontSize}|${style.bold}|${style.backgroundAlpha}|${style.color.name}",
        )
    }
}
