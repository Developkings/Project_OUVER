package org.ouver.app.ui.design

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's icons, drawn from the symbols of the approved mockups (24-unit grid, round 1.9 stroke).
 * No icon library: each icon is a few path strings. Colour comes from the caller's tint.
 */
object OuverIcons {
    private const val GRID = 24f
    private const val STROKE = 1.9f

    private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 -$r ${r}h-${w - 2 * r}a$r $r 0 0 1 -$r -${r}v-${h - 2 * r}a$r $r 0 0 1 $r -${r}z"

    private fun circle(cx: Float, cy: Float, r: Float) =
        "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 -${2 * r} 0z"

    private fun icon(name: String, vararg paths: String, filled: Boolean = false): ImageVector {
        val builder = ImageVector.Builder(name, GRID.dp, GRID.dp, GRID, GRID)
        paths.forEach { d ->
            if (filled) {
                builder.addPath(addPathNodes(d), fill = SolidColor(Color.Black))
            } else {
                builder.addPath(
                    addPathNodes(d),
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = STROKE,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }
        return builder.build()
    }

    val Logo = icon(
        "logo",
        "M8 2.5h8a4 4 0 0 1 4 4v6.6c0 1.7-.9 3-2.3 3.7l-1.6.9v1.8a2 2 0 0 1-2 2H9.9a2 2 0 0 1-2-2v-1.8l-1.6-.9C4.9 16.1 4 14.8 4 13.1V6.5a4 4 0 0 1 4-4z",
        "M10 17.5v-1.4c0-1 .9-1.6 2-1.6s2 .6 2 1.6v1.4",
    )
    val Captions = icon("captions", rect(3f, 5f, 18f, 14f, 4.5f), "M7 11h5M15 11h2M7 15h3M13 15h4")
    val Speak = icon("speak", "M4 9.5v5h3.5L12 18.5v-13L7.5 9.5z", "M15.5 9a4 4 0 0 1 0 6M18.5 6.5a7.5 7.5 0 0 1 0 11")
    val Dictionary = icon("dictionary", "M5 5.5A2.5 2.5 0 0 1 7.5 3H19v14H7.5A2.5 2.5 0 0 0 5 19.5zM5 19.5A1.5 1.5 0 0 0 6.5 21H19M9 7.5h6")
    val Trainer = icon("trainer", "M2.5 12c2.6-3.7 5.1-5 7.2-4.2.8.3 1.5.9 2.3.9s1.5-.6 2.3-.9c2.1-.8 4.6.5 7.2 4.2-2.7 4-5.8 6-9.5 6s-6.8-2-9.5-6zM2.5 12h19")
    val Devices = icon("devices", rect(2.5f, 4f, 11f, 16f, 2.5f), rect(16f, 9f, 5.5f, 9f, 1.6f), "M7 16.5h2")
    val Settings = icon("settings", "M4 7h9M17 7h3M4 17h3M11 17h9", circle(15f, 7f, 2f), circle(9f, 17f, 2f))
    val Mic = icon("mic", "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM5.5 11a6.5 6.5 0 0 0 13 0M12 17.5V21")
    val Pendant = icon("pendant", "M7 2.5c0 3.4 2.2 6 5 6s5-2.6 5-6", rect(7f, 8.5f, 10f, 12f, 3f), "M10 13h4M10 16.2h2.5")
    val Globe = icon("globe", circle(12f, 12f, 8.5f), "M3.5 12h17M12 3.5c2.3 2.4 3.4 5.2 3.4 8.5s-1.1 6.1-3.4 8.5c-2.3-2.4-3.4-5.2-3.4-8.5s1.1-6.1 3.4-8.5z")
    val Alert = icon("alert", "M10.3 4.3 2.9 17.2A2 2 0 0 0 4.6 20h14.8a2 2 0 0 0 1.7-2.8L13.7 4.3a2 2 0 0 0-3.4 0zM12 9.5v4M12 16.8v.01")
    val Keyboard = icon("keyboard", rect(2.5f, 6f, 19f, 12f, 3f), "M6.5 10h.01M10 10h.01M14 10h.01M17.5 10h.01M8 14.2h8")
    val Pause = icon("pause", rect(6.5f, 5f, 4f, 14f, 1.5f), rect(13.5f, 5f, 4f, 14f, 1.5f), filled = true)
    val Play = icon("play", "M8 5.2v13.6a1 1 0 0 0 1.5.9l10.6-6.8a1 1 0 0 0 0-1.7L9.5 4.3A1 1 0 0 0 8 5.2z", filled = true)
    val Plus = icon("plus", "M12 5v14M5 12h14")
    val Check = icon("check", "m5 12.5 4.5 4.5L19 7.5")
    val Chevron = icon("chevron", "m9.5 6 6 6-6 6")
    val Back = icon("back", "M19 12H5M11 6l-6 6 6 6")
    val Close = icon("close", "M6 6l12 12M18 6 6 18")
    val Info = icon("info", circle(12f, 12f, 8.5f), "M12 11v5M12 8h.01")
    val Download = icon("download", "M12 4v11M7 10.5l5 5 5-5M5 19.5h14")
    val History = icon("history", "M4.5 12a7.5 7.5 0 1 0 2.2-5.3M4.5 4.5v4.2h4.2M12 8v4.5l3 1.8")
    val Watch = icon("watch", rect(6.5f, 6.5f, 11f, 11f, 3f), "m9 6.5.8-3.5h4.4l.8 3.5M9 17.5l.8 3.5h4.4l.8-3.5M12 9.8v2.4l1.6 1")
    val Vibrate = icon("vibrate", rect(7.5f, 4f, 9f, 16f, 2.5f), "M4 9v6M20 9v6M11 16.5h2")
    val Share = icon("share", circle(17.5f, 5.5f, 2.5f), circle(6.5f, 12f, 2.5f), circle(17.5f, 18.5f, 2.5f), "m8.7 10.8 6.6-4M8.7 13.2l6.6 4")
    val Refresh = icon("refresh", "M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4.2h-4.2")
    val User = icon("user", circle(12f, 8f, 4f), "M4.5 20.5c.8-3.8 3.8-6 7.5-6s6.7 2.2 7.5 6")
    val Clock = icon("clock", "M4 12a8 8 0 1 0 2.4-5.7M4 4.5V9h4.5M12 8v4.5l3 2")
    val Keypad = icon("keypad", rect(5.5f, 2.5f, 13f, 19f, 3f), "M9 8h.01M12 8h.01M15 8h.01M9 11.5h.01M12 11.5h.01M15 11.5h.01M9 15h.01M12 15h.01M15 15h.01")
    val Monocle = icon("monocle", circle(8f, 10f, 4.5f), "M12.5 10h2.5a3 3 0 0 1 3 3v8M16 21h4")
    val Bluetooth = icon("bluetooth", "m7 7.5 10 9-5 4.5v-18l5 4.5-10 9")
    val More = icon("more", "M6 12h.01M12 12h.01M18 12h.01")
    val Bug = icon(
        "bug",
        rect(7f, 7.5f, 10f, 12f, 5f),
        "M12 11v8.5M9.5 7.5a2.5 2.5 0 0 1 5 0M3.5 13h3.5M17 13h3.5M4.5 8.5 7 10M19.5 8.5 17 10M4.5 18.5 7 16.5M19.5 18.5 17 16.5",
    )
    val Stop = icon("stop", rect(6f, 6f, 12f, 12f, 3f), filled = true)

    // M04b: Call me, history and notification relay.
    val Ear = icon("ear", "M7 9.5a5 5 0 0 1 10 0c0 2.6-1.6 3.6-2.6 4.6-.8.8-1 1.6-1.2 2.6A3 3 0 0 1 10.3 19.5 3 3 0 0 1 8 18.4", "M10 9.8a2 2 0 0 1 4 0c0 1-.7 1.5-1.3 2")
    val Bell = icon("bell", "M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15zM10 20.5a2.2 2.2 0 0 0 4 0")
    val Trash = icon("trash", "M4.5 7h15M9.5 7V4.5h5V7M6.5 7l1 12.5a1.5 1.5 0 0 0 1.5 1.5h6a1.5 1.5 0 0 0 1.5-1.5l1-12.5M10 11v6M14 11v6")
    val Edit = icon("edit", "M4.5 19.5l1-4.5L15.8 4.7a2 2 0 0 1 2.8 0l.7.7a2 2 0 0 1 0 2.8L9 18.5z", "M13.5 7l3.5 3.5")
    val Search = icon("search", circle(10.5f, 10.5f, 6f), "m15 15 5 5")
    // M08: the sound dictionary's "not sure" try.
    val Question = icon("question", circle(12f, 12f, 8.5f), "M9.6 9.5a2.5 2.5 0 1 1 3.4 2.3c-.6.3-1 .9-1 1.6v.6M12 16.8v.01")
    /** The trainer's reached-sound map (m09 mockup grid button). */
    val Grid = icon("grid", rect(4f, 4f, 7f, 7f, 2f), rect(13f, 4f, 7f, 7f, 2f), rect(4f, 13f, 7f, 7f, 2f), rect(13f, 13f, 7f, 7f, 2f))
    val Lock = icon("lock",rect(5f, 10.5f, 14f, 10f, 2.5f), "M8 10.5V8a4 4 0 0 1 8 0v2.5M12 14.5v2")

    // M11: Settings (round2 mockup symbols i-save, i-shield, i-external, i-voices, i-code, i-data).
    /** Out of the app into a file (Data copy: Save a copy, M13a-4), so it differs from Load. */
    val Export = icon("export", "M12 15v-11M7.5 8.5 12 4l4.5 4.5M4.5 15.5v2a3 3 0 0 0 3 3h9a3 3 0 0 0 3-3v-2")
    val Save = icon("save", "M12 3.5v11M7.5 10l4.5 4.5 4.5-4.5M4.5 15.5v2a3 3 0 0 0 3 3h9a3 3 0 0 0 3-3v-2")
    val Shield = icon("shield", "M12 3 4.5 6v5.5c0 4.6 3.2 8.1 7.5 9.5 4.3-1.4 7.5-4.9 7.5-9.5V6z", "m9 12 2.2 2.2L15.5 10")
    val External = icon("external", "M14 4.5h5.5V10M19.5 4.5 11 13M17 14v3.5a2 2 0 0 1-2 2H6.5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2H10")
    val Voices = icon("voices", circle(9f, 8.5f, 3.5f), "M2.5 19.5c.7-3.3 3.2-5.2 6.5-5.2s5.8 1.9 6.5 5.2M15.5 5.2a3.5 3.5 0 0 1 0 6.6M17.5 14.6c2 .7 3.4 2.4 4 4.9")
    val Code = icon("code", "m8.5 7-5 5 5 5M15.5 7l5 5-5 5M13.5 4.5l-3 15")
    val Data = icon("data", "M4.5 6a7.5 2.8 0 1 0 15 0a7.5 2.8 0 1 0 -15 0z", "M4.5 6v12c0 1.5 3.4 2.8 7.5 2.8s7.5-1.3 7.5-2.8V6M4.5 12c0 1.5 3.4 2.8 7.5 2.8s7.5-1.3 7.5-2.8")
}
