package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedFolderTest {

    @Test
    fun encodeAndDecodeRoundTripPreservesOrderAndSpecialCharacters() {
        val list = listOf(
            PinnedFolder("/sdcard/Download/", "Download"),
            PinnedFolder("/storage/emulated/0/Docs\tA", "Docs\nA"),
            PinnedFolder("smb://conn1/Movies", "Movies", connectionId = "conn1", remotePath = "Movies"),
        )
        val encoded = PinnedFolderStore.encode(list)
        val decoded = PinnedFolderStore.decode(encoded)
        assertEquals(3, decoded.size)
        assertEquals("/storage/emulated/0/Download", decoded[0].path)
        assertEquals("Download", decoded[0].label)
        assertEquals("Docs\nA", decoded[1].label)
        assertTrue(decoded[2].isRemote)
        assertEquals("conn1", decoded[2].connectionId)
    }

    @Test
    fun addToggleRemoveAndMoveMaintainUniqueNormalizedOrder() {
        var list = emptyList<PinnedFolder>()
        val download = PinnedFolder("/sdcard/Download", "Download")
        val dcim = PinnedFolder("/storage/emulated/0/DCIM", "DCIM")
        val music = PinnedFolder("/storage/emulated/0/Music", "Music")

        list = PinnedFolderStore.add(list, download)
        list = PinnedFolderStore.add(list, PinnedFolder("/storage/emulated/0/Download/", "Download Dup"))
        list = PinnedFolderStore.add(list, dcim)
        list = PinnedFolderStore.add(list, music)
        assertEquals(listOf("Download", "DCIM", "Music"), list.map { it.label })
        assertTrue(PinnedFolderStore.isPinned(list, "/storage/emulated/0/Download"))

        // Move Music up twice to front
        list = PinnedFolderStore.move(list, 2, -1)
        list = PinnedFolderStore.move(list, 1, -1)
        assertEquals(listOf("Music", "Download", "DCIM"), list.map { it.label })

        // Toggle removes existing
        list = PinnedFolderStore.toggle(list, download)
        assertFalse(PinnedFolderStore.isPinned(list, "/sdcard/Download"))
        assertEquals(listOf("Music", "DCIM"), list.map { it.label })

        // Remove drops item cleanly
        list = PinnedFolderStore.remove(list, "/storage/emulated/0/DCIM")
        assertEquals(listOf("Music"), list.map { it.label })
    }
}
