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
        assertEquals("请输入磁力链接/下载地址，或选择种子文件", TorrentAddRules.validate("  ", false, 0.0))
    }

    @Test fun negativeOrNonFiniteHrIsRejected() {
        assertEquals("H&R 天数无效", TorrentAddRules.validate("magnet:?x", false, -1.0))
        assertEquals("H&R 天数无效", TorrentAddRules.validate("magnet:?x", false, Double.NaN))
        assertEquals("H&R 天数无效", TorrentAddRules.validate("magnet:?x", false, Double.POSITIVE_INFINITY))
    }
}
