package dev.turboism.plugin.mcp;

import static dev.turboism.plugin.mcp.McpSchemas.entry;
import static dev.turboism.plugin.mcp.McpSchemas.linked;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** Exposes bundled read-only Live2D modeling documentation as static MCP resources. */
final class McpGuideResources {

    static final String MODELING_REFERENCE = "turboism://guides/modeling-reference";

    private static final String MODELING_REFERENCE_PATH = "/META-INF/turboism/modeling-reference.md";
    private static final String MODELING_REFERENCE_NAME = "modeling-reference";
    private static final String MODELING_REFERENCE_TITLE = "Live2D Modeling Reference";
    private static final String MODELING_REFERENCE_DESCRIPTION =
            "Live2D rigging guide for connected-layer deformation, proportion-based head and body motion, hair coverage, blink lash grids, optional bindings, physics and texture atlas packing.";
    private static final String MIME_TYPE_MARKDOWN = "text/markdown";

    private static final String KEY_URI = "uri";
    private static final String KEY_NAME = "name";
    private static final String KEY_TITLE = "title";
    private static final String KEY_DESCRIPTION = "description";
    private static final String KEY_MIME_TYPE = "mimeType";
    private static final String KEY_TEXT = "text";

    private static final String UNAVAILABLE_MESSAGE = "Bundled Live2D modeling reference resource is unavailable.";

    private static final String BUNDLED_MODELING_REFERENCE = loadBundledText(MODELING_REFERENCE_PATH);

    private McpGuideResources() {}

    /** Returns the read-only MCP resource catalog for bundled modeling guides. */
    static McpResourceCatalog catalog() {
        final Map<String, Object> descriptor = linked(
                entry(KEY_URI, MODELING_REFERENCE),
                entry(KEY_NAME, MODELING_REFERENCE_NAME),
                entry(KEY_TITLE, MODELING_REFERENCE_TITLE),
                entry(KEY_DESCRIPTION, MODELING_REFERENCE_DESCRIPTION),
                entry(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN));
        return new McpResourceCatalog(List.of(descriptor), List.of(), McpGuideResources::read);
    }

    private static List<Map<String, Object>> read(final String uri) {
        if (!MODELING_REFERENCE.equals(uri)) {
            throw new McpResourceCatalog.ResourceNotFound(uri);
        }
        if (BUNDLED_MODELING_REFERENCE == null || BUNDLED_MODELING_REFERENCE.isBlank()) {
            throw new UnsupportedOperationException(UNAVAILABLE_MESSAGE);
        }
        return List.of(linked(
                entry(KEY_URI, MODELING_REFERENCE),
                entry(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN),
                entry(KEY_TEXT, BUNDLED_MODELING_REFERENCE)));
    }

    private static String loadBundledText(final String resourcePath) {
        try (InputStream stream = McpGuideResources.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            return null;
        }
    }
}
