package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectInspectorAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathDefaultBrushSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathLineInfoPickSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathGeometry;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/** Unit tests for ArtPath LineAlignment, SpriteData, DefaultBrushSetting, and LineInfoPickParam runtime access. */
final class EditorArtPathNativeCapabilitiesTest {

    private static final String M = "cubism.editor-model.";

    @Test
    void lineAlignmentReadsNativeEnumValuesAndResolvesNativeEnum() {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                method(M + "art-path-source.line-alignment", FakeArtPathSource.class, "getLineAlignment"),
                staticMethod(
                        M + "art-path-line-alignment.value-of", FakeLineAlignment.class, "valueOf", String.class)));
        fillMissing(selectors, EditorArtPathSelectorContract.READ_ALIASES);
        fillMissing(selectors, EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES);
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        "cubism.editor-model.read",
                        EditorArtPathSelectorContract.CAPABILITY_ID,
                        EditorArtPathAuthoringSelectorContract.CAPABILITY_ID),
                selectors,
                FakeArtPathSource.class.getClassLoader());
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final FakeArtPathSource source = new FakeArtPathSource(FakeLineAlignment.LEFT_CCW);

        assertEquals(
                Optional.of(ArtPathLineAlignment.LEFT_CCW),
                EditorHostThread.dispatch("read lineAlignment", () -> core.artPathLineAlignment(source)));

        source.alignment = FakeLineAlignment.RIGHT_CCW;
        assertEquals(
                Optional.of(ArtPathLineAlignment.RIGHT_CCW),
                EditorHostThread.dispatch("read lineAlignment", () -> core.artPathLineAlignment(source)));

        final Object nativeEnum = core.resolveNativeLineAlignment(ArtPathLineAlignment.CENTER);
        assertEquals(FakeLineAlignment.CENTER, nativeEnum);
    }

    @Test
    void divNumReadsEnforcesBoundsAndFailsClosedWithoutAuthorization() {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                method(M + "art-path-source.div-num", FakeArtPathSource.class, "getDivNum"),
                method(M + "art-path-source.set-div-num", FakeArtPathSource.class, "setDivNum", int.class)));
        fillMissing(selectors, EditorArtPathSelectorContract.READ_ALIASES);
        fillMissing(selectors, EditorArtPathSelectorContract.REQUIRED_ALIASES);
        fillMissing(selectors, EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES);
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        "cubism.editor-model.read",
                        EditorArtPathSelectorContract.CAPABILITY_ID,
                        EditorArtPathAuthoringSelectorContract.CAPABILITY_ID),
                selectors,
                FakeArtPathSource.class.getClassLoader());
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final EditorObjectInspectorAccess inspector =
                new EditorObjectInspectorAccess(resolver, (id, m) -> {}, core, null, null, null, null);
        final FakeArtPathSource source = new FakeArtPathSource(FakeLineAlignment.CENTER);

        assertEquals(20, EditorHostThread.dispatch("read default divNum", () -> core.artPathDivNum(source)));
        source.setDivNum(64);
        assertEquals(64, EditorHostThread.dispatch("read updated divNum", () -> core.artPathDivNum(source)));

        final EditorObjectReadCore.ArtPathRef ref = new EditorObjectReadCore.ArtPathRef("ArtPath1", source);
        assertThrows(
                IllegalArgumentException.class,
                () -> inspector.setArtPathDivNum("doc-1", new Object(), new Object(), ref, 0));
        assertThrows(
                IllegalArgumentException.class,
                () -> inspector.setArtPathDivNum("doc-1", new Object(), new Object(), ref, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> inspector.setArtPathDivNum("doc-1", new Object(), new Object(), ref, 201));

        final VerifiedMemberResolver unauthorized = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathAuthoringSelectorContract.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.read"),
                List.of(method(M + "art-path-source.div-num", FakeArtPathSource.class, "getDivNum")),
                FakeArtPathSource.class.getClassLoader());
        final EditorObjectReadCore unauthorizedCore = new EditorObjectReadCore(unauthorized, (id, m) -> {}, null);
        final EditorObjectInspectorAccess unauthorizedInspector =
                new EditorObjectInspectorAccess(unauthorized, (id, m) -> {}, unauthorizedCore, null, null, null, null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorHostThread.dispatch(
                        "unauthorized read divNum", () -> unauthorizedCore.artPathDivNum(source)));
        assertThrows(
                UnsupportedOperationException.class,
                () -> unauthorizedInspector.setArtPathDivNum("doc-1", new Object(), new Object(), ref, 32));
    }

    @Test
    void createArtPathSourceFailsAndDoesNotCommitWhenHostClampsOrIgnoresDivNum() {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                classSelector(M + "art-path-source.class", FakeClampingArtPathSource.class),
                ctor(M + "art-path-source.create", FakeClampingArtPathSource.class, Object.class),
                method(M + "model-source.all-objects", FakeCreateModelSource.class, "getAllObjects"),
                method(M + "model-source.handler", FakeCreateModelSource.class, "getHandler"),
                ctor(M + "drawable-id.create", FakeId.class, String.class),
                method(M + "drawable-source.set-id", FakeClampingArtPathSource.class, "setId", FakeId.class),
                method(
                        M + "parameter-controllable-source.set-local-name",
                        FakeClampingArtPathSource.class,
                        "setLocalName",
                        String.class),
                method(M + "art-path-source.div-num", FakeClampingArtPathSource.class, "getDivNum"),
                method(M + "art-path-source.set-div-num", FakeClampingArtPathSource.class, "setDivNum", int.class),
                staticMethod(M + "coord-type.canvas", FakeCoordType.class, "canvas"),
                ctor(
                        M + "art-path-form.create",
                        FakeArtPathForm.class,
                        Object.class,
                        Object.class,
                        FakeCoordType.class),
                method(M + "art-mesh-source.guid", FakeClampingArtPathSource.class, "getGuid"),
                ctor(M + "c-array-list.create", FakeArrayList.class),
                ctor(M + "art-path-point.create", FakeArtPathPoint.class, FakeGuid.class),
                method(M + "art-path-point.curve-position", FakeArtPathPoint.class, "getCurvePosition"),
                ctor(M + "vector.create", FakeVector.class, float.class, float.class),
                method(M + "spline-curve-point.set-point", FakeCurvePosition.class, "setPoint", FakeVector.class),
                method(M + "art-path-point.set-width", FakeArtPathPoint.class, "setWidth", float.class),
                method(M + "art-path-point.set-opacity", FakeArtPathPoint.class, "setOpacity", float.class),
                method(M + "art-path-point.color", FakeArtPathPoint.class, "getColor"),
                method(M + "float-color.set-red", FakeFloatColor.class, "setRed", float.class),
                method(M + "float-color.set-green", FakeFloatColor.class, "setGreen", float.class),
                method(M + "float-color.set-blue", FakeFloatColor.class, "setBlue", float.class),
                method(M + "float-color.set-alpha", FakeFloatColor.class, "setAlpha", float.class),
                method(M + "art-path-point.set-corner", FakeArtPathPoint.class, "setCorner", boolean.class),
                method(M + "c-array-list.add", FakeArrayList.class, "add", Object.class),
                method(M + "art-path-form.set-positions", FakeArtPathForm.class, "setPositions", FakeArrayList.class),
                method(M + "art-path-source.set-closed", FakeClampingArtPathSource.class, "setClosed", boolean.class),
                ctor(M + "form-guid.create", FakeGuid.class),
                method(M + "form.set-guid", FakeArtPathForm.class, "setGuid", FakeGuid.class),
                method(M + "art-path-source.keyforms", FakeClampingArtPathSource.class, "getKeyforms"),
                ctor(M + "keyform-grid-source.create", FakeKeyformGridSource.class, Object.class),
                method(
                        M + "keyform-grid-source.import-cubism21",
                        FakeKeyformGridSource.class,
                        "importCubism21",
                        Object.class,
                        List.class,
                        List.class,
                        Object.class),
                method(
                        M + "parameter-controllable-source.set-keyform-grid-source",
                        FakeClampingArtPathSource.class,
                        "setKeyformGridSource",
                        FakeKeyformGridSource.class)));
        fillMissing(selectors, EditorObjectHierarchyEditSelectorContract.REQUIRED_ALIASES);
        fillMissing(selectors, EditorArtPathSelectorContract.REQUIRED_ALIASES);
        fillMissing(selectors, EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES);

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.06",
                EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                        EditorArtPathSelectorContract.CAPABILITY_ID,
                        EditorArtPathAuthoringSelectorContract.CAPABILITY_ID),
                selectors,
                FakeClampingArtPathSource.class.getClassLoader());
        final AtomicBoolean commitAttempted = new AtomicBoolean(false);
        final EditorObjectHierarchyEditAccess hierarchy = new EditorObjectHierarchyEditAccess(resolver, (id, m) -> {});
        final FakeCreateModelSource modelSource = new FakeCreateModelSource(commitAttempted);
        final ArtPathGeometry geometry = new ArtPathGeometry(
                List.of(
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(0.0f, 0.0f),
                                1.0f,
                                1.0f,
                                ArtPathPoint.DEFAULT_COLOR,
                                false),
                        new ArtPathPoint(
                                Optional.empty(),
                                new Point2(10.0f, 0.0f),
                                1.0f,
                                1.0f,
                                ArtPathPoint.DEFAULT_COLOR,
                                false)),
                false,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(48));

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> hierarchy.createArtPathSource(
                        "doc-1", modelSource, new Object(), "Clamped Path", new Object(), false, 0, geometry));
        assertEquals("Editor ArtPath divNum did not apply: expected 48, got 20", failure.getMessage());
        assertFalse(commitAttempted.get(), "creation must abort before coordinator commit on divNum mismatch");
        assertTrue(modelSource.getAllObjects().isEmpty(), "no ArtPath source may be registered on rollback");
    }

    @Test
    void brushSpriteDataReadsDetachedRecordAndHandlesNull() {
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.00",
                EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID),
                List.of(
                        method(M + "art-path-brush.sprite-data", FakeBrush.class, "getSpriteData"),
                        classSelector(M + "art-path-sprite-data.class", FakeSpriteData.class),
                        method(M + "art-path-sprite-data.density", FakeSpriteData.class, "getDensity"),
                        method(M + "art-path-sprite-data.atlas-size-info", FakeSpriteData.class, "getAtlasSizeInfo"),
                        method(M + "art-path-sprite-data.atlas-uv-info", FakeSpriteData.class, "getAtlasUvInfo"),
                        method(
                                M + "art-path-sprite-data.use-texture-magnification",
                                FakeSpriteData.class,
                                "getUseTextureMagnification")),
                FakeBrush.class.getClassLoader());
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);

        final FakeBrush withSprite =
                new FakeBrush(new FakeSpriteData(1.75f, new int[] {2, 4}, new float[] {0.0f, 0.5f, 0.5f, 1.0f}, 2.5f));
        final Optional<ArtPathBrushPreset.SpriteData> read =
                EditorHostThread.dispatch("read spriteData", () -> core.readBrushSpriteData(withSprite));
        assertTrue(read.isPresent());
        assertEquals(1.75f, read.get().density());
        assertEquals(List.of(2, 4), read.get().atlasSizeInfo());
        assertEquals(List.of(0.0f, 0.5f, 0.5f, 1.0f), read.get().atlasUvInfo());
        assertEquals(2.5f, read.get().useTextureMagnification());

        final FakeBrush withoutSprite = new FakeBrush(null);
        assertEquals(
                Optional.empty(),
                EditorHostThread.dispatch("read null spriteData", () -> core.readBrushSpriteData(withoutSprite)));
    }

    @Test
    void defaultBrushSettingReadsViaExternalizedSingletonSelectorAndFailsClosedWithoutCapability() {
        final FakeDefaultBrushSetting fakeSetting = new FakeDefaultBrushSetting(
                12.0f, 0.85f, new FakeColor(0.2f, 0.4f, 0.6f, 1.0f), new FakeGuid("brush-1"));
        FakeDefaultBrushHolder.INSTANCE.current = fakeSetting;

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorArtPathDefaultBrushSelectorContract.CAPABILITY_ID),
                List.of(
                        classSelector(M + "art-path-default-brush-holder.class", FakeDefaultBrushHolder.class),
                        staticField(
                                M + "art-path-default-brush-holder.instance", FakeDefaultBrushHolder.class, "INSTANCE"),
                        method(M + "art-path-default-brush-holder.setting", FakeDefaultBrushHolder.class, "getSetting"),
                        classSelector(M + "art-path-default-brush-setting.class", FakeDefaultBrushSetting.class),
                        method(M + "art-path-default-brush-setting.width", FakeDefaultBrushSetting.class, "getWidth"),
                        method(
                                M + "art-path-default-brush-setting.opacity",
                                FakeDefaultBrushSetting.class,
                                "getOpacity"),
                        method(M + "art-path-default-brush-setting.color", FakeDefaultBrushSetting.class, "getColor"),
                        method(
                                M + "art-path-default-brush-setting.brush-guid",
                                FakeDefaultBrushSetting.class,
                                "getBrushGuid"),
                        method(M + "color.red", FakeColor.class, "getR"),
                        method(M + "color.green", FakeColor.class, "getG"),
                        method(M + "color.blue", FakeColor.class, "getB"),
                        method(M + "color.alpha", FakeColor.class, "getA"),
                        method(M + "guid.value", FakeGuid.class, "value")),
                FakeDefaultBrushHolder.class.getClassLoader());
        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);

        final ArtPathDefaultBrushSetting setting =
                EditorHostThread.dispatch("read default brush", core::artPathDefaultBrushSetting);
        assertEquals(12.0f, setting.width());
        assertEquals(0.85f, setting.opacity());
        assertEquals(new Color(0.2f, 0.4f, 0.6f, 1.0f), setting.color());
        assertEquals(Optional.of("brush-1"), setting.brushGuid());

        final VerifiedMemberResolver missingCap = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathDefaultBrushSelectorContract.ADAPTER_SLICE_ID,
                Set.of("cubism.editor-model.read"),
                List.of(method(M + "color.red", FakeColor.class, "getR")),
                FakeDefaultBrushHolder.class.getClassLoader());
        final EditorObjectReadCore missingCore = new EditorObjectReadCore(missingCap, (id, m) -> {}, null);
        assertThrows(
                UnsupportedOperationException.class,
                () -> EditorHostThread.dispatch("fail-closed default brush", missingCore::artPathDefaultBrushSetting));
    }

    @Test
    void pickLineInfoSamplesHeadlesslyAndFailsClosedWhenViewContextOrMeshMissing() {
        final FakeArtMeshSource hairMesh = new FakeArtMeshSource("ArtMeshHair");
        final FakeModelSource modelSource = new FakeModelSource(List.of(hairMesh));
        final FakeModel model = new FakeModel(List.of(new FakeArtMeshInstance(hairMesh)));
        final FakeActionPack actionPack = new FakeActionPack();
        final FakeViewContext viewContext = new FakeViewContext(actionPack);
        final FakeCompletePack completePack = new FakeCompletePack(viewContext);
        FakeAppController.currentInstance = new FakeAppController(completePack);

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.0.06",
                EditorArtPathLineInfoPickSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorArtPathLineInfoPickSelectorContract.CAPABILITY_ID, "cubism.editor-model.read"),
                List.of(
                        method(M + "model-source.all-art-meshes", FakeModelSource.class, "getArtMeshes"),
                        method(M + "model.all-art-meshes", FakeModel.class, "getArtMeshes"),
                        classSelector(M + "art-mesh.class", FakeArtMeshInstance.class),
                        classSelector(M + "art-mesh-source.class", FakeArtMeshSource.class),
                        method(M + "parameter-controllable-source.id", FakeArtMeshSource.class, "getId"),
                        method(M + "parameter-controllable-source.local-name", FakeArtMeshSource.class, "getLocalName"),
                        method(M + "object-source.guid", FakeArtMeshSource.class, "getGuid"),
                        method(M + "art-mesh.source", FakeArtMeshInstance.class, "getSource"),
                        method(M + "id.value", FakeId.class, "value"),
                        method(M + "guid.value", FakeGuid.class, "value"),
                        staticMethod(M + "app-controller.instance", FakeAppController.class, "getInstance"),
                        method(M + "app-controller.complete-pack", FakeAppController.class, "getCompletePack"),
                        method(
                                M + "complete-pack.current-view-context",
                                FakeCompletePack.class,
                                "getCurrentViewContext"),
                        method(M + "view-context.last-action-pack", FakeViewContext.class, "getLastActionPack"),
                        classSelector(M + "modeling-action-pack.class", FakeActionPack.class),
                        method(M + "art-mesh-source.handler", FakeArtMeshSource.class, "getHandler"),
                        classSelector(M + "art-mesh-handler.class", FakeArtMeshHandler.class),
                        ctor(M + "vector.create", FakeVector.class, float.class, float.class),
                        method(M + "vector.x", FakeVector.class, "getX"),
                        method(M + "vector.y", FakeVector.class, "getY"),
                        classSelector(M + "line-info-pick-param.class", FakePickParam.class),
                        ctor(M + "line-info-pick-param.create", FakePickParam.class),
                        method(
                                M + "line-info-pick-param.set-color-diff-threshold",
                                FakePickParam.class,
                                "setColorDiffThreshold",
                                float.class),
                        method(
                                M + "line-info-pick-param.set-max-line-width",
                                FakePickParam.class,
                                "setMaxLineWidth",
                                float.class),
                        method(
                                M + "line-info-pick-param.set-line-step",
                                FakePickParam.class,
                                "setLineStep",
                                float.class),
                        method(
                                M + "line-info-pick-param.set-alpha-threshold",
                                FakePickParam.class,
                                "setAlphaThreshold",
                                float.class),
                        method(
                                M + "line-info-pick-param.set-search-range",
                                FakePickParam.class,
                                "setSearchRange",
                                float.class),
                        method(
                                M + "line-info-pick-param.set-ignore-invisible-point",
                                FakePickParam.class,
                                "setIgnoreInvisiblePoint",
                                boolean.class),
                        method(
                                M + "art-mesh-handler.pick-line-width",
                                FakeArtMeshHandler.class,
                                "pickLineWidth",
                                FakeActionPack.class,
                                FakeVector.class,
                                FakeVector.class,
                                FakePickParam.class),
                        method(
                                M + "art-mesh-handler.pick-line-center",
                                FakeArtMeshHandler.class,
                                "pickLineCenter",
                                FakeActionPack.class,
                                FakeVector.class,
                                FakeVector.class,
                                FakePickParam.class)),
                FakeModelSource.class.getClassLoader());

        final EditorObjectReadCore core = new EditorObjectReadCore(resolver, (id, m) -> {}, null);
        final ArtPathLineInfoPickResult result = EditorHostThread.dispatch(
                "pick line info",
                () -> core.pickArtPathLineInfo(
                        "model-1",
                        modelSource,
                        model,
                        new ArtMeshId("ArtMeshHair"),
                        new Point2(10.0f, 20.0f),
                        new Point2(30.0f, 40.0f),
                        ArtPathLineInfoPickParam.defaults()));

        assertEquals(Optional.of(6.5f), result.lineWidth());
        assertEquals(Optional.of(new Point2(20.0f, 30.0f)), result.lineCenter());

        // Missing ArtMesh fails closed with NoSuchElementException.
        assertThrows(
                NoSuchElementException.class,
                () -> EditorHostThread.dispatch(
                        "missing artMesh",
                        () -> core.pickArtPathLineInfo(
                                "model-1",
                                modelSource,
                                model,
                                new ArtMeshId("DoesNotExist"),
                                new Point2(1.0f, 2.0f),
                                new Point2(3.0f, 4.0f),
                                ArtPathLineInfoPickParam.defaults())));

        // Missing modeling view context fails closed synchronously with IllegalStateException.
        completePack.viewContext = null;
        final IllegalStateException missingContext = assertThrows(
                IllegalStateException.class,
                () -> EditorHostThread.dispatch(
                        "missing view context",
                        () -> core.pickArtPathLineInfo(
                                "model-1",
                                modelSource,
                                model,
                                new ArtMeshId("ArtMeshHair"),
                                new Point2(1.0f, 2.0f),
                                new Point2(3.0f, 4.0f),
                                ArtPathLineInfoPickParam.defaults())));
        assertFalse(missingContext.getMessage().isBlank());
    }

    private static String internal(final Class<?> owner) {
        return owner.getName().replace('.', '/');
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final Class<?> returnType = owner.getDeclaredMethod(name, params).getReturnType();
            return StaticSelector.method(
                    alias,
                    internal(owner),
                    name,
                    MethodType.methodType(returnType, params).toMethodDescriptorString());
        } catch (final NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static StaticSelector staticMethod(
            final String alias, final Class<?> owner, final String name, final Class<?>... params) {
        try {
            final Class<?> returnType = owner.getDeclaredMethod(name, params).getReturnType();
            return StaticSelector.staticMethod(
                    alias,
                    internal(owner),
                    name,
                    MethodType.methodType(returnType, params).toMethodDescriptorString(),
                    9);
        } catch (final NoSuchMethodException e) {
            throw new AssertionError(e);
        }
    }

    private static StaticSelector ctor(final String alias, final Class<?> owner, final Class<?>... params) {
        return StaticSelector.constructor(
                alias,
                internal(owner),
                MethodType.methodType(void.class, params).toMethodDescriptorString(),
                1);
    }

    private static StaticSelector staticField(final String alias, final Class<?> owner, final String name) {
        try {
            final Class<?> fieldType = owner.getDeclaredField(name).getType();
            return StaticSelector.field(alias, internal(owner), name, fieldType.descriptorString(), 9);
        } catch (final NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static StaticSelector classSelector(final String alias, final Class<?> owner) {
        return StaticSelector.classSelector(alias, internal(owner));
    }

    private static void fillMissing(final List<StaticSelector> selectors, final Set<String> required) {
        final java.util.HashSet<String> present = new java.util.HashSet<>();
        for (final StaticSelector s : selectors) {
            present.add(s.alias());
        }
        for (final String alias : required) {
            if (present.add(alias)) {
                selectors.add(classSelector(alias, Object.class));
            }
        }
    }

    public enum FakeLineAlignment {
        CENTER,
        LEFT_CCW,
        RIGHT_CCW
    }

    public static final class FakeArtPathSource {
        public FakeLineAlignment alignment;
        public int divNum = 20;

        FakeArtPathSource(final FakeLineAlignment alignment) {
            this.alignment = alignment;
        }

        public FakeLineAlignment getLineAlignment() {
            return alignment;
        }

        public int getDivNum() {
            return divNum;
        }

        public void setDivNum(final int divNum) {
            this.divNum = divNum;
        }
    }

    public static final class FakeCreateModelSource {
        private final List<Object> objects = new ArrayList<>();
        private final AtomicBoolean commitAttempted;

        FakeCreateModelSource(final AtomicBoolean commitAttempted) {
            this.commitAttempted = commitAttempted;
        }

        public List<Object> getAllObjects() {
            return objects;
        }

        public Object getHandler() {
            commitAttempted.set(true);
            throw new AssertionError("Coordinator commit must not be reached when divNum readback mismatches");
        }
    }

    public enum FakeCoordType {
        CANVAS;

        public static FakeCoordType canvas() {
            return CANVAS;
        }
    }

    public static final class FakeArrayList {
        private final List<Object> items = new ArrayList<>();

        public FakeArrayList() {}

        public boolean add(final Object item) {
            return items.add(item);
        }
    }

    public static final class FakeCurvePosition {
        public FakeVector point;

        public void setPoint(final FakeVector point) {
            this.point = point;
        }
    }

    public static final class FakeFloatColor {
        public float r, g, b, a;

        public void setRed(final float r) {
            this.r = r;
        }

        public void setGreen(final float g) {
            this.g = g;
        }

        public void setBlue(final float b) {
            this.b = b;
        }

        public void setAlpha(final float a) {
            this.a = a;
        }
    }

    public static final class FakeArtPathPoint {
        private final FakeCurvePosition curvePosition = new FakeCurvePosition();
        private final FakeFloatColor color = new FakeFloatColor();

        public FakeArtPathPoint(final FakeGuid drawableGuid) {}

        public FakeCurvePosition getCurvePosition() {
            return curvePosition;
        }

        public FakeFloatColor getColor() {
            return color;
        }

        public void setWidth(final float width) {}

        public void setOpacity(final float opacity) {}

        public void setCorner(final boolean corner) {}
    }

    public static final class FakeArtPathForm {
        public FakeArtPathForm(final Object source, final Object ignored, final FakeCoordType coordType) {}

        public void setPositions(final FakeArrayList positions) {}

        public void setGuid(final FakeGuid guid) {}
    }

    public static final class FakeKeyformGridSource {
        public FakeKeyformGridSource(final Object source) {}

        public void importCubism21(
                final Object modelSource, final List<?> params, final List<?> formGuids, final Object ignored) {}
    }

    public static final class FakeClampingArtPathSource {
        private final FakeGuid guid = new FakeGuid("art-path-guid");
        private final FakeArrayList keyforms = new FakeArrayList();
        private int divNum = 20;

        public FakeClampingArtPathSource(final Object modelSource) {}

        public void setId(final FakeId id) {}

        public void setLocalName(final String name) {}

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeArrayList getKeyforms() {
            return keyforms;
        }

        public void setClosed(final boolean closed) {}

        public void setKeyformGridSource(final FakeKeyformGridSource grid) {}

        public int getDivNum() {
            return divNum;
        }

        public void setDivNum(final int requested) {
            // Intentionally clamps/ignores values > 20 to verify createArtPathSource post-condition readback.
            this.divNum = Math.min(requested, 20);
        }
    }

    public static final class FakeBrush {
        private final FakeSpriteData spriteData;

        FakeBrush(final FakeSpriteData spriteData) {
            this.spriteData = spriteData;
        }

        public FakeSpriteData getSpriteData() {
            return spriteData;
        }
    }

    public static final class FakeSpriteData {
        private final float density;
        private final int[] atlasSizeInfo;
        private final float[] atlasUvInfo;
        private final float useTextureMagnification;

        FakeSpriteData(
                final float density,
                final int[] atlasSizeInfo,
                final float[] atlasUvInfo,
                final float useTextureMagnification) {
            this.density = density;
            this.atlasSizeInfo = atlasSizeInfo;
            this.atlasUvInfo = atlasUvInfo;
            this.useTextureMagnification = useTextureMagnification;
        }

        public float getDensity() {
            return density;
        }

        public int[] getAtlasSizeInfo() {
            return atlasSizeInfo;
        }

        public float[] getAtlasUvInfo() {
            return atlasUvInfo;
        }

        public float getUseTextureMagnification() {
            return useTextureMagnification;
        }
    }

    public static final class FakeColor {
        private final float r, g, b, a;

        FakeColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public float getR() {
            return r;
        }

        public float getG() {
            return g;
        }

        public float getB() {
            return b;
        }

        public float getA() {
            return a;
        }
    }

    public static final class FakeGuid {
        private final String value;

        public FakeGuid() {
            this("form-guid");
        }

        public FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeDefaultBrushSetting {
        private final float width;
        private final float opacity;
        private final FakeColor color;
        private final FakeGuid brushGuid;

        FakeDefaultBrushSetting(
                final float width, final float opacity, final FakeColor color, final FakeGuid brushGuid) {
            this.width = width;
            this.opacity = opacity;
            this.color = color;
            this.brushGuid = brushGuid;
        }

        public float getWidth() {
            return width;
        }

        public float getOpacity() {
            return opacity;
        }

        public FakeColor getColor() {
            return color;
        }

        public FakeGuid getBrushGuid() {
            return brushGuid;
        }
    }

    public static final class FakeDefaultBrushHolder {
        public static final FakeDefaultBrushHolder INSTANCE = new FakeDefaultBrushHolder();
        public FakeDefaultBrushSetting current;

        public FakeDefaultBrushSetting getSetting() {
            return current;
        }
    }

    public static final class FakeId {
        private final String value;

        public FakeId(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeArtMeshSource {
        private final FakeId id;
        private final FakeGuid guid;
        private final FakeArtMeshHandler handler = new FakeArtMeshHandler();

        FakeArtMeshSource(final String id) {
            this.id = new FakeId(id);
            this.guid = new FakeGuid("guid-" + id);
        }

        public FakeId getId() {
            return id;
        }

        public String getLocalName() {
            return id.value();
        }

        public FakeGuid getGuid() {
            return guid;
        }

        public FakeArtMeshHandler getHandler() {
            return handler;
        }
    }

    public static final class FakeArtMeshInstance {
        private final FakeArtMeshSource source;

        FakeArtMeshInstance(final FakeArtMeshSource source) {
            this.source = source;
        }

        public FakeArtMeshSource getSource() {
            return source;
        }
    }

    public static final class FakeModelSource {
        private final List<FakeArtMeshSource> artMeshes;

        FakeModelSource(final List<FakeArtMeshSource> artMeshes) {
            this.artMeshes = artMeshes;
        }

        public List<FakeArtMeshSource> getArtMeshes() {
            return artMeshes;
        }
    }

    public static final class FakeModel {
        private final List<FakeArtMeshInstance> artMeshes;

        FakeModel(final List<FakeArtMeshInstance> artMeshes) {
            this.artMeshes = artMeshes;
        }

        public List<FakeArtMeshInstance> getArtMeshes() {
            return artMeshes;
        }
    }

    public static final class FakeAppController {
        public static FakeAppController currentInstance;
        private final FakeCompletePack completePack;

        FakeAppController(final FakeCompletePack completePack) {
            this.completePack = completePack;
        }

        public static FakeAppController getInstance() {
            return currentInstance;
        }

        public FakeCompletePack getCompletePack() {
            return completePack;
        }
    }

    public static final class FakeCompletePack {
        public FakeViewContext viewContext;

        FakeCompletePack(final FakeViewContext viewContext) {
            this.viewContext = viewContext;
        }

        public FakeViewContext getCurrentViewContext() {
            return viewContext;
        }
    }

    public static final class FakeViewContext {
        private final FakeActionPack actionPack;

        FakeViewContext(final FakeActionPack actionPack) {
            this.actionPack = actionPack;
        }

        public FakeActionPack getLastActionPack() {
            return actionPack;
        }
    }

    public static final class FakeActionPack {}

    public static final class FakePickParam {
        public float colorDiffThreshold;
        public float maxLineWidth;
        public float lineStep;
        public float alphaThreshold;
        public float searchRange;
        public boolean ignoreInvisiblePoint;

        public FakePickParam() {}

        public void setColorDiffThreshold(final float v) {
            this.colorDiffThreshold = v;
        }

        public void setMaxLineWidth(final float v) {
            this.maxLineWidth = v;
        }

        public void setLineStep(final float v) {
            this.lineStep = v;
        }

        public void setAlphaThreshold(final float v) {
            this.alphaThreshold = v;
        }

        public void setSearchRange(final float v) {
            this.searchRange = v;
        }

        public void setIgnoreInvisiblePoint(final boolean v) {
            this.ignoreInvisiblePoint = v;
        }
    }

    public static final class FakeVector {
        private final float x;
        private final float y;

        public FakeVector(final float x, final float y) {
            this.x = x;
            this.y = y;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }
    }

    public static final class FakeArtMeshHandler {
        public Float pickLineWidth(
                final FakeActionPack actionPack,
                final FakeVector start,
                final FakeVector end,
                final FakePickParam param) {
            return 6.5f;
        }

        public FakeVector pickLineCenter(
                final FakeActionPack actionPack,
                final FakeVector start,
                final FakeVector end,
                final FakePickParam param) {
            return new FakeVector((start.getX() + end.getX()) / 2.0f, (start.getY() + end.getY()) / 2.0f);
        }
    }
}
