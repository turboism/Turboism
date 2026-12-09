package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Immutable descriptor of one native Cubism object participating in a Mirror Relation.
 *
 * @param kind object type (ArtMesh, Warp Deformer, or Rotation Deformer)
 * @param objectGuid stable native GUID string
 * @param objectId user-visible object ID string
 * @param displayName localized or local display name
 */
@CubismEditor
public record MirrorRelationTarget(MirrorObjectKind kind, String objectGuid, String objectId, String displayName) {
    /** Validates required target fields. */
    public MirrorRelationTarget {
        kind = Objects.requireNonNull(kind, "kind");
        objectGuid = requireText(objectGuid, "objectGuid");
        objectId = objectId == null ? "" : objectId.trim();
        displayName = displayName == null || displayName.isBlank() ? objectId : displayName.trim();
    }

    private static String requireText(final String value, final String fieldName) {
        Objects.requireNonNull(value, fieldName);
        final String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return trimmed;
    }
}
