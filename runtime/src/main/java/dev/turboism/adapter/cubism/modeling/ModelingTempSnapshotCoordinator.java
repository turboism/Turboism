package dev.turboism.adapter.cubism.modeling;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationResult;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotOperationStatus;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotState;
import java.util.Objects;

/**
 * Session-scoped coordinator owning the verified {@link EditorModelingTempSnapshotAccess} instance.
 */
public final class ModelingTempSnapshotCoordinator implements ModelingTempSnapshotService, AutoCloseable {

    private final Object lock = new Object();
    private volatile EditorModelingTempSnapshotAccess activeAccess;
    private volatile boolean closed;

    /**
     * Binds a verified {@code modeling-temp-snapshot} slice resolver to this coordinator.
     *
     * @param tempSnapshotResolver verified modeling-temp-snapshot resolver
     */
    public void connect(final VerifiedMemberResolver tempSnapshotResolver) {
        Objects.requireNonNull(tempSnapshotResolver, "tempSnapshotResolver");
        final EditorModelingTempSnapshotAccess previous;
        synchronized (lock) {
            if (closed) {
                throw new IllegalStateException("ModelingTempSnapshotCoordinator is closed.");
            }
            previous = this.activeAccess;
            this.activeAccess = new EditorModelingTempSnapshotAccess(tempSnapshotResolver);
        }
        if (previous != null) {
            previous.close();
        }
    }

    /** Disconnects and closes any currently bound {@link EditorModelingTempSnapshotAccess}. */
    public void disconnect() {
        final EditorModelingTempSnapshotAccess previous;
        synchronized (lock) {
            previous = this.activeAccess;
            this.activeAccess = null;
        }
        if (previous != null) {
            previous.close();
        }
    }

    @Override
    public boolean isAvailable() {
        final EditorModelingTempSnapshotAccess access = this.activeAccess;
        return !closed && access != null && access.isAvailable();
    }

    @Override
    public ModelingTempSnapshotState state() {
        requireOpen();
        final EditorModelingTempSnapshotAccess access = this.activeAccess;
        if (access == null) {
            return ModelingTempSnapshotState.empty(false);
        }
        return access.state();
    }

    @Override
    public ModelingTempSnapshotOperationResult save(final int slotIndex) {
        requireOpen();
        if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
            return invalidSlotResult(slotIndex);
        }
        final EditorModelingTempSnapshotAccess access = this.activeAccess;
        if (access == null) {
            return unavailableResult(slotIndex);
        }
        return access.save(slotIndex);
    }

    @Override
    public ModelingTempSnapshotOperationResult show(final int slotIndex) {
        requireOpen();
        if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
            return invalidSlotResult(slotIndex);
        }
        final EditorModelingTempSnapshotAccess access = this.activeAccess;
        if (access == null) {
            return unavailableResult(slotIndex);
        }
        return access.show(slotIndex);
    }

    @Override
    public ModelingTempSnapshotOperationResult hide(final int slotIndex) {
        requireOpen();
        if (slotIndex < 0 || slotIndex >= SLOT_COUNT) {
            return invalidSlotResult(slotIndex);
        }
        final EditorModelingTempSnapshotAccess access = this.activeAccess;
        if (access == null) {
            return unavailableResult(slotIndex);
        }
        return access.hide(slotIndex);
    }

    @Override
    public void close() {
        closed = true;
        disconnect();
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("ModelingTempSnapshotCoordinator is closed.");
        }
    }

    private static ModelingTempSnapshotOperationResult invalidSlotResult(final int slotIndex) {
        return new ModelingTempSnapshotOperationResult(
                ModelingTempSnapshotOperationStatus.INVALID_SLOT,
                slotIndex,
                ModelingTempSnapshotState.empty(false),
                "Temporary snapshot slot index must be between 0 and " + (SLOT_COUNT - 1) + " (got " + slotIndex
                        + ").");
    }

    private static ModelingTempSnapshotOperationResult unavailableResult(final int slotIndex) {
        return new ModelingTempSnapshotOperationResult(
                ModelingTempSnapshotOperationStatus.UNAVAILABLE,
                slotIndex,
                ModelingTempSnapshotState.empty(false),
                "Modeling temporary snapshot access is unavailable in the current host session.");
    }
}
