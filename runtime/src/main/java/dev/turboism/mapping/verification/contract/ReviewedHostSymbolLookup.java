package dev.turboism.mapping.verification.contract;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Loads and caches the canonical versioned host-class catalog and expands symbolic
 * {@code @symbol} / {@code @binary:symbol} / {@code @{symbol}} references in reviewed tables.
 */
final class ReviewedHostSymbolLookup {

    private static final String HOST_CLASS_CATALOG_RESOURCE = "dev/turboism/mapping/host-class-catalog.json";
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
                hostClassCatalog(ReviewedResourceTable.reviewedVersionsInOrder());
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
            final String json = ReviewedResourceTable.readFully(input);
            final Map<String, Map<String, String>> parsed =
                    HostTableDocumentParser.parseHostClassCatalog(json, HOST_CLASS_CATALOG_RESOURCE, reviewed);
            hostClassCatalog = parsed;
            return parsed;
        } catch (IOException failure) {
            throw new IllegalStateException(
                    "host class catalog could not be loaded: " + HOST_CLASS_CATALOG_RESOURCE, failure);
        }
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
