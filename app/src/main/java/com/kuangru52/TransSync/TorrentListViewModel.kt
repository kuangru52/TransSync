package com.kuangru52.transsync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 种子列表业务数据 ViewModel (TorrentListViewModel.kt)
 *
 * 【作用与功能】：
 * 全应用最核心的 ViewModel，管理种子列表全量数据状态与异步 RPC 交互：
 * 1. 状态 LiveData：暴露种子列表 ([torrents])、抽屉分类计数 ([drawerData])、Tracker 节点统计 ([trackerData])、磁盘剩余空间 ([freeSpace])、实时总速率与限速状态；
 * 2. 统一 RPC 调配：双向对接 Transmission RPC 协议与 qBittorrent Web API 协议，自动处理认证与数据提取；
 * 3. 批处理动作：提供种子开始/暂停/删除/重命名/修改保存路径/校验数据/重新汇报等全量批处理函数。
 */
class TorrentListViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val BASE_POLL_DELAY_MS = 5_000L
        private const val MAX_POLL_DELAY_MS = 60_000L
    }

    /**
     * 页面/弹窗传进来的服务器地址与账号可能是空串（表示"用当前活动的那个"）。
     * 这里做唯一的回落，8 个 RPC 方法原来各自抄了一模一样的四行。
     */
    private data class ResolvedCredentials(val server: ServerConfig?, val url: String, val user: String, val pass: String)

    private fun resolveCredentials(rpcUrl: String, user: String, pass: String): ResolvedCredentials {
        val server = ServerManager.getActiveServer(getApplication())
        return ResolvedCredentials(
            server = server,
            url = rpcUrl.ifEmpty { server?.rpcUrl ?: "" },
            user = user.ifEmpty { server?.user ?: "" },
            pass = pass.ifEmpty { server?.pass ?: "" },
        )
    }

    // 上一次已经提示过的错误：同样的错误不重复弹 Toast（断网时每轮都弹一次很吵）
    private var lastNotifiedError: String? = null

    private val _torrents = MutableLiveData<List<Torrent>>(emptyList())
    val torrents: LiveData<List<Torrent>> = _torrents

    private val _drawerData = MutableLiveData<Map<String, DrawerItemData>>(emptyMap())
    val drawerData: LiveData<Map<String, DrawerItemData>> = _drawerData

    private val _trackerData = MutableLiveData<Map<String, Int>>(emptyMap())
    val trackerData: LiveData<Map<String, Int>> = _trackerData

    private val _freeSpace = MutableLiveData("--")
    val freeSpace: LiveData<String> = _freeSpace

    private val _isLoading = MutableLiveData(false)
    val isLoading: LiveData<Boolean> = _isLoading

    private val _refreshError = MutableLiveData<String?>(null)
    val refreshError: LiveData<String?> = _refreshError

    private val _totalDownloadSpeed = MutableLiveData("0 B/s")
    val totalDownloadSpeed: LiveData<String> = _totalDownloadSpeed

    private val _totalUploadSpeed = MutableLiveData("0 B/s")
    val totalUploadSpeed: LiveData<String> = _totalUploadSpeed

    private val _totalSize = MutableLiveData(0L)
    val totalSize: LiveData<Long> = _totalSize

    private val pendingStatusLocks = ConcurrentHashMap<Int, Pair<Int, Long>>()

    private val _altSpeedEnabled = MutableLiveData(false)
    val altSpeedEnabled: LiveData<Boolean> = _altSpeedEnabled

    private val _isTrackerBlurEnabled = MutableLiveData(false)
    val isTrackerBlurEnabled: LiveData<Boolean> = _isTrackerBlurEnabled

    private val _revealedTrackerNames = MutableLiveData<Set<String>>(emptySet())
    val revealedTrackerNames: LiveData<Set<String>> = _revealedTrackerNames

    private var allTorrentsRaw: List<Torrent> = emptyList()
    private var displayedServerId: String? = null
    private var currentFilter: String = "All"
    private var searchQuery: String = ""

    /** 供界面区分"当前筛选没匹配到"和"服务器上真的没有任务" */
    val currentFilterForUi: String get() = currentFilter
    val currentSearchQuery: String get() = searchQuery

    /** 轮询间隔：正常 5 秒；连续失败时指数退避，避免慢服务器/断网时每 5 秒重试一次还弹一次 Toast。 */
    @Volatile
    var pollDelayMs: Long = BASE_POLL_DELAY_MS
        private set

    // 每次刷新递增版本号：旧服务器/旧刷新请求即使晚返回，也不能覆盖新状态。
    private val refreshGeneration = AtomicLong(0L)
    private val torrentRepository = TorrentRepository()
    private val torrentActionRepository = TorrentActionRepository()
    private val actionRequests = java.util.concurrent.CopyOnWriteArrayList<TorrentRepository.RequestHandle>()
    private var torrentsRefreshRequest: TorrentRepository.RequestHandle? = null
    private var freeSpaceRequest: TorrentRepository.RequestHandle? = null
    private val activeTorrentsLastSeen = ConcurrentHashMap<Int, Long>()
    private var processingJob: Job? = null

    @Synchronized
    private fun beginRefresh(): Long {
        val generation = refreshGeneration.incrementAndGet()
        torrentsRefreshRequest?.cancel()
        freeSpaceRequest?.cancel()
        freeSpaceRequest = null
        processingJob?.cancel()
        torrentsRefreshRequest = null
        return generation
    }

    private fun isCurrentRefresh(generation: Long): Boolean =
        refreshGeneration.get() == generation

    private fun normalizeServerUrl(url: String): String = url.trim().trimEnd('/').lowercase(Locale.ROOT)

    @Suppress("unused")
    fun toggleTrackerBlur() {
        val current = _isTrackerBlurEnabled.value ?: false
        val newValue = !current
        _isTrackerBlurEnabled.value = newValue
        SettingsManager.setPrivacyMode(getApplication(), newValue)
    }

    fun revealTracker(trackerName: String) {
        val currentSet = _revealedTrackerNames.value ?: emptySet()
        _revealedTrackerNames.value = currentSet + trackerName
    }

    @Suppress("unused")
    fun clearRevealedTrackers() {
        _revealedTrackerNames.value = emptySet()
    }

    fun setFilter(filter: String) {
        currentFilter = filter
        applyFilterAndSearch()
    }

    fun setSearchQuery(query: String) {
        searchQuery = query
        applyFilterAndSearch()
    }

    @Suppress("unused")
    fun switchServer(server: ServerConfig) {
        actionRequests.forEach { it.cancel() }
        actionRequests.clear()
        ServerManager.setActiveServer(getApplication(), server.id)
        pendingStatusLocks.clear()
        activeTorrentsLastSeen.clear()
        allTorrentsRaw = emptyList()
        displayedServerId = null
        _torrents.value = emptyList()
        _isLoading.value = false
        TransmissionClient.clearCache()
        QBittorrentClient.clearCache()
        torrentRepository.clearListCache()
        refreshTorrents()
    }

    @Suppress("unused")
    fun clearAndRefreshTorrents(rpcUrl: String, user: String, pass: String) {
        actionRequests.forEach { it.cancel() }
        actionRequests.clear()
        pendingStatusLocks.clear()
        activeTorrentsLastSeen.clear()
        allTorrentsRaw = emptyList()
        displayedServerId = null
        _torrents.value = emptyList()
        _isLoading.value = false
        refreshTorrents(rpcUrl, user, pass)
    }

    fun refreshTorrents(rpcUrl: String = "", user: String = "", pass: String = "") {
        _isTrackerBlurEnabled.value = SettingsManager.isPrivacyMode(getApplication())
        val activeServer = ServerManager.getActiveServer(getApplication()) ?: return

        // 多服务器之间的整数 torrent ID 可能重复，服务器切换时必须清空上一台服务器的列表和辅助状态。
        val serverChanged = displayedServerId != activeServer.id
        if (serverChanged) {
            displayedServerId = activeServer.id
            pendingStatusLocks.clear()
            activeTorrentsLastSeen.clear()
            allTorrentsRaw = emptyList()
            _torrents.value = emptyList()
            _drawerData.value = emptyMap()
            _trackerData.value = emptyMap()
            _freeSpace.value = "--"
            _totalDownloadSpeed.value = "0 B/s"
            _totalUploadSpeed.value = "0 B/s"
            _altSpeedEnabled.value = false
        }

        val effectiveUrl = rpcUrl.ifEmpty { activeServer.rpcUrl }
        val effectiveUser = user.ifEmpty { activeServer.user }
        val effectivePass = pass.ifEmpty { activeServer.pass }
        if (effectiveUrl.isEmpty()) return

        // 忽略来自上一台服务器的迟到刷新触发，避免用旧地址配合当前服务器类型发请求。
        if (rpcUrl.isNotBlank() && normalizeServerUrl(effectiveUrl) != normalizeServerUrl(activeServer.rpcUrl)) {
            beginRefresh()
            _isLoading.value = false
            return
        }

        // Activity 每 5 秒轮询一次：若当前请求或列表计算尚未结束，合并本次刷新，避免慢服务器被连续取消。
        if (!serverChanged && (_isLoading.value == true || processingJob?.isActive == true)) return

        val generation = beginRefresh()
        _isLoading.value = true

        torrentsRefreshRequest = torrentRepository.fetchTorrents(
            server = activeServer.copy(rpcUrl = effectiveUrl),
            username = effectiveUser,
            password = effectivePass,
            callback = object : TorrentRepository.Callback {
                override fun onSuccess(result: TorrentRepository.TorrentListResult) {
                    if (!isCurrentRefresh(generation)) return
                    _isLoading.postValue(false)
                    // 恢复：清掉错误、退出退避，界面也能从"加载失败"切回正常空列表
                    lastNotifiedError = null
                    pollDelayMs = BASE_POLL_DELAY_MS
                    if (_refreshError.value != null) _refreshError.postValue(null)
                    processTorrentsAsync(result.torrents, generation)
                    if (activeServer.clientType == ServerConfig.CLIENT_TRANSMISSION) {
                        updateFreeSpace(
                            effectiveUrl, effectiveUser, effectivePass, generation,
                            result.torrents.firstOrNull()?.downloadDir,
                        )
                        checkAltSpeedStatus(effectiveUrl, effectiveUser, effectivePass, generation)
                    } else if (activeServer.clientType == ServerConfig.CLIENT_QBITTORRENT) {
                        cacheQbittorrentDefaultDir(effectiveUrl, effectiveUser, effectivePass)
                        updateFreeSpace(effectiveUrl, effectiveUser, effectivePass, generation)
                    }
                }

                override fun onTransferSpeeds(speeds: TorrentRepository.TransferSpeeds) {
                    if (!isCurrentRefresh(generation)) return
                    _totalDownloadSpeed.postValue(FormatUtils.formatSpeed(speeds.downloadBytesPerSecond))
                    _totalUploadSpeed.postValue(FormatUtils.formatSpeed(speeds.uploadBytesPerSecond))
                }

                override fun onError(error: AppError) {
                    if (!isCurrentRefresh(generation)) return
                    _isLoading.postValue(false)
                    // 失败退避：5s -> 10s -> 20s -> 40s -> 60s，避免断网时每 5 秒重试一次
                    pollDelayMs = (pollDelayMs * 2).coerceAtMost(MAX_POLL_DELAY_MS)
                    // 只在语言层解析一次：仓库层给的是资源 + 参数，去重也按解析后的文案比较
                    val message = error.text(getApplication())
                    // 同一条错误只提示一次，界面上的错误态仍然保持
                    if (message != lastNotifiedError) {
                        lastNotifiedError = message
                        _refreshError.postValue(message)
                    }
                }
            },
        )
    }

    private fun processTorrentsAsync(list: List<Torrent>?, generation: Long) {
        processingJob?.cancel()
        val snapshot = list?.map { it.copy() } ?: emptyList()
        processingJob = viewModelScope.launch(Dispatchers.Default) {
            if (!isCurrentRefresh(generation)) return@launch

            val currentTime = System.currentTimeMillis()
            var totalDown = 0.0
            var totalUp = 0.0

            val trackerMap = mutableMapOf<String, Int>()
            var allCount = 0; var allSize = 0L
            var downCount = 0; var downSize = 0L
            var seedCount = 0; var seedSize = 0L
            var pausedCount = 0; var pausedSize = 0L
            var activeCount = 0; var activeSize = 0L
            var inactiveCount = 0; var inactiveSize = 0L
            var errorCount = 0; var errorSize = 0L

            val customTrackerMappings = SettingsManager.getCustomTrackerMappings(getApplication())

            // 预处理结果全部通过 copy() 生成新实例：模型保持不可变，Compose 才能在数据未变化时跳过重组。
            val prepared = ArrayList<Torrent>(snapshot.size)

            snapshot.forEach { raw ->
                if (!isCurrentRefresh(generation)) return@launch
                totalDown += raw.rateDownload
                totalUp += raw.rateUpload

                if ((raw.rateDownload > 0) || (raw.rateUpload > 0)) {
                    activeTorrentsLastSeen[raw.id] = currentTime
                }

                val firstTrackerUrl = raw.trackers?.firstOrNull()?.announce
                val mappedTrackerName = if (!firstTrackerUrl.isNullOrEmpty()) {
                    TrackerUtils.getTrackerNameFromUrl(firstTrackerUrl, customTrackerMappings) ?: ""
                } else ""

                if (mappedTrackerName.isNotEmpty()) {
                    trackerMap[mappedTrackerName] = (trackerMap[mappedTrackerName] ?: 0) + 1
                }

                // 极速无缝体验：判定 4.5 秒状态锁，仅锁定播放/暂停按钮图标状态，进度条与数据全量保留真实实时计算结果！
                var effectiveStatus = raw.status
                val lock = pendingStatusLocks[raw.id]
                if (lock != null) {
                    val (lockedStatus, expireTime) = lock
                    if (currentTime < expireTime) {
                        val isServerStatusMatching = when (lockedStatus) {
                            0 -> raw.status == 0
                            4 -> ((raw.status == 3) || (raw.status == 4) || (raw.status == 5) || (raw.status == 6))
                            else -> raw.status == lockedStatus
                        }
                        if (isServerStatusMatching) {
                            pendingStatusLocks.remove(raw.id)
                        } else {
                            effectiveStatus = lockedStatus
                        }
                    } else {
                        pendingStatusLocks.remove(raw.id)
                    }
                }

                val sizeStr = FormatUtils.formatSize(raw.totalSize)
                val torrent = raw.copy(
                    status = effectiveStatus,
                    displayDownloadSpeed = "${FormatUtils.formatSpeed(raw.rateDownload.toDouble())}\u00A0↓",
                    displayUploadSpeed = "${FormatUtils.formatSpeed(raw.rateUpload.toDouble())}\u00A0↑",
                    displayProgress = if ((raw.status == 1) || (raw.status == 2)) {
                        (raw.recheckProgress * 1000).toInt()
                    } else {
                        (raw.percentDone * 1000).toInt()
                    },
                    displaySize = if (raw.percentDone >= 1.0) {
                        sizeStr
                    } else {
                        "${FormatUtils.formatSize(raw.downloadedEver)} / $sizeStr"
                    },
                    displayStats = "${FormatUtils.formatSize(raw.uploadedEver)} (${getApplication<Application>().getString(R.string.label_share_ratio, String.format(Locale.US, "%.2f", raw.uploadRatio))})",
                    trackerName = mappedTrackerName,
                )
                prepared += torrent

                allCount++; allSize += torrent.totalSize
                val isError = (torrent.error != 0) || (torrent.errorString.isNotEmpty() && !torrent.errorString.contains("none", ignoreCase = true))
                val isDownloading = (torrent.status == 3) || (torrent.status == 4)
                val isSeeding = (torrent.status == 5) || (torrent.status == 6)
                val isPaused = torrent.status == 0

                if (isDownloading) { downCount++; downSize += torrent.totalSize }
                if (isSeeding) { seedCount++; seedSize += torrent.totalSize }
                if (isPaused) { pausedCount++; pausedSize += torrent.totalSize }

                val lastSeen = activeTorrentsLastSeen[torrent.id] ?: 0L
                val isActive = (currentTime - lastSeen) <= 10000L
                if (isActive) { activeCount++; activeSize += torrent.totalSize }
                else { inactiveCount++; inactiveSize += torrent.totalSize }

                if (isError) { errorCount++; errorSize += torrent.totalSize }
            }

            if (!isCurrentRefresh(generation)) return@launch
            val currentTorrentIds = prepared.mapTo(HashSet()) { it.id }
            // 长期运行时清理已经不存在的种子状态，避免辅助状态表无限增长。
            activeTorrentsLastSeen.keys.retainAll(currentTorrentIds)
            pendingStatusLocks.keys.retainAll(currentTorrentIds)

            val newDrawerData = mapOf(
                "All" to DrawerItemData(allCount, allSize),
                "Downloading" to DrawerItemData(downCount, downSize),
                "Seeding" to DrawerItemData(seedCount, seedSize),
                "Paused" to DrawerItemData(pausedCount, pausedSize),
                "Active" to DrawerItemData(activeCount, activeSize),
                "Inactive" to DrawerItemData(inactiveCount, inactiveSize),
                "Error" to DrawerItemData(errorCount, errorSize)
            )

            withContext(Dispatchers.Main.immediate) {
                if (!isCurrentRefresh(generation)) return@withContext
                allTorrentsRaw = prepared
                _totalDownloadSpeed.value = FormatUtils.formatSpeed(totalDown)
                _totalUploadSpeed.value = FormatUtils.formatSpeed(totalUp)
                _drawerData.value = newDrawerData
                _trackerData.value = trackerMap
                applyFilterAndSearch()
            }
        }
    }

    private fun applyFilterAndSearch() {
        val filtered = TorrentListAlgorithms.filterAndSort(
            source = allTorrentsRaw,
            filter = currentFilter,
            query = searchQuery,
            activeLastSeen = activeTorrentsLastSeen,
            now = System.currentTimeMillis(),
        )
        _totalSize.value = filtered.sumOf { it.totalSize }
        _torrents.value = filtered
    }

    private var lastQbDefaultDirSync = 0L

    /**
     * qBittorrent 没有 session-get，默认保存路径要单独问 [QBittorrentApiService.getDefaultSavePath]。
     * 结果按服务器缓存下来，供添加弹窗预填，顺带避免每个轮询周期都多发一次请求。
     */
    private fun cacheQbittorrentDefaultDir(rpcUrl: String, user: String, pass: String) {
        if (rpcUrl.isBlank()) return
        val now = System.currentTimeMillis()
        if ((DownloadDirManager.getDefaultDir(getApplication()) != null) &&
            (now - lastQbDefaultDirSync < TimeUnit.MINUTES.toMillis(10))
        ) {
            return
        }
        lastQbDefaultDirSync = now
        val service = QBittorrentClient.getService(rpcUrl)
        QbitAuthenticatedRequest.authenticate(
            service, user, pass,
            onAuthenticated = {
                service.getDefaultSavePath().enqueue(object : Callback<String> {
                    override fun onResponse(call: Call<String>, response: Response<String>) {
                        val dir = response.body()?.trim().orEmpty()
                        if (response.isSuccessful && dir.startsWith("/")) {
                            DownloadDirManager.saveDefaultDir(getApplication(), dir)
                        }
                    }

                    override fun onFailure(call: Call<String>, t: Throwable) {}
                })
            },
            onFailure = {},
        )
    }

    private var lastQbFreeSpaceSync = 0L
    private val qbFreeSpaceIntervalMs = 15 * 1000L

    private fun updateFreeSpace(
        rpcUrl: String,
        user: String,
        pass: String,
        generation: Long? = null,
        responseDownloadDir: String? = null,
    ) {
        val activeServer = ServerManager.getActiveServer(getApplication()) ?: return
        val isTransmission = activeServer.clientType == ServerConfig.CLIENT_TRANSMISSION
        val isQbittorrent = activeServer.clientType == ServerConfig.CLIENT_QBITTORRENT
        if ((!isTransmission) && (!isQbittorrent)) {
            freeSpaceRequest?.cancel()
            freeSpaceRequest = null
            _freeSpace.postValue("--")
            return
        }
        val effectiveUrl = rpcUrl.ifBlank { activeServer.rpcUrl }
        if (effectiveUrl.isBlank()) return

        // qBittorrent 的可用空间与具体目录无关，而且变化不快，没必要每 5 秒拖一次主数据。
        if (isQbittorrent) {
            val now = System.currentTimeMillis()
            if (now - lastQbFreeSpaceSync < qbFreeSpaceIntervalMs) return
            lastQbFreeSpaceSync = now
        }

        // 不要凭空假设一个路径：目录未知就不查，让界面显示 "--"，
        // 否则会对服务器上不存在的目录发 free-space，返回 0 B 误导用户。
        val downloadDir = if (isTransmission) {
            responseDownloadDir?.takeIf { it.isNotBlank() }
                ?: DownloadDirManager.getDefaultDir(getApplication(), activeServer.id)
                ?: allTorrentsRaw.firstOrNull()?.downloadDir?.takeIf { it.isNotBlank() }
        } else {
            ""
        }
        if (isTransmission && downloadDir.isNullOrBlank()) {
            freeSpaceRequest?.cancel()
            freeSpaceRequest = null
            _freeSpace.postValue("--")
            return
        }
        freeSpaceRequest?.cancel()
        freeSpaceRequest = DiskSpaceRepository().fetch(
            activeServer.copy(rpcUrl = effectiveUrl), user.ifBlank { activeServer.user },
            pass.ifBlank { activeServer.pass }, downloadDir.orEmpty(),
            object : DiskSpaceRepository.Callback {
                override fun onResult(sizeBytes: Long?) {
                    if (generation != null && !isCurrentRefresh(generation)) return
                    _freeSpace.postValue(sizeBytes?.let { FormatUtils.formatSize(it) } ?: "--")
                }
            },
        )
    }

    private var lastAltSpeedSync = 0L
    private val altSpeedSyncIntervalMs = 20 * 1000L

    private fun checkAltSpeedStatus(
        rpcUrl: String,
        user: String,
        pass: String,
        generation: Long? = null,
        force: Boolean = false,
    ) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)
        if (effectiveUrl.isEmpty()) return

        // 限速开关不是高频信息，每轮轮询都问一次纯属浪费；只有用户刚切换过才强制刷新。
        val now = System.currentTimeMillis()
        if (!force && (now - lastAltSpeedSync < altSpeedSyncIntervalMs)) return
        lastAltSpeedSync = now

        if (activeServer?.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val qbitService = QBittorrentClient.getService(effectiveUrl)
            val fetchSpeedMode = {
                qbitService.getSpeedLimitsMode().enqueue(
                    object : Callback<String> {
                        override fun onResponse(call: Call<String>, response: Response<String>) {
                            if (generation != null && !isCurrentRefresh(generation)) return
                            if (response.isSuccessful) {
                                val body = response.body()?.trim() ?: "0"
                                _altSpeedEnabled.postValue(body == "1")
                            }
                        }
                        override fun onFailure(call: Call<String>, t: Throwable) {}
                    }
                )
            }

            QbitAuthenticatedRequest.authenticate(
                qbitService, effectiveUser, effectivePass,
                onAuthenticated = {
                    if (generation == null || isCurrentRefresh(generation)) fetchSpeedMode()
                },
                onFailure = { _ -> _isLoading.postValue(false) }
            )
            return
        }

        val service = TransmissionClient.getService(effectiveUrl, effectiveUser, effectivePass)
        service.rpc(effectiveUrl, null, RpcRequest("session-get", null))
            .enqueue(object : Callback<RpcResponse<Map<String, Any>>> {
                override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                    if (generation != null && !isCurrentRefresh(generation)) return
                    if (response.isSuccessful) {
                        val args = response.body()?.arguments
                        val enabled = (args?.get("alt-speed-enabled") as? Boolean) ?: false
                        _altSpeedEnabled.postValue(enabled)
                        // 顺手把服务器真实的默认下载目录缓存下来，供添加弹窗预填与空间查询使用。
                        (args?.get("download-dir") as? String)?.let { dir ->
                            if (dir.isNotBlank()) {
                                DownloadDirManager.saveDefaultDir(getApplication(), dir, activeServer?.id)
                            }
                        }
                    }
                }
                override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {}
            })
    }

    fun toggleAltSpeedLimits(rpcUrl: String, user: String, pass: String) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)
        if (effectiveUrl.isEmpty()) return

        val currentlyEnabled = _altSpeedEnabled.value ?: false

        if (activeServer?.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val qbitService = QBittorrentClient.getService(effectiveUrl)
            val doToggle = {
                qbitService.toggleSpeedLimitsMode().enqueue(object : Callback<String> {
                    override fun onResponse(call: Call<String>, response: Response<String>) {
                        if ((response.isSuccessful) || (response.code() == 200)) {
                            _altSpeedEnabled.postValue(!currentlyEnabled)
                        } else {
                            checkAltSpeedStatus(effectiveUrl, effectiveUser, effectivePass, force = true)
                        }
                    }
                    override fun onFailure(call: Call<String>, t: Throwable) {
                        checkAltSpeedStatus(effectiveUrl, effectiveUser, effectivePass, force = true)
                    }
                })
            }

            QbitAuthenticatedRequest.authenticate(
                qbitService, effectiveUser, effectivePass,
                onAuthenticated = { doToggle() },
                onFailure = { _ -> checkAltSpeedStatus(effectiveUrl, effectiveUser, effectivePass, force = true) }
            )
            return
        }

        val service = TransmissionClient.getService(effectiveUrl, effectiveUser, effectivePass)
        service.rpc(effectiveUrl, null, RpcRequest("session-set", mapOf("alt-speed-enabled" to !currentlyEnabled)))
            .enqueue(object : Callback<RpcResponse<Map<String, Any>>> {
                override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                    if (response.isSuccessful) {
                        _altSpeedEnabled.postValue(!currentlyEnabled)
                    }
                }
                override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {}
            })
    }

    fun toggleTorrentStatus(rpcUrl: String, user: String, pass: String, torrent: Torrent) {
        val isCurrentlyPaused = torrent.status == 0
        if (isCurrentlyPaused) {
            startTorrents(rpcUrl, user, pass, listOf(torrent.id))
        } else {
            stopTorrents(rpcUrl, user, pass, listOf(torrent.id))
        }
    }

    fun startTorrents(rpcUrl: String, user: String, pass: String, ids: List<Int>) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)

        val currentTime = System.currentTimeMillis()
        val lockExpireTime = currentTime + 4500L // 锁定 4.5 秒，保护用户开始操作不受服务器延迟冲刷
        ids.forEach { id ->
            pendingStatusLocks[id] = Pair(4, lockExpireTime)
        }

        val currentList = _torrents.value ?: emptyList()
        val updatedList = currentList.map {
            if (ids.contains(it.id)) it.copy(status = 4) else it
        }
        _torrents.value = updatedList

        performBatchAction(effectiveUrl, effectiveUser, effectivePass, "torrent-start", ids)
    }

    fun stopTorrents(rpcUrl: String, user: String, pass: String, ids: List<Int>) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)

        val currentTime = System.currentTimeMillis()
        val lockExpireTime = currentTime + 4500L // 锁定 4.5 秒，保护用户暂停操作不受服务器延迟冲刷
        ids.forEach { id ->
            pendingStatusLocks[id] = Pair(0, lockExpireTime)
        }

        val currentList = _torrents.value ?: emptyList()
        val updatedList = currentList.map {
            if (ids.contains(it.id)) it.copy(status = 0) else it
        }
        _torrents.value = updatedList

        performBatchAction(effectiveUrl, effectiveUser, effectivePass, "torrent-stop", ids)
    }

    fun verifyTorrents(rpcUrl: String, user: String, pass: String, ids: List<Int>) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)

        val currentList = _torrents.value ?: emptyList()
        val updatedList = currentList.map {
            if (ids.contains(it.id)) it.copy(status = 2) else it
        }
        _torrents.value = updatedList

        performBatchAction(effectiveUrl, effectiveUser, effectivePass, "torrent-verify", ids)
    }

    fun performBatchAction(rpcUrl: String, user: String, pass: String, method: String, ids: List<Int>, onSuccess: () -> Unit = {}) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)
        if (effectiveUrl.isBlank() || ids.isEmpty()) return
        val actionServerId = activeServer?.id

        var completed = false
        var requestHandle: TorrentRepository.RequestHandle? = null
        val createdHandle = torrentActionRepository.performBatchAction(
            server = activeServer,
            rpcUrl = effectiveUrl,
            username = effectiveUser,
            password = effectivePass,
            method = method,
            ids = ids,
            torrentsSnapshot = allTorrentsRaw.toList(),
            callback = object : TorrentActionRepository.Callback {
                override fun onComplete(success: Boolean, error: AppError?) {
                    completed = true
                    requestHandle?.let { actionRequests.remove(it) }
                    // 操作返回时如果用户已切换服务器，不再触发旧服务器刷新或旧页面回调。
                    val sameServer = ServerManager.getActiveServer(getApplication())?.id == actionServerId
                    if (sameServer) {
                        if (success) onSuccess()
                        // 即使操作失败也刷新一次，以服务器真实状态为准。
                        refreshTorrents(effectiveUrl, effectiveUser, effectivePass)
                        if (error != null) _refreshError.postValue(error.text(getApplication()))
                    }
                }
            },
        )
        requestHandle = createdHandle
        if (!completed) actionRequests.add(createdHandle)
    }

    @Suppress("unused")
    fun setLabels(rpcUrl: String, user: String, pass: String, ids: List<Int>, labels: List<String>, onSuccess: () -> Unit = {}) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)
        if (effectiveUrl.isEmpty()) return

        val service = TransmissionClient.getService(effectiveUrl, effectiveUser, effectivePass)
        service.rpc(effectiveUrl, null, RpcRequest("torrent-set", mapOf("ids" to ids, "labels" to labels)))
            .enqueue(object : Callback<RpcResponse<Map<String, Any>>> {
                override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                    if (response.isSuccessful && (response.body()?.result == "success")) {
                        onSuccess()
                        refreshTorrents(effectiveUrl, effectiveUser, effectivePass)
                    }
                }
                override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {}
            })
    }

    private var lastActionTime = 0L
    private val actionDebounceMs = 500L

    fun reannounceTorrents(rpcUrl: String, user: String, pass: String, ids: List<Int>, onSuccess: () -> Unit = {}) {
        val (activeServer, effectiveUrl, effectiveUser, effectivePass) = resolveCredentials(rpcUrl, user, pass)
        if (effectiveUrl.isEmpty()) return

        val currentTime = System.currentTimeMillis()
        if ((currentTime - lastActionTime) < actionDebounceMs) return
        lastActionTime = currentTime

        if (activeServer?.clientType == ServerConfig.CLIENT_QBITTORRENT) {
            val qbitService = QBittorrentClient.getService(effectiveUrl)
            val selectedHashes = TorrentActionRepository.resolveSelectedHashes(ids, allTorrentsRaw.toList())
            if (selectedHashes == null) {
                _refreshError.value = AppError(R.string.err_qb_ids_unresolved_reannounce).text(getApplication())
                return
            }
            val hashesStr = selectedHashes.joinToString("|")

            val doReannounce = {
                qbitService.reannounceTorrents(hashesStr).enqueue(
                    object : Callback<String> {
                        override fun onResponse(call: Call<String>, response: Response<String>) {
                            onSuccess()
                            refreshTorrents(effectiveUrl, effectiveUser, effectivePass)
                        }
                        override fun onFailure(call: Call<String>, t: Throwable) {
                            refreshTorrents(effectiveUrl, effectiveUser, effectivePass)
                        }
                    }
                )
            }

            QbitAuthenticatedRequest.authenticate(
                qbitService, effectiveUser, effectivePass,
                onAuthenticated = { doReannounce() },
                onFailure = { _ -> refreshTorrents(effectiveUrl, effectiveUser, effectivePass) }
            )
            return
        }

        val service = TransmissionClient.getService(effectiveUrl, effectiveUser, effectivePass)
        service.rpc(effectiveUrl, null, RpcRequest("torrent-reannounce", mapOf("ids" to ids))).enqueue(
            object : Callback<RpcResponse<Map<String, Any>>> {
                override fun onResponse(call: Call<RpcResponse<Map<String, Any>>>, response: Response<RpcResponse<Map<String, Any>>>) {
                    if (response.isSuccessful && (response.body()?.result == "success")) {
                        onSuccess()
                        refreshTorrents(effectiveUrl, effectiveUser, effectivePass)
                    }
                }
                override fun onFailure(call: Call<RpcResponse<Map<String, Any>>>, t: Throwable) {}
            })
    }


    override fun onCleared() {
        torrentsRefreshRequest?.cancel()
        freeSpaceRequest?.cancel()
        freeSpaceRequest = null
        processingJob?.cancel()
        actionRequests.forEach { it.cancel() }
        actionRequests.clear()
        super.onCleared()
    }

}
