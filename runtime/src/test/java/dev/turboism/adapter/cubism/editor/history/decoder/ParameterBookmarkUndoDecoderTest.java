package dev.turboism.adapter.cubism.editor.history.decoder;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import dev.turboism.adapter.cubism.editor.history.NativeHistoryOperations;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies structural snapshot diff decoding of {@code ParameterBookmarkLabelSet} and
 * {@code ParameterBookmarkLabelCarrierTrackSet} across all eight
 * {@code *_ANIMATION_PARAMETER_BOOKMARK*} operations, including {@code GroupUndo} composition
 * matching {@code NativeAnimationParameterBookmarkService.write(...)}, live-target read gating,
 * node-limit truncation, fail-closed selector/codec checks, and {@code Object.toString()} safety.
 */
final class ParameterBookmarkUndoDecoderTest {

    private final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

    @Test
    void decodesAllEightOperationsFromLabelSetAndCarrierTrackSetSnapshots() {
        final VerifiedMemberResolver resolver = fullResolver();
        final HostGuid track1Guid = new HostGuid("track-1");
        final HostGuid track2Guid = new HostGuid("track-2");
        final TrackSourceDouble track1 = new TrackSourceDouble(track1Guid, "Model Track 1");

        final LabelDouble bmA = label("Bookmark A", List.of("ParamAngleX", "ParamAngleY"), track1Guid, 10, 1.0, 2.0);
        final LabelDouble bmB = label("Bookmark B", List.of("ParamBodyAngleX"), track1Guid, 20, 3.0, 4.0);

        // 1. CREATE_ANIMATION_PARAMETER_BOOKMARK
        final LabelSetDouble createBefore = new LabelSetDouble(track1, List.of(bmA));
        final LabelSetDouble createAfter = new LabelSetDouble(track1, List.of(bmA, bmB));
        final NativeHistoryDecodeResult createResult = registry.decode(
                resolver, new SimpleUndoDouble("Add bookmark", createAfter, createBefore, null), "Add bookmark", true);
        assertResolved(
                createResult, CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK, HistoryAction.DetailLevel.FULL);
        assertEquals(
                HistoryChange.Operation.ADD,
                createResult.detail().orElseThrow().changes().get(0).operation());
        assertEquals(
                "ANIMATION_PARAMETER_BOOKMARK",
                createResult.detail().orElseThrow().targets().get(0).type());

        // 2. DELETE_ANIMATION_PARAMETER_BOOKMARK
        final LabelSetDouble deleteBefore = new LabelSetDouble(track1, List.of(bmA, bmB));
        final LabelSetDouble deleteAfter = new LabelSetDouble(track1, List.of(bmA));
        final NativeHistoryDecodeResult deleteResult = registry.decode(
                resolver,
                new SimpleUndoDouble("Delete bookmark", deleteAfter, deleteBefore, deleteAfter),
                "Delete bookmark",
                false);
        assertResolved(
                deleteResult, CubismOperation.DELETE_ANIMATION_PARAMETER_BOOKMARK, HistoryAction.DetailLevel.FULL);
        assertEquals(
                HistoryChange.Operation.REMOVE,
                deleteResult.detail().orElseThrow().changes().get(0).operation());

        // 3. RENAME_ANIMATION_PARAMETER_BOOKMARK
        final LabelDouble bmARenamed =
                label("Bookmark A+", List.of("ParamAngleX", "ParamAngleY"), track1Guid, 10, 1.0, 2.0);
        final NativeHistoryDecodeResult renameResult = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Rename bookmark",
                        new LabelSetDouble(track1, List.of(bmARenamed)),
                        new LabelSetDouble(track1, List.of(bmA)),
                        null),
                "Rename bookmark",
                true);
        assertResolved(
                renameResult, CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK, HistoryAction.DetailLevel.FULL);
        final HistoryChange renameChange =
                renameResult.detail().orElseThrow().changes().get(0);
        assertEquals(Optional.of("bookmarkTitle"), renameChange.property());
        assertEquals(Optional.of("Bookmark A"), renameChange.before());
        assertEquals(Optional.of("Bookmark A+"), renameChange.after());

        // 4. UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS
        final LabelDouble bmAParams =
                label("Bookmark A", List.of("ParamAngleX", "ParamEyeLOpen"), track1Guid, 10, 1.0, 2.0);
        final NativeHistoryDecodeResult paramsResult = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Update bookmark parameters",
                        new LabelSetDouble(track1, List.of(bmAParams)),
                        new LabelSetDouble(track1, List.of(bmA)),
                        null),
                "Update bookmark parameters",
                true);
        assertResolved(
                paramsResult,
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_PARAMETERS,
                HistoryAction.DetailLevel.FULL);
        assertEquals(
                Optional.of("bookmarkParameters"),
                paramsResult.detail().orElseThrow().changes().get(0).property());

        // 5. UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION
        final LabelDouble bmAMovedPos =
                label("Bookmark A", List.of("ParamAngleX", "ParamAngleY"), track1Guid, 10, 5.5, 6.5);
        final NativeHistoryDecodeResult posResult = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Update bookmark position",
                        new LabelSetDouble(track1, List.of(bmAMovedPos)),
                        new LabelSetDouble(track1, List.of(bmA)),
                        null),
                "Update bookmark position",
                true);
        assertResolved(
                posResult,
                CubismOperation.UPDATE_ANIMATION_PARAMETER_BOOKMARK_POSITION,
                HistoryAction.DetailLevel.FULL);
        assertEquals(
                Optional.of("bookmarkPosition"),
                posResult.detail().orElseThrow().changes().get(0).property());

        // 6. MOVE_ANIMATION_PARAMETER_BOOKMARK (reordering within label set)
        final NativeHistoryDecodeResult moveLabelResult = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Move bookmark",
                        new LabelSetDouble(track1, List.of(bmB, bmA)),
                        new LabelSetDouble(track1, List.of(bmA, bmB)),
                        null),
                "Move bookmark",
                true);
        assertResolved(
                moveLabelResult, CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK, HistoryAction.DetailLevel.FULL);
        assertEquals(
                Optional.of("bookmarkOrder"),
                moveLabelResult.detail().orElseThrow().changes().get(0).property());

        // 7. MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK (reordering carrier tracks)
        final CarrierSetDouble carrierBefore = new CarrierSetDouble(List.of(track1Guid, track2Guid), List.of(bmA, bmB));
        final CarrierSetDouble carrierAfter = new CarrierSetDouble(List.of(track2Guid, track1Guid), List.of(bmA, bmB));
        final NativeHistoryDecodeResult moveTrackResult = registry.decode(
                resolver,
                new SimpleUndoDouble("Move bookmark track", carrierAfter, carrierBefore, null),
                "Move bookmark track",
                true);
        assertResolved(
                moveTrackResult,
                CubismOperation.MOVE_ANIMATION_PARAMETER_BOOKMARK_TRACK,
                HistoryAction.DetailLevel.FULL);
        assertEquals(
                "ANIMATION_PARAMETER_BOOKMARK_TRACK",
                moveTrackResult.detail().orElseThrow().targets().get(0).type());
        assertEquals(
                Optional.of("bookmarkTrackOrder"),
                moveTrackResult.detail().orElseThrow().changes().get(0).property());

        // 8a. COPY_ANIMATION_PARAMETER_BOOKMARKS (multi-add)
        final LabelDouble bmC = label("Bookmark C", List.of("ParamMouthOpenY"), track1Guid, 30, 0.0, 0.0);
        final NativeHistoryDecodeResult copyMultiResult = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Copy bookmarks",
                        new LabelSetDouble(track1, List.of(bmA, bmB, bmC)),
                        new LabelSetDouble(track1, List.of(bmA)),
                        null),
                "Copy bookmarks",
                true);
        assertResolved(
                copyMultiResult, CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS, HistoryAction.DetailLevel.FULL);
        assertEquals(
                Optional.of("bookmarkCopy"),
                copyMultiResult.detail().orElseThrow().changes().get(0).property());

        // 8b. COPY_ANIMATION_PARAMETER_BOOKMARKS (cross-track single copy of existing Bookmark A onto track-2)
        final LabelDouble bmAOnTrack2 =
                label("Bookmark A", List.of("ParamAngleX", "ParamAngleY"), track2Guid, 10, 1.0, 2.0);
        final CarrierSetDouble copyCarrierBefore = new CarrierSetDouble(List.of(track1Guid), List.of(bmA));
        final CarrierSetDouble copyCarrierAfter =
                new CarrierSetDouble(List.of(track1Guid, track2Guid), List.of(bmA, bmAOnTrack2));
        final NativeHistoryDecodeResult copyCrossTrackResult = registry.decode(
                resolver,
                new SimpleUndoDouble("Copy bookmark to track", copyCarrierAfter, copyCarrierBefore, null),
                "Copy bookmark to track",
                true);
        assertResolved(
                copyCrossTrackResult,
                CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS,
                HistoryAction.DetailLevel.FULL);
    }

    @Test
    void decodesFullGroupUndoMatchingNativeAnimationParameterBookmarkServiceWrite() {
        final VerifiedMemberResolver resolver = fullResolver();
        final HostGuid track1Guid = new HostGuid("track-1");
        final TrackSourceDouble trackSource = new TrackSourceDouble(track1Guid, "Model Track");

        final LabelDouble bmA = label("Bookmark A", List.of("ParamAngleX"), track1Guid, 10, 1.0, 2.0);
        final LabelDouble bmB = label("Bookmark B", List.of("ParamAngleY"), track1Guid, 20, 3.0, 4.0);

        // createLabel GroupUndo: [carrierTrackSet, labelSet, trackSource]
        final GroupUndoDouble createGroup = new GroupUndoDouble(
                "Create parameter bookmark",
                List.of(
                        new SimpleUndoDouble(
                                "Carrier",
                                new CarrierSetDouble(List.of(track1Guid), List.of(bmA, bmB)),
                                new CarrierSetDouble(List.of(track1Guid), List.of(bmA)),
                                null),
                        new SimpleUndoDouble(
                                "Labels",
                                new LabelSetDouble(trackSource, List.of(bmA, bmB)),
                                new LabelSetDouble(trackSource, List.of(bmA)),
                                null),
                        new SimpleUndoDouble(
                                "Track", trackSource, new TrackSourceDouble(track1Guid, "Model Track"), null)));
        final NativeHistoryDecodeResult createGroupResult =
                registry.decode(resolver, createGroup, "Create parameter bookmark", true);
        assertResolved(
                createGroupResult, CubismOperation.CREATE_ANIMATION_PARAMETER_BOOKMARK, HistoryAction.DetailLevel.FULL);

        // renameLabel GroupUndo: [carrierTrackSet, labelSet, trackSource]
        final LabelDouble bmARenamed = label("Renamed A", List.of("ParamAngleX"), track1Guid, 10, 1.0, 2.0);
        final GroupUndoDouble renameGroup = new GroupUndoDouble(
                "Rename parameter bookmark",
                List.of(
                        new SimpleUndoDouble(
                                "Carrier",
                                new CarrierSetDouble(List.of(track1Guid), List.of(bmARenamed)),
                                new CarrierSetDouble(List.of(track1Guid), List.of(bmA)),
                                null),
                        new SimpleUndoDouble(
                                "Labels",
                                new LabelSetDouble(trackSource, List.of(bmARenamed)),
                                new LabelSetDouble(trackSource, List.of(bmA)),
                                null),
                        new SimpleUndoDouble(
                                "Track", trackSource, new TrackSourceDouble(track1Guid, "Model Track"), null)));
        final NativeHistoryDecodeResult renameGroupResult =
                registry.decode(resolver, renameGroup, "Rename parameter bookmark", true);
        assertResolved(
                renameGroupResult, CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK, HistoryAction.DetailLevel.FULL);

        // copyLabels GroupUndo (single copy onto new track): [carrierTrackSet (adds track + label), labelSet,
        // trackSource]
        final HostGuid track2Guid = new HostGuid("track-2");
        final TrackSourceDouble trackSource2 = new TrackSourceDouble(track2Guid, "Track 2");
        final LabelDouble bmCopied = label("Bookmark A", List.of("ParamAngleX"), track2Guid, 10, 1.0, 2.0);
        final GroupUndoDouble copyGroup = new GroupUndoDouble(
                "Copy parameter bookmarks",
                List.of(
                        new SimpleUndoDouble(
                                "Carrier",
                                new CarrierSetDouble(List.of(track1Guid, track2Guid), List.of(bmA, bmCopied)),
                                new CarrierSetDouble(List.of(track1Guid), List.of(bmA)),
                                null),
                        new SimpleUndoDouble(
                                "Labels",
                                new LabelSetDouble(trackSource2, List.of(bmCopied)),
                                new LabelSetDouble(trackSource2, List.of()),
                                null),
                        new SimpleUndoDouble(
                                "Track", trackSource2, new TrackSourceDouble(track2Guid, "Track 2"), null)));
        final NativeHistoryDecodeResult copyGroupResult =
                registry.decode(resolver, copyGroup, "Copy parameter bookmarks", true);
        assertResolved(
                copyGroupResult, CubismOperation.COPY_ANIMATION_PARAMETER_BOOKMARKS, HistoryAction.DetailLevel.FULL);
    }

    @Test
    void degradesToPartialWithoutReadingLiveTargetWhenMayReadLiveTargetIsFalse() {
        final VerifiedMemberResolver resolver = fullResolver();
        final HostGuid track1Guid = new HostGuid("track-1");
        final TrackSourceDouble track1 = new TrackSourceDouble(track1Guid, "Track 1");
        final LabelDouble bmA = label("Bookmark A", List.of("ParamAngleX"), track1Guid, 10, 1.0, 2.0);

        final AtomicInteger liveReads = new AtomicInteger();
        final LabelSetDouble liveTarget = new LabelSetDouble(track1, List.of(bmA), liveReads);
        final LabelSetDouble undoSnapshot = new LabelSetDouble(track1, List.of());

        final NativeHistoryDecodeResult result = registry.decode(
                resolver, new SimpleUndoDouble("Add bookmark", liveTarget, undoSnapshot, null), "Add bookmark", false);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, result.outcome());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, detail.detailLevel());
        assertEquals(Optional.of("history.detail.post-state-unavailable"), detail.degradationCode());
        assertEquals(0, liveReads.get(), "live target labels must not be read when mayReadLiveTarget is false");
    }

    @Test
    void handlesNoChangeTruncationAndFailClosedPaths() {
        final VerifiedMemberResolver resolver = fullResolver();
        final HostGuid track1Guid = new HostGuid("track-1");
        final TrackSourceDouble track1 = new TrackSourceDouble(track1Guid, "Track 1");
        final LabelDouble bmA = label("Bookmark A", List.of("ParamAngleX"), track1Guid, 10, 1.0, 2.0);

        // No-change snapshot
        final NativeHistoryDecodeResult unchanged = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "No-op bookmark",
                        new LabelSetDouble(track1, List.of(bmA)),
                        new LabelSetDouble(track1, List.of(bmA)),
                        null),
                "No-op bookmark",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.NO_CHANGE, unchanged.outcome());
        assertEquals("history.detail.unchanged-basic-data", unchanged.diagnosticId());

        // Invalid element inside label collection -> fail-closed value codec error
        final NativeHistoryDecodeResult invalidItem = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Corrupt bookmark",
                        new LabelSetDouble(track1, List.of("not-a-label")),
                        new LabelSetDouble(track1, List.of(bmA)),
                        null),
                "Corrupt bookmark",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.UNSUPPORTED, invalidItem.outcome());
        assertEquals("history.value-codec-unavailable", invalidItem.diagnosticId());

        // MAX_NODES (128) truncation -> PARTIAL + history.detail.node-or-depth-limit
        final List<LabelDouble> manyBefore = new ArrayList<>();
        final List<LabelDouble> manyAfter = new ArrayList<>();
        for (int i = 0; i < 135; i++) {
            final LabelDouble item = label("Bm-" + i, List.of("Param" + i), track1Guid, i, 0.0, 0.0);
            manyBefore.add(item);
            manyAfter.add(item);
        }
        manyAfter.set(0, label("Bm-0-renamed", List.of("Param0"), track1Guid, 0, 0.0, 0.0));
        final NativeHistoryDecodeResult truncated = registry.decode(
                resolver,
                new SimpleUndoDouble(
                        "Large bookmark list",
                        new LabelSetDouble(track1, manyAfter),
                        new LabelSetDouble(track1, manyBefore),
                        null),
                "Large bookmark list",
                true);
        assertEquals(NativeHistoryDecodeResult.Outcome.DECODED, truncated.outcome());
        final HistoryEntryDetail truncatedDetail = truncated.detail().orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, truncatedDetail.detailLevel());
        assertEquals(Optional.of("history.detail.node-or-depth-limit"), truncatedDetail.degradationCode());
        assertEquals(
                CubismOperation.RENAME_ANIMATION_PARAMETER_BOOKMARK,
                NativeHistoryOperations.resolve(truncatedDetail).operation());

        // Missing bookmark selector -> fails closed (not decoded by ParameterBookmarkUndoDecoder)
        final VerifiedMemberResolver partialResolver =
                resolverWithout("cubism.editor-model.parameter-bookmark-label.title");
        final NativeHistoryDecodeResult unauthorized = registry.decode(
                partialResolver,
                new SimpleUndoDouble(
                        "Unauthorized bookmark",
                        new LabelSetDouble(track1, List.of(bmA)),
                        new LabelSetDouble(track1, List.of()),
                        null),
                "Unauthorized bookmark",
                true);
        assertFalse(unauthorized.outcome() == NativeHistoryDecodeResult.Outcome.DECODED);
    }

    private static void assertResolved(
            final NativeHistoryDecodeResult result,
            final CubismOperation expectedOp,
            final HistoryAction.DetailLevel expectedLevel) {
        assertEquals(
                NativeHistoryDecodeResult.Outcome.DECODED,
                result.outcome(),
                () -> "Expected decoded result, got diagnosticId=" + result.diagnosticId());
        final HistoryEntryDetail detail = result.detail().orElseThrow();
        assertEquals(expectedLevel, detail.detailLevel());
        assertEquals(expectedOp, NativeHistoryOperations.resolve(detail).operation());
    }

    private static LabelDouble label(
            final String title,
            final List<String> paramIds,
            final HostGuid ownerTrackGuid,
            final int trackPosition,
            final double canvasX,
            final double canvasY) {
        final List<HostId> hostIds = paramIds.stream().map(HostId::new).toList();
        return new LabelDouble(
                title,
                hostIds,
                ownerTrackGuid,
                new VectorDouble(trackPosition, 0.0),
                new VectorDouble(canvasX, canvasY),
                new VectorDouble(0.0, 0.0),
                new PointDouble(0, 0));
    }

    private static VerifiedMemberResolver fullResolver() {
        return resolverFor(allSelectors());
    }

    private static VerifiedMemberResolver resolverWithout(final String excludedAlias) {
        final List<StaticSelector> filtered = allSelectors().stream()
                .filter(s -> !s.alias().equals(excludedAlias))
                .toList();
        return resolverFor(filtered);
    }

    private static VerifiedMemberResolver resolverFor(final List<StaticSelector> selectors) {
        return TestVerifiedResolvers.create(
                "5.3.05",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.semantic-read"),
                selectors,
                ParameterBookmarkUndoDecoderTest.class.getClassLoader());
    }

    private static List<StaticSelector> allSelectors() {
        final String guidInternal = internal(HostGuid.class);
        return List.of(
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.simple.class", internal(SimpleUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.simple.target",
                        SimpleUndoDouble.class,
                        "getTarget",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.simple.undo",
                        SimpleUndoDouble.class,
                        "getUndoData",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-history.semantic.simple.redo",
                        SimpleUndoDouble.class,
                        "getRedoData",
                        "()Ljava/lang/Object;"),
                StaticSelector.classSelector(
                        "cubism.editor-history.semantic.group.class", internal(GroupUndoDouble.class)),
                method(
                        "cubism.editor-history.semantic.group.edits",
                        GroupUndoDouble.class,
                        "getEdits",
                        "()Ljava/util/List;"),
                method("cubism.editor-history.semantic.group.count", GroupUndoDouble.class, "getCount", "()I"),
                method(
                        "cubism.editor-history.entry.presentation-name",
                        NamedUndoDouble.class,
                        "getPresentationName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.guid.class", guidInternal),
                method("cubism.editor-model.guid.value", HostGuid.class, "getValue", "()Ljava/lang/String;"),
                method("cubism.editor-model.id.value", HostId.class, "getValue", "()Ljava/lang/String;"),
                method("cubism.editor-model.vector.x", VectorDouble.class, "getX", "()D"),
                method("cubism.editor-model.vector.y", VectorDouble.class, "getY", "()D"),
                method("cubism.editor-model.point.x", PointDouble.class, "getX", "()I"),
                method("cubism.editor-model.point.y", PointDouble.class, "getY", "()I"),
                StaticSelector.classSelector("cubism.editor-model.animation.class", internal(AnimationStub.class)),
                method("cubism.editor-model.animation.name", AnimationStub.class, "getName", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.scene-source.class", internal(SceneStub.class)),
                method("cubism.editor-model.scene-source.guid", SceneStub.class, "getGuid", "()L" + guidInternal + ";"),
                method(
                        "cubism.editor-model.scene-source.scene-name",
                        SceneStub.class,
                        "getName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.editor-model.attr.class", internal(AttrStub.class)),
                method("cubism.editor-model.attr.guid", AttrStub.class, "getGuid", "()L" + guidInternal + ";"),
                method("cubism.editor-model.attr.id", AttrStub.class, "getId", "()L" + internal(HostId.class) + ";"),
                method("cubism.editor-model.attr.name", AttrStub.class, "getName", "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.track-source.class", internal(TrackSourceDouble.class)),
                method(
                        "cubism.editor-model.track-source.guid",
                        TrackSourceDouble.class,
                        "getGuid",
                        "()L" + guidInternal + ";"),
                method(
                        "cubism.editor-model.track-source.name",
                        TrackSourceDouble.class,
                        "getName",
                        "()Ljava/lang/String;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.parameter-bookmark-label-set.class", internal(LabelSetDouble.class)),
                method(
                        "cubism.editor-model.parameter-bookmark-label-set.owner",
                        LabelSetDouble.class,
                        "getOwner",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label-set.labels",
                        LabelSetDouble.class,
                        "getLabels",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.class",
                        internal(CarrierSetDouble.class)),
                method(
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track",
                        CarrierSetDouble.class,
                        "getSortedTrack",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects",
                        CarrierSetDouble.class,
                        "getAllKeyObjectList",
                        "()Ljava/util/List;"),
                StaticSelector.classSelector(
                        "cubism.editor-model.parameter-bookmark-label.class", internal(LabelDouble.class)),
                method(
                        "cubism.editor-model.parameter-bookmark-label.title",
                        LabelDouble.class,
                        "getTitle",
                        "()Ljava/lang/String;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.param-ids",
                        LabelDouble.class,
                        "getParamIdList",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.owner-track-guid",
                        LabelDouble.class,
                        "getOwnerTrackGuid",
                        "()L" + guidInternal + ";"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.track-position",
                        LabelDouble.class,
                        "getTrackPosition",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.canvas-position",
                        LabelDouble.class,
                        "getCanvasPosition",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.view-position",
                        LabelDouble.class,
                        "getViewPosition",
                        "()Ljava/lang/Object;"),
                method(
                        "cubism.editor-model.parameter-bookmark-label.window-position",
                        LabelDouble.class,
                        "getLastWindowPos",
                        "()Ljava/lang/Object;"));
    }

    public abstract static class NamedUndoDouble {
        private final String presentationName;

        NamedUndoDouble(final String presentationName) {
            this.presentationName = presentationName;
        }

        public String getPresentationName() {
            return presentationName;
        }

        @Override
        public String toString() {
            throw new AssertionError("NamedUndoDouble.toString() must never be invoked");
        }
    }

    public static final class HostGuid {
        private final String value;

        HostGuid(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        @Override
        public String toString() {
            throw new AssertionError("HostGuid.toString() must never be invoked");
        }
    }

    public static final class HostId {
        private final String value;

        HostId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }

        @Override
        public String toString() {
            throw new AssertionError("HostId.toString() must never be invoked");
        }
    }

    public static final class VectorDouble {
        private final double x;
        private final double y;

        VectorDouble(final double x, final double y) {
            this.x = x;
            this.y = y;
        }

        public double getX() {
            return x;
        }

        public double getY() {
            return y;
        }

        @Override
        public String toString() {
            throw new AssertionError("VectorDouble.toString() must never be invoked");
        }
    }

    public static final class PointDouble {
        private final int x;
        private final int y;

        PointDouble(final int x, final int y) {
            this.x = x;
            this.y = y;
        }

        public int getX() {
            return x;
        }

        public int getY() {
            return y;
        }

        @Override
        public String toString() {
            throw new AssertionError("PointDouble.toString() must never be invoked");
        }
    }

    public static final class TrackSourceDouble {
        private final HostGuid guid;
        private final String name;

        TrackSourceDouble(final HostGuid guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public HostGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        @Override
        public String toString() {
            throw new AssertionError("TrackSourceDouble.toString() must never be invoked");
        }
    }

    public static final class AnimationStub {
        public String getName() {
            return "anim";
        }
    }

    public static final class SceneStub {
        public HostGuid getGuid() {
            return new HostGuid("scene-1");
        }

        public String getName() {
            return "scene";
        }
    }

    public static final class AttrStub {
        public HostGuid getGuid() {
            return new HostGuid("attr-1");
        }

        public HostId getId() {
            return new HostId("ParamAngleX");
        }

        public String getName() {
            return "attr";
        }
    }

    public static final class LabelSetDouble {
        private final Object owner;
        private final List<?> labels;
        private final AtomicInteger readCounter;

        LabelSetDouble(final Object owner, final List<?> labels) {
            this(owner, labels, null);
        }

        LabelSetDouble(final Object owner, final List<?> labels, final AtomicInteger readCounter) {
            this.owner = owner;
            this.labels = labels;
            this.readCounter = readCounter;
        }

        public Object getOwner() {
            return owner;
        }

        public List<?> getLabels() {
            if (readCounter != null) {
                readCounter.incrementAndGet();
            }
            return labels;
        }

        @Override
        public String toString() {
            throw new AssertionError("LabelSetDouble.toString() must never be invoked");
        }
    }

    public static final class CarrierSetDouble {
        private final List<?> sortedTracks;
        private final List<?> allLabels;

        CarrierSetDouble(final List<?> sortedTracks, final List<?> allLabels) {
            this.sortedTracks = sortedTracks;
            this.allLabels = allLabels;
        }

        public List<?> getSortedTrack() {
            return sortedTracks;
        }

        public List<?> getAllKeyObjectList() {
            return allLabels;
        }

        @Override
        public String toString() {
            throw new AssertionError("CarrierSetDouble.toString() must never be invoked");
        }
    }

    public static final class LabelDouble {
        private final String title;
        private final List<HostId> paramIds;
        private final HostGuid ownerTrackGuid;
        private final Object trackPosition;
        private final Object canvasPosition;
        private final Object viewPosition;
        private final Object lastWindowPos;

        LabelDouble(
                final String title,
                final List<HostId> paramIds,
                final HostGuid ownerTrackGuid,
                final Object trackPosition,
                final Object canvasPosition,
                final Object viewPosition,
                final Object lastWindowPos) {
            this.title = title;
            this.paramIds = paramIds;
            this.ownerTrackGuid = ownerTrackGuid;
            this.trackPosition = trackPosition;
            this.canvasPosition = canvasPosition;
            this.viewPosition = viewPosition;
            this.lastWindowPos = lastWindowPos;
        }

        public String getTitle() {
            return title;
        }

        public List<HostId> getParamIdList() {
            return paramIds;
        }

        public HostGuid getOwnerTrackGuid() {
            return ownerTrackGuid;
        }

        public Object getTrackPosition() {
            return trackPosition;
        }

        public Object getCanvasPosition() {
            return canvasPosition;
        }

        public Object getViewPosition() {
            return viewPosition;
        }

        public Object getLastWindowPos() {
            return lastWindowPos;
        }

        @Override
        public String toString() {
            throw new AssertionError("LabelDouble.toString() must never be invoked");
        }
    }

    public static final class SimpleUndoDouble extends NamedUndoDouble {
        private final Object target;
        private final Object undoData;
        private final Object redoData;

        SimpleUndoDouble(final String name, final Object target, final Object undoData, final Object redoData) {
            super(name);
            this.target = target;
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

    public static final class GroupUndoDouble extends NamedUndoDouble {
        private final List<?> edits;

        GroupUndoDouble(final String name, final List<?> edits) {
            super(name);
            this.edits = edits;
        }

        public List<?> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }
}
