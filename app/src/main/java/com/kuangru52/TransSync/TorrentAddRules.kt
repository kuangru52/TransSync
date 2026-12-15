package com.kuangru52.transsync

/**
 * 添加种子参数的纯规则，便于在不依赖 Android/网络环境时测试。
 *
 * 返回 [AppError]（资源 + 参数）而不是拼好的中文句子：文案由界面层按当前语言解析，
 * 英文界面下不会再冒出中文提示。
 */
object TorrentAddRules {
    fun validate(url: String, hasFile: Boolean, hrDays: Double): AppError? {
        if (url.isBlank() && !hasFile) return AppError(R.string.err_add_input_required)
        if (!hrDays.isFinite() || hrDays < 0.0) return AppError(R.string.err_add_hr_invalid)
        return null
    }
}
