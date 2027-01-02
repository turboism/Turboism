package dev.turboism.exportsettings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.exportsettings.host.ProtectedExportChooserProfile;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelectorResult;
import dev.turboism.mapping.verification.contract.StaticVerificationStatus;
import dev.turboism.mapping.verification.contract.StructureVerificationReport;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * Pure static 21-JAR verification proof for {@link ProtectedExportChooserProfile}.
 *
 * <p>Verifies all 6 protected-export chooser selectors against the actual classfile bytecode of
 * every reviewed Cubism Editor JAR ({@code 5.0.00}–{@code 5.3.05}) without loading host
 * classes.</p>
 */
@ReviewedCubismArtifactTest
final class ProtectedExportChooserProfileReviewedArtifactsTest {

    private static final String NO_ARCHIVE_MESSAGE = "reviewed Cubism artifact archive is not configured; set "
            + "TURBOISM_CUBISM_REF_ROOT to a directory holding <version>/Live2D_Cubism.jar";

    @TestFactory
    Stream<DynamicTest> everyReviewedArtifactMatchesAllProtectedExportChooserSelectors() {
        final Path root = resolveArchiveRoot();
        assumeTrue(root != null, NO_ARCHIVE_MESSAGE);
        final List<HostArtifactDigest> artifacts = ReviewedHostArtifacts.all();
        assertTrue(!artifacts.isEmpty(), "expected reviewed Cubism artifacts");
        final StaticSelectorVerifier verifier = new StaticSelectorVerifier();
        return artifacts.stream().map(artifact -> {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            return DynamicTest.dynamicTest(version, () -> verifyVersion(verifier, root, version, artifact));
        });
    }

    private static void verifyVersion(
            final StaticSelectorVerifier verifier,
            final Path root,
            final String version,
            final HostArtifactDigest expectedArtifact)
            throws Exception {
        final Path jar = root.resolve(version).resolve("Live2D_Cubism.jar");
        assertTrue(Files.isRegularFile(jar), "missing reviewed Cubism JAR for " + version + ": " + jar);
        final ProtectedExportChooserProfile profile =
                ProtectedExportChooserProfile.forArtifact(expectedArtifact).orElseThrow();
        assertEquals(version, profile.hostVersion());
        assertEquals(6, profile.selectors().size(), "expected 6 protected-export chooser selectors for " + version);
        final StructureVerificationReport report = verifier.verifyStructure(jar, profile.selectors());
        assertEquals(expectedArtifact, report.artifact(), "artifact digest mismatch for " + version);
        final List<String> failures = report.results().stream()
                .filter(result -> result.status() != StaticVerificationStatus.VERIFIED_STATIC)
                .map(StaticSelectorResult::toString)
                .toList();
        assertTrue(report.allVerified(), version + " protected-export chooser selector failures: " + failures);
    }

    private static Path resolveArchiveRoot() {
        for (final String candidate : new String[] {
            System.getProperty("turboism.cubismRefRoot", ""),
            System.getProperty("turboism.cubismRef", ""),
            System.getenv("TURBOISM_CUBISM_REF_ROOT"),
            System.getenv("TURBOISM_CUBISM_REF")
        }) {
            if (candidate != null && !candidate.isBlank()) {
                final Path path = Path.of(candidate);
                if (Files.isDirectory(path)) {
                    return path;
                }
            }
        }
        return null;
    }
}
