package dev.turboism.plugin.rotationchainikfk.ui;

import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.EmbeddedPanelContribution;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.StatusNotification;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import java.util.Objects;

/**
 * Host bridge managing the Rotation Chain IK/FK embedded panel registration and status
 * notifications with in-place replacement and view deduplication.
 */
public final class RotationChainPanelHost {

    private static final String PANEL_PLACEMENT = "right-dock";
    private static final int PANEL_PRIORITY = 140;
    private static final String STATUS_ID = "rotation-chain-ik-fk.status";

    private final String panelId;
    private UiHostCapabilityService uiHost = UiHostCapabilityService.unavailable();
    private volatile PanelView currentPanelView = PanelView.text("");
    private Registration panelRegistration;

    /**
     * Creates a panel host coordinator for the specified panel identifier.
     *
     * @param panelId embedded panel contribution ID
     */
    public RotationChainPanelHost(final String panelId) {
        this.panelId = Objects.requireNonNull(panelId, "panelId");
    }

    /**
     * Attaches the active host UI capability service.
     *
     * @param uiHost host UI capability service
     */
    public void attach(final UiHostCapabilityService uiHost) {
        this.uiHost = Objects.requireNonNull(uiHost, "uiHost");
    }

    /**
     * Returns the latest rendered declarative panel view.
     *
     * @return current panel view
     */
    public PanelView currentPanelView() {
        return currentPanelView;
    }

    /**
     * Publishes {@code view} to the host when changed, replacing any previous registration in place.
     *
     * @param title localized panel title
     * @param view rendered declarative panel view
     * @param logger optional plugin logger for debug diagnostics
     */
    public void publishPanel(final String title, final PanelView view, final PluginLogger logger) {
        final boolean unchanged = Objects.equals(this.currentPanelView, view);
        this.currentPanelView = view;
        if (!uiHost.isAvailable()) {
            return;
        }
        if (panelRegistration != null && unchanged) {
            return;
        }
        final Registration previousRegistration = panelRegistration;
        try {
            final Registration nextRegistration = uiHost.contributeEmbeddedPanel(
                    new EmbeddedPanelContribution(panelId, title, PANEL_PLACEMENT, PANEL_PRIORITY, view, false));
            panelRegistration = nextRegistration;
            if (previousRegistration != null && previousRegistration != nextRegistration) {
                closeQuietly(previousRegistration);
            }
        } catch (final UnsupportedOperationException ex) {
            if (logger != null) {
                logger.debug("Embedded panel contribution unavailable: " + ex.getMessage());
            }
        }
    }

    /**
     * Emits a status notification to the host when available.
     *
     * @param severity status severity level
     * @param message localized status message
     */
    public void notifyStatus(final String severity, final String message) {
        if (uiHost == null || !uiHost.isAvailable() || message == null || message.isBlank()) {
            return;
        }
        try {
            uiHost.notifyStatus(new StatusNotification(STATUS_ID, severity, message));
        } catch (final UnsupportedOperationException ignored) {
            // Host status bar unavailable.
        }
    }

    /** Closes any active panel registration and clears the cached view. */
    public void close() {
        closeQuietly(panelRegistration);
        panelRegistration = null;
        this.currentPanelView = PanelView.text("");
    }

    private static void closeQuietly(final Registration reg) {
        if (reg == null) {
            return;
        }
        try {
            reg.close();
        } catch (final RuntimeException ignored) {
            // Best-effort teardown.
        }
    }
}
