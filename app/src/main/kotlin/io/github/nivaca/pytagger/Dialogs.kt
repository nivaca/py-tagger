// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los diálogos de la ventana principal: los ajustes (la versión de ID3,
 * confirmar antes de guardar, conservar las fechas, el idioma), la ayuda,
 * las licencias y el «Acerca de».
 */
package io.github.nivaca.pytagger

import android.app.Activity
import android.app.AlertDialog
import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import android.text.method.LinkMovementMethod
import android.text.util.Linkify
import android.view.Gravity
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import java.util.Locale

object Dialogs {
    private fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun column(context: Context): Pair<ScrollView, LinearLayout> {
        val col = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = context.dp(20)
            setPadding(pad, context.dp(8), pad, context.dp(8))
        }
        return ScrollView(context).apply { addView(col) } to col
    }

    private fun label(col: LinearLayout, text: String): TextView = TextView(col.context).apply {
        this.text = text
        setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium)
        setPadding(0, col.context.dp(12), 0, 0)
        col.addView(this)
    }

    private fun help(col: LinearLayout, text: String): TextView = TextView(col.context).apply {
        this.text = text
        setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Small)
        alpha = 0.75f
        col.addView(this)
    }

    /** A box to tick, with its help behind an «ⓘ» at the end of the line. */
    private fun checkBox(col: LinearLayout, text: String, checked: Boolean, helpText: String): CheckBox {
        val context = col.context
        val box = CheckBox(context).apply { this.text = text; isChecked = checked }
        val mark = TextView(context).apply {
            this.text = "ⓘ"
            setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium)
            val pad = context.dp(12)
            setPadding(pad, pad, 0, pad)
        }
        col.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(box, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(mark)
        })
        val h = help(col, helpText)
        h.visibility = View.GONE
        mark.setOnClickListener { h.visibility = if (h.visibility == View.GONE) View.VISIBLE else View.GONE }
        return box
    }

    private fun spinner(col: LinearLayout, labels: List<String>, selected: Int): Spinner = Spinner(col.context).apply {
        adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, labels)
        setSelection(selected.coerceAtLeast(0))
        col.addView(this)
    }

    fun settings(activity: Activity) {
        val s = Prefs.get(activity)
        val (scroll, col) = column(activity)
        fun str(id: Int) = activity.getString(id)

        label(col, str(R.string.id3_version))
        val versions = listOf(3, 4)
        val versionBox = spinner(col, listOf(str(R.string.id3_23), str(R.string.id3_24)), versions.indexOf(s.id3Version))
        help(col, str(R.string.id3_help))

        val confirm = checkBox(col, str(R.string.confirm_setting), s.confirm, str(R.string.confirm_help))
        val dates = checkBox(col, str(R.string.keep_dates), s.keepDates, str(R.string.keep_dates_help))
        // Si Android no deja conservar las fechas, se dice ya aquí
        if (!Docs.mayKeepDates()) help(col, str(R.string.keep_dates_permission))

        // El idioma de esta app sola (Android 13 y posteriores)
        var languageBox: Spinner? = null
        val codes = listOf("", "en", "es")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            label(col, str(R.string.language))
            val manager = activity.getSystemService(LocaleManager::class.java)
            val now = manager.applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language ?: ""
            languageBox = spinner(col, listOf(str(R.string.language_system), "English", "Español"), codes.indexOf(now))
        }

        AlertDialog.Builder(activity).setTitle(R.string.settings).setView(scroll)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                Prefs.put(activity, Prefs.get(activity).copy(
                    id3Version = versions[versionBox.selectedItemPosition.coerceAtLeast(0)],
                    confirm = confirm.isChecked, keepDates = dates.isChecked))
                languageBox?.let { box ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val code = codes[box.selectedItemPosition]
                        val manager = activity.getSystemService(LocaleManager::class.java)
                        val now = manager.applicationLocales.takeIf { !it.isEmpty }?.get(0)?.language ?: ""
                        // (Android vuelve a abrir la ventana en el idioma nuevo)
                        if (code != now) manager.applicationLocales =
                            if (code.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList(Locale.forLanguageTag(code))
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

    fun help(activity: Activity) {
        val (scroll, col) = column(activity)
        col.addView(TextView(activity).apply {
            setText(R.string.help_text)
            setTextIsSelectable(true)
        })
        AlertDialog.Builder(activity).setTitle(R.string.help).setView(scroll)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    fun about(activity: Context) {
        val version = activity.packageManager.getPackageInfo(activity.packageName, 0).versionName ?: ""
        val text = TextView(activity).apply {
            val pad = activity.dp(20)
            setPadding(pad, pad / 2, pad, 0)
            text = "py-tagger · " + activity.getString(R.string.version, version) + "\n\n" +
                activity.getString(R.string.about_text) + "\n\n" +
                "Nicolas Vaughan <nicolasvaughan@proton.me>\n" + activity.getString(R.string.licence) + "\n\n" +
                "https://github.com/nivaca/py-tagger"
            Linkify.addLinks(this, Linkify.WEB_URLS or Linkify.EMAIL_ADDRESSES)
            movementMethod = LinkMovementMethod.getInstance()
        }
        AlertDialog.Builder(activity).setTitle(R.string.about).setView(text)
            .setPositiveButton(android.R.string.ok, null).show()
    }

    /** What the APK carries from others, with the full text of each licence. */
    fun licences(activity: Context) {
        val items = Licenses.components.map { c ->
            c.name + (if (c.version.isNotEmpty()) " " + c.version else "") + "\n" + c.holder + " · " + c.license
        }
        AlertDialog.Builder(activity).setTitle(R.string.licences)
            .setItems(items.toTypedArray()) { _, which ->
                val c = Licenses.components[which]
                val body = c.files.joinToString("\n\n") { f ->
                    activity.assets.open(f).bufferedReader().use { Licenses.reflow(it.readText()) }
                }
                val (scroll, col) = column(activity)
                col.addView(TextView(activity).apply {
                    text = c.url + "\n\n" + body
                    setTextIsSelectable(true)
                    Linkify.addLinks(this, Linkify.WEB_URLS)
                })
                AlertDialog.Builder(activity).setTitle(c.name).setView(scroll)
                    .setPositiveButton(android.R.string.ok, null).show()
            }
            .setPositiveButton(android.R.string.ok, null).show()
    }
}
