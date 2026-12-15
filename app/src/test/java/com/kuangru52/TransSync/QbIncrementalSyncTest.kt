package com.kuangru52.transsync

import com.kuangru52.transsync.FakeHttpServer.FakeResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * qBittorrent 增量同步的端到端契约测试 (QbIncrementalSyncTest.kt)
 *
 * 【为什么要有】：真机上的 qB 服务器目前 502，改镜像结构（JsonObject 树 → 强类型快照）
 * 没法靠肉眼回归。这里用 [FakeHttpServer] 演一遍真实交互：
 *
 *   第一轮 rid=0（全量）→ 第二轮 rid=1（只给变化字段 + 一个 torrents_removed）
 *
 * 断言的是"经过两轮增量之后，列表仍然是完整的两条、被删的那条消失、变化字段生效"，
 * 也就是说镜像合并没有把种子弄丢、也没有把旧字段冲掉。
 */
class QbIncrementalSyncTest {

    @Before
    fun setUp() {
        QBittorrentClient.clearCache()
    }

    private fun syncJson(rid: Int, torrents: String, removed: String? = null): String {
        val removedPart = if (removed == null) "" else ""","torrents_removed":[$removed]"""
        return """{"rid":$rid,"torrents":{$torrents}$removedPart}"""
    }

    private fun fetchOnce(repository: TorrentRepository, config: ServerConfig): List<Torrent> {
        val latch = CountDownLatch(1)
        var torrents: List<Torrent>? = null
        var lastError: AppError? = null
        repository.fetchTorrents(config, config.user, config.pass, object : TorrentRepository.Callback {
            override fun onSuccess(result: TorrentRepository.TorrentListResult) {
                torrents = result.torrents
                latch.countDown()
            }

            override fun onError(error: AppError) {
                lastError = error
                latch.countDown()
            }
        })
        assertTrue("列表请求超时", latch.await(10, TimeUnit.SECONDS))
        assertNull("不应报错：$lastError", lastError)
        return torrents.orEmpty()
    }

    @Test
    fun secondSyncPatchMergesIntoFullMirror() {
        val hashA = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        val hashB = "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB"

        val server = FakeHttpServer { request ->
            when {
                request.path.endsWith("/auth/login") ->
                    FakeResponse(200, emptyMap(), "Ok.", contentType = "text/plain")

                // 首轮 rid=0 请求：服务端回全量，并把 rid 推到 7（真实 qB 就是这样递增的）
                request.path.contains("rid=0") -> FakeResponse(
                    200, emptyMap(),
                    syncJson(
                        rid = 7,
                        torrents = """
                            "$hashA":{"name":"甲","state":"uploading","progress":1.0,"size":100,"save_path":"/dl"},
                            "$hashB":{"name":"乙","state":"downloading","progress":0.10,"size":200,"save_path":"/dl"}
                        """.trimIndent(),
                    ),
                )

                // 第二轮：客户端带着 rid=7 来，只给 B 的变化字段，同时删掉 A
                request.path.contains("rid=7") -> FakeResponse(
                    200, emptyMap(),
                    syncJson(
                        rid = 8,
                        torrents = """"${hashB.lowercase()}":{"progress":0.55,"dlspeed":888}""",
                        removed = """"$hashA"""",
                    ),
                )

                else -> FakeResponse(404, emptyMap(), "")
            }
        }.start()

        val config = ServerConfig(
            alias = "fake-qb",
            clientType = ServerConfig.CLIENT_QBITTORRENT,
            rpcUrl = server.baseUrl,
            user = "u",
            pass = "p",
        )
        val repository = TorrentRepository()

        val first = fetchOnce(repository, config)
        assertEquals("首轮全量应拿到两个种子", 2, first.size)

        val second = fetchOnce(repository, config)
        assertEquals(
            "增量轮应只删除被移除的那条；实际请求=" + server.recorded.map { it.path },
            1,
            second.size,
        )
        val remaining = second.first()
        assertEquals("乙", remaining.name)
        assertEquals("未变字段必须保留", 200L, remaining.totalSize)
        assertEquals("变化字段必须生效", 0.55, remaining.percentDone, 0.0001)
        assertNotNull(server.recorded.firstOrNull { it.path.contains("rid=7") })
        server.close()
    }
}
