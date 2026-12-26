package com.origami.files.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.net.toUri
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class AppReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class AppReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val body: String,
    val htmlUrl: String,
    val publishedAt: String,
    val isPrerelease: Boolean,
    val apkAsset: AppReleaseAsset?,
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(
        val currentVersion: String,
        val latestTag: String?,
        val checkedAtMs: Long,
    ) : AppUpdateState

    data class NoReleaseYet(
        val currentVersion: String,
        val checkedAtMs: Long,
    ) : AppUpdateState

    data class UpdateAvailable(val release: AppReleaseInfo) : AppUpdateState

    data class Downloading(
        val release: AppReleaseInfo,
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : AppUpdateState

    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apkPath: String,
    ) : AppUpdateState

    data class Error(val message: String) : AppUpdateState
}

object AppVersionComparator {

    data class ParsedVersion(
        val coreParts: List<Int>,
        val prereleaseParts: List<String>,
    )

    fun parseVersion(raw: String): ParsedVersion {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val withoutBuildMeta = cleaned.substringBefore('+')
        val coreStr = withoutBuildMeta.substringBefore('-')
        val preStr = withoutBuildMeta.substringAfter('-', "")

        val coreParts = coreStr
            .split('.')
            .map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
            .ifEmpty { listOf(0) }

        val preParts = if (preStr.isBlank()) {
            emptyList()
        } else {
            preStr.split('.').filter { it.isNotBlank() }
        }
        return ParsedVersion(coreParts = coreParts, prereleaseParts = preParts)
    }

    fun compare(a: String, b: String): Int {
        val va = parseVersion(a)
        val vb = parseVersion(b)

        val maxCore = maxOf(va.coreParts.size, vb.coreParts.size)
        for (i in 0 until maxCore) {
            val ai = va.coreParts.getOrElse(i) { 0 }
            val bi = vb.coreParts.getOrElse(i) { 0 }
            if (ai != bi) return ai.compareTo(bi)
        }

        val aPre = va.prereleaseParts
        val bPre = vb.prereleaseParts
        if (aPre.isEmpty() && bPre.isEmpty()) return 0
        if (aPre.isEmpty()) return 1 // stable > prerelease
        if (bPre.isEmpty()) return -1

        val maxPre = maxOf(aPre.size, bPre.size)
        for (i in 0 until maxPre) {
            val ap = aPre.getOrNull(i) ?: return -1
            val bp = bPre.getOrNull(i) ?: return 1
            val aNum = ap.toLongOrNull()
            val bNum = bp.toLongOrNull()
            val cmp = when {
                aNum != null && bNum != null -> aNum.compareTo(bNum)
                aNum != null -> -1 // numeric identifiers have lower precedence than non-numeric
                bNum != null -> 1
                else -> ap.lowercase().compareTo(bp.lowercase())
            }
            if (cmp != 0) return cmp
        }
        return 0
    }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean =
        compare(remoteTag, currentVersion) > 0
}

/**
 * Pure Kotlin RFC 8259 JSON parser so unit tests run directly on JVM without Android stubs.
 */
internal object SimpleJson {

    private const val MAX_DEPTH = 64

    fun parse(input: String): Any? = Parser(input).parseValue(0)

    private class Parser(private val s: String) {
        private var pos = 0

        fun parseValue(depth: Int = 0): Any? {
            if (depth > MAX_DEPTH) throw IllegalArgumentException("JSON nesting exceeds maximum depth $MAX_DEPTH")
            skipWhitespace()
            if (pos >= s.length) return null
            return when (val ch = s[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> parseString()
                't' -> parseLiteral("true", true)
                'f' -> parseLiteral("false", false)
                'n' -> parseLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected JSON char '$ch' at $pos")
            }
        }

        private fun parseObject(depth: Int): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                return map
            }
            while (pos < s.length) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                val value = parseValue(depth)
                map[key] = value
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated JSON object")
        }

        private fun parseArray(depth: Int): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (pos < s.length) {
                list.add(parseValue(depth))
                skipWhitespace()
                when (peek()) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
            throw IllegalArgumentException("Unterminated JSON array")
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < s.length) {
                val ch = s[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= s.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = s[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > s.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = s.substring(pos, pos + 4)
                                if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                                    throw IllegalArgumentException("Invalid unicode escape: \\u$hex")
                                }
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated JSON string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (peek() == '-') pos++
            while (pos < s.length && s[pos].isDigit()) pos++
            var isDouble = false
            if (peek() == '.') {
                isDouble = true
                pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            if (peek() == 'e' || peek() == 'E') {
                isDouble = true
                pos++
                if (peek() == '+' || peek() == '-') pos++
                while (pos < s.length && s[pos].isDigit()) pos++
            }
            val token = s.substring(start, pos)
            return if (isDouble) {
                token.toDouble()
            } else {
                token.toLongOrNull() ?: token.toDouble()
            }
        }

        private fun parseLiteral(literal: String, value: Any?): Any? {
            if (!s.startsWith(literal, pos)) {
                throw IllegalArgumentException("Expected '$literal' at $pos")
            }
            pos += literal.length
            return value
        }

        private fun skipWhitespace() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun peek(): Char? = if (pos < s.length) s[pos] else null

        private fun expect(ch: Char) {
            if (pos >= s.length || s[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at $pos")
            }
            pos++
        }
    }
}

class AppUpdateRepository(private val context: Context) {

    companion object {
        const val REPO_OWNER = "qwasd7680"
        const val REPO_NAME = "OrigamiFiles"
        const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
        const val RELEASES_URL = "$REPO_URL/releases"
        const val ISSUES_URL = "$REPO_URL/issues"
        const val LATEST_RELEASE_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        const val RELEASES_LIST_API = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=5"

        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 30_000
        private const val DOWNLOAD_BUFFER_SIZE = 16 * 1024

        fun parseReleaseObject(
            json: String,
            supportedAbis: List<String> = emptyList(),
        ): AppReleaseInfo? {
            val map = runCatching { SimpleJson.parse(json) as? Map<*, *> }.getOrNull() ?: return null
            return mapToRelease(map, supportedAbis)
        }

        fun parseReleaseList(
            json: String,
            supportedAbis: List<String> = emptyList(),
        ): List<AppReleaseInfo> {
            val arr = runCatching { SimpleJson.parse(json) as? List<*> }.getOrNull() ?: return emptyList()
            return arr.mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                mapToRelease(map, supportedAbis)
            }
        }

        fun selectBestApkAsset(
            assets: List<AppReleaseAsset>,
            supportedAbis: List<String>,
        ): AppReleaseAsset? {
            val apks = assets.filter { it.name.endsWith(".apk", ignoreCase = true) }
            if (apks.isEmpty()) return null

            for (abi in supportedAbis) {
                val abiLower = abi.lowercase()
                // Use token boundaries so "x86" never falsely matches "x86_64"
                val abiPattern = Regex("(^|[^a-z0-9_])${Regex.escape(abiLower)}([^a-z0-9_]|$)")
                val match = apks.firstOrNull { abiPattern.containsMatchIn(it.name.lowercase()) }
                if (match != null) return match
            }

            val universal = apks.firstOrNull { asset ->
                val lower = asset.name.lowercase()
                Regex("(^|[^a-z0-9])(universal|all)([^a-z0-9]|$)").containsMatchIn(lower)
            }
            if (universal != null) return universal

            val nonAbiSpecific = apks.firstOrNull { asset ->
                val lower = asset.name.lowercase()
                !lower.contains("arm64") && !lower.contains("armeabi") && !lower.contains("x86")
            }
            return nonAbiSpecific
        }

        private fun mapToRelease(
            map: Map<*, *>,
            supportedAbis: List<String>,
        ): AppReleaseInfo? {
            val isDraft = map["draft"] as? Boolean ?: false
            if (isDraft) return null

            val tagName = (map["tag_name"] as? String).orEmpty().trim()
            if (tagName.isEmpty()) return null

            val releaseName = (map["name"] as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: tagName
            val body = (map["body"] as? String).orEmpty().trim()
            val htmlUrl = (map["html_url"] as? String)?.trim().takeUnless { it.isNullOrEmpty() } ?: RELEASES_URL
            val publishedAt = (map["published_at"] as? String).orEmpty().trim()
            val isPrerelease = map["prerelease"] as? Boolean ?: false

            val rawAssets = map["assets"] as? List<*> ?: emptyList<Any?>()
            val parsedAssets = rawAssets.mapNotNull { raw ->
                val a = raw as? Map<*, *> ?: return@mapNotNull null
                val name = (a["name"] as? String).orEmpty().trim()
                val url = (a["browser_download_url"] as? String).orEmpty().trim()
                val size = (a["size"] as? Number)?.toLong() ?: 0L
                if (name.isEmpty() || url.isEmpty()) return@mapNotNull null
                AppReleaseAsset(name = name, downloadUrl = url, sizeBytes = size)
            }

            return AppReleaseInfo(
                tagName = tagName,
                releaseName = releaseName,
                body = body,
                htmlUrl = htmlUrl,
                publishedAt = publishedAt,
                isPrerelease = isPrerelease,
                apkAsset = selectBestApkAsset(parsedAssets, supportedAbis),
            )
        }
    }

    private val apiClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }

    private val downloadClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(CONNECT_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .readTimeout(DOWNLOAD_READ_TIMEOUT_MS.toLong(), TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }

    suspend fun checkLatestRelease(currentVersion: String): AppUpdateState = withContext(Dispatchers.IO) {
        val abis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        try {
            val latest = fetchJson(LATEST_RELEASE_API, currentVersion)
            when (latest.code) {
                HttpURLConnection.HTTP_OK -> {
                    val release = parseReleaseObject(latest.body, abis)
                    evaluateRelease(release, currentVersion)
                }
                HttpURLConnection.HTTP_NOT_FOUND -> {
                    val listResp = fetchJson(RELEASES_LIST_API, currentVersion)
                    when (listResp.code) {
                        HttpURLConnection.HTTP_OK -> {
                            val releases = parseReleaseList(listResp.body, abis)
                            val newest = releases.maxWithOrNull { a, b ->
                                AppVersionComparator.compare(a.tagName, b.tagName)
                            }
                            evaluateRelease(newest, currentVersion)
                        }
                        HttpURLConnection.HTTP_NOT_FOUND -> {
                            AppUpdateState.NoReleaseYet(currentVersion, System.currentTimeMillis())
                        }
                        403, 429 -> {
                            AppUpdateState.Error(AppStrings.get(R.string.err_update_rate_limited))
                        }
                        else -> {
                            AppUpdateState.Error(AppStrings.get(R.string.err_update_check_http, listResp.code))
                        }
                    }
                }
                403, 429 -> {
                    AppUpdateState.Error(AppStrings.get(R.string.err_update_rate_limited))
                }
                else -> {
                    AppUpdateState.Error(AppStrings.get(R.string.err_update_check_http, latest.code))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppUpdateState.Error(AppStrings.get(R.string.err_update_check_network, e.message ?: AppStrings.get(R.string.err_check_network)))
        }
    }

    private fun evaluateRelease(release: AppReleaseInfo?, currentVersion: String): AppUpdateState {
        if (release == null) {
            return AppUpdateState.NoReleaseYet(currentVersion, System.currentTimeMillis())
        }
        return if (AppVersionComparator.isNewer(release.tagName, currentVersion)) {
            AppUpdateState.UpdateAvailable(release)
        } else {
            AppUpdateState.UpToDate(
                currentVersion = currentVersion,
                latestTag = release.tagName,
                checkedAtMs = System.currentTimeMillis(),
            )
        }
    }

    suspend fun downloadApk(
        release: AppReleaseInfo,
        onProgress: (progress: Float, downloadedBytes: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        val asset = release.apkAsset
            ?: return@withContext Result.failure(IllegalStateException(AppStrings.get(R.string.err_update_no_apk)))

        val updateDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update.apk" }
        val targetFile = File(updateDir, safeName)
        val partFile = File(updateDir, "$safeName.part")

        val request = Request.Builder()
            .url(asset.downloadUrl)
            .header("User-Agent", "OrigamiFiles/update")
            .header("Accept", "application/octet-stream")
            .build()
        val call = downloadClient.newCall(request)
        val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }

        try {
            if (isCancelled()) {
                call.cancel()
                throw CancellationException(AppStrings.get(R.string.err_download_cancelled))
            }
            if (partFile.exists()) partFile.delete()

            call.execute().use { response ->
                val code = response.code
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException(AppStrings.get(R.string.err_update_download_http, code)))
                }
                val body = response.body
                    ?: return@withContext Result.failure(IllegalStateException(AppStrings.get(R.string.err_update_download_http, code)))

                val totalBytes = body.contentLength().takeIf { it > 0L } ?: asset.sizeBytes
                var downloaded = 0L
                var lastEmitMs = 0L
                val buffer = ByteArray(DOWNLOAD_BUFFER_SIZE)

                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(partFile), DOWNLOAD_BUFFER_SIZE).use { output ->
                        while (true) {
                            if (isCancelled() || call.isCanceled()) {
                                call.cancel()
                                throw CancellationException(AppStrings.get(R.string.err_download_cancelled))
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            if (isCancelled() || call.isCanceled()) {
                                call.cancel()
                                throw CancellationException(AppStrings.get(R.string.err_download_cancelled))
                            }
                            output.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 100L || (totalBytes > 0L && downloaded >= totalBytes)) {
                                lastEmitMs = now
                                val progress = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                onProgress(progress, downloaded, totalBytes)
                            }
                        }
                        output.flush()
                    }
                }

                if (isCancelled() || call.isCanceled()) {
                    throw CancellationException(AppStrings.get(R.string.err_download_cancelled))
                }
                check(totalBytes <= 0 || downloaded == totalBytes) {
                    AppStrings.get(R.string.err_file_size_mismatch, asset.name)
                }
                if (targetFile.exists()) targetFile.delete()
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                onProgress(1f, downloaded, if (totalBytes > 0L) totalBytes else downloaded)
                Result.success(targetFile)
            }
        } catch (e: CancellationException) {
            if (partFile.exists()) partFile.delete()
            throw e
        } catch (e: Exception) {
            if (partFile.exists()) partFile.delete()
            if (isCancelled() || call.isCanceled()) {
                throw CancellationException(AppStrings.get(R.string.err_download_cancelled))
            }
            Result.failure(e)
        } finally {
            cancelHook.dispose()
        }
    }

    fun openUrl(url: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    private data class HttpResponse(val code: Int, val body: String)

    private suspend fun fetchJson(urlStr: String, currentVersion: String): HttpResponse {
        val req = Request.Builder()
            .url(urlStr)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "OrigamiFiles/$currentVersion")
            .build()
        val call = apiClient.newCall(req)
        val cancelHook = currentCoroutineContext().job.invokeOnCompletion { cause ->
            if (cause != null) {
                call.cancel()
            }
        }
        return try {
            call.execute().use { resp ->
                HttpResponse(resp.code, resp.body?.string().orEmpty())
            }
        } finally {
            cancelHook.dispose()
        }
    }
}
