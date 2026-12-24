package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;

/**
 * Single claimed consumer of {@link SwingUndoBridge} events for Cubism sub-editor Swing
 * {@code UndoManager} instances.
 *
 * <p>Strictly event-driven: hook callbacks only enqueue weak references in {@link SwingUndoBridge}
 * and trigger an asynchronous drain on {@code eventThread}. No timers, background threads, or
 * polling loops are used.</p>
 *
 * <p>When a Swing edit is an instance of the verified native bridge wrapper, this ingress reads
 * the wrapped {@code ACUndoable} and suppresses duplicate publication whenever that underlying
 * entry already flowed through {@link NativeUndoIngressObserver} or carries Turboism provenance.</p>
 */
public final class SwingUndoIngress implements AutoCloseable {

    private final VerifiedMemberResolver swingResolver;
    private final EditorHistorySnapshotProvider snapshotProvider;
    private final NativeEditIngress.Publisher publisher;
    private final Consumer<Runnable> eventThread;
    private final SwingUndoDecoderRegistry decoders = new SwingUndoDecoderRegistry();
    private final AtomicBoolean drainScheduled = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();
    private final LongAdder published = new LongAdder();
    private final LongAdder suppressedDuplicates = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAdder drained = new LongAdder();

    /**
     * Creates a Swing undo ingress consumer.
     *
     * @param swingResolver verified {@code editor-swing-history} slice resolver
     * @param snapshotProvider provider receiving sub-editor snapshots and lifecycle events
     * @param publisher receives semantic operation notifications for sub-editor edits
     * @param eventThread enqueue-only dispatcher onto the host event thread
     */
    public SwingUndoIngress(
            final VerifiedMemberResolver swingResolver,
            final EditorHistorySnapshotProvider snapshotProvider,
            final NativeEditIngress.Publisher publisher,
            final Consumer<Runnable> eventThread) {
        this.swingResolver = Objects.requireNonNull(swingResolver, "swingResolver");
        this.snapshotProvider = Objects.requireNonNull(snapshotProvider, "snapshotProvider");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.eventThread = Objects.requireNonNull(eventThread, "eventThread");
    }

    /** Binds this ingress to {@link SwingUndoBridge} so hook callbacks schedule drains. */
    public void attach() {
        if (closed.get()) {
            throw new IllegalStateException("SwingUndoIngress is closed");
        }
        SwingUndoBridge.bind(this::requestDrain);
    }

    /**
     * Drains queued Swing undo events on the event thread.
     *
     * @return number of live events processed
     */
    public int drain() {
        drainScheduled.set(false);
        if (closed.get()) {
            return 0;
        }
        final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations = new IdentityHashMap<>();
        final List<Object> observationOrder = new ArrayList<>();
        final int count = SwingUndoBridge.drain(event -> accept(event, pendingObservations, observationOrder));
        flushObservations(pendingObservations, observationOrder);
        return count;
    }

    void accept(final SwingUndoBridge.DrainedEvent event) {
        final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations = new IdentityHashMap<>(1);
        final List<Object> observationOrder = new ArrayList<>(1);
        accept(event, pendingObservations, observationOrder);
        flushObservations(pendingObservations, observationOrder);
    }

    private void accept(
            final SwingUndoBridge.DrainedEvent event,
            final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations,
            final List<Object> observationOrder) {
        drained.increment();
        try {
            switch (event.operation()) {
                case ADD_EDIT -> acceptAddEdit(event.manager(), event.edit(), pendingObservations, observationOrder);
                case UNDO -> {
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.UNDO, pendingObservations, observationOrder);
                    publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
                }
                case REDO -> {
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.REDO, pendingObservations, observationOrder);
                    publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
                }
                case UNDO_OR_REDO -> {
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.MOVE_TO, pendingObservations, observationOrder);
                    publish(
                            CubismOperation.EXECUTE_EDITOR_COMMAND,
                            CubismOperationOrigin.HOST_UI,
                            Optional.empty(),
                            Optional.of("Undo or Redo"));
                }
                case DISCARD_ALL_EDITS ->
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.MOVE_TO, pendingObservations, observationOrder);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    private void acceptAddEdit(
            final Object manager,
            final Optional<Object> maybeEdit,
            final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations,
            final List<Object> observationOrder) {
        if (maybeEdit.isPresent()) {
            final Object edit = maybeEdit.orElseThrow();
            if (isDuplicateNativeBridgeWrapper(edit)) {
                suppressedDuplicates.increment();
                return;
            }
            final SwingUndoDecoderRegistry.SwingDecodeResult decoded = decoders.decode(swingResolver, edit);
            EditorHistoryMetadataRegistry.registerObservedSwing(edit, decoded);
            queueObservation(manager, HistoryLifecycleEvent.Kind.RECORD, pendingObservations, observationOrder);
            publish(
                    CubismOperation.EXECUTE_EDITOR_COMMAND,
                    CubismOperationOrigin.HOST_UI,
                    Optional.of(decoded.domain()),
                    Optional.of(decoded.label()));
            return;
        }
        queueObservation(manager, HistoryLifecycleEvent.Kind.RECORD, pendingObservations, observationOrder);
        publish(
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                CubismOperationOrigin.HOST_UI,
                Optional.empty(),
                Optional.empty());
    }

    private static void queueObservation(
            final Object manager,
            final HistoryLifecycleEvent.Kind kind,
            final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations,
            final List<Object> observationOrder) {
        if (pendingObservations.put(manager, kind) == null) {
            observationOrder.add(manager);
        }
    }

    private void flushObservations(
            final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations,
            final List<Object> observationOrder) {
        for (final Object manager : observationOrder) {
            final HistoryLifecycleEvent.Kind kind = pendingObservations.get(manager);
            try {
                snapshotProvider.recordSwingObservation(manager, swingResolver, kind);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.increment();
            }
        }
    }

    private boolean isDuplicateNativeBridgeWrapper(final Object edit) {
        if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS)
                || !swingResolver.hasAlias(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS)) {
            return false;
        }
        try {
            if (!swingResolver.isExactInstance(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_CLASS_ALIAS, edit)) {
                return false;
            }
            final Object wrapped =
                    swingResolver.readField(EditorSwingHistorySliceLoader.NATIVE_BRIDGE_WRAPPED_FIELD_ALIAS, edit);
            if (wrapped == null) {
                return false;
            }
            return EditorHistoryMetadataRegistry.wasNativeIngressObserved(wrapped)
                    || EditorHistoryMetadataRegistry.claimsProvenance(wrapped);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void requestDrain() {
        if (closed.get()) {
            return;
        }
        if (!drainScheduled.compareAndSet(false, true)) {
            return;
        }
        try {
            eventThread.accept(this::drain);
        } catch (Throwable refused) {
            FatalErrors.rethrowIfFatal(refused);
            drainScheduled.set(false);
        }
    }

    private void publish(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Optional<String> label) {
        publisher.publish(operation, origin, subjectId, label);
        published.increment();
    }

    /**
     * Returns the number of Swing undo operations published to the runtime broker.
     *
     * @return published operation count
     */
    public long publishedCount() {
        return published.sum();
    }

    /**
     * Returns the number of native-bridge wrapper edits suppressed as duplicates.
     *
     * @return suppressed duplicate count
     */
    public long suppressedDuplicateCount() {
        return suppressedDuplicates.sum();
    }

    /**
     * Returns the number of ingress processing failures isolated during drain.
     *
     * @return isolated failure count
     */
    public long failureCount() {
        return failures.sum();
    }

    /**
     * Returns the total number of queued Swing undo events drained from the bridge.
     *
     * @return drained event count
     */
    public long drainedCount() {
        return drained.sum();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        drainScheduled.set(false);
        SwingUndoBridge.unbind();
    }
}
