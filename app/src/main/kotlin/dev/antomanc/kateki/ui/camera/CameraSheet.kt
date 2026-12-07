package dev.antomanc.kateki.ui.camera

import android.util.Size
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
import androidx.camera.mlkit.vision.MlKitAnalyzer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import dev.antomanc.kateki.R
import dev.antomanc.kateki.platform.MealPhotoStore
import dev.antomanc.kateki.ui.components.pressScale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.resumeWithException

private val Gutter = 22.dp
private const val VIEWFINDER_RATIO = 3f / 4f

/** The camera's lifecycle in the sheet: binding, ready, taking a photo, or not available at all. */
sealed interface CameraState {
    data object Initializing : CameraState

    data object Ready : CameraState

    data object Capturing : CameraState

    /** Binding failed (no back camera, or the camera is taken): the sheet says so instead of crashing. */
    data object Unavailable : CameraState
}

/**
 * One camera for both inputs (SPEC §3.3): a barcode in view is read continuously and looked up
 * at once; the shutter takes a photo of the meal instead. [onPhoto] gets the saved photo's URI.
 */
@Composable
fun CameraSheetContent(
    isLookingUp: Boolean,
    photos: MealPhotoStore,
    onBarcode: (String) -> Unit,
    onPhoto: (String) -> Unit,
    onPhotoError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = KatekiTheme.colors
    val type = KatekiTheme.type
    val camera = rememberMealCamera(onBarcode)
    val scope = rememberCoroutineScope()
    Column(
        modifier.navigationBarsPadding().padding(horizontal = Gutter).padding(top = 6.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(stringResource(R.string.camera_title), style = type.title, color = colors.ink, modifier = Modifier.fillMaxWidth())
        Text(
            stringResource(R.string.camera_body),
            style = type.small,
            color = colors.inkSecondary,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 14.dp),
        )
        Box(
            Modifier
                .weight(1f, fill = false)
                .aspectRatio(VIEWFINDER_RATIO, matchHeightConstraintsFirst = true)
                .clip(RoundedCornerShape(16.dp))
                .background(colors.inverse),
            contentAlignment = Alignment.BottomCenter,
        ) {
            camera.surfaceRequest?.let { CameraXViewfinder(surfaceRequest = it, modifier = Modifier.matchParentSize()) }
            if (camera.state == CameraState.Unavailable) {
                Text(
                    stringResource(R.string.camera_unavailable),
                    style = type.small,
                    color = colors.onInverse,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 24.dp),
                )
            }
            val lookingUp by animateFloatAsState(if (isLookingUp) 1f else 0f, Motion.settle(), label = "lookingUp")
            Text(
                stringResource(R.string.camera_looking_up),
                style = type.small,
                color = colors.onInverse,
                modifier =
                    Modifier
                        .padding(bottom = 14.dp)
                        .graphicsLayer { alpha = lookingUp }
                        .clip(CircleShape)
                        .background(colors.inverse)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
        Shutter(
            enabled = camera.state == CameraState.Ready && !isLookingUp,
            onClick = {
                camera.state = CameraState.Capturing
                scope.launch {
                    try {
                        onPhoto(camera.capture(photos))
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
            modifier = Modifier.padding(top = 18.dp),
        )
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
        Box(Modifier.size(54.dp).clip(CircleShape).background(if (enabled) colors.ink else colors.rule))
    }
}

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
        ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()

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
private fun rememberMealCamera(onBarcode: (String) -> Unit): MealCamera {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentOnBarcode by rememberUpdatedState(onBarcode)
    val camera = remember { MealCamera() }
    val scanner =
        remember {
            BarcodeScanning.getClient(
                BarcodeScannerOptions
                    .Builder()
                    .setBarcodeFormats(Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E)
                    .build(),
            )
        }
    DisposableEffect(scanner) { onDispose { scanner.close() } }
    LaunchedEffect(lifecycleOwner) {
        val executor = ContextCompat.getMainExecutor(context)
        camera.analysis.setAnalyzer(
            executor,
            MlKitAnalyzer(listOf(scanner), ImageAnalysis.COORDINATE_SYSTEM_ORIGINAL, executor) { result ->
                result.getValue(scanner)?.firstNotNullOfOrNull { it.rawValue }?.let { currentOnBarcode(it) }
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
