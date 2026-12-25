package com.rsps1008.floatingcarrier

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal data class CarrierPlacement(
    val width: Float = .63f,
    val height: Float = .24f,
    val x: Float = .5f,
    val y: Float = .93f
) {
    fun json() = JSONObject().put("w", width).put("h", height).put("x", x).put("y", y)

    companion object {
        fun read(json: JSONObject?) = CarrierPlacement(
            json.fraction("w", .63f), json.fraction("h", .24f),
            json.fraction("x", .5f), json.fraction("y", .93f)
        )
    }
}

internal data class WidgetPhoto(
    val id: String,
    val zoom: Float = 1f,
    val x: Float = .5f,
    val y: Float = .5f,
    val placement: CarrierPlacement? = null
) {
    fun json() = JSONObject().put("id", id).put("zoom", zoom).put("x", x).put("y", y)
        .put("placement", placement?.json())
}

internal enum class PhotoTap { AUTO, NEXT, FLOATING, COPY, APP, NONE }

internal data class WidgetPhotoSettings(
    val enabled: Boolean = false,
    val photos: List<WidgetPhoto> = emptyList(),
    val placement: CarrierPlacement = CarrierPlacement(),
    val slideshow: Boolean = true,
    val minutes: Long = 60,
    val tap: PhotoTap = PhotoTap.AUTO,
    val targetPackage: String? = null
) {
    val visible get() = enabled && photos.isNotEmpty()
    val rotating get() = visible && slideshow && photos.size > 1

    fun json() = JSONObject().put("enabled", enabled)
        .put("photos", JSONArray(photos.map { it.json() }))
        .put("placement", placement.json()).put("slideshow", slideshow)
        .put("minutes", minutes).put("tap", tap.name).put("app", targetPackage)

    companion object {
        val intervals = listOf(15L, 30L, 60L, 180L, 360L, 720L, 1440L)
        private val photoId = Regex("[0-9a-f-]{36}")

        fun read(value: String?): WidgetPhotoSettings {
            val json = value?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: return WidgetPhotoSettings()
            val array = json.optJSONArray("photos") ?: JSONArray()
            val photos = (0 until array.length()).mapNotNull { index ->
                val photo = array.optJSONObject(index) ?: return@mapNotNull null
                val id = photo.optString("id").takeIf(photoId::matches) ?: return@mapNotNull null
                WidgetPhoto(id, photo.fraction("zoom", 1f, 1f, 3f), photo.fraction("x", .5f),
                    photo.fraction("y", .5f),
                    photo.optJSONObject("placement")?.let(CarrierPlacement::read))
            }.distinctBy { it.id }
            return WidgetPhotoSettings(json.optBoolean("enabled"), photos,
                CarrierPlacement.read(json.optJSONObject("placement")),
                json.optBoolean("slideshow", true),
                json.optLong("minutes").takeIf { it in intervals } ?: 60,
                PhotoTap.entries.firstOrNull { it.name == json.optString("tap") } ?: PhotoTap.AUTO,
                json.optString("app").takeIf { it.isNotBlank() })
        }
    }
}

private fun JSONObject?.fraction(key: String, default: Float, min: Float = 0f, max: Float = 1f) =
    this?.optDouble(key, default.toDouble())?.toFloat()
        ?.takeIf { it.isFinite() }?.coerceIn(min, max) ?: default

internal object WidgetPhotoStore {
    private fun prefs(context: Context) =
        context.getSharedPreferences(CarrierPrefs.PREF_FILE, Context.MODE_PRIVATE)

    fun settings(context: Context) =
        WidgetPhotoSettings.read(prefs(context).getString(CarrierPrefs.KEY_WIDGET_PHOTOS, null))

    fun current(context: Context) = prefs(context).getString(CarrierPrefs.KEY_WIDGET_PHOTO_CURRENT, null)

    @Synchronized
    fun save(context: Context, settings: WidgetPhotoSettings, current: String?) {
        prefs(context).edit().putString(CarrierPrefs.KEY_WIDGET_PHOTOS, settings.json().toString())
            .putString(CarrierPrefs.KEY_WIDGET_PHOTO_CURRENT, current).apply()
    }

    fun orderedPhotos(context: Context, settings: WidgetPhotoSettings): List<WidgetPhoto> {
        val photos = settings.photos
        val index = photos.indexOfFirst { it.id == current(context) }.coerceAtLeast(0)
        return photos.drop(index) + photos.take(index)
    }

    @Synchronized
    fun advance(context: Context, automatic: Boolean): Boolean {
        val settings = settings(context)
        if (!settings.visible || automatic && !settings.rotating) return false
        val photos = orderedPhotos(context, settings).asSequence().filter { photo ->
            val thumbnail = WidgetPhotoImages.thumbnail(context, photo.id) ?: return@filter false
            thumbnail.recycle()
            true
        }.take(2).toList()
        if (photos.size < 2) return false
        prefs(context).edit().putString(CarrierPrefs.KEY_WIDGET_PHOTO_CURRENT, photos[1].id).apply()
        return true
    }
}
