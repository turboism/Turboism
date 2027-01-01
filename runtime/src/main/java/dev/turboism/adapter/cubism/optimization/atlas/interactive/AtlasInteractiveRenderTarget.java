package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Defines reviewed host classes, fields, and method descriptors for interactive Texture Atlas
 * Editor canvas, drag, and viewport optimizations across reviewed Cubism builds.
 *
 * @param digest the digest
 * @param version the version
 * @param generation the generation
 */
public record AtlasInteractiveRenderTarget(HostArtifactDigest digest, String version, Generation generation) {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.atlasInteractiveRender";

    private static final String TABLE = "atlas-interactive-render";

    /** All reviewed Cubism releases carrying the interactive atlas editor. */
    public static final Set<String> SUPPORTED_VERSIONS = TargetClassTable.supportedVersions(TABLE);

    // ---- Table value ids; the reviewed obfuscated names live in the table, not here ----
    private static final String CANVAS_OWNER = "canvasOwner";
    private static final String UNIT_PANEL_OWNER = "unitPanelOwner";
    private static final String CAMERA_OWNER = "cameraOwner";
    private static final String SCROLL_DRAG_OWNER = "scrollDragOwner";
    private static final String INSPECTOR_SYNC_METHOD = "inspectorSyncMethod";
    private static final String INSPECTOR_TABLE_SYNC_METHOD = "inspectorTableSyncMethod";
    private static final String INSPECTOR_ICON_TIMER_METHOD = "inspectorIconTimerMethod";
    private static final String WHEEL_ZOOM_METHOD = "wheelZoomMethod";
    private static final String WHEEL_ZOOM_DESCRIPTOR = "wheelZoomDescriptor";
    private static final String CAMERA_CANVAS_FIELD = "cameraCanvasField";
    private static final String CAMERA_SCROLL_FIELD = "cameraScrollField";
    private static final String ROBOT_MOVE_METHOD = "robotMoveMethod";
    private static final String ROBOT_MOVE_DESCRIPTOR = "robotMoveDescriptor";
    private static final String HI_DPI_ROBOT_HELPER = "hiDpiRobotHelper";
    private static final String STATIC_OVERLAY_COLORS = "staticOverlayColors";
    private static final String EDIT_LAYER_SHAPE_REBUILD_METHOD = "editLayerShapeRebuildMethod";
    private static final String EDIT_LAYER_SHAPE_REBUILD_DESCRIPTOR = "editLayerShapeRebuildDescriptor";
    private static final String EDIT_LAYER_SHAPE_SETTER_METHOD = "editLayerShapeSetterMethod";
    private static final String EDIT_LAYER_SHAPE_SETTER_DESCRIPTOR = "editLayerShapeSetterDescriptor";

    /** Table text marking a member the reviewed build does not declare. */
    private static final String ABSENT_MEMBER = "none";

    private static final String ATLAS_IMPL_PREFIX = "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/";

    /** Shared model-image layer class across every reviewed Cubism build. */
    public static final String EDIT_LAYER_OWNER = ATLAS_IMPL_PREFIX + "TAE__EditLayer_ModelImage";

    /** Shared inspector panel class across every reviewed Cubism build. */
    public static final String INSPECTOR_OWNER = ATLAS_IMPL_PREFIX + OptimizationAtlasHostNames.INSPECTOR_OWNER;

    /** Shared layer edit controller class across every reviewed Cubism build. */
    public static final String EDIT_CONTROLLER_OWNER =
            ATLAS_IMPL_PREFIX + OptimizationAtlasHostNames.EDIT_CONTROLLER_OWNER;

    /** Shared layer update event class delivered to the unit panel listener. */
    public static final String LAYER_UPDATE_EVENT_OWNER =
            ATLAS_IMPL_PREFIX + OptimizationAtlasHostNames.LAYER_UPDATE_EVENT_OWNER;

    /** Shared atlas data-model owner holding overlay fill and stroke colors. */
    public static final String DATA_MODEL_OWNER = ATLAS_IMPL_PREFIX + "TAE_DataModel";

    /** Companion owner for default overlay fill and stroke colors. */
    public static final String DATA_MODEL_COMPANION_OWNER =
            ATLAS_IMPL_PREFIX + OptimizationAtlasHostNames.DATA_MODEL_COMPANION_OWNER;

    /** Render-mode enum owner separating interactive display passes from final atlas bakes. */
    public static final String RENDER_MODE_OWNER = OptimizationAtlasHostNames.RENDER_MODE_OWNER;

    /** Viewport zoom panel owner shared across reviewed builds. */
    public static final String VIEWPORT_CANVAS_OWNER = OptimizationAtlasHostNames.VIEWPORT_CANVAS_OWNER;

    /** Color wrapper owner storing Java AWT colors. */
    public static final String COLOR_OWNER = "com/live2d/type/CColor";

    /** Cursor-warp Robot helper owner. */
    public static final String ROBOT_OWNER = OptimizationAtlasHostNames.ROBOT_OWNER;

    /** Method name of the model-image layer draw routine. */
    public static final String DRAW_EXE_METHOD = "draw_exe";

    /** Method descriptor of {@link #DRAW_EXE_METHOD}. */
    public static final String DRAW_EXE_DESCRIPTOR = OptimizationAtlasHostNames.DRAW_EXE_DESCRIPTOR;

    /** Canvas Swing paint override name. */
    public static final String CANVAS_PAINT_METHOD = "paint";

    /** Method descriptor of {@link #CANVAS_PAINT_METHOD}. */
    public static final String CANVAS_PAINT_DESCRIPTOR = "(Ljava/awt/Graphics;)V";

    /** Canvas internal render helper name. */
    public static final String CANVAS_RENDER_METHOD = OptimizationAtlasHostNames.CANVAS_RENDER_METHOD;

    /** Method descriptor of {@link #CANVAS_RENDER_METHOD}. */
    public static final String CANVAS_RENDER_DESCRIPTOR = "(Ljava/awt/Graphics;Z)V";

    /** Unit-panel layer-update listener method name. */
    public static final String UNIT_LAYER_UPDATED_METHOD = OptimizationAtlasHostNames.UNIT_LAYER_UPDATED_METHOD;

    /** Method descriptor of {@link #UNIT_LAYER_UPDATED_METHOD}. */
    public static final String UNIT_LAYER_UPDATED_DESCRIPTOR = OptimizationAtlasHostNames.UNIT_LAYER_UPDATED_DESCRIPTOR;

    /** Mouse-dragged handler on the atlas scroll-pan listener. */
    public static final String MOUSE_DRAGGED_METHOD = "mouseDragged";

    /** Method descriptor of {@link #MOUSE_DRAGGED_METHOD}. */
    public static final String MOUSE_DRAGGED_DESCRIPTOR = "(Ljava/awt/event/MouseEvent;)V";

    /** Shared void zero-argument descriptor. */
    public static final String VOID_METHOD_DESCRIPTOR = "()V";

    /** Linked camera list accessor method name. */
    public static final String LINKED_CAMERAS_METHOD = OptimizationAtlasHostNames.LINKED_CAMERAS_METHOD;

    /** Method descriptor returning linked camera panels. */
    public static final String ARRAY_LIST_GETTER_DESCRIPTOR = "()Ljava/util/ArrayList;";

    /** Viewport zoom-application method name on {@link #VIEWPORT_CANVAS_OWNER}. */
    public static final String VIEWPORT_SET_ZOOM_METHOD = OptimizationAtlasHostNames.VIEWPORT_SET_ZOOM_METHOD;

    /** Method descriptor of {@link #VIEWPORT_SET_ZOOM_METHOD}. */
    public static final String VIEWPORT_SET_ZOOM_DESCRIPTOR = "(Ljava/awt/Point;D)D";

    /** Layer transform setter whose round-trip overwrite runs in inspector sync. */
    public static final String LAYER_REF_OWNER = OptimizationAtlasHostNames.LAYER_REF_OWNER;

    /** Method name on {@link #LAYER_REF_OWNER}. */
    public static final String SET_TRANSFORM_TO_PARENT_METHOD = "setTransformToParent";

    /** Method descriptor of {@link #SET_TRANSFORM_TO_PARENT_METHOD}. */
    public static final String SET_TRANSFORM_TO_PARENT_DESCRIPTOR =
            OptimizationAtlasHostNames.SET_TRANSFORM_TO_PARENT_DESCRIPTOR;

    /** Shape list field on {@link #EDIT_LAYER_OWNER}. */
    public static final String DRAW_DATA_SHAPES_FIELD = "drawDataShapes";

    /** Field descriptor of {@link #DRAW_DATA_SHAPES_FIELD}. */
    public static final String ARRAY_LIST_DESCRIPTOR = "Ljava/util/ArrayList;";

    /** Data model field on {@link #EDIT_LAYER_OWNER}. */
    public static final String TEX_RELOC_MODEL_FIELD = "texRelocModel";

    /** Field descriptor of {@link #TEX_RELOC_MODEL_FIELD}. */
    public static final String TEX_RELOC_MODEL_DESCRIPTOR = "L" + DATA_MODEL_OWNER + ";";

    /** Legacy boolean field holding active drag state on {@link #LAYER_UPDATE_EVENT_OWNER}. */
    public static final String EVENT_DRAGGING_FIELD = OptimizationAtlasHostNames.EVENT_DRAGGING_FIELD;

    /** Field descriptor of {@link #EVENT_DRAGGING_FIELD}. */
    public static final String BOOLEAN_DESCRIPTOR = "Z";

    /** Trailing 500 ms repaint task key emitted by {@code paint(Graphics)}. */
    public static final String TRAILING_REPAINT_TIMER_KEY = "TexReloc3_UI_LayerUnitPanel_invokelater";

    /** Trailing icon update timer key emitted after inspector sync. */
    public static final String ICON_UPDATE_TIMER_KEY = "TEX_RELOC_UPDATE_ICON";

    /** Viewport scroll-pane accessor name on modern/mid camera panels. */
    public static final String SCROLL_PANE_GETTER_METHOD = OptimizationAtlasHostNames.SCROLL_PANE_GETTER_METHOD;

    /** Scroll pane descriptor. */
    public static final String SCROLL_PANE_GETTER_DESCRIPTOR = "()Ljavax/swing/JScrollPane;";

    /** Viewport canvas getter on camera panels. */
    public static final String VIEWPORT_CANVAS_GETTER_METHOD = OptimizationAtlasHostNames.VIEWPORT_CANVAS_GETTER_METHOD;

    /** Viewport canvas getter descriptor. */
    public static final String VIEWPORT_CANVAS_GETTER_DESCRIPTOR =
            OptimizationAtlasHostNames.VIEWPORT_CANVAS_GETTER_DESCRIPTOR;

    /** Total number of rewritten host classes required across all reviewed builds. */
    public static final int EXPECTED_MATCHES = 6;

    /** Total number of injected weave sites required across all reviewed builds. */
    public static final int EXPECTED_SITES = 16;

    /** Default legacy overlay fill ARGB used when no customizable color exists. */
    public static final int LEGACY_FILL_ARGB = 0x4001FFFF;

    /** Default legacy overlay stroke ARGB used when no customizable color exists. */
    public static final int LEGACY_STROKE_ARGB = 0x20FF0000;

    /**
     * Reviewed atlas-editor obfuscation matrix for one generation.
     *
     * <p>The {@code atlas-interactive-render} target-class table owns every obfuscated owner,
     * member, descriptor, and flag, so a newly reviewed generation changes data only.</p>
     *
     * @param canvasOwner the canvas owner
     * @param unitPanelOwner the unit panel owner
     * @param cameraOwner the camera owner
     * @param scrollDragOwner the scroll drag owner
     * @param inspectorSyncMethod the inspector sync method
     * @param inspectorTableSyncMethod the inspector table sync method
     * @param inspectorIconTimerMethod the inspector icon timer method
     * @param wheelZoomMethod the wheel zoom method
     * @param wheelZoomDescriptor the wheel zoom descriptor
     * @param cameraCanvasField the camera canvas field
     * @param cameraScrollField the camera scroll field
     * @param robotMoveMethod the robot move method
     * @param robotMoveDescriptor the robot move descriptor
     * @param hiDpiRobotHelper whether hi dpi robot helper is enabled
     * @param staticOverlayColors whether static overlay colors is enabled
     * @param editLayerShapeRebuildMethod the edit layer shape rebuild method
     * @param editLayerShapeRebuildDescriptor the edit layer shape rebuild descriptor
     * @param editLayerShapeSetterMethod the edit layer shape setter method
     * @param editLayerShapeSetterDescriptor the edit layer shape setter descriptor
     */
    public record Generation(
            String canvasOwner,
            String unitPanelOwner,
            String cameraOwner,
            String scrollDragOwner,
            String inspectorSyncMethod,
            String inspectorTableSyncMethod,
            String inspectorIconTimerMethod,
            String wheelZoomMethod,
            String wheelZoomDescriptor,
            String cameraCanvasField,
            String cameraScrollField,
            String robotMoveMethod,
            String robotMoveDescriptor,
            boolean hiDpiRobotHelper,
            boolean staticOverlayColors,
            String editLayerShapeRebuildMethod,
            String editLayerShapeRebuildDescriptor,
            String editLayerShapeSetterMethod,
            String editLayerShapeSetterDescriptor) {

        /**
         * Creates a new {@code Generation} instance.
         *
         * @param canvasOwner the canvas owner
         * @param unitPanelOwner the unit panel owner
         * @param cameraOwner the camera owner
         * @param scrollDragOwner the scroll drag owner
         * @param inspectorSyncMethod the inspector sync method
         * @param inspectorTableSyncMethod the inspector table sync method
         * @param inspectorIconTimerMethod the inspector icon timer method
         * @param wheelZoomMethod the wheel zoom method
         * @param wheelZoomDescriptor the wheel zoom descriptor
         * @param cameraCanvasField the camera canvas field
         * @param cameraScrollField the camera scroll field
         * @param robotMoveMethod the robot move method
         * @param robotMoveDescriptor the robot move descriptor
         * @param hiDpiRobotHelper whether hi dpi robot helper is enabled
         * @param staticOverlayColors whether static overlay colors is enabled
         * @param editLayerShapeRebuildMethod the edit layer shape rebuild method
         * @param editLayerShapeRebuildDescriptor the edit layer shape rebuild descriptor
         * @param editLayerShapeSetterMethod the edit layer shape setter method
         * @param editLayerShapeSetterDescriptor the edit layer shape setter descriptor
         */
        public Generation {
            Objects.requireNonNull(canvasOwner, "canvasOwner");
            Objects.requireNonNull(unitPanelOwner, "unitPanelOwner");
            Objects.requireNonNull(cameraOwner, "cameraOwner");
            Objects.requireNonNull(scrollDragOwner, "scrollDragOwner");
            Objects.requireNonNull(inspectorSyncMethod, "inspectorSyncMethod");
            Objects.requireNonNull(inspectorIconTimerMethod, "inspectorIconTimerMethod");
            Objects.requireNonNull(wheelZoomMethod, "wheelZoomMethod");
            Objects.requireNonNull(wheelZoomDescriptor, "wheelZoomDescriptor");
            Objects.requireNonNull(cameraCanvasField, "cameraCanvasField");
            Objects.requireNonNull(cameraScrollField, "cameraScrollField");
            Objects.requireNonNull(robotMoveMethod, "robotMoveMethod");
            Objects.requireNonNull(robotMoveDescriptor, "robotMoveDescriptor");
            Objects.requireNonNull(editLayerShapeRebuildMethod, "editLayerShapeRebuildMethod");
            Objects.requireNonNull(editLayerShapeRebuildDescriptor, "editLayerShapeRebuildDescriptor");
            Objects.requireNonNull(editLayerShapeSetterMethod, "editLayerShapeSetterMethod");
            Objects.requireNonNull(editLayerShapeSetterDescriptor, "editLayerShapeSetterDescriptor");
        }

        /**
         * Resolves the reviewed generation a Cubism version carries.
         *
         * @param version declared reviewed Cubism version
         * @return the reviewed obfuscation matrix of that generation
         * @throws IllegalStateException when the table declares no block for {@code version}
         */
        static Generation of(final String version) {
            final String tableSyncMethod = TargetClassTable.value(TABLE, version, INSPECTOR_TABLE_SYNC_METHOD);
            return new Generation(
                    TargetClassTable.value(TABLE, version, CANVAS_OWNER),
                    TargetClassTable.value(TABLE, version, UNIT_PANEL_OWNER),
                    TargetClassTable.value(TABLE, version, CAMERA_OWNER),
                    TargetClassTable.value(TABLE, version, SCROLL_DRAG_OWNER),
                    TargetClassTable.value(TABLE, version, INSPECTOR_SYNC_METHOD),
                    ABSENT_MEMBER.equals(tableSyncMethod) ? null : tableSyncMethod,
                    TargetClassTable.value(TABLE, version, INSPECTOR_ICON_TIMER_METHOD),
                    TargetClassTable.value(TABLE, version, WHEEL_ZOOM_METHOD),
                    TargetClassTable.value(TABLE, version, WHEEL_ZOOM_DESCRIPTOR),
                    TargetClassTable.value(TABLE, version, CAMERA_CANVAS_FIELD),
                    TargetClassTable.value(TABLE, version, CAMERA_SCROLL_FIELD),
                    TargetClassTable.value(TABLE, version, ROBOT_MOVE_METHOD),
                    TargetClassTable.value(TABLE, version, ROBOT_MOVE_DESCRIPTOR),
                    TargetClassTable.flag(TABLE, version, HI_DPI_ROBOT_HELPER),
                    TargetClassTable.flag(TABLE, version, STATIC_OVERLAY_COLORS),
                    TargetClassTable.value(TABLE, version, EDIT_LAYER_SHAPE_REBUILD_METHOD),
                    TargetClassTable.value(TABLE, version, EDIT_LAYER_SHAPE_REBUILD_DESCRIPTOR),
                    TargetClassTable.value(TABLE, version, EDIT_LAYER_SHAPE_SETTER_METHOD),
                    TargetClassTable.value(TABLE, version, EDIT_LAYER_SHAPE_SETTER_DESCRIPTOR));
        }
    }

    /**
     * Dependency method checked before instrumenting host classes.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record MethodDep(String owner, String name, String descriptor) {
        /**
         * Creates a new {@code MethodDep} instance.
         *
         * @param owner the owner
         * @param name the name
         * @param descriptor the descriptor
         */
        public MethodDep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * Dependency field checked before instrumenting host classes.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record FieldDep(String owner, String name, String descriptor) {
        /**
         * Creates a new {@code FieldDep} instance.
         *
         * @param owner the owner
         * @param name the name
         * @param descriptor the descriptor
         */
        public FieldDep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * Creates a new {@code AtlasInteractiveRenderTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     * @param generation the generation
     */
    public AtlasInteractiveRenderTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(generation, "generation");
    }

    /**
     * Resolves the reviewed interactive atlas target for an official artifact digest.
     *
     * @param digest exact host artifact digest
     * @return target definition when {@code digest} names a reviewed Cubism build
     */
    public static Optional<AtlasInteractiveRenderTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest).flatMap(version -> {
            if (!SUPPORTED_VERSIONS.contains(version)) {
                return Optional.empty();
            }
            return Optional.of(createTarget(digest, version));
        });
    }

    /**
     * Builds one reviewed target and proves its scoping list against the table.
     *
     * @throws IllegalStateException when the table scopes classes other than the rewritten ones
     */
    private static AtlasInteractiveRenderTarget createTarget(final HostArtifactDigest digest, final String version) {
        final AtlasInteractiveRenderTarget target =
                new AtlasInteractiveRenderTarget(digest, version, Generation.of(version));
        final List<String> declared = TargetClassTable.classes(TABLE, version);
        if (!declared.equals(target.targetOwners())) {
            throw new IllegalStateException("atlas-interactive-render table scopes " + declared + " for version "
                    + version + " but the target rewrites " + target.targetOwners());
        }
        return target;
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<AtlasInteractiveRenderTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, AtlasInteractiveRenderTarget::of);
    }

    /**
     * Returns every reviewed target in version order.
     *
     * @return the contracts this family resolves, oldest reviewed release first
     */
    public static List<AtlasInteractiveRenderTarget> all() {
        return ReviewedHostArtifacts.allReviewed(AtlasInteractiveRenderTarget::of);
    }

    /**
     * Returns the six ordered host class internal names rewritten by this hook.
     *
     * @return internal class names matching transformer targets
     */
    public List<String> targetOwners() {
        return List.of(
                EDIT_LAYER_OWNER,
                generation.canvasOwner(),
                generation.unitPanelOwner(),
                generation.cameraOwner(),
                generation.scrollDragOwner(),
                INSPECTOR_OWNER);
    }

    /**
     * Returns host methods that {@link AtlasInteractiveRenderHostAccess} must resolve before arming.
     *
     * @return required method declarations
     */
    public List<MethodDep> methodDependencies() {
        final java.util.ArrayList<MethodDep> deps = new java.util.ArrayList<>(List.of(
                new MethodDep(generation.cameraOwner(), SCROLL_PANE_GETTER_METHOD, SCROLL_PANE_GETTER_DESCRIPTOR),
                new MethodDep(
                        generation.cameraOwner(), VIEWPORT_CANVAS_GETTER_METHOD, VIEWPORT_CANVAS_GETTER_DESCRIPTOR),
                new MethodDep(VIEWPORT_CANVAS_OWNER, VIEWPORT_SET_ZOOM_METHOD, VIEWPORT_SET_ZOOM_DESCRIPTOR)));
        if (!generation.staticOverlayColors()) {
            deps.add(new MethodDep(
                    DATA_MODEL_OWNER, OptimizationAtlasHostNames.DATA_MODEL_MEMBER_I, "()L" + COLOR_OWNER + ";"));
            deps.add(new MethodDep(
                    DATA_MODEL_OWNER, OptimizationAtlasHostNames.DATA_MODEL_MEMBER_J, "()L" + COLOR_OWNER + ";"));
            deps.add(new MethodDep(
                    DATA_MODEL_COMPANION_OWNER,
                    OptimizationAtlasHostNames.DATA_MODEL_COMPANION_MEMBER_B,
                    "()L" + COLOR_OWNER + ";"));
            deps.add(new MethodDep(
                    DATA_MODEL_COMPANION_OWNER,
                    OptimizationAtlasHostNames.DATA_MODEL_COMPANION_MEMBER_C,
                    "()L" + COLOR_OWNER + ";"));
            deps.add(new MethodDep(COLOR_OWNER, "getJColor", "()Ljava/awt/Color;"));
        }
        return List.copyOf(deps);
    }

    /**
     * Returns host fields that {@link AtlasInteractiveRenderHostAccess} must resolve before arming.
     *
     * @return required field declarations
     */
    public List<FieldDep> fieldDependencies() {
        final java.util.ArrayList<FieldDep> deps = new java.util.ArrayList<>(List.of(
                new FieldDep(EDIT_LAYER_OWNER, DRAW_DATA_SHAPES_FIELD, ARRAY_LIST_DESCRIPTOR),
                new FieldDep(LAYER_UPDATE_EVENT_OWNER, EVENT_DRAGGING_FIELD, BOOLEAN_DESCRIPTOR),
                new FieldDep(generation.cameraOwner(), generation.cameraScrollField(), "Ljavax/swing/JScrollPane;"),
                new FieldDep(
                        generation.cameraOwner(), generation.cameraCanvasField(), "L" + VIEWPORT_CANVAS_OWNER + ";")));
        if (!generation.staticOverlayColors()) {
            deps.add(new FieldDep(EDIT_LAYER_OWNER, TEX_RELOC_MODEL_FIELD, TEX_RELOC_MODEL_DESCRIPTOR));
            deps.add(new FieldDep(
                    DATA_MODEL_OWNER,
                    OptimizationAtlasHostNames.DATA_MODEL_MEMBER_A,
                    "L" + DATA_MODEL_COMPANION_OWNER + ";"));
        }
        return List.copyOf(deps);
    }
}
