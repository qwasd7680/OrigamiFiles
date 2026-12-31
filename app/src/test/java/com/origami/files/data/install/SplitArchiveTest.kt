package com.origami.files.data.install

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.util.Base64
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SplitArchiveTest {
    @get:Rule val tmp = TemporaryFolder()
    private val device = InstallDevice(36, listOf("arm64-v8a", "armeabi-v7a"), 420, setOf("zh"))

    private fun archive(vararg entries: Pair<String, ByteArray>): File = tmp.newFile().apply {
        ZipOutputStream(outputStream()).use { out ->
            for ((name, bytes) in entries) {
                out.putNextEntry(ZipEntry(name))
                out.write(bytes)
                out.closeEntry()
            }
        }
    }

    // Generated with bundletool 1.18.3 from a resource-only app (min SDK 23, English and Chinese).
    // Keep an independent wire-format fixture, including bundletool fields the reader must skip.
    private val toc = Base64.getDecoder().decode(
        "CrcBCg4KDAoECgIIFxIECgIIIBKiAQoMCgRiYXNlKgAwATgBEigKCCoGCgQKAggXEhZzcGxpdHMvYmFzZS1tYXN0ZXIuYXBr" +
            "GgIQAVIAEjMKDhoECgJ6aCoGCgQKAggXEhJzcGxpdHMvYmFzZS16aC5hcGsaCwoJY29uZmlnLnpoUgASMwoOGgQKAmVuKgYK" +
            "BAoCCBcSEnNwbGl0cy9iYXNlLWVuLmFwaxoLCgljb25maWcuZW5SACIACsEBCg4KDAoECgIIIBIECgIIFxKoAQoMCgRiYXNl" +
            "KgAwATgBEioKCCoGCgQKAggXEhhzcGxpdHMvYmFzZS1tYXN0ZXJfMi5hcGsaAhABUgASNQoOGgQKAnpoKgYKBAoCCBcSFHNw" +
            "bGl0cy9iYXNlLXpoXzIuYXBrGgsKCWNvbmZpZy56aFIAEjUKDhoECgJlbioGCgQKAggXEhRzcGxpdHMvYmFzZS1lbl8yLmFw" +
            "axoLCgljb25maWcuZW5SABgBIgIYARIIEgYxLjE4LjMiF2NvbS5vcmlnYW1pLmluc3RhbGx0ZXN0KgA=",
    )

    @Test fun selectsExactlyOneMatchingVariantAndOnlyRequestedLanguages() {
        val table = BundleTable.decode(toc)
        assertEquals(listOf("splits/base-master_2.apk", "splits/base-zh_2.apk"), device.select(table))
        assertEquals(
            listOf("splits/base-master.apk", "splits/base-en.apk"),
            device.copy(sdk = 31, languages = setOf("en")).select(table),
        )
        assertEquals(listOf("splits/base-master_2.apk"), device.copy(languages = setOf("ja")).select(table))
        assertThrows(SplitArchiveException::class.java) { device.copy(sdk = 22).select(table) }
    }

    @Test fun indexesOnlySelectedApksAndDoesNotGuessWhenTableIsIncomplete() {
        val file = archive(
            "toc.pb" to toc,
            "splits/base-master_2.apk" to byteArrayOf(1),
            "splits/base-zh_2.apk" to byteArrayOf(2),
            "other.apk" to byteArrayOf(3),
        )
        val set = SplitArchive.extract(file, tmp.newFolder(), device) {}
        assertEquals(listOf(1, 2), set.files.map { it.readBytes().single().toInt() })
        assertFalse(set.hasObb)
        assertThrows(SplitArchiveException::class.java) {
            SplitArchive.extract(file, tmp.newFolder(), device.copy(sdk = 31)) {}
        }
    }

    @Test fun stagesNestedAndMixedCaseApksUnderGeneratedNamesAndReportsObb() {
        val file = archive(
            "app.APK" to byteArrayOf(1),
            "splits/one.Apk" to byteArrayOf(2),
            "meta.json" to byteArrayOf(3),
            "Android/obb/example.OBB" to byteArrayOf(4),
        )
        val dir = tmp.newFolder()
        val set = SplitArchive.extract(file, dir, device) {}
        assertEquals(listOf(File(dir, "part-0.apk"), File(dir, "part-1.apk")), set.files)
        assertEquals(2, dir.listFiles()!!.size)
        assertTrue(set.hasObb)
    }

    @Test fun rejectsTraversalEmptyAndOversizedPackagesAndHonorsCancellation() {
        listOf("../escape.apk", "/outside.apk", "sub\\escape.apk", "nothing.txt").forEach { name ->
            val dir = tmp.newFolder()
            assertThrows(SplitArchiveException::class.java) {
                SplitArchive.extract(archive(name to byteArrayOf(1)), dir, device) {}
            }
            assertTrue(dir.listFiles()!!.isEmpty())
        }
        val many = archive(*(0..SplitArchive.MAX_PARTS).map { "$it.apk" to byteArrayOf(1) }.toTypedArray())
        assertEquals(SplitIssue.TOO_LARGE, assertThrows(SplitArchiveException::class.java) {
            SplitArchive.extract(many, tmp.newFolder(), device) {}
        }.issue)
        assertThrows(CancellationException::class.java) {
            SplitArchive.extract(many, tmp.newFolder(), device) { throw CancellationException() }
        }
    }

    @Test fun selectsPreferredAbiAndDensityPerFeatureAndKeepsFallbackLanguages() {
        val splits = listOf(
            "config.armeabi_v7a", "config.arm64_v8a", "config.x86", "config.xhdpi", "config.xxhdpi",
            "config.en", "config.ja", "camera", "camera.config.mdpi", "camera.config.xhdpi",
        )
        assertEquals(listOf(1, 4, 5, 6, 7, 9), SplitArchive.selectSplits(splits, device))
        assertEquals(SplitIssue.INCOMPATIBLE, assertThrows(SplitArchiveException::class.java) {
            SplitArchive.selectSplits(listOf("config.x86_64"), device)
        }.issue)
    }

    @Test fun bundleWithIncompatibleNativeSplitsCannotDegradeToBaseOnly() {
        val master = BundleTable.Apk(path = "base.apk", split = byteArrayOf())
        val intel = BundleTable.Apk(
            path = "x86.apk",
            split = byteArrayOf(),
            target = BundleTable.ApkTarget(abi = BundleTable.Target(values = listOf(BundleTable.Alias(4)))),
        )
        val module = BundleTable.Module(apks = listOf(master, intel))
        val table = BundleTable(variants = listOf(BundleTable.Variant(modules = listOf(module))))
        assertEquals(SplitIssue.INCOMPATIBLE, assertThrows(SplitArchiveException::class.java) {
            device.select(table)
        }.issue)
        assertEquals(listOf("base.apk", "x86.apk"), device.copy(abis = listOf("x86")).select(table))
    }

    @Test fun standaloneAndOnDemandModulesCannotMixWithInstallTimeSplits() {
        val standalone = BundleTable.Apk(path = "universal.apk", standalone = byteArrayOf())
        val feature = BundleTable.Module(
            metadata = BundleTable.ModuleMetadata(delivery = 2),
            apks = listOf(BundleTable.Apk(path = "extra.apk", split = byteArrayOf())),
        )
        val variant = BundleTable.Variant(modules = listOf(BundleTable.Module(apks = listOf(standalone)), feature))
        assertEquals(listOf("universal.apk"), device.select(BundleTable(listOf(variant))))
        assertThrows(SplitArchiveException::class.java) {
            device.select(BundleTable(listOf(variant.copy(modules = variant.modules + variant.modules.first()))))
        }
    }

    @Test fun rejectsArchiveLargerThanAvailableSpaceBeforeWriting() {
        val dir = tmp.newFolder()
        val file = archive("base.apk" to ByteArray(64), "split.apk" to ByteArray(32))
        assertEquals(SplitIssue.SPACE, assertThrows(SplitArchiveException::class.java) {
            SplitArchive.extract(file, dir, device, availableBytes = 95) {}
        }.issue)
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun preservesSessionBoundariesAndRejectsTruncatedStreams() {
        val input = byteArrayOf(10, 20, 30, 40).inputStream()
        val out = ByteArrayOutputStream()
        input.copyPart(out, 3L, ByteArray(2))
        assertEquals(listOf<Byte>(10, 20, 30), out.toByteArray().toList())
        assertEquals(40, input.read())
        assertThrows(EOFException::class.java) { input.copyPart(out, 1L, ByteArray(2)) }
    }
}
