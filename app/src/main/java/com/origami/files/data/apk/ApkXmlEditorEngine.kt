package com.origami.files.data.apk

import com.reandroid.apk.ApkModule
import com.reandroid.archive.ByteInputSource
import com.reandroid.arsc.chunk.PackageBlock
import com.reandroid.arsc.chunk.xml.ResXmlAttribute
import com.reandroid.arsc.chunk.xml.ResXmlDocument
import com.reandroid.arsc.chunk.xml.ResXmlElement
import com.reandroid.arsc.chunk.xml.ResXmlTextNode
import com.reandroid.arsc.value.Entry
import com.reandroid.arsc.value.ResConfig
import com.reandroid.arsc.value.ValueType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    val qualifiers: List<String>,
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

/** ARSCLib-powered XML Translation & Batch Replace engine for APK `resources.arsc` and binary AXML. */
object ApkXmlEditorEngine {
    private const val MAX_PREVIEW_HITS = 120
    private val BCP47_LANG_REGION = Regex("^([a-zA-Z]{2})-([a-zA-Z]{2})$")

    suspend fun loadStringTable(apkFile: File): Result<ApkStringTableSnapshot> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.isFile) { "APK not found: ${apkFile.absolutePath}" }
            ApkModule.loadApkFile(apkFile).use { module ->
                module.setLoadDefaultFramework(false)
                require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
                val quals = linkedSetOf("")
                data class Row(
                    val id: Int,
                    val pkgId: Int,
                    val name: String,
                    var def: String = "",
                    val map: LinkedHashMap<String, String> = linkedMapOf(),
                    var styled: Boolean = false,
                )
                val rows = linkedMapOf<Int, Row>()
                val pkgIt = module.tableBlock.packages
                while (pkgIt.hasNext()) {
                    val pkg = pkgIt.next()
                    val pair = pkg.getSpecTypePair("string") ?: continue
                    val tbIt = pair.iteratorNonEmpty()
                    while (tbIt.hasNext()) {
                        val tb = tbIt.next()
                        val q = tb.resConfig.qualifiers.orEmpty().removePrefix("-")
                        quals += q
                        val eIt = tb.iterator()
                        while (eIt.hasNext()) {
                            val e = eIt.next()
                            if (e.isNull || !e.isScalar || e.valueType != ValueType.STRING) continue
                            val text = e.valueAsString ?: continue
                            val row = rows.getOrPut(e.resourceId) {
                                Row(
                                    id = e.resourceId,
                                    pkgId = pkg.id,
                                    name = e.name?.takeIf(String::isNotBlank) ?: "str_${Integer.toHexString(e.resourceId)}",
                                )
                            }
                            if (q.isEmpty()) row.def = text
                            row.map[q] = text
                            if (e.resValue?.dataAsPoolString?.hasStyle() == true) row.styled = true
                        }
                    }
                }
                val entries = rows.values.sortedBy { it.name.lowercase() }.map {
                    ApkStringEntry(
                        resourceId = it.id,
                        packageId = it.pkgId,
                        name = it.name,
                        defaultValue = it.def.ifEmpty { it.map.values.firstOrNull().orEmpty() },
                        valuesByQualifier = it.map.toMap(),
                        isStyled = it.styled,
                    )
                }
                ApkStringTableSnapshot(
                    qualifiers = listOf("") + quals.filter(String::isNotEmpty).sorted(),
                    entries = entries,
                )
            }
        }
    }

    suspend fun applyStringTranslations(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        targetQualifier: String,
        editsByResourceId: Map<Int, String>,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> = applyTranslations(
        inputApk = inputApk,
        outputApk = outputApk,
        signingKey = signingKey,
        translations = mapOf(targetQualifier to editsByResourceId),
        signOptions = signOptions,
    )

    suspend fun applyTranslations(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        translations: Map<String, Map<Int, String>>,
        signOptions: ApkSignOptions = ApkSignOptions(),
    ): Result<ApkToolOutcome> {
        if (translations.values.none { it.isNotEmpty() }) {
            return Result.failure(IllegalArgumentException("No modified strings to save"))
        }
        return ApkSigningAndOptimizeEngine.runToOutputApk(
            inputApk = inputApk,
            outputApk = outputApk,
            suffix = "tr",
            pageAlignmentBytes = signOptions.pageAlignmentBytes,
            signingKey = signingKey,
            signOptions = signOptions,
        ) { module ->
            require(module.hasTableBlock()) { "APK does not contain resources.arsc" }
            val table = module.tableBlock
            val pkgById = buildMap<Int, PackageBlock> {
                val it = table.packages
                while (it.hasNext()) {
                    val p = it.next()
                    put(p.id, p)
                }
            }
            var updated = 0
            for ((qual, changes) in translations) {
                val cfg = parseTargetResConfig(qual)
                for ((resId, newVal) in changes) {
                    val pkg = requireNotNull(pkgById[resId ushr 24])
                    val pair = requireNotNull(pkg.getSpecTypePair("string"))
                    val entryId = resId and 0xffff
                    val src = requireNotNull(pair.getAnyEntry(entryId.toShort()))
                    require(src.resourceId == resId && src.specReference >= 0)
                    val entry = pair.getOrCreateTypeBlock(cfg).getOrCreateEntry(entryId)
                    require(entry.resValue?.dataAsPoolString?.hasStyle() != true) {
                        "Styled string cannot be replaced as plain text: ${src.name}"
                    }
                    entry.setValueAsString(newVal)
                    entry.setSpecReference(src.specReference)
                    updated++
                }
            }
            table.refreshFull()
            ApkTransformPipeline.TransformStats(primaryCount = updated)
        }
    }

    /** Scans the APK non-destructively and returns a preview of every replacement match. */
    suspend fun previewBatchReplace(
        apkFile: File,
        options: ApkXmlBatchReplaceOptions,
    ): Result<ApkBatchReplacePreview> = withContext(Dispatchers.IO) {
        runCatching {
            require(apkFile.isFile) { "APK not found" }
            require(options.findText.isNotEmpty()) { "Search text cannot be empty" }
            val replacer = buildReplacer(options)
            val hits = mutableListOf<ApkBatchReplaceHit>()
            val sources = linkedSetOf<String>()
            var total = 0
            ApkModule.loadApkFile(apkFile).use { module ->
                module.setLoadDefaultFramework(false)
                val zipPaths = module.zipEntryMap.listInputSources().mapTo(hashSetOf()) { it.alias }
                if (options.includeArscStrings && module.hasTableBlock()) {
                    forEachStringEntry(module, zipPaths) { q, e, before ->
                        val after = replacer(before)
                        if (after != before) {
                            val src = if (q.isEmpty()) "resources.arsc (default)" else "resources.arsc ($q)"
                            total++
                            sources += src
                            if (hits.size < MAX_PREVIEW_HITS) {
                                hits += ApkBatchReplaceHit(
                                    source = src,
                                    key = e.name ?: "0x${Integer.toHexString(e.resourceId)}",
                                    before = before,
                                    after = after,
                                )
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
                            skipPkgAttr = false,
                            replacer = replacer,
                            mutate = false,
                        ) { k, b, a ->
                            total++
                            sources += rf.filePath
                            if (hits.size < MAX_PREVIEW_HITS) {
                                hits += ApkBatchReplaceHit(
                                    source = rf.filePath,
                                    key = k,
                                    before = b,
                                    after = a,
                                )
                            }
                        }
                    }
                }
                if (options.includeManifest && module.hasAndroidManifestBlock()) {
                    module.androidManifestBlock?.let { m ->
                        scanXmlDocument(
                            doc = m,
                            skipPkgAttr = true,
                            replacer = replacer,
                            mutate = false,
                        ) { k, b, a ->
                            total++
                            sources += "AndroidManifest.xml"
                            if (hits.size < MAX_PREVIEW_HITS) {
                                hits += ApkBatchReplaceHit(
                                    source = "AndroidManifest.xml",
                                    key = k,
                                    before = b,
                                    after = a,
                                )
                            }
                        }
                    }
                }
            }
            ApkBatchReplacePreview(
                totalReplacements = total,
                affectedSources = sources.size,
                hits = hits,
                truncated = total > hits.size,
            )
        }
    }

    /** Applies batch replacements across selected scopes, aligns, and signs the output APK. */
    suspend fun applyBatchReplace(
        inputApk: File,
        outputApk: File,
        signingKey: LoadedSigningKey,
        options: ApkXmlBatchReplaceOptions,
    ): Result<ApkToolOutcome> {
        if (options.findText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Search text cannot be empty"))
        }
        val replacer = runCatching { buildReplacer(options) }.getOrElse { return Result.failure(it) }
        return ApkSigningAndOptimizeEngine.runToOutputApk(
            inputApk = inputApk,
            outputApk = outputApk,
            suffix = "xmlrep",
            pageAlignmentBytes = options.signOptions.pageAlignmentBytes,
            signingKey = signingKey,
            signOptions = options.signOptions,
        ) { module ->
            val zipPaths = module.zipEntryMap.listInputSources().mapTo(hashSetOf()) { it.alias }
            var total = 0
            val modified = linkedSetOf<String>()
            var tableMod = false
            if (options.includeArscStrings && module.hasTableBlock()) {
                forEachStringEntry(module, zipPaths) { _, e, before ->
                    val after = replacer(before)
                    if (after != before) {
                        e.setValueAsString(after)
                        total++
                        tableMod = true
                        modified += "resources.arsc"
                    }
                }
            }
            if (options.includeResXml && module.hasTableBlock()) {
                for (rf in module.listResFiles()) {
                    currentCoroutineContext().ensureActive()
                    if (!rf.isBinaryXml) continue
                    val doc = runCatching { rf.readAsXmlDocument() }.getOrNull() ?: continue
                    var changed = false
                    scanXmlDocument(
                        doc = doc,
                        skipPkgAttr = false,
                        replacer = replacer,
                        mutate = true,
                    ) { _, _, _ ->
                        total++
                        changed = true
                    }
                    if (changed) {
                        doc.refreshFull()
                        val origMethod = rf.inputSource.method
                        module.zipEntryMap.add(ByteInputSource(doc.bytes, rf.filePath).apply { method = origMethod })
                        modified += rf.filePath
                    }
                }
            }
            if (options.includeManifest && module.hasAndroidManifestBlock()) {
                currentCoroutineContext().ensureActive()
                module.androidManifestBlock?.let { m ->
                    var changed = false
                    scanXmlDocument(
                        doc = m,
                        skipPkgAttr = true,
                        replacer = replacer,
                        mutate = true,
                    ) { _, _, _ ->
                        total++
                        changed = true
                    }
                    if (changed) {
                        m.refreshFull()
                        module.keepManifestChanges()
                        modified += "AndroidManifest.xml"
                    }
                }
            }
            require(total > 0) { "No matching XML text found" }
            if (tableMod) module.tableBlock.refreshFull()
            ApkTransformPipeline.TransformStats(primaryCount = total, secondaryCount = modified.size)
        }
    }

    private suspend inline fun forEachStringEntry(
        module: ApkModule,
        zipPaths: Set<String>,
        action: (String, Entry, String) -> Unit,
    ) {
        val pkgIt = module.tableBlock.packages
        while (pkgIt.hasNext()) {
            val pair = pkgIt.next().getSpecTypePair("string") ?: continue
            val tbIt = pair.iteratorNonEmpty()
            while (tbIt.hasNext()) {
                val tb = tbIt.next()
                val qual = tb.resConfig.qualifiers.orEmpty().removePrefix("-")
                val eIt = tb.iterator()
                while (eIt.hasNext()) {
                    currentCoroutineContext().ensureActive()
                    val e = eIt.next()
                    val isPlainString = !e.isNull &&
                        e.isScalar &&
                        e.valueType == ValueType.STRING &&
                        e.resValue?.dataAsPoolString?.hasStyle() != true
                    if (!isPlainString) continue
                    val v = e.valueAsString ?: continue
                    if (v !in zipPaths) action(qual, e, v)
                }
            }
        }
    }

    internal fun normalizeResourceQualifier(raw: String): String {
        val clean = raw.trim().removePrefix("-")
        if (clean.isEmpty()) return ""
        return BCP47_LANG_REGION.matchEntire(clean)
            ?.let { "${it.groupValues[1].lowercase()}-r${it.groupValues[2].uppercase()}" }
            ?: clean
    }

    internal fun parseTargetResConfig(raw: String): ResConfig {
        val norm = normalizeResourceQualifier(raw)
        if (norm.isEmpty()) return ResConfig.getDefault()
        val cfg = ResConfig()
        val unknown = cfg.parseQualifiers("-$norm")
        require(!cfg.isDefault && unknown.isNullOrEmpty()) {
            "Invalid Android resource qualifier: '$raw' (use e.g. zh-rCN, ja, en)"
        }
        return cfg
    }

    internal fun buildReplacer(options: ApkXmlBatchReplaceOptions): (String) -> String {
        if (!options.useRegex) {
            return { it.replace(options.findText, options.replaceText, ignoreCase = options.ignoreCase) }
        }
        val r = Regex(options.findText, if (options.ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet())
        return { r.replace(it, options.replaceText) }
    }

    private fun scanXmlDocument(
        doc: ResXmlDocument,
        skipPkgAttr: Boolean,
        replacer: (String) -> String,
        mutate: Boolean,
        onHit: (String, String, String) -> Unit,
    ) {
        val attrIt = doc.recursiveAttributes()
        while (attrIt.hasNext()) {
            val a = attrIt.next() as? ResXmlAttribute ?: continue
            if (a.valueType != ValueType.STRING) continue
            val name = a.name.orEmpty()
            val tag = a.parentElement?.name.orEmpty()
            if (skipPkgAttr && tag == "manifest" && name == "package") continue
            val before = a.valueAsString?.takeIf(String::isNotEmpty) ?: continue
            val after = replacer(before)
            if (after != before) {
                if (mutate) a.setValueAsString(after)
                onHit("<$tag $name>", before, after)
            }
        }
        val elemIt = doc.recursiveElements()
        while (elemIt.hasNext()) {
            val el = elemIt.next() as? ResXmlElement ?: continue
            val textIt = el.texts
            while (textIt.hasNext()) {
                val tn = textIt.next() as? ResXmlTextNode ?: continue
                val before = tn.text?.takeIf(String::isNotBlank) ?: continue
                val after = replacer(before)
                if (after != before) {
                    if (mutate) tn.setText(after)
                    onHit("<${el.name}>", before, after)
                }
            }
        }
    }
}
