package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecodeResult;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.mapping.verification.EditorSwingHistorySliceLoader;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistoryMoveSelectorContract;
import dev.turboism.mapping.verification.selector.EditorHistoryReadSelectorContract;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistoryEntry;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryMoveResult;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.ui.host.EdtDispatch;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.swing.undo.UndoManager;

/** Read-only Main-mode projection of the active document's verified native Undo manager. */
public final class EditorHistorySnapshotProvider implements CubismHistory {

    private final Supplier<Optional<VerifiedMemberResolver>> resolver;
    private final LongSupplier generation;
    private final Supplier<Optional<VerifiedMemberResolver>> swingResolver;
    private final Object revisionLock = new Object();
    private final BindingIdentityTracker documentIdentities;
    private final NativeHistoryDecoderRegistry nativeDecoders = new NativeHistoryDecoderRegistry();
    private final BindingIdentityTracker managerIdentities;
    private final BindingIdentityTracker swingScopeIdentities = new BindingIdentityTracker("swing-history-scope-");
    private final BindingIdentityTracker swingManagerIdentities = new BindingIdentityTracker("swing-history-manager-");
    private final BindingIdentityTracker standaloneNativeScopeIdentities =
            new BindingIdentityTracker("native-sub-history-scope-");
    private final BindingIdentityTracker standaloneNativeManagerIdentities =
            new BindingIdentityTracker("native-sub-history-manager-");
    private final SwingUndoDecoderRegistry swingDecoders;
    private final HistorySwingManagerTracker swingManagers = new HistorySwingManagerTracker();
    private final HistorySwingManagerTracker standaloneNativeManagers = new HistorySwingManagerTracker();
    private final HistoryDecodedDetailMemo decodedDetails = new HistoryDecodedDetailMemo();
    private final HistoryLifecycleEvents lifecycleEvents = new HistoryLifecycleEvents();
    private final AtomicLong swingDecodeCount = new AtomicLong();
    private final AtomicLong swingObservationCount = new AtomicLong();
    private final AtomicLong swingProjectCount = new AtomicLong();
    private final AtomicLong standaloneNativeObservationCount = new AtomicLong();
    private final AtomicLong standaloneNativeProjectCount = new AtomicLong();
    private final AtomicLong nativeProjectCount = new AtomicLong();
    private long revisionGeneration = -1;
    private long revision;
    private HistorySnapshot lastSnapshot;
    private volatile boolean primaryDirty = true;
    private long primaryMetadataEpoch = -1;
    private WeakReference<VerifiedMemberResolver> primaryResolver = new WeakReference<>(null);
    private WeakReference<Object> primaryDocument = new WeakReference<>(null);
    private WeakReference<Object> primaryManager = new WeakReference<>(null);
    private WeakReference<Object> primaryTip = new WeakReference<>(null);
    private String primaryTipLabel;
    private OptionalInt primaryTipGroupCount = OptionalInt.empty();
    private List<WeakReference<Object>> primaryNativeEntries = List.of();

    public EditorHistorySnapshotProvider(
            final Supplier<Optional<VerifiedMemberResolver>> resolver, final LongSupplier generation) {
        this(resolver, generation, Optional::empty);
    }

    /**
     * Creates a snapshot provider backed by both the main-mode native editor-model resolver and an
     * optional sub-editor Swing history resolver.
     *
     * @param resolver supplier for the active editor-model verified member resolver
     * @param generation supplier for the current host connection generation
     * @param swingResolver supplier for the optional sub-editor Swing history verified member resolver
     */
    public EditorHistorySnapshotProvider(
            final Supplier<Optional<VerifiedMemberResolver>> resolver,
            final LongSupplier generation,
            final Supplier<Optional<VerifiedMemberResolver>> swingResolver) {
        this(
                resolver,
                generation,
                swingResolver,
                new BindingIdentityTracker("history-document-"),
                new BindingIdentityTracker("history-manager-"));
    }

    EditorHistorySnapshotProvider(
            final Supplier<Optional<VerifiedMemberResolver>> resolver,
            final LongSupplier generation,
            final BindingIdentityTracker documentIdentities,
            final BindingIdentityTracker managerIdentities) {
        this(resolver, generation, Optional::empty, documentIdentities, managerIdentities);
    }

    EditorHistorySnapshotProvider(
            final Supplier<Optional<VerifiedMemberResolver>> resolver,
            final LongSupplier generation,
            final Supplier<Optional<VerifiedMemberResolver>> swingResolver,
            final BindingIdentityTracker documentIdentities,
            final BindingIdentityTracker managerIdentities) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.generation = Objects.requireNonNull(generation, "generation");
        this.swingResolver = Objects.requireNonNull(swingResolver, "swingResolver");
        this.documentIdentities = Objects.requireNonNull(documentIdentities, "documentIdentities");
        this.managerIdentities = Objects.requireNonNull(managerIdentities, "managerIdentities");
        this.swingDecoders = new SwingUndoDecoderRegistry(this.nativeDecoders, this.resolver);
    }

    private static final Set<String> STANDALONE_NATIVE_OBSERVE_ALIASES = Set.of(
            "cubism.editor-history.manager.class",
            "cubism.editor-history.manager.entries",
            "cubism.editor-history.manager.position");

    private static final Set<String> STANDALONE_NATIVE_MANAGER_READ_ALIASES = Set.of(
            "cubism.editor-history.manager.class",
            "cubism.editor-history.manager.entries",
            "cubism.editor-history.manager.position",
            "cubism.editor-history.manager.can-undo",
            "cubism.editor-history.manager.can-redo",
            "cubism.editor-history.entry.class",
            "cubism.editor-history.entry.presentation-name",
            "cubism.editor-history.entry.significant");

    @Override
    public List<HistorySnapshot> subEditorSnapshots() {
        final Optional<VerifiedMemberResolver> activeSwingResolver = safeOptional(swingResolver);
        final Optional<VerifiedMemberResolver> activeModelResolver = safeOptional(resolver);
        if (activeSwingResolver.isEmpty() && activeModelResolver.isEmpty()) {
            return List.of();
        }
        try {
            return onEdt(() -> {
                final List<HistorySnapshot> combined = new ArrayList<>();
                if (activeSwingResolver.isPresent()) {
                    combined.addAll(swingSnapshots(activeSwingResolver.orElseThrow()));
                }
                if (activeModelResolver.isPresent()) {
                    combined.addAll(standaloneNativeSnapshots(activeModelResolver.orElseThrow()));
                }
                return List.copyOf(combined);
            });
        } catch (Exception unavailable) {
            return List.of();
        }
    }

    private static Optional<VerifiedMemberResolver> safeOptional(
            final Supplier<Optional<VerifiedMemberResolver>> supplier) {
        try {
            return Objects.requireNonNull(supplier.get(), "resolverSupplier.get()");
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }

    /** Attaches the session broker used for runtime-owned history observations. */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
    }

    /**
     * Marks the primary native history cache dirty so the next {@link #snapshot()} re-projects
     * instead of returning the cached snapshot via the O(1) fast path.
     */
    public void markPrimaryDirty() {
        primaryDirty = true;
    }

    /**
     * Projects one sub-editor Swing {@code UndoManager} into a read-only {@link HistorySnapshot}
     * with manager and scope binding identities isolated from the main modeling
     * {@code CUndoManager}.
     *
     * @param swingUndoManager host Swing {@code UndoManager} instance (held weakly)
     * @param swingResolver verified {@code editor-swing-history} slice resolver
     * @return read-only {@link HistorySnapshot}, or {@link HistorySnapshot#unavailable()} on
     *     missing authorization or invalid state
     */
    public HistorySnapshot swingSnapshot(final Object swingUndoManager, final VerifiedMemberResolver swingResolver) {
        Objects.requireNonNull(swingUndoManager, "swingUndoManager");
        Objects.requireNonNull(swingResolver, "swingResolver");
        final long currentGeneration = generation.getAsLong();
        if (currentGeneration <= 0) {
            return HistorySnapshot.unavailable();
        }
        try {
            return projectSwingManager(swingUndoManager, swingResolver, currentGeneration);
        } catch (RuntimeException failure) {
            return HistorySnapshot.unavailable();
        }
    }

    /**
     * Returns read-only {@link HistorySnapshot}s for all currently live sub-editor Swing
     * {@code UndoManager} instances observed by this provider.
     *
     * @param swingResolver verified {@code editor-swing-history} slice resolver
     * @return immutable list of available sub-editor snapshots
     */
    public List<HistorySnapshot> swingSnapshots(final VerifiedMemberResolver swingResolver) {
        Objects.requireNonNull(swingResolver, "swingResolver");
        final List<Object> liveManagers = swingManagers.liveManagers();
        if (liveManagers.isEmpty()) {
            return List.of();
        }
        final List<HistorySnapshot> snapshots = new ArrayList<>(liveManagers.size());
        for (final Object manager : liveManagers) {
            final HistorySnapshot projected = swingSnapshot(manager, swingResolver);
            if (projected.availability() == HistorySnapshot.Availability.AVAILABLE) {
                snapshots.add(projected);
            }
        }
        return List.copyOf(snapshots);
    }

    /**
     * Lightweight observation summary for a sub-editor Swing {@code UndoManager}, capturing binding
     * identity and cursor state without projecting a full {@link HistorySnapshot}.
     *
     * @param managerBindingId opaque weak-identity binding id for the Swing undo manager
     * @param entryCount number of entries currently held by the manager
     * @param position current undo cursor position ({@code 0..entryCount})
     * @param canUndo whether the manager reports undo availability
     * @param canRedo whether the manager reports redo availability
     */
    public record SwingObservationSummary(
            String managerBindingId, int entryCount, int position, boolean canUndo, boolean canRedo) {
        /**
         * Creates a validated Swing observation summary.
         *
         * @param managerBindingId opaque weak-identity binding id for the Swing undo manager
         * @param entryCount number of entries currently held by the manager
         * @param position current undo cursor position ({@code 0..entryCount})
         * @param canUndo whether the manager reports undo availability
         * @param canRedo whether the manager reports redo availability
         */
        public SwingObservationSummary {
            Objects.requireNonNull(managerBindingId, "managerBindingId");
        }
    }

    /**
     * Records a lightweight sub-editor Swing {@code UndoManager} push observation, updates manager
     * tracking and dirty state, and publishes history lifecycle events without projecting a full
     * {@link HistorySnapshot} or decoding entries.
     *
     * @param swingUndoManager host Swing {@code UndoManager} instance (tracked weakly)
     * @param swingResolver verified {@code editor-swing-history} slice resolver
     * @param kind lifecycle event kind describing the Swing undo operation
     * @return the lightweight observation summary when the manager is available
     */
    public Optional<SwingObservationSummary> observeSwing(
            final Object swingUndoManager,
            final VerifiedMemberResolver swingResolver,
            final HistoryLifecycleEvent.Kind kind) {
        return observeSwing(swingUndoManager, swingResolver, kind, null);
    }

    Optional<SwingObservationSummary> observeSwing(
            final Object swingUndoManager,
            final VerifiedMemberResolver swingResolver,
            final HistoryLifecycleEvent.Kind kind,
            final SwingUndoBridge.EventState eventState) {
        return observeSwing(swingUndoManager, swingResolver, kind, eventState, eventState == null);
    }

    Optional<SwingObservationSummary> observeSwing(
            final Object swingUndoManager,
            final VerifiedMemberResolver swingResolver,
            final HistoryLifecycleEvent.Kind kind,
            final SwingUndoBridge.EventState eventState,
            final boolean pruneDead) {
        Objects.requireNonNull(swingUndoManager, "swingUndoManager");
        Objects.requireNonNull(swingResolver, "swingResolver");
        Objects.requireNonNull(kind, "kind");
        swingObservationCount.incrementAndGet();
        swingManagers.markDirty(swingUndoManager);
        final long currentGeneration = generation.getAsLong();
        if (currentGeneration <= 0) {
            return Optional.empty();
        }
        try {
            final int entryCount;
            final int position;
            final boolean canUndo;
            final boolean canRedo;
            if (isVerifiedInterfaceManager(swingUndoManager, swingResolver)) {
                final Object rawEdits = swingResolver.invoke(
                        EditorSwingHistorySliceLoader.MANAGER_INTERFACE_EDITS_ALIAS, swingUndoManager);
                if (!(rawEdits instanceof List<?> list)) {
                    return Optional.empty();
                }
                canUndo = flag(swingResolver.invoke(
                        EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_UNDO_ALIAS, swingUndoManager));
                canRedo = flag(swingResolver.invoke(
                        EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_REDO_ALIAS, swingUndoManager));
                final boolean groupActive = readSwingGroupActive(swingUndoManager, swingResolver);
                entryCount = list.size();
                position = resolveSwingPosition(list, entryCount, canUndo, canRedo, groupActive);
            } else if (isVerifiedLegacyManager(swingUndoManager, swingResolver)) {
                final Object rawEdits =
                        swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS, swingUndoManager);
                if (!(rawEdits instanceof List<?> list)) {
                    return Optional.empty();
                }
                canUndo = flag(
                        swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS, swingUndoManager));
                canRedo = flag(
                        swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS, swingUndoManager));
                final boolean groupActive = readSwingGroupActive(swingUndoManager, swingResolver);
                entryCount = list.size();
                position = resolveSwingPosition(list, entryCount, canUndo, canRedo, groupActive);
            } else if (swingUndoManager instanceof javax.swing.undo.UndoManager standardManager
                    && swingResolver.authorizesFeature(
                            EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                            EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                            Set.of(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS))) {
                final boolean inProgress =
                        standardManager.isInProgress() && (eventState == null || eventState.inProgress());
                if (!inProgress) {
                    swingManagers.clearShadow(standardManager);
                    return Optional.empty();
                }
                canUndo = eventState != null ? eventState.canUndo() : standardManager.canUndo();
                canRedo = eventState != null ? eventState.canRedo() : standardManager.canRedo();
                final int limit = eventState != null ? eventState.limit() : standardManager.getLimit();
                final HistorySwingManagerTracker.ShadowSummary shadow =
                        swingManagers.shadowSummary(standardManager, canUndo, canRedo, limit, pruneDead);
                entryCount = shadow.entryCount();
                position = shadow.position();
            } else {
                return Optional.empty();
            }
            final String managerId = swingManagerIdentities.idFor(swingUndoManager);
            lifecycleEvents.on(kind, entryCount, position);
            lifecycleEvents.after(kind, true, entryCount, position);
            return Optional.of(new SwingObservationSummary(managerId, entryCount, position, canUndo, canRedo));
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    /**
     * Records a sub-editor Swing {@code UndoManager} observation, updates its read-only snapshot,
     * and publishes history lifecycle events.
     *
     * @param swingUndoManager host Swing {@code UndoManager} instance (tracked weakly)
     * @param swingResolver verified {@code editor-swing-history} slice resolver
     * @param kind lifecycle event kind describing the Swing undo operation
     * @return the projected snapshot when available
     */
    public Optional<HistorySnapshot> recordSwingObservation(
            final Object swingUndoManager,
            final VerifiedMemberResolver swingResolver,
            final HistoryLifecycleEvent.Kind kind) {
        Objects.requireNonNull(swingUndoManager, "swingUndoManager");
        Objects.requireNonNull(swingResolver, "swingResolver");
        Objects.requireNonNull(kind, "kind");
        swingObservationCount.incrementAndGet();
        swingManagers.markDirty(swingUndoManager);
        final HistorySnapshot projected = swingSnapshot(swingUndoManager, swingResolver);
        if (projected.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return Optional.empty();
        }
        final int count = projected.entries().size();
        final int pos = projected.position();
        lifecycleEvents.on(kind, count, pos);
        lifecycleEvents.after(kind, true, count, pos);
        return Optional.of(projected);
    }

    /**
     * Records a lightweight standalone native {@code CUndoManager} push observation, updates
     * manager tracking and dirty state, and publishes history lifecycle events in {@code O(1)}
     * without projecting a full {@link HistorySnapshot} or decoding entries.
     *
     * @param nativeUndoManager standalone {@code CUndoManager} instance (tracked weakly)
     * @param modelResolver verified {@code editor-model} slice resolver
     * @param kind lifecycle event kind describing the operation
     */
    public void observeStandaloneNative(
            final Object nativeUndoManager,
            final VerifiedMemberResolver modelResolver,
            final HistoryLifecycleEvent.Kind kind) {
        Objects.requireNonNull(nativeUndoManager, "nativeUndoManager");
        Objects.requireNonNull(modelResolver, "modelResolver");
        Objects.requireNonNull(kind, "kind");
        if (generation.getAsLong() <= 0
                || !modelResolver.authorizesFeature(
                        EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorHistoryReadSelectorContract.CAPABILITY_ID,
                        STANDALONE_NATIVE_OBSERVE_ALIASES)) {
            standaloneNativeObservationCount.incrementAndGet();
            standaloneNativeManagers.markDirty(nativeUndoManager);
            return;
        }
        try {
            if (!modelResolver.isInstance("cubism.editor-history.manager.class", nativeUndoManager)) {
                return;
            }
            final Object rawEntries = modelResolver.invoke("cubism.editor-history.manager.entries", nativeUndoManager);
            if (!(rawEntries instanceof List<?> values)) {
                return;
            }
            final int entryCount = values.size();
            final int position =
                    number(modelResolver.invoke("cubism.editor-history.manager.position", nativeUndoManager));
            if (position < 0 || position > entryCount) {
                return;
            }
            final Object tip = position > 0 ? values.get(position - 1) : null;
            if (!standaloneNativeManagers.recordObservationIfChanged(nativeUndoManager, entryCount, position, tip)) {
                return;
            }
            standaloneNativeObservationCount.incrementAndGet();
            lifecycleEvents.on(kind, entryCount, position);
            lifecycleEvents.after(kind, true, entryCount, position);
        } catch (RuntimeException failure) {
            // Standalone observation must fail closed without escaping onto the host event thread.
        }
    }

    /**
     * Records a standalone native {@code CUndoManager} observation (e.g. MotionSync, Physics group
     * list, AutoDeformer creator, manual Mesh editor, Texture editor), updates its read-only
     * snapshot, and publishes history lifecycle events.
     *
     * @param nativeUndoManager standalone {@code CUndoManager} instance (tracked weakly)
     * @param modelResolver verified {@code editor-model} slice resolver
     * @param kind lifecycle event kind describing the operation
     * @return the projected snapshot when available
     */
    public Optional<HistorySnapshot> recordStandaloneNativeObservation(
            final Object nativeUndoManager,
            final VerifiedMemberResolver modelResolver,
            final HistoryLifecycleEvent.Kind kind) {
        Objects.requireNonNull(nativeUndoManager, "nativeUndoManager");
        Objects.requireNonNull(modelResolver, "modelResolver");
        Objects.requireNonNull(kind, "kind");
        standaloneNativeObservationCount.incrementAndGet();
        standaloneNativeManagers.markDirty(nativeUndoManager);
        final HistorySnapshot projected = standaloneNativeSnapshot(nativeUndoManager, modelResolver);
        if (projected.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return Optional.empty();
        }
        final int count = projected.entries().size();
        final int pos = projected.position();
        lifecycleEvents.on(kind, count, pos);
        lifecycleEvents.after(kind, true, count, pos);
        return Optional.of(projected);
    }

    /**
     * Projects one standalone native {@code CUndoManager} into a read-only {@link HistorySnapshot}
     * with scope and manager binding identities isolated from the primary document history.
     *
     * @param nativeUndoManager standalone {@code CUndoManager} instance
     * @param modelResolver verified {@code editor-model} slice resolver
     * @return read-only {@link HistorySnapshot}, or {@link HistorySnapshot#unavailable()} when
     *     unauthorized or invalid
     */
    public HistorySnapshot standaloneNativeSnapshot(
            final Object nativeUndoManager, final VerifiedMemberResolver modelResolver) {
        Objects.requireNonNull(nativeUndoManager, "nativeUndoManager");
        Objects.requireNonNull(modelResolver, "modelResolver");
        final long currentGeneration = generation.getAsLong();
        if (currentGeneration <= 0) {
            return HistorySnapshot.unavailable();
        }
        if (!modelResolver.authorizesFeature(
                EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                EditorHistoryReadSelectorContract.CAPABILITY_ID,
                STANDALONE_NATIVE_MANAGER_READ_ALIASES)) {
            return HistorySnapshot.unavailable();
        }
        try {
            return projectStandaloneNativeManager(nativeUndoManager, modelResolver, currentGeneration);
        } catch (RuntimeException failure) {
            return HistorySnapshot.unavailable();
        }
    }

    /**
     * Returns read-only {@link HistorySnapshot}s for all currently live standalone native
     * {@code CUndoManager} instances, skipping any manager identical to the active primary
     * document's {@code CUndoManager}.
     *
     * @param modelResolver verified {@code editor-model} slice resolver
     * @return immutable list of available standalone native sub-editor snapshots
     */
    public List<HistorySnapshot> standaloneNativeSnapshots(final VerifiedMemberResolver modelResolver) {
        Objects.requireNonNull(modelResolver, "modelResolver");
        final List<Object> liveManagers = standaloneNativeManagers.liveManagers();
        if (liveManagers.isEmpty()) {
            return List.of();
        }
        Object primaryManager = null;
        try {
            primaryManager = currentBinding(modelResolver).manager();
        } catch (RuntimeException unavailable) {
            // No active primary document; all live standalone managers remain eligible.
        }
        final List<HistorySnapshot> snapshots = new ArrayList<>(liveManagers.size());
        for (final Object manager : liveManagers) {
            if (manager == primaryManager) {
                continue;
            }
            final HistorySnapshot projected = standaloneNativeSnapshot(manager, modelResolver);
            if (projected.availability() == HistorySnapshot.Availability.AVAILABLE) {
                snapshots.add(projected);
            }
        }
        return List.copyOf(snapshots);
    }

    private HistorySnapshot projectStandaloneNativeManager(
            final Object manager, final VerifiedMemberResolver modelResolver, final long currentGeneration) {
        if (!modelResolver.isInstance("cubism.editor-history.manager.class", manager)) {
            return HistorySnapshot.unavailable();
        }
        final Object rawEntries = modelResolver.invoke("cubism.editor-history.manager.entries", manager);
        if (!(rawEntries instanceof List<?> values)) {
            return HistorySnapshot.unavailable();
        }
        final int position = number(modelResolver.invoke("cubism.editor-history.manager.position", manager));
        if (position < 0 || position > values.size()) {
            return HistorySnapshot.unavailable();
        }
        final boolean canUndo = flag(modelResolver.invoke("cubism.editor-history.manager.can-undo", manager));
        final boolean canRedo = flag(modelResolver.invoke("cubism.editor-history.manager.can-redo", manager));
        final Object tip = position > 0 ? values.get(position - 1) : null;
        final HistorySnapshot cached = standaloneNativeManagers.cleanSnapshotIfUnchanged(
                manager, currentGeneration, modelResolver, values.size(), position, canUndo, canRedo, tip);
        if (cached != null) {
            return cached;
        }
        standaloneNativeProjectCount.incrementAndGet();
        final HistoryDecodedDetailMemo managerMemo = standaloneNativeManagers.decodedDetailMemo(manager);
        final ArrayList<HistoryEntry> entries = new ArrayList<>(values.size());
        synchronized (managerMemo) {
            managerMemo.enterHistory(currentGeneration, modelResolver, manager, manager);
            for (int index = 0; index < values.size(); index++) {
                final Object entry = values.get(index);
                if (!modelResolver.isInstance("cubism.editor-history.entry.class", entry)) {
                    return HistorySnapshot.unavailable();
                }
                final Object label = modelResolver.invoke("cubism.editor-history.entry.presentation-name", entry);
                final Object significant = modelResolver.invoke("cubism.editor-history.entry.significant", entry);
                if (!(label instanceof String text) || !(significant instanceof Boolean flag)) {
                    return HistorySnapshot.unavailable();
                }
                final EditorHistoryMetadataRegistry.EntryMetadata metadata =
                        EditorHistoryMetadataRegistry.metadata(entry);
                final HistoryEntryDetail detail =
                        entryDetail(modelResolver, entry, text, flag, metadata, index < position - 1, managerMemo);
                entries.add(new HistoryEntry(
                        index,
                        text,
                        flag,
                        metadata.action(),
                        Optional.of(metadata.entryId()),
                        metadata.transactionId(),
                        detail));
            }
            managerMemo.finishProjection();
        }
        final String scopeId = standaloneNativeScopeIdentities.idFor(manager);
        final String managerId = standaloneNativeManagerIdentities.idFor(manager);
        return standaloneNativeManagers.snapshotFor(
                manager,
                currentGeneration,
                modelResolver,
                tip,
                position,
                entries,
                canUndo,
                canRedo,
                scopeId,
                managerId);
    }

    /**
     * Records an {@code addEdit} event on a standard {@link UndoManager}'s weak shadow stack.
     *
     * @param swingUndoManager host Swing {@code UndoManager} instance
     * @param edit edit passed to {@code addEdit}
     */
    void recordShadowSwingAddEdit(final Object swingUndoManager, final Object edit) {
        recordShadowSwingAddEdit(swingUndoManager, edit, null);
    }

    void recordShadowSwingAddEdit(
            final Object swingUndoManager, final Object edit, final SwingUndoBridge.EventState eventState) {
        if (swingUndoManager == null || edit == null) {
            return;
        }
        if (swingUndoManager instanceof UndoManager standardManager) {
            final boolean inProgress =
                    standardManager.isInProgress() && (eventState == null || eventState.inProgress());
            if (!inProgress) {
                swingManagers.clearShadow(standardManager);
                return;
            }
            final int limit = eventState != null ? eventState.limit() : standardManager.getLimit();
            swingManagers.shadowAddEdit(standardManager, edit, limit, eventState);
            return;
        }
        swingManagers.shadowAddEdit(swingUndoManager, edit, SwingUndoShadowStack.MAX_UNBOUNDED_EDITS, eventState);
    }

    /** Records an {@code undo} event on a standard {@link UndoManager}'s weak shadow stack. */
    void recordShadowSwingUndo(final Object swingUndoManager) {
        recordShadowSwingUndo(swingUndoManager, null, true);
    }

    void recordShadowSwingUndo(final Object swingUndoManager, final SwingUndoBridge.EventState eventState) {
        recordShadowSwingUndo(swingUndoManager, eventState, eventState == null);
    }

    void recordShadowSwingUndo(
            final Object swingUndoManager, final SwingUndoBridge.EventState eventState, final boolean pruneDead) {
        if (swingUndoManager == null) {
            return;
        }
        if (swingUndoManager instanceof UndoManager standardManager) {
            final boolean inProgress =
                    standardManager.isInProgress() && (eventState == null || eventState.inProgress());
            if (!inProgress) {
                swingManagers.clearShadow(standardManager);
                return;
            }
            final int limit = eventState != null ? eventState.limit() : standardManager.getLimit();
            swingManagers.shadowUndo(standardManager, limit, pruneDead);
            return;
        }
        swingManagers.shadowUndo(swingUndoManager, SwingUndoShadowStack.MAX_UNBOUNDED_EDITS, pruneDead);
    }

    /** Records a {@code redo} event on a standard {@link UndoManager}'s weak shadow stack. */
    void recordShadowSwingRedo(final Object swingUndoManager) {
        recordShadowSwingRedo(swingUndoManager, null, true);
    }

    void recordShadowSwingRedo(final Object swingUndoManager, final SwingUndoBridge.EventState eventState) {
        recordShadowSwingRedo(swingUndoManager, eventState, eventState == null);
    }

    void recordShadowSwingRedo(
            final Object swingUndoManager, final SwingUndoBridge.EventState eventState, final boolean pruneDead) {
        if (swingUndoManager == null) {
            return;
        }
        if (swingUndoManager instanceof UndoManager standardManager) {
            final boolean inProgress =
                    standardManager.isInProgress() && (eventState == null || eventState.inProgress());
            if (!inProgress) {
                swingManagers.clearShadow(standardManager);
                return;
            }
            final int limit = eventState != null ? eventState.limit() : standardManager.getLimit();
            swingManagers.shadowRedo(standardManager, limit, pruneDead);
            return;
        }
        swingManagers.shadowRedo(swingUndoManager, SwingUndoShadowStack.MAX_UNBOUNDED_EDITS, pruneDead);
    }

    /**
     * Records an {@code undoOrRedo} event on a standard {@link UndoManager}'s weak shadow stack
     * using only public {@code UndoManager} state to synchronize the cursor.
     *
     * @param swingUndoManager host Swing {@code UndoManager} instance
     * @return cursor delta ({@code < 0} for undo, {@code > 0} for redo, {@code 0} if unchanged)
     */
    int recordShadowSwingUndoOrRedo(final Object swingUndoManager) {
        return recordShadowSwingUndoOrRedo(swingUndoManager, null, true);
    }

    int recordShadowSwingUndoOrRedo(final Object swingUndoManager, final SwingUndoBridge.EventState eventState) {
        return recordShadowSwingUndoOrRedo(swingUndoManager, eventState, eventState == null);
    }

    int recordShadowSwingUndoOrRedo(
            final Object swingUndoManager, final SwingUndoBridge.EventState eventState, final boolean pruneDead) {
        if (swingUndoManager instanceof UndoManager standardManager) {
            final boolean inProgress =
                    standardManager.isInProgress() && (eventState == null || eventState.inProgress());
            if (!inProgress) {
                swingManagers.clearShadow(standardManager);
                return 0;
            }
            return swingManagers.shadowUndoOrRedo(standardManager, eventState, pruneDead);
        }
        return 0;
    }

    /** Records a {@code discardAllEdits} event on a standard {@link UndoManager}'s weak shadow stack. */
    void recordShadowSwingDiscardAll(final Object swingUndoManager) {
        if (swingUndoManager != null) {
            swingManagers.shadowDiscardAll(swingUndoManager);
        }
    }

    /** Clears shadow state for an ended or excluded standard {@link UndoManager}. */
    void clearShadowSwing(final Object swingUndoManager) {
        if (swingUndoManager != null) {
            swingManagers.clearShadow(swingUndoManager);
        }
    }

    int trackedSwingManagerCount() {
        return swingManagers.size();
    }

    int trackedStandaloneNativeManagerCount() {
        return standaloneNativeManagers.size();
    }

    private HistorySnapshot projectSwingManager(
            final Object swingUndoManager, final VerifiedMemberResolver swingResolver, final long currentGeneration) {
        final List<?> values;
        final boolean canUndo;
        final boolean canRedo;
        final boolean groupActive;
        final int resolvedPosition;
        final Object tip;
        if (isVerifiedInterfaceManager(swingUndoManager, swingResolver)) {
            final Object rawEdits =
                    swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_EDITS_ALIAS, swingUndoManager);
            if (!(rawEdits instanceof List<?> list)) {
                return HistorySnapshot.unavailable();
            }
            values = list;
            canUndo = flag(swingResolver.invoke(
                    EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_UNDO_ALIAS, swingUndoManager));
            canRedo = flag(swingResolver.invoke(
                    EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CAN_REDO_ALIAS, swingUndoManager));
            groupActive = readSwingGroupActive(swingUndoManager, swingResolver);
            resolvedPosition = resolveSwingPosition(values, values.size(), canUndo, canRedo, groupActive);
            tip = resolvedPosition > 0 && resolvedPosition <= values.size() ? values.get(resolvedPosition - 1) : null;
            if (!groupActive) {
                final HistorySnapshot cached = swingManagers.cleanSnapshotIfUnchanged(
                        swingUndoManager,
                        currentGeneration,
                        swingResolver,
                        values.size(),
                        resolvedPosition,
                        canUndo,
                        canRedo,
                        tip);
                if (cached != null) {
                    return cached;
                }
            }
        } else if (isVerifiedLegacyManager(swingUndoManager, swingResolver)) {
            final Object rawEdits =
                    swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS, swingUndoManager);
            if (!(rawEdits instanceof List<?> list)) {
                return HistorySnapshot.unavailable();
            }
            values = list;
            canUndo =
                    flag(swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS, swingUndoManager));
            canRedo =
                    flag(swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS, swingUndoManager));
            groupActive = readSwingGroupActive(swingUndoManager, swingResolver);
            resolvedPosition = resolveSwingPosition(values, values.size(), canUndo, canRedo, groupActive);
            tip = resolvedPosition > 0 && resolvedPosition <= values.size() ? values.get(resolvedPosition - 1) : null;
            if (!groupActive) {
                final HistorySnapshot cached = swingManagers.cleanSnapshotIfUnchanged(
                        swingUndoManager,
                        currentGeneration,
                        swingResolver,
                        values.size(),
                        resolvedPosition,
                        canUndo,
                        canRedo,
                        tip);
                if (cached != null) {
                    return cached;
                }
            }
        } else if (swingUndoManager instanceof javax.swing.undo.UndoManager standardManager
                && swingResolver.authorizesFeature(
                        EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                        Set.of(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS))) {
            // Standard javax.swing.undo.UndoManager (e.g. com/live2d/ui/swingImpl/E): project from
            // event-driven weak-reference shadow stack + public canUndo()/canRedo() with zero
            // reflection on JDK CompoundEdit.edits. Ended managers (isInProgress() == false) fail
            // closed because JDK UndoManager delegates undo/redo atomically to CompoundEdit.
            if (!standardManager.isInProgress()) {
                swingManagers.clearShadow(standardManager);
                return HistorySnapshot.unavailable();
            }
            canUndo = standardManager.canUndo();
            canRedo = standardManager.canRedo();
            final int limit = standardManager.getLimit();
            groupActive = false;
            final HistorySwingManagerTracker.ShadowSummary summary =
                    swingManagers.shadowSummary(standardManager, canUndo, canRedo, limit, true);
            final HistorySnapshot cached = swingManagers.cleanSnapshotIfUnchanged(
                    swingUndoManager,
                    currentGeneration,
                    swingResolver,
                    summary.entryCount(),
                    summary.position(),
                    canUndo,
                    canRedo,
                    summary.tip());
            if (cached != null) {
                return cached;
            }
            final HistorySwingManagerTracker.ShadowSnapshot shadow =
                    swingManagers.shadowSnapshot(standardManager, canUndo, canRedo, limit, true);
            values = shadow.edits();
            resolvedPosition = shadow.position();
            tip = resolvedPosition > 0 && resolvedPosition <= values.size() ? values.get(resolvedPosition - 1) : null;
        } else {
            return HistorySnapshot.unavailable();
        }
        swingProjectCount.incrementAndGet();
        final ArrayList<HistoryEntry> entries = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            final Object edit = values.get(index);
            if (edit == null) {
                continue;
            }
            final int entryIndex = entries.size();
            final boolean settled = !groupActive && entryIndex < resolvedPosition - 1;
            final EditorHistoryMetadataRegistry.EntryMetadata metadata = EditorHistoryMetadataRegistry.metadata(edit);
            final SwingUndoDecoderRegistry.SwingDecodeResult decoded =
                    resolveSwingDecode(swingResolver, edit, metadata, settled);
            final boolean observedFromSwing = metadata.observedSwing()
                    .flatMap(previous -> metadata.observedDetail().filter(previous.detail()::equals))
                    .isPresent();
            final HistoryEntryDetail detail = observedFromSwing
                    ? decoded.detail()
                    : metadata.observedDetail().orElse(decoded.detail());
            entries.add(new HistoryEntry(
                    entryIndex,
                    decoded.label(),
                    decoded.significant(),
                    metadata.action(),
                    Optional.of(metadata.entryId()),
                    metadata.transactionId(),
                    detail));
        }
        final int finalPosition = Math.min(resolvedPosition, entries.size());
        final String scopeId = swingScopeIdentities.idFor(swingUndoManager);
        final String managerId = swingManagerIdentities.idFor(swingUndoManager);
        return swingManagers.snapshotFor(
                swingUndoManager,
                currentGeneration,
                swingResolver,
                tip,
                finalPosition,
                entries,
                canUndo,
                canRedo,
                scopeId,
                managerId);
    }

    private static boolean isVerifiedInterfaceManager(
            final Object manager, final VerifiedMemberResolver swingResolver) {
        if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS)
                || !swingResolver.authorizesFeature(
                        EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                        EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                        EditorSwingHistorySliceLoader.MANAGER_INTERFACE_READ_ALIASES)) {
            return false;
        }
        try {
            return swingResolver.isInstance(EditorSwingHistorySliceLoader.MANAGER_INTERFACE_CLASS_ALIAS, manager);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean isVerifiedLegacyManager(final Object manager, final VerifiedMemberResolver swingResolver) {
        if (!swingResolver.authorizesFeature(
                EditorSwingHistorySliceLoader.ADAPTER_SLICE_ID,
                EditorSwingHistorySliceLoader.CAPABILITY_SWING_INGRESS,
                Set.of(
                        EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_CAN_UNDO_ALIAS,
                        EditorSwingHistorySliceLoader.MANAGER_CAN_REDO_ALIAS))) {
            return false;
        }
        try {
            return swingResolver.isInstance(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, manager);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private SwingUndoDecoderRegistry.SwingDecodeResult resolveSwingDecode(
            final VerifiedMemberResolver swingResolver,
            final Object edit,
            final EditorHistoryMetadataRegistry.EntryMetadata metadata,
            final boolean settled) {
        final Optional<SwingUndoDecoderRegistry.SwingDecodeResult> cached = metadata.observedSwing();
        if (cached.isPresent() && swingObservedUsable(swingResolver, edit, cached.orElseThrow(), settled)) {
            return cached.orElseThrow();
        }
        swingDecodeCount.incrementAndGet();
        final SwingUndoDecoderRegistry.SwingDecodeResult decoded = swingDecoders.decode(swingResolver, edit);
        if (decoded.detail()
                .degradationCode()
                .filter("history.swing.decoder-failed"::equals)
                .isEmpty()) {
            EditorHistoryMetadataRegistry.cacheSwingDecode(edit, decoded);
        }
        return decoded;
    }

    private static boolean swingObservedUsable(
            final VerifiedMemberResolver swingResolver,
            final Object edit,
            final SwingUndoDecoderRegistry.SwingDecodeResult cached,
            final boolean settled) {
        if (cached.detail()
                .degradationCode()
                .filter("history.swing.decoder-failed"::equals)
                .isPresent()) {
            return false;
        }
        final Optional<HistoryGroup> group = cached.detail().group();
        if (group.isPresent()) {
            if (settled) {
                return true;
            }
            try {
                if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                        && swingResolver.isExactInstance(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, edit)
                        && swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS)) {
                    final Object rawList =
                            swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS, edit);
                    if (rawList instanceof List<?> childEdits) {
                        return childEdits.size() <= group.orElseThrow().observedChildCount();
                    }
                    return true;
                }
                if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS)) {
                    return true;
                }
                final Object rawList =
                        swingResolver.readField(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS, edit);
                if (!(rawList instanceof List<?> childEdits)) {
                    return true;
                }
                return childEdits.size() <= group.orElseThrow().observedChildCount();
            } catch (RuntimeException unavailable) {
                return true;
            }
        }
        try {
            if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    && swingResolver.isExactInstance(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, edit)) {
                if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS)) {
                    return true;
                }
                final Object rawList = swingResolver.invoke(EditorSwingHistorySliceLoader.MANAGER_EDITS_ALIAS, edit);
                if (rawList instanceof List<?> childEdits) {
                    return childEdits.isEmpty();
                }
                return true;
            }
            if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS)
                    && swingResolver.isExactInstance(EditorSwingHistorySliceLoader.COMPOUND_EDIT_CLASS_ALIAS, edit)) {
                if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS)) {
                    return true;
                }
                final Object rawList =
                        swingResolver.readField(EditorSwingHistorySliceLoader.COMPOUND_EDIT_EDITS_FIELD_ALIAS, edit);
                if (rawList instanceof List<?> childEdits) {
                    return childEdits.isEmpty();
                }
                return true;
            }
            return true;
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    private static boolean readSwingGroupActive(
            final Object swingUndoManager, final VerifiedMemberResolver swingResolver) {
        if (!swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS)) {
            return false;
        }
        try {
            if (swingResolver.hasAlias(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS)
                    && !swingResolver.isInstance(EditorSwingHistorySliceLoader.MANAGER_CLASS_ALIAS, swingUndoManager)) {
                return false;
            }
            return flag(swingResolver.readField(
                    EditorSwingHistorySliceLoader.MANAGER_GROUP_ACTIVE_ALIAS, swingUndoManager));
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static int resolveSwingPosition(
            final List<?> rawEdits,
            final int entryCount,
            final boolean canUndo,
            final boolean canRedo,
            final boolean groupActive) {
        if (entryCount == 0 || (!canUndo && !groupActive)) {
            return 0;
        }
        if (!canRedo && !groupActive) {
            return entryCount;
        }
        int position = 0;
        for (final Object edit : rawEdits) {
            if (edit == null) {
                continue;
            }
            if (edit instanceof javax.swing.undo.UndoableEdit swingEdit && swingEdit.canUndo()) {
                position++;
            } else {
                break;
            }
        }
        return Math.min(position, entryCount);
    }

    private static final Set<String> LEGACY_HISTORY_READ_ALIASES =
            EditorHistoryReadSelectorContract.REQUIRED_ALIASES.stream()
                    .filter(alias -> !EditorHistoryReadSelectorContract.DOCUMENT_CLASS_ALIAS.equals(alias))
                    .collect(java.util.stream.Collectors.toUnmodifiableSet());

    private static boolean authorizesRead(final VerifiedMemberResolver activeResolver) {
        if (activeResolver.hasAlias(EditorHistoryReadSelectorContract.DOCUMENT_CLASS_ALIAS)) {
            return activeResolver.authorizesFeature(
                    EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                    EditorHistoryReadSelectorContract.CAPABILITY_ID,
                    EditorHistoryReadSelectorContract.REQUIRED_ALIASES);
        }
        return activeResolver.authorizesFeature(
                EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                EditorHistoryReadSelectorContract.CAPABILITY_ID,
                LEGACY_HISTORY_READ_ALIASES);
    }

    @Override
    public HistorySnapshot snapshot() {
        final long expectedGeneration = generation.getAsLong();
        if (expectedGeneration <= 0) return HistorySnapshot.unavailable();
        final Optional<VerifiedMemberResolver> available = resolver.get();
        if (available.isEmpty() || !authorizesRead(available.orElseThrow())) return HistorySnapshot.unavailable();
        try {
            return onEdt(() -> project(available.orElseThrow(), expectedGeneration));
        } catch (Exception exception) {
            return HistorySnapshot.unavailable();
        }
    }

    @Override
    public boolean isCurrentBinding(final HistorySnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.availability() != HistorySnapshot.Availability.AVAILABLE
                || snapshot.documentBindingId().isEmpty()
                || snapshot.managerBindingId().isEmpty()) {
            return false;
        }
        final long expectedGeneration = generation.getAsLong();
        if (expectedGeneration != snapshot.generation()) return false;
        final Optional<VerifiedMemberResolver> available = resolver.get();
        if (available.isEmpty()) return false;
        try {
            return onEdt(() -> {
                final Binding binding = currentBinding(available.orElseThrow());
                return generation.getAsLong() == expectedGeneration
                        && documentBindingId(binding.document()).equals(snapshot.documentBindingId())
                        && managerBindingId(binding.manager()).equals(snapshot.managerBindingId());
            });
        } catch (Exception failure) {
            return false;
        }
    }

    @Override
    public boolean mergeEntriesSince(final HistorySnapshot since, final String label) {
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(label, "label");
        final String groupLabel = label.strip();
        if (since.availability() != HistorySnapshot.Availability.AVAILABLE
                || since.generation() <= 0
                || since.documentBindingId().isEmpty()
                || since.managerBindingId().isEmpty()
                || groupLabel.isEmpty()) {
            return false;
        }
        final long expectedGeneration = generation.getAsLong();
        if (expectedGeneration <= 0 || expectedGeneration != since.generation()) {
            return false;
        }
        final Optional<VerifiedMemberResolver> available = resolver.get();
        if (available.isEmpty() || !authorizesRead(available.orElseThrow())) {
            return false;
        }
        try {
            return onEdt(() -> mergeEntriesOnEdt(available.orElseThrow(), since, groupLabel, expectedGeneration));
        } catch (Exception unavailable) {
            return false;
        }
    }

    private boolean mergeEntriesOnEdt(
            final VerifiedMemberResolver activeResolver,
            final HistorySnapshot since,
            final String label,
            final long expectedGeneration) {
        if (generation.getAsLong() != expectedGeneration) {
            return false;
        }
        final Binding binding;
        try {
            binding = currentBinding(activeResolver);
        } catch (IllegalStateException unavailable) {
            return false;
        }
        if (!documentBindingId(binding.document()).equals(since.documentBindingId())
                || !managerBindingId(binding.manager()).equals(since.managerBindingId())) {
            return false;
        }
        final Object manager = binding.manager();
        final Object rawEntries = activeResolver.invoke("cubism.editor-history.manager.entries", manager);
        if (!(rawEntries instanceof List<?> entries)) {
            return false;
        }
        final int position = number(activeResolver.invoke("cubism.editor-history.manager.position", manager));
        final int start = resolveMergeStart(activeResolver, since, entries, position);
        if (position < 0 || position > entries.size() || start < 0 || start > position) {
            return false;
        }
        if (position - start < MIN_MERGEABLE_ENTRIES) {
            return true;
        }
        final Object group;
        try {
            group = activeResolver.construct("cubism.editor-model.group-undo.create", label);
        } catch (RuntimeException unavailable) {
            return false;
        }
        for (int index = start; index < position; index++) {
            try {
                final Object accepted =
                        activeResolver.invoke("cubism.editor-model.undo.add", group, entries.get(index), Boolean.TRUE);
                if (!Boolean.TRUE.equals(accepted)) {
                    return false;
                }
            } catch (RuntimeException unavailable) {
                return false;
            }
        }
        return replaceEntriesWithGroup(activeResolver, manager, entries, group, start, position);
    }

    private static <T> boolean replaceEntriesWithGroup(
            final VerifiedMemberResolver activeResolver,
            final Object manager,
            final List<T> entries,
            final Object group,
            final int start,
            final int position) {
        final List<T> mergedEntries = new ArrayList<>(entries.subList(start, position));
        try {
            for (int index = position - 1; index >= start; index--) {
                entries.remove(index);
            }
            setManagerPosition(activeResolver, manager, start);
            final Object accepted = activeResolver.invoke("cubism.editor-history.manager.add-edit", manager, group);
            final int afterPosition = number(activeResolver.invoke("cubism.editor-history.manager.position", manager));
            if (!Boolean.TRUE.equals(accepted) || afterPosition != start + 1) {
                restoreMergedEntries(activeResolver, manager, entries, mergedEntries, start, position);
                return false;
            }
            return true;
        } catch (RuntimeException failure) {
            restoreMergedEntries(activeResolver, manager, entries, mergedEntries, start, position);
            return false;
        }
    }

    private static final int INSIGNIFICANT_PRUNE_MIN_POSITION = 2;
    private static final int MIN_MERGEABLE_ENTRIES = 2;

    /**
     * Resolves the first entry index added after {@code since}, compensating for native
     * {@code CUndoManager.addEdit} pruning trailing insignificant entries before a significant edit.
     */
    private static int resolveMergeStart(
            final VerifiedMemberResolver activeResolver,
            final HistorySnapshot since,
            final List<?> entries,
            final int position) {
        final int recordedStart = since.position();
        if (recordedStart < INSIGNIFICANT_PRUNE_MIN_POSITION) {
            return recordedStart;
        }
        final int lastSignificantEnd = lastSignificantEnd(since);
        if (lastSignificantEnd >= recordedStart || lastSignificantEnd > position) {
            return recordedStart;
        }
        return containsSignificantEntry(activeResolver, entries, lastSignificantEnd, position)
                ? lastSignificantEnd
                : recordedStart;
    }

    private static int lastSignificantEnd(final HistorySnapshot snapshot) {
        final List<HistoryEntry> entries = snapshot.entries();
        final int bound = Math.min(snapshot.position(), entries.size());
        for (int index = bound - 1; index >= 0; index--) {
            if (entries.get(index).significant()) {
                return index + 1;
            }
        }
        return 0;
    }

    private static boolean containsSignificantEntry(
            final VerifiedMemberResolver activeResolver,
            final List<?> entries,
            final int startInclusive,
            final int endExclusive) {
        for (int index = startInclusive; index < endExclusive; index++) {
            if (flag(activeResolver.invoke("cubism.editor-history.entry.significant", entries.get(index)))) {
                return true;
            }
        }
        return false;
    }

    private static void setManagerPosition(
            final VerifiedMemberResolver activeResolver, final Object manager, final int position) {
        activeResolver.invoke("cubism.editor-history.manager.set-position", manager, Integer.valueOf(position));
    }

    private static <T> void restoreMergedEntries(
            final VerifiedMemberResolver activeResolver,
            final Object manager,
            final List<T> entries,
            final List<T> mergedEntries,
            final int start,
            final int originalPosition) {
        try {
            for (int index = entries.size() - 1; index >= start; index--) {
                entries.remove(index);
            }
            for (int index = 0; index < mergedEntries.size(); index++) {
                entries.add(start + index, mergedEntries.get(index));
            }
            setManagerPosition(activeResolver, manager, originalPosition);
        } catch (RuntimeException ignored) {
            // Best-effort rollback of a failed grouping attempt; the host manager stays usable.
        }
    }

    @Override
    public HistoryMoveResult moveTo(final long expectedGeneration, final long expectedRevision, final int position) {
        return observedMove(
                HistoryLifecycleEvent.Kind.MOVE_TO,
                Optional.of(position),
                () -> moveToAuthorized(expectedGeneration, expectedRevision, "", "", position));
    }

    @Override
    public HistoryMoveResult moveTo(final HistorySnapshot expected, final int position) {
        Objects.requireNonNull(expected, "expected");
        if (expected.availability() != HistorySnapshot.Availability.AVAILABLE
                || expected.documentBindingId().isEmpty()
                || expected.managerBindingId().isEmpty()) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.REJECTED_STALE, snapshot(), Optional.of("history.move.binding-required"));
        }
        return observedMove(
                HistoryLifecycleEvent.Kind.MOVE_TO,
                Optional.of(position),
                () -> moveToAuthorized(
                        expected.generation(),
                        expected.revision(),
                        expected.documentBindingId(),
                        expected.managerBindingId(),
                        position));
    }

    /**
     * Runs {@code move} inside the ordered before/on/after history lifecycle.
     *
     * <p>{@code before} announces the requested position, {@code on} reports the history state a
     * successful move produced, and {@code after} always settles — so a subscriber never observes a
     * start without an outcome.</p>
     */
    @Override
    public HistoryMoveResult undo(final int steps) {
        if (steps <= 0) {
            return CubismHistory.super.undo(steps);
        }
        return relativeMove(HistoryLifecycleEvent.Kind.UNDO, true, steps);
    }

    @Override
    public HistoryMoveResult redo(final int steps) {
        if (steps <= 0) {
            return CubismHistory.super.redo(steps);
        }
        return relativeMove(HistoryLifecycleEvent.Kind.REDO, false, steps);
    }

    private HistoryMoveResult relativeMove(final HistoryLifecycleEvent.Kind kind, final boolean undo, final int steps) {
        if (generation.getAsLong() <= 0) {
            return noMove("history.move.unavailable");
        }
        final Optional<VerifiedMemberResolver> available = resolver.get();
        if (available.isEmpty() || !authorizesRead(available.orElseThrow())) {
            return noMove("history.move.unavailable");
        }
        final VerifiedMemberResolver activeResolver = available.orElseThrow();
        try {
            return onEdt(() -> {
                final long expectedGeneration = generation.getAsLong();
                if (expectedGeneration <= 0) {
                    return noMove("history.move.unavailable");
                }
                final HistorySnapshot before;
                try {
                    before = project(activeResolver, expectedGeneration);
                } catch (RuntimeException failure) {
                    return noMove("history.move.unavailable");
                }
                if (before.availability() != HistorySnapshot.Availability.AVAILABLE) {
                    return noMove("history.move.unavailable");
                }
                final int target = undo
                        ? Math.max(0, before.position() - steps)
                        : (int) Math.min(before.entries().size(), before.position() + (long) steps);
                return observedMove(kind, Optional.of(target), () -> {
                    if (!activeResolver.authorizesFeature(
                            EditorHistoryMoveSelectorContract.ADAPTER_SLICE_ID,
                            EditorHistoryMoveSelectorContract.CAPABILITY_ID,
                            EditorHistoryMoveSelectorContract.REQUIRED_ALIASES)) {
                        return new HistoryMoveResult(
                                HistoryMoveResult.Outcome.UNAVAILABLE, before, Optional.of("history.move.unavailable"));
                    }
                    return executeMove(activeResolver, expectedGeneration, before, target);
                });
            });
        } catch (Exception exception) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.FAILED_UNKNOWN_POSITION,
                    HistorySnapshot.unavailable(),
                    Optional.of("history.move.failed-unknown-position"));
        }
    }

    private static HistoryMoveResult noMove(final String diagnosticId) {
        return new HistoryMoveResult(
                HistoryMoveResult.Outcome.NO_CHANGE, HistorySnapshot.unavailable(), Optional.of(diagnosticId));
    }

    private HistoryMoveResult observedMove(
            final HistoryLifecycleEvent.Kind kind,
            final Optional<Integer> targetPosition,
            final Supplier<HistoryMoveResult> move) {
        // The synchronous veto runs before any phase is published: a cancelled invocation leaves the
        // history stack untouched and produces no Before, On, After or derived history observation.
        if (lifecycleEvents.veto(kind, targetPosition).isPresent()) {
            return noMove("history.move.vetoed");
        }
        lifecycleEvents.before(kind, targetPosition);
        HistoryMoveResult result = null;
        try {
            result = move.get();
            final HistorySnapshot snapshot = result.snapshot();
            if (snapshot.availability() == HistorySnapshot.Availability.AVAILABLE) {
                if (result.outcome() == HistoryMoveResult.Outcome.MOVED) {
                    lifecycleEvents.on(kind, snapshot.entries().size(), snapshot.position());
                }
                lifecycleEvents.after(
                        kind,
                        result.outcome() == HistoryMoveResult.Outcome.MOVED,
                        snapshot.entries().size(),
                        snapshot.position());
            } else {
                lifecycleEvents.after(kind, false, 0, 0);
            }
            return result;
        } catch (RuntimeException | Error failure) {
            lifecycleEvents.after(kind, false, 0, 0);
            throw failure;
        }
    }

    private HistoryMoveResult moveToAuthorized(
            final long expectedGeneration,
            final long expectedRevision,
            final String expectedDocumentBindingId,
            final String expectedManagerBindingId,
            final int position) {
        final Optional<VerifiedMemberResolver> available = resolver.get();
        if (available.isEmpty()) return unavailableMove("history.move.unavailable");
        if (!available
                .orElseThrow()
                .authorizesFeature(
                        EditorHistoryMoveSelectorContract.ADAPTER_SLICE_ID,
                        EditorHistoryMoveSelectorContract.CAPABILITY_ID,
                        EditorHistoryMoveSelectorContract.REQUIRED_ALIASES))
            return unavailableMove("history.move.unavailable");
        try {
            return onEdt(() -> move(
                    available.orElseThrow(),
                    expectedGeneration,
                    expectedRevision,
                    expectedDocumentBindingId,
                    expectedManagerBindingId,
                    position));
        } catch (Exception exception) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.FAILED_UNKNOWN_POSITION,
                    HistorySnapshot.unavailable(),
                    Optional.of("history.move.failed-unknown-position"));
        }
    }

    private HistoryMoveResult move(
            final VerifiedMemberResolver resolver,
            final long expectedGeneration,
            final long expectedRevision,
            final String expectedDocumentBindingId,
            final String expectedManagerBindingId,
            final int target) {
        final long currentGeneration = generation.getAsLong();
        final boolean bindingRequired = !expectedDocumentBindingId.isEmpty() || !expectedManagerBindingId.isEmpty();
        if (bindingRequired) {
            final Binding activeBinding;
            try {
                activeBinding = currentBinding(resolver);
            } catch (IllegalStateException unavailable) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.REJECTED_STALE,
                        HistorySnapshot.unavailable(),
                        Optional.of("history.move.binding-stale"));
            }
            if (!documentBindingId(activeBinding.document()).equals(expectedDocumentBindingId)
                    || !managerBindingId(activeBinding.manager()).equals(expectedManagerBindingId)) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.REJECTED_STALE,
                        HistorySnapshot.unavailable(),
                        Optional.of("history.move.binding-stale"));
            }
        }
        final HistorySnapshot before = project(resolver, currentGeneration);
        if (before.availability() != HistorySnapshot.Availability.AVAILABLE) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.UNAVAILABLE, before, Optional.of("history.move.unavailable"));
        }
        if (currentGeneration != expectedGeneration || before.revision() != expectedRevision) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.REJECTED_STALE, before, Optional.of("history.move.stale"));
        }
        return executeMove(resolver, currentGeneration, before, target);
    }

    private HistoryMoveResult executeMove(
            final VerifiedMemberResolver resolver,
            final long currentGeneration,
            final HistorySnapshot before,
            final int target) {
        if (target < 0 || target > before.entries().size()) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.INVALID_POSITION, before, Optional.of("history.move.invalid-position"));
        }
        if (target == before.position()) {
            return new HistoryMoveResult(HistoryMoveResult.Outcome.NO_CHANGE, before, Optional.empty());
        }
        final Binding latestBinding;
        try {
            latestBinding = currentBinding(resolver);
        } catch (IllegalStateException unavailable) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.REJECTED_STALE,
                    HistorySnapshot.unavailable(),
                    Optional.of("history.move.binding-stale"));
        }
        if (generation.getAsLong() != currentGeneration
                || !documentBindingId(latestBinding.document()).equals(before.documentBindingId())
                || !managerBindingId(latestBinding.manager()).equals(before.managerBindingId())) {
            return new HistoryMoveResult(
                    HistoryMoveResult.Outcome.REJECTED_STALE,
                    HistorySnapshot.unavailable(),
                    Optional.of("history.move.binding-stale"));
        }
        final Object manager = latestBinding.manager();
        int settledCount = -1;
        int settledPosition = -1;
        NativeEditIngress.beginSdkMove(manager);
        try {
            try {
                resolver.invoke("cubism.editor-history.manager.move-to", manager, target);
            } catch (RuntimeException failure) {
                markPrimaryDirty();
                final HistorySnapshot afterFailure = project(resolver, currentGeneration);
                if (afterFailure.availability() == HistorySnapshot.Availability.AVAILABLE) {
                    settledCount = afterFailure.entries().size();
                    settledPosition = afterFailure.position();
                    return new HistoryMoveResult(
                            HistoryMoveResult.Outcome.PARTIAL_MOVE, afterFailure, Optional.of("history.move.partial"));
                }
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.FAILED_UNKNOWN_POSITION,
                        afterFailure,
                        Optional.of("history.move.failed-unknown-position"));
            }
            markPrimaryDirty();
            final HistorySnapshot after = project(resolver, currentGeneration);
            if (after.availability() != HistorySnapshot.Availability.AVAILABLE) {
                return new HistoryMoveResult(
                        HistoryMoveResult.Outcome.FAILED_UNKNOWN_POSITION,
                        after,
                        Optional.of("history.move.failed-unknown-position"));
            }
            settledCount = after.entries().size();
            settledPosition = after.position();
            return new HistoryMoveResult(
                    after.position() == target
                            ? HistoryMoveResult.Outcome.MOVED
                            : HistoryMoveResult.Outcome.PARTIAL_MOVE,
                    after,
                    after.position() == target ? Optional.empty() : Optional.of("history.move.partial"));
        } finally {
            NativeEditIngress.endSdkMove(manager, settledCount, settledPosition);
        }
    }

    private HistoryMoveResult unavailableMove(final String diagnosticId) {
        return new HistoryMoveResult(HistoryMoveResult.Outcome.UNAVAILABLE, snapshot(), Optional.of(diagnosticId));
    }

    private Binding currentBinding(final VerifiedMemberResolver resolver) {
        final Object app = resolver.invokeStatic("cubism.editor-model.app-controller.instance");
        final Object document = resolver.invoke("cubism.editor-model.app-controller.current-document", app);
        if (!EditorHistoryNativeBindings.isAdmittedDocument(resolver, document)) {
            throw new IllegalStateException("Active document is unavailable");
        }
        final Object manager = resolver.invoke("cubism.editor-history.document.undo-manager", document);
        if (!resolver.isInstance("cubism.editor-history.manager.class", manager)) {
            throw new IllegalStateException("Active history manager is unavailable");
        }
        return new Binding(document, manager);
    }

    private HistorySnapshot project(final VerifiedMemberResolver resolver, final long expectedGeneration) {
        if (generation.getAsLong() != expectedGeneration) return HistorySnapshot.unavailable();
        final Binding binding;
        try {
            binding = currentBinding(resolver);
        } catch (IllegalStateException unavailable) {
            return HistorySnapshot.unavailable();
        }
        final Object document = binding.document();
        final Object manager = binding.manager();
        final Object rawEntries = resolver.invoke("cubism.editor-history.manager.entries", manager);
        if (!(rawEntries instanceof List<?> values)) return HistorySnapshot.unavailable();
        final int position = number(resolver.invoke("cubism.editor-history.manager.position", manager));
        if (position < 0 || position > values.size()) return HistorySnapshot.unavailable();
        final boolean canUndo = flag(resolver.invoke("cubism.editor-history.manager.can-undo", manager));
        final boolean canRedo = flag(resolver.invoke("cubism.editor-history.manager.can-redo", manager));
        final Object tip = position > 0 ? values.get(position - 1) : null;
        final long currentMetadataEpoch = EditorHistoryMetadataRegistry.metadataEpoch();
        final HistorySnapshot cleanCached = cleanPrimarySnapshotIfUnchanged(
                expectedGeneration,
                currentMetadataEpoch,
                resolver,
                document,
                manager,
                values.size(),
                position,
                canUndo,
                canRedo,
                tip);
        if (cleanCached != null) {
            return cleanCached;
        }
        nativeProjectCount.incrementAndGet();
        final HistorySnapshot previousSnapshot;
        final List<WeakReference<Object>> previousNativeEntries;
        final boolean canReuseSettledPrefix;
        synchronized (revisionLock) {
            previousSnapshot = lastSnapshot;
            previousNativeEntries = primaryNativeEntries;
            canReuseSettledPrefix = previousSnapshot != null
                    && revisionGeneration == expectedGeneration
                    && primaryMetadataEpoch == currentMetadataEpoch
                    && primaryResolver.get() == resolver
                    && primaryDocument.get() == document
                    && primaryManager.get() == manager;
        }
        final int settledPrefixLimit = canReuseSettledPrefix
                ? Math.max(
                        0,
                        Math.min(
                                Math.min(previousSnapshot.position() - 1, position - 1),
                                Math.min(previousSnapshot.entries().size(), previousNativeEntries.size())))
                : 0;
        decodedDetails.enterHistory(expectedGeneration, resolver, document, manager);
        final ArrayList<HistoryEntry> entries = new ArrayList<>(values.size());
        final ArrayList<WeakReference<Object>> nativeEntryRefs = new ArrayList<>(values.size());
        for (int index = 0; index < values.size(); index++) {
            final Object entry = values.get(index);
            if (index < settledPrefixLimit && previousNativeEntries.get(index).get() == entry) {
                entries.add(previousSnapshot.entries().get(index));
                nativeEntryRefs.add(previousNativeEntries.get(index));
                decodedDetails.touch(entry);
                continue;
            }
            if (!resolver.isInstance("cubism.editor-history.entry.class", entry)) {
                return HistorySnapshot.unavailable();
            }
            final Object label = resolver.invoke("cubism.editor-history.entry.presentation-name", entry);
            final Object significant = resolver.invoke("cubism.editor-history.entry.significant", entry);
            if (!(label instanceof String text) || !(significant instanceof Boolean flag)) {
                return HistorySnapshot.unavailable();
            }
            final EditorHistoryMetadataRegistry.EntryMetadata metadata = EditorHistoryMetadataRegistry.metadata(entry);
            // Entries below the undo tip are settled host history. The tip can still be coalesced
            // in place (a list undo or a group keeps growing while the edit is open) and the host
            // rewrites the redo tail on the next edit, so those entries are always projected fresh.
            final HistoryEntryDetail detail =
                    entryDetail(resolver, entry, text, flag, metadata, index < position - 1, decodedDetails);
            entries.add(new HistoryEntry(
                    index,
                    text,
                    flag,
                    metadata.action(),
                    Optional.of(metadata.entryId()),
                    metadata.transactionId(),
                    detail));
            nativeEntryRefs.add(new WeakReference<>(entry));
        }
        decodedDetails.finishProjection();
        if (generation.getAsLong() != expectedGeneration) return HistorySnapshot.unavailable();
        final String tipLabel = tip != null ? entries.get(position - 1).label() : null;
        final OptionalInt tipGroupCount = tip != null
                ? readGroupCountIfGroup(resolver, tip, entries.get(position - 1).detail())
                : OptionalInt.empty();
        return snapshotFor(
                expectedGeneration,
                currentMetadataEpoch,
                resolver,
                document,
                manager,
                tip,
                tipLabel,
                tipGroupCount,
                List.copyOf(nativeEntryRefs),
                position,
                entries,
                canUndo,
                canRedo,
                documentBindingId(document),
                managerBindingId(manager));
    }

    private HistorySnapshot cleanPrimarySnapshotIfUnchanged(
            final long currentGeneration,
            final long currentMetadataEpoch,
            final VerifiedMemberResolver currentResolver,
            final Object document,
            final Object manager,
            final int entryCount,
            final int position,
            final boolean canUndo,
            final boolean canRedo,
            final Object tip) {
        if (primaryDirty) {
            return null;
        }
        final HistorySnapshot candidate;
        final String cachedTipLabel;
        final OptionalInt cachedTipGroupCount;
        synchronized (revisionLock) {
            candidate = lastSnapshot;
            if (primaryDirty
                    || candidate == null
                    || revisionGeneration != currentGeneration
                    || primaryMetadataEpoch != currentMetadataEpoch
                    || primaryResolver.get() != currentResolver
                    || primaryDocument.get() != document
                    || primaryManager.get() != manager
                    || candidate.entries().size() != entryCount
                    || candidate.position() != position
                    || candidate.canUndo() != canUndo
                    || candidate.canRedo() != canRedo
                    || primaryTip.get() != tip) {
                return null;
            }
            cachedTipLabel = primaryTipLabel;
            cachedTipGroupCount = primaryTipGroupCount;
        }
        if (tip != null) {
            final Object rawLabel = currentResolver.invoke("cubism.editor-history.entry.presentation-name", tip);
            if (!(rawLabel instanceof String text) || !Objects.equals(text, cachedTipLabel)) {
                return null;
            }
            final HistoryEntry cachedTipEntry = candidate.entries().get(position - 1);
            if (cachedTipEntry.detail().group().isPresent()) {
                if (cachedTipEntry.detail().group().orElseThrow().truncated()) {
                    return null;
                }
                final OptionalInt liveCount = readGroupCount(currentResolver, tip);
                if (liveCount.isPresent()
                        && cachedTipGroupCount.isPresent()
                        && liveCount.getAsInt() != cachedTipGroupCount.getAsInt()) {
                    return null;
                }
            }
        }
        if (generation.getAsLong() != currentGeneration) {
            return null;
        }
        return candidate;
    }

    private static OptionalInt readGroupCountIfGroup(
            final VerifiedMemberResolver resolver, final Object entry, final HistoryEntryDetail detail) {
        if (detail == null || detail.group().isEmpty()) {
            return OptionalInt.empty();
        }
        return readGroupCount(resolver, entry);
    }

    private static OptionalInt readGroupCount(final VerifiedMemberResolver resolver, final Object entry) {
        try {
            final Object rawCount = resolver.invoke("cubism.editor-history.semantic.group.count", entry);
            if (rawCount instanceof Number count) {
                return OptionalInt.of(count.intValue());
            }
        } catch (RuntimeException unavailable) {
            // Fall through to empty when the group count selector is unavailable.
        }
        return OptionalInt.empty();
    }

    /**
     * Projects one entry's detail from the most authoritative source available.
     *
     * <p>Only the native decode is memoized: it is the one read whose cost grows with the entry,
     * and its inputs are the mutable host label, the significance flag and the entry's immutable
     * metadata record. An unsupported or failed decode is never memoized, so a later admission or
     * a transient native failure still changes the next projection.</p>
     *
     * @param settled whether the cursor already passed this entry, which is the only case a decode
     *     is reused for; see {@link HistoryDecodedDetailMemo}
     */
    private HistoryEntryDetail entryDetail(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final boolean significant,
            final EditorHistoryMetadataRegistry.EntryMetadata metadata,
            final boolean settled,
            final HistoryDecodedDetailMemo memo) {
        if (metadata.detail().isPresent()) return metadata.detail().orElseThrow();
        if (metadata.action().isPresent()) {
            return HistoryEntryDetail.fromAction(
                    label, metadata.action().orElseThrow(), HistoryOrigin.hostUnattributed());
        }
        if (observedUsable(resolver, entry, metadata.observedDetail(), metadata.observedNativeGroupCount(), settled)) {
            // The commit-time decode is the only read that could still prove this entry's own
            // post state; a fresh decode here could not read it, so the observed projection is
            // reused instead of recomputing a poorer one.
            return metadata.observedDetail().orElseThrow();
        }
        if (settled) {
            final HistoryDecodedDetailMemo.MemoizedDetail memoized =
                    memo.detailFor(entry, label, significant, metadata);
            if (memoized != null
                    && observedUsable(
                            resolver,
                            entry,
                            Optional.of(memoized.detail()),
                            memoized.observedNativeGroupCount(),
                            true)) {
                return memoized.detail();
            }
        }
        final NativeHistoryDecodeResult decoded = nativeDecoders.decode(resolver, entry, label);
        final Optional<HistoryEntryDetail> authoritative = decoded.detail();
        if (authoritative.isEmpty()) {
            return HistoryEntryDetail.labelOnly(label, HistoryOrigin.hostUnattributed(), decoded.diagnosticId());
        }
        if (settled) {
            memo.remember(
                    entry,
                    label,
                    significant,
                    metadata,
                    authoritative.orElseThrow(),
                    decoded.observedNativeGroupCount());
        }
        return authoritative.orElseThrow();
    }

    /**
     * Decides whether a commit-time observed detail still describes this entry.
     *
     * <p>A group may have been decoded while the host was still appending children. When the live
     * child count exceeds what the observed detail saw, the snapshot decodes again instead of
     * presenting a stale group as complete.</p>
     */
    private static boolean observedUsable(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final Optional<HistoryEntryDetail> observed,
            final OptionalInt observedNativeGroupCount,
            final boolean settled) {
        if (observed.isEmpty()) return false;
        if (observed.orElseThrow()
                .degradationCode()
                .filter("history.detail.post-state-unavailable"::equals)
                .isPresent()) {
            return false;
        }
        final Optional<HistoryGroup> group = observed.orElseThrow().group();
        if (group.isEmpty()) return true;
        if (group.orElseThrow().truncated()) return false;
        if (settled) return true;
        try {
            final Object rawCount = resolver.invoke("cubism.editor-history.semantic.group.count", entry);
            if (!(rawCount instanceof Number count)) return true;
            final int expectedCount =
                    observedNativeGroupCount.orElse(group.orElseThrow().observedChildCount());
            return count.intValue() <= expectedCount;
        } catch (RuntimeException unavailable) {
            return true;
        }
    }

    private String documentBindingId(final Object document) {
        return documentIdentities.idFor(document);
    }

    private String managerBindingId(final Object manager) {
        return managerIdentities.idFor(manager);
    }

    int trackedBindingIdentityCount() {
        return documentIdentities.size() + managerIdentities.size();
    }

    int memoizedDetailCount() {
        return decodedDetails.size();
    }

    long swingDecodeCount() {
        return swingDecodeCount.get();
    }

    long swingObservationCount() {
        return swingObservationCount.get();
    }

    long swingProjectCount() {
        return swingProjectCount.get();
    }

    long standaloneNativeObservationCount() {
        return standaloneNativeObservationCount.get();
    }

    long standaloneNativeProjectCount() {
        return standaloneNativeProjectCount.get();
    }

    long nativeProjectCount() {
        return nativeProjectCount.get();
    }
    /** Package-private alias preserved for existing history unit tests. */
    static final class BindingIdentityTracker extends HistoryBindingIdentityTracker {
        BindingIdentityTracker(final String prefix) {
            super(prefix);
        }
    }

    private HistorySnapshot snapshotFor(
            final long currentGeneration,
            final long currentMetadataEpoch,
            final VerifiedMemberResolver currentResolver,
            final Object document,
            final Object manager,
            final Object tip,
            final String tipLabel,
            final OptionalInt tipGroupCount,
            final List<WeakReference<Object>> nativeEntryRefs,
            final int position,
            final List<HistoryEntry> entries,
            final boolean canUndo,
            final boolean canRedo,
            final String documentId,
            final String managerId) {
        synchronized (revisionLock) {
            if (revisionGeneration != currentGeneration) {
                revisionGeneration = currentGeneration;
                revision = 0;
                lastSnapshot = null;
            }
            final HistorySnapshot previous = lastSnapshot;
            if (previous != null
                    && previous.position() == position
                    && previous.canUndo() == canUndo
                    && previous.canRedo() == canRedo
                    && previous.documentBindingId().equals(documentId)
                    && previous.managerBindingId().equals(managerId)
                    && entriesEqual(previous.entries(), entries)) {
                recordPrimaryCacheLocked(
                        currentMetadataEpoch,
                        currentResolver,
                        document,
                        manager,
                        tip,
                        tipLabel,
                        tipGroupCount,
                        nativeEntryRefs);
                return previous;
            }
            // Compare immutable values, not their formatted representation. Native objects are
            // never retained here, and mutable host labels/metadata are still checked each read.
            lastSnapshot = new HistorySnapshot(
                    HistorySnapshot.Availability.AVAILABLE,
                    currentGeneration,
                    ++revision,
                    position,
                    entries,
                    canUndo,
                    canRedo,
                    documentId,
                    managerId);
            recordPrimaryCacheLocked(
                    currentMetadataEpoch,
                    currentResolver,
                    document,
                    manager,
                    tip,
                    tipLabel,
                    tipGroupCount,
                    nativeEntryRefs);
            return lastSnapshot;
        }
    }

    private void recordPrimaryCacheLocked(
            final long metadataEpoch,
            final VerifiedMemberResolver currentResolver,
            final Object document,
            final Object manager,
            final Object tip,
            final String tipLabel,
            final OptionalInt tipGroupCount,
            final List<WeakReference<Object>> nativeEntryRefs) {
        this.primaryMetadataEpoch = metadataEpoch;
        this.primaryResolver = new WeakReference<>(currentResolver);
        this.primaryDocument = new WeakReference<>(document);
        this.primaryManager = new WeakReference<>(manager);
        this.primaryTip = new WeakReference<>(tip);
        this.primaryTipLabel = tipLabel;
        this.primaryTipGroupCount = tipGroupCount;
        this.primaryNativeEntries = nativeEntryRefs;
        this.primaryDirty = false;
    }

    private static boolean entriesEqual(final List<HistoryEntry> left, final List<HistoryEntry> right) {
        if (left == right) {
            return true;
        }
        final int size = left.size();
        if (size != right.size()) {
            return false;
        }
        for (int index = 0; index < size; index++) {
            if (!Objects.equals(left.get(index), right.get(index))) {
                return false;
            }
        }
        return true;
    }

    private record Binding(Object document, Object manager) {
        Binding {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(manager, "manager");
        }
    }

    private static int number(final Object value) {
        if (!(value instanceof Integer number)) throw new IllegalStateException("History position is invalid");
        return number;
    }

    private static boolean flag(final Object value) {
        if (!(value instanceof Boolean flag)) throw new IllegalStateException("History flag is invalid");
        return flag;
    }

    private static <T> T onEdt(final Callable<T> call) throws Exception {
        try {
            return EdtDispatch.callExact("editor history EDT operation", EdtDispatch.DEFAULT_ACCEPT_TIMEOUT, call);
        } catch (Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            if (failure instanceof Exception exception) throw exception;
            // Callers catch Exception only; keep non-fatal Errors reachable behind the same
            // checked wrapper the pre-dispatch handoff produced.
            throw new java.lang.reflect.InvocationTargetException(failure);
        }
    }
}
