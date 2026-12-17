package com.kuangru52.transsync

import kotlin.time.Duration.Companion.milliseconds

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitFirstDown
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 种子详情顶层外壳 Compose 界面 (TorrentDetailScreen.kt)
 *
 * 【作用与功能】：
 * 种子详情页的主控容器，包含以下 UI 控件与交互功能：
 * 1. 顶部控制栏 ([DetailTopBar])：支持侧滑手势返回箭头、右侧 [信息 | 节点] 横排切换分段按钮；
 * 2. 左右滑动 Page 容器：包含 [TorrentInfoScreen] (信息页) 与 [TorrentPeersScreen] (节点页) 双页面平滑左右手势滑动与关联切换；
 * 3. 联动弹窗区：响应信息页触发的重命名、修改目录、编辑 Tracker 以及 H&R 设置等 3D 液态玻璃交互弹窗。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TorrentDetailScreen(
    torrentId: Int,
    torrentHash: String = "",
    rpcUrl: String,
    user: String,
    pass: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    onPageSelected: (Int) -> Unit = {},
    // 横屏时详情只占右侧区域；不传则退回整屏宽度（详情 Activity 的用法）。
    contentWidth: Dp? = null,
    // 横屏三栏：信息页和节点页并排放，不再用左右滑动的分页。
    splitColumns: Boolean = false,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val scope = rememberCoroutineScope()

    // 只记录"落定"后的页码；拖动进度一律在绘制阶段读取，避免拖动时整页重组。
    var currentPage by remember { mutableIntStateOf(0) }
    LaunchedEffect(currentPage) { onPageSelected(currentPage) }

    var torrentInfoState by remember { mutableStateOf<Torrent?>(null) }
    var peersState by remember { mutableStateOf<List<Peer>>(emptyList()) }
    var isPeersRefreshing by remember { mutableStateOf(value = false) }

    val isInspection = LocalInspectionMode.current
    val graphicsContext = LocalGraphicsContext.current
    // 整个详情页只用一个离屏图层，页面切换不需要重建（重建一次就要新建并释放一个全屏 GraphicLayer）。
    val backdropLayer = remember(torrentId, isInspection, graphicsContext) {
        if (!isInspection) {
            try {
                graphicsContext.createGraphicsLayer()
            } catch (_: Exception) { null }
        } else null
    }
    DisposableEffect(torrentId, isInspection) {
        onDispose {
            if (backdropLayer != null) {
                try {
                    graphicsContext.releaseGraphicsLayer(backdropLayer)
                } catch (_: Exception) {}
            }
        }
    }

    var detailViewLocation by remember { mutableStateOf(Offset.Zero) }

    // 详情网络请求统一交给 Repository；重新加载时取消上一轮详情及附属请求。
    val detailRepository = remember { TorrentDetailRepository() }
    var detailRequestHandle by remember { mutableStateOf<TorrentRepository.RequestHandle?>(null) }
    var detailError by remember { mutableStateOf<String?>(null) }
    var isDetailRefreshing by remember { mutableStateOf(false) }
    var detailInFlight by remember { mutableStateOf(false) }

    // silent = true 表示自动轮询触发的静默刷新：不弹 Toast，也不把界面切回"加载中"。
    fun loadDetail(silent: Boolean) {
        if (torrentId == -1 && torrentHash.isBlank()) return
        if (rpcUrl.isBlank()) return
        // 上一轮还没回来就跳过这一拍，避免慢服务器被自己反复取消
        if (silent && detailInFlight) return
        detailRequestHandle?.cancel()
        detailInFlight = true
        if (!silent) isDetailRefreshing = true
        val (effUrl, effUser, effPass) = DialogUtils.getEffectiveCredentials(context, rpcUrl, user, pass)
        detailRequestHandle = detailRepository.fetch(
            server = ServerManager.getActiveServer(context),
            rpcUrl = effUrl,
            username = effUser,
            password = effPass,
            torrentId = torrentId,
            torrentHash = torrentHash,
            callback = object : TorrentDetailRepository.Callback {
                override fun onUpdated(torrent: Torrent, peers: List<Peer>?) {
                    detailInFlight = false
                    detailError = null
                    isDetailRefreshing = false
                    torrentInfoState = torrent
                    if (peers != null) peersState = peers
                }

                override fun onError(error: AppError) {
                    detailInFlight = false
                    isDetailRefreshing = false
                    // 仓库层只给资源 + 参数，这里一次性按当前语言解析
                    val message = error.text(context)
                    detailError = message.ifBlank { null }
                    if (!silent && message.isNotBlank()) {
                        android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )
    }

    DisposableEffect(rpcUrl, torrentId, torrentHash) {
        onDispose { detailRequestHandle?.cancel() }
    }

    // 重新汇报节点函数
    val reannouncePeers = {
        val (effUrl, effUser, effPass) = DialogUtils.getEffectiveCredentials(context, rpcUrl, user, pass)
        if ((torrentId != -1) && (effUrl.isNotEmpty())) {
            val activeServer = ServerManager.getActiveServer(context)

            if (activeServer?.clientType == ServerConfig.CLIENT_QBITTORRENT) {
                val qbitService = QBittorrentClient.getService(effUrl)
                val targetHash = torrentInfoState?.hash ?: ""

                val doQbitReannounce = {
                    isPeersRefreshing = true
                    QbitAuthenticatedRequest.enqueue(qbitService, effUser, effPass,
                        { qbitService.reannounceTorrents(targetHash.ifEmpty { "all" }) }, object : retrofit2.Callback<String> {
                        override fun onResponse(call: retrofit2.Call<String>, response: retrofit2.Response<String>) {
                            isPeersRefreshing = false
                            if ((response.isSuccessful) || (response.code() == 200)) {
                                android.widget.Toast.makeText(context, R.string.msg_reannounce_success, android.widget.Toast.LENGTH_SHORT).show()
                                loadDetail(silent = false)
                            } else {
                                android.widget.Toast.makeText(context, context.getString(R.string.msg_update_failed, response.code()), android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                        override fun onFailure(call: retrofit2.Call<String>, t: Throwable) {
                            isPeersRefreshing = false
                            android.widget.Toast.makeText(context, R.string.msg_network_error, android.widget.Toast.LENGTH_SHORT).show()
                        }
                    })
                }

                doQbitReannounce()
            } else {
                val service = TransmissionClient.getService(effUrl, effUser, effPass)
                val request = RpcRequest("torrent-reannounce", mapOf("ids" to listOf(torrentId)))

                isPeersRefreshing = true
                service.rpc(effUrl, null, request).enqueue(object : retrofit2.Callback<RpcResponse<Map<String, Any>>> {
                    override fun onResponse(
                        call: retrofit2.Call<RpcResponse<Map<String, Any>>>,
                        response: retrofit2.Response<RpcResponse<Map<String, Any>>>
                    ) {
                        isPeersRefreshing = false
                        if (response.isSuccessful) {
                            android.widget.Toast.makeText(context, R.string.msg_reannounce_success, android.widget.Toast.LENGTH_SHORT).show()
                            loadDetail(silent = false)
                        } else {
                            android.widget.Toast.makeText(context, context.getString(R.string.msg_update_failed, response.code()), android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }

                    override fun onFailure(
                        call: retrofit2.Call<RpcResponse<Map<String, Any>>>,
                        t: Throwable
                    ) {
                        isPeersRefreshing = false
                        android.widget.Toast.makeText(context, R.string.msg_network_error, android.widget.Toast.LENGTH_SHORT).show()
                    }
                })
            }
        }
    }

    // 首屏立即加载，之后每 5 秒静默轮询，避免详情页的速度/进度在打开后就冻住。
    LaunchedEffect(torrentId, torrentHash, rpcUrl) {
        loadDetail(silent = false)
        while (true) {
            kotlinx.coroutines.delay(5000.milliseconds)
            loadDetail(silent = true)
        }
    }

    // 底图离屏录制只需要"够新鲜"：250ms 一次，且只在绘制阶段读 tick，不会触发重组。
    var backdropTick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(250.milliseconds)
            backdropTick++
        }
    }

    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val fullWidth: Dp = contentWidth ?: configuration.screenWidthDp.dp
    // 并排时给信息页多一点（它里面是两列指标卡，太窄会换行）
    val pageWidth: Dp = if (splitColumns) fullWidth * 0.55f else fullWidth
    val peersWidth: Dp = if (splitColumns) fullWidth - pageWidth else fullWidth
    val screenWidthPx = with(density) { pageWidth.toPx() }

    val pageOffsetAnim = remember { Animatable(0f) }
    // 拖拽过程中的位移单独存一份 state：pointer 回调处在 restricted suspend 作用域里，
    // 不能直接调用 Animatable.snapTo。原先每个移动事件都 launch 一个协程去 snap，
    // 事件比帧还密时会堆积几十个协程抢同一个 Animatable。现在拖动只改这个值，
    // 手指抬起时再一次性 snap + 动画收尾。
    var dragPx by remember { mutableStateOf<Float?>(null) }
    fun currentOffsetPx(): Float = dragPx ?: pageOffsetAnim.value

    // 返回键监听：在节点页按返回键先平滑滑回信息页，在信息页则直接退出详情页。
    BackHandler(enabled = currentPage == 1 && !splitColumns) {
        scope.launch {
            pageOffsetAnim.animateTo(
                targetValue = 0f,
                animationSpec = AppMotion.slide
            )
            currentPage = 0
        }
    }

    var lastDragAmount by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                val px = currentOffsetPx()
                translationX = if (px < 0f) -px else 0f
            }
            .pointerInput(splitColumns) {
                // 并排模式两页都在屏幕上，没有"翻页"这回事，横向手势交还给内容自己
                if (splitColumns) return@pointerInput
                coroutineScope {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val startX = down.position.x
                            val startY = down.position.y
                            var isDragging = false
                            var isHorizontalGesture = false
                            lastDragAmount = 0f

                            while (true) {
                                val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                                val changes = event.changes
                                val pointer = changes.find { it.id == down.id } ?: break

                                if (!pointer.pressed) break

                                val dx = pointer.position.x - startX
                                val dy = pointer.position.y - startY

                                if (!isDragging) {
                                    val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                                    if (dist > viewConfiguration.touchSlop) {
                                        if (kotlin.math.abs(dx) > kotlin.math.abs(dy) * 1.5f) {
                                            isDragging = true
                                            isHorizontalGesture = true
                                        } else {
                                            // 上下滑动放行给列表
                                            break
                                        }
                                    }
                                }

                                if (isHorizontalGesture) {
                                    pointer.consume()
                                    val dragAmount = pointer.position.x - pointer.previousPosition.x
                                    lastDragAmount = dragAmount
                                    val currentPx = currentOffsetPx()
                                    // 严格区分：在节点页时绝对限制在 0..screenWidthPx，绝不能向右滑动时超出 0 触发退出！
                                    // 只有在信息页(0)时，向右滑动才允许负数阻尼触发退出动画。
                                    val newOffset = if (currentPx > screenWidthPx * 0.5f) {
                                        (currentOffsetPx() - dragAmount).coerceIn(0f, screenWidthPx)
                                    } else {
                                        (currentOffsetPx() - dragAmount).coerceIn(-screenWidthPx, screenWidthPx)
                                    }
                                    // 拖动期间只更新 state，不起协程；收尾动画前再一次性 snap 到位。
                                    dragPx = newOffset
                                }
                            }

                            if (isHorizontalGesture) {
                                val currentPx = currentOffsetPx()
                                val isCurrentlyPeers = currentPx > screenWidthPx * 0.5f

                                val targetOffset = when {
                                    // 在节点页(1)：只有当向右划（滑动过半或向右划动距离大）时，才回到信息页(0)；否则（向左划或原地不动）保持在节点页(1)！
                                    isCurrentlyPeers && (currentPx < screenWidthPx * 0.5f || lastDragAmount > 6f) -> 0f
                                    isCurrentlyPeers -> screenWidthPx
                                    // 仅在信息页(0)：向右划超过阈值（currentPx < -80f 或快速右划） -> 触发滑出屏幕并退出详情页
                                    !isCurrentlyPeers && (currentPx < -80f || lastDragAmount > 12f) -> -screenWidthPx
                                    // 仅在信息页(0)：向左划或滑动过半 -> 进入节点页(1)
                                    !isCurrentlyPeers && (lastDragAmount < -6f || currentPx > screenWidthPx * 0.5f) -> screenWidthPx
                                    else -> 0f
                                }

                                // 松手瞬间就把页码切过去，别等滑页动画播完（否则顶栏高亮慢一拍）
                                val settledPage = if (targetOffset == screenWidthPx) 1 else 0
                                if (targetOffset != -screenWidthPx) {
                                    currentPage = settledPage
                                }

                                launch {
                                    dragPx?.let { pageOffsetAnim.snapTo(it) }
                                    dragPx = null
                                    pageOffsetAnim.animateTo(
                                        targetValue = targetOffset,
                                        animationSpec = AppMotion.slide
                                    )
                                    if (targetOffset == -screenWidthPx) {
                                        onBackClick()
                                    } else {
                                        currentPage = settledPage
                                    }
                                }
                            }
                        }
                    }
                }
            }
    ) {
        // 返回侧滑时的变暗遮罩：透明度在绘制阶段算，避免每帧重组
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val px = currentOffsetPx()
                    if (px < 0f) {
                        drawRect(Color.Black, alpha = (-px / screenWidthPx).coerceIn(0f, 0.6f))
                    }
                }
        )

        // 1. 被 backdropLayer 离屏录制的底图采样层 (包含全局唯一壁纸 + 信息页 + 节点页超宽画布)
        val detailView = LocalView.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coordinates ->
                    val loc = IntArray(2)
                    detailView.getLocationOnScreen(loc)
                    val offsetInWindow = coordinates.positionInWindow()
                    detailViewLocation = Offset(
                        x = loc[0].toFloat() + offsetInWindow.x,
                        y = loc[1].toFloat() + offsetInWindow.y,
                    )
                }
                .drawWithContent {
                    // 读一次 tick：每次节拍都会触发重绘，从而刷新离屏录制出来的底图
                    if (backdropTick >= 0L && backdropLayer != null) {
                        try {
                            backdropLayer.record {
                                this@drawWithContent.drawContent()
                            }
                        } catch (_: Exception) {}
                    }
                    drawContent()
                }
        ) {
            // 全局唯一一张沉浸式壁纸 (从 $y = 0$ 最顶端开始铺满全屏，录制进 backdropLayer 中供详情页所有弹窗提取极致折射与磨砂玻璃)
            WallpaperBackground()

            // 超宽无缝平移 Row (信息页 100% 屏宽 + 节点页 100% 屏宽)
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .wrapContentWidth(align = Alignment.Start, unbounded = true)
                    .graphicsLayer {
                        val px = currentOffsetPx()
                        translationX = if (px < 0f) 0f else -px
                    }
            ) {
                // 左侧 Page 0: 信息页 (TorrentInfoScreen)
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .requiredWidth(pageWidth)
                        .statusBarsPadding()
                        .clipToBounds()
                ) {
                    TorrentInfoScreen(
                        torrent = torrentInfoState,
                        rpcUrl = rpcUrl,
                        user = user,
                        pass = pass,
                        backdropLayer = backdropLayer,
                        boxPositionInRoot = detailViewLocation,
                        errorMessage = detailError,
                        isRefreshing = isDetailRefreshing,
                        onRefresh = { loadDetail(silent = false) },
                    )
                }

                // 右侧 Page 1: 节点页 (TorrentPeersScreen)
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .requiredWidth(peersWidth)
                        .statusBarsPadding()
                        .clipToBounds()
                ) {
                    TorrentPeersScreen(
                        peers = peersState,
                        isRefreshing = isPeersRefreshing,
                        onRefresh = { reannouncePeers() }
                    )
                }
            }
        }

        // 2. 顶层悬浮控制栏 (不在 backdropLayer 内部录制，彻底防止 RenderNode 递归绘制崩溃)
        DetailTopBar(
            currentPage = if (splitColumns) 0 else currentPage,
            showTabs = !splitColumns,
            backSwipeRatio = {
                val px = currentOffsetPx()
                if (px < 0f) (-px / 120f).coerceIn(0f, 1f) else 0f
            },
            backdropLayer = backdropLayer,
            onTabSelected = { index ->
                // 先切页码再起动画：顶栏高亮、对侧数据加载都立刻跟上手指，
                // 否则要等整段滑页动画播完才生效，看起来就是"标记慢一拍"。
                currentPage = index
                scope.launch {
                    pageOffsetAnim.animateTo(
                        targetValue = if (index == 1) screenWidthPx else 0f,
                        animationSpec = AppMotion.slide
                    )
                    currentPage = index
                }
            },
            onBackClick = onBackClick,
            isDark = isDark,
            modifier = Modifier
                .statusBarsPadding()
                .align(Alignment.TopCenter)
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
fun TorrentDetailScreenPreview() {
    MaterialTheme {
        TorrentDetailScreen(
            torrentId = 1,
            rpcUrl = "",
            user = "",
            pass = "",
            onBackClick = {}
        )
    }
}
