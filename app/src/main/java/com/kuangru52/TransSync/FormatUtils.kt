package com.kuangru52.transsync

import java.util.Locale
import kotlin.math.log10
import kotlin.math.pow

/**
 * 数据格式化工具类 (FormatUtils.kt)
 *
 * 【作用与功能】：
 * - 提供全应用统一的数据格式化静态工具函数；
 * - [formatSize]：自动将 Byte 字节数转换为 B, KB, MB, GB, TB, PB 等最适单位；
 * - [formatSpeed]：自动将 B/s 传输速率转换为 KB/s 或 MB/s 格式；
 * - [formatDate] / [formatTorrentTitle]：提供时间戳格式化与种子标题清洗显示。
 */
object FormatUtils {
    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB", "PB", "EB")
        val digitGroups = (log10(bytes.toDouble()) / log10(1024.0)).toInt().coerceAtMost(units.size - 1)
        return String.format(
            Locale.US,
            "%.1f %s",
            bytes / 1024.0.pow(digitGroups.toDouble()),
            units[digitGroups],
        )
    }

    fun formatSpeed(rateBytesPerSec: Double): String {
        if (rateBytesPerSec <= 0) return "0\u00A0KB/s"
        val kbs = rateBytesPerSec / 1024.0
        return if (kbs < 1024) {
            String.format(Locale.US, "%.1f\u00A0KB/s", kbs)
        } else {
            String.format(Locale.US, "%.1f\u00A0MB/s", kbs / 1024.0)
        }
    }

    fun formatDate(epochSeconds: Long): String {
        if (epochSeconds <= 0) return "--"
        return dateFormatter.get()?.format(java.util.Date(epochSeconds * 1000L)) ?: "--"
    }

    // SimpleDateFormat 不是线程安全的，又不能每次调用都新建（列表里会被反复调用）
    private val dateFormatter = object : ThreadLocal<java.text.SimpleDateFormat>() {
        override fun initialValue() = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
    }

    /**
     * 秒 → 人类可读时长。详情页里"做种时间"和"预计剩余"原来是两份几乎一样的除法和拼串。
     *
     * @param withSeconds 短时长是否带秒（ETA 需要精确到秒，做种时间不需要）
     */
    fun formatDuration(seconds: Long, withSeconds: Boolean = false): String {
        if (seconds <= 0) return "--"
        val days = seconds / 86_400
        val hours = (seconds % 86_400) / 3_600
        val minutes = (seconds % 3_600) / 60
        val secs = seconds % 60
        return when {
            days > 0 -> "${days}d ${hours}h ${minutes}m"
            hours > 0 -> if (withSeconds) "${hours}h ${minutes}m ${secs}s" else "${hours}h ${minutes}m"
            minutes > 0 -> if (withSeconds) "${minutes}m ${secs}s" else "${minutes}m"
            else -> if (withSeconds) "${secs}s" else "${minutes}m"
        }
    }

    /**
     * 格式化种子标题，增强排版可读性：
     * 1. 遇到点号 '.' 允许自然折行 (在 '.' 后面插入 \u200B 零宽空格作为自然断点)
     * 2. 保护 x265, x264, WEB-DL, BluRay, H.265 等专业词汇不被拆断显示
     */
    fun formatTorrentTitle(title: String): String {
        if (title.isEmpty()) return title
        val formatted = title
            .replace("WEB-DL", "WEB\u2011DL", ignoreCase = true)
            .replace("WEB-RIP", "WEB\u2011RIP", ignoreCase = true)
            .replace("HQ-WEB", "HQ\u2011WEB", ignoreCase = true)
            .replace("H.265", "H\u2024265", ignoreCase = true)
            .replace("H.264", "H\u2024264", ignoreCase = true)

        return formatted.replace(".", ".\u200B")
    }
}
