package com.meterpulse.app.ui.qr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.meterpulse.app.R
import com.meterpulse.app.data.qr.MeterQrImageAnalyzer
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Compact 100 % offline CameraX QR scanner for MeterPulse meter stickers (`meterpulse://meter/{id}`).
 *
 * Guardrails:
 * - Single-fire lock in both [MeterQrImageAnalyzer] and UI navigation callback.
 * - Immediately turns off torch on match, `ON_STOP`, and `onDispose` so flashlight never leaks
 *   into the subsequent OCR scanner.
 * - Foreign QR payloads trigger only a brief non-actionable hint and are never opened.
 */
@Composable
fun QrScannerScreen(
    onClose: () -> Unit,
    onMeterQrScanned: (meterId: Long) -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasRequestedPermissionOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasRequestedPermissionOnce = true
        hasCameraPermission = granted
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(onBack = onClose)

    if (!hasCameraPermission) {
        val showRationale = activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        val permanentlyDenied = hasRequestedPermissionOnce && !showRationale

        QrCameraPermissionView(
            permanentlyDenied = permanentlyDenied,
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
                context.startActivity(intent)
            },
            onClose = onClose,
        )
    } else {
        QrCameraLiveView(
            onClose = onClose,
            onMeterQrScanned = onMeterQrScanned,
        )
    }
}

@Composable
private fun QrCameraLiveView(
    onClose: () -> Unit,
    onMeterQrScanned: (meterId: Long) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundUseCases by remember { mutableStateOf<List<UseCase>>(emptyList()) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf(false) }
    var foreignQrNoticeCounter by remember { mutableStateOf(0) }
    var showForeignQrNotice by remember { mutableStateOf(false) }
    var hasNavigated by remember { mutableStateOf(false) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }

    // Unbinds strictly this screen's own CameraX UseCases (never global unbindAll()) so
    // an incoming OcrScannerScreen's freshly bound camera session is never torn down during
    // Compose navigation exit transitions.
    fun releaseOwnCamera() {
        boundCamera?.let { cam ->
            if (cam.cameraInfo.hasFlashUnit()) {
                runCatching { cam.cameraControl.enableTorch(false) }
            }
        }
        torchEnabled = false
        val own = boundUseCases
        if (own.isNotEmpty()) {
            runCatching { boundProvider?.unbind(*own.toTypedArray()) }
            boundUseCases = emptyList()
        }
        boundCamera = null
    }

    val analyzer = remember {
        MeterQrImageAnalyzer(
            onValidMeterQr = { meterId ->
                coroutineScope.launch {
                    if (hasNavigated) return@launch
                    hasNavigated = true
                    // Immediately release QR camera UseCases on the Main thread BEFORE navigating
                    // so OcrScannerScreen binds to a completely free camera session.
                    releaseOwnCamera()
                    onMeterQrScanned(meterId)
                }
            },
            onForeignQrDetected = {
                coroutineScope.launch {
                    foreignQrNoticeCounter++
                    showForeignQrNotice = true
                }
            },
        )
    }

    LaunchedEffect(foreignQrNoticeCounter) {
        if (foreignQrNoticeCounter > 0) {
            delay(2_200L)
            showForeignQrNotice = false
        }
    }

    LaunchedEffect(boundCamera, torchEnabled) {
        val cam = boundCamera ?: return@LaunchedEffect
        if (cam.cameraInfo.hasFlashUnit()) {
            runCatching { cam.cameraControl.enableTorch(torchEnabled) }
        }
    }

    DisposableEffect(lifecycleOwner, boundCamera) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                boundCamera?.let { cam ->
                    if (cam.cameraInfo.hasFlashUnit()) {
                        runCatching { cam.cameraControl.enableTorch(false) }
                    }
                }
                torchEnabled = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(lifecycleOwner) {
        runCatching {
            val provider = context.awaitQrCameraProvider()
            boundProvider = provider

            val preview = Preview.Builder().build().apply {
                setSurfaceProvider { req -> surfaceRequest = req }
            }

            val resolutionSelector = ResolutionSelector.Builder()
                .setResolutionStrategy(
                    ResolutionStrategy(
                        Size(1280, 720),
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                    ),
                )
                .build()

            val imageAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .apply {
                    setAnalyzer(analysisExecutor, analyzer)
                }

            if (boundUseCases.isNotEmpty()) {
                runCatching { provider.unbind(*boundUseCases.toTypedArray()) }
                boundUseCases = emptyList()
            }
            val ownUseCases = listOf<UseCase>(preview, imageAnalysis)
            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageAnalysis,
            )
            boundUseCases = ownUseCases
            boundCamera = camera
            hasFlashUnit = camera.cameraInfo.hasFlashUnit()
            cameraError = false
        }.onFailure {
            cameraError = true
            torchEnabled = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.close()
            releaseOwnCamera()
            analysisExecutor.shutdown()
        }
    }

    val accentColor = MaterialTheme.colorScheme.primary

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        val req = surfaceRequest
        if (req != null && !cameraError) {
            CameraXViewfinder(
                surfaceRequest = req,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        QrSquareOverlay(
            accentColor = accentColor,
            modifier = Modifier.fillMaxSize(),
        )

        // Top bar: Close, Title, Torch toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(
                onClick = onClose,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.55f),
                    contentColor = Color.White,
                ),
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.qr_scanner_close_cd),
                )
            }

            Text(
                text = stringResource(R.string.qr_scanner_title),
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            IconButton(
                onClick = { torchEnabled = !torchEnabled },
                enabled = hasFlashUnit && !cameraError,
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = if (torchEnabled) accentColor else Color.Black.copy(alpha = 0.55f),
                    contentColor = if (torchEnabled) Color.Black else Color.White,
                    disabledContainerColor = Color.Black.copy(alpha = 0.35f),
                    disabledContentColor = Color.White.copy(alpha = 0.4f),
                ),
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
            ) {
                Icon(
                    imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                    contentDescription = when {
                        !hasFlashUnit -> stringResource(R.string.ocr_torch_unavailable_cd)
                        torchEnabled -> stringResource(R.string.ocr_torch_on_cd)
                        else -> stringResource(R.string.ocr_torch_off_cd)
                    },
                )
            }
        }

        // Bottom hint & foreign-QR notice
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AnimatedVisibility(
                visible = showForeignQrNotice,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xFF451A03),
                ) {
                    Text(
                        text = stringResource(R.string.qr_scanner_foreign_qr_hint),
                        style = MaterialTheme.typography.labelLarge,
                        color = Color(0xFFFBBF24),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.Black.copy(alpha = 0.68f),
            ) {
                Text(
                    text = if (cameraError) {
                        stringResource(R.string.ocr_status_camera_error)
                    } else {
                        stringResource(R.string.qr_scanner_hint)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun QrSquareOverlay(
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Offscreen
        },
    ) {
        val boxSide = minOf(size.width, size.height) * 0.64f
        val left = (size.width - boxSide) / 2f
        val top = (size.height - boxSide) / 2f
        val cutout = Rect(left = left, top = top, right = left + boxSide, bottom = top + boxSide)

        drawRect(color = Color.Black.copy(alpha = 0.56f))
        drawRoundRect(
            color = Color.Transparent,
            topLeft = cutout.topLeft,
            size = cutout.size,
            cornerRadius = CornerRadius(24.dp.toPx(), 24.dp.toPx()),
            blendMode = BlendMode.Clear,
        )

        val cornerLen = 28.dp.toPx()
        val strokePx = 3.5.dp.toPx()
        val stroke = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            // Top-left
            moveTo(cutout.left, cutout.top + cornerLen)
            lineTo(cutout.left, cutout.top)
            lineTo(cutout.left + cornerLen, cutout.top)
            // Top-right
            moveTo(cutout.right - cornerLen, cutout.top)
            lineTo(cutout.right, cutout.top)
            lineTo(cutout.right, cutout.top + cornerLen)
            // Bottom-left
            moveTo(cutout.left, cutout.bottom - cornerLen)
            lineTo(cutout.left, cutout.bottom)
            lineTo(cutout.left + cornerLen, cutout.bottom)
            // Bottom-right
            moveTo(cutout.right - cornerLen, cutout.bottom)
            lineTo(cutout.right, cutout.bottom)
            lineTo(cutout.right, cutout.bottom - cornerLen)
        }
        drawPath(path = path, color = accentColor, style = stroke)
    }
}

@Composable
private fun QrCameraPermissionView(
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.qr_scanner_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.qr_scanner_close_cd),
                    )
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(72.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.ocr_permission_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = if (permanentlyDenied) {
                        stringResource(R.string.ocr_permission_denied_permanently)
                    } else {
                        stringResource(R.string.qr_scanner_permission_rationale)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = if (permanentlyDenied) onOpenSettings else onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = if (permanentlyDenied) Icons.Rounded.Settings else Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = if (permanentlyDenied) {
                            stringResource(R.string.ocr_permission_settings_action)
                        } else {
                            stringResource(R.string.ocr_permission_grant_action)
                        },
                    )
                }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(text = stringResource(R.string.qr_scanner_close_cd))
                }
            }
        }
    }
}

private suspend fun Context.awaitQrCameraProvider(): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener(
            {
                try {
                    continuation.resume(future.get())
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                }
            },
            ContextCompat.getMainExecutor(this),
        )
    }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
