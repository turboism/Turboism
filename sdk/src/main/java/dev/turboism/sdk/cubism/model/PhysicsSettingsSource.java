package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/** Read-only projection of one physics settings source document. */
@CubismEditor
public interface PhysicsSettingsSource {

    /** Returns the source document's identifier text. */
    String id();

    /** Returns the source document's display name. */
    String name();

    /** Returns whether this physics group is enabled. */
    default boolean enabled() {
        return true;
    }

    /** Returns the source's total pendulum angle, in degrees. */
    float totalAngle();

    /** Returns the number of input parameter bindings on this source. */
    int inputCount();

    /** Returns the number of output parameter bindings on this source. */
    int outputCount();

    /** Returns the number of pendulum vertices on this source. */
    int vertexCount();

    /** Returns the minimum position normalization bound. */
    default float normalizationPositionMin() {
        return -10.0F;
    }

    /** Returns the default position normalization value. */
    default float normalizationPositionDefault() {
        return 0.0F;
    }

    /** Returns the maximum position normalization bound. */
    default float normalizationPositionMax() {
        return 10.0F;
    }

    /** Returns the minimum angle normalization bound. */
    default float normalizationAngleMin() {
        return -10.0F;
    }

    /** Returns the default angle normalization value. */
    default float normalizationAngleDefault() {
        return 0.0F;
    }

    /** Returns the maximum angle normalization bound. */
    default float normalizationAngleMax() {
        return 10.0F;
    }

    /** Returns detailed input bindings when exposed by the host. */
    default List<PhysicsSettings.InputBinding> inputs() {
        return List.of();
    }

    /** Returns detailed output bindings when exposed by the host. */
    default List<PhysicsSettings.OutputBinding> outputs() {
        return List.of();
    }

    /** Returns detailed pendulum vertices when exposed by the host. */
    default List<PhysicsSettings.PendulumVertex> vertices() {
        return List.of();
    }
}
