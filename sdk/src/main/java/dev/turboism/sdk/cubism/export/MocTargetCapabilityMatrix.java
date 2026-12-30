package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.core.CoreVersion;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.IdName;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.ModelIndex;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityScanner.SceneIndex;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationDocument;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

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

    // ---- Shared preflight support helpers ----

    private static final int MAX_RUNTIME_ID_LENGTH = 64;
    private static final Pattern RUNTIME_ID_PATTERN = Pattern.compile("^[A-Za-z0-9_]+$");
    private static final int MAX_SCENES_PER_RUN = 64;
    private static final int MIN_V5_3_MAJOR = 5;
    private static final int MIN_V5_3_MINOR = 3;

    static void validateRuntimeIds(
            final RuntimeExportPreflightStage stage,
            final String objectKind,
            final List<IdName> entries,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        final Set<String> seen = new HashSet<>();
        for (final IdName entry : entries) {
            throwIfCancelled(cancelled);
            final String id = entry.id();
            final String name = entry.name();
            if (id == null
                    || id.isBlank()
                    || id.length() > MAX_RUNTIME_ID_LENGTH
                    || !RUNTIME_ID_PATTERN.matcher(id).matches()) {
                collector.add(
                        stage,
                        id == null ? "" : id,
                        objectKind,
                        name,
                        "MOC3_INVALID_RUNTIME_ID",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Invalid Cubism runtime ID '" + id + "' on " + objectKind + " '" + name + "'.",
                        "Use 1-" + MAX_RUNTIME_ID_LENGTH + " ASCII letters, digits, or underscores ([A-Za-z0-9_]+).",
                        id == null || id.isBlank() ? List.of() : List.of(id));
            } else if (!seen.add(id)) {
                collector.add(
                        stage,
                        id,
                        objectKind,
                        name,
                        "MOC3_DUPLICATE_RUNTIME_ID",
                        RuntimeExportPreflightSeverity.ERROR,
                        "Duplicate " + objectKind + " runtime ID '" + id + "'.",
                        "Rename duplicate " + objectKind + " IDs so every runtime ID is unique.",
                        List.of(id));
            }
        }
    }

    static CubismMocFormat resolveTargetFormat(
            final CubismModel model, final String hostVersion, final RuntimeExportPreflightOptions opts) {
        if (opts.targetFormat().isPresent()) {
            return opts.targetFormat().orElseThrow();
        }
        try {
            final Optional<ModelTargetVersion> configured = model.targetVersion();
            if (configured != null && configured.isPresent()) {
                return mapTargetVersion(configured.orElseThrow(), hostVersion);
            }
        } catch (UnsupportedOperationException ignored) {
            // Fall through to host version default.
        }
        if (hostVersion != null && isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, 0)) {
            return CubismMocFormat.V5_03_00;
        }
        return CubismMocFormat.V5_00_00;
    }

    static CubismMocFormat mapTargetVersion(final ModelTargetVersion version, final String hostVersion) {
        return switch (version) {
            case CUBISM_3_0 -> CubismMocFormat.V3_00_00;
            case CUBISM_3_3 -> CubismMocFormat.V3_03_00;
            case CUBISM_4_0 -> CubismMocFormat.V4_00_00;
            case CUBISM_4_2 -> CubismMocFormat.V4_02_00;
            case CUBISM_5_0 -> CubismMocFormat.V5_00_00;
            case CUBISM_5_3 -> CubismMocFormat.V5_03_00;
            case LATEST_NO_SDK ->
                (hostVersion != null && isVersionAtLeast(hostVersion, MIN_V5_3_MAJOR, MIN_V5_3_MINOR, 0))
                        ? CubismMocFormat.V5_03_00
                        : CubismMocFormat.V5_00_00;
        };
    }

    static String resolveHostVersion(final CubismFacade cubism) {
        try {
            final CoreRuntimeInfo core = cubism.coreRuntime();
            if (core != null && core.isAvailable()) {
                final CoreVersion version = core.version();
                if (version != null) {
                    return version.toString();
                }
            }
            return "";
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    static List<AnimationScene> collectModelScenes(final CubismModel model, final Optional<String> sceneGuid) {
        final List<AnimationScene> all = new ArrayList<>();
        try {
            for (final AnimationDocument doc : safeList(model::animationDocuments)) {
                if (doc != null) {
                    all.addAll(safeList(doc::scenes));
                }
            }
        } catch (UnsupportedOperationException ignored) {
            // Animation documents not exposed on this backend.
        }
        return selectScenes(all, sceneGuid);
    }

    static List<AnimationScene> selectScenes(final List<AnimationScene> scenes, final Optional<String> sceneGuid) {
        if (scenes == null || scenes.isEmpty()) {
            return List.of();
        }
        final List<AnimationScene> filtered = new ArrayList<>();
        for (final AnimationScene scene : scenes) {
            if (scene == null) {
                continue;
            }
            if (sceneGuid.isPresent() && !sceneGuid.orElseThrow().equals(scene.guid())) {
                continue;
            }
            filtered.add(scene);
            if (filtered.size() >= MAX_SCENES_PER_RUN) {
                break;
            }
        }
        return List.copyOf(filtered);
    }

    static RuntimeAnimationExportSettings effectiveAnimationSettings(final RuntimeExportPreflightOptions opts) {
        return opts.animationSettings()
                .orElseGet(() -> new RuntimeAnimationExportSettings(
                        "preflight",
                        Set.of(RuntimeAnimationAssetKind.values()),
                        0.0,
                        0.0,
                        List.of(),
                        List.of(),
                        List.of()));
    }

    static boolean isVersionAtLeast(final String version, final int reqMajor, final int reqMinor, final int reqPatch) {
        if (version == null || version.isBlank()) {
            return false;
        }
        final String[] parts = version.trim().split("[^0-9]+");
        if (parts.length < 2) {
            return false;
        }
        try {
            final int major = Integer.parseInt(parts[0]);
            final int minor = Integer.parseInt(parts[1]);
            final int patch = parts.length >= 3 && !parts[2].isEmpty() ? Integer.parseInt(parts[2]) : 0;
            if (major != reqMajor) {
                return major > reqMajor;
            }
            if (minor != reqMinor) {
                return minor > reqMinor;
            }
            return patch >= reqPatch;
        } catch (NumberFormatException ignored) {
            return false;
        }
    }

    static String computeSnapshotId(
            final String documentId, final CubismModel model, final List<AnimationScene> scenes) {
        final StringBuilder payload = new StringBuilder();
        payload.append("doc=").append(documentId == null ? "" : documentId);
        payload.append("|model=").append(model.id().value());
        payload.append("|scenes=");
        for (final AnimationScene scene : scenes) {
            payload.append(scene.guid() == null ? scene.name() : scene.guid()).append(',');
        }
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] hash = digest.digest(payload.toString().getBytes(StandardCharsets.UTF_8));
            return "preflight-" + HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException never) {
            return "preflight-" + Integer.toHexString(payload.toString().hashCode());
        }
    }

    static void throwIfCancelled(final BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean()) {
            throw new CancellationException("Runtime export preflight cancelled.");
        }
    }

    static <T> void validateParameterBindings(
            final List<T> targets,
            final String objectKind,
            final String label,
            final Function<T, String> idFn,
            final Function<T, String> nameFn,
            final Function<T, List<ParameterId>> boundFn,
            final Set<String> validParameterIds,
            final IssueCollector collector,
            final BooleanSupplier cancelled) {
        for (final T target : targets) {
            throwIfCancelled(cancelled);
            final String id = idFn.apply(target);
            final String name = nameFn.apply(target);
            for (final ParameterId paramId : boundFn.apply(target)) {
                if (paramId == null || !validParameterIds.contains(paramId.value())) {
                    final String missing = paramId == null ? "" : paramId.value();
                    collector.error(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            objectKind,
                            name,
                            "MOC3_UNRESOLVED_PARAMETER_BINDING",
                            label + " '" + id + "' binds unknown parameter '" + missing + "'.",
                            "Remove or rebind the missing parameter '" + missing + "' on " + label + " '" + id + "'.",
                            missing.isEmpty() ? List.of(id) : List.of(id, missing));
                }
            }
        }
    }

    static void runSchemaCheck(
            final IssueCollector collector,
            final RuntimeExportPreflightStage stage,
            final String objectId,
            final String objectKind,
            final String objectName,
            final String code,
            final String messagePrefix,
            final String suggestion,
            final Runnable validation) {
        try {
            validation.run();
        } catch (RuntimeException failure) {
            collector.error(
                    stage, objectId, objectKind, objectName, code, messagePrefix + safeMessage(failure), suggestion);
        }
    }

    static <T> List<T> safeList(final Supplier<List<T>> supplier) {
        try {
            final List<T> result = supplier.get();
            return result == null ? List.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    static <K, V> Map<K, V> safeMap(final Supplier<Map<K, V>> supplier) {
        try {
            final Map<K, V> result = supplier.get();
            return result == null ? Map.of() : result;
        } catch (UnsupportedOperationException ignored) {
            return Map.of();
        }
    }

    static List<SceneIndex> captureSceneIndices(
            final List<AnimationScene> boundedScenes,
            final ModelIndex modelIndex,
            final RuntimeExportPreflightOptions opts,
            final RuntimeAnimationExportSettings animSettings,
            final BooleanSupplier cancelled) {
        if (boundedScenes.isEmpty()) {
            return List.of();
        }
        final boolean needMotion3 = opts.includesStage(RuntimeExportPreflightStage.MOTION3);
        final boolean needFade = opts.includesStage(RuntimeExportPreflightStage.FADE);
        final boolean needExp3Scene = opts.includesStage(RuntimeExportPreflightStage.EXP3)
                && opts.includeExpressions()
                && animSettings.expressionParameters().isEmpty();
        if (!needMotion3 && !needFade && !needExp3Scene) {
            return List.of();
        }
        final List<AnimationScene> scenesToIndex =
                (needMotion3 || needFade) ? boundedScenes : List.of(boundedScenes.get(0));
        final boolean collectTrackUserData =
                needMotion3 && animSettings.motionUserData().isEmpty();
        final List<SceneIndex> result = new ArrayList<>(scenesToIndex.size());
        for (final AnimationScene scene : scenesToIndex) {
            throwIfCancelled(cancelled);
            result.add(SceneIndex.capture(scene, modelIndex, collectTrackUserData, needMotion3, cancelled));
        }
        return List.copyOf(result);
    }

    static String safeModelName(final CubismModel model) {
        return safeName(model.id().value(), model::name);
    }

    static String safeName(final String fallbackId, final Supplier<String> nameSupplier) {
        return RuntimeExportFidelityScanner.safeName(fallbackId, nameSupplier);
    }

    static String safeMessage(final RuntimeException failure) {
        final String msg = failure.getMessage();
        return msg == null || msg.isBlank() ? failure.getClass().getSimpleName() : msg;
    }

    record StageOutcome(boolean skipped, String summary) {
        static StageOutcome ran(final String summary) {
            return new StageOutcome(false, summary);
        }

        static StageOutcome skipped(final String summary) {
            return new StageOutcome(true, summary);
        }
    }

    static final class IssueCollector {
        private final int maxFindings;
        private final List<RuntimeExportPreflightIssue> retained = new ArrayList<>();
        private final Map<RuntimeExportPreflightStage, int[]> stageCounts =
                new EnumMap<>(RuntimeExportPreflightStage.class);
        private int totalIssues;
        private int totalErrors;
        private int totalWarnings;
        private boolean truncated;

        IssueCollector(final int maxFindings) {
            this.maxFindings = maxFindings;
            for (final RuntimeExportPreflightStage stage : RuntimeExportPreflightStage.values()) {
                stageCounts.put(stage, new int[3]);
            }
        }

        private void recordCount(
                final RuntimeExportPreflightStage stage, final RuntimeExportPreflightSeverity severity) {
            totalIssues++;
            final int[] counts = stageCounts.get(stage);
            switch (severity) {
                case ERROR -> {
                    totalErrors++;
                    counts[0]++;
                }
                case WARNING -> {
                    totalWarnings++;
                    counts[1]++;
                }
                case INFO -> counts[2]++;
            }
        }

        void add(final RuntimeExportPreflightIssue issue) {
            recordCount(issue.stage(), issue.severity());
            if (retained.size() < maxFindings) {
                retained.add(issue);
            } else {
                truncated = true;
            }
        }

        void add(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final RuntimeExportPreflightSeverity severity,
                final String message,
                final String suggestion,
                final List<String> relatedIds) {
            recordCount(stage, severity);
            if (retained.size() < maxFindings) {
                retained.add(new RuntimeExportPreflightIssue(
                        stage, objectId, objectKind, objectName, code, severity, message, suggestion, relatedIds));
            } else {
                truncated = true;
            }
        }

        void error(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final String message,
                final String suggestion,
                final List<String> relatedIds) {
            add(
                    stage,
                    objectId,
                    objectKind,
                    objectName,
                    code,
                    RuntimeExportPreflightSeverity.ERROR,
                    message,
                    suggestion,
                    relatedIds);
        }

        void error(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final String message,
                final String suggestion) {
            error(stage, objectId, objectKind, objectName, code, message, suggestion, List.of(objectId));
        }

        void modelError(
                final RuntimeExportPreflightStage stage,
                final CubismModel model,
                final String code,
                final String message,
                final String suggestion) {
            error(stage, model.id().value(), "model", safeModelName(model), code, message, suggestion);
        }

        void warning(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final String code,
                final String message,
                final String suggestion,
                final List<String> relatedIds) {
            add(
                    stage,
                    objectId,
                    objectKind,
                    objectName,
                    code,
                    RuntimeExportPreflightSeverity.WARNING,
                    message,
                    suggestion,
                    relatedIds);
        }

        RuntimeExportPreflightStageSummary summarizeStage(
                final RuntimeExportPreflightStage stage, final boolean skipped, final String summary) {
            final int[] counts = stageCounts.get(stage);
            final RuntimeExportPreflightStageStatus status = skipped
                    ? RuntimeExportPreflightStageStatus.SKIPPED
                    : counts[0] > 0
                            ? RuntimeExportPreflightStageStatus.BLOCKED
                            : RuntimeExportPreflightStageStatus.PASSED;
            return new RuntimeExportPreflightStageSummary(stage, status, counts[0], counts[1], counts[2], summary);
        }

        List<RuntimeExportPreflightIssue> issues() {
            return List.copyOf(retained);
        }

        int totalIssues() {
            return totalIssues;
        }

        int totalErrors() {
            return totalErrors;
        }

        int totalWarnings() {
            return totalWarnings;
        }

        boolean truncated() {
            return truncated;
        }
    }
}
