package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * One conditional model-object rename in an all-or-nothing multi-object batch.
 *
 * <p>The expected name makes the batch conditional: when any target no longer carries the name the
 * caller previewed, the whole batch is refused before any mutation instead of renaming an object
 * the operator never saw. The whole batch is applied inside one Editor edit, so it undoes as one
 * step and coalesces palette refreshes.</p>
 *
 * @param kind the target object family
 * @param objectId stable identifier of the target object within its family
 * @param expectedName the name the caller observed, used as the precondition
 * @param replacementName the name to apply
 */
@CubismEditor(from = "5.0.00")
public record ObjectRename(Kind kind, String objectId, String expectedName, String replacementName) {

    /** Longest name this batch accepts, matching the model-object name limit. */
    public static final int MAX_NAME_LENGTH = DeformerRename.MAX_NAME_LENGTH;

    /** Model object families supported by {@link CubismModel#renameObjects(List)}. */
    @CubismEditor(from = "5.0.00")
    public enum Kind {
        /** Part object. */
        PART,
        /** Warp or Rotation Deformer object. */
        DEFORMER,
        /** ArtMesh drawable object. */
        ART_MESH,
        /** Parameter object. */
        PARAMETER
    }

    /**
     * Creates a new {@code ObjectRename} instance.
     *
     * @param kind the target object family
     * @param objectId the target object identifier
     * @param expectedName the expected current name
     * @param replacementName the replacement name
     */
    public ObjectRename {
        kind = Objects.requireNonNull(kind, "kind");
        objectId = Objects.requireNonNull(objectId, "objectId");
        if (objectId.isBlank()) {
            throw new IllegalArgumentException("objectId must not be blank");
        }
        expectedName = Objects.requireNonNull(expectedName, "expectedName");
        replacementName = Objects.requireNonNull(replacementName, "replacementName");
        if (replacementName.isBlank()) {
            throw new IllegalArgumentException("replacementName must not be blank");
        }
        if (replacementName.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("replacementName must not exceed " + MAX_NAME_LENGTH + " characters");
        }
    }

    /**
     * Creates a conditional rename for a Part.
     *
     * @param partId the Part identifier
     * @param expectedName the expected current name
     * @param replacementName the replacement name
     * @return the conditional rename
     */
    public static ObjectRename part(final PartId partId, final String expectedName, final String replacementName) {
        return new ObjectRename(
                Kind.PART, Objects.requireNonNull(partId, "partId").value(), expectedName, replacementName);
    }

    /**
     * Creates a conditional rename for a Warp or Rotation Deformer.
     *
     * @param deformerId the Deformer identifier
     * @param expectedName the expected current name
     * @param replacementName the replacement name
     * @return the conditional rename
     */
    public static ObjectRename deformer(
            final DeformerId deformerId, final String expectedName, final String replacementName) {
        return new ObjectRename(
                Kind.DEFORMER, Objects.requireNonNull(deformerId, "deformerId").value(), expectedName, replacementName);
    }

    /**
     * Creates a conditional rename for an ArtMesh.
     *
     * @param artMeshId the ArtMesh identifier
     * @param expectedName the expected current name
     * @param replacementName the replacement name
     * @return the conditional rename
     */
    public static ObjectRename artMesh(
            final ArtMeshId artMeshId, final String expectedName, final String replacementName) {
        return new ObjectRename(
                Kind.ART_MESH, Objects.requireNonNull(artMeshId, "artMeshId").value(), expectedName, replacementName);
    }

    /**
     * Creates a conditional rename for a Parameter.
     *
     * @param parameterId the Parameter identifier
     * @param expectedName the expected current name
     * @param replacementName the replacement name
     * @return the conditional rename
     */
    public static ObjectRename parameter(
            final ParameterId parameterId, final String expectedName, final String replacementName) {
        return new ObjectRename(
                Kind.PARAMETER,
                Objects.requireNonNull(parameterId, "parameterId").value(),
                expectedName,
                replacementName);
    }

    /**
     * Rejects a batch that names the same object twice.
     *
     * @param renames the batch to validate
     * @return the same list, defensively copied
     * @throws IllegalArgumentException when an object appears more than once
     */
    public static List<ObjectRename> requireUnique(final List<ObjectRename> renames) {
        final List<ObjectRename> batch = List.copyOf(Objects.requireNonNull(renames, "renames"));
        final HashSet<String> seen = new HashSet<>();
        for (ObjectRename rename : batch) {
            final String key = rename.kind().name() + ":" + rename.objectId();
            if (!seen.add(key)) {
                throw new IllegalArgumentException(
                        "renames must not repeat an object: " + rename.kind() + ":" + rename.objectId());
            }
        }
        return batch;
    }
}
