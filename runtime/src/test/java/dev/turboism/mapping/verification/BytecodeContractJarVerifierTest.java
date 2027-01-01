package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.BytecodeContractTable;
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
                jars,
                List.of(mixedContract, contractLevelSince),
                Set.of("mixed-valid#wildcardEntry"),
                BytecodeContractTable.DEFAULT_RESOLVER);
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(2, result.versionsChecked());
        assertEquals(2, result.contractsChecked());
        assertEquals(7, result.concreteChecksPerformed());
        assertEquals(2, result.wildcardOwnerSkipped());
        assertEquals(0, result.wildcardMemberSkipped());
        assertEquals(2, result.wildcardDescriptorSkipped());
        assertEquals(2, result.nonHostSkipped());
        assertEquals(Set.of("mixed-valid#wildcardEntry"), result.wildcardOwnerEntries());
        assertTrue(result.wildcardMemberEntries().isEmpty());
        assertEquals(Set.of("mixed-valid#wildcardDescriptor"), result.wildcardDescriptorEntries());
    }

    @Test
    void verifiesJpNoidsHostPrefixReferenceResolutionAndBaselineRatchet() throws Exception {
        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndMembers(
                        Set.of("jp/noids/sample/NoidsHost", "com/live2d/cubism/ResolvedHost"),
                        Map.of(
                                "jp/noids/sample/NoidsHost",
                                HostTableJarVerifier.parseClassMembers(
                                        generateClassBytes("jp/noids/sample/NoidsHost", Map.of("tick", "(F)V"))),
                                "com/live2d/cubism/ResolvedHost",
                                HostTableJarVerifier.parseClassMembers(generateClassBytes(
                                        "com/live2d/cubism/ResolvedHost", Map.of("apply", "(I)Z"))))));

        final Path refAndNoidsContract = writeFile("noids-and-refs.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "noids-and-refs",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.00",
                  "methods": {
                    "noidsOk": {
                      "owner": "jp/noids/sample/NoidsHost",
                      "method": "tick",
                      "descriptor": "(F)V"
                    },
                    "noidsMissing": {
                      "owner": "jp/noids/sample/NoidsHost",
                      "method": "tick",
                      "descriptor": "(D)V"
                    },
                    "refResolved": {
                      "owner": "@cubism.resolved.host",
                      "method": "@targetTable:sample-table#methodName",
                      "descriptor": "@targetTable:sample-table#methodDesc"
                    },
                    "refMemberWildcard": {
                      "owner": "com/live2d/cubism/ResolvedHost",
                      "method": "*",
                      "descriptor": "*"
                    }
                  }
                }
                """);

        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public Optional<String> resolveCatalogClass(final String alias, final String cubismVersion) {
                return "cubism.resolved.host".equals(alias)
                        ? Optional.of("com/live2d/cubism/ResolvedHost")
                        : Optional.empty();
            }

            @Override
            public Optional<String> resolveTargetTableValue(
                    final String tableId, final String cubismVersion, final String key) {
                if ("sample-table".equals(tableId) && "methodName".equals(key)) {
                    return Optional.of("apply");
                }
                if ("sample-table".equals(tableId) && "methodDesc".equals(key)) {
                    return Optional.of("(I)Z");
                }
                return Optional.empty();
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.3.00");
            }
        };

        final var result =
                BytecodeContractJarVerifier.verifyInventories(jars, List.of(refAndNoidsContract), Set.of(), resolver);
        assertFalse(result.isSuccess());
        assertEquals(1, result.missingEntries().size());
        assertTrue(
                result.formatFailureSummary()
                        .contains("noids-and-refs.json [noidsMissing] -> jp/noids/sample/NoidsHost.tick(D)V"),
                result.formatFailureSummary());
        assertEquals(1, result.wildcardMemberSkipped());
        assertEquals(Set.of("noids-and-refs#refMemberWildcard"), result.wildcardMemberEntries());

        final Path matchingBaseline = writeFile("baseline-ok.json", """
                {
                  "format": "turboism.bytecode-contract-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "wildcardOwnerEntries": [],
                  "wildcardMemberEntries": ["noids-and-refs#refMemberWildcard"],
                  "wildcardDescriptorEntries": [],
                  "uncoveredAsmVisitors": []
                }
                """);
        final var okBaseline = BytecodeContractJarVerifier.verifyBaseline(result, matchingBaseline);
        assertTrue(okBaseline.isSuccess(), okBaseline.formatFailureSummary());

        final Path mismatchedBaseline = writeFile("baseline-bad.json", """
                {
                  "format": "turboism.bytecode-contract-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "wildcardOwnerEntries": ["stale#owner"],
                  "wildcardMemberEntries": [],
                  "wildcardDescriptorEntries": [],
                  "uncoveredAsmVisitors": []
                }
                """);
        final var badBaseline = BytecodeContractJarVerifier.verifyBaseline(result, mismatchedBaseline);
        assertFalse(badBaseline.isSuccess());
        assertEquals(Set.of("stale#owner"), badBaseline.staleWildcardOwners());
        assertEquals(Set.of("noids-and-refs#refMemberWildcard"), badBaseline.unexpectedWildcardMembers());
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

    @Test
    void verifiesHostSlotsScratchSlotsAndWildcardMethodWithConcreteDescriptor() throws Exception {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/SlotHost", null, "java/lang/Object", null);
        // Instance method (II)V -> paramSlots = 3 (this=0, arg1=1, arg2=2), accesses slot 3 via ISTORE/IINC,
        // slot 4 is NOT accessed, maxLocals = 5.
        final var mv = writer.visitMethod(Opcodes.ACC_PUBLIC, "compute", "(II)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitVarInsn(Opcodes.ISTORE, 3);
        mv.visitIincInsn(3, 1);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 5);
        mv.visitEnd();
        writer.visitEnd();
        final byte[] classBytes = writer.toByteArray();

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/SlotHost"), Map.of("com/live2d/cubism/SlotHost", classBytes)));

        final Path validContract = writeFile("slots-valid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "slots-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.00",
                  "methods": {
                    "validSlots": {
                      "owner": "com/live2d/cubism/SlotHost",
                      "method": "compute",
                      "descriptor": "(II)V",
                      "hostSlots": {
                        "this": 0,
                        "arg1": 1,
                        "arg2": 2,
                        "localTemp": 3
                      },
                      "scratchSlots": {
                        "budget": 3,
                        "safetyMargin": 1,
                        "names": ["s0", "s1"],
                        "slotGroups": {
                          "pair": [0, 2]
                        }
                      }
                    },
                    "wildcardMethodConcreteDesc": {
                      "owner": "com/live2d/cubism/SlotHost",
                      "method": "*",
                      "descriptor": "(II)V",
                      "scratchSlots": {
                        "budget": 2,
                        "safetyMargin": 0
                      }
                    }
                  }
                }
                """);

        final var validResult = BytecodeContractJarVerifier.verifyInventories(jars, List.of(validContract));
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());
        assertEquals(1, validResult.wildcardMemberSkipped());
        assertEquals(Set.of("slots-valid#wildcardMethodConcreteDesc"), validResult.wildcardMemberEntries());

        final var baselineFail = BytecodeContractJarVerifier.verifyBaseline(
                validResult, Set.of(), Set.of(), Set.of(), Set.of("slots-valid#validSlots"));
        assertFalse(baselineFail.isSuccess());
        assertEquals(Set.of("slots-valid#wildcardMethodConcreteDesc"), baselineFail.unexpectedWildcardMembers());

        final var baselinePass = BytecodeContractJarVerifier.verifyBaseline(
                validResult,
                Set.of(),
                Set.of("slots-valid#wildcardMethodConcreteDesc"),
                Set.of(),
                Set.of("slots-valid#validSlots"));
        assertTrue(baselinePass.isSuccess(), baselinePass.formatFailureSummary());

        final Path invalidContract = writeFile("slots-invalid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "slots-invalid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.00",
                  "methods": {
                    "outOfBoundsHostSlot": {
                      "owner": "com/live2d/cubism/SlotHost",
                      "method": "compute",
                      "descriptor": "(II)V",
                      "hostSlots": {
                        "tooHigh": 5
                      }
                    },
                    "unaccessedHostSlot": {
                      "owner": "com/live2d/cubism/SlotHost",
                      "method": "compute",
                      "descriptor": "(II)V",
                      "hostSlots": {
                        "ghost": 4
                      }
                    },
                    "outOfBoundsSlotGroup": {
                      "owner": "com/live2d/cubism/SlotHost",
                      "method": "compute",
                      "descriptor": "(II)V",
                      "scratchSlots": {
                        "budget": 2,
                        "safetyMargin": 0,
                        "slotGroups": {
                          "overflow": [0, 2]
                        }
                      }
                    }
                  }
                }
                """);

        final var invalidResult = BytecodeContractJarVerifier.verifyInventories(jars, List.of(invalidContract));
        assertFalse(invalidResult.isSuccess());
        final String summary = invalidResult.formatFailureSummary();
        assertTrue(summary.contains("hostSlot 'tooHigh'=5 out of bounds (maxLocals=5)"), summary);
        assertTrue(summary.contains("hostSlot 'ghost'=4 not accessed in method body"), summary);
        assertTrue(summary.contains("scratchSlots.slotGroups.overflow offset=2 >= budget=2"), summary);
    }

    @Test
    void verifiesMethodAccessModifiersAndReferencedHostFieldsAndCallees() throws Exception {
        final ClassWriter hostCw = new ClassWriter(0);
        hostCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/AccessHost", null, "java/lang/Object", null);
        hostCw.visitField(Opcodes.ACC_PRIVATE, "windowField", "Lcom/live2d/ui/window/V;", null, null)
                .visitEnd();
        final var privFinalMv =
                hostCw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "dispatch", "()V", null, null);
        privFinalMv.visitCode();
        privFinalMv.visitInsn(Opcodes.RETURN);
        privFinalMv.visitMaxs(0, 1);
        privFinalMv.visitEnd();
        final var staticMv =
                hostCw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "drawStatic", "()V", null, null);
        staticMv.visitCode();
        staticMv.visitInsn(Opcodes.RETURN);
        staticMv.visitMaxs(0, 0);
        staticMv.visitEnd();
        hostCw.visitEnd();

        final ClassWriter calleeCw = new ClassWriter(0);
        calleeCw.visit(
                Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/HelperCallee", null, "java/lang/Object", null);
        final var helperMv = calleeCw.visitMethod(Opcodes.ACC_PUBLIC, "drawLine", "(FF)V", null, null);
        helperMv.visitCode();
        helperMv.visitInsn(Opcodes.RETURN);
        helperMv.visitMaxs(0, 3);
        helperMv.visitEnd();
        calleeCw.visitEnd();

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/AccessHost", "com/live2d/cubism/HelperCallee"),
                        Map.of(
                                "com/live2d/cubism/AccessHost", hostCw.toByteArray(),
                                "com/live2d/cubism/HelperCallee", calleeCw.toByteArray())));

        final Path validContract = writeFile("access-refs-valid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "access-refs-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "dispatch": {
                      "owner": "com/live2d/cubism/AccessHost",
                      "method": "dispatch",
                      "descriptor": "()V",
                      "requiredAccess": ["private", "final"],
                      "forbiddenAccess": ["static", "abstract", "native"],
                      "referencedFields": [
                        {
                          "owner": "com/live2d/cubism/AccessHost",
                          "name": "windowField",
                          "descriptor": "Lcom/live2d/ui/window/V;"
                        }
                      ],
                      "referencedCallees": [
                        {
                          "owner": "com/live2d/cubism/HelperCallee",
                          "method": "drawLine",
                          "descriptor": "(FF)V"
                        }
                      ]
                    },
                    "drawStatic": {
                      "owner": "com/live2d/cubism/AccessHost",
                      "method": "drawStatic",
                      "descriptor": "()V",
                      "requiredAccess": ["static"]
                    }
                  }
                }
                """);
        final var validResult = BytecodeContractJarVerifier.verifyInventories(jars, List.of(validContract));
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());

        final Path invalidContract = writeFile("access-refs-invalid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "access-refs-invalid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "wrongRequiredAccess": {
                      "owner": "com/live2d/cubism/AccessHost",
                      "method": "dispatch",
                      "descriptor": "()V",
                      "requiredAccess": ["public", "final"]
                    },
                    "violatedForbiddenAccess": {
                      "owner": "com/live2d/cubism/AccessHost",
                      "method": "drawStatic",
                      "descriptor": "()V",
                      "forbiddenAccess": ["static"]
                    },
                    "missingAndMismatchedMembers": {
                      "owner": "com/live2d/cubism/AccessHost",
                      "method": "dispatch",
                      "descriptor": "()V",
                      "referencedFields": [
                        {
                          "owner": "com/live2d/cubism/AccessHost",
                          "name": "windowField",
                          "descriptor": "Ljava/lang/String;"
                        },
                        {
                          "owner": "com/live2d/cubism/AccessHost",
                          "name": "missingField",
                          "descriptor": "I"
                        }
                      ],
                      "referencedCallees": [
                        {
                          "owner": "com/live2d/cubism/HelperCallee",
                          "method": "drawLine",
                          "descriptor": "(II)V"
                        }
                      ]
                    }
                  }
                }
                """);
        final var invalidResult = BytecodeContractJarVerifier.verifyInventories(jars, List.of(invalidContract));
        assertFalse(invalidResult.isSuccess());
        final String failSummary = invalidResult.formatFailureSummary();
        assertTrue(failSummary.contains("missing required access flag 'public'"), failSummary);
        assertTrue(failSummary.contains("has forbidden access flag 'static'"), failSummary);
        assertTrue(
                failSummary.contains("referencedField com/live2d/cubism/AccessHost.windowField:Ljava/lang/String;"),
                failSummary);
        assertTrue(failSummary.contains("referencedField com/live2d/cubism/AccessHost.missingField:I"), failSummary);
        assertTrue(failSummary.contains("referencedCallee com/live2d/cubism/HelperCallee.drawLine(II)V"), failSummary);
    }

    @Test
    void verifiesExpectedShapeAgainstMethodBytecodeAndVersionOverrides() throws Exception {
        final ClassWriter v52Cw = new ClassWriter(0);
        v52Cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/ShapeHost", null, "java/lang/Object", null);
        final var v52Mv = v52Cw.visitMethod(Opcodes.ACC_PUBLIC, "compute", "()I", null, null);
        v52Mv.visitCode();
        v52Mv.visitInsn(Opcodes.ICONST_1);
        v52Mv.visitInsn(Opcodes.IRETURN);
        v52Mv.visitMaxs(1, 1);
        v52Mv.visitEnd();
        v52Cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "abstractOp", "()V", null, null)
                .visitEnd();
        v52Cw.visitEnd();

        final ClassWriter v53Cw = new ClassWriter(0);
        v53Cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/ShapeHost", null, "java/lang/Object", null);
        final var v53Mv = v53Cw.visitMethod(Opcodes.ACC_PUBLIC, "compute", "()I", null, null);
        v53Mv.visitCode();
        v53Mv.visitInsn(Opcodes.ICONST_2);
        v53Mv.visitInsn(Opcodes.IRETURN);
        v53Mv.visitMaxs(1, 1);
        v53Mv.visitEnd();
        v53Cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "abstractOp", "()V", null, null)
                .visitEnd();
        v53Cw.visitEnd();

        final Map<String, HostTableJarVerifier.JarInventory> jars = new LinkedHashMap<>();
        jars.put(
                "5.2.03",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/ShapeHost"),
                        Map.of("com/live2d/cubism/ShapeHost", v52Cw.toByteArray())));
        jars.put(
                "5.3.00",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/ShapeHost"),
                        Map.of("com/live2d/cubism/ShapeHost", v53Cw.toByteArray())));

        final Path validShapeContract = writeFile("shape-valid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "shape-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "methods": {
                    "compute": {
                      "owner": "com/live2d/cubism/ShapeHost",
                      "method": "compute",
                      "descriptor": "()I",
                      "expectedShape": ["access:1", "op:5", "op:172"],
                      "overrides": {
                        "5.2.03": {
                          "expectedShape": ["access:1", "op:4", "op:172"]
                        }
                      }
                    }
                  }
                }
                """);
        final var validResult = BytecodeContractJarVerifier.verifyInventories(jars, List.of(validShapeContract));
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());

        final Path invalidShapeContract = writeFile("shape-invalid.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "shape-invalid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "methods": {
                    "driftedShape": {
                      "owner": "com/live2d/cubism/ShapeHost",
                      "method": "compute",
                      "descriptor": "()I",
                      "expectedShape": ["access:1", "op:5", "op:172"]
                    },
                    "abstractShape": {
                      "owner": "com/live2d/cubism/ShapeHost",
                      "method": "abstractOp",
                      "descriptor": "()V",
                      "expectedShape": ["access:1", "op:177"]
                    }
                  }
                }
                """);
        final var invalidResult = BytecodeContractJarVerifier.verifyInventories(jars, List.of(invalidShapeContract));
        assertFalse(invalidResult.isSuccess());
        final String summary = invalidResult.formatFailureSummary();
        assertTrue(
                summary.contains(
                        "com/live2d/cubism/ShapeHost.compute()I expectedShape mismatch at index 1 (expected=op:5, observed=op:4"),
                summary);
        assertTrue(
                summary.contains(
                        "com/live2d/cubism/ShapeHost.abstractOp()V expectedShape declared but method has no concrete bytecode shape"),
                summary);
    }

    @Test
    void rejectsExpectedShapeLengthAndInstructionDriftAcrossVersions() throws Exception {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "com/live2d/cubism/CoreHost", null, "java/lang/Object", null);
        final var mv = cw.visitMethod(Opcodes.ACC_PUBLIC, "apply", "()V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.NOP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();
        cw.visitEnd();

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/CoreHost"), Map.of("com/live2d/cubism/CoreHost", cw.toByteArray())));

        final Path driftedContract = writeFile("shape-length-drift.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "shape-length-drift",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "apply": {
                      "owner": "com/live2d/cubism/CoreHost",
                      "method": "apply",
                      "descriptor": "()V",
                      "expectedShape": ["access:1", "op:177"]
                    }
                  }
                }
                """);

        final var result = BytecodeContractJarVerifier.verifyInventories(jars, List.of(driftedContract));
        assertFalse(result.isSuccess(), "Expected drifted expectedShape to fail verification");
        final String summary = result.formatFailureSummary();
        assertTrue(summary.contains("com/live2d/cubism/CoreHost.apply()V expectedShape mismatch at index 1"), summary);
        assertTrue(summary.contains("expectedSize=2, observedSize=3"), summary);
    }

    @Test
    void enforcesBidirectionalMissingExpectedShapeEntriesRatchetAndExemptsAbstractMethods() throws Exception {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                "com/live2d/cubism/RatchetHost",
                null,
                "java/lang/Object",
                null);
        final var concrete = cw.visitMethod(Opcodes.ACC_PUBLIC, "shaped", "()V", null, null);
        concrete.visitCode();
        concrete.visitInsn(Opcodes.RETURN);
        concrete.visitMaxs(0, 1);
        concrete.visitEnd();
        final var unshaped = cw.visitMethod(Opcodes.ACC_PUBLIC, "unshaped", "()V", null, null);
        unshaped.visitCode();
        unshaped.visitInsn(Opcodes.RETURN);
        unshaped.visitMaxs(0, 1);
        unshaped.visitEnd();
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "abstractOp", "()V", null, null)
                .visitEnd();
        cw.visitEnd();

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/RatchetHost"),
                        Map.of("com/live2d/cubism/RatchetHost", cw.toByteArray())));

        final Path contract = writeFile("ratchet-contract.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "ratchet-contract",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "shaped": {
                      "owner": "com/live2d/cubism/RatchetHost",
                      "method": "shaped",
                      "descriptor": "()V",
                      "expectedShape": ["access:1", "op:177"]
                    },
                    "unshaped": {
                      "owner": "com/live2d/cubism/RatchetHost",
                      "method": "unshaped",
                      "descriptor": "()V"
                    },
                    "abstractOp": {
                      "owner": "com/live2d/cubism/RatchetHost",
                      "method": "abstractOp",
                      "descriptor": "()V"
                    }
                  }
                }
                """);

        final var result = BytecodeContractJarVerifier.verifyInventories(jars, List.of(contract));
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        // Only the concrete unshaped method is reported; abstractOp and shaped are NOT in missingExpectedShapeEntries.
        assertEquals(Set.of("ratchet-contract#unshaped"), result.missingExpectedShapeEntries());

        // 1. Empty baseline rejects unexpected missing expectedShape
        final Path emptyBaseline = writeFile("ratchet-empty.json", """
                {
                  "format": "turboism.bytecode-contract-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "wildcardOwnerEntries": [],
                  "wildcardMemberEntries": [],
                  "wildcardDescriptorEntries": [],
                  "missingExpectedShapeEntries": [],
                  "uncoveredAsmVisitors": []
                }
                """);
        final var emptyCheck = BytecodeContractJarVerifier.verifyBaseline(result, emptyBaseline);
        assertFalse(emptyCheck.isSuccess());
        assertTrue(
                emptyCheck.formatFailureSummary().contains("ratchet-contract#unshaped"),
                emptyCheck.formatFailureSummary());

        // 2. Exact matching baseline passes
        final Path matchingBaseline = writeFile("ratchet-match.json", """
                {
                  "format": "turboism.bytecode-contract-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "wildcardOwnerEntries": [],
                  "wildcardMemberEntries": [],
                  "wildcardDescriptorEntries": [],
                  "missingExpectedShapeEntries": ["ratchet-contract#unshaped"],
                  "uncoveredAsmVisitors": []
                }
                """);
        final var matchCheck = BytecodeContractJarVerifier.verifyBaseline(result, matchingBaseline);
        assertTrue(matchCheck.isSuccess(), matchCheck.formatFailureSummary());

        // 3. Stale baseline entry (for already-shaped method) fails bidirectionally
        final Path staleBaseline = writeFile("ratchet-stale.json", """
                {
                  "format": "turboism.bytecode-contract-coverage-baseline/v1",
                  "schemaVersion": 1,
                  "wildcardOwnerEntries": [],
                  "wildcardMemberEntries": [],
                  "wildcardDescriptorEntries": [],
                  "missingExpectedShapeEntries": ["ratchet-contract#unshaped", "ratchet-contract#shaped"],
                  "uncoveredAsmVisitors": []
                }
                """);
        final var staleCheck = BytecodeContractJarVerifier.verifyBaseline(result, staleBaseline);
        assertFalse(staleCheck.isSuccess());
        assertTrue(
                staleCheck.formatFailureSummary().contains("ratchet-contract#shaped"),
                staleCheck.formatFailureSummary());
    }

    @Test
    void enforcesBidirectionalExpectedShapeBaselineRatchetAndExemptsAbstractMethods() throws Exception {
        final ClassWriter cw = new ClassWriter(0);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                "com/live2d/cubism/RatchetHost",
                null,
                "java/lang/Object",
                null);
        final var withShapeMv = cw.visitMethod(Opcodes.ACC_PUBLIC, "pinned", "()V", null, null);
        withShapeMv.visitCode();
        withShapeMv.visitInsn(Opcodes.RETURN);
        withShapeMv.visitMaxs(0, 1);
        withShapeMv.visitEnd();
        final var missingShapeMv = cw.visitMethod(Opcodes.ACC_PUBLIC, "unpinned", "()V", null, null);
        missingShapeMv.visitCode();
        missingShapeMv.visitInsn(Opcodes.RETURN);
        missingShapeMv.visitMaxs(0, 1);
        missingShapeMv.visitEnd();
        cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "abstractOp", "()V", null, null)
                .visitEnd();
        cw.visitEnd();

        final Map<String, HostTableJarVerifier.JarInventory> jars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("com/live2d/cubism/RatchetHost"),
                        Map.of("com/live2d/cubism/RatchetHost", cw.toByteArray())));

        final Path contract = writeFile("shape-ratchet.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "shape-ratchet",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "pinned": {
                      "owner": "com/live2d/cubism/RatchetHost",
                      "method": "pinned",
                      "descriptor": "()V",
                      "expectedShape": ["access:1", "op:177"]
                    },
                    "unpinned": {
                      "owner": "com/live2d/cubism/RatchetHost",
                      "method": "unpinned",
                      "descriptor": "()V"
                    },
                    "abstractOp": {
                      "owner": "com/live2d/cubism/RatchetHost",
                      "method": "abstractOp",
                      "descriptor": "()V"
                    }
                  }
                }
                """);

        final var result = BytecodeContractJarVerifier.verifyInventories(jars, List.of(contract));
        assertTrue(result.isSuccess(), result.formatFailureSummary());
        assertEquals(Set.of("shape-ratchet#unpinned"), result.missingExpectedShapeEntries());

        final Path matchingBaseline = writeFile("expected-shape-baseline-ok.json", """
                {
                  "format": "turboism.bytecode-contract-expected-shape-baseline/v1",
                  "schemaVersion": 1,
                  "missingExpectedShapeEntries": [
                    "shape-ratchet#unpinned"
                  ]
                }
                """);
        final var okCheck = BytecodeContractJarVerifier.verifyExpectedShapeBaseline(result, matchingBaseline);
        assertTrue(okCheck.isSuccess(), okCheck.formatFailureSummary());

        final Path unexpectedBaseline = writeFile("expected-shape-baseline-empty.json", """
                {
                  "format": "turboism.bytecode-contract-expected-shape-baseline/v1",
                  "schemaVersion": 1,
                  "missingExpectedShapeEntries": []
                }
                """);
        final var unexpectedCheck = BytecodeContractJarVerifier.verifyExpectedShapeBaseline(result, unexpectedBaseline);
        assertFalse(unexpectedCheck.isSuccess());
        assertEquals(Set.of("shape-ratchet#unpinned"), unexpectedCheck.unexpectedMissingExpectedShape());
        assertTrue(unexpectedCheck.staleBaselineEntries().isEmpty());

        final Path staleBaseline = writeFile("expected-shape-baseline-stale.json", """
                {
                  "format": "turboism.bytecode-contract-expected-shape-baseline/v1",
                  "schemaVersion": 1,
                  "missingExpectedShapeEntries": [
                    "shape-ratchet#pinned",
                    "shape-ratchet#unpinned"
                  ]
                }
                """);
        final var staleCheck = BytecodeContractJarVerifier.verifyExpectedShapeBaseline(result, staleBaseline);
        assertFalse(staleCheck.isSuccess());
        assertTrue(staleCheck.unexpectedMissingExpectedShape().isEmpty());
        assertEquals(Set.of("shape-ratchet#pinned"), staleCheck.staleBaselineEntries());
    }

    @Test
    void detectsTamperedInstructionBodyWithIdenticalSignatureAfterMaterialization() throws Exception {
        final String owner = "com/live2d/cubism/TamperTarget";
        final ClassWriter originalCw = new ClassWriter(0);
        originalCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final var origMv = originalCw.visitMethod(Opcodes.ACC_PUBLIC, "calc", "(II)I", null, null);
        origMv.visitCode();
        origMv.visitVarInsn(Opcodes.ILOAD, 1);
        origMv.visitVarInsn(Opcodes.ILOAD, 2);
        origMv.visitInsn(Opcodes.IADD);
        origMv.visitInsn(Opcodes.IRETURN);
        origMv.visitMaxs(2, 3);
        origMv.visitEnd();
        originalCw.visitEnd();

        final ClassWriter tamperedCw = new ClassWriter(0);
        tamperedCw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final var tampMv = tamperedCw.visitMethod(Opcodes.ACC_PUBLIC, "calc", "(II)I", null, null);
        tampMv.visitCode();
        tampMv.visitVarInsn(Opcodes.ILOAD, 1);
        tampMv.visitVarInsn(Opcodes.ILOAD, 2);
        tampMv.visitInsn(Opcodes.ISUB);
        tampMv.visitInsn(Opcodes.IRETURN);
        tampMv.visitMaxs(2, 3);
        tampMv.visitEnd();
        tamperedCw.visitEnd();

        final Path contractsDir = tempDir.resolve("tamper-contracts");
        Files.createDirectories(contractsDir);
        final Path contractFile = contractsDir.resolve("tamper-sample.json");
        Files.writeString(contractFile, """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "tamper-sample",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "calc": {
                      "owner": "com/live2d/cubism/TamperTarget",
                      "method": "calc",
                      "descriptor": "(II)I"
                    }
                  }
                }
                """);

        final Map<String, HostTableJarVerifier.JarInventory> originalJars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(owner), Map.of(owner, originalCw.toByteArray())));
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

        // Materialize expectedShapeSha256 + separated test shape fixture from the original JAR
        final Path shapesDir = tempDir.resolve("tamper-shapes");
        BytecodeContractShapeMaterializer.materializeDirectory(contractsDir, shapesDir, originalJars, resolver);
        final var passResult = BytecodeContractJarVerifier.verifyInventories(
                originalJars, List.of(contractFile), shapesDir, Set.of(), resolver);
        assertTrue(passResult.isSuccess(), passResult.formatFailureSummary());

        // Verify tampered JAR (identical signature, IADD -> ISUB at instruction index 3) fails with exact token diff
        final Map<String, HostTableJarVerifier.JarInventory> tamperedJars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of(owner), Map.of(owner, tamperedCw.toByteArray())));
        final var failResult = BytecodeContractJarVerifier.verifyInventories(
                tamperedJars, List.of(contractFile), shapesDir, Set.of(), resolver);
        assertFalse(failResult.isSuccess());
        final String summary = failResult.formatFailureSummary();
        assertTrue(
                summary.contains("com/live2d/cubism/TamperTarget.calc(II)I expectedShape mismatch at index 3"),
                summary);
        assertTrue(summary.contains("expected=op:96, observed=op:100"), summary);

        // Verify drifted test shape fixture (fixture tokens disagree with runtime expectedShapeSha256) is rejected
        final Path fixtureFile = shapesDir.resolve("tamper-sample.json");
        final String driftedFixture = Files.readString(fixtureFile).replace("\"op:96\"", "\"op:100\"");
        Files.writeString(fixtureFile, driftedFixture);
        final var driftResult = BytecodeContractJarVerifier.verifyInventories(
                originalJars, List.of(contractFile), shapesDir, Set.of(), resolver);
        assertFalse(driftResult.isSuccess(), "Expected drifted shape fixture to fail verification");
        assertTrue(
                driftResult.formatFailureSummary().contains("expectedShapeSha256 drift"),
                driftResult.formatFailureSummary());
    }

    @Test
    void verifiesDefaultPackageAndJpLive2dHostClassesFailClosedAndSkipsExternalDependencies() throws Exception {
        final ClassWriter tOriginal = new ClassWriter(0);
        tOriginal.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        tOriginal.visitField(Opcodes.ACC_PUBLIC, "f", "LR;", null, null).visitEnd();
        final var tOrigMethod = tOriginal.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "a", "()V", null, null);
        tOrigMethod.visitCode();
        tOrigMethod.visitInsn(Opcodes.NOP);
        tOrigMethod.visitInsn(Opcodes.RETURN);
        tOrigMethod.visitMaxs(0, 1);
        tOrigMethod.visitEnd();
        tOriginal.visitEnd();

        final ClassWriter tTampered = new ClassWriter(0);
        tTampered.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "T", null, "java/lang/Object", null);
        tTampered.visitField(Opcodes.ACC_PUBLIC, "f", "LR;", null, null).visitEnd();
        final var tTampMethod = tTampered.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "a", "()V", null, null);
        tTampMethod.visitCode();
        tTampMethod.visitInsn(Opcodes.RETURN);
        tTampMethod.visitMaxs(0, 1);
        tTampMethod.visitEnd();
        tTampered.visitEnd();

        final byte[] rBytes = generateClassBytes("R", Map.of("b", "()V"));
        final byte[] jpLive2dBytes = generateClassBytes("jp/live2d/util/Bridge", Map.of("ping", "()V"));

        final Map<String, HostTableJarVerifier.JarInventory> validJars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("T", "R", "jp/live2d/util/Bridge"),
                        Map.of(
                                "T", tOriginal.toByteArray(),
                                "R", rBytes,
                                "jp/live2d/util/Bridge", jpLive2dBytes)));

        final Path contractsDir = tempDir.resolve("dp-contracts");
        Files.createDirectories(contractsDir);
        final Path validContract = contractsDir.resolve("dp-valid.json");
        Files.writeString(validContract, """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "dp-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "methods": {
                    "defaultPkgMethod": {
                      "owner": "T",
                      "method": "a",
                      "descriptor": "()V",
                      "referencedFields": [
                        { "owner": "T", "name": "f", "descriptor": "LR;" }
                      ],
                      "referencedCallees": [
                        { "owner": "R", "method": "b", "descriptor": "()V" }
                      ]
                    },
                    "jpLive2dMethod": {
                      "owner": "jp/live2d/util/Bridge",
                      "method": "ping",
                      "descriptor": "()V"
                    },
                    "externalJogl": {
                      "owner": "com/jogamp/opengl/GL2",
                      "method": "glFinish",
                      "descriptor": "()V"
                    },
                    "externalFlatLaf": {
                      "owner": "com/formdev/flatlaf/FlatLaf",
                      "method": "setup",
                      "descriptor": "()Z"
                    }
                  }
                }
                """);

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
        BytecodeContractShapeMaterializer.materializeDirectory(contractsDir, shapesDir, validJars, resolver);

        final var validResult = BytecodeContractJarVerifier.verifyInventories(
                validJars, List.of(validContract), shapesDir, Set.of(), resolver);
        assertTrue(validResult.isSuccess(), validResult.formatFailureSummary());
        assertEquals(2, validResult.concreteChecksPerformed());
        assertEquals(2, validResult.nonHostSkipped());
        assertTrue(validResult.missingExpectedShapeEntries().isEmpty());

        // Tampering T.a bytecode shape must fail closed
        final Map<String, HostTableJarVerifier.JarInventory> tamperedJars = Map.of(
                "5.3.05",
                HostTableJarVerifier.JarInventory.fromClassesAndBytecode(
                        Set.of("T", "R", "jp/live2d/util/Bridge"),
                        Map.of(
                                "T", tTampered.toByteArray(),
                                "R", rBytes,
                                "jp/live2d/util/Bridge", jpLive2dBytes)));
        final var tamperedResult = BytecodeContractJarVerifier.verifyInventories(
                tamperedJars, List.of(validContract), shapesDir, Set.of(), resolver);
        assertFalse(tamperedResult.isSuccess(), "Expected tampered default-package method shape to fail");
        assertTrue(
                tamperedResult.formatFailureSummary().contains("T.a()V expectedShape mismatch"),
                tamperedResult.formatFailureSummary());

        // Renaming/deleting default-package owner (T -> ZZ) in main entry, referencedFields, and referencedCallees
        // must fail closed rather than silently counting as nonHostSkipped.
        final Path missingDefaultPkgContract = writeFile("dp-missing.json", """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "dp-missing",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "methods": {
                    "missingOwner": {
                      "owner": "ZZ",
                      "method": "a",
                      "descriptor": "()V"
                    },
                    "missingRefs": {
                      "owner": "T",
                      "method": "a",
                      "descriptor": "()V",
                      "referencedFields": [
                        { "owner": "ZZ", "name": "f", "descriptor": "LR;" }
                      ],
                      "referencedCallees": [
                        { "owner": "YY", "method": "b", "descriptor": "()V" }
                      ]
                    }
                  }
                }
                """);
        final var missingResult = BytecodeContractJarVerifier.verifyInventories(
                validJars, List.of(missingDefaultPkgContract), null, Set.of(), resolver);
        assertFalse(missingResult.isSuccess(), "Expected missing default-package host classes to fail");
        assertEquals(0, missingResult.nonHostSkipped());
        final String missingSummary = missingResult.formatFailureSummary();
        assertTrue(missingSummary.contains("ZZ"), missingSummary);
        assertTrue(missingSummary.contains("referencedField ZZ.f:LR; (owner missing)"), missingSummary);
        assertTrue(missingSummary.contains("referencedCallee YY.b()V (owner missing)"), missingSummary);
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
