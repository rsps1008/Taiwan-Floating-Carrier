package com.rsps1008.floatingcarrier

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix

object CarrierBarcodeGenerator {

    fun generate(content: String, width: Int, height: Int, quietModules: Int = 0): Bitmap? {
        if (content.isBlank() || width <= 0 || height <= 0) return null

        return try {
            val bitMatrix: BitMatrix = MultiFormatWriter().encode(content, BarcodeFormat.CODE_39, width, height)
            val bitMatrixWidth = bitMatrix.width

            var startX = 0
            var endX = bitMatrixWidth - 1

            for (x in 0 until bitMatrixWidth) {
                var isBlack = false
                for (y in 0 until height) {
                    if (bitMatrix.get(x, y)) {
                        startX = x
                        isBlack = true
                        break
                    }
                }
                if (isBlack) break
            }

            for (x in bitMatrixWidth - 1 downTo 0) {
                var isBlack = false
                for (y in 0 until height) {
                    if (bitMatrix.get(x, y)) {
                        endX = x
                        isBlack = true
                        break
                    }
                }
                if (isBlack) break
            }

            val croppedWidth = endX - startX + 1
            var narrowest = croppedWidth
            var runStart = startX
            for (x in startX + 1..endX) {
                if (bitMatrix.get(x, 0) != bitMatrix.get(x - 1, 0)) {
                    narrowest = minOf(narrowest, x - runStart)
                    runStart = x
                }
            }
            val whiteBorderWidth = maxOf((croppedWidth * 0.03).toInt(), 4,
                quietModules * minOf(narrowest, endX - runStart + 1))
            val finalWidth = croppedWidth + whiteBorderWidth * 2

            val bitmap = Bitmap.createBitmap(finalWidth, height, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.WHITE)

            val row = IntArray(finalWidth) { Color.WHITE }
            for (x in 0 until croppedWidth) {
                if (bitMatrix.get(x + startX, 0)) row[x + whiteBorderWidth] = Color.BLACK
            }
            for (y in 0 until height) bitmap.setPixels(row, 0, finalWidth, 0, y, finalWidth, 1)
            bitmap
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
