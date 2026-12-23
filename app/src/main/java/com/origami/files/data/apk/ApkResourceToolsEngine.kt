package com.origami.files.data.apk

import com.reandroid.apk.ApkModule
import com.reandroid.apk.ResFile
import com.reandroid.arsc.value.ResConfig
import com.reandroid.arsc.value.ValueType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale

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
    val keepLanguages: Set<String>? = null, // null = keep all languages
    val keepDensities: Set<String>? = null, // null = keep all densities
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

/**
 * ARSCLib-powered APK resource engineering tools:
 * - Resource profile inspection (languages, densities, ABIs, obfuscated paths, duplicates)
 * - RES Resource Shrinking (strip unselected languages & densities + orphan files)
 * - RES De-obfuscation (restore canonical `res/<type>/<name>.<ext>` paths from `resources.arsc`)
 * - RES Obfuscation (shorten `res/` paths to compact `r/<dir>/<short>.<ext>` with whitelist protection)
 * - Data Deduplication Optimization (merge byte-identical resource files in ARSC + ZIP)
 */
object ApkResourceToolsEngine {

    private val FILTERABLE_DENSITIES = setOf(
        "ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi",
    )

    private val STANDARD_RES_PATH_REGEX = Regex("^res/[a-z][a-z0-9_-]*/[a-zA-Z0-9_.-]+$")

    suspend fun inspectResourceProfile(apkFile: File): Result<ApkResourceProfile> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.isFile) { "APK not found: ${apkFile.absolutePath}" }
            ApkModule.loadApkFile(apkFile).use { module ->
                module.setLoadDefaultFramework(false)
                val abis = module.zipEntryMap.listInputSources()
                    .mapNotNull { src ->
                        val p = src.alias
                        if (p.startsWith("lib/")) p.split('/').getOrNull(1)?.takeIf { it.isNotBlank() }
                        else null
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

                val table = module.tableBlock
                val langCounts = linkedMapOf<String, Int>()
                val densityCounts = linkedMapOf<String, Int>()
                val stringLocales = linkedSetOf<String>()
                var defaultStringCount = 0

                val pkgIt = table.packages
                while (pkgIt.hasNext()) {
                    val pkg = pkgIt.next()
                    for (pair in pkg.listSpecTypePairs()) {
                        val isStringType = pair.typeName == "string"
                        val tbIt = pair.iteratorNonEmpty()
                        while (tbIt.hasNext()) {
                            val tb = tbIt.next()
                            val count = tb.realSize()
                            if (count <= 0) continue
                            val cfg = tb.resConfig
                            val locale = extractLocaleKey(cfg)
                            if (locale != null) {
                                langCounts[locale] = (langCounts[locale] ?: 0) + count
                            }
                            val density = extractFilterableDensityKey(cfg)
                            if (density != null) {
                                densityCounts[density] = (densityCounts[density] ?: 0) + count
                            }
                            if (isStringType) {
                                val qual = cfg.qualifiers.orEmpty().removePrefix("-")
                                stringLocales += qual
                                if (qual.isEmpty()) defaultStringCount += count
                            }
                        }
                    }
                }

                val resFiles = module.listResFiles()
                var obfuscatedCount = 0
                for (rf in resFiles) {
                    if (isLikelyObfuscatedResPath(rf.filePath)) obfuscatedCount++
                }
                val dupGroupsList = findDuplicateResGroups(resFiles)
                var dupGroups = 0
                var dupFiles = 0
                var reclaimBytes = 0L
                for (grp in dupGroupsList) {
                    dupGroups++
                    dupFiles += grp.files.size - 1
                    reclaimBytes += grp.byteSize * (grp.files.size - 1)
                }

                val densityOrder = listOf("ldpi", "mdpi", "tvdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")
                ApkResourceProfile(
                    hasTableBlock = true,
                    abis = abis,
                    languages = langCounts.entries
                        .sortedByDescending { it.value }
                        .map { ApkConfigBucket(it.key, it.value) },
                    densities = densityCounts.entries
                        .sortedBy { densityOrder.indexOf(it.key).let { idx -> if (idx < 0) 99 else idx } }
                        .map { ApkConfigBucket(it.key, it.value) },
                    totalResFiles = resFiles.size,
                    obfuscatedResCount = obfuscatedCount,
                    duplicateGroupCount = dupGroups,
                    duplicateFileCount = dupFiles,
                    duplicateReclaimableBytes = reclaimBytes,
                    stringLocaleCount = stringLocales.size,
                    defaultStringCount = defaultStringCount,
                )
            }
        }
    }

    /**
     * Removes unselected language and/or density resource configs from `resources.arsc`
     * and deletes any orphaned `res/` files no longer referenced by remaining entries.
     */
    suspend fun shrinkResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkResShrinkOptions,
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found" }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_shrink_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_shrinksign_", ".tmp", outputApk.parentFile)
            var removedConfigs = 0
            var removedFiles = 0

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
                    val table = module.tableBlock

                    val candidatePaths = hashSetOf<String>()
                    val pkgIt = table.packages
                    while (pkgIt.hasNext()) {
                        val pkg = pkgIt.next()
                        for (pair in pkg.listSpecTypePairs()) {
                            val blocksToClear = mutableListOf<com.reandroid.arsc.chunk.TypeBlock>()
                            val tbIt = pair.iteratorNonEmpty()
                            while (tbIt.hasNext()) {
                                val tb = tbIt.next()
                                val cfg = tb.resConfig
                                if (cfg.isDefault) continue
                                val shouldRemoveByLang = options.keepLanguages != null &&
                                    extractLocaleKey(cfg)?.let { it !in options.keepLanguages } == true
                                val shouldRemoveByDensity = options.keepDensities != null &&
                                    extractFilterableDensityKey(cfg)?.let { it !in options.keepDensities } == true
                                if (shouldRemoveByLang || shouldRemoveByDensity) {
                                    blocksToClear += tb
                                }
                            }
                            for (tb in blocksToClear) {
                                val entryIt = tb.iterator()
                                while (entryIt.hasNext()) {
                                    val entry = entryIt.next()
                                    if (!entry.isNull && entry.isScalar && entry.valueType == ValueType.STRING) {
                                        val s = entry.valueAsString
                                        if (!s.isNullOrBlank() && module.zipEntryMap.contains(s)) {
                                            candidatePaths += s
                                        }
                                    }
                                }
                                tb.clear()
                                removedConfigs++
                            }
                            if (blocksToClear.isNotEmpty()) {
                                pair.removeEmptyTypeBlocks()
                            }
                        }
                    }

                    // Collect all paths still referenced by surviving entries
                    val survivingPaths = hashSetOf<String>()
                    val allVals = table.allValues()
                    while (allVals.hasNext()) {
                        val v = allVals.next()
                        if (v.valueType == ValueType.STRING) {
                            val s = v.valueAsString
                            if (!s.isNullOrBlank() && s in candidatePaths) {
                                survivingPaths += s
                            }
                        }
                    }

                    for (orphan in candidatePaths) {
                        if (orphan !in survivingPaths) {
                            if (module.zipEntryMap.remove(orphan) != null) {
                                removedFiles++
                            }
                        }
                    }

                    table.refreshFull()
                    module.zipEntryMap.refresh()
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, options.signOptions.pageAlignmentBytes)
                }

                val minSdk = ApkSigningAndOptimizeEngine.detectMinSdkSafe(workTemp)
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, options.signOptions, minSdk)
                ApkSigningAndOptimizeEngine.atomicMove(signedTemp, outputApk)

                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = removedConfigs,
                    secondaryCount = removedFiles,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    /**
     * Restores obfuscated resource paths (e.g. `r/a/a.png`) to canonical Android paths
     * (`res/<type>-<qualifiers>/<entryName><ext>`) using `resources.arsc` metadata.
     */
    suspend fun deobfuscateResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found" }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_deobf_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_deobfsign_", ".tmp", outputApk.parentFile)
            var renamedCount = 0

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    require(module.hasTableBlock()) { "APK does not contain resources.arsc" }

                    val resFiles = module.listResFiles()
                    val resFilePaths = resFiles.mapTo(hashSetOf()) { it.filePath }
                    val usedPaths = module.zipEntryMap.listInputSources()
                        .map { it.alias }
                        .filterTo(hashSetOf()) { it !in resFilePaths }

                    for (rf in resFiles) {
                        val oldPath = rf.filePath
                        val ext = extractNormalizedExtension(oldPath)
                        val entry = rf.pickOne()
                        val typeDir = entry?.typeBlock?.buildUniqueDirectoryName()
                            ?.takeIf { it.isNotBlank() }
                            ?: "raw"
                        val rawName = entry?.name
                            ?.takeIf { isSafeResEntryName(it) }
                            ?: "res_${Integer.toHexString(entry?.resourceId ?: renamedCount)}"

                        var target = "res/$typeDir/$rawName$ext"
                        if (target in usedPaths) {
                            val idHex = Integer.toHexString(entry?.resourceId ?: renamedCount)
                            target = "res/$typeDir/${rawName}_$idHex$ext"
                            var seq = 2
                            while (target in usedPaths) {
                                target = "res/$typeDir/${rawName}_${idHex}_$seq$ext"
                                seq++
                            }
                        }
                        usedPaths += target
                        if (target != oldPath) {
                            rf.setFilePath(target)
                            renamedCount++
                        }
                    }

                    module.tableBlock.refreshFull()
                    module.zipEntryMap.refresh()
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, signOptions.pageAlignmentBytes)
                }

                val minSdk = ApkSigningAndOptimizeEngine.detectMinSdkSafe(workTemp)
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, signOptions, minSdk)
                ApkSigningAndOptimizeEngine.atomicMove(signedTemp, outputApk)

                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = renamedCount,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    /**
     * Shortens `res/` resource paths into compact `r/<dir>/<short><ext>` entries while
     * preserving whitelisted resource types (`mipmap`, `raw`, `font`, `xml`) and name prefixes
     * (such as launcher icons or `getIdentifier`-sensitive resources).
     */
    suspend fun obfuscateResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkResObfuscateOptions = ApkResObfuscateOptions(),
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found" }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_obf_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_obfsign_", ".tmp", outputApk.parentFile)
            var obfuscatedCount = 0
            var skippedCount = 0

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    require(module.hasTableBlock()) { "APK does not contain resources.arsc" }

                    val root = options.rootDir.trim('/').ifBlank { "r" }
                    val resFiles = module.listResFiles()
                    val resFilePaths = resFiles.mapTo(hashSetOf()) { it.filePath }
                    val usedPaths = module.zipEntryMap.listInputSources()
                        .map { it.alias }
                        .filterTo(hashSetOf()) { it !in resFilePaths }

                    // Pre-reserve every whitelisted path BEFORE generating short paths so an
                    // already-obfuscated kept entry can never collide with a newly generated path.
                    val toObfuscate = ArrayList<ResFile>(resFiles.size)
                    for (rf in resFiles) {
                        val entry = rf.pickOne()
                        val typeName = entry?.typeName?.lowercase(Locale.ROOT).orEmpty()
                        val entryName = entry?.name.orEmpty()
                        val keepUnchanged = typeName in options.keepTypes ||
                            options.keepNamePrefixes.any { prefix ->
                                prefix.isNotBlank() && entryName.startsWith(prefix, ignoreCase = true)
                            }
                        if (keepUnchanged) {
                            usedPaths += rf.filePath
                            skippedCount++
                        } else {
                            toObfuscate += rf
                        }
                    }

                    val dirCodeByType = linkedMapOf<String, String>()
                    val fileCounterByDir = linkedMapOf<String, Int>()

                    for (rf in toObfuscate) {
                        val oldPath = rf.filePath
                        val entry = rf.pickOne()
                        val typeName = entry?.typeName?.lowercase(Locale.ROOT).orEmpty()

                        val ext = extractNormalizedExtension(oldPath)
                        val typeKey = entry?.typeBlock?.buildUniqueDirectoryName() ?: typeName.ifBlank { "d" }
                        val shortDir = dirCodeByType.getOrPut(typeKey) { encodeShortAlpha(dirCodeByType.size) }

                        var candidate: String
                        do {
                            val idx = fileCounterByDir[shortDir] ?: 0
                            fileCounterByDir[shortDir] = idx + 1
                            candidate = "$root/$shortDir/${encodeShortAlpha(idx)}$ext"
                        } while (candidate in usedPaths)

                        usedPaths += candidate
                        if (candidate != oldPath) {
                            rf.setFilePath(candidate)
                            obfuscatedCount++
                        }
                    }

                    module.tableBlock.refreshFull()
                    module.zipEntryMap.refresh()
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, options.signOptions.pageAlignmentBytes)
                }

                val minSdk = ApkSigningAndOptimizeEngine.detectMinSdkSafe(workTemp)
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, options.signOptions, minSdk)
                ApkSigningAndOptimizeEngine.atomicMove(signedTemp, outputApk)

                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = obfuscatedCount,
                    secondaryCount = skippedCount,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    /**
     * Finds byte-identical resource files (matching exact length, SHA-256, and file extension),
     * remaps duplicate `resources.arsc` entries to a single canonical path, and removes duplicate ZIP entries.
     */
    suspend fun deduplicateResources(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found" }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_dedup_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_dedupsign_", ".tmp", outputApk.parentFile)
            var mergedFiles = 0
            var mergedGroups = 0

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    require(module.hasTableBlock()) { "APK does not contain resources.arsc" }

                    val resFiles = module.listResFiles()
                    val duplicateGroups = findDuplicateResGroups(resFiles)

                    for (dupGroup in duplicateGroups) {
                        val group = dupGroup.files
                        val canonical = group.first()
                        val canonicalPath = canonical.filePath
                        var groupHadMerge = false
                        for (i in 1 until group.size) {
                            val dup = group[i]
                            if (dup.filePath == canonicalPath) continue
                            for (entry in dup.entryList) {
                                entry.setValueAsString(canonicalPath)
                            }
                            module.zipEntryMap.remove(dup.filePath)
                            mergedFiles++
                            groupHadMerge = true
                        }
                        if (groupHadMerge) mergedGroups++
                    }

                    module.tableBlock.refreshFull()
                    module.zipEntryMap.refresh()
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, signOptions.pageAlignmentBytes)
                }

                val minSdk = ApkSigningAndOptimizeEngine.detectMinSdkSafe(workTemp)
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, signOptions, minSdk)
                ApkSigningAndOptimizeEngine.atomicMove(signedTemp, outputApk)

                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = mergedFiles,
                    secondaryCount = mergedGroups,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    internal fun extractLocaleKey(cfg: ResConfig): String? {
        val loc = cfg.locale?.trim()?.removePrefix("-")
        if (!loc.isNullOrBlank()) return loc
        val lang = cfg.language?.trim()
        if (lang.isNullOrBlank()) return null
        val region = cfg.region?.trim()
        return if (!region.isNullOrBlank()) "$lang-r$region" else lang
    }

    internal fun extractFilterableDensityKey(cfg: ResConfig): String? {
        val name = cfg.density?.toString()?.trim()?.lowercase(Locale.ROOT) ?: return null
        return name.takeIf { it in FILTERABLE_DENSITIES }
    }

    internal fun extractNormalizedExtension(path: String): String {
        val fileName = path.substringAfterLast('/')
        if (fileName.endsWith(".9.png", ignoreCase = true)) return ".9.png"
        val dot = fileName.lastIndexOf('.')
        return if (dot > 0 && dot < fileName.lastIndex) fileName.substring(dot) else ""
    }

    internal fun isLikelyObfuscatedResPath(path: String): Boolean {
        if (!path.startsWith("res/")) return true
        if (!STANDARD_RES_PATH_REGEX.matches(path)) return true
        val fileName = path.substringAfterLast('/').substringBefore('.')
        return fileName.length <= 2
    }

    internal fun isSafeResEntryName(name: String): Boolean {
        if (name.isBlank() || name.length > 100) return false
        return name.all { it.isLetterOrDigit() || it == '_' || it == '.' || it == '-' } &&
            !name.startsWith('.') && !name.contains("..")
    }

    internal fun encodeShortAlpha(index: Int): String {
        val alphabet = "abcdefghijklmnopqrstuvwxyz"
        var n = index
        val sb = StringBuilder()
        do {
            sb.append(alphabet[n % 26])
            n = (n / 26) - 1
        } while (n >= 0)
        return sb.reverse().toString()
    }

    private data class DuplicateResGroup(
        val byteSize: Long,
        val files: List<ResFile>,
    )

    /**
     * Two-phase streaming duplicate finder:
     * 1. Buckets `res/` files by `(extension, uncompressedLength, crc32)` straight from ZIP
     *    central-directory metadata (O(1), zero decompression).
     * 2. Verifies only candidate multi-file buckets via streaming SHA-256 with a reusable 16 KB
     *    buffer, avoiding multi-hundred-MB `readBytes()` heap allocations on large APKs.
     */
    private fun findDuplicateResGroups(resFiles: List<ResFile>): List<DuplicateResGroup> {
        if (resFiles.size < 2) return emptyList()
        data class QuickKey(val ext: String, val length: Long, val crc: Long)
        val quickBuckets = linkedMapOf<QuickKey, MutableList<ResFile>>()
        val fallbackByExt = linkedMapOf<String, MutableList<ResFile>>()

        for (rf in resFiles) {
            val ext = extractNormalizedExtension(rf.filePath)
            val meta = runCatching {
                val src = rf.inputSource
                src.length to src.crc
            }.getOrNull()
            if (meta != null && meta.first >= 0L) {
                quickBuckets.getOrPut(QuickKey(ext, meta.first, meta.second)) { mutableListOf() }.add(rf)
            } else {
                fallbackByExt.getOrPut(ext) { mutableListOf() }.add(rf)
            }
        }

        val candidateBuckets = buildList {
            for ((key, list) in quickBuckets) {
                if (list.size > 1) add(key.ext to list)
            }
            for ((ext, list) in fallbackByExt) {
                if (list.size > 1) add(ext to list)
            }
        }
        if (candidateBuckets.isEmpty()) return emptyList()

        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        val result = mutableListOf<DuplicateResGroup>()

        for ((ext, bucket) in candidateBuckets) {
            val exactGroups = linkedMapOf<String, Pair<Long, MutableList<ResFile>>>()
            for (rf in bucket) {
                val hashed = runCatching { streamSha256AndSize(rf, md, buffer) }.getOrNull() ?: continue
                val (size, hex) = hashed
                val key = "$size|$ext|$hex"
                exactGroups.getOrPut(key) { size to mutableListOf() }.second.add(rf)
            }
            for ((size, group) in exactGroups.values) {
                if (group.size > 1) {
                    result += DuplicateResGroup(byteSize = size, files = group)
                }
            }
        }
        return result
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
        val digest = md.digest()
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
        return total to sb.toString()
    }
}
