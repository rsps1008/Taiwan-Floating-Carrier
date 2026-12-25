package com.rsps1008.floatingcarrier

import android.appwidget.AppWidgetManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.oned.Code39Reader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class WidgetPhotoRenderTest {
    @Test
    fun responsiveLayoutsKeepBarcodeVisibleAndDecodableWithShortcut() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val target = instrumentation.targetContext
        val context = target.createConfigurationContext(
            Configuration(target.resources.configuration).apply { fontScale = 2f })
        val density = context.resources.displayMetrics.density
        instrumentation.runOnMainSync {
            for (rows in 1..4) for (columns in 4..6) {
                val widthDp = columns * 65f
                val heightDp = if (rows == 1) 40f else rows * 53f
                val width = (widthDp * density).roundToInt()
                val height = (heightDp * density).roundToInt()
                for (explicitSizes in listOf(true, false)) {
                    val options = Bundle().apply {
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, widthDp.toInt())
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, widthDp.toInt())
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, heightDp.toInt())
                        putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, heightDp.toInt())
                        if (explicitSizes) {
                            putParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES,
                                arrayListOf(SizeF(widthDp, heightDp)))
                        }
                    }
                    val image = Bitmap.createBitmap(80, 56, Bitmap.Config.ARGB_8888)
                        .apply { eraseColor(Color.BLUE) }
                    val placement = CarrierPlacement(.45f, .2f, .85f, .2f)
                    val views = WidgetPhotoRemoteViews.build(context, options, image,
                        WidgetPhoto("photo"), placement, number = true, shortcut = true,
                        backgroundTap = null) { remote, availableWidth, _ ->
                        remote.setImageViewBitmap(R.id.widget_barcode_image,
                            CarrierBarcodeGenerator.generate("/ABC1234", availableWidth, 24, 10))
                        remote.setViewVisibility(R.id.widget_target_app_icon, View.VISIBLE)
                        remote.setViewVisibility(R.id.widget_empty_hint, View.GONE)
                        remote.setViewVisibility(R.id.widget_barcode_text, View.VISIBLE)
                        remote.setTextViewText(R.id.widget_barcode_text, "/ABC1234")
                    }
                    val host = FrameLayout(context)
                    host.addView(views.apply(context, host))
                    host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
                    host.layout(0, 0, width, height)
                    val card = host.findViewById<View>(R.id.widget_root)
                    val barcode = host.findViewById<ImageView>(R.id.widget_barcode_image)
                    assertTrue("${columns}×$rows card width", card.width in 1 until width)
                    assertTrue("${columns}×$rows card height", card.height in 1..height)
                    assertTrue("${columns}×$rows barcode height", barcode.height > 0)
                    val bitmap = Bitmap.createBitmap(barcode.width, barcode.height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    barcode.draw(Canvas(bitmap))
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
                    assertEquals("${columns}×$rows", "/ABC1234",
                        Code39Reader().decode(BinaryBitmap(HybridBinarizer(source))).text)
                    bitmap.recycle()
                    image.recycle()
                }
            }
        }
    }

    @Test
    fun serializedSettingsKeepOrderAndPerPhotoPlacement() {
        val override = CarrierPlacement(.8f, .4f, 0f, 1f)
        val first = WidgetPhoto("3cefd769-2e46-44ff-b5e6-d2587e0e04a7")
        val second = WidgetPhoto("ad1bcd4b-3294-4b89-be4d-199c420a0da7", 1.4f, .8f, .1f, override)
        val settings = WidgetPhotoSettings(enabled = true, photos = listOf(second, first),
            minutes = 15, tap = PhotoTap.APP, targetPackage = "demo.app")
        assertEquals(settings, WidgetPhotoSettings.read(settings.json().toString()))
        assertTrue(WidgetPhotoSettings.read(null).photos.isEmpty())
    }

    @Test
    fun cropCentersTheSamePhotoPointForDifferentAspectRatios() {
        val bitmap = Bitmap.createBitmap(900, 600, Bitmap.Config.RGB_565)
        try {
            val photo = WidgetPhoto("photo", zoom = 2f, x = .6f, y = .7f)
            for (height in listOf(70f, 260f)) {
                val rect = WidgetPhotoImages.destination(bitmap, 390f, height, photo)
                assertEquals(195f, rect.left + .6f * rect.width(), .01f)
                assertEquals(height / 2, rect.top + .7f * rect.height(), .01f)
                assertTrue(rect.left <= 0 && rect.top <= 0 && rect.right >= 390 && rect.bottom >= height)
            }
        } finally {
            bitmap.recycle()
        }
    }
}
