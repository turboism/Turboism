package dev.turboism.plugin.acp.protocol;

import static dev.turboism.plugin.acp.protocol.AcpPayloadCodec.*;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.sdk.json.Json;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Dispatches incoming {@code session/update} notifications from an ACP agent to {@link AcpListener}
 * and maintains the bounded per-session slash-command catalog.
 */
final class AcpSessionUpdateDispatcher {

    private static final int COMMAND_SESSION_LIMIT = 32;

    private final AcpClient client;
    private final AcpListener listener;
    private final Map<String, List<AcpSlashCommandSupport.CommandDescriptor>> commandCatalogs = new LinkedHashMap<>();

    AcpSessionUpdateDispatcher(final AcpClient client, final AcpListener listener) {
        this.client = Objects.requireNonNull(client, "client");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    List<String> commands(final String sessionId) {
        return AcpSlashCommandSupport.names(commandDescriptors(sessionId));
    }

    List<AcpSlashCommandSupport.CommandDescriptor> commandDescriptors(final String sessionId) {
        synchronized (commandCatalogs) {
            return commandCatalogs.getOrDefault(sessionId, List.of());
        }
    }

    void dispatch(final String method, final Map<String, Object> params) {
        if (!"session/update".equals(method)) return;
        final String sessionId = safeSessionId(params.get("sessionId"));
        if (sessionId == null) return;
        final Map<String, Object> update = objectOrEmpty(params.get("update"));
        final String kind = string(update.get("sessionUpdate"));
        if ("user_message_chunk".equals(kind)) {
            final Map<String, Object> content = objectOrEmpty(update.get("content"));
            final String text = string(content.get("text"));
            if (text != null) {
                listener.userText(client, sessionId, redactedUi(text, MAX_UI_CONTENT_CHARS));
            }
            dispatchImage(sessionId, content, null, true);
        } else if ("agent_message_chunk".equals(kind)) {
            final Map<String, Object> content = objectOrEmpty(update.get("content"));
            final String text = string(content.get("text"));
            if (text != null) {
                listener.agentText(client, sessionId, redactedUi(text, MAX_UI_CONTENT_CHARS));
            }
            dispatchImage(sessionId, content);
        } else if ("agent_thought_chunk".equals(kind)) {
            final Map<String, Object> content = objectOrEmpty(update.get("content"));
            final String text = string(content.get("text"));
            if (text != null) {
                listener.agentThought(client, sessionId, redactedUi(text, MAX_UI_CONTENT_CHARS));
            }
        } else if ("tool_call".equals(kind)) {
            listener.toolCall(
                    client,
                    sessionId,
                    toolCallKey(update.get("toolCallId")),
                    redactedUi(display(update.get("title")), MAX_UI_METADATA_CHARS),
                    redactedUi(display(update.get("kind")), MAX_UI_METADATA_CHARS),
                    redactedUi(display(update.get("status")), MAX_UI_METADATA_CHARS));
            dispatchToolInput(sessionId, update);
            final List<?> contents = toolContents(update);
            dispatchToolImages(sessionId, toolCallKey(update.get("toolCallId")), contents);
            final String content = contentText(contents);
            if (!content.isEmpty()) {
                listener.toolCallUpdate(
                        client,
                        sessionId,
                        toolCallKey(update.get("toolCallId")),
                        redactedUi(display(update.get("status")), MAX_UI_METADATA_CHARS),
                        redactedUi(content, MAX_UI_CONTENT_CHARS));
            }
        } else if ("tool_call_update".equals(kind)) {
            final List<?> contents = toolContents(update);
            listener.toolCallUpdate(
                    client,
                    sessionId,
                    toolCallKey(update.get("toolCallId")),
                    redactedUi(display(update.get("status")), MAX_UI_METADATA_CHARS),
                    redactedUi(contentText(contents), MAX_UI_CONTENT_CHARS));
            dispatchToolInput(sessionId, update);
            dispatchToolImages(sessionId, toolCallKey(update.get("toolCallId")), contents);
        } else if ("config_option_update".equals(kind)) {
            listener.configOptions(client, sessionId, configOptions(update.get("configOptions")));
        } else if ("available_commands_update".equals(kind)) {
            final var commands = AcpSlashCommandSupport.parseRawDescriptors(
                    update.get("availableCommands"), text -> redactedUi(text, MAX_UI_METADATA_CHARS));
            synchronized (commandCatalogs) {
                commandCatalogs.put(sessionId, commands);
                if (commandCatalogs.size() > COMMAND_SESSION_LIMIT) {
                    commandCatalogs.remove(commandCatalogs.keySet().iterator().next());
                }
            }
            listener.availableCommandDescriptors(client, sessionId, commands);
        } else if ("plan".equals(kind)) {
            listener.plan(client, sessionId, AcpPlanTracker.parseRawEntries(update.get("entries")));
        } else if ("usage_update".equals(kind)) {
            final Object outputTokens = update.get("outputTokens");
            if (outputTokens instanceof Number number && number.longValue() > 0L) {
                listener.usage(client, sessionId, number.longValue());
            }
        }
    }

    private static List<?> toolContents(final Map<String, Object> update) {
        final List<?> contents = list(update.get("content"));
        // ACP content is the adapter's canonical projection. Never merge raw images into it:
        // rawOutput can describe the same image or an older/unrelated representation.
        if (!contents.isEmpty() || update.get("rawOutput") == null) return contents;
        // Some ACP adapters emit only the original result. Reuse the native typed conversion
        // so MCP images/resources stay binary and unsupported audio is not dumped as text.
        return NativeToolContent.from(update.get("rawOutput"));
    }

    private void dispatchToolImages(final String sessionId, final String toolId, final Object contents) {
        var blocks = list(contents);
        for (int index = 0; index < blocks.size(); index++) {
            var content = objectOrEmpty(objectOrEmpty(blocks.get(index)).get("content"));
            if (!"image".equals(content.get("type")) && !"resource".equals(content.get("type"))) continue;
            dispatchImage(
                    sessionId,
                    content,
                    redactedUi(AcpToolImageLabel.label(toolId, blocks, index, AcpPayloadCodec::redact), 1024));
        }
    }

    private void dispatchImage(final String sessionId, final Map<String, Object> content) {
        dispatchImage(sessionId, content, null, false);
    }

    private void dispatchImage(final String sessionId, final Map<String, Object> content, final String label) {
        dispatchImage(sessionId, content, label, false);
    }

    private void dispatchImage(
            final String sessionId, final Map<String, Object> content, final String label, final boolean user) {
        final Map<String, Object> image =
                "resource".equals(content.get("type")) ? objectOrEmpty(content.get("resource")) : content;
        final String mime = string(image.get("mimeType"));
        final String data = string(image.get(image == content ? "data" : "blob"));
        if (mime == null || !mime.startsWith("image/") || data == null) return;
        try {
            var attachment = AcpAttachment.receivedImage(mime, data);
            if (label != null) {
                attachment = new AcpAttachment(
                        label, attachment.mimeType(), attachment.uri(), attachment.data(), attachment.byteSize());
            }
            if (user) listener.userImage(client, sessionId, attachment);
            else listener.agentImage(client, sessionId, attachment);
        } catch (IllegalArgumentException failure) {
            if (!user) listener.agentText(client, sessionId, "[Image unavailable: " + failure.getMessage() + "]");
        }
    }

    private void dispatchToolInput(final String sessionId, final Map<String, Object> update) {
        final Object input = update.get("rawInput");
        if (input == null) return;
        String details = null;
        if (input instanceof Map<?, ?> map) {
            for (String key : List.of("command", "cmd", "script")) {
                if (map.get(key) instanceof String command) {
                    details = command;
                    break;
                }
            }
        }
        if (details == null) {
            if (input instanceof Map<?, ?>) details = Json.stringify(objectOrEmpty(input));
            else if (input instanceof List<?> items) details = Json.stringify(items);
            else details = String.valueOf(input);
        }
        listener.toolInput(
                client, sessionId, toolCallKey(update.get("toolCallId")), redactedUi(details, MAX_UI_CONTENT_CHARS));
    }
}
