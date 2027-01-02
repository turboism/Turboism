package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.BasicDataSummaryFormatters;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.FormattedValue;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Single-field mutation, version-gating, and bounded-summary tests for all 11 affected
 * {@code *_forUndo} / {@code *_forundo} payload classes decoded by {@link BasicDataUndoDecoder}.
 */
class BasicDataUndoDecoderExtendedFieldsTest {

    private static final String UNSET_TOKEN = FormattedValue.UNSET_TOKEN;
    private static final String EMPTY_ITEM_COUNT = HistoryVocabulary.encodeValueToken("ITEM_COUNT", "0");
    private static final String EMPTY_ENTRY_COUNT = HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "0");

    @Test
    void decodesBaseControllableExtendedFieldsAndVersionGatesLockedInHierarchy() {
        final PartSource src = new PartSource(new HostId("PartA"), "PartA", true, false);
        src.targetDeformerGuid = new HostGuid("def-2");
        src.lockedInHierarchy = true;
        src.labelColor = new HostLabelColor(TestEnum.RED, new HostColor(1f, 0f, 0f, 1f), null);

        final PartUndo undo = new PartUndo(src);
        undo.targetDeformerGuid = new HostGuid("def-1");
        undo.lockedInHierarchy = false;
        undo.labelColor = new HostLabelColor(TestEnum.BLUE, new HostColor(0f, 0f, 1f, 1f), null);

        final SimpleEntry entry = new SimpleEntry(src, undo, null);

        // Full 5.3.00+ resolver decodes all 3 newly added base fields
        final NativeHistoryDecodeResult full = decode(buildResolver(true, true), entry);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, full.outcome());
        final Map<String, HistoryChange> props = byProp(full);
        assertChange(props, "targetDeformer", "def-1", "def-2");
        assertChange(
                props,
                "lockedInHierarchy",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertTrue(props.containsKey("labelColor"));
        final var labelBefore = HistoryVocabulary.standard()
                .parseValueToken(props.get("labelColor").before().orElseThrow())
                .orElseThrow();
        final var labelAfter = HistoryVocabulary.standard()
                .parseValueToken(props.get("labelColor").after().orElseThrow())
                .orElseThrow();
        assertEquals("SUMMARY_LIST", labelBefore.entry().name());
        assertTrue(labelBefore
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "LABEL_COLOR_TYPE", HistoryVocabulary.encodeValueToken("ENUM_LABEL_COLOR_BLUE"))));
        assertEquals("SUMMARY_LIST", labelAfter.entry().name());
        assertTrue(labelAfter
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "LABEL_COLOR_TYPE", HistoryVocabulary.encodeValueToken("ENUM_LABEL_COLOR_RED"))));

        // 5.0.00 resolver (without 5.0.05+ lockedInHierarchy or 5.3.00+ fields) still decodes universal fields
        final NativeHistoryDecodeResult v50 = decode(buildResolver(false, false), entry);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, v50.outcome());
        final Map<String, HistoryChange> v50Props = byProp(v50);
        assertChange(v50Props, "targetDeformer", "def-1", "def-2");
        assertTrue(v50Props.containsKey("labelColor"));
        assertTrue(!v50Props.containsKey("lockedInHierarchy"));
    }

    @Test
    void decodesPartBasicDataExtendedAnd5300CompositingFields() {
        final PartSource src = new PartSource(new HostId("PartNew"), "Head", true, false);
        src.enableDrawOrderGroup = true;
        src.defaultOrder = 250;
        src.sketch = true;
        src.partsEditColor = new HostColor(0.5f, 0.25f, 1.0f, 1.0f);
        src.useOffscreen = true;
        src.clipGuidList = List.of(new HostGuid("clip-a"), new HostGuid("clip-b"));
        src.invertClippingMask = true;
        src.colorComposition = TestEnum.MULTIPLY;
        src.alphaComposition = TestEnum.OVER;

        final PartUndo undo = new PartUndo(src);
        undo.id = new HostId("PartOld");
        undo.enableDrawOrderGroup = false;
        undo.defaultOrder = 100;
        undo.sketch = false;
        undo.partsEditColor = new HostColor(0f, 0f, 0f, 1f);
        undo.useOffscreen = false;
        undo.clipGuidList = List.of(new HostGuid("clip-a"));
        undo.invertClippingMask = false;
        undo.colorComposition = TestEnum.NORMAL;
        undo.colorOverlap = TestEnum.ATOP;

        final NativeHistoryDecodeResult result = decode(buildResolver(true, true), new SimpleEntry(src, undo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final Map<String, HistoryChange> props = byProp(result);
        assertChange(props, "id", "PartOld", "PartNew");
        assertChange(
                props,
                "enableDrawOrderGroup",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertChange(props, "defaultOrder", "100", "250");
        assertChange(props, "sketch", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertTrue(props.containsKey("partsEditColor"));
        assertChange(
                props, "useOffscreen", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(props, "clippingMasks", "clip-a", "clip-a,clip-b");
        assertChange(
                props,
                "invertClippingMask",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
        assertChange(
                props,
                "colorComposition",
                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_NORMAL"),
                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_MULTIPLY"));
        assertChange(
                props,
                "alphaComposition",
                HistoryVocabulary.encodeValueToken("ENUM_ALPHA_COMP_ATOP"),
                HistoryVocabulary.encodeValueToken("ENUM_ALPHA_COMP_OVER"));

        // Single compositing field mutation resolves to UPDATE_PART_COMPOSITING
        final PartUndo clipOnly = new PartUndo(src);
        clipOnly.useOffscreen = false;
        final NativeHistoryDecodeResult clipRes =
                decode(buildResolver(true, true), new SimpleEntry(src, clipOnly, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, clipRes.outcome());
        assertEquals(
                CubismOperation.UPDATE_PART_COMPOSITING,
                NativeHistoryOperations.resolve(clipRes.detail().orElseThrow()).operation());
    }

    @Test
    void decodesArtMeshAndAliasExtendedFieldsIncludingReplaceClipMasks() {
        final ArtMeshSource mesh = new ArtMeshSource(new HostId("MeshNew"), "Face");
        mesh.clipGuidList = List.of(new HostGuid("m1"), new HostGuid("m2"));
        mesh.colorComposition = TestEnum.MULTIPLY;
        mesh.alphaComposition = TestEnum.OVER;
        mesh.userData = "tag:eyes";

        final ArtMeshUndo meshUndo = new ArtMeshUndo(mesh);
        meshUndo.id = new HostId("MeshOld");
        meshUndo.clipGuidList = List.of(new HostGuid("m1"));
        meshUndo.colorComposition = TestEnum.NORMAL;
        meshUndo.alphaComposition = TestEnum.ATOP;
        meshUndo.userData = "tag:none";

        final NativeHistoryDecodeResult meshRes =
                decode(buildResolver(true, true), new SimpleEntry(mesh, meshUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, meshRes.outcome());
        final Map<String, HistoryChange> mp = byProp(meshRes);
        assertChange(mp, "id", "MeshOld", "MeshNew");
        assertChange(mp, "clippingMasks", "m1", "m1,m2");
        assertChange(
                mp,
                "colorComposition",
                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_NORMAL"),
                HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_MULTIPLY"));
        assertChange(
                mp,
                "alphaComposition",
                HistoryVocabulary.encodeValueToken("ENUM_ALPHA_COMP_ATOP"),
                HistoryVocabulary.encodeValueToken("ENUM_ALPHA_COMP_OVER"));
        assertChange(mp, "userData", "tag:none", "tag:eyes");

        // Single clippingMasks mutation resolves to REPLACE_CLIP_MASKS
        final ArtMeshUndo meshClipOnly = new ArtMeshUndo(mesh);
        meshClipOnly.clipGuidList = List.of();
        final NativeHistoryDecodeResult meshClipRes =
                decode(buildResolver(true, true), new SimpleEntry(mesh, meshClipOnly, null));
        assertEquals(
                CubismOperation.REPLACE_CLIP_MASKS,
                NativeHistoryOperations.resolve(meshClipRes.detail().orElseThrow())
                        .operation());

        // Alias id + clipGuidList
        final AliasSource alias = new AliasSource(new HostId("AliasNew"), "AliasA");
        alias.clipGuidList = List.of(new HostGuid("a1"), new HostGuid("a2"));
        final AliasUndo aliasUndo = new AliasUndo(alias);
        aliasUndo.id = new HostId("AliasOld");
        aliasUndo.clipGuidList = List.of(new HostGuid("a1"));
        final NativeHistoryDecodeResult aliasRes =
                decode(buildResolver(true, true), new SimpleEntry(alias, aliasUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, aliasRes.outcome());
        final Map<String, HistoryChange> ap = byProp(aliasRes);
        assertChange(ap, "id", "AliasOld", "AliasNew");
        assertChange(ap, "clippingMasks", "a1", "a1,a2");
    }

    @Test
    void decodesGlueRotationAndWarpExtendedFields() {
        // Glue
        final ArtMeshSource mA1 = new ArtMeshSource(new HostId("MeshA1"), "A1");
        final ArtMeshSource mA2 = new ArtMeshSource(new HostId("MeshA2"), "A2");
        final ArtMeshSource mB1 = new ArtMeshSource(new HostId("MeshB1"), "B1");
        final ArtMeshSource mB2 = new ArtMeshSource(new HostId("MeshB2"), "B2");
        final GlueSource glue = new GlueSource(new HostId("Glue1"), "Glue1");
        glue.targetA = mA2;
        glue.targetB = mB2;
        glue.bindVertexUids = new long[] {10L, 20L, 30L};
        glue.weights = new float[] {0.25f, 0.5f, 0.75f};
        glue.editing = true;
        glue.tabPos = new HostVec2(12.5f, -4.0f);

        final GlueUndo glueUndo = new GlueUndo(glue);
        glueUndo.targetA = mA1;
        glueUndo.targetB = mB1;
        glueUndo.bindVertexUids = new long[] {10L, 20L};
        glueUndo.weights = new float[] {0.25f, 0.5f};
        glueUndo.editing = false;
        glueUndo.tabPos = new HostVec2(0.0f, 0.0f);

        final NativeHistoryDecodeResult glueRes =
                decode(buildResolver(true, true), new SimpleEntry(glue, glueUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, glueRes.outcome());
        final Map<String, HistoryChange> gp = byProp(glueRes);
        assertChange(gp, "drawableA", "MeshA1", "MeshA2");
        assertChange(gp, "drawableB", "MeshB1", "MeshB2");
        assertTrue(gp.get("bindVertexUids").before().orElseThrow().startsWith("@hv:ARRAY_SUMMARY(2,"));
        assertTrue(gp.get("bindVertexUids").after().orElseThrow().startsWith("@hv:ARRAY_SUMMARY(3,"));
        assertTrue(gp.get("weights").before().orElseThrow().startsWith("@hv:ARRAY_SUMMARY(2,"));
        assertTrue(gp.get("weights").after().orElseThrow().startsWith("@hv:ARRAY_SUMMARY(3,"));
        assertChange(gp, "editing", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(gp, "tabPosOnCanvas", "0.0,0.0", "12.5,-4.0");

        // RotationDeformer
        final RotationSource rot = new RotationSource(new HostId("Rot1"), "Neck");
        rot.baseAngle = 45.0f;
        rot.useBoneUi = true;
        rot.handleLength = 120.0f;
        rot.circleRadius = 32.0f;

        final RotationUndo rotUndo = new RotationUndo(rot);
        rotUndo.baseAngle = 15.0f;
        rotUndo.useBoneUi = false;
        rotUndo.handleLength = 80.0f;
        rotUndo.circleRadius = 16.0f;

        final NativeHistoryDecodeResult rotRes = decode(buildResolver(true, true), new SimpleEntry(rot, rotUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, rotRes.outcome());
        final Map<String, HistoryChange> rp = byProp(rotRes);
        assertChange(rp, "baseAngle", "15.0", "45.0");
        assertChange(rp, "useBoneUi", HistoryVocabulary.encodeBoolean(false), HistoryVocabulary.encodeBoolean(true));
        assertChange(rp, "handleLengthOnCanvas", "80.0", "120.0");
        assertChange(rp, "circleRadiusOnCanvas", "16.0", "32.0");

        // WarpDeformer quadTransform
        final WarpSource warp = new WarpSource(new HostId("Warp1"), "Head", 3, 3, true);
        final WarpUndo warpUndo = new WarpUndo(warp);
        warpUndo.quadTransform = false;
        final NativeHistoryDecodeResult warpRes =
                decode(buildResolver(true, true), new SimpleEntry(warp, warpUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, warpRes.outcome());
        assertChange(
                byProp(warpRes),
                "quadTransform",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));
    }

    @Test
    void decodesSceneTrackAndArtPathBrushExtendedFieldsAndBoundsCollections() {
        // Scene with oversized onionSkinMarker to verify bounded truncation
        final SceneSource scene = new SceneSource(new HostGuid("scene-1"), "Main");
        scene.canvas = new HostCanvas(1920, 1080, new HostColor(0f, 0f, 0f, 1f));
        scene.marker = new HashMap<>(Map.of(10, "Intro", 60, "Peak"));
        final ArrayList<Integer> manyFrames = new ArrayList<>();
        for (int i = 0; i < NativeHistoryDecodeContext.MAX_NODES + 25; i++) {
            manyFrames.add(i);
        }
        scene.onionSkinMarker = manyFrames;
        scene.movieInfo = new HostMovieInfo(1920, 1080, 60.0, 300, 0, true, 0, 300);
        scene.loopMotionEditAssist = true;

        final SceneUndo sceneUndo = new SceneUndo(scene);
        sceneUndo.canvas = new HostCanvas(1280, 720, new HostColor(1f, 1f, 1f, 1f));
        sceneUndo.marker = new HashMap<>(Map.of(10, "Intro"));
        sceneUndo.onionSkinMarker = new ArrayList<>(List.of(1, 2));
        sceneUndo.movieInfo = new HostMovieInfo(1280, 720, 30.0, 150, 0, false, 0, 150);
        sceneUndo.loopMotionEditAssist = false;

        final NativeHistoryDecodeResult sceneRes =
                decode(buildResolver(true, true), new SimpleEntry(scene, sceneUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, sceneRes.outcome());
        final Map<String, HistoryChange> sp = byProp(sceneRes);
        final var canvasAfter = HistoryVocabulary.standard()
                .parseValueToken(sp.get("canvas").after().orElseThrow())
                .orElseThrow();
        assertTrue(canvasAfter.arguments().contains(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "1920", "1080")));
        final var markerAfter = HistoryVocabulary.standard()
                .parseValueToken(sp.get("marker").after().orElseThrow())
                .orElseThrow();
        assertTrue(markerAfter.arguments().contains(HistoryVocabulary.encodeValueToken("ENTRY_COUNT", "2")));
        final var onionAfter = HistoryVocabulary.standard()
                .parseValueToken(sp.get("onionSkinMarker").after().orElseThrow())
                .orElseThrow();
        assertTrue(onionAfter
                .arguments()
                .contains(HistoryVocabulary.encodeValueToken(
                        "ITEM_COUNT", Integer.toString(NativeHistoryDecodeContext.MAX_NODES + 25))));
        assertTrue(onionAfter.arguments().stream().anyMatch(arg -> arg.contains(",+")));
        assertTrue(onionAfter.arguments().stream().anyMatch(arg -> arg.startsWith("@hv:VALUE_HASH(")));
        final var movieAfter = HistoryVocabulary.standard()
                .parseValueToken(sp.get("movieInfo").after().orElseThrow())
                .orElseThrow();
        assertTrue(movieAfter.arguments().contains(HistoryVocabulary.encodeValueToken("DOMAIN_FPS", "60.0")));
        assertChange(
                sp,
                "loopMotionEditAssist",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true));

        // SoundTrack (implements ICMvSoundTrack) -> userData + startFrame
        final SoundTrackSource track = new SoundTrackSource(new HostGuid("trk-1"), "Audio");
        track.userData = new HashMap<>(Map.of(5, "cue"));
        track.startFrame = 24;
        final TrackUndo trackUndo = new TrackUndo(track);
        trackUndo.userData = new HashMap<>();
        trackUndo.startFrame = 0;

        final NativeHistoryDecodeResult trackRes =
                decode(buildResolver(true, true), new SimpleEntry(track, trackUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, trackRes.outcome());
        final Map<String, HistoryChange> tp = byProp(trackRes);
        assertTrue(tp.get("userData").after().orElseThrow().contains("5=cue"));
        assertChange(tp, "startFrame", "0", "24");

        // ArtPathBrush extended fields
        final BrushSource brush = new BrushSource(new HostId("BrushNew"), new HostGuid("bg-1"), "Ink");
        brush.textureUvData = new HostTextureUv(0.1f, 0.2f, 0.8f, 0.9f, 1f, 0.7f, 0.5f, 0.3f, 0f);
        brush.fixWidthData = new HostFixWidth(2.0f, 3.0f);
        brush.spriteData = new HostSprite(1.5f, 2.0f, new int[] {64, 64}, new float[] {0f, 0f, 1f, 1f});
        brush.textureInput = new HostTextureInput(TestEnum.TEXTURE_ATLAS, TestEnum.MULTIPLY, List.of("tex1", "tex2"));

        final BrushUndo brushUndo = new BrushUndo(brush);
        brushUndo.id = new HostId("BrushOld");
        brushUndo.textureUvData = new HostTextureUv(0f, 0f, 1f, 1f, 1f, 0.5f, 0.5f, 0.5f, 0f);
        brushUndo.fixWidthData = new HostFixWidth(1.0f, 1.0f);
        brushUndo.spriteData = new HostSprite(1.0f, 1.0f, new int[] {32, 32}, new float[] {0f, 0f});
        brushUndo.textureInput = new HostTextureInput(TestEnum.NO_TEXTURE_ATLAS, TestEnum.NORMAL, List.of("tex1"));

        final NativeHistoryDecodeResult brushRes =
                decode(buildResolver(true, true), new SimpleEntry(brush, brushUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, brushRes.outcome());
        final Map<String, HistoryChange> bp = byProp(brushRes);
        assertChange(bp, "id", "BrushOld", "BrushNew");
        final var uvAfter = HistoryVocabulary.standard()
                .parseValueToken(bp.get("textureUvData").after().orElseThrow())
                .orElseThrow();
        assertTrue(uvAfter.arguments()
                .contains(HistoryVocabulary.encodeValueToken("TEXTURE_UV_RANGE", "0.1", "0.2", "0.8", "0.9")));
        assertChange(
                bp,
                "fixWidthData",
                HistoryVocabulary.encodeValueToken("FIX_WIDTH_RANGE", "1.0", "1.0"),
                HistoryVocabulary.encodeValueToken("FIX_WIDTH_RANGE", "2.0", "3.0"));
        final var spriteAfter = HistoryVocabulary.standard()
                .parseValueToken(bp.get("spriteData").after().orElseThrow())
                .orElseThrow();
        assertTrue(spriteAfter.arguments().contains(HistoryVocabulary.encodeValueToken("SPRITE_DENSITY", "1.5")));
        assertTrue(spriteAfter.arguments().contains(HistoryVocabulary.encodeValueToken("SPRITE_MAGNIFICATION", "2.0")));
        assertChange(
                bp,
                "textureInput",
                HistoryVocabulary.encodeValueToken(
                        "TEXTURE_INPUT_SUMMARY",
                        HistoryVocabulary.encodeValueToken("ENUM_TEXTURE_STATE_NO_TEXTURE_ATLAS"),
                        HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_NORMAL"),
                        "1"),
                HistoryVocabulary.encodeValueToken(
                        "TEXTURE_INPUT_SUMMARY",
                        HistoryVocabulary.encodeValueToken("ENUM_TEXTURE_STATE_TEXTURE_ATLAS"),
                        HistoryVocabulary.encodeValueToken("ENUM_COLOR_COMP_MULTIPLY"),
                        "2"));
    }

    @Test
    void keepsClearedAndInitializedNullableFieldsFullWithUnsetValues() {
        // Clearing targetDeformer, labelColor, and userData is a legitimate edit: each cleared value
        // keeps a bounded UNSET token and the detail stays FULL instead of claiming unavailability.
        final ArtMeshSource clearedMesh = new ArtMeshSource(new HostId("Mesh1"), "Face");
        clearedMesh.targetDeformerGuid = null;
        clearedMesh.labelColor = null;
        clearedMesh.clipGuidList = List.of();
        clearedMesh.userData = "";

        final ArtMeshUndo clearedUndo = new ArtMeshUndo(clearedMesh);
        clearedUndo.targetDeformerGuid = new HostGuid("warp-1");
        clearedUndo.labelColor = new HostLabelColor(TestEnum.BLUE, new HostColor(0f, 0f, 1f, 1f), null);
        clearedUndo.clipGuidList = List.of(new HostGuid("clip-1"));
        clearedUndo.userData = "tag:eyes";

        final NativeHistoryDecodeResult clearedRes =
                decode(buildResolver(true, true), new SimpleEntry(clearedMesh, clearedUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, clearedRes.outcome());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                clearedRes.detail().orElseThrow().detailLevel());
        final Map<String, HistoryChange> clearedProps = byProp(clearedRes);
        assertEquals(Optional.of("warp-1"), clearedProps.get("targetDeformer").before());
        assertEquals(
                Optional.of(UNSET_TOKEN), clearedProps.get("targetDeformer").after());
        assertTrue(clearedProps.get("labelColor").before().isPresent());
        assertEquals(Optional.of(UNSET_TOKEN), clearedProps.get("labelColor").after());
        assertEquals(Optional.of("clip-1"), clearedProps.get("clippingMasks").before());
        assertEquals(
                Optional.of(EMPTY_ITEM_COUNT), clearedProps.get("clippingMasks").after());
        assertEquals(Optional.of("tag:eyes"), clearedProps.get("userData").before());
        assertEquals(Optional.of(UNSET_TOKEN), clearedProps.get("userData").after());

        // Single targetDeformer clear resolves end-to-end to DETACH_HIERARCHY_PARENT
        final ArtMeshUndo detachOnlyUndo = new ArtMeshUndo(clearedMesh);
        detachOnlyUndo.targetDeformerGuid = new HostGuid("warp-1");
        final NativeHistoryDecodeResult detachRes =
                decode(buildResolver(true, true), new SimpleEntry(clearedMesh, detachOnlyUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, detachRes.outcome());
        assertEquals(
                new NativeHistoryOperations.Resolution(CubismOperation.DETACH_HIERARCHY_PARENT, Optional.of("Mesh1")),
                NativeHistoryOperations.resolve(detachRes.detail().orElseThrow()));

        // Initializing nullable fields from null/empty produces Optional.empty() for before
        final ArtMeshSource initializedMesh = new ArtMeshSource(new HostId("Mesh2"), "Eye");
        initializedMesh.targetDeformerGuid = new HostGuid("warp-2");
        initializedMesh.labelColor = new HostLabelColor(TestEnum.RED, new HostColor(1f, 0f, 0f, 1f), null);
        initializedMesh.clipGuidList = List.of(new HostGuid("clip-2"));
        initializedMesh.userData = "tag:eye";

        final ArtMeshUndo initializedUndo = new ArtMeshUndo(initializedMesh);
        initializedUndo.targetDeformerGuid = null;
        initializedUndo.labelColor = null;
        initializedUndo.clipGuidList = List.of();
        initializedUndo.userData = "   ";

        final NativeHistoryDecodeResult initRes =
                decode(buildResolver(true, true), new SimpleEntry(initializedMesh, initializedUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, initRes.outcome());
        assertEquals(
                HistoryAction.DetailLevel.FULL, initRes.detail().orElseThrow().detailLevel());
        final Map<String, HistoryChange> initProps = byProp(initRes);
        assertEquals(Optional.of(UNSET_TOKEN), initProps.get("targetDeformer").before());
        assertEquals(Optional.of("warp-2"), initProps.get("targetDeformer").after());
        assertEquals(Optional.of(UNSET_TOKEN), initProps.get("labelColor").before());
        assertTrue(initProps.get("labelColor").after().isPresent());
        assertEquals(
                Optional.of(EMPTY_ITEM_COUNT), initProps.get("clippingMasks").before());
        assertEquals(Optional.of("clip-2"), initProps.get("clippingMasks").after());
        assertEquals(Optional.of(UNSET_TOKEN), initProps.get("userData").before());
        assertEquals(Optional.of("tag:eye"), initProps.get("userData").after());

        // No-op null vs empty vs whitespace transitions produce no change
        final List<HistoryChange> directChanges = new ArrayList<>();
        BasicDataSummaryFormatters.addChangeIfDifferent(
                directChanges, "brushGuid", FormattedValue.absent(), FormattedValue.absent());
        assertTrue(directChanges.isEmpty());
        BasicDataSummaryFormatters.addChangeIfDifferent(
                directChanges, "brushGuid", FormattedValue.of("brush-1"), FormattedValue.absent());
        assertEquals(1, directChanges.size());
        assertEquals(Optional.of("brush-1"), directChanges.get(0).before());
        assertEquals(Optional.of(UNSET_TOKEN), directChanges.get(0).after());
    }

    @Test
    void keepsClearedSceneMarkersTrackUserDataAndTimelineFieldsFull() {
        // A timeline edit that removes the last markers is a legitimate clear, not a missing read.
        final SceneSource clearedScene = new SceneSource(new HostGuid("scene-2"), "Timeline");
        clearedScene.tag = "";
        clearedScene.marker = new HashMap<>();
        clearedScene.onionSkinMarker = new ArrayList<>();
        final SceneUndo clearedSceneUndo = new SceneUndo(clearedScene);
        clearedSceneUndo.tag = "draft";
        clearedSceneUndo.marker = new HashMap<>(Map.of(10, "Intro", 60, "Peak"));
        clearedSceneUndo.onionSkinMarker = new ArrayList<>(List.of(1, 2));

        final NativeHistoryDecodeResult sceneRes =
                decode(buildResolver(true, true), new SimpleEntry(clearedScene, clearedSceneUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, sceneRes.outcome());
        assertEquals(
                HistoryAction.DetailLevel.FULL, sceneRes.detail().orElseThrow().detailLevel());
        final Map<String, HistoryChange> sceneProps = byProp(sceneRes);
        assertEquals(Optional.of("draft"), sceneProps.get("tag").before());
        assertEquals(Optional.of(UNSET_TOKEN), sceneProps.get("tag").after());
        assertEquals(Optional.of(EMPTY_ENTRY_COUNT), sceneProps.get("marker").after());
        assertEquals(
                Optional.of(EMPTY_ITEM_COUNT), sceneProps.get("onionSkinMarker").after());

        // The same holds for a track whose user data map was emptied.
        final SoundTrackSource clearedTrack = new SoundTrackSource(new HostGuid("trk-2"), "Audio");
        clearedTrack.userData = new HashMap<>();
        final TrackUndo clearedTrackUndo = new TrackUndo(clearedTrack);
        clearedTrackUndo.userData = new HashMap<>(Map.of(5, "cue"));
        final NativeHistoryDecodeResult trackRes =
                decode(buildResolver(true, true), new SimpleEntry(clearedTrack, clearedTrackUndo, null));
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, trackRes.outcome());
        assertEquals(
                HistoryAction.DetailLevel.FULL, trackRes.detail().orElseThrow().detailLevel());
        assertEquals(
                Optional.of(EMPTY_ENTRY_COUNT), byProp(trackRes).get("userData").after());
    }

    @Test
    void keepsUnreadableValuesUnavailableSoTheDetailStillDegrades() {
        // The UNSET encoding must not absorb a value the decoder could not read: an unreadable side
        // stays Optional.empty() and keeps its degradation code.
        final List<HistoryChange> unreadableAfter = new ArrayList<>();
        BasicDataSummaryFormatters.addChangeIfDifferent(
                unreadableAfter, "clippingMasks", FormattedValue.of("clip-1"), FormattedValue.unreadable());
        assertEquals(1, unreadableAfter.size());
        assertEquals(Optional.of("clip-1"), unreadableAfter.get(0).before());
        assertEquals(Optional.empty(), unreadableAfter.get(0).after());
        assertEquals(
                Optional.of("history.after-value-unavailable"),
                BasicDataSummaryFormatters.resolveDetailDegradation(
                        new HistoryTarget("PART", Optional.of("part-1"), Optional.empty()),
                        unreadableAfter,
                        "history.target-unresolved"));

        final List<HistoryChange> unreadableBefore = new ArrayList<>();
        BasicDataSummaryFormatters.addChangeIfDifferent(
                unreadableBefore, "clippingMasks", FormattedValue.unreadable(), FormattedValue.of("clip-1"));
        assertEquals(
                Optional.of("history.before-value-unavailable"),
                BasicDataSummaryFormatters.resolveDetailDegradation(
                        new HistoryTarget("PART", Optional.of("part-1"), Optional.empty()),
                        unreadableBefore,
                        "history.target-unresolved"));

        // Two unreadable sides prove no change at all.
        final List<HistoryChange> unreadableBoth = new ArrayList<>();
        BasicDataSummaryFormatters.addChangeIfDifferent(
                unreadableBoth, "clippingMasks", FormattedValue.unreadable(), FormattedValue.unreadable());
        assertTrue(unreadableBoth.isEmpty());
    }

    private static NativeHistoryDecodeResult decode(final VerifiedMemberResolver resolver, final SimpleEntry entry) {
        final NativeHistoryDecodeContext ctx = new NativeHistoryDecodeContext(resolver, true);
        return BasicDataUndoDecoder.tryDecode(entry, "Edit", entry.undo, entry.undo, entry.redo, ctx)
                .orElseThrow();
    }

    private static StaticSelector cls(final String alias, final Class<?> c) {
        return StaticSelector.classSelector(alias, internal(c));
    }

    private static Map<String, HistoryChange> byProp(final NativeHistoryDecodeResult result) {
        return result.detail().orElseThrow().changes().stream()
                .collect(Collectors.toMap(c -> c.property().orElseThrow(), c -> c));
    }

    private static void assertChange(
            final Map<String, HistoryChange> props, final String prop, final String before, final String after) {
        assertTrue(props.containsKey(prop), "Missing property " + prop + " in " + props.keySet());
        assertEquals(Optional.of(before), props.get(prop).before(), prop + ".before");
        assertEquals(Optional.of(after), props.get(prop).after(), prop + ".after");
    }

    private static VerifiedMemberResolver buildResolver(
            final boolean includeVersioned5005Plus, final boolean include5300) {
        final List<StaticSelector> s = new ArrayList<>();
        // Value helpers
        s.add(method("cubism.editor-model.id.value", HostId.class, "getString", desc(String.class)));
        s.add(method("cubism.editor-model.part-id.value", HostId.class, "getString", desc(String.class)));
        s.add(method("cubism.editor-model.guid.value", HostGuid.class, "getString", desc(String.class)));
        s.add(method("cubism.editor-model.color.red", HostColor.class, "getRed", "()F"));
        s.add(method("cubism.editor-model.color.green", HostColor.class, "getGreen", "()F"));
        s.add(method("cubism.editor-model.color.blue", HostColor.class, "getBlue", "()F"));
        s.add(method("cubism.editor-model.color.alpha", HostColor.class, "getAlpha", "()F"));
        s.add(method(
                "cubism.editor-model.label-color.label-type",
                HostLabelColor.class,
                "getLabelType",
                desc(TestEnum.class)));
        s.add(method("cubism.editor-model.label-color.color", HostLabelColor.class, "getColor", desc(HostColor.class)));
        s.add(method(
                "cubism.editor-model.label-color.customized-color",
                HostLabelColor.class,
                "getCustomizedColor",
                desc(HostColor.class)));
        s.add(method("cubism.editor-model.vector.x", HostVec2.class, "getX", "()F"));
        s.add(method("cubism.editor-model.vector.y", HostVec2.class, "getY", "()F"));

        // Base controllable
        s.add(cls("cubism.editor-history.semantic.basic-data.class", BaseUndo.class));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.original",
                BaseUndo.class,
                "getOriginalData",
                desc(BaseSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.local-name",
                BaseUndo.class,
                "getLocalName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.visible",
                BaseUndo.class,
                "getVisible",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.locked", BaseUndo.class, "getLocked", desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.target-deformer-guid",
                BaseUndo.class,
                "getTargetDeformerGuid",
                desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.label-color",
                BaseUndo.class,
                "getLabelColor",
                desc(HostLabelColor.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id", BaseSource.class, "getId", desc(HostId.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                BaseSource.class,
                "getLocalName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.visible", BaseSource.class, "isVisible", "()Z"));
        s.add(method("cubism.editor-model.parameter-controllable-source.locked", BaseSource.class, "isLocked", "()Z"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.target-deformer-guid",
                BaseSource.class,
                "getTargetDeformerGuid",
                desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy",
                BaseSource.class,
                "isLockedInHierarchy",
                "()Z"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.label-color",
                BaseSource.class,
                "getLabelColor",
                desc(HostLabelColor.class)));
        if (includeVersioned5005Plus) {
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.locked-in-hierarchy",
                    BaseUndo.class,
                    "get_isLockedInHierarchy",
                    desc(Boolean.class)));
        }

        // Part
        s.add(cls("cubism.editor-history.semantic.basic-data.part.class", PartUndo.class));
        s.add(cls("cubism.editor-model.part-source.class", PartSource.class));
        s.add(method("cubism.editor-model.part-source.id", PartSource.class, "getId", desc(HostId.class)));
        s.add(method("cubism.editor-history.semantic.basic-data.part.id", PartUndo.class, "getId", desc(HostId.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.part.enable-draw-order-group",
                PartUndo.class,
                "getEnableDrawOrderGroup",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.part.default-order",
                PartUndo.class,
                "getDefaultOrder_forEditor",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.part.sketch",
                PartUndo.class,
                "isSketch",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.part.edit-color",
                PartUndo.class,
                "getPartsEditColor",
                desc(HostColor.class)));
        s.add(method(
                "cubism.editor-model.part-source.enable-draw-order-group",
                PartSource.class,
                "getEnableDrawOrderGroup",
                "()Z"));
        s.add(method(
                "cubism.editor-model.part-source.default-order", PartSource.class, "getDefaultOrder_forEditor", "()I"));
        s.add(method("cubism.editor-model.part-source.sketch", PartSource.class, "isSketch", "()Z"));
        s.add(method(
                "cubism.editor-model.part-source.edit-color",
                PartSource.class,
                "getPartsEditColor",
                desc(HostColor.class)));
        if (include5300) {
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.part.use-offscreen",
                    PartUndo.class,
                    "getUseOffscreen",
                    desc(Boolean.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.part.clip-guid-list",
                    PartUndo.class,
                    "getClipGuidList",
                    desc(List.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.part.invert-clipping-mask",
                    PartUndo.class,
                    "getInvertClippingMask",
                    desc(Boolean.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.part.color-composition",
                    PartUndo.class,
                    "getColorComposition",
                    desc(TestEnum.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.part.color-overlap",
                    PartUndo.class,
                    "getColorOverlap",
                    desc(TestEnum.class)));
            s.add(method("cubism.editor-model.part-source.use-offscreen", PartSource.class, "getUseOffscreen", "()Z"));
            s.add(method(
                    "cubism.editor-model.part-source.clip-guid-list",
                    PartSource.class,
                    "getClipGuidList",
                    desc(List.class)));
            s.add(method(
                    "cubism.editor-model.part-source.invert-clipping-mask",
                    PartSource.class,
                    "getInvertClippingMask",
                    "()Z"));
            s.add(method(
                    "cubism.editor-model.part-source.color-composition",
                    PartSource.class,
                    "getColorComposition",
                    desc(TestEnum.class)));
            s.add(method(
                    "cubism.editor-model.part-source.alpha-composition",
                    PartSource.class,
                    "getAlphaComposition",
                    desc(TestEnum.class)));
        }

        // Drawable + ArtMesh
        s.add(cls("cubism.editor-history.semantic.basic-data.art-mesh.class", ArtMeshUndo.class));
        s.add(cls("cubism.editor-model.art-mesh-source.class", ArtMeshSource.class));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.drawable.id",
                ArtMeshUndo.class,
                "getId",
                desc(HostId.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.drawable.clip-guid-list",
                ArtMeshUndo.class,
                "getClipGuidList",
                desc(List.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.drawable.invert-clipping-mask",
                ArtMeshUndo.class,
                "getInvertClippingMask",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-model.drawable-source.invert-clipping-mask",
                ArtMeshSource.class,
                "getInvertClippingMask",
                "()Z"));
        s.add(method(
                "cubism.editor-model.art-mesh-source.clip-guid-list",
                ArtMeshSource.class,
                "getClipGuidList",
                desc(List.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.art-mesh.culling",
                ArtMeshUndo.class,
                "getCulling",
                desc(Boolean.class)));
        s.add(method("cubism.editor-model.art-mesh-source.culling", ArtMeshSource.class, "getCulling", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.art-mesh.color-composition",
                ArtMeshUndo.class,
                "getColorComposition",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-model.art-mesh-source.color-composition",
                ArtMeshSource.class,
                "getColorComposition",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.art-mesh.user-data",
                ArtMeshUndo.class,
                "getUserData",
                desc(String.class)));
        s.add(method(
                "cubism.editor-model.art-mesh-source.user-data",
                ArtMeshSource.class,
                "getUserData",
                desc(String.class)));
        if (include5300) {
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.art-mesh.alpha-composition",
                    ArtMeshUndo.class,
                    "getAlphaComposition",
                    desc(TestEnum.class)));
            s.add(method(
                    "cubism.editor-model.art-mesh-source.alpha-composition",
                    ArtMeshSource.class,
                    "getAlphaComposition",
                    desc(TestEnum.class)));
        }

        // Alias
        if (include5300) {
            s.add(cls("cubism.editor-history.semantic.basic-data.alias.class", AliasUndo.class));
            s.add(cls("cubism.editor-model.alias-source.class", AliasSource.class));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.id",
                    AliasUndo.class,
                    "getId",
                    desc(HostId.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.clip-guid-list",
                    AliasUndo.class,
                    "getClipGuidList",
                    desc(List.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.reference-object-guid",
                    AliasUndo.class,
                    "getReferenceObjectGuid",
                    desc(HostGuid.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.use-offscreen",
                    AliasUndo.class,
                    "getUseOffscreen",
                    desc(Boolean.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.invert-clipping-mask",
                    AliasUndo.class,
                    "getInvertClippingMask",
                    desc(Boolean.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.color-composition",
                    AliasUndo.class,
                    "getColorComposition",
                    desc(TestEnum.class)));
            s.add(method(
                    "cubism.editor-history.semantic.basic-data.alias.alpha-composition",
                    AliasUndo.class,
                    "getAlphaComposition",
                    desc(TestEnum.class)));
            s.add(method(
                    "cubism.editor-model.alias-source.clip-guid-list",
                    AliasSource.class,
                    "getClipGuidList",
                    desc(List.class)));
            s.add(method(
                    "cubism.editor-model.alias-source.reference-object-guid",
                    AliasSource.class,
                    "getReferenceObjectGuid",
                    desc(HostGuid.class)));
            s.add(method(
                    "cubism.editor-model.alias-source.use-offscreen", AliasSource.class, "getUseOffscreen", "()Z"));
            s.add(method(
                    "cubism.editor-model.alias-source.invert-clipping-mask",
                    AliasSource.class,
                    "getInvertClippingMask",
                    "()Z"));
            s.add(method(
                    "cubism.editor-model.alias-source.color-composition",
                    AliasSource.class,
                    "getColorComposition",
                    desc(TestEnum.class)));
            s.add(method(
                    "cubism.editor-model.alias-source.alpha-composition",
                    AliasSource.class,
                    "getAlphaComposition",
                    desc(TestEnum.class)));
        }

        // Glue
        s.add(cls("cubism.editor-history.semantic.basic-data.glue.class", GlueUndo.class));
        s.add(cls("cubism.editor-model.glue-source.class", GlueSource.class));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-a",
                GlueUndo.class,
                "getTargetArtMeshA",
                desc(ArtMeshSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.glue.target-art-mesh-b",
                GlueUndo.class,
                "getTargetArtMeshB",
                desc(ArtMeshSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.glue.bind-vertex-uids",
                GlueUndo.class,
                "getBindVertexUids",
                "()[J"));
        s.add(method("cubism.editor-history.semantic.basic-data.glue.weights", GlueUndo.class, "getWeights", "()[F"));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.glue.editing",
                GlueUndo.class,
                "isEditing",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.glue.tab-pos-on-canvas",
                GlueUndo.class,
                "getTabPosOnCanvas",
                desc(HostVec2.class)));
        s.add(method(
                "cubism.editor-model.glue-source.target-art-mesh-a",
                GlueSource.class,
                "getTargetArtMeshA",
                desc(ArtMeshSource.class)));
        s.add(method(
                "cubism.editor-model.glue-source.target-art-mesh-b",
                GlueSource.class,
                "getTargetArtMeshB",
                desc(ArtMeshSource.class)));
        s.add(method(
                "cubism.editor-model.glue-source.bind-vertex-uids", GlueSource.class, "getBindVertexUids", "()[J"));
        s.add(method("cubism.editor-model.glue-source.weights", GlueSource.class, "getWeights", "()[F"));
        s.add(method("cubism.editor-model.glue-source.editing", GlueSource.class, "isEditing", "()Z"));
        s.add(method(
                "cubism.editor-model.glue-source.tab-pos-on-canvas",
                GlueSource.class,
                "getTabPosOnCanvas",
                desc(HostVec2.class)));

        // Rotation
        s.add(cls("cubism.editor-history.semantic.basic-data.rotation.class", RotationUndo.class));
        s.add(cls("cubism.editor-model.rotation-source.class", RotationSource.class));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.rotation.base-angle",
                RotationUndo.class,
                "getBaseAngle",
                desc(Float.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.rotation.use-bone-ui",
                RotationUndo.class,
                "getUseBoneUi_testImpl",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.rotation.handle-length-on-canvas",
                RotationUndo.class,
                "getHandleLengthOnCanvas",
                desc(Float.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.rotation.circle-radius-on-canvas",
                RotationUndo.class,
                "getCircleRadiusOnCanvas",
                desc(Float.class)));
        s.add(method("cubism.editor-model.rotation-source.base-angle", RotationSource.class, "getBaseAngle", "()F"));
        s.add(method(
                "cubism.editor-model.rotation-source.use-bone-ui",
                RotationSource.class,
                "getUseBoneUi_testImpl",
                "()Z"));
        s.add(method(
                "cubism.editor-model.rotation-source.handle-length-on-canvas",
                RotationSource.class,
                "getHandleLengthOnCanvas",
                "()F"));
        s.add(method(
                "cubism.editor-model.rotation-source.circle-radius-on-canvas",
                RotationSource.class,
                "getCircleRadiusOnCanvas",
                "()F"));

        // Warp
        s.add(cls("cubism.editor-history.semantic.basic-data.warp.class", WarpUndo.class));
        s.add(cls("cubism.editor-model.warp-source.class", WarpSource.class));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.warp.col", WarpUndo.class, "getCol", desc(Integer.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.warp.row", WarpUndo.class, "getRow", desc(Integer.class)));
        s.add(method(
                "cubism.editor-history.semantic.basic-data.warp.quad-transform",
                WarpUndo.class,
                "isQuadTransform",
                desc(Boolean.class)));
        s.add(method("cubism.editor-model.warp-source.col", WarpSource.class, "getCol", "()I"));
        s.add(method("cubism.editor-model.warp-source.row", WarpSource.class, "getRow", "()I"));
        s.add(method("cubism.editor-model.warp-source.quad-transform", WarpSource.class, "isQuadTransform", "()Z"));

        // Scene
        s.add(cls("cubism.editor-history.semantic.scene-basic-data.class", SceneUndo.class));
        s.add(cls("cubism.editor-model.scene-source.class", SceneSource.class));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.original",
                SceneUndo.class,
                "getOriginalData",
                desc(SceneSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.scene-name",
                SceneUndo.class,
                "getSceneName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.tag", SceneUndo.class, "getTag", desc(String.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.lock-marker",
                SceneUndo.class,
                "getLockMarker",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.lock-onion-skin-marker",
                SceneUndo.class,
                "getLockOnionSkinMarker",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.default-parameter-curve-type",
                SceneUndo.class,
                "getDefaultParameterCurveType",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.default-part-curve-type",
                SceneUndo.class,
                "getDefaultPartCurveType",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.fix-aspect",
                SceneUndo.class,
                "getFixAspect",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.target-version",
                SceneUndo.class,
                "getTargetVersion",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.export-motion-file",
                SceneUndo.class,
                "getExportMotionFile",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.canvas",
                SceneUndo.class,
                "getCanvas",
                desc(HostCanvas.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.marker",
                SceneUndo.class,
                "getMarker",
                desc(HashMap.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.onion-skin-marker",
                SceneUndo.class,
                "getOnionSkinMarker",
                desc(ArrayList.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.movie-info",
                SceneUndo.class,
                "getMovieInfo",
                desc(HostMovieInfo.class)));
        s.add(method(
                "cubism.editor-history.semantic.scene-basic-data.loop-motion-edit-assist",
                SceneUndo.class,
                "getLoopMotionEditAssist",
                desc(Boolean.class)));
        s.add(method("cubism.editor-model.scene-source.guid", SceneSource.class, "getGuid", desc(HostGuid.class)));
        s.add(method(
                "cubism.editor-model.scene-source.scene-name", SceneSource.class, "getSceneName", desc(String.class)));
        s.add(method("cubism.editor-model.scene-source.tag", SceneSource.class, "getTag", desc(String.class)));
        s.add(method("cubism.editor-model.scene-source.lock-marker", SceneSource.class, "getLockMarker", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.lock-onion-skin-marker",
                SceneSource.class,
                "getLockOnionSkinMarker",
                "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.default-curve-type",
                SceneSource.class,
                "getDefaultParameterCurveType",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-model.scene-source.default-part-curve-type",
                SceneSource.class,
                "getDefaultPartCurveType",
                desc(TestEnum.class)));
        s.add(method("cubism.editor-model.scene-source.fix-aspect", SceneSource.class, "getFixAspect", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.target-version",
                SceneSource.class,
                "getTargetVersion",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-model.scene-source.export-motion-file", SceneSource.class, "isExportMotionFile", "()Z"));
        s.add(method(
                "cubism.editor-model.scene-source.canvas", SceneSource.class, "getCanvas", desc(HostCanvas.class)));
        s.add(method("cubism.editor-model.scene-source.marker", SceneSource.class, "getMarker", desc(HashMap.class)));
        s.add(method(
                "cubism.editor-model.scene-source.onion-skin-marker",
                SceneSource.class,
                "getOnionSkinMarker",
                desc(ArrayList.class)));
        s.add(method(
                "cubism.editor-model.scene-source.movie-info",
                SceneSource.class,
                "getMovieInfo",
                desc(HostMovieInfo.class)));
        s.add(method(
                "cubism.editor-model.scene-source.loop-motion-edit-assist",
                SceneSource.class,
                "getLoopMotionEditAssist",
                "()Z"));
        s.add(method("cubism.editor-model.image-canvas.width", HostCanvas.class, "getPixelWidth", "()I"));
        s.add(method("cubism.editor-model.image-canvas.height", HostCanvas.class, "getPixelHeight", "()I"));
        s.add(method(
                "cubism.editor-model.image-canvas.background",
                HostCanvas.class,
                "getBackground",
                desc(HostColor.class)));
        s.add(method("cubism.editor-model.movie-info.width", HostMovieInfo.class, "getWidth", "()I"));
        s.add(method("cubism.editor-model.movie-info.height", HostMovieInfo.class, "getHeight", "()I"));
        s.add(method("cubism.editor-model.movie-info.fps", HostMovieInfo.class, "getFps", "()D"));
        s.add(method("cubism.editor-model.movie-info.duration", HostMovieInfo.class, "getDuration", "()I"));
        s.add(method("cubism.editor-model.movie-info.start-frame", HostMovieInfo.class, "getStartFrame", "()I"));
        s.add(method("cubism.editor-model.movie-info.loop-motion", HostMovieInfo.class, "isLoopMotion", "()Z"));
        s.add(method(
                "cubism.editor-model.movie-info.workspace-start", HostMovieInfo.class, "getWorkspaceStart", "()I"));
        s.add(method("cubism.editor-model.movie-info.workspace-end", HostMovieInfo.class, "getWorkspaceEnd", "()I"));

        // Track + SoundTrack
        s.add(cls("cubism.editor-history.semantic.track-basic-data.class", TrackUndo.class));
        s.add(cls("cubism.editor-model.track-source.class", SoundTrackSource.class));
        s.add(cls("cubism.editor-model.sound-track.class", SoundTrackSource.class));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.original",
                TrackUndo.class,
                "getOriginalData",
                desc(SoundTrackSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.name",
                TrackUndo.class,
                "getName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.start",
                TrackUndo.class,
                "getStart",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.internal-offset",
                TrackUndo.class,
                "getInternalOffset",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.duration",
                TrackUndo.class,
                "getDuration",
                desc(Integer.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.editable",
                TrackUndo.class,
                "getEditable",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.visible",
                TrackUndo.class,
                "getVisible",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.mute",
                TrackUndo.class,
                "getMute",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.guide",
                TrackUndo.class,
                "isGuide",
                desc(Boolean.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.user-data",
                TrackUndo.class,
                "getUserData",
                desc(HashMap.class)));
        s.add(method(
                "cubism.editor-history.semantic.track-basic-data.start-frame",
                TrackUndo.class,
                "getStartFrame",
                desc(Integer.class)));
        s.add(method("cubism.editor-model.track-source.guid", SoundTrackSource.class, "getGuid", desc(HostGuid.class)));
        s.add(method("cubism.editor-model.track-source.name", SoundTrackSource.class, "getName", desc(String.class)));
        s.add(method("cubism.editor-model.track-source.start", SoundTrackSource.class, "getStart", "()I"));
        s.add(method(
                "cubism.editor-model.track-source.internal-offset",
                SoundTrackSource.class,
                "getInternalOffset",
                "()I"));
        s.add(method("cubism.editor-model.track-source.duration", SoundTrackSource.class, "getDuration", "()I"));
        s.add(method("cubism.editor-model.track-source.editable", SoundTrackSource.class, "getEditable", "()Z"));
        s.add(method("cubism.editor-model.track-source.visible", SoundTrackSource.class, "getVisible", "()Z"));
        s.add(method("cubism.editor-model.track-source.mute", SoundTrackSource.class, "getMute", "()Z"));
        s.add(method("cubism.editor-model.track-source.guide", SoundTrackSource.class, "isGuide", "()Z"));
        s.add(method(
                "cubism.editor-model.track-source.user-data",
                SoundTrackSource.class,
                "getUserData",
                desc(HashMap.class)));
        s.add(method("cubism.editor-model.sound-track.start-frame", SoundTrackSource.class, "getStartFrame", "()I"));

        // ArtPathBrush
        s.add(cls("cubism.editor-history.semantic.art-path-brush-undo.class", BrushUndo.class));
        s.add(cls("cubism.editor-model.art-path-brush.class", BrushSource.class));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.original",
                BrushUndo.class,
                "getOriginalData",
                desc(BrushSource.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.id", BrushUndo.class, "getId", desc(HostId.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.name",
                BrushUndo.class,
                "getName",
                desc(String.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.drawing-curve-type",
                BrushUndo.class,
                "getDrawingCurveType",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.width-coefficient",
                BrushUndo.class,
                "getWidthCoefficient",
                desc(Float.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.texture-uv-data",
                BrushUndo.class,
                "getTextureUvData",
                desc(HostTextureUv.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.fix-width-data",
                BrushUndo.class,
                "getFixWidthData",
                desc(HostFixWidth.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.sprite-data",
                BrushUndo.class,
                "getSpriteData",
                desc(HostSprite.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-undo.texture-input",
                BrushUndo.class,
                "getTextureInput",
                desc(HostTextureInput.class)));
        s.add(method("cubism.editor-model.art-path-brush.id", BrushSource.class, "getId", desc(HostId.class)));
        s.add(method("cubism.editor-model.art-path-brush.guid", BrushSource.class, "getGuid", desc(HostGuid.class)));
        s.add(method("cubism.editor-model.art-path-brush.name", BrushSource.class, "getName", desc(String.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.drawing-curve-type",
                BrushSource.class,
                "getDrawingCurveType",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.width-coefficient",
                BrushSource.class,
                "getWidthCoefficient",
                "()F"));
        s.add(method(
                "cubism.editor-model.art-path-brush.texture-uv-data",
                BrushSource.class,
                "getTextureUvData",
                desc(HostTextureUv.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.fix-width-data",
                BrushSource.class,
                "getFixWidthData",
                desc(HostFixWidth.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.sprite-data",
                BrushSource.class,
                "getSpriteData",
                desc(HostSprite.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.texture-input",
                BrushSource.class,
                "getTextureInput",
                desc(HostTextureInput.class)));
        s.add(method(
                "cubism.editor-model.art-path-texture-uv-data.in-start", HostTextureUv.class, "getInStart", "()F"));
        s.add(method(
                "cubism.editor-model.art-path-texture-uv-data.repeat-start",
                HostTextureUv.class,
                "getRepeatStart",
                "()F"));
        s.add(method(
                "cubism.editor-model.art-path-texture-uv-data.repeat-end", HostTextureUv.class, "getRepeatEnd", "()F"));
        s.add(method("cubism.editor-model.art-path-texture-uv-data.out-end", HostTextureUv.class, "getOutEnd", "()F"));
        s.add(method("cubism.editor-model.art-path-texture-uv-data.up", HostTextureUv.class, "getUp", "()F"));
        s.add(method(
                "cubism.editor-model.art-path-texture-uv-data.up-inter", HostTextureUv.class, "getUpInter", "()F"));
        s.add(method("cubism.editor-model.art-path-texture-uv-data.center", HostTextureUv.class, "getCenter", "()F"));
        s.add(method(
                "cubism.editor-model.art-path-texture-uv-data.down-inter", HostTextureUv.class, "getDownInter", "()F"));
        s.add(method("cubism.editor-model.art-path-texture-uv-data.down", HostTextureUv.class, "getDown", "()F"));
        s.add(method(
                "cubism.editor-model.art-path-fix-width-data.up-fixed-width",
                HostFixWidth.class,
                "getUpFixedWidth",
                "()F"));
        s.add(method(
                "cubism.editor-model.art-path-fix-width-data.down-fixed-width",
                HostFixWidth.class,
                "getDownFixedWidth",
                "()F"));
        s.add(method("cubism.editor-model.art-path-sprite-data.density", HostSprite.class, "getDensity", "()F"));
        s.add(method(
                "cubism.editor-model.art-path-sprite-data.use-texture-magnification",
                HostSprite.class,
                "getUseTextureMagnification",
                "()F"));
        s.add(method(
                "cubism.editor-model.art-path-sprite-data.atlas-size-info",
                HostSprite.class,
                "getAtlasSizeInfo",
                "()[I"));
        s.add(method(
                "cubism.editor-model.art-path-sprite-data.atlas-uv-info", HostSprite.class, "getAtlasUvInfo", "()[F"));
        s.add(method(
                "cubism.editor-model.art-path-brush-texture-input.texture-state",
                HostTextureInput.class,
                "getTextureState",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush-texture-input.color-composition",
                HostTextureInput.class,
                "getColorComposition",
                desc(TestEnum.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush-texture-input.inputs",
                HostTextureInput.class,
                "get_textureInputs",
                desc(List.class)));

        return TestVerifiedResolvers.create(
                include5300 ? "5.3.05" : "5.0.00",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                s,
                BasicDataUndoDecoderExtendedFieldsTest.class.getClassLoader());
    }

    enum TestEnum {
        RED,
        BLUE,
        NORMAL,
        MULTIPLY,
        ATOP,
        OVER,
        TEXTURE_ATLAS,
        NO_TEXTURE_ATLAS,
        UV_MANAGED
    }

    public static final class SimpleEntry {
        final Object source;
        final Object undo;
        final Object redo;

        SimpleEntry(final Object source, final Object undo, final Object redo) {
            this.source = source;
            this.undo = undo;
            this.redo = redo;
        }
    }

    public static final class HostId {
        private final String s;

        HostId(final String s) {
            this.s = s;
        }

        public String getString() {
            return s;
        }
    }

    public static final class HostGuid {
        private final String s;

        HostGuid(final String s) {
            this.s = s;
        }

        public String getString() {
            return s;
        }
    }

    public static final class HostColor {
        private final float r, g, b, a;

        HostColor(final float r, final float g, final float b, final float a) {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        public float getRed() {
            return r;
        }

        public float getGreen() {
            return g;
        }

        public float getBlue() {
            return b;
        }

        public float getAlpha() {
            return a;
        }
    }

    public static final class HostLabelColor {
        private final TestEnum type;
        private final HostColor color;
        private final HostColor custom;

        HostLabelColor(final TestEnum type, final HostColor color, final HostColor custom) {
            this.type = type;
            this.color = color;
            this.custom = custom;
        }

        public TestEnum getLabelType() {
            return type;
        }

        public HostColor getColor() {
            return color;
        }

        public HostColor getCustomizedColor() {
            return custom;
        }
    }

    public static final class HostVec2 {
        private final float x, y;

        HostVec2(final float x, final float y) {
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

    public static class BaseSource {
        HostId id;
        String localName;
        boolean visible = true;
        boolean locked = false;
        HostGuid targetDeformerGuid;
        boolean lockedInHierarchy = false;
        HostLabelColor labelColor;

        BaseSource(final HostId id, final String localName) {
            this.id = id;
            this.localName = localName;
        }

        public HostId getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isVisible() {
            return visible;
        }

        public boolean isLocked() {
            return locked;
        }

        public HostGuid getTargetDeformerGuid() {
            return targetDeformerGuid;
        }

        public boolean isLockedInHierarchy() {
            return lockedInHierarchy;
        }

        public HostLabelColor getLabelColor() {
            return labelColor;
        }
    }

    public static class BaseUndo {
        final BaseSource originalData;
        String localName;
        Boolean visible;
        Boolean locked;
        HostGuid targetDeformerGuid;
        Boolean lockedInHierarchy;
        HostLabelColor labelColor;

        BaseUndo(final BaseSource src) {
            this.originalData = src;
            this.localName = src.localName;
            this.visible = src.visible;
            this.locked = src.locked;
            this.targetDeformerGuid = src.targetDeformerGuid;
            this.lockedInHierarchy = src.lockedInHierarchy;
            this.labelColor = src.labelColor;
        }

        public BaseSource getOriginalData() {
            return originalData;
        }

        public String getLocalName() {
            return localName;
        }

        public Boolean getVisible() {
            return visible;
        }

        public Boolean getLocked() {
            return locked;
        }

        public HostGuid getTargetDeformerGuid() {
            return targetDeformerGuid;
        }

        public Boolean get_isLockedInHierarchy() {
            return lockedInHierarchy;
        }

        public HostLabelColor getLabelColor() {
            return labelColor;
        }
    }

    public static final class PartSource extends BaseSource {
        boolean enableDrawOrderGroup;
        int defaultOrder;
        boolean sketch;
        HostColor partsEditColor;
        boolean useOffscreen;
        List<HostGuid> clipGuidList = List.of();
        boolean invertClippingMask;
        TestEnum colorComposition = TestEnum.NORMAL;
        TestEnum alphaComposition = TestEnum.OVER;

        PartSource(final HostId id, final String name, final boolean visible, final boolean locked) {
            super(id, name);
            this.visible = visible;
            this.locked = locked;
        }

        @Override
        public HostId getId() {
            return super.getId();
        }

        public boolean getEnableDrawOrderGroup() {
            return enableDrawOrderGroup;
        }

        public int getDefaultOrder_forEditor() {
            return defaultOrder;
        }

        public boolean isSketch() {
            return sketch;
        }

        public HostColor getPartsEditColor() {
            return partsEditColor;
        }

        public boolean getUseOffscreen() {
            return useOffscreen;
        }

        public List<HostGuid> getClipGuidList() {
            return clipGuidList;
        }

        public boolean getInvertClippingMask() {
            return invertClippingMask;
        }

        public TestEnum getColorComposition() {
            return colorComposition;
        }

        public TestEnum getAlphaComposition() {
            return alphaComposition;
        }
    }

    public static final class PartUndo extends BaseUndo {
        HostId id;
        Boolean enableDrawOrderGroup;
        Integer defaultOrder;
        Boolean sketch;
        HostColor partsEditColor;
        Boolean useOffscreen;
        List<HostGuid> clipGuidList;
        Boolean invertClippingMask;
        TestEnum colorComposition;
        TestEnum colorOverlap;

        PartUndo(final PartSource src) {
            super(src);
            this.id = src.id;
            this.enableDrawOrderGroup = src.enableDrawOrderGroup;
            this.defaultOrder = src.defaultOrder;
            this.sketch = src.sketch;
            this.partsEditColor = src.partsEditColor;
            this.useOffscreen = src.useOffscreen;
            this.clipGuidList = src.clipGuidList;
            this.invertClippingMask = src.invertClippingMask;
            this.colorComposition = src.colorComposition;
            this.colorOverlap = src.alphaComposition;
        }

        public HostId getId() {
            return id;
        }

        public Boolean getEnableDrawOrderGroup() {
            return enableDrawOrderGroup;
        }

        public Integer getDefaultOrder_forEditor() {
            return defaultOrder;
        }

        public Boolean isSketch() {
            return sketch;
        }

        public HostColor getPartsEditColor() {
            return partsEditColor;
        }

        public Boolean getUseOffscreen() {
            return useOffscreen;
        }

        public List<HostGuid> getClipGuidList() {
            return clipGuidList;
        }

        public Boolean getInvertClippingMask() {
            return invertClippingMask;
        }

        public TestEnum getColorComposition() {
            return colorComposition;
        }

        public TestEnum getColorOverlap() {
            return colorOverlap;
        }
    }

    public static final class ArtMeshSource extends BaseSource {
        boolean culling;
        boolean invertClippingMask;
        List<HostGuid> clipGuidList = List.of();
        TestEnum colorComposition = TestEnum.NORMAL;
        TestEnum alphaComposition = TestEnum.OVER;
        String userData = "";

        ArtMeshSource(final HostId id, final String name) {
            super(id, name);
        }

        public boolean getCulling() {
            return culling;
        }

        public boolean getInvertClippingMask() {
            return invertClippingMask;
        }

        public List<HostGuid> getClipGuidList() {
            return clipGuidList;
        }

        public TestEnum getColorComposition() {
            return colorComposition;
        }

        public TestEnum getAlphaComposition() {
            return alphaComposition;
        }

        public String getUserData() {
            return userData;
        }
    }

    public static final class ArtMeshUndo extends BaseUndo {
        HostId id;
        Boolean culling;
        Boolean invertClippingMask;
        List<HostGuid> clipGuidList;
        TestEnum colorComposition;
        TestEnum alphaComposition;
        String userData;

        ArtMeshUndo(final ArtMeshSource src) {
            super(src);
            this.id = src.id;
            this.culling = src.culling;
            this.invertClippingMask = src.invertClippingMask;
            this.clipGuidList = src.clipGuidList;
            this.colorComposition = src.colorComposition;
            this.alphaComposition = src.alphaComposition;
            this.userData = src.userData;
        }

        public HostId getId() {
            return id;
        }

        public Boolean getCulling() {
            return culling;
        }

        public Boolean getInvertClippingMask() {
            return invertClippingMask;
        }

        public List<HostGuid> getClipGuidList() {
            return clipGuidList;
        }

        public TestEnum getColorComposition() {
            return colorComposition;
        }

        public TestEnum getAlphaComposition() {
            return alphaComposition;
        }

        public String getUserData() {
            return userData;
        }
    }

    public static final class AliasSource extends BaseSource {
        HostGuid refGuid = new HostGuid("ref-1");
        boolean useOffscreen;
        boolean invertClippingMask;
        List<HostGuid> clipGuidList = List.of();
        TestEnum colorComposition = TestEnum.NORMAL;
        TestEnum alphaComposition = TestEnum.OVER;

        AliasSource(final HostId id, final String name) {
            super(id, name);
        }

        public HostGuid getReferenceObjectGuid() {
            return refGuid;
        }

        public boolean getUseOffscreen() {
            return useOffscreen;
        }

        public boolean getInvertClippingMask() {
            return invertClippingMask;
        }

        public List<HostGuid> getClipGuidList() {
            return clipGuidList;
        }

        public TestEnum getColorComposition() {
            return colorComposition;
        }

        public TestEnum getAlphaComposition() {
            return alphaComposition;
        }
    }

    public static final class AliasUndo extends BaseUndo {
        HostId id;
        HostGuid refGuid;
        Boolean useOffscreen;
        Boolean invertClippingMask;
        List<HostGuid> clipGuidList;
        TestEnum colorComposition;
        TestEnum alphaComposition;

        AliasUndo(final AliasSource src) {
            super(src);
            this.id = src.id;
            this.refGuid = src.refGuid;
            this.useOffscreen = src.useOffscreen;
            this.invertClippingMask = src.invertClippingMask;
            this.clipGuidList = src.clipGuidList;
            this.colorComposition = src.colorComposition;
            this.alphaComposition = src.alphaComposition;
        }

        public HostId getId() {
            return id;
        }

        public HostGuid getReferenceObjectGuid() {
            return refGuid;
        }

        public Boolean getUseOffscreen() {
            return useOffscreen;
        }

        public Boolean getInvertClippingMask() {
            return invertClippingMask;
        }

        public List<HostGuid> getClipGuidList() {
            return clipGuidList;
        }

        public TestEnum getColorComposition() {
            return colorComposition;
        }

        public TestEnum getAlphaComposition() {
            return alphaComposition;
        }
    }

    public static final class GlueSource extends BaseSource {
        ArtMeshSource targetA;
        ArtMeshSource targetB;
        long[] bindVertexUids = new long[0];
        float[] weights = new float[0];
        boolean editing;
        HostVec2 tabPos = new HostVec2(0f, 0f);

        GlueSource(final HostId id, final String name) {
            super(id, name);
        }

        public ArtMeshSource getTargetArtMeshA() {
            return targetA;
        }

        public ArtMeshSource getTargetArtMeshB() {
            return targetB;
        }

        public long[] getBindVertexUids() {
            return bindVertexUids;
        }

        public float[] getWeights() {
            return weights;
        }

        public boolean isEditing() {
            return editing;
        }

        public HostVec2 getTabPosOnCanvas() {
            return tabPos;
        }
    }

    public static final class GlueUndo extends BaseUndo {
        ArtMeshSource targetA;
        ArtMeshSource targetB;
        long[] bindVertexUids;
        float[] weights;
        Boolean editing;
        HostVec2 tabPos;

        GlueUndo(final GlueSource src) {
            super(src);
            this.targetA = src.targetA;
            this.targetB = src.targetB;
            this.bindVertexUids = src.bindVertexUids;
            this.weights = src.weights;
            this.editing = src.editing;
            this.tabPos = src.tabPos;
        }

        public ArtMeshSource getTargetArtMeshA() {
            return targetA;
        }

        public ArtMeshSource getTargetArtMeshB() {
            return targetB;
        }

        public long[] getBindVertexUids() {
            return bindVertexUids;
        }

        public float[] getWeights() {
            return weights;
        }

        public Boolean isEditing() {
            return editing;
        }

        public HostVec2 getTabPosOnCanvas() {
            return tabPos;
        }
    }

    public static final class RotationSource extends BaseSource {
        float baseAngle;
        boolean useBoneUi;
        float handleLength;
        float circleRadius;

        RotationSource(final HostId id, final String name) {
            super(id, name);
        }

        public float getBaseAngle() {
            return baseAngle;
        }

        public boolean getUseBoneUi_testImpl() {
            return useBoneUi;
        }

        public float getHandleLengthOnCanvas() {
            return handleLength;
        }

        public float getCircleRadiusOnCanvas() {
            return circleRadius;
        }
    }

    public static final class RotationUndo extends BaseUndo {
        Float baseAngle;
        Boolean useBoneUi;
        Float handleLength;
        Float circleRadius;

        RotationUndo(final RotationSource src) {
            super(src);
            this.baseAngle = src.baseAngle;
            this.useBoneUi = src.useBoneUi;
            this.handleLength = src.handleLength;
            this.circleRadius = src.circleRadius;
        }

        public Float getBaseAngle() {
            return baseAngle;
        }

        public Boolean getUseBoneUi_testImpl() {
            return useBoneUi;
        }

        public Float getHandleLengthOnCanvas() {
            return handleLength;
        }

        public Float getCircleRadiusOnCanvas() {
            return circleRadius;
        }
    }

    public static final class WarpSource extends BaseSource {
        int col;
        int row;
        boolean quadTransform;

        WarpSource(final HostId id, final String name, final int col, final int row, final boolean quadTransform) {
            super(id, name);
            this.col = col;
            this.row = row;
            this.quadTransform = quadTransform;
        }

        public int getCol() {
            return col;
        }

        public int getRow() {
            return row;
        }

        public boolean isQuadTransform() {
            return quadTransform;
        }
    }

    public static final class WarpUndo extends BaseUndo {
        Integer col;
        Integer row;
        Boolean quadTransform;

        WarpUndo(final WarpSource src) {
            super(src);
            this.col = src.col;
            this.row = src.row;
            this.quadTransform = src.quadTransform;
        }

        public Integer getCol() {
            return col;
        }

        public Integer getRow() {
            return row;
        }

        public Boolean isQuadTransform() {
            return quadTransform;
        }
    }

    public static final class HostCanvas {
        private final int w, h;
        private final HostColor bg;

        HostCanvas(final int w, final int h, final HostColor bg) {
            this.w = w;
            this.h = h;
            this.bg = bg;
        }

        public int getPixelWidth() {
            return w;
        }

        public int getPixelHeight() {
            return h;
        }

        public HostColor getBackground() {
            return bg;
        }
    }

    public static final class HostMovieInfo {
        private final int w, h, duration, startFrame, wsStart, wsEnd;
        private final double fps;
        private final boolean loop;

        HostMovieInfo(
                final int w,
                final int h,
                final double fps,
                final int duration,
                final int startFrame,
                final boolean loop,
                final int wsStart,
                final int wsEnd) {
            this.w = w;
            this.h = h;
            this.fps = fps;
            this.duration = duration;
            this.startFrame = startFrame;
            this.loop = loop;
            this.wsStart = wsStart;
            this.wsEnd = wsEnd;
        }

        public int getWidth() {
            return w;
        }

        public int getHeight() {
            return h;
        }

        public double getFps() {
            return fps;
        }

        public int getDuration() {
            return duration;
        }

        public int getStartFrame() {
            return startFrame;
        }

        public boolean isLoopMotion() {
            return loop;
        }

        public int getWorkspaceStart() {
            return wsStart;
        }

        public int getWorkspaceEnd() {
            return wsEnd;
        }
    }

    public static final class SceneSource {
        final HostGuid guid;
        String sceneName;
        String tag = "";
        boolean lockMarker;
        boolean lockOnionSkinMarker;
        TestEnum paramCurve = TestEnum.NORMAL;
        TestEnum partCurve = TestEnum.NORMAL;
        boolean fixAspect;
        TestEnum targetVersion = TestEnum.NORMAL;
        boolean exportMotionFile;
        HostCanvas canvas;
        HashMap<Integer, String> marker = new HashMap<>();
        ArrayList<Integer> onionSkinMarker = new ArrayList<>();
        HostMovieInfo movieInfo;
        boolean loopMotionEditAssist;

        SceneSource(final HostGuid guid, final String name) {
            this.guid = guid;
            this.sceneName = name;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getSceneName() {
            return sceneName;
        }

        public String getTag() {
            return tag;
        }

        public boolean getLockMarker() {
            return lockMarker;
        }

        public boolean getLockOnionSkinMarker() {
            return lockOnionSkinMarker;
        }

        public TestEnum getDefaultParameterCurveType() {
            return paramCurve;
        }

        public TestEnum getDefaultPartCurveType() {
            return partCurve;
        }

        public boolean getFixAspect() {
            return fixAspect;
        }

        public TestEnum getTargetVersion() {
            return targetVersion;
        }

        public boolean isExportMotionFile() {
            return exportMotionFile;
        }

        public HostCanvas getCanvas() {
            return canvas;
        }

        public HashMap<Integer, String> getMarker() {
            return marker;
        }

        public ArrayList<Integer> getOnionSkinMarker() {
            return onionSkinMarker;
        }

        public HostMovieInfo getMovieInfo() {
            return movieInfo;
        }

        public boolean getLoopMotionEditAssist() {
            return loopMotionEditAssist;
        }
    }

    public static final class SceneUndo {
        final SceneSource originalData;
        String sceneName;
        String tag;
        Boolean lockMarker;
        Boolean lockOnionSkinMarker;
        TestEnum paramCurve;
        TestEnum partCurve;
        Boolean fixAspect;
        TestEnum targetVersion;
        Boolean exportMotionFile;
        HostCanvas canvas;
        HashMap<Integer, String> marker;
        ArrayList<Integer> onionSkinMarker;
        HostMovieInfo movieInfo;
        Boolean loopMotionEditAssist;

        SceneUndo(final SceneSource src) {
            this.originalData = src;
            this.sceneName = src.sceneName;
            this.tag = src.tag;
            this.lockMarker = src.lockMarker;
            this.lockOnionSkinMarker = src.lockOnionSkinMarker;
            this.paramCurve = src.paramCurve;
            this.partCurve = src.partCurve;
            this.fixAspect = src.fixAspect;
            this.targetVersion = src.targetVersion;
            this.exportMotionFile = src.exportMotionFile;
            this.canvas = src.canvas;
            this.marker = src.marker;
            this.onionSkinMarker = src.onionSkinMarker;
            this.movieInfo = src.movieInfo;
            this.loopMotionEditAssist = src.loopMotionEditAssist;
        }

        public SceneSource getOriginalData() {
            return originalData;
        }

        public String getSceneName() {
            return sceneName;
        }

        public String getTag() {
            return tag;
        }

        public Boolean getLockMarker() {
            return lockMarker;
        }

        public Boolean getLockOnionSkinMarker() {
            return lockOnionSkinMarker;
        }

        public TestEnum getDefaultParameterCurveType() {
            return paramCurve;
        }

        public TestEnum getDefaultPartCurveType() {
            return partCurve;
        }

        public Boolean getFixAspect() {
            return fixAspect;
        }

        public TestEnum getTargetVersion() {
            return targetVersion;
        }

        public Boolean getExportMotionFile() {
            return exportMotionFile;
        }

        public HostCanvas getCanvas() {
            return canvas;
        }

        public HashMap<Integer, String> getMarker() {
            return marker;
        }

        public ArrayList<Integer> getOnionSkinMarker() {
            return onionSkinMarker;
        }

        public HostMovieInfo getMovieInfo() {
            return movieInfo;
        }

        public Boolean getLoopMotionEditAssist() {
            return loopMotionEditAssist;
        }
    }

    public static final class SoundTrackSource {
        final HostGuid guid;
        String name;
        int start;
        int internalOffset;
        int duration = 100;
        boolean editable = true;
        boolean visible = true;
        boolean mute;
        boolean guide;
        HashMap<Integer, String> userData = new HashMap<>();
        int startFrame;

        SoundTrackSource(final HostGuid guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public int getStart() {
            return start;
        }

        public int getInternalOffset() {
            return internalOffset;
        }

        public int getDuration() {
            return duration;
        }

        public boolean getEditable() {
            return editable;
        }

        public boolean getVisible() {
            return visible;
        }

        public boolean getMute() {
            return mute;
        }

        public boolean isGuide() {
            return guide;
        }

        public HashMap<Integer, String> getUserData() {
            return userData;
        }

        public int getStartFrame() {
            return startFrame;
        }
    }

    public static final class TrackUndo {
        final SoundTrackSource originalData;
        String name;
        Integer start;
        Integer internalOffset;
        Integer duration;
        Boolean editable;
        Boolean visible;
        Boolean mute;
        Boolean guide;
        HashMap<Integer, String> userData;
        Integer startFrame;

        TrackUndo(final SoundTrackSource src) {
            this.originalData = src;
            this.name = src.name;
            this.start = src.start;
            this.internalOffset = src.internalOffset;
            this.duration = src.duration;
            this.editable = src.editable;
            this.visible = src.visible;
            this.mute = src.mute;
            this.guide = src.guide;
            this.userData = src.userData;
            this.startFrame = src.startFrame;
        }

        public SoundTrackSource getOriginalData() {
            return originalData;
        }

        public String getName() {
            return name;
        }

        public Integer getStart() {
            return start;
        }

        public Integer getInternalOffset() {
            return internalOffset;
        }

        public Integer getDuration() {
            return duration;
        }

        public Boolean getEditable() {
            return editable;
        }

        public Boolean getVisible() {
            return visible;
        }

        public Boolean getMute() {
            return mute;
        }

        public Boolean isGuide() {
            return guide;
        }

        public HashMap<Integer, String> getUserData() {
            return userData;
        }

        public Integer getStartFrame() {
            return startFrame;
        }
    }

    public static final class HostTextureUv {
        private final float inStart, repStart, repEnd, outEnd, up, upInter, center, downInter, down;

        HostTextureUv(
                final float inStart,
                final float repStart,
                final float repEnd,
                final float outEnd,
                final float up,
                final float upInter,
                final float center,
                final float downInter,
                final float down) {
            this.inStart = inStart;
            this.repStart = repStart;
            this.repEnd = repEnd;
            this.outEnd = outEnd;
            this.up = up;
            this.upInter = upInter;
            this.center = center;
            this.downInter = downInter;
            this.down = down;
        }

        public float getInStart() {
            return inStart;
        }

        public float getRepeatStart() {
            return repStart;
        }

        public float getRepeatEnd() {
            return repEnd;
        }

        public float getOutEnd() {
            return outEnd;
        }

        public float getUp() {
            return up;
        }

        public float getUpInter() {
            return upInter;
        }

        public float getCenter() {
            return center;
        }

        public float getDownInter() {
            return downInter;
        }

        public float getDown() {
            return down;
        }
    }

    public static final class HostFixWidth {
        private final float up, down;

        HostFixWidth(final float up, final float down) {
            this.up = up;
            this.down = down;
        }

        public float getUpFixedWidth() {
            return up;
        }

        public float getDownFixedWidth() {
            return down;
        }
    }

    public static final class HostSprite {
        private final float density, mag;
        private final int[] size;
        private final float[] uv;

        HostSprite(final float density, final float mag, final int[] size, final float[] uv) {
            this.density = density;
            this.mag = mag;
            this.size = size;
            this.uv = uv;
        }

        public float getDensity() {
            return density;
        }

        public float getUseTextureMagnification() {
            return mag;
        }

        public int[] getAtlasSizeInfo() {
            return size;
        }

        public float[] getAtlasUvInfo() {
            return uv;
        }
    }

    public static final class HostTextureInput {
        private final TestEnum state;
        private final TestEnum color;
        private final List<String> inputs;

        HostTextureInput(final TestEnum state, final TestEnum color, final List<String> inputs) {
            this.state = state;
            this.color = color;
            this.inputs = inputs;
        }

        public TestEnum getTextureState() {
            return state;
        }

        public TestEnum getColorComposition() {
            return color;
        }

        public List<String> get_textureInputs() {
            return inputs;
        }
    }

    public static final class BrushSource {
        HostId id;
        final HostGuid guid;
        String name;
        TestEnum drawingCurveType = TestEnum.UV_MANAGED;
        float widthCoefficient = 1.0f;
        HostTextureUv textureUvData;
        HostFixWidth fixWidthData;
        HostSprite spriteData;
        HostTextureInput textureInput;

        BrushSource(final HostId id, final HostGuid guid, final String name) {
            this.id = id;
            this.guid = guid;
            this.name = name;
        }

        public HostId getId() {
            return id;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public TestEnum getDrawingCurveType() {
            return drawingCurveType;
        }

        public float getWidthCoefficient() {
            return widthCoefficient;
        }

        public HostTextureUv getTextureUvData() {
            return textureUvData;
        }

        public HostFixWidth getFixWidthData() {
            return fixWidthData;
        }

        public HostSprite getSpriteData() {
            return spriteData;
        }

        public HostTextureInput getTextureInput() {
            return textureInput;
        }
    }

    public static final class BrushUndo {
        final BrushSource originalData;
        HostId id;
        String name;
        TestEnum drawingCurveType;
        Float widthCoefficient;
        HostTextureUv textureUvData;
        HostFixWidth fixWidthData;
        HostSprite spriteData;
        HostTextureInput textureInput;

        BrushUndo(final BrushSource src) {
            this.originalData = src;
            this.id = src.id;
            this.name = src.name;
            this.drawingCurveType = src.drawingCurveType;
            this.widthCoefficient = src.widthCoefficient;
            this.textureUvData = src.textureUvData;
            this.fixWidthData = src.fixWidthData;
            this.spriteData = src.spriteData;
            this.textureInput = src.textureInput;
        }

        public BrushSource getOriginalData() {
            return originalData;
        }

        public HostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public TestEnum getDrawingCurveType() {
            return drawingCurveType;
        }

        public Float getWidthCoefficient() {
            return widthCoefficient;
        }

        public HostTextureUv getTextureUvData() {
            return textureUvData;
        }

        public HostFixWidth getFixWidthData() {
            return fixWidthData;
        }

        public HostSprite getSpriteData() {
            return spriteData;
        }

        public HostTextureInput getTextureInput() {
            return textureInput;
        }
    }
}
