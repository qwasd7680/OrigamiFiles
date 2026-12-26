package com.origami.files.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.io.File
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class ConnectionVault(directory: File) {
    private val record = stringPreferencesKey("connections.v1")
    private val store by lazy { PreferenceDataStoreFactory.create { File(directory, "remote.preferences_pb") } }

    @Volatile
    private var cachedKey: SecretKey? = null
    private val key: SecretKey
        get() = cachedKey ?: synchronized(this) {
            cachedKey ?: androidKey(ALIAS).also { cachedKey = it }
        }

    suspend fun reset() {
        store.edit { it.remove(record) }
        synchronized(this) { cachedKey = null }
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keys.deleteEntry(ALIAS)
    }

    fun connections(): Flow<List<SmbConnectionConfig>> {
        return store.data.map { prefs ->
            prefs[record]?.let { encoded ->
                SmbConnectionConfig.decodeList(decrypt(encoded, key))
            }.orEmpty()
        }.flowOn(Dispatchers.IO)
    }

    suspend fun migrate(raw: String) {
        store.edit { prefs ->
            val secret = key
            val existing = prefs[record]?.let { decrypt(it, secret) }
            if (existing == raw) return@edit
            // Preserve the newer vault records on repeated migrations from an older backup.
            val merged = (SmbConnectionConfig.decodeList(existing) + SmbConnectionConfig.decodeList(raw))
                .distinctBy { it.id }
            val encoded = SmbConnectionConfig.encodeList(merged)
            prefs[record] = encrypt(encoded, secret)
            check(decrypt(requireNotNull(prefs[record]), secret) == encoded) { AppStrings.get(R.string.err_conn_migration_failed) }
        }
    }

    suspend fun update(transform: (List<SmbConnectionConfig>) -> List<SmbConnectionConfig>) {
        store.edit { prefs ->
            val old = prefs[record]?.let { SmbConnectionConfig.decodeList(decrypt(it, key)) }.orEmpty()
            val next = transform(old)
            if (next.isEmpty()) prefs.remove(record)
            else prefs[record] = encrypt(SmbConnectionConfig.encodeList(next), key)
        }
    }

    companion object {
        private const val ALIAS = "origami.remote.connections.v1"

        @Synchronized
        internal fun androidKey(alias: String): SecretKey {
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            return keys.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build())
                generateKey()
            }
        }

        internal fun encrypt(raw: String, secret: SecretKey): String {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret)
            check(cipher.iv.size == 12)
            return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(raw.toByteArray()))
        }

        internal fun decrypt(encoded: String, secret: SecretKey): String {
            val bytes = Base64.getDecoder().decode(encoded)
            require(bytes.size >= 28) { "Ciphertext too short" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, bytes, 0, 12))
            return cipher.doFinal(bytes, 12, bytes.size - 12).decodeToString(throwOnInvalidSequence = true)
        }
    }
}
