package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.toolbar.ProjectFileCompletionSource;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Runtime-owned before/on/after coordinator for model and animation file content. */
public final class ProjectFileLifecycleCoordinator implements ProjectFileCompletionSource, AutoCloseable {

    /** Operation prefix. */
    public static final String OPERATION_PREFIX = "cubism.project-content.";

    private static final String INTERNAL_OWNER_ID = "turboism.runtime.project-file-lifecycle";
    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final ProjectDocumentLifecycleEvents documentEvents = new ProjectDocumentLifecycleEvents();
    private final Object listenerLock = new Object();
    private final CopyOnWriteArrayList<Consumer<ProjectFileOperation>> beforeListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<ProjectFileOperationResult>> completionListeners =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ListenerBinding<ProjectFileOperation>> brokerBeforeBindings =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<ListenerBinding<ProjectFileOperationResult>> brokerCompletionBindings =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<InternalArchiveLifecycleListener> internalArchiveListeners =
            new CopyOnWriteArrayList<>();
    private volatile PluginEventOwnerKey internalOwner;

    /**
     * Internal runtime-only listener receiving full document archive paths during project file
     * lifecycle settlement without exposing paths on public SDK events.
     */
    public interface InternalArchiveLifecycleListener {
        /**
         * Called after a document archive has been opened successfully.
         *
         * @param documentId resolved document identifier
         * @param archivePath full local archive path
         * @param hostLoader optional Cubism host class loader
         */
        default void onDocumentOpened(final String documentId, final Path archivePath, final ClassLoader hostLoader) {}

        /**
         * Called after a document archive has been saved successfully.
         *
         * @param documentId resolved document identifier
         * @param savedArchivePath full local saved archive path
         */
        default void onDocumentSaved(final String documentId, final Path savedArchivePath) {}

        /**
         * Called after a document has been closed successfully.
         *
         * @param documentId resolved document identifier
         */
        default void onDocumentClosed(final String documentId) {}
    }

    /**
     * Registers an internal runtime-only document archive lifecycle listener.
     *
     * @param listener internal archive listener
     * @return registration handle that detaches the listener on close
     */
    public Registration registerInternalArchiveListener(final InternalArchiveLifecycleListener listener) {
        final InternalArchiveLifecycleListener target = Objects.requireNonNull(listener, "listener");
        internalArchiveListeners.add(target);
        final AtomicBoolean closed = new AtomicBoolean(false);
        return () -> {
            if (closed.compareAndSet(false, true)) {
                internalArchiveListeners.remove(target);
            }
        };
    }

    /**
     * Reports whether at least one internal runtime-only archive lifecycle listener is registered.
     *
     * @return {@code true} when internal archive listeners are registered
     */
    public boolean hasInternalArchiveListeners() {
        return !internalArchiveListeners.isEmpty();
    }

    /** Creates a new {@code ProjectFileLifecycleCoordinator} instance. */
    public ProjectFileLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

    /**
     * Creates a new {@code ProjectFileLifecycleCoordinator} instance.
     *
     * @param executors the executors
     */
    public ProjectFileLifecycleCoordinator(final PluginWorkExecutorRegistry executors) {
        this.registrations = new LifecycleRegistrationSupport<>(
                "Project-file",
                executors,
                "Project-file lifecycle already belongs to another Runtime event broker.",
                "Cubism project-file hook failed safely: ",
                PluginHooks::descriptor,
                PluginHooks::logger,
                LifecycleRegistrationSupport.REQUIRE_NON_NULL_PLUGIN_ID);
    }

    /**
     * Attaches the session event broker used by the preview plugin runtime.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker previous = registrations.eventBroker();
        registrations.attachEventBroker(broker);
        documentEvents.attachEventBroker(broker);
        if (previous == broker) {
            return;
        }
        synchronized (listenerLock) {
            final PluginEventOwnerKey owner = broker.pluginOwner(INTERNAL_OWNER_ID);
            internalOwner = owner;
            final List<ListenerBinding<ProjectFileOperation>> previousBefore = List.copyOf(brokerBeforeBindings);
            brokerBeforeBindings.clear();
            for (ListenerBinding<ProjectFileOperation> binding : previousBefore) {
                binding.registration().close();
                brokerBeforeBindings.add(bindBeforeListener(broker, owner, binding.listener()));
            }
            for (Consumer<ProjectFileOperation> listener : beforeListeners) {
                brokerBeforeBindings.add(bindBeforeListener(broker, owner, listener));
            }
            beforeListeners.clear();
            final List<ListenerBinding<ProjectFileOperationResult>> previousCompletion =
                    List.copyOf(brokerCompletionBindings);
            brokerCompletionBindings.clear();
            for (ListenerBinding<ProjectFileOperationResult> binding : previousCompletion) {
                binding.registration().close();
                brokerCompletionBindings.add(bindCompletionListener(broker, owner, binding.listener()));
            }
            for (Consumer<ProjectFileOperationResult> listener : completionListeners) {
                brokerCompletionBindings.add(bindCompletionListener(broker, owner, listener));
            }
            completionListeners.clear();
        }
    }

    /**
     * Registers a plugin's model and animation file hooks, replacing any earlier registration under the
     * same plugin id and shutting down that plugin's pending callback queue first.
     *
     * @param plugin descriptor, hook lists and logger for the registering plugin
     * @throws NullPointerException when {@code plugin} is null
     */
    public void register(final PluginHooks plugin) {
        registrations.register(plugin);
    }

    void register(final Object token, final PluginHooks plugin) {
        registrations.register(token, plugin);
    }

    /**
     * Registers a runtime-owned synchronous before-phase listener.
     *
     * @param listener the listener
     */
    public void registerBeforeListener(final Consumer<ProjectFileOperation> listener) {
        final Consumer<ProjectFileOperation> target = Objects.requireNonNull(listener, "listener");
        synchronized (listenerLock) {
            final RuntimeEventBroker broker = registrations.eventBroker();
            final PluginEventOwnerKey owner = internalOwner;
            if (broker != null && owner != null) {
                brokerBeforeBindings.add(bindBeforeListener(broker, owner, target));
                return;
            }
            beforeListeners.add(target);
        }
    }

    /**
     * Detaches a runtime before-phase listener when its owner closes.
     *
     * @param listener the listener
     */
    public void unregisterBeforeListener(final Consumer<ProjectFileOperation> listener) {
        final Consumer<ProjectFileOperation> target = Objects.requireNonNull(listener, "listener");
        synchronized (listenerLock) {
            for (ListenerBinding<ProjectFileOperation> binding : brokerBeforeBindings) {
                if (binding.listener().equals(target)) {
                    brokerBeforeBindings.remove(binding);
                    binding.registration().close();
                    return;
                }
            }
            beforeListeners.remove(target);
        }
    }

    /** Registers a runtime-owned synchronous completion listener. */
    @Override
    public void registerCompletionListener(final Consumer<ProjectFileOperationResult> listener) {
        final Consumer<ProjectFileOperationResult> target = Objects.requireNonNull(listener, "listener");
        synchronized (listenerLock) {
            final RuntimeEventBroker broker = registrations.eventBroker();
            final PluginEventOwnerKey owner = internalOwner;
            if (broker != null && owner != null) {
                brokerCompletionBindings.add(bindCompletionListener(broker, owner, target));
                return;
            }
            completionListeners.add(target);
        }
    }

    /** Detaches a runtime completion listener when its owner closes. */
    @Override
    public void unregisterCompletionListener(final Consumer<ProjectFileOperationResult> listener) {
        final Consumer<ProjectFileOperationResult> target = Objects.requireNonNull(listener, "listener");
        synchronized (listenerLock) {
            for (ListenerBinding<ProjectFileOperationResult> binding : brokerCompletionBindings) {
                if (binding.listener().equals(target)) {
                    brokerCompletionBindings.remove(binding);
                    binding.registration().close();
                    return;
                }
            }
            completionListeners.remove(target);
        }
    }

    /**
     * Removes every registration owned by the given plugin id and shuts down its callback queue.
     * Runtime completion listeners are unaffected. Unknown ids are ignored.
     *
     * @param pluginId id of the plugin to detach
     * @throws NullPointerException when {@code pluginId} is null
     */
    public void unregister(final String pluginId) {
        registrations.unregister(pluginId);
    }

    void unregister(final String pluginId, final Object token) {
        registrations.unregister(pluginId, token);
    }

    /**
     * Executes the synchronous before phase and returns a correlation object for completion.
     *
     * @param operation the operation
     * @return the begin
     */
    @SuppressWarnings("deprecation") // Dispatches legacy ModelFileHooks/AnimationFileHooks in standalone mode
    public Invocation begin(final ProjectFileOperation operation) {
        final ProjectFileOperation request = Objects.requireNonNull(operation, "operation");
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final Optional<String> veto =
                    broker.publishRuntimeCancellableScoped(ProjectFileLifecycleEvent.BeforeVeto.class, () -> {
                        final ProjectFileLifecycleEvent.BeforeVeto.Callback callback =
                                ProjectFileLifecycleEvent.BeforeVeto.openCallback(request);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public ProjectFileLifecycleEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
            if (veto.isPresent()) {
                return new Invocation(request, veto);
            }
            DeferredSemanticLifecycleScope.activateBeforeIfPresent();
            documentEvents.before(request);
            broker.publishRuntimeSync(new ProjectFileLifecycleEvent.Before(request));
            return new Invocation(request);
        }
        for (Consumer<ProjectFileOperation> listener : beforeListeners) {
            try {
                listener.accept(request);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Runtime before listeners fail open and must not block host file operations.
            }
        }
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            if (request.kind() == ProjectContentKind.MODEL) {
                for (ModelFileHooks hook : plugin.modelHooks()) {
                    invokeBeforeModel(plugin, hook, request);
                }
            } else if (request.kind() == ProjectContentKind.ANIMATION) {
                for (AnimationFileHooks hook : plugin.animationHooks()) {
                    invokeBeforeAnimation(plugin, hook, request);
                }
            }
        }
        return new Invocation(request);
    }

    /**
     * Publishes a successful on phase when applicable, followed by after in all cases.
     *
     * <p>A vetoed invocation is short-circuited here: the synchronous {@code BeforeVeto} already
     * settled the operation, so no {@code On}, {@code After}, or derived
     * {@code ProjectDocumentLifecycleEvent} / {@code CubismOperationLifecycleEvent} phase is
     * published and no legacy plugin hook runs.</p>
     *
     * @param invocation the invocation
     * @param content the content
     * @param succeeded whether succeeded is enabled
     * @param failure the failure
     */
    public void complete(
            final Invocation invocation,
            final ProjectContentSnapshot content,
            final boolean succeeded,
            final Throwable failure) {
        complete(invocation, content, succeeded, failure, null, null);
    }

    /**
     * Publishes a successful on phase when applicable, followed by after in all cases, and notifies
     * internal runtime-only document archive listeners with the optional local archive path.
     *
     * @param invocation the invocation
     * @param content the content
     * @param succeeded whether succeeded is enabled
     * @param failure the failure
     * @param internalArchivePath optional runtime-only local archive path (never exposed on SDK events)
     * @param internalHostLoader optional Cubism host class loader
     */
    @SuppressWarnings("deprecation") // Dispatches legacy ModelFileHooks/AnimationFileHooks in standalone mode
    public void complete(
            final Invocation invocation,
            final ProjectContentSnapshot content,
            final boolean succeeded,
            final Throwable failure,
            final Path internalArchivePath,
            final ClassLoader internalHostLoader) {
        final Invocation current = Objects.requireNonNull(invocation, "invocation");
        if (current.isCancelled()) {
            return;
        }
        final ProjectContentSnapshot immutableContent = content;
        final ProjectFileOperationResult result = failure != null
                ? ProjectFileOperationResult.failed(current.operation(), immutableContent, failure)
                : succeeded
                        ? ProjectFileOperationResult.succeeded(
                                current.operation(), Objects.requireNonNull(immutableContent, "content"))
                        : ProjectFileOperationResult.rejected(current.operation(), immutableContent);
        final boolean completedSuccessfully = result.succeeded();
        if (completedSuccessfully && !internalArchiveListeners.isEmpty()) {
            notifyInternalArchiveListeners(
                    current.operation(), immutableContent, internalArchivePath, internalHostLoader);
        }
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            final java.util.Optional<String> resolvedContentId = immutableContent == null
                    ? java.util.Optional.empty()
                    : java.util.Optional.of(immutableContent.contentId());
            if (completedSuccessfully) {
                documentEvents.on(current.operation(), resolvedContentId);
            }
            documentEvents.after(current.operation(), resolvedContentId, completedSuccessfully);
            if (completedSuccessfully) {
                broker.publishRuntimeSync(new ProjectFileLifecycleEvent.On(
                        current.operation(), Objects.requireNonNull(immutableContent, "content")));
            }
            broker.publishRuntimeSync(new ProjectFileLifecycleEvent.After(result));
            return;
        }
        for (Consumer<ProjectFileOperationResult> listener : completionListeners) {
            try {
                listener.accept(result);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Runtime cleanup listeners fail open and must not block plugin callbacks.
            }
        }
        for (LifecycleRegistrationSupport.Registration<PluginHooks> registration : registrations.registrations()) {
            final PluginHooks plugin = registration.plugin();
            if (!plugin.observeAllowed()) continue;
            registrations.submit(registration, OPERATION_PREFIX + "lifecycle", () -> {
                if (current.operation().kind() == ProjectContentKind.MODEL) {
                    for (ModelFileHooks hook : plugin.modelHooks()) {
                        if (completedSuccessfully) {
                            invokeOnModel(plugin, hook, current.operation(), immutableContent);
                        }
                        invokeAfterModel(plugin, hook, current.operation(), result);
                    }
                } else if (current.operation().kind() == ProjectContentKind.ANIMATION) {
                    for (AnimationFileHooks hook : plugin.animationHooks()) {
                        if (completedSuccessfully) {
                            invokeOnAnimation(plugin, hook, current.operation(), immutableContent);
                        }
                        invokeAfterAnimation(plugin, hook, current.operation(), result);
                    }
                }
            });
        }
    }

    /**
     * Executes a menu-driven model reload command inside the full
     * {@link ProjectFileLifecycleEvent} lifecycle ({@code BeforeVeto} -> {@code Before} -> action
     * -> {@code On} -> {@code After}), coordinating with any ambient
     * {@link DeferredSemanticLifecycleScope}.
     *
     * @param <T> command result type
     * @param modelIdentity optional active model identifier
     * @param onVetoed supplier producing the rejected result when vetoed
     * @param action host command action to execute when admitted
     * @param succeededPredicate predicate classifying whether the action result succeeded
     * @return the vetoed or executed result
     */
    public <T> T runReloadCommandLifecycle(
            final Optional<String> modelIdentity,
            final Supplier<T> onVetoed,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(onVetoed, "onVetoed");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (ACTIVE_DEPTH.get() > 0) {
            return DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> normalizedId = modelIdentity.filter(id -> !id.isBlank());
        final ProjectFileOperation operation = new ProjectFileOperation(
                ProjectContentKind.MODEL,
                ProjectFileOperationType.OPEN,
                normalizedId,
                "Reload model",
                Optional.empty());
        final Invocation invocation = begin(operation);
        if (invocation.isCancelled()) {
            DeferredSemanticLifecycleScope.recordVeto();
            return onVetoed.get();
        }
        final ProjectContentSnapshot snapshot = new ProjectContentSnapshot(
                normalizedId.orElse("active-model"),
                "Reload model",
                ProjectContentKind.MODEL,
                Optional.empty(),
                normalizedId.map(List::of).orElse(List.of()));
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        boolean succeeded = false;
        Throwable failure = null;
        try {
            final T result = action.get();
            succeeded = succeededPredicate.test(result);
            return result;
        } catch (RuntimeException | Error error) {
            failure = error;
            throw error;
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
            complete(invocation, snapshot, succeeded, failure);
        }
    }

    /**
     * Blocks until every observer callback queued so far has finished. The before phase and the runtime
     * completion listeners are synchronous and so are already complete when their calls return.
     */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    @Override
    public void close() {
        registrations.close(() -> {
            synchronized (listenerLock) {
                beforeListeners.clear();
                completionListeners.clear();
                for (ListenerBinding<ProjectFileOperation> binding : brokerBeforeBindings) {
                    binding.registration().close();
                }
                brokerBeforeBindings.clear();
                for (ListenerBinding<ProjectFileOperationResult> binding : brokerCompletionBindings) {
                    binding.registration().close();
                }
                brokerCompletionBindings.clear();
                internalArchiveListeners.clear();
            }
        });
    }

    private void notifyInternalArchiveListeners(
            final ProjectFileOperation operation,
            final ProjectContentSnapshot content,
            final Path internalArchivePath,
            final ClassLoader internalHostLoader) {
        final String documentId = resolveDocumentId(operation, content);
        if (documentId == null || documentId.isBlank()) {
            return;
        }
        final ProjectFileOperationType type = operation.operation();
        for (final InternalArchiveLifecycleListener listener : internalArchiveListeners) {
            try {
                if (type == ProjectFileOperationType.OPEN && internalArchivePath != null) {
                    listener.onDocumentOpened(documentId, internalArchivePath, internalHostLoader);
                } else if (type == ProjectFileOperationType.SAVE && internalArchivePath != null) {
                    listener.onDocumentSaved(documentId, internalArchivePath);
                } else if (type == ProjectFileOperationType.CLOSE) {
                    listener.onDocumentClosed(documentId);
                }
            } catch (Throwable listenerFailure) {
                FatalErrors.rethrowIfFatal(listenerFailure);
                RuntimeDiagnostics.warn(
                        "document-archive",
                        "Internal archive lifecycle listener failed safely on " + type + ": "
                                + listenerFailure.getClass().getName());
            }
        }
    }

    private static String resolveDocumentId(
            final ProjectFileOperation operation, final ProjectContentSnapshot content) {
        if (content != null) {
            if (!content.documentIds().isEmpty()) {
                final String primary = content.documentIds().get(0);
                if (primary != null && !primary.isBlank()) {
                    return primary;
                }
            }
            if (content.contentId() != null && !content.contentId().isBlank()) {
                return content.contentId();
            }
        }
        return operation.contentId().orElse(null);
    }

    private static ListenerBinding<ProjectFileOperation> bindBeforeListener(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final Consumer<ProjectFileOperation> listener) {
        final Registration registration = broker.subscribe(
                owner,
                ProjectFileLifecycleEvent.Before.class,
                EventPriority.HIGHEST,
                event -> listener.accept(event.operation()));
        return new ListenerBinding<>(listener, registration);
    }

    private static ListenerBinding<ProjectFileOperationResult> bindCompletionListener(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final Consumer<ProjectFileOperationResult> listener) {
        final Registration registration = broker.subscribe(
                owner,
                ProjectFileLifecycleEvent.After.class,
                EventPriority.HIGHEST,
                event -> listener.accept(event.result()));
        return new ListenerBinding<>(listener, registration);
    }

    private record ListenerBinding<T>(Consumer<T> listener, Registration registration) {}

    @SuppressWarnings("deprecation") // Invokes legacy ModelFileHooks in standalone mode
    private void invokeBeforeModel(
            final PluginHooks plugin, final ModelFileHooks hook, final ProjectFileOperation operation) {
        try {
            switch (operation.operation()) {
                case CREATE -> hook.beforeCreateModel(operation);
                case OPEN -> hook.beforeOpenModel(operation);
                case SAVE -> hook.beforeSaveModel(operation);
                case CLOSE -> hook.beforeCloseModel(operation);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            registrations.logHookFailure(plugin, "before" + phaseName(operation) + "Model", failure);
        }
    }

    @SuppressWarnings("deprecation") // Invokes legacy AnimationFileHooks in standalone mode
    private void invokeBeforeAnimation(
            final PluginHooks plugin, final AnimationFileHooks hook, final ProjectFileOperation operation) {
        try {
            switch (operation.operation()) {
                case CREATE -> hook.beforeCreateAnimation(operation);
                case OPEN -> hook.beforeOpenAnimation(operation);
                case SAVE -> hook.beforeSaveAnimation(operation);
                case CLOSE -> hook.beforeCloseAnimation(operation);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            registrations.logHookFailure(plugin, "before" + phaseName(operation) + "Animation", failure);
        }
    }

    @SuppressWarnings("deprecation") // Invokes legacy ModelFileHooks in standalone mode
    private void invokeOnModel(
            final PluginHooks plugin,
            final ModelFileHooks hook,
            final ProjectFileOperation operation,
            final ProjectContentSnapshot content) {
        try {
            switch (operation.operation()) {
                case CREATE -> hook.onModelCreated(content);
                case OPEN -> hook.onModelOpened(content);
                case SAVE -> hook.onModelSaved(content);
                case CLOSE -> hook.onModelClosed(content);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            registrations.logHookFailure(plugin, "onModel" + pastParticiple(operation), failure);
        }
    }

    @SuppressWarnings("deprecation") // Invokes legacy AnimationFileHooks in standalone mode
    private void invokeOnAnimation(
            final PluginHooks plugin,
            final AnimationFileHooks hook,
            final ProjectFileOperation operation,
            final ProjectContentSnapshot content) {
        try {
            switch (operation.operation()) {
                case CREATE -> hook.onAnimationCreated(content);
                case OPEN -> hook.onAnimationOpened(content);
                case SAVE -> hook.onAnimationSaved(content);
                case CLOSE -> hook.onAnimationClosed(content);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            registrations.logHookFailure(plugin, "onAnimation" + pastParticiple(operation), failure);
        }
    }

    @SuppressWarnings("deprecation") // Invokes legacy ModelFileHooks in standalone mode
    private void invokeAfterModel(
            final PluginHooks plugin,
            final ModelFileHooks hook,
            final ProjectFileOperation operation,
            final ProjectFileOperationResult result) {
        try {
            switch (operation.operation()) {
                case CREATE -> hook.afterCreateModel(result);
                case OPEN -> hook.afterOpenModel(result);
                case SAVE -> hook.afterSaveModel(result);
                case CLOSE -> hook.afterCloseModel(result);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            registrations.logHookFailure(plugin, "after" + phaseName(operation) + "Model", failure);
        }
    }

    @SuppressWarnings("deprecation") // Invokes legacy AnimationFileHooks in standalone mode
    private void invokeAfterAnimation(
            final PluginHooks plugin,
            final AnimationFileHooks hook,
            final ProjectFileOperation operation,
            final ProjectFileOperationResult result) {
        try {
            switch (operation.operation()) {
                case CREATE -> hook.afterCreateAnimation(result);
                case OPEN -> hook.afterOpenAnimation(result);
                case SAVE -> hook.afterSaveAnimation(result);
                case CLOSE -> hook.afterCloseAnimation(result);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            registrations.logHookFailure(plugin, "after" + phaseName(operation) + "Animation", failure);
        }
    }

    private static String phaseName(final ProjectFileOperation operation) {
        final String lower = operation.operation().name().toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
    }

    private static String pastParticiple(final ProjectFileOperation operation) {
        return switch (operation.operation()) {
            case CREATE -> "Created";
            case OPEN -> "Opened";
            case SAVE -> "Saved";
            case CLOSE -> "Closed";
        };
    }

    /**
     * Correlation token linking a {@code begin} call to its {@code complete}, so the completion phase
     * reports the same operation the before phase saw.
     *
     * @param operation the requested project-file operation; never null
     * @param cancellationReason the retained veto reason when a synchronous subscriber vetoed
     */
    public record Invocation(ProjectFileOperation operation, Optional<String> cancellationReason) {
        /**
         * Creates an uncancelled project-file invocation.
         *
         * @param operation the project file operation
         */
        public Invocation(final ProjectFileOperation operation) {
            this(operation, Optional.empty());
        }

        /**
         * Creates a new {@code Invocation} instance.
         *
         * @param operation the operation
         * @param cancellationReason the cancellation reason
         */
        public Invocation {
            operation = Objects.requireNonNull(operation, "operation");
            cancellationReason = Objects.requireNonNull(cancellationReason, "cancellationReason");
        }

        /**
         * Returns whether a synchronous pre-veto subscriber cancelled this operation.
         *
         * @return {@code true} if cancelled, {@code false} otherwise
         */
        public boolean isCancelled() {
            return cancellationReason.isPresent();
        }
    }

    /**
     * One plugin's participation in the project-file lifecycle. Model and animation hooks are held
     * separately because a content kind only dispatches to its own list.
     *
     * @param descriptor identity of the owning plugin, used as the registration key
     * @param modelHooks the plugin's model file hooks, defensively copied and immutable
     * @param animationHooks the plugin's animation file hooks, defensively copied and immutable
     * @param logger sink for hook failures raised by this plugin
     * @param observeAllowed whether this plugin receives project-file callbacks at all
     */
    public record PluginHooks(
            PluginDescriptor descriptor,
            @SuppressWarnings("deprecation") // Retains legacy ModelFileHooks entrypoints for standalone compatibility
            List<? extends ModelFileHooks> modelHooks,
            @SuppressWarnings(
                    "deprecation") // Retains legacy AnimationFileHooks entrypoints for standalone compatibility
            List<? extends AnimationFileHooks> animationHooks,
            PluginLogger logger,
            boolean observeAllowed) {
        /**
         * Creates a new {@code PluginHooks} instance.
         *
         * @param descriptor the descriptor
         * @param modelHooks the model hooks
         * @param animationHooks the animation hooks
         * @param logger the logger
         * @param observeAllowed whether observe allowed is enabled
         */
        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            modelHooks = List.copyOf(Objects.requireNonNull(modelHooks, "modelHooks"));
            animationHooks = List.copyOf(Objects.requireNonNull(animationHooks, "animationHooks"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
