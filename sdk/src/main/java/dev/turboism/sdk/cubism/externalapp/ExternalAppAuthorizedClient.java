package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;

/**
 * Immutable entry describing one client record stored in Cubism's external-application
 * authorization table ({@code CExternalAppAuthManager}).
 *
 * <p>{@link #toString()} redacts the raw token using {@link #maskedToken()} so diagnostic logs
 * never record plaintext client tokens.</p>
 *
 * @param clientToken client token key stored in the authorization table
 * @param maskedToken redacted representation of {@code clientToken} suitable for display and logs
 * @param origin stored client origin (Cubism {@code 5.1.02+}), or empty string when absent or
 *     unsupported
 * @param authorized whether the client is currently approved
 * @param unauthorized whether the client was explicitly denied
 * @param lastAccessEpochMillis last recorded access timestamp in epoch milliseconds
 */
@CubismEditor(from = "5.1.00")
public record ExternalAppAuthorizedClient(
        String clientToken,
        String maskedToken,
        String origin,
        boolean authorized,
        boolean unauthorized,
        long lastAccessEpochMillis) {

    /**
     * Normalizes nullable string fields and populates {@code maskedToken} if omitted.
     *
     * @param clientToken client token key
     * @param maskedToken redacted token string
     * @param origin client origin
     * @param authorized whether client is approved
     * @param unauthorized whether client is explicitly denied
     * @param lastAccessEpochMillis last access timestamp in epoch milliseconds
     */
    public ExternalAppAuthorizedClient {
        clientToken = clientToken == null ? "" : clientToken;
        maskedToken = (maskedToken == null || maskedToken.isEmpty()) ? maskToken(clientToken) : maskedToken;
        origin = origin == null ? "" : origin;
    }

    /**
     * Masks a client token so only bounded prefix/suffix characters remain visible in logs.
     *
     * @param token raw token string, may be {@code null}
     * @return masked token representation
     */
    public static String maskToken(final String token) {
        if (token == null || token.isEmpty()) {
            return "";
        }
        if (token.length() <= 8) {
            return "***";
        }
        return token.substring(0, 4) + "..." + token.substring(token.length() - 4);
    }

    @Override
    public String toString() {
        return "ExternalAppAuthorizedClient[maskedToken="
                + maskedToken
                + ", origin="
                + origin
                + ", authorized="
                + authorized
                + ", unauthorized="
                + unauthorized
                + ", lastAccessEpochMillis="
                + lastAccessEpochMillis
                + "]";
    }
}
