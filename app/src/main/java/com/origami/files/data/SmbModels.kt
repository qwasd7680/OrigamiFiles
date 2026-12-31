package com.origami.files.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import org.json.JSONObject
import java.util.UUID

enum class RemoteProtocol(
    val label: String,
    val shortBadge: String,
    val defaultPort: Int,
    val uriScheme: String,
) {
    SMB("SMB", "SB", 445, "smb"),
    FTP("FTP", "FT", 21, "ftp"),
    SFTP("SFTP", "SF", 22, "sftp"),
    WEBDAV("WebDAV", "WD", 443, "webdav");

    fun defaultPort(useHttps: Boolean): Int =
        if (this == WEBDAV && !useHttps) 80 else defaultPort

    companion object {
        fun fromNameOrDefault(raw: String?): RemoteProtocol =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SMB
    }
}

@Immutable
data class SmbConnectionConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val host: String,
    val protocol: RemoteProtocol = RemoteProtocol.SMB,
    val useHttps: Boolean = protocol == RemoteProtocol.WEBDAV,
    val port: Int = protocol.defaultPort(useHttps),
    val shareName: String,
    val domain: String = "",
    val username: String = "",
    val password: String = "",
    val anonymous: Boolean = false,
    val passiveMode: Boolean = true,
) {
    // Keep accounts and endpoints separate, even when an existing connection is edited.
    val cacheSource: String by lazy {
        buildList {
            add(id)
            add(protocol.uriScheme)
            add(host)
            add(port.toString())
            add(shareName)
            add(domain)
            add(username)
            add(anonymous.toString())
            if (protocol == RemoteProtocol.WEBDAV) add(useHttps.toString())
        }.joinToString("") { "${it.length}:$it" }
    }

    val displayLabel: String
        get() = name.ifBlank {
            if (shareName.isNotBlank()) "$host/${shareName.trim('/')}" else host
        }

    val endpointSubtitle: String
        get() = buildString {
            val defaultPort = protocol.defaultPort(useHttps)
            append("${protocol.label} · ")
            if (protocol == RemoteProtocol.WEBDAV) {
                append(if (useHttps) "https://" else "http://")
            }
            append(host)
            if (port != defaultPort) append(":$port")
            val trimmedShare = shareName.trim('/')
            if (trimmedShare.isNotEmpty()) append("/$trimmedShare")
            if (anonymous && protocol != RemoteProtocol.SFTP) {
                append(" · ${AppStrings.get(R.string.common_anonymous).ifEmpty { "Anonymous" }}")
            } else if (username.isNotBlank()) {
                append(" · $username")
            }
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("host", host)
        put("port", port)
        put("shareName", shareName)
        put("domain", domain)
        put("username", username)
        put("password", password)
        put("anonymous", anonymous)
        put("protocol", protocol.name)
        put("passiveMode", passiveMode)
        put("useHttps", useHttps)
    }

    companion object {
        fun fromJson(obj: JSONObject): SmbConnectionConfig {
            val protocol = RemoteProtocol.fromNameOrDefault(obj.optString("protocol", ""))
            // Legacy profiles without an explicit scheme used HTTP. Never retarget a saved account.
            val useHttps = obj.optBoolean("useHttps", false)
            val fallbackPort = protocol.defaultPort(useHttps)
            return SmbConnectionConfig(
                id = obj.optString("id", UUID.randomUUID().toString()),
                name = obj.optString("name", ""),
                host = obj.optString("host", ""),
                port = obj.optInt("port", fallbackPort).takeIf { it in 1..65535 } ?: fallbackPort,
                shareName = obj.optString("shareName", ""),
                domain = obj.optString("domain", ""),
                username = obj.optString("username", ""),
                password = obj.optString("password", ""),
                anonymous = obj.optBoolean("anonymous", false),
                protocol = protocol,
                passiveMode = obj.optBoolean("passiveMode", true),
                useHttps = useHttps,
            )
        }

        fun encodeList(list: List<SmbConnectionConfig>): String {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun decodeList(raw: String?): List<SmbConnectionConfig> {
            if (raw.isNullOrBlank()) return emptyList()
            val arr = JSONArray(raw)
            return List(arr.length()) { fromJson(arr.getJSONObject(it)) }
        }
    }
}

object SmbPathUtils {
    /**
     * Normalizes a remote share/directory-relative path to use forward slashes with no leading/trailing slash.
     */
    fun normalize(path: String): String =
        path.replace('\\', '/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." }
            .onEach { require(it != "..") { "Invalid relative path" } }
            .joinToString("/")

    /**
     * Converts a normalized relative path into SMBJ backslash format.
     */
    fun toSmbPath(relativePath: String): String =
        normalize(relativePath).replace('/', '\\')

    fun childPath(parentRelative: String, name: String): String {
        val p = normalize(parentRelative)
        val n = normalize(name)
        return when {
            p.isEmpty() -> n
            n.isEmpty() -> p
            else -> "$p/$n"
        }
    }

    fun parentPath(relativePath: String): String {
        val n = normalize(relativePath)
        return if (!n.contains('/')) "" else n.substringBeforeLast('/')
    }

    fun segments(relativePath: String): List<Pair<String, String>> {
        val n = normalize(relativePath)
        if (n.isEmpty()) return emptyList()
        val parts = n.split('/')
        var acc = ""
        return parts.map { part ->
            acc = if (acc.isEmpty()) part else "$acc/$part"
            part to acc
        }
    }

    fun displayUri(connectionId: String, relativePath: String): String =
        displayUri(RemoteProtocol.SMB, connectionId, relativePath)

    fun displayUri(protocol: RemoteProtocol, connectionId: String, relativePath: String): String {
        val n = normalize(relativePath)
        val scheme = protocol.uriScheme
        return if (n.isEmpty()) "$scheme://$connectionId/" else "$scheme://$connectionId/$n"
    }

    fun isRemoteUri(path: String): Boolean =
        path.startsWith("smb://") ||
            path.startsWith("ftp://") ||
            path.startsWith("sftp://") ||
            path.startsWith("webdav://") ||
            path.startsWith("webdavs://")

    data class ParsedEndpoint(
        val host: String,
        val port: Int? = null,
        val shareName: String? = null,
        val protocol: RemoteProtocol? = null,
        val useHttps: Boolean? = null,
    )

    /**
     * Parses pasted SMB, UNC, FTP, SFTP, or WebDAV URIs such as:
     * `\\192.168.1.10\qwasd`, `smb://192.168.1.10:445/qwasd`, `ftp://192.168.1.10:2121/Movies`,
     * `sftp://nas.local:22/home/user`, `https://dav.example.com:5006/dav`, `http://192.168.1.10:5244/dav`.
     */
    fun parseEndpoint(raw: String): ParsedEndpoint? {
        val trimmed = raw.trim()
        val protocol: RemoteProtocol?
        val useHttps: Boolean?
        val stripped: String
        when {
            trimmed.startsWith("webdavs://", ignoreCase = true) -> {
                protocol = RemoteProtocol.WEBDAV
                useHttps = true
                stripped = trimmed.substring(10)
            }
            trimmed.startsWith("webdav://", ignoreCase = true) -> {
                protocol = RemoteProtocol.WEBDAV
                useHttps = false
                stripped = trimmed.substring(9)
            }
            trimmed.startsWith("https://", ignoreCase = true) -> {
                protocol = RemoteProtocol.WEBDAV
                useHttps = true
                stripped = trimmed.substring(8)
            }
            trimmed.startsWith("http://", ignoreCase = true) -> {
                protocol = RemoteProtocol.WEBDAV
                useHttps = false
                stripped = trimmed.substring(7)
            }
            trimmed.startsWith("sftp://", ignoreCase = true) -> {
                protocol = RemoteProtocol.SFTP
                useHttps = null
                stripped = trimmed.substring(7)
            }
            trimmed.startsWith("ftp://", ignoreCase = true) -> {
                protocol = RemoteProtocol.FTP
                useHttps = null
                stripped = trimmed.substring(6)
            }
            trimmed.startsWith("smb://", ignoreCase = true) -> {
                protocol = RemoteProtocol.SMB
                useHttps = null
                stripped = trimmed.substring(6)
            }
            trimmed.startsWith("""\\""") -> {
                protocol = RemoteProtocol.SMB
                useHttps = null
                stripped = trimmed.substring(2)
            }
            trimmed.startsWith("//") -> {
                protocol = RemoteProtocol.SMB
                useHttps = null
                stripped = trimmed.substring(2)
            }
            else -> return null
        }

        val cleaned = stripped.substringBefore('#').substringBefore('?')
        val normalized = cleaned.replace('\\', '/')
        val parts = normalized.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val hostPort = parts.first().substringAfterLast('@')
        if (hostPort.isBlank()) return null
        val host: String
        val port: Int?
        if (hostPort.startsWith("[")) {
            val closeIdx = hostPort.indexOf(']')
            if (closeIdx > 1) {
                host = hostPort.substring(0, closeIdx + 1)
                val afterBracket = hostPort.substring(closeIdx + 1)
                port = if (afterBracket.startsWith(":")) {
                    afterBracket.substring(1).toIntOrNull()?.takeIf { it in 1..65535 }
                } else {
                    null
                }
            } else {
                host = hostPort
                port = null
            }
        } else {
            val colonIdx = hostPort.lastIndexOf(':')
            if (colonIdx > 0) {
                host = hostPort.substring(0, colonIdx)
                port = hostPort.substring(colonIdx + 1).toIntOrNull()?.takeIf { it in 1..65535 }
            } else {
                host = hostPort
                port = null
            }
        }
        val segments = parts.drop(1).map { segment ->
            val value = if ("://" in trimmed) WebDavRepository.percentDecodePath(segment) else segment
            if (!validLeaf(value)) return null
            value
        }
        val share = if (protocol == RemoteProtocol.FTP || protocol == RemoteProtocol.SFTP || protocol == RemoteProtocol.WEBDAV) {
            segments.joinToString("/").takeIf { it.isNotBlank() }
        } else {
            segments.firstOrNull()?.takeIf { it.isNotBlank() }
        }
        return ParsedEndpoint(
            host = host,
            port = port,
            shareName = share,
            protocol = protocol,
            useHttps = useHttps,
        )
    }
}
