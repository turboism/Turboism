package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecodeResult;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Publishes host-performed Editor edits as semantic lifecycle facts.
 *
 * <p>This is the single claimed consumer of {@link NativeUndoIngressObserver} events. It runs
 * outside the host's undo admission, so it may read and decode the host, but it still converts
 * every failure into a counted observation instead of throwing: the observer is attached inside
 * the host's listener loop, and an exception escaping the drain would abort a caller that is
 * usually a UI action.</p>
 *
 * <p>Classification is structural. A committed entry is decoded through the same exact-class
 * decoders the history projection uses, and only the typed relation that decode proves selects a
 * semantic operation; anything else falls back to the generic editor command. A native edit name
 * is never an identity.</p>
 *
 * <p>An entry the Turboism capture itself authored is not re-published: the capture already
 * published its own lifecycle for the invitation it controlled. The de-duplication key is the
 * identity of the native entry object Turboism annotated, never a label, count or time window. A
 * snapshot projection that merely allocated an identity for an entry is not authorship and does
 * not suppress publication.</p>
 */
public final class NativeEditIngress implements AutoCloseable {

    /**
     * Publishes one confirmed host-observed operation with its origin, subject and presentation
     * label.
     */
    @FunctionalInterface
    public interface Publisher {
        /**
         * Publishes one observed native edit into the Turboism ingress pipeline.
         *
         * @param operation the operation
         * @param origin the origin
         * @param subjectId the subject id
         * @param label the label
         */
        void publish(
                CubismOperation operation,
                CubismOperationOrigin origin,
                Optional<String> subjectId,
                Optional<String> label);

        /**
         * Reports whether the given semantic operation is already active on the current thread so
         * synchronous native observer callbacks do not emit duplicate lifecycle events.
         *
         * @param operation the semantic operation being evaluated
         * @return {@code true} when {@code operation} is already active on the current thread
         */
        default boolean isOperationActiveOnCurrentThread(final CubismOperation operation) {
            return false;
        }

        /**
         * Wraps a {@link Publisher} delegate with a same-thread active-operation check.
         *
         * @param delegate receives confirmed host-observed operations when not suppressed
         * @param activeOperationChecker returns {@code true} when the given semantic operation is
         *     already active on the current thread
         * @return a publisher that checks {@code activeOperationChecker} before delegating
         */
        static Publisher of(final Publisher delegate, final Predicate<CubismOperation> activeOperationChecker) {
            Objects.requireNonNull(delegate, "delegate");
            Objects.requireNonNull(activeOperationChecker, "activeOperationChecker");
            return new Publisher() {
                @Override
                public void publish(
                        final CubismOperation operation,
                        final CubismOperationOrigin origin,
                        final Optional<String> subjectId,
                        final Optional<String> label) {
                    delegate.publish(operation, origin, subjectId, label);
                }

                @Override
                public boolean isOperationActiveOnCurrentThread(final CubismOperation operation) {
                    return activeOperationChecker.test(operation);
                }
            };
        }
    }

    private final VerifiedMemberResolver resolver;
    private final Object manager;
    private final Publisher publisher;
    private final NativeHistoryDecoderRegistry decoders = new NativeHistoryDecoderRegistry();
    private final NativeUndoIngressObserver observer;
    private final HistoryLifecycleEvents historyEvents;
    private final Consumer<HistoryEntryDetail> observedDetailConsumer;
    private final CanvasMoveGesture canvasMoveGesture;
    private final Object lifecycleLock = new Object();
    private boolean attached;
    private volatile boolean commitCaptureDemand = true;
    private volatile boolean eventPublicationDemand = true;
    private final LongAdder published = new LongAdder();

    private static final String COMPONENT = "native-edit-ingress";

    /** How many confirmed edits one session describes in the log before it stops. */
    private static final long MAX_DIAGNOSED_COMMITS = 40L;

    private static final Object SDK_MOVE_LOCK = new Object();
    private static final ReferenceQueue<Object> SDK_MOVE_COLLECTED = new ReferenceQueue<>();
    private static final Map<ManagerIdentityKey, SdkMoveSuppression> SDK_MOVE_SUPPRESSIONS = new HashMap<>();
    private static final ThreadLocal<IdentityHashMap<Object, Integer>> ACTIVE_SDK_MOVES_BY_THREAD = new ThreadLocal<>();

    private final LongAdder diagnosed = new LongAdder();
    private final LongAdder suppressedOwnCommits = new LongAdder();
    private final LongAdder failures = new LongAdder();

    /**
     * Creates an ingress over one active document's native undo manager.
     *
     * @param resolver the resolver already authorised for the history read and ingress selectors
     * @param manager  the active document's native undo manager
     * @param publisher receives confirmed host-observed operations
     */
    public NativeEditIngress(final VerifiedMemberResolver resolver, final Object manager, final Publisher publisher) {
        this(resolver, manager, publisher, () -> {});
    }

    /**
     * Creates an ingress that also signals when a native change is waiting to be classified.
     *
     * @param onNotification enqueue-only signal delivered from inside the host listener loop; it
     *     must never read the host and never run plugin logic
     * @param resolver the resolver
     * @param manager the manager
     * @param publisher the publisher
     */
    public NativeEditIngress(
            final VerifiedMemberResolver resolver,
            final Object manager,
            final Publisher publisher,
            final Runnable onNotification) {
        this(resolver, manager, publisher, onNotification, new HistoryLifecycleEvents());
    }

    NativeEditIngress(
            final VerifiedMemberResolver resolver,
            final Object manager,
            final Publisher publisher,
            final Runnable onNotification,
            final HistoryLifecycleEvents historyEvents) {
        this(resolver, manager, publisher, onNotification, historyEvents, detail -> {});
    }

    NativeEditIngress(
            final VerifiedMemberResolver resolver,
            final Object manager,
            final Publisher publisher,
            final Runnable onNotification,
            final HistoryLifecycleEvents historyEvents,
            final Consumer<HistoryEntryDetail> observedDetailConsumer) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.manager = Objects.requireNonNull(manager, "manager");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.historyEvents = Objects.requireNonNull(historyEvents, "historyEvents");
        this.observedDetailConsumer = Objects.requireNonNull(observedDetailConsumer, "observedDetailConsumer");
        this.canvasMoveGesture = new CanvasMoveGesture(resolver);
        this.observer = new NativeUndoIngressObserver(
                this.resolver,
                Objects.requireNonNull(manager, "manager"),
                this::accept,
                Objects.requireNonNull(onNotification, "onNotification"));
    }

    /**
     * Registers the native listener.
     *
     * @throws dev.turboism.mapping.verification.resolver.VerifiedAccessException when the exact listener
     *     interface or registration selector is not admitted
     */
    public void attach() {
        observer.attach();
        synchronized (lifecycleLock) {
            attached = true;
            if (commitCaptureDemand || eventPublicationDemand) {
                canvasMoveGesture.attach();
            }
        }
    }

    /**
     * Enables or disables both commit-time capture and event publication demand for this ingress.
     *
     * @param enabled {@code true} when both commit-time capture and event publication are required
     */
    void setDemandEnabled(final boolean enabled) {
        setDemand(enabled, enabled);
    }

    /**
     * Updates the layered observation demands for this ingress, attaching {@link CanvasMoveGesture}
     * and enabling {@link NativeUndoIngressObserver} whenever either commit-time metadata capture
     * or event publication is demanded.
     *
     * @param commitCapture {@code true} when commit-time tip decoding and {@link CanvasMoveGesture}
     *     capture should persist observed details into {@link EditorHistoryMetadataRegistry}
     * @param eventPublication {@code true} when semantic and history lifecycle events should be
     *     published to subscribers
     */
    void setDemand(final boolean commitCapture, final boolean eventPublication) {
        final boolean trackPrimary = commitCapture || eventPublication;
        synchronized (lifecycleLock) {
            commitCaptureDemand = commitCapture;
            eventPublicationDemand = eventPublication;
            observer.setDemandEnabled(trackPrimary);
            if (!attached) {
                return;
            }
            if (trackPrimary) {
                canvasMoveGesture.attach();
            } else {
                canvasMoveGesture.detach();
            }
        }
    }

    boolean isCommitCaptureDemandEnabled() {
        return commitCaptureDemand;
    }

    boolean isEventPublicationDemandEnabled() {
        return eventPublicationDemand;
    }

    boolean isBaselineResyncPending() {
        return observer.isBaselineResyncPending();
    }

    /** Resynchronizes the underlying undo observer baseline on the host event thread. */
    void syncBaseline() {
        observer.syncBaseline();
    }

    boolean isCanvasMoveGestureAttached() {
        return canvasMoveGesture.isAttached();
    }

    /**
     * Consumes every native change observed since the previous drain and publishes the semantic
     * facts they prove.
     *
     * @return the number of classified native changes consumed, including the ones suppressed as
     *     Turboism's own commit
     */
    public int drain() {
        return observer.drain();
    }

    /** {@return the number of semantic facts published for host-performed edits} */
    public long publishedCount() {
        return published.sum();
    }

    /** {@return the number of host notifications suppressed as Turboism's own commit} */
    public long suppressedOwnCommitCount() {
        return suppressedOwnCommits.sum();
    }

    /** {@return the number of classifications or publications that failed safely} */
    public long failureCount() {
        return failures.sum();
    }

    /** {@return the number of native listener callbacks observed} */
    public long notificationCount() {
        return observer.notificationCount();
    }

    /** Removes the native listener; safe to call more than once. */
    @Override
    public void close() {
        synchronized (lifecycleLock) {
            attached = false;
            canvasMoveGesture.close();
        }
        observer.close();
    }

    /**
     * Consumes one classified native change. Never throws: a failure here would escape the drain
     * into whichever host or plugin action triggered it.
     */
    void accept(final NativeUndoIngressObserver.Event event) {
        try {
            final boolean publishEvents = eventPublicationDemand;
            switch (event.kind()) {
                case COMMITTED -> observeRecordedEntry(event, publishEvents);
                case UNDO ->
                    observeNonCommitMove(
                            CubismOperation.UNDO,
                            CubismOperationOrigin.UNDO,
                            HistoryLifecycleEvent.Kind.UNDO,
                            event.label(),
                            publishEvents);
                case REDO ->
                    observeNonCommitMove(
                            CubismOperation.REDO,
                            CubismOperationOrigin.REDO,
                            HistoryLifecycleEvent.Kind.REDO,
                            event.label(),
                            publishEvents);
                case REVERTED, CLEARED ->
                    observeNonCommitMove(
                            CubismOperation.UPDATE_EDITOR_UI_STATE,
                            CubismOperationOrigin.HOST_UI,
                            HistoryLifecycleEvent.Kind.MOVE_TO,
                            Optional.empty(),
                            publishEvents);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    private void observeNonCommitMove(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final HistoryLifecycleEvent.Kind lifecycleKind,
            final Optional<String> label,
            final boolean publishEvents) {
        final int entryCount = observer.entryCount();
        final int position = observer.position();
        final boolean suppressLifecycle = consumeSdkMoveSuppression(manager, entryCount, position);
        if (!publishEvents) {
            return;
        }
        try {
            publish(operation, origin, label);
        } finally {
            if (!suppressLifecycle) {
                historyEvents.on(lifecycleKind, entryCount, position);
                historyEvents.after(lifecycleKind, true, entryCount, position);
            }
        }
    }

    /**
     * Marks that Turboism's own {@link EditorHistorySnapshotProvider} is executing a move on
     * {@code manager} so synchronous or asynchronous primary-listener drains do not duplicate
     * {@link HistoryLifecycleEvent}s already published by {@code observedMove}.
     *
     * @param manager native {@code CUndoManager} instance being moved by the SDK
     */
    static void beginSdkMove(final Object manager) {
        if (manager == null) {
            return;
        }
        IdentityHashMap<Object, Integer> activeOnThread = ACTIVE_SDK_MOVES_BY_THREAD.get();
        if (activeOnThread == null) {
            activeOnThread = new IdentityHashMap<>(2);
            ACTIVE_SDK_MOVES_BY_THREAD.set(activeOnThread);
        }
        activeOnThread.merge(manager, 1, Integer::sum);
        synchronized (SDK_MOVE_LOCK) {
            pruneSdkMovesLocked();
            final ManagerIdentityKey key = new ManagerIdentityKey(manager, SDK_MOVE_COLLECTED);
            final SdkMoveSuppression state =
                    SDK_MOVE_SUPPRESSIONS.computeIfAbsent(key, ignored -> new SdkMoveSuppression());
            state.activeDepth++;
            state.hasSettled = false;
        }
    }

    /**
     * Ends an SDK-initiated move on {@code manager} and records the settled {@code (entryCount,
     * position)} so a deferred EDT drain of the host listener suppresses duplicate lifecycle
     * publication.
     *
     * @param manager native {@code CUndoManager} instance moved by the SDK
     * @param entryCount post-move entry count, or negative when unavailable
     * @param position post-move cursor position, or negative when unavailable
     */
    static void endSdkMove(final Object manager, final int entryCount, final int position) {
        if (manager == null) {
            return;
        }
        final IdentityHashMap<Object, Integer> activeOnThread = ACTIVE_SDK_MOVES_BY_THREAD.get();
        if (activeOnThread != null) {
            final Integer depth = activeOnThread.get(manager);
            if (depth != null) {
                if (depth <= 1) {
                    activeOnThread.remove(manager);
                } else {
                    activeOnThread.put(manager, depth - 1);
                }
                if (activeOnThread.isEmpty()) {
                    ACTIVE_SDK_MOVES_BY_THREAD.remove();
                }
            }
        }
        synchronized (SDK_MOVE_LOCK) {
            pruneSdkMovesLocked();
            final ManagerIdentityKey lookup = new ManagerIdentityKey(manager, null);
            final SdkMoveSuppression state = SDK_MOVE_SUPPRESSIONS.get(lookup);
            if (state == null) {
                return;
            }
            if (state.activeDepth > 0) {
                state.activeDepth--;
            }
            if (state.activeDepth == 0) {
                if (entryCount >= 0 && position >= 0) {
                    state.hasSettled = true;
                    state.settledEntryCount = entryCount;
                    state.settledPosition = position;
                } else {
                    SDK_MOVE_SUPPRESSIONS.remove(lookup);
                }
            }
        }
    }

    /**
     * Reports whether the current thread is currently executing an SDK-initiated history move on
     * {@code manager}.
     *
     * @param manager native {@code CUndoManager} instance
     * @return {@code true} when an SDK move is active for {@code manager} on the calling thread
     */
    static boolean isSdkMoveActiveOnCurrentThread(final Object manager) {
        if (manager == null) {
            return false;
        }
        final IdentityHashMap<Object, Integer> activeOnThread = ACTIVE_SDK_MOVES_BY_THREAD.get();
        return activeOnThread != null && activeOnThread.containsKey(manager);
    }

    private static boolean consumeSdkMoveSuppression(final Object manager, final int entryCount, final int position) {
        synchronized (SDK_MOVE_LOCK) {
            pruneSdkMovesLocked();
            final ManagerIdentityKey lookup = new ManagerIdentityKey(manager, null);
            final SdkMoveSuppression state = SDK_MOVE_SUPPRESSIONS.get(lookup);
            if (state == null) {
                return false;
            }
            if (state.activeDepth > 0) {
                return true;
            }
            SDK_MOVE_SUPPRESSIONS.remove(lookup);
            return state.hasSettled && state.settledEntryCount == entryCount && state.settledPosition == position;
        }
    }

    private static void pruneSdkMovesLocked() {
        for (Reference<?> ref; (ref = SDK_MOVE_COLLECTED.poll()) != null; ) {
            SDK_MOVE_SUPPRESSIONS.remove(ref);
        }
    }

    private static final class SdkMoveSuppression {
        private int activeDepth;
        private boolean hasSettled;
        private int settledEntryCount;
        private int settledPosition;
    }

    private static final class ManagerIdentityKey extends WeakReference<Object> {
        private final int hash;

        private ManagerIdentityKey(final Object manager, final ReferenceQueue<Object> queue) {
            super(manager, queue);
            this.hash = System.identityHashCode(manager);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            if (!(other instanceof ManagerIdentityKey candidate)) {
                return false;
            }
            final Object referent = get();
            return referent != null && referent == candidate.get();
        }
    }

    private void observeRecordedEntry(final NativeUndoIngressObserver.Event event, final boolean publishEvents) {
        final HistoryLifecycleEvent.Kind kind = event.entry()
                        .filter(EditorHistoryMetadataRegistry::claimsProvenance)
                        .isPresent()
                ? HistoryLifecycleEvent.Kind.TRANSACTION
                : HistoryLifecycleEvent.Kind.RECORD;
        try {
            acceptCommit(event, publishEvents);
        } finally {
            if (publishEvents) {
                final int entryCount = observer.entryCount();
                final int position = observer.position();
                historyEvents.on(kind, entryCount, position);
                historyEvents.after(kind, true, entryCount, position);
            }
        }
    }

    private void acceptCommit(final NativeUndoIngressObserver.Event event, final boolean publishEvents) {
        final Optional<Object> entry = event.entry();
        if (entry.isEmpty()) {
            if (publishEvents) {
                publish(CubismOperation.EXECUTE_EDITOR_COMMAND, CubismOperationOrigin.HOST_UI, event.label());
            }
            return;
        }
        if (EditorHistoryMetadataRegistry.claimsProvenance(entry.orElseThrow())) {
            suppressedOwnCommits.increment();
            return;
        }
        final boolean tip = isCurrentTip(entry.orElseThrow());
        final String label = event.label().orElse("History entry");
        final NativeHistoryDecodeResult decoded = decoders.decode(resolver, entry.orElseThrow(), label, tip);
        final HistoryEntryDetail detail = canvasMoveGesture.apply(
                entry.orElseThrow(), label, decoded.detail().orElse(null));
        // The snapshot projection runs later, when this entry may no longer be the tip and its
        // post state is no longer provably this entry's own. Persisting the commit-time decode is
        // the only way a later projection can still show what the commit actually did.
        if (detail != null && isObservedDetailWorthPersisting(detail)) {
            EditorHistoryMetadataRegistry.registerObserved(
                    entry.orElseThrow(), detail, decoded.observedNativeGroupCount());
        }
        if (!publishEvents) {
            return;
        }
        final NativeHistoryOperations.Resolution resolution = NativeHistoryOperations.resolve(detail);
        diagnose(tip, decoded, detail, resolution);
        publish(resolution.operation(), CubismOperationOrigin.HOST_UI, resolution.subjectId(), event.label());
        if (detail != null) {
            observedDetailConsumer.accept(detail);
        }
    }

    /**
     * Records why one confirmed edit classified the way it did.
     *
     * <p>Bounded and exception-proof: this exists to make a host run self-explaining, so it must
     * never fail an edit or flood the log. Only the first few edits of a session are described,
     * which is enough to tell a refused live-target read from a refusal by the mapping.</p>
     */
    private void diagnose(
            final boolean tip,
            final NativeHistoryDecodeResult decoded,
            final HistoryEntryDetail detail,
            final NativeHistoryOperations.Resolution resolution) {
        try {
            diagnosed.increment();
            if (diagnosed.sum() > MAX_DIAGNOSED_COMMITS) return;
            RuntimeDiagnostics.info(
                    COMPONENT,
                    "classified entry tip=" + tip
                            + " outcome=" + decoded.outcome()
                            + " diagnostic=" + decoded.diagnosticId()
                            + " detail=" + (detail == null ? "none" : detail.detailLevel())
                            + " group=" + (detail != null && detail.group().isPresent())
                            + " operation=" + resolution.operation());
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Diagnostics must never disturb classification.
        }
    }

    /**
     * Calculates whether this entry is still the undo manager's current tip.
     *
     * <p>A decode runs outside the host's listener loop, so the operator may have committed another
     * edit since the change was observed. An entry that is no longer the tip has a live target
     * holding a later edit's result, which must never be read as this entry's post state.</p>
     */
    private boolean isCurrentTip(final Object entry) {
        try {
            final Object raw = EditorHistoryCallSiteHelper.withHandles(
                    resolver, h -> h.editorHistoryManagerEntries().invoke(manager));
            final Object positionValue = EditorHistoryCallSiteHelper.withHandles(
                    resolver, h -> h.editorHistoryManagerPosition().invoke(manager));
            if (!(raw instanceof List<?> values) || !(positionValue instanceof Number number)) {
                return false;
            }
            return isCurrentTip(values, number.intValue(), entry);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    /**
     * Calculates whether one entry is the tip of the undo list the host just reported.
     *
     * <p>Package-private and pure so the rule can be pinned without a live host: the tip is the
     * entry at {@code position - 1} and only when the cursor is at the end of the list, because a
     * cursor behind the tail means later entries exist that could already have overwritten the
     * value being read.</p>
     *
     * @param values   the host's undo list
     * @param position the host's current position
     * @param entry    the entry being decoded
     * @return whether the live target still holds this entry's own result
     */
    static boolean isCurrentTip(final List<?> values, final int position, final Object entry) {
        return values != null && position > 0 && position == values.size() && values.get(position - 1) == entry;
    }

    private static boolean isObservedDetailWorthPersisting(final HistoryEntryDetail detail) {
        return !EditorHistorySnapshotSupport.containsPendingPostState(detail);
    }

    private void publish(
            final CubismOperation operation, final CubismOperationOrigin origin, final Optional<String> label) {
        publish(operation, origin, Optional.empty(), label);
    }

    private void publish(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Optional<String> label) {
        if (publisher.isOperationActiveOnCurrentThread(operation)
                || publisher.isOperationActiveOnCurrentThread(CubismOperation.EXECUTE_EDITOR_COMMAND)) {
            suppressedOwnCommits.increment();
            return;
        }
        publisher.publish(operation, origin, subjectId, label);
        published.increment();
    }
}
