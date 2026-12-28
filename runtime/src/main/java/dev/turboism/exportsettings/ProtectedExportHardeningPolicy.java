package dev.turboism.exportsettings;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.exportsettings.orchestration.OrchestrationHardeningPolicy;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable hardening and forensic-watermark policy applied to a protected-export session.
 *
 * <p>{@link #BASELINE} preserves the pre-hardening orchestrator contract for backward-compatible
 * callers and legacy tests. {@link #DEFAULTS} enables all zero-compatibility-loss obfuscation
 * and safe ArtMesh merging while leaving invisible forensic watermarking opt-in (off by default).</p>
 *
 * @param obfuscateParts whether obfuscate parts is enabled
 * @param flattenPartHierarchy whether flatten part hierarchy is enabled
 * @param cdiMode the cdi mode
 * @param obfuscateInternalParameters whether obfuscate internal parameters is enabled
 * @param obfuscateGlueIds whether obfuscate glue ids is enabled
 * @param mergeArtMeshes whether merge art meshes is enabled
 * @param scrambleTextureAtlas whether scramble texture atlas is enabled
 * @param deformerMode the deformer mode
 * @param maxKeyformsPerMesh the max keyforms per mesh
 * @param watermarkEnabled whether watermark enabled is enabled
 * @param watermarkPayload the watermark payload
 * @param watermarkSecret the watermark secret
 * @param watermarkAuthor the watermark author
 * @param watermarkRecipient the watermark recipient
 * @param watermarkNote the watermark note
 * @param watermarkPromptOnExport whether watermark prompt on export is enabled
 * @param visibleWatermarkEnabled whether visible watermark enabled is enabled
 * @param visibleWatermarkText the visible watermark text
 * @param visibleWatermarkColor the visible watermark color
 * @param visibleWatermarkOpacity the visible watermark opacity
 * @param preservePartIds the preserve part ids
 * @param preserveParameterIds the preserve parameter ids
 */
public record ProtectedExportHardeningPolicy(
        boolean obfuscateParts,
        boolean flattenPartHierarchy,
        CdiMode cdiMode,
        boolean obfuscateInternalParameters,
        boolean obfuscateGlueIds,
        boolean mergeArtMeshes,
        boolean scrambleTextureAtlas,
        DeformerMode deformerMode,
        int maxKeyformsPerMesh,
        boolean watermarkEnabled,
        String watermarkPayload,
        String watermarkSecret,
        String watermarkAuthor,
        String watermarkRecipient,
        String watermarkNote,
        boolean watermarkPromptOnExport,
        boolean visibleWatermarkEnabled,
        String visibleWatermarkText,
        String visibleWatermarkColor,
        int visibleWatermarkOpacity,
        Set<String> preservePartIds,
        Set<String> preserveParameterIds)
        implements OrchestrationHardeningPolicy {

    /** Typed-config file path relative to the plugin's config directory. */
    public static final String CONFIG_RELATIVE_PATH = "protected-export/hardening.cfg";

    /** Config key for Part ID obfuscation. */
    public static final String KEY_OBFUSCATE_PARTS = "obfuscate-parts";

    /** Config key for pure-folder Part hierarchy flattening. */
    public static final String KEY_FLATTEN_PART_HIERARCHY = "flatten-part-hierarchy";

    /** Config key for `.cdi3.json` handling mode. */
    public static final String KEY_CDI_MODE = "cdi-mode";

    /** Config key for internal physics-only Parameter ID obfuscation. */
    public static final String KEY_OBFUSCATE_INTERNAL_PARAMETERS = "obfuscate-internal-parameters";

    /** Config key for Glue ID obfuscation. */
    public static final String KEY_OBFUSCATE_GLUE_IDS = "obfuscate-glue-ids";

    /** Config key for safe draw-order-preserving ArtMesh merging. */
    public static final String KEY_MERGE_ART_MESHES = "merge-art-meshes";

    /** Config key for lossless 90-degree texture atlas island scrambling. */
    public static final String KEY_SCRAMBLE_TEXTURE_ATLAS = "scramble-texture-atlas";

    /** Config key for deformer flattening fallback mode. */
    public static final String KEY_DEFORMER_MODE = "deformer-mode";

    /** Config key for hybrid deformer flattening keyform budget per mesh. */
    public static final String KEY_MAX_KEYFORMS_PER_MESH = "max-keyforms-per-mesh";

    /** Config key for dual-channel invisible forensic watermarking. */
    public static final String KEY_WATERMARK_ENABLED = "watermark-enabled";

    /** Config key for watermark payload template or custom text. */
    public static final String KEY_WATERMARK_PAYLOAD = "watermark-payload";

    /** Config key for creator-owned watermark secret salt. */
    public static final String KEY_WATERMARK_SECRET = "watermark-secret";

    /** Config key for default author or studio identifier expanded into {@code %author%}. */
    public static final String KEY_WATERMARK_AUTHOR = "watermark-author";

    /** Config key for default recipient or order identifier expanded into {@code %recipient%}. */
    public static final String KEY_WATERMARK_RECIPIENT = "watermark-recipient";

    /** Config key for default extra watermark note expanded into {@code %note%}. */
    public static final String KEY_WATERMARK_NOTE = "watermark-note";

    /** Config key controlling whether protected export opens a per-export watermark input dialog. */
    public static final String KEY_WATERMARK_PROMPT_ON_EXPORT = "watermark-prompt-on-export";

    /** Config key for visible gap-adaptive texture-gutter watermarking (opt-in, off by default). */
    public static final String KEY_VISIBLE_WATERMARK_ENABLED = "visible-watermark-enabled";

    /** Config key for visible texture-gutter watermark text template. */
    public static final String KEY_VISIBLE_WATERMARK_TEXT = "visible-watermark-text";

    /** Config key for visible texture-gutter watermark hex color ({@code #RRGGBB}). */
    public static final String KEY_VISIBLE_WATERMARK_COLOR = "visible-watermark-color";

    /** Config key for visible texture-gutter watermark opacity percentage ({@code 1..100}). */
    public static final String KEY_VISIBLE_WATERMARK_OPACITY = "visible-watermark-opacity";

    /** Default visible texture-gutter watermark text template. */
    public static final String DEFAULT_VISIBLE_WATERMARK_TEXT = ProtectedExportVisibleWatermark.DEFAULT_TEXT;

    /** Default visible texture-gutter watermark hex color. */
    public static final String DEFAULT_VISIBLE_WATERMARK_COLOR = ProtectedExportVisibleWatermark.DEFAULT_COLOR_HEX;

    /** Default visible texture-gutter watermark opacity percentage. */
    public static final int DEFAULT_VISIBLE_WATERMARK_OPACITY = ProtectedExportVisibleWatermark.DEFAULT_OPACITY_PERCENT;

    /** Minimum allowed visible texture-gutter watermark opacity percentage. */
    public static final int MIN_VISIBLE_WATERMARK_OPACITY = ProtectedExportVisibleWatermark.MIN_OPACITY_PERCENT;

    /** Maximum allowed visible texture-gutter watermark opacity percentage. */
    public static final int MAX_VISIBLE_WATERMARK_OPACITY = ProtectedExportVisibleWatermark.MAX_OPACITY_PERCENT;

    /** Config key for comma-separated Part IDs excluded from flattening and obfuscation. */
    public static final String KEY_PRESERVE_PART_IDS = "preserve-part-ids";

    /** Config key for comma-separated Parameter IDs excluded from obfuscation. */
    public static final String KEY_PRESERVE_PARAMETER_IDS = "preserve-parameter-ids";

    /** Default per-mesh keyform ceiling used in hybrid deformer flattening mode. */
    public static final int DEFAULT_MAX_KEYFORMS_PER_MESH = 128;

    /** Minimum allowed keyform budget for hybrid deformer flattening. */
    public static final int MIN_KEYFORMS_PER_MESH = 1;

    /** Maximum allowed keyform budget for hybrid deformer flattening. */
    public static final int MAX_KEYFORMS_PER_MESH_LIMIT = 4096;

    /** Baseline policy with all post-export hardening and watermarking disabled. */
    public static final ProtectedExportHardeningPolicy BASELINE = new ProtectedExportHardeningPolicy(
            false,
            false,
            CdiMode.KEEP,
            false,
            false,
            false,
            false,
            DeformerMode.STRICT_FLATTEN,
            DEFAULT_MAX_KEYFORMS_PER_MESH,
            false,
            "",
            "",
            "",
            "",
            "",
            false,
            false,
            "",
            DEFAULT_VISIBLE_WATERMARK_COLOR,
            DEFAULT_VISIBLE_WATERMARK_OPACITY,
            Set.of(),
            Set.of());

    /** Default production hardening policy with deep obfuscation, hybrid deformer fallback, and opt-in watermarks off. */
    public static final ProtectedExportHardeningPolicy DEFAULTS = new ProtectedExportHardeningPolicy(
            true,
            true,
            CdiMode.STRIP,
            true,
            true,
            true,
            true,
            DeformerMode.HYBRID_OBFUSCATE,
            DEFAULT_MAX_KEYFORMS_PER_MESH,
            false,
            ProtectedExportWatermarkTemplate.DEFAULT_TEMPLATE,
            "",
            "",
            "",
            "",
            false,
            false,
            DEFAULT_VISIBLE_WATERMARK_TEXT,
            DEFAULT_VISIBLE_WATERMARK_COLOR,
            DEFAULT_VISIBLE_WATERMARK_OPACITY,
            Set.of(),
            Set.of());

    /** Controls how `.cdi3.json` display-name metadata is handled during protected export. */
    public enum CdiMode {
        /** Removes `.cdi3.json` and strips the `DisplayInfo` entry from `.model3.json`. */
        STRIP,
        /** Keeps `.cdi3.json` only for un-obfuscated external parameters and clears parts and groups. */
        FILTER_EXTERNAL,
        /** Leaves `.cdi3.json` unmodified. */
        KEEP;

        /**
         * Parses a persisted mode token and falls back to {@code fallback} when unknown.
         *
         * @param raw the raw
         * @param fallback the fallback
         * @return the resulting cdi mode
         */
        public static CdiMode parse(final String raw, final CdiMode fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            final String normalized = raw.strip().toUpperCase(java.util.Locale.ROOT);
            for (CdiMode candidate : values()) {
                if (candidate.name().equals(normalized)) {
                    return candidate;
                }
            }
            return fallback;
        }
    }

    /** Controls how deformer flattening handles complex rigs or extended interpolation. */
    public enum DeformerMode {
        /** Flattens every Warp and Rotation deformer and rejects if any deformer remains. */
        STRICT_FLATTEN,
        /** Flattens eligible deformers within budget and obfuscates every surviving deformer ID. */
        HYBRID_OBFUSCATE;

        /**
         * Parses a persisted mode token and falls back to {@code fallback} when unknown.
         *
         * @param raw the raw
         * @param fallback the fallback
         * @return the resulting deformer mode
         */
        public static DeformerMode parse(final String raw, final DeformerMode fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            final String normalized = raw.strip().toUpperCase(java.util.Locale.ROOT);
            for (DeformerMode candidate : values()) {
                if (candidate.name().equals(normalized)) {
                    return candidate;
                }
            }
            return fallback;
        }
    }

    /**
     * Validates and normalizes all policy fields.
     *
     * @param obfuscateParts whether obfuscate parts is enabled
     * @param flattenPartHierarchy whether flatten part hierarchy is enabled
     * @param cdiMode the cdi mode
     * @param obfuscateInternalParameters whether obfuscate internal parameters is enabled
     * @param obfuscateGlueIds whether obfuscate glue ids is enabled
     * @param mergeArtMeshes whether merge art meshes is enabled
     * @param scrambleTextureAtlas whether scramble texture atlas is enabled
     * @param deformerMode the deformer mode
     * @param maxKeyformsPerMesh the max keyforms per mesh
     * @param watermarkEnabled whether watermark enabled is enabled
     * @param watermarkPayload the watermark payload
     * @param watermarkSecret the watermark secret
     * @param watermarkAuthor the watermark author
     * @param watermarkRecipient the watermark recipient
     * @param watermarkNote the watermark note
     * @param watermarkPromptOnExport whether watermark prompt on export is enabled
     * @param visibleWatermarkEnabled whether visible watermark enabled is enabled
     * @param visibleWatermarkText the visible watermark text
     * @param visibleWatermarkColor the visible watermark color
     * @param visibleWatermarkOpacity the visible watermark opacity
     * @param preservePartIds the preserve part ids
     * @param preserveParameterIds the preserve parameter ids
     */
    public ProtectedExportHardeningPolicy {
        cdiMode = Objects.requireNonNull(cdiMode, "cdiMode");
        deformerMode = Objects.requireNonNull(deformerMode, "deformerMode");
        if (maxKeyformsPerMesh < MIN_KEYFORMS_PER_MESH || maxKeyformsPerMesh > MAX_KEYFORMS_PER_MESH_LIMIT) {
            throw new IllegalArgumentException("maxKeyformsPerMesh must be in [" + MIN_KEYFORMS_PER_MESH + ", "
                    + MAX_KEYFORMS_PER_MESH_LIMIT + "]");
        }
        watermarkPayload = watermarkPayload == null ? "" : watermarkPayload.strip();
        watermarkSecret = watermarkSecret == null ? "" : watermarkSecret.strip();
        watermarkAuthor = watermarkAuthor == null ? "" : watermarkAuthor.strip();
        watermarkRecipient = watermarkRecipient == null ? "" : watermarkRecipient.strip();
        watermarkNote = watermarkNote == null ? "" : watermarkNote.strip();
        visibleWatermarkText = visibleWatermarkText == null ? "" : visibleWatermarkText.strip();
        visibleWatermarkColor = ProtectedExportVisibleWatermark.normalizeHexColor(
                visibleWatermarkColor, DEFAULT_VISIBLE_WATERMARK_COLOR);
        visibleWatermarkOpacity = Math.max(
                MIN_VISIBLE_WATERMARK_OPACITY, Math.min(MAX_VISIBLE_WATERMARK_OPACITY, visibleWatermarkOpacity));
        preservePartIds = sanitizeIdSet(preservePartIds);
        preserveParameterIds = sanitizeIdSet(preserveParameterIds);
    }

    /**
     * Convenience constructor preserving the 18-parameter policy signature with visible watermarking disabled.
     *
     * @param obfuscateParts whether obfuscate parts is enabled
     * @param flattenPartHierarchy whether flatten part hierarchy is enabled
     * @param cdiMode the cdi mode
     * @param obfuscateInternalParameters whether obfuscate internal parameters is enabled
     * @param obfuscateGlueIds whether obfuscate glue ids is enabled
     * @param mergeArtMeshes whether merge art meshes is enabled
     * @param scrambleTextureAtlas whether scramble texture atlas is enabled
     * @param deformerMode the deformer mode
     * @param maxKeyformsPerMesh the max keyforms per mesh
     * @param watermarkEnabled whether watermark enabled is enabled
     * @param watermarkPayload the watermark payload
     * @param watermarkSecret the watermark secret
     * @param watermarkAuthor the watermark author
     * @param watermarkRecipient the watermark recipient
     * @param watermarkNote the watermark note
     * @param watermarkPromptOnExport whether watermark prompt on export is enabled
     * @param preservePartIds the preserve part ids
     * @param preserveParameterIds the preserve parameter ids
     */
    public ProtectedExportHardeningPolicy(
            final boolean obfuscateParts,
            final boolean flattenPartHierarchy,
            final CdiMode cdiMode,
            final boolean obfuscateInternalParameters,
            final boolean obfuscateGlueIds,
            final boolean mergeArtMeshes,
            final boolean scrambleTextureAtlas,
            final DeformerMode deformerMode,
            final int maxKeyformsPerMesh,
            final boolean watermarkEnabled,
            final String watermarkPayload,
            final String watermarkSecret,
            final String watermarkAuthor,
            final String watermarkRecipient,
            final String watermarkNote,
            final boolean watermarkPromptOnExport,
            final Set<String> preservePartIds,
            final Set<String> preserveParameterIds) {
        this(
                obfuscateParts,
                flattenPartHierarchy,
                cdiMode,
                obfuscateInternalParameters,
                obfuscateGlueIds,
                mergeArtMeshes,
                scrambleTextureAtlas,
                deformerMode,
                maxKeyformsPerMesh,
                watermarkEnabled,
                watermarkPayload,
                watermarkSecret,
                watermarkAuthor,
                watermarkRecipient,
                watermarkNote,
                watermarkPromptOnExport,
                false,
                DEFAULT_VISIBLE_WATERMARK_TEXT,
                DEFAULT_VISIBLE_WATERMARK_COLOR,
                DEFAULT_VISIBLE_WATERMARK_OPACITY,
                preservePartIds,
                preserveParameterIds);
    }

    /**
     * Convenience constructor preserving the 14-parameter policy signature with empty structured fields.
     *
     * @param obfuscateParts whether obfuscate parts is enabled
     * @param flattenPartHierarchy whether flatten part hierarchy is enabled
     * @param cdiMode the cdi mode
     * @param obfuscateInternalParameters whether obfuscate internal parameters is enabled
     * @param obfuscateGlueIds whether obfuscate glue ids is enabled
     * @param mergeArtMeshes whether merge art meshes is enabled
     * @param scrambleTextureAtlas whether scramble texture atlas is enabled
     * @param deformerMode the deformer mode
     * @param maxKeyformsPerMesh the max keyforms per mesh
     * @param watermarkEnabled whether watermark enabled is enabled
     * @param watermarkPayload the watermark payload
     * @param watermarkSecret the watermark secret
     * @param preservePartIds the preserve part ids
     * @param preserveParameterIds the preserve parameter ids
     */
    public ProtectedExportHardeningPolicy(
            final boolean obfuscateParts,
            final boolean flattenPartHierarchy,
            final CdiMode cdiMode,
            final boolean obfuscateInternalParameters,
            final boolean obfuscateGlueIds,
            final boolean mergeArtMeshes,
            final boolean scrambleTextureAtlas,
            final DeformerMode deformerMode,
            final int maxKeyformsPerMesh,
            final boolean watermarkEnabled,
            final String watermarkPayload,
            final String watermarkSecret,
            final Set<String> preservePartIds,
            final Set<String> preserveParameterIds) {
        this(
                obfuscateParts,
                flattenPartHierarchy,
                cdiMode,
                obfuscateInternalParameters,
                obfuscateGlueIds,
                mergeArtMeshes,
                scrambleTextureAtlas,
                deformerMode,
                maxKeyformsPerMesh,
                watermarkEnabled,
                watermarkPayload,
                watermarkSecret,
                "",
                "",
                "",
                false,
                false,
                DEFAULT_VISIBLE_WATERMARK_TEXT,
                DEFAULT_VISIBLE_WATERMARK_COLOR,
                DEFAULT_VISIBLE_WATERMARK_OPACITY,
                preservePartIds,
                preserveParameterIds);
    }

    /**
     * Returns a copy of this policy with per-export watermark overrides applied for a single session.
     *
     * @param author the author
     * @param recipient the recipient
     * @param note the note
     * @param payloadTemplate the payload template
     * @return the updated instance with watermark override
     */
    public ProtectedExportHardeningPolicy withWatermarkOverride(
            final String author, final String recipient, final String note, final String payloadTemplate) {
        return withWatermarkOverride(author, recipient, note, payloadTemplate, visibleWatermarkText);
    }

    /**
     * Returns a copy of this policy with per-export forensic and visible watermark overrides applied.
     *
     * @param author the author
     * @param recipient the recipient
     * @param note the note
     * @param payloadTemplate the payload template
     * @param visibleText the visible text
     * @return the updated instance with watermark override
     */
    @Override
    public ProtectedExportHardeningPolicy withWatermarkOverride(
            final String author,
            final String recipient,
            final String note,
            final String payloadTemplate,
            final String visibleText) {
        return new ProtectedExportHardeningPolicy(
                obfuscateParts,
                flattenPartHierarchy,
                cdiMode,
                obfuscateInternalParameters,
                obfuscateGlueIds,
                mergeArtMeshes,
                scrambleTextureAtlas,
                deformerMode,
                maxKeyformsPerMesh,
                watermarkEnabled,
                payloadTemplate,
                watermarkSecret,
                author,
                recipient,
                note,
                watermarkPromptOnExport,
                visibleWatermarkEnabled,
                visibleText,
                visibleWatermarkColor,
                visibleWatermarkOpacity,
                preservePartIds,
                preserveParameterIds);
    }

    /**
     * Returns true when any post-export artifact hardening or watermarking step is enabled.
     *
     * @return {@code true} if requires post export hardening succeeds
     */
    public boolean requiresPostExportHardening() {
        return obfuscateParts
                || flattenPartHierarchy
                || cdiMode != CdiMode.KEEP
                || obfuscateInternalParameters
                || obfuscateGlueIds
                || mergeArtMeshes
                || scrambleTextureAtlas
                || deformerMode == DeformerMode.HYBRID_OBFUSCATE
                || watermarkEnabled
                || visibleWatermarkEnabled;
    }

    private static final long MAX_CONFIG_DOCUMENT_BYTES = 1024L * 1024L;

    /**
     * Loads the policy from the plugin's typed-config directory, falling back to {@link #DEFAULTS}
     * when the document does not exist or cannot be read.
     *
     * @param pluginConfigDir the plugin config dir
     * @return the load from plugin config
     */
    public static ProtectedExportHardeningPolicy loadFromPluginConfig(final Path pluginConfigDir) {
        if (pluginConfigDir == null) {
            return DEFAULTS;
        }
        try {
            final Path root = pluginConfigDir.toAbsolutePath().normalize();
            final Path target = root.resolve(CONFIG_RELATIVE_PATH).normalize();
            if (!target.startsWith(root)
                    || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(target) > MAX_CONFIG_DOCUMENT_BYTES) {
                return DEFAULTS;
            }
            final String text = Files.readString(target, StandardCharsets.UTF_8);
            final StoredDocument stored = TypedConfigDocumentCodec.decode(text);
            return fromEncodedValues(stored.encodedValues());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return DEFAULTS;
        }
    }

    /**
     * Decodes a policy from typed-config string values using {@link #DEFAULTS} for absent keys.
     *
     * @param values the values
     * @return the from encoded values
     */
    public static ProtectedExportHardeningPolicy fromEncodedValues(final Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return DEFAULTS;
        }
        return new ProtectedExportHardeningPolicy(
                parseBoolean(values.get(KEY_OBFUSCATE_PARTS), DEFAULTS.obfuscateParts),
                parseBoolean(values.get(KEY_FLATTEN_PART_HIERARCHY), DEFAULTS.flattenPartHierarchy),
                CdiMode.parse(values.get(KEY_CDI_MODE), DEFAULTS.cdiMode),
                parseBoolean(values.get(KEY_OBFUSCATE_INTERNAL_PARAMETERS), DEFAULTS.obfuscateInternalParameters),
                parseBoolean(values.get(KEY_OBFUSCATE_GLUE_IDS), DEFAULTS.obfuscateGlueIds),
                parseBoolean(values.get(KEY_MERGE_ART_MESHES), DEFAULTS.mergeArtMeshes),
                parseBoolean(values.get(KEY_SCRAMBLE_TEXTURE_ATLAS), DEFAULTS.scrambleTextureAtlas),
                DeformerMode.parse(values.get(KEY_DEFORMER_MODE), DEFAULTS.deformerMode),
                parseBoundedInt(
                        values.get(KEY_MAX_KEYFORMS_PER_MESH),
                        DEFAULTS.maxKeyformsPerMesh,
                        MIN_KEYFORMS_PER_MESH,
                        MAX_KEYFORMS_PER_MESH_LIMIT),
                parseBoolean(values.get(KEY_WATERMARK_ENABLED), DEFAULTS.watermarkEnabled),
                values.getOrDefault(KEY_WATERMARK_PAYLOAD, DEFAULTS.watermarkPayload),
                values.getOrDefault(KEY_WATERMARK_SECRET, DEFAULTS.watermarkSecret),
                values.getOrDefault(KEY_WATERMARK_AUTHOR, DEFAULTS.watermarkAuthor),
                values.getOrDefault(KEY_WATERMARK_RECIPIENT, DEFAULTS.watermarkRecipient),
                values.getOrDefault(KEY_WATERMARK_NOTE, DEFAULTS.watermarkNote),
                parseBoolean(values.get(KEY_WATERMARK_PROMPT_ON_EXPORT), DEFAULTS.watermarkPromptOnExport),
                parseBoolean(values.get(KEY_VISIBLE_WATERMARK_ENABLED), DEFAULTS.visibleWatermarkEnabled),
                values.getOrDefault(KEY_VISIBLE_WATERMARK_TEXT, DEFAULTS.visibleWatermarkText),
                values.getOrDefault(KEY_VISIBLE_WATERMARK_COLOR, DEFAULTS.visibleWatermarkColor),
                parseBoundedInt(
                        values.get(KEY_VISIBLE_WATERMARK_OPACITY),
                        DEFAULTS.visibleWatermarkOpacity,
                        MIN_VISIBLE_WATERMARK_OPACITY,
                        MAX_VISIBLE_WATERMARK_OPACITY),
                parseCsvIds(values.get(KEY_PRESERVE_PART_IDS)),
                parseCsvIds(values.get(KEY_PRESERVE_PARAMETER_IDS)));
    }

    @Override
    public boolean isStrictFlatten() {
        return deformerMode == DeformerMode.STRICT_FLATTEN;
    }

    @Override
    public boolean isHybridObfuscate() {
        return deformerMode == DeformerMode.HYBRID_OBFUSCATE;
    }

    /**
     * Parses a comma- or semicolon-separated identifier allowlist into an immutable set.
     *
     * @param raw the raw
     * @return the parse csv ids
     */
    public static Set<String> parseCsvIds(final String raw) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        final Set<String> parsed = new LinkedHashSet<>();
        for (String token : raw.split("[,;\\r\\n]+")) {
            final String trimmed = token.strip();
            if (!trimmed.isEmpty()) {
                parsed.add(trimmed);
            }
        }
        return Set.copyOf(parsed);
    }

    private static Set<String> sanitizeIdSet(final Set<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        final Set<String> clean = new LinkedHashSet<>();
        for (String entry : raw) {
            if (entry != null && !entry.isBlank()) {
                clean.add(entry.strip());
            }
        }
        return Set.copyOf(clean);
    }

    private static boolean parseBoolean(final String raw, final boolean fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        final String trimmed = raw.strip();
        if ("true".equalsIgnoreCase(trimmed)) {
            return true;
        }
        if ("false".equalsIgnoreCase(trimmed)) {
            return false;
        }
        return fallback;
    }

    private static int parseBoundedInt(final String raw, final int fallback, final int min, final int max) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            final int parsed = Integer.parseInt(raw.strip());
            return Math.max(min, Math.min(max, parsed));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }
}
