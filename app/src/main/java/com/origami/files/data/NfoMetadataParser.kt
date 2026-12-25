package com.origami.files.data

import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Parses Kodi / Emby / Jellyfin / TinyMediaManager `.nfo` XML sidecar files (`movie.nfo`,
 * `tvshow.nfo`, `<episode>.nfo`) safely with external entities / DTDs strictly disabled.
 */
object NfoMetadataParser {

    data class ParsedNfo(
        val rootTag: String,
        val mediaType: VideoMediaType,
        val title: String,
        val originalTitle: String = "",
        val year: Int? = null,
        val rating: Double? = null,
        val genres: List<String> = emptyList(),
        val overview: String = "",
        val runtimeMinutes: Int? = null,
        val cast: List<String> = emptyList(),
        val tmdbId: String? = null,
        val season: Int? = null,
        val episode: Int? = null,
        val airDate: String? = null,
        val posterUrl: String? = null,
        val backdropUrl: String? = null,
    )

    fun parse(xml: String): ParsedNfo? {
        val trimmed = xml.trimStart('\uFEFF').trim()
        if (trimmed.isEmpty() || !trimmed.contains('<')) return null
        // Strip leading non-XML preamble if any (some legacy tools place a URL before `<movie>`)
        val xmlStart = trimmed.indexOf('<')
        val cleanXml = if (xmlStart > 0) trimmed.substring(xmlStart) else trimmed

        return runCatching {
            val dbf = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = false
                isXIncludeAware = false
                isExpandEntityReferences = false
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            val doc = dbf.newDocumentBuilder().parse(ByteArrayInputStream(cleanXml.toByteArray(Charsets.UTF_8)))
            val root = doc.documentElement ?: return null
            val rootTag = root.tagName.lowercase()
            if (rootTag !in setOf("movie", "tvshow", "episodedetails")) return null

            val title = firstChildText(root, "title").orEmpty().trim()
            if (title.isEmpty()) return null
            val originalTitle = firstChildText(root, "originaltitle").orEmpty().trim()
                .takeIf { !it.equals(title, ignoreCase = true) }
                .orEmpty()

            val premiered = firstChildText(root, "premiered")
                ?: firstChildText(root, "aired")
                ?: firstChildText(root, "releasedate")
            val year = firstChildText(root, "year")?.trim()?.toIntOrNull()?.takeIf { it in 1900..2099 }
                ?: premiered?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2099 }

            val rating = parseRating(root)
            val genres = allChildTexts(root, "genre").distinct().take(6)
            val overview = (firstChildText(root, "plot") ?: firstChildText(root, "outline")).orEmpty().trim()
            val runtime = firstChildText(root, "runtime")?.let { raw ->
                Regex("""\d+""").find(raw)?.value?.toIntOrNull()?.takeIf { it in 1..1500 }
            }
            val cast = parseActors(root).take(10)
            val tmdbId = parseTmdbId(root)
            val season = firstChildText(root, "season")?.trim()?.toIntOrNull()
            val episode = firstChildText(root, "episode")?.trim()?.toIntOrNull()

            var posterUrl: String? = null
            var backdropUrl: String? = null
            val thumbs = root.getElementsByTagName("thumb")
            for (i in 0 until thumbs.length) {
                val el = thumbs.item(i) as? Element ?: continue
                val text = el.textContent?.trim().orEmpty()
                if (!text.startsWith("http://") && !text.startsWith("https://")) continue
                val aspect = el.getAttribute("aspect").lowercase()
                val parentTag = (el.parentNode as? Element)?.tagName?.lowercase().orEmpty()
                if (el.parentNode != root && parentTag != "fanart") continue
                when {
                    parentTag == "fanart" || aspect == "fanart" || aspect == "backdrop" -> {
                        if (backdropUrl == null) backdropUrl = text
                    }
                    aspect == "poster" || aspect.isEmpty() -> {
                        if (posterUrl == null) posterUrl = text
                    }
                }
            }

            ParsedNfo(
                rootTag = rootTag,
                mediaType = if (rootTag == "movie") VideoMediaType.MOVIE else VideoMediaType.TV,
                title = title,
                originalTitle = originalTitle,
                year = year,
                rating = rating,
                genres = genres,
                overview = overview,
                runtimeMinutes = runtime,
                cast = cast,
                tmdbId = tmdbId,
                season = season,
                episode = episode,
                airDate = premiered?.trim()?.takeIf { it.isNotBlank() },
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
            )
        }.getOrNull()
    }

    private fun parseRating(root: Element): Double? {
        // Kodi v18+ <ratings><rating default="true"><value>8.5</value></rating></ratings>
        val ratingsNodes = root.getElementsByTagName("rating")
        var fallback: Double? = null
        for (i in 0 until ratingsNodes.length) {
            val el = ratingsNodes.item(i) as? Element ?: continue
            val valText = firstChildText(el, "value") ?: el.textContent
            val parsed = valText?.trim()?.toDoubleOrNull()?.takeIf { it in 0.1..10.0 } ?: continue
            if (el.getAttribute("default").equals("true", ignoreCase = true)) {
                return parsed
            }
            if (fallback == null) fallback = parsed
        }
        return fallback
    }

    private fun parseActors(root: Element): List<String> {
        val nodes = root.getElementsByTagName("actor")
        val out = mutableListOf<String>()
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val name = firstChildText(el, "name")?.trim().orEmpty()
            if (name.isNotBlank() && name !in out) out.add(name)
        }
        return out
    }

    private fun parseTmdbId(root: Element): String? {
        firstChildText(root, "tmdbid")?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val uniqueIds = root.getElementsByTagName("uniqueid")
        for (i in 0 until uniqueIds.length) {
            val el = uniqueIds.item(i) as? Element ?: continue
            if (el.getAttribute("type").equals("tmdb", ignoreCase = true)) {
                val id = el.textContent?.trim().orEmpty()
                if (id.isNotBlank()) return id
            }
        }
        return null
    }

    private fun firstChildText(parent: Element, tag: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            if (node.tagName.equals(tag, ignoreCase = true)) {
                val text = node.textContent?.trim()
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    private fun allChildTexts(parent: Element, tag: String): List<String> {
        val out = mutableListOf<String>()
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            if (node.tagName.equals(tag, ignoreCase = true)) {
                val text = node.textContent?.trim()
                if (!text.isNullOrBlank()) out.add(text)
            }
        }
        return out
    }
}

/**
 * Encodes/decodes artwork references uniformly across:
 * - Remote HTTP/HTTPS URLs (`https://image.tmdb.org/...`, `https://lain.bgm.tv/...`)
 * - Local files (`file:///storage/emulated/0/.../poster.jpg`)
 * - Remote NAS sidecar files (`remote::<PROTOCOL>::<connId>::<size>::<mtime>::<relPath>`)
 */
object VideoArtworkRef {
    private const val LOCAL_PREFIX = "file://"
    private const val REMOTE_PREFIX = "remote::"

    fun fromSidecar(item: FileItem): String = if (item.isRemoteSmb) {
        val proto = (item.remoteProtocol ?: RemoteProtocol.SMB).name
        val connId = item.smbConnectionId.orEmpty()
        val rel = item.smbRelativePath.orEmpty()
        "$REMOTE_PREFIX$proto::$connId::${item.sizeBytes}::${item.lastModifiedMs}::$rel"
    } else {
        "$LOCAL_PREFIX${item.path}"
    }

    fun isHttpUrl(ref: String?): Boolean =
        !ref.isNullOrBlank() && (ref.startsWith("https://", ignoreCase = true) || ref.startsWith("http://", ignoreCase = true))

    fun localPathOrNull(ref: String?): String? =
        if (!ref.isNullOrBlank() && ref.startsWith(LOCAL_PREFIX)) ref.removePrefix(LOCAL_PREFIX) else null

    fun toSmbImageRequestOrNull(ref: String?, maxDimensionPx: Int = 640): SmbImageRequest? {
        if (ref.isNullOrBlank() || !ref.startsWith(REMOTE_PREFIX)) return null
        val payload = ref.removePrefix(REMOTE_PREFIX)
        val parts = payload.split("::", limit = 5)
        if (parts.size < 5) return null
        val proto = RemoteProtocol.fromNameOrDefault(parts[0])
        val connId = parts[1].ifBlank { return null }
        val sizeBytes = parts[2].toLongOrNull() ?: 0L
        val mtime = parts[3].toLongOrNull() ?: 0L
        val relPath = parts[4].ifBlank { return null }
        return SmbImageRequest(
            connectionId = connId,
            remotePath = relPath,
            maxDimensionPx = maxDimensionPx,
            lastModifiedMs = mtime,
            isThumbnail = false,
            priority = SmbReadPriority.THUMBNAIL,
            protocol = proto,
            sizeBytes = sizeBytes,
        )
    }

    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp")

    fun findSidecarArtwork(
        group: VideoLibraryGroup,
        sidecars: List<FileItem>,
    ): Pair<String?, String?> {
        val folderSidecars = sidecars.filter { item ->
            item.extension.lowercase() in IMAGE_EXTS &&
                (VideoLibraryGrouper.dirKeyFor(item) == group.folderDirKey ||
                    VideoLibraryGrouper.dirKeyFor(item) == VideoLibraryGrouper.dirKeyFor(group.coverItem))
        }
        if (folderSidecars.isEmpty()) return null to null

        val stem = group.coverItem.name.substringBeforeLast('.').lowercase()
        val posterPriority = listOf(
            "$stem-poster", "poster", "folder", "cover", "movie", stem,
        )
        val backdropPriority = listOf(
            "$stem-fanart", "$stem-backdrop", "fanart", "backdrop", "background", "landscape",
        )

        val posterItem = findFirstByStem(folderSidecars, posterPriority)
        val backdropItem = findFirstByStem(folderSidecars, backdropPriority)
        return posterItem?.let(::fromSidecar) to backdropItem?.let(::fromSidecar)
    }

    fun findGroupNfoFile(
        group: VideoLibraryGroup,
        sidecars: List<FileItem>,
    ): FileItem? {
        val nfos = sidecars.filter { item ->
            item.extension.equals("nfo", ignoreCase = true) &&
                (VideoLibraryGrouper.dirKeyFor(item) == group.folderDirKey ||
                    VideoLibraryGrouper.dirKeyFor(item) == VideoLibraryGrouper.dirKeyFor(group.coverItem))
        }
        if (nfos.isEmpty()) return null
        val stem = group.coverItem.name.substringBeforeLast('.').lowercase()
        val priority = if (group.isSeries) {
            listOf("tvshow", stem)
        } else {
            listOf(stem, "movie", "tvshow")
        }
        return findFirstByStem(nfos, priority)
    }

    fun findEpisodeNfoFiles(
        group: VideoLibraryGroup,
        sidecars: List<FileItem>,
    ): Map<FileItem, FileItem> {
        if (!group.isSeries) return emptyMap()
        val nfoByDirAndStem = sidecars
            .filter { it.extension.equals("nfo", ignoreCase = true) && !it.name.equals("tvshow.nfo", ignoreCase = true) }
            .associateBy { VideoLibraryGrouper.dirKeyFor(it) to it.name.substringBeforeLast('.').lowercase() }
        if (nfoByDirAndStem.isEmpty()) return emptyMap()
        val out = linkedMapOf<FileItem, FileItem>()
        for (video in group.videos) {
            val key = VideoLibraryGrouper.dirKeyFor(video) to video.name.substringBeforeLast('.').lowercase()
            nfoByDirAndStem[key]?.let { out[video] = it }
        }
        return out
    }

    private fun findFirstByStem(items: List<FileItem>, stems: List<String>): FileItem? {
        for (target in stems) {
            val found = items.firstOrNull { it.name.substringBeforeLast('.').equals(target, ignoreCase = true) }
            if (found != null) return found
        }
        return null
    }
}
