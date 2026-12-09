package dev.turboism.plugin.protectedexport;

import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigError;
import dev.turboism.sdk.config.ConfigErrorCode;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigWriteResult;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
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
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Typed configuration schema and sectioned Plugin Settings controls for protected-export hardening
 * and invisible forensic watermarking.
 *
 * <p>Persists to {@value #CONFIG_PATH} under the plugin's config root, which the runtime
 * orchestrator reads on each export session so setting changes take effect immediately.</p>
 */
final class ProtectedExportSettings {

    static final String CONFIG_ID = "protected-export.hardening";
    static final String CONFIG_PATH = "protected-export/hardening.cfg";
    static final String SETTINGS_TAB_ID = "protected-export";
    static final String SECTION_HARDENING_ID = "protected-export.section.hardening";
    static final String SECTION_VISIBLE_WATERMARK_ID = "protected-export.section.visible-watermark";
    static final String SECTION_WATERMARK_ID = "protected-export.section.watermark";
    static final String SECTION_ALLOWLIST_ID = "protected-export.section.allowlist";
    static final String VISIBLE_WATERMARK_HINT_NOTE_ID = "protected-export.visible-watermark-hint-note";
    static final String WATERMARK_HINT_NOTE_ID = "protected-export.watermark-placeholders-note";

    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_WATERMARK_TEXT_LEN = 256;
    private static final int MAX_ALLOWLIST_LEN = 1024;
    private static final int MAX_MODE_LEN = 32;
    private static final int MAX_COLOR_LEN = 16;
    private static final int HEX_COLOR_DIGITS = 6;
    private static final int MIN_KEYFORMS_BUDGET = 1;
    private static final int MAX_KEYFORMS_BUDGET = 4096;
    private static final int DEFAULT_KEYFORMS_BUDGET = 128;
    private static final int MIN_VISIBLE_OPACITY = 1;
    private static final int MAX_VISIBLE_OPACITY = 100;
    private static final int DEFAULT_VISIBLE_OPACITY = 85;
    private static final int TEXT_COLUMNS_SHORT = 10;
    private static final int TEXT_COLUMNS_MEDIUM = 28;
    private static final int TEXT_COLUMNS_WIDE = 36;
    private static final int ORDER_STEP = 10;
    private static final long IO_TIMEOUT_MILLIS = 1_500L;
    private static final String CONTROL_ID_PREFIX = "protected-export.";
    private static final String HASH_PREFIX = "#";

    static final String CDI_STRIP = "STRIP";
    static final String CDI_FILTER_EXTERNAL = "FILTER_EXTERNAL";
    static final String CDI_KEEP = "KEEP";
    static final String DEFORMER_STRICT_FLATTEN = "STRICT_FLATTEN";
    static final String DEFORMER_HYBRID_OBFUSCATE = "HYBRID_OBFUSCATE";
    static final String DEFAULT_WATERMARK_PAYLOAD = "%time%-%guid%";
    static final String DEFAULT_VISIBLE_WATERMARK_TEXT = "PROTECTED - %time%";
    static final String DEFAULT_VISIBLE_WATERMARK_COLOR = "#E02424";

    static final ConfigKey<Boolean> OBFUSCATE_PARTS =
            new ConfigKey<>(CONFIG_ID, "obfuscate-parts", true, ConfigCodecs.booleanValue());
    static final ConfigKey<Boolean> FLATTEN_PART_HIERARCHY =
            new ConfigKey<>(CONFIG_ID, "flatten-part-hierarchy", true, ConfigCodecs.booleanValue());
    static final ConfigKey<String> CDI_MODE =
            new ConfigKey<>(CONFIG_ID, "cdi-mode", CDI_STRIP, ConfigCodecs.stringValue(MAX_MODE_LEN));
    static final ConfigKey<Boolean> OBFUSCATE_INTERNAL_PARAMETERS =
            new ConfigKey<>(CONFIG_ID, "obfuscate-internal-parameters", true, ConfigCodecs.booleanValue());
    static final ConfigKey<Boolean> OBFUSCATE_GLUE_IDS =
            new ConfigKey<>(CONFIG_ID, "obfuscate-glue-ids", true, ConfigCodecs.booleanValue());
    static final ConfigKey<Boolean> MERGE_ART_MESHES =
            new ConfigKey<>(CONFIG_ID, "merge-art-meshes", true, ConfigCodecs.booleanValue());
    static final ConfigKey<Boolean> SCRAMBLE_TEXTURE_ATLAS =
            new ConfigKey<>(CONFIG_ID, "scramble-texture-atlas", true, ConfigCodecs.booleanValue());
    static final ConfigKey<String> DEFORMER_MODE = new ConfigKey<>(
            CONFIG_ID, "deformer-mode", DEFORMER_HYBRID_OBFUSCATE, ConfigCodecs.stringValue(MAX_MODE_LEN));
    static final ConfigKey<Integer> MAX_KEYFORMS_PER_MESH = new ConfigKey<>(
            CONFIG_ID,
            "max-keyforms-per-mesh",
            DEFAULT_KEYFORMS_BUDGET,
            ConfigCodecs.boundedInt(MIN_KEYFORMS_BUDGET, MAX_KEYFORMS_BUDGET));
    static final ConfigKey<Boolean> VISIBLE_WATERMARK_ENABLED =
            new ConfigKey<>(CONFIG_ID, "visible-watermark-enabled", false, ConfigCodecs.booleanValue());
    static final ConfigKey<String> VISIBLE_WATERMARK_TEXT = new ConfigKey<>(
            CONFIG_ID,
            "visible-watermark-text",
            DEFAULT_VISIBLE_WATERMARK_TEXT,
            ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    static final ConfigKey<String> VISIBLE_WATERMARK_COLOR = new ConfigKey<>(
            CONFIG_ID,
            "visible-watermark-color",
            DEFAULT_VISIBLE_WATERMARK_COLOR,
            ConfigCodecs.stringValue(MAX_COLOR_LEN));
    static final ConfigKey<Integer> VISIBLE_WATERMARK_OPACITY = new ConfigKey<>(
            CONFIG_ID,
            "visible-watermark-opacity",
            DEFAULT_VISIBLE_OPACITY,
            ConfigCodecs.boundedInt(MIN_VISIBLE_OPACITY, MAX_VISIBLE_OPACITY));
    static final ConfigKey<Boolean> WATERMARK_ENABLED =
            new ConfigKey<>(CONFIG_ID, "watermark-enabled", false, ConfigCodecs.booleanValue());
    static final ConfigKey<Boolean> WATERMARK_PROMPT_ON_EXPORT =
            new ConfigKey<>(CONFIG_ID, "watermark-prompt-on-export", false, ConfigCodecs.booleanValue());
    static final ConfigKey<String> WATERMARK_AUTHOR =
            new ConfigKey<>(CONFIG_ID, "watermark-author", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    static final ConfigKey<String> WATERMARK_RECIPIENT =
            new ConfigKey<>(CONFIG_ID, "watermark-recipient", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    static final ConfigKey<String> WATERMARK_NOTE =
            new ConfigKey<>(CONFIG_ID, "watermark-note", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    static final ConfigKey<String> WATERMARK_PAYLOAD = new ConfigKey<>(
            CONFIG_ID,
            "watermark-payload",
            DEFAULT_WATERMARK_PAYLOAD,
            ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    static final ConfigKey<String> WATERMARK_SECRET =
            new ConfigKey<>(CONFIG_ID, "watermark-secret", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    static final ConfigKey<String> PRESERVE_PART_IDS =
            new ConfigKey<>(CONFIG_ID, "preserve-part-ids", "", ConfigCodecs.stringValue(MAX_ALLOWLIST_LEN));
    static final ConfigKey<String> PRESERVE_PARAMETER_IDS =
            new ConfigKey<>(CONFIG_ID, "preserve-parameter-ids", "", ConfigCodecs.stringValue(MAX_ALLOWLIST_LEN));

    static final ConfigSchema SCHEMA = new ConfigSchema(
            CONFIG_ID,
            CONFIG_PATH,
            SCHEMA_VERSION,
            List.of(
                    OBFUSCATE_PARTS,
                    FLATTEN_PART_HIERARCHY,
                    CDI_MODE,
                    OBFUSCATE_INTERNAL_PARAMETERS,
                    OBFUSCATE_GLUE_IDS,
                    MERGE_ART_MESHES,
                    SCRAMBLE_TEXTURE_ATLAS,
                    DEFORMER_MODE,
                    MAX_KEYFORMS_PER_MESH,
                    VISIBLE_WATERMARK_ENABLED,
                    VISIBLE_WATERMARK_TEXT,
                    VISIBLE_WATERMARK_COLOR,
                    VISIBLE_WATERMARK_OPACITY,
                    WATERMARK_ENABLED,
                    WATERMARK_PROMPT_ON_EXPORT,
                    WATERMARK_AUTHOR,
                    WATERMARK_RECIPIENT,
                    WATERMARK_NOTE,
                    WATERMARK_PAYLOAD,
                    WATERMARK_SECRET,
                    PRESERVE_PART_IDS,
                    PRESERVE_PARAMETER_IDS));

    private final PluginConfigRegistry config;

    ProtectedExportSettings(final PluginConfigRegistry config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * Registers the typed hardening schema and contributes grouped, sectioned controls to the
     * shared Plugin Settings window when UI contribution is available.
     */
    Registration register(final PluginLocalization localization, final UiHostCapabilityService ui) {
        Objects.requireNonNull(localization, "localization");
        config.registerSchema(SCHEMA, List.of());
        if (ui == null) {
            return () -> {};
        }
        final List<SettingsContribution> contributions = buildContributions(localization);
        final List<Registration> handles = new ArrayList<>(contributions.size());
        try {
            for (SettingsContribution contribution : contributions) {
                final Registration handle = ui.contributeSettings(contribution);
                if (handle != null) {
                    handles.add(handle);
                }
            }
        } catch (RuntimeException failure) {
            closeReverse(handles);
            throw failure;
        }
        return () -> closeReverse(handles);
    }

    /** Builds the ordered, sectioned settings contributions grouped by domain and control type. */
    List<SettingsContribution> buildContributions(final PluginLocalization localization) {
        final RevisionBridge bridge = new RevisionBridge(config);
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, localization.text("plugin.name"));
        final List<SettingsContribution> out = new ArrayList<>();
        int order = 0;

        // Section 1: Hardening & obfuscation — toggles grouped together, then choices, then numeric budget.
        out.add(section(
                tab, order += ORDER_STEP, SECTION_HARDENING_ID, localization.text("settings.section.hardening")));
        out.add(toggle(
                tab, order += ORDER_STEP, OBFUSCATE_PARTS, localization.text("settings.obfuscate-parts"), bridge));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                FLATTEN_PART_HIERARCHY,
                localization.text("settings.flatten-part-hierarchy"),
                bridge));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                OBFUSCATE_INTERNAL_PARAMETERS,
                localization.text("settings.obfuscate-internal-parameters"),
                bridge));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                OBFUSCATE_GLUE_IDS,
                localization.text("settings.obfuscate-glue-ids"),
                bridge));
        out.add(toggle(
                tab, order += ORDER_STEP, MERGE_ART_MESHES, localization.text("settings.merge-art-meshes"), bridge));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                SCRAMBLE_TEXTURE_ATLAS,
                localization.text("settings.scramble-texture-atlas"),
                bridge));
        out.add(choice(
                tab,
                order += ORDER_STEP,
                CDI_MODE,
                localization.text("settings.cdi-mode"),
                List.of(
                        new SettingsControl.Option(CDI_STRIP, localization.text("settings.cdi-mode.strip")),
                        new SettingsControl.Option(CDI_FILTER_EXTERNAL, localization.text("settings.cdi-mode.filter")),
                        new SettingsControl.Option(CDI_KEEP, localization.text("settings.cdi-mode.keep"))),
                bridge));
        out.add(choice(
                tab,
                order += ORDER_STEP,
                DEFORMER_MODE,
                localization.text("settings.deformer-mode"),
                List.of(
                        new SettingsControl.Option(
                                DEFORMER_HYBRID_OBFUSCATE, localization.text("settings.deformer-mode.hybrid")),
                        new SettingsControl.Option(
                                DEFORMER_STRICT_FLATTEN, localization.text("settings.deformer-mode.strict"))),
                bridge));
        out.add(boundedIntText(
                tab,
                order += ORDER_STEP,
                MAX_KEYFORMS_PER_MESH,
                MIN_KEYFORMS_BUDGET,
                MAX_KEYFORMS_BUDGET,
                localization.text("settings.max-keyforms-per-mesh"),
                localization.text("plugin.name"),
                localization.text("settings.max-keyforms-per-mesh.invalid"),
                bridge));

        // Section 2: Visible texture-gutter watermark — toggle first, then text/color/opacity inputs and hint.
        out.add(section(
                tab,
                order += ORDER_STEP,
                SECTION_VISIBLE_WATERMARK_ID,
                localization.text("settings.section.visible-watermark")));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                VISIBLE_WATERMARK_ENABLED,
                localization.text("settings.visible-watermark-enabled"),
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                VISIBLE_WATERMARK_TEXT,
                localization.text("settings.visible-watermark-text"),
                TEXT_COLUMNS_WIDE,
                MAX_WATERMARK_TEXT_LEN,
                bridge));
        out.add(hexColorText(
                tab,
                order += ORDER_STEP,
                VISIBLE_WATERMARK_COLOR,
                localization.text("settings.visible-watermark-color"),
                localization.text("plugin.name"),
                localization.text("settings.visible-watermark-color.invalid"),
                bridge));
        out.add(boundedIntText(
                tab,
                order += ORDER_STEP,
                VISIBLE_WATERMARK_OPACITY,
                MIN_VISIBLE_OPACITY,
                MAX_VISIBLE_OPACITY,
                localization.text("settings.visible-watermark-opacity"),
                localization.text("plugin.name"),
                localization.text("settings.visible-watermark-opacity.invalid"),
                bridge));
        out.add(note(
                tab,
                order += ORDER_STEP,
                VISIBLE_WATERMARK_HINT_NOTE_ID,
                localization.text("settings.visible-watermark.hint")));

        // Section 3: Invisible forensic watermark — toggles grouped together, then text inputs, then helper hint.
        out.add(section(
                tab, order += ORDER_STEP, SECTION_WATERMARK_ID, localization.text("settings.section.watermark")));
        out.add(toggle(
                tab, order += ORDER_STEP, WATERMARK_ENABLED, localization.text("settings.watermark-enabled"), bridge));
        out.add(toggle(
                tab,
                order += ORDER_STEP,
                WATERMARK_PROMPT_ON_EXPORT,
                localization.text("settings.watermark-prompt-on-export"),
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WATERMARK_AUTHOR,
                localization.text("settings.watermark-author"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN,
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WATERMARK_RECIPIENT,
                localization.text("settings.watermark-recipient"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN,
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WATERMARK_NOTE,
                localization.text("settings.watermark-note"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN,
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WATERMARK_PAYLOAD,
                localization.text("settings.watermark-payload"),
                TEXT_COLUMNS_WIDE,
                MAX_WATERMARK_TEXT_LEN,
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                WATERMARK_SECRET,
                localization.text("settings.watermark-secret"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN,
                bridge));
        out.add(note(
                tab,
                order += ORDER_STEP,
                WATERMARK_HINT_NOTE_ID,
                localization.text("settings.watermark-payload.hint")));

        // Section 3: Preserve allowlists — grouped allowlist text inputs.
        out.add(section(
                tab, order += ORDER_STEP, SECTION_ALLOWLIST_ID, localization.text("settings.section.allowlist")));
        out.add(text(
                tab,
                order += ORDER_STEP,
                PRESERVE_PART_IDS,
                localization.text("settings.preserve-part-ids"),
                TEXT_COLUMNS_WIDE,
                MAX_ALLOWLIST_LEN,
                bridge));
        out.add(text(
                tab,
                order += ORDER_STEP,
                PRESERVE_PARAMETER_IDS,
                localization.text("settings.preserve-parameter-ids"),
                TEXT_COLUMNS_WIDE,
                MAX_ALLOWLIST_LEN,
                bridge));

        return List.copyOf(out);
    }

    /** Reads the currently configured watermark payload template, defaulting to {@link #DEFAULT_WATERMARK_PAYLOAD}. */
    String readWatermarkPayload() {
        return readStringKey(WATERMARK_PAYLOAD);
    }

    /** Reads the currently configured watermark secret, returning an empty string on unavailability. */
    String readWatermarkSecret() {
        return readStringKey(WATERMARK_SECRET);
    }

    private String readStringKey(final ConfigKey<String> key) {
        try {
            final ConfigReadResult<String> result =
                    config.read(key).toCompletableFuture().get(IO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
            if (result != null && result.value() != null && result.value().value() != null) {
                return result.value().value();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return key.defaultValue();
        } catch (Exception ignored) {
            return key.defaultValue();
        }
        return key.defaultValue();
    }

    private static SettingsContribution section(
            final SettingsTab tab, final int order, final String id, final String title) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, title));
    }

    private static SettingsContribution note(
            final SettingsTab tab, final int order, final String id, final String text) {
        return new SettingsContribution(id, tab, OptionalInt.of(order), new SettingsControl.Note(id, text));
    }

    private static SettingsContribution toggle(
            final SettingsTab tab,
            final int order,
            final ConfigKey<Boolean> key,
            final String label,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Toggle(
                        id, label, new KeyBinding<>(key, bridge, Function.identity(), Boolean.TRUE::equals)));
    }

    private static SettingsContribution choice(
            final SettingsTab tab,
            final int order,
            final ConfigKey<String> key,
            final String label,
            final List<SettingsControl.Option> options,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        final Set<String> allowed =
                options.stream().map(SettingsControl.Option::value).collect(Collectors.toUnmodifiableSet());
        final String fallback = key.defaultValue();
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Choice(
                        id,
                        label,
                        options,
                        new KeyBinding<>(
                                key,
                                bridge,
                                value -> allowed.contains(value) ? value : fallback,
                                value -> allowed.contains(value) ? value : fallback)));
    }

    private static SettingsContribution text(
            final SettingsTab tab,
            final int order,
            final ConfigKey<String> key,
            final String label,
            final int columns,
            final int maxLength,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id,
                        label,
                        columns,
                        new KeyBinding<>(
                                key,
                                bridge,
                                value -> value == null ? "" : value,
                                value -> clampString(value, maxLength))));
    }

    private static SettingsContribution boundedIntText(
            final SettingsTab tab,
            final int order,
            final ConfigKey<Integer> key,
            final int min,
            final int max,
            final String label,
            final String errorTitle,
            final String errorMessage,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        final SettingsChangeValidator<String> validator = (previous, proposed) -> {
            final Integer parsed = parseBoundedIntOrNull(proposed, min, max);
            return parsed != null
                    ? SettingsChangeDecision.allow()
                    : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        };
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id,
                        label,
                        TEXT_COLUMNS_SHORT,
                        new KeyBinding<>(
                                key,
                                bridge,
                                value -> Integer.toString(value == null ? key.defaultValue() : value),
                                value -> {
                                    final Integer parsed = parseBoundedIntOrNull(value, min, max);
                                    return parsed != null ? parsed : key.defaultValue();
                                }),
                        validator));
    }

    private static SettingsContribution hexColorText(
            final SettingsTab tab,
            final int order,
            final ConfigKey<String> key,
            final String label,
            final String errorTitle,
            final String errorMessage,
            final RevisionBridge bridge) {
        final String id = controlId(key);
        final SettingsChangeValidator<String> validator = (previous, proposed) -> {
            final String parsed = parseValidHexOrNull(proposed);
            return parsed != null
                    ? SettingsChangeDecision.allow()
                    : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        };
        return new SettingsContribution(
                id,
                tab,
                OptionalInt.of(order),
                new SettingsControl.Text(
                        id,
                        label,
                        TEXT_COLUMNS_SHORT,
                        new KeyBinding<>(key, bridge, value -> value == null ? key.defaultValue() : value, value -> {
                            final String parsed = parseValidHexOrNull(value);
                            return parsed != null ? parsed : key.defaultValue();
                        }),
                        validator));
    }

    private static Integer parseBoundedIntOrNull(final String raw, final int min, final int max) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            final int parsed = Integer.parseInt(raw.strip());
            return (parsed >= min && parsed <= max) ? parsed : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    static String parseValidHexOrNull(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        final String trimmed = raw.strip();
        final String digits = trimmed.startsWith(HASH_PREFIX) ? trimmed.substring(1) : trimmed;
        if (digits.length() != HEX_COLOR_DIGITS) {
            return null;
        }
        for (int i = 0; i < digits.length(); i++) {
            final char c = digits.charAt(i);
            final boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return null;
            }
        }
        return HASH_PREFIX + digits.toUpperCase(java.util.Locale.ROOT);
    }

    private static String clampString(final String raw, final int maxLength) {
        if (raw == null) {
            return "";
        }
        return raw.length() > maxLength ? raw.substring(0, maxLength) : raw;
    }

    private static String controlId(final ConfigKey<?> key) {
        return CONTROL_ID_PREFIX + key.name();
    }

    private static void closeReverse(final List<Registration> handles) {
        for (int index = handles.size() - 1; index >= 0; index--) {
            try {
                handles.get(index).close();
            } catch (RuntimeException ignored) {
                // Continue tearing down remaining settings registrations.
            }
        }
    }

    private static final class KeyBinding<T, U> implements SettingsBinding<U> {
        private final ConfigKey<T> key;
        private final RevisionBridge bridge;
        private final Function<? super T, ? extends U> display;
        private final Function<? super U, ? extends T> parse;
        private U initial;
        private boolean initialized;

        private KeyBinding(
                final ConfigKey<T> key,
                final RevisionBridge bridge,
                final Function<? super T, ? extends U> display,
                final Function<? super U, ? extends T> parse) {
            this.key = key;
            this.bridge = bridge;
            this.display = display;
            this.parse = parse;
        }

        @Override
        public synchronized U read() {
            initial = display.apply(bridge.read(key));
            initialized = true;
            return initial;
        }

        @Override
        public synchronized void write(final U value) {
            if (!initialized) {
                read();
            }
            if (Objects.equals(initial, value)) {
                return;
            }
            bridge.write(key, parse.apply(value));
            initial = value;
        }
    }

    private static final class RevisionBridge {
        private final PluginConfigRegistry registry;
        private long revision;

        private RevisionBridge(final PluginConfigRegistry registry) {
            this.registry = registry;
        }

        synchronized <T> T read(final ConfigKey<T> key) {
            try {
                final ConfigReadResult<T> result =
                        registry.read(key).toCompletableFuture().get(IO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
                if (result != null && result.value() != null) {
                    revision = result.value().revision();
                    return result.value().value() != null ? result.value().value() : key.defaultValue();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception ignored) {
                // Fall back to schema default when config read is temporarily unavailable.
            }
            return key.defaultValue();
        }

        synchronized <T> void write(final ConfigKey<T> key, final T value) {
            ConfigWriteResult result = writeOnce(key, value);
            if (result != null
                    && !result.written()
                    && result.error()
                            .map(ConfigError::code)
                            .filter(ConfigErrorCode.REVISION_CONFLICT::equals)
                            .isPresent()) {
                read(key);
                result = writeOnce(key, value);
            }
            if (result != null && result.written()) {
                revision = result.revision();
            }
        }

        private <T> ConfigWriteResult writeOnce(final ConfigKey<T> key, final T value) {
            try {
                return registry.write(key, value, revision)
                        .toCompletableFuture()
                        .get(IO_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            } catch (Exception ignored) {
                return null;
            }
        }
    }
}
