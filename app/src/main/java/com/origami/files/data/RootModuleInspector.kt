package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

data class RootModuleInfo(
    val id: String,
    val name: String,
    val version: String,
    val versionCode: String,
    val author: String,
    val description: String,
    val updateJson: String?,
    val hasCustomizeSh: Boolean,
    val hasServiceSh: Boolean,
    val hasPostFsDataSh: Boolean,
    val hasActionSh: Boolean,
    val hasWebUi: Boolean,
    val hasSystemOverlay: Boolean,
) {
    val displayName: String get() = name.ifBlank { id }

    val componentsSummary: List<String>
        get() = buildList {
            if (hasSystemOverlay) add(AppStrings.get(R.string.mod_comp_system_overlay))
            if (hasCustomizeSh) add(AppStrings.get(R.string.mod_comp_customize_sh))
            if (hasPostFsDataSh) add(AppStrings.get(R.string.mod_comp_post_fs_data))
            if (hasServiceSh) add(AppStrings.get(R.string.mod_comp_service_sh))
            if (hasActionSh) add(AppStrings.get(R.string.mod_comp_action_sh))
            if (hasWebUi) add("WebUI")
        }
}

data class KnownRootManager(
    val packageName: String,
    val label: String,
    val keyword: String,
)

object RootModuleInspector {
    val KNOWN_MANAGERS = listOf(
        KnownRootManager("com.sukisu.ultra", "SukiSU", "sukisu"),
        KnownRootManager("com.sukisu.nova", "SukiSU", "sukisu"),
        KnownRootManager("me.weishu.kernelsu", "KernelSU", "kernelsu"),
        KnownRootManager("com.rifsxd.ksunext", "KernelSU Next", "ksunext"),
        KnownRootManager("me.bmax.apatch", "APatch", "apatch"),
        KnownRootManager("com.topjohnwu.magisk", "Magisk", "magisk"),
    )

    private const val MAX_PROP_BYTES = 64 * 1024
    private val MODULE_ID_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9._-]*$")
    private val OVERLAY_PREFIXES = listOf("system/", "vendor/", "product/", "system_ext/", "odm/")

    fun parseModuleProp(rawText: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val cleaned = rawText.removePrefix("\uFEFF")
        for (rawLine in cleaned.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith('#')) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            if (key.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    fun inspectZip(file: File): RootModuleInfo? {
        if (!file.isFile || !file.canRead()) return null
        return runCatching {
            ZipFile(file).use { zip ->
                var propText: String? = null
                var hasCustomizeSh = false
                var hasServiceSh = false
                var hasPostFsDataSh = false
                var hasActionSh = false
                var hasWebUi = false
                var hasSystemOverlay = false

                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val normalized = entry.name.replace('\\', '/').removePrefix("./")
                    if (entry.isDirectory) {
                        if (
                            OVERLAY_PREFIXES.any {
                                normalized.equals(it, ignoreCase = true) ||
                                    normalized.startsWith(it, ignoreCase = true)
                            }
                        ) {
                            hasSystemOverlay = true
                        }
                        continue
                    }
                    when {
                        normalized.equals("module.prop", ignoreCase = true) && propText == null -> {
                            propText = zip.getInputStream(entry).use { readBoundedUtf8(it, MAX_PROP_BYTES) }
                        }
                        normalized.equals("customize.sh", ignoreCase = true) -> hasCustomizeSh = true
                        normalized.equals("service.sh", ignoreCase = true) ||
                            normalized.equals("late_start.sh", ignoreCase = true) -> hasServiceSh = true
                        normalized.equals("post-fs-data.sh", ignoreCase = true) -> hasPostFsDataSh = true
                        normalized.equals("action.sh", ignoreCase = true) -> hasActionSh = true
                        normalized.equals("webroot/index.html", ignoreCase = true) -> hasWebUi = true
                        OVERLAY_PREFIXES.any { normalized.startsWith(it, ignoreCase = true) } -> hasSystemOverlay = true
                    }
                }

                val rawProp = propText ?: return@use null
                val props = parseModuleProp(rawProp)
                val id = props["id"]?.trim().orEmpty()
                if (id.isEmpty() || !MODULE_ID_REGEX.matches(id)) return@use null

                RootModuleInfo(
                    id = id,
                    name = props["name"].orEmpty().trim(),
                    version = props["version"].orEmpty().trim(),
                    versionCode = props["versionCode"].orEmpty().trim(),
                    author = props["author"].orEmpty().trim(),
                    description = props["description"].orEmpty().trim(),
                    updateJson = props["updateJson"]?.trim()?.takeIf { it.isNotEmpty() },
                    hasCustomizeSh = hasCustomizeSh,
                    hasServiceSh = hasServiceSh,
                    hasPostFsDataSh = hasPostFsDataSh,
                    hasActionSh = hasActionSh,
                    hasWebUi = hasWebUi,
                    hasSystemOverlay = hasSystemOverlay,
                )
            }
        }.getOrNull()
    }

    private fun readBoundedUtf8(input: InputStream, maxBytes: Int): String {
        val buf = ByteArray(maxBytes)
        var offset = 0
        while (offset < maxBytes) {
            val n = input.read(buf, offset, maxBytes - offset)
            if (n <= 0) break
            offset += n
        }
        return String(buf, 0, offset, Charsets.UTF_8)
    }
}
