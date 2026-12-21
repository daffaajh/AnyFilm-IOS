package com.anyfilm.app.data

import kotlin.test.Test
import kotlin.test.assertEquals

class SubtitleStyleStoreTest {
    @Test
    fun roundTripsTheStyle() {
        val style = SubtitleStyle(
            fontSize = 21,
            bold = false,
            backgroundAlpha = 0.3f,
            color = SubtitleColor.Cyan,
        )
        SubtitleStyleStore.save(style)
        assertEquals(style, SubtitleStyleStore.load())
    }
}
