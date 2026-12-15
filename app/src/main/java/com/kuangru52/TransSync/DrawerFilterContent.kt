package com.kuangru52.transsync

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import android.os.Build
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 滚到 Tracker 胶囊两端后，分割线在手指松开/惯性停止后再停留多久（毫秒） */
private const val EDGE_TIP_LINGER_MS = 2000L

/**
 * 导航抽屉侧边栏内容组件 (DrawerFilterContent.kt)
 *
 * 【作用与功能】：
 * 侧边栏抽屉的核心 UI 界面，包含以下控件与交互功能：
 * 1. 顶部服务器图标切换行：展示多服务器头像/简写圆按键与连接安全角标，支持一键点击无缝切换当前活动服务器；
 * 2. 状态分类过滤列表：展示全部任务、正在下载、做种中、已暂停、活动中、未活动、错误等分类项及对应任务数与存储占用；
 * 3. Tracker 标签芯片 FlowRow 区域：展示 Tracker 聚合分类与节点数，支持点击过滤与模糊隐藏保护隐私；
 * 4. 底部状态栏：展示可用存储空间及设置入口按键。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
@Suppress("UNUSED_PARAMETER")
fun DrawerFilterContent(
    viewModel: TorrentListViewModel? = null,
    currentFilter: String = "All",
    rpcUrl: String = "",
    backdropLayer: GraphicsLayer? = null,
    onSelectFilter: (String) -> Unit = {},
    onServerSwitched: ((ServerConfig) -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val isInspection = LocalInspectionMode.current

    val sampleDrawerData = remember {
        mapOf(
            "All" to DrawerItemData(12, 78174110000000L),
            "Downloading" to DrawerItemData(3, 47460000000L),
            "Seeding" to DrawerItemData(8, 78100000000000L),
            "Paused" to DrawerItemData(1, 6980000000L),
            "Active" to DrawerItemData(4, 53700000000L),
            "Inactive" to DrawerItemData(8, 78100000000000L),
            "Error" to DrawerItemData(0, 0L),
        )
    }

    val sampleTrackerData = remember {
        mapOf(
            "Google" to 5,
        )
    }

    val drawerData = if (viewModel != null && !isInspection) {
        viewModel.drawerData.observeAsState(emptyMap()).value
    } else {
        sampleDrawerData
    }

    val trackerData = if (viewModel != null && !isInspection) {
        viewModel.trackerData.observeAsState(emptyMap()).value
    } else {
        sampleTrackerData
    }

    val freeSpace = if (viewModel != null && !isInspection) {
        viewModel.freeSpace.observeAsState("--").value
    } else {
        "12.4 TB"
    }

    val isTrackerBlurEnabled = if (viewModel != null && !isInspection) {
        viewModel.isTrackerBlurEnabled.observeAsState(initial = false).value
    } else {
        false
    }

    val revealedTrackerNames = if (viewModel != null && !isInspection) {
        viewModel.revealedTrackerNames.observeAsState(emptySet()).value
    } else {
        emptySet()
    }

    val categories = listOf(
        "All" to stringResource(R.string.nav_all),
        "Downloading" to stringResource(R.string.nav_downloading),
        "Seeding" to stringResource(R.string.nav_seeding),
        "Paused" to stringResource(R.string.nav_paused),
        "Active" to stringResource(R.string.nav_active),
        "Inactive" to stringResource(R.string.nav_inactive),
        "Error" to stringResource(R.string.nav_error),
    )

    val palette = appPalette(isDark)
    val unselectedTextColor = palette.textPrimary
    val dividerGlowColor = if (isDark) palette.accent.copy(alpha = 0.35f) else palette.accent.copy(alpha = 0.18f)



    Column(
        modifier = Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(Color.Transparent)
    ) {
        // --- 1. Header (交互式圆形服务器备注切换按钮组) ---
        val serversVersion = ServerManager.serversVersion
        val realServersList = remember(serversVersion) { ServerManager.getServers(context) }
        val serversList = if (isInspection || realServersList.isEmpty()) {
            listOf(
                ServerConfig(id = "1", alias = "Transmission", rpcUrl = "https://192.168.1.100:9091/transmission/rpc"),
                ServerConfig(id = "2", alias = "qBittorrent", rpcUrl = "http://192.168.1.101:8080"),
            )
        } else {
            realServersList
        }

        val activeServer = remember(serversVersion) { ServerManager.getActiveServer(context) }
        var activeServerId by remember(serversVersion) { mutableStateOf(activeServer?.id ?: "1") }
        val accentColor = palette.accent

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Transparent)
                .statusBarsPadding()
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally)
        ) {
            serversList.forEach { server ->
                ServerAvatar(
                    alias = server.alias,
                    rpcUrl = server.rpcUrl,
                    avatarUri = server.avatarUri,
                    isActive = server.id == activeServerId,
                    size = 42.dp,
                    activeColor = accentColor,
                    onClick = {
                        if (server.id != activeServerId) {
                            Toast.makeText(context, context.getString(R.string.msg_switching), Toast.LENGTH_SHORT).show()
                            if (!isInspection) {
                                ServerManager.setActiveServer(context, server.id)
                                AppRestartUtils.restartApp(context)
                            }
                            activeServerId = server.id
                            onServerSwitched?.invoke(server)
                        } else {
                            if (onOpenSettings != null) {
                                onOpenSettings.invoke()
                            } else if (!isInspection) {
                                context.startActivity(Intent(context, SettingsActivity::class.java))
                            }
                        }
                    },
                )
            }
        }
        Spacer(modifier = Modifier.height(2.dp))

        // --- 2. Category Filter List ---
        // 分类统计卡：纯文字列表，直接用半透明卡片底，不再走液态玻璃。
        // 玻璃的折射/模糊会把数字和标题糊掉，深色壁纸下尤其难读，纯卡片反而更清楚。
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            color = palette.card,
            border = BorderStroke(1.dp, palette.border),
            shadowElevation = 0.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
            ) {

                // 2. 顶层 前景分类列表项 (圆角选中高亮，消除直角正方形)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp, horizontal = 4.dp)
                ) {
                    categories.forEach { (key, title) ->
                        val isSelected = currentFilter == key
                        val itemData = drawerData[key] ?: DrawerItemData(0, 0L)
                        val countText = itemData.count.toString()
                        val sizeText = FormatUtils.formatSize(itemData.totalSize)

                        // 每个分类一个颜色：小圆点 + 计数上色，选中行用同色低透明度底 + 描边。
                        // 数量为 0 的分类整体压暗，让"有东西的那几行"自己跳出来。
                        val categoryColor = FilterColors.status(key, isDark)
                        val hasData = itemData.count > 0
                        val accentAlpha = if (hasData) 1f else 0.38f

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .then(
                                    if (isSelected) {
                                        Modifier.border(
                                            border = BorderStroke(1.dp, FilterColors.rowBorder(key, isDark, true)),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                    } else {
                                        Modifier
                                    }
                                )
                                .clickable { onSelectFilter(key) }
                                .background(FilterColors.rowFill(key, isDark, isSelected))
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(categoryColor.copy(alpha = accentAlpha))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = title,
                                style = TextStyle(
                                    fontSize = 13.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = categoryColor.copy(alpha = accentAlpha)
                                )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "($countText)",
                                style = TextStyle(
                                    fontSize = 12.5.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (hasData) categoryColor else palette.textTertiary
                                )
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = "[$sizeText]",
                                style = TextStyle(
                                    fontSize = 12.sp,
                                    color = unselectedTextColor.copy(alpha = 0.75f)
                                )
                            )
                        }
                    }
                }
            }
        }

        val trackerScrollState = rememberScrollState()

        // 分割线是“这个方向到头了”的临时提示：拖动方向 + 当前是否已在该端来决定，
        // 手指离开后再停留 EDGE_TIP_LINGER_MS 自动淡出，平时（不操作）完全不显示。
        var edgeTipSide by remember { mutableIntStateOf(0) } // 1 = 上边界，-1 = 下边界，0 = 不显示
        var isDraggingChips by remember { mutableStateOf(false) }

        LaunchedEffect(edgeTipSide, isDraggingChips) {
            if (!isDraggingChips && edgeTipSide != 0) {
                kotlinx.coroutines.delay(EDGE_TIP_LINGER_MS)
                edgeTipSide = 0
            }
        }

        // 只观察手势、不消费事件，因此不会影响胶囊列表自身的滚动
        val chipsDragObserver = Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                isDraggingChips = true
                var lastY = down.position.y
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val dy = change.position.y - lastY
                    lastY = change.position.y
                    if (kotlin.math.abs(dy) < 2f) continue
                    val atTopEdge = trackerScrollState.value <= 0
                    val atBottomEdge = trackerScrollState.value >= trackerScrollState.maxValue
                    edgeTipSide = when {
                        dy > 0f && atTopEdge -> 1      // 往下拉且已在顶部：提示上方没有更多
                        dy < 0f && atBottomEdge -> -1  // 往上拉且已在底部：提示下方没有更多
                        else -> 0
                    }
                }
                isDraggingChips = false
            }
        }

        val topDividerAlpha by animateFloatAsState(
            targetValue = if (edgeTipSide == 1) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
            label = "topDividerAlpha"
        )

        val bottomDividerAlpha by animateFloatAsState(
            targetValue = if (edgeTipSide == -1) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
            label = "bottomDividerAlpha"
        )

        // --- 3. Top Divider ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(1.dp)
                .graphicsLayer { alpha = topDividerAlpha }
                .background(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            dividerGlowColor,
                            Color.Transparent
                        )
                    )
                )
        )

        // --- 4. Tracker Chips Section ---
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(trackerScrollState)
                .then(chipsDragObserver)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            if (trackerData.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    trackerData.entries.sortedByDescending { it.value }.forEach { (trackerName, count) ->
                        val isChipSelected = currentFilter == "tracker:$trackerName"
                        val isRevealed = revealedTrackerNames.contains(trackerName)
                        val shouldBlur = isTrackerBlurEnabled && !isRevealed

                        // 胶囊数量多（常见 30+），逐颗做透镜渲染收益极低、开销极高，
                        // 这里统一用半透明填充 + 细描边，视觉上仍是玻璃碎片质感。
                        // 颜色按 Tracker 名字取，和列表卡片、卡片上的小标签是同一色系。
                        val visual = remember(trackerName, isDark) { TrackerColors.of(trackerName, isDark) }
                        val chipFillColor =
                            if (isChipSelected) visual.fillSelected else visual.fill

                        Surface(
                            onClick = {
                                if (shouldBlur) {
                                    viewModel?.revealTracker(trackerName)
                                } else {
                                    onSelectFilter("tracker:$trackerName")
                                }
                            },
                            shape = RoundedCornerShape(100.dp),
                            color = chipFillColor,
                            border = BorderStroke(
                                1.dp,
                                if (isChipSelected) visual.borderSelected else visual.border
                            ),
                            shadowElevation = 0.dp,
                            modifier = Modifier.height(32.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .then(if (shouldBlur) Modifier.blur(8.dp) else Modifier)
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "$trackerName  $count",
                                    style = TextStyle(
                                        fontSize = 12.sp,
                                        lineHeight = 12.sp,
                                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                                        color = visual.text,
                                    )
                                )
                            }
                        }
                    }
                }
            }
        }

        // --- 5. Bottom Divider ---
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(1.dp)
                .graphicsLayer { alpha = bottomDividerAlpha }
                .background(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            dividerGlowColor,
                            Color.Transparent
                        )
                    )
                )
        )

        // --- 6. Drawer Footer ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.free_space_label, freeSpace),
                fontSize = 14.sp,
                color = palette.textSecondary,
                modifier = Modifier
                    .weight(1f)
                    .padding(16.dp)
            )

            IconButton(
                onClick = {
                    if (onOpenSettings != null) {
                        onOpenSettings.invoke()
                    } else if (!isInspection) {
                        context.startActivity(Intent(context, SettingsActivity::class.java))
                    }
                }
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_settings_outlined),
                    contentDescription = stringResource(R.string.cd_settings),
                    tint = palette.textPrimary
                )
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "侧边栏 - 浅色模式", showBackground = true)
@Composable
fun DrawerFilterContent_Light_Preview() {
    MaterialTheme {
        Surface(
            modifier = Modifier
                .width(300.dp)
                .fillMaxHeight(),
            color = Color(0xFFF5F7FA)
        ) {
            DrawerFilterContent(
                viewModel = null,
                currentFilter = "All",
                rpcUrl = "https://192.168.1.100:9091/transmission/rpc",
                onSelectFilter = {}
            )
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "侧边栏 - 深色模式", showBackground = true)
@Composable
fun DrawerFilterContent_Dark_Preview() {
    MaterialTheme {
        Surface(
            modifier = Modifier
                .width(300.dp)
                .fillMaxHeight(),
            color = Color(0xFF0E141D)
        ) {
            DrawerFilterContent(
                viewModel = null,
                currentFilter = "Downloading",
                rpcUrl = "https://192.168.1.100:9091/transmission/rpc",
                onSelectFilter = {}
            )
        }
    }
}
