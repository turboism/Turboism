package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies the expanded semantic history decoders, polymorphic {@code Undo_AddOrRemove} fallback,
 * safe {@link GenericUndoableDecoder} handling of lambda/empty/unknown undoables, and version-ranged
 * verification coverage across Cubism 5.0.00–5.3.05.
 */
class ExpandedHistoryDecodersTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void allFifteenExpandedAddOrRemoveSubclassesDecodeWithExpectedOperationAndTarget() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        assertAddOrRemove(
                registry,
                resolver,
                new TextureAtlasAddOrRemove(true, new TextureAtlasDouble("AtlasMain")),
                HistoryChange.Operation.ADD,
                "TEXTURE_ATLAS",
                "AtlasMain");
        assertAddOrRemove(
                registry,
                resolver,
                new ModelImageAddOrRemove(false, new ModelImageDouble("Layer01")),
                HistoryChange.Operation.REMOVE,
                "MODEL_IMAGE",
                "Layer01");
        assertAddOrRemove(
                registry,
                resolver,
                new ModelImageGroupAddOrRemove(true, new ModelImageGroupDouble("PSDGroup")),
                HistoryChange.Operation.ADD,
                "MODEL_IMAGE_GROUP",
                "PSDGroup");
        assertAddOrRemove(
                registry,
                resolver,
                new RawImageAddOrRemove(true, new LayeredImageDouble("raw-1", "RawBase")),
                HistoryChange.Operation.ADD,
                "RAW_IMAGE",
                "raw-1");
        assertAddOrRemove(
                registry,
                resolver,
                new RawImageWrapperAddOrRemove(
                        false, new LayeredImageWrapperDouble(new LayeredImageDouble("wrap-1", "RawWrap"))),
                HistoryChange.Operation.REMOVE,
                "RAW_IMAGE_WRAPPER",
                "wrap-1");
        assertAddOrRemove(
                registry,
                resolver,
                new ChildLayerAddOrRemove(true, new LayerEntryDouble("layer-1", "HeadLayer")),
                HistoryChange.Operation.ADD,
                "CHILD_LAYER",
                "layer-1");
        assertAddOrRemove(
                registry,
                resolver,
                new LayerInputAddOrRemove(true, new GuidDouble("layer-in-1")),
                HistoryChange.Operation.ADD,
                "LAYER_INPUT",
                "layer-in-1");
        assertAddOrRemove(
                registry,
                resolver,
                new ModelImageInputAddOrRemove(false, new ModelImageDouble("InputImg")),
                HistoryChange.Operation.REMOVE,
                "MODEL_IMAGE_INPUT",
                "InputImg");
        assertAddOrRemove(
                registry,
                resolver,
                new TrackAddOrRemove(true, new TrackSourceDouble("track-1", "MainTrack")),
                HistoryChange.Operation.ADD,
                "ANIMATION_TRACK",
                "track-1");
        assertAddOrRemove(
                registry,
                resolver,
                new StepFrameAddOrRemove(true, new AttrDouble("step-12", "Step12")),
                HistoryChange.Operation.ADD,
                "STEP_FRAME",
                "step-12");
        assertAddOrRemove(
                registry,
                resolver,
                new ExtensionAddOrRemove(true, new ExtensionDouble("ext-1")),
                HistoryChange.Operation.ADD,
                "EXTENSION",
                "ext-1");
        assertAddOrRemove(
                registry,
                resolver,
                new ParamCtrlGroupAddOrRemove(true, new ParamCtrlGroupDouble("pcg-1")),
                HistoryChange.Operation.ADD,
                "PARAM_CTRL_GROUP",
                "pcg-1");
        assertAddOrRemove(
                registry,
                resolver,
                new MarkerAttrAddOrRemove(false, new AttrDouble("attr-1", "MarkerAttr")),
                HistoryChange.Operation.REMOVE,
                "MARKER_ATTR",
                "attr-1");
        assertAddOrRemove(
                registry,
                resolver,
                new AutoDeformerNodeAddOrRemove(true, new Object()),
                HistoryChange.Operation.ADD,
                "AUTO_DEFORMER_NODE",
                null);
        assertAddOrRemove(
                registry,
                resolver,
                new AutoDeformerIgnoreAddOrRemove(false, new Object()),
                HistoryChange.Operation.REMOVE,
                "AUTO_DEFORMER_IGNORE_NODE",
                null);
    }

    @Test
    void unknownAddOrRemoveSubclassFallsBackPolymorphicallyToPartialAddOrRemove() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final NativeHistoryDecodeResult addResult =
                registry.decode(resolver, new SyntheticFutureAddOrRemove(true, 3), "Add future item");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, addResult.outcome(), addResult.diagnosticId());
        final HistoryEntryDetail addDetail = addResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, addDetail.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, addDetail.changes().get(0).operation());
        assertEquals(
                "history.detail.add-remove-polymorphic-fallback",
                addDetail.degradationCode().orElseThrow());

        final NativeHistoryDecodeResult removeResult =
                registry.decode(resolver, new SyntheticFutureAddOrRemove(false, 1), "Remove future item");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, removeResult.outcome(), removeResult.diagnosticId());
        final HistoryEntryDetail removeDetail = removeResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, removeDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE, removeDetail.changes().get(0).operation());
        assertEquals(
                "history.detail.add-remove-polymorphic-fallback",
                removeDetail.degradationCode().orElseThrow());
    }

    @Test
    void allFourteenDomainUndoDecodersDecodeWithExpectedTargetsAndChanges() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // Morph target decoders (3)
        final HistoryEntryDetail mtParam =
                decodeOk(registry, resolver, new ChangeMorphTargetParamEntry(0.25f, 0.75f), "Morph param");
        assertEquals(HistoryAction.DetailLevel.FULL, mtParam.detailLevel());
        assertEquals("MORPH_TARGET", mtParam.targets().get(0).type());
        assertEquals("keyValue", mtParam.changes().get(0).property().orElseThrow());
        assertEquals("0.25", mtParam.changes().get(0).before().orElseThrow());
        assertEquals("0.75", mtParam.changes().get(0).after().orElseThrow());

        final HistoryEntryDetail mtAdd = decodeOk(
                registry,
                resolver,
                new AddMorphTargetEntry(true, new ArtMeshDouble("mesh-9", "EyeMesh")),
                "Add morph target");
        assertEquals(HistoryAction.DetailLevel.FULL, mtAdd.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, mtAdd.changes().get(0).operation());
        assertEquals("MORPH_TARGET", mtAdd.targets().get(0).type());
        assertEquals("mesh-9", mtAdd.targets().get(0).id().orElseThrow());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                NativeHistoryOperations.resolve(mtAdd).operation());

        final HistoryEntryDetail mtBase = decodeOk(
                registry, resolver, new ChangeBaseParamValuesEntry(List.of("p1"), List.of("p1", "p2")), "Base params");
        assertEquals(HistoryAction.DetailLevel.FULL, mtBase.detailLevel());
        assertEquals("MORPH_TARGET", mtBase.targets().get(0).type());
        assertEquals("baseParameterMap", mtBase.changes().get(0).property().orElseThrow());
        assertEquals("1", mtBase.changes().get(0).before().orElseThrow());
        assertEquals("2", mtBase.changes().get(0).after().orElseThrow());

        // Form animation decoders (2)
        final HistoryEntryDetail faEdit = decodeOk(
                registry,
                resolver,
                new EditFormAnimationEntry(
                        true,
                        24,
                        Map.of(new GuidDouble("guid-1"), new Object()),
                        Map.of(new GuidDouble("guid-1"), new Object(), new GuidDouble("guid-2"), new Object()),
                        List.of(new GuidDouble("guid-1"))),
                "Edit FA");
        assertEquals(HistoryAction.DetailLevel.FULL, faEdit.detailLevel());
        assertTrue(faEdit.degradationCode().isEmpty());
        assertEquals("FORM_ANIMATION", faEdit.targets().get(0).type());
        assertEquals("guid-1", faEdit.targets().get(0).id().orElseThrow());
        assertTrue(faEdit.targets().get(0).displayName().isEmpty());
        assertEquals("frame", faEdit.changes().get(0).property().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "24",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "FORM_ANIMATION_SCOPE_LOCAL"),
                        "1",
                        "guid-1"),
                faEdit.changes().get(0).before().orElseThrow());
        final var faAfterParsed = dev.turboism.sdk.cubism.history.HistoryVocabulary.standard()
                .parseValueToken(faEdit.changes().get(0).after().orElseThrow())
                .orElseThrow();
        assertEquals(
                "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS", faAfterParsed.entry().name());
        assertEquals("24", faAfterParsed.arguments().get(0));
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_LOCAL"),
                faAfterParsed.arguments().get(1));
        assertEquals("2", faAfterParsed.arguments().get(2));

        final HistoryEntryDetail faAll = decodeOk(
                registry,
                resolver,
                new EditFormAnimationAllEntry(
                        Map.of("obj-1", List.of("f0", "f1")),
                        Map.of("obj-1", List.of("f0", "f1"), "obj-2", List.of("f2")),
                        Map.of("local-1", List.of("lf0")),
                        Map.of("local-1", List.of("lf0", "lf1"))),
                "Edit FA all");
        assertEquals(HistoryAction.DetailLevel.FULL, faAll.detailLevel());
        assertTrue(faAll.degradationCode().isEmpty());
        assertEquals("FORM_ANIMATION", faAll.targets().get(0).type());
        assertTrue(faAll.targets().get(0).displayName().isEmpty());
        assertEquals("frames", faAll.changes().get(0).property().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_ALL_FRAMES", "1", "2", "1", "1"),
                faAll.changes().get(0).before().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_ALL_FRAMES", "2", "3", "1", "2"),
                faAll.changes().get(0).after().orElseThrow());

        // Texture atlas update decoder (1)
        final HistoryEntryDetail atlasUpdate = decodeOk(
                registry,
                resolver,
                new UpdateTextureAtlasEntry(
                        List.of(new TextureAtlasDouble("AtlasA")),
                        List.of(new TextureAtlasDouble("AtlasA"), new TextureAtlasDouble("AtlasB"))),
                "Update atlas");
        assertEquals("TEXTURE_ATLAS", atlasUpdate.targets().get(0).type());
        assertEquals("atlasLayout", atlasUpdate.changes().get(0).property().orElseThrow());
        assertEquals("1", atlasUpdate.changes().get(0).before().orElseThrow());
        assertEquals("2", atlasUpdate.changes().get(0).after().orElseThrow());

        // ParamCtrl element decoders (2) — with GUID (FULL) and without element (PARTIAL fallback)
        final HistoryEntryDetail pcMarker = decodeOk(
                registry,
                resolver,
                new AddOrRemoveMarkerEntry(true, new ParamCtrlElementDouble("marker-42")),
                "Add marker");
        assertEquals(HistoryAction.DetailLevel.FULL, pcMarker.detailLevel());
        assertEquals("PARAM_CTRL_MARKER", pcMarker.targets().get(0).type());
        assertEquals("marker-42", pcMarker.targets().get(0).id().orElseThrow());
        assertEquals(HistoryChange.Operation.ADD, pcMarker.changes().get(0).operation());
        assertTrue(pcMarker.degradationCode().isEmpty());

        final HistoryEntryDetail pcPoint = decodeOk(
                registry,
                resolver,
                new AddOrRemovePointEntry(false, new ParamCtrlElementDouble("point-99")),
                "Remove point");
        assertEquals(HistoryAction.DetailLevel.FULL, pcPoint.detailLevel());
        assertEquals("PARAM_CTRL_POINT", pcPoint.targets().get(0).type());
        assertEquals("point-99", pcPoint.targets().get(0).id().orElseThrow());
        assertEquals(HistoryChange.Operation.REMOVE, pcPoint.changes().get(0).operation());
        assertTrue(pcPoint.degradationCode().isEmpty());

        final HistoryEntryDetail pcMarkerPartial =
                decodeOk(registry, resolver, new AddOrRemoveMarkerEntry(true, null), "Add marker partial");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, pcMarkerPartial.detailLevel());
        assertEquals("PARAM_CTRL_MARKER", pcMarkerPartial.targets().get(0).type());
        assertTrue(pcMarkerPartial.targets().get(0).id().isEmpty());
        assertEquals(
                "history.detail.native-target-unavailable",
                pcMarkerPartial.degradationCode().orElseThrow());

        // Deformer tool decoders (4)
        final HistoryEntryDetail yureMgr = decodeOk(
                registry,
                resolver,
                new AutoYureManagerEntry(
                        new WarpDeformerDouble(new WarpSourceDouble("warp-7", "HairWarp")),
                        new AutoYureConfigDouble(false, RootDirectionDouble.TOP, false),
                        new AutoYureConfigDouble(true, RootDirectionDouble.BOTTOM, true),
                        new ParameterDouble("ParamHair")),
                "Auto yure");
        assertEquals(HistoryAction.DetailLevel.FULL, yureMgr.detailLevel());
        assertTrue(yureMgr.degradationCode().isEmpty());
        assertEquals("WARP_DEFORMER", yureMgr.targets().get(0).type());
        assertEquals("warp-7", yureMgr.targets().get(0).id().orElseThrow());
        assertEquals("autoYureConfig", yureMgr.changes().get(0).property().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_SYNC",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ROOT", "TOP"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_FLIP",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_PARAM", "ParamHair")),
                yureMgr.changes().get(0).before().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_SYNC",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ROOT", "BOTTOM"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_FLIP",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_PARAM", "ParamHair")),
                yureMgr.changes().get(0).after().orElseThrow());

        final HistoryEntryDetail yureStatus = decodeOk(
                registry,
                resolver,
                new AutoYureStatusEntry(
                        new GuidDouble("ParamHair"),
                        new AutoYureStatusConfigDouble(false, false, RootDirectionDouble.TOP, false, List.of("e1")),
                        new AutoYureStatusConfigDouble(
                                true, true, RootDirectionDouble.BOTTOM, true, List.of("e1", "e2")),
                        List.of("ext-1", "ext-2")),
                "Auto yure status");
        assertEquals(HistoryAction.DetailLevel.FULL, yureStatus.detailLevel());
        assertTrue(yureStatus.degradationCode().isEmpty());
        assertEquals("AUTO_YURE", yureStatus.targets().get(0).type());
        assertEquals("ParamHair", yureStatus.targets().get(0).id().orElseThrow());
        assertEquals("config", yureStatus.changes().get(0).property().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ENABLED",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_SYNC",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ROOT", "TOP"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_FLIP",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ENTRIES", "1"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_TARGETS", "2")),
                yureStatus.changes().get(0).before().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ENABLED",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_SYNC",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ROOT", "BOTTOM"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_FLIP",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_ENTRIES", "2"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken("AUTO_YURE_TARGETS", "2")),
                yureStatus.changes().get(0).after().orElseThrow());

        final HistoryEntryDetail origShape = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(
                        new WarpSourceDouble("warp-8", "FaceWarp"),
                        new OriginalShapeBackupDouble(
                                true, false, CreationMethodDouble.AUTO, new float[] {0f, 1f, 2f, 3f}),
                        new OriginalShapeBackupDouble(
                                true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f, 4f, 5f})),
                "Original shape");
        assertEquals(HistoryAction.DetailLevel.FULL, origShape.detailLevel());
        assertTrue(origShape.degradationCode().isEmpty());
        assertEquals("WARP_DEFORMER", origShape.targets().get(0).type());
        assertEquals("warp-8", origShape.targets().get(0).id().orElseThrow());
        assertEquals("originalShape", origShape.changes().get(0).property().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_AVAILABLE",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_AUTO_REFRESH",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(false)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_METHOD", "AUTO"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_POSITIONS", "4")),
                origShape.changes().get(0).before().orElseThrow());
        assertEquals(
                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                        "SUMMARY_LIST",
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_AVAILABLE",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_AUTO_REFRESH",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeBoolean(true)),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_METHOD", "MANUAL"),
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "ORIGINAL_SHAPE_POSITIONS", "6")),
                origShape.changes().get(0).after().orElseThrow());

        final HistoryEntryDetail autoFace =
                decodeOk(registry, resolver, new AutoFaceSliderEntry(10, 90), "Auto face slider");
        assertEquals("AUTO_FACE_DEFORMER", autoFace.targets().get(0).type());
        assertEquals("sliderValue", autoFace.changes().get(0).property().orElseThrow());
        assertEquals("10", autoFace.changes().get(0).before().orElseThrow());
        assertEquals("90", autoFace.changes().get(0).after().orElseThrow());

        // Brush & extension decoders (2)
        final HistoryEntryDetail brushAdd = decodeOk(
                registry,
                resolver,
                new ArtPathBrushAddOrRemoveEntry(true, new ArtPathBrushDouble("brush-1", "Ink")),
                "Add brush");
        assertEquals(HistoryChange.Operation.ADD, brushAdd.changes().get(0).operation());
        assertEquals("ART_PATH_BRUSH", brushAdd.targets().get(0).type());
        assertEquals("brush-1", brushAdd.targets().get(0).id().orElseThrow());

        final HistoryEntryDetail extRemove = decodeOk(
                registry,
                resolver,
                new EditorExtensionAddOrRemoveEntry(false, new ExtensionDouble("ext-9")),
                "Remove extension");
        assertEquals(HistoryChange.Operation.REMOVE, extRemove.changes().get(0).operation());
        assertEquals("EXTENSION", extRemove.targets().get(0).type());
        assertEquals("ext-9", extRemove.targets().get(0).id().orElseThrow());
    }

    @Test
    void upgradedSnapshotDecodersDegradeSafelyWhenSnapshotsAreNullOrEmpty() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // FormAnimationUndo: null snapshots -> PARTIAL
        final HistoryEntryDetail faNull = decodeOk(
                registry, resolver, new EditFormAnimationEntry(false, 10, null, null, List.of()), "Edit FA null");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, faNull.detailLevel());
        assertEquals("history.after-value-unavailable", faNull.degradationCode().orElseThrow());

        // FormAnimationUndo: empty before & after maps -> PARTIAL
        final HistoryEntryDetail faEmpty = decodeOk(
                registry,
                resolver,
                new EditFormAnimationEntry(false, 10, Map.of(), Map.of(), List.of()),
                "Edit FA empty");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, faEmpty.detailLevel());
        assertEquals(
                "history.after-value-unavailable", faEmpty.degradationCode().orElseThrow());

        // FormAnimationUndoAllFrames: null maps -> PARTIAL
        final HistoryEntryDetail faAllNull =
                decodeOk(registry, resolver, new EditFormAnimationAllEntry(null, null, null, null), "Edit FA all null");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, faAllNull.detailLevel());
        assertEquals(
                "history.after-value-unavailable", faAllNull.degradationCode().orElseThrow());

        // FormAnimationUndoAllFrames: all empty maps -> PARTIAL
        final HistoryEntryDetail faAllEmpty = decodeOk(
                registry,
                resolver,
                new EditFormAnimationAllEntry(Map.of(), Map.of(), Map.of(), Map.of()),
                "Edit FA all empty");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, faAllEmpty.detailLevel());
        assertEquals(
                "history.after-value-unavailable", faAllEmpty.degradationCode().orElseThrow());

        // AutoYureEditManager$YureUndoable: missing after snapshot -> PARTIAL
        final HistoryEntryDetail yureMgrMissingAfter = decodeOk(
                registry,
                resolver,
                new AutoYureManagerEntry(
                        new WarpDeformerDouble(new WarpSourceDouble("warp-7", "HairWarp")),
                        new AutoYureConfigDouble(false, RootDirectionDouble.TOP, false),
                        null,
                        null),
                "Auto yure missing after");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, yureMgrMissingAfter.detailLevel());
        assertEquals(
                "history.after-value-unavailable",
                yureMgrMissingAfter.degradationCode().orElseThrow());

        // AutoYureEditStatus$YureUndoable: missing before snapshot -> PARTIAL
        final HistoryEntryDetail yureStatusMissingBefore = decodeOk(
                registry,
                resolver,
                new AutoYureStatusEntry(
                        new GuidDouble("ParamHair"),
                        null,
                        new AutoYureStatusConfigDouble(true, false, RootDirectionDouble.TOP, false, List.of()),
                        List.of()),
                "Auto yure status missing before");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, yureStatusMissingBefore.detailLevel());
        assertEquals(
                "history.before-value-unavailable",
                yureStatusMissingBefore.degradationCode().orElseThrow());

        // DeformerOriginalShapeUndo: null backups -> PARTIAL
        final HistoryEntryDetail origShapeNull = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(new WarpSourceDouble("warp-8", "FaceWarp"), null, null),
                "Original shape null");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, origShapeNull.detailLevel());
        assertEquals(
                "history.after-value-unavailable",
                origShapeNull.degradationCode().orElseThrow());
    }

    @Test
    void lambdaLocalSimpleCustomEmptyAndUnknownUndoablesDecodeSafelyWithoutInvokingCallbacks() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        // LambdaUndo: must NEVER invoke undo/redo/getUndoFunc/getRedoFunc
        final HistoryEntryDetail lambdaDetail =
                decodeOk(registry, resolver, new LambdaUndoDouble(invocations, null), "Lambda edit");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, lambdaDetail.detailLevel());
        assertEquals("DOCUMENT", lambdaDetail.targets().get(0).type());
        assertEquals(
                "history.detail.lambda-undo-opaque",
                lambdaDetail.degradationCode().orElseThrow());
        assertEquals(0, invocations.get(), "LambdaUndo callbacks must never be invoked during decode");

        // LambdaUndo with known model target in getTargetData(): projects concrete HistoryTarget without callbacks
        final HistoryEntryDetail lambdaTargetDetail = decodeOk(
                registry,
                resolver,
                new LambdaUndoDouble(invocations, new ArtMeshDouble("mesh-42", "HairMesh")),
                "Lambda edit mesh");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, lambdaTargetDetail.detailLevel());
        assertEquals("ART_MESH", lambdaTargetDetail.targets().get(0).type());
        assertEquals("mesh-42", lambdaTargetDetail.targets().get(0).id().orElseThrow());
        assertEquals(
                "HairMesh", lambdaTargetDetail.targets().get(0).displayName().orElseThrow());
        assertEquals(
                "history.detail.lambda-undo-opaque",
                lambdaTargetDetail.degradationCode().orElseThrow());
        assertEquals(0, invocations.get(), "LambdaUndo callbacks must never be invoked when projecting targetData");

        // UUUndo$LocalSimpleUndoImpl: must NEVER invoke undo/redo
        final HistoryEntryDetail localSimpleDetail =
                decodeOk(registry, resolver, new LocalSimpleUndoDouble(invocations), "Local simple edit");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, localSimpleDetail.detailLevel());
        assertEquals("DOCUMENT", localSimpleDetail.targets().get(0).type());
        assertEquals(
                "history.detail.local-simple-undo-opaque",
                localSimpleDetail.degradationCode().orElseThrow());
        assertEquals(0, invocations.get(), "LocalSimpleUndoImpl callbacks must never be invoked during decode");

        // CustomObjectEmptyUndo: reads customId safely
        final HistoryEntryDetail customEmptyDetail =
                decodeOk(registry, resolver, new CustomEmptyUndoDouble("plugin.custom.op"), "Custom empty");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, customEmptyDetail.detailLevel());
        assertEquals("DOCUMENT", customEmptyDetail.targets().get(0).type());
        assertEquals("plugin.custom.op", customEmptyDetail.targets().get(0).id().orElseThrow());
        assertEquals(
                "history.detail.custom-empty-undo",
                customEmptyDetail.degradationCode().orElseThrow());

        // Unknown future ACUndoable subclass: bounded PARTIAL fallback
        final HistoryEntryDetail unknownDetail =
                decodeOk(registry, resolver, new UnknownFutureUndoable(invocations), "Future undo");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unknownDetail.detailLevel());
        assertEquals("DOCUMENT", unknownDetail.targets().get(0).type());
        assertEquals(
                "history.detail.undoable-base-fallback",
                unknownDetail.degradationCode().orElseThrow());
        assertEquals(0, invocations.get(), "Unknown ACUndoable callbacks must never be invoked during decode");

        // Fail-closed: without undoable base class admitted, unknown entry stays UNSUPPORTED
        final VerifiedMemberResolver minimalResolver = resolver(List.of(StaticSelector.classSelector(
                "cubism.editor-history.semantic.group.class", internal(BaseAddOrRemove.class))));
        final NativeHistoryDecodeResult unsupported =
                registry.decode(minimalResolver, new UnknownFutureUndoable(invocations), "Future undo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unsupported.outcome());
        assertEquals("history.detail.class-unsupported", unsupported.diagnosticId());
        assertTrue(unsupported.detail().isEmpty());
    }

    @Test
    void lambdaUndoStage1ProjectsAllSixTexturePsdDomainsAndAutoYureWithoutInvokingCallbacks() {
        final VerifiedMemberResolver resolver = resolver(closureAndTextureSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final AtomicInteger invocations = new AtomicInteger();

        // 1. CTextureAtlas -> TEXTURE_ATLAS / atlasLayout / UPDATE_MODEL_TEXTURES
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(invocations, new TextureAtlasDouble("atlas-1", "Atlas 1"), null, null),
                "TEXTURE_ATLAS",
                "atlas-1",
                "Atlas 1",
                "atlasLayout",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 2. CModelImage -> MODEL_IMAGE / modelImage / UPDATE_MODEL_TEXTURES
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(invocations, new ModelImageDouble("img-1", "BodyTex"), null, null),
                "MODEL_IMAGE",
                "img-1",
                "BodyTex",
                "modelImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 3. LayeredImageWrapper -> RAW_IMAGE_WRAPPER / rawImage / UPDATE_MODEL_TEXTURES (UNWRAPPED_GUID_VALUE)
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(
                        invocations,
                        new LayeredImageWrapperDouble(new LayeredImageDouble("psd-1", "Character.psd")),
                        null,
                        null),
                "RAW_IMAGE_WRAPPER",
                "psd-1",
                "Character.psd",
                "rawImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 4. CTextureInput_ModelImage -> MODEL_IMAGE_INPUT / textureInput / REBIND_ARTMESH_TEXTURE_INPUT
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(invocations, new TextureInputModelImageDouble("img-src-1"), null, null),
                "MODEL_IMAGE_INPUT",
                "img-src-1",
                null,
                "textureInput",
                CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT);

        // 5. CLayerSelectorMap -> MODEL_IMAGE_INPUT / layerInput / UPDATE_MODEL_TEXTURES
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(invocations, new LayerSelectorMapDouble(), null, null),
                "MODEL_IMAGE_INPUT",
                "layer-selector-map",
                null,
                "layerInput",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 6. ModelImageFilterEnv -> MODEL_IMAGE_INPUT / layerInput / UPDATE_MODEL_TEXTURES
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(invocations, new ModelImageFilterEnvDouble("filter-img-1"), null, null),
                "MODEL_IMAGE_INPUT",
                "filter-img-1",
                null,
                "layerInput",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 7. CAutoYureConfigExtension -> AUTO_YURE / binding / UPDATE_AUTO_YURE_BINDING
        assertLambdaStage1Projection(
                registry,
                resolver,
                new ClosureLambdaUndoDouble(
                        invocations,
                        new AutoYureConfigExtensionDouble(new WarpSourceDouble("warp-yure-1", "HairWarp")),
                        null,
                        null),
                "AUTO_YURE",
                "warp-yure-1",
                "HairWarp",
                "binding",
                CubismOperation.UPDATE_AUTO_YURE_BINDING);

        assertEquals(0, invocations.get(), "Stage 1 projection must never invoke any closure callbacks");
    }

    @Test
    void stage2ClosureClassificationCoversAllNineLambdaAndLocalSimpleRulesWithBoundedOneHopExtraction() {
        final VerifiedMemberResolver resolver = resolver(closureAndTextureSelectors());
        final NativeHistoryClosureRuleCatalog testCatalog = testClosureRuleCatalog();
        assertTrue(testCatalog.isLoaded(), "Test closure catalog must parse cleanly");
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final NativeHistoryDecodeContext ctx = new NativeHistoryDecodeContext(resolver);
        final AtomicInteger invocations = new AtomicInteger();

        // 4 UUUndo$LocalSimpleUndoImpl rules
        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLocalSimpleUndoDouble(invocations, new DeformPathClosureDouble(invocations), null),
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED,
                "DEFORM_PATH",
                "deform-path",
                null,
                "controller",
                CubismOperation.MANAGE_PARAMETERS);

        // 1-hop captured CModelImage extraction
        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLocalSimpleUndoDouble(
                        invocations,
                        new ModelTextureClosureDouble(invocations, new ModelImageDouble("img-99", "FaceTex")),
                        null),
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED,
                "MODEL_IMAGE",
                "img-99",
                "FaceTex",
                "modelImage",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 1-hop captured CTextureAtlas extraction (sortModelImage)
        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLocalSimpleUndoDouble(
                        invocations,
                        new AtlasSortClosureDouble(invocations, new TextureAtlasDouble("atlas-77", "Atlas77")),
                        null),
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED,
                "TEXTURE_ATLAS",
                "atlas-77",
                "Atlas77",
                "atlasLayout",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 1-hop captured CTextureAtlas extraction (setPartGuid) via secondary redo closure
        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLocalSimpleUndoDouble(
                        invocations,
                        null,
                        new AtlasPartGuidClosureDouble(invocations, new TextureAtlasDouble("atlas-88", "Atlas88"))),
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO_CLOSURE_CLASSIFIED,
                "TEXTURE_ATLAS",
                "atlas-88",
                "Atlas88",
                "atlasLayout",
                CubismOperation.UPDATE_MODEL_TEXTURES);

        // 5 non-domain LambdaUndo rules
        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLambdaUndoDouble(invocations, null, new SceneHandlerClosureDouble(invocations), null),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED,
                "ANIMATION_SCENE",
                "animation-scene",
                null,
                "scene",
                CubismOperation.UPDATE_ANIMATION_SCENE);

        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLambdaUndoDouble(
                        invocations, null, new ParameterControllableClosureDouble(invocations), null),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED,
                "DRAWABLE",
                "parameter-controllable",
                null,
                "labelColor",
                CubismOperation.UPDATE_DRAWABLE_PROPERTIES);

        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLambdaUndoDouble(invocations, null, new AutoYureLambdaClosureDouble(invocations), null),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED,
                "AUTO_YURE",
                "auto-yure",
                null,
                "binding",
                CubismOperation.UPDATE_AUTO_YURE_BINDING);

        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLambdaUndoDouble(invocations, null, new PhysicsGroupListClosureDouble(invocations), null),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED,
                "PHYSICS_SETTINGS",
                "physics-settings",
                null,
                "settings",
                CubismOperation.UPDATE_PHYSICS_SETTINGS);

        assertStage2Closure(
                decoder,
                registry,
                ctx,
                new ClosureLambdaUndoDouble(invocations, null, new GraphEditorClosureDouble(invocations), null),
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_CLOSURE_CLASSIFIED,
                "ANIMATION_ATTRIBUTE",
                "graph-editor",
                null,
                "attribute",
                CubismOperation.UPDATE_ANIMATION_ATTRIBUTE);

        assertEquals(0, invocations.get(), "Stage 2 closure classification must never invoke any closure callbacks");
    }

    @Test
    void stage2ClosureClassificationFailsClosedOnUnmatchedNullUnauthorizedOrForeignClassLoaderInputs() {
        final VerifiedMemberResolver fullResolver = resolver(closureAndTextureSelectors());
        final NativeHistoryClosureRuleCatalog testCatalog = testClosureRuleCatalog();
        final GenericUndoableDecoder decoder = new GenericUndoableDecoder(testCatalog);
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final NativeHistoryDecodeContext ctx = new NativeHistoryDecodeContext(fullResolver);
        final AtomicInteger invocations = new AtomicInteger();

        // 1. Unmatched LambdaUndo closure -> DOCUMENT / genericUndo / EXECUTE_EDITOR_COMMAND
        final HistoryEntryDetail unmatchedLambda = decoder.decode(
                        new ClosureLambdaUndoDouble(invocations, null, new UnmatchedClosureDouble(invocations), null),
                        "Unmatched lambda",
                        ctx,
                        0,
                        registry)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unmatchedLambda.detailLevel());
        assertEquals("DOCUMENT", unmatchedLambda.targets().get(0).type());
        assertEquals("genericUndo", unmatchedLambda.changes().get(0).property().orElseThrow());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO,
                unmatchedLambda.degradationCode().orElseThrow());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(unmatchedLambda).operation());

        // 2. Unmatched LocalSimpleUndo closure -> DOCUMENT / genericUndo / EXECUTE_EDITOR_COMMAND
        final HistoryEntryDetail unmatchedLocal = decoder.decode(
                        new ClosureLocalSimpleUndoDouble(invocations, new UnmatchedClosureDouble(invocations), null),
                        "Unmatched local",
                        ctx,
                        0,
                        registry)
                .detail()
                .orElseThrow();
        assertEquals("DOCUMENT", unmatchedLocal.targets().get(0).type());
        assertEquals("genericUndo", unmatchedLocal.changes().get(0).property().orElseThrow());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LOCAL_SIMPLE_UNDO,
                unmatchedLocal.degradationCode().orElseThrow());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(unmatchedLocal).operation());

        // 3. Null captured field on matching LocalSimpleUndo rule -> falls back to rule fallbackId safely
        final HistoryEntryDetail nullCapturedField = decoder.decode(
                        new ClosureLocalSimpleUndoDouble(
                                invocations, new ModelTextureClosureDouble(invocations, null), null),
                        "Null captured field",
                        ctx,
                        0,
                        registry)
                .detail()
                .orElseThrow();
        assertEquals("MODEL_IMAGE", nullCapturedField.targets().get(0).type());
        assertEquals("model-image", nullCapturedField.targets().get(0).id().orElseThrow());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(nullCapturedField).operation());

        // 4. Foreign classloader closure object (bootstrap String) -> fails closed to DOCUMENT / EXECUTE_EDITOR_COMMAND
        final HistoryEntryDetail foreignLoader = decoder.decode(
                        new ClosureLambdaUndoDouble(invocations, null, "bootstrap-string-not-host", null),
                        "Foreign loader",
                        ctx,
                        0,
                        registry)
                .detail()
                .orElseThrow();
        assertEquals("DOCUMENT", foreignLoader.targets().get(0).type());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(foreignLoader).operation());

        // 5. Unauthorized resolver (missing closure getter selectors) -> fails closed without throwing
        final VerifiedMemberResolver unauthorizedResolver = resolver(allSelectors());
        final NativeHistoryDecodeContext unauthorizedCtx = new NativeHistoryDecodeContext(unauthorizedResolver);
        final HistoryEntryDetail unauthorized = decoder.decode(
                        new ClosureLambdaUndoDouble(
                                invocations, null, new SceneHandlerClosureDouble(invocations), null),
                        "Unauthorized",
                        unauthorizedCtx,
                        0,
                        registry)
                .detail()
                .orElseThrow();
        assertEquals("DOCUMENT", unauthorized.targets().get(0).type());
        assertEquals("genericUndo", unauthorized.changes().get(0).property().orElseThrow());
        assertEquals(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                NativeHistoryOperations.resolve(unauthorized).operation());

        // 6. Malformed JSON catalog -> fails closed to empty
        final NativeHistoryClosureRuleCatalog malformed = NativeHistoryClosureRuleCatalog.parse("{not-valid-json");
        assertFalse(malformed.isLoaded());
        assertTrue(malformed.rules().isEmpty());

        // 7. Version-range filtering on bundled catalog (AutoYure LambdaUndo only exists in 5.1.00+)
        final NativeHistoryClosureRuleCatalog bundled = NativeHistoryClosureRuleCatalog.instance();
        assertTrue(bundled.match(
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.0.00",
                        "com/live2d/cubism/doc/model/deformer/autoYure/M")
                .isEmpty());
        assertTrue(bundled.match(
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.1.00",
                        "com/live2d/cubism/doc/model/deformer/autoYure/B")
                .isPresent());
        assertTrue(bundled.match(
                        NativeHistoryClosureRuleCatalog.EntryKind.LAMBDA_UNDO,
                        "5.3.05",
                        "com/live2d/cubism/doc/model/deformer/autoYure/M")
                .isPresent());

        assertEquals(0, invocations.get(), "Fail-closed paths must never invoke any closure callbacks");
    }

    private static void assertLambdaStage1Projection(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String expectedTargetType,
            final String expectedId,
            final String expectedName,
            final String expectedProperty,
            final CubismOperation expectedOperation) {
        final HistoryEntryDetail detail = decodeOk(registry, resolver, entry, "Lambda Stage 1");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(
                GenericUndoableDecoder.DIAGNOSTIC_LAMBDA_UNDO_TARGET_PROJECTED,
                detail.degradationCode().orElseThrow());
        assertEquals(expectedTargetType, detail.targets().get(0).type());
        assertEquals(expectedId, detail.targets().get(0).id().orElseThrow());
        if (expectedName != null) {
            assertEquals(expectedName, detail.targets().get(0).displayName().orElseThrow());
        }
        assertEquals(expectedProperty, detail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryEditContext.Kind.OBJECT,
                detail.changes().get(0).context().kind());
        assertEquals(expectedOperation, NativeHistoryOperations.resolve(detail).operation());
    }

    private static void assertStage2Closure(
            final GenericUndoableDecoder decoder,
            final NativeHistoryDecoderRegistry registry,
            final NativeHistoryDecodeContext ctx,
            final Object entry,
            final String expectedDiagnostic,
            final String expectedTargetType,
            final String expectedId,
            final String expectedName,
            final String expectedProperty,
            final CubismOperation expectedOperation) {
        final NativeHistoryDecodeResult result = decoder.decode(entry, "Stage 2 Closure", ctx, 0, registry);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(expectedDiagnostic, detail.degradationCode().orElseThrow());
        assertEquals(expectedTargetType, detail.targets().get(0).type());
        assertEquals(expectedId, detail.targets().get(0).id().orElseThrow());
        if (expectedName != null) {
            assertEquals(expectedName, detail.targets().get(0).displayName().orElseThrow());
        }
        assertEquals(expectedProperty, detail.changes().get(0).property().orElseThrow());
        assertEquals(
                HistoryEditContext.Kind.OBJECT,
                detail.changes().get(0).context().kind());
        assertEquals(expectedOperation, NativeHistoryOperations.resolve(detail).operation());
    }

    private static NativeHistoryClosureRuleCatalog testClosureRuleCatalog() {
        final String json = """
                {
                  "format": "turboism.editor-history-closure-rules/v1",
                  "schemaVersion": 1,
                  "rules": [
                    {
                      "id": "lambda.scene-handler.parameter-bookmark",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "ANIMATION_SCENE",
                      "fallbackId": "animation-scene",
                      "property": "scene",
                      "operation": "UPDATE_ANIMATION_SCENE",
                      "capturedTargetFields": [],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "lambda.parameter-controllable-handler.label-color",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "DRAWABLE",
                      "fallbackId": "parameter-controllable",
                      "property": "labelColor",
                      "operation": "UPDATE_DRAWABLE_PROPERTIES",
                      "capturedTargetFields": [],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "lambda.auto-yure-edit-manager.save-local-config",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "AUTO_YURE",
                      "fallbackId": "auto-yure",
                      "property": "binding",
                      "operation": "UPDATE_AUTO_YURE_BINDING",
                      "capturedTargetFields": [],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "lambda.viewer-physics-group-list.group-edit",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "PHYSICS_SETTINGS",
                      "fallbackId": "physics-settings",
                      "property": "settings",
                      "operation": "UPDATE_PHYSICS_SETTINGS",
                      "capturedTargetFields": [],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "lambda.graph-editor.curve-edit",
                      "entryKind": "LAMBDA_UNDO",
                      "targetType": "ANIMATION_ATTRIBUTE",
                      "fallbackId": "graph-editor",
                      "property": "attribute",
                      "operation": "UPDATE_ANIMATION_ATTRIBUTE",
                      "capturedTargetFields": [],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "local-simple.deform-path-controller.set-corner",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "targetType": "DEFORM_PATH",
                      "fallbackId": "deform-path",
                      "property": "controller",
                      "operation": "MANAGE_PARAMETERS",
                      "capturedTargetFields": [],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "local-simple.model-texture.set-current-raw-image",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "targetType": "MODEL_IMAGE",
                      "fallbackId": "model-image",
                      "property": "modelImage",
                      "operation": "UPDATE_MODEL_TEXTURES",
                      "capturedTargetFields": ["a"],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "local-simple.texture-atlas.sort-model-image",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "targetType": "TEXTURE_ATLAS",
                      "fallbackId": "texture-atlas",
                      "property": "atlasLayout",
                      "operation": "UPDATE_MODEL_TEXTURES",
                      "capturedTargetFields": ["a"],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    },
                    {
                      "id": "local-simple.texture-atlas.set-part-guid",
                      "entryKind": "LOCAL_SIMPLE_UNDO",
                      "targetType": "TEXTURE_ATLAS",
                      "fallbackId": "texture-atlas",
                      "property": "atlasLayout",
                      "operation": "UPDATE_MODEL_TEXTURES",
                      "capturedTargetFields": ["a"],
                      "versionRanges": [
                        { "minVersion": "5.0.00", "maxVersion": "5.3.05", "closureClasses": ["%s"] }
                      ]
                    }
                  ]
                }
                """.formatted(
                        internal(SceneHandlerClosureDouble.class),
                        internal(ParameterControllableClosureDouble.class),
                        internal(AutoYureLambdaClosureDouble.class),
                        internal(PhysicsGroupListClosureDouble.class),
                        internal(GraphEditorClosureDouble.class),
                        internal(DeformPathClosureDouble.class),
                        internal(ModelTextureClosureDouble.class),
                        internal(AtlasSortClosureDouble.class),
                        internal(AtlasPartGuidClosureDouble.class));
        return NativeHistoryClosureRuleCatalog.parse(json);
    }

    @Test
    void materializedVerificationRecordsResolveAutoDeformerNodeRenameAndCoverAll46ConcreteClassesOn5305()
            throws Exception {
        final Path verificationDir = findVerificationDir();
        assertTrue(
                Files.isDirectory(verificationDir), "Materialized verification dir should exist: " + verificationDir);

        // 5.1.00–5.1.03: ADDataNodeHandler$UndoAddOrRemove_dataNode
        for (final String version : List.of("5.1.00", "5.1.01", "5.1.02", "5.1.03")) {
            final Map<String, String> classSelectors = readClassSelectors(verificationDir, version);
            assertEquals(
                    "com/live2d/cubism/doc/model/deformer/autoDeformerCreate/ADDataNodeHandler$UndoAddOrRemove_dataNode",
                    classSelectors.get("cubism.editor-history.semantic.add-remove.auto-deformer-node.class"),
                    "Expected ADDataNodeHandler rename on " + version);
        }

        // 5.2.00–5.3.05: ADTreeNodeHandler$UndoAddOrRemove_dataNode
        for (final String version : List.of("5.2.00", "5.2.03", "5.3.00", "5.3.02", "5.3.05")) {
            final Map<String, String> classSelectors = readClassSelectors(verificationDir, version);
            assertEquals(
                    "com/live2d/cubism/doc/model/deformer/autoDeformerCreate/ADTreeNodeHandler$UndoAddOrRemove_dataNode",
                    classSelectors.get("cubism.editor-history.semantic.add-remove.auto-deformer-node.class"),
                    "Expected ADTreeNodeHandler rename on " + version);
        }

        // 5.3.05: all 46 concrete ACUndoable classes present in verified selector table
        final Map<String, String> selectors5305 = readClassSelectors(verificationDir, "5.3.05");
        final Set<String> verifiedOwners = Set.copyOf(selectors5305.values());
        final List<String> all46Concrete5305Classes = List.of(
                // Previously covered (13)
                "com/live2d/undo/GroupUndo",
                "com/live2d/undo/PropertyUndo",
                "com/live2d/undo/ListUndo",
                "com/live2d/undo/SimpleUndo",
                "com/live2d/undo/ACUndoable$Companion$SelectionUndo$1",
                "com/live2d/cubism/doc/model/interpolator/KeyformUtils$KeyFormGridUndo",
                "com/live2d/cubism/doc/modeling/editor/Editor_Part$Undo_AddOrRemovePartChild",
                "com/live2d/cubism/doc/model/ModelHandler$Undo_AddOrRemove_Parameter_",
                "com/live2d/cubism/doc/model/ModelHandler$Undo_AddOrRemove_Part",
                "com/live2d/cubism/doc/model/ModelHandler$Undo_AddOrRemove_Drawable",
                "com/live2d/cubism/doc/model/ModelHandler$Undo_AddOrRemove_Deformer",
                "com/live2d/cubism/doc/model/ModelHandler$Undo_AddOrRemove_ParameterGroup",
                "com/live2d/cubism/doc/model/ModelHandler$Undo_AddOrRemove_Affecter",
                // Newly covered AddOrRemove (15)
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_TextureAtlas",
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_ModelImage",
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_ModelImageGroup",
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_RawImage",
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_RawImageWrapper",
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_CModelImageInput",
                "com/live2d/cubism/doc/model/texture/TextureManagerHandler$UndoAddOrRemove_LayerInput",
                "com/live2d/cubism/doc/resources/LayeredImageHandler$Undo_AddOrRemove_childLayer",
                "com/live2d/cubism/doc/model/ACParameterControllableHandler$Undo_AddOrRemove_Extension",
                "com/live2d/cubism/doc/animation/movie/track/UndoAddOrRemove_Track",
                "com/live2d/cubism/doc/animation/movie/effect/UndoAddOrRemove_StepFrame",
                "com/live2d/cubism/doc/animation/movie/effect/CMvEffect_ParamCtrlGroups$UndoMvParamCtrlGroup",
                "com/live2d/cubism/doc/animation/movie/effect/CMvEffect_ParamCtrlGroups$UndoMarkerAttr",
                "com/live2d/cubism/doc/model/deformer/autoDeformerCreate/ADTreeNodeHandler$UndoAddOrRemove_dataNode",
                "com/live2d/cubism/doc/model/deformer/autoDeformerCreate/AutoDeformerPreviewDialog$UndoAddOrRemove_ignoreList",
                // Newly covered handler part membership (1)
                "com/live2d/cubism/doc/model/ACParameterControllableHandler$Undo_AddOrRemovePartChild",
                // Newly covered domain undo classes (14)
                "com/live2d/cubism/doc/model/morphTarget/MorphTargetParameterUtils$ChangeMorphTargetParameterUndoRedo",
                "com/live2d/cubism/doc/model/morphTarget/MorphTargetUtils$AddMorphTargetUndoRedo",
                "com/live2d/cubism/doc/model/morphTarget/MorphTargetEditBaseParameterMap$ChangeEditBaseParameterUndo",
                "com/live2d/cubism/doc/animation/formAnimation/FormAnimationUndo",
                "com/live2d/cubism/doc/animation/formAnimation/FormAnimationUndoAllFrames",
                "com/live2d/cubism/doc/modeling/ui/atlasEditor/impl/TAE_DataModel$Undo_atlasUpdate",
                "com/live2d/cubism/doc/animation/paramCtrl/paramCtrlGroup/ParamCtrlGroupSet$Undo_AddOrRemoveParamCtrlMarker",
                "com/live2d/cubism/doc/animation/paramCtrl/paramCtrlGroup/ParamCtrlGroupSet$Undo_AddOrRemoveParamCtrlPoint",
                "com/live2d/cubism/doc/model/deformer/autoYure/AutoYureEditManager$YureUndoable",
                "com/live2d/cubism/doc/model/deformer/autoYure/AutoYureEditStatus$YureUndoable",
                "com/live2d/cubism/doc/model/extension/deformerOriginalShape/DeformerOriginalShapeUndo",
                "com/live2d/cubism/doc/model/deformer/autoface/AutoFaceDeformerSliderUndo",
                "Editor_ArtPathBrush$Undo_AddOrRemoveBrush",
                "com/live2d/cubism/doc/modeling/editor/Editor_Extension$Undo_AddOrRemoveExtension",
                // Newly covered generic/opaque undoables (3)
                "com/live2d/undo/LambdaUndo",
                "com/live2d/undo/UUUndo$LocalSimpleUndoImpl",
                "com/live2d/undo/CustomObjectEmptyUndo");
        assertEquals(46, all46Concrete5305Classes.size());
        final List<String> missing = all46Concrete5305Classes.stream()
                .filter(owner -> !verifiedOwners.contains(owner))
                .toList();
        assertTrue(missing.isEmpty(), "Missing 5.3.05 concrete ACUndoable classes: " + missing);
        assertFalse(verifiedOwners.isEmpty());
    }

    private static Path findVerificationDir() {
        final Path direct = Path.of("build/generated/verification").toAbsolutePath();
        if (Files.isDirectory(direct)) {
            return direct;
        }
        return Path.of("../build/generated/verification").toAbsolutePath().normalize();
    }

    private static Map<String, String> readClassSelectors(final Path verificationDir, final String version)
            throws Exception {
        final Path file = verificationDir.resolve("cubism-" + version + "-editor-model.json");
        final JsonNode root = JSON.readTree(Files.readString(file));
        final Map<String, String> out = new LinkedHashMap<>();
        for (final JsonNode selector : root.get("selectors")) {
            if ("class".equalsIgnoreCase(selector.path("kind").asText())) {
                out.put(
                        selector.path("alias").asText(),
                        selector.path("ownerInternalName").asText());
            }
        }
        return out;
    }

    private static void assertAddOrRemove(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final HistoryChange.Operation expectedOperation,
            final String expectedTargetType,
            final String expectedTargetId) {
        final HistoryEntryDetail detail = decodeOk(registry, resolver, entry, "AddOrRemove");
        assertEquals(expectedOperation, detail.changes().get(0).operation(), "operation for " + entry.getClass());
        assertEquals(expectedTargetType, detail.targets().get(0).type(), "targetType for " + entry.getClass());
        if (expectedTargetId != null) {
            assertEquals(
                    expectedTargetId, detail.targets().get(0).id().orElseThrow(), "targetId for " + entry.getClass());
        }
    }

    private static HistoryEntryDetail decodeOk(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String presentationName) {
        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, presentationName);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome(), result.diagnosticId());
        return result.detail().orElseThrow();
    }

    private static VerifiedMemberResolver resolver(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                ExpandedHistoryDecodersTest.class.getClassLoader());
    }

    private static List<StaticSelector> allSelectors() {
        final ArrayList<StaticSelector> s = new ArrayList<>();
        // Base Undo_AddOrRemove & ACUndoable
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.class", internal(BaseAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.owner",
                BaseAddOrRemove.class,
                "getOwner",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.index", BaseAddOrRemove.class, "getInsertIndex", "()I"));
        s.add(method("cubism.editor-history.semantic.add-remove.is-add", BaseAddOrRemove.class, "isAdd", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.undoable.class", internal(BaseUndoable.class)));

        // Expanded AddOrRemove subclasses (15)
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.texture-atlas.class",
                internal(TextureAtlasAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.texture-atlas.item",
                TextureAtlasAddOrRemove.class,
                "getItem",
                desc(TextureAtlasDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.model-image.class", internal(ModelImageAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.model-image.item",
                ModelImageAddOrRemove.class,
                "getItem",
                desc(ModelImageDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.model-image-group.class",
                internal(ModelImageGroupAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.model-image-group.item",
                ModelImageGroupAddOrRemove.class,
                "getItem",
                desc(ModelImageGroupDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.raw-image.class", internal(RawImageAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.raw-image.item",
                RawImageAddOrRemove.class,
                "getItem",
                desc(LayeredImageDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.raw-image-wrapper.class",
                internal(RawImageWrapperAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.raw-image-wrapper.item",
                RawImageWrapperAddOrRemove.class,
                "getItem",
                desc(LayeredImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image-wrapper.image",
                LayeredImageWrapperDouble.class,
                "getImage",
                desc(LayeredImageDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.child-layer.class", internal(ChildLayerAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.child-layer.item",
                ChildLayerAddOrRemove.class,
                "getItem",
                desc(LayerEntryDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.layer-input.class", internal(LayerInputAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.layer-input.guid",
                LayerInputAddOrRemove.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.model-image-input.class",
                internal(ModelImageInputAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.model-image-input.item",
                ModelImageInputAddOrRemove.class,
                "getItem",
                desc(ModelImageDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.track.class", internal(TrackAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.track.item",
                TrackAddOrRemove.class,
                "getItem",
                desc(TrackSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.step-frame.class", internal(StepFrameAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.step-frame.item",
                StepFrameAddOrRemove.class,
                "getItem",
                desc(AttrDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.extension.class", internal(ExtensionAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.extension.item",
                ExtensionAddOrRemove.class,
                "getItem",
                desc(ExtensionDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.param-ctrl-group.class",
                internal(ParamCtrlGroupAddOrRemove.class)));
        s.add(method(
                "cubism.editor-history.semantic.add-remove.param-ctrl-group.item",
                ParamCtrlGroupAddOrRemove.class,
                "getItem",
                desc(ParamCtrlGroupDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.marker-attr.class", internal(MarkerAttrAddOrRemove.class)));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.add-remove.marker-attr.item",
                internal(MarkerAttrAddOrRemove.class),
                "targetAttr",
                "L" + internal(AttrDouble.class) + ";",
                18));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.auto-deformer-node.class",
                internal(AutoDeformerNodeAddOrRemove.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.add-remove.auto-deformer-ignore.class",
                internal(AutoDeformerIgnoreAddOrRemove.class)));

        // Item identity getters
        s.add(method("cubism.editor-model.guid.value", GuidDouble.class, "value", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.texture-atlas.name", TextureAtlasDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.model-image.name", ModelImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.model-image-group.group-name",
                ModelImageGroupDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.layered-image.guid", LayeredImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.name", LayeredImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.layer-entry.guid", LayerEntryDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.layer-entry.name", LayerEntryDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.track-source.guid", TrackSourceDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.track-source.name", TrackSourceDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.extension.guid",
                ExtensionDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.field(
                "cubism.editor-model.mv-param-ctrl-group.head-guid",
                internal(ParamCtrlGroupDouble.class),
                "headParamCtrlGuid",
                "L" + internal(GuidDouble.class) + ";",
                2));
        s.add(method("cubism.editor-model.attr.guid", AttrDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method("cubism.editor-model.attr.name", AttrDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.art-path-brush.guid",
                ArtPathBrushDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.art-path-brush.name",
                ArtPathBrushDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ControllableBase.class,
                "id",
                desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ControllableBase.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.id.value", IdDouble.class, "value", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-model.art-mesh-source.class", internal(ArtMeshDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(WarpSourceDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.rotation-source.class", internal(RotationSourceDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(PartSourceDouble.class)));
        s.add(method("cubism.editor-model.part-source.id", PartSourceDouble.class, "id", desc(IdDouble.class)));
        s.add(method("cubism.editor-model.part-id.value", IdDouble.class, "value", "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.warp-deformer.source",
                WarpDeformerDouble.class,
                "getSource",
                desc(WarpSourceDouble.class)));

        // Domain decoders (14) — all method selectors matching real Cubism bytecode
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.morph-target-param.class",
                internal(ChangeMorphTargetParamEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.old-value",
                ChangeMorphTargetParamEntry.class,
                "getOldKeyValue",
                "()Ljava/lang/Float;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.new-value",
                ChangeMorphTargetParamEntry.class,
                "getNewKeyValue",
                "()Ljava/lang/Float;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.morph-target-add.class", internal(AddMorphTargetEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-add.obj",
                AddMorphTargetEntry.class,
                "getObj",
                desc(ControllableBase.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-add.is-add", AddMorphTargetEntry.class, "isAdd", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.morph-target-base-param.class",
                internal(ChangeBaseParamValuesEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-base-param.old-entries",
                ChangeBaseParamValuesEntry.class,
                "getOldMapEntries",
                "()Ljava/lang/Iterable;"));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-base-param.new-entries",
                ChangeBaseParamValuesEntry.class,
                "getNewMapEntries",
                "()Ljava/lang/Iterable;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.form-animation.class", internal(EditFormAnimationEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.is-local",
                EditFormAnimationEntry.class,
                "isLocalFormAnimation",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.frame-pos",
                EditFormAnimationEntry.class,
                "getFramePos",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.prev-frames",
                EditFormAnimationEntry.class,
                "getPrevFrames",
                "()Ljava/util/Map;"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.post-frames",
                EditFormAnimationEntry.class,
                "getPostFrames",
                "()Ljava/util/Map;"));
        s.add(method(
                "cubism.editor-history.semantic.form-animation.selected-guids",
                EditFormAnimationEntry.class,
                "getSelectedGuids",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.form-animation-all.class", internal(EditFormAnimationAllEntry.class)));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.prev-frames",
                internal(EditFormAnimationAllEntry.class),
                "prevFrames",
                "Ljava/util/Map;",
                2));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.post-frames",
                internal(EditFormAnimationAllEntry.class),
                "postFrames",
                "Ljava/util/Map;",
                2));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                internal(EditFormAnimationAllEntry.class),
                "prevLocalFrames",
                "Ljava/util/Map;",
                2));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                internal(EditFormAnimationAllEntry.class),
                "postLocalFrames",
                "Ljava/util/Map;",
                2));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.atlas-update.class", internal(UpdateTextureAtlasEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.atlas-update.before",
                UpdateTextureAtlasEntry.class,
                "getBeforeAtlases",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.atlas-update.after",
                UpdateTextureAtlasEntry.class,
                "getAfterAtlases",
                "()Ljava/util/List;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.param-ctrl-marker.class", internal(AddOrRemoveMarkerEntry.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.param-ctrl-point.class", internal(AddOrRemovePointEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.param-ctrl-element.is-add",
                ParamCtrlElementBase.class,
                "isAdd",
                "()Z"));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.param-ctrl-element.element",
                internal(ParamCtrlElementBase.class),
                "element",
                "Ljava/lang/Object;",
                2));
        s.add(method(
                "cubism.editor-history.semantic.param-ctrl-element.get-guid",
                ParamCtrlElementBase.class,
                "getGuid",
                "(Ljava/lang/Object;)L" + internal(GuidDouble.class) + ";"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.auto-yure-manager.class", internal(AutoYureManagerEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-manager.deformer",
                AutoYureManagerEntry.class,
                "getTargetDeformer",
                desc(WarpDeformerDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-manager.undo-status",
                AutoYureManagerEntry.class,
                "getUndoStatus",
                desc(AutoYureConfigDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-manager.redo-status",
                AutoYureManagerEntry.class,
                "getRedoStatus",
                desc(AutoYureConfigDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-manager.parameter",
                AutoYureManagerEntry.class,
                "getTargetParameter",
                desc(ParameterDouble.class)));
        s.add(method("cubism.editor-model.parameter.id", ParameterDouble.class, "getId", desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.auto-yure-config.sync-left-right",
                AutoYureConfigDouble.class,
                "isSyncLeftRight",
                "()Z"));
        s.add(method(
                "cubism.editor-model.auto-yure-config.root-direction",
                AutoYureConfigDouble.class,
                "getRootDirection",
                desc(RootDirectionDouble.class)));
        s.add(method("cubism.editor-model.auto-yure-config.flip", AutoYureConfigDouble.class, "isFlip", "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.auto-yure-status.class", internal(AutoYureStatusEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status.parameter",
                AutoYureStatusEntry.class,
                "getTargetParameter",
                desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status.undo-config",
                AutoYureStatusEntry.class,
                "getUndoConfig",
                desc(AutoYureStatusConfigDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status.redo-config",
                AutoYureStatusEntry.class,
                "getRedoConfig",
                desc(AutoYureStatusConfigDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status.target-extensions",
                AutoYureStatusEntry.class,
                "getTargetExtensions",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status-config.entries",
                AutoYureStatusConfigDouble.class,
                "getEntries",
                "()Ljava/util/List;"));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status-config.enabled",
                AutoYureStatusConfigDouble.class,
                "isEnabled",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status-config.sync-left-right",
                AutoYureStatusConfigDouble.class,
                "isSyncLeftRight",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status-config.root-direction",
                AutoYureStatusConfigDouble.class,
                "getRootDirection",
                desc(RootDirectionDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-yure-status-config.flip",
                AutoYureStatusConfigDouble.class,
                "isFlip",
                "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.deformer-original-shape.class",
                internal(DeformerOriginalShapeEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.deformer",
                DeformerOriginalShapeEntry.class,
                "getTargetDeformerSource",
                desc(WarpSourceDouble.class)));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.deformer-original-shape.undo-backup",
                internal(DeformerOriginalShapeEntry.class),
                "undoBackup",
                "L" + internal(OriginalShapeBackupDouble.class) + ";",
                2));
        s.add(StaticSelector.field(
                "cubism.editor-history.semantic.deformer-original-shape.redo-backup",
                internal(DeformerOriginalShapeEntry.class),
                "redoBackup",
                "L" + internal(OriginalShapeBackupDouble.class) + ";",
                2));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-positions",
                OriginalShapeBackupDouble.class,
                "getPositions",
                "()[F"));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-auto-refresh",
                OriginalShapeBackupDouble.class,
                "isAutoRefresh",
                "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-creation-method",
                OriginalShapeBackupDouble.class,
                "getCreationMethod",
                desc(CreationMethodDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.backup-available",
                OriginalShapeBackupDouble.class,
                "isAvailable",
                "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.auto-face-slider.class", internal(AutoFaceSliderEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-face-slider.before",
                AutoFaceSliderEntry.class,
                "getBeforeValue",
                "()I"));
        s.add(method(
                "cubism.editor-history.semantic.auto-face-slider.after",
                AutoFaceSliderEntry.class,
                "getAfterValue",
                "()Ljava/lang/Integer;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.art-path-brush-add-remove.class",
                internal(ArtPathBrushAddOrRemoveEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-add-remove.brush",
                ArtPathBrushAddOrRemoveEntry.class,
                "getBrush",
                desc(ArtPathBrushDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.art-path-brush-add-remove.is-add",
                ArtPathBrushAddOrRemoveEntry.class,
                "isAdd",
                "()Z"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.editor-extension-add-remove.class",
                internal(EditorExtensionAddOrRemoveEntry.class)));
        s.add(method(
                "cubism.editor-history.semantic.editor-extension-add-remove.extension",
                EditorExtensionAddOrRemoveEntry.class,
                "getExtension",
                desc(ExtensionDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.editor-extension-add-remove.is-add",
                EditorExtensionAddOrRemoveEntry.class,
                "isAdd",
                "()Z"));

        // Generic/opaque undoables (3)
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.lambda-undo.class", internal(LambdaUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.target-data",
                LambdaUndoDouble.class,
                "getTargetData",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.local-simple-undo.class", internal(LocalSimpleUndoDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.custom-empty-undo.class", internal(CustomEmptyUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.custom-empty-undo.custom-id",
                CustomEmptyUndoDouble.class,
                "getCustomID",
                "()Ljava/lang/String;"));

        return List.copyOf(s);
    }

    private static List<StaticSelector> closureAndTextureSelectors() {
        final ArrayList<StaticSelector> s = new ArrayList<>();
        for (final StaticSelector selector : allSelectors()) {
            final String alias = selector.alias();
            if ("cubism.editor-history.semantic.lambda-undo.class".equals(alias)
                    || "cubism.editor-history.semantic.lambda-undo.target-data".equals(alias)
                    || "cubism.editor-history.semantic.local-simple-undo.class".equals(alias)) {
                continue;
            }
            s.add(selector);
        }
        // Closure-aware LambdaUndo and LocalSimpleUndo doubles
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.lambda-undo.class", internal(ClosureLambdaUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.target-data",
                ClosureLambdaUndoDouble.class,
                "getTargetData",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.undo-func",
                ClosureLambdaUndoDouble.class,
                "getUndoFunc",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.lambda-undo.redo-func",
                ClosureLambdaUndoDouble.class,
                "getRedoFunc",
                "()Ljava/lang/Object;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.local-simple-undo.class",
                internal(ClosureLocalSimpleUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.local-simple-undo.on-undo",
                ClosureLocalSimpleUndoDouble.class,
                "getOnUndo",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.local-simple-undo.on-redo",
                ClosureLocalSimpleUndoDouble.class,
                "getOnRedo",
                "()Ljava/lang/Object;"));

        // Texture/PSD Stage 1 domain classes and identity selectors
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-atlas.class", internal(TextureAtlasDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.guid", TextureAtlasDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.guid", ModelImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layered-image-wrapper.class", internal(LayeredImageWrapperDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-model-image.class", internal(TextureInputModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-input-model-image.model-image-guid",
                TextureInputModelImageDouble.class,
                "getModelImageGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layer-selector-map.class", internal(LayerSelectorMapDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.model-image-filter-env.class", internal(ModelImageFilterEnvDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image-filter-env.current-image-guid",
                ModelImageFilterEnvDouble.class,
                "getCurrentImageGuid",
                desc(GuidDouble.class)));

        // AutoYure extension domain selectors
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.auto-yure-config-extension.class", internal(AutoYureConfigExtensionDouble.class)));
        s.add(method(
                "cubism.editor-model.editable-mesh-extension.owner",
                AutoYureConfigExtensionDouble.class,
                "getOwner",
                desc(ControllableBase.class)));

        return List.copyOf(s);
    }

    // ---- Test doubles ----

    public static class BaseUndoable {}

    public static class BaseAddOrRemove extends BaseUndoable {
        private final boolean add;
        private final int index;
        private final Object owner;

        BaseAddOrRemove(final boolean add, final int index, final Object owner) {
            this.add = add;
            this.index = index;
            this.owner = owner;
        }

        public boolean isAdd() {
            return add;
        }

        public int getInsertIndex() {
            return index;
        }

        public Object getOwner() {
            return owner;
        }
    }

    public static final class SyntheticFutureAddOrRemove extends BaseAddOrRemove {
        SyntheticFutureAddOrRemove(final boolean add, final int index) {
            super(add, index, new Object());
        }
    }

    public static final class TextureAtlasAddOrRemove extends BaseAddOrRemove {
        private final TextureAtlasDouble item;

        TextureAtlasAddOrRemove(final boolean add, final TextureAtlasDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public TextureAtlasDouble getItem() {
            return item;
        }
    }

    public static final class ModelImageAddOrRemove extends BaseAddOrRemove {
        private final ModelImageDouble item;

        ModelImageAddOrRemove(final boolean add, final ModelImageDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public ModelImageDouble getItem() {
            return item;
        }
    }

    public static final class ModelImageGroupAddOrRemove extends BaseAddOrRemove {
        private final ModelImageGroupDouble item;

        ModelImageGroupAddOrRemove(final boolean add, final ModelImageGroupDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public ModelImageGroupDouble getItem() {
            return item;
        }
    }

    public static final class RawImageAddOrRemove extends BaseAddOrRemove {
        private final LayeredImageDouble item;

        RawImageAddOrRemove(final boolean add, final LayeredImageDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public LayeredImageDouble getItem() {
            return item;
        }
    }

    public static final class LayeredImageWrapperDouble {
        private final LayeredImageDouble image;

        LayeredImageWrapperDouble(final LayeredImageDouble image) {
            this.image = image;
        }

        public LayeredImageDouble getImage() {
            return image;
        }
    }

    public static final class RawImageWrapperAddOrRemove extends BaseAddOrRemove {
        private final LayeredImageWrapperDouble item;

        RawImageWrapperAddOrRemove(final boolean add, final LayeredImageWrapperDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public LayeredImageWrapperDouble getItem() {
            return item;
        }
    }

    public static final class ChildLayerAddOrRemove extends BaseAddOrRemove {
        private final LayerEntryDouble item;

        ChildLayerAddOrRemove(final boolean add, final LayerEntryDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public LayerEntryDouble getItem() {
            return item;
        }
    }

    public static final class LayerInputAddOrRemove extends BaseAddOrRemove {
        private final GuidDouble guid;

        LayerInputAddOrRemove(final boolean add, final GuidDouble guid) {
            super(add, 0, new Object());
            this.guid = guid;
        }

        public GuidDouble getGuid() {
            return guid;
        }
    }

    public static final class ModelImageInputAddOrRemove extends BaseAddOrRemove {
        private final ModelImageDouble item;

        ModelImageInputAddOrRemove(final boolean add, final ModelImageDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public ModelImageDouble getItem() {
            return item;
        }
    }

    public static final class TrackAddOrRemove extends BaseAddOrRemove {
        private final TrackSourceDouble item;

        TrackAddOrRemove(final boolean add, final TrackSourceDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public TrackSourceDouble getItem() {
            return item;
        }
    }

    public static final class StepFrameAddOrRemove extends BaseAddOrRemove {
        private final AttrDouble item;

        StepFrameAddOrRemove(final boolean add, final AttrDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public AttrDouble getItem() {
            return item;
        }
    }

    public static final class ExtensionAddOrRemove extends BaseAddOrRemove {
        private final ExtensionDouble item;

        ExtensionAddOrRemove(final boolean add, final ExtensionDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public ExtensionDouble getItem() {
            return item;
        }
    }

    public static final class ParamCtrlGroupAddOrRemove extends BaseAddOrRemove {
        private final ParamCtrlGroupDouble item;

        ParamCtrlGroupAddOrRemove(final boolean add, final ParamCtrlGroupDouble item) {
            super(add, 0, new Object());
            this.item = item;
        }

        public ParamCtrlGroupDouble getItem() {
            return item;
        }
    }

    public static final class MarkerAttrAddOrRemove extends BaseAddOrRemove {
        private final AttrDouble targetAttr;

        MarkerAttrAddOrRemove(final boolean add, final AttrDouble targetAttr) {
            super(add, 0, targetAttr);
            this.targetAttr = targetAttr;
        }
    }

    public static final class AutoDeformerNodeAddOrRemove extends BaseAddOrRemove {
        AutoDeformerNodeAddOrRemove(final boolean add, final Object owner) {
            super(add, 0, owner);
        }
    }

    public static final class AutoDeformerIgnoreAddOrRemove extends BaseAddOrRemove {
        AutoDeformerIgnoreAddOrRemove(final boolean add, final Object owner) {
            super(add, 0, owner);
        }
    }

    public record GuidDouble(String value) {}

    public record IdDouble(String value) {}

    public static final class TextureAtlasDouble {
        private final GuidDouble guid;
        private final String name;

        TextureAtlasDouble(final String name) {
            this(name, name);
        }

        TextureAtlasDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class ModelImageDouble {
        private final GuidDouble guid;
        private final String name;

        ModelImageDouble(final String name) {
            this(name, name);
        }

        ModelImageDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class ModelImageGroupDouble {
        private final String name;

        ModelImageGroupDouble(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static final class LayeredImageDouble {
        private final GuidDouble guid;
        private final String name;

        LayeredImageDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class LayerEntryDouble {
        private final GuidDouble guid;
        private final String name;

        LayerEntryDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class TrackSourceDouble {
        private final GuidDouble guid;
        private final String name;

        TrackSourceDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class ExtensionDouble {
        private final GuidDouble guid;

        ExtensionDouble(final String guid) {
            this.guid = new GuidDouble(guid);
        }

        public GuidDouble getGuid() {
            return guid;
        }
    }

    public static final class ParamCtrlGroupDouble {
        private final GuidDouble headParamCtrlGuid;

        ParamCtrlGroupDouble(final String headGuid) {
            this.headParamCtrlGuid = new GuidDouble(headGuid);
        }

        public GuidDouble getHeadGuid() {
            return headParamCtrlGuid;
        }
    }

    public static final class AttrDouble {
        private final GuidDouble guid;
        private final String name;

        AttrDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class ArtPathBrushDouble {
        private final GuidDouble guid;
        private final String name;

        ArtPathBrushDouble(final String guid, final String name) {
            this.guid = new GuidDouble(guid);
            this.name = name;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static class ControllableBase {
        private final IdDouble id;
        private final String localName;

        ControllableBase(final String id, final String localName) {
            this.id = new IdDouble(id);
            this.localName = localName;
        }

        public IdDouble id() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }
    }

    public static final class ArtMeshDouble extends ControllableBase {
        ArtMeshDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class WarpSourceDouble extends ControllableBase {
        WarpSourceDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class RotationSourceDouble extends ControllableBase {
        RotationSourceDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class PartSourceDouble extends ControllableBase {
        PartSourceDouble(final String id, final String localName) {
            super(id, localName);
        }
    }

    public static final class WarpDeformerDouble {
        private final WarpSourceDouble source;

        WarpDeformerDouble(final WarpSourceDouble source) {
            this.source = source;
        }

        public WarpSourceDouble getSource() {
            return source;
        }
    }

    public static final class ChangeMorphTargetParamEntry extends BaseUndoable {
        private final Float oldValue;
        private final Float newValue;

        ChangeMorphTargetParamEntry(final float oldValue, final float newValue) {
            this.oldValue = oldValue;
            this.newValue = newValue;
        }

        public Float getOldKeyValue() {
            return oldValue;
        }

        public Float getNewKeyValue() {
            return newValue;
        }
    }

    public static final class AddMorphTargetEntry extends BaseUndoable {
        private final boolean add;
        private final ControllableBase obj;

        AddMorphTargetEntry(final boolean add, final ControllableBase obj) {
            this.add = add;
            this.obj = obj;
        }

        public boolean isAdd() {
            return add;
        }

        public ControllableBase getObj() {
            return obj;
        }
    }

    public static final class ChangeBaseParamValuesEntry extends BaseUndoable {
        private final Iterable<String> oldEntries;
        private final Iterable<String> newEntries;

        ChangeBaseParamValuesEntry(final Iterable<String> oldEntries, final Iterable<String> newEntries) {
            this.oldEntries = oldEntries;
            this.newEntries = newEntries;
        }

        public Iterable<String> getOldMapEntries() {
            return oldEntries;
        }

        public Iterable<String> getNewMapEntries() {
            return newEntries;
        }
    }

    public static final class EditFormAnimationEntry extends BaseUndoable {
        private final boolean local;
        private final int framePos;
        private final Map<?, ?> prevFrames;
        private final Map<?, ?> postFrames;
        private final List<GuidDouble> selectedGuids;

        EditFormAnimationEntry(
                final boolean local,
                final int framePos,
                final Map<?, ?> prevFrames,
                final Map<?, ?> postFrames,
                final List<GuidDouble> selectedGuids) {
            this.local = local;
            this.framePos = framePos;
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
            this.selectedGuids = selectedGuids;
        }

        public boolean isLocalFormAnimation() {
            return local;
        }

        public int getFramePos() {
            return framePos;
        }

        public Map<?, ?> getPrevFrames() {
            return prevFrames;
        }

        public Map<?, ?> getPostFrames() {
            return postFrames;
        }

        public List<GuidDouble> getSelectedGuids() {
            return selectedGuids;
        }
    }

    public static final class EditFormAnimationAllEntry extends BaseUndoable {
        @SuppressWarnings("unused")
        private final Map<?, ?> prevFrames;

        @SuppressWarnings("unused")
        private final Map<?, ?> postFrames;

        @SuppressWarnings("unused")
        private final Map<?, ?> prevLocalFrames;

        @SuppressWarnings("unused")
        private final Map<?, ?> postLocalFrames;

        EditFormAnimationAllEntry(
                final Map<?, ?> prevFrames,
                final Map<?, ?> postFrames,
                final Map<?, ?> prevLocalFrames,
                final Map<?, ?> postLocalFrames) {
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
            this.prevLocalFrames = prevLocalFrames;
            this.postLocalFrames = postLocalFrames;
        }
    }

    public static final class UpdateTextureAtlasEntry extends BaseUndoable {
        private final List<TextureAtlasDouble> before;
        private final List<TextureAtlasDouble> after;

        UpdateTextureAtlasEntry(final List<TextureAtlasDouble> before, final List<TextureAtlasDouble> after) {
            this.before = before;
            this.after = after;
        }

        public List<TextureAtlasDouble> getBeforeAtlases() {
            return before;
        }

        public List<TextureAtlasDouble> getAfterAtlases() {
            return after;
        }
    }

    public record ParamCtrlElementDouble(String guid) {}

    public static class ParamCtrlElementBase extends BaseUndoable {
        private final boolean add;
        private final Object element;

        ParamCtrlElementBase(final boolean add, final Object element) {
            this.add = add;
            this.element = element;
        }

        public boolean isAdd() {
            return add;
        }

        public GuidDouble getGuid(final Object elem) {
            return elem instanceof ParamCtrlElementDouble d ? new GuidDouble(d.guid()) : null;
        }
    }

    public static final class AddOrRemoveMarkerEntry extends ParamCtrlElementBase {
        AddOrRemoveMarkerEntry(final boolean add, final Object element) {
            super(add, element);
        }
    }

    public static final class AddOrRemovePointEntry extends ParamCtrlElementBase {
        AddOrRemovePointEntry(final boolean add, final Object element) {
            super(add, element);
        }
    }

    public enum RootDirectionDouble {
        TOP,
        BOTTOM
    }

    public enum CreationMethodDouble {
        AUTO,
        MANUAL
    }

    public static final class ParameterDouble {
        private final IdDouble id;

        ParameterDouble(final String id) {
            this.id = new IdDouble(id);
        }

        public IdDouble getId() {
            return id;
        }
    }

    public static final class AutoYureConfigDouble {
        private final boolean syncLeftRight;
        private final RootDirectionDouble rootDirection;
        private final boolean flip;

        AutoYureConfigDouble(final boolean syncLeftRight, final RootDirectionDouble rootDirection, final boolean flip) {
            this.syncLeftRight = syncLeftRight;
            this.rootDirection = rootDirection;
            this.flip = flip;
        }

        public boolean isSyncLeftRight() {
            return syncLeftRight;
        }

        public RootDirectionDouble getRootDirection() {
            return rootDirection;
        }

        public boolean isFlip() {
            return flip;
        }
    }

    public static final class AutoYureStatusConfigDouble {
        private final boolean enabled;
        private final boolean syncLeftRight;
        private final RootDirectionDouble rootDirection;
        private final boolean flip;
        private final List<?> entries;

        AutoYureStatusConfigDouble(
                final boolean enabled,
                final boolean syncLeftRight,
                final RootDirectionDouble rootDirection,
                final boolean flip,
                final List<?> entries) {
            this.enabled = enabled;
            this.syncLeftRight = syncLeftRight;
            this.rootDirection = rootDirection;
            this.flip = flip;
            this.entries = entries;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public boolean isSyncLeftRight() {
            return syncLeftRight;
        }

        public RootDirectionDouble getRootDirection() {
            return rootDirection;
        }

        public boolean isFlip() {
            return flip;
        }

        public List<?> getEntries() {
            return entries;
        }
    }

    public static final class OriginalShapeBackupDouble {
        private final boolean available;
        private final boolean autoRefresh;
        private final CreationMethodDouble creationMethod;
        private final float[] positions;

        OriginalShapeBackupDouble(
                final boolean available,
                final boolean autoRefresh,
                final CreationMethodDouble creationMethod,
                final float[] positions) {
            this.available = available;
            this.autoRefresh = autoRefresh;
            this.creationMethod = creationMethod;
            this.positions = positions;
        }

        public boolean isAvailable() {
            return available;
        }

        public boolean isAutoRefresh() {
            return autoRefresh;
        }

        public CreationMethodDouble getCreationMethod() {
            return creationMethod;
        }

        public float[] getPositions() {
            return positions;
        }
    }

    public static final class AutoYureManagerEntry extends BaseUndoable {
        private final WarpDeformerDouble deformer;
        private final AutoYureConfigDouble undoStatus;
        private final AutoYureConfigDouble redoStatus;
        private final ParameterDouble parameter;

        AutoYureManagerEntry(
                final WarpDeformerDouble deformer,
                final AutoYureConfigDouble undoStatus,
                final AutoYureConfigDouble redoStatus,
                final ParameterDouble parameter) {
            this.deformer = deformer;
            this.undoStatus = undoStatus;
            this.redoStatus = redoStatus;
            this.parameter = parameter;
        }

        public WarpDeformerDouble getTargetDeformer() {
            return deformer;
        }

        public AutoYureConfigDouble getUndoStatus() {
            return undoStatus;
        }

        public AutoYureConfigDouble getRedoStatus() {
            return redoStatus;
        }

        public ParameterDouble getTargetParameter() {
            return parameter;
        }
    }

    public static final class AutoYureStatusEntry extends BaseUndoable {
        private final GuidDouble parameter;
        private final AutoYureStatusConfigDouble undoConfig;
        private final AutoYureStatusConfigDouble redoConfig;
        private final List<?> targetExtensions;

        AutoYureStatusEntry(
                final GuidDouble parameter,
                final AutoYureStatusConfigDouble undoConfig,
                final AutoYureStatusConfigDouble redoConfig,
                final List<?> targetExtensions) {
            this.parameter = parameter;
            this.undoConfig = undoConfig;
            this.redoConfig = redoConfig;
            this.targetExtensions = targetExtensions;
        }

        public GuidDouble getTargetParameter() {
            return parameter;
        }

        public AutoYureStatusConfigDouble getUndoConfig() {
            return undoConfig;
        }

        public AutoYureStatusConfigDouble getRedoConfig() {
            return redoConfig;
        }

        public List<?> getTargetExtensions() {
            return targetExtensions;
        }
    }

    public static final class DeformerOriginalShapeEntry extends BaseUndoable {
        private final WarpSourceDouble deformer;

        @SuppressWarnings("unused")
        private final OriginalShapeBackupDouble undoBackup;

        @SuppressWarnings("unused")
        private final OriginalShapeBackupDouble redoBackup;

        DeformerOriginalShapeEntry(
                final WarpSourceDouble deformer,
                final OriginalShapeBackupDouble undoBackup,
                final OriginalShapeBackupDouble redoBackup) {
            this.deformer = deformer;
            this.undoBackup = undoBackup;
            this.redoBackup = redoBackup;
        }

        public WarpSourceDouble getTargetDeformerSource() {
            return deformer;
        }
    }

    public static final class AutoFaceSliderEntry extends BaseUndoable {
        private final int before;
        private final Integer after;

        AutoFaceSliderEntry(final int before, final Integer after) {
            this.before = before;
            this.after = after;
        }

        public int getBeforeValue() {
            return before;
        }

        public Integer getAfterValue() {
            return after;
        }
    }

    public static final class ArtPathBrushAddOrRemoveEntry extends BaseUndoable {
        private final boolean add;
        private final ArtPathBrushDouble brush;

        ArtPathBrushAddOrRemoveEntry(final boolean add, final ArtPathBrushDouble brush) {
            this.add = add;
            this.brush = brush;
        }

        public boolean isAdd() {
            return add;
        }

        public ArtPathBrushDouble getBrush() {
            return brush;
        }
    }

    public static final class EditorExtensionAddOrRemoveEntry extends BaseUndoable {
        private final boolean add;
        private final ExtensionDouble extension;

        EditorExtensionAddOrRemoveEntry(final boolean add, final ExtensionDouble extension) {
            this.add = add;
            this.extension = extension;
        }

        public boolean isAdd() {
            return add;
        }

        public ExtensionDouble getExtension() {
            return extension;
        }
    }

    public static final class LambdaUndoDouble extends BaseUndoable {
        private final AtomicInteger invocations;
        private final Object targetData;

        LambdaUndoDouble(final AtomicInteger invocations, final Object targetData) {
            this.invocations = invocations;
            this.targetData = targetData;
        }

        public Object getTargetData() {
            return targetData;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("undo() must never be invoked");
        }

        public void redo() {
            invocations.incrementAndGet();
            throw new AssertionError("redo() must never be invoked");
        }

        public Runnable getUndoFunc() {
            invocations.incrementAndGet();
            throw new AssertionError("getUndoFunc() must never be invoked");
        }

        public Runnable getRedoFunc() {
            invocations.incrementAndGet();
            throw new AssertionError("getRedoFunc() must never be invoked");
        }
    }

    public static final class LocalSimpleUndoDouble extends BaseUndoable {
        private final AtomicInteger invocations;

        LocalSimpleUndoDouble(final AtomicInteger invocations) {
            this.invocations = invocations;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("undo() must never be invoked");
        }

        public void redo() {
            invocations.incrementAndGet();
            throw new AssertionError("redo() must never be invoked");
        }
    }

    public static final class CustomEmptyUndoDouble extends BaseUndoable {
        private final String customId;

        CustomEmptyUndoDouble(final String customId) {
            this.customId = customId;
        }

        public String getCustomID() {
            return customId;
        }
    }

    public static final class UnknownFutureUndoable extends BaseUndoable {
        private final AtomicInteger invocations;

        UnknownFutureUndoable(final AtomicInteger invocations) {
            this.invocations = invocations;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("undo() must never be invoked");
        }
    }

    public static final class TextureInputModelImageDouble {
        private final GuidDouble modelImageGuid;

        TextureInputModelImageDouble(final String guid) {
            this.modelImageGuid = new GuidDouble(guid);
        }

        public GuidDouble getModelImageGuid() {
            return modelImageGuid;
        }
    }

    public static final class LayerSelectorMapDouble {}

    public static final class ModelImageFilterEnvDouble {
        private final GuidDouble currentImageGuid;

        ModelImageFilterEnvDouble(final String guid) {
            this.currentImageGuid = new GuidDouble(guid);
        }

        public GuidDouble getCurrentImageGuid() {
            return currentImageGuid;
        }
    }

    public static final class AutoYureConfigExtensionDouble {
        private final ControllableBase owner;

        AutoYureConfigExtensionDouble(final ControllableBase owner) {
            this.owner = owner;
        }

        public ControllableBase getOwner() {
            return owner;
        }
    }

    public static final class ClosureLambdaUndoDouble extends BaseUndoable {
        private final AtomicInteger invocations;
        private final Object targetData;
        private final Object undoFunc;
        private final Object redoFunc;

        ClosureLambdaUndoDouble(
                final AtomicInteger invocations,
                final Object targetData,
                final Object undoFunc,
                final Object redoFunc) {
            this.invocations = invocations;
            this.targetData = targetData;
            this.undoFunc = undoFunc;
            this.redoFunc = redoFunc;
        }

        public Object getTargetData() {
            return targetData;
        }

        public Object getUndoFunc() {
            return undoFunc;
        }

        public Object getRedoFunc() {
            return redoFunc;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("undo() must never be invoked");
        }

        public void redo() {
            invocations.incrementAndGet();
            throw new AssertionError("redo() must never be invoked");
        }
    }

    public static final class ClosureLocalSimpleUndoDouble extends BaseUndoable {
        private final AtomicInteger invocations;
        private final Object onUndo;
        private final Object onRedo;

        ClosureLocalSimpleUndoDouble(final AtomicInteger invocations, final Object onUndo, final Object onRedo) {
            this.invocations = invocations;
            this.onUndo = onUndo;
            this.onRedo = onRedo;
        }

        public Object getOnUndo() {
            return onUndo;
        }

        public Object getOnRedo() {
            return onRedo;
        }

        public void undo() {
            invocations.incrementAndGet();
            throw new AssertionError("undo() must never be invoked");
        }

        public void redo() {
            invocations.incrementAndGet();
            throw new AssertionError("redo() must never be invoked");
        }
    }

    public abstract static class NonExecutableClosureDouble {
        private final AtomicInteger invocations;

        NonExecutableClosureDouble(final AtomicInteger invocations) {
            this.invocations = invocations;
        }

        public Object invoke() {
            invocations.incrementAndGet();
            throw new AssertionError("closure invoke() must never be invoked");
        }

        public Object invoke(final Object arg) {
            invocations.incrementAndGet();
            throw new AssertionError("closure invoke(Object) must never be invoked");
        }
    }

    public static final class SceneHandlerClosureDouble extends NonExecutableClosureDouble {
        SceneHandlerClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class ParameterControllableClosureDouble extends NonExecutableClosureDouble {
        ParameterControllableClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class AutoYureLambdaClosureDouble extends NonExecutableClosureDouble {
        AutoYureLambdaClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class PhysicsGroupListClosureDouble extends NonExecutableClosureDouble {
        PhysicsGroupListClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class GraphEditorClosureDouble extends NonExecutableClosureDouble {
        GraphEditorClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class DeformPathClosureDouble extends NonExecutableClosureDouble {
        DeformPathClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }

    public static final class ModelTextureClosureDouble extends NonExecutableClosureDouble {
        @SuppressWarnings("unused")
        private final ModelImageDouble a;

        ModelTextureClosureDouble(final AtomicInteger invocations, final ModelImageDouble a) {
            super(invocations);
            this.a = a;
        }
    }

    public static final class AtlasSortClosureDouble extends NonExecutableClosureDouble {
        @SuppressWarnings("unused")
        private final TextureAtlasDouble a;

        AtlasSortClosureDouble(final AtomicInteger invocations, final TextureAtlasDouble a) {
            super(invocations);
            this.a = a;
        }
    }

    public static final class AtlasPartGuidClosureDouble extends NonExecutableClosureDouble {
        @SuppressWarnings("unused")
        private final TextureAtlasDouble a;

        AtlasPartGuidClosureDouble(final AtomicInteger invocations, final TextureAtlasDouble a) {
            super(invocations);
            this.a = a;
        }
    }

    public static final class UnmatchedClosureDouble extends NonExecutableClosureDouble {
        UnmatchedClosureDouble(final AtomicInteger invocations) {
            super(invocations);
        }
    }
}
