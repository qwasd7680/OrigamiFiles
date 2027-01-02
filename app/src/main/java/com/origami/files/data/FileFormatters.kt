package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object FileFormatters {
    private fun activeLocale(): Locale = AppStrings.activeLocale()
    private fun timeFormat() = SimpleDateFormat("HH:mm", activeLocale())
    private fun monthDayFormat(): SimpleDateFormat {
        val pattern = AppStrings.get(R.string.fmt_month_day_pattern).ifEmpty { "MMM d HH:mm" }
        return SimpleDateFormat(pattern, activeLocale())
    }
    private fun fullDateFormat() = SimpleDateFormat("yyyy-MM-dd HH:mm", activeLocale())

    data class ByteDisplay(val number: String, val unit: String)

    fun splitBytes(bytes: Long): ByteDisplay {
        val safe = bytes.coerceAtLeast(0L).toDouble()
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        val tb = gb * 1024.0
        return when {
            safe >= tb -> ByteDisplay(String.format(Locale.US, "%.2f", safe / tb), "TB")
            safe >= gb -> ByteDisplay(String.format(Locale.US, if (safe >= 100 * gb) "%.0f" else "%.1f", safe / gb), "GB")
            safe >= mb -> ByteDisplay(String.format(Locale.US, if (safe >= 100 * mb) "%.0f" else "%.1f", safe / mb), "MB")
            safe >= kb -> ByteDisplay(String.format(Locale.US, "%.0f", safe / kb), "KB")
            else -> ByteDisplay(bytes.coerceAtLeast(0L).toString(), "B")
        }
    }

    fun formatBytes(bytes: Long): String {
        val split = splitBytes(bytes)
        return "${split.number} ${split.unit}"
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 B/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatDuration(durationMs: Long): String {
        val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun formatEta(seconds: Long): String = when {
        seconds <= 0L -> AppStrings.get(R.string.fmt_eta_soon)
        seconds < 60L -> AppStrings.get(R.string.fmt_eta_sec, seconds)
        seconds < 3600L -> AppStrings.get(R.string.fmt_eta_min_sec, seconds / 60L, seconds % 60L)
        else -> AppStrings.get(R.string.fmt_eta_hr_min, seconds / 3600L, (seconds % 3600L) / 60L)
    }

    fun formatRelativeDate(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0L) return AppStrings.get(R.string.fmt_unknown_time)
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val calTarget = Calendar.getInstance().apply { timeInMillis = epochMs }
        if (epochMs > nowMs) return fullDateFormat().format(Date(epochMs))
        val diffMs = nowMs - epochMs
        val yesterday = (calNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return when {
            diffMs < 60_000L -> AppStrings.get(R.string.fmt_just_now)
            diffMs < 3_600_000L -> AppStrings.get(R.string.fmt_minutes_ago, diffMs / 60_000L)
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) &&
                calNow.get(Calendar.DAY_OF_YEAR) == calTarget.get(Calendar.DAY_OF_YEAR) ->
                AppStrings.get(R.string.fmt_today_time, timeFormat().format(Date(epochMs)))
            yesterday.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) &&
                yesterday.get(Calendar.DAY_OF_YEAR) == calTarget.get(Calendar.DAY_OF_YEAR) ->
                AppStrings.get(R.string.fmt_yesterday_time, timeFormat().format(Date(epochMs)))
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) ->
                monthDayFormat().format(Date(epochMs))
            else -> fullDateFormat().format(Date(epochMs))
        }
    }

    fun formatFullDate(epochMs: Long): String {
        if (epochMs <= 0L) return AppStrings.get(R.string.common_unknown)
        return fullDateFormat().format(Date(epochMs))
    }

    /**
     * Truncates long filenames in the middle while always preserving the extension.
     */
    fun middleEllipsis(name: String, maxChars: Int = 24): String {
        if (name.length <= maxChars || maxChars < 8) return name
        val dotIndex = name.lastIndexOf('.')
        if (dotIndex in 1 until name.length - 1 && name.length - dotIndex <= 8) {
            val ext = name.substring(dotIndex)
            val base = name.substring(0, dotIndex)
            val remaining = maxChars - ext.length - 1
            if (remaining >= 4) {
                val head = (remaining * 0.65f).toInt().coerceAtLeast(2)
                val tail = (remaining - head).coerceAtLeast(1)
                return "${base.take(head)}…${base.takeLast(tail)}$ext"
            }
        }
        val head = (maxChars * 0.6f).toInt().coerceAtLeast(3)
        val tail = (maxChars - head - 1).coerceAtLeast(2)
        return "${name.take(head)}…${name.takeLast(tail)}"
    }

    /**
     * Group names that would look identical after middle truncation. For exact
     * duplicates the parent matters, otherwise expose the differing token.
     */
    internal fun distinctNameHints(items: List<FileItem>): Map<String, String> = buildMap {
        val groups = items.groupBy { middleEllipsis(it.name, maxChars = 14) }
        for (group in groups.values) {
            if (group.size < 2) continue
            val counts = group.groupingBy { it.name }.eachCount()
            val prefix = counts.keys.reduce { a, b -> a.commonPrefixWith(b) }
            val suffix = counts.keys.reduce { a, b -> a.commonSuffixWith(b) }
            val separators = " _-./()（）[]【】"
            val tokenStart = prefix.indexOfLast { it in separators } + 1
            val tokenEnd = suffix.indexOfFirst { it in separators }.let { if (it < 0) suffix.length else it }
            for (file in group) {
                if (counts.getValue(file.name) > 1) {
                    put(file.path, file.path.substringBeforeLast('/').ifBlank { "/" })
                    continue
                }
                val end = (file.name.length - suffix.length).coerceAtLeast(prefix.length)
                val token = file.name.substring(tokenStart, (end + tokenEnd).coerceAtMost(file.name.length))
                val difference = file.name.substring(prefix.length, end)
                val hint = if (token.length in 1..12) token else difference
                if (hint.isNotBlank()) put(file.path, hint)
            }
        }
    }

    fun formatCount(count: Int): String {
        val locale = activeLocale()
        val lang = locale.language.lowercase(Locale.US)
        return when {
            count >= 100_000 && (lang == "zh" || lang == "ja") ->
                AppStrings.get(R.string.fmt_count_10k, count / 10_000f)
            count >= 100_000 ->
                String.format(Locale.US, "%.0fK", count / 1_000f)
            else -> String.format(Locale.US, "%,d", count)
        }
    }
}
