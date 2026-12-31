package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryEntryId;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicLong;
import javax.swing.undo.UndoableEdit;

/** Process-local, weakly held metadata for native Undo entries. */
public final class EditorHistoryMetadataRegistry {

    private static final ReferenceQueue<Object> COLLECTED = new ReferenceQueue<>();
    private static final Map<IdentityReference, EntryMetadata> ENTRIES = new HashMap<>();
    private static final ReferenceQueue<Object> OBSERVED_COLLECTED = new ReferenceQueue<>();
    private static final java.util.Set<IdentityReference> NATIVE_INGRESS_OBSERVED = new java.util.HashSet<>();
    private static final AtomicLong METADATA_EPOCH = new AtomicLong();
    private static final AtomicLong SWING_UNDO_GENERATION = new AtomicLong();
    private static long nextEntryId;

    private EditorHistoryMetadataRegistry() {}

    /** Returns the monotonic epoch incremented whenever any entry metadata is registered or updated. */
    static long metadataEpoch() {
        return METADATA_EPOCH.get();
    }

    /** Returns the monotonic generation incremented whenever a Swing undo transition is observed. */
    static long swingUndoGeneration() {
        return SWING_UNDO_GENERATION.get();
    }

    /**
     * Records that a Swing {@code undo()}, {@code redo()}, or {@code undoOrRedo()} transition
     * occurred so cached leaf edits with pending lazy state are refreshed on the next snapshot
     * projection.
     */
    static void recordSwingUndoTransition() {
        SWING_UNDO_GENERATION.incrementAndGet();
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Associates a compatibility action with a native Undo entry.
     *
     * @param nativeEntry the native entry
     * @param action the action
     */
    public static synchronized void register(final Object nativeEntry, final HistoryAction action) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        final EntryMetadata current = metadataLocked(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        current.transactionId(),
                        Optional.of(Objects.requireNonNull(action, "action")),
                        current.detail(),
                        current.observedDetail(),
                        current.observedNativeGroupCount(),
                        current.observedSwing(),
                        current.observedSwingUndoGeneration(),
                        current.observedSwingCapabilities()));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Associates authoritative operation-time semantic detail with a native Undo entry.
     *
     * @param nativeEntry the native entry
     * @param detail the detail
     */
    public static synchronized void registerDetail(final Object nativeEntry, final HistoryEntryDetail detail) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        final EntryMetadata current = metadataLocked(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        current.transactionId(),
                        current.action(),
                        Optional.of(Objects.requireNonNull(detail, "detail")),
                        current.observedDetail(),
                        current.observedNativeGroupCount(),
                        current.observedSwing(),
                        current.observedSwingUndoGeneration(),
                        current.observedSwingCapabilities()));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Atomically associates captured detail and an optional compatibility action.
     *
     * @param nativeEntry the native entry
     * @param detail the detail
     * @param action the action
     */
    public static synchronized void registerCaptured(
            final Object nativeEntry, final HistoryEntryDetail detail, final Optional<HistoryAction> action) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        final HistoryEntryDetail trustedDetail = Objects.requireNonNull(detail, "detail");
        final Optional<HistoryAction> trustedAction = Objects.requireNonNull(action, "action");
        trustedAction.ifPresent(value -> {
            if (!trustedDetail.isCompatibleWith(value)) {
                throw new IllegalArgumentException("captured action conflicts with semantic detail");
            }
        });
        final EntryMetadata current = metadataLocked(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        current.transactionId(),
                        trustedAction.isPresent() ? trustedAction : current.action(),
                        Optional.of(trustedDetail),
                        current.observedDetail(),
                        current.observedNativeGroupCount(),
                        current.observedSwing(),
                        current.observedSwingUndoGeneration(),
                        current.observedSwingCapabilities()));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Associates a detail decoded at commit time with a native Undo entry.
     *
     * <p>An observed detail is a host-attributed projection recorded while the entry was still the
     * undo tip, when its post state may still be read. It is not Turboism authorship: it never
     * makes {@link #claimsProvenance(Object)} true and never overrides an authoritative captured
     * detail.</p>
     *
     * @param nativeEntry the native entry
     * @param detail the detail
     */
    public static synchronized void registerObserved(final Object nativeEntry, final HistoryEntryDetail detail) {
        registerObserved(nativeEntry, detail, OptionalInt.empty());
    }

    /**
     * Associates a detail decoded at commit time and its unfiltered native group child count with
     * a native Undo entry.
     *
     * @param nativeEntry native Undo entry keyed weakly by reference identity
     * @param detail commit-time observed detail
     * @param observedNativeGroupCount unfiltered native child count observed for a group entry
     */
    public static synchronized void registerObserved(
            final Object nativeEntry, final HistoryEntryDetail detail, final OptionalInt observedNativeGroupCount) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        final HistoryEntryDetail observedDetail = Objects.requireNonNull(detail, "detail");
        final OptionalInt nativeGroupCount =
                Objects.requireNonNull(observedNativeGroupCount, "observedNativeGroupCount");
        if (nativeGroupCount.isPresent() && nativeGroupCount.getAsInt() < 0) {
            throw new IllegalArgumentException("observedNativeGroupCount must not be negative");
        }
        final EntryMetadata current = metadataLocked(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        current.transactionId(),
                        current.action(),
                        current.detail(),
                        Optional.of(observedDetail),
                        nativeGroupCount,
                        current.observedSwing(),
                        current.observedSwingUndoGeneration(),
                        current.observedSwingCapabilities()));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Associates a full Swing decode result observed at ingress time with a host Swing
     * {@code UndoableEdit}.
     *
     * <p>Like {@link #registerObserved(Object, HistoryEntryDetail)}, this records host-attributed
     * metadata weakly by reference identity without claiming Turboism provenance.</p>
     *
     * @param swingEdit host Swing {@code UndoableEdit} instance keyed weakly by reference identity
     * @param decoded full Swing decode result observed at ingress time
     */
    public static synchronized void registerObservedSwing(
            final Object swingEdit, final SwingUndoDecoderRegistry.SwingDecodeResult decoded) {
        final Object entry = Objects.requireNonNull(swingEdit, "swingEdit");
        final SwingUndoDecoderRegistry.SwingDecodeResult result = Objects.requireNonNull(decoded, "decoded");
        final EntryMetadata current = metadataLocked(entry);
        if (shouldPreserveExistingFull(current.observedSwing(), result)) {
            return;
        }
        final SwingUndoDecoderRegistry.SwingDecodeResult effective =
                mergeComplementaryPartial(current.observedSwing(), result);
        final SwingUndoCapabilities observedCapabilities = SwingUndoCapabilities.capture(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        current.transactionId(),
                        current.action(),
                        current.detail(),
                        Optional.of(effective.detail()),
                        current.observedNativeGroupCount(),
                        Optional.of(effective),
                        SWING_UNDO_GENERATION.get(),
                        observedCapabilities));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Caches a Swing decode result on projection miss, refreshing {@code observedDetail} when it
     * originated from an earlier Swing observation while preserving independently registered
     * observed details and never downgrading an already-cached {@link HistoryAction.DetailLevel#FULL}
     * result to {@link HistoryAction.DetailLevel#PARTIAL}.
     */
    static void cacheSwingDecode(final Object swingEdit, final SwingUndoDecoderRegistry.SwingDecodeResult decoded) {
        final Object entry = Objects.requireNonNull(swingEdit, "swingEdit");
        cacheSwingDecode(entry, decoded, SwingUndoCapabilities.capture(entry));
    }

    /**
     * Caches a Swing decode result along with the observed {@link UndoableEdit} capability
     * watermark. When the merged result and observed detail are semantically unchanged, updates the
     * entry's generation and capability watermarks in place without incrementing
     * {@code METADATA_EPOCH}.
     */
    static synchronized void cacheSwingDecode(
            final Object swingEdit,
            final SwingUndoDecoderRegistry.SwingDecodeResult decoded,
            final SwingUndoCapabilities observedCapabilities) {
        final Object entry = Objects.requireNonNull(swingEdit, "swingEdit");
        final SwingUndoDecoderRegistry.SwingDecodeResult result = Objects.requireNonNull(decoded, "decoded");
        final SwingUndoCapabilities capabilities = Objects.requireNonNull(observedCapabilities, "observedCapabilities");
        final EntryMetadata current = metadataLocked(entry);
        if (shouldPreserveExistingFull(current.observedSwing(), result)) {
            return;
        }
        final SwingUndoDecoderRegistry.SwingDecodeResult effective =
                mergeComplementaryPartial(current.observedSwing(), result);
        final Optional<HistoryEntryDetail> updatedObservedDetail = current.observedSwing()
                        .filter(previous -> current.observedDetail()
                                .map(previous.detail()::equals)
                                .orElse(false))
                        .isPresent()
                ? Optional.of(effective.detail())
                : current.observedDetail();
        final Optional<SwingUndoDecoderRegistry.SwingDecodeResult> updatedObservedSwing = Optional.of(effective);
        final boolean semanticallyUnchanged = current.observedSwing().equals(updatedObservedSwing)
                && current.observedDetail().equals(updatedObservedDetail);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        current.transactionId(),
                        current.action(),
                        current.detail(),
                        updatedObservedDetail,
                        current.observedNativeGroupCount(),
                        updatedObservedSwing,
                        SWING_UNDO_GENERATION.get(),
                        capabilities));
        if (!semanticallyUnchanged) {
            METADATA_EPOCH.incrementAndGet();
        }
    }

    private static SwingUndoDecoderRegistry.SwingDecodeResult mergeComplementaryPartial(
            final Optional<SwingUndoDecoderRegistry.SwingDecodeResult> existing,
            final SwingUndoDecoderRegistry.SwingDecodeResult candidate) {
        if (existing.isEmpty()) {
            return candidate;
        }
        final SwingUndoDecoderRegistry.SwingDecodeResult previous = existing.orElseThrow();
        final HistoryEntryDetail previousDetail = previous.detail();
        final HistoryEntryDetail candidateDetail = candidate.detail();
        if (previousDetail.detailLevel() != HistoryAction.DetailLevel.PARTIAL
                || candidateDetail.detailLevel() != HistoryAction.DetailLevel.PARTIAL
                || previousDetail.group().isPresent()
                || candidateDetail.group().isPresent()
                || !previous.domain().equals(candidate.domain())
                || previousDetail.targets().isEmpty()
                || !previousDetail.targets().equals(candidateDetail.targets())
                || previousDetail.changes().size() != 1
                || candidateDetail.changes().size() != 1) {
            return candidate;
        }
        final HistoryChange prevChange = previousDetail.changes().get(0);
        final HistoryChange candChange = candidateDetail.changes().get(0);
        if (prevChange.operation() != HistoryChange.Operation.SET
                || candChange.operation() != HistoryChange.Operation.SET
                || !prevChange.targetIndex().equals(candChange.targetIndex())
                || prevChange.property().isEmpty()
                || !prevChange.property().equals(candChange.property())
                || !prevChange.context().equals(candChange.context())) {
            return candidate;
        }
        final Optional<String> mergedBefore;
        final Optional<String> mergedAfter;
        if (prevChange.before().isPresent()
                && prevChange.after().isEmpty()
                && candChange.before().isEmpty()
                && candChange.after().isPresent()) {
            mergedBefore = prevChange.before();
            mergedAfter = candChange.after();
        } else if (prevChange.before().isEmpty()
                && prevChange.after().isPresent()
                && candChange.before().isPresent()
                && candChange.after().isEmpty()) {
            mergedBefore = candChange.before();
            mergedAfter = prevChange.after();
        } else {
            return candidate;
        }
        final HistoryChange mergedChange = new HistoryChange(
                HistoryChange.Operation.SET,
                candChange.targetIndex(),
                candChange.property(),
                mergedBefore,
                mergedAfter,
                candChange.context());
        final HistoryEntryDetail mergedDetail = new HistoryEntryDetail(
                candidateDetail.summary(),
                HistoryAction.DetailLevel.FULL,
                candidateDetail.origin(),
                candidateDetail.targets(),
                List.of(mergedChange),
                Optional.empty(),
                Optional.empty());
        return new SwingUndoDecoderRegistry.SwingDecodeResult(
                candidate.label(),
                candidate.significant(),
                candidate.domain(),
                mergedDetail,
                candidate.tier2() || previous.tier2(),
                false);
    }

    private static boolean shouldPreserveExistingFull(
            final Optional<SwingUndoDecoderRegistry.SwingDecodeResult> existing,
            final SwingUndoDecoderRegistry.SwingDecodeResult candidate) {
        if (existing.isEmpty()) {
            return false;
        }
        final SwingUndoDecoderRegistry.SwingDecodeResult previous = existing.orElseThrow();
        return previous.detail().detailLevel() == HistoryAction.DetailLevel.FULL
                && !previous.lazyPostStatePending()
                && candidate.detail().detailLevel() != HistoryAction.DetailLevel.FULL;
    }

    /**
     * Associates a committed authoring transaction with a native Undo entry.
     *
     * @param nativeEntry the native entry
     * @param transactionId the transaction id
     */
    public static synchronized void registerTransaction(final Object nativeEntry, final String transactionId) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        final EntryMetadata current = metadataLocked(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        Optional.of(normalizedTransactionId(transactionId)),
                        current.action(),
                        current.detail(),
                        current.observedDetail(),
                        current.observedNativeGroupCount(),
                        current.observedSwing(),
                        current.observedSwingUndoGeneration(),
                        current.observedSwingCapabilities()));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Atomically registers the complete authoritative transaction annotation.
     *
     * @param nativeEntry the native entry
     * @param transactionId the transaction id
     * @param detail the detail
     * @param action the action
     */
    public static synchronized void registerTransaction(
            final Object nativeEntry,
            final String transactionId,
            final HistoryEntryDetail detail,
            final Optional<HistoryAction> action) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        final HistoryEntryDetail trustedDetail = Objects.requireNonNull(detail, "detail");
        final Optional<HistoryAction> trustedAction = Objects.requireNonNull(action, "action");
        trustedAction.ifPresent(value -> {
            if (!trustedDetail.isCompatibleWith(value)) {
                throw new IllegalArgumentException("transaction action conflicts with semantic detail");
            }
        });
        final EntryMetadata current = metadataLocked(entry);
        ENTRIES.put(
                new IdentityReference(entry, null),
                new EntryMetadata(
                        current.entryId(),
                        Optional.of(normalizedTransactionId(transactionId)),
                        trustedAction.isPresent() ? trustedAction : current.action(),
                        Optional.of(trustedDetail),
                        current.observedDetail(),
                        current.observedNativeGroupCount(),
                        current.observedSwing(),
                        current.observedSwingUndoGeneration(),
                        current.observedSwingCapabilities()));
        METADATA_EPOCH.incrementAndGet();
    }

    /**
     * Prepares finalized metadata before native admission can notify observers.
     * The returned identity does not imply commitment; snapshots expose only reachable entries.
     *
     * @param nativeEntry the native entry
     * @param transactionId the transaction id
     * @param detail the detail
     * @param action the action
     * @return the prepare transaction
     */
    public static synchronized HistoryEntryId prepareTransaction(
            final Object nativeEntry,
            final String transactionId,
            final HistoryEntryDetail detail,
            final Optional<HistoryAction> action) {
        registerTransaction(nativeEntry, transactionId, detail, action);
        return metadataLocked(nativeEntry).entryId();
    }

    /**
     * Conservatively annotates exactly one appended entry with a compatibility action.
     *
     * @param before the before
     * @param after the after
     * @param action the action
     */
    public static void registerAppended(final List<?> before, final List<?> after, final HistoryAction action) {
        appended(before, after).ifPresent(entry -> register(entry, action));
    }

    /**
     * Conservatively annotates exactly one appended entry with captured semantic metadata.
     *
     * @param before the before
     * @param after the after
     * @param detail the detail
     * @param action the action
     */
    public static void registerAppended(
            final List<?> before,
            final List<?> after,
            final HistoryEntryDetail detail,
            final Optional<HistoryAction> action) {
        appended(before, after).ifPresent(entry -> registerCaptured(entry, detail, action));
    }

    /**
     * Conservatively associates a transaction with exactly one appended native history entry.
     *
     * @param before the before
     * @param after the after
     * @param transactionId the transaction id
     */
    public static void registerAppendedTransaction(
            final List<?> before, final List<?> after, final String transactionId) {
        appended(before, after).ifPresent(entry -> registerTransaction(entry, transactionId));
    }

    static synchronized EntryMetadata metadata(final Object nativeEntry) {
        return metadataLocked(Objects.requireNonNull(nativeEntry, "nativeEntry"));
    }

    /**
     * Reports whether Turboism itself already authored this exact native entry.
     *
     * <p>Unlike {@link #metadata(Object)} this never creates a record, so it can decide whether an
     * observed native commit is Turboism's own without becoming the reason an entry looks known.
     * A record that only carries an identity allocated by a snapshot projection is not authorship:
     * only a committed transaction, a registered compatibility action or captured detail is
     * evidence that the Turboism capture produced this entry.</p>
     *
     * @param nativeEntry the native Undo entry to test
     * @return {@code true} only when Turboism annotated this exact entry
     */
    public static synchronized boolean claimsProvenance(final Object nativeEntry) {
        final EntryMetadata existing =
                ENTRIES.get(new IdentityReference(Objects.requireNonNull(nativeEntry, "nativeEntry"), null));
        return existing != null
                && (existing.transactionId().isPresent()
                        || existing.action().isPresent()
                        || existing.detail().isPresent());
    }

    /**
     * Weakly records that a native {@code ACUndoable} entry was observed through
     * {@link NativeUndoIngressObserver}. Used by {@link SwingUndoIngress} to suppress duplicate
     * emission when a Swing bridge wrapper carries the same underlying native edit.
     *
     * @param nativeEntry native {@code ACUndoable} instance observed by native ingress
     */
    public static synchronized void markNativeIngressObserved(final Object nativeEntry) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        pruneObservedCollected();
        NATIVE_INGRESS_OBSERVED.add(new IdentityReference(entry, OBSERVED_COLLECTED));
    }

    /**
     * Reports whether {@code nativeEntry} was already observed through
     * {@link NativeUndoIngressObserver} without creating a record or retaining a strong reference.
     *
     * @param nativeEntry native {@code ACUndoable} instance to query
     * @return {@code true} if {@code nativeEntry} was already recorded by native ingress
     */
    public static synchronized boolean wasNativeIngressObserved(final Object nativeEntry) {
        final Object entry = Objects.requireNonNull(nativeEntry, "nativeEntry");
        pruneObservedCollected();
        return NATIVE_INGRESS_OBSERVED.contains(new IdentityReference(entry, null));
    }

    private static void pruneObservedCollected() {
        for (Reference<?> collected; (collected = OBSERVED_COLLECTED.poll()) != null; ) {
            NATIVE_INGRESS_OBSERVED.remove(collected);
        }
    }

    static synchronized Optional<HistoryAction> action(final Object nativeEntry) {
        return metadata(nativeEntry).action();
    }

    /** Returns the detail observed at commit time, when one was recorded. */
    static synchronized Optional<HistoryEntryDetail> observed(final Object nativeEntry) {
        return metadata(nativeEntry).observedDetail();
    }

    /** Returns the cached Swing decode result, when one was recorded. */
    static synchronized Optional<SwingUndoDecoderRegistry.SwingDecodeResult> observedSwing(final Object swingEdit) {
        return metadata(swingEdit).observedSwing();
    }

    /**
     * Returns the {@link UndoableEdit} capability watermark recorded when {@code swingEdit} was
     * last cached, without creating a metadata entry if none exists.
     */
    static synchronized SwingUndoCapabilities observedSwingCapabilities(final Object swingEdit) {
        if (swingEdit == null) {
            return SwingUndoCapabilities.UNKNOWN;
        }
        final EntryMetadata existing = ENTRIES.get(new IdentityReference(swingEdit, null));
        return existing != null ? existing.observedSwingCapabilities() : SwingUndoCapabilities.UNKNOWN;
    }

    private static Optional<Object> appended(final List<?> before, final List<?> after) {
        final List<?> oldEntries = List.copyOf(Objects.requireNonNull(before, "before"));
        final List<?> newEntries = List.copyOf(Objects.requireNonNull(after, "after"));
        if (newEntries.size() != oldEntries.size() + 1) return Optional.empty();
        for (int index = 0; index < oldEntries.size(); index++) {
            if (oldEntries.get(index) != newEntries.get(index)) return Optional.empty();
        }
        return Optional.of(newEntries.get(newEntries.size() - 1));
    }

    private static EntryMetadata metadataLocked(final Object nativeEntry) {
        for (Reference<?> collected; (collected = COLLECTED.poll()) != null; ) {
            ENTRIES.remove(collected);
        }
        final EntryMetadata current = ENTRIES.get(new IdentityReference(nativeEntry, null));
        if (current != null) return current;
        final EntryMetadata created = new EntryMetadata(
                new HistoryEntryId("history-entry-" + Long.toUnsignedString(++nextEntryId, 36)),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                OptionalInt.empty(),
                Optional.empty());
        ENTRIES.put(new IdentityReference(nativeEntry, COLLECTED), created);
        return created;
    }

    private static String normalizedTransactionId(final String value) {
        final String normalized = Objects.requireNonNull(value, "transactionId").strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("transactionId must not be blank");
        }
        if (normalized.length() > HistoryEntryId.MAX_LENGTH) {
            throw new IllegalArgumentException(
                    "transactionId must not exceed " + HistoryEntryId.MAX_LENGTH + " characters");
        }
        if (normalized.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("transactionId must not contain control characters");
        }
        return normalized;
    }

    enum SwingUndoCapabilities {
        UNKNOWN,
        NONE,
        CAN_UNDO,
        CAN_REDO,
        CAN_UNDO_AND_REDO;

        static SwingUndoCapabilities capture(final Object edit) {
            if (!(edit instanceof UndoableEdit undoable)) {
                return UNKNOWN;
            }
            try {
                final boolean canUndo = undoable.canUndo();
                final boolean canRedo = undoable.canRedo();
                if (canUndo && canRedo) {
                    return CAN_UNDO_AND_REDO;
                }
                if (canUndo) {
                    return CAN_UNDO;
                }
                if (canRedo) {
                    return CAN_REDO;
                }
                return NONE;
            } catch (RuntimeException unavailable) {
                return UNKNOWN;
            }
        }
    }

    record EntryMetadata(
            HistoryEntryId entryId,
            Optional<String> transactionId,
            Optional<HistoryAction> action,
            Optional<HistoryEntryDetail> detail,
            Optional<HistoryEntryDetail> observedDetail,
            OptionalInt observedNativeGroupCount,
            Optional<SwingUndoDecoderRegistry.SwingDecodeResult> observedSwing,
            long observedSwingUndoGeneration,
            SwingUndoCapabilities observedSwingCapabilities) {
        EntryMetadata {
            Objects.requireNonNull(entryId, "entryId");
            transactionId = Objects.requireNonNull(transactionId, "transactionId");
            action = Objects.requireNonNull(action, "action");
            detail = Objects.requireNonNull(detail, "detail");
            observedDetail = Objects.requireNonNull(observedDetail, "observedDetail");
            observedNativeGroupCount = Objects.requireNonNull(observedNativeGroupCount, "observedNativeGroupCount");
            observedSwing = Objects.requireNonNull(observedSwing, "observedSwing");
            observedSwingCapabilities = Objects.requireNonNull(observedSwingCapabilities, "observedSwingCapabilities");
        }

        EntryMetadata(
                final HistoryEntryId entryId,
                final Optional<String> transactionId,
                final Optional<HistoryAction> action,
                final Optional<HistoryEntryDetail> detail,
                final Optional<HistoryEntryDetail> observedDetail,
                final OptionalInt observedNativeGroupCount,
                final Optional<SwingUndoDecoderRegistry.SwingDecodeResult> observedSwing) {
            this(
                    entryId,
                    transactionId,
                    action,
                    detail,
                    observedDetail,
                    observedNativeGroupCount,
                    observedSwing,
                    0L,
                    SwingUndoCapabilities.UNKNOWN);
        }
    }

    private static final class IdentityReference extends WeakReference<Object> {
        private final int identityHash;

        private IdentityReference(final Object entry, final ReferenceQueue<Object> queue) {
            super(entry, queue);
            identityHash = System.identityHashCode(entry);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) return true;
            final Object entry = get();
            return entry != null && other instanceof IdentityReference reference && entry == reference.get();
        }
    }
}
