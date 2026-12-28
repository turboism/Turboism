package dev.turboism.sdk.cubism.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CompleteCubismModelReadApiContractTest {

    @Test
    void modelAndChildrenExposeTheCompleteSupportedReadShapeWithoutRawHostTypes() throws Exception {
        assertMethods(
                CubismModel.class,
                "aliases",
                "animationDocuments",
                "artPaths",
                "autoFace",
                "autoMeshPresets",
                "autoYure",
                "bakeMotionSync",
                "bakeMotionSyncAsync",
                "bakePhysics",
                "bakePhysicsAsync",
                "canvas",
                "clearHostConflictPolygons",
                "currentModelInstance",
                "defaultKeyformLocked",
                "deformers",
                "drawables",
                "editLevel",
                "effectParameterGroups",
                "exportExpressionJson",
                "exportMoc",
                "exportPoseJson",
                "glues",
                "hostConflictPolygonHighlight",
                "hostConflictPolygons",
                "id",
                "mocInfo",
                "modelEditing",
                "modelInstances",
                "motionSyncSettings",
                "name",
                "namingIndex",
                "openReadScope",
                "parameterBindingBatch",
                "parameterBindings",
                "parameterControllers",
                "parameterDefinitions",
                "parameterGroups",
                "parameters",
                "parts",
                "physicsSettings",
                "profile",
                "psdDocuments",
                "renameDeformers",
                "renderPixels",
                "replaceArtMeshClipMasks",
                "replaceEffectParameterGroups",
                "replaceMotionSyncSettings",
                "replacePhysicsSettings",
                "rotate3d",
                "rotationDeformers",
                "setDefaultKeyformLocked",
                "setEditLevel",
                "setHostConflictPolygonHighlight",
                "setName",
                "setTargetVersion",
                "shiftDrawOrders",
                "statistics",
                "supportedTargetVersions",
                "targetVersion",
                "textures",
                "update",
                "updateHostConflictPolygons",
                "validateDeformers",
                "validateParameterMappings",
                "warpDeformers");
        assertMethods(
                CubismRenderedPixels.class, "argb", "argbAt", "equals", "hashCode", "height", "toString", "width");
        assertMethods(Canvas.class, "heightPixels", "originXPixels", "originYPixels", "pixelsPerUnit", "widthPixels");
        assertMethods(
                ArtPaths.class,
                "all",
                "brushes",
                "create",
                "createBrush",
                "defaultBrushSetting",
                "find",
                "pickLineInfo",
                "providerVersion",
                "remove",
                "removeBrush",
                "setDefaultBrushSetting",
                "updateBrush");
        assertMethods(
                ArtPath.class,
                "authoringSnapshot",
                "bindPointToArtMesh",
                "blendMode",
                "brushGuid",
                "clippingMaskIds",
                "closed",
                "controlPointCount",
                "controlPoints",
                "curveType",
                "drawOrder",
                "getCombinedParameterBindings",
                "getMorphParameterBindings",
                "getNormalParameterBindings",
                "getOpacity",
                "getParameterBindings",
                "id",
                "index",
                "invertClippingMask",
                "lineAlignment",
                "locked",
                "lockedInHierarchy",
                "multiplyColor",
                "name",
                "ordinaryKeyform",
                "ordinaryKeyformWriteSupport",
                "parentDeformerId",
                "parentPartId",
                "pointBinding",
                "pointBindings",
                "screenColor",
                "setBrushGuid",
                "setClippingMaskIds",
                "setClosed",
                "setColorComposition",
                "setControlPoints",
                "setCurveType",
                "setDrawOrder",
                "setId",
                "setInvertClippingMask",
                "setLineAlignment",
                "setLocked",
                "setMultiplyColor",
                "setName",
                "setOpacity",
                "setOrdinaryKeyformValues",
                "setParent",
                "setScreenColor",
                "setUserData",
                "setVisible",
                "unbindAllPoints",
                "unbindPoint",
                "userData",
                "visible",
                "visibleInHierarchy");
        assertMethods(
                Part.class,
                "alphaComposition",
                "authoringSnapshot",
                "blendMode",
                "childIds",
                "defaultOrder",
                "editColor",
                "enableDrawOrderGroup",
                "getOpacity",
                "getParameterBindings",
                "id",
                "index",
                "invertClippingMask",
                "locked",
                "lockedInHierarchy",
                "maskIds",
                "morphTargets",
                "multiplyColor",
                "name",
                "ordinaryKeyform",
                "ordinaryKeyformWriteSupport",
                "paletteChildIds",
                "parentId",
                "parentIndex",
                "screenColor",
                "setAlphaComposition",
                "setColorComposition",
                "setDefaultOrder",
                "setEditColor",
                "setEnableDrawOrderGroup",
                "setId",
                "setInvertClippingMask",
                "setLocked",
                "setMaskIds",
                "setMultiplyColor",
                "setName",
                "setOpacity",
                "setOrdinaryKeyformValues",
                "setParent",
                "setScreenColor",
                "setShortName",
                "setSketch",
                "setUseOffscreen",
                "setVisible",
                "shortName",
                "sketch",
                "ui",
                "useOffscreen",
                "visible",
                "visibleInHierarchy");
        assertMethods(
                Drawable.class,
                "authoringSnapshot",
                "autoConnectMesh",
                "autoGenerateMesh",
                "blendMode",
                "constantFlag",
                "createMorphKeyform",
                "culling",
                "doubleSided",
                "drawOrder",
                "dynamicFlag",
                "evaluationSnapshot",
                "evaluationState",
                "fitMeshContour",
                "geometry",
                "getCombinedParameterBindings",
                "getMorphParameterBindings",
                "getNormalParameterBindings",
                "getOpacity",
                "getParameterBindings",
                "guid",
                "id",
                "index",
                "indices",
                "invertedMask",
                "isHitTest",
                "locked",
                "lockedInHierarchy",
                "maskIds",
                "masks",
                "meshLocked",
                "meshSnapshot",
                "morphKeyform",
                "morphTargets",
                "multiplyColor",
                "name",
                "ordinaryKeyform",
                "ordinaryKeyformWriteSupport",
                "parameterIds",
                "parameters",
                "parentDeformerId",
                "parentDeformerIndex",
                "parentPartId",
                "parentPartIndex",
                "renderOrder",
                "replaceGeometry",
                "resetMesh",
                "resizeWithScale",
                "screenColor",
                "setAlphaComposition",
                "setClippingMaskIds",
                "setColorComposition",
                "setCulling",
                "setDrawOrder",
                "setId",
                "setInvertedMask",
                "setLocked",
                "setMeshLocked",
                "setMultiplyColor",
                "setName",
                "setOpacity",
                "setParent",
                "setScreenColor",
                "setSmoothing",
                "setStoredAutoMeshOptions",
                "setTargetDeformer",
                "setUserData",
                "setVisible",
                "smoothing",
                "storedAutoMeshOptions",
                "textureIndex",
                "texturePixels",
                "textureThumbnail",
                "ui",
                "userData",
                "vertexPositions",
                "vertexUvs",
                "visible",
                "visibleInHierarchy",
                "setOrdinaryKeyformPositions",
                "setOrdinaryKeyformDrawOrders",
                "setOrdinaryKeyforms",
                "setOrdinaryKeyformValues");
        assertMethods(
                Deformer.class,
                "deleteAndReflectToChildren",
                "deleteOriginalShape",
                "ordinaryKeyformWriteSupport",
                "getCombinedParameterBindings",
                "getMorphParameterBindings",
                "getNormalParameterBindings",
                "getOpacity",
                "getParameterBindings",
                "hasOriginalShape",
                "id",
                "index",
                "locked",
                "lockedInHierarchy",
                "multiplyColor",
                "name",
                "parameterIds",
                "parameters",
                "parentDeformerId",
                "parentDeformerIndex",
                "parentPartId",
                "parentPartIndex",
                "restoreOriginalShape",
                "screenColor",
                "setId",
                "setLocked",
                "setMultiplyColor",
                "setName",
                "setOpacity",
                "setParent",
                "setScreenColor",
                "setTargetDeformer",
                "setVisible",
                "transformCanvasToLocal",
                "transformLocalToCanvas",
                "ui",
                "updateOriginalShape",
                "visible",
                "visibleInHierarchy");
        assertMethods(
                Parameter.class,
                "guid",
                "combined",
                "combinedWith",
                "combineWith",
                "decimalPlaces",
                "description",
                "getDefaultValue",
                "getMaximumValue",
                "getMinimumValue",
                "getParameterBindings",
                "getValue",
                "id",
                "index",
                "interpolationEpsilon",
                "isBlendShape",
                "keyValues",
                "name",
                "repeat",
                "resetToDefault",
                "setDecimalPlaces",
                "setDescription",
                "setValue",
                "snapEpsilon",
                "type",
                "ui",
                "uncombine",
                "updateDefinition");
        assertMethods(
                ParameterGroup.class,
                "childGroupIds",
                "description",
                "id",
                "name",
                "orderedChildren",
                "parameterIds",
                "parentId",
                "rename",
                "setDescription",
                "ui");
        assertDeclaredMethods(
                WarpDeformer.class,
                "grid",
                "replaceGrid",
                "bezierGrid",
                "replaceBezierGrid",
                "globalBezierEditType",
                "setGlobalBezierEditType",
                "authoringSnapshot",
                "evaluationSnapshot",
                "setCurrentKeyformCanvasPositions",
                "setOrdinaryKeyformPositions",
                "setOrdinaryKeyformValues",
                "morphSnapshot",
                "createOpacityMorphKeyform",
                "createMorphKeyform",
                "smartExpand",
                "reshape",
                "validateContainment");
        assertDeclaredMethods(
                RotationDeformer.class,
                "baseAngle",
                "form",
                "replaceForm",
                "setBaseAngle",
                "authoringSnapshot",
                "evaluationSnapshot",
                "setOrdinaryKeyformForms",
                "setOrdinaryKeyformValues",
                "morphSnapshot",
                "createOpacityMorphKeyform",
                "createMorphKeyform",
                "addRotationParameter");
        assertMethods(
                Glue.class,
                "authoringSnapshot",
                "drawableA",
                "drawableAId",
                "drawableB",
                "drawableBId",
                "getParameterBindings",
                "id",
                "index",
                "intensity",
                "name",
                "ordinaryKeyform",
                "ordinaryKeyformWriteSupport",
                "parameterIds",
                "parameters",
                "setDrawableA",
                "setDrawableB",
                "setId",
                "setIntensity",
                "setName",
                "setOrdinaryKeyformValues",
                "setVertexBindings",
                "vertexBindings");
        assertMethods(
                ParameterBindingBatchOperations.class,
                "invert",
                "transfer",
                "transferClamped",
                "transferMorphClamped",
                "setInterpolations");
        assertMethods(
                Parts.class,
                "add",
                "all",
                "copy",
                "create",
                "createMany",
                "exportPackage",
                "find",
                "importPackage",
                "inspectPackage",
                "remove");
        assertMethods(
                Deformers.class,
                "all",
                "applyToChildren",
                "autoCreate",
                "createRotation",
                "createWarp",
                "find",
                "remove",
                "validateContainment");
        assertMethods(
                Drawables.class,
                "all",
                "create",
                "createHitTest",
                "createWithSourceGeometry",
                "createManyWithSourceGeometry",
                "find",
                "previewSourceTriangulation",
                "remove",
                "select");
        assertMethods(
                ModelTextures.class,
                "addModelImageGroup",
                "addTextureAtlas",
                "appendTextureAtlasPages",
                "atlasPixels",
                "bindModelImage",
                "exportRawImagePsd",
                "generateRawImagesFromTextureAtlas",
                "modelImageGroups",
                "previewReductionRatio",
                "rawImages",
                "rebindModelImage",
                "rebindTextureAtlasRegion",
                "registerImageAndBind",
                "relations",
                "removeModelImage",
                "removeRawImage",
                "removeTextureAtlas",
                "replaceRawImagePsd",
                "resizeTextureAtlas",
                "setModelImageMemo",
                "setPreviewReductionRatio",
                "setTextureInputMode",
                "sources",
                "supportsAppendTextureAtlasPages",
                "supportsGenerateRawImagesFromTextureAtlas",
                "supportsModelImageInputAuthoring",
                "supportsPreviewReductionRatioControl",
                "supportsTextureInputModeControl",
                "switchModelImageRawSource",
                "textureAtlases",
                "textureInput",
                "textureInputMode",
                "updateModelImageLayerInputs",
                "withImageGroup");
        assertMethods(
                ArtMeshTextureInput.class,
                "artMeshId",
                "equals",
                "hashCode",
                "kind",
                "modelGeneration",
                "modelId",
                "modelImageId",
                "textureAtlasId",
                "toString");
        assertEquals(
                java.util.Optional.class,
                ModelTextures.class.getMethod("textureInput", ArtMeshId.class).getReturnType());
        assertEquals(
                java.util.Set.of("MODEL_IMAGE", "TEXTURE_ATLAS_REGION"),
                Arrays.stream(ArtMeshTextureInput.Kind.class.getEnumConstants())
                        .map(Enum::name)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(ArtMeshId.class, returnType(ArtMeshTextureInput.class, "artMeshId"));
        assertEquals(ModelId.class, returnType(ArtMeshTextureInput.class, "modelId"));
        assertEquals(long.class, returnType(ArtMeshTextureInput.class, "modelGeneration"));
        assertEquals(ArtMeshTextureInput.Kind.class, returnType(ArtMeshTextureInput.class, "kind"));
        assertEquals(java.util.Optional.class, returnType(ArtMeshTextureInput.class, "modelImageId"));
        assertEquals(java.util.Optional.class, returnType(ArtMeshTextureInput.class, "textureAtlasId"));

        assertEquals(OrdinaryKeyformWriteSupport.class, returnType(ArtPath.class, "ordinaryKeyformWriteSupport"));
        assertEquals(ArtPathAuthoringSnapshot.class, returnType(ArtPath.class, "authoringSnapshot"));
        assertEquals(
                ArtPathKeyform.class,
                ArtPath.class.getMethod("ordinaryKeyform", java.util.List.class).getReturnType());
        assertEquals(
                void.class,
                ArtPath.class
                        .getMethod("setOrdinaryKeyformValues", ArtPathAuthoringSnapshot.class, java.util.List.class)
                        .getReturnType());
        assertMethods(
                ArtPathKeyform.class,
                "coordinates",
                "snapshot",
                "defaultKeyform",
                "setControlPoints",
                "setDrawOrder",
                "setMultiplyColor",
                "setOpacity",
                "setScreenColor");
        assertEquals(OrdinaryKeyformWriteSupport.class, returnType(Drawable.class, "ordinaryKeyformWriteSupport"));
        assertEquals(OrdinaryKeyformWriteSupport.class, returnType(Deformer.class, "ordinaryKeyformWriteSupport"));
        assertEquals(ArtMeshId.class, returnType(Drawable.class, "id"));
        assertEquals(ArtMeshAuthoringSnapshot.class, returnType(Drawable.class, "authoringSnapshot"));
        assertEquals(ArtMeshEvaluationSnapshot.class, returnType(Drawable.class, "evaluationSnapshot"));
        assertEquals(
                ArtMeshKeyform.class,
                Drawable.class
                        .getMethod("ordinaryKeyform", java.util.List.class)
                        .getReturnType());
        assertEquals(
                void.class,
                Drawable.class
                        .getMethod("setOrdinaryKeyformPositions", ArtMeshAuthoringSnapshot.class, java.util.List.class)
                        .getReturnType());
        assertMethods(
                ArtMeshKeyform.class,
                "coordinates",
                "snapshot",
                "defaultKeyform",
                "setPositions",
                "setDrawOrder",
                "setOpacity",
                "setMultiplyColor",
                "setScreenColor");
        assertEquals(
                ArtMeshMorphKeyform.class,
                Drawable.class
                        .getMethod("morphKeyform", String.class, float.class)
                        .getReturnType());
        assertEquals(
                ArtMeshMorphKeyform.class,
                Drawable.class
                        .getMethod("createMorphKeyform", String.class, float.class)
                        .getReturnType());
        assertMethods(
                ArtMeshMorphKeyform.class,
                "parameterGuid",
                "keyValue",
                "snapshot",
                "baseSnapshot",
                "setPositions",
                "setDrawOrder");
        assertEquals(DeformerId.class, returnType(Deformer.class, "id"));
        assertEquals(int.class, IntSequence.class.getMethod("get", int.class).getReturnType());
    }

    private static void assertMethods(final Class<?> type, final String... names) {
        assertMethodSet(type, type.getMethods(), names);
    }

    private static void assertDeclaredMethods(final Class<?> type, final String... names) {
        assertMethodSet(type, type.getDeclaredMethods(), names);
    }

    private static void assertMethodSet(final Class<?> type, final Method[] methods, final String... names) {
        assertEquals(
                Set.copyOf(Arrays.asList(names)),
                Arrays.stream(methods)
                        .filter(method -> Modifier.isPublic(method.getModifiers()))
                        .filter(method -> method.getDeclaringClass() != Object.class)
                        .map(Method::getName)
                        .collect(java.util.stream.Collectors.toSet()),
                type.getName());
        Arrays.stream(methods)
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .filter(method -> method.getDeclaringClass() != Object.class)
                .forEach(method -> {
                    assertNoRawHostType(method.getReturnType());
                    Arrays.stream(method.getParameterTypes())
                            .forEach(CompleteCubismModelReadApiContractTest::assertNoRawHostType);
                });
    }

    private static Class<?> returnType(final Class<?> type, final String method) throws Exception {
        return type.getMethod(method).getReturnType();
    }

    private static void assertNoRawHostType(final Class<?> type) {
        final String name = type.getName();
        if (name.startsWith("com.live2d.")) {
            throw new AssertionError("raw host type leaked: " + name);
        }
    }
}
