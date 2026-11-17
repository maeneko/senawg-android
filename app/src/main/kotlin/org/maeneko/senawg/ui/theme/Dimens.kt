package org.maeneko.senawg.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The metrics taken from Chumpy (github.com/ChumpyXray/Chumpy, an M3 Expressive client), so the two apps
 * breathe the same way: 64dp pills on 48dp items, 48dp square tiles at 16dp corners, settings cards with
 * 2dp seams between their own grounds, and 16dp of air around every row.
 */
object SenDimens {
    /** The flat gap between two grounds of one card — no hairline of its own. */
    val seam = 2.dp

    /**
     * The air between two cards. MD3 lays everything on a 4dp grid, so the gap is 12dp: tighter than the 16dp a
     * row keeps, and a stack of cards reads as one column rather than a pile of boxes.
     */
    val cardGap = 12.dp

    /** The card's own rounding — M3's extraLarge, the corner the app's sheets and dialogs share. */
    val cardCorner = 28.dp

    /** The meeting corners inside a card (M3's extraSmall). */
    val seamCorner = 4.dp

    /** A row's air inside its card. */
    val rowPadding = 16.dp

    /** A row's air above and below its content: less than the sides', so a stack of rows reads as one list. */
    val rowVPad = 12.dp

    /** The least height of a row that carries only text and a small control. */
    val rowMin = 56.dp

    /** A square tile: theme, wallpaper, blur, units. */
    val tile = 48.dp

    /** The tile's own rounding. */
    val tileCorner = 16.dp

    /** The floating bar: the pill's height, its air from the screen edges, the gap to the round stop. */
    val barHeight = 64.dp
    val barVertical = 12.dp
    val barGap = 12.dp

    /** A stop inside the pill: the item's height and the gap between two of them. */
    val itemHeight = 48.dp
    val itemGap = 4.dp

    /** The glyph size everywhere. */
    val icon = 24.dp
}

/** MD3's breakpoint between a compact window (a phone) and a medium one (a foldable or tablet). */
private const val MEDIUM_SCREEN_WIDTH_DP = 600

/** The screens' side margin: MD3's compact 16dp, and 24dp once the window is a medium one. */
@Composable
fun screenMargin(): Dp = if (LocalConfiguration.current.screenWidthDp < MEDIUM_SCREEN_WIDTH_DP) 16.dp else 24.dp
