package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Shared array-batch {@link Instrumentation#retransformClasses(Class[])} primitives plus
 * thread-scoped install-weave and exit-restore batching seams shared between {@code runtime}
 * installers and the {@code bootstrap} hook pipeline.
 *
 * <p>All batching is strictly lifecycle-event driven (phase start/end and registry close passes);
 * no timers or background polling are used.</p>
 */
public final class BatchRetransform {

    private static final ThreadLocal<WeaveSink> ACTIVE_WEAVE_SINK = new ThreadLocal<>();
    private static final ThreadLocal<RestoreBatch> ACTIVE_RESTORE_BATCH = new ThreadLocal<>();

    private BatchRetransform() {}

    /**
     * One deferred weave unit registered by a {@code runtime} or {@code bootstrap} installer when
     * the calling thread has an open weave batch.
     */
    public interface Participant {

        /**
         * @return the instrumentation gateway this weave retransforms through, or {@code null} when
         *     none is bound
         */
        Instrumentation instrumentation();

        /**
         * Reports whether read-only target preparation can safely run on a worker thread before
         * serial bridge publication and transformer registration.
         *
         * @return {@code true} when {@link #prepareReadOnly()} is safe to run concurrently
         */
        default boolean supportsParallelPrepare() {
            return false;
        }

        /**
         * Performs read-only target preparation without publishing bridges or registering
         * transformers. Implementations returning {@code true} from
         * {@link #supportsParallelPrepare()} must make this method safe for concurrent execution.
         *
         * @throws Exception when read-only target preparation fails
         */
        default void prepareReadOnly() throws Exception {}

        /**
         * Publishes bridges, registers transformers, and collects target classes without
         * retransforming yet.
         *
         * @return target classes to include in the phase's batched retransformation
         * @throws Exception when preparation or registration fails
         */
        List<Class<?>> prepareAndRegister() throws Exception;

        /**
         * Verifies woven sites and binds post-weave services after the batched retransformation.
         *
         * @throws Exception when post-retransform verification or binding fails
         */
        void finishAfterRetransform() throws Exception;

        /**
         * Runs the full install weave inline (prepare, retransform, finish) with failure rollback.
         *
         * @throws Exception when any step fails
         */
        void weave() throws Exception;

        /**
         * Resets state after a failed batched retransformation so the phase can replay this hook
         * individually.
         */
        void resetAfterBatchRollback();

        /**
         * Registers a callback invoked if a lazy load-time target fails verification when first
         * loaded.
         *
         * @param callback the capability revocation callback, or {@code null} to clear
         */
        default void setLazyFailureCallback(final Runnable callback) {}
    }

    /** Receiver installed by the bootstrap phase pipeline to collect deferred weaves. */
    public interface WeaveSink {

        /**
         * Records one deferred weave participant in bind order.
         *
         * @param participant deferred weave participant
         */
        void defer(Participant participant);

        /**
         * Queues a post-weave callback to run after deferred weaves complete.
         *
         * @param action post-weave callback
         */
        void afterWeave(Runnable action);
    }

    /**
     * Installs a thread-scoped {@link WeaveSink} for the duration of one hook binding pass.
     *
     * @param sink receiver for deferred weaves and post-weave actions
     * @return closeable scope that restores the previous thread-local sink
     */
    public static AutoCloseable openWeaveSink(final WeaveSink sink) {
        Objects.requireNonNull(sink, "sink");
        final WeaveSink previous = ACTIVE_WEAVE_SINK.get();
        ACTIVE_WEAVE_SINK.set(sink);
        return () -> {
            if (previous == null) {
                ACTIVE_WEAVE_SINK.remove();
            } else {
                ACTIVE_WEAVE_SINK.set(previous);
            }
        };
    }

    /** @return {@code true} when the calling thread has an open weave-deferral batch */
    public static boolean isWeaveBatchActive() {
        return ACTIVE_WEAVE_SINK.get() != null;
    }

    /**
     * Defers {@code participant} into the active weave batch, or runs {@link Participant#weave()}
     * immediately when no batch is active on the calling thread.
     *
     * @param participant the weave unit to defer or execute
     * @throws Exception when inline execution fails
     */
    public static void deferOrWeave(final Participant participant) throws Exception {
        Objects.requireNonNull(participant, "participant");
        final WeaveSink sink = ACTIVE_WEAVE_SINK.get();
        if (sink != null) {
            sink.defer(participant);
            return;
        }
        participant.weave();
    }

    /**
     * Queues {@code action} to run after the active deferred weave completes, or executes it
     * immediately when no weave batch is active.
     *
     * @param action post-weave callback
     */
    public static void afterWeave(final Runnable action) {
        Objects.requireNonNull(action, "action");
        final WeaveSink sink = ACTIVE_WEAVE_SINK.get();
        if (sink != null) {
            sink.afterWeave(action);
            return;
        }
        action.run();
    }

    /**
     * Retransforms all distinct non-null modifiable classes in {@code targets} in a single JVM
     * array call, falling back to per-class retransformation if the batch call throws a non-fatal
     * failure so healthy classes still complete.
     *
     * @param instrumentation active instrumentation
     * @param targets classes to retransform
     * @return number of modifiable classes targeted
     * @throws Exception if retransformation fails (with any per-class failures merged)
     */
    public static int retransformWithFallback(final Instrumentation instrumentation, final Collection<Class<?>> targets)
            throws Exception {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final List<Class<?>> modifiable = collectModifiable(instrumentation, targets);
        if (modifiable.isEmpty()) {
            return 0;
        }
        final Class<?>[] array = modifiable.toArray(Class<?>[]::new);
        try {
            instrumentation.retransformClasses(array);
            return array.length;
        } catch (final Throwable batchFailure) {
            FatalErrors.rethrowIfFatal(batchFailure);
            if (array.length == 1) {
                throw propagateCheckedOrRuntime(batchFailure);
            }
            Throwable merged = null;
            for (final Class<?> target : array) {
                try {
                    instrumentation.retransformClasses(target);
                } catch (final Throwable singleFailure) {
                    FatalErrors.rethrowIfFatal(singleFailure);
                    merged = FatalErrors.mergeForCleanup(merged, singleFailure);
                }
            }
            throw propagateCheckedOrRuntime(merged != null ? merged : batchFailure);
        }
    }

    /**
     * Best-effort batch retransformation: attempts a single array call, falls back to per-class
     * retransformation on non-fatal failure, and swallows non-fatal errors while always
     * propagating fatal JVM errors.
     *
     * @param instrumentation active instrumentation
     * @param targets classes to retransform
     */
    public static void retransformBestEffort(
            final Instrumentation instrumentation, final Collection<Class<?>> targets) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final List<Class<?>> modifiable = collectModifiable(instrumentation, targets);
        if (modifiable.isEmpty()) {
            return;
        }
        final Class<?>[] array = modifiable.toArray(Class<?>[]::new);
        try {
            instrumentation.retransformClasses(array);
        } catch (final Throwable batchFailure) {
            FatalErrors.rethrowIfFatal(batchFailure);
            if (array.length == 1) {
                return;
            }
            for (final Class<?> target : array) {
                try {
                    instrumentation.retransformClasses(target);
                } catch (final Throwable singleFailure) {
                    FatalErrors.rethrowIfFatal(singleFailure);
                }
            }
        }
    }

    /**
     * Restores {@code targets} either by enqueuing them into the active {@link RestoreBatch} (if
     * one is open on the calling thread) or by running {@link #retransformWithFallback} immediately.
     *
     * @param instrumentation active instrumentation
     * @param targets classes to restore
     * @param onSuccess callback run once all targets for this request have been restored
     * @param failureWrapper converts a non-fatal restoration failure into the caller's exception
     */
    public static void restoreOrDefer(
            final Instrumentation instrumentation,
            final Collection<Class<?>> targets,
            final Runnable onSuccess,
            final Function<Throwable, RuntimeException> failureWrapper) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final List<Class<?>> modifiable = collectModifiable(instrumentation, targets);
        final RestoreBatch batch = ACTIVE_RESTORE_BATCH.get();
        if (batch != null) {
            batch.enqueue(instrumentation, modifiable, false, onSuccess, failureWrapper);
            return;
        }
        if (!modifiable.isEmpty()) {
            try {
                retransformWithFallback(instrumentation, modifiable);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw failureWrapper != null
                        ? failureWrapper.apply(failure)
                        : new IllegalStateException("Hook restoration failed", failure);
            }
        }
        if (onSuccess != null) {
            onSuccess.run();
        }
    }

    /**
     * Best-effort restoration: enqueues {@code targets} into the active {@link RestoreBatch} when
     * open, or runs {@link #retransformBestEffort} immediately. Non-fatal restoration failures are
     * swallowed; fatal errors always propagate.
     *
     * @param instrumentation active instrumentation
     * @param targets classes to restore
     */
    public static void restoreBestEffortOrDefer(
            final Instrumentation instrumentation, final Collection<Class<?>> targets) {
        Objects.requireNonNull(instrumentation, "instrumentation");
        final List<Class<?>> modifiable = collectModifiable(instrumentation, targets);
        if (modifiable.isEmpty()) {
            return;
        }
        final RestoreBatch batch = ACTIVE_RESTORE_BATCH.get();
        if (batch != null) {
            batch.enqueue(instrumentation, modifiable, true, null, null);
            return;
        }
        retransformBestEffort(instrumentation, modifiable);
    }

    /** @return {@code true} when the calling thread has an open exit restore batch */
    public static boolean isRestoreBatchActive() {
        return ACTIVE_RESTORE_BATCH.get() != null;
    }

    /**
     * Queues {@code action} to run after the active {@link RestoreBatch} flushes, or executes it
     * immediately when no restore batch is open on the calling thread.
     *
     * @param action post-restore callback
     */
    public static void afterRestore(final Runnable action) {
        Objects.requireNonNull(action, "action");
        final RestoreBatch batch = ACTIVE_RESTORE_BATCH.get();
        if (batch != null) {
            batch.afterFlush(action);
            return;
        }
        action.run();
    }

    /**
     * Opens a thread-scoped exit restore batch so closing multiple hooks merges their modifiable
     * target classes into one {@code retransformClasses} call per underlying
     * {@link Instrumentation}.
     *
     * @param identityNormalizer maps wrapper {@link Instrumentation} instances to their shared base
     * @return the open restore batch
     */
    public static RestoreBatch beginRestoreBatch(final Function<Instrumentation, Instrumentation> identityNormalizer) {
        Objects.requireNonNull(identityNormalizer, "identityNormalizer");
        final RestoreBatch previous = ACTIVE_RESTORE_BATCH.get();
        final RestoreBatch batch = new RestoreBatch(previous, identityNormalizer);
        ACTIVE_RESTORE_BATCH.set(batch);
        return batch;
    }

    /**
     * Collects distinct non-null modifiable classes in iteration order.
     *
     * @param instrumentation active instrumentation
     * @param targets candidate classes
     * @return distinct modifiable classes in iteration order
     */
    public static List<Class<?>> collectModifiable(
            final Instrumentation instrumentation, final Collection<Class<?>> targets) {
        if (targets == null || targets.isEmpty()) {
            return List.of();
        }
        final Set<Class<?>> unique = new LinkedHashSet<>(targets.size());
        for (final Class<?> target : targets) {
            if (target != null && instrumentation.isModifiableClass(target)) {
                unique.add(target);
            }
        }
        return unique.isEmpty() ? List.of() : List.copyOf(unique);
    }

    private static Exception propagateCheckedOrRuntime(final Throwable failure) {
        FatalErrors.rethrowIfFatal(failure);
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof Exception exception) {
            return exception;
        }
        return new IllegalStateException("Class retransformation failed", failure);
    }

    /**
     * Thread-scoped collector for batched exit restoration across multiple closing hooks.
     */
    public static final class RestoreBatch implements AutoCloseable {

        private final RestoreBatch previous;
        private final Function<Instrumentation, Instrumentation> identityNormalizer;
        private final List<RestoreItem> items = new ArrayList<>();
        private final List<Runnable> afterFlushActions = new ArrayList<>();
        private Object currentOwner;
        private boolean currentOwnerEnqueued;

        private RestoreBatch(
                final RestoreBatch previous, final Function<Instrumentation, Instrumentation> identityNormalizer) {
            this.previous = previous;
            this.identityNormalizer = identityNormalizer;
        }

        /**
         * Associates subsequent {@code restoreOrDefer} calls with {@code owner}.
         *
         * @param owner the closing handle or hook identifier
         */
        public void beginOwner(final Object owner) {
            this.currentOwner = owner;
            this.currentOwnerEnqueued = false;
        }

        /**
         * Ends association with the current owner.
         *
         * @return {@code true} if the owner queued at least one deferred restore item
         */
        public boolean endOwner() {
            final boolean enqueued = this.currentOwnerEnqueued;
            this.currentOwner = null;
            this.currentOwnerEnqueued = false;
            return enqueued;
        }

        /**
         * Drops queued items belonging to {@code owner} (e.g. when its close prologue threw).
         *
         * @param owner the closing handle or hook identifier
         */
        public void discardOwner(final Object owner) {
            items.removeIf(item -> item.owner == owner);
        }

        private void afterFlush(final Runnable action) {
            afterFlushActions.add(action);
        }

        private void enqueue(
                final Instrumentation instrumentation,
                final List<Class<?>> targets,
                final boolean bestEffort,
                final Runnable onSuccess,
                final Function<Throwable, RuntimeException> failureWrapper) {
            final Instrumentation base = identityNormalizer.apply(instrumentation);
            items.add(new RestoreItem(
                    currentOwner, base, instrumentation, targets, bestEffort, onSuccess, failureWrapper));
            currentOwnerEnqueued = true;
        }

        /**
         * Flushes all queued restore items: executes one batched {@code retransformClasses} per
         * underlying {@link Instrumentation} (falling back per-class on non-fatal error), invokes
         * each item's {@code onSuccess} callback when its targets succeeded, and reports any
         * per-owner failure via {@code onOwnerFailure}.
         *
         * @param onOwnerSuccess called for each distinct owner whose queued items all succeeded
         * @param onOwnerFailure called for each distinct owner that had a non-fatal failure
         */
        public void flush(final Consumer<Object> onOwnerSuccess, final Consumer<Object> onOwnerFailure) {
            if (items.isEmpty() && afterFlushActions.isEmpty()) {
                return;
            }
            // Group distinct targets per underlying Instrumentation in registration order.
            final Map<Instrumentation, GatewayGroup> groups = new IdentityHashMap<>();
            final List<GatewayGroup> orderedGroups = new ArrayList<>();
            for (final RestoreItem item : items) {
                if (item.targets.isEmpty()) {
                    continue;
                }
                GatewayGroup group = groups.get(item.baseInstrumentation);
                if (group == null) {
                    group = new GatewayGroup(item.invokeInstrumentation);
                    groups.put(item.baseInstrumentation, group);
                    orderedGroups.add(group);
                }
                group.targets.addAll(item.targets);
            }

            // Execute one batch retransform per Instrumentation; on failure, fall back per-class.
            final Map<Instrumentation, Map<Class<?>, Throwable>> failuresByBase = new IdentityHashMap<>();
            for (final GatewayGroup group : orderedGroups) {
                final Instrumentation base = identityNormalizer.apply(group.invokeInstrumentation);
                final List<Class<?>> modifiable = collectModifiable(group.invokeInstrumentation, group.targets);
                if (modifiable.isEmpty()) {
                    continue;
                }
                final Class<?>[] array = modifiable.toArray(Class<?>[]::new);
                try {
                    group.invokeInstrumentation.retransformClasses(array);
                } catch (final Throwable batchFailure) {
                    FatalErrors.rethrowIfFatal(batchFailure);
                    final Map<Class<?>, Throwable> classFailures = new LinkedHashMap<>();
                    if (array.length == 1) {
                        classFailures.put(array[0], batchFailure);
                    } else {
                        for (final Class<?> target : array) {
                            try {
                                group.invokeInstrumentation.retransformClasses(target);
                            } catch (final Throwable singleFailure) {
                                FatalErrors.rethrowIfFatal(singleFailure);
                                classFailures.put(target, singleFailure);
                            }
                        }
                    }
                    if (!classFailures.isEmpty()) {
                        failuresByBase.put(base, classFailures);
                    }
                }
            }

            // Settle per-owner outcomes in close order.
            final Map<Object, Boolean> ownerFailed = new IdentityHashMap<>();
            final List<Object> ownerOrder = new ArrayList<>();
            for (final RestoreItem item : items) {
                if (item.owner != null && !ownerFailed.containsKey(item.owner)) {
                    ownerFailed.put(item.owner, Boolean.FALSE);
                    ownerOrder.add(item.owner);
                }
                Throwable itemFailure = null;
                if (!item.bestEffort) {
                    final Map<Class<?>, Throwable> classFailures = failuresByBase.get(item.baseInstrumentation);
                    if (classFailures != null) {
                        for (final Class<?> target : item.targets) {
                            final Throwable failure = classFailures.get(target);
                            if (failure != null) {
                                itemFailure = FatalErrors.mergeForCleanup(itemFailure, failure);
                            }
                        }
                    }
                }
                if (itemFailure != null) {
                    if (item.owner != null) {
                        ownerFailed.put(item.owner, Boolean.TRUE);
                    }
                } else if (item.onSuccess != null) {
                    try {
                        item.onSuccess.run();
                    } catch (final Throwable callbackFailure) {
                        FatalErrors.rethrowIfFatal(callbackFailure);
                        if (item.owner != null) {
                            ownerFailed.put(item.owner, Boolean.TRUE);
                        }
                    }
                }
            }

            for (final Object owner : ownerOrder) {
                if (Boolean.TRUE.equals(ownerFailed.get(owner))) {
                    if (onOwnerFailure != null) {
                        onOwnerFailure.accept(owner);
                    }
                } else {
                    if (onOwnerSuccess != null) {
                        onOwnerSuccess.accept(owner);
                    }
                }
            }
            items.clear();
            if (!afterFlushActions.isEmpty()) {
                final List<Runnable> actions = List.copyOf(afterFlushActions);
                afterFlushActions.clear();
                for (final Runnable action : actions) {
                    try {
                        action.run();
                    } catch (final Throwable callbackFailure) {
                        FatalErrors.rethrowIfFatal(callbackFailure);
                    }
                }
            }
        }

        @Override
        public void close() {
            if (previous == null) {
                ACTIVE_RESTORE_BATCH.remove();
            } else {
                ACTIVE_RESTORE_BATCH.set(previous);
            }
        }

        private static final class GatewayGroup {
            private final Instrumentation invokeInstrumentation;
            private final Set<Class<?>> targets = new LinkedHashSet<>();

            private GatewayGroup(final Instrumentation invokeInstrumentation) {
                this.invokeInstrumentation = invokeInstrumentation;
            }
        }

        private record RestoreItem(
                Object owner,
                Instrumentation baseInstrumentation,
                Instrumentation invokeInstrumentation,
                List<Class<?>> targets,
                boolean bestEffort,
                Runnable onSuccess,
                Function<Throwable, RuntimeException> failureWrapper) {}
    }
}
