package dev.turboism.adapter.cubism.optimization.modelopen.xml;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.File;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Per-document coordinator for deferred parallel {@code float[]} parsing and scoped on-demand
 * dependency awaiting during streaming XML deserialization.
 *
 * <p>Tracks each deferred batch by monotonic sequence and {@link Future}, propagates pending batch
 * dependencies across assigned properties and containers via {@link IdentityHashMap}, and clears
 * completed batch entries immediately to avoid object retention.</p>
 */
public final class DeferredFloatBatchCoordinator {

    /** Minimum float-array length eligible for deferred parallel parsing. */
    public static final int PARALLEL_FLOAT_MIN_COUNT = 64;

    private static final int FLOAT_BATCH_MAX_ARRAYS = 16;
    private static final int FLOAT_BATCH_TARGET_FLOATS = 2_048;
    private static final int MIN_FLOAT_POOL_THREADS = 2;
    private static final int MAX_FLOAT_POOL_THREADS = 4;
    private static final int FLOAT_POOL_QUEUE_CAPACITY = 2_048;
    private static final String FLOAT_POOL_THREAD_NAME = "turboism-xml-float-parse";

    private static volatile ExecutorService floatParsePool;

    private final FloatSliceParser sliceParser;
    private final Predicate<Throwable> isAbortException;
    private final Function<String, RuntimeException> abortFactory;
    private final Telemetry telemetry;
    private final boolean parallelFloatEnabled = Runtime.getRuntime().availableProcessors() >= MIN_FLOAT_POOL_THREADS;
    private long nextFloatBatchSequence;
    private DeferredFloatBatch pendingFloatBatch;
    private List<DeferredFloatBatch> submittedBatches;
    private IdentityHashMap<Object, BatchDependency> pendingDependencies;
    private IdentityHashMap<Object, Boolean> sharedRefObjects;
    private List<DeferredFloatBatch> pendingSharedRefBatches;

    /**
     * Creates a new per-document deferred float-batch coordinator.
     *
     * @param sliceParser parser that populates a target {@code float[]} from a UTF-8 byte slice
     * @param isAbortException predicate matching streaming abort exceptions to rethrow directly
     * @param abortFactory factory creating a streaming abort exception on parse failure or interrupt
     * @param telemetry optional counters for unit tests, or {@code null} in production
     */
    public DeferredFloatBatchCoordinator(
            final FloatSliceParser sliceParser,
            final Predicate<Throwable> isAbortException,
            final Function<String, RuntimeException> abortFactory,
            final Telemetry telemetry) {
        this.sliceParser = sliceParser;
        this.isAbortException = isAbortException;
        this.abortFactory = abortFactory;
        this.telemetry = telemetry;
    }

    /**
     * Reports whether parallel deferred float parsing is enabled on this host.
     *
     * @return {@code true} when at least two processors are available
     */
    public boolean isParallelFloatEnabled() {
        return parallelFloatEnabled;
    }

    /**
     * Enqueues a deferred {@code float[]} slice into the current tail batch, submitting the batch
     * once the array-count or total-float threshold is reached.
     *
     * @param rawBytes UTF-8 XML backing buffer
     * @param dst destination {@code float[]} to populate
     * @param textStart inclusive byte offset of the float text slice
     * @param textEnd exclusive byte offset of the float text slice
     */
    public void enqueue(final byte[] rawBytes, final float[] dst, final int textStart, final int textEnd) {
        DeferredFloatBatch batch = pendingFloatBatch;
        if (batch == null) {
            batch = new DeferredFloatBatch(++nextFloatBatchSequence, rawBytes, sliceParser);
            pendingFloatBatch = batch;
            if (telemetry != null && batch.sequence > telemetry.maxBatchSequence) {
                telemetry.maxBatchSequence = batch.sequence;
            }
        }
        batch.add(dst, textStart, textEnd);
        recordFloatArrayDependency(dst, batch);
        if (batch.size >= FLOAT_BATCH_MAX_ARRAYS || batch.totalFloats >= FLOAT_BATCH_TARGET_FLOATS) {
            pendingFloatBatch = null;
            submitFloatBatch(batch);
        }
    }

    /**
     * Propagates any uncompleted float-batch dependencies from {@code value} to {@code target}.
     *
     * @param target owning object or container receiving {@code value}
     * @param value assigned property value, container element, key, or map value
     */
    public void propagateDependency(final Object target, final Object value) {
        if (target == null || value == null || pendingDependencies == null || pendingDependencies.isEmpty()) {
            return;
        }
        final BatchDependency dep = pendingDependencies.get(value);
        if (dep == null) {
            return;
        }
        final boolean targetIsShared = isSharedRefObject(target);
        if (dep instanceof DeferredFloatBatch batch) {
            if (!batch.completed) {
                recordDependentBatch(target, batch);
                if (targetIsShared) {
                    recordSharedRefBatch(batch);
                }
            }
            return;
        }
        final BatchDependencyList depList = (BatchDependencyList) dep;
        for (final DeferredFloatBatch batch : depList.batches) {
            if (!batch.completed) {
                recordDependentBatch(target, batch);
                if (targetIsShared) {
                    recordSharedRefBatch(batch);
                }
            }
        }
    }

    /**
     * Registers an object placed into {@code readObjectRefs} so any current or future deferred
     * float-batch dependencies on it are tracked for local JDOM callbacks.
     *
     * @param obj object registered in {@code readObjectRefs}
     */
    public void registerSharedRef(final Object obj) {
        if (obj == null) {
            return;
        }
        if (pendingDependencies != null && !pendingDependencies.isEmpty()) {
            final BatchDependency dep = pendingDependencies.get(obj);
            if (dep instanceof DeferredFloatBatch batch) {
                if (!batch.completed) {
                    recordSharedRefBatch(batch);
                }
            } else if (dep instanceof BatchDependencyList depList) {
                for (final DeferredFloatBatch batch : depList.batches) {
                    if (!batch.completed) {
                        recordSharedRefBatch(batch);
                    }
                }
            }
        }
        if (isMutableSharedGraphObject(obj)) {
            if (sharedRefObjects == null) {
                sharedRefObjects = new IdentityHashMap<>();
            }
            sharedRefObjects.put(obj, Boolean.TRUE);
        }
    }

    /**
     * Attaches any currently pending {@code readObjectRefs} float batches to a resolved mutable
     * shared object so transitive forward/cyclic references remain safe if passed to a host setter.
     *
     * @param obj object resolved from {@code readObjectRefs} via {@code xs.ref}
     */
    public void attachPendingSharedRefBatchesIfMutable(final Object obj) {
        if (pendingSharedRefBatches == null || pendingSharedRefBatches.isEmpty() || !isMutableSharedGraphObject(obj)) {
            return;
        }
        for (final DeferredFloatBatch batch : pendingSharedRefBatches) {
            if (!batch.completed) {
                recordDependentBatch(obj, batch);
            }
        }
    }

    /**
     * Awaits only the uncompleted float batches required by {@code value} or {@code target}.
     *
     * @param value property value about to be passed to a host setter
     * @param target receiver object whose host setter is about to run
     */
    public void awaitDependencies(final Object value, final Object target) {
        if (pendingDependencies == null || pendingDependencies.isEmpty()) {
            if (telemetry != null) {
                telemetry.scopedAwaitSkipped++;
            }
            return;
        }
        final BatchDependency valueDep = value != null ? pendingDependencies.get(value) : null;
        final BatchDependency targetDep = target != null ? pendingDependencies.get(target) : null;
        if (valueDep == null && targetDep == null) {
            if (telemetry != null) {
                telemetry.scopedAwaitSkipped++;
            }
            return;
        }
        if (telemetry != null) {
            telemetry.scopedAwaitCalls++;
        }
        awaitDependencyEntry(valueDep);
        awaitDependencyEntry(targetDep);
    }

    /**
     * Awaits only the uncompleted float batches reachable through {@code readObjectRefs}.
     */
    public void awaitPendingSharedRefBatches() {
        if (pendingSharedRefBatches == null || pendingSharedRefBatches.isEmpty()) {
            if (telemetry != null) {
                telemetry.scopedAwaitSkipped++;
            }
            return;
        }
        if (telemetry != null) {
            telemetry.scopedAwaitCalls++;
        }
        final List<DeferredFloatBatch> toAwait = new ArrayList<>(pendingSharedRefBatches);
        pendingSharedRefBatches.clear();
        awaitBatchList(toAwait);
    }

    /**
     * Awaits any uncompleted float batches required by {@code target} or reachable through
     * {@code readObjectRefs}.
     *
     * @param target object about to be passed to a local JDOM setup or post-process callback
     */
    public void awaitObjectAndSharedRefBatches(final Object target) {
        final BatchDependency targetDep =
                target != null && pendingDependencies != null ? pendingDependencies.get(target) : null;
        final boolean hasShared = pendingSharedRefBatches != null && !pendingSharedRefBatches.isEmpty();
        if (targetDep == null && !hasShared) {
            if (telemetry != null) {
                telemetry.scopedAwaitSkipped++;
            }
            return;
        }
        if (telemetry != null) {
            telemetry.scopedAwaitCalls++;
        }
        if (targetDep != null) {
            awaitDependencyEntry(targetDep);
        }
        if (pendingSharedRefBatches != null && !pendingSharedRefBatches.isEmpty()) {
            final List<DeferredFloatBatch> toAwait = new ArrayList<>(pendingSharedRefBatches);
            pendingSharedRefBatches.clear();
            awaitBatchList(toAwait);
        }
    }

    /**
     * Runs any remaining tail batch and awaits all submitted worker batches before document return
     * or post-process execution.
     */
    public void awaitAll() {
        final DeferredFloatBatch tail = pendingFloatBatch;
        pendingFloatBatch = null;
        if (tail != null) {
            runBatchInline(tail);
        }
        final List<DeferredFloatBatch> remaining = submittedBatches;
        submittedBatches = null;
        Throwable firstFailure = null;
        boolean interrupted = false;
        if (remaining != null && !remaining.isEmpty()) {
            for (final DeferredFloatBatch batch : remaining) {
                if (batch.completed) {
                    continue;
                }
                if (telemetry != null) {
                    telemetry.finalDrainBatchesAwaited++;
                }
                final Future<?> future = batch.future;
                if (future != null) {
                    if (Thread.interrupted()) {
                        interrupted = true;
                    }
                    while (true) {
                        try {
                            future.get();
                            break;
                        } catch (final InterruptedException e) {
                            interrupted = true;
                        } catch (final ExecutionException e) {
                            if (firstFailure == null) {
                                firstFailure = e.getCause() != null ? e.getCause() : e;
                            }
                            break;
                        }
                    }
                }
                batch.completed = true;
                batch.future = null;
                batch.clearReferences();
            }
        }
        clearDeferredTracking();
        handleAwaitOutcome(interrupted, firstFailure);
    }

    /**
     * Cancels all pending and submitted float batches and clears tracking state on error.
     */
    public void cancelAll() {
        final DeferredFloatBatch tail = pendingFloatBatch;
        pendingFloatBatch = null;
        if (tail != null) {
            tail.completed = true;
            tail.clearReferences();
        }
        final List<DeferredFloatBatch> remaining = submittedBatches;
        submittedBatches = null;
        if (remaining != null) {
            for (final DeferredFloatBatch batch : remaining) {
                if (batch.future != null) {
                    batch.future.cancel(true);
                    batch.future = null;
                    if (telemetry != null) {
                        telemetry.cancelledBatches++;
                    }
                }
                batch.completed = true;
                batch.clearReferences();
            }
        }
        clearDeferredTracking();
    }

    private void submitFloatBatch(final DeferredFloatBatch batch) {
        final ExecutorService pool = getOrCreateFloatParsePool();
        try {
            batch.future = pool.submit(batch::run);
            if (submittedBatches == null) {
                submittedBatches = new ArrayList<>();
            }
            submittedBatches.add(batch);
            if (telemetry != null) {
                telemetry.batchesSubmitted++;
            }
        } catch (final RejectedExecutionException rejected) {
            runBatchInline(batch);
        }
    }

    private void recordFloatArrayDependency(final float[] dst, final DeferredFloatBatch batch) {
        if (pendingDependencies == null) {
            pendingDependencies = new IdentityHashMap<>();
        }
        pendingDependencies.put(dst, batch);
    }

    private void recordDependentBatch(final Object key, final DeferredFloatBatch batch) {
        if (key == null || batch == null || batch.completed) {
            return;
        }
        if (pendingDependencies == null) {
            pendingDependencies = new IdentityHashMap<>();
        }
        final BatchDependency existing = pendingDependencies.get(key);
        if (existing == null) {
            pendingDependencies.put(key, batch);
            batch.addDependent(key);
            return;
        }
        if (existing == batch) {
            return;
        }
        if (existing instanceof DeferredFloatBatch prev) {
            if (prev.completed) {
                pendingDependencies.put(key, batch);
                batch.addDependent(key);
                return;
            }
            pendingDependencies.put(key, new BatchDependencyList(prev, batch));
            batch.addDependent(key);
            return;
        }
        final BatchDependencyList depList = (BatchDependencyList) existing;
        if (!depList.batches.contains(batch)) {
            depList.batches.add(batch);
            batch.addDependent(key);
        }
    }

    private boolean isSharedRefObject(final Object obj) {
        return sharedRefObjects != null && sharedRefObjects.containsKey(obj);
    }

    private static boolean isMutableSharedGraphObject(final Object obj) {
        return !(obj instanceof float[]
                || obj instanceof String
                || obj instanceof Number
                || obj instanceof Boolean
                || obj instanceof Character
                || obj instanceof Enum<?>
                || obj instanceof File);
    }

    private void recordSharedRefBatch(final DeferredFloatBatch batch) {
        if (batch == null || batch.completed) {
            return;
        }
        if (pendingSharedRefBatches == null) {
            pendingSharedRefBatches = new ArrayList<>(4);
        }
        if (!pendingSharedRefBatches.contains(batch)) {
            pendingSharedRefBatches.add(batch);
        }
    }

    private void awaitDependencyEntry(final BatchDependency dep) {
        if (dep == null) {
            return;
        }
        if (dep instanceof DeferredFloatBatch batch) {
            awaitSingleBatch(batch);
            return;
        }
        awaitBatchList(new ArrayList<>(((BatchDependencyList) dep).batches));
    }

    private void awaitSingleBatch(final DeferredFloatBatch batch) {
        if (batch == null || batch.completed) {
            return;
        }
        if (batch == pendingFloatBatch) {
            pendingFloatBatch = null;
            runBatchInline(batch);
            return;
        }
        final Future<?> future = batch.future;
        if (future == null) {
            markBatchCompleted(batch);
            return;
        }
        Throwable failure = null;
        boolean interrupted = Thread.interrupted();
        while (true) {
            try {
                future.get();
                break;
            } catch (final InterruptedException e) {
                interrupted = true;
            } catch (final ExecutionException e) {
                failure = e.getCause() != null ? e.getCause() : e;
                break;
            }
        }
        markBatchCompleted(batch);
        handleAwaitOutcome(interrupted, failure);
    }

    private void awaitBatchList(final List<DeferredFloatBatch> batches) {
        Throwable firstFailure = null;
        boolean interrupted = false;
        for (final DeferredFloatBatch batch : batches) {
            if (batch == null || batch.completed) {
                continue;
            }
            if (batch == pendingFloatBatch) {
                pendingFloatBatch = null;
                try {
                    runBatchInline(batch);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (firstFailure == null) {
                        firstFailure = failure;
                    }
                }
                continue;
            }
            final Future<?> future = batch.future;
            if (future == null) {
                markBatchCompleted(batch);
                continue;
            }
            if (Thread.interrupted()) {
                interrupted = true;
            }
            while (true) {
                try {
                    future.get();
                    break;
                } catch (final InterruptedException e) {
                    interrupted = true;
                } catch (final ExecutionException e) {
                    if (firstFailure == null) {
                        firstFailure = e.getCause() != null ? e.getCause() : e;
                    }
                    break;
                }
            }
            markBatchCompleted(batch);
        }
        handleAwaitOutcome(interrupted, firstFailure);
    }

    private void runBatchInline(final DeferredFloatBatch batch) {
        if (telemetry != null) {
            telemetry.inlineTailRuns++;
        }
        try {
            batch.run();
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (isAbortException.test(failure)) {
                throw (RuntimeException) failure;
            }
            throw abortFactory.apply("Deferred float[] parse failed");
        } finally {
            markBatchCompleted(batch);
        }
    }

    private void markBatchCompleted(final DeferredFloatBatch batch) {
        if (batch.completed) {
            return;
        }
        batch.completed = true;
        batch.future = null;
        if (pendingSharedRefBatches != null) {
            pendingSharedRefBatches.remove(batch);
        }
        if (submittedBatches != null) {
            submittedBatches.remove(batch);
        }
        if (pendingDependencies != null && !pendingDependencies.isEmpty()) {
            for (int i = 0; i < batch.size; i++) {
                final float[] arr = batch.targets[i];
                if (arr != null) {
                    pendingDependencies.remove(arr);
                    batch.targets[i] = null;
                }
            }
            if (batch.dependents != null) {
                for (final Object dep : batch.dependents) {
                    final BatchDependency existing = pendingDependencies.get(dep);
                    if (existing == batch) {
                        pendingDependencies.remove(dep);
                    } else if (existing instanceof BatchDependencyList depList) {
                        depList.batches.remove(batch);
                        if (depList.batches.isEmpty()) {
                            pendingDependencies.remove(dep);
                        } else if (depList.batches.size() == 1) {
                            pendingDependencies.put(dep, depList.batches.get(0));
                        }
                    }
                }
                batch.dependents = null;
            }
        } else {
            batch.clearReferences();
        }
    }

    private void clearDeferredTracking() {
        if (pendingDependencies != null) {
            pendingDependencies.clear();
        }
        if (pendingSharedRefBatches != null) {
            pendingSharedRefBatches.clear();
        }
        if (sharedRefObjects != null) {
            sharedRefObjects.clear();
        }
    }

    private void handleAwaitOutcome(final boolean interrupted, final Throwable firstFailure) {
        if (interrupted) {
            Thread.currentThread().interrupt();
            if (firstFailure == null) {
                throw abortFactory.apply("Interrupted during parallel float[] parse");
            }
        }
        if (firstFailure != null) {
            FatalErrors.rethrowIfFatal(firstFailure);
            if (isAbortException.test(firstFailure)) {
                throw (RuntimeException) firstFailure;
            }
            throw abortFactory.apply("Parallel float[] parse failed");
        }
    }

    private static ExecutorService getOrCreateFloatParsePool() {
        final ExecutorService existing = floatParsePool;
        if (existing != null) {
            return existing;
        }
        synchronized (DeferredFloatBatchCoordinator.class) {
            if (floatParsePool == null) {
                final int workers = Math.min(
                        MAX_FLOAT_POOL_THREADS,
                        Math.max(MIN_FLOAT_POOL_THREADS, Runtime.getRuntime().availableProcessors() - 1));
                floatParsePool = RuntimeThreads.fixedLane(
                        workers,
                        FLOAT_POOL_QUEUE_CAPACITY,
                        RuntimeThreads.daemonThreads(
                                FLOAT_POOL_THREAD_NAME,
                                RuntimeThreads.contextClassLoader(DeferredFloatBatchCoordinator.class)));
            }
            return floatParsePool;
        }
    }

    /** Parses a UTF-8 byte range containing space-separated float tokens into {@code dst}. */
    @FunctionalInterface
    public interface FloatSliceParser {

        /**
         * Parses floats from {@code data[start..end)} into {@code dst}.
         *
         * @param data raw UTF-8 XML bytes
         * @param start inclusive start offset
         * @param end exclusive end offset
         * @param dst destination array
         */
        void parse(byte[] data, int start, int end, float[] dst);
    }

    /** Counters for verifying deferred float-batch dispatch and scoped awaiting in tests. */
    public static class Telemetry {

        /** Creates an empty telemetry counter bag. */
        public Telemetry() {}

        /** Highest monotonic batch sequence created during the session. */
        public long maxBatchSequence;

        /** Number of batches submitted to the background float-parse pool. */
        public int batchesSubmitted;

        /** Number of tail batches executed inline on the parsing thread. */
        public int inlineTailRuns;

        /** Number of scoped await calls that actually awaited one or more batches. */
        public int scopedAwaitCalls;

        /** Number of scoped await checks skipped because no pending dependency existed. */
        public int scopedAwaitSkipped;

        /** Number of submitted batches awaited during the final global drain. */
        public int finalDrainBatchesAwaited;

        /** Number of submitted batches cancelled on error. */
        public int cancelledBatches;
    }

    private interface BatchDependency {}

    private static final class BatchDependencyList implements BatchDependency {
        final List<DeferredFloatBatch> batches = new ArrayList<>(2);

        BatchDependencyList(final DeferredFloatBatch first, final DeferredFloatBatch second) {
            batches.add(first);
            batches.add(second);
        }
    }

    private static final class DeferredFloatBatch implements BatchDependency {
        private final long sequence;
        private final byte[] data;
        private final FloatSliceParser sliceParser;
        private final float[][] targets = new float[FLOAT_BATCH_MAX_ARRAYS][];
        private final int[] starts = new int[FLOAT_BATCH_MAX_ARRAYS];
        private final int[] ends = new int[FLOAT_BATCH_MAX_ARRAYS];
        private int size;
        private int totalFloats;
        private Future<?> future;
        private boolean completed;
        private List<Object> dependents;

        DeferredFloatBatch(final long sequence, final byte[] data, final FloatSliceParser sliceParser) {
            this.sequence = sequence;
            this.data = data;
            this.sliceParser = sliceParser;
        }

        void add(final float[] dst, final int start, final int end) {
            final int idx = size++;
            targets[idx] = dst;
            starts[idx] = start;
            ends[idx] = end;
            totalFloats += dst.length;
        }

        void addDependent(final Object dependent) {
            if (dependents == null) {
                dependents = new ArrayList<>(4);
            }
            dependents.add(dependent);
        }

        void clearReferences() {
            for (int i = 0; i < size; i++) {
                targets[i] = null;
            }
            dependents = null;
        }

        void run() {
            for (int i = 0; i < size; i++) {
                sliceParser.parse(data, starts[i], ends[i], targets[i]);
            }
        }
    }
}
