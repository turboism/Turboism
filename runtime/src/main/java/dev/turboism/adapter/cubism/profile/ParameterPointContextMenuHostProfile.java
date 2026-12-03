package dev.turboism.adapter.cubism.profile;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Exact Q-menu owner and context class for one reviewed Cubism generation.
 *
 * <p>The parameter-point menu is opened by two methods of one palette class; both take the class's
 * own inner context type. The reviewed {@code parameter-point-context-menu} target-class table owns
 * the class letter and the scoped owner, so a newly reviewed generation changes data only.</p>
 *
 * @param owner internal name of the palette class that opens the Q-menu
 * @param contextDescriptor JVM descriptor of the inner context type both methods receive
 */
public record ParameterPointContextMenuHostProfile(String owner, String contextDescriptor) {

    private static final String TABLE = "parameter-point-context-menu";

    /** Table value id naming the palette class that opens the Q-menu. */
    private static final String OWNER = "owner";

    /** Table value id naming the inner context type both menu-opening methods receive. */
    private static final String CONTEXT_SUFFIX = "contextSuffix";

    public ParameterPointContextMenuHostProfile {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(contextDescriptor, "contextDescriptor");
    }

    /**
     * Resolves the reviewed profile for a host artifact.
     *
     * @param artifact the located host artifact digest
     * @return the matching profile, or empty for an unreviewed artifact
     */
    public static Optional<ParameterPointContextMenuHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact)
                .flatMap(ParameterPointContextMenuHostProfile::forReviewedVersion);
    }

    /**
     * Resolves the reviewed profile by declared reviewed generation, for a compatibility host that
     * bound its declared version.
     *
     * @param cubismVersion the host-declared reviewed version
     * @return the matching profile, or empty for any unreviewed version
     * @throws IllegalStateException when the table scopes a class other than the owner it names
     */
    public static Optional<ParameterPointContextMenuHostProfile> forReviewedVersion(final String cubismVersion) {
        Objects.requireNonNull(cubismVersion, "cubismVersion");
        if (!ReviewedHostArtifacts.reviewedCubismVersions().contains(cubismVersion)) {
            return Optional.empty();
        }
        final String owner = TargetClassTable.value(TABLE, cubismVersion, OWNER);
        final List<String> declared = TargetClassTable.classes(TABLE, cubismVersion);
        if (!declared.equals(List.of(owner))) {
            throw new IllegalStateException("parameter-point-context-menu table scopes " + declared + " for version "
                    + cubismVersion + " but names " + owner);
        }
        return Optional.of(new ParameterPointContextMenuHostProfile(
                owner, "L" + owner + TargetClassTable.value(TABLE, cubismVersion, CONTEXT_SUFFIX) + ";"));
    }
}
