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
                val hashGroups = linkedMapOf<String, MutableList<Long>>()
                for (rf in resFiles) {
                    val path = rf.filePath
                    if (isLikelyObfuscatedResPath(path)) obfuscatedCount++
                    runCatching {
                        val bytes = rf.inputSource.openStream().use { it.readBytes() }
                        val ext = extractNormalizedExtension(path)
                        val key = "${bytes.size}|$ext|${sha256Hex(bytes)}"
                        hashGroups.getOrPut(key) { mutableListOf() }.add(bytes.size.toLong())
                    }
                }

                var dupGroups = 0
                var dupFiles = 0
                var reclaimBytes = 0L
                for (sizes in hashGroups.values) {
                    if (sizes.size > 1) {
                        dupGroups++
                        dupFiles += sizes.size - 1
                        reclaimBytes += sizes.first() * (sizes.size - 1)
                    }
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

            val workTemp = File.createTempFile("origami_shrink_", ".apk", outputApk.parentFile)
            val signedTemp = File.createTempFile("origami_shrinksign_", ".apk", outputApk.parentFile)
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

            val workTemp = File.createTempFile("origami_deobf_", ".apk", outputApk.parentFile)
            val signedTemp = File.createTempFile("origami_deobfsign_", ".apk", outputApk.parentFile)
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

            val workTemp = File.createTempFile("origami_obf_", ".apk", outputApk.parentFile)
            val signedTemp = File.createTempFile("origami_obfsign_", ".apk", outputApk.parentFile)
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

                    val dirCodeByType = linkedMapOf<String, String>()
                    val fileCounterByDir = linkedMapOf<String, Int>()

                    for (rf in resFiles) {
                        val oldPath = rf.filePath
                        val entry = rf.pickOne()
                        val typeName = entry?.typeName?.lowercase(Locale.ROOT).orEmpty()
                        val entryName = entry?.name.orEmpty()

                        val keepUnchanged = typeName in options.keepTypes ||
                            options.keepNamePrefixes.any { prefix ->
                                prefix.isNotBlank() && entryName.startsWith(prefix, ignoreCase = true)
                            }
                        if (keepUnchanged) {
                            usedPaths += oldPath
                            skippedCount++
                            continue
                        }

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

            val workTemp = File.createTempFile("origami_dedup_", ".apk", outputApk.parentFile)
            val signedTemp = File.createTempFile("origami_dedupsign_", ".apk", outputApk.parentFile)
            var mergedFiles = 0
            var mergedGroups = 0

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    require(module.hasTableBlock()) { "APK does not contain resources.arsc" }

                    val resFiles = module.listResFiles()
                    val groups = linkedMapOf<String, MutableList<ResFile>>()
                    for (rf in resFiles) {
                        val bytes = rf.inputSource.openStream().use { it.readBytes() }
                        val ext = extractNormalizedExtension(rf.filePath)
                        val key = "${bytes.size}|$ext|${sha256Hex(bytes)}"
                        groups.getOrPut(key) { mutableListOf() }.add(rf)
                    }

                    for (group in groups.values) {
                        if (group.size < 2) continue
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

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }
}
