package dev.turboism.mapping.verification.table;

import dev.turboism.sdk.json.Json;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Boot-classpath-safe JSON parser for {@code turboism.host-table/v2}, {@code turboism.host-table/v3},
 * legacy flat host tables, and {@code turboism.host-class-catalog/v1} resources.
 *
 * <p>Uses only {@link Json} and the JDK standard library so it can run safely during premain agent
 * initialization before Jackson or other runtime libraries are loaded.</p>
 */
public final class HostTableDocumentParser {

    /** File extension of a reviewed table resource. */
    private static final String RESOURCE_SUFFIX = ".json";

    /** Compact-shape key naming the default class list or default values map. */
    private static final String DEFAULT_KEY = "default";

    /** Compact-shape key naming per-version overrides. */
    private static final String OVERRIDES_KEY = "overrides";

    /** Compact-shape key naming the per-version named-value block. */
    private static final String VALUES_KEY = "values";

    /** Schema header key naming the table format identifier. */
    private static final String FORMAT_KEY = "format";

    /** Schema header key naming the integer schema version. */
    private static final String SCHEMA_VERSION_KEY = "schemaVersion";

    /** Schema v3 key naming included base or domain-shard host tables. */
    private static final String INCLUDES_KEY = "includes";

    /** Schema key naming the first reviewed Cubism version supported by the table. */
    private static final String SUPPORTED_SINCE_KEY = "supportedSince";

    /** Inclusive version-range separator for override selectors. */
    private static final String RANGE_SEPARATOR = "..";

    /** Expected format identifier for the canonical host-class catalog. */
    private static final String EXPECTED_CATALOG_FORMAT = "turboism.host-class-catalog/v1";

    /** Expected integer schema version for the canonical host-class catalog. */
    private static final int EXPECTED_CATALOG_SCHEMA_VERSION = 1;

    /** Top-level key naming the symbol definitions map in the host-class catalog. */
    private static final String SYMBOLS_KEY = "symbols";

    private HostTableDocumentParser() {}

    /**
     * Parses a host-table JSON resource into a structured {@link Document} before include expansion
     * and version resolution.
     *
     * @param json raw JSON text
     * @param source resource or file label for error reporting
     * @return the parsed document
     * @throws IllegalStateException when the JSON is malformed or violates structural expectations
     */
    public static Document parseDocument(final String json, final String source) {
        final Map<String, ?> root = parseJsonObject(json, source);
        final Map<String, List<String>> versions = new LinkedHashMap<>();
        final Map<String, List<String>> overrides = new LinkedHashMap<>();
        String format = null;
        Integer schemaVersion = null;
        List<String> includes = null;
        String supportedSince = null;
        List<String> defaultClasses = null;
        Map<String, String> defaultValues = null;
        final Map<String, Map<String, String>> valueOverrides = new LinkedHashMap<>();
        boolean sawOverrides = false;
        boolean sawValues = false;
        if (root.isEmpty()) {
            return new Document(null, null, null, null, versions, null, null, null, null);
        }
        for (final Map.Entry<String, ?> entry : root.entrySet()) {
            final String key = entry.getKey();
            final Object value = entry.getValue();
            if (FORMAT_KEY.equals(key)) {
                format = expectString(value, FORMAT_KEY, source);
            } else if (SCHEMA_VERSION_KEY.equals(key)) {
                schemaVersion = expectInt(value, SCHEMA_VERSION_KEY, source);
            } else if (INCLUDES_KEY.equals(key)) {
                includes = parseIncludesArray(expectArray(value, INCLUDES_KEY, source), source);
            } else if (SUPPORTED_SINCE_KEY.equals(key)) {
                supportedSince = expectString(value, SUPPORTED_SINCE_KEY, source);
            } else if (DEFAULT_KEY.equals(key)) {
                defaultClasses = parseClassArray(expectArray(value, DEFAULT_KEY, source), source);
            } else if (OVERRIDES_KEY.equals(key)) {
                sawOverrides = true;
                parseOverrides(expectObject(value, OVERRIDES_KEY, source), source, overrides);
            } else if (VALUES_KEY.equals(key)) {
                sawValues = true;
                final ValueBlock block = parseValueBlock(expectObject(value, VALUES_KEY, source), source);
                defaultValues = block.defaults();
                valueOverrides.putAll(block.overrides());
            } else {
                versions.put(key, parseClassArray(expectArray(value, key, source), source));
            }
        }
        return new Document(
                format,
                schemaVersion,
                includes,
                supportedSince,
                versions,
                defaultClasses,
                sawOverrides ? overrides : null,
                sawValues ? defaultValues : null,
                sawValues ? valueOverrides : null);
    }

    /**
     * Parses and expands a {@code turboism.host-class-catalog/v1} JSON resource into a map of
     * {@code symbolId -> (version -> internalClassName)}.
     *
     * @param json raw catalog JSON text
     * @param source resource or file label for error reporting
     * @param reviewed reviewed Cubism versions in ascending order
     * @return immutable catalog lookup map
     * @throws IllegalStateException when the catalog is malformed or violates schema constraints
     */
    public static Map<String, Map<String, String>> parseHostClassCatalog(
            final String json, final String source, final List<String> reviewed) {
        final Map<String, ?> root = parseJsonObject(json, source);
        if (root.isEmpty()) {
            throw new IllegalStateException("empty host class catalog in " + source);
        }
        String format = null;
        Integer schemaVersion = null;
        Map<String, Map<String, String>> symbols = null;
        for (final Map.Entry<String, ?> entry : root.entrySet()) {
            final String key = entry.getKey();
            final Object value = entry.getValue();
            if (FORMAT_KEY.equals(key)) {
                format = expectString(value, FORMAT_KEY, source);
            } else if (SCHEMA_VERSION_KEY.equals(key)) {
                schemaVersion = expectInt(value, SCHEMA_VERSION_KEY, source);
            } else if (SYMBOLS_KEY.equals(key)) {
                symbols = parseCatalogSymbols(expectObject(value, SYMBOLS_KEY, source), source, reviewed);
            } else {
                throw new IllegalStateException("unknown key '" + key + "' in " + source);
            }
        }
        if (!EXPECTED_CATALOG_FORMAT.equals(format)) {
            throw new IllegalStateException(
                    "unsupported or missing '" + FORMAT_KEY + "' '" + format + "' in " + source);
        }
        if (schemaVersion == null || schemaVersion != EXPECTED_CATALOG_SCHEMA_VERSION) {
            throw new IllegalStateException(
                    "missing or unsupported '" + SCHEMA_VERSION_KEY + "' '" + schemaVersion + "' in " + source);
        }
        if (symbols == null) {
            throw new IllegalStateException("host class catalog lacks '" + SYMBOLS_KEY + "' in " + source);
        }
        return Map.copyOf(symbols);
    }

    /**
     * Expands a single version or inclusive {@code start..end} range selector against the ordered
     * list of reviewed Cubism versions.
     *
     * @param selector exact version label or inclusive {@code start..end} range
     * @param reviewed reviewed Cubism versions in ascending order
     * @param source resource or file label for error reporting
     * @param context descriptive context for error messages
     * @return matched reviewed versions in ascending order
     * @throws IllegalStateException when the selector is malformed or names unreviewed versions
     */
    public static List<String> expandSelector(
            final String selector, final List<String> reviewed, final String source, final String context) {
        final int rangeIndex = selector.indexOf(RANGE_SEPARATOR);
        if (rangeIndex >= 0) {
            final String start = selector.substring(0, rangeIndex);
            final String end = selector.substring(rangeIndex + RANGE_SEPARATOR.length());
            if (end.contains(RANGE_SEPARATOR)) {
                throw new IllegalStateException(
                        "target class table " + context + " has malformed range '" + selector + "' in " + source);
            }
            final int startIndex = reviewed.indexOf(start);
            final int endIndex = reviewed.indexOf(end);
            if (startIndex < 0 || endIndex < 0 || startIndex > endIndex) {
                throw new IllegalStateException("target class table " + context + " range '" + selector
                        + "' names unreviewed or inverted versions in " + source);
            }
            return reviewed.subList(startIndex, endIndex + 1);
        }
        if (!reviewed.contains(selector)) {
            throw new IllegalStateException(
                    "target class table " + context + " names unreviewed version '" + selector + "' in " + source);
        }
        return List.of(selector);
    }

    /**
     * Returns all reviewed versions from {@code since} onwards in reviewed order.
     *
     * @param since first supported reviewed version
     * @param reviewed reviewed Cubism versions in ascending order
     * @param source resource or file label for error reporting
     * @return immutable set of supported versions in ascending order
     * @throws IllegalStateException when {@code since} is not a reviewed version
     */
    public static Set<String> versionsSince(final String since, final List<String> reviewed, final String source) {
        final int startIndex = reviewed.indexOf(since);
        if (startIndex < 0) {
            throw new IllegalStateException("target class table '" + SUPPORTED_SINCE_KEY
                    + "' names unreviewed version '" + since + "' in " + source);
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(reviewed.subList(startIndex, reviewed.size())));
    }

    private static Map<String, Map<String, String>> parseCatalogSymbols(
            final Map<?, ?> rawSymbols, final String source, final List<String> reviewed) {
        if (rawSymbols.isEmpty()) {
            return Map.of();
        }
        final Map<String, Map<String, String>> symbols = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawSymbols.entrySet()) {
            final String symbolId = expectString(entry.getKey(), SYMBOLS_KEY, source);
            if (symbolId.isBlank()) {
                throw new IllegalStateException("blank symbol id in " + source);
            }
            symbols.put(
                    symbolId,
                    parseCatalogSymbolEntry(
                            expectObject(entry.getValue(), symbolId, source), source, symbolId, reviewed));
        }
        return symbols;
    }

    private static Map<String, String> parseCatalogSymbolEntry(
            final Map<?, ?> rawEntry, final String source, final String symbolId, final List<String> reviewed) {
        if (rawEntry.isEmpty()) {
            throw new IllegalStateException("empty symbol entry '" + symbolId + "' in " + source);
        }
        String defaultClass = null;
        Map<String, String> overrides = null;
        for (final Map.Entry<?, ?> entry : rawEntry.entrySet()) {
            final String key = expectString(entry.getKey(), symbolId, source);
            final Object value = entry.getValue();
            if (DEFAULT_KEY.equals(key)) {
                defaultClass = expectString(value, DEFAULT_KEY, source);
                if (defaultClass.isBlank()) {
                    throw new IllegalStateException(
                            "blank '" + DEFAULT_KEY + "' in symbol '" + symbolId + "' of " + source);
                }
            } else if (OVERRIDES_KEY.equals(key)) {
                overrides = parseValueMap(expectObject(value, OVERRIDES_KEY, source), source, true);
            } else {
                throw new IllegalStateException(
                        "unknown field '" + key + "' in symbol '" + symbolId + "' of " + source);
            }
        }
        if (defaultClass == null) {
            throw new IllegalStateException("symbol '" + symbolId + "' lacks '" + DEFAULT_KEY + "' in " + source);
        }
        final Map<String, String> expandedOverrides = new LinkedHashMap<>();
        final Set<String> overriddenVersions = new LinkedHashSet<>();
        if (overrides != null) {
            for (final Map.Entry<String, String> entry : overrides.entrySet()) {
                final String selector = entry.getKey();
                final String value = entry.getValue();
                if (defaultClass.equals(value)) {
                    throw new IllegalStateException("symbol '" + symbolId + "' override '" + selector + "' repeats '"
                            + DEFAULT_KEY + "' in " + source);
                }
                for (final String version : expandSelector(selector, reviewed, source, "symbol '" + symbolId + "'")) {
                    if (!overriddenVersions.add(version)) {
                        throw new IllegalStateException("symbol '" + symbolId + "' override overlaps on version '"
                                + version + "' in " + source);
                    }
                    if (value != null) {
                        expandedOverrides.put(version, value);
                    }
                }
            }
        }
        final Map<String, String> resolved = new LinkedHashMap<>();
        for (final String version : reviewed) {
            if (overriddenVersions.contains(version)) {
                final String overridden = expandedOverrides.get(version);
                if (overridden != null) {
                    resolved.put(version, overridden);
                }
            } else {
                resolved.put(version, defaultClass);
            }
        }
        return Map.copyOf(resolved);
    }

    private static List<String> parseIncludesArray(final List<?> rawArray, final String source) {
        if (rawArray.isEmpty()) {
            throw new IllegalStateException("'" + INCLUDES_KEY + "' must not be empty in " + source);
        }
        final List<String> includes = new ArrayList<>(rawArray.size());
        for (final Object item : rawArray) {
            final String path = expectString(item, INCLUDES_KEY, source);
            if (path.isBlank()
                    || !path.endsWith(RESOURCE_SUFFIX)
                    || path.startsWith("/")
                    || path.contains("\\")
                    || path.contains("..")) {
                throw new IllegalStateException("invalid include path '" + path + "' in " + source);
            }
            if (includes.contains(path)) {
                throw new IllegalStateException("duplicate include path '" + path + "' in " + source);
            }
            includes.add(path);
        }
        return List.copyOf(includes);
    }

    private static ValueBlock parseValueBlock(final Map<?, ?> rawBlock, final String source) {
        if (rawBlock.isEmpty()) {
            throw new IllegalStateException("'" + VALUES_KEY + "' requires a '" + DEFAULT_KEY + "' block in " + source);
        }
        Map<String, String> defaults = null;
        final Map<String, Map<String, String>> overrides = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawBlock.entrySet()) {
            final String key = expectString(entry.getKey(), VALUES_KEY, source);
            final Object value = entry.getValue();
            if (DEFAULT_KEY.equals(key)) {
                defaults = parseValueMap(expectObject(value, VALUES_KEY + "." + DEFAULT_KEY, source), source, false);
            } else if (OVERRIDES_KEY.equals(key)) {
                parseValueOverrides(expectObject(value, VALUES_KEY + "." + OVERRIDES_KEY, source), source, overrides);
            } else {
                throw new IllegalStateException("unknown field '" + key + "' in '" + VALUES_KEY + "' of " + source);
            }
        }
        if (defaults == null) {
            throw new IllegalStateException("'" + VALUES_KEY + "' requires a '" + DEFAULT_KEY + "' block in " + source);
        }
        return new ValueBlock(defaults, overrides);
    }

    private static void parseValueOverrides(
            final Map<?, ?> rawOverrides, final String source, final Map<String, Map<String, String>> overrides) {
        for (final Map.Entry<?, ?> entry : rawOverrides.entrySet()) {
            final String version = expectString(entry.getKey(), VALUES_KEY + "." + OVERRIDES_KEY, source);
            overrides.put(version, parseValueMap(expectObject(entry.getValue(), version, source), source, true));
        }
    }

    private static Map<String, String> parseValueMap(
            final Map<?, ?> rawMap, final String source, final boolean allowNull) {
        if (rawMap.isEmpty()) {
            throw new IllegalStateException("a named-value block must not be empty in " + source);
        }
        final Map<String, String> values = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawMap.entrySet()) {
            final String id = expectString(entry.getKey(), VALUES_KEY, source);
            final Object rawValue = entry.getValue();
            final String value;
            if (allowNull && rawValue == null) {
                value = null;
            } else {
                value = expectString(rawValue, id, source);
                if (value.isBlank()) {
                    throw new IllegalStateException("blank named value in " + source);
                }
            }
            if (id.isBlank()) {
                throw new IllegalStateException("blank named value in " + source);
            }
            values.put(id, value);
        }
        return Collections.unmodifiableMap(values);
    }

    private static void parseOverrides(
            final Map<?, ?> rawOverrides, final String source, final Map<String, List<String>> overrides) {
        for (final Map.Entry<?, ?> entry : rawOverrides.entrySet()) {
            final String version = expectString(entry.getKey(), OVERRIDES_KEY, source);
            overrides.put(version, parseClassArray(expectArray(entry.getValue(), version, source), source));
        }
    }

    private static List<String> parseClassArray(final List<?> rawArray, final String source) {
        if (rawArray.isEmpty()) {
            return List.of();
        }
        final List<String> classes = new ArrayList<>(rawArray.size());
        for (final Object item : rawArray) {
            final String className = expectString(item, "class array", source);
            if (className.isBlank()) {
                throw new IllegalStateException("blank class name in " + source);
            }
            if (classes.contains(className)) {
                throw new IllegalStateException("duplicate class key '" + className + "' in " + source);
            }
            classes.add(className);
        }
        return List.copyOf(classes);
    }

    private static Map<String, ?> parseJsonObject(final String json, final String source) {
        try {
            return Json.parseObject(json);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalStateException(failure.getMessage() + " in " + source, failure);
        }
    }

    private static Map<?, ?> expectObject(final Object value, final String field, final String source) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        throw new IllegalStateException("expected object for '" + field + "' in " + source);
    }

    private static List<?> expectArray(final Object value, final String field, final String source) {
        if (value instanceof List<?> list) {
            return list;
        }
        throw new IllegalStateException("expected array for '" + field + "' in " + source);
    }

    private static String expectString(final Object value, final String field, final String source) {
        if (value instanceof String text) {
            return text;
        }
        throw new IllegalStateException("expected string for '" + field + "' in " + source);
    }

    private static int expectInt(final Object value, final String field, final String source) {
        if (value instanceof Long number && number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) {
            return number.intValue();
        }
        throw new IllegalStateException("expected integer for '" + field + "' in " + source);
    }

    /**
     * One parsed host-table document before include expansion and version resolution.
     *
     * @param format declared format identifier, or {@code null} for legacy flat tables
     * @param schemaVersion declared integer schema version, or {@code null} for legacy flat tables
     * @param includes v3 relative include paths, or {@code null} when absent
     * @param supportedSince first supported version, or {@code null} when absent
     * @param versions legacy flat version blocks, empty for a compact document
     * @param defaultClasses compact {@code default} class list, or {@code null} when absent
     * @param overrides compact {@code overrides} class lists, or {@code null} when absent
     * @param values compact {@code values.default} map, or {@code null} when absent
     * @param valueOverrides compact {@code values.overrides} patches, or {@code null} when absent
     */
    public record Document(
            String format,
            Integer schemaVersion,
            List<String> includes,
            String supportedSince,
            Map<String, List<String>> versions,
            List<String> defaultClasses,
            Map<String, List<String>> overrides,
            Map<String, String> values,
            Map<String, Map<String, String>> valueOverrides) {}

    /** One {@code values} block before it is expanded across the reviewed versions. */
    private record ValueBlock(Map<String, String> defaults, Map<String, Map<String, String>> overrides) {}
}
