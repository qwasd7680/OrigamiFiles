package com.origami.files.data

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheSafetyDeviceTest {
    @Test fun cleanupNeverFollowsDirectoryOrLeafLinksEvenAfterAScan() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "cache-links-").toFile()
        try {
            val root = File(dir, "cache").apply { mkdir() }
            val previews = PreviewCache(File(root, "remote_preview"), maxBytes = 1L)
            val cleaner = AppCacheCleaner(root, previews)
            val outside = File(dir, "originals").apply { mkdir() }
            val original = File(outside, "original.apk").apply { writeText("keep") }
            val preview = previews.target("local", "a.zip", "original.apk", 4, 0)
            val version = preview.parentFile!!
            version.parentFile!!.mkdirs()
            val updates = File(root, "updates").apply { mkdir() }
            val staged = File(updates, "original.apk").apply { writeText("data") }
            val leaf = File(updates, "alias.apk")
            Files.createSymbolicLink(leaf.toPath(), original.toPath())
            Files.createSymbolicLink(version.toPath(), outside.toPath())
            val snapshot = cleaner.scan()
            assertEquals(listOf(staged), snapshot.items.map { it.file })
            previews.trim()
            assertTrue(Files.isSymbolicLink(version.toPath()))
            check(updates.renameTo(File(root, "old-updates")))
            Files.createSymbolicLink(updates.toPath(), outside.toPath())
            assertEquals(CacheClearResult(0, 0, 1), cleaner.clear(snapshot, CacheGroup.entries.toSet()))
            assertTrue(cleaner.scan().items.isEmpty())
            Files.createSymbolicLink(File(root, "dangling").toPath(), File(outside, "missing").toPath())
            deleteTreeNoFollow(root)
            assertTrue(!root.exists())
            assertEquals("keep", original.readText())
        } finally {
            deleteTreeNoFollow(dir)
        }
    }
}
