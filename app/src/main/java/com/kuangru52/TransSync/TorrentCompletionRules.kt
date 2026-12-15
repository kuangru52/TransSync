package com.kuangru52.transsync

/**
 * H&R 考核计算的唯一入口。
 *
 * 之前这套算法在三个地方各写了一遍（后台 Worker、种子卡片胶囊、删除确认弹窗），
 * 而且"找不到 HR 标签"时的返回值都不一样，导致同一个种子在卡片上和删除弹窗里结论相反。
 * 前台展示、弹窗判定、后台通知都必须走这里。
 */
internal object TorrentCompletionRules {

    /** 达标后的宽限缓冲：服务器结算有延迟，这段时间内仍按"已达标"展示。 */
    const val GRACE_MILLIS = 30 * 60 * 1000L

    private const val HOUR_MILLIS = 3_600_000L

    /** 从 labels 里解析 "HR:24" 的小时数；没有标签或数值不合法时返回 null。 */
    fun requiredHours(labels: List<String>?): Double? {
        val raw = labels?.firstOrNull { it.startsWith("HR:", ignoreCase = true) } ?: return null
        val hours = raw.substringAfter(':').trim().toDoubleOrNull() ?: return null
        return hours.takeIf { it.isFinite() && it > 0.0 }
    }

    /**
     * 还差多少毫秒才算达标：null = 这个种子根本没有 H&R 要求。
     * 未下载完时返回整个要求时长（此时计时还没开始）。
     */
    fun remainingMillis(
        progress: Double,
        labels: List<String>?,
        completionEpochSeconds: Long,
        nowEpochMillis: Long,
    ): Long? {
        val hours = requiredHours(labels) ?: return null
        val required = (hours * HOUR_MILLIS).toLong()
        if (progress < 1.0 || completionEpochSeconds <= 0L) return required
        return required - (nowEpochMillis - completionEpochSeconds * 1_000L)
    }

    fun remainingMillis(torrent: Torrent, nowEpochMillis: Long = System.currentTimeMillis()): Long? =
        remainingMillis(torrent.percentDone, torrent.labels, torrent.doneDate, nowEpochMillis)

    /**
     * 是否已达标（不含宽限缓冲）。后台通知用这一条：
     * 一到达标线就提示，不要因为界面上的 30 分钟缓冲而晚半小时通知。
     */
    fun isHrComplete(
        progress: Double,
        labels: List<String>?,
        completionEpochSeconds: Long,
        nowEpochMillis: Long,
    ): Boolean {
        val remaining = remainingMillis(progress, labels, completionEpochSeconds, nowEpochMillis) ?: return false
        return remaining <= 0L
    }

    /**
     * 是否已经"尘埃落定"（含宽限缓冲）。界面打勾、删除弹窗判断是否默认删除数据用这一条，
     * 避免刚踩线就删掉还在结算中的种子。
     */
    fun isHrSettled(torrent: Torrent, nowEpochMillis: Long = System.currentTimeMillis()): Boolean {
        val remaining = remainingMillis(torrent, nowEpochMillis) ?: return true // 没有 H&R 要求 = 不受约束
        return remaining <= -GRACE_MILLIS
    }
}
