package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpException;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.AgentLocator;
import dev.turboism.plugin.acp.support.AgentProfile;
import dev.turboism.plugin.acp.support.AgentProtocol;
import dev.turboism.plugin.acp.support.AgentTerminalLauncher;
import dev.turboism.plugin.acp.support.DeepSeekPatchOverlay;
import dev.turboism.plugin.acp.support.SystemProxyEnvironment;
import dev.turboism.sdk.mcp.McpConnectionService;
import dev.turboism.sdk.mcp.McpHttpConnection;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;

/** Coordinates agent process connection, authentication, settings persistence, and MCP drift recovery. */
final class AcpConnectionCoordinator {

    private final AcpChatController controller;
    private final AtomicLong connectAttempt = new AtomicLong();
    private final AtomicReference<Runnable> activeConnectCanceller = new AtomicReference<>();

    AcpConnectionCoordinator(final AcpChatController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    /** Aborts any in-flight connection attempt so a newly selected agent can connect immediately. */
    void cancelPendingConnection() {
        connectAttempt.incrementAndGet();
        final Runnable canceller = activeConnectCanceller.getAndSet(null);
        if (canceller != null) canceller.run();
    }

    void connectDefault() {
        final long attemptId = connectAttempt.incrementAndGet();
        controller.submit(() -> {
            if (attemptId != connectAttempt.get()) return;
            controller.ui(() -> controller.view.showConnecting(agentLabel(controller.settings.agentId())));
            if (!controller.settings.hasPersistedAgentId()) {
                controller.detectionCoordinator.awaitDetectionBeforeConnect();
            }
            connectNow(attemptId);
        });
    }

    void connectWithSettings(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        final PendingSettings pending = new PendingSettings(agentId, customCommand, initialPrompt, proxyAddress);
        controller.pendingSettings.set(pending);
        cancelPendingConnection();
        final long attemptId = connectAttempt.get();
        controller.submit(() -> {
            try {
                if (attemptId != connectAttempt.get()) return;
                if (!saveSettingsNow(agentId, customCommand, initialPrompt, proxyAddress)) return;
                controller.ui(() -> controller.view.showConnecting(agentLabel(controller.settings.agentId())));
                connectNow(attemptId);
            } finally {
                controller.pendingSettings.compareAndSet(pending, null);
            }
        });
    }

    void saveSettingsAsync(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        final PendingSettings pending = new PendingSettings(agentId, customCommand, initialPrompt, proxyAddress);
        controller.pendingSettings.set(pending);
        controller.submit(() -> {
            try {
                if (saveSettingsNow(agentId, customCommand, initialPrompt, proxyAddress)) {
                    controller.ui(controller.view::showSettingsSaved);
                }
            } finally {
                controller.pendingSettings.compareAndSet(pending, null);
            }
        });
    }

    void closeNow() {
        if (controller.closed.get()) return;
        final PendingSettings pending = controller.pendingSettings.getAndSet(null);
        if (pending != null) {
            saveSettingsNow(
                    pending.agentId(), pending.customCommand(), pending.initialPrompt(), pending.proxyAddress());
        }
        if (!controller.closed.compareAndSet(false, true)) return;
        cancelPendingConnection();
        controller.detectionCoordinator.stopDetection();
        controller.detectionCoordinator.clearSupportedTargetSdkChoicesCache();
        final Registration subscription = controller.mcpSubscription.getAndSet(null);
        if (subscription != null) {
            subscription.close();
        }
        controller.streamDispatch.discardLoadTransaction();
        synchronized (controller.uiLock) {
            controller.pendingUi.clear();
        }
        if (SwingUtilities.isEventDispatchThread()) {
            controller.serial.shutdownNow();
            startAsyncCleanup();
            return;
        }
        try {
            controller.serial.execute(this::disconnectNow);
        } catch (RejectedExecutionException ignored) {
            startAsyncCleanup();
        }
        controller.serial.shutdown();
        try {
            if (!controller.serial.awaitTermination(5, TimeUnit.SECONDS)) {
                controller.serial.shutdownNow();
                disconnectNow();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            controller.serial.shutdownNow();
            disconnectNow();
        }
    }

    private void startAsyncCleanup() {
        final Thread cleanup = new Thread(this::disconnectNow, "turboism-acp-controller-close");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    record PendingSettings(String agentId, String customCommand, String initialPrompt, String proxyAddress) {
        PendingSettings {
            agentId = Objects.requireNonNullElse(agentId, "");
            customCommand = Objects.requireNonNullElse(customCommand, "");
            initialPrompt = Objects.requireNonNullElse(initialPrompt, "");
            proxyAddress = Objects.requireNonNullElse(proxyAddress, "");
        }
    }

    boolean saveSettingsNow(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        try {
            if (controller.settings.writeUserSettings(agentId, customCommand, initialPrompt, proxyAddress)) return true;
            controller.context.logger().warn("Turboism ACP settings could not be persisted");
            controller.ui(() -> controller.view.showFailure("status.settings-save-failed"));
        } catch (IllegalArgumentException failure) {
            controller.context.logger().warn("Turboism ACP settings were invalid");
            controller.ui(() -> controller.view.showFailure("status.settings-invalid"));
        }
        return false;
    }

    /** Builds the launch spec for the currently selected agent. */
    AgentLaunchSpec resolveLaunchSpec() {
        final String agentId = controller.settings.agentId();
        final Map<String, String> proxyEnvironment =
                SystemProxyEnvironment.environmentForConfiguredProxy(controller.settings.proxyAddress());
        final ArrayList<String> argv = new ArrayList<>();
        if (AgentCatalog.CUSTOM_AGENT_ID.equals(agentId)) {
            final String command = controller.settings.customCommand();
            if (command == null || command.isBlank()) {
                throw new IllegalStateException("status.agent-custom-missing");
            }
            final List<String> parsed = AcpPluginSettings.splitCommand(command);
            argv.add(AgentLocator.resolve(parsed.get(0)).toString());
            argv.addAll(parsed.subList(1, parsed.size()));
        } else {
            final AgentProfile profile =
                    AgentCatalog.profile(agentId).orElseThrow(() -> new IllegalStateException("status.agent-unknown"));
            final Path executable = AgentAvailability.locate(profile)
                    .orElseThrow(() -> new IllegalStateException("status.agent-not-found-generic"));
            final AgentProtocol protocol = AgentProtocol.forExecutable(profile, executable);
            argv.add(executable.toString());
            if (protocol == AgentProtocol.ACP) {
                argv.addAll(AgentAvailability.resolvedArguments(profile, executable));
                if ("deepseek".equals(profile.id())) {
                    DeepSeekPatchOverlay.prepareOverlay(
                                    controller.context.paths().stateDir())
                            .ifPresent(overlay -> {
                                argv.add("--patch");
                                argv.add(overlay.toString());
                            });
                }
            }
            final Map<String, String> launchEnvironment = profile.resolveEnvironment(System.getenv(), proxyEnvironment);
            return new AgentLaunchSpec(
                    List.copyOf(argv), controller.context.paths().stateDir(), launchEnvironment, protocol);
        }
        return new AgentLaunchSpec(
                List.copyOf(argv), controller.context.paths().stateDir(), proxyEnvironment, AgentProtocol.ACP);
    }

    void connectNow() {
        connectNow(connectAttempt.incrementAndGet());
    }

    void connectNow(final long attemptId) {
        if (controller.prompting || attemptId != connectAttempt.get()) return;
        controller.context.logger().info("ACP connection: starting");
        disconnectNow();
        try {
            final McpConnectionService mcpConnections = controller
                    .context
                    .services()
                    .find(McpConnectionService.class)
                    .orElseGet(McpConnectionService::unavailable);
            ensureMcpSubscription(mcpConnections);
            final McpHttpConnection connection =
                    controller.lastMcpSnapshot.get().or(mcpConnections::current).orElse(null);
            final AgentLaunchSpec spec;
            try {
                spec = resolveLaunchSpec();
            } catch (IllegalArgumentException | IllegalStateException failure) {
                final String failureKey =
                        failure.getMessage() != null && failure.getMessage().startsWith("status.")
                                ? failure.getMessage()
                                : "status.agent-not-found-generic";
                controller
                        .context
                        .logger()
                        .warn("ACP connection: failed to resolve agent executable for '" + controller.settings.agentId()
                                + "': " + failureKey + " (" + failure.getMessage() + ")");
                controller.ui(() -> controller.view.showFailure(failureKey));
                return;
            }
            if (AgentCatalog.CUSTOM_AGENT_ID.equals(controller.settings.agentId())) {
                final String customCommand = controller.settings.customCommand();
                if (customCommand == null || customCommand.isBlank()) {
                    controller.ui(() -> controller.view.showFailure("status.agent-custom-missing"));
                    return;
                }
                if (!controller.settings.isCustomCommandApproved(customCommand)) {
                    if (!controller.view.confirmCustomCommand(customCommand)) {
                        controller
                                .context
                                .logger()
                                .warn(
                                        "ACP connection: blocked unapproved custom agent command pending user confirmation");
                        controller.ui(() -> controller.view.showFailure("status.agent-custom-unconfirmed"));
                        return;
                    }
                    controller.settings.approveCustomCommand(customCommand);
                }
            }
            controller.launchSpec = spec;
            controller.activeHarnessId = controller.settings.agentId();
            final String nextAgent = conversationLabel(controller.activeHarnessId, spec);
            final String previousAgent = controller.history == null ? null : controller.boundAgentLabel;
            if (controller.history == null) controller.historyCoordinator.loadHistory();
            controller.pendingSwitchFrom =
                    previousAgent == null || previousAgent.equals(nextAgent) ? null : previousAgent;
            if (controller.history != null) {
                controller.history.useAgent(LocalSessionIndex.identity(controller.activeHarnessId, spec), nextAgent);
                try {
                    controller.history.importIndex(
                            controller.sessionOperations.sessionIndex().sessions(), controller.settings.sessionId());
                } catch (IOException | RuntimeException failure) {
                    controller.historyCoordinator.historyFailure(failure);
                }
            }
            controller.context.logger().info("ACP connection: starting agent process");
            final AcpClient connected = startClient(spec, attemptId);
            connected.setMcpToolShape(controller.settings.mcpToolShape());
            controller.context.logger().info("ACP connection: ACP initialized");
            if (controller.closed.get() || attemptId != connectAttempt.get()) {
                connected.close();
                return;
            }
            controller.client.set(connected);
            if (controller.closed.get() || attemptId != connectAttempt.get()) {
                controller.client.compareAndSet(connected, null);
                connected.close();
                return;
            }
            controller.mcpConnection = connection;
            activeConnectCanceller.set(connected::close);
            try {
                establishSession(connected, connection);
            } finally {
                activeConnectCanceller.set(null);
            }
        } catch (IOException failure) {
            if (attemptId != connectAttempt.get()) return;
            connectionFailed(failure, "status.executable-start-failed");
        } catch (AcpException failure) {
            if (attemptId != connectAttempt.get()) return;
            if (failure.authRequired()) {
                authRequired(controller.client.get());
            } else {
                connectionFailed(failure, diagnosticKey(failure));
            }
        } catch (RuntimeException failure) {
            if (attemptId != connectAttempt.get()) return;
            connectionFailed(failure, "status.connection-failed");
        } finally {
            activeConnectCanceller.set(null);
        }
    }

    /** Restores the durable session when the agent supports it, otherwise creates a new one. */
    void establishSession(final AcpClient connected, final McpHttpConnection connection) throws AcpException {
        establishSession(
                connected,
                connection,
                controller.history != null && controller.history.id() != null
                        ? controller.history.nativeId()
                        : controller.settings.sessionId());
    }

    void establishSession(final AcpClient connected, final McpHttpConnection connection, final String savedSessionId)
            throws AcpException {
        final AcpClient.AcpCapabilities capabilities = connected.capabilities();
        if (savedSessionId != null && !capabilities.loadSession() && !capabilities.resumeSession()) {
            controller.sessionOperations.saveSessionIdSafely(null);
        }
        final String restorable = savedSessionId != null && (capabilities.loadSession() || capabilities.resumeSession())
                ? savedSessionId
                : null;
        if (restorable == null) {
            controller.context.logger().info("ACP connection: creating session");
            final AcpSession created = connected.newSession(
                    controller.context.paths().stateDir(), connection, AcpChatController.REQUEST_TIMEOUT);
            controller.sessionOperations.activateSession(created);
            controller.context.logger().info("ACP connection: session ready");
            controller.historyCoordinator.showCreated(connected, created);
            controller.sessionOperations.refreshSessionsNow();
            return;
        }
        if (capabilities.loadSession()) {
            controller.context.logger().info("ACP connection: loading saved session");
            final AcpStreamDispatch.LoadTransaction load =
                    controller.streamDispatch.beginLoadTransaction(connected, restorable);
            try {
                final AcpSession restored = connected.loadSession(
                        restorable,
                        controller.context.paths().stateDir(),
                        connection,
                        AcpChatController.REQUEST_TIMEOUT);
                if (!controller.streamDispatch.completeLoadTransaction(
                        load,
                        restored,
                        () -> controller.view.showConnected(
                                connected.agentInfo(),
                                controller.enrichedConfigOptions(restored.configOptions()),
                                restored.durableSessionsAvailable(),
                                restored.mcpAttachment()))) {
                    return;
                }
                controller.context.logger().info("ACP connection: session ready");
                controller.sessionOperations.refreshSessionsNow();
                return;
            } catch (AcpException | RuntimeException loadFailure) {
                if (loadFailure instanceof AcpException acp && acp.authRequired()) {
                    controller.streamDispatch.discardCurrentLoadTransaction(load);
                    throw acp;
                }
                if (!controller.streamDispatch.discardCurrentLoadTransaction(load)
                        || !controller.streamDispatch.loadGenerationCurrent(load)) {
                    return;
                }
                controller.context.logger().warn("Stored ACP session could not be loaded; creating a new session");
            }
        } else {
            final AcpStreamDispatch.LoadTransaction load =
                    controller.streamDispatch.beginLoadTransaction(connected, restorable);
            try {
                controller.context.logger().info("ACP connection: resuming saved session");
                final AcpSession restored = connected.resumeSession(
                        restorable,
                        controller.context.paths().stateDir(),
                        connection,
                        AcpChatController.REQUEST_TIMEOUT);
                if (!controller.streamDispatch.completeLoadTransaction(load, restored, () -> {
                    controller.view.clearTranscript();
                    controller.view.showConnected(
                            connected.agentInfo(),
                            controller.enrichedConfigOptions(restored.configOptions()),
                            restored.durableSessionsAvailable(),
                            restored.mcpAttachment());
                })) {
                    return;
                }
                controller.context.logger().info("ACP connection: session ready");
                controller.sessionOperations.refreshSessionsNow();
                return;
            } catch (AcpException | RuntimeException resumeFailure) {
                if (resumeFailure instanceof AcpException acp && acp.authRequired()) {
                    controller.streamDispatch.discardCurrentLoadTransaction(load);
                    throw acp;
                }
                if (!controller.streamDispatch.discardCurrentLoadTransaction(load)
                        || !controller.streamDispatch.loadGenerationCurrent(load)) {
                    return;
                }
                controller.context.logger().warn("Stored ACP session could not be resumed; creating a new session");
            }
        }
        controller.sessionOperations.saveSessionIdSafely(null);
        controller.context.logger().info("ACP connection: creating session");
        final AcpSession created = connected.newSession(
                controller.context.paths().stateDir(), connection, AcpChatController.REQUEST_TIMEOUT);
        controller.sessionOperations.activateSession(created);
        controller.context.logger().info("ACP connection: session ready");
        controller.historyCoordinator.showCreated(connected, created);
        controller.sessionOperations.refreshSessionsNow();
    }

    void authRequired(final AcpClient connected) {
        if (connected == null) {
            controller.ui(() -> controller.view.showFailure("status.auth-required"));
            return;
        }
        controller.context.logger().warn("ACP agent requires authentication");
        final List<AcpAuthMethod> methods = connected.authMethods();
        if (methods.isEmpty()) {
            controller.ui(() -> controller.view.showFailure("status.auth-required-manual"));
            return;
        }
        controller.ui(() -> controller.view.showAuthRequired(methods));
    }

    void authenticateNow(final String methodId) {
        final AcpClient active = controller.client.get();
        if (active == null) {
            controller.ui(() -> controller.view.showFailure("status.not-connected"));
            return;
        }
        final AcpAuthMethod method = active.authMethods().stream()
                .filter(candidate -> candidate.id().equals(methodId))
                .findFirst()
                .orElse(null);
        if (method == null) {
            controller.ui(() -> controller.view.showSessionFailure("status.auth-failed"));
            return;
        }
        if (method.kind() == AcpAuthMethod.Kind.TERMINAL) {
            final AgentLaunchSpec spec = controller.launchSpec;
            if (spec == null) {
                controller.ui(() -> controller.view.showSessionFailure("status.auth-failed"));
                return;
            }
            // ACP: the terminal command is the configured agent invocation plus the method args.
            final ArrayList<String> terminalCommand = new ArrayList<>(spec.command());
            terminalCommand.addAll(method.args());
            final LinkedHashMap<String, String> environment = new LinkedHashMap<>(spec.environment());
            environment.putAll(method.env());
            openTerminalAuth(terminalCommand.get(0), terminalCommand.subList(1, terminalCommand.size()), environment);
            return;
        }
        try {
            active.authenticate(methodId, AcpChatController.REQUEST_TIMEOUT);
            final McpHttpConnection connection = controller.mcpConnection;
            establishSession(active, connection);
        } catch (AcpException failure) {
            if (failure.authRequired()) {
                authRequired(active);
            } else {
                controller.context.logger().error("ACP authentication failed", failure);
                controller.ui(() -> controller.view.showSessionFailure("status.auth-failed"));
            }
        } catch (RuntimeException failure) {
            controller.context.logger().error("ACP authentication failed", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.auth-failed"));
        }
    }

    void logoutNow() {
        final AcpClient active = controller.client.get();
        if (active == null || !active.capabilities().authLogout()) {
            controller.ui(() -> controller.view.showSessionFailure("status.auth-logout-unsupported"));
            return;
        }
        try {
            active.logout(AcpChatController.REQUEST_TIMEOUT);
            controller.sessionOperations.saveSessionIdSafely(null);
            disconnectNow();
            controller.ui(controller.view::showDisconnected);
        } catch (AcpException failure) {
            controller.context.logger().error("ACP logout failed", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.auth-failed"));
        }
    }

    void openAgentLoginNow() {
        try {
            final AgentLaunchSpec spec = controller.launchSpec != null ? controller.launchSpec : resolveLaunchSpec();
            final AgentProfile profile =
                    AgentCatalog.profile(controller.settings.agentId()).orElse(null);
            final List<String> arguments =
                    profile != null ? profile.loginArgumentsFor(Path.of(spec.executable())) : List.of();
            if (arguments.isEmpty()) {
                controller.ui(() -> controller.view.showSessionFailure("status.auth-terminal-unavailable"));
                return;
            }
            openTerminalAuth(spec.executable(), arguments, spec.environment());
        } catch (IllegalArgumentException | IllegalStateException failure) {
            controller.ui(() -> controller.view.showSessionFailure("status.auth-terminal-failed"));
        }
    }

    private void openTerminalAuth(
            final String executable, final List<String> arguments, final Map<String, String> environment) {
        final ArrayList<String> terminalCommand = new ArrayList<>(List.of(executable));
        terminalCommand.addAll(arguments);
        final Map<String, String> mergedEnvironment = new LinkedHashMap<>(
                SystemProxyEnvironment.environmentForConfiguredProxy(controller.settings.proxyAddress()));
        if (environment != null) mergedEnvironment.putAll(environment);
        try {
            AgentTerminalLauncher.open(
                    List.copyOf(terminalCommand),
                    mergedEnvironment,
                    controller.context.paths().stateDir());
            controller.ui(() -> controller.view.showSessionFailure("status.auth-terminal-opened"));
        } catch (IOException | RuntimeException failure) {
            controller.context.logger().error("Turboism ACP could not open an agent login terminal", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.auth-terminal-failed"));
        }
    }

    private AcpClient startClient(final AgentLaunchSpec configuration, final long attemptId)
            throws IOException, AcpException {
        final AtomicBoolean abandoned = new AtomicBoolean();
        final FutureTask<AcpClient> launch = new FutureTask<>(() -> {
            final AcpClient started = controller.clientStarter.start(configuration, controller);
            if (abandoned.get() || controller.closed.get() || attemptId != connectAttempt.get()) {
                started.close();
                throw new AcpException("ACP startup was cancelled");
            }
            return started;
        });
        final Thread thread = new Thread(launch, "turboism-acp-agent-start");
        thread.setDaemon(true);
        activeConnectCanceller.set(() -> {
            abandoned.set(true);
            launch.cancel(true);
            thread.interrupt();
        });
        if (attemptId != connectAttempt.get()) {
            activeConnectCanceller.set(null);
            throw new AcpException("ACP startup was cancelled");
        }
        thread.start();
        try {
            return launch.get(controller.clientStartTimeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException failure) {
            abandoned.set(true);
            launch.cancel(true);
            throw new AcpException("timed out starting the ACP agent", failure);
        } catch (java.util.concurrent.CancellationException failure) {
            abandoned.set(true);
            throw new AcpException("ACP startup was cancelled", failure);
        } catch (InterruptedException failure) {
            abandoned.set(true);
            launch.cancel(true);
            Thread.currentThread().interrupt();
            throw new AcpException("interrupted while starting the ACP agent", failure);
        } catch (ExecutionException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof AcpException acp) throw acp;
            if (cause instanceof RuntimeException runtime) throw runtime;
            throw new AcpException("ACP agent startup failed", cause);
        } finally {
            activeConnectCanceller.set(null);
        }
    }

    private void connectionFailed(final Throwable failure, final String localizationKey) {
        disconnectNow();
        controller.context.logger().error("Turboism ACP could not connect", failure);
        controller.ui(() -> controller.view.showFailure(localizationKey));
    }

    /**
     * Subscribes once to MCP connection changes so an established session cannot silently keep a
     * stale endpoint after the MCP server restarts. The subscription lives until {@link AcpChatController#close()}.
     */
    private void ensureMcpSubscription(final McpConnectionService service) {
        if (controller.closed.get() || controller.mcpSubscription.get() != null || !service.isAvailable()) return;
        final Registration registration;
        try {
            registration = service.subscribe(this::onMcpConnectionChanged);
        } catch (RuntimeException failure) {
            controller.context.logger().warn("ACP could not subscribe to MCP connection changes");
            return;
        }
        controller.mcpSubscription.compareAndSet(null, registration);
    }

    private void onMcpConnectionChanged(final Optional<McpHttpConnection> snapshot) {
        controller.lastMcpSnapshot.set(snapshot);
        try {
            controller.serial.execute(() -> applyMcpConnectionChange(snapshot.orElse(null)));
        } catch (RejectedExecutionException ignored) {
            // The controller is shutting down; the notification is obsolete.
        }
    }

    private void applyMcpConnectionChange(final McpHttpConnection latest) {
        if (controller.closed.get()) return;
        final AcpSession current = controller.session;
        final boolean liveMcpSession = controller.client.get() != null && current != null && mcpAttached(current);
        final URI boundEndpoint = controller.mcpConnection == null ? null : controller.mcpConnection.endpoint();
        final URI latestEndpoint = latest == null ? null : latest.endpoint();
        if (!liveMcpSession || Objects.equals(boundEndpoint, latestEndpoint)) {
            controller.mcpConnection = latest;
            return;
        }
        controller.ui(() -> controller.view.showSessionFailure("status.mcp-endpoint-changed"));
        // Coalesce restart bursts (publish→revoke→publish) into one reconnect to the final endpoint.
        if (controller.mcpReconnectQueued.compareAndSet(false, true)) {
            try {
                controller.serial.execute(this::reconnectForMcpDrift);
            } catch (RejectedExecutionException ignored) {
                controller.mcpReconnectQueued.set(false);
            }
        }
    }

    private static boolean mcpAttached(final AcpSession current) {
        return current.mcpAttachment() != AcpClient.McpAttachment.NONE;
    }

    private void reconnectForMcpDrift() {
        controller.mcpReconnectQueued.set(false);
        if (controller.closed.get()) return;
        final AcpSession current = controller.session;
        if (controller.client.get() == null || current == null || !mcpAttached(current)) return;
        final URI boundEndpoint = controller.mcpConnection == null ? null : controller.mcpConnection.endpoint();
        final URI latestEndpoint = controller
                .lastMcpSnapshot
                .get()
                .map(McpHttpConnection::endpoint)
                .orElse(null);
        if (Objects.equals(boundEndpoint, latestEndpoint)) return;
        connectNow();
    }

    void disconnectNow() {
        controller.historyCoordinator.finishRecording(false);
        controller.checkpoints.clearActiveCheckpoints();
        controller.streamDispatch.discardLoadTransaction();
        controller.sessionApprovedTools.clear();
        final AcpClient active = controller.client.getAndSet(null);
        final AcpSession current;
        synchronized (controller.stateLock) {
            current = controller.session;
            controller.session = null;
            controller.ephemeralSessionId = null;
            controller.activeConfigUpdate = null;
        }
        controller.mcpConnection = null;
        controller.prompting = false;
        synchronized (controller.stateLock) {
            controller.generationCounter++;
        }
        if (active != null) {
            if (current != null && current.capabilities().closeSession()) {
                try {
                    active.closeSession(current.sessionId(), Duration.ofSeconds(3));
                } catch (AcpException failure) {
                    controller.context.logger().warn("ACP session did not close cleanly");
                }
            }
            active.close();
        }
    }

    static String agentLabel(final String agentId) {
        return AgentCatalog.profile(agentId).map(AgentProfile::displayName).orElse(agentId);
    }

    /** Active model document for conversation metadata; never throws into the session flow. */
    String modelName() {
        try {
            return Objects.requireNonNullElse(controller.activeModel.get(), "").strip();
        } catch (RuntimeException failure) {
            controller.context.logger().warn("ACP could not read the active model for conversation metadata");
            return "";
        }
    }

    /** Author label for conversation records: catalog name, or the custom command's executable. */
    private static String conversationLabel(final String agentId, final AgentLaunchSpec spec) {
        if (AgentCatalog.profile(agentId).isPresent()) return agentLabel(agentId);
        final String executable = spec.executable();
        final int separator = Math.max(executable.lastIndexOf('/'), executable.lastIndexOf('\\'));
        final String name = separator < 0 ? executable : executable.substring(separator + 1);
        return name.isBlank() ? agentId : name;
    }

    private static String diagnosticKey(final AcpException failure) {
        if (failure.authRequired()) return "status.auth-required";
        final String message =
                Objects.requireNonNullElse(failure.getMessage(), "").toLowerCase(Locale.ROOT);
        if (message.contains("java_tool_options")) return "status.acp-java-launcher-noise";
        if (message.contains("non-json text") || message.contains("launcher text")) {
            return "status.acp-stdout-noise";
        }
        if (message.contains("mcp server is not available")) return "status.mcp-unavailable";
        if (message.contains("unsupported acp protocol")) return "status.acp-version-unsupported";
        if (message.contains("credential") || message.contains("subscription") || message.contains("login")) {
            return "status.auth-required";
        }
        return "status.acp-failed";
    }
}
