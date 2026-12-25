package com.rsps1008.floatingcarrier

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.os.Bundle
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.LabelFormatter
import com.google.android.material.slider.Slider
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class WidgetPhotoActivity : AppCompatActivity() {
    private lateinit var original: WidgetPhotoSettings
    private lateinit var draft: WidgetPhotoSettings
    private lateinit var preview: WidgetPhotoPreview
    private lateinit var tabs: LinearLayout
    private lateinit var filmstrip: LinearLayout
    private lateinit var controls: LinearLayout
    private lateinit var hint: TextView
    private var selected: String? = null
    private var initialPhoto: String? = null
    private var tab = 0
    private var sizeIndex = 11
    private var applied = false
    private var importing = false
    private val staged = mutableSetOf<String>()
    private val images = android.util.LruCache<String, Bitmap>(3)
    private val thumbnailCache = android.util.LruCache<String, Bitmap>(36)
    private val importExecutor = Executors.newSingleThreadExecutor()
    private val sliderUpdates = mutableListOf<() -> Unit>()
    private val vehiclePrefs by lazy { getSharedPreferences(CarrierPrefs.PREF_FILE, MODE_PRIVATE) }
    private val sizes = (1..4).flatMap { rows -> (4..6).map { it to rows } }

    private val picker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(30)) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val available = MAX_PHOTOS - draft.photos.size
        val selectedUris = uris.take(available)
        importing = true
        refresh()
        importExecutor.execute {
            val newPhotos = selectedUris.mapNotNull { WidgetPhotoImages.import(applicationContext, it) }
            runOnUiThread {
                if (isDestroyed || isFinishing) {
                    newPhotos.forEach { WidgetPhotoImages.delete(applicationContext, it.id) }
                    return@runOnUiThread
                }
                importing = false
                staged += newPhotos.map { it.id }
                if (newPhotos.isNotEmpty()) {
                    draft = draft.copy(enabled = true, photos = draft.photos + newPhotos)
                    selected = newPhotos.first().id
                    tab = 0
                }
                if (newPhotos.size < selectedUris.size) toast("有照片無法讀取，請重新選擇")
                if (available < uris.size) toast("最多可加入 ${MAX_PHOTOS} 張照片")
                refresh()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        setContentView(R.layout.activity_widget_photo)
        val root = findViewById<View>(R.id.photo_editor_root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val space = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.updatePadding(space.left, space.top, space.right, space.bottom)
            insets
        }
        original = WidgetPhotoStore.settings(this)
        draft = savedInstanceState?.getString("draft")?.let(WidgetPhotoSettings::read) ?: original
        initialPhoto = WidgetPhotoStore.current(this)?.takeIf { id -> original.photos.any { it.id == id } }
            ?: original.photos.firstOrNull()?.id
        selected = savedInstanceState?.getString("selected") ?: initialPhoto
            ?: draft.photos.firstOrNull()?.id
        staged += savedInstanceState?.getStringArrayList("staged").orEmpty()
        tab = (savedInstanceState?.getInt("tab") ?: 0).coerceIn(0, 2)
        sizeIndex = savedInstanceState?.getInt("size") ?: 11

        preview = findViewById(R.id.photo_editor_preview)
        tabs = findViewById(R.id.photo_editor_tabs)
        controls = findViewById(R.id.photo_editor_controls)
        filmstrip = findViewById(R.id.photo_editor_filmstrip)
        hint = findViewById(R.id.photo_editor_preview_hint)
        preview.number = vehiclePrefs.getString("vehicleNumber", null)
        preview.showNumber = vehiclePrefs.getBoolean(CarrierPrefs.KEY_WIDGET_SHOW_CARRIER_NUMBER, true)
        preview.shortcut = vehiclePrefs.getString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, null)
            ?.takeIf { vehiclePrefs.getBoolean(CarrierPrefs.KEY_WIDGET_SHOW_TARGET_APP_ICON, false) }
            ?.let { runCatching { packageManager.getApplicationIcon(it) }.getOrNull() }
        preview.changePhoto = ::changePhoto
        preview.changePlacement = ::changePlacement
        preview.addOnLayoutChangeListener { _, left, top, right, bottom,
                                             oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) drawPreview()
        }

        val spinner = findViewById<Spinner>(R.id.photo_editor_sizes)
        spinner.adapter = spinnerAdapter(sizes.map { (columns, rows) -> "$columns×$rows" })
        spinner.setSelection(sizeIndex)
        spinner.onItemSelectedListener = selection { index ->
            if (index == sizeIndex) return@selection
            sizeIndex = index
            drawPreview()
        }

        findViewById<ImageButton>(R.id.photo_editor_back).setOnClickListener { leave() }
        findViewById<Button>(R.id.photo_editor_apply).setOnClickListener { applyDraft() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = leave()
        })
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("draft", draft.json().toString())
        outState.putString("selected", selected)
        outState.putInt("tab", tab)
        outState.putInt("size", sizeIndex)
        outState.putStringArrayList("staged", ArrayList(staged))
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        importExecutor.shutdown()
        if (!isChangingConfigurations && !applied) {
            staged.forEach { WidgetPhotoImages.delete(this, it) }
        }
        super.onDestroy()
    }

    private fun leave() {
        if (draft == original && (draft.rotating || selected == initialPhoto) && !importing) {
            finish()
            return
        }
        AlertDialog.Builder(this).setTitle("放棄這次的變更？")
            .setMessage("桌面小工具會保留原本的設定。")
            .setNegativeButton("繼續編輯", null)
            .setPositiveButton("放棄變更") { _, _ -> finish() }.show()
    }

    private fun applyDraft() {
        if (importing) return
        val latest = WidgetPhotoStore.settings(this)
        val base = draft.copy(tap = latest.tap, targetPackage = latest.targetPackage)
        val effective = if (base.photos.size < 2 && base.tap == PhotoTap.NEXT) {
            base.copy(tap = PhotoTap.AUTO)
        } else base
        val current = if (effective.rotating) {
            WidgetPhotoStore.current(this)?.takeIf { id -> effective.photos.any { it.id == id } }
                ?: selected
        } else selected
        WidgetPhotoStore.save(this, effective, current)
        WidgetPhotoRotation.sync(this, resetClock = original.minutes != effective.minutes ||
            original.rotating != effective.rotating)
        CarrierWidgetProvider.updateAllWidgets(this)
        val kept = effective.photos.mapTo(mutableSetOf()) { it.id }
        ((original.photos.map { it.id } + staged).toSet() - kept).forEach { WidgetPhotoImages.delete(this, it) }
        applied = true
        toast("已套用到所有小工具")
        finish()
    }

    private fun activePhoto() = draft.photos.firstOrNull { it.id == selected }

    private fun changePhoto(photo: WidgetPhoto) {
        draft = draft.copy(photos = draft.photos.map { if (it.id == photo.id) photo else it })
        drawPreview()
    }

    private fun changePlacement(placement: CarrierPlacement) {
        val photo = activePhoto()
        if (photo?.placement != null) {
            changePhoto(photo.copy(placement = placement))
        } else {
            draft = draft.copy(placement = placement)
            drawPreview()
        }
    }

    private fun selectPhoto(id: String?) {
        selected = id
        refresh()
    }

    private fun nextPhoto() {
        val index = draft.photos.indexOfFirst { it.id == selected }
        if (draft.photos.size > 1) selectPhoto(draft.photos[(index + 1) % draft.photos.size].id)
    }

    private fun drawPreview() {
        val photo = activePhoto().takeIf { draft.visible }
        val (columns, rows) = if (photo == null) 4 to 1 else sizes[sizeIndex]
        preview.dimensions(columns, rows)
        preview.photo = photo
        preview.image = photo?.let { image(it.id) }
        preview.mode = if (photo == null || preview.image == null) WidgetPhotoPreview.Mode.DISPLAY else
            WidgetPhotoPreview.Mode.entries[tab]
        preview.placement = photo?.placement ?: draft.placement
        preview.contentDescription = if (photo == null) "純載具預覽" else "照片與載具預覽，${columns}×${rows}"
        preview.invalidate()
        hint.text = when {
            photo == null -> "未使用背景照片"
            preview.image == null -> "照片無法讀取，請重新選擇"
            tab == 0 -> "雙指縮放，慢慢拖曳調整取景"
            tab == 1 && rows == 1 -> "單列優先保留條碼高度"
            tab == 1 -> "拖曳載具定位，拉動四邊調整大小"
            else -> "切換縮圖可預覽各張照片的排版"
        }
        sliderUpdates.forEach { it() }
    }

    private fun refresh() {
        findViewById<Button>(R.id.photo_editor_apply).isEnabled = !importing
        findViewById<Spinner>(R.id.photo_editor_sizes).visibility =
            if (draft.visible) View.VISIBLE else View.INVISIBLE
        rebuildFilmstrip()
        tabs.removeAllViews()
        tabs.visibility = if (draft.visible) View.VISIBLE else View.GONE
        listOf("照片調整", "載具置放", "輪播").forEachIndexed { index, label ->
            val button = makeButton(label, tab == index) {
                tab = index
                refresh()
            }
            button.isSelected = tab == index
            button.minWidth = 0
            button.setPadding(dp(2), 0, dp(2), 0)
            tabs.addView(button, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        controls.removeAllViews()
        sliderUpdates.clear()
        when {
            importing -> controls.addView(text("正在讀取照片…"))
            !draft.visible -> {
                heading("純載具")
                if (draft.photos.isNotEmpty()) {
                    note("桌面只顯示載具。已保留 ${draft.photos.size} 張背景照片。")
                    action("重新顯示照片背景") {
                        draft = draft.copy(enabled = true)
                        tab = 0
                        refresh()
                    }
                    photoLibraryActions()
                } else {
                    note("可以新增一張背景照片，也可以加入多張供輪播使用。")
                    action("新增背景照片", ::choosePhotos)
                }
            }
            tab == 0 -> photoControls()
            tab == 1 -> carrierControls()
            else -> slideshowControls()
        }
        drawPreview()
    }

    private fun photoControls() {
        heading("背景照片")
        val count = draft.photos.size
        val index = draft.photos.indexOfFirst { it.id == selected } + 1
        note(if (count > 1) "正在編輯第 ${index} 張，共 ${count} 張。到「輪播」設定顯示方式。"
            else "已加入 1 張照片。加入更多照片後，可以在「輪播」設定換圖。")
        photoLibraryActions()
        action("移除目前照片") {
            selected?.let(::removePhoto)
            refresh()
        }
        action("恢復純載具") {
            draft = draft.copy(enabled = false)
            tab = 0
            refresh()
        }
        sectionGap()
        heading("照片取景", "重設") {
            activePhoto()?.let { changePhoto(it.copy(zoom = 1f, x = .5f, y = .5f)) }
        }
        slider("縮放", 100, 300, { (activePhoto()?.zoom ?: 1f) * 100 }) {
            activePhoto()?.let { photo -> changePhoto(photo.copy(zoom = it / 100)) }
        }
        expandable("微調取景位置") {
            slider("水平焦點", 0, 100, { (activePhoto()?.x ?: .5f) * 100 }) {
                activePhoto()?.let { photo -> changePhoto(photo.copy(x = it / 100)) }
            }
            slider("垂直焦點", 0, 100, { (activePhoto()?.y ?: .5f) * 100 }) {
                activePhoto()?.let { photo -> changePhoto(photo.copy(y = it / 100)) }
            }
        }
        note("構圖會依各小工具的長寬比調整。")
    }

    private fun photoLibraryActions() {
        val actions = row()
        actions.addView(makeButton("新增背景照片", action = ::choosePhotos),
            LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
        val label = if (draft.photos.size > 1) "管理與排序" else "管理照片"
        actions.addView(makeButton(label, action = ::managePhotos), LinearLayout.LayoutParams(0, -2, 1f))
        controls.addView(actions)
    }

    private fun carrierControls() {
        val own = activePhoto()?.placement != null
        heading("載具排版", "重設") { changePlacement(CarrierPlacement()) }
        val scopes = row()
        listOf(if (own) "恢復共用排版" else "共用排版", "只調整這張").forEachIndexed { index, label ->
            val button = makeButton(label, own == (index == 1)) {
                activePhoto()?.let { photo ->
                    if (index == 0 || photo.placement == null) {
                        changePhoto(photo.copy(placement = if (index == 0) null else draft.placement))
                        refresh()
                    }
                }
            }
            button.isSelected = own == (index == 1)
            scopes.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        }
        controls.addView(scopes)
        sectionGap()
        sectionLabel("載具大小")
        fun placement() = activePhoto()?.placement ?: draft.placement
        slider("寬度", 1, 100, limits = { placementLimits(width = true) }, get = {
            if (preview.width > 0) preview.carrierRect().width() * 100f / preview.width else placement().width * 100
        }) { changePlacement(placement().copy(width = it / 100)) }
        slider("高度", 1, 100, limits = { placementLimits(width = false) }, get = {
            if (preview.height > 0) preview.carrierRect().height() * 100f / preview.height else placement().height * 100
        }) { changePlacement(placement().copy(height = it / 100)) }
        sectionGap()
        sectionLabel("載具位置")
        slider("左右", 0, 100, { placement().x * 100 }) { changePlacement(placement().copy(x = it / 100)) }
        slider("上下", 0, 100, { placement().y * 100 }) { changePlacement(placement().copy(y = it / 100)) }
        note(if (own) "這張照片有自己的排版，其他照片不受影響。" else "調整會套用到所有使用共用排版的照片。")
    }

    private fun slideshowControls() {
        if (draft.photos.size < 2) {
            heading("輪播設定")
            note("目前固定顯示這張照片。到「照片」分頁新增背景照片，即可設定輪播。")
            return
        }
        heading("輪播設定", "預覽下一張", ::nextPhoto)
        switch("自動換圖", draft.slideshow) {
            draft = draft.copy(slideshow = it)
            refresh()
        }
        if (draft.slideshow) {
            dropdown("換圖間隔", resources.getStringArray(R.array.widget_photo_intervals).toList(),
                WidgetPhotoSettings.intervals.indexOf(draft.minutes)) {
                draft = draft.copy(minutes = WidgetPhotoSettings.intervals[it])
            }
            note("省電模式下可能稍晚換圖。")
        } else {
            note("按「套用」後固定顯示目前選取的照片。")
        }
        note("輪播依「照片調整」分頁的排序播放。")
    }

    private fun choosePhotos() {
        if (importing) return
        if (draft.photos.size >= MAX_PHOTOS) {
            toast("最多可加入 ${MAX_PHOTOS} 張照片")
            return
        }
        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun removePhoto(id: String) {
        val index = draft.photos.indexOfFirst { it.id == id }
        if (index == -1) return
        val remaining = draft.photos.filterNot { it.id == id }
        draft = draft.copy(photos = remaining, enabled = draft.enabled && remaining.isNotEmpty())
        if (selected == id) selected = remaining.getOrNull(index)?.id ?: remaining.lastOrNull()?.id
    }

    private fun managePhotos() {
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, dp(14), 0)
        }
        val scroll = android.widget.ScrollView(this).apply { addView(list) }
        fun rebuild() {
            list.removeAllViews()
            draft.photos.forEachIndexed { index, photo ->
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(8), 0, dp(8))
                }
                val header = row()
                header.addView(thumbnail(photo.id, index, 48))
                header.addView(text("第 ${index + 1} 張"), LinearLayout.LayoutParams(0, -2, 1f))
                item.addView(header)
                val actions = row()
                for ((offset, label) in listOf(-1 to "上移", 1 to "下移")) {
                    val destination = index + offset
                    val move = makeButton(label) {
                        val photos = draft.photos.toMutableList()
                        photos.add(destination, photos.removeAt(index))
                        draft = draft.copy(photos = photos)
                        rebuild()
                        refresh()
                    }
                    move.isEnabled = destination in draft.photos.indices
                    move.contentDescription = "${label}第 ${index + 1} 張照片"
                    actions.addView(move, manageActionParams())
                }
                actions.addView(makeButton("移除") {
                    removePhoto(photo.id)
                    rebuild()
                    refresh()
                }.apply {
                    setTextColor(getColor(R.color.error_text))
                    contentDescription = "移除第 ${index + 1} 張照片"
                }, manageActionParams())
                item.addView(actions)
                list.addView(item)
            }
            if (draft.photos.isEmpty()) list.addView(text("未選照片"))
        }
        rebuild()
        AlertDialog.Builder(this).setTitle("管理背景照片").setView(scroll)
            .setPositiveButton("完成", null).show()
    }

    private fun manageActionParams() = LinearLayout.LayoutParams(0, -2, 1f).apply {
        marginEnd = dp(4)
    }

    private fun image(id: String): Bitmap? = images.get(id) ?: WidgetPhotoImages.load(this, id)?.also {
        images.put(id, it)
    }

    private fun thumbnail(id: String, index: Int, side: Int): ImageView = ImageView(this).apply {
        layoutParams = LinearLayout.LayoutParams(dp(side), dp(48)).apply { marginEnd = dp(8) }
        scaleType = ImageView.ScaleType.CENTER_CROP
        val bitmap = thumbnailCache.get(id) ?: WidgetPhotoImages.thumbnail(context, id)?.also {
            thumbnailCache.put(id, it)
        }
        setImageBitmap(bitmap)
        setBackgroundResource(if (id == selected) R.drawable.bg_primary_button else R.drawable.bg_card_surface)
        setPadding(dp(3), dp(3), dp(3), dp(3))
        clipToOutline = true
        contentDescription = "第 ${index + 1} 張照片" + if (id == selected) "，目前選取" else ""
        isSelected = id == selected
    }

    private fun rebuildFilmstrip() {
        filmstrip.removeAllViews()
        if (!draft.visible) return
        draft.photos.forEachIndexed { index, photo ->
            filmstrip.addView(thumbnail(photo.id, index, 52).apply {
                setOnClickListener {
                    if (!importing) {
                        selectPhoto(photo.id)
                    }
                }
            })
        }
    }

    private fun text(value: String, size: Float = 14f) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(getColor(R.color.text_primary))
    }

    private fun row() = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = android.view.Gravity.CENTER_VERTICAL
    }

    private fun heading(title: String, command: String? = null, click: () -> Unit = {}) {
        val row = row()
        val titleView = text(title, 16f).apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }
        ViewCompat.setAccessibilityHeading(titleView, true)
        row.addView(titleView, LinearLayout.LayoutParams(0, -2, 1f))
        if (command != null) row.addView(makeButton(command, action = click))
        controls.addView(row)
    }

    private fun note(value: String) {
        controls.addView(text(value, 12f).apply {
            setTextColor(getColor(R.color.text_secondary))
            setPadding(0, dp(5), 0, dp(5))
        })
    }

    private fun sectionGap() {
        controls.addView(View(this), LinearLayout.LayoutParams(-1, dp(1)).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        })
        controls.getChildAt(controls.childCount - 1).setBackgroundColor(getColor(R.color.surface_outline))
    }

    private fun sectionLabel(label: String) {
        controls.addView(text(label).apply {
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

    private fun makeButton(label: String, filled: Boolean = false, action: () -> Unit) =
        MaterialButton(this).apply {
            text = label
            isAllCaps = false
            minimumHeight = dp(48)
            minimumWidth = 0
            cornerRadius = dp(12)
            stateListAnimator = null
            if (!filled) {
                backgroundTintList = ColorStateList.valueOf(getColor(R.color.surface_card_alt))
                setTextColor(getColor(R.color.brand_primary))
            }
            setOnClickListener { action() }
        }

    private fun action(label: String, action: () -> Unit) {
        controls.addView(makeButton(label, action = action), LinearLayout.LayoutParams(-1, -2))
    }

    private fun switch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
        controls.addView(SwitchCompat(this).apply {
            text = label
            minHeight = dp(48)
            isChecked = checked
            setOnCheckedChangeListener { _, value -> change(value) }
        }, LinearLayout.LayoutParams(-1, -2))
    }

    private fun expandable(label: String, content: () -> Unit) {
        val toggle = makeButton(label) {}
        val parent = controls
        parent.addView(toggle)
        val index = parent.childCount
        content()
        val children = (index until parent.childCount).map { parent.getChildAt(it) }
        children.forEach { it.visibility = View.GONE }
        toggle.setOnClickListener {
            val show = children.first().visibility == View.GONE
            children.forEach { it.visibility = if (show) View.VISIBLE else View.GONE }
            toggle.text = if (show) "收起$label" else label
        }
    }

    private fun placementLimits(width: Boolean): IntRange {
        val span = if (width) preview.width else preview.height
        if (span == 0) return 1..100
        val smallest = preview.carrierRect(CarrierPlacement(width = 0f, height = 0f))
        val largest = preview.carrierRect(CarrierPlacement(width = 1f, height = 1f))
        fun percent(rect: android.graphics.Rect): Int =
            (100f * if (width) rect.width() else rect.height()).div(span).roundToInt().coerceIn(1, 100)
        return percent(smallest)..percent(largest)
    }

    private fun slider(label: String, min: Int, max: Int, get: () -> Float,
                       limits: () -> IntRange = { min..max }, set: (Float) -> Unit) {
        val field = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(4))
        }
        val labels = row()
        val title = text(label)
        val output = text("").apply { setTextColor(getColor(R.color.brand_primary)) }
        val slide = Slider(this).apply {
            labelBehavior = LabelFormatter.LABEL_GONE
            valueFrom = min.toFloat()
            valueTo = max.toFloat()
            stepSize = 1f
            trackHeight = dp(4)
            thumbRadius = dp(8)
            trackActiveTintList = ColorStateList.valueOf(getColor(R.color.brand_primary))
            trackInactiveTintList = ColorStateList.valueOf(getColor(R.color.surface_outline))
            thumbTintList = trackActiveTintList
            contentDescription = label
            minimumHeight = dp(48)
        }
        labels.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        labels.addView(output)
        field.addView(labels)
        field.addView(slide, LinearLayout.LayoutParams(-1, -2))
        controls.addView(field)
        var dragging = false
        sliderUpdates += {
            val range = limits()
            val value = get().roundToInt().coerceIn(range)
            output.text = "$value%"
            if (!dragging) {
                slide.valueFrom = range.first.toFloat()
                slide.valueTo = maxOf(range.last, range.first + 1).toFloat()
                slide.value = value.toFloat()
                slide.isEnabled = range.first < range.last
            }
        }
        slide.addOnChangeListener { _, value, fromUser -> if (fromUser) set(value) }
        slide.addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
            override fun onStartTrackingTouch(slider: Slider) { dragging = true }
            override fun onStopTrackingTouch(slider: Slider) {
                dragging = false
                drawPreview()
            }
        })
    }

    private fun dropdown(label: String, items: List<String>, selected: Int, change: (Int) -> Unit) {
        val row = row()
        row.addView(text(label), LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(Spinner(this).apply {
            contentDescription = label
            adapter = spinnerAdapter(items)
            setSelection(selected)
            onItemSelectedListener = selection(change)
        }, LinearLayout.LayoutParams(-2, dp(48)))
        controls.addView(row)
    }

    private fun spinnerAdapter(items: List<String>) =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, items).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun selection(change: (Int) -> Unit) = object : AdapterView.OnItemSelectedListener {
        override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            change(position)
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).roundToInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    companion object {
        private const val MAX_PHOTOS = 30
    }
}
