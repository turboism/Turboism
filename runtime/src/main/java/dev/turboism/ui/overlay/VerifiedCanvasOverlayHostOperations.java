package dev.turboism.ui.overlay;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ReviewedResourceTable;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
 * obfuscated host symbols are resolved from {@code canvas-overlay.json} and
 * {@code host-symbols.json} for the verified Cubism version.</p>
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
    private static final int PREMULTIPLY_DEFAULT_MASK = 15;
    private static final float POINT_STEP_0 = 0.0F;
    private static final float POINT_STEP_1 = 0.55F;
    private static final float POINT_STEP_2 = 0.72F;
    private static final float POINT_STEP_3 = 1.0F;
    private static final String UNIFORM_INNER_COLOR = "u_innerColor";
    private static final String UNIFORM_OUTER_COLOR = "u_outerColor";
    private static final String UNIFORM_POINT_STEPS = "u_pointSteps";

    private final ClassLoader hostLoader;
    private final Map<String, String> table;
    private final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();

    private final Object renderLock = new Object();
    private final List<Object> lineEntities = new ArrayList<>();
    private final List<Object> pointEntities = new ArrayList<>();
    private int attachedLineCount;
    private int attachedPointCount;
    private long lastUploadedSceneVersion = Long.MIN_VALUE;
    private volatile Object boundModelingView;
    private volatile List<CanvasOverlayEntry> boundEntries = List.of();
    private volatile HostRegistration activeRegistration;

    private final VerifiedMethodCallSite modelingViewGetModel;
    private final VerifiedMethodCallSite viewContextRepaintCanvas;
    private final VerifiedMethodCallSite viewContextGetSceneGraph;
    private final VerifiedMethodCallSite actionManagerGetViewContext;
    private final CanvasOverlayHostHandles handles;

    private volatile Object cachedLineShaderHolder;
    private volatile Object cachedPointShaderHolder;
    private volatile Object cachedSortingLayerUi;

    /**
     * Creates a new {@code VerifiedCanvasOverlayHostOperations} bound to a verified host slice.
     *
     * @param resolver verified {@code ui-canvas-overlay} member resolver
     */
    public VerifiedCanvasOverlayHostOperations(final VerifiedMemberResolver resolver) {
        final VerifiedMemberResolver verifiedResolver = Objects.requireNonNull(resolver, "resolver");
        this.hostLoader = verifiedResolver.hostClassLoader();
        final String cubismVersion = verifiedResolver.cubismVersion();
        this.table = ReviewedResourceTable.values(TABLE_NAME, cubismVersion);
        this.modelingViewGetModel = verifiedResolver.bind(UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL);
        this.viewContextRepaintCanvas = verifiedResolver.bind(UiCanvasOverlayAliases.VIEW_CONTEXT_REPAINT_CANVAS);
        this.viewContextGetSceneGraph = verifiedResolver.bind(UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH);
        this.actionManagerGetViewContext =
                verifiedResolver.bind(UiCanvasOverlayAliases.ACTION_MANAGER_GET_VIEW_CONTEXT);
        this.handles = CanvasOverlayHostHandles.bind(verifiedResolver, hostLoader, table);
    }

    /** Returns the underlying event-driven dispatcher (package-private for verification). */
    CanvasOverlayDispatcher dispatcher() {
        return dispatcher;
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
            viewContextRepaintCanvas.invoke(view);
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
                pointEntities.clear();
                attachedLineCount = 0;
                attachedPointCount = 0;
                lastUploadedSceneVersion = Long.MIN_VALUE;
                final Object view = boundModelingView;
                boundModelingView = null;
                if (view != null) {
                    try {
                        viewContextRepaintCanvas.invoke(view);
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
                final Object viewContext = actionManagerGetViewContext.invoke(actionManager);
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
                final boolean pressed =
                        (boolean) requireHandle(handles.actionPackIsMousePressed(), "actionPackIsMousePressedMethod")
                                .invokeExact(actionPack);
                final boolean dragged =
                        (boolean) requireHandle(handles.actionPackIsMouseDragged(), "actionPackIsMouseDraggedMethod")
                                .invokeExact(actionPack);
                final boolean moved =
                        (boolean) requireHandle(handles.actionPackIsMouseMoved(), "actionPackIsMouseMovedMethod")
                                .invokeExact(actionPack);
                final boolean released =
                        (boolean) requireHandle(handles.actionPackIsMouseReleased(), "actionPackIsMouseReleasedMethod")
                                .invokeExact(actionPack);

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
                final Object keyWrapper = requireHandle(handles.actionPackKey(), "actionPackKeyMethod")
                        .invokeExact(actionPack);
                if (keyWrapper == null) {
                    return false;
                }
                final Object awtKeyObj = requireHandle(handles.keyEventAwt(), "keyEventAwtMethod")
                        .invokeExact(keyWrapper);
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
        if (viewContext == null) {
            return false;
        }
        final Class<?> modelingViewClass = handles.modelingViewClass();
        if (modelingViewClass != null) {
            return modelingViewClass.isInstance(viewContext);
        }
        return handles.modelingViewBinaryName().equals(viewContext.getClass().getName());
    }

    private CanvasPointerEvent buildPointerEvent(final Object actionPack) throws Throwable {
        final Object posVec = requireHandle(handles.actionPackPosOnCanvas(), "actionPackPosOnCanvasMethod")
                .invokeExact(actionPack);
        if (posVec == null) {
            return null;
        }
        final float x =
                (float) requireHandle(handles.posVecGetX(), "posVec.getX").invokeExact(posVec);
        final float y =
                (float) requireHandle(handles.posVecGetY(), "posVec.getY").invokeExact(posVec);
        final boolean shiftDown = (boolean) requireHandle(handles.actionPackShift(), "actionPackShiftMethod")
                .invokeExact(actionPack);
        final boolean controlDown = (boolean)
                requireHandle(handles.actionPackCtrl(), "actionPackCtrlMethod").invokeExact(actionPack);
        final boolean altDown = (boolean)
                requireHandle(handles.actionPackAlt(), "actionPackAltMethod").invokeExact(actionPack);
        final CanvasPointerButton button = readPointerButton(actionPack);
        return new CanvasPointerEvent(new Point2(x, y), button, shiftDown, controlDown, altDown);
    }

    private CanvasPointerButton readPointerButton(final Object actionPack) throws Throwable {
        final Object mouseWrapper = requireHandle(handles.actionPackMouse(), "actionPackMouseMethod")
                .invokeExact(actionPack);
        if (mouseWrapper == null) {
            return CanvasPointerButton.PRIMARY;
        }
        final Object awtMouseObj =
                requireHandle(handles.mouseEventAwt(), "mouseEventAwtMethod").invokeExact(mouseWrapper);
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
            if (attachedPointCount < pointEntities.size()) {
                if (attachEntityListToView(
                        modelingView, pointEntities.subList(attachedPointCount, pointEntities.size()))) {
                    attachedPointCount = pointEntities.size();
                } else {
                    attached = false;
                }
            }
            for (int i = 0; i < lineEntities.size(); i++) {
                final Object entity = lineEntities.get(i);
                if (i < lineLayers.size()) {
                    uploadLineLayer(entity, lineLayers.get(i));
                } else {
                    clearLineEntity(entity);
                }
            }
            for (int i = 0; i < pointEntities.size(); i++) {
                final Object entity = pointEntities.get(i);
                if (i < pointLayers.size()) {
                    uploadPointLayer(entity, pointLayers.get(i));
                } else {
                    clearPointEntity(entity);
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
            final Object shader = resolveLineShader();
            final MethodHandle ctor = requireHandle(handles.simpleLinesCtor(), "simpleLinesEntityClassName.<init>");
            final MethodHandle getRenderer = requireHandle(handles.simpleLinesGetRenderer(), "getRenderer");
            final MethodHandle setOrder = requireHandle(handles.lineRendererSetOrderInLayer(), "setOrderInLayer");
            while (lineEntities.size() < lineCount) {
                final Object entity = ctor.invokeExact(LINE_ENTITY_NAME, shader);
                final Object renderer = getRenderer.invokeExact(entity);
                applyOverlaySortingLayer(renderer, handles.lineRendererSetSortingLayer());
                setOrder.invokeExact(renderer, LINE_RENDER_ORDER + lineEntities.size());
                lineEntities.add(entity);
            }
        }
        if (pointEntities.size() < pointCount) {
            final Object shader = resolvePointShader();
            final MethodHandle ctor = requireHandle(handles.simplePointsCtor(), "simplePointsEntityClassName.<init>");
            final MethodHandle getPointRenderer =
                    requireHandle(handles.simplePointsGetPointRenderer(), "getPointRenderer");
            final MethodHandle setOrder = requireHandle(handles.pointRendererSetOrderInLayer(), "setOrderInLayer");
            while (pointEntities.size() < pointCount) {
                final Object entity = ctor.invokeExact(POINT_ENTITY_NAME, shader);
                final Object renderer = getPointRenderer.invokeExact(entity);
                applyOverlaySortingLayer(renderer, handles.pointRendererSetSortingLayer());
                setOrder.invokeExact(renderer, LINE_RENDER_ORDER + lineCount + pointEntities.size() + 1);
                pointEntities.add(entity);
            }
        }
    }

    private boolean attachEntityListToView(final Object modelingView, final List<Object> entities) {
        if (entities.isEmpty()) {
            return true;
        }
        if (modelingView == null) {
            return false;
        }
        try {
            final Object model = modelingViewGetModel.invoke(modelingView);
            if (model == null) {
                return false;
            }
            final Object children = requireHandle(handles.modelGetChildren(), "model.getChildren")
                    .invokeExact(model);
            final Object sceneGraph = viewContextGetSceneGraph.invoke(modelingView);
            final MethodHandle addDefault = requireHandle(handles.entitiesAddDefault(), "entities.addDefault");
            final MethodHandle setVolatile =
                    requireHandle(handles.sceneGraphSetVolatile(), "sceneGraphSetVolatileMethod");
            for (final Object entity : entities) {
                addDefault.invokeExact(children, entity, 0, ADD_ENTITY_DEFAULT_MASK, (Object) null);
                setVolatile.invokeExact(sceneGraph, entity);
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
        if (view == null || (lineEntities.isEmpty() && pointEntities.isEmpty())) {
            return;
        }
        try {
            final Object model = modelingViewGetModel.invoke(view);
            if (model == null) {
                return;
            }
            final Object children = requireHandle(handles.modelGetChildren(), "model.getChildren")
                    .invokeExact(model);
            if (children instanceof java.util.Collection<?> collection) {
                for (final Object entity : lineEntities) {
                    collection.remove(entity);
                }
                for (final Object entity : pointEntities) {
                    collection.remove(entity);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void uploadLineLayer(final Object entity, final CanvasOverlayScene.LineLayer layer) throws Throwable {
        final MethodHandle vecCtor = requireHandle(handles.vec2Ctor(), "vec2ClassName.<init>");
        final ArrayList<ArrayList<Object>> nativeLines =
                new ArrayList<>(layer.polylines().size());
        for (final List<Point2> polyline : layer.polylines()) {
            final ArrayList<Object> nativeLine = new ArrayList<>(polyline.size());
            for (final Point2 p : polyline) {
                nativeLine.add(vecCtor.invokeExact(p.x(), p.y()));
            }
            nativeLines.add(nativeLine);
        }
        final Object color = toNativeColor(layer.color());
        final Object shader = resolveLineShader();
        requireHandle(handles.simpleLinesSetup(), "simpleLinesSetupMethod")
                .invokeExact(entity, nativeLines, color, layer.width(), shader, LINE_DRAW_MODE);
    }

    private void clearLineEntity(final Object entity) throws Throwable {
        final Object color = toNativeColor(new UiColor(0.0F, 0.0F, 0.0F, 0.0F));
        final Object shader = resolveLineShader();
        requireHandle(handles.simpleLinesSetup(), "simpleLinesSetupMethod")
                .invokeExact(entity, new ArrayList<>(), color, 1.0F, shader, LINE_DRAW_MODE);
    }

    private void uploadPointLayer(final Object entity, final CanvasOverlayScene.PointLayer layer) throws Throwable {
        final Object renderer = requireHandle(handles.simplePointsGetPointRenderer(), "getPointRenderer")
                .invokeExact(entity);
        final List<Point2> pts = layer.points();
        final int count = pts.size();
        final float[] positions = new float[count * POINT_STEP_2D];
        final int[] indices = new int[count];
        for (int i = 0; i < count; i++) {
            final Point2 p = pts.get(i);
            positions[i * POINT_STEP_2D] = p.x();
            positions[i * POINT_STEP_2D + 1] = p.y();
            indices[i] = i;
        }
        requireHandle(handles.pointRendererSetStep(), "setStep").invokeExact(renderer, POINT_STEP_2D);
        requireHandle(handles.pointRendererSetPointCount(), "setPointCount").invokeExact(renderer, count);
        requireHandle(handles.pointRendererSetPointSize(), "pointRendererSetPointSizeMethod")
                .invokeExact(renderer, (float) layer.pixelSize());
        requireHandle(handles.pointRendererSetPositions(), "pointRendererSetPositionsMethod")
                .invokeExact(renderer, positions);
        requireHandle(handles.pointRendererSetIndices(), "pointRendererSetIndicesMethod")
                .invokeExact(renderer, indices);
        applyOverlaySortingLayer(renderer, handles.pointRendererSetSortingLayer());
        refreshPointMeshAndBuffers(renderer);
        applyPointMaterial(renderer, layer.fillColor(), layer.borderColor());
    }

    private void clearPointEntity(final Object entity) throws Throwable {
        final Object renderer = requireHandle(handles.simplePointsGetPointRenderer(), "getPointRenderer")
                .invokeExact(entity);
        requireHandle(handles.pointRendererSetPointCount(), "setPointCount").invokeExact(renderer, 0);
        requireHandle(handles.pointRendererSetPositions(), "pointRendererSetPositionsMethod")
                .invokeExact(renderer, new float[0]);
        requireHandle(handles.pointRendererSetIndices(), "pointRendererSetIndicesMethod")
                .invokeExact(renderer, new int[0]);
        refreshPointMeshAndBuffers(renderer);
    }

    private void refreshPointMeshAndBuffers(final Object renderer) throws Throwable {
        if (handles.pointRendererUpdateMeshData() != null) {
            handles.pointRendererUpdateMeshData().invokeExact(renderer);
        } else if (handles.pointRendererGetMeshUpdated() != null && handles.meshUpdatedInvoke() != null) {
            final Object meshUpdated = handles.pointRendererGetMeshUpdated().invokeExact(renderer);
            if (meshUpdated != null) {
                handles.meshUpdatedInvoke().invokeExact(meshUpdated);
            }
        }
        if (handles.pointRendererGetPositionsBuffer() != null && handles.floatBufferUpload() != null) {
            final Object posBuf = handles.pointRendererGetPositionsBuffer().invokeExact(renderer);
            if (posBuf != null) {
                handles.floatBufferUpload().invokeExact(posBuf);
            }
        }
    }

    private void applyOverlaySortingLayer(final Object renderer, final MethodHandle setSortingLayer) {
        if (renderer == null || setSortingLayer == null) {
            return;
        }
        try {
            final Object instance = resolveSortingLayerUi();
            if (instance != null) {
                setSortingLayer.invokeExact(renderer, instance);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private Object resolveSortingLayerUi() throws ReflectiveOperationException {
        Object cached = cachedSortingLayerUi;
        if (cached != null) {
            return cached;
        }
        final Class<?> uiLayer = HostClassCache.load(hostLoader, tableValue("sortingLayerUiClassName"), true);
        cached = readStaticField(uiLayer, tableValue("sortingLayerUiFieldName"));
        if (cached != null) {
            cachedSortingLayerUi = cached;
        }
        return cached;
    }

    private void applyPointMaterial(final Object renderer, final UiColor fillColor, final UiColor borderColor)
            throws Throwable {
        final Object material = requireHandle(handles.pointRendererGetMaterial(), "aGRenderer.getMaterial")
                .invokeExact(renderer);
        if (material == null) {
            return;
        }
        final MethodHandle premultiply =
                requireHandle(handles.colorToPremultipliedDefault(), "color.toPremultipliedDefault");
        final Object inner = premultiply.invokeExact(
                toNativeColor(fillColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, (Object) null);
        final Object outer = premultiply.invokeExact(
                toNativeColor(borderColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, (Object) null);
        writeMaterialColor(material, UNIFORM_INNER_COLOR, inner);
        writeMaterialColor(material, UNIFORM_OUTER_COLOR, outer);

        final Object steps =
                requireHandle(handles.vec4Ctor(), "vec4ClassName.<init>").invokeExact();
        final MethodHandle setComp = requireHandle(handles.vec4Set(), "vec4SetMethod");
        setComp.invokeExact(steps, 0, POINT_STEP_0);
        setComp.invokeExact(steps, 1, POINT_STEP_1);
        setComp.invokeExact(steps, 2, POINT_STEP_2);
        setComp.invokeExact(steps, 3, POINT_STEP_3);
        writeMaterialVector4(material, UNIFORM_POINT_STEPS, steps);
    }

    private void writeMaterialColor(final Object material, final String uniformName, final Object color)
            throws Throwable {
        if (handles.materialSetColor3Arg() != null) {
            handles.materialSetColor3Arg().invokeExact(material, uniformName, color, (Integer) null);
            return;
        }
        requireHandle(handles.materialSetColor2Arg(), "gMaterial.setColor").invokeExact(material, uniformName, color);
    }

    private void writeMaterialVector4(final Object material, final String uniformName, final Object vector4)
            throws Throwable {
        if (handles.materialSetVector43Arg() != null) {
            handles.materialSetVector43Arg().invokeExact(material, uniformName, vector4, (Integer) null);
            return;
        }
        requireHandle(handles.materialSetVector42Arg(), "gMaterial.setVector4")
                .invokeExact(material, uniformName, vector4);
    }

    private Object resolveLineShader() throws Throwable {
        Object holder = cachedLineShaderHolder;
        if (holder == null) {
            final Class<?> holderClass = HostClassCache.load(hostLoader, tableValue("lineShaderClassName"), true);
            holder = readStaticField(holderClass, tableValue("lineShaderFieldName"));
            cachedLineShaderHolder = holder;
        }
        return requireHandle(handles.lineShaderMethod(), "linesShaderMethod").invokeExact(holder);
    }

    private Object resolvePointShader() throws Throwable {
        Object holder = cachedPointShaderHolder;
        if (holder == null) {
            final Class<?> holderClass = HostClassCache.load(hostLoader, tableValue("pointShaderClassName"), true);
            holder = readStaticField(holderClass, symbolValue("defaultColorName"));
            cachedPointShaderHolder = holder;
        }
        return requireHandle(handles.pointShaderMethod(), "pointShaderMethodName")
                .invokeExact(holder);
    }

    private Object toNativeColor(final UiColor color) throws Throwable {
        return requireHandle(handles.colorCtor(), "colorClassName.<init>")
                .invokeExact(color.red(), color.green(), color.blue(), color.alpha());
    }

    private static MethodHandle requireHandle(final MethodHandle handle, final String label)
            throws NoSuchMethodException {
        return CanvasOverlayHostHandles.requireHandle(handle, label);
    }

    private String tableValue(final String key) {
        return CanvasOverlayHostHandles.tableValue(table, key);
    }

    private String symbolValue(final String key) {
        return CanvasOverlayHostHandles.symbolValue(key);
    }

    private static Object readStaticField(final Class<?> owner, final String fieldName)
            throws ReflectiveOperationException {
        return HostHandleBinder.readStaticField(owner, fieldName);
    }
}
