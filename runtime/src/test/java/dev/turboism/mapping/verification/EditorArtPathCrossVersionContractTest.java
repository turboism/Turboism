package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathAuthoringSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorArtPathSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterInterpolationSelectorContract;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Exact-version authorization guard for the Cubism 5.0+ ArtPath read/write slice. */
final class EditorArtPathCrossVersionContractTest {

    private static final List<VersionCase> SUPPORTED_VERSIONS = List.of(
            new VersionCase(
                    "5.0.00",
                    ReviewedHostArtifacts.CUBISM_5_0_00,
                    "build/generated/verification/cubism-5.0.00-editor-model.json"),
            new VersionCase(
                    "5.0.06",
                    ReviewedHostArtifacts.CUBISM_5_0_06,
                    "build/generated/verification/cubism-5.0.06-editor-model.json"),
            new VersionCase(
                    "5.1.00",
                    ReviewedHostArtifacts.CUBISM_5_1_00,
                    "build/generated/verification/cubism-5.1.00-editor-model.json"),
            new VersionCase(
                    "5.1.03",
                    ReviewedHostArtifacts.CUBISM_5_1_03,
                    "build/generated/verification/cubism-5.1.03-editor-model.json"),
            new VersionCase(
                    "5.2.00",
                    ReviewedHostArtifacts.CUBISM_5_2_00,
                    "build/generated/verification/cubism-5.2.00-editor-model.json"),
            new VersionCase(
                    "5.2.03",
                    ReviewedHostArtifacts.CUBISM_5_2_03,
                    "build/generated/verification/cubism-5.2.03-editor-model.json"),
            new VersionCase(
                    "5.3.00",
                    ReviewedHostArtifacts.CUBISM_5_3_00,
                    "build/generated/verification/cubism-5.3.00-editor-model.json"),
            new VersionCase(
                    "5.3.05",
                    ReviewedHostArtifacts.CUBISM_5_3_05,
                    "build/generated/verification/cubism-5.3.05-editor-model.json"));

    @Test
    void eachCubism50PlusManifestRequiresTheCompleteArtPathContract() {
        for (VersionCase version : SUPPORTED_VERSIONS) {
            final PinnedVerifiedResolverWorkflow.Manifest manifest =
                    EditorModelVerificationManifest.forArtifact(version.artifact());

            assertTrue(
                    manifest.capabilityIds().contains(EditorArtPathSelectorContract.CAPABILITY_ID),
                    version.version() + " must admit the exact ArtPath capability");
            assertTrue(
                    manifest.capabilityIds().contains(EditorArtPathAuthoringSelectorContract.CAPABILITY_ID),
                    version.version() + " must admit the ArtPath authoring capability");
            assertTrue(
                    manifest.capabilityIds()
                            .contains(EditorParameterBindingWriteSelectorContract.ART_PATH_CAPABILITY_ID),
                    version.version() + " must admit the ArtPath parameter-bindings capability");
            assertTrue(
                    manifest.capabilityIds()
                            .contains(EditorParameterInterpolationSelectorContract.ART_PATH_CAPABILITY_ID),
                    version.version() + " must admit the ArtPath parameter-interpolation capability");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorArtPathSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath selector alias");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath authoring selector alias");
            assertTrue(
                    manifest.requiredAliases()
                            .containsAll(EditorParameterInterpolationSelectorContract.ART_PATH_REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath interpolation selector alias");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorArtPathBrushCatalogSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath brush catalog selector alias");
            assertTrue(
                    manifest.requiredAliases()
                            .containsAll(EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES),
                    version.version() + " must require every ArtPath brush detail-read selector alias");
            assertTrue(
                    manifest.requiredAliases()
                            .containsAll(EditorArtPathBrushCatalogSelectorContract.WRITE_REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath brush write selector alias");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorArtPathAuthoringReadSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath authoring read selector alias");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorArtPathKeyformSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath keyform write selector alias");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES),
                    version.version() + " must require every ArtPath keyform color write selector alias");
        }
    }

    @Test
    void eachCommittedCubism50PlusRecordContainsTheCompleteArtPathContract() throws Exception {
        for (VersionCase version : SUPPORTED_VERSIONS) {
            final Path path = projectRoot().resolve(version.recordPath());
            final StaticVerificationRecord record =
                    new StaticVerificationRecordLoader().load(path).record();
            final Set<String> aliases = new HashSet<>();
            for (StaticSelector selector : record.selectors()) {
                aliases.add(selector.alias());
            }

            assertEquals(version.version(), record.cubismVersion());
            assertEquals(version.artifact().sha256(), record.artifact().sha256());
            assertTrue(
                    record.capabilityIds().contains(EditorArtPathSelectorContract.CAPABILITY_ID),
                    path + " must declare the ArtPath capability");
            assertTrue(
                    record.capabilityIds().contains(EditorArtPathAuthoringSelectorContract.CAPABILITY_ID),
                    path + " must declare the ArtPath authoring capability");
            assertTrue(
                    record.capabilityIds().contains(EditorParameterBindingWriteSelectorContract.ART_PATH_CAPABILITY_ID),
                    path + " must declare the ArtPath parameter-bindings capability");
            assertTrue(
                    record.capabilityIds()
                            .contains(EditorParameterInterpolationSelectorContract.ART_PATH_CAPABILITY_ID),
                    path + " must declare the ArtPath parameter-interpolation capability");
            assertTrue(
                    aliases.containsAll(EditorArtPathSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathAuthoringSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath authoring selector alias");
            assertTrue(
                    aliases.containsAll(EditorParameterInterpolationSelectorContract.ART_PATH_REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath interpolation selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathBrushCatalogSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath brush catalog selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES),
                    path + " must contain every exact ArtPath brush detail-read selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathBrushCatalogSelectorContract.WRITE_REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath brush write selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathAuthoringReadSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath authoring read selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathKeyformSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath keyform write selector alias");
            assertTrue(
                    aliases.containsAll(EditorArtPathKeyformSelectorContract.COLOR_REQUIRED_ALIASES),
                    path + " must contain every exact ArtPath keyform color write selector alias");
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

    private record VersionCase(String version, HostArtifactDigest artifact, String recordPath) {}
}
