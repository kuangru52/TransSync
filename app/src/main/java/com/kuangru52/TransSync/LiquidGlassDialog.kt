package com.kuangru52.transsync

import android.os.Build
import kotlin.time.Duration.Companion.milliseconds
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * 3D 液态玻璃通用对话框 (LiquidGlassDialog.kt)
 *
 * 【作用与功能】：
 * 全应用 3D AGSL 凸透镜液态玻璃弹窗基类，包含以下 UI 控件与渲染功能：
 * 1. LiquidGlassDialog：利用 RuntimeShader 与 RenderEffect 采样背景，实现带凸透镜折射、高斯模糊与光泽边框的卡片；
 * 2. 标题与操作按键区：支持标题显示、取消按键、确认按键及自定义底部左侧按钮扩展区。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiquidGlassDialog(
    onDismissRequest: () -> Unit,
    backdropLayer: GraphicsLayer? = null,
    boxPositionInRoot: Offset = Offset.Zero,
    title: String = "",
    titleContent: (@Composable () -> Unit)? = null,
    confirmButtonText: String = "确定",
    confirmButtonColor: Color = appPaletteOf(false).accent,
    isConfirmEnabled: Boolean = true,
    onConfirm: () -> Unit,
    bottomLeftContent: (@Composable () -> Unit)? = null,
    refractionDp: Float? = null,
    refractionHeightDp: Float? = null,
    blurRadiusDp: Float? = null,
    saturationBoost: Float? = null,
    contrast: Float? = null,
    whitePoint: Float? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val isInspection = LocalInspectionMode.current

    val dialogCard = @Composable {
        val context = LocalContext.current
        val isDark = isSystemInDarkTheme()

        val persistedParams = remember(isDark) {
            SettingsManager.getDialogGlassParams(context, isDark)
        }
        val effectiveParams = GlassParams(
            refraction = refractionDp ?: persistedParams.refraction,
            refractionHeight = refractionHeightDp ?: persistedParams.refractionHeight,
            blurRadius = blurRadiusDp ?: persistedParams.blurRadius,
            saturationBoost = saturationBoost ?: persistedParams.saturationBoost,
            contrast = contrast ?: persistedParams.contrast,
            whitePoint = whitePoint ?: persistedParams.whitePoint,
        )

        val glassBorderBrush = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isDark) 0.35f else 0.85f),
                Color.White.copy(alpha = if (isDark) 0.35f else 0.70f),
            ),
            start = Offset.Zero,
            end = Offset(400f, 400f),
        )
        val glassSpecularGradient = Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = if (isDark) 0.15f else 0.40f),
                Color.White.copy(alpha = if (isDark) 0.02f else 0.08f),
                Color.Transparent,
            ),
            start = Offset.Zero,
            end = Offset(300f, 300f),
        )
        val dialogView = LocalView.current

        val dialogInstanceId = remember { java.util.UUID.randomUUID().toString() }
        var backdropBitmap by remember { mutableStateOf<ImageBitmap?>(null) }

        LaunchedEffect(dialogInstanceId, backdropLayer) {
            if (backdropLayer != null) {
                // 等待 16ms (1 帧)，确保主界面先完成对最新背景视效的图形录制
                kotlinx.coroutines.delay(16.milliseconds)
                try {
                    backdropBitmap = backdropLayer.toImageBitmap()
                } catch (e: Exception) {
                    AppLog.e("LiquidGlassDialog", e)
                }
            }
        }

        var cardAbsoluteScreenPosition by remember { mutableStateOf(Offset.Zero) }

        Box(
            modifier = Modifier
                .widthIn(max = 400.dp)
                .fillMaxWidth(0.95f)
                .wrapContentHeight()
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = Color.Black.copy(alpha = if (isDark) 0.4f else 0.15f),
                    spotColor = Color.Black.copy(alpha = if (isDark) 0.5f else 0.2f),
                )
                .onGloballyPositioned { coordinates ->
                    val loc = IntArray(2)
                    dialogView.getLocationOnScreen(loc)
                    val offsetInWindow = coordinates.positionInWindow()
                    cardAbsoluteScreenPosition = Offset(
                        x = loc[0].toFloat() + offsetInWindow.x,
                        y = loc[1].toFloat() + offsetInWindow.y,
                    )
                },
        ) {
            val localOffsetX = (cardAbsoluteScreenPosition.x - boxPositionInRoot.x).coerceAtLeast(0f)
            val localOffsetY = (cardAbsoluteScreenPosition.y - boxPositionInRoot.y).coerceAtLeast(0f)

            // 1. 中间层 (Middle Glass Layer)：独立折射与模糊卡片底框，不包含任何文字与按钮
            val glassTint = if (isDark) Color(0x2E16202C) else Color(0x33FFFFFF)

            DisposableEffect(Unit) {
                onDispose {
                    backdropBitmap = null
                }
            }

            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clip(RoundedCornerShape(24.dp))
                    .border(1.dp, glassBorderBrush, RoundedCornerShape(24.dp))
                    .liquidGlass(
                        params = effectiveParams,
                        shape = RoundedCornerShape(24.dp),
                        cornerRadius = 24.dp,
                        backdrop = {
                            val capturedBitmap = backdropBitmap
                            val layer = backdropLayer
                            if (capturedBitmap != null) {
                                translate(left = -localOffsetX, top = -localOffsetY) {
                                    drawImage(capturedBitmap)
                                }
                            } else if (layer != null) {
                                translate(left = -localOffsetX, top = -localOffsetY) {
                                    drawLayer(layer)
                                }
                            } else {
                                drawRect(
                                    brush = Brush.radialGradient(
                                        colors = if (isDark) listOf(
                                            Color(0xFF1B2836),
                                            Color(0xFF131C28),
                                            Color(0xFF0C131C),
                                        ) else listOf(
                                            Color(0xFFFFFFFF),
                                            Color(0xFFEAF0F8),
                                            Color(0xFFDCE6F2),
                                        ),
                                        center = Offset(size.width * 0.3f, size.height * 0.2f),
                                        radius = maxOf(size.width, size.height) * 1.2f,
                                    ),
                                )
                            }
                        },
                        tint = glassTint,
                        whiteOverlay = false,
                        decoration = { drawRect(brush = glassSpecularGradient) },
                    ),
            )

            // 2. 最上层 (Top Foreground Layer)：100% 绝对清晰的前景文本、输入框与操作按钮
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
            ) {
                if (titleContent != null) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center,
                    ) {
                        titleContent()
                    }
                } else if (title.isNotEmpty()) {
                    Text(
                        text = title,
                        style = TextStyle(
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = appPalette(isDark).textPrimary,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                content()

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        bottomLeftContent?.invoke()
                    }

                    Surface(
                        onClick = { if (isConfirmEnabled) onConfirm() },
                        shape = RoundedCornerShape(100.dp),
                        color = if (isConfirmEnabled) confirmButtonColor else confirmButtonColor.copy(alpha = 0.4f),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 24.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = confirmButtonText,
                                style = TextStyle(
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = appPalette(isDark).onAccent,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    if (isInspection) {
        Box(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            contentAlignment = Alignment.Center,
        ) {
            dialogCard()
        }
    } else {
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            dialogCard()
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
fun LiquidGlassDialogPreview() {
    MaterialTheme {
        LiquidGlassDialog(
            onDismissRequest = {},
            backdropLayer = null,
            title = "添加种子",
            onConfirm = {},
        ) {
            Text("预览弹窗内容", fontSize = 14.sp)
        }
    }
}
