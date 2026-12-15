# TransSync R8 规则
#
# 这里的模型类是 Gson 反射解析的目标：字段名必须保留、字段不能被裁掉，
# 否则 release 包里 JSON 解析会静默返回 null（debug 正常，只有 release 崩）。
-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

# Transmission RPC 与 qBittorrent Web API 的数据实体
-keep class com.kuangru52.transsync.RpcRequest { *; }
-keep class com.kuangru52.transsync.RpcResponse { *; }
-keep class com.kuangru52.transsync.TorrentListArguments { *; }
-keep class com.kuangru52.transsync.Torrent { *; }
-keep class com.kuangru52.transsync.TorrentFile { *; }
-keep class com.kuangru52.transsync.Tracker { *; }
-keep class com.kuangru52.transsync.TrackerStats { *; }
-keep class com.kuangru52.transsync.Peer { *; }
-keep class com.kuangru52.transsync.Qbit* { *; }

# GeoIP 查询（private 接口 + private 返回体）：这两个类只通过泛型参数/签名被引用，
# 曾经被 R8 合并掉，Retrofit 拿不到真实泛型 → Gson 解析成 LinkedTreeMap → 回调强转
# ClassCastException 闪退（进入详情/节点页几秒后必崩）。代码已改成显式类型解析，这里再兜一层。
-keep,allowobfuscation interface com.kuangru52.transsync.IpWhoApi
-keep class com.kuangru52.transsync.IpWhoResponse { <fields>; }

# Retrofit 服务接口靠泛型签名 + 注解工作
-keep,allowobfuscation interface com.kuangru52.transsync.*ApiService
-keep,allowobfuscation interface com.kuangru52.transsync.*Service
-keep,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# OkHttp / Retrofit 的可选依赖，缺失时不要报错
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
