package com.anyfilm.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anyfilm.app.data.backend.SharedBackendClient
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.HairlineDark
import com.anyfilm.app.theme.Ink
import com.anyfilm.app.theme.JazeeraOrange
import com.anyfilm.app.theme.LiveRed
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.Success
import com.anyfilm.app.theme.SurfaceDark
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the "Terhubung" success state stays before the dialog closes. */
private const val PAIRING_DONE_HOLD_MS = 1_400L

/**
 * Phone-side TV pairing.
 *
 * Pairing is TV-initiated only: the TV shows the QR/code and this signed-in
 * phone binds that TV to the current account with `POST /v1/pairing/complete`.
 * A phone must never call `/v1/pairing/initiate` (the backend rejects it with
 * 403 `pairing_tv_only`), so this dialog only accepts the code shown by the TV.
 */
@Composable
fun PairingDialog(
    isTv: Boolean,
    onDismiss: () -> Unit,
    onPaired: (deviceName: String?) -> Unit,
) {
    val client = SharedBackendClient
    val loggedIn = client.isLoggedIn
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableStateOf(0) }
    var codeInput by remember { mutableStateOf("") }
    var doneDeviceName by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun submitCode() {
        val code = codeInput.trim().uppercase()
        if (code.length < 6) {
            error = "Masukkan 6 karakter kode dari TV."
            return
        }
        if (!loggedIn) {
            error = "Masuk ke akun dulu untuk menghubungkan TV."
            return
        }
        if (busy) return
        busy = true
        error = null
        statusText = "Menghubungkan ke TV…"
        progress = 25
        scope.launch {
            try {
                val result = client.completePairing(code)
                progress = 100
                statusText = "Terhubung"
                doneDeviceName = result.deviceName?.takeIf { it.isNotBlank() }
                    ?: result.completedByName?.takeIf { it.isNotBlank() }
                    ?: "TV"
                delay(PAIRING_DONE_HOLD_MS)
                onPaired(doneDeviceName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message?.takeIf { it.isNotBlank() } ?: "Kode pairing tidak valid."
                statusText = null
                progress = 0
            } finally {
                busy = false
            }
        }
    }

    val done = doneDeviceName != null && progress >= 100 && error == null

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = SurfaceDark,
        title = {
            Text(
                text = if (done) "Terhubung" else "Hubungkan TV",
                style = EditorialType.headlineSm,
                color = TextHeadline,
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (done) {
                    DoneBadge()
                    Spacer(Modifier.height(Spacing.md))
                    Text(
                        text = doneDeviceName?.takeIf { it.isNotBlank() }?.let { "$it terhubung" }
                            ?: "Perangkat terhubung",
                        style = EditorialType.headlineSm,
                        color = TextHeadline,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Spacing.xxs))
                    Text(
                        text = "TV siap menerima tontonan dari akun Anda.",
                        style = EditorialType.caption,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    PairingProgressBar(progress = 100)
                } else {
                    Text(
                        text = "Ketik kode 6 karakter yang tampil saat TV membuka layar pairing.",
                        style = EditorialType.caption,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    BasicTextField(
                        value = codeInput,
                        onValueChange = { raw ->
                            codeInput = raw.uppercase().filter { it.isLetterOrDigit() }.take(6)
                            error = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = EditorialType.headlineMd.copy(
                            color = TextHeadline,
                            letterSpacing = 6.sp,
                            textAlign = TextAlign.Center,
                        ),
                        singleLine = true,
                        cursorBrush = SolidColor(JazeeraOrange),
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Characters,
                            keyboardType = KeyboardType.Ascii,
                            imeAction = ImeAction.Done,
                        ),
                        decorationBox = { innerTextField ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(Spacing.sm))
                                        .background(Graphite)
                                        .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (codeInput.isEmpty()) {
                                        Text("ABC123", style = EditorialType.headlineMd, color = TextSecondary)
                                    }
                                    innerTextField()
                                }
                                Spacer(Modifier.height(Spacing.xs))
                                HorizontalDivider(color = HairlineDark)
                            }
                        },
                    )
                    error?.let { message ->
                        Spacer(Modifier.height(Spacing.sm))
                        Text(message, style = EditorialType.caption, color = LiveRed, textAlign = TextAlign.Center)
                    }
                    if (statusText != null) {
                        Spacer(Modifier.height(Spacing.md))
                        PairingProgressBar(progress = progress)
                        Spacer(Modifier.height(Spacing.xs))
                        Text(text = statusText.orEmpty(), style = EditorialType.caption, color = TextSecondary)
                    }
                    Spacer(Modifier.height(Spacing.md))
                    DarkPill(if (busy) "Menghubungkan…" else "Hubungkan") {
                        if (!busy) submitCode()
                    }
                }
            }
        },
        confirmButton = {
            Text(
                text = if (done) "Selesai" else "Tutup",
                style = EditorialType.button,
                color = TextSecondary,
                modifier = Modifier
                    .clickable(enabled = !busy) { if (done) onPaired(doneDeviceName) else onDismiss() }
                    .padding(horizontal = Spacing.sm, vertical = Spacing.xs),
            )
        },
    )
}

@Composable
private fun PairingProgressBar(progress: Int) {
    val fraction = (progress.coerceIn(0, 100)) / 100f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(CircleShape)
            .background(Graphite),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction)
                .height(4.dp)
                .clip(CircleShape)
                .background(if (fraction >= 1f) Success else JazeeraOrange),
        )
    }
}

@Composable
private fun DoneBadge() {
    var popped by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { popped = true }
    val scale by animateFloatAsState(
        targetValue = if (popped) 1f else 0.4f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "pairing-done",
    )
    Box(
        modifier = Modifier
            .size(72.dp)
            .scale(scale)
            .clip(CircleShape)
            .background(Success),
        contentAlignment = Alignment.Center,
    ) {
        Text("✓", style = EditorialType.headlineMd, color = Ink)
    }
}
