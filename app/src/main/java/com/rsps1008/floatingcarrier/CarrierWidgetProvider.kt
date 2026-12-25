package com.rsps1008.floatingcarrier

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class CarrierWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val ACTION_NEXT_PHOTO =
            "com.rsps1008.floatingcarrier.action.NEXT_WIDGET_PHOTO"
        private const val ACTION_SHOW_FLOATING_FROM_WIDGET =
            "com.rsps1008.floatingcarrier.action.SHOW_FLOATING_FROM_WIDGET"
        private val renders = Executors.newSingleThreadExecutor()

        fun updateAllWidgets(context: Context) {
            val app = context.applicationContext
            renders.execute { refreshNow(app) }
        }

        @Synchronized
        internal fun refreshNow(context: Context, onlyIds: IntArray? = null) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val componentName = ComponentName(context, CarrierWidgetProvider::class.java)
            val widgetIds = onlyIds ?: appWidgetManager.getAppWidgetIds(componentName)
            if (widgetIds.isEmpty()) return
            val settings = WidgetPhotoStore.settings(context)
            val selected = if (settings.visible) {
                WidgetPhotoStore.orderedPhotos(context, settings).firstNotNullOfOrNull { photo ->
                    WidgetPhotoImages.load(context, photo.id)?.let { photo to it }
                }
            } else null
            try {
                widgetIds.forEach { id ->
                    updateWidget(context, appWidgetManager, id, appWidgetManager.getAppWidgetOptions(id),
                        settings, selected)
                }
            } finally {
                selected?.second?.recycle()
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            options: Bundle,
            photoSettings: WidgetPhotoSettings,
            selected: Pair<WidgetPhoto, Bitmap>?
        ) {
            val sharedPref = context.getSharedPreferences(CarrierPrefs.PREF_FILE, Context.MODE_PRIVATE)
            val vehicleNumber = sharedPref.getString("vehicleNumber", null)
            val hasVehicleNumber = !vehicleNumber.isNullOrBlank()
            val showCarrierNumber = sharedPref.getBoolean(
                CarrierPrefs.KEY_WIDGET_SHOW_CARRIER_NUMBER,
                true
            )
            val showTargetAppIcon = sharedPref.getBoolean(
                CarrierPrefs.KEY_WIDGET_SHOW_TARGET_APP_ICON,
                false
            )
            val targetPackage = sharedPref.getString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, null)
            val targetIntent = targetPackage?.let { context.packageManager.getLaunchIntentForPackage(it) }
            val targetIcon = if (showTargetAppIcon && targetPackage != null && targetIntent != null) {
                runCatching { context.packageManager.getApplicationIcon(targetPackage) }
                    .getOrNull()
            } else {
                null
            }
            val pendingIntent = if (!hasVehicleNumber) {
                createOpenMainPendingIntent(context)
            } else {
                val clickAction = sharedPref.getString(
                    CarrierPrefs.KEY_WIDGET_CLICK_ACTION,
                    CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_FLOATING
                )
                when (clickAction) {
                    CarrierPrefs.VALUE_WIDGET_CLICK_COPY_CARRIER -> {
                        createCopyPendingIntent(context)
                    }
                    CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP -> {
                        if (targetIntent != null) {
                            targetIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            PendingIntent.getActivity(
                                context,
                                2,
                                targetIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                        } else {
                            createShowFloatingPendingIntent(context)
                        }
                    }
                    CarrierPrefs.VALUE_WIDGET_CLICK_NONE -> null
                    else -> {
                        createShowFloatingPendingIntent(context)
                    }
                }
            }

            val icon = targetIcon?.let(::drawableToBitmap)
            val shortcutTap = if (icon != null && targetIntent != null) {
                createOpenTargetAppPendingIntent(context, targetIntent)
            } else null
            val density = context.resources.displayMetrics.density

            fun bind(views: RemoteViews, width: Int, height: Int) {
                val barcode = vehicleNumber?.let {
                    // Code 39 columns are constant across rows. A short source is enough when
                    // scaled vertically and keeps responsive RemoteViews within their bitmap budget.
                    CarrierBarcodeGenerator.generate(it, width.coerceIn(180, 1100),
                        height.coerceIn(1, 40), quietModules = if (selected != null) 10 else 0)
                }
                barcode?.let { views.setImageViewBitmap(R.id.widget_barcode_image, it) }
                icon?.let { views.setImageViewBitmap(R.id.widget_target_app_icon, it) }
                views.setViewVisibility(R.id.widget_target_app_icon, visibility(icon != null))
                views.setViewVisibility(R.id.widget_barcode_image, visibility(barcode != null))
                views.setViewVisibility(R.id.widget_barcode_text, visibility(hasVehicleNumber && showCarrierNumber))
                views.setTextViewText(R.id.widget_barcode_text, vehicleNumber.orEmpty())
                views.setViewVisibility(R.id.widget_empty_hint, visibility(!hasVehicleNumber))
                for (id in listOf(R.id.widget_content, R.id.widget_barcode_image,
                    R.id.widget_barcode_text, R.id.widget_empty_hint)) {
                    views.setOnClickPendingIntent(id, pendingIntent)
                }
                if (selected != null && hasVehicleNumber) {
                    views.setOnClickPendingIntent(R.id.widget_root, pendingIntent)
                }
                if (shortcutTap != null) views.setOnClickPendingIntent(R.id.widget_target_app_icon, shortcutTap)
            }

            val views = if (selected != null && hasVehicleNumber) {
                val (photo, bitmap) = selected
                val backgroundTap = when (photoSettings.tap) {
                    PhotoTap.AUTO -> if (photoSettings.rotating) nextPhotoIntent(context) else pendingIntent
                    PhotoTap.NEXT -> if (photoSettings.photos.size > 1) nextPhotoIntent(context) else null
                    PhotoTap.FLOATING -> createShowFloatingPendingIntent(context)
                    PhotoTap.COPY -> createCopyPendingIntent(context)
                    PhotoTap.APP -> photoSettings.targetPackage
                        ?.takeIf { it.isNotBlank() }
                        ?.let { WidgetBackgroundAppActivity.pendingIntent(context, it) }
                    PhotoTap.NONE -> null
                }
                WidgetPhotoRemoteViews.build(context, options, bitmap, photo,
                    photo.placement ?: photoSettings.placement, showCarrierNumber, icon != null, backgroundTap) { bound, w, h ->
                    bind(bound, w - ((if (icon != null) 56 else 16) * density).roundToInt(), h)
                }
            } else {
                RemoteViews(context.packageName, R.layout.widget_carrier_barcode).also {
                    val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH).coerceAtLeast(180)
                    bind(it, (widthDp * density).roundToInt(), 40)
                }
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun visibility(visible: Boolean) = if (visible) View.VISIBLE else View.GONE

        private fun nextPhotoIntent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(context, 5, Intent(context, CarrierWidgetProvider::class.java)
                .setAction(ACTION_NEXT_PHOTO), PendingIntent.FLAG_IMMUTABLE)

        private fun createCopyPendingIntent(context: Context): PendingIntent =
            PendingIntent.getActivity(context, 1, Intent(context, WidgetCopyActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
                PendingIntent.FLAG_IMMUTABLE)

        internal fun startFloating(context: Context) {
            val service = Intent(context, FloatingViewService::class.java)
                .setAction(FloatingViewService.ACTION_SHOW_FLOATING_VIEW)
            ContextCompat.startForegroundService(context, service)
        }
        private fun createShowFloatingPendingIntent(context: Context): PendingIntent {
            val showFloatingIntent = Intent(context, CarrierWidgetProvider::class.java).apply {
                action = ACTION_SHOW_FLOATING_FROM_WIDGET
            }
            return PendingIntent.getBroadcast(
                context,
                0,
                showFloatingIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createOpenMainPendingIntent(context: Context): PendingIntent {
            val mainIntent = Intent(context, MainActivity::class.java).apply {
                putExtra("showUI", true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            return PendingIntent.getActivity(
                context,
                3,
                mainIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun createOpenTargetAppPendingIntent(context: Context, targetIntent: Intent): PendingIntent {
            targetIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            return PendingIntent.getActivity(
                context,
                4,
                targetIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun drawableToBitmap(drawable: Drawable): Bitmap {
            val width = drawable.intrinsicWidth.coerceIn(1, 128)
            val height = drawable.intrinsicHeight.coerceIn(1, 128)
            return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmap ->
                val canvas = Canvas(bitmap)
                drawable.setBounds(0, 0, canvas.width, canvas.height)
                drawable.draw(canvas)
            }
        }

    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_SHOW_FLOATING_FROM_WIDGET -> startFloating(context)
            ACTION_NEXT_PHOTO -> renderAsync {
                if (WidgetPhotoStore.advance(context, automatic = false)) refreshNow(context)
            }
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        renderAsync { refreshNow(context, appWidgetIds) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        renderAsync { refreshNow(context, intArrayOf(appWidgetId)) }
    }

    override fun onEnabled(context: Context) {
        WidgetPhotoRotation.sync(context)
    }

    override fun onDisabled(context: Context) {
        WidgetPhotoRotation.sync(context)
    }

    private fun renderAsync(task: () -> Unit) {
        val pending = goAsync()
        renders.execute {
            try {
                task()
            } finally {
                pending?.finish()
            }
        }
    }
}
