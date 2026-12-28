package dev.turboism.core.event;

import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.EventSubscriberHandler;
import dev.turboism.sdk.event.EventSubscriberRegistrar;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.GeneratedSubscriberCatalog;
import dev.turboism.sdk.event.PluginCustomEvent;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/** Loads generated catalogs from one plugin artifact and falls back to reviewed reflection. */
public final class GeneratedSubscriberCatalogLoader {

    private static final String COMPONENT = "dev.turboism.core.event.GeneratedSubscriberCatalogLoader";

    private final EntrypointSubscriberCatalog fallback = new EntrypointSubscriberCatalog();

    /**
     * Loads a generated subscriber catalog, falling back to validated reflection when absent.
     *
     * @param entrypoints the entrypoints
     * @param pluginClassLoader the plugin class loader
     * @return the inspect
     */
    public List<EventSubscriberDescriptor> inspect(final List<?> entrypoints, final ClassLoader pluginClassLoader) {
        return inspect(entrypoints, pluginClassLoader, java.util.Set.of());
    }

    /**
     * Loads a generated subscriber catalog, accepting event types owned by the plugin
     * artifact, the shared SDK, or one of the plugin's bound contract loaders.
     *
     * @param contractLoaders the session-bound contract loaders visible to this plugin
     * @param entrypoints the entrypoints
     * @param pluginClassLoader the plugin class loader
     * @return the inspect
     */
    public List<EventSubscriberDescriptor> inspect(
            final List<?> entrypoints,
            final ClassLoader pluginClassLoader,
            final java.util.Collection<ClassLoader> contractLoaders) {
        final java.util.Set<ClassLoader> allowed =
                java.util.Set.copyOf(Objects.requireNonNull(contractLoaders, "contractLoaders"));
        final List<?> values = List.copyOf(Objects.requireNonNull(entrypoints, "entrypoints"));
        final Map<Class<?>, GeneratedSubscriberCatalog<?>> catalogs =
                pluginClassLoader == null ? Map.of() : load(pluginClassLoader);
        // A catalog can only ever serve an entrypoint instance; one that matches none of the
        // declared entrypoints indicates a stale or misplaced provider file. Diagnose it but
        // keep registration semantics unchanged.
        final java.util.Set<Class<?>> entrypointTypes =
                values.stream().map(Object::getClass).collect(java.util.stream.Collectors.toSet());
        for (Class<?> catalogEntrypointType : catalogs.keySet()) {
            if (!entrypointTypes.contains(catalogEntrypointType)) {
                RuntimeDiagnostics.warn(
                        COMPONENT,
                        "Generated subscriber catalog matches no plugin entrypoint instance: "
                                + catalogEntrypointType.getName());
            }
        }
        final List<EventSubscriberDescriptor> descriptors = new ArrayList<>();
        for (int entrypointOrdinal = 0; entrypointOrdinal < values.size(); entrypointOrdinal++) {
            final Object entrypoint = Objects.requireNonNull(values.get(entrypointOrdinal), "entrypoint");
            final GeneratedSubscriberCatalog<?> catalog = catalogs.get(entrypoint.getClass());
            if (catalog == null) {
                descriptors.addAll(fallback.inspectOne(entrypoint, entrypointOrdinal));
                continue;
            }
            final int ordinal = entrypointOrdinal;
            final List<EventSubscriberDescriptor> generated = new ArrayList<>();
            register(catalog, entrypoint, new DescriptorRegistrar(entrypoint, ordinal, generated, allowed));
            generated.sort(java.util.Comparator.comparingInt(EventSubscriberDescriptor::methodOrdinal)
                    .thenComparing(EventSubscriberDescriptor::canonicalSignature));
            validateGenerated(generated, entrypoint.getClass());
            descriptors.addAll(generated);
        }
        return List.copyOf(descriptors);
    }

    private static void validateGenerated(
            final List<EventSubscriberDescriptor> descriptors, final Class<?> entrypointType) {
        int expectedOrdinal = 0;
        final java.util.Set<String> signatures = new java.util.HashSet<>();
        for (EventSubscriberDescriptor descriptor : descriptors) {
            if (descriptor.methodOrdinal() != expectedOrdinal) {
                throw new IllegalArgumentException(
                        "Generated subscriber method ordinals must be contiguous for " + entrypointType.getName());
            }
            if (!signatures.add(descriptor.canonicalSignature())) {
                throw new IllegalArgumentException(
                        "Duplicate generated subscriber signature for " + entrypointType.getName());
            }
            expectedOrdinal++;
        }
    }

    private static void register(
            final GeneratedSubscriberCatalog<?> catalog,
            final Object entrypoint,
            final EventSubscriberRegistrar registrar) {
        registerCaptured(catalog, entrypoint, registrar);
    }

    private static <T> void registerCaptured(
            final GeneratedSubscriberCatalog<T> catalog,
            final Object entrypoint,
            final EventSubscriberRegistrar registrar) {
        catalog.register(catalog.entrypointType().cast(entrypoint), registrar);
    }

    private static Map<Class<?>, GeneratedSubscriberCatalog<?>> load(final ClassLoader loader) {
        final Map<Class<?>, GeneratedSubscriberCatalog<?>> catalogs = new IdentityHashMap<>();
        try {
            for (GeneratedSubscriberCatalog<?> catalog : ServiceLoader.load(GeneratedSubscriberCatalog.class, loader)) {
                final Class<?> catalogType = catalog.getClass();
                final Class<?> entrypointType =
                        Objects.requireNonNull(catalog.entrypointType(), "generated catalog entrypointType");
                if (catalogType.getClassLoader() != loader) {
                    // Parent classpaths may publish catalogs for other plugins. They are not
                    // candidates for this artifact and must not make an otherwise valid plugin
                    // fail discovery.
                    continue;
                }
                if (entrypointType.getClassLoader() != loader) {
                    throw new IllegalArgumentException(
                            "Generated subscriber catalog entrypoint must belong to the plugin artifact: "
                                    + catalogType.getName());
                }
                if (catalogs.put(entrypointType, catalog) != null) {
                    throw new IllegalArgumentException(
                            "Duplicate generated subscriber catalog for " + entrypointType.getName());
                }
            }
        } catch (ServiceConfigurationError failure) {
            throw new IllegalArgumentException("Generated subscriber catalog is invalid", failure);
        }
        return catalogs;
    }

    private static String requireText(final String value, final String name) {
        final String text = Objects.requireNonNull(value, name);
        if (text.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return text;
    }

    private static final class DescriptorRegistrar implements EventSubscriberRegistrar {
        private final Object entrypoint;
        private final int entrypointOrdinal;
        private final List<EventSubscriberDescriptor> descriptors;
        private final java.util.Set<ClassLoader> contractLoaders;

        private DescriptorRegistrar(
                final Object entrypoint,
                final int entrypointOrdinal,
                final List<EventSubscriberDescriptor> descriptors,
                final java.util.Set<ClassLoader> contractLoaders) {
            this.entrypoint = entrypoint;
            this.entrypointOrdinal = entrypointOrdinal;
            this.descriptors = descriptors;
            this.contractLoaders = contractLoaders;
        }

        @Override
        public <T extends EventBus.TurboismEvent> void register(
                final Class<T> eventType,
                final EventPriority priority,
                final int methodOrdinal,
                final String canonicalSignature,
                final EventSubscriberHandler<T> handler) {
            register(eventType, priority, EventThreadAffinity.ASYNC, methodOrdinal, canonicalSignature, handler);
        }

        @Override
        public <T extends EventBus.TurboismEvent> void register(
                final Class<T> eventType,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final int methodOrdinal,
                final String canonicalSignature,
                final EventSubscriberHandler<T> handler) {
            final Class<T> type = Objects.requireNonNull(eventType, "eventType");
            if (type == PluginCustomEvent.class) {
                throw new IllegalArgumentException(
                        "PluginCustomEvent must be registered via registerCustom(providerId, eventId, ...)");
            }
            final EventThreadAffinity affinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
            RuntimeEventContractCatalog.requireThreadAffinityAllowed(type, affinity);
            if (type.getClassLoader() != entrypoint.getClass().getClassLoader()
                    && type.getClassLoader() != EventBus.class.getClassLoader()
                    && !contractLoaders.contains(type.getClassLoader())) {
                throw new IllegalArgumentException("Generated subscriber event type must belong to the plugin artifact,"
                        + " the SDK, or a bound event contract: " + type.getName());
            }
            if (methodOrdinal < 0) {
                throw new IllegalArgumentException("methodOrdinal must not be negative");
            }
            descriptors.add(EventSubscriberDescriptor.generated(
                    entrypoint,
                    type,
                    Objects.requireNonNull(priority, "priority"),
                    affinity,
                    entrypointOrdinal,
                    methodOrdinal,
                    requireText(canonicalSignature, "canonicalSignature"),
                    Objects.requireNonNull(handler, "handler")));
        }

        @Override
        public void registerCustom(
                final String providerId,
                final String eventId,
                final EventPriority priority,
                final EventThreadAffinity threadAffinity,
                final int methodOrdinal,
                final String canonicalSignature,
                final EventSubscriberHandler<PluginCustomEvent> handler) {
            final String resolvedProviderId = requireText(providerId, "providerId");
            final String resolvedEventId = requireText(eventId, "eventId");
            final EventThreadAffinity affinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
            RuntimeEventContractCatalog.requireThreadAffinityAllowed(PluginCustomEvent.class, affinity);
            if (methodOrdinal < 0) {
                throw new IllegalArgumentException("methodOrdinal must not be negative");
            }
            descriptors.add(EventSubscriberDescriptor.generatedCustom(
                    entrypoint,
                    resolvedProviderId,
                    resolvedEventId,
                    Objects.requireNonNull(priority, "priority"),
                    affinity,
                    entrypointOrdinal,
                    methodOrdinal,
                    requireText(canonicalSignature, "canonicalSignature"),
                    Objects.requireNonNull(handler, "handler")));
        }
    }
}
