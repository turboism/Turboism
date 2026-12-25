package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.List;
import java.util.Optional;

/**
 * Read-only projection of one Cubism 5.2+ Animation Parameter Controller marker.
 */
@CubismEditor(from = "5.2.00")
public interface ParameterControllerMarker {

    /**
     * Returns the controller marker's stable native GUID string.
     *
     * @return the guid value
     */
    String guid();

    /**
     * Returns the controller marker's display name.
     *
     * @return the name value
     */
    String name();

    /**
     * Returns whether this marker is a Single-point or Direction controller.
     *
     * @return the kind value
     */
    ParameterControllerKind kind();

    /**
     * Returns whether this controller operates in standalone mode.
     *
     * @return the standAlone value
     */
    boolean standAlone();

    /**
     * Returns the parameter IDs controlled by this marker in stable order.
     *
     * @return the controlParameterIds value
     */
    List<ParameterId> controlParameterIds();

    /**
     * Returns the native point GUIDs bound to this controller (1 for single-point, 2 for direction).
     *
     * @return the pointGuids value
     */
    List<String> pointGuids();

    /**
     * Returns the tracked target, mode, target track, contact clamps, and weight ({@code 0–100}),
     * when target tracking is configured.
     *
     * @return the targetTracking value
     */
    Optional<ParameterControllerTargetTracking> targetTracking();

    /**
     * Returns the marker's packed {@code 0xRRGGBB} mark colour when the running host exposes one.
     *
     * <p>The host exposes mark colours from Cubism 5.2.00; the projection is empty when the
     * running version has no verified mark-colour selector, so callers can distinguish "no colour"
     * from "not readable".</p>
     *
     * @return the markColor value
     */
    @CubismEditor(from = "5.2.00")
    default Optional<Integer> markColor() {
        return Optional.empty();
    }

    /**
     * Returns whether the marker is selection-locked when the running host exposes the state.
     *
     * <p>Selection lock was added in Cubism 5.3.00. On Cubism 5.2.00 through 5.2.03 the projection
     * is empty and every other controller operation keeps working, so callers degrade instead of
     * failing.</p>
     *
     * @return the selectionLock value
     */
    @CubismEditor(from = "5.3.00")
    default Optional<Boolean> selectionLock() {
        return Optional.empty();
    }
}
