package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpException;
import dev.turboism.plugin.acp.protocol.AcpSession;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Coordinates local conversation history persistence, binding, switching, and turn recording. */
final class AcpHistoryCoordinator {

    private static final String HISTORY_FAILURE = "status.history-failed";

    private final AcpChatController controller;

    AcpHistoryCoordinator(final AcpChatController controller) {
        this.controller = Objects.requireNonNull(controller, "controller");
    }

    void loadHistory() {
        if (controller.history != null) return;
        try {
            controller.history =
                    new ConversationHistory(controller.context.paths().stateDir(), this::historyFailure);
            if (!controller.history.sessions().isEmpty()) showLocalConversation(false);
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
        }
    }

    void historyFailure(final Exception failure) {
        controller.context.logger().error("ACP could not read or save conversation history", failure);
        controller.ui(() -> controller.view.showSessionFailure(HISTORY_FAILURE));
    }

    void showLocalConversation(final boolean animate) {
        final var rows = controller.history.messages();
        final var sessions = controller.history.sessions();
        final var selected = controller.history.id();
        controller.checkpoints.clearActiveCheckpoints();
        controller.ui(() -> {
            controller.view.clearTranscript();
            controller.view.showHistory(rows, null);
            controller.view.showSessions(sessions, selected, true);
            if (animate) controller.view.animateSessionSwitch();
        });
    }

    void showCreated(final AcpClient connected, final AcpSession created) {
        final var rows = bindHistory(created, false, List.of());
        final String label = controller.history == null ? null : controller.history.agent();
        controller.checkpoints.clearActiveCheckpoints();
        controller.ui(() -> {
            if (label != null) controller.view.clearTranscript();
            controller.view.showConnected(
                    connected.agentInfo(),
                    controller.enrichedConfigOptions(created.configOptions()),
                    created.durableSessionsAvailable(),
                    created.mcpAttachment());
            if (label != null) controller.view.showHistory(rows, label);
        });
    }

    List<ConversationHistory.Message> bindHistory(
            final AcpSession current, final boolean restored, final List<AcpStreamDispatch.ReplayEvent> replay) {
        if (controller.history == null) return List.of();
        try {
            controller.history.bind(current, restored, controller.connection.modelName());
            if (restored && controller.history.messages().isEmpty() && !replay.isEmpty()) {
                final var imported = new HistoryTurn(controller.history.agent());
                for (var event : replay) imported.accept(event);
                controller.history.append(imported.finish(), true);
            }
            final String switchedFrom = controller.pendingSwitchFrom;
            controller.pendingSwitchFrom = null;
            if (switchedFrom != null) {
                try {
                    controller.history.recordSwitch(switchedFrom, controller.history.agent());
                } catch (IOException | RuntimeException failure) {
                    // The marker is cosmetic: a failed write must not detach the conversation.
                    historyFailure(failure);
                }
            }
            controller.boundAgentLabel = controller.history.agent();
            return controller.history.messages();
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
            controller.history = null;
            return List.of();
        }
    }

    void openConversation(final String id, final boolean reload) {
        final String previous = controller.history.id();
        if (!reload && Objects.equals(previous, id) && id != null) return;
        controller.checkpoints.clearActiveCheckpoints();
        final AcpClient active = controller.client.get();
        final AcpSession before = controller.session;
        boolean previewing = false;
        try {
            controller.history.select(id);
            if (active == null) {
                controller.history.rememberSelection();
                showLocalConversation(true);
                return;
            }
            previewing = !reload
                    && id != null
                    && before != null
                    && !controller.history.messages().isEmpty();
            if (previewing) {
                final String agent = controller.history.agent();
                controller.ui(() -> controller.view.showConnecting(agent));
                showLocalConversation(false);
            }
            controller.connection.establishSession(active, controller.mcpConnection, controller.history.nativeId());
            if (!reload) controller.ui(controller.view::animateSessionSwitch);
        } catch (IOException | AcpException | RuntimeException failure) {
            controller.context.logger().error("ACP conversation switch failed", failure);
            try {
                if (controller.history != null && Objects.equals(before, controller.session)) {
                    controller.history.select(previous);
                    if (previewing) {
                        controller.ui(() -> controller.view.showConnected(
                                active.agentInfo(),
                                controller.enrichedConfigOptions(before.configOptions()),
                                before.durableSessionsAvailable(),
                                before.mcpAttachment()));
                        showLocalConversation(false);
                    }
                }
            } catch (IOException | RuntimeException restoreFailure) {
                controller.history = null;
                historyFailure(restoreFailure);
            }
            controller.ui(() -> controller.view.showSessionFailure("status.session-load-failed"));
            controller.sessionOperations.refreshSessionsNow();
        }
    }

    void finishRecording(final boolean complete) {
        final HistoryTurn turn;
        synchronized (controller.stateLock) {
            turn = controller.recording;
            controller.recording = null;
        }
        if (controller.history == null || turn == null) return;
        try {
            controller.history.append(turn.finish(), complete);
        } catch (IOException | RuntimeException failure) {
            historyFailure(failure);
        }
    }

    /** A turn buffers stream fragments so disk writes never block the ACP reader. */
    static final class HistoryTurn {
        private final String agent;
        private final String namespace = UUID.randomUUID().toString();
        private final List<ConversationHistory.Message> rows = new ArrayList<>();
        private final StringBuilder reply = new StringBuilder();
        private int checkpointSteps;
        private String checkpointLabels = "";

        HistoryTurn(final String agent) {
            this.agent = agent;
        }

        void recordCheckpoint(final int steps, final String labels) {
            if (steps <= 0) return;
            checkpointSteps = steps;
            checkpointLabels = Objects.requireNonNullElse(labels, "");
        }

        void accept(final AcpStreamDispatch.ReplayEvent event) {
            if (event instanceof AcpStreamDispatch.AgentTextEvent output) {
                reply.append(output.text());
                return;
            }
            if (event instanceof AcpStreamDispatch.AgentThoughtEvent
                    || event instanceof AcpStreamDispatch.ToolInputEvent
                    || event instanceof AcpStreamDispatch.PlanEvent
                    || event instanceof AcpStreamDispatch.UsageEvent) {
                return;
            }
            flushReply();
            if (event instanceof AcpStreamDispatch.UserTextEvent user) {
                rows.add(ConversationHistory.Message.text(
                        ConversationHistory.USER, agent, AcpChatController.stripPromptPrefix(user.text())));
            } else if (event instanceof AcpStreamDispatch.ToolCallEvent tool) {
                rows.add(new ConversationHistory.Message(
                        ConversationHistory.TOOL,
                        agent,
                        Instant.now().toString(),
                        tool.title(),
                        namespace + tool.toolCallId(),
                        tool.kind(),
                        tool.status()));
            } else if (event instanceof AcpStreamDispatch.ToolCallUpdateEvent result) {
                rows.add(new ConversationHistory.Message(
                        ConversationHistory.UPDATE,
                        agent,
                        Instant.now().toString(),
                        result.content(),
                        namespace + result.toolCallId(),
                        "",
                        result.status()));
            } else if (event instanceof AcpStreamDispatch.ImageEvent image) {
                final String name = image.image().name();
                final String key = AcpToolImageLabel.toolId(name);
                rows.add(new ConversationHistory.Message(
                        ConversationHistory.ATTACHMENT,
                        agent,
                        Instant.now().toString(),
                        name,
                        key.isEmpty() ? "" : namespace + key,
                        "",
                        ""));
            } else if (event instanceof AcpStreamDispatch.UserImageEvent image) {
                final String previous =
                        rows.isEmpty() ? "" : rows.get(rows.size() - 1).role();
                final boolean grouped = ConversationHistory.USER.equals(previous)
                        || ConversationHistory.ATTACHMENT.equals(previous)
                        || ConversationHistory.USER_ATTACHMENT.equals(previous);
                rows.add(ConversationHistory.Message.text(
                        grouped ? ConversationHistory.ATTACHMENT : ConversationHistory.USER_ATTACHMENT,
                        agent,
                        image.image().name()));
            }
        }

        private void flushReply() {
            if (reply.isEmpty()) return;
            rows.add(ConversationHistory.Message.text(ConversationHistory.ASSISTANT, agent, reply.toString()));
            reply.setLength(0);
        }

        List<ConversationHistory.Message> finish() {
            flushReply();
            if (checkpointSteps > 0) {
                boolean attached = false;
                for (int index = rows.size() - 1; index >= 0; index--) {
                    final ConversationHistory.Message row = rows.get(index);
                    if (ConversationHistory.ASSISTANT.equals(row.role())) {
                        rows.set(index, row.withCheckpointSummary(checkpointSteps, checkpointLabels));
                        attached = true;
                        break;
                    }
                }
                if (!attached) {
                    rows.add(ConversationHistory.Message.checkpoint(agent, checkpointSteps, checkpointLabels));
                }
            }
            return rows;
        }
    }
}
