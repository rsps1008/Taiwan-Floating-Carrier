package com.rsps1008.floatingcarrier

import android.graphics.Rect
import kotlin.math.roundToInt

internal object WidgetPhotoLayout {
    fun card(width: Int, height: Int, placement: CarrierPlacement, number: Boolean, shortcut: Boolean,
             density: Float): Rect {
        val inset = (4 * density).roundToInt().coerceAtLeast(1)
        val availableWidth = (width - 2 * inset).coerceAtLeast(1)
        val availableHeight = (height - 2 * inset).coerceAtLeast(1)
        val minWidth = ((if (shortcut) 202 else 164) * density).roundToInt()
        val minHeight = ((if (number) 52 else 40) * density).roundToInt()
        val cardWidth = (width * placement.width).roundToInt()
            .coerceIn(minWidth.coerceAtMost(availableWidth), availableWidth)
        val cardHeight = (height * placement.height).roundToInt()
            .coerceIn(minHeight.coerceAtMost(availableHeight), availableHeight)
        val x = inset + ((availableWidth - cardWidth) * placement.x).roundToInt()
        val y = inset + ((availableHeight - cardHeight) * placement.y).roundToInt()
        return Rect(x, y, x + cardWidth, y + cardHeight)
    }
}
