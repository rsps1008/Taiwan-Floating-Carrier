package com.rsps1008.floatingcarrier

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal object WidgetPhotoRemoteViews {
    fun build(
        context: Context,
        options: Bundle,
        image: Bitmap,
        photo: WidgetPhoto,
        placement: CarrierPlacement,
        number: Boolean,
        shortcut: Boolean,
        backgroundTap: PendingIntent?,
        bindCarrier: (RemoteViews, Int, Int) -> Unit
    ): RemoteViews {
        val density = context.resources.displayMetrics.density
        // PC launchers can report sizes for a logical grid and scale the actual host view.
        val scaledHost = context.packageManager.hasSystemFeature("android.hardware.type.pc")
        val hostScale = if (scaledHost) 2.8f else 1f
        val baseWidth = (160 * density).roundToInt()
        val baseHeight = (40 * density).roundToInt()
        fun layout(widthDp: Float, heightDp: Float, count: Int): RemoteViews {
            val width = (widthDp.coerceIn(1f, 2048f) * density * hostScale).roundToInt().coerceAtLeast(1)
            val height = (heightDp.coerceIn(1f, 2048f) * density * hostScale).roundToInt().coerceAtLeast(1)
            val rect = WidgetPhotoLayout.card(width, height, placement, number, shortcut, density)
            val budget = 240_000.0 / count
            val scale = minOf(1.0, sqrt(budget / (width.toDouble() * height)))
            val bitmap = WidgetPhotoImages.crop(image, (width * scale).roundToInt().coerceAtLeast(1),
                (height * scale).roundToInt().coerceAtLeast(1), photo)
            return RemoteViews(context.packageName, R.layout.widget_carrier_photo).apply {
                setImageViewBitmap(R.id.widget_photo_background, bitmap)
                setContentDescription(R.id.widget_photo_background,
                    if (backgroundTap != null) context.getText(R.string.widget_photo_bg_description) else null)
                setOnClickPendingIntent(R.id.widget_photo_background, backgroundTap)
                val row = RemoteViews(context.packageName, R.layout.widget_photo_weighted_row)
                val carrier = RemoteViews(context.packageName, R.layout.widget_photo_weighted_carrier)
                bindCarrier(carrier, rect.width(), rect.height())
                // Give the bars room even when the system uses large text on a one-row widget.
                carrier.setTextViewTextSize(R.id.widget_barcode_text, TypedValue.COMPLEX_UNIT_DIP,
                    (12f * context.resources.configuration.fontScale).coerceAtMost(14f))
                val elasticWidth = (rect.width() - baseWidth).coerceAtLeast(1)
                val elasticHeight = (rect.height() - baseHeight).coerceAtLeast(1)
                row.spaces(context, R.id.widget_photo_row, rect.left, elasticWidth)
                row.addView(R.id.widget_photo_row, carrier)
                row.spaces(context, R.id.widget_photo_row, width - rect.right, elasticWidth)
                removeAllViews(R.id.widget_photo_position)
                spaces(context, R.id.widget_photo_position, rect.top, elasticHeight)
                addView(R.id.widget_photo_position, row)
                spaces(context, R.id.widget_photo_position, height - rect.bottom, elasticHeight)
            }
        }

        if (Build.VERSION.SDK_INT >= 31) {
            @Suppress("DEPRECATION")
            val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct()
            if (sizes.size in 1..8) {
                return RemoteViews(sizes.associateWith { layout(it.width, it.height, sizes.size) })
            }
        }

        val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH).positiveOr(180)
        val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT).positiveOr(72)
        val maxWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).positiveOr(minWidth)
        val maxHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT).positiveOr(minHeight)
        val portrait = layout(minWidth.toFloat(), maxHeight.toFloat(), 2)
        if (minWidth == maxWidth && minHeight == maxHeight) return portrait
        return RemoteViews(layout(maxWidth.toFloat(), minHeight.toFloat(), 2), portrait)
    }

    private fun Int.positiveOr(default: Int) = if (this > 0) this else default

    private val spacers = intArrayOf(
        R.layout.widget_photo_space_0, R.layout.widget_photo_space_1, R.layout.widget_photo_space_2,
        R.layout.widget_photo_space_3, R.layout.widget_photo_space_4, R.layout.widget_photo_space_5,
        R.layout.widget_photo_space_6, R.layout.widget_photo_space_7, R.layout.widget_photo_space_8,
        R.layout.widget_photo_space_9
    )

    // Weighted spacers preserve the same proportions when the host scales the view.
    private fun RemoteViews.spaces(context: Context, parentId: Int, pixels: Int, carrierPixels: Int) {
        val weight = (100f * pixels / carrierPixels).roundToInt().coerceIn(0, 1023)
        for (bit in spacers.indices) {
            if ((weight and (1 shl bit)) != 0) addView(parentId, RemoteViews(context.packageName, spacers[bit]))
        }
    }
}
