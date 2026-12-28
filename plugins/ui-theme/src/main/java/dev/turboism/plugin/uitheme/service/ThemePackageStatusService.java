package dev.turboism.plugin.uitheme.service;

import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.theme.ThemeStatusSnapshot;
import dev.turboism.sdk.ui.DialogRequest;
import dev.turboism.sdk.ui.FileChooserRequest;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reports the host's theme-package status and drives the user-facing import prompt.
 *
 * <p>Read-only with respect to themes: it reads the host status snapshot and asks for a file and a
 * confirmation, but installs nothing itself. The capability id constants name the permissions this
 * service's operations require of the host.
 */
public final class ThemePackageStatusService {

    /** Theme status read capability. */
    public static final String THEME_STATUS_READ_CAPABILITY = "cubism.theme.status.read";
    /** Ui dialog contribute capability. */
    public static final String UI_DIALOG_CONTRIBUTE_CAPABILITY = "ui.dialog.contribute";
    /** Ui file chooser request capability. */
    public static final String UI_FILE_CHOOSER_REQUEST_CAPABILITY = "ui.file-chooser.request";
    /** Ui status notify capability. */
    public static final String UI_STATUS_NOTIFY_CAPABILITY = "ui.status.notify";

    private final ThemeStatusReadCapability statusReadCapability;
    private final UiHostCapabilityService uiHost;
    private final PluginLocalization localization;

    /**
     * Creates a new {@code ThemePackageStatusService} instance.
     *
     * @param statusReadCapability the status read capability
     * @param uiHost the ui host
     * @param localization the localization
     */
    public ThemePackageStatusService(
            final ThemeStatusReadCapability statusReadCapability,
            final UiHostCapabilityService uiHost,
            final PluginLocalization localization) {
        this.statusReadCapability = Objects.requireNonNull(statusReadCapability, "statusReadCapability");
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
        this.localization = Objects.requireNonNull(localization, "localization");
    }

    /**
     * Reads the host theme status and posts it as a status notification.
     *
     * <p>An absent snapshot is normal on a host without theme support and is reported as a
     * {@code WARNING} notification rather than thrown.
     */
    public void checkThemeStatus() {
        final Optional<ThemeStatusSnapshot> status = statusReadCapability.readStatus();
        if (status.isPresent()) {
            final ThemeStatusSnapshot snapshot = status.orElseThrow();
            uiHost.notifyStatus(new StatusNotification(
                    "ui-theme.package.status.available",
                    "INFO",
                    localization.format("theme.package.status.available", snapshot.displayName(), snapshot.themeId())));
            return;
        }
        uiHost.notifyStatus(new StatusNotification(
                "ui-theme.package.status.unavailable",
                "WARNING",
                localization.text("theme.package.status.unavailable")));
    }

    /**
     * Prompts for a {@code .zip} theme package and, once the user confirms the overwrite dialog, posts
     * an import-started notification.
     *
     * <p>Announces the intent only: this method reads no bytes and installs nothing. Cancelling either
     * the file chooser or the confirmation leaves no notification and no effect.
     */
    public void handleThemePackageImport() {
        uiHost.requestFile(new FileChooserRequest(
                        "ui-theme.package.import.file",
                        localization.text("theme.package.import.fileTitle"),
                        List.of("zip")))
                .filter(this::confirmImport)
                .ifPresent(packagePath -> uiHost.notifyStatus(new StatusNotification(
                        "ui-theme.package.import.started",
                        "INFO",
                        localization.format("theme.package.import.started", packagePath))));
    }

    private boolean confirmImport(final String packagePath) {
        return uiHost.confirmDialog(new DialogRequest(
                "ui-theme.package.import.confirm",
                localization.text("theme.package.import.confirmTitle"),
                localization.format("theme.package.import.confirmBody", packagePath)));
    }

    /**
     * Reads the host's theme-package status.
     *
     * <p>A seam over {@code PluginContext.cubismRead().themeStatus()} so this service stays
     * testable without a host connection.</p>
     */
    public interface ThemeStatusReadCapability {
        /**
         * @return the host's current theme status, or empty when the host exposes none
         */
        Optional<ThemeStatusSnapshot> readStatus();
    }
}
