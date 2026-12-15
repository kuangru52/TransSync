package com.kuangru52.transsync

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.awaitResponse

/** Periodically checks every configured server and de-duplicates notifications per server/torrent. */
class TorrentCheckWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    companion object {
        private const val TAG = "TorrentCheckWorker"
        private const val CHANNEL_ID = "torrent_notifications"
        private const val PREFS_NOTIFIED = "notified_torrents_v2"
        private const val KEY_PREFIX = "server_"
    }

    private data class TorrentSnapshot(
        val identity: String,
        val name: String,
        val complete: Boolean,
        val hrComplete: Boolean,
    )

    override suspend fun doWork(): Result {
        val servers = runCatching { ServerManager.getServers(applicationContext) }
            .getOrElse {
                Log.e(TAG, "Unable to read configured servers", it)
                return Result.retry()
            }
        if (servers.isEmpty()) return Result.success()

        var successCount = 0
        var failureCount = 0
        for (server in servers) {
            try {
                val snapshots = when (server.clientType) {
                    ServerConfig.CLIENT_QBITTORRENT -> readQbittorrent(server)
                    else -> readTransmission(server)
                }
                notifyNewTransitions(server, snapshots)
                successCount++
            } catch (error: Exception) {
                failureCount++
                Log.w(TAG, "Background check failed for server ${server.id} (${server.alias})", error)
            }
        }

        return when {
            successCount > 0 -> Result.success()
            failureCount > 0 -> Result.retry()
            else -> Result.success()
        }
    }

    private suspend fun readQbittorrent(server: ServerConfig): List<TorrentSnapshot> = withContext(Dispatchers.IO) {
        val service = QBittorrentClient.getService(server.rpcUrl)
        if (server.user.isNotBlank() || server.pass.isNotBlank()) {
            val login = service.login(server.user, server.pass).execute()
            val body = login.body()?.trim().orEmpty()
            if (!login.isSuccessful || body.equals("Fails.", true) || body.equals("Unauthorized", true)) {
                throw IllegalStateException("qBittorrent authentication failed (HTTP ${login.code()})")
            }
        }
        val response = service.getTorrentsInfo("all").execute()
        if (!response.isSuccessful) throw IllegalStateException("qBittorrent API returned HTTP ${response.code()}")
        response.body().orEmpty().map { torrent ->
            val labels = buildList {
                torrent.category?.takeIf(String::isNotBlank)?.let(::add)
                torrent.tags?.split(',')?.map(String::trim)?.filter(String::isNotBlank)?.let(::addAll)
            }
            val completionSeconds = torrent.completion_on ?: 0L
            val hrDone = TorrentCompletionRules.isHrComplete(
                torrent.progress, labels, completionSeconds, System.currentTimeMillis(),
            )
            TorrentSnapshot(
                identity = torrent.hash.lowercase(),
                name = torrent.name.ifBlank { torrent.hash.take(12) },
                complete = torrent.progress >= 1.0,
                hrComplete = hrDone,
            )
        }
    }

    private suspend fun readTransmission(server: ServerConfig): List<TorrentSnapshot> {
        val rpcUrl = server.rpcUrl
        val service = TransmissionClient.getService(rpcUrl, server.user, server.pass)
        val fields = listOf("id", "hashString", "name", "percentDone", "labels", "doneDate", "addedDate")
        val request = RpcRequest("torrent-get", mapOf("fields" to fields))
        val response = service.rpc(rpcUrl, null, request).awaitResponse()
        if (!response.isSuccessful) throw IllegalStateException("Transmission RPC returned HTTP ${response.code()}")
        @Suppress("UNCHECKED_CAST")
        val torrents = response.body()?.arguments?.get("torrents") as? List<Map<String, Any>> ?: emptyList()
        return torrents.mapNotNull { item ->
            val identity = (item["hashString"] as? String)?.takeIf(String::isNotBlank)
                ?: (item["id"] as? Number)?.toInt()?.toString()
                ?: return@mapNotNull null
            val percent = (item["percentDone"] as? Number)?.toDouble() ?: 0.0
            val name = item["name"] as? String ?: "Unknown"
            val labels = (item["labels"] as? List<*>)?.filterIsInstance<String>().orEmpty()
            val doneDate = (item["doneDate"] as? Number)?.toLong() ?: 0L
            val addedDate = (item["addedDate"] as? Number)?.toLong() ?: 0L
            val completionTime = if (doneDate > 0L) doneDate else addedDate
            val hrDone = TorrentCompletionRules.isHrComplete(
                percent, labels, completionTime, System.currentTimeMillis(),
            )
            TorrentSnapshot(identity, name, percent >= 1.0, hrDone)
        }
    }

    private fun notifyNewTransitions(server: ServerConfig, snapshots: List<TorrentSnapshot>) {
        val prefs = applicationContext.getSharedPreferences(PREFS_NOTIFIED, Context.MODE_PRIVATE)
        val serverKey = KEY_PREFIX + server.id.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val finishedKey = "${serverKey}_finished"
        val hrKey = "${serverKey}_hr"
        val currentFinished = snapshots.filter { it.complete }.map { it.identity }.toSet()
        val currentHr = snapshots.filter { it.hrComplete }.map { it.identity }.toSet()

        // First successful poll establishes a baseline instead of generating a flood of old-completion alerts.
        val hasBaseline = prefs.contains(finishedKey) || prefs.contains(hrKey)
        val previousFinished = prefs.getStringSet(finishedKey, emptySet()).orEmpty().toSet()
        val previousHr = prefs.getStringSet(hrKey, emptySet()).orEmpty().toSet()
        val newlyFinished = if (hasBaseline) currentFinished - previousFinished else emptySet()
        val newlyHr = if (hasBaseline) currentHr - previousHr else emptySet()
        val namesById = snapshots.associate { it.identity to it.name }

        prefs.edit {
            putStringSet(finishedKey, currentFinished)
            putStringSet(hrKey, currentHr)
        }

        if (newlyFinished.isNotEmpty()) {
            sendNotification(
                notificationId(server.id, "finished"),
                "${server.alias} · ${applicationContext.getString(R.string.notif_download_finished_title, newlyFinished.size)}",
                newlyFinished.mapNotNull(namesById::get).take(8).joinToString(", "),
            )
        }
        if (newlyHr.isNotEmpty()) {
            sendNotification(
                notificationId(server.id, "hr"),
                "${server.alias} · ${applicationContext.getString(R.string.notif_hr_finished_title, newlyHr.size)}",
                newlyHr.mapNotNull(namesById::get).take(8).joinToString(", "),
            )
        }
    }

    private fun notificationId(serverId: String, kind: String): Int =
        ("$serverId:$kind").hashCode() and 0x7fffffff

    private fun sendNotification(id: Int, title: String, content: String) {
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Torrent Notifications", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        // 直接回到种子列表：MainActivity 是 standard 且启动后立即 finish，指向它会在
        // 当前任务之上再压一个新实例，点一次通知就多一层列表页。
        val intent = Intent(applicationContext, TorrentListActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            id,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_transsync)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(id, notification)
    }
}
