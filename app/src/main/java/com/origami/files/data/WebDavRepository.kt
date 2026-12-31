package com.origami.files.data

import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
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
import java.util.LinkedHashMap
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Authenticator
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route
import okio.BufferedSink
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource

data class WebDavEntry(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val decodedPath: String,
)

class WebDavHttpException(val code: Int, override val message: String) : IOException(message)

class WebDavRepository internal constructor(client: OkHttpClient? = null) : RemoteFileRepository {
    companion object {
        private val XML_MEDIA_TYPE = "application/xml; charset=utf-8".toMediaType()
        private val TEXT_MEDIA_TYPE = "text/plain; charset=utf-8".toMediaType()
        private val EMPTY_BODY = ByteArray(0).toRequestBody(null)
        private val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:displayname/></d:prop></d:propfind>"""
            .toByteArray(Charsets.UTF_8)
        private val RFC_1123_FMT: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
        private val ISO_OFFSET_FMT: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME
        private val LEGACY_DATE_FMTS = ThreadLocal.withInitial {
            arrayOf(
                "EEE, dd MMM yyyy HH:mm:ss zzz",
                "EEEE, dd-MMM-yy HH:mm:ss zzz",
                "EEE MMM d HH:mm:ss yyyy",
            ).map { SimpleDateFormat(it, Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") } }
        }
        private val STATUS_200_REGEX = Regex("""\b200\b""")
        private val OK_WRITE_CODES = setOf(200, 201, 204)
        private const val PROBE_WINDOW_BYTES = 256 * 1024
        private val secureRandom = SecureRandom()

        fun friendlyWebDavError(t: Throwable): String {
            if (t is WebDavHttpException) return httpStatusMessage(t.code)
            return when {
                t is UnknownHostException || t.cause is UnknownHostException ->
                    AppStrings.get(R.string.err_host_not_found)
                t is ConnectException || t.cause is ConnectException ->
                    AppStrings.get(R.string.err_conn_refused_webdav)
                t is SocketTimeoutException || t.cause is SocketTimeoutException ->
                    AppStrings.get(R.string.err_conn_timeout)
                t is SSLException || t.cause is SSLException ->
                    AppStrings.get(R.string.err_tls_handshake)
                !t.message.isNullOrBlank() -> t.message.orEmpty()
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
            val combined = listOf(
                SmbPathUtils.normalize(config.shareName),
                SmbPathUtils.normalize(relativePath),
            ).filter { it.isNotEmpty() }.joinToString("/")
            return HttpUrl.Builder()
                .scheme(if (config.useHttps) "https" else "http")
                .host(config.host.trim().removeSurrounding("[", "]"))
                .port(config.port)
                .apply {
                    if (combined.isNotEmpty()) {
                        combined.split('/').filter { it.isNotEmpty() }.forEach(::addPathSegment)
                        if (isDirectory) addPathSegment("")
                    }
                }
                .build()
        }

        /** Decodes RFC 3986 percent-encoding using UTF-8 without converting `+` to spaces. */
        fun percentDecodePath(raw: String): String {
            if ('%' !in raw) return raw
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
                out.write(c.toString().toByteArray(Charsets.UTF_8))
                i++
            }
            return out.toString(Charsets.UTF_8.name())
        }

        internal fun normalizeDecodedPath(path: String): String =
            path.replace('\\', '/').split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/")

        private fun extractHrefPath(rawHref: String): Pair<String, Boolean> {
            val trimmed = rawHref.trim()
            val pathPart = (
                if ("://" in trimmed) {
                    runCatching { URI(trimmed).rawPath }.getOrNull()
                        ?: "/${trimmed.substringAfter("://").substringAfter('/', "")}"
                } else {
                    trimmed
                }
                ).substringBefore('#').substringBefore('?')
            return percentDecodePath(pathPart) to pathPart.endsWith('/')
        }

        private fun Element.localNameCompat(): String =
            localName?.takeIf { it.isNotEmpty() } ?: tagName.substringAfter(':')

        private fun Element.childElements(): List<Element> =
            (0 until childNodes.length).mapNotNull {
                childNodes.item(it).takeIf { n -> n.nodeType == Node.ELEMENT_NODE } as? Element
            }

        private fun Element.firstChildByLocalName(name: String): Element? =
            childElements().firstOrNull { it.localNameCompat().equals(name, true) }

        fun parseContentRangeTotal(header: String?): Long =
            header?.substringAfterLast('/', "")
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "*" }
                ?.toLongOrNull()
                ?.takeIf { it >= 0L } ?: -1L

        internal fun parseContentRangeEnd(header: String?): Long =
            header?.substringAfter(' ', "")
                ?.substringBefore('/', "")
                ?.substringAfter('-', "")
                ?.trim()
                ?.toLongOrNull()
                ?.takeIf { it >= 0L } ?: -1L

        fun parseHttpDate(raw: String?): Long {
            val text = raw?.trim().orEmpty()
            if (text.isEmpty()) return 0L
            runCatching {
                return ZonedDateTime.parse(text, RFC_1123_FMT).toInstant().toEpochMilli().coerceAtLeast(0L)
            }
            runCatching { return Instant.parse(text).toEpochMilli().coerceAtLeast(0L) }
            runCatching {
                return ZonedDateTime.parse(text, ISO_OFFSET_FMT).toInstant().toEpochMilli().coerceAtLeast(0L)
            }
            for (fmt in LEGACY_DATE_FMTS.get() ?: emptyList()) {
                runCatching { fmt.parse(text)?.time }.getOrNull()?.takeIf { it >= 0L }?.let { return it }
            }
            return 0L
        }

        fun parsePropfindXml(xmlBytes: ByteArray, requestPaths: Set<String>): List<WebDavEntry> {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { isExpandEntityReferences = false }
            }
            val root = factory.newDocumentBuilder()
                .parse(InputSource(ByteArrayInputStream(xmlBytes)))
                .documentElement ?: return emptyList()
            val selfNormPaths = requestPaths.mapTo(mutableSetOf()) {
                normalizeDecodedPath(percentDecodePath(it))
            }
            val seen = HashSet<String>()
            return buildList {
                for (resp in root.childElements().filter { it.localNameCompat().equals("response", true) }) {
                    val href = resp.firstChildByLocalName("href")?.textContent.orEmpty().ifBlank { continue }
                    val (decodedHref, endsWithSlash) = extractHrefPath(href)
                    val normHref = normalizeDecodedPath(decodedHref)
                    if (normHref in selfNormPaths) continue
                    var isDir: Boolean? = null
                    var size = 0L
                    var lastModified = 0L
                    var displayName = ""
                    val okPropstats = resp.childElements()
                        .filter { it.localNameCompat().equals("propstat", true) }
                        .filter { ps ->
                            val st = ps.firstChildByLocalName("status")?.textContent.orEmpty().trim()
                            st.isEmpty() || STATUS_200_REGEX.containsMatchIn(st)
                        }
                        .ifEmpty { listOf(resp) }
                    for (ps in okPropstats) {
                        val prop = ps.firstChildByLocalName("prop") ?: continue
                        prop.firstChildByLocalName("resourcetype")?.let { rt ->
                            val isCollection = rt.childElements().any {
                                it.localNameCompat().equals("collection", true)
                            }
                            if (isCollection) isDir = true else if (isDir == null) isDir = false
                        }
                        prop.firstChildByLocalName("getcontentlength")?.textContent?.trim()
                            ?.toLongOrNull()?.takeIf { it >= 0L }?.let { size = it }
                        prop.firstChildByLocalName("getlastmodified")?.textContent?.let { rawDate ->
                            parseHttpDate(rawDate).takeIf { ms -> ms > 0L }?.let { ms -> lastModified = ms }
                        }
                        prop.firstChildByLocalName("displayname")?.textContent
                            ?.takeIf { it.isNotEmpty() && displayName.isEmpty() }
                            ?.let { displayName = it }
                    }
                    val finalIsDir = isDir ?: endsWithSlash
                    val name = normHref.substringAfterLast('/').ifEmpty { displayName }
                    if (!validLeaf(name) || !seen.add(name)) continue
                    add(
                        WebDavEntry(
                            name = name,
                            isDirectory = finalIsDir,
                            sizeBytes = if (finalIsDir) 0L else size.coerceAtLeast(0L),
                            lastModifiedMs = lastModified.coerceAtLeast(0L),
                            decodedPath = normHref,
                        ),
                    )
                }
            }
        }

        internal fun sameOrigin(url: HttpUrl, config: SmbConnectionConfig): Boolean =
            url.scheme.equals(if (config.useHttps) "https" else "http", true) &&
                url.host.equals(config.host.trim().removeSurrounding("[", "]"), true) &&
                url.port == config.port

        internal fun canAuthenticate(url: HttpUrl, config: SmbConnectionConfig): Boolean =
            url.isHttps && sameOrigin(url, config) && !config.anonymous &&
                (config.username.isNotBlank() || config.password.isNotEmpty())

        internal fun parseAuthParams(headerValue: String): Map<String, String> {
            val params = LinkedHashMap<String, String>()
            var i = 0
            val n = headerValue.length
            while (i < n) {
                while (i < n && (headerValue[i].isWhitespace() || headerValue[i] == ',')) i++
                val ks = i
                while (i < n && headerValue[i] != '=' && headerValue[i] != ',' && !headerValue[i].isWhitespace()) {
                    i++
                }
                if (i >= n || headerValue[i] != '=') break
                val key = headerValue.substring(ks, i++).trim().lowercase(Locale.US)
                val value = if (i < n && headerValue[i] == '"') {
                    i++
                    buildString {
                        while (i < n && headerValue[i] != '"') {
                            if (headerValue[i] == '\\' && i + 1 < n) i++
                            append(headerValue[i++])
                        }
                        if (i < n && headerValue[i] == '"') i++
                    }
                } else {
                    val vs = i
                    while (i < n && headerValue[i] != ',') i++
                    headerValue.substring(vs, i).trim()
                }
                if (key.isNotEmpty()) params[key] = value
            }
            return params
        }

        private fun escapeQuoted(value: String): String =
            value.replace("\\", "\\\\").replace("\"", "\\\"")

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
            if (!body.startsWith("Digest", true)) return null
            val params = parseAuthParams(body.substring(6))
            val realm = params["realm"] ?: return null
            val nonce = params["nonce"] ?: return null
            val rawAlg = params["algorithm"]?.uppercase(Locale.US) ?: "MD5"
            val hashAlg = if (rawAlg == "SHA-256" || rawAlg == "SHA-256-SESS") "SHA-256" else "MD5"
            val selectedQop = params["qop"]?.split(',')
                ?.any { it.trim().equals("auth", true) }
                ?.let { if (it) "auth" else null }

            fun hashHex(s: String): String {
                val bytes = s.toByteArray(Charsets.UTF_8)
                return if (hashAlg == "SHA-256") {
                    AtomicPersistence.sha256Hex(bytes)
                } else {
                    MessageDigest.getInstance("MD5").digest(bytes)
                        .joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
                }
            }

            val cnonce = cnonceOverride ?: ByteArray(8)
                .also(secureRandom::nextBytes)
                .joinToString("") { "%02x".format(Locale.US, it.toInt() and 0xFF) }
            val nc = "%08x".format(Locale.US, ncValue)
            val ha1Base = hashHex("$username:$realm:$password")
            val ha1 = if (rawAlg.endsWith("-SESS")) hashHex("$ha1Base:$nonce:$cnonce") else ha1Base
            val ha2 = hashHex("$method:$uriPath")
            val respHash = if (selectedQop != null) {
                hashHex("$ha1:$nonce:$nc:$cnonce:$selectedQop:$ha2")
            } else {
                hashHex("$ha1:$nonce:$ha2")
            }
            return buildString {
                append(
                    "Digest username=\"${escapeQuoted(username)}\", " +
                        "realm=\"${escapeQuoted(realm)}\", " +
                        "nonce=\"${escapeQuoted(nonce)}\", " +
                        "uri=\"${escapeQuoted(uriPath)}\", ",
                )
                if (params["algorithm"] != null) append("algorithm=$rawAlg, ")
                if (selectedQop != null) append("qop=$selectedQop, nc=$nc, cnonce=\"$cnonce\", ")
                append("response=\"$respHash\"")
                params["opaque"]?.let { append(", opaque=\"${escapeQuoted(it)}\"") }
            }
        }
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

    private val baseClient by lazy {
        (client?.newBuilder() ?: OkHttpClient.Builder())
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
        val dav = configs.filter { it.protocol == RemoteProtocol.WEBDAV }
        val ids = dav.mapTo(mutableSetOf()) { it.id }
        configRegistry.keys.filterNot { it in ids }.forEach(::closeConnection)
        configRegistry.keys.retainAll(ids)
        dav.forEach { cfg ->
            if (configRegistry.put(cfg.id, cfg)?.let { it != cfg } == true) closeConnection(cfg.id)
        }
    }

    fun getConfig(connectionId: String): SmbConnectionConfig? = configRegistry[connectionId]

    fun resetSessions() {
        clients.keys.toList().forEach(::closeConnection)
        baseClient.connectionPool.evictAll()
    }

    fun closeConnection(connectionId: String) {
        clients.remove(connectionId)
        val calls = baseClient.dispatcher.queuedCalls() + baseClient.dispatcher.runningCalls()
        calls.forEach { if (it.request().tag() == connectionId) it.cancel() }
    }

    private fun reqUriPath(url: HttpUrl) = url.encodedPath + url.encodedQuery?.let { "?$it" }.orEmpty()

    private fun createClientEntry(config: SmbConnectionConfig): ClientEntry {
        val digestState = AtomicReference<DigestState?>(null)
        val authInterceptor = Interceptor { chain ->
            val req = chain.request()
            // Recheck every network hop, including redirected requests and authentication retries.
            if (!canAuthenticate(req.url, config)) {
                return@Interceptor chain.proceed(req.newBuilder().removeHeader("Authorization").build())
            }
            val ds = digestState.get()
            val header = if (ds != null && req.header("Authorization") == null) {
                buildDigestAuthorization(
                    username = config.username,
                    password = config.password,
                    method = req.method,
                    uriPath = reqUriPath(req.url),
                    challengeHeader = ds.challengeHeader,
                    ncValue = ds.nc.getAndIncrement(),
                )
            } else {
                null
            }
            chain.proceed(if (header != null) req.newBuilder().header("Authorization", header).build() else req)
        }
        val authenticator = Authenticator { _: Route?, response: Response ->
            if (!canAuthenticate(response.request.url, config)) {
                return@Authenticator null
            }
            var count = 1
            var p = response.priorResponse
            while (p != null) {
                if (p.code == 401) count++
                p = p.priorResponse
            }
            if (count >= 2) return@Authenticator null
            val priorAuth = response.request.header("Authorization")
            val challenges = response.headers("WWW-Authenticate")
            challenges.firstOrNull { it.trimStart().startsWith("Digest", true) }?.let { ch ->
                val isStale = parseAuthParams(ch.trim().substring(6))["stale"].equals("true", true)
                if (priorAuth?.startsWith("Digest", true) == true && !isStale) return@Authenticator null
                val ns = DigestState(ch).also { digestState.set(it) }
                val header = buildDigestAuthorization(
                    username = config.username,
                    password = config.password,
                    method = response.request.method,
                    uriPath = reqUriPath(response.request.url),
                    challengeHeader = ch,
                    ncValue = ns.nc.getAndIncrement(),
                ) ?: return@Authenticator null
                return@Authenticator response.request.newBuilder().header("Authorization", header).build()
            }
            if (priorAuth == null && challenges.any { it.trimStart().startsWith("Basic", true) }) {
                response.request.newBuilder()
                    .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
                    .build()
            } else {
                null
            }
        }
        val client = baseClient.newBuilder()
            .addNetworkInterceptor(authInterceptor)
            .authenticator(authenticator)
            .build()
        return ClientEntry(config, client, digestState)
    }

    private fun clientFor(config: SmbConnectionConfig, cached: Boolean = true): OkHttpClient {
        // Reject saved HTTP accounts before opening a socket, including uncached connection tests.
        if (!config.useHttps && !config.anonymous) {
            throw IOException(AppStrings.get(R.string.err_webdav_https_required))
        }
        if (!cached) return createClientEntry(config).client
        clients[config.id]?.takeIf { it.config == config }?.let { return it.client }
        return createClientEntry(config).also { clients[config.id] = it }.client
    }

    private fun requestBuilder(config: SmbConnectionConfig, url: HttpUrl): Request.Builder =
        Request.Builder()
            .url(url)
            .tag(config.id)
            .header("User-Agent", "OrigamiFiles/WebDAV")
            .header("Accept-Encoding", "identity")

    private fun checkDav(resp: Response, okCodes: Set<Int>? = null) {
        val failed = if (okCodes == null) !resp.isSuccessful else resp.code !in okCodes
        if (failed) throw WebDavHttpException(resp.code, httpStatusMessage(resp.code))
    }

    private fun skipStreamBytes(input: InputStream, count: Long) {
        var rem = count
        val buf = ByteArray(16 * 1024)
        while (rem > 0L) {
            val s = input.skip(rem)
            if (s > 0L) {
                rem -= s
            } else {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                if (n <= 0) break
                rem -= n
            }
        }
    }

    private suspend fun readCapped(
        input: InputStream,
        maxBytes: Int,
        initialCap: Int,
        awaitIdle: Boolean,
        call: Call,
        seed: ByteArray? = null,
        onExceed: () -> String = {
            AppStrings.get(R.string.err_preview_mem_limit, FileFormatters.formatBytes(maxBytes.toLong()))
        },
    ): ByteArray {
        val out = ByteArrayOutputStream(initialCap)
        var total = seed?.let {
            out.write(it)
            it.size
        } ?: 0
        val buf = ByteArray(RemoteProtocolCommon.TRANSFER_BUFFER_BYTES)
        while (true) {
            currentCoroutineContext().ensureActive()
            if (awaitIdle) readGate.awaitIdle()
            val n = input.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                call.cancel()
                error(onExceed())
            }
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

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
        clientFor(config, cachedClient).newCall(req).execute().use { resp ->
            checkDav(resp)
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            check(bytes.isNotEmpty()) { AppStrings.get(R.string.err_empty_response_body) }
            return parsePropfindXml(bytes, setOf(url.encodedPath, resp.request.url.encodedPath))
        }
    }

    override suspend fun testConnection(config: SmbConnectionConfig): Result<Int> =
        withContext(Dispatchers.IO) {
            catchingUnlessCancelled { executePropfind(config, "", cachedClient = false).size }
                .recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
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
            val norm = SmbPathUtils.normalize(remotePath)
            val items = executePropfind(config, norm).map { e ->
                RemoteProtocolCommon.toRemoteFileItem(
                    config = config,
                    relativePath = SmbPathUtils.childPath(norm, e.name),
                    name = e.name,
                    isDirectory = e.isDirectory,
                    sizeBytes = e.sizeBytes,
                    lastModifiedMs = e.lastModifiedMs,
                ).copy(isRemoteSmb = true, name = e.name)
            }
            RemoteProtocolCommon.sortRemoteEntries(
                entries = items,
                showHidden = showHidden,
                sortField = sortField,
                ascending = sortAscending,
                smartNumericSort = smartNumericSort,
            )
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
            destFile.parentFile?.mkdirs()
            val call = clientFor(config).newCall(
                requestBuilder(config, buildUrl(config, remotePath)).get().build(),
            )
            try {
                call.execute().use { resp ->
                    checkDav(resp)
                    val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                    body.byteStream().use { inp ->
                        RemoteProtocolCommon.copyStreamToFile(
                            input = inp,
                            dest = destFile,
                            onBytes = { n ->
                                if (isCancelled()) {
                                    call.cancel()
                                    throw CancellationException()
                                }
                                onBytes(n)
                            },
                        )
                    }
                }
            } catch (c: CancellationException) {
                call.cancel()
                throw c
            }
            if (isCancelled()) throw CancellationException()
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
                val cfg = configRegistry[connectionId]
                    ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val url = buildUrl(cfg, remotePath)
                val rangeEnd = if (maxHeaderBytes in 1..65535) maxHeaderBytes - 1 else 65535
                val probeCall = clientFor(cfg).newCall(
                    requestBuilder(cfg, url).get().header("Range", "bytes=0-$rangeEnd").build(),
                )
                val limitMsg = { AppStrings.get(R.string.err_thumb_limit, maxFullBytes / (1024 * 1024)) }
                var needRemainderFrom: Int? = null
                val headerBytes: ByteArray
                probeCall.execute().use { resp ->
                    checkDav(resp)
                    val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                    val input = body.byteStream()
                    val headerCap = minOf(maxHeaderBytes, rangeEnd + 1)
                    headerBytes = RemoteProtocolCommon.readBoundedBytes(input, headerCap) ?: ByteArray(0)
                    currentCoroutineContext().ensureActive()
                    tryDecodeHeader(headerBytes)?.let {
                        if (resp.code == 200) probeCall.cancel()
                        return@catchingUnlessCancelled it
                    }
                    if (resp.code == 206) {
                        val total = parseContentRangeTotal(resp.header("Content-Range"))
                        if (total in 0..headerBytes.size.toLong()) {
                            return@catchingUnlessCancelled decodeFull(headerBytes)
                                ?: error(AppStrings.get(R.string.err_thumb_decode))
                        }
                        if (total > maxFullBytes.toLong()) error(limitMsg())
                        needRemainderFrom = headerBytes.size
                    } else {
                        if (body.contentLength() > maxFullBytes.toLong()) {
                            probeCall.cancel()
                            error(limitMsg())
                        }
                        val full = readCapped(
                            input = input,
                            maxBytes = maxFullBytes,
                            initialCap = maxOf(headerBytes.size, RemoteProtocolCommon.THUMB_MAX_BYTES),
                            awaitIdle = true,
                            call = probeCall,
                            seed = headerBytes,
                            onExceed = limitMsg,
                        )
                        currentCoroutineContext().ensureActive()
                        return@catchingUnlessCancelled decodeFull(full)
                            ?: error(AppStrings.get(R.string.err_thumb_decode))
                    }
                }
                val start = checkNotNull(needRemainderFrom) { AppStrings.get(R.string.err_thumb_decode) }
                val fullCall = clientFor(cfg).newCall(
                    requestBuilder(cfg, url).get().header("Range", "bytes=$start-").build(),
                )
                fullCall.execute().use { resp ->
                    checkDav(resp)
                    val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                    val totalLen = if (resp.code == 206) {
                        parseContentRangeTotal(resp.header("Content-Range"))
                    } else {
                        body.contentLength()
                    }
                    if (totalLen > maxFullBytes.toLong()) {
                        fullCall.cancel()
                        error(limitMsg())
                    }
                    val input = body.byteStream()
                    if (resp.code == 200) skipStreamBytes(input, start.toLong())
                    val full = readCapped(
                        input = input,
                        maxBytes = maxFullBytes,
                        initialCap = maxOf(headerBytes.size, RemoteProtocolCommon.THUMB_MAX_BYTES),
                        awaitIdle = true,
                        call = fullCall,
                        seed = headerBytes,
                        onExceed = limitMsg,
                    )
                    currentCoroutineContext().ensureActive()
                    decodeFull(full) ?: error(AppStrings.get(R.string.err_thumb_decode))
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
                val cfg = configRegistry[connectionId]
                    ?: error(AppStrings.get(R.string.err_remote_config_missing))
                val call = clientFor(cfg).newCall(
                    requestBuilder(cfg, buildUrl(cfg, remotePath)).get().build(),
                )
                call.execute().use { resp ->
                    checkDav(resp)
                    val body = resp.body ?: error(AppStrings.get(R.string.err_empty_response_body))
                    val expected = body.contentLength()
                    if (expected > maxBytes.toLong()) {
                        call.cancel()
                        error(
                            AppStrings.get(
                                R.string.err_preview_mem_limit,
                                FileFormatters.formatBytes(maxBytes.toLong()),
                            ),
                        )
                    }
                    readCapped(
                        input = body.byteStream(),
                        maxBytes = maxBytes,
                        initialCap = if (expected > 0L) expected.toInt() else RemoteProtocolCommon.TRANSFER_BUFFER_BYTES,
                        awaitIdle = priority != SmbReadPriority.HIGH,
                        call = call,
                    )
                }
            }
        }
    }

    override fun openBlockingStreamAt(
        connectionId: String,
        remotePath: String,
        offset: Long,
    ): RemoteStream {
        val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        return openStream(cfg, remotePath, offset)
    }

    override fun openTransferStream(config: SmbConnectionConfig, remotePath: String): RemoteStream =
        openStream(config, remotePath, 0L)

    private fun openStream(config: SmbConnectionConfig, remotePath: String, offset: Long): RemoteStream {
        val start = offset.coerceAtLeast(0L)
        val req = requestBuilder(config, buildUrl(config, remotePath))
            .get()
            .apply { if (start > 0L) header("Range", "bytes=$start-") }
            .build()
        val call = clientFor(config).newCall(req)
        val resp = call.execute()
        try {
            if (resp.code == 416) {
                val total = parseContentRangeTotal(resp.header("Content-Range"))
                resp.close()
                return object : RemoteStream {
                    override val totalLength = total
                    override fun read(buffer: ByteArray, offset: Int, length: Int) = -1
                    override fun close() = Unit
                }
            }
            checkDav(resp)
            val body = resp.body ?: throw IOException(AppStrings.get(R.string.err_empty_response_body))
            val totalLength = if (resp.code == 206) {
                parseContentRangeTotal(resp.header("Content-Range")).let { p ->
                    if (p >= 0L) p else body.contentLength().takeIf { it >= 0L }?.let { start + it } ?: -1L
                }
            } else {
                body.contentLength().takeIf { it >= 0L } ?: -1L
            }
            val input = BufferedInputStream(body.byteStream(), RemoteProtocolCommon.TRANSFER_BUFFER_BYTES)
            if (resp.code == 200 && start > 0L) skipStreamBytes(input, start)
            return object : RemoteStream {
                override val totalLength = totalLength
                override fun read(buffer: ByteArray, offset: Int, length: Int) =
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
        val cfg = configRegistry[connectionId] ?: error(AppStrings.get(R.string.err_remote_config_missing))
        val url = buildUrl(cfg, remotePath)
        val client = clientFor(cfg)
        return object : RemoteRandomAccessHandle {
            private var resolvedLength = knownLength
            private var activeCall: Call? = null
            private var activeResp: Response? = null
            private var activeInput: InputStream? = null
            private var pos = 0L
            private var rangeEndInclusive = -1L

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
                        runCatching {
                            client.newCall(requestBuilder(cfg, url).head().build()).execute().use { r ->
                                if (r.isSuccessful) {
                                    r.header("Content-Length")?.toLongOrNull()
                                        ?.takeIf { it > 0L }
                                        ?.let { resolvedLength = it }
                                }
                            }
                        }
                        if (resolvedLength <= 0L) {
                            val probeReq = requestBuilder(cfg, url).get().header("Range", "bytes=0-0").build()
                            client.newCall(probeReq).execute().use { r ->
                                if (!r.isSuccessful) return@use
                                val p = parseContentRangeTotal(r.header("Content-Range"))
                                if (p > 0L) {
                                    resolvedLength = p
                                } else if (r.code == 200) {
                                    r.body?.contentLength()?.takeIf { it > 0L }?.let { resolvedLength = it }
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
                val canReuse = activeInput != null &&
                    pos == start &&
                    (rangeEndInclusive < 0L || start <= rangeEndInclusive)
                if (!canReuse) {
                    closeActive()
                    val window = maxOf(length, PROBE_WINDOW_BYTES).toLong()
                    val desiredEnd = if (resolvedLength > 0L) {
                        minOf(resolvedLength - 1L, start + window - 1L)
                    } else {
                        start + window - 1L
                    }
                    val req = requestBuilder(cfg, url).get()
                        .header("Range", "bytes=$start-$desiredEnd")
                        .build()
                    val call = client.newCall(req)
                    val resp = call.execute()
                    if (resp.code == 416) {
                        parseContentRangeTotal(resp.header("Content-Range"))
                            .takeIf { it >= 0L }
                            ?.let { resolvedLength = it }
                        resp.close()
                        call.cancel()
                        return -1
                    }
                    if (!resp.isSuccessful) {
                        val code = resp.code
                        resp.close()
                        call.cancel()
                        throw WebDavHttpException(code, httpStatusMessage(code))
                    }
                    val body = resp.body ?: run {
                        resp.close()
                        call.cancel()
                        return -1
                    }
                    val stream = BufferedInputStream(body.byteStream(), 64 * 1024)
                    if (resp.code == 206) {
                        val cr = resp.header("Content-Range")
                        parseContentRangeTotal(cr).takeIf { it >= 0L }?.let { resolvedLength = it }
                        rangeEndInclusive = parseContentRangeEnd(cr).takeIf { it >= start } ?: desiredEnd
                    } else {
                        body.contentLength().takeIf { it >= 0L }?.let { resolvedLength = it }
                        rangeEndInclusive = -1L
                        try {
                            skipStreamBytes(stream, start)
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
                val stream = checkNotNull(activeInput) { AppStrings.get(R.string.err_empty_response_body) }
                return stream.read(buffer, destOffset, maxRead).also {
                    if (it > 0) pos += it else closeActive()
                }
            }

            override fun close() = closeActive()
        }
    }

    private suspend fun executeDavWrite(
        config: SmbConnectionConfig,
        req: Request,
        okCodes: Set<Int>? = null,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled { clientFor(config).newCall(req).execute().use { checkDav(it, okCodes) } }
            .recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }

    override suspend fun upload(
        config: SmbConnectionConfig,
        remotePath: String,
        size: Long,
        write: (OutputStream) -> Unit,
    ): Result<Unit> {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = size
            private var attempts = 0
            override fun isOneShot() = attempts >= 2

            override fun writeTo(sink: BufferedSink) {
                attempts++
                write(sink.outputStream())
            }
        }
        val req = requestBuilder(config, buildUrl(config, remotePath))
            .header("If-None-Match", "*")
            .put(body)
            .build()
        return executeDavWrite(config, req, OK_WRITE_CODES)
    }

    override suspend fun writeTextRemote(
        connectionId: String,
        remotePath: String,
        content: String,
    ): Result<Unit> {
        val cfg = configRegistry[connectionId]
            ?: return Result.failure(IllegalStateException(AppStrings.get(R.string.err_remote_config_missing)))
        val req = requestBuilder(cfg, buildUrl(cfg, remotePath))
            .put(content.toByteArray(Charsets.UTF_8).toRequestBody(TEXT_MEDIA_TYPE))
            .build()
        return executeDavWrite(cfg, req)
    }

    override suspend fun createFolder(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> {
        if (!validLeaf(name)) {
            return Result.failure(IllegalArgumentException(AppStrings.get(R.string.err_invalid_filename)))
        }
        val url = buildUrl(config, SmbPathUtils.childPath(parentRelativePath, name), isDirectory = true)
        return executeDavWrite(config, requestBuilder(config, url).method("MKCOL", EMPTY_BODY).build())
    }

    override suspend fun createTextFile(
        config: SmbConnectionConfig,
        parentRelativePath: String,
        name: String,
    ): Result<Unit> {
        if (!validLeaf(name)) {
            return Result.failure(IllegalArgumentException(AppStrings.get(R.string.err_invalid_filename)))
        }
        val url = buildUrl(config, SmbPathUtils.childPath(parentRelativePath, name))
        val req = requestBuilder(config, url).header("If-None-Match", "*").put(EMPTY_BODY).build()
        return executeDavWrite(config, req)
    }

    override suspend fun move(
        config: SmbConnectionConfig,
        relativePath: String,
        destinationPath: String,
        isDirectory: Boolean,
    ): Result<Unit> {
        val req = requestBuilder(config, buildUrl(config, relativePath, isDirectory))
            .method("MOVE", null)
            .header("Destination", buildUrl(config, destinationPath, isDirectory).toString())
            .header("Overwrite", "F")
            .build()
        return executeDavWrite(config, req, OK_WRITE_CODES)
    }

    override suspend fun delete(
        config: SmbConnectionConfig,
        relativePath: String,
        isDirectory: Boolean,
        recursive: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        catchingUnlessCancelled {
            if (isDirectory && !recursive) {
                check(executePropfind(config, relativePath).isEmpty()) {
                    AppStrings.get(R.string.err_source_changed, relativePath)
                }
            }
            val req = requestBuilder(config, buildUrl(config, relativePath, isDirectory)).delete().build()
            clientFor(config).newCall(req).execute().use { checkDav(it, OK_WRITE_CODES) }
        }.recoverCatching { throw IllegalStateException(friendlyWebDavError(it), it) }
    }
}
