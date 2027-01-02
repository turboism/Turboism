package dev.turboism.adapter.cubism.editor;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.EditorModelVerificationManifest;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import java.awt.image.BufferedImage;
import java.util.*;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

class EditorMocExportAccessTest {
    private static final String P = "cubism.editor-model.official-export.";
    private static final CubismMocExportSettings SETTINGS =
            new CubismMocExportSettings(512, 256, 100, true, false, true, false, true);
    private static final CubismMocExportSettings LEGACY_500_SETTINGS =
            new CubismMocExportSettings(512, 256, 100, true, false, true, false, false);
    private static final CubismMocExportSettings DISPLAY_INFO_SETTINGS =
            new CubismMocExportSettings(512, 256, 100, true, false, true, false, true, true);
    private static final CubismMocExportSettings BUNDLE_SETTINGS = new CubismMocExportSettings(
            512, 256, 100, true, false, true, false, true, true, Optional.of(CubismMocFormat.V5_00_00), true, true);
    private static final String DISPLAY_INFO = "{\"Version\":1,\"ArtMeshes\":[{\"Id\":\"Mesh1\",\"Name\":\"Mesh\"}]}";
    private static final String PHYSICS_JSON = "{\"Version\":3,\"Meta\":{\"PhysicsSettingCount\":1}}";
    private static final String USER_DATA_JSON =
            "{\"Version\":3,\"Meta\":{\"UserDataCount\":1},\"UserData\":[{\"Target\":\"ArtMesh\",\"Id\":\"Mesh1\",\"Value\":\"tag\"}]}";
    private static final String MOTION_SYNC_JSON = "{\"Version\":3,\"Settings\":[{\"Id\":\"Default\"}]}";
    private static final String MODEL_JSON =
            "{\"Version\":3,\"FileReferences\":{\"Moc\":\"model.moc3\",\"Textures\":[\"model.2048/texture_00.png\"]}}";

    @Test
    void copiesOfficialBytesAndTexturesWithEverySettingExplicitOnEdt() {
        Source source = new Source();
        CubismMocExport export = export(source);
        assertEquals(1, source.calls);
        assertTrue(source.edt);
        assertEquals(List.of(Format.V530, 512f, 256f, 100f, true, false, true, false, true), source.settings.values);
        assertEquals(0xff102030, export.textures().get(0).argb()[0]);
        assertEquals(0xff405060, export.textures().get(1).argb()[0]);
        source.result.bytes.set(0, (byte) 0);
        source.result.images.get(0).raster.setRGB(0, 0, 0);
        assertEquals('M', export.moc3()[0]);
        assertEquals(0xff102030, export.textures().get(0).argb()[0]);
        assertTrue(export.displayInfoJson().isEmpty());
    }

    @Test
    void formatsArtMeshDisplayInfoFromTheExportedModel() {
        Source source = new Source();
        var export = access(EditorModelVerificationManifest.CUBISM_VERSION_5_3_05, true, false)
                .exportMoc("model", source, source.current, DISPLAY_INFO_SETTINGS);
        assertEquals(Optional.of(DISPLAY_INFO), export.displayInfoJson());
    }

    @Test
    void formatsDisplayInfoOnOlderHostsUsingFieldSelectorAndTwoArgFormatter() {
        for (String version : List.of("5.0.00", "5.1.03", "5.2.03", "5.3.04")) {
            Source source = new Source();
            List<StaticSelector> versionSelectors = new ArrayList<>(selectors(version));
            versionSelectors.removeIf(s -> EditorMocExportSelectorContract.DISPLAY_INFO_ALIASES.contains(s.alias()));
            versionSelectors.add(StaticSelector.field(
                    EditorMocExportSelectorContract.EXPORTED_MODEL_ALIAS,
                    internal(Result.class),
                    "exportedModelField",
                    type(Result.class),
                    2));
            versionSelectors.add(StaticSelector.constructor(
                    EditorMocExportSelectorContract.DISPLAY_INFO_CREATE_ALIAS,
                    internal(DisplayInfoFormatter.class),
                    "()V",
                    1));
            versionSelectors.add(method(
                    EditorMocExportSelectorContract.DISPLAY_INFO_FORMAT_ALIAS,
                    DisplayInfoFormatter.class,
                    "formatLegacy",
                    "(" + type(Result.class) + "Z)Ljava/lang/String;"));
            var resolver = TestVerifiedResolvers.create(
                    version,
                    EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(
                            EditorMocExportSelectorContract.CAPABILITY_ID,
                            EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                    versionSelectors,
                    Source.class.getClassLoader());
            var export = new EditorMocExportAccess(resolver, (id, m) -> {})
                    .exportMoc(
                            "model",
                            source,
                            source.current,
                            new CubismMocExportSettings(
                                    512, 256, 100, true, false, true, false, version.compareTo("5.0.03") >= 0, true));
            assertEquals(Optional.of(DISPLAY_INFO), export.displayInfoJson(), version);
        }
    }

    @Test
    void rejectsDisplayInfoOnAnOlderHostBeforeExport() {
        Source source = new Source();
        assertThrows(
                UnsupportedOperationException.class,
                () -> access(EditorModelVerificationManifest.CUBISM_VERSION_5_3_04, true, false)
                        .exportMoc("model", source, source.current, DISPLAY_INFO_SETTINGS));
        assertEquals(0, source.calls);
    }

    @Test
    void rejectsMissingCapabilityWrongVersionAndStaleModelBeforeExport() {
        Source source = new Source();
        // Unreviewed hosts, unsupported format/flag combinations, missing capability, stale model.
        CubismMocExportSettings v530Settings = new CubismMocExportSettings(
                512,
                256,
                100,
                true,
                false,
                true,
                false,
                true,
                false,
                Optional.of(CubismMocFormat.V5_03_00),
                false,
                false);
        assertThrows(
                UnsupportedOperationException.class,
                () -> access("5.2.03", true, false).exportMoc("model", source, source.current, v530Settings));
        CubismMocExportSettings invisibleAliasSettings =
                new CubismMocExportSettings(512, 256, 100, true, false, true, true, false);
        assertThrows(
                UnsupportedOperationException.class,
                () -> access("5.2.03", true, false).exportMoc("model", source, source.current, invisibleAliasSettings));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access("5.0.02", true, false).exportMoc("model", source, source.current, SETTINGS));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access("5.4.00", true, false).exportMoc("model", source, source.current, SETTINGS));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access("5.3.02", false, false).exportMoc("model", source, source.current, SETTINGS));
        assertThrows(
                IllegalStateException.class,
                () -> access("5.3.02", true, true).exportMoc("model", source, source.current, SETTINGS));
        assertEquals(0, source.calls);
    }

    @Test
    void exportsOnEveryAdmittedGeneration() {
        for (String version : EditorMocExportSelectorContract.SUPPORTED_CUBISM_VERSIONS) {
            Source source = new Source();
            CubismMocExportSettings versionSettings = version.compareTo("5.0.03") < 0 ? LEGACY_500_SETTINGS : SETTINGS;
            CubismMocExport export =
                    access(version, true, false).exportMoc("model", source, source.current, versionSettings);
            assertEquals(1, source.calls, version);
            assertEquals('M', export.moc3()[0], version);
            assertEquals(2, export.textures().size(), version);
            Format expectedDefault = version.compareTo("5.3.00") >= 0 ? Format.V530 : Format.V500;
            assertEquals(expectedDefault, source.settings.values.get(0), version);
        }
    }

    @Test
    void exportsUserDataAndHitAreasIntoModelJsonAndFailsClosedWhenSelectorsAbsent() {
        Source source = new Source();
        var fullSettings = new CubismMocExportSettings(
                512,
                256,
                100,
                true,
                false,
                true,
                false,
                true,
                true,
                Optional.of(CubismMocFormat.V5_00_00),
                true,
                true,
                false,
                true,
                true);
        CubismMocExport export = access(EditorModelVerificationManifest.CUBISM_VERSION_5_3_05, true, false)
                .exportMoc("model", source, source.current, fullSettings);
        assertEquals(Optional.of(USER_DATA_JSON), export.userDataJson());
        assertTrue(export.modelJson().isPresent());
        var parsedModel =
                dev.turboism.sdk.json.Json.parseObject(export.modelJson().get());
        var hitAreas = (List<?>) parsedModel.get("HitAreas");
        assertNotNull(hitAreas);
        assertEquals(List.of(Map.of("Id", "HitAreaHead", "Name", "Head")), hitAreas);
        assertEquals("model.userdata3.json", ModelJsonBuilder.lastCreated.userData);

        // Fail closed when UserData selectors are missing.
        Source noUserDataSource = new Source();
        List<StaticSelector> withoutUserData = new ArrayList<>(selectors("5.3.05"));
        withoutUserData.removeIf(s -> EditorMocExportSelectorContract.USER_DATA_JSON_ALIASES.contains(s.alias()));
        var resolverWithoutUserData = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                withoutUserData,
                Source.class.getClassLoader());
        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorMocExportAccess(resolverWithoutUserData, (id, m) -> {})
                        .exportMoc("model", noUserDataSource, noUserDataSource.current, fullSettings));
        assertEquals(0, noUserDataSource.calls);

        // Fail closed when HitAreas selectors are missing.
        Source noHitAreasSource = new Source();
        List<StaticSelector> withoutHitAreas = new ArrayList<>(selectors("5.3.05"));
        withoutHitAreas.removeIf(s -> EditorMocExportSelectorContract.HIT_AREAS_ALIASES.contains(s.alias()));
        var resolverWithoutHitAreas = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                withoutHitAreas,
                Source.class.getClassLoader());
        var hitAreasOnlySettings = new CubismMocExportSettings(
                512,
                256,
                100,
                true,
                false,
                true,
                false,
                true,
                false,
                Optional.empty(),
                true,
                false,
                false,
                false,
                true);
        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorMocExportAccess(resolverWithoutHitAreas, (id, m) -> {})
                        .exportMoc("model", noHitAreasSource, noHitAreasSource.current, hitAreasOnlySettings));
        assertEquals(0, noHitAreasSource.calls);
    }

    @Test
    void exportsRequestedTargetFormatAndRuntimeBundlePayloads() {
        Source source = new Source();
        CubismMocExport export = access(EditorModelVerificationManifest.CUBISM_VERSION_5_3_05, true, false)
                .exportMoc("model", source, source.current, BUNDLE_SETTINGS);
        assertEquals(Format.V500, source.settings.values.get(0));
        assertEquals(Optional.of(DISPLAY_INFO), export.displayInfoJson());
        assertEquals(Optional.of(MODEL_JSON), export.modelJson());
        assertEquals(Optional.of(PHYSICS_JSON), export.physicsJson());
        assertTrue(export.motionSyncJson().isEmpty());
    }

    @Test
    void exportsEffectGroupsAndMotionSyncJsonOn51AndFailsClosedOn50() {
        CubismMocExportSettings motionSyncBundle = new CubismMocExportSettings(
                512,
                256,
                100,
                true,
                false,
                true,
                false,
                true,
                true,
                Optional.of(CubismMocFormat.V5_00_00),
                true,
                true,
                true);
        Source source53 = new Source();
        CubismMocExport export53 = access(EditorModelVerificationManifest.CUBISM_VERSION_5_3_05, true, false)
                .exportMoc("model", source53, source53.current, motionSyncBundle);
        assertEquals(Optional.of(MODEL_JSON), export53.modelJson());
        assertEquals(Optional.of(MOTION_SYNC_JSON), export53.motionSyncJson());

        Source source50 = new Source();
        assertThrows(
                UnsupportedOperationException.class,
                () -> access("5.0.06", true, false).exportMoc("model", source50, source50.current, motionSyncBundle));
        assertEquals(0, source50.calls);
    }

    @Test
    void supportsAllLegacyMocFormatsOnCubism50() {
        for (CubismMocFormat fmt : List.of(
                CubismMocFormat.V3_00_00,
                CubismMocFormat.V3_03_00,
                CubismMocFormat.V4_00_00,
                CubismMocFormat.V4_02_00,
                CubismMocFormat.V5_00_00)) {
            Source source = new Source();
            CubismMocExportSettings settings = new CubismMocExportSettings(
                    512, 256, 100, true, false, true, false, false, false, Optional.of(fmt), true, true);
            CubismMocExport export = access("5.0.00", true, false).exportMoc("model", source, source.current, settings);
            assertEquals(1, source.calls, fmt.name());
            assertTrue(export.modelJson().isPresent(), fmt.name());
            assertTrue(export.physicsJson().isPresent(), fmt.name());
        }
    }

    @Test
    void requiresAtlasBeforeCallingExporter() {
        Source source = new Source();
        source.manager.atlases.clear();
        assertThrows(IllegalStateException.class, () -> export(source));
        assertEquals(0, source.calls);
    }

    @Test
    void rejectsOversizedMocBeforeReadingElements() {
        Source source = new Source();
        source.result.bytes = new AbstractList<>() {
            @Override
            public Object get(int index) {
                throw new AssertionError("must not read oversized list");
            }

            @Override
            public int size() {
                return CubismMocExport.MAX_MOC_BYTES + 1;
            }
        };
        var failure = assertThrows(IllegalStateException.class, () -> export(source));
        assertTrue(failure.getMessage().contains("length=" + (CubismMocExport.MAX_MOC_BYTES + 1)));
        assertTrue(failure.getMessage().contains("maximum=" + CubismMocExport.MAX_MOC_BYTES));
    }

    @Test
    void distinguishesEmptyOfficialOutputFromAnOversizedResult() {
        Source source = new Source();
        source.result.bytes = List.of();
        var failure = assertThrows(IllegalStateException.class, () -> export(source));
        assertTrue(failure.getMessage().contains("length=0,"));
    }

    @Test
    void rejectsMalformedNativeByteAndRasterWithoutFallback() {
        Source source = new Source();
        source.result.bytes.set(0, 77);
        assertThrows(IllegalStateException.class, () -> export(source));
        Source badHeader = new Source();
        badHeader.result.bytes.set(0, (byte) 0);
        assertThrows(IllegalArgumentException.class, () -> export(badHeader));
        Source badRaster = new Source();
        badRaster.result.images.get(0).width = 2;
        assertThrows(IllegalStateException.class, () -> export(badRaster));
    }

    @Test
    void enforcesAggregatePixelBudgetBeforeReadingLargeRaster() {
        Source source = new Source();
        Image image = source.result.images.get(0);
        image.width = 8192;
        image.height = 8192;
        assertThrows(IllegalStateException.class, () -> export(source));
        assertEquals(0, image.reads);
    }

    @Test
    void refusesChangedModelMembershipEvenAfterSuccessfulNativeExport() {
        Source source = new Source();
        source.mutate = true;
        assertThrows(IllegalStateException.class, () -> export(source));
    }

    @Test
    void rejectsResultIfDocumentBecomesStaleDuringExport() {
        Source source = new Source();
        var resolver = TestVerifiedResolvers.create(
                "5.3.02",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorMocExportSelectorContract.CAPABILITY_ID),
                selectors(),
                Source.class.getClassLoader());
        int[] guards = {0};
        var access = new EditorMocExportAccess(resolver, (identity, model) -> {
            if (++guards[0] == 2) throw new IllegalStateException("stale after export");
        });
        assertThrows(IllegalStateException.class, () -> access.exportMoc("model", source, source.current, SETTINGS));
        assertEquals(1, source.calls);
        assertEquals(2, guards[0]);
    }

    @Test
    void rejectsTooManyTexturesBeforeReadingTheirPixels() {
        Source source = new Source();
        Image image = source.result.images.get(0);
        source.result.images.clear();
        source.result.images.addAll(Collections.nCopies(33, image));
        assertThrows(IllegalStateException.class, () -> export(source));
        assertEquals(0, image.reads);
    }

    @Test
    void keepsNativeFailureAndReportsPostconditionFailure() {
        Source source = new Source();
        source.mutate = true;
        source.fail = true;
        RuntimeException failure = assertThrows(RuntimeException.class, () -> export(source));
        assertEquals(1, failure.getSuppressed().length);
        assertTrue(failure.getSuppressed()[0].getMessage().contains("changed"));
    }

    private static CubismMocExport export(Source source) {
        return access("5.3.02", true, false).exportMoc("model", source, source.current, SETTINGS);
    }

    private static EditorMocExportAccess access(String version, boolean authorized, boolean stale) {
        Set<String> capabilities = new HashSet<>();
        capabilities.add(
                authorized ? EditorMocExportSelectorContract.CAPABILITY_ID : "cubism.editor-model.model-instance.read");
        if (EditorModelVerificationManifest.CUBISM_VERSION_5_3_05.equals(version)) {
            capabilities.add(EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID);
        }
        var resolver = TestVerifiedResolvers.create(
                version,
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                capabilities,
                selectors(version),
                Source.class.getClassLoader());
        return new EditorMocExportAccess(resolver, (identity, model) -> {
            if (stale) throw new IllegalStateException("stale model");
        });
    }

    private static List<StaticSelector> selectors() {
        return selectors("5.3.05");
    }

    private static List<StaticSelector> selectors(final String version) {
        final boolean hasExtendEdge = version.compareTo("5.0.03") >= 0;
        final boolean hasV530 = version.compareTo("5.3.00") >= 0;
        List<StaticSelector> out = new ArrayList<>();
        out.add(StaticSelector.constructor(P + "exporter-create", internal(Exporter.class), "()V", 1));
        out.add(StaticSelector.constructor(P + "settings-create", internal(Settings.class), "()V", 1));
        out.add(StaticSelector.field(P + "format-300", internal(Format.class), "V300", type(Format.class), 9));
        out.add(StaticSelector.field(P + "format-330", internal(Format.class), "V330", type(Format.class), 9));
        out.add(StaticSelector.field(P + "format-400", internal(Format.class), "V400", type(Format.class), 9));
        out.add(StaticSelector.field(P + "format-420", internal(Format.class), "V420", type(Format.class), 9));
        out.add(StaticSelector.field(P + "format-500", internal(Format.class), "V500", type(Format.class), 9));
        if (hasV530) {
            out.add(StaticSelector.field(P + "format-530", internal(Format.class), "V530", type(Format.class), 9));
        }
        out.add(method(P + "exporter-settings", Exporter.class, "settings", "(" + type(Settings.class) + ")V"));
        out.add(method(
                P + "export",
                Exporter.class,
                "export",
                "(" + type(Source.class) + "Ljava/lang/Object;)" + type(Result.class)));
        out.add(method(P + "set-format", Settings.class, "format", "(" + type(Format.class) + ")V"));
        for (String field : List.of("origin-x", "origin-y", "pixels-per-unit")) {
            out.add(method(P + "set-" + field, Settings.class, "number", "(F)V"));
        }
        for (String field : List.of("invisible-part", "sketch-part", "invisible-mesh")) {
            out.add(method(P + "set-" + field, Settings.class, "flag", "(Z)V"));
        }
        if (hasV530) {
            out.add(method(P + "set-invisible-alias", Settings.class, "flag", "(Z)V"));
        }
        if (hasExtendEdge) {
            out.add(method(P + "set-extend-edge", Settings.class, "flag", "(Z)V"));
        }
        out.add(method(P + "moc-bytes", Result.class, "bytes", "()Ljava/util/List;"));
        out.add(method(P + "texture-images", Result.class, "images", "()Ljava/util/List;"));
        out.add(method(
                EditorMocExportSelectorContract.EXPORTED_MODEL_ALIAS,
                Result.class,
                "exportedModel",
                "()" + type(Result.class)));
        out.add(StaticSelector.constructor(
                EditorMocExportSelectorContract.DISPLAY_INFO_CREATE_ALIAS,
                internal(DisplayInfoFormatter.class),
                "()V",
                1));
        out.add(method(
                EditorMocExportSelectorContract.DISPLAY_INFO_FORMAT_ALIAS,
                DisplayInfoFormatter.class,
                "format",
                "(" + type(Result.class) + "ZZ)Ljava/lang/String;"));
        out.add(StaticSelector.constructor(
                EditorMocExportSelectorContract.MODEL_JSON_CREATE_ALIAS, internal(ModelJsonBuilder.class), "()V", 1));
        out.add(StaticSelector.field(
                EditorMocExportSelectorContract.MODEL_JSON_FORMAT_V3_ALIAS,
                internal(ModelJsonFormat.class),
                "V3",
                type(ModelJsonFormat.class),
                9));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_SET_FORMAT_ALIAS,
                ModelJsonBuilder.class,
                "setFormat",
                "(" + type(ModelJsonFormat.class) + ")V"));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_SET_MOC_ALIAS,
                ModelJsonBuilder.class,
                "setMoc",
                "(Ljava/lang/String;)V"));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_TEXTURES_ALIAS,
                ModelJsonBuilder.class,
                "textures",
                "()Ljava/util/List;"));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_SET_PHYSICS_ALIAS,
                ModelJsonBuilder.class,
                "setPhysics",
                "(Ljava/lang/String;)V"));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_SET_DISPLAY_INFO_ALIAS,
                ModelJsonBuilder.class,
                "setDisplayInfo",
                "(Ljava/lang/String;)V"));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_SET_USER_DATA_ALIAS,
                ModelJsonBuilder.class,
                "setUserData",
                "(Ljava/lang/String;)V"));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_SET_EFFECT_GROUPS_ALIAS,
                ModelJsonBuilder.class,
                "setEffectGroups",
                "(" + type(EffectGroups.class) + ")V"));
        out.add(method(
                "cubism.editor-model.model-source.model-info",
                Source.class,
                "modelInfo",
                "()" + type(ModelInfo.class)));
        out.add(method(
                "cubism.editor-model.model-info.effect-parameter-groups",
                ModelInfo.class,
                "effectGroups",
                "()" + type(EffectGroups.class)));
        if (version.compareTo("5.1.00") >= 0) {
            out.add(method(
                    EditorMocExportSelectorContract.MODEL_JSON_SET_MOTION_SYNC_ALIAS,
                    ModelJsonBuilder.class,
                    "setMotionSync",
                    "(Ljava/lang/String;)V"));
            out.add(method(
                    "cubism.editor-model.model-source.motion-sync-setting-source-set",
                    Source.class,
                    "motionSyncSet",
                    "()" + type(MotionSyncSet.class)));
            out.add(method(
                    "cubism.editor-model.motion-sync-set.verified-sources-for-sdk",
                    MotionSyncSet.class,
                    "verifiedSourcesForSdk",
                    "()Ljava/util/List;"));
            out.add(StaticSelector.field(
                    EditorMocExportSelectorContract.MOTION_SYNC_JSON_INSTANCE_ALIAS,
                    internal(MotionSyncFormatter.class),
                    "INSTANCE",
                    type(MotionSyncFormatter.class),
                    StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            out.add(method(
                    EditorMocExportSelectorContract.MOTION_SYNC_JSON_FORMAT_ALIAS,
                    MotionSyncFormatter.class,
                    "format",
                    "(Ljava/util/List;)Ljava/lang/String;"));
        }
        out.add(method(
                EditorMocExportSelectorContract.MODEL_JSON_FORMAT_ALIAS,
                ModelJsonBuilder.class,
                "format",
                "(Z)Ljava/lang/String;"));
        out.add(StaticSelector.constructor(
                EditorMocExportSelectorContract.USER_DATA_JSON_CREATE_ALIAS,
                internal(UserDataFormatter.class),
                "()V",
                1));
        out.add(method(
                EditorMocExportSelectorContract.USER_DATA_JSON_FORMAT_ALIAS,
                UserDataFormatter.class,
                "format",
                "(" + type(Source.class) + "Z)Ljava/lang/String;"));
        out.add(method(
                EditorMocExportSelectorContract.HIT_AREAS_ALL_ART_MESHES_ALIAS,
                Source.class,
                "artMeshes",
                "()Ljava/util/List;"));
        out.add(method(
                EditorMocExportSelectorContract.HIT_AREAS_OBJECT_ID_ALIAS,
                HitAreaMesh.class,
                "id",
                "()" + type(HitAreaId.class)));
        out.add(method(
                EditorMocExportSelectorContract.HIT_AREAS_ID_VALUE_ALIAS,
                HitAreaId.class,
                "value",
                "()Ljava/lang/String;"));
        out.add(method(
                EditorMocExportSelectorContract.HIT_AREAS_OBJECT_NAME_ALIAS,
                HitAreaMesh.class,
                "name",
                "()Ljava/lang/String;"));
        out.add(method(
                EditorMocExportSelectorContract.PHYSICS_SETTINGS_SET_ALIAS,
                Source.class,
                "physicsSet",
                "()" + type(PhysicsSet.class)));
        out.add(method(
                EditorMocExportSelectorContract.PHYSICS_VERIFIED_SET_ALIAS,
                PhysicsSet.class,
                "verified",
                "(" + type(Source.class) + "Z)Ljava/lang/Object;"));
        out.add(StaticSelector.constructor(
                EditorMocExportSelectorContract.PHYSICS_JSON_CREATE_ALIAS, internal(PhysicsFormatter.class), "()V", 1));
        out.add(method(
                EditorMocExportSelectorContract.PHYSICS_JSON_FORMAT_ALIAS,
                PhysicsFormatter.class,
                "format",
                "(" + type(Source.class) + "Ljava/lang/Object;)Ljava/lang/String;"));
        out.add(method(
                "cubism.editor-model.model-source.current-instance", Source.class, "current", "()Ljava/lang/Object;"));
        out.add(method(
                "cubism.editor-model.model-source.model-instances", Source.class, "instances", "()Ljava/util/List;"));
        out.add(method(
                "cubism.texture-atlas.model-source.texture-manager",
                Source.class,
                "manager",
                "()" + type(Manager.class)));
        out.add(method("cubism.texture-atlas.texture-manager.atlases", Manager.class, "atlases", "()Ljava/util/List;"));
        out.add(method("cubism.editor-model.image-resource.width", Image.class, "width", "()I"));
        out.add(method("cubism.editor-model.image-resource.height", Image.class, "height", "()I"));
        out.add(method("cubism.editor-model.image-resource.image", Image.class, "image", "()" + type(Image.class)));
        out.add(method(
                "cubism.editor-model.writable-image.j-buffered-image",
                Image.class,
                "raster",
                "()Ljava/awt/image/BufferedImage;"));
        out.add(method(
                EditorMocExportSelectorContract.WRITABLE_IMAGE_CREATE_REDUCED_ALIAS,
                Image.class,
                "createReduced",
                "(II)" + type(Image.class)));
        out.add(method(EditorMocExportSelectorContract.WRITABLE_IMAGE_FLUSH_ALIAS, Image.class, "flush", "()V"));
        out.add(StaticSelector.field(
                EditorMocExportSelectorContract.EXPORT_TYPE_SDK_ALIAS,
                internal(ExportType.class),
                "SDK",
                type(ExportType.class),
                9));
        out.add(StaticSelector.field(
                EditorMocExportSelectorContract.EXPORT_TYPE_NIZIMA_ALIAS,
                internal(ExportType.class),
                "NIZIMA",
                type(ExportType.class),
                9));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_VIEWER_SETTING_ALIAS,
                Source.class,
                "modelViewerSetting",
                "()" + type(ModelViewerSetting.class)));
        out.add(method(
                EditorMocExportSelectorContract.TRACK_CURSOR_SETTINGS_ALIAS,
                ModelViewerSetting.class,
                "trackCursorSettings",
                "()Ljava/util/List;"));
        out.add(method(
                EditorMocExportSelectorContract.TRACK_CURSOR_GUID_ALIAS,
                TrackCursorSetting.class,
                "guid",
                "()Ljava/lang/String;"));
        out.add(method(
                EditorMocExportSelectorContract.TRACK_CURSOR_VALUE_ALIAS,
                TrackCursorSetting.class,
                "value",
                "()" + type(TrackCursorAxis.class)));
        out.add(method(
                EditorMocExportSelectorContract.TRACK_CURSOR_WEIGHT_ALIAS, TrackCursorSetting.class, "weight", "()F"));
        out.add(method(
                EditorMocExportSelectorContract.PARAMETER_SOURCE_SET_ALIAS,
                Source.class,
                "parameterSourceSet",
                "()" + type(ParameterSourceSet.class)));
        out.add(method(
                EditorMocExportSelectorContract.PARAMETER_SOURCE_SET_GET_ALIAS,
                ParameterSourceSet.class,
                "get",
                "(Ljava/lang/String;)" + type(ParameterSource.class)));
        out.add(method(
                EditorMocExportSelectorContract.PARAMETER_SOURCE_ID_ALIAS,
                ParameterSource.class,
                "id",
                "()" + type(HitAreaId.class)));
        out.add(method(
                EditorMocExportSelectorContract.MODEL_SOURCE_DOCUMENT_ALIAS,
                Source.class,
                "document",
                "()" + type(ModelingDocument.class)));
        out.add(method(
                EditorMocExportSelectorContract.MODELING_DOCUMENT_FILE_ALIAS,
                ModelingDocument.class,
                "file",
                "()Ljava/io/File;"));
        return out;
    }

    @Test
    void scalesTexturesDynamicallyAndFlushesOnlyReducedCopies() {
        var source = new Source();
        source.result.images.clear();
        var original = new Image(4, 4, 0xff112233);
        source.result.images.add(original);
        var settings = SETTINGS.toBuilder()
                .includeModelJson(true)
                .textureScale(2)
                .exportType(Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.SDK))
                .build();
        var export = access("5.3.05", true, false).exportMoc("hero", source, source.current, settings);
        assertEquals(1, export.textures().size());
        assertEquals(2, export.textures().get(0).width());
        assertEquals(2, export.textures().get(0).height());
        assertEquals(0, original.flushes, "Borrowed native texture must never be flushed");
        assertNotNull(original.lastReduced);
        assertEquals(1, original.lastReduced.flushes, "Newly allocated reduced copy must be flushed");
        assertEquals(List.of("hero.2/texture_00.png"), ModelJsonBuilder.lastCreated.textures);
    }

    @Test
    void supportsNizimaExportTypeAndFailsClosedWhenExportTypeAliasAbsent(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        java.nio.file.Path cmo3Path = tempDir.resolve("hero.cmo3");
        byte[] cmo3Bytes = "CMO3-NATIVE-TEST".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        java.nio.file.Files.write(cmo3Path, cmo3Bytes);

        var source = new Source();
        source.document.file = cmo3Path.toFile();
        source.result.images.clear();
        var tex0 = new Image(4, 4, 0xff112233);
        var tex1 = new Image(4, 2, 0xff445566);
        source.result.images.add(tex0);
        source.result.images.add(tex1);

        var nizimaSettings = SETTINGS.toBuilder()
                .includeModelJson(true)
                .exportType(Optional.of(dev.turboism.sdk.cubism.model.CubismMocExportType.NIZIMA))
                .nizimaModelName("hero_nizima")
                .nizimaPreviewTextureScale(2)
                .build();
        var export = access("5.3.05", true, false).exportMoc("hero", source, source.current, nizimaSettings);
        assertEquals(1, source.calls, "Native MOC3 export must run exactly once for dual-resolution NIZIMA export");
        assertEquals(
                List.of("textures/texture_00.png", "textures/texture_01.png"), ModelJsonBuilder.lastCreated.textures);
        assertEquals("hero_nizima.moc3", ModelJsonBuilder.lastCreated.moc);
        assertEquals(2, export.textures().size());
        assertEquals(4, export.textures().get(0).width());
        assertEquals(4, export.textures().get(0).height());

        assertTrue(export.nizimaBundle().isPresent());
        var bundle = export.nizimaBundle().get();
        assertEquals("hero_nizima", bundle.modelName());
        assertEquals("hero.cmo3", bundle.sourceFileName());
        assertArrayEquals(cmo3Bytes, bundle.sourceCmo3Bytes());
        assertTrue(bundle.previewModelJson().isPresent());
        assertEquals(2, bundle.previewTextures().size());
        assertEquals(2, bundle.previewTextures().get(0).width());
        assertEquals(2, bundle.previewTextures().get(0).height());
        assertEquals(2, bundle.previewTextures().get(1).width());
        assertEquals(1, bundle.previewTextures().get(1).height());
        assertEquals(0, tex0.flushes, "Borrowed native texture must never be flushed");
        assertEquals(0, tex1.flushes, "Borrowed native texture must never be flushed");
        assertNotNull(tex0.lastReduced);
        assertEquals(1, tex0.lastReduced.flushes, "Preview reduced copy must be flushed");
        assertNotNull(tex1.lastReduced);
        assertEquals(1, tex1.lastReduced.flushes, "Preview reduced copy must be flushed");

        // Fail closed on unsaved document before native export.
        var unsavedSource = new Source();
        unsavedSource.document.file = null;
        assertThrows(
                IllegalStateException.class,
                () -> access("5.3.05", true, false)
                        .exportMoc("hero", unsavedSource, unsavedSource.current, nizimaSettings));
        assertEquals(0, unsavedSource.calls);

        // Fail closed on missing .cmo3 file on disk (checked off-EDT after EDT snapshot returns).
        var missingFileSource = new Source();
        missingFileSource.document.file = tempDir.resolve("missing.cmo3").toFile();
        assertThrows(
                IllegalStateException.class,
                () -> access("5.3.05", true, false)
                        .exportMoc("hero", missingFileSource, missingFileSource.current, nizimaSettings));
        assertEquals(1, missingFileSource.calls);

        // Fail closed when EXPORT_TYPE_NIZIMA_ALIAS is absent.
        var withoutNizima = selectors("5.3.05").stream()
                .filter(s -> !s.alias().equals(EditorMocExportSelectorContract.EXPORT_TYPE_NIZIMA_ALIAS))
                .toList();
        var restrictedResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                withoutNizima,
                Source.class.getClassLoader());
        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorMocExportAccess(restrictedResolver)
                        .exportMoc("hero", source, source.current, nizimaSettings));

        // Fail closed when any NIZIMA_EXPORT_ALIASES selector is absent.
        var withoutDocAlias = selectors("5.3.05").stream()
                .filter(s -> !s.alias().equals(EditorMocExportSelectorContract.MODEL_SOURCE_DOCUMENT_ALIAS))
                .toList();
        var docRestrictedResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                withoutDocAlias,
                Source.class.getClassLoader());
        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorMocExportAccess(docRestrictedResolver)
                        .exportMoc("hero", source, source.current, nizimaSettings));
    }

    @Test
    void readsNizimaSourceCmo3OffEdtAndPreservesErrorSemantics(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path tempDir) throws Exception {
        byte[] cmo3Bytes = "CMO3-OFF-EDT-BYTES".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var cmo3Path = tempDir.resolve("off_edt_hero.cmo3");
        java.nio.file.Files.write(cmo3Path, cmo3Bytes);

        var nizimaSettings = SETTINGS.toBuilder()
                .includeModelJson(true)
                .exportType(dev.turboism.sdk.cubism.model.CubismMocExportType.NIZIMA)
                .nizimaModelName("off_edt_hero")
                .nizimaPreviewTextureScale(1)
                .build();

        var resolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                selectors("5.3.05"),
                Source.class.getClassLoader());

        var readOnEdt = new java.util.concurrent.atomic.AtomicReference<Boolean>();
        var readPath = new java.util.concurrent.atomic.AtomicReference<java.nio.file.Path>();
        var access = new EditorMocExportAccess(resolver, (id, m) -> {}, null, path -> {
            readOnEdt.set(SwingUtilities.isEventDispatchThread());
            readPath.set(path);
            return EditorMocExportAccess.readNizimaSourceCmo3Bytes(path);
        });

        var source = new Source();
        source.document.file = cmo3Path.toFile();
        var export = access.exportMoc("hero", source, source.current, nizimaSettings);

        assertTrue(source.edt, "Native MOC3 export must still execute on Swing EDT");
        assertEquals(Boolean.FALSE, readOnEdt.get(), "NIZIMA .cmo3 disk read must run off Swing EDT");
        assertEquals(cmo3Path, readPath.get());
        assertArrayEquals(cmo3Bytes, export.nizimaBundle().orElseThrow().sourceCmo3Bytes());

        // Invalid extension fails fast on EDT before native export.
        var badExtSource = new Source();
        badExtSource.document.file = tempDir.resolve("not_a_model.txt").toFile();
        assertThrows(
                IllegalStateException.class,
                () -> access.exportMoc("hero", badExtSource, badExtSource.current, nizimaSettings));
        assertEquals(0, badExtSource.calls);

        // Empty .cmo3 fails closed off-EDT.
        var emptyCmo3 = tempDir.resolve("empty.cmo3");
        java.nio.file.Files.write(emptyCmo3, new byte[0]);
        var emptySource = new Source();
        emptySource.document.file = emptyCmo3.toFile();
        assertThrows(
                IllegalStateException.class,
                () -> access.exportMoc("hero", emptySource, emptySource.current, nizimaSettings));

        // Oversized .cmo3 (> MAX_SOURCE_CMO3_BYTES) fails closed off-EDT before reading bytes.
        var oversizedCmo3 = tempDir.resolve("oversized.cmo3");
        try (var raf = new java.io.RandomAccessFile(oversizedCmo3.toFile(), "rw")) {
            raf.setLength(CubismMocExport.NizimaBundle.MAX_SOURCE_CMO3_BYTES + 1L);
        }
        var oversizedSource = new Source();
        oversizedSource.document.file = oversizedCmo3.toFile();
        var ex = assertThrows(
                IllegalStateException.class,
                () -> access.exportMoc("hero", oversizedSource, oversizedSource.current, nizimaSettings));
        assertTrue(ex.getMessage().contains("exceeds size budget"));

        // Reentrant call already on Swing EDT completes inline without deadlock.
        var reentrantReadOnEdt = new java.util.concurrent.atomic.AtomicReference<Boolean>();
        var reentrantAccess = new EditorMocExportAccess(resolver, (id, m) -> {}, null, path -> {
            reentrantReadOnEdt.set(SwingUtilities.isEventDispatchThread());
            return EditorMocExportAccess.readNizimaSourceCmo3Bytes(path);
        });
        var reentrantSource = new Source();
        reentrantSource.document.file = cmo3Path.toFile();
        var reentrantExportRef = new java.util.concurrent.atomic.AtomicReference<CubismMocExport>();
        SwingUtilities.invokeAndWait(() -> reentrantExportRef.set(
                reentrantAccess.exportMoc("hero", reentrantSource, reentrantSource.current, nizimaSettings)));
        assertTrue(reentrantSource.edt, "Reentrant EDT call must execute native MOC3 export on Swing EDT");
        assertEquals(Boolean.TRUE, reentrantReadOnEdt.get(), "Reentrant EDT call executes inline without deadlock");
        assertArrayEquals(
                cmo3Bytes, reentrantExportRef.get().nizimaBundle().orElseThrow().sourceCmo3Bytes());
    }

    @Test
    void passesIgnorePhysicsFpsAndIncludeArtMeshNamesInDisplayInfoAndFailsClosedOnLegacyDisplayInfo() {
        var source = new Source();
        DisplayInfoFormatter.lastIncludeArtMeshes = null;
        var settings = SETTINGS.toBuilder()
                .includePhysicsJson(true)
                .ignorePhysicsFps(true)
                .includeArtMeshDisplayInfo(true)
                .includeArtMeshNamesInDisplayInfo(false)
                .build();
        var export = access("5.3.05", true, false).exportMoc("hero", source, source.current, settings);
        assertTrue(export.physicsJson().isPresent());
        assertTrue(export.displayInfoJson().isPresent());
        assertEquals(Boolean.TRUE, source.physicsSet.lastIgnoreFps);
        assertEquals(Boolean.FALSE, DisplayInfoFormatter.lastIncludeArtMeshes);

        var legacySelectors = selectors("5.3.04").stream()
                .map(s -> s.alias().equals(EditorMocExportSelectorContract.DISPLAY_INFO_FORMAT_ALIAS)
                        ? method(
                                EditorMocExportSelectorContract.DISPLAY_INFO_FORMAT_ALIAS,
                                DisplayInfoFormatter.class,
                                "formatLegacy",
                                "(" + type(Result.class) + "Z)Ljava/lang/String;")
                        : s)
                .toList();
        var legacyResolver = TestVerifiedResolvers.create(
                "5.3.04",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                legacySelectors,
                Source.class.getClassLoader());
        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorMocExportAccess(legacyResolver).exportMoc("hero", source, source.current, settings));
    }

    @Test
    void exportsTrackCursorJsonAndReferencesItInModelJsonAndFailsClosedWhenAliasesMissing() {
        var source = new Source();
        var settings = SETTINGS.toBuilder()
                .includeModelJson(true)
                .includeTrackCursorJson(true)
                .build();
        var export = access("5.3.05", true, false).exportMoc("hero", source, source.current, settings);
        assertTrue(export.trackCursorJson().isPresent());
        var parsedTrack =
                dev.turboism.sdk.json.Json.parseObject(export.trackCursorJson().get());
        var list = (List<?>) parsedTrack.get("ParameterSetting");
        assertEquals(1, list.size());
        var entry = (java.util.Map<?, ?>) list.get(0);
        assertEquals("ParamAngleX", entry.get("Id"));
        assertEquals("X", entry.get("Setting"));
        assertEquals(1.0, ((Number) entry.get("Weight")).doubleValue(), 1e-6);

        var parsedModel =
                dev.turboism.sdk.json.Json.parseObject(export.modelJson().orElseThrow());
        var refs = (java.util.Map<?, ?>) parsedModel.get("FileReferences");
        assertEquals("hero.ctc3.json", refs.get("TrackCursorInfo"));

        var withoutTrack = selectors("5.3.05").stream()
                .filter(s -> !s.alias().equals(EditorMocExportSelectorContract.TRACK_CURSOR_SETTINGS_ALIAS))
                .toList();
        var restrictedResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                Set.of(
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID),
                withoutTrack,
                Source.class.getClassLoader());
        assertThrows(
                UnsupportedOperationException.class,
                () -> new EditorMocExportAccess(restrictedResolver)
                        .exportMoc("hero", source, source.current, settings));
    }

    public enum ExportType {
        SDK,
        NIZIMA
    }

    public enum TrackCursorAxis {
        X,
        Y,
        NONE
    }

    public static final class TrackCursorSetting {
        private final String guid;
        private final TrackCursorAxis value;
        private final float weight;

        TrackCursorSetting(String guid, TrackCursorAxis value, float weight) {
            this.guid = guid;
            this.value = value;
            this.weight = weight;
        }

        public String guid() {
            return guid;
        }

        public TrackCursorAxis value() {
            return value;
        }

        public float weight() {
            return weight;
        }
    }

    public static final class ModelViewerSetting {
        final List<TrackCursorSetting> settings = List.of(new TrackCursorSetting("guid-1", TrackCursorAxis.X, 1.0f));

        public List<TrackCursorSetting> trackCursorSettings() {
            return settings;
        }
    }

    public static final class ParameterSource {
        private final HitAreaId id;

        ParameterSource(String id) {
            this.id = new HitAreaId(id);
        }

        public HitAreaId id() {
            return id;
        }
    }

    public static final class ParameterSourceSet {
        public ParameterSource get(String guid) {
            return "guid-1".equals(guid) ? new ParameterSource("ParamAngleX") : null;
        }
    }

    public enum Format {
        V300,
        V330,
        V400,
        V420,
        V500,
        V530
    }

    public enum ModelJsonFormat {
        V3
    }

    public static final class ModelJsonBuilder {
        static volatile ModelJsonBuilder lastCreated;
        final List<String> textures = new ArrayList<>();
        String moc;
        String physics;
        String displayInfo;
        String userData;
        String motionSync;
        EffectGroups effectGroups;
        ModelJsonFormat format;

        public ModelJsonBuilder() {
            lastCreated = this;
        }

        public void setFormat(ModelJsonFormat value) {
            format = value;
        }

        public void setMoc(String value) {
            moc = value;
        }

        public List<String> textures() {
            return textures;
        }

        public void setPhysics(String value) {
            physics = value;
        }

        public void setDisplayInfo(String value) {
            displayInfo = value;
        }

        public void setUserData(String value) {
            userData = value;
        }

        public void setEffectGroups(EffectGroups value) {
            effectGroups = value;
        }

        public void setMotionSync(String value) {
            motionSync = value;
        }

        public String format(boolean pretty) {
            assertNotNull(format);
            assertNotNull(moc);
            assertNotNull(effectGroups);
            assertTrue(pretty);
            return MODEL_JSON;
        }
    }

    public static final class UserDataFormatter {
        public String format(Source source, boolean pretty) {
            assertNotNull(source);
            assertTrue(pretty);
            return USER_DATA_JSON;
        }
    }

    public static final class HitAreaId {
        private final String value;

        HitAreaId(String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class HitAreaMesh {
        private final HitAreaId id;
        private final String name;

        HitAreaMesh(String id, String name) {
            this.id = new HitAreaId(id);
            this.name = name;
        }

        public HitAreaId id() {
            return id;
        }

        public String name() {
            return name;
        }
    }

    public static final class EffectGroups {}

    public static final class ModelInfo {
        final EffectGroups effectGroups = new EffectGroups();

        public EffectGroups effectGroups() {
            return effectGroups;
        }
    }

    public static final class MotionSyncSet {
        public List<Object> verifiedSourcesForSdk() {
            return List.of(new Object());
        }
    }

    public static final class MotionSyncFormatter {
        public static final MotionSyncFormatter INSTANCE = new MotionSyncFormatter();

        public String format(List<?> sources) {
            assertNotNull(sources);
            return MOTION_SYNC_JSON;
        }
    }

    public static final class PhysicsSet {
        Boolean lastIgnoreFps;

        public Object verified(Source source, boolean flag) {
            assertNotNull(source);
            lastIgnoreFps = flag;
            return new Object();
        }
    }

    public static final class PhysicsFormatter {
        public String format(Source source, Object verified) {
            assertNotNull(source);
            assertNotNull(verified);
            return PHYSICS_JSON;
        }
    }

    public static final class Settings {
        final List<Object> values = new ArrayList<>();

        public Settings() {}

        public void format(Format value) {
            values.add(value);
        }

        public void number(float value) {
            values.add(value);
        }

        public void flag(boolean value) {
            values.add(value);
        }
    }

    public static final class Exporter {
        Settings settings;

        public Exporter() {}

        public void settings(Settings value) {
            settings = value;
        }

        public Result export(Source source, Object progress) {
            assertNull(progress);
            source.calls++;
            source.edt = SwingUtilities.isEventDispatchThread();
            source.settings = settings;
            if (source.mutate) source.instances.add(new Object());
            if (source.fail) throw new IllegalStateException("native export failure");
            return source.result;
        }
    }

    public static final class Source {
        final Object current = new Object();
        final List<Object> instances = new ArrayList<>(List.of(current));
        final Manager manager = new Manager();
        final PhysicsSet physicsSet = new PhysicsSet();
        final List<HitAreaMesh> artMeshes =
                List.of(new HitAreaMesh("ArtMeshBody", "Body"), new HitAreaMesh("HitAreaHead", "Head"));
        final ModelInfo modelInfo = new ModelInfo();
        final MotionSyncSet motionSyncSet = new MotionSyncSet();
        final ModelViewerSetting modelViewerSetting = new ModelViewerSetting();
        final ParameterSourceSet parameterSourceSet = new ParameterSourceSet();
        final ModelingDocument document = new ModelingDocument();
        final Result result = new Result();
        ModelJsonBuilder lastModelJsonBuilder;
        Settings settings;
        int calls;
        boolean edt;
        boolean mutate;
        boolean fail;

        public Object current() {
            return current;
        }

        public List<Object> instances() {
            return instances;
        }

        public Manager manager() {
            return manager;
        }

        public PhysicsSet physicsSet() {
            return physicsSet;
        }

        public List<HitAreaMesh> artMeshes() {
            lastModelJsonBuilder = ModelJsonBuilder.lastCreated;
            return artMeshes;
        }

        public ModelInfo modelInfo() {
            return modelInfo;
        }

        public MotionSyncSet motionSyncSet() {
            return motionSyncSet;
        }

        public ModelViewerSetting modelViewerSetting() {
            return modelViewerSetting;
        }

        public ParameterSourceSet parameterSourceSet() {
            return parameterSourceSet;
        }

        public ModelingDocument document() {
            return document;
        }
    }

    public static final class ModelingDocument {
        java.io.File file;

        public java.io.File file() {
            return file;
        }
    }

    public static final class Manager {
        final List<Object> atlases = new ArrayList<>(List.of(new Object()));

        public List<Object> atlases() {
            return atlases;
        }
    }

    public static final class Result {
        @SuppressWarnings("unused")
        private final Result exportedModelField = this;

        List<Object> bytes = new ArrayList<>();
        final List<Image> images = new ArrayList<>(List.of(new Image(0xff102030), new Image(0xff405060)));

        Result() {
            for (int i = 0; i < 64; i++) bytes.add((byte) 0);
            for (int i = 0; i < 4; i++) bytes.set(i, (byte) "MOC3".charAt(i));
        }

        public List<Object> bytes() {
            return bytes;
        }

        public List<Image> images() {
            return images;
        }

        public Result exportedModel() {
            return this;
        }
    }

    public static final class DisplayInfoFormatter {
        static volatile Boolean lastIncludeArtMeshes;

        public String format(Result exportedModel, boolean includeArtMeshes, boolean prettyPrint) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            assertNotNull(exportedModel);
            lastIncludeArtMeshes = includeArtMeshes;
            assertTrue(prettyPrint);
            return DISPLAY_INFO;
        }

        public String formatLegacy(Result exportedModel, boolean prettyPrint) {
            assertTrue(SwingUtilities.isEventDispatchThread());
            assertNotNull(exportedModel);
            assertTrue(prettyPrint);
            return DISPLAY_INFO;
        }
    }

    public static final class Image {
        int width;
        int height;
        int reads;
        int flushes;
        Image lastReduced;
        final BufferedImage raster;

        Image(int pixel) {
            this(1, 1, pixel);
        }

        Image(int width, int height, int pixel) {
            this.width = width;
            this.height = height;
            this.raster = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    this.raster.setRGB(x, y, pixel);
                }
            }
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public Image image() {
            reads++;
            return this;
        }

        public BufferedImage raster() {
            return raster;
        }

        public Image createReduced(int scale, int mode) {
            assertEquals(0, mode);
            lastReduced = new Image(Math.max(1, width / scale), Math.max(1, height / scale), raster.getRGB(0, 0));
            return lastReduced;
        }

        public void flush() {
            flushes++;
        }
    }
}
