package com.anyfilm.app.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

/** Border radius scale from DESIGN.md. */
object Radius {
    val xs = 2.dp
    val sm = 4.dp
    val md = 10.dp
    val lg = 18.dp
    val xl = 22.dp
    val full = 9999.dp
}

val BadgeShape = RoundedCornerShape(Radius.xs)
val TagShape = RoundedCornerShape(Radius.sm)
val CardShape = RoundedCornerShape(Radius.md)
val PillShape = RoundedCornerShape(Radius.lg)
val InputShape = RoundedCornerShape(Radius.xl)
val FullShape = RoundedCornerShape(Radius.full)
