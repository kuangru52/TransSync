package com.kuangru52.transsync

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * 极简假 HTTP 服务（测试专用）。
 *
 * 不引 MockWebServer：它的坐标不在本地 Gradle 离线缓存里，clone 下来离线跑测试会直接失败。
 * 这里只用 JDK 的 ServerSocket 实现够用的 HTTP/1.1 子集：读请求行 + 头 + 可选 body，
 * 交给 handler 决定响应，用来验证客户端真实发出的报文（认证头、会话头、Referer 等）。
 */
class FakeHttpServer(
    private val handler: (RecordedRequest) -> FakeResponse,
) : Closeable {

    private val serverSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val requests = Collections.synchronizedList(mutableListOf<RecordedRequest>())
    private var worker: Thread? = null

    val port: Int get() = serverSocket.localPort
    val baseUrl: String get() = "http://127.0.0.1:$port/"
    val recorded: List<RecordedRequest> get() = synchronized(requests) { requests.toList() }
    val requestCount: Int get() = synchronized(requests) { requests.size }

    fun start(): FakeHttpServer {
        worker = thread(isDaemon = true, name = "fake-http-$port") {
            while (!serverSocket.isClosed) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Exception) {
                    return@thread
                }
                thread(isDaemon = true) { serve(socket) }
            }
        }
        return this
    }

    private fun serve(socket: Socket) {
        try {
            socket.soTimeout = 5_000
            val input = socket.getInputStream()
            val request = readRequest(input) ?: return
            synchronized(requests) { requests.add(request) }
            val response = handler(request)
            writeResponse(socket.getOutputStream(), response)
        } catch (_: Exception) {
            // 客户端取消 / 断开在契约测试里是正常路径，不往外抛。
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readRequest(input: InputStream): RecordedRequest? {
        val head = readHead(input) ?: return null
        val lines = head.split("\r\n").filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        val parts = lines.first().split(" ")
        val method = parts.getOrElse(0) { "" }
        val path = parts.getOrElse(1) { "" }
        val headers = ConcurrentHashMap<String, String>()
        lines.drop(1).forEach { line ->
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase(Locale.US)] = line.substring(idx + 1).trim()
            }
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (length > 0) readExactly(input, length) else ""
        return RecordedRequest(method, path, headers, body)
    }

    private fun readHead(input: InputStream): String? {
        val buffer = StringBuilder()
        var last4 = 0
        while (true) {
            val b = input.read()
            if (b == -1) return if (buffer.isEmpty()) null else buffer.toString()
            buffer.append(b.toChar())
            last4 = (last4 shl 8) or b
            if (last4 == 0x0D0A0D0A) return buffer.toString()
        }
    }

    private fun readExactly(input: InputStream, length: Int): String {
        val bytes = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = input.read(bytes, read, length - read)
            if (n <= 0) break
            read += n
        }
        return String(bytes, 0, read, Charsets.UTF_8)
    }

    private fun writeResponse(output: OutputStream, response: FakeResponse) {
        val bodyBytes = response.body.toByteArray(Charsets.UTF_8)
        val head = StringBuilder()
        head.append("HTTP/1.1 ${response.code} ${response.reason}\r\n")
        response.headers.forEach { (k, v) -> head.append("$k: $v\r\n") }
        head.append("Content-Type: ${response.contentType}\r\n")
        head.append("Content-Length: ${bodyBytes.size}\r\n")
        head.append("Connection: close\r\n\r\n")
        output.write(head.toString().toByteArray(Charsets.UTF_8))
        output.write(bodyBytes)
        output.flush()
    }

    override fun close() {
        runCatching { serverSocket.close() }
        worker?.interrupt()
    }

    /** 一个已读到的请求（头名统一小写）。 */
    data class RecordedRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
    ) {
        fun header(name: String): String? = headers[name.lowercase(Locale.US)]
    }

    data class FakeResponse(
        val code: Int,
        val headers: Map<String, String> = emptyMap(),
        val body: String = "",
        val contentType: String = "application/json",
    ) {
        val reason: String
            get() = when (code) {
                200 -> "OK"
                401 -> "Unauthorized"
                403 -> "Forbidden"
                404 -> "Not Found"
                409 -> "Conflict"
                500 -> "Internal Server Error"
                else -> "Status"
            }
    }
}
