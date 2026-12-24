package dev.turboism.adapter.cubism.edit;

import dev.turboism.sdk.cubism.event.CubismOperation;
import java.util.Optional;

/**
 * Callback receiving committed semantic operations flushed when an {@link RuntimeEditSession}
 * commits cleanly.
 */
@FunctionalInterface
public interface EditSessionCommitPublisher {

    /**
     * Publishes one semantic operation after the session's native undo group has committed.
     *
     * @param operation the typed semantic operation that was performed inside the session
     * @param subjectId the optional stable identifier of the mutated target
     * @param label the optional human-readable operation label
     */
    void publish(CubismOperation operation, Optional<String> subjectId, Optional<String> label);
}
