package com.origami.files.data

import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object NfoMetadataParser {
    private val DIGITS_REGEX = Regex("""\d+""")
    private val VALID_ROOT_TAGS = setOf("movie", "tvshow", "episodedetails")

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
        val xmlStart = trimmed.indexOf('<').takeIf { it >= 0 } ?: return null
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
            val root = dbf.newDocumentBuilder()
                .parse(ByteArrayInputStream(cleanXml.toByteArray(Charsets.UTF_8)))
                .documentElement
                ?: return null
            val rootTag = root.tagName.lowercase().takeIf { it in VALID_ROOT_TAGS } ?: return null
            val title = childTexts(root, "title").firstOrNull() ?: return null
            val premiered = childTexts(root, "premiered").firstOrNull()
                ?: childTexts(root, "aired").firstOrNull()
                ?: childTexts(root, "releasedate").firstOrNull()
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
                originalTitle = childTexts(root, "originaltitle").firstOrNull()
                    ?.takeIf { !it.equals(title, true) }
                    .orEmpty(),
                year = childTexts(root, "year").firstOrNull()?.toIntOrNull()?.takeIf { it in 1900..2099 }
                    ?: premiered?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2099 },
                rating = parseRating(root),
                genres = childTexts(root, "genre").distinct().take(6),
                overview = (childTexts(root, "plot").firstOrNull() ?: childTexts(root, "outline").firstOrNull()).orEmpty(),
                runtimeMinutes = childTexts(root, "runtime").firstOrNull()?.let {
                    DIGITS_REGEX.find(it)?.value?.toIntOrNull()?.takeIf { r -> r in 1..1500 }
                },
                cast = buildList {
                    val nodes = root.getElementsByTagName("actor")
                    for (i in 0 until nodes.length) {
                        val name = (nodes.item(i) as? Element)?.let { childTexts(it, "name").firstOrNull() }
                        if (name != null && name !in this) add(name)
                    }
                }.take(10),
                tmdbId = parseTmdbId(root),
                season = childTexts(root, "season").firstOrNull()?.toIntOrNull(),
                episode = childTexts(root, "episode").firstOrNull()?.toIntOrNull(),
                airDate = premiered,
                posterUrl = posterUrl,
                backdropUrl = backdropUrl,
            )
        }.getOrNull()
    }

    private fun parseRating(root: Element): Double? {
        val nodes = root.getElementsByTagName("rating")
        var fallback: Double? = null
        for (i in 0 until nodes.length) {
            val el = nodes.item(i) as? Element ?: continue
            val value = (childTexts(el, "value").firstOrNull() ?: el.textContent)
                ?.trim()
                ?.toDoubleOrNull()
                ?.takeIf { it in 0.1..10.0 }
                ?: continue
            if (el.getAttribute("default").equals("true", true)) return value
            if (fallback == null) fallback = value
        }
        return fallback
    }

    private fun parseTmdbId(root: Element): String? {
        childTexts(root, "tmdbid").firstOrNull()?.let { return it }
        val ids = root.getElementsByTagName("uniqueid")
        for (i in 0 until ids.length) {
            val el = ids.item(i) as? Element ?: continue
            if (el.getAttribute("type").equals("tmdb", true)) {
                el.textContent?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return null
    }

    private fun childTexts(parent: Element, tag: String): List<String> = buildList {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i) as? Element ?: continue
            if (node.tagName.equals(tag, true)) node.textContent?.trim()?.takeIf { it.isNotBlank() }?.let(::add)
        }
    }
}

object VideoArtworkRef {
    private const val LOCAL_PREFIX = "file://"
    private const val REMOTE_PREFIX = "remote::"
    private val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "webp")

    fun fromSidecar(item: FileItem): String = if (item.isRemoteSmb) {
        val proto = (item.remoteProtocol ?: RemoteProtocol.SMB).name
        val connId = item.smbConnectionId.orEmpty()
        val relPath = item.smbRelativePath.orEmpty()
        "$REMOTE_PREFIX$proto::$connId::${item.sizeBytes}::${item.lastModifiedMs}::$relPath"
    } else "$LOCAL_PREFIX${item.path}"

    fun isHttpUrl(ref: String?): Boolean =
        !ref.isNullOrBlank() && (ref.startsWith("https://", true) || ref.startsWith("http://", true))

    fun localPathOrNull(ref: String?): String? =
        ref?.takeIf { it.startsWith(LOCAL_PREFIX) }?.removePrefix(LOCAL_PREFIX)

    fun toSmbImageRequestOrNull(ref: String?, maxDimensionPx: Int = 640): SmbImageRequest? {
        val parts = ref?.takeIf { it.startsWith(REMOTE_PREFIX) }
            ?.removePrefix(REMOTE_PREFIX)
            ?.split("::", limit = 5)
            ?: return null
        if (parts.size < 5) return null
        return SmbImageRequest(
            connectionId = parts[1].ifBlank { return null },
            remotePath = parts[4].ifBlank { return null },
            maxDimensionPx = maxDimensionPx,
            lastModifiedMs = parts[3].toLongOrNull() ?: 0L,
            isThumbnail = false,
            priority = SmbReadPriority.THUMBNAIL,
            protocol = RemoteProtocol.fromNameOrDefault(parts[0]),
            sizeBytes = parts[2].toLongOrNull() ?: 0L,
        )
    }

    class SidecarIndex(sidecars: List<FileItem>) {
        private val imagesByDir = HashMap<String, MutableList<Pair<FileItem, String>>>()
        private val nfosByDir = HashMap<String, MutableList<Pair<FileItem, String>>>()
        private val episodeNfoByDirAndStem = HashMap<Pair<String, String>, FileItem>()

        init {
            for (item in sidecars) {
                val ext = item.extension.lowercase()
                val dir = VideoLibraryGrouper.dirKeyFor(item)
                val stem = item.name.substringBeforeLast('.').lowercase()
                when {
                    ext in IMAGE_EXTS -> imagesByDir.getOrPut(dir) { mutableListOf() }.add(item to stem)
                    ext == "nfo" -> {
                        nfosByDir.getOrPut(dir) { mutableListOf() }.add(item to stem)
                        if (stem != "tvshow") episodeNfoByDirAndStem[dir to stem] = item
                    }
                }
            }
        }

        private fun collect(
            map: Map<String, List<Pair<FileItem, String>>>,
            group: VideoLibraryGroup,
        ): List<Pair<FileItem, String>> {
            val coverDir = VideoLibraryGrouper.dirKeyFor(group.coverItem)
            val a = map[group.folderDirKey]
            val b = if (coverDir != group.folderDirKey) map[coverDir] else null
            return if (a == null) b.orEmpty() else if (b == null) a else a + b
        }

        private fun findFirst(items: List<Pair<FileItem, String>>, priority: List<String>): FileItem? =
            priority.firstNotNullOfOrNull { target -> items.firstOrNull { it.second == target }?.first }

        fun findSidecarArtwork(group: VideoLibraryGroup): Pair<String?, String?> {
            val items = collect(imagesByDir, group).ifEmpty { return null to null }
            val stem = group.coverItem.name.substringBeforeLast('.').lowercase()
            val poster = findFirst(items, listOf("$stem-poster", "poster", "folder", "cover", "movie", stem))
                ?.let(::fromSidecar)
            val backdrop = findFirst(
                items,
                listOf("$stem-fanart", "$stem-backdrop", "fanart", "backdrop", "background", "landscape"),
            )?.let(::fromSidecar)
            return poster to backdrop
        }

        fun findGroupNfoFile(group: VideoLibraryGroup): FileItem? {
            val nfos = collect(nfosByDir, group).ifEmpty { return null }
            val stem = group.coverItem.name.substringBeforeLast('.').lowercase()
            return findFirst(nfos, if (group.isSeries) listOf("tvshow", stem) else listOf(stem, "movie", "tvshow"))
        }

        fun findEpisodeNfoFiles(group: VideoLibraryGroup): Map<FileItem, FileItem> =
            if (!group.isSeries || episodeNfoByDirAndStem.isEmpty()) {
                emptyMap()
            } else {
                group.videos.mapNotNull { v ->
                    val key = VideoLibraryGrouper.dirKeyFor(v) to v.name.substringBeforeLast('.').lowercase()
                    episodeNfoByDirAndStem[key]?.let { v to it }
                }.toMap(linkedMapOf())
            }
    }

    fun findSidecarArtwork(group: VideoLibraryGroup, index: SidecarIndex) = index.findSidecarArtwork(group)
    fun findGroupNfoFile(group: VideoLibraryGroup, index: SidecarIndex) = index.findGroupNfoFile(group)
    fun findEpisodeNfoFiles(group: VideoLibraryGroup, index: SidecarIndex) = index.findEpisodeNfoFiles(group)
    fun findSidecarArtwork(group: VideoLibraryGroup, sidecars: List<FileItem>) =
        SidecarIndex(sidecars).findSidecarArtwork(group)
    fun findGroupNfoFile(group: VideoLibraryGroup, sidecars: List<FileItem>) =
        SidecarIndex(sidecars).findGroupNfoFile(group)
    fun findEpisodeNfoFiles(group: VideoLibraryGroup, sidecars: List<FileItem>) =
        SidecarIndex(sidecars).findEpisodeNfoFiles(group)
}
