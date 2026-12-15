package com.kuangru52.transsync

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 服务器圆形头像。
 *
 * 抽屉、设置页、添加种子弹窗原来各自实现了一遍：位图解码 + 自签名证书探测 + 未选中去色 + 安全角标。
 * 三份代码不仅重复，连"是否对 http 明文告警"的判定都各写了一次。统一到这里。
 *
 * @param onClick 传 null 表示纯展示（设置页的行、弹窗标题），非 null 时整个头像可点击（抽屉切服）。
 */
@Composable
fun ServerAvatar(
    alias: String,
    rpcUrl: String,
    avatarUri: String,
    isActive: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    activeColor: Color = appPalette().accent,
    onClick: (() -> Unit)? = null,
) {
    val palette = appPalette()
    val urlLower = rpcUrl.trim().lowercase()

    var isSelfSigned by remember(urlLower) { mutableStateOf(false) }
    LaunchedEffect(urlLower) {
        if (urlLower.startsWith("https://")) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                isSelfSigned = SslCheckUtils.isSelfSignedSsl(rpcUrl)
            }
        }
    }

    val badgeColor = when {
        urlLower.startsWith("http://") -> palette.statusError // 红：HTTP 明文
        urlLower.startsWith("https://") && isSelfSigned -> palette.statusVerifying // 黄：自签名
        else -> null // 受信任证书，不打扰
    }

    val avatarBitmap = remember(avatarUri) {
        if (avatarUri.isBlank()) {
            null
        } else {
            try {
                val file = java.io.File(avatarUri)
                if (file.exists()) android.graphics.BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
            } catch (_: Exception) {
                null
            }
        }
    }

    val badgeSize = size * 0.38f
    val borderWidth = if (isActive) 2.dp else 1.dp
    val borderColor = if (isActive) palette.onAccent else palette.chipBorder
    val shape = CircleShape

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        val surfaceModifier = Modifier.fillMaxSize()
        val surfaceColor = if (isActive) activeColor else palette.chip

        val content: @Composable () -> Unit = {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (avatarBitmap != null) {
                    Image(
                        bitmap = avatarBitmap,
                        contentDescription = alias,
                        contentScale = ContentScale.Crop,
                        alpha = if (isActive) 1f else 0.9f,
                        colorFilter = if (isActive) null else grayscaleFilter,
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(shape),
                    )
                } else {
                    Text(
                        text = alias.trim().take(1).ifEmpty { "S" },
                        fontSize = (size.value * 0.40f).sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        color = if (isActive) palette.onAccent else palette.textTertiary,
                    )
                }
            }
        }

        if (onClick != null) {
            Surface(
                onClick = onClick,
                shape = shape,
                color = surfaceColor,
                border = BorderStroke(borderWidth, borderColor),
                shadowElevation = if (isActive) 8.dp else 2.dp,
                modifier = surfaceModifier,
                content = content,
            )
        } else {
            Surface(
                shape = shape,
                color = surfaceColor,
                border = BorderStroke(borderWidth, borderColor),
                shadowElevation = if (isActive) 8.dp else 2.dp,
                modifier = surfaceModifier,
                content = content,
            )
        }

        if (badgeColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size(badgeSize)
                    .clip(shape)
                    .background(palette.cardStrong)
                    .padding(1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_exclamation_circle),
                    contentDescription = stringResource(R.string.cd_connection_warning),
                    tint = badgeColor,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/** 未选中服务器的去色滤镜。 */
private val grayscaleFilter = ColorFilter.colorMatrix(
    ColorMatrix().apply { setToSaturation(0f) },
)
