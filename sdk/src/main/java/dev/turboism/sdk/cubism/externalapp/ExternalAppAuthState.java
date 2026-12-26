package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;

/**
 * Result of querying a client token's authorization state from {@code CExternalAppAuthManager}.
 *
 * @param available whether the external-application authorization service is available
 * @param known whether an entry for the queried client token exists in the auth manager
 * @param authorized whether the client token (and optional origin on Cubism {@code 5.1.02+}) is
 *     currently authorized
 * @param message optional diagnostic message when unavailable or failed
 */
@CubismEditor(from = "5.1.00")
public record ExternalAppAuthState(boolean available, boolean known, boolean authorized, String message) {

    /**
     * Normalizes nullable {@code message} to an empty string.
     *
     * @param available whether the service is available
     * @param known whether the token exists in the auth table
     * @param authorized whether the token is authorized
     * @param message optional diagnostic message
     */
    public ExternalAppAuthState {
        message = message == null ? "" : message;
    }

    /**
     * Returns an unavailable fail-closed authorization state.
     *
     * @param message explanation of why the service is unavailable
     * @return unavailable authorization state
     */
    public static ExternalAppAuthState unavailable(final String message) {
        return new ExternalAppAuthState(false, false, false, message);
    }
}
