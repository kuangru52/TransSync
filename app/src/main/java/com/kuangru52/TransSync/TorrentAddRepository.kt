package com.kuangru52.transsync

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.Call
import retrofit2.Callback as RetrofitCallback
import retrofit2.Response

/** 将磁力链接、HTTP(S) URL 和 .torrent 文件添加操作集中在数据层。 */
class TorrentAddRepository {
    interface Callback {
        fun onComplete(success: Boolean, message: String? = null)
    }

    fun add(
        context: Context,
        server: ServerConfig,
        username: String,
        password: String,
        url: String,
        downloadDir: String,
        hrDays: Double,
        fileUri: Uri?,
        callback: Callback,
    ): TorrentRepository.RequestHandle {
        TorrentAddRules.validate(url, fileUri != null, hrDays)?.let { return invalid(callback, it) }

        val handle = TorrentRepository.RequestHandle()
        val hrHours = hrDays * 24.0
        val hrLabel = if (hrHours > 0) "HR:$hrHours" else null
        val torrentBytes = if (fileUri != null) {
            try {
                context.contentResolver.openInputStream(fileUri)?.use { it.readBytes() }
                    ?: return invalid(callback, "无法读取所选种子文件")
            } catch (e: Exception) {
                return invalid(callback, "读取种子文件失败：${e.message ?: "未知错误"}")
            }
        } else null
        if (torrentBytes != null && torrentBytes.isEmpty()) return invalid(callback, "所选种子文件为空")

        if (server.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val api = QBittorrentClient.getService(server.rpcUrl)
            val body = MultipartBody.Builder().setType(MultipartBody.FORM).apply {
                if (url.isNotBlank()) addFormDataPart("urls", url)
                if (downloadDir.isNotBlank()) addFormDataPart("savepath", downloadDir)
                hrLabel?.let { addFormDataPart("tags", it) }
                addFormDataPart("autoTMM", "false")
                if (torrentBytes != null) {
                    val fileName = queryFileName(context, fileUri!!) ?: "torrent_file.torrent"
                    val fileBody = torrentBytes.toRequestBody("application/x-bittorrent".toMediaTypeOrNull())
                    addFormDataPart("torrents", fileName, fileBody)
                }
            }.build()
            QbitAuthenticatedRequest.authenticate(api, username, password, onAuthenticated = {
                if (handle.isCancelled()) return@authenticate
                val call = api.addTorrent(body)
                handle.attach(call)
                if (handle.isCancelled()) return@authenticate
                call.enqueue(object : RetrofitCallback<String> {
                    override fun onResponse(call: Call<String>, response: Response<String>) {
                        if (handle.isCancelled()) return
                        val bodyText = response.body()?.trim().orEmpty()
                        val success = response.isSuccessful &&
                            !bodyText.equals("Fails.", ignoreCase = true) &&
                            !bodyText.equals("Unauthorized", ignoreCase = true)
                        callback.onComplete(success,
                            if (success) null else "qBittorrent 添加种子失败（HTTP ${response.code()}${if (bodyText.isNotEmpty()) "，$bodyText" else ""}）")
                    }
                    override fun onFailure(call: Call<String>, t: Throwable) {
                        if (!handle.isCancelled() && !call.isCanceled) callback.onComplete(false, "qBittorrent 添加种子失败：${t.message ?: "网络错误"}")
                    }
                })
            }, onFailure = { error ->
                if (!handle.isCancelled()) callback.onComplete(false, "qBittorrent 登录失败：${error.message ?: "请检查账号密码"}")
            })
            return handle
        }

        val args = mutableMapOf<String, Any>()
        if (torrentBytes != null) args["metainfo"] = Base64.encodeToString(torrentBytes, Base64.NO_WRAP)
        else args["filename"] = url
        if (downloadDir.isNotBlank()) args["download-dir"] = downloadDir
        hrLabel?.let { args["labels"] = listOf(it) }
        val call = TransmissionClient.getService(server.rpcUrl, username, password)
            .rpc(server.rpcUrl, null, RpcRequest("torrent-add", args))
        handle.attach(call)
        call.enqueue(object : RetrofitCallback<RpcResponse<Map<String, Any>>> {
            override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                if (handle.isCancelled()) return
                val body = response.body()
                val success = response.isSuccessful && body?.result == "success"
                callback.onComplete(success, if (success) null else "Transmission 添加种子失败（HTTP ${response.code()}，${body?.result ?: "无响应"}）")
            }
            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) callback.onComplete(false, "Transmission 添加种子失败：${t.message ?: "网络错误"}")
            }
        })
        return handle
    }

    private fun queryFileName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) { null }

    private fun invalid(callback: Callback, message: String): TorrentRepository.RequestHandle {
        callback.onComplete(false, message)
        return TorrentRepository.RequestHandle()
    }
}
