package com.origami.files.ui.screens

import com.origami.files.data.FileItem
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerMusicScreenTest {
    @Test fun albumUsesDiscThenTrackThenNaturalFilenameOrder() {
        fun song(name: String, disc: Int? = null, track: Int? = null) =
            FileItem("/$name", name, false, 1, 0, mediaAlbum = "Album", discNumber = disc, trackNumber = track)
        val tracks = listOf(
            song("10.mp3"), song("2.mp3"), song("1.mp3"),
            song("a.mp3", 2, 1), song("b.mp3", 1, 2), song("c.mp3", 1, 1),
        )
        val album = buildAlbumBuckets(tracks, "Unknown", "Unknown").single()
        assertEquals(listOf("c.mp3", "b.mp3", "a.mp3", "1.mp3", "2.mp3", "10.mp3"), album.tracks.map { it.name })
        assertEquals(album.tracks.first(), album.coverItem)
    }
}
