package com.kuangru52.transsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentMaintenanceRepositoryTest {
    @Test fun validHashesAreNormalized() {
        assertEquals(listOf("aabb", "ccdd"), TorrentMaintenanceRules.validateHashes(2, listOf(" AABB ", "CcDd")))
    }

    @Test fun emptyOrMissingHashesAreRejected() {
        assertNull(TorrentMaintenanceRules.validateHashes(1, emptyList()))
        assertNull(TorrentMaintenanceRules.validateHashes(2, listOf("aabb")))
        assertNull(TorrentMaintenanceRules.validateHashes(1, listOf(" ")))
    }

    @Test fun duplicateHashesAreRejected() {
        assertNull(TorrentMaintenanceRules.validateHashes(2, listOf("AABB", "aabb")))
    }

    @Test fun emptySelectionIsRejected() {
        assertNull(TorrentMaintenanceRules.validateHashes(0, emptyList()))
    }

    @Test fun trackerDiffProducesAddsAndRemovals() {
        val result = TorrentMaintenanceRules.diffTrackerUrls(
            listOf("https://old.example/announce", "https://keep.example/announce"),
            listOf("https://keep.example/announce", " https://new.example/announce ", "https://new.example/announce")
        )
        assertEquals(listOf("https://new.example/announce"), result.first)
        assertEquals(listOf("https://old.example/announce"), result.second)
    }

    @Test fun unchangedTrackerListProducesNoOperations() {
        val result = TorrentMaintenanceRules.diffTrackerUrls(listOf("a", "b"), listOf("b", "a", "a"))
        assertEquals(emptyList<String>(), result.first)
        assertEquals(emptyList<String>(), result.second)
    }
}
