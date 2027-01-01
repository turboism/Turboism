package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.selector.EditorGlueAuthoringReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorGlueWeightsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterBindingWriteSelectorContract;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Exact-version authorization guard for the public Glue read/write MCP slice. */
final class EditorGlueCrossVersionContractTest {

    private static final List<VersionCase> VERSIONS = List.of(
            new VersionCase(
                    "5.2.03",
                    ReviewedHostArtifacts.CUBISM_5_2_03,
                    "build/generated/verification/cubism-5.2.03-editor-model.json"),
            new VersionCase(
                    "5.3.02",
                    ReviewedHostArtifacts.CUBISM_5_3_02,
                    "build/generated/verification/cubism-5.3.02-editor-model.json"),
            new VersionCase(
                    "5.3.03",
                    ReviewedHostArtifacts.CUBISM_5_3_03,
                    "build/generated/verification/cubism-5.3.03-editor-model.json"));

    @Test
    void eachExactVersionManifestRequiresTheCompleteGlueWriterContract() {
        for (VersionCase version : VERSIONS) {
            final PinnedVerifiedResolverWorkflow.Manifest manifest =
                    EditorModelVerificationManifest.forArtifact(version.artifact());

            assertTrue(
                    manifest.capabilityIds().contains(EditorGlueInspectorSelectorContract.CAPABILITY_ID),
                    version.version() + " must admit the exact Glue writer capability");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorGlueInspectorSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every Glue selector alias");
            assertTrue(
                    manifest.capabilityIds().contains(EditorGlueWeightsSelectorContract.CAPABILITY_ID),
                    version.version() + " must admit the exact Glue weights capability");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorGlueWeightsSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every Glue weights selector alias");
            assertTrue(
                    manifest.requiredAliases().containsAll(EditorGlueAuthoringReadSelectorContract.REQUIRED_ALIASES),
                    version.version() + " must require every Glue authoring read selector alias");
            assertTrue(
                    manifest.capabilityIds().contains(EditorParameterBindingWriteSelectorContract.GLUE_CAPABILITY_ID),
                    version.version() + " must admit the exact Glue parameter-binding write capability");
        }
    }

    @Test
    void eachCommittedExactVersionRecordContainsTheCompleteGlueWriterContract() throws Exception {
        for (VersionCase version : VERSIONS) {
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
                    record.capabilityIds().contains(EditorGlueInspectorSelectorContract.CAPABILITY_ID),
                    path + " must declare the Glue writer capability");
            assertTrue(
                    aliases.containsAll(EditorGlueInspectorSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact Glue selector alias");
            assertTrue(
                    record.capabilityIds().contains(EditorGlueWeightsSelectorContract.CAPABILITY_ID),
                    path + " must declare the Glue weights capability");
            assertTrue(
                    aliases.containsAll(EditorGlueWeightsSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact Glue weights selector alias");
            assertTrue(
                    aliases.containsAll(EditorGlueAuthoringReadSelectorContract.REQUIRED_ALIASES),
                    path + " must contain every exact Glue authoring read selector alias");
            assertTrue(
                    record.capabilityIds().contains(EditorParameterBindingWriteSelectorContract.GLUE_CAPABILITY_ID),
                    path + " must declare the Glue parameter-binding write capability");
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
