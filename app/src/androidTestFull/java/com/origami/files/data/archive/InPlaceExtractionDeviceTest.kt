package com.origami.files.data.archive

import com.github.luben.zstd.ZstdOutputStream
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.util.Random
import java.util.zip.CRC32
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.lingala.zip4j.ZipFile as PasswordZip
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.*
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream

internal class InPlaceExtractionDeviceTest : ArchiveDeviceFixture() {
    private fun newEngine() = createInPlaceExtractor(ArchiveTestContext(context))

    @Test fun inPlaceUsesAnUnusedFolderAndDeletesOnlyTheEmptiedFile() = runInTemp { dir ->
        val engine = newEngine()
        val src = File(dir, "说明.txt").apply { writeText("contents") }
        val keep = File(dir, "bundle").apply { writeText("keep") }
        for (format in ArchiveFormat.writable.filter { it.supportsInPlace }) {
            val pack = io.compress(listOf(src.path), File(dir, "bundle.${format.suffix}"))
            val plan = engine.plan(ArchiveSource.capture(pack), "", null)
            assertTrue(plan.fits)
            assertFalse(plan.output.exists())
            assertTrue(pack.isFile)
            val updates = mutableListOf<ExtractionProgress>()
            assertEquals(format.name, listOf(pack.path), engine.extract(plan, "", updates::add))
            assertEquals("contents", File(plan.output, src.name).readText())
            assertFalse(pack.exists())
            assertEquals("keep", keep.readText())
            assertTrue(updates.isNotEmpty())
            assertFalse(engine.paused().any { it.file == pack })
        }
    }

    @Test fun singleFileStreamsCanReleaseSpaceOnPrimaryStorage() = runInTemp { dir ->
        val engine = newEngine()
        val content = ByteArray(600_000).also { Random(43).nextBytes(it) }
        val codecs = mapOf<String, (OutputStream) -> OutputStream>(
            "gz" to { GZIPOutputStream(it) },
            "bz2" to { BZip2CompressorOutputStream(it) },
            "xz" to { XZOutputStream(it, LZMA2Options(1)) },
            "zst" to { ZstdOutputStream(it).setChecksum(true) },
        )
        for ((ext, codec) in codecs) {
            val file = File(dir, "single-$ext.txt.$ext")
            codec(file.outputStream().buffered()).use { it.write(content) }
            val plan = engine.plan(ArchiveSource.capture(file), "", null)
            assertEquals(listOf(file.path), engine.extract(plan, "") {})
            val output = plan.output.walk().single { it.isFile }
            assertArrayEquals(ext, content, output.readBytes())
        }
    }

    @Test fun passwordProtectedZipWorksInBothModesAndRejectsWrongPasswordBeforeDeletion() = runInTemp { dir ->
        val engine = newEngine()
        val password = "archive-test"
        val file = File(dir, "secure.zip")
        val input = File(dir, "letters.txt").apply { writeText("abc") }
        PasswordZip(file, password.toCharArray()).use { zip ->
            zip.addFile(input, ZipParameters().apply {
                isEncryptFiles = true
                encryptionMethod = EncryptionMethod.AES
            })
        }
        val original = file.readBytes()
        val source = ArchiveSource.capture(file)
        assertTrue(runCatching { engine.plan(source, "", null) }.exceptionOrNull() is ArchivePasswordRequired)
        assertTrue(runCatching { engine.plan(source, "wrong", null) }.isFailure)
        assertTrue(runCatching { io.extract(file, File(dir, "incorrect"), password = "wrong") }.isFailure)
        assertFalse(File(dir, "incorrect").exists())
        val saved = io.extract(file, File(dir, "kept"), password = password)
        assertEquals("abc", File(saved, input.name).readText())
        assertArrayEquals(original, file.readBytes())
        val plan = engine.plan(source, password, null)
        assertEquals(listOf(file.path), engine.extract(plan, password) {})
        assertEquals("abc", File(plan.output, input.name).readText())
        assertFalse(file.exists())
    }

    @Test fun splitSetsFreeOnlyTheirOwnVolumes() = runInTemp { dir ->
        val engine = newEngine()
        val bytes = ByteArray(163_840).also { Random(13).nextBytes(it) }
        val file = File(dir, "data").apply { writeBytes(bytes) }
        for (ext in listOf("7z", "zip", "z01")) {
            val last = File(dir, "split-$ext.zip")
            val first = if (ext == "z01") {
                ZipArchiveOutputStream(last, 65536).use { zip ->
                    zip.putArchiveEntry(ZipArchiveEntry("data"))
                    zip.write(bytes)
                    zip.closeArchiveEntry()
                }
                File(dir, "split-$ext.z01")
            } else {
                val full = io.compress(listOf(file.path), File(dir, "split-$ext.$ext"))
                val packed = full.readBytes()
                (packed.indices step 65536).forEachIndexed { i, offset ->
                    File(dir, "${full.name}.00${i + 1}").writeBytes(
                        packed.copyOfRange(offset, minOf(offset + 65536, packed.size)),
                    )
                }
                File(dir, "${full.name}.001")
            }
            val other = File(dir, "${first.name}.bak").apply { writeText("unrelated") }
            val volumes = archiveVolumes(first)
            assertEquals(3, volumes.size)
            val plan = engine.plan(ArchiveSource.capture(first), "", null)
            assertEquals(volumes.map { it.path }.toSet(), engine.extract(plan, "") {}.toSet())
            assertTrue(volumes.none(File::exists))
            assertArrayEquals(bytes, File(plan.output, "data").readBytes())
            assertEquals("unrelated", other.readText())
        }
    }

    @Test fun replacedArchiveCannotBeConsumedAfterPlanning() = runInTemp { dir ->
        val engine = newEngine()
        val src = File(dir, "test.txt").apply { writeText("original") }
        val packed = io.compress(listOf(src.path), File(dir, "archive.zip"))
        val plan = engine.plan(ArchiveSource.capture(packed), "", null)
        val time = Files.getLastModifiedTime(packed.toPath())
        val original = File(dir, "old")
        Files.move(packed.toPath(), original.toPath())
        original.copyTo(packed)
        Files.setLastModifiedTime(packed.toPath(), time)
        assertFalse(plan.source.deleteIfUnchanged())
        assertTrue(runCatching { engine.extract(plan, "") {} }.isFailure)
        assertArrayEquals(original.readBytes(), packed.readBytes())
        assertFalse(plan.output.exists())
    }

    @Test fun pauseAfterARealCutThenResumeUsingTheJournal() = interruptedZip(restore = false)

    @Test fun rebuildingTheRemainderPreservesAllFilesAcrossArchiveAndOutput() = interruptedZip(restore = true)

    private fun interruptedZip(restore: Boolean) = runInTemp { dir ->
        val pack = File(dir, "many.zip")
        val bytes = ByteArray(16 * 1024).also { Random(42).nextBytes(it) }
        val crc = CRC32().apply { update(bytes) }.value
        val count = 1800
        ZipOutputStream(pack.outputStream().buffered()).use { zip ->
            repeat(count) { i ->
                zip.putNextEntry(ZipEntry("file-$i.bin").apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    compressedSize = size
                    this.crc = crc
                })
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val original = pack.length()
        val engine = newEngine()
        val plan = engine.plan(ArchiveSource.capture(pack), "", null)
        assertTrue(plan.required < plan.normal)
        var sawCut = false
        kotlinx.coroutines.coroutineScope {
            val worker = launch {
                engine.extract(plan, "") { progress ->
                    if (progress.freed > 0 && pack.length() in 1 until original) {
                        sawCut = true
                        cancel()
                    }
                }
            }
            worker.join()
        }
        assertTrue("The archive must shrink before completion", sawCut)
        val next = newEngine()
        val paused = next.paused().single { it.file == pack }
        assertTrue(paused.freed in 1 until original)
        assertEquals(plan.output, paused.output)
        if (restore) {
            next.restore(ArchiveSource.capture(pack), paused, "")
            assertFalse(next.paused().any { it.file == pack })
            ZipFile(pack).use { rest ->
                assertTrue(rest.size() in 1 until count)
                repeat(count) {
                    val name = "file-$it.bin"
                    val output = File(plan.output, name)
                    val member = rest.getEntry(name)
                    assertTrue(output.exists() xor (member != null))
                    val content = if (member != null) rest.getInputStream(member).use { it.readBytes() }
                        else output.readBytes()
                    assertArrayEquals(name, bytes, content)
                }
            }
            return@runInTemp
        }
        val resume = next.plan(ArchiveSource.capture(pack), "", paused)
        assertEquals(listOf(pack.path), next.extract(resume, "") {})
        assertFalse(pack.exists())
        assertFalse(next.paused().any { it.file == pack })
        assertEquals(count, plan.output.listFiles()!!.size)
        repeat(count) { assertArrayEquals(bytes, File(plan.output, "file-$it.bin").readBytes()) }
    }
}
