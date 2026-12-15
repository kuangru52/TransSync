package com.kuangru52.transsync

import com.google.gson.Gson
import com.google.gson.JsonObject
import java.util.Locale

/**
 * qBittorrent 增量同步合并 (QbitSyncMerge.kt)
 *
 * 【要解决的问题】：`sync/maindata` 第一次给全量，之后只给"变化了字段"的种子。之前把这些
 * 变化字段直接叠进一棵常驻的 Gson `JsonObject` 树里，代价有两个：
 *
 * 1. 内存：2552 个种子各自一棵 JSON 树（几十个键 + 字符串），比强类型快照大好几倍；
 * 2. CPU：每 5 秒刷新都要对全部种子重新 `fromJson` 一遍，纯属重复劳动。
 *
 * 现在镜像里直接存 [QbitTorrentInfo]（只有 18 个字段的强类型快照）。合并时只把"这次真正
 * 变了的那几个种子"序列化出来、打上 patch、再反序列化，稳态下每轮只有几十个而非两千多个。
 *
 * 【另一个隐性 bug】：qB 的 patch 里通常不带 `hash`（hash 只是 map 的 key），而
 * `QbitTorrentInfo.hash` 是非空类型、Gson 走 Unsafe 反序列化时不会填默认值 —— 缺了 hash
 * 就会在映射阶段拿到 null。这里统一用 key 补上，保证每个快照都带 id。
 */
internal object QbitSyncMerge {

    /**
     * 把一次 `sync/maindata` 的变化叠加到 [mirror] 上（key 一律转小写）。
     *
     * @return 解析失败被跳过的种子数量；调用方应据此打一条警告，避免"种子凭空变少还查不到原因"。
     */
    fun apply(
        mirror: MutableMap<String, QbitTorrentInfo>,
        removed: List<String>?,
        patches: Map<String, JsonObject>?,
        gson: Gson,
    ): Int {
        removed?.forEach { mirror.remove(it.lowercase(Locale.ROOT)) }
        if (patches.isNullOrEmpty()) return 0

        var failed = 0
        patches.forEach { (hash, patch) ->
            val key = hash.lowercase(Locale.ROOT)
            val merged = merge(mirror[key], key, patch, gson)
            if (merged == null) {
                failed++
            } else {
                mirror[key] = merged
            }
        }
        return failed
    }

    /** 单个种子的合并；返回 null 表示这个 patch 无法解析（调用方保留旧快照）。 */
    fun merge(
        existing: QbitTorrentInfo?,
        key: String,
        patch: JsonObject,
        gson: Gson,
    ): QbitTorrentInfo? {
        val payload = if (existing == null) {
            patch
        } else {
            val tree = runCatching { gson.toJsonTree(existing).asJsonObject }.getOrNull() ?: return null
            patch.entrySet().forEach { (name, value) -> tree.add(name, value) }
            tree
        }
        if (!payload.has("hash") || payload.get("hash").isJsonNull) {
            payload.addProperty("hash", key.uppercase(Locale.ROOT))
        }
        return runCatching { gson.fromJson(payload, QbitTorrentInfo::class.java) }
            .getOrNull()
            ?.takeIf { !it.hash.isNullOrEmpty() }
    }
}
