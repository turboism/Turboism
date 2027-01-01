package dev.turboism.plugin.skinningweighttools.domain;

import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.ui.CanvasOverlayCapabilityStatus;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiFunction;

/**
 * Event-driven coordinator managing the {@link CanvasOverlaySurface} handle used to highlight
 * unmatched target vertices during weight transfer dry-run previews.
 *
 * <p>Degrades gracefully when the host overlay bridge is unavailable or not render-ready, and
 * supports lock-free teardown by detaching the surface handle before closing it outside lifecycle
 * locks.</p>
 */
public final class SkinningCanvasOverlayCoordinator {

    /** Stable overlay contribution ID. */
    public static final String OVERLAY_ID = "dev.turboism.plugin.skinning-weight-tools.unmatched-preview";
    /** Modeling canvas overlay anchor. */
    public static final String OVERLAY_ANCHOR = "modeling-canvas";
    /** Overlay stacking priority. */
    public static final int OVERLAY_PRIORITY = 60;

    /** Result of attempting to publish a preview scene to the canvas overlay. */
    public enum PublishStatus {
        /** Unmatched vertex markers were published to a render-ready canvas overlay. */
        PUBLISHED,
        /** No unmatched vertices to plot; any prior overlay scene was cleared. */
        CLEARED,
        /** Canvas overlay rendering is unavailable; UI should display text-only diagnostics. */
        UNAVAILABLE
    }

    private record TargetGeometryKey(String modelId, String artMeshId, GeometrySpace space) {}

    private final Object lock = new Object();
    private final Map<TargetGeometryKey, List<Point2>> targetPositionCache = new HashMap<>();
    private CanvasOverlaySurface surface;

    /** Creates an unbound overlay coordinator. */
    public SkinningCanvasOverlayCoordinator() {}

    /**
     * Attaches a live {@link CanvasOverlaySurface} when {@code uiHost} reports canvas overlay
     * rendering readiness.
     *
     * @param uiHost optional host UI capability service
     * @param logger optional plugin logger
     * @return {@code true} if a render-ready overlay surface was attached
     */
    public boolean attach(final UiHostCapabilityService uiHost, final PluginLogger logger) {
        if (uiHost == null || !uiHost.isAvailable()) {
            return false;
        }
        try {
            final CanvasOverlayCapabilityStatus status = uiHost.canvasOverlayCapabilities();
            if (status == null || !status.renderReady()) {
                return false;
            }
            final OverlayContribution contribution =
                    new OverlayContribution(OVERLAY_ID, OVERLAY_ANCHOR, OVERLAY_PRIORITY);
            final CanvasOverlaySurface opened = uiHost.openCanvasOverlay(contribution);
            if (opened == null) {
                return false;
            }
            final CanvasOverlaySurface previous;
            synchronized (lock) {
                previous = this.surface;
                this.surface = opened;
            }
            closeQuietly(previous);
            return opened.isRenderReady();
        } catch (final RuntimeException ex) {
            if (logger != null) {
                logger.debug("Skinning canvas overlay unavailable: " + ex.getMessage());
            }
            return false;
        }
    }

    /**
     * Attaches an explicit {@link CanvasOverlaySurface} (primarily for lifecycle and UI testing).
     *
     * @param surface overlay surface to attach
     */
    public void attachSurfaceForTest(final CanvasOverlaySurface surface) {
        final CanvasOverlaySurface previous;
        synchronized (lock) {
            previous = this.surface;
            this.surface = surface;
        }
        if (previous != null && previous != surface) {
            closeQuietly(previous);
        }
    }

    /**
     * Returns whether an attached overlay surface is currently render-ready.
     *
     * @return {@code true} when a live render-ready surface is attached
     */
    public boolean isRenderReady() {
        final CanvasOverlaySurface current;
        synchronized (lock) {
            current = this.surface;
        }
        if (current == null) {
            return false;
        }
        try {
            return current.isRenderReady();
        } catch (final RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Publishes unmatched vertex highlights from {@code preview} onto the modeling canvas using
     * vertex coordinates embedded in {@code snapshot}.
     *
     * @param preview weight transfer preview
     * @param snapshot model snapshot providing vertex coordinates
     * @param logger optional plugin logger
     * @return publish status indicating whether canvas markers were rendered or degraded to text
     */
    public PublishStatus publishUnmatchedPreview(
            final WeightTransferPreview preview, final SkinningModelSnapshot snapshot, final PluginLogger logger) {
        return publishUnmatchedPreview(preview, snapshot, null, logger);
    }

    /**
     * Publishes unmatched vertex highlights from {@code preview} onto the modeling canvas, lazily
     * resolving single-target vertex coordinates via {@code targetPositionResolver} only when
     * unmatched vertices exist and a render-ready overlay surface is attached.
     *
     * <p>Resolved coordinates are cached per {@code (modelId, targetArtMeshId, geometrySpace)}
     * until {@link #invalidateGeometryCache()} or {@link #detachSurface()} is called.</p>
     *
     * @param preview weight transfer preview
     * @param snapshot model snapshot providing model ID and optional pre-populated coordinates
     * @param targetPositionResolver optional on-demand single-target coordinate resolver
     * @param logger optional plugin logger
     * @return publish status indicating whether canvas markers were rendered or degraded to text
     */
    public PublishStatus publishUnmatchedPreview(
            final WeightTransferPreview preview,
            final SkinningModelSnapshot snapshot,
            final BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver,
            final PluginLogger logger) {
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(snapshot, "snapshot");
        final CanvasOverlaySurface current;
        synchronized (lock) {
            current = this.surface;
        }
        if (preview.unmatchedVertexIndices().isEmpty()) {
            if (current != null) {
                try {
                    if (current.isRenderReady()) {
                        current.clearScene();
                    }
                } catch (final RuntimeException ex) {
                    if (logger != null) {
                        logger.warn("Failed to clear unmatched vertex overlay: " + ex.getMessage());
                    }
                }
            }
            return PublishStatus.CLEARED;
        }
        if (current == null) {
            return PublishStatus.UNAVAILABLE;
        }
        try {
            if (!current.isRenderReady()) {
                return PublishStatus.UNAVAILABLE;
            }
            final List<Point2> targetPositions = resolveTargetPositions(
                    snapshot, preview.targetArtMeshId(), preview.geometrySpace(), targetPositionResolver);
            final CanvasOverlayScene scene = UnmatchedVertexOverlayBuilder.build(preview, targetPositions);
            if (scene.isEmpty()) {
                current.clearScene();
                return PublishStatus.CLEARED;
            }
            current.setScene(scene);
            return PublishStatus.PUBLISHED;
        } catch (final RuntimeException ex) {
            if (logger != null) {
                logger.warn("Failed to publish unmatched vertex overlay: " + ex.getMessage());
            }
            return PublishStatus.UNAVAILABLE;
        }
    }

    /**
     * Clears all cached single-target vertex positions (invoked on model invalidation events,
     * snapshot rebind, or plugin disable).
     */
    public void invalidateGeometryCache() {
        synchronized (lock) {
            targetPositionCache.clear();
        }
    }

    /**
     * Clears any currently published overlay geometry without unregistering the surface.
     */
    public void clearPreview() {
        final CanvasOverlaySurface current;
        synchronized (lock) {
            current = this.surface;
        }
        if (current == null) {
            return;
        }
        try {
            current.clearScene();
        } catch (final RuntimeException ignored) {
            // Best-effort clear during preview reset or model invalidation.
        }
    }

    /**
     * Detaches the active {@link CanvasOverlaySurface} under lock so the caller can clear and
     * close it outside any plugin lifecycle lock.
     *
     * @return detached surface, or {@code null} if none was attached
     */
    public CanvasOverlaySurface detachSurface() {
        synchronized (lock) {
            targetPositionCache.clear();
            final CanvasOverlaySurface detached = this.surface;
            this.surface = null;
            return detached;
        }
    }

    private List<Point2> resolveTargetPositions(
            final SkinningModelSnapshot snapshot,
            final String targetArtMeshId,
            final GeometrySpace space,
            final BiFunction<String, GeometrySpace, List<Point2>> targetPositionResolver) {
        if (targetArtMeshId == null || targetArtMeshId.isBlank()) {
            return List.of();
        }
        final GeometrySpace effectiveSpace = space == null ? GeometrySpace.SOURCE : space;
        final List<Point2> fromSnapshot = snapshot.vertexPositions(targetArtMeshId, effectiveSpace);
        if (!fromSnapshot.isEmpty()) {
            return fromSnapshot;
        }
        final TargetGeometryKey key = new TargetGeometryKey(snapshot.modelId(), targetArtMeshId, effectiveSpace);
        synchronized (lock) {
            final List<Point2> cached = targetPositionCache.get(key);
            if (cached != null) {
                return cached;
            }
        }
        if (targetPositionResolver == null) {
            return List.of();
        }
        final List<Point2> resolved = targetPositionResolver.apply(targetArtMeshId, effectiveSpace);
        if (resolved == null || resolved.isEmpty()) {
            return List.of();
        }
        final List<Point2> immutable = List.copyOf(resolved);
        synchronized (lock) {
            targetPositionCache.put(key, immutable);
        }
        return immutable;
    }

    /**
     * Clears and closes a previously detached {@link CanvasOverlaySurface} safely.
     *
     * @param detached surface returned by {@link #detachSurface()}, may be {@code null}
     */
    public static void closeDetached(final CanvasOverlaySurface detached) {
        if (detached == null) {
            return;
        }
        try {
            detached.clearScene();
        } catch (final RuntimeException ignored) {
            // Best-effort clear prior to unregistering.
        }
        closeQuietly(detached);
    }

    private static void closeQuietly(final CanvasOverlaySurface target) {
        if (target == null) {
            return;
        }
        try {
            target.close();
        } catch (final RuntimeException ignored) {
            // Best-effort teardown during disable/shutdown.
        }
    }
}
