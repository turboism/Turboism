package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Result of duplicating one native Cubism object into its mirrored partner.
 *
 * @param succeeded whether duplication and mirroring committed cleanly
 * @param message status or error detail message
 * @param createdGuid native GUID of newly created object B (empty on failure)
 * @param createdId user-visible object ID of newly created object B
 * @param createdName display name of newly created object B
 * @param resolvedParameterRules finalized parameter rules with newly created counterpart IDs resolved
 * @param vertexMapAtoB proven 1:1 vertex/grid index mapping from A to created B
 */
@CubismEditor
public record DuplicateMirroredResult(
        boolean succeeded,
        String message,
        String createdGuid,
        String createdId,
        String createdName,
        List<MirrorParameterRule> resolvedParameterRules,
        List<Integer> vertexMapAtoB) {
    /**
     * Normalizes strings and defensively copies lists.
     *
     * @param succeeded the succeeded
     * @param message the detail message
     * @param createdGuid the created guid
     * @param createdId the created ID
     * @param createdName the created name
     * @param resolvedParameterRules the resolved parameter rules
     * @param vertexMapAtoB the vertex map ato b
     */
    public DuplicateMirroredResult {
        message = message == null ? "" : message;
        createdGuid = createdGuid == null ? "" : createdGuid;
        createdId = createdId == null ? "" : createdId;
        createdName = createdName == null ? "" : createdName;
        resolvedParameterRules = List.copyOf(Objects.requireNonNull(resolvedParameterRules, "resolvedParameterRules"));
        vertexMapAtoB = List.copyOf(Objects.requireNonNull(vertexMapAtoB, "vertexMapAtoB"));
    }

    /**
     * Creates a failed duplication outcome with diagnostic message.
     *
     * @param message the detail message
     * @return the failed
     */
    public static DuplicateMirroredResult failed(final String message) {
        return new DuplicateMirroredResult(false, message, "", "", "", List.of(), List.of());
    }
}
