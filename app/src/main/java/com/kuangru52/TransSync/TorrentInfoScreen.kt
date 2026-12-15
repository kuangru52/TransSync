package com.kuangru52.transsync

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Popup
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

/**
 * 种子概览与文件树详情 Compose 界面 (TorrentInfoScreen.kt)
 *
 * 【作用与功能】：
 * 展示单个种子全面属性信息的卡片式详情界面，包含以下 UI 控件与交互功能：
 * 1. 种子标题与文件树卡片：包含种子长标题与 [TorrentFileTreeView] 递归树状文件目录结构，支持文件夹展开/折叠、多级缩进与长按拷贝；
 * 2. 数据统计 2x3 网格卡片 ([InfoGridCell])：展示总大小、分享率、已下载/进度、已上传、做种/下载/完成集群数与做种时长；
 * 3. 路径与 Tracker 配置卡片：展示保存路径（带修改按钮与剪贴板复制）、Tracker 域名列表（带编辑按钮）与 H&R 考核通过状态；
 * 4. 时间与状态卡片：展示预计剩余时间 (ETA)、添加日期、完成日期及最后活动时间。
 */
@android.annotation.SuppressLint("NewApi")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentInfoScreen(
    torrent: Torrent?,
    modifier: Modifier = Modifier,
    rpcUrl: String = "",
    user: String = "",
    pass: String = "",
    onRefresh: () -> Unit = {},
    backdropLayer: GraphicsLayer? = null,
    boxPositionInRoot: Offset = Offset.Zero,
    errorMessage: String? = null,
    isRefreshing: Boolean = false,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    var isFileTreeExpanded by remember { mutableStateOf(value = false) }

    // 弹窗状态管理
    var showRenameDialogState by remember { mutableStateOf(false) }
    var showSetLocationDialogState by remember { mutableStateOf(false) }
    var showEditTrackersDialogState by remember { mutableStateOf(false) }
    var showSetHrDialogState by remember { mutableStateOf(false) }

    val palette = appPalette(isDark)
    val cardBgColor = palette.card
    val primaryTextColor = palette.textPrimary
    val secondaryTextColor = palette.textSecondary
    val accentColor = palette.accent

    val copyToClipboard = { label: String, text: String ->
        if (text.isNotEmpty()) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = android.content.ClipData.newPlainText(label, text)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(context, context.getString(R.string.msg_copied), Toast.LENGTH_SHORT).show()
        }
    }

    val samplePreviewTorrent = remember {
        Torrent(
            id = 1,
            name = "Jumanji.The.Next.Level.2026.2160p.HQ.WEB-DL.mkv",
            totalSize = 44238000000L,
            percentDone = 0.605,
            rateDownload = 1200000L,
            rateUpload = 450000L,
            status = 4,
            downloadDir = "/downloads/movies",
            uploadRatio = 6.04,
            downloadedEver = 26700000000L,
            uploadedEver = 160000000000L,
            secondsSeeding = 186400,
            trackerName = "Google",
            trackers = listOf(Tracker(announce = "https://www.google.com/announce")),
            trackerStats = listOf(TrackerStats(announce = "https://www.google.com/announce", seederCount = 42, leecherCount = 5, downloadCount = 120, hasScraped = true)),
        )
    }

    val activeTorrent = if ((torrent == null) && LocalInspectionMode.current) {
        samplePreviewTorrent
    } else {
        torrent
    }

    // 信息页四张分组卡各用一套色系（湖蓝 / 青绿 / 玫紫 / 琥珀），按 Tracker 名轮转起点：
    // 同一页必然四色不同，不同站点打开时排布又不一样。透明度沿用 palette.card，壁纸仍然透得上来。
    val trackerTextColor = remember(isDark, activeTorrent?.trackerName) {
        TrackerColors.of(activeTorrent?.trackerName.orEmpty(), isDark).text
    }
    val sectionTints = remember(isDark, activeTorrent?.trackerName) {
        val key = activeTorrent?.trackerName.orEmpty()
        List(4) { index ->
            TrackerColors.sectionTint(palette.card, key, index, isDark) to
                TrackerColors.sectionBorder(palette.border, key, index, isDark)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (activeTorrent == null) {
            if (errorMessage != null) {
                // 首屏加载失败：给出原因和重试入口，而不是一直转圈
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = errorMessage,
                            fontSize = 14.sp,
                            color = secondaryTextColor,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = onRefresh) {
                            Text(stringResource(R.string.action_retry))
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = accentColor)
                }
            }
        } else {
            val pullState = rememberPullToRefreshState()
            PullToRefreshBox(
                isRefreshing = isRefreshing,
                onRefresh = onRefresh,
                state = pullState,
                indicator = {
                    PullToRefreshDefaults.Indicator(
                        state = pullState,
                        isRefreshing = isRefreshing,
                        modifier = Modifier.align(Alignment.TopCenter),
                        containerColor = cardBgColor,
                        color = accentColor,
                    )
                },
                modifier = Modifier.fillMaxSize(),
            ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                contentPadding = PaddingValues(top = 64.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. 卡片 1: 种子名称与 1:1 复刻原版的递归树状文件结构
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = sectionTints[0].first,
                        border = BorderStroke(1.dp, sectionTints[0].second)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { isFileTreeExpanded = !isFileTreeExpanded },
                                verticalAlignment = Alignment.Top,
                            ) {
                                Text(
                                    text = FormatUtils.formatTorrentTitle(activeTorrent.name),
                                    style = TextStyle(
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryTextColor,
                                        lineBreak = LineBreak.Paragraph
                                    ),
                                    modifier = Modifier.weight(1f),
                                )
                                // 让"可展开文件树"这件事一眼可见，不然标题看着只是普通文字
                                if (!activeTorrent.files.isNullOrEmpty()) {
                                    Icon(
                                        imageVector = if (isFileTreeExpanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                        contentDescription = if (isFileTreeExpanded) stringResource(R.string.info_collapse_file_tree) else stringResource(R.string.info_expand_file_tree),
                                        tint = secondaryTextColor,
                                        modifier = Modifier
                                            .padding(start = 4.dp)
                                            .size(20.dp),
                                    )
                                }
                            }

                            if (isFileTreeExpanded && !activeTorrent.files.isNullOrEmpty()) {
                                Spacer(modifier = Modifier.height(12.dp))
                                TorrentFileTreeView(
                                    files = activeTorrent.files,
                                    primaryTextColor = primaryTextColor,
                                    secondaryTextColor = secondaryTextColor
                                )
                            }
                        }
                    }
                }

                // 2. 卡片 2: 2x3 网格统计卡片
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = sectionTints[1].first,
                        border = BorderStroke(1.dp, sectionTints[1].second)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                InfoGridCell(stringResource(R.string.info_label_total_size), FormatUtils.formatSize(activeTorrent.totalSize), secondaryTextColor, MetricColors.size(isDark), Modifier.weight(1f))
                                InfoGridCell(stringResource(R.string.info_label_ratio), String.format(Locale.US, "%.2f", activeTorrent.uploadRatio), secondaryTextColor, MetricColors.ratio(activeTorrent.uploadRatio.toFloat(), isDark), Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                val percent = (activeTorrent.percentDone * 100).toInt()
                                InfoGridCell(stringResource(R.string.info_label_downloaded), "${FormatUtils.formatSize(activeTorrent.downloadedEver)} ($percent%)", secondaryTextColor, palette.statusDownloading, Modifier.weight(1f))
                                InfoGridCell(stringResource(R.string.info_label_uploaded), FormatUtils.formatSize(activeTorrent.uploadedEver), secondaryTextColor, palette.statusSeeding, Modifier.weight(1f))
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                val trackerStat = activeTorrent.trackerStats?.firstOrNull { (it.hasScraped) || (it.seederCount > 0) || (it.leecherCount > 0) || (it.downloadCount > 0) }
                                    ?: activeTorrent.trackerStats?.firstOrNull()

                                val seeders = trackerStat?.seederCount ?: -1
                                val leechers = trackerStat?.leecherCount ?: -1
                                val completed = trackerStat?.downloadCount ?: -1

                                val swarmText = if ((seeders >= 0) && (leechers >= 0)) {
                                    if (completed >= 0) "$seeders / $leechers / $completed" else "$seeders / $leechers / --"
                                } else {
                                    "-- / -- / --"
                                }

                                val seedTimeText = FormatUtils.formatDuration(activeTorrent.secondsSeeding)

                                InfoGridCell(stringResource(R.string.info_label_swarm), swarmText, secondaryTextColor, MetricColors.swarm(isDark), Modifier.weight(1f))
                                InfoGridCell(stringResource(R.string.info_label_seed_time), seedTimeText, secondaryTextColor, MetricColors.duration(isDark), Modifier.weight(1f))
                            }
                        }
                    }
                }

                // 3. 卡片 3: 保存位置与 Tracker 列表卡片
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = sectionTints[2].first,
                        border = BorderStroke(1.dp, sectionTints[2].second)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            // 下载目录行
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(stringResource(R.string.info_label_download_dir), fontSize = 12.sp, color = secondaryTextColor, modifier = Modifier.width(90.dp))
                                Text(
                                    text = activeTorrent.downloadDir ?: "",
                                    fontSize = 13.sp,
                                    color = MetricColors.path(isDark),
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { copyToClipboard("downloadDir", activeTorrent.downloadDir ?: "") }
                                )
                                IconButton(
                                    onClick = { showSetLocationDialogState = true },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_file_open),
                                        contentDescription = stringResource(R.string.info_action_change_location),
                                        tint = secondaryTextColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            // Tracker 行 (仅显示有效域名，若有多个 Tracker 自动分多行展示)
                            val noneTextForTracker = stringResource(R.string.info_value_none)
                            val displayTrackerDomain = remember(activeTorrent, noneTextForTracker) {
                                val realTrackers = activeTorrent.trackers?.mapNotNull {
                                    if (it.announce.isNotBlank() && !it.announce.startsWith("**") && !it.announce.contains("[DHT]") && !it.announce.contains("[PeX]") && !it.announce.contains("[LSD]")) it.announce else null
                                } ?: emptyList()

                                val realStatsTrackers = activeTorrent.trackerStats?.mapNotNull {
                                    if (it.announce.isNotBlank() && !it.announce.startsWith("**") && !it.announce.contains("[DHT]") && !it.announce.contains("[PeX]") && !it.announce.contains("[LSD]")) it.announce else null
                                } ?: emptyList()

                                val allAnnounces = (realTrackers + realStatsTrackers).distinct()
                                if (allAnnounces.isNotEmpty()) {
                                    allAnnounces.asSequence().map { announce ->
                                        try {
                                            val uri = java.net.URI(announce)
                                            uri.host ?: announce.substringAfter("://").substringBefore("/").substringBefore(":")
                                        } catch (_: Exception) {
                                            announce.substringAfter("://").substringBefore("/").substringBefore(":")
                                        }
                                    }.distinct().joinToString("\n")
                                } else {
                                    noneTextForTracker
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Text("Tracker", fontSize = 12.sp, color = secondaryTextColor, modifier = Modifier.width(90.dp))
                                Text(
                                    text = displayTrackerDomain,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    // 域名用这个站点的专属色，和侧边栏胶囊、列表卡片是同一色系
                                    color = trackerTextColor,
                                    lineHeight = 18.sp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { copyToClipboard("tracker", displayTrackerDomain) }
                                )
                                IconButton(
                                    onClick = { showEditTrackersDialogState = true },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_edit),
                                        contentDescription = stringResource(R.string.info_action_edit_tracker),
                                        tint = secondaryTextColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            // H&R 考核行 (点击调起 H&R 考核修改弹窗)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showSetHrDialogState = true },
                            ) {
                                HrStatusInfoRow(torrent = activeTorrent, secondaryTextColor = secondaryTextColor, primaryTextColor = primaryTextColor)
                            }

                            // 错误信息行 (如果有错误)
                            if (activeTorrent.error != 0 && activeTorrent.errorString.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(stringResource(R.string.info_label_error), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = palette.statusError, modifier = Modifier.width(90.dp))
                                    Text(
                                        text = activeTorrent.errorString,
                                        fontSize = 13.sp,
                                        color = palette.statusError,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // 4. 卡片 4: 预计剩余、H&R 考核与日期状态卡片
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = sectionTints[3].first,
                        border = BorderStroke(1.dp, sectionTints[3].second)
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            val etaText = when {
                                activeTorrent.percentDone >= 1.0 -> stringResource(R.string.info_value_completed)
                                activeTorrent.eta == null || activeTorrent.eta < 0L -> stringResource(R.string.info_value_unknown)
                                activeTorrent.eta == 0L -> stringResource(R.string.info_value_completed)
                                else -> FormatUtils.formatDuration(activeTorrent.eta, withSeconds = true)
                            }

                            InfoRow(stringResource(R.string.info_label_eta), etaText, secondaryTextColor, if (activeTorrent.percentDone >= 1.0) palette.statusSeeding else if ((activeTorrent.eta ?: -1L) > 0L) MetricColors.duration(isDark) else primaryTextColor)
                            InfoRow(stringResource(R.string.info_label_added_date), FormatUtils.formatDate(activeTorrent.addedDate), secondaryTextColor, MetricColors.date(isDark))
                            InfoRow(stringResource(R.string.info_label_done_date), if (activeTorrent.doneDate > 0) FormatUtils.formatDate(activeTorrent.doneDate) else stringResource(R.string.info_value_incomplete), secondaryTextColor, if (activeTorrent.doneDate > 0) MetricColors.date(isDark) else secondaryTextColor)
                            InfoRow(stringResource(R.string.info_label_last_activity), if (activeTorrent.activityDate > 0) FormatUtils.formatDate(activeTorrent.activityDate) else stringResource(R.string.info_value_inactive), secondaryTextColor, if (activeTorrent.activityDate > 0) MetricColors.date(isDark) else secondaryTextColor)
                        }
                    }
                }
            }
            } // PullToRefreshBox
        }

        // 1. 重命名统一弹窗
        if (showRenameDialogState && activeTorrent != null) {
            RenameTorrentDialog(
                targetTorrent = activeTorrent,
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                boxPositionInRoot = boxPositionInRoot,
                onDismiss = { showRenameDialogState = false },
                onSuccess = onRefresh,
            )
        }

        // 2. 设置保存位置统一弹窗
        if (showSetLocationDialogState && activeTorrent != null) {
            SetLocationDialog(
                torrents = listOf(activeTorrent),
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                boxPositionInRoot = boxPositionInRoot,
                onDismiss = { showSetLocationDialogState = false },
                onSuccess = onRefresh,
            )
        }

        // 3. 编辑 Tracker 统一弹窗
        if (showEditTrackersDialogState && activeTorrent != null) {
            EditTrackersDialog(
                torrent = activeTorrent,
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                boxPositionInRoot = boxPositionInRoot,
                onDismiss = { showEditTrackersDialogState = false },
                onSuccess = onRefresh,
            )
        }

        // 4. 设置 H&R 考核统一弹窗
        if (showSetHrDialogState && activeTorrent != null) {
            SetHrDialog(
                torrents = listOf(activeTorrent),
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                boxPositionInRoot = boxPositionInRoot,
                onDismiss = { showSetHrDialogState = false },
                onSuccess = onRefresh,
            )
        }
    }
}

/**
 * 1:1 复刻原版 TorrentFileAdapter 的多级递归树状节点结构组件
 */
data class FileNodeItem(
    val name: String,
    val isFolder: Boolean,
    val level: Int,
    val length: Long = 0,
    val bytesCompleted: Long = 0,
    val children: MutableList<FileNodeItem> = mutableListOf()
)

data class FlatFileNodeItem(
    val node: FileNodeItem,
    val currentPath: String,
    val isExpanded: Boolean
)

fun buildFileTree(files: List<TorrentFile>): List<FileNodeItem> {
    val root = FileNodeItem("", true, -1)
    for (file in files) {
        val parts = file.name.split("/")
        var currentNode = root
        for (i in parts.indices) {
            val part = parts[i]
            val isLast = i == parts.size - 1
            var child = currentNode.children.find { it.name == part }
            if (child == null) {
                child = FileNodeItem(
                    name = part,
                    isFolder = !isLast,
                    level = i,
                    length = if (isLast) file.length else 0,
                    bytesCompleted = if (isLast) file.bytesCompleted else 0
                )
                currentNode.children.add(child)
            }
            currentNode = child
        }
    }
    return root.children
}

fun flattenTreeNodes(
    nodes: List<FileNodeItem>,
    expandedPaths: Set<String>,
    parentPath: String = "",
    result: MutableList<FlatFileNodeItem> = mutableListOf()
): List<FlatFileNodeItem> {
    val sortedNodes = nodes.sortedBy { !it.isFolder }
    for (node in sortedNodes) {
        val currentPath = if (parentPath.isEmpty()) node.name else "$parentPath/${node.name}"
        val isExpanded = expandedPaths.contains(currentPath)
        result.add(FlatFileNodeItem(node, currentPath, isExpanded))
        if (node.isFolder && isExpanded && node.children.isNotEmpty()) {
            flattenTreeNodes(node.children, expandedPaths, currentPath, result)
        }
    }
    return result
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TorrentFileTreeView(
    files: List<TorrentFile>,
    primaryTextColor: Color,
    secondaryTextColor: Color
) {
    val rootNodes = remember(files) { buildFileTree(files) }
    var expandedPaths by remember { mutableStateOf(setOf<String>()) }
    var hoveredFileName by remember { mutableStateOf<String?>(null) }
    val haptic = LocalHapticFeedback.current
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)

    val flatNodes = remember(rootNodes, expandedPaths) {
        flattenTreeNodes(rootNodes, expandedPaths)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        for (item in flatNodes) {
            val node = item.node
            val currentPath = item.currentPath
            val isExpanded = item.isExpanded
            val isHovered = hoveredFileName == node.name

            Box(
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(currentPath) {
                            coroutineScope {
                                awaitPointerEventScope {
                                    while (true) {
                                        val down = awaitFirstDown(requireUnconsumed = false)
                                        val downPos = down.position
                                        var isLongPressed = false

                                        val longPressJob = launch {
                                            delay(viewConfiguration.longPressTimeoutMillis.milliseconds)
                                            isLongPressed = true
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            hoveredFileName = node.name
                                        }

                                        var pointerActive = true
                                        while (pointerActive) {
                                            val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                            val changes = event.changes
                                            val pointer = changes.find { it.id == down.id }

                                            if (pointer == null || !pointer.pressed) {
                                                pointerActive = false
                                            } else {
                                                // 允许最高 36.dp 的手指微微抖动容错，不会因轻微抖动致使弹窗隐去
                                                val dx = pointer.position.x - downPos.x
                                                val dy = pointer.position.y - downPos.y
                                                val distPx = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                                                if (distPx > 36f * density) {
                                                    pointerActive = false
                                                }
                                            }
                                        }

                                        longPressJob.cancel()
                                        if (hoveredFileName == node.name) {
                                            hoveredFileName = null
                                        }

                                        if (!isLongPressed) {
                                            if (node.isFolder) {
                                                expandedPaths = if (isExpanded) {
                                                    expandedPaths - currentPath
                                                } else {
                                                    expandedPaths + currentPath
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 1. 缩进 (每级 16dp)
                    if (node.level > 0) {
                        Spacer(modifier = Modifier.width((node.level * 16).dp))
                    }

                    // 2. 文件夹展开/折叠 Icon 箭头
                    if (node.isFolder) {
                        Icon(
                            painter = painterResource(id = if (isExpanded) R.drawable.ic_arrow_down else R.drawable.ic_arrow_right),
                            contentDescription = if (isExpanded) stringResource(R.string.info_collapse) else stringResource(R.string.info_expand),
                            tint = secondaryTextColor,
                            modifier = Modifier
                                .size(16.dp)
                                .padding(end = 4.dp)
                        )
                    } else {
                        Spacer(modifier = Modifier.width(16.dp))
                    }

                    // 3. 文件夹 / 文件名称（单行截断显示）
                    Text(
                        text = node.name,
                        fontSize = 13.sp,
                        fontWeight = if (node.isFolder) FontWeight.Bold else FontWeight.Normal,
                        color = primaryTextColor,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    // 4. 文件大小与完成百分比（已 100% 完成的文件省略显示 100.0%，未完成的下载中文件显示具体百分比如 20.2%）
                    if (!node.isFolder) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = FormatUtils.formatSize(node.length),
                            fontSize = 12.sp,
                            color = secondaryTextColor
                        )
                        val progress = if (node.length > 0) (node.bytesCompleted.toDouble() / node.length * 100) else 0.0
                        if (progress < 99.95) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = String.format(Locale.US, "%.1f%%", progress),
                                fontSize = 12.sp,
                                color = secondaryTextColor
                            )
                        }
                    }
                }

                // 5. 长按悬浮全名 Popup (采用 Popup 完全不占 View 布局高度，下方列表零移动；IntOffset(0, -180) 向上浮现，完全避开手指)
                if (isHovered) {
                    Popup(
                        alignment = Alignment.TopCenter,
                        offset = IntOffset(0, -180)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.cardStrong,
                            border = BorderStroke(1.dp, palette.border),
                            shadowElevation = 12.dp,
                            modifier = Modifier.fillMaxWidth(0.92f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_file_open),
                                    contentDescription = stringResource(R.string.info_full_file_name),
                                    tint = palette.accent,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .padding(end = 6.dp)
                                )
                                Text(
                                    text = node.name,
                                    style = TextStyle(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = primaryTextColor,
                                        lineBreak = LineBreak.Paragraph
                                    ),
                                    softWrap = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun InfoGridCell(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.padding(6.dp)) {
        Text(text = label, fontSize = 11.sp, color = labelColor)
        Spacer(modifier = Modifier.height(2.dp))
        Text(text = value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = valueColor)
    }
}

@Composable
fun InfoRow(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, fontSize = 12.sp, color = labelColor, modifier = Modifier.width(90.dp))
        Text(text = value, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = valueColor, modifier = Modifier.weight(1f))
    }
}

@Composable
fun HrStatusInfoRow(
    torrent: Torrent,
    secondaryTextColor: Color,
    primaryTextColor: Color
) {
    val palette = appPalette()
    val hrLabel = torrent.labels?.find { it.startsWith("HR:") }
    val hours = if (hrLabel != null) (hrLabel.substringAfter("HR:").toDoubleOrNull() ?: 0.0) else 0.0

    // stringResource 只能在 @Composable 作用域取，先取出来再进 remember
    val noneText = stringResource(R.string.info_hr_none)
    val passedText = stringResource(R.string.info_hr_passed)
    val graceText = stringResource(R.string.info_hr_grace)
    val incompleteFormat = stringResource(R.string.info_hr_incomplete_need)
    val daysFormat = stringResource(R.string.info_hr_remaining_days)
    val hoursFormat = stringResource(R.string.info_hr_remaining_hours)

    val (statusText, isCompleted) = remember(
        torrent,
        noneText,
        passedText,
        graceText,
        incompleteFormat,
        daysFormat,
        hoursFormat
    ) {
        if (hours <= 0.0) {
            noneText to false
        } else if (torrent.percentDone < 1.0) {
            val d = (hours / 24.0)
            val dStr = if (d == d.toInt().toDouble()) d.toInt().toString() else String.format(Locale.US, "%.1f", d)
            String.format(Locale.US, incompleteFormat, dStr) to false
        } else {
            val doneDateMs = torrent.doneDate * 1000L
            val currentTime = System.currentTimeMillis()
            val totalRequiredMs = (hours * 3600 * 1000L).toLong()
            val elapsedMs = currentTime - doneDateMs
            val remainingMs = totalRequiredMs - elapsedMs
            val bufferMs = 30 * 60 * 1000L

            if (remainingMs <= -bufferMs) {
                passedText to true
            } else if (remainingMs > 0) {
                val totalMins = remainingMs / (60 * 1000L)
                val hrs = totalMins / 60
                val mins = totalMins % 60
                val text = if (hrs >= 24) {
                    val days = hrs / 24
                    val h = hrs % 24
                    String.format(Locale.US, daysFormat, days.toInt(), h.toInt())
                } else {
                    String.format(Locale.US, hoursFormat, hrs.toInt(), mins.toInt())
                }
                text to false
            } else {
                graceText to false
            }
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(stringResource(R.string.info_label_hr), fontSize = 12.sp, color = secondaryTextColor, modifier = Modifier.width(90.dp))
        Text(
            text = statusText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = if (isCompleted) palette.statusSeeding else (if (hours > 0.0) palette.statusVerifying else palette.statusSeeding.copy(alpha = 0.85f)),
            modifier = Modifier.weight(1f)
        )
        if (isCompleted) {
            Icon(
                painter = painterResource(id = R.drawable.ic_done),
                contentDescription = stringResource(R.string.info_hr_passed_desc),
                tint = palette.statusSeeding,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "信息页概览", showBackground = true)
@Composable
fun TorrentInfoScreenPreview() {
    MaterialTheme {
        TorrentInfoScreen(
            torrent = Torrent(
                id = 1,
                name = "Jumanji.The.Next.Level.2026.2160p.HQ.WEB-DL.mkv",
                totalSize = 44238000000L,
                uploadRatio = 6.04,
                downloadDir = "/downloads/movies",
                trackerName = "Google",
            ),
            rpcUrl = "",
            user = "",
            pass = "",
            onRefresh = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "种子文件树状节点视图", showBackground = true)
@Composable
fun TorrentFileTreeView_Preview() {
    MaterialTheme {
        Box(modifier = Modifier.padding(16.dp)) {
            TorrentFileTreeView(
                files = listOf(
                    TorrentFile(name = "Movies/Jumanji.mkv", length = 44000000000L, bytesCompleted = 22000000000L),
                    TorrentFile(name = "Movies/Subtitles/Chs.srt", length = 100000L, bytesCompleted = 100000L),
                ),
                primaryTextColor = appPalette(false).textPrimary,
                secondaryTextColor = appPalette(false).textSecondary,
            )
        }
    }
}
