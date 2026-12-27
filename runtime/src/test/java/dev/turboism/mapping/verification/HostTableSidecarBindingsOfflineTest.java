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
import org.junit.jupiter.api.io.TempDir;

/**
 * Default offline integrity gate that verifies every real host mapping table
 * ({@code host-symbols.json} and all {@code target-classes/*.json}) against
 * {@code host-class-catalog.json}, {@code compatibility/cubism/reviewed-releases.json},
 * and {@code scripts/verification-sources/host-table-member-bindings.json} without requiring
 * local Cubism Editor JARs.
 */
final class HostTableSidecarBindingsOfflineTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void everyRealHostTableHasCompleteAndResolvableSidecarBindingsAcrossAllReviewedVersions() throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final Path reviewedReleasesPath = projectRoot.resolve("compatibility/cubism/reviewed-releases.json");
        assertTrue(Files.isRegularFile(reviewedReleasesPath), "Missing reviewed releases: " + reviewedReleasesPath);

        final List<String> reviewedVersions = readReviewedVersions(reviewedReleasesPath);
        assertFalse(reviewedVersions.isEmpty(), "Expected reviewed Cubism versions in " + reviewedReleasesPath);
        final List<String> artifactVersions = ReviewedHostArtifacts.all().stream()
                .map(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow())
                .toList();
        assertEquals(artifactVersions, reviewedVersions, "reviewed-releases.json must match ReviewedHostArtifacts");

        final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
        final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
        final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
        final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
        final Path memberBindingsPath =
                projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");
        final Path descriptorBaselinePath =
                projectRoot.resolve("scripts/verification-sources/host-table-descriptor-coverage-baseline.json");
        assertTrue(Files.isRegularFile(catalogPath), "Missing catalog: " + catalogPath);
        assertTrue(Files.isRegularFile(hostSymbolsPath), "Missing host symbols: " + hostSymbolsPath);
        assertTrue(Files.isRegularFile(memberBindingsPath), "Missing member bindings sidecar: " + memberBindingsPath);
        assertTrue(
                Files.isRegularFile(descriptorBaselinePath),
                "Missing descriptor coverage baseline: " + descriptorBaselinePath);

        final List<Path> targetClassTables;
        try (Stream<Path> stream = Files.list(targetClassesDir)) {
            targetClassTables = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        assertFalse(targetClassTables.isEmpty(), "Expected target-classes JSON tables under " + targetClassesDir);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                reviewedVersions, catalogPath, hostSymbolsPath, targetClassTables, memberBindingsPath);
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(reviewedVersions.size(), result.versionsChecked());
        assertEquals(targetClassTables.size() + 1, result.tablesChecked());

        final HostTableJarVerifier.DescriptorBaselineCheckResult baselineResult =
                HostTableJarVerifier.verifyDescriptorBaseline(result, descriptorBaselinePath);
        assertTrue(baselineResult.isSuccess(), baselineResult.formatFailureSummary());

        final Path hostBindingsDir = resourcesRoot.resolve("mapping/host-bindings");
        assertTrue(Files.isDirectory(hostBindingsDir), "Missing host-bindings directory: " + hostBindingsDir);
        final List<Path> bindingTables;
        try (Stream<Path> stream = Files.list(hostBindingsDir)) {
            bindingTables = stream.filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        assertFalse(bindingTables.isEmpty(), "Expected host-bindings JSON tables under " + hostBindingsDir);
        final HostTableJarVerifier.VerificationResult bindingsResult =
                HostTableJarVerifier.verifyHostBindingTablesOffline(
                        reviewedVersions,
                        bindingTables,
                        catalogPath,
                        hostSymbolsPath,
                        targetClassTables,
                        memberBindingsPath);
        assertTrue(bindingsResult.isSuccess(), bindingsResult.formatFailureSummary());
    }

    @Test
    void offlineGateRejectsNonBooleanLiteralMemberBinding(@TempDir final Path tempDir) throws Exception {
        final Path catalog = tempDir.resolve("host-class-catalog.json");
        final Path table = tempDir.resolve("sample.json");
        final Path sidecar = tempDir.resolve("sidecar.json");
        Files.writeString(catalog, """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        Files.writeString(table, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "leakedHostMethod": "getDrawableViews"
                    }
                  }
                }
                """);
        Files.writeString(sidecar, """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "sample.json": {
                      "leakedHostMethod": {
                        "kind": "literal"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected non-boolean *Method literal binding to be rejected");
        assertTrue(result.formatFailureSummary().contains("forbidden literal binding"), result.formatFailureSummary());
    }

    @Test
    void offlineGateRejectsMalformedClassIdentityContractAndStaleCatalogContract(@TempDir final Path tempDir)
            throws Exception {
        final Path catalog = tempDir.resolve("host-class-catalog.json");
        final Path table = tempDir.resolve("sample.json");
        final Path sidecar = tempDir.resolve("sidecar.json");
        Files.writeString(catalog, """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {}
                }
                """);
        Files.writeString(table, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "sampleClass": "com/live2d/sample/Foo"
                    }
                  }
                }
                """);
        Files.writeString(sidecar, """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "nonexistent.symbol": {
                      "expectedSuperName": "java/lang/Object"
                    }
                  },
                  "tables": {
                    "sample.json": {
                      "sampleClass": {
                        "kind": "class",
                        "requiredConstructors": ["not-a-descriptor"],
                        "requiredMembers": [
                          {
                            "memberKind": "invalid",
                            "name": "a"
                          }
                        ]
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected malformed class identity contract and stale catalog entry to fail");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("stale sidecar catalog contract"), summary);
        assertTrue(summary.contains("requiredConstructors entry must be a (<args>)V descriptor"), summary);
        assertTrue(summary.contains("requiredMembers memberKind must be 'field' or 'method'"), summary);
    }

    @Test
    void offlineGateRejectsBareKindClassAndWeakBoilerplateIdentityContracts(@TempDir final Path tempDir)
            throws Exception {
        final Path catalog = tempDir.resolve("host-class-catalog.json");
        final Path table = tempDir.resolve("sample.json");
        final Path sidecar = tempDir.resolve("sidecar.json");
        Files.writeString(catalog, """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "sample.obj": "com/live2d/sample/ObjOnly"
                  }
                }
                """);
        Files.writeString(table, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "bareClass": "com/live2d/sample/Bare",
                      "enumOnly": "com/live2d/sample/EnumOnly"
                    }
                  }
                }
                """);
        Files.writeString(sidecar, """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "sample.obj": {
                      "expectedSuperName": "java/lang/Object"
                    }
                  },
                  "tables": {
                    "sample.json": {
                      "bareClass": { "kind": "class" },
                      "enumOnly": {
                        "kind": "class",
                        "expectedSuperName": "java/lang/Enum",
                        "requiredMembers": [
                          { "memberKind": "method", "name": "values" }
                        ]
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected bare kind='class' and weak boilerplate identity contracts to fail");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("weak sidecar catalog ClassIdentityContract"), summary);
        assertTrue(summary.contains("missing or empty sidecar table ClassIdentityContract for kind='class'"), summary);
        assertTrue(summary.contains("weak sidecar table ClassIdentityContract for kind='class'"), summary);
    }

    private static List<String> readReviewedVersions(final Path reviewedReleasesPath) throws Exception {
        final JsonNode root = MAPPER.readTree(reviewedReleasesPath.toFile());
        final JsonNode releases = root.path("releases");
        assertTrue(releases.isArray(), "Expected 'releases' array in " + reviewedReleasesPath);
        final List<String> versions = new ArrayList<>(releases.size());
        for (JsonNode entry : releases) {
            final JsonNode versionNode = entry.get("version");
            assertTrue(
                    versionNode != null
                            && versionNode.isTextual()
                            && !versionNode.asText().isBlank(),
                    "Expected non-blank 'version' in " + reviewedReleasesPath);
            final JsonNode companions = entry.get("companionArtifacts");
            assertTrue(
                    companions != null && companions.isArray() && !companions.isEmpty(),
                    "Expected non-empty 'companionArtifacts' for " + versionNode.asText() + " in "
                            + reviewedReleasesPath);
            versions.add(versionNode.asText());
        }
        return List.copyOf(versions);
    }
}
