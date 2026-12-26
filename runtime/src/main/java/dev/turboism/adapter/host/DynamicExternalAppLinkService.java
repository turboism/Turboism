package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.externalapp.RuntimeExternalAppLinkService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthState;
import dev.turboism.sdk.cubism.externalapp.ExternalAppAuthorizedClient;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkService;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkStatus;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import dev.turboism.sdk.cubism.externalapp.ExternalAppSessionSummary;
import java.util.List;
import java.util.Objects;

/** Stable fail-closed external-application link service rebound with the active exact host session. */
final class DynamicExternalAppLinkService implements ExternalAppLinkService {

    private ExternalAppLinkService current = ExternalAppLinkService.unavailable();

    synchronized void connect(final ExternalAppLinkService service) {
        final ExternalAppLinkService previous = current;
        current = Objects.requireNonNull(service, "service");
        if (previous instanceof RuntimeExternalAppLinkService closable && previous != current) {
            closable.close();
        }
    }

    synchronized void deactivate() {
        final ExternalAppLinkService previous = current;
        current = ExternalAppLinkService.unavailable();
        if (previous instanceof RuntimeExternalAppLinkService closable) {
            closable.close();
        }
    }

    @Override
    public synchronized boolean isAvailable() {
        return current.isAvailable();
    }

    @Override
    public synchronized ExternalAppLinkStatus status() {
        return current.status();
    }

    @Override
    public synchronized List<ExternalAppSessionSummary> activeSessions() {
        return current.activeSessions();
    }

    @Override
    public synchronized ExternalAppOperationResult start(final ExternalAppLinkConfig config) {
        return current.start(config);
    }

    @Override
    public synchronized ExternalAppOperationResult stop() {
        return current.stop();
    }

    @Override
    public synchronized ExternalAppOperationResult restart(final ExternalAppLinkConfig config) {
        return current.restart(config);
    }

    @Override
    public synchronized ExternalAppAuthState getAuth(final String clientToken, final String origin) {
        return current.getAuth(clientToken, origin);
    }

    @Override
    public synchronized ExternalAppOperationResult setAuth(
            final String clientToken, final String origin, final boolean authorized) {
        return current.setAuth(clientToken, origin, authorized);
    }

    @Override
    public synchronized ExternalAppOperationResult revokeAuth(final String clientToken, final String origin) {
        return current.revokeAuth(clientToken, origin);
    }

    @Override
    public synchronized ExternalAppOperationResult saveAuth() {
        return current.saveAuth();
    }

    @Override
    public synchronized ExternalAppOperationResult clearOldAuth() {
        return current.clearOldAuth();
    }

    @Override
    public synchronized ExternalAppOperationResult resetAuth() {
        return current.resetAuth();
    }

    @Override
    public synchronized List<ExternalAppAuthorizedClient> listAuthorizedClients() {
        return current.listAuthorizedClients();
    }
}
