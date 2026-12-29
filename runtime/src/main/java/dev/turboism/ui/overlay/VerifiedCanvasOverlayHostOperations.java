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
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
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

    private final VerifiedMemberResolver resolver;
    private final ClassLoader hostLoader;
    private final Map<String, String> table;
    private final CanvasOverlayDispatcher dispatcher = new CanvasOverlayDispatcher();

    private final Object renderLock = new Object();
    private final List<Object> lineEntities = new ArrayList<>();
    private final List<Object> pointEntities = new ArrayList<>();
    private volatile Object boundModelingView;
    private volatile List<CanvasOverlayEntry> boundEntries = List.of();
    private volatile HostRegistration activeRegistration;

    private final VerifiedMethodCallSite modelingViewGetModel;
    private final VerifiedMethodCallSite viewContextRepaintCanvas;
    private final VerifiedMethodCallSite viewContextGetSceneGraph;
    private final VerifiedMethodCallSite actionManagerGetViewContext;

    /**
     * Creates a new {@code VerifiedCanvasOverlayHostOperations} bound to a verified host slice.
     *
     * @param resolver verified {@code ui-canvas-overlay} member resolver
     */
    public VerifiedCanvasOverlayHostOperations(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.hostLoader = resolver.hostClassLoader();
        final String cubismVersion = resolver.cubismVersion();
        this.table = ReviewedResourceTable.values(TABLE_NAME, cubismVersion);
        this.modelingViewGetModel = resolver.bind(UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL);
        this.viewContextRepaintCanvas = resolver.bind(UiCanvasOverlayAliases.VIEW_CONTEXT_REPAINT_CANVAS);
        this.viewContextGetSceneGraph = resolver.bind(UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH);
        this.actionManagerGetViewContext = resolver.bind(UiCanvasOverlayAliases.ACTION_MANAGER_GET_VIEW_CONTEXT);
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
                if (boundModelingView != modelingView) {
                    switchedInLock = true;
                    detachSceneEntitiesLocked();
                    boundModelingView = modelingView;
                    if (!lineEntities.isEmpty()) {
                        attachEntityListToView(modelingView, lineEntities);
                    }
                    if (!pointEntities.isEmpty()) {
                        attachEntityListToView(modelingView, pointEntities);
                    }
                }
                renderSceneLocked(modelingView);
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
                final boolean pressed = invokeBoolean(actionPack, tableValue("actionPackIsMousePressedMethod"));
                final boolean dragged = invokeBoolean(actionPack, tableValue("actionPackIsMouseDraggedMethod"));
                final boolean moved = invokeBoolean(actionPack, tableValue("actionPackIsMouseMovedMethod"));
                final boolean released = invokeBoolean(actionPack, tableValue("actionPackIsMouseReleasedMethod"));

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
                final Object keyWrapper = invokeNoArg(actionPack, tableValue("actionPackKeyMethod"));
                if (keyWrapper == null) {
                    return false;
                }
                final Object awtKeyObj = invokeNoArg(keyWrapper, tableValue("keyEventAwtMethod"));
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
        final String expectedBinary = tableValue("modelingViewInternalName").replace('/', '.');
        try {
            final Class<?> modelingViewClass = HostClassCache.load(hostLoader, expectedBinary, false);
            return modelingViewClass.isInstance(viewContext);
        } catch (ClassNotFoundException ignored) {
            return expectedBinary.equals(viewContext.getClass().getName());
        }
    }

    private CanvasPointerEvent buildPointerEvent(final Object actionPack) throws ReflectiveOperationException {
        final Object posVec = invokeNoArg(actionPack, tableValue("actionPackPosOnCanvasMethod"));
        if (posVec == null) {
            return null;
        }
        final float x = readFloatNoArg(posVec, "getX");
        final float y = readFloatNoArg(posVec, "getY");
        final boolean shiftDown = invokeBoolean(actionPack, tableValue("actionPackShiftMethod"));
        final boolean controlDown = invokeBoolean(actionPack, tableValue("actionPackCtrlMethod"));
        final boolean altDown = invokeBoolean(actionPack, tableValue("actionPackAltMethod"));
        final CanvasPointerButton button = readPointerButton(actionPack);
        return new CanvasPointerEvent(new Point2(x, y), button, shiftDown, controlDown, altDown);
    }

    private CanvasPointerButton readPointerButton(final Object actionPack) throws ReflectiveOperationException {
        final Object mouseWrapper = invokeNoArg(actionPack, tableValue("actionPackMouseMethod"));
        if (mouseWrapper == null) {
            return CanvasPointerButton.PRIMARY;
        }
        final Object awtMouseObj = invokeNoArg(mouseWrapper, tableValue("mouseEventAwtMethod"));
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
        final CanvasOverlayScene scene = dispatcher.mergedScene();
        final List<CanvasOverlayScene.LineLayer> lineLayers = scene.lineLayers();
        final List<CanvasOverlayScene.PointLayer> pointLayers = scene.pointLayers();
        final int prevLines = lineEntities.size();
        final int prevPoints = pointEntities.size();
        try {
            ensureSceneEntitiesLocked(lineLayers.size(), pointLayers.size());
            if (lineEntities.size() > prevLines) {
                attachEntityListToView(modelingView, lineEntities.subList(prevLines, lineEntities.size()));
            }
            if (pointEntities.size() > prevPoints) {
                attachEntityListToView(modelingView, pointEntities.subList(prevPoints, pointEntities.size()));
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
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Canvas overlay scene upload failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private void ensureSceneEntitiesLocked(final int lineCount, final int pointCount)
            throws ReflectiveOperationException {
        if (lineEntities.size() < lineCount) {
            final Class<?> linesClass = loadHostClass(tableValue("simpleLinesEntityClassName"));
            final Class<?> shaderClass = loadHostClass(tableValue("shaderClassName"));
            final Object shader = resolveLineShader();
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(linesClass, String.class, shaderClass);
            while (lineEntities.size() < lineCount) {
                final Object entity = HostHandleBinder.newInstance(ctor, LINE_ENTITY_NAME, shader);
                final Object renderer = invokeNoArg(entity, "getRenderer");
                applyOverlaySortingLayer(renderer);
                invokeVoidInt(renderer, "setOrderInLayer", LINE_RENDER_ORDER + lineEntities.size());
                lineEntities.add(entity);
            }
        }
        if (pointEntities.size() < pointCount) {
            final Class<?> pointsClass = loadHostClass(tableValue("simplePointsEntityClassName"));
            final Class<?> shaderClass = loadHostClass(tableValue("shaderClassName"));
            final Object shader = resolvePointShader();
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(pointsClass, String.class, shaderClass);
            while (pointEntities.size() < pointCount) {
                final Object entity = HostHandleBinder.newInstance(ctor, POINT_ENTITY_NAME, shader);
                final Object renderer = invokeNoArg(entity, "getPointRenderer");
                applyOverlaySortingLayer(renderer);
                invokeVoidInt(renderer, "setOrderInLayer", LINE_RENDER_ORDER + lineCount + pointEntities.size() + 1);
                pointEntities.add(entity);
            }
        }
    }

    private void attachEntityListToView(final Object modelingView, final List<Object> entities) {
        if (modelingView == null || entities.isEmpty()) {
            return;
        }
        try {
            final Object model = modelingViewGetModel.invoke(modelingView);
            if (model == null) {
                return;
            }
            final Object children = invokeNoArg(model, "getChildren");
            final Object sceneGraph = viewContextGetSceneGraph.invoke(modelingView);
            final Class<?> entitiesClass = loadHostClass(tableValue("entitiesClassName"));
            final Class<?> entityClass = loadHostClass(tableValue("entityClassName"));
            final Method addDefault = HostHandleBinder.publicMethod(
                    entitiesClass,
                    symbolValue("entities.addDefault"),
                    entitiesClass,
                    entityClass,
                    int.class,
                    int.class,
                    Object.class);
            final Method setVolatile = HostHandleBinder.publicMethod(
                    sceneGraph.getClass(), tableValue("sceneGraphSetVolatileMethod"), entityClass);
            for (final Object entity : entities) {
                HostHandleBinder.invokeMethod(addDefault, null, children, entity, 0, ADD_ENTITY_DEFAULT_MASK, null);
                HostHandleBinder.invokeMethod(setVolatile, sceneGraph, entity);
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
        if (view == null || (lineEntities.isEmpty() && pointEntities.isEmpty())) {
            return;
        }
        try {
            final Object model = modelingViewGetModel.invoke(view);
            if (model == null) {
                return;
            }
            final Object children = invokeNoArg(model, "getChildren");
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

    private void uploadLineLayer(final Object entity, final CanvasOverlayScene.LineLayer layer)
            throws ReflectiveOperationException {
        final Class<?> vecClass = loadHostClass(tableValue("vec2ClassName"));
        final Constructor<?> vecCtor = HostHandleBinder.publicConstructor(vecClass, float.class, float.class);
        final ArrayList<ArrayList<Object>> nativeLines =
                new ArrayList<>(layer.polylines().size());
        for (final List<Point2> polyline : layer.polylines()) {
            final ArrayList<Object> nativeLine = new ArrayList<>(polyline.size());
            for (final Point2 p : polyline) {
                nativeLine.add(HostHandleBinder.newInstance(vecCtor, p.x(), p.y()));
            }
            nativeLines.add(nativeLine);
        }
        final Object color = toNativeColor(layer.color());
        final Object shader = resolveLineShader();
        final Method setupLine = HostHandleBinder.publicMethod(
                entity.getClass(),
                tableValue("simpleLinesSetupMethod"),
                ArrayList.class,
                color.getClass(),
                float.class,
                shader.getClass(),
                int.class);
        HostHandleBinder.invokeMethod(setupLine, entity, nativeLines, color, layer.width(), shader, LINE_DRAW_MODE);
    }

    private void clearLineEntity(final Object entity) throws ReflectiveOperationException {
        final Object color = toNativeColor(new UiColor(0.0F, 0.0F, 0.0F, 0.0F));
        final Object shader = resolveLineShader();
        final Method setupLine = HostHandleBinder.publicMethod(
                entity.getClass(),
                tableValue("simpleLinesSetupMethod"),
                ArrayList.class,
                color.getClass(),
                float.class,
                shader.getClass(),
                int.class);
        HostHandleBinder.invokeMethod(setupLine, entity, new ArrayList<>(), color, 1.0F, shader, LINE_DRAW_MODE);
    }

    private void uploadPointLayer(final Object entity, final CanvasOverlayScene.PointLayer layer)
            throws ReflectiveOperationException {
        final Object renderer = invokeNoArg(entity, "getPointRenderer");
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
        invokeVoidInt(renderer, "setStep", POINT_STEP_2D);
        invokeVoidInt(renderer, "setPointCount", count);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        renderer.getClass(), tableValue("pointRendererSetPointSizeMethod"), float.class),
                renderer,
                (float) layer.pixelSize());
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        renderer.getClass(), tableValue("pointRendererSetPositionsMethod"), float[].class),
                renderer,
                (Object) positions);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        renderer.getClass(), tableValue("pointRendererSetIndicesMethod"), int[].class),
                renderer,
                (Object) indices);
        applyOverlaySortingLayer(renderer);
        refreshPointMeshAndBuffers(renderer);
        applyPointMaterial(renderer, layer.fillColor(), layer.borderColor());
    }

    private void clearPointEntity(final Object entity) throws ReflectiveOperationException {
        final Object renderer = invokeNoArg(entity, "getPointRenderer");
        invokeVoidInt(renderer, "setPointCount", 0);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        renderer.getClass(), tableValue("pointRendererSetPositionsMethod"), float[].class),
                renderer,
                (Object) new float[0]);
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        renderer.getClass(), tableValue("pointRendererSetIndicesMethod"), int[].class),
                renderer,
                (Object) new int[0]);
        refreshPointMeshAndBuffers(renderer);
    }

    private void refreshPointMeshAndBuffers(final Object renderer) throws ReflectiveOperationException {
        final Method updateMeshData = HostHandleBinder.optionalPublicMethod(
                renderer.getClass(), tableValue("pointRendererUpdateMeshDataMethod"));
        if (updateMeshData != null) {
            HostHandleBinder.invokeMethod(updateMeshData, renderer);
        } else {
            final Object meshUpdated = invokeNoArg(renderer, "getMeshUpdated");
            invokeNoArg(meshUpdated, "invoke");
        }
        final Method getPosBuf = HostHandleBinder.optionalPublicMethod(
                renderer.getClass(), tableValue("pointRendererGetPositionsBufferMethod"));
        if (getPosBuf != null) {
            final Object posBuf = HostHandleBinder.invokeMethod(getPosBuf, renderer);
            if (posBuf != null) {
                final Method upload =
                        HostHandleBinder.optionalPublicMethod(posBuf.getClass(), tableValue("floatBufferUploadMethod"));
                if (upload != null) {
                    HostHandleBinder.invokeMethod(upload, posBuf);
                }
            }
        }
    }

    private void applyOverlaySortingLayer(final Object renderer) {
        if (renderer == null) {
            return;
        }
        try {
            final Class<?> layerBase = loadHostClass(symbolValue("sortingLayerClass"));
            final Class<?> uiLayer = HostClassCache.load(hostLoader, tableValue("sortingLayerUiClassName"), true);
            final Object instance = readStaticField(uiLayer, tableValue("sortingLayerUiFieldName"));
            final Method setter = HostHandleBinder.optionalPublicMethod(
                    renderer.getClass(), symbolValue("agRenderer.setSortingLayer"), layerBase);
            if (setter != null) {
                HostHandleBinder.invokeMethod(setter, renderer, instance);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void applyPointMaterial(final Object renderer, final UiColor fillColor, final UiColor borderColor)
            throws ReflectiveOperationException {
        final Object material = invokeNoArg(renderer, symbolValue("aGRenderer.getMaterial"));
        if (material == null) {
            return;
        }
        final Class<?> materialClass = loadHostClass(tableValue("materialClassName"));
        final Class<?> colorClass = loadHostClass(tableValue("colorClassName"));
        final Class<?> vec4Class = loadHostClass(tableValue("vec4ClassName"));
        final Method premultiply = HostHandleBinder.publicMethod(
                colorClass,
                symbolValue("color.toPremultipliedDefault"),
                colorClass,
                float.class,
                float.class,
                float.class,
                float.class,
                int.class,
                Object.class);
        final Object inner = HostHandleBinder.invokeMethod(
                premultiply, null, toNativeColor(fillColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
        final Object outer = HostHandleBinder.invokeMethod(
                premultiply, null, toNativeColor(borderColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
        writeMaterialColor(materialClass, material, colorClass, UNIFORM_INNER_COLOR, inner);
        writeMaterialColor(materialClass, material, colorClass, UNIFORM_OUTER_COLOR, outer);

        final Object steps = HostHandleBinder.newInstance(HostHandleBinder.publicConstructor(vec4Class));
        final Method setComp =
                HostHandleBinder.publicMethod(vec4Class, tableValue("vec4SetMethod"), int.class, float.class);
        HostHandleBinder.invokeMethod(setComp, steps, 0, POINT_STEP_0);
        HostHandleBinder.invokeMethod(setComp, steps, 1, POINT_STEP_1);
        HostHandleBinder.invokeMethod(setComp, steps, 2, POINT_STEP_2);
        HostHandleBinder.invokeMethod(setComp, steps, 3, POINT_STEP_3);
        writeMaterialVector4(materialClass, material, vec4Class, UNIFORM_POINT_STEPS, steps);
    }

    private void writeMaterialColor(
            final Class<?> materialClass,
            final Object material,
            final Class<?> colorClass,
            final String uniformName,
            final Object color)
            throws ReflectiveOperationException {
        final Method threeArg = HostHandleBinder.optionalPublicMethod(
                materialClass, symbolValue("gMaterial.setColor"), String.class, colorClass, Integer.class);
        if (threeArg != null) {
            HostHandleBinder.invokeMethod(threeArg, material, uniformName, color, null);
            return;
        }
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        materialClass, symbolValue("gMaterial.setColor"), String.class, colorClass),
                material,
                uniformName,
                color);
    }

    private void writeMaterialVector4(
            final Class<?> materialClass,
            final Object material,
            final Class<?> vec4Class,
            final String uniformName,
            final Object vector4)
            throws ReflectiveOperationException {
        final Method threeArg = HostHandleBinder.optionalPublicMethod(
                materialClass, symbolValue("gMaterial.setVector4"), String.class, vec4Class, Integer.class);
        if (threeArg != null) {
            HostHandleBinder.invokeMethod(threeArg, material, uniformName, vector4, null);
            return;
        }
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(
                        materialClass, symbolValue("gMaterial.setVector4"), String.class, vec4Class),
                material,
                uniformName,
                vector4);
    }

    private Object resolveLineShader() throws ReflectiveOperationException {
        final Class<?> holder = HostClassCache.load(hostLoader, tableValue("lineShaderClassName"), true);
        final Object instance = readStaticField(holder, tableValue("lineShaderFieldName"));
        return invokeNoArg(instance, symbolValue("linesShaderMethod"));
    }

    private Object resolvePointShader() throws ReflectiveOperationException {
        final Class<?> holder = HostClassCache.load(hostLoader, tableValue("pointShaderClassName"), true);
        final Object instance = readStaticField(holder, symbolValue("defaultColorName"));
        return invokeNoArg(instance, tableValue("pointShaderMethodName"));
    }

    private Object toNativeColor(final UiColor color) throws ReflectiveOperationException {
        final Class<?> colorClass = loadHostClass(tableValue("colorClassName"));
        final Constructor<?> ctor =
                HostHandleBinder.publicConstructor(colorClass, float.class, float.class, float.class, float.class);
        return HostHandleBinder.newInstance(ctor, color.red(), color.green(), color.blue(), color.alpha());
    }

    private Class<?> loadHostClass(final String binaryName) throws ClassNotFoundException {
        return HostClassCache.load(hostLoader, binaryName, false);
    }

    private String tableValue(final String key) {
        final String value = table.get(key);
        if (value == null) {
            throw new IllegalStateException("Missing canvas-overlay table key: " + key);
        }
        return value;
    }

    private String symbolValue(final String key) {
        return ReviewedResourceTable.hostSymbol(key);
    }

    private static Object readStaticField(final Class<?> owner, final String fieldName)
            throws ReflectiveOperationException {
        return HostHandleBinder.readStaticField(owner, fieldName);
    }

    private static Object invokeNoArg(final Object target, final String methodName)
            throws ReflectiveOperationException {
        return HostHandleBinder.invokeMethod(HostHandleBinder.publicMethod(target.getClass(), methodName), target);
    }

    private static boolean invokeBoolean(final Object target, final String methodName)
            throws ReflectiveOperationException {
        final Object result = invokeNoArg(target, methodName);
        return Boolean.TRUE.equals(result);
    }

    private static float readFloatNoArg(final Object target, final String methodName)
            throws ReflectiveOperationException {
        final Object result = invokeNoArg(target, methodName);
        return result instanceof Number number ? number.floatValue() : 0.0F;
    }

    private static void invokeVoidInt(final Object target, final String methodName, final int arg)
            throws ReflectiveOperationException {
        HostHandleBinder.invokeMethod(
                HostHandleBinder.publicMethod(target.getClass(), methodName, int.class), target, arg);
    }
}
