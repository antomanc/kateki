package dev.antomanc.kateki.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Sumi & Washi colour tokens (SPEC §2.1). Every colour on screen comes from here. */
@Immutable
data class KatekiColors(
    val canvas: Color,
    val field: Color,
    val sheet: Color,
    val ink: Color,
    val inkSecondary: Color,
    val stone: Color,
    val placeholder: Color,
    val hairline: Color,
    val rule: Color,
    val track: Color,
    val fill: Color,
    val accent: Color,
    val protein: Color,
    val carbs: Color,
    val fat: Color,
    val error: Color,
    val selectedRow: Color,
    val scrim: Color,
    val shade: Color,
    /** The camera's frame before its first picture: dark in both themes, as a lens is. */
    val viewfinder: Color,
    val onViewfinder: Color,
    val photoEdge: Color,
    val primaryButton: Color = ink,
    val isDark: Boolean,
)

/** Washi: ink on paper, the default. */
val WashiColors =
    KatekiColors(
        canvas = Color(0xFFF6F3EC),
        field = Color(0xFFEFECE4),
        sheet = Color(0xFFFFFFFF),
        ink = Color(0xFF1C1B18),
        inkSecondary = Color(0xFF6E695F),
        stone = Color(0xFF7A756B),
        placeholder = Color(0xFF6E695F),
        hairline = Color(0x171C1B18),
        rule = Color(0x261C1B18),
        track = Color(0x1A1C1B18),
        fill = Color(0xFFE8E2D5),
        accent = Color(0xFFA4452C),
        protein = Color(0xFF3F5C7E),
        carbs = Color(0xFF8C6A1F),
        fat = Color(0xFF9C4A34),
        error = Color(0xFF9C3A2A),
        selectedRow = Color(0x091C1B18),
        scrim = Color(0x421C1B18),
        shade = Color(0x1A46371E),
        viewfinder = Color(0xFF2A2824),
        onViewfinder = Color(0xFFF6F3EC),
        photoEdge = Color(0x291C1B18),
        isDark = false,
    )

/** Sumi (Seiboku 青墨): warm Washi-ivory ink on deep indigo-slate pine-soot charcoal. Never pure black. */
val SumiColors =
    KatekiColors(
        canvas = Color(0xFF16191F),
        field = Color(0xFF262B35),
        sheet = Color(0xFF1F232B),
        ink = Color(0xFFEFECE4),
        inkSecondary = Color(0xFF9BA3B2),
        stone = Color(0xFF848D9E),
        placeholder = Color(0xFF9BA3B2),
        hairline = Color(0x1FDAE1F0),
        rule = Color(0x38DAE1F0),
        track = Color(0x24DAE1F0),
        fill = Color(0xFF333A47),
        accent = Color(0xFFE57F5C),
        protein = Color(0xFF8EB8E5),
        carbs = Color(0xFFDFBE72),
        fat = Color(0xFFE28E74),
        error = Color(0xFFEB967F),
        selectedRow = Color(0x0FDAE1F0),
        scrim = Color(0x880B0D11),
        shade = Color(0x7A090B0E),
        viewfinder = Color(0xFF0E1014),
        onViewfinder = Color(0xFFEFECE4),
        photoEdge = Color(0x26DAE1F0),
        primaryButton = Color(0xFFEAE4D7),
        isDark = true,
    )
