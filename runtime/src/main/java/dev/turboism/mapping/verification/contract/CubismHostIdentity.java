package dev.turboism.mapping.verification.contract;

import dev.turboism.compatibility.policy.CubismVersion;
import dev.turboism.internal.Requirements;
import java.util.Objects;
import java.util.Optional;

/**
 * Semantic identity a Cubism host artifact declares about itself.
 *
 * <p>This is the single place where the product name, release version, release
 * date and build number the host baked into its own bytecode surface as facts.
 * The identity is <em>declared</em>, never derived: no component here is
 * computed from a whole-artifact digest, so an unreviewed build keeps its true
 * version and build instead of being pinned to a reviewed label.</p>
 *
 * @param product the declared product string, such as {@code "Live2D Cubism Editor"}
 * @param version the declared semantic version, such as {@code "5.3.02"}
 * @param date the declared release date ({@code yyyy/MM/dd}), empty when the host
 *     declaration omits one
 * @param build the declared build number, such as {@code 503020001}
 * @param declarationClass JVM internal name of the class the declaration was
 *     read from, such as {@code "com/live2d/cubism/h"}
 * @param artifact size/SHA-256 digest of the artifact that declared this identity
 */
public record CubismHostIdentity(
        String product,
        String version,
        Optional<String> date,
        int build,
        String declarationClass,
        HostArtifactDigest artifact) {

    /** Product marker that identifies the Live2D Cubism Editor family. */
    public static final String PRODUCT_MARKER = "Cubism Editor";

    /** Major version reported when the declared version is not three digit groups. */
    private static final int UNPARSEABLE_MAJOR = -1;

    /**
     * Creates a new {@code CubismHostIdentity} instance.
     *
     * @param product the product
     * @param version the version
     * @param date the date
     * @param build the build
     * @param declarationClass the declaration class
     * @param artifact the artifact
     */
    public CubismHostIdentity {
        product = Requirements.text(product, "product");
        version = Requirements.text(version, "version");
        date = Objects.requireNonNull(date, "date");
        if (build <= 0) {
            throw new IllegalArgumentException("build must be positive");
        }
        declarationClass = Requirements.text(declarationClass, "declarationClass");
        artifact = Objects.requireNonNull(artifact, "artifact");
    }

    /**
     * Whether the declared product is the Cubism Editor family.
     *
     * @return {@code true} when the product string carries the Cubism Editor
     *     marker; other Live2D products do not qualify
     */
    public boolean isCubismEditor() {
        return product.contains(PRODUCT_MARKER);
    }

    /**
     * The major component of the declared version, or {@code -1} when the declaration is not
     * an exact {@code major.minor.patch} version.
     *
     * @return the major version
     */
    public int majorVersion() {
        return CubismVersion.tryParse(version).map(CubismVersion::major).orElse(UNPARSEABLE_MAJOR);
    }

    /**
     * The {@code major.minor} prefix of the declared version, or the whole declared text when
     * it is not an exact version.
     *
     * @return the major minor version
     */
    public String majorMinorVersion() {
        return CubismVersion.tryParse(version).map(CubismVersion::majorMinor).orElse(version);
    }

    /**
     * Tests whether a candidate generation shares the declared major and minor groups.
     *
     * @param candidateVersion the generation a reviewed contract was built for
     * @return {@code true} only when both versions parse and declare the same major.minor text
     */
    public boolean sharesMinorLine(final String candidateVersion) {
        return CubismVersion.tryParse(version)
                .flatMap(declared -> CubismVersion.tryParse(candidateVersion)
                        .map(candidate -> candidate.majorMinor().equals(declared.majorMinor())))
                .orElse(false);
    }

    /**
     * A short stable label for logs and diagnostics that never pretends the
     * identity is reviewed: {@code version+build} carry the declared values.
     *
     * @return a label such as {@code "5.3.02+503020001"}
     */
    public String label() {
        return version + "+" + build;
    }
}
