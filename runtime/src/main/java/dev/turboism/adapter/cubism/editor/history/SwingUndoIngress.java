package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry.SwingUndoDecodeContext;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
    private static final int MAX_COMPOUND_DEPTH = 8;
    private static final int MAX_COMPOUND_NODES = 128;

    private record PendingObservation(HistoryLifecycleEvent.Kind kind, SwingUndoBridge.EventState eventState) {}

    private record DrainedWithState(SwingUndoBridge.DrainedEvent event, SwingUndoBridge.EventState eventState) {}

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
        final List<DrainedWithState> batch = new ArrayList<>();
        final int count = SwingUndoBridge.drainWithState(
                (event, eventState) -> batch.add(new DrainedWithState(event, eventState)));
        if (batch.isEmpty()) {
            return count;
        }
        final IdentityHashMap<Object, Integer> lastDestructiveIndex = new IdentityHashMap<>();
        for (int i = 0; i < batch.size(); i++) {
            final SwingUndoBridge.DrainedEvent event = batch.get(i).event();
            final SwingUndoBridge.Operation op = event.operation();
            if (op == SwingUndoBridge.Operation.ADD_EDIT || op == SwingUndoBridge.Operation.DISCARD_ALL_EDITS) {
                lastDestructiveIndex.put(event.manager(), i);
            }
        }
        final IdentityHashMap<Object, PendingObservation> pendingObservations = new IdentityHashMap<>();
        final List<Object> observationOrder = new ArrayList<>();
        for (int i = 0; i < batch.size(); i++) {
            final DrainedWithState item = batch.get(i);
            final Integer lastDestructive =
                    lastDestructiveIndex.get(item.event().manager());
            final boolean safeToPruneDead = lastDestructive == null || lastDestructive <= i;
            accept(item.event(), item.eventState(), safeToPruneDead, pendingObservations, observationOrder);
        }
        flushObservations(pendingObservations, observationOrder);
        return count;
    }

    void accept(final SwingUndoBridge.DrainedEvent event) {
        final IdentityHashMap<Object, PendingObservation> pendingObservations = new IdentityHashMap<>(1);
        final List<Object> observationOrder = new ArrayList<>(1);
        accept(event, null, true, pendingObservations, observationOrder);
        flushObservations(pendingObservations, observationOrder);
    }

    private void accept(
            final SwingUndoBridge.DrainedEvent event,
            final SwingUndoBridge.EventState eventState,
            final boolean safeToPruneDead,
            final IdentityHashMap<Object, PendingObservation> pendingObservations,
            final List<Object> observationOrder) {
        drained.increment();
        try {
            final Object manager = event.manager();
            final boolean standardManager = isStandardSwingUndoManager(manager);
            if (standardManager && !isStandardManagerInProgress(manager, eventState)) {
                pendingObservations.remove(manager);
                snapshotProvider.clearShadowSwing(manager);
                return;
            }
            switch (event.operation()) {
                case ADD_EDIT ->
                    acceptAddEdit(manager, event.edit(), eventState, pendingObservations, observationOrder);
                case UNDO -> {
                    EditorHistoryMetadataRegistry.recordSwingUndoTransition();
                    if (standardManager) {
                        snapshotProvider.recordShadowSwingUndo(manager, eventState, safeToPruneDead);
                    }
                    queueObservation(
                            manager,
                            HistoryLifecycleEvent.Kind.UNDO,
                            eventState,
                            pendingObservations,
                            observationOrder);
                    publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
                }
                case REDO -> {
                    EditorHistoryMetadataRegistry.recordSwingUndoTransition();
                    if (standardManager) {
                        snapshotProvider.recordShadowSwingRedo(manager, eventState, safeToPruneDead);
                    }
                    queueObservation(
                            manager,
                            HistoryLifecycleEvent.Kind.REDO,
                            eventState,
                            pendingObservations,
                            observationOrder);
                    publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
                }
                case UNDO_OR_REDO ->
                    acceptUndoOrRedo(manager, standardManager, eventState, safeToPruneDead, pendingObservations);
                case DISCARD_ALL_EDITS -> {
                    if (standardManager) {
                        snapshotProvider.recordShadowSwingDiscardAll(manager);
                    }
                    queueObservation(
                            manager,
                            HistoryLifecycleEvent.Kind.MOVE_TO,
                            eventState,
                            pendingObservations,
                            observationOrder);
                }
                case END_GROUP ->
                    queueObservation(
                            manager,
                            HistoryLifecycleEvent.Kind.RECORD,
                            eventState,
                            pendingObservations,
                            observationOrder);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
        }
    }

    private void acceptUndoOrRedo(
            final Object manager,
            final boolean standardManager,
            final SwingUndoBridge.EventState eventState,
            final boolean safeToPruneDead,
            final IdentityHashMap<Object, PendingObservation> pendingObservations) {
        final PendingObservation pending = pendingObservations.remove(manager);
        if (standardManager && pending != null) {
            recordPosition(
                    snapshotProvider.observeSwing(manager, swingResolver, pending.kind(), pending.eventState(), false));
        }
        final int shadowDelta = standardManager
                ? snapshotProvider.recordShadowSwingUndoOrRedo(manager, eventState, safeToPruneDead)
                : 0;
        EditorHistoryMetadataRegistry.recordSwingUndoTransition();
        final Optional<EditorHistorySnapshotProvider.SwingObservationSummary> observed = snapshotProvider.observeSwing(
                manager, swingResolver, HistoryLifecycleEvent.Kind.MOVE_TO, eventState, safeToPruneDead);
        if (observed.isEmpty()) {
            return;
        }
        final EditorHistorySnapshotProvider.SwingObservationSummary summary = observed.orElseThrow();
        final String managerId = summary.managerBindingId();
        final Integer previousPosition;
        synchronized (lastObservedPositions) {
            previousPosition = lastObservedPositions.put(managerId, summary.position());
        }
        if (previousPosition != null) {
            if (summary.position() < previousPosition) {
                publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
                return;
            }
            if (summary.position() > previousPosition) {
                publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
                return;
            }
            if (shadowDelta < 0) {
                publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            } else if (shadowDelta > 0) {
                publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
            }
            return;
        }
        if (shadowDelta < 0) {
            publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
            return;
        }
        if (shadowDelta > 0) {
            publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
            return;
        }
        if (!summary.canUndo() && summary.canRedo()) {
            publish(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
        } else if (summary.canUndo() && !summary.canRedo()) {
            publish(CubismOperation.REDO, CubismOperationOrigin.REDO, Optional.empty(), Optional.empty());
        }
    }

    private void recordPosition(final Optional<EditorHistorySnapshotProvider.SwingObservationSummary> observed) {
        if (observed.isEmpty()) {
            return;
        }
        final EditorHistorySnapshotProvider.SwingObservationSummary summary = observed.orElseThrow();
        synchronized (lastObservedPositions) {
            lastObservedPositions.put(summary.managerBindingId(), summary.position());
        }
    }

    private void acceptAddEdit(
            final Object manager,
            final Optional<Object> maybeEdit,
            final SwingUndoBridge.EventState eventState,
            final IdentityHashMap<Object, PendingObservation> pendingObservations,
            final List<Object> observationOrder) {
        if (maybeEdit.isPresent()) {
            final Object edit = maybeEdit.orElseThrow();
            if (isDuplicateNativeBridgeWrapper(edit)) {
                suppressedDuplicates.increment();
                return;
            }
            final SwingUndoDecoderRegistry.SwingDecodeResult decoded =
                    decoders.decode(swingResolver, edit, SwingUndoDecodeContext.ADD_EDIT_TIP);
            EditorHistoryMetadataRegistry.registerObservedSwing(edit, decoded);
            if (isStandardSwingUndoManager(manager)) {
                snapshotProvider.recordShadowSwingAddEdit(manager, edit, eventState);
            }
            queueObservation(
                    manager, HistoryLifecycleEvent.Kind.RECORD, eventState, pendingObservations, observationOrder);
            final NativeHistoryOperations.Resolution resolution = resolveEntry(decoded.domain(), decoded.detail());
            publish(
                    resolution.operation(),
                    CubismOperationOrigin.HOST_UI,
                    resolution.subjectId(),
                    Optional.of(decoded.label()));
            return;
        }
        queueObservation(manager, HistoryLifecycleEvent.Kind.RECORD, eventState, pendingObservations, observationOrder);
        publish(
                CubismOperation.UPDATE_EDITOR_UI_STATE,
                CubismOperationOrigin.HOST_UI,
                Optional.empty(),
                Optional.empty());
    }

    static CubismOperation resolveOperation(final String domain, final HistoryEntryDetail detail) {
        return resolveEntry(domain, detail).operation();
    }

    static NativeHistoryOperations.Resolution resolveEntry(final String domain, final HistoryEntryDetail detail) {
        final String normalized = domain == null ? "" : domain.trim().toUpperCase(Locale.ROOT);
        final Optional<String> domainSubject = fallbackSubject(domain);
        return switch (normalized) {
            case "SWING.PHYSICS" ->
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_PHYSICS_SETTINGS, domainSubject);
            case "SWING.ATLAS_EDITOR" ->
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_MODEL_TEXTURES, domainSubject);
            case "SWING.TEMPLATE" ->
                new NativeHistoryOperations.Resolution(CubismOperation.APPLY_TEMPLATE_TRANSFORM, domainSubject);
            case "SWING.SCENE_BLENDING" ->
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS, domainSubject);
            case "SWING.MOVIE_TRACK", "SWING.MOVIE_EDITOR" ->
                new NativeHistoryOperations.Resolution(resolveMovieEditorOperation(detail), domainSubject);
            case "SWING.ANIME" -> new NativeHistoryOperations.Resolution(resolveAnimeOperation(detail), domainSubject);
            case "SWING.MORPH_EDITOR" ->
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_MORPH_EDITOR, domainSubject);
            case "SWING.DESIGN_LAYER" ->
                new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_DESIGN_LAYER, domainSubject);
            case "SWING.BRIDGE" -> resolveBridgeEntry(detail, domainSubject);
            case "SWING.COMPOUND", "SWING.MANAGER" ->
                resolveCompound(detail)
                        .orElseGet(() -> new NativeHistoryOperations.Resolution(
                                CubismOperation.UPDATE_EDITOR_UI_STATE, domainSubject));
            default -> new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_EDITOR_UI_STATE, domainSubject);
        };
    }

    private static NativeHistoryOperations.Resolution resolveBridgeEntry(
            final HistoryEntryDetail detail, final Optional<String> domainSubject) {
        if (detail != null) {
            final NativeHistoryOperations.Resolution nativeResolution = NativeHistoryOperations.resolve(detail);
            if (nativeResolution.operation() != CubismOperation.EXECUTE_EDITOR_COMMAND) {
                return nativeResolution;
            }
        }
        return new NativeHistoryOperations.Resolution(CubismOperation.UPDATE_EDITOR_UI_STATE, domainSubject);
    }

    private static Optional<String> fallbackSubject(final String domain) {
        if (domain == null || domain.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(domain);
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

    private static Optional<NativeHistoryOperations.Resolution> resolveCompound(final HistoryEntryDetail detail) {
        if (detail == null || detail.group().isEmpty()) {
            return Optional.empty();
        }
        final List<HistoryEntryDetail> leaves = new ArrayList<>();
        final int[] visitedNodes = new int[1];
        final Set<HistoryGroup> activeGroups = Collections.newSetFromMap(new IdentityHashMap<>());
        if (!flattenCompound(detail.group().orElseThrow(), leaves, 0, visitedNodes, activeGroups) || leaves.isEmpty()) {
            return Optional.empty();
        }
        CubismOperation combined = null;
        Optional<String> sharedSubject = null;
        String sharedTargetType = null;
        boolean sameSubject = true;
        boolean sameTargetType = true;
        boolean mergedHierarchyParentWithProperties = false;
        for (final HistoryEntryDetail leaf : leaves) {
            final Optional<NativeHistoryOperations.Resolution> resolved = resolveCompoundLeaf(leaf);
            if (resolved.isEmpty()) {
                return Optional.empty();
            }
            final NativeHistoryOperations.Resolution value = resolved.orElseThrow();
            final String leafTargetType = singleTargetType(leaf);
            if (sharedSubject == null) {
                sharedSubject = value.subjectId();
                sharedTargetType = leafTargetType;
            } else {
                if (!sharedSubject.equals(value.subjectId())) {
                    sameSubject = false;
                }
                if (sharedTargetType == null || !sharedTargetType.equals(leafTargetType)) {
                    sameTargetType = false;
                }
            }
            final String confirmedSingleTargetType =
                    sameSubject && sameTargetType && sharedSubject.isPresent() ? sharedTargetType : null;
            final CubismOperation previous = combined;
            combined = NativeHistoryOperations.combineCompoundOperations(
                    previous, value.operation(), confirmedSingleTargetType);
            if (combined == null) {
                return Optional.empty();
            }
            if (previous != null
                    && previous != value.operation()
                    && (NativeHistoryOperations.isHierarchyParentOperation(previous)
                            || NativeHistoryOperations.isHierarchyParentOperation(value.operation()))) {
                mergedHierarchyParentWithProperties = true;
            }
        }
        if (combined == null || combined == CubismOperation.EXECUTE_EDITOR_COMMAND) {
            return Optional.empty();
        }
        if (mergedHierarchyParentWithProperties
                && (!sameSubject || !sameTargetType || sharedSubject == null || sharedSubject.isEmpty())) {
            return Optional.empty();
        }
        return Optional.of(new NativeHistoryOperations.Resolution(
                combined, sameSubject && sharedSubject != null ? sharedSubject : Optional.empty()));
    }

    private static boolean flattenCompound(
            final HistoryGroup group,
            final List<HistoryEntryDetail> leaves,
            final int depth,
            final int[] visitedNodes,
            final Set<HistoryGroup> activeGroups) {
        if (group == null || group.truncated() || group.children().isEmpty() || depth > MAX_COMPOUND_DEPTH) {
            return false;
        }
        if (!activeGroups.add(group)) {
            return false;
        }
        try {
            for (final HistoryEntryDetail child : group.children()) {
                if (child == null || ++visitedNodes[0] > MAX_COMPOUND_NODES) {
                    return false;
                }
                if (child.group().isPresent()) {
                    if (!flattenCompound(child.group().orElseThrow(), leaves, depth + 1, visitedNodes, activeGroups)) {
                        return false;
                    }
                } else {
                    leaves.add(child);
                }
            }
            return true;
        } finally {
            activeGroups.remove(group);
        }
    }

    private static Optional<NativeHistoryOperations.Resolution> resolveCompoundLeaf(final HistoryEntryDetail leaf) {
        if (!leaf.targets().isEmpty()) {
            CubismOperation swingOp = null;
            boolean allMapped = true;
            for (final HistoryTarget target : leaf.targets()) {
                final CubismOperation fromTarget = operationForTargetType(target.type());
                if (fromTarget == null) {
                    allMapped = false;
                    break;
                }
                if (swingOp != null && swingOp != fromTarget) {
                    return Optional.empty();
                }
                swingOp = fromTarget;
            }
            if (allMapped && swingOp != null) {
                return Optional.of(new NativeHistoryOperations.Resolution(swingOp, singleTargetSubject(leaf)));
            }
            if (swingOp != null) {
                return Optional.empty();
            }
        }
        final NativeHistoryOperations.Resolution nativeResolution = NativeHistoryOperations.resolve(leaf);
        if (nativeResolution.operation() != CubismOperation.EXECUTE_EDITOR_COMMAND) {
            return Optional.of(nativeResolution);
        }
        return Optional.empty();
    }

    private static Optional<String> singleTargetSubject(final HistoryEntryDetail leaf) {
        if (leaf.targets().size() != 1) {
            return Optional.empty();
        }
        return leaf.targets().get(0).id();
    }

    private static String singleTargetType(final HistoryEntryDetail leaf) {
        return leaf.targets().size() == 1 ? leaf.targets().get(0).type() : null;
    }

    private static CubismOperation operationForTargetType(final String type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case "PHYSICS_SETTINGS", "PHYSICS_PRESET", "PHYSICS_SETTINGS_SET", "SWING.PHYSICS" ->
                CubismOperation.UPDATE_PHYSICS_SETTINGS;
            case "ATLAS_ITEM", "ATLAS_LAYER", "ATLAS_CANVAS", "ATLAS_TAB", "SWING.ATLAS_EDITOR" ->
                CubismOperation.UPDATE_MODEL_TEXTURES;
            case "TEMPLATE_TRANSFORM", "SWING.TEMPLATE" -> CubismOperation.APPLY_TEMPLATE_TRANSFORM;
            case "SCENE_BLENDING_SETTINGS", "SWING.SCENE_BLENDING" -> CubismOperation.UPDATE_SCENE_BLENDING_SETTINGS;
            case "MOVIE_ATTR", "ANIME_ATTR" -> CubismOperation.UPDATE_ANIMATION_ATTRIBUTE;
            case "MOVIE_SCENE", "ANIME_SCENE" -> CubismOperation.UPDATE_ANIMATION_SCENE;
            case "MOVIE_TRACK", "MOVIE_EFFECT", "SWING.MOVIE_TRACK", "SWING.MOVIE_EDITOR", "SWING.ANIME" ->
                CubismOperation.UPDATE_ANIMATION_TRACK;
            case "MORPH_TEXTURE", "MORPH_RELOCATOR", "MORPH_TAB", "SWING.MORPH_EDITOR" ->
                CubismOperation.UPDATE_MORPH_EDITOR;
            case "DESIGN_LAYER", "SWING.DESIGN_LAYER" -> CubismOperation.UPDATE_DESIGN_LAYER;
            default -> null;
        };
    }

    private static void queueObservation(
            final Object manager,
            final HistoryLifecycleEvent.Kind kind,
            final SwingUndoBridge.EventState eventState,
            final IdentityHashMap<Object, PendingObservation> pendingObservations,
            final List<Object> observationOrder) {
        if (pendingObservations.put(manager, new PendingObservation(kind, eventState)) == null) {
            observationOrder.add(manager);
        }
    }

    private void flushObservations(
            final IdentityHashMap<Object, PendingObservation> pendingObservations,
            final List<Object> observationOrder) {
        for (final Object manager : observationOrder) {
            final PendingObservation pending = pendingObservations.remove(manager);
            if (pending == null) {
                continue;
            }
            try {
                recordPosition(snapshotProvider.observeSwing(manager, swingResolver, pending.kind(), null));
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                failures.increment();
            }
        }
    }

    private static boolean isStandardManagerInProgress(
            final Object manager, final SwingUndoBridge.EventState eventState) {
        if (eventState != null && !eventState.inProgress()) {
            return false;
        }
        return !(manager instanceof javax.swing.undo.UndoManager standardManager) || standardManager.isInProgress();
    }

    private boolean isStandardSwingUndoManager(final Object manager) {
        if (!(manager instanceof javax.swing.undo.UndoManager)) {
            return false;
        }
        if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS)) {
            try {
                if (EditorHistoryCallSiteHelper.withHandles(
                        swingResolver,
                        h -> h.editorSwingHistoryManagerInterfaceClass().isInstance(manager))) {
                    return false;
                }
            } catch (RuntimeException unavailable) {
                // Interface class absent in synthetic test classloader; fall through to concrete manager check.
            }
        }
        if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)) {
            try {
                if (EditorHistoryCallSiteHelper.withHandles(
                        swingResolver, h -> h.editorSwingHistoryManagerClass().isInstance(manager))) {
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
            if (!EditorHistoryCallSiteHelper.withHandles(
                    swingResolver, h -> h.editorSwingHistoryBridgeWrapperClass().isExactInstance(edit))) {
                return false;
            }
            final Object wrapped = EditorHistoryCallSiteHelper.withHandles(
                    swingResolver,
                    h -> h.editorSwingHistoryBridgeWrapperWrappedEdit().read(edit));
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
