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
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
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

        final NativeHistoryDecodeResult sentinelAddResult =
                registry.decode(resolver, new SyntheticFutureAddOrRemove(true, -1), "Append future item");
        assertEquals(
                NativeHistoryDecodeResult.Outcome.DECODED,
                sentinelAddResult.outcome(),
                sentinelAddResult.diagnosticId());
        final HistoryEntryDetail sentinelAddDetail = sentinelAddResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, sentinelAddDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.ADD, sentinelAddDetail.changes().get(0).operation());
        assertEquals(
                "history.detail.add-remove-polymorphic-fallback",
                sentinelAddDetail.degradationCode().orElseThrow());

        final NativeHistoryDecodeResult sentinelRemoveResult =
                registry.decode(resolver, new SyntheticFutureAddOrRemove(false, -1), "Remove appended future item");
        assertEquals(
                NativeHistoryDecodeResult.Outcome.DECODED,
                sentinelRemoveResult.outcome(),
                sentinelRemoveResult.diagnosticId());
        final HistoryEntryDetail sentinelRemoveDetail =
                sentinelRemoveResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, sentinelRemoveDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                sentinelRemoveDetail.changes().get(0).operation());
        assertEquals(
                "history.detail.add-remove-polymorphic-fallback",
                sentinelRemoveDetail.degradationCode().orElseThrow());
    }

    @Test
    void groupUndoWrappingSentinelIndexAddOrRemoveChildrenDecodesAtFullDetail() {
        final VerifiedMemberResolver resolver = resolver(selectorsWithGroup());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GroupUndoDouble multiChildGroup = new GroupUndoDouble(List.of(
                new StepFrameAddOrRemove(true, new AttrDouble("step-12", "Step12")),
                new LayerInputAddOrRemove(true, new GuidDouble("layer-in-1")),
                new ModelImageInputAddOrRemove(false, new ModelImageDouble("InputImg")),
                new ChildLayerAddOrRemove(true, new LayerEntryDouble("layer-1", "HeadLayer")),
                new ExtensionAddOrRemove(true, new ExtensionDouble("ext-1"))));
        final HistoryEntryDetail multiDetail =
                decodeOk(registry, resolver, multiChildGroup, "Batch add/remove with sentinel index");
        assertEquals(HistoryAction.DetailLevel.FULL, multiDetail.detailLevel());
        assertTrue(
                multiDetail.degradationCode().isEmpty(),
                "Expected no history.detail.group-partial degradation, got: " + multiDetail.degradationCode());
        final HistoryGroup group = multiDetail.group().orElseThrow();
        assertEquals(5, group.children().size());
        assertTrue(
                group.children().stream().allMatch(child -> child.detailLevel() == HistoryAction.DetailLevel.FULL),
                "All sentinel-index AddOrRemove children should decode at FULL detail");

        final GroupUndoDouble singleChildGroup =
                new GroupUndoDouble(List.of(new StepFrameAddOrRemove(true, new AttrDouble("step-99", "Step99"))));
        final HistoryEntryDetail hoistedDetail =
                decodeOk(registry, resolver, singleChildGroup, "Single sentinel step frame");
        assertEquals(HistoryAction.DetailLevel.FULL, hoistedDetail.detailLevel());
        assertTrue(hoistedDetail.degradationCode().isEmpty());
        assertEquals(1, hoistedDetail.targets().size());
        assertEquals("STEP_FRAME", hoistedDetail.targets().get(0).type());
        assertEquals("step-99", hoistedDetail.targets().get(0).id().orElseThrow());
        assertEquals(HistoryChange.Operation.ADD, hoistedDetail.changes().get(0).operation());
    }

    @Test
    void addOrRemoveRejectsIndicesBelowSentinelAndInvalidShapeTypes() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final NativeHistoryDecodeResult descriptorTooLow = registry.decode(
                resolver,
                new StepFrameAddOrRemove(true, -2, new AttrDouble("step-bad", "StepBad")),
                "Corrupted descriptor index");
        assertEquals(NativeHistoryDecodeResult.Outcome.FAILED, descriptorTooLow.outcome());
        assertEquals("history.detail.add-remove-shape-invalid", descriptorTooLow.diagnosticId());
        assertTrue(descriptorTooLow.detail().isEmpty());

        final NativeHistoryDecodeResult polymorphicTooLow =
                registry.decode(resolver, new SyntheticFutureAddOrRemove(false, -2), "Corrupted polymorphic index");
        assertEquals(NativeHistoryDecodeResult.Outcome.FAILED, polymorphicTooLow.outcome());
        assertEquals("history.detail.add-remove-shape-invalid", polymorphicTooLow.diagnosticId());
        assertTrue(polymorphicTooLow.detail().isEmpty());

        final VerifiedMemberResolver malformedResolver = resolver(List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.add-remove.class", internal(MalformedAddOrRemove.class)),
                method(
                        "cubism.editor-history.semantic.add-remove.owner",
                        MalformedAddOrRemove.class,
                        "getOwner",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.add-remove.index",
                        MalformedAddOrRemove.class,
                        "getInsertIndex",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.add-remove.is-add",
                        MalformedAddOrRemove.class,
                        "isAdd",
                        "()Ljava/lang/Object;")));

        final NativeHistoryDecodeResult badIndexType = registry.decode(
                malformedResolver, new MalformedAddOrRemove(Boolean.TRUE, "bad-index"), "Bad index type");
        assertEquals(NativeHistoryDecodeResult.Outcome.FAILED, badIndexType.outcome());
        assertEquals("history.detail.add-remove-shape-invalid", badIndexType.diagnosticId());

        final NativeHistoryDecodeResult badAddType =
                registry.decode(malformedResolver, new MalformedAddOrRemove("not-boolean", -1), "Bad add type");
        assertEquals(NativeHistoryDecodeResult.Outcome.FAILED, badAddType.outcome());
        assertEquals("history.detail.add-remove-shape-invalid", badAddType.diagnosticId());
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
        assertEquals(1, mtParam.changes().size());
        assertEquals("keyValue", mtParam.changes().get(0).property().orElseThrow());
        assertEquals("0.25", mtParam.changes().get(0).before().orElseThrow());
        assertEquals("0.75", mtParam.changes().get(0).after().orElseThrow());

        final HistoryEntryDetail mtParamRebind = decodeOk(
                registry,
                resolver,
                new ChangeMorphTargetParamEntry(
                        new GuidDouble("param-guid-old"), new GuidDouble("param-guid-new"), 0.5f, 0.5f),
                "Morph param rebind");
        assertEquals(HistoryAction.DetailLevel.FULL, mtParamRebind.detailLevel());
        assertEquals(1, mtParamRebind.changes().size());
        assertEquals("parameterGuid", mtParamRebind.changes().get(0).property().orElseThrow());
        assertEquals("param-guid-old", mtParamRebind.changes().get(0).before().orElseThrow());
        assertEquals("param-guid-new", mtParamRebind.changes().get(0).after().orElseThrow());
        assertEquals(
                CubismOperation.UPDATE_BLEND_SHAPE_BINDING,
                NativeHistoryOperations.resolve(mtParamRebind).operation());

        final NativeHistoryDecodeResult mtParamNoChange = registry.decode(
                resolver,
                new ChangeMorphTargetParamEntry(
                        new GuidDouble("param-guid-same"), new GuidDouble("param-guid-same"), 0.5f, 0.5f),
                "Morph param noop");
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, mtParamNoChange.outcome());

        final HistoryEntryDetail mtAdd = decodeOk(
                registry,
                resolver,
                new AddMorphTargetEntry(true, new ArtMeshDouble("mesh-9", "EyeMesh")),
                "Add morph target");
        assertEquals(HistoryAction.DetailLevel.FULL, mtAdd.detailLevel());
        assertEquals(HistoryChange.Operation.ADD, mtAdd.changes().get(0).operation());
        assertEquals("DRAWABLE_MORPH_TARGET", mtAdd.targets().get(0).type());
        assertEquals("mesh-9", mtAdd.targets().get(0).id().orElseThrow());
        assertEquals(
                CubismOperation.CREATE_DRAWABLE_MORPH_KEYFORM,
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
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ROOT",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "ENUM_YURE_ROOT_DIR_TOP")),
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
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ROOT",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "ENUM_YURE_ROOT_DIR_BOTTOM")),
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
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ROOT",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "ENUM_YURE_ROOT_DIR_TOP")),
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
                        dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                "AUTO_YURE_ROOT",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "ENUM_YURE_ROOT_DIR_BOTTOM")),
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
                                true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f, 2f, 3f}),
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
                                "ORIGINAL_SHAPE_METHOD",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "ENUM_ORIGINAL_SHAPE_METHOD_DEFORMER_CREATED")),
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
                                "ORIGINAL_SHAPE_METHOD",
                                dev.turboism.sdk.cubism.history.HistoryVocabulary.encodeValueToken(
                                        "ENUM_ORIGINAL_SHAPE_METHOD_MANUAL")),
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

        // DeformerOriginalShapeUndo: null backups without live-read permission -> PARTIAL post-state-unavailable
        final HistoryEntryDetail origShapeNull = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(new WarpSourceDouble("warp-8", "FaceWarp"), null, null),
                "Original shape null");
        assertEquals(HistoryAction.DetailLevel.PARTIAL, origShapeNull.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                origShapeNull.degradationCode().orElseThrow());
    }

    @Test
    void autoFaceSliderLivePostStateAndDegradationGuard() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        // 1. Populated afterValue -> FULL without touching live slider
        final AtomicInteger liveReadsPopulated = new AtomicInteger();
        final AutoFaceSliderEntry populated = new AutoFaceSliderEntry(
                10, 90, new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(99, liveReadsPopulated)));
        final HistoryEntryDetail populatedDetail = decodeOk(registry, resolver, populated, "Auto face populated", true);
        assertEquals(HistoryAction.DetailLevel.FULL, populatedDetail.detailLevel());
        assertTrue(populatedDetail.degradationCode().isEmpty());
        assertEquals("10", populatedDetail.changes().get(0).before().orElseThrow());
        assertEquals("90", populatedDetail.changes().get(0).after().orElseThrow());
        assertEquals(0, liveReadsPopulated.get(), "populated afterValue must not touch live slider");

        // 2. Freshly committed (after == null) with livePostStateAllowed == true at depth 0 -> reads live slider ->
        // FULL
        final AtomicInteger liveReadsTip = new AtomicInteger();
        final AutoFaceSliderEntry freshTip = new AutoFaceSliderEntry(
                15, null, new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(75, liveReadsTip)));
        final HistoryEntryDetail tipDetail = decodeOk(registry, resolver, freshTip, "Auto face tip", true);
        assertEquals(HistoryAction.DetailLevel.FULL, tipDetail.detailLevel());
        assertTrue(tipDetail.degradationCode().isEmpty());
        assertEquals("AUTO_FACE_DEFORMER", tipDetail.targets().get(0).type());
        assertEquals("sliderValue", tipDetail.changes().get(0).property().orElseThrow());
        assertEquals("15", tipDetail.changes().get(0).before().orElseThrow());
        assertEquals("75", tipDetail.changes().get(0).after().orElseThrow());
        assertEquals(1, liveReadsTip.get());

        // 3a. livePostStateAllowed == false -> does not touch live slider -> PARTIAL + post-state-unavailable
        final AtomicInteger liveReadsDisallowed = new AtomicInteger();
        final AutoFaceSliderEntry nonTip = new AutoFaceSliderEntry(
                15, null, new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(75, liveReadsDisallowed)));
        final HistoryEntryDetail nonTipDetail = decodeOk(registry, resolver, nonTip, "Auto face non-tip", false);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipDetail.detailLevel());
        assertEquals("AUTO_FACE_DEFORMER", nonTipDetail.targets().get(0).type());
        assertTrue(nonTipDetail.changes().isEmpty());
        assertEquals(
                "history.detail.post-state-unavailable",
                nonTipDetail.degradationCode().orElseThrow());
        assertEquals(0, liveReadsDisallowed.get(), "disallowed live read must not touch live slider");

        // 3b. Nested inside GroupUndo (depth > 0): live read is governed by context.mayReadLiveTarget(entry).
        // When permitted (not withheld), reads live slider -> FULL; when withheld by WriterScan -> PARTIAL.
        final AtomicInteger liveReadsNested = new AtomicInteger();
        final AutoFaceSliderEntry nested = new AutoFaceSliderEntry(
                15, null, new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(75, liveReadsNested)));
        final NativeHistoryDecodeResult nestedAllowedResult =
                registry.decode(nested, "Auto face nested allowed", new NativeHistoryDecodeContext(resolver, true), 1);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nestedAllowedResult.outcome());
        final HistoryEntryDetail nestedAllowedDetail =
                nestedAllowedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, nestedAllowedDetail.detailLevel());
        assertTrue(nestedAllowedDetail.degradationCode().isEmpty());
        assertEquals("15", nestedAllowedDetail.changes().get(0).before().orElseThrow());
        assertEquals("75", nestedAllowedDetail.changes().get(0).after().orElseThrow());
        assertEquals(1, liveReadsNested.get(), "permitted nested live read must read live slider");

        final AtomicInteger liveReadsNestedWithheld = new AtomicInteger();
        final AutoFaceSliderEntry nestedWithheld = new AutoFaceSliderEntry(
                15, null, new AutoFaceSliderObjDouble(new AutoFaceSliderControlDouble(75, liveReadsNestedWithheld)));
        final NativeHistoryDecodeContext withheldContext = new NativeHistoryDecodeContext(resolver, true);
        withheldContext.withholdLivePostState(nestedWithheld);
        final NativeHistoryDecodeResult nestedWithheldResult =
                registry.decode(nestedWithheld, "Auto face nested withheld", withheldContext, 1);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nestedWithheldResult.outcome());
        final HistoryEntryDetail nestedWithheldDetail =
                nestedWithheldResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nestedWithheldDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                nestedWithheldDetail.degradationCode().orElseThrow());
        assertEquals(0, liveReadsNestedWithheld.get(), "withheld nested entry must not read live slider");

        // 4a. Live target missing (getObj() == null) -> PARTIAL + post-state-unavailable
        final HistoryEntryDetail missingObjDetail =
                decodeOk(registry, resolver, new AutoFaceSliderEntry(15, null, null), "Auto face missing obj", true);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, missingObjDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                missingObjDetail.degradationCode().orElseThrow());

        // 4b. Optional live-read selectors absent -> PARTIAL + post-state-unavailable
        final List<StaticSelector> withoutLiveSelectors = allSelectors().stream()
                .filter(sel -> !sel.alias().equals("cubism.editor-history.semantic.auto-face-slider.slider-value"))
                .toList();
        final HistoryEntryDetail missingSelectorDetail =
                decodeOk(registry, resolver(withoutLiveSelectors), freshTip, "Auto face missing selector", true);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, missingSelectorDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                missingSelectorDetail.degradationCode().orElseThrow());
    }

    @Test
    void deformerOriginalShapeLivePostStateAndDegradationGuard() {
        final VerifiedMemberResolver resolver = resolver(allSelectors());
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final OriginalShapeBackupDouble undoBackup = new OriginalShapeBackupDouble(
                true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {0f, 1f, 2f, 3f});
        final OriginalShapeBackupDouble redoBackup = new OriginalShapeBackupDouble(
                true, true, CreationMethodDouble.MANUAL, new float[] {0f, 1f, 2f, 3f, 4f, 5f});

        // 1. Populated redoBackup -> FULL without touching live extensions
        final AtomicInteger liveReadsPopulated = new AtomicInteger();
        final WarpSourceDouble deformerPopulated = new WarpSourceDouble(
                "warp-9",
                "BodyWarp",
                List.of(new OriginalShapeExtensionDouble(redoBackup, liveReadsPopulated)),
                liveReadsPopulated);
        final HistoryEntryDetail populatedDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerPopulated, undoBackup, redoBackup),
                "Original shape populated",
                true);
        assertEquals(HistoryAction.DetailLevel.FULL, populatedDetail.detailLevel());
        assertTrue(populatedDetail.degradationCode().isEmpty());
        assertEquals("warp-9", populatedDetail.targets().get(0).id().orElseThrow());
        assertEquals(0, liveReadsPopulated.get(), "populated redoBackup must not touch live extensions");

        // 2. Freshly committed (redoBackup == null) with livePostStateAllowed == true at depth 0 -> reads live
        // extension -> FULL
        final AtomicInteger liveReadsTip = new AtomicInteger();
        final WarpSourceDouble deformerTip = new WarpSourceDouble(
                "warp-10",
                "HeadWarp",
                List.of(new Object(), new OriginalShapeExtensionDouble(redoBackup, liveReadsTip)),
                liveReadsTip);
        final HistoryEntryDetail tipDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerTip, undoBackup, null),
                "Original shape tip",
                true);
        assertEquals(HistoryAction.DetailLevel.FULL, tipDetail.detailLevel());
        assertTrue(tipDetail.degradationCode().isEmpty());
        assertEquals("WARP_DEFORMER", tipDetail.targets().get(0).type());
        assertEquals("warp-10", tipDetail.targets().get(0).id().orElseThrow());
        assertEquals("originalShape", tipDetail.changes().get(0).property().orElseThrow());
        assertTrue(tipDetail.changes().get(0).after().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));
        assertTrue(liveReadsTip.get() > 0);

        // 3a. livePostStateAllowed == false -> does not touch live extensions -> PARTIAL + post-state-unavailable
        final AtomicInteger liveReadsDisallowed = new AtomicInteger();
        final WarpSourceDouble deformerNonTip = new WarpSourceDouble(
                "warp-11",
                "ArmWarp",
                List.of(new OriginalShapeExtensionDouble(redoBackup, liveReadsDisallowed)),
                liveReadsDisallowed);
        final HistoryEntryDetail nonTipDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerNonTip, undoBackup, null),
                "Original shape non-tip",
                false);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipDetail.detailLevel());
        assertEquals("warp-11", nonTipDetail.targets().get(0).id().orElseThrow());
        assertTrue(nonTipDetail.changes().isEmpty());
        assertEquals(
                "history.detail.post-state-unavailable",
                nonTipDetail.degradationCode().orElseThrow());
        assertEquals(0, liveReadsDisallowed.get(), "disallowed live read must not touch live extensions");

        // 3b. Nested inside GroupUndo (depth > 0): live read is governed by context.mayReadLiveTarget(entry).
        // When permitted (not withheld), reads live extension -> FULL; when withheld by WriterScan -> PARTIAL.
        final AtomicInteger liveReadsNested = new AtomicInteger();
        final WarpSourceDouble deformerNested = new WarpSourceDouble(
                "warp-12",
                "HairWarp",
                List.of(new OriginalShapeExtensionDouble(redoBackup, liveReadsNested)),
                liveReadsNested);
        final NativeHistoryDecodeResult nestedAllowedResult = registry.decode(
                new DeformerOriginalShapeEntry(deformerNested, undoBackup, null),
                "Original shape nested allowed",
                new NativeHistoryDecodeContext(resolver, true),
                1);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nestedAllowedResult.outcome());
        final HistoryEntryDetail nestedAllowedDetail =
                nestedAllowedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, nestedAllowedDetail.detailLevel());
        assertTrue(nestedAllowedDetail.degradationCode().isEmpty());
        assertTrue(nestedAllowedDetail.changes().get(0).after().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));
        assertTrue(liveReadsNested.get() > 0, "permitted nested live read must read live extensions");

        final AtomicInteger liveReadsNestedWithheld = new AtomicInteger();
        final WarpSourceDouble deformerNestedWithheld = new WarpSourceDouble(
                "warp-12b",
                "HairWarpWithheld",
                List.of(new OriginalShapeExtensionDouble(redoBackup, liveReadsNestedWithheld)),
                liveReadsNestedWithheld);
        final DeformerOriginalShapeEntry nestedWithheldEntry =
                new DeformerOriginalShapeEntry(deformerNestedWithheld, undoBackup, null);
        final NativeHistoryDecodeContext withheldContext = new NativeHistoryDecodeContext(resolver, true);
        withheldContext.withholdLivePostState(nestedWithheldEntry);
        final NativeHistoryDecodeResult nestedWithheldResult =
                registry.decode(nestedWithheldEntry, "Original shape nested withheld", withheldContext, 1);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nestedWithheldResult.outcome());
        final HistoryEntryDetail nestedWithheldDetail =
                nestedWithheldResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nestedWithheldDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                nestedWithheldDetail.degradationCode().orElseThrow());
        assertEquals(0, liveReadsNestedWithheld.get(), "withheld nested entry must not read live extensions");

        // 4a. Live extension missing or original shape deleted (getOriginalShape() == null) with undoBackup != null
        // -> FULL + REMOVE (before preserved, after empty)
        final WarpSourceDouble deformerNoExt = new WarpSourceDouble("warp-13", "NoExtWarp", List.of(), null);
        final HistoryEntryDetail noExtDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerNoExt, undoBackup, null),
                "Original shape no ext",
                true);
        assertEquals(HistoryAction.DetailLevel.FULL, noExtDetail.detailLevel());
        assertTrue(noExtDetail.degradationCode().isEmpty());
        assertEquals(1, noExtDetail.changes().size());
        assertEquals(
                HistoryChange.Operation.REMOVE, noExtDetail.changes().get(0).operation());
        assertEquals("originalShape", noExtDetail.changes().get(0).property().orElseThrow());
        assertTrue(noExtDetail.changes().get(0).before().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));
        assertTrue(noExtDetail.changes().get(0).after().isEmpty());
        assertEquals(
                HistoryEditContext.Kind.OBJECT,
                noExtDetail.changes().get(0).context().kind());

        final WarpSourceDouble deformerDeletedShape = new WarpSourceDouble(
                "warp-14", "DeletedShapeWarp", List.of(new OriginalShapeExtensionDouble(null, null)), null);
        final HistoryEntryDetail deletedShapeDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerDeletedShape, undoBackup, null),
                "Original shape deleted",
                true);
        assertEquals(HistoryAction.DetailLevel.FULL, deletedShapeDetail.detailLevel());
        assertTrue(deletedShapeDetail.degradationCode().isEmpty());
        assertEquals(1, deletedShapeDetail.changes().size());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                deletedShapeDetail.changes().get(0).operation());
        assertEquals(
                "originalShape", deletedShapeDetail.changes().get(0).property().orElseThrow());
        assertTrue(deletedShapeDetail.changes().get(0).before().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));
        assertTrue(deletedShapeDetail.changes().get(0).after().isEmpty());

        // 4b. Optional live-read selectors absent -> PARTIAL + post-state-unavailable
        final List<StaticSelector> withoutExtSelectors = allSelectors().stream()
                .filter(sel -> !sel.alias()
                        .equals("cubism.editor-history.semantic.deformer-original-shape.extension-original-shape"))
                .toList();
        final HistoryEntryDetail missingSelectorDetail = decodeOk(
                registry,
                resolver(withoutExtSelectors),
                new DeformerOriginalShapeEntry(deformerTip, undoBackup, null),
                "Original shape missing selector",
                true);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, missingSelectorDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                missingSelectorDetail.degradationCode().orElseThrow());

        // 4c. No original shape before or after (null -> null) -> Outcome.NO_CHANGE
        final NativeHistoryDecodeResult noExtNoChange = registry.decode(
                resolver, new DeformerOriginalShapeEntry(deformerNoExt, null, null), "Grid edit no ext", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, noExtNoChange.outcome());
        assertEquals("history.detail.original-shape-no-change", noExtNoChange.diagnosticId());

        final NativeHistoryDecodeResult nullExtShapeNoChange = registry.decode(
                resolver,
                new DeformerOriginalShapeEntry(deformerDeletedShape, null, null),
                "Grid edit null shape",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, nullExtShapeNoChange.outcome());
        assertEquals("history.detail.original-shape-no-change", nullExtShapeNoChange.diagnosticId());

        // 4d. Creating an original shape (null -> present) -> FULL + ADD
        final HistoryEntryDetail createdLiveDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerTip, null, null),
                "Original shape created live",
                true);
        assertEquals(HistoryAction.DetailLevel.FULL, createdLiveDetail.detailLevel());
        assertTrue(createdLiveDetail.degradationCode().isEmpty());
        assertEquals(
                HistoryChange.Operation.ADD, createdLiveDetail.changes().get(0).operation());
        assertEquals(
                "originalShape", createdLiveDetail.changes().get(0).property().orElseThrow());
        assertTrue(createdLiveDetail.changes().get(0).before().isEmpty());
        assertTrue(createdLiveDetail.changes().get(0).after().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));

        // 4e. present -> present with identical summary text must stay SET (never collapsed to NO_CHANGE)
        final OriginalShapeBackupDouble sameSummaryAfter = new OriginalShapeBackupDouble(
                true, false, CreationMethodDouble.DEFORMER_CREATED, new float[] {9f, 8f, 7f, 6f});
        final HistoryEntryDetail sameSummaryDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerPopulated, undoBackup, sameSummaryAfter),
                "Original shape vertices updated",
                true);
        assertEquals(HistoryAction.DetailLevel.FULL, sameSummaryDetail.detailLevel());
        assertEquals(
                HistoryChange.Operation.SET, sameSummaryDetail.changes().get(0).operation());
        assertEquals(
                sameSummaryDetail.changes().get(0).before(),
                sameSummaryDetail.changes().get(0).after());

        // 4f. canRedo == true with redoBackup == null -> ABSENT without touching live target even off-tip
        final AtomicInteger liveReadsCanRedo = new AtomicInteger();
        final WarpSourceDouble deformerAfterUndo = new WarpSourceDouble(
                "warp-15",
                "UndoneClearWarp",
                List.of(new OriginalShapeExtensionDouble(undoBackup, liveReadsCanRedo)),
                liveReadsCanRedo);
        final HistoryEntryDetail canRedoRemoveDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerAfterUndo, undoBackup, null, true),
                "Original shape cleared then undone",
                false);
        assertEquals(HistoryAction.DetailLevel.FULL, canRedoRemoveDetail.detailLevel());
        assertTrue(canRedoRemoveDetail.degradationCode().isEmpty());
        assertEquals(
                HistoryChange.Operation.REMOVE,
                canRedoRemoveDetail.changes().get(0).operation());
        assertTrue(canRedoRemoveDetail.changes().get(0).before().orElseThrow().contains("ORIGINAL_SHAPE_POSITIONS"));
        assertTrue(canRedoRemoveDetail.changes().get(0).after().isEmpty());
        assertEquals(0, liveReadsCanRedo.get(), "canRedo == true with null redoBackup must not read live extensions");

        final NativeHistoryDecodeResult canRedoNoChange = registry.decode(
                resolver,
                new DeformerOriginalShapeEntry(deformerAfterUndo, null, null, true),
                "Original shape null->null undone",
                false);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, canRedoNoChange.outcome());
        assertEquals("history.detail.original-shape-no-change", canRedoNoChange.diagnosticId());
        assertEquals(0, liveReadsCanRedo.get(), "canRedo == true null->null must not read live extensions");

        // 4g. UNAVAILABLE fail-closed cases: null deformer, null extensions list, or extension read throwing
        final HistoryEntryDetail nullDeformerDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(null, undoBackup, null),
                "Original shape null deformer",
                true);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullDeformerDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                nullDeformerDetail.degradationCode().orElseThrow());

        final WarpSourceDouble deformerNullExtList = new WarpSourceDouble("warp-16", "NullExtListWarp", null, null);
        final HistoryEntryDetail nullExtListDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerNullExtList, undoBackup, null),
                "Original shape null extensions list",
                true);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullExtListDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                nullExtListDetail.degradationCode().orElseThrow());

        final WarpSourceDouble deformerThrowingExt = new WarpSourceDouble(
                "warp-17", "ThrowingExtWarp", List.of(new OriginalShapeExtensionDouble(null, null, true)), null);
        final HistoryEntryDetail throwingExtDetail = decodeOk(
                registry,
                resolver,
                new DeformerOriginalShapeEntry(deformerThrowingExt, undoBackup, null),
                "Original shape throwing ext",
                true);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, throwingExtDetail.detailLevel());
        assertEquals(
                "history.detail.post-state-unavailable",
                throwingExtDetail.degradationCode().orElseThrow());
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
            assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel(), "detailLevel for " + entry.getClass());
            assertTrue(detail.degradationCode().isEmpty(), "degradationCode for " + entry.getClass());
            assertEquals(
                    expectedTargetId, detail.targets().get(0).id().orElseThrow(), "targetId for " + entry.getClass());
        } else {
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL, detail.detailLevel(), "detailLevel for " + entry.getClass());
            assertTrue(detail.targets().get(0).id().isEmpty(), "targetId for " + entry.getClass());
            assertEquals(
                    "history.detail.native-target-unavailable",
                    detail.degradationCode().orElseThrow(),
                    "degradationCode for " + entry.getClass());
        }
    }

    private static HistoryEntryDetail decodeOk(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String presentationName) {
        return decodeOk(registry, resolver, entry, presentationName, false);
    }

    private static HistoryEntryDetail decodeOk(
            final NativeHistoryDecoderRegistry registry,
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String presentationName,
            final boolean livePostStateAllowed) {
        final NativeHistoryDecodeResult result =
                registry.decode(resolver, entry, presentationName, livePostStateAllowed);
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

    private static List<StaticSelector> selectorsWithGroup() {
        final ArrayList<StaticSelector> s = new ArrayList<>(allSelectors());
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.group.class", internal(GroupUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.group.edits", GroupUndoDouble.class, "getEdits", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.group.count", GroupUndoDouble.class, "getCount", "()I"));
        s.add(method(
                "cubism.editor-history.entry.presentation-name",
                BaseUndoable.class,
                "getPresentationName",
                "()Ljava/lang/String;"));
        return s;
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
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.old-parameter-guid",
                ChangeMorphTargetParamEntry.class,
                "getOldParameterGuid",
                desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.morph-target-param.new-parameter-guid",
                ChangeMorphTargetParamEntry.class,
                "getNewParameterGuid",
                desc(GuidDouble.class)));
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
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.extensions",
                ControllableBase.class,
                "getExtensions",
                "()Ljava/util/List;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.deformer-original-shape.extension-class",
                internal(OriginalShapeExtensionDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.deformer-original-shape.extension-original-shape",
                OriginalShapeExtensionDouble.class,
                "getOriginalShape",
                desc(OriginalShapeBackupDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.undoable.can-redo",
                DeformerOriginalShapeEntry.class,
                "canRedo",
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
        s.add(method(
                "cubism.editor-history.semantic.auto-face-slider.obj",
                AutoFaceSliderEntry.class,
                "getObj",
                desc(AutoFaceSliderObjDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-face-slider.slider",
                AutoFaceSliderObjDouble.class,
                "b",
                desc(AutoFaceSliderControlDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.auto-face-slider.slider-value",
                AutoFaceSliderControlDouble.class,
                "getValue",
                "()I"));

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

    // ---- Test doubles ----

    public static class BaseUndoable {
        public String getPresentationName() {
            return "Undoable";
        }
    }

    public static final class GroupUndoDouble extends BaseUndoable {
        private final List<Object> edits;

        GroupUndoDouble(final List<Object> edits) {
            this.edits = edits;
        }

        public List<Object> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }

    public static final class MalformedAddOrRemove extends BaseUndoable {
        private final Object add;
        private final Object index;

        MalformedAddOrRemove(final Object add, final Object index) {
            this.add = add;
            this.index = index;
        }

        public Object isAdd() {
            return add;
        }

        public Object getInsertIndex() {
            return index;
        }

        public Object getOwner() {
            return new Object();
        }
    }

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
            super(add, -1, new Object());
            this.item = item;
        }

        public LayerEntryDouble getItem() {
            return item;
        }
    }

    public static final class LayerInputAddOrRemove extends BaseAddOrRemove {
        private final GuidDouble guid;

        LayerInputAddOrRemove(final boolean add, final GuidDouble guid) {
            super(add, -1, new Object());
            this.guid = guid;
        }

        public GuidDouble getGuid() {
            return guid;
        }
    }

    public static final class ModelImageInputAddOrRemove extends BaseAddOrRemove {
        private final ModelImageDouble item;

        ModelImageInputAddOrRemove(final boolean add, final ModelImageDouble item) {
            super(add, -1, new Object());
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
            this(add, -1, item);
        }

        StepFrameAddOrRemove(final boolean add, final int index, final AttrDouble item) {
            super(add, index, new Object());
            this.item = item;
        }

        public AttrDouble getItem() {
            return item;
        }
    }

    public static final class ExtensionAddOrRemove extends BaseAddOrRemove {
        private final ExtensionDouble item;

        ExtensionAddOrRemove(final boolean add, final ExtensionDouble item) {
            super(add, -1, new Object());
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
            super(add, -1, owner);
        }
    }

    public static final class AutoDeformerIgnoreAddOrRemove extends BaseAddOrRemove {
        AutoDeformerIgnoreAddOrRemove(final boolean add, final Object owner) {
            super(add, -1, owner);
        }
    }

    public record GuidDouble(String value) {}

    public record IdDouble(String value) {}

    public static final class TextureAtlasDouble {
        private final String name;

        TextureAtlasDouble(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static final class ModelImageDouble {
        private final String name;

        ModelImageDouble(final String name) {
            this.name = name;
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
        private final List<?> extensions;
        private final AtomicInteger extensionReads;

        ControllableBase(final String id, final String localName) {
            this(id, localName, List.of(), null);
        }

        ControllableBase(
                final String id, final String localName, final List<?> extensions, final AtomicInteger extensionReads) {
            this.id = new IdDouble(id);
            this.localName = localName;
            this.extensions = extensions;
            this.extensionReads = extensionReads;
        }

        public IdDouble id() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public List<?> getExtensions() {
            if (extensionReads != null) {
                extensionReads.incrementAndGet();
            }
            return extensions;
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

        WarpSourceDouble(
                final String id, final String localName, final List<?> extensions, final AtomicInteger extensionReads) {
            super(id, localName, extensions, extensionReads);
        }
    }

    public static final class OriginalShapeExtensionDouble {
        private final OriginalShapeBackupDouble originalShape;
        private final AtomicInteger reads;
        private final boolean throwOnRead;

        OriginalShapeExtensionDouble(final OriginalShapeBackupDouble originalShape, final AtomicInteger reads) {
            this(originalShape, reads, false);
        }

        OriginalShapeExtensionDouble(
                final OriginalShapeBackupDouble originalShape, final AtomicInteger reads, final boolean throwOnRead) {
            this.originalShape = originalShape;
            this.reads = reads;
            this.throwOnRead = throwOnRead;
        }

        public OriginalShapeBackupDouble getOriginalShape() {
            if (reads != null) {
                reads.incrementAndGet();
            }
            if (throwOnRead) {
                throw new IllegalStateException("live original shape read failed");
            }
            return originalShape;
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
        private final GuidDouble oldParameterGuid;
        private final GuidDouble newParameterGuid;
        private final Float oldValue;
        private final Float newValue;

        ChangeMorphTargetParamEntry(final float oldValue, final float newValue) {
            this(null, null, oldValue, newValue);
        }

        ChangeMorphTargetParamEntry(
                final GuidDouble oldParameterGuid,
                final GuidDouble newParameterGuid,
                final Float oldValue,
                final Float newValue) {
            this.oldParameterGuid = oldParameterGuid;
            this.newParameterGuid = newParameterGuid;
            this.oldValue = oldValue;
            this.newValue = newValue;
        }

        public GuidDouble getOldParameterGuid() {
            return oldParameterGuid;
        }

        public GuidDouble getNewParameterGuid() {
            return newParameterGuid;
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
        DEFORMER_CREATED,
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
        private final boolean canRedo;

        @SuppressWarnings("unused")
        private final OriginalShapeBackupDouble undoBackup;

        @SuppressWarnings("unused")
        private final OriginalShapeBackupDouble redoBackup;

        DeformerOriginalShapeEntry(
                final WarpSourceDouble deformer,
                final OriginalShapeBackupDouble undoBackup,
                final OriginalShapeBackupDouble redoBackup) {
            this(deformer, undoBackup, redoBackup, false);
        }

        DeformerOriginalShapeEntry(
                final WarpSourceDouble deformer,
                final OriginalShapeBackupDouble undoBackup,
                final OriginalShapeBackupDouble redoBackup,
                final boolean canRedo) {
            this.deformer = deformer;
            this.undoBackup = undoBackup;
            this.redoBackup = redoBackup;
            this.canRedo = canRedo;
        }

        public WarpSourceDouble getTargetDeformerSource() {
            return deformer;
        }

        public boolean canRedo() {
            return canRedo;
        }
    }

    public static final class AutoFaceSliderEntry extends BaseUndoable {
        private final int before;
        private final Integer after;
        private final AutoFaceSliderObjDouble obj;

        AutoFaceSliderEntry(final int before, final Integer after) {
            this(before, after, null);
        }

        AutoFaceSliderEntry(final int before, final Integer after, final AutoFaceSliderObjDouble obj) {
            this.before = before;
            this.after = after;
            this.obj = obj;
        }

        public int getBeforeValue() {
            return before;
        }

        public Integer getAfterValue() {
            return after;
        }

        public AutoFaceSliderObjDouble getObj() {
            return obj;
        }
    }

    public static final class AutoFaceSliderObjDouble {
        private final AutoFaceSliderControlDouble slider;

        AutoFaceSliderObjDouble(final AutoFaceSliderControlDouble slider) {
            this.slider = slider;
        }

        public AutoFaceSliderControlDouble b() {
            return slider;
        }
    }

    public static final class AutoFaceSliderControlDouble {
        private final int value;
        private final AtomicInteger reads;

        AutoFaceSliderControlDouble(final int value, final AtomicInteger reads) {
            this.value = value;
            this.reads = reads;
        }

        public int getValue() {
            if (reads != null) {
                reads.incrementAndGet();
            }
            return value;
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
}
