package com.origami.files.data.ipa

import com.origami.files.data.ApkAnalyzer
import com.origami.files.data.ApkCertificateInfo
import com.origami.files.data.catchingUnlessCancelled
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import javax.security.auth.x500.X500Principal
import org.bouncycastle.asn1.pkcs.SignerInfo

internal enum class IpaCertificateValidity { NOT_YET_VALID, CURRENT, EXPIRED }

internal fun ApkCertificateInfo.validityAt(nowMs: Long): IpaCertificateValidity = when {
    nowMs < notBeforeMs -> IpaCertificateValidity.NOT_YET_VALID
    nowMs > notAfterMs -> IpaCertificateValidity.EXPIRED
    else -> IpaCertificateValidity.CURRENT
}

private const val MAX_CERTIFICATES = 64
private const val MAX_DER_BYTES = 64 * 1024

private fun CertificateFactory.decode(der: ByteArray): X509Certificate {
    require(der.size in 1..MAX_DER_BYTES)
    return generateCertificate(der.inputStream()) as X509Certificate
}

/** A CMS certificate set is unordered and may contain intermediate CAs and unrelated certificates. */
internal fun readSignerCertificates(cms: ByteArray): IpaSigningInfo {
    val data = readSignedData(cms)
    val signers = data.signerInfos.asSequence().take(MAX_CERTIFICATES).mapNotNull { value ->
        catchingUnlessCancelled {
            val signer = SignerInfo.getInstance(value)
            require(signer.encryptedDigest.octets.isNotEmpty())
            val id = signer.issuerAndSerialNumber
            X500Principal(id.name.encoded) to id.certificateSerialNumber.value
        }.getOrNull()
    }.toSet()
    if (signers.isEmpty()) return IpaSigningInfo(IpaSignature.UNKNOWN)

    val factory = CertificateFactory.getInstance("X.509")
    val matches = data.certificates?.asSequence()?.take(MAX_CERTIFICATES)?.mapNotNull { value ->
        catchingUnlessCancelled {
            val cert = factory.decode(value.toASN1Primitive().encoded)
            if (cert.issuerX500Principal to cert.serialNumber in signers) ApkAnalyzer.toCertInfo(cert) else null
        }.getOrNull()
    }?.toList().orEmpty()
    return IpaSigningInfo(IpaSignature.SIGNED, matches)
}

/** Profile authorizations are independent of the signers of the executable. */
internal fun readDeveloperCertificates(values: List<*>?): List<ApkCertificateInfo> {
    if (values.isNullOrEmpty()) return emptyList()
    val factory = CertificateFactory.getInstance("X.509")
    return values.take(MAX_CERTIFICATES).mapNotNull { value ->
        catchingUnlessCancelled {
            require(value is String && value.length <= MAX_DER_BYTES * 2)
            val der = Base64.getDecoder().decode(value.filterNot(Char::isWhitespace))
            ApkAnalyzer.toCertInfo(factory.decode(der))
        }.getOrNull()
    }.distinctBy { it.sha256 }
}
