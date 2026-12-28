package dev.turboism.plugin.mcp.transport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Typed, duplicate-free owner of MCP tool definitions and invocation handlers. */
public final class McpToolRegistry {

    private final List<McpRegisteredTool> registrations;
    private final List<Map<String, Object>> definitions;
    private final Map<String, McpRegisteredTool> byName;
    private final Map<String, List<McpRegisteredTool>> byDomain;
    private final Map<McpCapabilityScope, List<McpRegisteredTool>> byScope;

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
        final LinkedHashMap<String, ArrayList<McpRegisteredTool>> groupedByDomain = new LinkedHashMap<>();
        final EnumMap<McpCapabilityScope, ArrayList<McpRegisteredTool>> groupedByScope =
                new EnumMap<>(McpCapabilityScope.class);
        for (final McpCapabilityScope scope : McpCapabilityScope.values()) {
            groupedByScope.put(scope, new ArrayList<>());
        }
        for (McpRegisteredTool registration : registrations) {
            final McpRegisteredTool checked = Objects.requireNonNull(registration, "registration");
            if (indexed.putIfAbsent(checked.name(), checked) != null) {
                throw new IllegalArgumentException("Duplicate MCP tool: " + checked.name());
            }
            ordered.add(checked);
            projected.add(checked.publicDefinition());
            groupedByDomain
                    .computeIfAbsent(checked.domain(), ignored -> new ArrayList<>())
                    .add(checked);
            for (final McpCapabilityScope scope : checked.capabilityScopes()) {
                groupedByScope.get(scope).add(checked);
            }
        }
        this.registrations = List.copyOf(ordered);
        this.definitions = List.copyOf(projected);
        this.byName = Collections.unmodifiableMap(indexed);
        final LinkedHashMap<String, List<McpRegisteredTool>> frozenDomains = new LinkedHashMap<>();
        for (final Map.Entry<String, ArrayList<McpRegisteredTool>> entry : groupedByDomain.entrySet()) {
            frozenDomains.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.byDomain = Collections.unmodifiableMap(frozenDomains);
        final EnumMap<McpCapabilityScope, List<McpRegisteredTool>> frozenScopes =
                new EnumMap<>(McpCapabilityScope.class);
        for (final Map.Entry<McpCapabilityScope, ArrayList<McpRegisteredTool>> entry : groupedByScope.entrySet()) {
            frozenScopes.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        this.byScope = Collections.unmodifiableMap(frozenScopes);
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
     * Returns the immutable ordered set of tool domain prefixes present in this registry.
     *
     * @return the registered domain names
     */
    public Set<String> domains() {
        return byDomain.keySet();
    }

    /**
     * Returns the registered tools belonging to {@code domain}, or an empty list when absent.
     *
     * @param domain the domain name
     * @return immutable list of tools in that domain
     */
    public List<McpRegisteredTool> registrationsByDomain(final String domain) {
        Objects.requireNonNull(domain, "domain");
        return byDomain.getOrDefault(domain, List.of());
    }

    /**
     * Returns the registered tools matching {@code scope}.
     *
     * @param scope the capability scope
     * @return immutable list of tools matching {@code scope}
     */
    public List<McpRegisteredTool> registrationsForScope(final McpCapabilityScope scope) {
        return byScope.getOrDefault(Objects.requireNonNull(scope, "scope"), List.of());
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
