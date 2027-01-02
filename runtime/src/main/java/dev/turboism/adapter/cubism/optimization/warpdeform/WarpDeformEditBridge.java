package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeCompiledAccessors;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformBridgePreference;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformSlotPublication;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Thin composition bridge coordinating {@link EditSubtreeBridge}, {@link EditOverlayBridge}, and
 * {@link BezierGridBridge} behind shared lifecycle, active-flag, and telemetry slots.
 *
 * <p>Each concern owns its own {@link System#getProperties()} callback slots, state, and kill switch.
 * This facade installs and withdraws all three bridges atomically for {@code VerifiedWarpDeformEditAccelerationInstaller}.</p>
 */
public final class WarpDeformEditBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived startup preference for all three bridges. */
    public static final String ENABLE_PROPERTY = WarpDeformEditTarget.ENABLE_PROPERTY;

    /** Shared {@link AtomicBoolean} slot gating inline bytecode loops when the weave is active. */
    public static final String ACTIVE_PROPERTY = "turboism.warp-deform-edit.active";

    /** Diagnostic counter snapshot slot ({@code Supplier<Map<String, Long>>}). */
    public static final String STATS_PROPERTY = "turboism.warp-deform-edit.stats";

    private static final String SLOT_PREFIX = "warp deform edit";
    private static final String ALREADY_INSTALLED_MESSAGE = "warp deform edit bridge already installed";
    private static final String STAT_ACTIVE = "active";
    private static final String STAT_FAILURES = "failures";

    private static final WarpDeformBridgePreference PREFERENCE = new WarpDeformBridgePreference(ENABLE_PROPERTY, null);

    private final EditSubtreeBridge subtreeBridge;
    private final EditOverlayBridge overlayBridge;
    private final BezierGridBridge bezierGridBridge;
    private final Consumer<ProjectFileOperationResult> projectFileCloseListener = this::onProjectFileCompleted;
    private final Runnable preferenceListener = this::isOperational;
    private final Set<String> openContentIds = ConcurrentHashMap.newKeySet();

    private ProjectFileLifecycleCoordinator projectFileLifecycle;
    private boolean closeListenerRegistered;
    private volatile boolean preferenceEnabled;
    private volatile long lastObservedPrefEpoch = -1L;
    private final AtomicBoolean active = new AtomicBoolean();
    private final AtomicBoolean activeSlot = new AtomicBoolean();
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private final Map<String, Object> publishedSlots;
    private Properties installedProperties;

    /**
     * Sets the default enable state across all three concern bridges when explicit properties are unset.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        EditSubtreeBridge.setConfiguredDefault(enabled);
        EditOverlayBridge.setConfiguredDefault(enabled);
        BezierGridBridge.setConfiguredDefault(enabled);
        PREFERENCE.setConfiguredDefault(enabled);
    }

    /**
     * Returns whether this optimization is enabled by explicit property or configured default.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        return PREFERENCE.isEnabled();
    }

    /**
     * Resolves all reviewed host members on {@code loader} and composes the three concern bridges.
     *
     * @param loader admitted Cubism host class loader
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(final ClassLoader loader) throws ReflectiveOperationException {
        this(loader, null);
    }

    /**
     * Resolves all reviewed host members on {@code loader}, composes the three concern bridges, and
     * optionally binds document-close cache eviction to {@code projectFileLifecycle}.
     *
     * @param loader admitted Cubism host class loader
     * @param projectFileLifecycle optional project-file lifecycle coordinator for document-close eviction
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(final ClassLoader loader, final ProjectFileLifecycleCoordinator projectFileLifecycle)
            throws ReflectiveOperationException {
        this(loader, projectFileLifecycle, () -> false);
    }

    /**
     * Resolves all reviewed host members on {@code loader}, composes the three concern bridges,
     * optionally binds document-close cache eviction, and wires topology-hook readiness.
     *
     * @param loader admitted Cubism host class loader
     * @param projectFileLifecycle optional project-file lifecycle coordinator for document-close eviction
     * @param topologyEpochGatingReady supplier reporting whether all topology mutation hooks are woven
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(
            final ClassLoader loader,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final BooleanSupplier topologyEpochGatingReady)
            throws ReflectiveOperationException {
        this(loader, projectFileLifecycle, topologyEpochGatingReady, () -> false);
    }

    /**
     * Resolves all reviewed host members on {@code loader}, composes the three concern bridges,
     * optionally binds document-close cache eviction, and wires topology and deformer hook readiness.
     *
     * @param loader admitted Cubism host class loader
     * @param projectFileLifecycle optional project-file lifecycle coordinator for document-close eviction
     * @param topologyEpochGatingReady supplier reporting whether all topology mutation hooks are woven
     * @param deformerEpochGatingReady supplier reporting whether all deformer local epoch hooks are woven
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(
            final ClassLoader loader,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final BooleanSupplier topologyEpochGatingReady,
            final BooleanSupplier deformerEpochGatingReady)
            throws ReflectiveOperationException {
        this(loader, projectFileLifecycle, topologyEpochGatingReady, deformerEpochGatingReady, () -> false);
    }

    /**
     * Resolves all reviewed host members on {@code loader}, composes the three concern bridges,
     * optionally binds document-close cache eviction, and wires topology, deformer, and glue hook readiness.
     *
     * @param loader admitted Cubism host class loader
     * @param projectFileLifecycle optional project-file lifecycle coordinator for document-close eviction
     * @param topologyEpochGatingReady supplier reporting whether all topology mutation hooks are woven
     * @param deformerEpochGatingReady supplier reporting whether all deformer local epoch hooks are woven
     * @param glueEpochGatingReady supplier reporting whether all glue local epoch hooks are woven
     * @throws ReflectiveOperationException when any required host class, field, or method is missing
     */
    public WarpDeformEditBridge(
            final ClassLoader loader,
            final ProjectFileLifecycleCoordinator projectFileLifecycle,
            final BooleanSupplier topologyEpochGatingReady,
            final BooleanSupplier deformerEpochGatingReady,
            final BooleanSupplier glueEpochGatingReady)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        final EditSubtreeHandles sharedHandles = EditSubtreeCompiledAccessors.resolveHandles(loader);
        final EditSubtreeBridge subtree = EditSubtreeBridge.create(
                loader, sharedHandles, topologyEpochGatingReady, deformerEpochGatingReady, glueEpochGatingReady);
        try {
            this.subtreeBridge = subtree;
            this.overlayBridge = new EditOverlayBridge(
                    loader, sharedHandles, subtree::latestCacheSnapshot, subtree::recordFullArrayHash);
            this.bezierGridBridge = new BezierGridBridge(loader);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            subtree.close();
            if (failure instanceof ReflectiveOperationException reflective) {
                throw reflective;
            }
            throw new ReflectiveOperationException("Failed composing warp deform edit bridges", failure);
        }
        this.projectFileLifecycle = projectFileLifecycle;
        refreshPreferenceEnabled();
        this.publishedSlots = buildComposedSlotMap();
    }

    WarpDeformEditBridge(
            final EditSubtreeBridge subtreeBridge,
            final EditOverlayBridge overlayBridge,
            final BezierGridBridge bezierGridBridge,
            final ProjectFileLifecycleCoordinator projectFileLifecycle) {
        this.subtreeBridge = Objects.requireNonNull(subtreeBridge, "subtreeBridge");
        this.overlayBridge = Objects.requireNonNull(overlayBridge, "overlayBridge");
        this.bezierGridBridge = bezierGridBridge;
        this.projectFileLifecycle = projectFileLifecycle;
        refreshPreferenceEnabled();
        this.publishedSlots = buildComposedSlotMap();
    }

    /**
     * Attaches a project-file lifecycle coordinator for document-close cache eviction.
     *
     * <p>Safe to call before or after {@link #install()}. Passing {@code null} is a no-op so
     * headless or unit-test launches without a lifecycle coordinator continue to rely on weak
     * references and {@link #close()}.</p>
     *
     * @param lifecycle project-file lifecycle coordinator, or {@code null} when unavailable
     */
    public synchronized void attachProjectFileLifecycle(final ProjectFileLifecycleCoordinator lifecycle) {
        if (lifecycle == null || lifecycle == this.projectFileLifecycle) {
            return;
        }
        unregisterCloseListenerLocked();
        this.projectFileLifecycle = lifecycle;
        if (active.get()) {
            registerCloseListenerLocked();
        }
    }

    /** Atomically publishes shared and per-concern callback slots into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(ALREADY_INSTALLED_MESSAGE);
        }
        installedProperties = WarpDeformSlotPublication.publish(publishedSlots, SLOT_PREFIX);
        boolean activated = false;
        try {
            refreshPreferenceEnabled();
            activeSlot.set(preferenceEnabled);
            subtreeBridge.activate();
            overlayBridge.activate();
            if (bezierGridBridge != null) {
                bezierGridBridge.activate();
            }
            registerCloseListenerLocked();
            active.set(true);
            PREFERENCE.register(preferenceListener);
            activated = true;
        } finally {
            if (!activated) {
                PREFERENCE.unregister(preferenceListener);
                active.set(false);
                unregisterCloseListenerLocked();
                subtreeBridge.deactivate();
                overlayBridge.deactivate();
                if (bezierGridBridge != null) {
                    bezierGridBridge.deactivate();
                }
                activeSlot.set(false);
                WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
                installedProperties = null;
            }
        }
    }

    @Override
    public synchronized void close() {
        PREFERENCE.unregister(preferenceListener);
        activeSlot.set(false);
        unregisterCloseListenerLocked();
        openContentIds.clear();
        subtreeBridge.deactivate();
        overlayBridge.deactivate();
        if (bezierGridBridge != null) {
            bezierGridBridge.deactivate();
        }
        if (!active.compareAndSet(true, false)) {
            closeChildren();
            return;
        }
        WarpDeformSlotPublication.withdraw(installedProperties, publishedSlots);
        installedProperties = null;
        closeChildren();
    }

    /**
     * Returns immutable telemetry counters aggregated across all three concern bridges.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        final Map<String, Long> counters = new LinkedHashMap<>();
        counters.put(STAT_ACTIVE, isOperational() ? 1L : 0L);
        if (bezierGridBridge != null) {
            bezierGridBridge.appendCoreSnapshot(counters);
        }
        overlayBridge.appendDrawSnapshot(counters);
        subtreeBridge.appendSnapshot(counters);
        overlayBridge.appendOverlayElisionSnapshot(counters);
        overlayBridge.appendSelectionElisionSnapshot(counters);
        if (bezierGridBridge != null) {
            bezierGridBridge.appendExtensionSnapshot(counters);
        }
        final long totalFailures = subtreeBridge.failureCount()
                + overlayBridge.failureCount()
                + (bezierGridBridge == null ? 0L : bezierGridBridge.failureCount());
        counters.put(STAT_FAILURES, totalFailures);
        return Map.copyOf(counters);
    }

    boolean hasKeyformOps() {
        return subtreeBridge.hasKeyformOps();
    }

    EditSubtreeBridge subtreeBridge() {
        return subtreeBridge;
    }

    void setTopologyEpochGatingReady(final boolean ready) {
        subtreeBridge.setTopologyEpochGatingReady(ready);
    }

    void setDeformerEpochGatingReady(final boolean ready) {
        subtreeBridge.setDeformerEpochGatingReady(ready);
    }

    EditOverlayBridge overlayBridge() {
        return overlayBridge;
    }

    BezierGridBridge bezierGridBridge() {
        return bezierGridBridge;
    }

    void clearCaches() {
        subtreeBridge.clearCaches();
        overlayBridge.clearCaches();
    }

    private void onProjectFileCompleted(final ProjectFileOperationResult result) {
        if (result == null || !result.succeeded()) {
            return;
        }
        final ProjectFileOperationType operation = result.request().operation();
        final String contentId = result.content()
                .map(ProjectContentSnapshot::contentId)
                .orElse(result.request().contentId().orElse(null));
        if (operation == ProjectFileOperationType.CLOSE) {
            if (contentId != null) {
                openContentIds.remove(contentId);
            }
            clearCaches();
        } else if (operation == ProjectFileOperationType.OPEN) {
            final boolean alreadyOpen = contentId != null && !openContentIds.add(contentId);
            if (alreadyOpen || result.request().contentId().isPresent()) {
                clearCaches();
            }
        } else if (operation == ProjectFileOperationType.CREATE && contentId != null) {
            openContentIds.add(contentId);
        }
    }

    private void registerCloseListenerLocked() {
        if (projectFileLifecycle != null && !closeListenerRegistered) {
            projectFileLifecycle.registerCompletionListener(projectFileCloseListener);
            closeListenerRegistered = true;
        }
    }

    private void unregisterCloseListenerLocked() {
        if (closeListenerRegistered && projectFileLifecycle != null) {
            projectFileLifecycle.unregisterCompletionListener(projectFileCloseListener);
            closeListenerRegistered = false;
        }
    }

    private void closeChildren() {
        subtreeBridge.close();
        overlayBridge.close();
        if (bezierGridBridge != null) {
            bezierGridBridge.close();
        }
    }

    private void refreshPreferenceEnabled() {
        lastObservedPrefEpoch = PREFERENCE.epoch();
        preferenceEnabled = PREFERENCE.isEnabled();
    }

    private boolean isOperational() {
        if (lastObservedPrefEpoch != PREFERENCE.epoch()) {
            refreshPreferenceEnabled();
        }
        final boolean enabled = active.get() && preferenceEnabled;
        if (activeSlot.get() != enabled) {
            activeSlot.set(enabled);
        }
        return enabled;
    }

    private Map<String, Object> buildComposedSlotMap() {
        final Map<String, Object> slots = new LinkedHashMap<>();
        slots.put(ACTIVE_PROPERTY, activeSlot);
        if (bezierGridBridge != null) {
            slots.putAll(bezierGridBridge.slots());
        }
        slots.putAll(overlayBridge.slots());
        slots.putAll(subtreeBridge.slots());
        slots.put(STATS_PROPERTY, statistics);
        return Map.copyOf(slots);
    }
}
