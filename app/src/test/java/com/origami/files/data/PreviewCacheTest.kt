package com.origami.files.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class PreviewCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun trimRechecksPinsAfterAcquiringTheFileLock() = runBlocking {
        val beforeLock = CompletableDeferred<Unit>()
        val touched = CompletableDeferred<Unit>()
        val resume = CountDownLatch(1)
        val target = object : File(tmp.root, "./cached") {
            override fun setLastModified(time: Long): Boolean =
                super.setLastModified(time).also { touched.complete(Unit) }
        }
        target.writeText("abc")
        val candidate = object : File(tmp.root, "cached") {
            // Pause during the size scan, before the eviction pass takes any file lock.
            override fun length(): Long {
                beforeLock.complete(Unit)
                check(resume.await(10, TimeUnit.SECONDS))
                return super.length()
            }
        }
        val root = object : File(tmp.root.path) {
            override fun listFiles(): Array<File> = if (target.exists()) arrayOf(candidate) else emptyArray()
        }
        val cache = PreviewCache(root, maxBytes = 2)
        withTimeout(10_000) {
            val trim = async { cache.trim() }
            try {
                beforeLock.await()
                val hit = async { cache.load(target, 3) { error("Expected a cache hit") } }
                touched.await()
                // find() takes the same lock, so load() has now registered its pin.
                assertNotNull(cache.find(target, 3))
                resume.countDown()
                trim.await()
                assertEquals("abc", hit.await().readText())
            } finally {
                resume.countDown()
            }
        }
        cache.trim()
        assertFalse(target.exists())
    }

    @Test fun unnormalizedPathStillPinsActiveFileDuringTrim() = runBlocking {
        val touched = CompletableDeferred<Unit>()
        val resume = CountDownLatch(1)
        val canonical = File(tmp.root, "cached")
        canonical.writeText("abc")
        val unnormalized = object : File(tmp.root, "./cached") {
            override fun setLastModified(time: Long): Boolean {
                // The hit owns the alias lock but has not registered the active path yet.
                val result = super.setLastModified(time)
                touched.complete(Unit)
                check(resume.await(10, TimeUnit.SECONDS))
                return result
            }
        }
        val cache = PreviewCache(tmp.root, maxBytes = 2)
        withTimeout(10_000) {
            val hit = async { cache.load(unnormalized, 3) { error("Expected a cache hit") } }
            try {
                touched.await()
                cache.trim()
                assertTrue(canonical.exists())
            } finally {
                resume.countDown()
            }
            assertEquals("abc", hit.await().readText())
        }
        cache.trim()
        assertFalse(canonical.exists())
    }

    @Test fun explicitProtectionAcceptsAnAliasOfTheScannedPath() = runBlocking {
        val cache = PreviewCache(tmp.root, maxBytes = 2)
        val file = tmp.newFile("cached").apply { writeText("abc") }
        cache.trim(setOf(File(tmp.root, "./cached")))
        assertTrue(file.exists())
        cache.trim()
        assertFalse(file.exists())
    }

    @Test fun simultaneousReadersShareOneCompleteDownload() = runBlocking {
        val cache = PreviewCache(tmp.root)
        val dest = cache.target("nas", "photos/a.jpg", "a.jpg", 4, 123)
        val writes = AtomicInteger()
        val readers = List(6) {
            async {
                cache.load(dest, 4) { staging ->
                    writes.incrementAndGet()
                    staging.writeText("test")
                    delay(10)
                    assertFalse(dest.exists())
                }.readText()
            }
        }
        assertEquals(List(6) { "test" }, readers.awaitAll())
        assertEquals(1, writes.get())
    }

    @Test fun differentSourcesAndVersionsHaveIndependentKeys() {
        val cache = PreviewCache(tmp.root)
        val original = cache.target("nas", "a", "a", 4, 1)
        assertNotEquals(original, cache.target("usb", "a", "a", 4, 1))
        assertNotEquals(original, cache.target("nas", "a", "a", 5, 1))
        assertNotEquals(original, cache.target("nas", "a", "a", 4, 2))
        val image = SmbImageRequest("id", "path", source = "first", sizeBytes = 4)
        assertNotEquals(image.cacheKey(), image.copy(source = "second").cacheKey())
        assertNotEquals(image.cacheKey(), image.copy(sizeBytes = 5).cacheKey())
    }

    @Test fun failedWriteCanBeRetriedWithoutAnExtraCopy() = runBlocking {
        val cache = PreviewCache(tmp.root)
        val dest = cache.target("sftp", "/music", "music", 2, 0)
        val first = runCatching { cache.load(dest, 2) { it.writeText("x") } }
        assertTrue(first.isFailure)
        assertNull(cache.find(dest, 2))
        val result = cache.load(dest, 2) { it.writeText("ok") }
        assertEquals(dest, result)
        assertEquals("ok", result.readText())
        assertEquals(1, dest.parentFile!!.listFiles()!!.size)
    }

    @Test fun leastRecentlyUsedFileEvictedWhileArchiveAndStagingRemain() = runBlocking {
        val cache = PreviewCache(tmp.root, maxBytes = 8)
        val archive = cache.target("nas", "z", "z.zip", 4, 1)
        val old = cache.target("nas", "a", "a.txt", 4, 1)
        val entry = cache.target("zip", "z/b", "b.txt", 4, 1)
        val staging = File(tmp.newFolder(".origami-test"), "payload").apply { writeText("in progress") }
        for (file in listOf(archive, old)) cache.load(file, 4) { it.writeText("test") }
        old.setLastModified(1000)
        cache.load(entry, 4, protect = archive) { it.writeText("text") }
        assertFalse(old.exists())
        assertTrue(staging.exists())
        assertTrue(archive.exists())
        assertTrue(entry.exists())
    }

    @Test fun apkUsesContentEvenWhenSizeAndTimestampStayTheSame() = runBlocking {
        val cache = PreviewCache(tmp.newFolder("cache"))
        val source = tmp.newFile("app.apk.1").apply { writeText("release-A") }
        val time = source.lastModified()
        val first = cache.stageApk(source)
        source.writeText("release-B")
        assertTrue(source.setLastModified(time))
        val second = cache.stageApk(source)
        assertNotEquals(first, second)
        assertEquals("app.apk", second.name)
        assertEquals("release-A", first.readText())
        assertEquals("release-B", second.readText())
        assertTrue(source.setLastModified(time + 10000))
        assertEquals(second, cache.stageApk(source))
    }

    @Test fun mixedCaseApkGetsCanonicalNameAndConcurrentOpensShareOneFile() = runBlocking {
        val root = tmp.newFolder("staged")
        val cache = PreviewCache(root)
        val source = tmp.newFile("app.APK.1").apply { writeText("content") }
        val copies = List(3) { async { cache.stageApk(source) } }.awaitAll()
        assertEquals(1, copies.distinct().size)
        assertEquals("app.apk", copies.first().name)
        assertEquals(1, root.walkTopDown().count { it.isFile })
        assertEquals("content", source.readText())
    }
}
