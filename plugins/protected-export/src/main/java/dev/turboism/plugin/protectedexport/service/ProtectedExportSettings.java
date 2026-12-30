package dev.turboism.plugin.protectedexport.service;

import dev.turboism.plugin.settingsbinding.ConfigRevisionBridge;
import dev.turboism.plugin.settingsbinding.SettingsContributionSupport;
import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

/**
 * Typed configuration schema and sectioned Plugin Settings controls for protected-export hardening
 * and invisible forensic watermarking.
 *
 * <p>Persists to {@value #CONFIG_PATH} under the plugin's config root, which the runtime
 * orchestrator reads on each export session so setting changes take effect immediately.</p>
 */
public final class ProtectedExportSettings {

    /** Configuration schema identifier for protected-export hardening settings. */
    public static final String CONFIG_ID = "protected-export.hardening";
    /** Relative config file path under the plugin config root. */
    public static final String CONFIG_PATH = "protected-export/hardening.cfg";
    /** Settings tab identifier in the shared Plugin Settings window. */
    public static final String SETTINGS_TAB_ID = "protected-export";
    /** Settings section identifier for hardening options. */
    public static final String SECTION_HARDENING_ID = "protected-export.section.hardening";
    /** Settings section identifier for visible texture-gutter watermark options. */
    public static final String SECTION_VISIBLE_WATERMARK_ID = "protected-export.section.visible-watermark";
    /** Settings section identifier for invisible forensic watermark options. */
    public static final String SECTION_WATERMARK_ID = "protected-export.section.watermark";
    /** Settings section identifier for preserve allowlists. */
    public static final String SECTION_ALLOWLIST_ID = "protected-export.section.allowlist";
    /** Note control identifier for visible watermark placeholder hints. */
    public static final String VISIBLE_WATERMARK_HINT_NOTE_ID = "protected-export.visible-watermark-hint-note";
    /** Note control identifier for forensic watermark placeholder hints. */
    public static final String WATERMARK_HINT_NOTE_ID = "protected-export.watermark-placeholders-note";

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
    private static final String CONTROL_ID_PREFIX = "protected-export.";
    private static final String HASH_PREFIX = "#";

    /** CDI mode that strips all display info metadata. */
    public static final String CDI_STRIP = "STRIP";
    /** CDI mode that keeps only external/allowlisted display info entries. */
    public static final String CDI_FILTER_EXTERNAL = "FILTER_EXTERNAL";
    /** CDI mode that preserves display info unchanged. */
    public static final String CDI_KEEP = "KEEP";
    /** Deformer mode that strictly flattens all deformers. */
    public static final String DEFORMER_STRICT_FLATTEN = "STRICT_FLATTEN";
    /** Deformer mode that uses hybrid obfuscation. */
    public static final String DEFORMER_HYBRID_OBFUSCATE = "HYBRID_OBFUSCATE";
    /** Default template for the invisible forensic watermark payload. */
    public static final String DEFAULT_WATERMARK_PAYLOAD = "%time%-%guid%";
    /** Default text template for the visible texture-gutter watermark. */
    public static final String DEFAULT_VISIBLE_WATERMARK_TEXT = "PROTECTED - %time%";
    /** Default hex color for the visible texture-gutter watermark. */
    public static final String DEFAULT_VISIBLE_WATERMARK_COLOR = "#E02424";

    /** Config key enabling part ID obfuscation. */
    public static final ConfigKey<Boolean> OBFUSCATE_PARTS =
            new ConfigKey<>(CONFIG_ID, "obfuscate-parts", true, ConfigCodecs.booleanValue());
    /** Config key enabling part hierarchy flattening. */
    public static final ConfigKey<Boolean> FLATTEN_PART_HIERARCHY =
            new ConfigKey<>(CONFIG_ID, "flatten-part-hierarchy", true, ConfigCodecs.booleanValue());
    /** Config key selecting the CDI display-info handling mode. */
    public static final ConfigKey<String> CDI_MODE =
            new ConfigKey<>(CONFIG_ID, "cdi-mode", CDI_STRIP, ConfigCodecs.stringValue(MAX_MODE_LEN));
    /** Config key enabling internal parameter ID obfuscation. */
    public static final ConfigKey<Boolean> OBFUSCATE_INTERNAL_PARAMETERS =
            new ConfigKey<>(CONFIG_ID, "obfuscate-internal-parameters", true, ConfigCodecs.booleanValue());
    /** Config key enabling glue ID obfuscation. */
    public static final ConfigKey<Boolean> OBFUSCATE_GLUE_IDS =
            new ConfigKey<>(CONFIG_ID, "obfuscate-glue-ids", true, ConfigCodecs.booleanValue());
    /** Config key enabling ArtMesh merging during export hardening. */
    public static final ConfigKey<Boolean> MERGE_ART_MESHES =
            new ConfigKey<>(CONFIG_ID, "merge-art-meshes", true, ConfigCodecs.booleanValue());
    /** Config key enabling texture atlas scrambling. */
    public static final ConfigKey<Boolean> SCRAMBLE_TEXTURE_ATLAS =
            new ConfigKey<>(CONFIG_ID, "scramble-texture-atlas", true, ConfigCodecs.booleanValue());
    /** Config key selecting the deformer hardening mode. */
    public static final ConfigKey<String> DEFORMER_MODE = new ConfigKey<>(
            CONFIG_ID, "deformer-mode", DEFORMER_HYBRID_OBFUSCATE, ConfigCodecs.stringValue(MAX_MODE_LEN));
    /** Config key bounding keyforms per mesh. */
    public static final ConfigKey<Integer> MAX_KEYFORMS_PER_MESH = new ConfigKey<>(
            CONFIG_ID,
            "max-keyforms-per-mesh",
            DEFAULT_KEYFORMS_BUDGET,
            ConfigCodecs.boundedInt(MIN_KEYFORMS_BUDGET, MAX_KEYFORMS_BUDGET));
    /** Config key enabling the visible texture-gutter watermark. */
    public static final ConfigKey<Boolean> VISIBLE_WATERMARK_ENABLED =
            new ConfigKey<>(CONFIG_ID, "visible-watermark-enabled", false, ConfigCodecs.booleanValue());
    /** Config key for the visible watermark text template. */
    public static final ConfigKey<String> VISIBLE_WATERMARK_TEXT = new ConfigKey<>(
            CONFIG_ID,
            "visible-watermark-text",
            DEFAULT_VISIBLE_WATERMARK_TEXT,
            ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    /** Config key for the visible watermark hex color. */
    public static final ConfigKey<String> VISIBLE_WATERMARK_COLOR = new ConfigKey<>(
            CONFIG_ID,
            "visible-watermark-color",
            DEFAULT_VISIBLE_WATERMARK_COLOR,
            ConfigCodecs.stringValue(MAX_COLOR_LEN));
    /** Config key for the visible watermark opacity percentage. */
    public static final ConfigKey<Integer> VISIBLE_WATERMARK_OPACITY = new ConfigKey<>(
            CONFIG_ID,
            "visible-watermark-opacity",
            DEFAULT_VISIBLE_OPACITY,
            ConfigCodecs.boundedInt(MIN_VISIBLE_OPACITY, MAX_VISIBLE_OPACITY));
    /** Config key enabling the invisible forensic watermark. */
    public static final ConfigKey<Boolean> WATERMARK_ENABLED =
            new ConfigKey<>(CONFIG_ID, "watermark-enabled", false, ConfigCodecs.booleanValue());
    /** Config key enabling the pre-export forensic watermark prompt. */
    public static final ConfigKey<Boolean> WATERMARK_PROMPT_ON_EXPORT =
            new ConfigKey<>(CONFIG_ID, "watermark-prompt-on-export", false, ConfigCodecs.booleanValue());
    /** Config key for the forensic watermark author field. */
    public static final ConfigKey<String> WATERMARK_AUTHOR =
            new ConfigKey<>(CONFIG_ID, "watermark-author", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    /** Config key for the forensic watermark recipient field. */
    public static final ConfigKey<String> WATERMARK_RECIPIENT =
            new ConfigKey<>(CONFIG_ID, "watermark-recipient", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    /** Config key for the forensic watermark note field. */
    public static final ConfigKey<String> WATERMARK_NOTE =
            new ConfigKey<>(CONFIG_ID, "watermark-note", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    /** Config key for the forensic watermark payload template. */
    public static final ConfigKey<String> WATERMARK_PAYLOAD = new ConfigKey<>(
            CONFIG_ID,
            "watermark-payload",
            DEFAULT_WATERMARK_PAYLOAD,
            ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    /** Config key for the forensic watermark secret key. */
    public static final ConfigKey<String> WATERMARK_SECRET =
            new ConfigKey<>(CONFIG_ID, "watermark-secret", "", ConfigCodecs.stringValue(MAX_WATERMARK_TEXT_LEN));
    /** Config key for the comma-separated list of preserved part IDs. */
    public static final ConfigKey<String> PRESERVE_PART_IDS =
            new ConfigKey<>(CONFIG_ID, "preserve-part-ids", "", ConfigCodecs.stringValue(MAX_ALLOWLIST_LEN));
    /** Config key for the comma-separated list of preserved parameter IDs. */
    public static final ConfigKey<String> PRESERVE_PARAMETER_IDS =
            new ConfigKey<>(CONFIG_ID, "preserve-parameter-ids", "", ConfigCodecs.stringValue(MAX_ALLOWLIST_LEN));

    /** Typed configuration schema registering all protected-export keys. */
    public static final ConfigSchema SCHEMA = new ConfigSchema(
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

    /**
     * Creates a settings controller bound to the given plugin config registry.
     *
     * @param config plugin configuration registry
     */
    public ProtectedExportSettings(final PluginConfigRegistry config) {
        this.config = Objects.requireNonNull(config, "config");
    }

    /**
     * Registers the typed hardening schema and contributes grouped, sectioned controls to the
     * shared Plugin Settings window when UI contribution is available.
     *
     * @param localization plugin localization bundle
     * @param ui optional UI host capability service
     * @return registration handle that unregisters all contributed settings controls
     */
    public Registration register(final PluginLocalization localization, final UiHostCapabilityService ui) {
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

    /**
     * Builds the ordered, sectioned settings contributions grouped by domain and control type.
     *
     * @param localization plugin localization bundle
     * @return immutable list of settings contributions
     */
    public List<SettingsContribution> buildContributions(final PluginLocalization localization) {
        final ConfigRevisionBridge bridge = new ConfigRevisionBridge(config);
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, localization.text("plugin.name"));
        final SettingsContributionSupport controls = new SettingsContributionSupport(tab, CONTROL_ID_PREFIX, bridge);
        final List<SettingsContribution> out = new ArrayList<>();
        int order = 0;

        // Section 1: Hardening & obfuscation — toggles grouped together, then choices, then numeric budget.
        out.add(controls.section(
                order += ORDER_STEP, SECTION_HARDENING_ID, localization.text("settings.section.hardening")));
        out.add(controls.toggle(order += ORDER_STEP, OBFUSCATE_PARTS, localization.text("settings.obfuscate-parts")));
        out.add(controls.toggle(
                order += ORDER_STEP, FLATTEN_PART_HIERARCHY, localization.text("settings.flatten-part-hierarchy")));
        out.add(controls.toggle(
                order += ORDER_STEP,
                OBFUSCATE_INTERNAL_PARAMETERS,
                localization.text("settings.obfuscate-internal-parameters")));
        out.add(controls.toggle(
                order += ORDER_STEP, OBFUSCATE_GLUE_IDS, localization.text("settings.obfuscate-glue-ids")));
        out.add(controls.toggle(order += ORDER_STEP, MERGE_ART_MESHES, localization.text("settings.merge-art-meshes")));
        out.add(controls.toggle(
                order += ORDER_STEP, SCRAMBLE_TEXTURE_ATLAS, localization.text("settings.scramble-texture-atlas")));
        out.add(controls.choice(
                order += ORDER_STEP,
                CDI_MODE,
                localization.text("settings.cdi-mode"),
                List.of(
                        new SettingsControl.Option(CDI_STRIP, localization.text("settings.cdi-mode.strip")),
                        new SettingsControl.Option(CDI_FILTER_EXTERNAL, localization.text("settings.cdi-mode.filter")),
                        new SettingsControl.Option(CDI_KEEP, localization.text("settings.cdi-mode.keep")))));
        out.add(controls.choice(
                order += ORDER_STEP,
                DEFORMER_MODE,
                localization.text("settings.deformer-mode"),
                List.of(
                        new SettingsControl.Option(
                                DEFORMER_HYBRID_OBFUSCATE, localization.text("settings.deformer-mode.hybrid")),
                        new SettingsControl.Option(
                                DEFORMER_STRICT_FLATTEN, localization.text("settings.deformer-mode.strict")))));
        out.add(controls.boundedIntText(
                order += ORDER_STEP,
                MAX_KEYFORMS_PER_MESH,
                MIN_KEYFORMS_BUDGET,
                MAX_KEYFORMS_BUDGET,
                localization.text("settings.max-keyforms-per-mesh"),
                localization.text("plugin.name"),
                localization.text("settings.max-keyforms-per-mesh.invalid")));

        // Section 2: Visible texture-gutter watermark — toggle first, then text/color/opacity inputs and hint.
        out.add(controls.section(
                order += ORDER_STEP,
                SECTION_VISIBLE_WATERMARK_ID,
                localization.text("settings.section.visible-watermark")));
        out.add(controls.toggle(
                order += ORDER_STEP,
                VISIBLE_WATERMARK_ENABLED,
                localization.text("settings.visible-watermark-enabled")));
        out.add(controls.text(
                order += ORDER_STEP,
                VISIBLE_WATERMARK_TEXT,
                localization.text("settings.visible-watermark-text"),
                TEXT_COLUMNS_WIDE,
                MAX_WATERMARK_TEXT_LEN));
        out.add(hexColorText(
                controls,
                order += ORDER_STEP,
                VISIBLE_WATERMARK_COLOR,
                localization.text("settings.visible-watermark-color"),
                localization.text("plugin.name"),
                localization.text("settings.visible-watermark-color.invalid")));
        out.add(controls.boundedIntText(
                order += ORDER_STEP,
                VISIBLE_WATERMARK_OPACITY,
                MIN_VISIBLE_OPACITY,
                MAX_VISIBLE_OPACITY,
                localization.text("settings.visible-watermark-opacity"),
                localization.text("plugin.name"),
                localization.text("settings.visible-watermark-opacity.invalid")));
        out.add(controls.note(
                order += ORDER_STEP,
                VISIBLE_WATERMARK_HINT_NOTE_ID,
                localization.text("settings.visible-watermark.hint")));

        // Section 3: Invisible forensic watermark — toggles grouped together, then text inputs, then helper hint.
        out.add(controls.section(
                order += ORDER_STEP, SECTION_WATERMARK_ID, localization.text("settings.section.watermark")));
        out.add(controls.toggle(
                order += ORDER_STEP, WATERMARK_ENABLED, localization.text("settings.watermark-enabled")));
        out.add(controls.toggle(
                order += ORDER_STEP,
                WATERMARK_PROMPT_ON_EXPORT,
                localization.text("settings.watermark-prompt-on-export")));
        out.add(controls.text(
                order += ORDER_STEP,
                WATERMARK_AUTHOR,
                localization.text("settings.watermark-author"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN));
        out.add(controls.text(
                order += ORDER_STEP,
                WATERMARK_RECIPIENT,
                localization.text("settings.watermark-recipient"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN));
        out.add(controls.text(
                order += ORDER_STEP,
                WATERMARK_NOTE,
                localization.text("settings.watermark-note"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN));
        out.add(controls.text(
                order += ORDER_STEP,
                WATERMARK_PAYLOAD,
                localization.text("settings.watermark-payload"),
                TEXT_COLUMNS_WIDE,
                MAX_WATERMARK_TEXT_LEN));
        out.add(controls.text(
                order += ORDER_STEP,
                WATERMARK_SECRET,
                localization.text("settings.watermark-secret"),
                TEXT_COLUMNS_MEDIUM,
                MAX_WATERMARK_TEXT_LEN));
        out.add(controls.note(
                order += ORDER_STEP, WATERMARK_HINT_NOTE_ID, localization.text("settings.watermark-payload.hint")));

        // Section 3: Preserve allowlists — grouped allowlist text inputs.
        out.add(controls.section(
                order += ORDER_STEP, SECTION_ALLOWLIST_ID, localization.text("settings.section.allowlist")));
        out.add(controls.text(
                order += ORDER_STEP,
                PRESERVE_PART_IDS,
                localization.text("settings.preserve-part-ids"),
                TEXT_COLUMNS_WIDE,
                MAX_ALLOWLIST_LEN));
        out.add(controls.text(
                order += ORDER_STEP,
                PRESERVE_PARAMETER_IDS,
                localization.text("settings.preserve-parameter-ids"),
                TEXT_COLUMNS_WIDE,
                MAX_ALLOWLIST_LEN));

        return List.copyOf(out);
    }

    /**
     * Reads the currently configured watermark payload template asynchronously, defaulting to
     * {@link #DEFAULT_WATERMARK_PAYLOAD} on unavailability or failure.
     *
     * @return future yielding the configured watermark payload template
     */
    public CompletableFuture<String> readWatermarkPayloadAsync() {
        return readStringKeyAsync(WATERMARK_PAYLOAD);
    }

    /**
     * Reads the currently configured watermark secret asynchronously, returning an empty string
     * on unavailability or failure.
     *
     * @return future yielding the configured watermark secret
     */
    public CompletableFuture<String> readWatermarkSecretAsync() {
        return readStringKeyAsync(WATERMARK_SECRET);
    }

    private CompletableFuture<String> readStringKeyAsync(final ConfigKey<String> key) {
        return new ConfigRevisionBridge(config).readAsync(key);
    }

    private static SettingsContribution hexColorText(
            final SettingsContributionSupport controls,
            final int order,
            final ConfigKey<String> key,
            final String label,
            final String errorTitle,
            final String errorMessage) {
        final SettingsChangeValidator<String> validator = (previous, proposed) -> {
            final String parsed = parseValidHexOrNull(proposed);
            return parsed != null
                    ? SettingsChangeDecision.allow()
                    : SettingsChangeDecision.rejected(errorTitle, errorMessage);
        };
        return controls.text(
                order,
                key,
                label,
                TEXT_COLUMNS_SHORT,
                value -> value == null ? key.defaultValue() : value,
                value -> {
                    final String parsed = parseValidHexOrNull(value);
                    return parsed != null ? parsed : key.defaultValue();
                },
                validator);
    }

    /**
     * Validates and normalizes a 6-digit RGB hex color string, returning {@code null} when invalid.
     *
     * @param raw user-supplied hex color string
     * @return normalized {@code #RRGGBB} string, or {@code null} if invalid
     */
    public static String parseValidHexOrNull(final String raw) {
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

    private static void closeReverse(final List<Registration> handles) {
        for (int index = handles.size() - 1; index >= 0; index--) {
            try {
                handles.get(index).close();
            } catch (RuntimeException ignored) {
                // Continue tearing down remaining settings registrations.
            }
        }
    }
}
