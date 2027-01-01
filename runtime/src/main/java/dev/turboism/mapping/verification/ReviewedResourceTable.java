package dev.turboism.mapping.verification;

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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads reviewed host-fact tables from JSON classpath resources.
 *
 * <p>Each table names, per reviewed Cubism Editor version, the host classes a hook
 * rewrites or reads, plus the named string facts that differ between builds. The
 * whole-artifact identity in {@link ReviewedHostArtifacts} plus the per-hook method-shape
 * gates admit the bytes; this table only scopes which host facts a consumer may use, so a
 * consumer never reads a fact outside its reviewed contract.</p>
 *
 * <p>The loader lives in {@code mapping.verification} because that package sits below the
 * adapter, automesh, mapping-profile, export-settings and bootstrap layers. A consumer in
 * any of those layers reads the same table without importing an adapter class.</p>
 *
 * <p>Two on-disk shapes carry the same facts. The compact shape states one shared class
 * list plus per-version deviations, so a newly reviewed version inherits {@code default}
 * with no edit:</p>
 *
 * <pre>{@code
 * { "default": ["com/live2d/..."], "overrides": { "5.3.04": ["com/live2d/..."] } }
 * }</pre>
 *
 * <p>The legacy flat shape ({@code { "5.0.00": [ ... ] }}) stays readable because
 * synthetic fixtures and older branches still use it. Both shapes resolve to the same
 * immutable {@code Map<version, List<className>>}.</p>
 *
 * <p>A compact table may also carry a {@code values} block: named per-version strings such
 * as an obfuscated owner or a rewritten member name, using the same
 * {@code default}/{@code overrides} compaction. A hook family therefore reads its
 * per-version obfuscation from the table instead of restating version ranges in Java.</p>
 *
 * <pre>{@code
 * { "default": [...], "values": { "default": { "id": "value" },
 *   "overrides": { "5.0.00": { "id": "value" } } } }
 * }</pre>
 *
 * <p>The JSON is parsed with a minimal hand-written reader — no external JSON library is
 * required — that accepts exactly the subset this format uses: a two-level nested object
 * whose leaves are JSON arrays of strings or JSON string maps, plus the compact
 * {@code default} blocks. Malformed input fails closed with an
 * {@link IllegalStateException}.</p>
 *
 * <p>Every consumer loads its table during static initialization, so the parsed result is
 * cached per table name: one resource read and one parse per table for the whole JVM
 * lifetime. The cache holds only immutable maps, so a shared entry cannot be mutated.</p>
 */
public final class ReviewedResourceTable {

    /** Classpath directory holding every reviewed table resource. */
    private static final String RESOURCE_PREFIX = "dev/turboism/adapter/cubism/target-classes/";

    /** File extension of a reviewed table resource. */
    private static final String RESOURCE_SUFFIX = ".json";

    /** Compact-shape key naming the class list every version inherits. */
    private static final String DEFAULT_KEY = "default";

    /** Compact-shape key naming the versions that deviate from {@link #DEFAULT_KEY}. */
    private static final String OVERRIDES_KEY = "overrides";

    /** Compact-shape key naming the per-version named-value block. */
    private static final String VALUES_KEY = "values";

    /** Schema v2 header key naming the table format identifier. */
    private static final String FORMAT_KEY = "format";

    /** Expected format identifier for schema v2 tables. */
    private static final String EXPECTED_FORMAT = "turboism.host-table/v2";

    /** Expected format identifier for schema v3 tables supporting {@code includes}. */
    private static final String EXPECTED_V3_FORMAT = "turboism.host-table/v3";

    /** Schema v2 header key naming the integer schema version. */
    private static final String SCHEMA_VERSION_KEY = "schemaVersion";

    /** Expected integer schema version for v2 tables. */
    private static final int EXPECTED_SCHEMA_VERSION = 2;

    /** Expected integer schema version for v3 tables. */
    private static final int EXPECTED_V3_SCHEMA_VERSION = 3;

    /** Schema v3 key naming included base or domain-shard host tables. */
    private static final String INCLUDES_KEY = "includes";

    /** Classpath directory root for {@code includes} references. */
    private static final String MAPPING_RESOURCE_PREFIX = "dev/turboism/mapping/";

    /** Classpath directory holding domain-split host-symbol shards. */
    private static final String HOST_SYMBOL_DOMAIN_PREFIX = "dev/turboism/mapping/host-symbols/";

    /** Cache key prefix for domain-split host-symbol shards. */
    private static final String HOST_SYMBOL_DOMAIN_CACHE_PREFIX = "host-symbols/";

    /** Cache key prefix for included mapping resources. */
    private static final String INCLUDE_CACHE_PREFIX = "mapping:";

    /** Schema v2 key naming the first reviewed Cubism version supported by the table. */
    private static final String SUPPORTED_SINCE_KEY = "supportedSince";

    /** Inclusive version-range separator for override selectors. */
    private static final String RANGE_SEPARATOR = "..";

    /** Text a named value uses for a true behavioural flag. */
    private static final String TRUE_FLAG = "true";

    /** Text a named value uses for a false behavioural flag. */
    private static final String FALSE_FLAG = "false";

    /** Resource base name of the dedicated host-symbol table. */
    private static final String HOST_SYMBOL_TABLE = "host-symbols";

    /** Classpath path of the dedicated host-symbol resource. */
    private static final String HOST_SYMBOL_RESOURCE = "dev/turboism/mapping/host-symbols.json";

    /** Classpath path of the canonical versioned host-class catalog resource. */
    private static final String HOST_CLASS_CATALOG_RESOURCE = "dev/turboism/mapping/host-class-catalog.json";

    /** Expected format identifier for the canonical host-class catalog. */
    private static final String EXPECTED_CATALOG_FORMAT = "turboism.host-class-catalog/v1";

    /** Expected integer schema version for the canonical host-class catalog. */
    private static final int EXPECTED_CATALOG_SCHEMA_VERSION = 1;

    /** Top-level key naming the symbol definitions map in the host-class catalog. */
    private static final String SYMBOLS_KEY = "symbols";

    /** Prefix marking a symbolic reference into the canonical host-class catalog. */
    private static final char SYMBOL_REF_PREFIX = '@';

    /** Prefix marking a binary (dot-separated) symbolic reference into the canonical host-class catalog. */
    private static final String BINARY_SYMBOL_REF_PREFIX = "@binary:";

    /** Delimiter starting an embedded internal-name catalog reference inside a value string. */
    private static final String EMBEDDED_SYMBOL_REF_START = "@{";

    /** Parsed tables keyed by resource base name; values are deeply immutable. */
    private static final Map<String, Table> CACHE = new ConcurrentHashMap<>();

    /** Cached version sets derived from {@code supportedSince} value keys. */
    private static final Map<String, Set<String>> SUPPORTED_SINCE_CACHE = new ConcurrentHashMap<>();

    /** Lazily loaded canonical host-class catalog: symbolId -> (version -> internalClassName). */
    private static volatile Map<String, Map<String, String>> hostClassCatalog;

    private ReviewedResourceTable() {}

    /**
     * Loads a reviewed table from a classpath JSON resource.
     *
     * <p>The result is cached per table name, so repeated calls return the same immutable
     * map without reading the resource again.</p>
     *
     * @param name the resource base name without path prefix or extension, e.g. {@code "mesh-mirror"}
     * @return an immutable {@code Map<version, List<className>>} in reviewed-version order
     * @throws IllegalStateException if the resource is missing or malformed
     */
    public static Map<String, List<String>> load(final String name) {
        return table(name).classes();
    }

    /**
     * Loads a table and returns the named values one version declares.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @return the declared value ids in file order, empty when the table declares none
     * @throws IllegalStateException if the resource is missing, malformed, or lacks the version
     */
    public static Map<String, String> values(final String name, final String version) {
        Objects.requireNonNull(version, "version");
        final Map<String, String> values = table(name).values().get(version);
        if (values == null) {
            throw new IllegalStateException("target class table '" + name + "' has no block for version " + version);
        }
        return values;
    }

    /**
     * Loads a table and returns one named value for one version.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @param id the value id the table declares
     * @return the declared value
     * @throws IllegalStateException if the table or the version does not declare {@code id}
     */
    public static String value(final String name, final String version, final String id) {
        Objects.requireNonNull(id, "id");
        final String value = values(name, version).get(id);
        if (value == null) {
            throw new IllegalStateException(
                    "target class table '" + name + "' has no value '" + id + "' for version " + version);
        }
        return value;
    }

    /**
     * Loads a shared host symbol for code that runs against a reviewed Cubism generation.
     *
     * <p>The value comes from the reviewed {@code host-symbols} table. Callers cache the
     * returned string in a static final constant so hot paths never query the table again.</p>
     *
     * @param id the value id the table declares
     * @return the declared host class, member name, or descriptor fragment
     * @throws IllegalStateException if the table or its baseline row does not declare {@code id}
     */
    public static String hostSymbol(final String id) {
        return baselineValue(HOST_SYMBOL_TABLE, id);
    }

    /**
     * Loads a shared host symbol for one reviewed Cubism Editor version.
     *
     * <p>Resolves sparse version overrides in the reviewed {@code host-symbols} table onto its
     * {@code values.default} block.</p>
     *
     * @param version the Cubism Editor version key
     * @param id the value id the table declares
     * @return the declared host class, member name, or descriptor fragment for {@code version}
     * @throws IllegalStateException if the table, version, or {@code id} is not declared
     */
    public static String hostSymbol(final String version, final String id) {
        return value(HOST_SYMBOL_TABLE, version, id);
    }

    /**
     * Loads an optional shared host symbol for one reviewed Cubism Editor version.
     *
     * <p>Returns {@link Optional#empty()} when {@code version} is absent from the table or
     * {@code id} is overridden to {@code null} for that version.</p>
     *
     * @param version the Cubism Editor version key
     * @param id the value id the table declares
     * @return the declared host symbol for {@code version}, or empty when absent
     */
    public static Optional<String> optionalHostSymbol(final String version, final String id) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(id, "id");
        final Map<String, String> byId = table(HOST_SYMBOL_TABLE).values().get(version);
        if (byId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byId.get(id));
    }

    /**
     * Returns all distinct non-null values declared for a host symbol across all reviewed
     * Cubism Editor versions, in reviewed-version order.
     *
     * @param id the value id the table declares
     * @return immutable set of distinct non-null values declared for {@code id}
     */
    public static Set<String> hostSymbolValues(final String id) {
        Objects.requireNonNull(id, "id");
        final Set<String> distinct = new LinkedHashSet<>();
        for (final Map<String, String> byId : table(HOST_SYMBOL_TABLE).values().values()) {
            final String candidate = byId.get(id);
            if (candidate != null) {
                distinct.add(candidate);
            }
        }
        return Collections.unmodifiableSet(distinct);
    }

    /**
     * Loads a host symbol directly from a domain-scoped {@code host-symbols/<domain>.json} shard.
     *
     * @param domain domain shard base name (e.g. {@code "modeling-guide"})
     * @param id the value id the domain shard declares
     * @return the declared host class, member name, or descriptor fragment
     * @throws IllegalStateException if the domain shard or its baseline row does not declare {@code id}
     */
    public static String domainHostSymbol(final String domain, final String id) {
        return baselineValue(domainTableKey(domain), id);
    }

    /**
     * Loads a host symbol for one reviewed Cubism Editor version directly from a domain-scoped
     * {@code host-symbols/<domain>.json} shard.
     *
     * @param domain domain shard base name (e.g. {@code "modeling-guide"})
     * @param version the Cubism Editor version key
     * @param id the value id the domain shard declares
     * @return the declared host symbol for {@code version}
     * @throws IllegalStateException if the domain shard, version, or {@code id} is not declared
     */
    public static String domainHostSymbol(final String domain, final String version, final String id) {
        return value(domainTableKey(domain), version, id);
    }

    /**
     * Loads an optional host symbol for one reviewed Cubism Editor version directly from a
     * domain-scoped {@code host-symbols/<domain>.json} shard.
     *
     * @param domain domain shard base name (e.g. {@code "modeling-guide"})
     * @param version the Cubism Editor version key
     * @param id the value id the domain shard declares
     * @return the declared host symbol for {@code version}, or empty when absent
     */
    public static Optional<String> optionalDomainHostSymbol(
            final String domain, final String version, final String id) {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(id, "id");
        final Map<String, String> byId = table(domainTableKey(domain)).values().get(version);
        if (byId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byId.get(id));
    }

    /**
     * Returns all distinct non-null values declared for a host symbol in a domain-scoped
     * {@code host-symbols/<domain>.json} shard across all reviewed Cubism Editor versions.
     *
     * @param domain domain shard base name (e.g. {@code "modeling-guide"})
     * @param id the value id the domain shard declares
     * @return immutable set of distinct non-null values declared for {@code id}
     */
    public static Set<String> domainHostSymbolValues(final String domain, final String id) {
        Objects.requireNonNull(id, "id");
        final Set<String> distinct = new LinkedHashSet<>();
        for (final Map<String, String> byId :
                table(domainTableKey(domain)).values().values()) {
            final String candidate = byId.get(id);
            if (candidate != null) {
                distinct.add(candidate);
            }
        }
        return Collections.unmodifiableSet(distinct);
    }

    private static String domainTableKey(final String domain) {
        Objects.requireNonNull(domain, "domain");
        if (domain.isBlank() || domain.contains("/") || domain.contains("\\") || domain.contains("..")) {
            throw new IllegalStateException("invalid host-symbols domain name: '" + domain + "'");
        }
        return HOST_SYMBOL_DOMAIN_CACHE_PREFIX + domain;
    }

    /**
     * Returns the immutable set of reviewed Cubism versions supported by a table.
     *
     * <p>When a v2 table declares {@code supportedSince}, returns every reviewed version from
     * that release onward in canonical order. Otherwise returns every version present in the
     * resolved table.</p>
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @return an immutable set of supported Cubism version strings in reviewed order
     * @throws IllegalStateException if the resource is missing, malformed, or declares an
     *     unreviewed {@code supportedSince} version
     */
    public static Set<String> supportedVersions(final String name) {
        return table(name).supportedVersions();
    }

    /**
     * Returns the immutable set of reviewed Cubism versions from a table-declared
     * {@code supportedSince} value key onward.
     *
     * <p>Use this for feature-level version gates stored in a shared table such as
     * {@code host-symbols} or {@code optimization-*-host-names}.</p>
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param sinceValueId the value id whose baseline value names the first supported version
     * @return an immutable set of supported Cubism version strings in reviewed order
     * @throws IllegalStateException if the table, value id, or declared version is invalid
     */
    public static Set<String> supportedVersions(final String name, final String sinceValueId) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(sinceValueId, "sinceValueId");
        final String cacheKey = name + "\0" + sinceValueId;
        final Set<String> cached = SUPPORTED_SINCE_CACHE.get(cacheKey);
        if (cached != null) {
            return cached;
        }
        final String since = baselineValue(name, sinceValueId);
        final Set<String> resolved = versionsSince(since, reviewedVersionsInOrder(), name + ":" + sinceValueId);
        final Set<String> previous = SUPPORTED_SINCE_CACHE.putIfAbsent(cacheKey, resolved);
        return previous != null ? previous : resolved;
    }

    /**
     * Loads a table and returns one named boolean for one version.
     *
     * <p>A flag states exactly {@code "true"} or {@code "false"}, so a mistyped flag refuses the
     * hook that reads it instead of silently reading as false.</p>
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @param id the flag id the table declares
     * @return the declared flag
     * @throws IllegalStateException if the table, the version, or the flag value is not declared
     */
    public static boolean flag(final String name, final String version, final String id) {
        final String value = value(name, version, id);
        if (TRUE_FLAG.equals(value)) {
            return true;
        }
        if (FALSE_FLAG.equals(value)) {
            return false;
        }
        throw new IllegalStateException("target class table '" + name + "' declares flag '" + id + "' as '" + value
                + "' for version " + version);
    }

    /**
     * Loads a table and returns the target classes one version declares.
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param version the Cubism Editor version key
     * @return the declared internal names, in file order
     * @throws IllegalStateException if the resource is missing, malformed, or lacks the version
     */
    public static List<String> classes(final String name, final String version) {
        Objects.requireNonNull(version, "version");
        final List<String> classes = load(name).get(version);
        if (classes == null) {
            throw new IllegalStateException("target class table '" + name + "' has no block for version " + version);
        }
        return classes;
    }

    /**
     * Loads a table and returns one named value for the oldest reviewed version.
     *
     * <p>Use it for a fact the table declares without per-version overrides: the consumer needs
     * no version constant, and a newly reviewed release inherits the same fact.</p>
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param id the value id the table declares
     * @return the value the baseline row declares
     * @throws IllegalStateException if the table or the baseline row does not declare {@code id}
     */
    public static String baselineValue(final String name, final String id) {
        final Map<String, List<String>> classes = load(name);
        if (classes.isEmpty()) {
            throw new IllegalStateException("target class table '" + name + "' has no reviewed version block");
        }
        // Reviewed order, oldest first: the baseline row must not depend on a caller's guess.
        return value(name, classes.keySet().iterator().next(), id);
    }

    /**
     * Loads a table and returns the single distinct non-null value declared for {@code id} across
     * all reviewed versions.
     *
     * <p>Use this for version-gated keys whose override blocks only toggle presence ({@code null}
     * outside their applicable version range) while keeping one constant value wherever present.
     * Fails closed with an {@link IllegalStateException} if the key is absent in every version or
     * resolves to more than one distinct non-null value.</p>
     *
     * @param name the resource base name, as in {@link #load(String)}
     * @param id the value id the table declares
     * @return the unique non-null value declared across reviewed versions
     * @throws IllegalStateException if no reviewed version declares {@code id} or multiple distinct values exist
     */
    public static String uniqueValue(final String name, final String id) {
        Objects.requireNonNull(id, "id");
        final Map<String, Map<String, String>> byVersion = table(name).values();
        String unique = null;
        for (final Map<String, String> values : byVersion.values()) {
            final String candidate = values.get(id);
            if (candidate == null) {
                continue;
            }
            if (unique == null) {
                unique = candidate;
            } else if (!unique.equals(candidate)) {
                throw new IllegalStateException(
                        "target class table '" + name + "' declares multiple values for '" + id + "'");
            }
        }
        if (unique == null) {
            throw new IllegalStateException(
                    "target class table '" + name + "' declares no non-null value for '" + id + "'");
        }
        return unique;
    }

    /**
     * Resolves a canonical {@code host-class-catalog.json} symbol for one reviewed Cubism version.
     *
     * @param symbolId catalog symbol alias without leading {@code @}
     * @param version reviewed Cubism Editor version
     * @return resolved internal class name, or empty if the symbol is absent/{@code null} in {@code version}
     * @throws IllegalStateException if {@code symbolId} is unknown in the catalog
     */
    static Optional<String> catalogClass(final String symbolId, final String version) {
        Objects.requireNonNull(symbolId, "symbolId");
        Objects.requireNonNull(version, "version");
        if (symbolId.isBlank()) {
            throw new IllegalStateException("blank host class catalog symbol id");
        }
        final Map<String, Map<String, String>> catalog = hostClassCatalog(reviewedVersionsInOrder());
        final Map<String, String> byVersion = catalog.get(symbolId);
        if (byVersion == null) {
            throw new IllegalStateException("unknown host class catalog symbol '@" + symbolId + "'");
        }
        return Optional.ofNullable(byVersion.get(version));
    }

    /**
     * Resolves an optional named value from a {@code target-classes/*.json} table for one version.
     *
     * @param name target-class table base name (without path or {@code .json})
     * @param version reviewed Cubism Editor version
     * @param id value key inside the table's {@code values} block
     * @return resolved value, or empty if the version or key is absent/{@code null}
     * @throws IllegalStateException if the table resource is missing or malformed
     */
    static Optional<String> optionalValue(final String name, final String version, final String id) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(id, "id");
        final Map<String, String> byId = table(name).values().get(version);
        if (byId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(byId.get(id));
    }

    /**
     * Returns all resolved per-version named values for a target-class table in reviewed-version
     * order, or an empty map when the table declares no {@code values} block.
     *
     * @param name target-class table base name (without path or {@code .json})
     * @return immutable map of version to immutable named-value map
     * @throws IllegalStateException if the table resource is missing or malformed
     */
    static Map<String, Map<String, String>> resolvedValues(final String name) {
        return table(name).values();
    }

    /** Returns reviewed Cubism versions in canonical oldest-first order. */
    static List<String> reviewedVersions() {
        return List.copyOf(reviewedVersionsInOrder());
    }

    private static Table table(final String name) {
        Objects.requireNonNull(name, "name");
        final Table cached = CACHE.get(name);
        if (cached != null) {
            return cached;
        }
        final Table parsed = parse(name);
        final Table previous = CACHE.putIfAbsent(name, parsed);
        return previous != null ? previous : parsed;
    }

    private static Table parse(final String name) {
        final String path;
        if (HOST_SYMBOL_TABLE.equals(name)) {
            path = HOST_SYMBOL_RESOURCE;
        } else if (name.startsWith(HOST_SYMBOL_DOMAIN_CACHE_PREFIX)) {
            path = HOST_SYMBOL_DOMAIN_PREFIX
                    + name.substring(HOST_SYMBOL_DOMAIN_CACHE_PREFIX.length())
                    + RESOURCE_SUFFIX;
        } else {
            path = RESOURCE_PREFIX + name + RESOURCE_SUFFIX;
        }
        final Set<String> visiting = new LinkedHashSet<>();
        visiting.add(path);
        return loadResourceTable(path, visiting);
    }

    private static Table loadResourceTable(final String path, final Set<String> visiting) {
        // The distributed agent declares Boot-Class-Path, so its classes (including this
        // one) have no defining loader; the -javaagent jar is also on the system class
        // path, which carries the same target-class table resources.
        final ClassLoader loader = ReviewedResourceTable.class.getClassLoader();
        try (InputStream input =
                loader != null ? loader.getResourceAsStream(path) : ClassLoader.getSystemResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("target class table resource not found: " + path);
            }
            final String json = readFully(input);
            return parseTable(json, path, visiting);
        } catch (IOException failure) {
            throw new IllegalStateException("target class table could not be loaded: " + path, failure);
        }
    }

    private static Table loadIncludedTable(
            final String includePath, final String parentSource, final Set<String> visiting) {
        final String resourcePath = MAPPING_RESOURCE_PREFIX + includePath;
        if (!visiting.add(resourcePath)) {
            throw new IllegalStateException(
                    "circular host table include '" + includePath + "' referenced from " + parentSource);
        }
        try {
            final String cacheKey = INCLUDE_CACHE_PREFIX + includePath;
            final Table cached = CACHE.get(cacheKey);
            if (cached != null) {
                return cached;
            }
            final Table parsed = loadResourceTable(resourcePath, visiting);
            final Table previous = CACHE.putIfAbsent(cacheKey, parsed);
            return previous != null ? previous : parsed;
        } finally {
            visiting.remove(resourcePath);
        }
    }

    // ---- minimal JSON parser for the compact and legacy table shapes ----

    private static String readFully(final InputStream input) throws IOException {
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
     * <p>A document that names {@code format}, {@code schemaVersion}, {@code includes},
     * {@code supportedSince}, {@code default}, or {@code overrides} is compact/v2/v3; every other
     * document is legacy flat and its keys are version labels.</p>
     */
    private static Table parseTable(final String json, final String source, final Set<String> visiting) {
        final Document document = parseDocument(json, source);
        final boolean hasHeader = document.format() != null || document.schemaVersion() != null;
        final boolean isV3 = EXPECTED_V3_FORMAT.equals(document.format());
        if (hasHeader) {
            if (!EXPECTED_FORMAT.equals(document.format()) && !isV3) {
                throw new IllegalStateException(
                        "unsupported or missing '" + FORMAT_KEY + "' '" + document.format() + "' in " + source);
            }
            final int expectedVersion = isV3 ? EXPECTED_V3_SCHEMA_VERSION : EXPECTED_SCHEMA_VERSION;
            if (document.schemaVersion() == null || document.schemaVersion() != expectedVersion) {
                throw new IllegalStateException("missing or unsupported '" + SCHEMA_VERSION_KEY + "' '"
                        + document.schemaVersion() + "' in " + source);
            }
            if (!isV3 && document.includes() != null) {
                throw new IllegalStateException(
                        "'" + INCLUDES_KEY + "' requires format '" + EXPECTED_V3_FORMAT + "' in " + source);
            }
        } else if (document.includes() != null) {
            throw new IllegalStateException(
                    "'" + INCLUDES_KEY + "' requires format '" + EXPECTED_V3_FORMAT + "' in " + source);
        }
        if (!hasHeader
                && document.includes() == null
                && document.supportedSince() == null
                && document.defaultClasses() == null
                && document.overrides() == null) {
            if (document.values() != null) {
                throw new IllegalStateException("legacy target class table declares '" + VALUES_KEY + "' in " + source);
            }
            final Map<String, List<String>> legacy =
                    Collections.unmodifiableMap(new LinkedHashMap<>(document.versions()));
            return new Table(
                    legacy, Map.of(), Collections.unmodifiableSet(new LinkedHashSet<>(legacy.keySet())), Map.of());
        }
        final boolean hasIncludes =
                document.includes() != null && !document.includes().isEmpty();
        if (document.defaultClasses() == null && !hasIncludes) {
            throw new IllegalStateException("compact target class table lacks '" + DEFAULT_KEY + "' in " + source);
        }
        if (!document.versions().isEmpty()) {
            throw new IllegalStateException(
                    "compact target class table mixes '" + DEFAULT_KEY + "' with version keys in " + source);
        }
        return resolveCompact(document, source, visiting);
    }

    /** Expands {@code includes}, {@code default}, and {@code overrides} across every reviewed version. */
    private static Table resolveCompact(final Document document, final String source, final Set<String> visiting) {
        final List<String> reviewed = reviewedVersionsInOrder();
        final Set<String> supported = document.supportedSince() != null
                ? versionsSince(document.supportedSince(), reviewed, source)
                : Collections.unmodifiableSet(new LinkedHashSet<>(reviewed));

        final List<Table> includedTables = new ArrayList<>();
        final Map<String, String> valueOwners = new LinkedHashMap<>();
        if (document.includes() != null) {
            for (final String includePath : document.includes()) {
                final Table included = loadIncludedTable(includePath, source, visiting);
                includedTables.add(included);
                for (final Map.Entry<String, String> ownerEntry :
                        included.valueOwners().entrySet()) {
                    final String existingOwner = valueOwners.putIfAbsent(ownerEntry.getKey(), ownerEntry.getValue());
                    if (existingOwner != null && !existingOwner.equals(ownerEntry.getValue())) {
                        throw new IllegalStateException("conflicting values key '" + ownerEntry.getKey()
                                + "' declared by both '" + existingOwner + "' and '" + ownerEntry.getValue()
                                + "' in " + source);
                    }
                }
            }
        }

        final Map<String, List<String>> localClasses = resolveLocalClasses(document, reviewed, source);
        final Map<String, List<String>> resolvedClasses;
        if (includedTables.isEmpty()) {
            resolvedClasses = localClasses;
        } else {
            final Map<String, List<String>> mergedClasses = new LinkedHashMap<>();
            for (final String version : reviewed) {
                final Set<String> union = new LinkedHashSet<>();
                for (final Table included : includedTables) {
                    final List<String> incList = included.classes().get(version);
                    if (incList != null) {
                        union.addAll(incList);
                    }
                }
                final List<String> ownList = localClasses.get(version);
                if (ownList != null) {
                    union.addAll(ownList);
                }
                mergedClasses.put(version, List.copyOf(union));
            }
            resolvedClasses = Collections.unmodifiableMap(mergedClasses);
        }

        final Map<String, Map<String, String>> resolvedValues =
                resolveMergedValues(document, includedTables, reviewed, source, valueOwners);
        return new Table(resolvedClasses, resolvedValues, supported, Collections.unmodifiableMap(valueOwners));
    }

    private static Map<String, List<String>> resolveLocalClasses(
            final Document document, final List<String> reviewed, final String source) {
        final List<String> defaults = document.defaultClasses() == null ? List.of() : document.defaultClasses();
        final Map<String, List<String>> overrides = document.overrides() == null ? Map.of() : document.overrides();
        final Map<String, List<String>> expandedOverrides = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> entry : overrides.entrySet()) {
            final String selector = entry.getKey();
            final List<String> classes = entry.getValue();
            if (!defaults.isEmpty() && classes.equals(defaults)) {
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
            if (containsSymbolRef(rawList)) {
                if (catalog == null) {
                    catalog = hostClassCatalog(reviewed);
                }
                resolved.put(version, resolveSymbolRefs(rawList, version, catalog, source));
            } else {
                resolved.put(version, rawList);
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    private static boolean containsSymbolRef(final List<String> entries) {
        for (final String entry : entries) {
            if (!entry.isEmpty() && entry.charAt(0) == SYMBOL_REF_PREFIX) {
                return true;
            }
        }
        return false;
    }

    private static List<String> resolveSymbolRefs(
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

    private static Map<String, Map<String, String>> hostClassCatalog(final List<String> reviewed) {
        final Map<String, Map<String, String>> cached = hostClassCatalog;
        if (cached != null) {
            return cached;
        }
        final ClassLoader loader = ReviewedResourceTable.class.getClassLoader();
        try (InputStream input = loader != null
                ? loader.getResourceAsStream(HOST_CLASS_CATALOG_RESOURCE)
                : ClassLoader.getSystemResourceAsStream(HOST_CLASS_CATALOG_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException(
                        "host class catalog resource not found: " + HOST_CLASS_CATALOG_RESOURCE);
            }
            final String json = readFully(input);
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

    /** Expands and merges included and local {@code values} blocks across every reviewed version. */
    private static Map<String, Map<String, String>> resolveMergedValues(
            final Document document,
            final List<Table> includedTables,
            final List<String> reviewed,
            final String source,
            final Map<String, String> valueOwners) {
        if (document.values() != null) {
            for (final String key : document.values().keySet()) {
                valueOwners.put(key, source);
            }
            if (document.valueOverrides() != null) {
                for (final Map<String, String> patch : document.valueOverrides().values()) {
                    for (final String key : patch.keySet()) {
                        valueOwners.put(key, source);
                    }
                }
            }
        }
        boolean anyIncludedValues = false;
        for (final Table included : includedTables) {
            if (!included.values().isEmpty()) {
                anyIncludedValues = true;
                break;
            }
        }
        if (!anyIncludedValues) {
            return resolveValues(document, reviewed, source);
        }
        final Map<String, Map<String, String>> localResolved =
                document.values() != null ? resolveValues(document, reviewed, source) : Map.of();
        final Map<String, Set<String>> localRemovedByVersion = collectRemovedValueKeys(document, reviewed, source);
        final Map<String, Map<String, String>> mergedByVersion = new LinkedHashMap<>();
        for (final String version : reviewed) {
            final Map<String, String> merged = new LinkedHashMap<>();
            for (final Table included : includedTables) {
                final Map<String, String> incValues = included.values().get(version);
                if (incValues != null) {
                    merged.putAll(incValues);
                }
            }
            final Set<String> removed = localRemovedByVersion.get(version);
            if (removed != null) {
                for (final String key : removed) {
                    merged.remove(key);
                }
            }
            final Map<String, String> ownValues = localResolved.get(version);
            if (ownValues != null) {
                merged.putAll(ownValues);
            }
            mergedByVersion.put(version, Collections.unmodifiableMap(merged));
        }
        return Collections.unmodifiableMap(mergedByVersion);
    }

    private static Map<String, Set<String>> collectRemovedValueKeys(
            final Document document, final List<String> reviewed, final String source) {
        if (document.valueOverrides() == null || document.valueOverrides().isEmpty()) {
            return Map.of();
        }
        final Map<String, Set<String>> removedByVersion = new LinkedHashMap<>();
        for (final Map.Entry<String, Map<String, String>> entry :
                document.valueOverrides().entrySet()) {
            final Set<String> nulls = new LinkedHashSet<>();
            for (final Map.Entry<String, String> field : entry.getValue().entrySet()) {
                if (field.getValue() == null) {
                    nulls.add(field.getKey());
                }
            }
            if (!nulls.isEmpty()) {
                for (final String version :
                        expandSelector(entry.getKey(), reviewed, source, VALUES_KEY + " override")) {
                    removedByVersion.put(version, nulls);
                }
            }
        }
        return removedByVersion;
    }

    /** Expands the {@code values} block across every reviewed version with sparse override merging. */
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
            if (containsValueSymbolRef(rawMap)) {
                if (catalog == null) {
                    catalog = hostClassCatalog(reviewed);
                }
                resolved.put(version, resolveValueSymbolRefs(rawMap, version, catalog, source));
            } else {
                resolved.put(version, rawMap);
            }
        }
        return Collections.unmodifiableMap(resolved);
    }

    private static boolean containsValueSymbolRef(final Map<String, String> rawMap) {
        for (final String value : rawMap.values()) {
            if (value != null && value.indexOf(SYMBOL_REF_PREFIX) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, String> resolveValueSymbolRefs(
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

    private static String lookupCatalogSymbol(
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

    private static List<String> expandSelector(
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

    private static Set<String> versionsSince(final String since, final List<String> reviewed, final String source) {
        final int startIndex = reviewed.indexOf(since);
        if (startIndex < 0) {
            throw new IllegalStateException("target class table '" + SUPPORTED_SINCE_KEY
                    + "' names unreviewed version '" + since + "' in " + source);
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(reviewed.subList(startIndex, reviewed.size())));
    }

    private static List<String> reviewedVersionsInOrder() {
        final List<String> versions = new ArrayList<>();
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            ReviewedHostArtifacts.cubismVersionOf(artifact).ifPresent(versions::add);
        }
        return versions;
    }

    private static Document parseDocument(final String json, final String source) {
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
     * One parsed document before shape resolution.
     *
     * @param versions legacy flat version blocks, empty for a compact document
     * @param defaultClasses the compact {@code default} block, or {@code null} when absent
     * @param overrides the compact {@code overrides} blocks, or {@code null} when absent
     * @param values the compact {@code values.default} block, or {@code null} when absent
     * @param valueOverrides the compact {@code values.overrides} blocks, or {@code null} when absent
     */
    private record Document(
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

    /**
     * One resolved table: the per-version class scope, per-version named values, supported
     * version set, and transitive defining-source map for value keys.
     *
     * @param classes version to target classes, in reviewed order
     * @param values version to named values, in reviewed order; empty when the table
     *     declares no {@code values} block
     * @param supportedVersions reviewed versions supported by this table, in reviewed order
     * @param valueOwners value key to defining table source label for include conflict detection
     */
    private record Table(
            Map<String, List<String>> classes,
            Map<String, Map<String, String>> values,
            Set<String> supportedVersions,
            Map<String, String> valueOwners) {}
}
