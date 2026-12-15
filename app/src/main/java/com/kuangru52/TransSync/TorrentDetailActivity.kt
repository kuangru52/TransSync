package com.kuangru52.transsync

import android.content.pm.ActivityInfo
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme

/**
 * 种子详情页宿主 Activity (TorrentDetailActivity.kt)
 *
 * 【作用与功能】：
 * - 承载 [TorrentDetailScreen] 种子详情界面的 AppCompatActivity 容器；
 * - 负责接收 Intent 传入的种子 ID (torrent_id)、RPC 地址及用户认证凭据；
 * - 支持侧滑手势返回与状态栏沉浸式浸入。
 */
class TorrentDetailActivity : AppCompatActivity() {

    private var torrentId: Int = -1
    private var torrentHash: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupStatusBar()

        torrentId = intent.getIntExtra("torrent_id", -1)
        torrentHash = intent.getStringExtra("torrent_hash") ?: ""

        // 凭据从本地加密存储读取，避免明文密码随 Intent 落盘。
        val activeServer = ServerManager.getActiveServer(this)
        val rpcUrl = activeServer?.rpcUrl.orEmpty()
        val user = activeServer?.user.orEmpty()
        val pass = activeServer?.pass.orEmpty()

        setContent {
            MaterialTheme {
                TorrentDetailScreen(
                    torrentId = torrentId,
                    torrentHash = torrentHash,
                    rpcUrl = rpcUrl,
                    user = user,
                    pass = pass,
                    onBackClick = { finish() },
                )
            }
        }
    }

    private fun setupStatusBar() = AppWindowUtils.applyEdgeToEdge(this)
}
