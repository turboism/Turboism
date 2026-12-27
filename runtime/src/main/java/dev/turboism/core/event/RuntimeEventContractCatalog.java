package dev.turboism.core.event;

import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismActivityChangedEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.EditorClipboardLifecycleEvent;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.EditorStartupEvent;
import dev.turboism.sdk.cubism.event.ExternalAppLinkStateChangedEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelUpdateEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerFormEvent;
import dev.turboism.sdk.cubism.event.SelectionChangedEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeChangedEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventThreadAffinity;
import dev.turboism.sdk.performance.PerformanceSampleEvent;
import dev.turboism.sdk.runtime.CubismLogBatchEvent;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.ui.surface.HostPanelSurfaceEvent;
import dev.turboism.sdk.ui.table.HostTableEvent;
import dev.turboism.sdk.ui.table.SceneTableHeaderClickEvent;
import dev.turboism.sdk.ui.table.SceneTableItemOrderEvent;
import dev.turboism.sdk.ui.table.SceneTableSnapshotEvent;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Runtime authority for event ownership, lane classification, publication rules, and synchronous
 * dispatch contracts.
 */
public final class RuntimeEventContractCatalog {

    /** Mailbox delivery lane for asynchronous event observations. */
    enum DeliveryLane {
        /** Reserved-capacity lane for low-frequency critical lifecycle events; dequeued first. */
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
            ExportLifecycleEvent.class);

    // PerformanceSampleEvent is intentionally excluded: RuntimePerformanceEventPublisher already
    // throttles and coalesces samples at the source and carries per-window coalescedSamples counts.
    private static final List<Class<? extends EventBus.TurboismEvent>> COALESCED_SNAPSHOT_FAMILIES =
            List.of(SelectionChangedEvent.class, SceneTableSnapshotEvent.class);

    private static final ClassValue<DeliveryLane> DELIVERY_LANE_CACHE = new ClassValue<>() {
        @Override
        protected DeliveryLane computeValue(final Class<?> eventType) {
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
        }
    };

    private static final ClassValue<Boolean> SYNCHRONOUS_CONTRACT_CACHE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(final Class<?> eventType) {
            return isSynchronousEventType(eventType);
        }
    };

    private static final List<Class<? extends EventBus.TurboismEvent>> RUNTIME_OWNED_FAMILIES = List.of(
            ParameterValueEvent.class,
            PartOpacityEvent.class,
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
            ProjectFileLifecycleEvent.class,
            ProjectDocumentLifecycleEvent.class,
            HistoryLifecycleEvent.class,
            EditorClipboardLifecycleEvent.class,
            TextureAtlasLifecycleEvent.class,
            CubismActivityChangedEvent.class,
            ProjectWorkTimeChangedEvent.class,
            EditorStartupEvent.class,
            EditorExitEvent.class,
            ExternalAppLinkStateChangedEvent.class,
            PartNameEvent.class,
            AppearanceChangedEvent.class,
            AppearanceChangedEvent.Family.class,
            BackupCompletedEvent.class,
            BackupLifecycleEvent.class,
            ExportLifecycleEvent.class,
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
            MirrorRelationHealthEvent.class,
            PreviewFocusEvent.class,
            HostPanelSurfaceEvent.class,
            HostTableEvent.class);

    /**
     * Authoritative set of the 13 mutable object-state {@code Before} transform event types
     * defined in {@code sdk/event-coverage.md}. Only these types and {@link CancellableEvent}
     * subtypes require synchronous callback dispatch.
     */
    private static final Set<Class<? extends EventBus.TurboismEvent>> SYNCHRONOUS_TRANSFORM_BEFORE_TYPES = Set.of(
            ParameterValueEvent.Before.class,
            PartOpacityEvent.Before.class,
            PartNameEvent.Before.class,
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

    RuntimeEventContractCatalog() {}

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
     * Reports whether an event type requires synchronous dispatch because it is either a
     * {@link CancellableEvent} or one of the 13 mutable object-state {@code Before} transform
     * event types.
     *
     * @param type candidate event class or interface, may be {@code null}
     * @return {@code true} when callbacks receiving {@code type} must execute synchronously
     */
    public static boolean isSynchronousEventType(final Class<?> type) {
        if (type == null) {
            return false;
        }
        if (CancellableEvent.class.isAssignableFrom(type)) {
            return true;
        }
        if (!EventBus.TurboismEvent.class.isAssignableFrom(type)) {
            return false;
        }
        for (Class<? extends EventBus.TurboismEvent> syncType : SYNCHRONOUS_TRANSFORM_BEFORE_TYPES) {
            if (syncType.isAssignableFrom(type)) {
                return true;
            }
        }
        return false;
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

    private static final java.util.concurrent.ConcurrentMap<String, Boolean> CRITICAL_EVENT_NAME_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** Reports whether {@code eventType} belongs to the critical lifecycle lane. */
    static boolean isCritical(final Class<?> eventType) {
        return deliveryLane(eventType) == DeliveryLane.CRITICAL;
    }

    /**
     * Reports whether the concrete binary event class name {@code eventTypeName} belongs to the
     * critical lifecycle lane. Unknown or plugin-defined classes are never critical.
     */
    static boolean isCriticalEventTypeName(final String eventTypeName) {
        if (eventTypeName == null || eventTypeName.isBlank()) {
            return false;
        }
        return CRITICAL_EVENT_NAME_CACHE.computeIfAbsent(eventTypeName, name -> {
            try {
                final Class<?> loaded = Class.forName(name, false, EventBus.class.getClassLoader());
                return isCritical(loaded);
            } catch (ClassNotFoundException ignored) {
                return Boolean.FALSE;
            }
        });
    }

    /** Reports whether {@code eventType} is a synchronous transform or cancellable contract. */
    static boolean isSynchronousContract(final Class<?> eventType) {
        return SYNCHRONOUS_CONTRACT_CACHE.get(Objects.requireNonNull(eventType, "eventType"));
    }

    /**
     * Rejects {@link EventThreadAffinity#UI} on synchronous transform or cancellable contracts,
     * which must always execute synchronously on the invoking host thread.
     */
    static void requireThreadAffinityAllowed(final Class<?> eventType, final EventThreadAffinity threadAffinity) {
        final Class<?> type = Objects.requireNonNull(eventType, "eventType");
        final EventThreadAffinity affinity = Objects.requireNonNull(threadAffinity, "threadAffinity");
        if (affinity == EventThreadAffinity.UI && isSynchronousContract(type)) {
            throw new IllegalArgumentException(
                    "EventThreadAffinity.UI is not allowed for synchronous event contract: " + type.getName());
        }
    }
}
