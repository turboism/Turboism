package dev.turboism.adapter.cubism.optimization.lineupload;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.adapter.cubism.optimization.lineupload.LineRendererUploadSplitTarget.Dep;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the line-renderer dirty-buffer split.
 *
 * <p>The woven {@code updateMeshData()} entry consults the JDK
 * {@link Predicate} stored at {@link #PREDICATE_PROPERTY}. The predicate marks the
 * positions buffer unconditionally and marks the colors/indices buffers only when
 * their current arrays differ from the last marked arrays. A content comparison is
 * required because the host may mutate a previously assigned array in place.</p>
 *
 * <p>The consult runs on the single render thread, so it takes no lock: the observed
 * thread is held through a {@link WeakReference} and every ownership change, snapshot
 * drop and {@link #close()} synchronizes on the private cold-path monitor instead.
 * Colors and indices baselines travel together in one {@link RendererSnapshot}, so a
 * cache hit costs one identity probe of a {@link WeakIdentityMap} rather than two
 * {@code WeakHashMap} probes, and a changed array of unchanged length is copied over
 * the cached one instead of being cloned again.</p>
 *
 * <p>Snapshots are weak-keyed and bounded; an extraction failure, a thread change or
 * an over-budget array falls back to the native three-buffer mark. No host class is
 * referenced by the woven bytecode.</p>
 */
public final class LineRendererUploadSplitBridge implements AutoCloseable {

    /** Slot for the {@code Predicate<Object>} update consult. */
    public static final String PREDICATE_PROPERTY = "turboism.line-renderer-upload-split.predicate";
    /** Payload-free statistics slot. */
    public static final String STATS_PROPERTY = "turboism.line-renderer-upload-split.stats";

    private static final int MAX_ENTRIES = 16_384;
    private static final int MAX_COMPARE_ELEMENTS = 65_536;
    private static final float[] EMPTY_FLOATS = new float[0];
    private static final int[] EMPTY_INTS = new int[0];
    private static final WeakReference<Thread> NO_THREAD_REF = new WeakReference<>(null);

    private final MethodHandle positionsBuffer, colorsBuffer, indicesBuffer, colors, indices, dirty;
    private final WeakIdentityMap<Object, RendererSnapshot> snapshots = new WeakIdentityMap<>();
    private final Object stateLock = new Object();
    private final AtomicBoolean active = new AtomicBoolean();
    private final Predicate<Object> predicate = this::test;
    private final Supplier<Map<String, Long>> statistics = this::snapshot;
    private volatile WeakReference<Thread> observedThread = NO_THREAD_REF;
    private volatile long clearEpoch;
    private Properties installedProperties;

    private final LongAdder calls = new LongAdder(),
            colorMarks = new LongAdder(),
            indexMarks = new LongAdder(),
            colorSkips = new LongAdder(),
            indexSkips = new LongAdder(),
            oversize = new LongAdder(),
            failures = new LongAdder(),
            clears = new LongAdder(),
            colorElements = new LongAdder(),
            indexElements = new LongAdder();

    /**
     * Resolves the reviewed renderer and buffer members on the admitted loader.
     *
     * @throws ReflectiveOperationException when a reviewed member is absent
     */
    public LineRendererUploadSplitBridge(final ClassLoader loader) throws ReflectiveOperationException {
        final Class<?> renderer = HostHandles.load(loader, LineRendererUploadSplitTarget.OWNER);
        final Class<?> base = HostHandles.load(loader, LineRendererUploadSplitTarget.BUFFER_BASE_OWNER);
        positionsBuffer = reviewed(renderer, "getPositionsBuffer", MethodType.methodType(Object.class, Object.class));
        colorsBuffer = reviewed(renderer, "getColorsBuffer", MethodType.methodType(Object.class, Object.class));
        indicesBuffer = reviewed(renderer, "getIndicesBuffer", MethodType.methodType(Object.class, Object.class));
        colors = reviewed(renderer, "getColors", MethodType.methodType(float[].class, Object.class));
        indices = reviewed(renderer, "getIndices", MethodType.methodType(int[].class, Object.class));
        dirty = reviewed(
                base, LineRendererUploadSplitTarget.DIRTY_METHOD, MethodType.methodType(void.class, Object.class));
    }

    /**
     * Resolves one reviewed dependency by the exact descriptor its target table declares.
     *
     * <p>The table is the same one the verified installer attests against the official artifact, so the
     * bridge, the admission gate and the body check cannot disagree about which member is bound.</p>
     *
     * @throws NoSuchMethodException when the dependency is not in the reviewed table
     */
    private static MethodHandle reviewed(final Class<?> owner, final String name, final MethodType shape)
            throws ReflectiveOperationException {
        for (final Dep dep : LineRendererUploadSplitTarget.DEPENDENCIES) {
            if (dep.name().equals(name) && dep.owner().equals(owner.getName().replace('.', '/'))) {
                return HostHandles.virtual(owner, dep.name(), dep.descriptor(), shape);
            }
        }
        throw new NoSuchMethodException(owner.getName() + "." + name + " is not a reviewed dependency");
    }

    /** Occupies the predicate/statistics slots; refuses another installation. */
    public synchronized void install() {
        if (active.get()) throw new IllegalStateException("line-renderer upload split already installed");
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(PREDICATE_PROPERTY) || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException("line-renderer upload split slots occupied");
            }
            try {
                HostSlotRegistry.put(properties, PREDICATE_PROPERTY, predicate);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
                installedProperties = properties;
                active.set(true);
            } catch (RuntimeException | Error failure) {
                HostSlotRegistry.remove(properties, PREDICATE_PROPERTY, predicate);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
                throw failure;
            }
        }
    }

    /**
     * Decides whether the woven entry may return before the native three-buffer mark.
     *
     * <p>Runs on the observed render thread only, so no lock is taken: a steady-state hit reads the
     * epoch, performs one identity lookup and compares two arrays element by element. The consult
     * still answers {@code false} - and therefore runs the native path - whenever the renderer
     * identity, the owning thread, an array length or an extraction is unusable.</p>
     */
    private boolean test(final Object renderer) {
        if (!active.get()) return false;
        calls.increment();
        try {
            if (renderer == null) {
                failures.increment();
                return false;
            }
            final Thread current = Thread.currentThread();
            final WeakReference<Thread> ownerRef = observedThread;
            if (ownerRef.get() != current && !claimOrSwitchThread(current)) return false;

            final Object positions = (Object) positionsBuffer.invokeExact(renderer);
            if (positions == null) {
                failures.increment();
                return false;
            }
            dirty.invokeExact(positions);

            // The epoch is read before the lookup so a concurrent clear between the two turns the
            // writes below into no-ops instead of resurrecting a baseline that was just dropped.
            final long epoch = clearEpoch;
            final RendererSnapshot cached = snapshots.get(renderer);
            final RendererSnapshot snapshot = cached != null ? cached : new RendererSnapshot();

            float[] currentColors = (float[]) colors.invokeExact(renderer);
            currentColors = currentColors == null ? EMPTY_FLOATS : currentColors;
            if (currentColors.length > MAX_COMPARE_ELEMENTS) {
                oversize.increment();
                snapshot.colors = null;
                markColors(renderer);
            } else if (currentColors.length == 0 && snapshot.colors == null) {
                // Empty attribute data is never uploaded by the host renderer; record the
                // empty baseline but do not dirty a buffer that cannot be consumed.
                snapshot.colors = EMPTY_FLOATS;
                colorSkips.increment();
            } else if (snapshot.colors == null || !Arrays.equals(snapshot.colors, currentColors)) {
                snapshot.colors = retainColors(snapshot.colors, currentColors);
                markColors(renderer);
                colorMarks.increment();
                colorElements.add(currentColors.length);
            } else {
                colorSkips.increment();
            }

            int[] currentIndices = (int[]) indices.invokeExact(renderer);
            currentIndices = currentIndices == null ? EMPTY_INTS : currentIndices;
            if (currentIndices.length > MAX_COMPARE_ELEMENTS) {
                oversize.increment();
                snapshot.indices = null;
                markIndices(renderer);
            } else if (currentIndices.length == 0 && snapshot.indices == null) {
                snapshot.indices = EMPTY_INTS;
                indexSkips.increment();
            } else if (snapshot.indices == null || !Arrays.equals(snapshot.indices, currentIndices)) {
                snapshot.indices = retainIndices(snapshot.indices, currentIndices);
                markIndices(renderer);
                indexMarks.increment();
                indexElements.add(currentIndices.length);
            } else {
                indexSkips.increment();
            }

            if (snapshot.colors == null && snapshot.indices == null) {
                // Both buffers are over budget: nothing may be remembered for this renderer, so a
                // later shrink compares against no baseline and uploads instead of skipping.
                if (cached != null) snapshots.remove(renderer);
            } else if (cached == null && epoch == clearEpoch) {
                snapshots.put(renderer, snapshot);
                // Counting is deferred to the cold insert path instead of every cache hit; the
                // monotonic epoch is bumped under the state monitor so one bump can never be lost.
                if (snapshots.size() > MAX_ENTRIES) {
                    clears.increment();
                    synchronized (stateLock) {
                        clearSnapshots();
                    }
                }
            }
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            failures.increment();
            snapshots.remove(renderer);
            return false;
        }
    }

    /**
     * Binds the first observed thread, or reports a thread change as a refused consult.
     *
     * <p>Cold path: the render thread claims ownership once and every later hit reads the
     * {@link WeakReference} without entering this monitor.</p>
     */
    private boolean claimOrSwitchThread(final Thread current) {
        synchronized (stateLock) {
            final WeakReference<Thread> ownerRef = observedThread;
            if (ownerRef.get() == current) return true;
            observedThread = new WeakReference<>(current);
            if (ownerRef == NO_THREAD_REF) return true;
            clears.increment();
            clearSnapshots();
            return false;
        }
    }

    /** Copies {@code current} over {@code cached} when the length is unchanged; never clones twice. */
    private static float[] retainColors(final float[] cached, final float[] current) {
        if (cached != null && cached.length == current.length && current.length != 0) {
            System.arraycopy(current, 0, cached, 0, current.length);
            return cached;
        }
        return current.length == 0 ? EMPTY_FLOATS : current.clone();
    }

    /** Copies {@code current} over {@code cached} when the length is unchanged; never clones twice. */
    private static int[] retainIndices(final int[] cached, final int[] current) {
        if (cached != null && cached.length == current.length && current.length != 0) {
            System.arraycopy(current, 0, cached, 0, current.length);
            return cached;
        }
        return current.length == 0 ? EMPTY_INTS : current.clone();
    }

    private void markColors(final Object renderer) throws Throwable {
        final Object buffer = (Object) colorsBuffer.invokeExact(renderer);
        if (buffer == null) throw new IllegalStateException("colors buffer absent");
        dirty.invokeExact(buffer);
    }

    private void markIndices(final Object renderer) throws Throwable {
        final Object buffer = (Object) indicesBuffer.invokeExact(renderer);
        if (buffer == null) throw new IllegalStateException("indices buffer absent");
        dirty.invokeExact(buffer);
    }

    /** Invalidates in-flight consults before dropping every baseline. */
    private void clearSnapshots() {
        clearEpoch++;
        snapshots.clear();
    }

    /**
     * Work counters for diagnostics; no host object is retained.
     *
     * <p>Every key the pre-merge bridge reported is still present. The colors and indices baselines
     * now share one table, so {@code colorEntries} and {@code indexEntries} both answer that table's
     * live entry count.</p>
     */
    public Map<String, Long> snapshot() {
        final Map<String, Long> map = new LinkedHashMap<>();
        map.put("active", active.get() ? 1L : 0L);
        map.put("calls", calls.sum());
        map.put("colorMarks", colorMarks.sum());
        map.put("indexMarks", indexMarks.sum());
        map.put("colorSkips", colorSkips.sum());
        map.put("colorElements", colorElements.sum());
        map.put("indexSkips", indexSkips.sum());
        map.put("indexElements", indexElements.sum());
        map.put("oversize", oversize.sum());
        map.put("failures", failures.sum());
        map.put("clears", clears.sum());
        final long entries = snapshots.size();
        map.put("colorEntries", entries);
        map.put("indexEntries", entries);
        return map;
    }

    /** Removes owned slots and drops every snapshot. */
    @Override
    public synchronized void close() {
        active.set(false);
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, PREDICATE_PROPERTY, predicate);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
            }
        }
        synchronized (stateLock) {
            observedThread = NO_THREAD_REF;
            clearSnapshots();
        }
    }

    /** Content baselines of one renderer; a {@code null} array means that buffer has no baseline. */
    private static final class RendererSnapshot {
        private float[] colors;
        private int[] indices;
    }
}
