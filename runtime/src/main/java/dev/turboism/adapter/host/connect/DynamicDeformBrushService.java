package dev.turboism.adapter.host.connect;

import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import java.util.Map;
import java.util.Objects;

/** Stable fail-closed deform-brush service rebound with the active verified host session. */
public final class DynamicDeformBrushService implements DeformBrushService {

    private DeformBrushService current = DeformBrushService.unavailable();

    /** Creates an initially unavailable dynamic deform-brush service. */
    public DynamicDeformBrushService() {}

    /**
     * Rebinds this proxy to the verified host-backed deform-brush service.
     *
     * @param service the active host-backed service
     */
    public synchronized void connect(final DeformBrushService service) {
        current = Objects.requireNonNull(service, "service");
    }

    /** Deactivates this proxy, reverting to {@link DeformBrushService#unavailable()}. */
    public synchronized void deactivate() {
        current = DeformBrushService.unavailable();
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
