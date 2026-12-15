package com.kuangru52.transsync

import androidx.compose.runtime.Immutable

/**
 * Transmission RPC 传输协议数据模型 (TransmissionModels.kt)
 *
 * 【作用与功能】：
 * - 定义 Transmission RPC 规范下的标准 JSON 实体数据类；
 * - 包含 [RpcRequest]（方法与参数封装）、[RpcResponse]（响应体）、[Torrent]（种子完整属性实体）、[Tracker] 与 [TrackerStats] 等数据类。
 *
 * 【为什么全部标 @Immutable 且字段全部 val】：
 * Compose 只对"不可变"参数做跳过重组。这些模型原来带 var 字段（display* / status / trackerName）
 * 又被就地修改，编译器只能把它们当成随时会变，于是每 5 秒轮询一次，整屏卡片全部重组。
 * 现在预处理结果都通过 copy() 生成新实例，模型真正不可变，卡片才能在数据没变化时跳过重组。
 */
data class RpcRequest(
    val method: String,
    val arguments: Map<String, Any>? = null,
    val tag: Int? = null,
)

data class RpcResponse<T>(
    val result: String,
    val arguments: T,
    val tag: Int?,
)

data class TorrentListArguments(
    val torrents: List<Torrent>,
)

@Immutable
data class DrawerItemData(
    val count: Int = 0,
    val totalSize: Long = 0L,
)

@Immutable
data class Torrent(
    val id: Int = 0,
    val hash: String = "",
    val name: String = "",
    val status: Int = 0,
    val percentDone: Double = 0.0,
    val rateDownload: Long = 0,
    val rateUpload: Long = 0,
    val totalSize: Long = 0,
    val sizeWhenDone: Long = 0,
    val leftUntilDone: Long = 0,
    val error: Int = 0,
    val errorString: String = "",
    val addedDate: Long = 0,
    val doneDate: Long = 0,
    val activityDate: Long = 0,
    val secondsSeeding: Long = 0,
    val downloadedEver: Long = 0,
    val uploadedEver: Long = 0,
    val uploadRatio: Double = 0.0,
    val recheckProgress: Double = 0.0,
    val eta: Long? = null,
    val downloadDir: String? = null,
    val trackers: List<Tracker>? = null,
    val trackerStats: List<TrackerStats>? = null,
    val peers: List<Peer>? = null,
    val files: List<TorrentFile>? = null,
    val labels: List<String>? = null,

    // 预处理字段，由 TorrentListViewModel 通过 copy() 一次算好（displayStatusText / displayColor 从未被任何界面读取，已删除）
    val displaySize: String = "",
    val displayDownloadSpeed: String = "",
    val displayUploadSpeed: String = "",
    val displayStats: String = "",
    val displayProgress: Int = 0,
    val trackerName: String = "",
)

@Immutable
data class TorrentFile(
    val name: String = "",
    val length: Long = 0,
    val bytesCompleted: Long = 0,
)

@Immutable
data class TrackerStats(
    val announce: String = "",
    val seederCount: Int = 0,
    val leecherCount: Int = 0,
    val downloadCount: Int = 0,
    val hasScraped: Boolean = false,
    val lastScrapeResult: String = "",
)

@Immutable
data class Peer(
    val address: String = "",
    val clientName: String = "",
    val flagStr: String = "",
    val isUTP: Boolean = false,
    val rateToClient: Int = 0,
    val rateToPeer: Int = 0,
    val progress: Double = 0.0,
)

@Immutable
data class Tracker(
    val announce: String = "",
    val id: Int = 0,
    val scrape: String = "",
    val tier: Int = 0,
)
