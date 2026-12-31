package com.origami.files

import com.origami.files.data.apk.JksKeyStoreReader
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.security.MessageDigest
import org.junit.Assert.fail
import org.junit.Test

class JksReaderTest {
    // INV-12: JksKeyStoreReader rejects oversized/negative length fields safely
    @Test
    fun jksReader_rejectsOversizedOrNegativeLengths() {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeInt(0xFEEDFEED.toInt())
        dos.writeInt(2) // version
        dos.writeInt(1) // 1 entry
        dos.writeInt(1) // TAG_PRIVATE_KEY
        dos.writeUTF("k")
        dos.writeLong(0L)
        dos.writeInt(0x7FFFFFFF) // malicious key length
        val payload = baos.toByteArray()
        val md = MessageDigest.getInstance("SHA-1")
        md.update(ByteArray(0)) // empty password
        md.update("Mighty Aphrodite".toByteArray(Charsets.UTF_8))
        md.update(payload)
        val full = payload + md.digest()
        try {
            JksKeyStoreReader.readPrivateKeyEntry(full, "", "k", "")
            fail("Expected length rejection")
        } catch (_: IllegalArgumentException) {
            // expected (NOT OutOfMemoryError!)
        }
    }
}
