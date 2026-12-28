package dev.turboism.adapter.cubism.mirror;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredRequest;
import dev.turboism.sdk.cubism.mirror.DuplicateMirroredResult;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDirection;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncResult;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Session-scoped owner of active Mirror Relation registrations, per-relation listeners, conflict
 * debouncing, and native Cubism mirror operations.
 */
public final class MirrorRelationCoordinator implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(MirrorRelationCoordinator.class.getName());
    private static final long CONFLICT_DEBOUNCE_MILLIS = 800L;

    private final Object mutationLock = new Object();
    private final Map<String, Map<String, OwnedRelation>> relationsByModel = new ConcurrentHashMap<>();
    private final Map<String, Long> lastConflictNotifyMs = new ConcurrentHashMap<>();
    private final AtomicReference<NativeBinding> nativeBinding = new AtomicReference<>();
    private final AtomicReference<EditorAuthoringWriter> authoringWriter = new AtomicReference<>();
    private final AtomicReference<Registration> projectFileSubscription = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile boolean anyRelations;
    private volatile boolean anyEnabledRelations;
    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches to the session event broker so closed models purge their mirror relations and
     * cached baselines synchronously and mirror events are published on the unified EventBus.
     *
     * @param broker session event broker to attach, never {@code null}
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        final Registration toClose;
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Mirror relation coordinator already belongs to another broker.");
            }
            if (eventBroker == value && projectFileSubscription.get() != null) {
                return;
            }
            eventBroker = value;
            if (closed.get()) {
                return;
            }
            final PluginEventOwnerKey owner = value.pluginOwner("turboism.runtime.mirror-relations");
            final Registration next = value.subscribeInternal(
                    owner, ProjectFileLifecycleEvent.After.class, EventPriority.HIGHEST, this::onProjectFileAfter);
            if (closed.get()) {
                toClose = next;
            } else {
                toClose = projectFileSubscription.getAndSet(next);
            }
        }
        if (toClose != null) {
            toClose.close();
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

    private record OwnedRelation(
            String pluginId,
            MirrorRelationDefinition definition,
            MirrorRelationListener listener,
            Object registrationToken,
            Runnable onRetired) {}

    private record NativeBinding(NativeMirrorOperations operations, NativeMirrorSyncEngine syncEngine) {}

    /** Binds the native host engine once the mirror sync hook installs. */
    void bindNative(final NativeMirrorOperations operations, final NativeMirrorSyncEngine syncEngine) {
        nativeBinding.set(new NativeBinding(
                Objects.requireNonNull(operations, "operations"), Objects.requireNonNull(syncEngine, "syncEngine")));
        for (final String modelGuid : relationsByModel.keySet()) {
            syncEngine.primeRelationBaselines(modelGuid);
        }
    }

    /** Detaches the native host engine when the host session disconnects. */
    public void disconnectNative() {
        nativeBinding.set(null);
    }

    /**
     * Binds the active Editor authoring writer so mirror mutations join active transaction envelopes.
     *
     * @param writer active authoring writer for the connected modeling document
     */
    public void bindAuthoringWriter(final EditorAuthoringWriter writer) {
        authoringWriter.set(Objects.requireNonNull(writer, "writer"));
    }

    /** Detaches the active Editor authoring writer when the host session disconnects. */
    public void disconnectAuthoringWriter() {
        authoringWriter.set(null);
    }

    EditorAuthoringWriter authoringWriter() {
        return authoringWriter.get();
    }

    /**
     * Returns true when the native Cubism mirror engine is active.
     *
     * @return {@code true} if is available
     */
    public boolean isAvailable() {
        return nativeBinding.get() != null;
    }

    /**
     * Validates strict 1:1 point-line topology between two objects on an open model.
     *
     * @param modelGuid the model guid
     * @param left the left
     * @param right the right
     * @param axis the axis
     * @return the validate topology
     */
    public TopologyCheckResult validateTopology(
            final String modelGuid,
            final MirrorRelationTarget left,
            final MirrorRelationTarget right,
            final MirrorAxisSpec axis) {
        final NativeBinding binding = nativeBinding.get();
        if (binding == null) {
            return TopologyCheckResult.incompatible(
                    "Mirror relation host service is unavailable.", "", 0, 0, 0, 0, 0, 0, 0, 0);
        }
        return binding.operations().validateTopology(modelGuid, left, right, axis);
    }

    /**
     * Duplicates one source object across the mirror axis inside one native undo step.
     *
     * @param request the request
     * @return the duplicate mirrored
     */
    public DuplicateMirroredResult duplicateMirrored(final DuplicateMirroredRequest request) {
        final NativeBinding binding = nativeBinding.get();
        if (binding == null) {
            return DuplicateMirroredResult.failed("Mirror relation host service is unavailable.");
        }
        return binding.operations().duplicateMirrored(request);
    }

    /**
     * Executes an explicit one-shot full synchronization for one relation definition.
     *
     * @param relation the relation
     * @param direction the direction
     * @return the sync now
     */
    public MirrorSyncResult syncNow(final MirrorRelationDefinition relation, final MirrorDirection direction) {
        final NativeBinding binding = nativeBinding.get();
        if (binding == null) {
            return MirrorSyncResult.failed("Mirror relation host service is unavailable.");
        }
        final MirrorSyncResult result = binding.operations().syncNow(relation, direction);
        binding.syncEngine().primeRelationBaselines(relation.modelGuid());
        return result;
    }

    /**
     * Activates live bidirectional synchronization for one relation owned by {@code pluginId} without
     * registering a direct synchronous listener; mirror events are delivered asynchronously via the
     * attached {@link RuntimeEventBroker}.
     *
     * @param pluginId owning plugin identifier
     * @param definition relation definition to activate
     * @return idempotent registration handle that deactivates this relation when closed
     */
    public Registration activateRelation(final String pluginId, final MirrorRelationDefinition definition) {
        return activateRelationInternal(
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(definition, "definition"),
                null,
                new Object(),
                null);
    }

    Registration activateRelation(
            final String pluginId,
            final MirrorRelationDefinition definition,
            final Object registrationToken,
            final Runnable onRetired) {
        return activateRelationInternal(
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(definition, "definition"),
                null,
                Objects.requireNonNull(registrationToken, "registrationToken"),
                onRetired);
    }

    /**
     * Activates live bidirectional synchronization for one relation owned by {@code pluginId}.
     *
     * @param pluginId the plugin id
     * @param definition the definition
     * @param listener the listener
     * @return the activate relation
     */
    public Registration activateRelation(
            final String pluginId, final MirrorRelationDefinition definition, final MirrorRelationListener listener) {
        return activateRelationInternal(
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(definition, "definition"),
                Objects.requireNonNull(listener, "listener"),
                new Object(),
                null);
    }

    boolean isRegistrationActive(final String modelGuid, final String relationId, final Object registrationToken) {
        final Map<String, OwnedRelation> map = relationsByModel.get(modelGuid);
        if (map == null) {
            return false;
        }
        final OwnedRelation existing = map.get(relationId);
        return existing != null && existing.registrationToken() == registrationToken;
    }

    private Registration activateRelationInternal(
            final String pluginId,
            final MirrorRelationDefinition definition,
            final MirrorRelationListener listener,
            final Object registrationToken,
            final Runnable onRetired) {
        final List<OwnedRelation> retired = new ArrayList<>();
        synchronized (mutationLock) {
            final Map<String, OwnedRelation> perModel =
                    relationsByModel.computeIfAbsent(definition.modelGuid(), ignored -> new ConcurrentHashMap<>());
            // Evict any duplicate registration for the same unordered endpoint pair so two active relations never
            // self-conflict.
            perModel.entrySet().removeIf(entry -> {
                if (!entry.getKey().equals(definition.relationId())
                        && sameEndpointPair(entry.getValue().definition(), definition)) {
                    retired.add(entry.getValue());
                    return true;
                }
                return false;
            });
            final OwnedRelation owned = new OwnedRelation(pluginId, definition, listener, registrationToken, onRetired);
            final OwnedRelation replaced = perModel.put(definition.relationId(), owned);
            if (replaced != null) {
                retired.add(replaced);
            }
            recomputeRelationFlags();
        }
        retireAll(retired);

        final NativeBinding binding = nativeBinding.get();
        if (binding != null) {
            binding.syncEngine().primeRelationBaselines(definition.modelGuid());
        }

        final AtomicBoolean released = new AtomicBoolean();
        return () -> {
            if (released.compareAndSet(false, true)) {
                synchronized (mutationLock) {
                    final Map<String, OwnedRelation> map = relationsByModel.get(definition.modelGuid());
                    if (map != null) {
                        map.computeIfPresent(
                                definition.relationId(),
                                (k, existing) -> existing.pluginId().equals(pluginId)
                                                && existing.registrationToken() == registrationToken
                                        ? null
                                        : existing);
                        if (map.isEmpty()) {
                            relationsByModel.remove(definition.modelGuid(), map);
                        }
                        recomputeRelationFlags();
                    }
                }
            }
        };
    }

    private static boolean sameEndpointPair(
            final MirrorRelationDefinition first, final MirrorRelationDefinition second) {
        final String a1 = first.leftGuid();
        final String b1 = first.rightGuid();
        final String a2 = second.leftGuid();
        final String b2 = second.rightGuid();
        return (a1.equals(a2) && b1.equals(b2)) || (a1.equals(b2) && b1.equals(a2));
    }

    /**
     * Updates configuration of an already active Mirror Relation without interrupting its lifecycle.
     *
     * @param pluginId the plugin id
     * @param definition the definition
     */
    public void updateRelation(final String pluginId, final MirrorRelationDefinition definition) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(definition, "definition");
        synchronized (mutationLock) {
            final Map<String, OwnedRelation> perModel = relationsByModel.get(definition.modelGuid());
            if (perModel == null) {
                return;
            }
            perModel.computeIfPresent(
                    definition.relationId(),
                    (id, existing) -> existing.pluginId().equals(pluginId)
                            ? new OwnedRelation(
                                    pluginId,
                                    definition,
                                    existing.listener(),
                                    existing.registrationToken(),
                                    existing.onRetired())
                            : existing);
            recomputeRelationFlags();
        }
        final NativeBinding binding = nativeBinding.get();
        if (binding != null) {
            binding.syncEngine().primeRelationBaselines(definition.modelGuid());
        }
    }

    /**
     * Returns whether any Mirror Relation (enabled or paused) is currently registered.
     *
     * @return {@code true} when at least one Mirror Relation is registered
     */
    public boolean hasAnyRelations() {
        return anyRelations;
    }

    /**
     * Returns whether any enabled Mirror Relation is currently registered.
     *
     * @return {@code true} when at least one enabled Mirror Relation is registered
     */
    public boolean hasAnyEnabledRelations() {
        return anyEnabledRelations;
    }

    private void recomputeRelationFlags() {
        boolean hasAny = false;
        boolean hasEnabled = false;
        for (final Map<String, OwnedRelation> perModel : relationsByModel.values()) {
            if (perModel.isEmpty()) {
                continue;
            }
            hasAny = true;
            for (final OwnedRelation owned : perModel.values()) {
                if (owned.definition().enabled()) {
                    hasEnabled = true;
                    break;
                }
            }
            if (hasEnabled) {
                break;
            }
        }
        anyRelations = hasAny;
        anyEnabledRelations = hasEnabled;
    }

    /**
     * Returns all registered Mirror Relations for one model.
     *
     * @param modelGuid the model guid
     * @return the list relations
     */
    public List<MirrorRelationDefinition> listRelations(final String modelGuid) {
        final Map<String, OwnedRelation> map = relationsByModel.get(modelGuid);
        if (map == null || map.isEmpty()) {
            return List.of();
        }
        final List<MirrorRelationDefinition> list = new ArrayList<>(map.size());
        for (final OwnedRelation owned : map.values()) {
            list.add(owned.definition());
        }
        return List.copyOf(list);
    }

    /** Returns all currently enabled Mirror Relations for one model. */
    List<MirrorRelationDefinition> enabledRelations(final String modelGuid) {
        final Map<String, OwnedRelation> map = relationsByModel.get(modelGuid);
        if (map == null || map.isEmpty()) {
            return List.of();
        }
        final List<MirrorRelationDefinition> list = new ArrayList<>(map.size());
        for (final OwnedRelation owned : map.values()) {
            if (owned.definition().enabled()) {
                list.add(owned.definition());
            }
        }
        return list;
    }

    /** Appends auto-mapped parameter rules discovered during a live edit and notifies the relation listener. */
    void appendAutoMappedRules(
            final String modelGuid, final String relationId, final List<MirrorParameterRule> addedRules) {
        if (addedRules.isEmpty()) {
            return;
        }
        final MirrorRelationListener listener;
        final List<MirrorParameterRule> finalized;
        synchronized (mutationLock) {
            if (closed.get()) {
                return;
            }
            final Map<String, OwnedRelation> map = relationsByModel.get(modelGuid);
            if (map == null) {
                return;
            }
            final OwnedRelation current = map.get(relationId);
            if (current == null) {
                return;
            }
            final Map<String, MirrorParameterRule> merged = new LinkedHashMap<>();
            for (final MirrorParameterRule existing : current.definition().parameterRules()) {
                merged.put(existing.sourceParameterId(), existing);
            }
            for (final MirrorParameterRule added : addedRules) {
                merged.putIfAbsent(added.sourceParameterId(), added);
            }
            finalized = List.copyOf(merged.values());
            final MirrorRelationDefinition updated = current.definition().withParameterRules(finalized);
            final OwnedRelation updatedOwned = new OwnedRelation(
                    current.pluginId(), updated, current.listener(), current.registrationToken(), current.onRetired());
            if (!map.replace(relationId, current, updatedOwned)) {
                return;
            }
            listener = current.listener();
        }
        if (listener != null) {
            try {
                listener.onParametersAutoMapped(relationId, finalized);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        publishEvent(new MirrorParametersAutoMappedEvent(relationId, modelGuid, finalized));
    }

    /**
     * Inspects bound parameters on a live target object.
     *
     * @param modelGuid the model guid
     * @param kind the kind
     * @param objectGuid the object guid
     * @return the inspect bound parameters
     */
    public List<MirrorBoundParameterInfo> inspectBoundParameters(
            final String modelGuid, final MirrorObjectKind kind, final String objectGuid) {
        final NativeBinding binding = nativeBinding.get();
        return binding == null ? List.of() : binding.operations().inspectBoundParameters(modelGuid, objectGuid);
    }

    /**
     * Lists all parameters declared on an open model.
     *
     * @param modelGuid the model guid
     * @return the list model parameters
     */
    public List<MirrorBoundParameterInfo> listModelParameters(final String modelGuid) {
        final NativeBinding binding = nativeBinding.get();
        return binding == null ? List.of() : binding.operations().listModelParameters(modelGuid);
    }

    /**
     * Resolves a live target descriptor by GUID or ID.
     *
     * @param modelGuid the model guid
     * @param kind the kind
     * @param objectIdOrGuid the object id or guid
     * @return the resolved target
     */
    public MirrorRelationTarget resolveTarget(
            final String modelGuid, final MirrorObjectKind kind, final String objectIdOrGuid) {
        final NativeBinding binding = nativeBinding.get();
        return binding == null ? null : binding.operations().resolveTarget(modelGuid, kind, objectIdOrGuid);
    }

    /**
     * Selects object GUIDs in Cubism's active editor selection.
     *
     * @param modelGuid the model guid
     * @param objectGuids the object guids
     */
    public void selectTargets(final String modelGuid, final List<String> objectGuids) {
        final NativeBinding binding = nativeBinding.get();
        if (binding != null) {
            binding.operations().selectTargets(modelGuid, objectGuids);
        }
    }

    /** Notifies the owning relation listener of a blocked simultaneous edit with per-relation debouncing. */
    void notifySimultaneousEditBlocked(final MirrorConflictEvent event) {
        final String key = conflictDebounceKey(event.modelGuid(), event.relationId());
        final long now = System.currentTimeMillis();
        final Long previous = lastConflictNotifyMs.get(key);
        if (previous != null && now - previous < CONFLICT_DEBOUNCE_MILLIS) {
            return;
        }
        lastConflictNotifyMs.put(key, now);
        final Map<String, OwnedRelation> map = relationsByModel.get(event.modelGuid());
        final OwnedRelation owned = map == null ? null : map.get(event.relationId());
        if (owned == null) {
            return;
        }
        if (owned.listener() != null) {
            try {
                owned.listener().onSimultaneousEditBlocked(event);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        publishEvent(event);
    }

    /** Notifies the owning relation listener that a relation's health status changed. */
    void notifyHealthChanged(final MirrorRelationHealthEvent event) {
        final Map<String, OwnedRelation> map = relationsByModel.get(event.modelGuid());
        final OwnedRelation owned = map == null ? null : map.get(event.relationId());
        if (owned == null) {
            return;
        }
        if (owned.listener() != null) {
            try {
                owned.listener().onHealthChanged(event);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
            }
        }
        publishEvent(event);
    }

    private void publishEvent(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Purges all relations and cached baselines associated with a closed model document.
     *
     * @param modelGuid the model guid
     */
    public void removeModel(final String modelGuid) {
        if (modelGuid == null || modelGuid.isBlank()) {
            return;
        }
        final Map<String, OwnedRelation> removed;
        synchronized (mutationLock) {
            removed = relationsByModel.remove(modelGuid);
            recomputeRelationFlags();
        }
        if (removed != null) {
            retireAll(removed.values());
        }
        lastConflictNotifyMs.keySet().removeIf(k -> k.startsWith(modelGuid + ':'));
        final NativeBinding binding = nativeBinding.get();
        if (binding != null) {
            binding.syncEngine().removeModel(modelGuid);
        }
    }

    /**
     * Removes every relation registered by {@code pluginId} upon plugin unload.
     *
     * @param pluginId the plugin id
     */
    public void clearPlugin(final String pluginId) {
        if (pluginId == null || pluginId.isBlank()) {
            return;
        }
        final List<OwnedRelation> retired = new ArrayList<>();
        synchronized (mutationLock) {
            for (final Map.Entry<String, Map<String, OwnedRelation>> entry : relationsByModel.entrySet()) {
                final Map<String, OwnedRelation> map = entry.getValue();
                map.values().removeIf(owned -> {
                    if (pluginId.equals(owned.pluginId())) {
                        retired.add(owned);
                        return true;
                    }
                    return false;
                });
                if (map.isEmpty()) {
                    relationsByModel.remove(entry.getKey(), map);
                }
            }
            recomputeRelationFlags();
        }
        for (final OwnedRelation owned : retired) {
            lastConflictNotifyMs.remove(conflictDebounceKey(
                    owned.definition().modelGuid(), owned.definition().relationId()));
        }
        retireAll(retired);
    }

    @Override
    public void close() {
        final Registration subscription;
        synchronized (this) {
            closed.set(true);
            subscription = projectFileSubscription.getAndSet(null);
        }
        if (subscription != null) {
            subscription.close();
        }
        nativeBinding.set(null);
        final List<OwnedRelation> retired = new ArrayList<>();
        synchronized (mutationLock) {
            for (final Map<String, OwnedRelation> map : relationsByModel.values()) {
                retired.addAll(map.values());
            }
            relationsByModel.clear();
            anyRelations = false;
            anyEnabledRelations = false;
        }
        lastConflictNotifyMs.clear();
        retireAll(retired);
    }

    private static String conflictDebounceKey(final String modelGuid, final String relationId) {
        return modelGuid + ':' + relationId;
    }

    private static void retireAll(final Collection<OwnedRelation> retired) {
        Throwable fatalFailure = null;
        for (final OwnedRelation owned : retired) {
            if (owned.onRetired() == null) {
                continue;
            }
            try {
                owned.onRetired().run();
            } catch (final Throwable failure) {
                // @containment-exempt: retire every displaced mirror listener and propagate only fatal errors
                if (FatalErrors.isFatal(failure)) {
                    fatalFailure = FatalErrors.mergeForCleanup(fatalFailure, failure);
                } else {
                    LOG.log(System.Logger.Level.WARNING, "Mirror relation retirement callback failed", failure);
                }
            }
        }
        if (fatalFailure != null) {
            throw FatalErrors.propagate(fatalFailure);
        }
    }
}
