package com.origami.files.data

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppCacheCleanerTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root get() = File(tmp.root, "cache")
    private val previews by lazy { PreviewCache(File(root, "remote_preview")) }
    private val token = "1".repeat(32)
    private val digest = "f".repeat(64)
    private fun seed(path: String, contents: String = "data") = File(root, path).apply {
        parentFile!!.mkdirs()
        writeText(contents)
    }

    @Test fun onlyPublishedEntriesInSelectedGroupsAreRemoved() = runBlocking {
        var resets = 0
        val cleaner = AppCacheCleaner(root, previews, resetImages = { resets++ })
        val preview = seed("remote_preview/$token/book.docx", "preview")
        val thumb = seed("origami_media_thumbs/$digest.jpg")
        val artwork = seed("video_artwork/$token.img")
        val lyrics = seed("online_lyrics/$token.json")
        val catalog = seed("online_lyrics/lrcshare_catalog.cache")
        val timings = seed("lyric-timings/$digest")
        val apk = seed("updates/old.apk")
        val protected = listOf(
            "updates/new.apk.part", "remote_preview/$token/.origami-write", "remote_preview/root.apk",
            "remote_preview/$token/sub/file", "origami_media_thumbs/other.jpg", "video_artwork/$token.img.tmp",
            "online_lyrics/selection.json", "lyric-timings/writing.tmp", "split_installs/parts/base.apk",
            "nla-remote-tmp/audio", "font-active.sfnt", "../files/player_media_index.tsv", "../no_backup/nla-v3/model",
        ).map { seed(it) }
        val snapshot = cleaner.scan()
        assertEquals(31L, snapshot.total)
        assertEquals(8L, snapshot.sizes[CacheGroup.IMAGES])
        assertEquals(8L, snapshot.sizes[CacheGroup.LYRICS])
        assertEquals(CacheClearResult(15, 3, 0), cleaner.clear(snapshot, setOf(CacheGroup.IMAGES, CacheGroup.PREVIEWS)))
        assertTrue(listOf(preview, thumb, artwork).none(File::exists))
        assertTrue(listOf(lyrics, catalog, timings, apk).all(File::exists))
        assertEquals(CacheClearResult(16, 4, 0), cleaner.clear(cleaner.scan(), CacheGroup.entries.toSet()))
        assertEquals(1, resets)
        assertTrue(protected.all { it.readText() == "data" })
        assertTrue(cleaner.scan().items.isEmpty())
    }

    @Test fun changesAfterConfirmationAndInUseEntriesAreSkipped() = runBlocking {
        val busy = mutableSetOf<File>()
        val cleaner = AppCacheCleaner(root, previews, inUse = { _, file -> file in busy })
        val current = seed("updates/install.apk")
        val old = seed("updates/stale.apk")
        val replaced = seed("online_lyrics/$token.json")
        val preview = seed("remote_preview/$token/video.mp4")
        val latest = seed("updates/downloaded.apk")
        busy += current
        val snapshot = cleaner.scan()
        assertEquals(4, snapshot.items.size)
        busy += latest
        val added = seed("updates/next.apk")
        preview.appendText("!")
        val fresh = seed("replacement", "next")
        Files.setLastModifiedTime(fresh.toPath(), Files.getLastModifiedTime(replaced.toPath()))
        Files.move(fresh.toPath(), replaced.toPath(), StandardCopyOption.REPLACE_EXISTING)
        val result = cleaner.clear(snapshot, CacheGroup.entries.toSet())
        assertEquals(CacheClearResult(4, 1, 3), result)
        assertFalse(old.exists())
        assertTrue(listOf(current, latest, preview, added).all(File::exists))
        assertEquals("next", replaced.readText())
    }

    @Test fun cannotClearAPreviewOrItsSourceDuringRefresh() = runBlocking {
        val cleaner = AppCacheCleaner(root, previews)
        val source = seed("remote_preview/$token/bundle.zip")
        val target = seed("remote_preview/${"2".repeat(32)}/item.txt")
        val snapshot = cleaner.scan()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        withTimeout(10_000) {
            val refresh = async {
                previews.load(target, 3L, protect = source, refresh = true) {
                    it.writeText("new")
                    started.complete(Unit)
                    finish.await()
                }
            }
            try {
                started.await()
                assertTrue(cleaner.scan().items.isEmpty())
                assertEquals(CacheClearResult(0, 0, 2), cleaner.clear(snapshot, setOf(CacheGroup.PREVIEWS)))
                assertEquals("data", target.readText())
                assertEquals("data", source.readText())
            } finally {
                finish.complete(Unit)
            }
            assertEquals("new", refresh.await().readText())
        }
        assertEquals(CacheClearResult(7, 2, 0), cleaner.clear(cleaner.scan(), setOf(CacheGroup.PREVIEWS)))
        assertFalse(target.parentFile!!.exists())
        assertFalse(source.parentFile!!.exists())
    }

    @Test fun pathsOutsideAllowedDirectoriesAreRejectedEvenInASyntheticSnapshot() = runBlocking {
        val cleaner = AppCacheCleaner(root, previews)
        val apk = seed("updates/valid.apk")
        val external = seed("../files/document.apk")
        val fake = cleaner.scan().items.single().copy(file = external)
        val invalid = CacheInventory(listOf(fake), 0)
        assertEquals(CacheClearResult(0, 0, 1), cleaner.clear(invalid, setOf(CacheGroup.UPDATES)))
        assertTrue(apk.exists() && external.exists())
    }
}
