package dev.turboism.sdk.cubism.history;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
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

    /** Prefix identifying an encoded structured history value token. */
    public static final String VALUE_TOKEN_PREFIX = "@hv:";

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
    private final Map<String, ValueTokenEntry> valueTokens;
    private final Map<String, SubEditorDomainEntry> subEditorDomains;
    private final Map<String, SubEditorDomainEntry> subEditorDomainsByTarget;
    private final Set<String> requiredI18nKeys;

    private HistoryVocabulary(
            final Map<String, TargetEntry> targets,
            final Map<String, PropertyEntry> properties,
            final Map<String, DegradationEntry> degradations,
            final Map<String, ValueTokenEntry> valueTokens,
            final Map<String, SubEditorDomainEntry> subEditorDomains) {
        this.targets = Collections.unmodifiableMap(new LinkedHashMap<>(targets));
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.degradations = Collections.unmodifiableMap(new LinkedHashMap<>(degradations));
        this.valueTokens = Collections.unmodifiableMap(new LinkedHashMap<>(valueTokens));
        this.subEditorDomains = Collections.unmodifiableMap(new LinkedHashMap<>(subEditorDomains));
        final Map<String, SubEditorDomainEntry> byTarget = new LinkedHashMap<>();
        for (final SubEditorDomainEntry entry : this.subEditorDomains.values()) {
            for (final String targetType : entry.targetTypes()) {
                byTarget.putIfAbsent(targetType, entry);
            }
        }
        this.subEditorDomainsByTarget = Collections.unmodifiableMap(byTarget);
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
        for (final ValueTokenEntry entry : this.valueTokens.values()) {
            keys.add(entry.i18nKey());
        }
        for (final SubEditorDomainEntry entry : this.subEditorDomains.values()) {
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
     * Returns all declared structured value tokens keyed by canonical token name.
     *
     * @return an unmodifiable map of value token names to value token entries
     */
    public Map<String, ValueTokenEntry> valueTokens() {
        return valueTokens;
    }

    /**
     * Returns all declared sub-editor domain mappings keyed by canonical domain identifier.
     *
     * @return an unmodifiable map of domain identifiers to sub-editor domain entries
     */
    public Map<String, SubEditorDomainEntry> subEditorDomains() {
        return subEditorDomains;
    }

    /**
     * Looks up a declared structured value token entry by canonical token name.
     *
     * @param tokenName the canonical value token name (for example {@code "BOOL_TRUE"} or {@code "IMAGE_SIZE"})
     * @return the matching value token entry, or empty if undeclared
     */
    public Optional<ValueTokenEntry> valueToken(final String tokenName) {
        if (tokenName == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(valueTokens.get(tokenName));
    }

    /**
     * Looks up a declared sub-editor domain entry by canonical domain identifier or associated target type.
     *
     * @param domainOrTargetType the domain identifier (for example {@code "SWING.PHYSICS"} or {@code "ANIMATION"})
     *                           or a target type mapped to a sub-editor domain (for example {@code "ANIMATION_TRACK"})
     * @return the matching sub-editor domain entry, or empty if undeclared
     */
    public Optional<SubEditorDomainEntry> subEditorDomain(final String domainOrTargetType) {
        if (domainOrTargetType == null) {
            return Optional.empty();
        }
        final SubEditorDomainEntry direct = subEditorDomains.get(domainOrTargetType);
        if (direct != null) {
            return Optional.of(direct);
        }
        return Optional.ofNullable(subEditorDomainsByTarget.get(domainOrTargetType));
    }

    /**
     * Looks up the declared sub-editor domain mapped to a specific target type token.
     *
     * @param targetType the target type token (for example {@code "ATLAS_CANVAS"} or {@code "MOTION_SYNC"})
     * @return the matching sub-editor domain entry, or empty if not mapped to a sub-editor domain
     */
    public Optional<SubEditorDomainEntry> subEditorDomainForTarget(final String targetType) {
        if (targetType == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(subEditorDomainsByTarget.get(targetType));
    }

    /**
     * Encodes a boolean flag as a canonical structured value token ({@code BOOL_TRUE} or {@code BOOL_FALSE}).
     *
     * @param value the boolean value
     * @return the encoded structured value token string
     */
    public static String encodeBoolean(final boolean value) {
        return encodeValueToken(value ? "BOOL_TRUE" : "BOOL_FALSE");
    }

    /**
     * Encodes a declared structured value token and its arguments into the canonical {@code @hv:} wire format.
     *
     * @param tokenName the canonical value token name declared in {@link #standard()}
     * @param arguments positional token arguments matching the token's declared arity
     * @return the encoded structured value token string
     * @throws IllegalArgumentException if {@code tokenName} is undeclared or argument count mismatches arity
     */
    public static String encodeValueToken(final String tokenName, final String... arguments) {
        Objects.requireNonNull(arguments, "arguments");
        return encodeValueToken(tokenName, Arrays.asList(arguments));
    }

    /**
     * Encodes a declared structured value token and its argument list into the canonical {@code @hv:} wire format.
     *
     * @param tokenName the canonical value token name declared in {@link #standard()}
     * @param arguments positional token arguments matching the token's declared arity
     * @return the encoded structured value token string
     * @throws IllegalArgumentException if {@code tokenName} is undeclared or argument count mismatches arity
     */
    public static String encodeValueToken(final String tokenName, final List<String> arguments) {
        Objects.requireNonNull(tokenName, "tokenName");
        Objects.requireNonNull(arguments, "arguments");
        final ValueTokenEntry entry = STANDARD.valueToken(tokenName)
                .orElseThrow(() -> new IllegalArgumentException("Undeclared history value token: " + tokenName));
        if (entry.arity() >= 0 && arguments.size() != entry.arity()) {
            throw new IllegalArgumentException("History value token '"
                    + tokenName
                    + "' expects "
                    + entry.arity()
                    + " argument(s) but received "
                    + arguments.size());
        }
        if (arguments.isEmpty()) {
            return VALUE_TOKEN_PREFIX + tokenName;
        }
        final StringBuilder sb = new StringBuilder(VALUE_TOKEN_PREFIX.length() + tokenName.length() + 16);
        sb.append(VALUE_TOKEN_PREFIX).append(tokenName).append('(');
        for (int i = 0; i < arguments.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            escapeTokenArgument(Objects.requireNonNull(arguments.get(i), "argument"), sb);
        }
        sb.append(')');
        return sb.toString();
    }

    /**
     * Parses a canonical {@code @hv:} structured value token string against this vocabulary.
     *
     * <p>Returns {@link Optional#empty()} if the input is null, does not start with
     * {@link #VALUE_TOKEN_PREFIX}, is syntactically malformed, references an undeclared token, or
     * has an argument count that does not match the token's declared arity.</p>
     *
     * @param raw the raw value string from a history change
     * @return the parsed value token and unescaped arguments, or empty if not a valid declared token
     */
    public Optional<ParsedValueToken> parseValueToken(final String raw) {
        if (raw == null || !raw.startsWith(VALUE_TOKEN_PREFIX)) {
            return Optional.empty();
        }
        final int bodyStart = VALUE_TOKEN_PREFIX.length();
        final int openParen = raw.indexOf('(', bodyStart);
        if (openParen < 0) {
            final String tokenName = raw.substring(bodyStart);
            final ValueTokenEntry entry = valueTokens.get(tokenName);
            if (entry == null || (entry.arity() >= 0 && entry.arity() != 0)) {
                return Optional.empty();
            }
            return Optional.of(new ParsedValueToken(entry, List.of()));
        }
        if (raw.charAt(raw.length() - 1) != ')') {
            return Optional.empty();
        }
        final String tokenName = raw.substring(bodyStart, openParen);
        final ValueTokenEntry entry = valueTokens.get(tokenName);
        if (entry == null) {
            return Optional.empty();
        }
        final List<String> args = parseTokenArguments(raw, openParen + 1, raw.length() - 1);
        if (args == null) {
            return Optional.empty();
        }
        if (entry.arity() >= 0 && args.size() != entry.arity()) {
            return Optional.empty();
        }
        return Optional.of(new ParsedValueToken(entry, args));
    }

    private static void escapeTokenArgument(final String arg, final StringBuilder out) {
        for (int i = 0; i < arg.length(); i++) {
            final char ch = arg.charAt(i);
            if (ch == '\\' || ch == ',' || ch == '(' || ch == ')') {
                out.append('\\');
            }
            out.append(ch);
        }
    }

    private static List<String> parseTokenArguments(final String raw, final int start, final int end) {
        if (start == end) {
            return List.of();
        }
        final List<String> args = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        for (int i = start; i < end; i++) {
            final char ch = raw.charAt(i);
            if (ch == '\\') {
                if (i + 1 >= end) {
                    return null;
                }
                current.append(raw.charAt(++i));
            } else if (ch == ',') {
                args.add(current.toString());
                current.setLength(0);
            } else if (ch == '(' || ch == ')') {
                return null;
            } else {
                current.append(ch);
            }
        }
        args.add(current.toString());
        return List.copyOf(args);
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
        final Map<String, ?> root = Json.parseObject(Objects.requireNonNull(json, "json"));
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
            final Map<?, ?> obj = requireObject(rawItem, "targets[]");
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
            final Map<?, ?> obj = requireObject(rawItem, "properties[]");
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
            final Map<?, ?> obj = requireObject(rawItem, "degradations[]");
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

        final Map<String, ValueTokenEntry> valueTokens = new LinkedHashMap<>();
        for (final Object rawItem : optionalList(root, "valueTokens")) {
            final Map<?, ?> obj = requireObject(rawItem, "valueTokens[]");
            final String name = requireNonBlankString(obj, "name");
            final int arity = requireArity(obj, "arity");
            final String i18nKey = requireI18nKey(obj);
            final ValueTokenEntry entry = new ValueTokenEntry(name, arity, i18nKey);
            if (valueTokens.put(name, entry) != null) {
                throw new IllegalArgumentException("Duplicate history vocabulary value token: " + name);
            }
        }

        final Map<String, SubEditorDomainEntry> subEditorDomains = new LinkedHashMap<>();
        for (final Object rawItem : optionalList(root, "subEditorDomains")) {
            final Map<?, ?> obj = requireObject(rawItem, "subEditorDomains[]");
            final String domain = requireNonBlankString(obj, "domain");
            final String i18nKey = requireI18nKey(obj);
            final Set<String> targetTypes = parseStringSet(requireList(obj, "targetTypes"), "targetTypes");
            final SubEditorDomainEntry entry = new SubEditorDomainEntry(domain, i18nKey, targetTypes);
            if (subEditorDomains.put(domain, entry) != null) {
                throw new IllegalArgumentException("Duplicate history vocabulary sub-editor domain: " + domain);
            }
        }

        return new HistoryVocabulary(targets, properties, degradations, valueTokens, subEditorDomains);
    }

    private static Set<HistoryChange.Operation> parseOperations(final List<?> rawOps) {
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

    private static String requireCategory(final Map<?, ?> obj, final Set<String> allowed) {
        final String category = requireNonBlankString(obj, "category");
        if (!allowed.contains(category)) {
            throw new IllegalArgumentException("Unsupported history vocabulary category: " + category);
        }
        return category;
    }

    private static String requireI18nKey(final Map<?, ?> obj) {
        final String key = requireNonBlankString(obj, "i18nKey");
        if (!key.startsWith("history.")) {
            throw new IllegalArgumentException("History vocabulary i18nKey must start with 'history.': " + key);
        }
        return key;
    }

    private static String requireNonBlankString(final Map<?, ?> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalArgumentException("Missing or blank string field '" + field + "'");
        }
        return text;
    }

    private static boolean requireBoolean(final Map<?, ?> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof Boolean flag)) {
            throw new IllegalArgumentException("Missing or non-boolean field '" + field + "'");
        }
        return flag;
    }

    private static List<?> optionalList(final Map<?, ?> obj, final String field) {
        final Object value = obj.get(field);
        if (value == null) {
            return List.of();
        }
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("Non-array field '" + field + "'");
        }
        return list;
    }

    private static int requireArity(final Map<?, ?> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof Long arity) || arity < -1L || arity > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("Invalid integer arity field '" + field + "': " + value);
        }
        return arity.intValue();
    }

    private static Set<String> parseStringSet(final List<?> rawItems, final String field) {
        final Set<String> items = new LinkedHashSet<>();
        for (final Object item : rawItems) {
            if (!(item instanceof String text) || text.isBlank()) {
                throw new IllegalArgumentException("Invalid string entry in '" + field + "': " + item);
            }
            items.add(text);
        }
        return Collections.unmodifiableSet(items);
    }

    private static List<?> requireList(final Map<?, ?> obj, final String field) {
        final Object value = obj.get(field);
        if (!(value instanceof List<?> list)) {
            throw new IllegalArgumentException("Missing or non-array field '" + field + "'");
        }
        return list;
    }

    private static Map<?, ?> requireObject(final Object value, final String context) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Expected JSON object for " + context);
        }
        return map;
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

    /**
     * One declared structured value token in the shared vocabulary.
     *
     * @param name    the canonical value token name (for example {@code "IMAGE_SIZE"} or {@code "BOOL_TRUE"})
     * @param arity   the exact expected argument count, or {@code -1} for variadic list tokens
     * @param i18nKey the {@code history.value.*} localization key
     */
    @CubismEditor
    public record ValueTokenEntry(String name, int arity, String i18nKey) {
        /**
         * Validates a structured value token vocabulary entry.
         *
         * @param name    the canonical value token name
         * @param arity   the expected argument count or {@code -1} for variadic tokens
         * @param i18nKey the localization key
         */
        public ValueTokenEntry {
            name = Objects.requireNonNull(name, "name");
            if (arity < -1) {
                throw new IllegalArgumentException("arity must be >= -1: " + arity);
            }
            i18nKey = Objects.requireNonNull(i18nKey, "i18nKey");
        }
    }

    /**
     * A parsed structured value token paired with its unescaped argument values.
     *
     * @param entry     the declared vocabulary entry for the token
     * @param arguments the unescaped positional arguments
     */
    @CubismEditor
    public record ParsedValueToken(ValueTokenEntry entry, List<String> arguments) {
        /**
         * Validates and copies a parsed structured value token.
         *
         * @param entry     the declared vocabulary entry
         * @param arguments the unescaped positional arguments
         */
        public ParsedValueToken {
            entry = Objects.requireNonNull(entry, "entry");
            arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        }
    }

    /**
     * One declared sub-editor domain mapping in the shared vocabulary.
     *
     * @param domain      the canonical sub-editor domain identifier (for example {@code "SWING.PHYSICS"} or
     *                    {@code "MOTION_SYNC"})
     * @param i18nKey     the {@code history.*} localization key for the sub-editor header title
     * @param targetTypes the set of history target types belonging to this sub-editor domain
     */
    @CubismEditor
    public record SubEditorDomainEntry(String domain, String i18nKey, Set<String> targetTypes) {
        /**
         * Validates and copies a sub-editor domain vocabulary entry.
         *
         * @param domain      the canonical sub-editor domain identifier
         * @param i18nKey     the localization key for the sub-editor header title
         * @param targetTypes the set of associated target types
         */
        public SubEditorDomainEntry {
            domain = Objects.requireNonNull(domain, "domain");
            i18nKey = Objects.requireNonNull(i18nKey, "i18nKey");
            targetTypes = Set.copyOf(Objects.requireNonNull(targetTypes, "targetTypes"));
        }
    }
}
