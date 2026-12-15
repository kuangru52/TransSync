package com.kuangru52.transsync

import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response
import java.util.concurrent.atomic.AtomicReference

/**
 * 种子详情数据仓库。
 * 负责按真实 Hash/Transmission ID 读取详情，并独立加载 qBittorrent 的 Peers、Trackers、Files。
 * 任一附属接口失败不会丢弃已经成功取得的基础详情。
 */
class TorrentDetailRepository {

    interface Callback {
        fun onUpdated(torrent: Torrent, peers: List<Peer>?)
        fun onError(error: AppError)
    }

    fun fetch(
        server: ServerConfig?,
        rpcUrl: String,
        username: String,
        password: String,
        torrentId: Int,
        torrentHash: String,
        callback: Callback,
    ): TorrentRepository.RequestHandle {
        val handle = TorrentRepository.RequestHandle()
        if (rpcUrl.isBlank() || torrentId == -1 && torrentHash.isBlank()) {
            callback.onError(AppError(R.string.err_detail_target_invalid))
            return handle
        }

        if (server?.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            fetchQbittorrent(rpcUrl, username, password, torrentId, torrentHash, handle, callback)
        } else {
            fetchTransmission(rpcUrl, username, password, torrentId, handle, callback)
        }
        return handle
    }

    private fun fetchQbittorrent(
        rpcUrl: String,
        username: String,
        password: String,
        torrentId: Int,
        torrentHash: String,
        handle: TorrentRepository.RequestHandle,
        callback: Callback,
    ) {
        val service = QBittorrentClient.getService(rpcUrl)
        val requestedHash = torrentHash.trim()
        QbitAuthenticatedRequest.authenticate(
            service, username, password,
            onAuthenticated = {
                if (handle.isCancelled()) return@authenticate
                val call = if (requestedHash.isNotEmpty()) {
                    service.getTorrentsInfo("all", requestedHash)
                } else {
                    // 兼容早期 Intent：只在没有真实 Hash 时回退旧 ID 映射。
                    service.getTorrentsInfo("all")
                }
                handle.attach(call)
                if (handle.isCancelled()) return@authenticate
                call.enqueue(object : RetrofitCallback<List<QbitTorrentInfo>> {
                    override fun onResponse(call: Call<List<QbitTorrentInfo>>, response: Response<List<QbitTorrentInfo>>) {
                        if (handle.isCancelled()) return
                        if (!response.isSuccessful) {
                            callback.onError(AppError(R.string.err_qb_detail_http, response.code().toString()))
                            return
                        }
                        val target = response.body().orEmpty().firstOrNull {
                            if (requestedHash.isNotEmpty()) it.hash.equals(requestedHash, ignoreCase = true)
                            else it.hash.lowercase().hashCode() == torrentId
                        }
                        if (target == null) {
                            callback.onError(AppError(R.string.err_qb_hash_not_found))
                            return
                        }
                        val state = AtomicReference(QbitMapper.mapToTorrent(target))
                        callback.onUpdated(state.get(), null)
                        val hash = target.hash

                        fun update(transform: (Torrent) -> Torrent) {
                            if (!handle.isCancelled()) {
                val updated = state.updateAndGet { current -> transform(current) }
                callback.onUpdated(updated, updated.peers)
            }
                        }

                        val peersCall = service.getTorrentPeers(hash)
                        handle.attach(peersCall)
                        peersCall.enqueue(object : RetrofitCallback<QbitPeersResponse> {
                            override fun onResponse(call: Call<QbitPeersResponse>, response: Response<QbitPeersResponse>) {
                                if (handle.isCancelled()) return
                                if (response.isSuccessful) {
                                    val peers = response.body()?.peers.orEmpty().map { (key, info) -> QbitMapper.mapPeer(key, info) }
                                    val updated = state.updateAndGet { it.copy(peers = peers) }
                                    callback.onUpdated(updated, peers)
                                } else callback.onError(AppError(R.string.err_peers_http, response.code().toString()))
                            }
                            override fun onFailure(call: Call<QbitPeersResponse>, t: Throwable) {
                                if (!handle.isCancelled() && !call.isCanceled) callback.onError(AppError(R.string.err_peers_failed, t.message))
                            }
                        })

                        val trackersCall = service.getTorrentTrackers(hash)
                        handle.attach(trackersCall)
                        trackersCall.enqueue(object : RetrofitCallback<List<QbitTrackerItem>> {
                            override fun onResponse(call: Call<List<QbitTrackerItem>>, response: Response<List<QbitTrackerItem>>) {
                                if (handle.isCancelled()) return
                                if (response.isSuccessful) {
                                    val trackers = response.body().orEmpty()
                                    update { it.copy(trackers = trackers.map(QbitMapper::mapTracker), trackerStats = trackers.map(QbitMapper::mapTrackerStat)) }
                                } else callback.onError(AppError(R.string.err_tracker_load_http, response.code().toString()))
                            }
                            override fun onFailure(call: Call<List<QbitTrackerItem>>, t: Throwable) {
                                if (!handle.isCancelled() && !call.isCanceled) callback.onError(AppError(R.string.err_tracker_load_failed, t.message))
                            }
                        })

                        val filesCall = service.getTorrentFiles(hash)
                        handle.attach(filesCall)
                        filesCall.enqueue(object : RetrofitCallback<List<QbitFileInfo>> {
                            override fun onResponse(call: Call<List<QbitFileInfo>>, response: Response<List<QbitFileInfo>>) {
                                if (handle.isCancelled()) return
                                if (response.isSuccessful) update { it.copy(files = response.body().orEmpty().map(QbitMapper::mapFile)) }
                                else callback.onError(AppError(R.string.err_files_http, response.code().toString()))
                            }
                            override fun onFailure(call: Call<List<QbitFileInfo>>, t: Throwable) {
                                if (!handle.isCancelled() && !call.isCanceled) callback.onError(AppError(R.string.err_files_failed, t.message))
                            }
                        })
                    }

                    override fun onFailure(call: Call<List<QbitTorrentInfo>>, t: Throwable) {
                        if (!handle.isCancelled() && !call.isCanceled) callback.onError(AppError(R.string.err_qb_detail_failed, t.message))
                    }
                })
            },
            onFailure = { error -> if (!handle.isCancelled()) callback.onError(AppError(R.string.err_qb_login_failed, error.message)) },
        )
    }

    private fun fetchTransmission(
        rpcUrl: String,
        username: String,
        password: String,
        torrentId: Int,
        handle: TorrentRepository.RequestHandle,
        callback: Callback,
    ) {
        val fields = listOf(
            "id", "name", "totalSize", "percentDone", "rateDownload", "rateUpload",
            "downloadedEver", "uploadedEver", "uploadRatio", "status", "downloadDir", "addedDate",
            "doneDate", "activityDate", "secondsSeeding", "secondsDownloading", "error", "errorString",
            "labels", "files", "fileStats", "trackers", "trackerStats", "peersGettingFromUs",
            "peersSendingToUs", "peers",
        )
        val service = TransmissionClient.getService(rpcUrl, username, password)
        val call = service.getTorrents(rpcUrl, null, RpcRequest("torrent-get", mapOf("fields" to fields, "ids" to listOf(torrentId))))
        handle.attach(call)
        call.enqueue(object : RetrofitCallback<RpcResponse<TorrentListArguments>> {
            override fun onResponse(call: Call<RpcResponse<TorrentListArguments>>, response: Response<RpcResponse<TorrentListArguments>>) {
                if (handle.isCancelled()) return
                if (!response.isSuccessful) {
                    callback.onError(AppError(R.string.err_tr_detail_http, response.code().toString()))
                    return
                }
                val body = response.body()
                if (body == null || body.result != "success") {
                    callback.onError(AppError(R.string.err_tr_detail_invalid))
                    return
                }
                val torrent = body.arguments.torrents.firstOrNull()
                if (torrent == null) callback.onError(AppError(R.string.err_tr_torrent_not_found))
                else callback.onUpdated(torrent, torrent.peers.orEmpty())
            }
            override fun onFailure(call: Call<RpcResponse<TorrentListArguments>>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) callback.onError(AppError(R.string.err_tr_detail_failed, t.message))
            }
        })
    }
}
