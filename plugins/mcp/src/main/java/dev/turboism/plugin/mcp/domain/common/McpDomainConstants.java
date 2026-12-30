package dev.turboism.plugin.mcp.domain.common;

/**
 * Shared MCP domain tool names, resource URIs, and media/limit constants referenced across
 * domain sub-packages without introducing reverse dependencies into {@code domain.common}.
 */
public final class McpDomainConstants {

    /** Tool name for keyform management. */
    public static final String KEYFORM_MANAGE_TOOL = "turboism.authoring.keyforms.manage";
    /** Tool name for declarative authoring intent compilation. */
    public static final String AUTHORING_INTENT_COMPILE_TOOL = "turboism.authoring.intent.compile";
    /** Tool name for declarative authoring intent atomic execution. */
    public static final String AUTHORING_INTENT_APPLY_TOOL = "turboism.authoring.intent.apply";
    /** Tool name for typed parameter writes. */
    public static final String PARAMETERS_WRITE_TOOL = "turboism.parameters.write";
    /** Tool name for typed physics writes. */
    public static final String PHYSICS_APPLY_TOOL = "turboism.physics.apply";
    /** Tool name for blend shape application. */
    public static final String BLEND_SHAPE_APPLY_TOOL = "turboism.authoring.blend_shapes.apply";
    /** Tool name for parameter interpolation application. */
    public static final String PARAMETER_INTERPOLATION_APPLY_TOOL = "turboism.authoring.interpolation.apply";
    /** Tool name for visual interpolation inspection. */
    public static final String INTERPOLATION_INSPECT_TOOL = "turboism.render.interpolation";
    /** Maximum poses / interpolation frames per batch request. */
    public static final int MAX_POSE_FRAMES = 9;
    /** Maximum interpolation output media artifacts per request. */
    public static final int MAX_INTERPOLATION_OUTPUTS = 3;
    /** MIME type for animated GIF interpolation previews. */
    public static final String GIF_MIME = "image/gif";
    /** Resource URI for the active document summary. */
    public static final String ACTIVE_DOCUMENT_URI = "turboism://active/document";
    /** Resource URI for the active model overview. */
    public static final String MODEL_OVERVIEW_URI = "turboism://active/model/overview";
    /** Resource URI for active model clipping masks. */
    public static final String CLIP_MASKS_URI = "turboism://active/model/clip-masks";
    /** Resource URI for active model parameters. */
    public static final String PARAMETERS_URI = "turboism://active/model/parameters";

    private McpDomainConstants() {}
}
