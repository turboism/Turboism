package dev.turboism.adapter.cubism.editor.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationTimelineEditSelectorContract;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ProjectedTrack#shiftBy}, {@link ProjectedTrack#shiftStartFrame}, and
 * {@link ProjectedTrack#setStartFrame} native whole-track shift dispatch across all 10 coupled
 * subsystems, single-GroupUndo atomicity, editability preconditions, and zero-delta idempotency.
 */
class ProjectedTrackShiftTest {

    @Test
    void shiftByUpdatesAllTenCoupledSubsystemsWithSingleGroupUndoAndFullUndoRedo() {
        final FakeHost host = new FakeHost();
        final FakeGroupTrack rootGroup = new FakeGroupTrack("group-1", 10, true);
        final FakeModelTrack modelChild = new FakeModelTrack("model-1", 20, true);
        final FakeSoundTrack soundChild = new FakeSoundTrack("sound-1", 30, true);
        final FakeSceneTrack sceneChild = new FakeSceneTrack("scene-1", 40, true);
        rootGroup.addChild(modelChild);
        rootGroup.addChild(soundChild);
        rootGroup.addChild(sceneChild);

        final ProjectedTrack projectedGroup = projectedTrack(host, rootGroup, AnimationTrackKind.GROUP);
        projectedGroup.shiftBy(15, true);

        // 1. Track start frames (group + recursive children)
        assertEquals(25, rootGroup.start);
        assertEquals(35, modelChild.start);
        assertEquals(45, soundChild.start);
        assertEquals(55, sceneChild.start);
        // 2. Audio startFrame
        assertEquals(45, soundChild.soundStartFrame);
        // 3. Nested scene startFrame
        assertEquals(55, sceneChild.sceneStartFrame);
        // 4. CMvAttrF keyframe + CBezierCtrlPt handles
        assertEquals(25, modelChild.attrFPos);
        assertEquals(23.5f, modelChild.prevCtrlPosF);
        assertEquals(27.5f, modelChild.nextCtrlPosF);
        // 5. TimeRemap Y-axis offset
        assertEquals(115.0, sceneChild.timeRemapValue);
        // 6. CMvAttrI
        assertEquals(27, modelChild.attrIPos);
        // 7. CMvAttrPt
        assertEquals(29, modelChild.attrPtPos);
        // 8. CMvParameter_Group.attrFrameStep
        assertEquals(31, modelChild.frameStepPos);
        // 9. FormAnimationSet
        assertEquals(List.of(20, 35), modelChild.formAnimationSet.keyFrames);
        // 10. moveAllUserData
        assertEquals(Map.of(20, "blink"), modelChild.userData);

        // Single ACEditMode / GroupUndo transaction + refresh pipeline
        assertEquals(1, host.editMode.beganCount);
        assertEquals(1, host.editMode.endedCount);
        assertEquals(1, host.editMode.committedGroups.size());
        // 4 tracks * (TrackHandler.a + TrackHandler.b) + 1 model FormAnimationSet.prepareUndoForAllFrames = 9 entries
        assertEquals(9, host.editMode.committedGroups.get(0).entries.size());
        assertTrue(host.events.contains("updateProject"));
        assertTrue(host.events.contains("repaint:true"));
        assertTrue(host.events.contains("updateModified"));

        // Single Undo restores all 10 subsystems
        host.editMode.committedGroups.get(0).undo();
        assertEquals(10, rootGroup.start);
        assertEquals(20, modelChild.start);
        assertEquals(30, soundChild.start);
        assertEquals(40, sceneChild.start);
        assertEquals(30, soundChild.soundStartFrame);
        assertEquals(40, sceneChild.sceneStartFrame);
        assertEquals(10, modelChild.attrFPos);
        assertEquals(8.5f, modelChild.prevCtrlPosF);
        assertEquals(12.5f, modelChild.nextCtrlPosF);
        assertEquals(100.0, sceneChild.timeRemapValue);
        assertEquals(12, modelChild.attrIPos);
        assertEquals(14, modelChild.attrPtPos);
        assertEquals(16, modelChild.frameStepPos);
        assertEquals(List.of(5, 20), modelChild.formAnimationSet.keyFrames);
        assertEquals(Map.of(5, "blink"), modelChild.userData);

        // Single Redo replays all 10 subsystems
        host.editMode.committedGroups.get(0).redo();
        assertEquals(25, rootGroup.start);
        assertEquals(35, modelChild.start);
        assertEquals(45, soundChild.soundStartFrame);
        assertEquals(55, sceneChild.sceneStartFrame);
        assertEquals(25, modelChild.attrFPos);
        assertEquals(115.0, sceneChild.timeRemapValue);
        assertEquals(List.of(20, 35), modelChild.formAnimationSet.keyFrames);
        assertEquals(Map.of(20, "blink"), modelChild.userData);
    }

    @Test
    void setStartFrameAndShiftStartFrameComputeDeltaAndDelegateToNativeShift() {
        final FakeHost host = new FakeHost();
        final FakeModelTrack model = new FakeModelTrack("model-1", 10, true);
        final ProjectedTrack projected = projectedTrack(host, model, AnimationTrackKind.LIVE2D_MODEL);

        projected.setStartFrame(25);
        assertEquals(25, model.start);
        assertEquals(25, model.attrFPos);
        assertEquals(Map.of(20, "blink"), model.userData);
        assertEquals(1, host.editMode.beganCount);

        projected.shiftStartFrame(15);
        assertEquals(15, model.start);
        assertEquals(15, model.attrFPos);
        assertEquals(Map.of(10, "blink"), model.userData);
        assertEquals(2, host.editMode.beganCount);
    }

    @Test
    void zeroDeltaIsIdempotentNoOpWithoutCreatingUndoTransaction() {
        final FakeHost host = new FakeHost();
        final FakeModelTrack model = new FakeModelTrack("model-1", 10, true);
        final ProjectedTrack projected = projectedTrack(host, model, AnimationTrackKind.LIVE2D_MODEL);

        projected.shiftBy(0);
        projected.shiftBy(0, false);
        projected.shiftStartFrame(10);
        projected.setStartFrame(10);

        assertEquals(0, host.editMode.beganCount);
        assertEquals(0, host.editMode.endedCount);
        assertTrue(host.events.isEmpty());
        assertEquals(10, model.start);
    }

    @Test
    void nonEditableTrackOrLockedParentGroupRejectsBeforeOpeningTransaction() {
        final FakeHost host = new FakeHost();
        final FakeModelTrack lockedSelf = new FakeModelTrack("locked-self", 10, false);
        final ProjectedTrack projectedLockedSelf = projectedTrack(host, lockedSelf, AnimationTrackKind.LIVE2D_MODEL);

        final IllegalStateException selfErr =
                assertThrows(IllegalStateException.class, () -> projectedLockedSelf.shiftBy(5));
        assertTrue(selfErr.getMessage().contains("locked-self"));
        assertEquals(0, host.editMode.beganCount);

        final FakeGroupTrack lockedParent = new FakeGroupTrack("locked-parent", 0, false);
        final FakeModelTrack editableChild = new FakeModelTrack("child-under-locked", 10, true);
        lockedParent.addChild(editableChild);
        final ProjectedTrack projectedChild = projectedTrack(host, editableChild, AnimationTrackKind.LIVE2D_MODEL);

        final IllegalStateException parentErr =
                assertThrows(IllegalStateException.class, () -> projectedChild.setStartFrame(20));
        assertTrue(parentErr.getMessage().contains("child-under-locked"));
        assertEquals(0, host.editMode.beganCount);
    }

    @Test
    void includeChildrenFalseShiftsOnlyGroupAndIncludeChildrenTrueSkipsLockedChildren() {
        final FakeHost host = new FakeHost();
        final FakeGroupTrack group = new FakeGroupTrack("group-1", 10, true);
        final FakeModelTrack editableChild = new FakeModelTrack("child-open", 20, true);
        final FakeModelTrack lockedChild = new FakeModelTrack("child-locked", 30, false);
        group.addChild(editableChild);
        group.addChild(lockedChild);

        final ProjectedTrack projectedGroup = projectedTrack(host, group, AnimationTrackKind.GROUP);

        // includeChildren = false: only group shifts
        projectedGroup.shiftBy(5, false);
        assertEquals(15, group.start);
        assertEquals(20, editableChild.start);
        assertEquals(30, lockedChild.start);

        // includeChildren = true: group and editable child shift; locked child stays at 30
        projectedGroup.shiftBy(10, true);
        assertEquals(25, group.start);
        assertEquals(30, editableChild.start);
        assertEquals(30, lockedChild.start);
    }

    private static ProjectedTrack projectedTrack(
            final FakeHost host, final FakeTrackSource trackSource, final AnimationTrackKind kind) {
        final EditorTimelineAccessCore core = core(host);
        return new ProjectedTrack(
                core,
                null,
                trackSource,
                host.sceneSource,
                host.fileContent,
                trackSource.guid,
                trackSource.guid,
                kind,
                trackSource.start,
                60,
                List.of(),
                true,
                trackSource.editable,
                false,
                false,
                false,
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of());
    }

    private static EditorTimelineAccessCore core(final FakeHost host) {
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.animation-file-content.class", internal(FakeFileContent.class)));
        selectors.add(method(
                "cubism.editor-model.animation-file-content.scene-docs",
                FakeFileContent.class,
                "getSceneDocs",
                "()Ljava/util/List;"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.scene-document.class", internal(FakeSceneDocument.class)));
        selectors.add(method(
                "cubism.editor-model.scene-document.scene-source",
                FakeSceneDocument.class,
                "getSceneSource",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-model.scene-document.current-edit-mode",
                FakeSceneDocument.class,
                "getCurrentEditMode",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-model.scene-document.complete-pack",
                FakeSceneDocument.class,
                "getCompletePack",
                "()Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-model.scene-document.update-modified",
                FakeSceneDocument.class,
                "updateModified",
                "()V"));
        selectors.add(method(
                "cubism.editor-model.edit-mode-base.begin",
                FakeEditMode.class,
                "beginEdit",
                "(Ljava/lang/String;)Ljava/lang/Object;"));
        selectors.add(method(
                "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "endEdit", "(ZLjava/lang/Object;)Z"));
        selectors.add(method("cubism.editor-model.undo.add", FakeGroupUndo.class, "addEdit", "(Ljava/lang/Object;Z)Z"));
        selectors.add(method(
                "cubism.editor-model.undo.add-listener",
                FakeUndo.class,
                "addListener",
                "(L" + internal(FakeUndoListener.class) + ";)Z"));
        selectors.add(method("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));
        selectors.add(StaticSelector.classSelector(
                "cubism.editor-model.undo-listener.class", internal(FakeUndoListener.class)));
        selectors.add(method(
                "cubism.editor-model.complete-pack.update-project", FakeCompletePack.class, "updateProject", "()V"));
        selectors.add(method(
                "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaintCanvas", "(Z)V"));
        selectors.add(method("cubism.editor-model.track-source.start", FakeTrackSource.class, "getStart", "()I"));
        selectors.add(method("cubism.editor-model.track-source.editable", FakeTrackSource.class, "getEditable", "()Z"));
        selectors.add(method(
                "cubism.editor-model.track-source.parent",
                FakeTrackSource.class,
                "getParent",
                "()L" + internal(FakeGroupTrack.class) + ";"));
        selectors.add(method(
                "cubism.editor-model.track-source.handler",
                FakeTrackSource.class,
                "getHandler",
                "()L" + internal(FakeTrackHandler.class) + ";"));
        selectors.add(method(
                "cubism.editor-model.track-handler.create-sequence-undo",
                FakeTrackHandler.class,
                "createSequenceUndo",
                "(Ljava/lang/String;)L" + internal(FakeUndo.class) + ";"));
        selectors.add(method(
                "cubism.editor-model.track-handler.create-basic-data-undo",
                FakeTrackHandler.class,
                "createBasicDataUndo",
                "(Ljava/lang/String;)L" + internal(FakeUndo.class) + ";"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.track-model.class", internal(FakeModelTrack.class)));
        selectors.add(method(
                "cubism.editor-model.track-model.form-animation-set",
                FakeModelTrack.class,
                "getFormAnimationSet",
                "()L" + internal(FakeFormAnimationSet.class) + ";"));
        selectors.add(method(
                "cubism.editor-model.form-animation-set.prepare-undo",
                FakeFormAnimationSet.class,
                "prepareUndoForAllFrames",
                "()L" + internal(FakeUndo.class) + ";"));
        selectors.add(
                StaticSelector.classSelector("cubism.editor-model.track-group.class", internal(FakeGroupTrack.class)));
        selectors.add(method(
                "cubism.editor-model.track-group.link-valid-children",
                FakeGroupTrack.class,
                "getLinkValidChildTracks",
                "()Ljava/util/List;"));
        selectors.add(new StaticSelector(
                "id.timeline-track-shift-utils.instance",
                "cubism.editor-model.timeline-track-shift-utils.instance",
                StaticSelector.Kind.FIELD,
                internal(FakeTrackShiftUtils.class),
                "INSTANCE",
                "L" + internal(FakeTrackShiftUtils.class) + ";",
                StaticSelector.ACCESS_STATIC,
                0));
        selectors.add(method(
                "cubism.editor-model.timeline-track-shift-utils.shift-track",
                FakeTrackShiftUtils.class,
                "shiftTrack",
                "(L" + internal(FakeTrackSource.class) + ";IZ)V"));

        for (final String alias : EditorAnimationTimelineEditSelectorContract.WRITE_REQUIRED_ALIASES) {
            if (selectors.stream().noneMatch(s -> s.alias().equals(alias))) {
                selectors.add(StaticSelector.classSelector(alias, internal(Object.class)));
            }
        }

        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorAnimationTimelineEditSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorAnimationTimelineEditSelectorContract.WRITE_CAPABILITY_ID),
                selectors,
                ProjectedTrackShiftTest.class.getClassLoader());
        return new EditorTimelineAccessCore(resolver, (id, m) -> {}, "model-1", new Object(), null);
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(alias, internal(owner), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    // ---- Fake Host ----

    public interface FakeUndoListener {
        void onEvent(Object event);
    }

    public static class FakeUndo {
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public boolean addListener(final FakeUndoListener listener) {
            listeners.add(listener);
            return true;
        }

        public void undo() {}

        public void redo() {}
    }

    public static final class FakeGroupUndo extends FakeUndo {
        final List<FakeUndo> entries = new ArrayList<>();

        public boolean addEdit(final Object edit, final boolean merge) {
            entries.add((FakeUndo) edit);
            return true;
        }

        @Override
        public void undo() {
            for (int i = entries.size() - 1; i >= 0; i--) {
                entries.get(i).undo();
            }
        }

        @Override
        public void redo() {
            for (final FakeUndo entry : entries) {
                entry.redo();
            }
        }
    }

    public static final class FakeEditMode {
        final List<String> events;
        final List<FakeGroupUndo> committedGroups = new ArrayList<>();
        int beganCount;
        int endedCount;
        FakeGroupUndo active;

        FakeEditMode(final List<String> events) {
            this.events = events;
        }

        public Object beginEdit(final String label) {
            beganCount++;
            events.add("begin:" + label);
            active = new FakeGroupUndo();
            return active;
        }

        public boolean endEdit(final boolean abort, final Object unused) {
            endedCount++;
            events.add("end:" + abort);
            if (!abort && active != null) {
                committedGroups.add(active);
            }
            active = null;
            return true;
        }
    }

    public static final class FakeCompletePack {
        final List<String> events;

        FakeCompletePack(final List<String> events) {
            this.events = events;
        }

        public void updateProject() {
            events.add("updateProject");
        }

        public void repaintCanvas(final boolean immediate) {
            events.add("repaint:" + immediate);
        }
    }

    public static final class FakeSceneDocument {
        final Object sceneSource;
        final FakeEditMode editMode;
        final FakeCompletePack completePack;
        final List<String> events;

        FakeSceneDocument(
                final Object sceneSource,
                final FakeEditMode editMode,
                final FakeCompletePack completePack,
                final List<String> events) {
            this.sceneSource = sceneSource;
            this.editMode = editMode;
            this.completePack = completePack;
            this.events = events;
        }

        public Object getSceneSource() {
            return sceneSource;
        }

        public Object getCurrentEditMode() {
            return editMode;
        }

        public Object getCompletePack() {
            return completePack;
        }

        public void updateModified() {
            events.add("updateModified");
        }
    }

    public static final class FakeFileContent {
        final List<FakeSceneDocument> sceneDocs;

        FakeFileContent(final FakeSceneDocument doc) {
            this.sceneDocs = List.of(doc);
        }

        public List<FakeSceneDocument> getSceneDocs() {
            return sceneDocs;
        }
    }

    public static final class FakeHost {
        final List<String> events = new ArrayList<>();
        final Object sceneSource = new Object();
        final FakeEditMode editMode = new FakeEditMode(events);
        final FakeCompletePack completePack = new FakeCompletePack(events);
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(sceneSource, editMode, completePack, events);
        final FakeFileContent fileContent = new FakeFileContent(sceneDoc);
    }

    public static final class FakeFormAnimationSet {
        List<Integer> keyFrames = new ArrayList<>(List.of(5, 20));

        public FakeUndo prepareUndoForAllFrames() {
            final List<Integer> before = new ArrayList<>(keyFrames);
            return new FakeUndo() {
                List<Integer> after;

                @Override
                public void undo() {
                    after = new ArrayList<>(keyFrames);
                    keyFrames = new ArrayList<>(before);
                }

                @Override
                public void redo() {
                    if (after != null) {
                        keyFrames = new ArrayList<>(after);
                    }
                }
            };
        }

        void shift(final int delta) {
            for (int i = 0; i < keyFrames.size(); i++) {
                keyFrames.set(i, keyFrames.get(i) + delta);
            }
        }
    }

    public static final class FakeTrackHandler {
        private final FakeTrackSource track;

        FakeTrackHandler(final FakeTrackSource track) {
            this.track = track;
        }

        public FakeUndo createSequenceUndo(final String label) {
            return track.snapshotSequenceUndo();
        }

        public FakeUndo createBasicDataUndo(final String label) {
            return track.snapshotBasicDataUndo();
        }
    }

    public abstract static class FakeTrackSource {
        final String guid;
        int start;
        boolean editable;
        FakeGroupTrack parent;
        Map<Integer, String> userData = new LinkedHashMap<>();

        FakeTrackSource(final String guid, final int start, final boolean editable) {
            this.guid = guid;
            this.start = start;
            this.editable = editable;
        }

        public int getStart() {
            return start;
        }

        public boolean getEditable() {
            return editable;
        }

        public FakeGroupTrack getParent() {
            return parent;
        }

        public FakeTrackHandler getHandler() {
            return new FakeTrackHandler(this);
        }

        boolean isEditableInHierarchy() {
            for (FakeTrackSource c = this; c != null; c = c.parent) {
                if (!c.editable) {
                    return false;
                }
            }
            return true;
        }

        void shiftSelf(final int delta) {
            this.start += delta;
            if (!userData.isEmpty()) {
                final Map<Integer, String> shifted = new LinkedHashMap<>();
                for (final Map.Entry<Integer, String> e : userData.entrySet()) {
                    shifted.put(e.getKey() + delta, e.getValue());
                }
                userData = shifted;
            }
        }

        FakeUndo snapshotBasicDataUndo() {
            final int beforeStart = this.start;
            final Map<Integer, String> beforeUserData = new LinkedHashMap<>(this.userData);
            return new FakeUndo() {
                int afterStart;
                Map<Integer, String> afterUserData;

                @Override
                public void undo() {
                    afterStart = start;
                    afterUserData = new LinkedHashMap<>(userData);
                    start = beforeStart;
                    userData = new LinkedHashMap<>(beforeUserData);
                }

                @Override
                public void redo() {
                    start = afterStart;
                    userData = new LinkedHashMap<>(afterUserData);
                }
            };
        }

        FakeUndo snapshotSequenceUndo() {
            return new FakeUndo();
        }
    }

    public static final class FakeGroupTrack extends FakeTrackSource {
        final List<FakeTrackSource> children = new ArrayList<>();

        FakeGroupTrack(final String guid, final int start, final boolean editable) {
            super(guid, start, editable);
        }

        void addChild(final FakeTrackSource child) {
            child.parent = this;
            children.add(child);
        }

        public List<FakeTrackSource> getLinkValidChildTracks() {
            return children;
        }
    }

    public static final class FakeModelTrack extends FakeTrackSource {
        int attrFPos = 10;
        float prevCtrlPosF = 8.5f;
        float nextCtrlPosF = 12.5f;
        int attrIPos = 12;
        int attrPtPos = 14;
        int frameStepPos = 16;
        final FakeFormAnimationSet formAnimationSet = new FakeFormAnimationSet();

        FakeModelTrack(final String guid, final int start, final boolean editable) {
            super(guid, start, editable);
            this.userData.put(5, "blink");
        }

        public FakeFormAnimationSet getFormAnimationSet() {
            return formAnimationSet;
        }

        @Override
        void shiftSelf(final int delta) {
            super.shiftSelf(delta);
            attrFPos += delta;
            prevCtrlPosF += delta;
            nextCtrlPosF += delta;
            attrIPos += delta;
            attrPtPos += delta;
            frameStepPos += delta;
            formAnimationSet.shift(delta);
        }

        @Override
        FakeUndo snapshotSequenceUndo() {
            final int bF = attrFPos;
            final float bPrev = prevCtrlPosF;
            final float bNext = nextCtrlPosF;
            final int bI = attrIPos;
            final int bPt = attrPtPos;
            final int bStep = frameStepPos;
            return new FakeUndo() {
                int aF, aI, aPt, aStep;
                float aPrev, aNext;

                @Override
                public void undo() {
                    aF = attrFPos;
                    aPrev = prevCtrlPosF;
                    aNext = nextCtrlPosF;
                    aI = attrIPos;
                    aPt = attrPtPos;
                    aStep = frameStepPos;
                    attrFPos = bF;
                    prevCtrlPosF = bPrev;
                    nextCtrlPosF = bNext;
                    attrIPos = bI;
                    attrPtPos = bPt;
                    frameStepPos = bStep;
                }

                @Override
                public void redo() {
                    attrFPos = aF;
                    prevCtrlPosF = aPrev;
                    nextCtrlPosF = aNext;
                    attrIPos = aI;
                    attrPtPos = aPt;
                    frameStepPos = aStep;
                }
            };
        }
    }

    public static final class FakeSoundTrack extends FakeTrackSource {
        int soundStartFrame;

        FakeSoundTrack(final String guid, final int start, final boolean editable) {
            super(guid, start, editable);
            this.soundStartFrame = start;
        }

        @Override
        void shiftSelf(final int delta) {
            super.shiftSelf(delta);
            soundStartFrame += delta;
        }

        @Override
        FakeUndo snapshotBasicDataUndo() {
            final FakeUndo base = super.snapshotBasicDataUndo();
            final int beforeSound = soundStartFrame;
            return new FakeUndo() {
                int afterSound;

                @Override
                public void undo() {
                    base.undo();
                    afterSound = soundStartFrame;
                    soundStartFrame = beforeSound;
                }

                @Override
                public void redo() {
                    base.redo();
                    soundStartFrame = afterSound;
                }
            };
        }
    }

    public static final class FakeSceneTrack extends FakeTrackSource {
        int sceneStartFrame;
        double timeRemapValue = 100.0;

        FakeSceneTrack(final String guid, final int start, final boolean editable) {
            super(guid, start, editable);
            this.sceneStartFrame = start;
        }

        @Override
        void shiftSelf(final int delta) {
            super.shiftSelf(delta);
            sceneStartFrame += delta;
            timeRemapValue += delta;
        }

        @Override
        FakeUndo snapshotBasicDataUndo() {
            final FakeUndo base = super.snapshotBasicDataUndo();
            final int beforeScene = sceneStartFrame;
            return new FakeUndo() {
                int afterScene;

                @Override
                public void undo() {
                    base.undo();
                    afterScene = sceneStartFrame;
                    sceneStartFrame = beforeScene;
                }

                @Override
                public void redo() {
                    base.redo();
                    sceneStartFrame = afterScene;
                }
            };
        }

        @Override
        FakeUndo snapshotSequenceUndo() {
            final double beforeRemap = timeRemapValue;
            return new FakeUndo() {
                double afterRemap;

                @Override
                public void undo() {
                    afterRemap = timeRemapValue;
                    timeRemapValue = beforeRemap;
                }

                @Override
                public void redo() {
                    timeRemapValue = afterRemap;
                }
            };
        }
    }

    public static final class FakeTrackShiftUtils {
        public static final FakeTrackShiftUtils INSTANCE = new FakeTrackShiftUtils();

        public void shiftTrack(final FakeTrackSource track, final int delta, final boolean includeChildren) {
            if (!track.isEditableInHierarchy()) {
                return;
            }
            track.shiftSelf(delta);
            if (includeChildren && track instanceof FakeGroupTrack group) {
                for (final FakeTrackSource child : group.children) {
                    shiftTrack(child, delta, true);
                }
            }
        }
    }
}
