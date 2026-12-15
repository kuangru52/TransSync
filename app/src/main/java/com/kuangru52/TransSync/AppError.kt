package com.kuangru52.transsync

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable

/**
 * 结构化的用户可见错误 (AppError.kt)
 *
 * 【要解决的问题】：仓库层（[TorrentRepository]、[TorrentActionRepository] 等）没有 Context，
 * 之前直接把中文句子拼在代码里往下传。英文界面下就会冒出"qBittorrent 登录失败：请检查账号密码"
 * 这种中英混杂的提示，而且文案散在 6 个文件、50 多处，改一句要找半天。
 *
 * 【做法】：
 * - 仓库层只说"是哪条错误 + 一个参数"（HTTP 码或异常信息），不碰任何自然语言；
 * - Context 由离界面最近的一层（Composable / ViewModel / DialogUtils）负责，用 [text] 解析；
 * - 资源本身在 `values/strings.xml` 和 `values-en/strings.xml` 里成对维护，漏翻会被 lint 拦下。
 */
@Immutable
data class AppError(
    @StringRes val resId: Int,
    /** 唯一的格式化参数：HTTP 状态码、上游返回的原因，或异常 message。 */
    val arg: String? = null,
) {
    /** 解析成当前语言的文案；参数为空时退回不带参数的那条资源。 */
    fun text(context: Context): String = when {
        arg.isNullOrBlank() -> context.getString(resId)
        else -> context.getString(resId, arg)
    }
}
