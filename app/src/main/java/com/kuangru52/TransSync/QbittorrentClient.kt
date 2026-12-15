package com.kuangru52.transsync

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.Converter
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.*
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * qBittorrent Web API 客户端单例工厂 (QbittorrentClient.kt)
 *
 * 【作用与功能】：
 * - 构建并管理连接 qBittorrent Web API (v2) 的 Retrofit 服务客户端；
 * - 内置 CookieJar 自动持久化并共享登录 Session Cookie (SID)；
 * - 使用 Android 平台 SSL/TLS 证书验证，拒绝未受信任的服务器证书；
 * - 提供 [ToStringConverterFactory] 兼容 qBittorrent 返回的纯文本响应。
 */
class ToStringConverterFactory : Converter.Factory() {
    override fun responseBodyConverter(
        type: Type,
        annotations: Array<out Annotation>,
        retrofit: Retrofit,
    ): Converter<ResponseBody, *>? {
        if (type == String::class.java) {
            return Converter<ResponseBody, String> { value -> value.string() }
        }
        return null
    }
}

interface QBittorrentApiService {

    @FormUrlEncoded
    @POST("api/v2/auth/login")
    fun login(
        @Field("username") user: String,
        @Field("password") pass: String,
    ): Call<String>

    @GET("api/v2/torrents/info")
    fun getTorrentsInfo(
        @Query("filter") filter: String? = "all",
        @Query("hashes") hashes: String? = null,
    ): Call<List<QbitTorrentInfo>>

    @GET("api/v2/transfer/info")
    fun getTransferInfo(): Call<QbitTransferInfo>

    @GET("api/v2/transfer/speedLimitsMode")
    fun getSpeedLimitsMode(): Call<String>

    /** 服务器默认保存路径，用于给添加弹窗预填一个真实存在的目录。 */
    @GET("api/v2/app/defaultSavePath")
    fun getDefaultSavePath(): Call<String>

    /**
     * 增量主数据同步。qBittorrent 没有按路径查剩余空间的接口，
     * 磁盘可用空间在 server_state.free_space_on_disk 里；
     * 传上次的 rid 时服务端只回变化的部分，避免每次拖全量种子列表。
     */
    @GET("api/v2/sync/maindata")
    fun getMainData(@Query("rid") rid: Int): Call<Map<String, Any>>

    /**
     * 列表用增量同步：一次拿回"变化的种子 + 全局速率"，
     * 比每轮重拉 `torrents/info`（每个种子几十个字段）小一到两个数量级。
     */
    @GET("api/v2/sync/maindata")
    fun getMainDataSnapshot(@Query("rid") rid: Int): Call<QbitMainData>

    @POST("api/v2/transfer/toggleSpeedLimitsMode")
    fun toggleSpeedLimitsMode(): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/pause")
    fun pauseTorrents(
        @Field("hashes") hashes: String
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/stop")
    fun stopTorrents(
        @Field("hashes") hashes: String,
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/resume")
    fun resumeTorrents(
        @Field("hashes") hashes: String
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/start")
    fun startTorrents(
        @Field("hashes") hashes: String
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/delete")
    fun deleteTorrents(
        @Field("hashes") hashes: String,
        @Field("deleteFiles") deleteFiles: Boolean
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/setLocation")
    fun setLocation(
        @Field("hashes") hashes: String,
        @Field("location") location: String
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/rename")
    fun renameTorrent(
        @Field("hash") hash: String,
        @Field("name") name: String
    ): Call<String>

    @POST("api/v2/torrents/add")
    fun addTorrent(
        @Body body: MultipartBody
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/addTags")
    fun addTags(
        @Field("hashes") hashes: String,
        @Field("tags") tags: String
    ): Call<String>

    @Suppress("unused")
    @FormUrlEncoded
    @POST("api/v2/torrents/removeTags")
    fun removeTags(
        @Field("hashes") hashes: String,
        @Field("tags") tags: String,
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/addTrackers")
    fun addTrackers(
        @Field("hash") hash: String,
        @Field("urls") urls: String,
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/removeTrackers")
    fun removeTrackers(
        @Field("hash") hash: String,
        @Field("urls") urls: String,
    ): Call<String>

    @Suppress("unused")
    @FormUrlEncoded
    @POST("api/v2/torrents/editTracker")
    fun editTracker(
        @Field("hash") hash: String,
        @Field("origUrl") origUrl: String,
        @Field("newUrl") newUrl: String,
    ): Call<String>

    @GET("api/v2/torrents/trackers")
    fun getTorrentTrackers(
        @Query("hash") hash: String
    ): Call<List<QbitTrackerItem>>

    @GET("api/v2/sync/torrentPeers")
    fun getTorrentPeers(
        @Query("hash") hash: String
    ): Call<QbitPeersResponse>

    @GET("api/v2/torrents/files")
    fun getTorrentFiles(
        @Query("hash") hash: String
    ): Call<List<QbitFileInfo>>

    @FormUrlEncoded
    @POST("api/v2/torrents/recheck")
    fun recheckTorrents(
        @Field("hashes") hashes: String
    ): Call<String>

    @FormUrlEncoded
    @POST("api/v2/torrents/reannounce")
    fun reannounceTorrents(
        @Field("hashes") hashes: String
    ): Call<String>
}

object QBittorrentClient {

    private val clients = ConcurrentHashMap<String, QBittorrentApiService>()
    private val serviceOrigins = ConcurrentHashMap<QBittorrentApiService, String>()

    fun clearCache() {
        clients.clear()
        serviceOrigins.clear()
    }

    /** 返回服务对应的规范化 origin（含 scheme/host/port 与结尾斜杠），用于隔离登录态。 */
    fun originOf(service: QBittorrentApiService): String = serviceOrigins[service].orEmpty()

    // Cookie 按 origin 隔离，并遵循 OkHttp Cookie 的 domain/path/secure/expiry 匹配规则。
    private class InMemoryCookieJar : CookieJar {
        private val lock = Any()
        private val cookieStore = mutableMapOf<String, MutableList<Cookie>>()

        private fun originKey(url: HttpUrl): String = "${url.scheme}://${url.host}:${url.port}"

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            synchronized(lock) {
                val key = originKey(url)
                val now = System.currentTimeMillis()
                val stored = cookieStore.getOrPut(key) { mutableListOf() }
                stored.removeAll { it.expiresAt <= now }
                cookies.forEach { incoming ->
                    stored.removeAll {
                        it.name == incoming.name && it.domain == incoming.domain && it.path == incoming.path
                    }
                    if (incoming.expiresAt > now) stored.add(incoming)
                }
                if (stored.isEmpty()) cookieStore.remove(key)
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
            val key = originKey(url)
            val stored = cookieStore[key] ?: return@synchronized emptyList()
            val now = System.currentTimeMillis()
            stored.removeAll { it.expiresAt <= now }
            if (stored.isEmpty()) cookieStore.remove(key)
            stored.filter { it.matches(url) }
        }
    }

    fun getService(baseUrl: String): QBittorrentApiService {
        val cleanUrl = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        val service = clients.getOrPut(cleanUrl) {
            // Use platform TLS validation. User-installed CA certificates are trusted by
            // network_security_config.xml; never silently accept arbitrary certificates.
            val okHttpClient = OkHttpClient.Builder()
                .cookieJar(InMemoryCookieJar())
                .addInterceptor { chain ->
                    val request = chain.request()
                    val origin = request.url.newBuilder()
                        .encodedPath("/")
                        .query(null)
                        .fragment(null)
                        .build()
                    val referer = cleanUrl
                    val updated = request.newBuilder()
                        .header("Referer", referer)
                        .header("Origin", origin.toString().removeSuffix("/"))
                        .build()
                    val response = chain.proceed(updated)
                    // 会话失效（SID 过期或被 qB 封禁）时立刻作废登录态，下一次请求会重新登录。
                    if ((response.code == 401) || (response.code == 403)) {
                        QbitAuthenticatedRequest.invalidate(cleanUrl)
                    }
                    response
                }
                .connectTimeout(12, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                .build()

            Retrofit.Builder()
                .baseUrl(cleanUrl)
                .client(okHttpClient)
                .addConverterFactory(ToStringConverterFactory())
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(QBittorrentApiService::class.java)
        }
        serviceOrigins[service] = cleanUrl
        return service
    }
}


/** qBittorrent 请求统一认证入口。认证失败时绝不执行实际操作。 */
object QbitAuthenticatedRequest {
    private val pendingLock = Any()
    private val pendingAuthentications = mutableMapOf<String, MutableList<Pair<() -> Unit, (Throwable) -> Unit>>>()

    /** 已建立的有效会话（按 origin + 账号指纹隔离），避免每次轮询都重新登录。 */
    private data class SessionKey(val origin: String, val user: String, val credentialKey: String)

    private const val SESSION_TTL_MS = 10 * 60 * 1000L
    private val authenticatedUntil = ConcurrentHashMap<SessionKey, Long>()

    /** SID 失效时调用：清掉该 origin 下的所有登录态，下一次请求会重新登录。 */
    fun invalidate(origin: String) {
        authenticatedUntil.keys.removeAll { it.origin == origin }
    }

    fun authenticate(
        service: QBittorrentApiService,
        username: String,
        password: String,
        onAuthenticated: () -> Unit,
        onFailure: (Throwable) -> Unit,
    ) {
        if (username.isBlank() && password.isBlank()) {
            onAuthenticated()
            return
        }

        // 会话仍有效时直接放行：qBittorrent 的 login 是真实请求，5 秒轮询下没有缓存
        // 会变成每分钟几十次登录，既浪费往返也会让服务端日志/风控很难看。
        val sessionKey = SessionKey(
            QBittorrentClient.originOf(service),
            username,
            CredentialKey.of(username, password),
        )
        val validUntil = authenticatedUntil[sessionKey]
        if ((validUntil != null) && (validUntil > System.currentTimeMillis())) {
            onAuthenticated()
            return
        }

        // 同一 Retrofit 服务的并发请求共享一次登录，避免同时刷新 SID。
        val key = "${System.identityHashCode(service)}:${sessionKey.credentialKey}"
        val shouldStartLogin = synchronized(pendingLock) {
            val existing = pendingAuthentications[key]
            if (existing != null) {
                existing.add(onAuthenticated to onFailure)
                false
            } else {
                pendingAuthentications[key] = mutableListOf(onAuthenticated to onFailure)
                true
            }
        }
        if (!shouldStartLogin) return

        fun complete(error: Throwable?) {
            if (error == null) {
                authenticatedUntil[sessionKey] = System.currentTimeMillis() + SESSION_TTL_MS
            } else {
                authenticatedUntil.remove(sessionKey)
            }
            val callbacks = synchronized(pendingLock) {
                pendingAuthentications.remove(key).orEmpty().toList()
            }
            callbacks.forEach { (success, failure) ->
                try {
                    if (error == null) success() else failure(error)
                } catch (_: Exception) {
                    // 单个调用方回调异常不应阻断同一批等待者。
                }
            }
        }

        service.login(username, password).enqueue(object : retrofit2.Callback<String> {
            override fun onResponse(call: Call<String>, response: retrofit2.Response<String>) {
                val body = response.body()?.trim().orEmpty()
                val accepted = response.isSuccessful &&
                    !body.equals("Fails.", ignoreCase = true) &&
                    !body.equals("Unauthorized", ignoreCase = true)
                if (accepted) complete(null)
                else complete(IllegalStateException("qBittorrent authentication failed (HTTP ${response.code()})"))
            }

            override fun onFailure(call: Call<String>, t: Throwable) = complete(t)
        })
    }

    fun <T> enqueue(
        service: QBittorrentApiService,
        username: String,
        password: String,
        requestFactory: () -> Call<T>,
        callback: retrofit2.Callback<T>,
    ) {
        authenticate(service, username, password, {
            requestFactory().enqueue(callback)
        }) { error ->
            callback.onFailure(requestFactory(), error)
        }
    }
}
