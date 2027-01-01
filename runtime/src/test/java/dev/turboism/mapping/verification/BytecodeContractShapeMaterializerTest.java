package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/**
 * Offline unit tests for {@link BytecodeContractShapeMaterializer} covering multi-version shape
 * extraction, minimal contiguous range merging, override preservation, and idempotency.
 */
final class BytecodeContractShapeMaterializerTest {

    @TempDir
    Path tempDir;

    @Test
    void materializesMinimalContiguousOverridesPreservesExistingFieldsAndIsIdempotent() throws Exception {
        final String owner = "com/live2d/cubism/ShapeSample";
        final byte[] v1Bytes = buildClass(owner, Opcodes.ICONST_1);
        final byte[] v2Bytes = buildClass(owner, Opcodes.ICONST_2);

        final Map<String, HostTableJarVerifier.JarInventory> inventories = new LinkedHashMap<>();
        inventories.put(
                "5.0.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(Set.of(owner), Map.of(owner, v1Bytes)));
        inventories.put(
                "5.0.01",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(Set.of(owner), Map.of(owner, v1Bytes)));
        inventories.put(
                "5.1.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(Set.of(owner), Map.of(owner, v2Bytes)));
        inventories.put(
                "5.2.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(Set.of(owner), Map.of(owner, v2Bytes)));
        inventories.put(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(Set.of(owner), Map.of(owner, v2Bytes)));

        final Path contractsDir = tempDir.resolve("contracts");
        Files.createDirectories(contractsDir);
        final Path contractFile = contractsDir.resolve("shape-sample.json");
        Files.writeString(contractFile, """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "shape-sample",
                  "status": "VERIFIED",
                  "cubismVersion": "5.0-5.3",
                  "methods": {
                    "compute": {
                      "owner": "com/live2d/cubism/ShapeSample",
                      "method": "compute",
                      "descriptor": "()I",
                      "overrides": {
                        "5.0.00..5.0.01": {
                          "referencedFields": [ {
                            "owner": "com/live2d/cubism/ShapeSample",
                            "name": "legacy",
                            "descriptor": "I"
                          } ]
                        }
                      }
                    },
                    "wildcardSkipped": {
                      "owner": "com/live2d/cubism/ShapeSample",
                      "method": "compute",
                      "descriptor": "*"
                    }
                  }
                }
                """, StandardCharsets.UTF_8);

        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public Optional<String> resolveCatalogClass(final String alias, final String cubismVersion) {
                return Optional.empty();
            }

            @Override
            public Optional<String> resolveTargetTableValue(
                    final String tableId, final String cubismVersion, final String key) {
                return Optional.empty();
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.0.00", "5.0.01", "5.1.00", "5.2.00", "5.3.00");
            }
        };

        // First run materializes expectedShapeSha256 into runtime contract and full expectedShape
        // into test shape fixtures, merging 5.0.00..5.0.01 into a single range override.
        final Path shapesDir = tempDir.resolve("shapes");
        final var firstReport =
                BytecodeContractShapeMaterializer.materializeDirectory(contractsDir, shapesDir, inventories, resolver);
        assertEquals(1, firstReport.contractsProcessed());
        assertEquals(1, firstReport.contractsUpdated());
        assertEquals(1, firstReport.methodsMaterialized());
        assertEquals(1, firstReport.shapeOverridesEmitted());
        assertEquals(1, firstReport.methodsSkipped());

        final String materializedJson = Files.readString(contractFile, StandardCharsets.UTF_8);
        assertFalse(
                materializedJson.contains("\"expectedShape\""),
                "Runtime contract must not retain raw expectedShape arrays");
        assertTrue(
                materializedJson.contains("\"expectedShapeSha256\""),
                "Runtime contract must declare expectedShapeSha256");

        final List<String> v1Shape = List.of("access:1", "op:4", "op:172");
        final List<String> v2Shape = List.of("access:1", "op:5", "op:172");
        final String v1Digest = BytecodeContractTable.digestShape(v1Shape);
        final String v2Digest = BytecodeContractTable.digestShape(v2Shape);

        final BytecodeContractTable.BytecodeContract parsed =
                BytecodeContractTable.parse(materializedJson, "shape-sample.json");
        final var compute = parsed.method("compute");
        assertTrue(compute.hasExpectedShape());
        assertTrue(compute.expectedShape().isEmpty());
        assertEquals(v2Digest, compute.effectiveExpectedShapeSha256());
        assertEquals(v1Digest, compute.forVersion("5.0.00", resolver).effectiveExpectedShapeSha256());
        assertEquals(v1Digest, compute.forVersion("5.0.01", resolver).effectiveExpectedShapeSha256());
        assertEquals(v2Digest, compute.forVersion("5.1.00", resolver).effectiveExpectedShapeSha256());
        // Existing referencedFields override on 5.0.00..5.0.01 must be preserved!
        assertEquals(
                1, compute.forVersion("5.0.00", resolver).referencedFields().size());
        assertEquals(
                "legacy",
                compute.forVersion("5.0.00", resolver).referencedFields().get(0).name());

        // Test shape fixture must hold the full token arrays and matching range override
        final Path fixtureFile = shapesDir.resolve("shape-sample.json");
        assertTrue(Files.isRegularFile(fixtureFile), "Expected shape fixture file: " + fixtureFile);
        final String fixtureJson = Files.readString(fixtureFile, StandardCharsets.UTF_8);
        final BytecodeContractShapeFixtures.ContractShapeFixture fixture =
                BytecodeContractShapeFixtures.load(fixtureFile);
        assertEquals("shape-sample", fixture.contractId());
        assertEquals(v1Shape, fixture.resolveExpectedShape("compute", "5.0.00"));
        assertEquals(v1Shape, fixture.resolveExpectedShape("compute", "5.0.01"));
        assertEquals(v2Shape, fixture.resolveExpectedShape("compute", "5.1.00"));

        // Verifier must pass on all 5 synthetic versions with zero missingExpectedShapeEntries
        final var verifyResult = BytecodeContractJarVerifier.verifyInventories(
                inventories, List.of(contractFile), shapesDir, Set.of("shape-sample#wildcardSkipped"), resolver);
        assertTrue(verifyResult.isSuccess(), verifyResult.formatFailureSummary());
        assertTrue(verifyResult.missingExpectedShapeEntries().isEmpty());

        // Second run must be completely idempotent (0 contracts updated)
        final var secondReport =
                BytecodeContractShapeMaterializer.materializeDirectory(contractsDir, shapesDir, inventories, resolver);
        assertEquals(0, secondReport.contractsUpdated());
        assertEquals(materializedJson, Files.readString(contractFile, StandardCharsets.UTF_8));
        assertEquals(fixtureJson, Files.readString(fixtureFile, StandardCharsets.UTF_8));
        assertFalse(materializedJson.isBlank());
    }

    @Test
    void materializesDefaultPackageAndJpLive2dHostMethodsAndSkipsExternalDependencies() throws Exception {
        final byte[] tBytes = buildClass("T", Opcodes.ICONST_1);
        final byte[] jpLive2dBytes = buildClass("jp/live2d/util/Helper", Opcodes.ICONST_2);
        final Map<String, HostTableJarVerifier.JarInventory> inventories = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("T", "jp/live2d/util/Helper"),
                        Map.of("T", tBytes, "jp/live2d/util/Helper", jpLive2dBytes)));

        final Path contractsDir = tempDir.resolve("dp-contracts");
        Files.createDirectories(contractsDir);
        final Path contractFile = contractsDir.resolve("dp-shape.json");
        Files.writeString(contractFile, """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "dp-shape",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "methods": {
                    "defaultPkg": {
                      "owner": "T",
                      "method": "compute",
                      "descriptor": "()I"
                    },
                    "jpLive2d": {
                      "owner": "jp/live2d/util/Helper",
                      "method": "compute",
                      "descriptor": "()I"
                    },
                    "externalSkipped": {
                      "owner": "com/jogamp/opengl/GL2",
                      "method": "glFlush",
                      "descriptor": "()V"
                    }
                  }
                }
                """, StandardCharsets.UTF_8);

        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public Optional<String> resolveCatalogClass(final String alias, final String cubismVersion) {
                return Optional.empty();
            }

            @Override
            public Optional<String> resolveTargetTableValue(
                    final String tableId, final String cubismVersion, final String key) {
                return Optional.empty();
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.3.05");
            }
        };

        final Path shapesDir = tempDir.resolve("dp-shapes");
        final var report =
                BytecodeContractShapeMaterializer.materializeDirectory(contractsDir, shapesDir, inventories, resolver);
        assertEquals(1, report.contractsUpdated());
        assertEquals(2, report.methodsMaterialized());
        assertEquals(1, report.methodsSkipped());

        final BytecodeContractTable.BytecodeContract parsed =
                BytecodeContractTable.parse(Files.readString(contractFile, StandardCharsets.UTF_8), "dp-shape.json");
        assertTrue(parsed.method("defaultPkg").hasExpectedShape());
        assertTrue(parsed.method("jpLive2d").hasExpectedShape());
        assertFalse(parsed.method("externalSkipped").hasExpectedShape());
    }

    private static byte[] buildClass(final String owner, final int constOpcode) {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "legacy", "I", null, null).visitEnd();
        final var mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "compute", "()I", null, null);
        mv.visitCode();
        mv.visitInsn(constOpcode);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }
}
