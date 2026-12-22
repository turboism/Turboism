package dev.turboism.adapter.cubism.optimization.baking;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Defines reviewed host classes, methods, and descriptors for animation baking acceleration.
 *
 * <p>Covers Physics-to-Animation baking, Motion Sync baking, scene baking entry points,
 * track/parameter frame-step evaluation, attribute curve writes, and timeline/Graph Editor/viewport
 * repaint suppression across all reviewed Cubism Editor builds.</p>
 */
public record AnimationBakingTarget(
        HostArtifactDigest digest,
        String version,
        String bakePhysicsMethod,
        String bakeMotionSyncMethod,
        String sceneBakeMethod,
        String viewportDisplayMethod,
        List<String> targetClasses) {

    /** Runtime enable toggle property for animation baking acceleration. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.animationBaking";

    /** Explicit validation override property for isolated animation-baking tests. */
    public static final String VALIDATION_PROPERTY = "turboism.validation.animationBaking";

    /** Target-class table base resource name. */
    public static final String TARGET_CLASSES_RESOURCE = "animation-baking";

    /** Internal name of the Cubism application command dispatcher hosting bake commands. */
    public static final String APP_CTRL_COMMANDS_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "appCtrlCommandsOwner");

    /** Descriptor of {@code command_BakePhysics} and {@code command_BakeMotionSync}. */
    public static final String BAKE_COMMAND_DESCRIPTOR = "(Lcom/live2d/cubism/CEAppCtrl;)V";

    /** Internal name of {@code CSceneInstance}. */
    public static final String SCENE_INSTANCE_OWNER = "com/live2d/cubism/doc/animation/CSceneInstance";

    /** Internal name of {@code CMvTrack_Group_Instance}. */
    public static final String TRACK_GROUP_INSTANCE_OWNER =
            "com/live2d/cubism/doc/animation/movie/track/CMvTrack_Group_Instance";

    /** Internal name of {@code CMvTrack_Live2DModel_Instance}. */
    public static final String TRACK_MODEL_INSTANCE_OWNER =
            "com/live2d/cubism/doc/animation/movie/track/CMvTrack_Live2DModel_Instance";

    /** Internal name of {@code CMvAttrF}. */
    public static final String ATTR_F_OWNER = "com/live2d/cubism/doc/animation/movie/effect/attr/CMvAttrF";

    /** Internal name of {@code HeaderRowEditPanel}. */
    public static final String HEADER_ROW_EDIT_PANEL_OWNER =
            "com/live2d/cubism/view/palette/timeline/insidePanel/headerPanel/HeaderRowEditPanel";

    /** Internal name of {@code GraphEditor}. */
    public static final String GRAPH_EDITOR_OWNER =
            "com/live2d/cubism/view/palette/timeline/insidePanel/graphEditor/GraphEditor";

    /** Internal name of the Cubism OpenGL viewport display listener. */
    public static final String VIEWPORT_DISPLAY_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "viewportDisplayOwner");

    /** Field name storing the enclosing wrapper on {@link #VIEWPORT_DISPLAY_OWNER}. */
    public static final String VIEWPORT_CANVAS_FIELD = OptimizationHostNames.DISPLAY_CANVAS_FIELD;

    /** Field descriptor of {@link #VIEWPORT_CANVAS_FIELD}. */
    public static final String VIEWPORT_CANVAS_FIELD_DESCRIPTOR =
            "Lcom/live2d/graphics3d/view/glWrapper/GLJPanelWrapper;";

    /** Standard timeline and Graph Editor repaint method name. */
    public static final String PAINT_EXE_METHOD = "paint_exe";

    /** Standard Swing graphics paint descriptor for {@code paint_exe}. */
    public static final String PAINT_EXE_DESCRIPTOR = "(Ljava/awt/Graphics2D;)V";

    /** Track group frame evaluation method name. */
    public static final String UPDATE_TRACK_GROUP_METHOD = "updateTrackInstance_testImpl";

    /** Track group form-animation evaluation method name. */
    public static final String UPDATE_TRACK_GROUP_FOR_FA_METHOD = "updateTrackInstance_testImpl_forFA";

    /** Attribute keyframe setter method name on {@code CMvAttrF}. */
    public static final String SET_VALUE_AND_CURVE_TYPE_METHOD = "setValueAndCurveType";

    /** Model-track parameter lookup method name on {@code CMvTrack_Live2DModel_Instance}. */
    public static final String FIND_PARAMETER_TRACK_METHOD = "findParameterTrack";

    /** Model-track curve-builder lookup method name on {@code CMvTrack_Live2DModel_Instance}. */
    public static final String FIND_CURVE_BUILDER_METHOD = "findCurveBuilder";

    /** Model-track frame parameter update method name on {@code CMvTrack_Live2DModel_Instance}. */
    public static final String APPLY_PARAMETER_VALUES_METHOD = "applyParameterValues";

    private static final String VALUE_BAKE_PHYSICS_METHOD = "bakePhysicsMethod";
    private static final String VALUE_BAKE_MOTION_SYNC_METHOD = "bakeMotionSyncMethod";
    private static final String VALUE_SCENE_BAKE_METHOD = "sceneBakeMethod";
    private static final String VALUE_VIEWPORT_DISPLAY_METHOD = "viewportDisplayMethod";

    private static final Map<String, List<String>> TARGET_CLASSES = TargetClassTable.load(TARGET_CLASSES_RESOURCE);

    /** Compact constructor validating non-null fields and defensively copying {@code targetClasses}. */
    public AnimationBakingTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(bakePhysicsMethod, "bakePhysicsMethod");
        Objects.requireNonNull(bakeMotionSyncMethod, "bakeMotionSyncMethod");
        Objects.requireNonNull(sceneBakeMethod, "sceneBakeMethod");
        Objects.requireNonNull(viewportDisplayMethod, "viewportDisplayMethod");
        targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
    }

    /**
     * Resolves the animation baking contract for a reviewed host artifact digest.
     *
     * @param artifact host artifact digest
     * @return resolved target metadata, or empty when the artifact is unreviewed
     */
    public static Optional<AnimationBakingTarget> of(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(version -> resolveForVersion(artifact, version));
    }

    /**
     * Resolves the animation baking contract for a reviewed Cubism version string.
     *
     * @param version Cubism Editor version string
     * @return resolved target metadata, or empty when the version is unreviewed
     */
    public static Optional<AnimationBakingTarget> forReviewedVersion(final String version) {
        Objects.requireNonNull(version, "version");
        return ReviewedHostArtifacts.artifactOf(version).flatMap(artifact -> resolveForVersion(artifact, version));
    }

    /**
     * Returns all binary class names across every reviewed Cubism version in the target table.
     *
     * @return immutable set of binary class names (dot-separated) for premain already-loaded checks
     */
    public static Set<String> allReviewedTargetClassNames() {
        final Set<String> names = new LinkedHashSet<>();
        for (final List<String> owners : TARGET_CLASSES.values()) {
            for (final String owner : owners) {
                names.add(owner.replace('/', '.'));
            }
        }
        return Set.copyOf(names);
    }

    /**
     * Returns all internal class names across every reviewed Cubism version in the target table.
     *
     * @return immutable set of slash-separated internal class names
     */
    public static Set<String> allReviewedTargetOwners() {
        final Set<String> owners = new LinkedHashSet<>();
        for (final List<String> list : TARGET_CLASSES.values()) {
            owners.addAll(list);
        }
        return Set.copyOf(owners);
    }

    /**
     * Returns the set of all distinct reviewed {@code bakePhysicsMethod} names across versions.
     *
     * @return immutable set of reviewed method names
     */
    public static Set<String> allReviewedBakePhysicsMethods() {
        final Set<String> methods = new LinkedHashSet<>();
        for (final String version : TARGET_CLASSES.keySet()) {
            methods.add(TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_BAKE_PHYSICS_METHOD));
        }
        return Set.copyOf(methods);
    }

    /**
     * Returns the set of all distinct reviewed {@code bakeMotionSyncMethod} names across versions.
     *
     * @return immutable set of reviewed method names
     */
    public static Set<String> allReviewedBakeMotionSyncMethods() {
        final Set<String> methods = new LinkedHashSet<>();
        for (final String version : TARGET_CLASSES.keySet()) {
            methods.add(TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_BAKE_MOTION_SYNC_METHOD));
        }
        return Set.copyOf(methods);
    }

    /**
     * Returns the immutable set of internal class names owned by this resolved target.
     *
     * @return target owners for this Cubism version
     */
    public Set<String> targetOwners() {
        return Set.copyOf(targetClasses);
    }

    /**
     * Returns the immutable ordered list of internal class names rewritten by
     * {@link AnimationBakingTransformer}.
     *
     * @return rewritten host owners for this Cubism version
     */
    public List<String> rewrittenOwners() {
        return List.of(
                APP_CTRL_COMMANDS_OWNER,
                SCENE_INSTANCE_OWNER,
                TRACK_GROUP_INSTANCE_OWNER,
                TRACK_MODEL_INSTANCE_OWNER,
                HEADER_ROW_EDIT_PANEL_OWNER,
                GRAPH_EDITOR_OWNER,
                VIEWPORT_DISPLAY_OWNER);
    }

    private static Optional<AnimationBakingTarget> resolveForVersion(
            final HostArtifactDigest artifact, final String version) {
        final List<String> classes = TARGET_CLASSES.get(version);
        if (classes == null || classes.isEmpty()) {
            return Optional.empty();
        }
        final String bakePhysicsMethod =
                TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_BAKE_PHYSICS_METHOD);
        final String bakeMotionSyncMethod =
                TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_BAKE_MOTION_SYNC_METHOD);
        final String sceneBakeMethod =
                TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_SCENE_BAKE_METHOD);
        final String viewportDisplayMethod =
                TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_VIEWPORT_DISPLAY_METHOD);
        return Optional.of(new AnimationBakingTarget(
                artifact,
                version,
                bakePhysicsMethod,
                bakeMotionSyncMethod,
                sceneBakeMethod,
                viewportDisplayMethod,
                classes));
    }
}
