package com.kuangru52.transsync

import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 种子列表数据仓库。
 * 负责选择客户端、处理 qBittorrent 登录，并将两种下载器的响应统一为 Torrent 列表。
 * UI/ViewModel 不需要了解具体 API 响应结构。
 */
class TorrentRepository {

    data class TransferSpeeds(
        val downloadBytesPerSecond: Double,
        val uploadBytesPerSecond: Double,
    )

    data class TorrentListResult(val torrents: List<Torrent>)

    interface Callback {
        fun onSuccess(result: TorrentListResult)
        fun onTransferSpeeds(speeds: TransferSpeeds) {}
        fun onError(message: String)
    }

    /** 可取消句柄同时覆盖登录请求之后才创建的列表请求，避免迟到认证回调继续污染 UI。 */
    class RequestHandle {
        private val cancelled = AtomicBoolean(false)
        private val calls = java.util.concurrent.CopyOnWriteArrayList<Call<*>>()

        fun attach(call: Call<*>) {
            if (cancelled.get()) {
                call.cancel()
            } else {
                calls.add(call)
                if (cancelled.get() && calls.remove(call)) call.cancel()
            }
        }

        fun isCancelled(): Boolean = cancelled.get()

        fun cancel() {
            if (cancelled.compareAndSet(false, true)) {
                calls.forEach { it.cancel() }
                calls.clear()
            }
        }
    }

    fun fetchTorrents(
        server: ServerConfig,
        username: String,
        password: String,
        callback: Callback,
    ): RequestHandle {
        val handle = RequestHandle()
        if (server.rpcUrl.isBlank()) {
            callback.onError("服务器地址为空")
            return handle
        }

        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            fetchQbittorrent(server.rpcUrl, username, password, handle, callback)
        } else {
            fetchTransmission(server.rpcUrl, username, password, handle, callback)
        }
        return handle
    }

    private fun fetchQbittorrent(
        rpcUrl: String,
        username: String,
        password: String,
        handle: RequestHandle,
        callback: Callback,
    ) {
        val service = QBittorrentClient.getService(rpcUrl)
        QbitAuthenticatedRequest.authenticate(
            service,
            username,
            password,
            onAuthenticated = {
                if (handle.isCancelled()) return@authenticate
                val listCall = service.getTorrentsInfo("all")
                handle.attach(listCall)
                if (handle.isCancelled()) return@authenticate
                listCall.enqueue(object : RetrofitCallback<List<QbitTorrentInfo>> {
                    override fun onResponse(
                        call: Call<List<QbitTorrentInfo>>,
                        response: Response<List<QbitTorrentInfo>>,
                    ) {
                        if (handle.isCancelled()) return
                        if (!response.isSuccessful) {
                            callback.onError("qBittorrent 列表请求失败（HTTP ${response.code()}）")
                            return
                        }
                        val torrents = response.body().orEmpty().map { QbitMapper.mapToTorrent(it) }
                        // 列表与速度统计分离：速度接口较慢或失败时，不阻塞种子列表展示。
                        callback.onSuccess(TorrentListResult(torrents))
                        val speedCall = service.getTransferInfo()
                        handle.attach(speedCall)
                        speedCall.enqueue(object : RetrofitCallback<QbitTransferInfo> {
                            override fun onResponse(call: Call<QbitTransferInfo>, speedResponse: Response<QbitTransferInfo>) {
                                if (handle.isCancelled() || !speedResponse.isSuccessful) return
                                speedResponse.body()?.let {
                                    callback.onTransferSpeeds(TransferSpeeds(it.dl_info_speed.toDouble(), it.up_info_speed.toDouble()))
                                }
                            }

                            override fun onFailure(call: Call<QbitTransferInfo>, t: Throwable) {
                                // 速度统计是附属信息，失败不影响种子列表。
                            }
                        })
                    }

                    override fun onFailure(call: Call<List<QbitTorrentInfo>>, t: Throwable) {
                        if (!handle.isCancelled() && !call.isCanceled) {
                            callback.onError("qBittorrent 连接失败：${t.message ?: "未知错误"}")
                        }
                    }
                })
            },
            onFailure = { error ->
                if (!handle.isCancelled()) {
                    callback.onError("qBittorrent 登录失败：${error.message ?: "请检查账号密码"}")
                }
            },
        )
    }

    private fun fetchTransmission(
        rpcUrl: String,
        username: String,
        password: String,
        handle: RequestHandle,
        callback: Callback,
    ) {
        val fields = listOf(
            "id", "name", "status", "percentDone", "rateDownload", "rateUpload",
            "totalSize", "sizeWhenDone", "leftUntilDone", "error", "errorString",
            "addedDate", "doneDate", "activityDate", "secondsSeeding",
            "downloadedEver", "uploadedEver", "uploadRatio", "recheckProgress",
            "eta", "downloadDir", "trackers", "trackerStats", "labels",
        )
        val service = TransmissionClient.getService(rpcUrl, username, password)
        val call = service.getTorrents(
            rpcUrl,
            null,
            RpcRequest("torrent-get", mapOf("fields" to fields)),
        )
        handle.attach(call)
        call.enqueue(object : RetrofitCallback<RpcResponse<TorrentListArguments>> {
            override fun onResponse(
                call: Call<RpcResponse<TorrentListArguments>>,
                response: Response<RpcResponse<TorrentListArguments>>,
            ) {
                if (handle.isCancelled()) return
                if (!response.isSuccessful) {
                    callback.onError("Transmission 列表请求失败（HTTP ${response.code()}）")
                    return
                }
                val body = response.body()
                if (body == null) {
                    callback.onError("Transmission 返回了空数据")
                    return
                }
                callback.onSuccess(TorrentListResult(body.arguments.torrents))
            }

            override fun onFailure(call: Call<RpcResponse<TorrentListArguments>>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) {
                    callback.onError("Transmission 连接失败：${t.message ?: "未知错误"}")
                }
            }
        })
    }
}
