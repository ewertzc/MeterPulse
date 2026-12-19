package com.meterpulse.app.data.ocr

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Rect
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.meterpulse.app.domain.ocr.IntCropRect
import com.meterpulse.app.domain.ocr.MeterOcrParser
import com.meterpulse.app.domain.ocr.NormalizedRect
import com.meterpulse.app.domain.ocr.OcrPassArbiter
import com.meterpulse.app.domain.ocr.OcrPassAssessment
import com.meterpulse.app.domain.ocr.OcrPassKind
import com.meterpulse.app.domain.ocr.OcrTextElement
import com.meterpulse.app.domain.ocr.RoiCoordinateMapper
import com.meterpulse.app.domain.ocr.SevenSegmentDecodeResult
import com.meterpulse.app.domain.ocr.SevenSegmentDecoder
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

/**
 * Structured output emitted by [MeterOcrImageAnalyzer] for live camera frames, fast Photo-mode
 * snaps (`ImageCapture`), and imported Gallery photos (`PickVisualMedia`).
 */
data class OcrFramePacket(
    val rawText: String,
    val elements: List<OcrTextElement>,
    val roiAspectRatio: Float,
    val passKind: OcrPassKind,
    val fullFrameForProof: Bitmap?,
    val frozenPreviewBitmap: Bitmap? = null,
    val debugPreviewBitmap: Bitmap?,
    val isManualTrigger: Boolean,
    val isFromGallery: Boolean = false,
    val secondaryRawText: String? = null,
    val secondaryElements: List<OcrTextElement> = emptyList(),
)

/**
 * 100% on-device CameraX [ImageAnalysis.Analyzer] & still-image OCR engine combining bundled
 * ML Kit Text Recognition with the deterministic pure-Kotlin [SevenSegmentDecoder].
 *
 * Multi-pass strategy (shared across Photo Snap, Live Scan, and Gallery Import):
 * - **Pass 1 (Raw ROI → ML Kit):** Optimal for mechanical roller dials (Gas / Water / Ferraris).
 * - **Pass 2 (Cleaned LCD B&W → [SevenSegmentDecoder]):** Always runs when Pass 1 is not decisive,
 *   AND cross-checks Pass 1 via [OcrPassArbiter] when pure integer Pass-1 hits contain `'1'`/`'7'`
 *   so narrow hookless QUNDIS `'7'` digits (`12713`) are never misread as `'1'` (`12113`), while
 *   mechanical roller dials stay safely on Pass 1.
 * - **Pass 3 (Cleaned LCD B&W → ML Kit fallback):** Runs only if Pass 1 and Pass 2 do not produce
 *   a decisive reading, supporting dot-matrix LCDs and unusual fonts.
 *
 * Robustness & privacy guarantees:
 * - Strictly recycles all transient bitmaps and closes [ImageProxy] in a single `finally` block.
 * - Physically crops camera frames to [roiRect] across `0°/90°/180°/270°` sensor rotation.
 * - Zero network calls; bundled Latin text model and 7-segment decoder run 100 % on-device.
 */
class MeterOcrImageAnalyzer(
    private val roiRect: NormalizedRect = NormalizedRect.DefaultMeterWindow,
    private val evaluatePass: (rawText: String, elements: List<OcrTextElement>, roiAspectRatio: Float) -> OcrPassAssessment,
    private val onFrameAnalyzed: (OcrFramePacket) -> Unit,
    private val onAnalysisError: (Throwable) -> Unit = {},
) : ImageAnalysis.Analyzer {

    private val recognizer: TextRecognizer =
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    private val isClosed = AtomicBoolean(false)
    private val isPaused = AtomicBoolean(true)
    private val manualCaptureRequested = AtomicBoolean(false)
    private val captureProofFrame = AtomicBoolean(true)
    private val debugPreviewEnabled = AtomicBoolean(false)
    private val lastAnalyzedElapsedMs = AtomicLong(0L)
    private val viewportSize = AtomicReference(0 to 0)
    private val nextMlKitLcdProfile = AtomicReference(LcdPreprocessProfile.MILD)

    private data class RoiPassOutcome(
        val passKind: OcrPassKind,
        val rawText: String,
        val elements: List<OcrTextElement>,
        val eval: OcrPassAssessment,
        val roiAspectRatio: Float,
        val isDecisive: Boolean,
        val debugPreviewBitmap: Bitmap?,
        val secondaryRawText: String? = null,
        val secondaryElements: List<OcrTextElement> = emptyList(),
    )

    fun setPaused(paused: Boolean) {
        isPaused.set(paused)
    }

    fun setCaptureProofFrame(enabled: Boolean) {
        captureProofFrame.set(enabled)
    }

    fun setDebugPreviewEnabled(enabled: Boolean) {
        debugPreviewEnabled.set(enabled)
    }

    fun updateViewportSize(width: Int, height: Int) {
        if (width > 0 && height > 0) {
            viewportSize.set(width to height)
        }
    }

    fun requestManualFreezeFrame() {
        manualCaptureRequested.set(true)
    }

    override fun analyze(imageProxy: ImageProxy) {
        if (isClosed.get()) {
            imageProxy.close()
            return
        }

        val isManual = manualCaptureRequested.getAndSet(false)
        if (isPaused.get() && !isManual) {
            imageProxy.close()
            return
        }

        val nowMs = SystemClock.elapsedRealtime()
        if (!isManual && nowMs - lastAnalyzedElapsedMs.get() < MIN_ANALYSIS_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        lastAnalyzedElapsedMs.set(nowMs)

        processImageProxyInternal(
            imageProxy = imageProxy,
            isManual = isManual,
            includeFrozenPreview = isManual,
        )
    }

    /**
     * Analyzes a crisp still frame captured via CameraX `ImageCapture` (`CAPTURE_MODE_MINIMIZE_LATENCY`)
     * using the exact same ROI mapping and 3-pass OCR pipeline. Always closes [imageProxy] in `finally`.
     */
    fun analyzeCapturedImageProxy(imageProxy: ImageProxy) {
        if (isClosed.get()) {
            imageProxy.close()
            return
        }
        processImageProxyInternal(
            imageProxy = imageProxy,
            isManual = true,
            includeFrozenPreview = true,
        )
    }

    /**
     * Analyzes a user-picked Gallery bitmap (Android Photo Picker) through the exact same 3-pass
     * OCR pipeline:
     * 1. Middle horizontal display strip ([NormalizedRect.DefaultMeterWindow])
     * 2. Wider centered display crop (`0.04..0.96 × 0.25..0.68`)
     * 3. Full upright image fallback (`0..1 × 0..1`)
     *
     * Does NOT recycle [sourceBitmap] (caller retains or releases as needed); hands independent
     * copies for proof-photo staging and frozen UI preview.
     */
    fun analyzeGalleryBitmap(sourceBitmap: Bitmap) {
        if (isClosed.get() || sourceBitmap.isRecycled) return

        var bestOutcome: RoiPassOutcome? = null
        var proofCopy: Bitmap? = null
        var frozenCopy: Bitmap? = null
        var handedOff = false

        try {
            val wantDebugPreview = debugPreviewEnabled.get()
            val candidateCrops = listOf(
                roiRect,
                GALLERY_WIDER_CENTER_CROP,
                GALLERY_FULL_IMAGE_CROP,
            )

            for (cropNorm in candidateCrops) {
                if (isClosed.get()) return
                val cropRect = normalizedToPixelRect(cropNorm, sourceBitmap.width, sourceBitmap.height)
                if (cropRect.isEmpty) continue

                var cropped: Bitmap? = null
                try {
                    cropped = cropAndRotateBitmap(
                        source = sourceBitmap,
                        crop = cropRect,
                        rotationDegrees = 0,
                    )
                    val outcome = runThreePassOnRoi(
                        roiBitmap = cropped,
                        isExhaustive = true,
                        wantDebugPreview = wantDebugPreview,
                    ) ?: return

                    val prevBest = bestOutcome
                    if (prevBest == null || outcome.eval.isBetterThan(prevBest.eval)) {
                        recycleSafely(prevBest?.debugPreviewBitmap)
                        bestOutcome = outcome
                    } else {
                        recycleSafely(outcome.debugPreviewBitmap)
                    }

                    if (bestOutcome.isDecisive) {
                        break
                    }
                } finally {
                    recycleSafely(cropped)
                }
            }

            if (isClosed.get()) return
            val finalOutcome = bestOutcome ?: RoiPassOutcome(
                passKind = OcrPassKind.RAW,
                rawText = "",
                elements = emptyList(),
                eval = OcrPassAssessment(hasCandidate = false, isPlausibleMainCandidate = false),
                roiAspectRatio = sourceBitmap.width.toFloat() / sourceBitmap.height.coerceAtLeast(1).toFloat(),
                isDecisive = false,
                debugPreviewBitmap = null,
            )

            frozenCopy = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
            if (captureProofFrame.get()) {
                proofCopy = sourceBitmap.copy(Bitmap.Config.ARGB_8888, false)
            }

            val packet = OcrFramePacket(
                rawText = finalOutcome.rawText,
                elements = finalOutcome.elements,
                roiAspectRatio = finalOutcome.roiAspectRatio,
                passKind = finalOutcome.passKind,
                fullFrameForProof = proofCopy,
                frozenPreviewBitmap = frozenCopy,
                debugPreviewBitmap = finalOutcome.debugPreviewBitmap,
                isManualTrigger = true,
                isFromGallery = true,
                secondaryRawText = finalOutcome.secondaryRawText,
                secondaryElements = finalOutcome.secondaryElements,
            )
            handedOff = true
            onFrameAnalyzed(packet)
        } catch (t: Throwable) {
            if (!isClosed.get()) {
                onAnalysisError(t)
            }
        } finally {
            if (!handedOff) {
                recycleSafely(proofCopy)
                recycleSafely(frozenCopy)
                recycleSafely(bestOutcome?.debugPreviewBitmap)
            }
        }
    }

    private fun processImageProxyInternal(
        imageProxy: ImageProxy,
        isManual: Boolean,
        includeFrozenPreview: Boolean,
    ) {
        var fullRawBitmap: Bitmap? = null
        var roiBitmap: Bitmap? = null
        var uprightProofBitmap: Bitmap? = null
        var frozenPreviewBitmap: Bitmap? = null
        var outcome: RoiPassOutcome? = null
        var handedOffPacket = false

        try {
            val rotationDegrees = imageProxy.imageInfo.rotationDegrees
            val bufferWidth = imageProxy.width
            val bufferHeight = imageProxy.height
            val rawCrop = imageProxy.cropRect
            val (vpW, vpH) = viewportSize.get()

            val bufferCropRect = IntCropRect(
                left = rawCrop.left,
                top = rawCrop.top,
                right = rawCrop.right,
                bottom = rawCrop.bottom,
            )

            val roiBufferRect = RoiCoordinateMapper.mapUprightRoiToBuffer(
                uprightRoi = roiRect,
                bufferWidth = bufferWidth,
                bufferHeight = bufferHeight,
                bufferCropRect = bufferCropRect,
                rotationDegrees = rotationDegrees,
                viewportWidth = vpW,
                viewportHeight = vpH,
            )

            if (roiBufferRect.isEmpty) {
                return
            }

            fullRawBitmap = imageProxy.toBitmap()

            // Crop only the ROI sub-region from the raw buffer, then rotate upright for OCR.
            roiBitmap = cropAndRotateBitmap(
                source = fullRawBitmap,
                crop = roiBufferRect,
                rotationDegrees = rotationDegrees,
            )

            val needUprightViewport = captureProofFrame.get() || includeFrozenPreview
            if (needUprightViewport) {
                val alignedViewportCrop = RoiCoordinateMapper.alignCropToViewportAspect(
                    crop = bufferCropRect,
                    rotationDegrees = rotationDegrees,
                    viewportWidth = vpW,
                    viewportHeight = vpH,
                )
                val uprightViewport = cropAndRotateBitmap(
                    source = fullRawBitmap,
                    crop = alignedViewportCrop,
                    rotationDegrees = rotationDegrees,
                )
                if (includeFrozenPreview && captureProofFrame.get()) {
                    frozenPreviewBitmap = uprightViewport
                    uprightProofBitmap = uprightViewport.copy(Bitmap.Config.ARGB_8888, false)
                } else if (includeFrozenPreview) {
                    frozenPreviewBitmap = uprightViewport
                } else {
                    uprightProofBitmap = uprightViewport
                }
            }

            // Raw full-sensor bitmap is no longer needed once derived bitmaps are extracted.
            recycleSafely(fullRawBitmap)
            fullRawBitmap = null

            outcome = runThreePassOnRoi(
                roiBitmap = roiBitmap,
                isExhaustive = isManual,
                wantDebugPreview = debugPreviewEnabled.get(),
            ) ?: return

            if (!isClosed.get()) {
                val packet = OcrFramePacket(
                    rawText = outcome.rawText,
                    elements = outcome.elements,
                    roiAspectRatio = outcome.roiAspectRatio,
                    passKind = outcome.passKind,
                    fullFrameForProof = uprightProofBitmap,
                    frozenPreviewBitmap = frozenPreviewBitmap,
                    debugPreviewBitmap = outcome.debugPreviewBitmap,
                    isManualTrigger = isManual,
                    isFromGallery = false,
                    secondaryRawText = outcome.secondaryRawText,
                    secondaryElements = outcome.secondaryElements,
                )
                handedOffPacket = true
                onFrameAnalyzed(packet)
            }
        } catch (t: Throwable) {
            if (!isClosed.get()) {
                onAnalysisError(t)
            }
        } finally {
            recycleSafely(fullRawBitmap)
            recycleSafely(roiBitmap)
            if (!handedOffPacket) {
                recycleSafely(uprightProofBitmap)
                recycleSafely(frozenPreviewBitmap)
                recycleSafely(outcome?.debugPreviewBitmap)
            }
            imageProxy.close()
        }
    }

    private fun runThreePassOnRoi(
        roiBitmap: Bitmap,
        isExhaustive: Boolean,
        wantDebugPreview: Boolean,
    ): RoiPassOutcome? {
        var lcdMild: ProcessedLcdBitmap? = null
        var lcdStrong: ProcessedLcdBitmap? = null
        var debugPreviewBitmap: Bitmap? = null

        try {
            val roiAspectRatio = roiBitmap.width.toFloat() / roiBitmap.height.coerceAtLeast(1).toFloat()

            // --- Pass 1: Original ROI → ML Kit (optimal for mechanical roller dials / Gas / Water) ---
            val pass1VisionText = recognizeSync(roiBitmap)
            if (isClosed.get()) return null

            val pass1RawText = pass1VisionText.text
            val pass1Elements = extractNormalizedElements(
                visionText = pass1VisionText,
                contentLeft = 0,
                contentTop = 0,
                contentWidth = roiBitmap.width,
                contentHeight = roiBitmap.height,
            )
            val pass1Eval = evaluatePass(pass1RawText, pass1Elements, roiAspectRatio)

            var winningPass = OcrPassKind.RAW
            var winningRawText = pass1RawText
            var winningElements = pass1Elements
            var winningEval = pass1Eval
            var secondaryRawText: String? = null
            var secondaryElements: List<OcrTextElement> = emptyList()
            var secondaryEval: OcrPassAssessment? = null
            var previewProcessed: ProcessedLcdBitmap? = null
            var previewDigitBoxes: List<IntCropRect> = emptyList()
            var decisive = pass1Eval.isPlausibleMainCandidate

            fun recordRunnerUp(
                rawText: String,
                elements: List<OcrTextElement>,
                eval: OcrPassAssessment,
            ) {
                if (!eval.hasCandidate) return
                val winSig = OcrPassArbiter.stripLeadingZeros(winningEval.topRawDigits)
                val altSig = OcrPassArbiter.stripLeadingZeros(eval.topRawDigits)
                if (altSig.isEmpty() || altSig == winSig) return
                val currentSecondary = secondaryEval
                if (currentSecondary == null || eval.isBetterThan(currentSecondary)) {
                    secondaryRawText = rawText
                    secondaryElements = elements
                    secondaryEval = eval
                }
            }

            val needPass2 = OcrPassArbiter.shouldCrossCheckPass1WithSevenSegment(pass1Eval)
            if (!needPass2) {
                if (wantDebugPreview) {
                    lcdMild = LcdOcrPreprocessor.preprocess(roiBitmap, LcdPreprocessProfile.MILD)
                    previewProcessed = lcdMild
                }
            } else {
                // --- Pass 2: Cleaned LCD B&W → SevenSegmentDecoder (MILD, then STRONG in same frame) ---
                lcdMild = LcdOcrPreprocessor.preprocess(roiBitmap, LcdPreprocessProfile.MILD)
                previewProcessed = lcdMild

                var bestSevenSegDecode: SevenSegmentDecodeResult? = null
                var bestSevenSegProcessed: ProcessedLcdBitmap? = null
                var bestSevenSegElements: List<OcrTextElement> = emptyList()
                var bestSevenSegEval = OcrPassAssessment(hasCandidate = false, isPlausibleMainCandidate = false)

                fun trySevenSegMask(
                    processed: ProcessedLcdBitmap,
                    binaryMask: IntArray,
                ) {
                    val decoded = SevenSegmentDecoder.decode(
                        binaryPixels = binaryMask,
                        width = processed.contentWidth,
                        height = processed.contentHeight,
                        minDigits = MIN_SEVEN_SEGMENT_DIGITS,
                    ) ?: return
                    val elems = listOf(OcrTextElement(decoded.text, decoded.overallBounds))
                    val eval = evaluatePass(decoded.text, elems, roiAspectRatio)
                    val prefer = bestSevenSegDecode == null ||
                        eval.isBetterThan(bestSevenSegEval) ||
                        (eval == bestSevenSegEval &&
                            (decoded.digits.size > bestSevenSegDecode!!.digits.size ||
                                (decoded.digits.size == bestSevenSegDecode!!.digits.size &&
                                    decoded.averageConfidence > bestSevenSegDecode!!.averageConfidence)))
                    if (prefer) {
                        bestSevenSegDecode = decoded
                        bestSevenSegProcessed = processed
                        bestSevenSegElements = elems
                        bestSevenSegEval = eval
                    }
                }

                // Prefer low-horizontal-dilation segmentation mask first so rightmost digit ('6')
                // stays separated from trailing 'kWh', then cross-check standard MILD mask if not plausible.
                trySevenSegMask(lcdMild, lcdMild.segmentationBinaryPixels)
                if (!bestSevenSegEval.isPlausibleMainCandidate) {
                    trySevenSegMask(lcdMild, lcdMild.binaryPixels)
                }

                // Only stop before STRONG if MILD already produced a genuinely plausible main reading.
                if (!bestSevenSegEval.isPlausibleMainCandidate) {
                    lcdStrong = LcdOcrPreprocessor.preprocess(roiBitmap, LcdPreprocessProfile.STRONG)
                    trySevenSegMask(lcdStrong, lcdStrong.segmentationBinaryPixels)
                    if (!bestSevenSegEval.isPlausibleMainCandidate) {
                        trySevenSegMask(lcdStrong, lcdStrong.binaryPixels)
                    }
                }

                val finalSevenSegDecode = bestSevenSegDecode
                val finalSevenSegProcessed = bestSevenSegProcessed
                if (finalSevenSegDecode != null &&
                    finalSevenSegProcessed != null &&
                    OcrPassArbiter.shouldSevenSegmentOverridePass1(
                        pass1Eval = pass1Eval,
                        sevenSegDecode = finalSevenSegDecode,
                        sevenSegEval = bestSevenSegEval,
                    )
                ) {
                    val prevRaw = winningRawText
                    val prevElements = winningElements
                    val prevEval = winningEval
                    winningPass = OcrPassKind.SEVEN_SEGMENT
                    winningRawText = finalSevenSegDecode.text
                    winningElements = bestSevenSegElements
                    winningEval = bestSevenSegEval
                    previewProcessed = finalSevenSegProcessed
                    previewDigitBoxes = finalSevenSegDecode.digits.map { it.pixelBounds }
                    recordRunnerUp(prevRaw, prevElements, prevEval)
                } else if (finalSevenSegDecode != null) {
                    recordRunnerUp(finalSevenSegDecode.text, bestSevenSegElements, bestSevenSegEval)
                }

                // Never treat an unplausible ("Check value") 7-segment decode (e.g. truncated 757
                // or misread 70757) as decisive — Pass 3 (LCD ML Kit) must still run to cross-check.
                val sevenSegDecisive = winningPass == OcrPassKind.SEVEN_SEGMENT &&
                    winningEval.isPlausibleMainCandidate

                val runPass3 = OcrPassArbiter.shouldRunPreprocessedLcdMlKit(
                    pass1Eval = pass1Eval,
                    winningPass = winningPass,
                    winningEval = winningEval,
                    isExhaustive = isExhaustive,
                ) && !sevenSegDecisive

                decisive = pass1Eval.isPlausibleMainCandidate || sevenSegDecisive

                if (runPass3) {
                    // --- Pass 3: Cleaned & morphologically closed LCD B&W → ML Kit ---
                    val activeProfile = nextMlKitLcdProfile.get()
                    val primaryProcessed = when (activeProfile) {
                        LcdPreprocessProfile.MILD -> lcdMild
                        LcdPreprocessProfile.STRONG -> lcdStrong ?: LcdOcrPreprocessor.preprocess(
                            roiBitmap,
                            LcdPreprocessProfile.STRONG,
                        ).also { lcdStrong = it }
                    }

                    val pass3VisionText = recognizeSync(primaryProcessed.bitmap)
                    if (isClosed.get()) return null

                    val pass3RawText = pass3VisionText.text
                    val pass3Elements = extractNormalizedElements(
                        visionText = pass3VisionText,
                        contentLeft = primaryProcessed.contentLeft,
                        contentTop = primaryProcessed.contentTop,
                        contentWidth = primaryProcessed.contentWidth,
                        contentHeight = primaryProcessed.contentHeight,
                    )
                    val pass3Eval = evaluatePass(pass3RawText, pass3Elements, roiAspectRatio)

                    if (OcrPassArbiter.shouldPreprocessedLcdOverride(winningEval, pass3Eval) ||
                        (!winningEval.hasCandidate && !pass3Eval.hasCandidate)
                    ) {
                        val prevRaw = winningRawText
                        val prevElements = winningElements
                        val prevEval = winningEval
                        winningPass = activeProfile.passKind
                        winningRawText = pass3RawText
                        winningElements = pass3Elements
                        winningEval = pass3Eval
                        previewProcessed = primaryProcessed
                        previewDigitBoxes = emptyList()
                        recordRunnerUp(prevRaw, prevElements, prevEval)
                    } else {
                        recordRunnerUp(pass3RawText, pass3Elements, pass3Eval)
                    }

                    if (pass3Eval.hasCandidate && winningPass == activeProfile.passKind) {
                        nextMlKitLcdProfile.set(activeProfile)
                    } else {
                        val alternateProfile = activeProfile.alternate()
                        val shouldTryAlternate = isExhaustive &&
                            (!winningEval.isPlausibleMainCandidate || winningPass == OcrPassKind.RAW)
                        if (shouldTryAlternate) {
                            val altProcessed = when (alternateProfile) {
                                LcdPreprocessProfile.MILD -> lcdMild
                                LcdPreprocessProfile.STRONG -> lcdStrong ?: LcdOcrPreprocessor.preprocess(
                                    roiBitmap,
                                    LcdPreprocessProfile.STRONG,
                                ).also { lcdStrong = it }
                            }
                            val pass3bVisionText = recognizeSync(altProcessed.bitmap)
                            if (isClosed.get()) return null

                            val pass3bRawText = pass3bVisionText.text
                            val pass3bElements = extractNormalizedElements(
                                visionText = pass3bVisionText,
                                contentLeft = altProcessed.contentLeft,
                                contentTop = altProcessed.contentTop,
                                contentWidth = altProcessed.contentWidth,
                                contentHeight = altProcessed.contentHeight,
                            )
                            val pass3bEval = evaluatePass(pass3bRawText, pass3bElements, roiAspectRatio)

                            if (OcrPassArbiter.shouldPreprocessedLcdOverride(winningEval, pass3bEval) ||
                                (!winningEval.hasCandidate && pass3bRawText.isNotBlank())
                            ) {
                                val prevRaw = winningRawText
                                val prevElements = winningElements
                                val prevEval = winningEval
                                winningPass = alternateProfile.passKind
                                winningRawText = pass3bRawText
                                winningElements = pass3bElements
                                winningEval = pass3bEval
                                previewProcessed = altProcessed
                                previewDigitBoxes = emptyList()
                                recordRunnerUp(prevRaw, prevElements, prevEval)
                                if (pass3bEval.hasCandidate) {
                                    nextMlKitLcdProfile.set(alternateProfile)
                                }
                            } else {
                                recordRunnerUp(pass3bRawText, pass3bElements, pass3bEval)
                            }
                        } else if (!isExhaustive) {
                            nextMlKitLcdProfile.set(alternateProfile)
                        }
                    }

                    decisive = winningEval.isPlausibleMainCandidate
                }
            }

            if (wantDebugPreview && previewProcessed != null) {
                debugPreviewBitmap = LcdOcrPreprocessor.createDebugPreviewCopy(
                    processed = previewProcessed,
                    digitBoxes = previewDigitBoxes,
                )
            }

            return RoiPassOutcome(
                passKind = winningPass,
                rawText = winningRawText,
                elements = winningElements,
                eval = winningEval,
                roiAspectRatio = roiAspectRatio,
                isDecisive = decisive,
                debugPreviewBitmap = debugPreviewBitmap,
                secondaryRawText = secondaryRawText,
                secondaryElements = secondaryElements,
            )
        } finally {
            recycleSafely(lcdMild?.bitmap)
            recycleSafely(lcdStrong?.bitmap)
        }
    }

    fun close() {
        if (isClosed.compareAndSet(false, true)) {
            runCatching { recognizer.close() }
        }
    }

    private fun recognizeSync(bitmap: Bitmap): Text {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        return Tasks.await(recognizer.process(inputImage), MLKIT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    private fun extractNormalizedElements(
        visionText: Text,
        contentLeft: Int,
        contentTop: Int,
        contentWidth: Int,
        contentHeight: Int,
    ): List<OcrTextElement> {
        if (contentWidth <= 0 || contentHeight <= 0) return emptyList()
        val result = ArrayList<OcrTextElement>(16)

        outer@ for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val lineElements = line.elements
                if (lineElements.isNotEmpty()) {
                    for (element in lineElements) {
                        if (result.size >= MeterOcrParser.MAX_TOTAL_TOKENS) break@outer
                        val normalized = normalizeBox(
                            box = element.boundingBox,
                            contentLeft = contentLeft,
                            contentTop = contentTop,
                            contentWidth = contentWidth,
                            contentHeight = contentHeight,
                        ) ?: continue
                        val text = element.text
                        if (text.isNotBlank()) {
                            result.add(OcrTextElement(text = text, normalizedBounds = normalized))
                        }
                    }
                } else {
                    if (result.size >= MeterOcrParser.MAX_TOTAL_TOKENS) break@outer
                    val normalized = normalizeBox(
                        box = line.boundingBox,
                        contentLeft = contentLeft,
                        contentTop = contentTop,
                        contentWidth = contentWidth,
                        contentHeight = contentHeight,
                    ) ?: continue
                    val text = line.text
                    if (text.isNotBlank()) {
                        result.add(OcrTextElement(text = text, normalizedBounds = normalized))
                    }
                }
            }
        }
        return result
    }

    private fun normalizeBox(
        box: Rect?,
        contentLeft: Int,
        contentTop: Int,
        contentWidth: Int,
        contentHeight: Int,
    ): NormalizedRect? {
        if (box == null) return null
        val l = ((box.left - contentLeft).toFloat() / contentWidth.toFloat()).coerceIn(0f, 1f)
        val t = ((box.top - contentTop).toFloat() / contentHeight.toFloat()).coerceIn(0f, 1f)
        val r = ((box.right - contentLeft).toFloat() / contentWidth.toFloat()).coerceIn(0f, 1f)
        val b = ((box.bottom - contentTop).toFloat() / contentHeight.toFloat()).coerceIn(0f, 1f)
        return if (r > l && b > t) {
            NormalizedRect(left = l, top = t, right = r, bottom = b)
        } else {
            null
        }
    }

    private fun normalizedToPixelRect(
        norm: NormalizedRect,
        width: Int,
        height: Int,
    ): IntCropRect {
        val left = (norm.left * width).roundToInt().coerceIn(0, (width - 1).coerceAtLeast(0))
        val top = (norm.top * height).roundToInt().coerceIn(0, (height - 1).coerceAtLeast(0))
        val right = (norm.right * width).roundToInt().coerceIn(left + 1, width)
        val bottom = (norm.bottom * height).roundToInt().coerceIn(top + 1, height)
        return IntCropRect(left = left, top = top, right = right, bottom = bottom)
    }

    private fun cropAndRotateBitmap(
        source: Bitmap,
        crop: IntCropRect,
        rotationDegrees: Int,
    ): Bitmap {
        val safeLeft = crop.left.coerceIn(0, (source.width - 1).coerceAtLeast(0))
        val safeTop = crop.top.coerceIn(0, (source.height - 1).coerceAtLeast(0))
        val safeWidth = crop.width.coerceIn(1, source.width - safeLeft)
        val safeHeight = crop.height.coerceIn(1, source.height - safeTop)

        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val matrix = if (normalizedRotation != 0) {
            Matrix().apply { postRotate(normalizedRotation.toFloat()) }
        } else {
            null
        }

        val created = Bitmap.createBitmap(
            source,
            safeLeft,
            safeTop,
            safeWidth,
            safeHeight,
            matrix,
            true,
        )
        return if (created === source) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            created
        }
    }

    private fun recycleSafely(bitmap: Bitmap?) {
        if (bitmap != null && !bitmap.isRecycled) {
            bitmap.recycle()
        }
    }

    companion object {
        private const val MIN_ANALYSIS_INTERVAL_MS: Long = 260L
        private const val MLKIT_TIMEOUT_MS: Long = 2_500L
        private const val MIN_SEVEN_SEGMENT_DIGITS: Int = 3

        /**
         * Wider horizontal center crop tried on gallery imports after the tight meter strip,
         * before falling back to the full upright image.
         */
        val GALLERY_WIDER_CENTER_CROP = NormalizedRect(
            left = 0.04f,
            top = 0.25f,
            right = 0.96f,
            bottom = 0.68f,
        )

        val GALLERY_FULL_IMAGE_CROP = NormalizedRect(
            left = 0f,
            top = 0f,
            right = 1f,
            bottom = 1f,
        )
    }
}
