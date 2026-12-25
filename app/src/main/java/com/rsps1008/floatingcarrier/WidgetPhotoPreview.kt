package com.rsps1008.floatingcarrier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

internal class WidgetPhotoPreview(context: Context, attrs: AttributeSet) : View(context, attrs) {
    enum class Mode { PHOTO, CARRIER, DISPLAY, TAP }
    var mode = Mode.DISPLAY
    var photo: WidgetPhoto? = null
    var image: Bitmap? = null
    var placement = CarrierPlacement()
    var number: String? = null
    var showNumber = true
    var shortcut: Drawable? = null
    var changePhoto: (WidgetPhoto) -> Unit = {}
    var changePlacement: (CarrierPlacement) -> Unit = {}
    var tap: (Int) -> Unit = {}

    private var columns = 6
    private var rows = 4
    private var card = Rect()
    private val icon = Rect()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val clipping = Path()
    private val barcodeRect = RectF()
    private var barcode: Bitmap? = null
    private var barcodeKey: String? = null
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var dragStart = CarrierPlacement()
    private var dragCard = Rect()
    private var dragPhoto: WidgetPhoto? = null
    private var handle = 0
    private var pinched = false
    private val density get() = resources.displayMetrics.density

    private val scaler = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            val current = photo ?: return false
            pinched = true
            changePhoto(current.copy(zoom = (current.zoom * detector.scaleFactor).coerceIn(1f, 3f)))
            return true
        }
    })

    fun dimensions(columns: Int, rows: Int) {
        if (this.columns == columns && this.rows == rows) return
        this.columns = columns
        this.rows = rows
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = (width * rows.toFloat() / columns).roundToInt()
            .coerceIn(dp(64), dp(276))
        setMeasuredDimension(width, height)
    }

    private fun dp(value: Int) = (value * density).roundToInt()

    fun carrierRect(value: CarrierPlacement = placement) =
        WidgetPhotoLayout.card(width, height, value, showNumber, shortcut != null, density)

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width == 0 || height == 0) return
        val outer = RectF(0f, 0f, width.toFloat(), height.toFloat())
        clipping.reset()
        clipping.addRoundRect(outer, dp(16).toFloat(), dp(16).toFloat(), Path.Direction.CW)
        canvas.save()
        canvas.clipPath(clipping)
        val picture = image
        val current = photo
        canvas.drawColor(Color.WHITE)
        if (picture != null && current != null) {
            canvas.drawBitmap(picture, null,
                WidgetPhotoImages.destination(picture, outer.width(), outer.height(), current), paint)
        }
        card = if (picture != null) carrierRect() else Rect(0, 0, width, height)
        paint.color = Color.WHITE
        val rect = RectF(card)
        canvas.drawRoundRect(rect, dp(12).toFloat(), dp(12).toFloat(), paint)
        drawCarrier(canvas)
        if (mode == Mode.CARRIER && picture != null) {
            paint.color = context.getColor(R.color.brand_primary)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            canvas.drawRoundRect(rect, dp(12).toFloat(), dp(12).toFloat(), paint)
            paint.style = Paint.Style.FILL
            for (x in listOf(rect.left, rect.right)) {
                canvas.drawRoundRect(x - dp(3), rect.centerY() - dp(8),
                    x + dp(3), rect.centerY() + dp(8), dp(3).toFloat(), dp(3).toFloat(), paint)
            }
            for (y in listOf(rect.top, rect.bottom)) {
                canvas.drawRoundRect(rect.centerX() - dp(8), y - dp(3),
                    rect.centerX() + dp(8), y + dp(3), dp(3).toFloat(), dp(3).toFloat(), paint)
            }
        }
        canvas.restore()
    }

    private fun drawCarrier(canvas: Canvas) {
        val drawable = shortcut
        val padding = dp(8)
        val side = if (drawable == null) 0 else minOf(dp(40), (card.height() - 2 * padding).coerceAtLeast(1))
        icon.set(card.left + padding, card.centerY() - side / 2,
            card.left + padding + side, card.centerY() - side / 2 + side)
        if (drawable != null) {
            drawable.bounds = icon
            drawable.draw(canvas)
        }
        val content = number
        if (content.isNullOrBlank()) {
            paint.color = context.getColor(R.color.error_text)
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = dp(14).toFloat()
            canvas.drawText(context.getString(R.string.carrier_not_configured_hint), card.centerX().toFloat(),
                card.centerY() - (paint.ascent() + paint.descent()) / 2, paint)
            return
        }
        if (barcodeKey != content) {
            barcode?.recycle()
            barcode = CarrierBarcodeGenerator.generate(content, 520, 30, quietModules = 10)
            barcodeKey = content
        }
        val textSize = dp(12).toFloat()
        val left = card.left + padding + side
        val bottom = card.bottom - padding
        barcodeRect.set(left.toFloat(), (card.top + padding).toFloat(), (card.right - padding).toFloat(),
            bottom - if (showNumber) textSize + dp(2) else 0f)
        barcode?.let { if (barcodeRect.height() > 0) canvas.drawBitmap(it, null, barcodeRect, paint) }
        if (showNumber) {
            paint.color = context.getColor(R.color.text_primary)
            paint.textSize = textSize
            paint.typeface = Typeface.DEFAULT
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(content, barcodeRect.centerX(), bottom - paint.descent(), paint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (mode == Mode.DISPLAY) return false
        if (mode == Mode.PHOTO) scaler.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragStartX = event.x
                dragStartY = event.y
                pinched = false
                if (mode == Mode.TAP) return true
                dragStart = placement
                dragCard = Rect(card)
                dragPhoto = photo
                handle = 0
                if (mode == Mode.CARRIER) {
                    val withinHeight = event.y in card.top.toFloat()..card.bottom.toFloat()
                    val withinWidth = event.x in card.left.toFloat()..card.right.toFloat()
                    val hit = dp(14).toFloat()
                    val candidates = buildList {
                        if (withinHeight && abs(event.x - card.left) < hit) add(-1 to abs(event.x - card.left))
                        if (withinHeight && abs(event.x - card.right) < hit) add(1 to abs(event.x - card.right))
                        if (withinWidth && abs(event.y - card.top) < hit) add(-2 to abs(event.y - card.top))
                        if (withinWidth && abs(event.y - card.bottom) < hit) add(2 to abs(event.y - card.bottom))
                    }
                    handle = candidates.minByOrNull { it.second }?.first ?: 0
                    if (handle == 0 && !card.contains(event.x.toInt(), event.y.toInt())) return false
                }
                parent.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - dragStartX
                val dy = event.y - dragStartY
                if (mode == Mode.PHOTO && !pinched && event.pointerCount == 1) {
                    val initial = dragPhoto ?: return true
                    val bitmap = image ?: return true
                    val destination = WidgetPhotoImages.destination(bitmap, width.toFloat(), height.toFloat(),
                        initial)
                    val photoWidth = destination.width()
                    val photoHeight = destination.height()
                    changePhoto(initial.copy(
                        x = if (photoWidth - width > 1)
                            fraction((width / 2f - destination.left - dx * PHOTO_PAN_GAIN) / photoWidth)
                        else initial.x,
                        y = if (photoHeight - height > 1)
                            fraction((height / 2f - destination.top - dy * PHOTO_PAN_GAIN) / photoHeight)
                        else initial.y))
                }
                if (mode == Mode.CARRIER) moveCarrier(dx, dy)
            }
            MotionEvent.ACTION_UP -> {
                parent.requestDisallowInterceptTouchEvent(false)
                if (mode == Mode.TAP && abs(event.x - dragStartX) < dp(12) &&
                    abs(event.y - dragStartY) < dp(12)) {
                    performClick()
                    tap(when {
                        shortcut != null && icon.contains(event.x.toInt(), event.y.toInt()) -> 2
                        card.contains(event.x.toInt(), event.y.toInt()) -> 1
                        else -> 0
                    })
                }
            }
            MotionEvent.ACTION_CANCEL -> parent.requestDisallowInterceptTouchEvent(false)
        }
        return true
    }

    private fun moveCarrier(dx: Float, dy: Float) {
        val inset = dp(4)
        if (handle == -1 || handle == 1) {
            val newWidth = fraction((dragCard.width() + dx * handle) / width)
            val resized = dragStart.copy(width = newWidth)
            val rect = carrierRect(resized)
            val room = width - 2 * inset - rect.width()
            val left = if (handle > 0) dragCard.left else dragCard.right - rect.width()
            changePlacement(resized.copy(x = if (room > 0) fraction((left - inset).toFloat() / room)
                else dragStart.x))
            return
        }
        if (handle == -2 || handle == 2) {
            val sign = if (handle > 0) 1 else -1
            val newHeight = fraction((dragCard.height() + dy * sign) / height)
            val resized = dragStart.copy(height = newHeight)
            val rect = carrierRect(resized)
            val room = height - 2 * inset - rect.height()
            val top = if (sign > 0) dragCard.top else dragCard.bottom - rect.height()
            changePlacement(resized.copy(y = if (room > 0) fraction((top - inset).toFloat() / room)
                else dragStart.y))
            return
        }
        val rangeX = width - 2 * inset - dragCard.width()
        val rangeY = height - 2 * inset - dragCard.height()
        changePlacement(dragStart.copy(
            x = if (rangeX > 0) fraction(dragStart.x + dx / rangeX) else dragStart.x,
            y = if (rangeY > 0) fraction(dragStart.y + dy / rangeY) else dragStart.y))
    }

    private fun fraction(value: Float) = value.coerceIn(0f, 1f)

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private companion object {
        const val PHOTO_PAN_GAIN = .45f
    }
}
