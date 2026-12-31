package dev.turboism.adapter.host.connect;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.tempsnapshot.ModelingTempSnapshotService;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotOperationResult;
import dev.turboism.sdk.cubism.tempsnapshot.TempSnapshotState;
import java.util.Objects;

/** Stable fail-closed modeling temporary snapshot service rebound with the active verified host session. */
public final class DynamicModelingTempSnapshotService
        implements ModelingTempSnapshotService, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private ModelingTempSnapshotService current = ModelingTempSnapshotService.unavailable();

    /** Creates an initially unavailable dynamic modeling temporary snapshot service. */
    public DynamicModelingTempSnapshotService() {}

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(active());
    }

    /**
     * Rebinds this proxy to the verified host-backed modeling temporary snapshot service.
     *
     * @param service the active host-backed service
     */
    public void connect(final ModelingTempSnapshotService service) {
        Objects.requireNonNull(service, "service");
        final ModelingTempSnapshotService previous;
        synchronized (this) {
            previous = current;
            current = service;
        }
        if (previous != service) {
            closeQuietly(previous);
        }
    }

    /** Deactivates this proxy, reverting to {@link ModelingTempSnapshotService#unavailable()}. */
    public void deactivate() {
        final ModelingTempSnapshotService previous;
        synchronized (this) {
            previous = current;
            current = ModelingTempSnapshotService.unavailable();
        }
        closeQuietly(previous);
    }

    private static void closeQuietly(final ModelingTempSnapshotService service) {
        if (service instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (final Exception ignored) {
                // Best-effort cleanup of prebound host handles on rebind/disconnect.
            }
        }
    }

    private synchronized ModelingTempSnapshotService active() {
        return current;
    }

    @Override
    public boolean isAvailable() {
        return active().isAvailable();
    }

    @Override
    public TempSnapshotState state() {
        return active().state();
    }

    @Override
    public TempSnapshotOperationResult save(final int slotIndex) {
        return active().save(slotIndex);
    }

    @Override
    public TempSnapshotOperationResult show(final int slotIndex) {
        return active().show(slotIndex);
    }

    @Override
    public TempSnapshotOperationResult toggle(final int slotIndex) {
        return active().toggle(slotIndex);
    }

    @Override
    public TempSnapshotOperationResult hide() {
        return active().hide();
    }
}
