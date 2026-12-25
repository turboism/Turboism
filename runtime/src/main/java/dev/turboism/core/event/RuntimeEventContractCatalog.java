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
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent;
import dev.turboism.sdk.cubism.preview.PreviewFocusEvent;
import dev.turboism.sdk.cubism.worktime.ProjectWorkTimeChangedEvent;
import dev.turboism.sdk.event.EventBus;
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

/** Runtime authority for event ownership and publication rules. */
final class RuntimeEventContractCatalog {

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
            PartNameEvent.class,
            AppearanceChangedEvent.class,
            BackupCompletedEvent.class,
            BackupLifecycleEvent.class,
            SelectionChangedEvent.class,
            SceneTableHeaderClickEvent.class,
            SceneTableSnapshotEvent.class,
            SceneTableItemOrderEvent.class,
            CubismLogBatchEvent.class,
            PerformanceSampleEvent.class,
            ActionInvocationEvent.class,
            PluginLifecycleEvent.class,
            PluginConfigChangedEvent.class,
            MirrorConflictEvent.class,
            MirrorRelationHealthEvent.class,
            PreviewFocusEvent.class,
            HostPanelSurfaceEvent.class,
            HostTableEvent.class);

    void requirePluginPublicationAllowed(final PluginEventOwnerKey publisher, final EventBus.TurboismEvent event) {
        Objects.requireNonNull(publisher, "publisher");
        final Class<?> eventType = Objects.requireNonNull(event, "event").getClass();
        if (RUNTIME_OWNED_FAMILIES.stream().anyMatch(family -> family.isAssignableFrom(eventType))) {
            throw new IllegalArgumentException(
                    "Plugin cannot publish Runtime-owned event contract: " + eventType.getName());
        }
    }
}
