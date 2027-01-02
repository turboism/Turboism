package dev.turboism.plugin.acp.support;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Static launch metadata for one known ACP agent.
 *
 * <p>A profile never stores credentials and never downloads anything; it describes executable
 * names to discover on the user's machine, the argv that puts the program into ACP mode, an
 * optional login subcommand for agents without protocol authentication, and where to get it.</p>
 */
public record AgentProfile(
        String id,
        String displayName,
        List<String> executableCandidates,
        List<String> arguments,
        List<String> loginArguments,
        Map<String, List<String>> candidateArguments,
        Map<String, List<String>> candidateLoginArguments,
        List<List<String>> fallbackArguments,
        Map<String, String> environment,
        String installHint,
        String homepage) {

    /**
     * Creates a new {@code AgentProfile} instance.
     *
     * @param id the id
     * @param displayName the display name
     * @param executableCandidates the executable candidates
     * @param arguments the arguments
     * @param loginArguments the login arguments
     * @param installHint the install hint
     * @param homepage the homepage
     */
    public AgentProfile(
            final String id,
            final String displayName,
            final List<String> executableCandidates,
            final List<String> arguments,
            final List<String> loginArguments,
            final String installHint,
            final String homepage) {
        this(
                id,
                displayName,
                executableCandidates,
                arguments,
                loginArguments,
                Map.of(),
                Map.of(),
                List.of(),
                Map.of(),
                installHint,
                homepage);
    }

    /**
     * Creates a new {@code AgentProfile} instance without fallback arguments or per-agent environment.
     *
     * @param id the id
     * @param displayName the display name
     * @param executableCandidates the executable candidates
     * @param arguments the arguments
     * @param loginArguments the login arguments
     * @param candidateArguments the candidate arguments
     * @param candidateLoginArguments the candidate login arguments
     * @param installHint the install hint
     * @param homepage the homepage
     */
    public AgentProfile(
            final String id,
            final String displayName,
            final List<String> executableCandidates,
            final List<String> arguments,
            final List<String> loginArguments,
            final Map<String, List<String>> candidateArguments,
            final Map<String, List<String>> candidateLoginArguments,
            final String installHint,
            final String homepage) {
        this(
                id,
                displayName,
                executableCandidates,
                arguments,
                loginArguments,
                candidateArguments,
                candidateLoginArguments,
                List.of(),
                Map.of(),
                installHint,
                homepage);
    }

    /**
     * Creates a new {@code AgentProfile} instance.
     *
     * @param id the id
     * @param displayName the display name
     * @param executableCandidates the executable candidates
     * @param arguments the arguments
     * @param loginArguments the login arguments
     * @param candidateArguments the candidate arguments
     * @param candidateLoginArguments the candidate login arguments
     * @param fallbackArguments ordered fallback ACP argument lists tried when primary arguments fail
     * @param environment default environment variables required to launch or probe the agent
     * @param installHint the install hint
     * @param homepage the homepage
     */
    public AgentProfile {
        id = requireText(id, "id");
        displayName = requireText(displayName, "displayName");
        executableCandidates = List.copyOf(Objects.requireNonNull(executableCandidates, "executableCandidates"));
        arguments = List.copyOf(Objects.requireNonNullElse(arguments, List.of()));
        loginArguments = List.copyOf(Objects.requireNonNullElse(loginArguments, List.of()));
        candidateArguments = copyCandidateMap(candidateArguments);
        candidateLoginArguments = copyCandidateMap(candidateLoginArguments);
        fallbackArguments = copyFallbackArguments(fallbackArguments);
        environment = copyEnvironment(environment);
        installHint = Objects.requireNonNullElse(installHint, "");
        homepage = Objects.requireNonNullElse(homepage, "");
        if (executableCandidates.isEmpty()) {
            throw new IllegalArgumentException("an agent profile needs at least one executable name");
        }
        executableCandidates.forEach(name -> requireText(name, "executable"));
    }

    /**
     * Resolves ACP launch arguments for the selected executable candidate.
     *
     * @param executable the executable
     * @return the result
     */
    public List<String> argumentsFor(final Path executable) {
        final String name = AgentProtocol.normalizedExecutableName(executable);
        return candidateArguments.getOrDefault(name, arguments);
    }

    /**
     * Returns all candidate ACP argument lists to try in order for the given executable:
     * the primary {@link #argumentsFor(Path)} followed by any configured {@link #fallbackArguments()}.
     *
     * @param executable the executable
     * @return ordered non-empty list of argument lists
     */
    public List<List<String>> argumentCandidatesFor(final Path executable) {
        final List<String> primary = argumentsFor(executable);
        if (fallbackArguments.isEmpty()) {
            return List.of(primary);
        }
        final java.util.ArrayList<List<String>> candidates = new java.util.ArrayList<>(1 + fallbackArguments.size());
        candidates.add(primary);
        for (List<String> fallback : fallbackArguments) {
            if (!fallback.equals(primary)) {
                candidates.add(fallback);
            }
        }
        return List.copyOf(candidates);
    }

    /**
     * Resolves interactive terminal login arguments for the selected executable candidate.
     *
     * @param executable the executable
     * @return the result
     */
    public List<String> loginArgumentsFor(final Path executable) {
        final String name = AgentProtocol.normalizedExecutableName(executable);
        return candidateLoginArguments.getOrDefault(name, loginArguments);
    }

    /**
     * Merges profile-declared environment defaults with inherited host environment and explicit overrides.
     *
     * <p>Inherited host variables take precedence over profile defaults so user-configured values are
     * preserved; explicit overrides (such as configured proxy settings) are applied on top.</p>
     *
     * @param inherited inherited host process environment
     * @param overrides explicit launch overrides
     * @return immutable map of environment variables to apply to the child process
     */
    public Map<String, String> resolveEnvironment(
            final Map<String, String> inherited, final Map<String, String> overrides) {
        return resolveEnvironment(inherited, overrides, AgentLocator.isWindows());
    }

    /**
     * Merges profile-declared environment defaults with inherited host environment and explicit overrides.
     *
     * @param inherited inherited host process environment
     * @param overrides explicit launch overrides
     * @param caseInsensitive whether inherited environment key matching is case-insensitive
     * @return immutable map of environment variables to apply to the child process
     */
    public Map<String, String> resolveEnvironment(
            final Map<String, String> inherited, final Map<String, String> overrides, final boolean caseInsensitive) {
        final Map<String, String> host = Objects.requireNonNullElse(inherited, Map.of());
        final Map<String, String> extra = Objects.requireNonNullElse(overrides, Map.of());
        if (environment.isEmpty() && extra.isEmpty()) {
            return Map.of();
        }
        final Map<String, String> resolved = new LinkedHashMap<>();
        environment.forEach((key, value) -> {
            if (!containsEnvironmentKey(host, key, caseInsensitive)) {
                resolved.put(key, value);
            }
        });
        resolved.putAll(extra);
        return Map.copyOf(resolved);
    }

    private static boolean containsEnvironmentKey(
            final Map<String, String> env, final String key, final boolean caseInsensitive) {
        if (!caseInsensitive) {
            return env.containsKey(key);
        }
        for (String existing : env.keySet()) {
            if (existing != null && existing.equalsIgnoreCase(key)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, List<String>> copyCandidateMap(final Map<String, List<String>> source) {
        if (source == null || source.isEmpty()) return Map.of();
        final Map<String, List<String>> copied = new LinkedHashMap<>();
        source.forEach((key, value) ->
                copied.put(requireText(key, "candidate"), List.copyOf(Objects.requireNonNullElse(value, List.of()))));
        return Map.copyOf(copied);
    }

    private static List<List<String>> copyFallbackArguments(final List<List<String>> source) {
        if (source == null || source.isEmpty()) return List.of();
        final java.util.ArrayList<List<String>> copied = new java.util.ArrayList<>(source.size());
        for (List<String> entry : source) {
            copied.add(List.copyOf(Objects.requireNonNullElse(entry, List.of())));
        }
        return List.copyOf(copied);
    }

    private static Map<String, String> copyEnvironment(final Map<String, String> source) {
        if (source == null || source.isEmpty()) return Map.of();
        final Map<String, String> copied = new LinkedHashMap<>();
        source.forEach((name, value) -> {
            final String key = Objects.requireNonNull(name, "environment name");
            final String text = Objects.requireNonNull(value, "environment value");
            if (!key.matches("[A-Za-z_][A-Za-z0-9_]{0,127}") || text.indexOf('\0') >= 0) {
                throw new IllegalArgumentException("agent profile environment is invalid: " + key);
            }
            copied.put(key, text);
        });
        return Map.copyOf(copied);
    }

    private static String requireText(final String value, final String name) {
        final String text = Objects.requireNonNull(value, name);
        if (text.isBlank() || text.indexOf('\0') >= 0 || text.length() > 4096) {
            throw new IllegalArgumentException(name + " is invalid");
        }
        return text;
    }
}
