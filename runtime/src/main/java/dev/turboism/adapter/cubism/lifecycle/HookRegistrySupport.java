package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Shared compatibility registration, broker adapter ownership, unregister, failure logging,
 * and generic adapter wiring for Cubism lifecycle hook registries.
 *
 * @param <H> coordinator-specific plugin hooks record type
 */
final class HookRegistrySupport<H> {

    private final Object lifecycleLock = new Object();
    private final Map<PluginEventOwnerKey, AdapterRegistration> registrations = new HashMap<>();
    private final String duplicateOwnerMessagePrefix;
    private final String failureLabel;
    private final BiPredicate<Object, String> overridesCheck;
    private final Consumer<H> coordinatorRegister;
    private final BiConsumer<Object, H> coordinatorRegisterScoped;
    private final Consumer<String> coordinatorUnregister;
    private final BiConsumer<String, Object> coordinatorUnregisterToken;

    HookRegistrySupport(
            final String duplicateOwnerMessagePrefix,
            final String failureLabel,
            final BiPredicate<Object, String> overridesCheck,
            final Consumer<H> coordinatorRegister,
            final BiConsumer<Object, H> coordinatorRegisterScoped,
            final Consumer<String> coordinatorUnregister,
            final BiConsumer<String, Object> coordinatorUnregisterToken) {
        this.duplicateOwnerMessagePrefix =
                Requirements.text(duplicateOwnerMessagePrefix, "duplicateOwnerMessagePrefix");
        this.failureLabel = Requirements.text(failureLabel, "failureLabel");
        this.overridesCheck = Objects.requireNonNull(overridesCheck, "overridesCheck");
        this.coordinatorRegister = Objects.requireNonNull(coordinatorRegister, "coordinatorRegister");
        this.coordinatorRegisterScoped = Objects.requireNonNull(coordinatorRegisterScoped, "coordinatorRegisterScoped");
        this.coordinatorUnregister = Objects.requireNonNull(coordinatorUnregister, "coordinatorUnregister");
        this.coordinatorUnregisterToken =
                Objects.requireNonNull(coordinatorUnregisterToken, "coordinatorUnregisterToken");
    }

    <T> void registerCompatibility(
            final PluginDescriptor descriptor,
            final List<? extends TurboismPlugin> entrypoints,
            final PluginLogger logger,
            final DisposableScope scope,
            final Class<T> hookType,
            final String interceptPermission,
            final String observePermission,
            final PluginHooksFactory<T, H> hooksFactory) {
        final List<T> hooks = Objects.requireNonNull(entrypoints, "entrypoints").stream()
                .filter(hookType::isInstance)
                .map(hookType::cast)
                .toList();
        if (scope == null && hooks.isEmpty()) {
            return;
        }
        final PluginDescriptor plugin = Objects.requireNonNull(descriptor, "descriptor");
        synchronized (lifecycleLock) {
            if (scope != null) {
                coordinatorUnregister.accept(plugin.id());
            }
            if (hooks.isEmpty()) {
                return;
            }
            final H value = hooksFactory.create(
                    plugin,
                    hooks,
                    Objects.requireNonNull(logger, "logger"),
                    HookEntrypointSupport.hasPermission(plugin, interceptPermission),
                    HookEntrypointSupport.hasPermission(plugin, observePermission));
            if (scope == null) {
                coordinatorRegister.accept(value);
                return;
            }
            final Object token = new Object();
            try {
                coordinatorRegisterScoped.accept(token, value);
                scope.register(() -> coordinatorUnregisterToken.accept(plugin.id(), token));
            } catch (RuntimeException | Error failure) {
                coordinatorUnregisterToken.accept(plugin.id(), token);
                throw failure;
            }
        }
    }

    <T> void registerBroker(
            final PluginDescriptor descriptor,
            final List<? extends TurboismPlugin> entrypoints,
            final PluginLogger logger,
            final DisposableScope scope,
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final Class<T> hookType,
            final String interceptPermission,
            final String observePermission,
            final AdapterBinder<T> interceptBinder,
            final AdapterBinder<T> observeBinder) {
        final List<? extends TurboismPlugin> instances =
                List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
        final PluginDescriptor plugin = Objects.requireNonNull(descriptor, "descriptor");
        final PluginLogger sink = Objects.requireNonNull(logger, "logger");
        final RuntimeEventBroker runtimeBroker = Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey eventOwner = Objects.requireNonNull(owner, "owner");
        final Class<T> targetType = Objects.requireNonNull(hookType, "hookType");
        final String intercept = Requirements.text(interceptPermission, "interceptPermission");
        final String observe = Requirements.text(observePermission, "observePermission");
        final AdapterBinder<T> interceptRegistration = Objects.requireNonNull(interceptBinder, "interceptBinder");
        final AdapterBinder<T> observeRegistration = Objects.requireNonNull(observeBinder, "observeBinder");
        final List<Registration> installed = new ArrayList<>();
        int entrypointOrdinal = 0;
        for (final TurboismPlugin entrypoint : instances) {
            if (targetType.isInstance(entrypoint)) {
                final T hooks = targetType.cast(entrypoint);
                final AdapterRegistrar registrar = new AdapterRegistrar(
                        this, runtimeBroker, eventOwner, entrypointOrdinal, entrypoint, sink, installed);
                if (HookEntrypointSupport.hasPermission(plugin, intercept)) {
                    interceptRegistration.bind(hooks, registrar);
                }
                if (HookEntrypointSupport.hasPermission(plugin, observe)) {
                    observeRegistration.bind(hooks, registrar);
                }
            }
            entrypointOrdinal++;
        }
        registerAdapters(eventOwner, installed, scope);
    }

    void registerAdapters(
            final PluginEventOwnerKey owner, final List<Registration> installed, final DisposableScope scope) {
        if (installed.isEmpty()) {
            return;
        }
        final AdapterRegistration registration = new AdapterRegistration(installed);
        synchronized (lifecycleLock) {
            if (registrations.putIfAbsent(owner, registration) != null) {
                registration.close();
                throw new IllegalStateException(duplicateOwnerMessagePrefix + owner);
            }
            if (scope != null) {
                try {
                    scope.register(() -> unregisterGeneration(owner, registration));
                } catch (RuntimeException | Error failure) {
                    unregisterGeneration(owner, registration);
                    throw failure;
                }
            }
        }
    }

    void unregister(final String pluginId) {
        final String id = Requirements.text(pluginId, "pluginId");
        synchronized (lifecycleLock) {
            coordinatorUnregister.accept(id);
            registrations.entrySet().removeIf(entry -> {
                if (!entry.getKey().pluginId().equals(id)) {
                    return false;
                }
                entry.getValue().close();
                return true;
            });
        }
    }

    void unregister(final PluginEventOwnerKey owner) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        synchronized (lifecycleLock) {
            final AdapterRegistration registration = registrations.remove(key);
            if (registration != null) {
                registration.close();
            }
        }
    }

    private void unregisterGeneration(final PluginEventOwnerKey owner, final AdapterRegistration generation) {
        synchronized (lifecycleLock) {
            if (registrations.remove(owner, generation)) {
                generation.close();
            }
        }
    }

    private <T extends EventBus.TurboismEvent> void adapt(
            final RuntimeEventBroker broker,
            final PluginEventOwnerKey owner,
            final int entrypointOrdinal,
            final int methodOrdinal,
            final TurboismPlugin entrypoint,
            final String methodName,
            final Class<T> eventType,
            final Consumer<T> invocation,
            final PluginLogger logger,
            final List<Registration> installed) {
        if (!overridesCheck.test(entrypoint, methodName) || HookEntrypointSupport.subscribes(entrypoint, eventType)) {
            return;
        }
        installed.add(broker.subscribeAdapter(owner, eventType, entrypointOrdinal, methodOrdinal, event -> {
            try {
                invocation.accept(event);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw hookFailure(logger, failureLabel, methodName, failure);
            }
        }));
    }

    static RuntimeException hookFailure(
            final PluginLogger logger, final String registryLabel, final String phase, final Throwable failure) {
        try {
            logger.error("Cubism " + registryLabel + " lifecycle hook failed safely: " + phase, failure);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            // Diagnostic failure must not replace the hook failure.
        }
        return failure instanceof RuntimeException runtimeFailure
                ? runtimeFailure
                : new IllegalStateException("Legacy " + registryLabel + " hook failed: " + phase, failure);
    }

    @FunctionalInterface
    interface AdapterBinder<T> {
        void bind(T hooks, AdapterRegistrar registrar);
    }

    static final class AdapterRegistrar {
        private final HookRegistrySupport<?> support;
        private final RuntimeEventBroker broker;
        private final PluginEventOwnerKey owner;
        private final int entrypointOrdinal;
        private final TurboismPlugin entrypoint;
        private final PluginLogger logger;
        private final List<Registration> installed;

        private AdapterRegistrar(
                final HookRegistrySupport<?> support,
                final RuntimeEventBroker broker,
                final PluginEventOwnerKey owner,
                final int entrypointOrdinal,
                final TurboismPlugin entrypoint,
                final PluginLogger logger,
                final List<Registration> installed) {
            this.support = support;
            this.broker = broker;
            this.owner = owner;
            this.entrypointOrdinal = entrypointOrdinal;
            this.entrypoint = entrypoint;
            this.logger = logger;
            this.installed = installed;
        }

        <E extends EventBus.TurboismEvent> void adapt(
                final int methodOrdinal,
                final String methodName,
                final Class<E> eventType,
                final Consumer<E> invocation) {
            support.adapt(
                    broker,
                    owner,
                    entrypointOrdinal,
                    methodOrdinal,
                    entrypoint,
                    methodName,
                    eventType,
                    invocation,
                    logger,
                    installed);
        }
    }

    @FunctionalInterface
    interface PluginHooksFactory<T, H> {
        H create(
                PluginDescriptor descriptor,
                List<T> hooks,
                PluginLogger logger,
                boolean allowIntercept,
                boolean allowObserve);
    }

    private record AdapterRegistration(List<Registration> registrations) {
        private AdapterRegistration {
            registrations = List.copyOf(registrations);
        }

        private void close() {
            for (int index = registrations.size() - 1; index >= 0; index--) {
                registrations.get(index).close();
            }
        }
    }
}
