package dev.turboism.kernel;

import dev.turboism.adapter.cubism.lifecycle.DynamicHookEntrypoint;
import dev.turboism.core.event.EventSubscriberDescriptor;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.host.PythonHostManager;
import dev.turboism.script.host.PythonPluginSpec;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Adapts an out-of-process full-lifecycle Python plugin to the standard {@link TurboismPlugin}
 * lifecycle and exposes declared {@link CubismPlugin} hook methods so Python plugins participate
 * identically in admission, enable/disable, hot-reload, hook discovery, and teardown.
 */
final class PythonPluginBridge implements TurboismPlugin, DynamicHookEntrypoint {

    private final PythonHostManager host;
    private final PluginDescriptor descriptor;
    private final PythonPluginSpec spec;
    private final DisposableScope pluginScope;
    private volatile PythonHostManager.PluginSession session;

    PythonPluginBridge(
            final PythonHostManager host,
            final PluginDescriptor descriptor,
            final PythonPluginSpec spec,
            final DisposableScope pluginScope) {
        this.host = Objects.requireNonNull(host, "host");
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.spec = Objects.requireNonNull(spec, "spec");
        this.pluginScope = Objects.requireNonNull(pluginScope, "pluginScope");
    }

    /**
     * Creates a {@link CubismPlugin} entrypoint proxy backed by this bridge that also implements
     * {@link DynamicHookEntrypoint} so host hook registries wire only declared Python hooks.
     */
    static CubismPlugin create(
            final PythonHostManager host,
            final PluginDescriptor descriptor,
            final PythonPluginSpec spec,
            final DisposableScope pluginScope) {
        return new PythonPluginBridge(host, descriptor, spec, pluginScope).asProxy();
    }

    CubismPlugin asProxy() {
        return (CubismPlugin) Proxy.newProxyInstance(
                CubismPlugin.class.getClassLoader(),
                new Class<?>[] {CubismPlugin.class, DynamicHookEntrypoint.class},
                this::invokeProxy);
    }

    /**
     * Loads the Python plugin module and discovers declared hooks and {@code @subscribe_event}
     * metadata before {@link #init(PluginContext)} executes.
     */
    void loadAndDiscover(final PluginContext context) throws Exception {
        final Set<String> permissions = descriptor.permissions().stream()
                .map(PluginDescriptor.PermissionRef::id)
                .collect(Collectors.toUnmodifiableSet());
        this.session = host.loadPlugin(
                descriptor.id(),
                spec.entryFile(),
                spec.entrySymbol(),
                permissions,
                context,
                pluginScope,
                spec.vendorDir().orElse(null),
                spec.requiresPython().orElse(null),
                descriptor);
    }

    /**
     * Builds bridged {@link EventSubscriberDescriptor} entries for all {@code @subscribe_event}
     * handlers discovered during {@link #loadAndDiscover(PluginContext)}.
     */
    List<EventSubscriberDescriptor> discoveredEventSubscribers(
            final Object entrypointProxy, final ClassLoader classLoader) throws ClassNotFoundException {
        final PythonHostManager.PluginSession active = this.session;
        if (active == null || active.eventSubscribers().isEmpty()) {
            return List.of();
        }
        final List<PythonHostManager.DiscoveredEventSubscriber> discovered = active.eventSubscribers();
        final List<EventSubscriberDescriptor> descriptors = new ArrayList<>(discovered.size());
        for (int methodOrdinal = 0; methodOrdinal < discovered.size(); methodOrdinal++) {
            final PythonHostManager.DiscoveredEventSubscriber sub = discovered.get(methodOrdinal);
            final EventThreadAffinity affinity =
                    PythonSdkGatewaySession.requirePythonThreadAffinity(sub.threadAffinity());
            if (sub.isCustomEvent()) {
                descriptors.add(EventSubscriberDescriptor.bridgedCustom(
                        entrypointProxy,
                        sub.customProviderId(),
                        sub.customEventId(),
                        sub.priority(),
                        affinity,
                        0,
                        methodOrdinal,
                        sub.canonicalSignature(),
                        sub.failureBoundary(),
                        sub.noFailureInterception(),
                        event -> active.gatewaySession()
                                .invokeEventSubscriberCallback(sub.callbackId(), sub.canonicalSignature(), event)));
            } else {
                final Class<?> rawType = HostClassCache.load(classLoader, sub.eventType(), false);
                if (!EventBus.TurboismEvent.class.isAssignableFrom(rawType)) {
                    throw new IllegalArgumentException(
                            "Python @subscribe_event target must implement TurboismEvent: " + sub.eventType());
                }
                final Class<? extends EventBus.TurboismEvent> eventType =
                        rawType.asSubclass(EventBus.TurboismEvent.class);
                descriptors.add(
                        bridgedTypedSubscriber(entrypointProxy, eventType, affinity, active, sub, methodOrdinal));
            }
        }
        return List.copyOf(descriptors);
    }

    private static <T extends EventBus.TurboismEvent> EventSubscriberDescriptor bridgedTypedSubscriber(
            final Object entrypointProxy,
            final Class<T> eventType,
            final EventThreadAffinity threadAffinity,
            final PythonHostManager.PluginSession active,
            final PythonHostManager.DiscoveredEventSubscriber sub,
            final int methodOrdinal) {
        return EventSubscriberDescriptor.bridged(
                entrypointProxy,
                eventType,
                sub.priority(),
                threadAffinity,
                0,
                methodOrdinal,
                sub.canonicalSignature(),
                sub.failureBoundary(),
                sub.noFailureInterception(),
                event -> active.gatewaySession()
                        .invokeEventSubscriberCallback(sub.callbackId(), sub.canonicalSignature(), event));
    }

    @Override
    public void init(final PluginContext context) throws Exception {
        final PythonHostManager.PluginSession preloaded = this.session;
        if (preloaded != null) {
            host.runPluginInit(preloaded);
            return;
        }
        final Set<String> permissions = descriptor.permissions().stream()
                .map(PluginDescriptor.PermissionRef::id)
                .collect(Collectors.toUnmodifiableSet());
        this.session = host.initPlugin(
                descriptor.id(),
                spec.entryFile(),
                spec.entrySymbol(),
                permissions,
                context,
                pluginScope,
                spec.vendorDir().orElse(null),
                spec.requiresPython().orElse(null),
                descriptor);
    }

    @Override
    public void enable() throws Exception {
        final PythonHostManager.PluginSession active = this.session;
        if (active == null) {
            throw new IllegalStateException("Python plugin was not initialized: " + descriptor.id());
        }
        host.enablePlugin(active);
    }

    @Override
    public void disable() throws Exception {
        final PythonHostManager.PluginSession active = this.session;
        if (active != null) {
            host.disablePlugin(active);
        }
    }

    @Override
    public void shutdown() throws Exception {
        final PythonHostManager.PluginSession active = this.session;
        this.session = null;
        if (active != null) {
            host.shutdownPlugin(active);
        }
    }

    @Override
    public boolean declaresHook(final String javaMethodName) {
        final PythonHostManager.PluginSession active = this.session;
        return active != null && active.declaredHookCallbacks().containsKey(javaMethodName);
    }

    @Override
    public boolean subscribesEvent(final Class<? extends EventBus.TurboismEvent> eventType) {
        final PythonHostManager.PluginSession active = this.session;
        if (active == null || eventType == null) {
            return false;
        }
        final Set<String> subscribed = active.subscribedEventTypes();
        if (subscribed.isEmpty()) {
            return false;
        }
        return matchesSubscribedType(eventType, subscribed);
    }

    private static boolean matchesSubscribedType(final Class<?> type, final Set<String> subscribed) {
        if (type == null || type == Object.class) {
            return false;
        }
        if (subscribed.contains(type.getName())) {
            return true;
        }
        for (Class<?> iface : type.getInterfaces()) {
            if (matchesSubscribedType(iface, subscribed)) {
                return true;
            }
        }
        return matchesSubscribedType(type.getSuperclass(), subscribed);
    }

    // Dynamic proxy dispatches erased SDK method arguments and return values across Python.
    @SuppressWarnings("unchecked")
    private Object invokeProxy(final Object proxy, final Method method, final Object[] args) throws Throwable {
        final Class<?> declaring = method.getDeclaringClass();
        if (declaring == Object.class) {
            return switch (method.getName()) {
                case "toString" -> "PythonPluginBridge[" + descriptor.id() + "]";
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == (args != null && args.length > 0 ? args[0] : null);
                default -> null;
            };
        }
        if (declaring == TurboismPlugin.class) {
            switch (method.getName()) {
                case "init" -> init((PluginContext) args[0]);
                case "enable" -> enable();
                case "disable" -> disable();
                case "shutdown" -> shutdown();
                default -> throw new UnsupportedOperationException("Unknown TurboismPlugin method: " + method);
            }
            return null;
        }
        if (declaring == DynamicHookEntrypoint.class) {
            return switch (method.getName()) {
                case "declaresHook" -> declaresHook((String) args[0]);
                case "subscribesEvent" -> subscribesEvent((Class<? extends EventBus.TurboismEvent>) args[0]);
                default -> throw new UnsupportedOperationException("Unknown DynamicHookEntrypoint method: " + method);
            };
        }
        final PythonHostManager.PluginSession active = this.session;
        final Integer callbackId =
                active == null ? null : active.declaredHookCallbacks().get(method.getName());
        if (callbackId == null) {
            if (method.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, method, args);
            }
            return null;
        }
        return active.gatewaySession().invokeHookCallback(method, callbackId, args);
    }
}
