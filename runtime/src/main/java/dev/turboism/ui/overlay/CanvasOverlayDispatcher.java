package dev.turboism.ui.overlay;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerDisposition;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Event-driven coordinator for priority-sorted canvas overlay scene composition and
 * pointer/cancel routing.
 *
 * <p>Rendering order is ascending by {@link CanvasOverlayEntry#priority()} (tie-broken by id)
 * so higher-priority overlays render on top. Pointer dispatch order is descending by priority
 * (reverse of render order) so the topmost overlay gets first chance to consume or yield.
 * All plugin callbacks are wrapped in fail-open exception containment.</p>
 */
public final class CanvasOverlayDispatcher {

    private static final String LOG_COMPONENT = "canvas-overlay";

    private static final Comparator<CanvasOverlayEntry> RENDER_ORDER =
            Comparator.comparingInt(CanvasOverlayEntry::priority).thenComparing(CanvasOverlayEntry::id);

    private final Object lock = new Object();
    private final Runnable pointerListenerChangedCallback = this::refreshPointerListenerState;
    private List<CanvasOverlayEntry> renderOrdered = List.of();
    private List<CanvasOverlayEntry> dispatchOrdered = List.of();
    private long[] cachedEntryRevisions = new long[0];
    private long sceneRevision = 1L;
    private long cachedMergedRevision = -1L;
    private CanvasOverlayScene cachedMergedScene = CanvasOverlayScene.EMPTY;
    private volatile String capturedOverlayId;
    private volatile boolean hasPointerListeners;

    /**
     * Replaces the active overlay list, sorting by priority and cancelling any active drag
     * whose owning overlay was removed.
     *
     * @param entries current active overlay entries
     */
    public void updateEntries(final List<CanvasOverlayEntry> entries) {
        Objects.requireNonNull(entries, "entries");
        final List<CanvasOverlayEntry> ascending = new ArrayList<>(entries);
        ascending.sort(RENDER_ORDER);
        final List<CanvasOverlayEntry> descending = new ArrayList<>(ascending.size());
        for (int i = ascending.size() - 1; i >= 0; i--) {
            descending.add(ascending.get(i));
        }

        CanvasOverlayEntry removedCaptured = null;
        synchronized (lock) {
            final List<CanvasOverlayEntry> previousEntries = this.renderOrdered;
            if (capturedOverlayId != null) {
                final boolean stillPresent = ascending.stream().anyMatch(entry -> capturedOverlayId.equals(entry.id()));
                if (!stillPresent) {
                    removedCaptured = findEntryLocked(capturedOverlayId);
                    capturedOverlayId = null;
                }
            }
            for (final CanvasOverlayEntry previous : previousEntries) {
                if (!ascending.contains(previous)) {
                    previous.unbindPointerListenerChangedCallback(pointerListenerChangedCallback);
                }
            }
            for (final CanvasOverlayEntry entry : ascending) {
                entry.bindPointerListenerChangedCallback(pointerListenerChangedCallback);
            }
            this.renderOrdered = List.copyOf(ascending);
            this.dispatchOrdered = List.copyOf(descending);
            this.hasPointerListeners = computeHasPointerListeners(this.dispatchOrdered);
            this.sceneRevision++;
            this.cachedMergedRevision = -1L;
            this.cachedEntryRevisions = new long[0];
        }
        if (removedCaptured != null) {
            invokeDragCancelSafely(removedCaptured);
        }
    }

    /**
     * Advances the event-driven scene revision and invalidates the cached merged scene.
     */
    public void markSceneDirty() {
        synchronized (lock) {
            this.sceneRevision++;
            this.cachedMergedRevision = -1L;
        }
    }

    /**
     * Returns the current monotonic event-driven scene revision, advancing automatically if any
     * attached entry updated or cleared its scene since the last check.
     *
     * @return current monotonic scene revision
     */
    public long sceneRevision() {
        synchronized (lock) {
            syncEntryRevisionsLocked();
            return sceneRevision;
        }
    }

    /**
     * Cancels any active drag owned by {@code overlayId}.
     *
     * @param overlayId overlay id whose drag should be cancelled if currently captured
     */
    public void cancelDragFor(final String overlayId) {
        final CanvasOverlayEntry captured;
        synchronized (lock) {
            if (overlayId == null || !overlayId.equals(capturedOverlayId)) {
                return;
            }
            captured = findEntryLocked(capturedOverlayId);
            capturedOverlayId = null;
        }
        if (captured != null) {
            invokeDragCancelSafely(captured);
        }
    }

    /**
     * Returns whether any active overlay entry currently has a registered pointer listener.
     *
     * <p>Maintained event-driven on overlay registration/removal and listener updates so hot-path
     * pointer callbacks can short-circuit lock-free without querying host handles.</p>
     *
     * @return {@code true} when at least one active overlay entry has a pointer listener
     */
    public boolean hasPointerListeners() {
        return hasPointerListeners;
    }

    /**
     * Returns whether an overlay currently holds an active pointer drag capture.
     *
     * @return {@code true} when an overlay currently holds drag capture
     */
    public boolean hasActiveDragCapture() {
        return capturedOverlayId != null;
    }

    /**
     * Returns the id of the overlay currently holding drag capture, or {@code null}.
     *
     * @return captured overlay identifier, or {@code null} when no drag is captured
     */
    public String capturedOverlayId() {
        return capturedOverlayId;
    }

    private void refreshPointerListenerState() {
        synchronized (lock) {
            this.hasPointerListeners = computeHasPointerListeners(this.dispatchOrdered);
        }
    }

    private static boolean computeHasPointerListeners(final List<CanvasOverlayEntry> entries) {
        for (final CanvasOverlayEntry entry : entries) {
            if (entry.pointerListener() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Merges all active overlay scenes in ascending priority order, converting circle layers
     * into closed polylines for uniform native line-entity rendering.
     *
     * <p>The merged scene is cached by event-driven scene revision so repeated calls while no
     * entry or scene has changed return in O(1) without allocating lists or re-tessellating
     * circles.</p>
     *
     * @return merged render scene containing only line and point layers
     */
    public CanvasOverlayScene mergedScene() {
        synchronized (lock) {
            syncEntryRevisionsLocked();
            if (cachedMergedRevision == sceneRevision) {
                return cachedMergedScene;
            }
            final CanvasOverlayScene merged = buildMergedScene(renderOrdered);
            cachedMergedScene = merged;
            cachedMergedRevision = sceneRevision;
            return merged;
        }
    }

    private void syncEntryRevisionsLocked() {
        final int count = renderOrdered.size();
        if (cachedEntryRevisions.length != count) {
            cachedEntryRevisions = new long[count];
            for (int i = 0; i < count; i++) {
                cachedEntryRevisions[i] = renderOrdered.get(i).sceneRevision();
            }
            if (cachedMergedRevision == sceneRevision) {
                sceneRevision++;
                cachedMergedRevision = -1L;
            }
            return;
        }
        boolean changed = false;
        for (int i = 0; i < count; i++) {
            final long rev = renderOrdered.get(i).sceneRevision();
            if (cachedEntryRevisions[i] != rev) {
                cachedEntryRevisions[i] = rev;
                changed = true;
            }
        }
        if (changed) {
            sceneRevision++;
            cachedMergedRevision = -1L;
        }
    }

    private static CanvasOverlayScene buildMergedScene(final List<CanvasOverlayEntry> snapshot) {
        if (snapshot.isEmpty()) {
            return CanvasOverlayScene.EMPTY;
        }
        final List<CanvasOverlayScene.LineLayer> lineLayers = new ArrayList<>();
        final List<CanvasOverlayScene.PointLayer> pointLayers = new ArrayList<>();
        for (final CanvasOverlayEntry entry : snapshot) {
            final CanvasOverlayScene scene = entry.scene();
            if (scene.isEmpty()) {
                continue;
            }
            lineLayers.addAll(scene.lineLayers());
            for (final CanvasOverlayScene.CircleLayer circle : scene.circleLayers()) {
                lineLayers.add(new CanvasOverlayScene.LineLayer(
                        List.of(circle.toClosedPolyline()), circle.color(), circle.width()));
            }
            pointLayers.addAll(scene.pointLayers());
        }
        if (lineLayers.isEmpty() && pointLayers.isEmpty()) {
            return CanvasOverlayScene.EMPTY;
        }
        return new CanvasOverlayScene(lineLayers, pointLayers, List.of());
    }

    /**
     * Dispatches a pointer press event.
     *
     * <p>A secondary-button press while a drag is captured cancels the active drag and is
     * consumed. Otherwise overlays are queried in descending priority order; the first overlay
     * returning {@link CanvasPointerDisposition#CONSUMED} captures the drag and suppresses
     * native tools, while {@code IGNORED} and {@code YIELDED} fall through to lower-priority
     * overlays and then to native tools.</p>
     *
     * @param event pointer press event in Cubism canvas coordinates
     * @return {@code true} when consumed by an overlay
     */
    public boolean dispatchPointerPress(final CanvasPointerEvent event) {
        Objects.requireNonNull(event, "event");
        if (event.button() == CanvasPointerButton.SECONDARY) {
            final CanvasOverlayEntry captured;
            synchronized (lock) {
                captured = capturedOverlayId != null ? findEntryLocked(capturedOverlayId) : null;
                capturedOverlayId = null;
            }
            if (captured != null) {
                invokeDragCancelSafely(captured);
                return true;
            }
        }

        final List<CanvasOverlayEntry> snapshot;
        synchronized (lock) {
            snapshot = dispatchOrdered;
        }
        for (final CanvasOverlayEntry entry : snapshot) {
            final CanvasPointerDisposition disposition = invokePressSafely(entry, event);
            if (disposition == CanvasPointerDisposition.CONSUMED) {
                synchronized (lock) {
                    capturedOverlayId = entry.id();
                }
                return true;
            }
        }
        return false;
    }

    /**
     * Dispatches a pointer move or drag event.
     *
     * <p>When an overlay holds drag capture, the event routes exclusively to that overlay and
     * returns {@code true} so native tools remain blocked until release or cancel.</p>
     *
     * @param event pointer move event in Cubism canvas coordinates
     * @return {@code true} when consumed by an overlay
     */
    public boolean dispatchPointerMove(final CanvasPointerEvent event) {
        Objects.requireNonNull(event, "event");
        final CanvasOverlayEntry captured;
        final List<CanvasOverlayEntry> snapshot;
        synchronized (lock) {
            if (capturedOverlayId != null) {
                captured = findEntryLocked(capturedOverlayId);
                if (captured == null) {
                    capturedOverlayId = null;
                }
            } else {
                captured = null;
            }
            snapshot = dispatchOrdered;
        }
        if (captured != null) {
            invokeMoveSafely(captured, event);
            return true;
        }
        for (final CanvasOverlayEntry entry : snapshot) {
            final CanvasPointerDisposition disposition = invokeMoveSafely(entry, event);
            if (disposition == CanvasPointerDisposition.CONSUMED) {
                return true;
            }
        }
        return false;
    }

    /**
     * Dispatches a pointer release event, releasing any active drag capture.
     *
     * @param event pointer release event in Cubism canvas coordinates
     * @return {@code true} when consumed by an overlay
     */
    public boolean dispatchPointerRelease(final CanvasPointerEvent event) {
        Objects.requireNonNull(event, "event");
        final CanvasOverlayEntry captured;
        final List<CanvasOverlayEntry> snapshot;
        synchronized (lock) {
            if (capturedOverlayId != null) {
                captured = findEntryLocked(capturedOverlayId);
                capturedOverlayId = null;
            } else {
                captured = null;
            }
            snapshot = dispatchOrdered;
        }
        if (captured != null) {
            invokeReleaseSafely(captured, event);
            return true;
        }
        for (final CanvasOverlayEntry entry : snapshot) {
            final CanvasPointerDisposition disposition = invokeReleaseSafely(entry, event);
            if (disposition == CanvasPointerDisposition.CONSUMED) {
                return true;
            }
        }
        return false;
    }

    /**
     * Cancels the currently captured overlay drag (e.g. on Escape key press).
     *
     * @return {@code true} when an active drag was cancelled and the key event should be consumed
     */
    public boolean dispatchCancel() {
        final CanvasOverlayEntry captured;
        synchronized (lock) {
            if (capturedOverlayId == null) {
                return false;
            }
            captured = findEntryLocked(capturedOverlayId);
            capturedOverlayId = null;
        }
        if (captured != null) {
            invokeDragCancelSafely(captured);
            return true;
        }
        return false;
    }

    private CanvasOverlayEntry findEntryLocked(final String id) {
        for (final CanvasOverlayEntry entry : dispatchOrdered) {
            if (id.equals(entry.id())) {
                return entry;
            }
        }
        return null;
    }

    private static CanvasPointerDisposition invokePressSafely(
            final CanvasOverlayEntry entry, final CanvasPointerEvent event) {
        final CanvasOverlayPointerListener listener = entry.pointerListener();
        if (listener == null) {
            return CanvasPointerDisposition.IGNORED;
        }
        try {
            final CanvasPointerDisposition result = listener.onPointerPress(event);
            return result != null ? result : CanvasPointerDisposition.IGNORED;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Overlay '" + entry.id() + "' onPointerPress failed safely: "
                            + failure.getClass().getSimpleName());
            return CanvasPointerDisposition.IGNORED;
        }
    }

    private static CanvasPointerDisposition invokeMoveSafely(
            final CanvasOverlayEntry entry, final CanvasPointerEvent event) {
        final CanvasOverlayPointerListener listener = entry.pointerListener();
        if (listener == null) {
            return CanvasPointerDisposition.IGNORED;
        }
        try {
            final CanvasPointerDisposition result = listener.onPointerMove(event);
            return result != null ? result : CanvasPointerDisposition.IGNORED;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Overlay '" + entry.id() + "' onPointerMove failed safely: "
                            + failure.getClass().getSimpleName());
            return CanvasPointerDisposition.IGNORED;
        }
    }

    private static CanvasPointerDisposition invokeReleaseSafely(
            final CanvasOverlayEntry entry, final CanvasPointerEvent event) {
        final CanvasOverlayPointerListener listener = entry.pointerListener();
        if (listener == null) {
            return CanvasPointerDisposition.IGNORED;
        }
        try {
            final CanvasPointerDisposition result = listener.onPointerRelease(event);
            return result != null ? result : CanvasPointerDisposition.IGNORED;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Overlay '" + entry.id() + "' onPointerRelease failed safely: "
                            + failure.getClass().getSimpleName());
            return CanvasPointerDisposition.IGNORED;
        }
    }

    private static void invokeDragCancelSafely(final CanvasOverlayEntry entry) {
        final CanvasOverlayPointerListener listener = entry.pointerListener();
        if (listener == null) {
            return;
        }
        try {
            listener.onDragCancel();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Overlay '" + entry.id() + "' onDragCancel failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }
}
