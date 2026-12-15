package com.kuangru52.transsync

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * Tracker 专属配色 (TrackerColors.kt)
 *
 * 【要解决的问题】：侧边栏的 Tracker 胶囊、列表卡片上的 Tracker 小标签、以及卡片本身的底色
 * 之前共用同一套灰蓝令牌，整屏看着很"素"，几十个站点也无法一眼区分。
 *
 * 【做法】：
 * - 用 Tracker 名字的稳定哈希取色相，同一个站点在任何界面、任何一次启动都是同一个颜色；
 * - 色相不是纯随机 0~360，而是从 12 个"上屏好看"的基准色相出发做 ±10° 抖动，
 *   避免抽到土黄/荧光绿这类在深色玻璃上发脏的区间；
 * - 只输出三种透明度层次（文字色 / 胶囊填充 / 卡片底色），由调用方决定用哪层，
 *   这样列表卡片和侧边栏胶囊天然是同一色系（用户要的"透明同色系"）。
 */
@Immutable
data class TrackerVisual(
    /** 文字与进度等小面积实色，深色主题下提亮、浅色主题下压深，保证对比度 */
    val text: Color,
    /** 胶囊底色（低透明度，让壁纸透上来） */
    val fill: Color,
    /** 胶囊描边 */
    val border: Color,
    /** 选中态胶囊底色 */
    val fillSelected: Color,
    /** 选中态描边 */
    val borderSelected: Color,
    /** 卡片底色（在 [AppPalette.card] 上叠一层同色系，透明度保持原样） */
    val cardTint: Color,
    /** 卡片描边（同色系，非常淡） */
    val cardBorder: Color,
)

object TrackerColors {

    /**
     * 12 个基准色相：靛蓝、紫罗兰、品红、玫红、朱红、橙、金、青绿、湖蓝、天蓝、青、蓝紫。
     * 刻意不含 70°~140° 的纯绿区间——那一段在深色半透明卡片上最容易显得脏。
     */
    private val BaseHues = floatArrayOf(
        222f, 262f, 292f, 320f, 344f, 8f,
        26f, 42f, 168f, 190f, 205f, 240f,
    )

    /** 名字 → 稳定哈希（不用 String.hashCode，避免不同 JDK 实现对空串/长串的差异） */
    private fun stableHash(name: String): Int {
        var h = 0x811C9DC5.toInt() // FNV-1a 32bit 偏移基
        for (ch in name) {
            h = h xor ch.code
            h *= 0x01000193
        }
        return h and 0x7FFFFFFF
    }

    private fun hueOf(name: String): Float {
        val h = stableHash(name)
        val base = BaseHues[h % BaseHues.size]
        // 同一基准色相上再抖 ±10°，让 30 多个站点之间也能拉开细微差别
        val jitter = ((h / BaseHues.size) % 5 - 2) * 5f
        return (base + jitter + 360f) % 360f
    }

    private fun hsl(name: String, saturation: Float, lightness: Float, alpha: Float = 1f): Color =
        Color.hsl(hueOf(name), saturation, lightness, alpha)

    /** 胶囊/标签的文字色：深色主题亮、浅色主题深，色相保持不变 */
    private fun textColor(name: String, isDark: Boolean): Color =
        if (isDark) hsl(name, 0.72f, 0.78f) else hsl(name, 0.68f, 0.36f)

    /** 实色（描边、选中态用） */
    private fun solid(name: String, isDark: Boolean): Color =
        if (isDark) hsl(name, 0.62f, 0.68f) else hsl(name, 0.70f, 0.46f)

    fun of(name: String, isDark: Boolean): TrackerVisual {
        val solidColor = solid(name, isDark)
        return TrackerVisual(
            text = textColor(name, isDark),
            fill = solidColor.copy(alpha = if (isDark) 0.18f else 0.14f),
            border = solidColor.copy(alpha = if (isDark) 0.34f else 0.28f),
            fillSelected = solidColor.copy(alpha = if (isDark) 0.32f else 0.22f),
            borderSelected = solidColor.copy(alpha = if (isDark) 0.85f else 0.80f),
            cardTint = solidColor,
            cardBorder = solidColor,
        )
    }

    /**
     * 把卡片底色往 Tracker 色相上混一点点（不改动原有 alpha，壁纸照样透上来）。
     * 深色主题混 13%、浅色主题混 8%，刚好"看得出是哪一家"，又不至于抢走标题。
     */
    fun tintCard(base: Color, name: String, isDark: Boolean): Color {
        if (name.isEmpty()) return base
        return blend(base, solid(name, isDark), if (isDark) 0.17f else 0.10f)
    }

    /** 卡片描边同色系，只是淡得多 */
    fun tintCardBorder(base: Color, name: String, isDark: Boolean): Color {
        if (name.isEmpty()) return base
        return blend(base, solid(name, isDark), if (isDark) 0.38f else 0.26f)
    }

    private fun blend(base: Color, over: Color, amount: Float): Color = Color(
        red = base.red + (over.red - base.red) * amount,
        green = base.green + (over.green - base.green) * amount,
        blue = base.blue + (over.blue - base.blue) * amount,
        alpha = base.alpha,
    )

    /**
     * 详情页分组卡（信息页那 4 张大卡）：湖蓝 / 青绿 / 玫紫 / 琥珀四个色相。
     *
     * 起始位置按 Tracker 名轮转，所以同一页里的 4 张卡一定是 4 个不同颜色，
     * 而不同站点打开时"第几张是什么颜色"又不一样，避免千篇一律。
     */
    private val SectionHues = floatArrayOf(205f, 168f, 320f, 33f)

    private fun sectionColor(name: String, index: Int, isDark: Boolean): Color {
        val hue = SectionHues[(stableHash(name) + index) % SectionHues.size]
        return Color.hsl(
            hue,
            if (isDark) 0.66f else 0.64f,
            if (isDark) 0.64f else 0.46f,
        )
    }

    fun sectionTint(base: Color, name: String, index: Int, isDark: Boolean): Color =
        blend(base, sectionColor(name, index, isDark), if (isDark) 0.22f else 0.12f)

    fun sectionBorder(base: Color, name: String, index: Int, isDark: Boolean): Color =
        blend(base, sectionColor(name, index, isDark), if (isDark) 0.42f else 0.30f)
}
