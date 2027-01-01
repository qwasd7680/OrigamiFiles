package com.origami.files.data.ipa

import com.origami.files.data.ApkCertificateInfo
import com.origami.files.data.catchingUnlessCancelled
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal data class IpaMetadata(
    val appName: String,
    val bundleId: String?,
    val version: String?,
    val minimumOs: String?,
    val signature: IpaSignature,
    val certificates: List<ApkCertificateInfo>,
    val profile: ProvisioningProfile,
)

private const val MAX_ENTRY_BYTES = 2 * 1024 * 1024
private val mainInfoPath = Regex("Payload/[^/]+\\.app/Info\\.plist")

// Only the top-level bundle describes the app. Plug-ins and Watch apps have their own plists.
private fun ZipFile.mainInfo(): ZipEntry {
    require(size() <= 100_000)
    return entries().asSequence().first { mainInfoPath.matches(it.name) }
}

private fun ZipFile.readSmallEntry(entry: ZipEntry): ByteArray {
    require(entry.size in 1L..MAX_ENTRY_BYTES.toLong())
    return DataInputStream(getInputStream(entry)).use { input ->
        ByteArray(entry.size.toInt()).also {
            input.readFully(it)
            require(input.read() == -1)
        }
    }
}

private fun ZipFile.readInfo(entry: ZipEntry): Map<String, Any?> {
    val bytes = readSmallEntry(entry)
    return if (bytes.size >= 8 && bytes.decodeToString(0, 8) == "bplist00") {
        readBinaryPlist(bytes)
    } else {
        readXmlPlist(bytes.decodeToString().removePrefix("\uFEFF"))
    }
}

private fun Map<String, Any?>.field(key: String): String? = when (val value = get(key)) {
    is String, is Number -> value.toString().trim().takeIf { it.isNotEmpty() && it.length <= 512 }
    else -> null
}

internal fun inspectIpa(file: File, ensureActive: () -> Unit = {}): IpaMetadata = ZipFile(file).use { zip ->
    val plist = zip.mainInfo()
    val base = plist.name.removeSuffix("Info.plist")
    val info = zip.readInfo(plist)
    val executable = info.field("CFBundleExecutable")
    val signing = catchingUnlessCancelled {
        require(executable != null && '/' !in executable && '\\' !in executable)
        val binary = requireNotNull(zip.getEntry(base + executable))
        zip.getInputStream(binary).use { inspectMachOSignature(it, binary.size, ensureActive) }
    }.getOrDefault(IpaSigningInfo(IpaSignature.UNKNOWN))
    ensureActive()
    val profile = zip.getEntry(base + "embedded.mobileprovision")?.let { entry ->
        catchingUnlessCancelled { readProfile(zip.readSmallEntry(entry)) }
            .getOrDefault(ProvisioningProfile.Unreadable)
    } ?: ProvisioningProfile.Missing

    val version = info.field("CFBundleShortVersionString")
    val build = info.field("CFBundleVersion")
    IpaMetadata(
        appName = info.field("CFBundleDisplayName") ?: info.field("CFBundleName")
            ?: base.removePrefix("Payload/").removeSuffix(".app/"),
        bundleId = info.field("CFBundleIdentifier"),
        version = if (version != null && build != null) "$version ($build)" else version ?: build,
        minimumOs = info.field("MinimumOSVersion"),
        signature = signing.status,
        certificates = signing.certificates,
        profile = profile,
    )
}

/** The thumbnail path never inflates the executable or reads the provisioning profile. */
internal fun readIpaIcon(file: File): ByteArray? = ZipFile(file).use { zip ->
    val plist = zip.mainInfo()
    val base = plist.name.removeSuffix("Info.plist")
    val info = zip.readInfo(plist)
    val names = buildSet {
        fun addIcons(fields: Map<*, *>) {
            (fields["CFBundleIconFiles"] as? List<*>)?.takeLast(16)?.asReversed()
                ?.filterIsInstance<String>()?.forEach { add(it) }
            (fields["CFBundleIconFile"] as? String)?.let { add(it) }
        }
        for (key in listOf("CFBundleIcons", "CFBundleIcons~ipad")) {
            val icons = info[key] as? Map<*, *> ?: continue
            addIcons(icons["CFBundlePrimaryIcon"] as? Map<*, *> ?: continue)
        }
        addIcons(info)
        addAll(listOf("AppIcon60x60", "AppIcon", "Icon-60", "Icon"))
    }
    val suffixes = listOf("@3x", "@2x", "", "@2x~ipad", "~ipad")
    for (name in names) {
        if (name.length !in 1..255 || '/' in name || '\\' in name) continue
        val stem = name.removeSuffix(".png")
        for (suffix in suffixes) {
            val entry = zip.getEntry("$base$stem$suffix.png") ?: continue
            if (entry.size in 1L..MAX_ENTRY_BYTES.toLong()) return zip.readSmallEntry(entry)
        }
    }
    listOf("iTunesArtwork@2x", "iTunesArtwork").firstNotNullOfOrNull { name ->
        zip.getEntry(name)?.takeIf { it.size in 1L..MAX_ENTRY_BYTES.toLong() }?.let(zip::readSmallEntry)
    }
}
