package com.kuangru52.transsync

import android.content.Context
import android.net.Uri
import android.widget.Toast

/**
 * 弹窗网络 RPC 请求工具助手 (DialogUtils.kt)
 *
 * 【作用与功能】：
 * - 提炼并统一管理全应用弹窗交互所触发的网络 RPC 请求逻辑；
 * - 双向兼容 Transmission RPC 协议与 qBittorrent Web API 协议；
 * - 涵盖种子重命名 (performRename)、批量删除 (performDelete)、设置 H&R 考核 (performSetHr) 以及添加种子 (performAddTorrent) 等核心操作；
 * - 自动处理网络请求失败与 Toast 状态反馈。
 */
object DialogUtils {

    private fun runMaintenance(
        context: Context,
        rpcUrl: String,
        user: String,
        pass: String,
        onSuccess: () -> Unit,
        successMessage: Int? = null,
        afterSuccess: () -> Unit = {},
        request: (ServerConfig, String, String, TorrentMaintenanceRepository.Callback) -> Unit,
    ) {
        val active = ServerManager.getActiveServer(context)
        if (active == null) {
            Toast.makeText(context, context.getString(R.string.msg_select_server_first), Toast.LENGTH_SHORT).show()
            return
        }
        val (url, effectiveUser, effectivePass) = getEffectiveCredentials(context, rpcUrl, user, pass)
        if (url.isBlank()) {
            Toast.makeText(context, context.getString(R.string.msg_server_url_empty), Toast.LENGTH_SHORT).show()
            return
        }
        val server = active.copy(rpcUrl = url)
        request(server, effectiveUser, effectivePass, object : TorrentMaintenanceRepository.Callback {
            override fun onComplete(success: Boolean, error: AppError?) {
                if (success) {
                    successMessage?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    afterSuccess()
                    onSuccess()
                } else {
                    Toast.makeText(context, error?.text(context) ?: context.getString(R.string.msg_network_error), Toast.LENGTH_LONG).show()
                }
            }
        })
    }

    fun getEffectiveCredentials(context: Context, rpcUrl: String, user: String, pass: String): Triple<String, String, String> {
        val activeServer = ServerManager.getActiveServer(context)
        val url = rpcUrl.ifEmpty { activeServer?.rpcUrl ?: "" }
        val u = user.ifEmpty { activeServer?.user ?: "" }
        val p = pass.ifEmpty { activeServer?.pass ?: "" }
        return Triple(url, u, p)
    }

    fun performRename(context: Context, rpcUrl: String, user: String, pass: String, torrentId: Int,
                      torrentHash: String = "", currentName: String, newName: String, onSuccess: () -> Unit) {
        runMaintenance(context, rpcUrl, user, pass, onSuccess) { server, u, p, cb ->
            TorrentMaintenanceRepository().rename(server, u, p, torrentId, torrentHash, currentName, newName, cb)
        }
    }
    fun performDelete(context: Context, rpcUrl: String, user: String, pass: String, torrentIds: List<Int>,
                      torrentHashes: List<String> = emptyList(), deleteData: Boolean, onSuccess: () -> Unit) {
        runMaintenance(context, rpcUrl, user, pass, onSuccess) { server, u, p, cb ->
            TorrentMaintenanceRepository().delete(server, u, p, torrentIds, torrentHashes, deleteData, cb)
        }
    }
    fun performSetLocation(context: Context, rpcUrl: String, user: String, pass: String, torrentIds: List<Int>,
                           torrentHashes: List<String> = emptyList(), newLocation: String, moveData: Boolean, onSuccess: () -> Unit) {
        runMaintenance(context, rpcUrl, user, pass, onSuccess, R.string.msg_location_updated,
            afterSuccess = { DownloadDirManager.saveDirToHistory(context, newLocation) }) { server, u, p, cb ->
            TorrentMaintenanceRepository().setLocation(server, u, p, torrentIds, torrentHashes, newLocation, moveData, cb)
        }
    }
    fun performSetHr(context: Context, rpcUrl: String, user: String, pass: String, torrentIds: List<Int>,
                     torrentHashes: List<String> = emptyList(), days: Double, onSuccess: () -> Unit) {
        runMaintenance(context, rpcUrl, user, pass, onSuccess, R.string.msg_hr_set_success) { server, u, p, cb ->
            TorrentMaintenanceRepository().setHr(server, u, p, torrentIds, torrentHashes, days, cb)
        }
    }

    fun performEditTrackers(context: Context, rpcUrl: String, user: String, pass: String, torrent: Torrent,
                            oldTrackers: List<Tracker>, newUrls: List<String>, onSuccess: () -> Unit) {
        runMaintenance(context, rpcUrl, user, pass, onSuccess, R.string.msg_tracker_updated) { server, u, p, cb ->
            TorrentMaintenanceRepository().editTrackers(server, u, p, torrent, oldTrackers, newUrls, cb)
        }
    }
    fun performAddTorrent(
        context: Context,
        rpcUrl: String,
        user: String,
        pass: String,
        url: String,
        downloadDir: String,
        hrDays: Double,
        fileUri: Uri?,
        onSuccess: () -> Unit
    ) {
        val activeServer = ServerManager.getActiveServer(context)
        if (activeServer == null) {
            Toast.makeText(context, context.getString(R.string.msg_select_server_first), Toast.LENGTH_SHORT).show()
            return
        }
        val (effUrl, effUser, effPass) = getEffectiveCredentials(context, rpcUrl, user, pass)
        if (effUrl.isBlank()) {
            Toast.makeText(context, context.getString(R.string.msg_server_url_empty), Toast.LENGTH_SHORT).show()
            return
        }
        if (downloadDir.isNotBlank()) DownloadDirManager.saveDirToHistory(context, downloadDir)
        val server = activeServer.copy(rpcUrl = effUrl)
        TorrentAddRepository().add(context, server, effUser, effPass, url, downloadDir, hrDays, fileUri,
            object : TorrentAddRepository.Callback {
                override fun onComplete(success: Boolean, error: AppError?) {
                    if (success) {
                        Toast.makeText(context, R.string.msg_torrent_added_success, Toast.LENGTH_SHORT).show()
                        onSuccess()
                    } else {
                        Toast.makeText(context, error?.text(context) ?: context.getString(R.string.msg_network_error), Toast.LENGTH_LONG).show()
                    }
                }
            })
    }
}
