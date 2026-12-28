package dev.turboism.adapter.cubism.mesh;

import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry.Line;
import dev.turboism.adapter.cubism.mesh.MeshMirrorGeometry.Point;

/** Runtime-owned generation state used by the verified mesh-mirror hook path. */
public final class RuntimeMeshMirrorAxisService {

    private static final float FULL_TURN = 360.0f;
    private static final float HALF_TURN = FULL_TURN / 2.0f;

    private volatile float angleDegrees;
    private volatile boolean locked;
    private volatile AxisState axisState;
    private volatile long generation;
    private MeshMirrorGeometry.Line cachedLine;
    private long cachedGeneration = -1;
    private float handleOffset;
    private Point selectionCenter;
    private float nativePosition;

    /**
     * Returns the axis angle in degrees, normalized to one half-open turn.
     *
     * @return the current angle degrees
     */
    public float currentAngleDegrees() {
        return angleDegrees;
    }

    /**
     * Reports whether canvas axis handles are locked against dragging and auto-recentering.
     *
     * @return {@code true} if is locked
     */
    public boolean isLocked() {
        return locked;
    }

    /**
     * Locks or unlocks canvas axis handle dragging and selection auto-recentering.
     *
     * @param locked whether locked is enabled
     */
    public synchronized void setLocked(final boolean locked) {
        this.locked = locked;
    }

    /**
     * Stores a finite axis angle normalized to one half-open turn and advances the generation.
     *
     * @param angleDegrees the requested angle in degrees, never {@code NaN} or infinite
     */
    public synchronized void setCurrentAngleDegrees(final float angleDegrees) {
        if (!Float.isFinite(angleDegrees)) {
            throw new IllegalArgumentException("angleDegrees must be finite");
        }
        float normalized = angleDegrees % FULL_TURN;
        if (normalized <= -HALF_TURN) normalized += FULL_TURN;
        if (normalized > HALF_TURN) normalized -= FULL_TURN;
        final float value = normalized == -0.0f ? 0.0f : normalized;
        if (Float.compare(this.angleDegrees, value) != 0) {
            this.angleDegrees = value;
            generation++;
        }
    }

    synchronized void observeAxis(
            final float axisValue, final boolean vertical, final float pivotX, final float pivotY) {
        if (!Float.isFinite(axisValue) || !Float.isFinite(pivotX) || !Float.isFinite(pivotY)) return;
        selectionCenter = null;
        nativePosition = axisValue;
        updateAxis(axisValue, vertical, pivotX, pivotY);
    }

    // Selection center reference identity detects when a new selection snapshot arrives.
    @SuppressWarnings("ReferenceEquality")
    synchronized boolean observeSelectionAxis(final float axisValue, final boolean vertical, final Point center) {
        final boolean recenter =
                axisState == null || axisState.vertical() != vertical || (!locked && selectionCenter != center);
        final float position = recenter
                ? vertical ? center.x() : center.y()
                : axisValue == nativePosition ? axisState.axisValue() : axisValue;
        if (recenter) handleOffset = 0.0f;
        selectionCenter = center;
        nativePosition = axisValue;
        updateAxis(position, vertical, center.x(), center.y());
        return recenter && position != axisValue;
    }

    // Selection center reference identity ensures the native center matches the active snapshot.
    @SuppressWarnings("ReferenceEquality")
    synchronized boolean needsNativeCenter(final Point center, final float observedPosition, final float position) {
        return selectionCenter == center && nativePosition == observedPosition && axisState.axisValue() == position;
    }

    synchronized void acceptNativeCenter(
            final Point center, final float observedPosition, final float position, final float actual) {
        if (needsNativeCenter(center, observedPosition, position)) nativePosition = actual;
    }

    private void updateAxis(final float axisValue, final boolean vertical, final float pivotX, final float pivotY) {
        final AxisState next = new AxisState(axisValue, vertical, pivotX, pivotY);
        if (!next.equals(axisState)) {
            if (axisState != null && axisState.vertical() != vertical) handleOffset = 0.0f;
            axisState = next;
            generation++;
        }
    }

    synchronized void observePivot(final float pivotX, final float pivotY) {
        if (!Float.isFinite(pivotX) || !Float.isFinite(pivotY)) return;
        final AxisState current = axisState;
        final AxisState next = current == null
                ? new AxisState(0.0f, true, pivotX, pivotY)
                : new AxisState(current.axisValue(), current.vertical(), pivotX, pivotY);
        if (!next.equals(current)) {
            axisState = next;
            generation++;
        }
    }

    synchronized void clearPivot() {
        handleOffset = 0.0f;
        selectionCenter = null;
        if (axisState != null) {
            axisState = null;
            generation++;
        }
    }

    synchronized MeshMirrorGeometry.Line resolveLine() {
        return angleDegrees != 0.0f || (selectionCenter != null && axisState.axisValue() != nativePosition)
                ? guideLine()
                : null;
    }

    synchronized Line guideLine() {
        if (axisState == null) return null;
        if (generation != cachedGeneration) {
            cachedLine = MeshMirrorGeometry.rotatedAxis(
                    axisState.axisValue(), axisState.pivotX(), axisState.pivotY(), axisState.vertical(), angleDegrees);
            cachedGeneration = generation;
        }
        return cachedLine;
    }

    synchronized Point handleCenter(final Line line) {
        final Point anchor = line.anchor();
        final Point direction = line.direction();
        return new Point(anchor.x() + direction.x() * handleOffset, anchor.y() + direction.y() * handleOffset);
    }

    /** Expresses a canvas handle position in the host's scalar position control. */
    synchronized Placement placement(final Point center, final float angle) {
        final AxisState state = axisState;
        if (state == null) return null;
        final float originValue = state.vertical() ? state.pivotX() : state.pivotY();
        final Line origin =
                MeshMirrorGeometry.rotatedAxis(originValue, state.pivotX(), state.pivotY(), state.vertical(), angle);
        final Point direction = origin.direction();
        final float dx = center.x() - origin.anchor().x();
        final float dy = center.y() - origin.anchor().y();
        final float normalOffset =
                state.vertical() ? dx * direction.y() - dy * direction.x() : dy * direction.x() - dx * direction.y();
        return new Placement(originValue + normalOffset, dx * direction.x() + dy * direction.y());
    }

    synchronized void applyPlacement(final Placement placement, final float actualPosition, final float angle) {
        if (axisState == null) return;
        handleOffset = placement.handleOffset();
        nativePosition = actualPosition;
        setCurrentAngleDegrees(angle);
        updateAxis(placement.position(), axisState.vertical(), axisState.pivotX(), axisState.pivotY());
    }

    synchronized long generation() {
        return generation;
    }

    /**
     * Returns the mirror axis to its neutral state: zero angle and no observed axis or pivot.
     *
     * <p>Bumps the generation counter, so any cached line is recomputed rather than reused. With a
     * zero angle the hook path falls back to the host's own unrotated behaviour until an angle is set
     * again. Called when the host swaps mesh-edit sessions.
     */
    public synchronized void resetSession() {
        angleDegrees = 0.0f;
        locked = false;
        axisState = null;
        selectionCenter = null;
        handleOffset = 0.0f;
        generation++;
    }

    private record AxisState(float axisValue, boolean vertical, float pivotX, float pivotY) {}

    record Placement(float position, float handleOffset) {}
}
