package dev.turboism.ui.overlay;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/**
 * Verified Cubism Editor host realization for {@link CanvasOverlayContributionProvider}.
 *
 * <p>Renders declarative {@link CanvasOverlayScene} layers using Cubism's native
 * {@code GSimpleLinesEntity} / {@code GSimplePointsEntity} scene-graph entities on the
 * {@code UI} sorting layer and routes modeling-canvas pointer and Escape/right-click cancel
 * events through {@link NativeCanvasOverlayBridge} and {@link CanvasOverlayDispatcher}. All
 * host classes, constructors, methods, and static fields are pre-bound once at construction time
 * from {@code dev/turboism/mapping/host-bindings/canvas-overlay.json} via
 * {@link HostTableHandleBinder}.</p>
 */
public final class VerifiedCanvasOverlayHostOperations implements CanvasOverlayHostOperations {

    private static final String LOG_COMPONENT = "canvas-overlay";
    private static final String LINE_ENTITY_NAME = "turboism_canvas_overlay_lines";
    private static final String POINT_ENTITY_NAME = "turboism_canvas_overlay_points";
    private static final int LINE_DRAW_MODE = 3; // GL_LINE_STRIP
    private static final int POINT_STEP_2D = 2;
    private static final int LINE_RENDER_ORDER = 1100;
    private static final int ADD_ENTITY_DEFAULT_MASK = 2;
    private static final int ACTION_INVOKE_DEFAULT_MASK = 1;
    private static final int PREMULTIPLY_DEFAULT_MASK = 15;
    private static final float POINT_STEP_0 = 0.0F;
    private static final float POINT_STEP_1 = 0.55F;
    private static final float POINT_STEP_2 = 0.72F;
    private static final float POINT_STEP_3 = 1.0F;
    private static final float[] EMPTY_FLOAT_ARRAY = new float[0];
    private static final int[] EMPTY_INT_ARRAY = new int[0];
    private static final String UNIFORM_INNER_COLOR = "u_innerColor";
    private static final String UNIFORM_OUTER_COLOR = "u_outerColor";
    private static final String UNIFORM_POINT_STEPS = "u_pointSteps";

    private final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();
    private final CanvasOverlayHostBindings bindings;

    private final Object renderLock = new Object();
    private final List<Object> lineEntities = new ArrayList<>();
    private final List<PointEntitySlot> pointSlots = new ArrayList<>();
    private int attachedLineCount;
    private int attachedPointCount;
    private long lastUploadedSceneVersion = Long.MIN_VALUE;
    private volatile Object boundModelingView;
    private volatile List<CanvasOverlayEntry> boundEntries = List.of();
    private volatile HostRegistration activeRegistration;

    private Object cachedLineShader;
    private Object cachedPointShader;
    private Object cachedUiSortingLayer;
    private boolean uiSortingLayerResolved;
    private Object cachedPointSteps;

    /**
     * Creates a new {@code VerifiedCanvasOverlayHostOperations} bound to a verified host slice.
     *
     * @param resolver verified {@code ui-canvas-overlay} member resolver
     */
    public VerifiedCanvasOverlayHostOperations(final VerifiedMemberResolver resolver) {
        this(CanvasOverlayHostBindings.bindFromResolver(Objects.requireNonNull(resolver, "resolver")));
    }

    VerifiedCanvasOverlayHostOperations(final CanvasOverlayHostBindings bindings) {
        this.bindings = Objects.requireNonNull(bindings, "bindings");
    }

    /** Returns the underlying event-driven dispatcher (package-private for verification). */
    CanvasOverlayDispatcher dispatcher() {
        return dispatcher;
    }

    /** Creates a bridge handler bound to this instance (package-private for verification). */
    NativeCanvasOverlayBridge.Handler newBridgeHandler() {
        return new BridgeHandler();
    }

    @Override
    public Registration install(final List<CanvasOverlayEntry> entries) {
        Objects.requireNonNull(entries, "entries");
        if (entries.isEmpty()) {
            return () -> {};
        }
        bindEntries(entries);
        final Registration bridgeRegistration = NativeCanvasOverlayBridge.install(new BridgeHandler());
        final HostRegistration registration = new HostRegistration(bridgeRegistration);
        this.activeRegistration = registration;
        requestRepaint();
        return registration;
    }

    @Override
    public Registration reconcile(final List<CanvasOverlayEntry> entries, final Registration existing) {
        Objects.requireNonNull(entries, "entries");
        if (entries.isEmpty()) {
            if (existing != null) {
                existing.close();
            }
            return null;
        }
        if (existing == null || existing != activeRegistration) {
            if (existing != null) {
                existing.close();
            }
            return install(entries);
        }
        bindEntries(entries);
        requestRepaint();
        return existing;
    }

    /** Requests an event-driven repaint on the currently observed modeling view, if any. */
    void requestRepaint() {
        final Object view = boundModelingView;
        if (view == null) {
            return;
        }
        if (SwingUtilities.isEventDispatchThread()) {
            invokeRepaintCanvas(view);
        } else {
            SwingUtilities.invokeLater(() -> {
                final Object currentView = boundModelingView;
                if (currentView != null) {
                    invokeRepaintCanvas(currentView);
                }
            });
        }
    }

    private void invokeRepaintCanvas(final Object view) {
        try {
            bindings.viewContextRepaintCanvas.accept(view);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Canvas overlay repaintCanvas failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private void bindEntries(final List<CanvasOverlayEntry> nextEntries) {
        final List<CanvasOverlayEntry> previous = boundEntries;
        for (final CanvasOverlayEntry entry : previous) {
            if (!nextEntries.contains(entry)) {
                entry.unbindHostCallbacks();
            }
        }
        for (final CanvasOverlayEntry entry : nextEntries) {
            entry.bindHostCallbacks(this::requestRepaint, () -> dispatcher.cancelDragFor(entry.id()));
        }
        boundEntries = List.copyOf(nextEntries);
        dispatcher.updateEntries(boundEntries);
    }

    private void teardown(final Registration bridgeRegistration) {
        try {
            for (final CanvasOverlayEntry entry : boundEntries) {
                entry.unbindHostCallbacks();
            }
            boundEntries = List.of();
            dispatcher.updateEntries(List.of());
            synchronized (renderLock) {
                detachSceneEntitiesLocked();
                lineEntities.clear();
                pointSlots.clear();
                attachedLineCount = 0;
                attachedPointCount = 0;
                lastUploadedSceneVersion = Long.MIN_VALUE;
                final Object view = boundModelingView;
                boundModelingView = null;
                if (view != null) {
                    try {
                        bindings.viewContextRepaintCanvas.accept(view);
                    } catch (Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                    }
                }
            }
        } finally {
            activeRegistration = null;
            bridgeRegistration.close();
        }
    }

    private final class HostRegistration implements Registration {
        private final Registration bridgeRegistration;
        private final AtomicBoolean closed = new AtomicBoolean();

        private HostRegistration(final Registration bridgeRegistration) {
            this.bridgeRegistration = bridgeRegistration;
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true)) {
                teardown(bridgeRegistration);
            }
        }
    }

    private final class BridgeHandler implements NativeCanvasOverlayBridge.Handler {

        @Override
        public void onUpdateScene(final Object modelingView, final Object glContext) {
            if (modelingView == null) {
                return;
            }
            boolean switchedBeforeLock = false;
            if (boundModelingView != modelingView) {
                dispatcher.dispatchCancel();
                switchedBeforeLock = true;
            }
            boolean switchedInLock = false;
            synchronized (renderLock) {
                final long targetVersion = dispatcher.sceneVersion();
                final boolean viewChanged = boundModelingView != modelingView;
                if (!viewChanged && targetVersion == lastUploadedSceneVersion) {
                    return;
                }
                if (viewChanged) {
                    switchedInLock = true;
                    detachSceneEntitiesLocked();
                    boundModelingView = modelingView;
                    attachedLineCount = 0;
                    attachedPointCount = 0;
                    lastUploadedSceneVersion = Long.MIN_VALUE;
                }
                if (renderSceneLocked(modelingView)) {
                    lastUploadedSceneVersion = targetVersion;
                }
            }
            if (switchedInLock && !switchedBeforeLock) {
                dispatcher.dispatchCancel();
            }
        }

        @Override
        public boolean onMouseAction(final Object actionManager, final Object actionPack) {
            if (actionManager == null || actionPack == null) {
                return false;
            }
            if (!dispatcher.hasPointerListeners() && !dispatcher.hasActiveDragCapture()) {
                return false;
            }
            try {
                final Object viewContext = bindings.actionManagerGetViewContext.apply(actionManager);
                if (!isModelingView(viewContext)) {
                    return false;
                }
                final Object currentView = boundModelingView;
                if (currentView == null) {
                    boundModelingView = viewContext;
                } else if (currentView != viewContext && dispatcher.dispatchCancel()) {
                    requestRepaint();
                }
                final CanvasPointerEvent event = buildPointerEvent(actionPack);
                if (event == null) {
                    return false;
                }
                final boolean pressed = (boolean) bindings.actionPackIsMousePressed.invokeExact(actionPack);
                final boolean dragged = (boolean) bindings.actionPackIsMouseDragged.invokeExact(actionPack);
                final boolean moved = (boolean) bindings.actionPackIsMouseMoved.invokeExact(actionPack);
                final boolean released = (boolean) bindings.actionPackIsMouseReleased.invokeExact(actionPack);

                final boolean consumed;
                if (pressed) {
                    consumed = dispatcher.dispatchPointerPress(event);
                } else if (dragged || moved) {
                    consumed = dispatcher.dispatchPointerMove(event);
                } else if (released) {
                    consumed = dispatcher.dispatchPointerRelease(event);
                } else {
                    consumed = false;
                }
                if (consumed) {
                    requestRepaint();
                }
                return consumed;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.warn(
                        LOG_COMPONENT,
                        "Canvas overlay mouseAction dispatch failed safely: "
                                + failure.getClass().getSimpleName());
                return false;
            }
        }

        @Override
        public boolean onKeyPressed(final Object modelingView, final Object actionPack) {
            if (actionPack == null || !dispatcher.hasActiveDragCapture()) {
                return false;
            }
            try {
                final Object keyWrapper = bindings.actionPackKey.invokeExact(actionPack);
                if (keyWrapper == null) {
                    return false;
                }
                final Object awtKeyObj = bindings.keyEventAwt.invokeExact(keyWrapper);
                if (!(awtKeyObj instanceof KeyEvent keyEvent) || keyEvent.getKeyCode() != KeyEvent.VK_ESCAPE) {
                    return false;
                }
                final boolean cancelled = dispatcher.dispatchCancel();
                if (cancelled) {
                    requestRepaint();
                }
                return cancelled;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.warn(
                        LOG_COMPONENT,
                        "Canvas overlay keyPressed dispatch failed safely: "
                                + failure.getClass().getSimpleName());
                return false;
            }
        }
    }

    private boolean isModelingView(final Object viewContext) {
        return viewContext != null && bindings.modelingViewClass.isInstance(viewContext);
    }

    private CanvasPointerEvent buildPointerEvent(final Object actionPack) throws Throwable {
        final Object posVec = bindings.actionPackPosOnCanvas.invokeExact(actionPack);
        if (posVec == null) {
            return null;
        }
        final float x = (float) bindings.vec2GetX.invokeExact(posVec);
        final float y = (float) bindings.vec2GetY.invokeExact(posVec);
        final boolean shiftDown = (boolean) bindings.actionPackShift.invokeExact(actionPack);
        final boolean controlDown = (boolean) bindings.actionPackCtrl.invokeExact(actionPack);
        final boolean altDown = (boolean) bindings.actionPackAlt.invokeExact(actionPack);
        final CanvasPointerButton button = readPointerButton(actionPack);
        return new CanvasPointerEvent(new Point2(x, y), button, shiftDown, controlDown, altDown);
    }

    private CanvasPointerButton readPointerButton(final Object actionPack) throws Throwable {
        final Object mouseWrapper = bindings.actionPackMouse.invokeExact(actionPack);
        if (mouseWrapper == null) {
            return CanvasPointerButton.PRIMARY;
        }
        final Object awtMouseObj = bindings.mouseEventAwt.invokeExact(mouseWrapper);
        if (awtMouseObj instanceof MouseEvent mouseEvent) {
            final int button = mouseEvent.getButton();
            if (button == MouseEvent.BUTTON3) {
                return CanvasPointerButton.SECONDARY;
            }
            if (button == MouseEvent.BUTTON2) {
                return CanvasPointerButton.MIDDLE;
            }
        }
        return CanvasPointerButton.PRIMARY;
    }

    private boolean renderSceneLocked(final Object modelingView) {
        final CanvasOverlayScene scene = dispatcher.mergedScene();
        final List<CanvasOverlayScene.LineLayer> lineLayers = scene.lineLayers();
        final List<CanvasOverlayScene.PointLayer> pointLayers = scene.pointLayers();
        try {
            ensureSceneEntitiesLocked(lineLayers.size(), pointLayers.size());
            boolean attached = true;
            if (attachedLineCount < lineEntities.size()) {
                if (attachEntityListToView(
                        modelingView, lineEntities.subList(attachedLineCount, lineEntities.size()))) {
                    attachedLineCount = lineEntities.size();
                } else {
                    attached = false;
                }
            }
            if (attachedPointCount < pointSlots.size()) {
                if (attachPointSlotsToView(modelingView, pointSlots.subList(attachedPointCount, pointSlots.size()))) {
                    attachedPointCount = pointSlots.size();
                } else {
                    attached = false;
                }
            }
            for (int i = 0; i < lineEntities.size(); i++) {
                final Object entity = lineEntities.get(i);
                if (i < lineLayers.size()) {
                    uploadLineLayerLocked(entity, lineLayers.get(i));
                } else {
                    clearLineEntityLocked(entity);
                }
            }
            for (int i = 0; i < pointSlots.size(); i++) {
                final PointEntitySlot slot = pointSlots.get(i);
                if (i < pointLayers.size()) {
                    uploadPointLayerLocked(slot, pointLayers.get(i));
                } else {
                    clearPointEntityLocked(slot);
                }
            }
            return attached;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Canvas overlay scene upload failed safely: "
                            + failure.getClass().getSimpleName());
            return false;
        }
    }

    private void ensureSceneEntitiesLocked(final int lineCount, final int pointCount) throws Throwable {
        if (lineEntities.size() < lineCount) {
            final Object shader = resolveLineShaderLocked();
            while (lineEntities.size() < lineCount) {
                final Object entity = bindings.simpleLinesEntityCtor.invokeExact(LINE_ENTITY_NAME, shader);
                final Object renderer = bindings.entityGetRenderer.invokeExact(entity);
                applyOverlaySortingLayerLocked(renderer);
                bindings.rendererSetOrderInLayer.invokeExact(renderer, LINE_RENDER_ORDER + lineEntities.size());
                lineEntities.add(entity);
            }
        }
        if (pointSlots.size() < pointCount) {
            final Object shader = resolvePointShaderLocked();
            while (pointSlots.size() < pointCount) {
                final Object entity = bindings.simplePointsEntityCtor.invokeExact(POINT_ENTITY_NAME, shader);
                final Object renderer = bindings.simplePointsGetPointRenderer.invokeExact(entity);
                applyOverlaySortingLayerLocked(renderer);
                bindings.rendererSetOrderInLayer.invokeExact(
                        renderer, LINE_RENDER_ORDER + lineCount + pointSlots.size() + 1);
                pointSlots.add(new PointEntitySlot(entity, renderer));
            }
        }
    }

    private boolean attachPointSlotsToView(final Object modelingView, final List<PointEntitySlot> slots) {
        if (slots.isEmpty()) {
            return true;
        }
        final List<Object> entities = new ArrayList<>(slots.size());
        for (final PointEntitySlot slot : slots) {
            entities.add(slot.entity);
        }
        return attachEntityListToView(modelingView, entities);
    }

    private boolean attachEntityListToView(final Object modelingView, final List<Object> entities) {
        if (entities.isEmpty()) {
            return true;
        }
        if (modelingView == null) {
            return false;
        }
        try {
            final Object model = bindings.modelingViewGetModel.apply(modelingView);
            if (model == null) {
                return false;
            }
            final Object children = bindings.entityGetChildren.invokeExact(model);
            final Object sceneGraph = bindings.viewContextGetSceneGraph.apply(modelingView);
            for (final Object entity : entities) {
                bindings.entitiesAddDefault.invokeExact(children, entity, 0, ADD_ENTITY_DEFAULT_MASK, (Object) null);
                bindings.sceneGraphSetVolatile.invokeExact(sceneGraph, entity);
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Canvas overlay entity attach failed safely: "
                            + failure.getClass().getSimpleName());
            return false;
        }
    }

    private void detachSceneEntitiesLocked() {
        final Object view = boundModelingView;
        if (view == null || (lineEntities.isEmpty() && pointSlots.isEmpty())) {
            return;
        }
        try {
            final Object model = bindings.modelingViewGetModel.apply(view);
            if (model == null) {
                return;
            }
            final Object children = bindings.entityGetChildren.invokeExact(model);
            if (children instanceof Collection<?> collection) {
                for (final Object entity : lineEntities) {
                    collection.remove(entity);
                }
                for (final PointEntitySlot slot : pointSlots) {
                    collection.remove(slot.entity);
                }
            } else if (children != null && bindings.entitiesRemove != null) {
                for (final Object entity : lineEntities) {
                    bindings.entitiesRemove.invokeExact(children, entity);
                }
                for (final PointEntitySlot slot : pointSlots) {
                    bindings.entitiesRemove.invokeExact(children, slot.entity);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void uploadLineLayerLocked(final Object entity, final CanvasOverlayScene.LineLayer layer) throws Throwable {
        final ArrayList<ArrayList<Object>> nativeLines =
                new ArrayList<>(layer.polylines().size());
        for (final List<Point2> polyline : layer.polylines()) {
            final ArrayList<Object> nativeLine = new ArrayList<>(polyline.size());
            for (final Point2 p : polyline) {
                nativeLine.add(bindings.vec2Ctor.invokeExact(p.x(), p.y()));
            }
            nativeLines.add(nativeLine);
        }
        final Object color = toNativeColor(layer.color());
        final Object shader = resolveLineShaderLocked();
        bindings.simpleLinesSetup.invokeExact(entity, nativeLines, color, layer.width(), shader, LINE_DRAW_MODE);
    }

    private void clearLineEntityLocked(final Object entity) throws Throwable {
        final Object color = toNativeColor(new UiColor(0.0F, 0.0F, 0.0F, 0.0F));
        final Object shader = resolveLineShaderLocked();
        bindings.simpleLinesSetup.invokeExact(entity, new ArrayList<>(), color, 1.0F, shader, LINE_DRAW_MODE);
    }

    private void uploadPointLayerLocked(final PointEntitySlot slot, final CanvasOverlayScene.PointLayer layer)
            throws Throwable {
        final Object renderer = slot.renderer;
        final List<Point2> pts = layer.points();
        final int count = pts.size();
        final float[] positions = slot.acquirePositions(count * POINT_STEP_2D);
        final int[] indices = slot.acquireIndices(count);
        for (int i = 0; i < count; i++) {
            final Point2 p = pts.get(i);
            positions[i * POINT_STEP_2D] = p.x();
            positions[i * POINT_STEP_2D + 1] = p.y();
            indices[i] = i;
        }
        bindings.pointRendererSetStep.invokeExact(renderer, POINT_STEP_2D);
        bindings.pointRendererSetPointCount.invokeExact(renderer, count);
        bindings.pointRendererSetPointSize.invokeExact(renderer, (float) layer.pixelSize());
        bindings.pointRendererSetPositions.invokeExact(renderer, positions);
        bindings.pointRendererSetIndices.invokeExact(renderer, indices);
        applyOverlaySortingLayerLocked(renderer);
        refreshPointMeshAndBuffers(renderer);
        applyPointMaterialLocked(renderer, layer.fillColor(), layer.borderColor());
    }

    private void clearPointEntityLocked(final PointEntitySlot slot) throws Throwable {
        final Object renderer = slot.renderer;
        bindings.pointRendererSetPointCount.invokeExact(renderer, 0);
        bindings.pointRendererSetPositions.invokeExact(renderer, EMPTY_FLOAT_ARRAY);
        bindings.pointRendererSetIndices.invokeExact(renderer, EMPTY_INT_ARRAY);
        refreshPointMeshAndBuffers(renderer);
    }

    private void refreshPointMeshAndBuffers(final Object renderer) throws Throwable {
        if (bindings.pointRendererUpdateMeshData != null) {
            bindings.pointRendererUpdateMeshData.invokeExact(renderer);
        } else if (bindings.pointRendererGetMeshUpdated != null && bindings.actionInvokeDefault != null) {
            final Object meshUpdated = bindings.pointRendererGetMeshUpdated.invokeExact(renderer);
            if (meshUpdated != null) {
                bindings.actionInvokeDefault.invokeExact(
                        meshUpdated, (Object) null, ACTION_INVOKE_DEFAULT_MASK, (Object) null);
            }
        }
        if (bindings.pointRendererGetPositionsBuffer != null && bindings.floatBufferUpload != null) {
            final Object posBuf = bindings.pointRendererGetPositionsBuffer.invokeExact(renderer);
            if (posBuf != null) {
                final int ignored = (int) bindings.floatBufferUpload.invokeExact(posBuf);
                if (ignored < 0) {
                    // No-op: retain primitive return handling without boxing.
                }
            }
        }
    }

    private void applyOverlaySortingLayerLocked(final Object renderer) {
        if (renderer == null || bindings.rendererSetSortingLayer == null) {
            return;
        }
        try {
            final Object instance = resolveUiSortingLayerLocked();
            if (instance != null) {
                bindings.rendererSetSortingLayer.invokeExact(renderer, instance);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private Object resolveUiSortingLayerLocked() throws Throwable {
        if (!uiSortingLayerResolved) {
            cachedUiSortingLayer = bindings.sortingLayerUiGetter.invokeExact();
            uiSortingLayerResolved = true;
        }
        return cachedUiSortingLayer;
    }

    private void applyPointMaterialLocked(final Object renderer, final UiColor fillColor, final UiColor borderColor)
            throws Throwable {
        final Object material = bindings.rendererGetMaterial.invokeExact(renderer);
        if (material == null) {
            return;
        }
        final Object inner = bindings.colorToPremultipliedDefault.invokeExact(
                toNativeColor(fillColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, (Object) null);
        final Object outer = bindings.colorToPremultipliedDefault.invokeExact(
                toNativeColor(borderColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, (Object) null);
        writeMaterialColor(material, UNIFORM_INNER_COLOR, inner);
        writeMaterialColor(material, UNIFORM_OUTER_COLOR, outer);
        writeMaterialVector4(material, UNIFORM_POINT_STEPS, resolvePointStepsLocked());
    }

    private Object resolvePointStepsLocked() throws Throwable {
        if (cachedPointSteps == null) {
            final Object steps = bindings.vec4Ctor.invokeExact();
            bindings.vec4Set.invokeExact(steps, 0, POINT_STEP_0);
            bindings.vec4Set.invokeExact(steps, 1, POINT_STEP_1);
            bindings.vec4Set.invokeExact(steps, 2, POINT_STEP_2);
            bindings.vec4Set.invokeExact(steps, 3, POINT_STEP_3);
            cachedPointSteps = steps;
        }
        return cachedPointSteps;
    }

    private void writeMaterialColor(final Object material, final String uniformName, final Object color)
            throws Throwable {
        if (bindings.materialSetColor3 != null) {
            bindings.materialSetColor3.invokeExact(material, uniformName, color, (Integer) null);
            return;
        }
        if (bindings.materialSetColor2 != null) {
            bindings.materialSetColor2.invokeExact(material, uniformName, color);
        }
    }

    private void writeMaterialVector4(final Object material, final String uniformName, final Object vector4)
            throws Throwable {
        if (bindings.materialSetVector43 != null) {
            bindings.materialSetVector43.invokeExact(material, uniformName, vector4, (Integer) null);
            return;
        }
        if (bindings.materialSetVector42 != null) {
            bindings.materialSetVector42.invokeExact(material, uniformName, vector4);
        }
    }

    private Object resolveLineShaderLocked() throws Throwable {
        if (cachedLineShader == null) {
            final Object holder = bindings.lineShaderInstanceGetter.invokeExact();
            cachedLineShader = bindings.lineShaderMethod.invokeExact(holder);
        }
        return cachedLineShader;
    }

    private Object resolvePointShaderLocked() throws Throwable {
        if (cachedPointShader == null) {
            final Object holder = bindings.pointShaderInstanceGetter.invokeExact();
            cachedPointShader = bindings.pointShaderMethod.invokeExact(holder);
        }
        return cachedPointShader;
    }

    private Object toNativeColor(final UiColor color) throws Throwable {
        return bindings.colorCtor.invokeExact(color.red(), color.green(), color.blue(), color.alpha());
    }

    private static final class PointEntitySlot {
        private final Object entity;
        private final Object renderer;
        private float[] positions = EMPTY_FLOAT_ARRAY;
        private int[] indices = EMPTY_INT_ARRAY;

        private PointEntitySlot(final Object entity, final Object renderer) {
            this.entity = entity;
            this.renderer = renderer;
        }

        private float[] acquirePositions(final int length) {
            if (positions.length != length) {
                positions = length == 0 ? EMPTY_FLOAT_ARRAY : new float[length];
            }
            return positions;
        }

        private int[] acquireIndices(final int length) {
            if (indices.length != length) {
                indices = length == 0 ? EMPTY_INT_ARRAY : new int[length];
            }
            return indices;
        }
    }
}
