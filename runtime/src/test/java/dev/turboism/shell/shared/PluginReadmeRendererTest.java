package dev.turboism.shell.shared;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PluginReadmeRendererTest {

    @Test
    void hidesStoreMetadataFrontMatter() {
        final String html = PluginReadmeRenderer.render("""
            ---
            turboismReadmeSchema: 1
            pluginId: example.plugin
            status: preview
            ---

            # Example Plugin
            """);

        assertTrue(html.contains("<h1>Example Plugin</h1>"));
        assertFalse(html.contains("turboismReadmeSchema"));
        assertFalse(html.contains("pluginId:"));
    }

    @Test
    void rendersCompatibilitySectionWithoutExposingCommentsOrRelativeMarkdown() {
        final String html = PluginReadmeRenderer.render("""
            <!-- compatibility:begin -->
            **Cubism Editor 版本支持：** 5.3.04。
            完整矩阵: [compatibility matrix](../../compatibility/cubism/plugins_zh.md) <!-- compatibility:end -->
            """);

        assertTrue(html.contains("<strong>Cubism Editor 版本支持：</strong> 5.3.04。"));
        assertTrue(
                html.contains(
                        "<a href=\"https://github.com/turboism/Turboism/blob/main/compatibility/cubism/plugins_zh.md\">compatibility matrix</a>"));
        assertFalse(html.contains("compatibility:begin"));
        assertFalse(html.contains("compatibility:end"));
        assertFalse(html.contains("[compatibility matrix]"));
    }

    @Test
    void resolvesLocalizedMatricesWithoutEnablingArbitraryRelativeLinks() {
        for (String suffix : new String[] {"", "_zh", "_ja", "_ko"}) {
            final String filename = "plugins" + suffix + ".md";
            final String html = PluginReadmeRenderer.render("[matrix](../../compatibility/cubism/" + filename + ")");
            assertTrue(html.contains(
                    "href=\"https://github.com/turboism/Turboism/blob/main/compatibility/cubism/" + filename + "\""));
        }
        final String html = PluginReadmeRenderer.render("""
            [Local](../../config.json)
            [Traversal](../../compatibility/cubism/../../config.json)
            """);
        assertFalse(html.contains("<a "));
    }

    @Test
    void hidesMultilineAndInlineCommentsButPreservesCodeExamples() {
        final String html = PluginReadmeRenderer.render("""
            before<!-- hidden
            ```
            still hidden -->after

            `<!-- inline example -->`

            ```html
            <!-- fenced example -->
            ```
            """);

        assertTrue(html.contains("before after"));
        assertFalse(html.contains("hidden"));
        assertTrue(html.contains("<code>&lt;!-- inline example --&gt;</code>"));
        assertTrue(html.contains("<pre><code>&lt;!-- fenced example --&gt;</code></pre>"));
    }

    @Test
    void rendersStoreReadmeTables() {
        final String html = PluginReadmeRenderer.render("""
            | Detail | Value |
            |---|---|
            | Plugin ID | `example.plugin` |
            | Requires Cubism | Yes |
            """);

        assertTrue(html.contains("<table>"));
        assertTrue(html.contains("<th>Detail</th>"));
        assertTrue(html.contains("<td><code>example.plugin</code></td>"));
        assertFalse(html.contains("|---|---|"));
    }

    @Test
    void rendersCommonMarkdownBlocksAndInlineFormatting() {
        final String html = PluginReadmeRenderer.render("""
            # Plugin title

            A **strong** and *emphasized* paragraph with `code`.

            - first
            - second

            1. one
            2. two

            > note

            [Website](https://example.test/docs)
            """);

        assertTrue(html.contains("<h1>Plugin title</h1>"));
        assertTrue(html.contains("<strong>strong</strong>"));
        assertTrue(html.contains("<em>emphasized</em>"));
        assertTrue(html.contains("<code>code</code>"));
        assertTrue(html.contains("<ul>"));
        assertTrue(html.contains("<ol>"));
        assertTrue(html.contains("<blockquote>note</blockquote>"));
        assertTrue(html.contains("href=\"https://example.test/docs\""));
    }

    @Test
    void escapesRawHtmlAndDoesNotCreateUnsafeLinks() {
        final String html = PluginReadmeRenderer.render("""
            <script>alert('x')</script>

            [Local](file:///etc/passwd)
            [Script](javascript:alert(1))
            """);

        assertTrue(html.contains("&lt;script&gt;"));
        assertFalse(html.contains("<script>"));
        assertFalse(html.contains("href=\"file:"));
        assertFalse(html.contains("href=\"javascript:"));
    }

    @Test
    void preservesMarkdownDelimitersInsideHttpsLinkDestinations() {
        final String html = PluginReadmeRenderer.render("[Docs](https://example.test/**segment**/guide)");

        assertTrue(html.contains("href=\"https://example.test/**segment**/guide\""));
        assertFalse(html.contains("href=\"https://example.test/&lt;strong&gt;"));
    }

    @Test
    void rendersFencedCodeAsEscapedPreformattedText() {
        final String html = PluginReadmeRenderer.render("""
            ```java
            if (left < right) {
                return "ok";
            }
            ```
            """);

        assertTrue(html.contains("<pre><code>"));
        assertTrue(html.contains("left &lt; right"));
        assertTrue(html.contains("&quot;ok&quot;"));
    }

    @Test
    void rendersApprovedHttpsPreviewImagesWithEscapedAttributes() {
        final String html = PluginReadmeRenderer.render(
                "![Preview \"1\" <tag>](https://raw.githubusercontent.com/turboism/demo/main/preview.png)");

        assertTrue(html.contains("<img src=\"https://raw.githubusercontent.com/turboism/demo/main/preview.png\""));
        assertTrue(html.contains("alt=\"Preview &quot;1&quot; &lt;tag&gt;\""));
        assertTrue(html.contains("style=\"max-width:100%;\""));
        assertFalse(html.contains("<tag>"));
    }

    @Test
    void fallsBackSafelyForUnapprovedImageHostsAndUnsafeSchemes() {
        final String html = PluginReadmeRenderer.render("""
            ![External](https://evil.example/tracker.png)
            ![Insecure](http://raw.githubusercontent.com/turboism/demo/main/a.png)
            ![Local](file:///etc/passwd)
            ![Script](javascript:alert(1))
            ![Data](data:image/png;base64,AAAA)
            ![Inject](https://plugins.turboism.dev/img.png" onclick="alert(1))
            """);

        assertFalse(html.contains("<img "));
        assertFalse(html.contains("\" onclick="));
        assertTrue(html.contains("&quot;"));
        assertTrue(html.contains("External"));
        assertTrue(html.contains("Insecure"));
        assertTrue(html.contains("Local"));
    }
}
