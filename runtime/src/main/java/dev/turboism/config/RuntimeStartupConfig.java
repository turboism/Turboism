package dev.turboism.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Early immutable subset of the global runtime configuration needed during premain.
 *
 * @param safeMode whether safe mode is enabled
 * @param requestedSkipStartupUpdateCheck whether requested skip startup update check is enabled
 * @param requestedSkipStartupSplash whether requested skip startup splash is enabled
 * @param requestedSkipStartupInformation whether requested skip startup information is enabled
 * @param skipStartupUpdateCheck whether skip startup update check is enabled
 * @param skipStartupSplash whether skip startup splash is enabled
 * @param skipStartupInformation whether skip startup information is enabled
 * @param disabledHookIds the disabled hook ids
 */
public record RuntimeStartupConfig(
        boolean safeMode,
        boolean requestedSkipStartupUpdateCheck,
        boolean requestedSkipStartupSplash,
        boolean requestedSkipStartupInformation,
        boolean skipStartupUpdateCheck,
        boolean skipStartupSplash,
        boolean skipStartupInformation,
        Set<String> disabledHookIds) {

    /**
     * Creates a new {@code RuntimeStartupConfig} instance.
     *
     * @param safeMode whether safe mode is enabled
     * @param requestedSkipStartupUpdateCheck whether requested skip startup update check is enabled
     * @param requestedSkipStartupSplash whether requested skip startup splash is enabled
     * @param requestedSkipStartupInformation whether requested skip startup information is enabled
     * @param skipStartupUpdateCheck whether skip startup update check is enabled
     * @param skipStartupSplash whether skip startup splash is enabled
     * @param skipStartupInformation whether skip startup information is enabled
     * @param disabledHookIds the disabled hook ids
     */
    public RuntimeStartupConfig {
        disabledHookIds = Set.copyOf(Objects.requireNonNull(disabledHookIds, "disabledHookIds"));
    }

    /**
     * Creates a new {@code RuntimeStartupConfig} instance.
     *
     * @param safeMode whether safe mode is enabled
     * @param skipStartupUpdateCheck whether skip startup update check is enabled
     * @param skipStartupSplash whether skip startup splash is enabled
     * @param skipStartupInformation whether skip startup information is enabled
     */
    public RuntimeStartupConfig(
            final boolean safeMode,
            final boolean skipStartupUpdateCheck,
            final boolean skipStartupSplash,
            final boolean skipStartupInformation) {
        this(
                safeMode,
                skipStartupUpdateCheck,
                skipStartupSplash,
                skipStartupInformation,
                !safeMode && skipStartupUpdateCheck,
                !safeMode && skipStartupSplash,
                !safeMode && skipStartupInformation,
                Set.of());
    }

    /**
     * @param hookId identifier of the startup hook to test
     * @return true when the hook may run: safe mode is off and the ID is not in the operator's
     *     disable list. Safe mode disables every hook regardless of the list.
     * @throws NullPointerException if {@code hookId} is null
     */
    public boolean hookEnabled(final String hookId) {
        return !safeMode && !disabledHookIds.contains(Objects.requireNonNull(hookId, "hookId"));
    }

    /**
     * Returns an immutable policy with Safe Mode forced on for the current session when
     * {@code sessionSafeMode} is {@code true}, without modifying {@code config.json}.
     *
     * @param sessionSafeMode whether the launch requested a session-only Safe Mode override
     * @return this policy unchanged when the override is inactive or Safe Mode is already enabled,
     *     otherwise a copy with {@code safeMode=true} and all startup suppressions disabled
     */
    public RuntimeStartupConfig withSafeModeOverride(final boolean sessionSafeMode) {
        if (!sessionSafeMode || safeMode) {
            return this;
        }
        return new RuntimeStartupConfig(
                true,
                requestedSkipStartupUpdateCheck,
                requestedSkipStartupSplash,
                requestedSkipStartupInformation,
                false,
                false,
                false,
                disabledHookIds);
    }

    private static final ObjectMapper JSON = RuntimeJson.standard();
    private static final RuntimeStartupConfig FAIL_CLOSED = new RuntimeStartupConfig(true, false, false, false);
    private static final RuntimeStartupConfig DEFAULTS = new RuntimeStartupConfig(false, true, true, true);
    private static final long MAX_CONFIG_BYTES = 64L * 1024L;

    /**
     * Loads the startup subset, discarding diagnostics.
     *
     * @param turboismHome Turboism home directory containing {@code config.json}
     * @return the parsed configuration, the default-on configuration when the file is absent,
     *     or a configuration preserving safety controls on any other problem
     * @throws NullPointerException if {@code turboismHome} is null
     */
    public static RuntimeStartupConfig load(final Path turboismHome) {
        return load(turboismHome, ignored -> {});
    }

    /**
     * Loads the startup subset of {@code config.json} during premain, before the runtime proper
     * exists.
     *
     * <p>Startup suppression defaults to on: an absent {@code config.json} and absent
     * {@code hooks.startup.skip*} keys both mean requested, and only an explicit {@code false}
     * (or safe mode) opts out. Invalid schemas preserve boolean safe mode and string hook IDs,
     * while unreadable or rejected files enable safe mode. All rejection paths disable startup
     * suppression and report a code without stopping the official host from starting. Rejections
     * are a path escaping the home directory, a non-regular file, a file
     * over 64 KiB, a schema-invalid document, and any read or parse error.</p>
     *
     * @param turboismHome Turboism home directory containing {@code config.json}
     * @param diagnostic receives a {@code RUNTIME_STARTUP_CONFIG_*} code per rejection; exceptions
     *     it throws are swallowed so a broken diagnostic sink cannot block startup
     * @return the parsed configuration, the default-on configuration when the file is absent, or
     *     a configuration preserving safety controls when anything else was wrong
     * @throws NullPointerException if either argument is null
     */
    public static RuntimeStartupConfig load(final Path turboismHome, final Consumer<String> diagnostic) {
        Objects.requireNonNull(turboismHome, "turboismHome");
        Objects.requireNonNull(diagnostic, "diagnostic");
        final Path home = turboismHome.toAbsolutePath().normalize();
        final Path configPath = home.resolve("config.json").normalize();
        if (!configPath.startsWith(home)) {
            FatalErrors.reportSafely(diagnostic, "RUNTIME_STARTUP_CONFIG_PATH_REJECTED");
            return FAIL_CLOSED;
        }
        if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) {
            return DEFAULTS;
        }
        try {
            if (!Files.isRegularFile(configPath, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(configPath) > MAX_CONFIG_BYTES) {
                FatalErrors.reportSafely(diagnostic, "RUNTIME_STARTUP_CONFIG_FILE_REJECTED");
                return FAIL_CLOSED;
            }
            final JsonNode root = JSON.readTree(Files.readAllBytes(configPath));
            if (root == null) {
                FatalErrors.reportSafely(diagnostic, "RUNTIME_STARTUP_CONFIG_UNREADABLE");
                return FAIL_CLOSED;
            }
            final java.util.List<dev.turboism.core.schema.SchemaValidationError> configErrors =
                    new RuntimeConfigValidator().validate(root, configPath.toString());
            if (!configErrors.isEmpty()) {
                FatalErrors.reportSafely(diagnostic, "RUNTIME_STARTUP_CONFIG_INVALID");
                final java.util.Set<String> disabledHookIds = new java.util.LinkedHashSet<>();
                final JsonNode disabledIds = root.path("hooks").path("disabledIds");
                if (disabledIds.isArray()) {
                    for (JsonNode value : disabledIds) {
                        if (value.isTextual()) disabledHookIds.add(value.textValue());
                    }
                }
                final JsonNode safeMode = root.path("safeMode");
                return new RuntimeStartupConfig(
                        safeMode.isBoolean() && safeMode.booleanValue(),
                        false,
                        false,
                        false,
                        false,
                        false,
                        false,
                        disabledHookIds);
            }
            final boolean safeMode = root.path("safeMode").asBoolean(false);
            final JsonNode startup = root.path("hooks").path("startup");
            final boolean requestedUpdate = startup.path("skipUpdateCheck").asBoolean(true);
            final boolean requestedSplash = startup.path("skipSplash").asBoolean(true);
            final boolean requestedInformation = startup.path("skipInformation").asBoolean(true);
            final java.util.Set<String> disabledHookIds = new java.util.LinkedHashSet<>();
            root.path("hooks").path("disabledIds").forEach(value -> disabledHookIds.add(value.asText()));
            return new RuntimeStartupConfig(
                    safeMode,
                    requestedUpdate,
                    requestedSplash,
                    requestedInformation,
                    !safeMode && requestedUpdate,
                    !safeMode && requestedSplash,
                    !safeMode && requestedInformation,
                    disabledHookIds);
        } catch (IOException | RuntimeException failure) {
            FatalErrors.reportSafely(diagnostic, "RUNTIME_STARTUP_CONFIG_UNREADABLE");
            return FAIL_CLOSED;
        }
    }

    /**
     * Reads a persisted {@code launcher.<name>} boolean preference without creating {@code config.json}.
     *
     * @param turboismHome Turboism home directory containing {@code config.json}, or {@code null}
     * @param name {@code launcher} boolean property name
     * @param defaultEnabled value when {@code turboismHome}, {@code config.json}, or the key is absent
     * @return the persisted boolean, {@code defaultEnabled} when absent, or {@code false} when invalid/unreadable
     */
    public static boolean readLauncherOptimization(
            final Path turboismHome, final String name, final boolean defaultEnabled) {
        Objects.requireNonNull(name, "name");
        if (turboismHome == null) return defaultEnabled;
        final Path home = turboismHome.toAbsolutePath().normalize();
        final Path configPath = home.resolve("config.json").normalize();
        if (!configPath.startsWith(home)) return false;
        if (!Files.exists(configPath, LinkOption.NOFOLLOW_LINKS)) return defaultEnabled;
        try {
            if (!Files.isRegularFile(configPath, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(configPath) > MAX_CONFIG_BYTES) {
                return false;
            }
            final JsonNode root = JSON.readTree(Files.readAllBytes(configPath));
            if (root == null || !root.isObject()) return false;
            final java.util.List<dev.turboism.core.schema.SchemaValidationError> configErrors =
                    new RuntimeConfigValidator().validate(root, configPath.toString());
            if (!configErrors.isEmpty()) return false;
            final JsonNode value = root.path("launcher").path(name);
            if (value.isMissingNode()) return defaultEnabled;
            return value.isBoolean() && value.booleanValue();
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }
}
