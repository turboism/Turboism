package dev.turboism.mapping.verification.compat;

import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.contract.VerificationRecordResources;
import dev.turboism.mapping.verification.jar.HostClassSourceAttestor;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads materialized static verification records produced by {@code materializeVerificationRecords}
 * for host profile resolution and class-source attestation.
 */
public final class MaterializedVerificationRecords {

    private static final String RESOURCE_PREFIX = "META-INF/turboism/verification/cubism-";
    private static final Map<String, Optional<StaticVerificationRecord>> CACHE = new ConcurrentHashMap<>();

    private MaterializedVerificationRecords() {}

    /**
     * Public immutable view of one schema-validated static verification record.
     *
     * @param verificationId record verification identifier
     * @param cubismVersion reviewed Cubism version
     * @param selectors statically verified selectors declared by the record
     */
    public record Loaded(String verificationId, String cubismVersion, List<StaticSelector> selectors) {
        /**
         * Creates a validated materialized record handle.
         *
         * @param verificationId record verification identifier
         * @param cubismVersion reviewed Cubism version
         * @param selectors statically verified selectors
         */
        public Loaded(String verificationId, String cubismVersion, List<StaticSelector> selectors) {
            this.verificationId = Requirements.text(verificationId, "verificationId");
            this.cubismVersion = Requirements.text(cubismVersion, "cubismVersion");
            this.selectors = List.copyOf(Objects.requireNonNull(selectors, "selectors"));
        }

        /**
         * Returns the selector with the exact alias from this verification record.
         *
         * @param alias required selector alias
         * @return the matching selector
         * @throws IllegalStateException if the record does not declare {@code alias}
         */
        public StaticSelector requireSelector(final String alias) {
            final String requiredAlias = Requirements.text(alias, "alias");
            for (final StaticSelector selector : selectors) {
                if (requiredAlias.equals(selector.alias())) {
                    return selector;
                }
            }
            throw new IllegalStateException(
                    "Verification record " + verificationId + " is missing selector alias " + requiredAlias);
        }
    }

    /**
     * Loads the verified materialized record for one family and reviewed Cubism version.
     *
     * @param family verification family name (for example {@code scene-palette}, {@code automesh})
     * @param cubismVersion exact reviewed Cubism version
     * @return the validated record view, or empty when unreviewed or unavailable
     */
    public static Optional<Loaded> loadForVersion(final String family, final String cubismVersion) {
        return loadRawForVersion(family, cubismVersion).map(MaterializedVerificationRecords::toLoaded);
    }

    /**
     * Loads the verified materialized record matching one exact reviewed host artifact digest.
     *
     * @param family verification family name
     * @param artifact exact host artifact digest
     * @return the validated record view, or empty when unreviewed or mismatched
     */
    public static Optional<Loaded> loadForArtifact(final String family, final HostArtifactDigest artifact) {
        final String requiredFamily = Requirements.text(family, "family");
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact)
                .flatMap(version -> loadRawForVersion(requiredFamily, version))
                .filter(record -> matchesArtifact(record, artifact))
                .map(MaterializedVerificationRecords::toLoaded);
    }

    /**
     * Attests that every selector owner class exposed by {@code hostClassLoader} originates from
     * {@code verifiedArtifact}.
     *
     * @param verifiedArtifact path to the verified host jar
     * @param hostClassLoader defining host classloader
     * @param selectors verified selectors whose owner classes must be attested
     * @throws IOException if the artifact cannot be read
     */
    public static void attestHostClassSources(
            final Path verifiedArtifact, final ClassLoader hostClassLoader, final List<StaticSelector> selectors)
            throws IOException {
        new HostClassSourceAttestor().attest(verifiedArtifact, hostClassLoader, selectors);
    }

    private static Optional<StaticVerificationRecord> loadRawForVersion(
            final String family, final String cubismVersion) {
        final String requiredFamily = Requirements.text(family, "family");
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        if (cubismVersion.isBlank()
                || !ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)) {
            return Optional.empty();
        }
        final String cacheKey = requiredFamily + ":" + cubismVersion;
        return CACHE.computeIfAbsent(cacheKey, ignored -> loadUncached(requiredFamily, cubismVersion));
    }

    private static Optional<StaticVerificationRecord> loadUncached(final String family, final String cubismVersion) {
        final String fileName = "cubism-" + cubismVersion + "-" + family + ".json";
        final String resourcePath = RESOURCE_PREFIX + cubismVersion + "-" + family + ".json";
        final byte[] bytes = VerificationRecordResources.readBytes(resourcePath, fileName);
        if (bytes == null) {
            return Optional.empty();
        }
        final StaticVerificationRecord record;
        try {
            record = new StaticVerificationRecordLoader()
                    .load(bytes, resourcePath)
                    .record();
        } catch (IOException | IllegalArgumentException ignored) {
            return Optional.empty();
        }
        if (!cubismVersion.equals(record.cubismVersion())) {
            return Optional.empty();
        }
        return Optional.of(record);
    }

    private static Loaded toLoaded(final StaticVerificationRecord record) {
        return new Loaded(record.verificationId(), record.cubismVersion(), record.selectors());
    }

    private static boolean matchesArtifact(final StaticVerificationRecord record, final HostArtifactDigest artifact) {
        return record.artifact().size() == artifact.size()
                && record.artifact().sha256().equalsIgnoreCase(artifact.sha256());
    }
}
