package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.List;
import java.util.Objects;

/**
 * Notification raised when live synchronization automatically maps new parameter rules for an
 * active Mirror Relation.
 *
 * @param relationId identifier of the affected Mirror Relation
 * @param modelGuid owning Cubism model GUID
 * @param updatedRules complete immutable updated parameter rule list
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record MirrorParametersAutoMappedEvent(
        String relationId, String modelGuid, List<MirrorParameterRule> updatedRules) implements TurboismEvent {
    /**
     * Validates non-null fields and defensively copies {@code updatedRules}.
     *
     * @param relationId the relation ID
     * @param modelGuid the model GUID
     * @param updatedRules the complete updated rule list
     */
    public MirrorParametersAutoMappedEvent {
        relationId = Objects.requireNonNull(relationId, "relationId");
        modelGuid = Objects.requireNonNull(modelGuid, "modelGuid");
        updatedRules = List.copyOf(Objects.requireNonNull(updatedRules, "updatedRules"));
    }
}
