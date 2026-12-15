package com.kuangru52.transsync

import java.security.KeyStore

/** Removes only TransSync's credential key when the user deletes all server data. */
internal object CredentialKeyManager {
    fun deleteKey() {
        CredentialCipher.clearKeyCache()
        runCatching {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (keyStore.containsAlias("transsync_server_credentials_v1")) {
                keyStore.deleteEntry("transsync_server_credentials_v1")
            }
        }
    }
}
