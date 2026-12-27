package com.origami.files.data

import org.jsoup.nodes.DataNode
import org.jsoup.nodes.Document

private val resourceTypes = mapOf(
    "css" to "text/css",
    "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "png" to "image/png",
    "gif" to "image/gif", "webp" to "image/webp", "avif" to "image/avif", "svg" to "image/svg+xml",
    "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf", "otf" to "font/otf",
)

// Some older books use application/octet-stream or omit resources from the manifest.
internal fun resourceMime(path: String, declared: String): String? =
    resourceTypes[path.substringAfterLast('.', "").lowercase()] ?: declared.takeIf { it in resourceTypes.values }

internal fun Document.needsBookLayout(): Boolean =
    selectFirst("style, link[rel=stylesheet], [style], table, ruby, svg, math, img, picture, pre, [dir], meta[name=viewport]") != null

// Keep the original HTML/body, class names, hierarchy and style order for publisher selectors.
// The WebView client separately enforces an offline resource policy and blocks all book scripts.
internal fun Document.readerHtml(path: String): EpubContent.Styled {
    val viewport = selectFirst("meta[name=viewport]")?.attr("content").orEmpty()
    val width = Regex("""(?i)\bwidth\s*=\s*(\d+)\b""").find(viewport)?.groupValues?.get(1)?.toIntOrNull()
    val height = Regex("""(?i)\bheight\s*=\s*(\d+)\b""").find(viewport)?.groupValues?.get(1)?.toIntOrNull()
    select("script, iframe, frame, frameset, object, embed, base, meta, portal, audio, video, source[src], " +
        "input, textarea, button, select, foreignObject, animate, set, animateMotion, animateTransform").remove()
    select("form").unwrap()
    for (link in select("link")) {
        if (!link.attr("rel").trim().equals("stylesheet", ignoreCase = true)) link.remove()
    }
    for (style in select("style")) {
        val css = style.data().trim()
        if (css.startsWith("<![CDATA[") && css.endsWith("]]>")) {
            style.empty().appendChild(DataNode(css.removeSurrounding("<![CDATA[", "]]>")))
        }
    }
    for (element in getAllElements()) {
        val attributes = element.attributes().iterator()
        while (attributes.hasNext()) {
            val attr = attributes.next().key.lowercase()
            if (attr.startsWith("on") || attr == "srcdoc" || attr == "ping" || attr == "autofocus" ||
                attr == "contenteditable" || attr == "target" || attr == "download" || attr == "loading"
            ) attributes.remove()
        }
        if (element.normalName() == "a") element.removeAttr("href").removeAttr("xlink:href")
        if (element.hasAttr("xml:lang") && !element.hasAttr("lang")) element.attr("lang", element.attr("xml:lang"))
    }
    outputSettings().prettyPrint(false)
    val fixed = width != null && height != null && width in 1..32768 && height in 1..32768
    if (fixed) {
        head().prependElement("meta").attr("name", "origami-fixed").attr("content", "$width,$height")
    }
    val defaults = if (fixed) {
        "html { overflow: hidden !important; } body { margin: 0; height: 100%; }"
    } else READER_CSS
    head().prependElement("style").appendChild(DataNode(defaults))
    head().prependElement("meta").attr("name", "viewport")
        .attr("content", "width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1")
    head().prependElement("meta").attr("charset", "utf-8")
    return EpubContent.Styled(path, "<!doctype html>" + expectFirst("html").outerHtml(), fixed)
}

private const val READER_CSS = """
html {
    margin: 0 !important; padding: 0 !important; border: 0 !important;
    width: 100vw !important; height: 100vh !important;
    overflow: hidden !important; scroll-behavior: auto !important;
    columns: 1 !important; column-gap: 0 !important; column-fill: auto !important;
    font-size: 18px; line-height: 1.55; overflow-wrap: anywhere; -webkit-text-size-adjust: 100%;
}
body { margin: 0; }
img, svg, video, canvas { max-width: 100%; max-height: 100vh; object-fit: contain; }
table { max-width: 100%; }
tr, figure, img { break-inside: avoid; }
pre { white-space: pre-wrap; }
"""
