package dev.turboism.sdk.cubism.guide;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Runtime surface for native modeling guides.
 *
 * <p>Native guides keep their host orientation, position, color and memo. This service adds a
 * runtime line angle per guide, angled rendering and snapping, and an optional direction
 * constraint for object movement. The runtime does not write guide angles into the host document;
 * plugins own persistence for that state.</p>
 */
@CubismEditor(from = "5.0.00")
public interface ModelingGuideService {

    /**
     * Returns the active model's native guides with their current runtime angles.
     *
     * @return an immutable snapshot; empty when no modeling document is active or the host bridge
     *     is unavailable
     */
    List<ModelingGuide> guides();

    /**
     * Sets one guide's absolute line direction and repaints the modeling canvas.
     *
     * @param id the guide identity from {@link #guides()}
     * @param angleDegrees the absolute direction angle in degrees; normalized to [0, 180)
     * @return {@code true} when the active model owns the guide and the angle was applied
     * @throws IllegalArgumentException when {@code angleDegrees} is not finite
     */
    boolean setGuideAngle(GuideId id, float angleDegrees);

    /**
     * Clears every runtime angle override and restores native guide directions.
     *
     * <p>Plugins call this when they disable so the session returns to native host guides.</p>
     */
    void resetGuideAngles();

    /**
     * Enables or disables the direction constraint for object movement.
     *
     * <p>While enabled, a drag delta projects onto the guide direction closest to it.</p>
     *
     * @param enabled whether the constraint applies to native drag movement
     */
    void setDirectionConstraintEnabled(boolean enabled);

    /**
     * Returns whether the direction constraint currently applies to native drag movement.
     *
     * @return {@code true} while movement is constrained
     */
    boolean isDirectionConstraintEnabled();

    /**
     * Subscribes to guide snapshot and angle changes.
     *
     * <p>Callbacks may run on the host UI thread. Listeners must return quickly and must not
     * call blocking IO.</p>
     *
     * @param listener receives each changed immutable guide snapshot
     * @return a registration whose closure removes the listener
     */
    Registration observe(Consumer<List<ModelingGuide>> listener);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} only for the {@link #unavailable()} sentinel or an unbound host hook
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns the shared fail-closed sentinel.
     *
     * @return the unavailable
     */
    static ModelingGuideService unavailable() {
        return Unavailable.INSTANCE;
    }

    /** Sentinel returned by {@link #unavailable()}: every host operation fails closed. */
    enum Unavailable implements ModelingGuideService {
        /** Instance option. */
        INSTANCE;

        @Override
        public List<ModelingGuide> guides() {
            return List.of();
        }

        @Override
        public boolean setGuideAngle(final GuideId id, final float angleDegrees) {
            Objects.requireNonNull(id, "id");
            ModelingGuide.normalizeAngleDegrees(angleDegrees);
            return false;
        }

        @Override
        public void resetGuideAngles() {
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }

        @Override
        public void setDirectionConstraintEnabled(final boolean enabled) {
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }

        @Override
        public boolean isDirectionConstraintEnabled() {
            return false;
        }

        @Override
        public Registration observe(final Consumer<List<ModelingGuide>> listener) {
            Objects.requireNonNull(listener, "listener");
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }

        @Override
        public boolean isAvailable() {
            return false;
        }
    }
}
