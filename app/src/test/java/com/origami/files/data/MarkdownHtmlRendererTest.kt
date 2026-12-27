package com.origami.files.data

import com.origami.files.ui.theme.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MarkdownHtmlRendererTest {

    @Test fun nestedListsShareTheBlockDepthLimit() {
        for (marker in listOf("- ", "- [ ] ")) {
            val markdown = (0 until 70).joinToString("\n") { "  ".repeat(it) + marker + "item $it" }
            val html = MarkdownHtmlRenderer.render(markdown)
            assertEquals(64, Regex("<ul>").findAll(html).count())
            assertEquals(64, Regex("</ul>").findAll(html).count())
            assertTrue(html.contains("item 69"))
        }
    }

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun detectsMarkdownExtensionsCaseInsensitively() {
        assertTrue(MarkdownHtmlRenderer.isMarkdownExtension("md"))
        assertTrue(MarkdownHtmlRenderer.isMarkdownExtension("MD"))
        assertTrue(MarkdownHtmlRenderer.isMarkdownExtension("markdown"))
        assertTrue(MarkdownHtmlRenderer.isMarkdownExtension("mkd"))
        assertTrue(MarkdownHtmlRenderer.isMarkdownExtension("mdown"))
        assertTrue(MarkdownHtmlRenderer.isMarkdownExtension("mdx"))
        assertFalse(MarkdownHtmlRenderer.isMarkdownExtension("txt"))
        assertFalse(MarkdownHtmlRenderer.isMarkdownExtension("kt"))
        assertFalse(MarkdownHtmlRenderer.isMarkdownExtension(""))
    }

    @Test
    fun rendersHeadingsAndDeduplicatesAnchorIds() {
        val md = """
            # Title
            ## Section
            ## Section
            Subheading
            ---
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertTrue(html.contains("<h1 id=\"title\">Title</h1>"))
        assertTrue(html.contains("<h2 id=\"section\">Section</h2>"))
        assertTrue(html.contains("<h2 id=\"section-1\">Section</h2>"))
        assertTrue(html.contains("<h2 id=\"subheading\">Subheading</h2>"))
    }

    @Test
    fun rendersInlineStylesAndPreservesSnakeCaseIdentifiers() {
        val md = "Use **bold**, *italic*, ***both***, ~~old~~, `code`, and `snake_case_name` or foo_bar_baz with \\*escaped\\*."
        val html = MarkdownHtmlRenderer.render(md)

        assertTrue(html.contains("<strong>bold</strong>"))
        assertTrue(html.contains("<em>italic</em>"))
        assertTrue(html.contains("<strong><em>both</em></strong>"))
        assertTrue(html.contains("<del>old</del>"))
        assertTrue(html.contains("<code>code</code>"))
        assertTrue(html.contains("foo_bar_baz"))
        assertFalse(html.contains("foo<em>bar</em>baz"))
        assertTrue(html.contains("*escaped*"))
    }

    @Test
    fun rendersListsNestedListsAndTaskLists() {
        val md = """
            - [ ] Todo item
            - [x] Done item
              - Nested bullet

            3. Third item
            4. Fourth item
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertTrue(html.contains("class=\"task-item\""))
        assertTrue(html.contains("class=\"task-box\""))
        assertTrue(html.contains("class=\"task-box checked\""))
        assertTrue(html.contains("Nested bullet"))
        assertTrue(html.contains("<ol start=\"3\">"))
        assertTrue(html.contains("<li>Third item</li>"))
    }

    @Test
    fun rendersGfmTableWithAlignmentsAndEscapedPipes() {
        val md = """
            | Name | Count | Notes |
            | :--- | :---: | ---: |
            | Alpha | 42 | a \| b |
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertTrue(html.contains("<div class=\"table-wrap\"><table>"))
        assertTrue(html.contains("<th style=\"text-align:left\">Name</th>"))
        assertTrue(html.contains("<th style=\"text-align:center\">Count</th>"))
        assertTrue(html.contains("<th style=\"text-align:right\">Notes</th>"))
        assertTrue(html.contains("<td style=\"text-align:right\">a | b</td>"))
    }

    @Test
    fun rendersFencedCodeBlockWithLanguageAndHighlighting() {
        val md = """
            ```kotlin
            // greeting
            val count = 3
            val msg = "hello"
            ```
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertTrue(html.contains("<div class=\"code-lang\">kotlin</div>"))
        assertTrue(html.contains("<span class=\"tok-com\">// greeting</span>"))
        assertTrue(html.contains("<span class=\"tok-kw\">val</span>"))
        assertTrue(html.contains("<span class=\"tok-num\">3</span>"))
        assertTrue(html.contains("<span class=\"tok-str\">&quot;hello&quot;</span>") || html.contains("<span class=\"tok-str\">\"hello\"</span>"))
    }

    @Test
    fun rendersBlockquotesAndGithubCallouts() {
        val md = """
            > Simple quote
            > > Nested quote

            > [!WARNING]
            > Watch out for edge cases.
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertTrue(html.contains("<blockquote><p>Simple quote</p><blockquote><p>Nested quote</p></blockquote></blockquote>"))
        assertTrue(html.contains("<div class=\"callout callout-warning\">"))
        assertTrue(html.contains("<div class=\"callout-title\">Warning</div>"))
        assertTrue(html.contains("Watch out for edge cases."))
    }

    @Test
    fun rendersFrontMatterAndReferenceLinks() {
        val md = """
            ---
            title: Origami Notes
            author: Team
            ---

            See [Docs][docs] and <https://example.com>.

            [docs]: https://example.com/docs "Documentation"
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertTrue(html.contains("<div class=\"front-matter\">"))
        assertTrue(html.contains("<th>title</th><td>Origami Notes</td>"))
        assertTrue(html.contains("<a href=\"https://example.com/docs\" title=\"Documentation\">Docs</a>"))
        assertTrue(html.contains("<a href=\"https://example.com\">https://example.com</a>"))
    }

    @Test
    fun escapesRawHtmlAndBlocksDangerousSchemes() {
        val md = """
            <script>alert(1)</script>
            [bad](javascript:alert(1))
            [local](file:///etc/passwd)
            [ok](#section)
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md)
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertFalse(html.contains("javascript:"))
        assertFalse(html.contains("file:///etc/passwd"))
        assertTrue(html.contains("<a href=\"#section\">ok</a>"))
    }

    @Test
    fun inlinesLocalImagesSafelyAndBlocksPathTraversal() {
        val root = tempFolder.newFolder("docs")
        val secretOutside = tempFolder.newFile("secret.png")
        secretOutside.writeBytes(byteArrayOf(1, 2, 3, 4))

        val subDir = File(root, "assets").apply { mkdirs() }
        val localImg = File(subDir, "icon.png")
        localImg.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))

        val md = """
            ![Local Icon](assets/icon.png)
            ![Secret](../secret.png)
            ![Remote](https://example.com/pic.png)
        """.trimIndent()

        val html = MarkdownHtmlRenderer.render(md, baseDirectory = root)
        assertTrue(html.contains("src=\"data:image/png;base64,"))
        assertTrue(html.contains("alt=\"Local Icon\""))
        // Traversal and remote images fall back to offline placeholder
        assertTrue(html.contains("class=\"img-fallback\""))
        assertTrue(html.contains("Secret"))
        assertTrue(html.contains("Remote"))
    }

    @Test
    fun blocksDataUriAttributeInjectionAndEnforcesSvgCap() {
        // Real no-space payload that parses into renderImageHtml and previously broke out of src="..."
        val evil = """
            ![xss](data:image/png;base64,"/><style>body{display:none}</style><a/href="https://evil.com">click</a><img/x=")
            ![good](data:image/png;base64,iVBORw0KGgo=)
        """.trimIndent()
        val html = MarkdownHtmlRenderer.render(evil)
        assertFalse(html.contains("https://evil.com"))
        assertFalse(html.contains("<style>body{display:none}</style>"))
        assertTrue(html.contains("class=\"img-fallback\""))
        assertTrue(html.contains("src=\"data:image/png;base64,iVBORw0KGgo=\""))

        val root = tempFolder.newFolder("svgdocs")
        val bigSvg = File(root, "huge.svg")
        bigSvg.writeText("<svg>" + "a".repeat(300 * 1024) + "</svg>")
        val svgHtml = MarkdownHtmlRenderer.render("![Huge](huge.svg)", baseDirectory = root)
        assertTrue(svgHtml.contains("class=\"img-fallback\""))
        assertFalse(svgHtml.contains("data:image/svg+xml"))
    }

    @Test
    fun renderDocumentStreamsLocalImagesViaVirtualOriginWithoutBase64() {
        val root = tempFolder.newFolder("vdocs")
        val img = File(root, "diagram.png").apply {
            writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        }
        val doc = MarkdownHtmlRenderer.renderDocument(
            markdown = "![Diagram](diagram.png)\n![Again](diagram.png)\n![Escape](../outside.png)",
            baseDirectory = root,
        )
        assertEquals(1, doc.localImages.size)
        assertEquals(img.canonicalFile, doc.localImages["0"]?.file)
        assertEquals("image/png", doc.localImages["0"]?.mimeType)
        assertTrue(doc.html.contains("src=\"${MarkdownHtmlRenderer.VIRTUAL_IMAGE_PREFIX}0\""))
        assertFalse(doc.html.contains("data:image/png;base64"))
        assertTrue(doc.html.contains("class=\"img-fallback\""))
    }

    @Test
    fun fixesSetextHeadingWithPipeNestedTaskSublistAndFourSpaceListContinuation() {
        val setext = "Foo | Bar\n---"
        val setextHtml = MarkdownHtmlRenderer.render(setext)
        assertTrue(setextHtml.contains("<h2 id=\"foo-bar\">Foo | Bar</h2>"))
        assertFalse(setextHtml.contains("<table>"))

        val nestedTask = """
            - [x] Done item
              - Nested bullet
        """.trimIndent()
        val taskHtml = MarkdownHtmlRenderer.render(nestedTask)
        // Nested <ul> must sit inside <div class="task-body"> so flex layout renders it underneath
        assertTrue(taskHtml.contains("<div class=\"task-body\">Done item<ul><li>Nested bullet</li></ul></div>"))

        val fourSpaceNested = """
            - Parent
                - Child
                    Continuation line
        """.trimIndent()
        val fourSpaceHtml = MarkdownHtmlRenderer.render(fourSpaceNested)
        assertFalse(fourSpaceHtml.contains("<pre><code>"))
        assertTrue(fourSpaceHtml.contains("Child"))
        assertTrue(fourSpaceHtml.contains("Continuation line"))

        // All Markdown extensions route to DOCUMENT so tapping opens CodeTextPreviewScreen
        for (ext in listOf("md", "markdown", "mkd", "mdown", "mdx")) {
            assertEquals(FileCategory.DOCUMENT, FileCategory.fromExtension(ext))
        }
    }

    @Test fun paragraphEndShortcutAndLiteralPlusInImageName() {
        val root = tempFolder.newFolder()
        File(root, "a+b.png").writeBytes(byteArrayOf(1, 2, 3))
        val html = MarkdownHtmlRenderer.render("![a](a+b.png)\n\n[ref]\n\n[ref]: https://example.com", baseDirectory = root)
        assertTrue(html.contains("href=\"https://example.com"))
        assertTrue(html.contains("data:image/png;base64,"))
    }

}
