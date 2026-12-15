package com.kuangru52.transsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TorrentAddRulesTest {
    @Test fun urlOnlyIsAccepted() {
        assertNull(TorrentAddRules.validate("magnet:?xt=urn:btih:abc", false, 0.0))
    }

    @Test fun fileOnlyIsAccepted() {
        assertNull(TorrentAddRules.validate("", true, 1.5))
    }

    @Test fun emptyInputIsRejected() {
        assertEquals(AppError(R.string.err_add_input_required), TorrentAddRules.validate("  ", false, 0.0))
    }

    @Test fun negativeOrNonFiniteHrIsRejected() {
        val expected = AppError(R.string.err_add_hr_invalid)
        assertEquals(expected, TorrentAddRules.validate("magnet:?x", false, -1.0))
        assertEquals(expected, TorrentAddRules.validate("magnet:?x", false, Double.NaN))
        assertEquals(expected, TorrentAddRules.validate("magnet:?x", false, Double.POSITIVE_INFINITY))
    }
}
