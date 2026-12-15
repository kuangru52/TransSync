package com.kuangru52.transsync

import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response
import java.util.concurrent.ConcurrentHashMap

/** 服务器目标目录剩余空间查询（Transmission 按路径查，qBittorrent 取全局可用空间）。 */
class DiskSpaceRepository {
    interface Callback {
        fun onResult(sizeBytes: Long?)
    }

    fun fetch(server: ServerConfig, username: String, password: String, path: String, callback: Callback): TorrentRepository.RequestHandle {
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            return fetchQbittorrent(server, username, password, callback)
        }
        val handle = TorrentRepository.RequestHandle()
        if (server.clientType != ServerConfig.CLIENT_TRANSMISSION || path.isBlank()) {
            callback.onResult(null)
            return handle
        }
        val call = TransmissionClient.getService(server.rpcUrl, username, password)
            .rpc(server.rpcUrl, null, RpcRequest("free-space", mapOf("path" to path)))
        handle.attach(call)
        call.enqueue(object : RetrofitCallback<RpcResponse<Map<String, Any>>> {
            override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                if (handle.isCancelled()) return
                val size = response.body()?.arguments?.get("size-bytes")
                val bytes = when (size) {
                    is Number -> size.toLong()
                    else -> null
                }
                callback.onResult(if (response.isSuccessful) bytes else null)
            }

            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) callback.onResult(null)
            }
        })
        return handle
    }

    /**
     * qBittorrent: 读 sync/maindata 的 server_state.free_space_on_disk。
     * rid 会被记住，后续请求只回增量，开销很小。
     */
    private fun fetchQbittorrent(
        server: ServerConfig,
        username: String,
        password: String,
        callback: Callback,
    ): TorrentRepository.RequestHandle {
        val handle = TorrentRepository.RequestHandle()
        val service = QBittorrentClient.getService(server.rpcUrl)
        QbitAuthenticatedRequest.authenticate(
            service, username, password,
            onAuthenticated = {
                if (!handle.isCancelled()) {
                    val rid = ridCache[server.rpcUrl] ?: 0
                    val call = service.getMainData(rid)
                    handle.attach(call)
                    call.enqueue(object : RetrofitCallback<Map<String, Any>> {
                        override fun onResponse(call: Call<Map<String, Any>>, response: Response<Map<String, Any>>) {
                            if (handle.isCancelled()) return
                            val body = response.body()
                            if (!response.isSuccessful || body == null) {
                                callback.onResult(null)
                                return
                            }
                            (body["rid"] as? Number)?.let { ridCache[server.rpcUrl] = it.toInt() }
                            val state = body["server_state"] as? Map<*, *>
                            val free = state?.get("free_space_on_disk") as? Number
                            callback.onResult(free?.toLong())
                        }

                        override fun onFailure(call: Call<Map<String, Any>>, t: Throwable) {
                            if (!handle.isCancelled() && !call.isCanceled) callback.onResult(null)
                        }
                    })
                }
            },
            onFailure = { callback.onResult(null) },
        )
        return handle
    }

    companion object {
        /** 每个 qBittorrent 服务端上一次同步到的 rid，用于拿增量。 */
        private val ridCache = ConcurrentHashMap<String, Int>()

        fun clearCache() {
            ridCache.clear()
        }
    }
}
