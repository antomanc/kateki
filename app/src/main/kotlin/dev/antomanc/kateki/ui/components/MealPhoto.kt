package dev.antomanc.kateki.ui.components

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.LocalReducedMotion
import dev.antomanc.kateki.ui.theme.Motion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

private const val THUMBNAIL_CACHE_ENTRIES = 64
private const val PHOTO_FADE_MS = 180
private val thumbnailCache = LruCache<String, ImageBitmap>(THUMBNAIL_CACHE_ENTRIES)

/** The bundled crops of the demo day; every other reference is a photo URI. */
private fun demoResource(photo: String): Int? =
    when (photo) {
        "demo:porridge" -> R.drawable.meal_photo_porridge
        "demo:pesto" -> R.drawable.meal_photo_pesto
        else -> null
    }

/**
 * A square crop with 6 dp corners and a 1 dp inner edge. Photos are decoded off the main thread
 * at the size shown and cached in memory; until then, and if the file is gone, the square stays a quiet fill.
 */
@Composable
fun MealPhoto(
    photo: String,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
) {
    val shape = RoundedCornerShape(6.dp)
    val resource = demoResource(photo)
    val context = LocalContext.current
    val edge = with(LocalDensity.current) { size.roundToPx() }
    val cacheKey = "$photo@$edge"
    val cached = if (resource == null) thumbnailCache.get(cacheKey) else null
    val bitmap by produceState(cached, photo, edge) {
        value = cached
        if (resource == null && value == null) {
            val decoded = withContext(Dispatchers.IO) { thumbnail(context, photo, edge) }
            if (decoded != null) thumbnailCache.put(cacheKey, decoded)
            value = decoded
        }
    }
    val still = LocalReducedMotion.current
    val image = bitmap
    val imageAlpha by animateFloatAsState(
        targetValue = if (image != null) 1f else 0f,
        animationSpec = if (still) snap() else Motion.ease(PHOTO_FADE_MS),
        label = "meal_photo_alpha",
    )
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(KatekiTheme.colors.fill),
    ) {
        when {
            resource != null -> {
                Image(painterResource(resource), null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            }

            image != null -> {
                Image(
                    image,
                    null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(size).alpha(imageAlpha),
                )
            }
        }
        // The edge is drawn over the photo, so light crops still read as a square on paper.
        Box(Modifier.matchParentSize().border(1.dp, KatekiTheme.colors.photoEdge, shape))
    }
}

/** Full-screen modal viewer for inspecting an attached meal photo at full resolution. */
@Composable
fun MealPhotoViewer(
    photo: String,
    closeLabel: String,
    onDismiss: () -> Unit,
) {
    val resource = demoResource(photo)
    val context = LocalContext.current
    val fullBitmap by produceState<ImageBitmap?>(null, photo) {
        if (resource == null) value = withContext(Dispatchers.IO) { fullImage(context, photo) }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties =
            androidx.compose.ui.window
                .DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Color.Black
                        .copy(alpha = 0.92f),
                ).pressScale(onClickLabel = closeLabel, onClick = onDismiss),
            contentAlignment = androidx.compose.ui.Alignment.Center,
        ) {
            when {
                resource != null -> {
                    Image(
                        painterResource(resource),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                    )
                }

                fullBitmap != null -> {
                    Image(
                        fullBitmap!!,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(16.dp),
                    )
                }
            }
            Box(
                Modifier
                    .align(androidx.compose.ui.Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(12.dp)
                    .size(48.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(
                        androidx.compose.ui.graphics.Color.Black
                            .copy(alpha = 0.55f),
                    ).pressScale(onClickLabel = closeLabel, onClick = onDismiss),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                androidx.compose.material3.Icon(
                    InkIcons.Close,
                    contentDescription = closeLabel,
                    tint = androidx.compose.ui.graphics.Color.White,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

private fun fullImage(
    context: Context,
    photo: String,
): ImageBitmap? =
    try {
        ImageDecoder
            .decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(photo))) { decoder, info, _ ->
                val maxEdge = 1600
                val edge = kotlin.math.max(info.size.width, info.size.height)
                if (edge > maxEdge) {
                    val scale = maxEdge.toFloat() / edge
                    decoder.setTargetSize(
                        (info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1),
                    )
                }
            }.asImageBitmap()
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

private fun thumbnail(
    context: Context,
    photo: String,
    edge: Int,
): ImageBitmap? =
    try {
        ImageDecoder
            .decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(photo))) { decoder, info, _ ->
                val scale = edge.toFloat() / min(info.size.width, info.size.height)
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
            }.asImageBitmap()
    } catch (_: IOException) {
        null
    }
