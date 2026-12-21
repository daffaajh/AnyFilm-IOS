package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.Provider
import com.anyfilm.app.data.TrendingTopics
import com.anyfilm.app.data.provider.SharedAniFamClient
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextPrimary
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ChoicePill
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.MiniPill
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.SectionEyebrow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

private const val MAX_SEARCH_SUGGESTIONS = 8

/**
 * Trending MovieBox titles, fetched once per app session and reused for the
 * local half of the search suggestions. Failures are cached too, so typing
 * never retries the request on every keystroke.
 */
private object TrendingSuggestionCache {
    private var movies: List<Movie>? = null

    suspend fun get(): List<Movie> {
        movies?.let { return it }
        val fetched = try {
            SharedMovieBoxClient.trendingMovies()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }
        movies = fetched
        return fetched
    }
}

/**
 * Dedupes by provider+id and floats the closest title matches first:
 * exact → prefix → contains → rest, shorter titles first inside each bucket.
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
    var noResults by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var suggestions by remember { mutableStateOf<List<Movie>>(emptyList()) }
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Debounced suggestions while the query is still short (1-2 chars). Keyed
    // on the query so a new keystroke cancels the previous job.
    LaunchedEffect(query) {
        val trimmed = query.trim()
        if (trimmed.length !in 1..2) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        val local = rankSearchResults(
            trimmed,
            TrendingSuggestionCache.get().filter { it.title.contains(trimmed, ignoreCase = true) },
        )
        val aniFam = try {
            SharedAniFamClient.searchSuggest(trimmed)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }
        suggestions = (aniFam + local)
            .distinctBy { "${it.provider}:${it.id}" }
            .take(MAX_SEARCH_SUGGESTIONS)
    }

    LaunchedEffect(query, reload) {
        if (query.length < 2) {
            results = emptyList()
            error = null
            noResults = false
            loading = false
            return@LaunchedEffect
        }
        delay(450)
        loading = true
        error = null
        noResults = false
        // Old keystrokes must not overwrite newer ones: let cancellation propagate.
        var archiveFailure: Throwable? = null
        var movieBoxFailure: Throwable? = null
        val archive = try {
            ArchiveApi.search(query)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            archiveFailure = e
            emptyList()
        }
        val movieBox = try {
            SharedMovieBoxClient.searchMovies(query)
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            movieBoxFailure = e
            emptyList()
        }
        val aniFam = try {
            SharedAniFamClient.search(query)
        } catch (c: CancellationException) {
            throw c
        } catch (_: Exception) {
            emptyList()
        }
        results = rankSearchResults(query, archive + movieBox + aniFam)
        if (results.isEmpty()) {
            if (archiveFailure != null && movieBoxFailure != null) {
                error = movieBoxFailure?.message ?: archiveFailure?.message ?: "Network error"
            } else {
                noResults = true
            }
        }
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
                .clickable(onClick = onBack)
                .padding(horizontal = Spacing.lg, vertical = Spacing.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("‹ Back", style = EditorialType.bodySm, color = TextSecondary)
        }
        HorizontalDivider(color = HairlineDark)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = Spacing.lg, end = Spacing.sm, top = Spacing.lg, bottom = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                textStyle = EditorialType.headlineMd.copy(color = TextHeadline),
                cursorBrush = SolidColor(JazeeraOrange),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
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
                Box(
                    modifier = Modifier.size(44.dp).clickable { query = "" },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("✕", style = EditorialType.bodySm, color = TextSecondary)
                }
            }
        }

        if (loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = JazeeraOrange,
                trackColor = Graphite,
            )
        }

        if (suggestions.isNotEmpty()) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = "Saran pencarian",
                    style = EditorialType.caption,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.xs),
                )
                suggestions.forEach { item ->
                    SearchSuggestionRow(item) { query = item.title }
                }
                HorizontalDivider(color = HairlineDark)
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

            error != null -> ErrorBlock(error!!) { reload++ }

            noResults -> NoResults(query) { query = it }

            loading && results.isEmpty() -> LoadingBlock(label = "Mencari di MovieBox & Archive…")

            else -> {
                val movieBoxCount = results.count { it.provider == Provider.MovieBox }
                val aniFamCount = results.count { it.provider == Provider.AniFam }
                val archiveCount = results.count { it.provider == Provider.Archive }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${results.size} results · MovieBox $movieBoxCount · AniFam $aniFamCount · Archive $archiveCount",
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
private fun NoResults(query: String, onSuggestion: (String) -> Unit) {
    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg, vertical = Spacing.xl),
    ) {
        SectionEyebrow("Tidak ditemukan")
        Spacer(Modifier.height(Spacing.md))
        Text(
            text = "\"$query\" tidak ada di MovieBox atau Internet Archive.",
            style = EditorialType.headlineSm,
            color = TextHeadline,
        )
        Spacer(Modifier.height(Spacing.sm))
        Text("Coba ejaan lain atau salah satu judul trending:", style = EditorialType.bodySm, color = TextSecondary)
        Spacer(Modifier.height(Spacing.md))
        TrendingTopics.take(6).chunked(3).forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                modifier = Modifier.padding(vertical = Spacing.xs),
            ) {
                row.forEach { topic ->
                    ChoicePill(topic, selected = false) { onSuggestion(topic) }
                }
            }
        }
    }
}

@Composable
private fun SearchSuggestionRow(item: Movie, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Spacing.lg, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NetworkImage(
            url = item.posterUrl,
            modifier = Modifier.width(32.dp).height(48.dp),
            contentDescription = item.title,
        )
        Spacer(Modifier.width(Spacing.md))
        Text(
            text = item.title,
            style = EditorialType.bodySm,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(Spacing.sm))
        MiniPill(item.provider.name)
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
