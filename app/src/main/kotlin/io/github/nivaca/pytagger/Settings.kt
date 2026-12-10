// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * La configuración de py-tagger: la versión de ID3v2 que se escribe en los
 * MP3, si se pide confirmar antes de guardar, si se conserva la fecha de
 * los archivos, y los últimos patrones de nombres usados (también el de
 * las carpetas).
 *
 * Se guarda en las preferencias de la app como JSON. Un valor que falte o
 * no sirva vuelve al de fábrica, sin error.
 */
package io.github.nivaca.pytagger

import android.content.Context
import org.json.JSONException
import org.json.JSONObject

data class Settings(
    // 3 o 4: ID3v2.3, lo que leen todos los reproductores, o 2.4
    val id3Version: Int = 3,
    val confirm: Boolean = true,
    val keepDates: Boolean = true,
    // the last patterns, for the next time
    val fromName: String = "%track% - %title%",
    val toName: String = "%track% - %title%",
    val folderName: String = "%albumartist% - %album%[ (%year%)]",
) {
    val options: Options get() = Options(id3Version = id3Version)

    fun toJson(): String = JSONObject().apply {
        put("id3_version", id3Version)
        put("confirm", confirm)
        put("keep_dates", keepDates)
        put("from_name", fromName)
        put("to_name", toName)
        put("folder_name", folderName)
    }.toString()

    companion object {
        /** The settings in TEXT; what is missing or wrong at its default. */
        fun fromJson(text: String?): Settings {
            val d = Settings()
            val o = try { JSONObject(text ?: return d) } catch (_: JSONException) { return d }
            fun bool(key: String, default: Boolean) = (o.opt(key) as? Boolean) ?: default
            fun str(key: String, default: String) = (o.opt(key) as? String)?.takeIf { it.isNotBlank() } ?: default
            val v = (o.opt("id3_version") as? Number)?.toInt()
            return Settings(
                id3Version = if (v == 3 || v == 4) v else d.id3Version,
                confirm = bool("confirm", d.confirm),
                keepDates = bool("keep_dates", d.keepDates),
                fromName = str("from_name", d.fromName),
                toName = str("to_name", d.toName),
                folderName = str("folder_name", d.folderName),
            )
        }
    }
}

/** The settings as the app keeps them, in its preferences. */
object Prefs {
    private fun prefs(context: Context) = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun get(context: Context): Settings = Settings.fromJson(prefs(context).getString("settings", null))

    fun put(context: Context, s: Settings) {
        prefs(context).edit().putString("settings", s.toJson()).apply()
    }
}
