package dev.antomanc.kateki.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.theme.KatekiTheme

/** Resolves a meal's photo reference. Milestone 0 only has the bundled demo crops. */
fun photoResource(photo: String?): Int? =
    when (photo) {
        "demo:porridge" -> R.drawable.meal_photo_porridge
        "demo:pesto" -> R.drawable.meal_photo_pesto
        else -> null
    }

/** 36 dp square crop with 6 dp corners and a 1 dp inner edge. */
@Composable
fun MealPhoto(
    resource: Int,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(6.dp)
    Image(
        painter = painterResource(resource),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier =
            modifier
                .size(36.dp)
                .clip(shape)
                .border(1.dp, KatekiTheme.colors.photoEdge, shape),
    )
}
