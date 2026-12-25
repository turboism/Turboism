package dev.turboism.core.event;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.action.ActionInvocationEvent;
import dev.turboism.sdk.appearance.AppearanceBase;
import dev.turboism.sdk.appearance.AppearanceChangedEvent;
import dev.turboism.sdk.appearance.AppearanceStatus;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.backup.BackupCompletedEvent;
import dev.turboism.sdk.cubism.backup.BackupLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.EditorExitEvent;
import dev.turboism.sdk.cubism.event.HistoryLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.event.CancellableEvent;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the domain permission each newly added event family requires.
 *
 * <p>The permission catalog decides which subscribers may observe a runtime-owned event, so a
 * missing entry would silently widen a permission boundary. Each case names the exact permission
 * set the family root and its mutable members require.</p>
 */
class EventFamilyPermissionContractTest {

    @Test
    void actionInvocationPhasesRequireTheInvocationObservePermission() {
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.Family.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.Before.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.On.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.After.class));
    }

    @Test
    void appearancePhasesRequireTheAppearanceObservePermission() {
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.Family.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.Before.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.On.class));
        assertEquals(Set.of(PermissionIds.APPEARANCE), requiredPermissions(AppearanceChangedEvent.After.class));
    }

    @Test
    void pluginLifecyclePhasesRequireTheLifecycleObservePermission() {
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.Family.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.On.class));
        assertEquals(Set.of(PermissionIds.PLUGIN_LIFECYCLE), requiredPermissions(PluginLifecycleEvent.After.class));
    }

    @Test
    void backupLifecycleRequiresTheBackupObservePermission() {
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.Before.class));
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.After.class));
    }

    @Test
    void pluginConfigChangeRequiresReadForObservationsAndWriteForTheVetoScope() {
        assertEquals(Set.of(PermissionIds.CONFIG_READ), requiredPermissions(PluginConfigChangedEvent.On.class));
        assertEquals(Set.of(PermissionIds.CONFIG_READ), requiredPermissions(PluginConfigChangedEvent.After.class));
        assertEquals(Set.of(PermissionIds.CONFIG_WRITE), requiredPermissions(PluginConfigChangedEvent.Before.class));
        assertEquals(Set.of(), requiredPermissions(CancellableEvent.class));
    }

    @Test
    void beforeVetoEventsRequireTheirDedicatedDomainInterceptPermissions() {
        assertEquals(
                Set.of(PermissionIds.PROJECT_INTERCEPT),
                requiredPermissions(ProjectFileLifecycleEvent.BeforeVeto.class));
        assertEquals(Set.of(PermissionIds.EDITOR_INTERCEPT), requiredPermissions(EditorExitEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.ACTION_INTERCEPT), requiredPermissions(ActionInvocationEvent.BeforeVeto.class));
        assertEquals(
                Set.of(PermissionIds.BACKUP_INTERCEPT), requiredPermissions(BackupLifecycleEvent.BeforeVeto.class));

        // Family roots and observation phases remain unwidened.
        assertEquals(Set.of(PermissionIds.BACKUP), requiredPermissions(BackupLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.ACTION_INVOCATION), requiredPermissions(ActionInvocationEvent.class));
    }

    @Test
    void historyAndTextureAtlasLifecycleRequireTheModelObservePermission() {
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HistoryLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(HistoryLifecycleEvent.After.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TextureAtlasLifecycleEvent.class));
        assertEquals(Set.of(PermissionIds.MODEL_OBSERVE), requiredPermissions(TextureAtlasLifecycleEvent.On.class));
    }

    @Test
    void projectDocumentLifecycleRequiresTheProjectReadPermission() {
        assertEquals(Set.of(PermissionIds.PROJECT_READ), requiredPermissions(ProjectDocumentLifecycleEvent.class));
        assertEquals(
                Set.of(PermissionIds.PROJECT_READ), requiredPermissions(ProjectDocumentLifecycleEvent.After.class));
    }

    @Test
    void everyNewFamilyIsRuntimeOwnedSoPluginsCannotForgeIt() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("event.forgery");
            owner.activate();

            for (final dev.turboism.sdk.event.TurboismEvent event : List.of(
                    new BackupLifecycleEvent.Before("backupNow"),
                    new HistoryLifecycleEvent.On(HistoryLifecycleEvent.Kind.UNDO, 1, 0),
                    new TextureAtlasLifecycleEvent.On(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT),
                    new ProjectDocumentLifecycleEvent.On(
                            ProjectDocumentLifecycleEvent.Operation.OPEN, Optional.empty(), Optional.empty()),
                    new PluginConfigChangedEvent.On("plugin", "a/b.cfg", Optional.empty()),
                    new CubismOperationLifecycleEvent.On(cubismOperation()))) {
                assertFalse(
                        RuntimeEventContractCatalogAllows.publish(owner, event),
                        event.getClass().getName());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void actionAppearanceAndLifecycleOuterAndPhaseRecordsAreAllBlockedFromPluginPublication() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("event.forgery.phases");
            owner.activate();

            final ActionInvocationEvent invocation =
                    new ActionInvocationEvent("plugin.target", "action.id", Optional.empty(), false, false);
            final AppearanceStatus status = new AppearanceStatus(
                    AppearanceStatus.Availability.AVAILABLE,
                    AppearanceStatus.Source.NATIVE,
                    Optional.of("native.dark"),
                    AppearanceBase.DARK,
                    1L,
                    Optional.empty());
            final AppearanceChangedEvent appearance = new AppearanceChangedEvent(status, status, "plugin.target");
            final PluginLifecycleEvent lifecycle = new PluginLifecycleEvent(
                    "plugin.target", 1L, PluginLifecycleEvent.Phase.LOAD, PluginLifecycleEvent.Outcome.SUCCEEDED);

            final List<dev.turboism.sdk.event.TurboismEvent> forgedEvents = List.of(
                    invocation,
                    new ActionInvocationEvent.Before(invocation),
                    new ActionInvocationEvent.On(invocation),
                    new ActionInvocationEvent.After(invocation, true, 0L, Optional.empty()),
                    appearance,
                    new AppearanceChangedEvent.Before(status, status),
                    new AppearanceChangedEvent.On(status),
                    new AppearanceChangedEvent.After(appearance),
                    lifecycle,
                    new PluginLifecycleEvent.Before("plugin.target", 1L, PluginLifecycleEvent.Phase.LOAD),
                    new PluginLifecycleEvent.On("plugin.target", 1L, PluginLifecycleEvent.Phase.ENABLE),
                    new PluginLifecycleEvent.After(lifecycle));

            assertEquals(12, forgedEvents.size());
            for (final dev.turboism.sdk.event.TurboismEvent event : forgedEvents) {
                assertFalse(
                        RuntimeEventContractCatalogAllows.publish(owner, event),
                        "Expected RuntimeEventContractCatalog to block plugin publication of "
                                + event.getClass().getName());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void everyNestedTurboismEventInsideRuntimeOwnedFamiliesIsCoveredByGuard() {
        final List<Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent>> families =
                RuntimeEventContractCatalog.runtimeOwnedFamilies();
        for (final Class<? extends dev.turboism.sdk.event.EventBus.TurboismEvent> family : families) {
            for (final Class<?> nested : family.getDeclaredClasses()) {
                if (dev.turboism.sdk.event.EventBus.TurboismEvent.class.isAssignableFrom(nested)) {
                    assertTrue(
                            RuntimeEventContractCatalog.isRuntimeOwned(nested),
                            "Nested runtime-owned event type is not guarded by RuntimeEventContractCatalog: "
                                    + nested.getName());
                }
            }
        }
    }

    @Test
    void backupLifecycleAfterCarriesTheSettledCompletion() {
        final BackupCompletedEvent completion = new BackupCompletedEvent(1L, List.of(), List.of());
        final BackupLifecycleEvent.After after = new BackupLifecycleEvent.After(completion);
        assertEquals(completion, after.completion());
        assertTrue(new BackupLifecycleEvent.On(List.of()).discoveredArtifacts().isEmpty());
    }

    private static CubismOperationEvent cubismOperation() {
        return new CubismOperationEvent(
                1L, CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), Optional.empty());
    }

    private static Set<String> requiredPermissions(final Class<? extends dev.turboism.sdk.event.TurboismEvent> type) {
        return EventSubscriptionPermissionCatalog.requiredPermissions(type);
    }

    /** Permission ids this test names, mapped from the SDK vocabulary. */
    private static final class PermissionIds {
        private static final String APPEARANCE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_APPEARANCE_OBSERVE;
        private static final String ACTION_INVOCATION =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_ACTION_INVOCATION_OBSERVE;
        private static final String PLUGIN_LIFECYCLE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE;
        private static final String BACKUP = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE;
        private static final String CONFIG_READ = dev.turboism.sdk.permission.PermissionIds.TURBOISM_CONFIG_PLUGIN_READ;
        private static final String CONFIG_WRITE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE;
        private static final String MODEL_OBSERVE =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE;
        private static final String PROJECT_READ =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PROJECT_READ;
        private static final String PROJECT_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT;
        private static final String EDITOR_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT;
        private static final String BACKUP_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT;
        private static final String ACTION_INTERCEPT =
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT;
    }

    /** Probes the runtime contract catalog without an escaping exception. */
    private static final class RuntimeEventContractCatalogAllows {
        private static boolean publish(
                final RuntimeEventBroker.Owner owner, final dev.turboism.sdk.event.TurboismEvent event) {
            try {
                new RuntimeEventContractCatalog().requirePluginPublicationAllowed(owner.key(), event);
                return true;
            } catch (IllegalArgumentException refused) {
                return false;
            }
        }
    }
}
