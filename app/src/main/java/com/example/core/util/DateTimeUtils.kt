package com.example.core.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

enum class DateFilterPreset(val label: String) {
    TODAY("Today"),
    YESTERDAY("Yesterday"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days"),
    CURRENT_MONTH("This Month"),
    PREVIOUS_MONTH("Last Month"),
    ALL_TIME("All Time"),
    CUSTOM("Custom")
}

data class DateRange(
    val startUtcMillis: Long,
    val endUtcMillis: Long
)

object DateTimeUtils {
    const val DEFAULT_TIMEZONE = "Asia/Kolkata"
    private const val MILLIS_PER_DAY = 86_400_000L

    fun resolveTimeZone(tzId: String?): TimeZone {
        if (tzId.isNullOrBlank()) return TimeZone.getTimeZone(DEFAULT_TIMEZONE)
        return TimeZone.getTimeZone(tzId)
    }

    fun formatDate(utcMillis: Long, tzId: String? = DEFAULT_TIMEZONE): String {
        val sdf = SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH)
        sdf.timeZone = resolveTimeZone(tzId)
        return sdf.format(Date(utcMillis))
    }

    fun formatTime(utcMillis: Long, tzId: String? = DEFAULT_TIMEZONE): String {
        val sdf = SimpleDateFormat("hh:mm a", Locale.ENGLISH)
        sdf.timeZone = resolveTimeZone(tzId)
        return sdf.format(Date(utcMillis))
    }

    fun formatDateTime(utcMillis: Long, tzId: String? = DEFAULT_TIMEZONE): String {
        val sdf = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH)
        sdf.timeZone = resolveTimeZone(tzId)
        return sdf.format(Date(utcMillis))
    }

    fun formatIsoDate(utcMillis: Long, tzId: String? = DEFAULT_TIMEZONE): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        sdf.timeZone = resolveTimeZone(tzId)
        return sdf.format(Date(utcMillis))
    }

    fun formatTimestampForFile(utcMillis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("UTC")
        return sdf.format(Date(utcMillis))
    }

    fun rangeForPreset(
        preset: DateFilterPreset,
        nowUtcMillis: Long = System.currentTimeMillis(),
        tzId: String? = DEFAULT_TIMEZONE,
        customStart: Long? = null,
        customEnd: Long? = null
    ): DateRange {
        val tz = resolveTimeZone(tzId)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowUtcMillis }

        fun startOfDay(c: Calendar): Long {
            val copy = c.clone() as Calendar
            copy.set(Calendar.HOUR_OF_DAY, 0)
            copy.set(Calendar.MINUTE, 0)
            copy.set(Calendar.SECOND, 0)
            copy.set(Calendar.MILLISECOND, 0)
            return copy.timeInMillis
        }

        fun endOfDay(c: Calendar): Long {
            val copy = c.clone() as Calendar
            copy.set(Calendar.HOUR_OF_DAY, 23)
            copy.set(Calendar.MINUTE, 59)
            copy.set(Calendar.SECOND, 59)
            copy.set(Calendar.MILLISECOND, 999)
            return copy.timeInMillis
        }

        return when (preset) {
            DateFilterPreset.TODAY -> DateRange(startOfDay(cal), endOfDay(cal))
            DateFilterPreset.YESTERDAY -> {
                val y = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
                DateRange(startOfDay(y), endOfDay(y))
            }
            DateFilterPreset.LAST_7_DAYS -> {
                val s = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -6) }
                DateRange(startOfDay(s), endOfDay(cal))
            }
            DateFilterPreset.LAST_30_DAYS -> {
                val s = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -29) }
                DateRange(startOfDay(s), endOfDay(cal))
            }
            DateFilterPreset.CURRENT_MONTH -> {
                val s = (cal.clone() as Calendar).apply { set(Calendar.DAY_OF_MONTH, 1) }
                DateRange(startOfDay(s), endOfDay(cal))
            }
            DateFilterPreset.PREVIOUS_MONTH -> {
                val s = (cal.clone() as Calendar).apply {
                    add(Calendar.MONTH, -1)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                val e = (s.clone() as Calendar).apply {
                    set(Calendar.DAY_OF_MONTH, getActualMaximum(Calendar.DAY_OF_MONTH))
                }
                DateRange(startOfDay(s), endOfDay(e))
            }
            DateFilterPreset.ALL_TIME -> DateRange(0L, Long.MAX_VALUE / 2)
            DateFilterPreset.CUSTOM -> {
                val s = customStart ?: startOfDay(cal)
                val e = customEnd ?: endOfDay(cal)
                DateRange(minOf(s, e), maxOf(s, e))
            }
        }
    }

    fun daysBetween(fromUtcMillis: Long, toUtcMillis: Long): Int {
        if (toUtcMillis <= fromUtcMillis) return 0
        return ((toUtcMillis - fromUtcMillis) / MILLIS_PER_DAY).toInt()
    }
}
