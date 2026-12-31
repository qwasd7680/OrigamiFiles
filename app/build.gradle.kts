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
        versionCode = 15
        versionName = "1.5.2"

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

    packaging {
        dex {
            useLegacyPackaging = true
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
    archiveBaseName.set("ARSCLib-android")
    destinationDirectory.set(layout.buildDirectory.dir("generated/arsc-stripped"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(arscLibRaw.elements.map { locations -> locations.map { zipTree(it.asFile) } }) {
        exclude("android/**")
        exclude("org/xmlpull/**")
    }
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
    "fullImplementation"(libs.bouncycastle.bcpkix)
    "fullImplementation"(libs.apksig)
    implementation(libs.commons.net)
    implementation(libs.jsch)
    implementation(libs.okhttp)
    implementation(libs.jsoup)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    // Shared WebDAV tests generate a local TLS certificate on the JVM.
    testImplementation(libs.bouncycastle.bcpkix)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
