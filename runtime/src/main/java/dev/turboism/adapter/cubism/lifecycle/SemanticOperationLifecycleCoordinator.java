package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.hook.SemanticOperationHooks;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Runtime-owned lifecycle coordinator shared by typed model and Editor operations. */
public final class SemanticOperationLifecycleCoordinator implements AutoCloseable {

    private static final ThreadLocal<Map<CubismOperation, Integer>> ACTIVE_ON_THREAD =
            ThreadLocal.withInitial(() -> new EnumMap<>(CubismOperation.class));
    private static final ThreadLocal<DeferredSemanticScope> DEFERRED_SEMANTIC_SCOPE = new ThreadLocal<>();

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final AtomicLong sequence = new AtomicLong();
    private final ThreadLocal<EnumSet<CubismOperation>> active =
            ThreadLocal.withInitial(() -> EnumSet.noneOf(CubismOperation.class));

    /** Creates a coordinator with the standard bounded callback executor. */
    public SemanticOperationLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /** Creates a coordinator with an explicit bounded callback executor. */
    public SemanticOperationLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Semantic operation",
                executors,
                "Semantic lifecycle already belongs to another Runtime event broker.",
                "Cubism semantic lifecycle hook failed safely: ",
                PluginHooks::descriptor,
                PluginHooks::logger,
                LifecycleRegistrationSupport.REQUIRE_NON_BLANK_PLUGIN_ID);
    }

    /** Attaches the session event broker used by the preview plugin runtime. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        registrations.attachEventBroker(broker);
    }

    /** {@return whether any legacy plugin hooks are currently registered} */
    public boolean hasLegacyHooks() {
        return registrations.hasRegistrations();
    }

    /**
     * Registers a listener notified whenever legacy plugin hook registrations change.
     *
     * @param listener callback invoked after hook registrations are added, removed, or cleared
     */
    public void addLegacyHookChangeListener(final Runnable listener) {
        registrations.addRegistrationListener(listener);
    }

    /** Replaces one plugin's hook entrypoints. */
    public void register(final PluginHooks plugin) {
        registrations.register(plugin);
    }

    void register(final Object token, final PluginHooks plugin) {
        registrations.register(token, plugin);
    }

    /** Removes one plugin and quiesces its accepted callbacks. */
    public void unregister(final String pluginId) {
        registrations.unregister(pluginId);
    }

    void unregister(final String pluginId, final Object token) {
        registrations.unregister(pluginId, token);
    }

    /**
     * Runs one operation and compares authoritative state before and after it.
     * {@code on} is emitted only when the two immutable snapshots differ.
     */
    public <T> void runComparing(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Supplier<T> state,
            final Runnable invocation) {
        final Supplier<T> snapshot = Objects.requireNonNull(state, "state");
        run(operation, origin, subjectId, Optional.empty(), () -> {
            final T before = snapshot.get();
            Objects.requireNonNull(invocation, "invocation").run();
            return !Objects.equals(before, snapshot.get());
        });
    }

    /**
     * Compares current state with an immutable requested final state without a
     * post-invocation read. Use only when normal completion guarantees that state.
     */
    public <T> void runComparingTo(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Supplier<T> state,
            final T finalState,
            final Runnable invocation) {
        final Supplier<T> snapshot = Objects.requireNonNull(state, "state");
        run(operation, origin, subjectId, Optional.empty(), () -> {
            final T before = snapshot.get();
            Objects.requireNonNull(invocation, "invocation").run();
            return !Objects.equals(before, finalState);
        });
    }

    /** Runs one operation whose normal completion is itself the confirmed semantic fact. */
    public void runConfirmed(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Runnable invocation) {
        run(operation, origin, subjectId, Optional.empty(), () -> {
            Objects.requireNonNull(invocation, "invocation").run();
            return true;
        });
    }

    /**
     * Runs one operation whose confirmation is decided by its returned result, containing all
     * event-publication failures so an observer error never alters the caller's result.
     *
     * @param <T> result type returned by the invocation
     * @param operation semantic operation being executed
     * @param origin origin of the operation
     * @param subjectId optional stable subject identifier for the operation
     * @param invocation action executing the operation and producing its result
     * @param confirmedPredicate predicate deciding whether the returned result confirms the operation
     * @return the result returned by {@code invocation}
     */
    public <T> T runWithOutcome(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Supplier<T> invocation,
            final Predicate<T> confirmedPredicate) {
        final CubismOperation semantic = Objects.requireNonNull(operation, "operation");
        final CubismOperationOrigin eventOrigin = Objects.requireNonNull(origin, "origin");
        final Optional<String> eventSubject = Objects.requireNonNull(subjectId, "subjectId");
        final Supplier<T> action = Objects.requireNonNull(invocation, "invocation");
        final Predicate<T> isConfirmed = Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        final EnumSet<CubismOperation> operations = active.get();
        final boolean addedToInstance = operations.add(semantic);
        enterThreadOperation(semantic);
        final CubismOperationEvent event = addedToInstance
                ? new CubismOperationEvent(
                        sequence.incrementAndGet(), semantic, eventOrigin, eventSubject, Optional.empty())
                : null;
        boolean settled = false;
        try {
            if (event != null) {
                publishBeforeSafely(event);
            }
            try {
                final T result = action.get();
                if (event != null) {
                    final boolean confirmed = isConfirmed.test(result);
                    settled = true;
                    publishAfterSafely(event, confirmed);
                }
                return result;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                if (event != null && !settled) {
                    publishAfterSafely(event, false);
                }
                throw failure;
            }
        } finally {
            leaveThreadOperation(semantic);
            if (addedToInstance) {
                operations.remove(semantic);
            }
            if (operations.isEmpty()) {
                active.remove();
            }
        }
    }

    /**
     * Runs one event-driven asynchronous operation whose confirmation is decided when its returned
     * {@link CompletionStage} completes normally, publishing {@code Before} prior to initiation and
     * {@code On}/{@code After} upon normal completion while forwarding cancellation upstream.
     *
     * @param <T> result type produced by the returned stage
     * @param operation semantic operation being executed
     * @param origin origin of the operation
     * @param subjectId optional stable subject identifier for the operation
     * @param invocation action initiating the asynchronous operation
     * @param confirmedPredicate predicate deciding whether the completed result confirms the operation
     * @return a completion stage completing with the underlying stage's outcome
     */
    public <T> CompletionStage<T> runAsyncWithOutcome(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Supplier<? extends CompletionStage<T>> invocation,
            final Predicate<T> confirmedPredicate) {
        final CubismOperation semantic = Objects.requireNonNull(operation, "operation");
        final CubismOperationOrigin eventOrigin = Objects.requireNonNull(origin, "origin");
        final Optional<String> eventSubject = Objects.requireNonNull(subjectId, "subjectId");
        final Supplier<? extends CompletionStage<T>> action = Objects.requireNonNull(invocation, "invocation");
        final Predicate<T> isConfirmed = Objects.requireNonNull(confirmedPredicate, "confirmedPredicate");
        final EnumSet<CubismOperation> operations = active.get();
        final boolean addedToInstance = operations.add(semantic);
        enterThreadOperation(semantic);
        final CubismOperationEvent event = addedToInstance
                ? new CubismOperationEvent(
                        sequence.incrementAndGet(), semantic, eventOrigin, eventSubject, Optional.empty())
                : null;
        final CompletionStage<T> stage;
        try {
            if (event != null) {
                publishBeforeSafely(event);
            }
            stage = Objects.requireNonNull(action.get(), "stage");
        } finally {
            leaveThreadOperation(semantic);
            if (addedToInstance) {
                operations.remove(semantic);
            }
            if (operations.isEmpty()) {
                active.remove();
            }
        }
        final CompletableFuture<T> upstream = stage.toCompletableFuture();
        final CompletableFuture<T> wrapped = new CompletableFuture<>();
        upstream.whenComplete((result, failure) -> {
            if (failure != null) {
                wrapped.completeExceptionally(failure);
                return;
            }
            if (event != null) {
                publishAfterSafely(event, isConfirmed.test(result));
            }
            wrapped.complete(result);
        });
        wrapped.whenComplete((ignored, failure) -> {
            if (wrapped.isCancelled()) {
                upstream.cancel(false);
            }
        });
        return wrapped;
    }

    /**
     * Installs a deferred semantic wrapper for the current thread so a veto-guarded write
     * coordinator can enter the semantic lifecycle only after {@code BeforeVeto} admits the
     * operation, ensuring a vetoed write emits zero derived semantic lifecycle phases.
     *
     * @param <T> return type of the wrapped action
     * @param wrapper operator that wraps the admitted execution supplier (for example with
     *     {@link #runWithOutcome})
     * @param action veto-guarded write entry point that will invoke
     *     {@link #invokeDeferredSemanticWrapper} after admission
     * @return the result returned by {@code action}
     */
    public static <T> T withDeferredSemanticWrapper(
            final Function<Supplier<Object>, Object> wrapper, final Supplier<T> action) {
        Objects.requireNonNull(wrapper, "wrapper");
        Objects.requireNonNull(action, "action");
        final DeferredSemanticScope previous = DEFERRED_SEMANTIC_SCOPE.get();
        DEFERRED_SEMANTIC_SCOPE.set(new DeferredSemanticScope(wrapper));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                DEFERRED_SEMANTIC_SCOPE.remove();
            } else {
                DEFERRED_SEMANTIC_SCOPE.set(previous);
            }
        }
    }

    /**
     * Claims any active thread-local deferred semantic wrapper installed by
     * {@link #withDeferredSemanticWrapper} and executes {@code admittedExecution} inside it, or
     * executes {@code admittedExecution} directly when no unclaimed wrapper is active.
     *
     * @param <T> return type of the admitted execution
     * @param admittedExecution write execution admitted by {@code BeforeVeto}
     * @return the result returned by {@code admittedExecution}
     */
    public static <T> T invokeDeferredSemanticWrapper(final Supplier<T> admittedExecution) {
        Objects.requireNonNull(admittedExecution, "admittedExecution");
        final DeferredSemanticScope scope = claimDeferredSemanticScope();
        if (scope == null) {
            return admittedExecution.get();
        }
        final AtomicReference<T> resultRef = new AtomicReference<>();
        scope.wrap(() -> {
            final T result = admittedExecution.get();
            resultRef.set(result);
            return result;
        });
        return resultRef.get();
    }

    private static DeferredSemanticScope claimDeferredSemanticScope() {
        final DeferredSemanticScope scope = DEFERRED_SEMANTIC_SCOPE.get();
        if (scope == null || !scope.claim()) {
            return null;
        }
        return scope;
    }

    /**
     * Returns whether the given semantic operation is currently active on the calling thread.
     *
     * @param operation the semantic operation to check
     * @return {@code true} if the operation is active on the current thread
     */
    public static boolean isActiveOnCurrentThread(final CubismOperation operation) {
        Objects.requireNonNull(operation, "operation");
        final Map<CubismOperation, Integer> counts = ACTIVE_ON_THREAD.get();
        final boolean present = counts.getOrDefault(operation, 0) > 0;
        if (counts.isEmpty()) {
            ACTIVE_ON_THREAD.remove();
        }
        return present;
    }

    private static void enterThreadOperation(final CubismOperation operation) {
        final Map<CubismOperation, Integer> counts = ACTIVE_ON_THREAD.get();
        counts.merge(operation, 1, Integer::sum);
    }

    private static void leaveThreadOperation(final CubismOperation operation) {
        final Map<CubismOperation, Integer> counts = ACTIVE_ON_THREAD.get();
        final Integer current = counts.get(operation);
        if (current == null || current <= 1) {
            counts.remove(operation);
        } else {
            counts.put(operation, current - 1);
        }
        if (counts.isEmpty()) {
            ACTIVE_ON_THREAD.remove();
        }
    }

    /**
     * Publishes one already-performed host edit as a confirmed semantic operation.
     *
     * <p>Use this for an edit the Cubism user interface performed and Turboism only observed. The
     * invocation is not owned by this coordinator, so only the {@code on} and {@code after} phases
     * are produced, and only when the observer established the operation from an exact native
     * entry. The same recursion guard as {@link #runComparing} applies, so an observation that
     * re-enters an active operation on the same thread fails closed instead of nesting.</p>
     *
     * @param operation the semantical operation the observation proved
     * @param origin the best-known source of the observed edit
     * @param subjectId optional Turboism-owned object identity the edit applies to
     */
    public void publishObserved(
            final CubismOperation operation, final CubismOperationOrigin origin, final Optional<String> subjectId) {
        publishObserved(operation, origin, subjectId, Optional.empty());
    }

    /**
     * Publishes one already-performed host edit as a confirmed semantic operation, carrying the
     * presentation label the observation established.
     *
     * <p>The label is presentation only. It is never an identity and never proof of what the
     * operation changed, so a caller that cannot read an exact label must pass
     * {@link Optional#empty()} rather than a value derived from a native name.</p>
     *
     * @param operation the semantical operation the observation proved
     * @param origin the best-known source of the observed edit
     * @param subjectId optional Turboism-owned object identity the edit applies to
     * @param label optional human-readable name of the observed edit
     */
    public void publishObserved(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Optional<String> label) {
        final CubismOperation semantic = Objects.requireNonNull(operation, "operation");
        final EnumSet<CubismOperation> operations = active.get();
        if (!operations.add(semantic)) {
            throw new IllegalStateException("Recursive Cubism semantic lifecycle is not allowed: " + semantic.id());
        }
        final CubismOperationEvent event = new CubismOperationEvent(
                sequence.incrementAndGet(),
                semantic,
                Objects.requireNonNull(origin, "origin"),
                Objects.requireNonNull(subjectId, "subjectId"),
                Objects.requireNonNull(label, "label"));
        try {
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                broker.publishRuntime(new CubismOperationLifecycleEvent.On(event));
                publishModelUpdateOn(broker, event);
                broker.publishRuntime(new CubismOperationLifecycleEvent.After(event, true));
                publishModelUpdateAfter(broker, event, true);
                return;
            }
            publishCompletion(event, true);
        } finally {
            operations.remove(semantic);
            if (operations.isEmpty()) active.remove();
        }
    }

    /**
     * Publishes the observed start of one native edit Turboism is watching.
     *
     * <p>This is the only phase available before the host mutates the model, so the operation is the
     * conservative generic editor command and the label is a native name the host showed: neither is
     * evidence of what the edit will change. The specific operation follows when the observer
     * decodes the committed entry and calls {@link #publishObserved}, which is the call that
     * actually establishes facts. An edit that never reaches undo therefore reports a start and no
     * confirmation, which is the truth.</p>
     *
     * <p>No recursion guard is taken here: the guard exists to stop an operation nesting inside
     * another, and this call only opens a frame. It is also how a hook that fires during a Turboism
     * authoring transaction is suppressed before it reaches this method.</p>
     *
     * @param label optional native edit name, presented but never treated as an identity
     */
    public void publishObservedStart(final Optional<String> label) {
        final CubismOperationEvent event = new CubismOperationEvent(
                sequence.incrementAndGet(),
                CubismOperation.EXECUTE_EDITOR_COMMAND,
                CubismOperationOrigin.HOST_UI,
                Optional.empty(),
                Objects.requireNonNull(label, "label"));
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker == null) return;
        broker.publishRuntimeSync(new CubismOperationLifecycleEvent.Before(event));
        publishModelUpdateBefore(broker, event);
    }

    private void run(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final Optional<String> label,
            final Supplier<Boolean> invocation) {
        final CubismOperation semantic = Objects.requireNonNull(operation, "operation");
        final EnumSet<CubismOperation> operations = active.get();
        if (!operations.add(semantic)) {
            throw new IllegalStateException("Recursive Cubism semantic lifecycle is not allowed: " + semantic.id());
        }
        enterThreadOperation(semantic);
        final CubismOperationEvent event = new CubismOperationEvent(
                sequence.incrementAndGet(),
                semantic,
                Objects.requireNonNull(origin, "origin"),
                Objects.requireNonNull(subjectId, "subjectId"),
                Objects.requireNonNull(label, "label"));
        try {
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                broker.publishRuntimeSync(new CubismOperationLifecycleEvent.Before(event));
                publishModelUpdateBefore(broker, event);
            } else {
                invokeBefore(event);
            }
            final boolean confirmed =
                    Objects.requireNonNull(invocation, "invocation").get();
            if (broker != null) {
                if (confirmed) {
                    broker.publishRuntime(new CubismOperationLifecycleEvent.On(event));
                    publishModelUpdateOn(broker, event);
                }
                broker.publishRuntime(new CubismOperationLifecycleEvent.After(event, confirmed));
                publishModelUpdateAfter(broker, event, confirmed);
            } else {
                publishCompletion(event, confirmed);
            }
        } finally {
            leaveThreadOperation(semantic);
            operations.remove(semantic);
            if (operations.isEmpty()) active.remove();
        }
    }

    private void publishBeforeSafely(final CubismOperationEvent event) {
        try {
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                broker.publishRuntimeSync(new CubismOperationLifecycleEvent.Before(event));
                publishModelUpdateBefore(broker, event);
                return;
            }
            invokeBefore(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishAfterSafely(final CubismOperationEvent event, final boolean confirmed) {
        try {
            final RuntimeEventBroker broker = registrations.eventBroker();
            if (broker != null) {
                if (confirmed) {
                    broker.publishRuntime(new CubismOperationLifecycleEvent.On(event));
                    publishModelUpdateOn(broker, event);
                }
                broker.publishRuntime(new CubismOperationLifecycleEvent.After(event, confirmed));
                publishModelUpdateAfter(broker, event, confirmed);
                return;
            }
            publishCompletion(event, confirmed);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static void publishModelUpdateBefore(final RuntimeEventBroker broker, final CubismOperationEvent event) {
        if (event.operation() == CubismOperation.UPDATE_MODEL) {
            broker.publishRuntimeSync(new ModelUpdateEvent.Before(event));
        }
    }

    private static void publishModelUpdateOn(final RuntimeEventBroker broker, final CubismOperationEvent event) {
        if (event.operation() == CubismOperation.UPDATE_MODEL) {
            broker.publishRuntime(new ModelUpdateEvent.On(event));
        }
    }

    private static void publishModelUpdateAfter(
            final RuntimeEventBroker broker, final CubismOperationEvent event, final boolean confirmed) {
        if (event.operation() == CubismOperation.UPDATE_MODEL) {
            broker.publishRuntime(new ModelUpdateEvent.After(event, confirmed));
        }
    }

    @SuppressWarnings("deprecation") // Dispatches legacy SemanticOperationHooks in standalone mode
    private void invokeBefore(final CubismOperationEvent event) {
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            for (SemanticOperationHooks hook : plugin.entrypoints()) {
                try {
                    hook.beforeCubismOperation(event);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    registrations.logHookFailure(plugin, "beforeCubismOperation", failure);
                }
            }
        }
    }

    @SuppressWarnings("deprecation") // Dispatches legacy SemanticOperationHooks in standalone mode
    private void publishCompletion(final CubismOperationEvent event, final boolean confirmed) {
        registrations.publishAsync(
                event.operation().id(),
                PluginHooks::observeAllowed,
                PluginHooks::entrypoints,
                confirmed,
                "onCubismOperationConfirmed",
                hook -> hook.onCubismOperationConfirmed(event),
                "afterCubismOperation",
                hook -> hook.afterCubismOperation(event));
    }

    /** Waits for callbacks already accepted by bounded plugin executors. */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    /** Removes all hooks and shuts down callback executors. */
    @Override
    public void close() {
        registrations.close();
    }

    private static final class DeferredSemanticScope {
        private final Function<Supplier<Object>, Object> wrapper;
        private boolean claimed;

        private DeferredSemanticScope(final Function<Supplier<Object>, Object> wrapper) {
            this.wrapper = wrapper;
        }

        private boolean claim() {
            if (claimed) {
                return false;
            }
            claimed = true;
            return true;
        }

        private void wrap(final Supplier<Object> action) {
            final Object unused = wrapper.apply(action);
            if (unused == null) {
                return;
            }
        }
    }

    /** Ordered hook entrypoints and their permission-derived execution rights. */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings(
                    "deprecation") // Retains legacy SemanticOperationHooks entrypoints for standalone compatibility
            List<? extends SemanticOperationHooks> entrypoints,
            PluginLogger logger,
            boolean interceptAllowed,
            boolean observeAllowed) {
        /** Creates a fully enabled hook set for internal tests and trusted wiring. */
        @SuppressWarnings(
                "deprecation") // Retains legacy SemanticOperationHooks constructor for standalone compatibility
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends SemanticOperationHooks> entrypoints,
                final PluginLogger logger) {
            this(descriptor, entrypoints, logger, true, true);
        }

        /** Validates and snapshots one plugin's ordered hook entrypoints. */
        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            entrypoints = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
