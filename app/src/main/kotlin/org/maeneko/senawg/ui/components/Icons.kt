package org.maeneko.senawg.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter

/** The desktop's own line icons: the very path strings of Icon.tsx, 24-px grid, stroke 1.75, round caps. */
enum class SenIcon(val path: String) {
    Plus("M12 5v14M5 12h14"),
    Close("M6 6l12 12M18 6L6 18"),
    Copy("M9 9h10v10H9zM5 15V5h10"),
    Paste("M9 5H7a1.5 1.5 0 0 0-1.5 1.5v12A1.5 1.5 0 0 0 7 20h10a1.5 1.5 0 0 0 1.5-1.5v-12A1.5 1.5 0 0 0 17 5h-2M9 4h6v3H9z"),
    Trash("M5 7h14M10 7V5h4v2M7 7l1 12h8l1-12M10 11v5M14 11v5"),
    Down("M12 5v14M6 13l6 6 6-6"),
    Up("M12 19V5M6 11l6-6 6 6"),
    Pause("M9 6v12M15 6v12"),
    Play("M8 5.5v13l10.5-6.5z"),
    Shield("M12 3l7 3v5c0 4.5-3 8-7 10-4-2-7-5.5-7-10V6z"),
    Tunnel("M4 18V11a8 8 0 0 1 16 0v7M9 18v-6a3 3 0 0 1 6 0v6"),
    Logs("M5 6h14M5 10.5h14M5 15h9M5 19.5h6"),
    Check("M5 12.5l4.5 4.5L19 7.5"),
    Chevron("M6 15l6-6 6 6"),
    Pulse("M3 12h3.5l2.5-6.5 4 13 2.5-6.5H21"),
    Key("M4.5 15.5a3.5 3.5 0 1 0 7 0 3.5 3.5 0 1 0-7 0M10.5 13l8.5-8.5M16 7.5l2.5 2.5"),
    Settings("M4 7h9M17 7h3M15 5v4M4 17h3M11 17h9M9 15v4"),
    User("M8.5 8a3.5 3.5 0 1 0 7 0 3.5 3.5 0 1 0-7 0M5 20a7 7 0 0 1 14 0"),
    Info("M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 11v5M12 7.75v.5"),
    Alert("M10.3 4.9a2 2 0 0 1 3.4 0l7 12.1a2 2 0 0 1-1.7 3H5a2 2 0 0 1-1.7-3zM12 9.5v4M12 16.75v.5"),
    Refresh("M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4h-4"),
    Qr("M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2v2h-2zM18 14h2M14 18h2M18 18h2v2"),
    File("M7 3h7l4 4v14H7zM14 3v4h4"),
    Minus("M5 12h14"),
    Card("M5 5.5h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM3 10h18M7 15h3"),
    Logout("M13 4.5H6.5a1.5 1.5 0 0 0-1.5 1.5v12a1.5 1.5 0 0 0 1.5 1.5H13M10 12h10M16.5 8.5L20 12l-3.5 3.5"),
    Forward("M9.5 6l6 6-6 6"),
    Back("M14.5 6l-6 6 6 6"),
    Ticket("M4 6.5h16v3.5a2 2 0 0 0 0 4v3.5H4V14a2 2 0 0 0 0-4zM14.5 6.5v2M14.5 11v2M14.5 15.5v2"),
}

private val cache = HashMap<SenIcon, ImageVector>()

/** Parsed once per icon; the colour is applied by the caller's tint, so the vector itself is black. */
fun SenIcon.vector(): ImageVector = cache.getOrPut(this) {
    ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
        addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }.build()
}

@Composable
fun SenIconImage(icon: SenIcon, modifier: Modifier = Modifier, size: Dp = 20.dp, tint: Color = LocalContentColor.current) {
    val vector = remember(icon) { icon.vector() }
    Image(vector, contentDescription = null, modifier = modifier.size(size), colorFilter = ColorFilter.tint(tint))
}
