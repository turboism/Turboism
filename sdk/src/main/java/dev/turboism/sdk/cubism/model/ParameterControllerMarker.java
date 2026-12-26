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
     * Returns the tracked target and weight ({@code 0–100}), when target tracking is configured.
     *
     * @return the targetTracking value
     */
    Optional<ParameterControllerTargetTracking> targetTracking();

    /**
     * Returns the marker's display point color, when available (Cubism 5.2.00+).
     *
     * @return the marker point color, or empty when unavailable
     */
    @CubismEditor(from = "5.2.00")
    default Optional<Color> pointColor() {
        return Optional.empty();
    }

    /**
     * Returns whether selection lock is enabled on this marker (Cubism 5.3.00+).
     *
     * @return the select-lock state, or empty on Cubism versions earlier than 5.3.00
     */
    @CubismEditor(from = "5.3.00")
    default Optional<Boolean> selectLock() {
        return Optional.empty();
    }
}
