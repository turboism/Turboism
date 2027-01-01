package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Pure built-in catalog of native CLI providers and compatible ACP agents. */
public final class AgentProfileCatalog {

    /** Reserved agent profile id for user-configured custom commands. */
    public static final String CUSTOM_AGENT_ID = "custom";

    /** Classpath resource containing the built-in ACP agent profile definitions. */
    public static final String RESOURCE_PATH = "/META-INF/turboism/acp/agent-profiles.json";

    private static final List<AgentProfile> PROFILES = loadBundledProfiles();

    private AgentProfileCatalog() {}

    /**
     * Returns all built-in agent profiles in display priority order.
     *
     * @return immutable list of built-in agent profiles
     */
    public static List<AgentProfile> profiles() {
        return PROFILES;
    }

    /**
     * Returns all built-in default agent profiles in display priority order.
     *
     * @return immutable list of built-in agent profiles
     */
    public static List<AgentProfile> defaults() {
        return PROFILES;
    }

    /**
     * Looks up a built-in agent profile by id.
     *
     * @param id profile identifier
     * @return matching profile, if present
     */
    public static Optional<AgentProfile> profile(final String id) {
        return PROFILES.stream().filter(profile -> profile.id().equals(id)).findFirst();
    }

    /**
     * Returns the catalog default fallback agent id without performing background probes.
     *
     * @return default agent profile id
     */
    public static String defaultAgentId() {
        return PROFILES.get(0).id();
    }

    /**
     * Parses and validates a JSON agent profile catalog document.
     *
     * @param json UTF-8 JSON catalog document containing a {@code profiles} array
     * @return validated immutable list of agent profiles
     * @throws IllegalArgumentException when the JSON document or any profile entry is invalid
     */
    public static List<AgentProfile> parseProfiles(final String json) {
        final Map<String, ?> root = Json.parseObject(Objects.requireNonNull(json, "json"));
        final Object rawProfiles = root.get("profiles");
        if (!(rawProfiles instanceof List<?> entries) || entries.isEmpty()) {
            throw new IllegalArgumentException("agent-profiles.json must contain a non-empty 'profiles' array");
        }
        final List<AgentProfile> parsed = new ArrayList<>(entries.size());
        final Set<String> seenIds = new LinkedHashSet<>();
        for (Object entry : entries) {
            if (!(entry instanceof Map<?, ?> map)) {
                throw new IllegalArgumentException("Each profile entry must be a JSON object");
            }
            final AgentProfile profile = parseProfile(map);
            if (CUSTOM_AGENT_ID.equals(profile.id())) {
                throw new IllegalArgumentException("Profile id '" + CUSTOM_AGENT_ID + "' is reserved");
            }
            if (!seenIds.add(profile.id())) {
                throw new IllegalArgumentException("Duplicate agent profile id: " + profile.id());
            }
            parsed.add(profile);
        }
        return List.copyOf(parsed);
    }

    private static List<AgentProfile> loadBundledProfiles() {
        try (InputStream stream = AgentProfileCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                throw new IllegalStateException("Missing bundled ACP agent profile catalog: " + RESOURCE_PATH);
            }
            return parseProfiles(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            throw new IllegalStateException("Could not read bundled ACP agent profile catalog", failure);
        }
    }

    private static AgentProfile parseProfile(final Map<?, ?> map) {
        return new AgentProfile(
                requireString(map, "id"),
                requireString(map, "displayName"),
                requireStringList(map, "executableCandidates"),
                optionalStringList(map, "arguments"),
                optionalStringList(map, "loginArguments"),
                optionalCandidateMap(map, "candidateArguments"),
                optionalCandidateMap(map, "candidateLoginArguments"),
                optionalFallbackArguments(map, "fallbackArguments"),
                optionalStringMap(map, "environment"),
                optionalString(map, "installHint"),
                optionalString(map, "homepage"));
    }

    private static String requireString(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("Missing or non-string field '" + key + "'");
        }
        return text;
    }

    private static String optionalString(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (value == null) return "";
        if (!(value instanceof String text)) {
            throw new IllegalArgumentException("Field '" + key + "' must be a string");
        }
        return text;
    }

    private static List<String> requireStringList(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("Missing or non-array field '" + key + "'");
        }
        return toStringList(list, key);
    }

    private static List<String> optionalStringList(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (value == null) return List.of();
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("Field '" + key + "' must be an array");
        }
        return toStringList(list, key);
    }

    private static List<String> toStringList(final List<?> list, final String key) {
        final List<String> result = new ArrayList<>(list.size());
        for (Object item : list) {
            if (!(item instanceof String text)) {
                throw new IllegalArgumentException("Elements of '" + key + "' must be strings");
            }
            result.add(text);
        }
        return List.copyOf(result);
    }

    private static Map<String, List<String>> optionalCandidateMap(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (value == null) return Map.of();
        if (!(value instanceof Map<?, ?> entries)) {
            throw new IllegalArgumentException("Field '" + key + "' must be an object");
        }
        final Map<String, List<String>> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : entries.entrySet()) {
            if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof List<?> args)) {
                throw new IllegalArgumentException("Entries of '" + key + "' must map strings to string arrays");
            }
            result.put(name, toStringList(args, key + "." + name));
        }
        return Map.copyOf(result);
    }

    private static List<List<String>> optionalFallbackArguments(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (value == null) return List.of();
        if (!(value instanceof List<?> outer)) {
            throw new IllegalArgumentException("Field '" + key + "' must be an array of string arrays");
        }
        final List<List<String>> result = new ArrayList<>(outer.size());
        for (Object item : outer) {
            if (!(item instanceof List<?> inner)) {
                throw new IllegalArgumentException("Elements of '" + key + "' must be string arrays");
            }
            result.add(toStringList(inner, key));
        }
        return List.copyOf(result);
    }

    private static Map<String, String> optionalStringMap(final Map<?, ?> map, final String key) {
        final Object value = map.get(key);
        if (value == null) return Map.of();
        if (!(value instanceof Map<?, ?> entries)) {
            throw new IllegalArgumentException("Field '" + key + "' must be an object");
        }
        final Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : entries.entrySet()) {
            if (!(entry.getKey() instanceof String name) || !(entry.getValue() instanceof String text)) {
                throw new IllegalArgumentException("Entries of '" + key + "' must map strings to strings");
            }
            result.put(name, text);
        }
        return Map.copyOf(result);
    }
}
