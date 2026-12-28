package dev.turboism.adapter.cubism.optimization.paramrow;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Synchronizes Parameter Palette rows incrementally across unchanged parameters and elides
 * redundant Swing repaints and double-row layout scans.
 *
 * <p>The bridge owns one lifecycle: it resolves the reviewed host members, publishes three
 * {@link System#getProperties()} slots, keeps one pass state per palette controller and reports
 * diagnostic counters. Host access lives in {@link ParameterRowHostAccess}, the hashing in
 * {@link ParameterRowKeyformHasher}, the repaint and value decisions in
 * {@link ParameterRowVisualSync}, and one incremental pass in {@link ParameterRowPass}.</p>
 *
 * <p>Woven host bytecode reaches the bridge only through those slots, so the host never holds a
 * reference to this class: {@link #SELECTION_UPDATE_PROPERTY} gates a palette selection update,
 * {@link #INVALIDATE_PROPERTY} drops a controller's state after a structure rebuild, and
 * {@link #STATS_PROPERTY} exposes the counters. A pass that changed the host's selected objects
 * additionally fires {@link ParameterRowSelectionSignals}, which is how the session's selection
 * observer learns about a host selection change instead of polling for it.</p>
 */
public final class ParameterRowRepaintBridge implements AutoCloseable {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = ParameterRowRepaintTarget.ENABLE_PROPERTY;

    /** Property key for the {@code Predicate<Object[]>} incremental selection update callback. */
    public static final String SELECTION_UPDATE_PROPERTY = "turboism.param-row.update-selection";

    /** Property key for the {@code Consumer<Object>} structure invalidation callback. */
    public static final String INVALIDATE_PROPERTY = "turboism.param-row.invalidate";

    /** Property key exposing diagnostic counters. */
    public static final String STATS_PROPERTY = "turboism.param-row.stats";

    /** Property key for {@code (Object, Object, Object)boolean} morph-target key memoization. */
    public static final String MORPH_KEYS_PROPERTY = "turboism.param-row.morph-keys";

    /** Property key for {@code ()void} morph-target cache invalidation on structure/value edits. */
    public static final String MORPH_INVALIDATE_PROPERTY = "turboism.param-row.morph-invalidate";

    /** Property key for the {@link AtomicLong} epoch incremented on keyform grid/binding edits. */
    public static final String KEYFORM_GRID_EPOCH_PROPERTY = "turboism.param-row.keyform-grid-epoch";

    private static final int UPDATE_ARG_COUNT = 3;
    private static final int ARG_CONTROLLER_INDEX = 0;
    private static final int ARG_DOCUMENT_INDEX = 1;
    private static final int ARG_MODEL_INDEX = 2;

    private static final String STAT_INVOCATIONS = "invocations";
    private static final String STAT_BASELINE_PASSES = "baselinePasses";
    private static final String STAT_INCREMENTAL_PASSES = "incrementalPasses";
    private static final String STAT_KEYFORM_HASHED_PASSES = "keyformHashedPasses";
    private static final String STAT_KEYFORM_ELIDED_PASSES = "keyformElidedPasses";
    private static final String STAT_ELIDED_ROWS = "elidedRows";
    private static final String STAT_REPAINTED_ROWS = "repaintedRows";
    private static final String STAT_RESIZED_DOUBLES = "resizedDoubles";
    private static final String STAT_INVALIDATIONS = "invalidations";
    private static final String STAT_FAILURES = "failures";
    private static final String STAT_MORPH_CACHE_HITS = "morphCacheHits";
    private static final String STAT_MORPH_CACHE_MISSES = "morphCacheMisses";

    private static final String INSTALLED_TWICE_MESSAGE = "parameter row repaint bridge already installed";
    private static final String SLOTS_OCCUPIED_MESSAGE = "parameter row repaint bridge slots occupied";

    private static final AtomicReference<ParameterRowRepaintBridge> ACTIVE_BRIDGE = new AtomicReference<>();

    private final ParameterRowPass pass;
    private final MorphTargetKeyCache morphCache;
    private final AtomicLong keyformGridEpoch = new AtomicLong(1L);

    private final AtomicBoolean active = new AtomicBoolean();
    private final Object lock = new Object();
    private final Map<Object, ParameterRowPass.ControllerSnapshot> cache = new WeakHashMap<>();

    private final Predicate<Object[]> selectionCallback = this::updateSelection;
    private final Consumer<Object> invalidateCallback = this::invalidateController;
    private final MethodHandle morphKeysHandle;
    private final MethodHandle morphInvalidateHandle;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;

    private Properties installedProperties;

    private long invocations;
    private long baselinePasses;
    private long incrementalPasses;
    private long keyformHashedPasses;
    private long keyformElidedPasses;
    private long elidedRows;
    private long repaintedRows;
    private long resizedDoubles;
    private long invalidations;
    private long failures;

    /**
     * Resolves every reviewed host member of one admitted artifact.
     *
     * @param loader admitted host class loader
     * @param target reviewed version target descriptors
     * @throws ReflectiveOperationException when any reviewed member is unavailable
     */
    public ParameterRowRepaintBridge(final ClassLoader loader, final ParameterRowRepaintTarget target)
            throws ReflectiveOperationException {
        Objects.requireNonNull(loader, "loader");
        final ParameterRowHostAccess host =
                new ParameterRowHostAccess(loader, Objects.requireNonNull(target, "target"));
        morphCache = new MorphTargetKeyCache(loader, host);
        pass = new ParameterRowPass(
                host,
                new ParameterRowKeyformHasher(host),
                new ParameterRowVisualSync(host),
                ParameterRowRepaintBridge::readActiveKeyformGridEpoch,
                this::readActiveMorphEpoch);
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        morphKeysHandle = lookup.findVirtual(
                        ParameterRowRepaintBridge.class,
                        "populateMorphKeys",
                        MethodType.methodType(boolean.class, Object.class, Object.class, Object.class))
                .bindTo(this);
        morphInvalidateHandle = lookup.findVirtual(
                        ParameterRowRepaintBridge.class, "invalidateMorphCache", MethodType.methodType(void.class))
                .bindTo(this);
    }

    /** Publishes incremental selection and invalidation callbacks into {@link System#getProperties()}. */
    public synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException(INSTALLED_TWICE_MESSAGE);
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(SELECTION_UPDATE_PROPERTY)
                    || properties.containsKey(INVALIDATE_PROPERTY)
                    || properties.containsKey(MORPH_KEYS_PROPERTY)
                    || properties.containsKey(MORPH_INVALIDATE_PROPERTY)
                    || properties.containsKey(KEYFORM_GRID_EPOCH_PROPERTY)
                    || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException(SLOTS_OCCUPIED_MESSAGE);
            }
            HostSlotRegistry.put(properties, SELECTION_UPDATE_PROPERTY, selectionCallback);
            HostSlotRegistry.put(properties, INVALIDATE_PROPERTY, invalidateCallback);
            HostSlotRegistry.put(properties, MORPH_KEYS_PROPERTY, morphKeysHandle);
            HostSlotRegistry.put(properties, MORPH_INVALIDATE_PROPERTY, morphInvalidateHandle);
            HostSlotRegistry.put(properties, KEYFORM_GRID_EPOCH_PROPERTY, keyformGridEpoch);
            HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            installedProperties = properties;
            keyformGridEpoch.incrementAndGet();
            morphCache.clear();
            synchronized (lock) {
                cache.clear();
            }
            active.set(true);
            ACTIVE_BRIDGE.set(this);
        }
    }

    @Override
    public synchronized void close() {
        if (!active.compareAndSet(true, false)) {
            return;
        }
        ACTIVE_BRIDGE.compareAndSet(this, null);
        keyformGridEpoch.incrementAndGet();
        morphCache.clear();
        synchronized (lock) {
            cache.clear();
        }
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, SELECTION_UPDATE_PROPERTY, selectionCallback);
                HostSlotRegistry.remove(properties, INVALIDATE_PROPERTY, invalidateCallback);
                HostSlotRegistry.remove(properties, MORPH_KEYS_PROPERTY, morphKeysHandle);
                HostSlotRegistry.remove(properties, MORPH_INVALIDATE_PROPERTY, morphInvalidateHandle);
                HostSlotRegistry.remove(properties, KEYFORM_GRID_EPOCH_PROPERTY, keyformGridEpoch);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
        }
    }

    /**
     * Releases cached controller snapshots and morph-target key entries on the active bridge.
     *
     * <p>Called when a model document closes so a live Parameter Palette controller does not retain
     * closed model state until the next structure rebuild. Any remaining open model rebuilds its
     * snapshot cleanly on the next pass.</p>
     */
    public static void releaseRetainedState() {
        final ParameterRowRepaintBridge bridge = ACTIVE_BRIDGE.get();
        if (bridge != null) {
            bridge.clearRetainedState();
            ParameterRowSelectionSignals.fire();
        }
    }

    private void clearRetainedState() {
        synchronized (lock) {
            cache.clear();
            keyformGridEpoch.incrementAndGet();
            morphCache.clear();
        }
    }

    private static long readActiveKeyformGridEpoch() {
        final Object slot = HostSlotRegistry.get(KEYFORM_GRID_EPOCH_PROPERTY);
        return slot instanceof AtomicLong counter ? counter.get() : ParameterRowPass.UNAVAILABLE_EPOCH;
    }

    private long readActiveMorphEpoch() {
        final Object slot = HostSlotRegistry.get(MORPH_INVALIDATE_PROPERTY);
        return slot instanceof MethodHandle ? morphCache.morphEpoch() : ParameterRowPass.UNAVAILABLE_EPOCH;
    }

    /**
     * Returns an immutable snapshot of diagnostic counters.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        synchronized (lock) {
            return Map.ofEntries(
                    Map.entry(STAT_INVOCATIONS, invocations),
                    Map.entry(STAT_BASELINE_PASSES, baselinePasses),
                    Map.entry(STAT_INCREMENTAL_PASSES, incrementalPasses),
                    Map.entry(STAT_KEYFORM_HASHED_PASSES, keyformHashedPasses),
                    Map.entry(STAT_KEYFORM_ELIDED_PASSES, keyformElidedPasses),
                    Map.entry(STAT_ELIDED_ROWS, elidedRows),
                    Map.entry(STAT_REPAINTED_ROWS, repaintedRows),
                    Map.entry(STAT_RESIZED_DOUBLES, resizedDoubles),
                    Map.entry(STAT_INVALIDATIONS, invalidations),
                    Map.entry(STAT_FAILURES, failures),
                    Map.entry(STAT_MORPH_CACHE_HITS, morphCache.cacheHits()),
                    Map.entry(STAT_MORPH_CACHE_MISSES, morphCache.cacheMisses()));
        }
    }

    private boolean populateMorphKeys(final Object rowInfo, final Object model, final Object paramGuid) {
        if (!active.get()) {
            return false;
        }
        return morphCache.populateMorphKeys(rowInfo, model, paramGuid);
    }

    private void invalidateMorphCache() {
        if (active.get()) {
            morphCache.invalidate();
        }
    }

    private void invalidateController(final Object controller) {
        if (!active.get() || controller == null) {
            return;
        }
        synchronized (lock) {
            cache.remove(controller);
            invalidations++;
        }
    }

    private boolean updateSelection(final Object[] args) {
        if (!active.get() || args == null || args.length != UPDATE_ARG_COUNT) {
            return false;
        }
        final Object controller = args[ARG_CONTROLLER_INDEX];
        final Object doc = args[ARG_DOCUMENT_INDEX];
        final Object model = args[ARG_MODEL_INDEX];
        if (controller == null || doc == null || model == null) {
            ParameterRowSelectionSignals.fire();
            return false;
        }
        try {
            final ParameterRowPass.Outcome outcome;
            synchronized (lock) {
                invocations++;
                outcome = pass.run(controller, doc, model, cache.get(controller));
                if (outcome != null) {
                    cache.put(controller, outcome.snapshot());
                    record(outcome);
                }
            }
            if (outcome == null || outcome.selectionIdentityChanged()) {
                ParameterRowSelectionSignals.fire();
            }
            return outcome != null;
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            synchronized (lock) {
                failures++;
                cache.remove(controller);
            }
            ParameterRowSelectionSignals.fire();
            return false;
        }
    }

    private void record(final ParameterRowPass.Outcome outcome) {
        if (outcome.baseline()) {
            baselinePasses++;
        } else {
            incrementalPasses++;
        }
        if (outcome.keyformHashed()) {
            keyformHashedPasses++;
        } else {
            keyformElidedPasses++;
        }
        repaintedRows += outcome.repaintedRows();
        elidedRows += outcome.elidedRows();
        resizedDoubles += outcome.resizedDoubles();
    }
}
