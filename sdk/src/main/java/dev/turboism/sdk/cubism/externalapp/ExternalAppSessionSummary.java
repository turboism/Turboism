package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable summary of one active external-application WebSocket client session.
 *
 * @param sessionId unique session identifier assigned by the host
 * @param clientName client application display name
 * @param maskedToken redacted representation of the client authentication token
 * @param origin client HTTP {@code Origin} header (Cubism {@code 5.1.02+}), or empty string when
 *     absent or unsupported
 * @param authorized whether the client session is currently authorized by the host auth manager
 * @param connected whether the underlying client session is marked active/connected
 */
@CubismEditor(from = "5.1.00")
public record ExternalAppSessionSummary(
        String sessionId, String clientName, String maskedToken, String origin, boolean authorized, boolean connected) {

    /**
     * Normalizes nullable string fields to empty strings.
     *
     * @param sessionId session identifier
     * @param clientName client application name
     * @param maskedToken redacted token representation
     * @param origin client origin header
     * @param authorized whether session is authorized
     * @param connected whether session is connected
     */
    public ExternalAppSessionSummary {
        sessionId = sessionId == null ? "" : sessionId;
        clientName = clientName == null ? "" : clientName;
        maskedToken = maskedToken == null ? "" : maskedToken;
        origin = origin == null ? "" : origin;
    }
}
