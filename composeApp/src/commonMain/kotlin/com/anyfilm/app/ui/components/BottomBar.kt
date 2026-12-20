package com.anyfilm.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary

private val Tabs = listOf("Home", "Search", "Downloads", "Profile")

/** Flat editorial tab bar: orange marker bar over the active label, hairline rule above. */
@Composable
fun BottomBar(activeIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(color = HairlineDark)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(CanvasDark)
                .padding(top = Spacing.sm, bottom = Spacing.md),
        ) {
            Tabs.forEachIndexed { index, label ->
                val active = index == activeIndex
                Column(
                    modifier = Modifier.weight(1f).clickable { onSelect(index) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .width(24.dp)
                            .height(2.dp)
                            .background(if (active) JazeeraOrange else Color.Transparent),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        text = label,
                        style = EditorialType.caption,
                        color = if (active) TextHeadline else TextSecondary,
                    )
                }
            }
        }
    }
}
