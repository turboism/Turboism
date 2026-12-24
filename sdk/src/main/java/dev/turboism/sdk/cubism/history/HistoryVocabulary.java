package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Authoritative, immutable semantic history vocabulary shared across runtime decoders and plugins.
 *
 * <p>Loaded once from the bundled {@code history-vocabulary.json} resource and cached as immutable
 * lookup tables. Every structured target type, Swing Tier-1 domain target, property name, and
 * degradation diagnostic code is declared here alongside its canonical category, allowed change
 * operations, and {@code history.*} localization key.</p>
 */
@CubismEditor
public final class HistoryVocabulary {

    /** Classpath location of the bundled declarative history vocabulary JSON resource. */
    public static final String RESOURCE_PATH = "/dev/turboism/sdk/cubism/history/history-vocabulary.json";

    private static final String EXPECTED_FORMAT = "turboism.history-vocabulary/v1";
    private static final long EXPECTED_SCHEMA_VERSION = 1L;

    private static final Set<String> VALID_TARGET_CATEGORIES =
            Set.of("CORE", "DOMAIN", "ADD_REMOVE", "SWING_TIER2", "SWING_TIER1");
    private static final Set<String> VALID_PROPERTY_CATEGORIES = Set.of("CORE", "DOMAIN", "SWING_TIER2");
    private static final Set<String> VALID_DEGRADATION_CATEGORIES = Set.of("LEGACY", "DETAIL", "SWING");

    private static final HistoryVocabulary STANDARD = loadFromResource(RESOURCE_PATH);

    private final Map<String, TargetEntry> targets;
    private final Map<String, PropertyEntry> properties;
    private final Map<String, DegradationEntry> degradations;
    private final Set<String> requiredI18nKeys;

    private HistoryVocabulary(
            final Map<String, TargetEntry> targets,
            final Map<String, PropertyEntry> properties,
            final Map<String, DegradationEntry> degradations) {
        this.targets = Collections.unmodifiableMap(new LinkedHashMap<>(targets));
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.degradations = Collections.unmodifiableMap(new LinkedHashMap<>(degradations));
        final Set<String> keys = new LinkedHashSet<>();
        for (final TargetEntry entry : this.targets.values()) {
            keys.add(entry.i18nKey());
        }
        for (final PropertyEntry entry : this.properties.values()) {
            keys.add(entry.i18nKey());
        }
        for (final DegradationEntry entry : this.degradations.values()) {
            keys.add(entry.i18nKey());
        }
        this.requiredI18nKeys = Collections.unmodifiableSet(keys);
    }

    /**
     * Returns the cached standard vocabulary loaded from {@link #RESOURCE_PATH}.
     *
     * @return the immutable standard history vocabulary
     */
    public static HistoryVocabulary standard() {
        return STANDARD;
    }

    /**
     * Returns all declared history target types keyed by canonical target type token.
     *
     * @return an unmodifiable map of target type tokens to target entries
     */
    public Map<String, TargetEntry> targets() {
        return targets;
    }

    /**
     * Returns all declared history properties keyed by canonical property name.
     *
     * @return an unmodifiable map of property names to property entries
     */
    public Map<String, PropertyEntry> properties() {
        return properties;
    }

    /**
     * Returns all declared history degradation diagnostic codes keyed by code string.
     *
     * @return an unmodifiable map of degradation codes to degradation entries
     */
    public Map<String, DegradationEntry> degradations() {
        return degradations;
    }

    /**
     * Looks up a declared target entry by canonical target type token.
     *
     * @param targetType the target type token (for example {@code "ART_MESH"} or {@code "SWING.PHYSICS"})
     * @return the matching target entry, or empty if undeclared
     */
    public Optional<TargetEntry> target(final String targetType) {
        if (targetType == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(targets.get(targetType));
    }

    /**
     * Looks up a declared property entry by canonical property name.
     *
     * @param propertyName the property name (for example {@code "opacity"} or {@code "atlasIndex"})
     * @return the matching property entry, or empty if undeclared
     */
    public Optional<PropertyEntry> property(final String propertyName) {
        if (propertyName == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(properties.get(propertyName));
    }

    /**
     * Looks up a declared degradation entry by diagnostic code.
     *
     * @param degradationCode the diagnostic code (for example {@code "history.swing.tier1-projected"})
     * @return the matching degradation entry, or empty if undeclared
     */
    public Optional<DegradationEntry> degradation(final String degradationCode) {
        if (degradationCode == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(degradations.get(degradationCode));
    }

    /**
     * Returns every distinct {@code history.*} localization key referenced by this vocabulary.
     *
     * @return an unmodifiable set of required localization keys
     */
    public Set<String> requiredI18nKeys() {
        return requiredI18nKeys;
    }

    private static HistoryVocabulary loadFromResource(final String resourcePath) {
        try (InputStream stream = HistoryVocabulary.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Missing history vocabulary resource: " + resourcePath);
            }
            final String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return parse(json);
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to read history vocabulary resource: " + resourcePath, failure);
        }
    }

    static HistoryVocabulary parse(final String json) {
        final Map<String, Object> root = HistoryVocabularyParser.parseObject(Objects.requireNonNull(json, "json"));
        final String format = requireNonBlankString(root, "format");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalArgumentException("Unsupported history vocabulary format: " + format);
        }
        final Object rawVersion = root.get("schemaVersion");
        if (!(rawVersion instanceof Long version) || version != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported history vocabulary schemaVersion: " + rawVersion);
        }

        final Map<String, TargetEntry> targets = new LinkedHashMap<>();
        for (final Object rawItem : requireList(root, "targets")) {
            final Map<String, Object> obj = requireObject(rawItem, "targets[]");
            final String type = requireNonBlankString(obj, "type");
            final String category = requireCategory(obj, VALID_TARGET_CATEGORIES);
            final Set<HistoryChange.Operation> operations = parseOperations(requireList(obj, "operations"));
            final String i18nKey = requireI18nKey(obj);
            final TargetEntry entry = new TargetEntry(type, category, operations, i18nKey);
            if (targets.put(type, entry) != null) {
                throw new IllegalArgumentException("Duplicate history vocabulary target type: " + type);
            }
        }

        final Map<String, PropertyEntry> properties = new LinkedHashMap<>();
        for (final Object rawItem : requireList(root, "properties")) {
            final Map<String, Object> obj = requireObject(rawItem, "properties[]");
            final String name = requireNonBlankString(obj, "name");
            final String category = requireCategory(obj, VALID_PROPERTY_CATEGORIES);
            final Set<HistoryChange.Operation> operations = parseOperations(requireList(obj, "operations"));
            final String i18nKey = requireI18nKey(obj);
            final PropertyEntry entry = new PropertyEntry(name, category, operations, i18nKey);
            if (properties.put(name, entry) != null) {
                throw new IllegalArgumentException("Duplicate history vocabulary property: " + name);
            }
        }

        final Map<String, DegradationEntry> degradations = new LinkedHashMap<>();
        for (final Object rawItem : requireList(root, "degradations")) {
            final Map<String, Object> obj = requireObject(rawItem, "degradations[]");
            final String code = requireNonBlankString(obj, "code");
            final String category = requireCategory(obj, VALID_DEGRADATION_CATEGORIES);
            final String i18nKey = requireI18nKey(obj);
            final GroupFallbackBehavior groupBehavior =
                    GroupFallbackBehavior.valueOf(requireNonBlankString(obj, "groupBehavior"));
            final boolean preferDomainTarget = requireBoolean(obj, "preferDomainTarget");
            final DegradationEntry entry =
                    new DegradationEntry(code, category, i18nKey, groupBehavior, preferDomainTarget);
            if (degradations.put(code, entry) != null) {
                throw new IllegalArgumentException("Duplicate history vocabulary degradation code: " + code);
            }
        }

        return new HistoryVocabulary(targets, properties, degradations);
    }

    private static Set<HistoryChange.Operation> parseOperations(final List<Object> rawOps) {
        if (rawOps.isEmpty()) {
            return Set.of();
        }
        final EnumSet<HistoryChange.Operation> ops = EnumSet.noneOf(HistoryChange.Operation.class);
        for (final Object item : rawOps) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("Invalid operation entry in history vocabulary: " + item);
            }
            ops.add(HistoryChange.Operation.valueOf(text));
        }
        return Collections.unmodifiableSet(ops);
    }

    private static String requireCategory(final Map<String, Object> obj, final Set<String> allowed) {
        final String category = requireNonBlankString(obj, "category");
        if (!allowed.contains(category)) {
            throw new IllegalArgumentException("Unsupported history vocabulary category: " + category);
        }
        return category;
    }

    private static String requireI18nKey(final Map<String, Object> obj) {
        final String key = requireNonBlankString(obj, "i18nKey");
        if (!key.startsWith("history.")) {
            throw new IllegalArgumentException("History vocabulary i18nKey must start with 'history.': " + key);
        }
        return key;
    }

    private static String requireNonBlankString(final Map<String, Object> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("Missing or blank string field '" + field + "'");
        }
        return text;
    }

    private static boolean requireBoolean(final Map<String, Object> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof Boolean flag)) {
            throw new IllegalArgumentException("Missing or non-boolean field '" + field + "'");
        }
        return flag;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> requireList(final Map<String, Object> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("Missing or non-array field '" + field + "'");
        }
        return (List<Object>) list;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requireObject(final Object value, final String context) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Expected JSON object for " + context);
        }
        return (Map<String, Object>) map;
    }

    /**
     * One declared history target type in the shared vocabulary.
     *
     * @param type       the canonical target type token
     * @param category   the vocabulary category ({@code CORE}, {@code DOMAIN}, {@code ADD_REMOVE},
     *                   {@code SWING_TIER2}, or {@code SWING_TIER1})
     * @param operations the allowed {@link HistoryChange.Operation} values for this target
     * @param i18nKey    the {@code history.target.*} localization key
     */
    @CubismEditor
    public record TargetEntry(String type, String category, Set<HistoryChange.Operation> operations, String i18nKey) {
        /**
         * Validates and copies a target vocabulary entry.
         *
         * @param type       the canonical target type token
         * @param category   the vocabulary category
         * @param operations the allowed change operations
         * @param i18nKey    the localization key
         */
        public TargetEntry {
            type = Objects.requireNonNull(type, "type");
            category = Objects.requireNonNull(category, "category");
            operations = Set.copyOf(Objects.requireNonNull(operations, "operations"));
            i18nKey = Objects.requireNonNull(i18nKey, "i18nKey");
        }
    }

    /**
     * One declared history property in the shared vocabulary.
     *
     * @param name       the canonical property name
     * @param category   the vocabulary category ({@code CORE}, {@code DOMAIN}, or {@code SWING_TIER2})
     * @param operations the allowed {@link HistoryChange.Operation} values for this property
     * @param i18nKey    the {@code history.property.*} localization key
     */
    @CubismEditor
    public record PropertyEntry(String name, String category, Set<HistoryChange.Operation> operations, String i18nKey) {
        /**
         * Validates and copies a property vocabulary entry.
         *
         * @param name       the canonical property name
         * @param category   the vocabulary category
         * @param operations the allowed change operations
         * @param i18nKey    the localization key
         */
        public PropertyEntry {
            name = Objects.requireNonNull(name, "name");
            category = Objects.requireNonNull(category, "category");
            operations = Set.copyOf(Objects.requireNonNull(operations, "operations"));
            i18nKey = Objects.requireNonNull(i18nKey, "i18nKey");
        }
    }

    /**
     * One declared degradation diagnostic code in the shared vocabulary.
     *
     * @param code               the diagnostic code string
     * @param category           the vocabulary category ({@code LEGACY}, {@code DETAIL}, or {@code SWING})
     * @param i18nKey            the {@code history.entry.fallback.*} localization key
     * @param groupBehavior      how grouped or truncated entries adjust the fallback headline
     * @param preferDomainTarget whether rendering should compose a {@code SWING.*} domain target name when present
     */
    @CubismEditor
    public record DegradationEntry(
            String code,
            String category,
            String i18nKey,
            GroupFallbackBehavior groupBehavior,
            boolean preferDomainTarget) {
        /**
         * Validates a degradation vocabulary entry.
         *
         * @param code               the diagnostic code string
         * @param category           the vocabulary category
         * @param i18nKey            the localization key
         * @param groupBehavior      how grouped or truncated entries adjust the fallback headline
         * @param preferDomainTarget whether rendering should compose a {@code SWING.*} domain target name when present
         */
        public DegradationEntry {
            code = Objects.requireNonNull(code, "code");
            category = Objects.requireNonNull(category, "category");
            i18nKey = Objects.requireNonNull(i18nKey, "i18nKey");
            groupBehavior = Objects.requireNonNull(groupBehavior, "groupBehavior");
        }
    }

    /** Controls how grouped or truncated history entries affect a degradation code's fallback headline. */
    @CubismEditor
    public enum GroupFallbackBehavior {
        /** Always use this degradation entry's own localization key. */
        NONE,
        /** Use {@code history.entry.fallback.group-truncated} when truncated, otherwise this entry's key. */
        GROUP_OR_TRUNCATED,
        /** Use the group or truncated-group fallback when grouped, otherwise this entry's key. */
        GROUP_IF_GROUPED
    }
}
