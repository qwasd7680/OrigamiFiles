package com.origami.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RootModuleInspectorTest {

    @Test
    fun parsesModulePropIgnoringCommentsAndBom() {
        val raw = "\uFEFF# comment\r\n" +
            "id=demo_mod.v2\r\n" +
            "name=Demo SukiSU Module\r\n" +
            "version=v1.2.3\r\n" +
            "versionCode=123\r\n" +
            "author=tester\r\n" +
            "description=A helpful module=with equals\r\n"

        val parsed = RootModuleInspector.parseModuleProp(raw)
        assertEquals("demo_mod.v2", parsed["id"])
        assertEquals("Demo SukiSU Module", parsed["name"])
        assertEquals("v1.2.3", parsed["version"])
        assertEquals("123", parsed["versionCode"])
        assertEquals("tester", parsed["author"])
        assertEquals("A helpful module=with equals", parsed["description"])
    }

    @Test
    fun detectsValidSukiSuModuleZipAndComponentFlags() {
        val tmp = File.createTempFile("sukisu-test-", ".zip")
        try {
            ZipOutputStream(FileOutputStream(tmp)).use { zos ->
                zos.putNextEntry(ZipEntry("module.prop"))
                zos.write(
                    """
                    id=sample_sukisu
                    name=Sample Module
                    version=2.0.0
                    versionCode=200
                    author=qwasd7680
                    description=Test description
                    """.trimIndent().toByteArray(),
                )
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("customize.sh"))
                zos.write("echo hi".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("service.sh"))
                zos.write("echo service".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("webroot/index.html"))
                zos.write("<html></html>".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("system/etc/hosts"))
                zos.write("127.0.0.1 localhost".toByteArray())
                zos.closeEntry()
            }

            val info = RootModuleInspector.inspectZip(tmp)
            assertNotNull(info)
            assertEquals("sample_sukisu", info!!.id)
            assertEquals("Sample Module", info.displayName)
            assertEquals("2.0.0", info.version)
            assertEquals("200", info.versionCode)
            assertEquals("qwasd7680", info.author)
            assertTrue(info.hasCustomizeSh)
            assertTrue(info.hasServiceSh)
            assertFalse(info.hasPostFsDataSh)
            assertTrue(info.hasWebUi)
            assertTrue(info.hasSystemOverlay)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun ignoresNormalZipAndNestedModuleProp() {
        val tmp = File.createTempFile("normal-zip-", ".zip")
        try {
            ZipOutputStream(FileOutputStream(tmp)).use { zos ->
                zos.putNextEntry(ZipEntry("subfolder/module.prop"))
                zos.write("id=nested_mod\nname=Nested".toByteArray())
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("readme.txt"))
                zos.write("hello".toByteArray())
                zos.closeEntry()
            }
            assertNull(RootModuleInspector.inspectZip(tmp))
        } finally {
            tmp.delete()
        }
    }
}
