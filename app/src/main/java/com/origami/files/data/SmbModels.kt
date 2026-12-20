package com.origami.files.data

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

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
) {
    val displayLabel: String
        get() = name.ifBlank { "$host/$shareName" }

    val endpointSubtitle: String
        get() = buildString {
            append(host)
            if (port != 445) append(":$port")
            append("/")
            append(shareName.trim('/'))
            if (anonymous) append(" · 匿名") else if (username.isNotBlank()) append(" · $username")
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
    }

    companion object {
        fun fromJson(obj: JSONObject): SmbConnectionConfig = SmbConnectionConfig(
            id = obj.optString("id", UUID.randomUUID().toString()),
            name = obj.optString("name", ""),
            host = obj.optString("host", ""),
            port = obj.optInt("port", 445).takeIf { it in 1..65535 } ?: 445,
            shareName = obj.optString("shareName", ""),
            domain = obj.optString("domain", ""),
            username = obj.optString("username", ""),
            password = obj.optString("password", ""),
            anonymous = obj.optBoolean("anonymous", false),
        )

        fun encodeList(list: List<SmbConnectionConfig>): String {
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            return arr.toString()
        }

        fun decodeList(raw: String?): List<SmbConnectionConfig> {
            if (raw.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                buildList {
                    for (i in 0 until arr.length()) {
                        add(fromJson(arr.getJSONObject(i)))
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

object SmbPathUtils {
    /**
     * Normalizes an SMB share-relative path to use forward slashes with no leading/trailing slash.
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

    fun displayUri(connectionId: String, relativePath: String): String {
        val n = normalize(relativePath)
        return if (n.isEmpty()) "smb://$connectionId/" else "smb://$connectionId/$n"
    }

    data class ParsedEndpoint(
        val host: String,
        val port: Int? = null,
        val shareName: String? = null,
    )

    /**
     * Parses pasted SMB or UNC paths such as `\\192.168.1.10\qwasd` or `smb://192.168.1.10:445/qwasd`.
     */
    fun parseEndpoint(raw: String): ParsedEndpoint? {
        val trimmed = raw.trim()
        val stripped = when {
            trimmed.startsWith("smb://", ignoreCase = true) -> trimmed.substring(6)
            trimmed.startsWith("""\\""") -> trimmed.substring(2)
            trimmed.startsWith("//") -> trimmed.substring(2)
            else -> return null
        }.replace('\\', '/')

        val parts = stripped.split('/').filter { it.isNotEmpty() }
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
        val share = parts.getOrNull(1)?.takeIf { it.isNotBlank() }
        return ParsedEndpoint(host = host, port = port, shareName = share)
    }
}
