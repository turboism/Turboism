package dev.turboism.compatibility.policy;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** Reviewed Editor declarations, independent of archive packaging and mapping provenance. */
public final class ReviewedCubismReleases {

    /** Major version numbers that at least one reviewed release declares. */
    private static final Set<Integer> ADMITTED_MAJORS = admittedMajors();

    private ReviewedCubismReleases() {}

    private static Set<Integer> admittedMajors() {
        final Set<Integer> majors = new HashSet<>();
        for (final ReviewedReleaseTable.Release release : ReviewedReleaseTable.all()) {
            majors.add(CubismVersion.parse(release.version()).major());
        }
        return Set.copyOf(majors);
    }

    /**
     * Tests the declared version and build against the releases reviewed together.
     * A familiar version with a different build still requires compatibility probing.
     * Build numbers are observed declarations, never calculated from a version.
     *
     * @param version the host's declared version
     * @param build the host's declared build
     * @return whether this exact release declaration was reviewed
     */
    public static boolean isReviewed(final String version, final int build) {
        Objects.requireNonNull(version, "version");
        return ReviewedReleaseTable.find(version)
                .map(release -> release.build() == build)
                .orElse(false);
    }

    /**
     * Tests whether a reviewed release declares {@code major}.
     *
     * <p>This predicate reads the reviewed release table directly, so a new major version enters
     * admission only after the build generates its first reviewed release into that table.</p>
     *
     * @param major the host's declared major version number
     * @return {@code true} only when some reviewed release belongs to that major version
     */
    public static boolean isAdmittedMajor(final int major) {
        return ADMITTED_MAJORS.contains(major);
    }
}
