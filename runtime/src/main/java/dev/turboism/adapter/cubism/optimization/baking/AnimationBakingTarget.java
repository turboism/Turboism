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
 * <p>Covers Physics-to-Animation baking, Motion Sync baking, form-animation structural invalidation,
 * and timeline/Graph Editor/viewport repaint suppression across all reviewed Cubism Editor
 * builds.</p>
 */
public record AnimationBakingTarget(
        HostArtifactDigest digest,
        String version,
        String bakePhysicsMethod,
        String bakeMotionSyncMethod,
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
    public static final String BAKE_COMMAND_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "bakeCommandDescriptor");

    /** Internal name of {@code CMvTrack_Group_Instance}. */
    public static final String TRACK_GROUP_INSTANCE_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "trackGroupInstanceOwner");

    /** Internal name of {@code HeaderRowEditPanel}. */
    public static final String HEADER_ROW_EDIT_PANEL_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "headerRowEditPanelOwner");

    /** Internal name of {@code GraphEditor}. */
    public static final String GRAPH_EDITOR_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "graphEditorOwner");

    /** Internal name of the Cubism OpenGL viewport display listener. */
    public static final String VIEWPORT_DISPLAY_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "viewportDisplayOwner");

    /** Field name storing the enclosing wrapper on {@link #VIEWPORT_DISPLAY_OWNER}. */
    public static final String VIEWPORT_CANVAS_FIELD = OptimizationHostNames.DISPLAY_CANVAS_FIELD;

    /** Field descriptor of {@link #VIEWPORT_CANVAS_FIELD}. */
    public static final String VIEWPORT_CANVAS_FIELD_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "viewportCanvasFieldDescriptor");

    /** Standard timeline and Graph Editor repaint method name. */
    public static final String PAINT_EXE_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paintExeMethod");

    /** Track group form-animation evaluation method name. */
    public static final String UPDATE_TRACK_GROUP_FOR_FA_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "updateTrackGroupForFaMethod");

    /** Internal name of {@code CMvEffect_Live2DParameter} hosting parameter-to-track lookups. */
    public static final String PARAMETER_EFFECT_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "parameterEffectOwner");

    /** Method name on {@link #PARAMETER_EFFECT_OWNER} looking up a parameter track by source. */
    public static final String PARAM_TRACK_BY_SOURCE_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramTrackBySourceMethod");

    /** Descriptor of {@link #PARAM_TRACK_BY_SOURCE_METHOD}. */
    public static final String PARAM_TRACK_BY_SOURCE_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramTrackBySourceDescriptor");

    /** Method name on {@link #PARAMETER_EFFECT_OWNER} looking up a parameter track by ID. */
    public static final String PARAM_TRACK_BY_ID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramTrackByIdMethod");

    /** Descriptor of {@link #PARAM_TRACK_BY_ID_METHOD}. */
    public static final String PARAM_TRACK_BY_ID_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramTrackByIdDescriptor");

    /** Internal name of {@code CMvEffectManager} hosting curve-builder/attribute lookups. */
    public static final String EFFECT_MANAGER_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "effectManagerOwner");

    /** Method name on {@link #EFFECT_MANAGER_OWNER} looking up an attribute by {@code CAttrId}. */
    public static final String EFFECT_MANAGER_GET_ATTR_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "effectManagerGetAttrMethod");

    /** Descriptor of {@link #EFFECT_MANAGER_GET_ATTR_METHOD}. */
    public static final String EFFECT_MANAGER_GET_ATTR_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "effectManagerGetAttrDescriptor");

    /** Internal name of {@code CParameterSet} hosting bulk parameter propagation during baking. */
    public static final String PARAMETER_SET_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "parameterSetOwner");

    /** Internal name of {@code CParameter}. */
    public static final String PARAMETER_OWNER =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "parameterOwner");

    /** Method name on {@link #PARAMETER_SET_OWNER} copying parameter values by GUID. */
    public static final String PARAM_SET_COPY_BY_GUID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetCopyByGuidMethod");

    /** Method name on {@link #PARAMETER_SET_OWNER} copying parameter values by ID. */
    public static final String PARAM_SET_COPY_BY_ID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetCopyByIdMethod");

    /** Descriptor of {@link #PARAM_SET_COPY_BY_GUID_METHOD} and {@link #PARAM_SET_COPY_BY_ID_METHOD}. */
    public static final String PARAM_SET_COPY_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetCopyDescriptor");

    /** Method name on {@link #PARAMETER_SET_OWNER} returning the parameter list. */
    public static final String PARAM_SET_GET_PARAMETERS_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetGetParametersMethod");

    /** Descriptor of {@link #PARAM_SET_GET_PARAMETERS_METHOD}. */
    public static final String PARAM_SET_GET_PARAMETERS_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetGetParametersDescriptor");

    /** Method name on {@link #PARAMETER_SET_OWNER} looking up a parameter by GUID. */
    public static final String PARAM_SET_GET_BY_GUID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetGetByGuidMethod");

    /** Descriptor of {@link #PARAM_SET_GET_BY_GUID_METHOD}. */
    public static final String PARAM_SET_GET_BY_GUID_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetGetByGuidDescriptor");

    /** Method name on {@link #PARAMETER_SET_OWNER} looking up a parameter by ID. */
    public static final String PARAM_SET_GET_BY_ID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetGetByIdMethod");

    /** Descriptor of {@link #PARAM_SET_GET_BY_ID_METHOD}. */
    public static final String PARAM_SET_GET_BY_ID_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetGetByIdDescriptor");

    /** Method name on {@link #PARAMETER_OWNER} returning the parameter GUID. */
    public static final String PARAM_GET_GUID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramGetGuidMethod");

    /** Descriptor of {@link #PARAM_GET_GUID_METHOD}. */
    public static final String PARAM_GET_GUID_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramGetGuidDescriptor");

    /** Method name on {@link #PARAMETER_OWNER} returning the parameter ID. */
    public static final String PARAM_GET_ID_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramGetIdMethod");

    /** Descriptor of {@link #PARAM_GET_ID_METHOD}. */
    public static final String PARAM_GET_ID_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramGetIdDescriptor");

    /** Method name on {@link #PARAMETER_OWNER} reading the float value. */
    public static final String PARAM_GET_VALUE_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramGetValueMethod");

    /** Descriptor of {@link #PARAM_GET_VALUE_METHOD}. */
    public static final String PARAM_GET_VALUE_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramGetValueDescriptor");

    /** Method name on {@link #PARAMETER_OWNER} writing the float value. */
    public static final String PARAM_SET_VALUE_METHOD =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetValueMethod");

    /** Descriptor of {@link #PARAM_SET_VALUE_METHOD}. */
    public static final String PARAM_SET_VALUE_DESCRIPTOR =
            TargetClassTable.baselineValue(TARGET_CLASSES_RESOURCE, "paramSetValueDescriptor");

    private static final String VALUE_BAKE_PHYSICS_METHOD = "bakePhysicsMethod";
    private static final String VALUE_BAKE_MOTION_SYNC_METHOD = "bakeMotionSyncMethod";
    private static final String VALUE_VIEWPORT_DISPLAY_METHOD = "viewportDisplayMethod";

    private static final Map<String, List<String>> TARGET_CLASSES = TargetClassTable.load(TARGET_CLASSES_RESOURCE);

    /** Compact constructor validating non-null fields and defensively copying {@code targetClasses}. */
    public AnimationBakingTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(bakePhysicsMethod, "bakePhysicsMethod");
        Objects.requireNonNull(bakeMotionSyncMethod, "bakeMotionSyncMethod");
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
     * @return immutable set of binary class names (dot-separated)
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
                TRACK_GROUP_INSTANCE_OWNER,
                HEADER_ROW_EDIT_PANEL_OWNER,
                GRAPH_EDITOR_OWNER,
                VIEWPORT_DISPLAY_OWNER,
                PARAMETER_EFFECT_OWNER,
                EFFECT_MANAGER_OWNER,
                PARAMETER_SET_OWNER);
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
        final String viewportDisplayMethod =
                TargetClassTable.value(TARGET_CLASSES_RESOURCE, version, VALUE_VIEWPORT_DISPLAY_METHOD);
        return Optional.of(new AnimationBakingTarget(
                artifact, version, bakePhysicsMethod, bakeMotionSyncMethod, viewportDisplayMethod, classes));
    }
}
