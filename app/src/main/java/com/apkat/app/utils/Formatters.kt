package com.apkat.app.utils

import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object Formatters {
    fun dateTime(ms: Long?): String {
        if (ms == null || ms <= 0) return "—"
        return DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(ms))
    }

    /** "Just now", "5 min ago", "3 h ago", otherwise an absolute date. */
    fun relative(ms: Long?, now: Long = System.currentTimeMillis()): String {
        if (ms == null || ms <= 0) return "Never"
        val diff = now - ms
        val minutes = abs(diff) / 60_000
        return when {
            diff < 0 && minutes >= 1 -> dateTime(ms)
            minutes < 1 -> "Just now"
            minutes < 60 -> "$minutes min ago"
            minutes < 24 * 60 -> "${minutes / 60} h ago"
            else -> dateTime(ms)
        }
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
