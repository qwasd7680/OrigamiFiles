package com.origami.files.data.nearby

import android.util.Log
import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.security.cert.CertificateException
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException
import javax.net.ssl.SSLSocket
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

// Both fast refusals (owner not listening yet) and real connect timeouts spend the
// same wall-clock budget. The caller returns null only for a retryable setup step.
internal suspend fun <T : Any> retryUntilReady(
    budgetMs: Int,
    attempt: suspend (timeoutMs: Int) -> T?,
): T? {
    var remaining = budgetMs
    var backoff = 150
    while (remaining > 0) {
        currentCoroutineContext().ensureActive()
        val start = System.nanoTime()
        attempt(minOf(remaining, 1_500))?.let { return it }
        remaining -= ((System.nanoTime() - start) / 1_000_000L).coerceIn(0, remaining.toLong()).toInt()
        if (remaining <= backoff) break
        delay(backoff.toLong())
        remaining -= backoff
        backoff = minOf(backoff * 2, 800)
    }
    return null
}

// Local phase timings only. Never pass names, addresses, file paths, codes or exception messages.
internal class ShareTrace(sending: Boolean) {
    private val tag = (if (sending) "send-" else "receive-") + sequence.incrementAndGet()
    private val started = System.nanoTime()
    fun mark(phase: String, error: Throwable? = null) {
        val elapsed = (System.nanoTime() - started) / 1_000_000L
        val reason = when (error) {
            null -> ""
            is ShareFailure -> " ${error.issue}"
            else -> " ${error.javaClass.simpleName}"
        }
        Log.d("OrigamiShare", "$tag +${elapsed}ms $phase$reason")
    }

    private companion object {
        val sequence = AtomicInteger()
    }
}

internal class ShareStreams(val input: InputStream, val output: OutputStream)

internal fun IOException.isLinkLoss(): Boolean {
    var tlsError = false
    var socketError = false
    for (cause in generateSequence<Throwable>(this) { it.cause }.take(8)) {
        when (cause) {
            is ShareFailure, is CertificateException, is SSLHandshakeException,
            is SSLPeerUnverifiedException, is SSLProtocolException -> return false
            is SSLException -> tlsError = true
            is SocketException, is SocketTimeoutException, is EOFException -> socketError = true
        }
    }
    return !tlsError || socketError
}

/**
 * Owns all physical sockets for one user-selected connection. Reconnects are scoped to
 * the same WLAN endpoint / P2P group and TLS identity. No rediscovery or new invitation.
 */
internal class ShareLink(
    initial: Socket,
    private val context: SSLContext,
    private val sending: Boolean,
    private val reopen: suspend () -> Socket,
    private val trace: ShareTrace,
) : Closeable {
    private val raw = AtomicReference<Socket?>(initial)
    private var tls: SSLSocket? = null

    private fun attach(socket: Socket): SSLSocket {
        socket.keepAlive = true
        socket.tcpNoDelay = true
        return try {
            context.handshake(socket, sending).also { tls = it }
        } catch (e: SSLHandshakeException) {
            trace.mark("tls.handshake", e)
            if (generateSequence<Throwable>(e) { it.cause }.take(8).any { it is CertificateException }) {
                throw ShareFailure(ShareIssue.WRONG_DEVICE)
            }
            throw e
        }
    }

    private suspend fun reconnect(): SSLSocket {
        val old = raw.get() ?: throw SocketException("Closed")
        runCatching { old.close() }
        runCatching { tls?.close() }
        tls = null
        currentCoroutineContext().ensureActive()
        val next = reopen()
        if (!raw.compareAndSet(old, next)) {
            next.close()
            throw SocketException("Closed")
        }
        currentCoroutineContext().ensureActive()
        return attach(next)
    }

    suspend fun open(): ShareProtocol {
        val first = try {
            attach(raw.get() ?: throw SocketException("Closed"))
        } catch (e: IOException) {
            if (!e.isLinkLoss()) throw e
            trace.mark("tls.retry", e)
            reconnect()
        }
        val resumable = first.canResumeShare
        trace.mark(if (resumable) "tls.resumable" else "tls.v1")
        return ShareProtocol(
            first.inputStream, first.outputStream,
            reconnect = if (resumable) ({
                val socket = reconnect()
                if (!socket.canResumeShare) throw ShareFailure(ShareIssue.WRONG_DEVICE)
                ShareStreams(socket.inputStream, socket.outputStream)
            }) else null,
            trace = trace,
        )
    }

    fun interrupt() {
        runCatching { raw.get()?.close() }
    }

    fun finish() {
        runCatching { tls?.close() }
    }

    override fun close() {
        raw.getAndSet(null)?.close()
    }
}
