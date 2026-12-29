package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Authoritative, immutable cross-version MOC3 target capability matrix loaded from the bundled
 * {@code moc-capability-matrix.json} resource.
 *
 * <p>Covers all six {@link CubismMocFormat} targets ({@code V3_00_00} through {@code V5_03_00})
 * and declares the minimum required format, degradation classification, note, and remediation
 * guidance for each modeled Cubism feature.</p>
 */
final class MocTargetCapabilityMatrix {

    /** Classpath location of the bundled declarative MOC3 target capability matrix JSON resource. */
    public static final String RESOURCE_PATH = "/dev/turboism/sdk/cubism/export/moc-capability-matrix.json";

    /** Feature ID for objects exceeding the target format's per-object parameter binding limit. */
    public static final String FEATURE_EXCESS_PARAMETER_BINDINGS = "EXCESS_PARAMETER_BINDINGS";
    /** Feature ID for ArtMesh inverted clipping masks. */
    public static final String FEATURE_INVERTED_MASK = "INVERTED_MASK";
    /** Feature ID for wrap-around repeating parameters. */
    public static final String FEATURE_PARAMETER_REPEAT = "PARAMETER_REPEAT";
    /** Feature ID for non-default multiply colors on ArtMeshes and Deformers. */
    public static final String FEATURE_MULTIPLY_COLOR = "MULTIPLY_COLOR";
    /** Feature ID for non-default screen colors on ArtMeshes and Deformers. */
    public static final String FEATURE_SCREEN_COLOR = "SCREEN_COLOR";
    /** Feature ID for BlendShape (morph target) parameters. */
    public static final String FEATURE_BLEND_SHAPE = "BLEND_SHAPE";
    /** Feature ID for Cubism 5 ArtPaths. */
    public static final String FEATURE_ART_PATH = "ART_PATH";
    /** Feature ID for Cubism 5.3 advanced/extended blend modes. */
    public static final String FEATURE_ADVANCED_BLEND_MODE = "ADVANCED_BLEND_MODE";
    /** Feature ID for Cubism 5.3 Model Aliases. */
    public static final String FEATURE_MODEL_ALIAS = "MODEL_ALIAS";
    /** Feature ID for Cubism 5.3 Part-level clipping masks. */
    public static final String FEATURE_PART_CLIPPING_MASK = "PART_CLIPPING_MASK";

    private static final String EXPECTED_FORMAT = "turboism.moc-capability-matrix/v1";
    private static final long EXPECTED_SCHEMA_VERSION = 1L;

    private static final MocTargetCapabilityMatrix STANDARD = loadFromResource(RESOURCE_PATH);

    private final Map<CubismMocFormat, FormatProfile> profiles;
    private final Map<String, FeatureRule> features;

    private MocTargetCapabilityMatrix(
            final Map<CubismMocFormat, FormatProfile> profiles, final Map<String, FeatureRule> features) {
        this.profiles = Collections.unmodifiableMap(new EnumMap<>(profiles));
        this.features = Collections.unmodifiableMap(new LinkedHashMap<>(features));
    }

    /**
     * Returns the cached standard MOC3 target capability matrix loaded from {@link #RESOURCE_PATH}.
     *
     * @return immutable standard capability matrix
     */
    public static MocTargetCapabilityMatrix standard() {
        return STANDARD;
    }

    /**
     * Parses a capability matrix from a strict JSON string.
     *
     * @param jsonText JSON document text matching {@code turboism.moc-capability-matrix/v1}
     * @return parsed immutable capability matrix
     * @throws IllegalArgumentException when the JSON structure or schema values are invalid
     */
    public static MocTargetCapabilityMatrix parse(final String jsonText) {
        Objects.requireNonNull(jsonText, "jsonText");
        final Map<String, ?> root = Json.parseObject(jsonText);
        final String format = requireString(root, "format");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalArgumentException("Unexpected capability matrix format: " + format);
        }
        final long schemaVersion = requireLong(root, "schemaVersion");
        if (schemaVersion != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported capability matrix schemaVersion: " + schemaVersion);
        }

        final Map<?, ?> rawFormats = requireObject(root, "formats");
        final EnumMap<CubismMocFormat, FormatProfile> parsedProfiles = new EnumMap<>(CubismMocFormat.class);
        for (final CubismMocFormat mocFormat : CubismMocFormat.values()) {
            final Map<?, ?> entry = requireObject(rawFormats, mocFormat.name());
            final int rank = Math.toIntExact(requireLong(entry, "rank"));
            final int maxBindings = Math.toIntExact(requireLong(entry, "maxParameterBindingsPerObject"));
            if (rank < 1 || maxBindings < 1) {
                throw new IllegalArgumentException("Invalid format profile bounds for " + mocFormat.name());
            }
            parsedProfiles.put(mocFormat, new FormatProfile(mocFormat, rank, maxBindings));
        }

        final Map<?, ?> rawFeatures = requireObject(root, "features");
        final Map<String, FeatureRule> parsedFeatures = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawFeatures.entrySet()) {
            if (!(entry.getKey() instanceof String featureId) || featureId.isBlank()) {
                throw new IllegalArgumentException("Feature identifier must not be blank");
            }
            final Map<?, ?> obj = asObject(entry.getValue(), "features." + featureId);
            final CubismMocFormat requiredFormat = CubismMocFormat.valueOf(requireString(obj, "requiredFormat"));
            final RuntimeExportFidelityHandling handling =
                    RuntimeExportFidelityHandling.fromId(requireString(obj, "handling"));
            final String note = requireString(obj, "note");
            final String suggestion = requireString(obj, "suggestion");
            parsedFeatures.put(featureId, new FeatureRule(featureId, requiredFormat, handling, note, suggestion));
        }
        if (parsedFeatures.isEmpty()) {
            throw new IllegalArgumentException("Capability matrix must declare at least one feature rule");
        }
        return new MocTargetCapabilityMatrix(parsedProfiles, parsedFeatures);
    }

    /**
     * Returns the declared profile for {@code format}.
     *
     * @param format target MOC3 format
     * @return format capability profile
     */
    public FormatProfile profile(final CubismMocFormat format) {
        Objects.requireNonNull(format, "format");
        final FormatProfile profile = profiles.get(format);
        if (profile == null) {
            throw new IllegalArgumentException("Unknown target format: " + format);
        }
        return profile;
    }

    /**
     * Returns all declared format profiles keyed by {@link CubismMocFormat}.
     *
     * @return immutable map of format profiles
     */
    public Map<CubismMocFormat, FormatProfile> profiles() {
        return profiles;
    }

    /**
     * Returns all declared feature compatibility rules keyed by feature identifier.
     *
     * @return immutable map of feature rules
     */
    public Map<String, FeatureRule> features() {
        return features;
    }

    /**
     * Looks up a feature compatibility rule by identifier.
     *
     * @param featureId feature identifier
     * @return optional matching rule
     */
    public Optional<FeatureRule> feature(final String featureId) {
        Objects.requireNonNull(featureId, "featureId");
        return Optional.ofNullable(features.get(featureId));
    }

    /**
     * Returns {@code true} when {@code targetFormat} natively supports {@code featureId}.
     *
     * @param targetFormat target MOC3 format
     * @param featureId feature identifier declared in this matrix
     * @return {@code true} when natively supported without degradation
     */
    public boolean supports(final CubismMocFormat targetFormat, final String featureId) {
        Objects.requireNonNull(targetFormat, "targetFormat");
        final FeatureRule rule = requireFeature(featureId);
        return formatRank(targetFormat) >= formatRank(rule.requiredFormat());
    }

    /**
     * Returns the monotonic version rank of {@code format} in this matrix.
     *
     * @param format target MOC3 format
     * @return positive version rank
     */
    public int formatRank(final CubismMocFormat format) {
        return profile(format).rank();
    }

    /**
     * Returns the maximum number of bound parameters per object natively supported by {@code targetFormat}.
     *
     * @param targetFormat target MOC3 format
     * @return positive per-object parameter binding limit
     */
    public int maxParameterBindingsPerObject(final CubismMocFormat targetFormat) {
        return profile(targetFormat).maxParameterBindingsPerObject();
    }

    /**
     * Returns the declared feature rule for {@code featureId}, throwing when absent.
     *
     * @param featureId feature identifier
     * @return matching feature rule
     */
    public FeatureRule requireFeature(final String featureId) {
        Objects.requireNonNull(featureId, "featureId");
        final FeatureRule rule = features.get(featureId);
        if (rule == null) {
            throw new IllegalArgumentException("Unknown capability matrix feature: " + featureId);
        }
        return rule;
    }

    private static MocTargetCapabilityMatrix loadFromResource(final String resourcePath) {
        try (InputStream stream = MocTargetCapabilityMatrix.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Missing bundled MOC capability matrix resource: " + resourcePath);
            }
            final String text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return parse(text);
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "Failed to read bundled MOC capability matrix resource: " + resourcePath, failure);
        }
    }

    private static Map<?, ?> requireObject(final Map<?, ?> parent, final String key) {
        return asObject(parent.get(key), key);
    }

    private static Map<?, ?> asObject(final Object raw, final String label) {
        if (!(raw instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Expected JSON object for '" + label + "'");
        }
        return map;
    }

    private static String requireString(final Map<?, ?> parent, final String key) {
        final Object raw = parent.get(key);
        if (!(raw instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("Expected non-blank string for '" + key + "'");
        }
        return text;
    }

    private static long requireLong(final Map<?, ?> parent, final String key) {
        final Object raw = parent.get(key);
        if (!(raw instanceof Number number)) {
            throw new IllegalArgumentException("Expected integer for '" + key + "'");
        }
        return number.longValue();
    }

    /**
     * Capability profile for one target MOC3 format version.
     *
     * @param format target MOC3 format enum
     * @param rank monotonic version ordering rank
     * @param maxParameterBindingsPerObject maximum natively supported parameter bindings per object
     */
    record FormatProfile(CubismMocFormat format, int rank, int maxParameterBindingsPerObject) {
        /**
         * Validates non-null format and positive bounds.
         *
         * @param format target MOC3 format enum
         * @param rank monotonic version ordering rank
         * @param maxParameterBindingsPerObject maximum natively supported parameter bindings per object
         */
        public FormatProfile {
            Objects.requireNonNull(format, "format");
            if (rank < 1 || maxParameterBindingsPerObject < 1) {
                throw new IllegalArgumentException("FormatProfile bounds must be positive");
            }
        }
    }

    /**
     * Declarative compatibility rule for one Cubism model feature.
     *
     * @param id stable machine-readable feature identifier
     * @param requiredFormat minimum MOC3 format that natively supports this feature
     * @param handling degradation classification when targeting an older format
     * @param note human-readable explanation of the degradation
     * @param suggestion actionable remediation guidance
     */
    record FeatureRule(
            String id,
            CubismMocFormat requiredFormat,
            RuntimeExportFidelityHandling handling,
            String note,
            String suggestion) {
        /**
         * Validates non-null and non-blank fields.
         *
         * @param id stable machine-readable feature identifier
         * @param requiredFormat minimum MOC3 format that natively supports this feature
         * @param handling degradation classification when targeting an older format
         * @param note human-readable explanation of the degradation
         * @param suggestion actionable remediation guidance
         */
        public FeatureRule {
            Objects.requireNonNull(id, "id");
            if (id.isBlank()) {
                throw new IllegalArgumentException("id must not be blank");
            }
            Objects.requireNonNull(requiredFormat, "requiredFormat");
            Objects.requireNonNull(handling, "handling");
            Objects.requireNonNull(note, "note");
            Objects.requireNonNull(suggestion, "suggestion");
        }
    }
}
