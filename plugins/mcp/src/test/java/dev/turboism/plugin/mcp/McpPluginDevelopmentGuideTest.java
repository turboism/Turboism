package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

final class McpPluginDevelopmentGuideTest {

    private static final String GUIDE_RESOURCE = "/META-INF/turboism/guides/plugin-development.md";

    @Test
    void bundledPluginDevelopmentGuideMatchesRuntimeAndDocsContracts() throws Exception {
        final String guide;
        try (InputStream stream = McpPluginDevelopmentGuideTest.class.getResourceAsStream(GUIDE_RESOURCE)) {
            assertNotNull(stream, "Bundled plugin-development.md resource must exist");
            guide = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }

        assertFalse(
                guide.contains("Run one worker process for Python operations."),
                "Guide must not claim a single shared worker process for all Python operations");
        assertFalse(
                guide.contains("../../docs/RELEASING.md"),
                "Guide must not contain a broken relative ../../docs/RELEASING.md link");

        assertTrue(
                guide.contains("dedicated companion CPython worker"),
                "Guide must document the dedicated companion CPython worker model for full-lifecycle Python plugins");
        assertTrue(
                guide.contains("spawnWorker"),
                "Guide must mention dedicated worker spawning via spawnWorker for elevated scripts");

        for (final String field : List.of(
                "`format`",
                "`category`",
                "`tags`",
                "`lifecycle`",
                "`capabilities`",
                "`eventExports`",
                "`eventImports`",
                "`eventContracts`")) {
            assertTrue(guide.contains(field), "Guide schema table must document " + field);
        }

        assertTrue(
                guide.contains("`\"py\"` or `\"python\"`"),
                "Guide must document that language accepts both \"py\" and \"python\"");
        assertTrue(guide.contains("`README_ja.md`"), "Guide must document README_ja.md support");
        assertTrue(guide.contains("`README_ko.md`"), "Guide must document README_ko.md support");
        assertTrue(
                guide.contains("https://turboism.dev/docs/en/beta/build-a-plugin/python-sdk"),
                "Guide must link to the Beta Python SDK documentation");
        assertTrue(
                guide.contains("https://github.com/turboism/Turboism/blob/main/docs/RELEASING.md"),
                "Guide must link to the full GitHub URL for docs/RELEASING.md");
    }
}
