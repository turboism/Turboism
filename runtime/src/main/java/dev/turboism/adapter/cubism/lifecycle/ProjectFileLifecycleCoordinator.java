package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.hook.AnimationFileHooks;
import dev.turboism.sdk.cubism.hook.ModelFileHooks;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.ui.toolbar.ProjectFileCompletionSource;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Runtime-owned before/on/after coordinator for model and animation file content. */
public final class ProjectFileLifecycleCoordinator implements ProjectFileCompletionSource, AutoCloseable {

    public static final String OPERATION_PREFIX = "cubism.project-content.";

    private final LifecycleRegistrationSupport<PluginHooks> registrations;
    private final ProjectDocumentLifecycleEvents documentEvents = new ProjectDocumentLifecycleEvents();
    private final CopyOnWriteArrayList<Consumer<ProjectFileOperation>> beforeListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<ProjectFileOperationResult>> completionListeners =
            new CopyOnWriteArrayList<>();

    public ProjectFileLifecycleCoordinator() {
        this(LifecycleRegistrationSupport.defaultExecutors());
    }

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

    /** Attaches the session event broker used by the preview plugin runtime. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        registrations.attachEventBroker(broker);
        documentEvents.attachEventBroker(broker);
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

    /** Registers a runtime-owned synchronous before-phase listener. */
    public void registerBeforeListener(final Consumer<ProjectFileOperation> listener) {
        beforeListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Detaches a runtime before-phase listener when its owner closes. */
    public void unregisterBeforeListener(final Consumer<ProjectFileOperation> listener) {
        beforeListeners.remove(Objects.requireNonNull(listener, "listener"));
    }

    /** Registers a runtime-owned synchronous completion listener. */
    @Override
    public void registerCompletionListener(final Consumer<ProjectFileOperationResult> listener) {
        completionListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    /** Detaches a runtime completion listener when its owner closes. */
    @Override
    public void unregisterCompletionListener(final Consumer<ProjectFileOperationResult> listener) {
        completionListeners.remove(Objects.requireNonNull(listener, "listener"));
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

    /** Executes the synchronous before phase and returns a correlation object for completion. */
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
        documentEvents.before(request);
        if (broker != null) {
            broker.publishRuntimeSync(new ProjectFileLifecycleEvent.Before(request));
        }
        return new Invocation(request);
    }

    /** Publishes a successful on phase when applicable, followed by after in all cases. */
    public void complete(
            final Invocation invocation,
            final ProjectContentSnapshot content,
            final boolean succeeded,
            final Throwable failure) {
        final Invocation current = Objects.requireNonNull(invocation, "invocation");
        final ProjectContentSnapshot immutableContent = content;
        final ProjectFileOperationResult result = failure != null
                ? ProjectFileOperationResult.failed(current.operation(), immutableContent, failure)
                : succeeded
                        ? ProjectFileOperationResult.succeeded(
                                current.operation(), Objects.requireNonNull(immutableContent, "content"))
                        : ProjectFileOperationResult.rejected(current.operation(), immutableContent);
        final boolean completedSuccessfully = result.succeeded();
        for (Consumer<ProjectFileOperationResult> listener : completionListeners) {
            try {
                listener.accept(result);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Runtime cleanup listeners fail open and must not block plugin callbacks.
            }
        }
        final java.util.Optional<String> resolvedContentId = immutableContent == null
                ? java.util.Optional.empty()
                : java.util.Optional.of(immutableContent.contentId());
        if (completedSuccessfully) {
            documentEvents.on(current.operation(), resolvedContentId);
        }
        documentEvents.after(current.operation(), resolvedContentId, completedSuccessfully);
        final RuntimeEventBroker broker = registrations.eventBroker();
        if (broker != null) {
            if (completedSuccessfully) {
                broker.publishRuntime(new ProjectFileLifecycleEvent.On(
                        current.operation(), Objects.requireNonNull(immutableContent, "content")));
            }
            broker.publishRuntime(new ProjectFileLifecycleEvent.After(result));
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
     * Blocks until every observer callback queued so far has finished. The before phase and the runtime
     * completion listeners are synchronous and so are already complete when their calls return.
     */
    public void awaitIdle() {
        registrations.awaitIdle();
    }

    @Override
    public void close() {
        registrations.close(() -> {
            beforeListeners.clear();
            completionListeners.clear();
        });
    }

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
            List<? extends ModelFileHooks> modelHooks,
            List<? extends AnimationFileHooks> animationHooks,
            PluginLogger logger,
            boolean observeAllowed) {
        public PluginHooks {
            descriptor = Objects.requireNonNull(descriptor, "descriptor");
            modelHooks = List.copyOf(Objects.requireNonNull(modelHooks, "modelHooks"));
            animationHooks = List.copyOf(Objects.requireNonNull(animationHooks, "animationHooks"));
            logger = Objects.requireNonNull(logger, "logger");
        }
    }
}
