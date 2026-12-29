package dev.turboism.adapter;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Package-private validation and capability-reading helpers for {@link HostVerificationEvidence}.
 */
final class HostVerificationEvidenceSupport {

    private HostVerificationEvidenceSupport() {}

    static void validateEditorSlices(
            final HostVerificationEvidence.Slice project,
            final List<Optional<HostVerificationEvidence.Slice>> editorSlices) {
        for (final Optional<HostVerificationEvidence.Slice> candidate : editorSlices) {
            if (candidate.isPresent()) {
                requireSameHostArtifact(project, candidate.orElseThrow());
            }
        }
    }

    static void requireSameHostArtifact(
            final HostVerificationEvidence.Slice project, final HostVerificationEvidence.Slice candidate) {
        requireSameHostClassLoader(project, candidate);
        final Path projectArtifact = normalize(project.verifiedArtifact());
        final Path candidateArtifact = normalize(candidate.verifiedArtifact());
        if (!projectArtifact.toString().equals(candidateArtifact.toString())) {
            throw new IllegalArgumentException("all Editor verification slices must use the same host artifact");
        }
    }

    static void requireSameHostClassLoader(
            final HostVerificationEvidence.Slice project, final HostVerificationEvidence.Slice candidate) {
        if (project.hostClassLoader() != candidate.hostClassLoader()) {
            throw new IllegalArgumentException("all host verification slices must use the same host classloader");
        }
    }

    static Set<String> declaredCapabilities(final Path record) {
        try {
            final JsonNode root = RuntimeJson.standard().readTree(Files.readAllBytes(record));
            final Set<String> ids = new LinkedHashSet<>();
            final JsonNode list = root.get("capabilityIds");
            if (list != null && list.isArray()) {
                list.forEach(node -> ids.add(node.asText()));
            }
            return Set.copyOf(ids);
        } catch (IOException | RuntimeException failure) {
            return Set.of();
        }
    }

    private static Path normalize(final Path path) {
        return Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }
}
