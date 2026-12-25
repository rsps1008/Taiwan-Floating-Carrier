package com.rsps1008.floatingcarrier

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

class WidgetPhotoRotation(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        if (WidgetPhotoStore.advance(applicationContext, automatic = true)) {
            CarrierWidgetProvider.refreshNow(applicationContext)
        }
        return Result.success()
    }

    companion object {
        private const val WORK = "carrier_widget_photo_rotation"

        internal fun sync(context: Context, resetClock: Boolean = false) {
            val settings = WidgetPhotoStore.settings(context)
            val ids = AppWidgetManager.getInstance(context).getAppWidgetIds(
                ComponentName(context, CarrierWidgetProvider::class.java))
            val workManager = WorkManager.getInstance(context)
            if (ids.isEmpty() || !settings.rotating ||
                settings.photos.count { WidgetPhotoImages.exists(context, it.id) } < 2) {
                workManager.cancelUniqueWork(WORK)
                return
            }
            workManager.enqueueUniquePeriodicWork(WORK,
                if (resetClock) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
                else ExistingPeriodicWorkPolicy.UPDATE,
                request(settings.minutes))
        }

        internal fun request(minutes: Long): PeriodicWorkRequest =
            PeriodicWorkRequest.Builder(WidgetPhotoRotation::class.java, minutes, TimeUnit.MINUTES)
                .setInitialDelay(minutes, TimeUnit.MINUTES).build()
    }
}
