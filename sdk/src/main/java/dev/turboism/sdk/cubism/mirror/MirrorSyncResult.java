package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * Result of a one-shot full synchronization across a Mirror Relation.
 *
 * @param succeeded whether synchronization committed cleanly
 * @param message human-readable outcome detail
 * @param syncedKeyforms number of keyforms synchronized onto the destination object
 * @param updatedRules finalized parameter rules including any auto-paired or created parameters
 */
@CubismEditor
public record MirrorSyncResult(
        boolean succeeded, String message, int syncedKeyforms, List<MirrorParameterRule> updatedRules) {
    /**
     * Normalizes text and defensively copies parameter rules.
     *
     * @param succeeded the succeeded
     * @param message the detail message
     * @param syncedKeyforms the synced keyforms
     * @param updatedRules the updated rules
     */
    public MirrorSyncResult {
        message = message == null ? "" : message;
        updatedRules = List.copyOf(Objects.requireNonNull(updatedRules, "updatedRules"));
    }

    /**
     * Creates a failed sync outcome with diagnostic message.
     *
     * @param message the detail message
     * @return the failed
     */
    public static MirrorSyncResult failed(final String message) {
        return new MirrorSyncResult(false, message, 0, List.of());
    }
}
