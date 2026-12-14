package dev.turboism.mapping.verification;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    /** Text a named value uses for a true behavioural flag. */
    private static final String TRUE_FLAG = "true";

    /** Text a named value uses for a false behavioural flag. */
    private static final String FALSE_FLAG = "false";

    /** Classpath path of the dedicated host-symbol resource. */
    private static final String HOST_SYMBOL_RESOURCE = "dev/turboism/mapping/host-symbols.json";

    /** Parsed tables keyed by resource base name; values are deeply immutable. */
    private static final Map<String, Table> CACHE = new ConcurrentHashMap<>();

    /** Shared host symbols loaded once from the dedicated resource. */
    private static final Map<String, String> HOST_SYMBOLS = loadHostSymbols();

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
        Objects.requireNonNull(id, "id");
        final String value = HOST_SYMBOLS.get(id);
        if (value == null) {
            throw new IllegalStateException("host-symbol resource declares no '" + id + "'");
        }
        return value;
    }

    private static Map<String, String> loadHostSymbols() {
        final Table table = parseResource(HOST_SYMBOL_RESOURCE);
        final Map<String, Map<String, String>> values = table.values();
        if (values.isEmpty()) {
            throw new IllegalStateException("host-symbol resource declares no values: " + HOST_SYMBOL_RESOURCE);
        }
        // Use the baseline reviewed row, matching baselineValue semantics for the shared symbols.
        return values.values().iterator().next();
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
        return parseResource(RESOURCE_PREFIX + name + RESOURCE_SUFFIX);
    }

    private static Table parseResource(final String path) {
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
     * <p>A document that names {@code default} or {@code overrides} is compact; every other
     * document is legacy flat and its keys are version labels.</p>
     */
    private static Table parseTable(final String json, final String source) {
        final Document document = parseDocument(json, source);
        if (document.defaultClasses() == null && document.overrides() == null) {
            if (document.values() != null) {
                throw new IllegalStateException("legacy target class table declares '" + VALUES_KEY + "' in " + source);
            }
            return new Table(Collections.unmodifiableMap(new LinkedHashMap<>(document.versions())), Map.of());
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
        for (final String version : overrides.keySet()) {
            if (!reviewed.contains(version)) {
                throw new IllegalStateException(
                        "target class table override names unreviewed version '" + version + "' in " + source);
            }
            if (overrides.get(version).equals(defaults)) {
                throw new IllegalStateException(
                        "target class table override '" + version + "' repeats '" + DEFAULT_KEY + "' in " + source);
            }
        }
        final Map<String, List<String>> resolved = new LinkedHashMap<>();
        for (final String version : reviewed) {
            final List<String> classes = overrides.get(version);
            resolved.put(version, classes != null ? classes : defaults);
        }
        return new Table(Collections.unmodifiableMap(resolved), resolveValues(document, reviewed, source));
    }

    /** Expands the {@code values} block across every reviewed version. */
    private static Map<String, Map<String, String>> resolveValues(
            final Document document, final List<String> reviewed, final String source) {
        if (document.values() == null) {
            return Map.of();
        }
        final Map<String, String> defaults = document.values();
        final Map<String, Map<String, String>> overrides =
                document.valueOverrides() == null ? Map.of() : document.valueOverrides();
        for (final Map.Entry<String, Map<String, String>> entry : overrides.entrySet()) {
            if (!reviewed.contains(entry.getKey())) {
                throw new IllegalStateException("target class table '" + VALUES_KEY + "' override names unreviewed "
                        + "version '" + entry.getKey() + "' in " + source);
            }
            if (entry.getValue().equals(defaults)) {
                throw new IllegalStateException("target class table '" + VALUES_KEY + "' override '" + entry.getKey()
                        + "' repeats '" + DEFAULT_KEY + "' in " + source);
            }
        }
        final Map<String, Map<String, String>> resolved = new LinkedHashMap<>();
        for (final String version : reviewed) {
            final Map<String, String> values = overrides.get(version);
            resolved.put(version, values != null ? values : defaults);
        }
        return Collections.unmodifiableMap(resolved);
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
        List<String> defaultClasses = null;
        Map<String, String> defaultValues = null;
        final Map<String, Map<String, String>> valueOverrides = new LinkedHashMap<>();
        boolean sawDefault = false;
        boolean sawOverrides = false;
        boolean sawValues = false;
        skipWhitespace(json, pos);
        if (pos[0] < json.length() && json.charAt(pos[0]) == '}') {
            pos[0]++;
            return new Document(versions, null, null, null, null);
        }
        while (true) {
            skipWhitespace(json, pos);
            final String key = parseString(json, pos, source);
            skipWhitespace(json, pos);
            expect(json, pos, ':', source);
            skipWhitespace(json, pos);
            if (DEFAULT_KEY.equals(key)) {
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
        return new Document(
                versions,
                defaultClasses,
                sawOverrides ? overrides : null,
                sawValues ? defaultValues : null,
                sawValues ? valueOverrides : null);
    }

    /**
     * Parses one {@code values} block: a {@code default} map of named strings plus
     * per-version override maps that restate the complete set.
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
                defaults = parseValueMap(json, pos, source);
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
            overrides.put(version, parseValueMap(json, pos, source));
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

    private static Map<String, String> parseValueMap(final String json, final int[] pos, final String source) {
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
            final String value = parseString(json, pos, source);
            if (id.isBlank() || value.isBlank()) {
                throw new IllegalStateException("blank named value in " + source);
            }
            if (values.put(id, value) != null) {
                throw new IllegalStateException("duplicate named value '" + id + "' in " + source);
            }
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
            Map<String, List<String>> versions,
            List<String> defaultClasses,
            Map<String, List<String>> overrides,
            Map<String, String> values,
            Map<String, Map<String, String>> valueOverrides) {}

    /** One {@code values} block before it is expanded across the reviewed versions. */
    private record ValueBlock(Map<String, String> defaults, Map<String, Map<String, String>> overrides) {}

    /**
     * One resolved table: the per-version class scope plus the per-version named values.
     *
     * @param classes version to target classes, in reviewed order
     * @param values version to named values, in reviewed order; empty when the table
     *     declares no {@code values} block
     */
    private record Table(Map<String, List<String>> classes, Map<String, Map<String, String>> values) {}
}
