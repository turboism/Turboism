package dev.turboism.plugin.acp.protocol;

import static dev.turboism.plugin.acp.protocol.NativeAgentTransport.*;

import dev.turboism.plugin.acp.support.NativeCustomModelDiscovery;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/** Provider-specific operations behind the existing normalized conversation boundary. */
abstract class NativeAgentProvider implements AutoCloseable {
    final NativeAgentTransport host;
    volatile NativeJsonlConnection connection;
    private CompletableFuture<String> activePrompt;
    private boolean requiresReconnection;
    volatile boolean cancelled;
    static final String MODEL_OPTION = "model";
    private static final String INVALID_MODEL_ID = "Invalid native model ID";
    private static final String CHOICE_VALUE = "value";
    private static final String CHOICE_NAME = "name";
    private static final String CHOICE_DESCRIPTION = "description";
    final Object configLock = new Object();
    final Map<String, String> selected = new LinkedHashMap<>();
    final Map<String, List<Map<String, String>>> choices = new LinkedHashMap<>();

    NativeAgentProvider(final NativeAgentTransport host) {
        this.host = host;
    }

    abstract void start(Map<String, Object> params) throws Exception;

    abstract CompletableFuture<String> prompt(List<Object> blocks) throws Exception;

    abstract void cancel() throws Exception;

    void configure(final String id, final String value) throws Exception {
        synchronized (configLock) {
            final List<Map<String, String>> options = choices.getOrDefault(id, List.of());
            final boolean known = options.stream().anyMatch(option -> Objects.equals(option.get("value"), value));
            if (!known) {
                if (!MODEL_OPTION.equals(id)) throw new IOException("Unknown native agent option");
                requireCustomModelId(value);
                final ArrayList<Map<String, String>> updated = new ArrayList<>(options);
                updated.add(Map.of("value", value, "name", value, "description", value));
                choices.put(id, List.copyOf(updated));
            }
            selected.put(id, value);
        }
    }

    static String requireCustomModelId(final String value) throws IOException {
        if (!NativeCustomModelDiscovery.isValidModelId(value)) throw new IOException(INVALID_MODEL_ID);
        return value;
    }

    final Map<String, String> modelEnvironment() {
        final LinkedHashMap<String, String> environment = new LinkedHashMap<>();
        try {
            environment.putAll(System.getenv());
        } catch (SecurityException denied) {
            // Launch overrides remain readable when process environment access is denied.
        }
        environment.putAll(host.launch().environment());
        return environment;
    }

    final Path modelHomeDirectory() {
        final String home = System.getProperty("user.home", "");
        if (home.isBlank()) return null;
        try {
            return Path.of(home);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    final synchronized CompletableFuture<String> beginPrompt() throws IOException {
        if (requiresReconnection)
            throw new IOException("Native request outcome is uncertain; reconnect and reconcile host operations");
        if (activePrompt != null && !activePrompt.isDone()) throw new IOException("A native prompt is already running");
        cancelled = false;
        activePrompt = new CompletableFuture<>();
        return activePrompt;
    }

    final synchronized CompletableFuture<String> runningPrompt() {
        return activePrompt != null && !activePrompt.isDone() ? activePrompt : null;
    }

    final synchronized boolean ownsPrompt(final CompletableFuture<String> expected) {
        return expected != null && activePrompt == expected && !expected.isDone();
    }

    final synchronized void uncertainPrompt(
            final CompletableFuture<String> expected, final String operation, final Throwable failure) {
        if (!ownsPrompt(expected)) return;
        requiresReconnection = true;
        expected.completeExceptionally(
                new IOException(operation + " failed; reconnect and reconcile host operations", failure));
        if (connection != null) connection.close();
    }

    final synchronized void complete(final String reason) {
        if (activePrompt != null) activePrompt.complete(reason);
    }

    final synchronized void failed(final Throwable failure) {
        if (activePrompt != null) activePrompt.completeExceptionally(failure);
    }

    private static final String COMMAND_NAME = "name";
    private static final String COMMAND_DESCRIPTION = "description";
    private static final String COMMAND_INPUT = "input";
    private static final String COMMAND_INPUT_HINT = "hint";
    private static final String COMMAND_INPUT_HINT_ALT = "inputHint";
    private static final String AVAILABLE_COMMANDS = "availableCommands";
    private static final String SESSION_UPDATE = "sessionUpdate";
    private static final String COMMANDS_UPDATE = "available_commands_update";
    static final String COMMANDS = "commands";
    private static final String INTERNAL_READY = "turboism-mcp-ready";

    final void publishCommands(final Object catalog) {
        if (!(catalog instanceof List<?> entries)) return;
        final List<Map<String, Object>> commands = new ArrayList<>();
        for (final Object item : entries) {
            if (item instanceof String name) {
                if (!name.isBlank() && !INTERNAL_READY.equals(name)) {
                    commands.add(Map.of(COMMAND_NAME, name));
                }
            } else if (item instanceof Map<?, ?>) {
                final var raw = object(item);
                final String name = text(raw.get(COMMAND_NAME));
                if (name.isBlank() || INTERNAL_READY.equals(name)) continue;
                final var entry = new LinkedHashMap<String, Object>();
                entry.put(COMMAND_NAME, name);
                final String description = text(raw.get(COMMAND_DESCRIPTION));
                if (!description.isBlank()) entry.put(COMMAND_DESCRIPTION, description);
                final Object inputObj = raw.get(COMMAND_INPUT);
                String hint = "";
                if (inputObj instanceof Map<?, ?>) {
                    hint = text(object(inputObj).get(COMMAND_INPUT_HINT));
                } else if (raw.get(COMMAND_INPUT_HINT_ALT) instanceof String altHint) {
                    hint = altHint;
                }
                if (!hint.isBlank()) entry.put(COMMAND_INPUT, Map.of(COMMAND_INPUT_HINT, hint));
                commands.add(entry);
            }
        }
        host.update(Map.of(SESSION_UPDATE, COMMANDS_UPDATE, AVAILABLE_COMMANDS, commands));
    }

    final List<Map<String, Object>> configOptions() {
        final List<Map<String, Object>> options = new ArrayList<>();
        synchronized (configLock) {
            choices.forEach((id, values) -> {
                if (!values.isEmpty() && selected.containsKey(id))
                    options.add(Map.of(
                            "id",
                            id,
                            "name",
                            id.equals(NativeCodexProvider.PERSISTENT_OPTION)
                                    ? "Persistent"
                                    : id.equals("model")
                                            ? "Model"
                                            : id.equals("permissions") ? "Permissions" : "Thinking",
                            "type",
                            "select",
                            "category",
                            id.equals("model") ? "model" : id.equals("permissions") ? "permission" : "thought_level",
                            "currentValue",
                            selected.get(id),
                            "options",
                            List.copyOf(values)));
            });
        }
        return options;
    }

    final Path writeMcpConfig(final Map<String, Object> params, final boolean codex) throws IOException {
        final Map<String, Object> servers = mcpServers(params, codex);
        final Path path = host.directory().resolve("mcp.json");
        Files.writeString(path, dev.turboism.sdk.json.Json.stringify(Map.of("mcpServers", servers)));
        return path;
    }

    static Map<String, Object> mcpServers(final Map<String, Object> params, final boolean codex) {
        final Map<String, Object> servers = new LinkedHashMap<>();
        for (Object raw : list(params.get("mcpServers"))) {
            final var server = object(raw);
            final var config = new LinkedHashMap<String, Object>();
            if (server.containsKey("command")) {
                config.put("command", server.get("command"));
                config.put("args", list(server.get("args")));
                final var environment = new LinkedHashMap<String, Object>();
                for (Object pair : list(server.get("env"))) {
                    final var entry = object(pair);
                    environment.put(text(entry.get("name")), text(entry.get("value")));
                }
                config.put("env", environment);
                if (!codex) config.put("type", "stdio");
            } else {
                config.put("url", server.get("url"));
                if (!codex) config.put("type", "http");
            }
            servers.put(text(server.get("name")), config);
        }
        return servers;
    }

    final void tool(final String id, final String title, final String status, final Object input, final Object result) {
        final var update = new LinkedHashMap<String, Object>();
        update.put("sessionUpdate", "tool_call");
        update.put("toolCallId", id);
        update.put("title", title);
        update.put("kind", "other");
        update.put("status", status);
        if (input != null) update.put("rawInput", input);
        if (result != null) {
            update.put("content", NativeToolContent.from(result));
        }
        host.update(update);
    }

    final void toolUpdate(final String id, final String status, final Object result) {
        final var update = new LinkedHashMap<String, Object>();
        update.put("sessionUpdate", "tool_call_update");
        update.put("toolCallId", id);
        update.put("status", status);
        if (result != null) {
            update.put("content", NativeToolContent.from(result));
        }
        host.update(update);
    }

    static Map<String, Object> checked(final Map<String, Object> response) {
        if (response.containsKey("error"))
            throw new java.util.concurrent.CompletionException(new IOException(
                    response.get("error") instanceof String string
                            ? string
                            : text(object(response.get("error")).get("message"))));
        if (Boolean.FALSE.equals(response.get("success")))
            throw new java.util.concurrent.CompletionException(new IOException(text(response.get("error"))));
        return response;
    }

    static String promptText(final List<Object> blocks) {
        final StringBuilder result = new StringBuilder();
        for (Object raw : blocks) {
            final var block = object(raw);
            if ("text".equals(block.get("type"))) result.append(text(block.get("text")));
            else if ("resource".equals(block.get("type"))) {
                final var resource = object(block.get("resource"));
                result.append("\n\nAttached file: ")
                        .append(text(resource.get("uri")))
                        .append('\n');
                if (resource.containsKey("text")) result.append(text(resource.get("text")));
                else if (text(resource.get("mimeType")).startsWith("text/"))
                    result.append(new String(
                            java.util.Base64.getDecoder().decode(text(resource.get("blob"))),
                            java.nio.charset.StandardCharsets.UTF_8));
                else
                    throw new IllegalArgumentException(
                            "This native provider supports text files and images; other attachment types are unavailable");
            } else if ("resource_link".equals(block.get("type")))
                result.append("\n\nAttached file: ").append(text(block.get("uri")));
        }
        return result.toString();
    }

    @Override
    public void close() {
        failed(new IOException("Native session closed"));
        if (connection != null) connection.close();
    }
}
