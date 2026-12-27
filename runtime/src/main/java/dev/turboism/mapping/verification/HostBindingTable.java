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
 * Loads declarative JSON host-binding tables from {@code dev/turboism/mapping/host-bindings/*.json}.
 *
 * <p>Each table declares host class internal names, JVM descriptors, and exact-descriptor member
 * bindings ({@code virtual}, {@code staticCall}, {@code construct}, {@code getter}, {@code setter},
 * {@code field}) with optionality and per-version range overrides ({@code supportedSince},
 * {@code supportedUntil}, {@code overrides}). Every table is verified statically against all
 * reviewed Cubism Editor JARs by {@code HostTableReviewedArtifactsTest}.</p>
 *
 * <p>Like {@link ReviewedResourceTable}, parsing delegates to the zero-dependency
 * {@link Json#parseObject(String)} codec so tables load safely when the agent is attached on the
 * bootstrap classpath. Parsed tables are immutable and cached once per table name for the JVM
 * lifetime.</p>
 */
public final class HostBindingTable {

    private static final String RESOURCE_PREFIX = "dev/turboism/mapping/host-bindings/";
    private static final String RESOURCE_SUFFIX = ".json";
    private static final String EXPECTED_FORMAT = "turboism.host-bindings/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final String CLASS_REF_PREFIX = "@class:";
    private static final String RANGE_SEPARATOR = "..";

    private static final Map<String, Table> CACHE = new ConcurrentHashMap<>();

    private HostBindingTable() {}

    /** Supported host member binding kinds matching {@link dev.turboism.core.reflect.HostHandles}. */
    public enum MemberKind {
        /** Instance method invocation ({@code HostHandles.virtual}). */
        VIRTUAL("virtual"),
        /** Static method invocation ({@code HostHandles.staticCall}). */
        STATIC_CALL("staticCall"),
        /** Constructor invocation ({@code HostHandles.construct}). */
        CONSTRUCT("construct"),
        /** Field read accessor ({@code HostHandles.getter}). */
        GETTER("getter"),
        /** Field write accessor ({@code HostHandles.setter}). */
        SETTER("setter"),
        /** Reflective field wrapper ({@code HostHandles.field}). */
        FIELD("field");

        private final String jsonName;

        MemberKind(final String jsonName) {
            this.jsonName = jsonName;
        }

        /**
         * Returns the JSON wire name for this binding kind.
         *
         * @return JSON wire name (for example {@code "virtual"} or {@code "staticCall"})
         */
        public String jsonName() {
            return jsonName;
        }

        static MemberKind parse(final String raw, final String source, final String bindingId) {
            if (raw != null) {
                for (final MemberKind kind : values()) {
                    if (kind.jsonName.equals(raw)) {
                        return kind;
                    }
                }
            }
            throw new IllegalStateException(
                    "invalid member kind '" + raw + "' for binding '" + bindingId + "' in " + source);
        }
    }

    /**
     * Resolved class specification for one reviewed Cubism version.
     *
     * @param internalName internal JVM class name (slash-separated)
     * @param optional whether absence is permitted at runtime
     * @param external whether the class lives outside {@code Live2D_Cubism.jar} (e.g. JOGL or JDK)
     */
    public record ClassSpec(String internalName, boolean optional, boolean external) {
        /**
         * Validates that {@code internalName} is non-null.
         *
         * @param internalName internal JVM class name (slash-separated)
         * @param optional whether absence is permitted at runtime
         * @param external whether the class lives outside {@code Live2D_Cubism.jar}
         */
        public ClassSpec {
            Objects.requireNonNull(internalName, "internalName");
        }
    }

    /**
     * Resolved member binding specification for one reviewed Cubism version.
     *
     * @param owner internal JVM owner class name (slash-separated)
     * @param member exact member name ({@code "<init>"} for constructors)
     * @param descriptor exact JVM descriptor, or {@code null} for untyped {@link MemberKind#FIELD}
     * @param kind binding kind
     * @param optional whether absence is permitted at runtime
     * @param external whether the owner lives outside {@code Live2D_Cubism.jar}
     */
    public record BindingSpec(
            String owner, String member, String descriptor, MemberKind kind, boolean optional, boolean external) {
        /**
         * Validates that {@code owner}, {@code member}, and {@code kind} are non-null.
         *
         * @param owner internal JVM owner class name (slash-separated)
         * @param member exact member name ({@code "<init>"} for constructors)
         * @param descriptor exact JVM descriptor, or {@code null} for untyped {@link MemberKind#FIELD}
         * @param kind binding kind
         * @param optional whether absence is permitted at runtime
         * @param external whether the owner lives outside {@code Live2D_Cubism.jar}
         */
        public BindingSpec {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(member, "member");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /** Immutable parsed host-binding table resolved across all reviewed Cubism versions. */
    public static final class Table {
        private final String name;
        private final Set<String> supportedVersions;
        private final Map<String, Map<String, ClassSpec>> classesByVersion;
        private final Map<String, Map<String, String>> descriptorsByVersion;
        private final Map<String, Map<String, BindingSpec>> bindingsByVersion;
        private final Map<String, List<ClassSpec>> classCandidates;
        private final Map<String, List<BindingSpec>> bindingCandidates;
        private final Map<String, Boolean> classOptionalByAlias;
        private final Map<String, Boolean> bindingOptionalById;

        Table(
                final String name,
                final Set<String> supportedVersions,
                final Map<String, Map<String, ClassSpec>> classesByVersion,
                final Map<String, Map<String, String>> descriptorsByVersion,
                final Map<String, Map<String, BindingSpec>> bindingsByVersion,
                final Map<String, List<ClassSpec>> classCandidates,
                final Map<String, List<BindingSpec>> bindingCandidates,
                final Map<String, Boolean> classOptionalByAlias,
                final Map<String, Boolean> bindingOptionalById) {
            this.name = name;
            this.supportedVersions = supportedVersions;
            this.classesByVersion = classesByVersion;
            this.descriptorsByVersion = descriptorsByVersion;
            this.bindingsByVersion = bindingsByVersion;
            this.classCandidates = classCandidates;
            this.bindingCandidates = bindingCandidates;
            this.classOptionalByAlias = classOptionalByAlias;
            this.bindingOptionalById = bindingOptionalById;
        }

        /**
         * Returns the table resource base name.
         *
         * @return resource base name without {@code .json}
         */
        public String name() {
            return name;
        }

        /**
         * Returns all reviewed versions supported by this table in canonical order.
         *
         * @return unmodifiable set of supported Cubism Editor versions
         */
        public Set<String> supportedVersions() {
            return supportedVersions;
        }

        /**
         * Returns the resolved class specification for {@code version} and {@code alias}, if present.
         *
         * @param version reviewed Cubism Editor version
         * @param alias class alias declared in the table
         * @return optional resolved class specification
         */
        public Optional<ClassSpec> optionalClass(final String version, final String alias) {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(alias, "alias");
            final Map<String, ClassSpec> map = classesByVersion.get(version);
            return map == null ? Optional.empty() : Optional.ofNullable(map.get(alias));
        }

        /**
         * Returns the resolved class specification for {@code version} and {@code alias}.
         *
         * @param version reviewed Cubism Editor version
         * @param alias class alias declared in the table
         * @return resolved class specification
         * @throws IllegalStateException if no class is declared for {@code version} and {@code alias}
         */
        public ClassSpec requireClass(final String version, final String alias) {
            return optionalClass(version, alias)
                    .orElseThrow(() -> new IllegalStateException(
                            "host binding table '" + name + "' has no class '" + alias + "' for version " + version));
        }

        /**
         * Returns distinct class candidates across reviewed versions (latest-first) for loader-only binding.
         *
         * @param alias class alias declared in the table
         * @return unmodifiable list of distinct class specifications in latest-first order
         * @throws IllegalStateException if {@code alias} is not declared in this table
         */
        public List<ClassSpec> classCandidates(final String alias) {
            Objects.requireNonNull(alias, "alias");
            final List<ClassSpec> candidates = classCandidates.get(alias);
            if (candidates == null) {
                throw new IllegalStateException("host binding table '" + name + "' declares no class '" + alias + "'");
            }
            return candidates;
        }

        /**
         * Returns whether {@code alias} is declared optional or absent in at least one reviewed version.
         *
         * @param alias class alias declared in the table
         * @return {@code true} if the class may be absent on some versions
         */
        public boolean isClassOptional(final String alias) {
            return Boolean.TRUE.equals(classOptionalByAlias.get(alias));
        }

        /**
         * Returns the resolved descriptor for {@code version} and {@code id}, if present.
         *
         * @param version reviewed Cubism Editor version
         * @param id descriptor key declared in the table
         * @return optional resolved JVM descriptor
         */
        public Optional<String> optionalDescriptor(final String version, final String id) {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(id, "id");
            final Map<String, String> map = descriptorsByVersion.get(version);
            return map == null ? Optional.empty() : Optional.ofNullable(map.get(id));
        }

        /**
         * Returns the resolved descriptor for {@code version} and {@code id}.
         *
         * @param version reviewed Cubism Editor version
         * @param id descriptor key declared in the table
         * @return resolved JVM descriptor
         * @throws IllegalStateException if no descriptor is declared for {@code version} and {@code id}
         */
        public String descriptor(final String version, final String id) {
            return optionalDescriptor(version, id)
                    .orElseThrow(() -> new IllegalStateException(
                            "host binding table '" + name + "' has no descriptor '" + id + "' for version " + version));
        }

        /**
         * Returns the single distinct JVM descriptor declared for {@code id} across all reviewed
         * versions in this table.
         *
         * <p>Fails closed with an {@link IllegalStateException} if {@code id} is absent in every
         * version or resolves to more than one distinct descriptor across versions (callers must
         * use {@link #descriptor(String, String)} for version-varying descriptors).</p>
         *
         * @param id descriptor key declared in the table
         * @return the unique resolved JVM descriptor for {@code id}
         * @throws IllegalStateException if {@code id} is absent or multi-valued across versions
         */
        public String baselineDescriptor(final String id) {
            Objects.requireNonNull(id, "id");
            String unique = null;
            for (final Map<String, String> byId : descriptorsByVersion.values()) {
                final String value = byId.get(id);
                if (value == null) {
                    continue;
                }
                if (unique == null) {
                    unique = value;
                } else if (!unique.equals(value)) {
                    throw new IllegalStateException(
                            "host binding table '" + name + "' declares multiple descriptors for '" + id
                                    + "'; use versioned descriptor(version, id) lookup");
                }
            }
            if (unique != null) {
                return unique;
            }
            throw new IllegalStateException("host binding table '" + name + "' declares no descriptor '" + id + "'");
        }

        /**
         * Returns the resolved member binding for {@code version} and {@code id}, if present.
         *
         * @param version reviewed Cubism Editor version
         * @param id binding key declared in the table
         * @return optional resolved binding specification
         */
        public Optional<BindingSpec> optionalBinding(final String version, final String id) {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(id, "id");
            final Map<String, BindingSpec> map = bindingsByVersion.get(version);
            return map == null ? Optional.empty() : Optional.ofNullable(map.get(id));
        }

        /**
         * Returns the resolved member binding for {@code version} and {@code id}.
         *
         * @param version reviewed Cubism Editor version
         * @param id binding key declared in the table
         * @return resolved binding specification
         * @throws IllegalStateException if no binding is declared for {@code version} and {@code id}
         */
        public BindingSpec requireBinding(final String version, final String id) {
            return optionalBinding(version, id)
                    .orElseThrow(() -> new IllegalStateException(
                            "host binding table '" + name + "' has no binding '" + id + "' for version " + version));
        }

        /**
         * Returns distinct binding candidates across reviewed versions (latest-first) for loader-only binding.
         *
         * @param id binding key declared in the table
         * @return unmodifiable list of distinct binding specifications in latest-first order
         * @throws IllegalStateException if {@code id} is not declared in this table
         */
        public List<BindingSpec> bindingCandidates(final String id) {
            Objects.requireNonNull(id, "id");
            final List<BindingSpec> candidates = bindingCandidates.get(id);
            if (candidates == null) {
                throw new IllegalStateException("host binding table '" + name + "' declares no binding '" + id + "'");
            }
            return candidates;
        }

        /**
         * Returns whether {@code id} is declared optional or absent in at least one reviewed version.
         *
         * @param id binding key declared in the table
         * @return {@code true} if the binding may be absent on some versions
         */
        public boolean isBindingOptional(final String id) {
            return Boolean.TRUE.equals(bindingOptionalById.get(id));
        }

        /**
         * Returns the single distinct internal class name declared for {@code alias} across all
         * supported versions in this table.
         *
         * @param alias class alias declared in the table
         * @return the unique resolved internal class name
         * @throws IllegalStateException if {@code alias} is absent or multi-valued across versions
         */
        public String baselineClassName(final String alias) {
            Objects.requireNonNull(alias, "alias");
            final List<ClassSpec> candidates = classCandidates(alias);
            if (candidates.size() != 1) {
                throw new IllegalStateException("host binding table '" + name + "' declares " + candidates.size()
                        + " classes for '" + alias + "'; use versioned className(version, alias) lookup");
            }
            return candidates.get(0).internalName();
        }

        /**
         * Returns distinct internal class names declared for {@code alias} in latest-first order.
         *
         * @param alias class alias declared in the table
         * @return unmodifiable set of distinct internal class names
         */
        public Set<String> classNameValues(final String alias) {
            final List<ClassSpec> candidates = classCandidates(alias);
            final Set<String> values = new LinkedHashSet<>(candidates.size());
            for (final ClassSpec spec : candidates) {
                values.add(spec.internalName());
            }
            return Collections.unmodifiableSet(values);
        }

        /**
         * Returns distinct JVM descriptors declared for {@code id} in latest-first order.
         *
         * @param id descriptor key declared in the table
         * @return unmodifiable set of distinct JVM descriptors
         * @throws IllegalStateException if {@code id} is not declared in this table
         */
        public Set<String> descriptorValues(final String id) {
            Objects.requireNonNull(id, "id");
            final List<String> versions = new ArrayList<>(descriptorsByVersion.keySet());
            Collections.reverse(versions);
            final Set<String> values = new LinkedHashSet<>();
            for (final String version : versions) {
                final String value = descriptorsByVersion.get(version).get(id);
                if (value != null) {
                    values.add(value);
                }
            }
            if (values.isEmpty()) {
                throw new IllegalStateException(
                        "host binding table '" + name + "' declares no descriptor '" + id + "'");
            }
            return Collections.unmodifiableSet(values);
        }

        /**
         * Returns the single distinct member binding declared for {@code id} across all supported
         * versions in this table.
         *
         * @param id binding key declared in the table
         * @return the unique resolved member binding
         * @throws IllegalStateException if {@code id} is absent or multi-valued across versions
         */
        public BindingSpec baselineBinding(final String id) {
            Objects.requireNonNull(id, "id");
            final List<BindingSpec> candidates = bindingCandidates(id);
            if (candidates.size() != 1) {
                throw new IllegalStateException("host binding table '" + name + "' declares " + candidates.size()
                        + " bindings for '" + id + "'; use versioned binding(version, id) lookup");
            }
            return candidates.get(0);
        }

        Map<String, ClassSpec> classesForVersion(final String version) {
            return classesByVersion.getOrDefault(version, Map.of());
        }

        Map<String, String> descriptorsForVersion(final String version) {
            return descriptorsByVersion.getOrDefault(version, Map.of());
        }

        Map<String, BindingSpec> bindingsForVersion(final String version) {
            return bindingsByVersion.getOrDefault(version, Map.of());
        }
    }

    /**
     * Loads and caches a declarative host-binding table from classpath resources.
     *
     * @param name resource base name under {@code dev/turboism/mapping/host-bindings/} without {@code .json}
     * @return the cached immutable table
     * @throws IllegalStateException if the resource is missing or malformed
     */
    public static Table load(final String name) {
        Objects.requireNonNull(name, "name");
        final Table cached = CACHE.get(name);
        if (cached != null) {
            return cached;
        }
        final Table parsed = readResource(name);
        final Table previous = CACHE.putIfAbsent(name, parsed);
        return previous != null ? previous : parsed;
    }

    /**
     * Returns the immutable set of reviewed Cubism Editor versions supported by a host-binding
     * table.
     *
     * @param tableName resource base name under {@code dev/turboism/mapping/host-bindings/} without {@code .json}
     * @return unmodifiable set of supported Cubism version strings
     */
    public static Set<String> supportedVersions(final String tableName) {
        return load(tableName).supportedVersions();
    }

    /**
     * Loads a baseline JVM descriptor from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param id descriptor key declared in the table's {@code descriptors} block
     * @return the declared JVM descriptor string
     */
    public static String descriptor(final String tableName, final String id) {
        return load(tableName).baselineDescriptor(id);
    }

    /**
     * Loads a version-specific JVM descriptor from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param version reviewed Cubism Editor version
     * @param id descriptor key declared in the table's {@code descriptors} block
     * @return the declared JVM descriptor string for {@code version}
     */
    public static String descriptor(final String tableName, final String version, final String id) {
        return load(tableName).descriptor(version, id);
    }

    /**
     * Loads distinct JVM descriptors declared for {@code id} in latest-first order.
     *
     * @param tableName resource base name without {@code .json}
     * @param id descriptor key declared in the table's {@code descriptors} block
     * @return unmodifiable set of distinct JVM descriptors
     */
    public static Set<String> descriptorValues(final String tableName, final String id) {
        return load(tableName).descriptorValues(id);
    }

    /**
     * Loads a baseline internal class name from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param alias class alias declared in the table's {@code classes} block
     * @return the declared internal class name
     */
    public static String className(final String tableName, final String alias) {
        final List<ClassSpec> candidates = load(tableName).classCandidates(alias);
        if (candidates.isEmpty()) {
            throw new IllegalStateException(
                    "host binding table '" + tableName + "' has no resolved class for '" + alias + "'");
        }
        return candidates.get(0).internalName();
    }

    /**
     * Loads the unique invariant internal class name from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param alias class alias declared in the table's {@code classes} block
     * @return the unique declared internal class name across all supported versions
     */
    public static String baselineClassName(final String tableName, final String alias) {
        return load(tableName).baselineClassName(alias);
    }

    /**
     * Loads a version-specific internal class name from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param version reviewed Cubism Editor version
     * @param alias class alias declared in the table's {@code classes} block
     * @return the declared internal class name for {@code version}
     */
    public static String className(final String tableName, final String version, final String alias) {
        return load(tableName).requireClass(version, alias).internalName();
    }

    /**
     * Loads an optional version-specific internal class name from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param version reviewed Cubism Editor version
     * @param alias class alias declared in the table's {@code classes} block
     * @return optional internal class name for {@code version}
     */
    public static Optional<String> optionalClassName(final String tableName, final String version, final String alias) {
        return load(tableName).optionalClass(version, alias).map(ClassSpec::internalName);
    }

    /**
     * Loads distinct internal class names declared for {@code alias} in latest-first order.
     *
     * @param tableName resource base name without {@code .json}
     * @param alias class alias declared in the table's {@code classes} block
     * @return unmodifiable set of distinct internal class names
     */
    public static Set<String> classNameValues(final String tableName, final String alias) {
        return load(tableName).classNameValues(alias);
    }

    /**
     * Loads the unique invariant member binding from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param id binding key declared in the table's {@code bindings} block
     * @return the unique resolved member binding across all supported versions
     */
    public static BindingSpec baselineBinding(final String tableName, final String id) {
        return load(tableName).baselineBinding(id);
    }

    /**
     * Loads a version-specific member binding from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param version reviewed Cubism Editor version
     * @param id binding key declared in the table's {@code bindings} block
     * @return the resolved member binding for {@code version}
     */
    public static BindingSpec binding(final String tableName, final String version, final String id) {
        return load(tableName).requireBinding(version, id);
    }

    /**
     * Loads an optional version-specific member binding from a declarative host-binding table.
     *
     * @param tableName resource base name without {@code .json}
     * @param version reviewed Cubism Editor version
     * @param id binding key declared in the table's {@code bindings} block
     * @return optional resolved member binding for {@code version}
     */
    public static Optional<BindingSpec> optionalBinding(final String tableName, final String version, final String id) {
        return load(tableName).optionalBinding(version, id);
    }

    /**
     * Loads distinct member binding candidates for {@code id} in latest-first order.
     *
     * @param tableName resource base name without {@code .json}
     * @param id binding key declared in the table's {@code bindings} block
     * @return unmodifiable list of distinct member bindings in latest-first order
     */
    public static List<BindingSpec> bindingCandidates(final String tableName, final String id) {
        return load(tableName).bindingCandidates(id);
    }

    /** Parses an in-memory JSON document for unit tests without touching the global resource cache. */
    static Table parseForTest(final String name, final String json) {
        return parseTable(name, json, name);
    }

    private static Table readResource(final String name) {
        final String path = RESOURCE_PREFIX + name + RESOURCE_SUFFIX;
        final ClassLoader loader = HostBindingTable.class.getClassLoader();
        try (InputStream input =
                loader != null ? loader.getResourceAsStream(path) : ClassLoader.getSystemResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("host binding table resource not found: " + path);
            }
            return parseTable(name, readFully(input), path);
        } catch (final IOException failure) {
            throw new IllegalStateException("host binding table could not be loaded: " + path, failure);
        }
    }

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

    private static Table parseTable(final String name, final String json, final String source) {
        final Object parsed = parseJsonObject(json, source);
        final Map<String, Object> root = asObject(parsed, source, "root");
        final String format = requireString(root, "format", source);
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalStateException("unsupported format '" + format + "' in " + source);
        }
        final Integer schemaVersion = requireInt(root, "schemaVersion", source);
        if (schemaVersion != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalStateException("unsupported schemaVersion '" + schemaVersion + "' in " + source);
        }
        for (final String key : root.keySet()) {
            if (!"format".equals(key)
                    && !"schemaVersion".equals(key)
                    && !"supportedSince".equals(key)
                    && !"classes".equals(key)
                    && !"descriptors".equals(key)
                    && !"bindings".equals(key)) {
                throw new IllegalStateException("unknown top-level key '" + key + "' in " + source);
            }
        }

        final List<String> reviewed = ReviewedResourceTable.reviewedVersions();
        final String tableSince = optionalString(root, "supportedSince", source);
        final Set<String> supported = tableSince != null
                ? versionsBetween(tableSince, null, reviewed, source, "table")
                : Collections.unmodifiableSet(new LinkedHashSet<>(reviewed));

        final Map<String, Map<String, ClassSpec>> classesByVersion = new LinkedHashMap<>();
        final Map<String, Map<String, String>> descriptorsByVersion = new LinkedHashMap<>();
        final Map<String, Map<String, BindingSpec>> bindingsByVersion = new LinkedHashMap<>();
        for (final String version : supported) {
            classesByVersion.put(version, new LinkedHashMap<>());
            descriptorsByVersion.put(version, new LinkedHashMap<>());
            bindingsByVersion.put(version, new LinkedHashMap<>());
        }

        final Map<String, List<ClassSpec>> classCandidates = new LinkedHashMap<>();
        final Map<String, Boolean> classOptional = new LinkedHashMap<>();
        final Object rawClasses = root.get("classes");
        if (rawClasses != null) {
            final Map<String, Object> classesObj = asObject(rawClasses, source, "classes");
            for (final Map.Entry<String, Object> entry : classesObj.entrySet()) {
                resolveClassEntry(
                        entry.getKey(),
                        entry.getValue(),
                        reviewed,
                        supported,
                        classesByVersion,
                        classCandidates,
                        classOptional,
                        source);
            }
        }

        final Object rawDescriptors = root.get("descriptors");
        if (rawDescriptors != null) {
            final Map<String, Object> descObj = asObject(rawDescriptors, source, "descriptors");
            for (final Map.Entry<String, Object> entry : descObj.entrySet()) {
                resolveDescriptorEntry(
                        entry.getKey(), entry.getValue(), reviewed, supported, descriptorsByVersion, source);
            }
        }

        final Map<String, List<BindingSpec>> bindingCandidates = new LinkedHashMap<>();
        final Map<String, Boolean> bindingOptional = new LinkedHashMap<>();
        final Object rawBindings = root.get("bindings");
        if (rawBindings != null) {
            final Map<String, Object> bindingsObj = asObject(rawBindings, source, "bindings");
            for (final Map.Entry<String, Object> entry : bindingsObj.entrySet()) {
                resolveBindingEntry(
                        entry.getKey(),
                        entry.getValue(),
                        reviewed,
                        supported,
                        classesByVersion,
                        bindingsByVersion,
                        bindingCandidates,
                        bindingOptional,
                        source);
            }
        }

        return new Table(
                name,
                supported,
                freezeNested(classesByVersion),
                freezeNested(descriptorsByVersion),
                freezeNested(bindingsByVersion),
                Collections.unmodifiableMap(classCandidates),
                Collections.unmodifiableMap(bindingCandidates),
                Collections.unmodifiableMap(classOptional),
                Collections.unmodifiableMap(bindingOptional));
    }

    private static void resolveClassEntry(
            final String alias,
            final Object raw,
            final List<String> reviewed,
            final Set<String> supported,
            final Map<String, Map<String, ClassSpec>> classesByVersion,
            final Map<String, List<ClassSpec>> classCandidates,
            final Map<String, Boolean> classOptional,
            final String source) {
        final String defaultName;
        final boolean defaultOptional;
        final boolean defaultExternal;
        final Set<String> activeVersions;
        final Map<String, Object> overrides;

        if (raw instanceof String str) {
            defaultName = str;
            defaultOptional = false;
            defaultExternal = false;
            activeVersions = supported;
            overrides = Map.of();
        } else {
            final Map<String, Object> obj = asObject(raw, source, "classes." + alias);
            defaultName = optionalString(obj, "default", source);
            defaultOptional = optionalBoolean(obj, "optional", false, source);
            defaultExternal = optionalBoolean(obj, "external", false, source);
            final String since = optionalString(obj, "supportedSince", source);
            final String until = optionalString(obj, "supportedUntil", source);
            activeVersions = intersect(supported, versionsBetween(since, until, reviewed, source, "classes." + alias));
            final Object rawOv = obj.get("overrides");
            overrides = rawOv == null ? Map.of() : asObject(rawOv, source, "classes." + alias + ".overrides");
        }

        final Map<String, Object> expandedOverrides = expandOverrides(overrides, reviewed, source, "classes." + alias);
        final Set<ClassSpec> distinct = new LinkedHashSet<>();
        boolean anyOptionalOrAbsent = defaultOptional;

        // Iterate newest-first for candidates so default/latest shapes are tried first when loader-only.
        final List<String> supportedList = new ArrayList<>(supported);
        for (int i = supportedList.size() - 1; i >= 0; i--) {
            final String version = supportedList.get(i);
            if (!activeVersions.contains(version)) {
                anyOptionalOrAbsent = true;
                continue;
            }
            String nameExpr = defaultName;
            boolean opt = defaultOptional;
            boolean ext = defaultExternal;
            if (expandedOverrides.containsKey(version)) {
                final Object patch = expandedOverrides.get(version);
                if (patch == null) {
                    anyOptionalOrAbsent = true;
                    continue;
                }
                if (patch instanceof String s) {
                    nameExpr = s;
                } else {
                    final Map<String, Object> patchObj = asObject(patch, source, "classes." + alias + "@" + version);
                    if (patchObj.containsKey("name")) {
                        nameExpr = optionalString(patchObj, "name", source);
                    } else if (patchObj.containsKey("default")) {
                        nameExpr = optionalString(patchObj, "default", source);
                    }
                    if (patchObj.containsKey("optional")) {
                        opt = optionalBoolean(patchObj, "optional", opt, source);
                    }
                    if (patchObj.containsKey("external")) {
                        ext = optionalBoolean(patchObj, "external", ext, source);
                    }
                }
            }
            if (nameExpr == null || nameExpr.isBlank()) {
                anyOptionalOrAbsent = true;
                continue;
            }
            final String resolvedName = resolveClassExpr(nameExpr, version, null, source, "classes." + alias);
            if (resolvedName == null) {
                anyOptionalOrAbsent = true;
                continue;
            }
            final ClassSpec spec = new ClassSpec(resolvedName, opt, ext);
            classesByVersion.get(version).put(alias, spec);
            distinct.add(spec);
            if (opt) {
                anyOptionalOrAbsent = true;
            }
        }
        if (distinct.isEmpty() && !defaultOptional) {
            throw new IllegalStateException(
                    "non-optional class '" + alias + "' resolved to zero versions in " + source);
        }
        classCandidates.put(alias, List.copyOf(distinct));
        classOptional.put(alias, anyOptionalOrAbsent);
    }

    private static void resolveDescriptorEntry(
            final String id,
            final Object raw,
            final List<String> reviewed,
            final Set<String> supported,
            final Map<String, Map<String, String>> descriptorsByVersion,
            final String source) {
        final String defaultDesc;
        final Set<String> activeVersions;
        final Map<String, Object> overrides;

        if (raw instanceof String str) {
            defaultDesc = str;
            activeVersions = supported;
            overrides = Map.of();
        } else {
            final Map<String, Object> obj = asObject(raw, source, "descriptors." + id);
            defaultDesc = optionalString(obj, "default", source);
            final String since = optionalString(obj, "supportedSince", source);
            final String until = optionalString(obj, "supportedUntil", source);
            activeVersions = intersect(supported, versionsBetween(since, until, reviewed, source, "descriptors." + id));
            final Object rawOv = obj.get("overrides");
            overrides = rawOv == null ? Map.of() : asObject(rawOv, source, "descriptors." + id + ".overrides");
        }

        final Map<String, Object> expandedOverrides = expandOverrides(overrides, reviewed, source, "descriptors." + id);
        int resolvedCount = 0;
        for (final String version : supported) {
            if (!activeVersions.contains(version)) {
                continue;
            }
            String value = defaultDesc;
            if (expandedOverrides.containsKey(version)) {
                final Object patch = expandedOverrides.get(version);
                if (patch == null) {
                    continue;
                }
                if (patch instanceof String s) {
                    value = s;
                } else {
                    throw new IllegalStateException(
                            "descriptor override for '" + id + "' must be string or null in " + source);
                }
            }
            if (value != null) {
                descriptorsByVersion.get(version).put(id, value);
                resolvedCount++;
            }
        }
        if (resolvedCount == 0) {
            throw new IllegalStateException("descriptor '" + id + "' resolved to zero versions in " + source);
        }
    }

    private static void resolveBindingEntry(
            final String id,
            final Object raw,
            final List<String> reviewed,
            final Set<String> supported,
            final Map<String, Map<String, ClassSpec>> classesByVersion,
            final Map<String, Map<String, BindingSpec>> bindingsByVersion,
            final Map<String, List<BindingSpec>> bindingCandidates,
            final Map<String, Boolean> bindingOptional,
            final String source) {
        final Map<String, Object> obj = asObject(raw, source, "bindings." + id);
        final String defaultOwner = optionalString(obj, "owner", source);
        final String defaultMember = optionalString(obj, "member", source);
        final String defaultDescriptor = optionalString(obj, "descriptor", source);
        final String defaultKindRaw = optionalString(obj, "kind", source);
        final boolean defaultOptional = optionalBoolean(obj, "optional", false, source);
        final boolean defaultExternal = optionalBoolean(obj, "external", false, source);
        final String since = optionalString(obj, "supportedSince", source);
        final String until = optionalString(obj, "supportedUntil", source);
        final Set<String> activeVersions =
                intersect(supported, versionsBetween(since, until, reviewed, source, "bindings." + id));
        final Object rawOv = obj.get("overrides");
        final Map<String, Object> overrides =
                rawOv == null ? Map.of() : asObject(rawOv, source, "bindings." + id + ".overrides");
        final Map<String, Object> expandedOverrides = expandOverrides(overrides, reviewed, source, "bindings." + id);

        final Set<BindingSpec> distinct = new LinkedHashSet<>();
        boolean anyOptionalOrAbsent = defaultOptional;
        final List<String> supportedList = new ArrayList<>(supported);

        for (int i = supportedList.size() - 1; i >= 0; i--) {
            final String version = supportedList.get(i);
            if (!activeVersions.contains(version)) {
                anyOptionalOrAbsent = true;
                continue;
            }
            String ownerExpr = defaultOwner;
            String member = defaultMember;
            String descriptor = defaultDescriptor;
            String kindRaw = defaultKindRaw;
            boolean opt = defaultOptional;
            boolean ext = defaultExternal;

            if (expandedOverrides.containsKey(version)) {
                final Object patch = expandedOverrides.get(version);
                if (patch == null) {
                    anyOptionalOrAbsent = true;
                    continue;
                }
                final Map<String, Object> patchObj = asObject(patch, source, "bindings." + id + "@" + version);
                if (patchObj.containsKey("owner")) {
                    ownerExpr = optionalString(patchObj, "owner", source);
                }
                if (patchObj.containsKey("member")) {
                    member = optionalString(patchObj, "member", source);
                }
                if (patchObj.containsKey("descriptor")) {
                    descriptor = optionalString(patchObj, "descriptor", source);
                }
                if (patchObj.containsKey("kind")) {
                    kindRaw = optionalString(patchObj, "kind", source);
                }
                if (patchObj.containsKey("optional")) {
                    opt = optionalBoolean(patchObj, "optional", opt, source);
                }
                if (patchObj.containsKey("external")) {
                    ext = optionalBoolean(patchObj, "external", ext, source);
                }
            }

            final MemberKind kind = MemberKind.parse(kindRaw, source, id);
            final Map<String, ClassSpec> versionClasses = classesByVersion.get(version);
            if (ownerExpr == null || ownerExpr.isBlank()) {
                throw new IllegalStateException("binding '" + id + "' lacks 'owner' in " + source);
            }
            boolean ownerExternal = ext;
            if (ownerExpr.startsWith(CLASS_REF_PREFIX)) {
                final String alias = ownerExpr.substring(CLASS_REF_PREFIX.length());
                final ClassSpec classSpec = versionClasses.get(alias);
                if (classSpec == null) {
                    if (opt) {
                        anyOptionalOrAbsent = true;
                        continue;
                    }
                    throw new IllegalStateException("binding '" + id + "' references unresolved class alias '@class:"
                            + alias + "' for version " + version + " in " + source);
                }
                ownerExternal = ownerExternal || classSpec.external();
            }
            final String resolvedOwner = resolveClassExpr(ownerExpr, version, versionClasses, source, "bindings." + id);
            if (resolvedOwner == null) {
                anyOptionalOrAbsent = true;
                continue;
            }
            final String resolvedMember =
                    kind == MemberKind.CONSTRUCT ? (member == null || member.isBlank() ? "<init>" : member) : member;
            if (resolvedMember == null || resolvedMember.isBlank()) {
                throw new IllegalStateException("binding '" + id + "' lacks 'member' in " + source);
            }
            if (kind != MemberKind.FIELD && (descriptor == null || descriptor.isBlank())) {
                throw new IllegalStateException("binding '" + id + "' lacks 'descriptor' in " + source);
            }
            final BindingSpec spec =
                    new BindingSpec(resolvedOwner, resolvedMember, descriptor, kind, opt, ownerExternal);
            bindingsByVersion.get(version).put(id, spec);
            distinct.add(spec);
            if (opt) {
                anyOptionalOrAbsent = true;
            }
        }
        if (distinct.isEmpty() && !defaultOptional) {
            throw new IllegalStateException("non-optional binding '" + id + "' resolved to zero versions in " + source);
        }
        bindingCandidates.put(id, List.copyOf(distinct));
        bindingOptional.put(id, anyOptionalOrAbsent);
    }

    private static String resolveClassExpr(
            final String expr,
            final String version,
            final Map<String, ClassSpec> versionClasses,
            final String source,
            final String context) {
        if (expr.startsWith(CLASS_REF_PREFIX)) {
            if (versionClasses == null) {
                throw new IllegalStateException(
                        context + " cannot use '@class:' reference inside classes block in " + source);
            }
            final String alias = expr.substring(CLASS_REF_PREFIX.length());
            final ClassSpec spec = versionClasses.get(alias);
            return spec == null ? null : spec.internalName();
        }
        if (expr.startsWith("@")) {
            final String symbolId = expr.substring(1);
            return ReviewedResourceTable.catalogClass(symbolId, version).orElse(null);
        }
        return expr.replace('.', '/');
    }

    private static Map<String, Object> expandOverrides(
            final Map<String, Object> overrides,
            final List<String> reviewed,
            final String source,
            final String context) {
        if (overrides.isEmpty()) {
            return Map.of();
        }
        final Map<String, Object> expanded = new LinkedHashMap<>();
        for (final Map.Entry<String, Object> entry : overrides.entrySet()) {
            for (final String version : expandSelector(entry.getKey(), reviewed, source, context)) {
                if (expanded.containsKey(version)) {
                    throw new IllegalStateException(
                            "overlapping override for version '" + version + "' in " + context + " of " + source);
                }
                expanded.put(version, entry.getValue());
            }
        }
        return expanded;
    }

    private static List<String> expandSelector(
            final String selector, final List<String> reviewed, final String source, final String context) {
        final int rangeIdx = selector.indexOf(RANGE_SEPARATOR);
        if (rangeIdx >= 0) {
            final String start = selector.substring(0, rangeIdx);
            final String end = selector.substring(rangeIdx + RANGE_SEPARATOR.length());
            final int startIdx = reviewed.indexOf(start);
            final int endIdx = reviewed.indexOf(end);
            if (startIdx < 0 || endIdx < 0 || startIdx > endIdx) {
                throw new IllegalStateException(
                        "invalid version range '" + selector + "' in " + context + " of " + source);
            }
            return reviewed.subList(startIdx, endIdx + 1);
        }
        if (!reviewed.contains(selector)) {
            throw new IllegalStateException("unreviewed version '" + selector + "' in " + context + " of " + source);
        }
        return List.of(selector);
    }

    private static Set<String> versionsBetween(
            final String since,
            final String until,
            final List<String> reviewed,
            final String source,
            final String context) {
        int startIdx = 0;
        int endIdx = reviewed.size() - 1;
        if (since != null) {
            startIdx = reviewed.indexOf(since);
            if (startIdx < 0) {
                throw new IllegalStateException(
                        "unreviewed supportedSince '" + since + "' in " + context + " of " + source);
            }
        }
        if (until != null) {
            endIdx = reviewed.indexOf(until);
            if (endIdx < 0) {
                throw new IllegalStateException(
                        "unreviewed supportedUntil '" + until + "' in " + context + " of " + source);
            }
        }
        if (startIdx > endIdx) {
            throw new IllegalStateException("inverted supportedSince/supportedUntil in " + context + " of " + source);
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(reviewed.subList(startIdx, endIdx + 1)));
    }

    private static Set<String> intersect(final Set<String> left, final Set<String> right) {
        final Set<String> result = new LinkedHashSet<>();
        for (final String v : left) {
            if (right.contains(v)) {
                result.add(v);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    private static <V> Map<String, Map<String, V>> freezeNested(final Map<String, Map<String, V>> nested) {
        final Map<String, Map<String, V>> out = new LinkedHashMap<>(nested.size());
        for (final Map.Entry<String, Map<String, V>> entry : nested.entrySet()) {
            out.put(entry.getKey(), Collections.unmodifiableMap(entry.getValue()));
        }
        return Collections.unmodifiableMap(out);
    }

    private static Map<String, Object> asObject(final Object value, final String source, final String context) {
        if (value instanceof Map<?, ?> map) {
            final Map<String, Object> out = new LinkedHashMap<>(map.size());
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) {
                    throw new IllegalStateException("expected string key in " + context + " of " + source);
                }
                out.put(key, entry.getValue());
            }
            return out;
        }
        throw new IllegalStateException("expected JSON object for " + context + " in " + source);
    }

    private static String requireString(final Map<String, Object> obj, final String key, final String source) {
        final String value = optionalString(obj, key, source);
        if (value == null) {
            throw new IllegalStateException("missing required string '" + key + "' in " + source);
        }
        return value;
    }

    private static String optionalString(final Map<String, Object> obj, final String key, final String source) {
        final Object value = obj.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        throw new IllegalStateException("expected string for '" + key + "' in " + source);
    }

    private static Integer requireInt(final Map<String, Object> obj, final String key, final String source) {
        final Object value = obj.get(key);
        if (value instanceof Integer i) {
            return i;
        }
        if (value instanceof Long l && l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
            return l.intValue();
        }
        throw new IllegalStateException("missing or non-integer '" + key + "' in " + source);
    }

    private static boolean optionalBoolean(
            final Map<String, Object> obj, final String key, final boolean fallback, final String source) {
        final Object value = obj.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        throw new IllegalStateException("expected boolean for '" + key + "' in " + source);
    }

    private static Map<String, ?> parseJsonObject(final String json, final String source) {
        try {
            return Json.parseObject(json);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalStateException(failure.getMessage() + " in " + source, failure);
        }
    }
}
