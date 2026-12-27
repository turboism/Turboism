package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectHandles;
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
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Dynamic proxy adapting Cubism's {@code ITemporaryHandler} contract to one
 * {@link TemporaryDeformTool} / {@link TemporaryDeformSession}.
 */
final class NativeTemporaryDeformHandlerAdapter {
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_ACTION_CONTEXT_DRAWABLES_METHOD = hostSymbol("actionContextDrawablesMethod");

    private static final String HOST_BEGIN_NATIVE_UNDO_GROUP_METHOD = hostSymbol("beginNativeUndoGroupMethod");
    private static final String HOST_BEGIN_NATIVE_UNDO_STROKE_INSTANCE = hostSymbol("beginNativeUndoStroke.instance");
    private static final String HOST_FINISH_NATIVE_UNDO_COMMIT_METHOD = hostSymbol("finishNativeUndoCommitMethod");
    private static final String HOST_INITIALIZE_SESSION_MODEL = hostSymbol("initializeSession.model");
    private static final String HOST_MODELING_VIEW = hostSymbol("modelingView");
    private static final String HOST_MODIFY_TARGET_INVOKE_METHOD = hostSymbol("modifyTargetInvokeMethod");
    private static final String HOST_POSITION_BUFFER_REFLOW_METHOD = hostSymbol("positionBufferReflowMethod");
    private static final String HOST_PROXY_METHOD_A = hostSymbol("proxyMethodA");
    private static final String HOST_PROXY_METHOD_B = hostSymbol("proxyMethodB");
    private static final String HOST_PROXY_METHOD_C = hostSymbol("proxyMethodC");
    private static final String HOST_PROXY_METHOD_D = hostSymbol("proxyMethodD");
    private static final String HOST_SELECTED_OBJ = hostSymbol("selectedObj");
    private static final String LOG_COMPONENT = "temporary-deform";
    private static final String WARP_DEFORMER_CLASS = "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformer";
    private static final String ART_MESH_CLASS = "com.live2d.cubism.doc.model.drawable.artMesh.CArtMesh";
    private static final String ROTATION_DEFORMER_CLASS =
            "com.live2d.cubism.doc.model.deformer.rotation.CRotationDeformer";
    private static final String ACTION_CONTEXT_CLASS = hostSymbol("actionContextClass");
    private static final String ACTION_BASE_CLASS = hostSymbol("actionBaseClass");
    private static final String DRAW_HELPER_CLASS = hostSymbol("drawHelperClass");
    private static final String MODELING_VIEW_CLASS = "com.live2d.cubism.view.context.CEViewContext_ModelingView";
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final String SIMPLE_LINES_ENTITY_CLASS = "com.live2d.graphics3d.geometry.GSimpleLinesEntity";
    private static final String SIMPLE_POINTS_ENTITY_CLASS = "com.live2d.graphics3d.geometry.GSimplePointsEntity";
    private static final String SHADER_HOLDER_CLASS = hostSymbol("shaderHolderClass");
    private static final String GSHADER_CLASS = "com.live2d.graphics3d.shader.GShader";
    private static final String CCOLOR_CLASS = "com.live2d.type.CColor";
    private static final String GVECTOR4_CLASS = "com.live2d.graphics3d.type.GVector4";
    private static final String GMATERIAL_CLASS = "com.live2d.graphics3d.material.GMaterial";
    private static final String SORTING_LAYER_CLASS = hostSymbol("sortingLayerClass");
    private static final String SORTING_LAYER_UI_CLASS = hostSymbol("sortingLayerUiClass");
    private static final String ENTITIES_CLASS = "com.live2d.graphics3d.entity.Entities";
    private static final String GENTITY_CLASS = "com.live2d.graphics3d.entity.GEntity";
    private static final String MODIFY_TARGET_CLASS =
            "com.live2d.cubism.doc.model.extension.controller.CEAct_Controller_ModifyTarget";
    private static final String PARAM_CONTROLLABLE_HANDLER_CLASS =
            "com.live2d.cubism.doc.model.ACParameterControllableHandler";
    private static final String UNDOABLE_CLASS = "com.live2d.undo.ACUndoable";

    private static final String LINE_ENTITY_NAME = "TurboismTemporaryDeformLines";
    private static final String POINT_ENTITY_NAME = "TurboismTemporaryDeformPoints";
    private static final String LINES_SHADER_METHOD = hostSymbol("linesShaderMethod");
    private static final String WARP_HANDLER_ENUM_CONSTANT = "WARP_HANDLER";
    private static final String DEFAULT_COLOR_NAME = hostSymbol("defaultColorName");
    private static final String UNIFORM_INNER_COLOR = "innerColor";
    private static final String UNIFORM_OUTER_COLOR = "outerColor";
    private static final String UNIFORM_POINT_STEPS = "pointSteps";

    private static final int LINE_RENDER_ORDER = 1000;
    private static final int LINE_DRAW_MODE = 2;
    private static final int POINT_STEP_2D = 2;
    private static final int FLOAT_RGBA_STRIDE = 4;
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
        this.tool = Objects.requireNonNull(tool, "tool");
        this.refreshToolDetailsCallback = Objects.requireNonNull(refreshToolDetailsCallback, "refreshToolDetails");
        this.requestRepaintCallback = Objects.requireNonNull(requestRepaintCallback, "requestRepaint");
        this.unbindCallback = Objects.requireNonNull(unbindCallback, "unbind");

        final Class<?> iface =
                classes.load(profile.handlerInterfaceInternalName().replace('/', '.'));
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
            final Object model = ReflectHandles.invoke1(
                    ReflectHandles.method(contextClass, HOST_INITIALIZE_SESSION_MODEL), actionContext);
            final Object modelingView =
                    ReflectHandles.invoke1(ReflectHandles.method(contextClass, HOST_MODELING_VIEW), actionContext);
            boundModelingView = modelingView;
            final int editLevel = readEditLevel(modelingView);
            final Object selectedObj =
                    ReflectHandles.invoke1(ReflectHandles.method(contextClass, HOST_SELECTED_OBJ), actionContext);
            final List<NativeTemporaryDeformTarget> capturedAll = new ArrayList<>();
            final List<NativeWarpDeformerTargetAdapter> capturedWarps = new ArrayList<>();
            if (selectedObj instanceof Iterable<?> iterable) {
                final Class<?> warpClass = tryLoadHostClass(WARP_DEFORMER_CLASS);
                final Class<?> artMeshClass = tryLoadHostClass(ART_MESH_CLASS);
                final Class<?> rotationClass = tryLoadHostClass(ROTATION_DEFORMER_CLASS);
                for (final Object obj : iterable) {
                    if (warpClass != null && warpClass.isInstance(obj)) {
                        final NativeWarpDeformerTargetAdapter adapter = new NativeWarpDeformerTargetAdapter(
                                obj, model, editLevel, hostLoader, classes, profile.bezierCacheKeyClassName());
                        adapter.setActionContext(actionContext);
                        capturedAll.add(adapter);
                        capturedWarps.add(adapter);
                    } else if (artMeshClass != null && artMeshClass.isInstance(obj)) {
                        final NativeArtMeshTargetAdapter adapter =
                                new NativeArtMeshTargetAdapter(obj, model, editLevel, hostLoader, classes);
                        adapter.setActionContext(actionContext);
                        capturedAll.add(adapter);
                    } else if (rotationClass != null && rotationClass.isInstance(obj)) {
                        final NativeRotationDeformerTargetAdapter adapter =
                                new NativeRotationDeformerTargetAdapter(obj, model, editLevel, hostLoader, classes);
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

    private Class<?> tryLoadHostClass(final String className) {
        return classes.optionalLoad(className, false).orElse(null);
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
        final float x = ((Number) ReflectHandles.invoke1(ReflectHandles.method(vecClass, "getX"), posVec)).floatValue();
        final float y = ((Number) ReflectHandles.invoke1(ReflectHandles.method(vecClass, "getY"), posVec)).floatValue();
        final float hitRadius = ((Number) ReflectHandles.invoke1(
                        ReflectHandles.method(contextClass, profile.hitRadiusMethodName()), actionContext))
                .floatValue();
        final boolean shiftDown = Boolean.TRUE.equals(
                ReflectHandles.invoke1(ReflectHandles.method(contextClass, profile.shiftMethodName()), actionContext));
        final boolean controlDown = Boolean.TRUE.equals(
                ReflectHandles.invoke1(ReflectHandles.method(contextClass, profile.ctrlMethodName()), actionContext));
        return new TemporaryDeformPointerEvent(x, y, hitRadius, shiftDown, controlDown, false);
    }

    private void beginNativeUndoStroke(final Object actionContext) throws ReflectiveOperationException {
        final Class<?> contextClass = actionContext.getClass();
        final Object groupUndo = ReflectHandles.invoke2(
                ReflectHandles.method(contextClass, HOST_BEGIN_NATIVE_UNDO_GROUP_METHOD, String.class),
                actionContext,
                tool.label());
        if (groupUndo == null) {
            return;
        }
        final Object model = ReflectHandles.invoke1(
                ReflectHandles.method(contextClass, HOST_INITIALIZE_SESSION_MODEL), actionContext);
        final Class<?> paramHandlerClass = classes.load(PARAM_CONTROLLABLE_HANDLER_CLASS);
        final MethodHandle createKeyformUndo = ReflectHandles.method(
                paramHandlerClass,
                "createUndo_forKeyformEdit$default",
                paramHandlerClass,
                String.class,
                int.class,
                Object.class);
        final Class<?> undoableClass = classes.load(UNDOABLE_CLASS);
        final MethodHandle plusAssign = ReflectHandles.method(groupUndo.getClass(), "plusAssign", undoableClass);
        for (final NativeTemporaryDeformTarget target : allTargets) {
            final Object source = target.source();
            final Object handler =
                    ReflectHandles.invoke1(ReflectHandles.method(source.getClass(), "getHandler"), source);
            final Object undoEdit =
                    ReflectHandles.invoke(createKeyformUndo, handler, null, CREATE_UNDO_DEFAULT_MASK, null);
            if (undoEdit != null) {
                ReflectHandles.invoke2(plusAssign, groupUndo, undoEdit);
            }
        }
        final Object drawables = ReflectHandles.invoke1(
                ReflectHandles.method(contextClass, HOST_ACTION_CONTEXT_DRAWABLES_METHOD), actionContext);
        if (drawables instanceof Iterable<?> iterable && model != null) {
            final List<Object> guids = new ArrayList<>();
            for (final Object drawable : iterable) {
                if (drawable != null) {
                    guids.add(ReflectHandles.invoke1(ReflectHandles.method(drawable.getClass(), "getGuid"), drawable));
                }
            }
            if (!guids.isEmpty()) {
                final Class<?> modifyTargetClass = classes.load(MODIFY_TARGET_CLASS);
                final Object instance = ReflectHandles.invoke0(
                        ReflectHandles.staticFieldGetter(modifyTargetClass, HOST_BEGIN_NATIVE_UNDO_STROKE_INSTANCE));
                final MethodHandle invokeModify = ReflectHandles.method(
                        instance.getClass(),
                        HOST_MODIFY_TARGET_INVOKE_METHOD,
                        contextClass,
                        model.getClass(),
                        List.class);
                ReflectHandles.invoke(invokeModify, instance, actionContext, model, guids);
            }
        }
    }

    private void notifyLiveUpdate(final Object actionContext) throws ReflectiveOperationException {
        final Object view = ReflectHandles.invoke1(
                ReflectHandles.method(actionContext.getClass(), HOST_MODELING_VIEW), actionContext);
        final Object pack = ReflectHandles.invoke1(ReflectHandles.method(view.getClass(), "getCompletePack"), view);
        ReflectHandles.invoke(ReflectHandles.method(pack.getClass(), "updateParameter", boolean.class), pack, false);
        requestRepaintCallback.run();
    }

    private void finishNativeUndoStroke(final Object actionContext) throws ReflectiveOperationException {
        final Class<?> baseClass = classes.load(ACTION_BASE_CLASS);
        final Class<?> fn1Class = classes.load("kotlin.jvm.functions.Function1");
        final MethodHandle commit = ReflectHandles.method(
                baseClass,
                HOST_FINISH_NATIVE_UNDO_COMMIT_METHOD,
                baseClass,
                boolean.class,
                boolean.class,
                fn1Class,
                int.class,
                Object.class);
        ReflectHandles.invoke(commit, actionContext, false, false, null, REFRESH_ACTION_DEFAULT_MASK, null);
    }

    private void ensureSceneEntities(final int lineCount, final int pointCount) {
        try {
            if (lineEntities.size() < lineCount) {
                final Class<?> linesClass = classes.load(SIMPLE_LINES_ENTITY_CLASS);
                final Class<?> shaderClass = classes.load(GSHADER_CLASS);
                final Object shader = resolveLineShader();
                final MethodHandle ctor = ReflectHandles.constructor(linesClass, String.class, shaderClass);
                while (lineEntities.size() < lineCount) {
                    final Object entity = ReflectHandles.invoke2(ctor, LINE_ENTITY_NAME, shader);
                    final Object renderer =
                            ReflectHandles.invoke1(ReflectHandles.method(entity.getClass(), "getRenderer"), entity);
                    applyOverlaySortingLayer(renderer);
                    ReflectHandles.invoke(
                            ReflectHandles.method(renderer.getClass(), "setOrderInLayer", int.class),
                            renderer,
                            LINE_RENDER_ORDER + lineEntities.size());
                    lineEntities.add(entity);
                }
            }
            if (pointEntities.size() < pointCount) {
                final Class<?> pointsClass = classes.load(SIMPLE_POINTS_ENTITY_CLASS);
                final Class<?> shaderClass = classes.load(GSHADER_CLASS);
                final Object shader = resolvePointShader();
                final MethodHandle ctor = ReflectHandles.constructor(pointsClass, String.class, shaderClass);
                while (pointEntities.size() < pointCount) {
                    final Object entity = ReflectHandles.invoke2(ctor, POINT_ENTITY_NAME, shader);
                    final Object renderer = ReflectHandles.invoke1(
                            ReflectHandles.method(entity.getClass(), "getPointRenderer"), entity);
                    ReflectHandles.invoke(
                            ReflectHandles.method(renderer.getClass(), "setOrderInLayer", int.class),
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
            final Object model = ReflectHandles.invoke1(ReflectHandles.method(viewClass, "getModel"), modelingView);
            final Object children =
                    ReflectHandles.invoke1(ReflectHandles.method(model.getClass(), "getChildren"), model);
            final Object sceneGraph =
                    ReflectHandles.invoke1(ReflectHandles.method(viewClass, "getSceneGraph"), modelingView);
            final Class<?> entitiesClass = classes.load(ENTITIES_CLASS);
            final Class<?> entityClass = classes.load(GENTITY_CLASS);
            final MethodHandle addDefault = ReflectHandles.method(
                    entitiesClass, "add$default", entitiesClass, entityClass, int.class, int.class, Object.class);
            final MethodHandle setVolatile = ReflectHandles.method(sceneGraph.getClass(), "setVolatile", entityClass);
            for (final Object entity : entities) {
                ReflectHandles.invoke(addDefault, children, entity, 0, ADD_ENTITY_DEFAULT_MASK, null);
                ReflectHandles.invoke2(setVolatile, sceneGraph, entity);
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
            final Object model = ReflectHandles.invoke1(
                    ReflectHandles.method(boundModelingView.getClass(), "getModel"), boundModelingView);
            final Object children =
                    ReflectHandles.invoke1(ReflectHandles.method(model.getClass(), "getChildren"), model);
            final MethodHandle removeMethod = ReflectHandles.method(children.getClass(), "remove", Object.class);
            for (final Object entity : lineEntities) {
                ReflectHandles.invoke2(removeMethod, children, entity);
            }
            for (final Object entity : pointEntities) {
                ReflectHandles.invoke2(removeMethod, children, entity);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void uploadLineLayer(final Object entity, final TemporaryDeformRenderScene.LineLayer layer)
            throws ReflectiveOperationException {
        final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
        final MethodHandle vecCtor = ReflectHandles.constructor(vecClass, float.class, float.class);
        final ArrayList<ArrayList<Object>> nativeLines =
                new ArrayList<>(layer.polylines().size());
        for (final List<Point2> polyline : layer.polylines()) {
            final ArrayList<Object> nativeLine = new ArrayList<>(polyline.size());
            for (final Point2 p : polyline) {
                nativeLine.add(ReflectHandles.invokeFloat2(vecCtor, p.x(), p.y()));
            }
            nativeLines.add(nativeLine);
        }
        final Object color = toNativeColor(layer.color());
        final Object shader = resolveLineShader();
        final MethodHandle setupLines = ReflectHandles.method(
                entity.getClass(),
                "setupLineFromLines",
                ArrayList.class,
                color.getClass(),
                float.class,
                shader.getClass(),
                int.class);
        ReflectHandles.invoke(setupLines, entity, nativeLines, color, layer.width(), shader, LINE_DRAW_MODE);
    }

    private void clearLineEntity(final Object entity) throws ReflectiveOperationException {
        final Object color = toNativeColor(new UiColor(0.0F, 0.0F, 0.0F, 0.0F));
        final Object shader = resolveLineShader();
        final MethodHandle setupLines = ReflectHandles.method(
                entity.getClass(),
                "setupLineFromLines",
                ArrayList.class,
                color.getClass(),
                float.class,
                shader.getClass(),
                int.class);
        ReflectHandles.invoke(setupLines, entity, new ArrayList<>(), color, 1.0F, shader, LINE_DRAW_MODE);
    }

    private void uploadPointLayer(final Object entity, final TemporaryDeformRenderScene.PointLayer layer)
            throws ReflectiveOperationException {
        final Object renderer =
                ReflectHandles.invoke1(ReflectHandles.method(entity.getClass(), "getPointRenderer"), entity);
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
        ReflectHandles.invoke(ReflectHandles.method(rendererClass, "setStep", int.class), renderer, POINT_STEP_2D);
        ReflectHandles.invoke(ReflectHandles.method(rendererClass, "setPointCount", int.class), renderer, count);
        ReflectHandles.invoke(
                ReflectHandles.method(rendererClass, "setPointSize", float.class), renderer, (float) layer.pixelSize());
        ReflectHandles.invoke2(
                ReflectHandles.method(rendererClass, "setPositions", float[].class), renderer, positions);
        ReflectHandles.invoke2(ReflectHandles.method(rendererClass, "setIndices", int[].class), renderer, indices);
        applyOverlaySortingLayer(renderer);
        refreshPointMeshAndBuffers(renderer);
        applyPointMaterial(renderer, layer.fillColor(), layer.borderColor());
    }

    private void clearPointEntity(final Object entity) throws ReflectiveOperationException {
        final Object renderer =
                ReflectHandles.invoke1(ReflectHandles.method(entity.getClass(), "getPointRenderer"), entity);
        final Class<?> rendererClass = renderer.getClass();
        ReflectHandles.invoke(ReflectHandles.method(rendererClass, "setPointCount", int.class), renderer, 0);
        ReflectHandles.invoke2(
                ReflectHandles.method(rendererClass, "setPositions", float[].class), renderer, new float[0]);
        ReflectHandles.invoke2(ReflectHandles.method(rendererClass, "setIndices", int[].class), renderer, new int[0]);
        refreshPointMeshAndBuffers(renderer);
    }

    private void applyOverlaySortingLayer(final Object renderer) {
        if (renderer == null) {
            return;
        }
        try {
            final Optional<Class<?>> layerBase = classes.optionalLoad(SORTING_LAYER_CLASS, false);
            final Optional<Class<?>> uiLayer = classes.optionalLoad(SORTING_LAYER_UI_CLASS, true);
            if (layerBase.isEmpty() || uiLayer.isEmpty()) {
                return;
            }
            final Optional<MethodHandle> setter =
                    ReflectHandles.optionalMethod(renderer.getClass(), "setSortingLayer", layerBase.get());
            if (setter.isEmpty()) {
                return;
            }
            final Object instance =
                    ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(uiLayer.get(), DEFAULT_COLOR_NAME));
            ReflectHandles.invoke2(setter.get(), renderer, instance);
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void refreshPointMeshAndBuffers(final Object renderer) throws ReflectiveOperationException {
        final Class<?> rendererClass = renderer.getClass();
        final Optional<MethodHandle> updateMeshData = ReflectHandles.optionalMethod(rendererClass, "updateMeshData");
        if (updateMeshData.isPresent()) {
            ReflectHandles.invoke1(updateMeshData.get(), renderer);
        } else {
            final Object meshUpdated =
                    ReflectHandles.invoke1(ReflectHandles.method(rendererClass, "getMeshUpdated"), renderer);
            ReflectHandles.invoke1(ReflectHandles.method(meshUpdated.getClass(), "invoke"), meshUpdated);
        }
        final Optional<MethodHandle> getPositionsBuffer =
                ReflectHandles.optionalMethod(rendererClass, "getPositionsBuffer");
        if (getPositionsBuffer.isPresent()) {
            final Object posBuffer = ReflectHandles.invoke1(getPositionsBuffer.get(), renderer);
            if (posBuffer != null) {
                final Optional<MethodHandle> reflow =
                        ReflectHandles.optionalMethod(posBuffer.getClass(), HOST_POSITION_BUFFER_REFLOW_METHOD);
                if (reflow.isPresent()) {
                    ReflectHandles.invoke1(reflow.get(), posBuffer);
                }
            }
        }
    }

    void applyPointMaterial(final Object renderer, final UiColor fillColor, final UiColor borderColor)
            throws ReflectiveOperationException {
        final Object material =
                ReflectHandles.invoke1(ReflectHandles.method(renderer.getClass(), "getMaterial"), renderer);
        if (material == null) {
            return;
        }
        final Class<?> materialClass = classes.load(GMATERIAL_CLASS);
        final Class<?> colorClass = classes.load(CCOLOR_CLASS);
        final Class<?> vec4Class = classes.load(GVECTOR4_CLASS);
        final MethodHandle premultiply = ReflectHandles.method(
                colorClass,
                "toPremultiplied$default",
                colorClass,
                float.class,
                float.class,
                float.class,
                float.class,
                int.class,
                Object.class);
        final Object inner = ReflectHandles.invoke(
                premultiply, toNativeColor(fillColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
        final Object outer = ReflectHandles.invoke(
                premultiply, toNativeColor(borderColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
        writeMaterialColor(materialClass, material, colorClass, UNIFORM_INNER_COLOR, inner);
        writeMaterialColor(materialClass, material, colorClass, UNIFORM_OUTER_COLOR, outer);

        // Cubism point shaders read 4 normalized step thresholds for inner/outer ring blending.
        final Object steps = ReflectHandles.invoke0(ReflectHandles.constructor(vec4Class));
        final MethodHandle setCoord = ReflectHandles.method(vec4Class, "set", int.class, float.class);
        ReflectHandles.invoke(setCoord, steps, 0, POINT_STEP_0);
        ReflectHandles.invoke(setCoord, steps, 1, POINT_STEP_1);
        ReflectHandles.invoke(setCoord, steps, 2, POINT_STEP_2);
        ReflectHandles.invoke(setCoord, steps, 3, POINT_STEP_3);
        writeMaterialVector4(materialClass, material, vec4Class, UNIFORM_POINT_STEPS, steps);
    }

    private static void writeMaterialColor(
            final Class<?> materialClass,
            final Object material,
            final Class<?> colorClass,
            final String uniformName,
            final Object color)
            throws ReflectiveOperationException {
        final Optional<MethodHandle> threeArg =
                ReflectHandles.optionalMethod(materialClass, "setColor", String.class, colorClass, Integer.class);
        if (threeArg.isPresent()) {
            ReflectHandles.invoke(threeArg.get(), material, uniformName, color, null);
            return;
        }
        final MethodHandle twoArg = ReflectHandles.method(materialClass, "setColor", String.class, colorClass);
        ReflectHandles.invoke(twoArg, material, uniformName, color);
    }

    private static void writeMaterialVector4(
            final Class<?> materialClass,
            final Object material,
            final Class<?> vec4Class,
            final String uniformName,
            final Object vector4)
            throws ReflectiveOperationException {
        final Optional<MethodHandle> threeArg =
                ReflectHandles.optionalMethod(materialClass, "setVector4", String.class, vec4Class, Integer.class);
        if (threeArg.isPresent()) {
            ReflectHandles.invoke(threeArg.get(), material, uniformName, vector4, null);
            return;
        }
        final MethodHandle twoArg = ReflectHandles.method(materialClass, "setVector4", String.class, vec4Class);
        ReflectHandles.invoke(twoArg, material, uniformName, vector4);
    }

    private Object resolveLineShader() throws ReflectiveOperationException {
        final Class<?> holder = classes.load(SHADER_HOLDER_CLASS, true);
        final Object instance = ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(holder, DEFAULT_COLOR_NAME));
        return ReflectHandles.invoke1(ReflectHandles.method(instance.getClass(), LINES_SHADER_METHOD), instance);
    }

    private Object resolvePointShader() throws ReflectiveOperationException {
        final Class<?> holder = classes.load(profile.pointShaderClassName(), true);
        final Object instance = ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(holder, DEFAULT_COLOR_NAME));
        return ReflectHandles.invoke1(
                ReflectHandles.method(instance.getClass(), profile.pointShaderMethodName()), instance);
    }

    private Object resolveNativeCursor(final TemporaryDeformCursor cursor) {
        try {
            final Class<?> holder = classes.load(profile.cursorClassName(), true);
            final Object instance =
                    ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(holder, DEFAULT_COLOR_NAME));
            final String methodName = cursor == TemporaryDeformCursor.DEFAULT
                    ? profile.defaultCursorMethodName()
                    : profile.hoverCursorMethodName();
            return ReflectHandles.invoke1(ReflectHandles.method(instance.getClass(), methodName), instance);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object resolveWarpHandlerType() {
        try {
            final Class<?> enumClass = classes.load(profile.enumInternalName().replace('/', '.'));
            return ReflectHandles.invoke0(ReflectHandles.staticFieldGetter(enumClass, WARP_HANDLER_ENUM_CONSTANT));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object toNativeColor(final UiColor color) throws ReflectiveOperationException {
        final Class<?> cColorClass = classes.load(CCOLOR_CLASS);
        final MethodHandle ctor =
                ReflectHandles.constructor(cColorClass, float.class, float.class, float.class, float.class);
        return ReflectHandles.invokeFloat4(ctor, color.red(), color.green(), color.blue(), color.alpha());
    }

    private static int readEditLevel(final Object modelingView) {
        if (modelingView == null) {
            return 2;
        }
        try {
            final Object pack = ReflectHandles.invoke1(
                    ReflectHandles.method(modelingView.getClass(), "getCompletePack"), modelingView);
            if (pack != null) {
                final Optional<MethodHandle> getEditLevel =
                        ReflectHandles.optionalMethod(pack.getClass(), "getEditLevel");
                if (getEditLevel.isPresent()) {
                    return ((Number) ReflectHandles.invoke1(getEditLevel.get(), pack)).intValue();
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return 2;
    }
}
