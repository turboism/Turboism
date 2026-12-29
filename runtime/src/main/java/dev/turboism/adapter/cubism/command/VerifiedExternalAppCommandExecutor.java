package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ExternalAppIntegrationVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorExternalAppSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for external-application WebSocket settings commands.
 *
 * <p>Gated on the independent {@link ExternalAppIntegrationVerificationManifest} slice so hosts
 * lacking the WebSocket package fail closed only for this command.</p>
 */
final class VerifiedExternalAppCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED =
            Set.of(EditorParameterizedCommand.EXTERNAL_APP_SETTING);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver externalAppResolver;

    VerifiedExternalAppCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver externalAppResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.externalAppResolver = externalAppResolver;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final EditorExternalAppSettingsRequest settings = (EditorExternalAppSettingsRequest) request;
        final VerifiedMemberResolver external = externalAppResolver;
        if (external == null
                || !external.authorizesFeature(
                        ExternalAppIntegrationVerificationManifest.ADAPTER_SLICE_ID,
                        ExternalAppIntegrationVerificationManifest.CAPABILITY_ID,
                        ExternalAppIntegrationVerificationManifest.REQUIRED_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        VerifiedCommandSupport.requireResolvable(
                external,
                Aliases.EXTERNAL_MANAGER,
                Aliases.EXTERNAL_INSTANCE,
                Aliases.EXTERNAL_CONNECTED,
                Aliases.EXTERNAL_GET_PORT,
                Aliases.EXTERNAL_GET_REMOTE,
                Aliases.EXTERNAL_SET_PORT,
                Aliases.EXTERNAL_SET_REMOTE,
                Aliases.EXTERNAL_START,
                Aliases.EXTERNAL_STOP,
                Aliases.EXTERNAL_COMPANION);
        support.requireResolvable(Aliases.CONFIG_INSTANCE, Aliases.CONFIG_READ, Aliases.CONFIG_WRITE);
        final VerifiedMemberResolver resolver = support.resolver();
        final Object manager =
                support.domainCallSites(external).externalManager().readStatic();
        final Object instance =
                support.domainCallSites(external).externalInstance().invoke(manager);
        final boolean connected =
                (Boolean) support.domainCallSites(external).externalConnected().invoke(instance);
        if (connected) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int oldPort =
                (Integer) support.domainCallSites(external).externalGetPort().invoke(instance);
        final boolean oldRemote =
                (Boolean) support.domainCallSites(external).externalGetRemote().invokeStatic();
        final Object config =
                support.callSites(resolver).configInstanceStaticField().readStatic();
        final Object oldConfigRemote = support.callSites(resolver)
                .configRead()
                .invoke(config, VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY, false);
        final Object companion =
                support.domainCallSites(external).externalCompanion().readStatic();
        try {
            support.domainCallSites(external).externalSetPort().invoke(instance, settings.port());
            support.domainCallSites(external).externalSetRemote().invoke(companion, settings.allowRemoteConnections());
            support.callSites(resolver)
                    .configWrite()
                    .invoke(
                            config,
                            VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY,
                            settings.allowRemoteConnections());
            support.domainCallSites(external).externalStart().invoke(instance);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original preserved
            try {
                rollbackExternal(manager, instance, companion, config, oldPort, oldRemote, oldConfigRemote);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private void rollbackExternal(
            final Object manager,
            final Object instance,
            final Object companion,
            final Object config,
            final int oldPort,
            final boolean oldRemote,
            final Object oldConfigRemote) {
        final VerifiedMemberResolver external = Objects.requireNonNull(externalAppResolver, "externalAppResolver");
        final VerifiedMemberResolver resolver = support.resolver();
        Throwable failure = null;
        try {
            support.domainCallSites(external).externalStop().invoke(manager);
        } catch (RuntimeException stopFailure) {
            failure = stopFailure;
        }
        try {
            support.domainCallSites(external).externalSetPort().invoke(instance, oldPort);
            support.domainCallSites(external).externalSetRemote().invoke(companion, oldRemote);
            support.callSites(resolver)
                    .configWrite()
                    .invoke(
                            config,
                            VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY,
                            oldConfigRemote);
        } catch (RuntimeException restoreFailure) {
            failure = failure == null ? restoreFailure : failure;
        }
        final boolean portRestored;
        final boolean remoteRestored;
        final boolean configRestored;
        try {
            portRestored = (Integer)
                            support.domainCallSites(external).externalGetPort().invoke(instance)
                    == oldPort;
            remoteRestored = (Boolean) support.domainCallSites(external)
                            .externalGetRemote()
                            .invokeStatic()
                    == oldRemote;
            configRestored = Objects.equals(
                    support.callSites(resolver)
                            .configRead()
                            .invoke(config, VerifiedTypedEditorCommandOperations.EXTERNAL_APP_REMOTE_CONFIG_KEY, false),
                    oldConfigRemote);
        } catch (RuntimeException readbackFailure) {
            failure = failure == null ? readbackFailure : failure;
            throw new RollbackFailed("external-app rollback could not be read back", failure);
        }
        if (failure != null || !portRestored || !remoteRestored || !configRestored) {
            throw new RollbackFailed(
                    "external-app rollback unverified: failure=" + failure + " port=" + portRestored + " remote="
                            + remoteRestored + " config=" + configRestored,
                    failure);
        }
    }
}
