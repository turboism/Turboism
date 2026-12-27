package dev.turboism.plugin.mcp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class McpPluginDevelopmentGuideTest {

    private static final String GUIDE_RESOURCE = "/META-INF/turboism/guides/plugin-development.md";
    private static final Pattern MAX_ARTIFACT_BYTES_PATTERN =
            Pattern.compile("MAX_ARTIFACT_BYTES\\s*=\\s*(\\d+)L\\s*\\*\\s*1024L\\s*\\*\\s*1024L");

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
        assertFalse(
                guide.contains("defaults `requiresCubism` to `false` when omitted"),
                "Guide must not claim Plugin Directory preflight defaults requiresCubism to false when omitted");
        assertFalse(
                guide.contains("keep catalog-distributed ZIPs at or below `16 MiB`"),
                "Guide must not require catalog-distributed Python ZIPs to stay at or below 16 MiB");
        assertFalse(
                guide.contains("recommended cap of `16 MiB`"),
                "Guide must not claim PluginCatalogVerifier enforces a 16 MiB cap");

        assertTrue(
                guide.contains("dedicated companion CPython worker"),
                "Guide must document the dedicated companion CPython worker model for full-lifecycle Python plugins");
        assertTrue(
                guide.contains("spawnWorker"),
                "Guide must mention dedicated worker spawning via spawnWorker for elevated scripts");

        assertTrue(
                guide.contains("Omitting `environment` or setting it to `null` defaults `requiresCubism` to `true`"),
                "Guide must document that omitting or null environment defaults requiresCubism to true across all schema versions");
        assertTrue(
                guide.contains(
                        "only an explicit `environment` object that omits `requiresCubism` defaults it to `false`"),
                "Guide must document the schema v3-v5 explicit-object exception for requiresCubism");
        assertTrue(
                guide.contains("Plugin Directory preflight requires a root `cubism-versions.json` sidecar file"),
                "Guide must document that requiresCubism: true requires root cubism-versions.json in preflight");

        assertTrue(
                guide.contains("turboism.plugin-cubism-versions/v1"),
                "Guide must document the cubism-versions.json sidecar format");
        assertTrue(
                guide.contains("--cubism-versions"),
                "Guide must document plugin_cli.py --cubism-versions scaffolding flag");
        assertTrue(
                guide.contains("--full-feature-versions"),
                "Guide must document plugin_cli.py --full-feature-versions scaffolding flag");

        final int expectedMaxArtifactMiB = resolveCatalogVerifierMaxArtifactMiB();
        final long expectedMaxArtifactBytes = expectedMaxArtifactMiB * 1024L * 1024L;
        assertTrue(
                guide.contains("PluginCatalogVerifier.MAX_ARTIFACT_BYTES = " + expectedMaxArtifactMiB + " MiB"),
                "Guide must align with PluginCatalogVerifier.MAX_ARTIFACT_BYTES (" + expectedMaxArtifactMiB + " MiB)");
        assertTrue(
                guide.contains("`" + expectedMaxArtifactBytes + "` bytes"),
                "Guide must document the exact Beta artifact byte cap (" + expectedMaxArtifactBytes + " bytes)");
        assertTrue(
                guide.contains("Stable-channel (`<= 0.70.16`) Java plugins"),
                "Guide must scope the 16 MiB cap to Stable-channel (<= 0.70.16) Java plugins only");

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

    private static int resolveCatalogVerifierMaxArtifactMiB() throws Exception {
        final Path verifierSource = resolveRepoRoot()
                .resolve("runtime/src/main/java/dev/turboism/pluginmanagement/PluginCatalogVerifier.java");
        assertTrue(
                Files.isRegularFile(verifierSource),
                "Expected PluginCatalogVerifier.java at " + verifierSource.toAbsolutePath());
        final String source = Files.readString(verifierSource, StandardCharsets.UTF_8);
        final Matcher matcher = MAX_ARTIFACT_BYTES_PATTERN.matcher(source);
        assertTrue(matcher.find(), "Expected MAX_ARTIFACT_BYTES = <N>L * 1024L * 1024L constant in " + verifierSource);
        return Integer.parseInt(matcher.group(1));
    }

    private static Path resolveRepoRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null) {
            if (Files.isRegularFile(current.resolve("settings.gradle.kts"))
                    && Files.isDirectory(current.resolve("plugins/mcp"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException(
                "Unable to locate repository root from " + Path.of("").toAbsolutePath());
    }
}
