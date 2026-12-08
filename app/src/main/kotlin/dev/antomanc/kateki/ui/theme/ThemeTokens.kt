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

/** Sumi: warm off-white on charcoal. Never pure black. */
val SumiColors =
    KatekiColors(
        canvas = Color(0xFF141311),
        field = Color(0xFF1E1C19),
        sheet = Color(0xFF1E1C19),
        ink = Color(0xFFEFECE6),
        inkSecondary = Color(0xFF9C968B),
        stone = Color(0xFF857F75),
        placeholder = Color(0xFF9C968B),
        hairline = Color(0x17EFECE6),
        rule = Color(0x2BEFECE6),
        track = Color(0x1FEFECE6),
        fill = Color(0xFF2C2925),
        accent = Color(0xFFD9876C),
        protein = Color(0xFF93A9C4),
        carbs = Color(0xFFC9AC6A),
        fat = Color(0xFFCF8A72),
        error = Color(0xFFE59A86),
        selectedRow = Color(0x0AEFECE6),
        scrim = Color(0x80000000),
        shade = Color(0x73000000),
        viewfinder = Color(0xFF0E0D0B),
        onViewfinder = Color(0xFFEFECE6),
        photoEdge = Color(0x1FEFECE6),
        isDark = true,
    )
