package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import kotlin.reflect.KMutableProperty1;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link PropertyUndoDecoder}, {@link GroupUndoDecoder}, and
 * {@link NativeHistoryOperations} handling for real Cubism {@code PropertyUndo} host contracts:
 * UI labels ({@code "Setting"} / {@code "Set Visible"}), Kotlin {@link KMutableProperty1} names
 * ({@code name}, {@code memo}, {@code isVisible}), lazy {@code postValue} via {@code getCanRedo()},
 * live-target fallback on stack tip, and {@code GroupUndo} multi-write suppression.
 */
final class ProjectTreeModelImagePropertyUndoDecoderTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    private final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

    @Test
    void decodesModelImageWrapperRenameLifecycleAcrossTipNonTipAndUndo() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-1"), "BodyTexture", "Initial note");
        final AtomicInteger liveReads = new AtomicInteger();
        final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> nameProp =
                new TestKotlinMutableProperty<>("name", target -> {
                    liveReads.incrementAndGet();
                    return target.getName();
                });

        // Freshly committed host PropertyUndo: getName() == "Setting", canRedo == false, postValue == prevValue.
        final PropertyUndoDouble entry = PropertyUndoDouble.fresh("Setting", wrapper, nameProp, "OldTexture");

        // 1) Non-tip (livePostStateAllowed == false) MUST NOT read live target or stale postValue.
        final NativeHistoryDecodeResult nonTipResult = registry.decode(resolver, entry, "Rename model image", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nonTipResult.outcome());
        final HistoryEntryDetail nonTipDetail = nonTipResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipDetail.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), nonTipDetail.degradationCode());
        assertEquals(0, liveReads.get(), "non-tip PropertyUndo must not read live target");
        assertEquals("MODEL_IMAGE", nonTipDetail.targets().get(0).type());
        assertEquals(Optional.of("img-guid-1"), nonTipDetail.targets().get(0).id());
        assertEquals(Optional.of("name"), nonTipDetail.changes().get(0).property());
        assertEquals(Optional.of("OldTexture"), nonTipDetail.changes().get(0).before());
        assertEquals(Optional.empty(), nonTipDetail.changes().get(0).after());

        // 2) Tip (livePostStateAllowed == true) reads live target value via Kotlin KProperty1.get(target).
        final NativeHistoryDecodeResult tipResult = registry.decode(resolver, entry, "Rename model image", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, tipResult.outcome());
        final HistoryEntryDetail tipDetail = tipResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, tipDetail.detailLevel());
        assertTrue(tipDetail.degradationCode().isEmpty());
        assertEquals(1, liveReads.get());
        final HistoryTarget target = tipDetail.targets().get(0);
        assertEquals("MODEL_IMAGE", target.type());
        assertEquals(Optional.of("img-guid-1"), target.id());
        assertEquals(Optional.of("BodyTexture"), target.displayName());
        final HistoryChange change = tipDetail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals(Optional.of("name"), change.property());
        assertEquals(Optional.of("OldTexture"), change.before());
        assertEquals(Optional.of("BodyTexture"), change.after());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(tipDetail);
        assertEquals(CubismOperation.UPDATE_MODEL_TEXTURES, resolution.operation());
        assertEquals(Optional.of("img-guid-1"), resolution.subjectId());

        // 3) After host undo() captures postValue and flips canRedo=true, non-tip decodes FULL without live read.
        entry.simulateUndo("BodyTexture");
        wrapper.setName("LaterRename");
        final NativeHistoryDecodeResult afterUndoResult = registry.decode(resolver, entry, "Rename model image", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, afterUndoResult.outcome());
        final HistoryEntryDetail afterUndoDetail = afterUndoResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, afterUndoDetail.detailLevel());
        assertTrue(afterUndoDetail.degradationCode().isEmpty());
        assertEquals(1, liveReads.get(), "canRedo=true must use authoritative getPostValue()");
        assertEquals(Optional.of("OldTexture"), afterUndoDetail.changes().get(0).before());
        assertEquals(
                Optional.of("BodyTexture"), afterUndoDetail.changes().get(0).after());
    }

    @Test
    void decodesModelImageWrapperMemoEditToUpdateModelTextures() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-2"), "FaceTexture", "Updated memo");
        final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> memoProp =
                new TestKotlinMutableProperty<>("memo", ProjectTreeModelImageWrapperDouble::getMemo);

        final PropertyUndoDouble entry = PropertyUndoDouble.fresh("Setting", wrapper, memoProp, "Old memo");
        final NativeHistoryDecodeResult result = registry.decode(resolver, entry, "Edit image memo", true);

        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertEquals("MODEL_IMAGE", detail.targets().get(0).type());
        assertEquals(Optional.of("img-guid-2"), detail.targets().get(0).id());
        final HistoryChange change = detail.changes().get(0);
        assertEquals(HistoryChange.Operation.SET, change.operation());
        assertEquals(Optional.of("memo"), change.property());
        assertEquals(Optional.of("Old memo"), change.before());
        assertEquals(Optional.of("Updated memo"), change.after());

        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        assertEquals(CubismOperation.UPDATE_MODEL_TEXTURES, resolution.operation());
        assertEquals(Optional.of("img-guid-2"), resolution.subjectId());
    }

    @Test
    void decodesGlueSetVisibleArtMeshPropertyUndoAcrossTipAndNonTip() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ArtMeshSourceDouble mesh = new ArtMeshSourceDouble(new IdDouble("ArtMesh1"), "Face", false);
        final KMutableProperty1<ArtMeshSourceDouble, Boolean> visibleProp =
                new TestKotlinMutableProperty<>("isVisible", ArtMeshSourceDouble::isVisible);
        final PropertyUndoDouble entry = PropertyUndoDouble.fresh("Set Visible", mesh, visibleProp, Boolean.TRUE);

        final NativeHistoryDecodeResult tipResult = registry.decode(resolver, entry, "Set Visible", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, tipResult.outcome());
        final HistoryEntryDetail tipDetail = tipResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, tipDetail.detailLevel());
        assertEquals("ART_MESH", tipDetail.targets().get(0).type());
        assertEquals(Optional.of("ArtMesh1"), tipDetail.targets().get(0).id());
        assertEquals(Optional.of("visible"), tipDetail.changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                tipDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                tipDetail.changes().get(0).after());

        final NativeHistoryDecodeResult nonTipResult = registry.decode(resolver, entry, "Set Visible", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, nonTipResult.outcome());
        final HistoryEntryDetail nonTipDetail = nonTipResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nonTipDetail.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), nonTipDetail.degradationCode());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                nonTipDetail.changes().get(0).before());
        assertEquals(Optional.empty(), nonTipDetail.changes().get(0).after());
    }

    @Test
    void decodesEmptyAndClearedMemoWithoutValueCodecUnavailable() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-3"), "HairTexture", "First memo");
        final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> memoProp =
                new TestKotlinMutableProperty<>("memo", ProjectTreeModelImageWrapperDouble::getMemo);
        final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> nameProp =
                new TestKotlinMutableProperty<>("name", ProjectTreeModelImageWrapperDouble::getName);

        final NativeHistoryDecodeResult addedMemo = registry.decode(
                resolver, PropertyUndoDouble.fresh("Setting", wrapper, memoProp, ""), "Set image memo", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, addedMemo.outcome());
        final HistoryEntryDetail addedDetail = addedMemo.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, addedDetail.detailLevel());
        assertEquals(Optional.of("history.before-value-unavailable"), addedDetail.degradationCode());
        assertEquals(Optional.empty(), addedDetail.changes().get(0).before());
        assertEquals(Optional.of("First memo"), addedDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(addedDetail).operation());

        wrapper.setMemo("");
        final NativeHistoryDecodeResult clearedMemo = registry.decode(
                resolver,
                PropertyUndoDouble.fresh("Setting", wrapper, memoProp, "First memo"),
                "Clear image memo",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, clearedMemo.outcome());
        final HistoryEntryDetail clearedDetail = clearedMemo.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, clearedDetail.detailLevel());
        assertEquals(Optional.of("history.after-value-unavailable"), clearedDetail.degradationCode());
        assertEquals(Optional.of("First memo"), clearedDetail.changes().get(0).before());
        assertEquals(Optional.empty(), clearedDetail.changes().get(0).after());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(clearedDetail).operation());

        wrapper.setName("");
        final NativeHistoryDecodeResult blankName = registry.decode(
                resolver, PropertyUndoDouble.fresh("Setting", wrapper, nameProp, "HairTexture"), "Blank name", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, blankName.outcome());
        assertEquals("history.value-codec-unavailable", blankName.diagnosticId());
    }

    @Test
    void decodesModelImageGroupWrapperRenameAndFallbackId() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageGroupWrapperDouble namedGroup =
                new ProjectTreeModelImageGroupWrapperDouble("CharacterGroup");
        final KMutableProperty1<ProjectTreeModelImageGroupWrapperDouble, String> nameProp =
                new TestKotlinMutableProperty<>("name", ProjectTreeModelImageGroupWrapperDouble::getName);

        final NativeHistoryDecodeResult namedResult = registry.decode(
                resolver,
                PropertyUndoDouble.fresh("Setting", namedGroup, nameProp, "OldGroup"),
                "Rename image group",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, namedResult.outcome());
        final HistoryEntryDetail namedDetail = namedResult.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, namedDetail.detailLevel());
        assertEquals("MODEL_IMAGE_GROUP", namedDetail.targets().get(0).type());
        assertEquals(Optional.of("CharacterGroup"), namedDetail.targets().get(0).id());
        assertEquals(Optional.of("CharacterGroup"), namedDetail.targets().get(0).displayName());
        assertEquals(Optional.of("name"), namedDetail.changes().get(0).property());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(namedDetail).operation());

        final ProjectTreeModelImageGroupWrapperDouble unnamedGroup = new ProjectTreeModelImageGroupWrapperDouble("");
        final PropertyUndoDouble undoneFallback =
                PropertyUndoDouble.undone("Setting", unnamedGroup, nameProp, "OldGroup", "NewGroup");
        final NativeHistoryDecodeResult fallbackResult =
                registry.decode(resolver, undoneFallback, "Rename image group", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, fallbackResult.outcome());
        final HistoryEntryDetail fallbackDetail = fallbackResult.detail().orElseThrow();
        assertEquals(
                Optional.of("model-image-group"),
                fallbackDetail.targets().get(0).id());
        assertEquals(
                CubismOperation.UPDATE_MODEL_TEXTURES,
                NativeHistoryOperations.resolve(fallbackDetail).operation());
    }

    @Test
    void groupUndoWithholdsEarlierPropertyUndoLiveReadWhenLaterWriterTargetsSameObject() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble wrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-5"), "FinalName", "FinalMemo");
        final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> nameProp =
                new TestKotlinMutableProperty<>("name", ProjectTreeModelImageWrapperDouble::getName);
        final KMutableProperty1<ProjectTreeModelImageWrapperDouble, String> memoProp =
                new TestKotlinMutableProperty<>("memo", ProjectTreeModelImageWrapperDouble::getMemo);

        // Case 1: PropertyUndo + PropertyUndo on the same wrapper object.
        final PropertyUndoDouble earlierProp = PropertyUndoDouble.fresh("Setting", wrapper, nameProp, "OriginalName");
        final PropertyUndoDouble laterProp = PropertyUndoDouble.fresh("Setting", wrapper, memoProp, "OriginalMemo");
        final GroupUndoDouble propGroup = new GroupUndoDouble("Edit image", List.of(earlierProp, laterProp));

        final NativeHistoryDecodeResult propGroupResult = registry.decode(resolver, propGroup, "Edit image", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, propGroupResult.outcome());
        final HistoryGroup projectedPropGroup =
                propGroupResult.detail().orElseThrow().group().orElseThrow();
        assertEquals(2, projectedPropGroup.children().size());

        final HistoryEntryDetail earlierDetail = projectedPropGroup.children().get(0);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, earlierDetail.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), earlierDetail.degradationCode());
        assertEquals(Optional.of("name"), earlierDetail.changes().get(0).property());
        assertEquals(Optional.of("OriginalName"), earlierDetail.changes().get(0).before());
        assertEquals(Optional.empty(), earlierDetail.changes().get(0).after());

        final HistoryEntryDetail laterDetail = projectedPropGroup.children().get(1);
        assertEquals(HistoryAction.DetailLevel.FULL, laterDetail.detailLevel());
        assertTrue(laterDetail.degradationCode().isEmpty());
        assertEquals(Optional.of("memo"), laterDetail.changes().get(0).property());
        assertEquals(Optional.of("OriginalMemo"), laterDetail.changes().get(0).before());
        assertEquals(Optional.of("FinalMemo"), laterDetail.changes().get(0).after());

        // Case 2: PropertyUndo + SimpleUndo on the same wrapper object.
        final PropertyUndoDouble earlierBeforeSimple =
                PropertyUndoDouble.fresh("Setting", wrapper, nameProp, "BeforeSimpleName");
        final SimpleUndoDouble laterSimple = new SimpleUndoDouble("Simple edit", wrapper, new Object(), null);
        final GroupUndoDouble mixedGroup = new GroupUndoDouble("Mixed edit", List.of(earlierBeforeSimple, laterSimple));

        final NativeHistoryDecodeResult mixedResult = registry.decode(resolver, mixedGroup, "Mixed edit", true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, mixedResult.outcome());
        final HistoryGroup projectedMixedGroup =
                mixedResult.detail().orElseThrow().group().orElseThrow();
        final HistoryEntryDetail withheldFirst = projectedMixedGroup.children().get(0);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, withheldFirst.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), withheldFirst.degradationCode());
        assertEquals(
                Optional.of("BeforeSimpleName"), withheldFirst.changes().get(0).before());
        assertEquals(Optional.empty(), withheldFirst.changes().get(0).after());
    }

    @Test
    void failsClosedOnControlCharactersAndUnauthorizedProperties() {
        final VerifiedMemberResolver resolver = resolverWithTextureResources();
        final ProjectTreeModelImageWrapperDouble imageWrapper =
                new ProjectTreeModelImageWrapperDouble(new GuidDouble("img-guid-4"), "Eyes", "Memo");
        final ProjectTreeModelImageGroupWrapperDouble groupWrapper =
                new ProjectTreeModelImageGroupWrapperDouble("MainGroup");

        final NativeHistoryDecodeResult controlCharResult = registry.decode(
                resolver,
                PropertyUndoDouble.undone(
                        "Setting", imageWrapper, TestKotlinMutableProperty.nameOnly("memo"), "Old", "Bad\u0000Memo"),
                "Control char memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, controlCharResult.outcome());
        assertEquals("history.value-codec-unavailable", controlCharResult.diagnosticId());

        final NativeHistoryDecodeResult tabInMemoResult = registry.decode(
                resolver,
                PropertyUndoDouble.undone(
                        "Setting", imageWrapper, TestKotlinMutableProperty.nameOnly("memo"), "Old", "Bad\tMemo"),
                "Tab char memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, tabInMemoResult.outcome());
        assertEquals("history.value-codec-unavailable", tabInMemoResult.diagnosticId());

        final NativeHistoryDecodeResult tabOnlyMemoResult = registry.decode(
                resolver,
                PropertyUndoDouble.undone(
                        "Setting", imageWrapper, TestKotlinMutableProperty.nameOnly("memo"), "Old", "\t"),
                "Tab-only memo");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, tabOnlyMemoResult.outcome());
        assertEquals("history.value-codec-unavailable", tabOnlyMemoResult.diagnosticId());

        final ProjectTreeModelImageGroupWrapperDouble tabNamedGroup =
                new ProjectTreeModelImageGroupWrapperDouble("Bad\tGroup");
        final NativeHistoryDecodeResult tabTargetNameResult = registry.decode(
                resolver,
                PropertyUndoDouble.undone(
                        "Setting", tabNamedGroup, TestKotlinMutableProperty.nameOnly("name"), "OldGroup", "CleanGroup"),
                "Rename group with tab in wrapper name");
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, tabTargetNameResult.outcome());
        final HistoryTarget tabGroupTarget =
                tabTargetNameResult.detail().orElseThrow().targets().get(0);
        assertEquals(Optional.of("model-image-group"), tabGroupTarget.id());
        assertEquals(Optional.empty(), tabGroupTarget.displayName());

        final NativeHistoryDecodeResult unmappedGroupMemo = registry.decode(
                resolver,
                PropertyUndoDouble.undone(
                        "Setting", groupWrapper, TestKotlinMutableProperty.nameOnly("memo"), "Old", "New"),
                "Group memo edit");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unmappedGroupMemo.outcome());
        assertEquals("history.semantic-operation-unmapped", unmappedGroupMemo.diagnosticId());

        final NativeHistoryDecodeResult unmappedProperty = registry.decode(
                resolver,
                PropertyUndoDouble.undone(
                        "Setting", imageWrapper, TestKotlinMutableProperty.nameOnly("opacity"), 1.0, 0.5),
                "Unauthorized property");
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, unmappedProperty.outcome());
        assertEquals("history.semantic-operation-unmapped", unmappedProperty.diagnosticId());
    }

    private static VerifiedMemberResolver resolverWithTextureResources() {
        final List<StaticSelector> s = new ArrayList<>();
        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.group.class", internal(GroupUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.group.edits", GroupUndoDouble.class, "getEdits", "()Ljava/util/List;"));
        s.add(method("cubism.editor-history.semantic.group.count", GroupUndoDouble.class, "getCount", "()I"));
        s.add(method(
                "cubism.editor-history.entry.presentation-name",
                UndoEntryDouble.class,
                "getPresentationName",
                "()Ljava/lang/String;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.simple.class", internal(SimpleUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.simple.target",
                SimpleUndoDouble.class,
                "getTarget",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.undo",
                SimpleUndoDouble.class,
                "getUndo",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.simple.redo",
                SimpleUndoDouble.class,
                "getRedo",
                "()Ljava/lang/Object;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-history.semantic.property.class", internal(PropertyUndoDouble.class)));
        s.add(method(
                "cubism.editor-history.semantic.property.name",
                PropertyUndoDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(method(
                "cubism.editor-history.semantic.property.object",
                PropertyUndoDouble.class,
                "getObject",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.property",
                PropertyUndoDouble.class,
                "getProperty",
                "()Lkotlin/reflect/KMutableProperty1;"));
        s.add(method(
                "cubism.editor-history.semantic.property.can-redo", PropertyUndoDouble.class, "getCanRedo", "()Z"));
        s.add(method(
                "cubism.editor-history.semantic.property.previous",
                PropertyUndoDouble.class,
                "getPrevious",
                "()Ljava/lang/Object;"));
        s.add(method(
                "cubism.editor-history.semantic.property.post",
                PropertyUndoDouble.class,
                "getPost",
                "()Ljava/lang/Object;"));

        s.add(StaticSelector.classSelector(
                "cubism.editor-model.art-mesh-source.class", internal(ArtMeshSourceDouble.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.art-path-source.class", internal(Void.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.warp-source.class", internal(Void.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.rotation-source.class", internal(Void.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.part-source.class", internal(Void.class)));
        s.add(StaticSelector.classSelector("cubism.editor-model.glue-source.class", internal(Void.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.id",
                ArtMeshSourceDouble.class,
                "getId",
                desc(IdDouble.class)));
        s.add(method(
                "cubism.editor-model.parameter-controllable-source.local-name",
                ArtMeshSourceDouble.class,
                "getLocalName",
                "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.part-source.id", PartSourceStub.class, "getId", desc(IdDouble.class)));
        s.add(method("cubism.editor-model.part-id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(method("cubism.editor-model.id.value", IdDouble.class, "getValue", "()Ljava/lang/String;"));

        s.add(method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-atlas.class", internal(TextureAtlasDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.guid", TextureAtlasDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-atlas.name", TextureAtlasDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector("cubism.editor-model.model-image.class", internal(ModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.guid", ModelImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image.name", ModelImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.project-tree-model-image-wrapper.class",
                internal(ProjectTreeModelImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-wrapper.guid",
                ProjectTreeModelImageWrapperDouble.class,
                "getGuid",
                desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-wrapper.name",
                ProjectTreeModelImageWrapperDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.project-tree-model-image-group-wrapper.class",
                internal(ProjectTreeModelImageGroupWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.project-tree-model-image-group-wrapper.name",
                ProjectTreeModelImageGroupWrapperDouble.class,
                "getName",
                "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layered-image-wrapper.class", internal(LayeredImageWrapperDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image-wrapper.image",
                LayeredImageWrapperDouble.class,
                "getImage",
                desc(LayeredImageDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.guid", LayeredImageDouble.class, "getGuid", desc(GuidDouble.class)));
        s.add(method(
                "cubism.editor-model.layered-image.name", LayeredImageDouble.class, "getName", "()Ljava/lang/String;"));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.layer-selector-map.class", internal(LayerSelectorMapDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.model-image-filter-env.class", internal(ModelImageFilterEnvDouble.class)));
        s.add(method(
                "cubism.editor-model.model-image-filter-env.current-image-guid",
                ModelImageFilterEnvDouble.class,
                "getCurrentImageGuid",
                desc(GuidDouble.class)));
        s.add(StaticSelector.classSelector(
                "cubism.editor-model.texture-input-model-image.class", internal(TextureInputModelImageDouble.class)));
        s.add(method(
                "cubism.editor-model.texture-input-model-image.model-image-guid",
                TextureInputModelImageDouble.class,
                "getModelImageGuid",
                desc(GuidDouble.class)));
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                s,
                ProjectTreeModelImagePropertyUndoDecoderTest.class.getClassLoader());
    }

    private static String desc(final Class<?> returnType) {
        return "()L" + internal(returnType) + ";";
    }

    public abstract static class UndoEntryDouble {
        private final String presentationName;

        UndoEntryDouble(final String presentationName) {
            this.presentationName = presentationName;
        }

        public String getPresentationName() {
            return presentationName;
        }
    }

    public static final class GroupUndoDouble extends UndoEntryDouble {
        private final List<Object> edits;

        GroupUndoDouble(final String presentationName, final List<Object> edits) {
            super(presentationName);
            this.edits = edits;
        }

        public List<Object> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }

    public static final class SimpleUndoDouble extends UndoEntryDouble {
        private final Object target;
        private final Object undo;
        private final Object redo;

        SimpleUndoDouble(final String presentationName, final Object target, final Object undo, final Object redo) {
            super(presentationName);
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

    public static final class PropertyUndoDouble extends UndoEntryDouble {
        private final String name;
        private final Object object;
        private final KMutableProperty1<?, ?> property;
        private final Object previous;
        private Object post;
        private boolean canRedo;

        private PropertyUndoDouble(
                final String name,
                final Object object,
                final KMutableProperty1<?, ?> property,
                final Object previous,
                final Object post,
                final boolean canRedo) {
            super(name);
            this.name = name;
            this.object = object;
            this.property = property;
            this.previous = previous;
            this.post = post;
            this.canRedo = canRedo;
        }

        /** Models Cubism's PropertyUndo constructor: postValue == prevValue and canRedo == false. */
        static PropertyUndoDouble fresh(
                final String uiName,
                final Object object,
                final KMutableProperty1<?, ?> property,
                final Object previous) {
            return new PropertyUndoDouble(uiName, object, property, previous, previous, false);
        }

        static PropertyUndoDouble undone(
                final String uiName,
                final Object object,
                final KMutableProperty1<?, ?> property,
                final Object previous,
                final Object post) {
            return new PropertyUndoDouble(uiName, object, property, previous, post, true);
        }

        void simulateUndo(final Object capturedPost) {
            this.post = capturedPost;
            this.canRedo = true;
        }

        public String getName() {
            return name;
        }

        public Object getObject() {
            return object;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public boolean getCanRedo() {
            return canRedo;
        }

        public Object getPrevious() {
            return previous;
        }

        public Object getPost() {
            return post;
        }
    }

    public static final class IdDouble {
        private final String value;

        IdDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class PartSourceStub {
        public IdDouble getId() {
            return new IdDouble("Part1");
        }
    }

    public static final class ArtMeshSourceDouble {
        private final IdDouble id;
        private final String localName;
        private boolean visible;

        ArtMeshSourceDouble(final IdDouble id, final String localName, final boolean visible) {
            this.id = id;
            this.localName = localName;
            this.visible = visible;
        }

        public IdDouble getId() {
            return id;
        }

        public String getLocalName() {
            return localName;
        }

        public boolean isVisible() {
            return visible;
        }
    }

    public static final class GuidDouble {
        private final String value;

        GuidDouble(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class TextureAtlasDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("atlas-1");
        }

        public String getName() {
            return "Atlas";
        }
    }

    public static final class ModelImageDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("img-1");
        }

        public String getName() {
            return "Image";
        }
    }

    public static final class ProjectTreeModelImageWrapperDouble {
        private final GuidDouble guid;
        private String name;
        private String memo;

        ProjectTreeModelImageWrapperDouble(final GuidDouble guid, final String name, final String memo) {
            this.guid = guid;
            this.name = name;
            this.memo = memo;
        }

        public GuidDouble getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        void setName(final String name) {
            this.name = name;
        }

        public String getMemo() {
            return memo;
        }

        void setMemo(final String memo) {
            this.memo = memo;
        }
    }

    public static final class ProjectTreeModelImageGroupWrapperDouble {
        private final String name;

        ProjectTreeModelImageGroupWrapperDouble(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }
    }

    public static final class LayeredImageDouble {
        public GuidDouble getGuid() {
            return new GuidDouble("raw-1");
        }

        public String getName() {
            return "RawImage";
        }
    }

    public static final class LayeredImageWrapperDouble {
        public LayeredImageDouble getImage() {
            return new LayeredImageDouble();
        }
    }

    public static final class LayerSelectorMapDouble {}

    public static final class ModelImageFilterEnvDouble {
        public GuidDouble getCurrentImageGuid() {
            return new GuidDouble("img-1");
        }
    }

    public static final class TextureInputModelImageDouble {
        public GuidDouble getModelImageGuid() {
            return new GuidDouble("img-1");
        }
    }
}
