package com.origami.files.data

import android.content.SharedPreferences
import org.json.JSONObject

internal data class EpubPosition(val chapter: Int = 0, val offset: Int = 0)

internal data class EpubRecord(
    val item: FileItem,
    val title: String,
    val position: EpubPosition,
    val chapterCount: Int,
    val page: Int,
    val pageCount: Int,
    val updatedAt: Long = System.currentTimeMillis(),
    val useStyles: Boolean = true,
)

// Original paths include the connection ID for remote books and the container for ZIP entries.
// Never persist the temporary file path or connection credentials.
internal class EpubHistory(private val prefs: SharedPreferences) {
    fun get(item: FileItem): EpubRecord? = decode(prefs.getString(item.path, null))

    fun recent(): List<EpubRecord> = prefs.all.values.mapNotNull { decode(it as? String) }
        .sortedByDescending { it.updatedAt }

    fun remove(item: FileItem) = prefs.edit().remove(item.path).apply()

    fun save(record: EpubRecord) {
        val item = record.item
        val value = JSONObject()
            .put("path", item.path).put("name", item.name)
            .put("size", item.sizeBytes).put("modified", item.lastModifiedMs)
            .put("root", item.isRootProtected)
            .put("zip", item.zipContainerPath).put("entry", item.zipEntryPath)
            .put("protocol", item.remoteProtocol?.name).put("connection", item.smbConnectionId)
            .put("relative", item.smbRelativePath)
            .put("title", record.title).put("chapter", record.position.chapter)
            .put("offset", record.position.offset).put("chapters", record.chapterCount)
            .put("page", record.page).put("pages", record.pageCount).put("time", record.updatedAt)
            .put("useStyles", record.useStyles)
        val edit = prefs.edit()
        if (!prefs.contains(item.path)) {
            recent().drop(99).forEach { edit.remove(it.item.path) }
        }
        edit.putString(item.path, value.toString()).apply()
    }

    private fun decode(raw: String?): EpubRecord? {
        if (raw == null) return null
        return runCatching {
            val json = JSONObject(raw)
            fun optional(key: String) = json.optString(key).takeIf { it.isNotEmpty() }
            val item = FileItem(
                path = json.getString("path"), name = json.getString("name"), isDirectory = false,
                sizeBytes = json.getLong("size"), lastModifiedMs = json.getLong("modified"),
                isRootProtected = json.optBoolean("root"),
                zipContainerPath = optional("zip"), zipEntryPath = optional("entry"),
                isVirtualZipEntry = json.has("zip"),
                isRemoteSmb = json.has("connection"),
                remoteProtocol = optional("protocol")?.let(RemoteProtocol::valueOf),
                smbConnectionId = optional("connection"), smbRelativePath = optional("relative"),
            )
            EpubRecord(
                item, json.getString("title"), EpubPosition(json.getInt("chapter"), json.getInt("offset")),
                json.getInt("chapters"), json.getInt("page"), json.getInt("pages"), json.getLong("time"),
                useStyles = json.optBoolean("useStyles", true),
            )
        }.getOrNull()
    }
}
