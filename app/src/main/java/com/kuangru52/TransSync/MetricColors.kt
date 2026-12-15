package com.kuangru52.transsync

import androidx.compose.ui.graphics.Color

/**
 * 数据指标配色 (MetricColors.kt)
 *
 * 【为什么单独做一层】：详情页原来只有"已下载/已上传"两格是彩色的（用的还是状态色），
 * 其余容量、分享率、做种数、时长、日期全是同一档白字，扫一眼区分不出哪格是哪类数据。
 *
 * 【规则】按"数据的种类"给色，而不是按位置给色，这样在列表、详情、以后的统计页里
 * 同一类数字永远是同一个颜色：
 * - 容量 → 靛蓝；分享率 → 语义色（越高越绿、低于 1 转橙红，一眼看出健康度）；
 * - 做种/下载/完成这类计数 → 紫；时长 → 青；日期 → 静谧的靛蓝灰；
 * - 路径 → 湖蓝（可点可复制的技术串）；Tracker 域名 → 直接沿用该站点的专属色。
 *
 * 深浅主题各一套亮度：深色提亮、浅色压深，保证在玻璃卡片上都能读。
 */
object MetricColors {

    private fun hsl(hue: Float, saturation: Float, lightness: Float): Color =
        Color.hsl(hue, saturation, lightness)

    private fun pair(hue: Float, sDark: Float, lDark: Float, sLight: Float, lLight: Float, isDark: Boolean): Color =
        if (isDark) hsl(hue, sDark, lDark) else hsl(hue, sLight, lLight)

    /** 容量：总大小、已下载、已上传里的"数字 + 单位" */
    fun size(isDark: Boolean): Color = pair(212f, 0.62f, 0.76f, 0.72f, 0.42f, isDark)

    /**
     * 分享率：< 1 橙红（入不敷出）、1~2 青（刚够本）、2~4 蓝绿、>= 4 翠绿（健康）。
     * 三个色相彼此隔得远，一眼能分出档位。
     */
    fun ratio(value: Float, isDark: Boolean): Color = when {
        value <= 0f -> pair(0f, 0.25f, 0.72f, 0.20f, 0.44f, isDark)
        value < 1f -> pair(14f, 0.80f, 0.70f, 0.78f, 0.44f, isDark)
        value < 2f -> pair(180f, 0.55f, 0.70f, 0.60f, 0.40f, isDark)
        value < 4f -> pair(160f, 0.55f, 0.68f, 0.62f, 0.38f, isDark)
        else -> pair(145f, 0.58f, 0.66f, 0.66f, 0.36f, isDark)
    }

    /** 群体计数：做种 / 下载 / 完成 */
    fun swarm(isDark: Boolean): Color = pair(268f, 0.52f, 0.78f, 0.58f, 0.46f, isDark)

    /** 时长：做种时间、预计剩余 */
    fun duration(isDark: Boolean): Color = pair(186f, 0.50f, 0.74f, 0.58f, 0.40f, isDark)

    /** 日期时间：三行时间戳，安静一点，不要抢过上面的数据 */
    fun date(isDark: Boolean): Color = pair(226f, 0.30f, 0.80f, 0.26f, 0.44f, isDark)

    /** 路径/域名这类可复制的技术串 */
    fun path(isDark: Boolean): Color = pair(199f, 0.55f, 0.76f, 0.62f, 0.40f, isDark)

    /**
     * 节点进度：>= 99% 绿（已齐）、>= 50% 青（过半）、>= 10% 蓝、其余橙（刚连上不久）。
     * 节点页扫一眼就能看出哪些是"供种的大爹"、哪些是刚进来的。
     */
    fun progress(value: Float, isDark: Boolean): Color = when {
        value >= 0.99f -> pair(145f, 0.58f, 0.66f, 0.66f, 0.36f, isDark)
        value >= 0.50f -> pair(178f, 0.55f, 0.70f, 0.62f, 0.40f, isDark)
        value >= 0.10f -> pair(212f, 0.62f, 0.76f, 0.72f, 0.42f, isDark)
        else -> pair(22f, 0.78f, 0.72f, 0.76f, 0.44f, isDark)
    }
}
