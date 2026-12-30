package dev.turboism.adapter.host.connect;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import java.util.Map;
import java.util.Objects;

/** Stable fail-closed deform-brush service rebound with the active verified host session. */
public final class DynamicDeformBrushService
        implements DeformBrushService, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    private DeformBrushService current = DeformBrushService.unavailable();

    /** Creates an initially unavailable dynamic deform-brush service. */
    public DynamicDeformBrushService() {}

    @Override
    public boolean isVetoGuarded() {
        return DeferredSemanticLifecycleScope.isVetoGuarded(active());
    }

    /**
     * Rebinds this proxy to the verified host-backed deform-brush service.
     *
     * @param service the active host-backed service
     */
    public void connect(final DeformBrushService service) {
        Objects.requireNonNull(service, "service");
        final DeformBrushService previous;
        synchronized (this) {
            previous = current;
            current = service;
        }
        if (previous != service) {
            closeQuietly(previous);
        }
    }

    /** Deactivates this proxy, reverting to {@link DeformBrushService#unavailable()}. */
    public void deactivate() {
        final DeformBrushService previous;
        synchronized (this) {
            previous = current;
            current = DeformBrushService.unavailable();
        }
        closeQuietly(previous);
    }

    private static void closeQuietly(final DeformBrushService service) {
        if (service instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (final Exception ignored) {
                // Best-effort cleanup of prebound host handles on rebind/disconnect.
            }
        }
    }

    private synchronized DeformBrushService active() {
        return current;
    }

    @Override
    public boolean isAvailable() {
        return active().isAvailable();
    }

    @Override
    public DeformBrushCapabilities capabilities() {
        return active().capabilities();
    }

    @Override
    public DeformBrushSettingsSnapshot read(final DeformBrushKind kind) {
        return active().read(kind);
    }

    @Override
    public Map<DeformBrushKind, DeformBrushSettingsSnapshot> readAll() {
        return active().readAll();
    }

    @Override
    public DeformBrushSettingsSnapshot update(final DeformBrushKind kind, final DeformBrushSettingsUpdate update) {
        return active().update(kind, update);
    }

    @Override
    public DeformBrushSettingsSnapshot setShape(final DeformBrushKind kind, final DeformBrushShape shape) {
        return active().setShape(kind, shape);
    }

    @Override
    public DeformBrushSettingsSnapshot setRotationDegrees(final DeformBrushKind kind, final float rotationDegrees) {
        return active().setRotationDegrees(kind, rotationDegrees);
    }
}
