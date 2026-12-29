package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.plugin.mcp.support.McpBundledGuides;
import java.util.List;
import java.util.Map;

/** Exposes bundled read-only modeling, face refinement, Cubism feature, animation, and plugin development guides as static MCP resources. */
public final class McpGuideResources {

    /** Cross-package constant or field for modeling reference. */
    public static final String MODELING_REFERENCE = "turboism://guides/modeling-reference";
    /** Cross-package constant or field for advanced rigging reference. */
    public static final String ADVANCED_RIGGING_REFERENCE = "turboism://guides/advanced-rigging-reference";
    /** Cross-package constant or field for face head refinement reference. */
    public static final String FACE_HEAD_REFINEMENT_REFERENCE = "turboism://guides/face-head-refinement-reference";
    /** Cross-package constant or field for live2d concepts. */
    public static final String LIVE2D_CONCEPTS = "turboism://guides/live2d-concepts";
    /** Cross-package constant or field for cubism5 advanced features. */
    public static final String CUBISM5_ADVANCED_FEATURES = "turboism://guides/cubism5-advanced-features";
    /** Cross-package constant or field for live2d animation reference. */
    public static final String LIVE2D_ANIMATION_REFERENCE = "turboism://guides/live2d-animation-reference";
    /** Cross-package constant or field for plugin development. */
    public static final String PLUGIN_DEVELOPMENT = "turboism://guides/plugin-development";

    private static final String MIME_TYPE_MARKDOWN = "text/markdown";

    private static final String KEY_URI = "uri";
    private static final String KEY_NAME = "name";
    private static final String KEY_TITLE = "title";
    private static final String KEY_DESCRIPTION = "description";
    private static final String KEY_MIME_TYPE = "mimeType";
    private static final String KEY_TEXT = "text";

    private static final String UNAVAILABLE_MESSAGE = "Bundled guide resource is unavailable.";

    private McpGuideResources() {}

    /**
     * Returns the read-only MCP resource catalog for bundled modeling guides.
     *
     * @return the result
     */
    public static McpResourceCatalog catalog() {
        final List<Map<String, Object>> descriptors = McpBundledGuides.all().stream()
                .map(McpGuideResources::descriptor)
                .toList();
        return new McpResourceCatalog(descriptors, List.of(), McpGuideResources::read);
    }

    private static List<Map<String, Object>> read(final String uri) {
        for (final McpBundledGuides.GuideSource guide : McpBundledGuides.all()) {
            if (!guide.uri().equals(uri)) {
                continue;
            }
            if (guide.content() == null || guide.content().isBlank()) {
                throw new UnsupportedOperationException(UNAVAILABLE_MESSAGE);
            }
            return List.of(linked(
                    entry(KEY_URI, guide.uri()),
                    entry(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN),
                    entry(KEY_TEXT, guide.content())));
        }
        throw new McpResourceCatalog.ResourceNotFound(uri);
    }

    private static Map<String, Object> descriptor(final McpBundledGuides.GuideSource guide) {
        return linked(
                entry(KEY_URI, guide.uri()),
                entry(KEY_NAME, guide.id()),
                entry(KEY_TITLE, guide.title()),
                entry(KEY_DESCRIPTION, guide.description()),
                entry(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN));
    }
}
