package com.kuangru52.transsync

import java.security.MessageDigest
import java.util.Locale

/**
 * 凭据指纹 (CredentialKey.kt)
 *
 * 【要解决的问题】：几个静态缓存（Retrofit 服务实例、qBittorrent 会话 TTL）之前直接拿
 * `"$baseUrl|$user|$pass"` 或 `SessionKey(pass = 明文)` 当键，等于把服务器密码常驻在
 * 进程堆里——这类长生命周期的 map 最容易在 heap dump、异常上报的字段快照里被带出去。
 *
 * 【做法】：只保留 user+pass 的 SHA-256 前 8 字节（16 位十六进制）当指纹。
 * 不可逆、足以区分"改过密码的同一个账号"，而且体积固定。
 */
internal object CredentialKey {

    fun of(user: String, pass: String): String {
        if (user.isEmpty() && pass.isEmpty()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$user\u0000$pass".toByteArray(Charsets.UTF_8))
        val builder = StringBuilder(16)
        for (i in 0 until 8) {
            builder.append(String.format(Locale.US, "%02x", digest[i]))
        }
        return builder.toString()
    }
}
