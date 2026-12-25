package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Offline completeness gate verifying that every non-class value across {@code host-symbols.json}
 * and all {@code target-classes/*.json} tables has a valid, resolvable binding in
 * {@code scripts/verification-sources/host-table-member-bindings.json} for every reviewed Cubism
 * version declared in {@code compatibility/cubism/reviewed-releases.json}.
 */
final class HostTableSidecarCompletenessTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void everyHostTableValueHasValidSidecarBindingAcrossAllReviewedVersionsOffline() throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final Path reviewedReleasesPath = projectRoot.resolve("compatibility/cubism/reviewed-releases.json");
        assertTrue(Files.isRegularFile(reviewedReleasesPath), "Missing reviewed releases: " + reviewedReleasesPath);

        final List<String> reviewedVersions = readReviewedVersions(reviewedReleasesPath);
        assertFalse(reviewedVersions.isEmpty(), "Expected reviewed Cubism versions in " + reviewedReleasesPath);
        assertEquals(
                ReviewedHostArtifacts.all().size(),
                reviewedVersions.size(),
                "Reviewed releases JSON count must match ReviewedHostArtifacts");

        final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
        final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
        final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
        final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
        final Path memberBindingsPath =
                projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");

        assertTrue(Files.isRegularFile(catalogPath), "Missing host class catalog: " + catalogPath);
        assertTrue(Files.isRegularFile(hostSymbolsPath), "Missing host symbols table: " + hostSymbolsPath);
        assertTrue(Files.isRegularFile(memberBindingsPath), "Missing member bindings sidecar: " + memberBindingsPath);

        final List<Path> targetClassTables;
        try (Stream<Path> stream = Files.list(targetClassesDir)) {
            targetClassTables = stream.filter(
                            path -> path.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        assertFalse(targetClassTables.isEmpty(), "Expected target-classes JSON tables under " + targetClassesDir);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                reviewedVersions, catalogPath, hostSymbolsPath, targetClassTables, memberBindingsPath);
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(reviewedVersions.size(), result.versionsChecked());
        assertEquals(targetClassTables.size() + 1, result.tablesChecked());
    }

    private static List<String> readReviewedVersions(final Path reviewedReleasesPath) throws Exception {
        final JsonNode root = MAPPER.readTree(reviewedReleasesPath.toFile());
        final JsonNode releases = root.path("releases");
        final List<String> versions = new ArrayList<>();
        if (releases.isArray()) {
            for (JsonNode release : releases) {
                final JsonNode version = release.get("version");
                if (version != null && version.isTextual() && !version.asText().isBlank()) {
                    versions.add(version.asText());
                }
            }
        }
        return List.copyOf(versions);
    }
}
