package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.adapter.cubism.temporarydeform.TemporaryDeformHostBindings.*;
import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformCursor;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformPointerEvent;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformRenderScene;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformSession;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformTool;
import dev.turboism.sdk.ui.appearance.UiColor;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Dynamic proxy adapting Cubism's {@code ITemporaryHandler} contract to one
 * {@link TemporaryDeformTool} / {@link TemporaryDeformSession}.
 */
final class NativeTemporaryDeformHandlerAdapter {
    /** Host proxy method names loaded once from the reviewed host-symbols table. */
    private static final String HOST_PROXY_METHOD_A = hostSymbol("proxyMethodA");

    private static final String HOST_PROXY_METHOD_B = hostSymbol("proxyMethodB");
    private static final String HOST_PROXY_METHOD_C = hostSymbol("proxyMethodC");
    private static final String HOST_PROXY_METHOD_D = hostSymbol("proxyMethodD");
    private static final String ACTION_CONTEXT_CLASS = hostSymbol("actionContextClass");
    private static final String MODELING_VIEW_CLASS = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    private static final String LOG_COMPONENT = "temporary-deform";

    private static final String LINE_ENTITY_NAME = "TurboismTemporaryDeformLines";
    private static final String POINT_ENTITY_NAME = "TurboismTemporaryDeformPoints";
    private static final String UNIFORM_INNER_COLOR = "innerColor";
    private static final String UNIFORM_OUTER_COLOR = "outerColor";
    private static final String UNIFORM_POINT_STEPS = "pointSteps";

    private static final MethodType MT_CREATE_KEYFORM_UNDO =
            MethodType.methodType(Object.class, Object.class, String.class, int.class, Object.class);
    private static final MethodType MT_MODIFY_TARGET_INVOKE =
            MethodType.methodType(void.class, Object.class, Object.class, Object.class, List.class);
    private static final MethodType MT_COMMIT_UNDO = MethodType.methodType(
            void.class, Object.class, boolean.class, boolean.class, Object.class, int.class, Object.class);
    private static final MethodType MT_ADD_ENTITY_DEFAULT =
            MethodType.methodType(void.class, Object.class, Object.class, int.class, int.class, Object.class);
    private static final MethodType MT_SETUP_LINES = MethodType.methodType(
            void.class, Object.class, ArrayList.class, Object.class, float.class, Object.class, int.class);
    private static final MethodType MT_PREMULTIPLY = MethodType.methodType(
            Object.class, Object.class, float.class, float.class, float.class, float.class, int.class, Object.class);
    private static final MethodType MT_MAT_SET_3 =
            MethodType.methodType(void.class, Object.class, String.class, Object.class, Integer.class);
    private static final MethodType MT_MAT_SET_2 =
            MethodType.methodType(void.class, Object.class, String.class, Object.class);

    private static final int LINE_RENDER_ORDER = 1000;
    private static final int LINE_DRAW_MODE = 2;
    private static final int POINT_STEP_2D = 2;
    private static final int CREATE_UNDO_DEFAULT_MASK = 1;
    private static final int REFRESH_ACTION_DEFAULT_MASK = 3;
    private static final int ADD_ENTITY_DEFAULT_MASK = 2;
    private static final int PREMULTIPLY_DEFAULT_MASK = 15;
    private static final float POINT_STEP_0 = 0.5F;
    private static final float POINT_STEP_1 = 0.45F;
    private static final float POINT_STEP_2 = 0.25F;
    private static final float POINT_STEP_3 = 0.2F;

    private final TemporaryDeformHostProfile profile;
    private final ClassLoader hostLoader;
    private final HostClassCache classes;
    private final TemporaryDeformHostBindings bindings;
    private final TemporaryDeformTool tool;
    private final Runnable refreshToolDetailsCallback;
    private final Runnable requestRepaintCallback;
    private final Runnable unbindCallback;
    private final Object handlerProxy;

    private final List<Object> lineEntities = new ArrayList<>();
    private final List<Object> pointEntities = new ArrayList<>();

    private TemporaryDeformSession session;
    private List<NativeTemporaryDeformTarget> allTargets = List.of();
    private List<NativeWarpDeformerTargetAdapter> warpTargets = List.of();
    private Object boundModelingView;
    private boolean disposed;
    private boolean dragActive;

    NativeTemporaryDeformHandlerAdapter(
            final TemporaryDeformHostProfile profile,
            final ClassLoader hostLoader,
            final TemporaryDeformTool tool,
            final Runnable refreshToolDetailsCallback,
            final Runnable requestRepaintCallback,
            final Runnable unbindCallback)
            throws ClassNotFoundException {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
        this.classes = new HostClassCache(this.hostLoader);
        this.bindings = TemporaryDeformHostBindings.forProfile(this.profile, this.hostLoader);
        this.tool = Objects.requireNonNull(tool, "tool");
        this.refreshToolDetailsCallback = Objects.requireNonNull(refreshToolDetailsCallback, "refreshToolDetails");
        this.requestRepaintCallback = Objects.requireNonNull(requestRepaintCallback, "requestRepaint");
        this.unbindCallback = Objects.requireNonNull(unbindCallback, "unbind");

        final Class<?> iface;
        try {
            iface = bindings.loadClass("temporaryHandlerInterface");
        } catch (HostHandles.HostMemberRefused refused) {
            final ClassNotFoundException cnfe = new ClassNotFoundException(
                    profile.handlerInterfaceInternalName().replace('/', '.'), refused);
            throw cnfe;
        }
        this.handlerProxy = Proxy.newProxyInstance(hostLoader, new Class<?>[] {iface}, this::dispatchProxyCall);
    }

    /** Returns the host-loader {@code ITemporaryHandler} proxy object. */
    Object hostProxy() {
        return handlerProxy;
    }

    /** Returns the active plugin session if initialized. */
    TemporaryDeformSession session() {
        return session;
    }

    /** Propagates a Tool Details option change into both the tool and active session. */
    void notifyOptionChanged(final String optionId, final String value) {
        if (disposed) {
            return;
        }
        try {
            tool.onOptionChanged(optionId, value);
            if (session != null) {
                session.onOptionChanged(optionId, value);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Option update failed safely: " + failure.getClass().getSimpleName());
        }
    }

    /** Detaches native GL entities and terminates the active plugin session cleanly. */
    void deactivate() {
        if (disposed) {
            return;
        }
        disposed = true;
        dragActive = false;
        detachSceneEntities();
        for (final NativeTemporaryDeformTarget target : allTargets) {
            target.clearStrokeBaseline();
        }
        if (session != null) {
            try {
                session.deactivate();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.warn(
                        LOG_COMPONENT,
                        "Session deactivate failed safely: "
                                + failure.getClass().getSimpleName());
            }
            session = null;
        }
        allTargets = List.of();
        warpTargets = List.of();
        lineEntities.clear();
        pointEntities.clear();
        boundModelingView = null;
    }

    private Object dispatchProxyCall(final Object proxy, final Method method, final Object[] args) throws Throwable {
        final String name = method.getName();
        final int paramCount = method.getParameterCount();
        if ("equals".equals(name) && paramCount == 1) {
            return proxy == args[0];
        }
        if ("hashCode".equals(name) && paramCount == 0) {
            return System.identityHashCode(proxy);
        }
        if ("toString".equals(name) && paramCount == 0) {
            return "TurboismTemporaryDeformHandler(" + tool.id() + ")";
        }
        if (profile.hasHandlerTypeMethod() && HOST_PROXY_METHOD_D.equals(name) && paramCount == 0) {
            return resolveWarpHandlerType();
        }
        if (disposed) {
            return HOST_PROXY_METHOD_D.equals(name) && paramCount == 2
                    ? resolveNativeCursor(TemporaryDeformCursor.DEFAULT)
                    : null;
        }
        if (HOST_PROXY_METHOD_A.equals(name) && paramCount == 1) {
            final Class<?> paramType = method.getParameterTypes()[0];
            if (ACTION_CONTEXT_CLASS.equals(paramType.getName())) {
                initializeSession(args[0]);
                return null;
            }
            if (MODELING_VIEW_CLASS.equals(paramType.getName())) {
                attachToModelingView(args[0]);
                return null;
            }
            return null;
        }
        if (HOST_PROXY_METHOD_A.equals(name) && paramCount == 5) {
            initializeSession(args[0]);
            return null;
        }
        if (HOST_PROXY_METHOD_A.equals(name) && paramCount == 3 && method.getParameterTypes()[0] == float.class) {
            final float scale = ((Number) args[0]).floatValue();
            final boolean valid = Boolean.TRUE.equals(args[2]);
            renderScene(scale, valid);
            return null;
        }
        if (HOST_PROXY_METHOD_D.equals(name) && paramCount == 2) {
            return handleHover(args[0], args[1]);
        }
        if (HOST_PROXY_METHOD_A.equals(name) && paramCount == 2) {
            handlePress(args[0], args[1]);
            return null;
        }
        if (HOST_PROXY_METHOD_B.equals(name) && paramCount == 2) {
            handleDrag(args[0], args[1]);
            return null;
        }
        if (HOST_PROXY_METHOD_C.equals(name) && paramCount == 2) {
            handleRelease(args[0], args[1]);
            return null;
        }
        return null;
    }

    private void initializeSession(final Object actionContext) {
        try {
            if (actionContext == null) {
                return;
            }
            final Class<?> contextClass = actionContext.getClass();
            final Object model =
                    invoke1(bindings.virtual(contextClass, "actionContextGetModel", MT_OBJ_TO_OBJ), actionContext);
            final Object modelingView = invoke1(
                    bindings.virtual(contextClass, "actionContextGetModelingView", MT_OBJ_TO_OBJ), actionContext);
            boundModelingView = modelingView;
            final int editLevel = readEditLevel(modelingView);
            final Object selectedObj = invoke1(
                    bindings.virtual(contextClass, "actionContextGetSelectedObjects", MT_OBJ_TO_OBJ), actionContext);
            final List<NativeTemporaryDeformTarget> capturedAll = new ArrayList<>();
            final List<NativeWarpDeformerTargetAdapter> capturedWarps = new ArrayList<>();
            if (selectedObj instanceof Iterable<?> iterable) {
                final Class<?> warpClass = bindings.optionalClass("warpDeformer");
                final Class<?> artMeshClass = bindings.optionalClass("artMesh");
                final Class<?> rotationClass = bindings.optionalClass("rotationDeformer");
                for (final Object obj : iterable) {
                    if (warpClass != null && warpClass.isInstance(obj)) {
                        final NativeWarpDeformerTargetAdapter adapter = new NativeWarpDeformerTargetAdapter(
                                obj,
                                model,
                                editLevel,
                                hostLoader,
                                classes,
                                bindings,
                                profile.bezierCacheKeyClassName());
                        adapter.setActionContext(actionContext);
                        capturedAll.add(adapter);
                        capturedWarps.add(adapter);
                    } else if (artMeshClass != null && artMeshClass.isInstance(obj)) {
                        final NativeArtMeshTargetAdapter adapter =
                                new NativeArtMeshTargetAdapter(obj, model, editLevel, hostLoader, bindings);
                        adapter.setActionContext(actionContext);
                        capturedAll.add(adapter);
                    } else if (rotationClass != null && rotationClass.isInstance(obj)) {
                        final NativeRotationDeformerTargetAdapter adapter =
                                new NativeRotationDeformerTargetAdapter(obj, model, editLevel, hostLoader, bindings);
                        adapter.setActionContext(actionContext);
                        capturedAll.add(adapter);
                    }
                }
            }
            this.allTargets = List.copyOf(capturedAll);
            this.warpTargets = List.copyOf(capturedWarps);
            final TemporaryDeformContext sdkContext = new TemporaryDeformContext() {
                @Override
                public List<WarpDeformerTarget> selectedWarpDeformers() {
                    if (disposed) {
                        throw new IllegalStateException("temporary deform session is inactive");
                    }
                    return List.copyOf(warpTargets);
                }

                @Override
                public List<DeformTarget> selectedTargets() {
                    if (disposed) {
                        throw new IllegalStateException("temporary deform session is inactive");
                    }
                    return allTargets.stream()
                            .map(NativeTemporaryDeformTarget::asSdkTarget)
                            .toList();
                }

                @Override
                public void refreshToolDetails() {
                    if (disposed) {
                        return;
                    }
                    refreshToolDetailsCallback.run();
                }

                @Override
                public void requestRepaint() {
                    if (disposed) {
                        return;
                    }
                    requestRepaintCallback.run();
                }

                @Override
                public void unbind() {
                    unbindCallback.run();
                }
            };
            this.session = Objects.requireNonNull(tool.createSession(sdkContext), "tool.createSession()");
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Session initialization failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private void attachToModelingView(final Object modelingView) {
        if (modelingView == null) {
            return;
        }
        boundModelingView = modelingView;
        ensureSceneEntities(1, 1);
        attachEntityListToView(modelingView, lineEntities);
        attachEntityListToView(modelingView, pointEntities);
    }

    private Object handleHover(final Object posVec, final Object actionContext) {
        TemporaryDeformCursor cursor = TemporaryDeformCursor.DEFAULT;
        if (session != null && posVec != null && actionContext != null) {
            try {
                final TemporaryDeformPointerEvent event = buildPointerEvent(posVec, actionContext);
                cursor = Objects.requireNonNull(session.onPointerHover(event), "onPointerHover");
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                RuntimeDiagnostics.warn(
                        LOG_COMPONENT, "Hover callback failed safely: " + formatFailureSummary(failure));
            }
        }
        return resolveNativeCursor(cursor);
    }

    private void handlePress(final Object posVec, final Object actionContext) {
        if (session == null || posVec == null || actionContext == null) {
            return;
        }
        try {
            beginNativeUndoStroke(actionContext);
            for (final NativeTemporaryDeformTarget target : allTargets) {
                target.setActionContext(actionContext);
                target.snapshotStrokeBaseline();
            }
            dragActive = true;
            session.onPointerPress(buildPointerEvent(posVec, actionContext));
            notifyLiveUpdate(actionContext);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(LOG_COMPONENT, "Press callback failed safely: " + formatFailureSummary(failure));
        }
    }

    private void handleDrag(final Object posVec, final Object actionContext) {
        if (session == null || !dragActive || posVec == null || actionContext == null) {
            return;
        }
        try {
            for (final NativeTemporaryDeformTarget target : allTargets) {
                target.setActionContext(actionContext);
            }
            session.onPointerDrag(buildPointerEvent(posVec, actionContext));
            notifyLiveUpdate(actionContext);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(LOG_COMPONENT, "Drag callback failed safely: " + formatFailureSummary(failure));
        }
    }

    private void handleRelease(final Object posVec, final Object actionContext) {
        if (session == null || posVec == null || actionContext == null) {
            dragActive = false;
            return;
        }
        try {
            for (final NativeTemporaryDeformTarget target : allTargets) {
                target.setActionContext(actionContext);
            }
            if (dragActive) {
                session.onPointerRelease(buildPointerEvent(posVec, actionContext));
            }
            finishNativeUndoStroke(actionContext);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(LOG_COMPONENT, "Release callback failed safely: " + formatFailureSummary(failure));
        } finally {
            dragActive = false;
            for (final NativeTemporaryDeformTarget target : allTargets) {
                target.clearStrokeBaseline();
            }
        }
    }

    private static String formatFailureSummary(final Throwable failure) {
        final Throwable cause = failure.getCause();
        if (cause == null || cause == failure) {
            return failure.getClass().getSimpleName();
        }
        final String causeType = cause.getClass().getSimpleName();
        final String causeMessage = cause.getMessage();
        return failure.getClass().getSimpleName()
                + " <- "
                + (causeMessage != null && !causeMessage.isBlank() ? causeType + ": " + causeMessage : causeType);
    }

    private void renderScene(final float cameraScale, final boolean valid) {
        final TemporaryDeformRenderScene scene = resolveRenderScene(cameraScale, valid);
        final List<TemporaryDeformRenderScene.LineLayer> lineLayers = scene.lineLayers();
        final List<TemporaryDeformRenderScene.PointLayer> pointLayers = scene.pointLayers();
        final int prevLines = lineEntities.size();
        final int prevPoints = pointEntities.size();
        try {
            ensureSceneEntities(lineLayers.size(), pointLayers.size());
            if (boundModelingView != null && lineEntities.size() > prevLines) {
                attachEntityListToView(boundModelingView, lineEntities.subList(prevLines, lineEntities.size()));
            }
            if (boundModelingView != null && pointEntities.size() > prevPoints) {
                attachEntityListToView(boundModelingView, pointEntities.subList(prevPoints, pointEntities.size()));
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
                    "Scene upload failed safely: " + failure.getClass().getSimpleName());
        }
    }

    private TemporaryDeformRenderScene resolveRenderScene(final float cameraScale, final boolean valid) {
        if (session == null || disposed) {
            return TemporaryDeformRenderScene.EMPTY;
        }
        try {
            final TemporaryDeformRenderScene rendered = session.render(cameraScale, valid);
            return rendered != null ? rendered : TemporaryDeformRenderScene.EMPTY;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Session render failed safely: " + failure.getClass().getSimpleName());
            return TemporaryDeformRenderScene.EMPTY;
        }
    }

    private TemporaryDeformPointerEvent buildPointerEvent(final Object posVec, final Object actionContext)
            throws ReflectiveOperationException {
        final Class<?> vecClass = posVec.getClass();
        final Class<?> contextClass = actionContext.getClass();
        final float x = invokeFloat1(bindings.virtual(vecClass, "vec2GetX", MT_OBJ_TO_FLOAT), posVec);
        final float y = invokeFloat1(bindings.virtual(vecClass, "vec2GetY", MT_OBJ_TO_FLOAT), posVec);
        final float hitRadius =
                invokeFloat1(bindings.virtual(contextClass, "hitRadiusMethodName", MT_OBJ_TO_FLOAT), actionContext);
        final boolean shiftDown =
                invokeBool1(bindings.virtual(contextClass, "shiftMethodName", MT_OBJ_TO_BOOL), actionContext);
        final boolean controlDown =
                invokeBool1(bindings.virtual(contextClass, "ctrlMethodName", MT_OBJ_TO_BOOL), actionContext);
        return new TemporaryDeformPointerEvent(x, y, hitRadius, shiftDown, controlDown, false);
    }

    private void beginNativeUndoStroke(final Object actionContext) throws ReflectiveOperationException {
        final Class<?> contextClass = actionContext.getClass();
        final Object groupUndo = invoke2(
                bindings.virtual(contextClass, "actionBaseBeginUndoGroup", MT_OBJ_OBJ_TO_OBJ),
                actionContext,
                tool.label());
        if (groupUndo == null) {
            return;
        }
        final Object model =
                invoke1(bindings.virtual(contextClass, "actionContextGetModel", MT_OBJ_TO_OBJ), actionContext);
        final MethodHandle createKeyformUndo =
                bindings.staticCall("controllableHandlerCreateKeyformUndo", MT_CREATE_KEYFORM_UNDO);
        final MethodHandle plusAssign =
                bindings.virtual(groupUndo.getClass(), "groupUndoPlusAssign", MT_OBJ_OBJ_TO_VOID);
        for (final NativeTemporaryDeformTarget target : allTargets) {
            final Object source = target.source();
            final Object handler =
                    invoke1(bindings.virtual(source.getClass(), "controllableSourceGetHandler", MT_OBJ_TO_OBJ), source);
            final Object undoEdit = invoke(createKeyformUndo, handler, null, CREATE_UNDO_DEFAULT_MASK, null);
            if (undoEdit != null) {
                invokeVoid2(plusAssign, groupUndo, undoEdit);
            }
        }
        final Object drawables =
                invoke1(bindings.virtual(contextClass, "actionContextGetDrawables", MT_OBJ_TO_OBJ), actionContext);
        if (drawables instanceof Iterable<?> iterable && model != null) {
            final List<Object> guids = new ArrayList<>();
            for (final Object drawable : iterable) {
                if (drawable != null) {
                    guids.add(
                            invoke1(bindings.virtual(drawable.getClass(), "drawableGetGuid", MT_OBJ_TO_OBJ), drawable));
                }
            }
            if (!guids.isEmpty()) {
                final Object instance = invoke0(bindings.getter("modifyTargetInstance", MT_VOID_TO_OBJ));
                final MethodHandle invokeModify =
                        bindings.virtual(instance.getClass(), "modifyTargetInvoke", MT_MODIFY_TARGET_INVOKE);
                invoke(invokeModify, instance, actionContext, model, guids);
            }
        }
    }

    private void notifyLiveUpdate(final Object actionContext) throws ReflectiveOperationException {
        final Object view = invoke1(
                bindings.virtual(actionContext.getClass(), "actionContextGetModelingView", MT_OBJ_TO_OBJ),
                actionContext);
        final Object pack =
                invoke1(bindings.virtual(view.getClass(), "viewContextGetCompletePack", MT_OBJ_TO_OBJ), view);
        invokeObjBool(
                bindings.virtual(pack.getClass(), "completePackUpdateParameter", MT_OBJ_BOOL_TO_VOID), pack, false);
        requestRepaintCallback.run();
    }

    private void finishNativeUndoStroke(final Object actionContext) throws ReflectiveOperationException {
        final MethodHandle commit = bindings.staticCall("actionBaseCommitUndo", MT_COMMIT_UNDO);
        invoke(commit, actionContext, false, false, null, REFRESH_ACTION_DEFAULT_MASK, null);
    }

    private void ensureSceneEntities(final int lineCount, final int pointCount) {
        try {
            if (lineEntities.size() < lineCount) {
                final Object shader = resolveLineShader();
                final MethodHandle ctor = bindings.construct("simpleLinesEntityCtor", MT_OBJ_OBJ_TO_OBJ);
                while (lineEntities.size() < lineCount) {
                    final Object entity = invoke2(ctor, LINE_ENTITY_NAME, shader);
                    final Object renderer =
                            invoke1(bindings.virtual(entity.getClass(), "entityGetRenderer", MT_OBJ_TO_OBJ), entity);
                    applyOverlaySortingLayer(renderer);
                    invokeObjInt(
                            bindings.virtual(renderer.getClass(), "rendererSetOrderInLayer", MT_OBJ_INT_TO_VOID),
                            renderer,
                            LINE_RENDER_ORDER + lineEntities.size());
                    lineEntities.add(entity);
                }
            }
            if (pointEntities.size() < pointCount) {
                final Object shader = resolvePointShader();
                final MethodHandle ctor = bindings.construct("simplePointsEntityCtor", MT_OBJ_OBJ_TO_OBJ);
                while (pointEntities.size() < pointCount) {
                    final Object entity = invoke2(ctor, POINT_ENTITY_NAME, shader);
                    final Object renderer = invoke1(
                            bindings.virtual(entity.getClass(), "simplePointsEntityGetRenderer", MT_OBJ_TO_OBJ),
                            entity);
                    invokeObjInt(
                            bindings.virtual(renderer.getClass(), "rendererSetOrderInLayer", MT_OBJ_INT_TO_VOID),
                            renderer,
                            LINE_RENDER_ORDER + lineCount + pointEntities.size() + 1);
                    pointEntities.add(entity);
                }
            }
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("failed to allocate overlay GL entities", failure);
        }
    }

    private void attachEntityListToView(final Object modelingView, final List<Object> entities) {
        if (modelingView == null || entities.isEmpty()) {
            return;
        }
        try {
            final Class<?> viewClass = modelingView.getClass();
            final Object model =
                    invoke1(bindings.virtual(viewClass, "modelingViewGetModel", MT_OBJ_TO_OBJ), modelingView);
            final Object children =
                    invoke1(bindings.virtual(model.getClass(), "entityGetChildren", MT_OBJ_TO_OBJ), model);
            final Object sceneGraph =
                    invoke1(bindings.virtual(viewClass, "viewContextGetSceneGraph", MT_OBJ_TO_OBJ), modelingView);
            final MethodHandle addDefault = bindings.staticCall("entitiesAddDefault", MT_ADD_ENTITY_DEFAULT);
            final MethodHandle setVolatile =
                    bindings.virtual(sceneGraph.getClass(), "sceneGraphSetVolatile", MT_OBJ_OBJ_TO_VOID);
            for (final Object entity : entities) {
                invoke(addDefault, children, entity, 0, ADD_ENTITY_DEFAULT_MASK, null);
                invokeVoid2(setVolatile, sceneGraph, entity);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Failed attaching GL entity cleanly: " + failure.getClass().getSimpleName());
        }
    }

    private void detachSceneEntities() {
        if (boundModelingView == null) {
            return;
        }
        try {
            final Object model = invoke1(
                    bindings.virtual(boundModelingView.getClass(), "modelingViewGetModel", MT_OBJ_TO_OBJ),
                    boundModelingView);
            final Object children =
                    invoke1(bindings.virtual(model.getClass(), "entityGetChildren", MT_OBJ_TO_OBJ), model);
            final MethodHandle removeMethod =
                    bindings.virtual(children.getClass(), "entitiesRemove", MT_OBJ_OBJ_TO_VOID);
            for (final Object entity : lineEntities) {
                invokeVoid2(removeMethod, children, entity);
            }
            for (final Object entity : pointEntities) {
                invokeVoid2(removeMethod, children, entity);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void uploadLineLayer(final Object entity, final TemporaryDeformRenderScene.LineLayer layer)
            throws ReflectiveOperationException {
        final MethodHandle vecCtor = bindings.construct("vec2CtorFloats", MT_FLOAT2_TO_OBJ);
        final ArrayList<ArrayList<Object>> nativeLines =
                new ArrayList<>(layer.polylines().size());
        for (final List<Point2> polyline : layer.polylines()) {
            final ArrayList<Object> nativeLine = new ArrayList<>(polyline.size());
            for (final Point2 p : polyline) {
                nativeLine.add(invokeFloat2(vecCtor, p.x(), p.y()));
            }
            nativeLines.add(nativeLine);
        }
        final Object color = toNativeColor(layer.color());
        final Object shader = resolveLineShader();
        final MethodHandle setupLines = bindings.virtual(entity.getClass(), "simpleLinesEntitySetup", MT_SETUP_LINES);
        invoke(setupLines, entity, nativeLines, color, layer.width(), shader, LINE_DRAW_MODE);
    }

    private void clearLineEntity(final Object entity) throws ReflectiveOperationException {
        final Object color = toNativeColor(new UiColor(0.0F, 0.0F, 0.0F, 0.0F));
        final Object shader = resolveLineShader();
        final MethodHandle setupLines = bindings.virtual(entity.getClass(), "simpleLinesEntitySetup", MT_SETUP_LINES);
        invoke(setupLines, entity, new ArrayList<>(), color, 1.0F, shader, LINE_DRAW_MODE);
    }

    private void uploadPointLayer(final Object entity, final TemporaryDeformRenderScene.PointLayer layer)
            throws ReflectiveOperationException {
        final Object renderer =
                invoke1(bindings.virtual(entity.getClass(), "simplePointsEntityGetRenderer", MT_OBJ_TO_OBJ), entity);
        final Class<?> rendererClass = renderer.getClass();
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
        invokeObjInt(
                bindings.virtual(rendererClass, "pointRendererSetStep", MT_OBJ_INT_TO_VOID), renderer, POINT_STEP_2D);
        invokeObjInt(
                bindings.virtual(rendererClass, "pointRendererSetPointCount", MT_OBJ_INT_TO_VOID), renderer, count);
        invokeObjFloat(
                bindings.virtual(rendererClass, "pointRendererSetPointSize", MT_OBJ_FLOAT_TO_VOID), renderer, (float)
                        layer.pixelSize());
        invokeVoid2(
                bindings.virtual(rendererClass, "pointRendererSetPositions", MT_OBJ_OBJ_TO_VOID), renderer, positions);
        invokeVoid2(bindings.virtual(rendererClass, "pointRendererSetIndices", MT_OBJ_OBJ_TO_VOID), renderer, indices);
        applyOverlaySortingLayer(renderer);
        refreshPointMeshAndBuffers(renderer);
        applyPointMaterial(renderer, layer.fillColor(), layer.borderColor());
    }

    private void clearPointEntity(final Object entity) throws ReflectiveOperationException {
        final Object renderer =
                invoke1(bindings.virtual(entity.getClass(), "simplePointsEntityGetRenderer", MT_OBJ_TO_OBJ), entity);
        final Class<?> rendererClass = renderer.getClass();
        invokeObjInt(bindings.virtual(rendererClass, "pointRendererSetPointCount", MT_OBJ_INT_TO_VOID), renderer, 0);
        invokeVoid2(
                bindings.virtual(rendererClass, "pointRendererSetPositions", MT_OBJ_OBJ_TO_VOID),
                renderer,
                new float[0]);
        invokeVoid2(
                bindings.virtual(rendererClass, "pointRendererSetIndices", MT_OBJ_OBJ_TO_VOID), renderer, new int[0]);
        refreshPointMeshAndBuffers(renderer);
    }

    private void applyOverlaySortingLayer(final Object renderer) {
        if (renderer == null) {
            return;
        }
        try {
            final MethodHandle setter =
                    bindings.optionalVirtual(renderer.getClass(), "rendererSetSortingLayer", MT_OBJ_OBJ_TO_VOID);
            if (setter == null) {
                return;
            }
            final Object instance = invoke0(bindings.getter("sortingLayerUiInstance", MT_VOID_TO_OBJ));
            invokeVoid2(setter, renderer, instance);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void refreshPointMeshAndBuffers(final Object renderer) throws ReflectiveOperationException {
        final Class<?> rendererClass = renderer.getClass();
        final MethodHandle updateMeshData =
                bindings.optionalVirtual(rendererClass, "pointRendererUpdateMeshData", MT_OBJ_TO_VOID);
        if (updateMeshData != null) {
            invokeVoid1(updateMeshData, renderer);
        } else {
            final Object meshUpdated =
                    invoke1(bindings.virtual(rendererClass, "pointRendererGetMeshUpdated", MT_OBJ_TO_OBJ), renderer);
            final MethodHandle invokeAction =
                    bindings.optionalStubMethod(meshUpdated.getClass(), "invoke", MT_OBJ_TO_VOID);
            if (invokeAction != null) {
                invokeVoid1(invokeAction, meshUpdated);
            }
        }
        final MethodHandle getPositionsBuffer =
                bindings.optionalVirtual(rendererClass, "pointRendererGetPositionsBuffer", MT_OBJ_TO_OBJ);
        if (getPositionsBuffer != null) {
            final Object posBuffer = invoke1(getPositionsBuffer, renderer);
            if (posBuffer != null) {
                final MethodHandle reflow =
                        bindings.optionalVirtual(posBuffer.getClass(), "vertexBufferReflow", MT_OBJ_TO_VOID);
                if (reflow != null) {
                    invokeVoid1(reflow, posBuffer);
                }
            }
        }
    }

    void applyPointMaterial(final Object renderer, final UiColor fillColor, final UiColor borderColor)
            throws ReflectiveOperationException {
        final Object material =
                invoke1(bindings.virtual(renderer.getClass(), "rendererGetMaterial", MT_OBJ_TO_OBJ), renderer);
        if (material == null) {
            return;
        }
        final Class<?> materialClass = material.getClass();
        final MethodHandle premultiply = bindings.staticCall("colorToPremultiplied", MT_PREMULTIPLY);
        final Object inner =
                invoke(premultiply, toNativeColor(fillColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
        final Object outer =
                invoke(premultiply, toNativeColor(borderColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
        writeMaterialColor(materialClass, material, UNIFORM_INNER_COLOR, inner);
        writeMaterialColor(materialClass, material, UNIFORM_OUTER_COLOR, outer);

        // Cubism point shaders read 4 normalized step thresholds for inner/outer ring blending.
        final Object steps = invoke0(bindings.construct("vec4CtorNoArgs", MT_VOID_TO_OBJ));
        final MethodHandle setCoord = bindings.virtual(steps.getClass(), "vec4SetCoord", MT_OBJ_INT_FLOAT_TO_VOID);
        invoke(setCoord, steps, 0, POINT_STEP_0);
        invoke(setCoord, steps, 1, POINT_STEP_1);
        invoke(setCoord, steps, 2, POINT_STEP_2);
        invoke(setCoord, steps, 3, POINT_STEP_3);
        writeMaterialVector4(materialClass, material, UNIFORM_POINT_STEPS, steps);
    }

    private void writeMaterialColor(
            final Class<?> materialClass, final Object material, final String uniformName, final Object color)
            throws ReflectiveOperationException {
        final MethodHandle threeArg = bindings.optionalVirtual(materialClass, "materialSetColorThreeArg", MT_MAT_SET_3);
        if (threeArg != null) {
            invoke(threeArg, material, uniformName, color, null);
            return;
        }
        final MethodHandle twoArg = bindings.virtual(materialClass, "materialSetColorTwoArg", MT_MAT_SET_2);
        invoke(twoArg, material, uniformName, color);
    }

    private void writeMaterialVector4(
            final Class<?> materialClass, final Object material, final String uniformName, final Object vector4)
            throws ReflectiveOperationException {
        final MethodHandle threeArg =
                bindings.optionalVirtual(materialClass, "materialSetVector4ThreeArg", MT_MAT_SET_3);
        if (threeArg != null) {
            invoke(threeArg, material, uniformName, vector4, null);
            return;
        }
        final MethodHandle twoArg = bindings.virtual(materialClass, "materialSetVector4TwoArg", MT_MAT_SET_2);
        invoke(twoArg, material, uniformName, vector4);
    }

    private Object resolveLineShader() throws ReflectiveOperationException {
        final Object instance = invoke0(bindings.getter("shaderHolderInstance", MT_VOID_TO_OBJ));
        return invoke1(bindings.virtual(instance.getClass(), "shaderHolderLineShader", MT_OBJ_TO_OBJ), instance);
    }

    private Object resolvePointShader() throws ReflectiveOperationException {
        final Object instance = invoke0(bindings.getter("pointShaderHolderInstance", MT_VOID_TO_OBJ));
        return invoke1(bindings.virtual(instance.getClass(), "pointShaderMethodName", MT_OBJ_TO_OBJ), instance);
    }

    private Object resolveNativeCursor(final TemporaryDeformCursor cursor) {
        try {
            final Object instance = invoke0(bindings.getter("cursorHolderInstance", MT_VOID_TO_OBJ));
            final String bindingId =
                    cursor == TemporaryDeformCursor.DEFAULT ? "cursorHolderDefaultCursor" : "cursorHolderHoverCursor";
            return invoke1(bindings.virtual(instance.getClass(), bindingId, MT_OBJ_TO_OBJ), instance);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object resolveWarpHandlerType() {
        try {
            return invoke0(bindings.getter("handlerEnumWarpHandler", MT_VOID_TO_OBJ));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object toNativeColor(final UiColor color) throws ReflectiveOperationException {
        final MethodHandle ctor = bindings.construct("colorCtorFloats", MT_FLOAT4_TO_OBJ);
        return invokeFloat4(ctor, color.red(), color.green(), color.blue(), color.alpha());
    }

    private int readEditLevel(final Object modelingView) {
        if (modelingView == null) {
            return 2;
        }
        try {
            final Object pack = invoke1(
                    bindings.virtual(modelingView.getClass(), "viewContextGetCompletePack", MT_OBJ_TO_OBJ),
                    modelingView);
            if (pack != null) {
                final MethodHandle getEditLevel =
                        bindings.optionalVirtual(pack.getClass(), "completePackGetEditLevel", MT_OBJ_TO_INT);
                if (getEditLevel != null) {
                    return invokeInt1(getEditLevel, pack);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return 2;
    }
}
