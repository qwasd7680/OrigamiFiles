package com.origami.files.data.apk

import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.chunk.xml.ResXmlTextNode
import com.reandroid.arsc.value.ResConfig
import com.reandroid.arsc.value.ValueType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ApkStringEntry(
    val resourceId: Int,
    val packageId: Int,
    val name: String,
    val defaultValue: String,
    val valuesByQualifier: Map<String, String>,
    val isStyled: Boolean = false,
)

data class ApkStringTableSnapshot(
    val qualifiers: List<String>, // "" = default values/strings.xml
    val entries: List<ApkStringEntry>,
)

data class ApkXmlBatchReplaceOptions(
    val findText: String,
    val replaceText: String,
    val useRegex: Boolean = false,
    val ignoreCase: Boolean = false,
    val includeArscStrings: Boolean = true,
    val includeResXml: Boolean = true,
    val includeManifest: Boolean = false,
    val signOptions: ApkSignOptions = ApkSignOptions(),
)

data class ApkBatchReplaceHit(
    val source: String,
    val key: String,
    val before: String,
    val after: String,
)

data class ApkBatchReplacePreview(
    val totalReplacements: Int,
    val affectedSources: Int,
    val hits: List<ApkBatchReplaceHit>,
    val truncated: Boolean,
)

/**
 * ARSCLib-powered XML Translation & Batch Replace engine for APK `resources.arsc` string tables
 * and binary AXML files (`res/` XMLs and optional `AndroidManifest.xml`).
 */
object ApkXmlEditorEngine {

    private const val MAX_PREVIEW_HITS = 120

    suspend fun loadStringTable(apkFile: File): Result<ApkStringTableSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.isFile) { "APK not found: ${apkFile.absolutePath}" }
            ApkModule.loadApkFile(apkFile).use { module ->
                module.setLoadDefaultFramework(false)
                require(module.hasTableBlock()) { "APK does not contain resources.arsc" }

                val table = module.tableBlock
                val qualifiers = linkedSetOf("")
                data class MutableStrRow(
                    val resourceId: Int,
                    val packageId: Int,
                    var name: String,
                    var defaultValue: String = "",
                    val byQual: LinkedHashMap<String, String> = linkedMapOf(),
                    var isStyled: Boolean = false,
                )
                val rowsById = linkedMapOf<Int, MutableStrRow>()

                val pkgIt = table.packages
                while (pkgIt.hasNext()) {
                    val pkg = pkgIt.next()
                    val pair = pkg.getSpecTypePair("string") ?: continue
                    val tbIt = pair.iteratorNonEmpty()
                    while (tbIt.hasNext()) {
                        val tb = tbIt.next()
                        val qual = tb.resConfig.qualifiers.orEmpty().removePrefix("-")
                        qualifiers += qual
                        val entryIt = tb.iterator()
                        while (entryIt.hasNext()) {
                            val entry = entryIt.next()
                            if (entry.isNull || !entry.isScalar || entry.valueType != ValueType.STRING) continue
                            val resId = entry.resourceId
                            val text = entry.valueAsString ?: continue
                            val name = entry.name?.takeIf { it.isNotBlank() }
                                ?: "str_${Integer.toHexString(resId)}"
                            val styled = entry.resValue?.dataAsPoolString?.hasStyle() == true

                            val row = rowsById.getOrPut(resId) {
                                MutableStrRow(
                                    resourceId = resId,
                                    packageId = pkg.id,
                                    name = name,
                                )
                            }
                            if (qual.isEmpty()) row.defaultValue = text
                            row.byQual[qual] = text
                            if (styled) row.isStyled = true
                        }
                    }
                }

                val sortedQuals = listOf("") + qualifiers.filter { it.isNotEmpty() }.sorted()
                val entries = rowsById.values
                    .sortedBy { it.name.lowercase() }
                    .map { r ->
                        ApkStringEntry(
                            resourceId = r.resourceId,
                            packageId = r.packageId,
                            name = r.name,
                            defaultValue = r.defaultValue.ifEmpty { r.byQual.values.firstOrNull().orEmpty() },
                            valuesByQualifier = r.byQual.toMap(),
                            isStyled = r.isStyled,
                        )
                    }
                ApkStringTableSnapshot(qualifiers = sortedQuals, entries = entries)
            }
        }
    }

    /**
     * Writes modified string translations for [targetQualifier] (`""` for default, or e.g. `"zh-rCN"`)
     * back into `resources.arsc`, aligns, and signs the APK.
     */
    suspend fun applyStringTranslations(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        targetQualifier: String,
        editsByResourceId: Map<Int, String>,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = applyTranslations(
        inputApk, outputApk, signingKey, mapOf(targetQualifier to editsByResourceId), signOptions,
    )

    suspend fun applyTranslations(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        translations: Map<String, Map<Int, String>>,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found" }
            require(translations.values.any { it.isNotEmpty() }) { "No modified strings to save" }
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_tr_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_trsign_", ".tmp", outputApk.parentFile)
            var updatedCount = 0

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
                    val table = module.tableBlock

                    val pkgById = linkedMapOf<Int, com.reandroid.arsc.chunk.PackageBlock>()
                    val pkgIt = table.packages
                    while (pkgIt.hasNext()) {
                        val p = pkgIt.next()
                        pkgById[p.id] = p
                    }

                    for ((qualifier, changes) in translations) {
                        val targetConfig = parseTargetResConfig(qualifier)
                        for ((resId, newValue) in changes) {
                            val pkg = requireNotNull(pkgById[resId ushr 24])
                            val pair = requireNotNull(pkg.getSpecTypePair("string"))
                            val entryId = resId and 0xffff
                            val source = requireNotNull(pair.getAnyEntry(entryId.toShort()))
                            require(source.resourceId == resId && source.specReference >= 0)
                            val entry = pair.getOrCreateTypeBlock(targetConfig).getOrCreateEntry(entryId)
                            require(entry.resValue?.dataAsPoolString?.hasStyle() != true) {
                                "Styled string cannot be replaced as plain text: ${source.name}"
                            }
                            entry.setValueAsString(newValue)
                            entry.setSpecReference(source.specReference)
                            updatedCount++
                        }
                    }

                    table.refreshFull()
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, signOptions.pageAlignmentBytes)
                }

                val minSdk = ApkSigningAndOptimizeEngine.detectMinSdkSafe(workTemp)
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, signOptions, minSdk)
                ApkSigningAndOptimizeEngine.atomicMove(signedTemp, outputApk)

                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = updatedCount,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    /**
     * Scans the APK non-destructively and returns a preview of every replacement match.
     */
    suspend fun previewBatchReplace(
        apkFile: File,
        options: ApkXmlBatchReplaceOptions,
    ): Result<ApkBatchReplacePreview> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.isFile) { "APK not found" }
            require(options.findText.isNotEmpty()) { "Search text cannot be empty" }
            val replacer = buildReplacer(options)

            val hits = mutableListOf<ApkBatchReplaceHit>()
            var total = 0
            val affectedSources = linkedSetOf<String>()

            ApkModule.loadApkFile(apkFile).use { module ->
                module.setLoadDefaultFramework(false)
                val allZipPaths = module.zipEntryMap.listInputSources().mapTo(hashSetOf()) { it.alias }

                if (options.includeArscStrings && module.hasTableBlock()) {
                    val pkgIt = module.tableBlock.packages
                    while (pkgIt.hasNext()) {
                        val pkg = pkgIt.next()
                        val pair = pkg.getSpecTypePair("string") ?: continue
                        val tbIt = pair.iteratorNonEmpty()
                        while (tbIt.hasNext()) {
                            val tb = tbIt.next()
                            val qual = tb.resConfig.qualifiers.orEmpty().removePrefix("-")
                            val srcLabel = if (qual.isEmpty()) "resources.arsc (default)" else "resources.arsc ($qual)"
                            val entryIt = tb.iterator()
                            while (entryIt.hasNext()) {
                                currentCoroutineContext().ensureActive()
                                val entry = entryIt.next()
                                if (entry.isNull || !entry.isScalar || entry.valueType != ValueType.STRING) continue
                                if (entry.resValue?.dataAsPoolString?.hasStyle() == true) continue
                                val before = entry.valueAsString ?: continue
                                if (before in allZipPaths) continue
                                val after = replacer(before)
                                if (after != before) {
                                    total++
                                    affectedSources += srcLabel
                                    if (hits.size < MAX_PREVIEW_HITS) {
                                        hits += ApkBatchReplaceHit(
                                            source = srcLabel,
                                            key = entry.name ?: "0x${Integer.toHexString(entry.resourceId)}",
                                            before = before,
                                            after = after,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (options.includeResXml && module.hasTableBlock()) {
                    for (rf in module.listResFiles()) {
                        currentCoroutineContext().ensureActive()
                        if (!rf.isBinaryXml) continue
                        val doc = runCatching { rf.readAsXmlDocument() }.getOrNull() ?: continue
                        scanXmlDocument(
                            doc = doc,
                            sourceLabel = rf.filePath,
                            skipPackageAttr = false,
                            replacer = replacer,
                            applyMutation = false,
                            onHit = { key, before, after ->
                                total++
                                affectedSources += rf.filePath
                                if (hits.size < MAX_PREVIEW_HITS) {
                                    hits += ApkBatchReplaceHit(rf.filePath, key, before, after)
                                }
                            },
                        )
                    }
                }

                if (options.includeManifest && module.hasAndroidManifestBlock()) {
                    val manifest = module.androidManifestBlock
                    if (manifest != null) {
                        scanXmlDocument(
                            doc = manifest,
                            sourceLabel = "AndroidManifest.xml",
                            skipPackageAttr = true,
                            replacer = replacer,
                            applyMutation = false,
                            onHit = { key, before, after ->
                                total++
                                affectedSources += "AndroidManifest.xml"
                                if (hits.size < MAX_PREVIEW_HITS) {
                                    hits += ApkBatchReplaceHit("AndroidManifest.xml", key, before, after)
                                }
                            },
                        )
                    }
                }
            }

            ApkBatchReplacePreview(
                totalReplacements = total,
                affectedSources = affectedSources.size,
                hits = hits,
                truncated = total > hits.size,
            )
        }
    }

    /**
     * Applies batch replacements across selected scopes (`resources.arsc` strings, binary `res/` XMLs,
     * and optional `AndroidManifest.xml`), aligns, and signs the output APK.
     */
    suspend fun applyBatchReplace(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkXmlBatchReplaceOptions,
    ): Result<ApkToolOutcome> = withContext(Dispatchers.IO) {
        runCatching {
            require(inputApk.isFile) { "Input APK not found" }
            require(options.findText.isNotEmpty()) { "Search text cannot be empty" }
            val replacer = buildReplacer(options)
            val originalBytes = inputApk.length()
            outputApk.parentFile?.mkdirs()

            val workTemp = File.createTempFile(".origami_xmlrep_", ".tmp", outputApk.parentFile)
            val signedTemp = File.createTempFile(".origami_xmlrepsign_", ".tmp", outputApk.parentFile)
            var totalReplacements = 0
            val modifiedSources = linkedSetOf<String>()

            try {
                ApkModule.loadApkFile(inputApk).use { module ->
                    module.setLoadDefaultFramework(false)
                    val allZipPaths = module.zipEntryMap.listInputSources().mapTo(hashSetOf()) { it.alias }

                    var tableModified = false
                    if (options.includeArscStrings && module.hasTableBlock()) {
                        val pkgIt = module.tableBlock.packages
                        while (pkgIt.hasNext()) {
                            val pkg = pkgIt.next()
                            val pair = pkg.getSpecTypePair("string") ?: continue
                            val tbIt = pair.iteratorNonEmpty()
                            while (tbIt.hasNext()) {
                                val tb = tbIt.next()
                                val entryIt = tb.iterator()
                                while (entryIt.hasNext()) {
                                    val entry = entryIt.next()
                                    if (entry.isNull || !entry.isScalar || entry.valueType != ValueType.STRING) continue
                                    if (entry.resValue?.dataAsPoolString?.hasStyle() == true) continue
                                    val before = entry.valueAsString ?: continue
                                    if (before in allZipPaths) continue
                                    val after = replacer(before)
                                    if (after != before) {
                                        entry.setValueAsString(after)
                                        totalReplacements++
                                        tableModified = true
                                        modifiedSources += "resources.arsc"
                                    }
                                }
                            }
                        }
                    }

                    if (options.includeResXml && module.hasTableBlock()) {
                        for (rf in module.listResFiles()) {
                            if (!rf.isBinaryXml) continue
                            val doc = runCatching { rf.readAsXmlDocument() }.getOrNull() ?: continue
                            var docChanged = false
                            scanXmlDocument(
                                doc = doc,
                                sourceLabel = rf.filePath,
                                skipPackageAttr = false,
                                replacer = replacer,
                                applyMutation = true,
                                onHit = { _, _, _ ->
                                    totalReplacements++
                                    docChanged = true
                                },
                            )
                            if (docChanged) {
                                doc.refreshFull()
                                val origMethod = rf.inputSource.method
                                val replacement = ByteInputSource(doc.bytes, rf.filePath).apply {
                                    method = origMethod
                                }
                                module.zipEntryMap.add(replacement)
                                modifiedSources += rf.filePath
                            }
                        }
                    }

                    if (options.includeManifest && module.hasAndroidManifestBlock()) {
                        val manifest = module.androidManifestBlock
                        if (manifest != null) {
                            var manifestChanged = false
                            scanXmlDocument(
                                doc = manifest,
                                sourceLabel = "AndroidManifest.xml",
                                skipPackageAttr = true,
                                replacer = replacer,
                                applyMutation = true,
                                onHit = { _, _, _ ->
                                    totalReplacements++
                                    manifestChanged = true
                                },
                            )
                            if (manifestChanged) {
                                manifest.refreshFull()
                                module.keepManifestChanges()
                                modifiedSources += "AndroidManifest.xml"
                            }
                        }
                    }

                    require(totalReplacements > 0) { "No matching XML text found" }
                    if (tableModified) {
                        module.tableBlock.refreshFull()
                    }
                    ApkSigningAndOptimizeEngine.writeAlignedModule(module, workTemp, options.signOptions.pageAlignmentBytes)
                }

                val minSdk = ApkSigningAndOptimizeEngine.detectMinSdkSafe(workTemp)
                ApkSigningAndOptimizeEngine.runApkSigner(workTemp, signedTemp, signingKey, options.signOptions, minSdk)
                ApkSigningAndOptimizeEngine.atomicMove(signedTemp, outputApk)

                ApkToolOutcome(
                    outputFile = outputApk,
                    originalBytes = originalBytes,
                    outputBytes = outputApk.length(),
                    primaryCount = totalReplacements,
                    secondaryCount = modifiedSources.size,
                )
            } finally {
                workTemp.delete()
                signedTemp.delete()
            }
        }
    }

    private val BCP47_LANG_REGION = Regex("^([a-zA-Z]{2})-([a-zA-Z]{2})$")

    internal fun normalizeResourceQualifier(rawQualifier: String): String {
        val clean = rawQualifier.trim().removePrefix("-")
        if (clean.isEmpty()) return ""
        val match = BCP47_LANG_REGION.matchEntire(clean)
        return if (match != null) {
            "${match.groupValues[1].lowercase()}-r${match.groupValues[2].uppercase()}"
        } else {
            clean
        }
    }

    internal fun parseTargetResConfig(rawQualifier: String): ResConfig {
        val normalized = normalizeResourceQualifier(rawQualifier)
        if (normalized.isEmpty()) return ResConfig.getDefault()
        val cfg = ResConfig()
        val unknown = cfg.parseQualifiers("-$normalized")
        require(!cfg.isDefault && (unknown == null || unknown.isEmpty())) {
            "Invalid Android resource qualifier: '$rawQualifier' (use e.g. zh-rCN, ja, en)"
        }
        return cfg
    }

    internal fun buildReplacer(options: ApkXmlBatchReplaceOptions): (String) -> String {
        if (options.useRegex) {
            val regexOpts = if (options.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            val regex = Regex(options.findText, regexOpts)
            return { input -> regex.replace(input, options.replaceText) }
        }
        return { input -> input.replace(options.findText, options.replaceText, ignoreCase = options.ignoreCase) }
    }

    private fun scanXmlDocument(
        doc: ResXmlDocument,
        sourceLabel: String,
        skipPackageAttr: Boolean,
        replacer: (String) -> String,
        applyMutation: Boolean,
        onHit: (key: String, before: String, after: String) -> Unit,
    ) {
        val attrIt = doc.recursiveAttributes()
        while (attrIt.hasNext()) {
            val attr = attrIt.next() as? ResXmlAttribute ?: continue
            if (attr.valueType != ValueType.STRING) continue
            val attrName = attr.name.orEmpty()
            val elemTag = attr.parentElement?.name.orEmpty()
            if (skipPackageAttr && elemTag == "manifest" && attrName == "package") continue
            val before = attr.valueAsString ?: continue
            if (before.isEmpty()) continue
            val after = replacer(before)
            if (after != before) {
                if (applyMutation) {
                    attr.setValueAsString(after)
                }
                onHit("<$elemTag $attrName>", before, after)
            }
        }

        val elemIt = doc.recursiveElements()
        while (elemIt.hasNext()) {
            val elem = elemIt.next() as? ResXmlElement ?: continue
            val textIt = elem.texts
            while (textIt.hasNext()) {
                val textNode = textIt.next() as? ResXmlTextNode ?: continue
                val before = textNode.text ?: continue
                if (before.isBlank()) continue
                val after = replacer(before)
                if (after != before) {
                    if (applyMutation) {
                        textNode.setText(after)
                    }
                    onHit("<${elem.name}>", before, after)
                }
            }
        }
    }
}
