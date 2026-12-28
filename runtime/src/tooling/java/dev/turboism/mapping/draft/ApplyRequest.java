package dev.turboism.mapping.draft;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Candidate/review/artifact tuple. Applying is a dry-run unless {@code write} is {@code true}.
 *
 * @param candidate path to the mapping update candidate JSON file
 * @param review path to the human review decision JSON file
 * @param artifact path to the host JAR artifact being verified
 * @param write {@code true} to apply the update on disk, {@code false} for dry-run validation only
 */
public record ApplyRequest(Path candidate, Path review, Path artifact, boolean write) {
    /**
     * Validates that all required paths are non-null.
     *
     * @param candidate path to the mapping update candidate JSON file
     * @param review path to the human review decision JSON file
     * @param artifact path to the host JAR artifact being verified
     * @param write {@code true} to apply the update on disk, {@code false} for dry-run validation only
     */
    public ApplyRequest {
        Objects.requireNonNull(candidate, "candidate");
        Objects.requireNonNull(review, "review");
        Objects.requireNonNull(artifact, "artifact");
    }
}
