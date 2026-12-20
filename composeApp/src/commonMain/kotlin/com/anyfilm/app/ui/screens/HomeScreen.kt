package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.RailRed
import com.anyfilm.app.theme.RailTeal
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.ui.components.BreakingBand
import com.anyfilm.app.ui.components.ContinueWatchingCard
import com.anyfilm.app.ui.components.LeadStory
import com.anyfilm.app.ui.components.Masthead
import com.anyfilm.app.ui.components.MostPopularRow
import com.anyfilm.app.ui.components.PosterCard
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.components.SectionRail
import com.anyfilm.app.ui.components.TopicRow
import com.anyfilm.app.ui.components.TrendingStrip

private data class MockTitle(val title: String, val meta: String)

private val MustWatch = listOf(
    MockTitle("Nightfall Protocol", "Action · 2026 · 8.1"),
    MockTitle("Paper Lanterns", "Drama · 2025 · 7.8"),
    MockTitle("Jujutsu Kaisen", "Anime · S2 · 9.0"),
    MockTitle("The Long Coast", "Documentary · 2024 · 8.3"),
    MockTitle("Red Meridian", "Sci-Fi · 2026 · 8.6"),
)

private val MostPopular = listOf(
    MockTitle("The Perfect Storm", "Thriller · 2025"),
    MockTitle("Kota Tenggelam", "Drama · 2026"),
    MockTitle("Orbit 7", "Sci-Fi · 2024"),
    MockTitle("Sunset Boulevard", "Classic · 1950"),
)

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
    ) {
        Masthead()
        TrendingStrip(listOf("Dune", "Jujutsu Kaisen", "Castle", "AniFam"))
        BreakingBand("Final Liga Champions malam ini — siaran langsung")

        Column(Modifier.padding(horizontal = Spacing.lg)) {
            Spacer(Modifier.height(Spacing.xl))
            LeadStory(
                title = "The Last Signal",
                meta = "2026 · Sci-Fi · 2h 14m · Rating 8.4",
            )

            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Must Watch")
            Spacer(Modifier.height(Spacing.lg))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.md)) {
                items(MustWatch) { item ->
                    PosterCard(
                        title = item.title,
                        meta = item.meta,
                        badge = if (item.title == "Jujutsu Kaisen") "NEW" else null,
                    )
                }
            }

            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Live Now")
            Spacer(Modifier.height(Spacing.lg))
            SectionRail("Sports · 12 channels live", RailTeal)
            Spacer(Modifier.height(Spacing.md))
            SectionRail("News · 8 channels live", RailRed)
            Spacer(Modifier.height(Spacing.md))
            TopicRow(listOf("Football", "Basketball", "Cricket", "MotoGP"))

            Spacer(Modifier.height(Spacing.xxl))
            ContinueWatchingCard(
                title = "Jujutsu Kaisen · S2E5",
                subtitle = "Sisa 12 menit · 62% selesai",
                progress = 0.62f,
            )

            Spacer(Modifier.height(Spacing.xxl))
            SectionEyebrow("Most Popular")
            Spacer(Modifier.height(Spacing.sm))
            MostPopular.forEachIndexed { index, item ->
                MostPopularRow(rank = index + 1, title = item.title, meta = item.meta)
            }

            Spacer(Modifier.height(Spacing.huge))
        }
    }
}
