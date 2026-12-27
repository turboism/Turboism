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
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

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
    void compiledOptimizationClassesMatchSidecarMemberBindings() throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final Path targetClassesDir =
                projectRoot.resolve("runtime/src/main/resources/dev/turboism/adapter/cubism/target-classes");
        final Path memberBindingsPath =
                projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");
        final Path classesRoot = Path.of(dev.turboism.adapter.cubism.optimization.TargetClassTable.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        assertTrue(Files.isDirectory(classesRoot), "Expected compiled runtime classes directory: " + classesRoot);

        final OptimizationSidecarCallSiteAuditor.AuditResult audit =
                OptimizationSidecarCallSiteAuditor.auditCompiledClasses(
                        classesRoot, memberBindingsPath, targetClassesDir);
        assertTrue(audit.classesScanned() > 0, "Expected compiled optimization classes to be scanned");
        assertTrue(audit.callSitesChecked() > 0, "Expected optimization call sites to be audited");
        assertTrue(audit.isSuccess(), audit.formatFailureSummary());
    }

    @Test
    void offlineGateRejectsMissingDescriptorOnMemberBinding(@TempDir final Path tempDir) throws Exception {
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
                      "ownerClass": "com/live2d/sample/Foo",
                      "sampleMethod": "a"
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
                      "sampleMethod": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected missing descriptor on kind='member' binding to fail");
        assertTrue(
                result.formatFailureSummary().contains("missing required descriptor for member binding"),
                result.formatFailureSummary());
    }

    @Test
    void offlineGateRejectsMemberKindAndDescriptorMismatch(@TempDir final Path tempDir) throws Exception {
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
                      "ownerClass": "com/live2d/sample/Foo",
                      "badMethodDesc": "a",
                      "badFieldDesc": "b",
                      "voidField": "c"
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
                      "badMethodDesc": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method",
                        "descriptor": "I"
                      },
                      "badFieldDesc": {
                        "owner": "@value:ownerClass",
                        "memberKind": "field",
                        "descriptor": "()V"
                      },
                      "voidField": {
                        "owner": "@value:ownerClass",
                        "memberKind": "field",
                        "descriptor": "V"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected memberKind/descriptor mismatches to fail");
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains("values.badMethodDesc") && summary.contains("memberKind/descriptor mismatch"),
                summary);
        assertTrue(
                summary.contains("values.badFieldDesc") && summary.contains("memberKind/descriptor mismatch"), summary);
        assertTrue(summary.contains("values.voidField") && summary.contains("memberKind/descriptor mismatch"), summary);
    }

    @Test
    void offlineGateRejectsKeyNameAndMemberKindContradiction(@TempDir final Path tempDir) throws Exception {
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
                      "ownerClass": "com/live2d/sample/Foo",
                      "fieldRenderersH": "h",
                      "updateMethod": "u"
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
                      "fieldRenderersH": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "updateMethod": {
                        "owner": "@value:ownerClass",
                        "memberKind": "field",
                        "descriptor": "I"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected key-name/memberKind contradictions to fail");
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains("values.fieldRenderersH") && summary.contains("key-name/memberKind contradiction"),
                summary);
        assertTrue(
                summary.contains("values.updateMethod") && summary.contains("key-name/memberKind contradiction"),
                summary);
    }

    @Test
    void callSiteAuditorRejectsMismatchedMemberKindAndDescriptor(@TempDir final Path tempDir) throws Exception {
        final Path sidecar = tempDir.resolve("sidecar.json");
        Files.writeString(sidecar, """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "tables": {
                    "optimization-sample-host-names.json": {
                      "fieldRenderersH": {
                        "owner": "com/live2d/sample/RenderSystem",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "renderMethod": {
                        "owner": "com/live2d/sample/RenderSystem",
                        "memberKind": "method",
                        "descriptor": "(I)V"
                      }
                    }
                  }
                }
                """);

        final String hostNamesInternal = "dev/turboism/adapter/cubism/optimization/OptimizationSampleHostNames";
        final ClassWriter hostNamesWriter = new ClassWriter(0);
        hostNamesWriter.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, hostNamesInternal, null, "java/lang/Object", null);
        hostNamesWriter
                .visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "FIELD_RENDERERS_H",
                        "Ljava/lang/String;",
                        null,
                        null)
                .visitEnd();
        hostNamesWriter
                .visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "RENDER_METHOD",
                        "Ljava/lang/String;",
                        null,
                        null)
                .visitEnd();
        final MethodVisitor clinit = hostNamesWriter.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        clinit.visitLdcInsn("optimization-sample-host-names");
        clinit.visitLdcInsn("fieldRenderersH");
        clinit.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/optimization/TargetClassTable",
                "baselineValue",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, hostNamesInternal, "FIELD_RENDERERS_H", "Ljava/lang/String;");
        clinit.visitLdcInsn("optimization-sample-host-names");
        clinit.visitLdcInsn("renderMethod");
        clinit.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/optimization/TargetClassTable",
                "baselineValue",
                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                false);
        clinit.visitFieldInsn(Opcodes.PUTSTATIC, hostNamesInternal, "RENDER_METHOD", "Ljava/lang/String;");
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(2, 0);
        clinit.visitEnd();
        hostNamesWriter.visitEnd();

        final String consumerInternal = "dev/turboism/adapter/cubism/optimization/SampleTransformer";
        final ClassWriter consumerWriter = new ClassWriter(0);
        consumerWriter.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, consumerInternal, null, "java/lang/Object", null);
        final MethodVisitor emit = consumerWriter.visitMethod(
                Opcodes.ACC_STATIC, "emit", "(Lorg/objectweb/asm/MethodVisitor;)V", null, null);
        emit.visitCode();
        // Mismatch 1: emits visitFieldInsn with FIELD_RENDERERS_H, but sidecar declares method ()V
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        emit.visitLdcInsn("com/live2d/sample/RenderSystem");
        emit.visitFieldInsn(Opcodes.GETSTATIC, hostNamesInternal, "FIELD_RENDERERS_H", "Ljava/lang/String;");
        emit.visitLdcInsn("Lcom/live2d/type/CArrayList;");
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        // Mismatch 2: emits visitMethodInsn with RENDER_METHOD and ()V, but sidecar declares (I)V
        emit.visitVarInsn(Opcodes.ALOAD, 0);
        emit.visitIntInsn(Opcodes.SIPUSH, Opcodes.INVOKEVIRTUAL);
        emit.visitLdcInsn("com/live2d/sample/RenderSystem");
        emit.visitFieldInsn(Opcodes.GETSTATIC, hostNamesInternal, "RENDER_METHOD", "Ljava/lang/String;");
        emit.visitLdcInsn("()V");
        emit.visitInsn(Opcodes.ICONST_0);
        emit.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitMethodInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V",
                false);
        emit.visitInsn(Opcodes.RETURN);
        emit.visitMaxs(6, 1);
        emit.visitEnd();
        consumerWriter.visitEnd();

        final OptimizationSidecarCallSiteAuditor.AuditResult result =
                OptimizationSidecarCallSiteAuditor.auditClassBytes(
                        Map.of(
                                hostNamesInternal, hostNamesWriter.toByteArray(),
                                consumerInternal, consumerWriter.toByteArray()),
                        sidecar,
                        null);
        assertFalse(result.isSuccess(), "Expected call-site cross-consistency mismatches to be detected");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("optimization-sample-host-names.json#fieldRenderersH"), summary);
        assertTrue(summary.contains("call site uses constant as 'field'"), summary);
        assertTrue(summary.contains("optimization-sample-host-names.json#renderMethod"), summary);
        assertTrue(summary.contains("call site passes descriptor '()V'"), summary);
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
