package com.kuangru52.transsync

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response

/**
 * 完整设置交互 Compose 界面 (SettingsScreen.kt)
 *
 * 【作用与功能】：
 * 涵盖全应用核心配置功能的独立设置 UI 界面，包含以下卡片与交互控件：
 * 1. 服务器连接配置卡片：展开式多服务器管理列表，支持一键切换、编辑、删除与调起 ServerEditDialog 添加服务器；
 * 2. 主题与壁纸卡片：包含外观主题三分段切换按键、背景壁纸模式切换器、本地图片轮播选择器与实时高斯模糊度调节 [LiquidGlassSlider]；
 * 3. 自定义 Tracker 映射卡片：一键调起大弹窗编辑 domain=label 映射表，支持备份导出至 Downloads 与恢复导入 .ini 备份文件；
 * 4. 隐私模式卡片：提供一键隐藏种子敏感名称的开关切换；
 * 5. 应用语言卡片：提供跟随系统 / 简体中文 / English 横排三分段语言切换按键。
 */
@Composable
fun SettingsScreen(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    var serversList by remember { mutableStateOf(ServerManager.getServers(context)) }
    var activeServer by remember { mutableStateOf(ServerManager.getActiveServer(context)) }

    var currentThemeMode by remember { mutableStateOf(SettingsManager.getThemeMode(context)) }
    var currentLanguage by remember { mutableStateOf(SettingsManager.getLanguage(context)) }
    var isPrivacyMode by remember { mutableStateOf(SettingsManager.isPrivacyMode(context)) }
    var isPeerGeoEnabled by remember { mutableStateOf(SettingsManager.isPeerGeoEnabled(context)) }
    var customTrackerMappings by remember { mutableStateOf(SettingsManager.getCustomTrackerMappings(context)) }
    var updateInfoState by remember { mutableStateOf(UpdateCheckUtils.cachedUpdateInfo) }
    var showSettingsUpdateDialogState by remember { mutableStateOf(value = false) }

    var currentWallpaperMode by remember { mutableStateOf(SettingsManager.getWallpaperMode(context)) }
    var localWallpaperUris by remember { mutableStateOf(SettingsManager.getLocalWallpaperUris(context)) }
    var wallpaperBlur by remember { mutableFloatStateOf(SettingsManager.getWallpaperBlur(context)) }

    val multipleImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            val internalPaths = mutableListOf<String>()
            val wallpaperDir = java.io.File(context.filesDir, "wallpapers")
            if (!wallpaperDir.exists()) wallpaperDir.mkdirs()

            // 清理旧本地壁纸缓存
            wallpaperDir.listFiles()?.forEach { it.delete() }

            uris.forEachIndexed { index, uri ->
                try {
                    // 尝试获取持久化 Uri 权限
                    try {
                        context.contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Exception) {}

                    // 核心修复：复制图片到应用私有目录，彻底保障冷启动 100% 永久有效！
                    val destFile = java.io.File(wallpaperDir, "local_wall_$index.jpg")
                    val inputStream = context.contentResolver.openInputStream(uri)
                    if (inputStream != null) {
                        destFile.outputStream().use { output ->
                            inputStream.copyTo(output)
                        }
                        inputStream.close()
                        internalPaths.add(destFile.absolutePath)
                    } else {
                        internalPaths.add(uri.toString())
                    }
                } catch (e: Exception) {
                    AppLog.e("SettingsScreen", e)
                    internalPaths.add(uri.toString())
                }
            }

            if (internalPaths.isNotEmpty()) {
                localWallpaperUris = internalPaths
                SettingsManager.setLocalWallpaperUris(context, internalPaths)
                Toast.makeText(context, context.getString(R.string.msg_saved_wallpapers, internalPaths.size), Toast.LENGTH_SHORT).show()
            }
        }
    }

    var editingServerTarget by remember { mutableStateOf<ServerConfig?>(null) }
    var serverToDeleteTarget by remember { mutableStateOf<ServerConfig?>(null) }
    var showCreateServerDialog by remember { mutableStateOf(value = false) }
    var showAddTrackerDialog by remember { mutableStateOf(value = false) }

    val dialogSessionKey = remember(
        showAddTrackerDialog,
        serverToDeleteTarget,
        editingServerTarget,
        showCreateServerDialog,
    ) {
        java.util.UUID.randomUUID().toString()
    }

    val isInspection = LocalInspectionMode.current
    val graphicsContext = LocalGraphicsContext.current
    val backdropLayer = remember(dialogSessionKey, isInspection) {
        if (!isInspection) {
            try {
                graphicsContext.createGraphicsLayer()
            } catch (_: Exception) { null }
        } else null
    }
    // 只录壁纸的图层：顶栏玻璃贴在自己所属的内容里，绝不能用 backdropLayer（那样是把
    // 正在录制的层画进自己内部，渲染线程会无限递归直接 SIGSEGV），只能用壁纸层采样。
    val wallpaperLayer = remember(dialogSessionKey, isInspection) {
        if (!isInspection) {
            try {
                graphicsContext.createGraphicsLayer()
            } catch (_: Exception) { null }
        } else null
    }
    DisposableEffect(dialogSessionKey, isInspection) {
        onDispose {
            if (backdropLayer != null) {
                try {
                    graphicsContext.releaseGraphicsLayer(backdropLayer)
                } catch (_: Exception) {}
            }
            if (wallpaperLayer != null) {
                try {
                    graphicsContext.releaseGraphicsLayer(wallpaperLayer)
                } catch (_: Exception) {}
            }
        }
    }

    // 从左往右滑动返回/退出手势偏移量
    var swipeOffsetX by remember { mutableFloatStateOf(0f) }
    val animatedSwipeOffset by animateFloatAsState(
        targetValue = swipeOffsetX,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 400f),
        label = "swipeOffset",
    )

    val palette = appPalette(isDark)
    val cardBgColor = palette.card
    val cardBorderColor = palette.border
    val primaryTextColor = palette.textPrimary
    val secondaryTextColor = palette.textSecondary
    val accentColor = palette.accent

    val settingsView = LocalView.current
    var settingsViewLocation by remember { mutableStateOf(Offset.Zero) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { coordinates ->
                val loc = IntArray(2)
                settingsView.getLocationOnScreen(loc)
                val offsetInWindow = coordinates.positionInWindow()
                settingsViewLocation = Offset(
                    x = loc[0].toFloat() + offsetInWindow.x,
                    y = loc[1].toFloat() + offsetInWindow.y,
                )
            }
            .graphicsLayer {
                translationX = animatedSwipeOffset
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {
                        swipeOffsetX = 0f
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        if ((dragAmount > 0) || (swipeOffsetX > 0)) {
                            change.consume()
                            swipeOffsetX = (swipeOffsetX + dragAmount).coerceAtLeast(0f)
                        }
                    },
                    onDragEnd = {
                        if (swipeOffsetX > 120.dp.toPx()) {
                            onBackClick()
                        } else {
                            swipeOffsetX = 0f
                        }
                    },
                    onDragCancel = {
                        swipeOffsetX = 0f
                    }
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
        // 壁纸层：单独录一份只含壁纸的图层，供顶栏玻璃采样用。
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

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = if (currentWallpaperMode != "none") Color.Transparent else if (isDark) Color(0xFF0E141D) else Color(0xFFF5F7FA),
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {},
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(innerPadding)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 64.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                // 1. 服务器连接配置卡片
                ServerSectionCard(
                    servers = serversList,
                    activeServerId = activeServer?.id ?: "",
                    palette = palette,
                    isPrivacyMode = isPrivacyMode,
                    onSelect = { server ->
                        ServerManager.setActiveServer(context, server.id)
                        serversList = ServerManager.getServers(context)
                        activeServer = ServerManager.getActiveServer(context)
                        Toast.makeText(context, context.getString(R.string.msg_switching), Toast.LENGTH_SHORT).show()
                        AppRestartUtils.restartApp(context)
                    },
                    onEdit = { server -> editingServerTarget = server },
                    onDelete = { server -> serverToDeleteTarget = server },
                    onAdd = { showCreateServerDialog = true },
                )

                // 2. 主题与壁纸卡片 (折叠开合 + 模式切换 + Bing 壁纸 + 本地轮播 + 实时高斯模糊 Slider)
                ThemeWallpaperCard(
                    palette = palette,
                    themeMode = currentThemeMode,
                    wallpaperMode = currentWallpaperMode,
                    localWallpaperCount = localWallpaperUris.size,
                    wallpaperBlur = wallpaperBlur,
                    onThemeSelected = { mode ->
                        currentThemeMode = mode
                        SettingsManager.setThemeMode(context, mode)
                    },
                    onWallpaperModeSelected = { mode ->
                        currentWallpaperMode = mode
                        SettingsManager.setWallpaperMode(context, mode)
                    },
                    onPickLocalImages = { multipleImagePickerLauncher.launch("image/*") },
                    onWallpaperBlurChange = { value ->
                        wallpaperBlur = value
                        SettingsManager.setWallpaperBlur(context, value)
                    },
                )

                // 3. 自定义 Tracker 映射卡片
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = cardBgColor,
                    border = BorderStroke(1.dp, cardBorderColor)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_title_custom_trackers),
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = primaryTextColor
                        )
                        IconButton(onClick = { showAddTrackerDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = stringResource(R.string.settings_action_edit_or_add),
                                tint = accentColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }

                // 4. 隐私与安全卡片 (隐私模式开关)
                // 4. 隐私与安全卡片 (隐私模式开关)
                PrivacySecurityCard(
                    palette = palette,
                    isPrivacyMode = isPrivacyMode,
                    isPeerGeoEnabled = isPeerGeoEnabled,
                    onPrivacyModeChange = { enabled ->
                        isPrivacyMode = enabled
                        SettingsManager.setPrivacyMode(context, enabled)
                    },
                    onPeerGeoChange = { enabled ->
                        isPeerGeoEnabled = enabled
                        SettingsManager.setPeerGeoEnabled(context, enabled)
                    },
                )

                // 5. 应用语言卡片 (折叠开合 + 语言切换)
                // 5. 应用语言卡片 (折叠开合 + 语言切换)
                LanguageCard(
                    palette = palette,
                    language = currentLanguage,
                    onLanguageSelected = { lang ->
                        currentLanguage = lang
                        SettingsManager.setLanguage(context, lang)
                    },
                )

                // 6. 底部居中版本号 (彩蛋：连点 5 次切换开发者模式，支持 GitHub Releases 在线更新提醒)
                // 6. 底部居中版本号
                LaunchedEffect(Unit) {
                    if (updateInfoState == null) {
                        updateInfoState = UpdateCheckUtils.checkForUpdates(context)
                    }
                }

                SettingsVersionFooter(
                    palette = palette,
                    updateInfo = updateInfoState,
                    onShowUpdate = { showSettingsUpdateDialogState = true },
                )
            }

            val backSwipeRatio = with(LocalDensity.current) { (animatedSwipeOffset / 120.dp.toPx()).coerceIn(0f, 1f) }

            SettingsTopBar(
                onBackClick = onBackClick,
                backSwipeRatio = backSwipeRatio,
                backdropLayer = wallpaperLayer,
                isDark = isDark,
                modifier = Modifier.align(Alignment.TopStart)
            )
        }
    }
}

    SettingsDialogs(
        isDark = isDark,
        backdropLayer = backdropLayer,
        boxPositionInRoot = settingsViewLocation,
        activeServerId = activeServer?.id ?: "",
        customTrackerMappings = customTrackerMappings,
        serverToDelete = serverToDeleteTarget,
        editingServer = editingServerTarget,
        showCreateServerDialog = showCreateServerDialog,
        showAddTrackerDialog = showAddTrackerDialog,
        updateInfo = updateInfoState,
        showUpdateDialog = showSettingsUpdateDialogState,
        onSaveTrackerMappings = { updatedMap ->
            SettingsManager.saveCustomTrackerMappings(context, updatedMap)
            customTrackerMappings = SettingsManager.getCustomTrackerMappings(context)
            showAddTrackerDialog = false
        },
        onDismissTrackerDialog = { showAddTrackerDialog = false },
        onConfirmDelete = { serverToDelete ->
            val isDeletingActiveServer = serverToDelete.id == (activeServer?.id ?: "")
            ServerManager.deleteServer(context, serverToDelete.id)
            val remainingServers = ServerManager.getServers(context)
            serversList = remainingServers
            activeServer = ServerManager.getActiveServer(context)
            serverToDeleteTarget = null

            if (remainingServers.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.msg_server_deleted_returning), Toast.LENGTH_SHORT).show()
                val intent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                }
                context.startActivity(intent)
                context.findActivity()?.finish()
            } else if (isDeletingActiveServer) {
                Toast.makeText(context, context.getString(R.string.msg_switching), Toast.LENGTH_SHORT).show()
                AppRestartUtils.restartApp(context)
            } else {
                Toast.makeText(context, context.getString(R.string.msg_server_deleted), Toast.LENGTH_SHORT).show()
            }
        },
        onDismissDelete = { serverToDeleteTarget = null },
        onSaveEditedServer = { updatedServer, wasActive ->
            ServerManager.saveServer(context, updatedServer)
            serversList = ServerManager.getServers(context)
            activeServer = ServerManager.getActiveServer(context)
            editingServerTarget = null
            if (wasActive) {
                Toast.makeText(context, context.getString(R.string.msg_switching), Toast.LENGTH_SHORT).show()
                AppRestartUtils.restartApp(context)
            }
        },
        onDismissEdit = { editingServerTarget = null },
        onCreateServer = { newServer ->
            ServerManager.saveServer(context, newServer)
            serversList = ServerManager.getServers(context)
            activeServer = ServerManager.getActiveServer(context)
            showCreateServerDialog = false
        },
        onDismissCreate = { showCreateServerDialog = false },
        onDismissUpdate = { showSettingsUpdateDialogState = false },
    )
}

/**
 * 设置页的五个弹窗收口在这里。
 *
 * 之前它们散在主界面函数体尾部（缩进只有 4 格、和卡片逻辑搅在一起），主函数一路涨到 900 行。
 * 现在主界面只负责「状态 + 卡片」，弹窗按各自的显示条件在这里统一编排，
 * 所有副作用（建服务器、删服务器、重启 App）仍然通过回调交回主界面执行。
 */
@Composable
private fun SettingsDialogs(
    isDark: Boolean,
    backdropLayer: GraphicsLayer?,
    boxPositionInRoot: Offset,
    activeServerId: String,
    customTrackerMappings: Map<String, String>,
    serverToDelete: ServerConfig?,
    editingServer: ServerConfig?,
    showCreateServerDialog: Boolean,
    showAddTrackerDialog: Boolean,
    updateInfo: UpdateInfo?,
    showUpdateDialog: Boolean,
    onSaveTrackerMappings: (Map<String, String>) -> Unit,
    onDismissTrackerDialog: () -> Unit,
    onConfirmDelete: (ServerConfig) -> Unit,
    onDismissDelete: () -> Unit,
    onSaveEditedServer: (ServerConfig, Boolean) -> Unit,
    onDismissEdit: () -> Unit,
    onCreateServer: (ServerConfig) -> Unit,
    onDismissCreate: () -> Unit,
    onDismissUpdate: () -> Unit,
) {
    val palette = appPalette(isDark)

    // 1. 自定义 Tracker 映射
    if (showAddTrackerDialog) {
        AddCustomTrackerDialog(
            existingMappings = customTrackerMappings,
            backdropLayer = backdropLayer,
            boxPositionInRoot = boxPositionInRoot,
            onSave = onSaveTrackerMappings,
            onDismiss = onDismissTrackerDialog,
        )
    }

    // 2. 删除服务器二次确认
    serverToDelete?.let { target ->
        LiquidGlassDialog(
            onDismissRequest = onDismissDelete,
            backdropLayer = backdropLayer,
            boxPositionInRoot = boxPositionInRoot,
            title = stringResource(R.string.dialog_delete_server_title),
            confirmButtonText = stringResource(R.string.btn_delete),
            confirmButtonColor = palette.statusError,
            onConfirm = { onConfirmDelete(target) },
        ) {
            Text(
                text = stringResource(R.string.dialog_delete_server_text, target.alias.ifEmpty { "Transmission" }),
                fontSize = 15.sp,
                color = palette.textPrimary,
            )
        }
    }

    // 3. 编辑已有服务器
    editingServer?.let { server ->
        ServerEditDialog(
            initialServer = server,
            backdropLayer = backdropLayer,
            boxPositionInRoot = boxPositionInRoot,
            onSave = { updated -> onSaveEditedServer(updated, server.id == activeServerId) },
            onDismiss = onDismissEdit,
        )
    }

    // 4. 新增服务器
    if (showCreateServerDialog) {
        ServerEditDialog(
            initialServer = null,
            backdropLayer = backdropLayer,
            boxPositionInRoot = boxPositionInRoot,
            onSave = { newServer -> onCreateServer(newServer) },
            onDismiss = onDismissCreate,
        )
    }

    // 5. 版本更新提示
    if (showUpdateDialog && updateInfo != null) {
        AppUpdateDialog(
            updateInfo = updateInfo,
            backdropLayer = backdropLayer,
            boxPositionInRoot = boxPositionInRoot,
            onDismiss = onDismissUpdate,
        )
    }
}

/**
 * 设置页第 1 张卡：服务器连接配置。
 *
 * 折叠态自己管，外部只喂数据和动作 —— 真正会写磁盘的stringResource(R.string.settings_restart_after_switch)仍留在 SettingsScreen，
 * 这样这个组件保持无副作用，也方便以后单测/预览。
 */
@Composable
private fun ServerSectionCard(
    servers: List<ServerConfig>,
    activeServerId: String,
    palette: AppPalette,
    isPrivacyMode: Boolean,
    onSelect: (ServerConfig) -> Unit,
    onEdit: (ServerConfig) -> Unit,
    onDelete: (ServerConfig) -> Unit,
    onAdd: () -> Unit,
) {
    var isExpanded by remember { mutableStateOf(true) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { isExpanded = !isExpanded }
                ) {
                    Text(
                        text = stringResource(R.string.settings_title_server),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        painter = painterResource(id = if (isExpanded) R.drawable.ic_arrow_down else R.drawable.ic_arrow_right),
                        contentDescription = if (isExpanded) stringResource(R.string.settings_collapse_list) else stringResource(R.string.settings_expand_list),
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }

                IconButton(onClick = onAdd) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = stringResource(R.string.settings_action_add),
                        tint = palette.accent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            if (isExpanded) {
                Spacer(modifier = Modifier.height(10.dp))
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    servers.forEach { server ->
                        val isActive = server.id == activeServerId
                        ServerRow(
                            server = server,
                            isActive = isActive,
                            palette = palette,
                            isPrivacyMode = isPrivacyMode,
                            onSelect = { if (!isActive) onSelect(server) },
                            onEdit = { onEdit(server) },
                            onDelete = { onDelete(server) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerRow(
    server: ServerConfig,
    isActive: Boolean,
    palette: AppPalette,
    isPrivacyMode: Boolean,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(12.dp),
        color = if (isActive) palette.accentSurface else palette.chip,
        border = BorderStroke(1.dp, if (isActive) palette.accent else palette.border)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ServerAvatar(
                alias = server.alias,
                rpcUrl = server.rpcUrl,
                avatarUri = server.avatarUri,
                isActive = isActive,
                size = 36.dp,
                activeColor = palette.accent
            )

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = server.alias.ifEmpty { "Transmission" },
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) "(qBittorrent)" else "(Transmission)",
                        fontSize = 11.5.sp,
                        color = palette.textSecondary
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = server.rpcUrl,
                    fontSize = 12.sp,
                    color = palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (isPrivacyMode) Modifier.blur(6.dp) else Modifier
                )
            }

            IconButton(onClick = onEdit, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = stringResource(R.string.settings_action_edit),
                    tint = palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(modifier = Modifier.width(4.dp))

            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.settings_action_delete),
                    tint = palette.statusError,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * 设置页第 2 张卡：主题与壁纸。
 *
 * 只负责"呈现 + 上报选择"，写 SettingsManager 的事全由外边做，避免两处都写偏好设置。
 */
@Composable
private fun ThemeWallpaperCard(
    palette: AppPalette,
    themeMode: String,
    wallpaperMode: String,
    localWallpaperCount: Int,
    wallpaperBlur: Float,
    onThemeSelected: (String) -> Unit,
    onWallpaperModeSelected: (String) -> Unit,
    onPickLocalImages: () -> Unit,
    onWallpaperBlurChange: (Float) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(true) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = spring(dampingRatio = 0.8f, stiffness = 350f))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_title_theme_wallpaper),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isExpanded) stringResource(R.string.info_collapse) else stringResource(R.string.info_expand),
                    tint = palette.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (isExpanded) {
                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = stringResource(R.string.settings_title_theme),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))

                CompactSegmentedGroup(
                    options = listOf(
                        stringResource(R.string.settings_theme_system) to "system",
                        stringResource(R.string.settings_theme_light) to "light",
                        stringResource(R.string.settings_theme_dark) to "dark"
                    ),
                    selectedKey = themeMode,
                    onOptionSelected = onThemeSelected
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = stringResource(R.string.label_wallpaper_mode),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.textSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))

                CompactSegmentedGroup(
                    options = listOf(
                        stringResource(R.string.wallpaper_none) to "none",
                        stringResource(R.string.wallpaper_bing) to "bing",
                        stringResource(R.string.wallpaper_local) to "local"
                    ),
                    selectedKey = wallpaperMode,
                    onOptionSelected = onWallpaperModeSelected
                )

                if (wallpaperMode == "local") {
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onPickLocalImages,
                            shape = RoundedCornerShape(100.dp),
                            modifier = Modifier.height(36.dp)
                        ) {
                            Text(stringResource(R.string.btn_select_local_images), fontSize = 12.5.sp, color = palette.textPrimary)
                        }

                        Text(
                            text = if (localWallpaperCount > 0) {
                                stringResource(R.string.local_wallpaper_selected, localWallpaperCount)
                            } else {
                                stringResource(R.string.msg_no_images_selected)
                            },
                            fontSize = 11.5.sp,
                            color = palette.textSecondary
                        )
                    }
                }

                if (wallpaperMode != "none") {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.label_wallpaper_blur),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary
                        )
                        Text(
                            text = "${wallpaperBlur.toInt()}dp",
                            fontSize = 12.sp,
                            color = palette.textPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    LiquidGlassSlider(
                        value = wallpaperBlur,
                        onValueChange = onWallpaperBlurChange,
                        valueRange = 0f..100f,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * 设置页第 4 张卡：隐私与安全。
 * 两个开关都是stringResource(R.string.settings_upload_immediate)，写盘动作由设置页注入，卡片本身不碰 SettingsManager。
 */
@Composable
private fun PrivacySecurityCard(
    palette: AppPalette,
    isPrivacyMode: Boolean,
    isPeerGeoEnabled: Boolean,
    onPrivacyModeChange: (Boolean) -> Unit,
    onPeerGeoChange: (Boolean) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_title_privacy),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                )
                SettingsSwitch(checked = isPrivacyMode, onCheckedChange = onPrivacyModeChange, palette = palette)
            }
            HorizontalDivider(color = palette.border.copy(alpha = 0.65f))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.settings_peer_geo_title),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = stringResource(R.string.settings_peer_geo_summary),
                        fontSize = 11.5.sp,
                        color = palette.textSecondary,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                SettingsSwitch(checked = isPeerGeoEnabled, onCheckedChange = onPeerGeoChange, palette = palette)
            }
        }
    }
}

/** 设置页里统一样式的开关，省得每处都重复一遍 SwitchDefaults.colors。 */
@Composable
private fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: AppPalette,
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = palette.accent,
        ),
    )
}

/** 设置页第 5 张卡：应用语言。 */
@Composable
private fun LanguageCard(
    palette: AppPalette,
    language: String,
    onLanguageSelected: (String) -> Unit,
) {
    var isExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.card,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(animationSpec = spring(dampingRatio = 0.8f, stiffness = 350f))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.settings_title_language),
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Icon(
                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = if (isExpanded) stringResource(R.string.info_collapse) else stringResource(R.string.info_expand),
                    tint = palette.textSecondary,
                    modifier = Modifier.size(22.dp)
                )
            }

            if (isExpanded) {
                Spacer(modifier = Modifier.height(14.dp))

                CompactSegmentedGroup(
                    options = listOf(
                        stringResource(R.string.settings_lang_system) to "system",
                        stringResource(R.string.settings_lang_zh) to "zh",
                        stringResource(R.string.settings_lang_en) to "en"
                    ),
                    selectedKey = language,
                    onOptionSelected = onLanguageSelected
                )
            }
        }
    }
}

/**
 * 设置页底部的版本号 + 更新徽标。
 */
@Composable
private fun SettingsVersionFooter(
    palette: AppPalette,
    updateInfo: UpdateInfo?,
    onShowUpdate: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "TransSync v${BuildConfig.VERSION_NAME}",
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = palette.textSecondary,
        )

        if (updateInfo?.hasUpdate == true) {
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                onClick = onShowUpdate,
                shape = RoundedCornerShape(100.dp),
                color = palette.statusError,
                shadowElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.update_badge_format, updateInfo.latestVersion),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                }
            }
        }
    }
}

private fun formatServerUrl(inputUrl: String, clientType: String): String {
    var url = inputUrl.trim()
    if (url.isEmpty()) return ""
    if (!url.startsWith("http://") && !url.startsWith("https://")) {
        url = if (url.startsWith("192.168.") || url.startsWith("10.") || url.startsWith("172.") || url.startsWith("127.0.0.1") || url.startsWith("localhost")) {
            "http://$url"
        } else {
            "https://$url"
        }
    }
    return if (clientType == ServerConfig.CLIENT_TRANSMISSION) {
        if (url.endsWith("/transmission/rpc")) url else url.removeSuffix("/") + "/transmission/rpc"
    } else {
        url.removeSuffix("/")
    }
}

/**
 * 添加/编辑 Transmission / qBittorrent 服务器配置弹窗 (带连接测试功能)
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ServerEditDialog(
    initialServer: ServerConfig?,
    backdropLayer: GraphicsLayer? = null,
    boxPositionInRoot: Offset = Offset.Zero,
    onSave: (ServerConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    var clientTypeInput by remember { mutableStateOf(initialServer?.clientType ?: ServerConfig.CLIENT_TRANSMISSION) }
    var aliasInput by remember { mutableStateOf(initialServer?.alias ?: context.getString(R.string.default_server_alias)) }
    var rpcUrlInput by remember { mutableStateOf(initialServer?.rpcUrl ?: "") }
    var userInput by remember { mutableStateOf(initialServer?.user ?: "") }
    var passInput by remember { mutableStateOf(initialServer?.pass ?: "") }
    var avatarUriInput by remember { mutableStateOf(initialServer?.avatarUri ?: "") }
    var isPasswordVisible by remember { mutableStateOf(false) }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            try {
                val inputStream = context.contentResolver.openInputStream(selectedUri)
                if (inputStream != null) {
                    val avatarsDir = java.io.File(context.filesDir, "avatars").apply { if (!exists()) mkdirs() }
                    val destFile = java.io.File(avatarsDir, "avatar_${System.currentTimeMillis()}.png")
                    val outputStream = destFile.outputStream()
                    inputStream.copyTo(outputStream)
                    inputStream.close()
                    outputStream.close()
                    avatarUriInput = destFile.absolutePath
                    Toast.makeText(context, context.getString(R.string.msg_avatar_saved), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                AppLog.e("SettingsScreen", e)
                Toast.makeText(context, context.getString(R.string.msg_avatar_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    var isTestingConnection by remember { mutableStateOf(false) }

    val palette = appPalette(isDark)
    val primaryTextColor = palette.textPrimary
    val accentColor = palette.accent

    val dialogTitle = if (initialServer != null) stringResource(R.string.dialog_edit_server_title) else stringResource(R.string.dialog_add_server_title)

    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        backdropLayer = backdropLayer,
        boxPositionInRoot = boxPositionInRoot,
        title = dialogTitle,
        confirmButtonText = stringResource(R.string.btn_save),
        confirmButtonColor = accentColor,
        onConfirm = {
            val rawUrl = rpcUrlInput.trim()
            val alias = aliasInput.trim().ifEmpty { if (clientTypeInput == ServerConfig.CLIENT_QBITTORRENT) "qBittorrent" else "Transmission" }
            if (rawUrl.isEmpty()) {
                Toast.makeText(context, context.getString(R.string.msg_enter_server_address), Toast.LENGTH_SHORT).show()
                return@LiquidGlassDialog
            }
            val formattedUrl = formatServerUrl(rawUrl, clientTypeInput)

            val newConfig = ServerConfig(
                id = initialServer?.id ?: java.util.UUID.randomUUID().toString(),
                alias = alias,
                clientType = clientTypeInput,
                rpcUrl = formattedUrl,
                user = userInput.trim(),
                pass = passInput.trim(),
                isActive = initialServer?.isActive ?: true,
                avatarUri = avatarUriInput,
            )
            onSave(newConfig)
        },
        bottomLeftContent = {
            Button(
                onClick = {
                    val rawUrl = rpcUrlInput.trim()
                    val u = userInput.trim()
                    val p = passInput.trim()
                    if (rawUrl.isEmpty()) {
                        Toast.makeText(context, context.getString(R.string.msg_enter_server_address), Toast.LENGTH_SHORT).show()
                        return@Button
                    }
                    val formattedUrl = formatServerUrl(rawUrl, clientTypeInput)
                    isTestingConnection = true

                    if (clientTypeInput == ServerConfig.CLIENT_QBITTORRENT) {
                        val qbitService = QBittorrentClient.getService(formattedUrl)
                        val performTransferCheck = {
                            qbitService.getTransferInfo().enqueue(object : Callback<QbitTransferInfo> {
                                override fun onResponse(call: Call<QbitTransferInfo>, response: Response<QbitTransferInfo>) {
                                    isTestingConnection = false
                                    if ((response.isSuccessful) || (response.code() == 200)) {
                                        Toast.makeText(context, context.getString(R.string.msg_qbit_connect_success), Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, context.getString(R.string.msg_connect_failed_code, response.code()), Toast.LENGTH_SHORT).show()
                                    }
                                }
                                override fun onFailure(call: Call<QbitTransferInfo>, t: Throwable) {
                                    isTestingConnection = false
                                    Toast.makeText(context, context.getString(R.string.msg_connect_failed_msg, t.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                                }
                            })
                        }

                        if (u.isNotEmpty() || p.isNotEmpty()) {
                            qbitService.login(u, p).enqueue(object : Callback<String> {
                                override fun onResponse(call: Call<String>, response: Response<String>) {
                                    if ((response.isSuccessful) || (response.code() == 200)) {
                                        performTransferCheck()
                                    } else {
                                        isTestingConnection = false
                                        Toast.makeText(context, context.getString(R.string.msg_qbit_login_failed, response.code()), Toast.LENGTH_SHORT).show()
                                    }
                                }
                                override fun onFailure(call: Call<String>, t: Throwable) {
                                    isTestingConnection = false
                                    Toast.makeText(context, context.getString(R.string.msg_connect_failed_msg, t.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                                }
                            })
                        } else {
                            performTransferCheck()
                        }
                    } else {
                        val service = TransmissionClient.getService(formattedUrl, u, p)
                        service.rpc(formattedUrl, null, RpcRequest("session-get")).enqueue(object : Callback<RpcResponse<Map<String, Any>>> {
                            override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                                isTestingConnection = false
                                if ((response.isSuccessful) || (response.code() == 409)) {
                                    Toast.makeText(context, context.getString(R.string.msg_transmission_connect_success), Toast.LENGTH_SHORT).show()
                                } else if (response.code() == 401) {
                                    Toast.makeText(context, context.getString(R.string.msg_auth_401_failed), Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, context.getString(R.string.msg_connect_failed_code, response.code()), Toast.LENGTH_SHORT).show()
                                }
                            }
                            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                                isTestingConnection = false
                                Toast.makeText(context, context.getString(R.string.msg_connect_failed_msg, t.localizedMessage ?: ""), Toast.LENGTH_SHORT).show()
                            }
                        })
                    }
                },
                shape = RoundedCornerShape(100.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.chip),
                modifier = Modifier.height(36.dp),
                enabled = !isTestingConnection,
            ) {
                Text(
                    text = if (isTestingConnection) stringResource(R.string.btn_testing) else stringResource(R.string.btn_test_connection),
                    fontSize = 12.5.sp,
                    color = primaryTextColor,
                )
            }
        },
    ) {
        Text(stringResource(R.string.label_client_type), fontSize = 13.5.sp, fontWeight = FontWeight.Bold, color = primaryTextColor)
        Spacer(modifier = Modifier.height(6.dp))

                CompactSegmentedGroup(
                    options = listOf(
                        "Transmission" to ServerConfig.CLIENT_TRANSMISSION,
                        "qBittorrent" to ServerConfig.CLIENT_QBITTORRENT
                    ),
                    selectedKey = clientTypeInput,
                    onOptionSelected = { clientTypeInput = it }
                )

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 左侧：缩短宽度的【备注】输入框
                    OutlinedTextField(
                        value = aliasInput,
                        onValueChange = { aliasInput = it },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true,
                        label = { Text(stringResource(R.string.label_alias)) },
                        colors = outlinedFieldColors(palette),
                    )

                    // 右侧：圆形照片图标 (未选中显示照片图标，选中后自动变成所选图片)
                    val avatarBitmap = remember(avatarUriInput) {
                        if (avatarUriInput.isNotBlank()) {
                            try {
                                val file = java.io.File(avatarUriInput)
                                if (file.exists()) {
                                    android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                                } else null
                            } catch (_: Exception) { null }
                        } else null
                    }

                    val formattedCheckUrl = formatServerUrl(rpcUrlInput, clientTypeInput).trim().lowercase()
                    var isSelfSignedEdit by remember(formattedCheckUrl) { mutableStateOf(false) }

                    LaunchedEffect(formattedCheckUrl) {
                        if (formattedCheckUrl.startsWith("https://")) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                isSelfSignedEdit = SslCheckUtils.isSelfSignedSsl(formattedCheckUrl)
                            }
                        }
                    }

                    val editBadgeColor = when {
                        formattedCheckUrl.startsWith("http://") -> appPalette(isDark).statusError
                        formattedCheckUrl.startsWith("https://") && isSelfSignedEdit -> appPalette(isDark).statusVerifying
                        else -> null
                    }

                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (isDark) Color(0xFF16202C) else Color(0xFFF5F7FA),
                            border = BorderStroke(1.5.dp, accentColor),
                            shadowElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = { avatarPickerLauncher.launch("image/*") },
                                    onLongClick = {
                                        if (avatarUriInput.isNotBlank()) {
                                            avatarUriInput = ""
                                            Toast.makeText(context, context.getString(R.string.msg_avatar_cleared), Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                )
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                if (avatarBitmap != null) {
                                    Image(
                                        bitmap = avatarBitmap,
                                        contentDescription = stringResource(R.string.settings_a11y_server_icon),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .clip(CircleShape)
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_image),
                                        contentDescription = stringResource(R.string.settings_action_pick_photo),
                                        tint = accentColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        if (editBadgeColor != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .offset(x = 2.dp, y = (-2).dp)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(if (isDark) Color(0xFF0E141D) else palette.cardStrong)
                                    .padding(1.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_exclamation_circle),
                                    contentDescription = stringResource(R.string.cd_connection_warning),
                                    tint = editBadgeColor,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = rpcUrlInput,
                    onValueChange = { rpcUrlInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_address)) },
                    colors = outlinedFieldColors(palette),
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = userInput,
                    onValueChange = { userInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_username)) },
                    colors = outlinedFieldColors(palette),
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = passInput,
                    onValueChange = { passInput = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    label = { Text(stringResource(R.string.label_password)) },
                    visualTransformation = if (isPasswordVisible) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { isPasswordVisible = !isPasswordVisible }) {
                            Icon(
                                painter = painterResource(id = if (isPasswordVisible) R.drawable.ic_visibility else R.drawable.ic_visibility_off),
                                contentDescription = stringResource(R.string.settings_a11y_toggle_password),
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password
                    ),
                    colors = outlinedFieldColors(palette),
                )
    }
}

@android.annotation.SuppressLint("NewApi")
private fun backupTrackersToDownloads(context: Context, textContent: String): String? {
    val dateStr = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date())
    val fileName = "tracker-$dateStr.ini"
    val iniContent = buildString {
        appendLine("[Trackers]")
        appendLine(textContent)
    }

    try {
        // 1. 优先 File API 写入 Download 文件夹，精确保留 .ini 扩展名，绝不被系统追加 .txt
        val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        if (!downloadsDir.exists()) downloadsDir.mkdirs()
        val targetFile = java.io.File(downloadsDir, fileName)
        targetFile.writeText(iniContent, Charsets.UTF_8)
        if (targetFile.exists()) {
            return "Download/$fileName"
        }
    } catch (_: Exception) {}

    try {
        // 2. MediaStore 备用方案：MIME_TYPE 指定为 application/octet-stream，防止系统 MediaProvider 自动追加 .txt
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val contentValues = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { outputStream ->
                    outputStream.write(iniContent.toByteArray(Charsets.UTF_8))
                }
                return "Download/$fileName"
            }
        }
    } catch (e: Exception) {
        AppLog.e("SettingsScreen", e)
    }
    return null
}

/**
 * 添加/批量编辑自定义 Tracker 映射大弹窗 (支持备份与恢复功能，输入格式: www.google.com=google, 每行一个)
 */
@android.annotation.SuppressLint("NewApi")
@Composable
fun AddCustomTrackerDialog(
    existingMappings: Map<String, String>,
    backdropLayer: GraphicsLayer? = null,
    boxPositionInRoot: Offset = Offset.Zero,
    onSave: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    val initialText = remember(existingMappings) {
        existingMappings.entries.joinToString("\n") { "${it.key}=${it.value}" }
    }
    var inputText by remember(initialText) { mutableStateOf(initialText) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { selectedUri ->
            try {
                // 严格校验恢复文件扩展名，必须为 .ini 格式，拒绝 .txt 或其他格式
                var fileName = ""
                context.contentResolver.query(selectedUri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (nameIdx != -1 && cursor.moveToFirst()) {
                        fileName = cursor.getString(nameIdx) ?: ""
                    }
                }
                if (fileName.isEmpty()) {
                    fileName = selectedUri.lastPathSegment ?: ""
                }

                if (!fileName.lowercase().endsWith(".ini")) {
                    Toast.makeText(context, context.getString(R.string.msg_restore_ini_only), Toast.LENGTH_SHORT).show()
                    return@rememberLauncherForActivityResult
                }

                val inputStream = context.contentResolver.openInputStream(selectedUri)
                val content = inputStream?.bufferedReader()?.use { it.readText() } ?: ""

                val existingLines = inputText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
                val existingDomains = existingLines.asSequence().map { it.substringBefore("=").trim().lowercase() }.toSet()

                val newLines = mutableListOf<String>()
                var addedCount = 0

                val iniLines = content.split("\n")
                for (line in iniLines) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("[") || trimmed.startsWith("#") || trimmed.isBlank()) continue
                    if (trimmed.contains("=")) {
                        val domain = trimmed.substringBefore("=").trim()
                        val label = trimmed.substringAfter("=").trim()
                        if (domain.isNotEmpty() && label.isNotEmpty()) {
                            if (!existingDomains.contains(domain.lowercase())) {
                                newLines.add("$domain=$label")
                                addedCount++
                            }
                        }
                    }
                }

                if (addedCount > 0) {
                    val combinedText = buildString {
                        if (inputText.isNotBlank()) {
                            append(inputText.trim())
                            append("\n")
                        }
                        append(newLines.joinToString("\n"))
                    }
                    inputText = combinedText
                    Toast.makeText(context, context.getString(R.string.msg_restore_success, addedCount), Toast.LENGTH_SHORT).show()
                } else if (existingLines.isNotEmpty()) {
                    Toast.makeText(context, context.getString(R.string.msg_restore_exists), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, context.getString(R.string.msg_restore_no_valid), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                AppLog.e("SettingsScreen", e)
                Toast.makeText(context, context.getString(R.string.msg_restore_read_failed), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val palette = appPalette(isDark)
    val primaryTextColor = palette.textPrimary
    val secondaryTextColor = palette.textSecondary
    val accentColor = palette.accent

    LiquidGlassDialog(
        onDismissRequest = onDismiss,
        backdropLayer = backdropLayer,
        boxPositionInRoot = boxPositionInRoot,
        title = stringResource(R.string.settings_title_custom_trackers),
        confirmButtonText = stringResource(R.string.btn_save),
        confirmButtonColor = accentColor,
        onConfirm = {
            val updatedMap = mutableMapOf<String, String>()
            val lines = inputText.split("\n")
            for (line in lines) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) continue
                val parts = trimmed.split("=")
                if (parts.size >= 2) {
                    val key = parts[0].trim().lowercase()
                    val value = parts[1].trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) {
                        updatedMap[key] = value
                    }
                }
            }
            onSave(updatedMap)
            Toast.makeText(context, context.getString(R.string.msg_tracker_mappings_saved), Toast.LENGTH_SHORT).show()
        },
        bottomLeftContent = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val savedPath = backupTrackersToDownloads(context, inputText)
                        if (savedPath != null) {
                            Toast.makeText(context, context.getString(R.string.msg_backup_success, savedPath), Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, context.getString(R.string.msg_backup_failed), Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(stringResource(R.string.btn_backup), fontSize = 12.5.sp, color = primaryTextColor)
                }

                OutlinedButton(
                    onClick = { filePickerLauncher.launch("*/*") },
                    shape = RoundedCornerShape(100.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Text(stringResource(R.string.btn_restore), fontSize = 12.5.sp, color = primaryTextColor)
                }
            }
        },
    ) {
        OutlinedTextField(
            value = inputText,
            onValueChange = { inputText = it },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 280.dp),
            shape = RoundedCornerShape(12.dp),
            singleLine = false,
            placeholder = {
                Text(
                    text = stringResource(R.string.tracker_dialog_placeholder),
                    fontSize = 13.sp,
                    color = secondaryTextColor.copy(alpha = 0.6f),
                )
            },
            colors = outlinedFieldColors(palette),
        )
    }
}

/**
 * 紧凑型横排分段切换按钮组
 */
@Composable
private fun CompactSegmentedGroup(
    options: List<Pair<String, String>>,
    selectedKey: String,
    onOptionSelected: (String) -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val groupBgColor = palette.chip
    val groupBorderColor = palette.border
    val activeBgColor = palette.accentSurface
    val activeBorderColor = palette.borderStrong
    val textColor = palette.textSecondary

    Surface(
        shape = RoundedCornerShape(100.dp),
        color = groupBgColor,
        border = BorderStroke(1.dp, groupBorderColor),
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            options.forEach { (label, valueKey) ->
                val isSelected = selectedKey == valueKey

                Surface(
                    onClick = { onOptionSelected(valueKey) },
                    shape = RoundedCornerShape(100.dp),
                    color = if (isSelected) activeBgColor else Color.Transparent,
                    border = if (isSelected) BorderStroke(1.dp, activeBorderColor) else null,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) palette.accent else textColor
                        )
                    }
                }
            }
        }
    }
}

/**
 * 1:1 还原主页种子卡片进度条的水管挤压变粗节点样式 Slider 拖动条组件：
 * - 左侧：较粗的实心激活水管 (3.5dp)
 * - 中间：水管被挤压变粗的膨胀节点 (15dp 高度，实心色块包裹纯白粗体数值)
 * - 右侧：较细的未完成水管 (1.5dp)
 * - 没有任何线条穿过数值节点，完全统一视效！
 */
@Composable
fun LiquidGlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..100f,
) {
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val activeColor = palette.accent
    val inactiveColor = palette.trackInactive

    var sliderWidthPx by remember { mutableFloatStateOf(0f) }
    val normalizedValue = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    val valueText = value.toInt().toString()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .onGloballyPositioned { coordinates ->
                sliderWidthPx = coordinates.size.width.toFloat()
            }
            .pointerInput(valueRange) {
                detectTapGestures { offset ->
                    if (sliderWidthPx > 0f) {
                        val newNorm = (offset.x / sliderWidthPx).coerceIn(0f, 1f)
                        val newValue = valueRange.start + newNorm * (valueRange.endInclusive - valueRange.start)
                        onValueChange(newValue)
                    }
                }
            }
            .pointerInput(valueRange) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (sliderWidthPx > 0f) {
                        val newNorm = (change.position.x / sliderWidthPx).coerceIn(0f, 1f)
                        val newValue = valueRange.start + newNorm * (valueRange.endInclusive - valueRange.start)
                        onValueChange(newValue)
                    }
                }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 左侧较粗的激活水管
            if (normalizedValue > 0f) {
                Box(
                    modifier = Modifier
                        .weight(normalizedValue.coerceAtLeast(0.001f))
                        .height(3.5.dp)
                        .background(activeColor, RoundedCornerShape(topStart = 100.dp, bottomStart = 100.dp))
                )
            }

            // 中间水管被挤压变粗的膨胀节点 (实心 activeColor 色块，包裹纯白粗体数值)
            Box(
                modifier = Modifier
                    .wrapContentWidth()
                    .height(15.dp)
                    .background(activeColor, RoundedCornerShape(100.dp))
                    .padding(horizontal = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = valueText,
                    style = TextStyle(
                        fontSize = 11.sp,
                        lineHeight = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        color = palette.onAccent
                    )
                )
            }

            // 右侧较细的未完成水管
            if (normalizedValue < 1f) {
                Box(
                    modifier = Modifier
                        .weight((1f - normalizedValue).coerceAtLeast(0.001f))
                        .height(1.5.dp)
                        .background(inactiveColor, RoundedCornerShape(topEnd = 100.dp, bottomEnd = 100.dp))
                )
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "设置页 - 浅色模式", showBackground = true)
@Composable
fun SettingsScreen_Light_Preview() {
    MaterialTheme {
        SettingsScreen(onBackClick = {})
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "添加/编辑服务器弹窗", showBackground = true)
@Composable
fun ServerEditDialog_Preview() {
    MaterialTheme {
        ServerEditDialog(
            initialServer = ServerConfig(alias = "家中 NAS", rpcUrl = "https://192.168.1.100:9091/transmission/rpc", user = "admin", pass = "password"),
            onSave = {},
            onDismiss = {},
        )
    }
}

@androidx.compose.ui.tooling.preview.Preview(name = "自定义 Tracker 映射弹窗", showBackground = true)
@Composable
fun AddCustomTrackerDialog_Preview() {
    MaterialTheme {
        AddCustomTrackerDialog(
            existingMappings = mapOf("www.google.com" to "Google"),
            onSave = {},
            onDismiss = {},
        )
    }
}