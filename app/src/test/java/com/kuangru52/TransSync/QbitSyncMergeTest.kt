package com.kuangru52.transsync

import com.google.gson.Gson
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * qBittorrent 增量合并的契约测试。
 *
 * 这里守的是三件容易悄悄坏掉的事：
 * 1. patch 里没有 hash 时也要能拿到 id（否则种子里会出现 null 主键）；
 * 2. 只带变化字段的 patch 不能把其它字段冲掉；
 * 3. 解析失败的 patch 只影响它自己，不能删数据、不能污染旧快照。
 */
class QbitSyncMergeTest {

    private val gson = Gson()

    private fun patchOf(vararg pairs: Pair<String, Any>): JsonObject = JsonObject().apply {
        pairs.forEach { (key, value) ->
            when (value) {
                is String -> addProperty(key, value)
                is Int -> addProperty(key, value)
                is Long -> addProperty(key, value)
                is Double -> addProperty(key, value)
                is Boolean -> addProperty(key, value)
                is JsonObject -> add(key, value)
                else -> error("unsupported test value: $value")
            }
        }
    }

    private val hash = "ABCDEF0123456789ABCDEF0123456789ABCDEF01"

    @Test fun patchOnlyTorrentGetsHashFromKey() {
        val patch = patchOf(
            "name" to "示範種子",
            "state" to "downloading",
            "progress" to 0.25,
            "dlspeed" to 1024L,
            "size" to 2048L,
        )
        val merged = QbitSyncMerge.merge(null, hash.lowercase(), patch, gson)
        assertNotNull(merged)
        assertEquals(hash, merged!!.hash)
        assertEquals("示範種子", merged.name)
        assertEquals("downloading", merged.state)
        assertEquals(0.25, merged.progress, 0.0001)
        assertEquals(1024L, merged.dlspeed)
    }

    @Test fun partialPatchKeepsUntouchedFields() {
        val existing = QbitTorrentInfo(
            hash = hash,
            name = "旧名字",
            state = "uploading",
            progress = 1.0,
            dlspeed = 0L,
            upspeed = 512L,
            size = 7_000_000_000L,
            save_path = "/downloads",
            category = "电影",
        )
        val merged = QbitSyncMerge.merge(
            existing,
            hash.lowercase(),
            patchOf("progress" to 0.5, "dlspeed" to 4096L),
            gson,
        )
        assertNotNull(merged)
        // 被 patch 覆盖的
        assertEquals(0.5, merged!!.progress, 0.0001)
        assertEquals(4096L, merged.dlspeed)
        // 没被 patch 覆盖的必须原样保留
        assertEquals("旧名字", merged.name)
        assertEquals("uploading", merged.state)
        assertEquals(512L, merged.upspeed)
        assertEquals(7_000_000_000L, merged.size)
        assertEquals("/downloads", merged.save_path)
        assertEquals("电影", merged.category)
        assertEquals(hash, merged.hash)
    }

    @Test fun applyHandlesRemovalAndUpsert() {
        val mirror = mutableMapOf<String, QbitTorrentInfo>()
        QbitSyncMerge.apply(
            mirror,
            removed = null,
            patches = mapOf(
                "AAA" to patchOf("name" to "A", "size" to 1L),
                "BBB" to patchOf("name" to "B", "size" to 2L),
            ),
            gson = gson,
        )
        assertEquals(2, mirror.size)
        assertEquals("A", mirror["aaa"]?.name)

        val failed = QbitSyncMerge.apply(
            mirror,
            removed = listOf("AAA"),
            patches = mapOf("BBB" to patchOf("progress" to 0.9)),
            gson = gson,
        )
        assertEquals(0, failed)
        assertEquals(1, mirror.size)
        assertNull(mirror["aaa"])
        assertEquals(0.9, mirror["bbb"]!!.progress, 0.0001)
        assertEquals("B", mirror["bbb"]!!.name)
    }

    @Test fun malformedPatchIsReportedAndDoesNotOverwrite() {
        val mirror = mutableMapOf<String, QbitTorrentInfo>()
        QbitSyncMerge.apply(
            mirror,
            removed = null,
            patches = mapOf("CCC" to patchOf("name" to "稳", "size" to 3L)),
            gson = gson,
        )
        val before = mirror["ccc"]

        // progress 应该是数字，这里塞一个对象：反序列化必然失败
        val failed = QbitSyncMerge.apply(
            mirror,
            removed = null,
            patches = mapOf("CCC" to patchOf("progress" to JsonObject().apply { addProperty("bad", 1) })),
            gson = gson,
        )
        assertEquals(1, failed)
        assertEquals(before, mirror["ccc"]) // 旧快照必须原样保留
    }

    @Test fun explicitHashInPatchWins() {
        val merged = QbitSyncMerge.merge(
            null,
            "lowercasekey",
            patchOf("hash" to "UPPER-CASE-HASH", "name" to "有 hash 的 patch", "size" to 5L),
            gson,
        )
        assertNotNull(merged)
        assertEquals("UPPER-CASE-HASH", merged!!.hash)
    }

    @Test fun nullHashPatchNeverProducesEmptyId() {
        val merged = QbitSyncMerge.merge(null, hash.lowercase(), patchOf("name" to "无 hash"), gson)
        assertNotNull(merged)
        assertTrue(merged!!.hash.isNotEmpty())
        assertEquals(hash, merged.hash)
    }
}
