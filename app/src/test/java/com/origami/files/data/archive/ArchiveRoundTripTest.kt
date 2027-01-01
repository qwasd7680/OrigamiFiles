package com.origami.files.data.archive

import com.github.luben.zstd.ZstdOutputStream
import com.origami.files.data.FileItem
import com.origami.files.data.LocalTransfers
import com.origami.files.data.StorageRepository
import com.origami.files.data.availableName
import com.origami.files.ui.theme.FileCategory
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Base64
import java.util.Locale
import java.util.Random
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.tar.TarConstants
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.compressors.lz4.FramedLZ4CompressorOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.LZMAOutputStream
import org.tukaani.xz.XZOutputStream

class ArchiveRoundTripTest {
    @get:Rule val tmp = TemporaryFolder()
    private val io = LocalTransfers({}, {}, {})
    private val payload = ByteArray(160_000) { (it * 73).toByte() }

    @Test fun namesMimeTypesCategoriesAndActionsAgree() {
        for (format in ArchiveFormat.entries) {
            for (suffix in listOf(format.suffix) + format.aliases) {
                val name = "a.b.${suffix.uppercase()}"
                val item = FileItem(name, name, false, 0, 0)
                assertEquals(name, format, ArchiveFormat.fromName(name))
                assertEquals(name, "a.b", ArchiveFormat.outputBaseName(name))
                assertEquals(name, FileCategory.ARCHIVE, item.category)
                assertNotNull(name, StorageRepository.guessCanonicalMimeType(name))
                assertTrue(name, item.canExtractHere)
                assertFalse(item.copy(isDirectory = true).isArchive)
                assertFalse(item.copy(isRemoteSmb = true).canExtractHere)
                assertFalse(item.copy(isRootProtected = true).canExtractHere)
                assertFalse(item.copy(isVirtualZipEntry = true).canExtractHere)
                assertFalse(item.copy(isSymbolicLink = true).canExtractHere)
                assertEquals("a.b (1).${suffix.uppercase()}", availableName(name) { it == name })
            }
        }
        for (name in listOf("app.apk", "app.apk.1", "app.ipa", "x.xapk", "a.docx", "a.tar.gz.tmp", "zip")) {
            assertFalse(name, FileItem(name, name, false, 0, 0).isArchive)
        }
        assertEquals("archive", ArchiveFormat.outputBaseName("...zip"))
        assertEquals("test.TgZ", ArchiveFormat.TAR_GZ.outputName("test.TgZ"))
        assertEquals("test.tar.zst", ArchiveFormat.TAR_ZST.outputName("test"))
        assertEquals("application/x-bzip2", StorageRepository.guessCanonicalMimeType("a.tbz2"))
        assertEquals("application/zstd", StorageRepository.guessCanonicalMimeType("a.tar.zst"))
    }

    @Test fun legacyZipNamesUseTheLocalCodePageWithoutChangingUtf8Names() {
        val cases = listOf(
            Triple("GBK", Locale.SIMPLIFIED_CHINESE, "中文/文件名.txt"),
            Triple("Shift_JIS", Locale.JAPANESE, "日本語/写真.txt"),
            Triple("UTF-8", Locale.JAPANESE, "正常的UTF-8.txt"),
        )
        for ((encoding, locale, name) in cases) {
            val packed = tmp.newFile("$encoding.zip")
            ZipOutputStream(packed.outputStream(), charset(encoding)).use { zip ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(42)
            }
            assertEquals(name, ArchiveReader(packed, locale = locale) {}.index().single().norm)
        }
    }

    @Test fun everyWriterPreservesUnicodeDirectoriesEmptyFilesAndPreview() {
        val src = tmp.newFolder("照片")
        val fileName = "名称".repeat(21) + ".txt"
        File(src, fileName).writeBytes(payload)
        File(src, "空文件").createNewFile()
        File(src, "空目录").mkdir()
        val other = tmp.newFile("é.txt").apply { writeText("two") }
        for (format in ArchiveFormat.writable) {
            val path = File(tmp.root, "bundle.${format.suffix}")
            val pack = io.compress(listOf(src.path, other.path), path)
            assertEquals(format, ArchiveFormat.fromName(pack.name))
            assertFalse(format.name, ArchiveSource.capture(pack).requiresPassword())
            val entries = ArchiveReader(pack) {}.index()
            assertEquals(format.name, 5, entries.size)
            assertTrue(entries.any { it.norm == "照片/空目录/" && it.isDir })
            val entry = entries.single { it.norm == "照片/$fileName" }
            assertEquals(format.name, payload.size.toLong(), entry.size)
            val preview = File(tmp.root, "preview-$format")
            extractPreview(pack, entry.raw, preview) {}
            assertArrayEquals(format.name, payload, preview.readBytes())
            var bytes = 0L
            val result = LocalTransfers({}, {}, { bytes += it }).extract(pack, File(tmp.root, "out"))
            assertEquals(format.name, payload.size + 3L, bytes)
            assertArrayEquals(format.name, payload, File(result, entry.norm).readBytes())
            assertTrue(File(result, "照片/空目录").isDirectory)
            assertTrue(File(result, "照片/空文件").isFile)
            assertEquals("two", File(result, "é.txt").readText())
            assertTrue(pack.exists())
            assertThrows(IllegalStateException::class.java) {
                io.extract(pack, File(tmp.root, "forbidden"), maxTotalBytes = payload.size.toLong())
            }
            assertFalse(File(tmp.root, "forbidden").exists())
            assertNoScratch()
        }
    }

    @Test fun independentSingleFileStreamsRespectLimitsAndNeverOverwrite() {
        val formats = mapOf<String, (OutputStream) -> OutputStream>(
            "gz" to { GZIPOutputStream(it) },
            "bz2" to { BZip2CompressorOutputStream(it) },
            "xz" to { XZOutputStream(it, LZMA2Options(1)) },
            "zst" to { ZstdOutputStream(it).setChecksum(true) },
            "lz4" to { FramedLZ4CompressorOutputStream(it) },
            "lzma" to { LZMAOutputStream(it, LZMA2Options(1), payload.size.toLong()) },
        )
        for ((suffix, stream) in formats) {
            val packed = tmp.newFile("log.txt.$suffix")
            stream(packed.outputStream()).use { it.write(payload) }
            val target = File(tmp.root, "log.txt").apply { writeText("keep") }
            val member = ArchiveReader(packed) {}.index().single()
            assertEquals("log.txt", member.norm)
            val preview = File(tmp.root, "preview.$suffix")
            extractPreview(packed, member.raw, preview) {}
            assertArrayEquals(suffix, payload, preview.readBytes())
            assertThrows(IllegalStateException::class.java) { io.extract(packed, target, 100L) }
            val result = io.extract(packed, target)
            assertTrue(result.isFile)
            assertEquals("keep", target.readText())
            assertArrayEquals(suffix, payload, result.readBytes())
            assertTrue(packed.exists())
            assertNoScratch()
        }
    }

    @Test fun ordinaryAndQueuedExtractionAcceptTotalsBeyondTwoGiB() {
        val size = (1L shl 31) + 12_345
        val source = tmp.newFile("large.zip")
        org.junit.Assume.assumeTrue(source.usableSpace == 0L || source.usableSpace > size)
        // Exercise the actual preflight with a tiny raw entry. Cancel before decoding:
        // no multi-gigabyte fixture or write is needed in routine builds.
        ZipArchiveOutputStream(source).use { zip ->
            val entry = ZipArchiveEntry("big.bin").apply {
                method = ZipEntry.DEFLATED
                this.size = size
                compressedSize = 2
                crc = 0
            }
            zip.addRawArchiveEntry(entry, byteArrayOf(3, 0).inputStream())
        }
        val totals = mutableListOf<Long>()
        val transfers = LocalTransfers({}, { totals += it; throw CancellationException("preflight") }, { fail() })
        val captured = ArchiveSource.capture(source)
        assertThrows(CancellationException::class.java) { transfers.extract(source, captured.destination) }
        assertThrows(CancellationException::class.java) { transfers.extract(captured, deleteAfter = false, password = null) }
        assertEquals(listOf(size, size), totals)
        assertTrue(source.isFile)
        assertFalse(captured.destination.exists())
        assertNoScratch()
    }

    @Test fun rar4AndRar5ExtractAndCheckThePayload() {
        // Two hand-built stored RARs with a single notes/hello.txt and a file CRC.
        val samples = listOf(
            "UmFyIRoHAM+QcwAADQAAAAAAAAAPRXQAgC8ADgAAAA4AAAACitMy1QAAAAAUMA8AIAAAAG5vdGVzL2hlbGxvLnR4dE9yaWdhbWkgRmlsZXMKBLB7AAAHAA==",
            "UmFyIRoHAQDFGjMyAwEAANOgHKMcAgIOBA4gitMy1QAAD25vdGVzL2hlbGxvLnR4dE9yaWdhbWkgRmlsZXMKGbI6NQMFAAA=",
        )
        for ((i, sample) in samples.withIndex()) {
            val file = tmp.newFile("origami-$i.rar")
            val bytes = Base64.getDecoder().decode(sample)
            file.writeBytes(bytes)
            assertFalse(ArchiveSource.capture(file).requiresPassword())
            val entry = ArchiveReader(file) {}.index().single()
            assertEquals("notes/hello.txt", entry.norm)
            val out = io.extract(file, File(tmp.root, "rar"))
            assertEquals("Origami Files\n", File(out, entry.norm).readText())
            val preview = File(tmp.root, "preview-$i")
            extractPreview(file, entry.raw, preview) {}
            assertEquals("Origami Files\n", preview.readText())
            val split = tmp.newFile("split-$i.rar.001").apply { writeBytes(bytes.copyOfRange(0, 23)) }
            tmp.newFile("split-$i.rar.002").writeBytes(bytes.copyOfRange(23, bytes.size))
            val splitSource = ArchiveSource.capture(split)
            assertTrue(splitSource.split)
            val combined = io.extract(split, splitSource.destination)
            assertEquals("Origami Files\n", File(combined, entry.norm).readText())
            val pos = String(bytes, Charsets.ISO_8859_1).indexOf("Origami Files")
            bytes[pos] = 0
            file.writeBytes(bytes)
            assertThrows(Exception::class.java) { io.extract(file, File(tmp.root, "bad")) }
            assertFalse(File(tmp.root, "bad").exists())
            assertNoScratch()
        }
    }

    @Test fun interruptedStreamsRemoveTheStagingTree() {
        val src = tmp.newFile("sample.data").apply { writeBytes(payload) }
        for (format in ArchiveFormat.writable) {
            val pack = io.compress(listOf(src.path), File(tmp.root, "files.${format.suffix}"))
            val before = pack.readBytes()
            var cancel = false
            val abort = LocalTransfers({ if (cancel) throw CancellationException() }, {}, { cancel = true })
            assertThrows(CancellationException::class.java) {
                abort.extract(pack, File(tmp.root, "partial"), sync = true)
            }
            assertFalse(File(tmp.root, "partial").exists())
            assertArrayEquals(before, pack.readBytes())
            assertNoScratch()
        }
    }

    @Test fun rar5EmptyFirstMemberCarriesTablesForTheNextSolidEntry() {
        // First two members of HatchZip's MIT-licensed rar5-solid-one fixture, plus an end record.
        val rar = tmp.newFile("solid.rar")
        rar.writeBytes(Base64.getDecoder().decode(
            "UmFyIRoHAQDGWuDQDAEFCAQHAQGAgICAAFEjLX8kAgL/AAaAAKSDAlAUKmsAAAAAgAsBDmdhbWUvZW1wdHkudHh0" +
                "wed8R3ZEVCJV8kZWFQsEyKF7OGzBYFoWYEQTDYCAiiWY1BEwoCKYUTCmOxBATEiFgIp6GTAiY0BRstMKWmJMCN7A" +
                "UBM12egrOaL3FxDyI508jnIY5HPgnOjcOtaitTU1/qZno86anor4xMzEVPk/5ivKr9VV21018Crr8mImQItvMuki" +
                "AgKEAAaBAKSDAlAUKmuDFtyMwAsBDGdhbWUvb25lLnR4dEYdARIZsjo1AwUAAA==",
        ))
        val result = io.extract(rar, File(tmp.root, "out"))
        assertEquals("", File(result, "game/empty.txt").readText())
        assertEquals("x", File(result, "game/one.txt").readText())
        val preview = File(tmp.root, "one.txt")
        extractPreview(rar, "game/one.txt", preview) {}
        assertEquals("x", preview.readText())
    }

    @Test fun rar4UnixLinkIsNeverSilentlyConvertedToARegularFile() {
        val rar = tmp.newFile("link.rar")
        // Stored RAR4 file with Unix mode 0120777.
        rar.writeBytes(Base64.getDecoder().decode(
            "UmFyIRoHAM+QcwAADQAAAAAAAABJMXQAgC8ADgAAAA4AAAADitMy1QAAAAAUMA8A/6EAAG5vdGVzL2hlbGxvLnR4dE9yaWdhbWkgRmlsZXMKBLB7AAAHAA==",
        ))
        val target = File(tmp.root, "out")
        assertThrows(IllegalStateException::class.java) { io.extract(rar, target) }
        assertTrue(rar.exists())
        assertFalse(target.exists())
        assertNoScratch()
    }

    @Test fun protectedZipAndSevenZRequireTheRightPasswordBeforePublication() {
        val password = "测试-pass"
        val src = tmp.newFile("hello.txt").apply { writeBytes(payload) }
        val archives = listOf(EncryptionMethod.AES, EncryptionMethod.ZIP_STANDARD).map { method ->
            val file = File(tmp.root, "$method.zip")
            ZipFile(file, password.toCharArray()).use { zip ->
                zip.addFile(src, ZipParameters().apply {
                    isEncryptFiles = true
                    encryptionMethod = method
                })
            }
            file
        } + File(tmp.root, "secret.7z").also { file ->
            SevenZOutputFile(file, password.toCharArray()).use { seven ->
                seven.putArchiveEntry(seven.createArchiveEntry(src, src.name))
                seven.write(payload)
                seven.closeArchiveEntry()
            }
        }
        for (archive in archives) {
            assertTrue(archive.name, ArchiveSource.capture(archive).requiresPassword())
            val destination = File(tmp.root, "protected-" + archive.name)
            val original = archive.readBytes()
            for (guess in listOf(null, "incorrect")) {
                assertThrows(archive.name, Exception::class.java) {
                    io.extract(archive, destination, password = guess)
                }
                assertFalse(destination.exists())
                assertArrayEquals(original, archive.readBytes())
                assertNoScratch()
            }
            val out = io.extract(archive, destination, password = password)
            assertArrayEquals(archive.name, payload, File(out, src.name).readBytes())
            assertTrue(archive.isFile)
        }
    }

    @Test fun passwordProbeChecksAllEntriesAndLeavesDamagedFilesAlone() {
        val pack = File(tmp.root, "mixed.zip")
        val plain = tmp.newFile("plain.txt").apply { writeText("first") }
        val locked = tmp.newFile("locked.txt").apply { writeText("second") }
        ZipFile(pack, "sample".toCharArray()).use { zip ->
            zip.addFile(plain)
            assertFalse(ArchiveSource.capture(pack).requiresPassword())
            zip.addFile(locked, ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
            })
        }
        val captured = ArchiveSource.capture(pack)
        assertTrue(captured.requiresPassword())
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            captured.requiresPassword { throw java.util.concurrent.CancellationException() }
        }
        for (extension in listOf("zip", "rar", "7z")) {
            val broken = tmp.newFile("broken.$extension").apply { writeText("incomplete") }
            assertFalse(ArchiveSource.capture(broken).requiresPassword())
            assertEquals("incomplete", broken.readText())
        }
    }

    @Test fun firstVolumeJoinsByteSplitsAndRejectsGaps() {
        val bytes = ByteArray(170_000).also { Random(3).nextBytes(it) }
        val src = tmp.newFile("video").apply { writeBytes(bytes) }
        for (suffix in listOf("7z", "zip")) {
            val archive = io.compress(listOf(src.path), File(tmp.root, "data.$suffix"))
            val packed = archive.readBytes()
            val parts = (packed.indices step 65536).mapIndexed { i, pos ->
                File(tmp.root, "data.$suffix.00${i + 1}").apply {
                    writeBytes(packed.copyOfRange(pos, minOf(pos + 65536, packed.size)))
                }
            }
            val first = parts.first()
            assertEquals(parts, archiveVolumes(first))
            ArchiveSource.capture(first).validateSplitEnd()
            assertEquals("data", ArchiveFormat.outputBaseName(first.name))
            assertEquals(listOf("video"), ArchiveReader(first) {}.index().map { it.norm })
            val result = io.extract(first, File(tmp.root, "output"))
            assertArrayEquals(bytes, File(result, "video").readBytes())
            assertFalse(ArchiveSource.capture(first).deleteIfUnchanged())
            assertTrue(parts.all(File::exists))
            val unrelated = File(tmp.root, "data.$suffix.004").apply { writeText("unrelated") }
            assertThrows(IllegalStateException::class.java) { ArchiveSource.capture(first).validateSplitEnd() }
            assertEquals("unrelated", unrelated.readText())
            assertTrue(parts[1].delete())
            assertThrows(IllegalStateException::class.java) { ArchiveReader(first) {}.index() }
        }
        assertNull(ArchiveFormat.fromName("photo.001"))
        assertNull(ArchiveFormat.fromName("data.zip.002"))
    }

    @Test fun nativeZipSegmentsUseDiskRelativeOffsets() {
        val bytes = ByteArray(170_000).also { Random(23).nextBytes(it) }
        val last = File(tmp.root, "backup.zip")
        ZipArchiveOutputStream(last, 65536).use { archive ->
            archive.putArchiveEntry(ZipArchiveEntry("file.bin"))
            archive.write(bytes)
            archive.closeArchiveEntry()
        }
        val first = File(tmp.root, "backup.z01")
        assertEquals(3, archiveVolumes(first).size)
        assertEquals("file.bin", ArchiveReader(first) {}.index().single().norm)
        val output = io.extract(first, File(tmp.root, "out"))
        assertArrayEquals(bytes, File(output, "file.bin").readBytes())
    }

    @Test fun zipPrecheckRejectsDamagedPayloadWithoutChangingSource() {
        val src = tmp.newFile("sample").apply { writeBytes(payload) }
        val zip = io.compress(listOf(src.path), tmp.newFile("file.zip"))
        ArchiveReader(zip) {}.verifyZip(src.length())
        // Alter the central directory's CRC, leaving the compressed data intact.
        val bytes = zip.readBytes()
        val crc = String(bytes, Charsets.ISO_8859_1).indexOf("PK\u0001\u0002") + 16
        bytes[crc] = bytes[crc].inc()
        zip.writeBytes(bytes)
        assertThrows(IllegalStateException::class.java) { ArchiveReader(zip) {}.verifyZip(src.length()) }
        assertThrows(IllegalStateException::class.java) { io.extract(zip, File(tmp.root, "out")) }
        assertArrayEquals(bytes, zip.readBytes())
        assertNoScratch()
    }

    @Test fun truncatedTarAndBadGzipFooterDoNotPublish() {
        val src = tmp.newFile("file.txt").apply { writeText("abc") }
        for (suffix in listOf("tar", "tar.gz")) {
            val pack = io.compress(listOf(src.path), File(tmp.root, "a.$suffix"))
            RandomAccessFile(pack, "rw").use {
                if (suffix == "tar") it.setLength(1024L)
                else {
                    it.seek(it.length() - 8)
                    it.writeInt(12345)
                }
            }
            assertThrows(Exception::class.java) { io.extract(pack, File(tmp.root, "out")) }
            assertFalse(File(tmp.root, "out").exists())
            assertTrue(pack.exists())
            assertNoScratch()
        }
    }

    @Test fun unsafePathsLinksAndDuplicateMembersCannotEscapeOrClobber() {
        for (name in listOf("/root", "../sibling", "x/../y", "C:\\bad.txt", "\\absolute", "x\\..\\file", "a\u0000b")) {
            assertThrows(IllegalArgumentException::class.java) { ArchiveMember(name, false, 0, 0) }
        }
        val existing = tmp.newFile("keep").apply { writeText("safe") }
        for (flag in listOf(TarConstants.LF_SYMLINK, TarConstants.LF_LINK, TarConstants.LF_FIFO, TarConstants.LF_NORMAL)) {
            val pack = tmp.newFile("unsafe-$flag.tar")
            TarArchiveOutputStream(pack.outputStream()).use { tar ->
                tar.putArchiveEntry(TarArchiveEntry("a", flag).apply { linkName = "../keep" })
                tar.closeArchiveEntry()
                tar.putArchiveEntry(TarArchiveEntry("./a"))
                tar.closeArchiveEntry()
            }
            assertThrows(Exception::class.java) { io.extract(pack, File(tmp.root, "out")) }
            assertEquals("safe", existing.readText())
            assertFalse(File(tmp.root, "out").exists())
            assertNoScratch()
        }
    }

    private fun assertNoScratch() {
        assertFalse(tmp.root.listFiles()!!.any { it.name.startsWith(".origami-") })
    }
}
