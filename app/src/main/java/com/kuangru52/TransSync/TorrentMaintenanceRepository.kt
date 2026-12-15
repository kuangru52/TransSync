package com.kuangru52.transsync

import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response

/**
 * 统一处理重命名、删除、保存位置、H&R 和 Tracker 编辑。
 * qBittorrent 操作必须使用真实 Hash；映射不完整时失败关闭，绝不发送空 hashes（代表 all）。
 */
class TorrentMaintenanceRepository {
    interface Callback {
        fun onComplete(success: Boolean, error: AppError? = null)
    }

    fun rename(server: ServerConfig, username: String, password: String, torrentId: Int,
               torrentHash: String, currentName: String, newName: String, callback: Callback): TorrentRepository.RequestHandle {
        if (newName.isBlank()) return invalid(callback, AppError(R.string.err_rename_name_empty))
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            if (torrentHash.isBlank()) return invalid(callback, AppError(R.string.err_qb_hash_missing_rename))
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.renameTorrent(torrentHash, newName) }, callback)
        }
        return transmission(server, username, password, "torrent-rename-path",
            mapOf("ids" to listOf(torrentId), "path" to currentName, "name" to newName), callback)
    }

    fun delete(server: ServerConfig, username: String, password: String, ids: List<Int>, hashes: List<String>,
               deleteData: Boolean, callback: Callback): TorrentRepository.RequestHandle {
        if (ids.isEmpty()) return invalid(callback, AppError(R.string.err_no_torrents_selected))
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val safeHashes = TorrentMaintenanceRules.validateHashes(ids.size, hashes) ?: return invalid(callback, AppError(R.string.err_hash_incomplete_delete))
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.deleteTorrents(safeHashes.joinToString("|"), deleteData) }, callback)
        }
        return transmission(server, username, password, "torrent-remove",
            mapOf("ids" to ids.distinct(), "delete-local-data" to deleteData), callback)
    }

    fun setLocation(server: ServerConfig, username: String, password: String, ids: List<Int>, hashes: List<String>,
                    location: String, moveData: Boolean, callback: Callback): TorrentRepository.RequestHandle {
        if (ids.isEmpty() || location.isBlank()) return invalid(callback, AppError(R.string.err_ids_or_path_empty))
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val safeHashes = TorrentMaintenanceRules.validateHashes(ids.size, hashes) ?: return invalid(callback, AppError(R.string.err_hash_incomplete_location))
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.setLocation(safeHashes.joinToString("|"), location) }, callback)
        }
        return transmission(server, username, password, "torrent-set-location",
            mapOf("ids" to ids.distinct(), "location" to location, "move" to moveData), callback)
    }

    fun setHr(server: ServerConfig, username: String, password: String, ids: List<Int>, hashes: List<String>,
              days: Double, callback: Callback): TorrentRepository.RequestHandle {
        if (ids.isEmpty() || days < 0 || !days.isFinite()) return invalid(callback, AppError(R.string.err_hr_days_invalid))
        val hours = days * 24.0
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val safeHashes = TorrentMaintenanceRules.validateHashes(ids.size, hashes) ?: return invalid(callback, AppError(R.string.err_hash_incomplete_hr))
            if (hours <= 0) {
                callback.onComplete(true)
                return TorrentRepository.RequestHandle()
            }
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.addTags(safeHashes.joinToString("|"), "HR:$hours") }, callback)
        }
        val labels = if (hours > 0) listOf("HR:$hours") else emptyList<String>()
        return transmission(server, username, password, "torrent-set", mapOf("ids" to ids.distinct(), "labels" to labels), callback)
    }

    fun editTrackers(server: ServerConfig, username: String, password: String, torrent: Torrent,
                     oldTrackers: List<Tracker>, newUrlsInput: List<String>, callback: Callback): TorrentRepository.RequestHandle {
        val (addUrls, removeUrls) = TorrentMaintenanceRules.diffTrackerUrls(oldTrackers.map { it.announce }, newUrlsInput)
        if (addUrls.isEmpty() && removeUrls.isEmpty()) {
            callback.onComplete(true)
            return TorrentRepository.RequestHandle()
        }
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            if (torrent.hash.isBlank()) return invalid(callback, AppError(R.string.err_qb_hash_missing_tracker))
            val api = QBittorrentClient.getService(server.rpcUrl)
            val handle = TorrentRepository.RequestHandle()
            QbitAuthenticatedRequest.authenticate(api, username, password, onAuthenticated = {
                if (handle.isCancelled()) return@authenticate
                fun addTrackers() {
                    if (addUrls.isEmpty()) { if (!handle.isCancelled()) callback.onComplete(true); return }
                    val call = api.addTrackers(torrent.hash, addUrls.joinToString("\n"))
                    handle.attach(call)
                    if (handle.isCancelled()) return
                    call.enqueue(object : RetrofitCallback<String> {
                        override fun onResponse(call: Call<String>, response: Response<String>) {
                            if (!handle.isCancelled()) callback.onComplete(response.isSuccessful,
                                if (response.isSuccessful) null else AppError(R.string.err_tracker_add_http, response.code().toString()))
                        }
                        override fun onFailure(call: Call<String>, t: Throwable) {
                            if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_tracker_add_failed, t.message))
                        }
                    })
                }
                fun removeTrackers() {
                    if (removeUrls.isEmpty()) { addTrackers(); return }
                    val call = api.removeTrackers(torrent.hash, removeUrls.joinToString("\n"))
                    handle.attach(call)
                    if (handle.isCancelled()) return
                    call.enqueue(object : RetrofitCallback<String> {
                        override fun onResponse(call: Call<String>, response: Response<String>) {
                            if (!handle.isCancelled()) {
                                if (response.isSuccessful) addTrackers()
                                else callback.onComplete(false, AppError(R.string.err_tracker_remove_http, response.code().toString()))
                            }
                        }
                        override fun onFailure(call: Call<String>, t: Throwable) {
                            if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_tracker_remove_failed, t.message))
                        }
                    })
                }
                removeTrackers()
            }, onFailure = { if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_qb_login_failed, it.message)) })
            return handle
        }

        val addIds = addUrls
        val removeIds = oldTrackers.filter { it.announce.trim() in removeUrls }.map { it.id }
        val args = mutableMapOf<String, Any>("ids" to listOf(torrent.id))
        if (addIds.isNotEmpty()) args["trackerAdd"] = addIds
        if (removeIds.isNotEmpty()) args["trackerRemove"] = removeIds
        return transmission(server, username, password, "torrent-set", args, callback)
    }

    private fun qbit(api: QBittorrentApiService, user: String, pass: String,
                     factory: () -> Call<String>, callback: Callback): TorrentRepository.RequestHandle {
        val handle = TorrentRepository.RequestHandle()
        QbitAuthenticatedRequest.authenticate(api, user, pass, onAuthenticated = {
            if (handle.isCancelled()) return@authenticate
            val call = factory()
            handle.attach(call)
            if (handle.isCancelled()) return@authenticate
            call.enqueue(object : RetrofitCallback<String> {
                override fun onResponse(call: Call<String>, response: Response<String>) {
                    if (!handle.isCancelled()) callback.onComplete(response.isSuccessful,
                        if (response.isSuccessful) null else AppError(R.string.err_qb_action_http, response.code().toString()))
                }
                override fun onFailure(call: Call<String>, t: Throwable) {
                    if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_qb_action_failed, t.message))
                }
            })
        }, onFailure = { if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_qb_login_failed, it.message)) })
        return handle
    }

    private fun transmission(server: ServerConfig, user: String, pass: String, method: String,
                             args: Map<String, Any>, callback: Callback): TorrentRepository.RequestHandle {
        val handle = TorrentRepository.RequestHandle()
        val service = TransmissionClient.getService(server.rpcUrl, user, pass)
        val call = service.rpc(server.rpcUrl, null, RpcRequest(method, args))
        handle.attach(call)
        call.enqueue(object : RetrofitCallback<RpcResponse<Map<String, Any>>> {
            override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                if (handle.isCancelled()) return
                val ok = response.isSuccessful && response.body()?.result == "success"
                callback.onComplete(ok, if (ok) null else AppError(R.string.err_tr_action_failed, response.body()?.result ?: "HTTP ${response.code()}"))
            }
            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_tr_action_failed, t.message))
            }
        })
        return handle
    }


    private fun invalid(callback: Callback, error: AppError): TorrentRepository.RequestHandle {
        callback.onComplete(false, error)
        return TorrentRepository.RequestHandle()
    }
}
