package com.kuangru52.transsync

import android.content.Context
import androidx.core.content.edit

/**
 * 下载目录持久化管理器 (DownloadDirManager.kt)
 *
 * 【作用与功能】：
 * 永久保存并管理按不同服务器 ID 隔离的下载路径历史记录：
 * - 凡是应用嗅探到或用户手动输入过的任何下载目录，均按当前服务器 ID 独立隔离并永久存入 SharedPreferences 磁盘；
 * - [getAllDirs]：自动整合合并磁盘历史记录与当前活动种子的路径；
 * - [saveDirToHistory] / [saveDirsToHistory]：增量追加保存新路径，确保即使种子删除，服务器的历史路径也绝对不丢。
 */
object DownloadDirManager {

    private const val PREFS_NAME = "app_prefs"
    private const val KEY_HISTORY_DIRS_PREFIX = "history_dirs_server_"
    private const val KEY_DEFAULT_DIR_PREFIX = "default_dir_server_"

    private fun effectiveServerId(context: Context, serverId: String? = null): String =
        serverId?.ifBlank { null }
            ?: ServerManager.getActiveServer(context)?.id
            ?: "default"

    private fun getStorageKey(context: Context, serverId: String? = null): String =
        "$KEY_HISTORY_DIRS_PREFIX${effectiveServerId(context, serverId)}"

    /**
     * 服务器自身配置的默认下载目录（Transmission 的 session-get download-dir）。
     * 用于给添加弹窗提供真实可用的默认值，避免硬编码一个服务器上不存在的路径。
     */
    fun getDefaultDir(context: Context, serverId: String? = null): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString("$KEY_DEFAULT_DIR_PREFIX${effectiveServerId(context, serverId)}", null)
            ?.takeIf { it.isNotBlank() }
    }

    fun saveDefaultDir(context: Context, dir: String, serverId: String? = null) {
        // 种子里的目录不带结尾斜杠，这里统一一下，避免下拉里出现两个只差斜杠的选项
        val trimmed = dir.trim().trimEnd('/').ifEmpty { "/" }
        if (trimmed.isBlank()) return
        val key = "$KEY_DEFAULT_DIR_PREFIX${effectiveServerId(context, serverId)}"
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (prefs.getString(key, null) == trimmed) return
        prefs.edit { putString(key, trimmed) }
    }

    /**
     * 获取指定服务器所有已知并已永久保存的下载目录（包含该服务器的历史记录 + 当前活动种子目录）
     */
    fun getAllDirs(context: Context, currentTorrents: List<Torrent>?, serverId: String? = null): List<String> {
        val storageKey = getStorageKey(context, serverId)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val historyDirs = prefs.getStringSet(storageKey, emptySet())?.toMutableSet() ?: mutableSetOf()

        val activeDirs = currentTorrents?.asSequence()?.mapNotNull { it.downloadDir }
            ?.filter { it.isNotBlank() }
            ?.toSet() ?: emptySet()

        // 服务器自己的默认目录也要出现在下拉候选里
        getDefaultDir(context, serverId)?.let { historyDirs.add(it) }

        if (activeDirs.isNotEmpty()) {
            val originalSize = historyDirs.size
            historyDirs.addAll(activeDirs)
            if (historyDirs.size > originalSize) {
                prefs.edit(commit = true) {
                    putStringSet(storageKey, historyDirs)
                }
            }
        }

        return historyDirs.asSequence().filter { it.isNotBlank() }.distinct().sorted().toList()
    }

    /**
     * 保存单一新路径到指定服务器的永久历史记录
     */
    fun saveDirToHistory(context: Context, dir: String, serverId: String? = null) {
        if (dir.isBlank()) return
        val storageKey = getStorageKey(context, serverId)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val historyDirs = prefs.getStringSet(storageKey, emptySet())?.toMutableSet() ?: mutableSetOf()

        if (historyDirs.add(dir.trim())) {
            prefs.edit(commit = true) {
                putStringSet(storageKey, historyDirs)
            }
        }
    }

    /**
     * 批量保存路径到指定服务器的永久历史记录
     */
    @Suppress("unused")
    fun saveDirsToHistory(context: Context, dirs: Collection<String>, serverId: String? = null) {
        val validDirs = dirs.asSequence().filter { it.isNotBlank() }.map { it.trim() }.toList()
        if (validDirs.isEmpty()) return

        val storageKey = getStorageKey(context, serverId)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val historyDirs = prefs.getStringSet(storageKey, emptySet())?.toMutableSet() ?: mutableSetOf()

        if (historyDirs.addAll(validDirs)) {
            prefs.edit(commit = true) {
                putStringSet(storageKey, historyDirs)
            }
        }
    }
}
