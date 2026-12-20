package com.origami.files.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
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
    SFTP("SFTP", "SF", 22, "sftp");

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
    val port: Int = 445,
    val shareName: String,
    val domain: String = "",
    val username: String = "",
    val password: String = "",
    val anonymous: Boolean = false,
    val protocol: RemoteProtocol = RemoteProtocol.SMB,
    val passiveMode: Boolean = true,
) {
    // Keep accounts and endpoints separate, even when an existing connection is edited.
    val cacheSource: String by lazy {
        listOf(id, protocol.uriScheme, host, port.toString(), shareName, domain, username, anonymous.toString())
            .joinToString("") { "${it.length}:$it" }
    }

    val displayLabel: String
        get() = name.ifBlank {
            if (shareName.isNotBlank()) "$host/${shareName.trim('/')}" else host
        }

    val endpointSubtitle: String
        get() = buildString {
            append("${protocol.label} · $host")
            if (port != protocol.defaultPort) append(":$port")
            val trimmedShare = shareName.trim('/')
            if (trimmedShare.isNotEmpty()) append("/$trimmedShare")
            if (anonymous && protocol != RemoteProtocol.SFTP) {
                append(" · 匿名")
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
    }

    companion object {
        fun fromJson(obj: JSONObject): SmbConnectionConfig {
            val protocol = RemoteProtocol.fromNameOrDefault(obj.optString("protocol", ""))
            return SmbConnectionConfig(
                id = obj.optString("id", UUID.randomUUID().toString()),
                name = obj.optString("name", ""),
                host = obj.optString("host", ""),
                port = obj.optInt("port", protocol.defaultPort).takeIf { it in 1..65535 } ?: protocol.defaultPort,
                shareName = obj.optString("shareName", ""),
                domain = obj.optString("domain", ""),
                username = obj.optString("username", ""),
                password = obj.optString("password", ""),
                anonymous = obj.optBoolean("anonymous", false),
                protocol = protocol,
                passiveMode = obj.optBoolean("passiveMode", true),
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
            .joinToString("/")

    /**
     * Converts a normalized relative path into SMBJ backslash format.
     */
    fun toSmbPath(relativePath: String): String =
        normalize(relativePath).replace('/', '\\')

    fun childPath(parentRelative: String, name: String): String {
        val p = normalize(parentRelative)
        val n = name.trim('/', '\\')
        return if (p.isEmpty()) n else "$p/$n"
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
        path.startsWith("smb://") || path.startsWith("ftp://") || path.startsWith("sftp://")

    data class ParsedEndpoint(
        val host: String,
        val port: Int? = null,
        val shareName: String? = null,
        val protocol: RemoteProtocol? = null,
    )

    /**
     * Parses pasted SMB, UNC, FTP, or SFTP URIs such as:
     * `\\192.168.1.10\qwasd`, `smb://192.168.1.10:445/qwasd`, `ftp://192.168.1.10:2121/Movies`,
     * `sftp://nas.local:22/home/user`.
     */
    fun parseEndpoint(raw: String): ParsedEndpoint? {
        val trimmed = raw.trim()
        val protocol: RemoteProtocol?
        val stripped: String
        when {
            trimmed.startsWith("sftp://", ignoreCase = true) -> {
                protocol = RemoteProtocol.SFTP
                stripped = trimmed.substring(7)
            }
            trimmed.startsWith("ftp://", ignoreCase = true) -> {
                protocol = RemoteProtocol.FTP
                stripped = trimmed.substring(6)
            }
            trimmed.startsWith("smb://", ignoreCase = true) -> {
                protocol = RemoteProtocol.SMB
                stripped = trimmed.substring(6)
            }
            trimmed.startsWith("""\\""") -> {
                protocol = RemoteProtocol.SMB
                stripped = trimmed.substring(2)
            }
            trimmed.startsWith("//") -> {
                protocol = RemoteProtocol.SMB
                stripped = trimmed.substring(2)
            }
            else -> return null
        }

        val normalized = stripped.replace('\\', '/')
        val parts = normalized.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val hostPort = parts.first()
        val host: String
        val port: Int?
        val colonIdx = hostPort.lastIndexOf(':')
        if (colonIdx > 0 && !hostPort.endsWith("]")) {
            host = hostPort.substring(0, colonIdx)
            port = hostPort.substring(colonIdx + 1).toIntOrNull()?.takeIf { it in 1..65535 }
        } else {
            host = hostPort
            port = null
        }
        val share = if (protocol == RemoteProtocol.FTP || protocol == RemoteProtocol.SFTP) {
            parts.drop(1).joinToString("/").takeIf { it.isNotBlank() }
        } else {
            parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        }
        return ParsedEndpoint(host = host, port = port, shareName = share, protocol = protocol)
    }
}
