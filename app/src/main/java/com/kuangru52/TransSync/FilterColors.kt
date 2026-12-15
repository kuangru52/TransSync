package com.kuangru52.transsync

import androidx.compose.ui.graphics.Color

/**
 * 抽屉分类配色 (FilterColors.kt)
 *
 * 【为什么单独做一层】：抽屉里那张统计卡原来是一整片黑底白字，七个分类长得一模一样，
 * 扫一眼分不出"哪个是下载、哪个是错误"，和已经上了色的 Tracker 胶囊、信息页指标卡也不搭。
 *
 * 【规则】按语义给色，不做随机：
 * - 全部 → 靛蓝（和主色调一致，表示"整体"）；
 * - 正在下载 → 天蓝、正在做种 → 翠绿（沿用列表里下/上的颜色，跨页面一致）；
 * - 已暂停 → 低饱和灰蓝（停下来就该安静）、活动中 → 青绿（有流量在跑）；
 * - 未活动 → 紫、错误 → 红（只有出错才用红，避免满屏警报）。
 *
 * 深浅主题各一套亮度：深色提亮、浅色压深，保证压在玻璃卡片上都能读。
 */
object FilterColors {

    private fun hsl(hue: Float, saturation: Float, lightness: Float): Color =
        Color.hsl(hue, saturation, lightness)

    private fun pair(hue: Float, sDark: Float, lDark: Float, sLight: Float, lLight: Float, isDark: Boolean): Color =
        if (isDark) hsl(hue, sDark, lDark) else hsl(hue, sLight, lLight)

    /** 按抽屉分类 key（与 TorrentListViewModel 的 filter 字符串一致）取色。 */
    fun status(key: String, isDark: Boolean): Color = when (key) {
        "Downloading" -> pair(205f, 0.70f, 0.72f, 0.75f, 0.44f, isDark)
        "Seeding" -> pair(150f, 0.50f, 0.66f, 0.60f, 0.38f, isDark)
        "Paused" -> pair(215f, 0.18f, 0.72f, 0.20f, 0.48f, isDark)
        "Active" -> pair(172f, 0.55f, 0.68f, 0.60f, 0.38f, isDark)
        "Inactive" -> pair(268f, 0.45f, 0.76f, 0.52f, 0.48f, isDark)
        "Error" -> pair(355f, 0.70f, 0.70f, 0.75f, 0.46f, isDark)
        else -> pair(226f, 0.55f, 0.72f, 0.60f, 0.44f, isDark) // All
    }

    /**
     * 按抽屉里真正选中的 filter 字符串取色（含 tracker:xxx / label:xxx 前缀）。
     * 列表页顶栏标题、详情页等处复用，保证"侧边栏是什么颜色，顶栏就是什么颜色"。
     */
    fun forFilter(filter: String, isDark: Boolean): Color = when {
        filter.startsWith("tracker:") -> TrackerColors.of(filter.substringAfter("tracker:"), isDark).text
        else -> status(filter, isDark)
    }

    /** 选中行的底色 / 描边：同色系的低透明度，和 Tracker 胶囊保持同一套观感。 */
    fun rowFill(key: String, isDark: Boolean, selected: Boolean): Color {
        val base = status(key, isDark)
        return when {
            selected -> base.copy(alpha = if (isDark) 0.22f else 0.16f)
            else -> Color.Transparent
        }
    }

    fun rowBorder(key: String, isDark: Boolean, selected: Boolean): Color =
        if (selected) status(key, isDark).copy(alpha = if (isDark) 0.45f else 0.35f) else Color.Transparent
}
