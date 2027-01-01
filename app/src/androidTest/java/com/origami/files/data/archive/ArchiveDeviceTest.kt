package com.origami.files.data.archive

import android.content.Context
import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.LocalTransfers
import com.origami.files.data.StorageRepository
import com.origami.files.data.deleteTreeNoFollow
import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile as PasswordZip
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.*
import org.junit.Test

// HatchZip initializes its journal directory once per process. All device and
// UI tests must use the same private directory, independent of execution order.
internal class ArchiveTestContext(base: Context) : ContextWrapper(base) {
    override fun getNoBackupFilesDir() = File(baseContext.noBackupFilesDir, "archive-tests")
}

internal abstract class ArchiveDeviceFixture {
    protected val context = InstrumentationRegistry.getInstrumentation().targetContext
    protected val storage = StorageRepository(context)
    protected val root = requireNotNull(context.getExternalFilesDir(null))
    protected val io = LocalTransfers({}, {}, {})

    protected fun runInTemp(block: suspend (File) -> Unit) = runBlocking {
        val dir = Files.createTempDirectory(root.toPath(), "archives-").toFile()
        try {
            withContext(Dispatchers.IO) { block(dir) }
        } finally {
            deleteTreeNoFollow(dir)
        }
    }
}

internal class ArchiveDeviceTest : ArchiveDeviceFixture() {
    @Test fun rarVolumesPreviewFromTheLastPartAndExtractWithAndWithoutEncryption() = runInTemp { dir ->
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val inPlace: InPlaceEngine? = createInPlaceExtractor(ArchiveTestContext(context))
        for (set in listOf(
            listOf("small4.rar", "small4.r00"),
            listOf("small5.part01.rar", "small5.part02.rar"),
            listOf("sec5.part01.rar", "sec5.part02.rar", "sec5.part03.rar"),
        )) {
            val parts = set.map { name ->
                File(dir, name).apply { writeBytes(assets.open(name).use { it.readBytes() }) }
            }
            val last = parts.last()
            val source = ArchiveSource.capture(last)
            val encrypted = set.first().startsWith("sec5")
            assertEquals(encrypted, source.requiresPassword())
            assertEquals(parts.first(), source.file)
            assertTrue(source.split)
            assertFalse(inPlace?.supports(source) == true)
            if (!encrypted) {
                val entry = storage.listZipArchive(last.path).getOrThrow().single { it.name == "last.txt" }
                val preview = storage.extractZipEntryToTemp(last.path, entry.zipEntryPath!!).getOrThrow()
                assertEquals("Last file after the split.", preview.readText().trim())
            }
            val password = if (encrypted) "qa-test" else null
            val saved = io.extract(last, source.destination, password = password)
            assertEquals(13480L, File(saved, "pages.bin").length())
            assertEquals("Last file after the split.", File(saved, "last.txt").readText().trim())
            assertTrue(parts.all(File::isFile))
        }
    }

    @Test fun browsePreviewAndExtractAllWritersOnAndroid() = runInTemp { dir ->
        val folder = File(dir, "資料").apply { mkdir() }
        val text = "Hello, 世界!"
        File(folder, "file.txt").writeText(text)
        File(folder, "empty").mkdir()
        for (format in ArchiveFormat.writable) {
            val pack = io.compress(listOf(folder.path), File(dir, "test.${format.suffix}"))
            val first = storage.listZipArchive(pack.path).getOrThrow().single()
            assertTrue(first.isDirectory && first.isVirtualZipEntry)
            val items = storage.listZipArchive(pack.path, first.zipEntryPath!!).getOrThrow()
            assertTrue(items.any { it.name == "empty" && it.isDirectory })
            val entry = items.single { it.name == "file.txt" }
            val preview = storage.extractZipEntryToTemp(pack.path, entry.zipEntryPath!!).getOrThrow()
            assertEquals(format.name, text, preview.readText())
            val output = io.extract(pack, File(dir, "out"), sync = true)
            assertEquals(text, File(output, "資料/file.txt").readText())
            assertTrue(ArchiveSource.capture(pack).deleteIfUnchanged())
        }
    }

    @Test fun rar5CanBeBrowsedAndPreviewedOnAndroid() = runInTemp { dir ->
        val rar = File(dir, "test.rar")
        rar.writeBytes(Base64.getDecoder().decode(
            "UmFyIRoHAQDFGjMyAwEAANOgHKMcAgIOBA4gitMy1QAAD25vdGVzL2hlbGxvLnR4dE9yaWdhbWkgRmlsZXMKGbI6NQMFAAA=",
        ))
        val entry = storage.listZipArchive(rar.path, "notes").getOrThrow().single()
        assertEquals("hello.txt", entry.name)
        val preview = storage.extractZipEntryToTemp(rar.path, entry.zipEntryPath!!).getOrThrow()
        assertEquals("Origami Files\n", preview.readText())
    }

    @Test fun passwordProtectedZipPreservesOriginalOnFailureAndSuccess() = runInTemp { dir ->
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
        assertTrue(runCatching { io.extract(file, File(dir, "incorrect"), password = "wrong") }.isFailure)
        assertFalse(File(dir, "incorrect").exists())
        val saved = io.extract(file, File(dir, "kept"), password = password)
        assertEquals("abc", File(saved, input.name).readText())
        assertArrayEquals(original, file.readBytes())
    }
}
