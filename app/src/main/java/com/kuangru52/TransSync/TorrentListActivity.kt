package com.kuangru52.transsync

import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 种子列表主页宿主 Activity (TorrentListActivity.kt)
 *
 * 【作用与功能】：
 * - 应用程序核心主界面 Activity 容器，绑定 [TorrentListViewModel] 数据 ViewModel；
 * - Lifecycle 协程定时器：在 RESUMED 活跃状态下每隔 2 秒自动发起后台轮询更新种子列表数据；
 * - 外部 Intent 处理：支持处理分享传入的种子文件或 Magnet 磁力链添加任务。
 */
class TorrentListActivity : AppCompatActivity() {

    private val viewModel: TorrentListViewModel by viewModels()

    private var rpcUrl: String = ""
    private var user: String = ""
    private var pass: String = ""

    private var selectedFileUriForAdd by mutableStateOf<Uri?>(null)
    private var initialUrlForAdd by mutableStateOf<String?>(null)
    private var showAddTorrentState by mutableStateOf(value = false)

    private val filePickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            showAddTorrentDialog(initialFileUri = it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setupStatusBar()

        // 凭据只从本地加密存储读取，不再通过 Intent 传递（Intent 会被系统随任务落盘）。
        val activeServer = ServerManager.getActiveServer(this)

        // 深链现在只由本页接收，首次使用（还没配置服务器）时会直接落到空列表页，
        // 需要把外部种子数据带回登录页，登录成功后再继续。
        if (activeServer == null) {
            val redirect = Intent(this, MainActivity::class.java).apply {
                data = intent.data
                putExtra(
                    Intent.EXTRA_STREAM,
                    IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java),
                )
                putExtra(Intent.EXTRA_TEXT, intent.getStringExtra(Intent.EXTRA_TEXT))
            }
            startActivity(redirect)
            finish()
            return
        }

        rpcUrl = activeServer.rpcUrl
        user = activeServer.user
        pass = activeServer.pass

        setContent {
            MaterialTheme {
                TorrentListScreen(
                    viewModel = viewModel,
                    rpcUrl = rpcUrl,
                    user = user,
                    pass = pass,
                    externalShowAddTorrentDialog = showAddTorrentState,
                    externalInitialUrl = initialUrlForAdd,
                    externalInitialFileUri = selectedFileUriForAdd,
                    onCloseExternalAddTorrentDialog = {
                        showAddTorrentState = false
                        initialUrlForAdd = null
                        selectedFileUriForAdd = null
                    },
                    onTorrentClick = { torrent ->
                        val intent = Intent(this, TorrentDetailActivity::class.java).apply {
                            putExtra("torrent_id", torrent.id)
                            putExtra("torrent_hash", torrent.hash)
                            putExtra("torrent_name", torrent.name)
                        }
                        startActivity(intent)
                        @Suppress("DEPRECATION")
                        overridePendingTransition(R.anim.slide_in_right, R.anim.stay_still)
                    },
                    onAddClick = {
                        showAddTorrentDialog()
                    },
                    onPickFile = {
                        filePickerLauncher.launch("*/*")
                    },
                )
            }
        }

        // 只在首次创建时消费启动 Intent。进程被杀后任务恢复时，系统会重新下发同一份
        // Intent（其中可能还带着 transsync:// 深链），重复消费就会再次弹出添加种子弹窗。
        if (savedInstanceState == null) {
            handleIntent(intent)
        }
        clearLaunchIntent()
        startPeriodicRefresh()
    }

    override fun onResume() {
        super.onResume()
        val activeServer = ServerManager.getActiveServer(this)
        if (activeServer != null) {
            rpcUrl = activeServer.rpcUrl
            user = activeServer.user
            pass = activeServer.pass
            viewModel.refreshTorrents(rpcUrl, user, pass)
        }
    }

    private fun startPeriodicRefresh() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (isActive) {
                    val activeServer = ServerManager.getActiveServer(this@TorrentListActivity)
                    if (activeServer != null) {
                        rpcUrl = activeServer.rpcUrl
                        user = activeServer.user
                        pass = activeServer.pass
                    }
                    viewModel.refreshTorrents(rpcUrl, user, pass)
                    // 间隔由 ViewModel 决定：正常 5 秒，连续失败时指数退避到 60 秒
                    delay(viewModel.pollDelayMs.milliseconds)
                }
            }
        }
    }

    private fun handleIntent(intent: Intent) {
        val uri = intent.data ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)

        if (uri != null) {
            handleExternalUri(uri)
            intent.data = null
            intent.removeExtra(Intent.EXTRA_STREAM)
        } else if (sharedText != null) {
            handleSharedText(sharedText)
            intent.removeExtra(Intent.EXTRA_TEXT)
        }
    }

    /** 用一份干净的 Intent 覆盖启动 Intent，确保重建/任务恢复时不会再次消费旧深链。 */
    private fun clearLaunchIntent() {
        setIntent(Intent(this, TorrentListActivity::class.java))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
        clearLaunchIntent()
    }

    private fun handleExternalUri(uri: Uri) {
        val scheme = uri.scheme
        if (scheme == "transsync") {
            val rawTargetUrl = uri.getQueryParameter("url")
                ?: uri.getQueryParameter("link")
                ?: uri.toString().substringAfter("url=", "").substringBefore("&")
            val targetUrl = if (rawTargetUrl.isNotBlank()) {
                try {
                    java.net.URLDecoder.decode(rawTargetUrl, "UTF-8")
                } catch (_: Exception) {
                    rawTargetUrl
                }
            } else ""

            if (targetUrl.isNotBlank()) {
                showAddTorrentDialog(initialUrl = targetUrl)
            }
            return
        }

        val isMagnetOrHttp = (scheme == "magnet") || (scheme == "http") || (scheme == "https")
        if (isMagnetOrHttp) {
            showAddTorrentDialog(initialUrl = uri.toString())
        } else if ((scheme == "file") || (scheme == "content")) {
            val fileName = uri.path?.lowercase()
            val isTorrentFile = (fileName?.endsWith(".torrent") == true) || (contentResolver.getType(uri) == "application/x-bittorrent")
            if (isTorrentFile) {
                showAddTorrentDialog(initialFileUri = uri)
            } else {
                showAddTorrentDialog(initialUrl = uri.toString())
            }
        }
    }

    private fun handleSharedText(text: String) {
        val trimmed = text.trim()
        val urlRegex = """(https?|magnet):\S+""".toRegex(RegexOption.IGNORE_CASE)
        val match = urlRegex.find(trimmed)
        val url = match?.value ?: trimmed

        showAddTorrentDialog(initialUrl = url)
    }

    private fun showAddTorrentDialog(initialUrl: String? = null, initialFileUri: Uri? = null) {
        initialUrl?.let { initialUrlForAdd = it }
        initialFileUri?.let { selectedFileUriForAdd = it }
        showAddTorrentState = true
    }

    private fun setupStatusBar() = AppWindowUtils.applyEdgeToEdge(this)
}
