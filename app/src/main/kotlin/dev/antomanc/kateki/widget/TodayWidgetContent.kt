package dev.antomanc.kateki.widget

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.antomanc.kateki.R
import dev.antomanc.kateki.core.model.ThemePreference
import dev.antomanc.kateki.platform.QuickLogLaunch
import dev.antomanc.kateki.ui.diary.QuickLog
import dev.antomanc.kateki.ui.theme.KatekiColors
import dev.antomanc.kateki.ui.theme.SumiColors
import dev.antomanc.kateki.ui.theme.WashiColors
import java.text.NumberFormat
import kotlin.math.abs
import androidx.glance.color.ColorProvider as DayNight

private val Gutter = 16.dp
private val ButtonSize = 36.dp
private val PillPadding = 4.dp
private val HeroGap = 10.dp

/** From this height the ink bar shows under the hero line; from [TallHeight] the macros too. */
private val MediumHeight = 72.dp
private val TallHeight = 110.dp

/** Narrower than this, dictation leaves the pill (the dock's own mic is one tap further). */
private val DictateWidth = 290.dp

private val BarHeight = 4.dp
private val BarGap = 3.dp
private val MinSegment = 2.dp
private val MacroGap = 18.dp

/**
 * The day at a glance, in the hero's grammar: what is left as a Newsreader numeral with its unit,
 * the ink bar with one segment per meal, the three macros. The pill on the right opens the app
 * straight into typing, dictating or the camera; anywhere else opens the day.
 */
@Composable
internal fun TodayWidgetContent(state: TodayWidgetState) {
    val context = LocalContext.current
    val size = LocalSize.current
    val palette = WidgetPalette.of(state.theme)
    val medium = size.height >= MediumHeight
    val tall = size.height >= TallHeight
    val dictate = size.width >= DictateWidth
    val content = size.width - Gutter * 2
    val pill = ButtonSize * (if (dictate) 3 else 2) + PillPadding * 2
    Column(
        GlanceModifier
            .fillMaxSize()
            .appWidgetBackground()
            .background(palette.canvas)
            .cornerRadius(android.R.dimen.system_app_widget_background_radius)
            .padding(horizontal = Gutter, vertical = if (medium) 12.dp else 4.dp)
            .clickable(actionStartActivity(QuickLogLaunch.dayIntent(context))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Hero(state, palette, maxWidth = content - pill - HeroGap, numeralSp = if (medium) 40f else 30f, GlanceModifier.defaultWeight())
            Spacer(GlanceModifier.width(HeroGap))
            Actions(palette, dictate)
        }
        if (medium) {
            Spacer(GlanceModifier.height(10.dp))
            InkBar(state, palette, content)
        }
        if (tall) {
            Spacer(GlanceModifier.height(12.dp))
            Macros(state, palette, content)
        }
    }
}

@Composable
private fun Hero(
    state: TodayWidgetState,
    palette: WidgetPalette,
    maxWidth: Dp,
    numeralSp: Float,
    modifier: GlanceModifier = GlanceModifier,
) {
    val context = LocalContext.current
    val remaining = state.summary.remainingKcal
    val numeral = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0]).format(abs(remaining))
    val unit = context.getString(if (remaining < 0) R.string.kcal_over else R.string.kcal_left)
    val maxPx = (maxWidth.value * context.resources.displayMetrics.density).toInt()
    val line = heroLine(context, numeral, unit, numeralSp, unitSp = 13f, maxWidthPx = maxPx)
    Box(modifier.semantics { contentDescription = "$numeral $unit" }) {
        Image(ImageProvider(line.numeral), contentDescription = null, colorFilter = ColorFilter.tint(palette.ink))
        Image(ImageProvider(line.unit), contentDescription = null, colorFilter = ColorFilter.tint(palette.inkSecondary))
    }
}

/** The dock in miniature: a field-coloured pill with the ways in. */
@Composable
private fun Actions(
    palette: WidgetPalette,
    dictate: Boolean,
) {
    Row(
        GlanceModifier
            .height(ButtonSize + PillPadding * 2)
            .cornerRadius(ButtonSize / 2 + PillPadding)
            .background(palette.field)
            .padding(PillPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Action(R.drawable.ic_ink_write, R.string.shortcut_write_long, QuickLog.WRITE, palette)
        if (dictate) Action(R.drawable.ic_ink_mic, R.string.shortcut_dictate_long, QuickLog.DICTATE, palette)
        Action(R.drawable.ic_ink_camera, R.string.shortcut_camera_long, QuickLog.CAMERA, palette)
    }
}

@Composable
private fun Action(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    request: QuickLog,
    palette: WidgetPalette,
) {
    val context = LocalContext.current
    Box(
        GlanceModifier
            .size(ButtonSize)
            .cornerRadius(ButtonSize / 2)
            .clickable(actionStartActivity(QuickLogLaunch.intent(context, request))),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            ImageProvider(icon),
            contentDescription = context.getString(label),
            modifier = GlanceModifier.size(20.dp),
            colorFilter = ColorFilter.tint(palette.ink),
        )
    }
}

@Composable
private fun InkBar(
    state: TodayWidgetState,
    palette: WidgetPalette,
    width: Dp,
) {
    val context = LocalContext.current
    val format = NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
    val description =
        context.getString(R.string.bar_description, format.format(state.summary.consumed.kcal), format.format(state.summary.targets.kcal))
    Box(
        GlanceModifier
            .fillMaxWidth()
            .height(BarHeight)
            .cornerRadius(BarHeight / 2)
            .background(palette.track)
            .semantics { contentDescription = description },
    ) {
        Row {
            segmentWidths(state.segments, width).forEachIndexed { i, segment ->
                if (i > 0) Spacer(GlanceModifier.width(BarGap))
                Box(
                    GlanceModifier
                        .width(segment)
                        .height(BarHeight)
                        .cornerRadius(1.dp)
                        .background(palette.ink),
                ) {}
            }
        }
    }
}

/** Widths of the bar's segments: each meal's share of [total], at least [MinSegment], cut where the bar ends. */
internal fun segmentWidths(
    fractions: List<Float>,
    total: Dp,
): List<Dp> {
    val widths = mutableListOf<Dp>()
    var x = 0.dp
    for (fraction in fractions) {
        if (x >= total) break
        val width = (total * fraction).coerceAtLeast(MinSegment).coerceAtMost(total - x)
        widths += width
        x += width + BarGap
    }
    return widths
}

@Composable
private fun Macros(
    state: TodayWidgetState,
    palette: WidgetPalette,
    width: Dp,
) {
    val consumed = state.summary.consumed
    val targets = state.summary.targets
    val column = (width - MacroGap * 2) / 3
    Row(GlanceModifier.fillMaxWidth()) {
        Macro(Macro.PROTEIN, consumed.protein, targets.protein, palette.protein, palette, column)
        Spacer(GlanceModifier.width(MacroGap))
        Macro(Macro.CARBS, consumed.carbs, targets.carbs, palette.carbs, palette, column)
        Spacer(GlanceModifier.width(MacroGap))
        Macro(Macro.FAT, consumed.fat, targets.fat, palette.fat, palette, column)
    }
}

private enum class Macro(
    @StringRes val letter: Int,
    @StringRes val label: Int,
) {
    PROTEIN(R.string.macro_protein_letter, R.string.macro_protein_name),
    CARBS(R.string.macro_carbs_letter, R.string.macro_carbs_name),
    FAT(R.string.macro_fat_letter, R.string.macro_fat_name),
}

@Composable
private fun Macro(
    macro: Macro,
    eaten: Int,
    target: Int,
    tone: ColorProvider,
    palette: WidgetPalette,
    width: Dp,
) {
    val context = LocalContext.current
    val description = context.getString(R.string.macro_description, context.getString(macro.label), eaten, target)
    val fraction = if (target > 0) (eaten.toFloat() / target).coerceIn(0f, 1f) else 0f

    fun style(
        color: ColorProvider,
        weight: FontWeight = FontWeight.Normal,
    ) = TextStyle(color = color, fontSize = 12.sp, fontWeight = weight, fontFamily = FontFamily.Monospace)
    Column(GlanceModifier.width(width).semantics { contentDescription = description }) {
        Row {
            Text(context.getString(macro.letter), style = style(tone, FontWeight.Medium), maxLines = 1)
            Text(" $eaten", style = style(palette.ink), maxLines = 1)
            Text("/$target", style = style(palette.inkSecondary), maxLines = 1)
        }
        Spacer(GlanceModifier.height(5.dp))
        Box(
            GlanceModifier
                .width(width)
                .height(2.dp)
                .cornerRadius(1.dp)
                .background(palette.track),
        ) {
            if (fraction > 0f) Box(GlanceModifier.width(width * fraction).height(2.dp).background(tone)) {}
        }
    }
}

/** Sumi & Washi for the widget: the app's choice when it is pinned, the system's when it follows it. */
internal class WidgetPalette private constructor(
    private val day: KatekiColors,
    private val night: KatekiColors,
) {
    val canvas = pick { it.canvas }
    val field = pick { it.field }
    val ink = pick { it.ink }
    val inkSecondary = pick { it.inkSecondary }
    val track = pick { it.track }
    val protein = pick { it.protein }
    val carbs = pick { it.carbs }
    val fat = pick { it.fat }

    private fun pick(token: (KatekiColors) -> Color): ColorProvider =
        if (day == night) ColorProvider(token(day)) else DayNight(day = token(day), night = token(night))

    companion object {
        fun of(theme: ThemePreference): WidgetPalette =
            when (theme) {
                ThemePreference.SYSTEM -> WidgetPalette(WashiColors, SumiColors)
                ThemePreference.WASHI -> WidgetPalette(WashiColors, WashiColors)
                ThemePreference.SUMI -> WidgetPalette(SumiColors, SumiColors)
            }
    }
}
