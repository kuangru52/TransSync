package com.kuangru52.transsync

import org.junit.Assert.assertEquals
import org.junit.Test

class TorrentListAlgorithmsTest {
    private val now = 100_000L

    @Test
    fun downloadingFilterKeepsDownloadingAndQueuedTorrents() {
        val source = listOf(torrent(1, status = 3), torrent(2, status = 4), torrent(3, status = 5))
        val result = TorrentListAlgorithms.filterAndSort(source, "Downloading", "", emptyMap(), now)
        assertEquals(listOf(2, 1), result.map { it.id })
    }

    @Test
    fun activeAndInactiveFiltersUseTenSecondWindow() {
        val source = listOf(torrent(1), torrent(2), torrent(3))
        val lastSeen = mapOf(1 to (now - 9_999), 2 to (now - 10_001))
        val active = TorrentListAlgorithms.filterAndSort(source, "Active", "", lastSeen, now)
        val inactive = TorrentListAlgorithms.filterAndSort(source, "Inactive", "", lastSeen, now)
        assertEquals(listOf(1), active.map { it.id })
        assertEquals(listOf(3, 2), inactive.map { it.id })
    }

    @Test
    fun trackerAndSearchFiltersCanBeCombined() {
        val source = listOf(
            torrent(1, name = "Ubuntu ISO", trackerName = "Tracker A"),
            torrent(2, name = "Fedora ISO", trackerName = "Tracker A"),
            torrent(3, name = "Ubuntu mirror", trackerName = "Tracker B"),
        )
        val result = TorrentListAlgorithms.filterAndSort(source, "tracker:Tracker A", "ubuntu", emptyMap(), now)
        assertEquals(listOf(1), result.map { it.id })
    }

    @Test
    fun sortingRemainsAddedDateDescendingThenIdDescending() {
        val source = listOf(torrent(1, addedDate = 10), torrent(3, addedDate = 20), torrent(2, addedDate = 20))
        val result = TorrentListAlgorithms.filterAndSort(source, "All", "", emptyMap(), now)
        assertEquals(listOf(3, 2, 1), result.map { it.id })
    }

    private fun torrent(
        id: Int,
        status: Int = 0,
        name: String = "torrent-$id",
        trackerName: String = "",
        addedDate: Long = id.toLong(),
    ) = Torrent(
        id = id,
        status = status,
        name = name,
        trackerName = trackerName,
        addedDate = addedDate,
    )
}
