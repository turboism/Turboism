package dev.turboism.plugin.mcp.domain.common;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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

    private static final String MODELING_REFERENCE_PATH = "/META-INF/turboism/modeling-reference.md";
    private static final String ADVANCED_RIGGING_REFERENCE_PATH =
            "/META-INF/turboism/guides/advanced-rigging-reference.md";
    private static final String FACE_HEAD_REFINEMENT_REFERENCE_PATH =
            "/META-INF/turboism/guides/face-head-refinement-reference.md";
    private static final String LIVE2D_CONCEPTS_PATH = "/META-INF/turboism/guides/live2d-concepts.md";
    private static final String CUBISM5_ADVANCED_FEATURES_PATH =
            "/META-INF/turboism/guides/cubism5-advanced-features.md";
    private static final String LIVE2D_ANIMATION_REFERENCE_PATH =
            "/META-INF/turboism/guides/live2d-animation-reference.md";
    private static final String PLUGIN_DEVELOPMENT_PATH = "/META-INF/turboism/guides/plugin-development.md";
    private static final String MODELING_REFERENCE_NAME = "modeling-reference";
    private static final String ADVANCED_RIGGING_REFERENCE_NAME = "advanced-rigging-reference";
    private static final String FACE_HEAD_REFINEMENT_REFERENCE_NAME = "face-head-refinement-reference";
    private static final String LIVE2D_CONCEPTS_NAME = "live2d-concepts";
    private static final String CUBISM5_ADVANCED_FEATURES_NAME = "cubism5-advanced-features";
    private static final String LIVE2D_ANIMATION_REFERENCE_NAME = "live2d-animation-reference";
    private static final String PLUGIN_DEVELOPMENT_NAME = "plugin-development";
    private static final String MODELING_REFERENCE_TITLE = "Live2D Modeling Reference";
    private static final String ADVANCED_RIGGING_REFERENCE_TITLE = "Advanced Rigging Reference";
    private static final String FACE_HEAD_REFINEMENT_REFERENCE_TITLE = "Face and Head Refinement Reference";
    private static final String LIVE2D_CONCEPTS_TITLE = "Live2D Cubism Concepts";
    private static final String CUBISM5_ADVANCED_FEATURES_TITLE = "Cubism 5 Advanced Features Reference";
    private static final String LIVE2D_ANIMATION_REFERENCE_TITLE = "Live2D Animation Reference";
    private static final String PLUGIN_DEVELOPMENT_TITLE = "Turboism Plugin Development Guide";
    private static final String MODELING_REFERENCE_DESCRIPTION =
            "Live2D rigging guide for connected-layer deformation, proportion-based head and body motion, hair coverage, blink lash grids, optional bindings, physics and texture atlas packing.";
    private static final String ADVANCED_RIGGING_REFERENCE_DESCRIPTION =
            "Advanced Live2D rigging reference for deformer planning, Reversed Masks, head refinement, chest and garment physics, joint helpers, facial micro-motion and final verification.";
    private static final String FACE_HEAD_REFINEMENT_REFERENCE_DESCRIPTION =
            "Face and head refinement reference for artwork layers, chin-line Reversed Masks, pose-driven shadow handoff, nose-bridge alignment, corner correction, closed-eye QA, dense mouth grids and eye symmetry.";
    private static final String LIVE2D_CONCEPTS_DESCRIPTION =
            "Live2D Cubism concepts reference for file formats, model objects, deformers, parameters, Blend Shapes, interpolation, physics, animation and SDK runtime contracts.";
    private static final String CUBISM5_ADVANCED_FEATURES_DESCRIPTION =
            "Cubism 5 advanced feature reference for Glue workflows, Skinning, Apply 3D Rotation Expression, AI generators, 5.2 shape tools, 5.3 brushes, Offscreen Drawing, Blend Modes and VTuber SDK 5.0 limits.";
    private static final String LIVE2D_ANIMATION_REFERENCE_DESCRIPTION =
            "Live2D animation reference for output-route selection, scene setup, keyframing, Onion Skin, Graph Editor curves, follow-through, seamless loops, physics and lip-sync baking, and export.";
    private static final String PLUGIN_DEVELOPMENT_DESCRIPTION =
            "Turboism plugin development workflow for Java plugins, Python plugins and Python scripts with Python SDK generation, manifests, lifecycle, packaging, installation, enablement, submission and official documentation links.";
    private static final String MIME_TYPE_MARKDOWN = "text/markdown";

    private static final String KEY_URI = "uri";
    private static final String KEY_NAME = "name";
    private static final String KEY_TITLE = "title";
    private static final String KEY_DESCRIPTION = "description";
    private static final String KEY_MIME_TYPE = "mimeType";
    private static final String KEY_TEXT = "text";

    private static final String UNAVAILABLE_MESSAGE = "Bundled guide resource is unavailable.";

    private static final List<Guide> GUIDES = List.of(
            new Guide(
                    MODELING_REFERENCE,
                    MODELING_REFERENCE_NAME,
                    MODELING_REFERENCE_TITLE,
                    MODELING_REFERENCE_DESCRIPTION,
                    loadBundledText(MODELING_REFERENCE_PATH)),
            new Guide(
                    ADVANCED_RIGGING_REFERENCE,
                    ADVANCED_RIGGING_REFERENCE_NAME,
                    ADVANCED_RIGGING_REFERENCE_TITLE,
                    ADVANCED_RIGGING_REFERENCE_DESCRIPTION,
                    loadBundledText(ADVANCED_RIGGING_REFERENCE_PATH)),
            new Guide(
                    FACE_HEAD_REFINEMENT_REFERENCE,
                    FACE_HEAD_REFINEMENT_REFERENCE_NAME,
                    FACE_HEAD_REFINEMENT_REFERENCE_TITLE,
                    FACE_HEAD_REFINEMENT_REFERENCE_DESCRIPTION,
                    loadBundledText(FACE_HEAD_REFINEMENT_REFERENCE_PATH)),
            new Guide(
                    LIVE2D_CONCEPTS,
                    LIVE2D_CONCEPTS_NAME,
                    LIVE2D_CONCEPTS_TITLE,
                    LIVE2D_CONCEPTS_DESCRIPTION,
                    loadBundledText(LIVE2D_CONCEPTS_PATH)),
            new Guide(
                    CUBISM5_ADVANCED_FEATURES,
                    CUBISM5_ADVANCED_FEATURES_NAME,
                    CUBISM5_ADVANCED_FEATURES_TITLE,
                    CUBISM5_ADVANCED_FEATURES_DESCRIPTION,
                    loadBundledText(CUBISM5_ADVANCED_FEATURES_PATH)),
            new Guide(
                    LIVE2D_ANIMATION_REFERENCE,
                    LIVE2D_ANIMATION_REFERENCE_NAME,
                    LIVE2D_ANIMATION_REFERENCE_TITLE,
                    LIVE2D_ANIMATION_REFERENCE_DESCRIPTION,
                    loadBundledText(LIVE2D_ANIMATION_REFERENCE_PATH)),
            new Guide(
                    PLUGIN_DEVELOPMENT,
                    PLUGIN_DEVELOPMENT_NAME,
                    PLUGIN_DEVELOPMENT_TITLE,
                    PLUGIN_DEVELOPMENT_DESCRIPTION,
                    loadBundledText(PLUGIN_DEVELOPMENT_PATH)));

    private McpGuideResources() {}

    /**
     * Returns the read-only MCP resource catalog for bundled modeling guides.
     *
     * @return the result
     */
    public static McpResourceCatalog catalog() {
        final List<Map<String, Object>> descriptors =
                GUIDES.stream().map(Guide::descriptor).toList();
        return new McpResourceCatalog(descriptors, List.of(), McpGuideResources::read);
    }

    private static List<Map<String, Object>> read(final String uri) {
        for (final Guide guide : GUIDES) {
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

    private record Guide(String uri, String name, String title, String description, String content) {
        private Map<String, Object> descriptor() {
            return linked(
                    entry(KEY_URI, uri),
                    entry(KEY_NAME, name),
                    entry(KEY_TITLE, title),
                    entry(KEY_DESCRIPTION, description),
                    entry(KEY_MIME_TYPE, MIME_TYPE_MARKDOWN));
        }
    }
}
