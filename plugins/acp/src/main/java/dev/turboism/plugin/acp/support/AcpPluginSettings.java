package dev.turboism.plugin.acp.support;

import dev.turboism.plugin.digest.PluginSha256;
import dev.turboism.plugin.ioutils.PluginAtomicFiles;
import dev.turboism.plugin.settingsbinding.ScopedPropertiesBridge;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.PluginLogger;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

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
    private static final String MCP_TOOL_SHAPE = "mcpToolShape";
    private static final String GUIDE_SHOWN = "guideShown";
    private static final String TOOL_CARDS = "toolCards";
    private static final String QUICK_COMMANDS = "quickCommands";
    private static final String APPROVED_CUSTOM_COMMAND_FILE = "approved-custom-command.sha256";
    private static final String CUSTOM_MODELS_PREFIX = "customModels.";
    private static final Pattern AGENT_KEY_PATTERN = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final int MAX_STORED_CHARS = 8192;
    private static final int MAX_INITIAL_PROMPT_CHARS = 64 * 1024;
    static final int MAX_CUSTOM_MODELS_PER_AGENT = 32;
    static final int MAX_CUSTOM_MODEL_STORAGE_CHARS = 32 * 1024;

    /** Default MCP tool exposure shape passed to ACP sessions to keep context size bounded. */
    public static final String DEFAULT_MCP_TOOL_SHAPE = "grouped";

    /** Tool shape value that defers to the MCP server default policy without sending a flag. */
    public static final String SERVER_DEFAULT_MCP_TOOL_SHAPE = "server";

    private static final Set<String> ALLOWED_MCP_TOOL_SHAPES =
            Set.of(DEFAULT_MCP_TOOL_SHAPE, "minimal", "flat", SERVER_DEFAULT_MCP_TOOL_SHAPE);

    static final Set<String> PORTABLE_KEYS =
            Set.of(INITIAL_PROMPT, TARGET_SDK, MCP_TOOL_SHAPE, GUIDE_SHOWN, QUICK_COMMANDS, TOOL_CARDS);
    static final Set<String> NON_PORTABLE_KEYS = Set.of(CUSTOM_COMMAND, PROXY_ADDRESS, SESSION_ID);

    private final ScopedPropertiesBridge properties;
    private final PluginLogger logger;
    private final Path approvalHashFile;
    private String agentIdSnapshot;
    private String customCommandSnapshot;
    private String approvedCustomCommandHash;
    private String sessionIdSnapshot;
    private String initialPromptSnapshot = "";
    private String proxyAddressSnapshot = "";
    private AcpTargetSdk targetSdkSnapshot = AcpTargetSdk.AUTO;
    private String mcpToolShapeSnapshot = DEFAULT_MCP_TOOL_SHAPE;
    private boolean guideShownSnapshot;
    private boolean toolCardsSnapshot = true;
    private String inferredAgentId;
    private final Map<String, List<String>> customModelsCache = new HashMap<>();

    /**
     * Loads persisted settings, dropping values that no longer decode to sane shapes.
     *
     * @param config the config
     * @param logger the logger
     */
    public AcpPluginSettings(final PluginConfigRegistry config, final PluginLogger logger) {
        this(config, logger, null);
    }

    /**
     * Loads persisted settings with an optional local state directory used to track user-approved
     * custom command hashes outside the portable config directory.
     *
     * @param config the config
     * @param logger the logger
     * @param stateDir optional local state directory for custom command approval hashes
     */
    public AcpPluginSettings(final PluginConfigRegistry config, final PluginLogger logger, final Path stateDir) {
        Objects.requireNonNull(config, "config");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.approvalHashFile = stateDir == null ? null : stateDir.resolve(APPROVED_CUSTOM_COMMAND_FILE);
        this.properties = ScopedPropertiesBridge.open(config, FILE);
        try {
            agentIdSnapshot = normalizeStored(read(AGENT_ID, null));
            if (agentIdSnapshot != null
                    && !AgentProfileCatalog.CUSTOM_AGENT_ID.equals(agentIdSnapshot)
                    && AgentProfileCatalog.profile(agentIdSnapshot).isEmpty()) {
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
            approvedCustomCommandHash = readApprovedCustomCommandHash();
            sessionIdSnapshot = normalizeStored(read(SESSION_ID, null));
            initialPromptSnapshot = boundedPrompt(read(INITIAL_PROMPT, ""));
            proxyAddressSnapshot = Objects.requireNonNullElse(normalizeStored(read(PROXY_ADDRESS, null)), "");
            targetSdkSnapshot = AcpTargetSdk.fromId(read(TARGET_SDK, null));
            mcpToolShapeSnapshot = normalizeMcpToolShape(read(MCP_TOOL_SHAPE, null));
            guideShownSnapshot = Boolean.parseBoolean(read(GUIDE_SHOWN, null));
            toolCardsSnapshot = !Boolean.FALSE.toString().equalsIgnoreCase(read(TOOL_CARDS, null));
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: ScopedPropertiesBridge closes write and read before rethrow with fatal prioritized
            properties.closeAndRethrow(failure);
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
        return AgentProfileCatalog.defaultAgentId();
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
        if (AgentProfileCatalog.profile(agentId).isEmpty()) {
            return false;
        }
        inferredAgentId = agentId;
        return true;
    }

    /** Returns whether the given settings key/value pair is safe for portable profile transfer. */
    static boolean isPortableEntry(final String key, final String value) {
        if (key == null || key.isBlank()) {
            return false;
        }
        if (AGENT_ID.equals(key)) {
            return value != null && !AgentProfileCatalog.CUSTOM_AGENT_ID.equals(value.strip());
        }
        return PORTABLE_KEYS.contains(key);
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
     * Returns whether the given custom command matches the locally approved command hash.
     * Unapproved or externally modified commands return {@code false} so the controller prompts
     * the user before spawning the subprocess.
     *
     * @param command the custom command line to verify
     * @return {@code true} if the command matches the locally approved hash
     */
    public synchronized boolean isCustomCommandApproved(final String command) {
        final String normalized = normalizeStored(command);
        if (normalized == null || approvedCustomCommandHash == null) {
            return false;
        }
        return approvedCustomCommandHash.equals(sha256Hex(normalized));
    }

    /**
     * Records explicit local user approval for the given custom command.
     *
     * @param command the custom command line approved by the user
     */
    public synchronized void approveCustomCommand(final String command) {
        final String normalized = normalizeStored(command);
        if (normalized == null) {
            approvedCustomCommandHash = null;
            deleteApprovedCustomCommandHash();
            return;
        }
        final String hash = sha256Hex(normalized);
        approvedCustomCommandHash = hash;
        writeApprovedCustomCommandHash(hash);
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
     * Returns the configured MCP tool exposure shape for ACP sessions.
     *
     * @return one of {@code grouped}, {@code minimal}, {@code flat}, or {@code server}
     */
    public synchronized String mcpToolShape() {
        return mcpToolShapeSnapshot;
    }

    /**
     * Persists the MCP tool exposure shape for ACP sessions.
     *
     * @param shape one of {@code grouped}, {@code minimal}, {@code flat}, or {@code server}
     * @return {@code true} if persistence succeeded
     */
    public synchronized boolean writeMcpToolShape(final String shape) {
        final String next = normalizeMcpToolShape(shape);
        final String previous = mcpToolShapeSnapshot;
        try {
            write(MCP_TOOL_SHAPE, DEFAULT_MCP_TOOL_SHAPE.equals(next) ? null : next);
        } catch (PluginConfigException failure) {
            try {
                write(MCP_TOOL_SHAPE, DEFAULT_MCP_TOOL_SHAPE.equals(previous) ? null : previous);
            } catch (PluginConfigException rollbackFailure) {
                logger.warn("Turboism ACP MCP tool shape rollback could not be persisted");
            }
            return false;
        }
        mcpToolShapeSnapshot = next;
        return true;
    }

    private static String normalizeMcpToolShape(final String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_MCP_TOOL_SHAPE;
        }
        final String normalized = raw.strip().toLowerCase(java.util.Locale.ROOT);
        return ALLOWED_MCP_TOOL_SHAPES.contains(normalized) ? normalized : DEFAULT_MCP_TOOL_SHAPE;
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
                && !AgentProfileCatalog.CUSTOM_AGENT_ID.equals(nextAgentId)
                && AgentProfileCatalog.profile(nextAgentId).isEmpty()) {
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
                        && (!AgentProfileCatalog.CUSTOM_AGENT_ID.equals(nextAgentId)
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
        approveCustomCommand(nextCommand);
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
        properties.close();
    }

    /**
     * Handles quick commands.
     *
     * @return the result
     */
    public synchronized List<AcpQuickCommand> quickCommands() {
        return AcpQuickCommand.decode(read(QUICK_COMMANDS, null));
    }

    /**
     * Handles save quick commands.
     *
     * @param commands the commands
     * @return the result
     */
    public synchronized boolean saveQuickCommands(final List<AcpQuickCommand> commands) {
        try {
            write(QUICK_COMMANDS, AcpQuickCommand.encode(commands));
            return true;
        } catch (PluginConfigException failure) {
            return false;
        }
    }

    /**
     * Returns persisted custom model IDs for one agent in insertion order.
     *
     * @param agentId agent profile identifier
     * @return immutable custom model IDs
     */
    public synchronized List<String> customModels(final String agentId) {
        final String agent = customModelAgentKey(agentId);
        if (agent == null) return List.of();
        return customModelsCache.computeIfAbsent(agent, key -> decodeCustomModels(read(customModelsKey(key), null)));
    }

    /**
     * Adds a validated custom model ID for one agent and persists the updated list.
     *
     * @param agentId agent profile identifier
     * @param modelId custom model identifier
     * @return {@code true} when the model is stored or already present
     */
    public synchronized boolean addCustomModel(final String agentId, final String modelId) {
        final String agent = customModelAgentKey(agentId);
        if (agent == null || !NativeCustomModelDiscovery.isValidModelId(modelId)) return false;
        final List<String> current = customModels(agent);
        if (current.contains(modelId)) return true;
        if (current.size() >= MAX_CUSTOM_MODELS_PER_AGENT) return false;
        final ArrayList<String> next = new ArrayList<>(current);
        next.add(modelId);
        return persistCustomModels(agent, List.copyOf(next));
    }

    /**
     * Removes a custom model ID for one agent and persists the updated list.
     *
     * @param agentId agent profile identifier
     * @param modelId custom model identifier
     * @return {@code true} when an existing entry was removed
     */
    public synchronized boolean removeCustomModel(final String agentId, final String modelId) {
        final String agent = customModelAgentKey(agentId);
        if (agent == null || modelId == null) return false;
        final List<String> current = customModels(agent);
        if (!current.contains(modelId)) return false;
        final ArrayList<String> next = new ArrayList<>(current);
        next.remove(modelId);
        return persistCustomModels(agent, List.copyOf(next));
    }

    private static String customModelAgentKey(final String agentId) {
        if (agentId == null) return null;
        final String value = agentId.strip();
        return AGENT_KEY_PATTERN.matcher(value).matches() ? value : null;
    }

    private static String customModelsKey(final String agentId) {
        return CUSTOM_MODELS_PREFIX + agentId;
    }

    private static List<String> decodeCustomModels(final String raw) {
        if (raw == null || raw.isBlank() || raw.length() > MAX_CUSTOM_MODEL_STORAGE_CHARS) return List.of();
        final ArrayList<String> models = new ArrayList<>();
        try {
            for (Object item : Json.parseArray(raw)) {
                if (!(item instanceof String text) || !NativeCustomModelDiscovery.isValidModelId(text)) continue;
                if (models.size() >= MAX_CUSTOM_MODELS_PER_AGENT) break;
                if (!models.contains(text)) models.add(text);
            }
        } catch (RuntimeException malformed) {
            return List.of();
        }
        return List.copyOf(models);
    }

    private boolean persistCustomModels(final String agentId, final List<String> next) {
        final String key = customModelsKey(agentId);
        final String previousRaw = read(key, null);
        final String encoded = Json.stringify(next);
        if (encoded.length() > MAX_CUSTOM_MODEL_STORAGE_CHARS) return false;
        try {
            write(key, encoded);
        } catch (PluginConfigException failure) {
            try {
                write(key, previousRaw);
            } catch (PluginConfigException rollbackFailure) {
                logger.warn("Turboism ACP custom model rollback could not be persisted");
            }
            return false;
        }
        customModelsCache.put(agentId, next);
        return true;
    }

    /**
     * Keeps the card layout for users without an explicit preference.
     *
     * @return whether tool calls render as cards
     */
    public synchronized boolean toolCards() {
        return toolCardsSnapshot;
    }

    /**
     * Saves the display preference independently of pending agent edits.
     *
     * @param enabled whether tool calls render as cards
     * @return true when persistence succeeds; false otherwise
     */
    public synchronized boolean writeToolCards(final boolean enabled) {
        try {
            write(TOOL_CARDS, Boolean.toString(enabled));
        } catch (PluginConfigException failure) {
            return false;
        }
        toolCardsSnapshot = enabled;
        return true;
    }

    private void write(final String key, final String value) throws PluginConfigException {
        properties.writeString(key, value);
    }

    private String read(final String key, final String fallback) {
        return properties.readString(key, fallback);
    }

    private String readApprovedCustomCommandHash() {
        if (approvalHashFile == null || !Files.isRegularFile(approvalHashFile)) {
            return null;
        }
        try {
            final String content =
                    Files.readString(approvalHashFile, StandardCharsets.UTF_8).strip();
            if (content.length() != 64) {
                return null;
            }
            for (int i = 0; i < content.length(); i++) {
                final char ch = content.charAt(i);
                final boolean hex = (ch >= '0' && ch <= '9') || (ch >= 'a' && ch <= 'f');
                if (!hex) {
                    return null;
                }
            }
            return content;
        } catch (IOException failure) {
            logger.warn("Turboism ACP custom command approval state could not be read");
            return null;
        }
    }

    private void writeApprovedCustomCommandHash(final String hash) {
        if (approvalHashFile == null) {
            return;
        }
        final String payload = hash + "\n";
        try {
            PluginAtomicFiles.writeString(approvalHashFile, payload);
        } catch (IOException atomicFailure) {
            try {
                final Path parent =
                        approvalHashFile.toAbsolutePath().normalize().getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.writeString(approvalHashFile, payload, StandardCharsets.UTF_8);
            } catch (IOException failure) {
                logger.warn("Turboism ACP custom command approval state could not be persisted");
            }
        }
    }

    private void deleteApprovedCustomCommandHash() {
        if (approvalHashFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(approvalHashFile);
        } catch (IOException failure) {
            logger.warn("Turboism ACP custom command approval state could not be cleared");
        }
    }

    private static String sha256Hex(final String value) {
        return PluginSha256.hex(value);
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
