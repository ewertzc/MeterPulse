package com.meterpulse.app.ui.ocr

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Rational
import android.util.Size
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.ViewPort
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.viewfinder.compose.MutableCoordinateTransformer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.meterpulse.app.R
import com.meterpulse.app.data.ocr.MeterOcrImageAnalyzer
import com.meterpulse.app.data.ocr.ReadingPhotoStorage
import com.meterpulse.app.domain.ocr.NormalizedRect
import com.meterpulse.app.domain.ocr.OcrPassKind
import com.meterpulse.app.domain.ocr.OcrPlausibilityStatus
import com.meterpulse.app.domain.ocr.OcrReadingCandidate
import com.meterpulse.app.domain.ocr.OcrStabilityState
import com.meterpulse.app.ui.common.GermanNumberFormat
import com.meterpulse.app.ui.theme.MeterPulseSwitchDefaults
import com.meterpulse.app.ui.theme.MeterPulseThemeTokens
import com.meterpulse.app.ui.theme.withTabularNumerals
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

@Composable
fun OcrScannerScreen(
    onCancel: () -> Unit,
    onApplyResult: (OcrScanTransferResult) -> Unit,
    viewModel: OcrScannerViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    val photoStorage = remember(context) { ReadingPhotoStorage(context.applicationContext) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember(photoStorage) {
        MeterOcrImageAnalyzer(
            roiRect = NormalizedRect.DefaultMeterWindow,
            evaluatePass = viewModel::evaluatePass,
            onFrameAnalyzed = { packet ->
                viewModel.onCameraFrameRecognized(
                    packet = packet,
                    photoStorage = photoStorage,
                )
            },
            onAnalysisError = {
                viewModel.onStillCaptureFailed()
            },
        )
    }

    LaunchedEffect(uiState.debugOverlayEnabled) {
        analyzer.setDebugPreviewEnabled(uiState.debugOverlayEnabled)
    }

    DisposableEffect(Unit) {
        onDispose {
            analyzer.close()
            analysisExecutor.shutdown()
        }
    }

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

    // Native Android Photo Picker — requires zero storage permissions on Android 10+.
    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        viewModel.onStillCaptureStarted()
        coroutineScope.launch {
            val bitmap = photoStorage.decodeGalleryImage(uri)
            if (bitmap == null) {
                viewModel.onGalleryImportFailed()
                return@launch
            }
            withContext(Dispatchers.IO) {
                try {
                    analyzer.setCaptureProofFrame(viewModel.uiState.value.attachProofPhoto)
                    analyzer.analyzeGalleryBitmap(bitmap)
                } finally {
                    if (!bitmap.isRecycled) {
                        bitmap.recycle()
                    }
                }
            }
        }
    }

    val launchGalleryPicker = {
        galleryLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
        )
    }

    // Re-check permission whenever returning from Android App Settings.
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

    val handleCancel = {
        viewModel.discardSessionPhoto()
        onCancel()
    }

    val handleApply = {
        val payload = viewModel.buildTransferResult()
        if (payload != null) {
            onApplyResult(payload)
        }
    }

    BackHandler(onBack = handleCancel)

    if (!hasCameraPermission && !uiState.isFromGallery && !uiState.isAnalyzingStill) {
        val showRationale = activity != null &&
            ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        val permanentlyDenied = hasRequestedPermissionOnce && !showRationale

        OcrPermissionScreen(
            permanentlyDenied = permanentlyDenied,
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
                context.startActivity(intent)
            },
            onLoadFromGallery = launchGalleryPicker,
            onFallbackManual = handleCancel,
        )
    } else {
        OcrLiveCameraContent(
            uiState = uiState,
            hasCameraPermission = hasCameraPermission,
            viewModel = viewModel,
            analyzer = analyzer,
            analysisExecutor = analysisExecutor,
            onLoadFromGallery = launchGalleryPicker,
            onCancel = handleCancel,
            onApply = handleApply,
        )
    }
}

@Composable
private fun OcrPermissionScreen(
    permanentlyDenied: Boolean,
    onRequestPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onLoadFromGallery: () -> Unit,
    onFallbackManual: () -> Unit,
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
                    text = stringResource(R.string.ocr_screen_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                IconButton(
                    onClick = onFallbackManual,
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.ocr_close_cd),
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
                            imageVector = Icons.Rounded.CameraAlt,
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
                        stringResource(R.string.ocr_permission_rationale)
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
                        imageVector = if (permanentlyDenied) Icons.Rounded.Settings else Icons.Rounded.CameraAlt,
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

                FilledTonalButton(
                    onClick = onLoadFromGallery,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(text = stringResource(R.string.ocr_gallery_full_action))
                }

                OutlinedButton(
                    onClick = onFallbackManual,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(text = stringResource(R.string.ocr_permission_manual_fallback))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OcrLiveCameraContent(
    uiState: OcrScannerUiState,
    hasCameraPermission: Boolean,
    viewModel: OcrScannerViewModel,
    analyzer: MeterOcrImageAnalyzer,
    analysisExecutor: ExecutorService,
    onLoadFromGallery: () -> Unit,
    onCancel: () -> Unit,
    onApply: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val view = LocalView.current
    val density = LocalDensity.current

    val coordinateTransformer = remember { MutableCoordinateTransformer() }

    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var boundImageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var boundUseCases by remember { mutableStateOf<List<UseCase>>(emptyList()) }
    var viewfinderSize by remember { mutableStateOf(IntSize.Zero) }
    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }

    // Pause continuous live ImageAnalysis while frozen OR while in Photo Snap & Scan mode.
    LaunchedEffect(uiState.isFrozen, uiState.scanMode) {
        analyzer.setPaused(uiState.isFrozen || uiState.scanMode == OcrScanMode.PHOTO)
    }

    LaunchedEffect(uiState.attachProofPhoto, uiState.stagedPhotoPath, uiState.stabilityState, uiState.scanMode) {
        val captureEnabled = uiState.attachProofPhoto &&
            (uiState.scanMode == OcrScanMode.PHOTO ||
                uiState.stagedPhotoPath == null ||
                uiState.stabilityState != OcrStabilityState.LOCKED)
        analyzer.setCaptureProofFrame(captureEnabled)
    }

    LaunchedEffect(viewfinderSize) {
        if (viewfinderSize.width > 0 && viewfinderSize.height > 0) {
            analyzer.updateViewportSize(viewfinderSize.width, viewfinderSize.height)
        }
    }

    // Auto-hide tap-to-focus ring after 900ms.
    LaunchedEffect(focusTapOffset) {
        if (focusTapOffset != null) {
            delay(900L)
            focusTapOffset = null
        }
    }

    // Sync torch & zoom controls into bound CameraX CameraControl.
    LaunchedEffect(boundCamera, uiState.torchEnabled) {
        val camera = boundCamera ?: return@LaunchedEffect
        if (camera.cameraInfo.hasFlashUnit()) {
            runCatching { camera.cameraControl.enableTorch(uiState.torchEnabled) }
        }
    }

    LaunchedEffect(boundCamera, uiState.zoomRatio) {
        val camera = boundCamera ?: return@LaunchedEffect
        runCatching { camera.cameraControl.setZoomRatio(uiState.zoomRatio) }
    }

    // Strictly disable torch on ON_STOP so flashlight never stays stuck on.
    DisposableEffect(lifecycleOwner, boundCamera) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                boundCamera?.let { cam ->
                    if (cam.cameraInfo.hasFlashUnit()) {
                        runCatching { cam.cameraControl.enableTorch(false) }
                    }
                }
                viewModel.setTorchEnabled(false)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Bind CameraX Preview + ImageCapture (MINIMIZE_LATENCY) + ImageAnalysis with shared ViewPort.
    LaunchedEffect(lifecycleOwner, hasCameraPermission, viewfinderSize.width > 0 && viewfinderSize.height > 0) {
        if (!hasCameraPermission || viewfinderSize.width <= 0 || viewfinderSize.height <= 0) return@LaunchedEffect
        runCatching {
            val provider = context.awaitCameraProvider()
            boundProvider = provider

            val displayRotation = view.display?.rotation ?: Surface.ROTATION_0
            val preview = Preview.Builder().build().apply {
                setSurfaceProvider { request ->
                    surfaceRequest = request
                }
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

            val imageCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(resolutionSelector)
                .build()

            val viewPort = ViewPort.Builder(
                Rational(viewfinderSize.width, viewfinderSize.height),
                displayRotation,
            )
                .setScaleType(ViewPort.FILL_CENTER)
                .build()

            val useCaseGroup = UseCaseGroup.Builder()
                .addUseCase(preview)
                .addUseCase(imageAnalysis)
                .addUseCase(imageCapture)
                .setViewPort(viewPort)
                .build()

            if (boundUseCases.isNotEmpty()) {
                runCatching { provider.unbind(*boundUseCases.toTypedArray()) }
                boundUseCases = emptyList()
            }
            val ownUseCases = listOf<UseCase>(preview, imageAnalysis, imageCapture)
            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                useCaseGroup,
            )
            boundUseCases = ownUseCases
            boundCamera = camera
            boundImageCapture = imageCapture

            val zoomState = camera.cameraInfo.zoomState.value
            viewModel.updateCameraCapabilities(
                hasFlashUnit = camera.cameraInfo.hasFlashUnit(),
                minZoomRatio = zoomState?.minZoomRatio ?: 1f,
                maxZoomRatio = zoomState?.maxZoomRatio ?: OcrScannerViewModel.MAX_SCANNER_ZOOM_RATIO,
            )
        }.onFailure {
            viewModel.onCameraError()
        }
    }

    // Release strictly this screen's own CameraX UseCases and torch on dispose
    // (never global unbindAll() so transitions between camera screens never race).
    DisposableEffect(Unit) {
        onDispose {
            boundCamera?.let { cam ->
                if (cam.cameraInfo.hasFlashUnit()) {
                    runCatching { cam.cameraControl.enableTorch(false) }
                }
            }
            val own = boundUseCases
            if (own.isNotEmpty()) {
                runCatching { boundProvider?.unbind(*own.toTypedArray()) }
                boundUseCases = emptyList()
            }
            boundCamera = null
            boundImageCapture = null
        }
    }

    val triggerSnapAndScan: () -> Unit = {
        viewModel.onStillCaptureStarted()
        val capture = boundImageCapture
        if (capture != null && !uiState.cameraError) {
            capture.takePicture(
                analysisExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        // Guaranteed image.close() inside analyzer's finally block.
                        analyzer.analyzeCapturedImageProxy(image)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        // Seamless fallback to latest ImageAnalysis frame if ImageCapture fails.
                        analyzer.requestManualFreezeFrame()
                    }
                },
            )
        } else {
            analyzer.requestManualFreezeFrame()
        }
    }

    val activeRegister = uiState.activeRegister
    val activeAccent = activeRegister?.let {
        MeterPulseThemeTokens.semanticColors.forMedium(it.role.medium).accent
    } ?: MaterialTheme.colorScheme.primary

    val frameHighlighted = uiState.isFrozen || uiState.stabilityState == OcrStabilityState.LOCKED
    val frozenBitmap = uiState.frozenPreviewBitmap?.takeIf { !it.isRecycled }
    val showFrozenPhoto = uiState.isFrozen && frozenBitmap != null

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        // 1. Live CameraX Viewfinder OR Frozen Still/Gallery Preview
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { size -> viewfinderSize = size }
                .pointerInput(boundCamera, surfaceRequest, showFrozenPhoto) {
                    if (showFrozenPhoto) return@pointerInput
                    detectTapGestures { tapOffset ->
                        val cam = boundCamera ?: return@detectTapGestures
                        val req = surfaceRequest ?: return@detectTapGestures
                        focusTapOffset = tapOffset
                        val surfacePoint = with(coordinateTransformer) {
                            tapOffset.transform()
                        }
                        val factory = SurfaceOrientedMeteringPointFactory(
                            req.resolution.width.toFloat(),
                            req.resolution.height.toFloat(),
                        )
                        val point = factory.createPoint(surfacePoint.x, surfacePoint.y)
                        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                            .setAutoCancelDuration(3L, TimeUnit.SECONDS)
                            .build()
                        runCatching { cam.cameraControl.startFocusAndMetering(action) }
                    }
                }
                .pointerInput(uiState.minZoomRatio, uiState.maxZoomRatio, showFrozenPhoto) {
                    if (showFrozenPhoto) return@pointerInput
                    detectTransformGestures { _, _, zoomChange, _ ->
                        if (zoomChange != 1f) {
                            viewModel.setZoomRatio(uiState.zoomRatio * zoomChange)
                        }
                    }
                },
        ) {
            if (showFrozenPhoto) {
                val preview = requireNotNull(frozenBitmap)
                val imageBitmap = remember(preview) { preview.asImageBitmap() }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = stringResource(R.string.ocr_frozen_preview_cd),
                    contentScale = if (uiState.isFromGallery) ContentScale.Fit else ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black),
                )
            } else {
                val req = surfaceRequest
                if (req != null && !uiState.cameraError && hasCameraPermission) {
                    CameraXViewfinder(
                        surfaceRequest = req,
                        coordinateTransformer = coordinateTransformer,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // 2. Narrow Horizontal Meter-Window ROI Scrim & Corner Brackets (hidden on full Gallery preview)
            if (!uiState.isFromGallery) {
                MeterRoiOverlay(
                    roi = NormalizedRect.DefaultMeterWindow,
                    accentColor = if (frameHighlighted) activeAccent else Color.White,
                    isLocked = frameHighlighted,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            // Subtle tap-to-focus ring indicator
            AnimatedVisibility(
                visible = focusTapOffset != null && !showFrozenPhoto,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                val tap = focusTapOffset ?: Offset.Zero
                val ringRadiusPx = with(density) { 28.dp.toPx() }
                Box(
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                x = (tap.x - ringRadiusPx).roundToInt(),
                                y = (tap.y - ringRadiusPx).roundToInt(),
                            )
                        }
                        .size(56.dp)
                        .border(2.dp, activeAccent, CircleShape),
                )
            }
        }

        // 3. Guide Hint anchored just above the horizontal ROI cutout
        if (viewfinderSize.height > 0 && !uiState.isFromGallery && !showFrozenPhoto) {
            val hintTopDp = with(density) {
                ((viewfinderSize.height * NormalizedRect.DefaultMeterWindow.top) - 42.dp.toPx())
                    .coerceAtLeast(156.dp.toPx())
                    .toDp()
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = hintTopDp, start = 20.dp, end = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                ) {
                    val hintText = if (activeRegister != null && uiState.registers.size > 1) {
                        val regLabel = activeRegister.obisCode?.let { "$it · ${activeRegister.role.displayNameDe}" }
                            ?: activeRegister.role.displayNameDe
                        stringResource(R.string.ocr_guide_hint_register, regLabel)
                    } else {
                        stringResource(R.string.ocr_guide_hint)
                    }
                    Text(
                        text = hintText,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 4. Top Bar: Close, Meter Name, Debug & Torch + Compact Foto|Live Toggle + Multi-Register Chips
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(
                    onClick = onCancel,
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.55f),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.ocr_close_cd),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = uiState.meterName.ifBlank { stringResource(R.string.ocr_screen_title) },
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (uiState.meterNumber.isNotBlank()) {
                        Text(
                            text = uiState.meterNumber,
                            style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                            color = Color.White.copy(alpha = 0.78f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = viewModel::toggleDebugOverlay,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = if (uiState.debugOverlayEnabled) {
                                activeAccent
                            } else {
                                Color.Black.copy(alpha = 0.42f)
                            },
                            contentColor = if (uiState.debugOverlayEnabled) {
                                Color.Black
                            } else {
                                Color.White.copy(alpha = 0.72f)
                            },
                        ),
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BugReport,
                            contentDescription = if (uiState.debugOverlayEnabled) {
                                stringResource(R.string.ocr_debug_on_cd)
                            } else {
                                stringResource(R.string.ocr_debug_off_cd)
                            },
                        )
                    }

                    if (hasCameraPermission) {
                        IconButton(
                            onClick = { viewModel.setTorchEnabled(!uiState.torchEnabled) },
                            enabled = uiState.hasFlashUnit && !showFrozenPhoto,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (uiState.torchEnabled) {
                                    activeAccent
                                } else {
                                    Color.Black.copy(alpha = 0.55f)
                                },
                                contentColor = if (uiState.torchEnabled) Color.Black else Color.White,
                                disabledContainerColor = Color.Black.copy(alpha = 0.35f),
                                disabledContentColor = Color.White.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = if (uiState.torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                                contentDescription = when {
                                    !uiState.hasFlashUnit -> stringResource(R.string.ocr_torch_unavailable_cd)
                                    uiState.torchEnabled -> stringResource(R.string.ocr_torch_on_cd)
                                    else -> stringResource(R.string.ocr_torch_off_cd)
                                },
                            )
                        }
                    }
                }
            }

            // Compact Mode Toggle: Foto | Live
            if (hasCameraPermission) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    ScanModeTogglePill(
                        selectedMode = uiState.scanMode,
                        accentColor = activeAccent,
                        onSelectMode = viewModel::setScanMode,
                    )
                }
            }

            // Multi-register target chips (HT/NT or PV 1.8.0 / 2.8.0)
            if (uiState.registers.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                ) {
                    uiState.registers.forEach { reg ->
                        val selected = reg.registerId == uiState.selectedRegisterId
                        val scanned = reg.capturedValueText != null
                        val chipLabel = buildString {
                            if (reg.obisCode != null) {
                                append(reg.obisCode)
                                append(" · ")
                            }
                            append(reg.role.displayNameDe)
                        }
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.selectRegister(reg.registerId) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = { Text(chipLabel) },
                            leadingIcon = if (scanned) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = stringResource(R.string.ocr_register_scanned_cd),
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else if (selected) {
                                {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Black.copy(alpha = 0.58f),
                                labelColor = Color.White,
                                selectedContainerColor = activeAccent,
                                selectedLabelColor = Color.Black,
                                selectedLeadingIconColor = Color.Black,
                            ),
                            border = BorderStroke(
                                width = 1.dp,
                                color = if (selected) activeAccent else Color.White.copy(alpha = 0.35f),
                            ),
                        )
                    }
                }
            }
        }

        // 5. Bottom Control Deck: Diagnostics, Zoom, Detected Reading, Proof Photo Toggle & Actions
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .imePadding(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = Color(0xEE0D1015),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Optional Live Diagnostics Strip (Default OFF; toggled from Top Bar)
                AnimatedVisibility(
                    visible = uiState.debugOverlayEnabled,
                    enter = fadeIn(),
                    exit = fadeOut(),
                ) {
                    OcrDebugPreviewCard(
                        snapshot = uiState.debugSnapshot,
                        accentColor = activeAccent,
                    )
                }

                // Zoom Controls (1x - 4x) when live preview is active
                if (hasCameraPermission && !showFrozenPhoto && uiState.maxZoomRatio > uiState.minZoomRatio + 0.05f) {
                    ZoomControlBar(
                        zoomRatio = uiState.zoomRatio,
                        minZoom = uiState.minZoomRatio,
                        maxZoom = uiState.maxZoomRatio,
                        accentColor = activeAccent,
                        onZoomChange = viewModel::setZoomRatio,
                    )
                }

                // Detected Reading Card + Status + Inline Edit + Candidate Chips
                DetectedReadingCard(
                    uiState = uiState,
                    activeAccent = activeAccent,
                    onSelectCandidate = viewModel::selectCandidate,
                    onStartManualEdit = { viewModel.startManualEdit(Locale.getDefault()) },
                    onManualEditChange = viewModel::updateManualEditText,
                    onCancelManualEdit = viewModel::cancelManualEdit,
                    onSubmitManualEdit = {
                        if (uiState.canApply) {
                            onApply()
                        }
                    },
                )

                // Optional Proof Photo Switch (Default ON, 1-Tap Toggle)
                if (uiState.isFrozen || uiState.scanMode == OcrScanMode.LIVE || uiState.selectedCandidate != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.07f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 52.dp)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoCamera,
                                    contentDescription = null,
                                    tint = if (uiState.attachProofPhoto) activeAccent else Color.White.copy(alpha = 0.6f),
                                    modifier = Modifier.size(20.dp),
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.ocr_attach_photo_title),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color.White,
                                    )
                                    Text(
                                        text = stringResource(R.string.ocr_attach_photo_subtitle),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White.copy(alpha = 0.68f),
                                    )
                                }
                            }
                            Switch(
                                checked = uiState.attachProofPhoto,
                                onCheckedChange = viewModel::toggleAttachProofPhoto,
                                colors = MeterPulseSwitchDefaults.colors(darkTheme = true),
                            )
                        }
                    }
                }

                // Primary Action Deck tailored to Mode (Photo Snap / Frozen Review / Live)
                if (uiState.scanMode == OcrScanMode.PHOTO && !uiState.isFrozen) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilledTonalButton(
                            onClick = onLoadFromGallery,
                            enabled = !uiState.isAnalyzingStill,
                            modifier = Modifier
                                .weight(0.95f)
                                .defaultMinSize(minHeight = 56.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = stringResource(R.string.ocr_gallery_cd),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.ocr_gallery_action),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Button(
                            onClick = triggerSnapAndScan,
                            enabled = !uiState.isAnalyzingStill && !uiState.cameraError,
                            modifier = Modifier
                                .weight(1.55f)
                                .defaultMinSize(minHeight = 56.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = activeAccent,
                                contentColor = Color.Black,
                                disabledContainerColor = Color.White.copy(alpha = 0.14f),
                                disabledContentColor = Color.White.copy(alpha = 0.45f),
                            ),
                        ) {
                            if (uiState.isAnalyzingStill) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.CameraAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(
                                text = stringResource(R.string.ocr_snap_scan_action),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Compact Gallery icon button (always 1-tap reachable)
                        FilledTonalButton(
                            onClick = onLoadFromGallery,
                            enabled = !uiState.isAnalyzingStill,
                            contentPadding = PaddingValues(0.dp),
                            modifier = Modifier.defaultMinSize(minWidth = 52.dp, minHeight = 52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = Color.White.copy(alpha = 0.14f),
                                contentColor = Color.White,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = stringResource(R.string.ocr_gallery_cd),
                                modifier = Modifier.size(20.dp),
                            )
                        }

                        if (hasCameraPermission) {
                            FilledTonalButton(
                                onClick = {
                                    if (uiState.isFrozen) {
                                        viewModel.resumeLiveScanning()
                                    } else {
                                        if (uiState.selectedCandidate != null) {
                                            viewModel.freezeCurrentCandidate()
                                        }
                                        analyzer.requestManualFreezeFrame()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 52.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color.White.copy(alpha = 0.14f),
                                    contentColor = Color.White,
                                ),
                            ) {
                                val icon = when {
                                    uiState.isFrozen && uiState.scanMode == OcrScanMode.PHOTO -> Icons.Rounded.Refresh
                                    uiState.isFrozen -> Icons.Rounded.PlayArrow
                                    else -> Icons.Rounded.PauseCircle
                                }
                                val label = when {
                                    uiState.isFrozen && uiState.scanMode == OcrScanMode.PHOTO ->
                                        stringResource(R.string.ocr_retake_action)
                                    uiState.isFrozen -> stringResource(R.string.ocr_resume_action)
                                    else -> stringResource(R.string.ocr_freeze_action)
                                }
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Button(
                            onClick = onApply,
                            enabled = uiState.canApply && !uiState.isAnalyzingStill,
                            modifier = Modifier
                                .weight(1.1f)
                                .defaultMinSize(minHeight = 52.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = activeAccent,
                                contentColor = Color.Black,
                                disabledContainerColor = Color.White.copy(alpha = 0.14f),
                                disabledContentColor = Color.White.copy(alpha = 0.45f),
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            val count = uiState.effectiveCapturedCount
                            Text(
                                text = if (count > 1) {
                                    stringResource(R.string.ocr_apply_all_action, count)
                                } else {
                                    stringResource(R.string.ocr_apply_action)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanModeTogglePill(
    selectedMode: OcrScanMode,
    accentColor: Color,
    onSelectMode: (OcrScanMode) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.62f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
    ) {
        Row(
            modifier = Modifier.padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                OcrScanMode.PHOTO to stringResource(R.string.ocr_mode_photo),
                OcrScanMode.LIVE to stringResource(R.string.ocr_mode_live),
            ).forEach { (mode, label) ->
                val selected = mode == selectedMode
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (selected) accentColor else Color.Transparent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectMode(mode) }
                        .defaultMinSize(minWidth = 84.dp, minHeight = 48.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) Color.Black else Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OcrDebugPreviewCard(
    snapshot: OcrDebugSnapshot?,
    accentColor: Color,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.Black.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val previewBitmap = snapshot?.previewBitmap?.takeIf { !it.isRecycled }
            if (previewBitmap != null) {
                val imageBitmap = remember(previewBitmap) { previewBitmap.asImageBitmap() }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = stringResource(R.string.ocr_debug_preview_cd),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.ocr_debug_waiting),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            val passLabel = when (snapshot?.passKind) {
                OcrPassKind.RAW -> stringResource(R.string.ocr_debug_pass_raw)
                OcrPassKind.SEVEN_SEGMENT -> stringResource(R.string.ocr_debug_pass_seven_segment)
                OcrPassKind.LCD_MILD -> stringResource(R.string.ocr_debug_pass_lcd_mild)
                OcrPassKind.LCD_STRONG -> stringResource(R.string.ocr_debug_pass_lcd_strong)
                null -> stringResource(R.string.ocr_debug_pass_raw)
            }
            val rawSummary = snapshot?.rawText?.ifBlank { null }
                ?: stringResource(R.string.ocr_debug_raw_empty)

            Text(
                text = stringResource(R.string.ocr_debug_info_line, passLabel, rawSummary),
                style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.90f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ZoomControlBar(
    zoomRatio: Float,
    minZoom: Float,
    maxZoom: Float,
    accentColor: Color,
    onZoomChange: (Float) -> Unit,
) {
    val presetSteps = remember(minZoom, maxZoom) {
        listOf(1f, 2f, 3f, 4f).filter { it >= minZoom - 0.01f && it <= maxZoom + 0.01f }
    }
    val sliderState = key(minZoom, maxZoom) {
        rememberSliderState(
            value = zoomRatio.coerceIn(minZoom, maxZoom),
            trackRange = minZoom..maxZoom,
        )
    }

    LaunchedEffect(zoomRatio, minZoom, maxZoom) {
        val target = zoomRatio.coerceIn(minZoom, maxZoom)
        if (kotlin.math.abs(sliderState.value - target) > 0.01f) {
            sliderState.value = target
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        presetSteps.forEach { step ->
            val isSelected = kotlin.math.abs(zoomRatio - step) < 0.25f
            val labelText = step.roundToInt().toString()
            TextButton(
                onClick = { onZoomChange(step) },
                modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                colors = ButtonDefaults.textButtonColors(
                    containerColor = if (isSelected) accentColor.copy(alpha = 0.22f) else Color.Transparent,
                    contentColor = if (isSelected) accentColor else Color.White.copy(alpha = 0.78f),
                ),
            ) {
                Text(
                    text = stringResource(R.string.ocr_zoom_label, labelText),
                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                )
            }
        }

        Spacer(modifier = Modifier.size(6.dp))

        Slider(
            state = sliderState,
            onValueChange = { next ->
                sliderState.value = next
                onZoomChange(next)
            },
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = Color.White.copy(alpha = 0.24f),
            ),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetectedReadingCard(
    uiState: OcrScannerUiState,
    activeAccent: Color,
    onSelectCandidate: (OcrReadingCandidate) -> Unit,
    onStartManualEdit: () -> Unit,
    onManualEditChange: (String) -> Unit,
    onCancelManualEdit: () -> Unit,
    onSubmitManualEdit: () -> Unit,
) {
    val activeRegister = uiState.activeRegister
    val candidate = uiState.selectedCandidate
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(uiState.isEditingManualValue) {
        if (uiState.isEditingManualValue) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White.copy(alpha = 0.08f),
        border = BorderStroke(
            width = 1.dp,
            color = if (uiState.isFrozen || uiState.stabilityState == OcrStabilityState.LOCKED) {
                activeAccent.copy(alpha = 0.75f)
            } else {
                Color.White.copy(alpha = 0.14f)
            },
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val statusText = when {
                    uiState.isAnalyzingStill -> stringResource(R.string.ocr_status_analyzing_photo)
                    uiState.galleryError -> stringResource(R.string.ocr_status_gallery_error)
                    uiState.cameraError -> stringResource(R.string.ocr_status_camera_error)
                    uiState.isFromGallery && uiState.isFrozen -> stringResource(R.string.ocr_status_gallery_frozen)
                    uiState.isFrozen -> stringResource(R.string.ocr_status_frozen)
                    uiState.scanMode == OcrScanMode.PHOTO -> stringResource(R.string.ocr_status_photo_ready)
                    uiState.stabilityState == OcrStabilityState.LOCKED -> stringResource(R.string.ocr_status_locked)
                    uiState.stabilityState == OcrStabilityState.STABILIZING -> stringResource(
                        R.string.ocr_status_stabilizing,
                        uiState.consistentHitCount,
                        uiState.requiredHitCount,
                    )

                    else -> stringResource(R.string.ocr_status_scanning)
                }

                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (uiState.isAnalyzingStill) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = activeAccent,
                        )
                    }
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (uiState.stabilityState == OcrStabilityState.LOCKED || uiState.isFrozen) {
                            activeAccent
                        } else {
                            Color.White.copy(alpha = 0.78f)
                        },
                    )
                }

                val pillStatus = if (uiState.isEditingManualValue) {
                    uiState.manualEditStatus
                } else {
                    candidate?.plausibilityStatus
                }
                if (pillStatus != null && !uiState.isAnalyzingStill) {
                    PlausibilityStatusPill(status = pillStatus)
                }
            }

            if (uiState.isEditingManualValue && activeRegister != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = uiState.manualEditText,
                        onValueChange = onManualEditChange,
                        singleLine = true,
                        placeholder = {
                            Text(
                                text = stringResource(R.string.ocr_edit_value_placeholder),
                                color = Color.White.copy(alpha = 0.45f),
                            )
                        },
                        suffix = {
                            Text(
                                text = activeRegister.unit.symbol,
                                style = MaterialTheme.typography.titleMedium,
                                color = Color.White.copy(alpha = 0.75f),
                            )
                        },
                        textStyle = MaterialTheme.typography.headlineSmall.withTabularNumerals().copy(
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { onSubmitManualEdit() },
                        ),
                        shape = RoundedCornerShape(12.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = activeAccent,
                            unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                            focusedContainerColor = Color.Black.copy(alpha = 0.45f),
                            unfocusedContainerColor = Color.Black.copy(alpha = 0.35f),
                            cursorColor = activeAccent,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focusRequester),
                    )
                    IconButton(
                        onClick = onCancelManualEdit,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = Color.White.copy(alpha = 0.12f),
                            contentColor = Color.White,
                        ),
                        modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.ocr_edit_cancel_cd),
                        )
                    }
                }
            } else if (candidate != null && activeRegister != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = GermanNumberFormat.formatReading(candidate.value, activeRegister.unit),
                            style = MaterialTheme.typography.headlineMedium.withTabularNumerals(),
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (candidate.matchedObisCode != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color.White.copy(alpha = 0.14f),
                            ) {
                                Text(
                                    text = stringResource(R.string.ocr_obis_detected, candidate.matchedObisCode),
                                    style = MaterialTheme.typography.labelSmall.withTabularNumerals(),
                                    color = Color.White.copy(alpha = 0.88f),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    if (uiState.isFrozen && !uiState.isAnalyzingStill) {
                        val emphasizeEdit = candidate.plausibilityStatus == OcrPlausibilityStatus.WARNING ||
                            candidate.plausibilityStatus == OcrPlausibilityStatus.IMPLAUSIBLE
                        IconButton(
                            onClick = onStartManualEdit,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = if (emphasizeEdit) {
                                    activeAccent.copy(alpha = 0.24f)
                                } else {
                                    Color.White.copy(alpha = 0.12f)
                                },
                                contentColor = if (emphasizeEdit) activeAccent else Color.White,
                            ),
                            modifier = Modifier.defaultMinSize(minWidth = 48.dp, minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.ocr_edit_value_cd),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
            } else if (!uiState.isAnalyzingStill && (uiState.isFrozen || uiState.scanMode == OcrScanMode.LIVE)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (uiState.isFrozen) {
                            stringResource(R.string.ocr_status_photo_no_match)
                        } else {
                            stringResource(R.string.ocr_status_no_match)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.65f),
                        modifier = Modifier.weight(1f),
                    )
                    if (uiState.isFrozen && activeRegister != null) {
                        Spacer(modifier = Modifier.size(8.dp))
                        FilledTonalButton(
                            onClick = onStartManualEdit,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = activeAccent.copy(alpha = 0.22f),
                                contentColor = activeAccent,
                            ),
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(
                                text = stringResource(R.string.ocr_enter_value_action),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Alternative candidates selector (1-tap selection when parser found >1 value)
            if (uiState.alternativeCandidates.size > 1 && activeRegister != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    uiState.alternativeCandidates.take(4).forEach { alt ->
                        val isChosen = !uiState.isEditingManualValue && candidate?.canonicalKey == alt.canonicalKey
                        FilterChip(
                            selected = isChosen,
                            onClick = { onSelectCandidate(alt) },
                            modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                            label = {
                                Text(
                                    text = GermanNumberFormat.formatReading(alt.value, activeRegister.unit),
                                    style = MaterialTheme.typography.labelMedium.withTabularNumerals(),
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.White.copy(alpha = 0.08f),
                                labelColor = Color.White,
                                selectedContainerColor = activeAccent,
                                selectedLabelColor = Color.Black,
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlausibilityStatusPill(status: OcrPlausibilityStatus) {
    val (label, bg, fg, icon) = when (status) {
        OcrPlausibilityStatus.PLAUSIBLE -> Quadruple(
            stringResource(R.string.ocr_plausibility_ok),
            Color(0xFF064E3B),
            Color(0xFF34D399),
            Icons.Rounded.CheckCircle,
        )

        OcrPlausibilityStatus.WARNING -> Quadruple(
            stringResource(R.string.ocr_plausibility_warning),
            Color(0xFF451A03),
            Color(0xFFFBBF24),
            Icons.Rounded.WarningAmber,
        )

        OcrPlausibilityStatus.IMPLAUSIBLE -> Quadruple(
            stringResource(R.string.ocr_plausibility_error),
            Color(0xFF450A0A),
            Color(0xFFF87171),
            Icons.Rounded.WarningAmber,
        )

        OcrPlausibilityStatus.NO_HISTORY -> Quadruple(
            stringResource(R.string.ocr_scan_badge_on_device),
            Color.White.copy(alpha = 0.14f),
            Color.White,
            Icons.Rounded.CameraAlt,
        )
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = bg,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)

@Composable
private fun MeterRoiOverlay(
    roi: NormalizedRect,
    accentColor: Color,
    isLocked: Boolean,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen),
    ) {
        val left = size.width * roi.left
        val top = size.height * roi.top
        val width = size.width * roi.width
        val height = size.height * roi.height
        val cornerRadiusPx = 16.dp.toPx()

        // Dimmed outer scrim
        drawRect(color = Color.Black.copy(alpha = 0.62f))

        // Clear meter-window cutout
        drawRoundRect(
            color = Color.Transparent,
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(width, height),
            cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
            blendMode = BlendMode.Clear,
        )

        // Subtle inner border around meter window
        drawRoundRect(
            color = accentColor.copy(alpha = if (isLocked) 0.95f else 0.55f),
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(width, height),
            cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
            style = Stroke(width = if (isLocked) 2.5.dp.toPx() else 1.5.dp.toPx()),
        )

        // High-contrast rounded corner brackets aligned exactly to the 16.dp cutout curve
        val armLen = 14.dp.toPx()
        val strokeW = 3.5.dp.toPx()
        val right = left + width
        val bottom = top + height
        val d = cornerRadiusPx * 2f
        val bracketStroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)

        val bracketsPath = Path().apply {
            // Top-left
            moveTo(left, top + cornerRadiusPx + armLen)
            lineTo(left, top + cornerRadiusPx)
            arcTo(Rect(left, top, left + d, top + d), 180f, 90f, false)
            lineTo(left + cornerRadiusPx + armLen, top)

            // Top-right
            moveTo(right - cornerRadiusPx - armLen, top)
            lineTo(right - cornerRadiusPx, top)
            arcTo(Rect(right - d, top, right, top + d), 270f, 90f, false)
            lineTo(right, top + cornerRadiusPx + armLen)

            // Bottom-right
            moveTo(right, bottom - cornerRadiusPx - armLen)
            lineTo(right, bottom - cornerRadiusPx)
            arcTo(Rect(right - d, bottom - d, right, bottom), 0f, 90f, false)
            lineTo(right - cornerRadiusPx - armLen, bottom)

            // Bottom-left
            moveTo(left + cornerRadiusPx + armLen, bottom)
            lineTo(left + cornerRadiusPx, bottom)
            arcTo(Rect(left, bottom - d, left + d, bottom), 90f, 90f, false)
            lineTo(left, bottom - cornerRadiusPx - armLen)
        }
        drawPath(path = bracketsPath, color = accentColor, style = bracketStroke)
    }
}

private suspend fun Context.awaitCameraProvider(): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener(
            {
                runCatching { future.get() }
                    .onSuccess { provider ->
                        if (continuation.isActive) continuation.resume(provider)
                    }
                    .onFailure { error ->
                        if (continuation.isActive) continuation.resumeWithException(error)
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
