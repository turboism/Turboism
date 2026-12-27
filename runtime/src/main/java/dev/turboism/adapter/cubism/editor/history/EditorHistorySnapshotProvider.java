package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecodeResult;
import dev.turboism.adapter.cubism.editor.history.decoder.NativeHistoryDecoderRegistry;
import dev.turboism.adapter.cubism.editor.history.decoder.SwingUndoDecoderRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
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
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import javax.swing.undo.UndoManager;
import javax.swing.undo.UndoableEdit;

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
    private final SwingManagerTracker swingManagers = new SwingManagerTracker();
    private final SwingManagerTracker standaloneNativeManagers = new SwingManagerTracker();
    private final DecodedDetailMemo decodedDetails = new DecodedDetailMemo();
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
                final ShadowSummary shadow =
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
        standaloneNativeObservationCount.incrementAndGet();
        standaloneNativeManagers.markDirty(nativeUndoManager);
        if (generation.getAsLong() <= 0) {
            return;
        }
        if (!modelResolver.authorizesFeature(
                EditorHistoryReadSelectorContract.ADAPTER_SLICE_ID,
                EditorHistoryReadSelectorContract.CAPABILITY_ID,
                STANDALONE_NATIVE_OBSERVE_ALIASES)) {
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
        final DecodedDetailMemo managerMemo = standaloneNativeManagers.decodedDetailMemo(manager);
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
        swingManagers.shadowAddEdit(swingUndoManager, edit, ShadowUndoStack.MAX_UNBOUNDED_SHADOW_EDITS, eventState);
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
        swingManagers.shadowUndo(swingUndoManager, ShadowUndoStack.MAX_UNBOUNDED_SHADOW_EDITS, pruneDead);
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
        swingManagers.shadowRedo(swingUndoManager, ShadowUndoStack.MAX_UNBOUNDED_SHADOW_EDITS, pruneDead);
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
            final ShadowSummary summary = swingManagers.shadowSummary(standardManager, canUndo, canRedo, limit, true);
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
            final ShadowSnapshot shadow = swingManagers.shadowSnapshot(standardManager, canUndo, canRedo, limit, true);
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
        try {
            resolver.invoke("cubism.editor-history.manager.move-to", manager, target);
        } catch (RuntimeException failure) {
            markPrimaryDirty();
            final HistorySnapshot afterFailure = project(resolver, currentGeneration);
            if (afterFailure.availability() == HistorySnapshot.Availability.AVAILABLE) {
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
        return new HistoryMoveResult(
                after.position() == target ? HistoryMoveResult.Outcome.MOVED : HistoryMoveResult.Outcome.PARTIAL_MOVE,
                after,
                after.position() == target ? Optional.empty() : Optional.of("history.move.partial"));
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
     *     is reused for; see {@link DecodedDetailMemo}
     */
    private HistoryEntryDetail entryDetail(
            final VerifiedMemberResolver resolver,
            final Object entry,
            final String label,
            final boolean significant,
            final EditorHistoryMetadataRegistry.EntryMetadata metadata,
            final boolean settled,
            final DecodedDetailMemo memo) {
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
            final MemoizedDetail memoized = memo.detailFor(entry, label, significant, metadata);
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

    /**
     * Assigns opaque IDs by reference identity without retaining native objects after the host
     * releases them. A {@link java.util.WeakHashMap} is deliberately not used: host objects may
     * override {@code equals}/{@code hashCode}, while a binding must identify the exact instance.
     */
    static final class BindingIdentityTracker {
        private final Object lock = new Object();
        private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
        private final List<BindingIdentity> identities = new ArrayList<>();
        private final String prefix;
        private long nextIdentity;

        BindingIdentityTracker(final String prefix) {
            this.prefix = Objects.requireNonNull(prefix, "prefix");
        }

        String idFor(final Object object) {
            Objects.requireNonNull(object, "object");
            synchronized (lock) {
                removeCollectedIdentities();
                for (BindingIdentity identity : identities) {
                    if (identity.get() == object) return identity.id();
                }
                final String id = prefix + Long.toUnsignedString(++nextIdentity, 36);
                identities.add(new BindingIdentity(object, collected, id));
                return id;
            }
        }

        int size() {
            synchronized (lock) {
                removeCollectedIdentities();
                return identities.size();
            }
        }

        /** Test-only deterministic stand-in for the reference collector enqueueing a dead key. */
        void clearAndEnqueueForTesting(final Object object) {
            Objects.requireNonNull(object, "object");
            synchronized (lock) {
                for (BindingIdentity identity : identities) {
                    if (identity.get() == object) {
                        identity.clear();
                        identity.enqueue();
                        return;
                    }
                }
                throw new IllegalArgumentException("binding identity is not tracked");
            }
        }

        private void removeCollectedIdentities() {
            BindingIdentity collectedIdentity;
            while ((collectedIdentity = (BindingIdentity) collected.poll()) != null) {
                identities.remove(collectedIdentity);
            }
            final Iterator<BindingIdentity> iterator = identities.iterator();
            while (iterator.hasNext()) {
                if (iterator.next().get() == null) iterator.remove();
            }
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

    /**
     * Memoizes the recursive native decode for settled entries whose projected inputs did not
     * change.
     *
     * <p>The host can rename an entry in place, so every projection still re-reads each entry's
     * label and significance flag; only the decode is reused. A memo is therefore keyed by the
     * exact native entry plus the three inputs that can change its projection: the host label, the
     * significance flag and the entry's immutable metadata values, which a registration in
     * {@link EditorHistoryMetadataRegistry} replaces.</p>
     *
     * <p>A decode reads the entry's own recorded undo/redo data and the ids and display names of
     * the targets it names, never the model state at the cursor, so appending an entry or moving the
     * cursor cannot change an entry the cursor already passed. Those settled entries keep their
     * memo; the undo tip and the redo tail do not, because the host coalesces the tip in place (a
     * {@code ListUndo} or group keeps growing while the edit is open, which the group-count recheck
     * below cannot see) and rewrites the tail on the next edit. Excluding the tail also covers the
     * host filling in a {@code SimpleUndo}'s post state when that entry is undone. A settled row may
     * still name a target by the display name the host had when it was projected, which is the same
     * freeze a commit-time observed detail already has.</p>
     *
     * <p>Every memo is dropped when the generation, resolver, document or manager changes, and a
     * memo the current projection did not read is pruned, so an entry the host dropped (a truncated
     * redo tail) does not linger. The caller still re-checks group growth through
     * {@code observedUsable}.</p>
     *
     * <p>Only decoded details are retained; they hold bounded scalars, never native objects. The
     * native keys are weakly held so an entry the host released is never kept alive here. The memo
     * is read and written only by one projection, which the provider always runs on the editor
     * dispatch thread, so it needs no lock of its own.</p>
     */
    static final class DecodedDetailMemo {
        private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
        private final Map<EntryKey, MemoizedDetail> details = new HashMap<>();
        private WeakReference<Object> document = new WeakReference<>(null);
        private WeakReference<Object> manager = new WeakReference<>(null);
        private VerifiedMemberResolver resolver;
        private long generation = Long.MIN_VALUE;
        private long projection;

        void enterHistory(
                final long generation,
                final VerifiedMemberResolver resolver,
                final Object document,
                final Object manager) {
            projection++;
            if (this.generation == generation
                    && this.resolver == resolver
                    && this.document.get() == document
                    && this.manager.get() == manager) {
                return;
            }
            details.clear();
            this.generation = generation;
            this.resolver = resolver;
            this.document = new WeakReference<>(document);
            this.manager = new WeakReference<>(manager);
        }

        /** Returns the memoized detail, or {@code null} when this entry has to be decoded again. */
        MemoizedDetail detailFor(
                final Object entry,
                final String label,
                final boolean significant,
                final EditorHistoryMetadataRegistry.EntryMetadata metadata) {
            removeCollected();
            final EntryKey key = new EntryKey(entry, collected);
            final MemoizedDetail memo = details.get(key);
            if (memo == null) return null;
            if (!memo.label().equals(label)
                    || memo.significant() != significant
                    || !memo.metadata().equals(metadata)) {
                details.remove(key);
                return null;
            }
            memo.seen = projection;
            return memo;
        }

        void remember(
                final Object entry,
                final String label,
                final boolean significant,
                final EditorHistoryMetadataRegistry.EntryMetadata metadata,
                final HistoryEntryDetail detail,
                final OptionalInt observedNativeGroupCount) {
            removeCollected();
            details.put(
                    new EntryKey(entry, collected),
                    new MemoizedDetail(label, significant, metadata, detail, observedNativeGroupCount, projection));
        }

        void touch(final Object entry) {
            final MemoizedDetail memo = details.get(new EntryKey(entry, null));
            if (memo != null) {
                memo.seen = projection;
            }
        }

        /** Drops every memo this projection did not read, including a truncated redo tail. */
        void finishProjection() {
            removeCollected();
            final Iterator<MemoizedDetail> memos = details.values().iterator();
            while (memos.hasNext()) {
                if (memos.next().seen != projection) memos.remove();
            }
        }

        int size() {
            removeCollected();
            return details.size();
        }

        private void removeCollected() {
            for (Object expired; (expired = collected.poll()) != null; ) {
                details.remove(expired);
            }
        }
    }

    /**
     * Identifies one native entry by reference identity. A {@link java.util.WeakHashMap} is
     * deliberately not used: host objects may override {@code equals}/{@code hashCode}, while a
     * memo must belong to the exact instance.
     */
    private static final class EntryKey extends WeakReference<Object> {
        private final int identityHash;

        private EntryKey(final Object entry, final ReferenceQueue<Object> queue) {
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
            return entry != null && other instanceof EntryKey key && entry == key.get();
        }
    }

    /** One memoized decode, stamped with the projection that last read it. */
    private static final class MemoizedDetail {
        private final String label;
        private final boolean significant;
        private final EditorHistoryMetadataRegistry.EntryMetadata metadata;
        private final HistoryEntryDetail detail;
        private final OptionalInt observedNativeGroupCount;
        private long seen;

        private MemoizedDetail(
                final String label,
                final boolean significant,
                final EditorHistoryMetadataRegistry.EntryMetadata metadata,
                final HistoryEntryDetail detail,
                final OptionalInt observedNativeGroupCount,
                final long seen) {
            this.label = Objects.requireNonNull(label, "label");
            this.significant = significant;
            this.metadata = Objects.requireNonNull(metadata, "metadata");
            this.detail = Objects.requireNonNull(detail, "detail");
            this.observedNativeGroupCount =
                    Objects.requireNonNull(observedNativeGroupCount, "observedNativeGroupCount");
            this.seen = seen;
        }

        private String label() {
            return label;
        }

        private boolean significant() {
            return significant;
        }

        private EditorHistoryMetadataRegistry.EntryMetadata metadata() {
            return metadata;
        }

        private HistoryEntryDetail detail() {
            return detail;
        }

        private OptionalInt observedNativeGroupCount() {
            return observedNativeGroupCount;
        }
    }

    private record Binding(Object document, Object manager) {
        Binding {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(manager, "manager");
        }
    }

    private static final class SwingManagerTracker {
        private final Object lock = new Object();
        private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
        private final Map<IdentityWeakKey, TrackedSwingManager> managers = new LinkedHashMap<>();

        void track(final Object manager) {
            synchronized (lock) {
                pruneCollectedLocked();
                findOrAddLocked(manager);
            }
        }

        void markDirty(final Object manager) {
            synchronized (lock) {
                pruneCollectedLocked();
                findOrAddLocked(manager).dirty = true;
            }
        }

        List<Object> liveManagers() {
            synchronized (lock) {
                pruneCollectedLocked();
                final List<Object> live = new ArrayList<>(managers.size());
                final Iterator<IdentityWeakKey> iterator = managers.keySet().iterator();
                while (iterator.hasNext()) {
                    final Object manager = iterator.next().get();
                    if (manager == null) {
                        iterator.remove();
                    } else {
                        live.add(manager);
                    }
                }
                return live;
            }
        }

        HistorySnapshot cleanSnapshotIfUnchanged(
                final Object manager,
                final long currentGeneration,
                final VerifiedMemberResolver currentResolver,
                final int entryCount,
                final int position,
                final boolean canUndo,
                final boolean canRedo,
                final Object tip) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findLocked(manager);
                if (tracked == null || tracked.dirty) {
                    return null;
                }
                final HistorySnapshot previous = tracked.lastSnapshot;
                if (previous == null
                        || tracked.revisionGeneration != currentGeneration
                        || tracked.lastResolver.get() != currentResolver
                        || previous.entries().size() != entryCount
                        || previous.position() != position
                        || previous.canUndo() != canUndo
                        || previous.canRedo() != canRedo
                        || tracked.lastTip.get() != tip) {
                    return null;
                }
                return previous;
            }
        }

        DecodedDetailMemo decodedDetailMemo(final Object manager) {
            synchronized (lock) {
                pruneCollectedLocked();
                return findOrAddLocked(manager).decodedDetails();
            }
        }

        HistorySnapshot snapshotFor(
                final Object manager,
                final long currentGeneration,
                final VerifiedMemberResolver currentResolver,
                final Object tip,
                final int position,
                final List<HistoryEntry> entries,
                final boolean canUndo,
                final boolean canRedo,
                final String scopeId,
                final String managerId) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findOrAddLocked(manager);
                if (tracked.revisionGeneration != currentGeneration) {
                    tracked.revisionGeneration = currentGeneration;
                    tracked.revision = 0;
                    tracked.lastSnapshot = null;
                }
                final HistorySnapshot previous = tracked.lastSnapshot;
                if (previous != null
                        && previous.position() == position
                        && previous.canUndo() == canUndo
                        && previous.canRedo() == canRedo
                        && previous.documentBindingId().equals(scopeId)
                        && previous.managerBindingId().equals(managerId)
                        && previous.entries().equals(entries)) {
                    tracked.dirty = false;
                    tracked.lastResolver = new WeakReference<>(currentResolver);
                    tracked.lastTip = new WeakReference<>(tip);
                    return previous;
                }
                tracked.lastSnapshot = new HistorySnapshot(
                        HistorySnapshot.Availability.AVAILABLE,
                        currentGeneration,
                        ++tracked.revision,
                        position,
                        entries,
                        canUndo,
                        canRedo,
                        scopeId,
                        managerId);
                tracked.dirty = false;
                tracked.lastResolver = new WeakReference<>(currentResolver);
                tracked.lastTip = new WeakReference<>(tip);
                return tracked.lastSnapshot;
            }
        }

        void shadowAddEdit(
                final Object manager, final Object edit, final int limit, final SwingUndoBridge.EventState eventState) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findOrAddLocked(manager);
                tracked.dirty = true;
                tracked.shadowStack().onAddEdit(edit, limit, eventState);
            }
        }

        void shadowUndo(final Object manager, final int limit, final boolean pruneDead) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findOrAddLocked(manager);
                tracked.dirty = true;
                tracked.shadowStack().onUndo(limit, pruneDead);
            }
        }

        void shadowRedo(final Object manager, final int limit, final boolean pruneDead) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findOrAddLocked(manager);
                tracked.dirty = true;
                tracked.shadowStack().onRedo(limit, pruneDead);
            }
        }

        int shadowUndoOrRedo(
                final UndoManager manager, final SwingUndoBridge.EventState eventState, final boolean pruneDead) {
            final int limit = eventState != null ? eventState.limit() : manager.getLimit();
            final boolean canUndo = eventState != null ? eventState.canUndo() : manager.canUndo();
            final boolean canRedo = eventState != null ? eventState.canRedo() : manager.canRedo();
            final String undoPresentationName = eventState != null
                    ? eventState.undoPresentationName()
                    : (canUndo ? safeUndoPresentationName(manager) : null);
            final String redoPresentationName = eventState != null
                    ? eventState.redoPresentationName()
                    : (canRedo ? safeRedoPresentationName(manager) : null);
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findOrAddLocked(manager);
                tracked.dirty = true;
                return tracked.shadowStack()
                        .onUndoOrRedo(limit, canUndo, canRedo, undoPresentationName, redoPresentationName, pruneDead);
            }
        }

        void shadowDiscardAll(final Object manager) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findOrAddLocked(manager);
                tracked.dirty = true;
                tracked.shadowStack().onDiscardAll();
            }
        }

        void clearShadow(final Object manager) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findLocked(manager);
                if (tracked != null) {
                    tracked.dirty = true;
                    tracked.lastSnapshot = null;
                    if (tracked.shadowStack != null) {
                        tracked.shadowStack.onDiscardAll();
                    }
                }
            }
        }

        ShadowSummary shadowSummary(
                final Object manager,
                final boolean canUndo,
                final boolean canRedo,
                final int limit,
                final boolean pruneDead) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findLocked(manager);
                if (tracked == null || tracked.shadowStack == null) {
                    return new ShadowSummary(0, 0, null);
                }
                return tracked.shadowStack.summary(canUndo, canRedo, limit, pruneDead);
            }
        }

        ShadowSnapshot shadowSnapshot(
                final Object manager,
                final boolean canUndo,
                final boolean canRedo,
                final int limit,
                final boolean pruneDead) {
            synchronized (lock) {
                pruneCollectedLocked();
                final TrackedSwingManager tracked = findLocked(manager);
                if (tracked == null || tracked.shadowStack == null) {
                    return new ShadowSnapshot(List.of(), 0);
                }
                return tracked.shadowStack.snapshot(canUndo, canRedo, limit, pruneDead);
            }
        }

        private static String safeUndoPresentationName(final UndoManager manager) {
            try {
                return manager.getUndoPresentationName();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }

        private static String safeRedoPresentationName(final UndoManager manager) {
            try {
                return manager.getRedoPresentationName();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }

        private TrackedSwingManager findLocked(final Object manager) {
            return managers.get(new IdentityWeakKey(manager));
        }

        private TrackedSwingManager findOrAddLocked(final Object manager) {
            final TrackedSwingManager existing = managers.get(new IdentityWeakKey(manager));
            if (existing != null) {
                return existing;
            }
            final TrackedSwingManager tracked = new TrackedSwingManager();
            managers.put(new IdentityWeakKey(manager, collected), tracked);
            return tracked;
        }

        int size() {
            synchronized (lock) {
                pruneCollectedLocked();
                managers.keySet().removeIf(key -> key.get() == null);
                return managers.size();
            }
        }

        private void pruneCollectedLocked() {
            for (Object expired; (expired = collected.poll()) != null; ) {
                managers.remove(expired);
            }
        }
    }

    private static final class IdentityWeakKey extends WeakReference<Object> {
        private final int identityHash;

        private IdentityWeakKey(final Object referent) {
            super(referent);
            this.identityHash = System.identityHashCode(referent);
        }

        private IdentityWeakKey(final Object referent, final ReferenceQueue<Object> queue) {
            super(referent, queue);
            this.identityHash = System.identityHashCode(referent);
        }

        @Override
        public int hashCode() {
            return identityHash;
        }

        @Override
        public boolean equals(final Object other) {
            if (this == other) {
                return true;
            }
            final Object referent = get();
            return referent != null && other instanceof IdentityWeakKey key && referent == key.get();
        }
    }

    private record ShadowSummary(int entryCount, int position, Object tip) {}

    private record ShadowSnapshot(List<Object> edits, int position) {}

    /**
     * Event-driven weak-reference shadow edit stack for standard {@link javax.swing.undo.UndoManager}
     * instances so snapshot projection requires zero reflection on JDK {@code CompoundEdit.edits}.
     */
    private static final class ShadowUndoStack {
        private static final int MAX_UNBOUNDED_SHADOW_EDITS = 256;

        private static final class ShadowEntry extends WeakReference<Object> {
            private final boolean pruneIfDead;

            private ShadowEntry(final Object referent, final ReferenceQueue<Object> queue, final boolean pruneIfDead) {
                super(referent, queue);
                this.pruneIfDead = pruneIfDead;
            }
        }

        private static final class ReconciliationIndex {
            private final Object[] liveEdits;
            private final int[] prevSig;
            private final int[] nextSig;
            private final String[] undoNames;
            private final boolean[] undoNameLoaded;
            private final String[] redoNames;
            private final boolean[] redoNameLoaded;

            private ReconciliationIndex(final List<ShadowEntry> edits) {
                final int size = edits.size();
                this.liveEdits = new Object[size];
                final boolean[] significant = new boolean[size];
                for (int i = 0; i < size; i++) {
                    final Object edit = edits.get(i).get();
                    liveEdits[i] = edit;
                    significant[i] = edit != null && isSignificantEdit(edit);
                }
                this.prevSig = new int[size + 1];
                int lastSig = -1;
                prevSig[0] = -1;
                for (int i = 0; i < size; i++) {
                    if (significant[i]) {
                        lastSig = i;
                    }
                    prevSig[i + 1] = lastSig;
                }
                this.nextSig = new int[size + 1];
                int upcomingSig = -1;
                nextSig[size] = -1;
                for (int i = size - 1; i >= 0; i--) {
                    if (significant[i]) {
                        upcomingSig = i;
                    }
                    nextSig[i] = upcomingSig;
                }
                this.undoNames = new String[size];
                this.undoNameLoaded = new boolean[size];
                this.redoNames = new String[size];
                this.redoNameLoaded = new boolean[size];
            }

            private boolean matches(
                    final int pos,
                    final boolean canUndo,
                    final boolean canRedo,
                    final String undoPresentationName,
                    final String redoPresentationName) {
                final int undoIndex = prevSig[pos];
                final int redoIndex = nextSig[pos];
                if ((undoIndex >= 0) != canUndo || (redoIndex >= 0) != canRedo) {
                    return false;
                }
                if (canUndo && undoPresentationName != null) {
                    final String editUndoName = undoPresentationNameAt(undoIndex);
                    if (editUndoName != null && !undoPresentationName.equals(editUndoName)) {
                        return false;
                    }
                }
                if (canRedo && redoPresentationName != null) {
                    final String editRedoName = redoPresentationNameAt(redoIndex);
                    if (editRedoName != null && !redoPresentationName.equals(editRedoName)) {
                        return false;
                    }
                }
                return true;
            }

            private String undoPresentationNameAt(final int index) {
                if (!undoNameLoaded[index]) {
                    undoNameLoaded[index] = true;
                    if (liveEdits[index] instanceof UndoableEdit undoEdit) {
                        undoNames[index] = safeEditUndoPresentationName(undoEdit);
                    }
                }
                return undoNames[index];
            }

            private String redoPresentationNameAt(final int index) {
                if (!redoNameLoaded[index]) {
                    redoNameLoaded[index] = true;
                    if (liveEdits[index] instanceof UndoableEdit redoEdit) {
                        redoNames[index] = safeEditRedoPresentationName(redoEdit);
                    }
                }
                return redoNames[index];
            }
        }

        private final ReferenceQueue<Object> collected = new ReferenceQueue<>();
        private final List<ShadowEntry> edits = new ArrayList<>();
        private int cursor;

        void onAddEdit(final Object edit, final int limit, final SwingUndoBridge.EventState eventState) {
            pruneExpiredIfNeeded();
            if (limit == 0) {
                onDiscardAll();
                return;
            }
            // Evaluate external liveness before mutating the redo tail or cursor so hostile edits
            // cannot leave the shadow stack in a partially mutated state.
            final int effectiveSize = Math.min(cursor, edits.size());
            final Object tail = effectiveSize > 0 ? edits.get(effectiveSize - 1).get() : null;
            final Boolean incomingAlive = resolveIncomingAlive(edit, eventState);
            final Boolean tailAlive =
                    (edit instanceof UndoableEdit && tail instanceof UndoableEdit last && last != edit)
                            ? resolveTailAlive(last, eventState)
                            : null;

            if (cursor < edits.size()) {
                edits.subList(cursor, edits.size()).clear();
            }
            if (edit instanceof UndoableEdit && tail instanceof UndoableEdit && tail != edit) {
                if (Boolean.FALSE.equals(incomingAlive) && !Boolean.FALSE.equals(tailAlive)) {
                    // Incoming edit was absorbed in place by lastEdit.addEdit(edit).
                    cursor = edits.size();
                    trimForLimit(limit);
                    return;
                }
                if (Boolean.FALSE.equals(tailAlive) && Boolean.TRUE.equals(incomingAlive)) {
                    // Tail edit was replaced in place by edit.replaceEdit(lastEdit).
                    edits.set(edits.size() - 1, new ShadowEntry(edit, collected, true));
                    cursor = edits.size();
                    trimForLimit(limit);
                    return;
                }
            }
            edits.add(new ShadowEntry(edit, collected, !Boolean.FALSE.equals(incomingAlive)));
            cursor = edits.size();
            trimForLimit(limit);
        }

        void onUndo(final int limit, final boolean pruneDead) {
            pruneExpiredIfNeeded();
            if (pruneDead) {
                pruneDeadPreviouslyAliveEntries();
            }
            trimForLimit(limit);
            cursor = computeStepUndo(cursor);
        }

        void onRedo(final int limit, final boolean pruneDead) {
            pruneExpiredIfNeeded();
            if (pruneDead) {
                pruneDeadPreviouslyAliveEntries();
            }
            trimForLimit(limit);
            cursor = computeStepRedo(cursor);
        }

        int onUndoOrRedo(
                final int limit,
                final boolean canUndo,
                final boolean canRedo,
                final String undoPresentationName,
                final String redoPresentationName,
                final boolean pruneDead) {
            pruneExpiredIfNeeded();
            if (pruneDead) {
                pruneDeadPreviouslyAliveEntries();
            }
            trimForLimit(limit);
            final int previousCursor = cursor;
            final int candidateCursor = cursor >= edits.size() ? computeStepUndo(cursor) : computeStepRedo(cursor);
            final int reconciled = reconcileCursorWithManagerState(
                    candidateCursor, canUndo, canRedo, undoPresentationName, redoPresentationName);
            cursor = reconciled;
            return cursor - previousCursor;
        }

        void onDiscardAll() {
            edits.clear();
            cursor = 0;
            while (collected.poll() != null) {
                // Drain stale reference notifications after discard.
            }
        }

        ShadowSummary summary(final boolean canUndo, final boolean canRedo, final int limit, final boolean pruneDead) {
            pruneExpiredIfNeeded();
            if (pruneDead) {
                pruneDeadPreviouslyAliveEntries();
            }
            trimForLimit(limit);
            final int size = edits.size();
            final int pos = reconcilePosition(cursor, canUndo, canRedo);
            cursor = pos;
            final Object tip = pos > 0 && pos <= size ? edits.get(pos - 1).get() : null;
            return new ShadowSummary(size, pos, tip);
        }

        ShadowSnapshot snapshot(
                final boolean canUndo, final boolean canRedo, final int limit, final boolean pruneDead) {
            while (collected.poll() != null) {
                // Drain queued notifications before compacting live references.
            }
            pruneExpired();
            if (pruneDead) {
                pruneDeadPreviouslyAliveEntries();
            }
            trimForLimit(limit);
            final List<Object> live = new ArrayList<>(edits.size());
            for (final ShadowEntry ref : edits) {
                final Object edit = ref.get();
                if (edit != null) {
                    live.add(edit);
                }
            }
            final int pos = reconcileLivePosition(live, cursor, canUndo, canRedo);
            cursor = pos;
            return new ShadowSnapshot(List.copyOf(live), pos);
        }

        private int computeStepUndo(final int currentCursor) {
            final int target = findSignificantIndexBefore(Math.min(currentCursor, edits.size()));
            return target >= 0 ? target : currentCursor;
        }

        private int computeStepRedo(final int currentCursor) {
            final int target = findSignificantIndexAtOrAfter(Math.max(0, currentCursor));
            return target >= 0 ? target + 1 : currentCursor;
        }

        private void trimForLimit(final int limit) {
            if (limit == 0) {
                onDiscardAll();
                return;
            }
            if (limit < 0) {
                if (edits.size() > MAX_UNBOUNDED_SHADOW_EDITS) {
                    final int removeCount = edits.size() - MAX_UNBOUNDED_SHADOW_EDITS;
                    edits.subList(0, removeCount).clear();
                    cursor = Math.max(0, cursor - removeCount);
                }
                return;
            }
            final int size = edits.size();
            if (size <= limit) {
                return;
            }
            final int halfLimit = limit / 2;
            int keepFrom = cursor - 1 - halfLimit;
            int keepTo = cursor - 1 + halfLimit;
            if (keepTo - keepFrom + 1 > limit) {
                keepFrom++;
            }
            if (keepFrom < 0) {
                keepTo -= keepFrom;
                keepFrom = 0;
            }
            if (keepTo >= size) {
                final int delta = size - keepTo - 1;
                keepTo += delta;
                keepFrom += delta;
            }
            if (keepTo + 1 < size) {
                edits.subList(keepTo + 1, size).clear();
            }
            if (keepFrom > 0) {
                edits.subList(0, keepFrom).clear();
                cursor = Math.max(0, cursor - keepFrom);
            }
            cursor = Math.min(cursor, edits.size());
        }

        private int reconcileCursorWithManagerState(
                final int candidateCursor,
                final boolean canUndo,
                final boolean canRedo,
                final String undoPresentationName,
                final String redoPresentationName) {
            final int size = edits.size();
            if (size == 0) {
                return 0;
            }
            final int clamped = Math.max(0, Math.min(candidateCursor, size));
            if (matchesSinglePosition(clamped, canUndo, canRedo, undoPresentationName, redoPresentationName)) {
                return clamped;
            }
            final ReconciliationIndex index = new ReconciliationIndex(edits);
            final int closestMatch = findClosestMatchingPosition(
                    index, clamped, canUndo, canRedo, undoPresentationName, redoPresentationName);
            if (closestMatch >= 0) {
                return closestMatch;
            }
            return reconcilePosition(clamped, canUndo, canRedo);
        }

        private boolean matchesSinglePosition(
                final int pos,
                final boolean canUndo,
                final boolean canRedo,
                final String undoPresentationName,
                final String redoPresentationName) {
            final int undoIndex = findSignificantIndexBefore(pos);
            final int redoIndex = findSignificantIndexAtOrAfter(pos);
            if ((undoIndex >= 0) != canUndo || (redoIndex >= 0) != canRedo) {
                return false;
            }
            if (canUndo && undoPresentationName != null) {
                final Object undoTarget = edits.get(undoIndex).get();
                if (undoTarget instanceof UndoableEdit undoEdit) {
                    final String editUndoName = safeEditUndoPresentationName(undoEdit);
                    if (editUndoName != null && !undoPresentationName.equals(editUndoName)) {
                        return false;
                    }
                }
            }
            if (canRedo && redoPresentationName != null) {
                final Object redoTarget = edits.get(redoIndex).get();
                if (redoTarget instanceof UndoableEdit redoEdit) {
                    final String editRedoName = safeEditRedoPresentationName(redoEdit);
                    if (editRedoName != null && !redoPresentationName.equals(editRedoName)) {
                        return false;
                    }
                }
            }
            return true;
        }

        private int findClosestMatchingPosition(
                final ReconciliationIndex index,
                final int preferred,
                final boolean canUndo,
                final boolean canRedo,
                final String undoPresentationName,
                final String redoPresentationName) {
            final int size = edits.size();
            for (int delta = 1; delta <= size; delta++) {
                final int lower = preferred - delta;
                if (lower >= 0 && index.matches(lower, canUndo, canRedo, undoPresentationName, redoPresentationName)) {
                    return lower;
                }
                final int upper = preferred + delta;
                if (upper <= size
                        && index.matches(upper, canUndo, canRedo, undoPresentationName, redoPresentationName)) {
                    return upper;
                }
            }
            return -1;
        }

        private int reconcilePosition(final int currentCursor, final boolean canUndo, final boolean canRedo) {
            final int size = edits.size();
            if (size == 0) {
                return 0;
            }
            final int pos = Math.max(0, Math.min(currentCursor, size));
            if (!canUndo) {
                return findSignificantIndexBefore(pos) < 0 ? pos : 0;
            }
            if (!canRedo) {
                return findSignificantIndexAtOrAfter(pos) < 0 ? pos : size;
            }
            if (findSignificantIndexBefore(pos) < 0) {
                final int firstSignificant = findSignificantIndexAtOrAfter(0);
                return firstSignificant >= 0 ? firstSignificant + 1 : pos;
            }
            if (findSignificantIndexAtOrAfter(pos) < 0) {
                final int lastSignificant = findSignificantIndexBefore(size);
                return lastSignificant >= 0 ? lastSignificant : pos;
            }
            return pos;
        }

        private static int reconcileLivePosition(
                final List<Object> live, final int currentCursor, final boolean canUndo, final boolean canRedo) {
            final int size = live.size();
            if (size == 0) {
                return 0;
            }
            final int pos = Math.max(0, Math.min(currentCursor, size));
            if (!canUndo) {
                return findLiveSignificantIndexBefore(live, pos) < 0 ? pos : 0;
            }
            if (!canRedo) {
                return findLiveSignificantIndexAtOrAfter(live, pos) < 0 ? pos : size;
            }
            if (findLiveSignificantIndexBefore(live, pos) < 0) {
                final int firstSignificant = findLiveSignificantIndexAtOrAfter(live, 0);
                return firstSignificant >= 0 ? firstSignificant + 1 : pos;
            }
            if (findLiveSignificantIndexAtOrAfter(live, pos) < 0) {
                final int lastSignificant = findLiveSignificantIndexBefore(live, size);
                return lastSignificant >= 0 ? lastSignificant : pos;
            }
            return pos;
        }

        private int findSignificantIndexBefore(final int position) {
            for (int i = Math.min(position, edits.size()) - 1; i >= 0; i--) {
                final Object candidate = edits.get(i).get();
                if (candidate != null && isSignificantEdit(candidate)) {
                    return i;
                }
            }
            return -1;
        }

        private int findSignificantIndexAtOrAfter(final int position) {
            final int size = edits.size();
            for (int i = Math.max(0, position); i < size; i++) {
                final Object candidate = edits.get(i).get();
                if (candidate != null && isSignificantEdit(candidate)) {
                    return i;
                }
            }
            return -1;
        }

        private static int findLiveSignificantIndexBefore(final List<Object> live, final int position) {
            for (int i = Math.min(position, live.size()) - 1; i >= 0; i--) {
                if (isSignificantEdit(live.get(i))) {
                    return i;
                }
            }
            return -1;
        }

        private static int findLiveSignificantIndexAtOrAfter(final List<Object> live, final int position) {
            final int size = live.size();
            for (int i = Math.max(0, position); i < size; i++) {
                if (isSignificantEdit(live.get(i))) {
                    return i;
                }
            }
            return -1;
        }

        private static Boolean resolveIncomingAlive(final Object edit, final SwingUndoBridge.EventState eventState) {
            if (eventState != null) {
                return eventState.editAlive();
            }
            return edit instanceof UndoableEdit incoming ? safeIsAlive(incoming) : null;
        }

        private static Boolean resolveTailAlive(final UndoableEdit tail, final SwingUndoBridge.EventState eventState) {
            if (eventState != null && eventState.peer() == tail) {
                return eventState.peerAlive();
            }
            return safeIsAlive(tail);
        }

        private static Boolean safeIsAlive(final UndoableEdit edit) {
            try {
                return Boolean.valueOf(edit.canUndo() || edit.canRedo());
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }

        private static String safeEditUndoPresentationName(final UndoableEdit edit) {
            try {
                return edit.getUndoPresentationName();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }

        private static String safeEditRedoPresentationName(final UndoableEdit edit) {
            try {
                return edit.getRedoPresentationName();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }

        private static boolean isSignificantEdit(final Object edit) {
            if (!(edit instanceof UndoableEdit undoableEdit)) {
                return true;
            }
            try {
                return undoableEdit.isSignificant();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return true;
            }
        }

        private void pruneDeadPreviouslyAliveEntries() {
            int removedBeforeCursor = 0;
            final Iterator<ShadowEntry> iterator = edits.iterator();
            int index = 0;
            while (iterator.hasNext()) {
                final ShadowEntry entry = iterator.next();
                final Object edit = entry.get();
                if (edit == null
                        || (entry.pruneIfDead
                                && edit instanceof UndoableEdit undoableEdit
                                && Boolean.FALSE.equals(safeIsAlive(undoableEdit)))) {
                    iterator.remove();
                    if (index < cursor) {
                        removedBeforeCursor++;
                    }
                }
                index++;
            }
            cursor = Math.max(0, Math.min(cursor - removedBeforeCursor, edits.size()));
        }

        private void pruneExpiredIfNeeded() {
            if (collected.poll() == null) {
                return;
            }
            while (collected.poll() != null) {
                // Drain all queued notifications before a single compaction pass.
            }
            pruneExpired();
        }

        private void pruneExpired() {
            int removedBeforeCursor = 0;
            final Iterator<ShadowEntry> iterator = edits.iterator();
            int index = 0;
            while (iterator.hasNext()) {
                if (iterator.next().get() == null) {
                    iterator.remove();
                    if (index < cursor) {
                        removedBeforeCursor++;
                    }
                }
                index++;
            }
            cursor = Math.max(0, Math.min(cursor - removedBeforeCursor, edits.size()));
        }
    }

    private static final class TrackedSwingManager {
        private long revisionGeneration = -1;
        private long revision;
        private HistorySnapshot lastSnapshot;
        private boolean dirty = true;
        private WeakReference<VerifiedMemberResolver> lastResolver = new WeakReference<>(null);
        private WeakReference<Object> lastTip = new WeakReference<>(null);
        private ShadowUndoStack shadowStack;
        private DecodedDetailMemo decodedDetails;

        private ShadowUndoStack shadowStack() {
            if (shadowStack == null) {
                shadowStack = new ShadowUndoStack();
            }
            return shadowStack;
        }

        private DecodedDetailMemo decodedDetails() {
            if (decodedDetails == null) {
                decodedDetails = new DecodedDetailMemo();
            }
            return decodedDetails;
        }
    }

    private static final class BindingIdentity extends WeakReference<Object> {
        private final String id;

        private BindingIdentity(final Object referent, final ReferenceQueue<Object> queue, final String id) {
            super(referent, queue);
            this.id = id;
        }

        private String id() {
            return id;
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
