package com.kuangru52.transsync

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * 窗口相关的公共配置。
 *
 * 四个 Activity（登录、列表、详情、设置）原来各有一份逐行相同的 setupStatusBar()，
 * 改一处就必须记得同步改四处。统一到这里。
 */
internal object AppWindowUtils {

    /** 全屏沉浸式：状态栏/导航栏透明，图标深浅跟随当前主题。 */
    @Suppress("DEPRECATION")
    fun applyEdgeToEdge(activity: Activity) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        activity.window.statusBarColor = Color.TRANSPARENT
        activity.window.navigationBarColor = Color.TRANSPARENT

        val isDark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        WindowInsetsControllerCompat(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !isDark
            isAppearanceLightNavigationBars = !isDark
        }
    }
}
