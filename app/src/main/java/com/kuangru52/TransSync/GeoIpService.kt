package com.kuangru52.transsync

import android.content.Context
import okhttp3.OkHttpClient
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import java.util.LinkedHashMap
import java.util.concurrent.TimeUnit

private data class IpWhoResponse(
    val success: Boolean = false,
    val country_code: String? = null,
)

private interface IpWhoApi {
    @GET("{ip}?fields=success,country_code")
    fun getCountry(@Path("ip", encoded = true) ip: String): Call<IpWhoResponse>
}

/** HTTPS country lookup with bounded cache, request coalescing and opt-out support. */
object GeoIpService {
    private data class CacheEntry(val emoji: String?, val expiresAt: Long)

    private const val MAX_CACHE_ENTRIES = 512
    private const val SUCCESS_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val FAILURE_TTL_MS = 10L * 60 * 1000
    private val lock = Any()
    private val cache = object : LinkedHashMap<String, CacheEntry>(64, 0.75f, true) {}
    private val pending = mutableMapOf<String, MutableList<(String?) -> Unit>>()
    private val pendingCalls = mutableMapOf<String, Call<IpWhoResponse>>()

    private val api = Retrofit.Builder()
        .baseUrl("https://ipwho.is/")
        .client(
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .dispatcher(okhttp3.Dispatcher().apply {
                    maxRequests = 4
                    maxRequestsPerHost = 3
                })
                .build(),
        )
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create(IpWhoApi::class.java)

    fun getCountryEmoji(context: Context, ipOrAddress: String, callback: (String?) -> Unit) {
        val ip = extractIp(ipOrAddress)
        if (ip.isBlank() || !SettingsManager.isPeerGeoEnabled(context.applicationContext)) {
            callback(null)
            return
        }

        val now = System.currentTimeMillis()
        var cached: CacheEntry? = null
        var shouldStartRequest = false
        synchronized(lock) {
            cached = cache[ip]?.takeIf { it.expiresAt > now }
            if (cached == null) {
                cache.remove(ip)
                val waiters = pending[ip]
                if (waiters != null) {
                    waiters.add(callback)
                } else {
                    pending[ip] = mutableListOf(callback)
                    shouldStartRequest = true
                }
            }
        }
        if (cached != null) {
            callback(cached?.emoji)
            return
        }
        if (!shouldStartRequest) return

        val call = api.getCountry(ip)
        val shouldEnqueue = synchronized(lock) {
            if (pending[ip] == null || !SettingsManager.isPeerGeoEnabled(context.applicationContext)) {
                false
            } else {
                pendingCalls[ip] = call
                true
            }
        }
        if (!shouldEnqueue) {
            call.cancel()
            complete(ip, null, false)
            return
        }
        call.enqueue(object : Callback<IpWhoResponse> {
            override fun onResponse(call: Call<IpWhoResponse>, response: Response<IpWhoResponse>) {
                val code = response.body()?.takeIf { response.isSuccessful && it.success }?.country_code
                complete(ip, code?.let(::codeToEmoji), code != null)
            }

            override fun onFailure(call: Call<IpWhoResponse>, t: Throwable) {
                complete(ip, null, false)
            }
        })
    }

    fun clearCache() {
        val callbacks: List<(String?) -> Unit>
        val calls: List<Call<IpWhoResponse>>
        synchronized(lock) {
            cache.clear()
            calls = pendingCalls.values.toList()
            callbacks = pending.values.flatten()
            pendingCalls.clear()
            pending.clear()
        }
        calls.forEach { it.cancel() }
        callbacks.forEach { callback -> runCatching { callback(null) } }
    }

    private fun complete(ip: String, emoji: String?, successful: Boolean) {
        val callbacks = synchronized(lock) {
            if (pending[ip] == null) return@synchronized emptyList()
            cache[ip] = CacheEntry(
                emoji = emoji,
                expiresAt = System.currentTimeMillis() + if (successful) SUCCESS_TTL_MS else FAILURE_TTL_MS,
            )
            while (cache.size > MAX_CACHE_ENTRIES) {
                val oldest = cache.entries.iterator()
                if (oldest.hasNext()) {
                    oldest.next()
                    oldest.remove()
                } else break
            }
            pendingCalls.remove(ip)
            pending.remove(ip).orEmpty().toList()
        }
        callbacks.forEach { callback -> runCatching { callback(emoji) } }
    }

    private fun extractIp(value: String): String {
        val trimmed = value.trim().substringBefore('%')
        if (trimmed.startsWith("[")) return trimmed.substringAfter('[').substringBefore(']')
        // IPv6 contains multiple colons; do not mistake its suffix for a peer port.
        return if (trimmed.count { it == ':' } == 1 && trimmed.substringAfter(':').all(Char::isDigit)) {
            trimmed.substringBefore(':')
        } else trimmed
    }

    private fun codeToEmoji(countryCode: String): String? {
        val code = countryCode.trim().uppercase()
        if (code.length != 2 || code.any { it !in 'A'..'Z' }) return null
        val first = code[0].code - 'A'.code + 0x1F1E6
        val second = code[1].code - 'A'.code + 0x1F1E6
        return String(Character.toChars(first)) + String(Character.toChars(second))
    }
}
