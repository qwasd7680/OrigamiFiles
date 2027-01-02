import java.util.Properties
import org.gradle.jvm.tasks.Jar
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}

val releaseStorePath: String? = keystoreProperties.getProperty("storeFile")
    ?: System.getenv("RELEASE_KEYSTORE_PATH")
val releaseStorePassword: String? = keystoreProperties.getProperty("storePassword")
    ?: System.getenv("RELEASE_KEYSTORE_PASSWORD")
val releaseKeyAlias: String? = keystoreProperties.getProperty("keyAlias")
    ?: System.getenv("RELEASE_KEY_ALIAS")
val releaseKeyPassword: String? = keystoreProperties.getProperty("keyPassword")
    ?: System.getenv("RELEASE_KEY_PASSWORD")
val hasReleaseSigning: Boolean = !releaseStorePath.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseStorePath).exists()

val enableAbiSplits: Boolean = (project.findProperty("enableAbiSplits") as? String)
    ?.equals("true", ignoreCase = true) == true

// Lite favors small downloads. Full maps its larger native libraries directly
// from the APK. An explicit property still overrides both for comparisons.
val compressReleaseNativeLibs = providers.gradleProperty("compressNativeLibs")
    .map { it.toBooleanStrict() }

val hatchZipLibs = layout.buildDirectory.dir("generated/hatchzip/jniLibs")

android {
    ndkVersion = "28.2.13676358"
    externalNativeBuild {
        cmake {
            path = file("src/full/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
    namespace = "com.origami.files"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        externalNativeBuild {
            cmake {
                abiFilters += listOf("arm64-v8a", "x86_64")
                arguments += "-DANDROID_STL=c++_static"
            }
        }
        applicationId = "com.origami.files"
        minSdk = 28
        targetSdk = 36
        versionCode = 17
        versionName = "1.5.4"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "edition"
    productFlavors {
        create("full") {
            dimension = "edition"
            buildConfigField("String", "EDITION_NAME", "\"Full\"")
            buildConfigField("boolean", "IS_FULL", "true")
            externalNativeBuild.cmake.arguments += "-DORIGAMI_ALIGNMENT=ON"
            proguardFile("src/full/proguard-rules.pro")
        }
        create("lite") {
            dimension = "edition"
            buildConfigField("String", "EDITION_NAME", "\"Lite\"")
            buildConfigField("boolean", "IS_FULL", "false")
            externalNativeBuild.cmake.arguments += "-DORIGAMI_ALIGNMENT=OFF"
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseSigning) {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    splits {
        abi {
            isEnable = enableAbiSplits
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
            isUniversalApk = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        aidl = true
        compose = true
        buildConfig = true
    }

    androidResources {
        // Keep dependency translations in sync with res/xml/locales_config.xml.
        localeFilters += setOf(
            "en", "en-rAU", "en-rCA", "en-rGB", "en-rIN",
            "zh", "zh-rCN", "zh-rHK", "zh-rTW", "ja",
        )
    }

    // Never package a previously generated Full library into a Lite build.
    sourceSets["full"].jniLibs.directories += hatchZipLibs.get().asFile.path
    // Reuse the small RAR compatibility fixtures in the instrumented test APK only.
    sourceSets["androidTest"].assets.directories += "src/test/resources/rar"

    packaging {
        dex {
            useLegacyPackaging = true
        }

        jniLibs {
            // ExecuTorch ships only for 64-bit ABIs. Its AAR also includes
            // fbjni and the shared C++ runtime for two unused 32-bit targets.
            for (abi in listOf("armeabi-v7a", "x86")) {
                excludes += setOf("lib/$abi/libfbjni.so", "lib/$abi/libc++_shared.so")
            }
        }

        resources {
            excludes += listOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "/META-INF/BCKEY.*",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/DEPENDENCIES",
                "/META-INF/INDEX.LIST",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        val lite = variant.productFlavors.any { (dimension, flavor) -> dimension == "edition" && flavor == "lite" }
        variant.packaging.jniLibs.useLegacyPackaging.set(compressReleaseNativeLibs.orElse(lite))
    }
}

extra["hatchZipNdk"] = androidComponents.sdkComponents.ndkDirectory
extra["hatchZipOutput"] = hatchZipLibs
apply(from = rootProject.file("gradle/hatchzip.gradle.kts"))

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.addAll(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "-opt-in=androidx.compose.animation.ExperimentalSharedTransitionApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
        )
    }
}

// Strips desktop-only Android/XmlPull framework stub classes (XmlResourceParser, AttributeSet,
// org.xmlpull.v1.*) bundled inside ARSCLib so they never shadow Android's bootclasspath or get
// obfuscated by R8 (which otherwise breaks FileProvider and XML parsing in Release builds).
val arscLibRaw = configurations.create("arscLibRaw") {
    isCanBeConsumed = false
    isCanBeResolved = true
}

val stripArscFrameworkStubs = tasks.register<Jar>("stripArscFrameworkStubs") {
    val omitted = listOf("android/**", "org/xmlpull/**", "frameworks/android/android-*.apk")
    // A cached ZipTree may otherwise reuse a JAR created with older filters.
    inputs.property("omittedArscEntries", omitted)
    archiveBaseName.set("ARSCLib-android")
    destinationDirectory.set(layout.buildDirectory.dir("generated/arsc-stripped"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(arscLibRaw.elements.map { locations -> locations.map { zipTree(it.asFile) } }) {
        exclude(omitted)
    }
}

// RAR 7 can put the next solid member's decoding tables in a zero-byte file.
// unrar5j v3.0.1 returns without reading that block. Its entry API also omits
// Unix file types and RAR5 redirections. Expose those checks and a small
// adapter for the virtual packed stream built by RarVolumeChannel. The first
// header owns decoding parameters, the final one owns the complete checksum.
val unrarSources = configurations.create("unrarSources") { isCanBeConsumed = false }
val prepareUnrar = tasks.register<Sync>("prepareUnrar") {
    // Sync does not fingerprint the contents of its line filters.
    inputs.file(project.buildFile)
    into(layout.buildDirectory.dir("generated/unrar/src"))
    from(unrarSources.elements.map { jars -> jars.map { zipTree(it.asFile) } }) {
        include("be/**/*.java")
        filteringCharset = "UTF-8"
        filesMatching("be/stef/rar5/decompress/Rar5Unpacker.java") {
            filter { line: String ->
                if (line.trim() == "if (unpackedSize == 0) return;") {
                    """
                    // Origami Files: keep the decoding tables of an empty solid member.
                    if (unpackedSize == 0) {
                        in = input;
                        try { readBlock(); } finally { in = null; }
                        return;
                    }
                    """.trimIndent()
                } else line
            }
        }
        filesMatching("be/stef/rar4/blocks/Rar4EndBlock.java") {
            filter { line: String ->
                when (line.trim()) {
                    "public class Rar4EndBlock extends Rar4Block {" -> line +
                        "\n    private int volumeIndex = -1;\n    public int getVolumeIndex() { return volumeIndex; }"
                    "public boolean parseSpecificData(byte[] buf, int offset, int length) {" -> line + "\n" + """
                        // EARC_VOLNUMBER follows the optional EARC_DATACRC.
                        if ((flags & 8) != 0) {
                            int at = offset + ((flags & 2) != 0 ? 4 : 0);
                            if (at + 2 > length) return false;
                            volumeIndex = readUInt16LE(buf, at);
                        }
                    """.trimIndent().prependIndent("        ")
                    else -> line
                }
            }
        }
        filesMatching("be/stef/rar4/blocks/Rar4FileBlock.java") {
            filter { line: String ->
                if (line.trim() == "public class Rar4FileBlock extends Rar4Block {") {
                    line + "\n" + """
                        public long getUnixMode() { return osId == Rar4Constants.OS_UNIX ? fileAttributes : 0; }
                        public void joinParts(long start, long end, Rar4FileBlock tail) {
                            dataStart = start;
                            dataEnd = end;
                            packedSize = end - start;
                            crc32 = tail.crc32;
                        }
                    """.trimIndent().prependIndent("    ")
                } else line
            }
        }
        filesMatching("be/stef/rar5/blocks/Rar5FileBlock.java") {
            filter { line: String ->
                if (line.trim() == "public class Rar5FileBlock extends Rar5Block {") {
                    line + "\n" + """
                        private boolean finalChecksumMac;
                        public boolean finalChecksumUsesMac() { return finalChecksumMac; }
                        public void joinParts(long start, long end, Rar5FileBlock tail) {
                            dataStart = start;
                            dataEnd = end;
                            finalChecksumMac = tail.isEncrypted() && tail.getCrypto().useMAC();
                            long flag = Rar5Constants.FILE_FLAG_CRC32;
                            fileFlags = (fileFlags & ~flag) | (tail.fileFlags & flag);
                            crc = tail.crc;
                            if (tail.getHash() != null) extraRecords.put(Rar5Constants.EXTRA_ID_HASH, tail.getHash());
                            else extraRecords.remove(Rar5Constants.EXTRA_ID_HASH);
                        }
                    """.trimIndent().prependIndent("    ")
                } else line
            }
        }
        filesMatching("be/stef/rar/RarArchive.java") {
            filter { line: String ->
                if (line.trim() == "public final class RarArchive {") {
                    line + "\n" + """
                        public static RarArchive fromParts(SeekableByteChannel data, String password,
                                                           boolean locked, List<Entry> entries) {
                            return new RarArchive(data, password, locked, entries);
                        }
                    """.trimIndent().prependIndent("    ")
                } else if (line.trim() == "if (crypto.useMAC()) {") {
                    // A split file's early segments can use plain per-part CRCs
                    // while the final segment specifies an authenticated checksum.
                    line.replace("crypto.useMAC()", "crypto.useMAC() || file.finalChecksumUsesMac()")
                } else if (line.trim() == "public static final class Entry {") {
                    line + "\n" + """
                        public static Entry fromPart(Rar4FileBlock block) { return new Entry(block, null); }
                        public static Entry fromPart(Rar5FileBlock block) { return new Entry(null, block); }
                        // Origami Files exposes metadata for regular-file checks.
                        public boolean isRedirect() { return rar5 != null && rar5.getLink() != null; }
                        public int getUnixMode() {
                            if (rar4 != null) return (int) rar4.getUnixMode();
                            return rar5.getHostOS() == 1 ? (int) rar5.getAttributes() : 0;
                        }
                    """.trimIndent().prependIndent("        ")
                } else line
            }
        }
    }
}
val compileUnrar = tasks.register<JavaCompile>("compileUnrar") {
    source(prepareUnrar)
    classpath = files()
    destinationDirectory.set(layout.buildDirectory.dir("generated/unrar/classes"))
    options.encoding = "UTF-8"
    options.release.set(8)
}
val unrarJar = tasks.register<Jar>("unrarJar") {
    archiveBaseName.set("unrar5j-android")
    destinationDirectory.set(layout.buildDirectory.dir("generated/unrar/lib"))
    from(compileUnrar)
}

dependencies {
    arscLibRaw(libs.arsclib)
    "fullImplementation"(files(stripArscFrameworkStubs))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.exifinterface)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.protobuf)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.dhizuku.api)
    implementation(libs.libsu.core)
    implementation(libs.libsu.service)
    implementation(libs.androidx.work.runtime)
    implementation(libs.woff2.decoder)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.compose.material3)

    implementation(libs.androidx.graphics.shapes)
    implementation(libs.kyant.capsule)
    implementation(libs.material.kolor.material3)
    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.coil.compose)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.ui)
    implementation(libs.media3.ffmpeg)
    "fullImplementation"("org.pytorch:executorch-android:1.5.1")

    implementation(libs.smbj) {
        exclude(group = "org.bouncycastle", module = "bcprov-jdk15on")
        exclude(group = "org.bouncycastle", module = "bcprov-jdk15to18")
    }
    implementation(libs.bouncycastle.bcprov)
    // Quick Share uses a fresh, in-memory TLS identity for every receive session.
    implementation(libs.bouncycastle.bcpkix)
    "fullImplementation"(libs.apksig)
    implementation(libs.commons.net)
    implementation(libs.commons.compress)
    implementation(libs.xz)
    unrarSources(libs.unrar5j) { artifact { classifier = "sources" } }
    implementation(files(unrarJar))
    implementation(libs.zip4j)
    implementation(libs.zstd.jni) { artifact { type = "aar" } }
    // The Android AAR contains only Android binaries. Host tests load the desktop JNI resources.
    testRuntimeOnly(libs.zstd.jni)
    implementation(libs.jsch)
    implementation(libs.okhttp)
    implementation(libs.jsoup)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
