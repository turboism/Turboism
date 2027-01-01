package dev.turboism.mapping.verification.contract;

import dev.turboism.compatibility.policy.ReviewedReleaseTable;
import dev.turboism.sdk.json.Json;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses and expands schema v2 and legacy flat reviewed host-fact JSON documents into immutable
 * per-version class and named-value tables.
 */
final class ReviewedResourceDocumentParser {

    private static final String DEFAULT_KEY = "default";
    private static final String OVERRIDES_KEY = "overrides";
    private static final String VALUES_KEY = "values";
    private static final String FORMAT_KEY = "format";
    private static final String EXPECTED_FORMAT = "turboism.host-table/v2";
    private static final String SCHEMA_VERSION_KEY = "schemaVersion";
    private static final int EXPECTED_SCHEMA_VERSION = 2;
    private static final String SUPPORTED_SINCE_KEY = "supportedSince";
    private static final String RANGE_SEPARATOR = "..";

    private ReviewedResourceDocumentParser() {}

    static String readFully(final InputStream input) throws IOException {
        final StringBuilder buffer = new StringBuilder(8192);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            final char[] chunk = new char[4096];
            for (int read; (read = reader.read(chunk)) >= 0; ) {
                buffer.append(chunk, 0, read);
            }
        }
        return buffer.toString();
    }

    /**
     * Parses one table document and resolves it to version to classes.
     *
     * <p>A document that names {@code format}, {@code schemaVersion}, {@code supportedSince},
     * {@code default}, or {@code overrides} is compact/v2; every other document is legacy flat
     * and its keys are version labels.</p>
     */
    static Table parseTable(final String json, final String source) {
        final Document document = parseDocument(json, source);
        final boolean hasV2Header = document.format() != null || document.schemaVersion() != null;
        if (hasV2Header) {
            if (!EXPECTED_FORMAT.equals(document.format())) {
                throw new IllegalStateException(
                        "unsupported or missing '" + FORMAT_KEY + "' '" + document.format() + "' in " + source);
            }
            if (document.schemaVersion() == null || document.schemaVersion() != EXPECTED_SCHEMA_VERSION) {
                throw new IllegalStateException("missing or unsupported '" + SCHEMA_VERSION_KEY + "' '"
                        + document.schemaVersion() + "' in " + source);
            }
        }
        if (!hasV2Header
                && document.supportedSince() == null
                && document.defaultClasses() == null
                && document.overrides() == null) {
            if (document.values() != null) {
                throw new IllegalStateException("legacy target class table declares '" + VALUES_KEY + "' in " + source);
            }
            final Map<String, List<String>> legacy =
                    Collections.unmodifiableMap(new LinkedHashMap<>(document.versions()));
            return new Table(legacy, Map.of(), Collections.unmodifiableSet(new LinkedHashSet<>(legacy.keySet())));
        }
        if (document.defaultClasses() == null) {
            throw new IllegalStateException("compact target class table lacks '" + DEFAULT_KEY + "' in " + source);
        }
        if (!document.versions().isEmpty()) {
            throw new IllegalStateException(
                    "compact target class table mixes '" + DEFAULT_KEY + "' with version keys in " + source);
        }
        return resolveCompact(document, source);
    }

    /** Expands {@code default} plus {@code overrides} across every reviewed version. */
    private static Table resolveCompact(final Document document, final String source) {
        final List<String> defaults = document.defaultClasses();
        final Map<String, List<String>> overrides = document.overrides() == null ? Map.of() : document.overrides();
        // Reviewed order, oldest first: the resolved map must not depend on the
        // unspecified iteration order of the reviewed version set.
        final List<String> reviewed = reviewedVersionsInOrder();
        final Set<String> supported = document.supportedSince() != null
                ? versionsSince(document.supportedSince(), reviewed, source)
                : Collections.unmodifiableSet(new LinkedHashSet<>(reviewed));
        final Map<String, List<String>> expandedOverrides = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> entry : overrides.entrySet()) {
            final String selector = entry.getKey();
            final List<String> classes = entry.getValue();
            if (classes.equals(defaults)) {
                throw new IllegalStateException(
                        "target class table override '" + selector + "' repeats '" + DEFAULT_KEY + "' in " + source);
            }
            for (final String version : expandSelector(selector, reviewed, source, "override")) {
                if (expandedOverrides.put(version, classes) != null) {
                    throw new IllegalStateException(
                            "target class table override overlaps on version '" + version + "' in " + source);
                }
            }
        }
        final Map<String, List<String>> resolved = new LinkedHashMap<>();
        Map<String, Map<String, String>> catalog = null;
        for (final String version : reviewed) {
            final List<String> raw = expandedOverrides.get(version);
            final List<String> rawList = raw != null ? raw : defaults;
            if (ReviewedHostSymbolLookup.containsSymbolRef(rawList)) {
                if (catalog == null) {
                    catalog = ReviewedHostSymbolLookup.hostClassCatalog(reviewed);
                }
                resolved.put(version, ReviewedHostSymbolLookup.resolveSymbolRefs(rawList, version, catalog, source));
            } else {
                resolved.put(version, rawList);
            }
        }
        return new Table(Collections.unmodifiableMap(resolved), resolveValues(document, reviewed, source), supported);
    }

    private static Map<String, Map<String, String>> resolveValues(
            final Document document, final List<String> reviewed, final String source) {
        if (document.values() == null) {
            return Map.of();
        }
        final Map<String, String> defaults = document.values();
        final Map<String, Map<String, String>> overrides =
                document.valueOverrides() == null ? Map.of() : document.valueOverrides();
        final Map<String, Map<String, String>> expandedOverrides = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<String, String>> entry : overrides.entrySet()) {
            final String selector = entry.getKey();
            final Map<String, String> patch = entry.getValue();
            final Map<String, String> merged = new LinkedHashMap<>(defaults);
            for (final Map.Entry<String, String> field : patch.entrySet()) {
                if (field.getValue() == null) {
                    merged.remove(field.getKey());
                } else {
                    merged.put(field.getKey(), field.getValue());
                }
            }
            if (merged.equals(defaults)) {
                throw new IllegalStateException("target class table '" + VALUES_KEY + "' override '" + selector
                        + "' repeats '" + DEFAULT_KEY + "' in " + source);
            }
            final Map<String, String> immutableMerged = Collections.unmodifiableMap(merged);
            for (final String version : expandSelector(selector, reviewed, source, VALUES_KEY + " override")) {
                if (expandedOverrides.put(version, immutableMerged) != null) {
                    throw new IllegalStateException("target class table '" + VALUES_KEY
                            + "' override overlaps on version '" + version + "' in " + source);
                }
            }
        }
        final Map<String, Map<String, String>> resolved = new LinkedHashMap<>();
        Map<String, Map<String, String>> catalog = null;
        for (final String version : reviewed) {
            final Map<String, String> raw = expandedOverrides.get(version);
            final Map<String, String> rawMap = raw != null ? raw : defaults;
            if (ReviewedHostSymbolLookup.containsValueSymbolRef(rawMap)) {
                if (catalog == null) {
                    catalog = ReviewedHostSymbolLookup.hostClassCatalog(reviewed);
                }
                resolved.put(
                        version, ReviewedHostSymbolLookup.resolveValueSymbolRefs(rawMap, version, catalog, source));
            } else {
                resolved.put(version, rawMap);
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    static List<String> expandSelector(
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

    static Set<String> versionsSince(final String since, final List<String> reviewed, final String source) {
        final int startIndex = reviewed.indexOf(since);
        if (startIndex < 0) {
            throw new IllegalStateException("target class table '" + SUPPORTED_SINCE_KEY
                    + "' names unreviewed version '" + since + "' in " + source);
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(reviewed.subList(startIndex, reviewed.size())));
    }

    static List<String> reviewedVersionsInOrder() {
        return ReviewedReleaseTable.versions();
    }

    private static Document parseDocument(final String json, final String source) {
        final Map<String, ?> root = parseJsonObject(json, source);
        final Map<String, List<String>> versions = new LinkedHashMap<>();
        final Map<String, List<String>> overrides = new LinkedHashMap<>();
        String format = null;
        Integer schemaVersion = null;
        String supportedSince = null;
        List<String> defaultClasses = null;
        Map<String, String> defaultValues = null;
        final Map<String, Map<String, String>> valueOverrides = new LinkedHashMap<>();
        boolean sawOverrides = false;
        boolean sawValues = false;
        if (root.isEmpty()) {
            return new Document(null, null, null, versions, null, null, null, null);
        }
        for (final Map.Entry<String, ?> entry : root.entrySet()) {
            final String key = entry.getKey();
            final Object value = entry.getValue();
            if (FORMAT_KEY.equals(key)) {
                format = expectString(value, FORMAT_KEY, source);
            } else if (SCHEMA_VERSION_KEY.equals(key)) {
                schemaVersion = expectInt(value, SCHEMA_VERSION_KEY, source);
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
                supportedSince,
                versions,
                defaultClasses,
                sawOverrides ? overrides : null,
                sawValues ? defaultValues : null,
                sawValues ? valueOverrides : null);
    }

    /**
     * Parses one {@code values} block: a {@code default} map of named strings plus
     * sparse per-version or per-range override maps that merge onto {@code default}.
     */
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

    static Map<String, String> parseValueMap(final Map<?, ?> rawMap, final String source, final boolean allowNull) {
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

    static Map<String, ?> parseJsonObject(final String json, final String source) {
        try {
            return Json.parseObject(json);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalStateException(failure.getMessage() + " in " + source, failure);
        }
    }

    static Map<?, ?> expectObject(final Object value, final String field, final String source) {
        if (value instanceof Map<?, ?> map) {
            return map;
        }
        throw new IllegalStateException("expected object for '" + field + "' in " + source);
    }

    static List<?> expectArray(final Object value, final String field, final String source) {
        if (value instanceof List<?> list) {
            return list;
        }
        throw new IllegalStateException("expected array for '" + field + "' in " + source);
    }

    static String expectString(final Object value, final String field, final String source) {
        if (value instanceof String text) {
            return text;
        }
        throw new IllegalStateException("expected string for '" + field + "' in " + source);
    }

    static int expectInt(final Object value, final String field, final String source) {
        if (value instanceof Long number && number >= Integer.MIN_VALUE && number <= Integer.MAX_VALUE) {
            return number.intValue();
        }
        throw new IllegalStateException("expected integer for '" + field + "' in " + source);
    }

    /**
     * One parsed document before shape resolution.
     *
     * @param versions legacy flat version blocks, empty for a compact document
     * @param defaultClasses the compact {@code default} block, or {@code null} when absent
     * @param overrides the compact {@code overrides} blocks, or {@code null} when absent
     * @param values the compact {@code values.default} block, or {@code null} when absent
     * @param valueOverrides the compact {@code values.overrides} blocks, or {@code null} when absent
     */
    record Document(
            String format,
            Integer schemaVersion,
            String supportedSince,
            Map<String, List<String>> versions,
            List<String> defaultClasses,
            Map<String, List<String>> overrides,
            Map<String, String> values,
            Map<String, Map<String, String>> valueOverrides) {}

    /** One {@code values} block before it is expanded across the reviewed versions. */
    record ValueBlock(Map<String, String> defaults, Map<String, Map<String, String>> overrides) {}

    /**
     * One resolved table: the per-version class scope, per-version named values, and supported
     * version set.
     *
     * @param classes version to target classes, in reviewed order
     * @param values version to named values, in reviewed order; empty when the table
     *     declares no {@code values} block
     * @param supportedVersions reviewed versions supported by this table, in reviewed order
     */
    record Table(
            Map<String, List<String>> classes,
            Map<String, Map<String, String>> values,
            Set<String> supportedVersions) {}
}
