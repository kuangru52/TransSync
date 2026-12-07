package com.kuangru52.transsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentActionRepositoryTest {
    @Test
    fun resolvesSelectedIdsToExactHashes() {
        val torrents = listOf(
            Torrent(id = 1, hash = "hash-one"),
            Torrent(id = 2, hash = "hash-two"),
            Torrent(id = 3, hash = "hash-three"),
        )
        assertEquals(listOf("hash-two", "hash-one"), TorrentActionRepository.resolveSelectedHashes(listOf(2, 1), torrents))
    }

    @Test
    fun refusesWhenAnySelectedIdCannotBeResolved() {
        val torrents = listOf(Torrent(id = 1, hash = "hash-one"))
        assertNull(TorrentActionRepository.resolveSelectedHashes(listOf(1, 99), torrents))
    }

    @Test
    fun refusesAmbiguousHashCodeCollision() {
        val torrents = listOf(
            Torrent(id = 42, hash = "hash-one"),
            Torrent(id = 42, hash = "hash-two"),
        )
        assertNull(TorrentActionRepository.resolveSelectedHashes(listOf(42), torrents))
    }
}
