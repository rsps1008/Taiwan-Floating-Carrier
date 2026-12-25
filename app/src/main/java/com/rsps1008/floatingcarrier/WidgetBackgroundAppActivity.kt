package com.rsps1008.floatingcarrier

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Bundle

class WidgetBackgroundAppActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val target = intent.getStringExtra(EXTRA_PACKAGE)?.let(packageManager::getLaunchIntentForPackage)
        try {
            if (target != null) startActivity(target) else CarrierWidgetProvider.startFloating(this)
        } catch (_: ActivityNotFoundException) {
            CarrierWidgetProvider.startFloating(this)
        } catch (_: SecurityException) {
            CarrierWidgetProvider.startFloating(this)
        } finally {
            finish()
        }
    }

    companion object {
        private const val EXTRA_PACKAGE = "backgroundApp"

        internal fun pendingIntent(context: Context, packageName: String?): PendingIntent =
            PendingIntent.getActivity(context, 6, Intent(context, WidgetBackgroundAppActivity::class.java)
                .putExtra(EXTRA_PACKAGE, packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
