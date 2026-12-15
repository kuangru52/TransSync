package com.kuangru52.transsync

import com.kuangru52.transsync.FakeHttpServer.FakeResponse
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 网络层契约测试 (NetworkContractTest.kt)
 *
 * 【作用与功能】：
 * - 用本机 [FakeHttpServer] 顶替真实 NAS / qBittorrent，校验客户端实际发出的报文与异常路径；
 * - 覆盖 Transmission 409 会话头重试、401 不重试、qB 会话失效自动重登、请求取消、连接失败；
 * - 顺带固定 `/sync/maindata` 增量字段的解析契约，防止改模型把列表页打空。
 *
 * 这些用例跑在 JVM 上（无 Robolectric、无 MockWebServer），离线也能执行。
 */
class NetworkContractTest {

    @Before
    fun setUp() {
        TransmissionClient.clearCache()
        QBittorrentClient.clearCache()
    }

    @After
    fun tearDown() {
        TransmissionClient.clearCache()
        QBittorrentClient.clearCache()
    }

    private fun transmissionService(server: FakeHttpServer): TransmissionService =
        TransmissionClient.getService(server.baseUrl + "transmission/rpc", "user", "pass")

    @Test
    fun transmissionRetriesOnceWithServerSessionIdAfter409() {
        val server = FakeHttpServer {
            if (serverRef!!.requestCount == 1) {
                FakeResponse(409, mapOf("X-Transmission-Session-Id" to "sess-42"), "")
            } else {
                FakeResponse(200, emptyMap(), """{"result":"success","arguments":{"torrents":[]}}""")
            }
        }
        serverRef = server
        server.start()

        val response = transmissionService(server)
            .rpc("transmission/rpc", null, RpcRequest("session-get"))
            .execute()

        assertEquals(200, response.code())
        assertEquals("success", response.body()?.result)
        assertEquals("409 后必须自动重试一次", 2, server.requestCount)
        assertNull("首次请求不应带会话头", server.recorded[0].header("X-Transmission-Session-Id"))
        assertEquals("sess-42", server.recorded[1].header("X-Transmission-Session-Id"))
        assertTrue(server.recorded[1].header("Authorization")?.startsWith("Basic ") == true)
        assertEquals("POST", server.recorded[1].method)
        server.close()
    }

    @Test
    fun transmissionDoesNotRetryOn401() {
        val server = FakeHttpServer { FakeResponse(401, emptyMap(), "") }.start()

        val response = transmissionService(server)
            .rpc("transmission/rpc", null, RpcRequest("session-get"))
            .execute()

        assertEquals(401, response.code())
        assertEquals("认证失败不应被重试放大", 1, server.requestCount)
        server.close()
    }

    @Test
    fun qbittorrentMainDataSnapshotParsesIncrementalFields() {
        val json = """
            {"rid":7,"full_update":false,
             "torrents":{"abc":{"name":"Demo","progress":0.5,"dlspeed":1024}},
             "torrents_removed":["old"],
             "server_state":{"dl_info_speed":11,"up_info_speed":22,"free_space_on_disk":333}}
        """.trimIndent()
        val server = FakeHttpServer { FakeResponse(200, emptyMap(), json) }.start()

        val data = QBittorrentClient.getService(server.baseUrl)
            .getMainDataSnapshot(6)
            .execute()
            .body()

        assertNotNull(data)
        assertEquals(7, data!!.rid)
        assertEquals(1, data.torrents!!.size)
        assertEquals(0.5, data.torrents!!["abc"]!!.get("progress").asDouble, 0.0001)
        assertEquals(listOf("old"), data.torrents_removed)
        assertEquals(11L, data.server_state!!.dl_info_speed)
        assertEquals(22L, data.server_state!!.up_info_speed)
        assertEquals(333L, data.server_state!!.free_space_on_disk)

        val request = server.recorded.first()
        assertTrue("rid 必须随请求带上，否则退化成全量", request.path.contains("rid=6"))
        assertEquals(server.baseUrl, request.header("Referer"))
        assertEquals(server.baseUrl.removeSuffix("/"), request.header("Origin"))
        server.close()
    }

    @Test
    fun qbittorrentLoginIsCachedAndReauthenticatesAfterSessionLoss() {
        var mode = "ok"
        val server = FakeHttpServer { req ->
            when {
                req.path.endsWith("/auth/login") -> FakeResponse(
                    200,
                    emptyMap(),
                    if (mode == "fail") "Fails." else "Ok.",
                    contentType = "text/plain",
                )
                mode == "expired" -> FakeResponse(401, emptyMap(), "Forbidden")
                else -> FakeResponse(200, emptyMap(), "[]")
            }
        }.start()

        val origin = server.baseUrl
        QbitAuthenticatedRequest.invalidate(origin)
        val service = QBittorrentClient.getService(origin)

        assertTrue("首次认证应登录", authenticate(service, "u", "p"))
        assertEquals(1, server.requestCount)

        assertTrue("会话 TTL 内不应重复登录", authenticate(service, "u", "p"))
        assertEquals("重复登录会浪费往返并触发服务端风控", 1, server.requestCount)

        mode = "expired"
        assertEquals(401, service.getTorrentsInfo().execute().code())
        assertEquals(2, server.requestCount)

        mode = "ok"
        assertTrue("会话失效后必须重新登录", authenticate(service, "u", "p"))
        assertEquals(3, server.requestCount)

        QbitAuthenticatedRequest.invalidate(origin)
        mode = "fail"
        assertTrue("登录返回 Fails. 必须判失败", !authenticate(service, "u", "p"))
        server.close()
    }

    @Test
    fun cancelledCallFailsWithoutTouchingNetwork() {
        val server = FakeHttpServer { FakeResponse(200, emptyMap(), "[]") }.start()
        val call = QBittorrentClient.getService(server.baseUrl).getTorrentsInfo()
        call.cancel()

        try {
            call.execute()
            fail("已取消的请求必须抛 IOException")
        } catch (_: IOException) {
            // 预期路径
        }
        assertEquals("取消后不应再发出请求", 0, server.requestCount)
        server.close()
    }

    @Test
    fun unreachableServerFailsWithIoException() {
        val port = ServerSocket(0).use { it.localPort }
        val service = QBittorrentClient.getService("http://127.0.0.1:$port/")

        try {
            service.getTorrentsInfo().execute()
            fail("端口未监听时必须抛 IOException")
        } catch (_: IOException) {
            // 预期路径：上层据此提示"连接失败"而不是崩溃
        }
    }

    @Test
    fun transmissionConnectFailureSurfacesAsIoException() {
        val port = ServerSocket(0).use { it.localPort }

        try {
            TransmissionClient.getService("http://127.0.0.1:$port/transmission/rpc", "u", "p")
                .rpc("transmission/rpc", null, RpcRequest("session-get"))
                .execute()
            fail("端口未监听时必须抛 IOException")
        } catch (_: IOException) {
            // 预期路径
        }
    }

    // 处理器里要读请求计数，用字段中转，避免 lambda 捕获未初始化变量。
    private var serverRef: FakeHttpServer? = null

    private fun authenticate(service: QBittorrentApiService, user: String, pass: String): Boolean {
        val latch = CountDownLatch(1)
        var success = false
        QbitAuthenticatedRequest.authenticate(
            service, user, pass,
            {
                success = true
                latch.countDown()
            },
            { latch.countDown() },
        )
        assertTrue("认证回调超时", latch.await(10, TimeUnit.SECONDS))
        return success
    }
}
