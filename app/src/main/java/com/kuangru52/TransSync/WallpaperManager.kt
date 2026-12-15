package com.kuangru52.transsync

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.net.toUri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 背景壁纸与高斯模糊管理器 (WallpaperManager.kt)
 *
 * 【作用与功能】：
 * 全应用背景壁纸的核心下载、缓存与 Compose 渲染组件：
 * 1. WallpaperBackground：自动根据当前模式（无壁纸 / 每日 Bing / 本地轮播）与高斯模糊度渲染全局背景；
 * 2. fetchBingWallpaperToday：自动后台请求 Bing API 获取每日精选图片并缓存在应用私有目录；
 * 3. 本地轮播逻辑：多图根据当前小时数自动计算平滑轮播。
 */
object WallpaperManager {

    private const val BING_API = "https://www.bing.com/HPImageArchive.aspx?format=js&idx=0&n=1&mkt=zh-CN"
    private const val BING_HOST = "https://www.bing.com"

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /**
     * 异步获取/缓存每日 Bing 壁纸图片文件
     */
    suspend fun getBingWallpaperFile(context: Context): File? = withContext(Dispatchers.IO) {
        try {
            val cacheDir = File(context.cacheDir, "wallpapers").apply { if (!exists()) mkdirs() }
            val dateStr = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.getDefault()).format(java.util.Date())
            val targetFile = File(cacheDir, "bing_$dateStr.jpg")

            if ((targetFile.exists()) && (targetFile.length() > 0L)) {
                return@withContext targetFile
            }

            val request = Request.Builder().url(BING_API).build()
            val response = client.newCall(request).execute()
            if (response.isSuccessful) {
                val jsonStr = response.body?.string() ?: return@withContext null
                val jsonObj = JSONObject(jsonStr)
                val images = jsonObj.optJSONArray("images")
                if ((images != null) && (images.length() > 0)) {
                    val urlPath = images.getJSONObject(0).optString("url")
                    if (urlPath.isNotBlank()) {
                        val fullUrl = if (urlPath.startsWith("http")) urlPath else "$BING_HOST$urlPath"
                        val imgRequest = Request.Builder().url(fullUrl).build()
                        val imgResponse = client.newCall(imgRequest).execute()
                        if (imgResponse.isSuccessful) {
                            val bytes = imgResponse.body?.bytes() ?: return@withContext null
                            targetFile.writeBytes(bytes)
                            return@withContext targetFile
                        }
                    }
                }
            }
        } catch (e: Exception) {
            AppLog.e("Wallpaper", e)
        }
        return@withContext null
    }

    /**
     * 按屏幕尺寸计算下采样倍数，避免把 4K 壁纸按原尺寸解成几十 MB 的位图。
     */
    private fun sampleSizeOf(bounds: BitmapFactory.Options, targetWidth: Int, targetHeight: Int): Int {
        var sample = 1
        val safeWidth = targetWidth.coerceAtLeast(1)
        val safeHeight = targetHeight.coerceAtLeast(1)
        while ((bounds.outWidth / (sample * 2) >= safeWidth) &&
            (bounds.outHeight / (sample * 2) >= safeHeight)
        ) {
            sample *= 2
        }
        return sample
    }

    private fun decodeSampledFile(path: String, targetWidth: Int, targetHeight: Int): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if ((bounds.outWidth <= 0) || (bounds.outHeight <= 0)) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSizeOf(bounds, targetWidth, targetHeight) }
        return BitmapFactory.decodeFile(path, options)
    }

    private fun decodeSampledUri(context: Context, uri: Uri, targetWidth: Int, targetHeight: Int): android.graphics.Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if ((bounds.outWidth <= 0) || (bounds.outHeight <= 0)) return null
        val options = BitmapFactory.Options().apply { inSampleSize = sampleSizeOf(bounds, targetWidth, targetHeight) }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    // 同一张壁纸会在列表页、详情页、设置页各渲染一次，缓存解码结果避免重复解码与重复占内存。
    @Volatile
    private var cachedBitmapKey: String? = null
    @Volatile
    private var cachedBitmap: ImageBitmap? = null

    private fun cachedDecode(key: String, decoder: () -> android.graphics.Bitmap?): ImageBitmap? {
        cachedBitmap?.let { if (cachedBitmapKey == key) return it }
        val bitmap = decoder() ?: return null
        return bitmap.asImageBitmap().also {
            cachedBitmap = it
            cachedBitmapKey = key
        }
    }

    private fun targetSizeOf(context: Context): Pair<Int, Int> {
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }

    /**
     * 根据当前壁纸模式（Bing 或 本地轮播）获取当前应该呈现的 ImageBitmap
     */
    suspend fun loadCurrentWallpaperBitmap(context: Context, mode: String, localUris: List<String>): ImageBitmap? = withContext(Dispatchers.IO) {
        try {
            val (targetWidth, targetHeight) = targetSizeOf(context)
            if (mode == "bing") {
                val bingFile = getBingWallpaperFile(context)
                if ((bingFile != null) && (bingFile.exists())) {
                    return@withContext cachedDecode(bingFile.absolutePath) {
                        decodeSampledFile(bingFile.absolutePath, targetWidth, targetHeight)
                    }
                }
            } else if (mode == "local" && localUris.isNotEmpty()) {
                // 每 1 小时自动轮播 (按当前小时时间戳 % 图片列表数量)
                val currentHourIndex = (System.currentTimeMillis() / (3600 * 1000L)).toInt()
                val selectedIndex = (currentHourIndex % localUris.size + localUris.size) % localUris.size
                val uriStr = localUris[selectedIndex]

                // 1. 优先尝试解译应用私有目录文件路径
                if (uriStr.startsWith("/")) {
                    val file = File(uriStr)
                    if ((file.exists()) && (file.length() > 0L)) {
                        val bitmap = cachedDecode(file.absolutePath) {
                            decodeSampledFile(file.absolutePath, targetWidth, targetHeight)
                        }
                        if (bitmap != null) return@withContext bitmap
                    }
                }

                // 2. 尝试解译 content:// 协议 Uri
                try {
                    val uri = uriStr.toUri()
                    cachedDecode("uri:$uriStr") {
                        decodeSampledUri(context, uri, targetWidth, targetHeight)
                    }?.let { return@withContext it }
                } catch (e: Exception) {
                    AppLog.e("Wallpaper", e)
                }
            }
        } catch (e: Exception) {
            AppLog.e("Wallpaper", e)
        }
        return@withContext null
    }
}

/**
 * 全应用通用的全屏壁纸渲染背景组件
 */
@Composable
fun WallpaperBackground(
    modifier: Modifier = Modifier,
) {
    val isInspection = LocalInspectionMode.current
    val isDark = isSystemInDarkTheme()
    val baseColor = if (isDark) Color(0xFF0E141D) else Color(0xFFF5F7FA)

    if (isInspection) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(baseColor),
        )
        return
    }

    val context = LocalContext.current
    val mode = SettingsManager.getWallpaperMode(context)
    val localUris = SettingsManager.getLocalWallpaperUris(context)
    val blurRadius = SettingsManager.getWallpaperBlur(context)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(baseColor),
    ) {
        var wallpaperBitmap by remember(mode, localUris, SettingsManager.wallpaperStateVersion) {
            mutableStateOf<ImageBitmap?>(null)
        }

        LaunchedEffect(mode, localUris, SettingsManager.wallpaperStateVersion) {
            if (mode != "none") {
                val loaded = WallpaperManager.loadCurrentWallpaperBitmap(context, mode, localUris)
                loaded?.let { wallpaperBitmap = it }
            } else {
                wallpaperBitmap = null
            }
        }

        if (mode != "none" && wallpaperBitmap != null) {
            Image(
                bitmap = wallpaperBitmap!!,
                contentDescription = "壁纸背景",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (blurRadius > 0f) Modifier.blur(blurRadius.dp) else Modifier),
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(if (isDark) Color(0x55000000) else Color(0x22FFFFFF)),
            )
        }
    }
}
