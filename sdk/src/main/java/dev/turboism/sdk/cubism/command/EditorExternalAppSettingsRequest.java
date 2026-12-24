package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Configures the Editor external-application integration endpoint.
 *
 * @param port the port
 * @param allowRemoteConnections the allow remote connections
 */
@CubismEditor
public record EditorExternalAppSettingsRequest(int port, boolean allowRemoteConnections)
        implements EditorParameterizedRequest {

    /**
     * Creates a new {@code EditorExternalAppSettingsRequest} instance.
     *
     * @param port the port
     * @param allowRemoteConnections the allow remote connections
     */
    public EditorExternalAppSettingsRequest {
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("port must be between 1 and 65535");
        }
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EXTERNAL_APP_SETTING;
    }
}
