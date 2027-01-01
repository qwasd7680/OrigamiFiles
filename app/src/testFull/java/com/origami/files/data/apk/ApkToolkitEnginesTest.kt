package com.origami.files.data.apk

import com.android.apksig.ApkVerifier
import com.origami.files.data.ApkArchiveInspector
import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.PackageBlock
import com.reandroid.arsc.chunk.TableBlock
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.value.ResConfig
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.KeyStore
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ApkToolkitEnginesTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test fun toolkitReadsManifestAndResourcesWithoutBundledAndroidFrameworkApks() {
        val location = requireNotNull(ApkModule::class.java.protectionDomain?.codeSource?.location)
        val library = File(location.toURI())
        ZipFile(library).use { archive ->
            assertFalse(archive.entries().asSequence().any {
                it.name.startsWith("frameworks/android/") && it.name.endsWith(".apk")
            })
        }
        ApkTransformPipeline.openModule(buildSyntheticTestApk()).use { module ->
            assertEquals(26, ApkTransformPipeline.readMinSdkFromModule(module))
            assertTrue(module.tableBlock.packages.hasNext())
        }
    }

    private fun buildSyntheticTestApk(): File {
        val out = tempFolder.newFile("sample_input.apk")
        ApkModule().use { module ->
            module.setLoadDefaultFramework(false)

            // 1. Minimal AndroidManifest.xml
            val manifest = AndroidManifestBlock.empty().apply {
                packageName = "com.origami.sample"
                versionCode = 10
                versionName = "1.0.0"
                minSdkVersion = 26
                targetSdkVersion = 35
                setApplicationLabel("Sample App")
                refreshFull()
            }
            module.setManifest(manifest)

            // 2. TableBlock with strings (default, zh-rCN, ja) and drawables (default, hdpi, xxhdpi, duplicate, mipmap)
            val table = TableBlock()
            val pkg: PackageBlock = table.newPackage(0x7f, "com.origami.sample")

            // Strings
            pkg.getOrCreate(ResConfig.getDefault(), "string", "app_name").setValueAsString("Sample App")
            pkg.getOrCreate(ResConfig.getDefault(), "string", "greeting").setValueAsString("Hello World")
            pkg.getOrCreate(ResConfig.parse("-zh-rCN"), "string", "greeting").setValueAsString("你好世界")
            pkg.getOrCreate(ResConfig.parse("-ja"), "string", "greeting").setValueAsString("こんにちは")

            // Drawables & Mipmap
            val iconBytes = ByteArray(512) { (it * 7 and 0xFF).toByte() }
            val dupBytes = ByteArray(1024) { (it * 13 + 3 and 0xFF).toByte() }
            val hdpiBytes = ByteArray(300) { (it * 5 + 1 and 0xFF).toByte() }

            pkg.getOrCreate(ResConfig.getDefault(), "mipmap", "ic_launcher").setValueAsString("res/mipmap-anydpi/ic_launcher.png")
            pkg.getOrCreate(ResConfig.getDefault(), "drawable", "banner_a").setValueAsString("res/drawable/banner_a.png")
            pkg.getOrCreate(ResConfig.getDefault(), "drawable", "banner_b").setValueAsString("res/drawable/banner_b.png")
            pkg.getOrCreate(ResConfig.parse("-hdpi"), "drawable", "bg_tile").setValueAsString("res/drawable-hdpi/bg_tile.png")
            pkg.getOrCreate(ResConfig.parse("-xxhdpi"), "drawable", "bg_tile").setValueAsString("res/drawable-xxhdpi/bg_tile.png")

            // Binary layout XML referencing literal text
            val layoutDoc = ResXmlDocument().apply {
                val root = newElement("LinearLayout")
                val tv = root.newElement("TextView")
                tv.getOrCreateAttribute("text", 0).setValueAsString("Hello Layout")
                refreshFull()
            }
            pkg.getOrCreate(ResConfig.getDefault(), "layout", "activity_main").setValueAsString("res/layout/activity_main.xml")

            table.refreshFull()
            module.tableBlock = table

            // Add resource file entries
            module.add(ByteInputSource(iconBytes, "res/mipmap-anydpi/ic_launcher.png").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource(dupBytes, "res/drawable/banner_a.png").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource(dupBytes, "res/drawable/banner_b.png").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource(hdpiBytes, "res/drawable-hdpi/bg_tile.png").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource(iconBytes, "res/drawable-xxhdpi/bg_tile.png").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource(layoutDoc.bytes, "res/layout/activity_main.xml").apply { method = ZipEntry.DEFLATED })

            // Add native libs for 2 ABIs + removable build metadata
            module.add(ByteInputSource(ByteArray(4096) { 0x42 }, "lib/arm64-v8a/libdemo.so").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource(ByteArray(4096) { 0x43 }, "lib/armeabi-v7a/libdemo.so").apply { method = ZipEntry.STORED })
            module.add(ByteInputSource("probe".toByteArray(), "DebugProbesKt.bin").apply { method = ZipEntry.DEFLATED })

            ApkSigningAndOptimizeEngine.writeAlignedModule(module, out, 4096)
        }
        return out
    }

    private fun verifyWithGoogleApksig(apk: File) {
        val result = ApkVerifier.Builder(apk)
            .setMinCheckedPlatformVersion(26)
            .build()
            .verify()
        assertTrue(
            "APK failed ApkVerifier: errors=${result.errors}, v1=${result.isVerifiedUsingV1Scheme}, v2=${result.isVerifiedUsingV2Scheme}, v3=${result.isVerifiedUsingV3Scheme}",
            result.isVerified,
        )
    }

    @Test
    fun pureKotlinJksReaderDecryptsRealJdkKeystore() {
        val (privKey, cert) = ApkKeystoreManager.generateSelfSignedRsaKeyPair("Test CN", "Origami", 10)
        val ks = KeyStore.getInstance("JKS")
        ks.load(null, null)
        ks.setKeyEntry("releasekey", privKey, "keypass123".toCharArray(), arrayOf(cert))
        val baos = ByteArrayOutputStream()
        ks.store(baos, "storepass456".toCharArray())
        val jksBytes = baos.toByteArray()

        assertTrue(JksKeyStoreReader.isJksHeader(jksBytes))
        assertEquals(listOf("releasekey"), JksKeyStoreReader.listKeyAliases(jksBytes, "storepass456"))

        val loaded = JksKeyStoreReader.readPrivateKeyEntry(
            bytes = jksBytes,
            storePassword = "storepass456",
            preferredAlias = "releasekey",
            keyPassword = "keypass123",
        )
        assertEquals("releasekey", loaded.alias)
        assertEquals(privKey.encoded.toList(), loaded.privateKey.encoded.toList())
        assertEquals(cert.encoded.toList(), loaded.certificates.first().encoded.toList())
    }

    @Test
    fun keystoreManagerGeneratesLoadsAndDeletesProfiles() = runTest {
        val dir = tempFolder.newFolder("ks_root")
        val secret = javax.crypto.KeyGenerator.getInstance("AES").generateKey()
        val mgr = ApkKeystoreManager(dir) { secret }
        assertTrue(mgr.loadSigningKey("unknown-id").isFailure)
        val initial = mgr.listProfiles()
        assertEquals(1, initial.size)
        assertTrue(initial.first().isBuiltIn)

        val created = mgr.createKeystore(
            CreateKeystoreRequest(
                profileName = "My Release",
                alias = "myalias",
                storePassword = "secretpassword",
                commonName = "My App",
                organization = "Origami",
            ),
        ).getOrThrow()

        val disk = File(dir, "apk_keystores/profiles.tsv").readText()
        assertFalse(disk.contains(java.util.Base64.getEncoder().encodeToString("secretpassword".toByteArray())))
        assertEquals(2, ApkKeystoreManager(dir) { secret }.listProfiles().size)
        assertEquals(2, mgr.listProfiles().size)
        val loaded = mgr.loadSigningKey(created.id).getOrThrow()
        assertEquals(created.sha256, loaded.sha256)

        assertFalse(mgr.deleteProfile(ApkKeystoreManager.BUILTIN_DEBUG_ID))
        assertTrue(mgr.deleteProfile(created.id))
        assertEquals(1, mgr.listProfiles().size)
    }

    @Test
    fun signAndOptimizeProduceGoogleVerifiedApks() = runTest {
        val input = buildSyntheticTestApk()
        val mgr = ApkKeystoreManager(tempFolder.newFolder("ks_sign"))
        val key = mgr.loadSigningKey(ApkKeystoreManager.BUILTIN_DEBUG_ID).getOrThrow()

        // 1. Sign (v1 + v2 + v3)
        val signedOut = tempFolder.newFile("out_signed.apk")
        ApkSigningAndOptimizeEngine.signApk(
            inputApk = input,
            outputApk = signedOut,
            signingKey = key,
            options = ApkSignOptions(enableV1 = true, enableV2 = true, enableV3 = true, pageAlignmentBytes = 4096),
        ).getOrThrow()

        verifyWithGoogleApksig(signedOut)
        val schemes = ApkArchiveInspector.inspectArchive(signedOut, computeSha256 = false).signingSchemes
        assertTrue(schemes.v1)
        assertTrue(schemes.v2)
        assertTrue(schemes.v3)

        // 2. Optimize (keep only arm64-v8a + strip debug metadata)
        val optOut = tempFolder.newFile("out_opt.apk")
        val optOutcome = ApkSigningAndOptimizeEngine.optimizeApk(
            inputApk = signedOut,
            outputApk = optOut,
            signingKey = key,
            options = ApkOptimizeOptions(
                keepAbis = setOf("arm64-v8a"),
                recompressEntries = true,
                stripDebugMetadata = true,
                pageAlignmentBytes = 16384,
            ),
        ).getOrThrow()

        assertEquals(1, optOutcome.primaryCount) // stripped armeabi-v7a/libdemo.so
        assertEquals(1, optOutcome.secondaryCount) // stripped DebugProbesKt.bin
        verifyWithGoogleApksig(optOut)
        ZipFile(optOut).use { zf ->
            assertNotNull(zf.getEntry("lib/arm64-v8a/libdemo.so"))
            assertEquals(null, zf.getEntry("lib/armeabi-v7a/libdemo.so"))
            assertEquals(null, zf.getEntry("DebugProbesKt.bin"))
            assertEquals(ZipEntry.STORED, zf.getEntry("resources.arsc").method)
        }
    }

    @Test
    fun resourceShrinkDeduplicateObfuscateAndDeobfuscateWorkEndToEnd() = runTest {
        val input = buildSyntheticTestApk()
        val mgr = ApkKeystoreManager(tempFolder.newFolder("ks_res"))
        val key = mgr.loadSigningKey(ApkKeystoreManager.BUILTIN_DEBUG_ID).getOrThrow()

        // Inspect profile
        val profile = ApkResourceToolsEngine.inspectResourceProfile(input).getOrThrow()
        assertTrue(profile.hasTableBlock)
        assertEquals(listOf("arm64-v8a", "armeabi-v7a"), profile.abis)
        assertTrue(profile.languages.any { it.code.startsWith("zh") })
        assertTrue(profile.languages.any { it.code == "ja" })
        assertTrue(profile.densities.any { it.code == "hdpi" })
        assertTrue(profile.densities.any { it.code == "xxhdpi" })
        assertTrue(profile.duplicateFileCount >= 1)

        // 1. Deduplicate identical resources
        val dedupOut = tempFolder.newFile("out_dedup.apk")
        val dedupOutcome = ApkResourceToolsEngine.deduplicateResources(input, dedupOut, key).getOrThrow()
        assertTrue("Expected at least 1 deduplicated file", dedupOutcome.primaryCount >= 1)
        verifyWithGoogleApksig(dedupOut)
        val afterDedupProfile = ApkResourceToolsEngine.inspectResourceProfile(dedupOut).getOrThrow()
        assertEquals(0, afterDedupProfile.duplicateFileCount)

        // 2. Shrink languages & densities (keep only zh-rCN and xxhdpi)
        val shrinkOut = tempFolder.newFile("out_shrink.apk")
        val shrinkOutcome = ApkResourceToolsEngine.shrinkResources(
            inputApk = input,
            outputApk = shrinkOut,
            signingKey = key,
            options = ApkResShrinkOptions(
                keepLanguages = setOf("zh-rCN"),
                keepDensities = setOf("xxhdpi"),
            ),
        ).getOrThrow()
        assertTrue(shrinkOutcome.primaryCount >= 2) // removed ja + hdpi
        assertTrue(shrinkOutcome.secondaryCount >= 1) // removed res/drawable-hdpi/bg_tile.png
        verifyWithGoogleApksig(shrinkOut)
        ZipFile(shrinkOut).use { zf ->
            assertEquals(null, zf.getEntry("res/drawable-hdpi/bg_tile.png"))
            assertNotNull(zf.getEntry("res/drawable-xxhdpi/bg_tile.png"))
            assertNotNull(zf.getEntry("res/mipmap-anydpi/ic_launcher.png"))
        }

        // 3. Obfuscate resources (skip mipmap & ic_launcher)
        val obfOut = tempFolder.newFile("out_obf.apk")
        val obfOutcome = ApkResourceToolsEngine.obfuscateResources(input, obfOut, key).getOrThrow()
        assertTrue(obfOutcome.primaryCount >= 3)
        assertTrue(obfOutcome.secondaryCount >= 1) // mipmap protected
        verifyWithGoogleApksig(obfOut)
        ZipFile(obfOut).use { zf ->
            assertNotNull("Protected mipmap must stay intact", zf.getEntry("res/mipmap-anydpi/ic_launcher.png"))
            assertTrue("Expected shortened r/ paths", zf.entries().toList().any { it.name.startsWith("r/") })
        }

        // 4. De-obfuscate back to canonical res/ paths
        val deobfOut = tempFolder.newFile("out_deobf.apk")
        val deobfOutcome = ApkResourceToolsEngine.deobfuscateResources(obfOut, deobfOut, key).getOrThrow()
        assertTrue(deobfOutcome.primaryCount >= 3)
        verifyWithGoogleApksig(deobfOut)
        ZipFile(deobfOut).use { zf ->
            assertFalse("No r/ paths should remain after de-obfuscation", zf.entries().toList().any { it.name.startsWith("r/") })
            assertNotNull(zf.getEntry("res/drawable/banner_a.png"))
        }
    }

    @Test
    fun xmlTranslateAndBatchReplaceMutateStringsAndBinaryXml() = runTest {
        val input = buildSyntheticTestApk()
        val mgr = ApkKeystoreManager(tempFolder.newFolder("ks_xml"))
        val key = mgr.loadSigningKey(ApkKeystoreManager.BUILTIN_DEBUG_ID).getOrThrow()

        // 1. Load strings & translate (add new locale "fr")
        val snap = ApkXmlEditorEngine.loadStringTable(input).getOrThrow()
        val greeting = snap.entries.first { it.name == "greeting" }
        assertEquals("Hello World", greeting.defaultValue)
        assertEquals("你好世界", greeting.valuesByQualifier["zh-rCN"])

        val trOut = tempFolder.newFile("out_translated.apk")
        val trOutcome = ApkXmlEditorEngine.applyStringTranslations(
            inputApk = input,
            outputApk = trOut,
            signingKey = key,
            targetQualifier = "fr",
            editsByResourceId = mapOf(greeting.resourceId to "Bonjour le monde"),
        ).getOrThrow()
        assertEquals(1, trOutcome.primaryCount)
        val multi = tempFolder.newFile("multi.apk")
        ApkXmlEditorEngine.applyTranslations(input, multi, key, mapOf(
            "it" to mapOf(greeting.resourceId to "Ciao"),
            "es" to mapOf(greeting.resourceId to "Hola"),
        )).getOrThrow()
        val saved = ApkXmlEditorEngine.loadStringTable(multi).getOrThrow().entries.first { it.name == "greeting" }
        assertEquals("Ciao", saved.valuesByQualifier["it"])
        assertEquals("Hola", saved.valuesByQualifier["es"])
        assertEquals(16384, ApkSignOptions().pageAlignmentBytes)
        verifyWithGoogleApksig(trOut)

        ApkModule.loadApkFile(trOut).use { module ->
            module.setLoadDefaultFramework(false)
            val pair = module.tableBlock.packages.next().getSpecTypePair("string")
            val added = pair.getEntry(ResConfig.parse("-fr"), greeting.resourceId and 0xffff)
            assertEquals("greeting", added.name)
            assertTrue(added.specReference >= 0)
        }
        val reloadedSnap = ApkXmlEditorEngine.loadStringTable(trOut).getOrThrow()
        val reloadedGreeting = reloadedSnap.entries.first { it.name == "greeting" }
        assertEquals("Bonjour le monde", reloadedGreeting.valuesByQualifier["fr"])

        // 2. Batch replace preview + apply across ARSC strings & res/layout XML
        val opts = ApkXmlBatchReplaceOptions(
            findText = "Hello",
            replaceText = "Origami",
            includeArscStrings = true,
            includeResXml = true,
            includeManifest = false,
        )
        val preview = ApkXmlEditorEngine.previewBatchReplace(input, opts).getOrThrow()
        assertEquals(2, preview.totalReplacements) // "Hello World" in ARSC + "Hello Layout" in activity_main.xml

        val repOut = tempFolder.newFile("out_replaced.apk")
        val repOutcome = ApkXmlEditorEngine.applyBatchReplace(input, repOut, key, opts).getOrThrow()
        assertEquals(2, repOutcome.primaryCount)
        verifyWithGoogleApksig(repOut)

        val afterRep = ApkXmlEditorEngine.loadStringTable(repOut).getOrThrow()
        assertEquals("Origami World", afterRep.entries.first { it.name == "greeting" }.defaultValue)
        val afterPreview = ApkXmlEditorEngine.previewBatchReplace(repOut, opts).getOrThrow()
        assertEquals(0, afterPreview.totalReplacements)
    }

    @Test
    fun xmlQualifierNormalizesBcp47AndRejectsInvalidQualifier() = runTest {
        assertEquals("zh-rCN", ApkXmlEditorEngine.normalizeResourceQualifier("zh-CN"))
        assertEquals("en-rUS", ApkXmlEditorEngine.normalizeResourceQualifier("-en-us"))
        assertEquals("ja", ApkXmlEditorEngine.normalizeResourceQualifier("ja"))

        val cfg = ApkXmlEditorEngine.parseTargetResConfig("zh-CN")
        assertFalse(cfg.isDefault)
        assertEquals("zh-rCN", cfg.qualifiers.removePrefix("-"))

        val input = buildSyntheticTestApk()
        val mgr = ApkKeystoreManager(tempFolder.newFolder("ks_qual"))
        val key = mgr.loadSigningKey(ApkKeystoreManager.BUILTIN_DEBUG_ID).getOrThrow()
        val snap = ApkXmlEditorEngine.loadStringTable(input).getOrThrow()
        val greeting = snap.entries.first { it.name == "greeting" }

        val badOut = tempFolder.newFile("bad_qual.apk")
        val failed = ApkXmlEditorEngine.applyStringTranslations(
            inputApk = input,
            outputApk = badOut,
            signingKey = key,
            targetQualifier = "not_a_valid_locale!!!",
            editsByResourceId = mapOf(greeting.resourceId to "Oops"),
        )
        assertTrue("Invalid qualifier must fail rather than overwrite default strings", failed.isFailure)
    }

    @Test fun deobfuscationPreservesResourcesAcrossOverlappingNames() = runTest {
        val input = tempFolder.newFile("cross.apk")
        ApkModule().use { module ->
            module.setLoadDefaultFramework(false)
            module.setManifest(AndroidManifestBlock.empty().apply {
                packageName = "com.origami.sample"
                minSdkVersion = 26
                refreshFull()
            })
            val table = TableBlock()
            val pkg = table.newPackage(0x7f, "com.origami.sample")
            for ((name, old) in listOf("b" to "a", "c" to "b")) {
                val path = "res/raw/$old.txt"
                pkg.getOrCreate(ResConfig.getDefault(), "raw", name).setValueAsString(path)
                module.add(ByteInputSource(old.toByteArray(), path))
            }
            table.refreshFull()
            module.tableBlock = table
            ApkSigningAndOptimizeEngine.writeAlignedModule(module, input, 16384)
        }
        val out = tempFolder.newFile("restored.apk")
        val key = ApkKeystoreManager(tempFolder.newFolder("cross")).loadSigningKey(ApkKeystoreManager.BUILTIN_DEBUG_ID).getOrThrow()
        ApkResourceToolsEngine.deobfuscateResources(input, out, key).getOrThrow()
        ApkModule.loadApkFile(out).use { module ->
            module.setLoadDefaultFramework(false)
            assertEquals(2, module.listResFiles().size)
            assertEquals(setOf("a", "b"), module.listResFiles().map { it.inputSource.openStream().use { s -> s.readBytes().decodeToString() } }.toSet())
        }
    }


    @Test fun migratesLegacyProfilesAndRejectsDamagedOrMissingKeys() = runTest {
        val dir = tempFolder.newFolder("legacy-keystore")
        val secret = javax.crypto.KeyGenerator.getInstance("AES").generateKey()
        val manager = ApkKeystoreManager(dir) { secret }
        val saved = manager.createKeystore(CreateKeystoreRequest("Production", "origami", "password", commonName = "Release")).getOrThrow()
        val profile = File(dir, "apk_keystores/profiles.tsv")
        profile.writeText(listOf(saved.id, saved.name, saved.filePath, saved.storeType, saved.alias,
            saved.storePassword, saved.keyPassword, saved.subject, saved.sha256).joinToString("\t") {
            java.util.Base64.getEncoder().encodeToString(it.toByteArray())
        })
        assertEquals(saved.sha256, manager.loadSigningKey(saved.id).getOrThrow().sha256)
        assertFalse(profile.readText().contains('\t'))
        assertTrue(File(saved.filePath).delete())
        assertTrue(manager.loadSigningKey(saved.id).isFailure)
        profile.writeText("broken")
        assertTrue(manager.loadSigningKey(saved.id).isFailure)
    }

}
