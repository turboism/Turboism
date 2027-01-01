package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;

/** Prebound app-controller instance selector routing for {@link GeneratedCommandCallSites}. */
final class CommandAppInstanceRouting {
    private CommandAppInstanceRouting() {}

    static Object invokeAppInstance(
            final GeneratedCommandCallSites sites,
            final VerifiedMemberResolver resolver,
            final String appInstanceAlias) {
        if (appInstanceAlias == null) {
            throw new VerifiedAccessException(
                    "app-controller.instance",
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        final VerifiedMethodCallSite prebound = preboundOrNull(sites, appInstanceAlias);
        if (prebound != null) {
            return prebound.invokeStatic();
        }
        try (VerifiedMethodCallSite handle = resolver.bindStatic(appInstanceAlias)) {
            return handle.invokeStatic();
        }
    }

    static VerifiedMethodCallSite appInstance(final GeneratedCommandCallSites sites, final String appInstanceAlias) {
        if (appInstanceAlias == null) {
            throw new VerifiedAccessException(
                    "app-controller.instance",
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        final VerifiedMethodCallSite prebound = preboundOrNull(sites, appInstanceAlias);
        if (prebound != null) {
            return prebound;
        }
        throw new VerifiedAccessException(
                appInstanceAlias,
                VerifiedAccessException.FailureKind.RESOLUTION,
                "Unregistered command app-controller instance alias: " + appInstanceAlias,
                null);
    }

    private static VerifiedMethodCallSite preboundOrNull(
            final GeneratedCommandCallSites sites, final String appInstanceAlias) {
        return switch (appInstanceAlias) {
            case "cubism.app-controller.instance" -> sites.appControllerInstanceStatic();
            case "cubism.editor-model.app-controller.instance" -> sites.appControllerInstanceStatic2();
            case "cubism.ui-top-menu.app-controller.instance" -> sites.appControllerInstanceStatic3();
            case "cubism.auto-backup.app-controller.instance" -> sites.autoBackupAppControllerInstanceStatic();
            case "cubism.clipmask.app-controller.instance" -> sites.clipmaskAppControllerInstanceStatic();
            case "cubism.editor-command.file.app-controller.instance" -> sites.fileAppControllerInstanceStatic();
            case "cubism.protected-export.app-controller.instance" ->
                sites.protectedExportAppControllerInstanceStatic();
            case "cubism.ui-main-toolbar.app-controller.instance" -> sites.uiMainToolbarAppControllerInstanceStatic();
            case "cubism.ui-panel.app-controller.instance" -> sites.uiPanelAppControllerInstanceStatic();
            case "cubism.ui-status-bar.app-controller.instance" -> sites.uiStatusBarAppControllerInstanceStatic();
            default -> null;
        };
    }
}
