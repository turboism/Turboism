package dev.turboism.plugin.mcp.support;

import dev.turboism.plugin.mcp.transport.McpHttpServer;
import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;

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

    private static final String SETTINGS_TAB_ID = "mcp";
    private static final String CONTROL_NOTE_ID = "mcp.note";
    private static final String CONTROL_REQUESTS_PER_MINUTE_ID = "mcp.requestsPerMinute";
    private static final String CONTROL_SESSION_IDLE_TIMEOUT_ID = "mcp.sessionIdleTimeoutMinutes";
    private static final String CONTROL_REQUIRE_AUTH_FOR_READ_ID = "mcp.requireAuthForRead";
    private static final String CONTROL_PORT_ID = "mcp.port";

    private static final int ORDER_NOTE = 10;
    private static final int ORDER_REQUESTS_PER_MINUTE = 20;
    private static final int ORDER_SESSION_IDLE_TIMEOUT = 30;
    private static final int ORDER_REQUIRE_AUTH_FOR_READ = 40;
    private static final int ORDER_PORT = 50;
    private static final int NUMERIC_FIELD_COLUMNS = 8;

    private static final String I18N_TITLE = "settings.title";
    private static final String I18N_NOTE = "settings.note";
    private static final String I18N_REQUESTS_PER_MINUTE = "settings.requests-per-minute";
    private static final String I18N_SESSION_IDLE_TIMEOUT = "settings.session-idle-timeout-minutes";
    private static final String I18N_REQUIRE_AUTH_FOR_READ = "settings.require-auth-for-read";
    private static final String I18N_PORT = "settings.port";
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
                McpHttpServer.DEFAULT_REQUESTS_PER_MINUTE,
                McpHttpServer.MIN_REQUESTS_PER_MINUTE,
                McpHttpServer.MAX_REQUESTS_PER_MINUTE);
    }

    /**
     * Handles session idle timeout minutes.
     *
     * @return the result
     */
    public int sessionIdleTimeoutMinutes() {
        return readBoundedInt(
                KEY_SESSION_IDLE_TIMEOUT_MINUTES,
                McpHttpServer.DEFAULT_SESSION_IDLE_TIMEOUT_MINUTES,
                McpHttpServer.MIN_SESSION_IDLE_TIMEOUT_MINUTES,
                McpHttpServer.MAX_SESSION_IDLE_TIMEOUT_MINUTES);
    }

    /**
     * Handles require auth for read.
     *
     * @return the result
     */
    public boolean requireAuthForRead() {
        if (!configReady) {
            return McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ;
        }
        try {
            final PluginConfigRegistry config = context.config();
            if (config == null) {
                return McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ;
            }
            return config.readString(CONFIG_FILE, KEY_REQUIRE_AUTH_FOR_READ)
                    .map(String::strip)
                    .map(McpPluginSettings::parseBoolean)
                    .orElse(McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ);
        } catch (RuntimeException failure) {
            return McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ;
        }
    }

    /**
     * Handles port.
     *
     * @return the result
     */
    public int port() {
        return readBoundedInt(KEY_PORT, McpHttpServer.DEFAULT_PORT, McpHttpServer.MIN_PORT, McpHttpServer.MAX_PORT);
    }

    /** Builds the Plugin Settings contributions for this plugin. */
    List<SettingsContribution> buildContributions(final PluginLocalization localization) {
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, localization.text(I18N_TITLE, "MCP Server"));
        final String invalidTitle = localization.text(I18N_INVALID_TITLE, "Invalid MCP Setting");
        return List.of(
                new SettingsContribution(
                        CONTROL_NOTE_ID,
                        tab,
                        OptionalInt.of(ORDER_NOTE),
                        new SettingsControl.Note(
                                CONTROL_NOTE_ID,
                                localization.text(
                                        I18N_NOTE,
                                        "Rate limit, session idle timeout, and read authentication apply immediately."
                                                + " Port changes apply after restarting the plugin or Cubism."))),
                boundedIntContribution(
                        tab,
                        ORDER_REQUESTS_PER_MINUTE,
                        CONTROL_REQUESTS_PER_MINUTE_ID,
                        localization.text(I18N_REQUESTS_PER_MINUTE, "Requests per minute (10-12000)"),
                        McpHttpServer.MIN_REQUESTS_PER_MINUTE,
                        McpHttpServer.MAX_REQUESTS_PER_MINUTE,
                        invalidTitle,
                        localization.text(I18N_INVALID_REQUESTS_PER_MINUTE, "Enter an integer between 10 and 12000."),
                        this::requestsPerMinute,
                        value -> saveInt(KEY_REQUESTS_PER_MINUTE, value, true)),
                boundedIntContribution(
                        tab,
                        ORDER_SESSION_IDLE_TIMEOUT,
                        CONTROL_SESSION_IDLE_TIMEOUT_ID,
                        localization.text(I18N_SESSION_IDLE_TIMEOUT, "Session idle timeout in minutes (1-240)"),
                        McpHttpServer.MIN_SESSION_IDLE_TIMEOUT_MINUTES,
                        McpHttpServer.MAX_SESSION_IDLE_TIMEOUT_MINUTES,
                        invalidTitle,
                        localization.text(I18N_INVALID_SESSION_IDLE_TIMEOUT, "Enter an integer between 1 and 240."),
                        this::sessionIdleTimeoutMinutes,
                        value -> saveInt(KEY_SESSION_IDLE_TIMEOUT_MINUTES, value, true)),
                new SettingsContribution(
                        CONTROL_REQUIRE_AUTH_FOR_READ_ID,
                        tab,
                        OptionalInt.of(ORDER_REQUIRE_AUTH_FOR_READ),
                        new SettingsControl.Toggle(
                                CONTROL_REQUIRE_AUTH_FOR_READ_ID,
                                localization.text(
                                        I18N_REQUIRE_AUTH_FOR_READ,
                                        "Require Bearer token for read calls, resource reads, and discovery"),
                                SettingsBinding.of(this::requireAuthForRead, this::saveRequireAuthForRead))),
                boundedIntContribution(
                        tab,
                        ORDER_PORT,
                        CONTROL_PORT_ID,
                        localization.text(I18N_PORT, "Loopback HTTP port (0 for ephemeral, 1-65535; restart required)"),
                        McpHttpServer.MIN_PORT,
                        McpHttpServer.MAX_PORT,
                        invalidTitle,
                        localization.text(I18N_INVALID_PORT, "Enter an integer between 0 and 65535."),
                        this::port,
                        value -> saveInt(KEY_PORT, value, false)));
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

    private SettingsContribution boundedIntContribution(
            final SettingsTab tab,
            final int order,
            final String controlId,
            final String label,
            final int min,
            final int max,
            final String errorTitle,
            final String errorMessage,
            final java.util.function.IntSupplier getter,
            final java.util.function.IntConsumer setter) {
        final SettingsChangeValidator<String> validator =
                (previous, proposed) -> parseBoundedIntOrNull(proposed, min, max) != null
                        ? SettingsChangeDecision.allow()
                        : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        return new SettingsContribution(
                controlId,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        controlId,
                        label,
                        NUMERIC_FIELD_COLUMNS,
                        SettingsBinding.of(() -> Integer.toString(getter.getAsInt()), raw -> {
                            final Integer parsed = parseBoundedIntOrNull(raw, min, max);
                            if (parsed != null) {
                                setter.accept(parsed);
                            }
                        }),
                        validator));
    }

    private void saveInt(final String key, final int value, final boolean liveRuntime) {
        writeString(key, Integer.toString(value));
        if (liveRuntime) {
            onRuntimeSettingsChanged.run();
        }
    }

    private void saveRequireAuthForRead(final Boolean value) {
        final boolean enabled = value != null ? value : McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ;
        writeString(KEY_REQUIRE_AUTH_FOR_READ, Boolean.toString(enabled));
        onRuntimeSettingsChanged.run();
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

    static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            final int parsed = Integer.parseInt(raw.strip());
            return parsed >= min && parsed <= max ? parsed : null;
        } catch (NumberFormatException failure) {
            return null;
        }
    }

    private static boolean parseBoolean(final String raw) {
        if ("true".equalsIgnoreCase(raw)) {
            return true;
        }
        if ("false".equalsIgnoreCase(raw)) {
            return false;
        }
        return McpHttpServer.DEFAULT_REQUIRE_AUTH_FOR_READ;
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
