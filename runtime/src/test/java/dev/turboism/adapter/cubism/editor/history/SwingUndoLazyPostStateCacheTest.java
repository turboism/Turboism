package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.List;
import java.util.Optional;
import javax.swing.undo.AbstractUndoableEdit;
import org.junit.jupiter.api.Test;

final class SwingUndoLazyPostStateCacheTest {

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
