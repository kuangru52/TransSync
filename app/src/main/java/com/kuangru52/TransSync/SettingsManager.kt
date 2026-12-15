package com.kuangru52.transsync

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat

/**
 * 液态玻璃着色器与光学参数聚合数据类
 */
data class GlassParams(
    val refraction: Float,
    val refractionHeight: Float,
    val blurRadius: Float,
    val saturationBoost: Float,
    val contrast: Float,
    val whitePoint: Float,
)

/**
 * 全局应用设置与 Shader 光学参数管理器 (SettingsManager.kt)
 *
 * 【作用与功能】：
 * 1. 外观与多语言：管理深色/浅色/跟随系统主题模式以及中文/英文/跟随系统多语言切换；
 * 2. 壁纸与模糊：管理背景壁纸模式 (无壁纸 / 每日 Bing / 本地轮播)、高斯模糊度与本地壁纸图片路径列表；
 * 3. 隐私模式与开发者模式：管理隐藏种子敏感名称的隐私模式与连点开启的 Shader 调试开发者模式；
 * 4. 3D AGSL 玻璃参数：集中管理网速条、顶栏及弹窗卡片的折射、高度、模糊度与白点等 [GlassParams] 光学参数。
 */
/** 液态玻璃参数归属的控件。存储键统一为 "<prefix>_<field>"，与历史版本完全兼容。 */
enum class GlassTarget(val prefix: String) {
    Speedbar("speedbar"),
    Fab("fab"),
    TopBar("topbar"),
    Dialog("dialog"),
}

/** 各控件液态玻璃的出厂默认值：首次安装与"重置"按钮必须共用这一份，否则两者会不一致。 */
object GlassDefaults {
    fun of(target: GlassTarget, isDark: Boolean = false): GlassParams = when (target) {
        GlassTarget.Speedbar -> GlassParams(-30f, 3f, 14f, 1.60f, 0f, 0.10f)
        GlassTarget.Fab -> GlassParams(40f, 37f, 10f, 1.40f, 0.12f, 0.08f)
        GlassTarget.TopBar -> GlassParams(if (isDark) -25f else 25f, 12f, 20f, 1.5f, 0.15f, 0.10f)
        GlassTarget.Dialog -> GlassParams(-21f, 8f, 26f, 1.00f, 0f, 0f)
    }
}

object SettingsManager {

    private const val PREFS_NAME = "settings_prefs"
    private const val KEY_THEME = "app_theme" // "system", "light", "dark"
    private const val KEY_LANG = "app_language" // "system", "zh", "en"
    private const val KEY_PRIVACY = "privacy_mode"
    private const val KEY_PEER_GEO_ENABLED = "peer_geo_enabled"
    private const val KEY_NOTIFICATION_ASKED = "notification_permission_asked"
    private const val KEY_CUSTOM_TRACKERS = "custom_tracker_mappings"

    // 壁纸配置 Key
    private const val KEY_WALLPAPER_MODE = "wallpaper_mode" // "none", "bing", "local"
    private const val KEY_WALLPAPER_LOCAL_URIS = "wallpaper_local_uris"
    private const val KEY_WALLPAPER_BLUR = "wallpaper_blur"

    var wallpaperStateVersion by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    // 液态玻璃参数不再逐个声明 Key：统一由 GlassTarget.prefix + 字段名拼出。

    fun getCustomTrackerMappings(context: Context): Map<String, String> {
        val jsonStr = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_CUSTOM_TRACKERS, null) ?: return emptyMap()
        return try {
            val jsonObj = org.json.JSONObject(jsonStr)
            val map = mutableMapOf<String, String>()
            val keys = jsonObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = jsonObj.getString(key)
                if (key.isNotBlank() && value.isNotBlank()) {
                    map[key.trim()] = value.trim()
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun saveCustomTrackerMappings(context: Context, mappings: Map<String, String>) {
        val jsonObj = org.json.JSONObject()
        for ((key, value) in mappings) {
            if (key.isNotBlank() && value.isNotBlank()) {
                jsonObj.put(key.trim(), value.trim())
            }
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_CUSTOM_TRACKERS, jsonObj.toString()) }
    }

    @Suppress("unused")
    fun setCustomTrackerMapping(context: Context, trackerDomain: String, labelName: String) {
        val current = getCustomTrackerMappings(context).toMutableMap()
        if (trackerDomain.isNotBlank() && labelName.isNotBlank()) {
            current[trackerDomain.trim()] = labelName.trim()
            saveCustomTrackerMappings(context, current)
        }
    }

    @Suppress("unused")
    fun removeCustomTrackerMapping(context: Context, trackerDomain: String) {
        val current = getCustomTrackerMappings(context).toMutableMap()
        current.remove(trackerDomain.trim())
        saveCustomTrackerMappings(context, current)
    }

    fun isPrivacyMode(context: Context): Boolean {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PRIVACY, false)
    }

    fun setPrivacyMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_PRIVACY, enabled) }
    }

    fun isPeerGeoEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_PEER_GEO_ENABLED, true)

    fun setPeerGeoEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_PEER_GEO_ENABLED, enabled) }
        if (!enabled) GeoIpService.clearCache()
    }

    /** 记录是否已经弹过通知权限申请，避免每次冷启动重复打扰。 */
    fun hasAskedNotificationPermission(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_NOTIFICATION_ASKED, false)

    fun setAskedNotificationPermission(context: Context, asked: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putBoolean(KEY_NOTIFICATION_ASKED, asked) }
    }

    // --- 液态玻璃光学参数：4 个控件共用一套读写实现 ---
    // 旧版本是 6 个字段 × 4 个控件 = 24 个 getter + 24 个 setter，改一个默认值要动四处，
    // 而且同一份数据存在两套读法（getFabRefraction 与 getFabGlassParams 的默认值各自维护）。
    // 现在统一走 GlassTarget + GlassDefaults，键名仍是 "<prefix>_<field>"，历史数据不受影响。

    // 现在只有读取方：调参 UI 已移除，运行期不再写这些键，默认值以 GlassDefaults 为准。

    private fun glassKey(target: GlassTarget, field: String) = "${target.prefix}_$field"

    fun getGlass(context: Context, target: GlassTarget, isDark: Boolean = false): GlassParams {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val def = GlassDefaults.of(target, isDark)
        return GlassParams(
            refraction = prefs.getFloat(glassKey(target, "refraction"), def.refraction),
            refractionHeight = prefs.getFloat(glassKey(target, "height"), def.refractionHeight),
            blurRadius = prefs.getFloat(glassKey(target, "blur"), def.blurRadius),
            saturationBoost = prefs.getFloat(glassKey(target, "saturation"), def.saturationBoost),
            contrast = prefs.getFloat(glassKey(target, "contrast"), def.contrast),
            whitePoint = prefs.getFloat(glassKey(target, "white_point"), def.whitePoint),
        )
    }

    // --- 兼容旧调用点的一行包装 ---
    fun getTopBarGlassParams(context: Context, isDark: Boolean): GlassParams =
        getGlass(context, GlassTarget.TopBar, isDark)

    fun getDialogGlassParams(context: Context, isDark: Boolean): GlassParams =
        getGlass(context, GlassTarget.Dialog, isDark)


    fun getWallpaperMode(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WALLPAPER_MODE, "bing") ?: "bing"
    }

    fun setWallpaperMode(context: Context, mode: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_WALLPAPER_MODE, mode) }
        wallpaperStateVersion++
    }

    fun getLocalWallpaperUris(context: Context): List<String> {
        val json = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WALLPAPER_LOCAL_URIS, null) ?: return emptyList()
        return try {
            val jsonArray = org.json.JSONArray(json)
            val list = mutableListOf<String>()
            for (i in 0 until jsonArray.length()) {
                list.add(jsonArray.getString(i))
            }
            list
        } catch (_: Exception) { emptyList() }
    }

    fun setLocalWallpaperUris(context: Context, uris: List<String>) {
        val jsonArray = org.json.JSONArray()
        uris.forEach { jsonArray.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_WALLPAPER_LOCAL_URIS, jsonArray.toString()) }
        wallpaperStateVersion++
    }

    private var currentWallpaperBlurState = androidx.compose.runtime.mutableFloatStateOf(-1f)

    fun getWallpaperBlur(context: Context): Float {
        if (currentWallpaperBlurState.floatValue < 0f) {
            val saved = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getFloat(KEY_WALLPAPER_BLUR, 20f)
            currentWallpaperBlurState.floatValue = saved
        }
        return currentWallpaperBlurState.floatValue
    }

    fun setWallpaperBlur(context: Context, blurRadius: Float) {
        currentWallpaperBlurState.floatValue = blurRadius
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putFloat(KEY_WALLPAPER_BLUR, blurRadius) }
    }

    fun getThemeMode(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_THEME, "system") ?: "system"
    }

    fun setThemeMode(context: Context, themeMode: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_THEME, themeMode) }

        val nightMode = when (themeMode) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)
    }

    fun getLanguage(context: Context): String {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_LANG, "system") ?: "system"
    }

    fun setLanguage(context: Context, lang: String) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit { putString(KEY_LANG, lang) }

        val locales = when (lang) {
            "zh" -> LocaleListCompat.forLanguageTags("zh-CN")
            "en" -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }

    fun applySettingsOnAppStart(context: Context) {
        val nightMode = when (getThemeMode(context)) {
            "light" -> AppCompatDelegate.MODE_NIGHT_NO
            "dark" -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(nightMode)

        val locales = when (getLanguage(context)) {
            "zh" -> LocaleListCompat.forLanguageTags("zh-CN")
            "en" -> LocaleListCompat.forLanguageTags("en")
            else -> LocaleListCompat.getEmptyLocaleList()
        }
        AppCompatDelegate.setApplicationLocales(locales)
    }
}