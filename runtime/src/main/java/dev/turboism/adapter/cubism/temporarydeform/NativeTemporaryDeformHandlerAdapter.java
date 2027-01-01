package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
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

    private static final MethodType MT_CREATE_UNDO_DEFAULT =
            MethodType.methodType(Object.class, Object.class, String.class, int.class, Object.class);
    private static final MethodType MT_REFRESH_DEFAULT = MethodType.methodType(
            void.class, Object.class, boolean.class, boolean.class, Object.class, int.class, Object.class);
    private static final MethodType MT_ADD_ENTITY_DEFAULT =
            MethodType.methodType(void.class, Object.class, Object.class, int.class, int.class, Object.class);
    private static final MethodType MT_SETUP_LINES = MethodType.methodType(
            void.class, Object.class, ArrayList.class, Object.class, float.class, Object.class, int.class);
    private static final MethodType MT_PREMULTIPLY_DEFAULT = MethodType.methodType(
            Object.class, Object.class, float.class, float.class, float.class, float.class, int.class, Object.class);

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
        this.bindings = TemporaryDeformHostBindings.forVersion(this.profile.editorVersion(), this.hostLoader);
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
            final Object model = bindings.invoke0(
                    "actionManagerBase", "actionManagerBaseGetModel", actionContext, HOST_INITIALIZE_SESSION_MODEL);
            final Object modelingView = bindings.invoke0(
                    "actionManagerBase", "actionManagerBaseGetViewContext", actionContext, HOST_MODELING_VIEW);
            boundModelingView = modelingView;
            final int editLevel = readEditLevel(modelingView);
            final Object selectedObj = bindings.invoke0(
                    "actionManagerBase", "actionManagerBaseGetSelectedObjects", actionContext, HOST_SELECTED_OBJ);
            final List<NativeTemporaryDeformTarget> capturedAll = new ArrayList<>();
            final List<NativeWarpDeformerTargetAdapter> capturedWarps = new ArrayList<>();
            if (selectedObj instanceof Iterable<?> iterable) {
                final Class<?> warpClass = tryLoadHostClass(WARP_DEFORMER_CLASS);
                final Class<?> artMeshClass = tryLoadHostClass(ART_MESH_CLASS);
                final Class<?> rotationClass = tryLoadHostClass(ROTATION_DEFORMER_CLASS);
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
                                new NativeArtMeshTargetAdapter(obj, model, editLevel, hostLoader, classes, bindings);
                        adapter.setActionContext(actionContext);
                        capturedAll.add(adapter);
                    } else if (rotationClass != null && rotationClass.isInstance(obj)) {
                        final NativeRotationDeformerTargetAdapter adapter = new NativeRotationDeformerTargetAdapter(
                                obj, model, editLevel, hostLoader, classes, bindings);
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
        final float x = bindings.readVecX(posVec);
        final float y = bindings.readVecY(posVec);
        final float hitRadius = bindings.invokeFloat0(
                "actionManagerN", "hitRadiusMethodName", actionContext, profile.hitRadiusMethodName());
        final boolean shiftDown =
                bindings.invokeBool0("actionManagerN", "shiftMethodName", actionContext, profile.shiftMethodName());
        final boolean controlDown =
                bindings.invokeBool0("actionManagerN", "ctrlMethodName", actionContext, profile.ctrlMethodName());
        return new TemporaryDeformPointerEvent(x, y, hitRadius, shiftDown, controlDown, false);
    }

    private void beginNativeUndoStroke(final Object actionContext) throws ReflectiveOperationException {
        final Object groupUndo = createGroupUndo(actionContext, tool.label());
        if (groupUndo == null) {
            return;
        }
        final Object model = bindings.invoke0(
                "actionManagerBase", "actionManagerBaseGetModel", actionContext, HOST_INITIALIZE_SESSION_MODEL);
        final Class<?> paramHandlerClass = classes.load(PARAM_CONTROLLABLE_HANDLER_CLASS);
        final MethodHandle boundCreateUndo = bindings.resolveStaticCallFor(
                paramHandlerClass, "controllableHandlerCreateUndoDefault", MT_CREATE_UNDO_DEFAULT);
        final Method fallbackCreateUndo = boundCreateUndo == null
                ? TemporaryDeformHostBindings.publicMethod(
                        paramHandlerClass,
                        hostSymbol("paramControllableHandler.createUndoForKeyformEditDefault"),
                        paramHandlerClass,
                        String.class,
                        int.class,
                        Object.class)
                : null;
        final Class<?> undoableClass = classes.load(UNDOABLE_CLASS);
        for (final NativeTemporaryDeformTarget target : allTargets) {
            final Object source = target.source();
            final Object handler =
                    bindings.invoke0("controllableSource", "controllableSourceGetHandler", source, "getHandler");
            final Object undoEdit;
            if (boundCreateUndo != null) {
                undoEdit = TemporaryDeformHostBindings.invokeHandle(
                        boundCreateUndo, handler, null, CREATE_UNDO_DEFAULT_MASK, null);
            } else {
                undoEdit = TemporaryDeformHostBindings.invokeMethod(
                        fallbackCreateUndo, null, handler, null, CREATE_UNDO_DEFAULT_MASK, null);
            }
            if (undoEdit != null) {
                bindings.invokeVoidObj(
                        "groupUndo", "groupUndoPlusAssign", groupUndo, "plusAssign", undoableClass, undoEdit);
            }
        }
        final Object drawables = bindings.invoke0(
                "actionManagerAg",
                "actionManagerAgGetEditableObjects",
                actionContext,
                HOST_ACTION_CONTEXT_DRAWABLES_METHOD);
        if (drawables instanceof Iterable<?> iterable && model != null) {
            final List<Object> guids = new ArrayList<>();
            for (final Object drawable : iterable) {
                if (drawable != null) {
                    guids.add(bindings.invoke0("controllableSource", "controllableSourceGetGuid", drawable, "getGuid"));
                }
            }
            if (!guids.isEmpty()) {
                final Class<?> modifyTargetClass = classes.load(MODIFY_TARGET_CLASS);
                final Object instance = bindings.readHostStaticField(
                        "controllerModifyTargetInstance", modifyTargetClass, HOST_BEGIN_NATIVE_UNDO_STROKE_INSTANCE);
                final MethodHandle mh = bindings.resolveVirtualFor(
                        instance,
                        "controllerModifyTarget",
                        "controllerModifyTargetInvoke",
                        TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_OBJ_TO_VOID);
                if (mh != null) {
                    TemporaryDeformHostBindings.invokeHandle(mh, instance, actionContext, model, guids);
                    return;
                }
                TemporaryDeformHostBindings.invokePublic(
                        instance,
                        HOST_MODIFY_TARGET_INVOKE_METHOD,
                        new Class<?>[] {actionContext.getClass(), model.getClass(), List.class},
                        actionContext,
                        model,
                        guids);
            }
        }
    }

    private Object createGroupUndo(final Object actionContext, final String label) throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                actionContext,
                "actionManagerN",
                "actionManagerNCreateGroupUndo",
                TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_OBJ);
        if (mh != null) {
            return TemporaryDeformHostBindings.invokeHandle(mh, actionContext, label);
        }
        return TemporaryDeformHostBindings.invokePublic(
                actionContext, HOST_BEGIN_NATIVE_UNDO_GROUP_METHOD, new Class<?>[] {String.class}, label);
    }

    private void notifyLiveUpdate(final Object actionContext) throws ReflectiveOperationException {
        final Object view = bindings.invoke0(
                "actionManagerBase", "actionManagerBaseGetViewContext", actionContext, HOST_MODELING_VIEW);
        final Object pack = bindings.invoke0("viewContext", "viewContextGetCompletePack", view, "getCompletePack");
        bindings.invokeVoidBool("completePack", "completePackUpdateParameter", pack, "updateParameter", false);
        requestRepaintCallback.run();
    }

    private void finishNativeUndoStroke(final Object actionContext) throws ReflectiveOperationException {
        if (bindings.isHostInstance("actionManagerN", actionContext)) {
            final MethodHandle bound = bindings.resolveStaticCallFor(
                    actionContext.getClass(), "actionManagerNRefreshDefault", MT_REFRESH_DEFAULT);
            if (bound != null) {
                TemporaryDeformHostBindings.invokeHandle(
                        bound, actionContext, false, false, null, REFRESH_ACTION_DEFAULT_MASK, null);
                return;
            }
        }
        final Class<?> baseClass = classes.load(ACTION_BASE_CLASS);
        final Class<?> fn1Class = classes.load("kotlin.jvm.functions.Function1");
        TemporaryDeformHostBindings.invokePublicStatic(
                baseClass,
                HOST_FINISH_NATIVE_UNDO_COMMIT_METHOD,
                new Class<?>[] {baseClass, boolean.class, boolean.class, fn1Class, int.class, Object.class},
                actionContext,
                false,
                false,
                null,
                REFRESH_ACTION_DEFAULT_MASK,
                null);
    }

    private void ensureSceneEntities(final int lineCount, final int pointCount) {
        try {
            if (lineEntities.size() < lineCount) {
                final Class<?> linesClass = classes.load(SIMPLE_LINES_ENTITY_CLASS);
                final Class<?> shaderClass = classes.load(GSHADER_CLASS);
                final Object shader = resolveLineShader();
                final MethodHandle boundCtor = bindings.resolveConstructFor(
                        linesClass, "simpleLinesEntityCtor", TemporaryDeformHostBindings.MT_CTOR_2_OBJ);
                while (lineEntities.size() < lineCount) {
                    final Object entity = boundCtor != null
                            ? TemporaryDeformHostBindings.invokeHandle(boundCtor, LINE_ENTITY_NAME, shader)
                            : TemporaryDeformHostBindings.constructPublic(
                                    linesClass, new Class<?>[] {String.class, shaderClass}, LINE_ENTITY_NAME, shader);
                    final Object renderer = bindings.invoke0("entity", "entityGetRenderer", entity, "getRenderer");
                    applyOverlaySortingLayer(renderer);
                    bindings.invokeVoidInt(
                            "renderer",
                            "rendererSetOrderInLayer",
                            renderer,
                            "setOrderInLayer",
                            LINE_RENDER_ORDER + lineEntities.size());
                    lineEntities.add(entity);
                }
            }
            if (pointEntities.size() < pointCount) {
                final Class<?> pointsClass = classes.load(SIMPLE_POINTS_ENTITY_CLASS);
                final Class<?> shaderClass = classes.load(GSHADER_CLASS);
                final Object shader = resolvePointShader();
                final MethodHandle boundCtor = bindings.resolveConstructFor(
                        pointsClass, "simplePointsEntityCtor", TemporaryDeformHostBindings.MT_CTOR_2_OBJ);
                while (pointEntities.size() < pointCount) {
                    final Object entity = boundCtor != null
                            ? TemporaryDeformHostBindings.invokeHandle(boundCtor, POINT_ENTITY_NAME, shader)
                            : TemporaryDeformHostBindings.constructPublic(
                                    pointsClass, new Class<?>[] {String.class, shaderClass}, POINT_ENTITY_NAME, shader);
                    final Object renderer = bindings.invoke0(
                            "simplePointsEntity", "simplePointsGetPointRenderer", entity, "getPointRenderer");
                    bindings.invokeVoidInt(
                            "renderer",
                            "rendererSetOrderInLayer",
                            renderer,
                            "setOrderInLayer",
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
            final Object model =
                    bindings.invoke0("modelingViewContext", "modelingViewContextGetModel", modelingView, "getModel");
            final Object children = bindings.invoke0("entity", "entityGetChildren", model, "getChildren");
            final Object sceneGraph =
                    bindings.invoke0("viewContext", "viewContextGetSceneGraph", modelingView, "getSceneGraph");
            final Class<?> entitiesClass = classes.load(ENTITIES_CLASS);
            final Class<?> entityClass = classes.load(GENTITY_CLASS);
            final MethodHandle boundAdd =
                    bindings.resolveStaticCallFor(entitiesClass, "entitiesAddDefault", MT_ADD_ENTITY_DEFAULT);
            final Method fallbackAdd = boundAdd == null
                    ? TemporaryDeformHostBindings.publicMethod(
                            entitiesClass,
                            hostSymbol("entities.addDefault"),
                            entitiesClass,
                            entityClass,
                            int.class,
                            int.class,
                            Object.class)
                    : null;
            for (final Object entity : entities) {
                if (boundAdd != null) {
                    TemporaryDeformHostBindings.invokeHandle(
                            boundAdd, children, entity, 0, ADD_ENTITY_DEFAULT_MASK, null);
                } else {
                    TemporaryDeformHostBindings.invokeMethod(
                            fallbackAdd, null, children, entity, 0, ADD_ENTITY_DEFAULT_MASK, null);
                }
                bindings.invokeVoidObj(
                        "sceneGraph", "sceneGraphSetVolatile", sceneGraph, "setVolatile", entityClass, entity);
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
            final Object model = bindings.invoke0(
                    "modelingViewContext", "modelingViewContextGetModel", boundModelingView, "getModel");
            final Object children = bindings.invoke0("entity", "entityGetChildren", model, "getChildren");
            final MethodHandle boundRemove = bindings.resolveVirtualFor(
                    children, "entities", "entitiesRemove", TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_VOID);
            final Method fallbackRemove = boundRemove == null
                    ? TemporaryDeformHostBindings.publicMethod(children.getClass(), "remove", Object.class)
                    : null;
            for (final Object entity : lineEntities) {
                if (boundRemove != null) {
                    TemporaryDeformHostBindings.invokeHandle(boundRemove, children, entity);
                } else {
                    TemporaryDeformHostBindings.invokeMethod(fallbackRemove, children, entity);
                }
            }
            for (final Object entity : pointEntities) {
                if (boundRemove != null) {
                    TemporaryDeformHostBindings.invokeHandle(boundRemove, children, entity);
                } else {
                    TemporaryDeformHostBindings.invokeMethod(fallbackRemove, children, entity);
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void uploadLineLayer(final Object entity, final TemporaryDeformRenderScene.LineLayer layer)
            throws ReflectiveOperationException {
        final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
        final ArrayList<ArrayList<Object>> nativeLines =
                new ArrayList<>(layer.polylines().size());
        for (final List<Point2> polyline : layer.polylines()) {
            final ArrayList<Object> nativeLine = new ArrayList<>(polyline.size());
            for (final Point2 p : polyline) {
                nativeLine.add(bindings.newVec2(vecClass, p.x(), p.y()));
            }
            nativeLines.add(nativeLine);
        }
        final Object color = toNativeColor(layer.color());
        final Object shader = resolveLineShader();
        invokeSetupLineFromLines(entity, nativeLines, color, layer.width(), shader);
    }

    private void clearLineEntity(final Object entity) throws ReflectiveOperationException {
        final Object color = toNativeColor(new UiColor(0.0F, 0.0F, 0.0F, 0.0F));
        final Object shader = resolveLineShader();
        invokeSetupLineFromLines(entity, new ArrayList<>(), color, 1.0F, shader);
    }

    private void invokeSetupLineFromLines(
            final Object entity,
            final ArrayList<?> nativeLines,
            final Object color,
            final float width,
            final Object shader)
            throws ReflectiveOperationException {
        final MethodHandle mh =
                bindings.resolveVirtualFor(entity, "simpleLinesEntity", "simpleLinesSetupFromLines", MT_SETUP_LINES);
        if (mh != null) {
            TemporaryDeformHostBindings.invokeHandle(mh, entity, nativeLines, color, width, shader, LINE_DRAW_MODE);
            return;
        }
        TemporaryDeformHostBindings.invokePublic(
                entity,
                "setupLineFromLines",
                new Class<?>[] {ArrayList.class, color.getClass(), float.class, shader.getClass(), int.class},
                nativeLines,
                color,
                width,
                shader,
                LINE_DRAW_MODE);
    }

    private void uploadPointLayer(final Object entity, final TemporaryDeformRenderScene.PointLayer layer)
            throws ReflectiveOperationException {
        final Object renderer =
                bindings.invoke0("simplePointsEntity", "simplePointsGetPointRenderer", entity, "getPointRenderer");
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
        bindings.invokeVoidInt("pointRenderer", "pointRendererSetStep", renderer, "setStep", POINT_STEP_2D);
        bindings.invokeVoidInt("pointRenderer", "pointRendererSetPointCount", renderer, "setPointCount", count);
        bindings.invokeVoidFloat(
                "pointRenderer", "pointRendererSetPointSize", renderer, "setPointSize", (float) layer.pixelSize());
        bindings.invokeVoidObj(
                "pointRenderer", "pointRendererSetPositions", renderer, "setPositions", float[].class, positions);
        bindings.invokeVoidObj(
                "pointRenderer", "pointRendererSetIndices", renderer, "setIndices", int[].class, indices);
        applyOverlaySortingLayer(renderer);
        refreshPointMeshAndBuffers(renderer);
        applyPointMaterial(renderer, layer.fillColor(), layer.borderColor());
    }

    private void clearPointEntity(final Object entity) throws ReflectiveOperationException {
        final Object renderer =
                bindings.invoke0("simplePointsEntity", "simplePointsGetPointRenderer", entity, "getPointRenderer");
        bindings.invokeVoidInt("pointRenderer", "pointRendererSetPointCount", renderer, "setPointCount", 0);
        bindings.invokeVoidObj(
                "pointRenderer", "pointRendererSetPositions", renderer, "setPositions", float[].class, new float[0]);
        bindings.invokeVoidObj(
                "pointRenderer", "pointRendererSetIndices", renderer, "setIndices", int[].class, new int[0]);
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
            final Object instance =
                    bindings.readHostStaticField("sortingLayerUiInstance", uiLayer.get(), DEFAULT_COLOR_NAME);
            final MethodHandle mh = bindings.resolveVirtualFor(
                    renderer, "renderer", "rendererSetSortingLayer", TemporaryDeformHostBindings.MT_OBJ_OBJ_TO_VOID);
            if (mh != null) {
                TemporaryDeformHostBindings.invokeHandle(mh, renderer, instance);
                return;
            }
            final Method setter = TemporaryDeformHostBindings.optionalPublicMethod(
                    renderer.getClass(), hostSymbol("agRenderer.setSortingLayer"), layerBase.get());
            if (setter != null) {
                TemporaryDeformHostBindings.invokeMethod(setter, renderer, instance);
            }
        } catch (ReflectiveOperationException ignored) {
        }
    }

    private void refreshPointMeshAndBuffers(final Object renderer) throws ReflectiveOperationException {
        final Class<?> rendererClass = renderer.getClass();
        if (bindings.isHostInstance("pointRenderer", renderer)) {
            bindings.invokeVoid0("pointRenderer", "pointRendererUpdateMeshData", renderer, "updateMeshData");
        } else {
            final Method updateMeshData =
                    TemporaryDeformHostBindings.optionalPublicMethod(rendererClass, "updateMeshData");
            if (updateMeshData != null) {
                TemporaryDeformHostBindings.invokeMethod(updateMeshData, renderer);
            } else {
                final Object meshUpdated =
                        TemporaryDeformHostBindings.invokePublic(renderer, "getMeshUpdated", new Class<?>[0]);
                TemporaryDeformHostBindings.invokePublic(meshUpdated, "invoke", new Class<?>[0]);
            }
        }
        final Object posBuffer;
        if (bindings.isHostInstance("pointRenderer", renderer)) {
            posBuffer = bindings.invoke0(
                    "pointRenderer", "pointRendererGetPositionsBuffer", renderer, "getPositionsBuffer");
        } else {
            final Method getPositionsBuffer =
                    TemporaryDeformHostBindings.optionalPublicMethod(rendererClass, "getPositionsBuffer");
            posBuffer = getPositionsBuffer != null
                    ? TemporaryDeformHostBindings.invokeMethod(getPositionsBuffer, renderer)
                    : null;
        }
        if (posBuffer != null) {
            if (bindings.isHostInstance("floatBuffer", posBuffer)) {
                bindings.invokeVoid0("floatBuffer", "floatBufferUpload", posBuffer, HOST_POSITION_BUFFER_REFLOW_METHOD);
            } else {
                final Method reflow = TemporaryDeformHostBindings.optionalPublicMethod(
                        posBuffer.getClass(), HOST_POSITION_BUFFER_REFLOW_METHOD);
                if (reflow != null) {
                    TemporaryDeformHostBindings.invokeMethod(reflow, posBuffer);
                }
            }
        }
    }

    void applyPointMaterial(final Object renderer, final UiColor fillColor, final UiColor borderColor)
            throws ReflectiveOperationException {
        final Object material = bindings.invoke0("renderer", "rendererGetMaterial", renderer, "getMaterial");
        if (material == null) {
            return;
        }
        final Class<?> materialClass = classes.load(GMATERIAL_CLASS);
        final Class<?> colorClass = classes.load(CCOLOR_CLASS);
        final Class<?> vec4Class = classes.load(GVECTOR4_CLASS);
        final MethodHandle boundPremultiply =
                bindings.resolveStaticCallFor(colorClass, "colorToPremultipliedDefault", MT_PREMULTIPLY_DEFAULT);
        final Object inner;
        final Object outer;
        if (boundPremultiply != null) {
            inner = TemporaryDeformHostBindings.invokeHandle(
                    boundPremultiply, toNativeColor(fillColor), 0.0F, 0.0F, 0.0F, 0.0F, PREMULTIPLY_DEFAULT_MASK, null);
            outer = TemporaryDeformHostBindings.invokeHandle(
                    boundPremultiply,
                    toNativeColor(borderColor),
                    0.0F,
                    0.0F,
                    0.0F,
                    0.0F,
                    PREMULTIPLY_DEFAULT_MASK,
                    null);
        } else {
            final Method premultiply = TemporaryDeformHostBindings.publicMethod(
                    colorClass,
                    hostSymbol("color.toPremultipliedDefault"),
                    colorClass,
                    float.class,
                    float.class,
                    float.class,
                    float.class,
                    int.class,
                    Object.class);
            inner = TemporaryDeformHostBindings.invokeMethod(
                    premultiply,
                    null,
                    toNativeColor(fillColor),
                    0.0F,
                    0.0F,
                    0.0F,
                    0.0F,
                    PREMULTIPLY_DEFAULT_MASK,
                    null);
            outer = TemporaryDeformHostBindings.invokeMethod(
                    premultiply,
                    null,
                    toNativeColor(borderColor),
                    0.0F,
                    0.0F,
                    0.0F,
                    0.0F,
                    PREMULTIPLY_DEFAULT_MASK,
                    null);
        }
        writeMaterialColor(materialClass, material, colorClass, UNIFORM_INNER_COLOR, inner);
        writeMaterialColor(materialClass, material, colorClass, UNIFORM_OUTER_COLOR, outer);

        // Cubism point shaders read 4 normalized step thresholds for inner/outer ring blending.
        final MethodHandle boundVec4Ctor =
                bindings.resolveConstructFor(vec4Class, "vec4Ctor", TemporaryDeformHostBindings.MT_CTOR_0);
        final Object steps = boundVec4Ctor != null
                ? TemporaryDeformHostBindings.invokeHandle(boundVec4Ctor)
                : TemporaryDeformHostBindings.constructPublic(vec4Class, new Class<?>[0]);
        setVec4Component(steps, 0, POINT_STEP_0);
        setVec4Component(steps, 1, POINT_STEP_1);
        setVec4Component(steps, 2, POINT_STEP_2);
        setVec4Component(steps, 3, POINT_STEP_3);
        writeMaterialVector4(materialClass, material, vec4Class, UNIFORM_POINT_STEPS, steps);
    }

    private void setVec4Component(final Object vec4, final int index, final float value)
            throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                vec4, "vec4", "vec4Set", TemporaryDeformHostBindings.MT_OBJ_INT_FLOAT_TO_VOID);
        if (mh != null) {
            try {
                mh.invokeExact(vec4, index, value);
                return;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
        }
        TemporaryDeformHostBindings.invokePublic(vec4, "set", new Class<?>[] {int.class, float.class}, index, value);
    }

    private void writeMaterialColor(
            final Class<?> materialClass,
            final Object material,
            final Class<?> colorClass,
            final String uniformName,
            final Object color)
            throws ReflectiveOperationException {
        if (bindings.isHostInstance("material", material)) {
            final MethodHandle threeArg = bindings.optionalVirtual(
                    "materialSetColor3", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_OBJ_TO_VOID);
            if (threeArg != null) {
                TemporaryDeformHostBindings.invokeHandle(threeArg, material, uniformName, color, null);
                return;
            }
            final MethodHandle twoArg =
                    bindings.optionalVirtual("materialSetColor2", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_TO_VOID);
            if (twoArg != null) {
                TemporaryDeformHostBindings.invokeHandle(twoArg, material, uniformName, color);
                return;
            }
            if (TemporaryDeformHostBindings.isCubismHostClass(material.getClass())) {
                bindings.requireVirtual("materialSetColor3", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_OBJ_TO_VOID);
            }
        }
        final Method threeArg = TemporaryDeformHostBindings.optionalPublicMethod(
                materialClass, hostSymbol("gMaterial.setColor"), String.class, colorClass, Integer.class);
        if (threeArg != null) {
            TemporaryDeformHostBindings.invokeMethod(threeArg, material, uniformName, color, null);
            return;
        }
        TemporaryDeformHostBindings.invokePublic(
                material, "setColor", new Class<?>[] {String.class, colorClass}, uniformName, color);
    }

    private void writeMaterialVector4(
            final Class<?> materialClass,
            final Object material,
            final Class<?> vec4Class,
            final String uniformName,
            final Object vector4)
            throws ReflectiveOperationException {
        if (bindings.isHostInstance("material", material)) {
            final MethodHandle threeArg = bindings.optionalVirtual(
                    "materialSetVector4_3", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_OBJ_TO_VOID);
            if (threeArg != null) {
                TemporaryDeformHostBindings.invokeHandle(threeArg, material, uniformName, vector4, null);
                return;
            }
            final MethodHandle twoArg = bindings.optionalVirtual(
                    "materialSetVector4_2", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_TO_VOID);
            if (twoArg != null) {
                TemporaryDeformHostBindings.invokeHandle(twoArg, material, uniformName, vector4);
                return;
            }
            if (TemporaryDeformHostBindings.isCubismHostClass(material.getClass())) {
                bindings.requireVirtual("materialSetVector4_3", TemporaryDeformHostBindings.MT_OBJ_OBJ_OBJ_OBJ_TO_VOID);
            }
        }
        final Method threeArg = TemporaryDeformHostBindings.optionalPublicMethod(
                materialClass, hostSymbol("gMaterial.setVector4"), String.class, vec4Class, Integer.class);
        if (threeArg != null) {
            TemporaryDeformHostBindings.invokeMethod(threeArg, material, uniformName, vector4, null);
            return;
        }
        TemporaryDeformHostBindings.invokePublic(
                material, "setVector4", new Class<?>[] {String.class, vec4Class}, uniformName, vector4);
    }

    private Object resolveLineShader() throws ReflectiveOperationException {
        final Class<?> holder = classes.load(SHADER_HOLDER_CLASS, true);
        final Object instance = bindings.readHostStaticField("lineShaderHolderInstance", holder, DEFAULT_COLOR_NAME);
        return bindings.invoke0("lineShaderHolder", "lineShaderHolderGetShader", instance, LINES_SHADER_METHOD);
    }

    private Object resolvePointShader() throws ReflectiveOperationException {
        final Class<?> holder = classes.load(profile.pointShaderClassName(), true);
        final Object instance = bindings.readHostStaticField("pointShaderHolderInstance", holder, DEFAULT_COLOR_NAME);
        return bindings.invoke0(
                "pointShaderHolder", "pointShaderMethodName", instance, profile.pointShaderMethodName());
    }

    private Object resolveNativeCursor(final TemporaryDeformCursor cursor) {
        try {
            final Class<?> holder = classes.load(profile.cursorClassName(), true);
            final Object instance = bindings.readHostStaticField("cursorHolderInstance", holder, DEFAULT_COLOR_NAME);
            if (cursor == TemporaryDeformCursor.DEFAULT) {
                return bindings.invoke0(
                        "cursorHolder", "cursorHolderGetMove", instance, profile.defaultCursorMethodName());
            }
            return bindings.invoke0("cursorHolder", "cursorHolderGetRotate", instance, profile.hoverCursorMethodName());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object resolveWarpHandlerType() {
        try {
            final Class<?> enumClass = classes.load(profile.enumInternalName().replace('/', '.'));
            return bindings.readHostStaticField("handlerTypeWarpHandler", enumClass, WARP_HANDLER_ENUM_CONSTANT);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private Object toNativeColor(final UiColor color) throws ReflectiveOperationException {
        final Class<?> cColorClass = classes.load(CCOLOR_CLASS);
        final MethodHandle boundCtor =
                bindings.resolveConstructFor(cColorClass, "colorCtor", TemporaryDeformHostBindings.MT_CTOR_4_FLOAT);
        if (boundCtor != null) {
            try {
                return boundCtor.invokeExact(color.red(), color.green(), color.blue(), color.alpha());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
        }
        return TemporaryDeformHostBindings.constructPublic(
                cColorClass,
                new Class<?>[] {float.class, float.class, float.class, float.class},
                color.red(),
                color.green(),
                color.blue(),
                color.alpha());
    }

    private int readEditLevel(final Object modelingView) {
        if (modelingView == null) {
            return 2;
        }
        try {
            final Object pack =
                    bindings.invoke0("viewContext", "viewContextGetCompletePack", modelingView, "getCompletePack");
            if (pack != null) {
                if (bindings.isHostInstance("completePack", pack)) {
                    return bindings.invokeInt0("completePack", "completePackGetEditLevel", pack, "getEditLevel");
                }
                final Method getEditLevel = TemporaryDeformHostBindings.optionalPublicMethod(
                        pack.getClass(), hostSymbol("cEAppCtrl.getEditLevel"));
                if (getEditLevel != null) {
                    return ((Number) TemporaryDeformHostBindings.invokeMethod(getEditLevel, pack)).intValue();
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return 2;
    }
}
