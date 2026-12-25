package com.rsps1008.floatingcarrier

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

internal object WidgetPhotoImages {
    private const val MAX_SIDE = 1440

    private fun file(context: Context, id: String) =
        File(File(context.noBackupFilesDir, "widget-photos"), "$id.jpg")

    fun exists(context: Context, id: String) = file(context, id).isFile
    fun delete(context: Context, id: String) = file(context, id).delete()

    fun load(context: Context, id: String): Bitmap? = BitmapFactory.decodeFile(file(context, id).path)

    fun thumbnail(context: Context, id: String): Bitmap? {
        val path = file(context, id).path
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, options)
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > 240) {
            options.inSampleSize *= 2
        }
        return BitmapFactory.decodeFile(path, options)
    }

    fun import(context: Context, uri: Uri): WidgetPhoto? {
        val id = UUID.randomUUID().toString()
        val destination = file(context, id)
        return runCatching {
            val image = if (Build.VERSION.SDK_INT >= 28) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                    val scale = minOf(1f, MAX_SIDE.toFloat() / max(info.size.width, info.size.height))
                    decoder.setTargetSize((info.size.width * scale).roundToInt().coerceAtLeast(1),
                        (info.size.height * scale).roundToInt().coerceAtLeast(1))
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                decodeLegacy(context, uri)
            } ?: return null
            destination.parentFile?.mkdirs()
            try {
                destination.outputStream().use { check(image.compress(Bitmap.CompressFormat.JPEG, 91, it)) }
            } finally {
                image.recycle()
            }
            WidgetPhoto(id)
        }.getOrElse {
            destination.delete()
            null
        }
    }

    private fun decodeLegacy(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        options.inJustDecodeBounds = false
        options.inSampleSize = 1
        while (max(options.outWidth, options.outHeight) / options.inSampleSize > MAX_SIDE * 2) {
            options.inSampleSize *= 2
        }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: return null
        val orientation = runCatching {
            resolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            }
        }.getOrNull()
        val matrix = Matrix()
        when (orientation) {
            2 -> matrix.setScale(-1f, 1f)
            3 -> matrix.setRotate(180f)
            4 -> matrix.setScale(1f, -1f)
            5 -> { matrix.setRotate(90f); matrix.postScale(-1f, 1f) }
            6 -> matrix.setRotate(90f)
            7 -> { matrix.setRotate(-90f); matrix.postScale(-1f, 1f) }
            8 -> matrix.setRotate(-90f)
        }
        val scale = minOf(1f, MAX_SIDE.toFloat() / max(bitmap.width, bitmap.height))
        matrix.postScale(scale, scale)
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { if (it !== bitmap) bitmap.recycle() }
    }

    fun destination(image: Bitmap, width: Float, height: Float, photo: WidgetPhoto): RectF {
        val scale = max(width / image.width, height / image.height) * photo.zoom
        val scaledWidth = image.width * scale
        val scaledHeight = image.height * scale
        val left = (width / 2 - scaledWidth * photo.x).coerceIn((width - scaledWidth).coerceAtMost(0f), 0f)
        val top = (height / 2 - scaledHeight * photo.y).coerceIn((height - scaledHeight).coerceAtMost(0f), 0f)
        return RectF(left, top, left + scaledWidth, top + scaledHeight)
    }

    fun crop(image: Bitmap, width: Int, height: Int, photo: WidgetPhoto): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565).also {
            Canvas(it).apply {
                drawColor(Color.WHITE)
                drawBitmap(image, null, destination(image, width.toFloat(), height.toFloat(), photo),
                    Paint(Paint.FILTER_BITMAP_FLAG))
            }
        }
}
