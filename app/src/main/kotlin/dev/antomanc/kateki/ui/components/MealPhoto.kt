package dev.antomanc.kateki.ui.components

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.math.min
import kotlin.math.roundToInt

/** The bundled crops of the demo day; every other reference is a photo URI. */
private fun demoResource(photo: String): Int? =
    when (photo) {
        "demo:porridge" -> R.drawable.meal_photo_porridge
        "demo:pesto" -> R.drawable.meal_photo_pesto
        else -> null
    }

/**
 * A square crop with 6 dp corners and a 1 dp inner edge. Photos are decoded off the main thread
 * at the size shown; until then, and if the file is gone, the square stays a quiet fill.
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
    val bitmap by produceState<ImageBitmap?>(null, photo, edge) {
        if (resource == null) value = withContext(Dispatchers.IO) { thumbnail(context, photo, edge) }
    }
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(KatekiTheme.colors.fill),
    ) {
        val image = bitmap
        when {
            resource != null -> Image(painterResource(resource), null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
            image != null -> Image(image, null, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
        // The edge is drawn over the photo, so light crops still read as a square on paper.
        Box(Modifier.matchParentSize().border(1.dp, KatekiTheme.colors.photoEdge, shape))
    }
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
