package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Consumer;
import java.util.function.Supplier;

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

    private static final int MAX_TRACKED_MANAGERS = 256;

    private final VerifiedMemberResolver swingResolver;
    private final EditorHistorySnapshotProvider snapshotProvider;
    private final NativeEditIngress.Publisher publisher;
    private final Consumer<Runnable> eventThread;
    private final SwingUndoDecoderRegistry decoders;
    private final Map<String, Integer> lastObservedPositions = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(final Map.Entry<String, Integer> eldest) {
            return size() > MAX_TRACKED_MANAGERS;
        }
    };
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
        this(swingResolver, snapshotProvider, publisher, eventThread, null, Optional::empty);
    }

    /**
     * Creates a Swing undo ingress consumer with optional native bridge unwrapping.
     *
     * @param swingResolver verified {@code editor-swing-history} slice resolver
     * @param snapshotProvider provider receiving sub-editor snapshots and lifecycle events
     * @param publisher receives semantic operation notifications for sub-editor edits
     * @param eventThread enqueue-only dispatcher onto the host event thread
     * @param nativeDecoders optional native history decoder registry for bridge unwrapping
     * @param nativeResolver supplier of the optional native editor-model resolver
     */
    public SwingUndoIngress(
            final VerifiedMemberResolver swingResolver,
            final EditorHistorySnapshotProvider snapshotProvider,
            final NativeEditIngress.Publisher publisher,
            final Consumer<Runnable> eventThread,
            final NativeHistoryDecoderRegistry nativeDecoders,
            final Supplier<Optional<VerifiedMemberResolver>> nativeResolver) {
        this.swingResolver = Objects.requireNonNull(swingResolver, "swingResolver");
        this.snapshotProvider = Objects.requireNonNull(snapshotProvider, "snapshotProvider");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.eventThread = Objects.requireNonNull(eventThread, "eventThread");
        this.decoders =
                new SwingUndoDecoderRegistry(nativeDecoders, Objects.requireNonNull(nativeResolver, "nativeResolver"));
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
                    if (isStandardSwingUndoManager(event.manager())) {
                        snapshotProvider.recordShadowSwingUndo(event.manager());
                    }
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.UNDO, pendingObservations, observationOrder);
                    publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
                }
                case REDO -> {
                    if (isStandardSwingUndoManager(event.manager())) {
                        snapshotProvider.recordShadowSwingRedo(event.manager());
                    }
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.REDO, pendingObservations, observationOrder);
                    publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
                }
                case UNDO_OR_REDO -> acceptUndoOrRedo(event.manager(), pendingObservations);
                case DISCARD_ALL_EDITS -> {
                    if (isStandardSwingUndoManager(event.manager())) {
                        snapshotProvider.recordShadowSwingDiscardAll(event.manager());
                    }
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.MOVE_TO, pendingObservations, observationOrder);
                }
                case END_GROUP ->
                    queueObservation(
                            event.manager(), HistoryLifecycleEvent.Kind.RECORD, pendingObservations, observationOrder);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    private void acceptUndoOrRedo(
            final Object manager, final IdentityHashMap<Object, HistoryLifecycleEvent.Kind> pendingObservations) {
        pendingObservations.remove(manager);
        final Optional<HistorySnapshot> observed =
                snapshotProvider.recordSwingObservation(manager, swingResolver, HistoryLifecycleEvent.Kind.MOVE_TO);
        if (observed.isEmpty()) {
            return;
        }
        final HistorySnapshot snapshot = observed.orElseThrow();
        final String managerId = snapshot.managerBindingId();
        final Integer previousPosition;
        synchronized (lastObservedPositions) {
            previousPosition = lastObservedPositions.put(managerId, snapshot.position());
        }
        if (previousPosition != null) {
            if (snapshot.position() < previousPosition) {
                publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            } else if (snapshot.position() > previousPosition) {
                publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
            }
            return;
        }
        if (!snapshot.canUndo() && snapshot.canRedo()) {
            publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
        } else if (snapshot.canUndo() && !snapshot.canRedo()) {
            publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
        }
    }

    private void recordPosition(final Optional<HistorySnapshot> observed) {
        if (observed.isEmpty()) {
            return;
        }
        final HistorySnapshot snapshot = observed.orElseThrow();
        synchronized (lastObservedPositions) {
            lastObservedPositions.put(snapshot.managerBindingId(), snapshot.position());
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
            if (isStandardSwingUndoManager(manager)) {
                snapshotProvider.recordShadowSwingAddEdit(manager, edit);
            }
            queueObservation(manager, HistoryLifecycleEvent.Kind.RECORD, pendingObservations, observationOrder);
            final CubismOperation operation = resolveOperation(decoded.domain(), decoded.detail());
            publish(
                    operation,
                    CubismOperationOrigin.HOST_UI,
                    Optional.of(decoded.domain()),
                    Optional.of(decoded.label()));
            return;
        }
        queueObservation(manager, HistoryLifecycleEvent.Kind.RECORD, pendingObservations, observationOrder);
        publish(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                CubismOperationOrigin.HOST_UI,
                Optional.empty(),
                Optional.empty());
    }

    static CubismOperation resolveOperation(final String domain, final HistoryEntryDetail detail) {
        final String normalized = domain == null ? "" : domain.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "SWING.PHYSICS" -> CubismOperation.UPDATE_PHYSICS_SETTINGS;
            case "SWING.ATLAS_EDITOR" -> CubismOperation.UPDATE_MODEL_TEXTURES;
            case "SWING.TEMPLATE" -> CubismOperation.APPLY_TEMPLATE_TRANSFORM;
            case "SWING.SCENE_BLENDING" -> CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS;
            case "SWING.MOVIE_TRACK", "SWING.MOVIE_EDITOR" -> resolveMovieEditorOperation(detail);
            case "SWING.ANIME" -> resolveAnimeOperation(detail);
            case "SWING.MORPH_EDITOR" -> CubismOperation.UPDATE_MORPH_EDITOR;
            case "SWING.DESIGN_LAYER" -> CubismOperation.UPDATE_DESIGN_LAYER;
            case "SWING.COMPOUND", "SWING.MANAGER" -> resolveCompoundOperation(detail);
            default -> CubismOperation.UPDATE_EDITOR_UI_STATE;
        };
    }

    private static CubismOperation resolveMovieEditorOperation(final HistoryEntryDetail detail) {
        if (detail != null) {
            for (final HistoryTarget target : detail.targets()) {
                final String type = target.type();
                if ("MOVIE_ATTR".equals(type)) {
                    return CubismOperation.UPDATE_ANIMATION_ATTRIBUTE;
                }
                if ("MOVIE_SCENE".equals(type)) {
                    return CubismOperation.UPDATE_ANIMATION_SCENE;
                }
                if ("MOVIE_TRACK".equals(type) || "MOVIE_EFFECT".equals(type)) {
                    return CubismOperation.UPDATE_ANIMATION_TRACK;
                }
            }
        }
        return CubismOperation.UPDATE_ANIMATION_TRACK;
    }

    private static CubismOperation resolveAnimeOperation(final HistoryEntryDetail detail) {
        if (detail != null) {
            for (final HistoryTarget target : detail.targets()) {
                final String type = target.type();
                if ("ANIME_ATTR".equals(type) || "MOVIE_ATTR".equals(type)) {
                    return CubismOperation.UPDATE_ANIMATION_ATTRIBUTE;
                }
                if ("ANIME_SCENE".equals(type) || "MOVIE_SCENE".equals(type)) {
                    return CubismOperation.UPDATE_ANIMATION_SCENE;
                }
            }
        }
        return CubismOperation.UPDATE_ANIMATION_TRACK;
    }

    private static CubismOperation resolveCompoundOperation(final HistoryEntryDetail detail) {
        if (detail != null && detail.group().isPresent()) {
            for (final HistoryEntryDetail child : detail.group().orElseThrow().children()) {
                for (final HistoryTarget target : child.targets()) {
                    final CubismOperation fromTarget = operationForTargetType(target.type());
                    if (fromTarget != null) {
                        return fromTarget;
                    }
                }
            }
        }
        return CubismOperation.UPDATE_EDITOR_UI_STATE;
    }

    private static CubismOperation operationForTargetType(final String type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case "PHYSICS_SETTINGS", "PHYSICS_PRESET", "PHYSICS_SETTINGS_SET" ->
                CubismOperation.UPDATE_PHYSICS_SETTINGS;
            case "ATLAS_ITEM", "ATLAS_LAYER", "ATLAS_CANVAS", "ATLAS_TAB" -> CubismOperation.UPDATE_MODEL_TEXTURES;
            case "TEMPLATE_TRANSFORM" -> CubismOperation.APPLY_TEMPLATE_TRANSFORM;
            case "SCENE_BLENDING_SETTINGS" -> CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS;
            case "MOVIE_ATTR", "ANIME_ATTR" -> CubismOperation.UPDATE_ANIMATION_ATTRIBUTE;
            case "MOVIE_SCENE", "ANIME_SCENE" -> CubismOperation.UPDATE_ANIMATION_SCENE;
            case "MOVIE_TRACK", "MOVIE_EFFECT" -> CubismOperation.UPDATE_ANIMATION_TRACK;
            case "MORPH_TEXTURE", "MORPH_RELOCATOR", "MORPH_TAB" -> CubismOperation.UPDATE_MORPH_EDITOR;
            case "DESIGN_LAYER" -> CubismOperation.UPDATE_DESIGN_LAYER;
            default -> null;
        };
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
            final HistoryLifecycleEvent.Kind kind = pendingObservations.remove(manager);
            if (kind == null) {
                continue;
            }
            try {
                recordPosition(snapshotProvider.recordSwingObservation(manager, swingResolver, kind));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.increment();
            }
        }
    }

    private boolean isStandardSwingUndoManager(final Object manager) {
        if (!(manager instanceof javax.swing.undo.UndoManager)) {
            return false;
        }
        if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS)) {
            try {
                if (swingResolver.isInstance(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS, manager)) {
                    return false;
                }
            } catch (RuntimeException unavailable) {
                // Interface class absent in synthetic test classloader; fall through to concrete manager check.
            }
        }
        if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)) {
            try {
                if (swingResolver.isInstance(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, manager)) {
                    return false;
                }
            } catch (RuntimeException unavailable) {
                return true;
            }
        }
        return true;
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
