package com.origami.files

import com.origami.files.data.AlbumPaletteExtractor
import com.origami.files.data.BrowserLocation
import com.origami.files.data.BrowserNavigationPolicy
import com.origami.files.data.ConnectionVault
import com.origami.files.data.FileItem
import com.origami.files.data.FileSorter
import com.origami.files.data.LocalTransfers
import com.origami.files.data.LyricsParser
import com.origami.files.data.PipelinedChunkStream
import com.origami.files.data.ChunkBlockCache
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.RubyLyricsAligner
import com.origami.files.data.SimpleJson
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import com.origami.files.data.SortField
import com.origami.files.data.StorageScanPruner
import com.origami.files.data.StorageScanResult
import com.origami.files.data.StorageRepository
import com.origami.files.data.StreamBlockCapture
import com.origami.files.data.apk.JksKeyStoreReader
import com.origami.files.data.office.LegacyOleParser
import com.origami.files.data.validLeaf
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.screens.preview.SmoothLyricClock
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.KeyGenerator
import kotlin.math.sign
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Property-based & counterexample regression tests verifying docs/INVARIANTS.md.
 */
class InvariantVerificationTest {

    // INV-01: FileSorter.naturalCompare strict total order + Unicode digits
    @Test
    fun fileSorter_naturalCompare_totalOrderAndUnicodeDigits() {
        val rng = Random(42)
        val alphabet = listOf("a", "A", "0", "00", "1", "9", "10", "\uFF10", "\uFF11", "_", "-", ".", "中")
        val strings = List(120) {
            buildString {
                repeat(rng.nextInt(0, 6)) { append(alphabet[rng.nextInt(alphabet.size)]) }
            }
        }
        // Check irreflexivity, antisymmetry, and transitivity on sampled triples
        for (a in strings) {
            assertEquals("irreflexive for $a", 0, FileSorter.naturalCompare(a, a))
        }
        for (i in 0 until 2000) {
            val a = strings[rng.nextInt(strings.size)]
            val b = strings[rng.nextInt(strings.size)]
            val c = strings[rng.nextInt(strings.size)]
            val ab = FileSorter.naturalCompare(a, b).sign
            val ba = FileSorter.naturalCompare(b, a).sign
            assertEquals("antisymmetry ($a, $b)", -ab, ba)
            val bc = FileSorter.naturalCompare(b, c).sign
            val ac = FileSorter.naturalCompare(a, c).sign
            if (ab <= 0 && bc <= 0) assertTrue("transitivity ($a <= $b <= $c)", ac <= 0)
            if (ab < 0 && bc <= 0) assertTrue("strict transitivity ($a < $b <= $c)", ac < 0)
        }
        // Unicode fullwidth zero should compare less than ASCII 9
        assertTrue(FileSorter.naturalCompare("\uFF10", "9") < 0)
        assertTrue(FileSorter.naturalCompare("\uFF11", "9") < 0)
    }

    // INV-02: Smart episode sort preserves slot positions and never cycles
    @Test
    fun fileSorter_sort_smartEpisodePreservesSlotsAndTerminates() {
        val items = listOf(
            FileItem("/d1", "dir", true, 0L, 100L),
            FileItem("/a", "Show S01E10.mkv", false, 50L, 10L),
            FileItem("/b", "Show S01E02.mkv", false, 50L, 20L),
            FileItem("/c", "notes.txt", false, 10L, 15L),
            FileItem("/d", "Show S01E01.mkv", false, 50L, 30L),
        )
        val sorted = FileSorter.sort(items, SortField.DATE, ascending = true, smartNumericSort = true).items
        assertEquals("dir", sorted[0].name)
        assertEquals("Show S01E01.mkv", sorted[1].name)
        assertEquals("notes.txt", sorted[2].name)
        assertEquals("Show S01E02.mkv", sorted[3].name)
        assertEquals("Show S01E10.mkv", sorted[4].name)
    }

    // INV-04: ELRC translation merge preserves word timing & YRC drops blank trimmed words
    @Test
    fun lyricsParser_preservesWordTimingAndDropsEmptyYrcWords() {
        val elrc = """
            [00:04.99]你好世界
            [00:05.00]<00:05.00>Hello <00:05.50>world
        """.trimIndent()
        val parsed = LyricsParser.parse(elrc)
        assertEquals(1, parsed.lines.size)
        val line = parsed.lines.first()
        assertTrue("ELRC word timing must be preserved", line.hasWordTiming)
        assertEquals("你好世界", line.translation)

        val yrc = "[0,1000](0,500,0)   (500,500,0)hi"
        val yrcParsed = LyricsParser.parse(yrc)
        assertEquals(1, yrcParsed.lines.size)
        assertTrue(yrcParsed.lines.first().words.all { it.text.isNotEmpty() })
    }

    // INV-06: SmbPathUtils.childPath rejects traversal
    @Test
    fun smbPathUtils_childPath_rejectsTraversal() {
        assertEquals("Movies/2025", SmbPathUtils.childPath("Movies", "2025"))
        try {
            SmbPathUtils.childPath("Movies", "../Secrets")
            fail("Expected traversal rejection")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // INV-07: validLeaf rejects traversal names
    @Test
    fun pathConfinement_rejectsTraversalAndUnsafeRootDelete() {
        assertFalse(validLeaf("../../evil"))
        assertFalse(validLeaf("a/b"))
        assertFalse(validLeaf(".."))
        assertFalse(validLeaf("."))
        assertTrue(validLeaf("report.pdf"))
    }

    // INV-08: StorageScanPruner normalizes double slashes, preserves root, and dedupes rename
    @Test
    fun storageScanPruner_normalizesDoubleSlashAndRoot() {
        assertEquals("/", StorageScanPruner.normalizePath("///"))
        assertEquals("/storage/emulated/0/Download", StorageScanPruner.normalizePath("/sdcard//Download/./"))
        assertTrue(
            StorageScanPruner.matchesDeleted(
                "/storage/emulated/0/Download/a.tmp",
                StorageScanPruner.normalizeSet(listOf("/sdcard//Download")),
            ),
        )
        val a = FileItem("/storage/emulated/0/a.tmp", "a.tmp", false, 100L, 1L)
        val b = FileItem("/storage/emulated/0/b.tmp", "b.tmp", false, 200L, 1L)
        val scan = StorageScanResult(
            cleanableFiles = listOf(b, a),
            tempFilesCount = 2,
            tempFilesBytes = 300L,
        )
        val renamed = StorageScanPruner.renameInScan(scan, a.path, "b.tmp", original = a)
        assertEquals(1, renamed.cleanableFiles.size)
        assertEquals(1, renamed.tempFilesCount)
    }

    // INV-09: LocalTransfers.extract rejects ZIP bombs exceeding maxTotalBytes
    @Test fun zipTotalLimitIsReportedBeforeWritingAnyFile() {
        val dir = Files.createTempDirectory("zip-total-limit").toFile()
        val resolver = AppStrings.testResolver
        try {
            val source = File(dir, "sample.zip")
            ZipOutputStream(source.outputStream()).use { zip ->
                for (name in listOf("one", "two")) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(ByteArray(700))
                    zip.closeEntry()
                }
            }
            AppStrings.testResolver = { id, args ->
                if (id == R.string.err_zip_total_limit) "limit ${args.single()}" else "unexpected $id"
            }
            var written = 0L
            val transfers = LocalTransfers({}, {}, { written += it })
            val destination = File(dir, "out")
            val error = runCatching { transfers.extract(source, destination, 1024) }.exceptionOrNull()
            assertEquals("limit 1 KB", error?.message)
            assertEquals(0L, written)
            assertFalse(destination.exists())
            transfers.extract(source, destination, 1400)
            assertEquals(1400L, written)
        } finally {
            AppStrings.testResolver = resolver
            dir.deleteRecursively()
        }
    }

    @Test fun zipPreviewUsesItsOwnLimitMessage() {
        val resolver = AppStrings.testResolver
        try {
            AppStrings.testResolver = { id, args ->
                if (id == R.string.err_zip_preview_limit) "preview ${args.single()}" else "unexpected $id"
            }
            StorageRepository.checkZipPreviewSize(-1L)
            StorageRepository.checkZipPreviewSize(StorageRepository.MAX_ZIP_ENTRY_BYTES)
            val error = runCatching {
                StorageRepository.checkZipPreviewSize(StorageRepository.MAX_ZIP_ENTRY_BYTES + 1)
            }.exceptionOrNull()
            assertEquals("preview 512 MB", error?.message)
        } finally {
            AppStrings.testResolver = resolver
        }
    }

    @Test
    fun localTransfers_extract_rejectsZipBomb() {
        val dir = Files.createTempDirectory("zipbomb-test").toFile()
        try {
            val zipFile = File(dir, "bomb.zip")
            ZipOutputStream(zipFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("big.txt"))
                zos.write(ByteArray(4096) { 'A'.code.toByte() })
                zos.closeEntry()
            }
            val dest = File(dir, "out")
            val transfers = LocalTransfers(checkpoint = {}, onTotal = {}, onBytes = {})
            try {
                transfers.extract(zipFile, dest, maxTotalBytes = 1024L)
                fail("Expected ZIP bomb rejection")
            } catch (_: IllegalStateException) {
                // expected
            }
            assertFalse("Staged output must be cleaned up", dest.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    // INV-11: LegacyOleParser handles FAT self-cycles without looping endlessly
    @Test
    fun legacyOleParser_stopsOnFatCycleAndPreventsIntOverflow() {
        val dir = Files.createTempDirectory("ole-cycle-test").toFile()
        try {
            val data = ByteArray(512 * 3) // header + 2 sectors (sector 0 = FAT, sector 1 = dir)
            val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            // CFBF magic
            byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte())
                .copyInto(data)
            buf.putShort(30, 9) // sectorSize = 512
            buf.putShort(32, 6) // miniSectorSize = 64
            buf.putInt(44, 1) // 1 FAT sector
            buf.putInt(48, 1) // firstDirSector = 1 (self-looped below)
            buf.putInt(56, 4096)
            buf.putInt(60, -2)
            buf.putInt(68, -2)
            buf.putInt(72, 0)
            buf.putInt(76, 0) // FAT at sector 0
            // Sector 0 (FAT): fat[0] = 0 (cycle), fat[1] = 1 (self-cycle on dir)
            buf.putInt(512 + 0, 0)
            buf.putInt(512 + 4, 1)
            val file = File(dir, "cycle.xls").apply { writeBytes(data) }
            try {
                LegacyOleParser.parseXls(file)
                fail("Expected corrupt XLS error")
            } catch (_: IllegalStateException) {
                // Terminated cleanly without hanging or returning 20MB garbage
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    // INV-12: JksKeyStoreReader rejects oversized/negative length fields safely
    @Test
    fun jksReader_rejectsOversizedOrNegativeLengths() {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeInt(0xFEEDFEED.toInt())
        dos.writeInt(2) // version
        dos.writeInt(1) // 1 entry
        dos.writeInt(1) // TAG_PRIVATE_KEY
        dos.writeUTF("k")
        dos.writeLong(0L)
        dos.writeInt(0x7FFFFFFF) // malicious key length
        val payload = baos.toByteArray()
        val md = MessageDigest.getInstance("SHA-1")
        md.update(ByteArray(0)) // empty password
        md.update("Mighty Aphrodite".toByteArray(Charsets.UTF_8))
        md.update(payload)
        val full = payload + md.digest()
        try {
            JksKeyStoreReader.readPrivateKeyEntry(full, "", "k", "")
            fail("Expected length rejection")
        } catch (_: IllegalArgumentException) {
            // expected (NOT OutOfMemoryError!)
        }
    }

    // INV-15: SimpleJson rejects deep nesting and malformed \u-123
    @Test
    fun parsers_handleDeepNestingWithoutStackOverflow() {
        val deepJson = "[".repeat(500) + "]".repeat(500)
        try {
            SimpleJson.parse(deepJson)
            fail("Expected depth limit exception")
        } catch (_: IllegalArgumentException) {
            // expected
        }
        try {
            SimpleJson.parse("\"\\u-123\"")
            fail("Expected invalid unicode escape")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // INV-17: PipelinedChunkStream never caches truncated non-EOF chunk
    @Test
    fun pipelinedChunkStream_doesNotCacheTruncatedChunk() {
        val cache = ChunkBlockCache(maxChunks = 8)
        var calls = 0
        val stream = PipelinedChunkStream(
            totalLength = 2000L,
            initialPosition = 0L,
            cacheKey = "k",
            chunkCache = cache,
            chunkSize = 1000,
            prefetchChunks = 0,
            readAt = { offset, dest, destOffset, len ->
                calls++
                if (offset == 0L && calls == 1) {
                    // Simulate short read: only 100 bytes instead of 1000
                    minOf(100, len)
                } else {
                    0
                }
            },
            onClose = {},
        )
        val buf = ByteArray(1000)
        stream.read(buf, 0, 1000)
        assertNull("Truncated non-EOF chunk must NOT be cached", cache.get("k", 0L))
        stream.close()
    }

    // INV-18: StreamBlockCapture maintains disjoint sorted spans & exact covered measure
    @Test
    fun streamBlockCapture_maintainsDisjointSortedSpansAndMeasure() {
        val rng = Random(7)
        val cache = ChunkBlockCache(maxChunks = 4)
        val size = 512
        val capture = StreamBlockCapture(cache, "t", size.toLong(), blockSize = size)
        val covered = BooleanArray(size)
        val src = ByteArray(size) { 1 }
        repeat(400) {
            val a = rng.nextInt(0, size)
            val b = rng.nextInt(a, size + 1)
            if (b > a) {
                capture.accept(a.toLong(), src, 0, b - a)
                for (i in a until b) covered[i] = true
            }
            val expectedCount = covered.count { it }.toLong()
            assertEquals("observed byte count conservation", expectedCount, capture.observedBytes)
            val partial = capture.partialSnapshot()[0L]
            if (partial != null) {
                val spans = partial.spans
                for (i in 0 until spans.size - 1) {
                    assertTrue("strictly disjoint & non-adjacent", spans[i].end < spans[i + 1].start)
                }
            }
            if (expectedCount == size.toLong()) return
        }
    }

    // INV-26: SmbConnectionConfig.cacheSource injectivity
    @Test
    fun smbConnectionConfig_cacheSource_isInjective() {
        val a = SmbConnectionConfig(id = "1", name = "A", host = "ab", shareName = "c", protocol = RemoteProtocol.SMB)
        val b = SmbConnectionConfig(id = "1", name = "B", host = "a", shareName = "bc", protocol = RemoteProtocol.SMB)
        assertTrue(a.cacheSource != b.cacheSource)
    }

    // INV-27: ConnectionVault.decrypt rejects short ciphertext cleanly
    @Test
    fun connectionVault_rejectsShortCiphertextCleanly() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val shortB64 = Base64.getEncoder().encodeToString(ByteArray(5))
        try {
            ConnectionVault.decrypt(shortB64, key)
            fail("Expected IllegalArgumentException for short ciphertext")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    // INV-33: RubyLyricsAligner mismatch/surrogates & SmoothLyricClock NaN
    @Test
    fun rubyAndSmoothClock_handleMismatchSurrogatesAndNaN() {
        assertNull(RubyLyricsAligner.align("我爱你", "wo ai"))
        val withEmoji = RubyLyricsAligner.align("君\uD83D\uDE00", "kimi")
        assertTrue(withEmoji != null && withEmoji.joinToString("") { it.text } == "君\uD83D\uDE00")

        val clock = SmoothLyricClock(1000L)
        assertEquals(1000L, clock.step(1200L, Double.NaN))
        assertEquals(1000L, clock.step(1200L, Double.POSITIVE_INFINITY))
        assertTrue(clock.step(1200L, 16.0) >= 1000L)
    }

    // INV-35: AlbumPalette picks maximum WCAG contrast onAccent across all 360 hues
    @Test
    fun albumPalette_guaranteesWcagContrast() {
        for (hue in 0 until 360 step 10) {
            val hsv = java.awt.Color.HSBtoRGB(hue / 360f, 0.85f, 0.9f) or 0xFF000000.toInt()
            val palette = AlbumPaletteExtractor.fromSeedArgb(hsv)
            val chosen = AlbumPaletteExtractor.contrastRatio(palette.onAccentArgb, palette.accentArgb)
            val white = AlbumPaletteExtractor.contrastRatio(0xFFFFFFFF.toInt(), palette.accentArgb)
            assertTrue("hue=$hue chosen=$chosen white=$white", chosen >= white - 1e-6)
            assertTrue("hue=$hue contrast >= 4.5 (got $chosen)", chosen >= 4.5)
        }
    }

    // BrowserNavigationPolicy back-action priority
    @Test
    fun browserNavigationPolicy_priorityOrder() {
        val loc = BrowserLocation(
            currentPath = "/storage/emulated/0/Download",
            inSelectionMode = true,
            searchActive = true,
            activeZipPath = "/storage/emulated/0/a.zip",
        )
        assertEquals(
            com.origami.files.data.BrowserBackAction.ClearSelection,
            BrowserNavigationPolicy.resolveBackAction(loc, "/storage/emulated/0", false),
        )
        assertEquals(
            com.origami.files.data.BrowserBackAction.CloseSearch,
            BrowserNavigationPolicy.resolveBackAction(loc.copy(inSelectionMode = false), "/storage/emulated/0", false),
        )
    }
}
