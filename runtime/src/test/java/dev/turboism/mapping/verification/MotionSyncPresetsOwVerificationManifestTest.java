package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticSelectorResult;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.contract.StaticVerificationReport;
import dev.turboism.mapping.verification.contract.StaticVerificationStatus;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class MotionSyncPresetsOwVerificationManifestTest {

    private static final Path ROOT = locateRepositoryRoot();

    @Test
    void all21GeneratedRecordsMatchManifestAndVerifyAgainstReviewedJars() throws Exception {
        final Path generatedDir = ROOT.resolve("build/generated/verification");
        final List<Path> records;
        try (Stream<Path> files = Files.list(generatedDir)) {
            records = files.filter(p -> p.getFileName().toString().endsWith("-motionsync-presets-ow.json"))
                    .sorted()
                    .toList();
        }
        assertEquals(
                ReviewedHostArtifacts.reviewedCubismVersions().size(),
                records.size(),
                "Expected generated motionsync-presets-ow verification records for every reviewed release");

        final Path cubismRef = resolveCubismRefDir();
        final StaticSelectorVerifier verifier = new StaticSelectorVerifier();
        final StaticVerificationRecordLoader loader = new StaticVerificationRecordLoader();
        int jarsVerified = 0;

        for (final Path recordPath : records) {
            final StaticVerificationRecord record = loader.load(recordPath).record();
            final HostArtifactDigest digest = new HostArtifactDigest(
                    record.artifact().size(), record.artifact().sha256());
            final PinnedVerifiedResolverWorkflow.Manifest manifest =
                    MotionSyncPresetsOwVerificationManifest.forArtifact(digest);

            assertEquals(record.verificationId(), manifest.verificationId());
            assertEquals(record.cubismVersion(), manifest.cubismVersion());
            assertEquals(record.profileId(), manifest.profileId());
            assertEquals(record.adapterSliceId(), manifest.adapterSliceId());
            assertEquals(MotionSyncPresetsOwVerificationManifest.CAPABILITY_IDS, Set.copyOf(record.capabilityIds()));

            final Set<String> aliases =
                    record.selectors().stream().map(StaticSelector::alias).collect(Collectors.toSet());
            assertEquals(manifest.requiredAliases(), aliases, "Alias mismatch for " + record.cubismVersion());

            if (cubismRef != null) {
                final Path jar = cubismRef.resolve(record.cubismVersion()).resolve("Live2D_Cubism.jar");
                if (Files.isRegularFile(jar)) {
                    final StaticVerificationReport report = verifier.verify(jar, record.artifact(), record.selectors());
                    assertTrue(report.artifactMatched(), "Artifact fingerprint mismatch for " + record.cubismVersion());
                    for (final StaticSelectorResult result : report.results()) {
                        assertEquals(
                                StaticVerificationStatus.VERIFIED_STATIC,
                                result.status(),
                                () -> "Selector "
                                        + result.alias()
                                        + " failed on "
                                        + record.cubismVersion()
                                        + ": "
                                        + result);
                    }
                    jarsVerified++;
                }
            }
        }

        if (cubismRef != null) {
            assertEquals(
                    ReviewedHostArtifacts.reviewedCubismVersions().size(),
                    jarsVerified,
                    "Expected all reviewed Cubism JARs to be verified");
        }
    }

    private static Path resolveCubismRefDir() {
        final String env = System.getenv("TURBOISM_CUBISM_REF");
        if (env != null && !env.isBlank()) {
            final Path path = Path.of(env);
            if (Files.isDirectory(path)) {
                return path;
            }
        }
        return null;
    }

    private static Path locateRepositoryRoot() {
        Path current = Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IllegalStateException("Cannot locate repository root");
        }
        return current;
    }
}
