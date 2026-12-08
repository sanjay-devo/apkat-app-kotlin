package com.apkat.app.utils

import android.text.format.DateUtils
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Locale-aware display helpers. DateFormat and DateUtils use the device's current locale and
 * timezone; timestamps themselves remain UTC epoch milliseconds in Firebase.
 */
object Formatters {
    fun dateTime(ms: Long?): String {
        if (ms == null || ms <= 0) return "—"
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
    }

    /** Uses Android's localized relative-time phrases instead of English-only abbreviations. */
    fun relative(ms: Long?, now: Long = System.currentTimeMillis()): String {
        if (ms == null || ms <= 0) return "—"
        if (ms > now) return dateTime(ms)
        return DateUtils.getRelativeTimeSpanString(
            ms,
            now,
            DateUtils.MINUTE_IN_MILLIS,
            DateUtils.FORMAT_ABBREV_RELATIVE,
        ).toString()
    }

    fun bytes(value: Long): String {
        if (value < 1024) return "$value B"
        val units = listOf("KB", "MB", "GB", "TB")
        var v = value.toDouble() / 1024
        var i = 0
        while (v >= 1024 && i < units.lastIndex) {
            v /= 1024; i++
        }
        return String.format(Locale.getDefault(), "%.1f %s", v, units[i])
    }

    fun enumLabel(value: String?): String =
        value?.lowercase()?.replace('_', ' ')?.replaceFirstChar { it.titlecase(Locale.getDefault()) } ?: "—"
}
