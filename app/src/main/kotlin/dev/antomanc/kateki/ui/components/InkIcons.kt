package dev.antomanc.kateki.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** Icons are drawn on the 24-unit grid, displayed at 24dp. */
private const val VIEWPORT = 24f

/** Thin 1.4-stroke line icons drawn for Kateki, on a 24-unit grid. */
object InkIcons {
    private fun icon(
        name: String,
        vararg paths: String,
        strokeWidth: Float = 1.4f,
    ): ImageVector =
        ImageVector
            .Builder(name, VIEWPORT.dp, VIEWPORT.dp, VIEWPORT, VIEWPORT)
            .apply {
                paths.forEach { data ->
                    addPath(
                        pathData = addPathNodes(data),
                        fill = null,
                        stroke = SolidColor(Color.Black),
                        strokeLineWidth = strokeWidth,
                        strokeLineCap = StrokeCap.Round,
                        strokeLineJoin = StrokeJoin.Round,
                    )
                }
            }.build()

    val ChevronLeft = icon("chevron_left", "M15 18l-6-6 6-6")
    val ChevronRight = icon("chevron_right", "M9 18l6-6-6-6")
    val ChevronDown = icon("chevron_down", "M6 9l6 6 6-6")
    val ArrowLeft = icon("arrow_left", "M19 12H5", "M12 19l-7-7 7-7")
    val ArrowRight = icon("arrow_right", "M5 12h14", "M12 5l7 7-7 7")
    val Settings =
        icon(
            "settings",
            "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6z",
            "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1" +
                "a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3" +
                "a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9" +
                "a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1" +
                "a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z",
        )
    val Mic = icon("mic", "M12 2.5a3 3 0 0 1 3 3v5.5a3 3 0 0 1-6 0V5.5a3 3 0 0 1 3-3z", "M19 10.5V12a7 7 0 0 1-14 0v-1.5", "M12 19v2.5")
    val Camera =
        icon(
            "camera",
            "M14.5 4.5h-5L7 7.5H4a2 2 0 0 0-2 2V18a2 2 0 0 0 2 2h16a2 2 0 0 0 2-2V9.5a2 2 0 0 0-2-2h-3z",
            "M12 10.3a3.2 3.2 0 1 0 0 6.4a3.2 3.2 0 1 0 0-6.4z",
        )
    val Photo =
        icon(
            "photo",
            "M5 4h14a1.5 1.5 0 0 1 1.5 1.5v13A1.5 1.5 0 0 1 19 20H5a1.5 1.5 0 0 1-1.5-1.5v-13A1.5 1.5 0 0 1 5 4z",
            "M3.5 16.5l5-5 4 4 2.5-2.5 5.5 5.5",
            "M15.5 7.5a1.5 1.5 0 1 0 0 3a1.5 1.5 0 1 0 0-3z",
        )
    val ArrowUp = icon("arrow_up", "M12 19V5", "M5.5 11.5L12 5l6.5 6.5", strokeWidth = 1.8f)
    val Check = icon("check", "M20 6L9 17l-5-5", strokeWidth = 2f)
    val Close = icon("close", "M18 6L6 18", "M6 6l12 12")
    val Plus = icon("plus", "M12 5v14", "M5 12h14")
    val Trash = icon("trash", "M4.5 7h15", "M9.5 7V4.5h5V7", "M6.5 7l1 12.5h9l1-12.5", "M10.25 10.5v6", "M13.75 10.5v6")
    val Repeat = icon("repeat", "M17 2.5l3 3-3 3", "M4 11.5v-2a4 4 0 0 1 4-4h12", "M7 21.5l-3-3 3-3", "M20 12.5v2a4 4 0 0 1-4 4H4")
    val Portions = icon("portions", "M21 15.5A9.5 9.5 0 1 1 8.5 3.1", "M21.5 12A9.5 9.5 0 0 0 12 2.5V12z")
    val Minus = icon("minus", "M5 12h14")
    val Unlink =
        icon(
            "unlink",
            "M10 14a4 4 0 0 1 0-5.6l2-2a4 4 0 0 1 5.6 5.6l-1 1",
            "M14 10a4 4 0 0 1 0 5.6l-2 2a4 4 0 0 1-5.6-5.6l1-1",
        )
    val Retry = icon("retry", "M20.5 12a8.5 8.5 0 1 1-8.5-8.5c2.4 0 4.6 1 6.2 2.6L20.5 8.5", "M20.5 3.5v5h-5")
    val Star = icon("star", "M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8-4.3-4.1 5.9-.9z")
    val Index = icon("index", "M4 5h1M9 5h11", "M4 12h1M9 12h11", "M4 19h1M9 19h11")
    val Search = icon("search", "M11 4.5a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13z", "M20 20l-4.2-4.2")
    val Copy =
        icon(
            "copy",
            "M9 9h10a1.5 1.5 0 0 1 1.5 1.5v9A1.5 1.5 0 0 1 19 21H9a1.5 1.5 0 0 1-1.5-1.5v-9A1.5 1.5 0 0 1 9 9z",
            "M5 15H4.5A1.5 1.5 0 0 1 3 13.5v-9A1.5 1.5 0 0 1 4.5 3h9A1.5 1.5 0 0 1 15 4.5V5",
        )
    val Edit = icon("edit", "M16.5 4.5l3 3L8 19H5v-3L16.5 4.5z")
    val Trend = icon("trend", "M3.5 17.5L9 12l4 3.5 7.5-9", "M16.5 6.5h4v4")
    val Diary =
        icon("diary", "M6 3.5h11.5a1.5 1.5 0 0 1 1.5 1.5v14a1.5 1.5 0 0 1-1.5 1.5H6z", "M9.5 3.5v17", "M12.5 8.5h3.5", "M12.5 12h3.5")
    private const val LOCK_BODY =
        "M6.5 10.5h11a1.5 1.5 0 0 1 1.5 1.5v7a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 19v-7a1.5 1.5 0 0 1 1.5-1.5z"

    /** A pinned planned ingredient: its grams stay as they are. */
    val Lock = icon("lock", LOCK_BODY, "M8.5 10.5v-3a3.5 3.5 0 0 1 7 0v3", "M12 14.5v2")

    /** A free planned ingredient: the planner may move its grams. */
    val LockOpen = icon("lock_open", LOCK_BODY, "M8.5 10.5V6.5a3.5 3.5 0 0 1 6.5-1.8", "M12 14.5v2")

    /** The meal planner: a plate between fork and knife. */
    val Plate =
        icon(
            "plate",
            "M12 7a5 5 0 1 0 0 10a5 5 0 1 0 0-10z",
            "M2.5 4v3.5a1.5 1.5 0 0 0 3 0V4",
            "M4 9v11",
            "M21 20V4c-1.3.8-2 2.6-2 5v2.5h2",
        )
    val Clock = icon("clock", "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18z", "M12 7v5l3.5 2")
    val More = icon("more", "M5 12h.01", "M12 12h.01", "M19 12h.01", strokeWidth = 2.4f)
    val Sparkles = icon("sparkles", "M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z")
    val Sun =
        icon(
            "sun",
            "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8z",
            "M12 2.5v2M12 19.5v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2.5 12h2M19.5 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4",
        )
    val Leaf =
        icon(
            "leaf",
            "M11 20A7 7 0 0 1 9.8 6.1C15.5 5 17 4.5 19 2c1 2 2 4.2 2 8 0 5.5-4.8 10-10 10z",
            "M2 21c0-3 1.9-5.5 5.1-6.7",
        )
    val Download = icon("download", "M4 17v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2", "M12 3v12", "M7 10l5 5 5-5")
    val CheckBox =
        icon(
            "checkbox",
            "M5 4h14a1.5 1.5 0 0 1 1.5 1.5v13A1.5 1.5 0 0 1 19 20H5a1.5 1.5 0 0 1-1.5-1.5v-13A1.5 1.5 0 0 1 5 4z",
            "M8.5 12l2.3 2.3 4.7-4.8",
        )
    val Bolt = icon("bolt", "M13 2.5L4.5 13.5H12l-1 8L19.5 10.5H12l1-8z")
}

/** The star, filled: "saved as preset". */
val InkIcons.StarFilled: ImageVector
    get() = starFilled

private val starFilled: ImageVector =
    ImageVector
        .Builder("star_filled", 24.dp, 24.dp, 24f, 24f)
        .apply {
            addPath(
                pathData = addPathNodes("M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8L12 16.9l-5.2 2.7 1-5.8-4.3-4.1 5.9-.9z"),
                fill = SolidColor(Color.Black),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.4f,
                strokeLineJoin = StrokeJoin.Round,
            )
        }.build()
