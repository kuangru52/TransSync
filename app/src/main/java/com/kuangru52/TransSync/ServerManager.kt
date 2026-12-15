package com.kuangru52.transsync

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * 多下载服务器配置持久化管理器 (ServerManager.kt)
 *
 * 【作用与功能】：
 * - 允许添加、编辑、删除多个 Transmission / qBittorrent 服务器并设置备注与圆头像；
 * - 提供 [getActiveServer] / [setActiveServer] 支持一键快速无缝切换当前活动服务器；
 * - 自动序列化存储为 JSON；服务器密码使用 Android Keystore + AES-GCM 加密后落盘。
 */
object ServerManager {

    private const val PREFS_NAME = "servers_prefs"
    private const val KEY_SERVERS_JSON = "servers_json_list"
    private const val KEY_ACTIVE_SERVER_ID = "active_server_id"

    var serversVersion by mutableIntStateOf(0)

    // 内存缓存：读取一次就要做全量 JSON 解析 + 每个服务器一次 Keystore 解密，而界面
    // 每秒都在轮询、每次弹窗动作都会读活动服务器，不做缓存等于把主线程拿去反复解密。
    @Volatile
    private var cachedServers: List<ServerConfig>? = null

    /** 配置写入后调用，强制下次读取重新解析。 */
    private fun invalidateCache() {
        cachedServers = null
    }

    /**
     * 获取所有已配置的服务器列表
     */
    fun getServers(context: Context): List<ServerConfig> {
        cachedServers?.let { return it }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val jsonStr = prefs.getString(KEY_SERVERS_JSON, null)
        val activeId = prefs.getString(KEY_ACTIVE_SERVER_ID, "") ?: ""

        val list = mutableListOf<ServerConfig>()

        if (!jsonStr.isNullOrBlank()) {
            try {
                val jsonArray = JSONArray(jsonStr)
                for (i in 0 until jsonArray.length()) {
                    val obj = jsonArray.getJSONObject(i)
                    val id = obj.optString("id")
                    val alias = obj.optString("alias", "Transmission")
                    val clientType = obj.optString("clientType", ServerConfig.CLIENT_TRANSMISSION)
                    val rpcUrl = obj.optString("rpcUrl")
                    val user = obj.optString("user", "")
                    val storedPass = obj.optString("pass", "")
                    val pass = CredentialCipher.decrypt(storedPass) ?: ""
                    val avatarUri = obj.optString("avatarUri", "")

                    if (rpcUrl.isNotBlank()) {
                        list.add(
                            ServerConfig(
                                id = id,
                                alias = alias,
                                clientType = clientType,
                                rpcUrl = rpcUrl,
                                user = user,
                                pass = pass,
                                isActive = (id == activeId),
                                avatarUri = avatarUri,
                            ),
                        )
                    }
                }
            } catch (e: Exception) {
                AppLog.e("ServerManager", e)
            }
        }

        // 若无多服务器配置，自动平滑迁移旧版 auth SharedPreferences 凭据
        if (list.isEmpty()) {
            val legacyServer = migrateLegacyServer(context)
            if (legacyServer != null) {
                list.add(legacyServer.copy(isActive = true))
                saveServersToPrefs(context, list, legacyServer.id)
            }
        } else {
            // 确保必定有一个活动服务器
            if (list.none { it.isActive }) {
                val first = list.first()
                val updatedList = list.mapIndexed { index, config ->
                    if (index == 0) config.copy(isActive = true) else config
                }
                list.clear()
                list.addAll(updatedList)
                saveServersToPrefs(context, list, first.id)
            }
        }

        // 读取旧版明文 JSON 后立即迁移为 Keystore 加密格式。
        if (list.isNotEmpty()) {
            val rawArray = runCatching { JSONArray(jsonStr ?: "[]") }.getOrNull()
            val containsLegacyPlaintext = rawArray?.let { array ->
                (0 until array.length()).any { index ->
                    array.optJSONObject(index)?.optString("pass", "").orEmpty().let { it.isNotEmpty() && !CredentialCipher.isEncrypted(it) }
                }
            } ?: false
            if (containsLegacyPlaintext) {
                val active = list.firstOrNull { it.isActive }?.id ?: list.first().id
                saveServersToPrefs(context, list, active)
            }
        }
        cachedServers = list
        return list
    }

    /**
     * 获取当前活动的 Transmission 服务器配置
     */
    fun getActiveServer(context: Context): ServerConfig? {
        val servers = getServers(context)
        return servers.find { it.isActive } ?: servers.firstOrNull()
    }

    /**
     * 切换当前选中的活动服务器
     */
    fun setActiveServer(context: Context, serverId: String) {
        val servers = getServers(context)
        val updated = servers.map { it.copy(isActive = (it.id == serverId)) }
        saveServersToPrefs(context, updated, serverId)
    }

    /**
     * 保存或更新服务器配置 (根据 ID 匹配)
     */
    fun saveServer(context: Context, config: ServerConfig) {
        val servers = getServers(context).toMutableList()
        val index = servers.indexOfFirst { it.id == config.id }

        if (index >= 0) {
            servers[index] = config
        } else {
            servers.add(config)
        }

        val activeId = if (config.isActive || servers.none { it.isActive }) config.id else getActiveServer(context)?.id ?: config.id
        val updated = servers.map { it.copy(isActive = (it.id == activeId)) }
        saveServersToPrefs(context, updated, activeId)
    }

    /**
     * 删除指定 ID 的服务器配置
     */
    fun deleteServer(context: Context, serverId: String) {
        val servers = getServers(context).toMutableList()
        servers.removeAll { it.id == serverId }

        if (servers.isNotEmpty()) {
            val newActiveId = if (servers.none { it.isActive }) servers.first().id else getActiveServer(context)?.id ?: servers.first().id
            val updated = servers.map { it.copy(isActive = (it.id == newActiveId)) }
            saveServersToPrefs(context, updated, newActiveId)
        } else {
            clearAllAppCachesAndPrefs(context)
        }
    }

    fun clearAllAppCachesAndPrefs(context: Context) {
        invalidateCache()
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        context.getSharedPreferences("auth", Context.MODE_PRIVATE).edit(commit = true) { clear() }
        context.getSharedPreferences("app_prefs", Context.MODE_PRIVATE).edit(commit = true) { clear() }
        TransmissionClient.clearCache()
        QBittorrentClient.clearCache()
        CredentialKeyManager.deleteKey()
        serversVersion += 1
        try {
            context.cacheDir.deleteRecursively()
        } catch (_: Exception) {}
    }

    private fun saveServersToPrefs(context: Context, list: List<ServerConfig>, activeId: String) {
        invalidateCache()
        val jsonArray = JSONArray()
        for (server in list) {
            val obj = JSONObject().apply {
                put("id", server.id)
                put("alias", server.alias)
                put("clientType", server.clientType)
                put("rpcUrl", server.rpcUrl)
                put("user", server.user)
                put("pass", CredentialCipher.encrypt(server.pass))
                put("avatarUri", server.avatarUri)
            }
            jsonArray.put(obj)
        }

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putString(KEY_SERVERS_JSON, jsonArray.toString())
            putString(KEY_ACTIVE_SERVER_ID, activeId)
        }

        TransmissionClient.clearCache()
        QBittorrentClient.clearCache()
        serversVersion += 1

        // 不再把凭据镜像到旧版明文 auth SharedPreferences。
        context.getSharedPreferences("auth", Context.MODE_PRIVATE).edit(commit = true) { clear() }
    }

    private fun migrateLegacyServer(context: Context): ServerConfig? {
        val authPrefs = context.getSharedPreferences("auth", Context.MODE_PRIVATE)
        val url = authPrefs.getString("rpcUrl", "") ?: ""
        val user = authPrefs.getString("user", "") ?: ""
        val pass = authPrefs.getString("pass", "") ?: ""

        if (url.isNotBlank()) {
            return ServerConfig(
                alias = "主服务器",
                rpcUrl = url,
                user = user,
                pass = pass,
                isActive = true,
            )
        }
        return null
    }
}
