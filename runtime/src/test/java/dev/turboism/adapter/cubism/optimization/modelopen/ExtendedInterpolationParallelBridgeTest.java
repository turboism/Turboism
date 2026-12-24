package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

final class ExtendedInterpolationParallelBridgeTest {

    @AfterEach
    void cleanupThreadLocals() {
        ModelOpenFlowBridge.endDocumentLoad();
    }

    @Test
    void schedulesHeaviestFirstWithCallerParticipationAndWorkerFlag() throws Exception {
        final Object light = new Object();
        final Object medium = new Object();
        final Object heavy = new Object();
        final List<ExtendedInterpolationParallelBridge.WeightedExtension> work = new ArrayList<>(List.of(
                new ExtendedInterpolationParallelBridge.WeightedExtension(light, 10L),
                new ExtendedInterpolationParallelBridge.WeightedExtension(medium, 100L),
                new ExtendedInterpolationParallelBridge.WeightedExtension(heavy, 1000L)));
        final Thread caller = Thread.currentThread();
        final AtomicBoolean callerParticipated = new AtomicBoolean(false);
        final AtomicBoolean allSawWorkerFlag = new AtomicBoolean(true);
        final CountDownLatch callerRan = new CountDownLatch(1);
        final List<Object> visited = new CopyOnWriteArrayList<>();

        final Set<Object> completed = ExtendedInterpolationParallelBridge.executeParallel(work, ext -> {
            if (!ExtendedInterpolationParallelBridge.isWorkerThread()) {
                allSawWorkerFlag.set(false);
            }
            if (Thread.currentThread() == caller) {
                callerParticipated.set(true);
                callerRan.countDown();
            } else {
                // Hold background workers briefly so the 3rd item deterministically falls to the caller thread.
                callerRan.await(2, TimeUnit.SECONDS);
            }
            visited.add(ext);
        });

        assertEquals(heavy, work.get(0).extension());
        assertEquals(medium, work.get(1).extension());
        assertEquals(light, work.get(2).extension());
        assertTrue(allSawWorkerFlag.get());
        assertTrue(callerParticipated.get());
        assertFalse(ExtendedInterpolationParallelBridge.isWorkerThread());
        assertEquals(3, completed.size());
        assertTrue(completed.containsAll(List.of(light, medium, heavy)));
        assertEquals(3, visited.size());
    }

    @Test
    void isolatesNonFatalExtensionFailureFromSiblingCompletion() throws Exception {
        final Object goodA = new Object();
        final Object failing = new Object();
        final Object goodB = new Object();
        final List<ExtendedInterpolationParallelBridge.WeightedExtension> work = new ArrayList<>(List.of(
                new ExtendedInterpolationParallelBridge.WeightedExtension(goodA, 50L),
                new ExtendedInterpolationParallelBridge.WeightedExtension(failing, 25L),
                new ExtendedInterpolationParallelBridge.WeightedExtension(goodB, 10L)));

        final Set<Object> completed = ExtendedInterpolationParallelBridge.executeParallel(work, ext -> {
            if (ext == failing) {
                throw new IllegalStateException("simulated failure");
            }
        });

        assertEquals(2, completed.size());
        assertTrue(completed.contains(goodA));
        assertTrue(completed.contains(goodB));
        assertFalse(completed.contains(failing));
    }

    @Test
    void consumePrecomputedReturnsFalseWhenUnregistered() {
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(null));
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(new Object()));
    }

    @Test
    void clearPrecomputedReleasesPartiallyConsumedExtensions() {
        final Object consumed = new Object();
        final Object remaining = new Object();
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(consumed, remaining));

        assertTrue(ExtendedInterpolationParallelBridge.consumePrecomputed(consumed));
        ExtendedInterpolationParallelBridge.clearPrecomputed();

        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(consumed));
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(remaining));
    }

    @Test
    void modelOpenFlowLifecycleCallsClearPrecomputedExtensions() {
        final Object extBeforeOpen = new Object();
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(extBeforeOpen));
        ModelOpenFlowBridge.beginFactoryOpen();
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(extBeforeOpen));

        final Object extAfterFactorySetup = new Object();
        final Object modelSource = new Object();
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(extAfterFactorySetup));
        ModelOpenFlowBridge.markFactorySetupCompleted(modelSource);
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(extAfterFactorySetup));
        assertTrue(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelSource));

        final Object extAfterNullFactorySetup = new Object();
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(extAfterNullFactorySetup));
        ModelOpenFlowBridge.markFactorySetupCompleted(null);
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(extAfterNullFactorySetup));

        final Object extOnDocumentEnd = new Object();
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(extOnDocumentEnd));
        ModelOpenFlowBridge.markFactorySetupCompleted(modelSource);
        ExtendedInterpolationParallelBridge.setPrecomputedForTest(Set.of(extOnDocumentEnd));
        ModelOpenFlowBridge.endDocumentLoad();
        assertFalse(ExtendedInterpolationParallelBridge.consumePrecomputed(extOnDocumentEnd));
        assertFalse(ModelOpenFlowBridge.consumeFactorySetupCompleted(modelSource));
    }

    @Test
    void cancelsQueuedWorkersConvergesInFlightAndRestoresInterruptOnCallerInterrupt() throws Exception {
        final ExecutorService backing = Executors.newSingleThreadExecutor();
        final CountDownLatch workerEnteredTask = new CountDownLatch(1);
        final CountDownLatch callerEnteredFutureGet = new CountDownLatch(1);
        final CountDownLatch workerObservedCancel = new CountDownLatch(1);
        final CountDownLatch allowWorkerExit = new CountDownLatch(1);
        final CountDownLatch callerFinished = new CountDownLatch(1);
        final AtomicInteger activeWorkers = new AtomicInteger();
        final AtomicInteger activeWorkersAtReturn = new AtomicInteger(-1);
        final AtomicInteger backgroundWorkerEntries = new AtomicInteger();
        final AtomicBoolean workerSawInterrupt = new AtomicBoolean(false);
        final AtomicBoolean callerInterruptedAtReturn = new AtomicBoolean(false);
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final AtomicReference<Thread> callerRef = new AtomicReference<>();

        final TrackingExecutorService executor = new TrackingExecutorService(backing, callerEnteredFutureGet, -1);
        final List<ExtendedInterpolationParallelBridge.WeightedExtension> work = new ArrayList<>(List.of(
                new ExtendedInterpolationParallelBridge.WeightedExtension(new Object(), 300L),
                new ExtendedInterpolationParallelBridge.WeightedExtension(new Object(), 200L),
                new ExtendedInterpolationParallelBridge.WeightedExtension(new Object(), 100L)));

        final Thread callerThread = new Thread(
                () -> {
                    try {
                        ExtendedInterpolationParallelBridge.executeParallel(
                                work,
                                ext -> {
                                    if (Thread.currentThread() == callerRef.get()) {
                                        assertTrue(workerEnteredTask.await(5, TimeUnit.SECONDS));
                                        return;
                                    }
                                    backgroundWorkerEntries.incrementAndGet();
                                    activeWorkers.incrementAndGet();
                                    try {
                                        workerEnteredTask.countDown();
                                        try {
                                            new CountDownLatch(1).await();
                                        } catch (final InterruptedException interrupted) {
                                            workerSawInterrupt.set(true);
                                            workerObservedCancel.countDown();
                                            assertTrue(allowWorkerExit.await(5, TimeUnit.SECONDS));
                                        }
                                    } finally {
                                        activeWorkers.decrementAndGet();
                                    }
                                },
                                executor,
                                2);
                    } catch (final Throwable failure) {
                        thrown.set(failure);
                    } finally {
                        activeWorkersAtReturn.set(activeWorkers.get());
                        callerInterruptedAtReturn.set(Thread.currentThread().isInterrupted());
                        Thread.interrupted();
                        callerFinished.countDown();
                    }
                },
                "test-ext-interp-interrupt-caller");
        callerRef.set(callerThread);
        try {
            callerThread.start();
            assertTrue(workerEnteredTask.await(5, TimeUnit.SECONDS));
            assertTrue(callerEnteredFutureGet.await(5, TimeUnit.SECONDS));

            callerThread.interrupt();

            assertTrue(workerObservedCancel.await(5, TimeUnit.SECONDS));
            assertEquals(1, activeWorkers.get(), "In-flight worker must still be running before release");
            assertEquals(1, callerFinished.getCount(), "executeParallel must wait for in-flight worker convergence");

            allowWorkerExit.countDown();

            assertTrue(callerFinished.await(5, TimeUnit.SECONDS));
            assertInstanceOf(InterruptedException.class, thrown.get());
            assertEquals(0, activeWorkersAtReturn.get(), "Zero active workers must remain when executeParallel exits");
            assertTrue(callerInterruptedAtReturn.get(), "Caller thread interrupt flag must remain set on exit");
            assertTrue(workerSawInterrupt.get(), "In-flight worker must observe cancellation interrupt");
            assertEquals(2, executor.submittedFutures().size());
            assertTrue(
                    executor.submittedFutures().get(1).isCancelled(),
                    "Queued background worker future must be cancelled immediately");
            assertEquals(1, backgroundWorkerEntries.get(), "Queued worker must never execute after cancellation");
        } finally {
            allowWorkerExit.countDown();
            callerThread.join(TimeUnit.SECONDS.toMillis(5));
            backing.shutdownNow();
            assertTrue(backing.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void degradesGracefullyWhenExecutorPartiallyOrFullyRejectsSubmissions() throws Exception {
        final ExecutorService backing = Executors.newFixedThreadPool(2);
        try {
            // Partial rejection: 1 background worker accepted, 2 rejected -> accepted worker + caller finish all work.
            final TrackingExecutorService partialRejectExecutor = new TrackingExecutorService(backing, null, 1);
            final Object extA = new Object();
            final Object extB = new Object();
            final Object extC = new Object();
            final Object extD = new Object();
            final List<ExtendedInterpolationParallelBridge.WeightedExtension> partialWork = new ArrayList<>(List.of(
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extA, 400L),
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extB, 300L),
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extC, 200L),
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extD, 100L)));
            final Thread caller = Thread.currentThread();
            final CountDownLatch workerParticipated = new CountDownLatch(1);
            final CountDownLatch callerStarted = new CountDownLatch(1);
            final AtomicBoolean callerParticipated = new AtomicBoolean(false);
            final AtomicInteger activeWorkers = new AtomicInteger();
            final List<Object> visitedPartial = new CopyOnWriteArrayList<>();

            final Set<Object> partialCompleted = ExtendedInterpolationParallelBridge.executeParallel(
                    partialWork,
                    ext -> {
                        if (Thread.currentThread() == caller) {
                            callerParticipated.set(true);
                            callerStarted.countDown();
                            assertTrue(workerParticipated.await(5, TimeUnit.SECONDS));
                        } else {
                            activeWorkers.incrementAndGet();
                            try {
                                workerParticipated.countDown();
                                assertTrue(callerStarted.await(5, TimeUnit.SECONDS));
                            } finally {
                                activeWorkers.decrementAndGet();
                            }
                        }
                        visitedPartial.add(ext);
                    },
                    partialRejectExecutor,
                    3);

            assertEquals(1, partialRejectExecutor.submittedFutures().size());
            assertEquals(1, partialRejectExecutor.rejectedCount());
            assertEquals(0, activeWorkers.get());
            assertTrue(callerParticipated.get());
            assertEquals(0, workerParticipated.getCount());
            assertFalse(ExtendedInterpolationParallelBridge.isWorkerThread());
            assertEquals(4, partialCompleted.size());
            assertTrue(partialCompleted.containsAll(List.of(extA, extB, extC, extD)));
            assertEquals(4, visitedPartial.size());

            // Full rejection: 0 background workers accepted -> caller thread alone completes all items.
            final TrackingExecutorService fullRejectExecutor = new TrackingExecutorService(backing, null, 0);
            final List<ExtendedInterpolationParallelBridge.WeightedExtension> fullRejectWork = new ArrayList<>(List.of(
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extA, 300L),
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extB, 200L),
                    new ExtendedInterpolationParallelBridge.WeightedExtension(extC, 100L)));
            final AtomicInteger callerRuns = new AtomicInteger();

            final Set<Object> fullRejectCompleted = ExtendedInterpolationParallelBridge.executeParallel(
                    fullRejectWork,
                    ext -> {
                        assertEquals(caller, Thread.currentThread());
                        callerRuns.incrementAndGet();
                    },
                    fullRejectExecutor,
                    2);

            assertEquals(0, fullRejectExecutor.submittedFutures().size());
            assertEquals(1, fullRejectExecutor.rejectedCount());
            assertEquals(3, callerRuns.get());
            assertEquals(3, fullRejectCompleted.size());
            assertTrue(fullRejectCompleted.containsAll(List.of(extA, extB, extC)));
            assertFalse(ExtendedInterpolationParallelBridge.isWorkerThread());
        } finally {
            backing.shutdownNow();
            assertTrue(backing.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void cancelsSiblingsAndConvergesInFlightWorkersOnFatalExecutionException() throws Exception {
        final ExecutorService backing = Executors.newFixedThreadPool(2);
        final CountDownLatch fatalWorkerEnteredTask = new CountDownLatch(1);
        final CountDownLatch siblingEnteredTask = new CountDownLatch(1);
        final CountDownLatch siblingObservedCancel = new CountDownLatch(1);
        final CountDownLatch allowSiblingExit = new CountDownLatch(1);
        final CountDownLatch callerFinished = new CountDownLatch(1);
        final AtomicBoolean siblingSawInterrupt = new AtomicBoolean(false);
        final AtomicInteger activeWorkers = new AtomicInteger();
        final AtomicInteger activeWorkersAtReturn = new AtomicInteger(-1);
        final AtomicInteger backgroundWorkersStarted = new AtomicInteger();
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final AtomicReference<Thread> callerRef = new AtomicReference<>();
        final ThreadLocal<Integer> workerSlot = new ThreadLocal<>();

        final List<GuardedExtension> extensions = List.of(
                new GuardedExtension(),
                new GuardedExtension(),
                new GuardedExtension(),
                new GuardedExtension(),
                new GuardedExtension());
        final List<ExtendedInterpolationParallelBridge.WeightedExtension> work = new ArrayList<>();
        for (int i = 0; i < extensions.size(); i++) {
            work.add(new ExtendedInterpolationParallelBridge.WeightedExtension(extensions.get(i), 500L - i * 50L));
        }

        final TrackingExecutorService executor = new TrackingExecutorService(backing, null, -1, workerSlot);
        final Thread callerThread = new Thread(
                () -> {
                    try {
                        ExtendedInterpolationParallelBridge.executeParallel(
                                work,
                                ext -> {
                                    final GuardedExtension guarded = (GuardedExtension) ext;
                                    guarded.enter();
                                    try {
                                        if (Thread.currentThread() == callerRef.get()) {
                                            assertTrue(siblingEnteredTask.await(5, TimeUnit.SECONDS));
                                            assertTrue(fatalWorkerEnteredTask.await(5, TimeUnit.SECONDS));
                                            return;
                                        }
                                        final Integer slot = workerSlot.get();
                                        backgroundWorkersStarted.incrementAndGet();
                                        if (Integer.valueOf(0).equals(slot)) {
                                            fatalWorkerEnteredTask.countDown();
                                            assertTrue(siblingEnteredTask.await(5, TimeUnit.SECONDS));
                                            throw new InternalError("simulated fatal worker error");
                                        }
                                        activeWorkers.incrementAndGet();
                                        try {
                                            siblingEnteredTask.countDown();
                                            try {
                                                new CountDownLatch(1).await();
                                            } catch (final InterruptedException interrupted) {
                                                siblingSawInterrupt.set(true);
                                                siblingObservedCancel.countDown();
                                                assertTrue(allowSiblingExit.await(5, TimeUnit.SECONDS));
                                            }
                                        } finally {
                                            activeWorkers.decrementAndGet();
                                        }
                                    } finally {
                                        guarded.exit();
                                    }
                                },
                                executor,
                                3);
                    } catch (final Throwable failure) {
                        thrown.set(failure);
                    } finally {
                        activeWorkersAtReturn.set(activeWorkers.get());
                        // Simulate immediate host serial fallback on the caller thread after abnormal exit.
                        for (final GuardedExtension guarded : extensions) {
                            guarded.enter();
                            guarded.exit();
                        }
                        callerFinished.countDown();
                    }
                },
                "test-ext-interp-fatal-caller");
        callerRef.set(callerThread);
        try {
            callerThread.start();
            assertTrue(siblingObservedCancel.await(5, TimeUnit.SECONDS));
            assertEquals(1, activeWorkers.get(), "Sibling worker must still be in-flight prior to release");
            assertEquals(1, callerFinished.getCount(), "executeParallel must not return before sibling exits");

            allowSiblingExit.countDown();

            assertTrue(callerFinished.await(5, TimeUnit.SECONDS));
            final ExecutionException execEx = assertInstanceOf(ExecutionException.class, thrown.get());
            assertInstanceOf(InternalError.class, execEx.getCause());
            assertEquals(0, activeWorkersAtReturn.get(), "All in-flight workers must exit before throwing");
            assertTrue(siblingSawInterrupt.get(), "In-flight sibling worker must observe cancel(true)");
            assertEquals(3, executor.submittedFutures().size());
            assertTrue(
                    executor.submittedFutures().get(1).isCancelled(),
                    "In-flight sibling future must be cancelled when fatal error aborts batch");
            assertTrue(
                    executor.submittedFutures().get(2).isDone(),
                    "Queued worker future must be cancelled or exited immediately on abort");
            assertEquals(2, backgroundWorkersStarted.get(), "Queued 3rd worker must never execute any extension");
            for (final GuardedExtension guarded : extensions) {
                assertFalse(
                        guarded.concurrentWriteDetected(),
                        "No extension may suffer concurrent mutation during abort or serial fallback");
            }
        } finally {
            allowSiblingExit.countDown();
            callerThread.join(TimeUnit.SECONDS.toMillis(5));
            backing.shutdownNow();
            assertTrue(backing.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private static final class GuardedExtension {
        private final AtomicBoolean inUse = new AtomicBoolean(false);
        private final AtomicBoolean concurrentWrite = new AtomicBoolean(false);

        void enter() {
            if (!inUse.compareAndSet(false, true)) {
                concurrentWrite.set(true);
            }
        }

        void exit() {
            inUse.set(false);
        }

        boolean concurrentWriteDetected() {
            return concurrentWrite.get();
        }
    }

    private static final class TrackingExecutorService implements ExecutorService {
        private final ExecutorService delegate;
        private final CountDownLatch onFutureGet;
        private final int maxAccepted;
        private final ThreadLocal<Integer> workerSlot;
        private final List<Future<?>> submittedFutures = new CopyOnWriteArrayList<>();
        private final AtomicInteger rejectedCount = new AtomicInteger();

        TrackingExecutorService(
                final ExecutorService delegate, final CountDownLatch onFutureGet, final int maxAccepted) {
            this(delegate, onFutureGet, maxAccepted, null);
        }

        TrackingExecutorService(
                final ExecutorService delegate,
                final CountDownLatch onFutureGet,
                final int maxAccepted,
                final ThreadLocal<Integer> workerSlot) {
            this.delegate = delegate;
            this.onFutureGet = onFutureGet;
            this.maxAccepted = maxAccepted;
            this.workerSlot = workerSlot;
        }

        List<Future<?>> submittedFutures() {
            return submittedFutures;
        }

        int rejectedCount() {
            return rejectedCount.get();
        }

        @Override
        public Future<?> submit(final Runnable task) {
            final int slot = submittedFutures.size();
            if (maxAccepted >= 0 && slot >= maxAccepted) {
                rejectedCount.incrementAndGet();
                throw new RejectedExecutionException("simulated queue saturation");
            }
            final Runnable wrapped = workerSlot == null
                    ? task
                    : () -> {
                        workerSlot.set(slot);
                        try {
                            task.run();
                        } finally {
                            workerSlot.remove();
                        }
                    };
            final Future<?> raw = delegate.submit(wrapped);
            final Future<?> tracked = onFutureGet == null ? raw : new SignallingFuture<>(raw, onFutureGet);
            submittedFutures.add(tracked);
            return tracked;
        }

        @Override
        public void shutdown() {
            delegate.shutdown();
        }

        @Override
        public List<Runnable> shutdownNow() {
            return delegate.shutdownNow();
        }

        @Override
        public boolean isShutdown() {
            return delegate.isShutdown();
        }

        @Override
        public boolean isTerminated() {
            return delegate.isTerminated();
        }

        @Override
        public boolean awaitTermination(final long timeout, final TimeUnit unit) throws InterruptedException {
            return delegate.awaitTermination(timeout, unit);
        }

        @Override
        public <T> Future<T> submit(final Callable<T> task) {
            return delegate.submit(task);
        }

        @Override
        public <T> Future<T> submit(final Runnable task, final T result) {
            return delegate.submit(task, result);
        }

        @Override
        public <T> List<Future<T>> invokeAll(final Collection<? extends Callable<T>> tasks)
                throws InterruptedException {
            return delegate.invokeAll(tasks);
        }

        @Override
        public <T> List<Future<T>> invokeAll(
                final Collection<? extends Callable<T>> tasks, final long timeout, final TimeUnit unit)
                throws InterruptedException {
            return delegate.invokeAll(tasks, timeout, unit);
        }

        @Override
        public <T> T invokeAny(final Collection<? extends Callable<T>> tasks)
                throws InterruptedException, ExecutionException {
            return delegate.invokeAny(tasks);
        }

        @Override
        public <T> T invokeAny(final Collection<? extends Callable<T>> tasks, final long timeout, final TimeUnit unit)
                throws InterruptedException, ExecutionException, TimeoutException {
            return delegate.invokeAny(tasks, timeout, unit);
        }

        @Override
        public void execute(final Runnable command) {
            delegate.execute(command);
        }
    }

    private static final class SignallingFuture<V> implements Future<V> {
        private final Future<V> delegate;
        private final CountDownLatch onGet;

        SignallingFuture(final Future<V> delegate, final CountDownLatch onGet) {
            this.delegate = delegate;
            this.onGet = onGet;
        }

        @Override
        public boolean cancel(final boolean mayInterruptIfRunning) {
            return delegate.cancel(mayInterruptIfRunning);
        }

        @Override
        public boolean isCancelled() {
            return delegate.isCancelled();
        }

        @Override
        public boolean isDone() {
            return delegate.isDone();
        }

        @Override
        public V get() throws InterruptedException, ExecutionException {
            onGet.countDown();
            return delegate.get();
        }

        @Override
        public V get(final long timeout, final TimeUnit unit)
                throws InterruptedException, ExecutionException, TimeoutException {
            onGet.countDown();
            return delegate.get(timeout, unit);
        }
    }
}
