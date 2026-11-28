package dev.pixeldock.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ported from ZeroDock's DockLayout so the two products share one grid. */
object DockLayout {
    val unit = 8.dp
    val tight = 8.dp
    val gap = 16.dp
    val pad = 16.dp
    val margin = 24.dp
    val gutter = 24.dp

    val outerRadius = 32.dp
    val innerRadius = 16.dp

    val control = 48.dp
    val controlLarge = 56.dp
    val hitMin = 44.dp
}

/** Type sized for reading from a stand at ~60 cm. Nothing below 18 sp. */
object DockType {
    val caption = 18.sp
    val label = 18.sp
    val control = 20.sp
    val body = 22.sp
    val heading = 30.sp
    val title = 40.sp
    val numerals = 56.sp
    val display = 128.sp
}

/**
 * Music was inserted at index 3, so a saved page index from an older build points one page short.
 * Light used to be 3 and is now 4; anything before Gaming's neighbour is unchanged.
 */
fun migratePageIndex(stored: Int) = if (stored >= 3) stored + 1 else stored
