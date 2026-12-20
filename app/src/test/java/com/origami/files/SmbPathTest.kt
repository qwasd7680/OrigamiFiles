package com.origami.files

import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.origami.files.data.SmbPathUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmbPathTest {
    @Test
    fun normalizesAndConvertsSmbPaths() {
        assertEquals("Photos/2026/Kyoto", SmbPathUtils.normalize("""\Photos\\2026/Kyoto/"""))
        assertEquals("""Photos\2026\Kyoto""", SmbPathUtils.toSmbPath("Photos/2026/Kyoto"))
        assertEquals("Photos/2026/Kyoto/IMG_001.jpg", SmbPathUtils.childPath("Photos/2026/Kyoto", "IMG_001.jpg"))
        assertEquals("Photos/2026", SmbPathUtils.parentPath("Photos/2026/Kyoto"))
        assertEquals("", SmbPathUtils.parentPath("Photos"))
        assertEquals("", SmbPathUtils.normalize("/"))
    }

    @Test
    fun buildsBreadcrumbSegments() {
        val segs = SmbPathUtils.segments("Photos/2026/Summer")
        assertEquals(
            listOf(
                "Photos" to "Photos",
                "2026" to "Photos/2026",
                "Summer" to "Photos/2026/Summer",
            ),
            segs,
        )
        assertTrue(SmbPathUtils.segments("").isEmpty())
    }

    @Test
    fun parsesUncAndSmbEndpoints() {
        val unc = SmbPathUtils.parseEndpoint("""\\192.168.1.10\qwasd""")
        assertNotNull(unc)
        assertEquals("192.168.1.10", unc!!.host)
        assertNull(unc.port)
        assertEquals("qwasd", unc.shareName)

        val uri = SmbPathUtils.parseEndpoint("smb://nas.local:4455/Photos/2026")
        assertNotNull(uri)
        assertEquals("nas.local", uri!!.host)
        assertEquals(4455, uri.port)
        assertEquals("Photos", uri.shareName)

        assertNull(SmbPathUtils.parseEndpoint("192.168.1.10"))
    }

    @Test
    fun instantiatesSmbClientWithBouncyCastleAndEventBus() {
        val config = SmbConfig.builder()
            .withSecurityProvider(BCSecurityProvider())
            .build()
        val client = SMBClient(config)
        assertNotNull(client)
        client.close()
    }
}
