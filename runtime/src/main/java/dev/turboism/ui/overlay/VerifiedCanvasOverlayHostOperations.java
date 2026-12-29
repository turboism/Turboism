package dev.turboism.ui.overlay;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import dev.turboism.mapping.verification.UiCanvasOverlayAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasPointerButton;
import dev.turboism.sdk.ui.CanvasPointerEvent;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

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
    private static final String TABLE_NAME = "canvas-overlay";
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
    private final Bindings bindings;

    private final Object renderLock = new Object();
    private final List<Object> lineEntities = new ArrayList<>();
    private final List<PointEntitySlot> pointSlots = new ArrayList<>();
    private volatile Object boundModelingView;
    private volatile List<CanvasOverlayEntry> boundEntries = List.of();
    private volatile HostRegistration activeRegistration;

    private long lastUploadedRevision = -1L;
    private Object lastUploadedView;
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
        this(bindFromResolver(Objects.requireNonNull(resolver, "resolver")));
    }

    VerifiedCanvasOverlayHostOperations(final Bindings bindings) {
        this.bindings = Objects.requireNonNull(bindings, "bindings");
    }

    private static Bindings bindFromResolver(final VerifiedMemberResolver resolver) {
        final String cubismVersion = resolver.cubismVersion();
        final HostTableHandleBinder binder =
                HostTableHandleBinder.forVersion(TABLE_NAME, cubismVersion, resolver.hostClassLoader());
        try {
            return Bindings.from(
                    resolver.bind(UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL),
                    resolver.bind(UiCanvasOverlayAliases.VIEW_CONTEXT_REPAINT_CANVAS),
                    resolver.bind(UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH),
                    resolver.bind(UiCanvasOverlayAliases.ACTION_MANAGER_GET_VIEW_CONTEXT),
                    binder);
        } catch (final HostHandles.HostMemberRefused refused) {
            throw new IllegalStateException(
                    "Failed to bind canvas-overlay host handles for Cubism " + cubismVersion, refused);
        }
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
            entry.bindHostCallbacks(this::onEntrySceneChanged, () -> dispatcher.cancelDragFor(entry.id()));
        }
        boundEntries = List.copyOf(nextEntries);
        dispatcher.updateEntries(boundEntries);
    }

    private void onEntrySceneChanged() {
        dispatcher.markSceneDirty();
        requestRepaint();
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
                lastUploadedRevision = -1L;
                lastUploadedView = null;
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
            synchronized (renderLock) {
                if (boundModelingView != modelingView) {
                    detachSceneEntitiesLocked();
                    boundModelingView = modelingView;
                    lastUploadedView = null;
                    if (!lineEntities.isEmpty()) {
                        attachEntityListToView(modelingView, lineEntities);
                    }
                    if (!pointSlots.isEmpty()) {
                        attachPointSlotsToView(modelingView, pointSlots);
                    }
                }
                renderSceneLocked(modelingView);
            }
        }

        @Override
        public boolean onMouseAction(final Object actionManager, final Object actionPack) {
            if (actionManager == null || actionPack == null) {
                return false;
            }
            try {
                final Object viewContext = bindings.actionManagerGetViewContext.apply(actionManager);
                if (!isModelingView(viewContext)) {
                    return false;
                }
                if (boundModelingView == null) {
                    boundModelingView = viewContext;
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

    private void renderSceneLocked(final Object modelingView) {
        final long currentRevision = dispatcher.sceneRevision();
        if (lastUploadedView == modelingView && lastUploadedRevision == currentRevision) {
            return;
        }
        final CanvasOverlayScene scene = dispatcher.mergedScene();
        final List<CanvasOverlayScene.LineLayer> lineLayers = scene.lineLayers();
        final List<CanvasOverlayScene.PointLayer> pointLayers = scene.pointLayers();
        final int prevLines = lineEntities.size();
        final int prevPoints = pointSlots.size();
        try {
            ensureSceneEntitiesLocked(lineLayers.size(), pointLayers.size());
            if (lineEntities.size() > prevLines) {
                attachEntityListToView(modelingView, lineEntities.subList(prevLines, lineEntities.size()));
            }
            if (pointSlots.size() > prevPoints) {
                attachPointSlotsToView(modelingView, pointSlots.subList(prevPoints, pointSlots.size()));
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
            lastUploadedRevision = currentRevision;
            lastUploadedView = modelingView;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Canvas overlay scene upload failed safely: "
                            + failure.getClass().getSimpleName());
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

    private void attachPointSlotsToView(final Object modelingView, final List<PointEntitySlot> slots) {
        if (slots.isEmpty()) {
            return;
        }
        final List<Object> entities = new ArrayList<>(slots.size());
        for (final PointEntitySlot slot : slots) {
            entities.add(slot.entity);
        }
        attachEntityListToView(modelingView, entities);
    }

    private void attachEntityListToView(final Object modelingView, final List<Object> entities) {
        if (modelingView == null || entities.isEmpty()) {
            return;
        }
        try {
            final Object model = bindings.modelingViewGetModel.apply(modelingView);
            if (model == null) {
                return;
            }
            final Object children = bindings.entityGetChildren.invokeExact(model);
            final Object sceneGraph = bindings.viewContextGetSceneGraph.apply(modelingView);
            for (final Object entity : entities) {
                bindings.entitiesAddDefault.invokeExact(children, entity, 0, ADD_ENTITY_DEFAULT_MASK, (Object) null);
                bindings.sceneGraphSetVolatile.invokeExact(sceneGraph, entity);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Canvas overlay entity attach failed safely: "
                            + failure.getClass().getSimpleName());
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

    static final class Bindings {
        private static final MethodType OBJ_TO_OBJ = MethodType.methodType(Object.class, Object.class);
        private static final MethodType OBJ_TO_VOID = MethodType.methodType(void.class, Object.class);
        private static final MethodType OBJ_TO_BOOL = MethodType.methodType(boolean.class, Object.class);
        private static final MethodType OBJ_TO_FLOAT = MethodType.methodType(float.class, Object.class);
        private static final MethodType OBJ_TO_INT = MethodType.methodType(int.class, Object.class);
        private static final MethodType ZERO_TO_OBJ = MethodType.methodType(Object.class);

        final Class<?> modelingViewClass;
        final Function<Object, Object> modelingViewGetModel;
        final Consumer<Object> viewContextRepaintCanvas;
        final Function<Object, Object> viewContextGetSceneGraph;
        final Function<Object, Object> actionManagerGetViewContext;

        final MethodHandle actionPackMouse;
        final MethodHandle actionPackKey;
        final MethodHandle actionPackIsMouseMoved;
        final MethodHandle actionPackIsMousePressed;
        final MethodHandle actionPackIsMouseDragged;
        final MethodHandle actionPackIsMouseReleased;
        final MethodHandle actionPackCtrl;
        final MethodHandle actionPackAlt;
        final MethodHandle actionPackShift;
        final MethodHandle actionPackPosOnCanvas;
        final MethodHandle keyEventAwt;
        final MethodHandle mouseEventAwt;

        final MethodHandle vec2Ctor;
        final MethodHandle vec2GetX;
        final MethodHandle vec2GetY;
        final MethodHandle vec4Ctor;
        final MethodHandle vec4Set;
        final MethodHandle colorCtor;
        final MethodHandle colorToPremultipliedDefault;

        final MethodHandle entityGetChildren;
        final MethodHandle entityGetRenderer;
        final MethodHandle entitiesAddDefault;
        final MethodHandle entitiesRemove;
        final MethodHandle sceneGraphSetVolatile;

        final MethodHandle simpleLinesEntityCtor;
        final MethodHandle simpleLinesSetup;
        final MethodHandle simplePointsEntityCtor;
        final MethodHandle simplePointsGetPointRenderer;
        final MethodHandle rendererSetOrderInLayer;
        final MethodHandle rendererSetSortingLayer;
        final MethodHandle rendererGetMaterial;

        final MethodHandle pointRendererSetStep;
        final MethodHandle pointRendererSetPointCount;
        final MethodHandle pointRendererSetPointSize;
        final MethodHandle pointRendererSetPositions;
        final MethodHandle pointRendererSetIndices;
        final MethodHandle pointRendererUpdateMeshData;
        final MethodHandle pointRendererGetMeshUpdated;
        final MethodHandle actionInvokeDefault;
        final MethodHandle pointRendererGetPositionsBuffer;
        final MethodHandle floatBufferUpload;

        final MethodHandle materialSetColor3;
        final MethodHandle materialSetColor2;
        final MethodHandle materialSetVector43;
        final MethodHandle materialSetVector42;

        final MethodHandle lineShaderInstanceGetter;
        final MethodHandle lineShaderMethod;
        final MethodHandle pointShaderInstanceGetter;
        final MethodHandle pointShaderMethod;
        final MethodHandle sortingLayerUiGetter;

        Bindings(
                final Class<?> modelingViewClass,
                final Function<Object, Object> modelingViewGetModel,
                final Consumer<Object> viewContextRepaintCanvas,
                final Function<Object, Object> viewContextGetSceneGraph,
                final Function<Object, Object> actionManagerGetViewContext,
                final MethodHandle actionPackMouse,
                final MethodHandle actionPackKey,
                final MethodHandle actionPackIsMouseMoved,
                final MethodHandle actionPackIsMousePressed,
                final MethodHandle actionPackIsMouseDragged,
                final MethodHandle actionPackIsMouseReleased,
                final MethodHandle actionPackCtrl,
                final MethodHandle actionPackAlt,
                final MethodHandle actionPackShift,
                final MethodHandle actionPackPosOnCanvas,
                final MethodHandle keyEventAwt,
                final MethodHandle mouseEventAwt,
                final MethodHandle vec2Ctor,
                final MethodHandle vec2GetX,
                final MethodHandle vec2GetY,
                final MethodHandle vec4Ctor,
                final MethodHandle vec4Set,
                final MethodHandle colorCtor,
                final MethodHandle colorToPremultipliedDefault,
                final MethodHandle entityGetChildren,
                final MethodHandle entityGetRenderer,
                final MethodHandle entitiesAddDefault,
                final MethodHandle entitiesRemove,
                final MethodHandle sceneGraphSetVolatile,
                final MethodHandle simpleLinesEntityCtor,
                final MethodHandle simpleLinesSetup,
                final MethodHandle simplePointsEntityCtor,
                final MethodHandle simplePointsGetPointRenderer,
                final MethodHandle rendererSetOrderInLayer,
                final MethodHandle rendererSetSortingLayer,
                final MethodHandle rendererGetMaterial,
                final MethodHandle pointRendererSetStep,
                final MethodHandle pointRendererSetPointCount,
                final MethodHandle pointRendererSetPointSize,
                final MethodHandle pointRendererSetPositions,
                final MethodHandle pointRendererSetIndices,
                final MethodHandle pointRendererUpdateMeshData,
                final MethodHandle pointRendererGetMeshUpdated,
                final MethodHandle actionInvokeDefault,
                final MethodHandle pointRendererGetPositionsBuffer,
                final MethodHandle floatBufferUpload,
                final MethodHandle materialSetColor3,
                final MethodHandle materialSetColor2,
                final MethodHandle materialSetVector43,
                final MethodHandle materialSetVector42,
                final MethodHandle lineShaderInstanceGetter,
                final MethodHandle lineShaderMethod,
                final MethodHandle pointShaderInstanceGetter,
                final MethodHandle pointShaderMethod,
                final MethodHandle sortingLayerUiGetter) {
            this.modelingViewClass = Objects.requireNonNull(modelingViewClass, "modelingViewClass");
            this.modelingViewGetModel = Objects.requireNonNull(modelingViewGetModel, "modelingViewGetModel");
            this.viewContextRepaintCanvas =
                    Objects.requireNonNull(viewContextRepaintCanvas, "viewContextRepaintCanvas");
            this.viewContextGetSceneGraph =
                    Objects.requireNonNull(viewContextGetSceneGraph, "viewContextGetSceneGraph");
            this.actionManagerGetViewContext =
                    Objects.requireNonNull(actionManagerGetViewContext, "actionManagerGetViewContext");
            this.actionPackMouse = Objects.requireNonNull(actionPackMouse, "actionPackMouse");
            this.actionPackKey = Objects.requireNonNull(actionPackKey, "actionPackKey");
            this.actionPackIsMouseMoved = Objects.requireNonNull(actionPackIsMouseMoved, "actionPackIsMouseMoved");
            this.actionPackIsMousePressed =
                    Objects.requireNonNull(actionPackIsMousePressed, "actionPackIsMousePressed");
            this.actionPackIsMouseDragged =
                    Objects.requireNonNull(actionPackIsMouseDragged, "actionPackIsMouseDragged");
            this.actionPackIsMouseReleased =
                    Objects.requireNonNull(actionPackIsMouseReleased, "actionPackIsMouseReleased");
            this.actionPackCtrl = Objects.requireNonNull(actionPackCtrl, "actionPackCtrl");
            this.actionPackAlt = Objects.requireNonNull(actionPackAlt, "actionPackAlt");
            this.actionPackShift = Objects.requireNonNull(actionPackShift, "actionPackShift");
            this.actionPackPosOnCanvas = Objects.requireNonNull(actionPackPosOnCanvas, "actionPackPosOnCanvas");
            this.keyEventAwt = Objects.requireNonNull(keyEventAwt, "keyEventAwt");
            this.mouseEventAwt = Objects.requireNonNull(mouseEventAwt, "mouseEventAwt");
            this.vec2Ctor = Objects.requireNonNull(vec2Ctor, "vec2Ctor");
            this.vec2GetX = Objects.requireNonNull(vec2GetX, "vec2GetX");
            this.vec2GetY = Objects.requireNonNull(vec2GetY, "vec2GetY");
            this.vec4Ctor = Objects.requireNonNull(vec4Ctor, "vec4Ctor");
            this.vec4Set = Objects.requireNonNull(vec4Set, "vec4Set");
            this.colorCtor = Objects.requireNonNull(colorCtor, "colorCtor");
            this.colorToPremultipliedDefault =
                    Objects.requireNonNull(colorToPremultipliedDefault, "colorToPremultipliedDefault");
            this.entityGetChildren = Objects.requireNonNull(entityGetChildren, "entityGetChildren");
            this.entityGetRenderer = Objects.requireNonNull(entityGetRenderer, "entityGetRenderer");
            this.entitiesAddDefault = Objects.requireNonNull(entitiesAddDefault, "entitiesAddDefault");
            this.entitiesRemove = entitiesRemove;
            this.sceneGraphSetVolatile = Objects.requireNonNull(sceneGraphSetVolatile, "sceneGraphSetVolatile");
            this.simpleLinesEntityCtor = Objects.requireNonNull(simpleLinesEntityCtor, "simpleLinesEntityCtor");
            this.simpleLinesSetup = Objects.requireNonNull(simpleLinesSetup, "simpleLinesSetup");
            this.simplePointsEntityCtor = Objects.requireNonNull(simplePointsEntityCtor, "simplePointsEntityCtor");
            this.simplePointsGetPointRenderer =
                    Objects.requireNonNull(simplePointsGetPointRenderer, "simplePointsGetPointRenderer");
            this.rendererSetOrderInLayer = Objects.requireNonNull(rendererSetOrderInLayer, "rendererSetOrderInLayer");
            this.rendererSetSortingLayer = rendererSetSortingLayer;
            this.rendererGetMaterial = Objects.requireNonNull(rendererGetMaterial, "rendererGetMaterial");
            this.pointRendererSetStep = Objects.requireNonNull(pointRendererSetStep, "pointRendererSetStep");
            this.pointRendererSetPointCount =
                    Objects.requireNonNull(pointRendererSetPointCount, "pointRendererSetPointCount");
            this.pointRendererSetPointSize =
                    Objects.requireNonNull(pointRendererSetPointSize, "pointRendererSetPointSize");
            this.pointRendererSetPositions =
                    Objects.requireNonNull(pointRendererSetPositions, "pointRendererSetPositions");
            this.pointRendererSetIndices = Objects.requireNonNull(pointRendererSetIndices, "pointRendererSetIndices");
            this.pointRendererUpdateMeshData = pointRendererUpdateMeshData;
            this.pointRendererGetMeshUpdated = pointRendererGetMeshUpdated;
            this.actionInvokeDefault = actionInvokeDefault;
            this.pointRendererGetPositionsBuffer = pointRendererGetPositionsBuffer;
            this.floatBufferUpload = floatBufferUpload;
            this.materialSetColor3 = materialSetColor3;
            this.materialSetColor2 = materialSetColor2;
            this.materialSetVector43 = materialSetVector43;
            this.materialSetVector42 = materialSetVector42;
            this.lineShaderInstanceGetter =
                    Objects.requireNonNull(lineShaderInstanceGetter, "lineShaderInstanceGetter");
            this.lineShaderMethod = Objects.requireNonNull(lineShaderMethod, "lineShaderMethod");
            this.pointShaderInstanceGetter =
                    Objects.requireNonNull(pointShaderInstanceGetter, "pointShaderInstanceGetter");
            this.pointShaderMethod = Objects.requireNonNull(pointShaderMethod, "pointShaderMethod");
            this.sortingLayerUiGetter = Objects.requireNonNull(sortingLayerUiGetter, "sortingLayerUiGetter");
        }

        static Bindings from(
                final VerifiedMethodCallSite modelingViewGetModel,
                final VerifiedMethodCallSite viewContextRepaintCanvas,
                final VerifiedMethodCallSite viewContextGetSceneGraph,
                final VerifiedMethodCallSite actionManagerGetViewContext,
                final HostTableHandleBinder binder)
                throws HostHandles.HostMemberRefused {
            return new Bindings(
                    binder.loadClass("modelingView"),
                    modelingViewGetModel::invoke,
                    viewContextRepaintCanvas::invoke,
                    viewContextGetSceneGraph::invoke,
                    actionManagerGetViewContext::invoke,
                    binder.virtual("actionPackMouseMethod", OBJ_TO_OBJ),
                    binder.virtual("actionPackKeyMethod", OBJ_TO_OBJ),
                    binder.virtual("actionPackIsMouseMovedMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackIsMousePressedMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackIsMouseDraggedMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackIsMouseReleasedMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackCtrlMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackAltMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackShiftMethod", OBJ_TO_BOOL),
                    binder.virtual("actionPackPosOnCanvasMethod", OBJ_TO_OBJ),
                    binder.virtual("keyEventAwtMethod", OBJ_TO_OBJ),
                    binder.virtual("mouseEventAwtMethod", OBJ_TO_OBJ),
                    binder.construct("vec2Ctor", MethodType.methodType(Object.class, float.class, float.class)),
                    binder.virtual("vec2GetX", OBJ_TO_FLOAT),
                    binder.virtual("vec2GetY", OBJ_TO_FLOAT),
                    binder.construct("vec4Ctor", ZERO_TO_OBJ),
                    binder.virtual(
                            "vec4SetMethod", MethodType.methodType(void.class, Object.class, int.class, float.class)),
                    binder.construct(
                            "colorCtor",
                            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class)),
                    binder.staticCall(
                            "colorToPremultipliedDefault",
                            MethodType.methodType(
                                    Object.class,
                                    Object.class,
                                    float.class,
                                    float.class,
                                    float.class,
                                    float.class,
                                    int.class,
                                    Object.class)),
                    binder.virtual("entityGetChildren", OBJ_TO_OBJ),
                    binder.virtual("entityGetRenderer", OBJ_TO_OBJ),
                    binder.staticCall(
                            "entitiesAddDefault",
                            MethodType.methodType(
                                    void.class, Object.class, Object.class, int.class, int.class, Object.class)),
                    binder.optionalVirtual(
                            "entitiesRemove", MethodType.methodType(void.class, Object.class, Object.class)),
                    binder.virtual(
                            "sceneGraphSetVolatileMethod",
                            MethodType.methodType(void.class, Object.class, Object.class)),
                    binder.construct(
                            "simpleLinesEntityCtor", MethodType.methodType(Object.class, String.class, Object.class)),
                    binder.virtual(
                            "simpleLinesSetupMethod",
                            MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    ArrayList.class,
                                    Object.class,
                                    float.class,
                                    Object.class,
                                    int.class)),
                    binder.construct(
                            "simplePointsEntityCtor", MethodType.methodType(Object.class, String.class, Object.class)),
                    binder.virtual("simplePointsGetPointRenderer", OBJ_TO_OBJ),
                    binder.virtual(
                            "rendererSetOrderInLayer", MethodType.methodType(void.class, Object.class, int.class)),
                    binder.optionalVirtual(
                            "rendererSetSortingLayer", MethodType.methodType(void.class, Object.class, Object.class)),
                    binder.virtual("rendererGetMaterial", OBJ_TO_OBJ),
                    binder.virtual("pointRendererSetStep", MethodType.methodType(void.class, Object.class, int.class)),
                    binder.virtual(
                            "pointRendererSetPointCount", MethodType.methodType(void.class, Object.class, int.class)),
                    binder.virtual(
                            "pointRendererSetPointSizeMethod",
                            MethodType.methodType(void.class, Object.class, float.class)),
                    binder.virtual(
                            "pointRendererSetPositionsMethod",
                            MethodType.methodType(void.class, Object.class, float[].class)),
                    binder.virtual(
                            "pointRendererSetIndicesMethod",
                            MethodType.methodType(void.class, Object.class, int[].class)),
                    binder.optionalVirtual("pointRendererUpdateMeshDataMethod", OBJ_TO_VOID),
                    binder.optionalVirtual("pointRendererGetMeshUpdated", OBJ_TO_OBJ),
                    binder.optionalStaticCall(
                            "actionInvokeDefault",
                            MethodType.methodType(void.class, Object.class, Object.class, int.class, Object.class)),
                    binder.optionalVirtual("pointRendererGetPositionsBufferMethod", OBJ_TO_OBJ),
                    binder.optionalVirtual("floatBufferUploadMethod", OBJ_TO_INT),
                    binder.optionalVirtual(
                            "materialSetColor3",
                            MethodType.methodType(void.class, Object.class, String.class, Object.class, Integer.class)),
                    binder.optionalVirtual(
                            "materialSetColor2",
                            MethodType.methodType(void.class, Object.class, String.class, Object.class)),
                    binder.optionalVirtual(
                            "materialSetVector43",
                            MethodType.methodType(void.class, Object.class, String.class, Object.class, Integer.class)),
                    binder.optionalVirtual(
                            "materialSetVector42",
                            MethodType.methodType(void.class, Object.class, String.class, Object.class)),
                    binder.getter("lineShaderFieldName", ZERO_TO_OBJ),
                    binder.virtual("lineShaderMethod", OBJ_TO_OBJ),
                    binder.getter("pointShaderInstance", ZERO_TO_OBJ),
                    binder.virtual("pointShaderMethodName", OBJ_TO_OBJ),
                    binder.getter("sortingLayerUiFieldName", ZERO_TO_OBJ));
        }
    }
}
