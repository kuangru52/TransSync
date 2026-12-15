package com.kuangru52.transsync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 凭据指纹的行为约束：稳定、可区分、且绝不能把密码带出去。
 */
class CredentialKeyTest {

    @Test fun sameCredentialsProduceSameKey() {
        assertEquals(
            CredentialKey.of("admin", "s3cret"),
            CredentialKey.of("admin", "s3cret"),
        )
    }

    @Test fun changedPasswordProducesDifferentKey() {
        assertNotEquals(
            CredentialKey.of("admin", "s3cret"),
            CredentialKey.of("admin", "s3cret2"),
        )
    }

    @Test fun userIsPartOfTheKey() {
        assertNotEquals(
            CredentialKey.of("admin", "s3cret"),
            CredentialKey.of("admin2", "s3cret"),
        )
    }

    @Test fun keyNeverLeaksPlaintext() {
        val key = CredentialKey.of("admin", "s3cret")
        assertFalse(key.contains("admin"))
        assertFalse(key.contains("s3cret"))
        assertEquals(16, key.length)
        assertTrue(key.all { it in "0123456789abcdef" })
    }

    @Test fun anonymousCredentialsProduceEmptyKey() {
        assertEquals("", CredentialKey.of("", ""))
    }
}
