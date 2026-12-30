package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import java.util.List;
import java.util.Objects;

/**
 * Immutable read-only clipping configuration for one clip-mask target object
 * ({@link ClipMaskTargetKind#ART_MESH}, {@link ClipMaskTargetKind#ART_PATH},
 * {@link ClipMaskTargetKind#PART}, or {@link ClipMaskTargetKind#ALIAS}).
 *
 * @param targetMeshId the target object GUID
 * @param orderedMaskSourceIds the ordered mask source GUIDs
 * @param inverted whether the clipping mask is inverted
 * @param targetKind the target object kind
 */
@CubismEditor
public record ClipMaskSnapshot(
        String targetMeshId, List<String> orderedMaskSourceIds, boolean inverted, ClipMaskTargetKind targetKind) {
    /**
     * Creates a new {@code ClipMaskSnapshot} instance.
     *
     * @param targetMeshId the target object GUID
     * @param orderedMaskSourceIds the ordered mask source GUIDs
     * @param inverted whether the clipping mask is inverted
     * @param targetKind the target object kind
     */
    public ClipMaskSnapshot {
        Objects.requireNonNull(targetMeshId, "targetMeshId");
        if (targetMeshId.isBlank()) {
            throw new IllegalArgumentException("targetMeshId must not be blank");
        }
        orderedMaskSourceIds = List.copyOf(orderedMaskSourceIds);
        for (String sourceId : orderedMaskSourceIds) {
            Objects.requireNonNull(sourceId, "orderedMaskSourceIds element");
            if (sourceId.isBlank()) {
                throw new IllegalArgumentException("orderedMaskSourceIds must not contain blank values");
            }
        }
        Objects.requireNonNull(targetKind, "targetKind");
    }

    /**
     * Creates a new {@code ClipMaskSnapshot} instance targeting an {@link ClipMaskTargetKind#ART_MESH}.
     *
     * @param targetMeshId the target mesh ID
     * @param orderedMaskSourceIds the ordered mask source IDs
     * @param inverted whether the clipping mask is inverted
     */
    public ClipMaskSnapshot(
            final String targetMeshId, final List<String> orderedMaskSourceIds, final boolean inverted) {
        this(targetMeshId, orderedMaskSourceIds, inverted, ClipMaskTargetKind.ART_MESH);
    }
}
