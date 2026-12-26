package dev.antomanc.kateki.ui.camera

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.antomanc.kateki.R
import dev.antomanc.kateki.platform.MealPhotoStore
import dev.antomanc.kateki.ui.components.InkIcons
import dev.antomanc.kateki.ui.components.liftInk
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.diary.BarcodeScanState
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resumeWithException

private val Gutter = 22.dp
private const val VIEWFINDER_RATIO = 3f / 4f
private const val ANALYSIS_WIDTH = 1280
private const val ANALYSIS_HEIGHT = 720

/** The camera's lifecycle in the sheet: binding, ready, taking a photo, or not available at all. */
sealed interface CameraState {
    data object Initializing : CameraState

    data object Ready : CameraState

    data object Capturing : CameraState

    /** Binding failed (no back camera, or the camera is taken): the sheet says so instead of crashing. */
    data object Unavailable : CameraState

    /** The user has not allowed the camera: the sheet says so and offers the system settings. */
    data object Denied : CameraState
}

/**
 * One camera for both inputs (SPEC §3.3): a barcode in view is read continuously and looked up
 * at once; the shutter takes a photo of the meal instead. A barcode Open Food Facts does not know
 * ([BarcodeScanState.NotFound]) offers to photograph its nutrition label: while the user aims at
 * it, barcodes are not read and the shutter's photo goes to [onLabelPhoto]. [onPhoto] gets a meal
 * photo's URI. Beside the shutter, a picture from the gallery takes the shutter's place: it is
 * copied into [photos] and goes where the shutter's photo would. A label photo carries the scan it
 * was taken for, so one that lands after the user moved on is not read as another code's label.
 *
 * Without the camera permission the camera is not opened: the sheet says it is not allowed, offers
 * the app's system settings, and the gallery still works. The permission is checked again each
 * time the app resumes, so the camera binds as soon as the user comes back having allowed it.
 */
@Composable
fun CameraSheetContent(
    scanState: BarcodeScanState,
    photos: MealPhotoStore,
    onBarcode: (String) -> Unit,
    onPhoto: (String) -> Unit,
    onLabelPhoto: (String, BarcodeScanState.ScanningLabel) -> Unit,
    onScanLabel: () -> Unit,
    onKeepScanning: () -> Unit,
    onPhotoError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val readsBarcodes =
        scanState !is BarcodeScanState.ScanningLabel &&
            scanState !is BarcodeScanState.ExtractingLabel &&
            scanState !is BarcodeScanState.LookingUp
    val context = LocalContext.current
    var cameraAllowed by remember { mutableStateOf(context.cameraAllowed()) }
    LifecycleResumeEffect(Unit) {
        cameraAllowed = context.cameraAllowed()
        onPauseOrDispose {}
    }
    val camera = rememberMealCamera(onBarcode, readsBarcodes, cameraAllowed)
    val scope = rememberCoroutineScope()
    val resolver = context.contentResolver
    // The label scan the picker was opened for; it outlives a rotation while the picker is up.
    var galleryLabel by rememberSaveable(stateSaver = LabelTargetSaver) { mutableStateOf<BarcodeScanState.ScanningLabel?>(null) }
    val deliver = { uri: String, label: BarcodeScanState.ScanningLabel? -> if (label != null) onLabelPhoto(uri, label) else onPhoto(uri) }
    val gallery =
        rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { picked ->
            val forLabel = galleryLabel
            galleryLabel = null
            if (picked == null) return@rememberLauncherForActivityResult
            // An unavailable camera stays unavailable once the picture is in.
            val before = camera.state
            camera.state = CameraState.Capturing
            scope.launch {
                try {
                    deliver(photos.import(resolver, picked), forLabel)
                } catch (_: IOException) {
                    // Not a picture, or it could not be written.
                    onPhotoError()
                } catch (_: SecurityException) {
                    // The grant to read it is gone.
                    onPhotoError()
                } finally {
                    if (camera.state == CameraState.Capturing) camera.state = before
                }
            }
        }
    CameraSheetLayout(
        scanState = scanState,
        cameraState = camera.state,
        onShutter = {
            val forLabel = scanState as? BarcodeScanState.ScanningLabel
            camera.state = CameraState.Capturing
            scope.launch {
                try {
                    deliver(camera.capture(photos), forLabel)
                } catch (_: ImageCaptureException) {
                    onPhotoError()
                } catch (_: IOException) {
                    // The photo could not be written: storage full or gone.
                    onPhotoError()
                } finally {
                    if (camera.state == CameraState.Capturing) camera.state = CameraState.Ready
                }
            }
        },
        onGallery = {
            galleryLabel = scanState as? BarcodeScanState.ScanningLabel
            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        onScanLabel = onScanLabel,
        onKeepScanning = onKeepScanning,
        onOpenSettings = {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
            )
        },
        modifier = modifier,
    ) {
        camera.surfaceRequest?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.matchParentSize()) }
    }
}

/**
 * The camera sheet without the camera: titles, the viewfinder frame around [viewfinder], the
 * status pill, the label actions, and the shutter with the gallery beside it. Screenshot tests draw
 * it with an empty frame.
 */
@Composable
internal fun CameraSheetLayout(
    scanState: BarcodeScanState,
    cameraState: CameraState,
    onShutter: () -> Unit,
    onGallery: () -> Unit,
    onScanLabel: () -> Unit,
    onKeepScanning: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewfinder: @Composable BoxScope.() -> Unit,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val label = scanState is BarcodeScanState.ScanningLabel || scanState is BarcodeScanState.ExtractingLabel
    Column(
        modifier.navigationBarsPadding().padding(horizontal = Gutter).padding(top = 6.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CameraGuide(label)
        Box(
            Modifier
                .weight(1f, fill = false)
                .aspectRatio(VIEWFINDER_RATIO, matchHeightConstraintsFirst = true)
                .testTag("camera_frame")
                .clip(RoundedCornerShape(16.dp))
                .background(colors.viewfinder),
            contentAlignment = Alignment.BottomCenter,
        ) {
            viewfinder()
            if (cameraState == CameraState.Ready) LabelCorners(label, Modifier.matchParentSize())
            if (scanState is BarcodeScanState.ExtractingLabel ||
                scanState is BarcodeScanState.LookingUp
            ) {
                ScanSweep(Modifier.matchParentSize())
            }
            val unavailable =
                when (cameraState) {
                    CameraState.Denied -> R.string.camera_denied
                    CameraState.Unavailable -> R.string.camera_unavailable
                    else -> null
                }
            if (unavailable != null) {
                Text(
                    stringResource(unavailable),
                    style = type.small,
                    color = colors.onViewfinder,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                )
            }
            StatusPill(scanState)
        }
        LabelActions(scanState, cameraState, onScanLabel, onKeepScanning, onOpenSettings, Modifier.padding(top = 10.dp))
        val busy = scanState is BarcodeScanState.LookingUp || scanState is BarcodeScanState.ExtractingLabel
        Row(
            Modifier.padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // The gallery works without a camera; a matching space on the right keeps the shutter centred.
            GalleryButton(enabled = cameraState != CameraState.Capturing && !busy, onClick = onGallery)
            Shutter(enabled = cameraState == CameraState.Ready && !busy, onClick = onShutter)
            Spacer(Modifier.size(48.dp))
        }
    }
}

/** What the camera is doing with a code, over the bottom of the viewfinder; absent when idle. */
@Composable
private fun StatusPill(scanState: BarcodeScanState) {
    val colors = KatekiTheme.colors
    val status =
        when (scanState) {
            is BarcodeScanState.LookingUp -> R.string.camera_looking_up
            is BarcodeScanState.NotFound -> R.string.camera_not_found
            is BarcodeScanState.ExtractingLabel -> R.string.camera_reading_label
            BarcodeScanState.Scanning, is BarcodeScanState.ScanningLabel, is BarcodeScanState.Cooldown -> null
        }
    Box(
        Modifier
            .padding(bottom = 14.dp)
            .liftInk(status)
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        if (status != null && scanState is BarcodeScanState.ExtractingLabel) {
            val description = stringResource(status)
            Box(
                Modifier.size(48.dp).semantics {
                    contentDescription = description
                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                },
            )
        } else if (status != null) {
            Text(
                stringResource(status),
                style = KatekiTheme.type.small,
                color = colors.onViewfinder,
                textAlign = TextAlign.Center,
                modifier =
                    Modifier
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.viewfinder)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * Under the viewfinder, a line that is empty while barcodes are read: for an unknown code, "scan
 * the label" and "keep scanning"; while aiming at the label, the way back; without the camera
 * permission, the way to allow it. Its height never changes, so the viewfinder stays put.
 */
@Composable
private fun LabelActions(
    scanState: BarcodeScanState,
    cameraState: CameraState,
    onScanLabel: () -> Unit,
    onKeepScanning: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val height = cameraActionHeight(constraints.maxWidth)
        Row(
            Modifier.fillMaxWidth().heightIn(min = height).liftInk(scanState::class),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (cameraState == CameraState.Denied) {
                TextAction(stringResource(R.string.camera_open_settings), colors.ink, filled = true, onClick = onOpenSettings)
            } else if (scanState is BarcodeScanState.NotFound) {
                TextAction(
                    stringResource(R.string.camera_scan_label),
                    colors.ink,
                    filled = true,
                    onClick = onScanLabel,
                    modifier = Modifier.weight(1f, fill = false),
                )
                TextAction(
                    stringResource(R.string.camera_keep_scanning),
                    colors.inkSecondary,
                    filled = false,
                    onClick = onKeepScanning,
                    modifier = Modifier.weight(1f, fill = false),
                )
            } else if (scanState is BarcodeScanState.ScanningLabel) {
                TextAction(stringResource(R.string.camera_back_to_scanning), colors.inkSecondary, filled = false, onClick = onKeepScanning)
            }
        }
    }
}

/** A quiet text button: the chosen one on the Warm Stone Fill, the other bare in Muted Ink. */
@Composable
private fun TextAction(
    text: String,
    color: Color,
    filled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    Text(
        text,
        style = KatekiTheme.type.small,
        color = color,
        textAlign = TextAlign.Center,
        modifier =
            modifier
                .heightIn(min = 48.dp)
                .pressScale(onClickLabel = text, onClick = onClick)
                .wrapContentHeight()
                .clip(RoundedCornerShape(8.dp))
                .background(if (filled) colors.fill else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 9.dp),
    )
}

/** A quiet way to the gallery beside the shutter: a line icon, no ring. */
@Composable
private fun GalleryButton(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val label = stringResource(R.string.camera_gallery)
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(InkIcons.Photo, contentDescription = null, tint = if (enabled) colors.ink else colors.rule, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun Shutter(
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val label = stringResource(R.string.camera_shutter)
    Box(
        modifier
            .size(68.dp)
            .clip(CircleShape)
            .border(2.dp, colors.ink, CircleShape)
            .pressScale(enabled = enabled, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val radius by animateFloatAsState(
            if (enabled) 1f else .78f,
            if (LocalReducedMotion.current) snap() else Motion.ease(200),
            label = "shutter",
        )
        Box(
            Modifier
                .size(54.dp)
                .graphicsLayer {
                    scaleX = radius
                    scaleY = radius
                }.clip(CircleShape)
                .background(if (enabled) colors.ink else colors.rule),
        )
    }
}

/** Keeps the picker's label target across a rotation, as its code and session. */
private val LabelTargetSaver =
    Saver<BarcodeScanState.ScanningLabel?, List<Any>>(
        save = { label -> label?.let { listOf(it.code, it.session) } ?: emptyList() },
        restore = { saved -> if (saved.size == 2) BarcodeScanState.ScanningLabel(saved[0] as String, saved[1] as Long) else null },
    )

/** Preview, photo capture and barcode analysis bound to the sheet's lifetime. */
private class MealCamera {
    var surfaceRequest: SurfaceRequest? by mutableStateOf(null)
    var state: CameraState by mutableStateOf(CameraState.Initializing)
    val preview = Preview.Builder().build().apply { setSurfaceProvider { surfaceRequest = it } }
    val capture: ImageCapture =
        ImageCapture
            .Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(
                ResolutionSelector
                    .Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(MealPhotoStore.captureEdge, MealPhotoStore.captureEdge * 3 / 4),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    ).build(),
            ).build()
    val analysis: ImageAnalysis =
        ImageAnalysis
            .Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setResolutionSelector(
                ResolutionSelector
                    .Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(ANALYSIS_WIDTH, ANALYSIS_HEIGHT),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    ).build(),
            ).build()

    suspend fun capture(photos: MealPhotoStore): String {
        val image =
            suspendCancellableCoroutine { continuation ->
                capture.takePicture(
                    Runnable::run,
                    object : ImageCapture.OnImageCapturedCallback() {
                        // A capture that lands after the sheet closed still closes its image.
                        override fun onCaptureSuccess(image: ImageProxy) = continuation.resume(image) { _, captured, _ -> captured.close() }

                        override fun onError(exception: ImageCaptureException) = continuation.resumeWithException(exception)
                    },
                )
            }
        return image.use {
            val frame = withContext(Dispatchers.Default) { it.toBitmap() }
            photos.save(frame, it.imageInfo.rotationDegrees)
        }
    }
}

@Composable
private fun rememberMealCamera(
    onBarcode: (String) -> Unit,
    readsBarcodes: Boolean,
    allowed: Boolean,
): MealCamera {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBarcode by rememberUpdatedState(onBarcode)
    val readsBarcodesFlag = remember { AtomicBoolean(readsBarcodes) }
    SideEffect { readsBarcodesFlag.set(readsBarcodes) }
    val camera = remember { MealCamera() }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(analysisExecutor) { onDispose { analysisExecutor.shutdown() } }
    LaunchedEffect(lifecycleOwner, allowed) {
        if (!allowed) {
            // No permission: nothing is bound, and the shutter stays off.
            camera.state = CameraState.Denied
            return@LaunchedEffect
        }
        camera.state = CameraState.Initializing
        val mainExecutor = ContextCompat.getMainExecutor(context)
        camera.analysis.setAnalyzer(
            analysisExecutor,
            BarcodeAnalyzer(readsBarcodes = readsBarcodesFlag::get) { code ->
                mainExecutor.execute {
                    if (readsBarcodesFlag.get()) currentOnBarcode(code)
                }
            },
        )
        val provider = ProcessCameraProvider.awaitInstance(context)
        try {
            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, camera.preview, camera.capture, camera.analysis)
        } catch (_: IllegalArgumentException) {
            // No back camera on this device.
            camera.state = CameraState.Unavailable
        } catch (_: IllegalStateException) {
            // The camera is closed or taken by another app.
            camera.state = CameraState.Unavailable
        }
        if (camera.state == CameraState.Unavailable) {
            camera.analysis.clearAnalyzer()
            return@LaunchedEffect
        }
        camera.state = CameraState.Ready
        try {
            awaitCancellation()
        } finally {
            camera.state = CameraState.Initializing
            provider.unbind(camera.preview, camera.capture, camera.analysis)
            camera.analysis.clearAnalyzer()
        }
    }
    return camera
}

private fun Context.cameraAllowed(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
