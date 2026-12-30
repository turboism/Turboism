package dev.turboism.plugin.uitheme.service;

import dev.turboism.plugin.settingsbinding.ConfigRevisionBridge;
import dev.turboism.sdk.appearance.DeformerPart;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;

/** Typed persisted selection for the UI theme plugin. */
public final class ThemeSelectionConfig implements ThemeSelectionService.SelectionStore {

    /** Config id. */
    public static final String CONFIG_ID = "ui-theme.selection";
    /** Config path. */
    public static final String CONFIG_PATH = "ui-theme/selection.cfg";
    /** Native id. */
    public static final String NATIVE_ID = dev.turboism.sdk.appearance.AppearanceRequest.NATIVE_ID;

    private static final int MAX_COLOR_LENGTH = 64;
    private static final String COLOR_START = "#";
    private static final ConfigKey<List<String>> NATIVE_COLORS = new ConfigKey<>(
            CONFIG_ID,
            "native-deformers",
            List.of(),
            ConfigCodecs.boundedStringList(DeformerPart.values().length, MAX_COLOR_LENGTH),
            true);
    private static final ConfigKey<List<String>> SELECTED_THEME =
            new ConfigKey<>(CONFIG_ID, "selected-theme", List.of(), ConfigCodecs.boundedStringList(1, 128), true);
    private static final ConfigSchema SCHEMA =
            new ConfigSchema(CONFIG_ID, CONFIG_PATH, 1, List.of(SELECTED_THEME, NATIVE_COLORS));
    private volatile Map<String, String> nativeColors = Map.of();

    private final ConfigRevisionBridge bridge;
    private Optional<String> selectedThemeId = Optional.empty();
    private boolean initialized;

    /**
     * Creates a new {@code ThemeSelectionConfig} instance.
     *
     * @param registry the registry
     */
    public ThemeSelectionConfig(final PluginConfigRegistry registry) {
        this.bridge = new ConfigRevisionBridge(Objects.requireNonNull(registry, "registry"));
    }

    /**
     * Registers the selection schema and loads the persisted selection, making this store usable.
     *
     * <p>Must complete before any other method: reading or writing the selection beforehand throws
     * {@link IllegalStateException}. The sentinel {@value #NATIVE_ID} is read back as no selection.
     *
     * @return a stage completing once the selection has been loaded; it completes exceptionally with
     *     {@link IllegalStateException} if the config is unavailable or holds more than one value
     */
    public CompletionStage<Void> initialize() {
        return bridge.registerSchema(SCHEMA, List.of())
                .thenCompose(ignored -> bridge.readResultAsync(SELECTED_THEME))
                .thenAccept(this::acceptRead)
                .thenCompose(ignored -> bridge.readResultAsync(NATIVE_COLORS))
                .thenAccept(read -> {
                    if (read.error().isPresent()) throw new IllegalStateException("Native color config is unavailable");
                    final var colors = new LinkedHashMap<String, String>();
                    for (String entry : read.value().value()) {
                        final int index = entry.indexOf(COLOR_START);
                        if (index > 0) colors.put(entry.substring(0, index), entry.substring(index));
                    }
                    nativeColors = Map.copyOf(colors);
                });
    }

    Map<String, String> nativeColors() {
        requireInitialized();
        return nativeColors;
    }

    void saveNativeColors(Map<String, String> values) {
        final var colors = new LinkedHashMap<String, String>();
        DeformerPart.read(values).forEach((part, color) -> colors.put(part.key(), part.format(color)));
        write(
                NATIVE_COLORS,
                colors.entrySet().stream()
                        .map(entry -> entry.getKey() + entry.getValue())
                        .toList());
        nativeColors = Map.copyOf(colors);
    }

    @Override
    public Optional<String> selectedThemeId() {
        requireInitialized();
        return selectedThemeId;
    }

    @Override
    public void saveSelectedThemeId(final String themeId) {
        if (themeId == null || themeId.isBlank() || themeId.length() > 128) {
            throw new IllegalArgumentException("themeId must be bounded non-blank text");
        }
        write(SELECTED_THEME, List.of(themeId));
        selectedThemeId = Optional.of(themeId);
    }

    @Override
    public void clearSelectedThemeId() {
        write(SELECTED_THEME, List.of());
        selectedThemeId = Optional.empty();
    }

    private void acceptRead(final ConfigReadResult<List<String>> read) {
        if (read.error().isPresent()) {
            throw new IllegalStateException("theme selection config is unavailable: "
                    + read.error().orElseThrow().code());
        }
        final List<String> value = read.value().value();
        if (value.size() > 1) {
            throw new IllegalStateException("theme selection config contains multiple values");
        }
        selectedThemeId = value.stream().findFirst().filter(candidate -> !NATIVE_ID.equals(candidate));
        initialized = true;
    }

    private synchronized void write(final ConfigKey<List<String>> key, final List<String> value) {
        requireInitialized();
        final ConfigWriteResult result = bridge.writeResult(key, value);
        if (result == null || !result.written()) {
            final String code = result == null
                    ? "UNAVAILABLE"
                    : result.error().map(error -> error.code().name()).orElse("UNKNOWN");
            throw new IllegalStateException("could not persist theme selection: " + code);
        }
    }

    private void requireInitialized() {
        if (!initialized) {
            throw new IllegalStateException("theme selection config is not initialized");
        }
    }
}
