package com.origami.files.data.archive

import com.origami.files.data.LocalTransfers
import java.io.File
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RarVolumesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val io = LocalTransfers({}, {}, {})

    // Created from deterministic binary test data and last.txt, split using
    // RAR 6.24 (-ma4 -vn) and 7.30 (-ma5), using a 1000-byte volume size.
    private fun part(resource: String, name: String = resource): File = tmp.newFile(name).also { file ->
        requireNotNull(javaClass.getResourceAsStream("/rar/$resource")).use { input ->
            file.outputStream().use { input.copyTo(it) }
        }
    }

    private fun verify(file: File) {
        assertEquals(13480L, file.length())
        val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals("7bb055254c3dc09a2feeaabb5ba4a9573260c2a3a06ccedf252cc33f7d6e753c", hash)
    }

    @Test fun multipartArchiveHasOneLogicalEntryAndCanOpenFromTheSecondVolume() {
        val first = part("small5.part01.rar", "旅行.part1.RAR")
        val last = part("small5.part02.rar", "旅行.part2.rar")
        val source = ArchiveSource.capture(last)
        assertEquals(first, source.file)
        assertEquals("旅行", source.destination.name)
        assertTrue(source.split)
        assertFalse(source.deleteIfUnchanged())
        val index = ArchiveReader(first) {}.index()
        assertEquals(setOf("pages.bin", "last.txt"), index.map { it.norm }.toSet())
        assertEquals(2, index.size)
        val preview = File(tmp.root, "preview")
        extractPreview(last, "pages.bin", preview) {}
        verify(preview)
        val output = io.extract(last, source.destination)
        verify(File(output, "pages.bin"))
        assertEquals("Last file after the split.", File(output, "last.txt").readText().trim())
    }

    @Test fun legacyVolumeSetStartsAtRarAndKeepsEveryPart() {
        val first = part("small4.rar")
        val next = part("small4.r00")
        assertEquals(listOf(first, next), archiveVolumes(first))
        assertEquals(archiveVolumes(first), archiveVolumes(next))
        verify(File(io.extract(first, File(tmp.root, "old")), "pages.bin"))
        assertTrue(first.isFile && next.isFile)
    }

    @Test fun encryptedFilesUseTheLastPartChecksumAndDoNotPublishOnError() {
        val first = part("sec5.part01.rar")
        part("sec5.part02.rar")
        part("sec5.part03.rar")
        val source = ArchiveSource.capture(first)
        assertTrue(source.requiresPassword())
        assertThrows(Exception::class.java) { io.extract(first, source.destination) }
        assertFalse(source.destination.exists())
        verify(File(io.extract(first, source.destination, password = "qa-test"), "pages.bin"))
    }

    @Test fun aGapOrDuplicateNumberIsRejectedAndPartsSortNumerically() {
        val volumes = (1..12).map { "楼层.part$it.rar" }
        assertEquals(volumes, archiveVolumeNames(volumes.first(), volumes.reversed().asSequence()))
        assertThrows(IllegalStateException::class.java) {
            archiveVolumeNames(volumes.first(), (volumes - volumes[7]).asSequence())
        }
        assertThrows(IllegalStateException::class.java) {
            archiveVolumeNames(volumes.first(), (volumes + "楼层.part01.rar").asSequence())
        }
    }

    @Test fun legacyNumberingIgnoresOtherFormatsAndCrossesTheHundredthPart() {
        val files = listOf("book.rar", "book.r00", "book.r01")
        val siblings = files + listOf("book.z01", "book.zip", "book.s01", "book.notes.r00")
        assertEquals(files, archiveVolumeNames("book.r01", siblings.asSequence()))
        val extended = listOf("book.rar") + (0..99).map { "book.r" + it.toString().padStart(2, '0') } + "book.s00"
        assertEquals(extended, archiveVolumeNames("book.rar", extended.shuffled().asSequence()))
        assertThrows(IllegalStateException::class.java) {
            archiveVolumeNames("book.rar", (files - "book.r00").asSequence())
        }
    }

    @Test fun incompleteOrReorderedVolumesCannotPublish() {
        val first = part("small5.part01.rar")
        val output = File(tmp.root, "out")
        assertThrows(Exception::class.java) { io.extract(first, output) }
        assertFalse(output.exists())
        val last = part("small5.part02.rar")
        val bytes = first.readBytes()
        first.writeBytes(last.readBytes())
        last.writeBytes(bytes)
        assertThrows(Exception::class.java) { io.extract(first, output) }
        assertFalse(output.exists())
        assertTrue(first.exists() && last.exists())
    }

    @Test fun aCorruptPayloadLeavesNoPartialOutput() {
        val first = part("small5.part01.rar")
        val last = part("small5.part02.rar")
        val original = ArchiveSource.capture(first)
        last.writeBytes(last.readBytes().apply { this[310] = (this[310].toInt() xor 1).toByte() })
        last.setLastModified(last.lastModified() + 3000)
        assertThrows(IllegalStateException::class.java) { original.verify() }
        assertThrows(Exception::class.java) { io.extract(first, original.destination) }
        assertFalse(original.destination.exists())
        assertFalse(tmp.root.listFiles()!!.any { it.name.startsWith(".origami-") })
    }
}
