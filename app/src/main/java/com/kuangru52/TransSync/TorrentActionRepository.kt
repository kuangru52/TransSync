package com.kuangru52.transsync

import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response

/** 统一处理 Transmission / qBittorrent 的批量种子操作。 */
class TorrentActionRepository {

    interface Callback {
        fun onComplete(success: Boolean, error: AppError? = null)
    }

    fun performBatchAction(
        server: ServerConfig?,
        rpcUrl: String,
        username: String,
        password: String,
        method: String,
        ids: List<Int>,
        torrentsSnapshot: List<Torrent>,
        callback: Callback,
    ): TorrentRepository.RequestHandle {
        val handle = TorrentRepository.RequestHandle()
        if (rpcUrl.isBlank() || ids.isEmpty()) {
            callback.onComplete(false, AppError(R.string.err_server_or_ids_empty))
            return handle
        }

        if (server?.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val hashes = resolveSelectedHashes(ids, torrentsSnapshot)
            // 绝不能在 Hash 映射失败时退化成 all，否则可能误操作整台服务器的种子。
            if (hashes == null) {
                callback.onComplete(false, AppError(R.string.err_qb_ids_unresolved))
                return handle
            }
            val service = QBittorrentClient.getService(rpcUrl)
            QbitAuthenticatedRequest.authenticate(
                service, username, password,
                onAuthenticated = {
                    if (!handle.isCancelled()) executeQbit(service, method, hashes.joinToString("|"), handle, callback)
                },
                onFailure = { error -> if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_qb_login_failed, error.message)) },
            )
            return handle
        }

        val service = TransmissionClient.getService(rpcUrl, username, password)
        val call = service.rpc(rpcUrl, null, RpcRequest(method, mapOf("ids" to ids.distinct())))
        handle.attach(call)
        call.enqueue(object : RetrofitCallback<RpcResponse<Map<String, Any>>> {
            override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                if (handle.isCancelled()) return
                val success = response.isSuccessful && response.body()?.result == "success"
                callback.onComplete(success, if (success) null else AppError(R.string.err_tr_action_http, response.code().toString()))
            }
            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) callback.onComplete(false, AppError(R.string.err_tr_action_failed, t.message))
            }
        })
        return handle
    }

    companion object {
        /** 精确把列表中的 UI ID 映射回 qBittorrent Hash；存在歧义时拒绝执行。 */
        internal fun resolveSelectedHashes(ids: List<Int>, torrents: List<Torrent>): List<String>? {
            val idSet = ids.toSet()
            if (idSet.isEmpty()) return null
            val selected = idSet.map { id ->
                val matches = torrents.filter { it.id == id }
                if (matches.size != 1) return null
                matches.single()
            }
            val hashes = selected.map { it.hash.trim() }
            if (hashes.any { it.isEmpty() }) return null
            return hashes.distinct().takeIf { it.size == idSet.size }
        }
    }

    private fun executeQbit(
        service: QBittorrentApiService,
        method: String,
        hashes: String,
        handle: TorrentRepository.RequestHandle,
        callback: Callback,
    ) {
        val primary = when (method) {
            "torrent-start", "torrent-start-now" -> service.resumeTorrents(hashes)
            "torrent-stop" -> service.pauseTorrents(hashes)
            "torrent-verify" -> service.recheckTorrents(hashes)
            "torrent-reannounce" -> service.reannounceTorrents(hashes)
            else -> service.resumeTorrents(hashes)
        }
        handle.attach(primary)
        primary.enqueue(object : RetrofitCallback<String> {
            override fun onResponse(call: Call<String>, response: Response<String>) {
                if (handle.isCancelled()) return
                if (response.isSuccessful) {
                    callback.onComplete(true)
                    return
                }
                val fallback = fallbackCall(service, method, hashes)
                if (fallback == null) {
                    callback.onComplete(false, AppError(R.string.err_qb_action_http, response.code().toString()))
                } else executeFallback(fallback, handle, callback)
            }

            override fun onFailure(call: Call<String>, t: Throwable) {
                if (handle.isCancelled() || call.isCanceled) return
                val fallback = fallbackCall(service, method, hashes)
                if (fallback == null) callback.onComplete(false, AppError(R.string.err_qb_action_failed, t.message))
                else executeFallback(fallback, handle, callback)
            }
        })
    }

    private fun fallbackCall(service: QBittorrentApiService, method: String, hashes: String): Call<String>? = when (method) {
        "torrent-start", "torrent-start-now" -> service.startTorrents(hashes)
        "torrent-stop" -> service.stopTorrents(hashes)
        else -> null
    }

    private fun executeFallback(call: Call<String>, handle: TorrentRepository.RequestHandle, callback: Callback) {
        handle.attach(call)
        if (handle.isCancelled()) return
        call.enqueue(object : RetrofitCallback<String> {
            override fun onResponse(call: Call<String>, response: Response<String>) {
                if (!handle.isCancelled()) callback.onComplete(response.isSuccessful, if (response.isSuccessful) null else AppError(R.string.err_qb_alt_action_http, response.code().toString()))
            }
            override fun onFailure(call: Call<String>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) callback.onComplete(false, AppError(R.string.err_qb_alt_action_failed, t.message))
            }
        })
    }
}
