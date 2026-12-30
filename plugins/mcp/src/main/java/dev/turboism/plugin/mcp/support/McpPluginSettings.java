package dev.turboism.plugin.mcp.support;

import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Persists user-configurable MCP server preferences and contributes them to Plugin Settings.
 *
 * <p>Rate limit, session idle timeout, and read-authentication updates notify the running server
 * immediately. Port updates persist for the next plugin or host restart.</p>
 */
public final class McpPluginSettings {

    static final String CONFIG_FILE = "mcp.properties";
    static final String KEY_REQUESTS_PER_MINUTE = "requestsPerMinute";
    static final String KEY_SESSION_IDLE_TIMEOUT_MINUTES = "sessionIdleTimeoutMinutes";
    static final String KEY_REQUIRE_AUTH_FOR_READ = "requireAuthForRead";
    static final String KEY_PORT = "port";
    static final String KEY_AUTO_PORT_FALLBACK = "autoPortFallback";
    static final String KEY_DEFAULT_TOOL_SHAPE = "defaultToolShape";
    static final String KEY_DEFAULT_TOOL_SCOPE = "defaultToolScope";
    static final String KEY_DEFAULT_STRICT_SCOPE = "defaultStrictScope";

    private static final String SETTINGS_TAB_ID = "mcp";
    private static final String CONTROL_NOTE_ID = "mcp.note";
    private static final String CONTROL_REQUESTS_PER_MINUTE_ID = "mcp.requestsPerMinute";
    private static final String CONTROL_SESSION_IDLE_TIMEOUT_ID = "mcp.sessionIdleTimeoutMinutes";
    private static final String CONTROL_REQUIRE_AUTH_FOR_READ_ID = "mcp.requireAuthForRead";
    private static final String CONTROL_PORT_ID = "mcp.port";
    private static final String CONTROL_AUTO_PORT_FALLBACK_ID = "mcp.autoPortFallback";
    private static final String CONTROL_DEFAULT_TOOL_SHAPE_ID = "mcp.defaultToolShape";
    private static final String CONTROL_DEFAULT_TOOL_SCOPE_ID = "mcp.defaultToolScope";
    private static final String CONTROL_DEFAULT_STRICT_SCOPE_ID = "mcp.defaultStrictScope";

    private static final int ORDER_NOTE = 10;
    private static final int ORDER_REQUESTS_PER_MINUTE = 20;
    private static final int ORDER_SESSION_IDLE_TIMEOUT = 30;
    private static final int ORDER_REQUIRE_AUTH_FOR_READ = 40;
    private static final int ORDER_PORT = 50;
    private static final int ORDER_AUTO_PORT_FALLBACK = 60;
    private static final int ORDER_DEFAULT_TOOL_SHAPE = 70;
    private static final int ORDER_DEFAULT_TOOL_SCOPE = 80;
    private static final int ORDER_DEFAULT_STRICT_SCOPE = 90;
    private static final int NUMERIC_FIELD_COLUMNS = 8;

    private static final String I18N_TITLE = "settings.title";
    private static final String I18N_NOTE = "settings.note";
    private static final String I18N_REQUESTS_PER_MINUTE = "settings.requests-per-minute";
    private static final String I18N_SESSION_IDLE_TIMEOUT = "settings.session-idle-timeout-minutes";
    private static final String I18N_REQUIRE_AUTH_FOR_READ = "settings.require-auth-for-read";
    private static final String I18N_PORT = "settings.port";
    private static final String I18N_AUTO_PORT_FALLBACK = "settings.auto-port-fallback";
    private static final String I18N_DEFAULT_TOOL_SHAPE = "settings.default-tool-shape";
    private static final String I18N_DEFAULT_TOOL_SCOPE = "settings.default-tool-scope";
    private static final String I18N_DEFAULT_STRICT_SCOPE = "settings.default-strict-scope";
    private static final String I18N_INVALID_TITLE = "settings.invalid.title";
    private static final String I18N_INVALID_REQUESTS_PER_MINUTE = "settings.invalid.requests-per-minute";
    private static final String I18N_INVALID_SESSION_IDLE_TIMEOUT = "settings.invalid.session-idle-timeout-minutes";
    private static final String I18N_INVALID_PORT = "settings.invalid.port";

    private final PluginContext context;
    private final PluginLogger logger;
    private final Runnable onRuntimeSettingsChanged;
    private final List<Registration> scopeRegistrations = new ArrayList<>();
    private final List<Registration> controlRegistrations = new ArrayList<>();
    private boolean configReady;

    /**
     * Creates a new {@code McpPluginSettings} instance.
     *
     * @param context the context
     * @param onRuntimeSettingsChanged the on runtime settings changed
     */
    public McpPluginSettings(final PluginContext context, final Runnable onRuntimeSettingsChanged) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.onRuntimeSettingsChanged = Objects.requireNonNull(onRuntimeSettingsChanged, "onRuntimeSettingsChanged");
    }

    /** Opens plugin config scopes and contributes MCP controls to Plugin Settings when available. */
    public synchronized void enable() {
        openConfigScopes();
        contributeControls();
    }

    /** Releases all contributed settings controls and config scopes. */
    public synchronized void disable() {
        closeRegistrations(controlRegistrations);
        closeRegistrations(scopeRegistrations);
        configReady = false;
    }

    /**
     * Handles requests per minute.
     *
     * @return the result
     */
    public int requestsPerMinute() {
        return readBoundedInt(
                KEY_REQUESTS_PER_MINUTE,
                McpServerDefaults.DEFAULT_REQUESTS_PER_MINUTE,
                McpServerDefaults.MIN_REQUESTS_PER_MINUTE,
                McpServerDefaults.MAX_REQUESTS_PER_MINUTE);
    }

    /**
     * Handles session idle timeout minutes.
     *
     * @return the result
     */
    public int sessionIdleTimeoutMinutes() {
        return readBoundedInt(
                KEY_SESSION_IDLE_TIMEOUT_MINUTES,
                McpServerDefaults.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES,
                McpServerDefaults.MIN_SESSION_IDLE_TIMEOUT_MINUTES,
                McpServerDefaults.MAX_SESSION_IDLE_TIMEOUT_MINUTES);
    }

    /**
     * Handles require auth for read.
     *
     * @return the result
     */
    public boolean requireAuthForRead() {
        return readBoolean(KEY_REQUIRE_AUTH_FOR_READ, McpServerDefaults.DEFAULT_REQUIRE_AUTH_FOR_READ);
    }

    /**
     * Handles port.
     *
     * @return the result
     */
    public int port() {
        return readBoundedInt(
                KEY_PORT, McpServerDefaults.DEFAULT_PORT, McpServerDefaults.MIN_PORT, McpServerDefaults.MAX_PORT);
    }

    /**
     * Reports whether port binding automatically falls back to consecutive loopback ports when occupied.
     *
     * @return {@code true} if automatic port fallback is enabled
     */
    public boolean autoPortFallback() {
        return readBoolean(KEY_AUTO_PORT_FALLBACK, McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK);
    }

    /**
     * Returns the persisted default MCP tool exposure shape wire name ({@code flat}, {@code grouped}, or
     * {@code minimal}), falling back to {@link McpServerDefaults#DEFAULT_TOOL_SHAPE} when absent or invalid.
     *
     * @return validated tool shape wire name
     */
    public String defaultToolShape() {
        return readAllowedString(
                KEY_DEFAULT_TOOL_SHAPE, McpServerDefaults.TOOL_SHAPES, McpServerDefaults.DEFAULT_TOOL_SHAPE);
    }

    /**
     * Returns the persisted default MCP capability scope wire name ({@code all}, {@code read_only},
     * {@code modeling}, {@code animation}, or {@code authoring}), falling back to
     * {@link McpServerDefaults#DEFAULT_TOOL_SCOPE} when absent or invalid.
     *
     * @return validated capability scope wire name
     */
    public String defaultToolScope() {
        return readAllowedString(
                KEY_DEFAULT_TOOL_SCOPE, McpServerDefaults.TOOL_SCOPES, McpServerDefaults.DEFAULT_TOOL_SCOPE);
    }

    /**
     * Reports whether strict capability-scope enforcement is enabled by default for generated client configs.
     *
     * @return {@code true} if strict scope is enabled by default
     */
    public boolean defaultStrictScope() {
        return readBoolean(KEY_DEFAULT_STRICT_SCOPE, McpServerDefaults.DEFAULT_STRICT_SCOPE);
    }

    /** Builds the Plugin Settings contributions for this plugin. */
    List<SettingsContribution> buildContributions(final PluginLocalization localization) {
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, localization.text(I18N_TITLE, "MCP Server"));
        final SettingsContributionSupport support = new SettingsContributionSupport(tab, SETTINGS_TAB_ID + ".");
        final String invalidTitle = localization.text(I18N_INVALID_TITLE, "Invalid MCP Setting");
        final List<SettingsControl.Option> toolShapeOptions = List.of(
                new SettingsControl.Option("flat", localization.text("policy.shape.flat", "Flat (full catalog)")),
                new SettingsControl.Option(
                        "grouped", localization.text("policy.shape.grouped", "Grouped (domain families)")),
                new SettingsControl.Option(
                        "minimal", localization.text("policy.shape.minimal", "Minimal (discovery + dispatch)")));
        final List<SettingsControl.Option> toolScopeOptions = List.of(
                new SettingsControl.Option("all", localization.text("policy.scope.all", "All capabilities")),
                new SettingsControl.Option("read_only", localization.text("policy.scope.read-only", "Read-only")),
                new SettingsControl.Option("modeling", localization.text("policy.scope.modeling", "Modeling")),
                new SettingsControl.Option("animation", localization.text("policy.scope.animation", "Animation")),
                new SettingsControl.Option("authoring", localization.text("policy.scope.authoring", "Authoring")));
        return List.of(
                support.note(
                        ORDER_NOTE,
                        CONTROL_NOTE_ID,
                        localization.text(
                                I18N_NOTE,
                                "Rate limit, session idle timeout, and read authentication apply immediately."
                                        + " Port changes apply after restarting the plugin or Cubism.")),
                support.boundedIntText(
                        ORDER_REQUESTS_PER_MINUTE,
                        CONTROL_REQUESTS_PER_MINUTE_ID,
                        localization.text(I18N_REQUESTS_PER_MINUTE, "Requests per minute (10-12000)"),
                        NUMERIC_FIELD_COLUMNS,
                        McpServerDefaults.MIN_REQUESTS_PER_MINUTE,
                        McpServerDefaults.MAX_REQUESTS_PER_MINUTE,
                        McpServerDefaults.DEFAULT_REQUESTS_PER_MINUTE,
                        invalidTitle,
                        localization.text(I18N_INVALID_REQUESTS_PER_MINUTE, "Enter an integer between 10 and 12000."),
                        this::requestsPerMinute,
                        value -> saveInt(KEY_REQUESTS_PER_MINUTE, value, true)),
                support.boundedIntText(
                        ORDER_SESSION_IDLE_TIMEOUT,
                        CONTROL_SESSION_IDLE_TIMEOUT_ID,
                        localization.text(I18N_SESSION_IDLE_TIMEOUT, "Session idle timeout in minutes (1-240)"),
                        NUMERIC_FIELD_COLUMNS,
                        McpServerDefaults.MIN_SESSION_IDLE_TIMEOUT_MINUTES,
                        McpServerDefaults.MAX_SESSION_IDLE_TIMEOUT_MINUTES,
                        McpServerDefaults.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES,
                        invalidTitle,
                        localization.text(I18N_INVALID_SESSION_IDLE_TIMEOUT, "Enter an integer between 1 and 240."),
                        this::sessionIdleTimeoutMinutes,
                        value -> saveInt(KEY_SESSION_IDLE_TIMEOUT_MINUTES, value, true)),
                support.toggle(
                        ORDER_REQUIRE_AUTH_FOR_READ,
                        CONTROL_REQUIRE_AUTH_FOR_READ_ID,
                        localization.text(
                                I18N_REQUIRE_AUTH_FOR_READ,
                                "Require Bearer token for read calls, resource reads, and discovery"),
                        SettingsBinding.of(
                                this::requireAuthForRead,
                                this::saveRequireAuthForRead,
                                McpServerDefaults.DEFAULT_REQUIRE_AUTH_FOR_READ)),
                support.boundedIntText(
                        ORDER_PORT,
                        CONTROL_PORT_ID,
                        localization.text(I18N_PORT, "Loopback HTTP port (0 for ephemeral, 1-65535; restart required)"),
                        NUMERIC_FIELD_COLUMNS,
                        McpServerDefaults.MIN_PORT,
                        McpServerDefaults.MAX_PORT,
                        McpServerDefaults.DEFAULT_PORT,
                        invalidTitle,
                        localization.text(I18N_INVALID_PORT, "Enter an integer between 0 and 65535."),
                        this::port,
                        value -> saveInt(KEY_PORT, value, false)),
                support.toggle(
                        ORDER_AUTO_PORT_FALLBACK,
                        CONTROL_AUTO_PORT_FALLBACK_ID,
                        localization.text(
                                I18N_AUTO_PORT_FALLBACK,
                                "Automatically fall back to the next available port when occupied (restart required)"),
                        SettingsBinding.of(
                                this::autoPortFallback,
                                this::saveAutoPortFallback,
                                McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK)),
                support.choice(
                        ORDER_DEFAULT_TOOL_SHAPE,
                        CONTROL_DEFAULT_TOOL_SHAPE_ID,
                        localization.text(I18N_DEFAULT_TOOL_SHAPE, "Default client tool shape"),
                        toolShapeOptions,
                        SettingsBinding.of(
                                this::defaultToolShape,
                                this::saveDefaultToolShape,
                                McpServerDefaults.DEFAULT_TOOL_SHAPE)),
                support.choice(
                        ORDER_DEFAULT_TOOL_SCOPE,
                        CONTROL_DEFAULT_TOOL_SCOPE_ID,
                        localization.text(I18N_DEFAULT_TOOL_SCOPE, "Default client capability scope"),
                        toolScopeOptions,
                        SettingsBinding.of(
                                this::defaultToolScope,
                                this::saveDefaultToolScope,
                                McpServerDefaults.DEFAULT_TOOL_SCOPE)),
                support.toggle(
                        ORDER_DEFAULT_STRICT_SCOPE,
                        CONTROL_DEFAULT_STRICT_SCOPE_ID,
                        localization.text(
                                I18N_DEFAULT_STRICT_SCOPE, "Reject out-of-scope tool calls by default (strict scope)"),
                        SettingsBinding.of(
                                this::defaultStrictScope,
                                this::saveDefaultStrictScope,
                                McpServerDefaults.DEFAULT_STRICT_SCOPE)));
    }

    private void openConfigScopes() {
        try {
            final PluginConfigRegistry config = context.config();
            if (config == null) {
                configReady = false;
                return;
            }
            register(scopeRegistrations, config.readScope(CONFIG_FILE));
            register(scopeRegistrations, config.writeScope(CONFIG_FILE));
            configReady = true;
        } catch (RuntimeException failure) {
            closeRegistrations(scopeRegistrations);
            configReady = false;
            logger.warn("MCP plugin config scope setup failed safely: " + failure.getMessage());
        }
    }

    private void contributeControls() {
        final UiHostCapabilityService uiHost =
                context.services().find(UiHostCapabilityService.class).orElse(null);
        if (uiHost == null) {
            return;
        }
        try {
            for (final SettingsContribution contribution : buildContributions(context.localization())) {
                register(controlRegistrations, uiHost.contributeSettings(contribution));
            }
        } catch (RuntimeException failure) {
            closeRegistrations(controlRegistrations);
            logger.warn("MCP Plugin Settings registration failed safely: " + failure.getMessage());
        }
    }

    private void saveInt(final String key, final int value, final boolean liveRuntime) {
        writeString(key, Integer.toString(value));
        if (liveRuntime) {
            onRuntimeSettingsChanged.run();
        }
    }

    private void saveRequireAuthForRead(final Boolean value) {
        final boolean enabled = value != null ? value : McpServerDefaults.DEFAULT_REQUIRE_AUTH_FOR_READ;
        writeString(KEY_REQUIRE_AUTH_FOR_READ, Boolean.toString(enabled));
        onRuntimeSettingsChanged.run();
    }

    private void saveAutoPortFallback(final Boolean value) {
        final boolean enabled = value != null ? value : McpServerDefaults.DEFAULT_AUTO_PORT_FALLBACK;
        writeString(KEY_AUTO_PORT_FALLBACK, Boolean.toString(enabled));
    }

    private void saveDefaultToolShape(final String value) {
        writeString(
                KEY_DEFAULT_TOOL_SHAPE,
                normalizeAllowedString(value, McpServerDefaults.TOOL_SHAPES, McpServerDefaults.DEFAULT_TOOL_SHAPE));
    }

    private void saveDefaultToolScope(final String value) {
        writeString(
                KEY_DEFAULT_TOOL_SCOPE,
                normalizeAllowedString(value, McpServerDefaults.TOOL_SCOPES, McpServerDefaults.DEFAULT_TOOL_SCOPE));
    }

    private void saveDefaultStrictScope(final Boolean value) {
        final boolean enabled = value != null ? value : McpServerDefaults.DEFAULT_STRICT_SCOPE;
        writeString(KEY_DEFAULT_STRICT_SCOPE, Boolean.toString(enabled));
    }

    private void writeString(final String key, final String value) {
        if (!configReady) {
            return;
        }
        final PluginConfigRegistry config = context.config();
        if (config == null) {
            return;
        }
        try {
            config.writeString(CONFIG_FILE, key, value);
        } catch (PluginConfigException failure) {
            throw new IllegalStateException("Could not save MCP preference " + key, failure);
        }
    }

    private int readBoundedInt(final String key, final int defaultValue, final int min, final int max) {
        if (!configReady) {
            return defaultValue;
        }
        try {
            final PluginConfigRegistry config = context.config();
            if (config == null) {
                return defaultValue;
            }
            return config.readString(CONFIG_FILE, key)
                    .map(raw -> parseBoundedIntOrNull(raw, min, max))
                    .orElse(defaultValue);
        } catch (RuntimeException failure) {
            return defaultValue;
        }
    }

    private boolean readBoolean(final String key, final boolean defaultValue) {
        if (!configReady) {
            return defaultValue;
        }
        try {
            final PluginConfigRegistry config = context.config();
            if (config == null) {
                return defaultValue;
            }
            return config.readString(CONFIG_FILE, key)
                    .map(String::strip)
                    .map(raw -> parseBoolean(raw, defaultValue))
                    .orElse(defaultValue);
        } catch (RuntimeException failure) {
            return defaultValue;
        }
    }

    private String readAllowedString(final String key, final List<String> allowedValues, final String defaultValue) {
        if (!configReady) {
            return defaultValue;
        }
        try {
            final PluginConfigRegistry config = context.config();
            if (config == null) {
                return defaultValue;
            }
            return config.readString(CONFIG_FILE, key)
                    .map(raw -> normalizeAllowedString(raw, allowedValues, defaultValue))
                    .orElse(defaultValue);
        } catch (RuntimeException failure) {
            return defaultValue;
        }
    }

    private static String normalizeAllowedString(
            final String raw, final List<String> allowedValues, final String defaultValue) {
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        final String normalized = raw.strip().toLowerCase(Locale.ROOT);
        return allowedValues.contains(normalized) ? normalized : defaultValue;
    }

    static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        return SettingsContributionSupport.parseBoundedIntOrNull(raw, min, max);
    }

    private static boolean parseBoolean(final String raw, final boolean defaultValue) {
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        return defaultValue;
    }

    private static void register(final List<Registration> bucket, final Registration registration) {
        if (registration != null) {
            bucket.add(registration);
        }
    }

    private static void closeRegistrations(final List<Registration> bucket) {
        for (int index = bucket.size() - 1; index >= 0; index--) {
            try {
                bucket.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort settings cleanup.
            }
        }
        bucket.clear();
    }
}
