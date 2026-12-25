package com.origami.files.data

import androidx.compose.runtime.Immutable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile

enum class ApkPermissionRisk {
    DANGEROUS,
    SPECIAL,
    NORMAL,
    CUSTOM,
}

enum class ApkComponentKind {
    ACTIVITY,
    SERVICE,
    RECEIVER,
    PROVIDER,
}

enum class ApkInstallRelation {
    NOT_INSTALLED,
    UNKNOWN,
    UPGRADE,
    SAME_VERSION,
    DOWNGRADE,
}

@Immutable
data class ApkInstalledCompare(
    val relation: ApkInstallRelation,
    val installedVersionName: String? = null,
    val installedVersionCode: Long? = null,
    val signatureMatches: Boolean? = null,
)

@Immutable
data class ApkSigningSchemeInfo(
    val v1: Boolean = false,
    val v2: Boolean = false,
    val v3: Boolean = false,
    val v31: Boolean = false,
    val v4: Boolean = false,
) {
    val activeLabels: List<String>
        get() = buildList {
            if (v1) add("v1 (JAR)")
            if (v2) add("v2")
            if (v3) add("v3")
            if (v31) add("v3.1")
            if (v4) add("v4")
        }
}

@Immutable
data class ApkCertificateInfo(
    val subject: String,
    val issuer: String,
    val sha256: String,
    val sha1: String,
    val serialNumber: String,
    val sigAlgName: String,
    val notBeforeMs: Long,
    val notAfterMs: Long,
    val isExpired: Boolean,
)

@Immutable
data class ApkComponentInfo(
    val kind: ApkComponentKind,
    val name: String,
    val simpleName: String,
    val exported: Boolean,
    val enabled: Boolean,
    val processName: String? = null,
    val permission: String? = null,
)

@Immutable
data class ApkPermissionInfo(
    val name: String,
    val shortName: String,
    val risk: ApkPermissionRisk,
    val descriptionKey: String? = null,
)

@Immutable
data class ApkNativeLibInfo(
    val abi: String,
    val name: String,
    val path: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
    val knownLabel: String? = null,
    val knownCategory: String? = null,
)

@Immutable
data class ApkLibraryVersionInfo(
    val artifact: String,
    val version: String,
)

@Immutable
data class ApkArchiveEntryInfo(
    val path: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
)

@Immutable
data class ApkSizeBreakdown(
    val fileSizeBytes: Long = 0L,
    val totalUncompressedBytes: Long = 0L,
    val totalEntries: Int = 0,
    val dexCompressedBytes: Long = 0L,
    val dexUncompressedBytes: Long = 0L,
    val dexCount: Int = 0,
    val nativeCompressedBytes: Long = 0L,
    val nativeUncompressedBytes: Long = 0L,
    val nativeCount: Int = 0,
    val resCompressedBytes: Long = 0L,
    val resUncompressedBytes: Long = 0L,
    val assetsCompressedBytes: Long = 0L,
    val assetsUncompressedBytes: Long = 0L,
    val otherCompressedBytes: Long = 0L,
    val otherUncompressedBytes: Long = 0L,
)

@Immutable
data class ApkPackerMatch(
    val name: String,
    val evidence: String,
)

@Immutable
data class ApkSecurityFlags(
    val debuggable: Boolean = false,
    val allowBackup: Boolean = false,
    val usesCleartextTraffic: Boolean = false,
    val testOnly: Boolean = false,
    val largeHeap: Boolean = false,
    val extractNativeLibs: Boolean = true,
)

@Immutable
data class ApkArchiveSnapshot(
    val fileSha256: String = "",
    val signingSchemes: ApkSigningSchemeInfo = ApkSigningSchemeInfo(),
    val sizeBreakdown: ApkSizeBreakdown = ApkSizeBreakdown(),
    val abis: List<String> = emptyList(),
    val nativeLibs: List<ApkNativeLibInfo> = emptyList(),
    val dexFiles: List<ApkArchiveEntryInfo> = emptyList(),
    val largestEntries: List<ApkArchiveEntryInfo> = emptyList(),
    val libraryVersions: List<ApkLibraryVersionInfo> = emptyList(),
    val packers: List<ApkPackerMatch> = emptyList(),
    val techTags: List<String> = emptyList(),
)

@Immutable
data class ApkAnalysisReport(
    val filePath: String,
    val fileName: String,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val compileSdk: Int,
    val sharedUserId: String? = null,
    val securityFlags: ApkSecurityFlags = ApkSecurityFlags(),
    val installedCompare: ApkInstalledCompare = ApkInstalledCompare(ApkInstallRelation.NOT_INSTALLED),
    val archive: ApkArchiveSnapshot = ApkArchiveSnapshot(),
    val certificates: List<ApkCertificateInfo> = emptyList(),
    val permissions: List<ApkPermissionInfo> = emptyList(),
    val components: List<ApkComponentInfo> = emptyList(),
    val features: List<String> = emptyList(),
    val parseWarning: String? = null,
)

/**
 * Pure-Kotlin APK binary, ZIP structure, APK Signing Block (v1/v2/v3/v3.1/v4),
 * native library, packer/hardening, SDK version, and permission classifier.
 * Zero Android framework dependencies — fully JVM unit-testable.
 */
object ApkArchiveInspector {

    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
    private const val APK_SIG_SCHEME_V2_ID = 0x7109871a
    private const val APK_SIG_SCHEME_V3_ID = 0xf05368c0.toInt()
    private const val APK_SIG_SCHEME_V31_ID = 0x1b93ad61
    private const val EOCD_SIGNATURE = 0x06054b50
    private const val MAX_EOCD_SEARCH = 65_535 + 22

    private data class LibRule(
        val prefixOrExact: String,
        val isPrefix: Boolean,
        val label: String,
        val category: String,
        val techTag: String? = null,
    )

    private val KNOWN_LIB_RULES = listOf(
        LibRule("libflutter.so", false, "Flutter Engine", "UI Framework", "Flutter"),
        LibRule("libapp.so", false, "Flutter AOT App", "UI Framework", "Flutter"),
        LibRule("libreactnative", true, "React Native", "UI Framework", "React Native"),
        LibRule("libhermes", true, "Hermes JS Engine", "JS Runtime", "React Native"),
        LibRule("libjsc.so", false, "JavaScriptCore", "JS Runtime"),
        LibRule("libfbjni.so", false, "Facebook JNI", "Runtime"),
        LibRule("libunity.so", false, "Unity Engine", "Game Engine", "Unity"),
        LibRule("libil2cpp.so", false, "Unity IL2CPP", "Game Engine", "Unity"),
        LibRule("libUE4.so", false, "Unreal Engine 4", "Game Engine", "Unreal"),
        LibRule("libUnreal.so", false, "Unreal Engine 5", "Game Engine", "Unreal"),
        LibRule("libcocos", true, "Cocos2d Engine", "Game Engine", "Cocos2d"),
        LibRule("libgodot", true, "Godot Engine", "Game Engine", "Godot"),
        LibRule("libffmpeg", true, "FFmpeg", "Media", "FFmpeg"),
        LibRule("libavcodec", true, "FFmpeg libavcodec", "Media", "FFmpeg"),
        LibRule("libavformat", true, "FFmpeg libavformat", "Media", "FFmpeg"),
        LibRule("libijkffmpeg", true, "IjkPlayer FFmpeg", "Media", "FFmpeg"),
        LibRule("libijkplayer", true, "IjkPlayer", "Media"),
        LibRule("libmpv", true, "mpv Player", "Media", "mpv"),
        LibRule("libvlc", true, "VLC Media Engine", "Media"),
        LibRule("libjingle_peerconnection", true, "WebRTC", "RTC / Media", "WebRTC"),
        LibRule("libagora", true, "Agora RTC", "RTC / Media"),
        LibRule("libmmkv.so", false, "Tencent MMKV", "Storage"),
        LibRule("libmarsxlog.so", false, "Tencent Mars XLog", "Logging"),
        LibRule("libwc_sqlcipher", true, "SQLCipher", "Database"),
        LibRule("libsqlcipher", true, "SQLCipher", "Database"),
        LibRule("libwcdb", true, "Tencent WCDB", "Database"),
        LibRule("librealm", true, "Realm Database", "Database"),
        LibRule("libobjectbox", true, "ObjectBox", "Database"),
        LibRule("libcronet", true, "Chromium Cronet", "Networking", "Cronet"),
        LibRule("libconscrypt", true, "Conscrypt TLS", "Crypto / TLS"),
        LibRule("libboringssl", true, "BoringSSL", "Crypto / TLS"),
        LibRule("libcrypto", true, "OpenSSL Crypto", "Crypto / TLS"),
        LibRule("libssl", true, "OpenSSL TLS", "Crypto / TLS"),
        LibRule("libopencv", true, "OpenCV", "Vision", "OpenCV"),
        LibRule("libtensorflowlite", true, "TensorFlow Lite", "AI / ML", "TFLite"),
        LibRule("libonnxruntime", true, "ONNX Runtime", "AI / ML", "ONNX"),
        LibRule("libncnn", true, "Tencent NCNN", "AI / ML", "NCNN"),
        LibRule("libMNN", true, "Alibaba MNN", "AI / ML", "MNN"),
        LibRule("libBugly", true, "Tencent Bugly", "Crash Reporting"),
        LibRule("libcrashlytics", true, "Firebase Crashlytics", "Crash Reporting"),
        LibRule("libsentry", true, "Sentry Native", "Crash Reporting"),
        LibRule("libmm", true, "Native Media / Memory", "Utility"),
        LibRule("libwebp", true, "libwebp", "Image Codec"),
        LibRule("libavif", true, "libavif", "Image Codec"),
        LibRule("libdav1d", true, "dav1d AV1 Decoder", "Video Codec"),
        LibRule("libvpx", true, "libvpx VP8/VP9", "Video Codec"),
        LibRule("libopus", true, "Opus Audio", "Audio Codec"),
        LibRule("libflac", true, "FLAC Audio", "Audio Codec"),
        LibRule("libskia", true, "Skia Graphics", "Graphics"),
        LibRule("libandroidx.graphics.path.so", false, "AndroidX Graphics Path", "Jetpack"),
        LibRule("libdatastore_shared_counter.so", false, "Jetpack DataStore", "Jetpack"),
        LibRule("libimage_processing_util_jni.so", false, "CameraX Image Processing", "Jetpack"),
        LibRule("libbarhopper", true, "ML Kit Barcode", "Vision"),
        LibRule("libpdfium", true, "PDFium", "Document"),
        LibRule("libmupdf", true, "MuPDF", "Document"),
        LibRule("libpag.so", false, "Tencent PAG", "Animation"),
        LibRule("libsvga", true, "SVGA Player", "Animation"),
        LibRule("libc++_shared.so", false, "LLVM C++ Shared Runtime", "NDK Runtime"),
        LibRule("libRSSupport.so", false, "RenderScript Support", "Graphics"),
    )

    private data class PackerRule(
        val name: String,
        val match: (entryPath: String, fileName: String) -> Boolean,
    )

    private val PACKER_RULES = listOf(
        PackerRule("360 加固") { _, f -> f.startsWith("libjiagu", ignoreCase = true) || f.equals("libprotectClass.so", ignoreCase = true) },
        PackerRule("腾讯乐固") { p, f -> f.startsWith("libshell", ignoreCase = true) || f.equals("libtup.so", ignoreCase = true) || p.equals("assets/mix.dex", ignoreCase = true) || p.equals("assets/0OO00l111l1l", ignoreCase = true) },
        PackerRule("爱加密") { p, f -> f.equals("libexec.so", ignoreCase = true) || f.equals("libexecmain.so", ignoreCase = true) || p.contains("ijiami", ignoreCase = true) },
        PackerRule("梆梆安全") { _, f -> f.startsWith("libSecShell", ignoreCase = true) || f.startsWith("libDexHelper", ignoreCase = true) || f.equals("libsecexe.so", ignoreCase = true) },
        PackerRule("百度加固") { _, f -> f.startsWith("libbaiduprotect", ignoreCase = true) },
        PackerRule("阿里聚安全") { _, f -> f.startsWith("libsgmain", ignoreCase = true) || f.equals("libmobisec.so", ignoreCase = true) || f.equals("libdemolish.so", ignoreCase = true) },
        PackerRule("网易易盾") { _, f -> f.startsWith("libnesec", ignoreCase = true) },
        PackerRule("娜迦加固") { _, f -> f.equals("libddog.so", ignoreCase = true) || f.equals("libfdog.so", ignoreCase = true) || f.equals("libchaosvmp.so", ignoreCase = true) },
        PackerRule("顶象加固") { _, f -> f.startsWith("libx3g", ignoreCase = true) || f.startsWith("libDXRisk", ignoreCase = true) },
        PackerRule("几维安全") { _, f -> f.startsWith("libkwscmm", ignoreCase = true) || f.startsWith("libkwscr", ignoreCase = true) },
    )

    private val DANGEROUS_PERMISSIONS = mapOf(
        "android.permission.CAMERA" to "camera",
        "android.permission.RECORD_AUDIO" to "microphone",
        "android.permission.ACCESS_FINE_LOCATION" to "fine_location",
        "android.permission.ACCESS_COARSE_LOCATION" to "coarse_location",
        "android.permission.ACCESS_BACKGROUND_LOCATION" to "bg_location",
        "android.permission.READ_EXTERNAL_STORAGE" to "read_storage",
        "android.permission.WRITE_EXTERNAL_STORAGE" to "write_storage",
        "android.permission.READ_MEDIA_IMAGES" to "read_images",
        "android.permission.READ_MEDIA_VIDEO" to "read_video",
        "android.permission.READ_MEDIA_AUDIO" to "read_audio",
        "android.permission.READ_CONTACTS" to "read_contacts",
        "android.permission.WRITE_CONTACTS" to "write_contacts",
        "android.permission.GET_ACCOUNTS" to "accounts",
        "android.permission.READ_CALL_LOG" to "call_log",
        "android.permission.WRITE_CALL_LOG" to "call_log",
        "android.permission.CALL_PHONE" to "call_phone",
        "android.permission.READ_PHONE_STATE" to "phone_state",
        "android.permission.READ_PHONE_NUMBERS" to "phone_state",
        "android.permission.SEND_SMS" to "sms",
        "android.permission.RECEIVE_SMS" to "sms",
        "android.permission.READ_SMS" to "sms",
        "android.permission.READ_CALENDAR" to "calendar",
        "android.permission.WRITE_CALENDAR" to "calendar",
        "android.permission.BODY_SENSORS" to "sensors",
        "android.permission.ACTIVITY_RECOGNITION" to "activity",
        "android.permission.POST_NOTIFICATIONS" to "notifications",
        "android.permission.BLUETOOTH_CONNECT" to "bluetooth",
        "android.permission.BLUETOOTH_SCAN" to "bluetooth",
        "android.permission.NEARBY_WIFI_DEVICES" to "nearby_wifi",
    )

    private val SPECIAL_PERMISSIONS = mapOf(
        "android.permission.MANAGE_EXTERNAL_STORAGE" to "all_files",
        "android.permission.REQUEST_INSTALL_PACKAGES" to "install_packages",
        "android.permission.SYSTEM_ALERT_WINDOW" to "overlay",
        "android.permission.WRITE_SETTINGS" to "write_settings",
        "android.permission.PACKAGE_USAGE_STATS" to "usage_stats",
        "android.permission.QUERY_ALL_PACKAGES" to "query_packages",
        "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" to "battery_opt",
        "android.permission.SCHEDULE_EXACT_ALARM" to "exact_alarm",
        "android.permission.BIND_ACCESSIBILITY_SERVICE" to "accessibility",
        "android.permission.BIND_DEVICE_ADMIN" to "device_admin",
        "android.permission.BIND_VPN_SERVICE" to "vpn",
        "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to "notification_listener",
    )

    private val NORMAL_DESCRIPTIONS = mapOf(
        "android.permission.INTERNET" to "internet",
        "android.permission.ACCESS_NETWORK_STATE" to "network_state",
        "android.permission.ACCESS_WIFI_STATE" to "wifi_state",
        "android.permission.FOREGROUND_SERVICE" to "foreground_service",
        "android.permission.WAKE_LOCK" to "wake_lock",
        "android.permission.RECEIVE_BOOT_COMPLETED" to "boot_completed",
        "android.permission.VIBRATE" to "vibrate",
        "android.permission.NFC" to "nfc",
        "android.permission.USE_BIOMETRIC" to "biometric",
    )

    fun classifyPermission(name: String): ApkPermissionInfo {
        val clean = name.trim()
        val shortName = clean.substringAfterLast('.')
        return when {
            clean in DANGEROUS_PERMISSIONS -> ApkPermissionInfo(clean, shortName, ApkPermissionRisk.DANGEROUS, DANGEROUS_PERMISSIONS[clean])
            clean in SPECIAL_PERMISSIONS -> ApkPermissionInfo(clean, shortName, ApkPermissionRisk.SPECIAL, SPECIAL_PERMISSIONS[clean])
            clean.startsWith("android.permission.") -> ApkPermissionInfo(clean, shortName, ApkPermissionRisk.NORMAL, NORMAL_DESCRIPTIONS[clean])
            else -> ApkPermissionInfo(clean, shortName, ApkPermissionRisk.CUSTOM, null)
        }
    }

    fun matchNativeLibraryRule(fileName: String): Pair<String, String>? {
        for (rule in KNOWN_LIB_RULES) {
            val matched = if (rule.isPrefix) {
                fileName.startsWith(rule.prefixOrExact, ignoreCase = true)
            } else {
                fileName.equals(rule.prefixOrExact, ignoreCase = true)
            }
            if (matched) return rule.label to rule.category
        }
        return null
    }

    fun apiLevelToAndroidVersion(api: Int): String = when (api) {
        21 -> "Android 5.0"
        22 -> "Android 5.1"
        23 -> "Android 6.0"
        24 -> "Android 7.0"
        25 -> "Android 7.1"
        26 -> "Android 8.0"
        27 -> "Android 8.1"
        28 -> "Android 9"
        29 -> "Android 10"
        30 -> "Android 11"
        31 -> "Android 12"
        32 -> "Android 12L"
        33 -> "Android 13"
        34 -> "Android 14"
        35 -> "Android 15"
        36 -> "Android 16"
        37 -> "Android 17"
        else -> if (api > 37) "Android (API $api)" else "API $api"
    }

    fun formatApiLabel(api: Int): String =
        if (api <= 0) "-" else "API $api · ${apiLevelToAndroidVersion(api)}"

    fun inspectArchive(file: File, computeSha256: Boolean = true): ApkArchiveSnapshot {
        if (!file.isFile) return ApkArchiveSnapshot()

        val sha256 = if (computeSha256) computeFileSha256(file) else ""
        val blockSchemes = detectSigningBlockSchemes(file)
        val hasV4Idsig = File("${file.absolutePath}.idsig").isFile

        var hasV1Sf = false
        var hasV1Sig = false
        var totalEntries = 0
        var totalUncompressed = 0L
        var dexComp = 0L
        var dexUncomp = 0L
        var nativeComp = 0L
        var nativeUncomp = 0L
        var resComp = 0L
        var resUncomp = 0L
        var assetsComp = 0L
        var assetsUncomp = 0L
        var otherComp = 0L
        var otherUncomp = 0L

        val abis = linkedSetOf<String>()
        val nativeLibs = mutableListOf<ApkNativeLibInfo>()
        val dexFiles = mutableListOf<ApkArchiveEntryInfo>()
        val allEntries = mutableListOf<ApkArchiveEntryInfo>()
        val libVersions = linkedMapOf<String, String>()
        val packerEvidence = linkedMapOf<String, String>()
        val techTags = linkedSetOf<String>()

        var hasKotlinMeta = false
        var hasComposeVersion = false

        runCatching {
            ZipFile(file).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    totalEntries++
                    val path = entry.name.trimStart('/')
                    val leaf = path.substringAfterLast('/')
                    val comp = entry.compressedSize.coerceAtLeast(0L)
                    val uncomp = entry.size.coerceAtLeast(0L)
                    totalUncompressed += uncomp

                    allEntries.add(ApkArchiveEntryInfo(path, comp, uncomp))

                    // Categorize size breakdown
                    when {
                        path.endsWith(".dex", ignoreCase = true) && !path.contains('/') -> {
                            dexComp += comp
                            dexUncomp += uncomp
                            dexFiles.add(ApkArchiveEntryInfo(path, comp, uncomp))
                        }
                        path.startsWith("lib/") && path.endsWith(".so", ignoreCase = true) -> {
                            nativeComp += comp
                            nativeUncomp += uncomp
                            val parts = path.split('/')
                            val abi = parts.getOrNull(1).orEmpty()
                            if (abi.isNotEmpty()) abis.add(abi)
                            val matchedRule = KNOWN_LIB_RULES.firstOrNull { r ->
                                if (r.isPrefix) leaf.startsWith(r.prefixOrExact, ignoreCase = true)
                                else leaf.equals(r.prefixOrExact, ignoreCase = true)
                            }
                            matchedRule?.techTag?.let { techTags.add(it) }
                            nativeLibs.add(
                                ApkNativeLibInfo(
                                    abi = abi,
                                    name = leaf,
                                    path = path,
                                    compressedBytes = comp,
                                    uncompressedBytes = uncomp,
                                    knownLabel = matchedRule?.label,
                                    knownCategory = matchedRule?.category,
                                ),
                            )
                        }
                        path.startsWith("res/") || path.equals("resources.arsc", ignoreCase = true) -> {
                            resComp += comp
                            resUncomp += uncomp
                        }
                        path.startsWith("assets/") -> {
                            assetsComp += comp
                            assetsUncomp += uncomp
                        }
                        else -> {
                            otherComp += comp
                            otherUncomp += uncomp
                        }
                    }

                    // v1 JAR signature files
                    if (path.startsWith("META-INF/", ignoreCase = true) && path.count { it == '/' } == 1) {
                        val upper = leaf.uppercase(Locale.ROOT)
                        if (upper.endsWith(".SF")) hasV1Sf = true
                        if (upper.endsWith(".RSA") || upper.endsWith(".DSA") || upper.endsWith(".EC")) hasV1Sig = true
                    }

                    // Tech stack hints
                    if (path.startsWith("kotlin/") || path.endsWith(".kotlin_builtins") || path.endsWith(".kotlin_module")) {
                        hasKotlinMeta = true
                    }
                    if (path.startsWith("assets/flutter_assets/")) {
                        techTags.add("Flutter")
                    }
                    if (path.equals("assets/index.android.bundle", ignoreCase = true)) {
                        techTags.add("React Native")
                    }

                    // Packer detection
                    for (rule in PACKER_RULES) {
                        if (rule.name !in packerEvidence && rule.match(path, leaf)) {
                            packerEvidence[rule.name] = path
                        }
                    }

                    // Library versions from META-INF/*.version (e.g., androidx.compose.material3_material3.version)
                    if (path.startsWith("META-INF/") && path.endsWith(".version") && uncomp in 1L..256L) {
                        val rawArtifact = leaf.removeSuffix(".version")
                        val verText = runCatching {
                            zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText().trim() }
                        }.getOrNull()
                        if (!verText.isNullOrBlank() && verText.length <= 64 && !verText.contains('\n')) {
                            val cleanArtifact = rawArtifact.replace('_', ':')
                            libVersions[cleanArtifact] = verText
                            if (cleanArtifact.contains("compose", ignoreCase = true)) hasComposeVersion = true
                            if (cleanArtifact.contains("media3", ignoreCase = true)) techTags.add("Media3")
                        }
                    }
                }
            }
        }

        if (hasKotlinMeta) techTags.add("Kotlin")
        if (hasComposeVersion) techTags.add("Jetpack Compose")

        val abiOrder = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
        val sortedAbis = abis.sortedWith(
            compareBy<String> { abi -> abiOrder.indexOf(abi).let { if (it >= 0) it else 99 } }.thenBy { it },
        )

        val sortedLibs = nativeLibs.sortedWith(
            compareBy<ApkNativeLibInfo> { abiOrder.indexOf(it.abi).let { idx -> if (idx >= 0) idx else 99 } }
                .thenBy { it.abi }
                .thenByDescending { it.uncompressedBytes },
        )
        val sortedDex = dexFiles.sortedWith { a, b -> FileSorter.naturalCompare(a.path, b.path) }
        val largest = allEntries.sortedByDescending { it.compressedBytes }.take(20)
        val sortedVersions = libVersions.entries
            .map { ApkLibraryVersionInfo(it.key, it.value) }
            .sortedBy { it.artifact.lowercase(Locale.ROOT) }
        val packers = packerEvidence.entries.map { ApkPackerMatch(it.key, it.value) }

        return ApkArchiveSnapshot(
            fileSha256 = sha256,
            signingSchemes = blockSchemes.copy(
                v1 = hasV1Sf && hasV1Sig,
                v4 = hasV4Idsig,
            ),
            sizeBreakdown = ApkSizeBreakdown(
                fileSizeBytes = file.length(),
                totalUncompressedBytes = totalUncompressed,
                totalEntries = totalEntries,
                dexCompressedBytes = dexComp,
                dexUncompressedBytes = dexUncomp,
                dexCount = dexFiles.size,
                nativeCompressedBytes = nativeComp,
                nativeUncompressedBytes = nativeUncomp,
                nativeCount = nativeLibs.size,
                resCompressedBytes = resComp,
                resUncompressedBytes = resUncomp,
                assetsCompressedBytes = assetsComp,
                assetsUncompressedBytes = assetsUncomp,
                otherCompressedBytes = otherComp,
                otherUncompressedBytes = otherUncomp,
            ),
            abis = sortedAbis,
            nativeLibs = sortedLibs,
            dexFiles = sortedDex,
            largestEntries = largest,
            libraryVersions = sortedVersions,
            packers = packers,
            techTags = techTags.toList(),
        )
    }

    /**
     * Parses the binary APK Signing Block located immediately before the ZIP Central Directory
     * to detect APK Signature Scheme v2, v3, and v3.1 without requiring Android framework APIs.
     */
    fun detectSigningBlockSchemes(file: File): ApkSigningSchemeInfo = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < 22L) return ApkSigningSchemeInfo()

            // Locate ZIP End of Central Directory (EOCD)
            val searchLen = minOf(fileLen, MAX_EOCD_SEARCH.toLong()).toInt()
            val tail = ByteArray(searchLen)
            raf.seek(fileLen - searchLen)
            raf.readFully(tail)

            var eocdOffsetInTail = -1
            for (i in searchLen - 22 downTo 0) {
                val sig = (tail[i].toInt() and 0xFF) or
                    ((tail[i + 1].toInt() and 0xFF) shl 8) or
                    ((tail[i + 2].toInt() and 0xFF) shl 16) or
                    ((tail[i + 3].toInt() and 0xFF) shl 24)
                if (sig == EOCD_SIGNATURE) {
                    val commentLen = (tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)
                    if (i + 22 + commentLen == searchLen) {
                        eocdOffsetInTail = i
                        break
                    }
                }
            }
            if (eocdOffsetInTail < 0) return ApkSigningSchemeInfo()

            val eocdBuf = ByteBuffer.wrap(tail, eocdOffsetInTail, 22).slice().order(ByteOrder.LITTLE_ENDIAN)
            val cdOffset = eocdBuf.getInt(16).toLong() and 0xFFFFFFFFL
            if (cdOffset < 32L || cdOffset > fileLen) return ApkSigningSchemeInfo()

            // Read 24-byte footer right before Central Directory: [8-byte size][16-byte magic]
            val footer = ByteArray(24)
            raf.seek(cdOffset - 24L)
            raf.readFully(footer)
            for (k in 0 until 16) {
                if (footer[8 + k] != APK_SIG_BLOCK_MAGIC[k]) {
                    return ApkSigningSchemeInfo()
                }
            }
            val blockSizeInFooter = ByteBuffer.wrap(footer, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long
            if (blockSizeInFooter < 24L || blockSizeInFooter > 32L * 1024L * 1024L) {
                return ApkSigningSchemeInfo()
            }
            val totalBlockSize = blockSizeInFooter + 8L
            val blockStart = cdOffset - totalBlockSize
            if (blockStart < 0L) return ApkSigningSchemeInfo()

            val headerBuf = ByteArray(8)
            raf.seek(blockStart)
            raf.readFully(headerBuf)
            val blockSizeInHeader = ByteBuffer.wrap(headerBuf).order(ByteOrder.LITTLE_ENDIAN).long
            if (blockSizeInHeader != blockSizeInFooter) return ApkSigningSchemeInfo()

            // Scan length-prefixed ID-value pairs inside the signing block
            val pairsSize = (blockSizeInFooter - 24L).toInt()
            if (pairsSize <= 0) return ApkSigningSchemeInfo()
            val pairsBytes = ByteArray(pairsSize)
            raf.seek(blockStart + 8L)
            raf.readFully(pairsBytes)
            val pairs = ByteBuffer.wrap(pairsBytes).order(ByteOrder.LITTLE_ENDIAN)

            var hasV2 = false
            var hasV3 = false
            var hasV31 = false
            while (pairs.remaining() >= 12) {
                val pairLen = pairs.long
                if (pairLen < 4L || pairLen > pairs.remaining().toLong()) break
                val id = pairs.int
                when (id) {
                    APK_SIG_SCHEME_V2_ID -> hasV2 = true
                    APK_SIG_SCHEME_V3_ID -> hasV3 = true
                    APK_SIG_SCHEME_V31_ID -> hasV31 = true
                }
                val skip = (pairLen - 4L).toInt()
                pairs.position(pairs.position() + skip)
            }
            ApkSigningSchemeInfo(v2 = hasV2, v3 = hasV3, v31 = hasV31)
        }
    }.getOrDefault(ApkSigningSchemeInfo())

    fun computeFileSha256(file: File): String = runCatching {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        digest.digest().joinToString("") { "%02X".format(it) }
    }.getOrDefault("")

    fun formatFingerprintColonHex(bytes: ByteArray): String =
        bytes.joinToString(":") { "%02X".format(it) }
}
