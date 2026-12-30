package dev.turboism.plugin.acp.protocol;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPermissionCancellation;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpQuestion;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import java.util.List;

/** Thread-safe callbacks from one identified ACP client to the plugin controller. */
public interface AcpListener {

    /**
     * Handles user text.
     *
     * @param source the source
     * @param sessionId the session id
     * @param text the text
     */
    default void userText(final AcpClient source, final String sessionId, final String text) {}

    /**
     * Handles user image.
     *
     * @param source the source
     * @param sessionId the session id
     * @param image the image
     */
    default void userImage(final AcpClient source, final String sessionId, final AcpAttachment image) {}

    /**
     * Handles agent text.
     *
     * @param source the source
     * @param sessionId the session id
     * @param text the text
     */
    default void agentText(final AcpClient source, final String sessionId, final String text) {}

    /**
     * Handles agent image.
     *
     * @param source the source
     * @param sessionId the session id
     * @param image the image
     */
    default void agentImage(final AcpClient source, final String sessionId, final AcpAttachment image) {}

    /**
     * Handles agent thought.
     *
     * @param source the source
     * @param sessionId the session id
     * @param text the text
     */
    default void agentThought(final AcpClient source, final String sessionId, final String text) {}

    /**
     * Handles tool call.
     *
     * @param source the source
     * @param sessionId the session id
     * @param toolCallId the tool call id
     * @param title the title
     * @param kind the kind
     * @param status the status
     */
    default void toolCall(
            final AcpClient source,
            final String sessionId,
            final String toolCallId,
            final String title,
            final String kind,
            final String status) {}

    /**
     * Handles tool call update.
     *
     * @param source the source
     * @param sessionId the session id
     * @param toolCallId the tool call id
     * @param status the status
     * @param content the content
     */
    default void toolCallUpdate(
            final AcpClient source,
            final String sessionId,
            final String toolCallId,
            final String status,
            final String content) {}

    /**
     * Bounded, credential-redacted input, supplied independently of tool output updates.
     *
     * @param source the source
     * @param sessionId the session id
     * @param toolCallId the tool call id
     * @param input the input
     */
    default void toolInput(
            final AcpClient source, final String sessionId, final String toolCallId, final String input) {}

    /**
     * Agent-pushed replacement of the session configuration catalog.
     *
     * @param source the source
     * @param sessionId the session id
     * @param options the options
     */
    default void configOptions(final AcpClient source, final String sessionId, final List<AcpConfigOption> options) {}

    /**
     * Agent-pushed list of slash commands available for the session.
     *
     * @param source the source
     * @param sessionId the session id
     * @param commands the commands
     */
    default void availableCommands(final AcpClient source, final String sessionId, final List<String> commands) {}

    /**
     * Agent-pushed list of structured slash command descriptors available for the session.
     *
     * @param source the source
     * @param sessionId the session id
     * @param commands the structured command descriptors
     */
    default void availableCommandDescriptors(
            final AcpClient source,
            final String sessionId,
            final List<AcpSlashCommandSupport.CommandDescriptor> commands) {
        availableCommands(
                source,
                sessionId,
                commands.stream()
                        .map(AcpSlashCommandSupport.CommandDescriptor::name)
                        .toList());
    }

    /**
     * Agent-pushed plan or todo checklist for the active session.
     *
     * @param source the source
     * @param sessionId the session id
     * @param entries the entries
     */
    default void plan(final AcpClient source, final String sessionId, final List<AcpPlanTracker.Item> entries) {}

    /**
     * Exact output token count reported by the agent for one model step or turn.
     *
     * @param source the source
     * @param sessionId the session id
     * @param outputTokens the output tokens
     */
    default void usage(final AcpClient source, final String sessionId, final long outputTokens) {}

    /**
     * Handles stderr.
     *
     * @param source the source
     * @param text the text
     */
    default void stderr(final AcpClient source, final String text) {}

    /**
     * Handles terminated.
     *
     * @param source the source
     * @param message the message
     */
    default void terminated(final AcpClient source, final String message) {}

    /**
     * Resolves an agent permission request. Implementations may block this dedicated reader
     * worker while presenting UI; closing or cancellation must return {@link
     * PermissionDecision#CANCELLED}.
     * @param source the source
     * @param sessionId the session id
     * @param request the request
     * @return the result
     */
    default PermissionDecision permission(
            final AcpClient source, final String sessionId, final PermissionRequest request) {
        return PermissionDecision.CANCELLED;
    }

    /**
     * Collects answers to a structured Q&amp;A request from the user. Implementations may block the
     * permission worker while presenting UI; closing or cancellation returns {@link
     * AcpQuestion.Response#cancelled()}.
     * @param source the source
     * @param sessionId the session id
     * @param request the request
     * @return the result
     */
    default AcpQuestion.Response question(
            final AcpClient source, final String sessionId, final AcpQuestion.Request request) {
        return AcpQuestion.Response.CANCELLED;
    }

    /** Cross-package type {@code PermissionDecision}. */
    enum PermissionDecision {
        /** Enum constant representing allow once. */
        ALLOW_ONCE,
        /** Enum constant representing allow always. */
        ALLOW_ALWAYS,
        /** Enum constant representing reject once. */
        REJECT_ONCE,
        /** Enum constant representing cancelled. */
        CANCELLED
    }

    /**
     * Detached permission prompt supplied by the agent.
     *
     * @param title human-readable operation label
     * @param kind ACP tool kind
     * @param toolCallId opaque tool-call correlation id
     * @param details bounded, bearer-redacted JSON arguments the user must review
     * @param options agent-advertised outcome ids mapped to the client's fixed decisions
     * @param cancellation local lifetime signal; does not represent host operation cancellation
     */
    record PermissionRequest(
            String title,
            String kind,
            String toolCallId,
            String details,
            AcpClient.PermissionOptionSet options,
            AcpPermissionCancellation cancellation) {
        /**
         * Creates a new {@code PermissionRequest} instance.
         *
         * @param title the title
         * @param kind the kind
         * @param toolCallId the tool call id
         * @param details the details
         * @param options the options
         */
        public PermissionRequest(
                String title, String kind, String toolCallId, String details, AcpClient.PermissionOptionSet options) {
            this(title, kind, toolCallId, details, options, new AcpPermissionCancellation());
        }
    }
}
