package dev.turboism.mapping.verification;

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

    /** Schema v2 header key naming the integer schema version. */
    private static final String SCHEMA_VERSION_KEY = "schemaVersion";

    /** Expected integer schema version for v2 tables. */
    private static final int EXPECTED_SCHEMA_VERSION = 2;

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
        final String path =
                HOST_SYMBOL_TABLE.equals(name) ? HOST_SYMBOL_RESOURCE : RESOURCE_PREFIX + name + RESOURCE_SUFFIX;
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
            return parseTable(json, path);
        } catch (IOException failure) {
            throw new IllegalStateException("target class table could not be loaded: " + path, failure);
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
     * <p>A document that names {@code format}, {@code schemaVersion}, {@code supportedSince},
     * {@code default}, or {@code overrides} is compact/v2; every other document is legacy flat
     * and its keys are version labels.</p>
     */
    private static Table parseTable(final String json, final String source) {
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
            if (containsSymbolRef(rawList)) {
                if (catalog == null) {
                    catalog = hostClassCatalog(reviewed);
                }
                resolved.put(version, resolveSymbolRefs(rawList, version, catalog, source));
            } else {
                resolved.put(version, rawList);
            }
        }
        return new Table(Collections.unmodifiableMap(resolved), resolveValues(document, reviewed, source), supported);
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
        final int[] pos = {0};
        skipWhitespace(json, pos);
        expect(json, pos, '{', source);
        String format = null;
        Integer schemaVersion = null;
        Map<String, Map<String, String>> symbols = null;
        boolean sawFormat = false;
        boolean sawSchemaVersion = false;
        boolean sawSymbols = false;
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            throw new IllegalStateException("empty host class catalog in " + source);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String key = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            if (FORMAT_KEY.equals(key)) {
                if (sawFormat) {
                    throw new IllegalStateException("duplicate key '" + FORMAT_KEY + "' in " + source);
                }
                sawFormat = true;
                format = parseString(json, pos, source);
            } else if (SCHEMA_VERSION_KEY.equals(key)) {
                if (sawSchemaVersion) {
                    throw new IllegalStateException("duplicate key '" + SCHEMA_VERSION_KEY + "' in " + source);
                }
                sawSchemaVersion = true;
                schemaVersion = parseInt(json, pos, source);
            } else if (SYMBOLS_KEY.equals(key)) {
                if (sawSymbols) {
                    throw new IllegalStateException("duplicate key '" + SYMBOLS_KEY + "' in " + source);
                }
                sawSymbols = true;
                symbols = parseCatalogSymbols(json, pos, source, reviewed);
            } else {
                throw new IllegalStateException("unknown key '" + key + "' in " + source);
            }
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                break;
            }
            expect(json, pos, ',', source);
        }
        skipWhitespace(json, pos);
        if (pos[0] != json.length()) {
            throw new IllegalStateException("unexpected trailing content at position " + pos[0] + " in " + source);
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
            final String json, final int[] pos, final String source, final List<String> reviewed) {
        expect(json, pos, '{', source);
        final Map<String, Map<String, String>> symbols = new LinkedHashMap<>();
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            return Map.of();
        }
        while (true) {
            skipWhitespace(json, pos);
            final String symbolId = parseString(json, pos, source);
            if (symbolId.isBlank()) {
                throw new IllegalStateException("blank symbol id in " + source);
            }
            if (symbols.containsKey(symbolId)) {
                throw new IllegalStateException("duplicate symbol id '" + symbolId + "' in " + source);
            }
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            symbols.put(symbolId, parseCatalogSymbolEntry(json, pos, source, symbolId, reviewed));
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                return symbols;
            }
            expect(json, pos, ',', source);
        }
    }

    private static Map<String, String> parseCatalogSymbolEntry(
            final String json,
            final int[] pos,
            final String source,
            final String symbolId,
            final List<String> reviewed) {
        expect(json, pos, '{', source);
        String defaultClass = null;
        Map<String, String> overrides = null;
        boolean sawDefault = false;
        boolean sawOverrides = false;
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            throw new IllegalStateException("empty symbol entry '" + symbolId + "' in " + source);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String key = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            if (DEFAULT_KEY.equals(key)) {
                if (sawDefault) {
                    throw new IllegalStateException(
                            "duplicate '" + DEFAULT_KEY + "' in symbol '" + symbolId + "' of " + source);
                }
                sawDefault = true;
                defaultClass = parseString(json, pos, source);
                if (defaultClass.isBlank()) {
                    throw new IllegalStateException(
                            "blank '" + DEFAULT_KEY + "' in symbol '" + symbolId + "' of " + source);
                }
            } else if (OVERRIDES_KEY.equals(key)) {
                if (sawOverrides) {
                    throw new IllegalStateException(
                            "duplicate '" + OVERRIDES_KEY + "' in symbol '" + symbolId + "' of " + source);
                }
                sawOverrides = true;
                overrides = parseValueMap(json, pos, source, true);
            } else {
                throw new IllegalStateException(
                        "unknown field '" + key + "' in symbol '" + symbolId + "' of " + source);
            }
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                break;
            }
            expect(json, pos, ',', source);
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
        for (final String version : reviewed) {
            final Map<String, String> values = expandedOverrides.get(version);
            resolved.put(version, values != null ? values : defaults);
        }
        return Collections.unmodifiableMap(resolved);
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
        final int[] pos = {0};
        skipWhitespace(json, pos);
        expect(json, pos, '{', source);
        final Map<String, List<String>> versions = new LinkedHashMap<>();
        final Map<String, List<String>> overrides = new LinkedHashMap<>();
        String format = null;
        Integer schemaVersion = null;
        String supportedSince = null;
        List<String> defaultClasses = null;
        Map<String, String> defaultValues = null;
        final Map<String, Map<String, String>> valueOverrides = new LinkedHashMap<>();
        boolean sawFormat = false;
        boolean sawSchemaVersion = false;
        boolean sawSupportedSince = false;
        boolean sawDefault = false;
        boolean sawOverrides = false;
        boolean sawValues = false;
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            return new Document(null, null, null, versions, null, null, null, null);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String key = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            if (FORMAT_KEY.equals(key)) {
                if (sawFormat) {
                    throw new IllegalStateException("duplicate key '" + FORMAT_KEY + "' in " + source);
                }
                sawFormat = true;
                format = parseString(json, pos, source);
            } else if (SCHEMA_VERSION_KEY.equals(key)) {
                if (sawSchemaVersion) {
                    throw new IllegalStateException("duplicate key '" + SCHEMA_VERSION_KEY + "' in " + source);
                }
                sawSchemaVersion = true;
                schemaVersion = parseInt(json, pos, source);
            } else if (SUPPORTED_SINCE_KEY.equals(key)) {
                if (sawSupportedSince) {
                    throw new IllegalStateException("duplicate key '" + SUPPORTED_SINCE_KEY + "' in " + source);
                }
                sawSupportedSince = true;
                supportedSince = parseString(json, pos, source);
            } else if (DEFAULT_KEY.equals(key)) {
                if (sawDefault) {
                    throw new IllegalStateException("duplicate key '" + DEFAULT_KEY + "' in " + source);
                }
                sawDefault = true;
                defaultClasses = parseClassArray(json, pos, source);
            } else if (OVERRIDES_KEY.equals(key)) {
                if (sawOverrides) {
                    throw new IllegalStateException("duplicate key '" + OVERRIDES_KEY + "' in " + source);
                }
                sawOverrides = true;
                parseOverrides(json, pos, source, overrides);
            } else if (VALUES_KEY.equals(key)) {
                if (sawValues) {
                    throw new IllegalStateException("duplicate key '" + VALUES_KEY + "' in " + source);
                }
                sawValues = true;
                final ValueBlock block = parseValueBlock(json, pos, source);
                defaultValues = block.defaults();
                valueOverrides.putAll(block.overrides());
            } else {
                if (versions.containsKey(key)) {
                    throw new IllegalStateException("duplicate version key '" + key + "' in " + source);
                }
                versions.put(key, parseClassArray(json, pos, source));
            }
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                break;
            }
            expect(json, pos, ',', source);
        }
        skipWhitespace(json, pos);
        if (pos[0] != json.length()) {
            throw new IllegalStateException("unexpected trailing content at position " + pos[0] + " in " + source);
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
    private static ValueBlock parseValueBlock(final String json, final int[] pos, final String source) {
        expect(json, pos, '{', source);
        Map<String, String> defaults = null;
        final Map<String, Map<String, String>> overrides = new LinkedHashMap<>();
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            throw new IllegalStateException("'" + VALUES_KEY + "' requires a '" + DEFAULT_KEY + "' block in " + source);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String key = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            if (DEFAULT_KEY.equals(key)) {
                if (defaults != null) {
                    throw new IllegalStateException("duplicate '" + VALUES_KEY + "." + DEFAULT_KEY + "' in " + source);
                }
                defaults = parseValueMap(json, pos, source, false);
            } else if (OVERRIDES_KEY.equals(key)) {
                parseValueOverrides(json, pos, source, overrides);
            } else {
                throw new IllegalStateException("unknown field '" + key + "' in '" + VALUES_KEY + "' of " + source);
            }
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                break;
            }
            expect(json, pos, ',', source);
        }
        if (defaults == null) {
            throw new IllegalStateException("'" + VALUES_KEY + "' requires a '" + DEFAULT_KEY + "' block in " + source);
        }
        return new ValueBlock(defaults, overrides);
    }

    private static void parseValueOverrides(
            final String json, final int[] pos, final String source, final Map<String, Map<String, String>> overrides) {
        expect(json, pos, '{', source);
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            return;
        }
        while (true) {
            skipWhitespace(json, pos);
            final String version = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            if (overrides.containsKey(version)) {
                throw new IllegalStateException(
                        "duplicate '" + VALUES_KEY + "' override key '" + version + "' in " + source);
            }
            overrides.put(version, parseValueMap(json, pos, source, true));
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                return;
            }
            expect(json, pos, ',', source);
        }
    }

    private static Map<String, String> parseValueMap(
            final String json, final int[] pos, final String source, final boolean allowNull) {
        expect(json, pos, '{', source);
        final Map<String, String> values = new LinkedHashMap<>();
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            throw new IllegalStateException("a named-value block must not be empty in " + source);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String id = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            final String value;
            if (allowNull && pos[0] < json.length() && json.charAt(pos[0]) == 'n') {
                parseNull(json, pos, source);
                value = null;
            } else {
                value = parseString(json, pos, source);
                if (value.isBlank()) {
                    throw new IllegalStateException("blank named value in " + source);
                }
            }
            if (id.isBlank()) {
                throw new IllegalStateException("blank named value in " + source);
            }
            if (values.containsKey(id)) {
                throw new IllegalStateException("duplicate named value '" + id + "' in " + source);
            }
            values.put(id, value);
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                return Collections.unmodifiableMap(values);
            }
            expect(json, pos, ',', source);
        }
    }

    private static int parseInt(final String json, final int[] pos, final String source) {
        final int start = pos[0];
        if (pos[0] < json.length() && json.charAt(pos[0]) == '-') {
            pos[0]++;
        }
        final int digitsStart = pos[0];
        while (pos[0] < json.length() && Character.isDigit(json.charAt(pos[0]))) {
            pos[0]++;
        }
        if (pos[0] == digitsStart) {
            throw new IllegalStateException("expected integer at position " + start + " in " + source);
        }
        try {
            return Integer.parseInt(json.substring(start, pos[0]));
        } catch (NumberFormatException failure) {
            throw new IllegalStateException("invalid integer at position " + start + " in " + source, failure);
        }
    }

    private static void parseNull(final String json, final int[] pos, final String source) {
        if (!json.startsWith("null", pos[0])) {
            throw new IllegalStateException("expected 'null' at position " + pos[0] + " in " + source);
        }
        pos[0] += 4;
    }

    private static void parseOverrides(
            final String json, final int[] pos, final String source, final Map<String, List<String>> overrides) {
        expect(json, pos, '{', source);
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            return;
        }
        while (true) {
            skipWhitespace(json, pos);
            final String version = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            final List<String> classes = parseClassArray(json, pos, source);
            if (overrides.containsKey(version)) {
                throw new IllegalStateException("duplicate override key '" + version + "' in " + source);
            }
            overrides.put(version, classes);
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == '}') {
                pos[0]++;
                return;
            }
            expect(json, pos, ',', source);
        }
    }

    private static List<String> parseClassArray(final String json, final int[] pos, final String source) {
        expect(json, pos, '[', source);
        final List<String> classes = new ArrayList<>();
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == ']') {
            pos[0]++;
            return List.copyOf(classes);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String className = parseString(json, pos, source);
            if (className.isBlank()) {
                throw new IllegalStateException("blank class name in " + source);
            }
            if (classes.contains(className)) {
                throw new IllegalStateException("duplicate class key '" + className + "' in " + source);
            }
            classes.add(className);
            skipWhitespace(json, pos);
            if (pos[0] >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            if (json.charAt(pos[0]) == ']') {
                pos[0]++;
                break;
            }
            expect(json, pos, ',', source);
        }
        return List.copyOf(classes);
    }

    private static String parseString(final String json, final int[] pos, final String source) {
        expect(json, pos, '"', source);
        final StringBuilder value = new StringBuilder();
        while (pos[0] < json.length()) {
            final char ch = json.charAt(pos[0]++);
            if (ch == '"') {
                return value.toString();
            }
            if (ch == '\\') {
                if (pos[0] >= json.length()) {
                    throw new IllegalStateException("unterminated escape in " + source);
                }
                final char escaped = json.charAt(pos[0]++);
                switch (escaped) {
                    case '"':
                    case '\\':
                    case '/':
                        value.append(escaped);
                        break;
                    case 'n':
                        value.append('\n');
                        break;
                    case 't':
                        value.append('\t');
                        break;
                    case 'r':
                        value.append('\r');
                        break;
                    default:
                        value.append('\\');
                        value.append(escaped);
                }
            } else {
                value.append(ch);
            }
        }
        throw new IllegalStateException("unterminated string in " + source);
    }

    private static void expect(final String json, final int[] pos, final char expected, final String source) {
        if (pos[0] >= json.length() || json.charAt(pos[0]) != expected) {
            final String actual = pos[0] < json.length() ? "'" + json.charAt(pos[0]) + "'" : "end of input";
            throw new IllegalStateException(
                    "expected '" + expected + "' but found " + actual + " at position " + pos[0] + " in " + source);
        }
        pos[0]++;
    }

    private static void skipWhitespace(final String json, final int[] pos) {
        while (pos[0] < json.length()) {
            final char ch = json.charAt(pos[0]);
            if (ch != ' ' && ch != '\t' && ch != '\n' && ch != '\r') break;
            pos[0]++;
        }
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
            String supportedSince,
            Map<String, List<String>> versions,
            List<String> defaultClasses,
            Map<String, List<String>> overrides,
            Map<String, String> values,
            Map<String, Map<String, String>> valueOverrides) {}

    /** One {@code values} block before it is expanded across the reviewed versions. */
    private record ValueBlock(Map<String, String> defaults, Map<String, Map<String, String>> overrides) {}

    /**
     * One resolved table: the per-version class scope, per-version named values, and supported
     * version set.
     *
     * @param classes version to target classes, in reviewed order
     * @param values version to named values, in reviewed order; empty when the table
     *     declares no {@code values} block
     * @param supportedVersions reviewed versions supported by this table, in reviewed order
     */
    private record Table(
            Map<String, List<String>> classes,
            Map<String, Map<String, String>> values,
            Set<String> supportedVersions) {}
}
