package dev.antomanc.kateki.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.antomanc.kateki.R

private val NewsreaderDisplay = FontFamily(Font(R.font.newsreader_display_light, FontWeight.Light))
private val NewsreaderHeadline = FontFamily(Font(R.font.newsreader_headline_light, FontWeight.Light))
private val Newsreader =
    FontFamily(
        Font(R.font.newsreader_text_regular, FontWeight.Normal),
        Font(R.font.newsreader_italic, FontWeight.Normal, FontStyle.Italic),
    )
private val Inter = FontFamily(Font(R.font.inter_regular, FontWeight.Normal), Font(R.font.inter_medium, FontWeight.Medium))
private val JetBrainsMono =
    FontFamily(Font(R.font.jetbrains_mono_regular, FontWeight.Normal), Font(R.font.jetbrains_mono_medium, FontWeight.Medium))

/** Tabular figures on every style, so digits never shift while they animate (SPEC §2.2). */
private const val TNUM = "tnum"

private val Trimmed = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both)

private fun style(
    family: FontFamily,
    size: Float,
    lineHeight: Float,
    weight: FontWeight = FontWeight.Normal,
    italic: Boolean = false,
    tracking: Float = 0f,
) = TextStyle(
    fontFamily = family,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    fontWeight = weight,
    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    letterSpacing = tracking.em,
    fontFeatureSettings = TNUM,
)

/** The type ramp of DESIGN.md: Newsreader for figures and names, Inter for UI, JetBrains Mono for micro-labels. */
@Immutable
data class KatekiTypography(
    val display: TextStyle = style(NewsreaderDisplay, 80f, 72f, FontWeight.Light, tracking = -0.025f).copy(lineHeightStyle = Trimmed),
    val displayWide: TextStyle = style(NewsreaderDisplay, 64f, 58f, FontWeight.Light, tracking = -0.025f).copy(lineHeightStyle = Trimmed),
    val headline: TextStyle = style(NewsreaderHeadline, 40f, 40f, FontWeight.Light, tracking = -0.02f),
    val titleItalic: TextStyle = style(Newsreader, 26f, 26f, italic = true, tracking = -0.01f),
    val sectionItalic: TextStyle = style(Newsreader, 20f, 24f, italic = true),
    val title: TextStyle = style(Newsreader, 21f, 26f, tracking = -0.01f),
    val rowTitle: TextStyle = style(Newsreader, 17f, 22f),
    val rowKcal: TextStyle = style(Newsreader, 19f, 22f),
    val presetTitle: TextStyle = style(Newsreader, 16f, 21f),
    val itemKcal: TextStyle = style(Newsreader, 17f, 20f),
    val input: TextStyle = style(Inter, 16f, 22f),
    val body: TextStyle = style(Inter, 14.5f, 19f),
    val small: TextStyle = style(Inter, 13f, 17.5f),
    val smallMedium: TextStyle = style(Inter, 13f, 17.5f, FontWeight.Medium),
    val label: TextStyle = style(JetBrainsMono, 11.5f, 15f),
    val labelMedium: TextStyle = style(JetBrainsMono, 11.5f, 15f, FontWeight.Medium),
    val macro: TextStyle = style(JetBrainsMono, 12f, 16f),
    val badge: TextStyle = style(JetBrainsMono, 9.5f, 13f, FontWeight.Medium, tracking = 0.06f),
    val rulerLabel: TextStyle = style(JetBrainsMono, 10.5f, 13f),
)
