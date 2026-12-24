package dev.turboism.sdk.cubism.clipmask;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * One conditional ArtMesh clip-mask replacement in an all-or-nothing batch.
 *
 * @param targetArtMeshId the target art mesh ID
 * @param expectedMaskArtMeshIds the expected mask art mesh IDs
 * @param expectedInverted the expected inverted
 * @param replacementMaskArtMeshIds the replacement mask art mesh IDs
 * @param replacementInverted the replacement inverted
 */
@CubismEditor
public record ClipMaskReplacement(
        ArtMeshId targetArtMeshId,
        List<ArtMeshId> expectedMaskArtMeshIds,
        boolean expectedInverted,
        List<ArtMeshId> replacementMaskArtMeshIds,
        boolean replacementInverted) {
    /**
     * Creates a new {@code ClipMaskReplacement} instance.
     *
     * @param targetArtMeshId the target art mesh ID
     * @param expectedMaskArtMeshIds the expected mask art mesh IDs
     * @param expectedInverted the expected inverted
     * @param replacementMaskArtMeshIds the replacement mask art mesh IDs
     * @param replacementInverted the replacement inverted
     */
    public ClipMaskReplacement {
        targetArtMeshId = Objects.requireNonNull(targetArtMeshId, "targetArtMeshId");
        expectedMaskArtMeshIds = List.copyOf(Objects.requireNonNull(expectedMaskArtMeshIds, "expectedMaskArtMeshIds"));
        replacementMaskArtMeshIds =
                List.copyOf(Objects.requireNonNull(replacementMaskArtMeshIds, "replacementMaskArtMeshIds"));
        if (replacementMaskArtMeshIds.isEmpty()) {
            throw new IllegalArgumentException("replacementMaskArtMeshIds must not be empty");
        }
        rejectInvalid(targetArtMeshId, expectedMaskArtMeshIds, "expectedMaskArtMeshIds");
        rejectInvalid(targetArtMeshId, replacementMaskArtMeshIds, "replacementMaskArtMeshIds");
    }

    private static void rejectInvalid(
            final ArtMeshId targetArtMeshId, final List<ArtMeshId> maskArtMeshIds, final String fieldName) {
        final HashSet<ArtMeshId> unique = new HashSet<>();
        for (ArtMeshId maskArtMeshId : maskArtMeshIds) {
            Objects.requireNonNull(maskArtMeshId, fieldName + " element");
            if (targetArtMeshId.equals(maskArtMeshId)) {
                throw new IllegalArgumentException("an ArtMesh cannot mask itself");
            }
            if (!unique.add(maskArtMeshId)) {
                throw new IllegalArgumentException(fieldName + " must not contain duplicates");
            }
        }
    }
}
