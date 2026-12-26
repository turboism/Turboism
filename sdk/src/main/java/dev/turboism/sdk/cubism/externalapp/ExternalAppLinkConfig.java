package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;

/**
 * Configuration for starting or restarting the Cubism Editor external-application WebSocket
 * service.
 *
 * @param port TCP port to bind ({@code 1..65535})
 * @param allowRemoteConnections whether non-loopback clients may connect
 */
@CubismEditor(from = "5.1.00")
public record ExternalAppLinkConfig(int port, boolean allowRemoteConnections) {

    /** Minimum valid TCP port. */
    public static final int MIN_PORT = 1;

    /** Maximum valid TCP port. */
    public static final int MAX_PORT = 65535;

    /**
     * Validates that {@code port} is within the TCP port range {@code 1..65535}.
     *
     * @param port TCP port to bind
     * @param allowRemoteConnections whether remote connections are allowed
     */
    public ExternalAppLinkConfig {
        if (port < MIN_PORT || port > MAX_PORT) {
            throw new IllegalArgumentException(
                    "port must be between " + MIN_PORT + " and " + MAX_PORT + ", got " + port);
        }
    }
}
