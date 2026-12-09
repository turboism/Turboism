package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import java.util.Objects;

/**
 * Notification raised when a user attempts to edit both sides of a Mirror Relation simultaneously.
 *
 * @param relationId identifier of the conflicting Mirror Relation
 * @param modelGuid owning Cubism model GUID
 * @param leftName display name of object A
 * @param rightName display name of object B
 * @param message diagnostic explanation of the blocked edit
 */
@CubismEditor
public record MirrorConflictEvent(
        String relationId, String modelGuid, String leftName, String rightName, String message) {
    /** Validates non-null event fields. */
    public MirrorConflictEvent {
        relationId = Objects.requireNonNull(relationId, "relationId");
        modelGuid = Objects.requireNonNull(modelGuid, "modelGuid");
        leftName = leftName == null ? "" : leftName;
        rightName = rightName == null ? "" : rightName;
        message = message == null ? "" : message;
    }
}
