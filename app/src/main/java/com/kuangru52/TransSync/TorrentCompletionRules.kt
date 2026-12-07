package com.kuangru52.transsync

/** Pure H&R completion calculation shared by foreground and background logic. */
internal object TorrentCompletionRules {
    fun isHrComplete(
        progress: Double,
        labels: List<String>,
        completionEpochSeconds: Long,
        nowEpochMillis: Long,
    ): Boolean {
        if (progress < 1.0 || completionEpochSeconds <= 0L) return false
        val requiredHours = labels.firstOrNull { it.startsWith("HR:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.toDoubleOrNull() ?: return false
        if (!requiredHours.isFinite() || requiredHours <= 0.0) return false
        val requiredMillis = requiredHours * 3_600_000.0
        val elapsedMillis = (nowEpochMillis - completionEpochSeconds * 1_000L).coerceAtLeast(0L).toDouble()
        return elapsedMillis >= requiredMillis
    }
}
