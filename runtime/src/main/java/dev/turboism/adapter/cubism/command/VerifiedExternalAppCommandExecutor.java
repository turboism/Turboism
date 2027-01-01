package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.externalapp.RuntimeExternalAppLinkService;
import dev.turboism.mapping.verification.ExternalAppIntegrationVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.externalapp.ExternalAppLinkConfig;
import dev.turboism.sdk.cubism.externalapp.ExternalAppOperationResult;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for external-application WebSocket settings commands.
 *
 * <p>Delegates execution to the session's unified {@link RuntimeExternalAppLinkService} via
 * {@link VerifiedEditorCommandAdapter.ExternalAppStartDelegate} so command-triggered starts share
 * the same four-phase {@code ExternalAppLinkLifecycleEvent} pipeline, synchronous veto enforcement,
 * and {@code lifecycleLock} serialization. For standalone or minimal adapter constructions that do
 * not wire a session delegate, safely falls back to a local {@link RuntimeExternalAppLinkService}
 * backed by the injected resolvers or fails closed with {@link EditorCommandResult.Status#UNAVAILABLE}.</p>
 */
final class VerifiedExternalAppCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED =
            Set.of(EditorParameterizedCommand.EXTERNAL_APP_SETTING);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver externalAppResolver;
    private volatile VerifiedEditorCommandAdapter.ExternalAppStartDelegate boundStartDelegate;
    private volatile RuntimeExternalAppLinkService fallbackService;

    VerifiedExternalAppCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver externalAppResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.externalAppResolver = externalAppResolver;
    }

    void bindExternalAppStartDelegate(final VerifiedEditorCommandAdapter.ExternalAppStartDelegate delegate) {
        this.boundStartDelegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final EditorExternalAppSettingsRequest settings = (EditorExternalAppSettingsRequest) request;
        final ExternalAppLinkConfig config =
                new ExternalAppLinkConfig(settings.port(), settings.allowRemoteConnections());
        final VerifiedEditorCommandAdapter.ExternalAppStartDelegate delegate = boundStartDelegate;
        if (delegate != null) {
            return mapResult(delegate.start(config), request.commandId());
        }
        final VerifiedMemberResolver external = externalAppResolver;
        if (external == null
                || !external.authorizesFeature(
                        ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                        ExternalAppIntegrationVerificationManifest.CAPABILITY_ID,
                        ExternalAppIntegrationVerificationManifest.REQUIRED_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        return mapResult(fallbackService(external).start(config), request.commandId());
    }

    private RuntimeExternalAppLinkService fallbackService(final VerifiedMemberResolver external) {
        RuntimeExternalAppLinkService current = fallbackService;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = fallbackService;
            if (current == null) {
                current = new RuntimeExternalAppLinkService(external, support.resolver(), null);
                fallbackService = current;
            }
            return current;
        }
    }

    private static EditorCommandResult mapResult(final ExternalAppOperationResult result, final String commandId) {
        if (result == null) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
        final EditorCommandResult.Status status =
                switch (result.status()) {
                    case OK -> EditorCommandResult.Status.EXECUTED;
                    case ALREADY_CONNECTED -> EditorCommandResult.Status.INVALID_STATE;
                    case CANCELLED -> EditorCommandResult.Status.REJECTED;
                    case UNAVAILABLE -> EditorCommandResult.Status.UNAVAILABLE;
                    case UNSUPPORTED_VERSION -> EditorCommandResult.Status.UNSUPPORTED_VERSION;
                    case FAILED, NOT_CONNECTED -> EditorCommandResult.Status.FAILED;
                };
        return new EditorCommandResult(status, commandId);
    }
}
