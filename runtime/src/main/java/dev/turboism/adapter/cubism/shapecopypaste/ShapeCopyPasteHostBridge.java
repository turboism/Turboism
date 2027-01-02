package dev.turboism.adapter.cubism.shapecopypaste;

import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Internal host bridge contract for headless shape copy/paste operations.
 *
 * <p>All production implementations resolve host classes, fields, and methods strictly through
 * externalized verification manifests via {@link dev.turboism.mapping.verification.resolver.VerifiedMemberResolver}
 * with zero hardcoded obfuscated symbol names and zero polling loops.</p>
 */
public interface ShapeCopyPasteHostBridge {

    /**
     * Resolved host model object handle with its classified {@link ShapeObjectKind}.
     *
     * @param objectId stable model object identifier
     * @param kind classified Cubism object kind
     * @param hostObject opaque host {@code ACParameterControllable} instance
     * @param vertexCount vertex or control-point count for topology checks (0 if not applicable)
     * @param pointWeightCount point-weight count for topology checks (0 if not applicable)
     */
    record ResolvedObject(
            String objectId, ShapeObjectKind kind, Object hostObject, int vertexCount, int pointWeightCount) {}

    /**
     * Captured host shape copy payload paired with its source object metadata.
     *
     * @param source resolved source object metadata
     * @param hostCopyData opaque host {@code CClipboardData_BlendShape$AShapeCopyData} instance
     */
    record CapturedShape(ResolvedObject source, Object hostCopyData) {}

    /**
     * Returns the active reviewed Cubism Editor version string.
     *
     * @return active Cubism Editor version string
     */
    String cubismVersion();

    /**
     * Returns {@code true} when multi-object mapped paste selectors are verified for this host.
     *
     * @return {@code true} if mapped paste is supported
     */
    boolean supportsMappedPaste();

    /**
     * Returns {@code true} when selective attribute filtering and mirrored-position paste option
     * descriptor selectors ({@code 5.2.00+}) are verified for this host.
     *
     * @return {@code true} if selective attribute filtering and mirrored paste are supported
     */
    default boolean supportsPasteOptions() {
        return supportsMappedPaste();
    }

    /**
     * Returns {@code true} when constraint paste and extended object kinds (Part/Alias) are verified.
     *
     * @return {@code true} if constraint paste is supported
     */
    boolean supportsConstraintPaste();

    /**
     * Returns {@code true} when the host canvas is currently inside an active edit transaction.
     *
     * @return {@code true} if the canvas is currently editing
     */
    boolean isCanvasEditing();

    /**
     * Resolves a model object on the active modeling document by its stable ID.
     *
     * @param objectId stable model object identifier
     * @return resolved object metadata if found
     */
    Optional<ResolvedObject> findObject(String objectId);

    /**
     * Captures a headless {@code AShapeCopyData} snapshot without touching the system clipboard.
     *
     * @param source resolved source object metadata
     * @return captured host shape payload
     */
    CapturedShape captureShape(ResolvedObject source);

    /**
     * Executes a single-target or multi-target blend paste inside an atomic Undo group.
     *
     * @param pairs ordered list of (capturedSource, resolvedTarget) pairs
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether existing keyform values should be overwritten
     * @param undoLabel undo group label
     */
    void applyBlendPaste(
            List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            float blendWeight,
            boolean overwriteKeyform,
            String undoLabel);

    /**
     * Executes a single-target or multi-target blend paste with selective attribute filtering
     * and/or mirrored-position pasting ({@code 5.2.00+}) inside an atomic Undo group.
     *
     * @param pairs ordered list of (capturedSource, resolvedTarget) pairs
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether existing keyform values should be overwritten
     * @param undoLabel undo group label
     * @param attributeFilter selective attribute filter
     * @param mirrorConfig mirrored-position paste configuration
     */
    default void applyBlendPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig) {
        applyBlendPaste(pairs, blendWeight, overwriteKeyform, undoLabel);
    }

    /**
     * Executes an explicit source-to-target multi-object mapped paste ({@code 5.2.00+}) inside
     * an atomic Undo group.
     *
     * @param pairs ordered list of (capturedSource, resolvedTarget) pairs
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether existing keyform values should be overwritten
     * @param undoLabel undo group label
     */
    void applyMappedPaste(
            List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            float blendWeight,
            boolean overwriteKeyform,
            String undoLabel);

    /**
     * Executes an explicit source-to-target multi-object mapped paste with selective attribute
     * filtering and/or mirrored-position pasting ({@code 5.2.00+}) inside an atomic Undo group.
     *
     * @param pairs ordered list of (capturedSource, resolvedTarget) pairs
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @param overwriteKeyform whether existing keyform values should be overwritten
     * @param undoLabel undo group label
     * @param attributeFilter selective attribute filter
     * @param mirrorConfig mirrored-position paste configuration
     */
    default void applyMappedPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig) {
        applyMappedPaste(pairs, blendWeight, overwriteKeyform, undoLabel);
    }

    /**
     * Copies morph-target blend-weight constraints ({@code 5.3.00+}) from {@code source} to
     * {@code targets} inside an atomic Undo group.
     *
     * @param source resolved source object
     * @param targets ordered list of resolved target objects
     * @param overwriteExisting whether to replace conflicting constraints on each target (matching
     *     morph/constraint parameter pair within the host's {@code 0.001f} value tolerance) while
     *     preserving unrelated constraints
     * @param undoLabel undo group label
     */
    void applyConstraintPaste(
            ResolvedObject source, List<ResolvedObject> targets, boolean overwriteExisting, String undoLabel);

    /**
     * Reads the current effective host paste-blend settings.
     *
     * @return current paste-blend settings snapshot
     */
    PasteBlendSettingsSnapshot readPasteBlendSettings();

    /**
     * Writes host paste-blend settings, verifies by readback, and rolls back on failure.
     *
     * @param overwriteKeyform whether paste-blend overwrites existing keyform values
     * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
     * @return readback-verified settings snapshot
     */
    PasteBlendSettingsSnapshot writePasteBlendSettings(boolean overwriteKeyform, float blendWeight);
}
