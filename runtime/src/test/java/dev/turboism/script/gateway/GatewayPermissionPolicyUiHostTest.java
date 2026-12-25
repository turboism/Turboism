package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.ui.CardWindowRequest;
import dev.turboism.sdk.ui.ProgressDialogHandle;
import dev.turboism.sdk.ui.ProgressDialogRequest;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.UiThemeTokens;
import dev.turboism.sdk.ui.window.TurboismCardWindow;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.ui.RuntimeUiHostCapabilityService;
import dev.turboism.ui.UiHostStateSource;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class GatewayPermissionPolicyUiHostTest {

    @Test
    void allowsDeclarativeUiHostApisWithProperPermissionsAndKeepsWindowPackageBlocked() {
        final Set<String> dialogPerms = Set.of(PermissionIds.TURBOISM_UI_DIALOG_CONTRIBUTE);
        final Set<String> noPerms = Set.of();
        final UiHostCapabilityService service = new RuntimeUiHostCapabilityService(
                (permissionId, action) -> {}, "plugin.gw", UiHostStateSource.DEFAULT, new DisposableScope());

        // Narrowed session with dialog permission can call openProgressDialog, openCardWindow, and themeTokens
        GatewayPermissionPolicy.checkReceiverPermissions(service, "openProgressDialog", 1, false, dialogPerms, true);
        GatewayPermissionPolicy.checkReceiverPermissions(service, "openCardWindow", 1, false, dialogPerms, true);
        GatewayPermissionPolicy.checkReceiverPermissions(service, "themeTokens", 0, true, dialogPerms, true);
        GatewayPermissionPolicy.checkReceiverPermissions(service, "themeTokens", 1, true, noPerms, true);

        // Without dialog permission, openProgressDialog and openCardWindow are denied
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        service, "openProgressDialog", 1, false, noPerms, true));
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        service, "openCardWindow", 1, false, noPerms, true));

        // Opened ProgressDialogHandle extends Registration so live updates are permitted in narrowed sessions
        final ProgressDialogHandle handle =
                service.openProgressDialog(new ProgressDialogRequest("gw.job", "Title", "Starting"));
        try {
            GatewayPermissionPolicy.checkReceiverPermissions(handle, "setMessage", 1, false, dialogPerms, true);
            GatewayPermissionPolicy.checkReceiverPermissions(handle, "setProgress", 2, false, dialogPerms, true);
            GatewayPermissionPolicy.checkReceiverPermissions(handle, "setIndeterminate", 0, false, dialogPerms, true);
            GatewayPermissionPolicy.checkReceiverPermissions(handle, "focus", 0, false, dialogPerms, true);
            GatewayPermissionPolicy.checkReceiverPermissions(handle, "isCancelled", 0, true, dialogPerms, true);
            GatewayPermissionPolicy.checkReceiverPermissions(handle, "close", 0, false, dialogPerms, true);
        } finally {
            handle.close();
        }

        // New toolkit-neutral SDK types are visible to the gateway
        assertFalse(GatewayPermissionPolicy.collectPublicSdkTypes(ProgressDialogRequest.class)
                .isEmpty());
        assertFalse(GatewayPermissionPolicy.collectPublicSdkTypes(UiThemeTokens.class)
                .isEmpty());
        assertFalse(GatewayPermissionPolicy.collectPublicSdkTypes(CardWindowRequest.class)
                .isEmpty());
        assertTrue(GatewayPermissionPolicy.collectPublicSdkTypes(ProgressDialogHandle.class)
                .contains(ProgressDialogHandle.class));

        // dev.turboism.sdk.ui.window.* remains completely excluded from gateway reflection
        assertTrue(GatewayPermissionPolicy.collectPublicSdkTypes(TurboismProgressDialog.class)
                .isEmpty());
        assertTrue(GatewayPermissionPolicy.collectPublicSdkTypes(TurboismThemeTokens.class)
                .isEmpty());
        assertTrue(GatewayPermissionPolicy.collectPublicSdkTypes(TurboismCardWindow.class)
                .isEmpty());

        // Unmapped UiHostCapabilityService method fails closed on narrowed sessions
        assertThrows(
                CubismPermissionException.class,
                () -> GatewayPermissionPolicy.checkReceiverPermissions(
                        service, "syntheticUnmappedUiHostMethod", 0, false, dialogPerms, true));
    }
}
