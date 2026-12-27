@file:OptIn(ExperimentalForeignApi::class)

package com.anyfilm.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.viewinterop.UIKitView
import com.anyfilm.app.theme.EditorialType
import com.anyfilm.app.theme.Graphite
import com.anyfilm.app.theme.Spacing
import com.anyfilm.app.theme.TextHeadline
import com.anyfilm.app.theme.TextSecondary
import kotlinx.cinterop.ExperimentalForeignApi
// AVFoundation splits many members into ObjC categories, which cinterop
// exposes as extensions; the star import keeps both mappings in scope.
import platform.AVFoundation.*
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSDate
import platform.Foundation.NSURL
import platform.Foundation.timeIntervalSince1970
import platform.QuartzCore.CATransaction
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIColor
import platform.UIKit.UIView
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import platform.darwin.dispatch_queue_t

/** Minimum gap between two QR scan callbacks so one code is not fired repeatedly. */
private const val SCAN_COOLDOWN_SECONDS = 2.0

private enum class CameraAccessState {
    Checking,
    Authorized,
    Denied,
    Unavailable,
}

/**
 * Native iOS QR scanner backed by AVFoundation.
 *
 * Requests camera permission if undetermined, renders the live camera preview
 * inside a [UIKitView] with a [CameraPreviewView] that keeps the preview layer
 * sized to its bounds, and delivers scanned QR payloads on the main queue with
 * a ~2-second cooldown. Shows an Indonesian recovery notice (Settings / Retry)
 * when camera access is denied or no camera hardware is available.
 */
@Composable
actual fun QrScannerView(
    modifier: Modifier,
    onQrScanned: (String) -> Unit,
) {
    val latestOnQrScanned by rememberUpdatedState(onQrScanned)
    var retryKey by remember { mutableIntStateOf(0) }
    var accessState by remember { mutableStateOf(CameraAccessState.Checking) }

    LaunchedEffect(retryKey) {
        when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> {
                accessState = if (hasVideoCamera()) {
                    CameraAccessState.Authorized
                } else {
                    CameraAccessState.Unavailable
                }
            }
            AVAuthorizationStatusNotDetermined -> {
                accessState = CameraAccessState.Checking
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    dispatch_async(dispatch_get_main_queue()) {
                        accessState = when {
                            !granted -> CameraAccessState.Denied
                            hasVideoCamera() -> CameraAccessState.Authorized
                            else -> CameraAccessState.Unavailable
                        }
                    }
                }
            }
            AVAuthorizationStatusDenied,
            AVAuthorizationStatusRestricted -> {
                accessState = CameraAccessState.Denied
            }
            else -> {
                accessState = CameraAccessState.Denied
            }
        }
    }

    when (accessState) {
        CameraAccessState.Checking -> {
            ScannerNotice(
                modifier = modifier,
                title = "Meminta izin kamera…",
                body = "Izinkan akses kamera untuk memindai kode QR di layar TV.",
            )
        }
        CameraAccessState.Denied -> {
            ScannerNotice(
                modifier = modifier,
                title = "Izin kamera ditolak",
                body = "Aktifkan akses kamera di Pengaturan iOS agar bisa memindai kode QR di layar TV.",
                showSettingsButton = true,
                onRetry = { retryKey += 1 },
            )
        }
        CameraAccessState.Unavailable -> {
            ScannerNotice(
                modifier = modifier,
                title = "Kamera tidak tersedia",
                body = "Kamera tidak ditemukan di perangkat ini untuk memindai kode QR.",
                showSettingsButton = false,
                onRetry = { retryKey += 1 },
            )
        }
        CameraAccessState.Authorized -> {
            val scanner = remember(retryKey) {
                createQrScannerSession { code -> latestOnQrScanned(code) }
            }
            if (scanner == null) {
                ScannerNotice(
                    modifier = modifier,
                    title = "Kamera tidak dapat dibuka",
                    body = "Gagal menginisialisasi kamera untuk memindai kode QR.",
                    showSettingsButton = false,
                    onRetry = { retryKey += 1 },
                )
            } else {
                DisposableEffect(scanner) {
                    scanner.start()
                    onDispose {
                        scanner.stop()
                    }
                }

                Box(modifier = modifier.background(Graphite)) {
                    UIKitView(
                        factory = { CameraPreviewView(scanner.previewLayer) },
                        modifier = Modifier.fillMaxSize(),
                        onRelease = { scanner.stop() },
                    )
                }
            }
        }
    }
}

@Composable
private fun ScannerNotice(
    modifier: Modifier,
    title: String,
    body: String,
    showSettingsButton: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    Box(
        modifier = modifier.background(Graphite).padding(Spacing.lg),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                style = EditorialType.headlineSm,
                color = TextHeadline,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.sm))
            Text(
                text = body,
                style = EditorialType.caption,
                color = TextSecondary,
                textAlign = TextAlign.Center,
            )
            if (showSettingsButton || onRetry != null) {
                Spacer(Modifier.height(Spacing.md))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    if (showSettingsButton) {
                        DarkPill("Buka Pengaturan") { openAppSettings() }
                    }
                    if (onRetry != null) {
                        DarkPill("Coba lagi", onClick = onRetry)
                    }
                }
            }
        }
    }
}

private fun hasVideoCamera(): Boolean =
    AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) != null

private fun openAppSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    val app = UIApplication.sharedApplication
    if (app.canOpenURL(url)) {
        app.openURL(url, emptyMap<Any?, Any>(), null)
    }
}

/**
 * Holds all AVFoundation objects for one scanner lifetime. Keeping [delegate]
 * here prevents GC from collecting it while [AVCaptureMetadataOutput] only
 * holds a weak reference.
 */
private class QrScannerSession(
    val session: AVCaptureSession,
    val previewLayer: AVCaptureVideoPreviewLayer,
    @Suppress("unused")
    val delegate: QrMetadataDelegate,
    private val sessionQueue: dispatch_queue_t,
) {
    fun start() {
        dispatch_async(sessionQueue) {
            if (!session.isRunning()) {
                session.startRunning()
            }
        }
    }

    fun stop() {
        dispatch_async(sessionQueue) {
            if (session.isRunning()) {
                session.stopRunning()
            }
        }
    }
}

private fun createQrScannerSession(onQrScanned: (String) -> Unit): QrScannerSession? {
    val device = AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo) ?: return null
    val input = AVCaptureDeviceInput.deviceInputWithDevice(device, error = null) ?: return null

    val session = AVCaptureSession()
    session.beginConfiguration()
    if (!session.canAddInput(input)) {
        session.commitConfiguration()
        return null
    }
    session.addInput(input)

    val metadataOutput = AVCaptureMetadataOutput()
    if (!session.canAddOutput(metadataOutput)) {
        session.commitConfiguration()
        return null
    }
    session.addOutput(metadataOutput)

    val sessionQueue = dispatch_queue_create("com.anyfilm.qr.session", null)
    val metadataQueue = dispatch_queue_create("com.anyfilm.qr.metadata", null)
    val delegate = QrMetadataDelegate(onQrScanned)
    metadataOutput.setMetadataObjectsDelegate(delegate, queue = metadataQueue)

    val qrType = AVMetadataObjectTypeQRCode
    if (qrType != null && metadataOutput.availableMetadataObjectTypes.contains(qrType)) {
        metadataOutput.metadataObjectTypes = listOf(qrType)
    } else {
        session.commitConfiguration()
        return null
    }
    session.commitConfiguration()

    val previewLayer = AVCaptureVideoPreviewLayer(session = session).apply {
        videoGravity = AVLayerVideoGravityResizeAspectFill
    }

    return QrScannerSession(
        session = session,
        previewLayer = previewLayer,
        delegate = delegate,
        sessionQueue = sessionQueue,
    )
}

/**
 * Receives QR metadata from AVFoundation on the metadata queue, enforces a
 * cooldown so a steady QR code does not spam callbacks, and forwards the
 * string payload on the main queue.
 */
private class QrMetadataDelegate(
    private val onQrScanned: (String) -> Unit,
) : NSObject(), AVCaptureMetadataOutputObjectsDelegateProtocol {
    private var lastScanTimeSec: Double = 0.0

    override fun captureOutput(
        output: AVCaptureOutput,
        didOutputMetadataObjects: List<*>,
        fromConnection: AVCaptureConnection,
    ) {
        val value = didOutputMetadataObjects
            .asSequence()
            .mapNotNull { (it as? AVMetadataMachineReadableCodeObject)?.stringValue }
            .firstOrNull { it.isNotBlank() }
            ?: return

        val now = NSDate().timeIntervalSince1970
        if (now - lastScanTimeSec < SCAN_COOLDOWN_SECONDS) return
        lastScanTimeSec = now

        dispatch_async(dispatch_get_main_queue()) {
            onQrScanned(value)
        }
    }
}

/**
 * Host [UIView] that keeps [previewLayer] pinned to its bounds on every layout
 * pass without implicit CoreAnimation lag.
 */
private class CameraPreviewView(
    private val previewLayer: AVCaptureVideoPreviewLayer,
) : UIView(frame = CGRectMake(0.0, 0.0, 0.0, 0.0)) {
    init {
        backgroundColor = UIColor.blackColor
        clipsToBounds = true
        previewLayer.videoGravity = AVLayerVideoGravityResizeAspectFill
        layer.addSublayer(previewLayer)
    }

    override fun layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        previewLayer.setFrame(bounds)
        CATransaction.commit()
    }
}
