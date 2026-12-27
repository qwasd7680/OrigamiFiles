package com.origami.files.data.apk

import com.reandroid.apk.ApkModule
import com.reandroid.apk.ResFile
import com.reandroid.arsc.chunk.TypeBlock
import com.reandroid.arsc.value.ResConfig
import com.reandroid.arsc.value.ValueType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipEntry

data class ApkConfigBucket(
    val code: String,
    val entryCount: Int,
)

data class ApkResourceProfile(
    val hasTableBlock: Boolean,
    val abis: List<String>,
    val languages: List<ApkConfigBucket>,
    val densities: List<ApkConfigBucket>,
    val totalResFiles: Int,
    val obfuscatedResCount: Int,
    val duplicateGroupCount: Int,
    val duplicateFileCount: Int,
    val duplicateReclaimableBytes: Long,
    val stringLocaleCount: Int,
    val defaultStringCount: Int,
)

data class ApkResShrinkOptions(
    val keepLanguages: Set<String>? = null,
    val keepDensities: Set<String>? = null,
    val signOptions: ApkSignOptions = ApkSignOptions(),
)

data class ApkResObfuscateOptions(
    val rootDir: String = "r",
    val keepTypes: Set<String> = DEFAULT_KEEP_TYPES,
    val keepNamePrefixes: List<String> = DEFAULT_KEEP_PREFIXES,
    val signOptions: ApkSignOptions = ApkSignOptions(),
) {
    companion object {
        val DEFAULT_KEEP_TYPES = setOf("mipmap", "raw", "font", "xml")
        val DEFAULT_KEEP_PREFIXES = listOf("ic_launcher", "abc_", "m3_", "material_", "notification_")
    }
}

/** ARSCLib-powered APK resource inspection, shrinking, de-obfuscation, obfuscation, and deduplication. */
object ApkResourceToolsEngine {
    private val DENSITY_ORDER = listOf("ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
    private val FILTERABLE_DENSITIES = DENSITY_ORDER.toSet()
    private val STANDARD_RES_PATH_REGEX = Regex("^res/[a-z][a-z0-9_-]*/[a-zA-Z0-9_.-]+$")

    suspend fun inspectResourceProfile(apkFile: File): Result<ApkResourceProfile> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.isFile) { "APK not found: ${apkFile.absolutePath}" }
            ApkModule.loadApkFile(apkFile).use { module ->
                module.setLoadDefaultFramework(false)
                val abis = module.zipEntryMap.listInputSources()
                    .mapNotNull {
                        it.alias.takeIf { p -> p.startsWith("lib/") }
                            ?.split('/')
                            ?.getOrNull(1)
                            ?.takeIf(String::isNotBlank)
                    }
                    .distinct()
                    .sorted()
                if (!module.hasTableBlock()) {
                    return@runCatching ApkResourceProfile(
                        hasTableBlock = false,
                        abis = abis,
                        languages = emptyList(),
                        densities = emptyList(),
                        totalResFiles = 0,
                        obfuscatedResCount = 0,
                        duplicateGroupCount = 0,
                        duplicateFileCount = 0,
                        duplicateReclaimableBytes = 0L,
                        stringLocaleCount = 0,
                        defaultStringCount = 0,
                    )
                }
                val langs = linkedMapOf<String, Int>()
                val dens = linkedMapOf<String, Int>()
                val strLocales = linkedSetOf<String>()
                var defaultStrs = 0
                val pkgIt = module.tableBlock.packages
                while (pkgIt.hasNext()) {
                    for (pair in pkgIt.next().listSpecTypePairs()) {
                        val isStr = pair.typeName == "string"
                        val tbIt = pair.iteratorNonEmpty()
                        while (tbIt.hasNext()) {
                            val tb = tbIt.next()
                            val count = tb.realSize()
                            if (count <= 0) continue
                            val cfg = tb.resConfig
                            extractLocaleKey(cfg)?.let { langs[it] = (langs[it] ?: 0) + count }
                            extractFilterableDensityKey(cfg)?.let { dens[it] = (dens[it] ?: 0) + count }
                            if (isStr) {
                                val q = cfg.qualifiers.orEmpty().removePrefix("-")
                                strLocales += q
                                if (q.isEmpty()) defaultStrs += count
                            }
                        }
                    }
                }
                val resFiles = module.listResFiles()
                val dups = findDuplicateResGroups(resFiles)
                val sortedLangs = langs.entries
                    .sortedByDescending { it.value }
                    .map { ApkConfigBucket(code = it.key, entryCount = it.value) }
                val sortedDens = dens.entries
                    .sortedBy { DENSITY_ORDER.indexOf(it.key).let { i -> if (i < 0) 99 else i } }
                    .map { ApkConfigBucket(code = it.key, entryCount = it.value) }
                ApkResourceProfile(
                    hasTableBlock = true,
                    abis = abis,
                    languages = sortedLangs,
                    densities = sortedDens,
                    totalResFiles = resFiles.size,
                    obfuscatedResCount = resFiles.count { isLikelyObfuscatedResPath(it.filePath) },
                    duplicateGroupCount = dups.size,
                    duplicateFileCount = dups.sumOf { it.files.size - 1 },
                    duplicateReclaimableBytes = dups.sumOf { it.byteSize * (it.files.size - 1) },
                    stringLocaleCount = strLocales.size,
                    defaultStringCount = defaultStrs,
                )
            }
        }
    }

    /** Removes unselected language/density configs from `resources.arsc` and deletes orphaned `res/` files. */
    suspend fun shrinkResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkResShrinkOptions,
    ): Result<ApkToolOutcome> = ApkSigningAndOptimizeEngine.runToOutputApk(
        inputApk = inputApk,
        outputApk = outputApk,
        suffix = "shrink",
        pageAlignmentBytes = options.signOptions.pageAlignmentBytes,
        signingKey = signingKey,
        signOptions = options.signOptions,
    ) { module ->
        require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
        val table = module.tableBlock
        val candidates = hashSetOf<String>()
        var removedConfigs = 0
        val pkgIt = table.packages
        while (pkgIt.hasNext()) {
            for (pair in pkgIt.next().listSpecTypePairs()) {
                val toClear = mutableListOf<TypeBlock>()
                val tbIt = pair.iteratorNonEmpty()
                while (tbIt.hasNext()) {
                    val tb = tbIt.next()
                    val cfg = tb.resConfig
                    if (cfg.isDefault) continue
                    val dropL = options.keepLanguages != null &&
                        extractLocaleKey(cfg)?.let { it !in options.keepLanguages } == true
                    val dropD = options.keepDensities != null &&
                        extractFilterableDensityKey(cfg)?.let { it !in options.keepDensities } == true
                    if (dropL || dropD) toClear += tb
                }
                for (tb in toClear) {
                    val eit = tb.iterator()
                    while (eit.hasNext()) {
                        val e = eit.next()
                        if (!e.isNull && e.isScalar && e.valueType == ValueType.STRING) {
                            e.valueAsString
                                ?.takeIf { it.isNotBlank() && module.zipEntryMap.contains(it) }
                                ?.let(candidates::add)
                        }
                    }
                    tb.clear()
                    removedConfigs++
                }
                if (toClear.isNotEmpty()) pair.removeEmptyTypeBlocks()
            }
        }
        val surviving = hashSetOf<String>()
        val allVals = table.allValues()
        while (allVals.hasNext()) {
            val v = allVals.next()
            if (v.valueType == ValueType.STRING) {
                v.valueAsString?.takeIf { it in candidates }?.let(surviving::add)
            }
        }
        val removedFiles = candidates.count { it !in surviving && module.zipEntryMap.remove(it) != null }
        table.refreshFull()
        module.zipEntryMap.refresh()
        ApkTransformPipeline.TransformStats(primaryCount = removedConfigs, secondaryCount = removedFiles)
    }

    /** Restores obfuscated resource paths to canonical `res/<type>-<qualifiers>/<name><ext>` paths. */
    suspend fun deobfuscateResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = ApkSigningAndOptimizeEngine.runToOutputApk(
        inputApk = inputApk,
        outputApk = outputApk,
        suffix = "deobf",
        pageAlignmentBytes = signOptions.pageAlignmentBytes,
        signingKey = signingKey,
        signOptions = signOptions,
    ) { module ->
        require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
        val used = module.zipEntryMap.listInputSources().mapTo(hashSetOf()) { it.alias }
        var renamed = 0
        for (rf in module.listResFiles()) {
            val old = rf.filePath
            val ext = extractNormalizedExtension(old)
            val entry = rf.pickOne()
            val dir = entry?.typeBlock?.buildUniqueDirectoryName()?.takeIf(String::isNotBlank) ?: "raw"
            val idHex = Integer.toHexString(entry?.resourceId ?: renamed)
            val name = entry?.name?.takeIf(::isSafeResEntryName) ?: "res_$idHex"
            var target = "res/$dir/$name$ext"
            if (target != old && target in used) {
                target = "res/$dir/${name}_$idHex$ext"
                var seq = 2
                while (target in used) {
                    target = "res/$dir/${name}_${idHex}_${seq++}$ext"
                }
            }
            used += target
            if (target != old) {
                rf.setFilePath(target)
                renamed++
            }
        }
        module.tableBlock.refreshFull()
        module.zipEntryMap.refresh()
        ApkTransformPipeline.TransformStats(primaryCount = renamed)
    }

    /** Shortens `res/` paths into compact `r/<dir>/<short><ext>` entries while preserving whitelisted entries. */
    suspend fun obfuscateResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkResObfuscateOptions = ApkResObfuscateOptions(),
    ): Result<ApkToolOutcome> = ApkSigningAndOptimizeEngine.runToOutputApk(
        inputApk = inputApk,
        outputApk = outputApk,
        suffix = "obf",
        pageAlignmentBytes = options.signOptions.pageAlignmentBytes,
        signingKey = signingKey,
        signOptions = options.signOptions,
    ) { module ->
        require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
        val root = options.rootDir.trim('/').ifBlank { "r" }
        val resFiles = module.listResFiles()
        val used = module.zipEntryMap.listInputSources().mapTo(hashSetOf()) { it.alias }
        val toObf = ArrayList<ResFile>(resFiles.size)
        var skipped = 0
        for (rf in resFiles) {
            val keep = rf.entryList.any { e ->
                e.typeName?.lowercase(Locale.ROOT) in options.keepTypes ||
                    options.keepNamePrefixes.any { p -> p.isNotBlank() && e.name.orEmpty().startsWith(p, true) }
            }
            if (keep) {
                used += rf.filePath
                skipped++
            } else {
                toObf += rf
            }
        }
        val dirs = linkedMapOf<String, String>()
        val counters = linkedMapOf<String, Int>()
        var obf = 0
        for (rf in toObf) {
            val old = rf.filePath
            val entry = rf.pickOne()
            val ext = extractNormalizedExtension(old)
            val key = entry?.typeBlock?.buildUniqueDirectoryName()
                ?: entry?.typeName?.lowercase(Locale.ROOT)?.ifBlank { "d" }
                ?: "d"
            val shortDir = dirs.getOrPut(key) { encodeShortAlpha(dirs.size) }
            var candidate: String
            do {
                val idx = counters[shortDir] ?: 0
                counters[shortDir] = idx + 1
                candidate = "$root/$shortDir/${encodeShortAlpha(idx)}$ext"
            } while (candidate != old && candidate in used)
            used += candidate
            if (candidate != old) {
                rf.setFilePath(candidate)
                obf++
            }
        }
        module.tableBlock.refreshFull()
        module.zipEntryMap.refresh()
        ApkTransformPipeline.TransformStats(primaryCount = obf, secondaryCount = skipped)
    }

    /** Merges byte-identical resource files in `resources.arsc` and removes duplicate ZIP entries. */
    suspend fun deduplicateResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = ApkSigningAndOptimizeEngine.runToOutputApk(
        inputApk = inputApk,
        outputApk = outputApk,
        suffix = "dedup",
        pageAlignmentBytes = signOptions.pageAlignmentBytes,
        signingKey = signingKey,
        signOptions = signOptions,
    ) { module ->
        require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
        var mergedFiles = 0
        var mergedGroups = 0
        for (dupGroup in findDuplicateResGroups(module.listResFiles())) {
            val group = dupGroup.files.sortedBy { it.inputSource.method != ZipEntry.STORED }
            val canon = group.first().filePath
            var changed = false
            for (i in 1 until group.size) {
                val dup = group[i]
                if (dup.filePath == canon) continue
                dup.entryList.forEach { it.setValueAsString(canon) }
                module.zipEntryMap.remove(dup.filePath)
                mergedFiles++
                changed = true
            }
            if (changed) mergedGroups++
        }
        module.tableBlock.refreshFull()
        module.zipEntryMap.refresh()
        ApkTransformPipeline.TransformStats(primaryCount = mergedFiles, secondaryCount = mergedGroups)
    }

    internal fun extractLocaleKey(cfg: ResConfig): String? {
        cfg.locale?.trim()?.removePrefix("-")?.takeIf(String::isNotBlank)?.let { return it }
        val lang = cfg.language?.trim()?.takeIf(String::isNotBlank) ?: return null
        return cfg.region?.trim()?.takeIf(String::isNotBlank)?.let { "$lang-r$it" } ?: lang
    }

    internal fun extractFilterableDensityKey(cfg: ResConfig): String? =
        cfg.density?.toString()?.trim()?.lowercase(Locale.ROOT)?.takeIf { it in FILTERABLE_DENSITIES }

    internal fun extractNormalizedExtension(path: String): String = path.substringAfterLast('/').let { f ->
        if (f.endsWith(".9.png", true)) {
            ".9.png"
        } else {
            f.lastIndexOf('.').let { if (it in 1 until f.lastIndex) f.substring(it) else "" }
        }
    }

    internal fun isLikelyObfuscatedResPath(path: String): Boolean =
        !path.startsWith("res/") ||
            !STANDARD_RES_PATH_REGEX.matches(path) ||
            path.substringAfterLast('/').substringBefore('.').length <= 2

    internal fun isSafeResEntryName(name: String): Boolean =
        name.isNotBlank() &&
            name.length <= 100 &&
            !name.startsWith('.') &&
            !name.contains("..") &&
            name.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' }

    internal fun encodeShortAlpha(index: Int): String = buildString {
        var n = index
        do {
            append(('a'.code + (n % 26)).toChar())
            n = (n / 26) - 1
        } while (n >= 0)
    }.reversed()

    private data class DuplicateResGroup(
        val byteSize: Long,
        val files: List<ResFile>,
    )

    /** Two-phase streaming duplicate finder: bucket by `(ext, len, crc32)`, then verify via streaming SHA-256. */
    private fun findDuplicateResGroups(resFiles: List<ResFile>): List<DuplicateResGroup> {
        if (resFiles.size < 2) return emptyList()
        data class QuickKey(
            val ext: String,
            val length: Long,
            val crc: Long,
        )
        val quick = linkedMapOf<QuickKey, MutableList<ResFile>>()
        val fallback = linkedMapOf<String, MutableList<ResFile>>()
        for (rf in resFiles) {
            val ext = extractNormalizedExtension(rf.filePath)
            val meta = runCatching { rf.inputSource.let { it.length to it.crc } }.getOrNull()
            if (meta != null && meta.first >= 0L) {
                val key = QuickKey(ext = ext, length = meta.first, crc = meta.second)
                quick.getOrPut(key) { mutableListOf() }.add(rf)
            } else {
                fallback.getOrPut(ext) { mutableListOf() }.add(rf)
            }
        }
        val candidates = buildList {
            quick.forEach { (k, v) -> if (v.size > 1) add(k.ext to v) }
            fallback.forEach { (k, v) -> if (v.size > 1) add(k to v) }
        }
        if (candidates.isEmpty()) return emptyList()
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16 * 1024)
        val out = mutableListOf<DuplicateResGroup>()
        for ((ext, bucket) in candidates) {
            val exact = linkedMapOf<String, Pair<Long, MutableList<ResFile>>>()
            for (rf in bucket) {
                val (size, hex) = runCatching { streamSha256AndSize(rf, md, buf) }.getOrNull() ?: continue
                exact.getOrPut("$size|$ext|$hex") { size to mutableListOf() }.second.add(rf)
            }
            exact.values.forEach { (size, group) ->
                if (group.size > 1) out += DuplicateResGroup(byteSize = size, files = group)
            }
        }
        return out
    }

    private fun streamSha256AndSize(rf: ResFile, md: MessageDigest, buffer: ByteArray): Pair<Long, String> {
        md.reset()
        var total = 0L
        rf.inputSource.openStream().use { input ->
            while (true) {
                val n = input.read(buffer)
                if (n <= 0) break
                md.update(buffer, 0, n)
                total += n
            }
        }
        return total to md.digest().joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xFF) }
    }
}
