package dev.turboism.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
