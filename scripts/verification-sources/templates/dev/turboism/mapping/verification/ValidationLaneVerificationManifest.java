package dev.turboism.mapping.verification;

import java.util.Objects;
import java.util.Set;

/** Declarative runtime-scope version admission derived from {@code validation-lanes.json}. */
public final class ValidationLaneVerificationManifest {

    /** Reviewed Cubism Editor versions admitted to optional validation-lane runtime scopes. */
    public static final Set<String> RUNTIME_SCOPE_VERSIONS = Set.of("${family:runtimeScopeVersions}");

    /**
     * Returns whether {@code artifact} is admitted to optional validation-lane runtime scopes.
     *
     * @param artifact the observed Cubism Editor artifact digest
     * @return {@code true} only when {@code artifact} matches a declared validation-lane version
     */
    public static boolean admitsRuntimeScope(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return ReviewedHostArtifacts.cubismVersionOf(artifact)
                .map(RUNTIME_SCOPE_VERSIONS::contains)
                .orElse(false);
    }

    private ValidationLaneVerificationManifest() {
    }
}
