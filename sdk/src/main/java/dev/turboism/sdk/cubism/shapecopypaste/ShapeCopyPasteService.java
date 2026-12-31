package dev.turboism.sdk.cubism.shapecopypaste;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Headless service for Cubism modeling shape copy/paste, paste-blend settings, multi-object
 * mapped paste, and morph-target blend-weight constraint paste across reviewed Cubism Editor
 * versions ({@code 5.0.00} through {@code 5.3.05}).
 *
 * <p>Operations bypass modal GUI dialogs ({@code PasteSettingDialog}, {@code MultiPasteDialog},
 * {@code ConstraintPasteDialog}) while preserving host topology validation, blend weight
 * calculation, and single-Undo transaction atomicity. All mutations fail closed when the canvas
 * is currently editing or when the active Cubism version does not support a feature.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ShapeCopyPasteService {

    /**
     * Copies current interpolated shapes for the specified model object IDs into a headless
     * session snapshot without mutating the system clipboard.
     *
     * <p>Supports {@link ShapeObjectKind#ART_MESH}, {@link ShapeObjectKind#ART_PATH},
     * {@link ShapeObjectKind#WARP_DEFORMER}, and {@link ShapeObjectKind#ROTATION_DEFORMER} on
     * Cubism {@code 5.0.00+}, plus {@link ShapeObjectKind#PART} and {@link ShapeObjectKind#ALIAS}
     * on Cubism {@code 5.3.00+}.</p>
     *
     * @param objectIds ordered non-empty list of model object IDs to copy
     * @return immutable snapshot describing the created copy session
     */
    @CubismEditor(from = "5.0.00")
    ShapeCopySnapshot copyShapes(List<String> objectIds);

    /**
     * Applies a single-target or multi-target blend paste from a previously copied shape session
     * within a single atomic Undo transaction.
     *
     * @param request validated blend paste request
     * @return structured execution result
     */
    @CubismEditor(from = "5.0.00")
    ShapeCopyPasteResult blendPaste(ShapeBlendPasteRequest request);

    /**
     * Applies an explicit source-to-target multi-object mapped paste from a previously copied
     * shape session within a single atomic Undo transaction.
     *
     * <p>Requires Cubism {@code 5.2.00+}. On earlier versions returns
     * {@link Status#UNSUPPORTED_VERSION}.</p>
     *
     * @param request validated mapped paste request
     * @return structured execution result
     */
    @CubismEditor(from = "5.2.00")
    ShapeCopyPasteResult mappedPaste(ShapeMappedPasteRequest request);

    /**
     * Copies morph-target blend-weight constraints from one source object to one or more target
     * objects within a single atomic Undo transaction.
     *
     * <p>Requires Cubism {@code 5.3.00+}. On earlier versions returns
     * {@link Status#UNSUPPORTED_VERSION}.</p>
     *
     * @param request validated constraint paste request
     * @return structured execution result
     */
    @CubismEditor(from = "5.3.00")
    ShapeCopyPasteResult constraintPaste(ShapeConstraintPasteRequest request);

    /**
     * Reads the current effective host paste-blend settings.
     *
     * @return immutable snapshot of the effective paste-blend settings
     */
    @CubismEditor(from = "5.0.00")
    PasteBlendSettingsSnapshot pasteBlendSettings();

    /**
     * Updates the host paste-blend settings, verifies the new values by readback, and rolls back
     * to previous values on failure.
     *
     * @param overwriteKeyform whether paste-blend overwrites existing keyform values
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @return readback-verified snapshot of the updated paste-blend settings
     */
    @CubismEditor(from = "5.0.00")
    PasteBlendSettingsSnapshot updatePasteBlendSettings(boolean overwriteKeyform, float blendWeight);

    /**
     * Releases a previously created copy session handle from memory.
     *
     * @param sessionId session identifier returned by {@link #copyShapes(List)}
     * @return {@code true} if the session existed and was released, otherwise {@code false}
     */
    @CubismEditor(from = "5.0.00")
    boolean releaseSession(String sessionId);

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static ShapeCopyPasteService unavailable() {
        return UnavailableShapeCopyPasteService.INSTANCE;
    }

    /** Execution outcome status for headless shape copy/paste operations. */
    enum Status {
        /** Operation completed and verified on the host. */
        EXECUTED,
        /** Service or required host verification bindings are unavailable. */
        UNAVAILABLE,
        /** Active Cubism Editor version does not support this operation. */
        UNSUPPORTED_VERSION,
        /** Host state prevented mutation (for example, canvas is currently editing or no model open). */
        INVALID_STATE,
        /** Request parameters were invalid or out of range. */
        INVALID_ARGUMENT,
        /** Source and target object kinds or topologies do not match. */
        TYPE_MISMATCH,
        /** Referenced session handle or model object ID could not be found. */
        NOT_FOUND
    }

    /** Supported Cubism parameter-controllable object kinds for headless shape copy/paste. */
    enum ShapeObjectKind {
        /** ArtMesh drawable ({@code CArtMesh}, Cubism {@code 5.0.00+}). */
        ART_MESH,
        /** ArtPath drawable ({@code CArtPath}, Cubism {@code 5.0.00+}). */
        ART_PATH,
        /** Warp deformer ({@code CWarpDeformer}, Cubism {@code 5.0.00+}). */
        WARP_DEFORMER,
        /** Rotation deformer ({@code CRotationDeformer}, Cubism {@code 5.0.00+}). */
        ROTATION_DEFORMER,
        /** Part container ({@code CPart}, Cubism {@code 5.3.00+}). */
        PART,
        /** Alias object ({@code CAlias}, Cubism {@code 5.3.00+}). */
        ALIAS
    }

    /**
     * Immutable metadata for one copied shape entry inside a {@link ShapeCopySnapshot}.
     *
     * @param objectId source model object ID
     * @param objectKind source object kind
     * @param vertexCount number of captured vertices or control points (0 if not applicable)
     * @param pointWeightCount number of captured point weights (0 if not applicable)
     */
    record ShapeCopyEntry(String objectId, ShapeObjectKind objectKind, int vertexCount, int pointWeightCount) {

        /**
         * Validates a copied shape entry.
         *
         * @param objectId source model object ID
         * @param objectKind source object kind
         * @param vertexCount captured vertex count
         * @param pointWeightCount captured point weight count
         */
        public ShapeCopyEntry {
            Objects.requireNonNull(objectId, "objectId");
            Objects.requireNonNull(objectKind, "objectKind");
            if (objectId.isBlank()) {
                throw new IllegalArgumentException("objectId must not be blank");
            }
            if (vertexCount < 0) {
                throw new IllegalArgumentException("vertexCount must be >= 0: " + vertexCount);
            }
            if (pointWeightCount < 0) {
                throw new IllegalArgumentException("pointWeightCount must be >= 0: " + pointWeightCount);
            }
        }
    }

    /**
     * Immutable handle and summary for a headless shape copy session.
     *
     * @param sessionId unique session identifier used by subsequent paste calls
     * @param entries ordered immutable list of copied shape entries
     * @param cubismVersion active Cubism Editor version that produced this snapshot
     */
    record ShapeCopySnapshot(String sessionId, List<ShapeCopyEntry> entries, String cubismVersion) {

        /**
         * Validates a shape copy snapshot.
         *
         * @param sessionId unique session identifier
         * @param entries copied shape entries
         * @param cubismVersion active Cubism Editor version
         */
        public ShapeCopySnapshot {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(entries, "entries");
            Objects.requireNonNull(cubismVersion, "cubismVersion");
            if (sessionId.isBlank()) {
                throw new IllegalArgumentException("sessionId must not be blank");
            }
            entries = List.copyOf(entries);
        }
    }

    /**
     * Mirror reflection axis for headless mirrored-position shape pasting ({@code 5.2.00+}).
     */
    @CubismEditor(from = "5.2.00")
    enum MirrorAxis {
        /** No mirroring applied. */
        NONE,
        /** Reflect coordinates horizontally across the vertical mirror line ({@code x = axisPosition}). */
        HORIZONTAL,
        /** Reflect coordinates vertically across the horizontal mirror line ({@code y = axisPosition}). */
        VERTICAL
    }

    /**
     * Immutable selective attribute filter controlling which native Cubism form attributes are
     * pasted during headless blend paste or mapped paste ({@code 5.2.00+}).
     *
     * <p>Each boolean corresponds directly to a native {@code PasteSettingDialog} /
     * {@code com.live2d.cubism.doc.model.t} property key. Attributes not applicable to a given
     * {@link ShapeObjectKind} are safely ignored for that object.</p>
     *
     * @param positions vertex/control-point positions ({@code POSITIONS}) or rotation deformer origin ({@code ORIGIN})
     * @param opacity drawable, deformer, part, or alias opacity ({@code OPACITY})
     * @param drawOrder drawable, part, or alias draw order ({@code DRAW_ORDER})
     * @param multiplyColor multiply color ({@code COLOR_MULTIPLY})
     * @param screenColor screen color ({@code COLOR_SCREEN})
     * @param rotationAngle rotation deformer angle ({@code ANGLE})
     * @param rotationScale rotation deformer scale ({@code SCALE})
     * @param artPathWidth ArtPath stroke point width ({@code POINT_WIDTH})
     * @param artPathColor ArtPath stroke point color ({@code POINT_COLOR})
     * @param artPathOpacity ArtPath stroke point opacity ({@code POINT_OPACITY})
     * @param artPathCorner ArtPath stroke point corner flag ({@code POINT_IS_CORNER})
     */
    @CubismEditor(from = "5.2.00")
    record ShapePasteAttributeFilter(
            boolean positions,
            boolean opacity,
            boolean drawOrder,
            boolean multiplyColor,
            boolean screenColor,
            boolean rotationAngle,
            boolean rotationScale,
            boolean artPathWidth,
            boolean artPathColor,
            boolean artPathOpacity,
            boolean artPathCorner) {

        private static final ShapePasteAttributeFilter ALL =
                new ShapePasteAttributeFilter(true, true, true, true, true, true, true, true, true, true, true);

        /**
         * Returns a filter with every pasteable attribute enabled (default full-attribute paste).
         *
         * @return filter enabling all attributes
         */
        public static ShapePasteAttributeFilter all() {
            return ALL;
        }

        /**
         * Returns {@code true} when every attribute flag is enabled.
         *
         * @return {@code true} if all attributes are enabled
         */
        public boolean isAllEnabled() {
            return positions
                    && opacity
                    && drawOrder
                    && multiplyColor
                    && screenColor
                    && rotationAngle
                    && rotationScale
                    && artPathWidth
                    && artPathColor
                    && artPathOpacity
                    && artPathCorner;
        }
    }

    /**
     * Immutable mirrored-position pasting configuration for headless shape paste ({@code 5.2.00+}).
     *
     * @param enabled whether mirrored-position pasting is enabled
     * @param axis reflection axis ({@link MirrorAxis#HORIZONTAL} or {@link MirrorAxis#VERTICAL} when enabled)
     * @param axisPosition finite coordinate of the mirror axis center/offset (default {@code 0.0f})
     * @param adjustPointOrder whether to reorder warp deformer control points when mirroring
     * @param reflectAngle whether to reflect rotation deformer angles when mirroring
     */
    @CubismEditor(from = "5.2.00")
    record ShapeMirrorPasteConfig(
            boolean enabled, MirrorAxis axis, float axisPosition, boolean adjustPointOrder, boolean reflectAngle) {

        private static final ShapeMirrorPasteConfig DISABLED =
                new ShapeMirrorPasteConfig(false, MirrorAxis.NONE, 0.0f, false, false);

        /**
         * Validates a mirrored-position paste configuration.
         *
         * @param enabled whether mirroring is enabled
         * @param axis reflection axis
         * @param axisPosition finite mirror axis center/offset
         * @param adjustPointOrder whether to adjust warp deformer point order
         * @param reflectAngle whether to reflect rotation deformer angle
         */
        public ShapeMirrorPasteConfig {
            Objects.requireNonNull(axis, "axis");
            if (!Float.isFinite(axisPosition)) {
                throw new IllegalArgumentException("axisPosition must be finite: " + axisPosition);
            }
            if (enabled && axis == MirrorAxis.NONE) {
                throw new IllegalArgumentException("axis must be HORIZONTAL or VERTICAL when mirror is enabled");
            }
        }

        /**
         * Returns a disabled mirror configuration (default non-mirrored paste).
         *
         * @return disabled mirror configuration
         */
        public static ShapeMirrorPasteConfig disabled() {
            return DISABLED;
        }

        /**
         * Returns {@code true} when mirroring is active and requires native mirror option descriptors.
         *
         * @return {@code true} when enabled with a non-{@link MirrorAxis#NONE} axis
         */
        public boolean isActive() {
            return enabled && axis != MirrorAxis.NONE;
        }
    }

    /**
     * Request to apply blend paste from a copied shape session onto one or more target objects.
     *
     * @param sessionId session identifier from {@link #copyShapes(List)}
     * @param targetObjectIds ordered non-empty list of target model object IDs
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether to overwrite existing keyform values
     * @param attributeFilter selective attribute filter ({@code 5.2.00+} when non-default)
     * @param mirrorConfig mirrored-position paste configuration ({@code 5.2.00+} when active)
     */
    record ShapeBlendPasteRequest(
            String sessionId,
            List<String> targetObjectIds,
            float blendWeight,
            boolean overwriteKeyform,
            ShapePasteAttributeFilter attributeFilter,
            ShapeMirrorPasteConfig mirrorConfig) {

        /**
         * Backward-compatible constructor defaulting to full-attribute, non-mirrored paste.
         *
         * @param sessionId session identifier from {@link #copyShapes(List)}
         * @param targetObjectIds ordered non-empty list of target model object IDs
         * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
         * @param overwriteKeyform whether to overwrite existing keyform values
         */
        public ShapeBlendPasteRequest(
                final String sessionId,
                final List<String> targetObjectIds,
                final float blendWeight,
                final boolean overwriteKeyform) {
            this(
                    sessionId,
                    targetObjectIds,
                    blendWeight,
                    overwriteKeyform,
                    ShapePasteAttributeFilter.all(),
                    ShapeMirrorPasteConfig.disabled());
        }

        /**
         * Validates a blend paste request.
         *
         * @param sessionId session identifier
         * @param targetObjectIds target model object IDs
         * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
         * @param overwriteKeyform whether to overwrite existing keyform values
         * @param attributeFilter selective attribute filter
         * @param mirrorConfig mirrored-position paste configuration
         */
        public ShapeBlendPasteRequest {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(targetObjectIds, "targetObjectIds");
            Objects.requireNonNull(attributeFilter, "attributeFilter");
            Objects.requireNonNull(mirrorConfig, "mirrorConfig");
            if (sessionId.isBlank()) {
                throw new IllegalArgumentException("sessionId must not be blank");
            }
            targetObjectIds = List.copyOf(targetObjectIds);
            if (targetObjectIds.isEmpty()) {
                throw new IllegalArgumentException("targetObjectIds must not be empty");
            }
            for (final String id : targetObjectIds) {
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("targetObjectIds must not contain blank IDs");
                }
            }
            if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
                throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
            }
        }

        /**
         * Returns {@code true} when this request specifies non-default attribute filtering or
         * mirrored-position pasting (requiring Cubism {@code 5.2.00+}).
         *
         * @return {@code true} if custom paste option descriptors are required
         */
        public boolean usesPasteOptions() {
            return !attributeFilter.isAllEnabled() || mirrorConfig.isActive();
        }
    }

    /**
     * Explicit source-to-target object mapping entry for multi-object mapped paste.
     *
     * @param sourceObjectId source model object ID present in the copy session
     * @param targetObjectId destination model object ID in the active model
     */
    record ShapeMappedPastePair(String sourceObjectId, String targetObjectId) {

        /**
         * Validates a source-to-target paste pair.
         *
         * @param sourceObjectId source model object ID
         * @param targetObjectId destination model object ID
         */
        public ShapeMappedPastePair {
            Objects.requireNonNull(sourceObjectId, "sourceObjectId");
            Objects.requireNonNull(targetObjectId, "targetObjectId");
            if (sourceObjectId.isBlank()) {
                throw new IllegalArgumentException("sourceObjectId must not be blank");
            }
            if (targetObjectId.isBlank()) {
                throw new IllegalArgumentException("targetObjectId must not be blank");
            }
        }
    }

    /**
     * Request to apply explicit source-to-target multi-object mapped paste ({@code 5.2.00+}).
     *
     * @param sessionId session identifier from {@link #copyShapes(List)}
     * @param mappings ordered non-empty list of source-to-target object mappings
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether to overwrite existing keyform values
     * @param attributeFilter selective attribute filter ({@code 5.2.00+} when non-default)
     * @param mirrorConfig mirrored-position paste configuration ({@code 5.2.00+} when active)
     */
    record ShapeMappedPasteRequest(
            String sessionId,
            List<ShapeMappedPastePair> mappings,
            float blendWeight,
            boolean overwriteKeyform,
            ShapePasteAttributeFilter attributeFilter,
            ShapeMirrorPasteConfig mirrorConfig) {

        /**
         * Backward-compatible constructor defaulting to full-attribute, non-mirrored paste.
         *
         * @param sessionId session identifier from {@link #copyShapes(List)}
         * @param mappings ordered non-empty list of source-to-target object mappings
         * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
         * @param overwriteKeyform whether to overwrite existing keyform values
         */
        public ShapeMappedPasteRequest(
                final String sessionId,
                final List<ShapeMappedPastePair> mappings,
                final float blendWeight,
                final boolean overwriteKeyform) {
            this(
                    sessionId,
                    mappings,
                    blendWeight,
                    overwriteKeyform,
                    ShapePasteAttributeFilter.all(),
                    ShapeMirrorPasteConfig.disabled());
        }

        /**
         * Validates a mapped paste request.
         *
         * @param sessionId session identifier
         * @param mappings source-to-target mappings
         * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
         * @param overwriteKeyform whether to overwrite existing keyform values
         * @param attributeFilter selective attribute filter
         * @param mirrorConfig mirrored-position paste configuration
         */
        public ShapeMappedPasteRequest {
            Objects.requireNonNull(sessionId, "sessionId");
            Objects.requireNonNull(mappings, "mappings");
            Objects.requireNonNull(attributeFilter, "attributeFilter");
            Objects.requireNonNull(mirrorConfig, "mirrorConfig");
            if (sessionId.isBlank()) {
                throw new IllegalArgumentException("sessionId must not be blank");
            }
            mappings = List.copyOf(mappings);
            if (mappings.isEmpty()) {
                throw new IllegalArgumentException("mappings must not be empty");
            }
            if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
                throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
            }
        }

        /**
         * Returns {@code true} when this request specifies non-default attribute filtering or
         * mirrored-position pasting (requiring Cubism {@code 5.2.00+}).
         *
         * @return {@code true} if custom paste option descriptors are required
         */
        public boolean usesPasteOptions() {
            return !attributeFilter.isAllEnabled() || mirrorConfig.isActive();
        }
    }

    /**
     * Request to copy morph-target blend-weight constraints from one source object to target
     * objects ({@code 5.3.00+}).
     *
     * @param sourceObjectId source model object ID owning constraints to copy
     * @param targetObjectIds ordered non-empty list of destination model object IDs
     * @param overwriteExisting whether to clear existing constraints on targets before copying
     */
    record ShapeConstraintPasteRequest(String sourceObjectId, List<String> targetObjectIds, boolean overwriteExisting) {

        /**
         * Validates a constraint paste request.
         *
         * @param sourceObjectId source model object ID
         * @param targetObjectIds destination model object IDs
         * @param overwriteExisting whether to clear existing constraints on targets before copying
         */
        public ShapeConstraintPasteRequest {
            Objects.requireNonNull(sourceObjectId, "sourceObjectId");
            Objects.requireNonNull(targetObjectIds, "targetObjectIds");
            if (sourceObjectId.isBlank()) {
                throw new IllegalArgumentException("sourceObjectId must not be blank");
            }
            targetObjectIds = List.copyOf(targetObjectIds);
            if (targetObjectIds.isEmpty()) {
                throw new IllegalArgumentException("targetObjectIds must not be empty");
            }
            for (final String id : targetObjectIds) {
                if (id == null || id.isBlank()) {
                    throw new IllegalArgumentException("targetObjectIds must not contain blank IDs");
                }
            }
        }
    }

    /**
     * Structured outcome of a headless shape paste or constraint paste operation.
     *
     * @param status execution status
     * @param affectedObjectIds ordered list of model object IDs mutated by the operation
     * @param appliedWeight blend weight applied by the operation
     * @param overwriteKeyform whether keyform overwrite mode was active
     * @param undoLabel undo group label recorded on the host history stack (empty when not executed)
     * @param message diagnostic detail message (empty when executed cleanly)
     */
    record ShapeCopyPasteResult(
            Status status,
            List<String> affectedObjectIds,
            float appliedWeight,
            boolean overwriteKeyform,
            String undoLabel,
            String message) {

        /**
         * Validates a shape copy/paste result.
         *
         * @param status execution status
         * @param affectedObjectIds affected object IDs
         * @param appliedWeight applied blend weight
         * @param overwriteKeyform whether overwrite mode was active
         * @param undoLabel undo label
         * @param message diagnostic message
         */
        public ShapeCopyPasteResult {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(affectedObjectIds, "affectedObjectIds");
            Objects.requireNonNull(undoLabel, "undoLabel");
            Objects.requireNonNull(message, "message");
            affectedObjectIds = List.copyOf(affectedObjectIds);
        }

        /**
         * Returns {@code true} if the operation executed successfully.
         *
         * @return {@code true} when {@link #status()} is {@link Status#EXECUTED}
         */
        public boolean executed() {
            return status == Status.EXECUTED;
        }
    }

    /**
     * Snapshot of the effective host paste-blend settings.
     *
     * @param overwriteKeyform whether paste-blend overwrites existing keyform values
     * @param blendWeight effective blend weight in {@code [0.0, 1.0]}
     * @param readbackVerified whether the values were verified by host readback
     * @param cubismVersion active Cubism Editor version
     */
    record PasteBlendSettingsSnapshot(
            boolean overwriteKeyform, float blendWeight, boolean readbackVerified, String cubismVersion) {

        /**
         * Validates a paste-blend settings snapshot.
         *
         * @param overwriteKeyform whether paste-blend overwrites existing keyform values
         * @param blendWeight effective blend weight in {@code [0.0, 1.0]}
         * @param readbackVerified whether values were verified by host readback
         * @param cubismVersion active Cubism Editor version
         */
        public PasteBlendSettingsSnapshot {
            Objects.requireNonNull(cubismVersion, "cubismVersion");
            if (!Float.isFinite(blendWeight) || blendWeight < 0.0f || blendWeight > 1.0f) {
                throw new IllegalArgumentException("blendWeight must be finite in [0.0, 1.0]: " + blendWeight);
            }
        }
    }
}

enum UnavailableShapeCopyPasteService implements ShapeCopyPasteService {
    INSTANCE;

    private static IllegalStateException unavailableError(final String operation) {
        return new IllegalStateException(
                "Headless shape copy/paste service is unavailable (no active Cubism modeling session): " + operation);
    }

    @Override
    public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
        throw unavailableError("copyShapes");
    }

    @Override
    public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return new ShapeCopyPasteResult(
                Status.UNAVAILABLE,
                List.of(),
                request.blendWeight(),
                request.overwriteKeyform(),
                "",
                "Headless shape copy/paste service is unavailable");
    }

    @Override
    public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return new ShapeCopyPasteResult(
                Status.UNAVAILABLE,
                List.of(),
                request.blendWeight(),
                request.overwriteKeyform(),
                "",
                "Headless shape copy/paste service is unavailable");
    }

    @Override
    public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
        Objects.requireNonNull(request, "request");
        return new ShapeCopyPasteResult(
                Status.UNAVAILABLE,
                List.of(),
                1.0f,
                request.overwriteExisting(),
                "",
                "Headless shape copy/paste service is unavailable");
    }

    @Override
    public PasteBlendSettingsSnapshot pasteBlendSettings() {
        throw unavailableError("pasteBlendSettings");
    }

    @Override
    public PasteBlendSettingsSnapshot updatePasteBlendSettings(
            final boolean overwriteKeyform, final float blendWeight) {
        throw unavailableError("updatePasteBlendSettings");
    }

    @Override
    public boolean releaseSession(final String sessionId) {
        return false;
    }
}
