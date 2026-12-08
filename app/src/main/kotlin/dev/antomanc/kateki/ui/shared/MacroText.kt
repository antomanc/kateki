package dev.antomanc.kateki.ui.shared

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.antomanc.kateki.R
import dev.antomanc.kateki.ui.theme.KatekiTheme

/**
 * A formatted line such as "P 140 · C 260 · F 75 g" with each macro letter in its earth pigment,
 * as on the day screen, and a no-break space after the letter so it never wraps away from its
 * number. Letters are matched as whole words, so units ("g") and words are left alone.
 */
@Composable
fun pigmentMacroLetters(text: String): AnnotatedString {
    val colors = KatekiTheme.colors
    val pigments =
        mapOf(
            stringResource(R.string.macro_protein_letter) to colors.protein,
            stringResource(R.string.macro_carbs_letter) to colors.carbs,
            stringResource(R.string.macro_fat_letter) to colors.fat,
        )
    val letters = Regex("(?<=^|\\s)(" + pigments.keys.joinToString("|") { Regex.escape(it) } + ") (?=\\d)")
    return buildAnnotatedString {
        var at = 0
        letters.findAll(text).forEach { match ->
            append(text.substring(at, match.range.first))
            val letter = match.groupValues[1]
            pushStyle(SpanStyle(color = pigments.getValue(letter), fontWeight = FontWeight.Medium))
            append(letter)
            pop()
            append(NO_BREAK_SPACE)
            at = match.range.last + 1
        }
        append(text.substring(at))
    }
}

private const val NO_BREAK_SPACE = ' '
