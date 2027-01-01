package dev.turboism.mapping.verification.contract;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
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
 * whole-artifact identity in reviewed host release records plus the per-hook method-shape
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

    /** Text a named value uses for a true behavioural flag. */
    private static final String TRUE_FLAG = "true";

    /** Text a named value uses for a false behavioural flag. */
    private static final String FALSE_FLAG = "false";

    /** Resource base name of the dedicated host-symbol table. */
    private static final String HOST_SYMBOL_TABLE = "host-symbols";

    /** Classpath path of the dedicated host-symbol resource. */
    private static final String HOST_SYMBOL_RESOURCE = "dev/turboism/mapping/host-symbols.json";

    /** Parsed tables keyed by resource base name; values are deeply immutable. */
    private static final Map<String, ReviewedResourceDocumentParser.Table> CACHE = new ConcurrentHashMap<>();

    /** Cached version sets derived from {@code supportedSince} value keys. */
    private static final Map<String, Set<String>> SUPPORTED_SINCE_CACHE = new ConcurrentHashMap<>();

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
        final Set<String> resolved = ReviewedResourceDocumentParser.versionsSince(
                since, ReviewedResourceDocumentParser.reviewedVersionsInOrder(), name + ":" + sinceValueId);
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
        return ReviewedHostSymbolLookup.catalogClass(symbolId, version);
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
    public static Map<String, Map<String, String>> resolvedValues(final String name) {
        return table(name).values();
    }

    /**
     * Returns reviewed Cubism versions in canonical oldest-first order.
     *
     * @return immutable list of reviewed Cubism versions
     */
    public static List<String> reviewedVersions() {
        return List.copyOf(ReviewedResourceDocumentParser.reviewedVersionsInOrder());
    }

    private static ReviewedResourceDocumentParser.Table table(final String name) {
        Objects.requireNonNull(name, "name");
        final ReviewedResourceDocumentParser.Table cached = CACHE.get(name);
        if (cached != null) {
            return cached;
        }
        final ReviewedResourceDocumentParser.Table parsed = parse(name);
        final ReviewedResourceDocumentParser.Table previous = CACHE.putIfAbsent(name, parsed);
        return previous != null ? previous : parsed;
    }

    private static ReviewedResourceDocumentParser.Table parse(final String name) {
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
            final String json = ReviewedResourceDocumentParser.readFully(input);
            return ReviewedResourceDocumentParser.parseTable(json, path);
        } catch (IOException failure) {
            throw new IllegalStateException("target class table could not be loaded: " + path, failure);
        }
    }
}
