package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/**
 * Notification raised when the live integrity state of an active Mirror Relation changes.
 *
 * @param relationId identifier of the affected relation
 * @param modelGuid owning Cubism model GUID
 * @param status updated health status
 * @param message optional diagnostic detail
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record MirrorRelationHealthEvent(
        String relationId, String modelGuid, MirrorRelationHealthStatus status, String message)
        implements TurboismEvent {
    /**
     * Validates non-null fields.
     *
     * @param relationId the relation ID
     * @param modelGuid the model guid
     * @param status the status
     * @param message the detail message
     */
    public MirrorRelationHealthEvent {
        relationId = Objects.requireNonNull(relationId, "relationId");
        modelGuid = Objects.requireNonNull(modelGuid, "modelGuid");
        status = Objects.requireNonNull(status, "status");
        message = message == null ? "" : message;
    }
}
