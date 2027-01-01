package dev.turboism.mapping.schema;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.compatibility.policy.CubismVersion;
import dev.turboism.core.schema.AbstractJsonValidator;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.mapping.verification.HostClassNameRules;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Schema and cross-table consistency validator for {@code turboism.host-table/v2} and
 * {@code turboism.host-table/v3} tables and the canonical {@code turboism.host-class-catalog/v1} catalog.
 *
 * <p>Intended for build-time tooling and automated tests; it never executes on the
 * boot-classpath agent startup path.</p>
 */
public final class HostTableValidator extends AbstractJsonValidator {

    /** Expected format identifier for schema v2 host tables. */
    public static final String HOST_TABLE_FORMAT = "turboism.host-table/v2";

    /** Expected schema version for schema v2 host tables. */
    public static final int HOST_TABLE_SCHEMA_VERSION = 2;

    /** Expected format identifier for schema v3 host tables supporting {@code includes}. */
    public static final String HOST_TABLE_V3_FORMAT = "turboism.host-table/v3";

    /** Expected schema version for schema v3 host tables supporting {@code includes}. */
    public static final int HOST_TABLE_V3_SCHEMA_VERSION = 3;

    /** Expected format identifier for the canonical host-class catalog. */
    public static final String HOST_CLASS_CATALOG_FORMAT = "turboism.host-class-catalog/v1";

    /** Expected schema version for the canonical host-class catalog. */
    public static final int HOST_CLASS_CATALOG_SCHEMA_VERSION = 1;

    /** Classpath resource path of the canonical host-class catalog. */
    public static final String DEFAULT_CATALOG_RESOURCE = "dev/turboism/mapping/host-class-catalog.json";

    private static final Set<String> ALLOWED_FIELDS = Set.of("supportedSince", "default", "overrides", "values");
    private static final Set<String> ALLOWED_V2_ROOT_FIELDS =
            Set.of("format", "schemaVersion", "supportedSince", "default", "overrides", "values");
    private static final Set<String> ALLOWED_V3_ROOT_FIELDS =
            Set.of("format", "schemaVersion", "includes", "supportedSince", "default", "overrides", "values");
    private static final Set<String> ALLOWED_VALUES_FIELDS = Set.of("default", "overrides");
    private static final Set<String> ALLOWED_CATALOG_FIELDS = Set.of("format", "schemaVersion", "symbols");
    private static final Set<String> ALLOWED_SYMBOL_FIELDS = Set.of("default", "overrides");
    private static final Pattern INTERNAL_CLASS_NAME_PATTERN =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*(?:/[A-Za-z_$][A-Za-z0-9_$]*)*$");
    private static final Pattern BINARY_CLASS_NAME_PATTERN =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*(?:\\.[A-Za-z_$][A-Za-z0-9_$]*)+$");
    private static final Pattern DESCRIPTOR_CLASS_PATTERN = Pattern.compile("L([A-Za-z_$][A-Za-z0-9_$/]*);");
    private static final String RANGE_SEPARATOR = "..";
    private static final char SYMBOL_REF_PREFIX = '@';
    private static final String BINARY_SYMBOL_REF_PREFIX = "@binary:";
    private static final String EMBEDDED_SYMBOL_REF_START = "@{";

    private final List<String> reviewedVersions;
    private final Set<String> catalogSymbolIds;

    /**
     * Creates a validator backed by the bundled canonical host-class catalog without
     * restricting version selectors to a fixed release list.
     */
    public HostTableValidator() {
        this(List.of(), loadBundledCatalogSymbolIds());
    }

    /**
     * Creates a validator with an explicit reviewed-version universe and canonical catalog symbol set.
     *
     * @param reviewedVersions ordered list of reviewed Cubism version strings; if empty, any
     *     syntactically valid {@code MAJOR.MINOR.PATCH} version is accepted
     * @param catalogSymbolIds set of valid canonical symbol IDs (without leading {@code '@'})
     */
    public HostTableValidator(final List<String> reviewedVersions, final Set<String> catalogSymbolIds) {
        super(HOST_TABLE_FORMAT, "HOST_TABLE", HOST_TABLE_SCHEMA_VERSION, ALLOWED_FIELDS);
        this.reviewedVersions = List.copyOf(Objects.requireNonNull(reviewedVersions, "reviewedVersions"));
        this.catalogSymbolIds = Set.copyOf(Objects.requireNonNull(catalogSymbolIds, "catalogSymbolIds"));
    }

    /**
     * Loads the bundled canonical catalog symbol IDs from the classpath.
     *
     * @return immutable set of canonical symbol IDs declared in {@link #DEFAULT_CATALOG_RESOURCE}
     */
    public static Set<String> loadBundledCatalogSymbolIds() {
        final ClassLoader loader = HostTableValidator.class.getClassLoader();
        try (InputStream input = loader != null
                ? loader.getResourceAsStream(DEFAULT_CATALOG_RESOURCE)
                : ClassLoader.getSystemResourceAsStream(DEFAULT_CATALOG_RESOURCE)) {
            if (input == null) {
                return Set.of();
            }
            final JsonNode root = RuntimeJson.strict().readTree(input);
            final JsonNode symbols = root.get("symbols");
            if (symbols == null || !symbols.isObject()) {
                return Set.of();
            }
            final Set<String> ids = new LinkedHashSet<>();
            final Iterator<String> names = symbols.fieldNames();
            while (names.hasNext()) {
                ids.add(names.next());
            }
            return Collections.unmodifiableSet(ids);
        } catch (IOException failure) {
            throw new IllegalStateException("unable to read bundled host class catalog", failure);
        }
    }

    @Override
    public List<SchemaValidationError> validate(final JsonNode node) {
        return validate(node, "");
    }

    @Override
    public List<SchemaValidationError> validate(final JsonNode node, final String source) {
        final List<SchemaValidationError> errors = new ArrayList<>();
        if (node == null || !node.isObject()) {
            errors.add(error("HOST_TABLE_INVALID_JSON", "Expected a JSON object", "", source));
            return errors;
        }

        final boolean isV3 = validateHostTableRoot(node, errors, source);

        boolean hasIncludes = false;
        if (isV3 && node.has("includes") && !node.get("includes").isNull()) {
            hasIncludes = validateIncludesArray(node.get("includes"), errors, source);
        }

        if (node.has("supportedSince") && !node.get("supportedSince").isNull()) {
            final JsonNode sinceNode = node.get("supportedSince");
            if (!sinceNode.isTextual() || !isValidVersion(sinceNode.asText())) {
                errors.add(error(
                        "HOST_TABLE_BAD_SUPPORTED_SINCE",
                        "supportedSince must name a valid reviewed version",
                        "supportedSince",
                        source));
            }
        }

        final boolean hasValues = node.has("values") && !node.get("values").isNull();
        List<String> defaultClasses = List.of();
        if (!hasIncludes) {
            requireArrayField(node, "default", "HOST_TABLE_MISSING", errors, source);
        }
        if (node.has("default") && !node.get("default").isNull()) {
            if (!node.get("default").isArray()) {
                if (hasIncludes) {
                    errors.add(error("HOST_TABLE_MISSING", "Missing required array field: default", "default", source));
                }
            } else {
                defaultClasses =
                        validateClassArray(node.get("default"), "default", hasIncludes || hasValues, errors, source);
            }
        }

        if (node.has("overrides") && !node.get("overrides").isNull()) {
            validateClassOverrides(node.get("overrides"), defaultClasses, errors, source);
        }

        if (node.has("values") && !node.get("values").isNull()) {
            validateValuesBlock(node.get("values"), errors, source);
        }

        return errors;
    }

    private boolean validateHostTableRoot(
            final JsonNode node, final List<SchemaValidationError> errors, final String source) {
        requireStringField(node, "format", "HOST_TABLE_MISSING", errors, source);
        requireIntegerField(node, "schemaVersion", "HOST_TABLE_MISSING", errors, source);

        boolean isV3 = false;
        if (node.has("format") && node.get("format").isTextual()) {
            final String actualFormat = node.get("format").asText("");
            if (HOST_TABLE_V3_FORMAT.equals(actualFormat)) {
                isV3 = true;
            } else if (!HOST_TABLE_FORMAT.equals(actualFormat)) {
                errors.add(error(
                        "HOST_TABLE_BAD_FORMAT",
                        "format must be " + HOST_TABLE_FORMAT + " or " + HOST_TABLE_V3_FORMAT,
                        "format",
                        source));
            }
        }

        final int expectedVersion = isV3 ? HOST_TABLE_V3_SCHEMA_VERSION : HOST_TABLE_SCHEMA_VERSION;
        if (node.has("schemaVersion") && !node.get("schemaVersion").isNull()) {
            final int actualVersion = node.get("schemaVersion").asInt(-1);
            if (actualVersion != expectedVersion) {
                errors.add(error(
                        "HOST_TABLE_BAD_SCHEMA_VERSION",
                        "schemaVersion must be " + expectedVersion,
                        "schemaVersion",
                        source));
            }
        }

        final Set<String> allowed = isV3 ? ALLOWED_V3_ROOT_FIELDS : ALLOWED_V2_ROOT_FIELDS;
        final Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = fields.next();
            if (!allowed.contains(entry.getKey())) {
                errors.add(error(
                        "HOST_TABLE_UNKNOWN_FIELD",
                        "Unknown top-level field: " + entry.getKey(),
                        entry.getKey(),
                        source));
            }
        }
        return isV3;
    }

    private boolean validateIncludesArray(
            final JsonNode includesNode, final List<SchemaValidationError> errors, final String source) {
        if (!includesNode.isArray() || includesNode.isEmpty()) {
            errors.add(error(
                    "HOST_TABLE_BAD_INCLUDE",
                    "includes must be a non-empty array of relative .json table paths",
                    "includes",
                    source));
            return false;
        }
        final Set<String> seen = new HashSet<>();
        boolean anyValid = false;
        for (int i = 0; i < includesNode.size(); i++) {
            final JsonNode item = includesNode.get(i);
            final String itemPath = "includes[" + i + "]";
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                errors.add(
                        error("HOST_TABLE_BAD_INCLUDE", "Include entry must be a non-blank string", itemPath, source));
                continue;
            }
            final String includePath = item.asText();
            if (!isSafeIncludePath(includePath)) {
                errors.add(error(
                        "HOST_TABLE_BAD_INCLUDE",
                        "Include path must be a safe relative .json path: " + includePath,
                        itemPath,
                        source));
                continue;
            }
            if (!seen.add(includePath)) {
                errors.add(error(
                        "HOST_TABLE_DUPLICATE_INCLUDE", "Duplicate include path: " + includePath, itemPath, source));
                continue;
            }
            anyValid = true;
        }
        return anyValid;
    }

    private static boolean isSafeIncludePath(final String path) {
        return !path.isBlank()
                && path.endsWith(".json")
                && !path.startsWith("/")
                && !path.contains("\\")
                && !path.contains("..");
    }

    /**
     * Validates a set of host tables individually and checks cross-table consistency to reject
     * duplicate raw obfuscated class entries with conflicting version overrides.
     *
     * @param tables map of table source label to parsed JSON document
     * @return all schema and cross-table consistency errors discovered across {@code tables}
     */
    public List<SchemaValidationError> validateAll(final Map<String, JsonNode> tables) {
        Objects.requireNonNull(tables, "tables");
        final List<SchemaValidationError> errors = new ArrayList<>();
        // Track raw obfuscated class name -> (source -> set of override selectors where it is absent or altered)
        final Map<String, Map<String, Set<String>>> rawObfuscatedProfiles = new LinkedHashMap<>();

        for (final Map.Entry<String, JsonNode> entry : tables.entrySet()) {
            final String source = entry.getKey();
            final JsonNode doc = entry.getValue();
            errors.addAll(validate(doc, source));
            if (doc == null
                    || !doc.isObject()
                    || !doc.has("default")
                    || !doc.get("default").isArray()) {
                continue;
            }
            final Set<String> defaultRaw = new LinkedHashSet<>();
            for (final JsonNode item : doc.get("default")) {
                if (item.isTextual()) {
                    final String text = item.asText();
                    if (!isSymbolRef(text) && isObfuscatedClassName(text)) {
                        defaultRaw.add(text);
                    }
                }
            }
            final Map<String, Set<String>> overridesBySelector = new LinkedHashMap<>();
            if (doc.has("overrides") && doc.get("overrides").isObject()) {
                final Iterator<Map.Entry<String, JsonNode>> ovr =
                        doc.get("overrides").fields();
                while (ovr.hasNext()) {
                    final Map.Entry<String, JsonNode> ovrEntry = ovr.next();
                    if (ovrEntry.getValue().isArray()) {
                        final Set<String> present = new HashSet<>();
                        for (final JsonNode item : ovrEntry.getValue()) {
                            if (item.isTextual()) {
                                present.add(item.asText());
                            }
                        }
                        overridesBySelector.put(ovrEntry.getKey(), present);
                    }
                }
            }
            for (final String rawClass : defaultRaw) {
                final Set<String> absentSelectors = new LinkedHashSet<>();
                for (final Map.Entry<String, Set<String>> ovrEntry : overridesBySelector.entrySet()) {
                    if (!ovrEntry.getValue().contains(rawClass)) {
                        absentSelectors.add(ovrEntry.getKey());
                    }
                }
                rawObfuscatedProfiles
                        .computeIfAbsent(rawClass, ignored -> new LinkedHashMap<>())
                        .put(source, absentSelectors);
            }
        }

        for (final Map.Entry<String, Map<String, Set<String>>> entry : rawObfuscatedProfiles.entrySet()) {
            final Map<String, Set<String>> perTable = entry.getValue();
            if (perTable.size() < 2) {
                continue;
            }
            final Set<Set<String>> distinctOverrideSets = new HashSet<>(perTable.values());
            if (distinctOverrideSets.size() > 1) {
                errors.add(error(
                        "HOST_TABLE_CONFLICTING_OVERRIDE",
                        "Raw obfuscated class '" + entry.getKey() + "' has conflicting version overrides across tables "
                                + perTable.keySet() + "; reference a canonical @symbolId instead",
                        "default",
                        String.join(", ", perTable.keySet())));
            }
        }
        validateIncludesGraph(tables, errors);
        return errors;
    }

    private void validateIncludesGraph(final Map<String, JsonNode> tables, final List<SchemaValidationError> errors) {
        final Map<String, List<String>> includesByTable = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : tables.entrySet()) {
            final String source = entry.getKey();
            final JsonNode doc = entry.getValue();
            if (doc == null
                    || !doc.isObject()
                    || !doc.has("includes")
                    || !doc.get("includes").isArray()) {
                continue;
            }
            if (!HOST_TABLE_V3_FORMAT.equals(doc.path("format").asText(""))) {
                continue;
            }
            final List<String> includes = new ArrayList<>();
            final JsonNode incArray = doc.get("includes");
            for (int i = 0; i < incArray.size(); i++) {
                final JsonNode item = incArray.get(i);
                if (!item.isTextual() || !isSafeIncludePath(item.asText())) {
                    continue;
                }
                final String target = item.asText();
                if (!tables.containsKey(target)) {
                    errors.add(error(
                            "HOST_TABLE_UNKNOWN_INCLUDE",
                            "Unknown included host table: " + target,
                            "includes[" + i + "]",
                            source));
                } else {
                    includes.add(target);
                }
            }
            includesByTable.put(source, includes);
        }

        final Set<String> cyclicTables = new HashSet<>();
        for (final String source : includesByTable.keySet()) {
            final List<String> path = new ArrayList<>();
            final Set<String> visiting = new LinkedHashSet<>();
            if (detectIncludeCycle(source, includesByTable, visiting, path)) {
                cyclicTables.add(source);
                errors.add(error(
                        "HOST_TABLE_CYCLIC_INCLUDE",
                        "Circular host table include detected: " + String.join(" -> ", path),
                        "includes",
                        source));
            }
        }

        final Map<String, Map<String, String>> resolvedValueOwnersCache = new HashMap<>();
        for (final Map.Entry<String, List<String>> entry : includesByTable.entrySet()) {
            final String source = entry.getKey();
            if (cyclicTables.contains(source)) {
                continue;
            }
            final Map<String, String> mergedOwners = new LinkedHashMap<>();
            for (final String includeTarget : entry.getValue()) {
                if (cyclicTables.contains(includeTarget)) {
                    continue;
                }
                final Map<String, String> targetOwners =
                        collectTransitiveValueOwners(includeTarget, tables, includesByTable, resolvedValueOwnersCache);
                for (final Map.Entry<String, String> kv : targetOwners.entrySet()) {
                    final String existingOwner = mergedOwners.putIfAbsent(kv.getKey(), kv.getValue());
                    if (existingOwner != null && !existingOwner.equals(kv.getValue())) {
                        errors.add(error(
                                "HOST_TABLE_CONFLICTING_INCLUDE_VALUE",
                                "Conflicting values key '"
                                        + kv.getKey()
                                        + "' declared by both '"
                                        + existingOwner
                                        + "' and '"
                                        + kv.getValue()
                                        + "'",
                                "includes",
                                source));
                    }
                }
            }
        }
    }

    private static boolean detectIncludeCycle(
            final String current,
            final Map<String, List<String>> includesByTable,
            final Set<String> visiting,
            final List<String> path) {
        if (!visiting.add(current)) {
            path.add(current);
            return true;
        }
        path.add(current);
        final List<String> children = includesByTable.get(current);
        if (children != null) {
            for (final String child : children) {
                if (detectIncludeCycle(child, includesByTable, visiting, path)) {
                    return true;
                }
            }
        }
        path.remove(path.size() - 1);
        visiting.remove(current);
        return false;
    }

    private static Map<String, String> collectTransitiveValueOwners(
            final String tableKey,
            final Map<String, JsonNode> tables,
            final Map<String, List<String>> includesByTable,
            final Map<String, Map<String, String>> cache) {
        final Map<String, String> cached = cache.get(tableKey);
        if (cached != null) {
            return cached;
        }
        final Map<String, String> owners = new LinkedHashMap<>();
        final List<String> children = includesByTable.get(tableKey);
        if (children != null) {
            for (final String child : children) {
                owners.putAll(collectTransitiveValueOwners(child, tables, includesByTable, cache));
            }
        }
        final JsonNode doc = tables.get(tableKey);
        if (doc != null
                && doc.isObject()
                && doc.has("values")
                && doc.get("values").isObject()) {
            final JsonNode valuesNode = doc.get("values");
            if (valuesNode.has("default") && valuesNode.get("default").isObject()) {
                final Iterator<String> it = valuesNode.get("default").fieldNames();
                while (it.hasNext()) {
                    owners.put(it.next(), tableKey);
                }
            }
            if (valuesNode.has("overrides") && valuesNode.get("overrides").isObject()) {
                final Iterator<Map.Entry<String, JsonNode>> ovr =
                        valuesNode.get("overrides").fields();
                while (ovr.hasNext()) {
                    final JsonNode patch = ovr.next().getValue();
                    if (patch != null && patch.isObject()) {
                        final Iterator<String> it = patch.fieldNames();
                        while (it.hasNext()) {
                            owners.put(it.next(), tableKey);
                        }
                    }
                }
            }
        }
        cache.put(tableKey, owners);
        return owners;
    }

    /**
     * Validates a canonical {@code turboism.host-class-catalog/v1} JSON document.
     *
     * @param catalogNode parsed JSON node of the canonical host-class catalog
     * @param source label identifying the catalog resource or file path
     * @return list of validation errors; empty when valid
     */
    public List<SchemaValidationError> validateCatalog(final JsonNode catalogNode, final String source) {
        final List<SchemaValidationError> errors = new ArrayList<>();
        if (catalogNode == null || !catalogNode.isObject()) {
            errors.add(error("HOST_CATALOG_INVALID_JSON", "Expected a JSON object", "", source));
            return errors;
        }
        final Iterator<String> fields = catalogNode.fieldNames();
        while (fields.hasNext()) {
            final String field = fields.next();
            if (!ALLOWED_CATALOG_FIELDS.contains(field)) {
                errors.add(error(
                        "HOST_CATALOG_UNKNOWN_FIELD", "Unknown top-level catalog field: " + field, field, source));
            }
        }
        if (!catalogNode.has("format")
                || !catalogNode.get("format").isTextual()
                || !HOST_CLASS_CATALOG_FORMAT.equals(catalogNode.get("format").asText())) {
            errors.add(
                    error("HOST_CATALOG_BAD_FORMAT", "format must be " + HOST_CLASS_CATALOG_FORMAT, "format", source));
        }
        if (!catalogNode.has("schemaVersion")
                || !catalogNode.get("schemaVersion").isIntegralNumber()
                || catalogNode.get("schemaVersion").asInt(-1) != HOST_CLASS_CATALOG_SCHEMA_VERSION) {
            errors.add(error(
                    "HOST_CATALOG_BAD_SCHEMA_VERSION",
                    "schemaVersion must be " + HOST_CLASS_CATALOG_SCHEMA_VERSION,
                    "schemaVersion",
                    source));
        }
        if (!catalogNode.has("symbols") || !catalogNode.get("symbols").isObject()) {
            errors.add(error("HOST_CATALOG_MISSING", "Missing required object field: symbols", "symbols", source));
            return errors;
        }
        final Iterator<Map.Entry<String, JsonNode>> symEntries =
                catalogNode.get("symbols").fields();
        while (symEntries.hasNext()) {
            final Map.Entry<String, JsonNode> entry = symEntries.next();
            final String symId = entry.getKey();
            final String path = "symbols." + symId;
            if (symId.isBlank()) {
                errors.add(error("HOST_CATALOG_BAD_SYMBOL", "Symbol id must not be blank", path, source));
                continue;
            }
            final JsonNode defNode = entry.getValue();
            if (defNode == null || !defNode.isObject()) {
                errors.add(error("HOST_CATALOG_BAD_SYMBOL", "Symbol entry must be a JSON object", path, source));
                continue;
            }
            final Iterator<String> symFields = defNode.fieldNames();
            while (symFields.hasNext()) {
                final String sf = symFields.next();
                if (!ALLOWED_SYMBOL_FIELDS.contains(sf)) {
                    errors.add(error(
                            "HOST_CATALOG_UNKNOWN_FIELD", "Unknown symbol field: " + sf, path + "." + sf, source));
                }
            }
            String defaultClass = null;
            if (!defNode.has("default")
                    || !defNode.get("default").isTextual()
                    || defNode.get("default").asText().isBlank()) {
                errors.add(error(
                        "HOST_CATALOG_BAD_SYMBOL",
                        "Symbol requires non-blank default class name",
                        path + ".default",
                        source));
            } else {
                defaultClass = defNode.get("default").asText();
                if (!isValidInternalClassName(defaultClass)) {
                    errors.add(error(
                            "HOST_CATALOG_BAD_SYMBOL",
                            "Symbol default must be a valid JVM internal class name: " + defaultClass,
                            path + ".default",
                            source));
                }
            }
            if (defNode.has("overrides") && !defNode.get("overrides").isNull()) {
                final JsonNode overrides = defNode.get("overrides");
                if (!overrides.isObject()) {
                    errors.add(error(
                            "HOST_CATALOG_BAD_OVERRIDES",
                            "Symbol overrides must be a JSON object",
                            path + ".overrides",
                            source));
                } else {
                    final List<VersionSpan> spans = new ArrayList<>();
                    final Iterator<Map.Entry<String, JsonNode>> ovr = overrides.fields();
                    while (ovr.hasNext()) {
                        final Map.Entry<String, JsonNode> ovrEntry = ovr.next();
                        final String selector = ovrEntry.getKey();
                        final String ovrPath = path + ".overrides." + selector;
                        validateSelector(selector, spans, ovrPath, errors, source);
                        final JsonNode val = ovrEntry.getValue();
                        if (!val.isNull()) {
                            if (!val.isTextual() || val.asText().isBlank()) {
                                errors.add(error(
                                        "HOST_CATALOG_BAD_OVERRIDES",
                                        "Symbol override value must be a non-blank string or null",
                                        ovrPath,
                                        source));
                            } else if (!isValidInternalClassName(val.asText())) {
                                errors.add(error(
                                        "HOST_CATALOG_BAD_OVERRIDES",
                                        "Symbol override value must be a valid JVM internal class name: "
                                                + val.asText(),
                                        ovrPath,
                                        source));
                            } else if (defaultClass != null && defaultClass.equals(val.asText())) {
                                errors.add(error(
                                        "HOST_CATALOG_REDUNDANT_OVERRIDE",
                                        "Symbol override repeats default value",
                                        ovrPath,
                                        source));
                            }
                        }
                    }
                }
            }
        }
        return errors;
    }

    private List<String> validateClassArray(
            final JsonNode arrayNode,
            final String path,
            final boolean allowEmpty,
            final List<SchemaValidationError> errors,
            final String source) {
        if (arrayNode.isEmpty()) {
            if (!allowEmpty) {
                errors.add(error("HOST_TABLE_EMPTY_CLASSES", path + " must contain at least one entry", path, source));
            }
            return List.of();
        }
        final List<String> values = new ArrayList<>(arrayNode.size());
        final Set<String> seen = new HashSet<>();
        for (int i = 0; i < arrayNode.size(); i++) {
            final JsonNode item = arrayNode.get(i);
            final String itemPath = path + "[" + i + "]";
            if (item == null || !item.isTextual() || item.asText().isBlank()) {
                errors.add(error(
                        "HOST_TABLE_BAD_ENTRY", "Target class entry must be a non-blank string", itemPath, source));
                continue;
            }
            final String text = item.asText();
            if (!seen.add(text)) {
                errors.add(
                        error("HOST_TABLE_DUPLICATE_ENTRY", "Duplicate target class entry: " + text, itemPath, source));
                continue;
            }
            if (isSymbolRef(text)) {
                final String symId = text.substring(1);
                if (symId.isBlank() || !catalogSymbolIds.contains(symId)) {
                    errors.add(error(
                            "HOST_TABLE_UNKNOWN_SYMBOL",
                            "Unknown canonical host-class symbol reference: " + text,
                            itemPath,
                            source));
                }
            } else if (HostClassNameRules.requiresCatalogSymbol(text)) {
                errors.add(error(
                        "HOST_TABLE_RAW_OBFUSCATED_CLASS",
                        "Raw host/obfuscated class '"
                                + text
                                + "' must be referenced via a canonical @symbolId in host-class-catalog.json",
                        itemPath,
                        source));
            }
            values.add(text);
        }
        return values;
    }

    private void validateClassOverrides(
            final JsonNode overridesNode,
            final List<String> defaultClasses,
            final List<SchemaValidationError> errors,
            final String source) {
        if (!overridesNode.isObject()) {
            errors.add(error("HOST_TABLE_BAD_OVERRIDES", "overrides must be a JSON object", "overrides", source));
            return;
        }
        final List<VersionSpan> spans = new ArrayList<>();
        final Iterator<Map.Entry<String, JsonNode>> entries = overridesNode.fields();
        while (entries.hasNext()) {
            final Map.Entry<String, JsonNode> entry = entries.next();
            final String selector = entry.getKey();
            final String path = "overrides." + selector;
            validateSelector(selector, spans, path, errors, source);
            if (!entry.getValue().isArray()) {
                errors.add(error("HOST_TABLE_BAD_OVERRIDES", "override entry must be an array", path, source));
                continue;
            }
            final List<String> classes = validateClassArray(entry.getValue(), path, true, errors, source);
            if (!defaultClasses.isEmpty() && classes.equals(defaultClasses)) {
                errors.add(error(
                        "HOST_TABLE_REDUNDANT_OVERRIDE",
                        "override '" + selector + "' repeats default class list",
                        path,
                        source));
            }
        }
    }

    private void validateValuesBlock(
            final JsonNode valuesNode, final List<SchemaValidationError> errors, final String source) {
        if (!valuesNode.isObject()) {
            errors.add(error("HOST_TABLE_BAD_VALUES", "values must be a JSON object", "values", source));
            return;
        }
        final Iterator<String> fields = valuesNode.fieldNames();
        while (fields.hasNext()) {
            final String field = fields.next();
            if (!ALLOWED_VALUES_FIELDS.contains(field)) {
                errors.add(error(
                        "HOST_TABLE_UNKNOWN_FIELD", "Unknown field in values: " + field, "values." + field, source));
            }
        }
        if (!valuesNode.has("default") || !valuesNode.get("default").isObject()) {
            errors.add(error("HOST_TABLE_MISSING", "values requires a default object", "values.default", source));
            return;
        }
        final Map<String, String> defaultValues =
                validateValueMap(valuesNode.get("default"), "values.default", false, errors, source);
        if (valuesNode.has("overrides") && !valuesNode.get("overrides").isNull()) {
            final JsonNode overridesNode = valuesNode.get("overrides");
            if (!overridesNode.isObject()) {
                errors.add(error(
                        "HOST_TABLE_BAD_VALUES", "values.overrides must be a JSON object", "values.overrides", source));
                return;
            }
            final List<VersionSpan> spans = new ArrayList<>();
            final Iterator<Map.Entry<String, JsonNode>> entries = overridesNode.fields();
            while (entries.hasNext()) {
                final Map.Entry<String, JsonNode> entry = entries.next();
                final String selector = entry.getKey();
                final String path = "values.overrides." + selector;
                validateSelector(selector, spans, path, errors, source);
                if (!entry.getValue().isObject()) {
                    errors.add(error("HOST_TABLE_BAD_VALUES", "values override must be a JSON object", path, source));
                    continue;
                }
                final Map<String, String> patch = validateValueMap(entry.getValue(), path, true, errors, source);
                final Map<String, String> merged = new HashMap<>(defaultValues);
                for (final Map.Entry<String, String> kv : patch.entrySet()) {
                    if (kv.getValue() == null) {
                        merged.remove(kv.getKey());
                    } else {
                        merged.put(kv.getKey(), kv.getValue());
                    }
                }
                if (!defaultValues.isEmpty() && merged.equals(defaultValues)) {
                    errors.add(error(
                            "HOST_TABLE_REDUNDANT_OVERRIDE",
                            "values override '" + selector + "' repeats values.default",
                            path,
                            source));
                }
            }
        }
    }

    private Map<String, String> validateValueMap(
            final JsonNode mapNode,
            final String path,
            final boolean allowNull,
            final List<SchemaValidationError> errors,
            final String source) {
        if (mapNode.isEmpty()) {
            errors.add(error("HOST_TABLE_BAD_VALUES", path + " must not be empty", path, source));
            return Map.of();
        }
        final Map<String, String> result = new LinkedHashMap<>();
        final Iterator<Map.Entry<String, JsonNode>> entries = mapNode.fields();
        while (entries.hasNext()) {
            final Map.Entry<String, JsonNode> entry = entries.next();
            final String key = entry.getKey();
            final String entryPath = path + "." + key;
            if (key.isBlank()) {
                errors.add(error("HOST_TABLE_BAD_VALUES", "value key must not be blank", entryPath, source));
                continue;
            }
            final JsonNode val = entry.getValue();
            if (val.isNull()) {
                if (!allowNull) {
                    errors.add(error("HOST_TABLE_BAD_VALUES", "value must not be null", entryPath, source));
                } else {
                    result.put(key, null);
                }
            } else if (!val.isTextual() || val.asText().isBlank()) {
                errors.add(error("HOST_TABLE_BAD_VALUES", "value must be a non-blank string", entryPath, source));
            } else {
                final String text = val.asText();
                validateValueEntry(text, entryPath, errors, source);
                result.put(key, text);
            }
        }
        return result;
    }

    private void validateValueEntry(
            final String text, final String entryPath, final List<SchemaValidationError> errors, final String source) {
        if (text.startsWith(BINARY_SYMBOL_REF_PREFIX)) {
            final String symId = text.substring(BINARY_SYMBOL_REF_PREFIX.length());
            if (symId.isBlank() || !catalogSymbolIds.contains(symId)) {
                errors.add(error(
                        "HOST_TABLE_UNKNOWN_SYMBOL",
                        "Unknown canonical host-class symbol reference: " + text,
                        entryPath,
                        source));
            }
            return;
        }
        if (text.charAt(0) == SYMBOL_REF_PREFIX && !text.startsWith(EMBEDDED_SYMBOL_REF_START)) {
            final String symId = text.substring(1);
            if (symId.isBlank() || !catalogSymbolIds.contains(symId)) {
                errors.add(error(
                        "HOST_TABLE_UNKNOWN_SYMBOL",
                        "Unknown canonical host-class symbol reference: " + text,
                        entryPath,
                        source));
            }
            return;
        }
        if (text.contains(EMBEDDED_SYMBOL_REF_START)) {
            int cursor = 0;
            while (cursor < text.length()) {
                final int start = text.indexOf(EMBEDDED_SYMBOL_REF_START, cursor);
                if (start < 0) {
                    break;
                }
                final int end = text.indexOf('}', start + EMBEDDED_SYMBOL_REF_START.length());
                if (end < 0) {
                    errors.add(error(
                            "HOST_TABLE_UNKNOWN_SYMBOL",
                            "Unterminated canonical host-class symbol reference in: " + text,
                            entryPath,
                            source));
                    break;
                }
                final String symId = text.substring(start + EMBEDDED_SYMBOL_REF_START.length(), end);
                if (symId.isBlank() || !catalogSymbolIds.contains(symId)) {
                    errors.add(error(
                            "HOST_TABLE_UNKNOWN_SYMBOL",
                            "Unknown canonical host-class symbol reference: @{" + symId + "}",
                            entryPath,
                            source));
                }
                cursor = end + 1;
            }
        }
        checkValueForRawObfuscatedClasses(text, entryPath, errors, source);
    }

    private void checkValueForRawObfuscatedClasses(
            final String text, final String entryPath, final List<SchemaValidationError> errors, final String source) {
        if (text.endsWith(".") || text.endsWith("/")) {
            return;
        }
        if (text.endsWith(".class")) {
            final String stripped = text.substring(0, text.length() - ".class".length());
            if (isValidInternalClassName(stripped) && HostClassNameRules.isObfuscatedClassName(stripped)) {
                errors.add(error(
                        "HOST_TABLE_RAW_OBFUSCATED_CLASS",
                        "Raw obfuscated class resource '"
                                + text
                                + "' must reference a canonical @{symbolId} in host-class-catalog.json",
                        entryPath,
                        source));
            }
            return;
        }
        if (text.indexOf('#') >= 0) {
            for (final String part : text.split("#")) {
                if (part.indexOf('/') >= 0
                        && isValidInternalClassName(part)
                        && HostClassNameRules.isObfuscatedClassName(part)) {
                    errors.add(error(
                            "HOST_TABLE_RAW_OBFUSCATED_CLASS",
                            "Raw obfuscated class '"
                                    + part
                                    + "' in value '"
                                    + text
                                    + "' must reference a canonical @{symbolId} in host-class-catalog.json",
                            entryPath,
                            source));
                }
            }
            return;
        }
        final java.util.regex.Matcher descMatcher = DESCRIPTOR_CLASS_PATTERN.matcher(text);
        boolean matchedDescriptor = false;
        while (descMatcher.find()) {
            matchedDescriptor = true;
            final String internal = descMatcher.group(1);
            if (HostClassNameRules.isObfuscatedClassName(internal)) {
                errors.add(error(
                        "HOST_TABLE_RAW_OBFUSCATED_CLASS",
                        "Raw obfuscated class '"
                                + internal
                                + "' in descriptor '"
                                + text
                                + "' must reference a canonical @{symbolId} in host-class-catalog.json",
                        entryPath,
                        source));
            }
        }
        if (matchedDescriptor) {
            return;
        }
        if (text.indexOf('/') >= 0
                && isHostValueClassPrefix(text)
                && !isSyntheticTurboismHelperClass(text)
                && isValidInternalClassName(text)
                && HostClassNameRules.isObfuscatedClassName(text)) {
            errors.add(error(
                    "HOST_TABLE_RAW_OBFUSCATED_CLASS",
                    "Raw obfuscated class '"
                            + text
                            + "' must be referenced via a canonical @symbolId in host-class-catalog.json",
                    entryPath,
                    source));
            return;
        }
        if (text.indexOf('.') >= 0 && BINARY_CLASS_NAME_PATTERN.matcher(text).matches()) {
            final String internal = text.replace('.', '/');
            if (isHostValueClassPrefix(internal)
                    && !isSyntheticTurboismHelperClass(internal)
                    && HostClassNameRules.isObfuscatedClassName(internal)) {
                errors.add(error(
                        "HOST_TABLE_RAW_OBFUSCATED_CLASS",
                        "Raw obfuscated binary class '"
                                + text
                                + "' must be referenced via a canonical @binary:symbolId in host-class-catalog.json",
                        entryPath,
                        source));
            }
        }
    }

    private static boolean isSyntheticTurboismHelperClass(final String internalName) {
        final int slash = internalName.lastIndexOf('/');
        final String simple = slash >= 0 ? internalName.substring(slash + 1) : internalName;
        return simple.startsWith("Turboism");
    }

    private static boolean isHostValueClassPrefix(final String internalName) {
        return internalName.startsWith("com/live2d/")
                || internalName.startsWith("jp/live2d/")
                || internalName.startsWith("jp/noids/");
    }

    private void validateSelector(
            final String selector,
            final List<VersionSpan> seenSpans,
            final String path,
            final List<SchemaValidationError> errors,
            final String source) {
        final VersionSpan span;
        final int rangeIdx = selector.indexOf(RANGE_SEPARATOR);
        if (rangeIdx >= 0) {
            final String start = selector.substring(0, rangeIdx);
            final String end = selector.substring(rangeIdx + RANGE_SEPARATOR.length());
            if (end.contains(RANGE_SEPARATOR) || !isValidVersion(start) || !isValidVersion(end)) {
                errors.add(error(
                        "HOST_TABLE_BAD_VERSION_RANGE",
                        "Malformed or unreviewed version range: '" + selector + "'",
                        path,
                        source));
                return;
            }
            if (compareVersion(start, end) > 0) {
                errors.add(error(
                        "HOST_TABLE_BAD_VERSION_RANGE", "Inverted version range: '" + selector + "'", path, source));
                return;
            }
            span = new VersionSpan(selector, start, end);
        } else {
            if (!isValidVersion(selector)) {
                errors.add(error(
                        "HOST_TABLE_BAD_VERSION_RANGE",
                        "Malformed or unreviewed version selector: '" + selector + "'",
                        path,
                        source));
                return;
            }
            span = new VersionSpan(selector, selector, selector);
        }
        for (final VersionSpan existing : seenSpans) {
            if (overlaps(existing, span)) {
                errors.add(error(
                        "HOST_TABLE_OVERLAPPING_OVERRIDE",
                        "Override selector '" + selector + "' overlaps with '" + existing.raw() + "'",
                        path,
                        source));
                break;
            }
        }
        seenSpans.add(span);
    }

    private boolean isValidVersion(final String version) {
        if (!CubismVersion.isWellFormed(version)) {
            return false;
        }
        return reviewedVersions.isEmpty() || reviewedVersions.contains(version);
    }

    private int compareVersion(final String left, final String right) {
        if (!reviewedVersions.isEmpty()) {
            return Integer.compare(reviewedVersions.indexOf(left), reviewedVersions.indexOf(right));
        }
        return CubismVersion.parse(left).compareTo(CubismVersion.parse(right));
    }

    private boolean overlaps(final VersionSpan first, final VersionSpan second) {
        return compareVersion(first.start(), second.end()) <= 0 && compareVersion(second.start(), first.end()) <= 0;
    }

    private static boolean isSymbolRef(final String entry) {
        return !entry.isEmpty() && entry.charAt(0) == SYMBOL_REF_PREFIX;
    }

    /**
     * Returns whether the given string is a syntactically valid JVM internal class name
     * (slash-separated package and class identifiers, with no {@code '@'} symbol references,
     * dots, whitespace, or descriptor punctuation).
     *
     * @param internalName candidate internal class name
     * @return {@code true} if {@code internalName} matches the JVM internal class name format
     */
    public static boolean isValidInternalClassName(final String internalName) {
        return internalName != null
                && INTERNAL_CLASS_NAME_PATTERN.matcher(internalName).matches();
    }

    /**
     * Returns whether an internal JVM class name contains an obfuscated short class or package segment.
     *
     * @param internalName internal slash-separated JVM class name
     * @return {@code true} if the class name matches the obfuscated naming heuristic
     */
    public static boolean isObfuscatedClassName(final String internalName) {
        return HostClassNameRules.isObfuscatedClassName(internalName);
    }

    private record VersionSpan(String raw, String start, String end) {}
}
