package dev.turboism.adapter.cubism.optimization.physicsviewer;

import dev.turboism.adapter.cubism.optimization.OptimizationProperties;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Reviewed host contract for the Physics Settings window runtime: the render-rate cap the window
 * applies to its OpenGL panel, and the parameter-row value and repaint gate of the viewer attribute
 * panel that every physics substep drives.
 *
 * <p>Both weaves leave the host simulation cadence untouched. The render-rate cap limits only the
 * frames-per-second value handed to the OpenGL animator, so the window keeps simulating at the
 * operator's physics rate while the animation thread stops competing with Swing input dispatch. The
 * attribute-panel gate assigns only changed parameter values and repaints only when one of them
 * changed, so a substep that moved nothing costs one map scan instead of a panel repaint.</p>
 *
 * @param digest reviewed host artifact digest
 * @param version reviewed Cubism release version
 * @param viewerOwner internal name of the modeling-view viewer window class
 * @param fpsApplyMethod name of the viewer method that pushes the computed rate to the OpenGL panel
 * @param attributePanelOwner internal name of the attribute panel controller
 * @param parameterMapMethod name of the controller method that applies a parameter value map
 * @param parameterRowsField name of the controller list holding the parameter row widgets
 * @param parameterSyncMethod name of the controller sync hook the value loop calls
 * @param borderPaneField name of the controller field holding the panel that owns the rows
 * @param parameterRowOwner internal name of the parameter row widget
 * @param rowIdMethod name of the row method returning its parameter identity
 * @param rowValueGetter name of the row method returning its displayed value
 * @param rowValueSetter name of the row method assigning a displayed value
 * @param targetClasses reviewed host classes this hook may read or rewrite
 */
public record PhysicsViewerTarget(
        HostArtifactDigest digest,
        String version,
        String viewerOwner,
        String fpsApplyMethod,
        String attributePanelOwner,
        String parameterMapMethod,
        String parameterRowsField,
        String parameterSyncMethod,
        String borderPaneField,
        String parameterRowOwner,
        String rowIdMethod,
        String rowValueGetter,
        String rowValueSetter,
        List<String> targetClasses) {

    /** Shared startup toggle property gating edit-mode acceleration hooks. */
    public static final String ENABLE_PROPERTY = OptimizationProperties.EDIT_DRAG_RESPONSIVENESS_ENABLE;

    /** Explicit validation override property for isolated physics-viewer tests. */
    public static final String VALIDATION_PROPERTY = "turboism.validation.physicsViewer";

    /** Number of rewritten class definitions required for admission. */
    public static final int EXPECTED_MATCHES = 2;

    /** Number of transformed class owners for restoration verification. */
    public static final int EXPECTED_OWNERS = 2;

    /** Number of rewritten methods across the two admitted owners. */
    public static final int EXPECTED_TOTAL_SITES = 2;

    /** Target-class table base resource name. */
    public static final String TARGET_CLASSES_RESOURCE = "physics-viewer";

    /** Internal name of the modeling-view viewer window. */
    public static final String VIEWER_OWNER = "com/live2d/cubism/doc/modeling/ui/viewer/ViewerUI_Main";

    /** Descriptor of the viewer method that republishes the computed frame rate. */
    public static final String FPS_APPLY_DESCRIPTOR = "()V";

    /** Internal name of the OpenGL panel wrapper the viewer window animates. */
    public static final String GL_PANEL_OWNER = "com/live2d/graphics3d/view/glWrapper/GLJPanelWrapper";

    /** Method on {@link #GL_PANEL_OWNER} that sets the animation frames per second. */
    public static final String GL_FPS_SETTER_METHOD = "setFps";

    /** Descriptor of {@link #GL_FPS_SETTER_METHOD}. */
    public static final String GL_FPS_SETTER_DESCRIPTOR = "(I)V";

    /** Internal name of the pane whose repaint terminates one attribute-panel value application. */
    public static final String BORDER_PANE_OWNER = "com/live2d/ui/container/CBorderPane";

    /** Method on {@link #BORDER_PANE_OWNER} scheduling the pane repaint. */
    public static final String REPAINT_METHOD = "repaint";

    /** Descriptor of {@link #REPAINT_METHOD}. */
    public static final String REPAINT_DESCRIPTOR = "()V";

    /** Descriptor of the attribute-panel method that applies a parameter value map. */
    public static final String PARAMETER_MAP_DESCRIPTOR = "(Ljava/util/Map;)V";

    /** Descriptor of the attribute-panel sync hook called after the value loop. */
    public static final String PARAMETER_SYNC_DESCRIPTOR = "()V";

    /** Descriptor of the attribute-panel row list field. */
    public static final String PARAMETER_ROWS_DESCRIPTOR = "Ljava/util/List;";

    /** Internal name of {@code CParameterId}. */
    public static final String PARAMETER_ID_OWNER = "com/live2d/cubism/doc/model/id/CParameterId";

    /** Descriptor of the parameter row identity accessor. */
    public static final String ROW_ID_DESCRIPTOR = "()L" + PARAMETER_ID_OWNER + ";";

    /** Descriptor of the parameter row value accessor. */
    public static final String ROW_VALUE_DESCRIPTOR = "()F";

    /** Descriptor of the parameter row value setter. */
    public static final String ROW_VALUE_SETTER_DESCRIPTOR = "(F)V";

    /** Descriptor of the border pane field on the attribute panel controller. */
    public static final String BORDER_PANE_DESCRIPTOR = "L" + BORDER_PANE_OWNER + ";";

    /** Table value id of the viewer method that pushes the computed rate to the OpenGL panel. */
    private static final String FPS_APPLY_METHOD_ID = "fpsApplyMethod";

    /** Table value id of the attribute panel controller internal name. */
    private static final String ATTRIBUTE_PANEL_OWNER_ID = "attributePanelOwner";

    /** Table value id of the parameter value map method name. */
    private static final String PARAMETER_MAP_METHOD_ID = "parameterMapMethod";

    /** Table value id of the parameter row list field name. */
    private static final String PARAMETER_ROWS_FIELD_ID = "parameterRowsField";

    /** Table value id of the controller sync hook name. */
    private static final String PARAMETER_SYNC_METHOD_ID = "parameterSyncMethod";

    /** Table value id of the border pane field name. */
    private static final String BORDER_PANE_FIELD_ID = "borderPaneField";

    /** Table value id of the parameter row widget internal name. */
    private static final String PARAMETER_ROW_OWNER_ID = "parameterRowOwner";

    /** Table value id of the row identity accessor name. */
    private static final String ROW_ID_METHOD_ID = "rowIdMethod";

    /** Table value id of the row value accessor name. */
    private static final String ROW_VALUE_GETTER_ID = "rowValueGetter";

    /** Table value id of the row value setter name. */
    private static final String ROW_VALUE_SETTER_ID = "rowValueSetter";

    private static final List<String> REQUIRED_VALUE_IDS = List.of(
            FPS_APPLY_METHOD_ID,
            ATTRIBUTE_PANEL_OWNER_ID,
            PARAMETER_MAP_METHOD_ID,
            PARAMETER_ROWS_FIELD_ID,
            PARAMETER_SYNC_METHOD_ID,
            BORDER_PANE_FIELD_ID,
            PARAMETER_ROW_OWNER_ID,
            ROW_ID_METHOD_ID,
            ROW_VALUE_GETTER_ID,
            ROW_VALUE_SETTER_ID);

    private static final Map<String, List<String>> TARGET_TABLE = TargetClassTable.load(TARGET_CLASSES_RESOURCE);

    /**
     * Resolves the reviewed physics-viewer contract for {@code digest}.
     *
     * @param digest host artifact SHA-256 digest
     * @return resolved contract, or empty when the artifact is unreviewed or omits required entries
     */
    public static Optional<PhysicsViewerTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        final Optional<String> version = ReviewedHostArtifacts.cubismVersionOf(digest);
        if (version.isEmpty()) {
            return Optional.empty();
        }
        return build(version.get(), digest);
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<PhysicsViewerTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, PhysicsViewerTarget::of);
    }

    private static Optional<PhysicsViewerTarget> build(final String cubismVersion, final HostArtifactDigest digest) {
        final List<String> classes = TARGET_TABLE.get(cubismVersion);
        if (classes == null) {
            return Optional.empty();
        }
        final Map<String, String> values = TargetClassTable.values(TARGET_CLASSES_RESOURCE, cubismVersion);
        for (final String id : REQUIRED_VALUE_IDS) {
            if (!values.containsKey(id)) {
                return Optional.empty();
            }
        }
        return Optional.of(new PhysicsViewerTarget(
                digest,
                cubismVersion,
                VIEWER_OWNER,
                values.get(FPS_APPLY_METHOD_ID),
                values.get(ATTRIBUTE_PANEL_OWNER_ID),
                values.get(PARAMETER_MAP_METHOD_ID),
                values.get(PARAMETER_ROWS_FIELD_ID),
                values.get(PARAMETER_SYNC_METHOD_ID),
                values.get(BORDER_PANE_FIELD_ID),
                values.get(PARAMETER_ROW_OWNER_ID),
                values.get(ROW_ID_METHOD_ID),
                values.get(ROW_VALUE_GETTER_ID),
                values.get(ROW_VALUE_SETTER_ID),
                classes));
    }

    /**
     * Reports the host classes this hook rewrites.
     *
     * @return the two rewritten owners, in weave order
     */
    public List<String> rewrittenOwners() {
        return List.of(viewerOwner, attributePanelOwner);
    }

    /**
     * Reports the host classes this hook reads while verifying dependencies.
     *
     * @return the reviewed table classes, with both rewritten owners present
     */
    public List<String> contractClasses() {
        final List<String> classes = new ArrayList<>(targetClasses);
        for (final String owner : rewrittenOwners()) {
            if (!classes.contains(owner)) {
                classes.add(owner);
            }
        }
        return List.copyOf(classes);
    }

    /**
     * Returns all target class names mapped for a reviewed Cubism version.
     *
     * @param version dotted Cubism release string
     * @return immutable list of reviewed class internal names
     */
    public static List<String> targetClasses(final String version) {
        return TargetClassTable.classes(TARGET_CLASSES_RESOURCE, version);
    }

    /**
     * Returns the full version-keyed target-class table map.
     *
     * @return immutable map from dotted version to target-class list
     */
    public static Map<String, List<String>> targetClassesByVersion() {
        return TARGET_TABLE;
    }
}
