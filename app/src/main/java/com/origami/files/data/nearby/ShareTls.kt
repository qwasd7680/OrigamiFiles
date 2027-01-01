package com.origami.files.data.nearby

import android.os.Build
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import java.util.UUID
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509TrustManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder

// The high 32 bits identify our versioned BLE service. The remaining 96 bits pin the
// one-use TLS certificate. DNS-SD publishes only a hash, never the Bluetooth identifier.
internal val SHARE_SERVICE = UUID(0x6f72673100000000L, 0)
internal val SHARE_SERVICE_MASK = UUID(-1L shl 32, 0)

internal data class SharePeer(val id: UUID, val model: String) {
    val shortId: String get() = id.toString().takeLast(4).uppercase()
}

internal fun UUID.isShareService(): Boolean =
    (mostSignificantBits and SHARE_SERVICE_MASK.mostSignificantBits) == SHARE_SERVICE.mostSignificantBits

internal fun UUID.shareServiceName(): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(toString().toByteArray())
    return "of-" + digest.take(12).joinToString("") { "%02x".format(it) }
}

private fun X509Certificate.shareId(): UUID {
    val hash = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(encoded))
    return UUID(SHARE_SERVICE.mostSignificantBits or (hash.int.toLong() and 0xffffffffL), hash.long)
}

internal class ReceiveIdentity private constructor(val id: UUID, val tls: SSLContext) {
    companion object {
        fun create(): ReceiveIdentity {
            val keys = KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()
            val name = X500Name("CN=Origami Files")
            val now = System.currentTimeMillis()
            val holder = JcaX509v3CertificateBuilder(
                name, BigInteger(128, SecureRandom()).add(BigInteger.ONE),
                Date(now - 60_000L), Date(now + 86_400_000L), name, keys.public,
            ).build(JcaContentSignerBuilder("SHA256withECDSA").build(keys.private))
            val certificate = JcaX509CertificateConverter().getCertificate(holder)
            val password = CharArray(0)
            val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
                load(null, null)
                setKeyEntry("session", keys.private, password, arrayOf(certificate))
            }
            val keysManager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            keysManager.init(store, password)
            val tls = SSLContext.getInstance("TLS").apply { init(keysManager.keyManagers, null, null) }
            return ReceiveIdentity(certificate.shareId(), tls)
        }
    }
}

internal fun senderTls(selected: UUID): SSLContext {
    require(selected.isShareService())
    val pin = object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
            throw CertificateException()
        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            if (chain.firstOrNull()?.shareId() != selected) throw CertificateException("Wrong receiving device")
        }
    }
    return SSLContext.getInstance("TLS").apply { init(null, arrayOf(pin), null) }
}

private const val RESUME_PROTOCOL = "origami-share-resume/1"

internal val SSLSocket.canResumeShare: Boolean
    get() = try {
        Build.VERSION.SDK_INT >= 29 && applicationProtocol == RESUME_PROTOCOL
    } catch (_: UnsupportedOperationException) {
        false
    }

/** The receiver is always the TLS server, even if Wi-Fi Direct made the sender group owner. */
internal fun SSLContext.handshake(socket: Socket, sending: Boolean): SSLSocket {
    val tls = socketFactory.createSocket(socket, socket.inetAddress.hostAddress, socket.port, true) as SSLSocket
    tls.useClientMode = sending
    tls.enabledProtocols = tls.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
    // Older peers send no ALPN extension and keep the original, fully encrypted v1 framing.
    if (Build.VERSION.SDK_INT >= 29) {
        try {
            tls.sslParameters = tls.sslParameters.apply { applicationProtocols = arrayOf(RESUME_PROTOCOL) }
        } catch (_: UnsupportedOperationException) {
            // Some custom TLS providers support standard TLS but have no ALPN implementation.
        }
    }
    tls.soTimeout = 10_000
    tls.startHandshake()
    tls.soTimeout = if (tls.canResumeShare) 35_000 else 90_000
    return tls
}
