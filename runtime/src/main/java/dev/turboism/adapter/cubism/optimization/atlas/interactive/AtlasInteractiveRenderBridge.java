package dev.turboism.adapter.cubism.optimization.atlas.interactive;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.HierarchyEvent;
import java.awt.event.HierarchyListener;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JViewport;

/**
 * Coordinates interactive Texture Atlas Editor canvas rendering, drag UI coalescing, and camera
 * zoom/pan elisions across reviewed Cubism releases.
 *
 * <p>Woven host classes consult only JDK functional interfaces published in
 * {@link System#getProperties()} slots so host bytecode carries zero direct Turboism references
 * and restores cleanly when closed.</p>
 */
public final class AtlasInteractiveRenderBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = AtlasInteractiveRenderTarget.ENABLE_PROPERTY;

    /** Slot property for overlay shape rendering ({@code Predicate<Object[]>}). */
    public static final String OVERLAY_RENDER_PROPERTY = "turboism.atlas-interactive.overlay-render";

    /** Slot property for host-driven overlay geometry dirty notifications ({@code Predicate<Object>}). */
    public static final String GEOMETRY_DIRTY_PROPERTY = "turboism.atlas-interactive.geometry-dirty";

    /** Slot property for eliding redundant 500 ms trailing canvas repaints ({@code Predicate<Object>}). */
    public static final String ELIDE_TRAILING_REPAINT_PROPERTY = "turboism.atlas-interactive.elide-trailing-repaint";

    /** Slot property for viewport-clipping background atlas draws ({@code BiPredicate<Object, Object>}). */
    public static final String CLIP_BG_PROPERTY = "turboism.atlas-interactive.clip-bg";

    /** Slot property for entering drag-sync coalescing ({@code Predicate<Object>}). */
    public static final String ENTER_DRAG_SYNC_PROPERTY = "turboism.atlas-interactive.enter-drag-sync";

    /** Slot property for exiting drag-sync coalescing ({@code Predicate<Object>}). */
    public static final String EXIT_DRAG_SYNC_PROPERTY = "turboism.atlas-interactive.exit-drag-sync";

    /** Slot property querying whether active drag suppresses transform round-trips ({@code Predicate<Object>}). */
    public static final String SKIP_DRAG_TRANSFORM_PROPERTY = "turboism.atlas-interactive.skip-drag-transform";

    /** Slot property querying whether active drag suppresses deferred icon refreshes ({@code Predicate<Object>}). */
    public static final String SKIP_DRAG_ICON_PROPERTY = "turboism.atlas-interactive.skip-drag-icon";

    /** Slot property querying whether active drag skips full table rebuilds ({@code Predicate<Object>}). */
    public static final String SKIP_DRAG_TABLE_PROPERTY = "turboism.atlas-interactive.skip-drag-table";

    /** Slot property throttling/deduplicating inspector text updates ({@code BiPredicate<Object, Object>}). */
    public static final String APPLY_TEXT_PROPERTY = "turboism.atlas-interactive.apply-text";

    /** Slot property gating wheel zoom Robot warps ({@code Predicate<Object[]>}). */
    public static final String WHEEL_ZERO_ROBOT_PROPERTY = "turboism.atlas-interactive.wheel-zero-robot";

    /** Slot property deferring zoom updates on non-showing linked tabs ({@code Predicate<Object[]>}). */
    public static final String DEFER_LINKED_ZOOM_PROPERTY = "turboism.atlas-interactive.defer-linked-zoom";

    /** Slot property targeting viewport canvas repaints during scroll pan ({@code Predicate<Object>}). */
    public static final String REPAINT_VIEWPORT_ONLY_PROPERTY = "turboism.atlas-interactive.repaint-viewport-only";

    /** Slot property deferring pan updates on non-showing linked tabs ({@code Predicate<Object[]>}). */
    public static final String DEFER_LINKED_PAN_PROPERTY = "turboism.atlas-interactive.defer-linked-pan";

    /** Slot property exposing diagnostic counters ({@code Supplier<Map<String, Long>>}). */
    public static final String STATS_PROPERTY = "turboism.atlas-interactive.stats";

    private static final int OVERLAY_ARG_COUNT = 4;
    private static final int WHEEL_ARG_COUNT = 4;
    private static final int LINKED_ZOOM_ARG_COUNT = 3;
    private static final int LINKED_PAN_ARG_COUNT = 2;

    private static final long DRAG_TEXT_MIN_INTERVAL_NANOS = 50_000_000L;
    private static final double ZOOM_HALF_DIVISOR = 2.0d;
    private static final double MIN_ZOOM_SCALE = 1.0e-6d;
    private static final int AXIS_ALIGNED_TRANSFORM_MASK = AffineTransform.TYPE_GENERAL_TRANSFORM
            | AffineTransform.TYPE_GENERAL_ROTATION
            | AffineTransform.TYPE_QUADRANT_ROTATION;

    private static final String INSTALLED_TWICE_MESSAGE = "atlas interactive render bridge already installed";
    private static final String SLOTS_OCCUPIED_MESSAGE = "atlas interactive render bridge slots occupied";

    private static final AtomicReference<AtlasInteractiveRenderBridge> ACTIVE_BRIDGE = new AtomicReference<>();

    private final AtlasInteractiveRenderHostAccess host;
    private final AtlasInteractiveRenderSpriteCache spriteCache = new AtlasInteractiveRenderSpriteCache();
    private final AtomicBoolean active = new AtomicBoolean();
    private final Object cameraLock = new Object();
    private final ThreadLocal<Deque<DragFrame>> dragStack = ThreadLocal.withInitial(ArrayDeque::new);
    private final ThreadLocal<PaintPassEnableCache> paintPassEnable =
            ThreadLocal.withInitial(PaintPassEnableCache::new);
    private final Map<Object, PendingCameraSync> pendingCameras = new WeakHashMap<>();

    private final Predicate<Object[]> overlayRenderCallback = this::renderOverlay;
    private final Predicate<Object> geometryDirtyCallback = this::markGeometryDirty;
    private final Predicate<Object> elideTrailingRepaintCallback = this::shouldElideTrailingRepaint;
    private final BiPredicate<Object, Object> clipBackgroundCallback = this::clipBackgroundDraw;
    private final Predicate<Object> enterDragSyncCallback = this::enterDragSync;
    private final Predicate<Object> exitDragSyncCallback = this::exitDragSync;
    private final Predicate<Object> skipDragTransformCallback = this::shouldSkipDragTransform;
    private final Predicate<Object> skipDragIconCallback = this::shouldSkipDragIcon;
    private final Predicate<Object> skipDragTableCallback = this::shouldSkipDragTable;
    private final BiPredicate<Object, Object> applyTextElideCallback = this::shouldElideTextUpdate;
    private final Predicate<Object[]> wheelRobotElideCallback = this::shouldElideWheelRobot;
    private final Predicate<Object[]> deferLinkedZoomCallback = this::shouldDeferLinkedZoom;
    private final Predicate<Object> repaintViewportOnlyCallback = this::repaintViewportOnly;
    private final Predicate<Object[]> deferLinkedPanCallback = this::shouldDeferLinkedPan;
    private final Supplier<Map<String, Long>> statsSupplier = this::snapshot;

    private final AtlasInteractiveRenderSpriteCache.RenderMetrics spriteMetrics =
            new AtlasInteractiveRenderSpriteCache.RenderMetrics();

    private Properties installedProperties;
    private volatile long lastDragTextUpdateNanos;

    private final LongAdder overlayCalls = new LongAdder();
    private final LongAdder overlayFallbacks = new LongAdder();
    private final LongAdder trailingRepaintsElided = new LongAdder();
    private final LongAdder backgroundDrawsClipped = new LongAdder();
    private final LongAdder backgroundDrawsSkipped = new LongAdder();
    private final LongAdder dragTableSyncsSkipped = new LongAdder();
    private final LongAdder dragTransformsSkipped = new LongAdder();
    private final LongAdder dragIconsSkipped = new LongAdder();
    private final LongAdder dragTextUpdatesElided = new LongAdder();
    private final LongAdder robotWarpsElided = new LongAdder();
    private final LongAdder linkedZoomsDeferred = new LongAdder();
    private final LongAdder linkedPansDeferred = new LongAdder();
    private final LongAdder linkedFlushes = new LongAdder();
    private final LongAdder viewportRepaintsTargeted = new LongAdder();
    private final LongAdder failures = new LongAdder();

    /**
     * Resolves required host handles for the admitted Cubism build.
     *
     * @param loader admitted host class loader
     * @param target reviewed build contract
     * @throws ReflectiveOperationException when any host member is absent
     */
    public AtlasInteractiveRenderBridge(final ClassLoader loader, final AtlasInteractiveRenderTarget target)
            throws ReflectiveOperationException {
        this.host = new AtlasInteractiveRenderHostAccess(
                Objects.requireNonNull(loader, "loader"), Objects.requireNonNull(target, "target"));
    }

    /** Publishes all slot callbacks into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(INSTALLED_TWICE_MESSAGE);
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        if (anySlotOccupied(properties)) {
            throw new IllegalStateException(SLOTS_OCCUPIED_MESSAGE);
        }
        HostSlotRegistry.put(properties, OVERLAY_RENDER_PROPERTY, overlayRenderCallback);
        HostSlotRegistry.put(properties, GEOMETRY_DIRTY_PROPERTY, geometryDirtyCallback);
        HostSlotRegistry.put(properties, ELIDE_TRAILING_REPAINT_PROPERTY, elideTrailingRepaintCallback);
        HostSlotRegistry.put(properties, CLIP_BG_PROPERTY, clipBackgroundCallback);
        HostSlotRegistry.put(properties, ENTER_DRAG_SYNC_PROPERTY, enterDragSyncCallback);
        HostSlotRegistry.put(properties, EXIT_DRAG_SYNC_PROPERTY, exitDragSyncCallback);
        HostSlotRegistry.put(properties, SKIP_DRAG_TRANSFORM_PROPERTY, skipDragTransformCallback);
        HostSlotRegistry.put(properties, SKIP_DRAG_ICON_PROPERTY, skipDragIconCallback);
        HostSlotRegistry.put(properties, SKIP_DRAG_TABLE_PROPERTY, skipDragTableCallback);
        HostSlotRegistry.put(properties, APPLY_TEXT_PROPERTY, applyTextElideCallback);
        HostSlotRegistry.put(properties, WHEEL_ZERO_ROBOT_PROPERTY, wheelRobotElideCallback);
        HostSlotRegistry.put(properties, DEFER_LINKED_ZOOM_PROPERTY, deferLinkedZoomCallback);
        HostSlotRegistry.put(properties, REPAINT_VIEWPORT_ONLY_PROPERTY, repaintViewportOnlyCallback);
        HostSlotRegistry.put(properties, DEFER_LINKED_PAN_PROPERTY, deferLinkedPanCallback);
        HostSlotRegistry.put(properties, STATS_PROPERTY, statsSupplier);
        installedProperties = properties;
        active.set(true);
        ACTIVE_BRIDGE.set(this);
    }

    @Override
    public synchronized void close() {
        active.set(false);
        ACTIVE_BRIDGE.compareAndSet(this, null);
        if (installedProperties != null) {
            removeIfSame(installedProperties, OVERLAY_RENDER_PROPERTY, overlayRenderCallback);
            removeIfSame(installedProperties, GEOMETRY_DIRTY_PROPERTY, geometryDirtyCallback);
            removeIfSame(installedProperties, ELIDE_TRAILING_REPAINT_PROPERTY, elideTrailingRepaintCallback);
            removeIfSame(installedProperties, CLIP_BG_PROPERTY, clipBackgroundCallback);
            removeIfSame(installedProperties, ENTER_DRAG_SYNC_PROPERTY, enterDragSyncCallback);
            removeIfSame(installedProperties, EXIT_DRAG_SYNC_PROPERTY, exitDragSyncCallback);
            removeIfSame(installedProperties, SKIP_DRAG_TRANSFORM_PROPERTY, skipDragTransformCallback);
            removeIfSame(installedProperties, SKIP_DRAG_ICON_PROPERTY, skipDragIconCallback);
            removeIfSame(installedProperties, SKIP_DRAG_TABLE_PROPERTY, skipDragTableCallback);
            removeIfSame(installedProperties, APPLY_TEXT_PROPERTY, applyTextElideCallback);
            removeIfSame(installedProperties, WHEEL_ZERO_ROBOT_PROPERTY, wheelRobotElideCallback);
            removeIfSame(installedProperties, DEFER_LINKED_ZOOM_PROPERTY, deferLinkedZoomCallback);
            removeIfSame(installedProperties, REPAINT_VIEWPORT_ONLY_PROPERTY, repaintViewportOnlyCallback);
            removeIfSame(installedProperties, DEFER_LINKED_PAN_PROPERTY, deferLinkedPanCallback);
            removeIfSame(installedProperties, STATS_PROPERTY, statsSupplier);
            installedProperties = null;
        }
        synchronized (cameraLock) {
            for (final PendingCameraSync pending : pendingCameras.values()) {
                if (pending != null) {
                    final JScrollPane pane = pending.scrollPaneRef.get();
                    final HierarchyListener listener = pending.listener;
                    pending.listener = null;
                    pending.scrollPaneRef = new WeakReference<>(null);
                    if (pane != null && listener != null) {
                        pane.removeHierarchyListener(listener);
                    }
                }
            }
            pendingCameras.clear();
        }
        spriteCache.clear();
        dragStack.remove();
        paintPassEnable.remove();
    }

    /**
     * Releases cached compiled overlays and pre-rasterized sprites on the active bridge.
     *
     * <p>Called when a model document closes so strong {@code SpriteKey} entries do not retain
     * closed {@code CompiledOverlay} geometry graphs in heap. Any remaining open model rebuilds
     * its sprites cleanly on the next render pass.</p>
     */
    public static void releaseRetainedState() {
        final AtlasInteractiveRenderBridge bridge = ACTIVE_BRIDGE.get();
        if (bridge != null) {
            bridge.spriteCache.clear();
        }
    }

    /** Returns the bridge's interactive sprite cache for package-private verification. */
    AtlasInteractiveRenderSpriteCache spriteCache() {
        return spriteCache;
    }

    /**
     * Returns an immutable snapshot of bridge telemetry counters.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        final Map<String, Long> map = new LinkedHashMap<>();
        map.put("overlayCalls", overlayCalls.sum());
        map.put("overlaySpriteHits", spriteMetrics.spriteHits);
        map.put("overlaySpriteBuilds", spriteMetrics.spriteBuilds);
        map.put("overlayDirectDrawn", spriteMetrics.directDrawn);
        map.put("overlayFrustumCulled", spriteMetrics.frustumCulled);
        map.put("overlayFingerprintSkips", spriteMetrics.fingerprintSkips);
        map.put("overlayDirtyRevalidations", spriteMetrics.dirtyRevalidations);
        map.put("overlayFallbacks", overlayFallbacks.sum());
        map.put("trailingRepaintsElided", trailingRepaintsElided.sum());
        map.put("backgroundDrawsClipped", backgroundDrawsClipped.sum());
        map.put("backgroundDrawsSkipped", backgroundDrawsSkipped.sum());
        map.put("dragTableSyncsSkipped", dragTableSyncsSkipped.sum());
        map.put("dragTransformsSkipped", dragTransformsSkipped.sum());
        map.put("dragIconsSkipped", dragIconsSkipped.sum());
        map.put("dragTextUpdatesElided", dragTextUpdatesElided.sum());
        map.put("robotWarpsElided", robotWarpsElided.sum());
        map.put("linkedZoomsDeferred", linkedZoomsDeferred.sum());
        map.put("linkedPansDeferred", linkedPansDeferred.sum());
        map.put("linkedFlushes", linkedFlushes.sum());
        map.put("viewportRepaintsTargeted", viewportRepaintsTargeted.sum());
        map.put("failures", failures.sum());
        return Collections.unmodifiableMap(map);
    }

    private boolean isEnabled() {
        if (!active.get()) {
            return false;
        }
        final DragFrame frame = dragStack.get().peek();
        if (frame != null) {
            return frame.enabled;
        }
        return isEnabledPropertyTrue();
    }

    private boolean isEnabledForGraphics(final Graphics2D g2d) {
        if (!active.get()) {
            return false;
        }
        final DragFrame frame = dragStack.get().peek();
        if (frame != null) {
            return frame.enabled;
        }
        final PaintPassEnableCache pass = paintPassEnable.get();
        if (pass.matches(g2d)) {
            return pass.enabled;
        }
        return isEnabledPropertyTrue();
    }

    private boolean isEnabledUncached() {
        return active.get() && isEnabledPropertyTrue();
    }

    private static boolean isEnabledPropertyTrue() {
        final String override = System.getProperty(ENABLE_PROPERTY);
        return override == null || Boolean.parseBoolean(override);
    }

    private boolean renderOverlay(final Object[] args) {
        if (args == null || args.length != OVERLAY_ARG_COUNT) {
            return false;
        }
        if (!(args[0] != null
                && args[1] instanceof Graphics2D g2d
                && args[2] instanceof AffineTransform savedTx
                && args[3] instanceof Boolean isIconPass)) {
            return false;
        }
        if (!isEnabledForGraphics(g2d)) {
            return false;
        }
        try {
            final ArrayList<?> shapes = host.drawDataShapes(args[0]);
            if (shapes == null || shapes.isEmpty()) {
                return false;
            }
            final Color fill = host.fillColor(args[0]);
            final Color stroke = host.strokeColor(args[0]);
            overlayCalls.increment();
            final boolean handled =
                    spriteCache.renderOverlay(g2d, shapes, savedTx, fill, stroke, isIconPass, spriteMetrics, true);
            if (!handled) {
                overlayFallbacks.increment();
            }
            return handled;
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            spriteCache.markGeometryDirty();
            failures.increment();
            return false;
        }
    }

    private boolean markGeometryDirty(final Object layer) {
        if (layer != null && host.isEditLayer(layer)) {
            final ArrayList<?> shapes = host.drawDataShapes(layer);
            if (shapes != null) {
                spriteCache.markLayerDirty(shapes);
            }
            return true;
        }
        spriteCache.markGeometryDirty();
        return true;
    }

    private boolean shouldElideTrailingRepaint(final Object canvas) {
        paintPassEnable.get().clear();
        if (!isEnabled()) {
            return false;
        }
        trailingRepaintsElided.increment();
        return true;
    }

    private boolean clipBackgroundDraw(final Object graphicsObj, final Object imageObj) {
        if (!(graphicsObj instanceof Graphics2D g2d)) {
            return false;
        }
        final boolean enabled = isEnabledUncached();
        paintPassEnable.get().record(g2d, enabled);
        if (!enabled || !(imageObj instanceof BufferedImage img)) {
            return false;
        }
        try {
            final AffineTransform tx = g2d.getTransform();
            if ((tx.getType() & AXIS_ALIGNED_TRANSFORM_MASK) != 0) {
                return false;
            }
            final Rectangle clip = g2d.getClipBounds();
            if (clip == null) {
                return false;
            }
            final int imgW = img.getWidth();
            final int imgH = img.getHeight();
            final int sx1 = Math.max(0, clip.x - 1);
            final int sy1 = Math.max(0, clip.y - 1);
            final int sx2 = Math.min(imgW, clip.x + clip.width + 1);
            final int sy2 = Math.min(imgH, clip.y + clip.height + 1);
            if (sx2 <= sx1 || sy2 <= sy1) {
                backgroundDrawsSkipped.increment();
                return true;
            }
            if (sx1 == 0 && sy1 == 0 && sx2 == imgW && sy2 == imgH) {
                return false;
            }
            g2d.drawImage(img, sx1, sy1, sx2, sy2, sx1, sy1, sx2, sy2, null);
            backgroundDrawsClipped.increment();
            return true;
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            failures.increment();
            return false;
        }
    }

    private boolean enterDragSync(final Object layerUpdateEvent) {
        final boolean enabled = isEnabledUncached();
        final boolean dragging = enabled && layerUpdateEvent != null && host.isEventDragging(layerUpdateEvent);
        if (!dragging) {
            spriteCache.markGeometryDirty();
        }
        boolean allowTextThisPass = true;
        if (dragging) {
            final long now = System.nanoTime();
            if (now - lastDragTextUpdateNanos >= DRAG_TEXT_MIN_INTERVAL_NANOS) {
                lastDragTextUpdateNanos = now;
                allowTextThisPass = true;
            } else {
                allowTextThisPass = false;
            }
        } else {
            lastDragTextUpdateNanos = 0L;
        }
        dragStack.get().push(new DragFrame(enabled, dragging, allowTextThisPass));
        return dragging;
    }

    private boolean exitDragSync(final Object ignored) {
        final Deque<DragFrame> stack = dragStack.get();
        if (!stack.isEmpty()) {
            stack.pop();
        }
        return true;
    }

    private boolean shouldSkipDragTransform(final Object ignored) {
        if (!isEnabled()) {
            return false;
        }
        final DragFrame frame = dragStack.get().peek();
        if (frame != null && frame.dragging) {
            dragTransformsSkipped.increment();
            return true;
        }
        return false;
    }

    private boolean shouldSkipDragIcon(final Object ignored) {
        if (!isEnabled()) {
            return false;
        }
        final DragFrame frame = dragStack.get().peek();
        if (frame != null && frame.dragging) {
            dragIconsSkipped.increment();
            return true;
        }
        return false;
    }

    private boolean shouldSkipDragTable(final Object ignored) {
        if (!isEnabled()) {
            return false;
        }
        final DragFrame frame = dragStack.get().peek();
        if (frame != null && frame.dragging) {
            dragTableSyncsSkipped.increment();
            return true;
        }
        return false;
    }

    private boolean shouldElideTextUpdate(final Object textFieldObj, final Object textObj) {
        if (!isEnabled() || !(textFieldObj instanceof JTextField field) || !(textObj instanceof String newText)) {
            return false;
        }
        final DragFrame frame = dragStack.get().peek();
        if (frame != null && frame.dragging && !frame.allowTextThisPass) {
            dragTextUpdatesElided.increment();
            return true;
        }
        if (newText.equals(field.getText())) {
            dragTextUpdatesElided.increment();
            return true;
        }
        return false;
    }

    private boolean shouldElideWheelRobot(final Object[] args) {
        if (!isEnabled() || args == null || args.length != WHEEL_ARG_COUNT) {
            return false;
        }
        if (!(args[1] instanceof Integer dxBox
                && args[2] instanceof Integer dyBox
                && args[3] instanceof Double ratioBox)) {
            return false;
        }
        final int dx = dxBox;
        final int dy = dyBox;
        final double ratio = ratioBox;
        final int moveDx = (int) ((dx * ratio) / ZOOM_HALF_DIVISOR);
        final int moveDy = (int) ((dy * ratio) / ZOOM_HALF_DIVISOR);
        if ((dx == 0 && dy == 0) || (moveDx == 0 && moveDy == 0)) {
            robotWarpsElided.increment();
            return true;
        }
        return false;
    }

    private boolean shouldDeferLinkedZoom(final Object[] args) {
        if (!isEnabled() || args == null || args.length != LINKED_ZOOM_ARG_COUNT || args[0] == null) {
            return false;
        }
        if (!(args[1] instanceof Point anchor && args[2] instanceof Double zoom)) {
            return false;
        }
        final Object linkedCamera = args[0];
        final JScrollPane scrollPane = host.cameraScrollPane(linkedCamera);
        if (scrollPane == null || scrollPane.isShowing()) {
            return false;
        }
        synchronized (cameraLock) {
            if (!active.get()) {
                return false;
            }
            final PendingCameraSync pending = acquirePendingLocked(linkedCamera, scrollPane);
            pending.hasZoom = true;
            pending.zoomAnchor = new Point(anchor);
            pending.zoomLevel = zoom >= MIN_ZOOM_SCALE ? zoom : pending.zoomLevel;
            pending.hasPan = false;
        }
        linkedZoomsDeferred.increment();
        return true;
    }

    private boolean repaintViewportOnly(final Object cameraPanel) {
        if (!isEnabled() || cameraPanel == null) {
            return false;
        }
        final JComponent canvas = host.cameraViewportCanvas(cameraPanel);
        if (canvas == null) {
            return false;
        }
        canvas.repaint();
        viewportRepaintsTargeted.increment();
        return true;
    }

    private boolean shouldDeferLinkedPan(final Object[] args) {
        if (!isEnabled() || args == null || args.length != LINKED_PAN_ARG_COUNT || args[0] == null) {
            return false;
        }
        if (!(args[1] instanceof Point viewPos)) {
            return false;
        }
        final Object linkedCamera = args[0];
        final JScrollPane scrollPane = host.cameraScrollPane(linkedCamera);
        if (scrollPane == null || scrollPane.isShowing()) {
            return false;
        }
        synchronized (cameraLock) {
            if (!active.get()) {
                return false;
            }
            final PendingCameraSync pending = acquirePendingLocked(linkedCamera, scrollPane);
            pending.hasPan = true;
            pending.panPosition = new Point(viewPos);
        }
        linkedPansDeferred.increment();
        return true;
    }

    private PendingCameraSync acquirePendingLocked(final Object linkedCamera, final JScrollPane scrollPane) {
        PendingCameraSync pending = pendingCameras.get(linkedCamera);
        if (pending == null) {
            pending = new PendingCameraSync();
            pendingCameras.put(linkedCamera, pending);
        }
        final JScrollPane priorPane = pending.scrollPaneRef.get();
        if (pending.listener == null || priorPane != scrollPane) {
            if (pending.listener != null && priorPane != null) {
                priorPane.removeHierarchyListener(pending.listener);
            }
            final HierarchyListener listener = createShowingListener(linkedCamera, scrollPane, pending);
            pending.scrollPaneRef = new WeakReference<>(scrollPane);
            pending.listener = listener;
            scrollPane.addHierarchyListener(listener);
        }
        return pending;
    }

    private HierarchyListener createShowingListener(
            final Object linkedCamera, final JScrollPane scrollPane, final PendingCameraSync pending) {
        final WeakReference<Object> cameraRef = new WeakReference<>(linkedCamera);
        final WeakReference<JScrollPane> paneRef = new WeakReference<>(scrollPane);
        final HierarchyListener[] selfRef = new HierarchyListener[1];
        final HierarchyListener listener = event -> {
            final JScrollPane pane = paneRef.get();
            final Object cam = cameraRef.get();
            if (!active.get() || cam == null) {
                detachStaleListener(pane, event.getComponent(), selfRef[0], cam, pending);
                return;
            }
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) == 0) {
                return;
            }
            if (pane != null && pane.isShowing()) {
                flushPendingCameraSync(cam, pane, pending);
            }
        };
        selfRef[0] = listener;
        return listener;
    }

    private void detachStaleListener(
            final JScrollPane pane,
            final Component eventSource,
            final HierarchyListener listener,
            final Object linkedCamera,
            final PendingCameraSync pending) {
        synchronized (cameraLock) {
            if (pending.listener == listener) {
                pending.listener = null;
                pending.scrollPaneRef = new WeakReference<>(null);
            }
            if (linkedCamera != null && pendingCameras.get(linkedCamera) == pending) {
                pendingCameras.remove(linkedCamera);
            }
            if (listener != null) {
                if (pane != null) {
                    pane.removeHierarchyListener(listener);
                } else if (eventSource != null) {
                    eventSource.removeHierarchyListener(listener);
                }
            }
        }
    }

    private void detachPendingCameraSync(
            final Object linkedCamera, final JScrollPane scrollPane, final PendingCameraSync pending) {
        synchronized (cameraLock) {
            final HierarchyListener listener = pending.listener;
            final JScrollPane registeredPane = pending.scrollPaneRef.get();
            pending.listener = null;
            pending.scrollPaneRef = new WeakReference<>(null);
            if (listener != null) {
                if (registeredPane != null) {
                    registeredPane.removeHierarchyListener(listener);
                }
                if (scrollPane != null && scrollPane != registeredPane) {
                    scrollPane.removeHierarchyListener(listener);
                }
            }
            if (linkedCamera != null && pendingCameras.get(linkedCamera) == pending) {
                pendingCameras.remove(linkedCamera);
            }
        }
    }

    private void flushPendingCameraSync(
            final Object linkedCamera, final JScrollPane scrollPane, final PendingCameraSync pending) {
        final boolean hadZoom;
        final Point anchor;
        final double zoom;
        final boolean hadPan;
        final Point panPos;
        synchronized (cameraLock) {
            hadZoom = pending.hasZoom;
            anchor = pending.zoomAnchor;
            zoom = pending.zoomLevel;
            hadPan = pending.hasPan;
            panPos = pending.panPosition;
            pending.hasZoom = false;
            pending.hasPan = false;
        }
        try {
            if (!hadZoom && !hadPan) {
                return;
            }
            if (hadZoom && anchor != null && zoom >= MIN_ZOOM_SCALE) {
                host.applyCameraZoom(linkedCamera, anchor, zoom);
            }
            if (hadPan && panPos != null) {
                final JViewport viewport = scrollPane.getViewport();
                if (viewport != null) {
                    viewport.setViewPosition(panPos);
                }
                scrollPane.repaint();
            }
            linkedFlushes.increment();
        } catch (final Throwable t) {
            FatalErrors.rethrowIfFatal(t);
            failures.increment();
        } finally {
            detachPendingCameraSync(linkedCamera, scrollPane, pending);
        }
    }

    private static boolean anySlotOccupied(final Properties properties) {
        return properties.containsKey(OVERLAY_RENDER_PROPERTY)
                || properties.containsKey(GEOMETRY_DIRTY_PROPERTY)
                || properties.containsKey(ELIDE_TRAILING_REPAINT_PROPERTY)
                || properties.containsKey(CLIP_BG_PROPERTY)
                || properties.containsKey(ENTER_DRAG_SYNC_PROPERTY)
                || properties.containsKey(EXIT_DRAG_SYNC_PROPERTY)
                || properties.containsKey(SKIP_DRAG_TRANSFORM_PROPERTY)
                || properties.containsKey(SKIP_DRAG_ICON_PROPERTY)
                || properties.containsKey(SKIP_DRAG_TABLE_PROPERTY)
                || properties.containsKey(APPLY_TEXT_PROPERTY)
                || properties.containsKey(WHEEL_ZERO_ROBOT_PROPERTY)
                || properties.containsKey(DEFER_LINKED_ZOOM_PROPERTY)
                || properties.containsKey(REPAINT_VIEWPORT_ONLY_PROPERTY)
                || properties.containsKey(DEFER_LINKED_PAN_PROPERTY)
                || properties.containsKey(STATS_PROPERTY);
    }

    private static void removeIfSame(final Properties properties, final String key, final Object expected) {
        if (properties.get(key) == expected) {
            HostSlotRegistry.remove(properties, key);
        }
    }

    private record DragFrame(boolean enabled, boolean dragging, boolean allowTextThisPass) {}

    private static final class PaintPassEnableCache {
        private WeakReference<Graphics2D> graphicsRef;
        private boolean enabled;

        private void record(final Graphics2D g2d, final boolean enabled) {
            if (graphicsRef == null || graphicsRef.get() != g2d) {
                graphicsRef = new WeakReference<>(g2d);
            }
            this.enabled = enabled;
        }

        private boolean matches(final Graphics2D g2d) {
            return graphicsRef != null && graphicsRef.get() == g2d;
        }

        private void clear() {
            graphicsRef = null;
            enabled = false;
        }
    }

    private static final class PendingCameraSync {
        boolean hasZoom;
        Point zoomAnchor;
        double zoomLevel = 1.0d;
        boolean hasPan;
        Point panPosition;
        WeakReference<JScrollPane> scrollPaneRef = new WeakReference<>(null);
        HierarchyListener listener;
    }
}
