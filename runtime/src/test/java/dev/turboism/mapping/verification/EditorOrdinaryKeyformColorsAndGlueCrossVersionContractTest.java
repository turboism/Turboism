package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.selector.EditorArtMeshKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorWarpAuthoringSelectorContract;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Verifies that all 21 reviewed Cubism Editor versions (5.0.00 through 5.3.05; ArtPath 5.1.00+)
 * admit the additive ordinary keyform color selector contracts and the Glue keyform selector contract.
 */
final class EditorOrdinaryKeyformColorsAndGlueCrossVersionContractTest {

    private static final List<String> ALL_21_VERSIONS = List.of(
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04",
            "5.3.05");

    @Test
    void everyReviewedVersionRecordContainsAllOrdinaryColorAndGlueKeyformSelectors() throws Exception {
        final Path root = projectRoot();
        for (final String version : ALL_21_VERSIONS) {
            final Path path = root.resolve("build/generated/verification/cubism-" + version + "-editor-model.json");
            assertTrue(Files.isRegularFile(path), "missing materialized verification record: " + path);
            final StaticVerificationRecord record =
                    new StaticVerificationRecordLoader().load(path).record();
            assertEquals(version, record.cubismVersion());

            final Set<String> aliases = new HashSet<>();
            for (final StaticSelector selector : record.selectors()) {
                aliases.add(selector.alias());
            }

            assertTrue(
                    aliases.containsAll(EditorArtMeshKeyformSelectorContract.COLOR_REQUIRED_ALIASES),
                    version + " missing ArtMesh color aliases");
            assertTrue(
                    aliases.containsAll(EditorWarpAuthoringSelectorContract.COLOR_WRITE_ALIASES),
                    version + " missing Warp color aliases");
            assertTrue(
                    aliases.containsAll(EditorRotationAuthoringSelectorContract.COLOR_WRITE_ALIASES),
                    version + " missing Rotation color aliases");
            assertTrue(
                    record.capabilityIds().contains(EditorGlueKeyformSelectorContract.CAPABILITY_ID),
                    version + " missing Glue keyform capability");
            assertTrue(
                    aliases.containsAll(EditorGlueKeyformSelectorContract.REQUIRED_ALIASES),
                    version + " missing Glue keyform aliases");

            if (!version.startsWith("5.0.")) {
                assertTrue(
                        aliases.containsAll(EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES),
                        version + " missing ArtPath color aliases");
            }
        }
    }

    private static Path projectRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        if (current == null) throw new IllegalStateException("project root is unavailable");
        return current;
    }
}
