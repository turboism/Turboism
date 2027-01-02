package dev.turboism.core.event;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationParameterGroupLifecycleEvent;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismActivityChangedEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.EditSessionLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkLifecycleEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.MirrorRelationLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.OwViewerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterControllerLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import dev.turboism.sdk.cubism.event.TemporaryDeformLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.modeling.ArtMeshMirrorLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ImportLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingGuideLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelingSoloStateChangedEvent;
import dev.turboism.sdk.cubism.modeling.ModelingTempSnapshotLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.sdk.cubism.modeling.PhysicsSimulatorLifecycleEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeChangedEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.event.TurboismEvent;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.surface.HostInputActivityEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent;
import dev.turboism.sdk.ui.table.SceneTableItemOrderEvent;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import dev.turboism.sdk.ui.workspace.event.WorkspaceLifecycleEvent;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Runtime authority for event ownership, lane classification, publication rules, and synchronous
 * dispatch contracts.
 */
public final class RuntimeEventContractCatalog {

    /** Mailbox delivery lane for asynchronous event observations. */
    enum DeliveryLane {
        /** Reserved-capacity lane for critical lifecycle events; dequeued first. */
        CRITICAL,
        /** Latest-snapshot lane overwriting pending entries by {@code (subscription, concreteType)}. */
        COALESCED,
        /** Bounded FIFO lane for ordinary asynchronous events. */
        NORMAL
    }

    private static final List<Class<? extends EventBus.TurboismEvent>> CRITICAL_LIFECYCLE_FAMILIES = List.of(
            ProjectFileLifecycleEvent.class,
            ProjectDocumentLifecycleEvent.class,
            EditorStartupEvent.class,
            EditorExitEvent.class,
            PluginLifecycleEvent.class,
            PluginLifecycleEvent.Family.class,
            BackupLifecycleEvent.class,
            BackupCompletedEvent.class,
            ExportLifecycleEvent.class,
            ImportLifecycleEvent.class,
            EditSessionLifecycleEvent.class,
            TemporaryDeformLifecycleEvent.class,
            ModelObjectLifecycleEvent.class,
            EntityRenderingPropertyLifecycleEvent.class,
            ModelSettingsLifecycleEvent.class,
            AuthoringTransactionLifecycleEvent.class,
            ExternalAppLinkLifecycleEvent.class,
            PhysicsSettingsLifecycleEvent.class,
            PhysicsSimulatorLifecycleEvent.class,
            PhysicsBakeLifecycleEvent.class,
            ModelTemplateLifecycleEvent.class,
            MeshEditLifecycleEvent.class,
            MirrorRelationLifecycleEvent.class,
            DeformBrushLifecycleEvent.class,
            ModelingGuideLifecycleEvent.class,
            ArtMeshMirrorLifecycleEvent.class,
            ModelingTempSnapshotLifecycleEvent.class,
            ModelingSoloLifecycleEvent.class,
            ModelingCommandLifecycleEvent.class,
            PsdTextureReplaceLifecycleEvent.class,
            ModelImageLifecycleEvent.class,
            HistoryLifecycleEvent.class,
            EditorClipboardLifecycleEvent.class,
            TextureAtlasLifecycleEvent.class,
            AnimationResourceLifecycleEvent.class,
            AnimationParameterBookmarkLifecycleEvent.class,
            AnimationParameterGroupLifecycleEvent.class,
            ShapeCopyPasteLifecycleEvent.class,
            ParameterControllerLifecycleEvent.class,
            ParameterStructureLifecycleEvent.class,
            OwViewerLifecycleEvent.class,
            DocumentArchiveLifecycleEvent.class,
            WorkspaceLifecycleEvent.class,
            WorkspaceLifecycleEvent.Family.class);

    // PerformanceSampleEvent is intentionally excluded: RuntimePerformanceEventPublisher already
    // throttles and coalesces samples at the source and carries per-window coalescedSamples counts.
    private static final List<Class<? extends EventBus.TurboismEvent>> COALESCED_SNAPSHOT_FAMILIES =
            List.of(SelectionChangedEvent.class, SceneTableSnapshotEvent.class);

    private static final ReflectCaches.PerClassCache<DeliveryLane> DELIVERY_LANE_CACHE =
            ReflectCaches.perClass(eventType -> {
                for (Class<? extends EventBus.TurboismEvent> family : CRITICAL_LIFECYCLE_FAMILIES) {
                    if (family.isAssignableFrom(eventType)) {
                        return DeliveryLane.CRITICAL;
                    }
                }
                for (Class<? extends EventBus.TurboismEvent> family : COALESCED_SNAPSHOT_FAMILIES) {
                    if (family.isAssignableFrom(eventType)) {
                        return DeliveryLane.COALESCED;
                    }
                }
                return DeliveryLane.NORMAL;
            });

    private static final ReflectCaches.PerClassCache<Boolean> SYNCHRONOUS_CONTRACT_CACHE =
            ReflectCaches.perClass(TurboismEvent::isSynchronous);

    private static final ReflectCaches.PerClassCache<Boolean> INCLUDES_SYNCHRONOUS_SUBTYPES_CACHE =
            ReflectCaches.perClass(TurboismEvent::includesSynchronousSubtypes);

    private static final ReflectCaches.PerClassCache<Boolean> PYTHON_SYNCHRONOUS_CONTRACT_CACHE =
            ReflectCaches.perClass(eventType -> TurboismEvent.declaredDeliveryMode(eventType)
                    .map(TurboismEvent.DeliveryMode::isPythonSynchronous)
                    .orElse(false));

    private static final List<Class<? extends EventBus.TurboismEvent>> RUNTIME_OWNED_FAMILIES = List.of(
            ParameterValueEvent.class,
            PartOpacityEvent.class,
            PartVisibilityEvent.class,
            PartLockEvent.class,
            DrawableOpacityEvent.class,
            DrawableVisibilityEvent.class,
            DrawableLockEvent.class,
            DrawableGeometryEvent.class,
            DeformerOpacityEvent.class,
            DeformerVisibilityEvent.class,
            DeformerLockEvent.class,
            WarpDeformerGridEvent.class,
            RotationDeformerBaseAngleEvent.class,
            RotationDeformerFormEvent.class,
            CubismOperationLifecycleEvent.class,
            ModelUpdateEvent.class,
            ModelingSoloStateChangedEvent.class,
            ProjectFileLifecycleEvent.class,
            ProjectDocumentLifecycleEvent.class,
            HistoryLifecycleEvent.class,
            EditorClipboardLifecycleEvent.class,
            TextureAtlasLifecycleEvent.class,
            EditSessionLifecycleEvent.class,
            TemporaryDeformLifecycleEvent.class,
            ModelObjectLifecycleEvent.class,
            EntityRenderingPropertyLifecycleEvent.class,
            ModelSettingsLifecycleEvent.class,
            AuthoringTransactionLifecycleEvent.class,
            PhysicsSettingsLifecycleEvent.class,
            PhysicsSimulatorLifecycleEvent.class,
            PhysicsBakeLifecycleEvent.class,
            ModelTemplateLifecycleEvent.class,
            MeshEditLifecycleEvent.class,
            MirrorRelationLifecycleEvent.class,
            PsdTextureReplaceLifecycleEvent.class,
            ModelImageLifecycleEvent.class,
            AnimationResourceLifecycleEvent.class,
            AnimationParameterBookmarkLifecycleEvent.class,
            AnimationParameterGroupLifecycleEvent.class,
            ShapeCopyPasteLifecycleEvent.class,
            ParameterControllerLifecycleEvent.class,
            ParameterStructureLifecycleEvent.class,
            OwViewerLifecycleEvent.class,
            CubismActivityChangedEvent.class,
            HostInputActivityEvent.class,
            ProjectWorkTimeChangedEvent.class,
            EditorStartupEvent.class,
            EditorExitEvent.class,
            ExternalAppLinkLifecycleEvent.class,
            ExternalAppLinkStateChangedEvent.class,
            PartNameEvent.class,
            AppearanceChangedEvent.class,
            AppearanceChangedEvent.Family.class,
            BackupCompletedEvent.class,
            BackupLifecycleEvent.class,
            ExportLifecycleEvent.class,
            ImportLifecycleEvent.class,
            SelectionChangedEvent.class,
            SceneTableHeaderClickEvent.class,
            SceneTableSnapshotEvent.class,
            SceneTableItemOrderEvent.class,
            CubismLogBatchEvent.class,
            PerformanceSampleEvent.class,
            ActionInvocationEvent.class,
            ActionInvocationEvent.Family.class,
            PluginLifecycleEvent.class,
            PluginLifecycleEvent.Family.class,
            PluginConfigChangedEvent.class,
            MirrorConflictEvent.class,
            MirrorParametersAutoMappedEvent.class,
            MirrorRelationHealthEvent.class,
            PreviewFocusEvent.class,
            HostPanelSurfaceEvent.class,
            HostTableEvent.class,
            DocumentArchiveLifecycleEvent.class,
            DocumentArchiveSettingsChangedEvent.class,
            DeformBrushLifecycleEvent.class,
            ModelingGuideLifecycleEvent.class,
            ArtMeshMirrorLifecycleEvent.class,
            ModelingTempSnapshotLifecycleEvent.class,
            ModelingSoloLifecycleEvent.class,
            ModelingCommandLifecycleEvent.class,
            WorkspaceLifecycleEvent.class,
            WorkspaceLifecycleEvent.Family.class);

    /**
     * Authoritative set of the 15 mutable object-state {@code Before} transform event types
     * defined in {@code sdk/event-coverage.md}. Only these types and {@link CancellableEvent}
     * subtypes require synchronous callback dispatch.
     */
    private static final Set<Class<? extends EventBus.TurboismEvent>> SYNCHRONOUS_TRANSFORM_BEFORE_TYPES = Set.of(
            ParameterValueEvent.Before.class,
            PartOpacityEvent.Before.class,
            PartNameEvent.Before.class,
            PartVisibilityEvent.Before.class,
            PartLockEvent.Before.class,
            DrawableOpacityEvent.Before.class,
            DrawableVisibilityEvent.Before.class,
            DrawableLockEvent.Before.class,
            DrawableGeometryEvent.Before.class,
            DeformerOpacityEvent.Before.class,
            DeformerVisibilityEvent.Before.class,
            DeformerLockEvent.Before.class,
            WarpDeformerGridEvent.Before.class,
            RotationDeformerBaseAngleEvent.Before.class,
            RotationDeformerFormEvent.Before.class);

    private static final Set<Class<? extends EventBus.TurboismEvent>> BEFORE_VETO_EVENT_TYPES =
            collectRuntimeOwnedConcreteSubtypes(
                    type -> CancellableEvent.class.isAssignableFrom(type) && "BeforeVeto".equals(type.getSimpleName()));

    private static final Set<Class<? extends EventBus.TurboismEvent>> READ_ONLY_BEFORE_OBSERVATION_TYPES =
            collectRuntimeOwnedConcreteSubtypes(type -> "Before".equals(type.getSimpleName())
                    && TurboismEvent.declaredDeliveryMode(type)
                            .filter(mode -> mode == TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
                            .isPresent());

    private static final int MAX_DYNAMIC_EVENT_TYPE_CACHE_SIZE = 512;
    private static final Class<?> UNRESOLVED_EVENT_TYPE = Void.class;

    private static final Map<String, Class<?>> KNOWN_EVENT_TYPES_BY_NAME = buildKnownEventTypesByName();

    private static final ConcurrentMap<String, Class<?>> RESOLVED_EVENT_TYPE_CACHE = new ConcurrentHashMap<>();

    RuntimeEventContractCatalog() {}

    private static Map<String, Class<?>> buildKnownEventTypesByName() {
        final Map<String, Class<?>> types = new HashMap<>();
        for (Class<? extends EventBus.TurboismEvent> family : CRITICAL_LIFECYCLE_FAMILIES) {
            collectEventHierarchyTypes(family, types);
        }
        for (Class<? extends EventBus.TurboismEvent> family : RUNTIME_OWNED_FAMILIES) {
            collectEventHierarchyTypes(family, types);
        }
        return Map.copyOf(types);
    }

    private static void collectEventHierarchyTypes(final Class<?> type, final Map<String, Class<?>> out) {
        if (type == null || out.putIfAbsent(type.getName(), type) != null) {
            return;
        }
        final Class<?>[] permitted = type.getPermittedSubclasses();
        if (permitted != null) {
            for (Class<?> sub : permitted) {
                collectEventHierarchyTypes(sub, out);
            }
        }
        for (Class<?> nested : type.getDeclaredClasses()) {
            if (EventBus.TurboismEvent.class.isAssignableFrom(nested)) {
                collectEventHierarchyTypes(nested, out);
            }
        }
    }

    /**
     * Returns the authoritative unmodifiable set of all Runtime-owned {@code BeforeVeto} event
     * types discovered from {@link #RUNTIME_OWNED_FAMILIES}.
     *
     * @return immutable set of all {@code BeforeVeto} event classes
     */
    public static Set<Class<? extends EventBus.TurboismEvent>> beforeVetoEventTypes() {
        return BEFORE_VETO_EVENT_TYPES;
    }

    /**
     * Returns the authoritative unmodifiable set of all Runtime-owned read-only {@code Before}
     * observation event types declaring {@link TurboismEvent.DeliveryMode#SYNCHRONOUS_OBSERVATION}.
     *
     * @return immutable set of all read-only {@code Before} observation event classes
     */
    public static Set<Class<? extends EventBus.TurboismEvent>> readOnlyBeforeObservationTypes() {
        return READ_ONLY_BEFORE_OBSERVATION_TYPES;
    }

    private static Set<Class<? extends EventBus.TurboismEvent>> collectRuntimeOwnedConcreteSubtypes(
            final java.util.function.Predicate<Class<? extends EventBus.TurboismEvent>> filter) {
        final java.util.LinkedHashSet<Class<? extends EventBus.TurboismEvent>> found = new java.util.LinkedHashSet<>();
        final java.util.Set<Class<?>> visited = new java.util.HashSet<>();
        for (Class<? extends EventBus.TurboismEvent> family : RUNTIME_OWNED_FAMILIES) {
            collectConcreteSubtypes(family, visited, found, filter);
        }
        return Set.copyOf(found);
    }

    private static void collectConcreteSubtypes(
            final Class<?> candidate,
            final java.util.Set<Class<?>> visited,
            final java.util.Set<Class<? extends EventBus.TurboismEvent>> found,
            final java.util.function.Predicate<Class<? extends EventBus.TurboismEvent>> filter) {
        if (candidate == null || !visited.add(candidate)) {
            return;
        }
        if (EventBus.TurboismEvent.class.isAssignableFrom(candidate)
                && !candidate.isInterface()
                && !java.lang.reflect.Modifier.isAbstract(candidate.getModifiers())) {
            final Class<? extends EventBus.TurboismEvent> eventClass =
                    candidate.asSubclass(EventBus.TurboismEvent.class);
            if (filter.test(eventClass)) {
                found.add(eventClass);
            }
        }
        final Class<?>[] permitted = candidate.getPermittedSubclasses();
        if (permitted != null) {
            for (Class<?> sub : permitted) {
                collectConcreteSubtypes(sub, visited, found, filter);
            }
        }
    }

    /**
     * Returns the authoritative unmodifiable set of the 13 mutable object-state {@code Before}
     * transform event types that require synchronous dispatch.
     *
     * @return immutable set of synchronous transform {@code Before} event classes
     */
    public static Set<Class<? extends EventBus.TurboismEvent>> synchronousTransformBeforeTypes() {
        return SYNCHRONOUS_TRANSFORM_BEFORE_TYPES;
    }

    /**
     * Reports whether an event type declares a synchronous delivery contract via
     * {@link TurboismEvent.Delivery} (or implements {@link CancellableEvent}).
     *
     * @param type candidate event class or interface, may be {@code null}
     * @return {@code true} when callbacks receiving {@code type} execute synchronously on the triggering thread
     */
    public static boolean isSynchronousEventType(final Class<?> type) {
        if (type == null) {
            return false;
        }
        return SYNCHRONOUS_CONTRACT_CACHE.get(type);
    }

    /**
     * Reports whether subscribing to {@code type} can receive any synchronous event, either because
     * {@code type} itself is synchronous or because it is a supertype/sealed family root containing
     * synchronous concrete subtypes.
     *
     * @param type candidate event class or interface, may be {@code null}
     * @return {@code true} if {@code type} is synchronous or can match synchronous subtypes
     */
    public static boolean includesSynchronousSubtypes(final Class<?> type) {
        if (type == null) {
            return false;
        }
        return INCLUDES_SYNCHRONOUS_SUBTYPES_CACHE.get(type);
    }

    /**
     * Reports whether Python plugin subscribers must execute synchronously for {@code type}
     * ({@link TurboismEvent.DeliveryMode#SYNCHRONOUS_INTERCEPT} or
     * {@link TurboismEvent.DeliveryMode#SYNCHRONOUS_LIFECYCLE_BARRIER}).
     *
     * @param type candidate event class or interface, may be {@code null}
     * @return {@code true} when Python subscribers must wait synchronously for {@code type}
     */
    public static boolean isPythonSynchronousEventType(final Class<?> type) {
        if (type == null) {
            return false;
        }
        return PYTHON_SYNCHRONOUS_CONTRACT_CACHE.get(type);
    }

    static List<Class<? extends EventBus.TurboismEvent>> runtimeOwnedFamilies() {
        return RUNTIME_OWNED_FAMILIES;
    }

    static boolean isRuntimeOwned(final Class<?> eventType) {
        Objects.requireNonNull(eventType, "eventType");
        return RUNTIME_OWNED_FAMILIES.stream().anyMatch(family -> family.isAssignableFrom(eventType));
    }

    void requirePluginPublicationAllowed(final PluginEventOwnerKey publisher, final EventBus.TurboismEvent event) {
        Objects.requireNonNull(publisher, "publisher");
        final Class<?> eventType = Objects.requireNonNull(event, "event").getClass();
        if (isRuntimeOwned(eventType)) {
            throw new IllegalArgumentException(
                    "Plugin cannot publish Runtime-owned event contract: " + eventType.getName());
        }
    }

    /** Returns the asynchronous mailbox lane assigned to {@code eventType}. */
    static DeliveryLane deliveryLane(final Class<?> eventType) {
        return DELIVERY_LANE_CACHE.get(Objects.requireNonNull(eventType, "eventType"));
    }

    /** Reports whether {@code eventType} belongs to the critical lifecycle lane. */
    static boolean isCritical(final Class<?> eventType) {
        return deliveryLane(eventType) == DeliveryLane.CRITICAL;
    }

    /**
     * Resolves {@code eventTypeName} to a concrete {@link EventBus.TurboismEvent} class that is
     * assignable to {@code routeType}, falling back to {@code routeType} whenever the reported name
     * is blank, unresolvable, not a {@code TurboismEvent}, or incompatible with {@code routeType}.
     */
    static Class<?> resolveCompatibleEventType(final String eventTypeName, final Class<?> routeType) {
        final Class<?> fallback = Objects.requireNonNull(routeType, "routeType");
        if (eventTypeName == null
                || eventTypeName.isBlank()
                || fallback.getName().equals(eventTypeName)) {
            return fallback;
        }
        Class<?> resolved = KNOWN_EVENT_TYPES_BY_NAME.get(eventTypeName);
        if (resolved == null) {
            resolved = RESOLVED_EVENT_TYPE_CACHE.get(eventTypeName);
            if (resolved == null) {
                resolved = loadTurboismEventType(eventTypeName);
                if (RESOLVED_EVENT_TYPE_CACHE.size() < MAX_DYNAMIC_EVENT_TYPE_CACHE_SIZE) {
                    RESOLVED_EVENT_TYPE_CACHE.putIfAbsent(eventTypeName, resolved);
                }
            }
        }
        if (resolved != UNRESOLVED_EVENT_TYPE && fallback.isAssignableFrom(resolved)) {
            return resolved;
        }
        return fallback;
    }

    private static Class<?> loadTurboismEventType(final String eventTypeName) {
        try {
            final Class<?> candidate =
                    HostClassCache.load(RuntimeEventContractCatalog.class.getClassLoader(), eventTypeName, false);
            if (EventBus.TurboismEvent.class.isAssignableFrom(candidate)) {
                return candidate;
            }
        } catch (ClassNotFoundException | LinkageError ignored) {
            // Unresolved plugin-private or external event class name; fall back to route type.
        }
        return UNRESOLVED_EVENT_TYPE;
    }

    /**
     * Reports whether the concrete event identified by binary class name {@code eventTypeName}
     * belongs to the critical lifecycle lane for a route subscribed to {@code routeType}.
     *
     * <p>A critical {@code routeType} is never downgraded regardless of {@code eventTypeName}, and
     * a non-critical {@code routeType} is only treated as critical when {@code eventTypeName}
     * resolves to a {@link EventBus.TurboismEvent} subtype assignable to {@code routeType}.</p>
     */
    static boolean isCritical(final String eventTypeName, final Class<?> routeType) {
        if (routeType == null) {
            return false;
        }
        if (isCritical(routeType)) {
            return true;
        }
        return isCritical(resolveCompatibleEventType(eventTypeName, routeType));
    }

    /** Reports whether {@code eventType} is a synchronous delivery contract. */
    static boolean isSynchronousContract(final Class<?> eventType) {
        return SYNCHRONOUS_CONTRACT_CACHE.get(Objects.requireNonNull(eventType, "eventType"));
    }

    /**
     * Rejects {@link EventThreadAffinity#UI} on synchronous event contracts and supertype/sealed
     * family roots containing synchronous subtypes.
     *
     * @param eventType subscribed event class or interface
     * @param threadAffinity requested delivery thread affinity
     */
    public static void requireThreadAffinityAllowed(
            final Class<?> eventType, final EventThreadAffinity threadAffinity) {
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        final EventThreadAffinity affinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        if (affinity == EventThreadAffinity.UI && includesSynchronousSubtypes(type)) {
            throw new IllegalArgumentException(
                    "EventThreadAffinity.UI is not permitted for synchronous event type or family root: "
                            + type.getName()
                            + "; use EventThreadAffinity.ASYNC");
        }
    }

    /** Rejects publishing a synchronous event contract through the asynchronous runtime publish path. */
    static void requireAsyncDispatchAllowed(final Class<?> eventType) {
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        if (isSynchronousContract(type)) {
            throw new IllegalArgumentException("Synchronous event contract "
                    + type.getName()
                    + " cannot be published via asynchronous publishRuntime; use a synchronous publishRuntime* method");
        }
    }

    /**
     * Rejects publishing an explicitly asynchronous or intercept-only event contract through
     * {@link RuntimeEventBroker#publishRuntimeSync}.
     */
    static void requireSyncObservationDispatchAllowed(final Class<?> eventType) {
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        final Optional<TurboismEvent.DeliveryMode> declared = TurboismEvent.declaredDeliveryMode(type);
        if (declared.isEmpty()) {
            return;
        }
        final TurboismEvent.DeliveryMode mode = declared.get();
        if (mode == TurboismEvent.DeliveryMode.ASYNC) {
            throw new IllegalArgumentException("Asynchronous event contract "
                    + type.getName()
                    + " cannot be published via publishRuntimeSync; use publishRuntime");
        }
        if (mode == TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT) {
            throw new IllegalArgumentException(
                    "Intercept/cancellable event contract "
                            + type.getName()
                            + " cannot be published via publishRuntimeSync; use publishRuntimeCancelable or publishRuntimeCancellable*");
        }
    }

    /**
     * Rejects publishing a non-intercept event contract through
     * {@link RuntimeEventBroker#publishRuntimeCancellableTransform} or
     * {@link RuntimeEventBroker#publishRuntimeCancellableScoped}.
     */
    static void requireSyncInterceptDispatchAllowed(final Class<?> eventType) {
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        final Optional<TurboismEvent.DeliveryMode> declared = TurboismEvent.declaredDeliveryMode(type);
        if (declared.isPresent() && declared.get() != TurboismEvent.DeliveryMode.SYNCHRONOUS_INTERCEPT) {
            throw new IllegalArgumentException("Event contract "
                    + type.getName()
                    + " declares "
                    + declared.get()
                    + " and cannot be published via synchronous intercept/transform dispatch");
        }
    }
}
