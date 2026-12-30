package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpException;
import dev.turboism.plugin.acp.protocol.AcpProcessTransport;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.plugin.acp.support.AcpMentionSupport;
import dev.turboism.plugin.acp.support.AcpModelEntityIndex;
import dev.turboism.plugin.acp.support.AcpSelectionContext;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.AgentLaunchSpec;
import dev.turboism.plugin.acp.support.CustomModelOptionMerger;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.mcp.McpHttpConnection;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Coordinates session lifecycle operations, prompt dispatch, cancellation, and config option updates. */
final class AcpSessionOperations {

    private static final String ANTIGRAVITY_HARNESS_ID = "antigravity";
    private static final String ANTIGRAVITY_AGENT_NAME = "Antigravity ACP Server";
    private static final String SAFE_SESSION_TOKEN = "[a-zA-Z0-9][a-zA-Z0-9_-]{0,127}";
    private static final long CLI_DELETE_TIMEOUT_MILLIS = 15_000L;
    private static final String USER_REQUEST_MARKER = "\n\nUser request:\n";
    static final String CONTEXT_SUFFIX_MARKER = "\n\n---\n" + AcpChatController.SYSTEM_BOUNDARY;
    private static final String ONE_OFF_COMMAND = "/once";
    static final AcpSlashCommandSupport.CommandDescriptor ONE_OFF_COMMAND_DESCRIPTOR =
            new AcpSlashCommandSupport.CommandDescriptor(
                    ONE_OFF_COMMAND, "Run a one-off instruction without conversation history", "<prompt>");
    private static final String LEGACY_PROMPT_BOUNDARY =
            "Use the Turboism MCP tools for Cubism automation. Also fetch documents from turboism.dev and live2d "
                    + "cubism official website if you need";
    private static final String TURN_CONTEXT = AcpChatController.SYSTEM_BOUNDARY
            + "You assist with Live2D Cubism modeling through Turboism. Default to the active Cubism project. "
            + "Unless the user specifies otherwise, interpret preferences as modeling preferences. "
            + "Use Turboism MCP and the modeling conversation for evidence. Exclude coding rules from preference summaries. "
            + "If you lack project access or evidence, explain the gap and ask for the missing context.\n\n";
    private static final String PLUGIN_DEVELOPMENT_GUIDE = "turboism://guides/plugin-development";
    private static final String PLUGIN_DOCS_OVERVIEW = "https://turboism.dev/docs/en/build-a-plugin/overview";
    private static final String PLUGIN_DOCS_SDK_API = "https://turboism.dev/docs/en/reference/sdk-api";
    private static final String PLUGIN_TEMPLATE = "https://github.com/turboism/turboism-plugin-template";
    private static final String PYTHON_PLUGIN_TEMPLATE = "https://github.com/turboism/turboism-python-plugin-template";
    private static final String PLUGIN_SUBMIT_URL = "https://turboism.dev/plugins/submit";
    private static final String SESSION_GUIDANCE =
            "For Cubism tasks, use Turboism MCP to inspect the active document and model as needed. "
                    + "When using grouped or minimal MCP tools, call turboism.catalog.get_operation before invoking an unfamiliar operation to avoid schema errors. "
                    + "For rigging guidance, read turboism://guides/modeling-reference when available. "
                    + "For Turboism plugin development, read " + PLUGIN_DEVELOPMENT_GUIDE
                    + " when available. Follow " + PLUGIN_DOCS_OVERVIEW + " and " + PLUGIN_TEMPLATE
                    + ". Compile only against the public SDK at " + PLUGIN_DOCS_SDK_API + ". "
                    + "Use Python 3.10+, " + PYTHON_PLUGIN_TEMPLATE
                    + ", and turboism-sdk for Python plugins and scripts. "
                    + "Package Java plugins as JARs and Python plugins as ZIPs with plugin.json. "
                    + "Install and enable plugins through Turboism Manage Plugins and confirm the pending or hot-reload state. "
                    + "Submit packages at " + PLUGIN_SUBMIT_URL
                    + " after preflight and ask for user confirmation before uploading. "
                    + "Calibrate motion to neutral proportions and visible attachments. Verify endpoint travel, physics and atlas layout. "
                    + "Use turboism.render.interpolation when available to inspect between-key occlusion and confirm parameter restoration. "
                    + "Keep private reference identifiers out of reusable guidance. "
                    + "When modeling from a PSD, import clipping masks and review ArtMesh blending before meshing. "
                    + "Use MULTIPLY for shadows and ADD for luminous highlights such as lower iris reflections. "
                    + "Preserve intentional artwork and manual settings. "
                    + "Consult https://turboism.dev or https://docs.live2d.com/en/cubism-editor-manual/top/ as needed. "
                    + "If the request has no clear subject in the conversation or attachments, ask what the user means.";
    private static final String TARGET_SDK_HEADER = "Target Cubism SDK constraint";
    private static final String USER_INSTRUCTIONS_HEADER = "\n\nUser-configured initial instructions:\n";

    private final AcpChatController controller;

    AcpSessionOperations(final AcpChatController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    void newSessionNow() {
        try {
            final AcpClient active = controller.client.get();
            final McpHttpConnection connection = controller.mcpConnection;
            if (active == null || controller.prompting) return;
            controller.ui(() -> controller.view.showSessionCreating(true));
            if (controller.history != null) {
                controller.historyCoordinator.openConversation(null, false);
                return;
            }
            try {
                activateSession(active.newSession(
                        controller.context.paths().stateDir(), connection, AcpChatController.REQUEST_TIMEOUT));
                final AcpSession created = controller.session;
                controller.checkpoints.clearActiveCheckpoints();
                controller.ui(() -> {
                    controller.view.clearTranscript();
                    controller.view.showConfigOptions(controller.enrichedConfigOptions(created.configOptions()));
                    controller.view.showSessions(
                            List.of(new AcpSessionSummary(
                                    created.sessionId(), Instant.now().toString())),
                            created.sessionId(),
                            created.durableSessionsAvailable());
                });
                refreshSessionsNow();
            } catch (AcpException failure) {
                if (failure.authRequired()) {
                    controller.connection.authRequired(active);
                    return;
                }
                controller.context.logger().error("ACP session creation failed", failure);
                controller.ui(() -> controller.view.showSessionFailure("status.session-new-failed"));
            }
        } finally {
            controller.ui(() -> controller.view.showSessionCreating(false));
        }
    }

    void selectSessionNow(final String sessionId) {
        selectSessionNow(sessionId, false);
    }

    void reloadSession() {
        final AcpClient source;
        final String sessionId;
        final long generation;
        synchronized (controller.stateLock) {
            source = controller.client.get();
            if (source == null || controller.session == null || controller.prompting) return;
            sessionId = controller.session.sessionId();
            generation = controller.sessionGeneration;
        }
        controller.submit(() -> {
            if (controller.streamDispatch.activeGeneration(source, sessionId, generation)) {
                selectSessionNow(sessionId, true);
            }
        });
    }

    void selectSessionNow(final String sessionId, final boolean reload) {
        if (controller.prompting) return;
        if (controller.history != null) {
            if (!reload && !controller.history.contains(sessionId)) {
                controller.ui(() -> controller.view.showSessionFailure("status.session-load-failed"));
                return;
            }
            controller.historyCoordinator.openConversation(reload ? controller.history.id() : sessionId, reload);
            return;
        }
        final AcpClient active = controller.client.get();
        final McpHttpConnection connection = controller.mcpConnection;
        final AcpSession current = controller.session;
        if (active == null
                || current == null
                || controller.prompting
                || (!reload && current.sessionId().equals(sessionId))) {
            return;
        }
        if (controller.launchSpec != null) {
            try {
                if (!reload
                        && sessionIndex().sessions().stream()
                                .noneMatch(owned -> owned.sessionId().equals(sessionId))) {
                    controller.ui(() -> controller.view.showSessionFailure("status.session-load-failed"));
                    return;
                }
            } catch (IOException failure) {
                controller.context.logger().error("Could not read local session ownership", failure);
                controller.ui(() -> controller.view.showSessionFailure("status.session-load-failed"));
                return;
            }
        }
        if (current.capabilities().loadSession()) {
            final AcpStreamDispatch.LoadTransaction load =
                    controller.streamDispatch.beginLoadTransaction(active, sessionId);
            try {
                final AcpSession loaded = active.loadSession(
                        sessionId,
                        controller.context.paths().stateDir(),
                        connection,
                        AcpChatController.REQUEST_TIMEOUT);
                if (!controller.streamDispatch.completeLoadTransaction(load, loaded, () -> {
                    if (!reload || load.hasTranscript()) controller.view.clearTranscript();
                    controller.view.showConfigOptions(controller.enrichedConfigOptions(loaded.configOptions()));
                })) {
                    return;
                }
                refreshSessionsNow();
            } catch (AcpException | RuntimeException failure) {
                if (!controller.streamDispatch.discardCurrentLoadTransaction(load)) return;
                controller.context.logger().error("ACP session selection failed", failure);
                controller.ui(() -> controller.view.showSessionFailure("status.session-load-failed"));
            }
            return;
        }
        if (!current.capabilities().resumeSession()) return;
        final AcpStreamDispatch.LoadTransaction load =
                controller.streamDispatch.beginLoadTransaction(active, sessionId);
        try {
            final AcpSession restored = active.resumeSession(
                    sessionId, controller.context.paths().stateDir(), connection, AcpChatController.REQUEST_TIMEOUT);
            if (!controller.streamDispatch.completeLoadTransaction(load, restored, () -> {
                if (!reload || load.hasTranscript()) controller.view.clearTranscript();
                controller.view.showConfigOptions(controller.enrichedConfigOptions(restored.configOptions()));
            })) {
                return;
            }
            refreshSessionsNow();
        } catch (AcpException | RuntimeException failure) {
            if (!controller.streamDispatch.discardCurrentLoadTransaction(load)) return;
            controller.context.logger().error("ACP session resume failed", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.session-load-failed"));
        }
    }

    void deleteSessionNow(final String sessionId) {
        if (controller.prompting || sessionId == null || sessionId.isBlank()) return;
        if (controller.history != null) {
            if (!controller.history.contains(sessionId)) return;
            final boolean wasActive = sessionId.equals(controller.history.id());
            final String remoteId = controller.history.nativeId(sessionId);
            deleteRemoteSession(remoteId, wasActive);
            forgetLocalIndexEntry(remoteId);
            try {
                controller.history.delete(sessionId);
            } catch (IOException | RuntimeException failure) {
                controller.historyCoordinator.historyFailure(failure);
                return;
            }
            if (wasActive) {
                controller.settings.clearSessionId();
                final var remaining = controller.history.sessions();
                if (!remaining.isEmpty()) {
                    final String nextId = remaining.get(0).sessionId();
                    controller.ui(() -> controller.view.showSessions(remaining, nextId, true));
                    controller.historyCoordinator.openConversation(nextId, false);
                    return;
                }
                controller.session = null;
                controller.checkpoints.clearActiveCheckpoints();
                controller.ui(() -> {
                    controller.view.clearTranscript();
                    controller.view.showSessions(remaining, null, true);
                });
                return;
            }
            refreshSessionsNow();
            return;
        }
        final AcpSession current = controller.session;
        final boolean wasActive = current != null && sessionId.equals(current.sessionId());
        deleteRemoteSession(sessionId, wasActive);
        forgetLocalIndexEntry(sessionId);
        if (wasActive) {
            controller.settings.clearSessionId();
            controller.session = null;
            if (controller.client.get() != null) {
                newSessionNow();
            } else {
                controller.checkpoints.clearActiveCheckpoints();
                controller.ui(controller.view::clearTranscript);
            }
            return;
        }
        refreshSessionsNow();
    }

    private void deleteRemoteSession(final String remoteId, final boolean isActiveSession) {
        if (remoteId == null || remoteId.isBlank()) return;
        final AcpClient active = controller.client.get();
        if (active == null) return;
        try {
            if (active.capabilities().deleteSession()) {
                active.deleteSession(remoteId, AcpChatController.REQUEST_TIMEOUT);
                return;
            }
            if (isActiveSession && active.capabilities().closeSession()) {
                active.closeSession(remoteId, AcpChatController.REQUEST_TIMEOUT);
            }
            if (isAntigravity(active) && controller.launchSpec != null) {
                deleteAntigravityConversation(controller.launchSpec, remoteId);
            }
        } catch (AcpException | IOException | RuntimeException failure) {
            controller
                    .context
                    .logger()
                    .warn("ACP remote session deletion failed for '" + remoteId + "': " + failure.getMessage());
        }
    }

    private boolean isAntigravity(final AcpClient active) {
        return ANTIGRAVITY_HARNESS_ID.equals(controller.activeHarnessId)
                || ANTIGRAVITY_AGENT_NAME.equalsIgnoreCase(active.agentInfo().name());
    }

    static boolean deleteAntigravityConversation(final AgentLaunchSpec spec, final String conversationId)
            throws IOException {
        if (spec == null || conversationId == null || !conversationId.matches(SAFE_SESSION_TOKEN)) return false;
        final List<String> argv = List.of(spec.executable(), "conversations", "clean", "--yes", conversationId);
        final AgentLaunchSpec cleanSpec = new AgentLaunchSpec(argv, spec.workingDirectory(), spec.environment());
        try (AcpProcessTransport process = AcpProcessTransport.start(cleanSpec)) {
            final int exitCode = process.awaitExit(TimeUnit.MILLISECONDS.toNanos(CLI_DELETE_TIMEOUT_MILLIS));
            return exitCode == 0;
        } catch (TimeoutException failure) {
            throw new IOException("Timed out while deleting Antigravity conversation", failure);
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while deleting Antigravity conversation", failure);
        }
    }

    private void forgetLocalIndexEntry(final String remoteId) {
        if (remoteId == null || remoteId.isBlank() || controller.launchSpec == null) return;
        try {
            sessionIndex().forget(remoteId);
        } catch (IOException | RuntimeException failure) {
            controller
                    .context
                    .logger()
                    .warn("Could not remove deleted session from local index: " + failure.getMessage());
        }
    }

    void renameSessionNow(final String sessionId, final String title) {
        if (controller.prompting || sessionId == null || sessionId.isBlank()) return;
        final String normalized = ConversationHistory.normalizeTitle(title);
        if (normalized.isEmpty()) return;
        if (controller.history != null) {
            if (!controller.history.contains(sessionId)) return;
            try {
                controller.history.rename(sessionId, normalized);
            } catch (IOException | RuntimeException failure) {
                controller.historyCoordinator.historyFailure(failure);
                return;
            }
            final String remoteId = controller.history.nativeId(sessionId);
            if (remoteId != null && !remoteId.isBlank() && controller.launchSpec != null) {
                try {
                    sessionIndex().rename(remoteId, normalized);
                } catch (IOException | RuntimeException failure) {
                    controller.context.logger().warn("Could not rename local index entry: " + failure.getMessage());
                }
            }
            refreshSessionsNow();
            return;
        }
        if (controller.launchSpec == null) return;
        try {
            if (sessionIndex().rename(sessionId, normalized)) {
                refreshSessionsNow();
            }
        } catch (IOException | RuntimeException failure) {
            controller.context.logger().error("Could not rename session in local index", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.history-failed"));
        }
    }

    void setSessionPinnedNow(final String sessionId, final boolean pinned) {
        if (controller.prompting || sessionId == null || sessionId.isBlank()) return;
        if (controller.history != null) {
            if (!controller.history.contains(sessionId)) return;
            try {
                controller.history.setPinned(sessionId, pinned);
            } catch (IOException | RuntimeException failure) {
                controller.historyCoordinator.historyFailure(failure);
                return;
            }
            final String remoteId = controller.history.nativeId(sessionId);
            if (remoteId != null && !remoteId.isBlank() && controller.launchSpec != null) {
                try {
                    sessionIndex().setPinned(remoteId, pinned);
                } catch (IOException | RuntimeException failure) {
                    controller
                            .context
                            .logger()
                            .warn("Could not update pinned flag in local index: " + failure.getMessage());
                }
            }
            refreshSessionsNow();
            return;
        }
        if (controller.launchSpec == null) return;
        try {
            if (sessionIndex().setPinned(sessionId, pinned)) {
                refreshSessionsNow();
            }
        } catch (IOException | RuntimeException failure) {
            controller.context.logger().error("Could not update pinned session in local index", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.history-failed"));
        }
    }

    void exportSessionMarkdownNow(
            final String sessionId, final java.util.function.Consumer<AcpMarkdownExporter.ExportedMarkdown> onReady) {
        if (controller.history == null) {
            controller.ui(() -> onReady.accept(null));
            return;
        }
        final String targetId = sessionId == null || sessionId.isBlank() ? controller.history.id() : sessionId;
        if (targetId == null || targetId.isBlank() || !controller.history.contains(targetId)) {
            controller.ui(() -> onReady.accept(null));
            return;
        }
        try {
            final List<ConversationHistory.Message> rows = controller.history.messages(targetId);
            if (rows.isEmpty()) {
                controller.ui(() -> onReady.accept(null));
                return;
            }
            final AcpSessionSummary summary = controller.history.summary(targetId);
            final List<AcpMarkdownExporter.Entry> entries = rows.stream()
                    .map(row -> new AcpMarkdownExporter.Entry(
                            row.role(),
                            row.agent(),
                            row.time(),
                            row.text(),
                            row.call(),
                            row.kind(),
                            row.status(),
                            row.checkpointSteps(),
                            row.checkpointLabels()))
                    .toList();
            final AcpMarkdownExporter.ExportedMarkdown exported = AcpMarkdownExporter.export(summary, entries);
            controller.ui(() -> onReady.accept(exported));
        } catch (IOException | RuntimeException failure) {
            controller.historyCoordinator.historyFailure(failure);
            controller.ui(() -> onReady.accept(null));
        }
    }

    void refreshSessionsNow() {
        if (controller.history != null && !controller.prompting) {
            final var sessions = controller.history.sessions();
            final var selected = controller.history.id();
            controller.ui(() -> controller.view.showSessions(sessions, selected, true));
            return;
        }
        final AcpClient active = controller.client.get();
        final AcpSession current = controller.session;
        if (active == null || current == null || controller.prompting) return;
        try {
            final List<AcpSessionSummary> owned = current.durableSessionsAvailable()
                    ? sessionIndex().sessions()
                    : List.of(new AcpSessionSummary(current.sessionId(), ""));
            final Map<String, AcpSessionSummary> remote = new LinkedHashMap<>();
            if (current.capabilities().listSessions()) {
                for (var summary : active.listSessions(AcpChatController.REQUEST_TIMEOUT)) {
                    remote.put(summary.sessionId(), summary);
                }
            }
            final List<AcpSessionSummary> visible = owned.stream()
                    .map(summary -> {
                        final AcpSessionSummary fromRemote = remote.get(summary.sessionId());
                        if (fromRemote == null) return summary;
                        return new AcpSessionSummary(
                                fromRemote.sessionId(),
                                fromRemote.title().isBlank() ? summary.title() : fromRemote.title(),
                                fromRemote.updatedAt().isBlank() ? summary.updatedAt() : fromRemote.updatedAt(),
                                fromRemote.model().isBlank() ? summary.model() : fromRemote.model(),
                                summary.pinned());
                    })
                    .toList();
            controller.ui(() ->
                    controller.view.showSessions(visible, current.sessionId(), current.durableSessionsAvailable()));
        } catch (AcpException | IOException failure) {
            controller.context.logger().error("ACP local session list failed", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.session-list-failed"));
        }
    }

    LocalSessionIndex sessionIndex() {
        final AgentLaunchSpec spec = controller.launchSpec;
        if (spec == null) throw new IllegalStateException("No harness connection");
        return new LocalSessionIndex(
                controller.context.paths().stateDir(),
                controller.activeHarnessId != null ? controller.activeHarnessId : controller.settings.agentId(),
                spec);
    }

    void rememberSession(final String id, final String title) {
        if (controller.launchSpec == null) return;
        try {
            final var index = sessionIndex();
            final var storedTitle = index.sessions().stream()
                    .filter(entry -> entry.sessionId().equals(id))
                    .map(AcpSessionSummary::title)
                    .findFirst();
            if (storedTitle.isPresent() && title.isBlank()) return;
            index.remember(id, storedTitle.orElse("").isBlank() ? title : "");
        } catch (IOException | RuntimeException failure) {
            controller.context.logger().error("Could not save local session index", failure);
        }
    }

    void activateSession(final AcpSession created) {
        controller.sessionApprovedTools.clear();
        controller.checkpoints.clearActiveCheckpoints();
        controller.initialPromptPending = true;
        controller.promptedTargetSdk = null;
        if (controller.history == null && created.durableSessionsAvailable()) {
            rememberSession(created.sessionId(), "");
        }
        synchronized (controller.stateLock) {
            controller.session = created.withConfigOptions(controller.enrichedConfigOptions(created.configOptions()));
            controller.sessionGeneration = controller.generationCounter;
            controller.activeConfigUpdate = null;
        }
        controller.streamDispatch.publishCommands(controller.client.get(), created.sessionId());
        if (created.durableSessionsAvailable()) {
            saveSessionIdSafely(created.sessionId());
        } else {
            saveSessionIdSafely(null);
        }
    }

    void saveSessionIdSafely(final String sessionId) {
        if (sessionId == null) controller.settings.clearSessionId();
        else controller.settings.writeSessionId(sessionId);
    }

    static String promptPrefix(final String initial) {
        return promptPrefix(initial, AcpTargetSdk.AUTO);
    }

    static String promptPrefix(final String initial, final AcpTargetSdk targetSdk) {
        return CONTEXT_SUFFIX_MARKER
                + TURN_CONTEXT.substring(AcpChatController.SYSTEM_BOUNDARY.length())
                + SESSION_GUIDANCE
                + "\n\n"
                + targetSdkGuidance(targetSdk)
                + (initial.isEmpty() ? "" : USER_INSTRUCTIONS_HEADER + initial);
    }

    private static String targetSdkGuidance(final AcpTargetSdk targetSdk) {
        return TARGET_SDK_HEADER + " (" + targetSdk.label() + "): " + targetSdk.promptGuidance();
    }

    static String stripPromptPrefix(final String text) {
        if (text == null) {
            return "";
        }
        final int suffixMarker = text.indexOf(CONTEXT_SUFFIX_MARKER);
        if (suffixMarker >= 0) {
            return text.substring(0, suffixMarker);
        }
        if (!text.startsWith(AcpChatController.SYSTEM_BOUNDARY) && !text.startsWith(LEGACY_PROMPT_BOUNDARY)) {
            return text;
        }
        final int marker = text.indexOf(USER_REQUEST_MARKER);
        return marker >= 0 ? text.substring(marker + USER_REQUEST_MARKER.length()) : text;
    }

    private String buildTurnEntityAndSelectionContext(final String text, final int remainingBudget) {
        final boolean includeSelection = controller.includeSelectionContext.getAsBoolean();
        final AcpSelectionContext selection =
                includeSelection ? controller.selectionContext.get() : AcpSelectionContext.EMPTY;
        final boolean needsEntities =
                (text != null && text.indexOf('@') >= 0) || (selection != null && selection.hasSelection());
        final AcpModelEntityIndex.ModelEntitySnapshot snapshot = needsEntities
                ? (controller.entityIndex.isDirty()
                        ? controller.entityIndex.snapshot(controller.context)
                        : controller.entityIndex.cachedSnapshot())
                : AcpModelEntityIndex.ModelEntitySnapshot.NO_MODEL;
        final List<AcpModelEntityIndex.ModelEntity> mentioned =
                AcpMentionSupport.extractMentionedEntities(text, snapshot);
        return AcpMentionSupport.formatTurnContextBlock(
                selection, includeSelection, mentioned, snapshot, remainingBudget);
    }

    private static String extractOneOffPrompt(final String text) {
        if (text == null) return null;
        final String stripped = text.strip();
        if (stripped.length() <= ONE_OFF_COMMAND.length()) return null;
        if (!stripped.regionMatches(true, 0, ONE_OFF_COMMAND, 0, ONE_OFF_COMMAND.length())) return null;
        if (!Character.isWhitespace(stripped.charAt(ONE_OFF_COMMAND.length()))) return null;
        final String body = stripped.substring(ONE_OFF_COMMAND.length()).strip();
        return body.isEmpty() ? null : body;
    }

    void promptNow(final String text, final List<AcpAttachment> attachments) {
        final AcpClient active = controller.client.get();
        if (active == null || controller.prompting) return;
        final String oneOffBody = extractOneOffPrompt(text);
        if (oneOffBody != null) {
            promptOneOffNow(active, oneOffBody, attachments);
            return;
        }
        if (controller.session == null) {
            if (controller.history != null) {
                controller.historyCoordinator.openConversation(null, false);
            } else {
                newSessionNow();
            }
        }
        final AcpSession current = controller.session;
        if (current == null) return;
        controller.syncTargetSdkFromEditor();
        final AcpTargetSdk targetSdk = controller.targetSdk();
        String contextSuffix =
                CONTEXT_SUFFIX_MARKER + TURN_CONTEXT.substring(AcpChatController.SYSTEM_BOUNDARY.length());
        if (controller.initialPromptPending) {
            contextSuffix =
                    promptPrefix(controller.settings.initialPrompt().orElse("").strip(), targetSdk);
        } else if (controller.promptedTargetSdk != targetSdk) {
            contextSuffix = CONTEXT_SUFFIX_MARKER
                    + TURN_CONTEXT.substring(AcpChatController.SYSTEM_BOUNDARY.length())
                    + targetSdkGuidance(targetSdk);
        }
        String handoff = "";
        if (controller.history != null) {
            handoff = controller.history.handoff();
            if (!handoff.isEmpty()) {
                contextSuffix = contextSuffix + handoff;
            }
        }
        final boolean command = AcpSlashCommandSupport.matches(text, active.commands(current.sessionId()));
        if (command) {
            contextSuffix = "";
        } else {
            final int remainingBudget = AcpChatController.MAX_PROMPT_CHARS - text.length() - contextSuffix.length();
            if (remainingBudget > 0) {
                final String dynamicContext = buildTurnEntityAndSelectionContext(text, remainingBudget);
                if (!dynamicContext.isEmpty()) {
                    contextSuffix = contextSuffix + dynamicContext;
                }
            }
        }
        if (text.length() > AcpChatController.MAX_PROMPT_CHARS - contextSuffix.length()) {
            controller.context.logger().warn("ACP text limit exceeded; prompt was not sent");
            controller.ui(() -> controller.view.showSessionFailure("status.prompt-failed"));
            return;
        }
        final long outputBefore = controller.receivedOutput.get();
        final HistorySnapshot baseline = controller.checkpoints.captureHistorySnapshotSafely();
        final CompletableFuture<String> prompt;
        if (controller.history != null) {
            synchronized (controller.stateLock) {
                controller.recording = new AcpHistoryCoordinator.HistoryTurn(controller.history.agent());
            }
        }
        try {
            prompt = active.prompt(
                    current.sessionId(),
                    text + contextSuffix,
                    attachments,
                    controller.permissionMode == AcpChatController.PermissionMode.AUTO);
        } catch (RuntimeException failure) {
            controller.historyCoordinator.finishRecording(false);
            controller.context.logger().error("ACP prompt failed before dispatch", failure);
            controller.ui(() ->
                    controller.view.showSessionFailure("status.prompt-failed", AcpClient.failureDetails(failure)));
            return;
        }
        if (controller.history != null) {
            final var submitted = new ArrayList<ConversationHistory.Message>();
            if (!text.isBlank()) {
                submitted.add(
                        ConversationHistory.Message.text(ConversationHistory.USER, controller.history.agent(), text));
            }
            for (var item : attachments) {
                final String role =
                        submitted.isEmpty() ? ConversationHistory.USER_ATTACHMENT : ConversationHistory.ATTACHMENT;
                submitted.add(ConversationHistory.Message.text(role, controller.history.agent(), item.name()));
            }
            try {
                controller.history.append(submitted, false);
            } catch (IOException | RuntimeException failure) {
                controller.historyCoordinator.historyFailure(failure);
            }
            if (!handoff.isEmpty() && !command) {
                try {
                    controller.history.markHandedOff();
                } catch (IOException | RuntimeException failure) {
                    controller.historyCoordinator.historyFailure(failure);
                }
            }
        } else {
            final String normalized = text.strip().replaceAll("\\s+", " ");
            rememberSession(current.sessionId(), normalized.substring(0, Math.min(80, normalized.length())));
        }
        controller.prompting = true;
        controller.checkpoints.publishTurnCheckpointStates(controller.checkpoints.historyProvider(), baseline);
        controller.ui(() -> {
            controller.view.appendUser(text);
            for (AcpAttachment attachment : attachments) controller.view.appendAttachment(attachment, true);
            controller.view.showPrompting();
        });
        prompt.whenComplete((stopReason, failure) -> controller.submit(() -> {
            if (controller.client.get() != active) return;
            controller.streamDispatch.flushThoughtSplitter(active, current.sessionId());
            controller.streamDispatch.resetThoughtSplitter();
            final CubismHistory cubismHistory = controller.checkpoints.historyProvider();
            final HistorySnapshot after = controller.checkpoints.captureHistorySnapshotSafely();
            final TurnCheckpoint checkpoint =
                    TurnCheckpoint.capture(cubismHistory, baseline, after).orElse(null);
            final List<TurnCheckpointState> evictedStates;
            if (checkpoint != null) {
                synchronized (controller.stateLock) {
                    if (controller.recording != null) {
                        controller.recording.recordCheckpoint(
                                checkpoint.stepCount(), checkpoint.labelsSummary(TurnCheckpoint.MAX_SUMMARY_LABELS));
                    }
                    evictedStates = checkpoint.hasStableEntryIds()
                            ? controller.checkpoints.registerActiveCheckpointLocked(checkpoint)
                            : List.of();
                }
            } else {
                evictedStates = List.of();
            }
            controller.historyCoordinator.finishRecording(failure == null);
            controller.prompting = false;
            final TurnCheckpointState checkpointState =
                    checkpoint == null ? null : checkpoint.evaluate(cubismHistory, after, false);
            if (failure != null) {
                controller.context.logger().error("ACP prompt failed", unwrap(failure));
                controller.ui(() -> {
                    controller.view.showSessionFailure(
                            "status.prompt-failed", AcpClient.failureDetails(unwrap(failure)));
                    if (checkpointState != null) {
                        controller.view.showTurnCheckpoint(checkpointState);
                    }
                    if (!evictedStates.isEmpty()) {
                        controller.view.updateTurnCheckpoints(evictedStates);
                    }
                });
                controller.checkpoints.publishTurnCheckpointStates(cubismHistory, after);
                return;
            }
            if (!command) {
                controller.initialPromptPending = false;
                controller.promptedTargetSdk = targetSdk;
            }
            if (!command && "end_turn".equals(stopReason) && controller.receivedOutput.get() == outputBefore) {
                controller
                        .context
                        .logger()
                        .warn("ACP agent returned end_turn without text, thought, image, or tool output");
                controller.ui(() -> {
                    controller.view.showSessionFailure("status.prompt-empty-response");
                    if (checkpointState != null) {
                        controller.view.showTurnCheckpoint(checkpointState);
                    }
                    if (!evictedStates.isEmpty()) {
                        controller.view.updateTurnCheckpoints(evictedStates);
                    }
                });
            } else {
                controller.ui(() -> {
                    controller.view.showPromptComplete(stopReason);
                    if (checkpointState != null) {
                        controller.view.showTurnCheckpoint(checkpointState);
                    }
                    if (!evictedStates.isEmpty()) {
                        controller.view.updateTurnCheckpoints(evictedStates);
                    }
                });
                refreshSessionsNow();
            }
            controller.checkpoints.publishTurnCheckpointStates(cubismHistory, after);
        }));
    }

    private void promptOneOffNow(
            final AcpClient active, final String oneOffText, final List<AcpAttachment> attachments) {
        controller.syncTargetSdkFromEditor();
        final AcpTargetSdk targetSdk = controller.targetSdk();
        final String contextSuffix =
                promptPrefix(controller.settings.initialPrompt().orElse("").strip(), targetSdk);
        if (oneOffText.length() > AcpChatController.MAX_PROMPT_CHARS - contextSuffix.length()) {
            controller.context.logger().warn("ACP one-off text limit exceeded; prompt was not sent");
            controller.ui(() -> controller.view.showSessionFailure("status.prompt-failed"));
            return;
        }
        final AcpSession tempSession;
        try {
            tempSession = active.newSession(
                    controller.context.paths().stateDir(), controller.mcpConnection, AcpChatController.REQUEST_TIMEOUT);
        } catch (AcpException failure) {
            if (failure.authRequired()) {
                controller.connection.authRequired(active);
                return;
            }
            controller.context.logger().error("ACP one-off session creation failed", failure);
            controller.ui(() -> controller.view.showSessionFailure("status.session-new-failed"));
            return;
        }
        final String tempSessionId = tempSession.sessionId();
        final long outputBefore = controller.receivedOutput.get();
        final HistorySnapshot baseline = controller.checkpoints.captureHistorySnapshotSafely();
        synchronized (controller.stateLock) {
            controller.ephemeralSessionId = tempSessionId;
        }
        final CompletableFuture<String> prompt;
        try {
            prompt = active.prompt(
                    tempSessionId,
                    oneOffText + contextSuffix,
                    attachments,
                    controller.permissionMode == AcpChatController.PermissionMode.AUTO);
        } catch (RuntimeException failure) {
            synchronized (controller.stateLock) {
                if (tempSessionId.equals(controller.ephemeralSessionId)) controller.ephemeralSessionId = null;
            }
            deleteRemoteSession(tempSessionId, true);
            controller.context.logger().error("ACP one-off prompt failed before dispatch", failure);
            controller.ui(() ->
                    controller.view.showSessionFailure("status.prompt-failed", AcpClient.failureDetails(failure)));
            return;
        }
        controller.prompting = true;
        controller.checkpoints.publishTurnCheckpointStates(controller.checkpoints.historyProvider(), baseline);
        final String displayLabel = ONE_OFF_COMMAND + " " + oneOffText;
        controller.ui(() -> {
            controller.view.appendUser(displayLabel);
            for (AcpAttachment attachment : attachments) controller.view.appendAttachment(attachment, true);
            controller.view.showPrompting();
        });
        prompt.whenComplete((stopReason, failure) -> controller.submit(() -> {
            if (controller.client.get() != active) return;
            synchronized (controller.stateLock) {
                if (tempSessionId.equals(controller.ephemeralSessionId)) controller.ephemeralSessionId = null;
            }
            deleteRemoteSession(tempSessionId, true);
            final CubismHistory cubismHistory = controller.checkpoints.historyProvider();
            final HistorySnapshot after = controller.checkpoints.captureHistorySnapshotSafely();
            final TurnCheckpoint checkpoint =
                    TurnCheckpoint.capture(cubismHistory, baseline, after).orElse(null);
            final List<TurnCheckpointState> evictedStates;
            if (checkpoint != null) {
                synchronized (controller.stateLock) {
                    evictedStates = checkpoint.hasStableEntryIds()
                            ? controller.checkpoints.registerActiveCheckpointLocked(checkpoint)
                            : List.of();
                }
            } else {
                evictedStates = List.of();
            }
            controller.prompting = false;
            final TurnCheckpointState checkpointState =
                    checkpoint == null ? null : checkpoint.evaluate(cubismHistory, after, false);
            if (failure != null) {
                controller.context.logger().error("ACP one-off prompt failed", unwrap(failure));
                controller.ui(() -> {
                    controller.view.showSessionFailure(
                            "status.prompt-failed", AcpClient.failureDetails(unwrap(failure)));
                    if (checkpointState != null) controller.view.showTurnCheckpoint(checkpointState);
                    if (!evictedStates.isEmpty()) controller.view.updateTurnCheckpoints(evictedStates);
                });
                controller.checkpoints.publishTurnCheckpointStates(cubismHistory, after);
                return;
            }
            if ("end_turn".equals(stopReason) && controller.receivedOutput.get() == outputBefore) {
                controller.ui(() -> {
                    controller.view.showSessionFailure("status.prompt-empty-response");
                    if (checkpointState != null) controller.view.showTurnCheckpoint(checkpointState);
                    if (!evictedStates.isEmpty()) controller.view.updateTurnCheckpoints(evictedStates);
                });
            } else {
                controller.ui(() -> {
                    controller.view.showPromptComplete(stopReason);
                    if (checkpointState != null) controller.view.showTurnCheckpoint(checkpointState);
                    if (!evictedStates.isEmpty()) controller.view.updateTurnCheckpoints(evictedStates);
                });
            }
            controller.checkpoints.publishTurnCheckpointStates(cubismHistory, after);
        }));
    }

    void cancelNow() {
        final AcpClient active = controller.client.get();
        final String targetSessionId = controller.ephemeralSessionId != null
                ? controller.ephemeralSessionId
                : (controller.session == null ? null : controller.session.sessionId());
        if (active != null && targetSessionId != null && controller.prompting) {
            active.cancel(targetSessionId);
        }
    }

    // Runs asynchronously so mid-turn config changes never block cancel or prompt completion.
    @SuppressWarnings("ReferenceEquality")
    void setConfigNow(final String id, final String value) {
        final AcpClient active = controller.client.get();
        final AcpSession current;
        final long expectedGeneration;
        synchronized (controller.stateLock) {
            current = controller.session;
            expectedGeneration = controller.sessionGeneration;
            if (active == null
                    || current == null
                    || controller.loadTransaction != null
                    || controller.activeConfigUpdate != null) {
                return;
            }
        }
        final boolean persistCustomModel = isUnlistedModelSelection(current.option(id), value);
        controller.ui(() -> controller.view.showConfigUpdating(id));
        final AcpClient.PendingConfigUpdate update;
        try {
            update = active.setConfigOption(current.sessionId(), id, value);
        } catch (RuntimeException failure) {
            controller.context.logger().error("ACP configuration update failed before dispatch", failure);
            controller.ui(() ->
                    controller.view.showConfigFailure(id, controller.enrichedConfigOptions(current.configOptions())));
            return;
        }
        synchronized (controller.stateLock) {
            if (controller.client.get() != active
                    || controller.session == null
                    || controller.sessionGeneration != expectedGeneration) {
                active.abandon(update.request());
                return;
            }
            controller.activeConfigUpdate = update.request();
        }
        update.result()
                .orTimeout(AcpChatController.REQUEST_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                .whenComplete((options, failure) -> controller.submit(() -> {
                    final AcpSession latest;
                    synchronized (controller.stateLock) {
                        if (controller.activeConfigUpdate == update.request()) controller.activeConfigUpdate = null;
                        latest = controller.session;
                        if (controller.client.get() != active
                                || latest == null
                                || controller.sessionGeneration != expectedGeneration
                                || !latest.sessionId().equals(current.sessionId())) {
                            return;
                        }
                        if (failure == null) {
                            if (persistCustomModel) {
                                final String agentId = controller.activeHarnessId != null
                                        ? controller.activeHarnessId
                                        : controller.settings.agentId();
                                controller.settings.addCustomModel(
                                        agentId, CustomModelOptionMerger.displayModelId(value));
                            }
                            controller.session = latest.withConfigOptions(controller.enrichedConfigOptions(options));
                        }
                    }
                    if (failure == null) {
                        controller.ui(
                                () -> controller.view.showConfigOptions(controller.enrichedConfigOptions(options)));
                        return;
                    }
                    final Throwable cause = unwrap(failure);
                    if (cause instanceof TimeoutException) {
                        active.abandon(update.request());
                        controller.context.logger().error("ACP configuration update timed out", cause);
                    } else {
                        controller.context.logger().error("ACP configuration update failed", cause);
                    }
                    final String detail = AcpClient.failureDetails(cause);
                    controller.ui(() -> controller.view.showConfigFailure(
                            id, controller.enrichedConfigOptions(latest.configOptions()), detail));
                }));
    }

    private static boolean isUnlistedModelSelection(final AcpConfigOption option, final String value) {
        if (!CustomModelOptionMerger.isModelOption(option) || value == null || value.isBlank()) return false;
        return option.choices().stream().noneMatch(choice -> choice.value().equals(value));
    }

    private static Throwable unwrap(final Throwable failure) {
        return failure instanceof CompletionException || failure instanceof ExecutionException
                ? Objects.requireNonNullElse(failure.getCause(), failure)
                : failure;
    }
}
