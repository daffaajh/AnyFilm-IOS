package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.TrendingTopics
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.MiniPill
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.SectionEyebrow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * Dedupes by provider+id and floats the closest title matches first:
 * exact → prefix → contains → rest, newer releases first inside each bucket.
 */
internal fun rankSearchResults(query: String, items: List<Movie>): List<Movie> {
    val q = query.trim().lowercase()
    val distinct = items.distinctBy { "${it.provider}:${it.id}" }
    if (q.isEmpty()) return distinct
    return distinct.sortedWith(
        compareByDescending<Movie> { it.title.trim().lowercase() == q }
            .thenByDescending { it.title.lowercase().startsWith(q) }
            .thenByDescending { it.title.lowercase().contains(q) }
            .thenBy { it.title.length }
            .thenByDescending { it.year?.toIntOrNull() ?: 0 },
    )
}

@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpen: (Movie) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Movie>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(query, reload) {
        if (query.length < 2) {
            results = emptyList()
            error = null
            loading = false
            return@LaunchedEffect
        }
        delay(450)
        loading = true
        error = null
        // Old keystrokes must not overwrite newer ones: let cancellation propagate.
        val archive = try {
            ArchiveApi.search(query)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }
        val movieBox = try {
            SharedMovieBoxClient.searchMovies(query)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }
        results = rankSearchResults(query, archive + movieBox)
        if (results.isEmpty()) error = "No results for \"$query\""
        loading = false
    }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "‹ Back",
                style = EditorialType.bodySm,
                color = TextSecondary,
                modifier = Modifier.clickable(onClick = onBack),
            )
        }
        HorizontalDivider(color = HairlineDark)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                textStyle = EditorialType.headlineMd.copy(color = TextHeadline),
                cursorBrush = SolidColor(JazeeraOrange),
                singleLine = true,
                modifier = Modifier.weight(1f),
                decorationBox = { innerTextField ->
                    Column {
                        if (query.isEmpty()) {
                            Text("Search films…", style = EditorialType.headlineMd, color = TextSecondary)
                        }
                        innerTextField()
                        Spacer(Modifier.height(Spacing.md))
                        HorizontalDivider(color = HairlineDark)
                    }
                },
            )
            if (query.isNotEmpty()) {
                Text(
                    text = "✕",
                    style = EditorialType.bodySm,
                    color = TextSecondary,
                    modifier = Modifier
                        .padding(start = Spacing.md)
                        .clickable { query = "" },
                )
            }
        }

        when {
            query.length < 2 -> {
                Column(
                    Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
                ) {
                    SectionEyebrow("Trending")
                    Spacer(Modifier.height(Spacing.md))
                    TrendingTopics.chunked(3).forEach { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.lg),
                            modifier = Modifier.padding(vertical = Spacing.xs),
                        ) {
                            row.forEach { topic ->
                                Text(
                                    text = topic,
                                    style = EditorialType.bodySm,
                                    color = TextPrimary,
                                    modifier = Modifier.clickable { query = topic },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        text = "Ketik minimal 2 huruf untuk mencari di MovieBox & Internet Archive.",
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )
                }
            }

            loading -> LoadingBlock(label = "Mencari di MovieBox & Archive…")
            error != null -> ErrorBlock(error!!) { reload++ }
            else -> {
                val movieBoxCount = results.count { it.provider == Provider.MovieBox }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${results.size} results · MovieBox $movieBoxCount · Archive ${results.size - movieBoxCount}",
                        style = EditorialType.caption,
                        color = TextSecondary,
                    )
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(results, key = { "${it.provider}:${it.id}" }) { item ->
                        SearchResultRow(item) { onOpen(item) }
                        HorizontalDivider(color = HairlineDark)
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchResultRow(item: Movie, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetworkImage(
            url = item.posterUrl,
            modifier = Modifier.width(56.dp).height(80.dp),
            contentDescription = item.title,
        )
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = EditorialType.headlineSm,
                color = TextHeadline,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(Spacing.xxs))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.year ?: "—",
                    style = EditorialType.caption,
                    color = TextSecondary,
                )
                Spacer(Modifier.width(Spacing.sm))
                MiniPill(item.provider.name)
            }
        }
        Text("›", style = EditorialType.headlineSm, color = TextSecondary)
    }
}
