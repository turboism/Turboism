package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Objects;

/**
 * Resolved {@link MethodHandle} and host constant bundle for warp-deformer overlay draw acceleration.
 */
public record EditOverlayDrawHandles(
        Class<?> gmesh2Class,
        Class<?> warpPointRefClass,
        Object sortingLayerNormal,
        Object opaqueWhiteColor,
        MethodHandle vec3SetZ,
        MethodHandle entitySetEnabled,
        MethodHandle entityGetTransform,
        MethodHandle transformGetPosition,
        MethodHandle simpleMeshEntityGetContainer,
        MethodHandle simpleMeshEntityGetRenderer,
        MethodHandle meshContainerGetMesh,
        MethodHandle meshRendererGetMaterial,
        MethodHandle simpleLinesEntityGetRenderer,
        MethodHandle lineRendererSetSortingLayer,
        MethodHandle lineRendererGetStep,
        MethodHandle lineRendererSetStep,
        MethodHandle lineRendererGetPositions,
        MethodHandle lineRendererSetPositions,
        MethodHandle lineRendererGetIndices,
        MethodHandle lineRendererSetIndices,
        MethodHandle lineRendererUpdateMeshData,
        MethodHandle lineRendererGetPositionsBuffer,
        MethodHandle pointRendererGetPositions,
        MethodHandle pointRendererGetColors,
        MethodHandle meshGetPositions,
        MethodHandle meshSetPositions,
        MethodHandle meshGetIndices,
        MethodHandle meshSetIndices,
        MethodHandle meshGetColors,
        MethodHandle meshSetColors,
        MethodHandle meshGetPositionsBuffer,
        MethodHandle meshGetIndicesBuffer,
        MethodHandle meshGetUvsBuffer,
        MethodHandle meshGetColorsBuffer,
        MethodHandle floatBufferUpload,
        MethodHandle intBufferUpload,
        MethodHandle materialSetColor,
        MethodHandle colorCtorFloats,
        MethodHandle colorToPremultiplied,
        MethodHandle colorGetRed,
        MethodHandle colorGetGreen,
        MethodHandle colorGetBlue,
        MethodHandle colorGetAlpha,
        MethodHandle selectionGetPointSelector,
        MethodHandle pointSelectorGetSelectedPoints,
        MethodHandle pointSelectorGetWeightMap,
        MethodHandle warpPointRefIndex,
        HostHandles.HostField drawWhiteCornerField,
        HostHandles.HostField drawBlackCornerField,
        HostHandles.HostField drawLineNormalField,
        HostHandles.HostField drawLineSelectedField,
        HostHandles.HostField drawWeightMapField) {

    private static final String BINDING_TABLE = "edit-overlay";

    /**
     * Executes {@code resolve}.
     * @param loader loader
     * @return result
     * @throws ReflectiveOperationException if host classes or members cannot be resolved
     */
    public static EditOverlayDrawHandles resolve(final ClassLoader loader) throws ReflectiveOperationException {
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(BINDING_TABLE, loader);
        final Class<?> warpPointRefClass = binder.loadClass("warpPointRef");
        final Class<?> gmesh2Class = binder.loadClass("gmesh2");

        final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        final MethodType floatUnary = MethodType.methodType(float.class, Object.class);
        final MethodType floatArrUnary = MethodType.methodType(float[].class, Object.class);
        final MethodType intArrUnary = MethodType.methodType(int[].class, Object.class);
        final MethodType voidUnary = MethodType.methodType(void.class, Object.class);

        final MethodHandle vec3SetZ =
                binder.virtual("vec3SetZ", MethodType.methodType(void.class, Object.class, float.class));
        final MethodHandle entitySetEnabled =
                binder.virtual("entitySetEnabled", MethodType.methodType(void.class, Object.class, boolean.class));
        final MethodHandle entityGetTransform = binder.virtual("entityGetTransform", objUnary);
        final MethodHandle transformGetPosition = binder.virtual("transformGetPosition", objUnary);
        final MethodHandle simpleMeshEntityGetContainer = binder.virtual("simpleMeshEntityGetContainer", objUnary);
        final MethodHandle simpleMeshEntityGetRenderer = binder.virtual("simpleMeshEntityGetRenderer", objUnary);
        final MethodHandle meshContainerGetMesh = binder.virtual("meshContainerGetMesh", objUnary);
        final MethodHandle meshRendererGetMaterial = binder.virtual("meshRendererGetMaterial", objUnary);
        final MethodHandle simpleLinesEntityGetRenderer = binder.virtual("simpleLinesEntityGetRenderer", objUnary);
        final MethodHandle lineRendererSetSortingLayer = binder.virtual(
                "lineRendererSetSortingLayer", MethodType.methodType(void.class, Object.class, Object.class));
        final MethodHandle lineRendererGetStep = binder.virtual("lineRendererGetStep", intUnary);
        final MethodHandle lineRendererSetStep =
                binder.virtual("lineRendererSetStep", MethodType.methodType(void.class, Object.class, int.class));
        final MethodHandle lineRendererGetPositions = binder.virtual("lineRendererGetPositions", floatArrUnary);
        final MethodHandle lineRendererSetPositions = binder.virtual(
                "lineRendererSetPositions", MethodType.methodType(void.class, Object.class, float[].class));
        final MethodHandle lineRendererGetIndices = binder.virtual("lineRendererGetIndices", intArrUnary);
        final MethodHandle lineRendererSetIndices =
                binder.virtual("lineRendererSetIndices", MethodType.methodType(void.class, Object.class, int[].class));
        final MethodHandle lineRendererUpdateMeshData = binder.virtual("lineRendererUpdateMeshData", voidUnary);
        final MethodHandle lineRendererGetPositionsBuffer = binder.virtual("lineRendererGetPositionsBuffer", objUnary);
        final MethodHandle pointRendererGetPositions = binder.virtual("pointRendererGetPositions", floatArrUnary);
        final MethodHandle pointRendererGetColors = binder.virtual("pointRendererGetColors", floatArrUnary);
        final MethodHandle meshGetPositions = binder.virtual("meshGetPositions", floatArrUnary);
        final MethodHandle meshSetPositions =
                binder.virtual("meshSetPositions", MethodType.methodType(void.class, Object.class, float[].class));
        final MethodHandle meshGetIndices = binder.virtual("meshGetIndices", intArrUnary);
        final MethodHandle meshSetIndices =
                binder.virtual("meshSetIndices", MethodType.methodType(void.class, Object.class, int[].class));
        final MethodHandle meshGetColors = binder.virtual("meshGetColors", floatArrUnary);
        final MethodHandle meshSetColors =
                binder.virtual("meshSetColors", MethodType.methodType(void.class, Object.class, float[].class));
        final MethodHandle meshGetPositionsBuffer = binder.virtual("meshGetPositionsBuffer", objUnary);
        final MethodHandle meshGetIndicesBuffer = binder.virtual("meshGetIndicesBuffer", objUnary);
        final MethodHandle meshGetUvsBuffer = binder.virtual("meshGetUvsBuffer", objUnary);
        final MethodHandle meshGetColorsBuffer = binder.virtual("meshGetColorsBuffer", objUnary);
        final MethodHandle floatBufferUpload = binder.virtual("floatBufferUpload", voidUnary);
        final MethodHandle intBufferUpload = binder.virtual("intBufferUpload", voidUnary);
        final MethodHandle materialSetColor = resolveMaterialSetColor(binder);
        final MethodHandle colorCtorFloats = binder.construct(
                "colorCtorFloats",
                MethodType.methodType(Object.class, float.class, float.class, float.class, float.class));
        final MethodHandle colorToPremultiplied = binder.virtual(
                "colorToPremultiplied",
                MethodType.methodType(Object.class, Object.class, float.class, float.class, float.class, float.class));
        final MethodHandle colorGetRed = binder.virtual("colorGetRed", floatUnary);
        final MethodHandle colorGetGreen = binder.virtual("colorGetGreen", floatUnary);
        final MethodHandle colorGetBlue = binder.virtual("colorGetBlue", floatUnary);
        final MethodHandle colorGetAlpha = binder.virtual("colorGetAlpha", floatUnary);
        final MethodHandle selectionGetPointSelector = binder.virtual("selectionGetPointSelector", objUnary);
        final MethodHandle pointSelectorGetSelectedPoints = binder.virtual("pointSelectorGetSelectedPoints", objUnary);
        final MethodHandle pointSelectorGetWeightMap = binder.virtual("pointSelectorGetWeightMap", objUnary);
        final MethodHandle warpPointRefIndex = binder.virtual("warpPointRefIndex", intUnary);

        final HostHandles.HostField drawWhiteCornerField = binder.field("drawWhiteCornerField");
        final HostHandles.HostField drawBlackCornerField = binder.field("drawBlackCornerField");
        final HostHandles.HostField drawLineNormalField = binder.field("drawLineNormalField");
        final HostHandles.HostField drawLineSelectedField = binder.field("drawLineSelectedField");
        final HostHandles.HostField drawWeightMapField = binder.field("drawWeightMapField");

        final MethodHandle companionWhiteHandle = binder.virtual("companionWhiteHandle", objUnary);
        final Object sortingLayerNormal;
        final Object opaqueWhiteColor;
        try {
            sortingLayerNormal =
                    Objects.requireNonNull(binder.field("sortingLayerAField").get(null), "sortingLayerNormal");
            final Object companion =
                    Objects.requireNonNull(binder.field("colorCompanionField").get(null), "CColor.Companion");
            opaqueWhiteColor = Objects.requireNonNull(companionWhiteHandle.invokeExact(companion), "opaqueWhiteColor");
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new ReflectiveOperationException("Failed reading overlay static constants", failure);
        }

        return new EditOverlayDrawHandles(
                gmesh2Class,
                warpPointRefClass,
                sortingLayerNormal,
                opaqueWhiteColor,
                vec3SetZ,
                entitySetEnabled,
                entityGetTransform,
                transformGetPosition,
                simpleMeshEntityGetContainer,
                simpleMeshEntityGetRenderer,
                meshContainerGetMesh,
                meshRendererGetMaterial,
                simpleLinesEntityGetRenderer,
                lineRendererSetSortingLayer,
                lineRendererGetStep,
                lineRendererSetStep,
                lineRendererGetPositions,
                lineRendererSetPositions,
                lineRendererGetIndices,
                lineRendererSetIndices,
                lineRendererUpdateMeshData,
                lineRendererGetPositionsBuffer,
                pointRendererGetPositions,
                pointRendererGetColors,
                meshGetPositions,
                meshSetPositions,
                meshGetIndices,
                meshSetIndices,
                meshGetColors,
                meshSetColors,
                meshGetPositionsBuffer,
                meshGetIndicesBuffer,
                meshGetUvsBuffer,
                meshGetColorsBuffer,
                floatBufferUpload,
                intBufferUpload,
                materialSetColor,
                colorCtorFloats,
                colorToPremultiplied,
                colorGetRed,
                colorGetGreen,
                colorGetBlue,
                colorGetAlpha,
                selectionGetPointSelector,
                pointSelectorGetSelectedPoints,
                pointSelectorGetWeightMap,
                warpPointRefIndex,
                drawWhiteCornerField,
                drawBlackCornerField,
                drawLineNormalField,
                drawLineSelectedField,
                drawWeightMapField);
    }

    private static MethodHandle resolveMaterialSetColor(final HostTableHandleBinder binder)
            throws ReflectiveOperationException {
        final MethodHandle threeArg = binder.optionalVirtual(
                "materialSetColor3",
                MethodType.methodType(void.class, Object.class, String.class, Object.class, Object.class));
        if (threeArg != null) {
            return MethodHandles.insertArguments(threeArg, 3, new Object[] {null});
        }
        return binder.virtual(
                "materialSetColor2", MethodType.methodType(void.class, Object.class, String.class, Object.class));
    }
}
