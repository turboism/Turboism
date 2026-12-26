package dev.turboism.sdk.cubism.externalapp;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;

/**
 * First-class Cubism Editor external-application WebSocket link service (Cubism {@code 5.1.00+}).
 *
 * <p>Provides lifecycle control ({@link #start}, {@link #stop}, {@link #restart}), live telemetry
 * ({@link #status}, {@link #activeSessions}), and cross-version client authorization management
 * backed by Cubism's {@code CExternalAppAuthManager}.</p>
 *
 * <p>On hosts without the WebSocket integration slice (including Cubism {@code 5.0.00–5.0.06}),
 * implementations fail closed and return {@link ExternalAppOperationResult.Status#UNAVAILABLE}
 * without throwing unchecked exceptions.</p>
 */
@CubismEditor(from = "5.1.00")
public interface ExternalAppLinkService {

    /**
     * Returns whether the external-application WebSocket integration slice is verified and
     * available on the active host.
     *
     * @return {@code true} when available, {@code false} otherwise
     */
    boolean isAvailable();

    /**
     * Returns the current status snapshot of the external-application WebSocket server.
     *
     * @return immutable status snapshot
     */
    ExternalAppLinkStatus status();

    /**
     * Returns immutable summaries of all currently active external-application WebSocket sessions.
     *
     * @return immutable list of active sessions (empty when stopped or unavailable)
     */
    List<ExternalAppSessionSummary> activeSessions();

    /**
     * Configures port and remote-connection policy and starts the WebSocket server.
     *
     * <p>Returns {@link ExternalAppOperationResult.Status#ALREADY_CONNECTED} when the server is
     * already running. On start failure, restores the previous port and remote policy.</p>
     *
     * @param config target port and remote-connection configuration
     * @return operation outcome with post-operation status snapshot
     */
    ExternalAppOperationResult start(ExternalAppLinkConfig config);

    /**
     * Stops the running external-application WebSocket server.
     *
     * <p>Returns {@link ExternalAppOperationResult.Status#NOT_CONNECTED} when the server is not
     * currently running.</p>
     *
     * @return operation outcome with post-operation status snapshot
     */
    ExternalAppOperationResult stop();

    /**
     * Safely restarts the external-application WebSocket server with new configuration.
     *
     * <p>Stops the server if currently running, applies the new port and remote-connection policy,
     * and starts the server. If applying or starting fails, restores the previous configuration
     * and prior running state.</p>
     *
     * @param config target port and remote-connection configuration
     * @return operation outcome with post-operation status snapshot
     */
    ExternalAppOperationResult restart(ExternalAppLinkConfig config);

    /**
     * Queries whether a client token (and optional origin on Cubism {@code 5.1.02+}) is authorized.
     *
     * @param clientToken client token string
     * @param origin optional HTTP {@code Origin} header (ignored on Cubism {@code 5.1.00–5.1.01})
     * @return immutable authorization state
     */
    ExternalAppAuthState getAuth(String clientToken, String origin);

    /**
     * Sets authorization approval or denial for a client token (and optional origin on Cubism
     * {@code 5.1.02+}).
     *
     * @param clientToken client token string
     * @param origin optional HTTP {@code Origin} header (ignored on Cubism {@code 5.1.00–5.1.01})
     * @param authorized {@code true} to approve, {@code false} to deny
     * @return operation outcome
     */
    ExternalAppOperationResult setAuth(String clientToken, String origin, boolean authorized);

    /**
     * Revokes authorization for a client token (equivalent to setting authorization to
     * {@code false} and persisting).
     *
     * @param clientToken client token string
     * @param origin optional HTTP {@code Origin} header (ignored on Cubism {@code 5.1.00–5.1.01})
     * @return operation outcome
     */
    ExternalAppOperationResult revokeAuth(String clientToken, String origin);

    /**
     * Persists the in-memory external-application authorization table to disk.
     *
     * @return operation outcome
     */
    ExternalAppOperationResult saveAuth();

    /**
     * Removes expired entries from the external-application authorization table.
     *
     * @return operation outcome
     */
    ExternalAppOperationResult clearOldAuth();

    /**
     * Resets the external-application authorization table using {@code CExternalAppAuthManager.reset()}.
     *
     * <p>Supported on Cubism {@code 5.1.02+}. On Cubism {@code 5.1.00–5.1.01}, returns
     * {@link ExternalAppOperationResult.Status#UNSUPPORTED_VERSION} and never falls back to
     * {@code clear()}.</p>
     *
     * @return operation outcome
     */
    ExternalAppOperationResult resetAuth();

    /**
     * Lists all client entries currently stored in {@code CExternalAppAuthManager}.
     *
     * @return immutable list of authorized/recorded client entries
     */
    List<ExternalAppAuthorizedClient> listAuthorizedClients();

    /**
     * Returns a fail-closed unavailable sentinel implementation.
     *
     * @return unavailable service instance
     */
    static ExternalAppLinkService unavailable() {
        return UnavailableExternalAppLinkService.INSTANCE;
    }
}

enum UnavailableExternalAppLinkService implements ExternalAppLinkService {
    INSTANCE;

    private static final String REASON =
            "External-application WebSocket link service is unavailable on this host (requires Cubism 5.1.00+).";

    @Override
    public boolean isAvailable() {
        return false;
    }

    @Override
    public ExternalAppLinkStatus status() {
        return ExternalAppLinkStatus.unavailable();
    }

    @Override
    public List<ExternalAppSessionSummary> activeSessions() {
        return List.of();
    }

    @Override
    public ExternalAppOperationResult start(final ExternalAppLinkConfig config) {
        Objects.requireNonNull(config, "config");
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult stop() {
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult restart(final ExternalAppLinkConfig config) {
        Objects.requireNonNull(config, "config");
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppAuthState getAuth(final String clientToken, final String origin) {
        Objects.requireNonNull(clientToken, "clientToken");
        return ExternalAppAuthState.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult setAuth(final String clientToken, final String origin, final boolean authorized) {
        Objects.requireNonNull(clientToken, "clientToken");
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult revokeAuth(final String clientToken, final String origin) {
        Objects.requireNonNull(clientToken, "clientToken");
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult saveAuth() {
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult clearOldAuth() {
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public ExternalAppOperationResult resetAuth() {
        return ExternalAppOperationResult.unavailable(REASON);
    }

    @Override
    public List<ExternalAppAuthorizedClient> listAuthorizedClients() {
        return List.of();
    }
}
