package dev.turboism.plugin.mcp.support;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Single source of truth for the seven bundled read-only MCP Markdown guides.
 */
public final class McpBundledGuides {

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

    private static final List<GuideSource> ALL = List.of(
            new GuideSource(
                    McpProtocolConstants.MODELING_REFERENCE,
                    "modeling-reference",
                    "Live2D Modeling Reference",
                    "Live2D rigging guide for connected-layer deformation, proportion-based head and body motion, hair coverage, blink lash grids, optional bindings, physics and texture atlas packing.",
                    loadBundledText(MODELING_REFERENCE_PATH)),
            new GuideSource(
                    McpProtocolConstants.ADVANCED_RIGGING_REFERENCE,
                    "advanced-rigging-reference",
                    "Advanced Rigging Reference",
                    "Advanced Live2D rigging reference for deformer planning, Reversed Masks, head refinement, chest and garment physics, joint helpers, facial micro-motion and final verification.",
                    loadBundledText(ADVANCED_RIGGING_REFERENCE_PATH)),
            new GuideSource(
                    McpProtocolConstants.FACE_HEAD_REFINEMENT_REFERENCE,
                    "face-head-refinement-reference",
                    "Face and Head Refinement Reference",
                    "Face and head refinement reference for artwork layers, chin-line Reversed Masks, pose-driven shadow handoff, nose-bridge alignment, corner correction, closed-eye QA, dense mouth grids and eye symmetry.",
                    loadBundledText(FACE_HEAD_REFINEMENT_REFERENCE_PATH)),
            new GuideSource(
                    McpProtocolConstants.LIVE2D_CONCEPTS,
                    "live2d-concepts",
                    "Live2D Cubism Concepts",
                    "Live2D Cubism concepts reference for file formats, model objects, deformers, parameters, Blend Shapes, interpolation, physics, animation and SDK runtime contracts.",
                    loadBundledText(LIVE2D_CONCEPTS_PATH)),
            new GuideSource(
                    McpProtocolConstants.CUBISM5_ADVANCED_FEATURES,
                    "cubism5-advanced-features",
                    "Cubism 5 Advanced Features Reference",
                    "Cubism 5 advanced feature reference for Glue workflows, Skinning, Apply 3D Rotation Expression, AI generators, 5.2 shape tools, 5.3 brushes, Offscreen Drawing, Blend Modes and VTuber SDK 5.0 limits.",
                    loadBundledText(CUBISM5_ADVANCED_FEATURES_PATH)),
            new GuideSource(
                    McpProtocolConstants.LIVE2D_ANIMATION_REFERENCE,
                    "live2d-animation-reference",
                    "Live2D Animation Reference",
                    "Live2D animation reference for output-route selection, scene setup, keyframing, Onion Skin, Graph Editor curves, follow-through, seamless loops, physics and lip-sync baking, and export.",
                    loadBundledText(LIVE2D_ANIMATION_REFERENCE_PATH)),
            new GuideSource(
                    McpProtocolConstants.PLUGIN_DEVELOPMENT,
                    "plugin-development",
                    "Turboism Plugin Development Guide",
                    "Turboism plugin development workflow for Java plugins, Python plugins and Python scripts with Python SDK generation, manifests, lifecycle, packaging, installation, enablement, submission and official documentation links.",
                    loadBundledText(PLUGIN_DEVELOPMENT_PATH)));

    private McpBundledGuides() {}

    /**
     * Returns all bundled guide descriptors and Markdown contents in canonical registration order.
     *
     * @return immutable list of bundled guides
     */
    public static List<GuideSource> all() {
        return ALL;
    }

    private static String loadBundledText(final String resourcePath) {
        try (InputStream stream = McpBundledGuides.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            return null;
        }
    }

    /**
     * Immutable metadata and raw Markdown body for a single bundled MCP guide.
     *
     * @param uri canonical {@code turboism://guides/...} resource URI
     * @param id short guide identifier (for example {@code modeling-reference})
     * @param title human-readable guide title
     * @param description concise guide summary
     * @param content full UTF-8 Markdown content, or {@code null} if unavailable
     */
    public record GuideSource(String uri, String id, String title, String description, String content) {}
}
