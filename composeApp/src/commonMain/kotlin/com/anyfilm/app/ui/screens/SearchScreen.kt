package com.anyfilm.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.ArchiveApi
import com.anyfilm.app.data.Movie
import com.anyfilm.app.data.TrendingTopics
import com.anyfilm.app.data.provider.SharedMovieBoxClient
import com.anyfilm.app.theme.CanvasDark
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import com.anyfilm.app.ui.components.ErrorBlock
import com.anyfilm.app.ui.components.LoadingBlock
import com.anyfilm.app.ui.components.NetworkImage
import com.anyfilm.app.ui.components.SectionEyebrow
import com.anyfilm.app.ui.components.TopicRow
import kotlinx.coroutines.delay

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
        val archiveResult = runCatching { ArchiveApi.search(query) }
        val movieBoxResult = runCatching { SharedMovieBoxClient.searchMovies(query) }
        val archive = archiveResult.getOrDefault(emptyList())
        val movieBox = movieBoxResult.getOrDefault(emptyList())
        results = archive + movieBox
        if (archive.isEmpty() && movieBox.isEmpty()) {
            error = when {
                archiveResult.isFailure && movieBoxResult.isFailure ->
                    archiveResult.exceptionOrNull()?.message ?: "Network error"
                else -> "No results for \"$query\""
            }
        }
        loading = false
    }

    Column(
        modifier
            .fillMaxSize()
            .background(CanvasDark)
            .verticalScroll(rememberScrollState()),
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

        BasicTextField(
            value = query,
            onValueChange = { query = it },
            textStyle = EditorialType.headlineMd.copy(color = TextHeadline),
            cursorBrush = SolidColor(JazeeraOrange),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.lg, vertical = Spacing.lg),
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

        when {
            query.length < 2 -> {
                Column(Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.lg)) {
                    SectionEyebrow("Trending")
                    Spacer(Modifier.height(Spacing.md))
                    TopicRow(TrendingTopics)
                }
            }

            loading -> LoadingBlock()
            error != null -> ErrorBlock(error!!) { reload++ }
            results.isEmpty() -> LoadingBlock(label = "No results")
            else -> results.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(item) }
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
                        Text(item.title, style = EditorialType.headlineSm, color = TextHeadline)
                        Spacer(Modifier.height(Spacing.xxs))
                        Text(item.year ?: "", style = EditorialType.caption, color = TextSecondary)
                    }
                    Text("›", style = EditorialType.headlineSm, color = TextSecondary)
                }
                HorizontalDivider(color = HairlineDark)
            }
        }
    }
}
