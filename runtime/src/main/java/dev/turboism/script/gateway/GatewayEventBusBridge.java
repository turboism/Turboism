package dev.turboism.script.gateway;

import dev.turboism.core.event.EventSubscriberDescriptor;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.SdkBoundaryProxyHandle;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Package-private collaborator bridging {@link EventBus} / {@link PluginEventBus} calls for
 * {@link PythonSdkGatewaySession}, enforcing out-of-process async thread affinity, narrowed
 * permission checks, and remote-async wrapping.
 */
final class GatewayEventBusBridge {

    private final PythonSdkGatewaySession session;
    private final PermissionChecker sessionPermissionChecker;
    private final boolean narrowed;

    GatewayEventBusBridge(
            final PythonSdkGatewaySession session,
            final PermissionChecker sessionPermissionChecker,
            final boolean narrowed) {
        this.session = Objects.requireNonNull(session, "session");
        this.sessionPermissionChecker = Objects.requireNonNull(sessionPermissionChecker, "sessionPermissionChecker");
        this.narrowed = narrowed;
    }

    static EventThreadAffinity requirePythonThreadAffinity(final EventThreadAffinity threadAffinity) {
        final EventThreadAffinity effective = Objects.requireNonNull(threadAffinity, "threadAffinity");
        if (effective == EventThreadAffinity.UI) {
            throw new UnsupportedOperationException(
                    "UI thread affinity is not supported for out-of-process Python event subscribers; "
                            + "use EventThreadAffinity.ASYNC and marshal UI work via UiScheduler.runOnUiThread "
                            + "or AuthoringTransactionService");
        }
        return effective;
    }

    static String wireEnumType(final Object wireValue) {
        if (wireValue instanceof Map<?, ?> map && map.get("$e") instanceof String enumType) {
            return enumType;
        }
        return null;
    }

    EventBus effectiveEventBus(final EventBus bus) {
        final EventBus remoteAware = asRemoteAsyncEventBus(bus);
        final EventBus permissionAware = narrowed
                ? GatewayPermissionPolicy.ensureNarrowedEventBus(remoteAware, sessionPermissionChecker)
                : remoteAware;
        return permissionAware instanceof PythonGatewayEventBus
                ? permissionAware
                : new PythonGatewayEventBus(permissionAware);
    }

    PermissionChecker resolveNarrowedEventBusChecker(final EventBus bus) {
        Object current = bus;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof EventBus eventBus) {
                final PermissionChecker checker = GatewayPermissionPolicy.narrowedEventBusChecker(eventBus);
                if (checker != null) {
                    return checker;
                }
            }
            final Object next;
            if (current instanceof PythonGatewayEventBus gatewayBus) {
                next = gatewayBus.delegate;
            } else if (current instanceof EventBus eventBus) {
                final EventBus narrowedDelegate = GatewayPermissionPolicy.unwrapNarrowedEventBus(eventBus);
                next = narrowedDelegate != eventBus ? narrowedDelegate : SdkBoundaryProxyHandle.unwrap(eventBus);
            } else {
                next = SdkBoundaryProxyHandle.unwrap(current);
            }
            if (next == current) {
                break;
            }
            current = next;
        }
        return narrowed ? sessionPermissionChecker : null;
    }

    static PluginEventBus unwrapPluginEventBus(final EventBus bus) {
        Object current = bus;
        for (int depth = 0; current != null && depth < 16; depth++) {
            if (current instanceof PluginEventBus peb) {
                return peb;
            }
            final Object next;
            if (current instanceof PythonGatewayEventBus gatewayBus) {
                next = gatewayBus.delegate;
            } else if (current instanceof EventBus eventBus) {
                final EventBus narrowedDelegate = GatewayPermissionPolicy.unwrapNarrowedEventBus(eventBus);
                next = narrowedDelegate != eventBus ? narrowedDelegate : SdkBoundaryProxyHandle.unwrap(eventBus);
            } else {
                next = SdkBoundaryProxyHandle.unwrap(current);
            }
            if (next == current) {
                break;
            }
            current = next;
        }
        return null;
    }

    static EventBus asRemoteAsyncEventBus(final EventBus bus) {
        if (bus == null) {
            return null;
        }
        if (bus instanceof PluginEventBus peb) {
            return peb.asRemoteAsync();
        }
        if (bus instanceof PythonGatewayEventBus gatewayBus) {
            final EventBus updated = asRemoteAsyncEventBus(gatewayBus.delegate);
            return updated == gatewayBus.delegate ? gatewayBus : new PythonGatewayEventBus(updated);
        }
        final EventBus mappedNarrowed =
                GatewayPermissionPolicy.mapNarrowedEventBusDelegate(bus, GatewayEventBusBridge::asRemoteAsyncEventBus);
        if (mappedNarrowed != null) {
            return mappedNarrowed;
        }
        return SdkBoundaryProxyHandle.transformDelegate(
                bus, EventBus.class, GatewayEventBusBridge::asRemoteAsyncEventBus);
    }

    Class<? extends EventBus.TurboismEvent> enforceEventBusSubscribeType(final Object wireEventType) throws Exception {
        final Class<?> rawEventType = session.fromWire(wireEventType, Class.class);
        if (rawEventType == null || !EventBus.TurboismEvent.class.isAssignableFrom(rawEventType)) {
            throw new IllegalArgumentException("Event type must implement TurboismEvent: "
                    + (rawEventType == null ? "null" : rawEventType.getName()));
        }
        final Class<? extends EventBus.TurboismEvent> eventType = rawEventType.asSubclass(EventBus.TurboismEvent.class);
        GatewayPermissionPolicy.checkEventSubscriptionPermissions(eventType, sessionPermissionChecker);
        return eventType;
    }

    @SuppressWarnings("unchecked") // Python gateway callback proxy accepts any wire-bridged event payload.
    private static <T> Consumer<T> asEventConsumer(final Consumer<?> listener) {
        return (Consumer<T>) listener;
    }

    private static <E extends EventBus.TurboismEvent> Registration subscribeTyped(
            final EventBus bus,
            final Class<E> eventType,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final Consumer<?> listener) {
        return bus.subscribe(eventType, priority, threadAffinity, asEventConsumer(listener));
    }

    private <E extends EventBus.TurboismEvent> Registration registerTypedDescriptor(
            final EventBus effectiveBus,
            final PluginEventBus unwrapped,
            final PermissionChecker narrowedChecker,
            final Class<E> eventType,
            final EventPriority priority,
            final EventThreadAffinity threadAffinity,
            final String signature,
            final String failureBoundary,
            final boolean noFailureInterception,
            final Consumer<?> rawListener) {
        final Consumer<E> typedListener = asEventConsumer(rawListener);
        if (unwrapped != null) {
            final Consumer<E> effectiveListener;
            if (narrowedChecker != null) {
                GatewayPermissionPolicy.checkEventSubscriptionPermissions(eventType, narrowedChecker);
                effectiveListener = GatewayPermissionPolicy.filterListener(typedListener, narrowedChecker);
            } else {
                effectiveListener = typedListener;
            }
            final EventSubscriberDescriptor descriptor = EventSubscriberDescriptor.bridged(
                    session,
                    eventType,
                    priority,
                    threadAffinity,
                    0,
                    0,
                    signature,
                    failureBoundary,
                    noFailureInterception,
                    event -> effectiveListener.accept(event));
            return unwrapped.asRemoteAsync().registerDescriptor(descriptor);
        }
        return effectiveBus.subscribe(eventType, priority, threadAffinity, typedListener);
    }

    PythonSdkGatewaySession.InvokeResponse handleSubscribe(
            final EventBus bus,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds)
            throws Exception {
        final HandleCapabilityScope callScope = session.components()
                .invocationPermissions
                .checkReceiverPermissions(bus, receiverScope, "subscribe", args.length, false);
        final EventBus effectiveBus = effectiveEventBus(bus);
        final GatewayCallbackLifecycle.CallCallbackContext cbContext =
                new GatewayCallbackLifecycle.CallCallbackContext(overloadCallbackIds, false);
        try {
            return session.components()
                    .callbackLifecycle
                    .withCallCallbackContext(
                            cbContext,
                            () -> session.withCapabilityScope(callScope, () -> {
                                final Class<? extends EventBus.TurboismEvent> eventType =
                                        enforceEventBusSubscribeType(args[0]);
                                final EventPriority priority;
                                final EventThreadAffinity threadAffinity;
                                if (args.length == 2) {
                                    priority = EventPriority.NORMAL;
                                    threadAffinity = EventThreadAffinity.ASYNC;
                                } else if (args.length == 3) {
                                    if (EventThreadAffinity.class.getName().equals(wireEnumType(args[1]))) {
                                        priority = EventPriority.NORMAL;
                                        threadAffinity = requirePythonThreadAffinity(
                                                session.fromWire(args[1], EventThreadAffinity.class));
                                    } else {
                                        priority = session.fromWire(args[1], EventPriority.class);
                                        threadAffinity = EventThreadAffinity.ASYNC;
                                    }
                                } else {
                                    priority = session.fromWire(args[1], EventPriority.class);
                                    threadAffinity = requirePythonThreadAffinity(
                                            session.fromWire(args[2], EventThreadAffinity.class));
                                }
                                final Consumer<?> listener = session.fromWire(args[args.length - 1], Consumer.class);
                                final Registration reg =
                                        subscribeTyped(effectiveBus, eventType, priority, threadAffinity, listener);
                                return new PythonSdkGatewaySession.InvokeResponse(session.toWire(reg), List.of());
                            }));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cbContext.disarmPendingCleanables();
            throw failure;
        }
    }

    PythonSdkGatewaySession.InvokeResponse handleSubscribeDescriptor(
            final EventBus bus,
            final HandleCapabilityScope receiverScope,
            final boolean isCustom,
            final Object rawProviderId,
            final Object rawEventId,
            final Object rawEventType,
            final Object listenerWire,
            final Object rawPriority,
            final Object rawThreadAffinity,
            final Object rawSignatureObj,
            final Object rawBoundaryObj,
            final boolean noFailureInterception,
            final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds)
            throws Exception {
        final HandleCapabilityScope callScope = session.components()
                .invocationPermissions
                .checkReceiverPermissions(
                        bus, receiverScope, isCustom ? "subscribeCustom" : "subscribe", isCustom ? 5 : 4, false);
        final EventBus effectiveBus = effectiveEventBus(bus);
        final GatewayCallbackLifecycle.CallCallbackContext cbContext =
                new GatewayCallbackLifecycle.CallCallbackContext(overloadCallbackIds, false);
        try {
            return session.components()
                    .callbackLifecycle
                    .withCallCallbackContext(
                            cbContext,
                            () -> session.withCapabilityScope(callScope, () -> {
                                final EventPriority priority = rawPriority != null
                                        ? session.fromWire(rawPriority, EventPriority.class)
                                        : EventPriority.NORMAL;
                                final EventThreadAffinity threadAffinity = rawThreadAffinity != null
                                        ? requirePythonThreadAffinity(
                                                session.fromWire(rawThreadAffinity, EventThreadAffinity.class))
                                        : EventThreadAffinity.ASYNC;
                                final Consumer<?> listener = session.fromWire(listenerWire, Consumer.class);
                                final String rawSignature = rawSignatureObj != null
                                        ? String.valueOf(rawSignatureObj).trim()
                                        : "";
                                final String signature =
                                        rawSignature.isEmpty() ? "python#subscribeDescriptor" : rawSignature;
                                final String rawBoundary = rawBoundaryObj != null
                                        ? String.valueOf(rawBoundaryObj).trim()
                                        : null;
                                final String failureBoundary =
                                        rawBoundary != null && !rawBoundary.isEmpty() ? rawBoundary : null;
                                final PluginEventBus unwrapped = unwrapPluginEventBus(effectiveBus);
                                final PermissionChecker narrowedChecker = resolveNarrowedEventBusChecker(effectiveBus);
                                final Registration reg;
                                if (isCustom) {
                                    final String providerId = session.fromWire(rawProviderId, String.class);
                                    final String eventId = session.fromWire(rawEventId, String.class);
                                    final Consumer<PluginCustomEvent> customListener = asEventConsumer(listener);
                                    if (unwrapped != null) {
                                        if (narrowedChecker != null) {
                                            narrowedChecker.check(
                                                    PermissionIds.TURBOISM_EVENT_SUBSCRIBE, "event.subscribe");
                                        }
                                        final EventSubscriberDescriptor descriptor =
                                                EventSubscriberDescriptor.bridgedCustom(
                                                        session,
                                                        providerId,
                                                        eventId,
                                                        priority,
                                                        threadAffinity,
                                                        0,
                                                        0,
                                                        signature,
                                                        failureBoundary,
                                                        noFailureInterception,
                                                        event -> customListener.accept(event));
                                        reg = unwrapped.asRemoteAsync().registerDescriptor(descriptor);
                                    } else {
                                        reg = effectiveBus.subscribeCustom(
                                                providerId, eventId, priority, threadAffinity, customListener);
                                    }
                                } else {
                                    final Object eventTypeWire =
                                            rawEventType instanceof String name ? Map.of("$cls", name) : rawEventType;
                                    final Class<? extends EventBus.TurboismEvent> eventType =
                                            enforceEventBusSubscribeType(eventTypeWire);
                                    reg = registerTypedDescriptor(
                                            effectiveBus,
                                            unwrapped,
                                            narrowedChecker,
                                            eventType,
                                            priority,
                                            threadAffinity,
                                            signature,
                                            failureBoundary,
                                            noFailureInterception,
                                            listener);
                                }
                                return new PythonSdkGatewaySession.InvokeResponse(session.toWire(reg), List.of());
                            }));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cbContext.disarmPendingCleanables();
            throw failure;
        }
    }

    PythonSdkGatewaySession.InvokeResponse handleSubscribeCustom(
            final EventBus bus,
            final HandleCapabilityScope receiverScope,
            final Object[] args,
            final GatewayCallbackLifecycle.LazyCallbackIds overloadCallbackIds)
            throws Exception {
        final HandleCapabilityScope callScope = session.components()
                .invocationPermissions
                .checkReceiverPermissions(bus, receiverScope, "subscribeCustom", args.length, false);
        final EventBus effectiveBus = effectiveEventBus(bus);
        final GatewayCallbackLifecycle.CallCallbackContext cbContext =
                new GatewayCallbackLifecycle.CallCallbackContext(overloadCallbackIds, false);
        try {
            return session.components()
                    .callbackLifecycle
                    .withCallCallbackContext(
                            cbContext,
                            () -> session.withCapabilityScope(callScope, () -> {
                                final String providerId = session.fromWire(args[0], String.class);
                                final String eventId = session.fromWire(args[1], String.class);
                                final EventPriority priority;
                                final EventThreadAffinity threadAffinity;
                                if (args.length == 3) {
                                    priority = EventPriority.NORMAL;
                                    threadAffinity = EventThreadAffinity.ASYNC;
                                } else if (args.length == 4) {
                                    if (EventThreadAffinity.class.getName().equals(wireEnumType(args[2]))) {
                                        priority = EventPriority.NORMAL;
                                        threadAffinity = requirePythonThreadAffinity(
                                                session.fromWire(args[2], EventThreadAffinity.class));
                                    } else {
                                        priority = session.fromWire(args[2], EventPriority.class);
                                        threadAffinity = EventThreadAffinity.ASYNC;
                                    }
                                } else {
                                    priority = session.fromWire(args[2], EventPriority.class);
                                    threadAffinity = requirePythonThreadAffinity(
                                            session.fromWire(args[3], EventThreadAffinity.class));
                                }
                                final Consumer<PluginCustomEvent> listener =
                                        asEventConsumer(session.fromWire(args[args.length - 1], Consumer.class));
                                final Registration reg = effectiveBus.subscribeCustom(
                                        providerId, eventId, priority, threadAffinity, listener);
                                return new PythonSdkGatewaySession.InvokeResponse(session.toWire(reg), List.of());
                            }));
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            cbContext.disarmPendingCleanables();
            throw failure;
        }
    }

    private static final class PythonGatewayEventBus implements EventBus {
        private final EventBus delegate;

        private PythonGatewayEventBus(final EventBus delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(final Class<T> type, final Consumer<T> listener) {
            return delegate.subscribe(type, listener);
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final EventPriority priority, final Consumer<T> listener) {
            return delegate.subscribe(type, priority, listener);
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type, final EventThreadAffinity threadAffinity, final Consumer<T> listener) {
            return delegate.subscribe(type, requirePythonThreadAffinity(threadAffinity), listener);
        }

        @Override
        public <T extends TurboismEvent> Registration subscribe(
                final Class<T> type,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<T> listener) {
            return delegate.subscribe(type, priority, requirePythonThreadAffinity(threadAffinity), listener);
        }

        @Override
        public <T extends TurboismEvent> void publish(final T event) {
            delegate.publish(event);
        }

        @Override
        public void publishCustom(final String eventId, final Map<String, ?> payload) {
            delegate.publishCustom(eventId, payload);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId, final String eventId, final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(providerId, eventId, listener);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(providerId, eventId, priority, listener);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventThreadAffinity threadAffinity,
                final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(providerId, eventId, requirePythonThreadAffinity(threadAffinity), listener);
        }

        @Override
        public Registration subscribeCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final Consumer<PluginCustomEvent> listener) {
            return delegate.subscribeCustom(
                    providerId, eventId, priority, requirePythonThreadAffinity(threadAffinity), listener);
        }
    }
}
