package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.adapter.cubism.editor.history.decoder.TestKotlinMutableProperty;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.undo.AbstractUndoableEdit;
import javax.swing.undo.CompoundEdit;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;
import kotlin.reflect.KMutableProperty1;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class SwingUndoLazyPostStateCacheTest {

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

    private static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    @Test
    void lazyPendingPartialCacheInvalidatesAfterUndoTransitionAndUpgradesToFull() {
        final AbstractUndoableEdit edit = new AbstractUndoableEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult partialPending =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.MOVIE_TRACK",
                        true,
                        "SWING.MOVIE_TRACK",
                        partialDetail("history.swing.movie-track.bounds-partial"),
                        true,
                        true);

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, partialPending);
        final EditorHistoryMetadataRegistry.EntryMetadata beforeUndoMeta = EditorHistoryMetadataRegistry.metadata(edit);

        // Before undo(): cached PARTIAL(lazyPostStatePending=true) is usable (no pointless re-decode)
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                null, edit, beforeUndoMeta.observedSwing().orElseThrow(), false, false));

        // After undo() runs on the edit and SwingUndoIngress bumps the undo generation:
        edit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        final boolean undoObservedSinceCache =
                beforeUndoMeta.observedSwingUndoGeneration() != EditorHistoryMetadataRegistry.swingUndoGeneration();
        assertTrue(undoObservedSinceCache);
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, edit, beforeUndoMeta.observedSwing().orElseThrow(), false, undoObservedSinceCache),
                "lazy-pending PARTIAL cache must invalidate after an undo transition so post-undo FULL is decoded");

        // Re-decode produces FULL and upgrades the cache
        final SwingUndoDecoderRegistry.SwingDecodeResult fullResult = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.MOVIE_TRACK", true, "SWING.MOVIE_TRACK", fullDetail("10", "40"), true, false);
        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, fullResult);
        final EditorHistoryMetadataRegistry.EntryMetadata upgradedMeta = EditorHistoryMetadataRegistry.metadata(edit);
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                upgradedMeta.observedSwing().orElseThrow().detail().detailLevel());
        assertFalse(upgradedMeta.observedSwing().orElseThrow().lazyPostStatePending());
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                null, edit, upgradedMeta.observedSwing().orElseThrow(), false, true));
    }

    @Test
    void cachedFullDetailIsPreservedWhenRedoClearsLazyAfterField() {
        final AbstractUndoableEdit edit = new AbstractUndoableEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult fullTip = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", fullDetail("beforeState", "afterState"), true, false);
        final SwingUndoDecoderRegistry.SwingDecodeResult degradedAfterRedo =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER",
                        true,
                        "SWING.DESIGN_LAYER",
                        partialDetail("history.swing.design-layer.state-partial"),
                        true,
                        true);

        EditorHistoryMetadataRegistry.registerObservedSwing(edit, fullTip);

        // Simulate undo() -> redo() clearing edit.c, then re-decode attempting to write PARTIAL
        edit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        edit.redo();
        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, degradedAfterRedo);
        EditorHistoryMetadataRegistry.registerObservedSwing(edit, degradedAfterRedo);

        final SwingUndoDecoderRegistry.SwingDecodeResult retained =
                EditorHistoryMetadataRegistry.observedSwing(edit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, retained.detail().detailLevel());
        assertEquals(
                Optional.of("afterState"), retained.detail().changes().get(0).after());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                EditorHistoryMetadataRegistry.observed(edit).orElseThrow().detailLevel());
    }

    @Test
    void complementaryPartialMergesBeforeThenUndoAfterAndRetainsFullAcrossFurtherUndoRedo() {
        final AbstractUndoableEdit edit = new AbstractUndoableEdit();
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.empty(), Optional.empty());
        final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnly = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER",
                true,
                "SWING.DESIGN_LAYER",
                partialSetDetail(
                        target,
                        "layerState",
                        Optional.of("opacity=0.5, visible=true, editable=false"),
                        Optional.empty(),
                        "history.swing.design-layer.state-partial"),
                true,
                true);
        final SwingUndoDecoderRegistry.SwingDecodeResult afterOnly = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER",
                true,
                "SWING.DESIGN_LAYER",
                partialSetDetail(
                        target,
                        "layerState",
                        Optional.empty(),
                        Optional.of("opacity=0.8, visible=false, editable=true"),
                        "history.swing.design-layer.state-partial"),
                true,
                true);

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, beforeOnly);
        final EditorHistoryMetadataRegistry.EntryMetadata preUndoMeta = EditorHistoryMetadataRegistry.metadata(edit);
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                null, edit, preUndoMeta.observedSwing().orElseThrow(), false, false));

        // Host undo() clears b and populates c
        edit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        final boolean transitionObserved =
                preUndoMeta.observedSwingUndoGeneration() != EditorHistoryMetadataRegistry.swingUndoGeneration();
        assertTrue(transitionObserved);
        assertFalse(EditorHistorySnapshotSupport.swingObservedUsable(
                null, edit, preUndoMeta.observedSwing().orElseThrow(), false, transitionObserved));

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, afterOnly);
        final SwingUndoDecoderRegistry.SwingDecodeResult merged =
                EditorHistoryMetadataRegistry.observedSwing(edit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, merged.detail().detailLevel());
        assertFalse(merged.lazyPostStatePending());
        assertTrue(merged.detail().degradationCode().isEmpty());
        assertEquals(
                Optional.of("opacity=0.5, visible=true, editable=false"),
                merged.detail().changes().get(0).before());
        assertEquals(
                Optional.of("opacity=0.8, visible=false, editable=true"),
                merged.detail().changes().get(0).after());

        // Subsequent redo() and undo() must stay FULL and never downgrade
        edit.redo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, beforeOnly);
        edit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.registerObservedSwing(edit, afterOnly);

        final SwingUndoDecoderRegistry.SwingDecodeResult retained =
                EditorHistoryMetadataRegistry.observedSwing(edit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, retained.detail().detailLevel());
        assertFalse(retained.lazyPostStatePending());
        assertEquals(
                Optional.of("opacity=0.5, visible=true, editable=false"),
                retained.detail().changes().get(0).before());
        assertEquals(
                Optional.of("opacity=0.8, visible=false, editable=true"),
                retained.detail().changes().get(0).after());
    }

    @Test
    void complementaryPartialObservedAfterUndoInvalidatesOnRedoAndUpgradesToFull() {
        final AbstractUndoableEdit edit = new AbstractUndoableEdit();
        edit.undo(); // First observed while already undone (canUndo=false, canRedo=true)

        final HistoryTarget target = new HistoryTarget("SWING_STATE", Optional.of("S1"), Optional.empty());
        final SwingUndoDecoderRegistry.SwingDecodeResult afterOnly = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.SWING_CORE",
                true,
                "SWING.SWING_CORE",
                partialSetDetail(
                        target,
                        "state",
                        Optional.empty(),
                        Optional.of("stateAfter"),
                        "history.swing.swing-core.state-partial"),
                true,
                true);
        final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnly = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.SWING_CORE",
                true,
                "SWING.SWING_CORE",
                partialSetDetail(
                        target,
                        "state",
                        Optional.of("stateBefore"),
                        Optional.empty(),
                        "history.swing.swing-core.state-partial"),
                true,
                true);

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, afterOnly);
        final EditorHistoryMetadataRegistry.EntryMetadata undoneMeta = EditorHistoryMetadataRegistry.metadata(edit);

        // While still undone (canRedo=true, canUndo=false), cached after-only PARTIAL remains usable without pointless
        // re-decode
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                null, edit, undoneMeta.observedSwing().orElseThrow(), false, false));

        // Host redo() restores b and clears c (canUndo=true, canRedo=false)
        edit.redo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, edit, undoneMeta.observedSwing().orElseThrow(), false, false),
                "after-only PARTIAL must invalidate once canUndo() becomes true after redo()");
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        assertTrue(undoneMeta.observedSwingUndoGeneration() != EditorHistoryMetadataRegistry.swingUndoGeneration());
        assertFalse(EditorHistorySnapshotSupport.swingObservedUsable(
                null, edit, undoneMeta.observedSwing().orElseThrow(), false, true));

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, beforeOnly);
        final SwingUndoDecoderRegistry.SwingDecodeResult merged =
                EditorHistoryMetadataRegistry.observedSwing(edit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, merged.detail().detailLevel());
        assertFalse(merged.lazyPostStatePending());
        assertTrue(merged.detail().degradationCode().isEmpty());
        assertEquals(
                Optional.of("stateBefore"), merged.detail().changes().get(0).before());
        assertEquals(Optional.of("stateAfter"), merged.detail().changes().get(0).after());

        // Further undo() keeps FULL
        edit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, afterOnly);
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                EditorHistoryMetadataRegistry.observedSwing(edit)
                        .orElseThrow()
                        .detail()
                        .detailLevel());
    }

    @Test
    void complementaryPartialGuardrailsRejectMismatchedTargetPropertyOperationOrInstance() {
        final HistoryTarget layerTarget = new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty());
        final HistoryTarget otherTarget = new HistoryTarget("DESIGN_LAYER", Optional.of("L2"), Optional.empty());

        final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnly = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER",
                true,
                "SWING.DESIGN_LAYER",
                partialSetDetail(
                        layerTarget,
                        "layerState",
                        Optional.of("beforeVal"),
                        Optional.empty(),
                        "history.swing.design-layer.state-partial"),
                true,
                true);

        // 1) Different edit instances never merge
        final AbstractUndoableEdit editA = new AbstractUndoableEdit();
        final AbstractUndoableEdit editB = new AbstractUndoableEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult afterOnlySameMeta =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER",
                        true,
                        "SWING.DESIGN_LAYER",
                        partialSetDetail(
                                layerTarget,
                                "layerState",
                                Optional.empty(),
                                Optional.of("afterVal"),
                                "history.swing.design-layer.state-partial"),
                        true,
                        true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(editA, beforeOnly);
        EditorHistoryMetadataRegistry.cacheSwingDecode(editB, afterOnlySameMeta);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                EditorHistoryMetadataRegistry.observedSwing(editA)
                        .orElseThrow()
                        .detail()
                        .detailLevel());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                EditorHistoryMetadataRegistry.observedSwing(editB)
                        .orElseThrow()
                        .detail()
                        .detailLevel());

        // 2) Mismatched target does not merge
        final AbstractUndoableEdit editTargetMismatch = new AbstractUndoableEdit();
        EditorHistoryMetadataRegistry.cacheSwingDecode(editTargetMismatch, beforeOnly);
        EditorHistoryMetadataRegistry.cacheSwingDecode(
                editTargetMismatch,
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER",
                        true,
                        "SWING.DESIGN_LAYER",
                        partialSetDetail(
                                otherTarget,
                                "layerState",
                                Optional.empty(),
                                Optional.of("afterVal"),
                                "history.swing.design-layer.state-partial"),
                        true,
                        true));
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                EditorHistoryMetadataRegistry.observedSwing(editTargetMismatch)
                        .orElseThrow()
                        .detail()
                        .detailLevel());

        // 3) Mismatched property does not merge
        final AbstractUndoableEdit editPropMismatch = new AbstractUndoableEdit();
        EditorHistoryMetadataRegistry.cacheSwingDecode(editPropMismatch, beforeOnly);
        EditorHistoryMetadataRegistry.cacheSwingDecode(
                editPropMismatch,
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER",
                        true,
                        "SWING.DESIGN_LAYER",
                        partialSetDetail(
                                layerTarget,
                                "otherProperty",
                                Optional.empty(),
                                Optional.of("afterVal"),
                                "history.swing.design-layer.state-partial"),
                        true,
                        true));
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                EditorHistoryMetadataRegistry.observedSwing(editPropMismatch)
                        .orElseThrow()
                        .detail()
                        .detailLevel());

        // 4) Non-SET operation does not merge
        final AbstractUndoableEdit editOpMismatch = new AbstractUndoableEdit();
        EditorHistoryMetadataRegistry.cacheSwingDecode(editOpMismatch, beforeOnly);
        final HistoryEntryDetail addDetail = new HistoryEntryDetail(
                "Test edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(layerTarget),
                List.of(new HistoryChange(
                        HistoryChange.Operation.ADD,
                        Optional.of(0),
                        Optional.of("layerState"),
                        Optional.empty(),
                        Optional.of("afterVal"),
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of("history.swing.design-layer.state-partial"));
        EditorHistoryMetadataRegistry.cacheSwingDecode(
                editOpMismatch,
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", addDetail, true, true));
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                EditorHistoryMetadataRegistry.observedSwing(editOpMismatch)
                        .orElseThrow()
                        .detail()
                        .detailLevel());
    }

    @Test
    void legacyUiDecoderBeforeOnlyCacheHitsPreUndoInvalidatesPostUndoAndMergesComplementaryToFull() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector colorClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.class");
        final StaticSelector colorAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-0.after");
        final StaticSelector colorBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-1.before");
        final StaticSelector colorTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-2.target");
        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");
        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");

        defineBeanWithFields(loader, idValueSel.ownerInternalName(), List.of(idValueSel));
        final Class<?> paramIdClass = defineSubclassBean(
                loader,
                colorTargetSel
                        .descriptor()
                        .substring(1, colorTargetSel.descriptor().length() - 1),
                idValueSel.ownerInternalName());
        final Object paramId = paramIdClass.getDeclaredConstructor().newInstance();
        paramIdClass.getSuperclass().getField(idValueSel.memberName()).set(paramId, "ParamLegacyColor");

        final Class<?> colorType = defineBeanWithMethods(
                loader,
                redSel.ownerInternalName(),
                Map.of(
                        redSel.memberName(), redSel.descriptor(),
                        greenSel.memberName(), greenSel.descriptor(),
                        blueSel.memberName(), blueSel.descriptor(),
                        alphaSel.memberName(), alphaSel.descriptor()));
        final Object beforeColor = colorType.getDeclaredConstructor().newInstance();
        setField(beforeColor, redSel.memberName() + "_val", 1.0f);
        setField(beforeColor, greenSel.memberName() + "_val", 0.25f);
        setField(beforeColor, blueSel.memberName() + "_val", 0.0f);
        setField(beforeColor, alphaSel.memberName() + "_val", 1.0f);
        final Object afterColor = colorType.getDeclaredConstructor().newInstance();
        setField(afterColor, redSel.memberName() + "_val", 0.0f);
        setField(afterColor, greenSel.memberName() + "_val", 0.5f);
        setField(afterColor, blueSel.memberName() + "_val", 1.0f);
        setField(afterColor, alphaSel.memberName() + "_val", 1.0f);

        final Class<?> colorEditClass = defineUndoEditWithFields(
                loader,
                colorClassSel.ownerInternalName(),
                "Legacy Color Edit",
                List.of(colorAfterSel, colorBeforeSel, colorTargetSel));

        // 1) Pre-undo before-only -> cache hit while canUndo() && !canRedo() -> undo() invalidates -> complementary
        // after-only merges to FULL and stays FULL across redo()/undo()
        final Object edit = colorEditClass.getDeclaredConstructor().newInstance();
        final UndoableEdit undoable = (UndoableEdit) edit;
        setField(edit, colorTargetSel.memberName(), paramId);
        setField(edit, colorBeforeSel.memberName(), beforeColor);

        final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnly =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, beforeOnly.detail().detailLevel());
        assertTrue(beforeOnly.lazyPostStatePending());
        assertEquals(
                Optional.of("rgba(1.0,0.25,0.0,1.0)"),
                beforeOnly.detail().changes().get(0).before());
        assertTrue(beforeOnly.detail().changes().get(0).after().isEmpty());

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, beforeOnly);
        final EditorHistoryMetadataRegistry.EntryMetadata preUndoMeta = EditorHistoryMetadataRegistry.metadata(edit);
        assertTrue(undoable.canUndo());
        assertFalse(undoable.canRedo());
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, edit, preUndoMeta.observedSwing().orElseThrow(), false, false),
                "before-only legacy-ui PARTIAL cache must be usable before undo()");

        // Host undo() transitions to canUndo=false, canRedo=true and swaps before/after
        undoable.undo();
        assertFalse(undoable.canUndo());
        assertTrue(undoable.canRedo());
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, edit, preUndoMeta.observedSwing().orElseThrow(), false, false),
                "before-only legacy-ui PARTIAL cache must invalidate after undo() via canRedo()");

        setField(edit, colorBeforeSel.memberName(), null);
        setField(edit, colorAfterSel.memberName(), afterColor);
        final SwingUndoDecoderRegistry.SwingDecodeResult afterOnly =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, afterOnly.detail().detailLevel());
        assertTrue(afterOnly.lazyPostStatePending());
        assertTrue(afterOnly.detail().changes().get(0).before().isEmpty());
        assertEquals(
                Optional.of("rgba(0.0,0.5,1.0,1.0)"),
                afterOnly.detail().changes().get(0).after());

        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, afterOnly);
        final SwingUndoDecoderRegistry.SwingDecodeResult merged =
                EditorHistoryMetadataRegistry.observedSwing(edit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, merged.detail().detailLevel());
        assertFalse(merged.lazyPostStatePending());
        assertTrue(merged.detail().degradationCode().isEmpty());
        assertEquals(
                Optional.of("rgba(1.0,0.25,0.0,1.0)"),
                merged.detail().changes().get(0).before());
        assertEquals(
                Optional.of("rgba(0.0,0.5,1.0,1.0)"),
                merged.detail().changes().get(0).after());

        // Subsequent redo() must retain FULL
        undoable.redo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.cacheSwingDecode(edit, beforeOnly);
        final SwingUndoDecoderRegistry.SwingDecodeResult retained =
                EditorHistoryMetadataRegistry.observedSwing(edit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, retained.detail().detailLevel());
        assertFalse(retained.lazyPostStatePending());

        // 2) Reverse observation order: first observed while already undone (after-only) -> usable while undone ->
        // invalidated on redo() -> merges with before-only to FULL
        final Object undoneFirst = colorEditClass.getDeclaredConstructor().newInstance();
        final UndoableEdit undoneFirstEditable = (UndoableEdit) undoneFirst;
        undoneFirstEditable.undo();
        setField(undoneFirst, colorTargetSel.memberName(), paramId);
        setField(undoneFirst, colorAfterSel.memberName(), afterColor);

        final SwingUndoDecoderRegistry.SwingDecodeResult initialAfterOnly =
                registry.decode(resolver, undoneFirst, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, initialAfterOnly.detail().detailLevel());
        assertTrue(initialAfterOnly.lazyPostStatePending());
        EditorHistoryMetadataRegistry.cacheSwingDecode(undoneFirst, initialAfterOnly);
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(null, undoneFirst, initialAfterOnly, false, false),
                "after-only legacy-ui PARTIAL cache must remain usable while undone");

        undoneFirstEditable.redo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(null, undoneFirst, initialAfterOnly, false, false),
                "after-only legacy-ui PARTIAL cache must invalidate on redo() via canUndo()");

        setField(undoneFirst, colorBeforeSel.memberName(), beforeColor);
        setField(undoneFirst, colorAfterSel.memberName(), null);
        final SwingUndoDecoderRegistry.SwingDecodeResult redoBeforeOnly =
                registry.decode(resolver, undoneFirst, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        EditorHistoryMetadataRegistry.cacheSwingDecode(undoneFirst, redoBeforeOnly);
        final SwingUndoDecoderRegistry.SwingDecodeResult mergedReverse =
                EditorHistoryMetadataRegistry.observedSwing(undoneFirst).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, mergedReverse.detail().detailLevel());
        assertFalse(mergedReverse.lazyPostStatePending());
        assertEquals(
                Optional.of("rgba(1.0,0.25,0.0,1.0)"),
                mergedReverse.detail().changes().get(0).before());
        assertEquals(
                Optional.of("rgba(0.0,0.5,1.0,1.0)"),
                mergedReverse.detail().changes().get(0).after());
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
            super(SwingUndoLazyPostStateCacheTest.class.getClassLoader());
        }

        Class<?> define(final String binaryName, final byte[] bytecode) {
            return defineClass(binaryName, bytecode, 0, bytecode.length);
        }
    }

    private static HistoryEntryDetail partialSetDetail(
            final HistoryTarget target,
            final String property,
            final Optional<String> before,
            final Optional<String> after,
            final String degradationCode) {
        return new HistoryEntryDetail(
                "Test edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        before,
                        after,
                        OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of(degradationCode));
    }

    private static HistoryEntryDetail fullDetail(final String before, final String after) {
        return new HistoryEntryDetail(
                "Test edit",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty())),
                List.of(HistoryChange.set(0, "layerState", before, after)),
                Optional.empty(),
                Optional.empty());
    }

    @Test
    void movieEditorLazyDecodersMergeComplementaryPartialToFull() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        // 1) decodeEffectSettings: SNAPSHOT_PROJECTION (before-only) + post-undo (after-only) -> FULL
        final StaticSelector effectClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.class");
        final StaticSelector effectTrackSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.track");
        final StaticSelector effectBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.before");
        final StaticSelector effectAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.after");
        final StaticSelector scaleXFieldSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.movie-effect-visual-state.scale-x");
        final StaticSelector fMinSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-min");
        final StaticSelector fMaxSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.cur-max");
        final StaticSelector fKeyFramesSel =
                resolver.verifiedSelector("cubism.editor-swing-history.summary.mv-attr-f.key-frames");

        final Class<?> mvAttrFType = defineBeanWithDoubleMethods(
                loader,
                fMinSel.ownerInternalName(),
                List.of(fMinSel.memberName(), fMaxSel.memberName()),
                fKeyFramesSel.memberName());
        defineBeanWithFields(
                loader,
                effectTrackSel
                        .descriptor()
                        .substring(1, effectTrackSel.descriptor().length() - 1),
                List.of());
        final Class<?> visualStateType =
                defineBeanWithFields(loader, scaleXFieldSel.ownerInternalName(), List.of(scaleXFieldSel));
        final Class<?> effectEditClass = defineUndoEditWithFields(
                loader,
                effectClassSel.ownerInternalName(),
                "Effect Settings",
                List.of(effectTrackSel, effectBeforeSel, effectAfterSel));

        final Object beforeScale = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(beforeScale, fMinSel.memberName() + "_val", 1.0);
        setField(beforeScale, fMaxSel.memberName() + "_val", 1.0);
        final Object beforeVisual = visualStateType.getDeclaredConstructor().newInstance();
        setField(beforeVisual, scaleXFieldSel.memberName(), beforeScale);

        final Object afterScale = mvAttrFType.getDeclaredConstructor().newInstance();
        setField(afterScale, fMinSel.memberName() + "_val", 2.5);
        setField(afterScale, fMaxSel.memberName() + "_val", 2.5);
        final Object afterVisual = visualStateType.getDeclaredConstructor().newInstance();
        setField(afterVisual, scaleXFieldSel.memberName(), afterScale);

        final Object effectEdit = effectEditClass.getDeclaredConstructor().newInstance();
        setField(effectEdit, effectBeforeSel.memberName(), beforeVisual);
        final SwingUndoDecoderRegistry.SwingDecodeResult effectBeforeOnly =
                registry.decode(resolver, effectEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL, effectBeforeOnly.detail().detailLevel());
        assertTrue(effectBeforeOnly.lazyPostStatePending());
        EditorHistoryMetadataRegistry.registerObservedSwing(effectEdit, effectBeforeOnly);

        setField(effectEdit, effectBeforeSel.memberName(), null);
        setField(effectEdit, effectAfterSel.memberName(), afterVisual);
        final SwingUndoDecoderRegistry.SwingDecodeResult effectAfterOnly =
                registry.decode(resolver, effectEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, effectAfterOnly.detail().detailLevel());
        assertTrue(effectAfterOnly.lazyPostStatePending());
        EditorHistoryMetadataRegistry.registerObservedSwing(effectEdit, effectAfterOnly);

        final SwingUndoDecoderRegistry.SwingDecodeResult mergedEffect =
                EditorHistoryMetadataRegistry.observedSwing(effectEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, mergedEffect.detail().detailLevel());
        assertFalse(mergedEffect.lazyPostStatePending());
        assertEquals(
                Optional.of("effectSettings"),
                mergedEffect.detail().changes().get(0).property());
        final String unknown = HistoryVocabulary.encodeValueToken("UNKNOWN");
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "MOVIE_EFFECT_VISUAL_SUMMARY", unknown, "1.0", unknown, unknown, unknown, unknown)),
                mergedEffect.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "MOVIE_EFFECT_VISUAL_SUMMARY", unknown, "2.5", unknown, unknown, unknown, unknown)),
                mergedEffect.detail().changes().get(0).after());

        // 2) decodeTextTrack: SNAPSHOT_PROJECTION (before-only) + post-undo (after-only) -> FULL
        final StaticSelector textClassSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.class");
        final StaticSelector textTrackSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.track");
        final StaticSelector textBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.before");
        final StaticSelector textAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.after");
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

        defineBeanWithFields(
                loader,
                textTrackSel.descriptor().substring(1, textTrackSel.descriptor().length() - 1),
                List.of());
        final Class<?> textLayerType = defineBeanWithMethods(
                loader,
                tlTextSel.ownerInternalName(),
                Map.of(
                        tlTextSel.memberName(), tlTextSel.descriptor(),
                        tlFontSizeSel.memberName(), tlFontSizeSel.descriptor(),
                        tlStrokeWidthSel.memberName(), tlStrokeWidthSel.descriptor(),
                        tlAlignSel.memberName(), tlAlignSel.descriptor(),
                        tlVerticalSel.memberName(), tlVerticalSel.descriptor()));
        final Class<?> textEditClass = defineUndoEditWithFields(
                loader,
                textClassSel.ownerInternalName(),
                "Text Track",
                List.of(textTrackSel, textBeforeSel, textAfterSel));

        final Object beforeText = textLayerType.getDeclaredConstructor().newInstance();
        setField(beforeText, tlTextSel.memberName() + "_val", "Before");
        setField(beforeText, tlFontSizeSel.memberName() + "_val", 20.0f);
        setField(beforeText, tlStrokeWidthSel.memberName() + "_val", 0.0f);
        setField(beforeText, tlAlignSel.memberName() + "_val", 0);
        setField(beforeText, tlVerticalSel.memberName() + "_val", false);

        final Object afterText = textLayerType.getDeclaredConstructor().newInstance();
        setField(afterText, tlTextSel.memberName() + "_val", "After");
        setField(afterText, tlFontSizeSel.memberName() + "_val", 28.0f);
        setField(afterText, tlStrokeWidthSel.memberName() + "_val", 1.0f);
        setField(afterText, tlAlignSel.memberName() + "_val", 1);
        setField(afterText, tlVerticalSel.memberName() + "_val", true);

        final Object textEdit = textEditClass.getDeclaredConstructor().newInstance();
        setField(textEdit, textBeforeSel.memberName(), beforeText);
        final SwingUndoDecoderRegistry.SwingDecodeResult textBeforeOnly =
                registry.decode(resolver, textEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, textBeforeOnly.detail().detailLevel());
        assertTrue(textBeforeOnly.lazyPostStatePending());
        EditorHistoryMetadataRegistry.registerObservedSwing(textEdit, textBeforeOnly);

        setField(textEdit, textBeforeSel.memberName(), null);
        setField(textEdit, textAfterSel.memberName(), afterText);
        final SwingUndoDecoderRegistry.SwingDecodeResult textAfterOnly =
                registry.decode(resolver, textEdit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, textAfterOnly.detail().detailLevel());
        assertTrue(textAfterOnly.lazyPostStatePending());
        EditorHistoryMetadataRegistry.registerObservedSwing(textEdit, textAfterOnly);

        final SwingUndoDecoderRegistry.SwingDecodeResult mergedText =
                EditorHistoryMetadataRegistry.observedSwing(textEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, mergedText.detail().detailLevel());
        assertFalse(mergedText.lazyPostStatePending());
        assertEquals(
                Optional.of("textLayer"), mergedText.detail().changes().get(0).property());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "TEXT_LAYER_SUMMARY",
                        "Before",
                        "20.0",
                        "0.0",
                        "0",
                        HistoryVocabulary.encodeBoolean(false),
                        unknown,
                        unknown)),
                mergedText.detail().changes().get(0).before());
        assertEquals(
                Optional.of(HistoryVocabulary.encodeValueToken(
                        "TEXT_LAYER_SUMMARY",
                        "After",
                        "28.0",
                        "1.0",
                        "1",
                        HistoryVocabulary.encodeBoolean(true),
                        unknown,
                        unknown)),
                mergedText.detail().changes().get(0).after());
    }

    @Test
    void undoneLazyPostStateEditDecodesOnceAndSuppressesNoOpMetadataEpochIncrement() throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector colorClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.class");
        final StaticSelector colorAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-0.after");
        final StaticSelector colorBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-1.before");
        final StaticSelector colorTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-2.target");
        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");
        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");

        defineBeanWithFields(loader, idValueSel.ownerInternalName(), List.of(idValueSel));
        final Class<?> paramIdClass = defineSubclassBean(
                loader,
                colorTargetSel
                        .descriptor()
                        .substring(1, colorTargetSel.descriptor().length() - 1),
                idValueSel.ownerInternalName());
        final Object paramId = paramIdClass.getDeclaredConstructor().newInstance();
        paramIdClass.getSuperclass().getField(idValueSel.memberName()).set(paramId, "ParamClearNull");

        final Class<?> colorType = defineBeanWithMethods(
                loader,
                redSel.ownerInternalName(),
                Map.of(
                        redSel.memberName(), redSel.descriptor(),
                        greenSel.memberName(), greenSel.descriptor(),
                        blueSel.memberName(), blueSel.descriptor(),
                        alphaSel.memberName(), alphaSel.descriptor()));
        final Object beforeColor = colorType.getDeclaredConstructor().newInstance();
        setField(beforeColor, redSel.memberName() + "_val", 0.75f);
        setField(beforeColor, greenSel.memberName() + "_val", 0.5f);
        setField(beforeColor, blueSel.memberName() + "_val", 0.25f);
        setField(beforeColor, alphaSel.memberName() + "_val", 1.0f);

        final Class<?> colorEditClass = defineUndoEditWithFields(
                loader,
                colorClassSel.ownerInternalName(),
                "Clear Color Edit",
                List.of(colorAfterSel, colorBeforeSel, colorTargetSel));

        final Object edit = colorEditClass.getDeclaredConstructor().newInstance();
        final UndoableEdit undoable = (UndoableEdit) edit;
        setField(edit, colorTargetSel.memberName(), paramId);
        setField(edit, colorBeforeSel.memberName(), beforeColor);
        // after remains null even after undo(), simulating an edit that legitimately retains lazyPostStatePending=true

        final AtomicLong decodeCount = new AtomicLong();
        final SwingUndoDecoderRegistry.SwingDecodeResult first = EditorHistorySnapshotSupport.resolveSwingDecode(
                resolver, registry, decodeCount, edit, EditorHistoryMetadataRegistry.metadata(edit), false);
        assertEquals(1L, decodeCount.get());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, first.detail().detailLevel());
        assertTrue(first.lazyPostStatePending());

        // Subsequent projections before undo() must hit cache without re-decoding
        for (int i = 0; i < 5; i++) {
            EditorHistorySnapshotSupport.resolveSwingDecode(
                    resolver, registry, decodeCount, edit, EditorHistoryMetadataRegistry.metadata(edit), false);
        }
        assertEquals(1L, decodeCount.get(), "pre-undo projections must reuse cached PARTIAL");

        // Undo edit without populating after (remains null -> lazyPostStatePending stays true)
        undoable.undo();
        final long epochBeforeUndoRefresh = EditorHistoryMetadataRegistry.metadataEpoch();

        // First projection after undo() triggers exactly one edge-triggered decode; unchanged result suppresses epoch
        final SwingUndoDecoderRegistry.SwingDecodeResult afterUndoFirst =
                EditorHistorySnapshotSupport.resolveSwingDecode(
                        resolver, registry, decodeCount, edit, EditorHistoryMetadataRegistry.metadata(edit), false);
        assertEquals(2L, decodeCount.get(), "first projection after undo() must decode once on capability edge");
        assertTrue(afterUndoFirst.lazyPostStatePending());
        assertEquals(
                epochBeforeUndoRefresh,
                EditorHistoryMetadataRegistry.metadataEpoch(),
                "semantically unchanged cacheSwingDecode must not increment METADATA_EPOCH");

        // Repeated projections while undone must not re-decode or increment METADATA_EPOCH
        for (int i = 0; i < 10; i++) {
            EditorHistorySnapshotSupport.resolveSwingDecode(
                    resolver, registry, decodeCount, edit, EditorHistoryMetadataRegistry.metadata(edit), false);
        }
        assertEquals(2L, decodeCount.get(), "subsequent projections while undone must not re-decode");
        assertEquals(
                epochBeforeUndoRefresh,
                EditorHistoryMetadataRegistry.metadataEpoch(),
                "repeated projections while undone must not increment METADATA_EPOCH");

        // Even after a global Swing undo transition bump, only one refresh occurs and unchanged write keeps epoch flat
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        final long epochAfterTransition = EditorHistoryMetadataRegistry.metadataEpoch();
        EditorHistorySnapshotSupport.resolveSwingDecode(
                resolver, registry, decodeCount, edit, EditorHistoryMetadataRegistry.metadata(edit), false);
        assertEquals(3L, decodeCount.get(), "new SWING_UNDO_GENERATION triggers a single edge refresh");
        assertEquals(
                epochAfterTransition,
                EditorHistoryMetadataRegistry.metadataEpoch(),
                "unchanged re-decode after SWING_UNDO_GENERATION must not increment METADATA_EPOCH");
        for (int i = 0; i < 5; i++) {
            EditorHistorySnapshotSupport.resolveSwingDecode(
                    resolver, registry, decodeCount, edit, EditorHistoryMetadataRegistry.metadata(edit), false);
        }
        assertEquals(3L, decodeCount.get(), "projections after generation watermark update must hit cache");
    }

    @Test
    void multiChangeBeforeOnlyAndUninstrumentedUndoRedoTriggerSingleEdgeRefreshAndUpgradeToFull() {
        final HistoryTarget targetA = new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty());
        final HistoryTarget targetB = new HistoryTarget("DESIGN_LAYER", Optional.of("L2"), Optional.empty());
        final HistoryEntryDetail multiChangeAfterOnlyDetail = new HistoryEntryDetail(
                "Multi-change edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(targetA, targetB),
                List.of(
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(0),
                                Optional.of("opacity"),
                                Optional.empty(),
                                Optional.of("0.8"),
                                OBJECT_CONTEXT),
                        new HistoryChange(
                                HistoryChange.Operation.SET,
                                Optional.of(1),
                                Optional.of("visible"),
                                Optional.empty(),
                                Optional.of("true"),
                                OBJECT_CONTEXT)),
                Optional.empty(),
                Optional.of("history.swing.compound.partial"));
        final SwingUndoDecoderRegistry.SwingDecodeResult multiChangePending =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", multiChangeAfterOnlyDetail, true, true);
        final SwingUndoDecoderRegistry.SwingDecodeResult multiChangeFull =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.DESIGN_LAYER",
                        true,
                        "SWING.DESIGN_LAYER",
                        new HistoryEntryDetail(
                                "Multi-change edit",
                                HistoryAction.DetailLevel.FULL,
                                HistoryOrigin.hostUnattributed(),
                                List.of(targetA, targetB),
                                List.of(
                                        HistoryChange.set(0, "opacity", "0.5", "0.8"),
                                        HistoryChange.set(1, "visible", "false", "true")),
                                Optional.empty(),
                                Optional.empty()),
                        true,
                        false);

        // 1) Multi-change (changes.size() > 1) edit first observed while undone -> direct redo() without
        // recordSwingUndoTransition() must invalidate via (canUndo, canRedo) edge detection and upgrade to FULL
        final AbstractUndoableEdit undoneMultiEdit = new AbstractUndoableEdit();
        undoneMultiEdit.undo();
        EditorHistoryMetadataRegistry.cacheSwingDecode(undoneMultiEdit, multiChangePending);
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, undoneMultiEdit, multiChangePending, false, false),
                "multi-change pending edit must stay cached while undone");

        undoneMultiEdit.redo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, undoneMultiEdit, multiChangePending, false, false),
                "direct redo() without recordSwingUndoTransition() must invalidate multi-change pending cache");

        final long epochBeforeUpgrade = EditorHistoryMetadataRegistry.metadataEpoch();
        EditorHistoryMetadataRegistry.cacheSwingDecode(undoneMultiEdit, multiChangeFull);
        assertEquals(
                epochBeforeUpgrade + 1L,
                EditorHistoryMetadataRegistry.metadataEpoch(),
                "PARTIAL -> FULL upgrade must increment METADATA_EPOCH");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                EditorHistoryMetadataRegistry.observedSwing(undoneMultiEdit)
                        .orElseThrow()
                        .detail()
                        .detailLevel());
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(null, undoneMultiEdit, multiChangeFull, false, false));

        // 2) Multi-change edit first observed before undo() -> direct undo() without recordSwingUndoTransition()
        final AbstractUndoableEdit activeMultiEdit = new AbstractUndoableEdit();
        EditorHistoryMetadataRegistry.cacheSwingDecode(activeMultiEdit, multiChangePending);
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                null, activeMultiEdit, multiChangePending, false, false));
        activeMultiEdit.undo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, activeMultiEdit, multiChangePending, false, false),
                "direct undo() without recordSwingUndoTransition() must invalidate multi-change pending cache");
    }

    @Test
    void throwingHostCanUndoOrCanRedoFailsClosedAndKeepsCachedSwingDecode() {
        final boolean[] shouldThrow = {false};
        final AbstractUndoableEdit flakyEdit = new AbstractUndoableEdit() {
            @Override
            public boolean canUndo() {
                if (shouldThrow[0]) {
                    throw new IllegalStateException("host canUndo failed");
                }
                return super.canUndo();
            }

            @Override
            public boolean canRedo() {
                if (shouldThrow[0]) {
                    throw new IllegalStateException("host canRedo failed");
                }
                return super.canRedo();
            }
        };
        final SwingUndoDecoderRegistry.SwingDecodeResult partialPending =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "SWING.MOVIE_TRACK",
                        true,
                        "SWING.MOVIE_TRACK",
                        partialDetail("history.swing.movie-track.bounds-partial"),
                        true,
                        true);

        EditorHistoryMetadataRegistry.cacheSwingDecode(flakyEdit, partialPending);
        shouldThrow[0] = true;

        assertEquals(
                EditorHistoryMetadataRegistry.SwingUndoCapabilities.UNKNOWN,
                EditorHistoryMetadataRegistry.SwingUndoCapabilities.capture(flakyEdit));
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(null, flakyEdit, partialPending, false, false),
                "host canUndo()/canRedo() RuntimeException must fail closed and retain cached decode");
    }

    private static Class<?> defineBeanWithDoubleMethods(
            final DynamicClassLoader loader,
            final String internalName,
            final List<String> doubleGetters,
            final String keyFramesGetter) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        for (final String methodName : doubleGetters) {
            cw.visitField(Opcodes.ACC_PUBLIC, methodName + "_val", "D", null, null)
                    .visitEnd();
            final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, methodName, "()D", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, internalName, methodName + "_val", "D");
            mv.visitInsn(Opcodes.DRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        cw.visitField(Opcodes.ACC_PUBLIC, keyFramesGetter + "_val", "[I", null, null)
                .visitEnd();
        final MethodVisitor kf = cw.visitMethod(Opcodes.ACC_PUBLIC, keyFramesGetter, "()[I", null, null);
        kf.visitCode();
        kf.visitVarInsn(Opcodes.ALOAD, 0);
        kf.visitFieldInsn(Opcodes.GETFIELD, internalName, keyFramesGetter + "_val", "[I");
        kf.visitInsn(Opcodes.ARETURN);
        kf.visitMaxs(0, 0);
        kf.visitEnd();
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

    @Test
    void singleChildHoistedCompoundEditMergesInBothOrdersAndStaysFullAcrossUndoRedo() {
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty());
        final HistoryEntryDetail beforeChild = partialSetDetail(
                target,
                "layerState",
                Optional.of("beforeState"),
                Optional.empty(),
                "history.swing.design-layer.state-partial");
        final HistoryEntryDetail afterChild = partialSetDetail(
                target,
                "layerState",
                Optional.empty(),
                Optional.of("afterState"),
                "history.swing.design-layer.state-partial");

        final SwingUndoDecoderRegistry.SwingDecodeResult hoistedBefore = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", hoistedSingleChildDetail(beforeChild), true, true);
        final SwingUndoDecoderRegistry.SwingDecodeResult hoistedAfter = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", hoistedSingleChildDetail(afterChild), true, true);

        // 1) Forward order: before-only cached -> undo() invalidates -> after-only merges to FULL
        final CompoundEdit forwardEdit = new CompoundEdit();
        forwardEdit.addEdit(new AbstractUndoableEdit());
        forwardEdit.end();

        EditorHistoryMetadataRegistry.registerObservedSwing(forwardEdit, hoistedBefore);
        final EditorHistoryMetadataRegistry.EntryMetadata preUndoMeta =
                EditorHistoryMetadataRegistry.metadata(forwardEdit);
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                null, forwardEdit, preUndoMeta.observedSwing().orElseThrow(), false, false));

        forwardEdit.undo();
        assertFalse(EditorHistorySnapshotSupport.swingObservedUsable(
                null, forwardEdit, preUndoMeta.observedSwing().orElseThrow(), false, false));
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.cacheSwingDecode(forwardEdit, hoistedAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult mergedForward =
                EditorHistoryMetadataRegistry.observedSwing(forwardEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, mergedForward.detail().detailLevel());
        assertFalse(mergedForward.lazyPostStatePending());
        assertTrue(mergedForward.detail().degradationCode().isEmpty());
        assertEquals(
                Optional.of("beforeState"),
                mergedForward.detail().changes().get(0).before());
        assertEquals(
                Optional.of("afterState"),
                mergedForward.detail().changes().get(0).after());
        final HistoryEntryDetail mergedForwardChild =
                mergedForward.detail().group().orElseThrow().children().get(0);
        assertEquals(HistoryAction.DetailLevel.FULL, mergedForwardChild.detailLevel());
        assertTrue(mergedForwardChild.degradationCode().isEmpty());
        assertEquals(
                Optional.of("beforeState"), mergedForwardChild.changes().get(0).before());
        assertEquals(
                Optional.of("afterState"), mergedForwardChild.changes().get(0).after());

        // Repeated redo()/undo() must never downgrade
        forwardEdit.redo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.cacheSwingDecode(forwardEdit, hoistedBefore);
        forwardEdit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        EditorHistoryMetadataRegistry.registerObservedSwing(forwardEdit, hoistedAfter);

        final SwingUndoDecoderRegistry.SwingDecodeResult retainedForward =
                EditorHistoryMetadataRegistry.observedSwing(forwardEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, retainedForward.detail().detailLevel());
        assertFalse(retainedForward.lazyPostStatePending());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                retainedForward.detail().group().orElseThrow().children().get(0).detailLevel());

        // 2) Reverse order: first observed while already undone (after-only) -> redo() invalidates -> before-only
        // merges
        final CompoundEdit reverseEdit = new CompoundEdit();
        reverseEdit.addEdit(new AbstractUndoableEdit());
        reverseEdit.end();
        reverseEdit.undo();

        EditorHistoryMetadataRegistry.cacheSwingDecode(reverseEdit, hoistedAfter);
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(null, reverseEdit, hoistedAfter, false, false),
                "undone single-child hoisted after-only cache must stay usable while undone");

        reverseEdit.redo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(null, reverseEdit, hoistedAfter, false, false),
                "undone single-child hoisted after-only cache must invalidate once canUndo() becomes true after redo()");
        EditorHistoryMetadataRegistry.cacheSwingDecode(reverseEdit, hoistedBefore);

        final SwingUndoDecoderRegistry.SwingDecodeResult mergedReverse =
                EditorHistoryMetadataRegistry.observedSwing(reverseEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, mergedReverse.detail().detailLevel());
        assertFalse(mergedReverse.lazyPostStatePending());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                mergedReverse.detail().group().orElseThrow().children().get(0).detailLevel());
        assertEquals(
                Optional.of("beforeState"),
                mergedReverse.detail().changes().get(0).before());
        assertEquals(
                Optional.of("afterState"),
                mergedReverse.detail().changes().get(0).after());
    }

    @Test
    void multiChildAndNestedCompoundEditMergesComplementaryChildrenAndInvalidatesOnRedo() {
        final HistoryTarget targetA = new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty());
        final HistoryTarget targetB = new HistoryTarget("DESIGN_LAYER", Optional.of("L2"), Optional.empty());
        final HistoryTarget targetC = new HistoryTarget("SWING_STATE", Optional.of("S1"), Optional.empty());

        final HistoryEntryDetail staticFull = fullDetail("orig0", "next0");
        final HistoryEntryDetail childABefore =
                partialSetDetail(targetA, "layerState", Optional.of("A_before"), Optional.empty(), "history.swing.a");
        final HistoryEntryDetail childAAfter =
                partialSetDetail(targetA, "layerState", Optional.empty(), Optional.of("A_after"), "history.swing.a");
        final HistoryEntryDetail childBBefore =
                partialSetDetail(targetB, "layerState", Optional.of("B_before"), Optional.empty(), "history.swing.b");
        final HistoryEntryDetail childBAfter =
                partialSetDetail(targetB, "layerState", Optional.empty(), Optional.of("B_after"), "history.swing.b");
        final HistoryEntryDetail nestedChildBefore =
                partialSetDetail(targetC, "state", Optional.of("C_before"), Optional.empty(), "history.swing.c");
        final HistoryEntryDetail nestedChildAfter =
                partialSetDetail(targetC, "state", Optional.empty(), Optional.of("C_after"), "history.swing.c");

        final HistoryEntryDetail nestedGroupBefore =
                compoundDetail(List.of(staticFull, nestedChildBefore), false, "history.swing.compound-partial");
        final HistoryEntryDetail nestedGroupAfter =
                compoundDetail(List.of(staticFull, nestedChildAfter), false, "history.swing.compound-partial");

        // Multi-child + 2-level nested compound observed first while undone (after-only)
        final CompoundEdit nestedCompoundEdit = new CompoundEdit();
        nestedCompoundEdit.addEdit(new AbstractUndoableEdit());
        nestedCompoundEdit.addEdit(new AbstractUndoableEdit());
        nestedCompoundEdit.end();
        nestedCompoundEdit.undo();

        final SwingUndoDecoderRegistry.SwingDecodeResult undoneMultiAfter =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "Compound",
                        true,
                        "SWING.DESIGN_LAYER",
                        compoundDetail(
                                List.of(staticFull, childAAfter, nestedGroupAfter),
                                false,
                                "history.swing.compound-partial"),
                        true,
                        true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(nestedCompoundEdit, undoneMultiAfter);

        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, nestedCompoundEdit, undoneMultiAfter, false, false),
                "multi-child after-only compound cache must stay usable while undone");

        // Redo transitions canUndo() -> true; recursive isPendingBeforeOnly must invalidate cache
        nestedCompoundEdit.redo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        null, nestedCompoundEdit, undoneMultiAfter, false, false),
                "multi-child after-only compound cache must invalidate on redo() via recursive isPendingBeforeOnly");

        final SwingUndoDecoderRegistry.SwingDecodeResult redoneMultiBefore =
                new SwingUndoDecoderRegistry.SwingDecodeResult(
                        "Compound",
                        true,
                        "SWING.DESIGN_LAYER",
                        compoundDetail(
                                List.of(staticFull, childABefore, nestedGroupBefore),
                                false,
                                "history.swing.compound-partial"),
                        true,
                        true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(nestedCompoundEdit, redoneMultiBefore);

        final SwingUndoDecoderRegistry.SwingDecodeResult mergedAll =
                EditorHistoryMetadataRegistry.observedSwing(nestedCompoundEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, mergedAll.detail().detailLevel());
        assertFalse(mergedAll.lazyPostStatePending());
        assertTrue(mergedAll.detail().degradationCode().isEmpty());
        final List<HistoryEntryDetail> mergedChildren =
                mergedAll.detail().group().orElseThrow().children();
        assertEquals(3, mergedChildren.size());
        assertEquals(HistoryAction.DetailLevel.FULL, mergedChildren.get(0).detailLevel());
        assertEquals(HistoryAction.DetailLevel.FULL, mergedChildren.get(1).detailLevel());
        assertEquals(
                Optional.of("A_before"), mergedChildren.get(1).changes().get(0).before());
        assertEquals(
                Optional.of("A_after"), mergedChildren.get(1).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, mergedChildren.get(2).detailLevel());
        final HistoryEntryDetail mergedNestedLeaf =
                mergedChildren.get(2).group().orElseThrow().children().get(1);
        assertEquals(HistoryAction.DetailLevel.FULL, mergedNestedLeaf.detailLevel());
        assertEquals(Optional.of("C_before"), mergedNestedLeaf.changes().get(0).before());
        assertEquals(Optional.of("C_after"), mergedNestedLeaf.changes().get(0).after());

        // Partial progress: child 0 merges to FULL while child 1 remains PARTIAL -> merged child 0 is preserved
        final CompoundEdit partialProgressEdit = new CompoundEdit();
        partialProgressEdit.addEdit(new AbstractUndoableEdit());
        partialProgressEdit.end();

        final SwingUndoDecoderRegistry.SwingDecodeResult step1 = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                compoundDetail(List.of(childABefore, childBBefore), false, "history.swing.compound-partial"),
                true,
                true);
        final SwingUndoDecoderRegistry.SwingDecodeResult step2 = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                compoundDetail(List.of(childAAfter, childBBefore), false, "history.swing.compound-partial"),
                true,
                true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(partialProgressEdit, step1);
        EditorHistoryMetadataRegistry.cacheSwingDecode(partialProgressEdit, step2);

        final SwingUndoDecoderRegistry.SwingDecodeResult afterStep2 =
                EditorHistoryMetadataRegistry.observedSwing(partialProgressEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, afterStep2.detail().detailLevel());
        assertTrue(afterStep2.lazyPostStatePending());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                afterStep2.detail().group().orElseThrow().children().get(0).detailLevel());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                afterStep2.detail().group().orElseThrow().children().get(1).detailLevel());

        // Next update completes child 1 while child 0 degrades to before-only -> child 0 stays FULL, parent becomes
        // FULL
        final SwingUndoDecoderRegistry.SwingDecodeResult step3 = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                compoundDetail(List.of(childABefore, childBAfter), false, "history.swing.compound-partial"),
                true,
                true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(partialProgressEdit, step3);
        final SwingUndoDecoderRegistry.SwingDecodeResult afterStep3 =
                EditorHistoryMetadataRegistry.observedSwing(partialProgressEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, afterStep3.detail().detailLevel());
        assertFalse(afterStep3.lazyPostStatePending());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                afterStep3.detail().group().orElseThrow().children().get(0).detailLevel());
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                afterStep3.detail().group().orElseThrow().children().get(1).detailLevel());
    }

    @Test
    void truncatedOrChildCountChangedCompoundEditFailsClosedWithoutMisalignedMerge() {
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty());
        final HistoryEntryDetail childBefore =
                partialSetDetail(target, "layerState", Optional.of("beforeVal"), Optional.empty(), "history.swing.p");
        final HistoryEntryDetail childAfter =
                partialSetDetail(target, "layerState", Optional.empty(), Optional.of("afterVal"), "history.swing.p");

        // 1) Truncated group must not merge
        final AbstractUndoableEdit truncatedEdit = new AbstractUndoableEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult truncBefore = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                new HistoryEntryDetail(
                        "Compound",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(childBefore), true)),
                        Optional.of("history.swing.compound-partial")),
                true,
                true);
        final SwingUndoDecoderRegistry.SwingDecodeResult truncAfter = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                new HistoryEntryDetail(
                        "Compound",
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.of(),
                        List.of(),
                        Optional.of(new HistoryGroup(Optional.empty(), 2, List.of(childAfter), true)),
                        Optional.of("history.swing.compound-partial")),
                true,
                true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(truncatedEdit, truncBefore);
        EditorHistoryMetadataRegistry.cacheSwingDecode(truncatedEdit, truncAfter);
        final SwingUndoDecoderRegistry.SwingDecodeResult truncStored =
                EditorHistoryMetadataRegistry.observedSwing(truncatedEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, truncStored.detail().detailLevel());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                truncStored.detail().group().orElseThrow().children().get(0).detailLevel());

        // 2) Child count mismatch (dynamic append) must fail closed without cross-index merge
        final AbstractUndoableEdit grownEdit = new AbstractUndoableEdit();
        final SwingUndoDecoderRegistry.SwingDecodeResult oneChild = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                compoundDetail(List.of(childBefore), false, "history.swing.compound-partial"),
                true,
                true);
        final SwingUndoDecoderRegistry.SwingDecodeResult twoChildren = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Compound",
                true,
                "SWING.DESIGN_LAYER",
                compoundDetail(List.of(childAfter, childAfter), false, "history.swing.compound-partial"),
                true,
                true);
        EditorHistoryMetadataRegistry.cacheSwingDecode(grownEdit, oneChild);
        EditorHistoryMetadataRegistry.cacheSwingDecode(grownEdit, twoChildren);
        final SwingUndoDecoderRegistry.SwingDecodeResult grownStored =
                EditorHistoryMetadataRegistry.observedSwing(grownEdit).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.PARTIAL, grownStored.detail().detailLevel());
        assertEquals(2, grownStored.detail().group().orElseThrow().observedChildCount());
        assertEquals(
                HistoryAction.DetailLevel.PARTIAL,
                grownStored.detail().group().orElseThrow().children().get(0).detailLevel());
    }

    @Test
    void compoundEditWithRepeatedSameTargetWithholdsEarlierChildAndUpgradesToTruePostStateAfterUndo() throws Exception {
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
        final Object track = trackType.getDeclaredConstructor().newInstance();
        // Final live track start after step 1 (10 -> 40) and step 2 (40 -> 90)
        setField(track, startMethodSel.memberName() + "_val", 90);

        final Class<?> compoundClass = defineUndoEditWithFields(
                loader, compoundClassSel.ownerInternalName(), "Compound", List.of(compoundEditsSel));
        final Class<?> startEditClass = defineUndoEditWithFields(
                loader,
                startClassSel.ownerInternalName(),
                "Start",
                List.of(startTrackSel, startBeforeSel, startAfterSel));

        final Object step1 = startEditClass.getDeclaredConstructor().newInstance();
        setField(step1, startTrackSel.memberName(), track);
        setField(step1, startBeforeSel.memberName(), 10);

        final Object step2 = startEditClass.getDeclaredConstructor().newInstance();
        setField(step2, startTrackSel.memberName(), track);
        setField(step2, startBeforeSel.memberName(), 40);

        final Object compound = compoundClass.getDeclaredConstructor().newInstance();
        setField(compound, compoundEditsSel.memberName(), new java.util.ArrayList<>(List.of(step1, step2)));

        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        // 1) ADD_EDIT_TIP: earlier writer suppressed to PARTIAL (lazyPostStatePending=true), later writer FULL
        final SwingUndoDecoderRegistry.SwingDecodeResult tipDecoded =
                registry.decode(resolver, compound, SwingUndoDecodeContext.ADD_EDIT_TIP);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, tipDecoded.detail().detailLevel());
        assertTrue(tipDecoded.lazyPostStatePending());
        final List<HistoryEntryDetail> tipChildren =
                tipDecoded.detail().group().orElseThrow().children();
        assertEquals(2, tipChildren.size());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, tipChildren.get(0).detailLevel());
        assertEquals(Optional.of("10"), tipChildren.get(0).changes().get(0).before());
        assertEquals(Optional.empty(), tipChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, tipChildren.get(1).detailLevel());
        assertEquals(Optional.of("40"), tipChildren.get(1).changes().get(0).before());
        assertEquals(Optional.of("90"), tipChildren.get(1).changes().get(0).after());

        EditorHistoryMetadataRegistry.registerObservedSwing(compound, tipDecoded);
        final EditorHistoryMetadataRegistry.EntryMetadata preUndoMeta =
                EditorHistoryMetadataRegistry.metadata(compound);
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                resolver, compound, preUndoMeta.observedSwing().orElseThrow(), false, false));

        // 2) Host undo() populates real after fields (step2: 90, step1: 40) and bumps swing undo generation
        setField(step2, startAfterSel.memberName(), 90);
        ((UndoableEdit) step2).undo();
        setField(step1, startAfterSel.memberName(), 40);
        ((UndoableEdit) step1).undo();
        ((UndoableEdit) compound).undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();

        final boolean transitionObserved =
                preUndoMeta.observedSwingUndoGeneration() != EditorHistoryMetadataRegistry.swingUndoGeneration();
        assertTrue(transitionObserved);
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(
                        resolver, compound, preUndoMeta.observedSwing().orElseThrow(), false, transitionObserved),
                "compound with withheld earlier writer must invalidate after undo() to refresh true post-state");

        // 3) Re-decode under SNAPSHOT_PROJECTION upgrades compound to FULL with accurate intermediate value 40
        final SwingUndoDecoderRegistry.SwingDecodeResult postUndoDecoded =
                registry.decode(resolver, compound, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        EditorHistoryMetadataRegistry.cacheSwingDecode(compound, postUndoDecoded);

        final SwingUndoDecoderRegistry.SwingDecodeResult upgraded =
                EditorHistoryMetadataRegistry.observedSwing(compound).orElseThrow();
        assertEquals(HistoryAction.DetailLevel.FULL, upgraded.detail().detailLevel());
        assertFalse(upgraded.lazyPostStatePending());
        assertTrue(upgraded.detail().degradationCode().isEmpty());
        final List<HistoryEntryDetail> upgradedChildren =
                upgraded.detail().group().orElseThrow().children();
        assertEquals(2, upgradedChildren.size());
        assertEquals(HistoryAction.DetailLevel.FULL, upgradedChildren.get(0).detailLevel());
        assertEquals(Optional.of("10"), upgradedChildren.get(0).changes().get(0).before());
        assertEquals(Optional.of("40"), upgradedChildren.get(0).changes().get(0).after());
        assertEquals(HistoryAction.DetailLevel.FULL, upgradedChildren.get(1).detailLevel());
        assertEquals(Optional.of("40"), upgradedChildren.get(1).changes().get(0).before());
        assertEquals(Optional.of("90"), upgradedChildren.get(1).changes().get(0).after());
    }

    @Test
    void swingSnapshotInvalidatesCachedPartialOnUndoTransitionAndUpgradesToFullWithoutStackPointerChange()
            throws Exception {
        final DynamicClassLoader loader = new DynamicClassLoader();
        final VerifiedMemberResolver resolver =
                EditorSwingHistorySliceLoader.loadForVersion(VERSION, loader).orElseThrow();
        final SwingUndoDecoderRegistry registry = new SwingUndoDecoderRegistry();

        final StaticSelector colorClassSel =
                resolver.verifiedSelector("cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.class");
        final StaticSelector colorAfterSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-0.after");
        final StaticSelector colorBeforeSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-1.before");
        final StaticSelector colorTargetSel = resolver.verifiedSelector(
                "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-2.target");
        final StaticSelector idValueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.id.value");
        final StaticSelector redSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.red");
        final StaticSelector greenSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.green");
        final StaticSelector blueSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.blue");
        final StaticSelector alphaSel = resolver.verifiedSelector("cubism.editor-swing-history.summary.ld-color.alpha");

        defineBeanWithFields(loader, idValueSel.ownerInternalName(), List.of(idValueSel));
        final Class<?> paramIdClass = defineSubclassBean(
                loader,
                colorTargetSel
                        .descriptor()
                        .substring(1, colorTargetSel.descriptor().length() - 1),
                idValueSel.ownerInternalName());
        final Object paramId = paramIdClass.getDeclaredConstructor().newInstance();
        paramIdClass.getSuperclass().getField(idValueSel.memberName()).set(paramId, "ParamEpochUpgrade");

        final Class<?> colorType = defineBeanWithMethods(
                loader,
                redSel.ownerInternalName(),
                Map.of(
                        redSel.memberName(), redSel.descriptor(),
                        greenSel.memberName(), greenSel.descriptor(),
                        blueSel.memberName(), blueSel.descriptor(),
                        alphaSel.memberName(), alphaSel.descriptor()));
        final Object beforeColor = colorType.getDeclaredConstructor().newInstance();
        setField(beforeColor, redSel.memberName() + "_val", 1.0f);
        setField(beforeColor, greenSel.memberName() + "_val", 0.25f);
        setField(beforeColor, blueSel.memberName() + "_val", 0.0f);
        setField(beforeColor, alphaSel.memberName() + "_val", 1.0f);
        final Object afterColor = colorType.getDeclaredConstructor().newInstance();
        setField(afterColor, redSel.memberName() + "_val", 0.0f);
        setField(afterColor, greenSel.memberName() + "_val", 0.5f);
        setField(afterColor, blueSel.memberName() + "_val", 1.0f);
        setField(afterColor, alphaSel.memberName() + "_val", 1.0f);

        final Class<?> colorEditClass = defineUndoEditWithFields(
                loader,
                colorClassSel.ownerInternalName(),
                "Legacy Color Edit",
                List.of(colorAfterSel, colorBeforeSel, colorTargetSel));

        final Object edit = colorEditClass.getDeclaredConstructor().newInstance();
        final UndoableEdit undoable = (UndoableEdit) edit;
        setField(edit, colorTargetSel.memberName(), paramId);
        setField(edit, colorBeforeSel.memberName(), beforeColor);

        final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnly =
                registry.decode(resolver, edit, SwingUndoDecodeContext.SNAPSHOT_PROJECTION);
        assertEquals(HistoryAction.DetailLevel.PARTIAL, beforeOnly.detail().detailLevel());
        assertTrue(beforeOnly.lazyPostStatePending());
        EditorHistoryMetadataRegistry.registerObservedSwing(edit, beforeOnly);

        final UndoManager manager = new UndoManager();
        manager.addEdit(undoable);

        final EditorHistorySnapshotProvider provider = new EditorHistorySnapshotProvider(Optional::empty, () -> 51L);
        provider.recordShadowSwingAddEdit(manager, undoable);

        final HistorySnapshot initial = provider.swingSnapshot(manager, resolver);
        assertEquals(HistorySnapshot.Availability.AVAILABLE, initial.availability());
        assertEquals(1L, provider.swingProjectCount());
        assertEquals(HistoryAction.DetailLevel.PARTIAL, initial.entries().get(0).detailLevel());

        // Stable metadataEpoch hits clean cache
        final HistorySnapshot cachedHit = provider.swingSnapshot(manager, resolver);
        assertSame(initial, cachedHit);
        assertEquals(1L, provider.swingProjectCount());

        // Populate lazy after-state and bump metadataEpoch via recordSwingUndoTransition() without moving stack cursor
        setField(edit, colorBeforeSel.memberName(), null);
        setField(edit, colorAfterSel.memberName(), afterColor);
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();

        final HistorySnapshot upgraded = provider.swingSnapshot(manager, resolver);
        assertEquals(2L, provider.swingProjectCount());
        assertEquals(initial.revision() + 1, upgraded.revision());
        assertEquals(HistoryAction.DetailLevel.FULL, upgraded.entries().get(0).detailLevel());
        assertEquals(
                Optional.of("rgba(1.0,0.25,0.0,1.0)"),
                upgraded.entries().get(0).detail().changes().get(0).before());
        assertEquals(
                Optional.of("rgba(0.0,0.5,1.0,1.0)"),
                upgraded.entries().get(0).detail().changes().get(0).after());

        // Next read re-syncs metadataEpoch bumped by cacheSwingDecode during upgrade without advancing revision,
        // and the following read hits the clean cache in O(1)
        final HistorySnapshot synced = provider.swingSnapshot(manager, resolver);
        assertSame(upgraded, synced);
        final long countAfterSync = provider.swingProjectCount();
        final HistorySnapshot cleanHitAfterUpgrade = provider.swingSnapshot(manager, resolver);
        assertSame(upgraded, cleanHitAfterUpgrade);
        assertEquals(countAfterSync, provider.swingProjectCount());
    }

    private static HistoryEntryDetail hoistedSingleChildDetail(final HistoryEntryDetail child) {
        final HistoryGroup group = new HistoryGroup(Optional.empty(), 1, List.of(child), false);
        return new HistoryEntryDetail(
                child.summary(),
                child.detailLevel(),
                child.origin(),
                child.targets(),
                child.changes(),
                Optional.of(group),
                child.degradationCode());
    }

    private static HistoryEntryDetail compoundDetail(
            final List<HistoryEntryDetail> children, final boolean truncated, final String degradationCode) {
        final HistoryGroup group = new HistoryGroup(Optional.empty(), children.size(), children, truncated);
        return new HistoryEntryDetail(
                "Compound",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(group),
                Optional.of(degradationCode));
    }

    private static HistoryEntryDetail partialDetail(final String degradationCode) {
        return new HistoryEntryDetail(
                "Test edit",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty())),
                List.of(),
                Optional.empty(),
                Optional.of(degradationCode));
    }

    @Test
    void swingObservedUsableInvalidatesWhenDetailContainsPendingPostStateEvenIfFlagFalse() {
        final AbstractUndoableEdit leafEdit = new AbstractUndoableEdit();
        final HistoryEntryDetail pendingLeaf = partialDetail("history.detail.post-state-unavailable");
        // Construct with 5-arg constructor (lazyPostStatePending == false) to test the fallback check
        final SwingUndoDecoderRegistry.SwingDecodeResult cachedLeaf =
                new SwingUndoDecoderRegistry.SwingDecodeResult("SWING.BRIDGE", true, "SWING.BRIDGE", pendingLeaf, true);
        assertFalse(cachedLeaf.lazyPostStatePending());

        EditorHistoryMetadataRegistry.cacheSwingDecode(leafEdit, cachedLeaf);
        assertTrue(
                EditorHistorySnapshotSupport.swingObservedUsable(null, leafEdit, cachedLeaf, false, false),
                "pending detail should stay usable before undo/redo transition");
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(null, leafEdit, cachedLeaf, false, true),
                "pending detail must invalidate after undo generation bump even when lazyPostStatePending is false");

        // Capability flip without generation bump must also invalidate
        leafEdit.undo();
        assertFalse(
                EditorHistorySnapshotSupport.swingObservedUsable(null, leafEdit, cachedLeaf, false, false),
                "pending detail must invalidate when UndoableEdit capabilities flip");

        // Nested HistoryGroup containing a pending leaf must also trigger fallback invalidation
        final AbstractUndoableEdit groupedEdit = new AbstractUndoableEdit();
        final HistoryEntryDetail nestedPendingGroup =
                compoundDetail(List.of(pendingLeaf), false, "history.swing.compound-partial");
        final SwingUndoDecoderRegistry.SwingDecodeResult cachedGroup = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.COMPOUND", true, "SWING.COMPOUND", nestedPendingGroup, true);
        assertFalse(cachedGroup.lazyPostStatePending());
        EditorHistoryMetadataRegistry.cacheSwingDecode(groupedEdit, cachedGroup);
        assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(null, groupedEdit, cachedGroup, true, false));
        assertFalse(EditorHistorySnapshotSupport.swingObservedUsable(null, groupedEdit, cachedGroup, true, true));
    }

    @Test
    void nativeBridgeLazyPostStateRefreshesAfterUndoAndUpgradesToFull() throws Exception {
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                VERSION,
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS,
                                EditorTestFixtures.internal(BridgeWrapperEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS,
                                EditorTestFixtures.internal(BridgeWrapperEdit.class),
                                "a",
                                "L" + EditorTestFixtures.internal(BridgeAcUndoable.class) + ";",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS,
                                EditorTestFixtures.internal(BridgeCompoundEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS,
                                EditorTestFixtures.internal(BridgeCompoundEdit.class),
                                "children",
                                "Ljava/util/List;",
                                StaticSelector.ACCESS_PUBLIC)),
                SwingUndoLazyPostStateCacheTest.class.getClassLoader());

        final VerifiedMemberResolver nativeResolver = TestVerifiedResolvers.create(
                VERSION,
                EditorHistorySemanticSelectorContract.ADAPTER_SLICE_ID,
                Set.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID),
                Map.of(EditorHistorySemanticSelectorContract.CAPABILITY_ID, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                "cubism.editor-history.semantic.property.class",
                                EditorTestFixtures.internal(BridgePropertyUndo.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.name",
                                BridgePropertyUndo.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.object",
                                BridgePropertyUndo.class,
                                "getObj",
                                "()Ljava/lang/Object;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.property",
                                BridgePropertyUndo.class,
                                "getProperty",
                                "()Lkotlin/reflect/KMutableProperty1;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.can-redo",
                                BridgePropertyUndo.class,
                                "getCanRedo",
                                "()Z"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.previous",
                                BridgePropertyUndo.class,
                                "getPrevValue",
                                "()Ljava/lang/Object;"),
                        EditorTestFixtures.method(
                                "cubism.editor-history.semantic.property.post",
                                BridgePropertyUndo.class,
                                "getPostValue",
                                "()Ljava/lang/Object;"),
                        StaticSelector.classSelector(
                                "cubism.editor-model.parameter-source.class",
                                EditorTestFixtures.internal(BridgeParamSource.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-model.parameter-source.id",
                                BridgeParamSource.class,
                                "getId",
                                EditorTestFixtures.desc(BridgeHostId.class)),
                        EditorTestFixtures.method(
                                "cubism.editor-model.parameter-source.name",
                                BridgeParamSource.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                "cubism.editor-model.id.value",
                                BridgeHostId.class,
                                "getValue",
                                "()Ljava/lang/String;")),
                SwingUndoLazyPostStateCacheTest.class.getClassLoader());

        try (NativeHistoryDecoderRegistry nativeDecoders = new NativeHistoryDecoderRegistry();
                SwingUndoDecoderRegistry swingDecoders =
                        new SwingUndoDecoderRegistry(nativeDecoders, () -> Optional.of(nativeResolver))) {
            final BridgeParamSource param = new BridgeParamSource(new BridgeHostId("ParamEyeL"), "AfterName");
            final KMutableProperty1<BridgeParamSource, String> nameProp =
                    new TestKotlinMutableProperty<>("name", BridgeParamSource::getName);
            final BridgePropertyUndo nativeUndo = new BridgePropertyUndo("Rename", param, nameProp, "BeforeName");
            final BridgeWrapperEdit bridgeEdit = new BridgeWrapperEdit(nativeUndo);
            final AtomicLong decodeCount = new AtomicLong();

            // 1) Initial SNAPSHOT_PROJECTION caches PARTIAL(post-state-unavailable, lazyPostStatePending=true)
            final SwingUndoDecoderRegistry.SwingDecodeResult first = EditorHistorySnapshotSupport.resolveSwingDecode(
                    swingResolver,
                    swingDecoders,
                    decodeCount,
                    bridgeEdit,
                    EditorHistoryMetadataRegistry.metadata(bridgeEdit),
                    false);
            assertEquals(1L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.PARTIAL, first.detail().detailLevel());
            assertEquals(
                    Optional.of("history.detail.post-state-unavailable"),
                    first.detail().degradationCode());
            assertTrue(first.lazyPostStatePending());

            // 2) Repeated projection before undo reuses cache without re-decoding
            final SwingUndoDecoderRegistry.SwingDecodeResult cached = EditorHistorySnapshotSupport.resolveSwingDecode(
                    swingResolver,
                    swingDecoders,
                    decodeCount,
                    bridgeEdit,
                    EditorHistoryMetadataRegistry.metadata(bridgeEdit),
                    false);
            assertEquals(1L, decodeCount.get());
            assertEquals(first, cached);

            // 3) Host undo() populates postValue, flips canUndo/canRedo, and bumps SWING_UNDO_GENERATION
            bridgeEdit.undo();
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();
            final SwingUndoDecoderRegistry.SwingDecodeResult upgraded = EditorHistorySnapshotSupport.resolveSwingDecode(
                    swingResolver,
                    swingDecoders,
                    decodeCount,
                    bridgeEdit,
                    EditorHistoryMetadataRegistry.metadata(bridgeEdit),
                    false);
            assertEquals(2L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.FULL, upgraded.detail().detailLevel());
            assertFalse(upgraded.lazyPostStatePending());
            assertTrue(upgraded.detail().degradationCode().isEmpty());
            assertEquals(
                    Optional.of("BeforeName"),
                    upgraded.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("AfterName"), upgraded.detail().changes().get(0).after());

            // 4) Subsequent redo() preserves cached FULL without downgrading
            bridgeEdit.redo();
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();
            final SwingUndoDecoderRegistry.SwingDecodeResult afterRedo =
                    EditorHistorySnapshotSupport.resolveSwingDecode(
                            swingResolver,
                            swingDecoders,
                            decodeCount,
                            bridgeEdit,
                            EditorHistoryMetadataRegistry.metadata(bridgeEdit),
                            false);
            assertEquals(2L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.FULL, afterRedo.detail().detailLevel());
            assertFalse(afterRedo.lazyPostStatePending());

            // 5) CompoundEdit wrapping a bridged lazy edit also invalidates and upgrades to FULL after undo()
            final BridgeParamSource compoundParam =
                    new BridgeParamSource(new BridgeHostId("ParamEyeR"), "CompoundAfter");
            final BridgePropertyUndo compoundNative =
                    new BridgePropertyUndo("RenameCompound", compoundParam, nameProp, "CompoundBefore");
            final BridgeWrapperEdit compoundBridge = new BridgeWrapperEdit(compoundNative);
            final BridgeCompoundEdit compoundEdit = new BridgeCompoundEdit(List.of(compoundBridge));

            final SwingUndoDecoderRegistry.SwingDecodeResult compoundFirst =
                    EditorHistorySnapshotSupport.resolveSwingDecode(
                            swingResolver,
                            swingDecoders,
                            decodeCount,
                            compoundEdit,
                            EditorHistoryMetadataRegistry.metadata(compoundEdit),
                            false);
            assertEquals(
                    HistoryAction.DetailLevel.PARTIAL, compoundFirst.detail().detailLevel());
            assertTrue(compoundFirst.lazyPostStatePending());

            compoundEdit.undo();
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();
            final SwingUndoDecoderRegistry.SwingDecodeResult compoundUpgraded =
                    EditorHistorySnapshotSupport.resolveSwingDecode(
                            swingResolver,
                            swingDecoders,
                            decodeCount,
                            compoundEdit,
                            EditorHistoryMetadataRegistry.metadata(compoundEdit),
                            false);
            assertEquals(
                    HistoryAction.DetailLevel.FULL, compoundUpgraded.detail().detailLevel());
            assertFalse(compoundUpgraded.lazyPostStatePending());
            assertEquals(
                    Optional.of("CompoundBefore"),
                    compoundUpgraded.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("CompoundAfter"),
                    compoundUpgraded.detail().changes().get(0).after());

            // 6) Complementary single-sided PARTIAL bridge results merge to FULL via mergeComplementaryPartial
            final AbstractUndoableEdit complementaryBridge = new AbstractUndoableEdit();
            final HistoryTarget paramTarget =
                    new HistoryTarget("PARAMETER", Optional.of("ParamMouth"), Optional.of("Mouth"));
            final SwingUndoDecoderRegistry.SwingDecodeResult beforeOnly =
                    new SwingUndoDecoderRegistry.SwingDecodeResult(
                            "SWING.BRIDGE",
                            true,
                            "SWING.BRIDGE",
                            partialSetDetail(
                                    paramTarget,
                                    "name",
                                    Optional.of("OldMouth"),
                                    Optional.empty(),
                                    "history.detail.post-state-unavailable"),
                            true,
                            true);
            final SwingUndoDecoderRegistry.SwingDecodeResult afterOnly = new SwingUndoDecoderRegistry.SwingDecodeResult(
                    "SWING.BRIDGE",
                    true,
                    "SWING.BRIDGE",
                    partialSetDetail(
                            paramTarget,
                            "name",
                            Optional.empty(),
                            Optional.of("NewMouth"),
                            "history.detail.post-state-unavailable"),
                    true,
                    true);
            EditorHistoryMetadataRegistry.cacheSwingDecode(complementaryBridge, beforeOnly);
            complementaryBridge.undo();
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();
            EditorHistoryMetadataRegistry.cacheSwingDecode(complementaryBridge, afterOnly);
            final SwingUndoDecoderRegistry.SwingDecodeResult merged = EditorHistoryMetadataRegistry.observedSwing(
                            complementaryBridge)
                    .orElseThrow();
            assertEquals(HistoryAction.DetailLevel.FULL, merged.detail().detailLevel());
            assertFalse(merged.lazyPostStatePending());
            assertTrue(merged.detail().degradationCode().isEmpty());
            assertEquals(
                    Optional.of("OldMouth"), merged.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("NewMouth"), merged.detail().changes().get(0).after());
        }
    }

    public static final class BridgeHostId {
        private final String value;

        BridgeHostId(final String value) {
            this.value = value;
        }

        public String getValue() {
            return value;
        }
    }

    public static final class BridgeParamSource {
        private final BridgeHostId id;
        private String name;

        BridgeParamSource(final BridgeHostId id, final String name) {
            this.id = id;
            this.name = name;
        }

        public BridgeHostId getId() {
            return id;
        }

        public String getName() {
            return name;
        }
    }

    public abstract static class BridgeAcUndoable {
        private final String name;

        BridgeAcUndoable(final String name) {
            this.name = name;
        }

        public String getName() {
            return name;
        }

        abstract void performUndo();

        abstract void performRedo();

        abstract boolean canUndoNative();

        abstract boolean canRedoNative();
    }

    public static final class BridgePropertyUndo extends BridgeAcUndoable {
        private final BridgeParamSource obj;
        private final KMutableProperty1<BridgeParamSource, String> property;
        private final String prevValue;
        private String postValue;
        private boolean canRedo;

        BridgePropertyUndo(
                final String name,
                final BridgeParamSource obj,
                final KMutableProperty1<BridgeParamSource, String> property,
                final String prevValue) {
            super(name);
            this.obj = obj;
            this.property = property;
            this.prevValue = prevValue;
            this.postValue = prevValue;
            this.canRedo = false;
        }

        public Object getObj() {
            return obj;
        }

        public KMutableProperty1<?, ?> getProperty() {
            return property;
        }

        public boolean getCanRedo() {
            return canRedo;
        }

        public Object getPrevValue() {
            return prevValue;
        }

        public Object getPostValue() {
            return postValue;
        }

        @Override
        void performUndo() {
            this.postValue = obj.getName();
            this.canRedo = true;
        }

        @Override
        void performRedo() {
            this.canRedo = false;
        }

        @Override
        boolean canUndoNative() {
            return !canRedo;
        }

        @Override
        boolean canRedoNative() {
            return canRedo;
        }
    }

    public static final class BridgeWrapperEdit extends AbstractUndoableEdit {
        public final BridgeAcUndoable a;

        BridgeWrapperEdit(final BridgeAcUndoable wrapped) {
            this.a = wrapped;
        }

        @Override
        public void undo() {
            super.undo();
            a.performUndo();
        }

        @Override
        public void redo() {
            super.redo();
            a.performRedo();
        }

        @Override
        public boolean canUndo() {
            return a.canUndoNative();
        }

        @Override
        public boolean canRedo() {
            return a.canRedoNative();
        }
    }

    public static final class BridgeCompoundEdit extends CompoundEdit {
        public final List<UndoableEdit> children;

        BridgeCompoundEdit(final List<UndoableEdit> children) {
            this.children = children;
            for (final UndoableEdit child : children) {
                addEdit(child);
            }
            end();
        }
    }

    @Test
    void sceneBlendingAddEditTipDoesNotLockFullAndUpgradesAfterUndoTransition() {
        final String sourceDesc = "L" + EditorTestFixtures.internal(LazySbSource.class) + ";";
        final String guidDesc = "L" + EditorTestFixtures.internal(LazySbGuid.class) + ";";
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                "5.3.05",
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_CLASS_ALIAS,
                                EditorTestFixtures.internal(LazySbEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_TARGET_ALIAS,
                                EditorTestFixtures.internal(LazySbEdit.class),
                                "b",
                                sourceDesc,
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_BEFORE_ALIAS,
                                EditorTestFixtures.internal(LazySbEdit.class),
                                "c",
                                sourceDesc,
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_EDIT_AFTER_ALIAS,
                                EditorTestFixtures.internal(LazySbEdit.class),
                                "d",
                                sourceDesc,
                                StaticSelector.ACCESS_PUBLIC),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_GUID_ALIAS,
                                LazySbSource.class,
                                "getGuid",
                                "()" + guidDesc),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_GUID_UUID_STRING_ALIAS,
                                LazySbGuid.class,
                                "getUuidString",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_PLAYLISTS_ALIAS,
                                LazySbSource.class,
                                "getPlaylists",
                                "()Ljava/util/List;"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_SOURCE_SCENE_GROUPS_ALIAS,
                                LazySbSource.class,
                                "getSceneGroups",
                                "()Ljava/util/List;"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_GUID_ALIAS,
                                LazySbPlaylist.class,
                                "getGuid",
                                "()" + guidDesc),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_NAME_ALIAS,
                                LazySbPlaylist.class,
                                "getName",
                                "()Ljava/lang/String;"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.SCENE_BLENDING_PLAYLIST_DATA_LIST_ALIAS,
                                LazySbPlaylist.class,
                                "getList",
                                "()Ljava/util/List;")),
                SwingUndoLazyPostStateCacheTest.class.getClassLoader());

        final LazySbSource before = new LazySbSource(
                new LazySbGuid("SB_1"), List.of(new LazySbPlaylist(new LazySbGuid("PL_1"), "BeforeName")), List.of());
        final LazySbSource after = new LazySbSource(
                new LazySbGuid("SB_1"), List.of(new LazySbPlaylist(new LazySbGuid("PL_1"), "AfterName")), List.of());
        final LazySbEdit edit = new LazySbEdit(before, before, null);

        try (SwingUndoDecoderRegistry swingDecoders = new SwingUndoDecoderRegistry()) {
            // 1) ADD_EDIT_TIP before host mutation: afterField is null, targetObj == beforeObj
            final SwingUndoDecoderRegistry.SwingDecodeResult tipDecode = swingDecoders.decode(
                    swingResolver, edit, SwingUndoDecoderRegistry.SwingUndoDecodeContext.ADD_EDIT_TIP);
            assertEquals(HistoryAction.DetailLevel.PARTIAL, tipDecode.detail().detailLevel());
            assertTrue(tipDecode.lazyPostStatePending());
            EditorHistoryMetadataRegistry.registerObservedSwing(edit, tipDecode);

            // Cache must remain PARTIAL (not locked as FULL) and reused before undo()
            final AtomicLong decodeCount = new AtomicLong();
            final SwingUndoDecoderRegistry.SwingDecodeResult beforeUndo =
                    EditorHistorySnapshotSupport.resolveSwingDecode(
                            swingResolver,
                            swingDecoders,
                            decodeCount,
                            edit,
                            EditorHistoryMetadataRegistry.metadata(edit),
                            false);
            assertEquals(0L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.PARTIAL, beforeUndo.detail().detailLevel());
            assertTrue(beforeUndo.lazyPostStatePending());

            // 2) Simulate host undo() populating afterField and recording swing undo transition
            edit.d = after;
            edit.undo();
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();

            final SwingUndoDecoderRegistry.SwingDecodeResult upgraded = EditorHistorySnapshotSupport.resolveSwingDecode(
                    swingResolver,
                    swingDecoders,
                    decodeCount,
                    edit,
                    EditorHistoryMetadataRegistry.metadata(edit),
                    false);
            assertEquals(1L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.FULL, upgraded.detail().detailLevel());
            assertFalse(upgraded.lazyPostStatePending());
            assertTrue(upgraded.detail().degradationCode().isEmpty());
            assertEquals(
                    Optional.of("sceneBlendingPlaylistName"),
                    upgraded.detail().changes().get(0).property());
            assertEquals(
                    Optional.of("BeforeName"),
                    upgraded.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("AfterName"), upgraded.detail().changes().get(0).after());
        }
    }

    public static final class LazySbGuid {
        private final String uuid;

        LazySbGuid(final String uuid) {
            this.uuid = uuid;
        }

        public String getUuidString() {
            return uuid;
        }
    }

    public static final class LazySbPlaylist {
        private final LazySbGuid guid;
        private final String name;

        LazySbPlaylist(final LazySbGuid guid, final String name) {
            this.guid = guid;
            this.name = name;
        }

        public LazySbGuid getGuid() {
            return guid;
        }

        public String getName() {
            return name;
        }

        public List<Object> getList() {
            return List.of();
        }
    }

    public static final class LazySbSource {
        private final LazySbGuid guid;
        private final List<LazySbPlaylist> playlists;
        private final List<Object> sceneGroups;

        LazySbSource(final LazySbGuid guid, final List<LazySbPlaylist> playlists, final List<Object> sceneGroups) {
            this.guid = guid;
            this.playlists = playlists;
            this.sceneGroups = sceneGroups;
        }

        public LazySbGuid getGuid() {
            return guid;
        }

        public List<LazySbPlaylist> getPlaylists() {
            return playlists;
        }

        public List<Object> getSceneGroups() {
            return sceneGroups;
        }
    }

    public static final class LazySbEdit extends AbstractUndoableEdit {
        public LazySbSource b;
        public LazySbSource c;
        public LazySbSource d;

        LazySbEdit(final LazySbSource target, final LazySbSource before, final LazySbSource after) {
            this.b = target;
            this.c = before;
            this.d = after;
        }

        @Override
        public String getPresentationName() {
            return "Edit Scene Blending";
        }
    }

    @Test
    void templateTransformAddEditTipRemainsPartialUntilUndoPopulatesAfterFieldThenRetainsFullAcrossRedo() {
        final String affineDesc = "L" + EditorTestFixtures.internal(LazyTemplateAffine.class) + ";";
        final VerifiedMemberResolver swingResolver = TestVerifiedResolvers.create(
                VERSION,
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                Set.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ),
                Map.of(EditorSwingHistorySliceLoader.CAPABILITY_SWING_SEMANTIC_READ, List.of()),
                List.of(
                        StaticSelector.classSelector(
                                EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_CLASS_ALIAS,
                                EditorTestFixtures.internal(LazyTemplateEdit.class)),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_TARGET_ALIAS,
                                EditorTestFixtures.internal(LazyTemplateEdit.class),
                                "b",
                                affineDesc,
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_BEFORE_ALIAS,
                                EditorTestFixtures.internal(LazyTemplateEdit.class),
                                "c",
                                affineDesc,
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.field(
                                EditorSwingHistorySliceLoader.TEMPLATE_TRANSFORM_EDIT_AFTER_ALIAS,
                                EditorTestFixtures.internal(LazyTemplateEdit.class),
                                "d",
                                affineDesc,
                                StaticSelector.ACCESS_PUBLIC),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M00_ALIAS,
                                LazyTemplateAffine.class,
                                "m00",
                                "()F"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M01_ALIAS,
                                LazyTemplateAffine.class,
                                "m01",
                                "()F"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M02_ALIAS,
                                LazyTemplateAffine.class,
                                "m02",
                                "()F"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M10_ALIAS,
                                LazyTemplateAffine.class,
                                "m10",
                                "()F"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M11_ALIAS,
                                LazyTemplateAffine.class,
                                "m11",
                                "()F"),
                        EditorTestFixtures.method(
                                EditorSwingHistorySliceLoader.TEMPLATE_AFFINE_M12_ALIAS,
                                LazyTemplateAffine.class,
                                "m12",
                                "()F")),
                SwingUndoLazyPostStateCacheTest.class.getClassLoader());

        final LazyTemplateAffine liveTarget = new LazyTemplateAffine(1.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f);
        final LazyTemplateAffine beforeSnapshot = new LazyTemplateAffine(1.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f);
        final LazyTemplateEdit edit = new LazyTemplateEdit(liveTarget, beforeSnapshot, null);

        try (SwingUndoDecoderRegistry swingDecoders = new SwingUndoDecoderRegistry()) {
            // 1) Mouse-press ADD_EDIT_TIP before drag: target == before, afterField (d) is null
            final SwingUndoDecoderRegistry.SwingDecodeResult tipDecode =
                    swingDecoders.decode(swingResolver, edit, SwingUndoDecodeContext.ADD_EDIT_TIP);
            assertEquals("SWING.TEMPLATE", tipDecode.domain());
            assertEquals(HistoryAction.DetailLevel.PARTIAL, tipDecode.detail().detailLevel());
            assertEquals(
                    Optional.of("history.swing.template.transform-partial"),
                    tipDecode.detail().degradationCode());
            assertTrue(tipDecode.lazyPostStatePending());
            assertEquals(
                    Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                    tipDecode.detail().changes().get(0).before());
            assertTrue(tipDecode.detail().changes().get(0).after().isEmpty());
            EditorHistoryMetadataRegistry.registerObservedSwing(edit, tipDecode);

            // 2) Mouse drag mutates live CAffine target; before undo(), cached PARTIAL remains usable without re-decode
            liveTarget.set(1.25f, 0.0f, 10.0f, 0.0f, 1.25f, -5.5f);
            final EditorHistoryMetadataRegistry.EntryMetadata preUndoMeta =
                    EditorHistoryMetadataRegistry.metadata(edit);
            assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                    swingResolver, edit, preUndoMeta.observedSwing().orElseThrow(), false, false));
            final AtomicLong decodeCount = new AtomicLong();
            final SwingUndoDecoderRegistry.SwingDecodeResult beforeUndo =
                    EditorHistorySnapshotSupport.resolveSwingDecode(
                            swingResolver, swingDecoders, decodeCount, edit, preUndoMeta, false);
            assertEquals(0L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.PARTIAL, beforeUndo.detail().detailLevel());
            assertTrue(beforeUndo.lazyPostStatePending());

            // 3) Host undo() populates field d with dragged matrix and records swing undo transition
            edit.d = new LazyTemplateAffine(1.25f, 0.0f, 10.0f, 0.0f, 1.25f, -5.5f);
            liveTarget.set(1.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.0f);
            edit.undo();
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();

            final boolean undoObservedSinceCache =
                    preUndoMeta.observedSwingUndoGeneration() != EditorHistoryMetadataRegistry.swingUndoGeneration();
            assertTrue(undoObservedSinceCache);
            assertFalse(EditorHistorySnapshotSupport.swingObservedUsable(
                    swingResolver, edit, preUndoMeta.observedSwing().orElseThrow(), false, undoObservedSinceCache));

            final SwingUndoDecoderRegistry.SwingDecodeResult upgraded = EditorHistorySnapshotSupport.resolveSwingDecode(
                    swingResolver,
                    swingDecoders,
                    decodeCount,
                    edit,
                    EditorHistoryMetadataRegistry.metadata(edit),
                    false);
            assertEquals(1L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.FULL, upgraded.detail().detailLevel());
            assertFalse(upgraded.lazyPostStatePending());
            assertTrue(upgraded.detail().degradationCode().isEmpty());
            assertEquals(
                    Optional.of("affineMatrix"),
                    upgraded.detail().changes().get(0).property());
            assertEquals(
                    Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                    upgraded.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("[1.25,0.0,10.0;0.0,1.25,-5.5]"),
                    upgraded.detail().changes().get(0).after());

            // 4) Subsequent redo() preserves the FULL cache without downgrading
            edit.redo();
            liveTarget.set(1.25f, 0.0f, 10.0f, 0.0f, 1.25f, -5.5f);
            EditorHistoryMetadataRegistry.recordSwingUndoTransition();
            final EditorHistoryMetadataRegistry.EntryMetadata postRedoMeta =
                    EditorHistoryMetadataRegistry.metadata(edit);
            assertTrue(EditorHistorySnapshotSupport.swingObservedUsable(
                    swingResolver, edit, postRedoMeta.observedSwing().orElseThrow(), false, true));
            final SwingUndoDecoderRegistry.SwingDecodeResult afterRedo =
                    EditorHistorySnapshotSupport.resolveSwingDecode(
                            swingResolver, swingDecoders, decodeCount, edit, postRedoMeta, false);
            assertEquals(1L, decodeCount.get());
            assertEquals(HistoryAction.DetailLevel.FULL, afterRedo.detail().detailLevel());
            assertFalse(afterRedo.lazyPostStatePending());
            assertEquals(
                    Optional.of("[1.0,0.0,0.0;0.0,1.0,0.0]"),
                    afterRedo.detail().changes().get(0).before());
            assertEquals(
                    Optional.of("[1.25,0.0,10.0;0.0,1.25,-5.5]"),
                    afterRedo.detail().changes().get(0).after());
        }
    }

    public static final class LazyTemplateAffine {
        private float m00;
        private float m01;
        private float m02;
        private float m10;
        private float m11;
        private float m12;

        LazyTemplateAffine(
                final float m00, final float m01, final float m02, final float m10, final float m11, final float m12) {
            set(m00, m01, m02, m10, m11, m12);
        }

        void set(final float m00, final float m01, final float m02, final float m10, final float m11, final float m12) {
            this.m00 = m00;
            this.m01 = m01;
            this.m02 = m02;
            this.m10 = m10;
            this.m11 = m11;
            this.m12 = m12;
        }

        public float m00() {
            return m00;
        }

        public float m01() {
            return m01;
        }

        public float m02() {
            return m02;
        }

        public float m10() {
            return m10;
        }

        public float m11() {
            return m11;
        }

        public float m12() {
            return m12;
        }
    }

    public static final class LazyTemplateEdit extends AbstractUndoableEdit {
        public LazyTemplateAffine b;
        public LazyTemplateAffine c;
        public LazyTemplateAffine d;

        LazyTemplateEdit(
                final LazyTemplateAffine target, final LazyTemplateAffine before, final LazyTemplateAffine after) {
            this.b = target;
            this.c = before;
            this.d = after;
        }

        @Override
        public String getPresentationName() {
            return "Transform Template";
        }
    }
}
