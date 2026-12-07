package com.kuangru52.transsync

/**
 * 种子列表的纯计算逻辑。
 * 不访问 Android Context、LiveData 或网络，便于测试并避免把筛选/排序逻辑放在 UI 状态管理中。
 */
internal object TorrentListAlgorithms {
    fun filterAndSort(
        source: List<Torrent>,
        filter: String,
        query: String,
        activeLastSeen: Map<Int, Long>,
        now: Long,
    ): List<Torrent> {
        val filteredByCategory = when (filter) {
            "Downloading" -> source.filter { it.status == 3 || it.status == 4 }
            "Seeding" -> source.filter { it.status == 5 || it.status == 6 }
            "Paused" -> source.filter { it.status == 0 }
            "Active" -> source.filter { now - (activeLastSeen[it.id] ?: 0L) <= ACTIVE_WINDOW_MS }
            "Inactive" -> source.filter { now - (activeLastSeen[it.id] ?: 0L) > ACTIVE_WINDOW_MS }
            "Error" -> source.filter {
                it.error != 0 || (it.errorString.isNotEmpty() && !it.errorString.contains("none", ignoreCase = true))
            }
            else -> if (filter.startsWith("tracker:")) {
                val trackerName = filter.substringAfter("tracker:")
                source.filter { it.trackerName == trackerName }
            } else {
                source
            }
        }

        val normalizedQuery = query.lowercase()
        val filteredByQuery = if (normalizedQuery.isEmpty()) {
            filteredByCategory
        } else {
            filteredByCategory.filter {
                it.name.lowercase().contains(normalizedQuery) ||
                    it.trackerName.lowercase().contains(normalizedQuery) ||
                    it.displaySize.lowercase().contains(normalizedQuery)
            }
        }

        // 保持原有排序规则：最近添加的种子优先，其次按 ID 降序。
        return filteredByQuery.sortedWith(
            compareByDescending<Torrent> { it.addedDate }.thenByDescending { it.id },
        )
    }

    private const val ACTIVE_WINDOW_MS = 10_000L
}
