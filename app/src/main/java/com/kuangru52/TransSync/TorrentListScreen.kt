package com.kuangru52.transsync

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

sealed interface RightPaneTarget {
    object List : RightPaneTarget
    data class Detail(val torrentId: Int, val torrentName: String, val torrentHash: String) : RightPaneTarget
    object Settings : RightPaneTarget
}

/**
 * 种子列表核心 Compose 主界面 (TorrentListScreen.kt)
 *
 * 【作用与功能】：
 * 应用程序最核心的种子任务管理主界面，包含以下 UI 控件与交互功能：
 * 1. 沉浸式壁纸背景 ([WallpaperBackground])：实时渲染 Bing / 本地轮播壁纸并录制图形图层；
 * 2. 悬浮顶栏 controls ([FloatingTopControls])：集成抽屉菜单按钮、备用限速乌龟按键、状态筛选标题、种子统计以及多选批处理控制卡片；
 * 3. 侧边栏抽屉 ([ModalNavigationDrawer] + [DrawerFilterContent])：手势侧滑拖出分类过滤与服务器无缝切换抽屉；
 * 4. 种子卡片列表 ([LazyColumn] + [TorrentItemCard])：支持下拉刷新的高性能种子任务卡片列表；
 * 5. 底部网速与搜索栏 ([LiquidBottomBarContent])：悬浮 3D 玻璃网速显示条，点击扩展搜索框。
 */
@android.annotation.SuppressLint("NewApi")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentListScreen(
    viewModel: TorrentListViewModel,
    onTorrentClick: (Torrent) -> Unit,
    modifier: Modifier = Modifier,
    onAddClick: () -> Unit = {},
    onPickFile: (() -> Unit)? = null,
    externalShowAddTorrentDialog: Boolean = false,
    externalInitialUrl: String? = null,
    externalInitialFileUri: Uri? = null,
    onCloseExternalAddTorrentDialog: (() -> Unit)? = null,
    rpcUrl: String = "",
    user: String = "",
    pass: String = "",
) {
    val torrents by viewModel.torrents.observeAsState(emptyList())
    val isLoading by viewModel.isLoading.observeAsState(initial = false)
    val refreshError by viewModel.refreshError.observeAsState(initial = null)
    val isTrackerBlurEnabled by viewModel.isTrackerBlurEnabled.observeAsState(initial = false)
    val revealedTrackerNames by viewModel.revealedTrackerNames.observeAsState(emptySet())

    // 把"哪些 tracker 已显形"包成稳定引用的查询函数下发：集合变化时只有对应的小胶囊重组，
    // 不会因为一个新的 Set 实例就让所有可见卡片全部重组。
    val revealState = remember { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(revealedTrackerNames) { revealState.value = revealedTrackerNames }
    val isTrackerRevealed: (String) -> Boolean = remember { { name -> revealState.value.contains(name) } }
    val totalSize by viewModel.totalSize.observeAsState(0L)
    val altSpeedEnabled by viewModel.altSpeedEnabled.observeAsState(initial = false)

    var currentFilter by remember { mutableStateOf("All") }
    var selectedIds by remember { mutableStateOf(emptySet<Int>()) }

    // 弹窗状态管理
    var renameTorrentTarget by remember { mutableStateOf<Torrent?>(null) }
    var deleteIdsTarget by remember { mutableStateOf<List<Int>?>(null) }
    var setLocationTargetIds by remember { mutableStateOf<List<Int>?>(null) }
    var setHrTargetIds by remember { mutableStateOf<List<Int>?>(null) }
    var showAddTorrentDialogState by remember { mutableStateOf(false) }
    var initialUrlForAdd by remember { mutableStateOf<String?>(null) }
    var initialFileUriForAdd by remember { mutableStateOf<Uri?>(null) }

    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)

    var updateInfoState by remember { mutableStateOf<UpdateInfo?>(null) }
    var showUpdateDialogState by remember { mutableStateOf(false) }

    // FAB 玻璃参数：运行期固定取出厂值，不再提供调参入口
    val fabGlass = remember(isDark) { SettingsManager.getGlass(context, GlassTarget.Fab) }

    LaunchedEffect(refreshError) {
        refreshError?.takeIf { it.isNotBlank() }?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(Unit) {
        val info = UpdateCheckUtils.checkForUpdates(context)
        if (info.hasUpdate) {
            updateInfoState = info
            showUpdateDialogState = true
        }
    }

    // 监听外部共享/调起的磁力链/种子文件 Intent
    LaunchedEffect(externalShowAddTorrentDialog, externalInitialUrl, externalInitialFileUri) {
        if (externalShowAddTorrentDialog) {
            if (externalInitialUrl != null) initialUrlForAdd = externalInitialUrl
            if (externalInitialFileUri != null) initialFileUriForAdd = externalInitialFileUri
            showAddTorrentDialogState = true
        }
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    val isInspection = LocalInspectionMode.current
    val graphicsContext = LocalGraphicsContext.current
    // 一个页面只建一次离屏图层：弹窗开关不需要重建（内容每次重绘都会重新录制）
    val backdropLayer = remember(isInspection) {
        if (!isInspection) {
            try {
                graphicsContext.createGraphicsLayer()
            } catch (_: Exception) { null }
        } else null
    }
    DisposableEffect(isInspection) {
        onDispose {
            if (backdropLayer != null) {
                try {
                    graphicsContext.releaseGraphicsLayer(backdropLayer)
                } catch (_: Exception) {}
            }
        }
    }

    val wallpaperLayer = remember(isInspection) {
        if (!isInspection) {
            try {
                graphicsContext.createGraphicsLayer()
            } catch (_: Exception) { null }
        } else null
    }
    DisposableEffect(isInspection) {
        onDispose {
            if (wallpaperLayer != null) {
                try {
                    graphicsContext.releaseGraphicsLayer(wallpaperLayer)
                } catch (_: Exception) {}
            }
        }
    }
    var boxPositionInRoot by remember { mutableStateOf(Offset.Zero) }

    var isFabVisible by remember { mutableStateOf(true) }
    var isSearchActive by remember { mutableStateOf(false) }

    var isDrawerOpen by remember { mutableStateOf(false) }

    val drawerWidthDp = 300.dp
    val drawerWidthPx = with(LocalDensity.current) { drawerWidthDp.toPx() }

    val drawerOffsetAnim = remember { Animatable(0f) }

    LaunchedEffect(isDrawerOpen) {
        drawerOffsetAnim.animateTo(
            targetValue = if (isDrawerOpen) drawerWidthPx else 0f,
            animationSpec = AppMotion.slide
        )
    }

    BackHandler(enabled = isDrawerOpen && selectedIds.isEmpty()) {
        isDrawerOpen = false
    }

    // Compose 本地文件选择器 Launcher
    val composeFilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            initialFileUriForAdd = it
            showAddTorrentDialogState = true
        }
    }

    val handlePickFile = {
        if (onPickFile != null) {
            onPickFile.invoke()
        } else {
            composeFilePickerLauncher.launch("*/*")
        }
    }

    val configuration = LocalConfiguration.current
    val isLandscape = (configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE) && (configuration.screenWidthDp >= 600)
    var rightPaneTarget by remember { mutableStateOf<RightPaneTarget>(RightPaneTarget.List) }

    // 横屏：抽屉固定 280dp，右侧剩余空间给列表，或给"信息 | 节点"并排的详情区
    val landDrawerWidth = 280.dp
    val landPaneGap = 6.dp

    // 1. 多选模式下按返回键：优先退出多选模式
    BackHandler(enabled = selectedIds.isNotEmpty()) {
        selectedIds = emptySet()
    }

    // 2. 横屏右侧非列表模式按返回键：重置右侧为列表模式
    BackHandler(enabled = (isLandscape) && (rightPaneTarget != RightPaneTarget.List)) {
        rightPaneTarget = RightPaneTarget.List
    }

    // 3. 常规主页防误触双击返回退出机制
    // 横屏下只有在"列表"这一屏才接管返回键；详情/设置打开时交给上面的收起逻辑，
    // 否则后注册的这个 BackHandler 会抢在收起之前把 App 直接退掉。
    var lastBackPressTime by remember { mutableLongStateOf(0L) }
    BackHandler(
        enabled = selectedIds.isEmpty() &&
            (!isLandscape || rightPaneTarget == RightPaneTarget.List)
    ) {
        val currentTime = System.currentTimeMillis()
        if (currentTime - lastBackPressTime < 2000L) {
            (context as? android.app.Activity)?.finish()
        } else {
            lastBackPressTime = currentTime
            Toast.makeText(context, R.string.msg_exit_press_again, Toast.LENGTH_SHORT).show()
        }
    }

    // FAB 动态显隐逻辑
    LaunchedEffect(listState, isSearchActive) {
        if (isSearchActive) {
            isFabVisible = false
        } else {
            var lastOffset = 0
            snapshotFlow {
                Pair(
                    listState.firstVisibleItemIndex * 10000 + listState.firstVisibleItemScrollOffset,
                    listState.isScrollInProgress
                )
            }.collect { (offset, isScrolling) ->
                if (isScrolling) {
                    val diff = offset - lastOffset
                    if (diff > 5) {
                        isFabVisible = false
                    } else if (diff < -5) {
                        isFabVisible = true
                    }
                    lastOffset = offset
                } else {
                    isFabVisible = true
                }
            }
        }
    }

    var lastDragAmount by remember { mutableFloatStateOf(0f) }

    // --- 单页面超宽画布 (Single Unified Canvas Architecture) ---
    Box(
        modifier = modifier
            .fillMaxSize()
            .then(
                if (!isLandscape) {
                    Modifier.pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                lastDragAmount = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                lastDragAmount = dragAmount
                                val newOffset = (drawerOffsetAnim.value + dragAmount).coerceIn(0f, drawerWidthPx)
                                scope.launch {
                                    drawerOffsetAnim.snapTo(newOffset)
                                }
                            },
                            onDragEnd = {
                                val currentPx = drawerOffsetAnim.value
                                val shouldOpen = when {
                                    lastDragAmount < -8f -> false
                                    lastDragAmount > 8f -> true
                                    isDrawerOpen -> currentPx > drawerWidthPx * 0.65f
                                    else -> currentPx > drawerWidthPx * 0.35f
                                }
                                isDrawerOpen = shouldOpen
                                scope.launch {
                                    drawerOffsetAnim.animateTo(
                                        targetValue = if (shouldOpen) drawerWidthPx else 0f,
                                        animationSpec = AppMotion.slide
                                    )
                                }
                            },
                            onDragCancel = {
                                val currentPx = drawerOffsetAnim.value
                                val shouldOpen = if (isDrawerOpen) currentPx > drawerWidthPx * 0.65f else currentPx > drawerWidthPx * 0.35f
                                isDrawerOpen = shouldOpen
                                scope.launch {
                                    drawerOffsetAnim.animateTo(
                                        targetValue = if (shouldOpen) drawerWidthPx else 0f,
                                        animationSpec = AppMotion.slide
                                    )
                                }
                            }
                        )
                    }
                } else Modifier
            )
    ) {
        // 1. 被 backdropLayer 录制的底图采样层 (包含全局壁纸 + 侧边栏 + 种子列表)
        val mainView = LocalView.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    val loc = IntArray(2)
                    mainView.getLocationOnScreen(loc)
                    val offsetInWindow = coordinates.positionInWindow()
                    boxPositionInRoot = Offset(
                        x = loc[0].toFloat() + offsetInWindow.x,
                        y = loc[1].toFloat() + offsetInWindow.y,
                    )
                }
                .drawWithContent {
                    if (backdropLayer != null) {
                        try {
                            backdropLayer.record {
                                this@drawWithContent.drawContent()
                            }
                        } catch (_: Exception) {}
                    }
                    drawContent()
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        if (wallpaperLayer != null) {
                            try {
                                wallpaperLayer.record {
                                    this@drawWithContent.drawContent()
                                }
                            } catch (_: Exception) {}
                        }
                        drawContent()
                    }
            ) {
                WallpaperBackground()
            }
            if (isLandscape) {
                Row(
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(
                        modifier = Modifier
                            .width(landDrawerWidth)
                            .fillMaxHeight()
                    ) {
                        DrawerFilterContent(
                            viewModel = viewModel,
                            currentFilter = currentFilter,
                            rpcUrl = rpcUrl,
                            backdropLayer = backdropLayer,
                            onSelectFilter = { selectedFilter ->
                                currentFilter = selectedFilter
                                viewModel.setFilter(selectedFilter)
                                rightPaneTarget = RightPaneTarget.List
                            },
                            onServerSwitched = {
                                rightPaneTarget = RightPaneTarget.List
                            },
                            onOpenSettings = {
                                rightPaneTarget = RightPaneTarget.Settings
                            }
                        )
                    }

                    // 列表和详情互斥：默认是"抽屉 + 列表"两栏；点了种子之后列表整体让位，
                    // 右边变成"信息 | 节点"并排的三栏，返回键收起详情回到列表。
                    val detailTarget = rightPaneTarget as? RightPaneTarget.Detail
                    if (detailTarget == null) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            TorrentListContent(
                                torrents = torrents,
                                isLoading = isLoading,
                                errorMessage = refreshError,
                                listState = listState,
                                selectedIds = selectedIds,
                                isTrackerBlurEnabled = isTrackerBlurEnabled,
                                isTrackerRevealed = isTrackerRevealed,
                                isDark = isDark,
                                viewModel = viewModel,
                                rpcUrl = rpcUrl,
                                user = user,
                                pass = pass,
                                onRetry = { viewModel.refreshTorrents(rpcUrl, user, pass) },
                                onTorrentClick = { torrent ->
                                    rightPaneTarget = RightPaneTarget.Detail(torrent.id, torrent.name, torrent.hash)
                                },
                                onToggleSelection = { id ->
                                    selectedIds = if (selectedIds.contains(id)) selectedIds - id else selectedIds + id
                                }
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(landPaneGap))
                        // 宽度用 weight 分配、分栏宽度取实测 maxWidth：横屏带三键导航或分屏时，
                        // 窗口实际宽度可能比 screenWidthDp 窄，写死的宽度会把右栏挤出屏幕。
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp))
                        ) {
                            key(detailTarget.torrentId) {
                                TorrentDetailScreen(
                                    torrentId = detailTarget.torrentId,
                                    torrentHash = detailTarget.torrentHash,
                                    rpcUrl = rpcUrl,
                                    user = user,
                                    pass = pass,
                                    onBackClick = { rightPaneTarget = RightPaneTarget.List },
                                    contentWidth = maxWidth,
                                    splitColumns = true,
                                )
                            }
                        }
                    }
                }
            } else {
                // 手机端：超宽无缝平移 Row (侧边栏 300dp + 列表 100% 屏宽)
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .wrapContentWidth(align = Alignment.Start, unbounded = true)
                        .graphicsLayer {
                            translationX = drawerOffsetAnim.value - drawerWidthPx
                        }
                ) {
                    Box(
                        modifier = Modifier
                            .width(drawerWidthDp)
                            .fillMaxHeight()
                    ) {
                        DrawerFilterContent(
                            viewModel = viewModel,
                            currentFilter = currentFilter,
                            rpcUrl = rpcUrl,
                            backdropLayer = backdropLayer,
                            onSelectFilter = { selectedFilter ->
                                currentFilter = selectedFilter
                                viewModel.setFilter(selectedFilter)
                                isDrawerOpen = false
                            },
                            onServerSwitched = {
                                isDrawerOpen = false
                            },
                            onOpenSettings = {
                                isDrawerOpen = false
                                val intent = Intent(context, SettingsActivity::class.java)
                                context.startActivity(intent)
                            }
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .requiredWidth(configuration.screenWidthDp.dp)
                    ) {
                        TorrentListContent(
                            torrents = torrents,
                            isLoading = isLoading,
                            errorMessage = refreshError,
                            listState = listState,
                            selectedIds = selectedIds,
                            isTrackerBlurEnabled = isTrackerBlurEnabled,
                            isTrackerRevealed = isTrackerRevealed,
                            isDark = isDark,
                            viewModel = viewModel,
                            rpcUrl = rpcUrl,
                            user = user,
                            pass = pass,
                            onRetry = { viewModel.refreshTorrents(rpcUrl, user, pass) },
                            onTorrentClick = { torrent ->
                                onTorrentClick(torrent)
                            },
                            onToggleSelection = { id ->
                                selectedIds = if (selectedIds.contains(id)) selectedIds - id else selectedIds + id
                            }
                        )
                    }
                }
            }
        }

        // 3. 右侧主页面悬浮控制层 (平板双栏模式精准内边距偏移至右侧主列表区域)
        // 抽屉进度只在绘制阶段读取（graphicsLayer / 旋转角），避免拖动时顶栏每帧重组
        val drawerSlideRatio: () -> Float = { (drawerOffsetAnim.value / drawerWidthPx).coerceIn(0f, 1f) }
        val showMainFloatingControls = (!isLandscape) || (rightPaneTarget == RightPaneTarget.List)

        if (showMainFloatingControls) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (!isLandscape) {
                            Modifier.graphicsLayer { translationX = drawerOffsetAnim.value }
                        } else {
                            Modifier.padding(start = landDrawerWidth)
                        }
                    )
            ) {
                FloatingTopControls(
                    titleText = getFilterTitleText(currentFilter),
                    sizeText = FormatUtils.formatSize(totalSize),
                    titleAccent = FilterColors.forFilter(currentFilter, isDark),
                    altSpeedEnabled = altSpeedEnabled,
                    selectedCount = selectedIds.size,
                    drawerSlideRatio = drawerSlideRatio,
                    backdropLayer = backdropLayer,
                    onMenuClick = {
                        if (!isLandscape) {
                            isDrawerOpen = !isDrawerOpen
                        }
                    },
                    onTurtleClick = {
                        Toast.makeText(context, if (altSpeedEnabled) context.getString(R.string.msg_alt_speed_off) else context.getString(R.string.msg_alt_speed_on), Toast.LENGTH_SHORT).show()
                        viewModel.toggleAltSpeedLimits(rpcUrl, user, pass)
                    },
                    onCloseSelection = { selectedIds = emptySet() },
                    onSelectAll = { selectedIds = torrents.map { it.id }.toSet() },
                    onDeleteSelected = {
                        val ids = selectedIds.toList()
                        if (ids.isNotEmpty()) deleteIdsTarget = ids
                    },
                    onStartSelected = {
                        val ids = selectedIds.toList()
                        selectedIds = emptySet()
                        viewModel.startTorrents(rpcUrl, user, pass, ids)
                    },
                    onStopSelected = {
                        val ids = selectedIds.toList()
                        selectedIds = emptySet()
                        viewModel.stopTorrents(rpcUrl, user, pass, ids)
                    },
                    onRenameSelected = {
                        val ids = selectedIds.toList()
                        if (ids.size == 1) {
                            val id = ids.first()
                            torrents.find { it.id == id }?.let { torrent ->
                                renameTorrentTarget = torrent
                            }
                        }
                    },
                    onSetLocationSelected = {
                        val ids = selectedIds.toList()
                        if (ids.isNotEmpty()) setLocationTargetIds = ids
                    },
                    onSetHrSelected = {
                        val ids = selectedIds.toList()
                        if (ids.isNotEmpty()) setHrTargetIds = ids
                    },
                    onVerifySelected = {
                        val ids = selectedIds.toList()
                        selectedIds = emptySet()
                        viewModel.verifyTorrents(rpcUrl, user, pass, ids)
                    },
                    onReannounceSelected = {
                        val ids = selectedIds.toList()
                        selectedIds = emptySet()
                        viewModel.reannounceTorrents(rpcUrl, user, pass, ids) {
                            Toast.makeText(context, R.string.msg_reannounce_success, Toast.LENGTH_SHORT).show()
                        }
                    },
                    isDark = isDark,
                    modifier = Modifier
                        .statusBarsPadding()
                        .align(Alignment.TopCenter)
                )

                androidx.compose.animation.AnimatedVisibility(
                    visible = isFabVisible && selectedIds.isEmpty(),
                    enter = scaleIn(animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f)) + fadeIn(),
                    exit = scaleOut(animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f)) + fadeOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 24.dp, bottom = 28.dp)
                ) {
                    LiquidGlassFab(
                        onClick = {
                            // 手动打开时先清掉外部深链残留，避免把上一次添加过的地址预填回来
                            initialUrlForAdd = null
                            initialFileUriForAdd = null
                            onAddClick()
                            showAddTorrentDialogState = true
                        },
                        showAddDialog = showAddTorrentDialogState,
                        backdropLayer = backdropLayer,
                        boxPositionInRoot = boxPositionInRoot,
                        glass = fabGlass,
                        isDark = isDark
                    )
                }

                LiquidBottomBar(
                    viewModel = viewModel,
                    backdropLayer = backdropLayer,
                    boxPositionInRoot = boxPositionInRoot,
                    onSearchToggle = { isExpanded -> isSearchActive = isExpanded },
                    onScrollToTop = { scope.launch { listState.animateScrollToItem(0) } },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        // 和右下角 + 按钮同一个底边基线（FAB 的 bottom padding 也是 28dp），
                        // 两者叠在一起时底边要对齐，不然一眼就能看出错位
                        .padding(bottom = 28.dp)
                )
            }
        }
        }

        // 3. 手机端侧边栏滑出时主页面区域的透明点击/滑动拦截层 (盖住右侧主列表区域，点击或向左滑动均平滑收起侧边栏)
        // 只在抽屉真正展开后出现：避免拖动过程中跟着位移逐帧重组这一层
        if (!isLandscape && isDrawerOpen) {
            Row(
                modifier = Modifier.fillMaxSize()
            ) {
                Spacer(modifier = Modifier.width(drawerWidthDp))

                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .weight(1f)
                        .pointerInput(Unit) {
                            detectHorizontalDragGestures(
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    val newOffset = (drawerOffsetAnim.value + dragAmount).coerceIn(0f, drawerWidthPx)
                                    scope.launch {
                                        drawerOffsetAnim.snapTo(newOffset)
                                    }
                                },
                                onDragEnd = {
                                    val currentPx = drawerOffsetAnim.value
                                    val shouldOpen = currentPx > drawerWidthPx * 0.65f
                                    isDrawerOpen = shouldOpen
                                    scope.launch {
                                        drawerOffsetAnim.animateTo(
                                            targetValue = if (shouldOpen) drawerWidthPx else 0f,
                                            animationSpec = AppMotion.slide
                                        )
                                    }
                                }
                            )
                        }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { isDrawerOpen = false }
                        )
                )
            }
        }

        // 7. 横屏设置页仍整屏覆盖；详情已经并进三栏布局，不再走这层覆盖
        if (isLandscape && rightPaneTarget is RightPaneTarget.Settings) {
            SettingsScreen(
                onBackClick = { rightPaneTarget = RightPaneTarget.List }
            )
        }

        // 8. 各类统一弹窗逻辑
        renameTorrentTarget?.let { targetTorrent ->
            RenameTorrentDialog(
                targetTorrent = targetTorrent,
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                onDismiss = { renameTorrentTarget = null },
                onSuccess = {
                    selectedIds = emptySet()
                    viewModel.refreshTorrents(rpcUrl, user, pass)
                },
            )
        }

        deleteIdsTarget?.let { idsToDelete ->
            val selectedTorrents = torrents.filter { idsToDelete.contains(it.id) }
            val hasUnfinishedHr = selectedTorrents.any { !isHrFinished(it) }
            var deleteLocalData by remember(idsToDelete) { mutableStateOf(!hasUnfinishedHr) }

            LiquidGlassDialog(
                onDismissRequest = { deleteIdsTarget = null },
                backdropLayer = backdropLayer,
                title = stringResource(R.string.dialog_delete_title),
                confirmButtonText = stringResource(R.string.btn_confirm),
                confirmButtonColor = palette.statusError,
                onConfirm = {
                    deleteIdsTarget = null
                    val hashesToDelete = torrents.filter { idsToDelete.contains(it.id) }.map { it.hash }
                    DialogUtils.performDelete(
                        context = context,
                        rpcUrl = rpcUrl,
                        user = user,
                        pass = pass,
                        torrentIds = idsToDelete,
                        torrentHashes = hashesToDelete,
                        deleteData = deleteLocalData,
                        onSuccess = {
                            selectedIds = emptySet()
                            viewModel.refreshTorrents(rpcUrl, user, pass)
                        }
                    )
                },
                bottomLeftContent = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { deleteLocalData = !deleteLocalData }
                    ) {
                        Checkbox(
                            checked = deleteLocalData,
                            onCheckedChange = { deleteLocalData = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = palette.statusError
                            )
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.cb_delete_data),
                            fontSize = 13.sp,
                            color = palette.textSecondary
                        )
                    }
                }
            ) {
                Text(
                    text = stringResource(R.string.delete_confirm_msg, idsToDelete.size),
                    fontSize = 15.5.sp,
                    color = palette.textPrimary
                )
            }
        }

        setLocationTargetIds?.let { targetIds ->
            val selectedTorrents = torrents.filter { targetIds.contains(it.id) }
            SetLocationDialog(
                torrents = selectedTorrents,
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                onDismiss = { setLocationTargetIds = null },
                onSuccess = {
                    selectedIds = emptySet()
                    viewModel.refreshTorrents(rpcUrl, user, pass)
                },
            )
        }

        setHrTargetIds?.let { targetIds ->
            val selectedTorrents = torrents.filter { targetIds.contains(it.id) }
            SetHrDialog(
                torrents = selectedTorrents,
                rpcUrl = rpcUrl,
                user = user,
                pass = pass,
                backdropLayer = backdropLayer,
                onDismiss = { setHrTargetIds = null },
                onSuccess = {
                    selectedIds = emptySet()
                    viewModel.refreshTorrents(rpcUrl, user, pass)
                },
            )
        }

        if (showUpdateDialogState && updateInfoState != null) {
            AppUpdateDialog(
                updateInfo = updateInfoState!!,
                backdropLayer = backdropLayer,
                boxPositionInRoot = boxPositionInRoot,
                onDismiss = { showUpdateDialogState = false },
            )
        }

        if (showAddTorrentDialogState) {
            var torrentUrlInput by remember { mutableStateOf(initialUrlForAdd ?: "") }
            // 默认目录优先用服务器自己上报的默认目录，其次用现有种子的目录；
            // 都没有就留空（由服务端决定），不要硬编码一个服务器上通常不存在的路径。
            var downloadDirInput by remember {
                mutableStateOf(
                    DownloadDirManager.getDefaultDir(context)
                        ?: torrents.firstOrNull()?.downloadDir
                        ?: "",
                )
            }
            var hrDaysInput by remember { mutableStateOf("") }
            var freeSpaceText by remember { mutableStateOf("") }

            // 添加弹窗的玻璃参数：运行期固定取出厂值
            val dialogGlass = remember(showAddTorrentDialogState, isDark) {
                SettingsManager.getGlass(context, GlassTarget.Dialog, isDark)
            }

            val allDirs = remember(ServerManager.serversVersion, torrents) { DownloadDirManager.getAllDirs(context, torrents) }

            LaunchedEffect(downloadDirInput, rpcUrl, user, pass) {
                val path = downloadDirInput.trim()
                val activeServer = ServerManager.getActiveServer(context)
                val isTransmission = activeServer?.clientType == ServerConfig.CLIENT_TRANSMISSION
                val isQbittorrent = activeServer?.clientType == ServerConfig.CLIENT_QBITTORRENT
                // qBittorrent 的可用空间与目录无关，Transmission 必须知道具体路径才能查。
                if (rpcUrl.isBlank() || ((!isTransmission) && (!isQbittorrent)) ||
                    (isTransmission && path.isBlank())) {
                    freeSpaceText = ""
                } else {
                    freeSpaceText = ""
                    delay(450)
                    val (effUrl, effUser, effPass) = DialogUtils.getEffectiveCredentials(context, rpcUrl, user, pass)
                    suspendCancellableCoroutine<Unit> { continuation ->
                        var requestHandle: TorrentRepository.RequestHandle? = null
                        requestHandle = DiskSpaceRepository().fetch(activeServer.copy(rpcUrl = effUrl), effUser, effPass, path,
                            object : DiskSpaceRepository.Callback {
                                override fun onResult(sizeBytes: Long?) {
                                    if (continuation.isActive) {
                                        // 目录不存在时服务器可能回 0，这里不展示，避免误导
                                        freeSpaceText = sizeBytes?.takeIf { it > 0L }?.let {
                                            context.getString(R.string.free_space_label, FormatUtils.formatSize(it))
                                        }.orEmpty()
                                        continuation.resume(Unit)
                                    }
                                }
                            })
                        continuation.invokeOnCancellation { requestHandle?.cancel() }
                    }
                }
            }

            LiquidGlassDialog(
                onDismissRequest = {
                    showAddTorrentDialogState = false
                    initialUrlForAdd = null
                    initialFileUriForAdd = null
                    onCloseExternalAddTorrentDialog?.invoke()
                },
                backdropLayer = backdropLayer,
                boxPositionInRoot = boxPositionInRoot,
                refractionDp = dialogGlass.refraction,
                refractionHeightDp = dialogGlass.refractionHeight,
                blurRadiusDp = dialogGlass.blurRadius,
                saturationBoost = dialogGlass.saturationBoost,
                contrast = dialogGlass.contrast,
                whitePoint = dialogGlass.whitePoint,
                bottomLeftContent = {
                    if (freeSpaceText.isNotEmpty()) {
                        Text(
                            text = freeSpaceText,
                            fontSize = 13.5.sp,
                            color = palette.textSecondary
                        )
                    }
                },
                titleContent = {
                    val activeServer = remember(ServerManager.serversVersion) { ServerManager.getActiveServer(context) }
                    ServerAvatar(
                        alias = activeServer?.alias ?: "Transmission",
                        rpcUrl = activeServer?.rpcUrl ?: "",
                        avatarUri = activeServer?.avatarUri ?: "",
                        isActive = true,
                        size = 42.dp,
                        activeColor = palette.accent,
                    )
                },
                confirmButtonText = stringResource(R.string.btn_confirm),
                confirmButtonColor = palette.accent,
                onConfirm = {
                    val url = torrentUrlInput.trim()
                    val dir = downloadDirInput.trim()
                    val days = hrDaysInput.replace(Regex("[^0-9.]"), "").toDoubleOrNull() ?: 0.0
                    val uri = initialFileUriForAdd

                    showAddTorrentDialogState = false
                    initialUrlForAdd = null
                    initialFileUriForAdd = null
                    // 同步把宿主 Activity 的外部状态一起清掉，否则它仍停留在 true，
                    // 下次重建/重新触发时会带着旧地址再弹一次。
                    onCloseExternalAddTorrentDialog?.invoke()

                    DialogUtils.performAddTorrent(
                        context = context,
                        rpcUrl = rpcUrl,
                        user = user,
                        pass = pass,
                        url = url,
                        downloadDir = dir,
                        hrDays = days,
                        fileUri = uri,
                        onSuccess = {
                            viewModel.refreshTorrents(rpcUrl, user, pass)
                        }
                    )
                }
            ) {
                OutlinedTextField(
                    value = if (initialFileUriForAdd != null) (initialFileUriForAdd?.lastPathSegment ?: stringResource(R.string.msg_local_file_selected)) else torrentUrlInput,
                    onValueChange = { torrentUrlInput = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (initialFileUriForAdd != null || torrentUrlInput.isEmpty()) {
                                handlePickFile()
                            }
                        },
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.hint_torrent_url)) },
                    trailingIcon = {
                        IconButton(onClick = { handlePickFile() }) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_file_open),
                                contentDescription = stringResource(R.string.list_a11y_open_torrent_file),
                                tint = palette.accent
                            )
                        }
                    },
                    colors = outlinedFieldColors(palette)
                )

                Spacer(modifier = Modifier.height(16.dp))

                DirectoryDropdownTextField(
                    value = downloadDirInput,
                    onValueChange = { downloadDirInput = it },
                    allDirs = allDirs,
                    label = stringResource(R.string.hint_download_dir),
                    isDark = isDark
                )

                Spacer(modifier = Modifier.height(16.dp))

                OutlinedTextField(
                    value = hrDaysInput,
                    onValueChange = { hrDaysInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_hr)) },
                    trailingIcon = {
                        QuickHrSlidingSelector(
                            selectedDay = hrDaysInput,
                            onDaySelected = { hrDaysInput = it }
                        )
                    },
                    colors = outlinedFieldColors(palette)
                )
            }

        }

    }

/**
 * 具有 Kyant0 凸透镜折射与高斯模糊效果的圆形蓝色液态玻璃 FAB 按钮
 */
@android.annotation.SuppressLint("NewApi")
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LiquidGlassFab(
    onClick: () -> Unit,
    showAddDialog: Boolean,
    backdropLayer: GraphicsLayer?,
    boxPositionInRoot: Offset,
    glass: GlassParams,
    isDark: Boolean,
    modifier: Modifier = Modifier
) {
    val mainView = LocalView.current
    val palette = appPalette(isDark)
    var fabPositionInRoot by remember { mutableStateOf(Offset.Zero) }

    val fabRotation by animateFloatAsState(
        targetValue = if (showAddDialog) 135f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "fabRotation"
    )

    Surface(
        modifier = modifier
            .size(56.dp)
            .onGloballyPositioned { coordinates ->
                val loc = IntArray(2)
                mainView.getLocationOnScreen(loc)
                val offsetInWindow = coordinates.positionInWindow()
                fabPositionInRoot = Offset(
                    x = loc[0].toFloat() + offsetInWindow.x,
                    y = loc[1].toFloat() + offsetInWindow.y,
                )
            }
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (isDark) Color(0x44FFFFFF) else Color(0x33FFFFFF)),
        shadowElevation = 0.dp
    ) {
        val localOffsetX = (fabPositionInRoot.x - boxPositionInRoot.x).coerceAtLeast(0f)
        val localOffsetY = (fabPositionInRoot.y - boxPositionInRoot.y).coerceAtLeast(0f)

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            // 1. 底层：凸透镜凸面折射与磨砂玻璃 AGSL Shader (完美采样 backdropLayer 底图)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(CircleShape)
                    .liquidGlass(
                        params = glass,
                        shape = CircleShape,
                        cornerRadius = 999.dp,
                        backdropLayer = backdropLayer,
                        backdropOffset = { Offset(localOffsetX, localOffsetY) },
                        // 通透的靛蓝晶面滤镜
                        tint = palette.accent.copy(alpha = if (isDark) 0.42f else 0.38f),
                        whiteOverlay = false,
                    )
            )

            // 2. 顶层 100% 绝对清晰的白色 "+" 图标
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = stringResource(R.string.list_action_add_torrent),
                tint = Color.White,
                modifier = Modifier
                    .size(26.dp)
                    .graphicsLayer { rotationZ = fabRotation }
            )
        }
    }
}

/**
 * 种子列表区域组件
 */
@Composable
private fun TorrentListContent(
    torrents: List<Torrent>,
    isLoading: Boolean,
    errorMessage: String?,
    listState: androidx.compose.foundation.lazy.LazyListState,
    selectedIds: Set<Int>,
    isTrackerBlurEnabled: Boolean,
    isTrackerRevealed: (String) -> Boolean,
    isDark: Boolean,
    viewModel: TorrentListViewModel,
    rpcUrl: String,
    user: String,
    pass: String,
    onRetry: () -> Unit,
    onTorrentClick: (Torrent) -> Unit,
    onToggleSelection: (Int) -> Unit,
) {
    if (torrents.isEmpty() && !isLoading) {
        val palette = appPalette(isDark)
        // 三种"空"要能区分：真的没有任务 / 当前筛选没匹配到 / 请求失败
        val isFiltered = viewModel.currentFilterForUi != "All" || viewModel.currentSearchQuery.isNotBlank()
        val (title, hint) = when {
            errorMessage != null -> stringResource(R.string.list_empty_error_title) to stringResource(R.string.list_empty_error_hint)
            isFiltered -> stringResource(R.string.list_empty_filtered_title) to stringResource(R.string.list_empty_filtered_hint)
            else -> stringResource(R.string.list_empty_title) to stringResource(R.string.list_empty_hint)
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 32.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(if (errorMessage != null) R.drawable.ic_exclamation_circle else R.drawable.ic_inbox),
                    contentDescription = null,
                    tint = palette.textTertiary,
                    modifier = Modifier.size(56.dp),
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = hint,
                    color = palette.textSecondary,
                    fontSize = 13.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(onClick = onRetry) { Text(stringResource(R.string.action_retry)) }
                }
            }
        }
    } else {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 0.dp,
                end = 0.dp,
                top = 60.dp,
                bottom = 90.dp
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            items(
                items = torrents,
                key = { it.id }
            ) { torrent ->
                val isSelected = selectedIds.contains(torrent.id)
                TorrentItemCard(
                    torrent = torrent,
                    isSelected = isSelected,
                    isTrackerBlurEnabled = isTrackerBlurEnabled,
                    isTrackerRevealed = isTrackerRevealed,
                    isSelectionMode = selectedIds.isNotEmpty(),
                    onClick = {
                        if (selectedIds.isNotEmpty()) {
                            onToggleSelection(torrent.id)
                        } else {
                            onTorrentClick(torrent)
                        }
                    },
                    onLongClick = {
                        onToggleSelection(torrent.id)
                    },
                    onToggleStatus = {
                        viewModel.toggleTorrentStatus(rpcUrl, user, pass, torrent)
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

/**
 * H&R 考核天数 0 3 5 数字滑动/点击选择器
 */
@Composable
fun QuickHrSlidingSelector(
    selectedDay: String,
    onDaySelected: (String) -> Unit
) {
    val days = listOf("0", "3", "5")
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    var containerWidthPx by remember { mutableFloatStateOf(0f) }

    Row(
        modifier = Modifier
            .padding(end = 12.dp)
            .onGloballyPositioned { layoutCoordinates ->
                containerWidthPx = layoutCoordinates.size.width.toFloat()
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        if (containerWidthPx > 0f) {
                            val fraction = (offset.x / containerWidthPx).coerceIn(0f, 0.999f)
                            val index = (fraction * days.size).toInt().coerceIn(0, days.size - 1)
                            onDaySelected(days[index])
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        if (containerWidthPx > 0f) {
                            val fraction = (change.position.x / containerWidthPx).coerceIn(0f, 0.999f)
                            val index = (fraction * days.size).toInt().coerceIn(0, days.size - 1)
                            onDaySelected(days[index])
                        }
                    }
                )
            },
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        days.forEach { day ->
            val isSelected = selectedDay == day

            val animatedScale by animateFloatAsState(
                targetValue = if (isSelected) 1.45f else 1.0f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 400f),
                label = "magnifierScale"
            )

            Text(
                text = day,
                style = TextStyle(
                    fontSize = 15.sp,
                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                    color = if (isSelected) palette.accent else palette.textTertiary
                ),
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = animatedScale
                        scaleY = animatedScale
                    }
                    .clickable { onDaySelected(day) }
            )
        }
    }
}

/**
 * 删除弹窗里stringResource(R.string.list_action_delete_with_data)的默认勾选依据：只在 H&R 已经尘埃落定时才默认勾上。
 * 判定统一走 [TorrentCompletionRules]，和卡片上的 H&R 胶囊用同一套算法。
 */
private fun isHrFinished(torrent: Torrent): Boolean = TorrentCompletionRules.isHrSettled(torrent)

/** 预览样本：两个预览共用一份，避免各写一套导致深浅色预览对不上同一批数据。 */
private val previewTorrents = listOf(
    Torrent(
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
    Torrent(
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
)

/** 预览脚手架：深浅色只差底色与顶栏/底栏参数，布局本身完全一致。 */
@Composable
private fun TorrentListPreviewScaffold(
    isDark: Boolean,
    titleText: String,
    sizeText: String,
    altSpeedEnabled: Boolean,
) {
    MaterialTheme {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = if (isDark) Color(0xFF0E141D) else Color(0xFFF5F7FA),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 60.dp, bottom = 80.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(previewTorrents) { torrent ->
                        TorrentItemCard(
                            torrent = torrent,
                            isSelected = false,
                            isTrackerBlurEnabled = false,
                            onClick = {},
                            onLongClick = {},
                            onToggleStatus = {},
                        )
                    }
                }

                FloatingTopControls(
                    titleText = titleText,
                    sizeText = sizeText,
                    altSpeedEnabled = altSpeedEnabled,
                    selectedCount = 0,
                    onMenuClick = {},
                    onTurtleClick = {},
                    onCloseSelection = {},
                    onSelectAll = {},
                    onDeleteSelected = {},
                    onStartSelected = {},
                    onStopSelected = {},
                    onRenameSelected = {},
                    onSetLocationSelected = {},
                    onSetHrSelected = {},
                    onVerifySelected = {},
                    onReannounceSelected = {},
                    isDark = isDark,
                    modifier = Modifier.align(Alignment.TopCenter),
                )

                LiquidBottomBarContent(
                    dlSpeed = "1.2 MB/s",
                    ulSpeed = "1.3 MB/s",
                    onSearchQueryChange = {},
                    onSearchToggle = {},
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "主列表页 - 浅色模式", showBackground = true)
@Composable
fun TorrentListScreen_Light_Preview() {
    TorrentListPreviewScaffold(isDark = false, titleText = stringResource(R.string.list_title_all), sizeText = "58.5 GB", altSpeedEnabled = false)
}

@androidx.compose.ui.tooling.preview.Preview(name = "主列表页 - 深色模式", showBackground = true)
@Composable
fun TorrentListScreen_Dark_Preview() {
    TorrentListPreviewScaffold(isDark = true, titleText = stringResource(R.string.list_filter_downloading), sizeText = "44.2 GB", altSpeedEnabled = true)
}