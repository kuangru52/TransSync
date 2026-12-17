package com.kuangru52.transsync

import android.annotation.SuppressLint
import android.graphics.Shader
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.delay

/**
 * Apple & Kyant0 官方标准 Liquid Glass (AndroidLiquidGlass) 悬浮底栏：
 * - 单点展开搜索框、双击回到列表顶部
 * - 玻璃参数取 SettingsManager 里的固定出厂值，运行期不提供调参入口
 * - 支持 Shader 折射/模糊参数透明化，自动适配亮暗主题
 * - 键盘弹出时自动上移，避免遮挡输入框
 */
@Composable
fun LiquidBottomBar(
    viewModel: TorrentListViewModel,
    backdropLayer: GraphicsLayer?,
    modifier: Modifier = Modifier,
    boxPositionInRoot: Offset = Offset.Zero,
    onSearchToggle: (Boolean) -> Unit = {},
    onScrollToTop: () -> Unit = {},
) {
    val dlSpeed by viewModel.totalDownloadSpeed.observeAsState("0 B/s")
    val ulSpeed by viewModel.totalUploadSpeed.observeAsState("0 B/s")

    Box(
        modifier = modifier
            .padding(bottom = 16.dp),
    ) {
        LiquidBottomBarContent(
            dlSpeed = dlSpeed,
            ulSpeed = ulSpeed,
            backdropLayer = backdropLayer,
            boxPositionInRoot = boxPositionInRoot,
            onSearchQueryChange = { query ->
                viewModel.setSearchQuery(query)
            },
            onSearchToggle = onSearchToggle,
            onScrollToTop = onScrollToTop,
        )
    }
}

/**
 * 悬浮网速条与搜索交互底栏组件 (LiquidBottomBar.kt)
 *
 * 【作用与功能】：
 * 100% 纯 Compose 实现的底部 3D 液态玻璃悬浮控制栏，包含以下控件与交互：
 * 1. 实时网速显示 ([SpeedSection])：展现上传/下载双向实时传输速率；
 * 2. 扩展搜索框 ([ActiveSearchField])：点击网速条平滑展开为输入框，支持实时筛选过滤种子。
 *
 * 玻璃参数固定取 [SettingsManager.getGlass] 里的出厂值，运行期不再提供调参入口。
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@SuppressLint("ReturnFromAwaitPointerEvent")
@Composable
fun LiquidBottomBarContent(
    dlSpeed: String,
    ulSpeed: String,
    modifier: Modifier = Modifier,
    backdropLayer: GraphicsLayer? = null,
    boxPositionInRoot: Offset = Offset.Zero,
    onSearchQueryChange: (String) -> Unit = {},
    onSearchToggle: (Boolean) -> Unit = {},
    onScrollToTop: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    var isSearchExpanded by remember { mutableStateOf(value = false) }
    var searchQuery by remember { mutableStateOf("") }

    // 网速条玻璃参数：整组读一次，运行期不再改动。
    val glassParams = remember(isDark) { SettingsManager.getGlass(context, GlassTarget.Speedbar, isDark) }

    val isImeVisible = WindowInsets.isImeVisible

    LaunchedEffect(isImeVisible) {
        if (!isImeVisible && isSearchExpanded) {
            isSearchExpanded = false
            searchQuery = ""
            onSearchQueryChange("")
            focusManager.clearFocus()
            onSearchToggle(false)
        }
    }

    var barPositionInRoot by remember { mutableStateOf(Offset.Zero) }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val interactionScale by animateFloatAsState(
        targetValue = if (isPressed) 0.96f else 1.0f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = 350f),
        label = "scale",
    )

    BackHandler(enabled = isSearchExpanded) {
        isSearchExpanded = false
        searchQuery = ""
        onSearchQueryChange("")
        keyboardController?.hide()
        focusManager.clearFocus()
        onSearchToggle(false)
    }

    val mainView = LocalView.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val imeBottomDp = with(density) { imeBottomPx.toDp() }
    val imeTranslationYPx = if (isSearchExpanded) {
        -with(density) { imeBottomDp.coerceAtMost(320.dp).toPx() }
    } else {
        0f
    }

    val animatedTranslationY by animateFloatAsState(
        targetValue = imeTranslationYPx,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = 350f),
        label = "imeTranslationY",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                translationY = animatedTranslationY
            },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
        modifier = Modifier
            .height(38.dp)
            .then(if (isSearchExpanded) Modifier.fillMaxWidth().padding(horizontal = 12.dp) else Modifier.wrapContentWidth())
            .animateContentSize(animationSpec = spring(dampingRatio = 0.75f, stiffness = 300f))
            .scale(interactionScale),
        shape = RoundedCornerShape(100.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, palette.border),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (isSearchExpanded) Modifier.fillMaxWidth() else Modifier.wrapContentWidth())
                .clip(RoundedCornerShape(100.dp))
                .onGloballyPositioned { coordinates ->
                    val loc = IntArray(2)
                    mainView.getLocationOnScreen(loc)
                    val offsetInWindow = coordinates.positionInWindow()
                    barPositionInRoot = Offset(
                        x = loc[0].toFloat() + offsetInWindow.x,
                        y = loc[1].toFloat() + offsetInWindow.y,
                    )
                },
        ) {
            val localOffsetX = (barPositionInRoot.x - boxPositionInRoot.x).coerceAtLeast(0f)
            val localOffsetY = (barPositionInRoot.y - boxPositionInRoot.y).coerceAtLeast(0f)

            // 1. 底层：Kyant0 4-Edge 凸透镜折射 Shader (-norm * lensFactor * abs(refraction))
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(100.dp))
                    .liquidGlass(
                        params = glassParams,
                        shape = RoundedCornerShape(100.dp),
                        cornerRadius = 100.dp,
                        backdropLayer = backdropLayer,
                        backdropOffset = { Offset(localOffsetX, localOffsetY) },
                        // 和顶栏胶囊用同一档底色：不加底色时玻璃几乎全透，
                        // 压在进度条/标题上会糊成一片，读不清数字。
                        tint = palette.card,
                    ),
            )

            // 手势交互层：点一下展开搜索，双击回到顶部
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .then(
                        if (!isSearchExpanded) {
                            Modifier.combinedClickable(
                                interactionSource = interactionSource,
                                indication = null,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    isSearchExpanded = true
                                    onSearchToggle(true)
                                },
                                onDoubleClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onScrollToTop()
                                },
                            )
                        } else Modifier,
                    ),
            )

            // 顶层 100% 绝对清晰的前景网速文字与搜索输入框
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .then(if (isSearchExpanded) Modifier.fillMaxWidth() else Modifier.wrapContentWidth())
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (!isSearchExpanded) {
                    SpeedSection(dlSpeed, ulSpeed, isDark)
                } else {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = stringResource(R.string.cd_search),
                            tint = palette.textPrimary,
                            modifier = Modifier
                                .size(22.dp)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                ) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    isSearchExpanded = false
                                    searchQuery = ""
                                    onSearchQueryChange("")
                                    focusManager.clearFocus()
                                    onSearchToggle(false)
                                },
                        )

                        ActiveSearchField(
                            query = searchQuery,
                            onQueryChange = {
                                searchQuery = it
                                onSearchQueryChange(it.lowercase())
                            },
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
fun ActiveSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val uiColor = appPalette(isDark).textPrimary
    val focusRequester = remember { FocusRequester() }
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current

    LaunchedEffect(Unit) {
        delay(80.milliseconds)
        focusRequester.requestFocus()
        keyboardController?.show()
    }

    BasicTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester),
        textStyle = TextStyle(
            color = uiColor,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
        ),
        cursorBrush = SolidColor(uiColor),
        singleLine = true,
        decorationBox = { innerTextField ->
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = stringResource(R.string.search_hint),
                        color = uiColor.copy(alpha = 0.5f),
                        fontSize = 15.sp,
                    )
                }
                innerTextField()
            }
        },
    )
}

@Composable
fun SpeedSection(
    dlSpeed: String,
    ulSpeed: String,
    isDark: Boolean = isSystemInDarkTheme(),
) {
    val palette = appPalette(isDark)

    Row(
        modifier = Modifier
            .wrapContentWidth()
            .padding(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SpeedValue(
            iconRes = R.drawable.ic_arrow_down,
            text = dlSpeed,
            color = palette.statusDownloading,
            contentDescription = stringResource(R.string.cd_download),
            isDark = isDark,
        )

        // 中间一道细竖线把上下行分开，比单纯留白更有秩序感
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(13.dp)
                .background(palette.border, RoundedCornerShape(1.dp))
        )

        SpeedValue(
            iconRes = R.drawable.ic_arrow_up,
            text = ulSpeed,
            color = palette.statusSeeding,
            contentDescription = stringResource(R.string.cd_upload),
            isDark = isDark,
        )
    }
}

/**
 * 单向速率：小箭头 + 同色数字。
 * 数字用等宽数字（tnum），速率跳变时字宽不抖。
 */
@Composable
private fun SpeedValue(
    iconRes: Int,
    text: String,
    color: Color,
    contentDescription: String,
    isDark: Boolean,
) {
    val palette = appPalette(isDark)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = contentDescription,
            tint = color,
            modifier = Modifier.size(13.dp),
        )
        Text(
            text = text,
            color = if (text.startsWith("0 ")) color.copy(alpha = 0.72f) else color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Visible,
            style = TextStyle(fontFeatureSettings = "tnum"),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Preview(name = "网速条 - 默认", showBackground = true)
@Composable
fun LiquidBottomBarPreview() {
    MaterialTheme {
        Box(
            modifier = Modifier
                .wrapContentSize()
                .padding(16.dp),
        ) {
            LiquidBottomBarContent(
                dlSpeed = "12.5 MB/s",
                ulSpeed = "4.2 MB/s",
                onSearchQueryChange = {},
                onSearchToggle = {},
            )
        }
    }
}