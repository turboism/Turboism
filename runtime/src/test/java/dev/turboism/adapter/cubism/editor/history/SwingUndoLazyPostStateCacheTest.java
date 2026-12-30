package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import javax.swing.undo.AbstractUndoableEdit;
import org.junit.jupiter.api.Test;

final class SwingUndoLazyPostStateCacheTest {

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
}
