package com.kuangru52.transsync

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.TextFieldColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/**
 * 全应用统一配色令牌 (AppPalette.kt)
 *
 * 【为什么要集中定义】：
 * 之前每个界面各自写 `if (isDark) Color(0xFFxxxxxx) else Color(0xFFyyyyyy)`，同一类颜色散落成
 * 三四套近似值（蓝色就有 #1D88E3 / #00B0FF / #2196F3 / #42A5F5 / #0090FF 五种），深浅主题的灰阶
 * 也不成体系，整体看起来"发脏、发艳"。这里把颜色收敛成一套语义令牌：
 *
 * - 品牌色只有一个主色 [accent]（靛蓝）与其软色 [accentSoft]，不再混用荧光青蓝；
 * - 文字分三级（[textPrimary] / [textSecondary] / [textTertiary]），保证层次而不杂乱；
 * - 状态色用低饱和版本（下载/做种/暂停/错误/校验），避免 Material 2014 原色的刺眼感；
 * - 卡片与描边在深色下靠"深墨蓝 + 极淡白描边"，浅色下靠"高透白 + 极淡墨描边"，不再用 #E0E0E0 这种脏灰。
 */
@Immutable
data class AppPalette(
    val isDark: Boolean,
    // ---- 表面 ----
    /** 普通卡片/面板底色（半透明，让壁纸透上来） */
    val card: Color,
    /** 更实的卡片底色（弹窗、需要挡光的区域） */
    val cardStrong: Color,
    /** 被选中卡片的底色 */
    val cardSelected: Color,
    /** 常规描边 */
    val border: Color,
    /** 强调描边（选中态、聚焦态） */
    val borderStrong: Color,
    /** 小胶囊/标签底色 */
    val chip: Color,
    /** 小胶囊/标签描边 */
    val chipBorder: Color,
    /** 分隔线 */
    val divider: Color,
    // ---- 文字 ----
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    // ---- 品牌 ----
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    /** 主色低透明度底（选中行、命中高亮） */
    val accentSurface: Color,
    // ---- 状态 ----
    val statusDownloading: Color,
    val statusSeeding: Color,
    val statusPaused: Color,
    val statusError: Color,
    val statusVerifying: Color,
    /** 进度条未完成部分 */
    val trackInactive: Color,
)

private val DarkPalette = AppPalette(
    isDark = true,
    card = Color(0xA3101721),
    cardStrong = Color(0xF2141C28),
    cardSelected = Color(0x2E5B8DFF),
    border = Color(0x1FFFFFFF),
    borderStrong = Color(0x3D5B8DFF),
    chip = Color(0x8C1E2836),
    chipBorder = Color(0x24FFFFFF),
    divider = Color(0x1FFFFFFF),
    textPrimary = Color(0xFFE8EEF6),
    textSecondary = Color(0xFF95A5B8),
    textTertiary = Color(0xFF6B7C90),
    accent = Color(0xFF5B8DFF),
    accentSoft = Color(0xFF9DBAFF),
    onAccent = Color(0xFFFFFFFF),
    accentSurface = Color(0x295B8DFF),
    statusDownloading = Color(0xFF5B8DFF),
    statusSeeding = Color(0xFF35C88A),
    statusPaused = Color(0xFF7A8899),
    statusError = Color(0xFFFF6B6B),
    statusVerifying = Color(0xFFF2B33D),
    trackInactive = Color(0x26FFFFFF),
)

private val LightPalette = AppPalette(
    isDark = false,
    card = Color(0xD9FFFFFF),
    cardStrong = Color(0xF7FFFFFF),
    cardSelected = Color(0x1F2F6BF0),
    border = Color(0x140E1620),
    borderStrong = Color(0x332F6BF0),
    chip = Color(0xD9EEF2F8),
    chipBorder = Color(0x1A0E1620),
    divider = Color(0x140E1620),
    textPrimary = Color(0xFF111A26),
    textSecondary = Color(0xFF5A6B7D),
    textTertiary = Color(0xFF8A99AA),
    accent = Color(0xFF2F6BF0),
    accentSoft = Color(0xFF6E96F5),
    onAccent = Color(0xFFFFFFFF),
    accentSurface = Color(0x142F6BF0),
    statusDownloading = Color(0xFF2F6BF0),
    statusSeeding = Color(0xFF16A06A),
    statusPaused = Color(0xFF8A99AA),
    statusError = Color(0xFFE14B4B),
    statusVerifying = Color(0xFFC4820A),
    trackInactive = Color(0x1F0E1620),
)

/** 供 Composable 内部取色（同一主题下返回同一实例，引用稳定，不会引起多余重组） */
@Composable
fun appPalette(isDark: Boolean = isSystemInDarkTheme()): AppPalette =
    remember(isDark) { if (isDark) DarkPalette else LightPalette }

/** 供非 Composable 场景（如预览、工具函数）取色 */
fun appPaletteOf(isDark: Boolean): AppPalette = if (isDark) DarkPalette else LightPalette

/**
 * 输入框统一配色。
 * 原先每个 OutlinedTextField 都手抄一份六行 `if (isDark) Color(0xFF1D88E3) else Color(0xFF00B0FF)`，
 * 全项目抄了十几次，改色时极易漏。这里收口成一处。
 */
@Composable
fun outlinedFieldColors(palette: AppPalette): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = palette.accent,
    unfocusedBorderColor = palette.border,
    focusedLabelColor = palette.accent,
    unfocusedLabelColor = palette.textTertiary,
    focusedTextColor = palette.textPrimary,
    unfocusedTextColor = palette.textPrimary,
    cursorColor = palette.accent,
    focusedContainerColor = Color.Transparent,
    unfocusedContainerColor = Color.Transparent,
)
