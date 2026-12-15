package com.kuangru52.transsync

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * 种子列表项卡片组件 (TorrentItemCard.kt)
 *
 * 【作用与功能】：
 * 种子列表中单个种子任务的 3D 液态玻璃卡片视图，包含以下控件与视觉呈现：
 * 1. 种子标题与状态行：展示种子洗化标题（支持隐私模式遮罩）、Tracker 名称标签以及暂停/校验/下载/做种状态图标与颜色；
 * 2. 数据与速率行：展示种子文件大小、分享率、实时下载速率 (↓) 与上传速率 (↑)；
 * 3. 膨胀节点水管进度条 ([WaterPipeProgressBar])：独创挤压变粗百分比膨胀节点水管进度条，实现无缝融合；
 * 4. 交互：支持单击查看详情、长按调出多选控制胶囊或单击复选框勾选。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TorrentItemCard(
    torrent: Torrent,
    isSelected: Boolean,
    isTrackerBlurEnabled: Boolean,
    isTrackerRevealed: (String) -> Boolean = { false },
    isSelectionMode: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleStatus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val isPaused = torrent.status == 0
    // 标题洗化只跟名字有关，没必要每次重组都重新解析
    val displayTitle = remember(torrent.name) { FormatUtils.formatTorrentTitle(torrent.name) }

    val statusColor = when {
        (torrent.error != 0) || ((torrent.errorString.isNotEmpty()) && (!torrent.errorString.contains("none", ignoreCase = true))) -> palette.statusError
        ((torrent.status == 1) || (torrent.status == 2)) -> palette.statusVerifying
        torrent.status == 0 -> palette.statusPaused
        torrent.percentDone >= 1.0 -> palette.statusSeeding
        else -> palette.statusDownloading
    }

    val primaryTextColor = palette.textPrimary
    val secondaryTextColor = palette.textSecondary

    // 卡片底色按 Tracker 色系上色：同一个站点在侧边栏胶囊、卡片小标签、卡片底色上是一致的颜色。
    // 只覆盖"这一张卡片"自己，壁纸透上来的透明度保持不变。
    val trackerVisual = remember(torrent.trackerName, isDark) {
        TrackerColors.of(torrent.trackerName, isDark)
    }
    val tintedCardBg = remember(torrent.trackerName, isDark, palette.card) {
        TrackerColors.tintCard(palette.card, torrent.trackerName, isDark)
    }
    val tintedCardBorder = remember(torrent.trackerName, isDark, palette.border) {
        TrackerColors.tintCardBorder(palette.border, torrent.trackerName, isDark)
    }
    val cardBgColor = if (isSelected) palette.cardSelected else tintedCardBg
    val cardBorderColor = if (isSelected) palette.borderStrong else tintedCardBorder

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(12.dp),
        color = cardBgColor,
        border = BorderStroke(1.dp, cardBorderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 1. 左侧状态圆形按钮（多选模式下变成勾选指示，避免"选中了却看不出来"）
            if (isSelectionMode) {
                SelectionIndicator(
                    isSelected = isSelected,
                    accentColor = palette.accent,
                    inactiveColor = palette.textTertiary,
                ) {
                    onClick()
                }
            } else {
                val iconRes = if (isPaused) R.drawable.ic_play else R.drawable.ic_pause
                val iconTint = trackerVisual.text

                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(trackerVisual.fill)
                        .border(1.dp, trackerVisual.border, CircleShape)
                        .clickable { onToggleStatus() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = if (isPaused) stringResource(R.string.card_action_start) else stringResource(R.string.card_action_pause),
                        tint = iconTint,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // 2. 右侧所有元素列
            Column(
                modifier = Modifier.weight(1f),
            ) {
                // 1) 种子标题 (在点号 '.' 处自然换行，保证 x265, WEB-DL, BluRay 词汇完整不拆断)
                Text(
                    text = displayTitle,
                    style = TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        lineBreak = LineBreak.Paragraph,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(modifier = Modifier.height(0.dp))

                // 2) 体积与 Tracker 行
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp),
                ) {
                    Text(
                        text = torrent.displaySize,
                        style = TextStyle(
                            fontSize = 12.sp,
                            lineHeight = 12.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            color = secondaryTextColor,
                        ),
                    )

                    if (torrent.trackerName.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        // 隐私模式下的打码判断放在这个最内层组件里读取，
                        // 这样展开/收起任意一个 tracker 只会让对应的小胶囊重组，不会牵动整张卡片。
                        TrackerTag(
                            name = torrent.trackerName,
                            isTrackerBlurEnabled = isTrackerBlurEnabled,
                            isRevealed = { isTrackerRevealed(torrent.trackerName) },
                            visual = trackerVisual,
                        )
                    }

                    HrTagCapsule(torrent = torrent, secondaryTextColor = secondaryTextColor)

                    Spacer(modifier = Modifier.weight(1f))

                    Text(
                        text = torrent.displayDownloadSpeed,
                        style = TextStyle(
                            fontSize = 12.sp,
                            lineHeight = 12.sp,
                            fontWeight = FontWeight.Bold,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            color = secondaryTextColor,
                        ),
                    )
                }

                if ((torrent.error != 0) && (torrent.errorString.isNotEmpty())) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = torrent.errorString,
                        fontSize = 12.sp,
                        color = palette.statusError,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // 3) 上传统计与上传速度行
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp),
                ) {
                    Text(
                        text = torrent.displayStats,
                        style = TextStyle(
                            fontSize = 11.sp,
                            lineHeight = 11.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            color = secondaryTextColor,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )

                    Text(
                        text = torrent.displayUploadSpeed,
                        style = TextStyle(
                            fontSize = 12.sp,
                            lineHeight = 12.sp,
                            platformStyle = PlatformTextStyle(includeFontPadding = false),
                            color = secondaryTextColor,
                        ),
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                // 4) 水管挤压变粗节点样式的动态进度条 (1:1 还原手绘图纸)
                WaterPipeProgressBar(
                    progressPromille = torrent.displayProgress,
                    statusColor = statusColor,
                    isDark = isDark,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/**
 * 单个 Tracker 小胶囊：隐私模式下按需打码。
 * isRevealed 只在最内层求值，避免一个 tracker 显形牵动整张卡片重组。
 */
@Composable
private fun TrackerTag(
    name: String,
    isTrackerBlurEnabled: Boolean,
    isRevealed: () -> Boolean,
    visual: TrackerVisual,
) {
    val shouldBlur = isTrackerBlurEnabled && !isRevealed()

    Box(
        modifier = Modifier
            .height(18.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(visual.fill)
            .border(1.dp, visual.border, RoundedCornerShape(100.dp))
            .then(if (shouldBlur) Modifier.blur(6.dp) else Modifier)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = name,
            style = TextStyle(
                fontSize = 11.sp,
                lineHeight = 11.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                color = visual.text,
            ),
        )
    }
}

/** 多选模式下左侧的勾选指示圆点 */
@Composable
private fun SelectionIndicator(
    isSelected: Boolean,
    accentColor: Color,
    inactiveColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (isSelected) accentColor else Color.Transparent)
            .border(1.dp, if (isSelected) accentColor else inactiveColor, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = stringResource(R.string.card_a11y_selected),
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 水管挤压变粗节点样式的动态进度条组件：
 * - 左侧：较粗的实心激活水管 (3.5dp)
 * - 中间：被挤压变粗的膨胀节点 (15dp 高度，实心色块包裹纯白粗体百分比)
 * - 右侧：较细的未完成水管 (1.5dp)
 * - 没有任何线条穿过百分比节点，100% 还原手绘图纸细节！
 */
@Composable
private fun WaterPipeProgressBar(
    progressPromille: Int,
    statusColor: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = appPalette(isDark)
    val fraction = (progressPromille / 1000f).coerceIn(0f, 1f)
    val inactiveColor = palette.trackInactive
    val percentText = remember(progressPromille) { String.format(Locale.US, "%.1f", progressPromille / 10f) }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 左侧较粗的激活水管
        if (fraction > 0f) {
            Box(
                modifier = Modifier
                    .weight(fraction.coerceAtLeast(0.001f))
                    .height(3.5.dp)
                    .background(statusColor, RoundedCornerShape(topStart = 100.dp, bottomStart = 100.dp))
                    .offset(x = 1.dp),
            )
        }

        // 中间水管被挤压变粗的膨胀节点 (实心 statusColor 色块，包裹纯白粗体百分比)
        Box(
            modifier = Modifier
                .wrapContentWidth()
                .height(15.dp)
                .background(statusColor, RoundedCornerShape(100.dp))
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = percentText,
                style = TextStyle(
                    fontSize = 10.sp,
                    lineHeight = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    color = palette.onAccent,
                ),
            )
        }

        // 右侧较细的未完成水管 (1.5dp)
        if (fraction < 1f) {
            Box(
                modifier = Modifier
                    .weight((1f - fraction).coerceAtLeast(0.001f))
                    .height(1.5.dp)
                    .background(inactiveColor, RoundedCornerShape(topEnd = 100.dp, bottomEnd = 100.dp))
                    .offset(x = (-1).dp),
            )
        }
    }
}

@Composable
fun HrTagCapsule(
    torrent: Torrent,
    secondaryTextColor: Color,
) {
    // H&R 的存在性与剩余时长全部来自 TorrentCompletionRules，这里只负责显示
    if (TorrentCompletionRules.requiredHours(torrent.labels) == null) return

    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val hrBgColor = palette.accentSurface
    val hrStrokeColor = palette.borderStrong
    val hrTextColor = if (isDark) palette.accentSoft else palette.accent

    Spacer(modifier = Modifier.width(8.dp))

    if (torrent.percentDone < 1.0) {
        HrCapsule(
            text = "H&R",
            textColor = secondaryTextColor,
            bgColor = hrBgColor,
            strokeColor = hrStrokeColor,
            bold = false,
        )
        return
    }

    val remainingMs = TorrentCompletionRules.remainingMillis(torrent)
        ?: return
    val bufferMs = TorrentCompletionRules.GRACE_MILLIS

    when {
        remainingMs <= -bufferMs -> Icon(
            painter = painterResource(id = R.drawable.ic_done),
            contentDescription = stringResource(R.string.cd_hr_cleared),
            tint = Color.Unspecified,
            modifier = Modifier.size(18.dp),
        )

        remainingMs > 0 -> {
            val totalMins = remainingMs / (60 * 1000L)
            val hrs = totalMins / 60
            val mins = totalMins % 60
            val text = if (hrs >= 24) {
                val days = hrs / 24
                val h = hrs % 24
                "${days}d ${h}h"
            } else {
                "${hrs}h ${mins}m"
            }
            HrCapsule(text = text, textColor = hrTextColor, bgColor = hrBgColor, strokeColor = hrStrokeColor)
        }

        else -> {
            val totalSecs = (bufferMs + remainingMs).coerceAtLeast(0L) / 1000L
            val text = String.format(Locale.US, "%02d:%02d", totalSecs / 60, totalSecs % 60)
            HrCapsule(text = text, textColor = hrTextColor, bgColor = hrBgColor, strokeColor = hrStrokeColor)
        }
    }
}

/** H&R 胶囊的统一外观，三个分支原来各抄了一份同样的 Box + Text。 */
@Composable
private fun HrCapsule(
    text: String,
    textColor: Color,
    bgColor: Color,
    strokeColor: Color,
    bold: Boolean = true,
) {
    Box(
        modifier = Modifier
            .height(18.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(bgColor)
            .border(1.dp, strokeColor, RoundedCornerShape(100.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = TextStyle(
                fontSize = 11.sp,
                lineHeight = 11.sp,
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                color = textColor,
                fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            ),
        )
    }
}

@Preview(name = "下载中 - 浅色模式", showBackground = true)
@Composable
fun TorrentItemCard_Downloading_Preview() {
    MaterialTheme {
        Box(modifier = Modifier.padding(12.dp)) {
            TorrentItemCard(
                torrent = Torrent(
                    id = 1,
                    name = "Jumanji.The.Next.Level.2026.2160p.HQ.WEB-DL.mkv",
                    totalSize = 44238000000L,
                    percentDone = 0.605,
                    rateDownload = 1200000L,
                    rateUpload = 450000L,
                    status = 4,
                    displayProgress = 605,
                    displaySize = "26.7 GB / 44.2 GB",
                    displayDownloadSpeed = "1.2 MB/s ↓",
                    displayUploadSpeed = "450 KB/s ↑",
                    displayStats = "已上传 160.0 GB (分享率 6.04)",
                    trackerName = "Google",
                ),
                isSelected = false,
                isTrackerBlurEnabled = false,
                onClick = {},
                onLongClick = {},
                onToggleStatus = {},
            )
        }
    }
}

@Preview(name = "做种中 - 深色模式", showBackground = true)
@Composable
fun TorrentItemCard_Seeding_Preview() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .background(Color(0xFF0E141D))
                .padding(12.dp),
        ) {
            TorrentItemCard(
                torrent = Torrent(
                    id = 2,
                    name = "Inception.2010.1080p.BluRay.x264.mkv",
                    totalSize = 15400000000L,
                    percentDone = 1.0,
                    rateDownload = 0L,
                    rateUpload = 850000L,
                    status = 6,
                    displayProgress = 1000,
                    displaySize = "14.3 GB",
                    displayDownloadSpeed = "0 B/s ↓",
                    displayUploadSpeed = "850 KB/s ↑",
                    displayStats = "已上传 45.2 GB (分享率 3.16)",
                    trackerName = "Google",
                ),
                isSelected = false,
                isTrackerBlurEnabled = false,
                onClick = {},
                onLongClick = {},
                onToggleStatus = {},
            )
        }
    }
}

@Preview(name = "多选选中状态", showBackground = true)
@Composable
fun TorrentItemCard_Selected_Preview() {
    MaterialTheme {
        Box(modifier = Modifier.padding(12.dp)) {
            TorrentItemCard(
                torrent = Torrent(
                    id = 3,
                    name = "Avatar.The.Way.of.Water.2022.2160p.UHD.mkv",
                    totalSize = 68000000000L,
                    percentDone = 0.35,
                    status = 4,
                    displayProgress = 350,
                    displaySize = "23.8 GB / 68.0 GB",
                    displayDownloadSpeed = "4.5 MB/s ↓",
                    displayUploadSpeed = "1.2 MB/s ↑",
                    displayStats = "已上传 12.0 GB (分享率 0.50)",
                    trackerName = "Google",
                ),
                isSelected = true,
                isTrackerBlurEnabled = false,
                isSelectionMode = true,
                onClick = {},
                onLongClick = {},
                onToggleStatus = {},
            )
        }
    }
}
