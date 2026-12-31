package com.origami.files.data.install

import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ObbArchiveTest {
    @get:Rule val tmp = TemporaryFolder()
    private val pkg = "com.example.game"
    private val main = "main.14.$pkg.obb"
    private val patch = "patch.23.$pkg.obb"
    private val prefix = "Android/obb/$pkg"
    private val content = "game data".toByteArray()

    private fun xapk(vararg paths: String): File = tmp.newFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            paths.forEach {
                zip.putNextEntry(ZipEntry(it))
                zip.write(content)
                zip.closeEntry()
            }
        }
    }

    private fun part(name: String) = ObbPart(name, name, content.size.toLong(), CRC32().apply { update(content) }.value)

    @Test fun recognizesNestedAndFlatFilesAndPreservesExpansionVersions() {
        val file = xapk("$prefix/$main", patch, "README.md")
        val plan = ObbArchive.plan(file, pkg)
        assertEquals(listOf(main, patch), plan.map { it.name })
        val request = ObbRequest(file.path, pkg, 23, "signer", plan, "ROOT")
        assertEquals(request, ObbRequest.decode(request.encode()))
    }

    @Test fun blocksTraversalWrongOwnersDuplicateTargetsAndArbitraryWrites() {
        listOf(
            "../$main", "folder/../$main", "C:/$main", "\\data\\$main", "/$main",
            "Android/obb/com.other.game/$main", "main.1.com.other.game.obb", "$prefix/nested/$main",
        ).forEach { path ->
            assertThrows(path, SplitArchiveException::class.java) { ObbArchive.plan(xapk(path), pkg) }
        }
        assertThrows(SplitArchiveException::class.java) { ObbArchive.plan(xapk(main, "$prefix/$main"), pkg) }
        assertThrows(SplitArchiveException::class.java) { ObbArchive.validate("../victim", listOf(part(main))) }
        listOf("a.txt", "x/a.obb", "foo/../game.obb", ".hidden.obb", "main.1.com.other.game.obb").forEach { name ->
            assertThrows(SplitArchiveException::class.java) { ObbArchive.validate(pkg, listOf(part(name))) }
        }
        assertThrows(SplitArchiveException::class.java) { ObbArchive.validate(pkg, listOf(part(main).copy(size = Long.MAX_VALUE))) }
    }

    @Test fun writesBothFilesOverExistingDataAndPreservesUnrelatedFiles() {
        val root = tmp.newFolder()
        val dir = File(root, prefix).apply { mkdirs() }
        File(dir, main).writeText("old")
        File(dir, "other.obb").writeText("unrelated")
        ObbWriter.write(root, pkg, listOf(part(main), part(patch))) { _, output -> output.write(content) }
        assertEquals(content.decodeToString(), File(dir, main).readText())
        assertEquals(content.decodeToString(), File(dir, patch).readText())
        assertEquals("unrelated", File(dir, "other.obb").readText())
        assertEquals(3, dir.list()!!.size)
    }

    @Test fun truncatedOrCorruptSecondFileNeverReplacesFirst() {
        val root = tmp.newFolder()
        val dir = File(root, prefix).apply { mkdirs() }
        File(dir, main).writeText("old")
        listOf(byteArrayOf(), ByteArray(content.size)).forEach { bad ->
            assertThrows(IOException::class.java) {
                ObbWriter.write(root, pkg, listOf(part(main), part(patch))) { i, output ->
                    output.write(if (i == 0) content else bad)
                }
            }
            assertEquals("old", File(dir, main).readText())
            assertEquals(listOf(main), dir.list()!!.toList())
        }
    }

    @Test fun handlesCancellationAndRollsBackIfASecondDestinationIsADirectory() {
        val root = tmp.newFolder()
        val dir = File(root, prefix).apply { mkdirs() }
        File(dir, main).writeText("old")
        assertThrows(CancellationException::class.java) {
            ObbWriter.write(root, pkg, listOf(part(main))) { _, _ -> throw CancellationException() }
        }
        assertEquals("old", File(dir, main).readText())
        File(dir, patch).mkdir()
        assertThrows(IOException::class.java) {
            ObbWriter.write(root, pkg, listOf(part(main), part(patch))) { _, output -> output.write(content) }
        }
        assertEquals("old", File(dir, main).readText())
        assertFalse(dir.list()!!.any { it.startsWith(".origami") })
    }
}
