package com.example.ui.components

import android.icu.text.SimpleDateFormat
import android.icu.util.Calendar
import android.icu.util.ULocale
import com.example.data.local.AsrLanguageMode
import com.example.export.AgentPromptFormatter
import java.util.Date
import java.util.Locale

private val persianLocale = ULocale("fa_IR@calendar=persian")

/** Shows Latin digits as Persian ones. For labels only, never for prompt text. */
fun String.toPersianDigits(): String = buildString(length) {
    for (ch in this@toPersianDigits) append(if (ch in '0'..'9') '۰' + (ch - '0') else ch)
}

fun Int.toPersianDigits(): String = toString().toPersianDigits()

fun durationLabel(durationMs: Long): String =
    AgentPromptFormatter.formatDuration(durationMs).toPersianDigits()

fun megabytesLabel(bytes: Long): String =
    "${String.format(Locale.US, "%.0f", bytes / (1024.0 * 1024.0)).toPersianDigits()} مگابایت"

/** Heading for the day a report was last changed: today, yesterday, or a Solar Hijri date. */
fun dayLabel(timeMs: Long, nowMs: Long = System.currentTimeMillis()): String {
    val day = Calendar.getInstance(persianLocale).apply { timeInMillis = timeMs }
    val now = Calendar.getInstance(persianLocale).apply { timeInMillis = nowMs }
    fun Calendar.isSameDayAs(other: Calendar) =
        get(Calendar.YEAR) == other.get(Calendar.YEAR) &&
            get(Calendar.DAY_OF_YEAR) == other.get(Calendar.DAY_OF_YEAR)

    if (day.isSameDayAs(now)) return "امروز"
    val sameYear = day.get(Calendar.YEAR) == now.get(Calendar.YEAR)
    now.add(Calendar.DAY_OF_YEAR, -1)
    if (day.isSameDayAs(now)) return "دیروز"
    val pattern = if (sameYear) "EEEE d MMMM" else "d MMMM y"
    return SimpleDateFormat(pattern, persianLocale).format(Date(timeMs))
}

fun timeLabel(timeMs: Long): String =
    SimpleDateFormat("HH:mm", persianLocale).format(Date(timeMs)).toPersianDigits()

val AsrLanguageMode.shortLabel: String
    get() = when (this) {
        AsrLanguageMode.PERSIAN -> "فارسی"
        AsrLanguageMode.ENGLISH -> "English"
        AsrLanguageMode.BILINGUAL -> "هر دو"
    }
