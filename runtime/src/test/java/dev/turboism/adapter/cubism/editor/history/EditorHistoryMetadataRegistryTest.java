package dev.turboism.adapter.cubism.editor.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import java.util.OptionalInt;
import javax.swing.undo.AbstractUndoableEdit;
import org.junit.jupiter.api.Test;

class EditorHistoryMetadataRegistryTest {

    @Test
    void capturedDetailIsAuthoritativeAndPreservesStableIdentity() {
        final Object nativeEntry = new Object();
        final HistoryAction action = action("0.0", "1.0");
        final HistoryEntryDetail detail = detail("0.0", "1.0");

        final String beforeId =
                EditorHistoryMetadataRegistry.metadata(nativeEntry).entryId().value();
        EditorHistoryMetadataRegistry.registerTransaction(nativeEntry, "transaction-1");
        EditorHistoryMetadataRegistry.registerCaptured(nativeEntry, detail, Optional.of(action));
        final EditorHistoryMetadataRegistry.EntryMetadata metadata =
                EditorHistoryMetadataRegistry.metadata(nativeEntry);

        assertEquals(beforeId, metadata.entryId().value());
        assertEquals("transaction-1", metadata.transactionId().orElseThrow());
        assertEquals(action, metadata.action().orElseThrow());
        assertEquals(detail, metadata.detail().orElseThrow());
    }

    @Test
    void conservativeAppendRegistrationRejectsAmbiguousChanges() {
        final Object first = new Object();
        final Object appended = new Object();
        final Object replacement = new Object();
        final HistoryEntryDetail detail = detail("0.0", "1.0");

        EditorHistoryMetadataRegistry.registerAppended(
                List.of(first), List.of(replacement, appended), detail, Optional.of(action("0.0", "1.0")));

        assertTrue(EditorHistoryMetadataRegistry.metadata(appended).detail().isEmpty());
    }

    @Test
    void nativeEntryIdentityNotEqualsControlsMetadataIdentity() {
        final EqualEntry first = new EqualEntry();
        final EqualEntry second = new EqualEntry();

        assertNotEquals(
                EditorHistoryMetadataRegistry.metadata(first).entryId(),
                EditorHistoryMetadataRegistry.metadata(second).entryId());
    }

    @Test
    void observedDetailIsNotAuthorshipAndYieldsToCapturedDetail() {
        final Object nativeEntry = new Object();
        final HistoryEntryDetail observed = detail("0.0", "1.0");
        final HistoryEntryDetail captured = detail("1.0", "2.0");

        EditorHistoryMetadataRegistry.registerObserved(nativeEntry, observed);

        assertFalse(
                EditorHistoryMetadataRegistry.claimsProvenance(nativeEntry),
                "a commit-time observation is host-attributed, not Turboism authorship");
        assertEquals(
                observed, EditorHistoryMetadataRegistry.observed(nativeEntry).orElseThrow());
        assertTrue(EditorHistoryMetadataRegistry.metadata(nativeEntry).detail().isEmpty());

        EditorHistoryMetadataRegistry.registerCaptured(nativeEntry, captured, Optional.of(action("1.0", "2.0")));

        assertTrue(EditorHistoryMetadataRegistry.claimsProvenance(nativeEntry));
        assertEquals(
                captured,
                EditorHistoryMetadataRegistry.metadata(nativeEntry).detail().orElseThrow());
        assertEquals(
                observed, EditorHistoryMetadataRegistry.observed(nativeEntry).orElseThrow());
    }

    @Test
    void observedDetailSurvivesCompatibilityAnnotation() {
        final Object nativeEntry = new Object();
        final HistoryEntryDetail observed = detail("0.0", "1.0");

        EditorHistoryMetadataRegistry.registerObserved(nativeEntry, observed);
        EditorHistoryMetadataRegistry.register(nativeEntry, action("0.0", "1.0"));

        assertEquals(
                observed, EditorHistoryMetadataRegistry.observed(nativeEntry).orElseThrow());
    }

    @Test
    void observedSwingDecodeCachesFullResultWithoutClaimingProvenanceAndSurvivesAnnotations() {
        final Object swingEdit = new Object();
        final HistoryEntryDetail observedDetail = detail("0.0", "1.0");
        final SwingUndoDecoderRegistry.SwingDecodeResult decoded = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Adjust Pendulum", true, "SWING.PHYSICS", observedDetail, true);

        EditorHistoryMetadataRegistry.registerObservedSwing(swingEdit, decoded);

        assertFalse(
                EditorHistoryMetadataRegistry.claimsProvenance(swingEdit),
                "a Swing ingress observation must not claim Turboism authorship");
        assertEquals(
                decoded, EditorHistoryMetadataRegistry.observedSwing(swingEdit).orElseThrow());
        assertEquals(
                observedDetail,
                EditorHistoryMetadataRegistry.observed(swingEdit).orElseThrow());

        EditorHistoryMetadataRegistry.register(swingEdit, action("0.0", "1.0"));
        EditorHistoryMetadataRegistry.registerTransaction(swingEdit, "tx-swing-1");

        assertEquals(
                decoded, EditorHistoryMetadataRegistry.observedSwing(swingEdit).orElseThrow());
        assertEquals(
                observedDetail,
                EditorHistoryMetadataRegistry.observed(swingEdit).orElseThrow());
    }

    @Test
    void cacheSwingDecodePreservesExistingObservedDetail() {
        final Object swingEdit = new Object();
        final HistoryEntryDetail existingObserved = detail("0.0", "1.0");
        final HistoryEntryDetail fallbackDetail = detail("1.0", "2.0");
        final SwingUndoDecoderRegistry.SwingDecodeResult decoded = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "Fallback", false, "SWING.GENERIC", fallbackDetail, false);

        EditorHistoryMetadataRegistry.registerObserved(swingEdit, existingObserved);
        EditorHistoryMetadataRegistry.cacheSwingDecode(swingEdit, decoded);

        assertEquals(
                existingObserved,
                EditorHistoryMetadataRegistry.observed(swingEdit).orElseThrow());
        assertEquals(
                decoded, EditorHistoryMetadataRegistry.observedSwing(swingEdit).orElseThrow());
        assertFalse(EditorHistoryMetadataRegistry.claimsProvenance(swingEdit));
    }

    @Test
    void registerObservedStoresAndPreservesObservedNativeGroupCount() {
        final Object nativeEntry = new Object();
        final HistoryEntryDetail observed = detail("0.0", "1.0");

        EditorHistoryMetadataRegistry.registerObserved(nativeEntry, observed, OptionalInt.of(3));

        assertFalse(EditorHistoryMetadataRegistry.claimsProvenance(nativeEntry));
        assertEquals(
                OptionalInt.of(3),
                EditorHistoryMetadataRegistry.metadata(nativeEntry).observedNativeGroupCount());

        EditorHistoryMetadataRegistry.register(nativeEntry, action("0.0", "1.0"));
        EditorHistoryMetadataRegistry.registerTransaction(nativeEntry, "tx-group-1");

        assertEquals(
                OptionalInt.of(3),
                EditorHistoryMetadataRegistry.metadata(nativeEntry).observedNativeGroupCount());

        final Object defaultEntry = new Object();
        EditorHistoryMetadataRegistry.registerObserved(defaultEntry, observed);
        assertEquals(
                OptionalInt.empty(),
                EditorHistoryMetadataRegistry.metadata(defaultEntry).observedNativeGroupCount());
    }

    @Test
    void cacheSwingDecodeRefreshesObservedDetailWhenOriginatingFromSwingObservation() {
        final Object swingEdit = new Object();
        final HistoryEntryDetail initialTier1 = detail("0.0", "1.0");
        final HistoryEntryDetail refreshedGroup = detail("1.0", "2.0");
        final SwingUndoDecoderRegistry.SwingDecodeResult initialResult =
                new SwingUndoDecoderRegistry.SwingDecodeResult("Compound", true, "SWING.GENERIC", initialTier1, false);
        final SwingUndoDecoderRegistry.SwingDecodeResult refreshedResult =
                new SwingUndoDecoderRegistry.SwingDecodeResult("Compound", true, "SWING.GENERIC", refreshedGroup, true);

        EditorHistoryMetadataRegistry.registerObservedSwing(swingEdit, initialResult);
        EditorHistoryMetadataRegistry.cacheSwingDecode(swingEdit, refreshedResult);

        assertEquals(
                refreshedGroup,
                EditorHistoryMetadataRegistry.observed(swingEdit).orElseThrow());
        assertEquals(
                refreshedResult,
                EditorHistoryMetadataRegistry.observedSwing(swingEdit).orElseThrow());
        assertFalse(EditorHistoryMetadataRegistry.claimsProvenance(swingEdit));
    }

    @Test
    void cacheSwingDecodeSuppressesMetadataEpochWhenUnchangedAndIncrementsOnUpgrade() {
        final AbstractUndoableEdit swingEdit = new AbstractUndoableEdit();
        final HistoryTarget target = new HistoryTarget("DESIGN_LAYER", Optional.of("L1"), Optional.empty());
        final HistoryEditContext objectContext =
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());
        final HistoryEntryDetail partialBeforeDetail = new HistoryEntryDetail(
                "Edit layer",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("layerState"),
                        Optional.of("before"),
                        Optional.empty(),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.swing.design-layer.state-partial"));
        final HistoryEntryDetail partialAfterDetail = new HistoryEntryDetail(
                "Edit layer",
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of("layerState"),
                        Optional.empty(),
                        Optional.of("after"),
                        objectContext)),
                Optional.empty(),
                Optional.of("history.swing.design-layer.state-partial"));
        final SwingUndoDecoderRegistry.SwingDecodeResult partialBefore = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", partialBeforeDetail, true, true);
        final SwingUndoDecoderRegistry.SwingDecodeResult partialAfter = new SwingUndoDecoderRegistry.SwingDecodeResult(
                "SWING.DESIGN_LAYER", true, "SWING.DESIGN_LAYER", partialAfterDetail, true, true);

        final long epochBeforeFirst = EditorHistoryMetadataRegistry.metadataEpoch();
        EditorHistoryMetadataRegistry.cacheSwingDecode(swingEdit, partialBefore);
        assertEquals(epochBeforeFirst + 1L, EditorHistoryMetadataRegistry.metadataEpoch());
        assertEquals(
                EditorHistoryMetadataRegistry.SwingUndoCapabilities.CAN_UNDO,
                EditorHistoryMetadataRegistry.metadata(swingEdit).observedSwingCapabilities());

        // Undo edit and write back an identical PARTIAL decode -> watermarks update, METADATA_EPOCH stays unchanged
        swingEdit.undo();
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        final long epochBeforeNoOp = EditorHistoryMetadataRegistry.metadataEpoch();
        final long expectedGeneration = EditorHistoryMetadataRegistry.swingUndoGeneration();
        EditorHistoryMetadataRegistry.cacheSwingDecode(swingEdit, partialBefore);
        assertEquals(
                epochBeforeNoOp,
                EditorHistoryMetadataRegistry.metadataEpoch(),
                "semantically unchanged cacheSwingDecode must not increment METADATA_EPOCH");
        assertEquals(
                EditorHistoryMetadataRegistry.SwingUndoCapabilities.CAN_REDO,
                EditorHistoryMetadataRegistry.metadata(swingEdit).observedSwingCapabilities());
        assertEquals(
                expectedGeneration,
                EditorHistoryMetadataRegistry.metadata(swingEdit).observedSwingUndoGeneration());

        // Complementary PARTIAL merges to FULL -> METADATA_EPOCH increments
        EditorHistoryMetadataRegistry.cacheSwingDecode(swingEdit, partialAfter);
        assertEquals(
                epochBeforeNoOp + 1L,
                EditorHistoryMetadataRegistry.metadataEpoch(),
                "PARTIAL -> FULL merge must increment METADATA_EPOCH");
        assertEquals(
                HistoryAction.DetailLevel.FULL,
                EditorHistoryMetadataRegistry.observedSwing(swingEdit)
                        .orElseThrow()
                        .detail()
                        .detailLevel());
    }

    private static HistoryAction action(final String before, final String after) {
        return new HistoryAction(
                HistoryAction.Kind.SET_PARAMETER_VALUE,
                "PARAMETER",
                "ParamAngleX",
                "value",
                Optional.of(before),
                Optional.of(after),
                HistoryAction.DetailLevel.FULL);
    }

    private static HistoryEntryDetail detail(final String before, final String after) {
        return new HistoryEntryDetail(
                "Set parameter",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.turboism("dev.turboism.runtime", "cubism.parameter.set-value"),
                List.of(new HistoryTarget("PARAMETER", Optional.of("ParamAngleX"), Optional.empty())),
                List.of(HistoryChange.set(0, "value", before, after)),
                Optional.empty(),
                Optional.empty());
    }

    private static final class EqualEntry {
        @Override
        public boolean equals(final Object other) {
            return other instanceof EqualEntry;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }
}
