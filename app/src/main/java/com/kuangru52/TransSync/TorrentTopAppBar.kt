package com.kuangru52.transsync

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 顶部悬浮控制栏与选项卡卡片组件库 (TorrentTopAppBar.kt)
 *
 * 【作用与功能】：
 * 包含全应用统一的顶部 3D 液态玻璃悬浮栏组件：
 * 1. TopBarGlassSurface：3D AGSL 凸透镜折射与高斯模糊底层渲染 Surface；
 * 2. FloatingTopControls：主页顶部悬浮控制栏，包含抽屉菜单按钮、备用限速乌龟按键、状态筛选标题、种子统计以及多选批处理控制扩展胶囊 MultiSelectRightCapsule；
 * 3. SettingsTopBar：设置页面顶部紧凑胶囊返回按键；
 * 4. DetailTopBar：详情页面顶部紧凑胶囊返回按键与右侧信息/节点横排切换分段按键组。
 */
@Composable
fun TopBarGlassSurface(
    shape: androidx.compose.ui.graphics.Shape,
    border: BorderStroke?,
    modifier: Modifier = Modifier,
    shadowElevation: Dp = 8.dp,
    backdropLayer: GraphicsLayer? = null,
    cornerRadius: Dp = 100.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()

    val glassParams = remember(isDark) { SettingsManager.getTopBarGlassParams(context, isDark) }

    val barBgColor = appPalette(isDark).card

    var posInRoot by remember { mutableStateOf(Offset.Zero) }

    val hasGlassEffect = glassParams.hasEffect

    // Layer 2 (Middle): Surface Container
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = if (hasGlassEffect) border else null,
        shadowElevation = if (hasGlassEffect) shadowElevation else 0.dp,
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                posInRoot = coordinates.positionInRoot()
            }
            .clip(shape)
            .then(
                if (onClick != null) {
                    Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClick,
                    )
                } else Modifier,
            )
    ) {
        Box(
            modifier = Modifier.wrapContentSize(),
            contentAlignment = Alignment.Center,
        ) {
            // Layer 1 (Bottom): Background Shader & Frosted Glass Tint (Only affects background, NEVER touches foreground content)
            if (hasGlassEffect) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clip(shape)
                        .liquidGlass(
                            params = glassParams,
                            shape = shape,
                            cornerRadius = cornerRadius,
                            backdropLayer = backdropLayer,
                            backdropOffset = { posInRoot },
                            tint = barBgColor,
                        )
                )
            }

            // Layer 3 (Top): Crisp Foreground Content (100% Vector Sharp, High Contrast, Zero Blur)
            Box(
                modifier = Modifier.wrapContentSize(),
                contentAlignment = Alignment.Center,
                content = content
            )
        }
    }
}

/**
 * 1. 设置页面顶栏：[← 设置] (紧凑胶囊，左上角)
 */
@Composable
fun SettingsTopBar(
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    backSwipeRatio: Float = 0f,
    backdropLayer: GraphicsLayer? = null,
    isDark: Boolean = isSystemInDarkTheme(),
) {
    val palette = appPalette(isDark)
    val barBorderColor = palette.border
    val textColor = palette.textPrimary
    val arrowRotation = backSwipeRatio * 180f

    Box(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        TopBarGlassSurface(
            shape = RoundedCornerShape(100.dp),
            border = BorderStroke(1.dp, barBorderColor),
            backdropLayer = backdropLayer,
            onClick = onBackClick,
            modifier = Modifier
                .wrapContentWidth()
                .height(44.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = textColor,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            rotationZ = arrowRotation
                        },
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.nav_settings),
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = textColor,
                )
            }
        }
    }
}

/**
 * 2. 主页悬浮控制条：常规模式与多选模式
 */
@Composable
fun FloatingTopControls(
    titleText: String,
    sizeText: String,
    altSpeedEnabled: Boolean,
    selectedCount: Int,
    modifier: Modifier = Modifier,
    titleAccent: Color? = null,
    drawerSlideRatio: () -> Float = { 0f },
    backdropLayer: GraphicsLayer? = null,
    onMenuClick: () -> Unit,
    onTurtleClick: () -> Unit,
    onCloseSelection: () -> Unit,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onStartSelected: () -> Unit,
    onStopSelected: () -> Unit,
    onRenameSelected: () -> Unit,
    onSetLocationSelected: () -> Unit,
    onSetHrSelected: () -> Unit,
    onVerifySelected: () -> Unit,
    onReannounceSelected: () -> Unit,
    isDark: Boolean = isSystemInDarkTheme(),
) {
    val palette = appPalette(isDark)
    val barBorderColor = palette.border
    val textColor = palette.textPrimary
    // 标题跟随侧边栏当前分类的语义色（"All 是靛蓝、Error 是红"），没传就退回常规白字。
    val titleColor = titleAccent ?: textColor

    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        if (selectedCount == 0) {
            TopBarGlassSurface(
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(1.dp, barBorderColor),
                backdropLayer = backdropLayer,
                onClick = onMenuClick,
                modifier = Modifier
                    .wrapContentWidth()
                    .height(44.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_menu),
                        contentDescription = stringResource(R.string.cd_open_menu),
                        tint = textColor,
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                rotationZ = drawerSlideRatio() * 180f
                            },
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = titleText,
                        style = TextStyle(
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor,
                        ),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "($sizeText)",
                        style = TextStyle(
                            fontSize = 13.sp,
                            color = if (titleAccent != null) titleColor.copy(alpha = 0.72f) else palette.textSecondary,
                        ),
                    )
                }
            }

            TopBarGlassSurface(
                shape = CircleShape,
                border = BorderStroke(1.dp, barBorderColor),
                backdropLayer = backdropLayer,
                onClick = onTurtleClick,
                modifier = Modifier
                    .size(44.dp),
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(id = if (altSpeedEnabled) R.drawable.ic_turtle else R.drawable.ic_turtle_outline),
                        contentDescription = stringResource(R.string.cd_alt_speed),
                        tint = if (altSpeedEnabled) palette.statusVerifying else textColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        } else {
            TopBarGlassSurface(
                shape = RoundedCornerShape(100.dp),
                border = BorderStroke(1.dp, barBorderColor),
                backdropLayer = backdropLayer,
                onClick = onCloseSelection,
                modifier = Modifier
                    .wrapContentWidth()
                    .height(44.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.selected_count, selectedCount),
                        style = TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = textColor,
                        ),
                    )
                }
            }

            MultiSelectRightCapsule(
                selectedCount = selectedCount,
                backdropLayer = backdropLayer,
                onSelectAll = onSelectAll,
                onDeleteSelected = onDeleteSelected,
                onStartSelected = onStartSelected,
                onStopSelected = onStopSelected,
                onRenameSelected = onRenameSelected,
                onSetLocationSelected = onSetLocationSelected,
                onSetHrSelected = onSetHrSelected,
                onVerifySelected = onVerifySelected,
                onReannounceSelected = onReannounceSelected,
                isDark = isDark,
            )
        }
    }
}

/**
 * 主页多选模式右侧融合扩展悬浮胶囊卡片
 */
@Composable
fun MultiSelectRightCapsule(
    selectedCount: Int,
    modifier: Modifier = Modifier,
    backdropLayer: GraphicsLayer? = null,
    onSelectAll: () -> Unit,
    onDeleteSelected: () -> Unit,
    onStartSelected: () -> Unit,
    onStopSelected: () -> Unit,
    onRenameSelected: () -> Unit,
    onSetLocationSelected: () -> Unit,
    onSetHrSelected: () -> Unit,
    onVerifySelected: () -> Unit,
    onReannounceSelected: () -> Unit,
    isDark: Boolean = isSystemInDarkTheme(),
) {
    var isExpanded by remember { mutableStateOf(value = false) }

    val palette = appPalette(isDark)
    val barBorderColor = palette.border
    val textColor = palette.textPrimary

    BackHandler(enabled = isExpanded) {
        isExpanded = false
    }

    val cardCornerRadius by animateDpAsState(
        targetValue = if (isExpanded) 18.dp else 100.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f),
        label = "cornerRadius",
    )

    val topRowSpacing by animateDpAsState(
        targetValue = if (isExpanded) 12.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f),
        label = "topRowSpacing",
    )

    val topRowPaddingHorizontal by animateDpAsState(
        targetValue = if (isExpanded) 12.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f),
        label = "topRowPaddingHorizontal",
    )

    TopBarGlassSurface(
        shape = RoundedCornerShape(cardCornerRadius),
        border = BorderStroke(1.dp, barBorderColor),
        backdropLayer = backdropLayer,
        cornerRadius = cardCornerRadius,
        modifier = modifier.wrapContentSize(),
    ) {
        Column(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .animateContentSize(animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f)),
        ) {
            Row(
                modifier = Modifier
                    .height(44.dp)
                    .fillMaxWidth()
                    .padding(horizontal = topRowPaddingHorizontal),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(topRowSpacing),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onSelectAll, modifier = Modifier.size(40.dp)) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_select_all),
                            contentDescription = stringResource(R.string.menu_select_all),
                            tint = textColor,
                            modifier = Modifier.size(20.dp),
                        )
                    }

                    IconButton(onClick = onDeleteSelected, modifier = Modifier.size(40.dp)) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_delete),
                            contentDescription = stringResource(R.string.btn_delete),
                            tint = palette.statusError,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                IconButton(onClick = { isExpanded = !isExpanded }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_more_vert),
                        contentDescription = stringResource(R.string.cd_more_options),
                        tint = textColor,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            if (isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                ) {
                    FusedMenuItem(stringResource(R.string.menu_start), onStartSelected) { isExpanded = false }
                    FusedMenuItem(stringResource(R.string.menu_pause), onStopSelected) { isExpanded = false }
                    FusedMenuItem(
                        text = stringResource(R.string.menu_rename),
                        enabled = selectedCount == 1,
                        onClick = onRenameSelected,
                    ) { isExpanded = false }
                    FusedMenuItem(stringResource(R.string.menu_set_location), onSetLocationSelected) { isExpanded = false }
                    FusedMenuItem(stringResource(R.string.menu_set_hr), onSetHrSelected) { isExpanded = false }
                    FusedMenuItem(stringResource(R.string.menu_verify), onVerifySelected) { isExpanded = false }
                    FusedMenuItem(stringResource(R.string.menu_reannounce), onReannounceSelected) { isExpanded = false }
                }
            }
        }
    }
}

@Composable
private fun FusedMenuItem(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    onClose: () -> Unit,
) {
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val textColor = if (enabled) palette.textPrimary else palette.textTertiary

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clickable(enabled = enabled) {
                onClose()
                onClick()
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = text,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor,
        )
    }
}

/**
 * 3. 详情/节点页面顶栏：[← 返回] 按键、[信息 / 节点] 分段选项卡胶囊
 */
@Composable
fun DetailTopBar(
    currentPage: Int,
    modifier: Modifier = Modifier,
    backSwipeRatio: () -> Float = { 0f },
    backdropLayer: GraphicsLayer? = null,
    onTabSelected: (Int) -> Unit,
    onBackClick: () -> Unit,
    isDark: Boolean = isSystemInDarkTheme(),
    // 横屏三栏：信息/节点同时可见，分段选项卡就没有意义了，直接不画
    showTabs: Boolean = true,
) {
    val palette = appPalette(isDark)
    val barBorderColor = palette.border
    val textColor = palette.textPrimary

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 左侧圆形返回按钮
        TopBarGlassSurface(
            shape = CircleShape,
            border = BorderStroke(1.dp, barBorderColor),
            backdropLayer = backdropLayer,
            onClick = onBackClick,
            modifier = Modifier
                .size(44.dp)
                .align(Alignment.CenterStart),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.cd_back),
                    tint = textColor,
                    modifier = Modifier
                        .size(20.dp)
                        .graphicsLayer {
                            rotationZ = backSwipeRatio() * 180f
                        },
                )
            }
        }

        // 中间 [信息 / 节点] 分段选项卡胶囊
        val activeBgColor = palette.accentSurface
        val activeBorderColor = palette.borderStrong

        if (showTabs) TopBarGlassSurface(
            shape = RoundedCornerShape(100.dp),
            border = BorderStroke(1.dp, barBorderColor),
            backdropLayer = backdropLayer,
            modifier = Modifier
                .height(44.dp)
                .width(180.dp)
                .align(Alignment.Center),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val tabTitles = listOf(stringResource(R.string.tab_info), stringResource(R.string.tab_peers))
                tabTitles.forEachIndexed { index, title ->
                    val isSelected = currentPage == index

                    Surface(
                        onClick = { onTabSelected(index) },
                        shape = RoundedCornerShape(100.dp),
                        color = if (isSelected) activeBgColor else Color.Transparent,
                        border = if (isSelected) BorderStroke(1.dp, activeBorderColor) else null,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = title,
                                fontSize = 14.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) palette.accent else palette.textSecondary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun getFilterTitleText(filter: String): String {
    return when (filter) {
        "Downloading" -> stringResource(R.string.nav_downloading)
        "Seeding" -> stringResource(R.string.nav_seeding)
        "Paused" -> stringResource(R.string.nav_paused)
        "Active" -> stringResource(R.string.nav_active)
        "Inactive" -> stringResource(R.string.nav_inactive)
        "Error" -> stringResource(R.string.nav_error)
        else -> {
            if (filter.startsWith("tracker:")) {
                filter.substringAfter("tracker:")
            } else if (filter.startsWith("label:")) {
                filter.substringAfter("label:")
            } else {
                stringResource(R.string.nav_all)
            }
        }
    }
}

// ============================================================================
// Safe Compose Previews for TorrentTopAppBar states (LayoutLib Crash-Free)
// ============================================================================

@Preview(name = "常规模式 - 浅色模式", showBackground = true)
@Composable
fun FloatingTopControls_Normal_Light_Preview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxWidth().height(60.dp), color = Color(0xFFF5F7FA)) {
            FloatingTopControls(
                titleText = "全部任务",
                sizeText = "58.5 GB",
                altSpeedEnabled = false,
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
                isDark = false
            )
        }
    }
}

@Preview(name = "多选模式 - 深色模式", showBackground = true)
@Composable
fun FloatingTopControls_MultiSelect_Dark_Preview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxWidth().height(120.dp), color = Color(0xFF0E141D)) {
            FloatingTopControls(
                titleText = "全部任务",
                sizeText = "58.5 GB",
                altSpeedEnabled = true,
                selectedCount = 3,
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
                isDark = true
            )
        }
    }
}

@Preview(name = "SettingsTopBar Preview", showBackground = true)
@Composable
fun SettingsTopBar_Preview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxWidth().height(60.dp), color = Color(0xFFF5F7FA)) {
            SettingsTopBar(
                onBackClick = {},
                isDark = false
            )
        }
    }
}

@Preview(name = "DetailTopBar Preview", showBackground = true)
@Composable
fun DetailTopBar_Preview() {
    MaterialTheme {
        Surface(modifier = Modifier.fillMaxWidth().height(60.dp), color = Color(0xFF0E141D)) {
            DetailTopBar(
                currentPage = 0,
                onTabSelected = {},
                onBackClick = {},
                isDark = true,
            )
        }
    }
}