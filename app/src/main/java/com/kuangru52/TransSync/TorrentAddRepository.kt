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
        fun onComplete(success: Boolean, error: AppError? = null)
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
                    ?: return invalid(callback, AppError(R.string.err_torrent_file_unreadable))
            } catch (e: Exception) {
                return invalid(callback, AppError(R.string.err_torrent_file_read_failed, e.message))
            }
        } else null
        if (torrentBytes != null && torrentBytes.isEmpty()) return invalid(callback, AppError(R.string.err_torrent_file_empty))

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
                            if (success) null else AppError(R.string.err_qb_add_http, if (bodyText.isNotEmpty()) "${response.code()}，$bodyText" else response.code().toString()))
                    }
                    override fun onFailure(call: Call<String>, t: Throwable) {
                        if (!handle.isCancelled() && !call.isCanceled) callback.onComplete(false, AppError(R.string.err_qb_add_failed, t.message))
                    }
                })
            }, onFailure = { error ->
                if (!handle.isCancelled()) callback.onComplete(false, AppError(R.string.err_qb_login_failed, error.message))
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
                callback.onComplete(success, if (success) null else AppError(R.string.err_tr_add_http, "${response.code()}，${body?.result ?: response.message()}"))
            }
            override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {
                if (!handle.isCancelled() && !call.isCanceled) callback.onComplete(false, AppError(R.string.err_tr_add_failed, t.message))
            }
        })
        return handle
    }

    private fun queryFileName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) { null }

    private fun invalid(callback: Callback, error: AppError): TorrentRepository.RequestHandle {
        callback.onComplete(false, error)
        return TorrentRepository.RequestHandle()
    }
}
