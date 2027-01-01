package com.origami.files.data.ipa

import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.Date
import java.util.concurrent.CancellationException
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DEROctetString
import org.bouncycastle.asn1.DERSet
import org.bouncycastle.asn1.nist.NISTObjectIdentifiers
import org.bouncycastle.asn1.pkcs.ContentInfo
import org.bouncycastle.asn1.pkcs.IssuerAndSerialNumber
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.pkcs.SignedData
import org.bouncycastle.asn1.pkcs.SignerInfo
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.AlgorithmIdentifier
import org.bouncycastle.asn1.x509.Certificate
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MachOSignatureTest {
    @Test
    fun detectsEmbeddedSignatureIncludingAdHocAndUnsigned() {
        assertEquals(IpaSignature.SIGNED, inspect(thin(signature())))
        assertEquals(IpaSignature.AD_HOC, inspect(thin(signature(adHoc = true))))
        assertEquals(IpaSignature.UNSIGNED, inspect(thin(null)))
        assertEquals(IpaSignature.UNSIGNED, inspect(thin(null, wide = false)))
    }

    @Test
    fun aLoadCommandAloneAndDamagedSignaturesAreInconclusive() {
        assertEquals(IpaSignature.UNKNOWN, inspect(thin(ByteArray(32))))
        assertEquals(IpaSignature.UNKNOWN, inspect(thin(signature(cms = byteArrayOf(1, 2, 3)))))
        val truncated = thin(signature()).inputStream()
        assertEquals(IpaSignature.UNKNOWN, inspectMachOSignature(truncated, 32).status)
        val file = thin(signature())
        val incomplete = inspectMachOSignature(file.inputStream(0, file.size - 1), file.size.toLong())
        assertEquals(IpaSignature.UNKNOWN, incomplete.status)
    }

    @Test
    fun cmsMustContainASigner() {
        val oidOnly = ContentInfo(PKCSObjectIdentifiers.signedData, null).encoded
        for (cms in listOf(byteArrayOf(), oidOnly, signedData(withSigner = false))) {
            assertEquals(IpaSignature.UNKNOWN, inspect(thin(signature(cms = cms))))
        }
    }

    @Test
    fun matchesIssuerAndSerialAndShowsTheSignerOnlyOnceAcrossSlices() {
        val keys = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val from = Date(1_600_000_000_000L)
        val until = Date(1_700_000_000_000L)
        fun certificate(issuer: String, serial: Long, subject: String) = JcaX509v3CertificateBuilder(
            X500Name("CN=$issuer"), BigInteger.valueOf(serial), from, until, X500Name("CN=$subject"), keys.public,
        ).build(JcaContentSignerBuilder("SHA256withRSA").build(keys.private)).toASN1Structure()

        fun inspectSlices(vararg certificates: Certificate): IpaSigningInfo {
            val blob = signature(cms = signedData(certificates = DERSet(certificates)))
            val file = universal(thin(blob), thin(blob, wide = false))
            return inspectMachOSignature(file.inputStream(), file.size.toLong())
        }

        val wrongIssuer = certificate("Other", 0x1a2b, "A")
        val wrongSerial = certificate("Test", 0x1a2c, "B")
        val missing = inspectSlices(wrongIssuer, wrongSerial)
        assertEquals(IpaSignature.SIGNED, missing.status)
        assertTrue(missing.certificates.isEmpty())

        val signer = certificate("Test", 0x1a2b, "Example Developer")
        val info = inspectSlices(wrongIssuer, wrongSerial, signer)
        assertEquals(IpaSignature.SIGNED, info.status)
        val found = info.certificates.single()
        assertEquals("CN=Example Developer", found.subject)
        assertEquals("CN=Test", found.issuer)
        assertEquals("1A2B", found.serialNumber)
        assertEquals(from.time, found.notBeforeMs)
        assertEquals(until.time, found.notAfterMs)
        assertTrue(found.isExpired)
        val digest = MessageDigest.getInstance("SHA-256").digest(signer.encoded)
        assertEquals(digest.joinToString(":") { "%02X".format(it) }, found.sha256)
    }

    @Test
    fun cancellationInterruptsStreamingToTheSignature() {
        val file = thin(signature(), offset = 256 * 1024)
        val input = file.inputStream()
        assertThrows(CancellationException::class.java) {
            inspectMachOSignature(input, file.size.toLong()) {
                if (file.size - input.available() >= 32 * 1024) throw CancellationException()
            }
        }
        assertTrue(input.available() > 128 * 1024)
    }

    @Test
    fun universalExecutableRequiresAgreementAcrossArchitectures() {
        val signed = thin(signature())
        assertEquals(IpaSignature.SIGNED, inspect(universal(signed, thin(signature(), wide = false))))
        assertEquals(IpaSignature.UNKNOWN, inspect(universal(signed, thin(null, wide = false))))
        assertEquals(IpaSignature.UNKNOWN, inspect(universal(signed, ByteArray(128))))
    }

    @Test
    fun rejectsUnboundedOrInvalidOffsetsAndSizes() {
        assertEquals(IpaSignature.UNKNOWN, inspectMachOSignature(byteArrayOf().inputStream(), Long.MAX_VALUE).status)
        assertEquals(IpaSignature.UNKNOWN, inspect(ByteArray(9)))
        for (offset in listOf(16, 20, 36, 52, 56, 64 + 8, 64 + 16)) {
            val file = thin(signature())
            ByteBuffer.wrap(file).putInt(offset, -1)
            assertEquals("field at $offset", IpaSignature.UNKNOWN, inspect(file))
        }
    }

    private fun inspect(bytes: ByteArray) = inspectMachOSignature(bytes.inputStream(), bytes.size.toLong()).status

    private fun thin(blob: ByteArray?, wide: Boolean = true, offset: Int = 64): ByteArray {
        val header = if (wide) 32 else 28
        val file = ByteBuffer.allocate(offset + (blob?.size ?: 0)).order(ByteOrder.LITTLE_ENDIAN)
        file.putInt(if (wide) 0xfeedfacf.toInt() else 0xfeedface.toInt())
        file.position(12)
        file.putInt(2).putInt(if (blob == null) 1 else 2).putInt(if (blob == null) 16 else 32)
        file.position(header)
        file.putInt(0x25).putInt(16).putLong(0) // LC_VERSION_MIN_IPHONEOS
        if (blob != null) {
            file.putInt(0x1d).putInt(16).putInt(offset).putInt(blob.size)
            file.position(offset)
            file.put(blob)
        }
        return file.array()
    }

    private fun signature(
        adHoc: Boolean = false,
        cms: ByteArray = if (adHoc) byteArrayOf() else signedData(),
    ): ByteArray {
        val blob = ByteBuffer.allocate(80 + cms.size)
        blob.putInt(0xfade0cc0.toInt()).putInt(blob.capacity()).putInt(2)
        blob.putInt(0).putInt(28).putInt(0x10000).putInt(72)
        blob.putInt(0xfade0c02.toInt()).putInt(44).putInt(0x20001).putInt(if (adHoc) 2 else 0)
        blob.position(72)
        blob.putInt(0xfade0b01.toInt()).putInt(8 + cms.size).put(cms)
        return blob.array()
    }

    // Structural CMS fixture. Signature validity is outside the scope of the inspector.
    private fun signedData(withSigner: Boolean = true, certificates: DERSet? = null): ByteArray {
        val digest = AlgorithmIdentifier(NISTObjectIdentifiers.id_sha256)
        val issuer = IssuerAndSerialNumber(X500Name("CN=Test"), BigInteger.valueOf(0x1a2b))
        val signer = SignerInfo(
            ASN1Integer(1), issuer, digest, null, AlgorithmIdentifier(PKCSObjectIdentifiers.rsaEncryption),
            DEROctetString(byteArrayOf(1, 2, 3)), null,
        )
        val data = SignedData(
            ASN1Integer(1), DERSet(digest), ContentInfo(PKCSObjectIdentifiers.data, null), certificates, null,
            if (withSigner) DERSet(signer) else DERSet(),
        )
        return ContentInfo(PKCSObjectIdentifiers.signedData, data).encoded
    }

    private fun universal(first: ByteArray, second: ByteArray): ByteArray {
        val file = ByteBuffer.allocate(48 + first.size + second.size)
        file.putInt(0xcafebabe.toInt()).putInt(2)
        file.putLong(0).putInt(48 + first.size).putInt(second.size).putInt(0)
        file.putLong(0).putInt(48).putInt(first.size).putInt(0)
        return file.put(first).put(second).array()
    }
}
