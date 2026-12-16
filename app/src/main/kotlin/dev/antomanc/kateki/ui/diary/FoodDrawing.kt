package dev.antomanc.kateki.ui.diary

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import dev.antomanc.kateki.ui.theme.KatekiTheme
import dev.antomanc.kateki.ui.theme.WashiColors

private enum class Illustration(vararg val words: String) {
    COFFEE("coffee", "caffè", "espresso", "kaffee", "café", "cappuccino"),
    APPLE("mela", "apple", "pomme", "apfel", "manzana", "maçã"),
    CITRUS("arancia", "arance", "orange", "naranja", "laranja"),
    BREAD("cracker", "pane", "bread", "toast", "pain", "brot", "pão", "pan"),
    EGG("uova", "uovo", "egg", "eggs", "œuf", "huevo", "ovo", "eier"),
    BOWL,
}

/** A decorative cue only. An unknown dish gets a ceramic bowl and never an inferred food ID. */
@Composable
internal fun FoodDrawing(title: String, modifier: Modifier = Modifier) {
    val kind =
        remember(title) {
            val tokens = title.lowercase().split(Regex("[^\\p{L}]+"))
            Illustration.entries.firstOrNull { it.words.any(tokens::contains) } ?: Illustration.BOWL
        }
    val colors = KatekiTheme.colors
    val paper = WashiColors.canvas
    val ochre = Color(0xFFE4A13D)
    val tea = Color(0xFF834C2B)
    val sage = Color(0xFF71914D)
    Canvas(modifier) {
        scale(size.minDimension / 32f, pivot = Offset.Zero) {
            fun oval(color: Color, x: Float, y: Float, w: Float, h: Float) = drawOval(color, Offset(x, y), Size(w, h))
            oval(colors.shade, 3f, 24f, 26f, 5f)
            when (kind) {
                Illustration.COFFEE -> {
                    oval(colors.protein, 2f, 20f, 27f, 7f)
                    drawCircle(colors.protein, 5f, Offset(24f, 15f), style = Stroke(2.5f))
                    drawRoundRect(colors.protein, Offset(4f, 9f), Size(20f, 15f), CornerRadius(6f))
                    oval(paper, 4f, 5f, 20f, 9f)
                    oval(tea, 6f, 7f, 16f, 6f)
                    oval(ochre, 9f, 8f, 9f, 2f)
                    drawLine(paper.copy(alpha = 0.6f), Offset(7f, 15f), Offset(8f, 20f), 1.5f)
                }

                Illustration.APPLE, Illustration.CITRUS -> {
                    val apple = kind == Illustration.APPLE
                    val skin = if (apple) Color(0xFFCE513C) else ochre
                    drawLine(tea, Offset(16f, 12f), Offset(14f, 3f), 2f)
                    oval(sage, 16f, 2f, 10f, 5f)
                    if (apple) {
                        oval(skin, 4f, 8f, 16f, 20f)
                        oval(skin, 12f, 8f, 16f, 20f)
                    } else {
                        oval(skin, 5f, 7f, 22f, 22f)
                    }
                    oval(paper.copy(alpha = 0.65f), 9f, 11f, 3f, 6f)
                }

                Illustration.BREAD -> {
                    drawRoundRect(tea, Offset(4f, 5f), Size(21f, 22f), CornerRadius(4f))
                    drawRoundRect(ochre, Offset(7f, 3f), Size(21f, 22f), CornerRadius(4f))
                    drawRoundRect(paper.copy(alpha = 0.42f), Offset(9f, 5f), Size(17f, 18f), CornerRadius(3f))
                    for (x in 12..22 step 5) for (y in 9..19 step 5) drawCircle(tea, 0.85f, Offset(x.toFloat(), y.toFloat()))
                }

                Illustration.EGG -> {
                    oval(Color(0xFFD8B18A), 3f, 3f, 17f, 24f)
                    oval(paper, 10f, 6f, 19f, 22f)
                    drawCircle(ochre, 6f, Offset(19.5f, 19f))
                }

                Illustration.BOWL -> {
                    drawArc(colors.protein, 0f, 180f, true, Offset(2f, 1f), Size(28f, 26f))
                    oval(paper, 2f, 8f, 28f, 10f)
                    oval(ochre, 4f, 10f, 24f, 7f)
                    oval(sage, 7f, 7f, 10f, 6f)
                    oval(sage, 14f, 5f, 7f, 8f)
                    drawCircle(colors.accent, 3f, Offset(21f, 12f))
                    drawArc(paper, 35f, 110f, false, Offset(6f, 5f), Size(20f, 18f), style = Stroke(1.3f))
                }
            }
        }
    }
}
