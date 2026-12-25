package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkArchiveInspectorTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun inspectsZipCompositionLibsPackersVersionsAndV1V4Schemes() {
        val apk = File(temp.root, "sample.apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            fun add(path: String, bytes: ByteArray) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
            add("classes.dex", ByteArray(1024) { 1 })
            add("classes2.dex", ByteArray(512) { 2 })
            add("lib/armeabi-v7a/libmmkv.so", ByteArray(800) { 3 })
            add("lib/arm64-v8a/libflutter.so", ByteArray(2048) { 4 })
            add("lib/arm64-v8a/libjiagu_64.so", ByteArray(256) { 5 })
            add("res/layout/activity_main.xml", ByteArray(300) { 6 })
            add("assets/flutter_assets/kernel_blob.bin", ByteArray(400) { 7 })
            add("kotlin/kotlin.kotlin_builtins", ByteArray(64) { 8 })
            add("META-INF/androidx.compose.material3_material3.version", "1.5.0".toByteArray())
            add("META-INF/androidx.media3_media3-exoplayer.version", "1.11.1".toByteArray())
            add("META-INF/CERT.SF", "Signature-Version: 1.0\n".toByteArray())
            add("META-INF/CERT.RSA", ByteArray(128) { 9 })
        }
        File("${apk.absolutePath}.idsig").writeBytes(ByteArray(16))

        val snap = ApkArchiveInspector.inspectArchive(apk, computeSha256 = true)
        assertEquals(64, snap.fileSha256.length)
        assertTrue(snap.signingSchemes.v1)
        assertFalse(snap.signingSchemes.v2)
        assertTrue(snap.signingSchemes.v4)

        assertEquals(listOf("arm64-v8a", "armeabi-v7a"), snap.abis)
        assertEquals(2, snap.sizeBreakdown.dexCount)
        assertEquals(1536L, snap.sizeBreakdown.dexUncompressedBytes)
        assertEquals(3, snap.sizeBreakdown.nativeCount)
        assertEquals(listOf("classes.dex", "classes2.dex"), snap.dexFiles.map { it.path })

        val flutterLib = snap.nativeLibs.first { it.name == "libflutter.so" }
        assertEquals("Flutter Engine", flutterLib.knownLabel)
        assertEquals("UI Framework", flutterLib.knownCategory)
        val mmkvLib = snap.nativeLibs.first { it.name == "libmmkv.so" }
        assertEquals("Tencent MMKV", mmkvLib.knownLabel)

        assertTrue("Flutter" in snap.techTags)
        assertTrue("Kotlin" in snap.techTags)
        assertTrue("Jetpack Compose" in snap.techTags)
        assertTrue("Media3" in snap.techTags)

        assertTrue(snap.packers.any { it.name == "360 加固" })
        assertTrue(snap.libraryVersions.any { it.artifact == "androidx.compose.material3:material3" && it.version == "1.5.0" })
    }

    @Test
    fun detectsBinaryApkSigningBlockV2V3AndV31() {
        // Build a minimal valid ZIP in memory
        val baseZipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("AndroidManifest.xml"))
                zos.write("manifest".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()

        // Locate EOCD and Central Directory offset
        val eocdOffset = baseZipBytes.size - 22
        val eocdBuf = ByteBuffer.wrap(baseZipBytes, eocdOffset, 22).slice().order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(0x06054b50, eocdBuf.getInt(0))
        val cdOffset = eocdBuf.getInt(16)

        // Construct an authentic APK Signing Block with v2 + v3 + v3.1 pairs
        val pairsOut = ByteArrayOutputStream()
        fun addPair(id: Int, payload: ByteArray) {
            val buf = ByteBuffer.allocate(12 + payload.size).order(ByteOrder.LITTLE_ENDIAN)
            buf.putLong((4 + payload.size).toLong())
            buf.putInt(id)
            buf.put(payload)
            pairsOut.write(buf.array())
        }
        addPair(0x7109871a, ByteArray(16) { 0x11 }) // v2
        addPair(0xf05368c0.toInt(), ByteArray(12) { 0x22 }) // v3
        addPair(0x1b93ad61, ByteArray(8) { 0x33 }) // v3.1
        val pairsBytes = pairsOut.toByteArray()

        val blockSizeFooter: Long = pairsBytes.size.toLong() + 24L
        val sigBlock = ByteBuffer.allocate(8 + pairsBytes.size + 24).order(ByteOrder.LITTLE_ENDIAN).apply {
            putLong(blockSizeFooter)
            put(pairsBytes)
            putLong(blockSizeFooter)
            put("APK Sig Block 42".toByteArray(Charsets.US_ASCII))
        }.array()

        // Insert signing block right before Central Directory and patch EOCD CD offset
        val patchedEocd = baseZipBytes.copyOfRange(eocdOffset, baseZipBytes.size)
        ByteBuffer.wrap(patchedEocd).order(ByteOrder.LITTLE_ENDIAN).putInt(16, cdOffset + sigBlock.size)

        val signedApk = File(temp.root, "signed_v2_v3.apk")
        signedApk.outputStream().use { out ->
            out.write(baseZipBytes, 0, cdOffset)
            out.write(sigBlock)
            out.write(baseZipBytes, cdOffset, eocdOffset - cdOffset)
            out.write(patchedEocd)
        }

        val schemes = ApkArchiveInspector.detectSigningBlockSchemes(signedApk)
        assertFalse(schemes.v1)
        assertTrue(schemes.v2)
        assertTrue(schemes.v3)
        assertTrue(schemes.v31)
    }

    @Test
    fun classifiesPermissionsAndFormatsApiLevels() {
        val cam = ApkArchiveInspector.classifyPermission("android.permission.CAMERA")
        assertEquals(ApkPermissionRisk.DANGEROUS, cam.risk)
        assertEquals("camera", cam.descriptionKey)

        val allFiles = ApkArchiveInspector.classifyPermission("android.permission.MANAGE_EXTERNAL_STORAGE")
        assertEquals(ApkPermissionRisk.SPECIAL, allFiles.risk)
        assertEquals("all_files", allFiles.descriptionKey)

        val net = ApkArchiveInspector.classifyPermission("android.permission.INTERNET")
        assertEquals(ApkPermissionRisk.NORMAL, net.risk)

        val custom = ApkArchiveInspector.classifyPermission("com.example.permission.SYNC")
        assertEquals(ApkPermissionRisk.CUSTOM, custom.risk)

        assertEquals("API 26 · Android 8.0", ApkArchiveInspector.formatApiLabel(26))
        assertEquals("API 36 · Android 16", ApkArchiveInspector.formatApiLabel(36))
        assertEquals("-", ApkArchiveInspector.formatApiLabel(0))
    }

    @Test
    fun resolvesMissingPackageRelationBasedOnQueryVisibility() {
        // Pre-Android 11: full visibility by default -> NOT_INSTALLED
        assertEquals(
            ApkInstallRelation.NOT_INSTALLED,
            ApkAnalyzer.resolveMissingPackageRelation(sdkInt = 29, hasQueryAllPackages = false),
        )
        // Android 11+ with QUERY_ALL_PACKAGES -> NOT_INSTALLED instead of UNKNOWN
        assertEquals(
            ApkInstallRelation.NOT_INSTALLED,
            ApkAnalyzer.resolveMissingPackageRelation(sdkInt = 30, hasQueryAllPackages = true),
        )
        assertEquals(
            ApkInstallRelation.NOT_INSTALLED,
            ApkAnalyzer.resolveMissingPackageRelation(sdkInt = 36, hasQueryAllPackages = true),
        )
        // Android 11+ without QUERY_ALL_PACKAGES -> UNKNOWN
        assertEquals(
            ApkInstallRelation.UNKNOWN,
            ApkAnalyzer.resolveMissingPackageRelation(sdkInt = 30, hasQueryAllPackages = false),
        )
    }
}
