// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * Los textos que se arman con datos: el nombre de cada campo, la línea que
 * describe un archivo («MP3 · 44,1 kHz · estéreo · 320 kb/s · 3:25»), las
 * duraciones, los tamaños y los tipos de imagen.
 */
package io.github.nivaca.pytagger

import android.content.Context
import java.util.Locale

object Text {
    fun comma(context: Context) = context.resources.configuration.locales[0].language == "es"

    /** The name of FIELD on the screen. */
    fun label(context: Context, field: Field): String = context.getString(when (field) {
        Field.TITLE -> R.string.field_title
        Field.ARTIST -> R.string.field_artist
        Field.ALBUM -> R.string.field_album
        Field.ALBUM_ARTIST -> R.string.field_album_artist
        Field.DATE -> R.string.field_date
        Field.TRACK -> R.string.field_track
        Field.TRACK_TOTAL -> R.string.field_track_total
        Field.DISC -> R.string.field_disc
        Field.DISC_TOTAL -> R.string.field_disc_total
        Field.GENRE -> R.string.field_genre
        Field.COMMENT -> R.string.field_comment
        Field.COMPOSER -> R.string.field_composer
        Field.LYRICIST -> R.string.field_lyricist
        Field.CONDUCTOR -> R.string.field_conductor
        Field.GROUPING -> R.string.field_grouping
        Field.BPM -> R.string.field_bpm
        Field.LABEL -> R.string.field_label
        Field.COPYRIGHT -> R.string.field_copyright
        Field.ISRC -> R.string.field_isrc
        Field.ENCODED_BY -> R.string.field_encoded_by
        Field.LYRICS -> R.string.field_lyrics
    })

    /** "3:25", or "1:02:03" past an hour. */
    fun duration(seconds: Double): String {
        val s = Math.round(seconds)
        return if (s >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        else String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    /** "4.2 MB" (or "4,2 MB"). */
    fun size(context: Context, bytes: Long): String {
        val (v, unit) = when {
            bytes >= 1L shl 30 -> bytes / 1073741824.0 to "GB"
            bytes >= 1L shl 20 -> bytes / 1048576.0 to "MB"
            bytes >= 1L shl 10 -> bytes / 1024.0 to "KB"
            else -> return "$bytes\u00a0B"
        }
        // espacio duro: el número y la unidad no se separan al partir la línea
        val s = String.format(Locale.ROOT, "%.1f\u00a0%s", v, unit)
        return if (comma(context)) s.replace('.', ',') else s
    }

    /** "44.1 kHz". */
    private fun rate(context: Context, rate: Int): String {
        val k = if (rate % 1000 == 0) (rate / 1000).toString() else String.format(Locale.ROOT, "%.1f", rate / 1000.0)
        return (if (comma(context)) k.replace('.', ',') else k) + "\u00a0kHz"
    }

    /** What FILE is: "FLAC · 44.1 kHz · 16 bits · stereo · 3:25 · 21.3 MB". */
    fun info(context: Context, file: TagFile, bytes: Long): String {
        val parts = mutableListOf(file.format.label)
        val i = file.info
        if (i != null) {
            if (i.rate > 0) parts += rate(context, i.rate)
            if (i.bits > 0) parts += context.getString(R.string.bits_n, i.bits)
            when (i.channels) {
                0 -> {}
                1 -> parts += context.getString(R.string.mono)
                2 -> parts += context.getString(R.string.stereo)
                else -> parts += context.getString(R.string.channels_n, i.channels)
            }
            // (la tasa de bits dice poco en los formatos sin pérdida)
            if (i.bitrate > 0 && file.format != Format.FLAC) parts += "${i.bitrate} kb/s"
            if (i.seconds > 0) parts += duration(i.seconds)
        }
        if (bytes > 0) parts += size(context, bytes)
        return parts.joinToString(" · ")
    }

    /** The name of picture TYPE ("Front cover"). */
    fun pictureType(context: Context, type: Int): String {
        val names = context.resources.getStringArray(R.array.picture_types)
        return names.getOrNull(type) ?: names[0]
    }

    /** A picture in one line: "Front cover · JPEG · 600 × 600 · 84.2 KB". */
    fun picture(context: Context, p: Picture): String {
        val (w, h, _) = Images.size(p.data)
        val parts = mutableListOf(pictureType(context, p.type))
        if (p.mime.isNotEmpty()) parts += p.mime.substringAfter('/').uppercase()
        if (w > 0) parts += "$w × $h"
        parts += size(context, p.data.size.toLong())
        if (p.description.isNotEmpty()) parts += "«${p.description}»"
        return parts.joinToString(" · ")
    }
}
