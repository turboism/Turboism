package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * Internal result of one optional native history decoder attempt.
 *
 * @param outcome the outcome
 * @param detail the detail
 * @param diagnosticId the diagnostic id
 * @param observedNativeGroupCount the observed native group count
 */
public record NativeHistoryDecodeResult(
        Outcome outcome,
        Optional<HistoryEntryDetail> detail,
        String diagnosticId,
        OptionalInt observedNativeGroupCount) {

    /**
     * Creates a new {@code NativeHistoryDecodeResult} instance.
     *
     * @param outcome the outcome
     * @param detail the detail
     * @param diagnosticId the diagnostic id
     * @param observedNativeGroupCount the observed native group count
     */
    public NativeHistoryDecodeResult {
        outcome = Objects.requireNonNull(outcome, "outcome");
        detail = Objects.requireNonNull(detail, "detail");
        diagnosticId = Objects.requireNonNull(diagnosticId, "diagnosticId").strip();
        observedNativeGroupCount = Objects.requireNonNull(observedNativeGroupCount, "observedNativeGroupCount");
        if (diagnosticId.isEmpty()) {
            throw new IllegalArgumentException("diagnosticId must not be blank");
        }
        if (outcome == Outcome.DECODED && detail.isEmpty()) {
            throw new IllegalArgumentException("decoded result requires detail");
        }
        if (observedNativeGroupCount.isPresent() && observedNativeGroupCount.getAsInt() < 0) {
            throw new IllegalArgumentException("observedNativeGroupCount must not be negative");
        }
    }

    /**
     * Creates a decode result with no recorded native group child count.
     *
     * @param outcome how the decode attempt ended
     * @param detail decoded detail when {@code outcome == Outcome.DECODED}
     * @param diagnosticId diagnostic identifier describing the decode outcome
     */
    public NativeHistoryDecodeResult(
            final Outcome outcome, final Optional<HistoryEntryDetail> detail, final String diagnosticId) {
        this(outcome, detail, diagnosticId, OptionalInt.empty());
    }

    static NativeHistoryDecodeResult decoded(final HistoryEntryDetail detail) {
        return decoded(detail, OptionalInt.empty());
    }

    static NativeHistoryDecodeResult decoded(
            final HistoryEntryDetail detail, final OptionalInt observedNativeGroupCount) {
        return new NativeHistoryDecodeResult(
                Outcome.DECODED, Optional.of(detail), "history.detail.native-decoded", observedNativeGroupCount);
    }

    static NativeHistoryDecodeResult noChange(final String diagnosticId) {
        return new NativeHistoryDecodeResult(Outcome.NO_CHANGE, Optional.empty(), diagnosticId, OptionalInt.empty());
    }

    static NativeHistoryDecodeResult unsupported(final String diagnosticId) {
        return new NativeHistoryDecodeResult(Outcome.UNSUPPORTED, Optional.empty(), diagnosticId, OptionalInt.empty());
    }

    static NativeHistoryDecodeResult failed(final String diagnosticId) {
        return new NativeHistoryDecodeResult(Outcome.FAILED, Optional.empty(), diagnosticId, OptionalInt.empty());
    }

    /** How one optional native decode attempt ended. */
    public enum Outcome {
        /** The entry was decoded and {@link NativeHistoryDecodeResult#detail()} is present. */
        DECODED,
        /** The entry matched a verified decoder and proved zero model state change. */
        NO_CHANGE,
        /** The entry's native shape is not covered by a verified decoder. */
        UNSUPPORTED,
        /** A covered decode was attempted but failed; the diagnostic id says why. */
        FAILED
    }
}
