package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/** Offline synthetic JAR unit tests for {@link BytecodeContractJarVerifier}. */
final class BytecodeContractJarVerifierTest {

    @TempDir
    Path tempDir;

    @Test
    void passesForValidCubismSignaturesWildcardsNonCubismClassesAndVersionBoundaries() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.2.03",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/LegacyHost", "com/live2d/cubism/CommonHost"),
                        Map.of(
                                "com/live2d/cubism/LegacyHost",
                                HostTableJarVerifier.parseClassMembers(
                                        generateClassBytes("com/live2d/cubism/LegacyHost", Map.of("run", "(I)V"))),
                                "com/live2d/cubism/CommonHost",
                                HostTableJarVerifier.parseClassMembers(generateClassBytes(
                                        "com/live2d/cubism/CommonHost", Map.of("render", "()V", "reinit", "(II)V"))))));
        jars.put(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of(
                                "com/live2d/cubism/NewHost",
                                "com/live2d/cubism/CommonHost",
                                "com/live2d/cubism/Only53Host"),
                        Map.of(
                                "com/live2d/cubism/NewHost",
                                HostTableJarVerifier.parseClassMembers(generateClassBytes(
                                        "com/live2d/cubism/NewHost", Map.of("run", "(Ljava/lang/Integer;)V"))),
                                "com/live2d/cubism/CommonHost",
                                HostTableJarVerifier.parseClassMembers(generateClassBytes(
                                        "com/live2d/cubism/CommonHost", Map.of("render", "()V", "reinit", "(II)V"))),
                                "com/live2d/cubism/Only53Host",
                                HostTableJarVerifier.parseClassMembers(
                                        generateClassBytes("com/live2d/cubism/Only53Host", Map.of("apply", "()Z"))))));

        final Path mixedContract = writeFile("mixed-valid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "mixed-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "methods": {
                    "wildcardEntry": {
                      "owner": "*",
                      "method": "*",
                      "descriptor": "*",
                      "scratchSlots": { "budget": 2, "safetyMargin": 0 }
                    },
                    "nonCubismSwing": {
                      "owner": "javax/swing/JComponent",
                      "method": "paintComponent",
                      "descriptor": "(Ljava/awt/Graphics;)V"
                    },
                    "wildcardDescriptor": {
                      "owner": "com/live2d/cubism/CommonHost",
                      "method": "reinit",
                      "descriptor": "*"
                    },
                    "versionedOverride": {
                      "owner": "com/live2d/cubism/NewHost",
                      "method": "run",
                      "descriptor": "(Ljava/lang/Integer;)V",
                      "overrides": {
                        "5.2.03": {
                          "owner": "com/live2d/cubism/LegacyHost",
                          "descriptor": "(I)V"
                        }
                      }
                    },
                    "since53Method": {
                      "owner": "com/live2d/cubism/Only53Host",
                      "method": "apply",
                      "descriptor": "()Z",
                      "supportedSince": "5.3.00"
                    },
                    "nullOverrideMethod": {
                      "owner": "com/live2d/cubism/Only53Host",
                      "method": "apply",
                      "descriptor": "()Z",
                      "overrides": {
                        "5.2.03": null
                      }
                    }
                  }
                }
                """);

        final Path contractLevelSince = writeFile("since-53-only.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "since-53-only",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "supportedRange": "5.3.00..5.3.05",
                  "methods": {
                    "apply": {
                      "owner": "com/live2d/cubism/Only53Host",
                      "method": "apply",
                      "descriptor": "()Z"
                    }
                  }
                }
                """);

        final var result = BytecodeContractJarVerifier.verifyInventories(
                jars, List.of(mixedContract, contractLevelSince), Set.of("mixed-valid#wildcardEntry"));
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(2, result.versionsChecked());
        assertEquals(2, result.contractsChecked());
        assertEquals(7, result.concreteChecksPerformed());
        assertEquals(2, result.wildcardOwnerSkipped());
        assertEquals(0, result.wildcardMemberSkipped());
        assertEquals(2, result.wildcardDescriptorSkipped());
        assertEquals(2, result.nonHostEntriesSkipped());
        assertEquals(Set.of("mixed-valid#wildcardEntry"), result.observedFullWildcardEntries());
        assertEquals(Set.of(), result.observedWildcardOwnerEntries());
        assertEquals(Set.of(), result.observedWildcardMemberEntries());
        assertEquals(Set.of("mixed-valid#wildcardDescriptor"), result.observedWildcardDescriptorEntries());

        final var exactBaseline = new BytecodeContractJarVerifier.CoverageBaseline(
                Set.of("mixed-valid#wildcardEntry"), Set.of(), Set.of(), Set.of("mixed-valid#wildcardDescriptor"));
        assertTrue(BytecodeContractJarVerifier.verifyAgainstBaseline(result, exactBaseline)
                .isSuccess());

        final var missingNewWildcardBaseline = new BytecodeContractJarVerifier.CoverageBaseline(
                Set.of(), Set.of(), Set.of(), Set.of("mixed-valid#wildcardDescriptor"));
        final var addedFailure = BytecodeContractJarVerifier.verifyAgainstBaseline(result, missingNewWildcardBaseline);
        assertFalse(addedFailure.isSuccess());
        assertEquals(List.of("fullWildcard: mixed-valid#wildcardEntry"), addedFailure.addedExemptions());

        final var staleBaseline = new BytecodeContractJarVerifier.CoverageBaseline(
                Set.of("mixed-valid#wildcardEntry"),
                Set.of("stale-contract#fixed"),
                Set.of(),
                Set.of("mixed-valid#wildcardDescriptor"));
        final var staleFailure = BytecodeContractJarVerifier.verifyAgainstBaseline(result, staleBaseline);
        assertFalse(staleFailure.isSuccess());
        assertEquals(List.of("wildcardOwner: stale-contract#fixed"), staleFailure.staleExemptions());
    }

    @Test
    void verifiesJpNoidsPrefixAndReportsDescriptorDrift() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("jp/noids/ui/NoidsPanel"),
                        Map.of(
                                "jp/noids/ui/NoidsPanel",
                                HostTableJarVerifier.parseClassMembers(
                                        generateClassBytes("jp/noids/ui/NoidsPanel", Map.of("paint", "(I)V"))))));

        final Path noidsContract = writeFile("noids-contract.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "noids-contract",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "methods": {
                    "ok": {
                      "owner": "jp/noids/ui/NoidsPanel",
                      "method": "paint",
                      "descriptor": "(I)V"
                    },
                    "drifted": {
                      "owner": "jp/noids/ui/NoidsPanel",
                      "method": "paint",
                      "descriptor": "(Ljava/lang/String;)V"
                    }
                  }
                }
                """);

        final var result = BytecodeContractJarVerifier.verifyInventories(jars, List.of(noidsContract), Set.of());
        assertFalse(result.isSuccess());
        assertEquals(2, result.concreteChecksPerformed());
        assertEquals(0, result.nonHostEntriesSkipped());
        assertTrue(
                result.formatFailureSummary()
                        .contains(
                                "noids-contract.json [drifted] -> jp/noids/ui/NoidsPanel.paint(Ljava/lang/String;)V missing in [5.3.00]"),
                result.formatFailureSummary());
    }

    @Test
    void reportsMissingOwnerAndDescriptorMismatchWithContractFileMethodKeyAndVersions() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.2.03",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/Host"),
                        Map.of(
                                "com/live2d/cubism/Host",
                                HostTableJarVerifier.parseClassMembers(
                                        generateClassBytes("com/live2d/cubism/Host", Map.of("update", "(I)V"))))));
        jars.put(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("com/live2d/cubism/Host"),
                        Map.of(
                                "com/live2d/cubism/Host",
                                HostTableJarVerifier.parseClassMembers(generateClassBytes(
                                        "com/live2d/cubism/Host", Map.of("update", "(Ljava/lang/Integer;)V"))))));

        final Path brokenContract = writeFile("broken-contract.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "broken-contract",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "methods": {
                    "missingOwner": {
                      "owner": "com/live2d/cubism/NoSuchClass",
                      "method": "draw",
                      "descriptor": "()V"
                    },
                    "wrongDescriptorOn52": {
                      "owner": "com/live2d/cubism/Host",
                      "method": "update",
                      "descriptor": "(Ljava/lang/Integer;)V"
                    },
                    "wrongOverrideOn52": {
                      "owner": "com/live2d/cubism/Host",
                      "method": "update",
                      "descriptor": "(Ljava/lang/Integer;)V",
                      "overrides": {
                        "5.2.03": {
                          "descriptor": "(Z)V"
                        }
                      }
                    }
                  }
                }
                """);

        final var result = BytecodeContractJarVerifier.verifyInventories(jars, List.of(brokenContract));
        assertFalse(result.isSuccess());
        final String summary = result.formatFailureSummary();
        assertTrue(
                summary.contains(
                        "broken-contract.json [missingOwner] -> com/live2d/cubism/NoSuchClass missing in [5.2.03, 5.3.00]"),
                summary);
        assertTrue(
                summary.contains(
                        "broken-contract.json [wrongDescriptorOn52] -> com/live2d/cubism/Host.update(Ljava/lang/Integer;)V missing in [5.2.03]"),
                summary);
        assertTrue(
                summary.contains(
                        "broken-contract.json [wrongOverrideOn52] -> com/live2d/cubism/Host.update(Z)V missing in [5.2.03]"),
                summary);
    }

    private static byte[] generateClassBytes(final String internalName, final Map<String, String> methods) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        for (final Map.Entry<String, String> method : methods.entrySet()) {
            final var mv = writer.visitMethod(Opcodes.ACC_PUBLIC, method.getKey(), method.getValue(), null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 2);
            mv.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private Path writeFile(final String name, final String content) throws Exception {
        final Path path = tempDir.resolve(name);
        Files.writeString(path, content);
        return path;
    }
}
