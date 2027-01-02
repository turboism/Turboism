package dev.turboism.ui.overlay;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.UiCanvasOverlayAliases;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Pre-bound Cubism Editor host handles for {@link VerifiedCanvasOverlayHostOperations}.
 *
 * <p>Resolves all host classes, constructors, methods, and static fields once from
 * {@code dev/turboism/mapping/host-bindings/canvas-overlay.json} via
 * {@link HostTableHandleBinder}.</p>
 */
final class CanvasOverlayHostBindings {

    private static final String TABLE_NAME = "canvas-overlay";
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

    CanvasOverlayHostBindings(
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
        this.viewContextRepaintCanvas = Objects.requireNonNull(viewContextRepaintCanvas, "viewContextRepaintCanvas");
        this.viewContextGetSceneGraph = Objects.requireNonNull(viewContextGetSceneGraph, "viewContextGetSceneGraph");
        this.actionManagerGetViewContext =
                Objects.requireNonNull(actionManagerGetViewContext, "actionManagerGetViewContext");
        this.actionPackMouse = Objects.requireNonNull(actionPackMouse, "actionPackMouse");
        this.actionPackKey = Objects.requireNonNull(actionPackKey, "actionPackKey");
        this.actionPackIsMouseMoved = Objects.requireNonNull(actionPackIsMouseMoved, "actionPackIsMouseMoved");
        this.actionPackIsMousePressed = Objects.requireNonNull(actionPackIsMousePressed, "actionPackIsMousePressed");
        this.actionPackIsMouseDragged = Objects.requireNonNull(actionPackIsMouseDragged, "actionPackIsMouseDragged");
        this.actionPackIsMouseReleased = Objects.requireNonNull(actionPackIsMouseReleased, "actionPackIsMouseReleased");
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
        this.pointRendererSetPointSize = Objects.requireNonNull(pointRendererSetPointSize, "pointRendererSetPointSize");
        this.pointRendererSetPositions = Objects.requireNonNull(pointRendererSetPositions, "pointRendererSetPositions");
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
        this.lineShaderInstanceGetter = Objects.requireNonNull(lineShaderInstanceGetter, "lineShaderInstanceGetter");
        this.lineShaderMethod = Objects.requireNonNull(lineShaderMethod, "lineShaderMethod");
        this.pointShaderInstanceGetter = Objects.requireNonNull(pointShaderInstanceGetter, "pointShaderInstanceGetter");
        this.pointShaderMethod = Objects.requireNonNull(pointShaderMethod, "pointShaderMethod");
        this.sortingLayerUiGetter = Objects.requireNonNull(sortingLayerUiGetter, "sortingLayerUiGetter");
    }

    static CanvasOverlayHostBindings bindFromResolver(final VerifiedMemberResolver resolver) {
        final String cubismVersion = resolver.cubismVersion();
        final HostTableHandleBinder binder =
                HostTableHandleBinder.forVersion(TABLE_NAME, cubismVersion, resolver.hostClassLoader());
        try {
            return from(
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

    static CanvasOverlayHostBindings from(
            final VerifiedMethodCallSite modelingViewGetModel,
            final VerifiedMethodCallSite viewContextRepaintCanvas,
            final VerifiedMethodCallSite viewContextGetSceneGraph,
            final VerifiedMethodCallSite actionManagerGetViewContext,
            final HostTableHandleBinder binder)
            throws HostHandles.HostMemberRefused {
        return new CanvasOverlayHostBindings(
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
                binder.optionalVirtual("entitiesRemove", MethodType.methodType(void.class, Object.class, Object.class)),
                binder.virtual(
                        "sceneGraphSetVolatileMethod", MethodType.methodType(void.class, Object.class, Object.class)),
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
                binder.virtual("rendererSetOrderInLayer", MethodType.methodType(void.class, Object.class, int.class)),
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
                        "pointRendererSetIndicesMethod", MethodType.methodType(void.class, Object.class, int[].class)),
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
