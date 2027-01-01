package dev.turboism.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import dev.turboism.ui.surface.StatusToolbarAdapter;
import dev.turboism.ui.surface.UiSurfaceAdapter;
import java.util.EnumSet;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class RuntimeUiHostReadinessTest {

    @Test
    void onUiHostReadyFiresWhenPanelAndMenuFamiliesBecomeReadyAndStopsOnClose() throws Exception {
        final RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        try (EditorUiContributionAuthority authority = new EditorUiContributionAuthority(lifecycle)) {
            final DisposableScope scope = new DisposableScope();
            final RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                    PermissionChecker.allowAll(),
                    "plugin.readiness",
                    UiHostStateSource.DEFAULT,
                    scope,
                    StatusToolbarAdapter.safeMode(),
                    UiSurfaceAdapter.safeMode(),
                    null,
                    authority);
            final AtomicInteger notifications = new AtomicInteger();

            final Registration registration = service.onUiHostReady(notifications::incrementAndGet);
            assertEquals(0, notifications.get(), "must not notify while host is still unavailable");

            final long gen1 = lifecycle.connecting().generation();
            lifecycle.ready(gen1, EnumSet.of(EditorUiFamily.PANEL));
            assertEquals(0, notifications.get(), "must wait until both PANEL and MENU families are ready");

            lifecycle.ready(gen1, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(1, notifications.get(), "must notify once PANEL and MENU are both ready");

            // A late subscriber when already ready is notified immediately.
            final AtomicInteger lateNotifications = new AtomicInteger();
            final Registration lateRegistration = service.onUiHostReady(lateNotifications::incrementAndGet);
            assertEquals(1, lateNotifications.get(), "late subscriber must receive immediate readiness notification");

            registration.close();
            lifecycle.absent();
            final long gen2 = lifecycle.connecting().generation();
            lifecycle.ready(gen2, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(1, notifications.get(), "closed registration must not receive further notifications");
            assertEquals(2, lateNotifications.get(), "active subscriber must receive re-attached readiness");

            scope.close();
            lifecycle.absent();
            final long gen3 = lifecycle.connecting().generation();
            lifecycle.ready(gen3, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(2, lateNotifications.get(), "sealed DisposableScope must stop further readiness callbacks");
            lateRegistration.close();
        }
    }

    @Test
    void multipleSubscribersShareSingleObserverThatUnmountsOnReadyAndRemountsOnGenerationSwap() throws Exception {
        final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
        final RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        lifecycle.attachEventBroker(broker);
        try (EditorUiContributionAuthority authority = new EditorUiContributionAuthority(lifecycle)) {
            final DisposableScope scope1 = new DisposableScope();
            final DisposableScope scope2 = new DisposableScope();
            final DisposableScope scope3 = new DisposableScope();
            final dev.turboism.sdk.plugin.PluginLogger noopLogger =
                    (dev.turboism.sdk.plugin.PluginLogger) java.lang.reflect.Proxy.newProxyInstance(
                            dev.turboism.sdk.plugin.PluginLogger.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.plugin.PluginLogger.class},
                            (p, m, a) -> null);
            final RuntimeUiHostCapabilityService service1 = new RuntimeUiHostCapabilityService(
                    PermissionChecker.allowAll(),
                    "plugin.one",
                    UiHostStateSource.DEFAULT,
                    scope1,
                    StatusToolbarAdapter.safeMode(),
                    UiSurfaceAdapter.safeMode(),
                    null,
                    new dev.turboism.ui.settings.SettingsContributionStore(),
                    authority,
                    new dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator(),
                    RuntimeUiHostCapabilityService.CallbackDispatcher.direct(),
                    noopLogger,
                    authority.bindHostReadiness(broker.pluginOwner("plugin.one")));
            final RuntimeUiHostCapabilityService service2 = new RuntimeUiHostCapabilityService(
                    PermissionChecker.allowAll(),
                    "plugin.two",
                    UiHostStateSource.DEFAULT,
                    scope2,
                    StatusToolbarAdapter.safeMode(),
                    UiSurfaceAdapter.safeMode(),
                    null,
                    new dev.turboism.ui.settings.SettingsContributionStore(),
                    authority,
                    new dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator(),
                    RuntimeUiHostCapabilityService.CallbackDispatcher.direct(),
                    noopLogger,
                    authority.bindHostReadiness(broker.pluginOwner("plugin.two")));
            final RuntimeUiHostCapabilityService service3 = new RuntimeUiHostCapabilityService(
                    PermissionChecker.allowAll(),
                    "plugin.three",
                    UiHostStateSource.DEFAULT,
                    scope3,
                    StatusToolbarAdapter.safeMode(),
                    UiSurfaceAdapter.safeMode(),
                    null,
                    new dev.turboism.ui.settings.SettingsContributionStore(),
                    authority,
                    new dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator(),
                    RuntimeUiHostCapabilityService.CallbackDispatcher.direct(),
                    noopLogger,
                    authority.bindHostReadiness(broker.pluginOwner("plugin.three")));

            final AtomicInteger count1 = new AtomicInteger();
            final AtomicInteger count2 = new AtomicInteger();
            final AtomicInteger count3 = new AtomicInteger();

            final Registration reg1 = service1.onUiHostReady(count1::incrementAndGet);
            final Registration reg2 = service2.onUiHostReady(count2::incrementAndGet);
            final Registration reg3 = service3.onUiHostReady(count3::incrementAndGet);

            final long gen1 = lifecycle.connecting().generation();
            lifecycle.ready(gen1, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(1, count1.get());
            assertEquals(1, count2.get());
            assertEquals(1, count3.get());

            // Generation swap via REPLACING must re-arm notification on next ready.
            lifecycle.replacing();
            final long gen2 = lifecycle.connecting().generation();
            lifecycle.ready(gen2, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(2, count1.get());
            assertEquals(2, count2.get());
            assertEquals(2, count3.get());

            // Closing all scopes stops notifications.
            scope1.close();
            scope2.close();
            scope3.close();
            reg1.close();
            reg2.close();
            reg3.close();
            lifecycle.absent();
            final long gen3 = lifecycle.connecting().generation();
            lifecycle.ready(gen3, EnumSet.of(EditorUiFamily.PANEL, EditorUiFamily.MENU));
            assertEquals(2, count1.get());
            assertEquals(2, count2.get());
            assertEquals(2, count3.get());
        }
    }
}
