package com.origami.files.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object FileFormatters {
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val monthDayFormat = SimpleDateFormat("M月d日 HH:mm", Locale.getDefault())
    private val fullDateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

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
        seconds <= 0L -> "即将完成"
        seconds < 60L -> "剩余 ${seconds} 秒"
        seconds < 3600L -> "剩余 ${seconds / 60L} 分 ${seconds % 60L} 秒"
        else -> "剩余 ${seconds / 3600L} 小时 ${(seconds % 3600L) / 60L} 分"
    }

    fun formatRelativeDate(epochMs: Long, nowMs: Long = System.currentTimeMillis()): String {
        if (epochMs <= 0L) return "未知时间"
        val calNow = Calendar.getInstance().apply { timeInMillis = nowMs }
        val calTarget = Calendar.getInstance().apply { timeInMillis = epochMs }
        val diffMs = abs(nowMs - epochMs)
        return when {
            diffMs < 60_000L -> "刚刚"
            diffMs < 3_600_000L -> "${diffMs / 60_000L} 分钟前"
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) &&
                calNow.get(Calendar.DAY_OF_YEAR) == calTarget.get(Calendar.DAY_OF_YEAR) ->
                "今天 ${timeFormat.format(Date(epochMs))}"
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) &&
                calNow.get(Calendar.DAY_OF_YEAR) - calTarget.get(Calendar.DAY_OF_YEAR) == 1 ->
                "昨天 ${timeFormat.format(Date(epochMs))}"
            calNow.get(Calendar.YEAR) == calTarget.get(Calendar.YEAR) ->
                monthDayFormat.format(Date(epochMs))
            else -> fullDateFormat.format(Date(epochMs))
        }
    }

    fun formatFullDate(epochMs: Long): String {
        if (epochMs <= 0L) return "未知"
        return fullDateFormat.format(Date(epochMs))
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

    fun formatCount(count: Int): String = when {
        count >= 100_000 -> String.format(Locale.US, "%.1f万", count / 10_000f)
        else -> String.format(Locale.US, "%,d", count)
    }
}
