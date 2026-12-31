@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package com.origami.files.data.install

import com.origami.files.data.AtomicPersistence
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import kotlinx.serialization.Serializable
import kotlinx.serialization.protobuf.ProtoBuf
import org.json.JSONObject

/** Only the archive key is taken from the ZIP. The install location is always derived from the APK. */
@Serializable
data class ObbPart(
    val entry: String,
    val name: String,
    val size: Long,
    val crc: Long,
)

@Serializable
data class ObbRequest(
    val path: String,
    val packageName: String,
    val version: Long,
    val signer: String,
    val parts: List<ObbPart>,
    val method: String = InstallMethod.SYSTEM.name,
) {
    fun encode(): ByteArray = ProtoBuf.encodeToByteArray(serializer(), this).also {
        // Leave space for the WorkManager Data envelope.
        if (it.size > 9_000) throw SplitArchiveException(SplitIssue.TOO_LARGE)
    }

    companion object {
        fun decode(bytes: ByteArray) = ProtoBuf.decodeFromByteArray(serializer(), bytes)
    }
}

internal object ObbArchive {
    private const val MAX_PARTS = 16
    private const val MAX_TOTAL = 8L * 1024 * 1024 * 1024
    private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:[.][A-Za-z][A-Za-z0-9_]*)+")
    private val standard = Regex("(?:main|patch)[.][0-9]+[.](.+)[.]obb", RegexOption.IGNORE_CASE)

    fun plan(source: File, packageName: String): List<ObbPart> = ZipFile(source).use { zip ->
        val entries = zip.entries().asSequence().filter {
            !it.isDirectory && it.name.endsWith(".obb", true) && !it.name.startsWith("__MACOSX/")
        }.take(MAX_PARTS + 1).toList()
        if (entries.isEmpty() || entries.size > MAX_PARTS) invalid()
        val targets = manifestTargets(zip, packageName)
        val parts = entries.map { entry ->
            val path = entry.name
            val name = checkedName(path, packageName)
            val target = targets[path] ?: targets[name] ?: name
            ObbPart(path, target, entry.size, entry.crc)
        }
        if (entries.map { it.name }.distinct().size != entries.size ||
            targets.keys.any { key -> parts.none { it.entry == key || it.entry.substringAfterLast('/') == key } }
        ) invalid()
        validate(packageName, parts)
        parts
    }

    private fun manifestTargets(zip: ZipFile, packageName: String): Map<String, String> {
        val manifest = zip.getEntry("manifest.json") ?: return emptyMap()
        if (manifest.size !in 1..1024L * 1024) invalid()
        val bytes = ByteArrayOutputStream(manifest.size.toInt())
        SplitArchive.copyEntry(zip, manifest, bytes) {}
        val json = JSONObject(bytes.toString("UTF-8"))
        val declared = json.optString("package_name")
        if (declared.isNotBlank() && declared != packageName) invalid()
        val expansions = json.optJSONArray("expansions") ?: return emptyMap()
        val targets = mutableMapOf<String, String>()
        for (i in 0 until expansions.length()) {
            val item = expansions.getJSONObject(i)
            val file = item.optString("file")
            if (!file.endsWith(".obb", true)) continue
            val leaf = checkedName(file, packageName)
            val path = item.optString("install_path").trimEnd('/')
            val target = when {
                path.isEmpty() || path == "Android/obb/$packageName" -> leaf
                path.startsWith("Android/obb/$packageName/") -> checkedName(path, packageName)
                else -> invalid()
            }
            if (targets.put(file, target) != null) invalid()
        }
        return targets
    }

    private fun checkedName(path: String, packageName: String): String {
        if (path.toByteArray().size > 768 || path.any { it.isISOControl() || it == '\\' || it == ':' }) invalid()
        val pieces = path.split('/')
        if (pieces.any { it.isEmpty() || it == "." || it == ".." }) invalid()
        val obb = pieces.indexOfFirst { it.equals("obb", true) }
        if (obb >= 0 && pieces.size - obb > 2 &&
            (pieces.size - obb != 3 || pieces[obb + 1] != packageName)
        ) invalid()
        val name = pieces.last()
        if (name.startsWith('.') || name.toByteArray().size > 255 || !name.endsWith(".obb", true)) invalid()
        val owner = standard.matchEntire(name)?.groupValues?.get(1)
        if (owner != null && owner != packageName) invalid()
        return name
    }

    // Validate again in the privileged process. No arbitrary path should be writable through IPC.
    fun validate(packageName: String, parts: List<ObbPart>) {
        if (packageName.length > 255 || !packagePattern.matches(packageName) || parts.size !in 1..MAX_PARTS) invalid()
        val names = mutableSetOf<String>()
        var remaining = MAX_TOTAL
        for (part in parts) {
            if (checkedName(part.name, packageName) != part.name || !names.add(part.name.lowercase()) ||
                part.size !in 1..remaining || part.crc !in 0..0xffffffffL
            ) invalid()
            remaining -= part.size
        }
    }

    fun signer(signatures: List<ByteArray>): String {
        if (signatures.isEmpty()) invalid()
        return signatures.map { AtomicPersistence.sha256Hex(it) }.sorted().joinToString(",")
    }

    private fun invalid(): Nothing = throw SplitArchiveException(SplitIssue.OBB)
}
