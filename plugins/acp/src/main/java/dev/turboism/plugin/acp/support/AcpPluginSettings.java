package dev.turboism.plugin.acp.support;

import dev.turboism.plugin.acp.protocol.AgentCatalog;
import dev.turboism.plugin.acp.ui.AcpQuickCommands;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Plugin-scoped ACP settings with rollback-safe writes.
 *
 * <p>Only non-secret launch and session state is stored: the selected agent profile, an optional
 * custom command line, the durable session id, and the standing instruction prompt. Agent
 * credentials always remain inside the external agent's own configuration.</p>
 */
public final class AcpPluginSettings implements AutoCloseable {

    private static final String FILE = "settings.properties";
    private static final String AGENT_ID = "agentId";
    private static final String CUSTOM_COMMAND = "customCommand";
    private static final String SESSION_ID = "acpSessionId";
    private static final String INITIAL_PROMPT = "initialPrompt";
    private static final String PROXY_ADDRESS = "proxyAddress";
    private static final String TARGET_SDK = "targetSdk";
    private static final String GUIDE_SHOWN = "guideShown";
    private static final String QUICK_COMMANDS = "quickCommands";
    private static final int MAX_STORED_CHARS = 8192;
    private static final int MAX_INITIAL_PROMPT_CHARS = 64 * 1024;

    private final PluginConfigRegistry config;
    private final PluginLogger logger;
    private final Registration readScope;
    private final Registration writeScope;
    private String agentIdSnapshot;
    private String customCommandSnapshot;
    private String sessionIdSnapshot;
    private String initialPromptSnapshot = "";
    private String proxyAddressSnapshot = "";
    private AcpTargetSdk targetSdkSnapshot = AcpTargetSdk.AUTO;
    private boolean guideShownSnapshot;
    private String inferredAgentId;

    /**
     * Loads persisted settings, dropping values that no longer decode to sane shapes.
     *
     * @param config the config
     * @param logger the logger
     */
    public AcpPluginSettings(final PluginConfigRegistry config, final PluginLogger logger) {
        this.config = Objects.requireNonNull(config, "config");
        this.logger = Objects.requireNonNull(logger, "logger");
        Registration read = null;
        Registration write = null;
        try {
            read = config.readScope(FILE);
            write = config.writeScope(FILE);
            readScope = read;
            writeScope = write;
            agentIdSnapshot = normalizeStored(read(AGENT_ID, null));
            if (agentIdSnapshot != null
                    && !AgentCatalog.CUSTOM_AGENT_ID.equals(agentIdSnapshot)
                    && AgentCatalog.profile(agentIdSnapshot).isEmpty()) {
                agentIdSnapshot = null;
            }
            customCommandSnapshot = normalizeStored(read(CUSTOM_COMMAND, null));
            if (customCommandSnapshot != null) {
                try {
                    splitCommand(customCommandSnapshot);
                } catch (IllegalArgumentException failure) {
                    customCommandSnapshot = null;
                }
            }
            sessionIdSnapshot = normalizeStored(read(SESSION_ID, null));
            initialPromptSnapshot = boundedPrompt(read(INITIAL_PROMPT, ""));
            proxyAddressSnapshot = Objects.requireNonNullElse(normalizeStored(read(PROXY_ADDRESS, null)), "");
            targetSdkSnapshot = AcpTargetSdk.fromId(read(TARGET_SDK, null));
            guideShownSnapshot = Boolean.parseBoolean(read(GUIDE_SHOWN, null));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: DisposableScope closes write and read before rethrow with fatal prioritized
            try (DisposableScope rollback = new DisposableScope()) {
                if (read != null) rollback.register(read);
                if (write != null) rollback.register(write);
                rollback.register(() -> {
                    throw failure;
                });
            } catch (Exception rollbackFailure) {
                if (rollbackFailure instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException(
                        "Turboism ACP settings initialization rollback failed", rollbackFailure);
            }
            throw failure;
        }
    }

    /**
     * Returns the selected agent profile id, the dynamically inferred agent, or the catalog default.
     *
     * @return the result
     */
    public synchronized String agentId() {
        if (agentIdSnapshot != null) {
            return agentIdSnapshot;
        }
        if (inferredAgentId != null) {
            return inferredAgentId;
        }
        return defaultAgentId();
    }

    /**
     * Handles default agent id.
     *
     * @return the result
     */
    public static String defaultAgentId() {
        return AgentCatalog.defaultAgentId();
    }

    /**
     * Returns whether the user has explicitly persisted an agent selection.
     *
     * @return the result
     */
    public synchronized boolean hasPersistedAgentId() {
        return agentIdSnapshot != null;
    }

    /**
     * Updates the in-memory inferred agent selection discovered during background detection.
     * Ignored if the user has already persisted an explicit selection.
     * @param agentId the agent id
     * @return the result
     */
    public synchronized boolean applyInferredAgentId(final String agentId) {
        if (agentIdSnapshot != null || agentId == null || agentId.isBlank()) {
            return false;
        }
        if (AgentCatalog.profile(agentId).isEmpty()) {
            return false;
        }
        inferredAgentId = agentId;
        return true;
    }

    /**
     * Returns the user-edited custom command line used when {@code agentId} is {@code custom}.
     *
     * @return the result
     */
    public synchronized String customCommand() {
        return customCommandSnapshot;
    }

    /**
     * Returns the durable ACP session id to reopen on the next connect, when one was kept.
     *
     * @return the result
     */
    public synchronized String sessionId() {
        return sessionIdSnapshot;
    }

    /**
     * Returns the session-level standing instruction prompt, when configured.
     *
     * @return the result
     */
    public synchronized Optional<String> initialPrompt() {
        return Optional.ofNullable(initialPromptSnapshot).filter(text -> !text.isBlank());
    }

    /**
     * Returns the raw user-entered proxy address text shown in Settings.
     *
     * @return the result
     */
    public synchronized String proxyAddress() {
        return proxyAddressSnapshot;
    }

    /** Returns the validated proxy URL when configured; blank or invalid input stays disabled. */
    synchronized Optional<String> proxyUrl() {
        return SystemProxyEnvironment.normalizeConfiguredProxy(proxyAddressSnapshot);
    }

    /**
     * Returns the selected Live2D Cubism target SDK compatibility profile.
     *
     * @return the result
     */
    public synchronized AcpTargetSdk targetSdk() {
        return targetSdkSnapshot;
    }

    /**
     * Reports whether the user has already dismissed the ACP onboarding guide.
     *
     * @return the result
     */
    public synchronized boolean guideShown() {
        return guideShownSnapshot;
    }

    /**
     * Persists that the user has dismissed the ACP onboarding guide.
     *
     * @return the result
     */
    public synchronized boolean markGuideShown() {
        if (guideShownSnapshot) return true;
        try {
            write(GUIDE_SHOWN, Boolean.TRUE.toString());
        } catch (PluginConfigException failure) {
            logger.warn("Turboism ACP guide completion could not be persisted");
            return false;
        }
        guideShownSnapshot = true;
        return true;
    }

    /**
     * Persists the selected Live2D Cubism target SDK compatibility profile.
     *
     * @param sdk the sdk
     * @return the result
     */
    public synchronized boolean writeTargetSdk(final AcpTargetSdk sdk) {
        final AcpTargetSdk next = Objects.requireNonNull(sdk, "sdk");
        final AcpTargetSdk previous = targetSdkSnapshot;
        try {
            write(TARGET_SDK, next == AcpTargetSdk.AUTO ? null : next.id());
        } catch (PluginConfigException failure) {
            try {
                write(TARGET_SDK, previous == AcpTargetSdk.AUTO ? null : previous.id());
            } catch (PluginConfigException rollbackFailure) {
                logger.warn("Turboism ACP target SDK rollback could not be persisted");
            }
            return false;
        }
        targetSdkSnapshot = next;
        return true;
    }

    /**
     * Persists the user-edited agent selection, custom command, and standing prompt in one
     * rollback-safe write; returns {@code false} when persistence fails.
     * @param agentId the agent id
     * @param customCommand the custom command
     * @param initialPrompt the initial prompt
     * @return the result
     */
    public synchronized boolean writeUserSettings(
            final String agentId, final String customCommand, final String initialPrompt) {
        return writeUserSettings(agentId, customCommand, initialPrompt, proxyAddressSnapshot);
    }

    /**
     * Persists the user-edited agent selection, custom command, standing prompt, and optional
     * proxy address in one rollback-safe write; returns {@code false} when persistence fails.
     * @param agentId the agent id
     * @param customCommand the custom command
     * @param initialPrompt the initial prompt
     * @param proxyAddress the proxy address
     * @return the result
     */
    public synchronized boolean writeUserSettings(
            final String agentId, final String customCommand, final String initialPrompt, final String proxyAddress) {
        final String nextAgentId = normalizeStored(agentId);
        if (nextAgentId != null
                && !AgentCatalog.CUSTOM_AGENT_ID.equals(nextAgentId)
                && AgentCatalog.profile(nextAgentId).isEmpty()) {
            throw new IllegalArgumentException("unknown agent id");
        }
        final String nextCommand = normalizeStored(customCommand);
        if (nextCommand != null) splitCommand(nextCommand);
        final String nextPrompt = boundedPrompt(Objects.requireNonNull(initialPrompt, "initialPrompt"));
        if (nextPrompt.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("initialPrompt contains a NUL character");
        }
        final String nextProxy = normalizeStored(proxyAddress);
        final String previousAgent = agentIdSnapshot;
        final String previousCommand = customCommandSnapshot;
        final String previousPrompt = initialPromptSnapshot;
        final String previousProxy = proxyAddressSnapshot;
        final String nextSessionId = Objects.equals(nextAgentId, previousAgent)
                        && (!AgentCatalog.CUSTOM_AGENT_ID.equals(nextAgentId)
                                || Objects.equals(nextCommand, previousCommand))
                ? sessionIdSnapshot
                : null;
        try {
            write(AGENT_ID, nextAgentId);
            write(CUSTOM_COMMAND, nextCommand);
            write(INITIAL_PROMPT, nextPrompt);
            write(PROXY_ADDRESS, nextProxy);
            write(SESSION_ID, nextSessionId);
        } catch (PluginConfigException failure) {
            try {
                write(AGENT_ID, previousAgent);
                write(CUSTOM_COMMAND, previousCommand);
                write(INITIAL_PROMPT, previousPrompt);
                write(PROXY_ADDRESS, previousProxy.isEmpty() ? null : previousProxy);
                write(SESSION_ID, sessionIdSnapshot);
            } catch (PluginConfigException rollbackFailure) {
                logger.warn("Turboism ACP settings rollback could not be persisted");
            }
            return false;
        }
        agentIdSnapshot = nextAgentId;
        customCommandSnapshot = nextCommand;
        initialPromptSnapshot = nextPrompt;
        proxyAddressSnapshot = Objects.requireNonNullElse(nextProxy, "");
        sessionIdSnapshot = nextSessionId;
        return true;
    }

    /**
     * Persists the durable session id for reload.
     *
     * @param id the id
     */
    public synchronized void writeSessionId(final String id) {
        final String normalized = normalizeStored(id);
        try {
            write(SESSION_ID, normalized);
            sessionIdSnapshot = normalized;
        } catch (PluginConfigException failure) {
            logger.warn("Turboism ACP session id could not be persisted");
        }
    }

    /** Drops the durable session id binding. */
    public synchronized void clearSessionId() {
        try {
            write(SESSION_ID, null);
            sessionIdSnapshot = null;
        } catch (PluginConfigException failure) {
            logger.warn("Turboism ACP obsolete session id could not be cleared");
        }
    }

    @Override
    public void close() {
        try (DisposableScope closeScope = new DisposableScope()) {
            closeScope.register(readScope);
            closeScope.register(writeScope);
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Turboism ACP settings close failed", e);
        }
    }

    /**
     * Handles quick commands.
     *
     * @return the result
     */
    public synchronized List<AcpQuickCommands.Command> quickCommands() {
        return AcpQuickCommands.decode(read(QUICK_COMMANDS, null));
    }

    /**
     * Handles save quick commands.
     *
     * @param commands the commands
     * @return the result
     */
    public synchronized boolean saveQuickCommands(final List<AcpQuickCommands.Command> commands) {
        try {
            write(QUICK_COMMANDS, AcpQuickCommands.encode(commands));
            return true;
        } catch (PluginConfigException failure) {
            return false;
        }
    }

    private void write(final String key, final String value) throws PluginConfigException {
        config.writeString(FILE, key, value == null ? "" : value);
    }

    private String read(final String key, final String fallback) {
        return config.readString(FILE, key).orElse(fallback);
    }

    private static String normalizeStored(final String value) {
        if (value == null) return null;
        final String text = value.strip();
        return text.isEmpty() || text.length() > MAX_STORED_CHARS ? null : text;
    }

    private static String boundedPrompt(final String value) {
        if (value == null) return "";
        return value.length() > MAX_INITIAL_PROMPT_CHARS ? value.substring(0, MAX_INITIAL_PROMPT_CHARS) : value;
    }

    /**
     * Splits a user-edited command line into argv, honoring single and double quotes.
     * Backslashes are literal; unmatched quotes and empty results are rejected.
     * @param commandLine the command line
     * @return the result
     */
    public static List<String> splitCommand(final String commandLine) {
        final String text = Objects.requireNonNull(commandLine, "commandLine").strip();
        if (text.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("command line contains a NUL character");
        }
        final ArrayList<String> argv = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        boolean singleQuoted = false;
        boolean doubleQuoted = false;
        boolean tokenStarted = false;
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            if (singleQuoted) {
                if (value == '\'') singleQuoted = false;
                else current.append(value);
            } else if (doubleQuoted) {
                if (value == '"') doubleQuoted = false;
                else current.append(value);
            } else if (value == '\'') {
                singleQuoted = true;
                tokenStarted = true;
            } else if (value == '"') {
                doubleQuoted = true;
                tokenStarted = true;
            } else if (Character.isWhitespace(value)) {
                if (tokenStarted || current.length() > 0) {
                    argv.add(current.toString());
                    current.setLength(0);
                    tokenStarted = false;
                }
            } else {
                current.append(value);
                tokenStarted = true;
            }
        }
        if (singleQuoted || doubleQuoted) {
            throw new IllegalArgumentException("command line has an unmatched quote");
        }
        if (tokenStarted || current.length() > 0) {
            argv.add(current.toString());
        }
        if (argv.isEmpty() || argv.size() > AgentLaunchSpec.MAX_ARGUMENTS) {
            throw new IllegalArgumentException("command line is invalid");
        }
        return List.copyOf(argv);
    }
}
