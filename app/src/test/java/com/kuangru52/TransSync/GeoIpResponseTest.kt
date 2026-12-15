package com.kuangru52.transsync

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * GeoIP 返回体的解析契约。
 *
 * 这个查询曾经在 release 包里必崩（ClassCastException）：模型是 private，只通过泛型参数
 * 被引用，R8 把它合并掉之后 Retrofit 拿不到真实类型，Gson 解析成 LinkedTreeMap，回调里
 * 强转就炸。现在改成显式 `IpWhoResponse::class.java` 解析，字段名靠 [com.google.gson.annotations.SerializedName]
 * 固定。这组用例锁住"字段名对得上、声明在混淆后仍能取到值"。
 */
class GeoIpResponseTest {
    private val gson = Gson()

    @Test
    fun parsesCountryCodeFromSuccessPayload() {
        val parsed = gson.fromJson("""{"success":true,"country_code":"JP"}""", IpWhoResponse::class.java)
        assertTrue(parsed.success)
        assertEquals("JP", parsed.countryCode)
    }

    @Test
    fun parsesFailurePayloadWithoutCountryCode() {
        val parsed = gson.fromJson(
            """{"success":false,"message":"invalid IP address"}""",
            IpWhoResponse::class.java,
        )
        assertFalse(parsed.success)
        assertNull(parsed.countryCode)
    }

    @Test
    fun toleratesUnknownExtraFields() {
        val parsed = gson.fromJson(
            """{"success":true,"country_code":"US","country":"United States","flag":{"emoji":"🇺🇸"}}""",
            IpWhoResponse::class.java,
        )
        assertEquals("US", parsed.countryCode)
    }
}
