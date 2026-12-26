package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies expanded {@code SimpleUndo} and {@code ListUndo} decoding for all 17 newly mapped
 * Cubism host domain payloads, including mesh-editor snapshots, {@code INSTANCE_OF} abstract
 * base-class matching, {@code listTargets} decoding, no-post-state degradation, bounded outputs,
 * version-scoped fail-closed gating, and untrusted {@code toString()} safety.
 */
class ExpandedDomainAndListUndoDecodingTest {

    @Test
    void meshEditorSimpleUndoPayloadsDecodeWithBoundedSummariesAndPostStateDegradation() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. GEditableMesh2 with redo != null
        final EditableMeshDouble meshBefore = new EditableMeshDouble("mesh-guid-1", 10, List.of("e1", "e2"), true);
        final EditableMeshDouble meshAfter =
                new EditableMeshDouble("mesh-guid-1", 14, List.of("e1", "e2", "e3", "e4"), false);
        final SimpleUndoDouble meshEntry = new SimpleUndoDouble(meshAfter, meshBefore, meshAfter);
        final HistoryEntryDetail meshDetail = decodeOk(registry, resolver, meshEntry, "Edit mesh", false);
        assertEquals(HistoryAction.DetailLevel.FULL, meshDetail.detailLevel());
        assertEquals("EDITABLE_MESH", meshDetail.targets().get(0).type());
        assertEquals(Optional.of("mesh-guid-1"), meshDetail.targets().get(0).id());
        assertEquals(Optional.of("meshTopology"), meshDetail.changes().get(0).property());
        assertEquals(
                "points=10, edges=2, delaunay=true",
                meshDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                "points=14, edges=4, delaunay=false",
                meshDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                NativeHistoryOperations.resolve(meshDetail).operation());

        // GEditableMesh2 with redo == null and live target readable
        final SimpleUndoDouble liveMeshEntry = new SimpleUndoDouble(meshAfter, meshBefore, null);
        final HistoryEntryDetail liveDetail = decodeOk(registry, resolver, liveMeshEntry, "Edit mesh live", true);
        assertEquals(HistoryAction.DetailLevel.FULL, liveDetail.detailLevel());
        assertEquals(
                "points=14, edges=4, delaunay=false",
                liveDetail.changes().get(0).after().orElseThrow());

        // GEditableMesh2 with redo == null and post-state unavailable -> PARTIAL preserving target
        final HistoryEntryDetail partialMesh = decodeOk(registry, resolver, liveMeshEntry, "Edit mesh stale", false);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, partialMesh.detailLevel());
        assertEquals("EDITABLE_MESH", partialMesh.targets().get(0).type());
        assertEquals(Optional.of("mesh-guid-1"), partialMesh.targets().get(0).id());
        assertTrue(partialMesh.changes().isEmpty());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), partialMesh.degradationCode());

        // 2. StrokeMeshExecutor$EditMeshMemory (single mesh -> preserves mesh GUID; >MAX_NODES bounded)
        final EditMeshMemoryDouble memBefore = new EditMeshMemoryDouble(List.of(meshBefore));
        final EditMeshMemoryDouble memAfter = new EditMeshMemoryDouble(List.of(meshAfter));
        final HistoryEntryDetail memDetail =
                decodeOk(registry, resolver, new SimpleUndoDouble(memAfter, memBefore, memAfter), "Stroke mesh", false);
        assertEquals(HistoryAction.DetailLevel.FULL, memDetail.detailLevel());
        assertEquals("EDITABLE_MESH", memDetail.targets().get(0).type());
        assertEquals(Optional.of("mesh-guid-1"), memDetail.targets().get(0).id());
        assertEquals(
                "meshes=1, points=10, edges=2",
                memDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                "meshes=1, points=14, edges=4",
                memDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                NativeHistoryOperations.resolve(memDetail).operation());

        // > MAX_NODES meshes must be bounded to MAX_NODES sampled
        final List<EditableMeshDouble> manyMeshes = new ArrayList<>();
        for (int i = 0; i < NativeHistoryDecodeContext.MAX_NODES + 25; i++) {
            manyMeshes.add(new EditableMeshDouble("m-" + i, 2, List.of("e"), true));
        }
        final EditMeshMemoryDouble hugeMem = new EditMeshMemoryDouble(manyMeshes);
        final HistoryEntryDetail hugeDetail =
                decodeOk(registry, resolver, new SimpleUndoDouble(hugeMem, memBefore, hugeMem), "Huge stroke", false);
        assertEquals(
                Optional.of("editable-mesh-stroke"), hugeDetail.targets().get(0).id());
        final String hugeAfter = hugeDetail.changes().get(0).after().orElseThrow();
        assertTrue(hugeAfter.contains("sampled=" + NativeHistoryDecodeContext.MAX_NODES), hugeAfter);
        assertTrue(hugeAfter.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH);

        // 3. StrokeData
        final StrokeDataDouble strokeBefore = new StrokeDataDouble(List.of("p1"), null, List.of());
        final StrokeDataDouble strokeAfter = new StrokeDataDouble(List.of("p1", "p2"), new Object(), List.of("w1"));
        final HistoryEntryDetail strokeDetail = decodeOk(
                registry, resolver, new SimpleUndoDouble(strokeAfter, strokeBefore, strokeAfter), "Mesh stroke", false);
        assertEquals(HistoryAction.DetailLevel.FULL, strokeDetail.detailLevel());
        assertEquals("EDITABLE_MESH", strokeDetail.targets().get(0).type());
        assertEquals(
                Optional.of("mesh-stroke-data"), strokeDetail.targets().get(0).id());
        assertEquals(
                "paths=1, merged=none, weights=0",
                strokeDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                "paths=2, merged=present, weights=1",
                strokeDetail.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY,
                NativeHistoryOperations.resolve(strokeDetail).operation());
    }

    @Test
    void allTwelveDeclarativeSimpleUndoDomainPayloadsDecodeToTypedOperations() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final ControllableOwnerDouble meshOwner = new ControllableOwnerDouble("ArtMeshEye", "Eye");

        // 1. CGuidesSetting
        final HistoryEntryDetail guidesSetting = decodeSimple(
                registry,
                resolver,
                new GuidesSettingDouble(List.of("g1")),
                new GuidesSettingDouble(List.of("g1", "g2")));
        assertDomain(
                guidesSetting, "MODELING_GUIDE", "modeling-guides", "guides", CubismOperation.UPDATE_EDITOR_UI_STATE);
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_GUIDES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                guidesSetting.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_GUIDES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                guidesSetting.changes().get(0).after().orElseThrow());

        // 2. CGuide_Modeling as SimpleUndo
        final HistoryEntryDetail singleGuide = decodeSimple(
                registry,
                resolver,
                new GuideModelingDouble("guide-1", 10.0f, "Center"),
                new GuideModelingDouble("guide-1", 25.5f, "Center"));
        assertDomain(singleGuide, "MODELING_GUIDE", "guide-1", "guides", CubismOperation.UPDATE_EDITOR_UI_STATE);
        assertTrue(singleGuide.changes().get(0).after().orElseThrow().contains("DOMAIN_POSITION"));
        assertTrue(singleGuide.changes().get(0).after().orElseThrow().contains("25.5"));

        // 3. AParamCtrlMarkerSource (INSTANCE_OF concrete subclass)
        final HistoryEntryDetail marker = decodeSimple(
                registry,
                resolver,
                new ConcreteParamCtrlMarkerDouble("marker-1", "EyeCtrl", false, List.of("p1"), List.of("pt1")),
                new ConcreteParamCtrlMarkerDouble("marker-1", "EyeCtrl", true, List.of("p1", "p2"), List.of("pt1")));
        assertDomain(
                marker,
                "PARAMETER_CONTROLLER",
                "marker-1",
                "parameterController",
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS);
        assertTrue(marker.changes().get(0).after().orElseThrow().contains("DOMAIN_STAND_ALONE"));
        assertTrue(marker.changes().get(0).after().orElseThrow().contains("BOOL_TRUE"));

        // 4. ParamCtrlCalculationOrderSet
        final HistoryEntryDetail calcOrder = decodeSimple(
                registry,
                resolver,
                new ParamCtrlCalcOrderSetDouble(List.of("g1")),
                new ParamCtrlCalcOrderSetDouble(List.of("g1", "g2")));
        assertDomain(
                calcOrder,
                "PARAMETER_CONTROLLER",
                "parameter-controller-order",
                "calculationOrder",
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS);

        // 5. AParamCtrlTargetAssessor (INSTANCE_OF concrete subclass + Guid summary formatting)
        final HistoryEntryDetail assessor = decodeSimple(
                registry,
                resolver,
                new ConcreteParamCtrlTargetAssessorDouble("owner-m1", "target-m1", "track-1"),
                new ConcreteParamCtrlTargetAssessorDouble("owner-m1", "target-m2", "track-2"));
        assertDomain(
                assessor,
                "PARAMETER_CONTROLLER",
                "owner-m1",
                "targetAssessor",
                CubismOperation.MANAGE_PARAMETER_CONTROLLERS);
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_MARKER", "target-m1"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_TRACK", "track-1")),
                assessor.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_MARKER", "target-m2"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_TRACK", "track-2")),
                assessor.changes().get(0).after().orElseThrow());

        // 6. CExtendedInterpolationExtension
        final HistoryEntryDetail extInterp = decodeSimple(
                registry,
                resolver,
                new ExtendedInterpolationDouble(meshOwner, false, List.of("f1"), List.of()),
                new ExtendedInterpolationDouble(meshOwner, true, List.of("f1", "f2"), List.of("m1")));
        assertDomain(
                extInterp,
                "EXTENDED_INTERPOLATION",
                "ArtMeshEye",
                "extendedInterpolation",
                CubismOperation.SET_PARAMETER_INTERPOLATION);
        assertTrue(extInterp.changes().get(0).after().orElseThrow().contains("DOMAIN_ENABLED"));
        assertTrue(extInterp.changes().get(0).after().orElseThrow().contains("BOOL_TRUE"));

        // 7. CImageCanvas
        final HistoryEntryDetail canvas =
                decodeSimple(registry, resolver, new ImageCanvasDouble(2048, 2048), new ImageCanvasDouble(4096, 2048));
        assertDomain(canvas, "IMAGE_CANVAS", "image-canvas", "canvasSize", CubismOperation.UPDATE_MODEL_SETTINGS);
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_WIDTH", "2048"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_HEIGHT", "2048")),
                canvas.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        HistoryVocabulary.encodeValueToken("DOMAIN_WIDTH", "4096"),
                        HistoryVocabulary.encodeValueToken("DOMAIN_HEIGHT", "2048")),
                canvas.changes().get(0).after().orElseThrow());

        // 8. MorphTargetBlendWeightConstraintSet
        final HistoryEntryDetail constraints = decodeSimple(
                registry,
                resolver,
                new MorphConstraintsDouble(meshOwner, List.of("c1")),
                new MorphConstraintsDouble(meshOwner, List.of("c1", "c2")));
        assertDomain(
                constraints,
                "BLEND_SHAPE_CONSTRAINT",
                "ArtMeshEye",
                "weightConstraints",
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING);

        // 9. CArtPathPointToArtMeshExtension
        final HistoryEntryDetail binding = decodeSimple(
                registry,
                resolver,
                new ArtPathBindingDouble(meshOwner, List.of("b1")),
                new ArtPathBindingDouble(meshOwner, List.of("b1", "b2")));
        assertDomain(
                binding, "ART_PATH_BINDING", "ArtMeshEye", "meshBinding", CubismOperation.UPDATE_DRAWABLE_PROPERTIES);

        // 10. ModelViewerSetting
        final HistoryEntryDetail viewer = decodeSimple(
                registry,
                resolver,
                new ModelViewerSettingDouble(List.of("t1")),
                new ModelViewerSettingDouble(List.of("t1", "t2")));
        assertDomain(viewer, "MODEL_VIEWER", "model-viewer", "viewerSettings", CubismOperation.UPDATE_EDITOR_UI_STATE);

        // 11. MotionSyncPresetManager
        final HistoryEntryDetail presets = decodeSimple(
                registry,
                resolver,
                new MotionSyncPresetManagerDouble(List.of("Default"), List.of("p0")),
                new MotionSyncPresetManagerDouble(List.of("Default", "Custom"), List.of("p0", "p1")));
        assertDomain(
                presets, "MOTION_SYNC", "motion-sync-presets", "presets", CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);

        // 12. MotionSyncPostProcSetting
        final HistoryEntryDetail postProc = decodeSimple(
                registry,
                resolver,
                new MotionSyncPostProcDouble(0.5f, 0.2f, 44100),
                new MotionSyncPostProcDouble(0.8f, 0.4f, 48000));
        assertDomain(
                postProc,
                "MOTION_SYNC",
                "motion-sync-post-proc",
                "postProcessing",
                CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);
        assertTrue(postProc.changes().get(0).after().orElseThrow().contains("DOMAIN_SAMPLE_RATE"));
        assertTrue(postProc.changes().get(0).after().orElseThrow().contains("48000"));

        // 13. MotionSyncBakeSetting
        final HistoryEntryDetail bake = decodeSimple(
                registry,
                resolver,
                new MotionSyncBakeSettingDouble(true, false, 0.1f, false, 0.5f),
                new MotionSyncBakeSettingDouble(true, true, 0.25f, true, 0.75f));
        assertDomain(bake, "MOTION_SYNC", "motion-sync-bake", "bakeSettings", CubismOperation.BAKE_MOTION_SYNC);
        assertTrue(bake.changes().get(0).after().orElseThrow().contains("DOMAIN_MIC_INPUT"));
        assertTrue(bake.changes().get(0).after().orElseThrow().contains("BOOL_TRUE"));
    }

    @Test
    void listUndoDomainPayloadsDecodeSingleMultiEmptySideAndNoPostStateDegradation() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. CGuide_Modeling ListUndo: single item modified -> specific guide ID
        final GuideModelingDouble g1Before = new GuideModelingDouble("guide-1", 10.0f, "Left");
        final GuideModelingDouble g1After = new GuideModelingDouble("guide-1", 20.0f, "Left");
        final HistoryEntryDetail singleGuideList = decodeOk(
                registry,
                resolver,
                new ListUndoDouble(List.of(g1After), List.of(g1Before), List.of(g1After)),
                "Move guide",
                false);
        assertDomain(singleGuideList, "MODELING_GUIDE", "guide-1", "guides", CubismOperation.UPDATE_EDITOR_UI_STATE);

        // CGuide_Modeling ListUndo: multiple guides -> single aggregate target with fallbackId so CubismOperation
        // resolves
        final GuideModelingDouble g2 = new GuideModelingDouble("guide-2", 50.0f, "Right");
        final HistoryEntryDetail multiGuideList = decodeOk(
                registry,
                resolver,
                new ListUndoDouble(List.of(g1After, g2), List.of(g1Before), List.of(g1After, g2)),
                "Add guide",
                false);
        assertDomain(
                multiGuideList, "MODELING_GUIDE", "modeling-guides", "guides", CubismOperation.UPDATE_EDITOR_UI_STATE);
        assertTrue(multiGuideList.changes().get(0).before().orElseThrow().startsWith("count=1"));
        assertTrue(multiGuideList.changes().get(0).after().orElseThrow().startsWith("count=2"));

        // CGuide_Modeling ListUndo: add first (undo=[]) and remove last (redo=[])
        final HistoryEntryDetail addFirstGuide = decodeOk(
                registry,
                resolver,
                new ListUndoDouble(List.of(g1After), List.of(), List.of(g1After)),
                "Add first guide",
                false);
        assertDomain(addFirstGuide, "MODELING_GUIDE", "guide-1", "guides", CubismOperation.UPDATE_EDITOR_UI_STATE);
        assertEquals("count=0", addFirstGuide.changes().get(0).before().orElseThrow());

        final HistoryEntryDetail removeLastGuide = decodeOk(
                registry,
                resolver,
                new ListUndoDouble(List.of(), List.of(g1Before), List.of()),
                "Remove last guide",
                false);
        assertDomain(removeLastGuide, "MODELING_GUIDE", "guide-1", "guides", CubismOperation.UPDATE_EDITOR_UI_STATE);
        assertEquals("count=0", removeLastGuide.changes().get(0).after().orElseThrow());

        // CGuide_Modeling ListUndo: no post-state -> PARTIAL preserving resolved targets
        final HistoryEntryDetail staleGuideList = decodeOk(
                registry,
                resolver,
                new ListUndoDouble(List.of(g1After), List.of(g1Before, g2), null),
                "Stale guides",
                false);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, staleGuideList.detailLevel());
        assertEquals(2, staleGuideList.targets().size());
        assertEquals(Optional.of("guide-1"), staleGuideList.targets().get(0).id());
        assertEquals(Optional.of("guide-2"), staleGuideList.targets().get(1).id());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), staleGuideList.degradationCode());

        // 2. CTemporaryMotionSyncSettingMap$TemporarySettingInfo ListUndo
        final TempMotionSyncInfoDouble t1Before = new TempMotionSyncInfoDouble("track-1", "setting-A", false);
        final TempMotionSyncInfoDouble t1After = new TempMotionSyncInfoDouble("track-1", "setting-B", true);
        final HistoryEntryDetail tempSync = decodeOk(
                registry,
                resolver,
                new ListUndoDouble(List.of(t1After), List.of(t1Before), List.of(t1After)),
                "Temp MotionSync",
                false);
        assertDomain(
                tempSync, "MOTION_SYNC", "track-1", "temporarySettings", CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);
        assertTrue(tempSync.changes().get(0).before().orElseThrow().contains("DOMAIN_SETTING_ID"));
        assertTrue(tempSync.changes().get(0).before().orElseThrow().contains("setting-A"));
        assertTrue(tempSync.changes().get(0).after().orElseThrow().contains("DOMAIN_TEMPORARY"));
        assertTrue(tempSync.changes().get(0).after().orElseThrow().contains("BOOL_TRUE"));

        // MAX_NODES limit enforced
        final List<GuideModelingDouble> oversized = new ArrayList<>();
        for (int i = 0; i < NativeHistoryDecodeContext.MAX_NODES + 1; i++) {
            oversized.add(new GuideModelingDouble("g-" + i, i, "m"));
        }
        final NativeHistoryDecodeResult bounded =
                registry.decode(resolver, new ListUndoDouble(oversized, oversized, oversized), "Oversized guides");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, bounded.outcome());
        assertEquals("history.detail.node-or-depth-limit", bounded.diagnosticId());
    }

    @Test
    void parameterControllerFailsClosedOnPre52VersionsWhileOtherDomainsStayAuthorized() {
        for (final String alias : EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES) {
            if (!"cubism.editor-model.guid.value".equals(alias)) {
                assertFalse(
                        EditorHistorySemanticSelectorContract.REQUIRED_ALIASES.contains(alias),
                        "Cubism 5.2+ parameter controller alias must not be in REQUIRED_ALIASES: " + alias);
            }
        }

        // Simulate Cubism 5.0.00-5.1.04 where parameter controller classes do not exist
        final Map<String, StaticSelector> pre52Selectors = new LinkedHashMap<>(allSelectors());
        for (final String alias : EditorHistorySemanticSelectorContract.PARAMETER_CONTROLLER_DOMAIN_REQUIRED_ALIASES) {
            if (!"cubism.editor-model.guid.value".equals(alias)) {
                pre52Selectors.remove(alias);
            }
        }
        final VerifiedMemberResolver pre52Resolver = resolver(pre52Selectors);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ConcreteParamCtrlMarkerDouble marker =
                new ConcreteParamCtrlMarkerDouble("m-1", "Ctrl", true, List.of(), List.of());
        final NativeHistoryDecodeResult blocked =
                registry.decode(pre52Resolver, new SimpleUndoDouble(marker, marker, marker), "Param ctrl on 5.1");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, blocked.outcome());
        assertEquals("history.semantic-operation-unmapped", blocked.diagnosticId());

        // Other 5.0+ domains still decode cleanly on 5.1
        final HistoryEntryDetail canvas = decodeSimple(
                registry, pre52Resolver, new ImageCanvasDouble(1024, 1024), new ImageCanvasDouble(2048, 2048));
        assertDomain(canvas, "IMAGE_CANVAS", "image-canvas", "canvasSize", CubismOperation.UPDATE_MODEL_SETTINGS);
    }

    private static HistoryEntryDetail decodeSimple(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object before,
            final Object after) {
        return decodeOk(registry, resolver, new SimpleUndoDouble(after, before, after), "Domain edit", false);
    }

    private static HistoryEntryDetail decodeOk(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final boolean liveReadable) {
        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, label, liveReadable);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
        return result.detail().orElseThrow();
    }

    private static void assertDomain(
            final HistoryEntryDetail detail,
            final String expectedTargetType,
            final String expectedTargetId,
            final String expectedProperty,
            final CubismOperation expectedOperation) {
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty(), () -> "Unexpected degradation: " + detail.degradationCode());
        assertEquals(1, detail.targets().size());
        assertEquals(expectedTargetType, detail.targets().get(0).type());
        assertEquals(Optional.of(expectedTargetId), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        assertEquals(Optional.of(expectedProperty), detail.changes().get(0).property());
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertNotEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, resolution.operation());
        assertEquals(expectedOperation, resolution.operation());
    }

    private static VerifiedMemberResolver resolver(final Map<String, StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                List.copyOf(selectors.values()),
                ExpandedDomainAndListUndoDecodingTest.class.getClassLoader());
    }

    private static void putClass(final Map<String, StaticSelector> m, final String alias, final Class<?> type) {
        m.put(alias, StaticSelector.classSelector(alias, internal(type)));
    }

    private static void putMethod(
            final Map<String, StaticSelector> m,
            final String alias,
            final Class<?> owner,
            final String name,
            final String descriptor) {
        m.put(alias, method(alias, owner, name, descriptor));
    }

    private static Map<String, StaticSelector> allSelectors() {
        final Map<String, StaticSelector> m = new LinkedHashMap<>();
        // SimpleUndo & ListUndo
        putClass(m, "cubism.editor-history.semantic.simple.class", SimpleUndoDouble.class);
        putMethod(
                m,
                "cubism.editor-history.semantic.simple.target",
                SimpleUndoDouble.class,
                "getTarget",
                "()Ljava/lang/Object;");
        putMethod(
                m,
                "cubism.editor-history.semantic.simple.undo",
                SimpleUndoDouble.class,
                "getUndo",
                "()Ljava/lang/Object;");
        putMethod(
                m,
                "cubism.editor-history.semantic.simple.redo",
                SimpleUndoDouble.class,
                "getRedo",
                "()Ljava/lang/Object;");
        putClass(m, "cubism.editor-history.semantic.list.class", ListUndoDouble.class);
        putMethod(
                m,
                "cubism.editor-history.semantic.list.target",
                ListUndoDouble.class,
                "getTarget",
                "()Ljava/util/List;");
        putMethod(m, "cubism.editor-history.semantic.list.undo", ListUndoDouble.class, "getUndo", "()Ljava/util/List;");
        putMethod(m, "cubism.editor-history.semantic.list.redo", ListUndoDouble.class, "getRedo", "()Ljava/util/List;");

        // Shared ID/GUID/Owner
        putMethod(m, "cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;");
        putMethod(m, "cubism.editor-model.id.value", IdDouble.class, "getString", "()Ljava/lang/String;");
        putMethod(
                m,
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableOwnerDouble.class,
                "getId",
                desc(IdDouble.class));
        putMethod(
                m,
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableOwnerDouble.class,
                "getLocalName",
                "()Ljava/lang/String;");
        putMethod(
                m,
                "cubism.editor-model.editable-mesh-extension.owner",
                OwnedExtensionDouble.class,
                "getOwner",
                desc(ControllableOwnerDouble.class));

        // Mesh editor
        putClass(m, "cubism.editor-model.editable-mesh.class", EditableMeshDouble.class);
        putMethod(
                m,
                "cubism.editor-model.editable-mesh.mesh-guid",
                EditableMeshDouble.class,
                "getMeshGuid",
                desc(GuidDouble.class));
        putMethod(m, "cubism.editor-model.editable-mesh.point-count", EditableMeshDouble.class, "getPointCount", "()I");
        putMethod(
                m,
                "cubism.editor-model.editable-mesh.points",
                EditableMeshDouble.class,
                "getPoints",
                "()Ljava/util/List;");
        putMethod(
                m,
                "cubism.editor-model.editable-mesh.edges",
                EditableMeshDouble.class,
                "getEdges",
                "()Ljava/util/List;");
        putMethod(
                m, "cubism.editor-model.editable-mesh.use-delaunay", EditableMeshDouble.class, "isUseDelaunay", "()Z");
        putClass(m, "cubism.editor-model.stroke-edit-mesh-memory.class", EditMeshMemoryDouble.class);
        putMethod(
                m,
                "cubism.editor-model.stroke-edit-mesh-memory.target-meshes",
                EditMeshMemoryDouble.class,
                "getTargetMeshes",
                "()Ljava/util/List;");
        putClass(m, "cubism.editor-model.stroke-data.class", StrokeDataDouble.class);
        putMethod(
                m,
                "cubism.editor-model.stroke-data.stroked-paths",
                StrokeDataDouble.class,
                "getStrokedPaths",
                "()Ljava/util/List;");
        putMethod(
                m,
                "cubism.editor-model.stroke-data.merged-path",
                StrokeDataDouble.class,
                "getMergedPath",
                "()Ljava/lang/Object;");
        putMethod(
                m,
                "cubism.editor-model.stroke-data.weight-info",
                StrokeDataDouble.class,
                "getWeightInfo",
                "()Ljava/util/List;");

        // Modeling guides
        putClass(m, "cubism.editor-model.guides-setting.class", GuidesSettingDouble.class);
        putMethod(
                m,
                "cubism.editor-model.guides-setting.guides-modeling",
                GuidesSettingDouble.class,
                "getGuidesModeling",
                "()Ljava/util/List;");
        putClass(m, "cubism.editor-model.guide-modeling.class", GuideModelingDouble.class);
        putMethod(
                m,
                "cubism.editor-model.guide-modeling.guid",
                GuideModelingDouble.class,
                "getGuid",
                desc(GuidDouble.class));
        putMethod(m, "cubism.editor-model.guide-modeling.position", GuideModelingDouble.class, "getPosition", "()F");
        putMethod(
                m,
                "cubism.editor-model.guide-modeling.memo",
                GuideModelingDouble.class,
                "getMemo",
                "()Ljava/lang/String;");

        // Parameter controllers (5.2+)
        putClass(m, "cubism.editor-model.param-ctrl-marker.class", AbstractParamCtrlMarkerDouble.class);
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-marker.guid",
                AbstractParamCtrlMarkerDouble.class,
                "getGuid",
                desc(GuidDouble.class));
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-marker.name",
                AbstractParamCtrlMarkerDouble.class,
                "getName",
                "()Ljava/lang/String;");
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-marker.stand-alone",
                AbstractParamCtrlMarkerDouble.class,
                "isStandAlone",
                "()Z");
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-marker.control-param-ids",
                AbstractParamCtrlMarkerDouble.class,
                "getControlParamIds",
                "()Ljava/util/List;");
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-marker.point-guids",
                AbstractParamCtrlMarkerDouble.class,
                "getPointGuids",
                "()Ljava/util/List;");
        putClass(m, "cubism.editor-model.param-ctrl-calc-order-set.class", ParamCtrlCalcOrderSetDouble.class);
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-calc-order-set.list",
                ParamCtrlCalcOrderSetDouble.class,
                "getList",
                "()Ljava/util/List;");
        putClass(
                m, "cubism.editor-model.param-ctrl-target-assessor.class", AbstractParamCtrlTargetAssessorDouble.class);
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-target-assessor.owner-marker-guid",
                AbstractParamCtrlTargetAssessorDouble.class,
                "getOwnerMarkerGuid",
                desc(GuidDouble.class));
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
                AbstractParamCtrlTargetAssessorDouble.class,
                "getTargetMarkerGuid",
                desc(GuidDouble.class));
        putMethod(
                m,
                "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
                AbstractParamCtrlTargetAssessorDouble.class,
                "getTargetTrackGuid",
                desc(GuidDouble.class));

        // Extended interpolation
        putClass(m, "cubism.editor-model.extended-interpolation.class", ExtendedInterpolationDouble.class);
        putMethod(
                m,
                "cubism.editor-model.extended-interpolation.enabled",
                ExtendedInterpolationDouble.class,
                "isEnabled",
                "()Z");
        putMethod(
                m,
                "cubism.editor-model.extended-interpolation.forms",
                ExtendedInterpolationDouble.class,
                "getForms",
                "()Ljava/util/List;");
        putMethod(
                m,
                "cubism.editor-model.extended-interpolation.morph-forms",
                ExtendedInterpolationDouble.class,
                "getMorphForms",
                "()Ljava/util/List;");

        // Canvas
        putClass(m, "cubism.editor-model.image-canvas.class", ImageCanvasDouble.class);
        putMethod(m, "cubism.editor-model.image-canvas.width", ImageCanvasDouble.class, "getWidth", "()I");
        putMethod(m, "cubism.editor-model.image-canvas.height", ImageCanvasDouble.class, "getHeight", "()I");

        // BlendShape constraints
        putClass(m, "cubism.editor-model.morph-constraints.class", MorphConstraintsDouble.class);
        putMethod(
                m,
                "cubism.editor-model.morph-constraints.owner",
                MorphConstraintsDouble.class,
                "getOwner",
                desc(ControllableOwnerDouble.class));
        putMethod(
                m,
                "cubism.editor-model.morph-constraints.entries",
                MorphConstraintsDouble.class,
                "getEntries",
                "()Ljava/util/List;");

        // ArtPath binding
        putClass(m, "cubism.editor-model.art-path-point-to-art-mesh-extension.class", ArtPathBindingDouble.class);
        putMethod(
                m,
                "cubism.editor-model.art-path-point-to-art-mesh-extension.bindings",
                ArtPathBindingDouble.class,
                "getBindings",
                "()Ljava/util/List;");

        // Model viewer
        putClass(m, "cubism.editor-model.model-viewer-setting.class", ModelViewerSettingDouble.class);
        putMethod(
                m,
                "cubism.editor-model.official-export.track-cursor-settings",
                ModelViewerSettingDouble.class,
                "getTrackCursorSettings",
                "()Ljava/util/List;");

        // MotionSync extended
        putClass(m, "cubism.editor-model.motion-sync-preset-manager.class", MotionSyncPresetManagerDouble.class);
        putMethod(
                m,
                "cubism.editor-model.motion-sync-preset-manager.preset-names",
                MotionSyncPresetManagerDouble.class,
                "getPresetNames",
                "()Ljava/util/List;");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-preset-manager.preset-ids",
                MotionSyncPresetManagerDouble.class,
                "getPresetIds",
                "()Ljava/util/List;");
        putClass(m, "cubism.editor-model.motion-sync-post-proc.class", MotionSyncPostProcDouble.class);
        putMethod(
                m,
                "cubism.editor-model.motion-sync-post-proc.blend-percentage",
                MotionSyncPostProcDouble.class,
                "getBlendPercentage",
                "()F");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-post-proc.smooth-amount",
                MotionSyncPostProcDouble.class,
                "getSmoothAmount",
                "()F");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-post-proc.sample-rate",
                MotionSyncPostProcDouble.class,
                "getSampleRate",
                "()I");
        putClass(m, "cubism.editor-model.motion-sync-bake-setting.class", MotionSyncBakeSettingDouble.class);
        putMethod(
                m,
                "cubism.editor-model.motion-sync-bake-setting.making-curve",
                MotionSyncBakeSettingDouble.class,
                "isMakingCurve",
                "()Z");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-bake-setting.adjust-tracks-len",
                MotionSyncBakeSettingDouble.class,
                "isAdjustTracksLen",
                "()Z");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-bake-setting.audio-level-limit",
                MotionSyncBakeSettingDouble.class,
                "getAudioLevelLimit",
                "()F");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-bake-setting.mic-input",
                MotionSyncBakeSettingDouble.class,
                "isMicInput",
                "()Z");
        putMethod(
                m,
                "cubism.editor-model.motion-sync-bake-setting.audio-level-effect-ratio",
                MotionSyncBakeSettingDouble.class,
                "getAudioLevelEffectRatio",
                "()F");
        putClass(m, "cubism.editor-model.motion-sync-temp-setting-info.class", TempMotionSyncInfoDouble.class);
        putMethod(
                m,
                "cubism.editor-model.motion-sync-temp-setting-info.track-id",
                TempMotionSyncInfoDouble.class,
                "getTrackId",
                desc(GuidDouble.class));
        putMethod(
                m,
                "cubism.editor-model.motion-sync-temp-setting-info.setting-id",
                TempMotionSyncInfoDouble.class,
                "getSettingId",
                desc(IdDouble.class));
        putMethod(
                m,
                "cubism.editor-model.motion-sync-temp-setting-info.temporary",
                TempMotionSyncInfoDouble.class,
                "isTemporary",
                "()Z");
        return m;
    }

    // --- Host doubles (all throw AssertionError from toString() to prove toString() is never called) ---

    abstract static class UntrustedHostDouble {
        @Override
        public final String toString() {
            throw new AssertionError("Decoder must never invoke Object.toString() on untrusted host objects");
        }
    }

    static final class SimpleUndoDouble extends UntrustedHostDouble {
        private final Object target;
        private final Object undo;
        private final Object redo;

        SimpleUndoDouble(final Object target, final Object undo, final Object redo) {
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public Object getTarget() {
            return target;
        }

        public Object getUndo() {
            return undo;
        }

        public Object getRedo() {
            return redo;
        }
    }

    static final class ListUndoDouble extends UntrustedHostDouble {
        private final List<?> target;
        private final List<?> undo;
        private final List<?> redo;

        ListUndoDouble(final List<?> target, final List<?> undo, final List<?> redo) {
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public List<?> getTarget() {
            return target;
        }

        public List<?> getUndo() {
            return undo;
        }

        public List<?> getRedo() {
            return redo;
        }
    }

    static final class GuidDouble extends UntrustedHostDouble {
        private final String value;

        GuidDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    static final class IdDouble extends UntrustedHostDouble {
        private final String value;

        IdDouble(final String value) {
            this.value = value;
        }

        public String getString() {
            return value;
        }
    }

    static final class ControllableOwnerDouble extends UntrustedHostDouble {
        private final IdDouble id;
        private final String name;

        ControllableOwnerDouble(final String id, final String name) {
            this.id = new IdDouble(id);
            this.name = name;
        }

        public IdDouble getId() {
            return id;
        }

        public String getLocalName() {
            return name;
        }
    }

    abstract static class OwnedExtensionDouble extends UntrustedHostDouble {
        private final ControllableOwnerDouble owner;

        OwnedExtensionDouble(final ControllableOwnerDouble owner) {
            this.owner = owner;
        }

        public ControllableOwnerDouble getOwner() {
            return owner;
        }
    }

    static final class EditableMeshDouble extends UntrustedHostDouble {
        private final GuidDouble guid;
        private final int pointCount;
        private final List<?> edges;
        private final boolean useDelaunay;

        EditableMeshDouble(final String guid, final int pointCount, final List<?> edges, final boolean useDelaunay) {
            this.guid = new GuidDouble(guid);
            this.pointCount = pointCount;
            this.edges = edges;
            this.useDelaunay = useDelaunay;
        }

        public GuidDouble getMeshGuid() {
            return guid;
        }

        public int getPointCount() {
            return pointCount;
        }

        public List<?> getPoints() {
            return List.of();
        }

        public List<?> getEdges() {
            return edges;
        }

        public boolean isUseDelaunay() {
            return useDelaunay;
        }
    }

    static final class EditMeshMemoryDouble extends UntrustedHostDouble {
        private final List<?> targetMeshes;

        EditMeshMemoryDouble(final List<?> targetMeshes) {
            this.targetMeshes = targetMeshes;
        }

        public List<?> getTargetMeshes() {
            return targetMeshes;
        }
    }

    static final class StrokeDataDouble extends UntrustedHostDouble {
        private final List<?> strokedPaths;
        private final Object mergedPath;
        private final List<?> weightInfo;

        StrokeDataDouble(final List<?> strokedPaths, final Object mergedPath, final List<?> weightInfo) {
            this.strokedPaths = strokedPaths;
            this.mergedPath = mergedPath;
            this.weightInfo = weightInfo;
        }

        public List<?> getStrokedPaths() {
            return strokedPaths;
        }

        public Object getMergedPath() {
            return mergedPath;
        }

        public List<?> getWeightInfo() {
            return weightInfo;
        }
    }

    static final class GuidesSettingDouble extends UntrustedHostDouble {
        private final List<?> guides;

        GuidesSettingDouble(final List<?> guides) {
            this.guides = guides;
        }

        public List<?> getGuidesModeling() {
            return guides;
        }
    }

    static final class GuideModelingDouble extends UntrustedHostDouble {
        private final GuidDouble guid;
        private final float position;
        private final String memo;

        GuideModelingDouble(final String guid, final float position, final String memo) {
            this.guid = new GuidDouble(guid);
            this.position = position;
            this.memo = memo;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public float getPosition() {
            return position;
        }

        public String getMemo() {
            return memo;
        }
    }

    abstract static class AbstractParamCtrlMarkerDouble extends UntrustedHostDouble {
        private final GuidDouble guid;
        private final String name;
        private final boolean standAlone;
        private final List<?> controlParamIds;
        private final List<?> pointGuids;

        AbstractParamCtrlMarkerDouble(
                final String guid,
                final String name,
                final boolean standAlone,
                final List<?> controlParamIds,
                final List<?> pointGuids) {
            this.guid = new GuidDouble(guid);
            this.name = name;
            this.standAlone = standAlone;
            this.controlParamIds = controlParamIds;
            this.pointGuids = pointGuids;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public boolean isStandAlone() {
            return standAlone;
        }

        public List<?> getControlParamIds() {
            return controlParamIds;
        }

        public List<?> getPointGuids() {
            return pointGuids;
        }
    }

    static final class ConcreteParamCtrlMarkerDouble extends AbstractParamCtrlMarkerDouble {
        ConcreteParamCtrlMarkerDouble(
                final String guid,
                final String name,
                final boolean standAlone,
                final List<?> controlParamIds,
                final List<?> pointGuids) {
            super(guid, name, standAlone, controlParamIds, pointGuids);
        }
    }

    static final class ParamCtrlCalcOrderSetDouble extends UntrustedHostDouble {
        private final List<?> list;

        ParamCtrlCalcOrderSetDouble(final List<?> list) {
            this.list = list;
        }

        public List<?> getList() {
            return list;
        }
    }

    abstract static class AbstractParamCtrlTargetAssessorDouble extends UntrustedHostDouble {
        private final GuidDouble ownerMarkerGuid;
        private final GuidDouble targetMarkerGuid;
        private final GuidDouble targetTrackGuid;

        AbstractParamCtrlTargetAssessorDouble(
                final String ownerMarkerGuid, final String targetMarkerGuid, final String targetTrackGuid) {
            this.ownerMarkerGuid = new GuidDouble(ownerMarkerGuid);
            this.targetMarkerGuid = new GuidDouble(targetMarkerGuid);
            this.targetTrackGuid = new GuidDouble(targetTrackGuid);
        }

        public GuidDouble getOwnerMarkerGuid() {
            return ownerMarkerGuid;
        }

        public GuidDouble getTargetMarkerGuid() {
            return targetMarkerGuid;
        }

        public GuidDouble getTargetTrackGuid() {
            return targetTrackGuid;
        }
    }

    static final class ConcreteParamCtrlTargetAssessorDouble extends AbstractParamCtrlTargetAssessorDouble {
        ConcreteParamCtrlTargetAssessorDouble(
                final String ownerMarkerGuid, final String targetMarkerGuid, final String targetTrackGuid) {
            super(ownerMarkerGuid, targetMarkerGuid, targetTrackGuid);
        }
    }

    static final class ExtendedInterpolationDouble extends OwnedExtensionDouble {
        private final boolean enabled;
        private final List<?> forms;
        private final List<?> morphForms;

        ExtendedInterpolationDouble(
                final ControllableOwnerDouble owner,
                final boolean enabled,
                final List<?> forms,
                final List<?> morphForms) {
            super(owner);
            this.enabled = enabled;
            this.forms = forms;
            this.morphForms = morphForms;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public List<?> getForms() {
            return forms;
        }

        public List<?> getMorphForms() {
            return morphForms;
        }
    }

    static final class ImageCanvasDouble extends UntrustedHostDouble {
        private final int width;
        private final int height;

        ImageCanvasDouble(final int width, final int height) {
            this.width = width;
            this.height = height;
        }

        public int getWidth() {
            return width;
        }

        public int getHeight() {
            return height;
        }
    }

    static final class MorphConstraintsDouble extends UntrustedHostDouble {
        private final ControllableOwnerDouble owner;
        private final List<?> entries;

        MorphConstraintsDouble(final ControllableOwnerDouble owner, final List<?> entries) {
            this.owner = owner;
            this.entries = entries;
        }

        public ControllableOwnerDouble getOwner() {
            return owner;
        }

        public List<?> getEntries() {
            return entries;
        }
    }

    static final class ArtPathBindingDouble extends OwnedExtensionDouble {
        private final List<?> bindings;

        ArtPathBindingDouble(final ControllableOwnerDouble owner, final List<?> bindings) {
            super(owner);
            this.bindings = bindings;
        }

        public List<?> getBindings() {
            return bindings;
        }
    }

    static final class ModelViewerSettingDouble extends UntrustedHostDouble {
        private final List<?> trackCursorSettings;

        ModelViewerSettingDouble(final List<?> trackCursorSettings) {
            this.trackCursorSettings = trackCursorSettings;
        }

        public List<?> getTrackCursorSettings() {
            return trackCursorSettings;
        }
    }

    static final class MotionSyncPresetManagerDouble extends UntrustedHostDouble {
        private final List<?> names;
        private final List<?> ids;

        MotionSyncPresetManagerDouble(final List<?> names, final List<?> ids) {
            this.names = names;
            this.ids = ids;
        }

        public List<?> getPresetNames() {
            return names;
        }

        public List<?> getPresetIds() {
            return ids;
        }
    }

    static final class MotionSyncPostProcDouble extends UntrustedHostDouble {
        private final float blendPercentage;
        private final float smoothAmount;
        private final int sampleRate;

        MotionSyncPostProcDouble(final float blendPercentage, final float smoothAmount, final int sampleRate) {
            this.blendPercentage = blendPercentage;
            this.smoothAmount = smoothAmount;
            this.sampleRate = sampleRate;
        }

        public float getBlendPercentage() {
            return blendPercentage;
        }

        public float getSmoothAmount() {
            return smoothAmount;
        }

        public int getSampleRate() {
            return sampleRate;
        }
    }

    static final class MotionSyncBakeSettingDouble extends UntrustedHostDouble {
        private final boolean makingCurve;
        private final boolean adjustTracksLen;
        private final float audioLevelLimit;
        private final boolean micInput;
        private final float audioLevelEffectRatio;

        MotionSyncBakeSettingDouble(
                final boolean makingCurve,
                final boolean adjustTracksLen,
                final float audioLevelLimit,
                final boolean micInput,
                final float audioLevelEffectRatio) {
            this.makingCurve = makingCurve;
            this.adjustTracksLen = adjustTracksLen;
            this.audioLevelLimit = audioLevelLimit;
            this.micInput = micInput;
            this.audioLevelEffectRatio = audioLevelEffectRatio;
        }

        public boolean isMakingCurve() {
            return makingCurve;
        }

        public boolean isAdjustTracksLen() {
            return adjustTracksLen;
        }

        public float getAudioLevelLimit() {
            return audioLevelLimit;
        }

        public boolean isMicInput() {
            return micInput;
        }

        public float getAudioLevelEffectRatio() {
            return audioLevelEffectRatio;
        }
    }

    static final class TempMotionSyncInfoDouble extends UntrustedHostDouble {
        private final GuidDouble trackId;
        private final IdDouble settingId;
        private final boolean temporary;

        TempMotionSyncInfoDouble(final String trackId, final String settingId, final boolean temporary) {
            this.trackId = new GuidDouble(trackId);
            this.settingId = new IdDouble(settingId);
            this.temporary = temporary;
        }

        public GuidDouble getTrackId() {
            return trackId;
        }

        public IdDouble getSettingId() {
            return settingId;
        }

        public boolean isTemporary() {
            return temporary;
        }
    }
}
