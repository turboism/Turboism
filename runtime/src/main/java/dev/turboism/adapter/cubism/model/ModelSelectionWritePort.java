package dev.turboism.adapter.cubism.model;

import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.ModelSelectionResult;
import java.util.List;

/**
 * Port used by {@link RuntimeModelSelectionService} to execute fail-closed host-thread model
 * object and parameter selection writes without coupling {@code adapter.cubism.model} to
 * {@code adapter.cubism.editor.object}.
 */
public interface ModelSelectionWritePort {

    /**
     * Returns whether any selection write capability is currently admitted on the active host.
     *
     * @return {@code true} when object or parameter selection writes are available
     */
    boolean isAvailable();

    /**
     * Selects a single model object in the active modeling document on the host thread.
     *
     * @param target the target object reference
     * @return typed selection result
     */
    ModelSelectionResult selectObject(ModelObjectReference target);

    /**
     * Selects multiple model objects in the active modeling document on the host thread.
     *
     * @param targets the target object references, never {@code null} and containing no {@code null} elements
     * @return typed selection result
     */
    ModelSelectionResult selectObjects(List<ModelObjectReference> targets);

    /**
     * Clears the current model object selection in the active modeling document on the host thread.
     *
     * @return typed selection result
     */
    ModelSelectionResult clearSelection();

    /**
     * Selects and scrolls to a parameter row in the active modeling document on the host thread.
     *
     * @param parameterId the target parameter identifier
     * @return typed selection result
     */
    ModelSelectionResult selectParameter(ParameterId parameterId);
}
