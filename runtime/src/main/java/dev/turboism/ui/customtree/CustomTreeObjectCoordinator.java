package dev.turboism.ui.customtree;

import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Generic session-scoped coordinator owning registered custom object types, synthetic entries,
 * monotonic revision tracking, and event-driven model-close cleanup.
 *
 * @param <T> custom object type definition
 * @param <O> custom object snapshot
 * @param <E> synthetic row entry payload
 */
public class CustomTreeObjectCoordinator<T, O, E extends CustomTreeSyntheticEntrySupport<T, O>>
        implements AutoCloseable {

    private final CustomTreeObjectDescriptor<T, O, E> descriptor;
    private final String lifecycleEventOwnerId;
    private final String refreshEventOwnerId;
    private final String typeLabelPrefix;
    private final Object lock = new Object();
    private final Map<TypeKey, T> types = new LinkedHashMap<>();
    private final Map<ObjectKey, StoredObject<O>> objects = new LinkedHashMap<>();
    private final AtomicLong revision = new AtomicLong();
    private final List<RefreshListenerBinding> refreshListeners = new ArrayList<>();
    private volatile RuntimeEventBroker eventBroker = RuntimeEventBroker.synchronousOnly();
    private volatile boolean anyObjects;
    private Registration projectFileSubscription;
    private boolean closed;

    /**
     * Creates a generic custom tree object coordinator.
     *
     * @param descriptor descriptor adapting tree-specific SDK types and entries
     * @param lifecycleEventOwnerId event owner key for {@link ProjectFileLifecycleEvent.After}
     * @param refreshEventOwnerId event owner key for internal refresh listener bindings
     * @param typeLabelPrefix error message prefix for type registration errors
     */
    public CustomTreeObjectCoordinator(
            final CustomTreeObjectDescriptor<T, O, E> descriptor,
            final String lifecycleEventOwnerId,
            final String refreshEventOwnerId,
            final String typeLabelPrefix) {
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.lifecycleEventOwnerId = Objects.requireNonNull(lifecycleEventOwnerId, "lifecycleEventOwnerId");
        this.refreshEventOwnerId = Objects.requireNonNull(refreshEventOwnerId, "refreshEventOwnerId");
        this.typeLabelPrefix = Objects.requireNonNull(typeLabelPrefix, "typeLabelPrefix");
    }

    /**
     * Returns the descriptor bound to this coordinator.
     *
     * @return descriptor bound to this coordinator
     */
    public final CustomTreeObjectDescriptor<T, O, E> descriptor() {
        return descriptor;
    }

    /**
     * Attaches to the session event broker for synchronous model-close cleanup.
     *
     * @param broker session event broker
     */
    public final void attachEventBroker(final RuntimeEventBroker broker) {
        Objects.requireNonNull(broker, "broker");
        final PluginEventOwnerKey owner = broker.pluginOwner(lifecycleEventOwnerId);
        final Registration previous;
        synchronized (lock) {
            if (closed) {
                return;
            }
            eventBroker = broker;
            for (final RefreshListenerBinding binding : refreshListeners) {
                binding.rebindLocked(broker);
            }
            previous = projectFileSubscription;
            projectFileSubscription = broker.subscribeInternal(
                    owner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, this::onProjectFileAfter);
        }
        if (previous != null) {
            previous.close();
        }
    }

    private void onProjectFileAfter(final ProjectFileLifecycleEvent.After event) {
        final ProjectFileOperationResult result = event.result();
        if (!result.succeeded() || result.request().operation() != ProjectFileOperationType.CLOSE) {
            return;
        }
        result.content()
                .filter(content -> content.kind() == ProjectContentKind.MODEL)
                .ifPresent(content -> removeModel(content.contentId()));
    }

    private record TypeKey(String pluginId, String typeId) {}

    private record ObjectKey(String pluginId, String modelGuid, String objectId) {}

    private record StoredObject<O>(String pluginId, O object) {}

    /**
     * Registers a custom object type owned by {@code pluginId}.
     *
     * @param pluginId owning plugin ID
     * @param type immutable custom object type
     */
    public final void registerType(final String pluginId, final T type) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(type, "type");
        final String typeId = descriptor.typeIdOfType(type);
        synchronized (lock) {
            final TypeKey key = new TypeKey(pluginId, typeId);
            if (types.containsKey(key)) {
                throw new IllegalStateException(typeLabelPrefix + " is already registered: " + typeId);
            }
            types.put(key, type);
        }
        bumpRevisionAndNotify();
    }

    /**
     * Unregisters a custom object type and removes every object bound to it.
     *
     * @param pluginId owning plugin ID
     * @param typeId type identifier to remove
     */
    public final void unregisterType(final String pluginId, final String typeId) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(typeId, "typeId");
        boolean changed;
        synchronized (lock) {
            changed = types.remove(new TypeKey(pluginId, typeId)) != null;
            final boolean removedObjects = objects.entrySet()
                    .removeIf(entry -> entry.getKey().pluginId().equals(pluginId)
                            && descriptor
                                    .typeIdOfObject(entry.getValue().object())
                                    .equals(typeId));
            anyObjects = !objects.isEmpty();
            changed |= removedObjects;
        }
        if (changed) {
            bumpRevisionAndNotify();
        }
    }

    /**
     * Inserts or replaces one custom object owned by {@code pluginId}.
     *
     * @param pluginId owning plugin ID
     * @param object immutable custom object snapshot
     */
    public final void upsertObject(final String pluginId, final O object) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(object, "object");
        final String typeId = descriptor.typeIdOfObject(object);
        synchronized (lock) {
            if (!types.containsKey(new TypeKey(pluginId, typeId))) {
                throw new IllegalStateException(typeLabelPrefix + " must be registered first: " + typeId);
            }
            objects.put(
                    new ObjectKey(pluginId, descriptor.modelGuidOf(object), descriptor.objectIdOf(object)),
                    new StoredObject<>(pluginId, object));
            anyObjects = true;
        }
        bumpRevisionAndNotify();
    }

    /**
     * Removes one custom object owned by {@code pluginId}.
     *
     * @param pluginId owning plugin ID
     * @param modelGuid model GUID
     * @param objectId object ID
     * @return {@code true} if removed
     */
    public final boolean removeObject(final String pluginId, final String modelGuid, final String objectId) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(modelGuid, "modelGuid");
        Objects.requireNonNull(objectId, "objectId");
        final boolean removed;
        synchronized (lock) {
            removed = objects.remove(new ObjectKey(pluginId, modelGuid, objectId)) != null;
            anyObjects = !objects.isEmpty();
        }
        if (removed) {
            bumpRevisionAndNotify();
        }
        return removed;
    }

    /**
     * Removes every custom object owned by {@code pluginId} for a single model.
     *
     * @param pluginId owning plugin ID
     * @param modelGuid model GUID
     */
    public final void removeAllForPluginModel(final String pluginId, final String modelGuid) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(modelGuid, "modelGuid");
        final boolean changed;
        synchronized (lock) {
            changed = objects.keySet()
                    .removeIf(key ->
                            key.pluginId().equals(pluginId) && key.modelGuid().equals(modelGuid));
            anyObjects = !objects.isEmpty();
        }
        if (changed) {
            bumpRevisionAndNotify();
        }
    }

    /**
     * Removes every custom object across all plugins for a closed model.
     *
     * @param modelGuid closed model GUID
     */
    public final void removeModel(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final boolean changed;
        synchronized (lock) {
            changed = objects.keySet().removeIf(key -> key.modelGuid().equals(modelGuid));
            anyObjects = !objects.isEmpty();
        }
        if (changed) {
            bumpRevisionAndNotify();
        }
    }

    /**
     * Removes every type and object contributed by an unloading plugin.
     *
     * @param pluginId unloading plugin identifier
     */
    public final void removePlugin(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        final boolean changed;
        synchronized (lock) {
            final boolean removedTypes =
                    types.keySet().removeIf(key -> key.pluginId().equals(pluginId));
            final boolean removedObjects =
                    objects.keySet().removeIf(key -> key.pluginId().equals(pluginId));
            anyObjects = !objects.isEmpty();
            changed = removedTypes || removedObjects;
        }
        if (changed) {
            bumpRevisionAndNotify();
        }
    }

    /**
     * Lists all objects owned by {@code pluginId} for one model.
     *
     * @param pluginId owning plugin ID
     * @param modelGuid model GUID
     * @return immutable snapshot list
     */
    public final List<O> listObjectsForPlugin(final String pluginId, final String modelGuid) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(modelGuid, "modelGuid");
        synchronized (lock) {
            final List<O> result = new ArrayList<>();
            for (final Map.Entry<ObjectKey, StoredObject<O>> entry : objects.entrySet()) {
                if (entry.getKey().pluginId().equals(pluginId)
                        && entry.getKey().modelGuid().equals(modelGuid)) {
                    result.add(entry.getValue().object());
                }
            }
            return List.copyOf(result);
        }
    }

    /**
     * Returns whether any synthetic custom object is currently registered.
     *
     * @return {@code true} when at least one synthetic custom object is registered
     */
    public final boolean hasAnyObjects() {
        return anyObjects;
    }

    /**
     * Resolves all renderable synthetic entries for one model across all plugins.
     *
     * @param modelGuid active model GUID
     * @return immutable ordered entry snapshot
     */
    public final List<E> entriesForModel(final String modelGuid) {
        if (!anyObjects || modelGuid == null || modelGuid.isBlank()) {
            return List.of();
        }
        synchronized (lock) {
            final List<E> result = new ArrayList<>();
            for (final Map.Entry<ObjectKey, StoredObject<O>> entry : objects.entrySet()) {
                if (!entry.getKey().modelGuid().equals(modelGuid)) {
                    continue;
                }
                final StoredObject<O> stored = entry.getValue();
                final T type = types.get(new TypeKey(stored.pluginId(), descriptor.typeIdOfObject(stored.object())));
                if (type != null) {
                    result.add(descriptor.createEntry(stored.pluginId(), stored.object(), type));
                }
            }
            return List.copyOf(result);
        }
    }

    /**
     * Resolves one currently registered synthetic entry.
     *
     * @param pluginId owning plugin ID
     * @param modelGuid model GUID
     * @param objectId object ID
     * @return matching entry
     */
    public final Optional<E> findEntry(final String pluginId, final String modelGuid, final String objectId) {
        if (pluginId == null || modelGuid == null || objectId == null) {
            return Optional.empty();
        }
        synchronized (lock) {
            final StoredObject<O> stored = objects.get(new ObjectKey(pluginId, modelGuid, objectId));
            if (stored == null) {
                return Optional.empty();
            }
            final T type = types.get(new TypeKey(stored.pluginId(), descriptor.typeIdOfObject(stored.object())));
            return type == null
                    ? Optional.empty()
                    : Optional.of(descriptor.createEntry(stored.pluginId(), stored.object(), type));
        }
    }

    /**
     * Returns the current monotonic revision counter.
     *
     * @return current monotonic revision counter
     */
    public final long revision() {
        return revision.get();
    }

    /**
     * Registers a listener notified whenever synthetic tree content changes.
     *
     * @param listener refresh callback
     */
    public final void addRefreshListener(final Runnable listener) {
        final Runnable value = Objects.requireNonNull(listener, "listener");
        final RefreshListenerBinding binding = new RefreshListenerBinding(refreshEventOwnerId, this, value);
        synchronized (lock) {
            if (closed) {
                return;
            }
            binding.rebindLocked(eventBroker);
            refreshListeners.add(binding);
        }
    }

    /**
     * Removes a previously registered refresh listener.
     *
     * @param listener refresh callback
     */
    public final void removeRefreshListener(final Runnable listener) {
        if (listener == null) {
            return;
        }
        synchronized (lock) {
            for (int i = 0; i < refreshListeners.size(); i++) {
                final RefreshListenerBinding binding = refreshListeners.get(i);
                if (binding.listener.equals(listener)) {
                    refreshListeners.remove(i);
                    binding.closeLocked();
                    return;
                }
            }
        }
    }

    private void bumpRevisionAndNotify() {
        revision.incrementAndGet();
        eventBroker.publishRuntimeSync(new CustomTreeRefreshEvent(this));
    }

    @Override
    public final void close() {
        final Registration subscription;
        synchronized (lock) {
            closed = true;
            subscription = projectFileSubscription;
            projectFileSubscription = null;
            for (final RefreshListenerBinding binding : refreshListeners) {
                binding.closeLocked();
            }
            refreshListeners.clear();
            types.clear();
            objects.clear();
            anyObjects = false;
        }
        if (subscription != null) {
            subscription.close();
        }
        revision.incrementAndGet();
    }

    private record CustomTreeRefreshEvent(CustomTreeObjectCoordinator<?, ?, ?> source)
            implements EventBus.TurboismEvent {}

    private static final class RefreshListenerBinding {
        private final String ownerId;
        private final CustomTreeObjectCoordinator<?, ?, ?> source;
        private final Runnable listener;
        private Registration registration;

        private RefreshListenerBinding(
                final String ownerId, final CustomTreeObjectCoordinator<?, ?, ?> source, final Runnable listener) {
            this.ownerId = ownerId;
            this.source = source;
            this.listener = listener;
        }

        void rebindLocked(final RuntimeEventBroker broker) {
            closeLocked();
            registration = broker.subscribeInternal(
                    broker.pluginOwner(ownerId), CustomTreeRefreshEvent.class, EventPriority.NORMAL, event -> {
                        if (event.source() == source) {
                            listener.run();
                        }
                    });
        }

        void closeLocked() {
            final Registration current = registration;
            registration = null;
            if (current != null) {
                current.close();
            }
        }
    }
}
