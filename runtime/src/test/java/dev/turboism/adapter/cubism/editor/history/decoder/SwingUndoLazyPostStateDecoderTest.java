package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.UndoableEdit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class SwingUndoLazyPostStateDecoderTest {

    private static final String VERSION = "5.3.05";
    private static final String VERIFICATION_DIR_PROP = "turboism.test.verificationDir";
    private static String previousVerificationDir;

    @BeforeAll
    static void configureVerificationDir() {
        previousVerificationDir = System.getProperty(VERIFICATION_DIR_PROP);
        if (previousVerificationDir == null || previousVerificationDir.isBlank()) {
            Path dir = Path.of("build/generated/verification").toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = Path.of("../build/generated/verification")
                        .toAbsolutePath()
                        .normalize();
            }
            System.setProperty(VERIFICATION_DIR_PROP, dir.toString());
        }
    }

    @AfterAll
    static void restoreVerificationDir() {
        if (previousVerificationDir == null) {
            System.clearProperty(VERIFICATION_DIR_PROP);
        } else {
            System.setProperty(VERIFICATION_DIR_PROP, previousVerificationDir);
        }
    }

    private final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

    @Test
    void movieBoundsEditFixesInterleavedFieldsAndHandlesLazyPrimitiveContexts() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        final StaticSelector classSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_CLASS_ALIAS);
        final StaticSelector trackFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_TRACK_ALIAS);
        final StaticSelector beforeStartSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_START_ALIAS);
        final StaticSelector beforeDurSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_DURATION_ALIAS);
        final StaticSelector beforeOffsetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_BEFORE_OFFSET_ALIAS);
        final StaticSelector afterStartSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_START_ALIAS);
        final StaticSelector afterDurSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_DURATION_ALIAS);
        final StaticSelector afterOffsetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_BOUNDS_EDIT_AFTER_OFFSET_ALIAS);
        final StaticSelector startMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS);
        final StaticSelector durMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS);
        final StaticSelector offsetMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_INTERNAL_OFFSET_METHOD_ALIAS);

        // Verify interleaved field names: b,d,f = before; c,e,g = after
        assertEquals("b", beforeStartSel.memberName());
        assertEquals("d", beforeDurSel.memberName());
        assertEquals("f", beforeOffsetSel.memberName());
        assertEquals("c", afterStartSel.memberName());
        assertEquals("e", afterDurSel.memberName());
        assertEquals("g", afterOffsetSel.memberName());

        final Class<?> trackType = defineBeanWithMethods(
                loader,
                startMethodSel.ownerInternalName(),
                Map.of(
                        startMethodSel.memberName(), "()I",
                        offsetMethodSel.memberName(), "()I",
                        durMethodSel.memberName(), "()I"));
        final Object track = trackType.getDeclaredConstructor().newInstance();
        setField(track, startMethodSel.memberName() + "_val", 40);
        setField(track, offsetMethodSel.memberName() + "_val", 50);
        setField(track, durMethodSel.memberName() + "_val", 60);

        final Class<?> editClass = defineUndoEditWithFields(
                loader,
                classSel.ownerInternalName(),
                "Trim Bounds",
                List.of(
                        trackFieldSel,
                        beforeStartSel,
                        beforeDurSel,
                        beforeOffsetSel,
                        afterStartSel,
                        afterDurSel,
                        afterOffsetSel));
        final Object edit = editClass.getDeclaredConstructor().newInstance();
        setField(edit, trackFieldSel.memberName(), track);
        setField(edit, beforeStartSel.memberName(), 10);
        setField(edit, beforeOffsetSel.memberName(), 20);
        setField(edit, beforeDurSel.memberName(), 30);
        // Uninitialized after fields remain 0 before undo()

        // 1) ADD_EDIT_TIP resolves live getters -> FULL with (40, 50, 60)
        final SwingUndoDecoderRegistry.SwingDecodeResult tipResult =
                registry.decode(resolver, edit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, tipResult.detail().detailLevel());
        assertFalse(tipResult.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "10", "20", "30")),
                tipResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "40", "50", "60")),
                tipResult.detail().changes().get(0).after());

        // 2) SNAPSHOT_PROJECTION pre-undo -> PARTIAL, lazyPostStatePending=true, never trusts 0,0,0
        final SwingUndoDecoderRegistry.SwingDecodeResult preUndoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, preUndoSnapshot.detail().detailLevel());
        assertTrue(preUndoSnapshot.lazyPostStatePending());
        assertTrue(preUndoSnapshot.detail().changes().get(0).after().isEmpty());

        // 3) After undo() populates after fields (canRedo() == true) -> FULL in SNAPSHOT_PROJECTION
        setField(edit, afterStartSel.memberName(), 41);
        setField(edit, afterOffsetSel.memberName(), 51);
        setField(edit, afterDurSel.memberName(), 61);
        ((UndoableEdit) edit).undo();

        final SwingUndoDecoderRegistry.SwingDecodeResult postUndoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, postUndoSnapshot.detail().detailLevel());
        assertFalse(postUndoSnapshot.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "41", "51", "61")),
                postUndoSnapshot.detail().changes().get(0).after());

        // 4) After redo() resets canRedo() to false, SNAPSHOT_PROJECTION still preserves FULL via weak identity set
        ((UndoableEdit) edit).redo();
        assertFalse(((UndoableEdit) edit).canRedo());
        final SwingUndoDecoderRegistry.SwingDecodeResult postRedoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, postRedoSnapshot.detail().detailLevel());
        assertFalse(postRedoSnapshot.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "41", "51", "61")),
                postRedoSnapshot.detail().changes().get(0).after());

        // 5) Hook-marked undo() followed directly by redo() or die() (no intermediate snapshot while canRedo()==true)
        final Object hookRedoEdit = editClass.getDeclaredConstructor().newInstance();
        setField(hookRedoEdit, trackFieldSel.memberName(), track);
        setField(hookRedoEdit, beforeStartSel.memberName(), 10);
        setField(hookRedoEdit, beforeOffsetSel.memberName(), 20);
        setField(hookRedoEdit, beforeDurSel.memberName(), 30);
        setField(hookRedoEdit, afterStartSel.memberName(), 42);
        setField(hookRedoEdit, afterOffsetSel.memberName(), 52);
        setField(hookRedoEdit, afterDurSel.memberName(), 62);
        ((UndoableEdit) hookRedoEdit).undo();
        SwingUndoDecoderRegistry.markLazyPrimitiveAfterPopulated(hookRedoEdit);
        ((UndoableEdit) hookRedoEdit).redo();
        assertFalse(((UndoableEdit) hookRedoEdit).canRedo());

        final SwingUndoDecoderRegistry.SwingDecodeResult hookRedoSnapshot =
                registry.decode(resolver, hookRedoEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, hookRedoSnapshot.detail().detailLevel());
        assertFalse(hookRedoSnapshot.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "42", "52", "62")),
                hookRedoSnapshot.detail().changes().get(0).after());

        final Object hookDieEdit = editClass.getDeclaredConstructor().newInstance();
        setField(hookDieEdit, trackFieldSel.memberName(), track);
        setField(hookDieEdit, beforeStartSel.memberName(), 10);
        setField(hookDieEdit, beforeOffsetSel.memberName(), 20);
        setField(hookDieEdit, beforeDurSel.memberName(), 30);
        setField(hookDieEdit, afterStartSel.memberName(), 43);
        setField(hookDieEdit, afterOffsetSel.memberName(), 53);
        setField(hookDieEdit, afterDurSel.memberName(), 63);
        ((UndoableEdit) hookDieEdit).undo();
        SwingUndoDecoderRegistry.markLazyPrimitiveAfterPopulated(hookDieEdit);
        ((UndoableEdit) hookDieEdit).die();
        assertFalse(((UndoableEdit) hookDieEdit).canRedo());

        final SwingUndoDecoderRegistry.SwingDecodeResult hookDieSnapshot =
                registry.decode(resolver, hookDieEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, hookDieSnapshot.detail().detailLevel());
        assertFalse(hookDieSnapshot.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MOVIE_TRACK_BOUNDS", "43", "53", "63")),
                hookDieSnapshot.detail().changes().get(0).after());
    }

    @Test
    void movieTrackStateEditHandlesLazyPostStateAndLiveFallback() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        final StaticSelector classSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_CLASS_ALIAS);
        final StaticSelector trackFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_TRACK_ALIAS);
        final StaticSelector beforeFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_BEFORE_ALIAS);
        final StaticSelector afterFieldSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_MARKER_EDIT_AFTER_ALIAS);
        final StaticSelector snapVisibleSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_VISIBLE_ALIAS);
        final StaticSelector snapEditableSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_STATE_SNAPSHOT_EDITABLE_ALIAS);
        final StaticSelector visibleMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_VISIBLE_METHOD_ALIAS);
        final StaticSelector editableMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_EDITABLE_METHOD_ALIAS);

        final Class<?> trackType = defineBeanWithMethods(
                loader,
                visibleMethodSel.ownerInternalName(),
                Map.of(
                        visibleMethodSel.memberName(), "()Z",
                        editableMethodSel.memberName(), "()Z"));
        final Object track = trackType.getDeclaredConstructor().newInstance();
        setField(track, visibleMethodSel.memberName() + "_val", false);
        setField(track, editableMethodSel.memberName() + "_val", true);

        final Class<?> snapshotType = defineBeanWithFields(
                loader, snapVisibleSel.ownerInternalName(), List.of(snapVisibleSel, snapEditableSel));
        final Object beforeSnap = snapshotType.getDeclaredConstructor().newInstance();
        setField(beforeSnap, snapVisibleSel.memberName(), true);
        setField(beforeSnap, snapEditableSel.memberName(), true);

        final Class<?> editClass = defineUndoEditWithFields(
                loader,
                classSel.ownerInternalName(),
                "Track State",
                List.of(trackFieldSel, beforeFieldSel, afterFieldSel));
        final Object edit = editClass.getDeclaredConstructor().newInstance();
        setField(edit, trackFieldSel.memberName(), track);
        setField(edit, beforeFieldSel.memberName(), beforeSnap);
        // afterField remains null prior to undo()

        // 1) ADD_EDIT_TIP reads live IMvTrack.isVisible()/isEditable() -> FULL with only changed visible property
        final SwingUndoDecoderRegistry.SwingDecodeResult tipResult =
                registry.decode(resolver, edit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, tipResult.detail().detailLevel());
        assertFalse(tipResult.lazyPostStatePending());
        assertTrue(tipResult.detail().degradationCode().isEmpty());
        assertEquals(1, tipResult.detail().changes().size());
        assertEquals(Optional.of("visible"), tipResult.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                tipResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                tipResult.detail().changes().get(0).after());

        // 2) SNAPSHOT_PROJECTION with null afterField -> PARTIAL, lazyPostStatePending=true, before-only changes
        final SwingUndoDecoderRegistry.SwingDecodeResult preUndoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, preUndoSnapshot.detail().detailLevel());
        assertTrue(preUndoSnapshot.lazyPostStatePending());
        assertEquals(
                Optional.of("history.swing.movie.marker-partial"),
                preUndoSnapshot.detail().degradationCode());
        assertEquals(2, preUndoSnapshot.detail().changes().size());
        assertEquals(
                Optional.of("visible"),
                preUndoSnapshot.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                preUndoSnapshot.detail().changes().get(0).before());
        assertTrue(preUndoSnapshot.detail().changes().get(0).after().isEmpty());
        assertEquals(
                Optional.of("editable"),
                preUndoSnapshot.detail().changes().get(1).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                preUndoSnapshot.detail().changes().get(1).before());
        assertTrue(preUndoSnapshot.detail().changes().get(1).after().isEmpty());

        // 3) After undo() populates afterField with editable-only change -> FULL in SNAPSHOT_PROJECTION
        final Object afterSnap = snapshotType.getDeclaredConstructor().newInstance();
        setField(afterSnap, snapVisibleSel.memberName(), true);
        setField(afterSnap, snapEditableSel.memberName(), false);
        setField(edit, afterFieldSel.memberName(), afterSnap);
        ((UndoableEdit) edit).undo();

        final SwingUndoDecoderRegistry.SwingDecodeResult postUndoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, postUndoSnapshot.detail().detailLevel());
        assertFalse(postUndoSnapshot.lazyPostStatePending());
        assertTrue(postUndoSnapshot.detail().degradationCode().isEmpty());
        assertEquals(1, postUndoSnapshot.detail().changes().size());
        assertEquals(
                Optional.of("editable"),
                postUndoSnapshot.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(true)),
                postUndoSnapshot.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeBoolean(false)),
                postUndoSnapshot.detail().changes().get(0).after());
    }

    @Test
    void movieDurationStartAndRangeEditsHandleLazyPrimitiveContexts() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        // A) Movie track duration edit (a/a -> getDuration())
        final StaticSelector durClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_CLASS_ALIAS);
        final StaticSelector durTrackSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_TRACK_ALIAS);
        final StaticSelector durBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_BEFORE_ALIAS);
        final StaticSelector durAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_DURATION_EDIT_AFTER_ALIAS);
        final StaticSelector startMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS);
        final StaticSelector durMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_DURATION_METHOD_ALIAS);

        final Class<?> trackType = defineBeanWithMethods(
                loader,
                durMethodSel.ownerInternalName(),
                Map.of(
                        startMethodSel.memberName(), "()I",
                        durMethodSel.memberName(), "()I"));
        final Object track = trackType.getDeclaredConstructor().newInstance();
        setField(track, durMethodSel.memberName() + "_val", 240);
        setField(track, startMethodSel.memberName() + "_val", 75);

        final Class<?> durEditClass = defineUndoEditWithFields(
                loader, durClassSel.ownerInternalName(), "Duration", List.of(durTrackSel, durBeforeSel, durAfterSel));
        final Object durEdit = durEditClass.getDeclaredConstructor().newInstance();
        setField(durEdit, durTrackSel.memberName(), track);
        setField(durEdit, durBeforeSel.memberName(), 120);

        final SwingUndoDecoderRegistry.SwingDecodeResult durTip =
                registry.decode(resolver, durEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, durTip.detail().detailLevel());
        assertEquals(Optional.of("240"), durTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult durPreUndo =
                registry.decode(resolver, durEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, durPreUndo.detail().detailLevel());
        assertTrue(durPreUndo.lazyPostStatePending());
        assertTrue(durPreUndo.detail().changes().get(0).after().isEmpty());

        setField(durEdit, durAfterSel.memberName(), 240);
        ((UndoableEdit) durEdit).undo();
        final SwingUndoDecoderRegistry.SwingDecodeResult durPostUndo =
                registry.decode(resolver, durEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, durPostUndo.detail().detailLevel());
        assertFalse(durPostUndo.lazyPostStatePending());
        assertEquals(Optional.of("240"), durPostUndo.detail().changes().get(0).after());

        ((UndoableEdit) durEdit).redo();
        assertFalse(((UndoableEdit) durEdit).canRedo());
        final SwingUndoDecoderRegistry.SwingDecodeResult durPostRedo =
                registry.decode(resolver, durEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, durPostRedo.detail().detailLevel());
        assertFalse(durPostRedo.lazyPostStatePending());
        assertEquals(Optional.of("240"), durPostRedo.detail().changes().get(0).after());

        ((UndoableEdit) durEdit).die();
        final SwingUndoDecoderRegistry.SwingDecodeResult durPostDie =
                registry.decode(resolver, durEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, durPostDie.detail().detailLevel());
        assertFalse(durPostDie.lazyPostStatePending());
        assertEquals(Optional.of("240"), durPostDie.detail().changes().get(0).after());

        // B) Movie track start edit (a/g -> getStart())
        final StaticSelector startClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS);
        final StaticSelector startTrackSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS);
        final StaticSelector startBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS);
        final StaticSelector startAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS);
        final Class<?> startEditClass = defineUndoEditWithFields(
                loader,
                startClassSel.ownerInternalName(),
                "Start",
                List.of(startTrackSel, startBeforeSel, startAfterSel));
        final Object startEdit = startEditClass.getDeclaredConstructor().newInstance();
        setField(startEdit, startTrackSel.memberName(), track);
        setField(startEdit, startBeforeSel.memberName(), 15);

        final SwingUndoDecoderRegistry.SwingDecodeResult startTip =
                registry.decode(resolver, startEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, startTip.detail().detailLevel());
        assertEquals(Optional.of("75"), startTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult startPreUndo =
                registry.decode(resolver, startEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, startPreUndo.detail().detailLevel());
        assertTrue(startPreUndo.lazyPostStatePending());

        // Hook-marked undo() -> redo() -> die() without intermediate snapshot while canRedo() == true
        setField(startEdit, startAfterSel.memberName(), 75);
        ((UndoableEdit) startEdit).undo();
        SwingUndoDecoderRegistry.markLazyPrimitiveAfterPopulated(startEdit);
        ((UndoableEdit) startEdit).redo();
        assertFalse(((UndoableEdit) startEdit).canRedo());
        final SwingUndoDecoderRegistry.SwingDecodeResult startPostRedo =
                registry.decode(resolver, startEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, startPostRedo.detail().detailLevel());
        assertFalse(startPostRedo.lazyPostStatePending());
        assertEquals(Optional.of("75"), startPostRedo.detail().changes().get(0).after());

        ((UndoableEdit) startEdit).die();
        final SwingUndoDecoderRegistry.SwingDecodeResult startPostDie =
                registry.decode(resolver, startEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, startPostDie.detail().detailLevel());
        assertFalse(startPostDie.lazyPostStatePending());
        assertEquals(Optional.of("75"), startPostDie.detail().changes().get(0).after());

        // C) Movie range edit (f/c/a)
        final StaticSelector rangeClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.class");
        final StaticSelector rangeTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.scene");
        final StaticSelector rangeBeforeDurSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-first");
        final StaticSelector rangeAfterDurSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-first");
        final StaticSelector rangeBeforeStartSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-second");
        final StaticSelector rangeAfterStartSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-second");
        final StaticSelector rangeBeforeEndSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-third");
        final StaticSelector rangeAfterEndSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-third");
        final StaticSelector sceneMovieInfoSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_SCENE_MOVIE_INFO_ALIAS);
        final StaticSelector infoDurSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_DURATION_ALIAS);
        final StaticSelector infoStartSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_START_ALIAS);
        final StaticSelector infoEndSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_MOVIE_INFO_WORKSPACE_END_ALIAS);

        final Class<?> infoType = defineBeanWithMethods(
                loader,
                infoDurSel.ownerInternalName(),
                Map.of(
                        infoDurSel.memberName(), infoDurSel.descriptor(),
                        infoStartSel.memberName(), infoStartSel.descriptor(),
                        infoEndSel.memberName(), infoEndSel.descriptor()));
        final Object info = infoType.getDeclaredConstructor().newInstance();
        setField(info, infoDurSel.memberName() + "_val", 300);
        setField(info, infoStartSel.memberName() + "_val", 10);
        setField(info, infoEndSel.memberName() + "_val", 250);

        final Class<?> sceneType = defineBeanWithMethods(
                loader,
                sceneMovieInfoSel.ownerInternalName(),
                Map.of(sceneMovieInfoSel.memberName(), sceneMovieInfoSel.descriptor()));
        final Object scene = sceneType.getDeclaredConstructor().newInstance();
        setField(scene, sceneMovieInfoSel.memberName() + "_val", info);

        final Class<?> rangeEditClass = defineUndoEditWithFields(
                loader,
                rangeClassSel.ownerInternalName(),
                "Range",
                List.of(
                        rangeTargetSel,
                        rangeBeforeDurSel,
                        rangeAfterDurSel,
                        rangeBeforeStartSel,
                        rangeAfterStartSel,
                        rangeBeforeEndSel,
                        rangeAfterEndSel));
        final Object rangeEdit = rangeEditClass.getDeclaredConstructor().newInstance();
        setField(rangeEdit, rangeTargetSel.memberName(), scene);
        setField(rangeEdit, rangeBeforeDurSel.memberName(), 100);
        setField(rangeEdit, rangeBeforeStartSel.memberName(), 0);
        setField(rangeEdit, rangeBeforeEndSel.memberName(), 90);

        final SwingUndoDecoderRegistry.SwingDecodeResult rangeTip =
                registry.decode(resolver, rangeEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, rangeTip.detail().detailLevel());
        assertEquals(
                Optional.of("300,10,250"), rangeTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult rangePreUndo =
                registry.decode(resolver, rangeEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, rangePreUndo.detail().detailLevel());
        assertTrue(rangePreUndo.lazyPostStatePending());
        assertEquals(
                Optional.of("sceneBounds"),
                rangePreUndo.detail().changes().get(0).property());
        assertEquals(
                Optional.of("100,0,90"), rangePreUndo.detail().changes().get(0).before());
        assertEquals(Optional.empty(), rangePreUndo.detail().changes().get(0).after());
        assertEquals(
                Optional.of("history.swing.movie-editor.scene-partial"),
                rangePreUndo.detail().degradationCode());

        // Hook-marked undo() -> redo() -> die() for movie scene bounds edit (f/c/a)
        setField(rangeEdit, rangeAfterDurSel.memberName(), 300);
        setField(rangeEdit, rangeAfterStartSel.memberName(), 10);
        setField(rangeEdit, rangeAfterEndSel.memberName(), 250);
        ((UndoableEdit) rangeEdit).undo();
        SwingUndoDecoderRegistry.markLazyPrimitiveAfterPopulated(rangeEdit);
        ((UndoableEdit) rangeEdit).redo();
        assertFalse(((UndoableEdit) rangeEdit).canRedo());
        final SwingUndoDecoderRegistry.SwingDecodeResult rangePostRedo =
                registry.decode(resolver, rangeEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, rangePostRedo.detail().detailLevel());
        assertFalse(rangePostRedo.lazyPostStatePending());
        assertEquals(
                Optional.of("300,10,250"),
                rangePostRedo.detail().changes().get(0).after());

        ((UndoableEdit) rangeEdit).die();
        final SwingUndoDecoderRegistry.SwingDecodeResult rangePostDie =
                registry.decode(resolver, rangeEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, rangePostDie.detail().detailLevel());
        assertFalse(rangePostDie.lazyPostStatePending());
        assertEquals(
                Optional.of("300,10,250"),
                rangePostDie.detail().changes().get(0).after());
    }

    @Test
    void lazyRefDecodersResolveLiveTargetAtTipAndFailClosedInSnapshotProjection() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        // 1) SwingUiCoreUndoDecoder: table cell edit (E$c) uses JTable.getValueAt(row, col)
        final StaticSelector cellClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class");
        final StaticSelector cellRowSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row");
        final StaticSelector cellColSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column");
        final StaticSelector cellBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before");
        final StaticSelector cellAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after");
        final StaticSelector cellTableSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SWING_UI_CELL_EDIT_TABLE_ALIAS);

        final Class<?> tableClass = defineJTableSubclass(loader, cellTableSel.descriptor());
        final Class<?> cellEditClass = defineUndoEditWithFields(
                loader,
                cellClassSel.ownerInternalName(),
                "Table Cell",
                List.of(cellRowSel, cellColSel, cellBeforeSel, cellAfterSel, cellTableSel));
        final Object cellEdit = cellEditClass.getDeclaredConstructor().newInstance();
        final JTable table = (JTable) tableClass.getDeclaredConstructor().newInstance();
        table.setModel(new DefaultTableModel(new Object[][] {{"afterVal"}}, new Object[] {"Col0"}));
        setField(cellEdit, cellRowSel.memberName(), 0);
        setField(cellEdit, cellColSel.memberName(), 0);
        setField(cellEdit, cellBeforeSel.memberName(), "beforeVal");
        setField(cellEdit, cellTableSel.memberName(), table);

        final SwingUndoDecoderRegistry.SwingDecodeResult cellTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, cellTip.detail().detailLevel());
        assertEquals(Optional.of("afterVal"), cellTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult cellSnap =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, cellSnap.detail().detailLevel());
        assertTrue(cellSnap.lazyPostStatePending());

        // Out-of-bounds table row fails closed at ADD_EDIT_TIP
        setField(cellEdit, cellRowSel.memberName(), 99);
        final SwingUndoDecoderRegistry.SwingDecodeResult cellOob =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, cellOob.detail().detailLevel());
        assertTrue(cellOob.lazyPostStatePending());

        // Clear to null at ADD_EDIT_TIP -> FULL with @hv:UNSET
        final String unsetToken = HistoryVocabulary.encodeValueToken("UNSET");
        setField(cellEdit, cellRowSel.memberName(), 0);
        setField(cellEdit, cellBeforeSel.memberName(), "beforeVal");
        setField(cellEdit, cellAfterSel.memberName(), null);
        table.setModel(new DefaultTableModel(new Object[][] {{null}}, new Object[] {"Col0"}));
        final SwingUndoDecoderRegistry.SwingDecodeResult clearNullTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, clearNullTip.detail().detailLevel());
        assertFalse(clearNullTip.lazyPostStatePending());
        assertEquals(
                Optional.of("beforeVal"), clearNullTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unsetToken), clearNullTip.detail().changes().get(0).after());

        // Clear to empty/blank string at ADD_EDIT_TIP -> FULL with @hv:UNSET
        table.setModel(new DefaultTableModel(new Object[][] {{""}}, new Object[] {"Col0"}));
        final SwingUndoDecoderRegistry.SwingDecodeResult clearEmptyTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, clearEmptyTip.detail().detailLevel());
        assertFalse(clearEmptyTip.lazyPostStatePending());
        assertEquals(
                Optional.of("beforeVal"),
                clearEmptyTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unsetToken), clearEmptyTip.detail().changes().get(0).after());

        table.setModel(new DefaultTableModel(new Object[][] {{"   "}}, new Object[] {"Col0"}));
        final SwingUndoDecoderRegistry.SwingDecodeResult clearBlankTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, clearBlankTip.detail().detailLevel());
        assertFalse(clearBlankTip.lazyPostStatePending());
        assertEquals(
                Optional.of(unsetToken), clearBlankTip.detail().changes().get(0).after());

        // Initial fill from blank text or null at ADD_EDIT_TIP -> FULL with before=@hv:UNSET
        setField(cellEdit, cellBeforeSel.memberName(), "");
        table.setModel(new DefaultTableModel(new Object[][] {{"filledVal"}}, new Object[] {"Col0"}));
        final SwingUndoDecoderRegistry.SwingDecodeResult fillFromEmptyTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, fillFromEmptyTip.detail().detailLevel());
        assertFalse(fillFromEmptyTip.lazyPostStatePending());
        assertEquals(
                Optional.of(unsetToken),
                fillFromEmptyTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of("filledVal"),
                fillFromEmptyTip.detail().changes().get(0).after());

        setField(cellEdit, cellBeforeSel.memberName(), null);
        final SwingUndoDecoderRegistry.SwingDecodeResult fillFromNullTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, fillFromNullTip.detail().detailLevel());
        assertFalse(fillFromNullTip.lazyPostStatePending());
        assertEquals(
                Optional.of(unsetToken),
                fillFromNullTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of("filledVal"),
                fillFromNullTip.detail().changes().get(0).after());

        // Unformattable unknown host object in live cell fails closed to PARTIAL with lazyPostStatePending=false
        setField(cellEdit, cellBeforeSel.memberName(), "beforeVal");
        table.setModel(new DefaultTableModel(new Object[][] {{new Object()}}, new Object[] {"Col0"}));
        final SwingUndoDecoderRegistry.SwingDecodeResult unformattableTip =
                registry.decode(resolver, cellEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, unformattableTip.detail().detailLevel());
        assertFalse(unformattableTip.lazyPostStatePending());
        assertEquals(
                Optional.of("history.swing.swing-ui.cell-partial"),
                unformattableTip.detail().degradationCode());
        assertEquals(
                Optional.empty(), unformattableTip.detail().changes().get(0).after());

        // After undo() (canRedo() == true) with null after -> FULL with after=@hv:UNSET in SNAPSHOT_PROJECTION
        final Object undoneClearEdit = cellEditClass.getDeclaredConstructor().newInstance();
        setField(undoneClearEdit, cellRowSel.memberName(), 0);
        setField(undoneClearEdit, cellColSel.memberName(), 0);
        setField(undoneClearEdit, cellBeforeSel.memberName(), "beforeVal");
        setField(undoneClearEdit, cellAfterSel.memberName(), null);
        ((UndoableEdit) undoneClearEdit).undo();
        final SwingUndoDecoderRegistry.SwingDecodeResult postUndoNullAfter =
                registry.decode(resolver, undoneClearEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, postUndoNullAfter.detail().detailLevel());
        assertFalse(postUndoNullAfter.lazyPostStatePending());
        assertEquals(
                Optional.of("beforeVal"),
                postUndoNullAfter.detail().changes().get(0).before());
        assertEquals(
                Optional.of(unsetToken),
                postUndoNullAfter.detail().changes().get(0).after());

        // After redo() (canUndo() == true, canRedo() == false) with null before and non-null after -> FULL
        final Object redoneFillEdit = cellEditClass.getDeclaredConstructor().newInstance();
        setField(redoneFillEdit, cellRowSel.memberName(), 0);
        setField(redoneFillEdit, cellColSel.memberName(), 0);
        setField(redoneFillEdit, cellBeforeSel.memberName(), null);
        setField(redoneFillEdit, cellAfterSel.memberName(), "filledVal");
        ((UndoableEdit) redoneFillEdit).undo();
        ((UndoableEdit) redoneFillEdit).redo();
        final SwingUndoDecoderRegistry.SwingDecodeResult postRedoNullBefore =
                registry.decode(resolver, redoneFillEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, postRedoNullBefore.detail().detailLevel());
        assertFalse(postRedoNullBefore.lazyPostStatePending());
        assertEquals(
                Optional.of(unsetToken),
                postRedoNullBefore.detail().changes().get(0).before());
        assertEquals(
                Optional.of("filledVal"),
                postRedoNullBefore.detail().changes().get(0).after());

        // After die() (!canUndo() && !canRedo()) with null fields -> PARTIAL with lazyPostStatePending=false
        final Object deadCellEdit = cellEditClass.getDeclaredConstructor().newInstance();
        setField(deadCellEdit, cellRowSel.memberName(), 0);
        setField(deadCellEdit, cellColSel.memberName(), 0);
        setField(deadCellEdit, cellBeforeSel.memberName(), null);
        setField(deadCellEdit, cellAfterSel.memberName(), null);
        ((UndoableEdit) deadCellEdit).die();
        final SwingUndoDecoderRegistry.SwingDecodeResult deadCellResult =
                registry.decode(resolver, deadCellEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, deadCellResult.detail().detailLevel());
        assertFalse(deadCellResult.lazyPostStatePending());
        assertEquals(
                Optional.of("history.swing.swing-ui.cell-partial"),
                deadCellResult.detail().degradationCode());

        // 2) SwingDesignLayerUndoDecoder: jp/noids/design/layer/b/w calls getLayerRef() with non-CharSequence LayerRef
        final StaticSelector layerStateClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.class");
        final StaticSelector layerStateTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.target");
        final StaticSelector layerStateBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.before");
        final StaticSelector layerStateAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.after");
        final StaticSelector getLayerRefSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.DESIGN_LAYER_LAYER_REF_METHOD_ALIAS);
        final StaticSelector layerRefOpacitySel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.layer-ref.opacity");
        final StaticSelector layerRefVisibleSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.layer-ref.visible");
        final StaticSelector layerRefEditableSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.layer-ref.editable");
        final StaticSelector layerRefTransformSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.layer-ref.transform");
        final StaticSelector affineSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.affine-transform.create-inverse");

        final Class<?> affineType = defineAffineTransformSubclass(loader, affineSel.ownerInternalName());
        final Class<?> layerRefType = defineBeanWithMethods(
                loader,
                layerRefOpacitySel.ownerInternalName(),
                Map.of(
                        layerRefOpacitySel.memberName(), layerRefOpacitySel.descriptor(),
                        layerRefVisibleSel.memberName(), layerRefVisibleSel.descriptor(),
                        layerRefEditableSel.memberName(), layerRefEditableSel.descriptor(),
                        layerRefTransformSel.memberName(), layerRefTransformSel.descriptor()));
        assertFalse(CharSequence.class.isAssignableFrom(layerRefType));

        final Object beforeTransform = affineType.getDeclaredConstructor().newInstance();
        final Object afterTransform = affineType.getDeclaredConstructor().newInstance();
        ((AffineTransform) afterTransform).setToTranslation(12.0, 24.0);

        final Object beforeLayerRef = layerRefType.getDeclaredConstructor().newInstance();
        setField(beforeLayerRef, layerRefOpacitySel.memberName() + "_val", 0.5f);
        setField(beforeLayerRef, layerRefVisibleSel.memberName() + "_val", true);
        setField(beforeLayerRef, layerRefEditableSel.memberName() + "_val", false);
        setField(beforeLayerRef, layerRefTransformSel.memberName() + "_val", beforeTransform);

        final Object afterLayerRef = layerRefType.getDeclaredConstructor().newInstance();
        setField(afterLayerRef, layerRefOpacitySel.memberName() + "_val", 0.8f);
        setField(afterLayerRef, layerRefVisibleSel.memberName() + "_val", false);
        setField(afterLayerRef, layerRefEditableSel.memberName() + "_val", true);
        setField(afterLayerRef, layerRefTransformSel.memberName() + "_val", afterTransform);

        final Class<?> layerType = defineBeanWithMethods(
                loader,
                getLayerRefSel.ownerInternalName(),
                Map.of(getLayerRefSel.memberName(), getLayerRefSel.descriptor()));
        final Object layer = layerType.getDeclaredConstructor().newInstance();
        setField(layer, getLayerRefSel.memberName() + "_val", afterLayerRef);

        final Class<?> layerStateEditClass = defineUndoEditWithFields(
                loader,
                layerStateClassSel.ownerInternalName(),
                "Layer State",
                List.of(layerStateTargetSel, layerStateBeforeSel, layerStateAfterSel));
        final Object layerStateEdit =
                layerStateEditClass.getDeclaredConstructor().newInstance();
        setField(layerStateEdit, layerStateTargetSel.memberName(), layer);
        setField(layerStateEdit, layerStateBeforeSel.memberName(), beforeLayerRef);

        final String expectedBeforeSummary = HistoryVocabulary.encodeValueToken(
                "LAYER_REF_SUMMARY",
                "0.5",
                HistoryVocabulary.encodeBoolean(true),
                HistoryVocabulary.encodeBoolean(false),
                "[1.0,0.0,0.0;0.0,1.0,0.0]");
        final String expectedAfterSummary = HistoryVocabulary.encodeValueToken(
                "LAYER_REF_SUMMARY",
                "0.8",
                HistoryVocabulary.encodeBoolean(false),
                HistoryVocabulary.encodeBoolean(true),
                "[1.0,0.0,12.0;0.0,1.0,24.0]");

        final SwingUndoDecoderRegistry.SwingDecodeResult layerTip =
                registry.decode(resolver, layerStateEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, layerTip.detail().detailLevel());
        assertFalse(layerTip.lazyPostStatePending());
        assertEquals(
                Optional.of(expectedBeforeSummary),
                layerTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedAfterSummary),
                layerTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult layerSnap =
                registry.decode(resolver, layerStateEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, layerSnap.detail().detailLevel());
        assertTrue(layerSnap.lazyPostStatePending());
        assertEquals(
                Optional.of(expectedBeforeSummary),
                layerSnap.detail().changes().get(0).before());
        assertTrue(layerSnap.detail().changes().get(0).after().isEmpty());

        // Simulate b/w undo(): field c populated, field b cleared -> PARTIAL preserving after,
        // lazyPostStatePending=true
        setField(layerStateEdit, layerStateBeforeSel.memberName(), null);
        setField(layerStateEdit, layerStateAfterSel.memberName(), afterLayerRef);
        final SwingUndoDecoderRegistry.SwingDecodeResult layerPostUndoSnap =
                registry.decode(resolver, layerStateEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, layerPostUndoSnap.detail().detailLevel());
        assertTrue(layerPostUndoSnap.lazyPostStatePending());
        assertTrue(layerPostUndoSnap.detail().changes().get(0).before().isEmpty());
        assertEquals(
                Optional.of(expectedAfterSummary),
                layerPostUndoSnap.detail().changes().get(0).after());

        // 2b) SwingDesignLayerUndoDecoder: jp/noids/design/layer/b/v uses target LayerRef directly at ADD_EDIT_TIP
        final StaticSelector refStateClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.class");
        final StaticSelector refStateTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.target");
        final StaticSelector refStateBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.before");
        final StaticSelector refStateAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.after");

        final Class<?> refStateEditClass = defineUndoEditWithFields(
                loader,
                refStateClassSel.ownerInternalName(),
                "LayerRef State",
                List.of(refStateTargetSel, refStateBeforeSel, refStateAfterSel));
        final Object refStateEdit = refStateEditClass.getDeclaredConstructor().newInstance();
        setField(refStateEdit, refStateTargetSel.memberName(), afterLayerRef);
        setField(refStateEdit, refStateBeforeSel.memberName(), beforeLayerRef);

        final SwingUndoDecoderRegistry.SwingDecodeResult refTip =
                registry.decode(resolver, refStateEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, refTip.detail().detailLevel());
        assertFalse(refTip.lazyPostStatePending());
        assertEquals(
                Optional.of(expectedBeforeSummary),
                refTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedAfterSummary),
                refTip.detail().changes().get(0).after());

        // Partial LayerRef with null transform still formats opacity/visible/editable safely without throwing
        final Object partialLayerRef = layerRefType.getDeclaredConstructor().newInstance();
        setField(partialLayerRef, layerRefOpacitySel.memberName() + "_val", 1.0f);
        setField(partialLayerRef, layerRefVisibleSel.memberName() + "_val", true);
        setField(partialLayerRef, layerRefEditableSel.memberName() + "_val", true);
        setField(partialLayerRef, layerRefTransformSel.memberName() + "_val", null);
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "LAYER_REF_SUMMARY",
                        "1.0",
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeBoolean(true),
                        HistoryVocabulary.encodeValueToken("UNKNOWN"))),
                SwingUndoDecoderSupport.formatValue(resolver, partialLayerRef));

        // 2c) SwingUiCoreUndoDecoder: jp/noids/ui/l/e marks lazyPostStatePending=true for both pre-undo and post-undo
        final StaticSelector coreStateClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.class");
        final StaticSelector coreStateTargetSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.target");
        final StaticSelector coreStateBeforeSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.before");
        final StaticSelector coreStateAfterSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.after");
        final String coreIfaceName = coreStateTargetSel
                .descriptor()
                .substring(1, coreStateTargetSel.descriptor().length() - 1);
        defineInterface(loader, coreIfaceName);
        final Class<?> coreEditClass = defineUndoEditWithFields(
                loader,
                coreStateClassSel.ownerInternalName(),
                "Core State",
                List.of(coreStateTargetSel, coreStateBeforeSel, coreStateAfterSel));
        final Object coreEdit = coreEditClass.getDeclaredConstructor().newInstance();
        final Class<?> coreStateValueType =
                defineCharSequenceBeanImplementing(loader, "dev/turboism/test/CoreStateStub", coreIfaceName);
        setField(
                coreEdit,
                coreStateBeforeSel.memberName(),
                coreStateValueType.getConstructor(String.class).newInstance("CoreBefore"));
        final SwingUndoDecoderRegistry.SwingDecodeResult corePreUndo =
                registry.decode(resolver, coreEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, corePreUndo.detail().detailLevel());
        assertTrue(corePreUndo.lazyPostStatePending());
        assertEquals(
                Optional.of("CoreBefore"), corePreUndo.detail().changes().get(0).before());
        assertTrue(corePreUndo.detail().changes().get(0).after().isEmpty());

        setField(coreEdit, coreStateBeforeSel.memberName(), null);
        setField(
                coreEdit,
                coreStateAfterSel.memberName(),
                coreStateValueType.getConstructor(String.class).newInstance("CoreAfter"));
        final SwingUndoDecoderRegistry.SwingDecodeResult corePostUndo =
                registry.decode(resolver, coreEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, corePostUndo.detail().detailLevel());
        assertTrue(corePostUndo.lazyPostStatePending());
        assertTrue(corePostUndo.detail().changes().get(0).before().isEmpty());
        assertEquals(
                Optional.of("CoreAfter"), corePostUndo.detail().changes().get(0).after());

        // 3) SwingLegacyUiUndoDecoder: jp/live2d/cubism/f/B calls getPaint() and getStrokeColor()
        final StaticSelector fillClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.class");
        final StaticSelector fillTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-0.target");
        final StaticSelector fillBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-1.before");
        final StaticSelector fillAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-2.after");
        final StaticSelector strokeBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-3.before");
        final StaticSelector strokeAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-4.after");
        final StaticSelector getPaintSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_PAINT_ALIAS);
        final StaticSelector getStrokeColorSel = resolver.verifiedSelector(
                EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_STROKE_COLOR_ALIAS);
        final StaticSelector iColorGetColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.i-color.get-color");
        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");

        defineBeanWithFields(loader, "jp/noids/framework/range/b", List.of());
        final Class<?> colorType = defineBeanWithMethods(
                loader,
                redSel.ownerInternalName(),
                Map.of(
                        redSel.memberName(), redSel.descriptor(),
                        greenSel.memberName(), greenSel.descriptor(),
                        blueSel.memberName(), blueSel.descriptor(),
                        alphaSel.memberName(), alphaSel.descriptor()));
        final Class<?> iColorType = defineBeanWithMethods(
                loader,
                iColorGetColorSel.ownerInternalName(),
                Map.of(iColorGetColorSel.memberName(), iColorGetColorSel.descriptor()));

        final Object strokeLdBefore = colorType.getDeclaredConstructor().newInstance();
        setField(strokeLdBefore, redSel.memberName() + "_val", 0.25f);
        setField(strokeLdBefore, greenSel.memberName() + "_val", 0.5f);
        setField(strokeLdBefore, blueSel.memberName() + "_val", 0.75f);
        setField(strokeLdBefore, alphaSel.memberName() + "_val", 1.0f);
        final Object strokeColorBefore = iColorType.getDeclaredConstructor().newInstance();
        setField(strokeColorBefore, iColorGetColorSel.memberName() + "_val", strokeLdBefore);

        final Object strokeLdAfter = colorType.getDeclaredConstructor().newInstance();
        setField(strokeLdAfter, redSel.memberName() + "_val", 0.0f);
        setField(strokeLdAfter, greenSel.memberName() + "_val", 0.0f);
        setField(strokeLdAfter, blueSel.memberName() + "_val", 0.0f);
        setField(strokeLdAfter, alphaSel.memberName() + "_val", 0.5f);
        final Object strokeColorAfter = iColorType.getDeclaredConstructor().newInstance();
        setField(strokeColorAfter, iColorGetColorSel.memberName() + "_val", strokeLdAfter);

        final Class<?> paintType = defineCharSequenceBean(
                loader,
                fillBeforeSel
                        .descriptor()
                        .substring(1, fillBeforeSel.descriptor().length() - 1));
        final Object redPaint = paintType.getConstructor(String.class).newInstance("Paint_Red");
        final Object bluePaint = paintType.getConstructor(String.class).newInstance("Paint_Blue");

        final Class<?> fillTargetType = defineBeanWithMethods(
                loader,
                getPaintSel.ownerInternalName(),
                Map.of(
                        getPaintSel.memberName(), getPaintSel.descriptor(),
                        getStrokeColorSel.memberName(), getStrokeColorSel.descriptor()));
        final Object fillTarget = fillTargetType.getDeclaredConstructor().newInstance();
        setField(fillTarget, getPaintSel.memberName() + "_val", bluePaint);
        setField(fillTarget, getStrokeColorSel.memberName() + "_val", strokeColorAfter);

        final Class<?> fillEditClass = defineUndoEditWithFields(
                loader,
                fillClassSel.ownerInternalName(),
                "Fill Paint",
                List.of(fillTargetSel, fillBeforeSel, fillAfterSel, strokeBeforeSel, strokeAfterSel));
        final Object fillEdit = fillEditClass.getDeclaredConstructor().newInstance();
        setField(fillEdit, fillTargetSel.memberName(), fillTarget);
        setField(fillEdit, fillBeforeSel.memberName(), redPaint);
        setField(fillEdit, strokeBeforeSel.memberName(), strokeColorBefore);

        final String expectedFillBefore =
                HistoryVocabulary.encodeValueToken("SUMMARY_LIST", "Paint_Red", "rgba(0.25,0.5,0.75,1.0)");
        final String expectedFillAfter =
                HistoryVocabulary.encodeValueToken("SUMMARY_LIST", "Paint_Blue", "rgba(0.0,0.0,0.0,0.5)");

        final SwingUndoDecoderRegistry.SwingDecodeResult fillTip =
                registry.decode(resolver, fillEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, fillTip.detail().detailLevel());
        assertEquals(
                Optional.of(expectedFillBefore),
                fillTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedFillAfter),
                fillTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult fillSnap =
                registry.decode(resolver, fillEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, fillSnap.detail().detailLevel());
        assertTrue(fillSnap.lazyPostStatePending());
        assertEquals(
                Optional.of(expectedFillBefore),
                fillSnap.detail().changes().get(0).before());
        assertTrue(fillSnap.detail().changes().get(0).after().isEmpty());

        setField(fillEdit, fillBeforeSel.memberName(), null);
        setField(fillEdit, strokeBeforeSel.memberName(), null);
        setField(fillEdit, fillAfterSel.memberName(), bluePaint);
        setField(fillEdit, strokeAfterSel.memberName(), strokeColorAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult fillAfterOnly =
                registry.decode(resolver, fillEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, fillAfterOnly.detail().detailLevel());
        assertTrue(fillAfterOnly.lazyPostStatePending());
        assertTrue(fillAfterOnly.detail().changes().get(0).before().isEmpty());
        assertEquals(
                Optional.of(expectedFillAfter),
                fillAfterOnly.detail().changes().get(0).after());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_OPAQUE_VALUE),
                fillAfterOnly.detail().degradationCode());

        // 4) SwingLegacyUiUndoDecoder: jp/live2d/cubism/ui/u/c$d traverses controller -> manager -> pages[idx] -> image
        // -> bufferedImage
        final StaticSelector texClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.class");
        final StaticSelector texBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-1.before");
        final StaticSelector texAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-2.after");
        final StaticSelector texCountSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-5.count");
        final StaticSelector texEditorSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-6.opaque");
        final StaticSelector editorControllerSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_EDITOR_CONTROLLER_ALIAS);
        final StaticSelector controllerManagerSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_CONTROLLER_MANAGER_ALIAS);
        final StaticSelector managerPagesSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_MANAGER_PAGES_ALIAS);
        final StaticSelector pageImageSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_TEXTURE_PAGE_IMAGE_ALIAS);
        final StaticSelector ldImageBufSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_LD_IMAGE_BUFFERED_IMAGE_ALIAS);

        final Class<?> ldImageType = defineBeanWithMethods(
                loader,
                ldImageBufSel.ownerInternalName(),
                Map.of(ldImageBufSel.memberName(), ldImageBufSel.descriptor()));
        final Object ldImage = ldImageType.getDeclaredConstructor().newInstance();
        setField(ldImage, ldImageBufSel.memberName() + "_val", new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB));

        final Class<?> pageType = defineBeanWithMethods(
                loader, pageImageSel.ownerInternalName(), Map.of(pageImageSel.memberName(), pageImageSel.descriptor()));
        final Object page = pageType.getDeclaredConstructor().newInstance();
        setField(page, pageImageSel.memberName() + "_val", ldImage);

        final Class<?> managerType = defineBeanWithMethods(
                loader,
                managerPagesSel.ownerInternalName(),
                Map.of(managerPagesSel.memberName(), managerPagesSel.descriptor()));
        final Object manager = managerType.getDeclaredConstructor().newInstance();
        final Object pageArray = java.lang.reflect.Array.newInstance(pageType, 1);
        java.lang.reflect.Array.set(pageArray, 0, page);
        setField(manager, managerPagesSel.memberName() + "_val", pageArray);

        final Class<?> controllerType =
                defineBeanWithFields(loader, controllerManagerSel.ownerInternalName(), List.of(controllerManagerSel));
        final Object controller = controllerType.getDeclaredConstructor().newInstance();
        setField(controller, controllerManagerSel.memberName(), manager);

        final Class<?> texEditorType =
                defineBeanWithFields(loader, editorControllerSel.ownerInternalName(), List.of(editorControllerSel));
        final Object texEditor = texEditorType.getDeclaredConstructor().newInstance();
        setField(texEditor, editorControllerSel.memberName(), controller);

        final StaticSelector texSlot0Sel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-0.count");
        if (texSlot0Sel.descriptor().startsWith("[L")) {
            defineBeanWithFields(
                    loader,
                    texSlot0Sel
                            .descriptor()
                            .substring(2, texSlot0Sel.descriptor().length() - 1),
                    List.of());
        }
        final Class<?> texEditClass = defineUndoEditWithFields(
                loader,
                texClassSel.ownerInternalName(),
                "Texture Image",
                List.of(
                        texSlot0Sel,
                        texBeforeSel,
                        texAfterSel,
                        resolver.verifiedSelector(
                                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-3.opaque"),
                        resolver.verifiedSelector(
                                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-4.opaque"),
                        texCountSel,
                        texEditorSel));
        final Object texEdit = texEditClass.getDeclaredConstructor().newInstance();
        setField(texEdit, texBeforeSel.memberName(), new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB));
        setField(texEdit, texCountSel.memberName(), 0);
        setField(texEdit, texEditorSel.memberName(), texEditor);

        final SwingUndoDecoderRegistry.SwingDecodeResult texTip =
                registry.decode(resolver, texEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, texTip.detail().detailLevel());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "32", "16")),
                texTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult texSnap =
                registry.decode(resolver, texEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, texSnap.detail().detailLevel());
        assertTrue(texSnap.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "16", "16")),
                texSnap.detail().changes().get(0).before());
        assertTrue(texSnap.detail().changes().get(0).after().isEmpty());

        setField(texEdit, texBeforeSel.memberName(), null);
        setField(texEdit, texAfterSel.memberName(), new BufferedImage(32, 16, BufferedImage.TYPE_INT_ARGB));
        final SwingUndoDecoderRegistry.SwingDecodeResult texAfterOnly =
                registry.decode(resolver, texEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, texAfterOnly.detail().detailLevel());
        assertTrue(texAfterOnly.lazyPostStatePending());
        assertTrue(texAfterOnly.detail().changes().get(0).before().isEmpty());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "32", "16")),
                texAfterOnly.detail().changes().get(0).after());

        // 5) SwingLegacyUiUndoDecoder: jp/live2d/cubism/ui/A/g$g resolves live after from field a (target) on
        // ADD_EDIT_TIP, sets lazyPostStatePending=true on SNAPSHOT_PROJECTION while c==null, and upgrades to FULL once
        // undo() populates c.
        final StaticSelector uiAgClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.class");
        final StaticSelector uiAgTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-0.target");
        final StaticSelector uiAgBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-1.before");
        final StaticSelector uiAgAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-2.after");
        final Object txBefore = affineType.getDeclaredConstructor().newInstance();
        final Object txLiveAfter = affineType.getDeclaredConstructor().newInstance();
        ((AffineTransform) txLiveAfter).setToTranslation(10.0, 20.0);
        final Object txUndoAfter = affineType.getDeclaredConstructor().newInstance();
        ((AffineTransform) txUndoAfter).setToTranslation(30.0, 40.0);

        final Class<?> uiAgEditClass = defineUndoEditWithFields(
                loader,
                uiAgClassSel.ownerInternalName(),
                "Transform Edit",
                List.of(uiAgTargetSel, uiAgBeforeSel, uiAgAfterSel));
        final Object uiAgEdit = uiAgEditClass.getDeclaredConstructor().newInstance();
        setField(uiAgEdit, uiAgTargetSel.memberName(), txLiveAfter);
        setField(uiAgEdit, uiAgBeforeSel.memberName(), txBefore);

        final SwingUndoDecoderRegistry.SwingDecodeResult uiAgTip =
                registry.decode(resolver, uiAgEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, uiAgTip.detail().detailLevel());
        assertFalse(uiAgTip.lazyPostStatePending());
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                uiAgTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of("[1.0,0.0,10.0;0.0,1.0,20.0]"),
                uiAgTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult uiAgSnapPending =
                registry.decode(resolver, uiAgEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, uiAgSnapPending.detail().detailLevel());
        assertTrue(uiAgSnapPending.lazyPostStatePending());
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                uiAgSnapPending.detail().changes().get(0).before());
        assertTrue(uiAgSnapPending.detail().changes().get(0).after().isEmpty());

        // Simulate host undo() lazily capturing field c (after)
        setField(uiAgEdit, uiAgAfterSel.memberName(), txUndoAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult uiAgSnapResolved =
                registry.decode(resolver, uiAgEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.FULL, uiAgSnapResolved.detail().detailLevel());
        assertFalse(uiAgSnapResolved.lazyPostStatePending());
        assertEquals(
                Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                uiAgSnapResolved.detail().changes().get(0).before());
        assertEquals(
                Optional.of("[1.0,0.0,30.0;0.0,1.0,40.0]"),
                uiAgSnapResolved.detail().changes().get(0).after());

        // 6) SwingLegacyUiUndoDecoder: jp/live2d/cubism/a/u$c preserves before-only polarity on SNAPSHOT_PROJECTION
        // and when ADD_EDIT_TIP live target resolution fails, and marks after-only as lazyPending=true.
        final StaticSelector colorClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.class");
        final StaticSelector colorAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-0.after");
        final StaticSelector colorBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-1.before");
        final StaticSelector colorTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-2.target");
        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");

        defineBeanWithFields(loader, idValueSel.ownerInternalName(), List.of(idValueSel));
        final Class<?> paramIdClass = defineSubclassBean(
                loader,
                colorTargetSel
                        .descriptor()
                        .substring(1, colorTargetSel.descriptor().length() - 1),
                idValueSel.ownerInternalName());
        final Object paramId = paramIdClass.getDeclaredConstructor().newInstance();
        final Field paramIdField = paramIdClass.getSuperclass().getField(idValueSel.memberName());
        paramIdField.set(paramId, "ParamColor1");

        final Object beforeColor = colorType.getDeclaredConstructor().newInstance();
        setField(beforeColor, redSel.memberName() + "_val", 1.0f);
        setField(beforeColor, greenSel.memberName() + "_val", 0.0f);
        setField(beforeColor, blueSel.memberName() + "_val", 0.0f);
        setField(beforeColor, alphaSel.memberName() + "_val", 1.0f);
        final Object afterColor = colorType.getDeclaredConstructor().newInstance();
        setField(afterColor, redSel.memberName() + "_val", 0.0f);
        setField(afterColor, greenSel.memberName() + "_val", 1.0f);
        setField(afterColor, blueSel.memberName() + "_val", 0.5f);
        setField(afterColor, alphaSel.memberName() + "_val", 1.0f);

        final Class<?> colorEditClass = defineUndoEditWithFields(
                loader,
                colorClassSel.ownerInternalName(),
                "Color Param Edit",
                List.of(colorAfterSel, colorBeforeSel, colorTargetSel));
        final Object colorEdit = colorEditClass.getDeclaredConstructor().newInstance();
        setField(colorEdit, colorTargetSel.memberName(), paramId);
        setField(colorEdit, colorBeforeSel.memberName(), beforeColor);

        final SwingUndoDecoderRegistry.SwingDecodeResult colorSnap =
                registry.decode(resolver, colorEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, colorSnap.detail().detailLevel());
        assertTrue(colorSnap.lazyPostStatePending());
        assertEquals(
                Optional.of("rgba(1.0,0.0,0.0,1.0)"),
                colorSnap.detail().changes().get(0).before());
        assertTrue(colorSnap.detail().changes().get(0).after().isEmpty());

        // ADD_EDIT_TIP when live registry resolution fails must also preserve before-only polarity
        final SwingUndoDecoderRegistry.SwingDecodeResult colorTipFailedLive =
                registry.decode(resolver, colorEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, colorTipFailedLive.detail().detailLevel());
        assertTrue(colorTipFailedLive.lazyPostStatePending());
        assertEquals(
                Optional.of("rgba(1.0,0.0,0.0,1.0)"),
                colorTipFailedLive.detail().changes().get(0).before());
        assertTrue(colorTipFailedLive.detail().changes().get(0).after().isEmpty());

        // Post-undo after-only state preserves after-only polarity and sets lazyPostStatePending=true
        setField(colorEdit, colorBeforeSel.memberName(), null);
        setField(colorEdit, colorAfterSel.memberName(), afterColor);
        final SwingUndoDecoderRegistry.SwingDecodeResult colorAfterOnly =
                registry.decode(resolver, colorEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, colorAfterOnly.detail().detailLevel());
        assertTrue(colorAfterOnly.lazyPostStatePending());
        assertTrue(colorAfterOnly.detail().changes().get(0).before().isEmpty());
        assertEquals(
                Optional.of("rgba(0.0,1.0,0.5,1.0)"),
                colorAfterOnly.detail().changes().get(0).after());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_BEFORE_UNAVAILABLE),
                colorAfterOnly.detail().degradationCode());
    }

    @Test
    void movieEditorEffectSettingsAndTextTrackLazyPostStateAndPartialPreservation() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        // 1) decodeEffectSettings (jp/noids/movie/ui/g/C)
        final StaticSelector effectClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.class");
        final StaticSelector effectTrackSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.track");
        final StaticSelector effectBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.before");
        final StaticSelector effectAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.after");
        final StaticSelector visualHandlerSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_TRACK_VISUAL_HANDLER_ALIAS);
        final StaticSelector snapshotSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_VISUAL_HANDLER_SNAPSHOT_ALIAS);

        final StaticSelector xyFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.xy");
        final StaticSelector scaleXFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.scale-x");
        final StaticSelector scaleYFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.scale-y");
        final StaticSelector rotateFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.rotate");
        final StaticSelector anchorXyFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.anchor-xy");
        final StaticSelector shearFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.shear");

        final StaticSelector ptMinXSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-min-x");
        final StaticSelector ptMaxXSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-max-x");
        final StaticSelector ptMinYSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-min-y");
        final StaticSelector ptMaxYSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.cur-max-y");
        final StaticSelector ptKeyFramesSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-pt.key-frames");

        final StaticSelector fMinSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-min");
        final StaticSelector fMaxSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-max");
        final StaticSelector fKeyFramesSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.key-frames");

        final Class<?> mvAttrPtType = defineBeanWithMethods(
                loader,
                ptMinXSel.ownerInternalName(),
                Map.of(
                        ptMinXSel.memberName(), ptMinXSel.descriptor(),
                        ptMaxXSel.memberName(), ptMaxXSel.descriptor(),
                        ptMinYSel.memberName(), ptMinYSel.descriptor(),
                        ptMaxYSel.memberName(), ptMaxYSel.descriptor(),
                        ptKeyFramesSel.memberName(), ptKeyFramesSel.descriptor()));
        final Class<?> mvAttrFType = defineBeanWithMethods(
                loader,
                fMinSel.ownerInternalName(),
                Map.of(
                        fMinSel.memberName(), fMinSel.descriptor(),
                        fMaxSel.memberName(), fMaxSel.descriptor(),
                        fKeyFramesSel.memberName(), fKeyFramesSel.descriptor()));
        final Class<?> visualStateType = defineBeanWithFields(
                loader,
                xyFieldSel.ownerInternalName(),
                List.of(xyFieldSel, scaleXFieldSel, scaleYFieldSel, rotateFieldSel, anchorXyFieldSel, shearFieldSel));
        final Class<?> visualHandlerType = defineBeanWithMethods(
                loader, snapshotSel.ownerInternalName(), Map.of(snapshotSel.memberName(), snapshotSel.descriptor()));
        final Class<?> visualTrackType = defineBeanWithMethods(
                loader,
                visualHandlerSel.ownerInternalName(),
                Map.of(visualHandlerSel.memberName(), visualHandlerSel.descriptor()));
        final Class<?> effectEditClass = defineUndoEditWithFields(
                loader,
                effectClassSel.ownerInternalName(),
                "Effect Settings",
                List.of(effectTrackSel, effectBeforeSel, effectAfterSel));

        final Object beforeScaleX = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(beforeScaleX, fMinSel.memberName() + "_val", 1.0);
        setField(beforeScaleX, fMaxSel.memberName() + "_val", 1.0);
        final Object beforeVisual = visualStateType.getDeclaredConstructor().newInstance();
        setField(beforeVisual, scaleXFieldSel.memberName(), beforeScaleX);

        final Object liveScaleX = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(liveScaleX, fMinSel.memberName() + "_val", 2.0);
        setField(liveScaleX, fMaxSel.memberName() + "_val", 2.0);
        final Object liveVisual = visualStateType.getDeclaredConstructor().newInstance();
        setField(liveVisual, scaleXFieldSel.memberName(), liveScaleX);

        final Object handler = visualHandlerType.getDeclaredConstructor().newInstance();
        setField(handler, snapshotSel.memberName() + "_val", liveVisual);
        final Object track = visualTrackType.getDeclaredConstructor().newInstance();
        setField(track, visualHandlerSel.memberName() + "_val", handler);

        final Object effectEdit = effectEditClass.getDeclaredConstructor().newInstance();
        setField(effectEdit, effectTrackSel.memberName(), track);
        setField(effectEdit, effectBeforeSel.memberName(), beforeVisual);

        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        final String expectedBeforeVisual = HistoryVocabulary.encodeValueToken(
                "MOVIE_EFFECT_VISUAL_SUMMARY", unknown, "1.0", unknown, unknown, unknown, unknown);
        final String expectedLiveVisual = HistoryVocabulary.encodeValueToken(
                "MOVIE_EFFECT_VISUAL_SUMMARY", unknown, "2.0", unknown, unknown, unknown, unknown);
        final SwingUndoDecoderRegistry.SwingDecodeResult effectTip =
                registry.decode(resolver, effectEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, effectTip.detail().detailLevel());
        assertFalse(effectTip.lazyPostStatePending());
        assertEquals(
                Optional.of("effectSettings"),
                effectTip.detail().changes().get(0).property());
        assertEquals(
                Optional.of(expectedBeforeVisual),
                effectTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedLiveVisual),
                effectTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult effectSnap =
                registry.decode(resolver, effectEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, effectSnap.detail().detailLevel());
        assertTrue(effectSnap.lazyPostStatePending());
        assertEquals(
                Optional.of("effectSettings"),
                effectSnap.detail().changes().get(0).property());
        assertEquals(
                Optional.of(expectedBeforeVisual),
                effectSnap.detail().changes().get(0).before());
        assertEquals(Optional.empty(), effectSnap.detail().changes().get(0).after());
        assertEquals(
                Optional.of("history.swing.movie-editor.effect-settings-partial"),
                effectSnap.detail().degradationCode());

        // Both-missing PARTIAL must not set lazyPostStatePending
        final Object emptyEffectEdit = effectEditClass.getDeclaredConstructor().newInstance();
        final SwingUndoDecoderRegistry.SwingDecodeResult emptyEffectSnap =
                registry.decode(resolver, emptyEffectEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, emptyEffectSnap.detail().detailLevel());
        assertFalse(emptyEffectSnap.lazyPostStatePending());

        // 2) decodeTextTrack (jp/noids/movie/ui/g/v$a)
        final StaticSelector textClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.class");
        final StaticSelector textTrackSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.track");
        final StaticSelector textBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.before");
        final StaticSelector textAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.after");
        final StaticSelector liveTextLayerSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_EDITOR_TEXT_TRACK_TEXT_LAYER_ALIAS);

        final StaticSelector tlTextSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.text");
        final StaticSelector tlFontSizeSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.font-size");
        final StaticSelector tlStrokeWidthSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.stroke-width");
        final StaticSelector tlAlignSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.text-align");
        final StaticSelector tlVerticalSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.vertical-line");
        final StaticSelector tlDrawColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.draw-color");
        final StaticSelector tlFillColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.text-layer.fill-color");

        defineBeanWithFields(loader, "jp/live2d/type_editor/LDColor", List.of());
        final Class<?> textLayerType = defineBeanWithMethods(
                loader,
                tlTextSel.ownerInternalName(),
                Map.of(
                        tlTextSel.memberName(), tlTextSel.descriptor(),
                        tlFontSizeSel.memberName(), tlFontSizeSel.descriptor(),
                        tlStrokeWidthSel.memberName(), tlStrokeWidthSel.descriptor(),
                        tlAlignSel.memberName(), tlAlignSel.descriptor(),
                        tlVerticalSel.memberName(), tlVerticalSel.descriptor(),
                        tlDrawColorSel.memberName(), tlDrawColorSel.descriptor(),
                        tlFillColorSel.memberName(), tlFillColorSel.descriptor()));
        final Class<?> textTrackType = defineBeanWithMethods(
                loader,
                liveTextLayerSel.ownerInternalName(),
                Map.of(liveTextLayerSel.memberName(), liveTextLayerSel.descriptor()));
        final Class<?> textEditClass = defineUndoEditWithFields(
                loader,
                textClassSel.ownerInternalName(),
                "Text Track Edit",
                List.of(textTrackSel, textBeforeSel, textAfterSel));

        final Object beforeText = textLayerType.getDeclaredConstructor().newInstance();
        setField(beforeText, tlTextSel.memberName() + "_val", "Old");
        setField(beforeText, tlFontSizeSel.memberName() + "_val", 18.0f);
        setField(beforeText, tlStrokeWidthSel.memberName() + "_val", 1.0f);
        setField(beforeText, tlAlignSel.memberName() + "_val", 0);
        setField(beforeText, tlVerticalSel.memberName() + "_val", false);

        final Object liveText = textLayerType.getDeclaredConstructor().newInstance();
        setField(liveText, tlTextSel.memberName() + "_val", "New");
        setField(liveText, tlFontSizeSel.memberName() + "_val", 24.0f);
        setField(liveText, tlStrokeWidthSel.memberName() + "_val", 1.5f);
        setField(liveText, tlAlignSel.memberName() + "_val", 1);
        setField(liveText, tlVerticalSel.memberName() + "_val", true);

        final Object textTrack = textTrackType.getDeclaredConstructor().newInstance();
        setField(textTrack, liveTextLayerSel.memberName() + "_val", liveText);

        final Object textEdit = textEditClass.getDeclaredConstructor().newInstance();
        setField(textEdit, textTrackSel.memberName(), textTrack);
        setField(textEdit, textBeforeSel.memberName(), beforeText);

        final String expectedBeforeText = HistoryVocabulary.encodeValueToken(
                "TEXT_LAYER_SUMMARY",
                "Old",
                "18.0",
                "1.0",
                "0",
                HistoryVocabulary.encodeBoolean(false),
                unknown,
                unknown);
        final String expectedLiveText = HistoryVocabulary.encodeValueToken(
                "TEXT_LAYER_SUMMARY",
                "New",
                "24.0",
                "1.5",
                "1",
                HistoryVocabulary.encodeBoolean(true),
                unknown,
                unknown);
        final SwingUndoDecoderRegistry.SwingDecodeResult textTip =
                registry.decode(resolver, textEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, textTip.detail().detailLevel());
        assertFalse(textTip.lazyPostStatePending());
        assertEquals(Optional.of("textLayer"), textTip.detail().changes().get(0).property());
        assertEquals(
                Optional.of(expectedBeforeText),
                textTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedLiveText), textTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult textSnap =
                registry.decode(resolver, textEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, textSnap.detail().detailLevel());
        assertTrue(textSnap.lazyPostStatePending());
        assertEquals(
                Optional.of("textLayer"), textSnap.detail().changes().get(0).property());
        assertEquals(
                Optional.of(expectedBeforeText),
                textSnap.detail().changes().get(0).before());
        assertEquals(Optional.empty(), textSnap.detail().changes().get(0).after());
        assertEquals(
                Optional.of("history.swing.movie-editor.text-partial"),
                textSnap.detail().degradationCode());
    }

    @Test
    void coreStateLazyPostStateFormatsCoreStateFamiliesInTipAndSnapshotContexts() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector stateClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.class");
        final StaticSelector stateTargetSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.target");
        final StaticSelector stateBeforeSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.before");
        final StaticSelector stateAfterSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.after");
        final String coreIfaceName = stateTargetSel
                .descriptor()
                .substring(1, stateTargetSel.descriptor().length() - 1);
        defineInterface(loader, coreIfaceName);
        final Class<?> stateEditClass = defineUndoEditWithFields(
                loader,
                stateClassSel.ownerInternalName(),
                "Core State",
                List.of(stateTargetSel, stateBeforeSel, stateAfterSel));

        final StaticSelector idValueSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
        final Class<?> baseIdType = defineBeanWithFields(loader, idValueSel.ownerInternalName(), List.of(idValueSel));

        // 1) IDrawData in ADD_EDIT_TIP (after falls back to live target) vs SNAPSHOT_PROJECTION (lazy pending)
        final StaticSelector ddIdSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data.draw-data-id");
        final StaticSelector ddOrderSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data.draw-order");
        final StaticSelector ddBaseSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.draw-data.target-base-data-id");
        final String ddIdInternal = ddIdSel.descriptor()
                .substring(
                        ddIdSel.descriptor().indexOf(')') + 2,
                        ddIdSel.descriptor().length() - 1);
        final String ddBaseInternal = ddBaseSel
                .descriptor()
                .substring(
                        ddBaseSel.descriptor().indexOf(')') + 2,
                        ddBaseSel.descriptor().length() - 1);
        final Class<?> ddIdType =
                defineSubclassBean(loader, ddIdInternal, baseIdType.getName().replace('.', '/'));
        final Class<?> ddBaseType =
                defineSubclassBean(loader, ddBaseInternal, baseIdType.getName().replace('.', '/'));
        defineInterfaceWithMethods(
                loader,
                ddIdSel.ownerInternalName(),
                Map.of(
                        ddIdSel.memberName(),
                        ddIdSel.descriptor(),
                        ddOrderSel.memberName(),
                        ddOrderSel.descriptor(),
                        ddBaseSel.memberName(),
                        ddBaseSel.descriptor()));
        final Class<?> drawDataImpl = defineBeanImplementingWithMethods(
                loader,
                "dev/turboism/test/LazyDrawDataStub",
                new String[] {ddIdSel.ownerInternalName(), coreIfaceName},
                Map.of(
                        ddIdSel.memberName(),
                        ddIdSel.descriptor(),
                        ddOrderSel.memberName(),
                        ddOrderSel.descriptor(),
                        ddBaseSel.memberName(),
                        ddBaseSel.descriptor()));
        final Object ddBefore = drawDataImpl.getDeclaredConstructor().newInstance();
        setField(ddBefore, ddIdSel.memberName() + "_val", newHostId(ddIdType, idValueSel.memberName(), "ArtMesh_Eye"));
        setField(ddBefore, ddOrderSel.memberName() + "_val", 300);
        setField(ddBefore, ddBaseSel.memberName() + "_val", newHostId(ddBaseType, idValueSel.memberName(), "Def_Head"));
        final Object ddLive = drawDataImpl.getDeclaredConstructor().newInstance();
        setField(ddLive, ddIdSel.memberName() + "_val", newHostId(ddIdType, idValueSel.memberName(), "ArtMesh_Eye"));
        setField(ddLive, ddOrderSel.memberName() + "_val", 520);
        setField(ddLive, ddBaseSel.memberName() + "_val", newHostId(ddBaseType, idValueSel.memberName(), "Def_Head"));
        final Object ddEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(ddEdit, stateTargetSel.memberName(), ddLive);
        setField(ddEdit, stateBeforeSel.memberName(), ddBefore);

        final String expectedDdBefore =
                HistoryVocabulary.encodeValueToken("DRAW_DATA_SUMMARY", "ArtMesh_Eye", "300", "Def_Head");
        final String expectedDdLive =
                HistoryVocabulary.encodeValueToken("DRAW_DATA_SUMMARY", "ArtMesh_Eye", "520", "Def_Head");
        final SwingUndoDecoderRegistry.SwingDecodeResult ddTip =
                registry.decode(resolver, ddEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, ddTip.detail().detailLevel());
        assertFalse(ddTip.lazyPostStatePending());
        assertEquals(
                Optional.of(expectedDdLive), ddTip.detail().targets().get(0).id());
        assertEquals(
                Optional.of(expectedDdBefore), ddTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(expectedDdLive), ddTip.detail().changes().get(0).after());

        final SwingUndoDecoderRegistry.SwingDecodeResult ddSnap =
                registry.decode(resolver, ddEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, ddSnap.detail().detailLevel());
        assertTrue(ddSnap.lazyPostStatePending());
        assertEquals(
                Optional.of(expectedDdLive), ddSnap.detail().targets().get(0).id());
        assertEquals(
                Optional.of(expectedDdBefore), ddSnap.detail().changes().get(0).before());
        assertEquals(Optional.empty(), ddSnap.detail().changes().get(0).after());

        // 2) IMvAttr, IMvTrack, and BasicMorph under ADD_EDIT_TIP
        final StaticSelector attrIdSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.id");
        final StaticSelector attrNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.name");
        final StaticSelector attrKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.key-frames");
        final String attrIdInternal = attrIdSel
                .descriptor()
                .substring(
                        attrIdSel.descriptor().indexOf(')') + 2,
                        attrIdSel.descriptor().length() - 1);
        final Class<?> attrIdType =
                defineSubclassBean(loader, attrIdInternal, baseIdType.getName().replace('.', '/'));
        final Class<?> attrImpl = defineBeanImplementingWithMethods(
                loader,
                attrIdSel.ownerInternalName(),
                new String[] {coreIfaceName},
                Map.of(
                        attrIdSel.memberName(),
                        attrIdSel.descriptor(),
                        attrNameSel.memberName(),
                        attrNameSel.descriptor(),
                        attrKeysSel.memberName(),
                        attrKeysSel.descriptor()));
        final Object attrBefore = attrImpl.getDeclaredConstructor().newInstance();
        setField(attrBefore, attrIdSel.memberName() + "_val", newHostId(attrIdType, idValueSel.memberName(), "Attr_1"));
        setField(attrBefore, attrNameSel.memberName() + "_val", "Alpha");
        setField(attrBefore, attrKeysSel.memberName() + "_val", new int[] {0});
        final Object attrLive = attrImpl.getDeclaredConstructor().newInstance();
        setField(attrLive, attrIdSel.memberName() + "_val", newHostId(attrIdType, idValueSel.memberName(), "Attr_1"));
        setField(attrLive, attrNameSel.memberName() + "_val", "Alpha");
        setField(attrLive, attrKeysSel.memberName() + "_val", new int[] {0, 10, 20});
        final Object attrEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(attrEdit, stateTargetSel.memberName(), attrLive);
        setField(attrEdit, stateBeforeSel.memberName(), attrBefore);
        final SwingUndoDecoderRegistry.SwingDecodeResult attrTip =
                registry.decode(resolver, attrEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, attrTip.detail().detailLevel());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Alpha", "Attr_1", "1")),
                attrTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_ATTR_SUMMARY", "Alpha", "Attr_1", "3")),
                attrTip.detail().changes().get(0).after());

        final StaticSelector trackIdSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.id");
        final StaticSelector trackNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.name");
        final StaticSelector trackStartSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.start");
        final StaticSelector trackDurationSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-track.duration");
        final String trackIdInternal = trackIdSel
                .descriptor()
                .substring(
                        trackIdSel.descriptor().indexOf(')') + 2,
                        trackIdSel.descriptor().length() - 1);
        final Class<?> trackIdType =
                defineSubclassBean(loader, trackIdInternal, baseIdType.getName().replace('.', '/'));
        final Class<?> trackImpl = defineBeanImplementingWithMethods(
                loader,
                trackIdSel.ownerInternalName(),
                new String[] {coreIfaceName},
                Map.of(
                        trackIdSel.memberName(),
                        trackIdSel.descriptor(),
                        trackNameSel.memberName(),
                        trackNameSel.descriptor(),
                        trackStartSel.memberName(),
                        trackStartSel.descriptor(),
                        trackDurationSel.memberName(),
                        trackDurationSel.descriptor()));
        final Object trackBefore = trackImpl.getDeclaredConstructor().newInstance();
        setField(
                trackBefore,
                trackIdSel.memberName() + "_val",
                newHostId(trackIdType, idValueSel.memberName(), "Track_2"));
        setField(trackBefore, trackNameSel.memberName() + "_val", "Audio");
        setField(trackBefore, trackStartSel.memberName() + "_val", 0);
        setField(trackBefore, trackDurationSel.memberName() + "_val", 120);
        final Object trackLive = trackImpl.getDeclaredConstructor().newInstance();
        setField(
                trackLive,
                trackIdSel.memberName() + "_val",
                newHostId(trackIdType, idValueSel.memberName(), "Track_2"));
        setField(trackLive, trackNameSel.memberName() + "_val", "Audio");
        setField(trackLive, trackStartSel.memberName() + "_val", 15);
        setField(trackLive, trackDurationSel.memberName() + "_val", 120);
        final Object trackEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(trackEdit, stateTargetSel.memberName(), trackLive);
        setField(trackEdit, stateBeforeSel.memberName(), trackBefore);
        final SwingUndoDecoderRegistry.SwingDecodeResult trackTip =
                registry.decode(resolver, trackEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, trackTip.detail().detailLevel());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_TRACK_SUMMARY", "Audio", "Track_2", "0", "120")),
                trackTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("MV_TRACK_SUMMARY", "Audio", "Track_2", "15", "120")),
                trackTip.detail().changes().get(0).after());

        final StaticSelector morphPointsSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.basic-morph.point-count");
        final Class<?> morphImpl = defineBeanImplementingWithMethods(
                loader,
                morphPointsSel.ownerInternalName(),
                new String[] {coreIfaceName},
                Map.of(morphPointsSel.memberName(), morphPointsSel.descriptor()));
        final Object morphBefore = morphImpl.getDeclaredConstructor().newInstance();
        setField(morphBefore, morphPointsSel.memberName() + "_val", 8);
        final Object morphLive = morphImpl.getDeclaredConstructor().newInstance();
        setField(morphLive, morphPointsSel.memberName() + "_val", 14);
        final Object morphEdit = stateEditClass.getDeclaredConstructor().newInstance();
        setField(morphEdit, stateTargetSel.memberName(), morphLive);
        setField(morphEdit, stateBeforeSel.memberName(), morphBefore);
        final SwingUndoDecoderRegistry.SwingDecodeResult morphTip =
                registry.decode(resolver, morphEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, morphTip.detail().detailLevel());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("BASIC_MORPH_SUMMARY", "8")),
                morphTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("BASIC_MORPH_SUMMARY", "14")),
                morphTip.detail().changes().get(0).after());
    }

    @Test
    void compoundEditSuppressesEarlierSameTargetWriterAndPreservesNonOverlappingAndNestedLastWriters()
            throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        final StaticSelector compoundClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS);
        final StaticSelector compoundEditsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS);
        final StaticSelector startClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS);
        final StaticSelector startTrackSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS);
        final StaticSelector startBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS);
        final StaticSelector startAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS);
        final StaticSelector startMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS);

        final Class<?> trackType = defineBeanWithMethods(
                loader, startMethodSel.ownerInternalName(), Map.of(startMethodSel.memberName(), "()I"));
        final Object trackA = trackType.getDeclaredConstructor().newInstance();
        setField(trackA, startMethodSel.memberName() + "_val", 90);
        final Object trackB = trackType.getDeclaredConstructor().newInstance();
        setField(trackB, startMethodSel.memberName() + "_val", 120);

        final Class<?> compoundClass = defineUndoEditWithFields(
                loader, compoundClassSel.ownerInternalName(), "Compound", List.of(compoundEditsSel));
        final Class<?> startEditClass = defineUndoEditWithFields(
                loader,
                startClassSel.ownerInternalName(),
                "Start",
                List.of(startTrackSel, startBeforeSel, startAfterSel));

        // 1) Same target twice in one compound edit: earlier writer suppressed, last writer FULL
        final Object sameA1 = startEditClass.getDeclaredConstructor().newInstance();
        setField(sameA1, startTrackSel.memberName(), trackA);
        setField(sameA1, startBeforeSel.memberName(), 10);
        final Object sameA2 = startEditClass.getDeclaredConstructor().newInstance();
        setField(sameA2, startTrackSel.memberName(), trackA);
        setField(sameA2, startBeforeSel.memberName(), 40);

        final Object sameTargetCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(sameTargetCompound, compoundEditsSel.memberName(), new java.util.ArrayList<>(List.of(sameA1, sameA2)));

        final SwingUndoDecoderRegistry.SwingDecodeResult sameTargetResult =
                registry.decode(resolver, sameTargetCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, sameTargetResult.detail().detailLevel());
        assertTrue(sameTargetResult.lazyPostStatePending());
        final var sameChildren = sameTargetResult.detail().group().orElseThrow().children();
        assertEquals(2, sameChildren.size());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, sameChildren.get(0).detailLevel());
        assertEquals(Optional.of("10"), sameChildren.get(0).changes().get(0).before());
        assertEquals(Optional.empty(), sameChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, sameChildren.get(1).detailLevel());
        assertEquals(Optional.of("40"), sameChildren.get(1).changes().get(0).before());
        assertEquals(Optional.of("90"), sameChildren.get(1).changes().get(0).after());

        // 2) Distinct targets in one compound edit: both stay FULL at ADD_EDIT_TIP
        final Object distinctA = startEditClass.getDeclaredConstructor().newInstance();
        setField(distinctA, startTrackSel.memberName(), trackA);
        setField(distinctA, startBeforeSel.memberName(), 15);
        final Object distinctB = startEditClass.getDeclaredConstructor().newInstance();
        setField(distinctB, startTrackSel.memberName(), trackB);
        setField(distinctB, startBeforeSel.memberName(), 25);

        final Object distinctCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(
                distinctCompound,
                compoundEditsSel.memberName(),
                new java.util.ArrayList<>(List.of(distinctA, distinctB)));

        final SwingUndoDecoderRegistry.SwingDecodeResult distinctResult =
                registry.decode(resolver, distinctCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, distinctResult.detail().detailLevel());
        assertFalse(distinctResult.lazyPostStatePending());
        final var distinctChildren =
                distinctResult.detail().group().orElseThrow().children();
        assertEquals(2, distinctChildren.size());
        assertEquals(HistoryAction.DetailLevel.FULL, distinctChildren.get(0).detailLevel());
        assertEquals(Optional.of("90"), distinctChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, distinctChildren.get(1).detailLevel());
        assertEquals(
                Optional.of("120"), distinctChildren.get(1).changes().get(0).after());

        // 3) Nested compound edit: cross-level last-writer isolation
        // Outer: [outerA1(trackA), Inner([innerA2(trackA), innerB1(trackB)]), outerB2(trackB)]
        final Object outerA1 = startEditClass.getDeclaredConstructor().newInstance();
        setField(outerA1, startTrackSel.memberName(), trackA);
        setField(outerA1, startBeforeSel.memberName(), 5);
        final Object innerA2 = startEditClass.getDeclaredConstructor().newInstance();
        setField(innerA2, startTrackSel.memberName(), trackA);
        setField(innerA2, startBeforeSel.memberName(), 35);
        final Object innerB1 = startEditClass.getDeclaredConstructor().newInstance();
        setField(innerB1, startTrackSel.memberName(), trackB);
        setField(innerB1, startBeforeSel.memberName(), 50);
        final Object outerB2 = startEditClass.getDeclaredConstructor().newInstance();
        setField(outerB2, startTrackSel.memberName(), trackB);
        setField(outerB2, startBeforeSel.memberName(), 80);

        final Object innerCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(innerCompound, compoundEditsSel.memberName(), new java.util.ArrayList<>(List.of(innerA2, innerB1)));
        final Object outerCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(
                outerCompound,
                compoundEditsSel.memberName(),
                new java.util.ArrayList<>(List.of(outerA1, innerCompound, outerB2)));

        final SwingUndoDecoderRegistry.SwingDecodeResult nestedResult =
                registry.decode(resolver, outerCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nestedResult.detail().detailLevel());
        assertTrue(nestedResult.lazyPostStatePending());
        final var outerChildren = nestedResult.detail().group().orElseThrow().children();
        assertEquals(3, outerChildren.size());
        // outerA1 is superseded by innerA2 -> PARTIAL
        assertEquals(HistoryAction.DetailLevel.PARTIAL, outerChildren.get(0).detailLevel());
        assertEquals(Optional.empty(), outerChildren.get(0).changes().get(0).after());
        // innerCompound: innerA2 is last writer of trackA -> FULL; innerB1 is superseded by outerB2 -> PARTIAL
        final var innerChildren = outerChildren.get(1).group().orElseThrow().children();
        assertEquals(2, innerChildren.size());
        assertEquals(HistoryAction.DetailLevel.FULL, innerChildren.get(0).detailLevel());
        assertEquals(Optional.of("90"), innerChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, innerChildren.get(1).detailLevel());
        assertEquals(Optional.empty(), innerChildren.get(1).changes().get(0).after());
        // outerB2 is last writer of trackB -> FULL
        assertEquals(HistoryAction.DetailLevel.FULL, outerChildren.get(2).detailLevel());
        assertEquals(Optional.of("120"), outerChildren.get(2).changes().get(0).after());
    }

    @Test
    void tableBatchEditIsolatesCompositeTableCellKeys() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        final StaticSelector batchClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.class");
        final StaticSelector batchEditsSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.edits");
        final StaticSelector cellClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class");
        final StaticSelector cellRowSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row");
        final StaticSelector cellColSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column");
        final StaticSelector cellBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before");
        final StaticSelector cellAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after");
        final StaticSelector cellTableSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SWING_UI_CELL_EDIT_TABLE_ALIAS);

        final Class<?> tableClass = defineJTableSubclass(loader, cellTableSel.descriptor());
        final Class<?> batchClass = defineUndoEditWithFields(
                loader, batchClassSel.ownerInternalName(), "Table Batch", List.of(batchEditsSel));
        final Class<?> cellEditClass = defineUndoEditWithFields(
                loader,
                cellClassSel.ownerInternalName(),
                "Table Cell",
                List.of(cellRowSel, cellColSel, cellBeforeSel, cellAfterSel, cellTableSel));

        final JTable table = (JTable) tableClass.getDeclaredConstructor().newInstance();
        table.setModel(new DefaultTableModel(new Object[][] {{"final00", "final01"}}, new Object[] {"C0", "C1"}));

        // 1) Distinct cells (0,0) and (0,1) on the same table -> both FULL
        final Object cell00 = cellEditClass.getDeclaredConstructor().newInstance();
        setField(cell00, cellTableSel.memberName(), table);
        setField(cell00, cellRowSel.memberName(), 0);
        setField(cell00, cellColSel.memberName(), 0);
        setField(cell00, cellBeforeSel.memberName(), "before00");

        final Object cell01 = cellEditClass.getDeclaredConstructor().newInstance();
        setField(cell01, cellTableSel.memberName(), table);
        setField(cell01, cellRowSel.memberName(), 0);
        setField(cell01, cellColSel.memberName(), 1);
        setField(cell01, cellBeforeSel.memberName(), "before01");

        final Object distinctBatch = batchClass.getDeclaredConstructor().newInstance();
        setField(distinctBatch, batchEditsSel.memberName(), new java.util.ArrayList<>(List.of(cell00, cell01)));

        final SwingUndoDecoderRegistry.SwingDecodeResult distinctResult =
                registry.decode(resolver, distinctBatch, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, distinctResult.detail().detailLevel());
        assertFalse(distinctResult.lazyPostStatePending());
        final var distinctChildren =
                distinctResult.detail().group().orElseThrow().children();
        assertEquals(2, distinctChildren.size());
        assertEquals(
                Optional.of("final00"), distinctChildren.get(0).changes().get(0).after());
        assertEquals(
                Optional.of("final01"), distinctChildren.get(1).changes().get(0).after());

        // 2) Same cell (0,0) written twice -> earlier cell edit suppressed, later cell edit FULL
        final Object cell00First = cellEditClass.getDeclaredConstructor().newInstance();
        setField(cell00First, cellTableSel.memberName(), table);
        setField(cell00First, cellRowSel.memberName(), 0);
        setField(cell00First, cellColSel.memberName(), 0);
        setField(cell00First, cellBeforeSel.memberName(), "v0");

        final Object cell00Second = cellEditClass.getDeclaredConstructor().newInstance();
        setField(cell00Second, cellTableSel.memberName(), table);
        setField(cell00Second, cellRowSel.memberName(), 0);
        setField(cell00Second, cellColSel.memberName(), 0);
        setField(cell00Second, cellBeforeSel.memberName(), "v1");

        final Object overlapBatch = batchClass.getDeclaredConstructor().newInstance();
        setField(
                overlapBatch,
                batchEditsSel.memberName(),
                new java.util.ArrayList<>(List.of(cell00First, cell00Second)));

        final SwingUndoDecoderRegistry.SwingDecodeResult overlapResult =
                registry.decode(resolver, overlapBatch, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, overlapResult.detail().detailLevel());
        assertTrue(overlapResult.lazyPostStatePending());
        final var overlapChildren = overlapResult.detail().group().orElseThrow().children();
        assertEquals(2, overlapChildren.size());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, overlapChildren.get(0).detailLevel());
        assertEquals(Optional.of("v0"), overlapChildren.get(0).changes().get(0).before());
        assertEquals(Optional.empty(), overlapChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, overlapChildren.get(1).detailLevel());
        assertEquals(Optional.of("v1"), overlapChildren.get(1).changes().get(0).before());
        assertEquals(
                Optional.of("final00"), overlapChildren.get(1).changes().get(0).after());
    }

    @Test
    void compoundEditTruncationNullCycleAndUnknownChildActAsLiveReadBarriers() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        final StaticSelector compoundClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS);
        final StaticSelector compoundEditsSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS);
        final StaticSelector startClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_CLASS_ALIAS);
        final StaticSelector startTrackSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_TRACK_ALIAS);
        final StaticSelector startBeforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_BEFORE_ALIAS);
        final StaticSelector startAfterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_START_EDIT_AFTER_ALIAS);
        final StaticSelector startMethodSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_TRACK_START_METHOD_ALIAS);

        final Class<?> trackType = defineBeanWithMethods(
                loader, startMethodSel.ownerInternalName(), Map.of(startMethodSel.memberName(), "()I"));
        final Class<?> compoundClass = defineUndoEditWithFields(
                loader, compoundClassSel.ownerInternalName(), "Compound", List.of(compoundEditsSel));
        final Class<?> startEditClass = defineUndoEditWithFields(
                loader,
                startClassSel.ownerInternalName(),
                "Start",
                List.of(startTrackSel, startBeforeSel, startAfterSel));

        // 1) Truncation (total > MAX_CHILDREN = 64): every projected writer must suppress live read
        final java.util.ArrayList<Object> truncatedChildren = new java.util.ArrayList<>();
        for (int i = 0; i < SwingUndoDecoderRegistry.MAX_CHILDREN + 1; i++) {
            final Object track = trackType.getDeclaredConstructor().newInstance();
            setField(track, startMethodSel.memberName() + "_val", 100 + i);
            final Object edit = startEditClass.getDeclaredConstructor().newInstance();
            setField(edit, startTrackSel.memberName(), track);
            setField(edit, startBeforeSel.memberName(), i);
            truncatedChildren.add(edit);
        }
        final Object truncatedCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(truncatedCompound, compoundEditsSel.memberName(), truncatedChildren);

        final SwingUndoDecoderRegistry.SwingDecodeResult truncatedResult =
                registry.decode(resolver, truncatedCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, truncatedResult.detail().detailLevel());
        assertTrue(truncatedResult.lazyPostStatePending());
        assertTrue(truncatedResult.detail().group().orElseThrow().truncated());
        for (final var child : truncatedResult.detail().group().orElseThrow().children()) {
            assertEquals(HistoryAction.DetailLevel.PARTIAL, child.detailLevel());
            assertEquals(Optional.empty(), child.changes().get(0).after());
        }

        // 2) Unknown Tier-1 child barrier: writer before unknown is suppressed, writer after unknown stays FULL
        final Object trackBefore = trackType.getDeclaredConstructor().newInstance();
        setField(trackBefore, startMethodSel.memberName() + "_val", 55);
        final Object editBeforeUnknown = startEditClass.getDeclaredConstructor().newInstance();
        setField(editBeforeUnknown, startTrackSel.memberName(), trackBefore);
        setField(editBeforeUnknown, startBeforeSel.memberName(), 10);

        final UndoableEdit unknownChild = new AbstractUndoableEdit();

        final Object trackAfter = trackType.getDeclaredConstructor().newInstance();
        setField(trackAfter, startMethodSel.memberName() + "_val", 77);
        final Object editAfterUnknown = startEditClass.getDeclaredConstructor().newInstance();
        setField(editAfterUnknown, startTrackSel.memberName(), trackAfter);
        setField(editAfterUnknown, startBeforeSel.memberName(), 20);

        final Object unknownBarrierCompound =
                compoundClass.getDeclaredConstructor().newInstance();
        setField(
                unknownBarrierCompound,
                compoundEditsSel.memberName(),
                new java.util.ArrayList<>(List.of(editBeforeUnknown, unknownChild, editAfterUnknown)));

        final SwingUndoDecoderRegistry.SwingDecodeResult unknownBarrierResult =
                registry.decode(resolver, unknownBarrierCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, unknownBarrierResult.detail().detailLevel());
        assertTrue(unknownBarrierResult.lazyPostStatePending());
        final var barrierChildren =
                unknownBarrierResult.detail().group().orElseThrow().children();
        assertEquals(3, barrierChildren.size());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, barrierChildren.get(0).detailLevel());
        assertEquals(Optional.empty(), barrierChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, barrierChildren.get(2).detailLevel());
        assertEquals(Optional.of("77"), barrierChildren.get(2).changes().get(0).after());

        // 3) Null child makes scan incomplete -> all writers suppressed
        final java.util.ArrayList<Object> withNull = new java.util.ArrayList<>();
        withNull.add(editAfterUnknown);
        withNull.add(null);
        final Object nullCompound = compoundClass.getDeclaredConstructor().newInstance();
        setField(nullCompound, compoundEditsSel.memberName(), withNull);

        final SwingUndoDecoderRegistry.SwingDecodeResult nullResult =
                registry.decode(resolver, nullCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullResult.detail().detailLevel());
        assertTrue(nullResult.lazyPostStatePending());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                nullResult.detail().group().orElseThrow().children().get(0).detailLevel());
        assertEquals(
                Optional.empty(),
                nullResult
                        .detail()
                        .group()
                        .orElseThrow()
                        .children()
                        .get(0)
                        .changes()
                        .get(0)
                        .after());

        // 4) Cyclic reference makes scan incomplete -> all writers suppressed
        final Object cyclicCompound = compoundClass.getDeclaredConstructor().newInstance();
        final java.util.ArrayList<Object> cyclicList = new java.util.ArrayList<>();
        cyclicList.add(editAfterUnknown);
        cyclicList.add(cyclicCompound);
        setField(cyclicCompound, compoundEditsSel.memberName(), cyclicList);

        final SwingUndoDecoderRegistry.SwingDecodeResult cyclicResult =
                registry.decode(resolver, cyclicCompound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, cyclicResult.detail().detailLevel());
        assertTrue(cyclicResult.lazyPostStatePending());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                cyclicResult.detail().group().orElseThrow().children().get(0).detailLevel());
        assertEquals(
                Optional.empty(),
                cyclicResult
                        .detail()
                        .group()
                        .orElseThrow()
                        .children()
                        .get(0)
                        .changes()
                        .get(0)
                        .after());
    }

    @Test
    void movieAttrEditResolvesLazyPostStateWithMvAttrSummaries() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();

        final StaticSelector editClassSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_CLASS_ALIAS);
        final StaticSelector targetSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_TARGET_ALIAS);
        final StaticSelector beforeSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_BEFORE_ALIAS);
        final StaticSelector afterSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.MOVIE_ATTR_EDIT_AFTER_ALIAS);
        final StaticSelector idValueSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.SUMMARY_ID_VALUE_ALIAS);
        final StaticSelector attrIdSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.id");
        final StaticSelector attrNameSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.name");
        final StaticSelector attrKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr.key-frames");
        final StaticSelector fMinSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-min");
        final StaticSelector fMaxSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-max");
        final StaticSelector fKeysSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.key-frames");

        final Class<?> baseIdType = defineBeanWithFields(loader, idValueSel.ownerInternalName(), List.of(idValueSel));
        final String attrIdInternal = attrIdSel
                .descriptor()
                .substring(
                        attrIdSel.descriptor().indexOf(')') + 2,
                        attrIdSel.descriptor().length() - 1);
        final Class<?> attrIdType =
                defineSubclassBean(loader, attrIdInternal, baseIdType.getName().replace('.', '/'));

        defineBeanWithMethods(
                loader,
                attrIdSel.ownerInternalName(),
                Map.of(
                        attrIdSel.memberName(),
                        attrIdSel.descriptor(),
                        attrNameSel.memberName(),
                        attrNameSel.descriptor(),
                        attrKeysSel.memberName(),
                        attrKeysSel.descriptor()));

        final Class<?> mvAttrFType = defineSubclassBeanWithMethods(
                loader,
                fMinSel.ownerInternalName(),
                attrIdSel.ownerInternalName(),
                Map.of(
                        fMinSel.memberName(),
                        fMinSel.descriptor(),
                        fMaxSel.memberName(),
                        fMaxSel.descriptor(),
                        fKeysSel.memberName(),
                        fKeysSel.descriptor()));

        final Class<?> editClass = defineUndoEditWithFields(
                loader, editClassSel.ownerInternalName(), "Edit Attr", List.of(targetSel, beforeSel, afterSel));

        final Object beforeAttr = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(beforeAttr, attrIdSel.memberName() + "_val", newHostId(attrIdType, idValueSel.memberName(), "Attr_1"));
        setField(beforeAttr, attrNameSel.memberName() + "_val", "Opacity");
        setField(beforeAttr, fMinSel.memberName() + "_val", 0.0d);
        setField(beforeAttr, fMaxSel.memberName() + "_val", 0.5d);
        setField(beforeAttr, fKeysSel.memberName() + "_val", new int[] {0, 15});

        final Object liveAttr = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(liveAttr, attrIdSel.memberName() + "_val", newHostId(attrIdType, idValueSel.memberName(), "Attr_1"));
        setField(liveAttr, attrNameSel.memberName() + "_val", "Opacity");
        setField(liveAttr, fMinSel.memberName() + "_val", 0.5d);
        setField(liveAttr, fMaxSel.memberName() + "_val", 1.0d);
        setField(liveAttr, fKeysSel.memberName() + "_val", new int[] {0, 15, 30});

        final Object edit = editClass.getDeclaredConstructor().newInstance();
        setField(edit, targetSel.memberName(), liveAttr);
        setField(edit, beforeSel.memberName(), beforeAttr);
        // after field remains null until first undo()

        // 1) ADD_EDIT_TIP resolves live targetObj -> FULL with distinct summaries and preserved attrTarget
        final SwingUndoDecoderRegistry.SwingDecodeResult tipResult =
                registry.decode(resolver, edit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertTrue(tipResult.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, tipResult.detail().detailLevel());
        assertFalse(tipResult.lazyPostStatePending());
        assertEquals(Optional.empty(), tipResult.detail().degradationCode());
        assertEquals("MOVIE_ATTR", tipResult.detail().targets().get(0).type());
        assertEquals(Optional.of("Attr_1"), tipResult.detail().targets().get(0).id());
        assertEquals(Optional.of("Opacity"), tipResult.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("0.0..0.5 [2]"), tipResult.detail().changes().get(0).before());
        assertEquals(
                Optional.of("0.5..1.0 [3]"), tipResult.detail().changes().get(0).after());

        // 2) SNAPSHOT_PROJECTION pre-undo -> PARTIAL, lazyPostStatePending=true, after empty
        final SwingUndoDecoderRegistry.SwingDecodeResult preUndoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertTrue(preUndoSnapshot.tier2());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, preUndoSnapshot.detail().detailLevel());
        assertTrue(preUndoSnapshot.lazyPostStatePending());
        assertEquals(
                Optional.of("history.swing.movie.attr-partial"),
                preUndoSnapshot.detail().degradationCode());
        assertEquals(
                Optional.of("Attr_1"), preUndoSnapshot.detail().targets().get(0).id());
        assertEquals(
                Optional.of("Opacity"),
                preUndoSnapshot.detail().targets().get(0).displayName());
        assertEquals(
                Optional.of("0.0..0.5 [2]"),
                preUndoSnapshot.detail().changes().get(0).before());
        assertEquals(Optional.empty(), preUndoSnapshot.detail().changes().get(0).after());

        // 3) Post-undo populates afterObj -> FULL in SNAPSHOT_PROJECTION
        setField(edit, afterSel.memberName(), liveAttr);
        ((UndoableEdit) edit).undo();

        final SwingUndoDecoderRegistry.SwingDecodeResult postUndoSnapshot =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertTrue(postUndoSnapshot.tier2());
        assertEquals(HistoryAction.DetailLevel.FULL, postUndoSnapshot.detail().detailLevel());
        assertFalse(postUndoSnapshot.lazyPostStatePending());
        assertEquals(Optional.empty(), postUndoSnapshot.detail().degradationCode());
        assertEquals(
                Optional.of("0.5..1.0 [3]"),
                postUndoSnapshot.detail().changes().get(0).after());
    }

    private static Class<?> defineSubclassBeanWithMethods(
            final DynamicClassLoader loader,
            final String internalName,
            final String superInternalName,
            final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternalName, null);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            final String methodName = entry.getKey();
            final String desc = entry.getValue();
            final String retDesc = desc.substring(desc.indexOf(')') + 1);
            cw.visitField(Opcodes.ACC_PUBLIC, methodName + "_val", retDesc, null, null)
                    .visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, methodName + "_val", retDesc);
            if ("I".equals(retDesc) || "Z".equals(retDesc)) {
                mv.visitInsn(Opcodes.IRETURN);
            } else if ("F".equals(retDesc)) {
                mv.visitInsn(Opcodes.FRETURN);
            } else if ("D".equals(retDesc)) {
                mv.visitInsn(Opcodes.DRETURN);
            } else {
                mv.visitInsn(Opcodes.ARETURN);
            }
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternalName, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Object newHostId(final Class<?> idType, final String fieldName, final String value)
            throws Exception {
        final Object instance = idType.getDeclaredConstructor().newInstance();
        setField(instance, fieldName, value);
        return instance;
    }

    private static Class<?> defineInterfaceWithMethods(
            final DynamicClassLoader loader, final String internalName, final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                internalName,
                null,
                "java/lang/Object",
                null);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, entry.getKey(), entry.getValue(), null, null)
                    .visitEnd();
        }
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineBeanImplementingWithMethods(
            final DynamicClassLoader loader,
            final String internalName,
            final String[] interfaces,
            final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC,
                internalName,
                null,
                "java/lang/Object",
                interfaces.length == 0 ? null : interfaces);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            final String methodName = entry.getKey();
            final String desc = entry.getValue();
            final String retDesc = desc.substring(desc.indexOf(')') + 1);
            cw.visitField(Opcodes.ACC_PUBLIC, methodName + "_val", retDesc, null, null)
                    .visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, methodName + "_val", retDesc);
            if ("I".equals(retDesc) || "Z".equals(retDesc)) {
                mv.visitInsn(Opcodes.IRETURN);
            } else if ("F".equals(retDesc)) {
                mv.visitInsn(Opcodes.FRETURN);
            } else if ("D".equals(retDesc)) {
                mv.visitInsn(Opcodes.DRETURN);
            } else {
                mv.visitInsn(Opcodes.ARETURN);
            }
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineSubclassBean(
            final DynamicClassLoader loader, final String internalName, final String superInternalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superInternalName, null);
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superInternalName, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineAffineTransformSubclass(final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        final String superName = AffineTransform.class.getName().replace('.', '/');
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, null);
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineInterface(final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                internalName,
                null,
                "java/lang/Object",
                null);
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineCharSequenceBeanImplementing(
            final DynamicClassLoader loader, final String internalName, final String extraInterface) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", new String[] {
            "java/lang/CharSequence", extraInterface
        });
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "text", "Ljava/lang/String;", null, null)
                .visitEnd();
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.ALOAD, 1);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, internalName, "text", "Ljava/lang/String;");
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor len = cw.visitMethod(Opcodes.ACC_PUBLIC, "length", "()I", null, null);
        len.visitCode();
        len.visitVarInsn(Opcodes.ALOAD, 0);
        len.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        len.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
        len.visitInsn(Opcodes.IRETURN);
        len.visitMaxs(0, 0);
        len.visitEnd();

        final MethodVisitor charAt = cw.visitMethod(Opcodes.ACC_PUBLIC, "charAt", "(I)C", null, null);
        charAt.visitCode();
        charAt.visitVarInsn(Opcodes.ALOAD, 0);
        charAt.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        charAt.visitVarInsn(Opcodes.ILOAD, 1);
        charAt.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "charAt", "(I)C", false);
        charAt.visitInsn(Opcodes.IRETURN);
        charAt.visitMaxs(0, 0);
        charAt.visitEnd();

        final MethodVisitor sub =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "subSequence", "(II)Ljava/lang/CharSequence;", null, null);
        sub.visitCode();
        sub.visitVarInsn(Opcodes.ALOAD, 0);
        sub.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        sub.visitVarInsn(Opcodes.ILOAD, 1);
        sub.visitVarInsn(Opcodes.ILOAD, 2);
        sub.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/lang/String", "subSequence", "(II)Ljava/lang/CharSequence;", false);
        sub.visitInsn(Opcodes.ARETURN);
        sub.visitMaxs(0, 0);
        sub.visitEnd();

        final MethodVisitor toStr = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        toStr.visitCode();
        toStr.visitVarInsn(Opcodes.ALOAD, 0);
        toStr.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        toStr.visitInsn(Opcodes.ARETURN);
        toStr.visitMaxs(0, 0);
        toStr.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineCharSequenceBean(final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", new String[] {
            "java/lang/CharSequence"
        });
        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "text", "Ljava/lang/String;", null, null)
                .visitEnd();
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Ljava/lang/String;)V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.ALOAD, 1);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, internalName, "text", "Ljava/lang/String;");
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor len = cw.visitMethod(Opcodes.ACC_PUBLIC, "length", "()I", null, null);
        len.visitCode();
        len.visitVarInsn(Opcodes.ALOAD, 0);
        len.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        len.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "length", "()I", false);
        len.visitInsn(Opcodes.IRETURN);
        len.visitMaxs(0, 0);
        len.visitEnd();

        final MethodVisitor charAt = cw.visitMethod(Opcodes.ACC_PUBLIC, "charAt", "(I)C", null, null);
        charAt.visitCode();
        charAt.visitVarInsn(Opcodes.ALOAD, 0);
        charAt.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        charAt.visitVarInsn(Opcodes.ILOAD, 1);
        charAt.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "charAt", "(I)C", false);
        charAt.visitInsn(Opcodes.IRETURN);
        charAt.visitMaxs(0, 0);
        charAt.visitEnd();

        final MethodVisitor sub =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "subSequence", "(II)Ljava/lang/CharSequence;", null, null);
        sub.visitCode();
        sub.visitVarInsn(Opcodes.ALOAD, 0);
        sub.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        sub.visitVarInsn(Opcodes.ILOAD, 1);
        sub.visitVarInsn(Opcodes.ILOAD, 2);
        sub.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/lang/String", "subSequence", "(II)Ljava/lang/CharSequence;", false);
        sub.visitInsn(Opcodes.ARETURN);
        sub.visitMaxs(0, 0);
        sub.visitEnd();

        final MethodVisitor toStr = cw.visitMethod(Opcodes.ACC_PUBLIC, "toString", "()Ljava/lang/String;", null, null);
        toStr.visitCode();
        toStr.visitVarInsn(Opcodes.ALOAD, 0);
        toStr.visitFieldInsn(Opcodes.GETFIELD, internalName, "text", "Ljava/lang/String;");
        toStr.visitInsn(Opcodes.ARETURN);
        toStr.visitMaxs(0, 0);
        toStr.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    @Test
    void pointShapeFillDualSlotLiveReadbackHandlesStrokeOnlyChangesAndFailClosedDegradation() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion("5.3.05", loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector fillClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.class");
        final StaticSelector fillTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-0.target");
        final StaticSelector fillBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-1.before");
        final StaticSelector fillAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-2.after");
        final StaticSelector strokeBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-3.before");
        final StaticSelector strokeAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-4.after");
        final StaticSelector getPaintSel =
                resolver.verifiedSelector(EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_PAINT_ALIAS);
        final StaticSelector getStrokeColorSel = resolver.verifiedSelector(
                EditorSwingHistorySliceLoader.LEGACY_UI_POINT_SHAPE_FILL_GET_STROKE_COLOR_ALIAS);
        final StaticSelector iColorGetColorSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.i-color.get-color");
        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");

        defineBeanWithFields(loader, "jp/noids/framework/range/b", List.of());
        final Class<?> colorType = defineBeanWithMethods(
                loader,
                redSel.ownerInternalName(),
                Map.of(
                        redSel.memberName(), redSel.descriptor(),
                        greenSel.memberName(), greenSel.descriptor(),
                        blueSel.memberName(), blueSel.descriptor(),
                        alphaSel.memberName(), alphaSel.descriptor()));
        final Class<?> iColorType = defineBeanWithMethods(
                loader,
                iColorGetColorSel.ownerInternalName(),
                Map.of(iColorGetColorSel.memberName(), iColorGetColorSel.descriptor()));

        final Object strokeLdBefore = colorType.getDeclaredConstructor().newInstance();
        setField(strokeLdBefore, redSel.memberName() + "_val", 1.0f);
        setField(strokeLdBefore, greenSel.memberName() + "_val", 0.0f);
        setField(strokeLdBefore, blueSel.memberName() + "_val", 0.0f);
        setField(strokeLdBefore, alphaSel.memberName() + "_val", 1.0f);
        final Object strokeBefore = iColorType.getDeclaredConstructor().newInstance();
        setField(strokeBefore, iColorGetColorSel.memberName() + "_val", strokeLdBefore);

        final Object strokeLdAfter = colorType.getDeclaredConstructor().newInstance();
        setField(strokeLdAfter, redSel.memberName() + "_val", 0.0f);
        setField(strokeLdAfter, greenSel.memberName() + "_val", 1.0f);
        setField(strokeLdAfter, blueSel.memberName() + "_val", 0.0f);
        setField(strokeLdAfter, alphaSel.memberName() + "_val", 1.0f);
        final Object strokeAfter = iColorType.getDeclaredConstructor().newInstance();
        setField(strokeAfter, iColorGetColorSel.memberName() + "_val", strokeLdAfter);

        final Object unsummarizableStroke = iColorType.getDeclaredConstructor().newInstance();
        setField(unsummarizableStroke, iColorGetColorSel.memberName() + "_val", null);

        final Class<?> paintType = defineCharSequenceBean(
                loader,
                fillBeforeSel
                        .descriptor()
                        .substring(1, fillBeforeSel.descriptor().length() - 1));
        final Object samePaint = paintType.getConstructor(String.class).newInstance("Paint_Same");

        final Class<?> fillTargetType = defineBeanWithMethods(
                loader,
                getPaintSel.ownerInternalName(),
                Map.of(
                        getPaintSel.memberName(), getPaintSel.descriptor(),
                        getStrokeColorSel.memberName(), getStrokeColorSel.descriptor()));
        final Object fillTarget = fillTargetType.getDeclaredConstructor().newInstance();
        setField(fillTarget, getPaintSel.memberName() + "_val", samePaint);
        setField(fillTarget, getStrokeColorSel.memberName() + "_val", strokeAfter);

        final Class<?> fillEditClass = defineUndoEditWithFields(
                loader,
                fillClassSel.ownerInternalName(),
                "Stroke Color Only",
                List.of(fillTargetSel, fillBeforeSel, fillAfterSel, strokeBeforeSel, strokeAfterSel));
        final Object fillEdit = fillEditClass.getDeclaredConstructor().newInstance();
        setField(fillEdit, fillTargetSel.memberName(), fillTarget);
        setField(fillEdit, fillBeforeSel.memberName(), samePaint);
        setField(fillEdit, strokeBeforeSel.memberName(), strokeBefore);

        // 1) Stroke-color-only edit at ADD_EDIT_TIP preserves full [paint, strokeColor] diff
        final SwingUndoDecoderRegistry.SwingDecodeResult strokeOnlyTip =
                registry.decode(resolver, fillEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.FULL, strokeOnlyTip.detail().detailLevel());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("SUMMARY_LIST", "Paint_Same", "rgba(1.0,0.0,0.0,1.0)")),
                strokeOnlyTip.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("SUMMARY_LIST", "Paint_Same", "rgba(0.0,1.0,0.0,1.0)")),
                strokeOnlyTip.detail().changes().get(0).after());
        assertTrue(strokeOnlyTip.detail().degradationCode().isEmpty());

        // 2) Unsummarizable live stroke color (IColor.getColor(null) == null) degrades fail-closed to PARTIAL
        setField(fillTarget, getStrokeColorSel.memberName() + "_val", unsummarizableStroke);
        final SwingUndoDecoderRegistry.SwingDecodeResult opaqueStrokeTip =
                registry.decode(resolver, fillEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, opaqueStrokeTip.detail().detailLevel());
        assertTrue(opaqueStrokeTip.lazyPostStatePending());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken("SUMMARY_LIST", "Paint_Same", "rgba(1.0,0.0,0.0,1.0)")),
                opaqueStrokeTip.detail().changes().get(0).before());
        assertTrue(opaqueStrokeTip.detail().changes().get(0).after().isEmpty());
        assertEquals(
                Optional.of(SwingLegacyUiUndoDecoder.DIAGNOSTIC_OPAQUE_VALUE),
                opaqueStrokeTip.detail().degradationCode());

        // 3) Null live stroke color (getStrokeColor() == null) degrades fail-closed to PARTIAL
        setField(fillTarget, getStrokeColorSel.memberName() + "_val", null);
        final SwingUndoDecoderRegistry.SwingDecodeResult nullStrokeTip =
                registry.decode(resolver, fillEdit, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, nullStrokeTip.detail().detailLevel());
        assertTrue(nullStrokeTip.lazyPostStatePending());
        assertTrue(nullStrokeTip.detail().changes().get(0).after().isEmpty());
    }

    private static Class<?> defineColorSubclass(final DynamicClassLoader loader, final String internalName) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        final String superName = Color.class.getName().replace('.', '/');
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, null);
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(I)V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.ILOAD, 1);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "(I)V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineJTableSubclass(final DynamicClassLoader loader, final String descriptor) {
        final String internalName = descriptor.substring(1, descriptor.length() - 1);
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        final String superName = JTable.class.getName().replace('.', '/');
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, null);
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineUndoEditWithFields(
            final DynamicClassLoader loader,
            final String internalName,
            final String presentationName,
            final List<StaticSelector> fields) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        final String superName = AbstractUndoableEdit.class.getName().replace('.', '/');
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, superName, null);
        for (final StaticSelector field : fields) {
            cw.visitField(Opcodes.ACC_PUBLIC, field.memberName(), field.descriptor(), null, null)
                    .visitEnd();
        }
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, superName, "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor pres =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getPresentationName", "()Ljava/lang/String;", null, null);
        pres.visitCode();
        pres.visitLdcInsn(presentationName);
        pres.visitInsn(Opcodes.ARETURN);
        pres.visitMaxs(0, 0);
        pres.visitEnd();

        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineBeanWithFields(
            final DynamicClassLoader loader, final String internalName, final List<StaticSelector> fields) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        for (final StaticSelector field : fields) {
            cw.visitField(Opcodes.ACC_PUBLIC, field.memberName(), field.descriptor(), null, null)
                    .visitEnd();
        }
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static Class<?> defineBeanWithMethods(
            final DynamicClassLoader loader, final String internalName, final Map<String, String> methods) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        for (final Map.Entry<String, String> entry : methods.entrySet()) {
            final String methodName = entry.getKey();
            final String desc = entry.getValue();
            final String retDesc = desc.substring(desc.indexOf(')') + 1);
            cw.visitField(Opcodes.ACC_PUBLIC, methodName + "_val", retDesc, null, null)
                    .visitEnd();

            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, desc, null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, methodName + "_val", retDesc);
            if ("I".equals(retDesc) || "Z".equals(retDesc)) {
                mv.visitInsn(Opcodes.IRETURN);
            } else if ("F".equals(retDesc)) {
                mv.visitInsn(Opcodes.FRETURN);
            } else if ("D".equals(retDesc)) {
                mv.visitInsn(Opcodes.DRETURN);
            } else {
                mv.visitInsn(Opcodes.ARETURN);
            }
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        final MethodVisitor ctor = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        cw.visitEnd();
        return loader.define(internalName.replace('/', '.'), cw.toByteArray());
    }

    private static void setField(final Object target, final String name, final Object value) throws Exception {
        final Field field = target.getClass().getField(name);
        field.set(target, value);
    }

    private static final class DynamicClassLoader extends ClassLoader {
        DynamicClassLoader() {
            super(SwingUndoLazyPostStateDecoderTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytecode) {
            return defineClass(binaryName, bytecode, 0, bytecode.length);
        }
    }
}
