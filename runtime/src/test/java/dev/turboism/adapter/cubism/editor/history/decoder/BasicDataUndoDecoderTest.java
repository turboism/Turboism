package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataPropertyComparators;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Verifies the modular {@link BasicDataUndoDecoder} registry across all 17 concrete
 * {@code SimpleUndo} payload classes, 5.3.00+ alias authorization gating, live post-state
 * comparison for tip entries, and target-only {@code PARTIAL} fallback for non-tip entries.
 */
class BasicDataUndoDecoderTest {

    @Test
    void decodesArtPathBasicDataWithAllSubTypeProperties() {
        final ArtPathSourceDouble target = new ArtPathSourceDouble(
                new HostId("ArtPath1"),
                "Outline",
                false,
                true,
                true,
                new HostGuid("brush-2"),
                12,
                TestEnum.CENTER,
                TestEnum.SNS,
                true);
        final ArtPathBasicDataDouble undo = new ArtPathBasicDataDouble(
                target,
                "OldOutline",
                true,
                false,
                false,
                new HostGuid("brush-1"),
                6,
                TestEnum.LEFT_CCW,
                TestEnum.LCNS,
                false);
        final SimpleEntryDouble entry = new SimpleEntryDouble(target, undo, null);

        final NativeHistoryDecodeResult result = decode(fullResolver(true), entry, "Edit ArtPath", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ART_PATH", detail.targets().get(0).type());
        assertEquals(Optional.of("ArtPath1"), detail.targets().get(0).id());

        final Map<String, HistoryChange> byProp = changesByProperty(detail.changes());
        assertChange(byProp, "name", "OldOutline", "Outline");
        assertChange(byProp, "locked", HistoryVocabulary.encodeBoolean(true), HistoryVocabulary.encodeBoolean(false));
        assertChange(byProp, "visible", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(
                byProp,
                "invertClippingMask",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertChange(byProp, "brushGuid", "brush-1", "brush-2");
        assertChange(byProp, "divNum", "6", "12");
        assertChange(
                byProp,
                "lineAlignment",
                HistoryVocabulary.encodeValueToken("ENUM_LINE_ALIGN_LEFT_CCW"),
                HistoryVocabulary.encodeValueToken("ENUM_LINE_ALIGN_CENTER"));
        assertChange(
                byProp,
                "lineAlgorithm",
                HistoryVocabulary.encodeValueToken("ENUM_LINE_ALGO_LCNS"),
                HistoryVocabulary.encodeValueToken("ENUM_LINE_ALGO_SNS"));
        assertChange(byProp, "closed", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
    }

    @Test
    void decodesArtPathBrushUndoPayload() {
        final ArtPathBrushDouble target =
                new ArtPathBrushDouble(new HostGuid("brush-guid-1"), "InkBrush", TestEnum.UV_MANAGED, 1.5f);
        final ArtPathBrushUndoDouble undo = new ArtPathBrushUndoDouble(target, "Pencil", TestEnum.SIMPLE, 0.75f);
        final SimpleEntryDouble entry = new SimpleEntryDouble(target, undo, null);

        final NativeHistoryDecodeResult result = decode(fullResolver(true), entry, "Edit ArtPath Brush", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ART_PATH_BRUSH", detail.targets().get(0).type());
        assertEquals(Optional.of("brush-guid-1"), detail.targets().get(0).id());

        final Map<String, HistoryChange> byProp = changesByProperty(detail.changes());
        assertChange(byProp, "name", "Pencil", "InkBrush");
        assertChange(
                byProp,
                "drawingCurveType",
                HistoryVocabulary.encodeValueToken("ENUM_DRAWING_CURVE_SIMPLE"),
                HistoryVocabulary.encodeValueToken("ENUM_DRAWING_CURVE_UV_MANAGED"));
        assertChange(byProp, "widthCoefficient", "0.75", "1.5");
    }

    @Test
    void decodesAliasBasicDataWhen5300SelectorsAreAuthorizedAndRefusesWhenAbsent() {
        final AliasSourceDouble target = new AliasSourceDouble(
                new HostId("Alias1"),
                "AliasA",
                false,
                true,
                new HostGuid("ref-guid-2"),
                true,
                true,
                TestEnum.MULTIPLY,
                TestEnum.OVER);
        final AliasBasicDataDouble undo = new AliasBasicDataDouble(
                target,
                "AliasOld",
                false,
                true,
                new HostGuid("ref-guid-1"),
                false,
                false,
                TestEnum.NORMAL,
                TestEnum.ATOP);
        final SimpleEntryDouble entry = new SimpleEntryDouble(target, undo, null);

        // Authorized (Cubism 5.3.00+)
        final NativeHistoryDecodeResult authorized = decode(fullResolver(true), entry, "Edit Alias", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, authorized.outcome());
        final var detail = authorized.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("ALIAS", detail.targets().get(0).type());
        assertEquals(Optional.of("Alias1"), detail.targets().get(0).id());
        final Map<String, HistoryChange> byProp = changesByProperty(detail.changes());
        assertChange(byProp, "name", "AliasOld", "AliasA");
        assertChange(byProp, "referenceObjectGuid", "ref-guid-1", "ref-guid-2");
        assertChange(
                byProp, "useOffscreen", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(
                byProp,
                "invertClippingMask",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertChange(
                byProp,
                "colorComposition",
                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_NORMAL"),
                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_MULTIPLY"));
        assertChange(
                byProp,
                "alphaComposition",
                HistoryVocabulary.encodeValueToken("ENUM_ALPHA_COMP_ATOP"),
                HistoryVocabulary.encodeValueToken("ENUM_ALPHA_COMP_OVER"));

        // Unauthorized (Cubism 5.0.00 - 5.2.03)
        final NativeHistoryDecodeResult unauthorized = decode(fullResolver(false), entry, "Edit Alias", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unauthorized.outcome());
        assertTrue(unauthorized.detail().isEmpty());
    }

    @Test
    void decodesAllFourBaseBasicDataPayloadClasses() {
        final VerifiedMemberResolver resolver = fullResolver(true);

        // 1. ACParameterControllableSource$BasicData_forUndo
        final PartSourceDouble controllable = new PartSourceDouble(new HostId("Obj1"), "After", true, false);
        final BaseBasicDataDouble controllableUndo = new BaseBasicDataDouble(controllable, "Before", false, true);
        final var r1 = decode(resolver, new SimpleEntryDouble(controllable, controllableUndo, null), "Edit Base", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, r1.outcome());
        assertChange(changesByProperty(r1.detail().orElseThrow().changes()), "name", "Before", "After");

        // 2. ACAffecterSource$AffecterBasicData_forUndo
        final AffecterBasicDataDouble affecterUndo =
                new AffecterBasicDataDouble(controllable, "BeforeAff", false, true);
        final var r2 = decode(resolver, new SimpleEntryDouble(controllable, affecterUndo, null), "Edit Affecter", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, r2.outcome());
        assertChange(changesByProperty(r2.detail().orElseThrow().changes()), "name", "BeforeAff", "After");

        // 3. ACDeformerSource$DeformerBasicData_forUndo
        final WarpSourceDouble warp = new WarpSourceDouble(new HostId("Warp1"), "WarpAfter", false, true, 3, 4);
        final DeformerBasicDataDouble deformerUndo = new DeformerBasicDataDouble(warp, "WarpBefore", false, true);
        final var r3 = decode(resolver, new SimpleEntryDouble(warp, deformerUndo, null), "Edit Deformer", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, r3.outcome());
        assertEquals("WARP_DEFORMER", r3.detail().orElseThrow().targets().get(0).type());
        assertChange(changesByProperty(r3.detail().orElseThrow().changes()), "name", "WarpBefore", "WarpAfter");

        // 4. ACDrawableHandler$DrawableBasicData_forUndo (including invertClippingMask)
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("Mesh1"), "Face", false, true, true, true);
        final DrawableBasicDataDouble drawableUndo = new DrawableBasicDataDouble(mesh, "Face", false, true, false);
        final var r4 = decode(resolver, new SimpleEntryDouble(mesh, drawableUndo, null), "Edit Drawable", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, r4.outcome());
        assertEquals("ART_MESH", r4.detail().orElseThrow().targets().get(0).type());
        assertChange(
                changesByProperty(r4.detail().orElseThrow().changes()),
                "invertClippingMask",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
    }

    @Test
    void decodesOriginalSixModelingPayloadsIncludingArtMeshInvertClippingMask() {
        final VerifiedMemberResolver resolver = fullResolver(true);

        // ArtMeshBasicData
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new HostId("Mesh1"), "Face", false, true, false, true);
        final ArtMeshBasicDataDouble meshUndo = new ArtMeshBasicDataDouble(mesh, "Face", false, true, true, false);
        final var rMesh = decode(resolver, new SimpleEntryDouble(mesh, meshUndo, null), "Edit ArtMesh", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rMesh.outcome());
        final var meshProps = changesByProperty(rMesh.detail().orElseThrow().changes());
        assertChange(
                meshProps, "culling", HistoryVocabulary.encodeBoolean(true), HistoryVocabulary.encodeBoolean(false));
        assertChange(
                meshProps,
                "invertClippingMask",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));

        // WarpDeformerBasicData
        final WarpSourceDouble warp = new WarpSourceDouble(new HostId("Warp1"), "Head", false, true, 5, 6);
        final WarpBasicDataDouble warpUndo = new WarpBasicDataDouble(warp, "Head", false, true, 2, 3);
        final var rWarp = decode(resolver, new SimpleEntryDouble(warp, warpUndo, null), "Edit Warp", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rWarp.outcome());
        final var warpProps = changesByProperty(rWarp.detail().orElseThrow().changes());
        assertChange(warpProps, "row", "2", "5");
        assertChange(warpProps, "col", "3", "6");

        // RotationDeformerBasicData
        final RotationSourceDouble rot = new RotationSourceDouble(new HostId("Rot1"), "Neck", false, true);
        final RotationBasicDataDouble rotUndo = new RotationBasicDataDouble(rot, "OldNeck", false, true);
        final var rRot = decode(resolver, new SimpleEntryDouble(rot, rotUndo, null), "Edit Rotation", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rRot.outcome());
        assertEquals(
                "ROTATION_DEFORMER",
                rRot.detail().orElseThrow().targets().get(0).type());

        // PartBasicData
        final PartSourceDouble part = new PartSourceDouble(new HostId("Part1"), "Hair", false, true);
        final PartBasicDataDouble partUndo = new PartBasicDataDouble(part, "OldHair", false, true);
        final var rPart = decode(resolver, new SimpleEntryDouble(part, partUndo, null), "Edit Part", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rPart.outcome());
        assertEquals("PART", rPart.detail().orElseThrow().targets().get(0).type());

        // GlueBasicData
        final GlueSourceDouble glue = new GlueSourceDouble(new HostId("Glue1"), "Seam", false, true);
        final GlueBasicDataDouble glueUndo = new GlueBasicDataDouble(glue, "OldSeam", false, true);
        final var rGlue = decode(resolver, new SimpleEntryDouble(glue, glueUndo, null), "Edit Glue", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rGlue.outcome());
        assertEquals("GLUE", rGlue.detail().orElseThrow().targets().get(0).type());

        // ArtMeshTopology
        final ArtMeshTopologyDouble topoBefore =
                new ArtMeshTopologyDouble(mesh, new float[] {0f, 1f, 2f, 3f}, new int[] {0, 1, 2});
        final ArtMeshTopologyDouble topoAfter =
                new ArtMeshTopologyDouble(mesh, new float[] {0f, 1f, 2f, 3f, 4f, 5f}, new int[] {0, 1, 2, 1, 2, 3});
        final var rTopo = decode(resolver, new SimpleEntryDouble(mesh, topoBefore, topoAfter), "Edit Mesh", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rTopo.outcome());
        assertChange(
                changesByProperty(rTopo.detail().orElseThrow().changes()),
                "meshTopology",
                HistoryVocabulary.encodeValueToken("MESH_TOPOLOGY", "2", "1"),
                HistoryVocabulary.encodeValueToken("MESH_TOPOLOGY", "3", "2"));
    }

    @Test
    void decodesSceneBasicDataAndSceneSelectionInfoPayloads() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final TimelineInfoDouble timeline = new TimelineInfoDouble(
                10, 40, 1, 3, 0, 120, new TrackSourceDouble(new HostGuid("track-2"), "TrackB"), true, 25, 20);
        final SceneSourceDouble scene = new SceneSourceDouble(
                new HostGuid("scene-1"),
                "IntroScene",
                "main",
                TestEnum.FOR_UNITY_SDK,
                true,
                true,
                true,
                false,
                TestEnum.BEZIER,
                TestEnum.LINEAR,
                timeline);

        // SceneSourceBasicData_forUndo
        final SceneBasicDataDouble sceneUndo = new SceneBasicDataDouble(
                scene,
                "OldScene",
                "draft",
                TestEnum.FOR_SDK,
                false,
                false,
                false,
                true,
                TestEnum.LINEAR,
                TestEnum.STEP);
        final var rBasic = decode(resolver, new SimpleEntryDouble(scene, sceneUndo, null), "Edit Scene", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rBasic.outcome());
        final var basicDetail = rBasic.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, basicDetail.detailLevel());
        assertEquals("SCENE", basicDetail.targets().get(0).type());
        assertEquals(Optional.of("scene-1"), basicDetail.targets().get(0).id());
        final var basicProps = changesByProperty(basicDetail.changes());
        assertChange(basicProps, "name", "OldScene", "IntroScene");
        assertChange(basicProps, "tag", "draft", "main");
        assertChange(
                basicProps,
                "targetVersion",
                HistoryVocabulary.encodeValueToken("ENUM_ANIM_TARGET_VER_FOR_SDK"),
                HistoryVocabulary.encodeValueToken("ENUM_ANIM_TARGET_VER_FOR_UNITY_SDK"));
        assertChange(
                basicProps, "fixAspect", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(
                basicProps,
                "exportMotionFile",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertChange(
                basicProps,
                "lockMarker",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertChange(
                basicProps,
                "lockOnionSkinMarker",
                HistoryVocabulary.encodeBoolean(true),
                HistoryVocabulary.encodeBoolean(false));
        assertChange(
                basicProps,
                "defaultParameterCurveType",
                HistoryVocabulary.encodeValueToken("ENUM_CURVE_TYPE_LINEAR"),
                HistoryVocabulary.encodeValueToken("ENUM_CURVE_TYPE_BEZIER"));
        assertChange(
                basicProps,
                "defaultPartCurveType",
                HistoryVocabulary.encodeValueToken("ENUM_CURVE_TYPE_STEP"),
                HistoryVocabulary.encodeValueToken("ENUM_CURVE_TYPE_LINEAR"));

        // SceneSourceSelectionInfo_forUndo
        final SceneSelectionInfoDouble selUndo = new SceneSelectionInfoDouble(
                scene, 5, 30, 0, 2, 0, 100, new TrackSourceDouble(new HostGuid("track-1"), "TrackA"), false, 15, 10);
        final var rSel = decode(resolver, new SimpleEntryDouble(scene, selUndo, null), "Select Timeline", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rSel.outcome());
        final var selProps = changesByProperty(rSel.detail().orElseThrow().changes());
        assertChange(selProps, "selectStartFrame", "5", "10");
        assertChange(selProps, "selectEndFrame", "30", "40");
        assertChange(selProps, "selectStartRow", "0", "1");
        assertChange(selProps, "selectEndRow", "2", "3");
        assertChange(selProps, "absoluteRangeEnd", "100", "120");
        assertChange(selProps, "selectedTrack", "track-1", "track-2");
        assertChange(selProps, "dragOn", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(selProps, "currentFramePos", "15", "25");
        assertChange(selProps, "previousFramePos", "10", "20");
    }

    @Test
    void decodesTrackBasicDataAndTrackFormAnimationPayloads() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final TrackSourceDouble track =
                new TrackSourceDouble(new HostGuid("track-9"), "ModelTrack", true, false, true, false, 10, 120, 5);

        // TrackBasicData_forundo
        final TrackBasicDataDouble trackUndo =
                new TrackBasicDataDouble(track, "OldTrack", false, true, false, true, 0, 60, 0);
        final var rTrack = decode(resolver, new SimpleEntryDouble(track, trackUndo, null), "Edit Track", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rTrack.outcome());
        final var trackDetail = rTrack.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, trackDetail.detailLevel());
        assertEquals("TRACK", trackDetail.targets().get(0).type());
        assertEquals(Optional.of("track-9"), trackDetail.targets().get(0).id());
        final var trackProps = changesByProperty(trackDetail.changes());
        assertChange(trackProps, "name", "OldTrack", "ModelTrack");
        assertChange(
                trackProps, "visible", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(
                trackProps, "editable", HistoryVocabulary.encodeBoolean(true), HistoryVocabulary.encodeBoolean(false));
        assertChange(trackProps, "mute", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(
                trackProps, "guide", HistoryVocabulary.encodeBoolean(true), HistoryVocabulary.encodeBoolean(false));
        assertChange(trackProps, "start", "0", "10");
        assertChange(trackProps, "duration", "60", "120");
        assertChange(trackProps, "internalOffset", "0", "5");

        // TrackFormAnimationData_forundo (with explicit redoData)
        final FormAnimationSetDouble setBefore =
                new FormAnimationSetDouble(new java.util.HashMap<>(Map.of("k1", List.of("a", "b"))));
        final TrackFormAnimationDouble faBefore = new TrackFormAnimationDouble(track, setBefore);
        final TrackFormAnimationDouble faAfter = new TrackFormAnimationDouble(track, null);
        final var rFa = decode(resolver, new SimpleEntryDouble(track, faBefore, faAfter), "Edit Form Animation", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rFa.outcome());
        final var faProps = changesByProperty(rFa.detail().orElseThrow().changes());
        assertChange(
                faProps,
                "formAnimation",
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "1", "2", "0", "0"),
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "0", "0"));
    }

    @Test
    void decodesFormAnimationWithHostKeyFormsDualScopesAndSameTargetCountEdits() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final TrackSourceDouble track =
                new TrackSourceDouble(new HostGuid("track-10"), "ModelTrack", true, false, false, false, 0, 120, 0);

        // 1. Real-host KeyFormsForObject (not a Map or Collection) in both Global and Local scopes,
        // with same target count (1) before and after, changing only keyframe count (1 -> 2).
        final var beforeGlobal =
                new java.util.HashMap<Object, Object>(Map.of("obj-g", new KeyFormsForObjectDouble(List.of("kf0"))));
        final var afterGlobal = new java.util.HashMap<Object, Object>(
                Map.of("obj-g", new KeyFormsForObjectDouble(List.of("kf0", "kf10"))));
        final var sharedLocal =
                new java.util.HashMap<Object, Object>(Map.of("obj-l", new KeyFormsForObjectDouble(List.of("lkf0"))));

        final TrackFormAnimationDouble faBefore =
                new TrackFormAnimationDouble(track, new FormAnimationSetDouble(beforeGlobal, sharedLocal));
        final TrackFormAnimationDouble faAfter =
                new TrackFormAnimationDouble(track, new FormAnimationSetDouble(afterGlobal, sharedLocal));
        final var rSameTargets =
                decode(resolver, new SimpleEntryDouble(track, faBefore, faAfter), "Add Form Keyframe", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rSameTargets.outcome());
        final var sameTargetsDetail = rSameTargets.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, sameTargetsDetail.detailLevel());
        final var sameTargetsProps = changesByProperty(sameTargetsDetail.changes());
        assertChange(
                sameTargetsProps,
                "formAnimation",
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "1", "1", "1", "1"),
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "1", "2", "1", "1"));

        // 2. Local-only edit (Global empty in both before and after)
        final var emptyGlobal = new java.util.HashMap<Object, Object>();
        final var localBefore = new java.util.HashMap<Object, Object>();
        final var localAfter = new java.util.HashMap<Object, Object>(
                Map.of("obj-l", new KeyFormsForObjectDouble(List.of("lkf5", "lkf15"))));
        final var rLocalOnly = decode(
                resolver,
                new SimpleEntryDouble(
                        track,
                        new TrackFormAnimationDouble(track, new FormAnimationSetDouble(emptyGlobal, localBefore)),
                        new TrackFormAnimationDouble(track, new FormAnimationSetDouble(emptyGlobal, localAfter))),
                "Edit Local Form Animation",
                false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rLocalOnly.outcome());
        final var localOnlyDetail = rLocalOnly.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, localOnlyDetail.detailLevel());
        final var localOnlyProps = changesByProperty(localOnlyDetail.changes());
        assertChange(
                localOnlyProps,
                "formAnimation",
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "0", "0"),
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "1", "2"));
    }

    @Test
    void decodesDeformerAndAffecterIdSingleFieldMutationsAndNoChange() {
        final VerifiedMemberResolver resolver = fullResolver(true);

        // DeformerBasicData_forUndo: id-only mutation
        final WarpSourceDouble warp = new WarpSourceDouble(new HostId("WarpNew"), "Head", false, true, 3, 4);
        final DeformerBasicDataDouble deformerIdUndo =
                new DeformerBasicDataDouble(warp, new HostId("WarpOld"), "Head", false, true);
        final var rDefId =
                decode(resolver, new SimpleEntryDouble(warp, deformerIdUndo, null), "Rename Deformer ID", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rDefId.outcome());
        final var defProps = changesByProperty(rDefId.detail().orElseThrow().changes());
        assertEquals(1, defProps.size());
        assertChange(defProps, "id", "WarpOld", "WarpNew");

        // WarpDeformerBasicData_forUndo: inherited id-only mutation + unchanged noChange
        final WarpBasicDataDouble warpIdUndo =
                new WarpBasicDataDouble(warp, new HostId("WarpOld"), "Head", false, true, 3, 4);
        final var rWarpId = decode(resolver, new SimpleEntryDouble(warp, warpIdUndo, null), "Rename Warp ID", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rWarpId.outcome());
        assertChange(changesByProperty(rWarpId.detail().orElseThrow().changes()), "id", "WarpOld", "WarpNew");

        final WarpBasicDataDouble warpSame =
                new WarpBasicDataDouble(warp, new HostId("WarpNew"), "Head", false, true, 3, 4);
        final var rWarpSame = decode(resolver, new SimpleEntryDouble(warp, warpSame, null), "NoOp Warp", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, rWarpSame.outcome());

        // RotationDeformerBasicData_forUndo: inherited id-only mutation
        final RotationSourceDouble rot = new RotationSourceDouble(new HostId("RotNew"), "Neck", false, true);
        final RotationBasicDataDouble rotIdUndo =
                new RotationBasicDataDouble(rot, new HostId("RotOld"), "Neck", false, true);
        final var rRotId = decode(resolver, new SimpleEntryDouble(rot, rotIdUndo, null), "Rename Rotation ID", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rRotId.outcome());
        assertChange(changesByProperty(rRotId.detail().orElseThrow().changes()), "id", "RotOld", "RotNew");

        // AffecterBasicData_forUndo and GlueSourceData_forUndo: id-only mutation + unchanged noChange
        final GlueSourceDouble glue = new GlueSourceDouble(new HostId("GlueNew"), "Seam", false, true);
        final AffecterBasicDataDouble affecterIdUndo =
                new AffecterBasicDataDouble(glue, new HostId("GlueOld"), "Seam", false, true);
        final var rAffId =
                decode(resolver, new SimpleEntryDouble(glue, affecterIdUndo, null), "Rename Affecter ID", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rAffId.outcome());
        assertChange(changesByProperty(rAffId.detail().orElseThrow().changes()), "id", "GlueOld", "GlueNew");

        final GlueBasicDataDouble glueIdUndo =
                new GlueBasicDataDouble(glue, new HostId("GlueOld"), "Seam", false, true);
        final var rGlueId = decode(resolver, new SimpleEntryDouble(glue, glueIdUndo, null), "Rename Glue ID", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rGlueId.outcome());
        assertChange(changesByProperty(rGlueId.detail().orElseThrow().changes()), "id", "GlueOld", "GlueNew");

        final GlueBasicDataDouble glueSame = new GlueBasicDataDouble(glue, new HostId("GlueNew"), "Seam", false, true);
        final var rGlueSame = decode(resolver, new SimpleEntryDouble(glue, glueSame, null), "NoOp Glue", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, rGlueSame.outcome());
    }

    @Test
    void decodesArtMeshTopologyUvsAndCullingSingleFieldMutationsAndNoChange() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final ArtMeshSourceDouble mesh =
                new ArtMeshSourceDouble(new HostId("Mesh1"), "Face", false, true, false, false);
        final float[] positions = new float[] {0f, 1f, 2f, 3f};
        final int[] indices = new int[] {0, 1, 2};

        // Single-field uvs mutation
        final ArtMeshTopologyDouble uvsBefore =
                new ArtMeshTopologyDouble(mesh, positions, indices, new float[] {0f, 0f, 1f, 0f}, false);
        final ArtMeshTopologyDouble uvsAfter =
                new ArtMeshTopologyDouble(mesh, positions, indices, new float[] {0f, 0f, 0.5f, 1f}, false);
        final var rUvs = decode(resolver, new SimpleEntryDouble(mesh, uvsBefore, uvsAfter), "Edit Mesh UVs", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rUvs.outcome());
        final var uvProps = changesByProperty(rUvs.detail().orElseThrow().changes());
        assertEquals(1, uvProps.size());
        assertTrue(uvProps.get("uvs").before().orElseThrow().startsWith("@hv:ARRAY_SUMMARY(4,"));
        assertTrue(uvProps.get("uvs").after().orElseThrow().startsWith("@hv:ARRAY_SUMMARY(4,"));
        assertFalse(uvProps.get("uvs").before().equals(uvProps.get("uvs").after()));
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.REPLACE_DRAWABLE_GEOMETRY, Optional.of("Mesh1")),
                NativeHistoryOperations.resolve(rUvs.detail().orElseThrow()));

        // Same-leaf compound mutation: meshTopology + uvs + culling -> REPLACE_DRAWABLE_GEOMETRY
        final ArtMeshTopologyDouble compoundBefore =
                new ArtMeshTopologyDouble(mesh, positions, indices, new float[] {0f, 0f, 1f, 0f}, false);
        final ArtMeshTopologyDouble compoundAfter = new ArtMeshTopologyDouble(
                mesh,
                new float[] {0f, 1f, 2f, 3f, 4f, 5f},
                new int[] {0, 1, 2, 1, 2, 3},
                new float[] {0f, 0f, 0.5f, 1f, 1f, 1f},
                true);
        final var rCompound = decode(
                resolver,
                new SimpleEntryDouble(mesh, compoundBefore, compoundAfter),
                "Edit Mesh Topology UVs and Culling",
                false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rCompound.outcome());
        final var compoundProps =
                changesByProperty(rCompound.detail().orElseThrow().changes());
        assertEquals(Set.of("meshTopology", "uvs", "culling"), compoundProps.keySet());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.REPLACE_DRAWABLE_GEOMETRY, Optional.of("Mesh1")),
                NativeHistoryOperations.resolve(rCompound.detail().orElseThrow()));

        // Single-field culling mutation
        final ArtMeshTopologyDouble cullBefore =
                new ArtMeshTopologyDouble(mesh, positions, indices, new float[] {0f, 0f, 1f, 0f}, false);
        final ArtMeshTopologyDouble cullAfter =
                new ArtMeshTopologyDouble(mesh, positions, indices, new float[] {0f, 0f, 1f, 0f}, true);
        final var rCull =
                decode(resolver, new SimpleEntryDouble(mesh, cullBefore, cullAfter), "Toggle Mesh Culling", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rCull.outcome());
        final var cullProps = changesByProperty(rCull.detail().orElseThrow().changes());
        assertEquals(1, cullProps.size());
        assertChange(
                cullProps, "culling", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));

        // Unchanged topology -> NO_CHANGE
        final var rSame = decode(resolver, new SimpleEntryDouble(mesh, cullBefore, cullBefore), "NoOp Topology", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, rSame.outcome());
    }

    @Test
    void decodesTrackFormAnimationFormEditEffectSingleFieldMutationAndNoChange() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final TrackSourceDouble track =
                new TrackSourceDouble(new HostGuid("track-11"), "ModelTrack", true, false, false, false, 0, 120, 0);
        final FormAnimationSetDouble sameAnim = new FormAnimationSetDouble(new java.util.HashMap<>());

        final TrackFormAnimationDouble effectBefore =
                new TrackFormAnimationDouble(track, sameAnim, new FormEditEffectDouble(true, false, false));
        final TrackFormAnimationDouble effectAfter =
                new TrackFormAnimationDouble(track, sameAnim, new FormEditEffectDouble(true, true, true));
        final var rEffect = decode(
                resolver, new SimpleEntryDouble(track, effectBefore, effectAfter), "Toggle Form Edit Effect", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rEffect.outcome());
        final var effectProps = changesByProperty(rEffect.detail().orElseThrow().changes());
        assertEquals(1, effectProps.size());
        assertChange(
                effectProps,
                "formEditEffect",
                HistoryVocabulary.encodeValueToken(
                        "FORM_EDIT_EFFECT_SUMMARY",
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(false),
                        HistoryVocabulary.encodeBoolean(false)),
                HistoryVocabulary.encodeValueToken(
                        "FORM_EDIT_EFFECT_SUMMARY",
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(true)));
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("track-11")),
                NativeHistoryOperations.resolve(rEffect.detail().orElseThrow()));

        // Same-leaf compound mutation: formAnimation + formEditEffect -> UPDATE_ANIMATION_ATTRIBUTE
        final FormAnimationSetDouble afterAnim =
                new FormAnimationSetDouble(new java.util.HashMap<>(Map.of("mesh-1", List.of("frame-0", "frame-10"))));
        final TrackFormAnimationDouble combinedBefore =
                new TrackFormAnimationDouble(track, sameAnim, new FormEditEffectDouble(true, false, false));
        final TrackFormAnimationDouble combinedAfter =
                new TrackFormAnimationDouble(track, afterAnim, new FormEditEffectDouble(true, true, true));
        final var rCombined = decode(
                resolver,
                new SimpleEntryDouble(track, combinedBefore, combinedAfter),
                "Edit Track Form Animation and Effect",
                false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rCombined.outcome());
        final var combinedProps =
                changesByProperty(rCombined.detail().orElseThrow().changes());
        assertEquals(Set.of("formAnimation", "formEditEffect"), combinedProps.keySet());
        assertEquals(
                new NativeHistoryOperations.Resolution(
                        CubismOperation.UPDATE_ANIMATION_ATTRIBUTE, Optional.of("track-11")),
                NativeHistoryOperations.resolve(rCombined.detail().orElseThrow()));

        // Unchanged formEditEffect -> NO_CHANGE
        final var rSame = decode(
                resolver, new SimpleEntryDouble(track, effectBefore, effectBefore), "NoOp Form Edit Effect", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, rSame.outcome());
    }

    @Test
    void decodesTrackFormAnimationLiveFormEditEffectThroughSecondaryLiveHost() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final FormAnimationSetDouble liveAnim = new FormAnimationSetDouble(new java.util.HashMap<>());
        final FormEditEffectDouble liveEffect = new FormEditEffectDouble(true, true, true);
        final ModelTrackSourceDouble modelTrack =
                new ModelTrackSourceDouble(new HostGuid("track-live-1"), "ModelTrack", liveAnim, liveEffect);
        final TrackFormAnimationDouble before =
                new TrackFormAnimationDouble(modelTrack, liveAnim, new FormEditEffectDouble(true, false, false));

        final var result =
                decode(resolver, new SimpleEntryDouble(before, before, null), "Toggle Live Form Edit Effect", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        final var props = changesByProperty(detail.changes());
        assertEquals(Set.of("formEditEffect"), props.keySet());
        assertChange(
                props,
                "formEditEffect",
                HistoryVocabulary.encodeValueToken(
                        "FORM_EDIT_EFFECT_SUMMARY",
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(false),
                        HistoryVocabulary.encodeBoolean(false)),
                HistoryVocabulary.encodeValueToken(
                        "FORM_EDIT_EFFECT_SUMMARY",
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(true)));
    }

    @Test
    void decodesTrackFormAnimationLivePostStateSkipsFormEditGuardForNonModelTrack() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final TrackSourceDouble nonModelTrack =
                new TrackSourceDouble(new HostGuid("track-non-model-live"), "SoundTrack");
        final TrackFormAnimationDouble beforeWithEffect = new TrackFormAnimationDouble(
                nonModelTrack,
                new FormAnimationSetDouble(new java.util.HashMap<>()),
                new FormEditEffectDouble(true, false, false));

        final var result = decode(
                resolver,
                new SimpleEntryDouble(beforeWithEffect, beforeWithEffect, null),
                "Non-Model Track Form Edit",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        final var props = changesByProperty(detail.changes());
        assertEquals(Set.of("formEditEffect"), props.keySet());
        final HistoryChange effectChange = props.get("formEditEffect");
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_EDIT_EFFECT_SUMMARY",
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(false),
                        HistoryVocabulary.encodeBoolean(false))),
                effectChange.before());
        assertEquals(Optional.empty(), effectChange.after());
    }

    @Test
    void nonTipBasicDataEntryWithoutRedoDataDegradesToTargetOnlyPartial() {
        final ArtPathSourceDouble target = new ArtPathSourceDouble(
                new HostId("ArtPath1"),
                "Outline",
                false,
                true,
                true,
                "brush-2",
                12,
                TestEnum.CENTER,
                TestEnum.SNS,
                true);
        final ArtPathBasicDataDouble undo = new ArtPathBasicDataDouble(
                target, "OldOutline", true, false, false, "brush-1", 6, TestEnum.LEFT_CCW, TestEnum.LCNS, false);
        final SimpleEntryDouble entry = new SimpleEntryDouble(target, undo, null);

        final NativeHistoryDecodeResult result = decode(fullResolver(true), entry, "Edit ArtPath", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final var detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), detail.degradationCode());
        assertEquals(1, detail.targets().size());
        assertEquals("ART_PATH", detail.targets().get(0).type());
        assertEquals(Optional.of("ArtPath1"), detail.targets().get(0).id());
        assertTrue(
                detail.changes().isEmpty(),
                "non-tip fallback must not fabricate property diffs from mutated live state");
        assertFalse(detail.detailLevel() == HistoryAction.DetailLevel.FULL);
    }

    @Test
    void encodesEmptyBlankAndNullNameTransitionsAsUnsetWithFullDetail() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final String unset = HistoryVocabulary.encodeValueToken("UNSET");

        for (final String emptyBefore : List.of("", "   ")) {
            final PartSourceDouble target = new PartSourceDouble(new HostId("Part1"), "NewName", false, true);
            final BaseBasicDataDouble undo = new BaseBasicDataDouble(target, emptyBefore, false, true);
            final NativeHistoryDecodeResult result =
                    decode(resolver, new SimpleEntryDouble(target, undo, null), "Rename Part", true);
            assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
            final var detail = result.detail().orElseThrow();
            assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
            assertChange(changesByProperty(detail.changes()), "name", unset, "NewName");
        }

        // null -> non-empty
        final PartSourceDouble nullBeforeTarget = new PartSourceDouble(new HostId("Part2"), "Named", false, true);
        final BaseBasicDataDouble nullBeforeUndo = new BaseBasicDataDouble(nullBeforeTarget, null, false, true);
        final NativeHistoryDecodeResult nullBeforeResult =
                decode(resolver, new SimpleEntryDouble(nullBeforeTarget, nullBeforeUndo, null), "Rename Part", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nullBeforeResult.outcome());
        final var nullBeforeDetail = nullBeforeResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, nullBeforeDetail.detailLevel());
        assertChange(changesByProperty(nullBeforeDetail.changes()), "name", unset, "Named");

        // non-empty -> ""
        final PartSourceDouble clearedTarget = new PartSourceDouble(new HostId("Part3"), "", false, true);
        final BaseBasicDataDouble clearedUndo = new BaseBasicDataDouble(clearedTarget, "OldName", false, true);
        final NativeHistoryDecodeResult clearedResult =
                decode(resolver, new SimpleEntryDouble(clearedTarget, clearedUndo, null), "Clear Part Name", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, clearedResult.outcome());
        final var clearedDetail = clearedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, clearedDetail.detailLevel());
        assertChange(changesByProperty(clearedDetail.changes()), "name", "OldName", unset);

        // non-empty -> null (ArtPathBrush payload)
        final ArtPathBrushDouble brushTarget =
                new ArtPathBrushDouble(new HostGuid("brush-guid-2"), null, TestEnum.SIMPLE, 1.0f);
        final ArtPathBrushUndoDouble brushUndo =
                new ArtPathBrushUndoDouble(brushTarget, "InkBrush", TestEnum.SIMPLE, 1.0f);
        final NativeHistoryDecodeResult brushResult =
                decode(resolver, new SimpleEntryDouble(brushTarget, brushUndo, null), "Clear Brush Name", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, brushResult.outcome());
        final var brushDetail = brushResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, brushDetail.detailLevel());
        assertChange(changesByProperty(brushDetail.changes()), "name", "InkBrush", unset);
    }

    @Test
    void skipsBothEmptyAndInvalidNameValuesAndPreservesUnsetNameInMultiFieldEdit() {
        final VerifiedMemberResolver resolver = fullResolver(true);
        final String unset = HistoryVocabulary.encodeValueToken("UNSET");

        // Both sides empty / null / whitespace -> NO_CHANGE
        final PartSourceDouble bothEmptyTarget = new PartSourceDouble(new HostId("PartEmpty"), "   ", false, true);
        final BaseBasicDataDouble bothEmptyUndo = new BaseBasicDataDouble(bothEmptyTarget, null, false, true);
        final NativeHistoryDecodeResult bothEmptyResult =
                decode(resolver, new SimpleEntryDouble(bothEmptyTarget, bothEmptyUndo, null), "Edit Part", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, bothEmptyResult.outcome());
        assertEquals("history.detail.unchanged-basic-data", bothEmptyResult.diagnosticId());

        // Control characters in before or after -> fail-closed skip (NO_CHANGE)
        final PartSourceDouble controlAfterTarget =
                new PartSourceDouble(new HostId("PartCtrl1"), "bad\u0000name", false, true);
        final BaseBasicDataDouble controlAfterUndo = new BaseBasicDataDouble(controlAfterTarget, "Valid", false, true);
        final NativeHistoryDecodeResult controlAfterResult =
                decode(resolver, new SimpleEntryDouble(controlAfterTarget, controlAfterUndo, null), "Edit Part", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, controlAfterResult.outcome());

        final PartSourceDouble controlBeforeTarget =
                new PartSourceDouble(new HostId("PartCtrl2"), "Valid", false, true);
        final BaseBasicDataDouble controlBeforeUndo =
                new BaseBasicDataDouble(controlBeforeTarget, "\u0000", false, true);
        final NativeHistoryDecodeResult controlBeforeResult = decode(
                resolver, new SimpleEntryDouble(controlBeforeTarget, controlBeforeUndo, null), "Edit Part", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, controlBeforeResult.outcome());

        // Non-String raw object -> fail-closed skip
        final List<HistoryChange> rawChanges = new ArrayList<>();
        BasicDataPropertyComparators.compareNullableName(rawChanges, "name", Integer.valueOf(42), "Valid");
        BasicDataPropertyComparators.compareNullableName(rawChanges, "name", "Valid", new Object());
        assertTrue(rawChanges.isEmpty(), "non-String raw values must fail closed without emitting changes");

        // Multi-field edit preserves cleared name alongside locked toggle
        final PartSourceDouble multiTarget = new PartSourceDouble(new HostId("PartMulti"), "", true, true);
        final BaseBasicDataDouble multiUndo = new BaseBasicDataDouble(multiTarget, "BeforeName", false, true);
        final NativeHistoryDecodeResult multiResult =
                decode(resolver, new SimpleEntryDouble(multiTarget, multiUndo, null), "Edit Part", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, multiResult.outcome());
        final var multiDetail = multiResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, multiDetail.detailLevel());
        final Map<String, HistoryChange> byProp = changesByProperty(multiDetail.changes());
        assertChange(byProp, "name", "BeforeName", unset);
        assertChange(byProp, "locked", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
    }

    private static NativeHistoryDecodeResult decode(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final boolean livePostStateAllowed) {
        return new NativeHistoryDecoderRegistry().decode(resolver, entry, label, livePostStateAllowed);
    }

    private static Map<String, HistoryChange> changesByProperty(final List<HistoryChange> changes) {
        return changes.stream()
                .filter(c -> c.property().isPresent())
                .collect(Collectors.toMap(c -> c.property().orElseThrow(), c -> c));
    }

    private static void assertChange(
            final Map<String, HistoryChange> byProp, final String prop, final String before, final String after) {
        assertTrue(byProp.containsKey(prop), () -> "missing change for property " + prop + " in " + byProp.keySet());
        final HistoryChange change = byProp.get(prop);
        assertEquals(Optional.of(before), change.before(), () -> prop + " before");
        assertEquals(Optional.of(after), change.after(), () -> prop + " after");
    }

    private static StaticSelector field(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.field(
                alias,
                internal(owner),
                name,
                descriptor,
                java.lang.reflect.Modifier.PUBLIC | java.lang.reflect.Modifier.FINAL);
    }

    private static VerifiedMemberResolver fullResolver(final boolean includeAlias5300) {
        final ArrayList<StaticSelector> s = new ArrayList<>();
        // SimpleUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(SimpleEntryDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.simple.target",
                SimpleEntryDouble.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.undo",
                SimpleEntryDouble.class,
                "getUndoData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.redo",
                SimpleEntryDouble.class,
                "getRedoData",
                "()Ljava/lang/Object;"));

        // BasicData base + modeling subtypes
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.class", internal(BaseBasicDataDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.original",
                BaseBasicDataDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.local-name",
                BaseBasicDataDouble.class,
                "localName",
                type(String.class)));
        s.add(field("cubism.editor-history.semantic.basic-data.locked", BaseBasicDataDouble.class, "locked", "Z"));
        s.add(field("cubism.editor-history.semantic.basic-data.visible", BaseBasicDataDouble.class, "visible", "Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.affecter.class", internal(AffecterBasicDataDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.affecter.id",
                AffecterBasicDataDouble.class,
                "getId",
                desc(HostId.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.deformer.class", internal(DeformerBasicDataDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.deformer.id",
                DeformerBasicDataDouble.class,
                "getId",
                desc(HostId.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.drawable.class", internal(DrawableBasicDataDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.drawable.invert-clipping-mask",
                DrawableBasicDataDouble.class,
                "invertClippingMask",
                "Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.art-mesh.class", internal(ArtMeshBasicDataDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                ArtMeshBasicDataDouble.class,
                "culling",
                "Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.warp.class", internal(WarpBasicDataDouble.class)));
        s.add(field("cubism.editor-history.semantic.basic-data.warp.row", WarpBasicDataDouble.class, "row", "I"));
        s.add(field("cubism.editor-history.semantic.basic-data.warp.col", WarpBasicDataDouble.class, "col", "I"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.rotation.class", internal(RotationBasicDataDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.part.class", internal(PartBasicDataDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.glue.class", internal(GlueBasicDataDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.basic-data.art-path.class", internal(ArtPathBasicDataDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.art-path.brush-guid",
                ArtPathBasicDataDouble.class,
                "brushGuid",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.art-path.div-num",
                ArtPathBasicDataDouble.class,
                "divNum",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.art-path.line-alignment",
                ArtPathBasicDataDouble.class,
                "lineAlignment",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.art-path.line-algorithm",
                ArtPathBasicDataDouble.class,
                "lineAlgorithm",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.basic-data.art-path.closed",
                ArtPathBasicDataDouble.class,
                "closed",
                "Z"));

        // ArtMeshTopology
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-mesh-topology.class", internal(ArtMeshTopologyDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.art-mesh-topology.original",
                ArtMeshTopologyDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.art-mesh-topology.positions",
                ArtMeshTopologyDouble.class,
                "positions",
                "[F"));
        s.add(field(
                "cubism.editor-history.semantic.art-mesh-topology.indices",
                ArtMeshTopologyDouble.class,
                "indices",
                "[I"));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.uvs", ArtMeshTopologyDouble.class, "getUvs", "()[F"));
        s.add(method(
                "cubism.editor-history.semantic.art-mesh-topology.culling",
                ArtMeshTopologyDouble.class,
                "isCulling",
                "()Z"));

        // ArtPathBrush_forUndo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-undo.class", internal(ArtPathBrushUndoDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.art-path-brush-undo.original",
                ArtPathBrushUndoDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                ArtPathBrushUndoDouble.class,
                "name",
                type(String.class)));
        s.add(field(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                ArtPathBrushUndoDouble.class,
                "drawingCurveType",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                ArtPathBrushUndoDouble.class,
                "widthCoefficient",
                "F"));

        // SceneBasicData + SceneSelectionInfo
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.scene-basic-data.class", internal(SceneBasicDataDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.original",
                SceneBasicDataDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.scene-name",
                SceneBasicDataDouble.class,
                "sceneName",
                type(String.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.tag",
                SceneBasicDataDouble.class,
                "tag",
                type(String.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.target-version",
                SceneBasicDataDouble.class,
                "targetVersion",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.fix-aspect",
                SceneBasicDataDouble.class,
                "fixAspect",
                "Z"));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.export-motion-file",
                SceneBasicDataDouble.class,
                "exportMotionFile",
                "Z"));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.lock-marker",
                SceneBasicDataDouble.class,
                "lockMarker",
                "Z"));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.lock-onion-skin-marker",
                SceneBasicDataDouble.class,
                "lockOnionSkinMarker",
                "Z"));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.default-parameter-curve-type",
                SceneBasicDataDouble.class,
                "defaultParameterCurveType",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-basic-data.default-part-curve-type",
                SceneBasicDataDouble.class,
                "defaultPartCurveType",
                type(Object.class)));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.scene-selection-info.class", internal(SceneSelectionInfoDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.original",
                SceneSelectionInfoDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.select-start-frame",
                SceneSelectionInfoDouble.class,
                "selectStartFrame",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.select-end-frame",
                SceneSelectionInfoDouble.class,
                "selectEndFrame",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.select-start-row",
                SceneSelectionInfoDouble.class,
                "selectStartRow",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.select-end-row",
                SceneSelectionInfoDouble.class,
                "selectEndRow",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.absolute-range-start",
                SceneSelectionInfoDouble.class,
                "absoluteRangeStart",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.absolute-range-end",
                SceneSelectionInfoDouble.class,
                "absoluteRangeEnd",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.selected-track",
                SceneSelectionInfoDouble.class,
                "selectedTrack",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.drag-on",
                SceneSelectionInfoDouble.class,
                "dragOn",
                "Z"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.current-frame-pos",
                SceneSelectionInfoDouble.class,
                "currentFramePos",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.scene-selection-info.previous-frame-pos",
                SceneSelectionInfoDouble.class,
                "previousFramePos",
                "I"));

        // TrackBasicData + TrackFormAnimationData
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.track-basic-data.class", internal(TrackBasicDataDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.track-basic-data.original",
                TrackBasicDataDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.track-basic-data.name",
                TrackBasicDataDouble.class,
                "name",
                type(String.class)));
        s.add(field(
                "cubism.editor-history.semantic.track-basic-data.visible", TrackBasicDataDouble.class, "visible", "Z"));
        s.add(field(
                "cubism.editor-history.semantic.track-basic-data.editable",
                TrackBasicDataDouble.class,
                "editable",
                "Z"));
        s.add(field("cubism.editor-history.semantic.track-basic-data.mute", TrackBasicDataDouble.class, "mute", "Z"));
        s.add(field("cubism.editor-history.semantic.track-basic-data.guide", TrackBasicDataDouble.class, "guide", "Z"));
        s.add(field("cubism.editor-history.semantic.track-basic-data.start", TrackBasicDataDouble.class, "start", "I"));
        s.add(field(
                "cubism.editor-history.semantic.track-basic-data.duration",
                TrackBasicDataDouble.class,
                "duration",
                "I"));
        s.add(field(
                "cubism.editor-history.semantic.track-basic-data.internal-offset",
                TrackBasicDataDouble.class,
                "internalOffset",
                "I"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.track-form-animation.class", internal(TrackFormAnimationDouble.class)));
        s.add(field(
                "cubism.editor-history.semantic.track-form-animation.original",
                TrackFormAnimationDouble.class,
                "original",
                type(Object.class)));
        s.add(field(
                "cubism.editor-history.semantic.track-form-animation.form-animation-set",
                TrackFormAnimationDouble.class,
                "formAnimationSet",
                type(Object.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-form-animation.form-edit-effect",
                TrackFormAnimationDouble.class,
                "getFormEditEffect",
                desc(FormEditEffectDouble.class)));

        // Live target classes & getters
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableSourceDouble.class,
                "getId",
                desc(HostId.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableSourceDouble.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.locked",
                ControllableSourceDouble.class,
                "isLocked",
                "()Z"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.visible",
                ControllableSourceDouble.class,
                "isVisible",
                "()Z"));
        s.add(method("cubism.editor-model.id.value", HostId.class, "value", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.guid.value", HostGuid.class, "value", "()Ljava/lang/String;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSourceDouble.class)));
        s.add(method("cubism.editor-model.art-mesh-source.culling", ArtMeshSourceDouble.class, "isCulling", "()Z"));
        s.add(method(
                "cubism.editor-model.art-mesh-source.positions", ArtMeshSourceDouble.class, "getPositions", "()[F"));
        s.add(method("cubism.editor-model.art-mesh-source.indices", ArtMeshSourceDouble.class, "getIndices", "()[I"));
        s.add(method("cubism.editor-model.art-mesh-source.uvs", ArtMeshSourceDouble.class, "getUvs", "()[F"));
        s.add(method(
                "cubism.editor-model.drawable-source.invert-clipping-mask",
                DrawableSourceDouble.class,
                "getInvertClippingMask",
                "()Z"));
        s.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSourceDouble.class)));
        s.add(method("cubism.editor-model.warp-source.row", WarpSourceDouble.class, "getRow", "()I"));
        s.add(method("cubism.editor-model.warp-source.col", WarpSourceDouble.class, "getCol", "()I"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationSourceDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSourceDouble.class)));
        s.add(method("cubism.editor-model.part-source.id", PartSourceDouble.class, "getId", desc(HostId.class)));
        s.add(method("cubism.editor-model.part-id.value", HostId.class, "value", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(GlueSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-source.class", internal(ArtPathSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.art-path-source.brush-guid",
                ArtPathSourceDouble.class,
                "getBrushGuid",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-model.art-path-source.div-num", ArtPathSourceDouble.class, "getDivNum", "()I"));
        s.add(method(
                "cubism.editor-model.art-path-source.line-alignment",
                ArtPathSourceDouble.class,
                "getLineAlignment",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.art-path-source.line-algorithm",
                ArtPathSourceDouble.class,
                "getLineAlgorithm",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-model.art-path-source.closed", ArtPathSourceDouble.class, "isClosed", "()Z"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-path-brush.class", internal(ArtPathBrushDouble.class)));
        s.add(method("cubism.editor-model.art-path-brush.id", ArtPathBrushDouble.class, "getId", desc(HostId.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.guid", ArtPathBrushDouble.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.name",
                ArtPathBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                ArtPathBrushDouble.class,
                "getDrawingCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                ArtPathBrushDouble.class,
                "getWidthCoefficient",
                "()F"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-source.class", internal(SceneSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.scene-source.guid", SceneSourceDouble.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.scene-source.scene-name",
                SceneSourceDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.scene-source.tag", SceneSourceDouble.class, "getTag", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.scene-source.target-version",
                SceneSourceDouble.class,
                "getTargetVersion",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-model.scene-source.fix-aspect", SceneSourceDouble.class, "isFixAspect", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.export-motion-file",
                SceneSourceDouble.class,
                "isExportMotionFile",
                "()Z"));
        s.add(method("cubism.editor-model.scene-source.lock-marker", SceneSourceDouble.class, "isLockMarker", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.lock-onion-skin-marker",
                SceneSourceDouble.class,
                "isLockOnionSkinMarker",
                "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.default-curve-type",
                SceneSourceDouble.class,
                "getDefaultCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.scene-source.default-part-curve-type",
                SceneSourceDouble.class,
                "getDefaultPartCurveType",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.scene-source.timeline-info",
                SceneSourceDouble.class,
                "getTimelineInfo",
                desc(TimelineInfoDouble.class)));

        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-start-frame",
                TimelineInfoDouble.class,
                "getSelectStartFrame",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-end-frame",
                TimelineInfoDouble.class,
                "getSelectEndFrame",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-start-row",
                TimelineInfoDouble.class,
                "getSelectStartRow",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.select-end-row",
                TimelineInfoDouble.class,
                "getSelectEndRow",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.absolute-range-start",
                TimelineInfoDouble.class,
                "getAbsoluteRangeStart",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.absolute-range-end",
                TimelineInfoDouble.class,
                "getAbsoluteRangeEnd",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.selected-track",
                TimelineInfoDouble.class,
                "getSelectedTrack",
                "()Ljava/lang/Object;"));
        s.add(method("cubism.editor-model.scene-timeline-info.drag-on", TimelineInfoDouble.class, "isDragOn", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.current-frame-pos",
                TimelineInfoDouble.class,
                "getCurrentFramePos",
                "()I"));
        s.add(method(
                "cubism.editor-model.scene-timeline-info.previous-frame-pos",
                TimelineInfoDouble.class,
                "getPreviousFramePos",
                "()I"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-model.track-source.class", internal(TrackSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.track-source.guid", TrackSourceDouble.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.track-source.name", TrackSourceDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.track-source.visible", TrackSourceDouble.class, "isVisible", "()Z"));
        s.add(method("cubism.editor-model.track-source.editable", TrackSourceDouble.class, "isEditable", "()Z"));
        s.add(method("cubism.editor-model.track-source.mute", TrackSourceDouble.class, "isMute", "()Z"));
        s.add(method("cubism.editor-model.track-source.guide", TrackSourceDouble.class, "isGuide", "()Z"));
        s.add(method("cubism.editor-model.track-source.start", TrackSourceDouble.class, "getStart", "()I"));
        s.add(method("cubism.editor-model.track-source.duration", TrackSourceDouble.class, "getDuration", "()I"));
        s.add(method(
                "cubism.editor-model.track-source.internal-offset",
                TrackSourceDouble.class,
                "getInternalOffset",
                "()I"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.track-model.class", internal(ModelTrackSourceDouble.class)));
        s.add(method(
                "cubism.editor-model.track-model.form-animation-set",
                ModelTrackSourceDouble.class,
                "getFormAnimationSet",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-model.track-model.form-edit",
                ModelTrackSourceDouble.class,
                "getFormEditEffect",
                desc(FormEditEffectDouble.class)));
        s.add(method(
                "cubism.editor-model.effect-form-edit.apply-edit-result",
                FormEditEffectDouble.class,
                "isApplyEditResult",
                "()Z"));
        s.add(method(
                "cubism.editor-model.effect-form-edit.local-form-animation",
                FormEditEffectDouble.class,
                "isLocalFormAnimation",
                "()Z"));
        s.add(method(
                "cubism.editor-model.effect-form-edit.flatten-view",
                FormEditEffectDouble.class,
                "isFlattenView",
                "()Z"));
        s.add(method(
                "cubism.editor-model.form-animation-set.form-map",
                FormAnimationSetDouble.class,
                "getFormMap",
                "(Z)Ljava/util/HashMap;"));
        s.add(method(
                "cubism.editor-model.form-key-forms.keyframes",
                KeyFormsForObjectDouble.class,
                "getFramePosKeyformList",
                "()Ljava/util/List;"));

        if (includeAlias5300) {
            s.add(StaticSelector.classSelector(
                    "cubism.editor-history.semantic.basic-data.alias.class", internal(AliasBasicDataDouble.class)));
            s.add(field(
                    "cubism.editor-history.semantic.basic-data.alias.reference-object-guid",
                    AliasBasicDataDouble.class,
                    "referenceObjectGuid",
                    type(Object.class)));
            s.add(field(
                    "cubism.editor-history.semantic.basic-data.alias.use-offscreen",
                    AliasBasicDataDouble.class,
                    "useOffscreen",
                    "Z"));
            s.add(field(
                    "cubism.editor-history.semantic.basic-data.alias.invert-clipping-mask",
                    AliasBasicDataDouble.class,
                    "invertClippingMask",
                    "Z"));
            s.add(field(
                    "cubism.editor-history.semantic.basic-data.alias.color-composition",
                    AliasBasicDataDouble.class,
                    "colorComposition",
                    type(Object.class)));
            s.add(field(
                    "cubism.editor-history.semantic.basic-data.alias.alpha-composition",
                    AliasBasicDataDouble.class,
                    "alphaComposition",
                    type(Object.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.alias-source.class", internal(AliasSourceDouble.class)));
            s.add(method(
                    "cubism.editor-model.alias-source.reference-object-guid",
                    AliasSourceDouble.class,
                    "getReferenceObjectGuid",
                    "()Ljava/lang/Object;"));
            s.add(method(
                    "cubism.editor-model.alias-source.use-offscreen",
                    AliasSourceDouble.class,
                    "isUseOffscreen",
                    "()Z"));
            s.add(method(
                    "cubism.editor-model.alias-source.invert-clipping-mask",
                    AliasSourceDouble.class,
                    "isInvertClippingMask",
                    "()Z"));
            s.add(method(
                    "cubism.editor-model.alias-source.color-composition",
                    AliasSourceDouble.class,
                    "getColorComposition",
                    "()Ljava/lang/Object;"));
            s.add(method(
                    "cubism.editor-model.alias-source.alpha-composition",
                    AliasSourceDouble.class,
                    "getAlphaComposition",
                    "()Ljava/lang/Object;"));
        }

        return TestVerifiedResolvers.create(
                includeAlias5300 ? "5.3.03" : "5.2.03",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                s,
                BasicDataUndoDecoderTest.class.getClassLoader());
    }

    public enum TestEnum {
        LEFT_CCW,
        CENTER,
        LCNS,
        SNS,
        SIMPLE,
        UV_MANAGED,
        NORMAL,
        MULTIPLY,
        ATOP,
        OVER,
        FOR_SDK,
        FOR_UNITY_SDK,
        LINEAR,
        BEZIER,
        STEP
    }

    public record HostId(String value) {}

    public record HostGuid(String value) {}

    public static final class SimpleEntryDouble {
        private final Object target;
        private final Object undoData;
        private final Object redoData;

        SimpleEntryDouble(final Object ignoredLiveSource, final Object undoData, final Object redoData) {
            this.target = undoData;
            this.undoData = undoData;
            this.redoData = redoData;
        }

        public Object getTarget() {
            return target;
        }

        public Object getUndoData() {
            return undoData;
        }

        public Object getRedoData() {
            return redoData;
        }
    }

    public static class ControllableSourceDouble {
        private final HostId id;
        private final String localName;
        private final boolean locked;
        private final boolean visible;

        ControllableSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            this.id = id;
            this.localName = localName;
            this.locked = locked;
            this.visible = visible;
        }

        public HostId getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isLocked() {
            return locked;
        }

        public boolean isVisible() {
            return visible;
        }
    }

    public static class DrawableSourceDouble extends ControllableSourceDouble {
        private final boolean invertClippingMask;

        DrawableSourceDouble(
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final boolean invertClippingMask) {
            super(id, localName, locked, visible);
            this.invertClippingMask = invertClippingMask;
        }

        public boolean getInvertClippingMask() {
            return invertClippingMask;
        }
    }

    public static final class ArtMeshSourceDouble extends DrawableSourceDouble {
        private final boolean culling;

        ArtMeshSourceDouble(
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final boolean culling,
                final boolean invertClippingMask) {
            super(id, localName, locked, visible, invertClippingMask);
            this.culling = culling;
        }

        public boolean isCulling() {
            return culling;
        }

        public float[] getPositions() {
            return new float[0];
        }

        public int[] getIndices() {
            return new int[0];
        }

        public float[] getUvs() {
            return new float[0];
        }
    }

    public static final class WarpSourceDouble extends ControllableSourceDouble {
        private final int row;
        private final int col;

        WarpSourceDouble(
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final int row,
                final int col) {
            super(id, localName, locked, visible);
            this.row = row;
            this.col = col;
        }

        public int getRow() {
            return row;
        }

        public int getCol() {
            return col;
        }
    }

    public static final class RotationSourceDouble extends ControllableSourceDouble {
        RotationSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            super(id, localName, locked, visible);
        }
    }

    public static final class PartSourceDouble extends ControllableSourceDouble {
        PartSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            super(id, localName, locked, visible);
        }

        @Override
        public HostId getId() {
            return super.getId();
        }
    }

    public static final class GlueSourceDouble extends ControllableSourceDouble {
        GlueSourceDouble(final HostId id, final String localName, final boolean locked, final boolean visible) {
            super(id, localName, locked, visible);
        }
    }

    public static final class ArtPathSourceDouble extends DrawableSourceDouble {
        private final Object brushGuid;
        private final int divNum;
        private final Object lineAlignment;
        private final Object lineAlgorithm;
        private final boolean closed;

        ArtPathSourceDouble(
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final boolean invertClippingMask,
                final Object brushGuid,
                final int divNum,
                final Object lineAlignment,
                final Object lineAlgorithm,
                final boolean closed) {
            super(id, localName, locked, visible, invertClippingMask);
            this.brushGuid = brushGuid;
            this.divNum = divNum;
            this.lineAlignment = lineAlignment;
            this.lineAlgorithm = lineAlgorithm;
            this.closed = closed;
        }

        public Object getBrushGuid() {
            return brushGuid;
        }

        public int getDivNum() {
            return divNum;
        }

        public Object getLineAlignment() {
            return lineAlignment;
        }

        public Object getLineAlgorithm() {
            return lineAlgorithm;
        }

        public boolean isClosed() {
            return closed;
        }
    }

    public static final class ArtPathBrushDouble {
        private final HostGuid guid;
        private final String name;
        private final Object drawingCurveType;
        private final float widthCoefficient;

        ArtPathBrushDouble(
                final HostGuid guid, final String name, final Object drawingCurveType, final float widthCoefficient) {
            this.guid = guid;
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public HostId getId() {
            return new HostId(guid.value());
        }

        public String getName() {
            return name;
        }

        public Object getDrawingCurveType() {
            return drawingCurveType;
        }

        public float getWidthCoefficient() {
            return widthCoefficient;
        }
    }

    public static final class AliasSourceDouble extends ControllableSourceDouble {
        private final Object referenceObjectGuid;
        private final boolean useOffscreen;
        private final boolean invertClippingMask;
        private final Object colorComposition;
        private final Object alphaComposition;

        AliasSourceDouble(
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final Object referenceObjectGuid,
                final boolean useOffscreen,
                final boolean invertClippingMask,
                final Object colorComposition,
                final Object alphaComposition) {
            super(id, localName, locked, visible);
            this.referenceObjectGuid = referenceObjectGuid;
            this.useOffscreen = useOffscreen;
            this.invertClippingMask = invertClippingMask;
            this.colorComposition = colorComposition;
            this.alphaComposition = alphaComposition;
        }

        public Object getReferenceObjectGuid() {
            return referenceObjectGuid;
        }

        public boolean isUseOffscreen() {
            return useOffscreen;
        }

        public boolean isInvertClippingMask() {
            return invertClippingMask;
        }

        public Object getColorComposition() {
            return colorComposition;
        }

        public Object getAlphaComposition() {
            return alphaComposition;
        }
    }

    public static class BaseBasicDataDouble {
        public final Object original;
        public final String localName;
        public final boolean locked;
        public final boolean visible;

        BaseBasicDataDouble(
                final Object original, final String localName, final boolean locked, final boolean visible) {
            this.original = original;
            this.localName = localName;
            this.locked = locked;
            this.visible = visible;
        }
    }

    public static class AffecterBasicDataDouble extends BaseBasicDataDouble {
        private final HostId id;

        AffecterBasicDataDouble(
                final Object original, final String localName, final boolean locked, final boolean visible) {
            this(
                    original,
                    original instanceof ControllableSourceDouble c ? c.getId() : null,
                    localName,
                    locked,
                    visible);
        }

        AffecterBasicDataDouble(
                final Object original,
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible) {
            super(original, localName, locked, visible);
            this.id = id;
        }

        public HostId getId() {
            return id;
        }
    }

    public static class DeformerBasicDataDouble extends BaseBasicDataDouble {
        private final HostId id;

        DeformerBasicDataDouble(
                final Object original, final String localName, final boolean locked, final boolean visible) {
            this(
                    original,
                    original instanceof ControllableSourceDouble c ? c.getId() : null,
                    localName,
                    locked,
                    visible);
        }

        DeformerBasicDataDouble(
                final Object original,
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible) {
            super(original, localName, locked, visible);
            this.id = id;
        }

        public HostId getId() {
            return id;
        }
    }

    public static class DrawableBasicDataDouble extends BaseBasicDataDouble {
        public final boolean invertClippingMask;

        DrawableBasicDataDouble(
                final Object original,
                final String localName,
                final boolean locked,
                final boolean visible,
                final boolean invertClippingMask) {
            super(original, localName, locked, visible);
            this.invertClippingMask = invertClippingMask;
        }
    }

    public static final class ArtMeshBasicDataDouble extends DrawableBasicDataDouble {
        public final boolean culling;

        ArtMeshBasicDataDouble(
                final Object original,
                final String localName,
                final boolean locked,
                final boolean visible,
                final boolean culling,
                final boolean invertClippingMask) {
            super(original, localName, locked, visible, invertClippingMask);
            this.culling = culling;
        }
    }

    public static final class WarpBasicDataDouble extends DeformerBasicDataDouble {
        public final int row;
        public final int col;

        WarpBasicDataDouble(
                final Object original,
                final String localName,
                final boolean locked,
                final boolean visible,
                final int row,
                final int col) {
            super(original, localName, locked, visible);
            this.row = row;
            this.col = col;
        }

        WarpBasicDataDouble(
                final Object original,
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible,
                final int row,
                final int col) {
            super(original, id, localName, locked, visible);
            this.row = row;
            this.col = col;
        }
    }

    public static final class RotationBasicDataDouble extends DeformerBasicDataDouble {
        RotationBasicDataDouble(
                final Object original, final String localName, final boolean locked, final boolean visible) {
            super(original, localName, locked, visible);
        }

        RotationBasicDataDouble(
                final Object original,
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible) {
            super(original, id, localName, locked, visible);
        }
    }

    public static final class PartBasicDataDouble extends BaseBasicDataDouble {
        PartBasicDataDouble(
                final Object original, final String localName, final boolean locked, final boolean visible) {
            super(original, localName, locked, visible);
        }
    }

    public static final class GlueBasicDataDouble extends AffecterBasicDataDouble {
        GlueBasicDataDouble(
                final Object original, final String localName, final boolean locked, final boolean visible) {
            super(original, localName, locked, visible);
        }

        GlueBasicDataDouble(
                final Object original,
                final HostId id,
                final String localName,
                final boolean locked,
                final boolean visible) {
            super(original, id, localName, locked, visible);
        }
    }

    public static final class ArtPathBasicDataDouble extends DrawableBasicDataDouble {
        public final Object brushGuid;
        public final int divNum;
        public final Object lineAlignment;
        public final Object lineAlgorithm;
        public final boolean closed;

        ArtPathBasicDataDouble(
                final Object original,
                final String localName,
                final boolean locked,
                final boolean visible,
                final boolean invertClippingMask,
                final Object brushGuid,
                final int divNum,
                final Object lineAlignment,
                final Object lineAlgorithm,
                final boolean closed) {
            super(original, localName, locked, visible, invertClippingMask);
            this.brushGuid = brushGuid;
            this.divNum = divNum;
            this.lineAlignment = lineAlignment;
            this.lineAlgorithm = lineAlgorithm;
            this.closed = closed;
        }
    }

    public static final class AliasBasicDataDouble extends BaseBasicDataDouble {
        public final Object referenceObjectGuid;
        public final boolean useOffscreen;
        public final boolean invertClippingMask;
        public final Object colorComposition;
        public final Object alphaComposition;

        AliasBasicDataDouble(
                final Object original,
                final String localName,
                final boolean locked,
                final boolean visible,
                final Object referenceObjectGuid,
                final boolean useOffscreen,
                final boolean invertClippingMask,
                final Object colorComposition,
                final Object alphaComposition) {
            super(original, localName, locked, visible);
            this.referenceObjectGuid = referenceObjectGuid;
            this.useOffscreen = useOffscreen;
            this.invertClippingMask = invertClippingMask;
            this.colorComposition = colorComposition;
            this.alphaComposition = alphaComposition;
        }
    }

    public static final class ArtMeshTopologyDouble {
        public final Object original;
        public final float[] positions;
        public final int[] indices;
        public final float[] uvs;
        public final boolean culling;

        ArtMeshTopologyDouble(final Object original, final float[] positions, final int[] indices) {
            this(original, positions, indices, new float[0], false);
        }

        ArtMeshTopologyDouble(
                final Object original,
                final float[] positions,
                final int[] indices,
                final float[] uvs,
                final boolean culling) {
            this.original = original;
            this.positions = positions;
            this.indices = indices;
            this.uvs = uvs;
            this.culling = culling;
        }

        public float[] getUvs() {
            return uvs;
        }

        public boolean isCulling() {
            return culling;
        }
    }

    public static final class ArtPathBrushUndoDouble {
        public final Object original;
        public final String name;
        public final Object drawingCurveType;
        public final float widthCoefficient;

        ArtPathBrushUndoDouble(
                final Object original, final String name, final Object drawingCurveType, final float widthCoefficient) {
            this.original = original;
            this.name = name;
            this.drawingCurveType = drawingCurveType;
            this.widthCoefficient = widthCoefficient;
        }
    }

    public static final class SceneSourceDouble {
        private final HostGuid guid;
        private final String name;
        private final String tag;
        private final Object targetVersion;
        private final boolean fixAspect;
        private final boolean exportMotionFile;
        private final boolean lockMarker;
        private final boolean lockOnionSkinMarker;
        private final Object defaultCurveType;
        private final Object defaultPartCurveType;
        private final TimelineInfoDouble timelineInfo;

        SceneSourceDouble(
                final HostGuid guid,
                final String name,
                final String tag,
                final Object targetVersion,
                final boolean fixAspect,
                final boolean exportMotionFile,
                final boolean lockMarker,
                final boolean lockOnionSkinMarker,
                final Object defaultCurveType,
                final Object defaultPartCurveType,
                final TimelineInfoDouble timelineInfo) {
            this.guid = guid;
            this.name = name;
            this.tag = tag;
            this.targetVersion = targetVersion;
            this.fixAspect = fixAspect;
            this.exportMotionFile = exportMotionFile;
            this.lockMarker = lockMarker;
            this.lockOnionSkinMarker = lockOnionSkinMarker;
            this.defaultCurveType = defaultCurveType;
            this.defaultPartCurveType = defaultPartCurveType;
            this.timelineInfo = timelineInfo;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public String getTag() {
            return tag;
        }

        public Object getTargetVersion() {
            return targetVersion;
        }

        public boolean isFixAspect() {
            return fixAspect;
        }

        public boolean isExportMotionFile() {
            return exportMotionFile;
        }

        public boolean isLockMarker() {
            return lockMarker;
        }

        public boolean isLockOnionSkinMarker() {
            return lockOnionSkinMarker;
        }

        public Object getDefaultCurveType() {
            return defaultCurveType;
        }

        public Object getDefaultPartCurveType() {
            return defaultPartCurveType;
        }

        public TimelineInfoDouble getTimelineInfo() {
            return timelineInfo;
        }
    }

    public static final class TimelineInfoDouble {
        private final int selectStartFrame;
        private final int selectEndFrame;
        private final int selectStartRow;
        private final int selectEndRow;
        private final int absoluteRangeStart;
        private final int absoluteRangeEnd;
        private final Object selectedTrack;
        private final boolean dragOn;
        private final int currentFramePos;
        private final int previousFramePos;

        TimelineInfoDouble(
                final int selectStartFrame,
                final int selectEndFrame,
                final int selectStartRow,
                final int selectEndRow,
                final int absoluteRangeStart,
                final int absoluteRangeEnd,
                final Object selectedTrack,
                final boolean dragOn,
                final int currentFramePos,
                final int previousFramePos) {
            this.selectStartFrame = selectStartFrame;
            this.selectEndFrame = selectEndFrame;
            this.selectStartRow = selectStartRow;
            this.selectEndRow = selectEndRow;
            this.absoluteRangeStart = absoluteRangeStart;
            this.absoluteRangeEnd = absoluteRangeEnd;
            this.selectedTrack = selectedTrack;
            this.dragOn = dragOn;
            this.currentFramePos = currentFramePos;
            this.previousFramePos = previousFramePos;
        }

        public int getSelectStartFrame() {
            return selectStartFrame;
        }

        public int getSelectEndFrame() {
            return selectEndFrame;
        }

        public int getSelectStartRow() {
            return selectStartRow;
        }

        public int getSelectEndRow() {
            return selectEndRow;
        }

        public int getAbsoluteRangeStart() {
            return absoluteRangeStart;
        }

        public int getAbsoluteRangeEnd() {
            return absoluteRangeEnd;
        }

        public Object getSelectedTrack() {
            return selectedTrack;
        }

        public boolean isDragOn() {
            return dragOn;
        }

        public int getCurrentFramePos() {
            return currentFramePos;
        }

        public int getPreviousFramePos() {
            return previousFramePos;
        }
    }

    public static final class SceneBasicDataDouble {
        public final Object original;
        public final String sceneName;
        public final String tag;
        public final Object targetVersion;
        public final boolean fixAspect;
        public final boolean exportMotionFile;
        public final boolean lockMarker;
        public final boolean lockOnionSkinMarker;
        public final Object defaultParameterCurveType;
        public final Object defaultPartCurveType;

        SceneBasicDataDouble(
                final Object original,
                final String sceneName,
                final String tag,
                final Object targetVersion,
                final boolean fixAspect,
                final boolean exportMotionFile,
                final boolean lockMarker,
                final boolean lockOnionSkinMarker,
                final Object defaultParameterCurveType,
                final Object defaultPartCurveType) {
            this.original = original;
            this.sceneName = sceneName;
            this.tag = tag;
            this.targetVersion = targetVersion;
            this.fixAspect = fixAspect;
            this.exportMotionFile = exportMotionFile;
            this.lockMarker = lockMarker;
            this.lockOnionSkinMarker = lockOnionSkinMarker;
            this.defaultParameterCurveType = defaultParameterCurveType;
            this.defaultPartCurveType = defaultPartCurveType;
        }
    }

    public static final class SceneSelectionInfoDouble {
        public final Object original;
        public final int selectStartFrame;
        public final int selectEndFrame;
        public final int selectStartRow;
        public final int selectEndRow;
        public final int absoluteRangeStart;
        public final int absoluteRangeEnd;
        public final Object selectedTrack;
        public final boolean dragOn;
        public final int currentFramePos;
        public final int previousFramePos;

        SceneSelectionInfoDouble(
                final Object original,
                final int selectStartFrame,
                final int selectEndFrame,
                final int selectStartRow,
                final int selectEndRow,
                final int absoluteRangeStart,
                final int absoluteRangeEnd,
                final Object selectedTrack,
                final boolean dragOn,
                final int currentFramePos,
                final int previousFramePos) {
            this.original = original;
            this.selectStartFrame = selectStartFrame;
            this.selectEndFrame = selectEndFrame;
            this.selectStartRow = selectStartRow;
            this.selectEndRow = selectEndRow;
            this.absoluteRangeStart = absoluteRangeStart;
            this.absoluteRangeEnd = absoluteRangeEnd;
            this.selectedTrack = selectedTrack;
            this.dragOn = dragOn;
            this.currentFramePos = currentFramePos;
            this.previousFramePos = previousFramePos;
        }
    }

    public static class TrackSourceDouble {
        private final HostGuid guid;
        private final String name;
        private final boolean visible;
        private final boolean editable;
        private final boolean mute;
        private final boolean guide;
        private final int start;
        private final int duration;
        private final int internalOffset;

        TrackSourceDouble(final HostGuid guid, final String name) {
            this(guid, name, true, true, false, false, 0, 100, 0);
        }

        TrackSourceDouble(
                final HostGuid guid,
                final String name,
                final boolean visible,
                final boolean editable,
                final boolean mute,
                final boolean guide,
                final int start,
                final int duration,
                final int internalOffset) {
            this.guid = guid;
            this.name = name;
            this.visible = visible;
            this.editable = editable;
            this.mute = mute;
            this.guide = guide;
            this.start = start;
            this.duration = duration;
            this.internalOffset = internalOffset;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public boolean isVisible() {
            return visible;
        }

        public boolean isEditable() {
            return editable;
        }

        public boolean isMute() {
            return mute;
        }

        public boolean isGuide() {
            return guide;
        }

        public int getStart() {
            return start;
        }

        public int getDuration() {
            return duration;
        }

        public int getInternalOffset() {
            return internalOffset;
        }
    }

    public static final class ModelTrackSourceDouble extends TrackSourceDouble {
        private final Object formAnimationSet;
        private final FormEditEffectDouble formEditEffect;

        ModelTrackSourceDouble(
                final HostGuid guid,
                final String name,
                final Object formAnimationSet,
                final FormEditEffectDouble formEditEffect) {
            super(guid, name);
            this.formAnimationSet = formAnimationSet;
            this.formEditEffect = formEditEffect;
        }

        public Object getFormAnimationSet() {
            return formAnimationSet;
        }

        public FormEditEffectDouble getFormEditEffect() {
            return formEditEffect;
        }
    }

    public static final class FormEditEffectDouble {
        private final boolean applyEditResult;
        private final boolean localFormAnimation;
        private final boolean flattenView;

        FormEditEffectDouble(
                final boolean applyEditResult, final boolean localFormAnimation, final boolean flattenView) {
            this.applyEditResult = applyEditResult;
            this.localFormAnimation = localFormAnimation;
            this.flattenView = flattenView;
        }

        public boolean isApplyEditResult() {
            return applyEditResult;
        }

        public boolean isLocalFormAnimation() {
            return localFormAnimation;
        }

        public boolean isFlattenView() {
            return flattenView;
        }
    }

    public static final class FormAnimationSetDouble {
        private final java.util.HashMap<Object, Object> globalFormMap;
        private final java.util.HashMap<Object, Object> localFormMap;

        FormAnimationSetDouble(final java.util.HashMap<Object, Object> globalFormMap) {
            this(globalFormMap, new java.util.HashMap<>());
        }

        FormAnimationSetDouble(
                final java.util.HashMap<Object, Object> globalFormMap,
                final java.util.HashMap<Object, Object> localFormMap) {
            this.globalFormMap = globalFormMap;
            this.localFormMap = localFormMap;
        }

        public java.util.HashMap<Object, Object> getFormMap(final boolean isLocal) {
            return isLocal ? localFormMap : globalFormMap;
        }
    }

    public static final class KeyFormsForObjectDouble {
        private final List<Object> keyframes;

        KeyFormsForObjectDouble(final List<Object> keyframes) {
            this.keyframes = keyframes;
        }

        public List<Object> getFramePosKeyformList() {
            return keyframes;
        }
    }

    public static final class TrackBasicDataDouble {
        public final Object original;
        public final String name;
        public final boolean visible;
        public final boolean editable;
        public final boolean mute;
        public final boolean guide;
        public final int start;
        public final int duration;
        public final int internalOffset;

        TrackBasicDataDouble(
                final Object original,
                final String name,
                final boolean visible,
                final boolean editable,
                final boolean mute,
                final boolean guide,
                final int start,
                final int duration,
                final int internalOffset) {
            this.original = original;
            this.name = name;
            this.visible = visible;
            this.editable = editable;
            this.mute = mute;
            this.guide = guide;
            this.start = start;
            this.duration = duration;
            this.internalOffset = internalOffset;
        }
    }

    public static final class TrackFormAnimationDouble {
        public final Object original;
        public final Object formAnimationSet;
        public final FormEditEffectDouble formEditEffect;

        TrackFormAnimationDouble(final Object original, final Object formAnimationSet) {
            this(original, formAnimationSet, null);
        }

        TrackFormAnimationDouble(
                final Object original, final Object formAnimationSet, final FormEditEffectDouble formEditEffect) {
            this.original = original;
            this.formAnimationSet = formAnimationSet;
            this.formEditEffect = formEditEffect;
        }

        public FormEditEffectDouble getFormEditEffect() {
            return formEditEffect;
        }
    }
}
