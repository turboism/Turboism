package dev.turboism.plugin.mcp.transport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Typed, duplicate-free owner of MCP tool definitions and invocation handlers. */
public final class McpToolRegistry {

    private final List<McpRegisteredTool> registrations;
    private final List<Map<String, Object>> definitions;
    private final Map<String, McpRegisteredTool> byName;

    /**
     * Creates a new {@code McpToolRegistry} instance.
     *
     * @param registrations the registrations
     */
    public McpToolRegistry(final List<McpRegisteredTool> registrations) {
        Objects.requireNonNull(registrations, "registrations");
        final ArrayList<McpRegisteredTool> ordered = new ArrayList<>(registrations.size());
        final ArrayList<Map<String, Object>> projected = new ArrayList<>(registrations.size());
        final LinkedHashMap<String, McpRegisteredTool> indexed = new LinkedHashMap<>();
        for (McpRegisteredTool registration : registrations) {
            final McpRegisteredTool checked = Objects.requireNonNull(registration, "registration");
            if (indexed.putIfAbsent(checked.name(), checked) != null) {
                throw new IllegalArgumentException("Duplicate MCP tool: " + checked.name());
            }
            ordered.add(checked);
            projected.add(checked.publicDefinition());
        }
        this.registrations = List.copyOf(ordered);
        this.definitions = List.copyOf(projected);
        this.byName = Collections.unmodifiableMap(indexed);
    }

    /**
     * Handles registrations.
     *
     * @return the result
     */
    public List<McpRegisteredTool> registrations() {
        return registrations;
    }

    /**
     * Handles definitions.
     *
     * @return the result
     */
    public List<Map<String, Object>> definitions() {
        return definitions;
    }

    /**
     * Handles registration.
     *
     * @param name the name
     * @return the result
     */
    public McpRegisteredTool registration(final String name) {
        final McpRegisteredTool registration = byName.get(name);
        if (registration == null) {
            throw new IllegalArgumentException("Unknown MCP tool: " + name);
        }
        return registration;
    }

    /**
     * Handles call.
     *
     * @param name the name
     * @param arguments the arguments
     * @return the result
     */
    public Map<String, Object> call(final String name, final Map<String, Object> arguments) {
        return registration(name).invokePublic(Objects.requireNonNull(arguments, "arguments"));
    }

    /**
     * Handles call raw.
     *
     * @param name the name
     * @param arguments the arguments
     * @return the result
     */
    public Map<String, Object> callRaw(final String name, final Map<String, Object> arguments) {
        final McpRegisteredTool registration = registration(name);
        if (!registration.transactionEligible()) {
            throw new IllegalArgumentException("MCP tool is not transaction-eligible: " + name);
        }
        return registration.invokeRaw(Objects.requireNonNull(arguments, "arguments"));
    }
}
