package dev.turboism.mapping.verification.compat;

import dev.turboism.compatibility.policy.CubismVersion;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Immutable per-generation binding of one reviewed resource table.
 *
 * <p>A host-facing hook family needs two facts per reviewed Cubism generation: the host classes
 * it may touch and the named host strings those classes declare. Both live in a
 * {@link ReviewedResourceTable} entry. This adapter reads the table once, hands every admitted
 * generation to a caller-supplied binder, and keeps the result, so a consumer never restates a
 * host literal or a version range in Java.</p>
 *
 * <p>Construction fails closed. A malformed table, a missing version block, an unparseable
 * version key, or a missing value key stops initialization before any host class loads.
 * {@link #ofFullRuntimeTable} enforces full-runtime admission so restricted artifacts bind
 * nothing.</p>
 *
 * <p>The adapter lives in {@code mapping.verification}, below the adapter, UI, auto-mesh,
 * export-settings and bootstrap layers, so every consumer shares one binding protocol without
 * importing a sibling package.</p>
 *
 * @param <P> the immutable payload one reviewed generation binds
 */
public final class CubismVersionAdapter<P> {

    /** Text that separates package segments inside a JVM internal name. */
    private static final char INTERNAL_SEPARATOR = '/';

    /** Text that separates package segments inside a binary class name. */
    private static final char BINARY_SEPARATOR = '.';

    private final String tableName;

    private final Map<String, List<String>> classes;

    private final Map<String, P> bound;

    private CubismVersionAdapter(
            final String tableName, final Map<String, List<String>> classes, final Map<String, P> bound) {
        this.tableName = tableName;
        this.classes = classes;
        this.bound = bound;
    }

    /**
     * Binds every reviewed generation a table declares.
     *
     * @param tableName the {@link ReviewedResourceTable} resource base name
     * @param binder the per-generation payload factory
     * @param <P> the payload type
     * @return the immutable binding
     * @throws IllegalStateException when the table is missing, malformed, or lacks a fact the
     *     binder reads
     * @throws IllegalArgumentException when a table version key is not an exact version
     * @throws NullPointerException when an argument or a binder result is {@code null}
     */
    public static <P> CubismVersionAdapter<P> ofTable(final String tableName, final Function<VersionFacts, P> binder) {
        return bind(tableName, binder, false);
    }

    /**
     * Binds every reviewed generation a table declares and the runtime admits.
     *
     * <p>A reviewed artifact that {@link ReviewedHostArtifacts#admitsFullRuntime} refuses stays
     * unbound, so a full-runtime consumer cannot read facts for a generation the runtime keeps
     * closed.</p>
     *
     * @param tableName the {@link ReviewedResourceTable} resource base name
     * @param binder the per-generation payload factory
     * @param <P> the payload type
     * @return the immutable binding
     * @throws IllegalStateException when the table is missing, malformed, or lacks a fact the
     *     binder reads
     * @throws IllegalArgumentException when a table version key is not an exact version
     * @throws NullPointerException when an argument or a binder result is {@code null}
     */
    public static <P> CubismVersionAdapter<P> ofFullRuntimeTable(
            final String tableName, final Function<VersionFacts, P> binder) {
        return bind(tableName, binder, true);
    }

    private static <P> CubismVersionAdapter<P> bind(
            final String tableName, final Function<VersionFacts, P> binder, final boolean fullRuntimeOnly) {
        Objects.requireNonNull(tableName, "tableName");
        Objects.requireNonNull(binder, "binder");
        final Map<String, List<String>> classes = ReviewedResourceTable.load(tableName);
        if (classes.isEmpty()) {
            throw new IllegalStateException("target class table '" + tableName + "' declares no reviewed version");
        }
        final Map<String, P> bound = new LinkedHashMap<>();
        for (final Map.Entry<String, List<String>> entry : classes.entrySet()) {
            final String cubismVersion = entry.getKey();
            CubismVersion.parse(cubismVersion);
            if (fullRuntimeOnly && !ReviewedHostArtifacts.admitsFullRuntime(cubismVersion)) {
                continue;
            }
            bound.put(
                    cubismVersion,
                    Objects.requireNonNull(
                            binder.apply(new VersionFacts(tableName, cubismVersion, entry.getValue())),
                            "binder result"));
        }
        return new CubismVersionAdapter<>(
                tableName,
                Collections.unmodifiableMap(new LinkedHashMap<>(classes)),
                Collections.unmodifiableMap(bound));
    }

    /**
     * Returns the resource base name this binding reads.
     *
     * @return the table name, such as {@code "automesh-ui"}
     */
    public String tableName() {
        return tableName;
    }

    /**
     * Returns the reviewed generations this binding holds, oldest release first.
     *
     * @return the immutable admitted version list
     */
    public List<String> supportedVersions() {
        return List.copyOf(bound.keySet());
    }

    /**
     * Returns the host classes one reviewed generation declares.
     *
     * @param cubismVersion an exact reviewed Cubism version string
     * @return the declared JVM internal names, in file order
     * @throws IllegalArgumentException when the table declares no block for that version
     */
    public List<String> targetClasses(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        final List<String> declared = classes.get(cubismVersion);
        if (declared == null) {
            throw new IllegalArgumentException(
                    "target class table '" + tableName + "' declares no block for version " + cubismVersion);
        }
        return declared;
    }

    /**
     * Resolves the reviewed generation an artifact measures.
     *
     * @param artifact the observed host artifact identity
     * @return the bound payload, or empty when the artifact is unreviewed or unadmitted
     * @throws NullPointerException when {@code artifact} is {@code null}
     */
    public Optional<P> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact).flatMap(this::forReviewedVersion);
    }

    /**
     * Resolves one reviewed generation.
     *
     * @param cubismVersion an exact Cubism version string
     * @return the bound payload, or empty when the version is unadmitted
     * @throws NullPointerException when {@code cubismVersion} is {@code null}
     */
    public Optional<P> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return Optional.ofNullable(bound.get(cubismVersion));
    }

    /**
     * Resolves one reviewed artifact and refuses an unadmitted host.
     *
     * @param artifact the observed host artifact identity
     * @return the bound payload
     * @throws IllegalArgumentException when the artifact is unreviewed or unadmitted
     * @throws NullPointerException when {@code artifact} is {@code null}
     */
    public P requireForArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return forArtifact(artifact)
                .orElseThrow(() -> new IllegalArgumentException("target class table '" + tableName
                        + "' admits no reviewed host for artifact " + artifact.sha256()));
    }

    /**
     * Resolves one reviewed generation and refuses an unadmitted version.
     *
     * @param cubismVersion an exact Cubism version string
     * @return the bound payload
     * @throws IllegalArgumentException when the version is unadmitted
     * @throws NullPointerException when {@code cubismVersion} is {@code null}
     */
    public P requireForVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        return forReviewedVersion(cubismVersion)
                .orElseThrow(() -> new IllegalArgumentException(
                        "target class table '" + tableName + "' admits no binding for version " + cubismVersion));
    }

    /**
     * The facts one reviewed generation declares in the bound table.
     *
     * <p>Callers read each fact by id instead of inlining a host literal. Values keep the table
     * spelling (JVM internal names for class ids); {@link #binaryClassName(String)} converts one
     * to binary form for {@link Class#forName}.</p>
     */
    public static final class VersionFacts {

        private final String tableName;

        private final String version;

        private final List<String> classes;

        private VersionFacts(final String tableName, final String version, final List<String> classes) {
            this.tableName = tableName;
            this.version = version;
            this.classes = List.copyOf(classes);
        }

        /**
         * Returns the exact reviewed Cubism version.
         *
         * @return the version text, such as {@code "5.3.05"}
         */
        public String version() {
            return version;
        }

        /**
         * Returns the host classes this generation declares.
         *
         * @return the declared JVM internal names, in file order
         */
        public List<String> classes() {
            return classes;
        }

        /**
         * Returns one named host string.
         *
         * @param id the value id the table declares
         * @return the declared value
         * @throws IllegalStateException when the table declares no value {@code id} for this version
         */
        public String value(final String id) {
            return ReviewedResourceTable.value(tableName, version, id);
        }

        /**
         * Returns one named host flag.
         *
         * @param id the flag id the table declares
         * @return the declared flag
         * @throws IllegalStateException when the value is not declared as {@code "true"} or
         *     {@code "false"}
         */
        public boolean flag(final String id) {
            return ReviewedResourceTable.flag(tableName, version, id);
        }

        /**
         * Returns one named host class as a binary class name.
         *
         * @param id the value id that declares a JVM internal name
         * @return the binary name {@link Class#forName} expects
         * @throws IllegalStateException when the table declares no value {@code id} for this version
         */
        public String binaryClassName(final String id) {
            return value(id).replace(INTERNAL_SEPARATOR, BINARY_SEPARATOR);
        }
    }
}
