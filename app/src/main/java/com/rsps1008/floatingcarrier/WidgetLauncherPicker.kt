package com.rsps1008.floatingcarrier

import android.content.Intent
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ListView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged

internal data class WidgetLauncherApp(val packageName: String, val label: String)

internal fun AppCompatActivity.widgetLauncherApps(): List<WidgetLauncherApp> {
    val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return packageManager.queryIntentActivities(launcher, 0).mapNotNull { result ->
        result.activityInfo?.packageName?.let { WidgetLauncherApp(it, result.loadLabel(packageManager).toString()) }
    }.distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
}

internal fun AppCompatActivity.showWidgetLauncherPicker(select: (String) -> Unit) {
    val apps = widgetLauncherApps()
    val view: View = layoutInflater.inflate(R.layout.dialog_widget_target_app_picker, null)
    val search = view.findViewById<EditText>(R.id.widget_target_app_search_input)
    val list = view.findViewById<ListView>(R.id.widget_target_app_list)
    var filtered = apps
    val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, apps.map { it.label }.toMutableList())
    list.adapter = adapter
    search.doAfterTextChanged { value ->
        val query = value.toString().trim()
        filtered = apps.filter { it.label.contains(query, ignoreCase = true) ||
            it.packageName.contains(query, ignoreCase = true) }
        adapter.clear()
        adapter.addAll(filtered.map { it.label })
    }
    val dialog = AlertDialog.Builder(this).setTitle(R.string.widget_target_app_dialog_title)
        .setView(view).setNegativeButton(android.R.string.cancel, null).create()
    list.setOnItemClickListener { _, _, position, _ ->
        filtered.getOrNull(position)?.let { select(it.packageName) }
        dialog.dismiss()
    }
    dialog.show()
}
