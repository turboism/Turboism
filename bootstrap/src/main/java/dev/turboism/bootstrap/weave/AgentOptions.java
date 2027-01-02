package dev.turboism.bootstrap.weave;

import dev.turboism.mapping.verification.contract.CubismHostEntry;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** Bootstrap contract type {@code AgentOptions}. */
public record AgentOptions(
        Path home,
        String launchToken,
        String hostClassName,
        Duration detectionTimeout,
        boolean performanceProbeInstall,
        boolean performanceProbeCapture,
        int performanceProbeDelaySeconds,
        int performanceProbeDurationSeconds,
        Path performanceProbeOutput,
        String performanceProbeScenario,
        String performanceProbeRunId,
        Path performanceProbeRollbackOutput,
        boolean safeMode) {

    private static final String DEFAULT_HOST_CLASS = CubismHostEntry.CLASS_NAME;
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(90);
    private static final long MIN_TIMEOUT_SECONDS = 1L;
    private static final long MAX_TIMEOUT_SECONDS = 600L;
    private static final int MIN_PROBE_DELAY_SECONDS = 0;
    private static final int MAX_PROBE_DELAY_SECONDS = 300;
    private static final int DEFAULT_PROBE_DELAY_SECONDS = 0;
    private static final int MIN_PROBE_DURATION_SECONDS = 5;
    private static final int MAX_PROBE_DURATION_SECONDS = 120;
    private static final int DEFAULT_PROBE_DURATION_SECONDS = 30;
    private static final Pattern SHA256_PATTERN = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern RUN_ID_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,127}");

    private static final String OPTION_SEPARATOR = ";";
    private static final char KEY_VALUE_SEPARATOR = '=';
    private static final String TRUE_LITERAL = "true";
    private static final String FALSE_LITERAL = "false";

    private static final String OPTION_HOME = "home";
    private static final String OPTION_LAUNCH_TOKEN = "launchToken";
    private static final String OPTION_HOST_CLASS = "hostClass";
    private static final String OPTION_TIMEOUT_SECONDS = "timeoutSeconds";
    private static final String OPTION_PERFORMANCE_PROBE_INSTALL = "performanceProbeInstall";
    private static final String OPTION_PERFORMANCE_PROBE_CAPTURE = "performanceProbeCapture";
    private static final String OPTION_PERFORMANCE_PROBE_DELAY_SECONDS = "performanceProbeDelaySeconds";
    private static final String OPTION_PERFORMANCE_PROBE_DURATION_SECONDS = "performanceProbeDurationSeconds";
    private static final String OPTION_PERFORMANCE_PROBE_OUTPUT = "performanceProbeOutput";
    private static final String OPTION_PERFORMANCE_PROBE_SCENARIO = "performanceProbeScenario";
    private static final String OPTION_PERFORMANCE_PROBE_RUN_ID = "performanceProbeRunId";
    private static final String OPTION_PERFORMANCE_PROBE_ROLLBACK_OUTPUT = "performanceProbeRollbackOutput";
    private static final String OPTION_SAFE_MODE = "safeMode";
    private static final Set<String> KNOWN_OPTIONS = Set.of(
            OPTION_HOME,
            OPTION_LAUNCH_TOKEN,
            OPTION_HOST_CLASS,
            OPTION_TIMEOUT_SECONDS,
            OPTION_PERFORMANCE_PROBE_INSTALL,
            OPTION_PERFORMANCE_PROBE_CAPTURE,
            OPTION_PERFORMANCE_PROBE_DELAY_SECONDS,
            OPTION_PERFORMANCE_PROBE_DURATION_SECONDS,
            OPTION_PERFORMANCE_PROBE_OUTPUT,
            OPTION_PERFORMANCE_PROBE_SCENARIO,
            OPTION_PERFORMANCE_PROBE_RUN_ID,
            OPTION_PERFORMANCE_PROBE_ROLLBACK_OUTPUT,
            OPTION_SAFE_MODE);

    private static final String DEFAULT_PROBE_OUTPUT_RELATIVE = "logs/runtime/performance-probe.json";
    private static final String SCENARIO_CAMERA = "camera";
    private static final String SCENARIO_EDIT = "edit";
    private static final String SCENARIO_IMAGES = "images";
    private static final String SCENARIO_MEMORY = "memory";
    private static final String SCENARIO_WORKFLOWS = "workflows";
    private static final String SCENARIO_STARTUP = "startup";
    private static final Set<String> ALLOWED_SCENARIOS = Set.of(
            SCENARIO_CAMERA, SCENARIO_EDIT, SCENARIO_IMAGES, SCENARIO_MEMORY, SCENARIO_WORKFLOWS, SCENARIO_STARTUP);
    private static final String UNBOUND_RUN_ID = "unbound";
    private static final String HOME_SYSTEM_PROPERTY = "turboism.home";
    private static final String DEFAULT_HOME_DIR_NAME = "turboism-preview";

    /**
     * Parses semicolon-delimited {@code key=value} javaagent options.
     *
     * @param rawOptions raw agent argument string, or {@code null}
     * @param defaultHome fallback home directory when {@code home} is not specified
     * @return parsed agent options
     */
    public static AgentOptions parse(final String rawOptions, final Path defaultHome) {
        final Map<String, String> values = new LinkedHashMap<>();
        if (rawOptions != null && !rawOptions.isBlank()) {
            for (String token : rawOptions.split(OPTION_SEPARATOR)) {
                if (token.isBlank()) {
                    continue;
                }
                final int separator = token.indexOf(KEY_VALUE_SEPARATOR);
                if (separator <= 0 || separator == token.length() - 1) {
                    throw new IllegalArgumentException("Agent option must be key=value: " + token);
                }
                final String key = token.substring(0, separator).trim();
                final String value = token.substring(separator + 1).trim();
                if (!KNOWN_OPTIONS.contains(key)) {
                    throw new IllegalArgumentException("Unknown Turboism agent option: " + key);
                }
                if (values.putIfAbsent(key, value) != null) {
                    throw new IllegalArgumentException("Duplicate Turboism agent option: " + key);
                }
            }
        }

        final Path home = Path.of(values.getOrDefault(OPTION_HOME, defaultHome.toString()))
                .toAbsolutePath()
                .normalize();
        final String launchToken = parseLaunchToken(values);
        final String hostClass = values.getOrDefault(OPTION_HOST_CLASS, DEFAULT_HOST_CLASS);
        if (hostClass.isBlank()) {
            throw new IllegalArgumentException("hostClass must not be blank");
        }
        final long timeoutSeconds;
        try {
            timeoutSeconds = Long.parseLong(
                    values.getOrDefault(OPTION_TIMEOUT_SECONDS, Long.toString(DEFAULT_TIMEOUT.toSeconds())));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("timeoutSeconds must be an integer", exception);
        }
        if (timeoutSeconds < MIN_TIMEOUT_SECONDS || timeoutSeconds > MAX_TIMEOUT_SECONDS) {
            throw new IllegalArgumentException(
                    "timeoutSeconds must be between " + MIN_TIMEOUT_SECONDS + " and " + MAX_TIMEOUT_SECONDS);
        }
        return new AgentOptions(
                home,
                launchToken,
                hostClass,
                Duration.ofSeconds(timeoutSeconds),
                parseBoolean(values, OPTION_PERFORMANCE_PROBE_INSTALL),
                parseBoolean(values, OPTION_PERFORMANCE_PROBE_CAPTURE),
                parseBoundedInteger(
                        values,
                        OPTION_PERFORMANCE_PROBE_DELAY_SECONDS,
                        MIN_PROBE_DELAY_SECONDS,
                        MAX_PROBE_DELAY_SECONDS,
                        DEFAULT_PROBE_DELAY_SECONDS),
                parseBoundedInteger(
                        values,
                        OPTION_PERFORMANCE_PROBE_DURATION_SECONDS,
                        MIN_PROBE_DURATION_SECONDS,
                        MAX_PROBE_DURATION_SECONDS,
                        DEFAULT_PROBE_DURATION_SECONDS),
                Path.of(values.getOrDefault(
                                OPTION_PERFORMANCE_PROBE_OUTPUT,
                                home.resolve(DEFAULT_PROBE_OUTPUT_RELATIVE).toString()))
                        .toAbsolutePath()
                        .normalize(),
                values.getOrDefault(OPTION_PERFORMANCE_PROBE_SCENARIO, SCENARIO_CAMERA),
                values.getOrDefault(OPTION_PERFORMANCE_PROBE_RUN_ID, UNBOUND_RUN_ID),
                rollbackOutput(values),
                parseBoolean(values, OPTION_SAFE_MODE));
    }

    private static Path rollbackOutput(final Map<String, String> values) {
        final String configured = values.get(OPTION_PERFORMANCE_PROBE_ROLLBACK_OUTPUT);
        return configured == null ? null : Path.of(configured).toAbsolutePath().normalize();
    }

    /** Optional launch-lease token; null for legacy/direct launches that carry no managed-launch handoff. */
    private static String parseLaunchToken(final Map<String, String> values) {
        final String token = values.get(OPTION_LAUNCH_TOKEN);
        if (token == null) return null;
        if (!SHA256_PATTERN.matcher(token).matches()) {
            throw new IllegalArgumentException("launchToken must be a lowercase 64-character hex string");
        }
        return token;
    }

    private static boolean parseBoolean(final Map<String, String> values, final String key) {
        final String value = values.getOrDefault(key, FALSE_LITERAL);
        if (!value.equals(TRUE_LITERAL) && !value.equals(FALSE_LITERAL)) {
            throw new IllegalArgumentException(key + " must be true or false");
        }
        return Boolean.parseBoolean(value);
    }

    private static int parseBoundedInteger(
            final Map<String, String> values,
            final String key,
            final int minimum,
            final int maximum,
            final int fallback) {
        final int parsed;
        try {
            parsed = Integer.parseInt(values.getOrDefault(key, Integer.toString(fallback)));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(key + " must be an integer", exception);
        }
        if (parsed < minimum || parsed > maximum) {
            throw new IllegalArgumentException(key + " must be between " + minimum + " and " + maximum);
        }
        return parsed;
    }

    /**
     * Creates a new {@code AgentOptions} instance.
     *
     * @param home the home
     * @param launchToken the launchToken
     * @param hostClassName the hostClassName
     * @param detectionTimeout the detectionTimeout
     * @param performanceProbeInstall the performanceProbeInstall
     * @param performanceProbeCapture the performanceProbeCapture
     * @param performanceProbeDelaySeconds the performanceProbeDelaySeconds
     * @param performanceProbeDurationSeconds the performanceProbeDurationSeconds
     * @param performanceProbeOutput the performanceProbeOutput
     * @param performanceProbeScenario the performanceProbeScenario
     * @param performanceProbeRunId the performanceProbeRunId
     * @param performanceProbeRollbackOutput the performanceProbeRollbackOutput
     * @param safeMode the safeMode
     */
    public AgentOptions {
        home = Objects.requireNonNull(home, "home");
        hostClassName = Objects.requireNonNull(hostClassName, "hostClassName");
        detectionTimeout = Objects.requireNonNull(detectionTimeout, "detectionTimeout");
        performanceProbeOutput = Objects.requireNonNull(performanceProbeOutput, "performanceProbeOutput");
        performanceProbeScenario = Objects.requireNonNull(performanceProbeScenario, "performanceProbeScenario");
        if (!ALLOWED_SCENARIOS.contains(performanceProbeScenario)) {
            throw new IllegalArgumentException(
                    "performanceProbeScenario must be camera, edit, images, memory, workflows or startup");
        }
        if (performanceProbeCapture && !performanceProbeInstall) {
            throw new IllegalArgumentException("performanceProbeCapture requires performanceProbeInstall=true");
        }
        if (!performanceProbeRunId.equals(UNBOUND_RUN_ID)
                && !RUN_ID_PATTERN.matcher(performanceProbeRunId).matches()) {
            throw new IllegalArgumentException(
                    "performanceProbeRunId must match [A-Za-z0-9][A-Za-z0-9._-]{0,127} or be unbound");
        }
        if (performanceProbeRollbackOutput != null && performanceProbeRunId.equals(UNBOUND_RUN_ID)) {
            throw new IllegalArgumentException("performanceProbeRollbackOutput requires performanceProbeRunId");
        }
    }

    /**
     * Resolves the default Turboism home directory from {@code turboism.home} or the agent JAR location.
     *
     * @return normalized default home directory path
     */
    public static Path defaultHome() {
        final String configured = System.getProperty(HOME_SYSTEM_PROPERTY);
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        try {
            final Path location = Path.of(AgentOptions.class
                            .getProtectionDomain()
                            .getCodeSource()
                            .getLocation()
                            .toURI())
                    .toAbsolutePath()
                    .normalize();
            if (java.nio.file.Files.isRegularFile(location)) {
                return location.getParent();
            }
            return location.resolve(DEFAULT_HOME_DIR_NAME);
        } catch (java.net.URISyntaxException | RuntimeException exception) {
            return Path.of(DEFAULT_HOME_DIR_NAME).toAbsolutePath().normalize();
        }
    }
}
