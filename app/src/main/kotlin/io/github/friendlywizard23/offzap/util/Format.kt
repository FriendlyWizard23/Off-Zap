package io.github.friendlywizard23.offzap.util

import java.text.DateFormat
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale

/** Formatting of sizes, counts and dates for the user interface. */
object Format {

    fun bytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes / 1024.0
        var unit = 0
        while (value >= 1024 && unit < units.size - 1) {
            value /= 1024
            unit++
        }
        val pattern = if (value < 10) "%.1f %s" else "%.0f %s"
        return String.format(Locale.getDefault(), pattern, value, units[unit])
    }

    fun count(value: Long): String = NumberFormat.getIntegerInstance().format(value)

    fun count(value: Int): String = count(value.toLong())

    /** "5 messages", "1 message". */
    fun plural(value: Long, one: String, many: String): String = "${count(value)} ${if (value == 1L) one else many}"

    fun plural(value: Int, one: String, many: String): String = plural(value.toLong(), one, many)

    fun time(timestamp: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(timestamp))

    fun date(timestamp: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(timestamp))

    fun dateTime(timestamp: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(timestamp))

    /** Date of a chat-list entry: time today, "Yesterday", the weekday this week, else the date. */
    fun listDate(timestamp: Long, now: Long = System.currentTimeMillis()): String {
        val zone = ZoneId.systemDefault()
        val day = Instant.ofEpochMilli(timestamp).atZone(zone).toLocalDate()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return when {
            day == today -> time(timestamp)
            day == today.minusDays(1) -> "Yesterday"
            day.isAfter(today.minusDays(7)) && !day.isAfter(today) ->
                day.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
            else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(Locale.getDefault()).format(day)
        }
    }

    /** Label of the date separator in a chat. */
    fun dayLabel(day: LocalDate, today: LocalDate = LocalDate.now()): String = when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.getDefault()).format(day)
    }

    fun dayOf(timestamp: Long): LocalDate = Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()).toLocalDate()
}
