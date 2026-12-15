package com.kuangru52.transsync

import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Transmission RPC 客户端单例工厂 (TransmissionClient.kt)
 *
 * 【作用与功能】：
 * - 构建并管理连接 Transmission RPC 服务端点的 Retrofit 客户端；
 * - 自动拦截处理 409 响应，提取并更新所需的 X-Transmission-Session-Id 请求头；
 * - 使用 Android 平台 TLS 证书验证与 HTTP Basic Auth 基础认证；用户安装的 CA 证书可受信任。
 */
object TransmissionClient {
    private val serviceCache = ConcurrentHashMap<String, TransmissionService>()
    private val sessionIds = ConcurrentHashMap<String, String>()

    fun clearCache() {
        serviceCache.clear()
        sessionIds.clear()
    }

    /**
     * 获取或创建缓存的 RPC 服务实例
     */
    fun getService(rpcUrl: String, user: String, pass: String): TransmissionService {
        val baseUrl = rpcUrl.substringBefore("/transmission/rpc") + "/"
        // 用凭据指纹而不是明文密码做缓存键：改密码后仍能区分新旧实例，但堆里不再留明文。
        val cacheKey = "$baseUrl|${CredentialKey.of(user, pass)}"
        return serviceCache.getOrPut(cacheKey) {
            createService(baseUrl, user, pass)
        }
    }

    private fun createService(baseUrl: String, user: String, pass: String): TransmissionService {
        val client = getOkHttpClient(baseUrl, user, pass)
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
        .create(TransmissionService::class.java)
    }

    private fun getOkHttpClient(baseUrl: String, user: String, pass: String): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(12, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .writeTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val auth = Credentials.basic(user, pass, Charsets.UTF_8)
                
                val requestBuilder = original.newBuilder()
                    .header("Authorization", auth)
                    .header("Accept", "application/json")
                    .header("X-Requested-With", "XMLHttpRequest")
                    .header("User-Agent", "TransSync/1.0")
                
                sessionIds[baseUrl]?.let { requestBuilder.header("X-Transmission-Session-Id", it) }
                
                var response = chain.proceed(requestBuilder.build())
                
                if (response.code == 409) {
                    val newSessionId = response.header("X-Transmission-Session-Id")
                    if (!newSessionId.isNullOrEmpty()) {
                        sessionIds[baseUrl] = newSessionId
                        response.close()
                        val retryRequest = original.newBuilder()
                            .header("Authorization", auth)
                            .header("Accept", "application/json")
                            .header("X-Requested-With", "XMLHttpRequest")
                            .header("User-Agent", "TransSync/1.0")
                            .header("X-Transmission-Session-Id", newSessionId)
                            .build()
                        response = chain.proceed(retryRequest)
                    }
                }
                response
            }

        // 只在 debug 包挂请求日志：release 包里这一条会把 NAS 域名、端口和 RPC 路径
        // 每 5 秒写一行到 logcat，等于把私有地址白送给任何能抓日志的工具。
        if (BuildConfig.DEBUG) {
            builder.addInterceptor(
                HttpLoggingInterceptor { message -> AppLog.d("OkHttp", message) }
                    .apply { level = HttpLoggingInterceptor.Level.BASIC },
            )
        }
        return builder.build()
    }
}
