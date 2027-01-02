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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Runtime-owned lifecycle coordinator shared by typed model and Editor operations. */
public final class SemanticOperationLifecycleCoordinator implements AutoCloseable {

    private static final ThreadLocal<Map<CubismOperation, Integer>> ACTIVE_ON_THREAD =
            ThreadLocal.withInitial(() -> new EnumMap<>(CubismOperation.class));

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final AtomicLong sequence = new AtomicLong();
    private final ThreadLocal<EnumSet<CubismOperation>> active =
            ThreadLocal.withInitial(() -> EnumSet.noneOf(CubismOperation.class));

    /** Creates a coordinator with the standard bounded callback executor. */
    public SemanticOperationLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /**
     * Creates a coordinator with an explicit bounded callback executor.
     *
     * @param executors the executors
     */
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

    /**
     * Attaches the session event broker used by the preview plugin runtime.
     *
     * @param broker the broker
     */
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

    /**
     * Replaces one plugin's hook entrypoints.
     *
     * @param plugin the plugin
     */
    public void register(final PluginHooks plugin) {
        registrations.register(plugin);
    }

    void register(final Object token, final PluginHooks plugin) {
        registrations.register(token, plugin);
    }

    /**
     * Removes one plugin and quiesces its accepted callbacks.
     *
     * @param pluginId the plugin id
     */
    public void unregister(final String pluginId) {
        registrations.unregister(pluginId);
    }

    void unregister(final String pluginId, final Object token) {
        registrations.unregister(pluginId, token);
    }

    /**
     * Runs one operation and compares authoritative state before and after it.
     * {@code on} is emitted only when the two immutable snapshots differ.
     *
     * @param <T> the element or value type
     * @param operation the operation
     * @param origin the origin
     * @param subjectId the subject id
     * @param state the state
     * @param invocation the invocation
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
     *
     * @param <T> the element or value type
     * @param operation the operation
     * @param origin the origin
     * @param subjectId the subject id
     * @param state the state
     * @param finalState the final state
     * @param invocation the invocation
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

    /**
     * Runs one operation whose normal completion is itself the confirmed semantic fact.
     *
     * @param operation the operation
     * @param origin the origin
     * @param subjectId the subject id
     * @param invocation the invocation
     */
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
     * Runs one operation whose confirmation boolean is returned by {@code invocation}, preserving
     * {@link #runComparing} failure semantics (emitting {@code before} without {@code after} when
     * {@code invocation} throws).
     *
     * @param operation the operation
     * @param origin the origin
     * @param subjectId the subject id
     * @param invocation action executing the operation and returning whether state changed
     */
    public void runComparingDeferred(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final BooleanSupplier invocation) {
        Objects.requireNonNull(invocation, "invocation");
        run(operation, origin, subjectId, Optional.empty(), invocation::getAsBoolean);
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
     * Prepares a deferred semantic operation lifecycle handle without publishing {@code Before}.
     *
     * <p>Callers activate the handle via {@link #activateBefore(DeferredInvocation)} once downstream
     * synchronous {@code BeforeVeto} checks admit the operation, and settle it via
     * {@link #complete(DeferredInvocation, boolean)}. If {@link #activateBefore(DeferredInvocation)}
     * is never called, {@link #complete(DeferredInvocation, boolean)} is a strict no-op and zero
     * {@code Before}, {@code On}, or {@code After} phases are emitted.</p>
     *
     * @param operation semantic operation being deferred
     * @param origin origin of the operation
     * @param subjectId optional stable subject identifier for the operation
     * @return deferred lifecycle handle tracking activation and settlement state
     */
    public DeferredInvocation beginDeferred(
            final CubismOperation operation, final CubismOperationOrigin origin, final Optional<String> subjectId) {
        return new DeferredInvocation(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(origin, "origin"),
                Objects.requireNonNull(subjectId, "subjectId"));
    }

    /**
     * Idempotently publishes {@link CubismOperationLifecycleEvent.Before} for a deferred
     * {@link DeferredInvocation} returned by {@link #beginDeferred}.
     *
     * <p>Calling this method on a {@code null}, already-activated, or already-settled handle is a
     * strict no-op.</p>
     *
     * @param invocation deferred handle to activate
     * @return {@code true} if this call transitioned the handle to the activated state
     */
    public boolean activateBefore(final DeferredInvocation invocation) {
        if (invocation == null || invocation.isSettled() || !invocation.tryMarkBeforePublished()) {
            return false;
        }
        final CubismOperationEvent event = new CubismOperationEvent(
                sequence.incrementAndGet(),
                invocation.operation(),
                invocation.origin(),
                invocation.subjectId(),
                Optional.empty());
        invocation.setEvent(event);
        publishBeforeSafely(event);
        return true;
    }

    /**
     * Settles an activated {@link DeferredInvocation}, publishing {@code On} (when {@code confirmed}
     * is {@code true}) followed by {@code After}.
     *
     * <p>A {@code null}, never-activated, or already-settled handle is a strict no-op.</p>
     *
     * @param invocation deferred handle returned by {@link #beginDeferred}
     * @param confirmed whether the operation was confirmed
     */
    public void complete(final DeferredInvocation invocation, final boolean confirmed) {
        if (invocation == null || !invocation.isBeforePublished() || !invocation.tryMarkSettled()) {
            return;
        }
        final CubismOperationEvent event = invocation.event();
        if (event != null) {
            publishAfterSafely(event, confirmed);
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
        boolean stageObtained = false;
        try {
            if (event != null) {
                publishBeforeSafely(event);
            }
            stage = Objects.requireNonNull(action.get(), "stage");
            stageObtained = true;
        } finally {
            if (!stageObtained && event != null) {
                publishAfterSafely(event, false);
            }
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
                if (event != null) {
                    publishAfterSafely(event, false);
                }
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

    /** Correlation handle for one deferred semantic operation lifecycle invocation. */
    public static final class DeferredInvocation {
        private final CubismOperation operation;
        private final CubismOperationOrigin origin;
        private final Optional<String> subjectId;
        private final AtomicBoolean beforePublished = new AtomicBoolean();
        private final AtomicBoolean settled = new AtomicBoolean();
        private final AtomicReference<CubismOperationEvent> event = new AtomicReference<>();

        private DeferredInvocation(
                final CubismOperation operation, final CubismOperationOrigin origin, final Optional<String> subjectId) {
            this.operation = operation;
            this.origin = origin;
            this.subjectId = subjectId;
        }

        /**
         * Returns the semantic operation associated with this handle.
         *
         * @return semantic operation
         */
        public CubismOperation operation() {
            return operation;
        }

        /**
         * Returns the origin associated with this handle.
         *
         * @return operation origin
         */
        public CubismOperationOrigin origin() {
            return origin;
        }

        /**
         * Returns the optional subject identifier associated with this handle.
         *
         * @return optional subject identifier
         */
        public Optional<String> subjectId() {
            return subjectId;
        }

        /**
         * Returns whether {@link CubismOperationLifecycleEvent.Before} has been activated for this
         * handle.
         *
         * @return {@code true} when {@code Before} was published via {@link #activateBefore}
         */
        public boolean isBeforePublished() {
            return beforePublished.get();
        }

        private boolean isSettled() {
            return settled.get();
        }

        private boolean tryMarkBeforePublished() {
            return beforePublished.compareAndSet(false, true);
        }

        private boolean tryMarkSettled() {
            return settled.compareAndSet(false, true);
        }

        private void setEvent(final CubismOperationEvent publishedEvent) {
            event.set(publishedEvent);
        }

        private CubismOperationEvent event() {
            return event.get();
        }
    }

    /**
     * Ordered hook entrypoints and their permission-derived execution rights.
     *
     * @param descriptor the descriptor
     * @param entrypoints the entrypoints
     * @param logger the logger
     * @param interceptAllowed whether intercept allowed is enabled
     * @param observeAllowed whether observe allowed is enabled
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings(
                    "deprecation") // Retains legacy SemanticOperationHooks entrypoints for standalone compatibility
            List<? extends SemanticOperationHooks> entrypoints,
            PluginLogger logger,
            boolean interceptAllowed,
            boolean observeAllowed) {
        /**
         * Creates a fully enabled hook set for internal tests and trusted wiring.
         *
         * @param descriptor the descriptor
         * @param entrypoints the entrypoints
         * @param logger the logger
         */
        @SuppressWarnings(
                "deprecation") // Retains legacy SemanticOperationHooks constructor for standalone compatibility
        public PluginHooks(
                final PluginDescriptor descriptor,
                final List<? extends SemanticOperationHooks> entrypoints,
                final PluginLogger logger) {
            this(descriptor, entrypoints, logger, true, true);
        }

        /**
         * Validates and snapshots one plugin's ordered hook entrypoints.
         *
         * @param descriptor the descriptor
         * @param entrypoints the entrypoints
         * @param logger the logger
         * @param interceptAllowed whether intercept allowed is enabled
         * @param observeAllowed whether observe allowed is enabled
         */
        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            entrypoints = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
