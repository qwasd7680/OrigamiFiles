package com.origami.files.data

import androidx.test.platform.app.InstrumentationRegistry
import com.origami.files.data.apk.ApkKeystoreManager
import com.origami.files.data.apk.CreateKeystoreRequest
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ApkKeystoreDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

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
}
