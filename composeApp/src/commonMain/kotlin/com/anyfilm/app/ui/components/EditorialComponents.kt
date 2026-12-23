package com.anyfilm.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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

// ── Shared measures ─────────────────────────────────────────────────────

/** 44pt minimum touch target: compact visuals keep their size, the tap area grows. */
val MinTouchTarget = 44.dp

/** The one poster proportion used by the hero, cards and skeleton: 2:3 portrait. */
val PosterAspectRatio: Float = 2f / 3f

/** Default rail width of a poster card. */
val PosterCardWidth = 132.dp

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

/** Hierarchy for eyebrow labels: the standing section eyebrow or a quieter sub-label. */
enum class EyebrowLevel { Section, Subsection }

@Composable
fun SectionEyebrow(
    label: String,
    modifier: Modifier = Modifier,
    level: EyebrowLevel = EyebrowLevel.Section,
) {
    val section = level == EyebrowLevel.Section
    Row(
        modifier = modifier.semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(if (section) 8.dp else 4.dp)
                .height(if (section) 20.dp else 14.dp)
                .background(if (section) JazeeraOrange else Slate),
        )
        Spacer(Modifier.width(Spacing.xs))
        Text(
            text = label.uppercase(),
            style = if (section) EditorialType.eyebrow else EditorialType.labelBlack,
            color = if (section) TextSecondary else Slate,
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

/**
 * Calm caption strip for catalog surfaces that are not actually live: an
 * uppercase section label, one line of context, and a closing hairline.
 * LiveBadge / BreakingBand stay reserved for real live state.
 */
@Composable
fun CaptionStrip(label: String, text: String, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label.uppercase(), style = EditorialType.labelBlack, color = TextHeadline)
            Spacer(Modifier.width(Spacing.md))
            Text(
                text = text,
                style = EditorialType.bodySm,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        HorizontalDivider(color = HairlineDark)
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

/**
 * Wraps a compact pill in the 44pt minimum touch target. The pill keeps its
 * visual size; only the tappable (and ripple) box grows, clipped to the pill.
 */
@Composable
private fun PillTouchBox(
    modifier: Modifier = Modifier,
    selected: Boolean? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .sizeIn(minWidth = MinTouchTarget, minHeight = MinTouchTarget)
            .clip(PillShape)
            .then(
                if (selected == null) {
                    Modifier.clickable(onClick = onClick)
                } else {
                    Modifier.selectable(selected = selected, onClick = onClick)
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun PillLabel(text: String, selected: Boolean) {
    Text(
        text = text,
        style = EditorialType.button,
        color = if (selected) Ink else TextPrimary,
        modifier = Modifier
            .clip(PillShape)
            .background(if (selected) TextPrimary else Graphite)
            .padding(horizontal = 17.dp, vertical = 6.dp),
    )
}

/** The standing action shape: compact pill. In dark polarity it flips to a light fill. */
@Composable
fun DarkPill(
    text: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    PillTouchBox(modifier = modifier, onClick = onClick) {
        PillLabel(text = text, selected = true)
    }
}

/** Selectable pill: mist fill when active, graphite when idle. */
@Composable
fun ChoicePill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {},
) {
    PillTouchBox(modifier = modifier, selected = selected, onClick = onClick) {
        PillLabel(text = text, selected = selected)
    }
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

/** Flat poster frame shared by media thumbs, the hero and poster cards. */
@Composable
private fun PosterArtwork(
    modifier: Modifier = Modifier,
    posterUrl: String? = null,
    placeholderSize: Dp = 28.dp,
    placeholderTint: Color = Slate,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier = modifier.background(SurfaceHigher),
        contentAlignment = Alignment.Center,
    ) {
        if (posterUrl != null) {
            NetworkImage(url = posterUrl, modifier = Modifier.fillMaxSize())
        } else {
            PlayMark(Modifier.size(placeholderSize), tint = placeholderTint)
        }
        overlay()
    }
}

@Composable
fun MediaThumb(
    modifier: Modifier = Modifier,
    shape: Shape = CardShape,
    label: String? = null,
    imageUrl: String? = null,
    aspect: Float = 16f / 9f,
) {
    Box(
        modifier = modifier.clip(shape).aspectRatio(aspect),
        contentAlignment = Alignment.Center,
    ) {
        PosterArtwork(
            modifier = Modifier.fillMaxSize(),
            posterUrl = imageUrl,
            placeholderSize = 32.dp,
            placeholderTint = TextSecondary,
        )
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

/**
 * Editorial hero: a 2:3 poster on the left (~40% of the row) with the headline
 * and metadata stacked on the right, closed by a hairline. Poster art stays
 * square-cornered per DESIGN.md.
 */
@Composable
fun HeroStory(
    title: String,
    meta: String,
    modifier: Modifier = Modifier,
    kicker: String? = null,
    posterUrl: String? = null,
    onClick: () -> Unit = {},
) {
    Column(modifier.clickable(onClick = onClick)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = Spacing.lg),
        ) {
            PosterArtwork(
                modifier = Modifier
                    .weight(0.4f)
                    .aspectRatio(PosterAspectRatio),
                posterUrl = posterUrl,
            )
            Spacer(Modifier.width(Spacing.lg))
            Column(Modifier.weight(0.6f)) {
                if (kicker != null) {
                    Text(kicker.uppercase(), style = EditorialType.labelBlack, color = TextSecondary)
                    Spacer(Modifier.height(Spacing.sm))
                }
                Text(
                    text = title,
                    style = EditorialType.headlineMd,
                    color = TextHeadline,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.sm))
                Text(meta, style = EditorialType.caption, color = TextSecondary)
            }
        }
        HorizontalDivider(color = HairlineDark)
    }
}

/**
 * Quiet loading state for editorial surfaces: flat SurfaceHigher blocks with
 * short Graphite text bars. No gradient, no shadow.
 */
@Composable
fun EditorialSkeleton(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.lg, vertical = Spacing.xl)) {
            Box(
                Modifier
                    .weight(0.4f)
                    .aspectRatio(PosterAspectRatio)
                    .background(SurfaceHigher),
            )
            Spacer(Modifier.width(Spacing.lg))
            Column(Modifier.weight(0.6f)) {
                Box(Modifier.fillMaxWidth(0.92f).height(22.dp).background(SurfaceHigher))
                Spacer(Modifier.height(Spacing.sm))
                Box(Modifier.fillMaxWidth(0.7f).height(22.dp).background(SurfaceHigher))
                Spacer(Modifier.height(Spacing.md))
                Box(Modifier.fillMaxWidth(0.45f).height(10.dp).background(Graphite))
            }
        }
        HorizontalDivider(color = HairlineDark)
        Row(
            modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            repeat(3) {
                Column(Modifier.weight(1f)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(PosterAspectRatio).background(SurfaceHigher))
                    Spacer(Modifier.height(Spacing.sm))
                    Box(Modifier.fillMaxWidth(0.85f).height(10.dp).background(Graphite))
                    Spacer(Modifier.height(Spacing.xs))
                    Box(Modifier.fillMaxWidth(0.5f).height(8.dp).background(Graphite))
                }
            }
        }
    }
}

/**
 * Editorial empty state: an optional eyebrow, a short headline, one line of
 * context and an optional standing action. Left aligned, no Material surface.
 */
@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    eyebrow: String? = null,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Column(modifier.fillMaxWidth().padding(vertical = Spacing.xl)) {
        if (eyebrow != null) {
            SectionEyebrow(eyebrow)
            Spacer(Modifier.height(Spacing.md))
        }
        Text(title, style = EditorialType.headlineSm, color = TextHeadline)
        Spacer(Modifier.height(Spacing.xs))
        Text(message, style = EditorialType.bodySm, color = TextSecondary)
        if (actionLabel != null) {
            Spacer(Modifier.height(Spacing.lg))
            DarkPill(actionLabel, onClick = onAction)
        }
    }
}

/**
 * Compact editorial error for a section or a row: a red rule, an uppercase
 * label, the readable message and an optional retry pill. Deliberately not a
 * Material error container.
 */
@Composable
fun InlineError(
    message: String,
    modifier: Modifier = Modifier,
    label: String = "Gangguan",
    onRetry: (() -> Unit)? = null,
    retryLabel: String = "Coba lagi",
) {
    val friendly = friendlyErrorMessage(message)
    Column(modifier.fillMaxWidth().padding(vertical = Spacing.md)) {
        Box(Modifier.fillMaxWidth().height(2.dp).background(LiveRed))
        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label.uppercase(), style = EditorialType.labelBlack, color = TextHeadline)
                Spacer(Modifier.height(Spacing.xxs))
                Text(friendly, style = EditorialType.bodySm, color = TextSecondary)
                if (friendly != message && message.isNotBlank()) {
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(
                        text = message,
                        style = EditorialType.caption,
                        color = Slate,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onRetry != null) {
                Spacer(Modifier.width(Spacing.md))
                DarkPill(retryLabel, onClick = onRetry)
            }
        }
    }
}

/**
 * Rail poster card. [posterAspect] and [cardWidth] keep rails consistent while
 * letting a surface ask for a wider card or a different poster proportion.
 */
@Composable
fun PosterCard(
    title: String,
    meta: String,
    modifier: Modifier = Modifier,
    badge: String? = null,
    posterUrl: String? = null,
    onClick: () -> Unit = {},
    posterAspect: Float = PosterAspectRatio,
    cardWidth: Dp = PosterCardWidth,
    titleMaxLines: Int = 2,
) {
    Column(modifier.width(cardWidth).clickable(onClick = onClick)) {
        PosterArtwork(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(posterAspect)
                .clip(CardShape),
            posterUrl = posterUrl,
            overlay = {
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
            },
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            text = title,
            style = EditorialType.headlineSm,
            color = TextHeadline,
            maxLines = titleMaxLines,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(Spacing.xxs))
        Text(
            text = meta,
            style = EditorialType.caption,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
