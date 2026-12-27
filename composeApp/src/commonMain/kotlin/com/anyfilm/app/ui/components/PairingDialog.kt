package com.anyfilm.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.anyfilm.app.data.backend.BackendException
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

/** Maximum TV name length accepted by the backend. */
private const val MAX_TV_NAME_LEN = 60

private val PresetTrackColor = Color(0xFF323232)

private val TV_NAME_PRESETS = listOf(
    "TV Ruang Tamu",
    "TV Kamar Tidur",
    "TV Keluarga",
    "STB TV",
)

private enum class PairingStep {
    Scan,
    Setup,
    Done,
}

/**
 * Phone-side TV pairing via QR scan + interactive TV naming setup.
 *
 * The TV initiates a pairing session and shows the QR code. This signed-in
 * phone scans the QR, parses `anyfilm://pair?token=…`, calls
 * `POST /v1/pairing/scan` to switch the TV into setup mode, lets the user
 * customize the TV name, and binds the TV with `POST /v1/pairing/complete`.
 *
 * Strictly QR-only — NO manual pairing code input.
 */
@Composable
fun PairingDialog(
    isTv: Boolean,
    onDismiss: () -> Unit,
    onPaired: (deviceName: String?) -> Unit,
) {
    val client = SharedBackendClient
    val loggedIn = client.isLoggedIn

    var step by remember { mutableStateOf(PairingStep.Scan) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var scannedToken by remember { mutableStateOf<String?>(null) }
    var tvName by remember { mutableStateOf("TV Ruang Tamu") }
    var doneDeviceName by remember { mutableStateOf<String?>(null) }
    var scanResetKey by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()

    fun resetToScan() {
        step = PairingStep.Scan
        busy = false
        error = null
        statusText = null
        progress = 0
        scannedToken = null
        scanResetKey += 1
    }

    fun onQrScanned(qrPayload: String) {
        if (!loggedIn) {
            error = "Masuk ke akun dulu untuk menghubungkan TV."
            return
        }
        if (busy || step != PairingStep.Scan) return
        // Parse: anyfilm://pair?token=TOKEN
        val token = runCatching {
            val uri = qrPayload.removePrefix("anyfilm://pair")
            if (uri == qrPayload) {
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
        }.getOrNull()?.trim()

        if (token.isNullOrBlank()) {
            error = "QR tidak valid. Pastikan memindai QR dari TV."
            return
        }

        busy = true
        error = null
        statusText = "Menyiapkan TV…"
        progress = 25

        scope.launch {
            try {
                val result = client.scanPairing(qrToken = token)
                if (result.status == "failed" || result.status == "expired") {
                    error = result.error?.takeIf { it.isNotBlank() } ?: if (result.status == "expired") {
                        "Sesi pairing sudah kedaluwarsa. Minta TV menampilkan QR baru."
                    } else {
                        "Pairing gagal. Coba lagi."
                    }
                    statusText = null
                    progress = 0
                } else {
                    scannedToken = token
                    tvName = result.deviceName
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?.take(MAX_TV_NAME_LEN)
                        ?: "TV Ruang Tamu"
                    progress = 50
                    statusText = null
                    step = PairingStep.Setup
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e) {
                    is BackendException -> e.message?.takeIf { it.isNotBlank() } ?: "Gagal memindai QR TV. Coba lagi."
                    else -> e.message?.takeIf { it.isNotBlank() } ?: "Pairing gagal. Coba lagi."
                }
                statusText = null
                progress = 0
            } finally {
                busy = false
            }
        }
    }

    fun finalizePairing() {
        val token = scannedToken ?: return
        val cleanName = tvName.trim().take(MAX_TV_NAME_LEN)
        if (busy || step != PairingStep.Setup || cleanName.isEmpty()) return
        busy = true
        error = null
        scope.launch {
            try {
                val result = client.completePairing(qrToken = token, tvName = cleanName)
                if (result.status == "failed" || result.status == "expired") {
                    error = result.error?.takeIf { it.isNotBlank() } ?: if (result.status == "expired") {
                        "Sesi pairing sudah kedaluwarsa. Scan ulang QR di TV."
                    } else {
                        "Gagal menyimpan nama TV. Coba lagi."
                    }
                } else {
                    progress = 100
                    doneDeviceName = result.deviceName?.takeIf { it.isNotBlank() } ?: cleanName
                    step = PairingStep.Done
                    delay(PAIRING_DONE_HOLD_MS)
                    onPaired(doneDeviceName)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = when (e) {
                    is BackendException -> e.message?.takeIf { it.isNotBlank() } ?: "Gagal menghubungkan TV. Coba lagi."
                    else -> e.message?.takeIf { it.isNotBlank() } ?: "Pairing gagal. Coba lagi."
                }
            } finally {
                busy = false
            }
        }
    }

    val done = step == PairingStep.Done

    AlertDialog(
        onDismissRequest = {
            if (!busy) {
                if (done) onPaired(doneDeviceName) else onDismiss()
            }
        },
        containerColor = SurfaceDark,
        title = {
            Text(
                text = when {
                    done -> "Terhubung"
                    step == PairingStep.Setup -> "Siapkan TV"
                    else -> "Hubungkan TV"
                },
                style = EditorialType.headlineSm,
                color = TextHeadline,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when (step) {
                    PairingStep.Done -> {
                        DoneBadge()
                        Spacer(Modifier.height(Spacing.md))
                        Text(
                            text = "TV '${doneDeviceName ?: "TV"}' terhubung!",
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
                    }

                    PairingStep.Setup -> {
                        // Confirmation pill
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Success.copy(alpha = 0.14f))
                                .border(1.dp, Success.copy(alpha = 0.4f), CircleShape)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Success),
                            )
                            Text(
                                text = "QR terhubung — TV dalam mode setup",
                                style = EditorialType.caption,
                                color = Success,
                            )
                        }

                        Spacer(Modifier.height(Spacing.md))
                        PairingProgressBar(progress = 50)
                        Spacer(Modifier.height(Spacing.md))

                        OutlinedTextField(
                            value = tvName,
                            onValueChange = { tvName = it.take(MAX_TV_NAME_LEN) },
                            label = { Text("Nama TV", style = EditorialType.caption) },
                            placeholder = { Text("Contoh: TV Ruang Tamu", style = EditorialType.bodySm) },
                            singleLine = true,
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextHeadline,
                                unfocusedTextColor = TextHeadline,
                                disabledTextColor = TextSecondary,
                                focusedBorderColor = JazeeraOrange,
                                unfocusedBorderColor = PresetTrackColor,
                                focusedLabelColor = JazeeraOrange,
                                unfocusedLabelColor = TextSecondary,
                                cursorColor = JazeeraOrange,
                            ),
                        )

                        Spacer(Modifier.height(Spacing.sm))

                        // Quick 1-tap preset chips (2x2 grid)
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TV_NAME_PRESETS.chunked(2).forEach { rowPresets ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    rowPresets.forEach { preset ->
                                        val selected = tvName.trim().equals(preset, ignoreCase = true)
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (selected) JazeeraOrange.copy(alpha = 0.18f)
                                                    else Ink,
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = if (selected) JazeeraOrange else PresetTrackColor,
                                                    shape = RoundedCornerShape(8.dp),
                                                )
                                                .clickable(enabled = !busy) { tvName = preset }
                                                .padding(horizontal = 10.dp, vertical = 8.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                text = preset,
                                                style = EditorialType.caption,
                                                color = if (selected) TextHeadline else TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        error?.let { message ->
                            Spacer(Modifier.height(Spacing.sm))
                            Text(
                                text = message,
                                style = EditorialType.caption,
                                color = LiveRed,
                                textAlign = TextAlign.Center,
                            )
                        }

                        Spacer(Modifier.height(Spacing.md))

                        Button(
                            onClick = { finalizePairing() },
                            enabled = !busy && tvName.isNotBlank(),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = JazeeraOrange,
                                contentColor = Ink,
                                disabledContainerColor = PresetTrackColor,
                                disabledContentColor = TextSecondary,
                            ),
                        ) {
                            Text(
                                text = if (busy) "Menyimpan…" else "Simpan & Hubungkan TV",
                                style = EditorialType.button,
                            )
                        }

                        Spacer(Modifier.height(Spacing.xs))

                        OutlinedButton(
                            onClick = { resetToScan() },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, PresetTrackColor),
                        ) {
                            Text(
                                text = "Scan ulang",
                                style = EditorialType.button,
                                color = TextSecondary,
                            )
                        }
                    }

                    PairingStep.Scan -> {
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
                                    .height(260.dp),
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
