package dev.turboism.adapter.cubism.editor.history;

import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.desc;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.internal;
import static dev.turboism.adapter.cubism.editor.EditorTestFixtures.method;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * End-to-end verification of {@link NativeEditIngress} live post-state persistence and
 * {@link EditorHistorySnapshotProvider} re-decode recovery for {@code FormAnimationUndo}.
 */
final class FormAnimationIngressAndSnapshotRecoveryTest {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";

    @Test
    void batchedCommitsPersistOnlyTipLivePostStateAndUndoRecoversNonTipEntryInSnapshots() {
        final VerifiedMemberResolver resolver = formAnimationHistoryResolver();
        final Manager manager = new Manager();
        Host.document = new Document(manager);

        final List<HistoryEntryDetail> observedDetails = new ArrayList<>();
        final NativeEditIngress ingress = new NativeEditIngress(
                resolver,
                manager,
                (op, origin, subject, label) -> {},
                () -> {},
                new HistoryLifecycleEvents(),
                observedDetails::add);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 1L);

        ingress.attach();
        try {
            final GuidDouble g1 = new GuidDouble("guid-1");
            final GuidDouble g2 = new GuidDouble("guid-2");
            final FormAnimationSetDouble liveSet = new FormAnimationSetDouble();

            // Commit 1: edit frame 10 for g1, leaving postFramePosAndForm empty and canRedo=false.
            liveSet.putGlobal(g1, List.of(new FramePosAndFormDouble(10)));
            final FormAnimationUndoEntry first = new FormAnimationUndoEntry(
                    "Edit Form Animation 1", liveSet, false, 10, List.of(g1), new HashMap<>(), new HashMap<>(), false);
            manager.commit(first);

            // Commit 2 arrives before drain(): liveSet advances to include g2 at frame 10 as well.
            liveSet.putGlobal(g2, List.of(new FramePosAndFormDouble(10)));
            final FormAnimationUndoEntry second = new FormAnimationUndoEntry(
                    "Edit Form Animation 2",
                    liveSet,
                    false,
                    10,
                    List.of(g1, g2),
                    new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                    new HashMap<>(),
                    false);
            manager.commit(second);

            // Draining coalesces both commits into one batch: first is non-tip (withheld), second is tip
            // (live-reconstructed).
            assertEquals(1, ingress.drain());

            // Non-tip first entry degraded and MUST NOT be persisted as observed detail so later undo() can recover.
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(first).isEmpty(),
                    "degraded post-state-unavailable detail must not be persisted in observed cache");

            // Tip second entry reconstructed live post-state as FULL and IS persisted.
            final HistoryEntryDetail persistedSecond =
                    EditorHistoryMetadataRegistry.observed(second).orElseThrow();
            assertEquals(HistoryAction.DetailLevel.FULL, persistedSecond.detailLevel());
            assertTrue(persistedSecond.degradationCode().isEmpty());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken(
                            "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                            "10",
                            HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                            "2",
                            "guid-1, guid-2")),
                    persistedSecond.changes().get(0).after());

            // Mutate liveSet further to prove snapshot projection uses persisted tip detail for second
            // and degrades first (since first was never undone yet).
            liveSet.clearGlobal();
            final HistorySnapshot beforeUndo = provider.snapshot();
            assertEquals(2, beforeUndo.entries().size());
            final HistoryEntryDetail firstBeforeUndo =
                    beforeUndo.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.PARTIAL, firstBeforeUndo.detailLevel());
            assertEquals(Optional.of(POST_STATE_UNAVAILABLE), firstBeforeUndo.degradationCode());
            assertTrue(firstBeforeUndo.changes().get(0).after().isEmpty());

            final HistoryEntryDetail secondBeforeUndo =
                    beforeUndo.entries().get(1).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, secondBeforeUndo.detailLevel());
            assertTrue(secondBeforeUndo.degradationCode().isEmpty());
            assertEquals(
                    persistedSecond.changes().get(0).after(),
                    secondBeforeUndo.changes().get(0).after());

            // Simulate Cubism undo() running on first: populates postFramePosAndForm and flips canRedo=true.
            first.simulateUndo(Map.of(g1, new FramePosAndFormDouble(10)));
            manager.setPosition(0);

            // Snapshot re-decodes first to FULL using the now-captured postFramePosAndForm.
            final HistorySnapshot afterUndo = provider.snapshot();
            final HistoryEntryDetail firstAfterUndo = afterUndo.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, firstAfterUndo.detailLevel());
            assertTrue(firstAfterUndo.degradationCode().isEmpty());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken(
                            "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                            "10",
                            HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                            "1",
                            "guid-1")),
                    firstAfterUndo.changes().get(0).after());
        } finally {
            ingress.close();
            Host.document = null;
        }
    }

    @Test
    void genuineEmptyPostStateAfterUndoProjectsAsFullWithoutDegradation() {
        final VerifiedMemberResolver resolver = formAnimationHistoryResolver();
        final Manager manager = new Manager();
        Host.document = new Document(manager);
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 2L);
        try {
            final GuidDouble g1 = new GuidDouble("guid-1");
            final FormAnimationUndoEntry cleared = new FormAnimationUndoEntry(
                    "Delete Form Animation Keyframe",
                    new FormAnimationSetDouble(),
                    false,
                    15,
                    List.of(g1),
                    new HashMap<>(Map.of(g1, new FramePosAndFormDouble(15))),
                    new HashMap<>(),
                    true);
            manager.commit(cleared);

            final HistoryEntryDetail detail =
                    provider.snapshot().entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, detail.detailLevel());
            assertTrue(detail.degradationCode().isEmpty());
            assertEquals(
                    Optional.of(HistoryVocabulary.encodeValueToken(
                            "FORM_ANIMATION_SINGLE_FRAME",
                            "15",
                            HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                            "0")),
                    detail.changes().get(0).after());
        } finally {
            Host.document = null;
        }
    }

    @Test
    void nullPlaceholderSnapshotsMatchCommitTimeAndPostUndoAndSuppressAllNullNoOp() {
        final VerifiedMemberResolver resolver = formAnimationHistoryResolver();
        final Manager manager = new Manager();
        Host.document = new Document(manager);

        final NativeEditIngress ingress = new NativeEditIngress(
                resolver, manager, (op, origin, subject, label) -> {}, () -> {}, new HistoryLifecycleEvents(), d -> {});
        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 4L);

        ingress.attach();
        try {
            final GuidDouble g1 = new GuidDouble("guid-1");
            final GuidDouble g2 = new GuidDouble("guid-2");
            final GuidDouble g3 = new GuidDouble("guid-3");
            final List<GuidDouble> selection = List.of(g1, g2, g3);
            final FormAnimationSetDouble liveSet = new FormAnimationSetDouble();

            // Commit 1 (non-tip when coalesced with Commit 2): 3 selected objects with all-null prevFrames,
            // g2 gets a keyframe at frame 10.
            final HashMap<GuidDouble, FramePosAndFormDouble> allNullPrev = new LinkedHashMap<>();
            allNullPrev.put(g1, null);
            allNullPrev.put(g2, null);
            allNullPrev.put(g3, null);
            liveSet.putGlobal(g2, List.of(new FramePosAndFormDouble(10)));
            final FormAnimationUndoEntry addedEntry = new FormAnimationUndoEntry(
                    "Add FA Keyframe", liveSet, false, 10, selection, allNullPrev, new HashMap<>(), false);
            manager.commit(addedEntry);

            // Commit 2 (tip): mixed prevFrames (g2 non-null, g1 & g3 null), g3 also gets a keyframe at frame 10.
            final HashMap<GuidDouble, FramePosAndFormDouble> mixedPrev = new LinkedHashMap<>();
            mixedPrev.put(g1, null);
            mixedPrev.put(g2, new FramePosAndFormDouble(10));
            mixedPrev.put(g3, null);
            liveSet.putGlobal(g3, List.of(new FramePosAndFormDouble(10)));
            final FormAnimationUndoEntry mixedTipEntry = new FormAnimationUndoEntry(
                    "Add Second FA Keyframe", liveSet, false, 10, selection, mixedPrev, new HashMap<>(), false);
            manager.commit(mixedTipEntry);

            assertEquals(1, ingress.drain());

            final Optional<String> expectedZero = Optional.of(HistoryVocabulary.encodeValueToken(
                    "FORM_ANIMATION_SINGLE_FRAME",
                    "10",
                    HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                    "0"));
            final Optional<String> expectedOne = Optional.of(HistoryVocabulary.encodeValueToken(
                    "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                    "10",
                    HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                    "1",
                    "guid-2"));
            final Optional<String> expectedTwo = Optional.of(HistoryVocabulary.encodeValueToken(
                    "FORM_ANIMATION_SINGLE_FRAME_WITH_KEYS",
                    "10",
                    HistoryVocabulary.encodeValueToken("FORM_ANIMATION_SCOPE_GLOBAL"),
                    "2",
                    "guid-2, guid-3"));

            // Tip commit reconstructed live post-state with before=1 (only guid-2) and after=2 (guid-2, guid-3).
            final HistoryEntryDetail persistedTip =
                    EditorHistoryMetadataRegistry.observed(mixedTipEntry).orElseThrow();
            assertEquals(HistoryAction.DetailLevel.FULL, persistedTip.detailLevel());
            assertTrue(persistedTip.degradationCode().isEmpty());
            assertEquals(expectedOne, persistedTip.changes().get(0).before());
            assertEquals(expectedTwo, persistedTip.changes().get(0).after());

            // Before undo, non-tip entry degrades to POST_STATE_UNAVAILABLE with before=0 (not 3).
            final HistorySnapshot beforeUndo = provider.snapshot();
            final HistoryEntryDetail firstBeforeUndo =
                    beforeUndo.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.PARTIAL, firstBeforeUndo.detailLevel());
            assertEquals(Optional.of(POST_STATE_UNAVAILABLE), firstBeforeUndo.degradationCode());
            assertEquals(expectedZero, firstBeforeUndo.changes().get(0).before());
            assertTrue(firstBeforeUndo.changes().get(0).after().isEmpty());

            // Simulate host undo() populating postFrames with 1 non-null + 2 null placeholders.
            final HashMap<GuidDouble, FramePosAndFormDouble> postWithNulls = new LinkedHashMap<>();
            postWithNulls.put(g1, null);
            postWithNulls.put(g2, new FramePosAndFormDouble(10));
            postWithNulls.put(g3, null);
            addedEntry.simulateUndo(postWithNulls);
            manager.setPosition(0);

            final HistorySnapshot afterUndo = provider.snapshot();
            final HistoryEntryDetail firstAfterUndo = afterUndo.entries().get(0).detail();
            assertEquals(HistoryAction.DetailLevel.FULL, firstAfterUndo.detailLevel());
            assertTrue(firstAfterUndo.degradationCode().isEmpty());
            assertEquals(expectedZero, firstAfterUndo.changes().get(0).before());
            assertEquals(expectedOne, firstAfterUndo.changes().get(0).after());

            // Commit an all-null no-op entry (both prev and post have only null placeholders) -> suppressed summaries.
            final HashMap<GuidDouble, FramePosAndFormDouble> allNullPost = new LinkedHashMap<>();
            allNullPost.put(g1, null);
            allNullPost.put(g2, null);
            allNullPost.put(g3, null);
            final FormAnimationUndoEntry noOpUndone = new FormAnimationUndoEntry(
                    "Empty FA Op", liveSet, false, 10, selection, allNullPrev, allNullPost, true);
            manager.commit(noOpUndone);
            final HistoryEntryDetail noOpDetail =
                    provider.snapshot().entries().get(0).detail();
            assertEquals(Optional.of("history.after-value-unavailable"), noOpDetail.degradationCode());
            assertTrue(noOpDetail.changes().get(0).before().isEmpty());
            assertTrue(noOpDetail.changes().get(0).after().isEmpty());
        } finally {
            ingress.close();
            Host.document = null;
        }
    }

    @Test
    void regularHoistedAndNestedGroupUndosRecoverToFullAfterUndoAndUndoRedoWithoutIntermediateSnapshot() {
        final VerifiedMemberResolver resolver = formAnimationHistoryResolver();
        final Manager manager = new Manager();
        Host.document = new Document(manager);

        final EditorHistorySnapshotProvider provider =
                new EditorHistorySnapshotProvider(() -> Optional.of(resolver), () -> 3L);
        final NativeEditIngress ingress = new NativeEditIngress(
                resolver,
                manager,
                (op, origin, subject, label) -> {},
                provider::markPrimaryDirty,
                new HistoryLifecycleEvents(),
                d -> {});
        ingress.attach();
        try {
            final GuidDouble g1 = new GuidDouble("guid-1");
            final GuidDouble g2 = new GuidDouble("guid-2");
            final FormAnimationSetDouble liveSet = new FormAnimationSetDouble();
            liveSet.putGlobal(g1, List.of(new FramePosAndFormDouble(10)));
            liveSet.putGlobal(g2, List.of(new FramePosAndFormDouble(10)));

            // 1. Regular GroupUndo (different targets g1 vs g2 on same FormAnimationSetDouble -> earlier writer
            //    withheld with post-state-unavailable, parent top-level = group-partial).
            final FormAnimationUndoEntry regularChild1 = new FormAnimationUndoEntry(
                    "Edit g1", liveSet, false, 10, List.of(g1), new HashMap<>(), new HashMap<>(), false);
            final FormAnimationUndoEntry regularChild2 = new FormAnimationUndoEntry(
                    "Edit g2", liveSet, false, 10, List.of(g2), new HashMap<>(), new HashMap<>(), false);
            final GroupUndoEntry regularGroup =
                    new GroupUndoEntry("Regular Group", List.of(regularChild1, regularChild2));
            manager.commit(regularGroup);
            assertEquals(1, ingress.drain());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(regularGroup).isEmpty(),
                    "regular GroupUndo with pending post-state child must not be persisted");

            // 2. Hoisted uniform-subject GroupUndo (same target g1, same frame -> earlier writer withheld,
            //    parent top-level = group-values-vary before undo and FULL after undo populates child 1).
            final FormAnimationUndoEntry hoistedChild1 = new FormAnimationUndoEntry(
                    "Hoisted 1", liveSet, false, 10, List.of(g1), new HashMap<>(), new HashMap<>(), false);
            final FormAnimationUndoEntry hoistedChild2 = new FormAnimationUndoEntry(
                    "Hoisted 2",
                    liveSet,
                    false,
                    10,
                    List.of(g1),
                    new HashMap<>(),
                    new HashMap<>(Map.of(g1, new FramePosAndFormDouble(10))),
                    true);
            final GroupUndoEntry hoistedGroup =
                    new GroupUndoEntry("Hoisted Group", List.of(hoistedChild1, hoistedChild2));
            manager.commit(hoistedGroup);
            assertEquals(1, ingress.drain());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(hoistedGroup).isEmpty(),
                    "hoisted GroupUndo with pending post-state child must not be persisted");

            // 3. Nested GroupUndo (outer -> inner -> two same-target FormAnimationUndoEntry children).
            final FormAnimationUndoEntry nestedChild1 = new FormAnimationUndoEntry(
                    "Nested 1", liveSet, false, 10, List.of(g1), new HashMap<>(), new HashMap<>(), false);
            final FormAnimationUndoEntry nestedChild2 = new FormAnimationUndoEntry(
                    "Nested 2", liveSet, false, 10, List.of(g1), new HashMap<>(), new HashMap<>(), false);
            final GroupUndoEntry innerGroup = new GroupUndoEntry("Inner Group", List.of(nestedChild1, nestedChild2));
            final GroupUndoEntry nestedGroup = new GroupUndoEntry("Outer Group", List.of(innerGroup));
            manager.commit(nestedGroup);
            assertEquals(1, ingress.drain());
            assertTrue(
                    EditorHistoryMetadataRegistry.observed(nestedGroup).isEmpty(),
                    "nested GroupUndo with pending post-state descendant must not be persisted");

            // 4. Add a trailing settled marker entry so all three groups sit below the tip (settled=true).
            final FormAnimationUndoEntry tipEntry = new FormAnimationUndoEntry(
                    "Tip Edit", liveSet, false, 20, List.of(g1), new HashMap<>(), new HashMap<>(), false);
            manager.commit(tipEntry);
            assertEquals(1, ingress.drain());

            // Take initial snapshot while all three groups are settled (exercises settled-prefix + memo paths).
            final HistorySnapshot initial = provider.snapshot();
            assertEquals(4, initial.entries().size());
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL,
                    initial.entries().get(0).detail().detailLevel());
            assertEquals(
                    Optional.of("history.detail.group-partial"),
                    initial.entries().get(0).detail().degradationCode());
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL,
                    initial.entries().get(1).detail().detailLevel());
            assertEquals(
                    Optional.of("history.detail.group-values-vary"),
                    initial.entries().get(1).detail().degradationCode());
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL,
                    initial.entries().get(2).detail().detailLevel());
            assertEquals(
                    Optional.of("history.detail.group-partial"),
                    initial.entries().get(2).detail().degradationCode());

            // Simulate undo() populating redo post-state on all three groups, then immediately redo() back to
            // position=4 WITHOUT calling provider.snapshot() in between!
            final Map<GuidDouble, FramePosAndFormDouble> capturedG1 = Map.of(g1, new FramePosAndFormDouble(10));
            final Map<GuidDouble, FramePosAndFormDouble> capturedG2 = Map.of(g2, new FramePosAndFormDouble(10));
            regularChild1.simulateUndo(capturedG1);
            regularChild2.simulateUndo(capturedG2);
            hoistedChild1.simulateUndo(capturedG1);
            hoistedChild2.simulateUndo(capturedG1);
            nestedChild1.simulateUndo(capturedG1);
            nestedChild2.simulateUndo(capturedG1);
            manager.setPosition(0);
            assertEquals(1, ingress.drain());
            manager.setPosition(4);
            assertEquals(1, ingress.drain());

            // Snapshot after undo()+redo() must NOT reuse stale settled prefix or memoized partial details:
            // all three GroupUndo entries must re-decode and recover to FULL.
            final HistorySnapshot afterUndoRedo = provider.snapshot();
            for (int index = 0; index < 3; index++) {
                final HistoryEntryDetail recovered =
                        afterUndoRedo.entries().get(index).detail();
                assertEquals(
                        HistoryAction.DetailLevel.FULL,
                        recovered.detailLevel(),
                        "group entry at index " + index + " must recover to FULL after undo+redo");
                assertTrue(
                        recovered.degradationCode().isEmpty(),
                        "recovered group entry at index " + index + " must have no degradation code");
            }

            // Also verify direct undo() recovery (when entries are in the redo tail, settled=false).
            manager.setPosition(0);
            assertTrue(ingress.drain() >= 1);
            final HistorySnapshot afterUndo = provider.snapshot();
            for (int index = 0; index < 3; index++) {
                final HistoryEntryDetail recovered =
                        afterUndo.entries().get(index).detail();
                assertEquals(
                        HistoryAction.DetailLevel.FULL,
                        recovered.detailLevel(),
                        "group entry at index " + index + " must remain FULL in redo tail after undo");
                assertTrue(recovered.degradationCode().isEmpty());
            }
        } finally {
            ingress.close();
            Host.document = null;
        }
    }

    static VerifiedMemberResolver formAnimationHistoryResolver() {
        return TestVerifiedResolvers.create(
                "5.3.02",
                "adapter.editor-model.readwrite",
                Set.of("cubism.editor-model.read", "cubism.editor-history.read", "cubism.editor-history.semantic-read"),
                List.of(
                        StaticSelector.classSelector("cubism.editor-model.app-controller.class", internal(Host.class)),
                        StaticSelector.staticMethod(
                                "cubism.editor-model.app-controller.instance",
                                internal(Host.class),
                                "instance",
                                desc(Host.class),
                                StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                        method(
                                "cubism.editor-model.app-controller.current-document",
                                Host.class,
                                "currentDocument",
                                desc(Document.class)),
                        StaticSelector.classSelector(
                                "cubism.editor-model.modeling-document.class", internal(Document.class)),
                        method(
                                "cubism.editor-history.document.undo-manager",
                                Document.class,
                                "undoManager",
                                desc(Manager.class)),
                        StaticSelector.classSelector("cubism.editor-history.manager.class", internal(Manager.class)),
                        method("cubism.editor-history.manager.entries", Manager.class, "entries", "()Ljava/util/List;"),
                        method("cubism.editor-history.manager.position", Manager.class, "position", "()I"),
                        method("cubism.editor-history.manager.can-undo", Manager.class, "canUndo", "()Z"),
                        method("cubism.editor-history.manager.can-redo", Manager.class, "canRedo", "()Z"),
                        StaticSelector.classSelector(
                                NativeUndoIngressObserver.LISTENER_CLASS_ALIAS,
                                internal(NativeUndoIngressObserverTest.Listener.class)),
                        method(
                                NativeUndoIngressObserver.LISTENER_ADD_ALIAS,
                                Manager.class,
                                "addUndoStateChangeListener",
                                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                        method(
                                NativeUndoIngressObserver.LISTENER_REMOVE_ALIAS,
                                Manager.class,
                                "removeUndoStateChangeListener",
                                "(L" + internal(NativeUndoIngressObserverTest.Listener.class) + ";)V"),
                        StaticSelector.classSelector("cubism.editor-history.entry.class", internal(EntryBase.class)),
                        method(
                                "cubism.editor-history.entry.presentation-name",
                                EntryBase.class,
                                "presentationName",
                                "()Ljava/lang/String;"),
                        method("cubism.editor-history.entry.significant", EntryBase.class, "significant", "()Z"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.group.class", internal(GroupUndoEntry.class)),
                        method(
                                "cubism.editor-history.semantic.group.edits",
                                GroupUndoEntry.class,
                                "getEdits",
                                "()Ljava/util/List;"),
                        method("cubism.editor-history.semantic.group.count", GroupUndoEntry.class, "getCount", "()I"),
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.form-animation.class",
                                internal(FormAnimationUndoEntry.class)),
                        method(
                                "cubism.editor-history.semantic.form-animation.frame-pos",
                                FormAnimationUndoEntry.class,
                                "getFramePos",
                                "()I"),
                        method(
                                "cubism.editor-history.semantic.form-animation.is-local",
                                FormAnimationUndoEntry.class,
                                "isLocalFormAnimation",
                                "()Z"),
                        method(
                                "cubism.editor-history.semantic.form-animation.prev-frames",
                                FormAnimationUndoEntry.class,
                                "getPrevFramePosAndForm",
                                "()Ljava/util/HashMap;"),
                        method(
                                "cubism.editor-history.semantic.form-animation.post-frames",
                                FormAnimationUndoEntry.class,
                                "getPostFramePosAndForm",
                                "()Ljava/util/HashMap;"),
                        method(
                                "cubism.editor-history.semantic.form-animation.selected-guids",
                                FormAnimationUndoEntry.class,
                                "getSelectedGuids",
                                "()Ljava/util/List;"),
                        method(
                                "cubism.editor-history.semantic.form-animation.form-animation-set",
                                FormAnimationUndoEntry.class,
                                "getFormAnimationSet",
                                "()L" + internal(FormAnimationSetDouble.class) + ";"),
                        method(
                                "cubism.editor-history.semantic.undoable.can-redo",
                                FormAnimationUndoEntry.class,
                                "getCanRedo",
                                "()Z"),
                        method(
                                "cubism.editor-model.form-animation-set.form-map",
                                FormAnimationSetDouble.class,
                                "getFormMap",
                                "(Z)Ljava/util/HashMap;"),
                        method(
                                "cubism.editor-model.form-key-forms.keyframes",
                                KeyFormsForObjectDouble.class,
                                "getFramePosKeyformList",
                                "()Ljava/util/List;"),
                        method("cubism.editor-model.form-frame.pos", FramePosAndFormDouble.class, "getFramePos", "()I"),
                        method("cubism.editor-model.guid.value", GuidDouble.class, "getValue", "()Ljava/lang/String;")),
                FormAnimationIngressAndSnapshotRecoveryTest.class.getClassLoader());
    }

    public static final class Host {
        static Document document;

        public static Host instance() {
            return new Host();
        }

        public Document currentDocument() {
            return document;
        }
    }

    public static final class Document {
        private final Manager undoManager;

        Document(final Manager undoManager) {
            this.undoManager = undoManager;
        }

        public Manager undoManager() {
            return undoManager;
        }
    }

    public static final class Manager {
        private final List<EntryBase> entries = new ArrayList<>();
        private final List<NativeUndoIngressObserverTest.Listener> listeners = new ArrayList<>();
        private int position;

        public List<EntryBase> entries() {
            return entries;
        }

        public int position() {
            return position;
        }

        public boolean canUndo() {
            return position > 0;
        }

        public boolean canRedo() {
            return position < entries.size();
        }

        public void addUndoStateChangeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.add(listener);
        }

        public void removeUndoStateChangeListener(final NativeUndoIngressObserverTest.Listener listener) {
            listeners.remove(listener);
        }

        void commit(final EntryBase entry) {
            while (entries.size() > position) {
                entries.remove(entries.size() - 1);
            }
            entries.add(entry);
            position++;
            fire();
        }

        void setPosition(final int newPos) {
            position = newPos;
            fire();
        }

        private void fire() {
            for (final NativeUndoIngressObserverTest.Listener listener : List.copyOf(listeners)) {
                listener.onStateChanged(new Object());
            }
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
            this.keyframes = List.copyOf(keyframes);
        }

        public List<FramePosAndFormDouble> getFramePosKeyformList() {
            return keyframes;
        }
    }

    public static final class FormAnimationSetDouble {
        private final HashMap<GuidDouble, KeyFormsForObjectDouble> globalMap = new HashMap<>();
        private final HashMap<GuidDouble, KeyFormsForObjectDouble> localMap = new HashMap<>();

        void putGlobal(final GuidDouble guid, final List<FramePosAndFormDouble> frames) {
            globalMap.put(guid, new KeyFormsForObjectDouble(frames));
        }

        void clearGlobal() {
            globalMap.clear();
        }

        public HashMap<GuidDouble, KeyFormsForObjectDouble> getFormMap(final boolean isLocal) {
            return isLocal ? localMap : globalMap;
        }
    }

    public abstract static class EntryBase {
        private final String label;

        EntryBase(final String label) {
            this.label = label;
        }

        public String presentationName() {
            return label;
        }

        public boolean significant() {
            return true;
        }
    }

    public static final class GroupUndoEntry extends EntryBase {
        private final List<Object> edits;

        GroupUndoEntry(final String label, final List<Object> edits) {
            super(label);
            this.edits = List.copyOf(edits);
        }

        public List<Object> getEdits() {
            return edits;
        }

        public int getCount() {
            return edits.size();
        }
    }

    public static final class FormAnimationUndoEntry extends EntryBase {
        private final FormAnimationSetDouble formAnimationSet;
        private final boolean local;
        private final int framePos;
        private final List<GuidDouble> selectedGuids;
        private final HashMap<GuidDouble, FramePosAndFormDouble> prevFrames;
        private final HashMap<GuidDouble, FramePosAndFormDouble> postFrames;
        private boolean canRedo;

        FormAnimationUndoEntry(
                final String label,
                final FormAnimationSetDouble formAnimationSet,
                final boolean local,
                final int framePos,
                final List<GuidDouble> selectedGuids,
                final HashMap<GuidDouble, FramePosAndFormDouble> prevFrames,
                final HashMap<GuidDouble, FramePosAndFormDouble> postFrames,
                final boolean canRedo) {
            super(label);
            this.formAnimationSet = formAnimationSet;
            this.local = local;
            this.framePos = framePos;
            this.selectedGuids = selectedGuids;
            this.prevFrames = prevFrames;
            this.postFrames = postFrames;
            this.canRedo = canRedo;
        }

        void simulateUndo(final Map<GuidDouble, FramePosAndFormDouble> capturedPost) {
            postFrames.clear();
            postFrames.putAll(capturedPost);
            canRedo = true;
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

        public boolean getCanRedo() {
            return canRedo;
        }
    }
}
