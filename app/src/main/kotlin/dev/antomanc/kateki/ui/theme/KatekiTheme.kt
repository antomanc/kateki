package dev.antomanc.kateki.ui.theme

import android.provider.Settings
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import dev.antomanc.kateki.ui.components.LocalInkHaptics
import dev.antomanc.kateki.ui.components.rememberInkHaptics

val LocalKatekiColors = staticCompositionLocalOf { WashiColors }
val LocalKatekiTypography = staticCompositionLocalOf { KatekiTypography() }

/** True when the system asks for no animations; infinite effects (shimmer) then stay still. */
val LocalReducedMotion = staticCompositionLocalOf { false }

object KatekiTheme {
    val colors: KatekiColors
        @Composable @ReadOnlyComposable
        get() = LocalKatekiColors.current

    val type: KatekiTypography
        @Composable @ReadOnlyComposable
        get() = LocalKatekiTypography.current
}

@Composable
fun KatekiTheme(
    dark: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = if (dark) SumiColors else WashiColors
    val context = LocalContext.current
    val reducedMotion =
        remember(context) {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }
    CompositionLocalProvider(
        LocalKatekiColors provides colors,
        LocalKatekiTypography provides remember { KatekiTypography() },
        LocalReducedMotion provides (LocalReducedMotion.current || reducedMotion),
        LocalInkHaptics provides rememberInkHaptics(),
        LocalTextSelectionColors provides
            TextSelectionColors(handleColor = colors.accent, backgroundColor = colors.accent.copy(alpha = 0.22f)),
        content = content,
    )
}
