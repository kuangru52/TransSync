package com.kuangru52.transsync

import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response

/** Transmission 目标目录剩余空间查询。 */
class DiskSpaceRepository {
    interface Callback {
        fun onResult(sizeBytes: Long?)
    }

    fun fetch(server: ServerConfig, username: String, password: String, path: String, callback: Callback): TorrentRepository.RequestHandle {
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
}
