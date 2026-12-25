package com.origami.files

import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.RemoteProtocol
import com.origami.files.data.SmbConnectionConfig
import com.origami.files.data.SmbPathUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun parsesFtpAndSftpEndpoints() {
        val ftp = SmbPathUtils.parseEndpoint("ftp://192.168.1.20:2121/Movies/4K")
        assertNotNull(ftp)
        assertEquals(RemoteProtocol.FTP, ftp!!.protocol)
        assertEquals("192.168.1.20", ftp.host)
        assertEquals(2121, ftp.port)
        assertEquals("Movies/4K", ftp.shareName)

        val sftp = SmbPathUtils.parseEndpoint("sftp://nas.local/home/admin/photos")
        assertNotNull(sftp)
        assertEquals(RemoteProtocol.SFTP, sftp!!.protocol)
        assertEquals("nas.local", sftp.host)
        assertNull(sftp.port)
        assertEquals("home/admin/photos", sftp.shareName)

        assertTrue(SmbPathUtils.isRemoteUri("ftp://id1/a"))
        assertTrue(SmbPathUtils.isRemoteUri("sftp://id1/a"))
        assertTrue(SmbPathUtils.isRemoteUri("smb://id1/a"))
        assertTrue(SmbPathUtils.isRemoteUri("webdav://id1/a"))
        assertTrue(SmbPathUtils.isRemoteUri("webdavs://id1/a"))
        assertFalse(SmbPathUtils.isRemoteUri("/storage/emulated/0/a"))
    }

    @Test
    fun parsesWebDavEndpointsAndFormatsSubtitles() {
        val https = SmbPathUtils.parseEndpoint("https://dav.example.com/remote.php/dav/files/alice")
        assertNotNull(https)
        assertEquals(RemoteProtocol.WEBDAV, https!!.protocol)
        assertEquals(true, https.useHttps)
        assertEquals("dav.example.com", https.host)
        assertNull(https.port)
        assertEquals("remote.php/dav/files/alice", https.shareName)

        val httpCustom = SmbPathUtils.parseEndpoint("http://192.168.1.50:5244/dav?foo=1#bar")
        assertNotNull(httpCustom)
        assertEquals(RemoteProtocol.WEBDAV, httpCustom!!.protocol)
        assertEquals(false, httpCustom.useHttps)
        assertEquals("192.168.1.50", httpCustom.host)
        assertEquals(5244, httpCustom.port)
        assertEquals("dav", httpCustom.shareName)

        val webdavs = SmbPathUtils.parseEndpoint("webdavs://[::1]:5006/Photos")
        assertNotNull(webdavs)
        assertEquals(RemoteProtocol.WEBDAV, webdavs!!.protocol)
        assertEquals(true, webdavs.useHttps)
        assertEquals("[::1]", webdavs.host)
        assertEquals(5006, webdavs.port)
        assertEquals("Photos", webdavs.shareName)

        assertEquals(RemoteProtocol.WEBDAV, RemoteProtocol.fromNameOrDefault("webdav"))

        val httpsCfg = SmbConnectionConfig(
            id = "dav-1",
            name = "Nextcloud",
            host = "dav.example.com",
            port = 443,
            shareName = "dav",
            username = "alice",
            protocol = RemoteProtocol.WEBDAV,
            useHttps = true,
        )
        assertEquals("WebDAV · https://dav.example.com/dav · alice", httpsCfg.endpointSubtitle)

        val httpCfg = httpsCfg.copy(port = 5244, useHttps = false, anonymous = true, username = "")
        assertEquals("WebDAV · http://dav.example.com:5244/dav · Anonymous", httpCfg.endpointSubtitle)
    }

    @Test
    fun formatsRemoteConfigSubtitlesAndResolvesFtpSftpPaths() {
        assertEquals(RemoteProtocol.SMB, RemoteProtocol.fromNameOrDefault(null))
        assertEquals(RemoteProtocol.SMB, RemoteProtocol.fromNameOrDefault(""))
        assertEquals(RemoteProtocol.FTP, RemoteProtocol.fromNameOrDefault("FTP"))
        assertEquals(RemoteProtocol.SFTP, RemoteProtocol.fromNameOrDefault("sftp"))

        val ftpCfg = SmbConnectionConfig(
            id = "ftp-1",
            name = "FTP",
            host = "10.0.0.5",
            port = 2121,
            shareName = "media",
            username = "user",
            password = "secret",
            protocol = RemoteProtocol.FTP,
            passiveMode = false,
        )
        assertEquals("FTP · 10.0.0.5:2121/media · user", ftpCfg.endpointSubtitle)
        assertEquals("/media", FtpSftpRepository.resolveRemotePath(ftpCfg, ""))
        assertEquals("/media/Movies/4K", FtpSftpRepository.resolveRemotePath(ftpCfg, "Movies/4K"))

        val sftpRootCfg = SmbConnectionConfig(
            id = "sftp-1",
            name = "",
            host = "nas.local",
            port = 22,
            shareName = "",
            username = "root",
            protocol = RemoteProtocol.SFTP,
        )
        assertEquals("nas.local", sftpRootCfg.displayLabel)
        assertEquals("SFTP · nas.local · root", sftpRootCfg.endpointSubtitle)
        assertEquals("/", FtpSftpRepository.resolveRemotePath(sftpRootCfg, ""))
        assertEquals("/etc/hosts", FtpSftpRepository.resolveRemotePath(sftpRootCfg, "etc/hosts"))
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

    @Test
    fun detectsStaleSmbTransportErrorsAndFormatsFriendlyMessage() {
        val brokenPipe = RuntimeException(
            "com.hierynomus.protocol.transport.TransportException",
            java.net.SocketException("Broken pipe"),
        )
        assertTrue(com.origami.files.data.SmbRepository.isStaleTransportError(brokenPipe))
        val prevResolver = com.origami.files.i18n.AppStrings.testResolver
        com.origami.files.i18n.AppStrings.testResolver = { resId, _ ->
            if (resId == com.origami.files.R.string.err_smb_disconnected) "SMB connection dropped. Please reconnect." else ""
        }
        try {
            assertEquals(
                "SMB connection dropped. Please reconnect.",
                com.origami.files.data.SmbRepository.friendlySmbError(brokenPipe),
            )
        } finally {
            com.origami.files.i18n.AppStrings.testResolver = prevResolver
        }

        val fileNotFound = RuntimeException("STATUS_OBJECT_NAME_NOT_FOUND")
        org.junit.Assert.assertFalse(com.origami.files.data.SmbRepository.isStaleTransportError(fileNotFound))

        val cancelled = kotlinx.coroutines.CancellationException("cancelled")
        org.junit.Assert.assertFalse(com.origami.files.data.SmbRepository.isStaleTransportError(cancelled))
    }

    @Test fun literalSftpPathsAndEndpointComponents() {
        assertEquals("/a\\*/b\\?.txt", FtpSftpRepository.literalSftpPath("/a*/b?.txt"))
        assertEquals("a\\\\b", FtpSftpRepository.literalSftpPath("a\\b"))
        val parsed = requireNotNull(SmbPathUtils.parseEndpoint("ftp://u:p@host:22/a%20b"))
        assertEquals("host", parsed.host)
        assertEquals("a b", parsed.shareName)
        assertTrue(runCatching { SmbPathUtils.normalize("../other") }.isFailure)
    }

}
