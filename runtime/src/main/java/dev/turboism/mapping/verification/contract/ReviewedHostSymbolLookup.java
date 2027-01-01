package dev.turboism.mapping.verification.contract;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Loads and caches the canonical versioned host-class catalog and expands symbolic
 * {@code @symbol} / {@code @binary:symbol} / {@code @{symbol}} references in reviewed tables.
 */
final class ReviewedHostSymbolLookup {

    private static final String HOST_CLASS_CATALOG_RESOURCE = "dev/turboism/mapping/host-class-catalog.json";
    private static final String EXPECTED_CATALOG_FORMAT = "turboism.host-class-catalog/v1";
    private static final int EXPECTED_CATALOG_SCHEMA_VERSION = 1;
    private static final String FORMAT_KEY = "format";
    private static final String SCHEMA_VERSION_KEY = "schemaVersion";
    private static final String SYMBOLS_KEY = "symbols";
    private static final String DEFAULT_KEY = "default";
    private static final String OVERRIDES_KEY = "overrides";
    private static final char SYMBOL_REF_PREFIX = '@';
    private static final String BINARY_SYMBOL_REF_PREFIX = "@binary:";
    private static final String EMBEDDED_SYMBOL_REF_START = "@{";

    private static volatile Map<String, Map<String, String>> hostClassCatalog;

    private ReviewedHostSymbolLookup() {}

    static Optional<String> catalogClass(final String symbolId, final String version) {
        Objects.requireNonNull(symbolId, "symbolId");
        Objects.requireNonNull(version, "version");
        if (symbolId.isBlank()) {
            throw new IllegalStateException("blank host class catalog symbol id");
        }
        final Map<String, Map<String, String>> catalog =
                hostClassCatalog(ReviewedResourceDocumentParser.reviewedVersionsInOrder());
        final Map<String, String> byVersion = catalog.get(symbolId);
        if (byVersion == null) {
            throw new IllegalStateException("unknown host class catalog symbol '@" + symbolId + "'");
        }
        return Optional.ofNullable(byVersion.get(version));
    }

    static boolean containsSymbolRef(final List<String> entries) {
        for (final String entry : entries) {
            if (!entry.isEmpty() && entry.charAt(0) == SYMBOL_REF_PREFIX) {
                return true;
            }
        }
        return false;
    }

    static List<String> resolveSymbolRefs(
            final List<String> rawList,
            final String version,
            final Map<String, Map<String, String>> catalog,
            final String source) {
        final List<String> expanded = new ArrayList<>(rawList.size());
        for (final String entry : rawList) {
            final String resolvedClass;
            if (!entry.isEmpty() && entry.charAt(0) == SYMBOL_REF_PREFIX) {
                final String symbolId = entry.substring(1);
                if (symbolId.isBlank()) {
                    throw new IllegalStateException("blank host class catalog symbol reference in " + source);
                }
                final Map<String, String> byVersion = catalog.get(symbolId);
                if (byVersion == null) {
                    throw new IllegalStateException("unknown host class catalog symbol '" + entry + "' in " + source);
                }
                resolvedClass = byVersion.get(version);
                if (resolvedClass == null) {
                    continue;
                }
            } else {
                resolvedClass = entry;
            }
            if (expanded.contains(resolvedClass)) {
                throw new IllegalStateException("duplicate resolved class key '" + resolvedClass + "' for version "
                        + version + " in " + source);
            }
            expanded.add(resolvedClass);
        }
        return List.copyOf(expanded);
    }

    static Map<String, Map<String, String>> hostClassCatalog(final List<String> reviewed) {
        final Map<String, Map<String, String>> cached = hostClassCatalog;
        if (cached != null) {
            return cached;
        }
        final ClassLoader loader = ReviewedHostSymbolLookup.class.getClassLoader();
        try (InputStream input = loader != null
                ? loader.getResourceAsStream(HOST_CLASS_CATALOG_RESOURCE)
                : ClassLoader.getSystemResourceAsStream(HOST_CLASS_CATALOG_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException(
                        "host class catalog resource not found: " + HOST_CLASS_CATALOG_RESOURCE);
            }
            final String json = ReviewedResourceDocumentParser.readFully(input);
            final Map<String, Map<String, String>> parsed =
                    parseHostClassCatalog(json, HOST_CLASS_CATALOG_RESOURCE, reviewed);
            hostClassCatalog = parsed;
            return parsed;
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "host class catalog could not be loaded: " + HOST_CLASS_CATALOG_RESOURCE, failure);
        }
    }

    private static Map<String, Map<String, String>> parseHostClassCatalog(
            final String json, final String source, final List<String> reviewed) {
        final Map<String, ?> root = ReviewedResourceDocumentParser.parseJsonObject(json, source);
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
                format = ReviewedResourceDocumentParser.expectString(value, FORMAT_KEY, source);
            } else if (SCHEMA_VERSION_KEY.equals(key)) {
                schemaVersion = ReviewedResourceDocumentParser.expectInt(value, SCHEMA_VERSION_KEY, source);
            } else if (SYMBOLS_KEY.equals(key)) {
                symbols = parseCatalogSymbols(
                        ReviewedResourceDocumentParser.expectObject(value, SYMBOLS_KEY, source), source, reviewed);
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

    private static Map<String, Map<String, String>> parseCatalogSymbols(
            final Map<?, ?> rawSymbols, final String source, final List<String> reviewed) {
        if (rawSymbols.isEmpty()) {
            return Map.of();
        }
        final Map<String, Map<String, String>> symbols = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : rawSymbols.entrySet()) {
            final String symbolId = ReviewedResourceDocumentParser.expectString(entry.getKey(), SYMBOLS_KEY, source);
            if (symbolId.isBlank()) {
                throw new IllegalStateException("blank symbol id in " + source);
            }
            symbols.put(
                    symbolId,
                    parseCatalogSymbolEntry(
                            ReviewedResourceDocumentParser.expectObject(entry.getValue(), symbolId, source),
                            source,
                            symbolId,
                            reviewed));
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
            final String key = ReviewedResourceDocumentParser.expectString(entry.getKey(), symbolId, source);
            final Object value = entry.getValue();
            if (DEFAULT_KEY.equals(key)) {
                defaultClass = ReviewedResourceDocumentParser.expectString(value, DEFAULT_KEY, source);
                if (defaultClass.isBlank()) {
                    throw new IllegalStateException(
                            "blank '" + DEFAULT_KEY + "' in symbol '" + symbolId + "' of " + source);
                }
            } else if (OVERRIDES_KEY.equals(key)) {
                overrides = ReviewedResourceDocumentParser.parseValueMap(
                        ReviewedResourceDocumentParser.expectObject(value, OVERRIDES_KEY, source), source, true);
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
                for (final String version : ReviewedResourceDocumentParser.expandSelector(
                        selector, reviewed, source, "symbol '" + symbolId + "'")) {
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

    /** Expands the {@code values} block across every reviewed version with sparse override merging. */
    static boolean containsValueSymbolRef(final Map<String, String> rawMap) {
        for (final String value : rawMap.values()) {
            if (value != null && value.indexOf(SYMBOL_REF_PREFIX) >= 0) {
                return true;
            }
        }
        return false;
    }

    static Map<String, String> resolveValueSymbolRefs(
            final Map<String, String> rawMap,
            final String version,
            final Map<String, Map<String, String>> catalog,
            final String source) {
        final Map<String, String> expanded = new LinkedHashMap<>(rawMap.size());
        for (final Map.Entry<String, String> entry : rawMap.entrySet()) {
            final String raw = entry.getValue();
            if (raw == null || raw.indexOf(SYMBOL_REF_PREFIX) < 0) {
                expanded.put(entry.getKey(), raw);
                continue;
            }
            final String resolvedValue = resolveSingleValueSymbolRef(raw, version, catalog, source);
            if (resolvedValue != null) {
                expanded.put(entry.getKey(), resolvedValue);
            }
        }
        return Collections.unmodifiableMap(expanded);
    }

    private static String resolveSingleValueSymbolRef(
            final String raw,
            final String version,
            final Map<String, Map<String, String>> catalog,
            final String source) {
        if (raw.startsWith(BINARY_SYMBOL_REF_PREFIX)) {
            final String symbolId = raw.substring(BINARY_SYMBOL_REF_PREFIX.length());
            final String resolvedClass = lookupCatalogSymbol(symbolId, raw, version, catalog, source);
            return resolvedClass == null ? null : resolvedClass.replace('/', '.');
        }
        if (raw.charAt(0) == SYMBOL_REF_PREFIX && !raw.startsWith(EMBEDDED_SYMBOL_REF_START)) {
            final String symbolId = raw.substring(1);
            return lookupCatalogSymbol(symbolId, raw, version, catalog, source);
        }
        final int firstEmbedded = raw.indexOf(EMBEDDED_SYMBOL_REF_START);
        if (firstEmbedded < 0) {
            return raw;
        }
        final StringBuilder sb = new StringBuilder(raw.length() + 32);
        int cursor = 0;
        while (cursor < raw.length()) {
            final int start = raw.indexOf(EMBEDDED_SYMBOL_REF_START, cursor);
            if (start < 0) {
                sb.append(raw, cursor, raw.length());
                break;
            }
            sb.append(raw, cursor, start);
            final int end = raw.indexOf('}', start + EMBEDDED_SYMBOL_REF_START.length());
            if (end < 0) {
                throw new IllegalStateException(
                        "unterminated host class catalog symbol reference in '" + raw + "' of " + source);
            }
            final String symbolId = raw.substring(start + EMBEDDED_SYMBOL_REF_START.length(), end);
            final String token = raw.substring(start, end + 1);
            final String resolvedClass = lookupCatalogSymbol(symbolId, token, version, catalog, source);
            if (resolvedClass == null) {
                return null;
            }
            sb.append(resolvedClass);
            cursor = end + 1;
        }
        return sb.toString();
    }

    static String lookupCatalogSymbol(
            final String symbolId,
            final String rawToken,
            final String version,
            final Map<String, Map<String, String>> catalog,
            final String source) {
        if (symbolId.isBlank()) {
            throw new IllegalStateException("blank host class catalog symbol reference in " + source);
        }
        final Map<String, String> byVersion = catalog.get(symbolId);
        if (byVersion == null) {
            throw new IllegalStateException("unknown host class catalog symbol '" + rawToken + "' in " + source);
        }
        return byVersion.get(version);
    }
}
