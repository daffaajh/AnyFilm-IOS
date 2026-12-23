package com.anyfilm.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyfilm.app.data.download.DownloadStatus
import com.anyfilm.app.data.download.DownloadStore
import com.anyfilm.app.theme.Amber
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Ink
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary

private val Tabs = listOf("Home", "Search", "Downloads", "Profile")
private const val DownloadsTab = 2

/**
 * Global download strip above the tab bar, shown on every screen while a
 * download is active: thin progress line, title and percent. Tapping it opens
 * Downloads. Reads the shared store so it stays live without a call-site state.
 */
@Composable
fun DownloadBanner(onOpenDownloads: () -> Unit, modifier: Modifier = Modifier) {
    val jobs = DownloadStore.active
    val job = jobs.firstOrNull { it.status == DownloadStatus.Running }
        ?: jobs.firstOrNull { it.status == DownloadStatus.Queued }
        ?: jobs.firstOrNull()
        ?: return
    val progress = job.progress.coerceIn(0f, 1f)

    Column(
        modifier
            .fillMaxWidth()
            .background(SurfaceDark)
            .clickable(onClick = onOpenDownloads),
    ) {
        // The thin progress line doubles as the strip's top rule.
        Box(Modifier.fillMaxWidth().height(2.dp).background(Graphite)) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .height(2.dp)
                    .background(Amber),
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = job.title,
                style = EditorialType.caption,
                color = TextHeadline,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                text = "${(progress * 100).toInt()}%",
                style = EditorialType.caption,
                color = Amber,
            )
        }
    }
}

/** Flat editorial tab bar: amber marker over the active label (the network
 *  active token), hairline rule above, small count badge on Downloads. */
@Composable
fun BottomBar(activeIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    // Read the shared store here so the badge stays live without changing the
    // app shell's call site.
    val activeDownloads = DownloadStore.active.count {
        it.status == DownloadStatus.Running || it.status == DownloadStatus.Queued
    }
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
                            .background(if (active) Amber else Color.Transparent),
                    )
                    Spacer(Modifier.height(Spacing.sm))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Text(
                            text = label,
                            style = EditorialType.caption,
                            color = if (active) Amber else TextSecondary,
                        )
                        if (index == DownloadsTab && activeDownloads > 0) {
                            Box(
                                modifier = Modifier.size(14.dp).background(Amber, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = activeDownloads.toString(),
                                    style = EditorialType.caption.copy(fontSize = 9.sp, lineHeight = 9.sp),
                                    color = Ink,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
