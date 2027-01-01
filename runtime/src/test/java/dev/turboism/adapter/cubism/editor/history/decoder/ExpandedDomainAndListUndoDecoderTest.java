package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies all 17 expanded {@code SimpleUndo} and {@code ListUndo} domain payloads across
 * Mesh Editor, Modeling Guides, Parameter Controller (5.2.00+ with {@code INSTANCE_OF} matching),
 * Extended Interpolation, Canvas, Blend Shape Constraint, Art Path Binding, Model Viewer, and
 * Motion Sync Extended, including live-target fallback, post-state degradation, version-gated
 * fail-closed behavior, bounded outputs, and untrusted {@link Object#toString()} safety.
 */
class ExpandedDomainAndListUndoDecoderTest {

    @Test
    void allSeventeenExpandedPayloadsDecodeWithTypedOperations() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. GEditableMesh2 (MeshEditorUndoDecoder)
        final EditableMesh meshBefore =
                new EditableMesh(new GuidValue("mesh-guid-1"), 4, List.of(1, 2, 3, 4), List.of(1, 2), false);
        final EditableMesh meshAfter =
                new EditableMesh(new GuidValue("mesh-guid-1"), 6, List.of(1, 2, 3, 4, 5, 6), List.of(1, 2, 3), true);
        final HistoryEntryDetail meshDetail = decodeOk(
                registry, resolver, new SimpleEntry("Edit mesh", meshAfter, meshBefore, meshAfter), "Edit mesh");
        assertEquals("EDITABLE_MESH", meshDetail.targets().get(0).type());
        assertEquals(Optional.of("mesh-guid-1"), meshDetail.targets().get(0).id());
        assertEquals("meshGeometry", meshDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("MESH_POINT_COUNT", "4"),
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_POINTS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "4")),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_EDGES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_DELAUNAY", HistoryVocabulary.encodeBoolean(false)))),
                meshDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("MESH_POINT_COUNT", "6"),
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_POINTS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "6")),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_EDGES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3")),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_DELAUNAY", HistoryVocabulary.encodeBoolean(true)))),
                meshDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(meshDetail, CubismOperation.REPLACE_DRAWABLE_GEOMETRY);

        // 1b. GEditableMesh2 with missing GUID -> Optional.empty() target id, structured summary preserved
        final EditableMesh meshNoGuid = new EditableMesh(null, 4, List.of(1, 2, 3, 4), List.of(1, 2), false);
        final HistoryEntryDetail meshNoGuidDetail = decodeOk(
                registry, resolver, new SimpleEntry("Edit mesh", meshNoGuid, meshNoGuid, meshNoGuid), "Edit mesh");
        assertEquals("EDITABLE_MESH", meshNoGuidDetail.targets().get(0).type());
        assertEquals(Optional.empty(), meshNoGuidDetail.targets().get(0).id());
        assertTrue(meshNoGuidDetail.changes().get(0).after().orElseThrow().contains("MESH_POINT_COUNT"));

        // 2. StrokeMeshExecutor$EditMeshMemory (MeshEditorUndoDecoder)
        final StrokeMeshMemory smBefore = new StrokeMeshMemory(List.of("m1"));
        final StrokeMeshMemory smAfter = new StrokeMeshMemory(List.of("m1", "m2"));
        final HistoryEntryDetail smDetail =
                decodeOk(registry, resolver, new SimpleEntry("Stroke mesh", smAfter, smBefore, smAfter), "Stroke mesh");
        assertEquals("EDITABLE_MESH", smDetail.targets().get(0).type());
        assertEquals(Optional.empty(), smDetail.targets().get(0).id());
        assertEquals("meshGeometry", smDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "MESH_TARGET_MESHES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                smDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "MESH_TARGET_MESHES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                smDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(smDetail, CubismOperation.REPLACE_DRAWABLE_GEOMETRY);

        // 3. StrokeData (MeshEditorUndoDecoder)
        final StrokeData sdBefore = new StrokeData(List.of("p1"), null, null);
        final StrokeData sdAfter = new StrokeData(List.of("p1", "p2"), new Object(), new Object());
        final HistoryEntryDetail sdDetail =
                decodeOk(registry, resolver, new SimpleEntry("Stroke data", sdAfter, sdBefore, sdAfter), "Stroke data");
        assertEquals("EDITABLE_MESH", sdDetail.targets().get(0).type());
        assertEquals(Optional.empty(), sdDetail.targets().get(0).id());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_STROKED_PATHS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_MERGED_PATH", HistoryVocabulary.encodeBoolean(false)),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_WEIGHT_INFO", HistoryVocabulary.encodeBoolean(false)))),
                sdDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_STROKED_PATHS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_MERGED_PATH", HistoryVocabulary.encodeBoolean(true)),
                                HistoryVocabulary.encodeValueToken(
                                        "MESH_WEIGHT_INFO", HistoryVocabulary.encodeBoolean(true)))),
                sdDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(sdDetail, CubismOperation.REPLACE_DRAWABLE_GEOMETRY);

        // 4. CGuidesSetting (SimpleUndo)
        final GuidesSetting guidesBefore = new GuidesSetting(List.of("g1"));
        final GuidesSetting guidesAfter = new GuidesSetting(List.of("g1", "g2"));
        final HistoryEntryDetail guidesDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Update guides", guidesAfter, guidesBefore, guidesAfter),
                "Update guides");
        assertEquals("MODELING_GUIDES", guidesDetail.targets().get(0).type());
        assertEquals("guides", guidesDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_GUIDES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                guidesDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_GUIDES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                guidesDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(guidesDetail, CubismOperation.UPDATE_MODELING_GUIDE);

        // 5. CGuide_Modeling (ListUndo)
        final ModelingGuide gBefore = new ModelingGuide(new GuidValue("guide-1"), 120.5F, "Center");
        final ModelingGuide gAfter = new ModelingGuide(new GuidValue("guide-1"), 240.0F, "Center shifted");
        final HistoryEntryDetail guideListDetail = decodeOk(
                registry,
                resolver,
                new ListEntry("Move guide", List.of(gAfter), List.of(gBefore), List.of(gAfter)),
                "Move guide");
        assertEquals("MODELING_GUIDE", guideListDetail.targets().get(0).type());
        assertEquals(Optional.of("guide-1"), guideListDetail.targets().get(0).id());
        assertEquals(
                Optional.of("Center shifted"), guideListDetail.targets().get(0).displayName());
        assertEquals("guide", guideListDetail.changes().get(0).property().orElseThrow());
        assertTypedOp(guideListDetail, CubismOperation.UPDATE_MODELING_GUIDE);

        // 5b. CGuide_Modeling in-place ListUndo: deep-copy snapshots emit real SET instead of unchanged ITEM_COUNT
        final ModelingGuide liveGuide = new ModelingGuide(new GuidValue("guide-in-place"), 120.5F, "Center");
        final InPlaceGuideListEntry inPlaceGuideEntry =
                new InPlaceGuideListEntry("Move guide", new ArrayList<>(List.of(liveGuide)));
        liveGuide.reinitFrom(new ModelingGuide(new GuidValue("guide-in-place"), 240.0F, "Center shifted"));

        final VerifiedMemberResolver deepGuideResolver = buildInPlaceListResolver(true);
        final VerifiedMemberResolver shallowGuideResolver = buildInPlaceListResolver(false);

        assertGuideInPlaceSet(registry.decode(deepGuideResolver, inPlaceGuideEntry, "Move guide", true));
        final HistoryEntryDetail shallowGuideTop = registry.decode(
                        shallowGuideResolver, inPlaceGuideEntry, "Move guide", true)
                .detail()
                .orElseThrow();
        assertEquals(
                HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1"),
                shallowGuideTop.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1"),
                shallowGuideTop.changes().get(0).after().orElseThrow());

        final NativeHistoryDecodeResult nonTopGuide =
                registry.decode(deepGuideResolver, inPlaceGuideEntry, "Move guide", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nonTopGuide.outcome());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                nonTopGuide.detail().orElseThrow().detailLevel());
        assertEquals(
                Optional.of("history.detail.post-state-unavailable"),
                nonTopGuide.detail().orElseThrow().degradationCode());

        inPlaceGuideEntry.undo();
        assertEquals(120.5F, liveGuide.position());
        assertGuideInPlaceSet(registry.decode(deepGuideResolver, inPlaceGuideEntry, "Move guide", false));

        inPlaceGuideEntry.redo();
        assertEquals(240.0F, liveGuide.position());
        assertGuideInPlaceSet(registry.decode(deepGuideResolver, inPlaceGuideEntry, "Move guide", true));

        // 6. AParamCtrlMarkerSource (INSTANCE_OF concrete subclass)
        final ConcreteParamCtrlMarker markerBefore = new ConcreteParamCtrlMarker(
                new GuidValue("marker-1"), "EyeMarker", false, List.of("ParamEyeL"), List.of("pt1"));
        final ConcreteParamCtrlMarker markerAfter = new ConcreteParamCtrlMarker(
                new GuidValue("marker-1"),
                "EyeMarker2",
                true,
                List.of("ParamEyeL", "ParamEyeR"),
                List.of("pt1", "pt2"));
        final HistoryEntryDetail markerDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Edit marker", markerAfter, markerBefore, markerAfter),
                "Edit marker");
        assertEquals(
                "PARAMETER_CONTROLLER_MARKER", markerDetail.targets().get(0).type());
        assertEquals(Optional.of("marker-1"), markerDetail.targets().get(0).id());
        assertEquals(Optional.of("EyeMarker2"), markerDetail.targets().get(0).displayName());
        assertEquals("marker", markerDetail.changes().get(0).property().orElseThrow());
        assertTrue(markerDetail.changes().get(0).after().orElseThrow().contains("DOMAIN_STAND_ALONE"));
        assertTypedOp(markerDetail, CubismOperation.MANAGE_PARAMETER_CONTROLLERS);

        // 7. ParamCtrlCalculationOrderSet
        final ParamCtrlCalcOrderSet orderBefore = new ParamCtrlCalcOrderSet(List.of("a"));
        final ParamCtrlCalcOrderSet orderAfter = new ParamCtrlCalcOrderSet(List.of("a", "b"));
        final HistoryEntryDetail orderDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Reorder controllers", orderAfter, orderBefore, orderAfter),
                "Reorder controllers");
        assertEquals("PARAMETER_CONTROLLER_ORDER", orderDetail.targets().get(0).type());
        assertEquals("calculationOrder", orderDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_ENTRIES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                orderDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_ENTRIES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                orderDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(orderDetail, CubismOperation.MANAGE_PARAMETER_CONTROLLERS);

        // 8. AParamCtrlTargetAssessor (INSTANCE_OF concrete subclass + valueAlias extraction)
        final ConcreteParamCtrlAssessor assessorBefore = new ConcreteParamCtrlAssessor(
                new GuidValue("owner-marker-1"), new GuidValue("target-marker-A"), new GuidValue("track-1"));
        final ConcreteParamCtrlAssessor assessorAfter = new ConcreteParamCtrlAssessor(
                new GuidValue("owner-marker-1"), new GuidValue("target-marker-B"), new GuidValue("track-2"));
        final HistoryEntryDetail assessorDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Edit assessor", assessorAfter, assessorBefore, assessorAfter),
                "Edit assessor");
        assertEquals(
                "PARAMETER_CONTROLLER_ASSESSOR", assessorDetail.targets().get(0).type());
        assertEquals(
                Optional.of("owner-marker-1"), assessorDetail.targets().get(0).id());
        assertEquals(
                "targetAssessor", assessorDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_MARKER", "target-marker-A"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_TRACK", "track-1"))),
                assessorDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_MARKER", "target-marker-B"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_TARGET_TRACK", "track-2"))),
                assessorDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(assessorDetail, CubismOperation.MANAGE_PARAMETER_CONTROLLERS);

        // 9. CExtendedInterpolationExtension
        final ControllableOwner ownerMesh = new ControllableOwner(new IdValue("ArtMesh1"), "Face");
        final ExtendedInterpolationExt eiBefore =
                new ExtendedInterpolationExt(ownerMesh, false, List.of("f1"), List.of());
        final ExtendedInterpolationExt eiAfter =
                new ExtendedInterpolationExt(ownerMesh, true, List.of("f1", "f2"), List.of("m1"));
        final HistoryEntryDetail eiDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Toggle extended interpolation", eiAfter, eiBefore, eiAfter),
                "Toggle extended interpolation");
        assertEquals("EXTENDED_INTERPOLATION", eiDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), eiDetail.targets().get(0).id());
        assertEquals(Optional.of("Face"), eiDetail.targets().get(0).displayName());
        assertEquals(
                "extendedInterpolation", eiDetail.changes().get(0).property().orElseThrow());
        assertTypedOp(eiDetail, CubismOperation.SET_PARAMETER_INTERPOLATION);

        // 10. CImageCanvas
        final ImageCanvas canvasBefore = new ImageCanvas(1024, 1024);
        final ImageCanvas canvasAfter = new ImageCanvas(2048, 2048);
        final HistoryEntryDetail canvasDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Resize canvas", canvasAfter, canvasBefore, canvasAfter),
                "Resize canvas");
        assertEquals("CANVAS", canvasDetail.targets().get(0).type());
        assertEquals("canvasSize", canvasDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_WIDTH", "1024"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_HEIGHT", "1024"))),
                canvasDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_WIDTH", "2048"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_HEIGHT", "2048"))),
                canvasDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(canvasDetail, CubismOperation.UPDATE_MODEL_SETTINGS);

        // 11. MorphTargetBlendWeightConstraintSet
        final MorphConstraintSet mcBefore = new MorphConstraintSet(ownerMesh, List.of("c1"));
        final MorphConstraintSet mcAfter = new MorphConstraintSet(ownerMesh, List.of("c1", "c2"));
        final HistoryEntryDetail mcDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("Edit blend weight constraint", mcAfter, mcBefore, mcAfter),
                "Edit blend weight constraint");
        assertEquals("BLEND_SHAPE_CONSTRAINT", mcDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), mcDetail.targets().get(0).id());
        assertEquals(
                "blendWeightConstraint", mcDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_ENTRIES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                mcDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_ENTRIES", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                mcDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(mcDetail, CubismOperation.UPDATE_BLEND_SHAPE_BINDING);

        // 12. CArtPathPointToArtMeshExtension
        final ArtPathBindingExt apbBefore = new ArtPathBindingExt(ownerMesh, List.of("b1"));
        final ArtPathBindingExt apbAfter = new ArtPathBindingExt(ownerMesh, List.of("b1", "b2", "b3"));
        final HistoryEntryDetail apbDetail = decodeOk(
                registry, resolver, new SimpleEntry("Bind art path", apbAfter, apbBefore, apbAfter), "Bind art path");
        assertEquals("ART_PATH_BINDING", apbDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), apbDetail.targets().get(0).id());
        assertEquals("artPathBinding", apbDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_BINDINGS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                apbDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_BINDINGS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3")),
                apbDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(apbDetail, CubismOperation.UPDATE_ART_PATH_POINT_BINDINGS);

        // 13. ModelViewerSetting
        final ModelViewerSetting mvBefore = new ModelViewerSetting(List.of("t1"));
        final ModelViewerSetting mvAfter = new ModelViewerSetting(List.of("t1", "t2"));
        final HistoryEntryDetail mvDetail = decodeOk(
                registry, resolver, new SimpleEntry("Viewer setting", mvAfter, mvBefore, mvAfter), "Viewer setting");
        assertEquals("MODEL_VIEWER_SETTINGS", mvDetail.targets().get(0).type());
        assertEquals("viewerSettings", mvDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_TRACK_CURSOR_SETTINGS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                mvDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "DOMAIN_TRACK_CURSOR_SETTINGS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                mvDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(mvDetail, CubismOperation.UPDATE_EDITOR_UI_STATE);

        // 14. MotionSyncPresetManager
        final MotionSyncPresetManager mspBefore = new MotionSyncPresetManager(List.of("Default"), false);
        final MotionSyncPresetManager mspAfter = new MotionSyncPresetManager(List.of("Default", "Custom"), true);
        final HistoryEntryDetail mspDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("MotionSync presets", mspAfter, mspBefore, mspAfter),
                "MotionSync presets");
        assertEquals("MOTION_SYNC", mspDetail.targets().get(0).type());
        assertEquals("motionSyncPresets", mspDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_PRESETS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_CUSTOMIZED", HistoryVocabulary.encodeBoolean(false)))),
                mspDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_PRESETS", HistoryVocabulary.encodeValueToken("ITEM_COUNT", "2")),
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_CUSTOMIZED", HistoryVocabulary.encodeBoolean(true)))),
                mspDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(mspDetail, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);

        // 15. MotionSyncPostProcSetting
        final MotionSyncPostProcSetting msppBefore = new MotionSyncPostProcSetting(50.0F, 0.2F, 60);
        final MotionSyncPostProcSetting msppAfter = new MotionSyncPostProcSetting(80.0F, 0.5F, 120);
        final HistoryEntryDetail msppDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("MotionSync post-proc", msppAfter, msppBefore, msppAfter),
                "MotionSync post-proc");
        assertEquals("MOTION_SYNC", msppDetail.targets().get(0).type());
        assertEquals(
                "motionSyncPostProc", msppDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_BLEND_PERCENTAGE", "50.0"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_SMOOTH_AMOUNT", "0.2"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_SAMPLE_RATE", "60"))),
                msppDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_BLEND_PERCENTAGE", "80.0"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_SMOOTH_AMOUNT", "0.5"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_SAMPLE_RATE", "120"))),
                msppDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(msppDetail, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);

        // 16. MotionSyncBakeSetting
        final MotionSyncBakeSetting msbBefore = new MotionSyncBakeSetting(false, false, 0.1F, false, 1.0F);
        final MotionSyncBakeSetting msbAfter = new MotionSyncBakeSetting(true, true, 0.5F, true, 2.0F);
        final HistoryEntryDetail msbDetail = decodeOk(
                registry,
                resolver,
                new SimpleEntry("MotionSync bake", msbAfter, msbBefore, msbAfter),
                "MotionSync bake");
        assertEquals("MOTION_SYNC", msbDetail.targets().get(0).type());
        assertEquals("motionSyncBake", msbDetail.changes().get(0).property().orElseThrow());
        assertTypedOp(msbDetail, CubismOperation.BAKE_MOTION_SYNC);

        // 17. CTemporaryMotionSyncSettingMap$TemporarySettingInfo (ListUndo)
        final TempMotionSyncSettingInfo tsBefore =
                new TempMotionSyncSettingInfo(new GuidValue("track-9"), new IdValue("set-1"), false);
        final TempMotionSyncSettingInfo tsAfter =
                new TempMotionSyncSettingInfo(new GuidValue("track-9"), new IdValue("set-2"), true);
        final HistoryEntryDetail tsDetail = decodeOk(
                registry,
                resolver,
                new ListEntry("Temp MotionSync", List.of(tsAfter), List.of(tsBefore), List.of(tsAfter)),
                "Temp MotionSync");
        assertEquals("MOTION_SYNC_TEMPORARY_SETTING", tsDetail.targets().get(0).type());
        assertEquals(Optional.of("track-9"), tsDetail.targets().get(0).id());
        assertEquals("temporarySetting", tsDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_SETTING_ID", "set-1"),
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_TEMPORARY", HistoryVocabulary.encodeBoolean(false)))),
                tsDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_SETTING_ID", "set-2"),
                                HistoryVocabulary.encodeValueToken(
                                        "DOMAIN_TEMPORARY", HistoryVocabulary.encodeBoolean(true)))),
                tsDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(tsDetail, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);
    }

    @Test
    void liveTargetFallbackAndPostStateUnavailableDegradation() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // MeshEditorUndoDecoder: redo == null, livePostStateAllowed = true -> reads live target
        final EditableMesh meshBefore =
                new EditableMesh(new GuidValue("m-live"), 3, List.of(1, 2, 3), List.of(1), false);
        final EditableMesh meshLive =
                new EditableMesh(new GuidValue("m-live"), 5, List.of(1, 2, 3, 4, 5), List.of(1, 2), true);
        final HistoryEntryDetail meshLiveDetail = registry.decode(
                        resolver, new SimpleEntry("Edit mesh", meshLive, meshBefore, null), "Edit mesh", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, meshLiveDetail.detailLevel());
        assertTrue(meshLiveDetail.degradationCode().isEmpty());
        assertTrue(meshLiveDetail.changes().get(0).after().orElseThrow().contains("MESH_POINT_COUNT"));

        // MeshEditorUndoDecoder: redo == null, livePostStateAllowed = false -> PARTIAL + post-state-unavailable
        final HistoryEntryDetail meshDegraded = registry.decode(
                        resolver, new SimpleEntry("Edit mesh", meshLive, meshBefore, null), "Edit mesh", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, meshDegraded.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), meshDegraded.degradationCode());
        assertEquals("EDITABLE_MESH", meshDegraded.targets().get(0).type());
        assertEquals(Optional.of("m-live"), meshDegraded.targets().get(0).id());
        assertTrue(meshDegraded.changes().isEmpty());

        // DomainUndoDecoder: redo == null, livePostStateAllowed = true vs false
        final ImageCanvas cBefore = new ImageCanvas(512, 512);
        final ImageCanvas cLive = new ImageCanvas(1024, 1024);
        final HistoryEntryDetail cLiveDetail = registry.decode(
                        resolver, new SimpleEntry("Canvas", cLive, cBefore, null), "Canvas", true)
                .detail()
                .orElseThrow();
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_WIDTH", "1024"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_HEIGHT", "1024")))),
                cLiveDetail.changes().get(0).after());
        final HistoryEntryDetail cWithheldDetail = registry.decode(
                        resolver, new SimpleEntry("Canvas", cLive, cBefore, null), "Canvas", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, cWithheldDetail.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), cWithheldDetail.degradationCode());
        assertEquals("CANVAS", cWithheldDetail.targets().get(0).type());
        assertTrue(cWithheldDetail.changes().isEmpty());

        // DomainUndoDecoder.tryDecodeDomainList empty-diff fallback emits ITEM_COUNT token
        final ModelingGuide gSame = new ModelingGuide(new GuidValue("g-same"), 10.0F, "Top");
        final HistoryEntryDetail gUnchangedDetail = registry.decode(
                        resolver,
                        new ListEntry("Guide", List.of(gSame), List.of(gSame), List.of(gSame)),
                        "Guide",
                        false)
                .detail()
                .orElseThrow();
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                gUnchangedDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("ITEM_COUNT", "1")),
                gUnchangedDetail.changes().get(0).after());

        // ListUndoDecoder (CGuide_Modeling & TemporarySettingInfo): live fallback vs post-state-unavailable
        final ModelingGuide gBefore = new ModelingGuide(new GuidValue("g-live"), 10.0F, "Top");
        final ModelingGuide gLive = new ModelingGuide(new GuidValue("g-live"), 20.0F, "Bottom");
        final HistoryEntryDetail gLiveDetail = registry.decode(
                        resolver, new ListEntry("Guide", List.of(gLive), List.of(gBefore), null), "Guide", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, gLiveDetail.detailLevel());
        assertTrue(gLiveDetail.changes().get(0).after().orElseThrow().contains("DOMAIN_POSITION"));

        final HistoryEntryDetail gDegraded = registry.decode(
                        resolver, new ListEntry("Guide", List.of(gLive), List.of(gBefore), null), "Guide", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, gDegraded.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), gDegraded.degradationCode());
        assertEquals("MODELING_GUIDE", gDegraded.targets().get(0).type());
        assertEquals(Optional.of("g-live"), gDegraded.targets().get(0).id());
        assertTrue(gDegraded.changes().isEmpty());

        final TempMotionSyncSettingInfo tsBefore =
                new TempMotionSyncSettingInfo(new GuidValue("tr-1"), new IdValue("s1"), false);
        final HistoryEntryDetail tsDegraded = registry.decode(
                        resolver, new ListEntry("TempMS", List.of(tsBefore), List.of(tsBefore), null), "TempMS", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, tsDegraded.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), tsDegraded.degradationCode());
        assertEquals(
                "MOTION_SYNC_TEMPORARY_SETTING", tsDegraded.targets().get(0).type());
        assertEquals(Optional.of("tr-1"), tsDegraded.targets().get(0).id());
    }

    @Test
    void parameterControllerFailsClosedOnCubism50To51WhileAllFourteenOtherPayloadsDecode() {
        final VerifiedMemberResolver resolver50 = buildResolver(false);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // All 3 Parameter Controller payloads fail closed on 5.0.00-5.1.03
        final ConcreteParamCtrlMarker marker =
                new ConcreteParamCtrlMarker(new GuidValue("m-1"), "M", false, List.of(), List.of());
        final NativeHistoryDecodeResult markerRes =
                registry.decode(resolver50, new SimpleEntry("Marker", marker, marker, marker), "Marker");
        assertNotEquals(NativeHistoryDecodeResult.Outcome.DECODED, markerRes.outcome());

        final ParamCtrlCalcOrderSet order = new ParamCtrlCalcOrderSet(List.of());
        final NativeHistoryDecodeResult orderRes =
                registry.decode(resolver50, new SimpleEntry("Order", order, order, order), "Order");
        assertNotEquals(NativeHistoryDecodeResult.Outcome.DECODED, orderRes.outcome());

        final ConcreteParamCtrlAssessor assessor =
                new ConcreteParamCtrlAssessor(new GuidValue("o"), new GuidValue("t"), new GuidValue("tr"));
        final NativeHistoryDecodeResult assessorRes =
                registry.decode(resolver50, new SimpleEntry("Assessor", assessor, assessor, assessor), "Assessor");
        assertNotEquals(NativeHistoryDecodeResult.Outcome.DECODED, assessorRes.outcome());

        // Representative 5.0.00+ payloads still decode cleanly without parameter controller aliases
        final ImageCanvas c1 = new ImageCanvas(512, 512);
        final ImageCanvas c2 = new ImageCanvas(1024, 1024);
        assertTypedOp(
                decodeOk(registry, resolver50, new SimpleEntry("Canvas", c2, c1, c2), "Canvas"),
                CubismOperation.UPDATE_MODEL_SETTINGS);

        final EditableMesh mesh = new EditableMesh(new GuidValue("m50"), 3, List.of(1, 2, 3), List.of(1), false);
        assertTypedOp(
                decodeOk(registry, resolver50, new SimpleEntry("Mesh", mesh, mesh, mesh), "Mesh"),
                CubismOperation.REPLACE_DRAWABLE_GEOMETRY);

        final ModelingGuide guide = new ModelingGuide(new GuidValue("g50"), 10.0F, "G");
        assertTypedOp(
                decodeOk(
                        registry,
                        resolver50,
                        new ListEntry("Add guide", List.of(guide), List.of(), List.of(guide)),
                        "Add guide"),
                CubismOperation.UPDATE_MODELING_GUIDE);
    }

    @Test
    void listUndoAddRemoveModifyMixedAndEmptyEdgeCases() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final ModelingGuide g1 = new ModelingGuide(new GuidValue("g1"), 10.0F, "One");
        final ModelingGuide g1Moved = new ModelingGuide(new GuidValue("g1"), 15.0F, "One");
        final ModelingGuide g2 = new ModelingGuide(new GuidValue("g2"), 20.0F, "Two");
        final ModelingGuide g3 = new ModelingGuide(new GuidValue("g3"), 30.0F, "Three");

        // Add from empty
        final HistoryEntryDetail addDetail = decodeOk(
                registry, resolver, new ListEntry("Add guide", List.of(g1), List.of(), List.of(g1)), "Add guide");
        assertEquals(1, addDetail.changes().size());
        assertEquals(HistoryChange.Operation.ADD, addDetail.changes().get(0).operation());
        assertTypedOp(addDetail, CubismOperation.UPDATE_MODELING_GUIDE);

        // Remove to empty
        final HistoryEntryDetail removeDetail = decodeOk(
                registry, resolver, new ListEntry("Remove guide", List.of(), List.of(g1), List.of()), "Remove guide");
        assertEquals(1, removeDetail.changes().size());
        assertEquals(
                HistoryChange.Operation.REMOVE, removeDetail.changes().get(0).operation());
        assertTypedOp(removeDetail, CubismOperation.UPDATE_MODELING_GUIDE);

        // Mixed batch: g1 modified (SET), g3 added (ADD), g2 removed (REMOVE)
        final HistoryEntryDetail mixedDetail = decodeOk(
                registry,
                resolver,
                new ListEntry("Batch guides", List.of(g1Moved, g3), List.of(g1, g2), List.of(g1Moved, g3)),
                "Batch guides");
        assertEquals(3, mixedDetail.changes().size());
        assertEquals(
                List.of(HistoryChange.Operation.SET, HistoryChange.Operation.ADD, HistoryChange.Operation.REMOVE),
                mixedDetail.changes().stream().map(HistoryChange::operation).toList());
        assertTypedOp(mixedDetail, CubismOperation.UPDATE_MODELING_GUIDE);

        // TemporarySettingInfo add from empty and remove to empty
        final TempMotionSyncSettingInfo ts1 =
                new TempMotionSyncSettingInfo(new GuidValue("t1"), new IdValue("s1"), true);
        final HistoryEntryDetail tsAdd = decodeOk(
                registry, resolver, new ListEntry("Add temp", List.of(ts1), List.of(), List.of(ts1)), "Add temp");
        assertEquals(HistoryChange.Operation.ADD, tsAdd.changes().get(0).operation());
        assertTypedOp(tsAdd, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);

        final HistoryEntryDetail tsRemove = decodeOk(
                registry, resolver, new ListEntry("Remove temp", List.of(), List.of(ts1), List.of()), "Remove temp");
        assertEquals(HistoryChange.Operation.REMOVE, tsRemove.changes().get(0).operation());
        assertTypedOp(tsRemove, CubismOperation.REPLACE_MOTION_SYNC_SETTINGS);
    }

    @Test
    void boundedOutputsAndUntrustedToStringSafety() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // Oversized list (> MAX_NODES) fails closed with history.detail.node-or-depth-limit
        final List<ModelingGuide> manyGuides = new ArrayList<>();
        for (int i = 0; i < NativeHistoryDecodeContext.MAX_NODES + 20; i++) {
            manyGuides.add(new ModelingGuide(new GuidValue("g-" + i), i, "Memo-" + i));
        }
        final NativeHistoryDecodeResult oversizedResult = registry.decode(
                resolver, new ListEntry("Many guides", manyGuides, List.of(), manyGuides), "Many guides");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, oversizedResult.outcome());
        assertEquals("history.detail.node-or-depth-limit", oversizedResult.diagnosticId());

        // List at exactly MAX_NODES decodes cleanly with bounded targets & changes
        final List<ModelingGuide> maxGuides = manyGuides.subList(0, NativeHistoryDecodeContext.MAX_NODES);
        final HistoryEntryDetail boundedList = decodeOk(
                registry, resolver, new ListEntry("Max guides", maxGuides, List.of(), maxGuides), "Max guides");
        assertEquals(NativeHistoryDecodeContext.MAX_NODES, boundedList.targets().size());
        assertEquals(NativeHistoryDecodeContext.MAX_NODES, boundedList.changes().size());

        // Oversized string (> MAX_STRING_LENGTH) is strictly bounded
        final String longMemo = "x".repeat(NativeHistoryDecodeContext.MAX_STRING_LENGTH * 2);
        final ModelingGuide longGuide = new ModelingGuide(new GuidValue("g-long"), 1.0F, longMemo);
        final HistoryEntryDetail boundedStr = decodeOk(
                registry,
                resolver,
                new ListEntry("Long memo", List.of(longGuide), List.of(), List.of(longGuide)),
                "Long memo");
        assertTrue(boundedStr.changes().get(0).after().orElseThrow().length()
                <= NativeHistoryDecodeContext.MAX_STRING_LENGTH);

        // All host doubles extend NoToStringBase (throwing AssertionError on toString());
        // reaching here proves zero Object.toString() calls across all decoders.
    }

    @Test
    void singleDomainDecodeReusesMatchedRuleAndListTargetRuleMatchesWithoutExtraConversion() {
        final VerifiedMemberResolver resolver = buildResolver(true);
        final NativeHistoryDomainCatalog catalog = NativeHistoryDomainCatalog.instance();
        assertTrue(catalog.targets().size() >= 32, "Expected bundled catalog to contain at least 32 target rules");

        // Verify simple domain decode matches ModelTargetProjection.resolveDomain for rules across the catalog.
        final ImageCanvas canvasBefore = new ImageCanvas(512, 512);
        final ImageCanvas canvasAfter = new ImageCanvas(1024, 768);
        final NativeHistoryDecodeResult simpleResult = DomainUndoDecoder.tryDecodeSimpleDomain(
                        new SimpleEntry("Resize canvas", canvasAfter, canvasBefore, canvasAfter),
                        "Resize canvas",
                        canvasAfter,
                        canvasBefore,
                        canvasAfter,
                        new NativeHistoryDecodeContext(resolver))
                .orElseThrow();
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, simpleResult.outcome());
        assertEquals(
                ModelTargetProjection.resolveDomain(resolver, canvasAfter).orElseThrow(),
                simpleResult.detail().orElseThrow().targets().get(0));

        // Verify ListTargetRule.matches produces identical results to asTargetRule().matches(...) for all cases.
        final ModelingGuide guide = new ModelingGuide(new GuidValue("g-match"), 12.0F, "Guide");
        final TempMotionSyncSettingInfo tempSetting =
                new TempMotionSyncSettingInfo(new GuidValue("tr-match"), new IdValue("s-match"), true);
        final Object unmatched = new Object();
        for (final NativeHistoryDomainCatalog.ListTargetRule listRule : catalog.listTargets()) {
            final NativeHistoryDomainCatalog.TargetRule asTarget = listRule.asTargetRule();
            for (final Object candidate : new Object[] {guide, tempSetting, unmatched, null}) {
                assertEquals(
                        asTarget.matches(resolver, candidate),
                        listRule.matches(resolver, candidate),
                        "ListTargetRule.matches must equal TargetRule.matches for " + listRule.targetType());
            }
        }

        // Verify subtype matching (matchSubtypes=true) via shared matchesClass helper.
        final ConcreteParamCtrlMarker marker =
                new ConcreteParamCtrlMarker(new GuidValue("m-sub"), "Sub", true, List.of(), List.of());
        assertTrue(NativeHistoryDomainCatalog.matchesClass(
                resolver, "cubism.editor-model.param-ctrl-marker.class", true, marker));
        assertTrue(!NativeHistoryDomainCatalog.matchesClass(
                resolver, "cubism.editor-model.param-ctrl-marker.class", false, marker));
        assertTrue(!NativeHistoryDomainCatalog.matchesClass(
                resolver, "cubism.editor-model.param-ctrl-marker.class", true, null));
    }

    @Test
    void warpBezierExtensionAndMeshGenerateSettingDecodeLiveFallbackDegradeAndFailClosed() {
        final VerifiedMemberResolver fullResolver = buildResolver(true);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. CWarpDeformerBezierExtension normal SimpleUndo decode
        final ControllableOwner warpOwner = new ControllableOwner(new IdValue("D_WARP_HEAD"), "HeadWarp");
        final WarpBezierExtension bezierBefore = new WarpBezierExtension(warpOwner, 1, 2, 2);
        final WarpBezierExtension bezierAfter = new WarpBezierExtension(warpOwner, 3, 4, 5);
        final HistoryEntryDetail bezierDetail = decodeOk(
                registry,
                fullResolver,
                new SimpleEntry("CUB3-0679", bezierAfter, bezierBefore, bezierAfter),
                "CUB3-0679");
        assertEquals("WARP_BEZIER_EXTENSION", bezierDetail.targets().get(0).type());
        assertEquals(Optional.of("D_WARP_HEAD"), bezierDetail.targets().get(0).id());
        assertEquals(Optional.of("HeadWarp"), bezierDetail.targets().get(0).displayName());
        assertEquals("bezierDivision", bezierDetail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_EDIT_LEVEL", "1"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_BEZIER_COL", "2"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_BEZIER_ROW", "2"))),
                bezierDetail.changes().get(0).before().orElseThrow());
        assertEquals(
                HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        List.of(
                                HistoryVocabulary.encodeValueToken("DOMAIN_EDIT_LEVEL", "3"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_BEZIER_COL", "4"),
                                HistoryVocabulary.encodeValueToken("DOMAIN_BEZIER_ROW", "5"))),
                bezierDetail.changes().get(0).after().orElseThrow());
        assertTypedOp(bezierDetail, CubismOperation.UPDATE_DEFORMER_PROPERTIES);

        // Live-target fallback (redo == null, mayReadLiveTarget == true)
        final HistoryEntryDetail bezierLive = registry.decode(
                        fullResolver, new SimpleEntry("CUB3-0679", bezierAfter, bezierBefore, null), "CUB3-0679", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, bezierLive.detailLevel());
        assertTrue(bezierLive.degradationCode().isEmpty());
        assertEquals(
                bezierDetail.changes().get(0).after(),
                bezierLive.changes().get(0).after());

        // Post-state unavailable degradation (redo == null, mayReadLiveTarget == false)
        final HistoryEntryDetail bezierDegraded = registry.decode(
                        fullResolver, new SimpleEntry("CUB3-0679", bezierAfter, bezierBefore, null), "CUB3-0679", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, bezierDegraded.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), bezierDegraded.degradationCode());
        assertEquals("WARP_BEZIER_EXTENSION", bezierDegraded.targets().get(0).type());
        assertEquals(Optional.of("D_WARP_HEAD"), bezierDegraded.targets().get(0).id());
        assertTrue(bezierDegraded.changes().isEmpty());

        // 2. MeshGenerateSetting normal SimpleUndo decode + 256-char priority budget
        final MeshGenerateSetting settingBefore = new MeshGenerateSetting(100, 100, 10, 5, 2, 1.0F, 3, 10);
        final MeshGenerateSetting settingAfter = new MeshGenerateSetting(200, 150, 12, 6, 3, 1.5F, 4, 20);
        final HistoryEntryDetail settingDetail = decodeOk(
                registry,
                fullResolver,
                new SimpleEntry("Auto mesh generate", settingAfter, settingBefore, settingAfter),
                "Auto mesh generate");
        assertEquals("MESH_GENERATE_SETTING", settingDetail.targets().get(0).type());
        assertEquals(
                Optional.of("mesh-generate-setting"),
                settingDetail.targets().get(0).id());
        assertEquals(
                "meshGenerateSetting", settingDetail.changes().get(0).property().orElseThrow());
        final String beforeSummary = settingDetail.changes().get(0).before().orElseThrow();
        final String afterSummary = settingDetail.changes().get(0).after().orElseThrow();
        assertTrue(beforeSummary.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH);
        assertTrue(afterSummary.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH);
        assertTrue(beforeSummary.contains("DOMAIN_OUTER_DENSITY"));
        assertTrue(beforeSummary.contains("DOMAIN_INNER_DENSITY"));
        assertTrue(beforeSummary.contains("DOMAIN_MARGIN"));
        assertTrue(beforeSummary.contains("DOMAIN_THRESHOLD_ALPHA"));
        assertTrue(afterSummary.contains("DOMAIN_OUTER_DENSITY"));
        assertTrue(afterSummary.contains("DOMAIN_INNER_DENSITY"));
        assertTrue(afterSummary.contains("DOMAIN_MARGIN"));
        assertTrue(afterSummary.contains("DOMAIN_THRESHOLD_ALPHA"));
        assertNotEquals(beforeSummary, afterSummary);
        assertTypedOp(settingDetail, CubismOperation.AUTO_GENERATE_DRAWABLE_MESH);

        // Live-target fallback (redo == null, mayReadLiveTarget == true)
        final HistoryEntryDetail settingLive = registry.decode(
                        fullResolver,
                        new SimpleEntry("Auto mesh generate", settingAfter, settingBefore, null),
                        "Auto mesh generate",
                        true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, settingLive.detailLevel());
        assertTrue(settingLive.degradationCode().isEmpty());
        assertEquals(Optional.of(afterSummary), settingLive.changes().get(0).after());

        // Post-state unavailable degradation (redo == null, mayReadLiveTarget == false)
        final HistoryEntryDetail settingDegraded = registry.decode(
                        fullResolver,
                        new SimpleEntry("Auto mesh generate", settingAfter, settingBefore, null),
                        "Auto mesh generate",
                        false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, settingDegraded.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), settingDegraded.degradationCode());
        assertEquals("MESH_GENERATE_SETTING", settingDegraded.targets().get(0).type());
        assertTrue(settingDegraded.changes().isEmpty());

        // 3. Unauthorized feature groups fail closed (missing required aliases)
        final VerifiedMemberResolver unauthorizedResolver = TestVerifiedResolvers.create(
                "5.0.00",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                List.of(
                        cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                        method(
                                "cubism.editor-history.semantic.simple.target",
                                SimpleEntry.class,
                                "target",
                                desc(Object.class)),
                        method(
                                "cubism.editor-history.semantic.simple.undo",
                                SimpleEntry.class,
                                "undo",
                                desc(Object.class)),
                        method(
                                "cubism.editor-history.semantic.simple.redo",
                                SimpleEntry.class,
                                "redo",
                                desc(Object.class)),
                        cls("cubism.editor-model.warp-bezier-extension.class", WarpBezierExtension.class),
                        cls("cubism.editor-model.mesh-generate-setting.class", MeshGenerateSetting.class)),
                ExpandedDomainAndListUndoDecoderTest.class.getClassLoader());
        final NativeHistoryDecodeResult unauthorizedBezier = registry.decode(
                unauthorizedResolver,
                new SimpleEntry("CUB3-0679", bezierAfter, bezierBefore, bezierAfter),
                "CUB3-0679");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unauthorizedBezier.outcome());
        final NativeHistoryDecodeResult unauthorizedSetting = registry.decode(
                unauthorizedResolver,
                new SimpleEntry("Auto mesh generate", settingAfter, settingBefore, settingAfter),
                "Auto mesh generate");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unauthorizedSetting.outcome());
        // Both test doubles extend NoToStringBase, proving Object.toString() is never invoked.
    }

    private static HistoryEntryDetail decodeOk(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label) {
        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, label);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty());
        return detail;
    }

    private static void assertTypedOp(final HistoryEntryDetail detail, final CubismOperation expected) {
        final CubismOperation resolved = NativeHistoryOperations.resolve(detail).operation();
        assertNotEquals(CubismOperation.EXECUTE_EDITOR_COMMAND, resolved);
        assertEquals(expected, resolved);
    }

    private static VerifiedMemberResolver buildResolver(final boolean includeParamController) {
        final List<StaticSelector> selectors = new ArrayList<>(List.of(
                // SimpleUndo & ListUndo bases
                cls("cubism.editor-history.semantic.simple.class", SimpleEntry.class),
                method("cubism.editor-history.semantic.simple.target", SimpleEntry.class, "target", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.undo", SimpleEntry.class, "undo", desc(Object.class)),
                method("cubism.editor-history.semantic.simple.redo", SimpleEntry.class, "redo", desc(Object.class)),
                cls("cubism.editor-history.semantic.list.class", ListEntry.class),
                method("cubism.editor-history.semantic.list.target", ListEntry.class, "target", desc(List.class)),
                method("cubism.editor-history.semantic.list.undo", ListEntry.class, "undo", desc(List.class)),
                method("cubism.editor-history.semantic.list.redo", ListEntry.class, "redo", desc(List.class)),
                // Common ID / GUID / Owner
                method("cubism.editor-model.id.value", IdValue.class, "value", desc(String.class)),
                method("cubism.editor-model.guid.value", GuidValue.class, "value", desc(String.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.id",
                        ControllableOwner.class,
                        "id",
                        desc(IdValue.class)),
                method(
                        "cubism.editor-model.parameter-controllable-source.local-name",
                        ControllableOwner.class,
                        "name",
                        desc(String.class)),
                method(
                        "cubism.editor-model.editable-mesh-extension.owner",
                        OwnedExtensionBase.class,
                        "owner",
                        desc(ControllableOwner.class)),
                // 1. Mesh Editor
                cls("cubism.editor-model.editable-mesh.class", EditableMesh.class),
                method(
                        "cubism.editor-model.editable-mesh.mesh-guid",
                        EditableMesh.class,
                        "meshGuid",
                        desc(GuidValue.class)),
                method("cubism.editor-model.editable-mesh.point-count", EditableMesh.class, "pointCount", "()I"),
                method("cubism.editor-model.editable-mesh.points", EditableMesh.class, "points", desc(List.class)),
                method("cubism.editor-model.editable-mesh.edges", EditableMesh.class, "edges", desc(List.class)),
                method("cubism.editor-model.editable-mesh.use-delaunay", EditableMesh.class, "useDelaunay", "()Z"),
                cls("cubism.editor-model.stroke-mesh-memory.class", StrokeMeshMemory.class),
                method(
                        "cubism.editor-model.stroke-mesh-memory.target-meshes",
                        StrokeMeshMemory.class,
                        "targetMeshes",
                        desc(List.class)),
                cls("cubism.editor-model.stroke-data.class", StrokeData.class),
                method(
                        "cubism.editor-model.stroke-data.stroked-paths",
                        StrokeData.class,
                        "strokedPaths",
                        desc(List.class)),
                method(
                        "cubism.editor-model.stroke-data.merged-path",
                        StrokeData.class,
                        "mergedPath",
                        desc(Object.class)),
                method(
                        "cubism.editor-model.stroke-data.weight-info",
                        StrokeData.class,
                        "weightInfo",
                        desc(Object.class)),
                // 2. Modeling Guides
                cls("cubism.editor-model.guides-setting.class", GuidesSetting.class),
                method(
                        "cubism.editor-model.guides-setting.guides-modeling",
                        GuidesSetting.class,
                        "guidesModeling",
                        desc(List.class)),
                cls("cubism.editor-model.guide-modeling.class", ModelingGuide.class),
                method("cubism.editor-model.guide-modeling.guid", ModelingGuide.class, "guid", desc(GuidValue.class)),
                method("cubism.editor-model.guide-modeling.position", ModelingGuide.class, "position", "()F"),
                method("cubism.editor-model.guide-modeling.memo", ModelingGuide.class, "memo", desc(String.class)),
                // 4. Extended Interpolation
                cls("cubism.editor-model.extended-interpolation.class", ExtendedInterpolationExt.class),
                method(
                        "cubism.editor-model.extended-interpolation.enabled",
                        ExtendedInterpolationExt.class,
                        "enabled",
                        "()Z"),
                method(
                        "cubism.editor-model.extended-interpolation.forms",
                        ExtendedInterpolationExt.class,
                        "forms",
                        desc(List.class)),
                method(
                        "cubism.editor-model.extended-interpolation.morph-forms",
                        ExtendedInterpolationExt.class,
                        "morphForms",
                        desc(List.class)),
                // 5. Canvas
                cls("cubism.editor-model.image-canvas.class", ImageCanvas.class),
                method("cubism.editor-model.image-canvas.width", ImageCanvas.class, "width", "()I"),
                method("cubism.editor-model.image-canvas.height", ImageCanvas.class, "height", "()I"),
                // 6. Blend Shape Constraint
                cls("cubism.editor-model.morph-constraints.class", MorphConstraintSet.class),
                method(
                        "cubism.editor-model.morph-constraints.owner",
                        MorphConstraintSet.class,
                        "owner",
                        desc(ControllableOwner.class)),
                method(
                        "cubism.editor-model.morph-constraints.entries",
                        MorphConstraintSet.class,
                        "entries",
                        desc(List.class)),
                // 7. Art Path Binding
                cls("cubism.editor-model.art-path-point-to-art-mesh-extension.class", ArtPathBindingExt.class),
                method(
                        "cubism.editor-model.art-path-point-to-art-mesh-extension.bindings",
                        ArtPathBindingExt.class,
                        "bindings",
                        desc(List.class)),
                // 8. Model Viewer
                cls("cubism.editor-model.model-viewer-setting.class", ModelViewerSetting.class),
                method(
                        "cubism.editor-model.official-export.track-cursor-settings",
                        ModelViewerSetting.class,
                        "trackCursorSettings",
                        desc(List.class)),
                // 9. Motion Sync Extended
                cls("cubism.editor-model.motion-sync-preset-manager.class", MotionSyncPresetManager.class),
                method(
                        "cubism.editor-model.motion-sync-preset-manager.existed-preset-names",
                        MotionSyncPresetManager.class,
                        "existedPresetNames",
                        desc(List.class)),
                method(
                        "cubism.editor-model.motion-sync-preset-manager.has-customized-presets",
                        MotionSyncPresetManager.class,
                        "hasCustomizedPresets",
                        "()Z"),
                cls("cubism.editor-model.motion-sync-post-proc.class", MotionSyncPostProcSetting.class),
                method(
                        "cubism.editor-model.motion-sync-post-proc.blend-percentage",
                        MotionSyncPostProcSetting.class,
                        "blendPercentage",
                        "()F"),
                method(
                        "cubism.editor-model.motion-sync-post-proc.smooth-amount",
                        MotionSyncPostProcSetting.class,
                        "smoothAmount",
                        "()F"),
                method(
                        "cubism.editor-model.motion-sync-post-proc.sample-rate",
                        MotionSyncPostProcSetting.class,
                        "sampleRate",
                        "()I"),
                cls("cubism.editor-model.motion-sync-bake-setting.class", MotionSyncBakeSetting.class),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.making-curve",
                        MotionSyncBakeSetting.class,
                        "makingCurve",
                        "()Z"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.adjust-tracks-len",
                        MotionSyncBakeSetting.class,
                        "adjustTracksLen",
                        "()Z"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.audio-level-limit",
                        MotionSyncBakeSetting.class,
                        "audioLevelLimit",
                        "()F"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.mic-input",
                        MotionSyncBakeSetting.class,
                        "micInput",
                        "()Z"),
                method(
                        "cubism.editor-model.motion-sync-bake-setting.audio-level-effect-ratio",
                        MotionSyncBakeSetting.class,
                        "audioLevelEffectRatio",
                        "()F"),
                cls("cubism.editor-model.motion-sync-temp-setting-info.class", TempMotionSyncSettingInfo.class),
                method(
                        "cubism.editor-model.motion-sync-temp-setting-info.track-id",
                        TempMotionSyncSettingInfo.class,
                        "trackId",
                        desc(GuidValue.class)),
                method(
                        "cubism.editor-model.motion-sync-temp-setting-info.setting-id",
                        TempMotionSyncSettingInfo.class,
                        "settingId",
                        desc(IdValue.class)),
                method(
                        "cubism.editor-model.motion-sync-temp-setting-info.temporary",
                        TempMotionSyncSettingInfo.class,
                        "temporary",
                        "()Z"),
                cls("cubism.editor-model.motion-sync-selected-ids.class", SelectedIdsBox.class),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.source-id",
                        SelectedIdsBox.class,
                        "sourceId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.type-id",
                        SelectedIdsBox.class,
                        "typeId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.preset-id",
                        SelectedIdsBox.class,
                        "presetId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-selected-ids.audio-id",
                        SelectedIdsBox.class,
                        "audioId",
                        desc(String.class)),
                cls("cubism.editor-model.motion-sync-track-ids.class", TrackIdsBox.class),
                method(
                        "cubism.editor-model.motion-sync-track-ids.model-track-id",
                        TrackIdsBox.class,
                        "modelTrackId",
                        desc(String.class)),
                method(
                        "cubism.editor-model.motion-sync-track-ids.sound-track-id",
                        TrackIdsBox.class,
                        "soundTrackId",
                        desc(String.class)),
                cls("cubism.editor-model.warp-bezier-extension.class", WarpBezierExtension.class),
                method(
                        "cubism.editor-model.warp-bezier-extension.edit-level",
                        WarpBezierExtension.class,
                        "editLevel",
                        "()I"),
                method(
                        "cubism.editor-model.warp-bezier-extension.bezier-col",
                        WarpBezierExtension.class,
                        "bezierCol",
                        "()I"),
                method(
                        "cubism.editor-model.warp-bezier-extension.bezier-row",
                        WarpBezierExtension.class,
                        "bezierRow",
                        "()I"),
                cls("cubism.editor-model.mesh-generate-setting.class", MeshGenerateSetting.class),
                method(
                        "cubism.editor-model.mesh-generate-setting.outer-density",
                        MeshGenerateSetting.class,
                        "outerDensity",
                        "()I"),
                method(
                        "cubism.editor-model.mesh-generate-setting.inner-density",
                        MeshGenerateSetting.class,
                        "innerDensity",
                        "()I"),
                method("cubism.editor-model.mesh-generate-setting.margin", MeshGenerateSetting.class, "margin", "()I"),
                method(
                        "cubism.editor-model.mesh-generate-setting.inner-margin",
                        MeshGenerateSetting.class,
                        "innerMargin",
                        "()I"),
                method(
                        "cubism.editor-model.mesh-generate-setting.min-margin",
                        MeshGenerateSetting.class,
                        "minMargin",
                        "()I"),
                method(
                        "cubism.editor-model.mesh-generate-setting.density-scale",
                        MeshGenerateSetting.class,
                        "densityScale",
                        "()F"),
                method(
                        "cubism.editor-model.mesh-generate-setting.min-bounds-pt",
                        MeshGenerateSetting.class,
                        "minBoundsPt",
                        "()I"),
                method(
                        "cubism.editor-model.mesh-generate-setting.threshold-alpha",
                        MeshGenerateSetting.class,
                        "thresholdAlpha",
                        "()I")));

        if (includeParamController) {
            selectors.addAll(List.of(
                    cls("cubism.editor-model.param-ctrl-marker.class", AbstractParamCtrlMarker.class),
                    method(
                            "cubism.editor-model.param-ctrl-marker.guid",
                            AbstractParamCtrlMarker.class,
                            "guid",
                            desc(GuidValue.class)),
                    method(
                            "cubism.editor-model.param-ctrl-marker.name",
                            AbstractParamCtrlMarker.class,
                            "name",
                            desc(String.class)),
                    method(
                            "cubism.editor-model.param-ctrl-marker.stand-alone",
                            AbstractParamCtrlMarker.class,
                            "standAlone",
                            "()Z"),
                    method(
                            "cubism.editor-model.param-ctrl-marker.control-param-ids",
                            AbstractParamCtrlMarker.class,
                            "controlParamIds",
                            desc(List.class)),
                    method(
                            "cubism.editor-model.param-ctrl-marker.point-guids",
                            AbstractParamCtrlMarker.class,
                            "pointGuids",
                            desc(List.class)),
                    cls("cubism.editor-model.param-ctrl-point.class", AbstractParamCtrlPoint.class),
                    method(
                            "cubism.editor-model.param-ctrl-point.guid",
                            AbstractParamCtrlPoint.class,
                            "guid",
                            desc(GuidValue.class)),
                    method(
                            "cubism.editor-model.param-ctrl-point.name",
                            AbstractParamCtrlPoint.class,
                            "name",
                            desc(String.class)),
                    method(
                            "cubism.editor-model.param-ctrl-point.owner-object-id",
                            AbstractParamCtrlPoint.class,
                            "ownerObjectId",
                            desc(IdValue.class)),
                    cls("cubism.editor-model.param-ctrl-calc-order-set.class", ParamCtrlCalcOrderSet.class),
                    method(
                            "cubism.editor-model.param-ctrl-calc-order-set.list",
                            ParamCtrlCalcOrderSet.class,
                            "list",
                            desc(List.class)),
                    cls("cubism.editor-model.param-ctrl-target-assessor.class", AbstractParamCtrlAssessor.class),
                    method(
                            "cubism.editor-model.param-ctrl-target-assessor.owner-marker-guid",
                            AbstractParamCtrlAssessor.class,
                            "ownerMarkerGuid",
                            desc(GuidValue.class)),
                    method(
                            "cubism.editor-model.param-ctrl-target-assessor.target-marker-guid",
                            AbstractParamCtrlAssessor.class,
                            "targetMarkerGuid",
                            desc(GuidValue.class)),
                    method(
                            "cubism.editor-model.param-ctrl-target-assessor.target-track-guid",
                            AbstractParamCtrlAssessor.class,
                            "targetTrackGuid",
                            desc(GuidValue.class))));
        }

        return TestVerifiedResolvers.create(
                includeParamController ? "5.3.05" : "5.1.03",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                ExpandedDomainAndListUndoDecoderTest.class.getClassLoader());
    }

    private static StaticSelector cls(final String alias, final Class<?> type) {
        return StaticSelector.classSelector(alias, internal(type));
    }

    // ---- Host test doubles (all forbid Object.toString()) ----

    public abstract static class NoToStringBase {
        @Override
        public String toString() {
            throw new AssertionError("Object.toString() must never be invoked on host objects");
        }
    }

    public static final class SimpleEntry extends NoToStringBase {
        private final String name;
        private final Object target;
        private final Object undo;
        private final Object redo;

        public SimpleEntry(final String name, final Object target, final Object undo, final Object redo) {
            this.name = name;
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public String presentationName() {
            return name;
        }

        public Object target() {
            return target;
        }

        public Object undo() {
            return undo;
        }

        public Object redo() {
            return redo;
        }
    }

    public static final class ListEntry extends NoToStringBase {
        private final String name;
        private final List<?> target;
        private final List<?> undo;
        private final List<?> redo;

        public ListEntry(final String name, final List<?> target, final List<?> undo, final List<?> redo) {
            this.name = name;
            this.target = target;
            this.undo = undo;
            this.redo = redo;
        }

        public String presentationName() {
            return name;
        }

        public List<?> target() {
            return target;
        }

        public List<?> undo() {
            return undo;
        }

        public List<?> redo() {
            return redo;
        }
    }

    public static final class IdValue extends NoToStringBase {
        private final String value;

        public IdValue(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class GuidValue extends NoToStringBase {
        private final String value;

        public GuidValue(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class ControllableOwner extends NoToStringBase {
        private final IdValue id;
        private final String name;

        public ControllableOwner(final IdValue id, final String name) {
            this.id = id;
            this.name = name;
        }

        public IdValue id() {
            return id;
        }

        public String name() {
            return name;
        }
    }

    public abstract static class OwnedExtensionBase extends NoToStringBase {
        private final ControllableOwner owner;

        protected OwnedExtensionBase(final ControllableOwner owner) {
            this.owner = owner;
        }

        public ControllableOwner owner() {
            return owner;
        }
    }

    public static final class EditableMesh extends NoToStringBase {
        private final GuidValue meshGuid;
        private final int pointCount;
        private final List<?> points;
        private final List<?> edges;
        private final boolean useDelaunay;

        public EditableMesh(
                final GuidValue meshGuid,
                final int pointCount,
                final List<?> points,
                final List<?> edges,
                final boolean useDelaunay) {
            this.meshGuid = meshGuid;
            this.pointCount = pointCount;
            this.points = points;
            this.edges = edges;
            this.useDelaunay = useDelaunay;
        }

        public GuidValue meshGuid() {
            return meshGuid;
        }

        public int pointCount() {
            return pointCount;
        }

        public List<?> points() {
            return points;
        }

        public List<?> edges() {
            return edges;
        }

        public boolean useDelaunay() {
            return useDelaunay;
        }
    }

    public static final class StrokeMeshMemory extends NoToStringBase {
        private final List<?> targetMeshes;

        public StrokeMeshMemory(final List<?> targetMeshes) {
            this.targetMeshes = targetMeshes;
        }

        public List<?> targetMeshes() {
            return targetMeshes;
        }
    }

    public static final class StrokeData extends NoToStringBase {
        private final List<?> strokedPaths;
        private final Object mergedPath;
        private final Object weightInfo;

        public StrokeData(final List<?> strokedPaths, final Object mergedPath, final Object weightInfo) {
            this.strokedPaths = strokedPaths;
            this.mergedPath = mergedPath;
            this.weightInfo = weightInfo;
        }

        public List<?> strokedPaths() {
            return strokedPaths;
        }

        public Object mergedPath() {
            return mergedPath;
        }

        public Object weightInfo() {
            return weightInfo;
        }
    }

    public static final class GuidesSetting extends NoToStringBase {
        private final List<?> guidesModeling;

        public GuidesSetting(final List<?> guidesModeling) {
            this.guidesModeling = guidesModeling;
        }

        public List<?> guidesModeling() {
            return guidesModeling;
        }
    }

    public static final class ModelingGuide extends NoToStringBase {
        private final GuidValue guid;
        private float position;
        private String memo;

        public ModelingGuide(final GuidValue guid, final float position, final String memo) {
            this.guid = guid;
            this.position = position;
            this.memo = memo;
        }

        ModelingGuide deepCopy() {
            return new ModelingGuide(guid, position, memo);
        }

        void reinitFrom(final ModelingGuide other) {
            this.position = other.position;
            this.memo = other.memo;
        }

        public GuidValue guid() {
            return guid;
        }

        public float position() {
            return position;
        }

        public String memo() {
            return memo;
        }
    }

    public static final class InPlaceGuideListEntry extends NoToStringBase {
        private final String name;
        private final ArrayList<ModelingGuide> targetList;
        private final List<ModelingGuide> shallowUndo;
        private final List<ModelingGuide> deepUndo;
        private List<ModelingGuide> shallowRedo;
        private List<ModelingGuide> deepRedo;

        public InPlaceGuideListEntry(final String name, final ArrayList<ModelingGuide> targetList) {
            this.name = name;
            this.targetList = targetList;
            this.shallowUndo = new ArrayList<>(targetList);
            this.deepUndo = targetList.stream().map(ModelingGuide::deepCopy).toList();
        }

        void undo() {
            this.shallowRedo = new ArrayList<>(targetList);
            this.deepRedo = targetList.stream().map(ModelingGuide::deepCopy).toList();
            for (int i = 0; i < targetList.size(); i++) {
                targetList.get(i).reinitFrom(deepUndo.get(i));
            }
        }

        void redo() {
            for (int i = 0; i < targetList.size(); i++) {
                targetList.get(i).reinitFrom(deepRedo.get(i));
            }
        }

        public String presentationName() {
            return name;
        }

        public ArrayList<ModelingGuide> getTargetList() {
            return targetList;
        }

        public List<ModelingGuide> getTargetListEntriesForUndo() {
            return shallowUndo;
        }

        public List<ModelingGuide> getTargetListEntriesForRedo() {
            return shallowRedo;
        }

        public List<ModelingGuide> getDeepCopiedEntriesForUndo() {
            return deepUndo;
        }

        public List<ModelingGuide> getDeepCopiedEntriesForRedo() {
            return deepRedo;
        }
    }

    private static void assertGuideInPlaceSet(final NativeHistoryDecodeResult result) {
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("MODELING_GUIDE", detail.targets().get(0).type());
        assertEquals(Optional.of("guide-in-place"), detail.targets().get(0).id());
        assertEquals(1, detail.changes().size());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals("guide", change.property().orElseThrow());
        assertNotEquals(change.before(), change.after());
        assertTrue(change.before().orElseThrow().contains("120.5"));
        assertTrue(change.after().orElseThrow().contains("240.0"));
    }

    private static VerifiedMemberResolver buildInPlaceListResolver(final boolean useDeepCopySnapshots) {
        final String undoGetter = useDeepCopySnapshots ? "getDeepCopiedEntriesForUndo" : "getTargetListEntriesForUndo";
        final String redoGetter = useDeepCopySnapshots ? "getDeepCopiedEntriesForRedo" : "getTargetListEntriesForRedo";
        final List<StaticSelector> selectors = List.of(
                cls("cubism.editor-history.semantic.list.class", InPlaceGuideListEntry.class),
                method(
                        "cubism.editor-history.semantic.list.target",
                        InPlaceGuideListEntry.class,
                        "getTargetList",
                        desc(ArrayList.class)),
                method(
                        "cubism.editor-history.semantic.list.undo",
                        InPlaceGuideListEntry.class,
                        undoGetter,
                        desc(List.class)),
                method(
                        "cubism.editor-history.semantic.list.redo",
                        InPlaceGuideListEntry.class,
                        redoGetter,
                        desc(List.class)),
                method("cubism.editor-model.guid.value", GuidValue.class, "value", desc(String.class)),
                cls("cubism.editor-model.guides-setting.class", GuidesSetting.class),
                method(
                        "cubism.editor-model.guides-setting.guides-modeling",
                        GuidesSetting.class,
                        "guidesModeling",
                        desc(List.class)),
                cls("cubism.editor-model.guide-modeling.class", ModelingGuide.class),
                method("cubism.editor-model.guide-modeling.guid", ModelingGuide.class, "guid", desc(GuidValue.class)),
                method("cubism.editor-model.guide-modeling.position", ModelingGuide.class, "position", "()F"),
                method("cubism.editor-model.guide-modeling.memo", ModelingGuide.class, "memo", desc(String.class)));
        return TestVerifiedResolvers.create(
                "5.3.03",
                "adapter.editor-model.readwrite",
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                selectors,
                ExpandedDomainAndListUndoDecoderTest.class.getClassLoader());
    }

    public abstract static class AbstractParamCtrlMarker extends NoToStringBase {
        private final GuidValue guid;
        private final String name;
        private final boolean standAlone;
        private final List<?> controlParamIds;
        private final List<?> pointGuids;

        protected AbstractParamCtrlMarker(
                final GuidValue guid,
                final String name,
                final boolean standAlone,
                final List<?> controlParamIds,
                final List<?> pointGuids) {
            this.guid = guid;
            this.name = name;
            this.standAlone = standAlone;
            this.controlParamIds = controlParamIds;
            this.pointGuids = pointGuids;
        }

        public GuidValue guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public boolean standAlone() {
            return standAlone;
        }

        public List<?> controlParamIds() {
            return controlParamIds;
        }

        public List<?> pointGuids() {
            return pointGuids;
        }
    }

    public static final class ConcreteParamCtrlMarker extends AbstractParamCtrlMarker {
        public ConcreteParamCtrlMarker(
                final GuidValue guid,
                final String name,
                final boolean standAlone,
                final List<?> controlParamIds,
                final List<?> pointGuids) {
            super(guid, name, standAlone, controlParamIds, pointGuids);
        }
    }

    public static final class ParamCtrlCalcOrderSet extends NoToStringBase {
        private final List<?> list;

        public ParamCtrlCalcOrderSet(final List<?> list) {
            this.list = list;
        }

        public List<?> list() {
            return list;
        }
    }

    public abstract static class AbstractParamCtrlAssessor extends NoToStringBase {
        private final GuidValue ownerMarkerGuid;
        private final GuidValue targetMarkerGuid;
        private final GuidValue targetTrackGuid;

        protected AbstractParamCtrlAssessor(
                final GuidValue ownerMarkerGuid, final GuidValue targetMarkerGuid, final GuidValue targetTrackGuid) {
            this.ownerMarkerGuid = ownerMarkerGuid;
            this.targetMarkerGuid = targetMarkerGuid;
            this.targetTrackGuid = targetTrackGuid;
        }

        public GuidValue ownerMarkerGuid() {
            return ownerMarkerGuid;
        }

        public GuidValue targetMarkerGuid() {
            return targetMarkerGuid;
        }

        public GuidValue targetTrackGuid() {
            return targetTrackGuid;
        }
    }

    public static final class ConcreteParamCtrlAssessor extends AbstractParamCtrlAssessor {
        public ConcreteParamCtrlAssessor(
                final GuidValue ownerMarkerGuid, final GuidValue targetMarkerGuid, final GuidValue targetTrackGuid) {
            super(ownerMarkerGuid, targetMarkerGuid, targetTrackGuid);
        }
    }

    public static final class ExtendedInterpolationExt extends OwnedExtensionBase {
        private final boolean enabled;
        private final List<?> forms;
        private final List<?> morphForms;

        public ExtendedInterpolationExt(
                final ControllableOwner owner, final boolean enabled, final List<?> forms, final List<?> morphForms) {
            super(owner);
            this.enabled = enabled;
            this.forms = forms;
            this.morphForms = morphForms;
        }

        public boolean enabled() {
            return enabled;
        }

        public List<?> forms() {
            return forms;
        }

        public List<?> morphForms() {
            return morphForms;
        }
    }

    public static final class ImageCanvas extends NoToStringBase {
        private final int width;
        private final int height;

        public ImageCanvas(final int width, final int height) {
            this.width = width;
            this.height = height;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }
    }

    public static final class MorphConstraintSet extends NoToStringBase {
        private final ControllableOwner owner;
        private final List<?> entries;

        public MorphConstraintSet(final ControllableOwner owner, final List<?> entries) {
            this.owner = owner;
            this.entries = entries;
        }

        public ControllableOwner owner() {
            return owner;
        }

        public List<?> entries() {
            return entries;
        }
    }

    public static final class ArtPathBindingExt extends OwnedExtensionBase {
        private final List<?> bindings;

        public ArtPathBindingExt(final ControllableOwner owner, final List<?> bindings) {
            super(owner);
            this.bindings = bindings;
        }

        public List<?> bindings() {
            return bindings;
        }
    }

    public static final class ModelViewerSetting extends NoToStringBase {
        private final List<?> trackCursorSettings;

        public ModelViewerSetting(final List<?> trackCursorSettings) {
            this.trackCursorSettings = trackCursorSettings;
        }

        public List<?> trackCursorSettings() {
            return trackCursorSettings;
        }
    }

    public static final class MotionSyncPresetManager extends NoToStringBase {
        private final List<?> existedPresetNames;
        private final boolean hasCustomizedPresets;

        public MotionSyncPresetManager(final List<?> existedPresetNames, final boolean hasCustomizedPresets) {
            this.existedPresetNames = existedPresetNames;
            this.hasCustomizedPresets = hasCustomizedPresets;
        }

        public List<?> existedPresetNames() {
            return existedPresetNames;
        }

        public boolean hasCustomizedPresets() {
            return hasCustomizedPresets;
        }
    }

    public static final class MotionSyncPostProcSetting extends NoToStringBase {
        private final float blendPercentage;
        private final float smoothAmount;
        private final int sampleRate;

        public MotionSyncPostProcSetting(final float blendPercentage, final float smoothAmount, final int sampleRate) {
            this.blendPercentage = blendPercentage;
            this.smoothAmount = smoothAmount;
            this.sampleRate = sampleRate;
        }

        public float blendPercentage() {
            return blendPercentage;
        }

        public float smoothAmount() {
            return smoothAmount;
        }

        public int sampleRate() {
            return sampleRate;
        }
    }

    public static final class MotionSyncBakeSetting extends NoToStringBase {
        private final boolean makingCurve;
        private final boolean adjustTracksLen;
        private final float audioLevelLimit;
        private final boolean micInput;
        private final float audioLevelEffectRatio;

        public MotionSyncBakeSetting(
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

        public boolean makingCurve() {
            return makingCurve;
        }

        public boolean adjustTracksLen() {
            return adjustTracksLen;
        }

        public float audioLevelLimit() {
            return audioLevelLimit;
        }

        public boolean micInput() {
            return micInput;
        }

        public float audioLevelEffectRatio() {
            return audioLevelEffectRatio;
        }
    }

    public static final class TempMotionSyncSettingInfo extends NoToStringBase {
        private final GuidValue trackId;
        private final IdValue settingId;
        private final boolean temporary;

        public TempMotionSyncSettingInfo(final GuidValue trackId, final IdValue settingId, final boolean temporary) {
            this.trackId = trackId;
            this.settingId = settingId;
            this.temporary = temporary;
        }

        public GuidValue trackId() {
            return trackId;
        }

        public IdValue settingId() {
            return settingId;
        }

        public boolean temporary() {
            return temporary;
        }
    }

    public abstract static class AbstractParamCtrlPoint extends NoToStringBase {
        private final GuidValue guid;
        private final String name;
        private final IdValue ownerObjectId;

        protected AbstractParamCtrlPoint(final GuidValue guid, final String name, final IdValue ownerObjectId) {
            this.guid = guid;
            this.name = name;
            this.ownerObjectId = ownerObjectId;
        }

        public GuidValue guid() {
            return guid;
        }

        public String name() {
            return name;
        }

        public IdValue ownerObjectId() {
            return ownerObjectId;
        }
    }

    public static final class SelectedIdsBox extends NoToStringBase {
        private final String sourceId;
        private final String typeId;
        private final String presetId;
        private final String audioId;

        public SelectedIdsBox(final String sourceId, final String typeId, final String presetId, final String audioId) {
            this.sourceId = sourceId;
            this.typeId = typeId;
            this.presetId = presetId;
            this.audioId = audioId;
        }

        public String sourceId() {
            return sourceId;
        }

        public String typeId() {
            return typeId;
        }

        public String presetId() {
            return presetId;
        }

        public String audioId() {
            return audioId;
        }
    }

    public static final class TrackIdsBox extends NoToStringBase {
        private final String modelTrackId;
        private final String soundTrackId;

        public TrackIdsBox(final String modelTrackId, final String soundTrackId) {
            this.modelTrackId = modelTrackId;
            this.soundTrackId = soundTrackId;
        }

        public String modelTrackId() {
            return modelTrackId;
        }

        public String soundTrackId() {
            return soundTrackId;
        }
    }

    public static final class WarpBezierExtension extends OwnedExtensionBase {
        private final int editLevel;
        private final int bezierCol;
        private final int bezierRow;

        public WarpBezierExtension(
                final ControllableOwner owner, final int editLevel, final int bezierCol, final int bezierRow) {
            super(owner);
            this.editLevel = editLevel;
            this.bezierCol = bezierCol;
            this.bezierRow = bezierRow;
        }

        public int editLevel() {
            return editLevel;
        }

        public int bezierCol() {
            return bezierCol;
        }

        public int bezierRow() {
            return bezierRow;
        }
    }

    public static final class MeshGenerateSetting extends NoToStringBase {
        private final int outerDensity;
        private final int innerDensity;
        private final int margin;
        private final int innerMargin;
        private final int minMargin;
        private final float densityScale;
        private final int minBoundsPt;
        private final int thresholdAlpha;

        public MeshGenerateSetting(
                final int outerDensity,
                final int innerDensity,
                final int margin,
                final int innerMargin,
                final int minMargin,
                final float densityScale,
                final int minBoundsPt,
                final int thresholdAlpha) {
            this.outerDensity = outerDensity;
            this.innerDensity = innerDensity;
            this.margin = margin;
            this.innerMargin = innerMargin;
            this.minMargin = minMargin;
            this.densityScale = densityScale;
            this.minBoundsPt = minBoundsPt;
            this.thresholdAlpha = thresholdAlpha;
        }

        public int outerDensity() {
            return outerDensity;
        }

        public int innerDensity() {
            return innerDensity;
        }

        public int margin() {
            return margin;
        }

        public int innerMargin() {
            return innerMargin;
        }

        public int minMargin() {
            return minMargin;
        }

        public float densityScale() {
            return densityScale;
        }

        public int minBoundsPt() {
            return minBoundsPt;
        }

        public int thresholdAlpha() {
            return thresholdAlpha;
        }
    }
}
