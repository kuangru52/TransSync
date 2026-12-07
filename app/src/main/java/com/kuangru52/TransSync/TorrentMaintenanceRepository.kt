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
        fun onComplete(success: Boolean, message: String? = null)
    }

    fun rename(server: ServerConfig, username: String, password: String, torrentId: Int,
               torrentHash: String, currentName: String, newName: String, callback: Callback): TorrentRepository.RequestHandle {
        if (newName.isBlank()) return invalid(callback, "种子名称不能为空")
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            if (torrentHash.isBlank()) return invalid(callback, "缺少 qBittorrent 种子 Hash，已取消重命名")
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.renameTorrent(torrentHash, newName) }, callback)
        }
        return transmission(server, username, password, "torrent-rename-path",
            mapOf("ids" to listOf(torrentId), "path" to currentName, "name" to newName), callback)
    }

    fun delete(server: ServerConfig, username: String, password: String, ids: List<Int>, hashes: List<String>,
               deleteData: Boolean, callback: Callback): TorrentRepository.RequestHandle {
        if (ids.isEmpty()) return invalid(callback, "没有选择种子")
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val safeHashes = TorrentMaintenanceRules.validateHashes(ids.size, hashes) ?: return invalid(callback, "种子 Hash 不完整或存在重复，已取消删除")
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.deleteTorrents(safeHashes.joinToString("|"), deleteData) }, callback)
        }
        return transmission(server, username, password, "torrent-remove",
            mapOf("ids" to ids.distinct(), "delete-local-data" to deleteData), callback)
    }

    fun setLocation(server: ServerConfig, username: String, password: String, ids: List<Int>, hashes: List<String>,
                    location: String, moveData: Boolean, callback: Callback): TorrentRepository.RequestHandle {
        if (ids.isEmpty() || location.isBlank()) return invalid(callback, "种子列表或保存路径为空")
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val safeHashes = TorrentMaintenanceRules.validateHashes(ids.size, hashes) ?: return invalid(callback, "种子 Hash 不完整或存在重复，已取消修改保存位置")
            val api = QBittorrentClient.getService(server.rpcUrl)
            return qbit(api, username, password, { api.setLocation(safeHashes.joinToString("|"), location) }, callback)
        }
        return transmission(server, username, password, "torrent-set-location",
            mapOf("ids" to ids.distinct(), "location" to location, "move" to moveData), callback)
    }

    fun setHr(server: ServerConfig, username: String, password: String, ids: List<Int>, hashes: List<String>,
              days: Double, callback: Callback): TorrentRepository.RequestHandle {
        if (ids.isEmpty() || days < 0 || !days.isFinite()) return invalid(callback, "H&R 天数或种子列表无效")
        val hours = days * 24.0
        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val safeHashes = TorrentMaintenanceRules.validateHashes(ids.size, hashes) ?: return invalid(callback, "种子 Hash 不完整或存在重复，已取消设置 H&R")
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
            if (torrent.hash.isBlank()) return invalid(callback, "缺少 qBittorrent 种子 Hash，已取消 Tracker 修改")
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
                                if (response.isSuccessful) null else "Tracker 添加失败（HTTP ${response.code()}），此前删除的 Tracker 不会自动恢复")
                        }
                        override fun onFailure(call: Call<String>, t: Throwable) {
                            if (!handle.isCancelled()) callback.onComplete(false, "Tracker 添加失败：${t.message ?: "网络错误"}；此前删除的 Tracker 不会自动恢复")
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
                                else callback.onComplete(false, "Tracker 删除失败（HTTP ${response.code()}），未继续添加")
                            }
                        }
                        override fun onFailure(call: Call<String>, t: Throwable) {
                            if (!handle.isCancelled()) callback.onComplete(false, "Tracker 删除失败：${t.message ?: "网络错误"}")
                        }
                    })
                }
                removeTrackers()
            }, onFailure = { if (!handle.isCancelled()) callback.onComplete(false, "qBittorrent 登录失败：${it.message ?: "认证失败"}") })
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
                        if (response.isSuccessful) null else "qBittorrent 操作失败（HTTP ${response.code()}）")
                }
                override fun onFailure(call: Call<String>, t: Throwable) {
                    if (!handle.isCancelled()) callback.onComplete(false, "qBittorrent 操作失败：${t.message ?: "网络错误"}")
                }
            })
        }, onFailure = { if (!handle.isCancelled()) callback.onComplete(false, "qBittorrent 登录失败：${it.message ?: "认证失败"}") })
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
                callback.onComplete(ok, if (ok) null else "Transmission 操作失败：${response.body()?.result ?: "HTTP ${response.code()}"}")
            }
            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                if (!handle.isCancelled()) callback.onComplete(false, "Transmission 操作失败：${t.message ?: "网络错误"}")
            }
        })
        return handle
    }


    private fun invalid(callback: Callback, message: String): TorrentRepository.RequestHandle {
        callback.onComplete(false, message)
        return TorrentRepository.RequestHandle()
    }
}
