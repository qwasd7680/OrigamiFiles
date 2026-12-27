package com.origami.files.data

import androidx.compose.runtime.Immutable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.PriorityQueue
import java.util.zip.ZipFile

enum class ApkPermissionRisk { DANGEROUS, SPECIAL, NORMAL, CUSTOM }
enum class ApkComponentKind { ACTIVITY, SERVICE, RECEIVER, PROVIDER }
enum class ApkInstallRelation { NOT_INSTALLED, UNKNOWN, UPGRADE, SAME_VERSION, DOWNGRADE }

@Immutable data class ApkInstalledCompare(val relation: ApkInstallRelation, val installedVersionName: String? = null, val installedVersionCode: Long? = null, val signatureMatches: Boolean? = null)
@Immutable data class ApkSigningSchemeInfo(val v1: Boolean = false, val v2: Boolean = false, val v3: Boolean = false, val v31: Boolean = false, val v4: Boolean = false) {
    val activeLabels: List<String> get() = buildList { if (v1) add("v1 (JAR)"); if (v2) add("v2"); if (v3) add("v3"); if (v31) add("v3.1"); if (v4) add("v4") }
}
@Immutable data class ApkCertificateInfo(
    val subject: String, val issuer: String, val sha256: String, val sha1: String,
    val serialNumber: String, val sigAlgName: String, val notBeforeMs: Long, val notAfterMs: Long, val isExpired: Boolean,
)
@Immutable data class ApkComponentInfo(val kind: ApkComponentKind, val name: String, val simpleName: String, val exported: Boolean, val enabled: Boolean, val processName: String? = null, val permission: String? = null)
@Immutable data class ApkPermissionInfo(val name: String, val shortName: String, val risk: ApkPermissionRisk, val descriptionKey: String? = null)
@Immutable data class ApkNativeLibInfo(val abi: String, val name: String, val path: String, val compressedBytes: Long, val uncompressedBytes: Long, val knownLabel: String? = null, val knownCategory: String? = null)
@Immutable data class ApkLibraryVersionInfo(val artifact: String, val version: String)
@Immutable data class ApkArchiveEntryInfo(val path: String, val compressedBytes: Long, val uncompressedBytes: Long)
@Immutable data class ApkPackerMatch(val name: String, val evidence: String)
@Immutable data class ApkSizeBreakdown(
    val fileSizeBytes: Long = 0L, val totalUncompressedBytes: Long = 0L, val totalEntries: Int = 0,
    val dexCompressedBytes: Long = 0L, val dexUncompressedBytes: Long = 0L, val dexCount: Int = 0,
    val nativeCompressedBytes: Long = 0L, val nativeUncompressedBytes: Long = 0L, val nativeCount: Int = 0,
    val resCompressedBytes: Long = 0L, val resUncompressedBytes: Long = 0L, val assetsCompressedBytes: Long = 0L,
    val assetsUncompressedBytes: Long = 0L, val otherCompressedBytes: Long = 0L, val otherUncompressedBytes: Long = 0L,
)
@Immutable data class ApkSecurityFlags(
    val debuggable: Boolean = false, val allowBackup: Boolean = false, val usesCleartextTraffic: Boolean = false,
    val testOnly: Boolean = false, val largeHeap: Boolean = false, val extractNativeLibs: Boolean = true,
)
@Immutable data class ApkArchiveSnapshot(
    val fileSha256: String = "", val signingSchemes: ApkSigningSchemeInfo = ApkSigningSchemeInfo(), val sizeBreakdown: ApkSizeBreakdown = ApkSizeBreakdown(),
    val abis: List<String> = emptyList(), val nativeLibs: List<ApkNativeLibInfo> = emptyList(), val dexFiles: List<ApkArchiveEntryInfo> = emptyList(),
    val largestEntries: List<ApkArchiveEntryInfo> = emptyList(), val libraryVersions: List<ApkLibraryVersionInfo> = emptyList(),
    val packers: List<ApkPackerMatch> = emptyList(), val techTags: List<String> = emptyList(),
)
@Immutable data class ApkAnalysisReport(
    val filePath: String, val fileName: String, val appName: String, val packageName: String, val versionName: String, val versionCode: Long,
    val minSdk: Int, val targetSdk: Int, val compileSdk: Int, val sharedUserId: String? = null, val securityFlags: ApkSecurityFlags = ApkSecurityFlags(),
    val installedCompare: ApkInstalledCompare = ApkInstalledCompare(ApkInstallRelation.NOT_INSTALLED), val archive: ApkArchiveSnapshot = ApkArchiveSnapshot(),
    val certificates: List<ApkCertificateInfo> = emptyList(), val permissions: List<ApkPermissionInfo> = emptyList(),
    val components: List<ApkComponentInfo> = emptyList(), val features: List<String> = emptyList(), val parseWarning: String? = null,
)

/** Pure-Kotlin APK binary, ZIP, Signing Block (v1/v2/v3/v3.1/v4), native lib, packer, SDK & permission inspector. */
object ApkArchiveInspector {
    private val APK_SIG_BLOCK_MAGIC = "APK Sig Block 42".toByteArray(Charsets.US_ASCII)
    private const val APK_SIG_SCHEME_V2_ID = 0x7109871a; private const val APK_SIG_SCHEME_V3_ID = 0xf05368c0.toInt()
    private const val APK_SIG_SCHEME_V31_ID = 0x1b93ad61; private const val EOCD_SIGNATURE = 0x06054b50
    private const val MAX_EOCD_SEARCH = 65_535 + 22; private const val MAX_LARGEST_ENTRIES = 20
    private val ABI_ORDER = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    private data class LibRule(val match: String, val isPrefix: Boolean, val label: String, val category: String, val techTag: String? = null)
    private data class PackerRule(val name: String, val match: (entryPath: String, fileName: String) -> Boolean)

    private val KNOWN_LIB_RULES = listOf(
        LibRule("libflutter.so", false, "Flutter Engine", "UI Framework", "Flutter"), LibRule("libapp.so", false, "Flutter AOT App", "UI Framework", "Flutter"),
        LibRule("libreactnative", true, "React Native", "UI Framework", "React Native"), LibRule("libhermes", true, "Hermes JS Engine", "JS Runtime", "React Native"),
        LibRule("libjsc.so", false, "JavaScriptCore", "JS Runtime"), LibRule("libfbjni.so", false, "Facebook JNI", "Runtime"),
        LibRule("libunity.so", false, "Unity Engine", "Game Engine", "Unity"), LibRule("libil2cpp.so", false, "Unity IL2CPP", "Game Engine", "Unity"),
        LibRule("libUE4.so", false, "Unreal Engine 4", "Game Engine", "Unreal"), LibRule("libUnreal.so", false, "Unreal Engine 5", "Game Engine", "Unreal"),
        LibRule("libcocos", true, "Cocos2d Engine", "Game Engine", "Cocos2d"), LibRule("libgodot", true, "Godot Engine", "Game Engine", "Godot"),
        LibRule("libffmpeg", true, "FFmpeg", "Media", "FFmpeg"), LibRule("libavcodec", true, "FFmpeg libavcodec", "Media", "FFmpeg"),
        LibRule("libavformat", true, "FFmpeg libavformat", "Media", "FFmpeg"), LibRule("libijkffmpeg", true, "IjkPlayer FFmpeg", "Media", "FFmpeg"),
        LibRule("libijkplayer", true, "IjkPlayer", "Media"), LibRule("libmpv", true, "mpv Player", "Media", "mpv"),
        LibRule("libvlc", true, "VLC Media Engine", "Media"), LibRule("libjingle_peerconnection", true, "WebRTC", "RTC / Media", "WebRTC"),
        LibRule("libagora", true, "Agora RTC", "RTC / Media"), LibRule("libmmkv.so", false, "Tencent MMKV", "Storage"),
        LibRule("libmarsxlog.so", false, "Tencent Mars XLog", "Logging"), LibRule("libwc_sqlcipher", true, "SQLCipher", "Database"),
        LibRule("libsqlcipher", true, "SQLCipher", "Database"), LibRule("libwcdb", true, "Tencent WCDB", "Database"),
        LibRule("librealm", true, "Realm Database", "Database"), LibRule("libobjectbox", true, "ObjectBox", "Database"),
        LibRule("libcronet", true, "Chromium Cronet", "Networking", "Cronet"), LibRule("libconscrypt", true, "Conscrypt TLS", "Crypto / TLS"),
        LibRule("libboringssl", true, "BoringSSL", "Crypto / TLS"), LibRule("libcrypto", true, "OpenSSL Crypto", "Crypto / TLS"),
        LibRule("libssl", true, "OpenSSL TLS", "Crypto / TLS"), LibRule("libopencv", true, "OpenCV", "Vision", "OpenCV"),
        LibRule("libtensorflowlite", true, "TensorFlow Lite", "AI / ML", "TFLite"), LibRule("libonnxruntime", true, "ONNX Runtime", "AI / ML", "ONNX"),
        LibRule("libncnn", true, "Tencent NCNN", "AI / ML", "NCNN"), LibRule("libMNN", true, "Alibaba MNN", "AI / ML", "MNN"),
        LibRule("libBugly", true, "Tencent Bugly", "Crash Reporting"), LibRule("libcrashlytics", true, "Firebase Crashlytics", "Crash Reporting"),
        LibRule("libsentry", true, "Sentry Native", "Crash Reporting"), LibRule("libmm", true, "Native Media / Memory", "Utility"),
        LibRule("libwebp", true, "libwebp", "Image Codec"), LibRule("libavif", true, "libavif", "Image Codec"),
        LibRule("libdav1d", true, "dav1d AV1 Decoder", "Video Codec"), LibRule("libvpx", true, "libvpx VP8/VP9", "Video Codec"),
        LibRule("libopus", true, "Opus Audio", "Audio Codec"), LibRule("libflac", true, "FLAC Audio", "Audio Codec"),
        LibRule("libskia", true, "Skia Graphics", "Graphics"), LibRule("libandroidx.graphics.path.so", false, "AndroidX Graphics Path", "Jetpack"),
        LibRule("libdatastore_shared_counter.so", false, "Jetpack DataStore", "Jetpack"), LibRule("libimage_processing_util_jni.so", false, "CameraX Image Processing", "Jetpack"),
        LibRule("libbarhopper", true, "ML Kit Barcode", "Vision"), LibRule("libpdfium", true, "PDFium", "Document"),
        LibRule("libmupdf", true, "MuPDF", "Document"), LibRule("libpag.so", false, "Tencent PAG", "Animation"),
        LibRule("libsvga", true, "SVGA Player", "Animation"), LibRule("libc++_shared.so", false, "LLVM C++ Shared Runtime", "NDK Runtime"),
        LibRule("libRSSupport.so", false, "RenderScript Support", "Graphics"),
    )

    private val PACKER_RULES = listOf(
        PackerRule("360 加固") { _, f -> f.startsWith("libjiagu", true) || f.equals("libprotectClass.so", true) },
        PackerRule("腾讯乐固") { p, f -> f.startsWith("libshell", true) || f.equals("libtup.so", true) || p.equals("assets/mix.dex", true) || p.equals("assets/0OO00l111l1l", true) },
        PackerRule("爱加密") { p, f -> f.equals("libexec.so", true) || f.equals("libexecmain.so", true) || p.contains("ijiami", true) },
        PackerRule("梆梆安全") { _, f -> f.startsWith("libSecShell", true) || f.startsWith("libDexHelper", true) || f.equals("libsecexe.so", true) },
        PackerRule("百度加固") { _, f -> f.startsWith("libbaiduprotect", true) },
        PackerRule("阿里聚安全") { _, f -> f.startsWith("libsgmain", true) || f.equals("libmobisec.so", true) || f.equals("libdemolish.so", true) },
        PackerRule("网易易盾") { _, f -> f.startsWith("libnesec", true) },
        PackerRule("娜迦加固") { _, f -> f.equals("libddog.so", true) || f.equals("libfdog.so", true) || f.equals("libchaosvmp.so", true) },
        PackerRule("顶象加固") { _, f -> f.startsWith("libx3g", true) || f.startsWith("libDXRisk", true) },
        PackerRule("几维安全") { _, f -> f.startsWith("libkwscmm", true) || f.startsWith("libkwscr", true) },
    )

    private val DANGEROUS_PERMISSIONS = mapOf(
        "android.permission.CAMERA" to "camera", "android.permission.RECORD_AUDIO" to "microphone", "android.permission.ACCESS_FINE_LOCATION" to "fine_location",
        "android.permission.ACCESS_COARSE_LOCATION" to "coarse_location", "android.permission.ACCESS_BACKGROUND_LOCATION" to "bg_location",
        "android.permission.READ_EXTERNAL_STORAGE" to "read_storage", "android.permission.WRITE_EXTERNAL_STORAGE" to "write_storage",
        "android.permission.READ_MEDIA_IMAGES" to "read_images", "android.permission.READ_MEDIA_VIDEO" to "read_video", "android.permission.READ_MEDIA_AUDIO" to "read_audio",
        "android.permission.READ_CONTACTS" to "read_contacts", "android.permission.WRITE_CONTACTS" to "write_contacts", "android.permission.GET_ACCOUNTS" to "accounts",
        "android.permission.READ_CALL_LOG" to "call_log", "android.permission.WRITE_CALL_LOG" to "call_log", "android.permission.CALL_PHONE" to "call_phone",
        "android.permission.READ_PHONE_STATE" to "phone_state", "android.permission.READ_PHONE_NUMBERS" to "phone_state", "android.permission.SEND_SMS" to "sms",
        "android.permission.RECEIVE_SMS" to "sms", "android.permission.READ_SMS" to "sms", "android.permission.READ_CALENDAR" to "calendar",
        "android.permission.WRITE_CALENDAR" to "calendar", "android.permission.BODY_SENSORS" to "sensors", "android.permission.ACTIVITY_RECOGNITION" to "activity",
        "android.permission.POST_NOTIFICATIONS" to "notifications", "android.permission.BLUETOOTH_CONNECT" to "bluetooth", "android.permission.BLUETOOTH_SCAN" to "bluetooth",
        "android.permission.NEARBY_WIFI_DEVICES" to "nearby_wifi",
    )
    private val SPECIAL_PERMISSIONS = mapOf(
        "android.permission.MANAGE_EXTERNAL_STORAGE" to "all_files", "android.permission.REQUEST_INSTALL_PACKAGES" to "install_packages",
        "android.permission.SYSTEM_ALERT_WINDOW" to "overlay", "android.permission.WRITE_SETTINGS" to "write_settings", "android.permission.PACKAGE_USAGE_STATS" to "usage_stats",
        "android.permission.QUERY_ALL_PACKAGES" to "query_packages", "android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" to "battery_opt",
        "android.permission.SCHEDULE_EXACT_ALARM" to "exact_alarm", "android.permission.BIND_ACCESSIBILITY_SERVICE" to "accessibility",
        "android.permission.BIND_DEVICE_ADMIN" to "device_admin", "android.permission.BIND_VPN_SERVICE" to "vpn", "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" to "notification_listener",
    )
    private val NORMAL_DESCRIPTIONS = mapOf(
        "android.permission.INTERNET" to "internet", "android.permission.ACCESS_NETWORK_STATE" to "network_state", "android.permission.ACCESS_WIFI_STATE" to "wifi_state",
        "android.permission.FOREGROUND_SERVICE" to "foreground_service", "android.permission.WAKE_LOCK" to "wake_lock", "android.permission.RECEIVE_BOOT_COMPLETED" to "boot_completed",
        "android.permission.VIBRATE" to "vibrate", "android.permission.NFC" to "nfc", "android.permission.USE_BIOMETRIC" to "biometric",
    )

    fun classifyPermission(name: String): ApkPermissionInfo {
        val c = name.trim(); val s = c.substringAfterLast('.')
        return when {
            c in DANGEROUS_PERMISSIONS -> ApkPermissionInfo(c, s, ApkPermissionRisk.DANGEROUS, DANGEROUS_PERMISSIONS[c])
            c in SPECIAL_PERMISSIONS -> ApkPermissionInfo(c, s, ApkPermissionRisk.SPECIAL, SPECIAL_PERMISSIONS[c])
            c.startsWith("android.permission.") -> ApkPermissionInfo(c, s, ApkPermissionRisk.NORMAL, NORMAL_DESCRIPTIONS[c])
            else -> ApkPermissionInfo(c, s, ApkPermissionRisk.CUSTOM, null)
        }
    }

    fun matchNativeLibraryRule(fileName: String): Pair<String, String>? =
        KNOWN_LIB_RULES.firstOrNull { if (it.isPrefix) fileName.startsWith(it.match, true) else fileName.equals(it.match, true) }?.let { it.label to it.category }

    fun apiLevelToAndroidVersion(api: Int): String = when (api) {
        21 -> "Android 5.0"; 22 -> "Android 5.1"; 23 -> "Android 6.0"; 24 -> "Android 7.0"; 25 -> "Android 7.1"; 26 -> "Android 8.0"
        27 -> "Android 8.1"; 28 -> "Android 9"; 29 -> "Android 10"; 30 -> "Android 11"; 31 -> "Android 12"; 32 -> "Android 12L"
        33 -> "Android 13"; 34 -> "Android 14"; 35 -> "Android 15"; 36 -> "Android 16"; 37 -> "Android 17"
        else -> if (api > 37) "Android (API $api)" else "API $api"
    }

    fun formatApiLabel(api: Int): String = if (api <= 0) "-" else "API $api · ${apiLevelToAndroidVersion(api)}"

    fun inspectArchive(file: File, computeSha256: Boolean = true): ApkArchiveSnapshot {
        if (!file.isFile) return ApkArchiveSnapshot()
        val sha256 = if (computeSha256) computeFileSha256(file) else ""
        val blockSchemes = detectSigningBlockSchemes(file); val hasV4 = File("${file.absolutePath}.idsig").isFile
        var hasV1Sf = false; var hasV1Sig = false; var totalEntries = 0; var totalUncomp = 0L
        var dexC = 0L; var dexU = 0L; var natC = 0L; var natU = 0L; var resC = 0L; var resU = 0L
        var astC = 0L; var astU = 0L; var othC = 0L; var othU = 0L; var hasKt = false; var hasCompose = false
        val abis = linkedSetOf<String>(); val nativeLibs = mutableListOf<ApkNativeLibInfo>(); val dexFiles = mutableListOf<ApkArchiveEntryInfo>()
        val heap = PriorityQueue<ApkArchiveEntryInfo>(MAX_LARGEST_ENTRIES + 1, compareBy { it.compressedBytes })
        val libVersions = linkedMapOf<String, String>(); val packers = linkedMapOf<String, String>(); val techTags = linkedSetOf<String>()

        runCatching {
            ZipFile(file).use { zf ->
                val en = zf.entries()
                while (en.hasMoreElements()) {
                    val entry = en.nextElement(); if (entry.isDirectory) continue; totalEntries++
                    val path = entry.name.trimStart('/'); val leaf = path.substringAfterLast('/')
                    val comp = entry.compressedSize.coerceAtLeast(0L); val uncomp = entry.size.coerceAtLeast(0L); totalUncomp += uncomp
                    val info = ApkArchiveEntryInfo(path, comp, uncomp)
                    if (heap.size < MAX_LARGEST_ENTRIES) {
                        heap.offer(info)
                    } else if (comp > (heap.peek()?.compressedBytes ?: Long.MAX_VALUE)) {
                        heap.poll()
                        heap.offer(info)
                    }
                    when {
                        path.endsWith(".dex", true) && !path.contains('/') -> { dexC += comp; dexU += uncomp; dexFiles += info }
                        path.startsWith("lib/") && path.endsWith(".so", true) -> {
                            natC += comp; natU += uncomp
                            val abi = path.split('/').getOrNull(1).orEmpty(); if (abi.isNotEmpty()) abis += abi
                            val rule = KNOWN_LIB_RULES.firstOrNull { if (it.isPrefix) leaf.startsWith(it.match, true) else leaf.equals(it.match, true) }
                            rule?.techTag?.let(techTags::add); nativeLibs += ApkNativeLibInfo(abi, leaf, path, comp, uncomp, rule?.label, rule?.category)
                        }
                        path.startsWith("res/") || path.equals("resources.arsc", true) -> { resC += comp; resU += uncomp }
                        path.startsWith("assets/") -> { astC += comp; astU += uncomp }
                        else -> { othC += comp; othU += uncomp }
                    }
                    if (path.startsWith("META-INF/", true) && path.count { it == '/' } == 1) {
                        val u = leaf.uppercase(Locale.ROOT); if (u.endsWith(".SF")) hasV1Sf = true
                        if (u.endsWith(".RSA") || u.endsWith(".DSA") || u.endsWith(".EC")) hasV1Sig = true
                    }
                    if (path.startsWith("kotlin/") || path.endsWith(".kotlin_builtins") || path.endsWith(".kotlin_module")) hasKt = true
                    if (path.startsWith("assets/flutter_assets/")) techTags += "Flutter"
                    if (path.equals("assets/index.android.bundle", true)) techTags += "React Native"
                    if (path.startsWith("lib/") || path.startsWith("assets/")) for (r in PACKER_RULES) if (r.name !in packers && r.match(path, leaf)) packers[r.name] = path
                    if (path.startsWith("META-INF/") && path.endsWith(".version") && uncomp in 1L..256L) {
                        val ver = runCatching { zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readText().trim() } }.getOrNull()
                        if (!ver.isNullOrBlank() && ver.length <= 64 && !ver.contains('\n')) {
                            val art = leaf.removeSuffix(".version").replace('_', ':'); libVersions[art] = ver
                            if (art.contains("compose", true)) hasCompose = true; if (art.contains("media3", true)) techTags += "Media3"
                        }
                    }
                }
            }
        }
        if (hasKt) techTags += "Kotlin"; if (hasCompose) techTags += "Jetpack Compose"
        return ApkArchiveSnapshot(
            sha256, blockSchemes.copy(v1 = hasV1Sf && hasV1Sig, v4 = hasV4),
            ApkSizeBreakdown(file.length(), totalUncomp, totalEntries, dexC, dexU, dexFiles.size, natC, natU, nativeLibs.size, resC, resU, astC, astU, othC, othU),
            abis.sortedWith(compareBy<String> { ABI_ORDER.indexOf(it).let { i -> if (i >= 0) i else 99 } }.thenBy { it }),
            nativeLibs.sortedWith(compareBy<ApkNativeLibInfo> { ABI_ORDER.indexOf(it.abi).let { i -> if (i >= 0) i else 99 } }.thenBy { it.abi }.thenByDescending { it.uncompressedBytes }),
            dexFiles.sortedWith { a, b -> FileSorter.naturalCompare(a.path, b.path) },
            heap.sortedByDescending { it.compressedBytes },
            libVersions.entries.map { ApkLibraryVersionInfo(it.key, it.value) }.sortedBy { it.artifact.lowercase(Locale.ROOT) },
            packers.entries.map { ApkPackerMatch(it.key, it.value) }, techTags.toList(),
        )
    }

    /** Parses the binary APK Signing Block immediately before the ZIP Central Directory (v2/v3/v3.1). */
    fun detectSigningBlockSchemes(file: File): ApkSigningSchemeInfo = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val fileLen = raf.length(); if (fileLen < 22L) return ApkSigningSchemeInfo()
            val searchLen = minOf(fileLen, MAX_EOCD_SEARCH.toLong()).toInt(); val tail = ByteArray(searchLen)
            raf.seek(fileLen - searchLen); raf.readFully(tail)
            var eocdOff = -1
            for (i in searchLen - 22 downTo 0) {
                val sig = (tail[i].toInt() and 0xFF) or ((tail[i + 1].toInt() and 0xFF) shl 8) or ((tail[i + 2].toInt() and 0xFF) shl 16) or ((tail[i + 3].toInt() and 0xFF) shl 24)
                if (sig == EOCD_SIGNATURE && i + 22 + ((tail[i + 20].toInt() and 0xFF) or ((tail[i + 21].toInt() and 0xFF) shl 8)) == searchLen) { eocdOff = i; break }
            }
            if (eocdOff < 0) return ApkSigningSchemeInfo()
            val cdOff = ByteBuffer.wrap(tail, eocdOff, 22).slice().order(ByteOrder.LITTLE_ENDIAN).getInt(16).toLong() and 0xFFFFFFFFL
            if (cdOff < 32L || cdOff > fileLen) return ApkSigningSchemeInfo()
            val footer = ByteArray(24); raf.seek(cdOff - 24L); raf.readFully(footer)
            if ((0 until 16).any { footer[8 + it] != APK_SIG_BLOCK_MAGIC[it] }) return ApkSigningSchemeInfo()
            val blockSize = ByteBuffer.wrap(footer, 0, 8).order(ByteOrder.LITTLE_ENDIAN).long
            if (blockSize < 24L || blockSize > 32L * 1024L * 1024L) return ApkSigningSchemeInfo()
            val start = cdOff - (blockSize + 8L); if (start < 0L) return ApkSigningSchemeInfo()
            val hdr = ByteArray(8); raf.seek(start); raf.readFully(hdr)
            if (ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN).long != blockSize) return ApkSigningSchemeInfo()
            val pSize = (blockSize - 24L).toInt(); if (pSize <= 0) return ApkSigningSchemeInfo()
            val pBytes = ByteArray(pSize); raf.seek(start + 8L); raf.readFully(pBytes)
            val pairs = ByteBuffer.wrap(pBytes).order(ByteOrder.LITTLE_ENDIAN)
            var v2 = false; var v3 = false; var v31 = false
            while (pairs.remaining() >= 12) {
                val len = pairs.long; if (len < 4L || len > pairs.remaining().toLong()) break
                when (pairs.int) { APK_SIG_SCHEME_V2_ID -> v2 = true; APK_SIG_SCHEME_V3_ID -> v3 = true; APK_SIG_SCHEME_V31_ID -> v31 = true }
                pairs.position(pairs.position() + (len - 4L).toInt())
            }
            ApkSigningSchemeInfo(v2 = v2, v3 = v3, v31 = v31)
        }
    }.getOrDefault(ApkSigningSchemeInfo())

    fun computeFileSha256(file: File): String = runCatching {
        if (file.length() <= 16L * 1024L * 1024L) return@runCatching AtomicPersistence.sha256Hex(file.readBytes()).uppercase(Locale.ROOT)
        val md = MessageDigest.getInstance("SHA-256"); val buf = ByteArray(64 * 1024)
        file.inputStream().use { inp -> while (true) { val n = inp.read(buf); if (n <= 0) break; md.update(buf, 0, n) } }
        md.digest().joinToString("") { "%02X".format(it) }
    }.getOrDefault("")

    fun formatFingerprintColonHex(bytes: ByteArray): String = bytes.joinToString(":") { "%02X".format(it) }
}
