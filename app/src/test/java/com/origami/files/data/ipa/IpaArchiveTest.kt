package com.origami.files.data.ipa

import com.origami.files.data.ApkArchiveInspector
import java.io.File
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.util.Base64
import java.util.Date
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.bouncycastle.asn1.ASN1Integer
import org.bouncycastle.asn1.DEROctetString
import org.bouncycastle.asn1.DERSet
import org.bouncycastle.asn1.pkcs.ContentInfo
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.pkcs.SignedData
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IpaArchiveTest {
    @get:Rule val tmp = TemporaryFolder()
    private val base = "Payload/Example.app/"
    private val info = base + "Info.plist"
    private val profile = base + "embedded.mobileprovision"

    private fun ipa(vararg entries: Pair<String, ByteArray>): File = tmp.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            for ((path, bytes) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
    }

    private fun plist(fields: String = "") = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
        <plist version="1.0"><dict>$fields</dict></plist>
    """.trim()

    @Test fun mainBundleWinsOverNestedAppsAndUsesDeclaredIcon() {
        val fields = """
            <key>CFBundleDisplayName</key><string>折纸 &amp; Files</string>
            <key>CFBundleName</key><string>Fallback</string>
            <key>CFBundleIdentifier</key><string>com.example.files</string>
            <key>CFBundleShortVersionString</key><string>2.1</string>
            <key>CFBundleVersion</key><integer>23</integer>
            <key>MinimumOSVersion</key><string>16.0</string>
            <key>CFBundleIcons</key><dict><key>CFBundlePrimaryIcon</key><dict>
                <key>CFBundleIconFiles</key><array><string>Custom.png</string></array>
            </dict></dict>
        """.trimIndent()
        val file = ipa(
            base + "Watch/Child.app/Info.plist" to plist().toByteArray(),
            base + "Watch/Child.app/embedded.mobileprovision" to plist().toByteArray(),
            info to plist(fields).toByteArray(),
            base + "AppIcon@3x.png" to byteArrayOf(1),
            base + "Custom@2x.png" to byteArrayOf(2),
            base + "Custom@3x.png" to byteArrayOf(3),
        )
        val result = inspectIpa(file)
        assertEquals("折纸 & Files", result.appName)
        assertEquals("com.example.files", result.bundleId)
        assertEquals("2.1 (23)", result.version)
        assertEquals("16.0", result.minimumOs)
        assertEquals(ProvisioningProfile.Missing, result.profile)
        assertArrayEquals(byteArrayOf(3), readIpaIcon(file))
    }

    @Test fun profileAndResourceSealDoNotProveTheExecutableIsSigned() {
        val xml = plist(
            """
            <key>Name</key><string>Test Profile</string>
            <key>TeamName</key><string>Origami</string>
            <key>TeamIdentifier</key><array><string>TEAM</string></array>
            <key>UUID</key><string>01234567-89AB-CDEF-0123-456789ABCDEF</string>
            <key>CreationDate</key><date>2025-01-01T00:00:00Z</date>
            <key>ExpirationDate</key><date>2026-01-01T00:00:00Z</date>
            <key>Entitlements</key><dict>
                <key>application-identifier</key><string>TEAM.com.example.files</string>
                <key>get-task-allow</key><true/>
            </dict>
            """.trimIndent(),
        )
        val payload = ContentInfo(PKCSObjectIdentifiers.data, DEROctetString(xml.toByteArray()))
        val cms = SignedData(ASN1Integer(1), DERSet(), payload, null, null, DERSet())
        val envelope = ContentInfo(PKCSObjectIdentifiers.signedData, cms).encoded
        val metadata = plist("<key>CFBundleExecutable</key><string>Missing</string>").toByteArray()
        val result = inspectIpa(ipa(info to metadata, profile to envelope))
        assertEquals(IpaSignature.UNKNOWN, result.signature)
        assertEquals(
            ProvisioningProfile.Contents(
                "Test Profile", "Origami", "TEAM", "TEAM.com.example.files",
                "01234567-89AB-CDEF-0123-456789ABCDEF", "2025-01-01T00:00:00Z", "2026-01-01T00:00:00Z", xml,
            ),
            result.profile,
        )
        assertEquals(result.profile, readProfile(xml.toByteArray()))
        val seal = base + "_CodeSignature/CodeResources" to plist().toByteArray()
        assertEquals(IpaSignature.UNKNOWN, inspectIpa(ipa(info to metadata, seal)).signature)
    }

    private val start = 1_735_689_600_000L
    private val end = 1_767_225_600_000L

    private fun testCertificate(serial: Long): ByteArray {
        val key = KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()
        return JcaX509v3CertificateBuilder(
            X500Name("CN=Test CA"), BigInteger.valueOf(serial), Date(start), Date(end),
            X500Name("CN=Test Developer"), key.public,
        ).build(JcaContentSignerBuilder("SHA256withECDSA").build(key.private)).encoded
    }

    @Test fun developerCertificatesAreDistinctFromSignersAndInvalidEntriesAreIsolated() {
        val der = testCertificate(42)
        val encoded = Base64.getMimeEncoder().encodeToString(der)
        val other = Base64.getEncoder().encodeToString(testCertificate(43))
        val xml = plist(
            """
            <key>Name</key><string>Development</string>
            <key>DeveloperCertificates</key><array>
                <data>!!!</data><data>$encoded</data><data>AQID</data>
                <data>$other</data><data>$encoded</data>
            </array>
            """.trimIndent(),
        )
        val result = inspectIpa(ipa(info to plist().toByteArray(), profile to xml.toByteArray()))
        assertTrue(result.certificates.isEmpty())
        assertEquals(IpaSignature.UNKNOWN, result.signature)
        val contents = result.profile as ProvisioningProfile.Contents
        assertEquals("Development", contents.name)
        assertEquals(2, contents.developerCertificates.size)
        val cert = contents.developerCertificates.single { it.serialNumber == "2A" }
        assertEquals("CN=Test Developer", cert.subject)
        assertEquals("CN=Test CA", cert.issuer)
        assertEquals("SHA256withECDSA", cert.sigAlgName)
        val digest = MessageDigest.getInstance("SHA-256").digest(der)
        assertEquals(ApkArchiveInspector.formatFingerprintColonHex(digest), cert.sha256)
    }

    @Test fun certificateValidityIncludesBothEndpoints() {
        val encoded = Base64.getEncoder().encodeToString(testCertificate(1))
        val xml = plist("<key>DeveloperCertificates</key><array><data>$encoded</data></array>")
        val cert = readProfile(xml.toByteArray()).developerCertificates.single()
        assertEquals(start, cert.notBeforeMs)
        assertEquals(end, cert.notAfterMs)
        assertEquals(IpaCertificateValidity.NOT_YET_VALID, cert.validityAt(start - 1))
        assertEquals(IpaCertificateValidity.CURRENT, cert.validityAt(start))
        assertEquals(IpaCertificateValidity.CURRENT, cert.validityAt(end))
        assertEquals(IpaCertificateValidity.EXPIRED, cert.validityAt(end + 1))
    }

    @Test fun malformedOrOversizedEntriesFailIndependently() {
        val tooLarge = ByteArray(2 * 1024 * 1024 + 1)
        for (bytes in listOf(tooLarge, byteArrayOf(0x30, 1))) {
            val file = ipa(info to plist().toByteArray(), profile to bytes, base + "Icon.png" to tooLarge)
            val result = inspectIpa(file)
            assertEquals("Example", result.appName)
            assertEquals(ProvisioningProfile.Unreadable, result.profile)
            assertNull(readIpaIcon(file))
        }
        assertThrows(IllegalArgumentException::class.java) { inspectIpa(ipa(info to tooLarge)) }
        assertThrows(NoSuchElementException::class.java) { inspectIpa(ipa(profile to plist().toByteArray())) }
    }

    @Test fun rejectsEntityDeclarationsAndExcessiveNesting() {
        val entity = """<!DOCTYPE plist [<!ENTITY x SYSTEM "urn:example:external">]>
            <plist><dict><key>Name</key><string>&x;</string></dict></plist>"""
        assertThrows(IllegalArgumentException::class.java) { readXmlPlist(entity) }
        val deep = plist("<key>k</key>" + "<array>".repeat(40) + "</array>".repeat(40))
        assertThrows(IllegalArgumentException::class.java) { readXmlPlist(deep) }
    }
}
