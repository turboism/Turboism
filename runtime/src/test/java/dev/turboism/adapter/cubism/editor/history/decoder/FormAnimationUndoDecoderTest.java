package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class FormAnimationUndoDecoderTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void singleFrameTipCommitReconstructsLivePostStateWithoutCacheSideEffect() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("guid-1");
        final GuidDouble g2 = new GuidDouble("guid-2");
        final FormAnimationSetDouble liveSet = new FormAnimationSetDouble(
                Map.of(),
                Map.of(
                        g1,
                                new KeyFormsForObjectDouble(
                                        List.of(new FramePosAndFormDouble(12), new FramePosAndFormDouble(24))),
                        g2, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(24)))));

        final FormAnimationUndoDouble entry = new FormAnimationUndoDouble(
                liveSet,
                true,
                24,
                List.of(g1, g2),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(24))),
                new HashMap<>(),
                false);

        final HistoryEntryDetail detail = registry.decode(resolver, entry, "Form Animation Edit", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty());
        assertEquals("FORM_ANIMATION", detail.targets().get(0).type());
        assertEquals(Optional.of("guid-1"), detail.targets().get(0).id());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "24",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_LOCAL"),
                        "1",
                        "guid-1")),
                detail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "24",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_LOCAL"),
                        "2",
                        "guid-1, guid-2")),
                detail.changes().get(0).after());
    }

    @Test
    void singleFrameTipCommitOnPreviouslyEmptyFrameAndDeletionBothReconstructAccurately() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("guid-1");
        final FormAnimationSetDouble addedSet = new FormAnimationSetDouble(
                Map.of(g1, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(12)))), Map.of());
        final FormAnimationUndoDouble addedEntry =
                new FormAnimationUndoDouble(addedSet, false, 12, List.of(g1), new HashMap<>(), new HashMap<>(), false);

        final HistoryEntryDetail addedDetail = registry.decode(resolver, addedEntry, "Add FA Keyframe", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, addedDetail.detailLevel());
        assertTrue(addedDetail.degradationCode().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME",
                        "12",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                        "0")),
                addedDetail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                        "12",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                        "1",
                        "guid-1")),
                addedDetail.changes().get(0).after());

        final FormAnimationSetDouble deletedSet = new FormAnimationSetDouble(
                Map.of(g1, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(5)))), Map.of());
        final FormAnimationUndoDouble deletedEntry = new FormAnimationUndoDouble(
                deletedSet,
                false,
                12,
                List.of(g1),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(12))),
                new HashMap<>(),
                false);

        final HistoryEntryDetail deletedDetail = registry.decode(resolver, deletedEntry, "Delete FA Keyframe", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, deletedDetail.detailLevel());
        assertTrue(deletedDetail.degradationCode().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME",
                        "12",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                        "0")),
                deletedDetail.changes().get(0).after());
    }

    @Test
    void singleFrameNullPlaceholdersMatchBetweenCommitAndPostUndoAcrossAddDeleteAndMixedSelection() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("guid-1");
        final GuidDouble g2 = new GuidDouble("guid-2");
        final GuidDouble g3 = new GuidDouble("guid-3");
        final List<GuidDouble> selection = List.of(g1, g2, g3);

        // 1. Add 1 keyframe on g2 when all 3 selected objects previously had null placeholders.
        final HashMap<GuidDouble, FramePosAndFormDouble> allNullPrev = new LinkedHashMap<>();
        allNullPrev.put(g1, null);
        allNullPrev.put(g2, null);
        allNullPrev.put(g3, null);

        final FormAnimationSetDouble addedLiveSet = new FormAnimationSetDouble(
                Map.of(g2, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(12)))), Map.of());
        final FormAnimationUndoDouble commitAdd =
                new FormAnimationUndoDouble(addedLiveSet, false, 12, selection, allNullPrev, new HashMap<>(), false);

        final HistoryEntryDetail commitAddDetail = registry.decode(resolver, commitAdd, "Add FA Keyframe", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, commitAddDetail.detailLevel());
        assertTrue(commitAddDetail.degradationCode().isEmpty());
        final Optional<String> expectedEmptyFrame = Optional.of(HistoryVocabulary.encodeValueToken(
                "FORM_ANIMATION_SINGLE_FRAME",
                "12",
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                "0"));
        final Optional<String> expectedG2Frame = Optional.of(HistoryVocabulary.encodeValueToken(
                "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                "12",
                HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                "1",
                "guid-2"));
        assertEquals(expectedEmptyFrame, commitAddDetail.changes().get(0).before());
        assertEquals(expectedG2Frame, commitAddDetail.changes().get(0).after());

        // Simulate host undo() capturing postFramePosAndForm with 1 non-null + 2 null placeholders and canRedo=true.
        final HashMap<GuidDouble, FramePosAndFormDouble> postAfterAdd = new LinkedHashMap<>();
        postAfterAdd.put(g1, null);
        postAfterAdd.put(g2, new FramePosAndFormDouble(12));
        postAfterAdd.put(g3, null);
        final FormAnimationUndoDouble undoneAdd =
                new FormAnimationUndoDouble(null, false, 12, selection, allNullPrev, postAfterAdd, true);

        final HistoryEntryDetail undoneAddDetail = registry.decode(resolver, undoneAdd, "Add FA Keyframe", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, undoneAddDetail.detailLevel());
        assertTrue(undoneAddDetail.degradationCode().isEmpty());
        assertEquals(
                commitAddDetail.changes().get(0).before(),
                undoneAddDetail.changes().get(0).before());
        assertEquals(
                commitAddDetail.changes().get(0).after(),
                undoneAddDetail.changes().get(0).after());

        // 2. Delete the single keyframe on g2 in a 3-object selection: before=1 (guid-2), after=0 (no keys).
        final FormAnimationSetDouble deletedLiveSet = new FormAnimationSetDouble(
                Map.of(g2, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(5)))), Map.of());
        final FormAnimationUndoDouble commitDelete =
                new FormAnimationUndoDouble(deletedLiveSet, false, 12, selection, postAfterAdd, new HashMap<>(), false);

        final HistoryEntryDetail commitDeleteDetail = registry.decode(
                        resolver, commitDelete, "Delete FA Keyframe", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, commitDeleteDetail.detailLevel());
        assertTrue(commitDeleteDetail.degradationCode().isEmpty());
        assertEquals(expectedG2Frame, commitDeleteDetail.changes().get(0).before());
        assertEquals(expectedEmptyFrame, commitDeleteDetail.changes().get(0).after());

        final HashMap<GuidDouble, FramePosAndFormDouble> allNullPost = new LinkedHashMap<>();
        allNullPost.put(g1, null);
        allNullPost.put(g2, null);
        allNullPost.put(g3, null);
        final FormAnimationUndoDouble undoneDelete =
                new FormAnimationUndoDouble(null, false, 12, selection, postAfterAdd, allNullPost, true);

        final HistoryEntryDetail undoneDeleteDetail = registry.decode(
                        resolver, undoneDelete, "Delete FA Keyframe", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, undoneDeleteDetail.detailLevel());
        assertTrue(undoneDeleteDetail.degradationCode().isEmpty());
        assertEquals(
                commitDeleteDetail.changes().get(0).before(),
                undoneDeleteDetail.changes().get(0).before());
        assertEquals(
                commitDeleteDetail.changes().get(0).after(),
                undoneDeleteDetail.changes().get(0).after());

        // 3. An already-captured all-null postMap (physically non-empty) must not be treated as uncaptured even when
        //    canRedo=false.
        final FormAnimationUndoDouble capturedAllNullCanRedoFalse =
                new FormAnimationUndoDouble(null, false, 12, selection, postAfterAdd, allNullPost, false);
        final HistoryEntryDetail capturedDetail = registry.decode(
                        resolver, capturedAllNullCanRedoFalse, "Captured All-Null Post", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, capturedDetail.detailLevel());
        assertTrue(capturedDetail.degradationCode().isEmpty());
        assertEquals(expectedG2Frame, capturedDetail.changes().get(0).before());
        assertEquals(expectedEmptyFrame, capturedDetail.changes().get(0).after());
    }

    @Test
    void singleFrameAllNullBeforeAndAfterSuppressesBothSummariesWithoutDegradation() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("guid-1");
        final GuidDouble g2 = new GuidDouble("guid-2");
        final List<GuidDouble> selection = List.of(g1, g2);

        final HashMap<GuidDouble, FramePosAndFormDouble> allNullPrev = new LinkedHashMap<>();
        allNullPrev.put(g1, null);
        allNullPrev.put(g2, null);

        // Commit-time live reconstruction: prevMap has only null placeholders, live set has 0 keyframes at frame 12.
        final FormAnimationSetDouble emptyLiveSet = new FormAnimationSetDouble(Map.of(), Map.of());
        final FormAnimationUndoDouble commitNoOp =
                new FormAnimationUndoDouble(emptyLiveSet, false, 12, selection, allNullPrev, new HashMap<>(), false);

        final HistoryEntryDetail commitNoOpDetail = registry.decode(resolver, commitNoOp, "Empty FA Op", true)
                .detail()
                .orElseThrow();
        assertEquals(Optional.of("history.after-value-unavailable"), commitNoOpDetail.degradationCode());
        assertTrue(commitNoOpDetail.changes().get(0).before().isEmpty());
        assertTrue(commitNoOpDetail.changes().get(0).after().isEmpty());

        // Post-undo dual-snapshot: both prevMap and postMap contain only null placeholders.
        final HashMap<GuidDouble, FramePosAndFormDouble> allNullPost = new LinkedHashMap<>();
        allNullPost.put(g1, null);
        allNullPost.put(g2, null);
        final FormAnimationUndoDouble undoneNoOp =
                new FormAnimationUndoDouble(null, false, 12, selection, allNullPrev, allNullPost, true);

        final HistoryEntryDetail undoneNoOpDetail = registry.decode(resolver, undoneNoOp, "Empty FA Op", false)
                .detail()
                .orElseThrow();
        assertEquals(Optional.of("history.after-value-unavailable"), undoneNoOpDetail.degradationCode());
        assertTrue(undoneNoOpDetail.changes().get(0).before().isEmpty());
        assertTrue(undoneNoOpDetail.changes().get(0).after().isEmpty());
    }

    @Test
    void allFramesTipCommitReconstructsLivePostStateAcrossGlobalAndLocalScopes() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("g1");
        final GuidDouble g2 = new GuidDouble("g2");
        final GuidDouble l1 = new GuidDouble("l1");
        final FormAnimationSetDouble liveSet = new FormAnimationSetDouble(
                Map.of(
                        g1,
                                new KeyFormsForObjectDouble(
                                        List.of(new FramePosAndFormDouble(0), new FramePosAndFormDouble(10))),
                        g2, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(20)))),
                Map.of(
                        l1,
                        new KeyFormsForObjectDouble(
                                List.of(new FramePosAndFormDouble(5), new FramePosAndFormDouble(15)))));

        final FormAnimationUndoAllFramesDouble entry = new FormAnimationUndoAllFramesDouble(
                liveSet,
                new HashMap<>(Map.of(g1, List.of(new FramePosAndFormDouble(0)))),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                false);

        final HistoryEntryDetail detail = registry.decode(resolver, entry, "Form Animation All Frames", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
        assertTrue(detail.degradationCode().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "1", "1", "0", "0")),
                detail.changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "2", "3", "1", "2")),
                detail.changes().get(0).after());
    }

    @Test
    void nonTipOrUnreadableLiveTargetDegradesToPostStateUnavailable() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("guid-1");
        final FormAnimationSetDouble liveSet = new FormAnimationSetDouble(
                Map.of(g1, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(10)))), Map.of());

        final FormAnimationUndoDouble singleEntry = new FormAnimationUndoDouble(
                liveSet,
                false,
                10,
                List.of(g1),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                new HashMap<>(),
                false);
        final HistoryEntryDetail singleDegraded = registry.decode(resolver, singleEntry, "Non-tip FA", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, singleDegraded.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), singleDegraded.degradationCode());
        assertTrue(singleDegraded.changes().get(0).before().isPresent());
        assertTrue(singleDegraded.changes().get(0).after().isEmpty());

        final FormAnimationUndoAllFramesDouble allEntry = new FormAnimationUndoAllFramesDouble(
                liveSet,
                new HashMap<>(Map.of(g1, List.of(new FramePosAndFormDouble(10)))),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                false);
        final HistoryEntryDetail allDegraded = registry.decode(resolver, allEntry, "Non-tip FA All", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, allDegraded.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), allDegraded.degradationCode());
        assertTrue(allDegraded.changes().get(0).before().isPresent());
        assertTrue(allDegraded.changes().get(0).after().isEmpty());

        // Even when livePostStateAllowed=true, an unreadable (null) live FormAnimationSet fails closed.
        final FormAnimationUndoDouble unreadableSingle = new FormAnimationUndoDouble(
                null,
                false,
                10,
                List.of(g1),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                new HashMap<>(),
                false);
        final HistoryEntryDetail unreadableDetail = registry.decode(resolver, unreadableSingle, "Null set FA", true)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, unreadableDetail.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), unreadableDetail.degradationCode());
        assertTrue(unreadableDetail.changes().get(0).after().isEmpty());
    }

    @Test
    void afterUndoGenuineEmptyPostStateRemainsFull() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();
        final GuidDouble g1 = new GuidDouble("guid-1");

        // undo() has run (canRedo == true) and captured an empty postFramePosAndForm.
        final FormAnimationUndoDouble undoneSingle = new FormAnimationUndoDouble(
                null,
                false,
                10,
                List.of(g1),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                new HashMap<>(),
                true);
        final HistoryEntryDetail singleFull = registry.decode(resolver, undoneSingle, "Undone Clear FA", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, singleFull.detailLevel());
        assertTrue(singleFull.degradationCode().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "FORM_ANIMATION_SINGLE_FRAME",
                        "10",
                        HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                        "0")),
                singleFull.changes().get(0).after());

        // undo() has run (canRedo == true) and captured empty post maps for all frames.
        final FormAnimationUndoAllFramesDouble undoneAll = new FormAnimationUndoAllFramesDouble(
                null,
                new HashMap<>(Map.of(g1, List.of(new FramePosAndFormDouble(10)))),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                true);
        final HistoryEntryDetail allFull = registry.decode(resolver, undoneAll, "Undone Clear FA All", false)
                .detail()
                .orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, allFull.detailLevel());
        assertTrue(allFull.degradationCode().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "0", "0", "0", "0")),
                allFull.changes().get(0).after());
    }

    @Test
    void groupUndoWithholdsEarlierFormAnimationWritersSharingSameFormAnimationSet() {
        final VerifiedMemberResolver resolver = formAnimationResolver();
        final NativeHistoryDecoderRegistry registry = new NativeHistoryDecoderRegistry();

        final GuidDouble g1 = new GuidDouble("guid-1");
        final GuidDouble g2 = new GuidDouble("guid-2");
        final FormAnimationSetDouble setA = new FormAnimationSetDouble(
                Map.of(
                        g1,
                        new KeyFormsForObjectDouble(
                                List.of(new FramePosAndFormDouble(10), new FramePosAndFormDouble(20)))),
                Map.of());
        final FormAnimationSetDouble setB = new FormAnimationSetDouble(
                Map.of(g2, new KeyFormsForObjectDouble(List.of(new FramePosAndFormDouble(30)))), Map.of());

        final FormAnimationUndoDouble firstOnA = new FormAnimationUndoDouble(
                setA,
                false,
                10,
                List.of(g1),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                new HashMap<>(),
                false);
        final FormAnimationUndoDouble onlyOnB = new FormAnimationUndoDouble(
                setB,
                false,
                30,
                List.of(g2),
                new HashMap<>(Map.of(g2, new FramePosAndFormDouble(30))),
                new HashMap<>(),
                false);
        final FormAnimationUndoAllFramesDouble lastOnA = new FormAnimationUndoAllFramesDouble(
                setA,
                new HashMap<>(Map.of(g1, List.of(new FramePosAndFormDouble(10)))),
                new HashMap<>(),
                new HashMap<>(),
                new HashMap<>(),
                false);

        final GroupUndoDouble group = new GroupUndoDouble("Compound FA", List.of(firstOnA, onlyOnB, lastOnA));
        final HistoryEntryDetail groupDetail =
                registry.decode(resolver, group, "Compound FA", true).detail().orElseThrow();
        final List<HistoryEntryDetail> children =
                groupDetail.group().orElseThrow().children();
        assertEquals(3, children.size());

        // Child 0 (earlier writer on setA): withheld -> PARTIAL + post-state-unavailable
        assertEquals(HistoryAction.DetailLevel.PARTIAL, children.get(0).detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), children.get(0).degradationCode());
        assertTrue(children.get(0).changes().get(0).after().isEmpty());

        // Child 1 (sole writer on setB): allowed -> FULL
        assertEquals(HistoryAction.DetailLevel.FULL, children.get(1).detailLevel());
        assertTrue(children.get(1).degradationCode().isEmpty());

        // Child 2 (last writer on setA): allowed -> FULL
        assertEquals(HistoryAction.DetailLevel.FULL, children.get(2).detailLevel());
        assertTrue(children.get(2).degradationCode().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("FORM_ANIMATION_ALL_FRAMES", "1", "2", "0", "0")),
                children.get(2).changes().get(0).after());

        // Trailing unknown node suppresses earlier FormAnimationUndo writer.
        final FormAnimationUndoDouble beforeUnknown = new FormAnimationUndoDouble(
                setA,
                false,
                10,
                List.of(g1),
                new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                new HashMap<>(),
                false);
        final GroupUndoDouble groupWithUnknown =
                new GroupUndoDouble("FA + Unknown", List.of(beforeUnknown, new UnknownUndoDouble("Opaque")));
        final HistoryEntryDetail unknownGroupDetail = registry.decode(resolver, groupWithUnknown, "FA + Unknown", true)
                .detail()
                .orElseThrow();
        final HistoryEntryDetail withheldChild =
                unknownGroupDetail.group().orElseThrow().children().get(0);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, withheldChild.detailLevel());
        assertEquals(Optional.of(POST_STATE_UNAVAILABLE), withheldChild.degradationCode());
    }

    private static VerifiedMemberResolver formAnimationResolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                List.of(
                        classSel("cubism.editor-history.semantic.group.class", GroupUndoDouble.class),
                        methodSel(
                                "cubism.editor-history.semantic.group.edits",
                                GroupUndoDouble.class,
                                "getEdits",
                                "()Ljava/util/List;"),
                        methodSel(
                                "cubism.editor-history.semantic.group.count", GroupUndoDouble.class, "getCount", "()I"),
                        methodSel(
                                "cubism.editor-history.entry.presentation-name",
                                BaseUndoDouble.class,
                                "getPresentationName",
                                "()Ljava/lang/String;"),
                        classSel("cubism.editor-history.semantic.form-animation.class", FormAnimationUndoDouble.class),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation.frame-pos",
                                FormAnimationUndoDouble.class,
                                "getFramePos",
                                "()I"),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation.is-local",
                                FormAnimationUndoDouble.class,
                                "isLocalFormAnimation",
                                "()Z"),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation.prev-frames",
                                FormAnimationUndoDouble.class,
                                "getPrevFramePosAndForm",
                                "()Ljava/util/HashMap;"),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation.post-frames",
                                FormAnimationUndoDouble.class,
                                "getPostFramePosAndForm",
                                "()Ljava/util/HashMap;"),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation.selected-guids",
                                FormAnimationUndoDouble.class,
                                "getSelectedGuids",
                                "()Ljava/util/List;"),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation.form-animation-set",
                                FormAnimationUndoDouble.class,
                                "getFormAnimationSet",
                                "()L" + internal(FormAnimationSetDouble.class) + ";"),
                        classSel(
                                "cubism.editor-history.semantic.form-animation-all.class",
                                FormAnimationUndoAllFramesDouble.class),
                        fieldSel(
                                "cubism.editor-history.semantic.form-animation-all.prev-frames",
                                FormAnimationUndoAllFramesDouble.class,
                                "prevFramePosAndForms",
                                "Ljava/util/HashMap;"),
                        fieldSel(
                                "cubism.editor-history.semantic.form-animation-all.post-frames",
                                FormAnimationUndoAllFramesDouble.class,
                                "postFramePosAndForms",
                                "Ljava/util/HashMap;"),
                        fieldSel(
                                "cubism.editor-history.semantic.form-animation-all.prev-local-frames",
                                FormAnimationUndoAllFramesDouble.class,
                                "prevFramePosAndForms_local",
                                "Ljava/util/HashMap;"),
                        fieldSel(
                                "cubism.editor-history.semantic.form-animation-all.post-local-frames",
                                FormAnimationUndoAllFramesDouble.class,
                                "postFramePosAndForms_local",
                                "Ljava/util/HashMap;"),
                        methodSel(
                                "cubism.editor-history.semantic.form-animation-all.form-animation-set",
                                FormAnimationUndoAllFramesDouble.class,
                                "getFormAnimationSet",
                                "()L" + internal(FormAnimationSetDouble.class) + ";"),
                        methodSel(
                                "cubism.editor-history.semantic.undoable.can-redo",
                                BaseUndoDouble.class,
                                "getCanRedo",
                                "()Z"),
                        methodSel(
                                "cubism.editor-model.form-animation-set.form-map",
                                FormAnimationSetDouble.class,
                                "getFormMap",
                                "(Z)Ljava/util/HashMap;"),
                        methodSel(
                                "cubism.editor-model.form-key-forms.keyframes",
                                KeyFormsForObjectDouble.class,
                                "getFramePosKeyformList",
                                "()Ljava/util/List;"),
                        methodSel(
                                "cubism.editor-model.form-frame.pos",
                                FramePosAndFormDouble.class,
                                "getFramePos",
                                "()I"),
                        methodSel(
                                "cubism.editor-model.guid.value",
                                GuidDouble.class,
                                "getValue",
                                "()Ljava/lang/String;")),
                FormAnimationUndoDecoderTest.class.getClassLoader());
    }

    private static StaticSelector classSel(final String alias, final Class<?> type) {
        return StaticSelector.classSelector(alias, internal(type));
    }

    private static StaticSelector methodSel(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(alias, internal(owner), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static StaticSelector fieldSel(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.field(
                alias,
                internal(owner),
                name,
                descriptor,
                java.lang.reflect.Modifier.PRIVATE | java.lang.reflect.Modifier.FINAL);
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public abstract static class BaseUndoDouble {
        private final String presentationName;
        private boolean canRedo;

        protected BaseUndoDouble(final String presentationName, final boolean canRedo) {
            this.presentationName = presentationName;
            this.canRedo = canRedo;
        }

        public String getPresentationName() {
            return presentationName;
        }

        public boolean getCanRedo() {
            return canRedo;
        }
    }

    public static final class GroupUndoDouble extends BaseUndoDouble {
        private final List<Object> edits;

        GroupUndoDouble(final String name, final List<Object> edits) {
            super(name, false);
            this.edits = edits;
        }

        public List<Object> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }

    public static final class UnknownUndoDouble extends BaseUndoDouble {
        UnknownUndoDouble(final String name) {
            super(name, false);
        }
    }

    public record GuidDouble(String value) {
        public String getValue() {
            return value;
        }
    }

    public record FramePosAndFormDouble(int framePos) {
        public int getFramePos() {
            return framePos;
        }
    }

    public static final class KeyFormsForObjectDouble {
        private final List<FramePosAndFormDouble> keyframes;

        KeyFormsForObjectDouble(final List<FramePosAndFormDouble> keyframes) {
            this.keyframes = keyframes;
        }

        public List<FramePosAndFormDouble> getFramePosKeyformList() {
            return keyframes;
        }

        @SuppressWarnings("unused")
        public Map<Integer, FramePosAndFormDouble> getCached_framePosKeyformMap() {
            throw new AssertionError("Decoder must never invoke side-effecting getCached_framePosKeyformMap()");
        }
    }

    public static final class FormAnimationSetDouble {
        private final HashMap<GuidDouble, KeyFormsForObjectDouble> globalMap;
        private final HashMap<GuidDouble, KeyFormsForObjectDouble> localMap;

        FormAnimationSetDouble(
                final Map<GuidDouble, KeyFormsForObjectDouble> globalMap,
                final Map<GuidDouble, KeyFormsForObjectDouble> localMap) {
            this.globalMap = new HashMap<>(globalMap);
            this.localMap = new HashMap<>(localMap);
        }

        public HashMap<GuidDouble, KeyFormsForObjectDouble> getFormMap(final boolean isLocal) {
            return isLocal ? localMap : globalMap;
        }
    }

    public static final class FormAnimationUndoDouble extends BaseUndoDouble {
        private final FormAnimationSetDouble formAnimationSet;
        private final boolean local;
        private final int framePos;
        private final List<GuidDouble> selectedGuids;
        private final HashMap<GuidDouble, FramePosAndFormDouble> prevFrames;
        private final HashMap<GuidDouble, FramePosAndFormDouble> postFrames;

        FormAnimationUndoDouble(
                final FormAnimationSetDouble formAnimationSet,
                final boolean local,
                final int framePos,
                final List<GuidDouble> selectedGuids,
                final HashMap<GuidDouble, FramePosAndFormDouble> prevFrames,
                final HashMap<GuidDouble, FramePosAndFormDouble> postFrames,
                final boolean canRedo) {
            super("FormAnimationUndo", canRedo);
            this.formAnimationSet = formAnimationSet;
            this.local = local;
            this.framePos = framePos;
            this.selectedGuids = selectedGuids;
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
        }

        public FormAnimationSetDouble getFormAnimationSet() {
            return formAnimationSet;
        }

        public boolean isLocalFormAnimation() {
            return local;
        }

        public int getFramePos() {
            return framePos;
        }

        public List<GuidDouble> getSelectedGuids() {
            return selectedGuids;
        }

        public HashMap<GuidDouble, FramePosAndFormDouble> getPrevFramePosAndForm() {
            return prevFrames;
        }

        public HashMap<GuidDouble, FramePosAndFormDouble> getPostFramePosAndForm() {
            return postFrames;
        }
    }

    public static final class FormAnimationUndoAllFramesDouble extends BaseUndoDouble {
        private final FormAnimationSetDouble formAnimationSet;

        @SuppressWarnings("unused")
        private final HashMap<GuidDouble, List<FramePosAndFormDouble>> prevFramePosAndForms;

        @SuppressWarnings("unused")
        private final HashMap<GuidDouble, List<FramePosAndFormDouble>> postFramePosAndForms;

        @SuppressWarnings("unused")
        private final HashMap<GuidDouble, List<FramePosAndFormDouble>> prevFramePosAndForms_local;

        @SuppressWarnings("unused")
        private final HashMap<GuidDouble, List<FramePosAndFormDouble>> postFramePosAndForms_local;

        FormAnimationUndoAllFramesDouble(
                final FormAnimationSetDouble formAnimationSet,
                final HashMap<GuidDouble, List<FramePosAndFormDouble>> prevGlobal,
                final HashMap<GuidDouble, List<FramePosAndFormDouble>> postGlobal,
                final HashMap<GuidDouble, List<FramePosAndFormDouble>> prevLocal,
                final HashMap<GuidDouble, List<FramePosAndFormDouble>> postLocal,
                final boolean canRedo) {
            super("FormAnimationUndoAllFrames", canRedo);
            this.formAnimationSet = formAnimationSet;
            this.prevFramePosAndForms = prevGlobal;
            this.postFramePosAndForms = postGlobal;
            this.prevFramePosAndForms_local = prevLocal;
            this.postFramePosAndForms_local = postLocal;
        }

        public FormAnimationSetDouble getFormAnimationSet() {
            return formAnimationSet;
        }
    }
}
