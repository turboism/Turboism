package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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

    @Test
    void offlineGateRejectsMemberBindingMissingDescriptor(@TempDir final Path tempDir) throws Exception {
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
                      "sampleAction": "a"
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
                      "sampleAction": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected member binding omitting descriptor to be rejected");
        assertTrue(
                result.formatFailureSummary().contains("missing required JVM descriptor"),
                result.formatFailureSummary());
    }

    @Test
    void offlineGateRejectsMemberKindDescriptorConflict(@TempDir final Path tempDir) throws Exception {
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
                      "badFieldDesc": "b"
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
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected memberKind/descriptor conflicts to be rejected");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("memberKind 'method' requires descriptor starting with '('"), summary);
        assertTrue(summary.contains("memberKind 'field' must not start with '('"), summary);
    }

    @Test
    void offlineGateRejectsKeyNameMemberKindContradiction(@TempDir final Path tempDir) throws Exception {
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
                      "renderersField": "a",
                      "drawMethod": "b"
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
                      "renderersField": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "drawMethod": {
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
        assertFalse(result.isSuccess(), "Expected key-name/memberKind contradictions to be rejected");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("key 'renderersField' implies field but memberKind is 'method'"), summary);
        assertTrue(summary.contains("key 'drawMethod' implies method but memberKind is 'field'"), summary);
    }

    @Test
    void offlineGateValidatesAdditionalDescriptorsAndAdditionalMemberKinds(@TempDir final Path tempDir)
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
                      "ownerClass": "com/live2d/sample/Foo",
                      "badExtraDesc": "a",
                      "badExtraKind": "b",
                      "mismatchedExtraDesc": "c"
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
                      "badExtraDesc": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method",
                        "descriptor": "()V",
                        "additionalDescriptors": ["(INVALID"]
                      },
                      "badExtraKind": {
                        "owner": "@value:ownerClass",
                        "memberKind": "field",
                        "descriptor": "I",
                        "additionalMemberKinds": ["constructor"]
                      },
                      "mismatchedExtraDesc": {
                        "owner": "@value:ownerClass",
                        "memberKind": "method",
                        "descriptor": "()V",
                        "additionalDescriptors": ["I"]
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected invalid additionalDescriptors/additionalMemberKinds to be rejected");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("invalid JVM method descriptor in additionalDescriptors '(INVALID'"), summary);
        assertTrue(summary.contains("invalid additionalMemberKinds entry 'constructor'"), summary);
        assertTrue(summary.contains("additionalDescriptors/memberKind mismatch: field descriptor 'I'"), summary);
    }

    @Test
    void everyCompiledOptimizationCallSiteMatchesSidecarBinding() throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> reviewedVersions =
                readReviewedVersions(projectRoot.resolve("compatibility/cubism/reviewed-releases.json"));
        final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
        final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
        final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
        final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
        final Path memberBindingsPath =
                projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");

        final Path classesRoot = Path.of(OptimizationCommonHostNames.class
                        .getProtectionDomain()
                        .getCodeSource()
                        .getLocation()
                        .toURI())
                .resolve("dev/turboism/adapter/cubism/optimization");
        assertTrue(Files.isDirectory(classesRoot), "Missing compiled optimization classes under " + classesRoot);

        final OptimizationSidecarCallSiteAuditor.AuditResult audit = OptimizationSidecarCallSiteAuditor.audit(
                classesRoot, reviewedVersions, catalogPath, hostSymbolsPath, targetClassesDir, memberBindingsPath);
        assertTrue(audit.classesScanned() > 0, "Expected compiled optimization classes to be scanned");
        assertTrue(audit.callSitesChecked() > 0, "Expected optimization call sites to be checked");
        assertTrue(audit.isSuccess(), audit.formatFailureSummary());
    }

    @Test
    void callSiteAuditorRejectsSyntheticMismatchedCallSite(@TempDir final Path tempDir) throws Exception {
        final Path projectRoot = EditorSelectorContractTestPaths.projectRoot();
        final List<String> reviewedVersions =
                readReviewedVersions(projectRoot.resolve("compatibility/cubism/reviewed-releases.json"));
        final Path resourcesRoot = projectRoot.resolve("runtime/src/main/resources/dev/turboism");
        final Path catalogPath = resourcesRoot.resolve("mapping/host-class-catalog.json");
        final Path hostSymbolsPath = resourcesRoot.resolve("mapping/host-symbols.json");
        final Path targetClassesDir = resourcesRoot.resolve("adapter/cubism/target-classes");
        final Path memberBindingsPath =
                projectRoot.resolve("scripts/verification-sources/host-table-member-bindings.json");

        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_FINAL, "dev/turboism/synthetic/BadCallSite", null, "java/lang/Object", null);
        final MethodVisitor mv = cw.visitMethod(
                Opcodes.ACC_STATIC, "emitBadFieldRead", "(Lorg/objectweb/asm/MethodVisitor;)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitIntInsn(Opcodes.SIPUSH, Opcodes.GETFIELD);
        mv.visitLdcInsn("com/live2d/graphics3d/type/GMatrix44");
        mv.visitFieldInsn(
                Opcodes.GETSTATIC,
                "dev/turboism/adapter/cubism/optimization/OptimizationRenderHostNames",
                "RENDER_METHOD",
                "Ljava/lang/String;");
        mv.visitLdcInsn("I");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                "org/objectweb/asm/MethodVisitor",
                "visitFieldInsn",
                "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        cw.visitEnd();

        final Path syntheticClass = tempDir.resolve("dev/turboism/synthetic/BadCallSite.class");
        Files.createDirectories(syntheticClass.getParent());
        Files.write(syntheticClass, cw.toByteArray());

        final OptimizationSidecarCallSiteAuditor.AuditResult audit = OptimizationSidecarCallSiteAuditor.audit(
                tempDir, reviewedVersions, catalogPath, hostSymbolsPath, targetClassesDir, memberBindingsPath);
        assertFalse(audit.isSuccess(), "Expected synthetic mismatched field/method call site to fail audit");
        final String summary = audit.formatFailureSummary();
        assertTrue(summary.contains("optimization-render-host-names.json#renderMethod"), summary);
        assertTrue(summary.contains("call site accesses field"), summary);
    }

    @Test
    void offlineGateRejectsRawObfuscatedSidecarOwnerAndBase(@TempDir final Path tempDir) throws Exception {
        final Path catalog = tempDir.resolve("host-class-catalog.json");
        final Path table = tempDir.resolve("sample.json");
        final Path sidecar = tempDir.resolve("sidecar.json");
        Files.writeString(catalog, """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "util.f.g": { "default": "com/live2d/util/f/g" }
                  }
                }
                """);
        Files.writeString(table, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/ui/SamplePanel"],
                  "values": {
                    "default": {
                      "canonicalMethod": "refresh",
                      "catalogMethod": "a",
                      "rawObfMethod": "a",
                      "rawObfSuffix": "$b"
                    }
                  }
                }
                """);
        Files.writeString(sidecar, """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "util.f.g": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "a", "descriptor": "()V" }
                      ]
                    }
                  },
                  "tables": {
                    "sample.json": {
                      "canonicalMethod": {
                        "owner": "com/live2d/cubism/ui/SamplePanel",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "catalogMethod": {
                        "owner": "@util.f.g",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "rawObfMethod": {
                        "owner": "com/live2d/util/f/g",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "rawObfSuffix": {
                        "kind": "class_suffix",
                        "base": "com/live2d/util/f/g"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, null, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected raw obfuscated sidecar owner/base to be rejected offline");
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains("values.rawObfMethod")
                        && summary.contains("raw obfuscated sidecar owner must reference a @catalog symbol"),
                summary);
        assertTrue(
                summary.contains("values.rawObfSuffix")
                        && summary.contains("raw obfuscated sidecar base must reference a @catalog symbol"),
                summary);
        assertFalse(summary.contains("values.canonicalMethod"), summary);
        assertFalse(summary.contains("values.catalogMethod"), summary);
    }

    @Test
    void offlineGateRejectsUnknownSymbolNestedCycleObfuscatedIndirectionAndWeakContractOwner(
            @TempDir final Path tempDir) throws Exception {
        final Path catalog = tempDir.resolve("host-class-catalog.json");
        final Path hostSymbols = tempDir.resolve("host-symbols.json");
        final Path table = tempDir.resolve("sample.json");
        final Path sidecar = tempDir.resolve("sidecar.json");
        Files.writeString(catalog, """
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cycle.a": { "default": "@cycle.b" },
                    "cycle.b": { "default": "@cycle.a" },
                    "weak.owner": { "default": "com/live2d/util/f/w" }
                  }
                }
                """);
        Files.writeString(hostSymbols, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "values": {
                    "default": {
                      "obfHostClass": "com/live2d/cubism/appCtrlImpl/a",
                      "canonicalHostClass": "com/live2d/cubism/CEAppCtrl"
                    }
                  }
                }
                """);
        Files.writeString(table, """
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/ui/SamplePanel"],
                  "values": {
                    "default": {
                      "obfOwnerVal": "com/live2d/cubism/appCtrlImpl/a",
                      "canonicalOwnerVal": "com/live2d/cubism/ui/SamplePanel",
                      "unknownSymMethod": "a",
                      "cyclicSymMethod": "b",
                      "obfViaValueMethod": "c",
                      "obfViaHostSymbolMethod": "d",
                      "weakContractMethod": "e",
                      "canonicalViaValueMethod": "refresh",
                      "canonicalViaHostSymbolMethod": "run"
                    }
                  }
                }
                """);
        Files.writeString(sidecar, """
                {
                  "format": "turboism.host-table-member-bindings/v1",
                  "schemaVersion": 1,
                  "catalog": {
                    "cycle.a": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "b", "descriptor": "()V" }
                      ]
                    },
                    "cycle.b": {
                      "expectedSuperName": "java/lang/Object",
                      "requiredMembers": [
                        { "memberKind": "method", "name": "b", "descriptor": "()V" }
                      ]
                    },
                    "weak.owner": {
                      "expectedSuperName": "java/lang/Object"
                    }
                  },
                  "tables": {
                    "host-symbols.json": {},
                    "sample.json": {
                      "unknownSymMethod": {
                        "owner": "@does.not.exist",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "cyclicSymMethod": {
                        "owner": "@cycle.a",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "obfViaValueMethod": {
                        "owner": "@value:obfOwnerVal",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "obfViaHostSymbolMethod": {
                        "owner": "@hostSymbol:obfHostClass",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "weakContractMethod": {
                        "owner": "@weak.owner",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "canonicalViaValueMethod": {
                        "owner": "@value:canonicalOwnerVal",
                        "memberKind": "method",
                        "descriptor": "()V"
                      },
                      "canonicalViaHostSymbolMethod": {
                        "owner": "@hostSymbol:canonicalHostClass",
                        "memberKind": "method",
                        "descriptor": "()V"
                      }
                    }
                  }
                }
                """);

        final HostTableJarVerifier.VerificationResult result = HostTableJarVerifier.verifySidecarBindingsOffline(
                List.of("5.3.05"), catalog, hostSymbols, List.of(table), sidecar);
        assertFalse(result.isSuccess(), "Expected all four fail-closed negative cases to be rejected offline");
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains("values.unknownSymMethod")
                        && summary.contains("<unresolved sidecar owner '@does.not.exist'>"),
                summary);
        assertTrue(
                summary.contains("values.cyclicSymMethod")
                        && summary.contains("<invalid catalog symbol target '@cycle/b' for '@cycle.a'>"),
                summary);
        assertTrue(
                summary.contains("values.obfViaValueMethod")
                        && summary.contains("raw obfuscated sidecar owner must reference a @catalog symbol"),
                summary);
        assertTrue(
                summary.contains("values.obfViaHostSymbolMethod")
                        && summary.contains("raw obfuscated sidecar owner must reference a @catalog symbol"),
                summary);
        assertTrue(
                summary.contains("values.weakContractMethod")
                        && summary.contains("weak ClassIdentityContract for catalog symbol '@weak.owner'"),
                summary);
        assertFalse(summary.contains("values.canonicalViaValueMethod"), summary);
        assertFalse(summary.contains("values.canonicalViaHostSymbolMethod"), summary);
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
