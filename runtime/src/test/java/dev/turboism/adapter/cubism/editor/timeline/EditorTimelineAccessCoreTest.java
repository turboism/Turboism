package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link EditorTimelineAccessCore} postcondition gating and fail-closed rollback ordering
 * ({@code undo.group-undo} strictly before {@code edit-mode-base.end(true, null)}).
 */
class EditorTimelineAccessCoreTest {

    @Test
    void writeCommitsAndPublishesRefreshWhenPostconditionPasses() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        onEdt(() ->
                core.write(host.sceneDoc, host.target, "Rename Track", () -> host.events.add("mutate"), () -> true));

        assertEquals(
                List.of(
                        "begin:Rename Track",
                        "simpleUndo:Rename Track",
                        "undo.add",
                        "undo.addListener",
                        "mutate",
                        "updateProject",
                        "repaint:true",
                        "updateModified",
                        "end:false"),
                host.events);
    }

    @Test
    void writeInvokesGroupUndoBeforeAbortingEditModeWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> core.write(
                        host.sceneDoc, host.target, "Rename Track", () -> host.events.add("mutate"), () -> false)));

        assertTrue(failure.getMessage().contains("Rename Track"));
        assertEquals(
                List.of(
                        "begin:Rename Track",
                        "simpleUndo:Rename Track",
                        "undo.add",
                        "undo.addListener",
                        "mutate",
                        "groupUndo.undo",
                        "end:true"),
                host.events);
        assertFalse(host.events.contains("updateProject"));
        assertFalse(host.events.contains("repaint:true"));
        assertFalse(host.events.contains("updateModified"));
    }

    @Test
    void writeWithUndoFactoryInvokesGroupUndoBeforeAbortingEditModeWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> core.write(
                        host.sceneDoc,
                        "Custom Undo Edit",
                        () -> {
                            host.events.add("createUndo");
                            return new FakeUndo();
                        },
                        () -> host.events.add("mutate"),
                        () -> false)));

        assertTrue(failure.getMessage().contains("Custom Undo Edit"));
        assertEquals(
                List.of(
                        "begin:Custom Undo Edit",
                        "createUndo",
                        "undo.add",
                        "undo.addListener",
                        "mutate",
                        "groupUndo.undo",
                        "end:true"),
                host.events);
    }

    @Test
    void writeWithLambdaUndoInvokesGroupUndoBeforeAbortingEditModeWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);
        final AtomicBoolean undoRan = new AtomicBoolean(false);

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> core.writeWithLambdaUndo(
                        host.sceneDoc,
                        host.target,
                        "Delete Scene",
                        () -> {
                            host.events.add("lambdaUndo");
                            undoRan.set(true);
                        },
                        () -> host.events.add("lambdaRedo"),
                        () -> host.events.add("mutate"),
                        () -> false)));

        assertTrue(failure.getMessage().contains("Delete Scene"));
        assertTrue(undoRan.get(), "groupUndo.undo must replay the admitted LambdaUndo before aborting ACEditMode");
        final int groupUndoIdx = host.events.indexOf("groupUndo.undo");
        final int lambdaUndoIdx = host.events.indexOf("lambdaUndo");
        final int endAbortIdx = host.events.indexOf("end:true");
        assertTrue(
                groupUndoIdx >= 0 && lambdaUndoIdx > groupUndoIdx && endAbortIdx > lambdaUndoIdx,
                "Expected groupUndo -> lambdaUndo -> end(true), got: " + host.events);
        assertFalse(host.events.contains("updateProject"));
    }

    @Test
    void writeWithSceneBasicDataUndoInvokesGroupUndoBeforeAbortingEditModeWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> core.writeWithSceneBasicDataUndo(
                        host.sceneDoc,
                        host.sceneSource,
                        "Set Scene FPS",
                        () -> host.events.add("mutate"),
                        () -> false)));

        assertTrue(failure.getMessage().contains("Set Scene FPS"));
        assertEquals(
                List.of(
                        "begin:Set Scene FPS",
                        "sceneBasicDataUndo:Set Scene FPS",
                        "undo.add",
                        "undo.addListener",
                        "mutate",
                        "groupUndo.undo",
                        "end:true"),
                host.events);
    }

    @Test
    void writeBatchInvokesGroupUndoBeforeAbortingEditModeWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        final IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> core.writeBatch(
                        host.sceneDoc,
                        List.of(host.target, new Object()),
                        "Batch Keyframes",
                        () -> host.events.add("mutateBatch"),
                        () -> false)));

        assertTrue(failure.getMessage().contains("Batch Keyframes"));
        final int groupUndoIdx = host.events.indexOf("groupUndo.undo");
        final int endAbortIdx = host.events.indexOf("end:true");
        assertTrue(
                groupUndoIdx >= 0 && endAbortIdx > groupUndoIdx,
                "Expected groupUndo strictly before end(true), got: " + host.events);
        assertFalse(host.events.contains("updateProject"));
        assertFalse(host.events.contains("repaint:true"));
        assertFalse(host.events.contains("updateModified"));
    }

    @Test
    void writeBatchCommitsWhenPostconditionPasses() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        onEdt(() -> core.writeBatch(
                host.sceneDoc,
                List.of(host.target),
                "Batch Keyframes",
                () -> host.events.add("mutateBatch"),
                () -> true));

        assertFalse(host.events.contains("groupUndo.undo"));
        assertTrue(host.events.contains("end:false"));
        assertTrue(host.events.contains("updateProject"));
        assertTrue(host.events.contains("repaint:true"));
        assertTrue(host.events.contains("updateModified"));
    }

    @Test
    void writeRequiresNonNullVerifyAppliedPredicate() {
        final FakeHost host = new FakeHost();
        final EditorTimelineAccessCore core = core(host);

        assertThrows(
                NullPointerException.class,
                () -> onEdt(() -> core.write(host.sceneDoc, host.target, "Null Predicate", () -> {}, null)));
        assertThrows(
                NullPointerException.class,
                () -> onEdt(
                        () -> core.writeBatch(host.sceneDoc, List.of(host.target), "Null Predicate", () -> {}, null)));
        assertTrue(host.events.isEmpty(), "edit mode must not even begin when verifyApplied is null");
    }

    @Test
    void writeWithLoopAssistRunsBeforeAndAfterInsideSingleUndoTransaction() {
        final FakeHost host = new FakeHost();
        final List<String> loopEvents = new ArrayList<>();
        final TimelineLoopEditAssistHook hook = recordingLoopHook(loopEvents, host.events);
        final EditorTimelineAccessCore core = core(host, hook);

        onEdt(() -> core.writeWithLoopAssist(
                host.sceneDoc, host.sceneSource, host.target, "Set Keyframe", () -> host.events.add("mutate"), () -> {
                    host.events.add("verify");
                    return true;
                }));

        assertEquals(
                List.of(
                        "begin:Set Keyframe",
                        "simpleUndo:Set Keyframe",
                        "undo.add",
                        "undo.addListener",
                        "loop.before",
                        "mutate",
                        "verify",
                        "loop.after",
                        "loop.close",
                        "updateProject",
                        "repaint:true",
                        "updateModified",
                        "end:false"),
                host.events);
        assertEquals(List.of("before", "after", "close"), loopEvents);
    }

    @Test
    void writeWithLoopAssistSkipsAfterAndClosesSessionWhenPostconditionFails() {
        final FakeHost host = new FakeHost();
        final List<String> loopEvents = new ArrayList<>();
        final TimelineLoopEditAssistHook hook = recordingLoopHook(loopEvents, host.events);
        final EditorTimelineAccessCore core = core(host, hook);

        assertThrows(
                IllegalStateException.class,
                () -> onEdt(() -> core.writeWithLoopAssist(
                        host.sceneDoc,
                        host.sceneSource,
                        host.target,
                        "Set Keyframe",
                        () -> host.events.add("mutate"),
                        () -> {
                            host.events.add("verify:false");
                            return false;
                        })));

        assertEquals(
                List.of(
                        "begin:Set Keyframe",
                        "simpleUndo:Set Keyframe",
                        "undo.add",
                        "undo.addListener",
                        "loop.before",
                        "mutate",
                        "verify:false",
                        "loop.close",
                        "groupUndo.undo",
                        "end:true"),
                host.events);
        assertEquals(List.of("before", "close"), loopEvents);
    }

    @Test
    void writeBatchAndWriteWithUndosWithLoopAssistWrapInsideSingleUndoTransaction() {
        final FakeHost batchHost = new FakeHost();
        final List<String> batchLoopEvents = new ArrayList<>();
        final EditorTimelineAccessCore batchCore =
                core(batchHost, recordingLoopHook(batchLoopEvents, batchHost.events));

        onEdt(() -> batchCore.writeBatchWithLoopAssist(
                batchHost.sceneDoc,
                batchHost.sceneSource,
                List.of(batchHost.target),
                "Batch Keyframe Edit",
                () -> batchHost.events.add("mutateBatch"),
                () -> true));

        assertEquals(
                List.of(
                        "begin:Batch Keyframe Edit",
                        "undo.addListener",
                        "simpleUndo:Batch Keyframe Edit",
                        "undo.add",
                        "loop.before",
                        "mutateBatch",
                        "loop.after",
                        "loop.close",
                        "updateProject",
                        "repaint:true",
                        "updateModified",
                        "end:false"),
                batchHost.events);
        assertEquals(List.of("before", "after", "close"), batchLoopEvents);

        final FakeHost undosHost = new FakeHost();
        final List<String> undosLoopEvents = new ArrayList<>();
        final EditorTimelineAccessCore undosCore =
                core(undosHost, recordingLoopHook(undosLoopEvents, undosHost.events));

        onEdt(() -> undosCore.writeWithUndosWithLoopAssist(
                undosHost.sceneDoc,
                undosHost.sceneSource,
                "Retime Keyframes",
                List.of(FakeUndo::new),
                () -> undosHost.events.add("mutateRetime"),
                () -> true));

        assertEquals(
                List.of(
                        "begin:Retime Keyframes",
                        "undo.addListener",
                        "undo.add",
                        "loop.before",
                        "mutateRetime",
                        "loop.after",
                        "loop.close",
                        "updateProject",
                        "repaint:true",
                        "updateModified",
                        "end:false"),
                undosHost.events);
        assertEquals(List.of("before", "after", "close"), undosLoopEvents);
    }

    @Test
    void nonKeyframeWriteDoesNotInvokeLoopEditAssistHook() {
        final FakeHost host = new FakeHost();
        final List<String> loopEvents = new ArrayList<>();
        final EditorTimelineAccessCore core = core(host, recordingLoopHook(loopEvents, host.events));

        onEdt(() -> core.write(
                host.sceneDoc,
                host.target,
                "Set Loop Motion Edit Assist",
                () -> host.events.add("mutate"),
                () -> true));

        assertTrue(loopEvents.isEmpty(), "plain core.write must not invoke loop edit assist hook");
        assertFalse(host.events.contains("loop.before"));
        assertFalse(host.events.contains("loop.after"));
    }

    private static TimelineLoopEditAssistHook recordingLoopHook(
            final List<String> loopEvents, final List<String> hostEvents) {
        return new TimelineLoopEditAssistHook(
                java.util.Optional::empty,
                EditorTimelineAccessCoreTest.class.getClassLoader(),
                EditorTestFixtures.internal(FakeSceneSource.class),
                s -> true) {
            @Override
            Session begin(final Object sceneSource) {
                loopEvents.add("before");
                hostEvents.add("loop.before");
                return new Session() {
                    @Override
                    public void afterPrimaryMutation() {
                        loopEvents.add("after");
                        hostEvents.add("loop.after");
                    }

                    @Override
                    public void close() {
                        loopEvents.add("close");
                        hostEvents.add("loop.close");
                    }
                };
            }
        };
    }

    private static void onEdt(final Runnable action) {
        EditorHostThread.dispatch("timeline core test", () -> {
            action.run();
            return null;
        });
    }

    private static EditorTimelineAccessCore core(final FakeHost host) {
        return core(host, null);
    }

    private static EditorTimelineAccessCore core(
            final FakeHost host, final TimelineLoopEditAssistHook loopEditAssistHook) {
        FakeHost.current = host;
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.current-edit-mode",
                FakeSceneDocument.class,
                "editMode",
                "()" + EditorTestFixtures.type(FakeEditMode.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.complete-pack",
                FakeSceneDocument.class,
                "completePack",
                "()" + EditorTestFixtures.type(FakeCompletePack.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-document.update-modified",
                FakeSceneDocument.class,
                "updateModified",
                "()V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.edit-mode-base.begin",
                FakeEditMode.class,
                "begin",
                "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeGroupUndo.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)Z"));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.simple-undo.create",
                EditorTestFixtures.internal(FakeSimpleUndo.class),
                "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.lambda-undo.create",
                EditorTestFixtures.internal(FakeLambdaUndo.class),
                "(Ljava/lang/String;Ljava/lang/Object;"
                        + EditorTestFixtures.type(FakeAction.class)
                        + EditorTestFixtures.type(FakeAction.class)
                        + "Ljava/lang/Object;)V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.undo-action.class", EditorTestFixtures.internal(FakeAction.class)));
        selectors.add(StaticSelector.constructor(
                "cubism.editor-model.scene-handler.create",
                EditorTestFixtures.internal(FakeSceneHandler.class),
                "(" + EditorTestFixtures.type(FakeSceneSource.class) + ")V",
                StaticSelector.ACCESS_PUBLIC));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.scene-handler.basic-undo",
                FakeSceneHandler.class,
                "undoBasicData",
                "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeUndo.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.undo.add",
                FakeGroupUndo.class,
                "add",
                "(" + EditorTestFixtures.type(FakeUndo.class) + "Z)Z"));
        selectors.add(
                EditorTestFixtures.method("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.undo.add-listener",
                FakeUndo.class,
                "addListener",
                "(" + EditorTestFixtures.type(FakeUndoListener.class) + ")Z"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.complete-pack.update-project", FakeCompletePack.class, "updateProject", "()V"));
        selectors.add(EditorTestFixtures.method(
                "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaint", "(Z)V"));

        for (final String alias : EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES) {
            if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                selectors.add(StaticSelector.classSelector(alias, EditorTestFixtures.internal(Object.class)));
            }
        }

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID),
                selectors,
                EditorTimelineAccessCoreTest.class.getClassLoader());
        if (loopEditAssistHook == null) {
            return new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", new Object(), null);
        }
        return new EditorTimelineAccessCore(
                resolver, (id, m) -> {}, "model-1", new Object(), null, null, null, loopEditAssistHook);
    }

    static final class FakeHost {
        static FakeHost current;
        final List<String> events = new ArrayList<>();
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(events);
        final FakeSceneSource sceneSource = new FakeSceneSource(events);
        final Object target = new Object();
    }

    public interface FakeAction {
        Object invoke(Object target);
    }

    public interface FakeUndoListener {
        void onUndo();
    }

    public static class FakeUndo {
        public boolean addListener(final FakeUndoListener listener) {
            FakeHost.current.events.add("undo.addListener");
            return true;
        }

        public void undo() {}
    }

    public static final class FakeSimpleUndo extends FakeUndo {
        public FakeSimpleUndo(final String label, final Object target, final Object copier) {
            FakeHost.current.events.add("simpleUndo:" + label);
        }
    }

    public static final class FakeLambdaUndo extends FakeUndo {
        private final Object target;
        private final FakeAction undoAction;

        public FakeLambdaUndo(
                final String label,
                final Object target,
                final FakeAction undoAction,
                final FakeAction redoAction,
                final Object ignored) {
            this.target = target;
            this.undoAction = undoAction;
            redoAction.invoke(target);
        }

        @Override
        public void undo() {
            undoAction.invoke(target);
        }
    }

    public static final class FakeGroupUndo extends FakeUndo {
        private final List<FakeUndo> edits = new ArrayList<>();

        public boolean add(final FakeUndo undo, final boolean merge) {
            FakeHost.current.events.add("undo.add");
            return edits.add(undo);
        }

        @Override
        public void undo() {
            FakeHost.current.events.add("groupUndo.undo");
            for (int i = edits.size() - 1; i >= 0; i--) {
                edits.get(i).undo();
            }
        }
    }

    public static final class FakeEditMode {
        private final List<String> events;

        FakeEditMode(final List<String> events) {
            this.events = events;
        }

        public FakeGroupUndo begin(final String label) {
            events.add("begin:" + label);
            return new FakeGroupUndo();
        }

        public boolean end(final boolean aborted, final Object ignored) {
            events.add("end:" + aborted);
            return true;
        }
    }

    public static final class FakeCompletePack {
        private final List<String> events;

        FakeCompletePack(final List<String> events) {
            this.events = events;
        }

        public void updateProject() {
            events.add("updateProject");
        }

        public void repaint(final boolean flag) {
            events.add("repaint:" + flag);
        }
    }

    public static final class FakeSceneDocument {
        private final List<String> events;
        private final FakeEditMode editMode;
        private final FakeCompletePack completePack;

        FakeSceneDocument(final List<String> events) {
            this.events = events;
            this.editMode = new FakeEditMode(events);
            this.completePack = new FakeCompletePack(events);
        }

        public FakeEditMode editMode() {
            return editMode;
        }

        public FakeCompletePack completePack() {
            return completePack;
        }

        public void updateModified() {
            events.add("updateModified");
        }
    }

    public static final class FakeSceneSource {
        final List<String> events;
        private final FakeSceneHandler handler;

        FakeSceneSource(final List<String> events) {
            this.events = events;
            this.handler = new FakeSceneHandler(events);
        }

        public FakeSceneHandler handler() {
            return handler;
        }
    }

    public static final class FakeSceneHandler {
        private final List<String> events;

        public FakeSceneHandler(final FakeSceneSource source) {
            this.events = source.events;
        }

        FakeSceneHandler(final List<String> events) {
            this.events = events;
        }

        public FakeUndo undoBasicData(final String label) {
            events.add("sceneBasicDataUndo:" + label);
            return new FakeUndo();
        }
    }
}
