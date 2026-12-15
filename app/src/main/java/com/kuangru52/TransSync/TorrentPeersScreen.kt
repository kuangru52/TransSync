package com.kuangru52.transsync

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 节点 Peer 列表 Compose 界面 (TorrentPeersScreen.kt)
 *
 * 【作用与功能】：
 * 展示单个种子当前已连接的 Peer 节点列表界面，包含以下 UI 控件与交互：
 * 1. 下拉刷新框 ([PullToRefreshBox])：支持手势下拉触发重新汇报 (reannounce) 寻找更多节点；
 * 2. 节点列表卡片 ([LazyColumn])：展示节点 IP 地址、通过 [GeoIpService] 解析的国旗 Emoji、客户端 Client 名称、Flags 标志、下载进度与实时上下行速率。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TorrentPeersScreen(
    peers: List<Peer>,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = isSystemInDarkTheme()
    val palette = appPalette(isDark)
    val pullState = rememberPullToRefreshState()

    PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            state = pullState,
            indicator = {
                PullToRefreshDefaults.Indicator(
                    state = pullState,
                    isRefreshing = isRefreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    containerColor = palette.cardStrong,
                    color = palette.accent,
                )
            },
            modifier = modifier.fillMaxSize(),
        ) {
        if (peers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.peers_empty),
                    fontSize = 14.sp,
                    color = palette.textSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                contentPadding = PaddingValues(top = 64.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = peers,
                    key = { it.address },
                ) { peer ->
                    PeerCard(peer = peer, isDark = isDark)
                }
            }
        }
    }
}

@Composable
fun PeerCard(
    peer: Peer,
    isDark: Boolean,
) {
    val palette = appPalette(isDark)
    // 每张节点卡片按 IP 取稳定色：同一个节点刷新多少次都是同一个颜色，不会一闪一变。
    val peerVisual = remember(peer.address, isDark) { TrackerColors.of(peer.address, isDark) }
    val cardBgColor = remember(peer.address, isDark, palette.card) {
        TrackerColors.tintCard(palette.card, peer.address, isDark)
    }
    val cardBorderColor = remember(peer.address, isDark, palette.border) {
        TrackerColors.tintCardBorder(palette.border, peer.address, isDark)
    }
    val secondaryTextColor = palette.textSecondary

    val context = androidx.compose.ui.platform.LocalContext.current
    var countryEmoji by remember(peer.address) { mutableStateOf<String?>(null) }

    LaunchedEffect(peer.address) {
        GeoIpService.getCountryEmoji(context, peer.address) { emoji ->
            countryEmoji = emoji
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = cardBgColor,
        border = BorderStroke(1.dp, cardBorderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
        ) {
            // 1. 顶行：国旗 + IP 地址 + 尾部 Flags
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!countryEmoji.isNullOrEmpty()) {
                        Text(
                            text = countryEmoji!!,
                            fontSize = 18.sp,
                            modifier = Modifier.padding(end = 6.dp),
                        )
                    }
                    Text(
                        text = peer.address,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = peerVisual.text,
                    )
                }

                if (peer.flagStr.isNotEmpty()) {
                    Text(
                        text = peer.flagStr,
                        fontSize = 11.sp,
                        color = secondaryTextColor,
                    )
                }
            }

            Spacer(modifier = Modifier.height(2.dp))

            // 2. 中行：客户端名称
            Text(
                text = peer.clientName.ifEmpty { stringResource(R.string.peer_unknown_client) },
                fontSize = 12.sp,
                color = secondaryTextColor,
            )

            Spacer(modifier = Modifier.height(4.dp))

            // 3. 底行：进度 + 下载/上传速度
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.peer_progress, "${(peer.progress * 100).toInt()}%"),
                    fontSize = 11.sp,
                    color = MetricColors.progress(peer.progress.toFloat(), isDark),
                    modifier = Modifier.weight(1f),
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "↓ ${FormatUtils.formatSpeed(peer.rateToClient.toDouble())}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.statusDownloading,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "↑ ${FormatUtils.formatSpeed(peer.rateToPeer.toDouble())}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.statusSeeding,
                    )
                }
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview(showBackground = true)
@Composable
fun TorrentPeersScreenPreview() {
    MaterialTheme {
        TorrentPeersScreen(
            peers = listOf(
                Peer(
                address = "127.0.0.1:51413",
                clientName = "Transmission 4.0.0",
                flagStr = "T I U",
                progress = 1.0,
                rateToClient = 102400,
                rateToPeer = 51200,
            ),
            ),
            isRefreshing = false,
            onRefresh = {},
        )
    }
}
