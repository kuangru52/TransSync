package com.kuangru52.transsync

/** 添加种子参数的纯规则，便于在不依赖 Android/网络环境时测试。 */
object TorrentAddRules {
    fun validate(url: String, hasFile: Boolean, hrDays: Double): String? {
        if (url.isBlank() && !hasFile) return "请输入磁力链接/下载地址，或选择种子文件"
        if (!hrDays.isFinite() || hrDays < 0.0) return "H&R 天数无效"
        return null
    }
}
