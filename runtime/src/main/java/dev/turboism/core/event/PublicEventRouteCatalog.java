package dev.turboism.core.event;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Resolves descriptor-declared provider-owned event contracts without ClassLoader delegation. */
final class PublicEventRouteCatalog {

    private static final String CUSTOM_ENVELOPE_EVENT_TYPE = PluginCustomEvent.class.getName();

    private final Map<PluginEventOwnerKey, Provider> admitted = new HashMap<>();
    private final Map<String, Provider> active = new HashMap<>();
    private final Map<String, Provider> retained = new HashMap<>();
    private volatile RouteSnapshot snapshot = RouteSnapshot.EMPTY;

    void preflight(final PluginDescriptor descriptor) {
        final PluginDescriptor value = Objects.requireNonNull(descriptor, "descriptor");
        value.eventExports().forEach(exported -> requireSharedSdkType(exported.eventType()));
        value.eventImports().forEach(imported -> requireSharedSdkType(imported.eventType()));
    }

    synchronized void admit(final PluginEventOwnerKey owner, final PluginDescriptor descriptor) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        final PluginDescriptor value = Objects.requireNonNull(descriptor, "descriptor");
        if (!key.pluginId().equals(value.id())) {
            throw new IllegalArgumentException("Event owner does not match plugin descriptor");
        }
        final Map<String, Export> exports = new HashMap<>();
        final Set<String> exportedTypes = new HashSet<>();
        for (PluginDescriptor.EventExport exported : value.eventExports()) {
            requireSharedSdkType(exported.eventType());
            final Export contract = Export.of(value.id(), exported);
            if (exports.put(contract.id(), contract) != null) {
                throw new IllegalArgumentException(
                        "Duplicate public event export: " + value.id() + ":" + contract.id());
            }
            if (!isEnvelopeType(contract.eventType()) && !exportedTypes.add(contract.eventType())) {
                throw new IllegalArgumentException(
                        "Public event type is exported more than once: " + contract.eventType());
            }
        }
        final Map<EventRouteKey, Import> imports = new HashMap<>();
        for (PluginDescriptor.EventImport imported : value.eventImports()) {
            requireSharedSdkType(imported.eventType());
            final Import contract = Import.of(imported);
            if (imports.put(contract.route(), contract) != null) {
                throw new IllegalArgumentException("Duplicate public event import: " + contract.route());
            }
        }
        final Map<String, PluginDescriptor.DependencyRef> dependencies = new HashMap<>();
        for (PluginDescriptor.DependencyRef dependency : value.dependencies()) {
            dependencies.put(dependency.id(), dependency);
        }
        for (Import imported : imports.values()) {
            if (!dependencies.containsKey(imported.route().providerId())) {
                throw new IllegalArgumentException("Public event import requires a declared plugin dependency: "
                        + imported.route().providerId());
            }
        }
        final long newestGeneration = admitted.keySet().stream()
                .filter(current -> current.pluginId().equals(key.pluginId()))
                .mapToLong(PluginEventOwnerKey::generation)
                .max()
                .orElse(0L);
        if (newestGeneration >= key.generation()) {
            throw new IllegalStateException("Public event provider generation is not newer: " + key);
        }
        final Provider provider =
                new Provider(key, value.version(), Map.copyOf(exports), Map.copyOf(imports), Map.copyOf(dependencies));
        requireUnambiguousClaims(provider);
        validateImports(provider, false);
        admitted.put(key, provider);
        rebuildSnapshot();
    }

    synchronized void activate(final PluginEventOwnerKey owner) {
        final Provider provider = admitted.get(Objects.requireNonNull(owner, "owner"));
        if (provider == null) {
            return;
        }
        final Provider current = active.get(owner.pluginId());
        if (current != null && current.owner().generation() >= owner.generation()) {
            throw new IllegalStateException("Public event provider activation generation is not newer: " + owner);
        }
        validateImports(provider, true);
        validateConsumers(provider);
        active.put(owner.pluginId(), provider);
        retained.put(owner.pluginId(), provider);
        rebuildSnapshot();
    }

    synchronized List<String> remove(final PluginEventOwnerKey owner) {
        final PluginEventOwnerKey key = Objects.requireNonNull(owner, "owner");
        final Provider removed = admitted.remove(key);
        active.computeIfPresent(
                key.pluginId(), (ignored, current) -> current.owner().equals(key) ? null : current);
        retained.computeIfPresent(
                key.pluginId(), (ignored, current) -> current.owner().equals(key) ? null : current);
        rebuildSnapshot();
        if (removed == null) {
            return List.of();
        }
        return removed.exports().values().stream().map(Export::eventType).toList();
    }

    void requirePublication(final PluginEventOwnerKey publisher, final EventBus.TurboismEvent event) {
        final PluginEventOwnerKey owner = Objects.requireNonNull(publisher, "publisher");
        final EventBus.TurboismEvent value = Objects.requireNonNull(event, "event");
        if (value instanceof PluginCustomEvent customEvent) {
            requireCustomPublication(owner, customEvent);
            return;
        }
        final RouteSnapshot current = snapshot;
        if (current.routesByType().isEmpty()) {
            return;
        }
        final String eventTypeName = value.getClass().getName();
        final PublicRoute route = current.routesByType().get(eventTypeName);
        if (route == null) {
            return;
        }
        if (!route.key().providerId().equals(owner.pluginId())) {
            throw new IllegalArgumentException(
                    "Only the declared provider may publish public event type " + eventTypeName);
        }
        final Provider provider = current.activeByPluginId().get(owner.pluginId());
        if (provider == null || !provider.owner().equals(owner)) {
            throw new IllegalStateException(
                    "Inactive or stale provider generation cannot publish public events: " + owner);
        }
        final Export exported = provider.exports().get(route.key().eventId());
        if (exported == null || !exported.eventType().equals(eventTypeName)) {
            throw new IllegalStateException("Active provider does not export public event " + route.key());
        }
    }

    String resolveCustomExport(final PluginEventOwnerKey publisher, final String eventId) {
        final PluginEventOwnerKey owner = Objects.requireNonNull(publisher, "publisher");
        final String id = Objects.requireNonNull(eventId, "eventId");
        final EventRouteKey routeKey = new EventRouteKey(owner.pluginId(), id);
        final RouteSnapshot current = snapshot;
        final Provider provider = current.activeByPluginId().get(owner.pluginId());
        if (provider == null || !provider.owner().equals(owner)) {
            throw new IllegalStateException(
                    "Inactive or stale provider generation cannot publish public events: " + owner);
        }
        final Export exported = provider.exports().get(id);
        if (exported == null || !isEnvelopeType(exported.eventType())) {
            throw new IllegalArgumentException("Active provider does not export custom event " + routeKey);
        }
        return exported.contractVersion();
    }

    private void requireCustomPublication(final PluginEventOwnerKey owner, final PluginCustomEvent event) {
        final EventRouteKey routeKey = new EventRouteKey(event.providerId(), event.eventId());
        if (!event.providerId().equals(owner.pluginId())) {
            throw new IllegalArgumentException("Only the declared provider may publish custom event " + routeKey);
        }
        final RouteSnapshot current = snapshot;
        final Provider provider = current.activeByPluginId().get(owner.pluginId());
        if (provider == null || !provider.owner().equals(owner)) {
            throw new IllegalStateException(
                    "Inactive or stale provider generation cannot publish public events: " + owner);
        }
        final Export exported = provider.exports().get(event.eventId());
        if (exported == null || !isEnvelopeType(exported.eventType())) {
            throw new IllegalArgumentException("Active provider does not export custom event " + routeKey);
        }
        if (!exported.contractVersion().equals(event.contractVersion())) {
            throw new IllegalArgumentException(
                    "Custom event contractVersion does not match declared export: " + routeKey);
        }
    }

    synchronized void requireSubscription(
            final PluginEventOwnerKey subscriber, final Class<? extends EventBus.TurboismEvent> eventType) {
        final PluginEventOwnerKey owner = Objects.requireNonNull(subscriber, "subscriber");
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        if (type == PluginCustomEvent.class) {
            throw new IllegalArgumentException(
                    "PluginCustomEvent must be subscribed via @SubscribeEvent(providerId = ..., eventId = ...)"
                            + " or subscribeCustom(providerId, eventId, ...)");
        }
        final PublicRoute route = route(type.getName());
        if (route == null) {
            return;
        }
        if (route.key().providerId().equals(owner.pluginId())) {
            return;
        }
        final Provider consumer = admitted.get(owner);
        if (consumer == null) {
            throw new IllegalArgumentException("Plugin has not imported public event " + route.key());
        }
        final Import imported = consumer.imports().get(route.key());
        if (imported == null) {
            throw new IllegalArgumentException("Plugin has not imported public event " + route.key());
        }
        if (!imported.eventType().equals(type.getName())) {
            throw new IllegalArgumentException("Public event contract type does not match: " + imported.route());
        }
        final Provider provider = effectiveProvider(route.key().providerId());
        if (provider != null) {
            final Export exported = provider.exports().get(route.key().eventId());
            if (exported != null) {
                requireCompatible(consumer, imported, exported, provider, type);
            }
        }
    }

    synchronized void requireCustomSubscription(
            final PluginEventOwnerKey subscriber, final String providerId, final String eventId) {
        final PluginEventOwnerKey owner = Objects.requireNonNull(subscriber, "subscriber");
        final EventRouteKey routeKey = new EventRouteKey(
                Objects.requireNonNull(providerId, "providerId"), Objects.requireNonNull(eventId, "eventId"));
        if (routeKey.providerId().equals(owner.pluginId())) {
            final Provider selfProvider = admitted.get(owner);
            final Export selfExport =
                    selfProvider == null ? null : selfProvider.exports().get(routeKey.eventId());
            if (selfExport != null && isEnvelopeType(selfExport.eventType())) {
                return;
            }
            throw new IllegalArgumentException("Plugin does not export custom event " + routeKey);
        }
        final Provider consumer = admitted.get(owner);
        if (consumer == null) {
            throw new IllegalArgumentException("Plugin has not imported public event " + routeKey);
        }
        final Import imported = consumer.imports().get(routeKey);
        if (imported == null) {
            throw new IllegalArgumentException("Plugin has not imported public event " + routeKey);
        }
        if (!isEnvelopeType(imported.eventType())) {
            throw new IllegalArgumentException(
                    "Public event contract type does not match PluginCustomEvent: " + routeKey);
        }
        final Provider provider = effectiveProvider(routeKey.providerId());
        if (provider != null) {
            final Export exported = provider.exports().get(routeKey.eventId());
            if (exported != null) {
                requireCompatible(consumer, imported, exported, provider, PluginCustomEvent.class);
            } else if (imported.required()) {
                throw new IllegalArgumentException("Required public event export is absent: " + routeKey);
            }
        } else if (imported.required()) {
            throw new IllegalArgumentException(
                    "Required public event provider is not admitted: " + routeKey.providerId());
        }
    }

    boolean isPublicType(final Class<?> eventType) {
        final String eventTypeName =
                Objects.requireNonNull(eventType, "eventType").getName();
        if (isEnvelopeType(eventTypeName)) {
            return true;
        }
        final RouteSnapshot current = snapshot;
        return !current.routesByType().isEmpty() && current.routesByType().containsKey(eventTypeName);
    }

    boolean mayReceive(final PluginEventOwnerKey subscriber, final Class<?> concreteEventType) {
        final RouteSnapshot current = snapshot;
        if (current.routesByType().isEmpty()) {
            return true;
        }
        final String eventTypeName =
                Objects.requireNonNull(concreteEventType, "concreteEventType").getName();
        final PublicRoute route = current.routesByType().get(eventTypeName);
        if (route == null) {
            return true;
        }
        final PluginEventOwnerKey owner = Objects.requireNonNull(subscriber, "subscriber");
        if (route.key().providerId().equals(owner.pluginId())) {
            return true;
        }
        return current.mayReceiveCache()
                .computeIfAbsent(
                        new MayReceiveKey(owner, concreteEventType, null),
                        ignored -> evaluateMayReceive(current, route, owner, concreteEventType));
    }

    boolean mayReceiveCustom(final PluginEventOwnerKey subscriber, final PluginCustomEvent event) {
        final PluginEventOwnerKey owner = Objects.requireNonNull(subscriber, "subscriber");
        final PluginCustomEvent value = Objects.requireNonNull(event, "event");
        final EventRouteKey routeKey = new EventRouteKey(value.providerId(), value.eventId());
        if (routeKey.providerId().equals(owner.pluginId())) {
            return true;
        }
        final RouteSnapshot current = snapshot;
        final Boolean allowed = current.mayReceiveCache()
                .computeIfAbsent(
                        new MayReceiveKey(owner, PluginCustomEvent.class, routeKey),
                        ignored -> evaluateMayReceiveCustom(current, routeKey, owner));
        if (!allowed) {
            return false;
        }
        final Provider consumer = current.admittedByOwner().get(owner);
        if (consumer == null) {
            return false;
        }
        final Import imported = consumer.imports().get(routeKey);
        return imported != null
                && VersionRange.parse(imported.contractVersion())
                        .contains(PluginVersion.parse(value.contractVersion()));
    }

    private void rebuildSnapshot() {
        final Map<String, Provider> effectiveByPluginId = new HashMap<>();
        final Set<String> pluginIds = new HashSet<>();
        pluginIds.addAll(retained.keySet());
        for (final PluginEventOwnerKey owner : admitted.keySet()) {
            pluginIds.add(owner.pluginId());
        }
        for (final String pluginId : pluginIds) {
            final Provider resolved = effectiveProvider(pluginId);
            if (resolved != null) {
                effectiveByPluginId.put(pluginId, resolved);
            }
        }
        final Map<String, PublicRoute> routesByType = new HashMap<>();
        final Map<EventRouteKey, PublicRoute> routesByKey = new HashMap<>();
        for (final Provider provider : effectiveByPluginId.values()) {
            for (final Export exported : provider.exports().values()) {
                final EventRouteKey routeKey = new EventRouteKey(exported.providerId(), exported.id());
                final PublicRoute candidate = new PublicRoute(routeKey, exported.eventType());
                routesByKey.put(routeKey, mergeRoute(routesByKey.get(routeKey), candidate));
                if (!isEnvelopeType(exported.eventType())) {
                    final PublicRoute existing = routesByType.get(exported.eventType());
                    routesByType.put(exported.eventType(), mergeRoute(existing, candidate));
                }
            }
        }
        for (final Provider consumer : admitted.values()) {
            for (final Import imported : consumer.imports().values()) {
                final PublicRoute candidate = new PublicRoute(imported.route(), imported.eventType());
                routesByKey.put(imported.route(), mergeRoute(routesByKey.get(imported.route()), candidate));
                if (!isEnvelopeType(imported.eventType())) {
                    final PublicRoute existing = routesByType.get(imported.eventType());
                    routesByType.put(imported.eventType(), mergeRoute(existing, candidate));
                }
            }
        }
        if (routesByType.isEmpty() && routesByKey.isEmpty()) {
            snapshot = RouteSnapshot.EMPTY;
            return;
        }
        snapshot = new RouteSnapshot(
                Map.copyOf(routesByType),
                Map.copyOf(routesByKey),
                Map.copyOf(active),
                Map.copyOf(admitted),
                Map.copyOf(effectiveByPluginId),
                new ConcurrentHashMap<>());
    }

    private boolean evaluateMayReceiveCustom(
            final RouteSnapshot current, final EventRouteKey routeKey, final PluginEventOwnerKey owner) {
        final Provider consumer = current.admittedByOwner().get(owner);
        if (consumer == null) {
            return false;
        }
        final Import imported = consumer.imports().get(routeKey);
        if (imported == null || !isEnvelopeType(imported.eventType())) {
            return false;
        }
        final Provider provider = current.effectiveByPluginId().get(routeKey.providerId());
        if (provider != null) {
            final Export exported = provider.exports().get(routeKey.eventId());
            if (exported != null) {
                return isCompatible(consumer, imported, exported, provider, PluginCustomEvent.class);
            }
        }
        return true;
    }

    private boolean evaluateMayReceive(
            final RouteSnapshot current,
            final PublicRoute route,
            final PluginEventOwnerKey owner,
            final Class<?> concreteEventType) {
        final Provider consumer = current.admittedByOwner().get(owner);
        if (consumer == null) {
            return false;
        }
        final Import imported = consumer.imports().get(route.key());
        if (imported == null || !imported.eventType().equals(concreteEventType.getName())) {
            return false;
        }
        final Provider provider = current.effectiveByPluginId().get(route.key().providerId());
        if (provider != null) {
            final Export exported = provider.exports().get(route.key().eventId());
            if (exported != null) {
                return isCompatible(consumer, imported, exported, provider, concreteEventType);
            }
        }
        return true;
    }

    private boolean isCompatible(
            final Provider consumer,
            final Import imported,
            final Export exported,
            final Provider provider,
            final Class<?> eventType) {
        final PluginDescriptor.DependencyRef dependency =
                consumer.dependencies().get(exported.providerId());
        if (dependency == null
                || !VersionRange.parse(dependency.version()).contains(PluginVersion.parse(provider.pluginVersion()))) {
            return false;
        }
        if (!VersionRange.parse(imported.contractVersion()).contains(PluginVersion.parse(exported.contractVersion()))) {
            return false;
        }
        if (!imported.eventType().equals(exported.eventType())
                || !imported.eventType().equals(eventType.getName())) {
            return false;
        }
        return eventType.getClassLoader() == EventBus.class.getClassLoader();
    }

    private void validateImports(final Provider consumer, final boolean requireActiveProviders) {
        for (Import imported : consumer.imports().values()) {
            final Provider provider = requireActiveProviders
                    ? active.get(imported.route().providerId())
                    : effectiveProvider(imported.route().providerId());
            if (provider == null) {
                if (imported.required()) {
                    throw new IllegalArgumentException("Required public event provider is not admitted: "
                            + imported.route().providerId());
                }
                continue;
            }
            final Export exported = provider.exports().get(imported.route().eventId());
            if (exported == null) {
                if (imported.required()) {
                    throw new IllegalArgumentException("Required public event export is absent: " + imported.route());
                }
                continue;
            }
            requireCompatible(consumer, imported, exported, provider, requireSharedSdkType(imported.eventType()));
        }
    }

    private void validateConsumers(final Provider provider) {
        for (Provider consumer : active.values()) {
            if (consumer.owner().pluginId().equals(provider.owner().pluginId())) {
                continue;
            }
            for (Import imported : consumer.imports().values()) {
                if (!imported.route().providerId().equals(provider.owner().pluginId())) {
                    continue;
                }
                final Export exported = provider.exports().get(imported.route().eventId());
                if (exported == null) {
                    if (imported.required()) {
                        throw new IllegalArgumentException(
                                "Required public event export is absent: " + imported.route());
                    }
                    continue;
                }
                requireCompatible(consumer, imported, exported, provider, requireSharedSdkType(imported.eventType()));
            }
        }
    }

    private void requireUnambiguousClaims(final Provider candidate) {
        final List<PublicClaim> existing = claims();
        for (PublicClaim claim : claims(candidate)) {
            for (PublicClaim current : existing) {
                if (current.owner().equals(candidate.owner())) {
                    continue;
                }
                if (!isEnvelopeType(claim.eventType())
                        && current.eventType().equals(claim.eventType())
                        && !current.route().equals(claim.route())) {
                    throw new IllegalArgumentException(
                            "Public event type is already claimed by " + current.route() + ": " + claim.eventType());
                }
                if (current.route().equals(claim.route())
                        && !current.eventType().equals(claim.eventType())) {
                    throw new IllegalArgumentException(
                            "Public event route has conflicting contracts: " + claim.route());
                }
            }
        }
    }

    private List<PublicClaim> claims() {
        final List<PublicClaim> claims = new ArrayList<>();
        retained.values().forEach(provider -> claims.addAll(claims(provider)));
        admitted.values().forEach(provider -> claims.addAll(claims(provider)));
        return claims;
    }

    private static List<PublicClaim> claims(final Provider provider) {
        final List<PublicClaim> claims = new ArrayList<>();
        provider.exports()
                .values()
                .forEach(exported -> claims.add(new PublicClaim(
                        provider.owner(),
                        new EventRouteKey(exported.providerId(), exported.id()),
                        exported.eventType())));
        provider.imports()
                .values()
                .forEach(imported ->
                        claims.add(new PublicClaim(provider.owner(), imported.route(), imported.eventType())));
        return claims;
    }

    private PublicRoute route(final String eventType) {
        if (isEnvelopeType(eventType)) {
            return null;
        }
        PublicRoute matched = null;
        for (Provider provider : effectiveProviders()) {
            for (Export exported : provider.exports().values()) {
                if (!exported.eventType().equals(eventType)) {
                    continue;
                }
                matched = mergeRoute(
                        matched,
                        new PublicRoute(new EventRouteKey(exported.providerId(), exported.id()), exported.eventType()));
            }
        }
        for (Provider consumer : admitted.values()) {
            for (Import imported : consumer.imports().values()) {
                if (!imported.eventType().equals(eventType)) {
                    continue;
                }
                matched = mergeRoute(matched, new PublicRoute(imported.route(), imported.eventType()));
            }
        }
        return matched;
    }

    private static PublicRoute mergeRoute(final PublicRoute current, final PublicRoute candidate) {
        if (current == null) {
            return candidate;
        }
        if (!current.equals(candidate)) {
            throw new IllegalStateException("Public event type has ambiguous routes: " + candidate.eventType());
        }
        return current;
    }

    private List<Provider> effectiveProviders() {
        final Set<String> pluginIds = new HashSet<>();
        pluginIds.addAll(retained.keySet());
        admitted.keySet().forEach(owner -> pluginIds.add(owner.pluginId()));
        return pluginIds.stream()
                .map(this::effectiveProvider)
                .filter(Objects::nonNull)
                .toList();
    }

    private Provider effectiveProvider(final String pluginId) {
        final Provider activeProvider = active.get(pluginId);
        if (activeProvider != null) {
            return activeProvider;
        }
        final Provider retainedProvider = retained.get(pluginId);
        if (retainedProvider != null) {
            return retainedProvider;
        }
        return admitted.values().stream()
                .filter(provider -> provider.owner().pluginId().equals(pluginId))
                .min(java.util.Comparator.comparingLong(
                        provider -> provider.owner().generation()))
                .orElse(null);
    }

    private void requireCompatible(
            final Provider consumer,
            final Import imported,
            final Export exported,
            final Provider provider,
            final Class<?> eventType) {
        final PluginDescriptor.DependencyRef dependency =
                consumer.dependencies().get(exported.providerId());
        if (dependency == null
                || !VersionRange.parse(dependency.version()).contains(PluginVersion.parse(provider.pluginVersion()))) {
            throw new IllegalArgumentException(
                    "Public event provider version is outside the declared dependency range: " + exported.providerId());
        }
        if (!VersionRange.parse(imported.contractVersion()).contains(PluginVersion.parse(exported.contractVersion()))) {
            throw new IllegalArgumentException("Public event contract version is incompatible: " + imported.route());
        }
        if (!imported.eventType().equals(exported.eventType())
                || !imported.eventType().equals(eventType.getName())) {
            throw new IllegalArgumentException("Public event contract type does not match: " + imported.route());
        }
        final ClassLoader required = EventBus.class.getClassLoader();
        if (eventType.getClassLoader() != required) {
            throw new IllegalArgumentException("Public event payload type must be owned by the shared SDK"
                    + " ClassLoader: " + eventType.getName());
        }
    }

    private static boolean isEnvelopeType(final String eventType) {
        return CUSTOM_ENVELOPE_EVENT_TYPE.equals(eventType);
    }

    private record Provider(
            PluginEventOwnerKey owner,
            String pluginVersion,
            Map<String, Export> exports,
            Map<EventRouteKey, Import> imports,
            Map<String, PluginDescriptor.DependencyRef> dependencies) {}

    // Public event payload types are SDK-owned. Resolving them through the shared SDK
    // loader keeps one payload class per event route across every plugin generation.
    private static Class<? extends EventBus.TurboismEvent> requireSharedSdkType(final String eventType) {
        final ClassLoader sdkLoader = EventBus.class.getClassLoader();
        final Class<?> type;
        try {
            type = HostClassCache.load(sdkLoader, eventType, false);
        } catch (ClassNotFoundException failure) {
            throw new IllegalArgumentException(
                    "Public event payload type is not available from the shared SDK: " + eventType, failure);
        }
        if (!EventBus.TurboismEvent.class.isAssignableFrom(type)
                || !type.isRecord()
                || !Modifier.isFinal(type.getModifiers())
                || type.getClassLoader() != sdkLoader) {
            throw new IllegalArgumentException(
                    "Public event payload type must be a final shared SDK event record: " + eventType);
        }
        // isAssignableFrom(type) verifies TurboismEvent subtype before narrowing.
        @SuppressWarnings("unchecked")
        final Class<? extends EventBus.TurboismEvent> eventClass = (Class<? extends EventBus.TurboismEvent>) type;
        return eventClass;
    }

    private record Export(String providerId, String id, String contractVersion, String eventType) {
        private static Export of(final String providerId, final PluginDescriptor.EventExport exported) {
            return new Export(providerId, exported.id(), exported.contractVersion(), exported.eventType());
        }
    }

    private record Import(EventRouteKey route, String contractVersion, String eventType, boolean required) {
        private static Import of(final PluginDescriptor.EventImport imported) {
            return new Import(
                    new EventRouteKey(imported.providerId(), imported.eventId()),
                    imported.contractVersion(),
                    imported.eventType(),
                    imported.required());
        }
    }

    private record PublicClaim(PluginEventOwnerKey owner, EventRouteKey route, String eventType) {}

    private record PublicRoute(EventRouteKey key, String eventType) {}

    private record MayReceiveKey(PluginEventOwnerKey owner, Class<?> eventType, EventRouteKey routeKey) {}

    private record RouteSnapshot(
            Map<String, PublicRoute> routesByType,
            Map<EventRouteKey, PublicRoute> routesByKey,
            Map<String, Provider> activeByPluginId,
            Map<PluginEventOwnerKey, Provider> admittedByOwner,
            Map<String, Provider> effectiveByPluginId,
            ConcurrentHashMap<MayReceiveKey, Boolean> mayReceiveCache) {
        private static final RouteSnapshot EMPTY =
                new RouteSnapshot(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), new ConcurrentHashMap<>());
    }
}
