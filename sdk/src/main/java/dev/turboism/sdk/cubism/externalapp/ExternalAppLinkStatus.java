package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable status snapshot of the Cubism Editor external-application WebSocket service.
 *
 * @param available whether the external-application WebSocket slice is verified and available on
 *     the active host
 * @param connected whether the external-application WebSocket server is currently running
 * @param port configured TCP port, or {@code 0} when unavailable
 * @param allowRemoteConnections whether remote (non-loopback) connections are permitted
 * @param activeSessionCount number of currently active client sessions
 * @param hostVersion admitted Cubism Editor version string, or empty string when unavailable
 */
@CubismEditor(from = "5.1.00")
public record ExternalAppLinkStatus(
        boolean available,
        boolean connected,
        int port,
        boolean allowRemoteConnections,
        int activeSessionCount,
        String hostVersion) {

    /**
     * Validates and normalizes status snapshot fields.
     *
     * @param available whether the service is available
     * @param connected whether the server is running
     * @param port configured TCP port
     * @param allowRemoteConnections whether remote connections are allowed
     * @param activeSessionCount active client session count
     * @param hostVersion host Cubism version string
     */
    public ExternalAppLinkStatus {
        if (port < 0 || port > ExternalAppLinkConfig.MAX_PORT) {
            throw new IllegalArgumentException("port must be between 0 and 65535, got " + port);
        }
        if (activeSessionCount < 0) {
            throw new IllegalArgumentException("activeSessionCount must not be negative");
        }
        hostVersion = hostVersion == null ? "" : hostVersion;
    }

    /**
     * Returns an unavailable fail-closed status snapshot.
     *
     * @return unavailable status snapshot
     */
    public static ExternalAppLinkStatus unavailable() {
        return new ExternalAppLinkStatus(false, false, 0, false, 0, "");
    }
}
