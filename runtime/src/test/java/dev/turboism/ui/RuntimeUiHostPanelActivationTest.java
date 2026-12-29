package dev.turboism.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.ui.StatusToolbarAdapterImpl;
import dev.turboism.adapter.ui.UiSurfaceAdapterImpl;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CollapsibleSectionContribution;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.EmbeddedPanelId;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.ui.contribution.EditorUiContributionAuthority;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import dev.turboism.ui.panel.PanelCollapsibleContentCoordinator;
import dev.turboism.ui.panel.RuntimeEmbeddedPanelActivationCoordinator;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RuntimeUiHostPanelActivationTest {

    @Test
    void scopesActivationToCallingPluginWithoutASeparateRiskPermission() {
        RuntimeEmbeddedPanelActivationCoordinator coordinator = new RuntimeEmbeddedPanelActivationCoordinator();
        List<String> activations = new ArrayList<>();
        coordinator.bind(5, (pluginId, panelId) -> activations.add(pluginId + ":" + panelId.value()));
        RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                PermissionChecker.from(List.of()),
                "plugin-a",
                UiHostStateSource.DEFAULT,
                new DisposableScope(),
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                null,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()),
                coordinator);

        service.activateEmbeddedPanel(EmbeddedPanelId.of("turboism.panel.main"));

        assertEquals(List.of("plugin-a:turboism.panel.main"), activations);
    }

    @Test
    void collapsibleSectionContributionIsRejectedWithoutPanelContributePermission() {
        RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                PermissionChecker.from(List.of()),
                "plugin-a",
                UiHostStateSource.DEFAULT,
                new DisposableScope(),
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                null,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()),
                new RuntimeEmbeddedPanelActivationCoordinator());

        CubismPermissionException failure = assertThrows(
                CubismPermissionException.class,
                () -> service.contributeCollapsibleSection(new CollapsibleSectionContribution(
                        EmbeddedPanelId.of("turboism.panel.main"),
                        "status",
                        "Status",
                        0,
                        true,
                        PanelView.column(PanelView.text("state")))));
        assertTrue(failure.getMessage().contains("turboism.ui.panel.contribute"));
    }

    @Test
    void collapsibleSectionContributionRoutesToContentCoordinatorAndScopesCleanup() {
        RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                PermissionChecker.allowAll(),
                "plugin-a",
                UiHostStateSource.DEFAULT,
                new DisposableScope(),
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                null,
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle()),
                new RuntimeEmbeddedPanelActivationCoordinator());
        final EmbeddedPanelId panel = EmbeddedPanelId.of("turboism.panel.main");
        final PanelCollapsibleContentCoordinator coordinator = PanelCollapsibleContentCoordinator.shared();
        final Registration registration = service.contributeCollapsibleSection(new CollapsibleSectionContribution(
                panel, "status", "Status", 0, true, PanelView.column(PanelView.text("state"))));
        try {
            assertEquals(1, coordinator.injectedSections(panel).size());
        } finally {
            // Cleans the shared content table so a failed assertion cannot pollute another case.
            registration.close();
        }
        assertTrue(coordinator.injectedSections(panel).isEmpty());
    }

    @Test
    void repeatedEmbeddedPanelReplacementDetachesOldDisposableScopeEntriesAndStillCleansUpOnScopeClose()
            throws Exception {
        final DisposableScope scope = new DisposableScope();
        final EditorUiContributionAuthority authority =
                new EditorUiContributionAuthority(new RuntimeEditorUiHostLifecycle());
        final RuntimeUiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                PermissionChecker.allowAll(),
                "plugin-a",
                UiHostStateSource.DEFAULT,
                scope,
                StatusToolbarAdapterImpl.safeMode(),
                UiSurfaceAdapterImpl.safeMode(),
                null,
                authority,
                new RuntimeEmbeddedPanelActivationCoordinator());

        final Field closeablesField = DisposableScope.class.getDeclaredField("closeables");
        closeablesField.setAccessible(true);

        Registration current = null;
        for (int i = 0; i < 20; i++) {
            final Registration previous = current;
            current = service.contributeEmbeddedPanel(new EmbeddedPanelContribution(
                    "rotation-chain-ik-fk.panel",
                    "Rotation Chain IK/FK",
                    "right-dock",
                    140,
                    PanelView.text("tick-" + i),
                    false));
            if (previous != null) {
                previous.close();
            }
            assertEquals(
                    1,
                    authority.contributions(EditorUiFamily.PANEL).size(),
                    "in-place replacement should keep exactly one active panel contribution");
            final List<?> tracked = (List<?>) closeablesField.get(scope);
            assertEquals(1, tracked.size(), "closing replaced registration must detach old DisposableScope entry");
        }

        // Closing the DisposableScope on plugin disable still releases the active remaining contribution.
        scope.close();
        assertTrue(
                authority.contributions(EditorUiFamily.PANEL).isEmpty(),
                "closing DisposableScope must remove the remaining active panel contribution");
    }
}
