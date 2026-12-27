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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.backend.SharedBackendClient
import com.anyfilm.app.theme.EditorialType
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
 * Phone-side TV pairing via QR scan.
 *
 * The TV initiates a pairing session and shows the QR code. This signed-in
 * phone scans the QR, parses `anyfilm://pair?token=…`, extracts the token and
 * binds the TV to the current account with `POST /v1/pairing/complete`.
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
    var progress by remember { mutableIntStateOf(0) }
    var doneDeviceName by remember { mutableStateOf<String?>(null) }
    var scanResetKey by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()

    fun resetToScan() {
        busy = false
        error = null
        statusText = null
        progress = 0
        scanResetKey += 1
    }

    fun onQrScanned(qrPayload: String) {
        if (!loggedIn) {
            error = "Masuk ke akun dulu untuk menghubungkan TV."
            return
        }
        if (busy) return
        // Parse: anyfilm://pair?token=TOKEN
        val token = runCatching {
            val uri = qrPayload.removePrefix("anyfilm://pair")
            if (uri == qrPayload) {
                // Not the expected scheme; try just token=value
                if (qrPayload.contains("=")) {
                    qrPayload.split("&").mapNotNull { segment ->
                        segment.split("=", limit = 2).takeIf { it.size == 2 && it[0] == "token" }?.get(1)
                    }.firstOrNull()
                } else null
            } else {
                val query = if (uri.startsWith("?")) uri.drop(1) else uri
                query.split("&").mapNotNull { segment ->
                    segment.split("=", limit = 2).takeIf { it.size == 2 && it[0] == "token" }?.get(1)
                }.firstOrNull()
            }
        }.getOrNull()

        if (token.isNullOrBlank()) {
            error = "QR tidak valid. Pastikan memindai QR dari TV."
            return
        }

        busy = true
        error = null
        statusText = "Menghubungkan ke TV…"
        progress = 25

        scope.launch {
            try {
                val result = client.completePairing(qrToken = token)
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
                error = e.message?.takeIf { it.isNotBlank() } ?: "Pairing gagal. Coba lagi."
                statusText = null
                progress = 0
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
                    // ── QR scanner ───────────────────────────────────────────────
                    Text(
                        text = if (!loggedIn) "Masuk ke akun dulu untuk menghubungkan TV."
                        else "Tampilkan QR di layar TV lalu arahkan kamera ke QR.",
                        style = EditorialType.caption,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(Spacing.md))

                    key(scanResetKey) {
                        QrScannerView(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp),
                            onQrScanned = { payload ->
                                if (!busy) onQrScanned(payload)
                            },
                        )
                    }

                    error?.let { message ->
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            message,
                            style = EditorialType.caption,
                            color = LiveRed,
                            textAlign = TextAlign.Center,
                        )
                    }
                    if (statusText != null) {
                        Spacer(Modifier.height(Spacing.md))
                        PairingProgressBar(progress = progress)
                        Spacer(Modifier.height(Spacing.xs))
                        Text(text = statusText.orEmpty(), style = EditorialType.caption, color = TextSecondary)
                    }
                    if (error != null && !busy) {
                        Spacer(Modifier.height(Spacing.md))
                        DarkPill("Scan lagi") { resetToScan() }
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
            .background(Color(0xFF323232)),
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
