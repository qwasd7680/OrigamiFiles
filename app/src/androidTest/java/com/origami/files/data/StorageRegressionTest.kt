package com.origami.files.data

import kotlinx.coroutines.flow.first
import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.data.apk.CreateKeystoreRequest
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class StorageRegressionTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun deletingDirectoryDoesNotFollowChildLinks() {
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "links-").toFile()
        try {
            val tree = File(root, "selected").apply { mkdir() }
            val target = File(root, "other").apply { mkdir() }
            val marker = File(target, "marker").apply { writeText("keep") }
            Files.createSymbolicLink(File(tree, "child").toPath(), target.toPath())
            val dangling = File(root, "missing")
            Files.createSymbolicLink(dangling.toPath(), File(root, "absent").toPath())
            deleteTreeNoFollow(tree)
            deleteTreeNoFollow(dangling)
            assertFalse(tree.exists())
            assertFalse(Files.isSymbolicLink(dangling.toPath()))
            assertEquals("keep", marker.readText())
        } finally {
            deleteTreeNoFollow(root)
        }
    }

    @Test fun encryptedProfilesCanBeReopenedAfterManagerRecreation() {
        val root = Files.createTempDirectory(context.cacheDir.toPath(), "profile-").toFile()
        try {
            runBlocking {
                val manager = ApkKeystoreManager(root)
                val saved = manager.createKeystore(CreateKeystoreRequest(
                    profileName = "Test", alias = "local", storePassword = "test-pass",
                    commonName = "Device Test", organization = "Test",
                )).getOrThrow()
                val restored = ApkKeystoreManager(root).loadSigningKey(saved.id).getOrThrow()
                assertEquals(saved.sha256, restored.sha256)
                assertTrue(manager.loadSigningKey("missing").isFailure)
            }
        } finally {
            deleteTreeNoFollow(root)
        }
    }

    @Test fun migrationMergesNewIdsAndNeverOverwritesNewerSavedCredentials() {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "vault-").toFile()
        val vault = ConnectionVault(dir)
        val current = SmbConnectionConfig(id = "one", name = "current", host = "server", shareName = "share")
        val older = current.copy(name = "older")
        val other = current.copy(id = "two")
        try {
            runBlocking {
                vault.update { listOf(current) }
                val legacy = SmbConnectionConfig.encodeList(listOf(older, other))
                vault.migrate(legacy)
                vault.migrate(legacy)
                assertEquals(listOf(current, other), vault.connections().first())
            }
        } finally {
            deleteTreeNoFollow(dir)
        }
    }


    @Test fun aDifferentOpenServerCannotOverrideTheSelectedFile() {
        val first = SmbConnectionConfig(id = "one", name = "One", host = "one", shareName = "files")
        val second = first.copy(id = "two", host = "two")
        val remote = RemoteFiles(SmbRepository(), FtpSftpRepository(context), WebDavRepository())
        remote.register(listOf(first, second))
        val item = FileItem("smb://two/item", "item", false, 1, 0, isRemoteSmb = true, smbConnectionId = "two")
        assertEquals(second, remote.configFor(item, first))
        remote.register(listOf(first))
        assertNull(remote.configFor(item, first))
    }

}
