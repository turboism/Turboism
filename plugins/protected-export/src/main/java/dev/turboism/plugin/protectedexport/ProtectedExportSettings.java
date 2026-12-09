package dev.turboism.plugin.protectedexport;

import dev.turboism.sdk.config.ConfigCodecs;
import dev.turboism.sdk.config.ConfigKey;
import dev.turboism.sdk.config.ConfigReadResult;
import dev.turboism.sdk.config.ConfigSchema;
import dev.turboism.sdk.config.ConfigSchemaEditor;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.concurrent.TimeUnit;

/**
 * Typed configuration schema and Plugin Settings controls for protected-export hardening and
 * invisible forensic watermarking.
 *
 * <p>Persists to {@value #CONFIG_PATH} under the plugin's config root, which the runtime
 * orchestrator reads on each export session so setting changes take effect immediately.</p>
 */
final class ProtectedExportSettings {

    static final String CONFIG_ID = "protected-export.hardening";
    static final String CONFIG_PATH = "protected-export/hardening.cfg";
    private static final int SCHEMA_VERSION = 1;
    private static final int MAX_WATERMARK_TEXT_LEN = 256;
    private static final int MAX_ALLOWLIST_LEN = 1024;
    private static final int MAX_MODE_LEN = 32;
    private static final int MIN_KEYFORMS_BUDGET = 1;
    private static final int MAX_KEYFORMS_BUDGET = 4096;
    private static final int DEFAULT_KEYFORMS_BUDGET = 128;
    private static final int TEXT_COLUMNS_SHORT = 10;
    private static final int TEXT_COLUMNS_MEDIUM = 28;
    private static final int TEXT_COLUMNS_WIDE = 36;
    private static final int ORDER_STEP = 10;
    private static final long READ_TIMEOUT_MILLIS = 1_500L;

    static final String CDI_STRIP = "STRIP";
    static final String CDI_FILTER_EXTERNAL = "FILTER_EXTERNAL";
    static final String CDI_KEEP = "KEEP";
    static final String DEFORMER_STRICT_FLATTEN = "STRICT_FLATTEN";
    static final String DEFORMER_HYBRID_OBFUSCATE = "HYBRID_OBFUSCATE";
    static final String DEFAULT_WATERMARK_PAYLOAD = "%time%-%guid%";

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
            CONFIG_ID, "deformer-mode", DEFORMER_STRICT_FLATTEN, ConfigCodecs.stringValue(MAX_MODE_LEN));
    static final ConfigKey<Integer> MAX_KEYFORMS_PER_MESH = new ConfigKey<>(
            CONFIG_ID,
            "max-keyforms-per-mesh",
            DEFAULT_KEYFORMS_BUDGET,
            ConfigCodecs.boundedInt(MIN_KEYFORMS_BUDGET, MAX_KEYFORMS_BUDGET));
    static final ConfigKey<Boolean> WATERMARK_ENABLED =
            new ConfigKey<>(CONFIG_ID, "watermark-enabled", true, ConfigCodecs.booleanValue());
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

    /** Registers the hardening schema and its shared Plugin Settings controls. */
    void register(final PluginLocalization localization) {
        int order = 0;
        final ConfigSchemaEditor editor = new ConfigSchemaEditor(List.of(
                new ConfigSchemaEditor.Toggle(
                        OBFUSCATE_PARTS.name(),
                        localization.text("settings.obfuscate-parts"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        FLATTEN_PART_HIERARCHY.name(),
                        localization.text("settings.flatten-part-hierarchy"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Choice(
                        CDI_MODE.name(),
                        localization.text("settings.cdi-mode"),
                        List.of(
                                new ConfigSchemaEditor.Option(CDI_STRIP, localization.text("settings.cdi-mode.strip")),
                                new ConfigSchemaEditor.Option(
                                        CDI_FILTER_EXTERNAL, localization.text("settings.cdi-mode.filter")),
                                new ConfigSchemaEditor.Option(CDI_KEEP, localization.text("settings.cdi-mode.keep"))),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        OBFUSCATE_INTERNAL_PARAMETERS.name(),
                        localization.text("settings.obfuscate-internal-parameters"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        OBFUSCATE_GLUE_IDS.name(),
                        localization.text("settings.obfuscate-glue-ids"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        MERGE_ART_MESHES.name(),
                        localization.text("settings.merge-art-meshes"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        SCRAMBLE_TEXTURE_ATLAS.name(),
                        localization.text("settings.scramble-texture-atlas"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Choice(
                        DEFORMER_MODE.name(),
                        localization.text("settings.deformer-mode"),
                        List.of(
                                new ConfigSchemaEditor.Option(
                                        DEFORMER_STRICT_FLATTEN, localization.text("settings.deformer-mode.strict")),
                                new ConfigSchemaEditor.Option(
                                        DEFORMER_HYBRID_OBFUSCATE, localization.text("settings.deformer-mode.hybrid"))),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        MAX_KEYFORMS_PER_MESH.name(),
                        localization.text("settings.max-keyforms-per-mesh"),
                        TEXT_COLUMNS_SHORT,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        WATERMARK_ENABLED.name(),
                        localization.text("settings.watermark-enabled"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Toggle(
                        WATERMARK_PROMPT_ON_EXPORT.name(),
                        localization.text("settings.watermark-prompt-on-export"),
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        WATERMARK_AUTHOR.name(),
                        localization.text("settings.watermark-author"),
                        TEXT_COLUMNS_MEDIUM,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        WATERMARK_RECIPIENT.name(),
                        localization.text("settings.watermark-recipient"),
                        TEXT_COLUMNS_MEDIUM,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        WATERMARK_NOTE.name(),
                        localization.text("settings.watermark-note"),
                        TEXT_COLUMNS_MEDIUM,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        WATERMARK_PAYLOAD.name(),
                        localization.text("settings.watermark-payload"),
                        TEXT_COLUMNS_WIDE,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        WATERMARK_SECRET.name(),
                        localization.text("settings.watermark-secret"),
                        TEXT_COLUMNS_MEDIUM,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        PRESERVE_PART_IDS.name(),
                        localization.text("settings.preserve-part-ids"),
                        TEXT_COLUMNS_WIDE,
                        OptionalInt.of(order += ORDER_STEP)),
                new ConfigSchemaEditor.Text(
                        PRESERVE_PARAMETER_IDS.name(),
                        localization.text("settings.preserve-parameter-ids"),
                        TEXT_COLUMNS_WIDE,
                        OptionalInt.of(order += ORDER_STEP))));
        config.registerUserEditableSchema(SCHEMA, List.of(), editor);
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
                    config.read(key).toCompletableFuture().get(READ_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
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
}
