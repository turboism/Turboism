package dev.turboism.plugin.acp.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AgentAvailability;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpAuthMethod;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** UI contract kept independent from Swing so controller behavior remains testable. */
public interface AcpChatView {

    /**
     * Handles show connecting.
     *
     * @param agentLabel the agent label
     */
    void showConnecting(String agentLabel);

    /**
     * Handles show connected.
     *
     * @param agentInfo the agent info
     * @param options the options
     * @param durableSessionsAvailable the durable sessions available
     * @param mcpAttachment the mcp attachment
     */
    void showConnected(
            AcpClient.AcpAgentInfo agentInfo,
            List<AcpConfigOption> options,
            boolean durableSessionsAvailable,
            AcpClient.McpAttachment mcpAttachment);

    /**
     * The agent refused session creation until one advertised authentication method completes.
     *
     * @param methods the methods
     */
    void showAuthRequired(List<AcpAuthMethod> methods);

    /**
     * Handles show config options.
     *
     * @param options the options
     */
    void showConfigOptions(List<AcpConfigOption> options);

    /**
     * Handles show commands.
     *
     * @param commands the commands
     * @param nativeCodex the native codex
     */
    default void showCommands(List<String> commands, boolean nativeCodex) {}

    /**
     * Handles show structured slash command descriptors.
     *
     * @param commands the structured command descriptors
     * @param nativeCodex the native codex
     */
    default void showCommandDescriptors(
            final List<AcpSlashCommandSupport.CommandDescriptor> commands, final boolean nativeCodex) {
        showCommands(
                commands.stream()
                        .map(AcpSlashCommandSupport.CommandDescriptor::name)
                        .toList(),
                nativeCodex);
    }

    /**
     * Handles show config updating.
     *
     * @param optionId the option id
     */
    default void showConfigUpdating(final String optionId) {}

    /**
     * Handles show config failure.
     *
     * @param optionId the option id
     * @param confirmedOptions the confirmed options
     */
    default void showConfigFailure(final String optionId, final List<AcpConfigOption> confirmedOptions) {
        showConfigOptions(confirmedOptions);
        showSessionFailure("status.config-failed");
    }

    /**
     * Handles show config failure with optional redacted agent error detail.
     *
     * @param optionId the option id
     * @param confirmedOptions the confirmed options
     * @param detail optional agent error detail
     */
    default void showConfigFailure(
            final String optionId, final List<AcpConfigOption> confirmedOptions, final String detail) {
        showConfigFailure(optionId, confirmedOptions);
    }

    /**
     * Handles show sessions.
     *
     * @param sessions the sessions
     * @param activeSessionId the active session id
     * @param durableSessionsAvailable the durable sessions available
     */
    void showSessions(List<AcpSessionSummary> sessions, String activeSessionId, boolean durableSessionsAvailable);

    /**
     * Detection results keyed by agent id; the value is the executable path or empty.
     *
     * @param detectedPaths the detected paths
     */
    default void showDetectedAgents(final Map<String, String> detectedPaths) {}

    /**
     * Handles show detection results.
     *
     * @param results the results
     */
    default void showDetectionResults(final Map<String, AgentAvailability.Detection> results) {}

    /**
     * Returns whether the user has unpersisted selection edits in the UI.
     *
     * @return the result
     */
    default boolean isUserSelectionDirty() {
        return false;
    }

    /**
     * Notifies the view that an agent has been automatically selected by detection.
     *
     * @param agentId the agent id
     */
    default void showAgentSelected(final String agentId) {}

    /** Handles clear transcript. */
    void clearTranscript();

    /**
     * Handles show history.
     *
     * @param rows the rows
     * @param agent the agent
     */
    default void showHistory(List<ConversationHistory.Message> rows, String agent) {}

    /** Handles animate session switch. */
    default void animateSessionSwitch() {}

    /**
     * Handles show session creating.
     *
     * @param creating the creating
     */
    default void showSessionCreating(final boolean creating) {}

    /** Handles show prompting. */
    void showPrompting();

    /**
     * Handles show prompt complete.
     *
     * @param stopReason the stop reason
     */
    void showPromptComplete(String stopReason);

    /**
     * Handles show failure.
     *
     * @param localizationKey the localization key
     */
    void showFailure(String localizationKey);

    /**
     * Handles show session failure.
     *
     * @param localizationKey the localization key
     */
    void showSessionFailure(String localizationKey);

    /**
     * Handles show session failure.
     *
     * @param localizationKey the localization key
     * @param details the details
     */
    default void showSessionFailure(final String localizationKey, final String details) {
        showSessionFailure(localizationKey);
    }

    /** Handles show settings saved. */
    void showSettingsSaved();

    /** Handles show disconnected. */
    default void showDisconnected() {}

    /**
     * Handles append user.
     *
     * @param text the text
     */
    void appendUser(String text);

    /**
     * Handles append agent.
     *
     * @param text the text
     */
    void appendAgent(String text);

    /**
     * Handles append attachment.
     *
     * @param attachment the attachment
     * @param user the user
     */
    default void appendAttachment(final AcpAttachment attachment, final boolean user) {}

    /**
     * Handles append thinking.
     *
     * @param text the text
     */
    default void appendThinking(final String text) {}

    /**
     * Handles append tool.
     *
     * @param toolCallId the tool call id
     * @param title the title
     * @param kind the kind
     * @param status the status
     */
    void appendTool(String toolCallId, String title, String kind, String status);

    /**
     * Handles update tool.
     *
     * @param toolCallId the tool call id
     * @param status the status
     * @param content the content
     */
    void updateTool(String toolCallId, String status, String content);

    /**
     * Handles update tool input.
     *
     * @param toolCallId the tool call id
     * @param input the input
     */
    default void updateToolInput(final String toolCallId, final String input) {}

    /**
     * Handles show plan.
     *
     * @param items the items
     */
    default void showPlan(final List<AcpPlanTracker.Item> items) {}

    /**
     * Handles record usage tokens.
     *
     * @param outputTokens the output tokens
     */
    default void recordUsageTokens(final long outputTokens) {}

    /**
     * Handles on permission wait changed.
     *
     * @param waiting the waiting
     */
    default void onPermissionWaitChanged(final boolean waiting) {}

    /**
     * Handles show permission mode.
     *
     * @param mode the mode
     */
    default void showPermissionMode(final AcpChatController.PermissionMode mode) {}

    /**
     * Handles show target sdk.
     *
     * @param sdk the sdk
     */
    default void showTargetSdk(final AcpTargetSdk sdk) {}

    /**
     * Handles show target sdk.
     *
     * @param sdk the sdk
     * @param availableChoices the available choices
     */
    default void showTargetSdk(final AcpTargetSdk sdk, final List<AcpTargetSdk> availableChoices) {
        showTargetSdk(sdk);
    }

    /**
     * Handles request permission.
     *
     * @param request the request
     * @return the result
     */
    AcpListener.PermissionDecision requestPermission(AcpListener.PermissionRequest request);

    /**
     * Handles request question.
     *
     * @param request the request
     * @return the result
     */
    default AcpQuestion.Response requestQuestion(final AcpQuestion.Request request) {
        return AcpQuestion.Response.CANCELLED;
    }

    /**
     * Requests explicit user confirmation before launching an unapproved or externally modified
     * custom agent command. Defaults to {@code false} (fail-closed).
     *
     * @param command the custom agent command line awaiting user confirmation
     * @return {@code true} if the user approves launching the command
     */
    default boolean confirmCustomCommand(final String command) {
        return false;
    }

    /**
     * Attaches a newly captured turn checkpoint summary and action link to the latest turn.
     *
     * @param checkpoint the captured turn checkpoint state
     */
    default void showTurnCheckpoint(final TurnCheckpointState checkpoint) {}

    /**
     * Refreshes the displayed state of all active in-memory turn checkpoints.
     *
     * @param checkpoints the updated active checkpoint states
     */
    default void updateTurnCheckpoints(final List<TurnCheckpointState> checkpoints) {}

    /**
     * Reports a checkpoint rollback/redo outcome or failure to the user.
     *
     * @param localizationKey the i18n message key to display
     * @param error {@code true} if reporting an error, {@code false} for informational feedback
     */
    default void showCheckpointFeedback(final String localizationKey, final boolean error) {}

    /**
     * Requests confirmation before rolling back a turn when newer manual edits will also be
     * undone. Defaults to {@code false} (fail-closed).
     *
     * @param checkpoint the checkpoint awaiting rollback confirmation
     * @return {@code true} if the user confirms rolling back subsequent edits
     */
    default boolean confirmCheckpointRollback(final TurnCheckpointState checkpoint) {
        return false;
    }

    /**
     * Requests asynchronous confirmation before rolling back a turn when newer manual edits
     * will also be undone, avoiding blocking the controller's serial executor.
     *
     * @param checkpoint the checkpoint awaiting rollback confirmation
     * @param onResult callback invoked with the user's confirmation choice
     */
    default void confirmCheckpointRollbackAsync(
            final TurnCheckpointState checkpoint, final Consumer<Boolean> onResult) {
        onResult.accept(confirmCheckpointRollback(checkpoint));
    }
}
