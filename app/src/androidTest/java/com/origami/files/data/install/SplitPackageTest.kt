package com.origami.files.data.install

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SplitPackageTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    /** The small instrumentation APK is a real, signed base package in both editions. */
    private fun archive(vararg names: String): File {
        val file = File.createTempFile("split-test", ".apks", context.cacheDir)
        ZipOutputStream(file.outputStream()).use { zip ->
            for (name in names) {
                zip.putNextEntry(ZipEntry(name))
                File(instrumentation.context.applicationInfo.sourceDir).inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return file
    }

    @Test fun manifestIdentifiesRenamedBaseAndCancellationReleasesTheSnapshot() = runBlocking {
        val source = archive("nested/unexpected.APK")
        lateinit var staged: File
        try {
            val result = runCatching {
                SplitPackage.useArchive(context, source) { set ->
                    staged = set.files.single()
                    assertEquals(instrumentation.context.packageName, set.info.packageName)
                    assertTrue(staged.isFile)
                    throw CancellationException("dismissed")
                }
            }
            assertTrue(result.exceptionOrNull().toString(), result.exceptionOrNull() is CancellationException)
            assertFalse(staged.exists())
            assertTrue(source.isFile)
        } finally {
            source.delete()
        }
    }

    @Test fun duplicateBaseCannotBeInstalledAsAnotherSplit() = runBlocking {
        val source = archive("base.apk", "split_config.en.apk")
        try {
            val result = runCatching { SplitPackage.useArchive(context, source) { error("Accepted two base APKs") } }
            assertEquals(SplitIssue.INVALID, (result.exceptionOrNull() as? SplitArchiveException)?.issue)
        } finally {
            source.delete()
        }
    }

    @Test fun manifestCanMapFlatExpansionIntoTheVerifiedPackageOnly() {
        val pkg = instrumentation.context.packageName
        val target = "main.1.$pkg.obb"
        for (owner in listOf(pkg, "another.application")) {
            val source = File.createTempFile("obb-test", ".xapk", context.cacheDir)
            try {
                ZipOutputStream(source.outputStream()).use { zip ->
                    zip.putNextEntry(ZipEntry("data.obb"))
                    zip.write(byteArrayOf(1, 2, 3))
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry("manifest.json"))
                    val json = """{"package_name":"$pkg","expansions":[{"file":"data.obb","install_path":"Android/obb/$owner/$target"}]}"""
                    zip.write(json.toByteArray())
                    zip.closeEntry()
                }
                val result = runCatching { ObbArchive.plan(source, pkg) }
                if (owner == pkg) {
                    assertEquals(target, result.getOrThrow().single().name)
                } else {
                    assertEquals(SplitIssue.OBB, (result.exceptionOrNull() as? SplitArchiveException)?.issue)
                }
            } finally {
                source.delete()
            }
        }
    }
}
