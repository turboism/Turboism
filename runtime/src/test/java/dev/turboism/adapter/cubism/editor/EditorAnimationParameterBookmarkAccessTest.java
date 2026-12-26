package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorAnimationParameterBookmarkSelectorContract;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkLabelSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkPosition;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.BookmarkWindowPosition;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyBookmarkLabelsRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyBookmarkLabelsResult;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CopyConflictPolicy;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.CreateBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.DeleteBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.MissingParameterPolicy;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.ReorderBookmarkLabelRequest;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.SceneBookmarksSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.TrackBookmarksSnapshot;
import dev.turboism.sdk.cubism.bookmark.AnimationParameterBookmarkService.UpdateBookmarkLabelRequest;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class EditorAnimationParameterBookmarkAccessTest {

    @Test
    void readsScenesTracksAndExecutesCrudWithUndoRedoAndControllerRefresh() {
        final FakeHost host = new FakeHost();
        final EditorAnimationParameterBookmarkAccess access =
                new EditorAnimationParameterBookmarkAccess(host.buildResolver(true));

        // 1. Initial read
        final List<SceneBookmarksSnapshot> scenes = access.listScenes();
        assertEquals(1, scenes.size());
        assertEquals("scene-1", scenes.get(0).sceneGuid());
        assertEquals(2, scenes.get(0).tracks().size());
        assertEquals(List.of("track-model", "track-moc3"), scenes.get(0).sortedCarrierTrackGuids());

        // 2. Create label on model track
        final int updatesBefore = host.controller.updateCount.get();
        final BookmarkLabelSnapshot created = access.createLabel(new CreateBookmarkLabelRequest(
                "scene-1",
                "track-model",
                "Head",
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")),
                new BookmarkPosition(12.5f, 24.0f),
                new BookmarkPosition(100f, 200f),
                new BookmarkPosition(0.25f, 0.75f),
                new BookmarkWindowPosition(320, 480)));
        assertEquals("Head", created.title());
        assertEquals(0, created.index());
        assertEquals(List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamAngleY")), created.parameterIds());
        assertEquals(new BookmarkPosition(12.5f, 24.0f), created.trackPosition());
        assertEquals(new BookmarkWindowPosition(320, 480), created.lastWindowPosition());
        assertTrue(host.controller.updateCount.get() > updatesBefore, "Controller#update() must fire on commit");
        assertEquals(1, access.inspectScene("scene-1").allLabels().size());

        // Undo create -> label disappears and controller refreshes
        final int updatesBeforeUndo = host.controller.updateCount.get();
        host.undoLast();
        assertEquals(0, access.inspectTrack("scene-1", "track-model").labels().size());
        assertEquals(0, access.inspectScene("scene-1").allLabels().size());
        assertTrue(host.controller.updateCount.get() > updatesBeforeUndo, "Controller#update() must fire on Undo");

        // Redo create -> label returns
        host.redoLast();
        assertEquals(1, access.inspectTrack("scene-1", "track-model").labels().size());
        assertEquals(
                "Head",
                access.inspectTrack("scene-1", "track-model").labels().get(0).title());

        // 3. Update label
        final BookmarkLabelSnapshot updated = access.updateLabel(new UpdateBookmarkLabelRequest(
                "scene-1",
                "track-model",
                0,
                "HeadRenamed",
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamEyeLOpen")),
                null,
                null,
                null,
                null));
        assertEquals("HeadRenamed", updated.title());
        assertEquals(List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamEyeLOpen")), updated.parameterIds());
        assertEquals(new BookmarkPosition(12.5f, 24.0f), updated.trackPosition());
        host.undoLast();
        assertEquals(
                "Head",
                access.inspectTrack("scene-1", "track-model").labels().get(0).title());
        host.redoLast();
        assertEquals(
                "HeadRenamed",
                access.inspectTrack("scene-1", "track-model").labels().get(0).title());

        // 4. Delete label
        final SceneBookmarksSnapshot afterDelete =
                access.deleteLabel(new DeleteBookmarkLabelRequest("scene-1", "track-model", 0));
        assertEquals(0, afterDelete.allLabels().size());
        host.undoLast();
        assertEquals(1, access.inspectTrack("scene-1", "track-model").labels().size());
        host.redoLast();
        assertEquals(0, access.inspectTrack("scene-1", "track-model").labels().size());
    }

    @Test
    void supportsCarrierTrackAndLabelOrderingWithUndoRedo() {
        final FakeHost host = new FakeHost();
        final EditorAnimationParameterBookmarkAccess access =
                new EditorAnimationParameterBookmarkAccess(host.buildResolver(true));

        access.createLabel(new CreateBookmarkLabelRequest(
                "scene-1", "track-model", "First", List.of(new ParameterId("ParamAngleX")), null, null, null, null));
        access.createLabel(new CreateBookmarkLabelRequest(
                "scene-1", "track-model", "Second", List.of(new ParameterId("ParamAngleY")), null, null, null, null));

        // Reorder label: move Second (index 1) before First (index 0)
        final TrackBookmarksSnapshot reorderedLabels =
                access.reorderLabel(new ReorderBookmarkLabelRequest("scene-1", "track-model", 1, 0));
        assertEquals(
                List.of("Second", "First"),
                reorderedLabels.labels().stream()
                        .map(BookmarkLabelSnapshot::title)
                        .toList());
        host.undoLast();
        assertEquals(
                List.of("First", "Second"),
                access.inspectTrack("scene-1", "track-model").labels().stream()
                        .map(BookmarkLabelSnapshot::title)
                        .toList());

        // Reorder carrier track: move track-moc3 before track-model
        final SceneBookmarksSnapshot reorderedTracks =
                access.reorderCarrierTrack("scene-1", "track-moc3", "track-model");
        assertEquals(List.of("track-moc3", "track-model"), reorderedTracks.sortedCarrierTrackGuids());
        host.undoLast();
        assertEquals(
                List.of("track-model", "track-moc3"),
                access.inspectScene("scene-1").sortedCarrierTrackGuids());

        // Remove and re-add carrier track
        final SceneBookmarksSnapshot afterRemove = access.removeCarrierTrack("scene-1", "track-moc3");
        assertEquals(List.of("track-model"), afterRemove.sortedCarrierTrackGuids());
        final SceneBookmarksSnapshot afterAdd = access.addCarrierTrack("scene-1", "track-moc3", 0);
        assertEquals(List.of("track-moc3", "track-model"), afterAdd.sortedCarrierTrackGuids());
    }

    @Test
    void headlessCopyLabelsEnforcesConflictAndMissingParameterPoliciesWithUndoRedo() {
        final FakeHost host = new FakeHost();
        // track-model has ParamAngleX, ParamAngleY, ParamOnlyOnModel
        // track-moc3 has ParamAngleX, ParamAngleY (missing ParamOnlyOnModel)
        final EditorAnimationParameterBookmarkAccess access =
                new EditorAnimationParameterBookmarkAccess(host.buildResolver(true));

        access.createLabel(new CreateBookmarkLabelRequest(
                "scene-1",
                "track-model",
                "Head",
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamOnlyOnModel")),
                null,
                null,
                null,
                null));

        // 1. FAIL_ON_MISSING fails closed without mutating target
        assertThrows(
                IllegalArgumentException.class,
                () -> access.copyLabels(new CopyBookmarkLabelsRequest(
                        "scene-1",
                        "track-model",
                        List.of("track-moc3"),
                        List.of(),
                        List.of(),
                        CopyConflictPolicy.SKIP_DUPLICATE_PARAMS,
                        MissingParameterPolicy.FAIL_ON_MISSING)));
        assertEquals(0, access.inspectTrack("scene-1", "track-moc3").labels().size());

        // 2. FILTER_MISSING copies only ParamAngleX and reports ParamOnlyOnModel
        final CopyBookmarkLabelsResult filtered = access.copyLabels(new CopyBookmarkLabelsRequest(
                "scene-1",
                "track-model",
                List.of("track-moc3"),
                List.of(),
                List.of(),
                CopyConflictPolicy.SKIP_DUPLICATE_PARAMS,
                MissingParameterPolicy.FILTER_MISSING));
        assertEquals(1, filtered.targetResults().size());
        assertEquals(1, filtered.targetResults().get(0).copiedCount());
        assertEquals(0, filtered.targetResults().get(0).skippedCount());
        assertEquals(
                List.of(new ParameterId("ParamOnlyOnModel")),
                filtered.targetResults().get(0).missingParameterIds());
        assertEquals(
                List.of(new ParameterId("ParamAngleX")),
                access.inspectTrack("scene-1", "track-moc3").labels().get(0).parameterIds());

        // 3. SKIP_DUPLICATE_PARAMS skips identical param list on second copy
        final CopyBookmarkLabelsResult skipped = access.copyLabels(new CopyBookmarkLabelsRequest(
                "scene-1",
                "track-model",
                List.of("track-moc3"),
                List.of(),
                List.of(),
                CopyConflictPolicy.SKIP_DUPLICATE_PARAMS,
                MissingParameterPolicy.FILTER_MISSING));
        assertEquals(0, skipped.targetResults().get(0).copiedCount());
        assertEquals(1, skipped.targetResults().get(0).skippedCount());
        assertEquals(1, access.inspectTrack("scene-1", "track-moc3").labels().size());

        // 4. OVERWRITE_SAME_TITLE replaces existing label with same title
        final CopyBookmarkLabelsResult overwritten = access.copyLabels(new CopyBookmarkLabelsRequest(
                "scene-1",
                "track-model",
                List.of("track-moc3"),
                List.of(),
                List.of("Head"),
                CopyConflictPolicy.OVERWRITE_SAME_TITLE,
                MissingParameterPolicy.KEEP_ALL));
        assertEquals(1, overwritten.targetResults().get(0).overwrittenCount());
        assertEquals(
                List.of(new ParameterId("ParamAngleX"), new ParameterId("ParamOnlyOnModel")),
                access.inspectTrack("scene-1", "track-moc3").labels().get(0).parameterIds());

        // 5. APPEND_DUPLICATE appends a second label + Undo restores
        final CopyBookmarkLabelsResult appended = access.copyLabels(new CopyBookmarkLabelsRequest(
                "scene-1",
                "track-model",
                List.of("track-moc3"),
                List.of(0),
                List.of(),
                CopyConflictPolicy.APPEND_DUPLICATE,
                MissingParameterPolicy.FILTER_MISSING));
        assertEquals(1, appended.targetResults().get(0).copiedCount());
        assertEquals(2, access.inspectTrack("scene-1", "track-moc3").labels().size());
        host.undoLast();
        assertEquals(1, access.inspectTrack("scene-1", "track-moc3").labels().size());
        host.redoLast();
        assertEquals(2, access.inspectTrack("scene-1", "track-moc3").labels().size());
    }

    @Test
    void failsClosedOnNonModelTracksMissingVerificationAndMissingAnimationDocument() {
        final FakeHost host = new FakeHost();
        final EditorAnimationParameterBookmarkAccess access =
                new EditorAnimationParameterBookmarkAccess(host.buildResolver(true));

        // Non-model GROUP track must fail closed
        assertThrows(UnsupportedOperationException.class, () -> access.inspectTrack("scene-1", "track-group"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> access.createLabel(new CreateBookmarkLabelRequest(
                        "scene-1", "track-group", "Bad", List.of(), null, null, null, null)));

        // Missing verification evidence must fail closed
        final EditorAnimationParameterBookmarkAccess unauthorized =
                new EditorAnimationParameterBookmarkAccess(host.buildResolver(false));
        assertThrows(UnsupportedOperationException.class, unauthorized::listScenes);
        assertThrows(
                UnsupportedOperationException.class,
                () -> unauthorized.createLabel(new CreateBookmarkLabelRequest(
                        "scene-1", "track-model", "Bad", List.of(), null, null, null, null)));

        // No active animation document must fail closed
        host.appCtrl.activeFile = null;
        assertThrows(IllegalStateException.class, access::listScenes);
    }

    // ------------------------------------------------------------------
    // Fake Cubism host classes with real deepCopy / reinit Undo semantics
    // ------------------------------------------------------------------

    static final class FakeHost {
        final FakeController controller = new FakeController();
        final FakeSceneViewContext viewContext = new FakeSceneViewContext(controller);
        final FakeCompletePack completePack = new FakeCompletePack();
        final FakeEditMode editMode = new FakeEditMode();
        final FakeModelTrack modelTrack = new FakeModelTrack(
                "track-model", "Hero Model", Set.of("ParamAngleX", "ParamAngleY", "ParamEyeLOpen", "ParamOnlyOnModel"));
        final FakeMoc3Track moc3Track =
                new FakeMoc3Track("track-moc3", "Hero MOC3", Set.of("ParamAngleX", "ParamAngleY"));
        final FakeGroupTrack groupTrack = new FakeGroupTrack("track-group", "Folder", List.of(modelTrack, moc3Track));
        final FakeScene scene = new FakeScene("scene-1", "Scene 1", groupTrack);
        final FakeSceneDocument sceneDoc = new FakeSceneDocument(scene, editMode, completePack, List.of(viewContext));
        final FakeAnimation animation = new FakeAnimation(List.of(scene));
        final FakeAnimationFileContent fileContent = new FakeAnimationFileContent(animation, sceneDoc);
        final FakeAppCtrl appCtrl = new FakeAppCtrl(fileContent);
        final List<FakeGroupUndo> undoStack = new ArrayList<>();

        FakeHost() {
            scene.carrierTrackSet.addTrack(modelTrack);
            scene.carrierTrackSet.addTrack(moc3Track);
        }

        void undoLast() {
            assertFalse(undoStack.isEmpty(), "Expected at least one Undo entry");
            undoStack.get(undoStack.size() - 1).undo();
        }

        void redoLast() {
            assertFalse(undoStack.isEmpty(), "Expected at least one Undo entry");
            undoStack.get(undoStack.size() - 1).redo();
        }

        VerifiedMemberResolver buildResolver(final boolean authorized) {
            FakeAppCtrl.INSTANCE = appCtrl;
            FakeEditMode.undoSink = undoStack;
            final List<StaticSelector> s = new ArrayList<>();

            // Active animation doc & scenes
            s.add(StaticSelector.staticMethod(
                    "cubism.editor-model.app-controller.instance",
                    EditorTestFixtures.internal(FakeAppCtrl.class),
                    "getInstance",
                    "()" + EditorTestFixtures.type(FakeAppCtrl.class),
                    StaticSelector.ACCESS_PUBLIC));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.app-controller.current-document",
                    FakeAppCtrl.class,
                    "getActiveFile",
                    "()" + EditorTestFixtures.type(FakeAnimationFileContent.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.app-controller.current-project",
                    FakeAppCtrl.class,
                    "getCurrentProject",
                    "()Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.project.class", EditorTestFixtures.internal(Object.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.animation-file-content.class",
                    EditorTestFixtures.internal(FakeAnimationFileContent.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.animation",
                    FakeAnimationFileContent.class,
                    "getAnimation",
                    "()" + EditorTestFixtures.type(FakeAnimation.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.current-scene-doc",
                    FakeAnimationFileContent.class,
                    "getCurrentSceneDocument",
                    "()" + EditorTestFixtures.type(FakeSceneDocument.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation-file-content.scene-docs",
                    FakeAnimationFileContent.class,
                    "getSceneDocuments",
                    "()Ljava/util/List;"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.animation.class", EditorTestFixtures.internal(FakeAnimation.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.scenes", FakeAnimation.class, "getSceneList", "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.animation.current-scene",
                    FakeAnimation.class,
                    "getCurrentScene",
                    "()" + EditorTestFixtures.type(FakeScene.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-document.class", EditorTestFixtures.internal(FakeSceneDocument.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.scene-source",
                    FakeSceneDocument.class,
                    "getSceneSource",
                    "()" + EditorTestFixtures.type(FakeScene.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.current-edit-mode",
                    FakeSceneDocument.class,
                    "getEditMode",
                    "()" + EditorTestFixtures.type(FakeEditMode.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.complete-pack",
                    FakeSceneDocument.class,
                    "getCompletePack",
                    "()" + EditorTestFixtures.type(FakeCompletePack.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.update-modified",
                    FakeSceneDocument.class,
                    "updateModified",
                    "()V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-document.view-contexts",
                    FakeSceneDocument.class,
                    "getViewContexts",
                    "()Ljava/util/List;"));

            // Scene & tracks
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.guid", FakeScene.class, "getGuid", "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.scene-name", FakeScene.class, "getName", "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.root-track",
                    FakeScene.class,
                    "getRootTrack",
                    "()" + EditorTestFixtures.type(FakeTrack.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-source.bookmark-carrier-track-set",
                    FakeScene.class,
                    "getCarrierTrackSet",
                    "()" + EditorTestFixtures.type(FakeCarrierTrackSet.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.guid.value", String.class, "toString", "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.guid", FakeTrack.class, "getGuid", "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-source.name", FakeTrack.class, "getName", "()Ljava/lang/String;"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-group.class", EditorTestFixtures.internal(FakeGroupTrack.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-group.children",
                    FakeGroupTrack.class,
                    "getChildren",
                    "()Ljava/util/List;"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-model.class", EditorTestFixtures.internal(FakeModelTrack.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.bookmark-label-set",
                    FakeModelTrack.class,
                    "getLabelSet",
                    "()" + EditorTestFixtures.type(FakeLabelSet.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-model.model-source",
                    FakeModelTrack.class,
                    "getModelSource",
                    "()" + EditorTestFixtures.type(FakeModelSource.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.track-moc3.class", EditorTestFixtures.internal(FakeMoc3Track.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-moc3.bookmark-label-set",
                    FakeMoc3Track.class,
                    "getLabelSet",
                    "()" + EditorTestFixtures.type(FakeLabelSet.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.track-moc3.model-source",
                    FakeMoc3Track.class,
                    "getModelSource",
                    "()" + EditorTestFixtures.type(FakeModelSource.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.parameter-source-set",
                    FakeModelSource.class,
                    "getParameterSourceSet",
                    "()" + EditorTestFixtures.type(FakeParameterSourceSet.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.parameter-source-set.class",
                    EditorTestFixtures.internal(FakeParameterSourceSet.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.parameter-source-set.get-by-id",
                    FakeParameterSourceSet.class,
                    "getById",
                    "(" + EditorTestFixtures.type(FakeParameterId.class) + ")Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.parameter-id.class", EditorTestFixtures.internal(FakeParameterId.class)));
            s.add(StaticSelector.constructor(
                    "cubism.editor-model.parameter-id.create",
                    EditorTestFixtures.internal(FakeParameterId.class),
                    "(Ljava/lang/String;)V",
                    StaticSelector.ACCESS_PUBLIC));

            // Bookmark holder & carrier track set & label set & key object
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.bookmark-holder.class",
                    EditorTestFixtures.internal(FakeBookmarkHolder.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-holder.track-guid",
                    FakeBookmarkHolder.class,
                    "getTrackGuid",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-holder.label-set",
                    FakeBookmarkHolder.class,
                    "getLabelSet",
                    "()" + EditorTestFixtures.type(FakeLabelSet.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.bookmark-carrier-track-set.class",
                    EditorTestFixtures.internal(FakeCarrierTrackSet.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.sorted-track",
                    FakeCarrierTrackSet.class,
                    "getSortedTrack",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.key-object-list",
                    FakeCarrierTrackSet.class,
                    "getKeyObjectList",
                    "(Ljava/lang/String;)Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.all-key-object-list",
                    FakeCarrierTrackSet.class,
                    "getAllKeyObjectList",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.contains",
                    FakeCarrierTrackSet.class,
                    "contains",
                    "(" + EditorTestFixtures.type(FakeKeyObject.class) + ")Z"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.add-track",
                    FakeCarrierTrackSet.class,
                    "addTrack",
                    "(Ljava/lang/String;I)V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.remove-track",
                    FakeCarrierTrackSet.class,
                    "removeTrack",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.track-change-order",
                    FakeCarrierTrackSet.class,
                    "trackChangeOrder",
                    "(Ljava/lang/String;Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.add-key-object",
                    FakeCarrierTrackSet.class,
                    "addKeyObject",
                    "(" + EditorTestFixtures.type(FakeKeyObject.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.remove-key-object",
                    FakeCarrierTrackSet.class,
                    "removeKeyObject",
                    "(" + EditorTestFixtures.type(FakeKeyObject.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-carrier-track-set.key-object-change-order",
                    FakeCarrierTrackSet.class,
                    "keyObjectChangeOrder",
                    "(" + EditorTestFixtures.type(FakeKeyObject.class)
                            + EditorTestFixtures.type(FakeKeyObject.class)
                            + ")V"));

            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.bookmark-label-set.class", EditorTestFixtures.internal(FakeLabelSet.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-label-set.labels",
                    FakeLabelSet.class,
                    "getLabels",
                    "()Ljava/util/List;"));

            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.bookmark-key-object.class", EditorTestFixtures.internal(FakeKeyObject.class)));
            s.add(StaticSelector.constructor(
                    "cubism.editor-model.bookmark-key-object.create",
                    EditorTestFixtures.internal(FakeKeyObject.class),
                    "()V",
                    StaticSelector.ACCESS_PUBLIC));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.title",
                    FakeKeyObject.class,
                    "getTitle",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.set-title",
                    FakeKeyObject.class,
                    "setTitle",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.param-id-list",
                    FakeKeyObject.class,
                    "getParamIdList",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.owner-track-guid",
                    FakeKeyObject.class,
                    "getOwnerTrackGuid",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.set-owner-track-guid",
                    FakeKeyObject.class,
                    "setOwnerTrackGuid",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.track-position",
                    FakeKeyObject.class,
                    "getTrackPosition",
                    "()" + EditorTestFixtures.type(FakeVector.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.set-track-position",
                    FakeKeyObject.class,
                    "setTrackPosition",
                    "(" + EditorTestFixtures.type(FakeVector.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.canvas-position",
                    FakeKeyObject.class,
                    "getCanvasPosition",
                    "()" + EditorTestFixtures.type(FakeVector.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.set-canvas-position",
                    FakeKeyObject.class,
                    "setCanvasPosition",
                    "(" + EditorTestFixtures.type(FakeVector.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.view-position",
                    FakeKeyObject.class,
                    "getViewPosition",
                    "()" + EditorTestFixtures.type(FakeVector.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.set-view-position",
                    FakeKeyObject.class,
                    "setViewPosition",
                    "(" + EditorTestFixtures.type(FakeVector.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.last-window-pos",
                    FakeKeyObject.class,
                    "getLastWindowPos",
                    "()" + EditorTestFixtures.type(FakePoint.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.set-last-window-pos",
                    FakeKeyObject.class,
                    "setLastWindowPos",
                    "(" + EditorTestFixtures.type(FakePoint.class) + ")V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.deep-copy",
                    FakeKeyObject.class,
                    "deepCopy",
                    "(" + EditorTestFixtures.type(FakeCopyContext.class) + ")"
                            + EditorTestFixtures.type(FakeKeyObject.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-key-object.is-same-param-list",
                    FakeKeyObject.class,
                    "isSameParamList",
                    "(" + EditorTestFixtures.type(FakeKeyObject.class) + ")Z"));

            // Vector, Point, CopyContext
            s.add(StaticSelector.constructor(
                    "cubism.editor-model.vector.create",
                    EditorTestFixtures.internal(FakeVector.class),
                    "(FF)V",
                    StaticSelector.ACCESS_PUBLIC));
            s.add(EditorTestFixtures.method("cubism.editor-model.vector.x", FakeVector.class, "getX", "()F"));
            s.add(EditorTestFixtures.method("cubism.editor-model.vector.y", FakeVector.class, "getY", "()F"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.cpoint.class", EditorTestFixtures.internal(FakePoint.class)));
            s.add(StaticSelector.constructor(
                    "cubism.editor-model.cpoint.create",
                    EditorTestFixtures.internal(FakePoint.class),
                    "(II)V",
                    StaticSelector.ACCESS_PUBLIC));
            s.add(EditorTestFixtures.method("cubism.editor-model.cpoint.x", FakePoint.class, "getX", "()I"));
            s.add(EditorTestFixtures.method("cubism.editor-model.cpoint.y", FakePoint.class, "getY", "()I"));
            s.add(StaticSelector.constructor(
                    "cubism.editor-model.copy-context.create",
                    EditorTestFixtures.internal(FakeCopyContext.class),
                    "()V",
                    StaticSelector.ACCESS_PUBLIC));

            // View refresh + Undo
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.scene-view-context.class",
                    EditorTestFixtures.internal(FakeSceneViewContext.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.scene-view-context.bookmark-controller",
                    FakeSceneViewContext.class,
                    "getController",
                    "()" + EditorTestFixtures.type(FakeController.class)));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.bookmark-controller.class",
                    EditorTestFixtures.internal(FakeController.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.bookmark-controller.update", FakeController.class, "update", "()V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.update-project",
                    FakeCompletePack.class,
                    "updateProject",
                    "()V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.complete-pack.repaint-canvas", FakeCompletePack.class, "repaint", "(Z)V"));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.begin",
                    FakeEditMode.class,
                    "begin",
                    "(Ljava/lang/String;)" + EditorTestFixtures.type(FakeGroupUndo.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.edit-mode-base.end", FakeEditMode.class, "end", "(ZLjava/lang/Object;)V"));
            s.add(StaticSelector.classSelector(
                    "cubism.editor-model.undo-listener.class", EditorTestFixtures.internal(FakeUndoListener.class)));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add-listener",
                    FakeGroupUndo.class,
                    "addListener",
                    "(" + EditorTestFixtures.type(FakeUndoListener.class) + ")Z"));
            s.add(StaticSelector.constructor(
                    "cubism.editor-model.simple-undo.create",
                    EditorTestFixtures.internal(FakeSimpleUndo.class),
                    "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)V",
                    StaticSelector.ACCESS_PUBLIC));
            s.add(EditorTestFixtures.method(
                    "cubism.editor-model.undo.add",
                    FakeGroupUndo.class,
                    "add",
                    "(" + EditorTestFixtures.type(FakeSimpleUndo.class) + "Z)Z"));
            s.add(EditorTestFixtures.method("cubism.editor-model.undo.group-undo", FakeGroupUndo.class, "undo", "()V"));

            for (final String alias : EditorAnimationParameterBookmarkSelectorContract.WRITE_REQUIRED_ALIASES) {
                if (s.stream().noneMatch(sel -> sel.alias().equals(alias))) {
                    s.add(StaticSelector.classSelector(alias, EditorTestFixtures.internal(Object.class)));
                }
            }

            final Set<String> caps = authorized
                    ? Set.of(
                            EditorAnimationParameterBookmarkSelectorContract.READ_CAPABILITY_ID,
                            EditorAnimationParameterBookmarkSelectorContract.WRITE_CAPABILITY_ID)
                    : Set.of("cubism.editor-model.unrelated");
            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorAnimationParameterBookmarkSelectorContract.ADAPTER_SLICE_ID,
                    caps,
                    s,
                    EditorAnimationParameterBookmarkAccessTest.class.getClassLoader());
        }
    }

    public interface FakeUndoListener {
        void onUndo(Object event);
    }

    public interface FakeCopyable {
        Object snapshot();

        void restore(Object snap);
    }

    public interface FakeBookmarkHolder {
        String getTrackGuid();

        FakeLabelSet getLabelSet();
    }

    public static final class FakeCopyContext {}

    public static final class FakeVector {
        final float x;
        final float y;

        public FakeVector(final float x, final float y) {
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

    public static final class FakePoint {
        final int x;
        final int y;

        public FakePoint(final int x, final int y) {
            this.x = x;
            this.y = y;
        }

        public int getX() {
            return x;
        }

        public int getY() {
            return y;
        }
    }

    public static final class FakeParameterId {
        final String id;

        public FakeParameterId(final String id) {
            this.id = id;
        }

        @Override
        public String toString() {
            return id;
        }

        @Override
        public boolean equals(final Object o) {
            return o instanceof FakeParameterId other && id.equals(other.id);
        }

        @Override
        public int hashCode() {
            return id.hashCode();
        }
    }

    public static final class FakeParameterSourceSet {
        final Set<String> paramIds;

        FakeParameterSourceSet(final Set<String> paramIds) {
            this.paramIds = paramIds;
        }

        public Object getById(final FakeParameterId id) {
            return paramIds.contains(id.id) ? id : null;
        }
    }

    public static final class FakeModelSource {
        final FakeParameterSourceSet paramSourceSet;

        FakeModelSource(final Set<String> paramIds) {
            this.paramSourceSet = new FakeParameterSourceSet(paramIds);
        }

        public FakeParameterSourceSet getParameterSourceSet() {
            return paramSourceSet;
        }
    }

    public static final class FakeKeyObject {
        String title = "";
        String ownerTrackGuid = "";
        final List<FakeParameterId> paramIdList = new ArrayList<>();
        FakeVector trackPosition;
        FakeVector canvasPosition;
        FakeVector viewPosition;
        FakePoint lastWindowPos;

        public FakeKeyObject() {}

        public String getTitle() {
            return title;
        }

        public void setTitle(final String title) {
            this.title = title;
        }

        public List<FakeParameterId> getParamIdList() {
            return paramIdList;
        }

        public String getOwnerTrackGuid() {
            return ownerTrackGuid;
        }

        public void setOwnerTrackGuid(final String guid) {
            this.ownerTrackGuid = guid;
        }

        public FakeVector getTrackPosition() {
            return trackPosition;
        }

        public void setTrackPosition(final FakeVector v) {
            this.trackPosition = v;
        }

        public FakeVector getCanvasPosition() {
            return canvasPosition;
        }

        public void setCanvasPosition(final FakeVector v) {
            this.canvasPosition = v;
        }

        public FakeVector getViewPosition() {
            return viewPosition;
        }

        public void setViewPosition(final FakeVector v) {
            this.viewPosition = v;
        }

        public FakePoint getLastWindowPos() {
            return lastWindowPos;
        }

        public void setLastWindowPos(final FakePoint p) {
            this.lastWindowPos = p;
        }

        public FakeKeyObject deepCopy(final FakeCopyContext ctx) {
            assertNotNull(ctx, "CopyContext must be non-null (Kotlin Intrinsics.checkNotNullParameter)");
            final FakeKeyObject copy = new FakeKeyObject();
            copy.title = title;
            copy.ownerTrackGuid = ownerTrackGuid;
            copy.paramIdList.addAll(paramIdList);
            copy.trackPosition = trackPosition;
            copy.canvasPosition = canvasPosition;
            copy.viewPosition = viewPosition;
            copy.lastWindowPos = lastWindowPos;
            return copy;
        }

        public boolean isSameParamList(final FakeKeyObject other) {
            if (other == null) {
                return false;
            }
            return new LinkedHashSet<>(paramIdList).equals(new LinkedHashSet<>(other.paramIdList));
        }
    }

    public static final class FakeLabelSet implements FakeCopyable {
        final List<FakeKeyObject> labels = new ArrayList<>();

        public List<FakeKeyObject> getLabels() {
            return labels;
        }

        @Override
        public Object snapshot() {
            final FakeCopyContext ctx = new FakeCopyContext();
            final List<FakeKeyObject> copy = new ArrayList<>(labels.size());
            for (final FakeKeyObject l : labels) {
                copy.add(l.deepCopy(ctx));
            }
            return copy;
        }

        @Override
        @SuppressWarnings("unchecked")
        public void restore(final Object snap) {
            labels.clear();
            final FakeCopyContext ctx = new FakeCopyContext();
            for (final FakeKeyObject l : (List<FakeKeyObject>) snap) {
                labels.add(l.deepCopy(ctx));
            }
        }
    }

    public static final class FakeCarrierTrackSet implements FakeCopyable {
        final List<String> sortedTracks = new ArrayList<>();
        final Map<String, FakeBookmarkHolder> holders = new LinkedHashMap<>();

        public List<String> getSortedTrack() {
            return sortedTracks;
        }

        public List<FakeKeyObject> getKeyObjectList(final String guid) {
            final FakeBookmarkHolder holder = holders.get(guid);
            return holder == null ? List.of() : holder.getLabelSet().labels;
        }

        public List<FakeKeyObject> getAllKeyObjectList() {
            final List<FakeKeyObject> all = new ArrayList<>();
            for (final String guid : sortedTracks) {
                all.addAll(getKeyObjectList(guid));
            }
            return all;
        }

        public boolean contains(final FakeKeyObject keyObj) {
            if (keyObj == null || keyObj.ownerTrackGuid == null) {
                return false;
            }
            final FakeBookmarkHolder h = holders.get(keyObj.ownerTrackGuid);
            return h != null && h.getLabelSet().labels.contains(keyObj);
        }

        void addTrack(final FakeBookmarkHolder holder) {
            holders.put(holder.getTrackGuid(), holder);
            addTrack(holder.getTrackGuid(), -1);
        }

        public void addTrack(final String guid, final int index) {
            if (!sortedTracks.contains(guid)) {
                if (index < 0 || index >= sortedTracks.size()) {
                    sortedTracks.add(guid);
                } else {
                    sortedTracks.add(index, guid);
                }
            }
        }

        public void removeTrack(final String guid) {
            sortedTracks.remove(guid);
            final FakeBookmarkHolder h = holders.get(guid);
            if (h != null) {
                h.getLabelSet().labels.clear();
            }
        }

        public void trackChangeOrder(final String guid, final String beforeGuid) {
            if (!sortedTracks.remove(guid)) {
                return;
            }
            if (beforeGuid == null) {
                sortedTracks.add(guid);
            } else {
                final int idx = sortedTracks.indexOf(beforeGuid);
                if (idx < 0) sortedTracks.add(guid);
                else sortedTracks.add(idx, guid);
            }
        }

        public void addKeyObject(final FakeKeyObject keyObj) {
            final FakeBookmarkHolder h = holders.get(keyObj.ownerTrackGuid);
            if (h != null) {
                h.getLabelSet().labels.add(keyObj);
                if (!sortedTracks.contains(keyObj.ownerTrackGuid)) {
                    sortedTracks.add(keyObj.ownerTrackGuid);
                }
            }
        }

        public void removeKeyObject(final FakeKeyObject keyObj) {
            final FakeBookmarkHolder h = holders.get(keyObj.ownerTrackGuid);
            if (h != null) {
                h.getLabelSet().labels.remove(keyObj);
            }
        }

        public void keyObjectChangeOrder(final FakeKeyObject target, final FakeKeyObject before) {
            final FakeBookmarkHolder h = holders.get(target.ownerTrackGuid);
            if (h == null) return;
            final List<FakeKeyObject> list = h.getLabelSet().labels;
            if (!list.remove(target)) return;
            if (before == null) {
                list.add(target);
            } else {
                final int idx = list.indexOf(before);
                if (idx < 0) list.add(target);
                else list.add(idx, target);
            }
        }

        @Override
        public Object snapshot() {
            return new ArrayList<>(sortedTracks);
        }

        @Override
        @SuppressWarnings("unchecked")
        public void restore(final Object snap) {
            sortedTracks.clear();
            sortedTracks.addAll((List<String>) snap);
        }
    }

    public abstract static class FakeTrack {
        final String guid;
        final String name;

        FakeTrack(final String guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public String getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }
    }

    public static final class FakeGroupTrack extends FakeTrack {
        final List<FakeTrack> children;

        FakeGroupTrack(final String guid, final String name, final List<FakeTrack> children) {
            super(guid, name);
            this.children = children;
        }

        public List<FakeTrack> getChildren() {
            return children;
        }
    }

    public static final class FakeModelTrack extends FakeTrack implements FakeBookmarkHolder {
        final FakeLabelSet labelSet = new FakeLabelSet();
        final FakeModelSource modelSource;

        FakeModelTrack(final String guid, final String name, final Set<String> paramIds) {
            super(guid, name);
            this.modelSource = new FakeModelSource(paramIds);
        }

        @Override
        public String getTrackGuid() {
            return guid;
        }

        @Override
        public FakeLabelSet getLabelSet() {
            return labelSet;
        }

        public FakeModelSource getModelSource() {
            return modelSource;
        }
    }

    public static final class FakeMoc3Track extends FakeTrack implements FakeBookmarkHolder {
        final FakeLabelSet labelSet = new FakeLabelSet();
        final FakeModelSource modelSource;

        FakeMoc3Track(final String guid, final String name, final Set<String> paramIds) {
            super(guid, name);
            this.modelSource = new FakeModelSource(paramIds);
        }

        @Override
        public String getTrackGuid() {
            return guid;
        }

        @Override
        public FakeLabelSet getLabelSet() {
            return labelSet;
        }

        public FakeModelSource getModelSource() {
            return modelSource;
        }
    }

    public static final class FakeScene {
        final String guid;
        final String name;
        final FakeTrack rootTrack;
        final FakeCarrierTrackSet carrierTrackSet = new FakeCarrierTrackSet();

        FakeScene(final String guid, final String name, final FakeTrack rootTrack) {
            this.guid = guid;
            this.name = name;
            this.rootTrack = rootTrack;
        }

        public String getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public FakeTrack getRootTrack() {
            return rootTrack;
        }

        public FakeCarrierTrackSet getCarrierTrackSet() {
            return carrierTrackSet;
        }
    }

    public static final class FakeController {
        final AtomicInteger updateCount = new AtomicInteger();

        public void update() {
            updateCount.incrementAndGet();
        }
    }

    public static final class FakeSceneViewContext {
        final FakeController controller;

        FakeSceneViewContext(final FakeController controller) {
            this.controller = controller;
        }

        public FakeController getController() {
            return controller;
        }
    }

    public static final class FakeCompletePack {
        public void updateProject() {}

        public void repaint(final boolean now) {}
    }

    public static final class FakeSimpleUndo {
        final FakeCopyable target;
        final Object before;
        Object after;

        public FakeSimpleUndo(final String label, final Object target, final Object unused) {
            this.target = (FakeCopyable) target;
            this.before = this.target.snapshot();
        }

        void captureAfter() {
            this.after = target.snapshot();
        }

        void undo() {
            target.restore(before);
        }

        void redo() {
            if (after != null) {
                target.restore(after);
            }
        }
    }

    public static final class FakeGroupUndo {
        final List<FakeSimpleUndo> entries = new ArrayList<>();
        final List<FakeUndoListener> listeners = new ArrayList<>();

        public boolean addListener(final FakeUndoListener listener) {
            listeners.add(listener);
            return true;
        }

        public boolean add(final FakeSimpleUndo entry, final boolean flag) {
            entries.add(entry);
            return true;
        }

        void sealAfter() {
            for (final FakeSimpleUndo e : entries) {
                e.captureAfter();
            }
        }

        public void undo() {
            for (int i = entries.size() - 1; i >= 0; i--) {
                entries.get(i).undo();
            }
            for (final FakeUndoListener l : listeners) {
                l.onUndo(this);
            }
        }

        public void redo() {
            for (final FakeSimpleUndo e : entries) {
                e.redo();
            }
            for (final FakeUndoListener l : listeners) {
                l.onUndo(this);
            }
        }
    }

    public static final class FakeEditMode {
        static List<FakeGroupUndo> undoSink;
        private FakeGroupUndo active;

        public FakeGroupUndo begin(final String label) {
            active = new FakeGroupUndo();
            return active;
        }

        public void end(final boolean cancel, final Object unused) {
            if (!cancel && active != null) {
                active.sealAfter();
                if (undoSink != null) {
                    undoSink.add(active);
                }
            }
            active = null;
        }
    }

    public static final class FakeSceneDocument {
        final FakeScene scene;
        final FakeEditMode editMode;
        final FakeCompletePack completePack;
        final List<FakeSceneViewContext> viewContexts;

        FakeSceneDocument(
                final FakeScene scene,
                final FakeEditMode editMode,
                final FakeCompletePack completePack,
                final List<FakeSceneViewContext> viewContexts) {
            this.scene = scene;
            this.editMode = editMode;
            this.completePack = completePack;
            this.viewContexts = viewContexts;
        }

        public FakeScene getSceneSource() {
            return scene;
        }

        public FakeEditMode getEditMode() {
            return editMode;
        }

        public FakeCompletePack getCompletePack() {
            return completePack;
        }

        public void updateModified() {}

        public List<FakeSceneViewContext> getViewContexts() {
            return viewContexts;
        }
    }

    public static final class FakeAnimation {
        final List<FakeScene> scenes;

        FakeAnimation(final List<FakeScene> scenes) {
            this.scenes = scenes;
        }

        public List<FakeScene> getSceneList() {
            return scenes;
        }

        public FakeScene getCurrentScene() {
            return scenes.isEmpty() ? null : scenes.get(0);
        }
    }

    public static final class FakeAnimationFileContent {
        final FakeAnimation animation;
        final FakeSceneDocument sceneDoc;

        FakeAnimationFileContent(final FakeAnimation animation, final FakeSceneDocument sceneDoc) {
            this.animation = animation;
            this.sceneDoc = sceneDoc;
        }

        public FakeAnimation getAnimation() {
            return animation;
        }

        public FakeSceneDocument getCurrentSceneDocument() {
            return sceneDoc;
        }

        public List<FakeSceneDocument> getSceneDocuments() {
            return List.of(sceneDoc);
        }
    }

    public static final class FakeAppCtrl {
        static FakeAppCtrl INSTANCE;
        FakeAnimationFileContent activeFile;

        FakeAppCtrl(final FakeAnimationFileContent activeFile) {
            this.activeFile = activeFile;
        }

        public static FakeAppCtrl getInstance() {
            return INSTANCE;
        }

        public FakeAnimationFileContent getActiveFile() {
            return activeFile;
        }

        public Object getCurrentProject() {
            return null;
        }
    }
}
