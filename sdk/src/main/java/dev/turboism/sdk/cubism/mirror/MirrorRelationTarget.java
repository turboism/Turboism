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
    /**
     * Validates required target fields.
     *
     * @param kind the kind
     * @param objectGuid the object guid
     * @param objectId the object ID
     * @param displayName the display name
     */
    public MirrorRelationTarget {
        kind = Objects.requireNonNull(kind, "kind");
        objectGuid = MirrorContracts.requireText(objectGuid, "objectGuid");
        objectId = objectId == null ? "" : objectId.trim();
        displayName = displayName == null || displayName.isBlank() ? objectId : displayName.trim();
    }
}
