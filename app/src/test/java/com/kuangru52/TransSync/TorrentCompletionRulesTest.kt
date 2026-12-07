package com.kuangru52.transsync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentCompletionRulesTest {
    private val completedAt = 1_700_000_000L
    private val completedAtMs = completedAt * 1_000L

    @Test
    fun incompleteTorrentNeverPassesHr() {
        assertFalse(TorrentCompletionRules.isHrComplete(0.99, listOf("HR:1"), completedAt, completedAtMs + 8_000_000))
    }

    @Test
    fun torrentWithoutHrLabelDoesNotPassHr() {
        assertFalse(TorrentCompletionRules.isHrComplete(1.0, listOf("movie"), completedAt, completedAtMs + 8_000_000))
    }

    @Test
    fun hrPassesOnlyAfterRequiredTime() {
        assertFalse(TorrentCompletionRules.isHrComplete(1.0, listOf("HR:2"), completedAt, completedAtMs + 7_199_999))
        assertTrue(TorrentCompletionRules.isHrComplete(1.0, listOf("HR:2"), completedAt, completedAtMs + 7_200_000))
    }

    @Test
    fun invalidHrValuesAreIgnored() {
        assertFalse(TorrentCompletionRules.isHrComplete(1.0, listOf("HR:NaN"), completedAt, completedAtMs + 99_000_000))
        assertFalse(TorrentCompletionRules.isHrComplete(1.0, listOf("HR:-2"), completedAt, completedAtMs + 99_000_000))
    }
}
