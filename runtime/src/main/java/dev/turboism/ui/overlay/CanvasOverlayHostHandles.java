package dev.turboism.ui.overlay;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import dev.turboism.mapping.verification.UiCanvasOverlayAliases;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.Map;

/**
 * Pre-bound exact-signature {@link MethodHandle} table for {@link VerifiedCanvasOverlayHostOperations}.
 *
 * <p>Resolves all host classes, constructors, and methods once during initialization using the
 * externalized {@code canvas-overlay.json} and {@code host-symbols.json} tables, avoiding
 * per-frame reflective lookups on the render and pointer hot paths.</p>
 */
record CanvasOverlayHostHandles(
        String modelingViewBinaryName,
        Class<?> modelingViewClass,
        MethodHandle modelGetChildren,
        MethodHandle entitiesAddDefault,
        MethodHandle sceneGraphSetVolatile,
        MethodHandle actionPackPosOnCanvas,
        MethodHandle posVecGetX,
        MethodHandle posVecGetY,
        MethodHandle actionPackShift,
        MethodHandle actionPackCtrl,
        MethodHandle actionPackAlt,
        MethodHandle actionPackIsMousePressed,
        MethodHandle actionPackIsMouseDragged,
        MethodHandle actionPackIsMouseMoved,
        MethodHandle actionPackIsMouseReleased,
        MethodHandle actionPackMouse,
        MethodHandle mouseEventAwt,
        MethodHandle actionPackKey,
        MethodHandle keyEventAwt,
        MethodHandle vec2Ctor,
        MethodHandle colorCtor,
        MethodHandle simpleLinesCtor,
        MethodHandle simpleLinesGetRenderer,
        MethodHandle lineRendererSetOrderInLayer,
        MethodHandle lineRendererSetSortingLayer,
        MethodHandle simpleLinesSetup,
        MethodHandle simplePointsCtor,
        MethodHandle simplePointsGetPointRenderer,
        MethodHandle pointRendererSetOrderInLayer,
        MethodHandle pointRendererSetSortingLayer,
        MethodHandle pointRendererSetStep,
        MethodHandle pointRendererSetPointCount,
        MethodHandle pointRendererSetPointSize,
        MethodHandle pointRendererSetPositions,
        MethodHandle pointRendererSetIndices,
        MethodHandle pointRendererUpdateMeshData,
        MethodHandle pointRendererGetMeshUpdated,
        MethodHandle meshUpdatedInvoke,
        MethodHandle pointRendererGetPositionsBuffer,
        MethodHandle floatBufferUpload,
        MethodHandle pointRendererGetMaterial,
        MethodHandle colorToPremultipliedDefault,
        MethodHandle vec4Ctor,
        MethodHandle vec4Set,
        MethodHandle materialSetColor3Arg,
        MethodHandle materialSetColor2Arg,
        MethodHandle materialSetVector43Arg,
        MethodHandle materialSetVector42Arg,
        MethodHandle lineShaderMethod,
        MethodHandle pointShaderMethod) {

    private static final MethodType MT_OBJ_VOID = MethodType.methodType(void.class, Object.class);
    private static final MethodType MT_OBJ_OBJ = MethodType.methodType(Object.class, Object.class);
    private static final MethodType MT_OBJ_BOOL = MethodType.methodType(boolean.class, Object.class);
    private static final MethodType MT_OBJ_FLOAT = MethodType.methodType(float.class, Object.class);
    private static final MethodType MT_OBJ_INT_VOID = MethodType.methodType(void.class, Object.class, int.class);
    private static final MethodType MT_OBJ_FLOAT_VOID = MethodType.methodType(void.class, Object.class, float.class);
    private static final MethodType MT_OBJ_OBJ_VOID = MethodType.methodType(void.class, Object.class, Object.class);
    private static final MethodType MT_OBJ_FLOATARRAY_VOID =
            MethodType.methodType(void.class, Object.class, float[].class);
    private static final MethodType MT_OBJ_INTARRAY_VOID = MethodType.methodType(void.class, Object.class, int[].class);
    private static final MethodType MT_OBJ_INT_FLOAT_VOID =
            MethodType.methodType(void.class, Object.class, int.class, float.class);
    private static final MethodType MT_FLOAT2_OBJ = MethodType.methodType(Object.class, float.class, float.class);
    private static final MethodType MT_FLOAT4_OBJ =
            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class);
    private static final MethodType MT_ZERO_OBJ = MethodType.methodType(Object.class);
    private static final MethodType MT_STR_OBJ_OBJ = MethodType.methodType(Object.class, String.class, Object.class);
    private static final MethodType MT_SETUP_LINES = MethodType.methodType(
            void.class, Object.class, ArrayList.class, Object.class, float.class, Object.class, int.class);
    private static final MethodType MT_ADD_DEFAULT =
            MethodType.methodType(void.class, Object.class, Object.class, int.class, int.class, Object.class);
    private static final MethodType MT_PREMULTIPLY = MethodType.methodType(
            Object.class, Object.class, float.class, float.class, float.class, float.class, int.class, Object.class);
    private static final MethodType MT_MATERIAL_SET_3 =
            MethodType.methodType(void.class, Object.class, String.class, Object.class, Integer.class);
    private static final MethodType MT_MATERIAL_SET_2 =
            MethodType.methodType(void.class, Object.class, String.class, Object.class);

    static CanvasOverlayHostHandles bind(
            final VerifiedMemberResolver resolver, final ClassLoader hostLoader, final Map<String, String> table) {
        final String modelingViewBinaryName =
                tableValue(table, "modelingViewInternalName").replace('/', '.');
        final Class<?> modelingViewClass = loadHostClassOrNull(hostLoader, modelingViewBinaryName);
        final Class<?> actionPackClass = loadHostClassOrNull(
                hostLoader, tableValue(table, "actionPackInternalName").replace('/', '.'));
        final Class<?> entityClass = loadHostClassOrNull(hostLoader, tableValue(table, "entityClassName"));
        final Class<?> entitiesClass = loadHostClassOrNull(hostLoader, tableValue(table, "entitiesClassName"));
        final Class<?> vec2Class = loadHostClassOrNull(hostLoader, tableValue(table, "vec2ClassName"));
        final Class<?> vec4Class = loadHostClassOrNull(hostLoader, tableValue(table, "vec4ClassName"));
        final Class<?> colorClass = loadHostClassOrNull(hostLoader, tableValue(table, "colorClassName"));
        final Class<?> shaderClass = loadHostClassOrNull(hostLoader, tableValue(table, "shaderClassName"));
        final Class<?> materialClass = loadHostClassOrNull(hostLoader, tableValue(table, "materialClassName"));
        final Class<?> simpleLinesClass =
                loadHostClassOrNull(hostLoader, tableValue(table, "simpleLinesEntityClassName"));
        final Class<?> simplePointsClass =
                loadHostClassOrNull(hostLoader, tableValue(table, "simplePointsEntityClassName"));
        final Class<?> sortingLayerBaseClass = loadHostClassOrNull(hostLoader, symbolValue("sortingLayerClass"));
        final Class<?> lineShaderClass = loadHostClassOrNull(hostLoader, tableValue(table, "lineShaderClassName"));
        final Class<?> pointShaderClass = loadHostClassOrNull(hostLoader, tableValue(table, "pointShaderClassName"));

        final Class<?> modelClass =
                loadReturnTypeFromSelector(resolver, hostLoader, UiCanvasOverlayAliases.MODELING_VIEW_GET_MODEL);
        final MethodHandle modelGetChildren = bindMethod(modelClass, symbolValue("gEntity.getChildren"), MT_OBJ_OBJ);
        final MethodHandle entitiesAddDefault = (entitiesClass != null && entityClass != null)
                ? bindMethod(
                        entitiesClass,
                        symbolValue("entities.addDefault"),
                        MT_ADD_DEFAULT,
                        entitiesClass,
                        entityClass,
                        int.class,
                        int.class,
                        Object.class)
                : null;
        final Class<?> sceneGraphClass =
                loadReturnTypeFromSelector(resolver, hostLoader, UiCanvasOverlayAliases.VIEW_CONTEXT_GET_SCENE_GRAPH);
        final MethodHandle sceneGraphSetVolatile = (sceneGraphClass != null && entityClass != null)
                ? bindMethod(
                        sceneGraphClass, tableValue(table, "sceneGraphSetVolatileMethod"), MT_OBJ_OBJ_VOID, entityClass)
                : null;

        final MethodHandle posOnCanvasRaw = actionPackClass != null
                ? HostHandleBinder.optionalMethod(actionPackClass, tableValue(table, "actionPackPosOnCanvasMethod"))
                        .orElse(null)
                : null;
        final MethodHandle actionPackPosOnCanvas = adapt(posOnCanvasRaw, MT_OBJ_OBJ);
        final Class<?> posVecClass =
                posOnCanvasRaw != null ? posOnCanvasRaw.type().returnType() : vec2Class;
        final MethodHandle posVecGetX = bindMethod(posVecClass, "getX", MT_OBJ_FLOAT);
        final MethodHandle posVecGetY = bindMethod(posVecClass, "getY", MT_OBJ_FLOAT);
        final MethodHandle actionPackShift =
                bindMethod(actionPackClass, tableValue(table, "actionPackShiftMethod"), MT_OBJ_BOOL);
        final MethodHandle actionPackCtrl =
                bindMethod(actionPackClass, tableValue(table, "actionPackCtrlMethod"), MT_OBJ_BOOL);
        final MethodHandle actionPackAlt =
                bindMethod(actionPackClass, tableValue(table, "actionPackAltMethod"), MT_OBJ_BOOL);
        final MethodHandle actionPackIsMousePressed =
                bindMethod(actionPackClass, tableValue(table, "actionPackIsMousePressedMethod"), MT_OBJ_BOOL);
        final MethodHandle actionPackIsMouseDragged =
                bindMethod(actionPackClass, tableValue(table, "actionPackIsMouseDraggedMethod"), MT_OBJ_BOOL);
        final MethodHandle actionPackIsMouseMoved =
                bindMethod(actionPackClass, tableValue(table, "actionPackIsMouseMovedMethod"), MT_OBJ_BOOL);
        final MethodHandle actionPackIsMouseReleased =
                bindMethod(actionPackClass, tableValue(table, "actionPackIsMouseReleasedMethod"), MT_OBJ_BOOL);
        final MethodHandle mouseRaw = actionPackClass != null
                ? HostHandleBinder.optionalMethod(actionPackClass, tableValue(table, "actionPackMouseMethod"))
                        .orElse(null)
                : null;
        final MethodHandle actionPackMouse = adapt(mouseRaw, MT_OBJ_OBJ);
        final MethodHandle mouseEventAwt = mouseRaw != null
                ? bindMethod(mouseRaw.type().returnType(), tableValue(table, "mouseEventAwtMethod"), MT_OBJ_OBJ)
                : null;
        final MethodHandle keyRaw = actionPackClass != null
                ? HostHandleBinder.optionalMethod(actionPackClass, tableValue(table, "actionPackKeyMethod"))
                        .orElse(null)
                : null;
        final MethodHandle actionPackKey = adapt(keyRaw, MT_OBJ_OBJ);
        final MethodHandle keyEventAwt = keyRaw != null
                ? bindMethod(keyRaw.type().returnType(), tableValue(table, "keyEventAwtMethod"), MT_OBJ_OBJ)
                : null;

        final MethodHandle vec2Ctor = bindConstructor(vec2Class, MT_FLOAT2_OBJ, float.class, float.class);
        final MethodHandle colorCtor =
                bindConstructor(colorClass, MT_FLOAT4_OBJ, float.class, float.class, float.class, float.class);
        final MethodHandle simpleLinesCtor = (simpleLinesClass != null && shaderClass != null)
                ? bindConstructor(simpleLinesClass, MT_STR_OBJ_OBJ, String.class, shaderClass)
                : null;
        final MethodHandle linesGetRendererRaw = bindRawMethod(simpleLinesClass, "getRenderer");
        final MethodHandle simpleLinesGetRenderer = adapt(linesGetRendererRaw, MT_OBJ_OBJ);
        final Class<?> lineRendererClass =
                linesGetRendererRaw != null ? linesGetRendererRaw.type().returnType() : null;
        final MethodHandle lineRendererSetOrderInLayer =
                bindMethod(lineRendererClass, "setOrderInLayer", MT_OBJ_INT_VOID, int.class);
        final MethodHandle lineRendererSetSortingLayer = (lineRendererClass != null && sortingLayerBaseClass != null)
                ? bindMethod(
                        lineRendererClass,
                        symbolValue("agRenderer.setSortingLayer"),
                        MT_OBJ_OBJ_VOID,
                        sortingLayerBaseClass)
                : null;
        final MethodHandle simpleLinesSetup = (simpleLinesClass != null && colorClass != null && shaderClass != null)
                ? bindMethod(
                        simpleLinesClass,
                        tableValue(table, "simpleLinesSetupMethod"),
                        MT_SETUP_LINES,
                        ArrayList.class,
                        colorClass,
                        float.class,
                        shaderClass,
                        int.class)
                : null;

        final MethodHandle simplePointsCtor = (simplePointsClass != null && shaderClass != null)
                ? bindConstructor(simplePointsClass, MT_STR_OBJ_OBJ, String.class, shaderClass)
                : null;
        final MethodHandle pointsGetRendererRaw = bindRawMethod(simplePointsClass, "getPointRenderer");
        final MethodHandle simplePointsGetPointRenderer = adapt(pointsGetRendererRaw, MT_OBJ_OBJ);
        final Class<?> pointRendererClass =
                pointsGetRendererRaw != null ? pointsGetRendererRaw.type().returnType() : null;
        final MethodHandle pointRendererSetOrderInLayer =
                bindMethod(pointRendererClass, "setOrderInLayer", MT_OBJ_INT_VOID, int.class);
        final MethodHandle pointRendererSetSortingLayer = (pointRendererClass != null && sortingLayerBaseClass != null)
                ? bindMethod(
                        pointRendererClass,
                        symbolValue("agRenderer.setSortingLayer"),
                        MT_OBJ_OBJ_VOID,
                        sortingLayerBaseClass)
                : null;
        final MethodHandle pointRendererSetStep = bindMethod(pointRendererClass, "setStep", MT_OBJ_INT_VOID, int.class);
        final MethodHandle pointRendererSetPointCount =
                bindMethod(pointRendererClass, "setPointCount", MT_OBJ_INT_VOID, int.class);
        final MethodHandle pointRendererSetPointSize = bindMethod(
                pointRendererClass,
                tableValue(table, "pointRendererSetPointSizeMethod"),
                MT_OBJ_FLOAT_VOID,
                float.class);
        final MethodHandle pointRendererSetPositions = bindMethod(
                pointRendererClass,
                tableValue(table, "pointRendererSetPositionsMethod"),
                MT_OBJ_FLOATARRAY_VOID,
                float[].class);
        final MethodHandle pointRendererSetIndices = bindMethod(
                pointRendererClass,
                tableValue(table, "pointRendererSetIndicesMethod"),
                MT_OBJ_INTARRAY_VOID,
                int[].class);
        final MethodHandle pointRendererUpdateMeshData =
                bindMethod(pointRendererClass, tableValue(table, "pointRendererUpdateMeshDataMethod"), MT_OBJ_VOID);
        final MethodHandle getMeshUpdatedRaw = bindRawMethod(pointRendererClass, "getMeshUpdated");
        final MethodHandle pointRendererGetMeshUpdated = adapt(getMeshUpdatedRaw, MT_OBJ_OBJ);
        final MethodHandle meshUpdatedInvoke = getMeshUpdatedRaw != null
                ? bindMethod(getMeshUpdatedRaw.type().returnType(), "invoke", MT_OBJ_VOID)
                : null;
        final MethodHandle getPosBufRaw =
                bindRawMethod(pointRendererClass, tableValue(table, "pointRendererGetPositionsBufferMethod"));
        final MethodHandle pointRendererGetPositionsBuffer = adapt(getPosBufRaw, MT_OBJ_OBJ);
        final MethodHandle floatBufferUpload = getPosBufRaw != null
                ? bindMethod(
                        getPosBufRaw.type().returnType(), tableValue(table, "floatBufferUploadMethod"), MT_OBJ_VOID)
                : null;
        final MethodHandle pointRendererGetMaterial =
                bindMethod(pointRendererClass, symbolValue("aGRenderer.getMaterial"), MT_OBJ_OBJ);

        final MethodHandle colorToPremultipliedDefault = colorClass != null
                ? bindMethod(
                        colorClass,
                        symbolValue("color.toPremultipliedDefault"),
                        MT_PREMULTIPLY,
                        colorClass,
                        float.class,
                        float.class,
                        float.class,
                        float.class,
                        int.class,
                        Object.class)
                : null;
        final MethodHandle vec4Ctor = bindConstructor(vec4Class, MT_ZERO_OBJ);
        final MethodHandle vec4Set = bindMethod(
                vec4Class, tableValue(table, "vec4SetMethod"), MT_OBJ_INT_FLOAT_VOID, int.class, float.class);
        final MethodHandle materialSetColor3Arg = (materialClass != null && colorClass != null)
                ? bindMethod(
                        materialClass,
                        symbolValue("gMaterial.setColor"),
                        MT_MATERIAL_SET_3,
                        String.class,
                        colorClass,
                        Integer.class)
                : null;
        final MethodHandle materialSetColor2Arg = (materialClass != null && colorClass != null)
                ? bindMethod(
                        materialClass, symbolValue("gMaterial.setColor"), MT_MATERIAL_SET_2, String.class, colorClass)
                : null;
        final MethodHandle materialSetVector43Arg = (materialClass != null && vec4Class != null)
                ? bindMethod(
                        materialClass,
                        symbolValue("gMaterial.setVector4"),
                        MT_MATERIAL_SET_3,
                        String.class,
                        vec4Class,
                        Integer.class)
                : null;
        final MethodHandle materialSetVector42Arg = (materialClass != null && vec4Class != null)
                ? bindMethod(
                        materialClass, symbolValue("gMaterial.setVector4"), MT_MATERIAL_SET_2, String.class, vec4Class)
                : null;
        final MethodHandle lineShaderMethod = bindMethod(lineShaderClass, symbolValue("linesShaderMethod"), MT_OBJ_OBJ);
        final MethodHandle pointShaderMethod =
                bindMethod(pointShaderClass, tableValue(table, "pointShaderMethodName"), MT_OBJ_OBJ);

        return new CanvasOverlayHostHandles(
                modelingViewBinaryName,
                modelingViewClass,
                modelGetChildren,
                entitiesAddDefault,
                sceneGraphSetVolatile,
                actionPackPosOnCanvas,
                posVecGetX,
                posVecGetY,
                actionPackShift,
                actionPackCtrl,
                actionPackAlt,
                actionPackIsMousePressed,
                actionPackIsMouseDragged,
                actionPackIsMouseMoved,
                actionPackIsMouseReleased,
                actionPackMouse,
                mouseEventAwt,
                actionPackKey,
                keyEventAwt,
                vec2Ctor,
                colorCtor,
                simpleLinesCtor,
                simpleLinesGetRenderer,
                lineRendererSetOrderInLayer,
                lineRendererSetSortingLayer,
                simpleLinesSetup,
                simplePointsCtor,
                simplePointsGetPointRenderer,
                pointRendererSetOrderInLayer,
                pointRendererSetSortingLayer,
                pointRendererSetStep,
                pointRendererSetPointCount,
                pointRendererSetPointSize,
                pointRendererSetPositions,
                pointRendererSetIndices,
                pointRendererUpdateMeshData,
                pointRendererGetMeshUpdated,
                meshUpdatedInvoke,
                pointRendererGetPositionsBuffer,
                floatBufferUpload,
                pointRendererGetMaterial,
                colorToPremultipliedDefault,
                vec4Ctor,
                vec4Set,
                materialSetColor3Arg,
                materialSetColor2Arg,
                materialSetVector43Arg,
                materialSetVector42Arg,
                lineShaderMethod,
                pointShaderMethod);
    }

    static MethodHandle requireHandle(final MethodHandle handle, final String label) throws NoSuchMethodException {
        if (handle == null) {
            throw new NoSuchMethodException("Unbound canvas overlay host handle: " + label);
        }
        return handle;
    }

    static String tableValue(final Map<String, String> table, final String key) {
        final String value = table.get(key);
        if (value == null) {
            throw new IllegalStateException("Missing canvas-overlay table key: " + key);
        }
        return value;
    }

    static String symbolValue(final String key) {
        return ReviewedResourceTable.hostSymbol(key);
    }

    private static Class<?> loadReturnTypeFromSelector(
            final VerifiedMemberResolver resolver, final ClassLoader hostLoader, final String alias) {
        final String descriptor = resolver.verifiedSelector(alias).descriptor();
        final int closeParen = descriptor.indexOf(')');
        if (closeParen < 0 || closeParen + 2 >= descriptor.length()) {
            return null;
        }
        final String returnDesc = descriptor.substring(closeParen + 1);
        if (!returnDesc.startsWith("L") || !returnDesc.endsWith(";")) {
            return null;
        }
        return loadHostClassOrNull(
                hostLoader, returnDesc.substring(1, returnDesc.length() - 1).replace('/', '.'));
    }

    private static Class<?> loadHostClassOrNull(final ClassLoader hostLoader, final String binaryName) {
        try {
            return HostClassCache.load(hostLoader, binaryName, false);
        } catch (ClassNotFoundException ignored) {
            return null;
        }
    }

    private static MethodHandle bindRawMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        if (owner == null || name == null) {
            return null;
        }
        return HostHandleBinder.optionalMethod(owner, name, parameterTypes).orElse(null);
    }

    private static MethodHandle bindMethod(
            final Class<?> owner, final String name, final MethodType exactType, final Class<?>... parameterTypes) {
        return adapt(bindRawMethod(owner, name, parameterTypes), exactType);
    }

    private static MethodHandle bindConstructor(
            final Class<?> owner, final MethodType exactType, final Class<?>... parameterTypes) {
        if (owner == null) {
            return null;
        }
        return HostHandleBinder.optionalConstructor(owner, parameterTypes)
                .map(handle -> adapt(handle, exactType))
                .orElse(null);
    }

    private static MethodHandle adapt(final MethodHandle handle, final MethodType exactType) {
        if (handle == null) {
            return null;
        }
        try {
            return handle.asType(exactType);
        } catch (RuntimeException ignored) {
            return null;
        }
    }
}
