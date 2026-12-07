package com.kuangru52.transsync

/** 与 Android/网络无关的维护操作校验规则，便于单元测试。 */
object TorrentMaintenanceRules {
    /** 空 Hash、数量不匹配或重复 Hash 均拒绝 qBittorrent 操作。 */
    fun validateHashes(expectedCount: Int, hashes: List<String>): List<String>? {
        if (expectedCount <= 0) return null
        val normalized = hashes.map { it.trim().lowercase() }
        if (normalized.size != expectedCount || normalized.any { it.isBlank() } || normalized.distinct().size != expectedCount) return null
        return normalized
    }

    /** 返回 Pair(addUrls, removeUrls)，忽略空行、首尾空格和重复项。 */
    fun diffTrackerUrls(oldUrls: List<String>, newUrls: List<String>): Pair<List<String>, List<String>> {
        val old = oldUrls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val new = newUrls.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return new.filterNot(old::contains) to old.filterNot(new::contains)
    }
}
