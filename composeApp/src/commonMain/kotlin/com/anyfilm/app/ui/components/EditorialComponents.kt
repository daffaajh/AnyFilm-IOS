package com.anyfilm.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyfilm.app.theme.AppFontFamily
import com.anyfilm.app.theme.BadgeShape
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.CardShape
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.FullShape
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Ink
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Paper
import com.anyfilm.app.theme.PillShape
import com.anyfilm.app.theme.Slate
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.SurfaceHigher
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary

// ── Masthead ─────────────────────────────────────────────────────────────

@Composable
fun Masthead(modifier: Modifier = Modifier, onSearch: () -> Unit = {}) {
    Column(modifier.fillMaxWidth().background(CanvasDark)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(36.dp).background(JazeeraOrange),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "AF",
                    style = EditorialType.headlineSm.copy(fontFamily = AppFontFamily),
                    color = Paper,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp,
                )
            }
            Spacer(Modifier.width(Spacing.md))
            Text(
                text = "ANYFILM",
                style = EditorialType.headlineSm,
                color = TextHeadline,
                letterSpacing = 1.sp,
            )
            Spacer(Modifier.weight(1f))
            LiveBadge()
            Spacer(Modifier.width(Spacing.md))
            DarkPill("Search", onClick = onSearch)
        }
        HorizontalDivider(color = HairlineDark)
    }
}

// ── Signature elements ───────────────────────────────────────────────────

@Composable
fun LiveBadge(text: String = "LIVE", modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(6.dp).background(LiveRed, CircleShape))
        Spacer(Modifier.width(Spacing.xs))
        Text(text, style = EditorialType.labelBlack, color = LiveRed)
    }
}

@Composable
fun SectionEyebrow(label: String, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(8.dp).height(20.dp).background(JazeeraOrange))
        Spacer(Modifier.width(Spacing.xs))
        Text(
            text = label.uppercase(),
            style = EditorialType.eyebrow,
            color = TextSecondary,
        )
    }
}

@Composable
fun BreakingBand(text: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(LiveRed)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("BREAKING", style = EditorialType.labelBlack, color = Paper)
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = text,
            style = EditorialType.headlineSm,
            color = Paper,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun TrendingStrip(topics: List<String>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("TRENDING", style = EditorialType.labelBlack, color = TextHeadline)
        Spacer(Modifier.width(Spacing.lg))
        topics.forEachIndexed { index, topic ->
            Text(topic, style = EditorialType.bodySm, color = TextSecondary)
            if (index != topics.lastIndex) {
                Text(" · ", style = EditorialType.bodySm, color = Slate)
            }
        }
    }
}

// ── Controls ────────────────────────────────────────────────────────────

/** The standing action shape: compact pill. In dark polarity it flips to a light fill. */
@Composable
fun DarkPill(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Text(
        text = text,
        style = EditorialType.button,
        color = Ink,
        modifier = modifier
            .clip(PillShape)
            .background(TextPrimary)
            .clickable(onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 6.dp),
    )
}

/** Selectable pill: mist fill when active, graphite when idle. */
@Composable
fun ChoicePill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    Text(
        text = text,
        style = EditorialType.button,
        color = if (selected) Ink else TextPrimary,
        modifier = modifier
            .clip(PillShape)
            .background(if (selected) TextPrimary else Graphite)
            .clickable(onClick = onClick)
            .padding(horizontal = 17.dp, vertical = 6.dp),
    )
}

@Composable
fun MiniPill(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = EditorialType.caption,
        color = TextPrimary,
        modifier = modifier
            .clip(FullShape)
            .background(Graphite)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

// ── Editorial content ───────────────────────────────────────────────────

/** Flat play mark drawn with a path (no icon dependency). */
@Composable
fun PlayMark(modifier: Modifier = Modifier, tint: Color = TextSecondary) {
    Canvas(modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.25f, size.height * 0.08f)
            lineTo(size.width * 0.25f, size.height * 0.92f)
            lineTo(size.width * 0.9f, size.height * 0.5f)
            close()
        }
        drawPath(path, color = tint)
    }
}

@Composable
fun MediaThumb(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    label: String? = null,
    imageUrl: String? = null,
) {
    Box(
        modifier = modifier.clip(shape).background(SurfaceHigher).aspectRatio(16f / 9f),
        contentAlignment = Alignment.Center,
    ) {
        if (imageUrl != null) {
            NetworkImage(url = imageUrl, modifier = Modifier.fillMaxSize())
        } else {
            PlayMark(Modifier.size(32.dp))
        }
        if (label != null) {
            Text(
                text = label,
                style = EditorialType.caption,
                color = TextSecondary,
                modifier = Modifier.align(Alignment.BottomStart).padding(Spacing.sm),
            )
        }
    }
}

@Composable
fun LeadStory(title: String, meta: String, modifier: Modifier = Modifier, imageUrl: String? = null, onClick: () -> Unit = {}) {
    Column(modifier.clickable(onClick = onClick)) {
        // Article imagery stays square-cornered.
        MediaThumb(Modifier.fillMaxWidth(), shape = RectangleShape, imageUrl = imageUrl)
        Spacer(Modifier.height(Spacing.md))
        Text(title, style = EditorialType.headlineLg, color = TextHeadline)
        Spacer(Modifier.height(Spacing.xs))
        Text(meta, style = EditorialType.caption, color = TextSecondary)
    }
}

@Composable
fun PosterCard(
    title: String,
    meta: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    posterUrl: String? = null,
    onClick: () -> Unit = {},
) {
    Column(modifier.width(132.dp).clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(CardShape)
                .background(SurfaceHigher),
            contentAlignment = Alignment.Center,
        ) {
            if (posterUrl != null) {
                NetworkImage(url = posterUrl, modifier = Modifier.fillMaxSize())
            } else {
                PlayMark(Modifier.size(28.dp), tint = Slate)
            }
            if (badge != null) {
                Text(
                    text = badge,
                    style = EditorialType.caption,
                    color = Ink,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(Spacing.sm)
                        .clip(BadgeShape)
                        .background(TextPrimary)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = title,
            style = EditorialType.headlineSm,
            color = TextHeadline,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(meta, style = EditorialType.caption, color = TextSecondary)
    }
}

@Composable
fun MostPopularRow(rank: Int, title: String, meta: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = rank.toString(),
                style = EditorialType.headlineLg,
                color = Slate,
                modifier = Modifier.width(48.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = EditorialType.headlineSm,
                    color = TextHeadline,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xxs))
                Text(meta, style = EditorialType.caption, color = TextSecondary)
            }
            Text(
                text = "›",
                style = EditorialType.headlineSm,
                color = Slate,
            )
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/** Broadcast-style section rail (teal / crimson) from the network pages. */
@Composable
fun SectionRail(label: String, color: Color, modifier: Modifier = Modifier) {
    Row(modifier = modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(20.dp).background(color))
        Spacer(Modifier.width(Spacing.md))
        Text(label.uppercase(), style = EditorialType.labelBlack, color = TextHeadline)
    }
}

@Composable
fun ContinueWatchingCard(
    title: String,
    subtitle: String,
    progress: Float,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(color = HairlineDark)
        Column(Modifier.padding(vertical = Spacing.lg)) {
            Text(title, style = EditorialType.headlineMd, color = TextHeadline)
            Spacer(Modifier.height(Spacing.xs))
            Text(subtitle, style = EditorialType.bodySm, color = TextSecondary)
            Spacer(Modifier.height(Spacing.md))
            Box(Modifier.fillMaxWidth().height(2.dp).background(Graphite)) {
                Box(
                    Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .height(2.dp)
                        .background(TextPrimary),
                )
            }
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/** Dense row of topic / genre chips separated by hairlines. */
@Composable
fun TopicRow(topics: List<String>, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        topics.forEach { topic ->
            Text(topic, style = EditorialType.bodySm, color = TextPrimary)
        }
    }
}
