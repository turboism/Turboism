package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/** Read-only projection of one physics settings source document. */
@CubismEditor
public interface PhysicsSettingsSource {

    /**
     * Returns the source document's identifier text.
     *
     * @return the ID
     */
    String id();

    /**
     * Returns the source document's display name.
     *
     * @return the name
     */
    String name();

    /**
     * Returns whether this physics group is enabled.
     *
     * @return {@code true} if the operation succeeded, otherwise {@code false}
     */
    default boolean enabled() {
        return true;
    }

    /**
     * Returns the source's total pendulum angle, in degrees.
     *
     * @return the total angle
     */
    float totalAngle();

    /**
     * Returns the number of input parameter bindings on this source.
     *
     * @return the input count
     */
    int inputCount();

    /**
     * Returns the number of output parameter bindings on this source.
     *
     * @return the output count
     */
    int outputCount();

    /**
     * Returns the number of pendulum vertices on this source.
     *
     * @return the vertex count
     */
    int vertexCount();

    /**
     * Returns the minimum position normalization bound.
     *
     * @return the normalization position min
     */
    default float normalizationPositionMin() {
        return -10.0F;
    }

    /**
     * Returns the default position normalization value.
     *
     * @return the normalization position default
     */
    default float normalizationPositionDefault() {
        return 0.0F;
    }

    /**
     * Returns the maximum position normalization bound.
     *
     * @return the normalization position max
     */
    default float normalizationPositionMax() {
        return 10.0F;
    }

    /**
     * Returns the minimum angle normalization bound.
     *
     * @return the normalization angle min
     */
    default float normalizationAngleMin() {
        return -10.0F;
    }

    /**
     * Returns the default angle normalization value.
     *
     * @return the normalization angle default
     */
    default float normalizationAngleDefault() {
        return 0.0F;
    }

    /**
     * Returns the maximum angle normalization bound.
     *
     * @return the normalization angle max
     */
    default float normalizationAngleMax() {
        return 10.0F;
    }

    /**
     * Returns detailed input bindings when exposed by the host.
     *
     * @return the inputs
     */
    default List<PhysicsSettings.InputBinding> inputs() {
        return List.of();
    }

    /**
     * Returns detailed output bindings when exposed by the host.
     *
     * @return the outputs
     */
    default List<PhysicsSettings.OutputBinding> outputs() {
        return List.of();
    }

    /**
     * Returns detailed pendulum vertices when exposed by the host.
     *
     * @return the vertices
     */
    default List<PhysicsSettings.PendulumVertex> vertices() {
        return List.of();
    }
}
