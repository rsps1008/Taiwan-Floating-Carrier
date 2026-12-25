package com.rsps1008.floatingcarrier

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

class WidgetPhotoRotationTest {
    @Test
    fun scheduledWorkerRotatesAndSkipsMissingPhotos() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val provider = ComponentName(context, CarrierWidgetProvider::class.java)
        // The worker updates every bound widget. Isolate this test from any desktop in use.
        assumeTrue(AppWidgetManager.getInstance(context).getAppWidgetIds(provider).isEmpty())
        val original = WidgetPhotoStore.settings(context)
        val current = WidgetPhotoStore.current(context)
        val first = WidgetPhoto(UUID.randomUUID().toString())
        val missing = WidgetPhoto(UUID.randomUUID().toString())
        val third = WidgetPhoto(UUID.randomUUID().toString())
        val photos = listOf(first, missing, third)
        val directory = File(context.noBackupFilesDir, "widget-photos").apply { mkdirs() }
        WorkManagerTestInitHelper.initializeTestWorkManager(context,
            Configuration.Builder().setExecutor(SynchronousExecutor()).build())
        val manager = WorkManager.getInstance(context)
        try {
            for (photo in listOf(first, third)) {
                val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.BLUE)
                File(directory, "${photo.id}.jpg").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)
                }
                bitmap.recycle()
            }
            val slideshow = WidgetPhotoSettings(enabled = true, photos = photos, minutes = 15)
            WidgetPhotoStore.save(context, slideshow, first.id)
            val work = WidgetPhotoRotation.request(slideshow.minutes)
            manager.enqueue(work).result.get(8, TimeUnit.SECONDS)
            assertEquals(first.id, WidgetPhotoStore.current(context))
            val driver = checkNotNull(WorkManagerTestInitHelper.getTestDriver(context))
            driver.setInitialDelayMet(work.id)
            val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (WidgetPhotoStore.current(context) != third.id && System.nanoTime() < until) {
                Thread.sleep(20)
            }
            assertEquals(third.id, WidgetPhotoStore.current(context))

            WidgetPhotoStore.save(context, slideshow.copy(slideshow = false), third.id)
            driver.setPeriodDelayMet(work.id)
            assertEquals(third.id, WidgetPhotoStore.current(context))
        } finally {
            manager.cancelAllWork().result.get(8, TimeUnit.SECONDS)
            WidgetPhotoStore.save(context, original, current)
            photos.forEach { WidgetPhotoImages.delete(context, it.id) }
        }
    }
}
