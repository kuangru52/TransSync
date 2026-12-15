package com.kuangru52.transsync

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.spring

/**
 * 全项目共用的动画参数。
 *
 * 页面进出、抽屉开合的手感本来要在多个文件里各写一遍同样的弹簧参数，
 * 想统一调整回弹感就得挨个文件找。收敛到这里，改一处全局生效。
 */
internal object AppMotion {

    /** 页面滑入滑出 / 抽屉开合：轻微回弹但不过冲。 */
    val slide: AnimationSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 380f)
}
