package com.rsps1008.floatingcarrier

import android.graphics.Color
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.RadioGroup
import android.widget.SeekBar
import androidx.appcompat.widget.SwitchCompat
import android.widget.LinearLayout
import android.widget.TextView
import android.view.View
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    companion object {
        const val ACTION_OPEN_SETTINGS = "com.rsps1008.floatingcarrier.action.OPEN_SETTINGS"
        private const val EXTRA_SHOW_SETTINGS = "showUI"
    }

    private val REQUEST_CODE_OVERLAY_PERMISSION = 1001
    private val REQUEST_CODE_NOTIFICATION_PERMISSION = 1002
    private val settingsHandler = Handler(Looper.getMainLooper())
    private var vehicleApplyRunnable: Runnable? = null
    private var opacityApplyRunnable: Runnable? = null
    private var pendingOverlayPrompt = false
    private var isUpdatingPhotoTapUi = false

    override fun onResume() {
        super.onResume()
        val entry = findViewById<Button>(R.id.widget_photo_editor_button) ?: return
        val settings = WidgetPhotoStore.settings(this)
        val count = settings.photos.count { WidgetPhotoImages.exists(this, it.id) }
        val summary = when {
            !settings.visible || count == 0 -> getString(R.string.widget_photo_plain)
            settings.rotating && count > 1 -> {
                val index = WidgetPhotoSettings.intervals.indexOf(settings.minutes)
                getString(R.string.widget_photo_slideshow_summary, count,
                    resources.getStringArray(R.array.widget_photo_intervals)[index])
            }
            else -> getString(R.string.widget_photo_single)
        }
        entry.text = getString(R.string.widget_photo_entry, getString(R.string.widget_photo_editor_title), summary)
        refreshWidgetPhotoTapControls(settings)
        refreshOverlayPermissionUi()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hasOverlayPermission = Settings.canDrawOverlays(this)
        val sharedPref = getSharedPreferences(CarrierPrefs.PREF_FILE, Context.MODE_PRIVATE)
        val shouldShowSettings = intent.action == ACTION_OPEN_SETTINGS ||
            intent.getBooleanExtra(EXTRA_SHOW_SETTINGS, false)
        val isFirstLaunch = !sharedPref.getBoolean(CarrierPrefs.KEY_HAS_OPENED_APP, false)
        sharedPref.edit().putBoolean(CarrierPrefs.KEY_HAS_OPENED_APP, true).apply()
        requestNotificationPermissionIfNeeded()

        if (!shouldShowSettings && !isFirstLaunch &&
            sharedPref.getString(
                CarrierPrefs.KEY_STARTUP_ACTION,
                CarrierPrefs.VALUE_STARTUP_OPEN_SETTINGS
            ) == CarrierPrefs.VALUE_STARTUP_OPEN_FLOATING && hasOverlayPermission
        ) {
            startFloatingService()
            finish()
            return
        }

        showSettingsUi(sharedPref, hasOverlayPermission)
        pendingOverlayPrompt = !hasOverlayPermission && !sharedPref.getBoolean(
            CarrierPrefs.KEY_OVERLAY_PROMPT_SUPPRESSED,
            false
        )
        if (pendingOverlayPrompt) {
            showOverlayPermissionPrompt(sharedPref)
        }
    }

    private fun showSettingsUi(
        sharedPref: android.content.SharedPreferences,
        hasOverlayPermission: Boolean
    ) {
        settingsHandler.removeCallbacksAndMessages(null)
        setTheme(R.style.AppTheme)
        WindowCompat.enableEdgeToEdge(window)
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            @Suppress("DEPRECATION")
            window.statusBarColor = Color.TRANSPARENT
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.TRANSPARENT
        }
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.isAppearanceLightStatusBars = true
        insetsController.isAppearanceLightNavigationBars = true
        setContentView(R.layout.activity_main)

        val rootView = findViewById<View>(R.id.activity_main_root)
        val contentContainer = findViewById<LinearLayout>(R.id.main_content_container)

        val initialContentPaddingStart = contentContainer.paddingStart
        val initialContentPaddingEnd = contentContainer.paddingEnd

        ViewCompat.setOnApplyWindowInsetsListener(rootView) { v, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.updatePadding(
                top = insets.top,
                bottom = insets.bottom
            )
            contentContainer.updatePadding(
                left = initialContentPaddingStart + insets.left,
                right = initialContentPaddingEnd + insets.right
            )
            windowInsets
        }
        ViewCompat.requestApplyInsets(rootView)

        val editTextVehicleNumber = findViewById<TextInputEditText>(R.id.edit_text_vehicle_number)
        val vehicleHintText = findViewById<TextView>(R.id.vehicle_number_hint_text)
        val opacitySeekBar = findViewById<SeekBar>(R.id.opacity_seekbar)
        val opacityValueText = findViewById<TextView>(R.id.opacity_value_text)
        val widgetClickGroup = findViewById<RadioGroup>(R.id.widget_click_group)
        val widgetTargetButton = findViewById<Button>(R.id.widget_target_app_button)
        val widgetShowCarrierNumberSwitch =
            findViewById<SwitchCompat>(R.id.widget_show_carrier_number_switch)
        val widgetShowTargetAppIconSwitch =
            findViewById<SwitchCompat>(R.id.widget_show_target_app_icon_switch)
        val startupActionGroup = findViewById<RadioGroup>(R.id.startup_action_group)
        val resetOverlayPromptButton = findViewById<Button>(R.id.reset_overlay_prompt_button)
        val notificationPermissionButton = findViewById<Button>(R.id.notification_permission_button)
        val privacyPolicyButton = findViewById<Button>(R.id.privacy_policy_button)
        val startButton = findViewById<Button>(R.id.start_service_button)
        findViewById<TextView>(R.id.current_version_text).text =
            getString(
                R.string.current_version,
                packageManager.getPackageInfo(packageName, 0).versionName
            )
        val savedVehicleNumber = sharedPref.getString("vehicleNumber", "")
        val savedOpacity = sharedPref.getInt("expandedOpacity", 100)
        val savedWidgetClickAction = sharedPref.getString(
            CarrierPrefs.KEY_WIDGET_CLICK_ACTION,
            CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_FLOATING
        )
        var savedWidgetTargetPackage = sharedPref.getString(
            CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE,
            null
        )
        val savedWidgetShowCarrierNumber = sharedPref.getBoolean(
            CarrierPrefs.KEY_WIDGET_SHOW_CARRIER_NUMBER,
            true
        )
        val savedStartupAction = sharedPref.getString(
            CarrierPrefs.KEY_STARTUP_ACTION,
            CarrierPrefs.VALUE_STARTUP_OPEN_SETTINGS
        )
        editTextVehicleNumber.setText(savedVehicleNumber?.removePrefix("/") ?: "")
        widgetShowCarrierNumberSwitch.isChecked = savedWidgetShowCarrierNumber
        val savedWidgetShowTargetAppIcon = sharedPref.getBoolean(
            CarrierPrefs.KEY_WIDGET_SHOW_TARGET_APP_ICON,
            false
        )
        if ((savedWidgetShowTargetAppIcon ||
                savedWidgetClickAction == CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP) &&
            savedWidgetTargetPackage.isNullOrBlank()
        ) {
            savedWidgetTargetPackage = packageName
            sharedPref.edit()
                .putString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, packageName)
                .apply()
        }
        widgetShowTargetAppIconSwitch.isChecked = savedWidgetShowTargetAppIcon
        opacitySeekBar.progress = ((savedOpacity.coerceIn(50, 100) - 50) / 10)
        opacityValueText.text = "${savedOpacity.coerceIn(50, 100)}%"
        when (savedWidgetClickAction) {
            CarrierPrefs.VALUE_WIDGET_CLICK_COPY_CARRIER -> widgetClickGroup.check(R.id.widget_click_copy_carrier)
            CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP -> widgetClickGroup.check(R.id.widget_click_open_selected_app)
            CarrierPrefs.VALUE_WIDGET_CLICK_NONE -> widgetClickGroup.check(R.id.widget_click_none)
            else -> widgetClickGroup.check(R.id.widget_click_open_app)
        }
        updateWidgetTargetButton(widgetTargetButton, savedWidgetTargetPackage)
        widgetTargetButton.visibility =
            if (savedWidgetShowTargetAppIcon || savedWidgetClickAction == CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP) {
                View.VISIBLE
            } else {
                View.GONE
            }
        when (savedStartupAction) {
            CarrierPrefs.VALUE_STARTUP_OPEN_FLOATING -> startupActionGroup.check(R.id.startup_action_open_floating)
            else -> startupActionGroup.check(R.id.startup_action_open_settings)
        }

        fun currentVehicleInput(): String = editTextVehicleNumber.text?.toString()?.trim().orEmpty()
        fun updateVehicleHint() {
            val text = currentVehicleInput()
            val remaining = 7 - text.length
            if (remaining > 0) {
                vehicleHintText.setTextColor(getColor(R.color.error_text))
                vehicleHintText.text = getString(R.string.vehicle_short_hint, remaining)
                vehicleHintText.visibility = View.VISIBLE
            } else {
                vehicleHintText.setTextColor(getColor(R.color.text_secondary))
                vehicleHintText.text = getString(R.string.vehicle_applied_hint)
                vehicleHintText.visibility = View.VISIBLE
            }
        }

        fun persistVehicleIfReady() {
            val raw = currentVehicleInput().take(7)
            if (raw.length < 7) {
                updateVehicleHint()
                return
            }
            val vehicleNumber = "/$raw"
            sharedPref.edit()
                .putString("vehicleNumber", vehicleNumber)
                .commit()
            vehicleHintText.setTextColor(getColor(R.color.text_secondary))
            vehicleHintText.text = getString(R.string.vehicle_applied_hint)
            vehicleHintText.visibility = View.VISIBLE
            CarrierWidgetProvider.updateAllWidgets(this)
            if (Settings.canDrawOverlays(this) && isFloatingServiceRunning()) {
                startFloatingService(action = FloatingViewService.ACTION_UPDATE_SETTINGS)
            }
        }

        updateVehicleHint()

        vehicleApplyRunnable = Runnable { persistVehicleIfReady() }
        editTextVehicleNumber.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) =
                Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                settingsHandler.removeCallbacks(vehicleApplyRunnable!!)
                val current = currentVehicleInput()
                val remaining = 7 - current.length
                if (remaining > 0) {
                    vehicleHintText.setTextColor(getColor(R.color.error_text))
                    vehicleHintText.text = getString(R.string.vehicle_short_hint, remaining)
                    vehicleHintText.visibility = View.VISIBLE
                    return
                }
                vehicleHintText.setTextColor(getColor(R.color.text_secondary))
                vehicleHintText.text = getString(R.string.vehicle_applied_hint)
                vehicleHintText.visibility = View.VISIBLE
                settingsHandler.postDelayed(vehicleApplyRunnable!!, 700)
            }
        })

        opacityApplyRunnable = Runnable {
            val selectedOpacity = 50 + (opacitySeekBar.progress.coerceIn(0, 5) * 10)
            sharedPref.edit()
                .putInt("expandedOpacity", selectedOpacity)
                .commit()
            opacityValueText.text =
                getString(R.string.opacity_value_100).replace("100", selectedOpacity.toString())
            CarrierWidgetProvider.updateAllWidgets(this)
            if (Settings.canDrawOverlays(this) && isFloatingServiceRunning()) {
                startFloatingService(action = FloatingViewService.ACTION_UPDATE_SETTINGS)
            }
        }

        opacitySeekBar.max = 5
        opacitySeekBar.progress = ((savedOpacity.coerceIn(50, 100) - 50) / 10)
        opacitySeekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val opacity = 50 + (progress.coerceIn(0, 5) * 10)
                opacityValueText.text = "$opacity%"
                settingsHandler.removeCallbacks(opacityApplyRunnable!!)
                settingsHandler.postDelayed(opacityApplyRunnable!!, 700)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        widgetClickGroup.setOnCheckedChangeListener { _, checkedId ->
            val selectedAction = when (checkedId) {
                R.id.widget_click_copy_carrier -> CarrierPrefs.VALUE_WIDGET_CLICK_COPY_CARRIER
                R.id.widget_click_open_selected_app -> CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP
                R.id.widget_click_none -> CarrierPrefs.VALUE_WIDGET_CLICK_NONE
                else -> CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_FLOATING
            }
            val editor = sharedPref.edit()
                .putString(CarrierPrefs.KEY_WIDGET_CLICK_ACTION, selectedAction)
            if (selectedAction == CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP &&
                sharedPref.getString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, null).isNullOrBlank()
            ) {
                editor.putString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, packageName)
                updateWidgetTargetButton(widgetTargetButton, packageName)
            }
            editor.apply()
            CarrierWidgetProvider.updateAllWidgets(this)
            widgetTargetButton.visibility =
                if (widgetShowTargetAppIconSwitch.isChecked || selectedAction == CarrierPrefs.VALUE_WIDGET_CLICK_OPEN_SELECTED_APP) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
        }

        widgetTargetButton.setOnClickListener {
            showWidgetLauncherPicker { packageName ->
                sharedPref.edit().putString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, packageName).apply()
                updateWidgetTargetButton(widgetTargetButton, packageName)
                CarrierWidgetProvider.updateAllWidgets(this)
            }
        }
        val widgetPhotoTapGroup = findViewById<RadioGroup>(R.id.widget_photo_tap_group)
        val widgetPhotoTargetButton = findViewById<Button>(R.id.widget_photo_target_app_button)
        refreshWidgetPhotoTapControls(WidgetPhotoStore.settings(this))
        widgetPhotoTapGroup.setOnCheckedChangeListener { _, checkedId ->
            if (isUpdatingPhotoTapUi) return@setOnCheckedChangeListener
            val selectedTap = when (checkedId) {
                R.id.widget_photo_tap_next -> PhotoTap.NEXT
                R.id.widget_photo_tap_floating -> PhotoTap.FLOATING
                R.id.widget_photo_tap_copy -> PhotoTap.COPY
                R.id.widget_photo_tap_selected_app -> PhotoTap.APP
                R.id.widget_photo_tap_none -> PhotoTap.NONE
                else -> PhotoTap.AUTO
            }
            val current = WidgetPhotoStore.settings(this)
            val targetPkg = if (selectedTap == PhotoTap.APP && current.targetPackage.isNullOrBlank()) {
                packageName
            } else {
                current.targetPackage
            }
            val updated = current.copy(tap = selectedTap, targetPackage = targetPkg)
            WidgetPhotoStore.save(this, updated, WidgetPhotoStore.current(this))
            updateWidgetTargetButton(widgetPhotoTargetButton, targetPkg)
            CarrierWidgetProvider.updateAllWidgets(this)
            widgetPhotoTargetButton.visibility =
                if (selectedTap == PhotoTap.APP) View.VISIBLE else View.GONE
        }
        widgetPhotoTargetButton.setOnClickListener {
            showWidgetLauncherPicker { packageName ->
                val current = WidgetPhotoStore.settings(this)
                val updated = current.copy(targetPackage = packageName)
                WidgetPhotoStore.save(this, updated, WidgetPhotoStore.current(this))
                updateWidgetTargetButton(widgetPhotoTargetButton, packageName)
                CarrierWidgetProvider.updateAllWidgets(this)
            }
        }
        findViewById<Button>(R.id.widget_photo_editor_button).setOnClickListener {
            startActivity(Intent(this, WidgetPhotoActivity::class.java))
        }

        widgetShowCarrierNumberSwitch.setOnCheckedChangeListener { _, isChecked ->
            sharedPref.edit()
                .putBoolean(CarrierPrefs.KEY_WIDGET_SHOW_CARRIER_NUMBER, isChecked)
                .apply()
            CarrierWidgetProvider.updateAllWidgets(this)
        }

        widgetShowTargetAppIconSwitch.setOnCheckedChangeListener { _, isChecked ->
            val editor = sharedPref.edit()
                .putBoolean(CarrierPrefs.KEY_WIDGET_SHOW_TARGET_APP_ICON, isChecked)
            if (isChecked &&
                sharedPref.getString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, null).isNullOrBlank()
            ) {
                editor.putString(CarrierPrefs.KEY_WIDGET_TARGET_PACKAGE, packageName)
                updateWidgetTargetButton(widgetTargetButton, packageName)
            }
            editor.apply()
            CarrierWidgetProvider.updateAllWidgets(this)
            widgetTargetButton.visibility =
                if (isChecked || widgetClickGroup.checkedRadioButtonId == R.id.widget_click_open_selected_app) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
        }

        startupActionGroup.setOnCheckedChangeListener { _, checkedId ->
            val selectedAction = when (checkedId) {
                R.id.startup_action_open_floating -> CarrierPrefs.VALUE_STARTUP_OPEN_FLOATING
                else -> CarrierPrefs.VALUE_STARTUP_OPEN_SETTINGS
            }
            sharedPref.edit()
                .putString(CarrierPrefs.KEY_STARTUP_ACTION, selectedAction)
                .apply()
        }

        refreshOverlayPermissionUi()
        resetOverlayPromptButton.setOnClickListener {
            sharedPref.edit()
                .putBoolean(CarrierPrefs.KEY_OVERLAY_PROMPT_SUPPRESSED, false)
                .apply()
            pendingOverlayPrompt = !Settings.canDrawOverlays(this)
            if (pendingOverlayPrompt) {
                showOverlayPermissionPrompt(sharedPref)
            }
        }
        notificationPermissionButton.setOnClickListener {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
            startActivity(intent)
        }

        privacyPolicyButton.setOnClickListener {
            startActivity(
                Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(getString(R.string.privacy_policy_url))
                )
            )
        }

        startButton.text = if (hasOverlayPermission) {
            getString(R.string.start_floating_button)
        } else {
            getString(R.string.request_overlay_settings_button)
        }
        startButton.setOnClickListener {
            if (Settings.canDrawOverlays(this)) {
                startFloatingService()
                finish()
            } else {
                if (sharedPref.getBoolean(CarrierPrefs.KEY_OVERLAY_PROMPT_SUPPRESSED, false)) {
                    launchOverlaySettings()
                } else {
                    showOverlayPermissionPrompt(sharedPref, force = true)
                }
            }
        }
    }

    private fun showOverlayPermissionPrompt(
        sharedPref: android.content.SharedPreferences,
        force: Boolean = false
    ) {
        if (pendingOverlayPrompt || force) {
            pendingOverlayPrompt = false
            AlertDialog.Builder(this)
                .setTitle(getString(R.string.overlay_prompt_title))
                .setMessage(getString(R.string.overlay_prompt_message))
                .setCancelable(true)
                .setNegativeButton(getString(R.string.overlay_prompt_cancel)) { dialog, _ ->
                    dialog.dismiss()
                }
                .setNeutralButton(getString(R.string.overlay_prompt_dont_ask)) { dialog, _ ->
                    sharedPref.edit()
                        .putBoolean(CarrierPrefs.KEY_OVERLAY_PROMPT_SUPPRESSED, true)
                        .apply()
                    dialog.dismiss()
                }
                .setPositiveButton(getString(R.string.overlay_prompt_go_settings)) { dialog, _ ->
                    dialog.dismiss()
                    launchOverlaySettings()
                }
                .show()
        }
    }

    private fun launchOverlaySettings() {
        val overlayIntent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivityForResult(overlayIntent, REQUEST_CODE_OVERLAY_PERMISSION)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE_OVERLAY_PERMISSION) {
            if (Settings.canDrawOverlays(this)) {
                val sharedPref = getSharedPreferences(CarrierPrefs.PREF_FILE, Context.MODE_PRIVATE)
                showSettingsUi(sharedPref, true)
                findViewById<TextView>(R.id.subtitle_text).text =
                    getString(R.string.overlay_permission_granted_hint)
                if (isFloatingServiceRunning()) {
                    startFloatingService(action = FloatingViewService.ACTION_UPDATE_SETTINGS)
                }
            }
        }
    }

    private fun startFloatingService(action: String? = null) {
        val intent = Intent(this, FloatingViewService::class.java)
        if (action != null) {
            intent.action = action
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    private fun refreshOverlayPermissionUi() {
        val hasOverlayPermission = Settings.canDrawOverlays(this)
        val hasNotificationPermission = hasNotificationPermission()
        findViewById<View>(R.id.overlay_prompt_section)?.visibility =
            if (hasOverlayPermission && hasNotificationPermission) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.reset_overlay_prompt_button)?.visibility =
            if (hasOverlayPermission) View.GONE else View.VISIBLE
        findViewById<Button>(R.id.notification_permission_button)?.visibility =
            if (hasNotificationPermission) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.overlay_prompt_section_hint)?.text = when {
            !hasOverlayPermission && !hasNotificationPermission ->
                getString(R.string.both_permissions_section_hint)
            !hasNotificationPermission ->
                getString(R.string.notification_permission_section_hint)
            else ->
                getString(R.string.overlay_prompt_section_hint)
        }
        findViewById<Button>(R.id.start_service_button)?.text = if (hasOverlayPermission) {
            getString(R.string.start_floating_button)
        } else {
            getString(R.string.request_overlay_settings_button)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_NOTIFICATION_PERMISSION) {
            refreshOverlayPermissionUi()
        }
    }

    private fun refreshWidgetPhotoTapControls(settings: WidgetPhotoSettings) {
        val tapGroup = findViewById<RadioGroup>(R.id.widget_photo_tap_group) ?: return
        val hasActivePhoto = settings.visible &&
            settings.photos.any { WidgetPhotoImages.exists(this, it.id) }
        findViewById<View>(R.id.widget_photo_tap_inactive_text)?.visibility =
            if (hasActivePhoto) View.GONE else View.VISIBLE
        val autoButton = findViewById<android.widget.RadioButton>(R.id.widget_photo_tap_auto)
        val nextButton = findViewById<View>(R.id.widget_photo_tap_next)
        val targetButton = findViewById<Button>(R.id.widget_photo_target_app_button)
        autoButton.text = getString(
            if (settings.rotating) R.string.widget_photo_tap_auto_next
            else R.string.widget_photo_tap_auto_carrier
        )
        val hasMultiplePhotos = settings.photos.size > 1
        nextButton.visibility = if (hasMultiplePhotos) View.VISIBLE else View.GONE
        val effectiveTap = if (!hasMultiplePhotos && settings.tap == PhotoTap.NEXT) {
            PhotoTap.AUTO
        } else {
            settings.tap
        }
        isUpdatingPhotoTapUi = true
        when (effectiveTap) {
            PhotoTap.NEXT -> tapGroup.check(R.id.widget_photo_tap_next)
            PhotoTap.FLOATING -> tapGroup.check(R.id.widget_photo_tap_floating)
            PhotoTap.COPY -> tapGroup.check(R.id.widget_photo_tap_copy)
            PhotoTap.APP -> tapGroup.check(R.id.widget_photo_tap_selected_app)
            PhotoTap.NONE -> tapGroup.check(R.id.widget_photo_tap_none)
            PhotoTap.AUTO -> tapGroup.check(R.id.widget_photo_tap_auto)
        }
        isUpdatingPhotoTapUi = false
        val targetPackage = if (effectiveTap == PhotoTap.APP && settings.targetPackage.isNullOrBlank()) {
            val updated = settings.copy(tap = effectiveTap, targetPackage = packageName)
            WidgetPhotoStore.save(this, updated, WidgetPhotoStore.current(this))
            CarrierWidgetProvider.updateAllWidgets(this)
            packageName
        } else {
            settings.targetPackage
        }
        updateWidgetTargetButton(targetButton, targetPackage)
        targetButton.visibility = if (effectiveTap == PhotoTap.APP) View.VISIBLE else View.GONE
    }

    private fun updateWidgetTargetButton(button: Button, packageName: String?) {
        val selectedApp =
            packageName?.let { widgetLauncherApps().firstOrNull { app -> app.packageName == it } }
        button.text = selectedApp?.let { getString(R.string.widget_target_app_selected, it.label) }
            ?: getString(R.string.widget_target_app_choose)
    }

    private fun isFloatingServiceRunning(): Boolean = AppRuntimeState.isFloatingServiceRunning

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return
        }
        if (ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        ActivityCompat.requestPermissions(
            this,
            arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_CODE_NOTIFICATION_PERMISSION
        )
    }
}
