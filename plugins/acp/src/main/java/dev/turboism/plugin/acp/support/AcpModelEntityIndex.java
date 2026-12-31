package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.cubism.ArtMeshSnapshot;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DeformerSnapshot;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.ParameterSnapshot;
import dev.turboism.sdk.cubism.model.ModelObjectDescriptor;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.ModelHierarchy;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.plugin.CancellationToken;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.task.PluginTaskKind;
import dev.turboism.sdk.task.PluginTaskPriority;
import dev.turboism.sdk.task.PluginTaskRequest;
import dev.turboism.sdk.task.PluginTaskScheduler;
import dev.turboism.sdk.task.TaskId;
import dev.turboism.sdk.task.TaskSubmission;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Event-driven, lazy cache of active Cubism model entities for ACP {@code @} mention completion
 * and prompt context enrichment.
 *
 * <p>Stores only immutable {@link ModelEntity} value records — never host model, document, or
 * Swing references. Refreshes on demand only when marked dirty by lifecycle events, using
 * single-flight one-shot {@link PluginTaskScheduler} tasks with zero timers or background polling
 * threads.</p>
 */
public final class AcpModelEntityIndex {

    private static final String REFRESH_TASK_ID_PREFIX = "acp.model-entity-index.";
    private static final String OBJECT_KEY_PREFIX = "obj:";
    private static final String PARAM_KEY_PREFIX = "param:";

    private static final Comparator<ModelEntity> ENTITY_ORDER = Comparator.comparing(
                    ModelEntity::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(ModelEntity::id, String.CASE_INSENSITIVE_ORDER);

    /** Category of an indexed Live2D Cubism model entity. */
    public enum EntityKind {
        /** ArtMesh drawable object. */
        ART_MESH("ArtMesh"),
        /** Warp deformer object. */
        WARP_DEFORMER("Warp Deformer"),
        /** Rotation deformer object. */
        ROTATION_DEFORMER("Rotation Deformer"),
        /** Part container object. */
        PART("Part"),
        /** Model parameter. */
        PARAMETER("Parameter");

        private final String defaultLabel;

        EntityKind(final String defaultLabel) {
            this.defaultLabel = defaultLabel;
        }

        /**
         * Returns the canonical English label used in prompt context metadata.
         *
         * @return canonical English kind label
         */
        public String defaultLabel() {
            return defaultLabel;
        }
    }

    /**
     * Immutable value record for one addressable Cubism model entity.
     *
     * @param id stable Editor-assigned entity identifier
     * @param name human-readable display name (falls back to {@code id} when blank)
     * @param kind entity category
     * @param parentSummary optional parent or enclosing group summary, never {@code null}
     */
    public record ModelEntity(String id, String name, EntityKind kind, String parentSummary) {
        /**
         * Validates and normalizes entity metadata.
         *
         * @param id entity identifier
         * @param name entity display name
         * @param kind entity category
         * @param parentSummary parent or group summary
         */
        public ModelEntity {
            id = Objects.requireNonNull(id, "id").strip();
            final String normalizedName = name == null ? "" : name.strip();
            name = normalizedName.isEmpty() ? id : normalizedName;
            kind = Objects.requireNonNull(kind, "kind");
            parentSummary = parentSummary == null ? "" : parentSummary.strip();
        }
    }

    /** Availability of model entity data for the active modeling document. */
    public enum ModelEntityStatus {
        /** An active modeling document is open and model entity queries succeeded. */
        AVAILABLE,
        /** No active modeling document is open or model query services are unavailable. */
        NO_ACTIVE_MODEL
    }

    /** Immutable snapshot of indexed model entities paired with active-model availability. */
    public static final class ModelEntitySnapshot {
        /** Canonical empty snapshot representing no active modeling document. */
        public static final ModelEntitySnapshot NO_MODEL =
                new ModelEntitySnapshot(List.of(), ModelEntityStatus.NO_ACTIVE_MODEL);

        private final List<ModelEntity> entities;
        private final ModelEntityStatus status;
        private final Map<String, ModelEntity> entitiesById;

        /**
         * Defensively copies {@code entities}, indexes entities by identifier, and validates {@code status}.
         *
         * @param entities indexed model entities in stable display order
         * @param status active-model availability status
         */
        public ModelEntitySnapshot(final List<ModelEntity> entities, final ModelEntityStatus status) {
            this.entities = entities == null ? List.of() : List.copyOf(entities);
            this.status = Objects.requireNonNull(status, "status");
            if (this.entities.isEmpty()) {
                this.entitiesById = Map.of();
            } else {
                final Map<String, ModelEntity> byId =
                        new HashMap<>(Math.max(16, (int) (this.entities.size() / 0.75f) + 1));
                for (final ModelEntity entity : this.entities) {
                    byId.putIfAbsent(entity.id(), entity);
                }
                this.entitiesById = java.util.Collections.unmodifiableMap(byId);
            }
        }

        /**
         * Returns the immutable list of indexed model entities in stable display order.
         *
         * @return indexed model entities
         */
        public List<ModelEntity> entities() {
            return entities;
        }

        /**
         * Returns the active-model availability status observed when this snapshot was built.
         *
         * @return active-model availability status
         */
        public ModelEntityStatus status() {
            return status;
        }

        /**
         * Reports whether an active modeling document was observed when this snapshot was built.
         *
         * @return {@code true} if an active model was available
         */
        public boolean hasActiveModel() {
            return status == ModelEntityStatus.AVAILABLE;
        }

        /**
         * Looks up an entity by its exact identifier in {@code O(1)} time.
         *
         * @param id entity identifier
         * @return matching entity, if present
         */
        public Optional<ModelEntity> findById(final String id) {
            if (id == null || id.isBlank() || entitiesById.isEmpty()) {
                return Optional.empty();
            }
            return Optional.ofNullable(entitiesById.get(id));
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) return true;
            if (!(obj instanceof ModelEntitySnapshot other)) return false;
            return status == other.status && Objects.equals(entities, other.entities);
        }

        @Override
        public int hashCode() {
            return Objects.hash(entities, status);
        }

        @Override
        public String toString() {
            return "ModelEntitySnapshot[entities=" + entities + ", status=" + status + "]";
        }
    }

    private final Object lock = new Object();
    private final AtomicLong generation = new AtomicLong();
    private final AtomicBoolean refreshInFlight = new AtomicBoolean();
    private final AtomicLong taskSequence = new AtomicLong();
    private volatile boolean dirty = true;
    private volatile ModelEntitySnapshot cached = ModelEntitySnapshot.NO_MODEL;

    /** Marks the cached index dirty so the next read or async refresh rebuilds from the active document. */
    public void invalidate() {
        synchronized (lock) {
            generation.incrementAndGet();
            dirty = true;
        }
    }

    /** Clears all cached entries and resets active-model status (called on document close or teardown). */
    public void clear() {
        synchronized (lock) {
            generation.incrementAndGet();
            cached = ModelEntitySnapshot.NO_MODEL;
            dirty = true;
        }
    }

    /**
     * Reports whether the index will rebuild on the next {@link #snapshot(PluginContext)} call.
     *
     * @return {@code true} if dirty
     */
    public boolean isDirty() {
        return dirty;
    }

    /**
     * Returns the monotonic invalidation generation counter for this index.
     *
     * @return current generation
     */
    public long generation() {
        return generation.get();
    }

    /**
     * Returns the currently cached model entity snapshot without blocking or querying host services.
     *
     * @return last cached immutable snapshot
     */
    public ModelEntitySnapshot cachedSnapshot() {
        return cached;
    }

    /**
     * Reports whether the last cached snapshot observed an active modeling document.
     *
     * @return {@code true} if an active model was observed
     */
    public boolean hasActiveModel() {
        return cached.hasActiveModel();
    }

    /**
     * Returns the current model entity snapshot, rebuilding from {@code context} only when dirty.
     *
     * @param context plugin context used to query model objects and parameters
     * @return immutable snapshot of model entities and active-model availability
     */
    public ModelEntitySnapshot snapshot(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        if (!dirty) {
            return cached;
        }
        synchronized (lock) {
            if (!dirty) {
                return cached;
            }
            final long targetGeneration = generation.get();
            final ModelEntitySnapshot rebuilt = readSnapshot(context);
            if (generation.get() == targetGeneration) {
                cached = rebuilt;
                dirty = false;
                return rebuilt;
            }
            return cached;
        }
    }

    /**
     * Submits a single-flight one-shot background rebuild via {@link PluginTaskScheduler} when this
     * index is dirty and the scheduler is available. Results whose generation was invalidated by
     * {@link #invalidate()} or {@link #clear()} while in flight are discarded.
     *
     * @param context plugin context providing host services and task scheduler
     * @param onRefreshed optional callback invoked after a fresh snapshot is committed
     * @return {@code true} if a rebuild task was submitted or is already in flight, {@code false}
     *     when clean, when the scheduler is unavailable, or when submission was rejected
     */
    public boolean refreshAsync(final PluginContext context, final Runnable onRefreshed) {
        Objects.requireNonNull(context, "context");
        if (!dirty) {
            return false;
        }
        final PluginTaskScheduler scheduler = context.tasks();
        if (scheduler == null || !scheduler.isAvailable()) {
            return false;
        }
        if (!refreshInFlight.compareAndSet(false, true)) {
            return true;
        }
        final long targetGeneration = generation.get();
        final TaskId taskId = new TaskId(REFRESH_TASK_ID_PREFIX + taskSequence.incrementAndGet());
        final PluginTaskRequest request = new PluginTaskRequest(
                taskId,
                PluginTaskKind.COMPUTE,
                PluginTaskPriority.NORMAL,
                cancellationToken -> runAsyncRefresh(context, targetGeneration, cancellationToken, onRefreshed));
        final TaskSubmission submission;
        try {
            submission = scheduler.submit(request);
        } catch (RuntimeException failure) {
            refreshInFlight.set(false);
            return false;
        }
        if (submission == null || !submission.accepted()) {
            refreshInFlight.set(false);
            return false;
        }
        return true;
    }

    private void runAsyncRefresh(
            final PluginContext context,
            final long targetGeneration,
            final CancellationToken cancellationToken,
            final Runnable onRefreshed) {
        boolean applied = false;
        try {
            if (cancellationToken.isCancellationRequested() || generation.get() != targetGeneration) {
                return;
            }
            final ModelEntitySnapshot rebuilt = readSnapshot(context);
            if (cancellationToken.isCancellationRequested()) {
                return;
            }
            synchronized (lock) {
                if (generation.get() == targetGeneration) {
                    cached = rebuilt;
                    dirty = false;
                    applied = true;
                }
            }
        } finally {
            refreshInFlight.set(false);
        }
        if (applied && onRefreshed != null) {
            onRefreshed.run();
        }
    }

    /**
     * Reads a detached point-in-time snapshot of the active model's entities via public SDK services.
     * Fails closed when no modeling document is open or host services are unavailable.
     *
     * @param context plugin context
     * @return immutable entity snapshot
     */
    public static ModelEntitySnapshot readSnapshot(final PluginContext context) {
        Objects.requireNonNull(context, "context");
        final Map<String, ModelEntity> entities = new LinkedHashMap<>();
        final Map<String, String> parentSummaryById = new HashMap<>();
        boolean activeModelObserved = false;

        ModelHierarchyQueryService hierarchyService = null;
        try {
            hierarchyService = context.services()
                    .find(ModelHierarchyQueryService.class)
                    .filter(ModelHierarchyQueryService::isAvailable)
                    .orElse(null);
        } catch (RuntimeException ignored) {
            // Fail closed if service lookup is unsupported in host/test context.
        }
        if (hierarchyService != null) {
            try {
                final Optional<ModelHierarchy> hierarchy = hierarchyService.currentHierarchy();
                if (hierarchy != null) {
                    if (hierarchy.isEmpty()) {
                        return ModelEntitySnapshot.NO_MODEL;
                    }
                    activeModelObserved = true;
                    collectFromHierarchy(hierarchy.get(), entities, parentSummaryById);
                }
            } catch (CubismServiceException | RuntimeException ignored) {
                // Fall back to ModelObjectService and CubismReadCapabilityService when hierarchy is unavailable.
            }
        }

        ModelObjectService objectService = null;
        try {
            objectService = context.services()
                    .find(ModelObjectService.class)
                    .filter(ModelObjectService::isAvailable)
                    .orElse(null);
        } catch (RuntimeException ignored) {
            // Fail closed if service lookup is unsupported in host/test context.
        }
        if (objectService != null) {
            activeModelObserved |= collectFromModelObjects(objectService, entities, parentSummaryById);
        }

        if (!activeModelObserved) {
            CubismReadCapabilityService readService = null;
            try {
                readService = context.services()
                        .find(CubismReadCapabilityService.class)
                        .filter(CubismReadCapabilityService::isAvailable)
                        .orElse(null);
            } catch (RuntimeException ignored) {
                // Fail closed if service lookup is unsupported in host/test context.
            }
            if (readService != null) {
                activeModelObserved |= collectFromReadCapability(readService, entities, parentSummaryById);
            }
        }

        if (!activeModelObserved && entities.isEmpty()) {
            return ModelEntitySnapshot.NO_MODEL;
        }
        final List<ModelEntity> sorted = new ArrayList<>(entities.values());
        sorted.sort(ENTITY_ORDER);
        return new ModelEntitySnapshot(sorted, ModelEntityStatus.AVAILABLE);
    }

    private static void collectFromHierarchy(
            final ModelHierarchy hierarchy,
            final Map<String, ModelEntity> entities,
            final Map<String, String> parentSummaryById) {
        final List<HierarchyNode> nodes = hierarchy.nodes();
        if (nodes == null || nodes.isEmpty()) {
            return;
        }
        final Map<String, String> namesById = new HashMap<>(nodes.size());
        for (final HierarchyNode node : nodes) {
            if (node == null) continue;
            final String id = node.id().value();
            final String display = node.name().isBlank() ? id : node.name().strip();
            namesById.put(id, display);
        }
        for (final HierarchyNode node : nodes) {
            if (node == null) continue;
            final String id = node.id().value();
            final String parentSummary = node.parentId()
                    .map(parentId -> namesById.getOrDefault(parentId.value(), parentId.value()))
                    .orElse("");
            if (!parentSummary.isEmpty()) {
                parentSummaryById.put(id, parentSummary);
            }
            final EntityKind kind =
                    switch (node.kind()) {
                        case ART_MESH -> EntityKind.ART_MESH;
                        case DEFORMER -> EntityKind.WARP_DEFORMER;
                        case PART -> EntityKind.PART;
                        case PARAMETER -> EntityKind.PARAMETER;
                        case MODEL, GROUP, UNKNOWN -> null;
                    };
            if (kind == null || id.isBlank()) continue;
            final String key = (kind == EntityKind.PARAMETER ? PARAM_KEY_PREFIX : OBJECT_KEY_PREFIX) + id;
            entities.putIfAbsent(key, new ModelEntity(id, node.name(), kind, parentSummary));
        }
    }

    private static boolean collectFromReadCapability(
            final CubismReadCapabilityService readService,
            final Map<String, ModelEntity> entities,
            final Map<String, String> parentSummaryById) {
        boolean observed = false;
        try {
            final List<DeformerSnapshot> deformers = readService.deformers();
            if (deformers != null) {
                observed |= !deformers.isEmpty();
                final Map<String, String> deformerNames = new HashMap<>(deformers.size());
                for (final DeformerSnapshot deformer : deformers) {
                    if (deformer == null || deformer.id().isBlank()) continue;
                    deformerNames.put(
                            deformer.id(),
                            deformer.name().isBlank()
                                    ? deformer.id()
                                    : deformer.name().strip());
                }
                for (final DeformerSnapshot deformer : deformers) {
                    if (deformer == null || deformer.id().isBlank() || deformer.type() == DeformerType.ROOT) {
                        continue;
                    }
                    final EntityKind kind = deformer.type() == DeformerType.ROTATION
                            ? EntityKind.ROTATION_DEFORMER
                            : EntityKind.WARP_DEFORMER;
                    final String parentSummary = parentSummaryById.getOrDefault(
                            deformer.id(),
                            deformer.parentId()
                                    .map(pid -> deformerNames.getOrDefault(pid, pid))
                                    .orElse(""));
                    final String key = OBJECT_KEY_PREFIX + deformer.id();
                    entities.put(key, new ModelEntity(deformer.id(), deformer.name(), kind, parentSummary));
                }
            }
        } catch (RuntimeException ignored) {
            // Fail closed on unavailable deformer reads.
        }
        try {
            final List<ArtMeshSnapshot> meshes = readService.meshes();
            if (meshes != null) {
                observed |= !meshes.isEmpty();
                for (final ArtMeshSnapshot mesh : meshes) {
                    if (mesh == null || mesh.id().isBlank()) continue;
                    final String key = OBJECT_KEY_PREFIX + mesh.id();
                    final String parentSummary = parentSummaryById.getOrDefault(mesh.id(), "");
                    entities.putIfAbsent(
                            key, new ModelEntity(mesh.id(), mesh.name(), EntityKind.ART_MESH, parentSummary));
                }
            }
        } catch (RuntimeException ignored) {
            // Fail closed on unavailable mesh reads.
        }
        try {
            final List<ParameterSnapshot> parameters = readService.parameters();
            if (parameters != null) {
                observed |= !parameters.isEmpty();
                for (final ParameterSnapshot parameter : parameters) {
                    if (parameter == null || parameter.id().isBlank()) continue;
                    final String key = PARAM_KEY_PREFIX + parameter.id();
                    final String parentSummary = parentSummaryById.getOrDefault(parameter.id(), "");
                    entities.putIfAbsent(
                            key,
                            new ModelEntity(parameter.id(), parameter.name(), EntityKind.PARAMETER, parentSummary));
                }
            }
        } catch (RuntimeException ignored) {
            // Fail closed on unavailable parameter reads.
        }
        return observed;
    }

    private static boolean collectFromModelObjects(
            final ModelObjectService objectService,
            final Map<String, ModelEntity> entities,
            final Map<String, String> parentSummaryById) {
        try {
            final List<ModelObjectDescriptor> descriptors = objectService.list();
            if (descriptors == null) {
                return false;
            }
            for (final ModelObjectDescriptor descriptor : descriptors) {
                if (descriptor == null || descriptor.reference() == null) continue;
                final String id = descriptor.reference().id();
                if (id == null || id.isBlank()) continue;
                final EntityKind kind = toEntityKind(descriptor.reference().kind());
                if (kind == null) continue;
                final String key = OBJECT_KEY_PREFIX + id;
                final String parentSummary = parentSummaryById.getOrDefault(id, "");
                if (kind == EntityKind.ROTATION_DEFORMER || kind == EntityKind.WARP_DEFORMER) {
                    entities.put(key, new ModelEntity(id, descriptor.name(), kind, parentSummary));
                } else {
                    entities.putIfAbsent(key, new ModelEntity(id, descriptor.name(), kind, parentSummary));
                }
            }
            return !descriptors.isEmpty();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static EntityKind toEntityKind(final ModelObjectKind kind) {
        if (kind == null) return null;
        return switch (kind) {
            case ART_MESH -> EntityKind.ART_MESH;
            case WARP_DEFORMER -> EntityKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> EntityKind.ROTATION_DEFORMER;
            case PART -> EntityKind.PART;
            case GLUE, ART_PATH, ALIAS -> null;
        };
    }
}
