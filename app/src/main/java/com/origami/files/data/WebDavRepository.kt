package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.origami.files.ui.theme.FileCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import javax.xml.parsers.DocumentBuilderFactory

data class WebDavEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val decodedPath: String,
)

class WebDavHttpException(
    val code: Int,
    override val message: String,
) : IOException(message)

class WebDavRepository : RemoteFileRepository {

    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val TEXT_MEDIA_TYPE = "text/plain; charset=utf-8".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)
        private val PROPFIND_BODY = """
            <?xml version="1.0" encoding="utf-8"?>
            <d:propfind xmlns:d="DAV:">
              <d:prop>
                <d:resourcetype/>
                <d:getcontentlength/>
                <d:getlastmodified/>
                <d:displayname/>
              </d:prop>
            </d:propfind>
        """.trimIndent().toByteArray(Charsets.UTF_8)

        private const val PROBE_WINDOW_BYTES = 256 * 1024
        private val secureRandom = SecureRandom()

        fun friendlyWebDavError(t: Throwable): String {
            if (t is WebDavHttpException) return httpStatusMessage(t.code)
            val msg = t.message.orEmpty()
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    AppStrings.get(R.string.err_host_not_found)
                t is ConnectException || t.cause is ConnectException ->
                    AppStrings.get(R.string.err_conn_refused_webdav)
                t is SocketTimeoutException || t.cause is SocketTimeoutException ->
                    AppStrings.get(R.string.err_conn_timeout)
                t is SSLException || t.cause is SSLException ->
                    AppStrings.get(R.string.err_tls_handshake)
                msg.isNotBlank() -> msg
                else -> AppStrings.get(R.string.err_webdav_conn_failed)
            }
        }

        fun httpStatusMessage(code: Int): String = when (code) {
            401 -> AppStrings.get(R.string.err_webdav_401)
            403 -> AppStrings.get(R.string.err_webdav_403)
            404 -> AppStrings.get(R.string.err_webdav_404)
            405 -> AppStrings.get(R.string.err_webdav_405)
            409 -> AppStrings.get(R.string.err_webdav_409)
            412 -> AppStrings.get(R.string.err_webdav_412)
            423 -> AppStrings.get(R.string.err_webdav_423)
            507 -> AppStrings.get(R.string.err_webdav_507)
            else -> AppStrings.get(R.string.err_webdav_http, code)
        }

        fun buildUrl(
            config: SmbConnectionConfig,
            relativePath: String,
            isDirectory: Boolean = false,
        ): HttpUrl {
            val base = SmbPathUtils.normalize(config.shareName)
            val rel = SmbPathUtils.normalize(relativePath)
            val combined = listOf(base, rel).filter { it.isNotEmpty() }.joinToString("/")
            val builder = HttpUrl.Builder()
                .scheme(if (config.useHttps) "https" else "http")
                .host(config.host.trim().removeSurrounding("[", "]"))
                .port(config.port)

            if (combined.isNotEmpty()) {
                combined.split('/').filter { it.isNotEmpty() }.forEach { seg ->
                    builder.addPathSegment(seg)
                }
                if (isDirectory) {
                    builder.addPathSegment("")
                }
            }
            return builder.build()
        }

        /**
         * Decodes RFC 3986 percent-encoding using UTF-8 without converting `+` to spaces.
         */
        fun percentDecodePath(raw: String): String {
            if (!raw.contains('%')) return raw
            val out = ByteArrayOutputStream(raw.length)
            var i = 0
            while (i < raw.length) {
                val c = raw[i]
                if (c == '%' && i + 2 < raw.length) {
                    val hi = raw[i + 1].digitToIntOrNull(16)
                    val lo = raw[i + 2].digitToIntOrNull(16)
                    if (hi != null && lo != null) {
                        out.write((hi shl 4) or lo)
                        i += 3
                        continue
                    }
                }
                val bytes = c.toString().toByteArray(Charsets.UTF_8)
                out.write(bytes)
                i++
            }
            return out.toString(Charsets.UTF_8.name())
        }

        internal fun normalizeDecodedPath(path: String): String {
            val cleaned = path.replace('\\', '/')
            return cleaned.split('/')
                .filter { it.isNotEmpty() && it != "." }
                .joinToString("/")
        }

        private fun extractHrefPath(rawHref: String): Pair<String, Boolean> {
            val trimmed = rawHref.trim()
            val pathPart = if (trimmed.contains("://")) {
                runCatching { URI(trimmed).rawPath }.getOrNull()
                    ?: trimmed.substringAfter("://").substringAfter('/', "")
                        .let { "/$it" }
            } else {
                trimmed
            }.substringBefore('#').substringBefore('?')
            val endsWithSlash = pathPart.endsWith('/')
            val decoded = percentDecodePath(pathPart)
            return decoded to endsWithSlash
        }

        private fun Element.localNameCompat(): String =
            localName?.takeIf { it.isNotEmpty() } ?: tagName.substringAfter(':')

        private fun Element.childElements(): List<Element> {
            val result = ArrayList<Element>(childNodes.length)
            for (i in 0 until childNodes.length) {
                val node = childNodes.item(i)
                if (node.nodeType == Node.ELEMENT_NODE) {
                    result.add(node as Element)
                }
            }
            return result
        }

        private fun Element.firstChildByLocalName(name: String): Element? =
            childElements().firstOrNull { it.localNameCompat().equals(name, ignoreCase = true) }

        fun parseContentRangeTotal(header: String?): Long {
            if (header.isNullOrBlank()) return -1L
            val totalPart = header.substringAfterLast('/', "").trim()
            if (totalPart.isEmpty() || totalPart == "*") return -1L
            return totalPart.toLongOrNull()?.takeIf { it >= 0L } ?: -1L
        }

        internal fun parseContentRangeEnd(header: String?): Long {
            if (header.isNullOrBlank()) return -1L
            val rangePart = header.substringAfter(' ', "").substringBefore('/', "").trim()
            val endPart = rangePart.substringAfter('-', "").trim()
            return endPart.toLongOrNull()?.takeIf { it >= 0L } ?: -1L
        }

        fun parseHttpDate(raw: String?): Long {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return 0L
            runCatching {
                return ZonedDateTime.parse(text, DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli().coerceAtLeast(0L)
            }
            runCatching {
                return Instant.parse(text).toEpochMilli().coerceAtLeast(0L)
            }
            runCatching {
                return ZonedDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME)
                    .toInstant().toEpochMilli().coerceAtLeast(0L)
            }
            val patterns = arrayOf(
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEEE, dd-MMM-yy HH:mm:ss zzz",
                "EEE MMM d HH:mm:ss yyyy",
            )
            for (pattern in patterns) {
                val parsed = runCatching {
                    SimpleDateFormat(pattern, Locale.US).apply {
                        timeZone = TimeZone.getTimeZone("GMT")
                    }.parse(text)?.time
                }.getOrNull()
                if (parsed != null && parsed >= 0L) return parsed
            }
            return 0L
        }

        private val STATUS_200_REGEX = Regex("""\b200\b""")

        /**
         * Parses a WebDAV PROPFIND multistatus XML response into directory entries,
         * excluding the queried directory itself.
         */
        fun parsePropfindXml(
            xmlBytes: ByteArray,
            requestPaths: Set<String>,
        ): List<WebDavEntry> {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { isExpandEntityReferences = false }
            }
            val doc = factory.newDocumentBuilder().parse(InputSource(ByteArrayInputStream(xmlBytes)))
            val root = doc.documentElement ?: return emptyList()

            val selfNormPaths = requestPaths.mapTo(mutableSetOf()) { normalizeDecodedPath(percentDecodePath(it)) }
            val responses = root.childElements().filter {
                it.localNameCompat().equals("response", ignoreCase = true)
            }

            val entries = ArrayList<WebDavEntry>(responses.size)
            val seenNames = HashSet<String>()

            for (resp in responses) {
                val hrefText = resp.firstChildByLocalName("href")?.textContent.orEmpty()
                if (hrefText.isBlank()) continue
                val (decodedHref, endsWithSlash) = extractHrefPath(hrefText)
                val normHref = normalizeDecodedPath(decodedHref)

                if (normHref in selfNormPaths) continue

                val propstats = resp.childElements().filter {
                    it.localNameCompat().equals("propstat", ignoreCase = true)
                }
                var isDir: Boolean? = null
                var size = 0L
                var lastModified = 0L
                var displayName = ""

                val okPropstats = propstats.filter { ps ->
                    val statusText = ps.firstChildByLocalName("status")?.textContent.orEmpty().trim()
                    statusText.isEmpty() || STATUS_200_REGEX.containsMatchIn(statusText)
                }.ifEmpty {
                    // Fallback to direct <prop> child if a server omits <propstat>
                    listOf(resp)
                }

                for (ps in okPropstats) {
                    val prop = ps.firstChildByLocalName("prop") ?: continue
                    prop.firstChildByLocalName("resourcetype")?.let { rt ->
                        val hasCollection = rt.childElements().any {
                            it.localNameCompat().equals("collection", ignoreCase = true)
                        }
                        if (hasCollection) isDir = true else if (isDir == null) isDir = false
                    }
                    prop.firstChildByLocalName("getcontentlength")?.textContent?.trim()
                        ?.toLongOrNull()?.let { len ->
                            if (len >= 0L) size = len
                        }
                    prop.firstChildByLocalName("getlastmodified")?.textContent?.let { rawDate ->
                        val ms = parseHttpDate(rawDate)
                        if (ms > 0L) lastModified = ms
                    }
                    prop.firstChildByLocalName("displayname")?.textContent?.trim()
                        ?.takeIf { it.isNotEmpty() }?.let { dn ->
                            if (displayName.isEmpty()) displayName = dn
                        }
                }

                val finalIsDir = isDir ?: endsWithSlash
                val hrefLeaf = normHref.substringAfterLast('/', normHref).trim()
                val name = hrefLeaf.ifEmpty { displayName }.trim()
                if (name.isEmpty() || name == "." || name == "..") continue
                if (!seenNames.add(name)) continue

                entries.add(
                    WebDavEntry(
                        name = name,
                        isDirectory = finalIsDir,
                        sizeBytes = if (finalIsDir) 0L else size.coerceAtLeast(0L),
                        lastModifiedMs = lastModified.coerceAtLeast(0L),
                        decodedPath = normHref,
                    )
                )
            }
            return entries
        }

        internal fun sameOrigin(url: HttpUrl, config: SmbConnectionConfig): Boolean {
            val expectedScheme = if (config.useHttps) "https" else "http"
            val expectedHost = config.host.trim().removeSurrounding("[", "]")
            return url.scheme.equals(expectedScheme, ignoreCase = true) &&
                url.host.equals(expectedHost, ignoreCase = true) &&
                url.port == config.port
        }

        internal fun parseAuthParams(headerValue: String): Map<String, String> {
            val params = LinkedHashMap<String, String>()
            var i = 0
            val n = headerValue.length
            while (i < n) {
                while (i < n && (headerValue[i].isWhitespace() || headerValue[i] == ',')) i++
                val keyStart = i
                while (i < n && headerValue[i] != '=' && headerValue[i] != ',' && !headerValue[i].isWhitespace()) i++
                if (i >= n || headerValue[i] != '=') break
                val key = headerValue.substring(keyStart, i).trim().lowercase(Locale.US)
                i++ // skip '='
                val value = if (i < n && headerValue[i] == '"') {
                    i++
                    val sb = StringBuilder()
                    while (i < n && headerValue[i] != '"') {
                        if (headerValue[i] == '\\' && i + 1 < n) i++
                        sb.append(headerValue[i++])
                    }
                    if (i < n && headerValue[i] == '"') i++
                    sb.toString()
                } else {
                    val valStart = i
                    while (i < n && headerValue[i] != ',') i++
                    headerValue.substring(valStart, i).trim()
                }
                if (key.isNotEmpty()) params[key] = value
            }
            return params
        }

        internal fun buildDigestAuthorization(
            username: String,
            password: String,
            method: String,
            uriPath: String,
            challengeHeader: String,
            ncValue: Int = 1,
            cnonceOverride: String? = null,
        ): String? {
            val body = challengeHeader.trim()
            if (!body.startsWith("Digest", ignoreCase = true)) return null
            val params = parseAuthParams(body.substring(6))
            val realm = params["realm"] ?: return null
            val nonce = params["nonce"] ?: return null
            val rawAlgorithm = params["algorithm"]?.uppercase(Locale.US) ?: "MD5"
            val hashAlg = when (rawAlgorithm) {
                "SHA-256", "SHA-256-SESS" -> "SHA-256"
                else -> "MD5"
            }
            val isSess = rawAlgorithm.endsWith("-SESS")
            val qopRaw = params["qop"]
            val qopTokens = qopRaw?.split(',')?.map { it.trim().lowercase(Locale.US) }.orEmpty()
            val selectedQop = if ("auth" in qopTokens) "auth" else null

            fun hashHex(input: String): String {
                val digest = MessageDigest.getInstance(hashAlg).digest(input.toByteArray(Charsets.UTF_8))
                return buildString(digest.size * 2) {
                    for (b in digest) {
                        append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
                    }
                }
            }

            val cnonce = cnonceOverride ?: ByteArray(8).also { secureRandom.nextBytes(it) }
                .joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
            val nc = String.format(Locale.US, "%08x", ncValue)

            var ha1 = hashHex("$username:$realm:$password")
            if (isSess) {
                ha1 = hashHex("$ha1:$nonce:$cnonce")
            }
            val ha2 = hashHex("$method:$uriPath")
            val responseHash = if (selectedQop != null) {
                hashHex("$ha1:$nonce:$nc:$cnonce:$selectedQop:$ha2")
            } else {
                hashHex("$ha1:$nonce:$ha2")
            }

            return buildString {
                append("Digest username=\"${escapeQuoted(username)}\", ")
                append("realm=\"${escapeQuoted(realm)}\", ")
                append("nonce=\"${escapeQuoted(nonce)}\", ")
                append("uri=\"${escapeQuoted(uriPath)}\", ")
                if (params["algorithm"] != null) {
                    append("algorithm=$rawAlgorithm, ")
                }
                if (selectedQop != null) {
                    append("qop=$selectedQop, nc=$nc, cnonce=\"$cnonce\", ")
                }
                append("response=\"$responseHash\"")
                params["opaque"]?.let { opaque ->
                    append(", opaque=\"${escapeQuoted(opaque)}\"")
                }
            }
        }

        private fun escapeQuoted(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"")
    }

    private data class DigestState(
        val challengeHeader: String,
        val nc: AtomicInteger = AtomicInteger(1),
    )

    private data class ClientEntry(
        val config: SmbConnectionConfig,
        val client: OkHttpClient,
        val digestState: AtomicReference<DigestState?> = AtomicReference(null),
    )

    private val baseClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .build()
    }

    private val configRegistry = ConcurrentHashMap<String, SmbConnectionConfig>()
    private val clients = ConcurrentHashMap<String, ClientEntry>()

    private val readGate = RemoteReadGate()

    fun registerConfigs(configs: List<SmbConnectionConfig>) {
        val davConfigs = configs.filter { it.protocol == RemoteProtocol.WEBDAV }
        val davIds = davConfigs.mapTo(mutableSetOf()) { it.id }
        val staleIds = configRegistry.keys.filterNot { it in davIds }
        staleIds.forEach { closeConnection(it) }
        configRegistry.keys.retainAll(davIds)
        davConfigs.forEach { cfg ->
            val prev = configRegistry.put(cfg.id, cfg)
            if (prev != null && prev != cfg) {
                closeConnection(cfg.id)
            }
        }
    }

    fun getConfig(connectionId: String): SmbConnectionConfig? = configRegistry[connectionId]

    fun resetSessions() {
        clients.keys.toList().forEach(::closeConnection)
        baseClient.connectionPool.evictAll()
    }

    fun closeConnection(connectionId: String) {
        clients.remove(connectionId)
        for (call in baseClient.dispatcher.queuedCalls()) {
            if (call.request().tag() == connectionId) call.cancel()
        }
        for (call in baseClient.dispatcher.runningCalls()) {
            if (call.request().tag() == connectionId) call.cancel()
        }
    }

    private fun hasCredentials(config: SmbConnectionConfig): Boolean =
        !config.anonymous && (config.username.isNotBlank() || config.password.isNotEmpty())

    private fun createClientEntry(config: SmbConnectionConfig): ClientEntry {
        val digestState = AtomicReference<DigestState?>(null)
        val sameOriginAuthInterceptor = Interceptor { chain ->
            val req = chain.request()
            if (!hasCredentials(config) || !sameOrigin(req.url, config) || req.header("Authorization") != null) {
                return@Interceptor chain.proceed(req)
            }
            val ds = digestState.get()
            val authHeader = if (ds != null) {
                val uriPath = req.url.encodedPath + (req.url.encodedQuery?.let { "?$it" }.orEmpty())
                buildDigestAuthorization(
                    username = config.username,
                    password = config.password,
                    method = req.method,
                    uriPath = uriPath,
                    challengeHeader = ds.challengeHeader,
                    ncValue = ds.nc.getAndIncrement(),
                )
            } else {
                null
            }
            val nextReq = if (authHeader != null) {
                req.newBuilder().header("Authorization", authHeader).build()
            } else {
                req
            }
            chain.proceed(nextReq)
        }

        val authenticator = Authenticator { _: Route?, response: Response ->
            if (!hasCredentials(config) || !sameOrigin(response.request.url, config)) {
                return@Authenticator null
            }
            // Prevent infinite retry loops
            if (responseCount(response) >= 2) return@Authenticator null

            val priorAuth = response.request.header("Authorization")
            val challenges = response.headers("WWW-Authenticate")
            val digestChallenge = challenges.firstOrNull { it.trimStart().startsWith("Digest", ignoreCase = true) }
            if (digestChallenge != null) {
                val params = parseAuthParams(digestChallenge.trim().substring(6))
                val isStale = params["stale"].equals("true", ignoreCase = true)
                if (priorAuth != null && priorAuth.startsWith("Digest", ignoreCase = true) && !isStale) {
                    return@Authenticator null
                }
                val newState = DigestState(digestChallenge)
                digestState.set(newState)
                val uriPath = response.request.url.encodedPath +
                    (response.request.url.encodedQuery?.let { "?$it" }.orEmpty())
                val header = buildDigestAuthorization(
                    username = config.username,
                    password = config.password,
                    method = response.request.method,
                    uriPath = uriPath,
                    challengeHeader = digestChallenge,
                    ncValue = newState.nc.getAndIncrement(),
                ) ?: return@Authenticator null
                return@Authenticator response.request.newBuilder()
                    .header("Authorization", header)
                    .build()
            }

            if (priorAuth != null) return@Authenticator null
            val basicChallenge = challenges.firstOrNull { it.trimStart().startsWith("Basic", ignoreCase = true) }
            if (basicChallenge != null) {
                return@Authenticator response.request.newBuilder()
                    .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
                    .build()
            }
            null
        }

        val client = baseClient.newBuilder()
            .addNetworkInterceptor(sameOriginAuthInterceptor)
            .authenticator(authenticator)
            .build()
        return ClientEntry(config = config, client = client, digestState = digestState)
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            if (prior.code == 401) count++
            prior = prior.priorResponse
        }
        return count
    }

    private fun clientFor(config: SmbConnectionConfig, cached: Boolean = true): OkHttpClient {
        if (!cached) {
            return createClientEntry(config).client
        }
        val existing = clients[config.id]
        if (existing != null && existing.config == config) {
            return existing.client
        }
        val created = createClientEntry(config)
        clients[config.id] = created
        return created.client
    }

    private fun requestBuilder(config: SmbConnectionConfig, url: HttpUrl): Request.Builder =
        Request.Builder()
            .url(url)
            .tag(config.id)
            .header("User-Agent", "OrigamiFiles/WebDAV")
            .header("Accept-Encoding", "identity")

    private fun executePropfind(
        config: SmbConnectionConfig,
        relativePath: String,
        cachedClient: Boolean = true,
    ): List<WebDavEntry> {
        val url = buildUrl(config, relativePath, isDirectory = true)
        val req = requestBuilder(config, url)
            .method("PROPFIND", PROPFIND_BODY.toRequestBody(XML_MEDIA_TYPE))
            .header("Depth", "1")
            .build()
        clientFor(config, cached = cachedClient).newCall(req).execute().use { resp ->
            val code = resp.code
            if (code !in 200..299) {
                throw WebDavHttpException(code, httpStatusMessage(code))
            }
            val bodyBytes = resp.body?.bytes() ?: ByteArray(0)
            check(bodyBytes.isNotEmpty()) { AppStrings.get(R.string.err_empty_response_body) }
            val selfPaths = setOf(url.encodedPath, resp.request.url.encodedPath)
            return parsePropfindXml(bodyBytes, selfPaths)
        }
    }

    override suspend fun testConnection(config: SmbConnectionConfig): Result<Int> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            executePropfind(config, "", cachedClient = false).size
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun listDirectory(
        config: SmbConnectionConfig,
        remotePath: String,
        showHidden: Boolean,
        sortField: SortField,
        sortAscending: Boolean,
        smartNumericSort: Boolean,
    ): Result<List<FileItem>> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val normalized = SmbPathUtils.normalize(remotePath)
            val entries = executePropfind(config, normalized)
            val items = entries
                .filter { showHidden || !it.name.startsWith(".") }
                .map { entry ->
                    val relPath = SmbPathUtils.childPath(normalized, entry.name)
                    FileItem(
                        path = SmbPathUtils.displayUri(RemoteProtocol.WEBDAV, config.id, relPath),
                        name = entry.name,
                        isDirectory = entry.isDirectory,
                        sizeBytes = if (entry.isDirectory) 0L else entry.sizeBytes,
                        lastModifiedMs = entry.lastModifiedMs,
                        category = FileCategory.fromFileName(entry.name, entry.isDirectory),
                        isRemoteSmb = true,
                        remoteProtocol = RemoteProtocol.WEBDAV,
                        remoteSource = config.cacheSource,
                        smbConnectionId = config.id,
                        smbRelativePath = relPath,
                    )
                }
            FileSorter.sort(items, sortField, sortAscending, smartNumericSort).items
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun downloadToLocal(
        config: SmbConnectionConfig,
        remotePath: String,
        destFile: File,
        onBytes: (Long) -> Unit,
        isCancelled: () -> Boolean,
    ): Result<File> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val url = buildUrl(config, remotePath, isDirectory = false)
            destFile.parentFile?.mkdirs()
            val req = requestBuilder(config, url).get().build()
            val call = clientFor(config).newCall(req)
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
                val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                body.byteStream().use { input ->
                    BufferedOutputStream(FileOutputStream(destFile), 256 * 1024).use { output ->
                        val buf = ByteArray(256 * 1024)
                        while (!isCancelled()) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            onBytes(read.toLong())
                        }
                        if (isCancelled()) {
                            call.cancel()
                        }
                    }
                }
            }
            if (isCancelled()) throw kotlinx.coroutines.CancellationException()
            destFile
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun <T : Any> readImageThumbnailOrFull(
        connectionId: String,
        remotePath: String,
        version: String,
        maxHeaderBytes: Int,
        maxFullBytes: Int,
        tryDecodeHeader: (ByteArray) -> T?,
        decodeFull: (ByteArray) -> T?,
    ): Result<T> = withContext(Dispatchers.IO) {
        readGate.read(SmbReadPriority.THUMBNAIL) {
            catchingUnlessCancelled {
                val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val url = buildUrl(config, remotePath, isDirectory = false)
                val req = requestBuilder(config, url).get().build()
                val call = clientFor(config).newCall(req)
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                    }
                    val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                    val input = body.byteStream()
                    val headerOut = ByteArrayOutputStream(maxHeaderBytes)
                    val headerBuf = ByteArray(16 * 1024)
                    while (headerOut.size() < maxHeaderBytes) {
                        currentCoroutineContext().ensureActive()
                        val toRead = minOf(headerBuf.size, maxHeaderBytes - headerOut.size())
                        val read = input.read(headerBuf, 0, toRead)
                        if (read <= 0) break
                        headerOut.write(headerBuf, 0, read)
                    }
                    val headerBytes = headerOut.toByteArray()
                    currentCoroutineContext().ensureActive()
                    val headerThumb = tryDecodeHeader(headerBytes)
                    if (headerThumb != null) {
                        call.cancel()
                        return@catchingUnlessCancelled headerThumb
                    }

                    val expectedLen = body.contentLength()
                    if (expectedLen > maxFullBytes.toLong()) {
                        call.cancel()
                        error(AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024)))
                    }

                    val out = ByteArrayOutputStream(maxOf(headerBytes.size, 256 * 1024))
                    out.write(headerBytes)
                    val buf = ByteArray(256 * 1024)
                    var total = headerBytes.size
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        readGate.awaitIdle()
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxFullBytes) {
                            call.cancel()
                            error(AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024)))
                        }
                        out.write(buf, 0, read)
                    }
                    currentCoroutineContext().ensureActive()
                    decodeFull(out.toByteArray()) ?: error(AppStrings.get(R.string.err_thumb_decode))
                }
            }
        }
    }

    override suspend fun readFileBytesInMemory(
        connectionId: String,
        remotePath: String,
        version: String,
        maxBytes: Int,
        priority: SmbReadPriority,
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        readGate.read(priority) {
            catchingUnlessCancelled {
                val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val url = buildUrl(config, remotePath, isDirectory = false)
                val req = requestBuilder(config, url).get().build()
                val call = clientFor(config).newCall(req)
                call.execute().use { resp ->
                    if (!resp.isSuccessful) {
                        throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                    }
                    val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                    val expectedLen = body.contentLength()
                    if (expectedLen > maxBytes.toLong()) {
                        call.cancel()
                        error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                    }
                    val cap = if (expectedLen > 0L) expectedLen.toInt() else 256 * 1024
                    val out = ByteArrayOutputStream(cap)
                    val buf = ByteArray(256 * 1024)
                    val input = body.byteStream()
                    var total = 0
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        if (priority != SmbReadPriority.HIGH) readGate.awaitIdle()
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            call.cancel()
                            error(AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong())))
                        }
                        out.write(buf, 0, read)
                    }
                    out.toByteArray()
                }
            }
        }
    }

    override fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
    ): RemoteStream {
        val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        return openStream(config, remotePath, offset)
    }

    override fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream =
        openStream(config, remotePath, 0L)

    private fun openStream(config: SmbConnectionConfig, remotePath: String, offset: Long): RemoteStream {
        val url = buildUrl(config, remotePath, isDirectory = false)
        val start = offset.coerceAtLeast(0L)
        val builder = requestBuilder(config, url).get()
        if (start > 0L) {
            builder.header("Range", "bytes=$start-")
        }
        val call = clientFor(config).newCall(builder.build())
        val resp = call.execute()
        try {
            val code = resp.code
            if (code == 416) {
                val total = parseContentRangeTotal(resp.header("Content-Range"))
                resp.close()
                return object : RemoteStream {
                    override val totalLength: Long = total
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = -1
                    override fun close() = Unit
                }
            }
            if (code !in 200..299) {
                throw WebDavHttpException(code, httpStatusMessage(code))
            }
            val body = resp.body ?: throw IOException(AppStrings.get(R.string.err_empty_response_body))
            val totalLength = if (code == 206) {
                parseContentRangeTotal(resp.header("Content-Range")).let { parsed ->
                    if (parsed >= 0L) parsed else {
                        val len = body.contentLength()
                        if (len >= 0L) start + len else -1L
                    }
                }
            } else {
                body.contentLength().takeIf { it >= 0L } ?: -1L
            }

            val input = BufferedInputStream(body.byteStream(), 256 * 1024)
            if (code == 200 && start > 0L) {
                var remaining = start
                val skipBuf = ByteArray(64 * 1024)
                while (remaining > 0L) {
                    val skipped = input.skip(remaining)
                    if (skipped > 0L) {
                        remaining -= skipped
                    } else {
                        val n = input.read(skipBuf, 0, minOf(skipBuf.size.toLong(), remaining).toInt())
                        if (n <= 0) break
                        remaining -= n
                    }
                }
            }
            return object : RemoteStream {
                override val totalLength: Long = totalLength
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                    input.read(buffer, offset, length)
                override fun close() {
                    runCatching { input.close() }
                    runCatching { resp.close() }
                    runCatching { call.cancel() }
                }
            }
        } catch (t: Throwable) {
            runCatching { resp.close() }
            runCatching { call.cancel() }
            throw t
        }
    }

    override fun openProbeStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
        chunkCache: ChunkBlockCache?,
    ): RemoteStream = openBlockingStreamAt(connectionId, remotePath, offset)

    override fun openRandomAccessProbe(
        connectionId: String,
        remotePath: String,
        knownLength: Long,
    ): RemoteRandomAccessHandle {
        val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        val url = buildUrl(config, remotePath, isDirectory = false)
        val client = clientFor(config)
        return object : RemoteRandomAccessHandle {
            private var resolvedLength: Long = knownLength
            private var activeCall: Call? = null
            private var activeResp: Response? = null
            private var activeInput: InputStream? = null
            private var pos: Long = 0L
            private var rangeEndInclusive: Long = -1L

            private fun closeActive() {
                runCatching { activeInput?.close() }
                runCatching { activeResp?.close() }
                runCatching { activeCall?.cancel() }
                activeInput = null
                activeResp = null
                activeCall = null
                rangeEndInclusive = -1L
            }

            override val totalLength: Long
                get() {
                    if (resolvedLength <= 0L) {
                        val headReq = requestBuilder(config, url).head().build()
                        runCatching {
                            client.newCall(headReq).execute().use { resp ->
                                if (resp.isSuccessful) {
                                    resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L }?.let {
                                        resolvedLength = it
                                    }
                                }
                            }
                        }
                        if (resolvedLength <= 0L) {
                            val probeReq = requestBuilder(config, url)
                                .get()
                                .header("Range", "bytes=0-0")
                                .build()
                            client.newCall(probeReq).execute().use { resp ->
                                if (!resp.isSuccessful) return@use
                                val parsed = parseContentRangeTotal(resp.header("Content-Range"))
                                if (parsed > 0L) {
                                    resolvedLength = parsed
                                } else if (resp.code == 200) {
                                    resp.body?.contentLength()?.takeIf { it > 0L }?.let {
                                        resolvedLength = it
                                    }
                                }
                            }
                        }
                    }
                    return resolvedLength
                }

            override fun readAt(offset: Long, buffer: ByteArray, destOffset: Int, length: Int): Int {
                if (length <= 0) return 0
                val start = offset.coerceAtLeast(0L)
                if (resolvedLength > 0L && start >= resolvedLength) return -1

                val canReuse = activeInput != null && pos == start &&
                    (rangeEndInclusive < 0L || start <= rangeEndInclusive)
                if (!canReuse) {
                    closeActive()
                    val window = maxOf(length, PROBE_WINDOW_BYTES).toLong()
                    val desiredEnd = if (resolvedLength > 0L) {
                        minOf(resolvedLength - 1L, start + window - 1L)
                    } else {
                        start + window - 1L
                    }
                    val req = requestBuilder(config, url)
                        .get()
                        .header("Range", "bytes=$start-$desiredEnd")
                        .build()
                    val call = client.newCall(req)
                    val resp = call.execute()
                    val code = resp.code
                    if (code == 416) {
                        val total = parseContentRangeTotal(resp.header("Content-Range"))
                        if (total >= 0L) resolvedLength = total
                        resp.close()
                        call.cancel()
                        return -1
                    }
                    if (code !in 200..299) {
                        resp.close()
                        call.cancel()
                        throw WebDavHttpException(code, httpStatusMessage(code))
                    }
                    val body = resp.body
                    if (body == null) {
                        resp.close()
                        call.cancel()
                        return -1
                    }
                    val stream = BufferedInputStream(body.byteStream(), 64 * 1024)
                    if (code == 206) {
                        val contentRange = resp.header("Content-Range")
                        parseContentRangeTotal(contentRange).takeIf { it >= 0L }?.let {
                            resolvedLength = it
                        }
                        val actualEnd = parseContentRangeEnd(contentRange)
                        rangeEndInclusive = if (actualEnd >= start) actualEnd else desiredEnd
                    } else {
                        body.contentLength().takeIf { it >= 0L }?.let { resolvedLength = it }
                        rangeEndInclusive = -1L
                        try {
                            var toSkip = start
                            val skipBuf = ByteArray(16 * 1024)
                            while (toSkip > 0L) {
                                val skipped = stream.skip(toSkip)
                                if (skipped > 0L) {
                                    toSkip -= skipped
                                } else {
                                    val n = stream.read(skipBuf, 0, minOf(skipBuf.size.toLong(), toSkip).toInt())
                                    if (n <= 0) break
                                    toSkip -= n
                                }
                            }
                        } catch (e: Throwable) {
                            resp.close()
                            throw e
                        }
                    }
                    activeCall = call
                    activeResp = resp
                    activeInput = stream
                    pos = start
                }

                val maxRead = if (rangeEndInclusive >= 0L) {
                    minOf(length.toLong(), rangeEndInclusive - pos + 1L).toInt()
                } else {
                    length
                }
                val n = activeInput!!.read(buffer, destOffset, maxRead)
                if (n > 0) {
                    pos += n
                } else {
                    closeActive()
                }
                return n
            }

            override fun close() {
                closeActive()
            }
        }
    }

    override suspend fun upload(
        config: SmbConnectionConfig,
        remotePath: String,
        size: Long,
        write: (java.io.OutputStream) -> Unit,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val body = object : okhttp3.RequestBody() {
                override fun contentType() = "application/octet-stream".toMediaType()
                override fun contentLength() = size
                // Permit a challenge or stale socket retry, but never loop replaying a failing source.
                private var attempts = 0
                override fun isOneShot() = attempts >= 2
                override fun writeTo(sink: okio.BufferedSink) {
                    attempts++
                    write(sink.outputStream())
                }
            }
            val req = requestBuilder(config, buildUrl(config, remotePath))
                .header("If-None-Match", "*").put(body).build()
            clientFor(config).newCall(req).execute().use { resp ->
                if (resp.code !in listOf(200, 201, 204)) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
            }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val config = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
            val url = buildUrl(config, remotePath, isDirectory = false)
            val body = content.toByteArray(Charsets.UTF_8).toRequestBody(TEXT_MEDIA_TYPE)
            val req = requestBuilder(config, url).put(body).build()
            clientFor(config).newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
            }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            require(name.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val relPath = SmbPathUtils.childPath(parentRelativePath, name.trim())
            val url = buildUrl(config, relPath, isDirectory = true)
            val req = requestBuilder(config, url).method("MKCOL", EMPTY_BODY).build()
            clientFor(config).newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
            }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            require(name.isNotBlank()) { AppStrings.get(R.string.err_empty_name) }
            val relPath = SmbPathUtils.childPath(parentRelativePath, name.trim())
            val url = buildUrl(config, relPath, isDirectory = false)
            val req = requestBuilder(config, url).header("If-None-Match", "*").put(EMPTY_BODY).build()
            clientFor(config).newCall(req).execute().use { resp ->
                if (resp.code !in 200..299) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
            }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun move(
        config: SmbConnectionConfig,
        relativePath: String,
        destinationPath: String,
        isDirectory: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            val srcUrl = buildUrl(config, relativePath, isDirectory = isDirectory)
            val destUrl = buildUrl(config, destinationPath, isDirectory = isDirectory)
            val req = requestBuilder(config, srcUrl)
                .method("MOVE", null)
                .header("Destination", destUrl.toString())
                .header("Overwrite", "F")
                .build()
            clientFor(config).newCall(req).execute().use { resp ->
                if (resp.code !in listOf(200, 201, 204)) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
            }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
        recursive: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            // WebDAV DELETE on a collection is recursive even without a Depth header.
            if (isDirectory && !recursive) {
                check(executePropfind(config, relativePath).isEmpty()) { AppStrings.get(R.string.err_source_changed, relativePath) }
            }
            val url = buildUrl(config, relativePath, isDirectory = isDirectory)
            val req = requestBuilder(config, url).delete().build()
            clientFor(config).newCall(req).execute().use { resp ->
                if (resp.code !in listOf(200, 201, 204)) {
                    throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
                }
            }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }
}
