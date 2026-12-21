package com.origami.files.data

import android.content.Context
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.security.MessageDigest
import java.util.Base64

class HostConfirmation(val endpoint: String, val previous: String?, val fingerprint: String) {
    internal val decision = CompletableDeferred<Boolean>()
    fun answer(accept: Boolean) { decision.complete(accept) }
}

internal class PinnedHostKeys(private val expected: String?) : HostKeyRepository by JSch().hostKeyRepository {
    var observed: String? = null
        private set

    override fun check(host: String, key: ByteArray): Int {
        val digest = MessageDigest.getInstance("SHA-256").digest(key)
        val fingerprint = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
        observed = fingerprint
        return when (expected) {
            fingerprint -> HostKeyRepository.OK
            null -> HostKeyRepository.NOT_INCLUDED
            else -> HostKeyRepository.CHANGED
        }
    }
}

internal class SftpTrust(context: Context) {
    private val pins by lazy { context.getSharedPreferences("sftp_hosts", Context.MODE_PRIVATE) }
    private val mutex = Mutex()
    private val pending = MutableStateFlow<HostConfirmation?>(null)
    val confirmation = pending.asStateFlow()

    fun known(endpoint: String): String? = pins.getString(endpoint, null)

    suspend fun confirm(endpoint: String, previous: String?, fingerprint: String) = mutex.withLock {
        val current = known(endpoint)
        if (current == fingerprint) return@withLock
        check(current == previous) { AppStrings.get(R.string.err_host_key_changed_reconnect) }
        val request = HostConfirmation(endpoint, previous, fingerprint)
        pending.value = request
        try {
            check(withTimeoutOrNull(120_000) { request.decision.await() } == true) { AppStrings.get(R.string.err_host_not_trusted) }
            check(pins.edit().putString(endpoint, fingerprint).commit()) { AppStrings.get(R.string.err_host_fingerprint_save) }
        } finally {
            pending.value = null
        }
    }
}
