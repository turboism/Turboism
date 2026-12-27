package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import java.time.Clock;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Shared plugin registration, event-broker attachment, lock-guarded callback dispatch, shutdown,
 * and failure logging state for stateful Cubism lifecycle coordinators.
 *
 * @param <H> coordinator-specific plugin hooks record type
 */
final class LifecycleRegistrationSupport<H> implements AutoCloseable {
    static final UnaryOperator<String> REQUIRE_NON_BLANK_PLUGIN_ID =
            pluginId -> Requirements.text(pluginId, "pluginId");
    static final UnaryOperator<String> REQUIRE_NON_NULL_PLUGIN_ID =
            pluginId -> Objects.requireNonNull(pluginId, "pluginId");

    private final CopyOnWriteArrayList<Registration<H>> plugins = new CopyOnWriteArrayList<>();
    private final List<Registration<H>> registrationsView = Collections.unmodifiableList(plugins);
    private final CopyOnWriteArrayList<Runnable> registrationListeners = new CopyOnWriteArrayList<>();
    private final LifecycleCallbackExecutor callbacks;
    private final Object registrationLock = new Object();
    private final String brokerConflictMessage;
    private final String failureLogPrefix;
    private final Function<H, PluginDescriptor> descriptorExtractor;
    private final Function<H, PluginLogger> loggerExtractor;
    private final UnaryOperator<String> pluginIdValidator;
    private volatile RuntimeEventBroker eventBroker;

    LifecycleRegistrationSupport(
            final String lifecycleName,
            final PluginWorkExecutorRegistry executors,
            final String brokerConflictMessage,
            final String failureLogPrefix,
            final Function<H, PluginDescriptor> descriptorExtractor,
            final Function<H, PluginLogger> loggerExtractor,
            final UnaryOperator<String> pluginIdValidator) {
        this(
                new LifecycleCallbackExecutor(lifecycleName, executors),
                brokerConflictMessage,
                failureLogPrefix,
                descriptorExtractor,
                loggerExtractor,
                pluginIdValidator);
    }

    LifecycleRegistrationSupport(
            final LifecycleCallbackExecutor callbacks,
            final String brokerConflictMessage,
            final String failureLogPrefix,
            final Function<H, PluginDescriptor> descriptorExtractor,
            final Function<H, PluginLogger> loggerExtractor,
            final UnaryOperator<String> pluginIdValidator) {
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.brokerConflictMessage = Requirements.text(brokerConflictMessage, "brokerConflictMessage");
        this.failureLogPrefix = Requirements.text(failureLogPrefix, "failureLogPrefix");
        this.descriptorExtractor = Objects.requireNonNull(descriptorExtractor, "descriptorExtractor");
        this.loggerExtractor = Objects.requireNonNull(loggerExtractor, "loggerExtractor");
        this.pluginIdValidator = Objects.requireNonNull(pluginIdValidator, "pluginIdValidator");
    }

    static PluginWorkExecutorRegistry defaultExecutors() {
        return new PluginWorkExecutorRegistry(1, 64, ignored -> {}, Clock.systemUTC());
    }

    void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (registrationLock) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(brokerConflictMessage);
            }
            eventBroker = value;
        }
    }

    RuntimeEventBroker eventBroker() {
        return eventBroker;
    }

    /**
     * Returns whether the currently attached event broker holds at least one active subscriber for
     * {@code eventType}.
     */
    boolean isObserved(final Class<? extends EventBus.TurboismEvent> eventType) {
        return isObserved(eventBroker, eventType);
    }

    /**
     * Returns whether {@code broker} is non-null and holds at least one active subscriber for
     * {@code eventType}. The probe reads the registry's cached dispatch plan, so a coordinator can
     * gate snapshot capture and event publication on it without paying for either when nobody is
     * listening.
     */
    static boolean isObserved(
            final RuntimeEventBroker broker, final Class<? extends EventBus.TurboismEvent> eventType) {
        Objects.requireNonNull(eventType, "eventType");
        return broker != null && broker.hasObserversFor(eventType);
    }

    /**
     * Wraps a callback-scoped SDK before-event handle as a {@link RuntimeEventBroker.TransformCallback}.
     *
     * <p>The {@code eventSupplier} is invoked lazily on each {@link RuntimeEventBroker.TransformCallback#event()}
     * call so callback-scope open checks remain enforced.
     */
    static RuntimeEventBroker.TransformCallback transformCallback(
            final Supplier<? extends EventBus.TurboismEvent> eventSupplier, final Runnable closeAction) {
        Objects.requireNonNull(eventSupplier, "eventSupplier");
        Objects.requireNonNull(closeAction, "closeAction");
        return new RuntimeEventBroker.TransformCallback() {
            @Override
            public EventBus.TurboismEvent event() {
                return eventSupplier.get();
            }

            @Override
            public void close() {
                closeAction.run();
            }
        };
    }

    List<Registration<H>> registrations() {
        return registrationsView;
    }

    boolean hasRegistrations() {
        return !plugins.isEmpty();
    }

    void addRegistrationListener(final Runnable listener) {
        registrationListeners.add(Objects.requireNonNull(listener, "listener"));
    }

    void register(final H plugin) {
        registerInternal(plugin, null);
    }

    void register(final H plugin, final Consumer<Registration<H>> onRegistered) {
        registerInternal(plugin, Objects.requireNonNull(onRegistered, "onRegistered"));
    }

    private void registerInternal(final H plugin, final Consumer<Registration<H>> onRegistered) {
        final H value = Objects.requireNonNull(plugin, "plugin");
        final Registration<H> registration = new Registration<>(new Object(), value);
        synchronized (registrationLock) {
            final String pluginId = pluginIdOf(value);
            plugins.removeIf(existing -> pluginIdOf(existing.plugin()).equals(pluginId));
            callbacks.shutdown(pluginId);
            plugins.add(registration);
            if (onRegistered != null) {
                onRegistered.accept(registration);
            }
        }
        notifyRegistrationChanged();
    }

    void register(final Object token, final H plugin) {
        registerInternal(token, plugin, null);
    }

    void register(final Object token, final H plugin, final Consumer<Registration<H>> onRegistered) {
        registerInternal(token, plugin, Objects.requireNonNull(onRegistered, "onRegistered"));
    }

    private void registerInternal(final Object token, final H plugin, final Consumer<Registration<H>> onRegistered) {
        final Registration<H> registration =
                new Registration<>(Objects.requireNonNull(token, "token"), Objects.requireNonNull(plugin, "plugin"));
        synchronized (registrationLock) {
            plugins.add(registration);
            if (onRegistered != null) {
                onRegistered.accept(registration);
            }
        }
        notifyRegistrationChanged();
    }

    void unregister(final String pluginId) {
        final String id = pluginIdValidator.apply(pluginId);
        final boolean removed;
        synchronized (registrationLock) {
            removed = plugins.removeIf(
                    registration -> pluginIdOf(registration.plugin()).equals(id));
            callbacks.shutdown(id);
        }
        if (removed) {
            notifyRegistrationChanged();
        }
    }

    void unregister(final String pluginId, final Object token) {
        final String id = pluginIdValidator.apply(pluginId);
        final Object generation = Objects.requireNonNull(token, "token");
        final boolean removed;
        synchronized (registrationLock) {
            removed = plugins.removeIf(registration -> registration.token() == generation
                    && pluginIdOf(registration.plugin()).equals(id));
            if (removed
                    && plugins.stream()
                            .noneMatch(registration ->
                                    pluginIdOf(registration.plugin()).equals(id))) {
                callbacks.shutdown(id);
            }
        }
        if (removed) {
            notifyRegistrationChanged();
        }
    }

    void submit(final Registration<H> registration, final String operationId, final Runnable callback) {
        Objects.requireNonNull(registration, "registration");
        synchronized (registrationLock) {
            if (!plugins.contains(registration)) {
                return;
            }
            callbacks.submit(pluginIdOf(registration.plugin()), operationId, callback);
        }
    }

    <E> void publishAsync(
            final String operationId,
            final Predicate<H> observeAllowed,
            final Function<H, ? extends List<? extends E>> entrypointsExtractor,
            final Consumer<E> hookCall) {
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(observeAllowed, "observeAllowed");
        Objects.requireNonNull(entrypointsExtractor, "entrypointsExtractor");
        Objects.requireNonNull(hookCall, "hookCall");
        for (Registration<H> registration : plugins) {
            final H plugin = registration.plugin();
            if (!observeAllowed.test(plugin)) {
                continue;
            }
            final List<? extends E> hooks = entrypointsExtractor.apply(plugin);
            submit(registration, operationId, () -> {
                for (E hook : hooks) {
                    invokeHookSafely(plugin, operationId, () -> hookCall.accept(hook));
                }
            });
        }
    }

    <E> void publishAsync(
            final String operationId,
            final Predicate<H> observeAllowed,
            final Function<H, ? extends List<? extends E>> entrypointsExtractor,
            final boolean changed,
            final String onPhase,
            final Consumer<E> onCall,
            final String afterPhase,
            final Consumer<E> afterCall) {
        Objects.requireNonNull(operationId, "operationId");
        Objects.requireNonNull(observeAllowed, "observeAllowed");
        Objects.requireNonNull(entrypointsExtractor, "entrypointsExtractor");
        Objects.requireNonNull(onPhase, "onPhase");
        Objects.requireNonNull(onCall, "onCall");
        Objects.requireNonNull(afterPhase, "afterPhase");
        Objects.requireNonNull(afterCall, "afterCall");
        for (Registration<H> registration : plugins) {
            final H plugin = registration.plugin();
            if (!observeAllowed.test(plugin)) {
                continue;
            }
            final List<? extends E> hooks = entrypointsExtractor.apply(plugin);
            submit(registration, operationId, () -> {
                for (E hook : hooks) {
                    if (changed) {
                        invokeHookSafely(plugin, onPhase, () -> onCall.accept(hook));
                    }
                    invokeHookSafely(plugin, afterPhase, () -> afterCall.accept(hook));
                }
            });
        }
    }

    private void invokeHookSafely(final H plugin, final String phase, final Runnable invocation) {
        try {
            invocation.run();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            logHookFailure(plugin, phase, failure);
        }
    }

    void awaitIdle() {
        callbacks.awaitIdle();
    }

    @Override
    public void close() {
        close(() -> {});
    }

    void close(final Runnable beforeShutdown) {
        final Runnable cleanup = Objects.requireNonNull(beforeShutdown, "beforeShutdown");
        final boolean hadRegistrations;
        synchronized (registrationLock) {
            hadRegistrations = !plugins.isEmpty();
            plugins.clear();
            cleanup.run();
            callbacks.close();
        }
        if (hadRegistrations) {
            notifyRegistrationChanged();
        }
    }

    private void notifyRegistrationChanged() {
        for (Runnable listener : registrationListeners) {
            try {
                listener.run();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
    }

    void logHookFailure(final H plugin, final String phase, final Throwable failure) {
        try {
            loggerExtractor.apply(plugin).error(failureLogPrefix + phase, failure);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Hook and diagnostic failures must not escape into Cubism.
        }
    }

    private String pluginIdOf(final H plugin) {
        return descriptorExtractor.apply(plugin).id();
    }

    record Registration<H>(Object token, H plugin) {
        Registration {
            token = Objects.requireNonNull(token, "token");
            plugin = Objects.requireNonNull(plugin, "plugin");
        }
    }
}
