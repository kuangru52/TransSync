package com.kuangru52.transsync

import android.util.Log

/**
 * 统一日志出口。
 *
 * 以前各处直接 `e.printStackTrace()`：debug 下刷屏、release 下打到 stderr（logcat 里既没有
 * 级别也没有 tag），线上排查基本无从下手。这里统一收口，后续要接崩溃上报只需要改这一处。
 */
object AppLog {

    private const val TAG = "TransSync"

    /** debug 包全量输出；release 只留警告以上，避免把用户日志刷爆。 */
    private val verbose: Boolean = BuildConfig.DEBUG

    fun d(scope: String, message: String) {
        if (verbose) Log.d(TAG, "[$scope] $message")
    }

    fun i(scope: String, message: String) {
        if (verbose) Log.i(TAG, "[$scope] $message")
    }

    fun w(scope: String, message: String, throwable: Throwable? = null) {
        Log.w(TAG, "[$scope] $message", throwable)
    }

    fun e(scope: String, throwable: Throwable? = null, message: String? = null) {
        Log.e(TAG, "[$scope] ${message ?: throwable?.message ?: "unknown error"}", throwable)
    }
}
