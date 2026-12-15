package com.kuangru52.transsync

import com.google.gson.Gson
import com.google.gson.JsonObject
import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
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

    /** 每个服务端的种子镜像：hash -> 合并后的完整 JSON。增量同步只补变化字段，靠它还原完整对象。 */
    private val qbMirrors = ConcurrentHashMap<String, ConcurrentHashMap<String, JsonObject>>()
    private val qbRidCache = ConcurrentHashMap<String, Int>()
    private val qbMainDataUnsupported = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val gson = Gson()

    /** 离开服务器或切换账号时清掉镜像，避免把旧服务器的种子继续叠加进来。 */
    fun clearListCache() {
        qbMirrors.clear()
        qbRidCache.clear()
        qbMainDataUnsupported.clear()
    }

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
        val origin = rpcUrl.trimEnd('/')
        QbitAuthenticatedRequest.authenticate(
            service,
            username,
            password,
            onAuthenticated = {
                if (handle.isCancelled()) return@authenticate
                if (qbMainDataUnsupported.contains(origin)) {
                    fetchQbittorrentFull(service, origin, handle, callback)
                    return@authenticate
                }
                val rid = qbRidCache[origin] ?: 0
                val call = service.getMainDataSnapshot(rid)
                handle.attach(call)
                if (handle.isCancelled()) return@authenticate
                call.enqueue(object : RetrofitCallback<QbitMainData> {
                    override fun onResponse(call: Call<QbitMainData>, response: Response<QbitMainData>) {
                        if (handle.isCancelled()) return
                        val body = response.body()
                        if (!response.isSuccessful || body == null) {
                            // 老版本 qBittorrent 可能没有 sync/maindata，记住后走全量接口，不每轮重试一次。
                            if (response.code() == 404) qbMainDataUnsupported.add(origin)
                            fetchQbittorrentFull(service, origin, handle, callback)
                            return
                        }
                        qbRidCache[origin] = body.rid
                        // 首次（rid=0）服务端会给全量；之后只给变化字段，必须叠加到本地镜像上。
                        if ((rid == 0) && (body.torrents == null)) {
                            fetchQbittorrentFull(service, origin, handle, callback)
                            return
                        }
                        val mirror = qbMirrorOf(origin)
                        body.torrents_removed?.forEach { mirror.remove(it.lowercase(Locale.ROOT)) }
                        body.torrents?.forEach { (hash, patch) ->
                            val key = hash.lowercase(Locale.ROOT)
                            val merged = mirror.getOrPut(key) { JsonObject() }
                            patch.entrySet().forEach { (name, value) -> merged.add(name, value) }
                        }
                        callback.onSuccess(TorrentListResult(qbMirrorToTorrents(origin)))
                        body.server_state?.let {
                            callback.onTransferSpeeds(
                                TransferSpeeds(it.dl_info_speed.toDouble(), it.up_info_speed.toDouble()),
                            )
                        }
                    }

                    override fun onFailure(call: Call<QbitMainData>, t: Throwable) {
                        if (handle.isCancelled() || call.isCanceled) return
                        fetchQbittorrentFull(service, origin, handle, callback)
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

    /**
     * 全量列表，仅作为增量同步不可用时的兜底（老版本 qBittorrent 或 sync/maindata 解析失败）。
     */
    private fun fetchQbittorrentFull(
        service: QBittorrentApiService,
        origin: String,
        handle: RequestHandle,
        callback: Callback,
    ) {
        val listCall = service.getTorrentsInfo("all")
        handle.attach(listCall)
        if (handle.isCancelled()) return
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
                val infos = response.body().orEmpty()
                // 兜底路径同样把结果写进镜像，之后若增量恢复可用可以直接续上 rid。
                val mirror = qbMirrorOf(origin)
                mirror.clear()
                infos.forEach { info ->
                    if (info.hash.isNotEmpty()) {
                        mirror[info.hash.lowercase(Locale.ROOT)] = gson.toJsonTree(info).asJsonObject
                    }
                }
                callback.onSuccess(TorrentListResult(infos.map { QbitMapper.mapToTorrent(it) }))
                // 列表与速度统计分离：速度接口较慢或失败时，不阻塞种子列表展示。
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
    }

    private fun qbMirrorOf(origin: String): ConcurrentHashMap<String, JsonObject> =
        qbMirrors.getOrPut(origin) { ConcurrentHashMap() }

    private fun qbMirrorToTorrents(origin: String): List<Torrent> =
        qbMirrorOf(origin).values.mapNotNull { snapshot ->
            runCatching { gson.fromJson(snapshot, QbitTorrentInfo::class.java) }.getOrNull()
        }.filter { it.hash.isNotEmpty() }.map { QbitMapper.mapToTorrent(it) }

    private fun fetchTransmission(
        rpcUrl: String,
        username: String,
        password: String,
        handle: RequestHandle,
        callback: Callback,
    ) {
        // 列表轮询只取渲染需要的字段。trackers 仅用于取站点名，trackerStats / files / peers
        // 只在详情页按需拉（见 TorrentDetailRepository），2500+ 种子时这一项能省掉近一半流量。
        val fields = listOf(
            "id", "name", "status", "percentDone", "rateDownload", "rateUpload",
            "totalSize", "sizeWhenDone", "leftUntilDone", "error", "errorString",
            "addedDate", "doneDate", "activityDate", "secondsSeeding",
            "downloadedEver", "uploadedEver", "uploadRatio", "recheckProgress",
            "eta", "downloadDir", "trackers", "labels",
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
