package dev.turboism.plugin.virtualbonedeformer.solver;

import dev.turboism.plugin.virtualbonedeformer.model.SkeletalPhysicsConfig;
import java.util.HashMap;
import java.util.Map;

/**
 * Per-constraint runtime integration state for Spine 2D / {@code zipzi-2d} 4-DOF skeletal physics.
 *
 * <p>Tracks origin displacement/velocity, tip position/velocity, fixed-timestep accumulator, and
 * last evaluated timeline timestamp so backward timeline scrubs trigger a deterministic reset.</p>
 */
public final class SkeletalPhysicsState {

    /** Per-physics-constraint spring integration state. */
    public static final class ConstraintState {
        boolean initialized;
        double lastOriginX;
        double lastOriginY;
        double offsetX;
        double offsetY;
        double velX;
        double velY;
        double tipX;
        double tipY;
        double tipVelX;
        double tipVelY;
        double remainingTime;

        /** Creates an uninitialized constraint state that will snap to rest on first evaluation. */
        public ConstraintState() {}

        /**
         * Resets all velocities and offsets to zero and snaps tracked positions to the current
         * kinematic pose.
         *
         * @param originX current bone world origin X
         * @param originY current bone world origin Y
         * @param currentTipX current bone world tip X
         * @param currentTipY current bone world tip Y
         */
        public void reset(
                final double originX, final double originY, final double currentTipX, final double currentTipY) {
            this.initialized = true;
            this.lastOriginX = originX;
            this.lastOriginY = originY;
            this.offsetX = 0.0;
            this.offsetY = 0.0;
            this.velX = 0.0;
            this.velY = 0.0;
            this.tipX = currentTipX;
            this.tipY = currentTipY;
            this.tipVelX = 0.0;
            this.tipVelY = 0.0;
            this.remainingTime = 0.0;
        }

        /**
         * Returns the current origin X displacement in world space.
         *
         * @return X offset
         */
        public double offsetX() {
            return offsetX;
        }

        /**
         * Returns the current origin Y displacement in world space.
         *
         * @return Y offset
         */
        public double offsetY() {
            return offsetY;
        }

        /**
         * Returns the simulated tip X coordinate in world space.
         *
         * @return tip X
         */
        public double tipX() {
            return tipX;
        }

        /**
         * Returns the simulated tip Y coordinate in world space.
         *
         * @return tip Y
         */
        public double tipY() {
            return tipY;
        }

        /**
         * Returns whether this state has been initialized.
         *
         * @return {@code true} if initialized
         */
        public boolean isInitialized() {
            return initialized;
        }
    }

    private final Map<String, ConstraintState> statesByConstraintId = new HashMap<>();
    private double lastTimelineSeconds = Double.NaN;

    /** Creates an empty physics state container. */
    public SkeletalPhysicsState() {}

    /**
     * Returns or creates the mutable {@link ConstraintState} for {@code config}.
     *
     * @param config physics configuration
     * @return state instance
     */
    public ConstraintState stateFor(final SkeletalPhysicsConfig config) {
        return statesByConstraintId.computeIfAbsent(config.id(), ignored -> new ConstraintState());
    }

    /**
     * Clears all constraint states and timeline tracking so the next evaluation starts from a
     * deterministic zero-velocity rest state.
     */
    public void resetAll() {
        statesByConstraintId.clear();
        lastTimelineSeconds = Double.NaN;
    }

    /**
     * Computes the elapsed delta time for a timeline timestamp, automatically resetting all states
     * when {@code timelineSeconds} jumps backward (timeline scrub/loop restart).
     *
     * @param timelineSeconds monotonic or scrubbed timeline time in seconds
     * @return non-negative delta time in seconds ({@code 0.0} on initial frame or after reset)
     */
    public double advanceTimeline(final double timelineSeconds) {
        if (!Double.isFinite(timelineSeconds)) {
            return 0.0;
        }
        if (Double.isNaN(lastTimelineSeconds) || timelineSeconds < lastTimelineSeconds) {
            resetAll();
            lastTimelineSeconds = timelineSeconds;
            return 0.0;
        }
        final double dt = timelineSeconds - lastTimelineSeconds;
        lastTimelineSeconds = timelineSeconds;
        return dt;
    }
}
