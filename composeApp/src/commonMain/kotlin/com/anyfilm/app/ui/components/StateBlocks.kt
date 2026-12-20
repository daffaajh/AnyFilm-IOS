package com.anyfilm.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary

@Composable
fun LoadingBlock(modifier: Modifier = Modifier, label: String = "Loading…") {
    Box(modifier.fillMaxWidth().padding(Spacing.huge), contentAlignment = Alignment.Center) {
        Text(label, style = EditorialType.bodySm, color = TextSecondary)
    }
}

@Composable
fun ErrorBlock(message: String, modifier: Modifier = Modifier, onRetry: () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().padding(Spacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Something went wrong", style = EditorialType.headlineSm, color = TextHeadline)
        Spacer(Modifier.height(Spacing.xs))
        Text(
            text = message,
            style = EditorialType.bodySm,
            color = TextSecondary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(Spacing.lg))
        DarkPill("Retry", onClick = onRetry)
    }
}
