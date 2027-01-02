package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.mapping.schema.BytecodeContractValidator;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class BytecodeContractTableTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void parsesAndResolvesVersionOverrides() {
        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "override-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "draw": {
                      "owner": "com/example/Draw",
                      "method": "a",
                      "descriptor": "(I)V",
                      "hostSlots": { "self": 0, "ctx": 1 },
                      "scratchSlots": { "budget": 4, "safetyMargin": 2, "names": ["x", "y"] },
                      "expectedShape": ["access:1", "op:177"],
                      "overrides": {
                        "5.3.04": {
                          "hostSlots": { "self": 0, "ctx": 3 },
                          "scratchSlots": { "budget": 8, "safetyMargin": 4 }
                        }
                      }
                    }
                  }
                }
                """;
        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(json, "override-test");
        final BytecodeContractTable.MethodContract base = contract.method("draw");
        assertEquals(1, base.hostSlot("ctx"));
        assertEquals(4, base.scratchSlots().budget());
        assertEquals(2, base.scratchSlots().safetyMargin());
        assertTrue(base.hasExpectedShape());
        assertEquals(List.of("access:1", "op:177"), base.expectedShape());

        final BytecodeContractTable.MethodContract v5304 = contract.method("draw", "5.3.04");
        assertEquals(3, v5304.hostSlot("ctx"));
        assertEquals(8, v5304.scratchSlots().budget());
        assertEquals(4, v5304.scratchSlots().safetyMargin());
    }

    @Test
    void parsesVersionBoundariesRangeOverridesAndNullUnsupportedMarkers() {
        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "boundary-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "supportedSince": "5.1.00",
                  "methods": {
                    "only53": {
                      "owner": "com/example/NewOnly",
                      "method": "run",
                      "descriptor": "()V",
                      "supportedRange": "5.3.00..5.3.05",
                      "overrides": {
                        "5.3.00..5.3.02": {
                          "descriptor": "(I)V"
                        },
                        "5.3.05": null
                      }
                    }
                  }
                }
                """;
        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(json, "boundary-test");
        assertFalse(contract.supportsVersion("5.0.06"));
        assertTrue(contract.supportsVersion("5.1.00"));
        assertTrue(contract.supportsVersion("5.3.05"));

        final BytecodeContractTable.MethodContract method = contract.method("only53");
        assertFalse(method.supportsVersion("5.2.03"));
        assertTrue(method.supportsVersion("5.3.00"));
        assertTrue(method.supportsVersion("5.3.04"));
        assertFalse(method.supportsVersion("5.3.05"));
        assertEquals("(I)V", method.forVersion("5.3.01").descriptor());
        assertEquals("()V", method.forVersion("5.3.04").descriptor());

        final String badRangeJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "bad-range",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "supportedRange": "5.3.05..5.3.00",
                  "methods": { "m": { "method": "a", "descriptor": "()V" } }
                }
                """;
        assertThrows(IllegalStateException.class, () -> BytecodeContractTable.parse(badRangeJson, "bad-range"));
    }

    @Test
    void failsClosedOnMissingOrUnverifiedOrMismatchedContract() {
        assertThrows(IllegalStateException.class, () -> BytecodeContractTable.load("does-not-exist-xyz"));

        final String draftJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "draft-test",
                  "status": "DRAFT",
                  "cubismVersion": "5.3.02",
                  "methods": { "m": { "method": "a", "descriptor": "()V" } }
                }
                """;
        assertThrows(IllegalStateException.class, () -> BytecodeContractTable.parse(draftJson, "draft-test"));

        final String wrongVersionJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 2,
                  "contractId": "wrong-version",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": { "m": { "method": "a", "descriptor": "()V" } }
                }
                """;
        assertThrows(IllegalStateException.class, () -> BytecodeContractTable.parse(wrongVersionJson, "wrong-version"));

        final String vacuousVerifiedJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "vacuous-verified",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "default": {
                      "owner": "*",
                      "method": "*",
                      "descriptor": "*",
                      "scratchSlots": { "budget": 0, "safetyMargin": 0 }
                    }
                  }
                }
                """;
        assertThrows(
                IllegalStateException.class,
                () -> BytecodeContractTable.parse(vacuousVerifiedJson, "vacuous-verified"));
    }

    @Test
    void cachesLoadedContracts() {
        final BytecodeContractTable.BytecodeContract first = BytecodeContractTable.load("render-pass-traversal");
        final BytecodeContractTable.BytecodeContract second = BytecodeContractTable.load("render-pass-traversal");
        assertSame(first, second);
    }

    @Test
    void allBundledBytecodeContractResourcesValidateAndLoad() throws Exception {
        final Path contractsDir = Paths.get("src/main/resources/dev/turboism/mapping/bytecode-contracts");
        assertTrue(Files.isDirectory(contractsDir), "Contracts resource directory must exist: " + contractsDir);
        assertFalse(
                Files.exists(contractsDir.resolve("reviewed-host-contract.json")),
                "Retired unused placeholder contract reviewed-host-contract.json must not exist");
        final BytecodeContractValidator validator = new BytecodeContractValidator();
        final List<Path> files;
        try (Stream<Path> stream = Files.list(contractsDir)) {
            files = stream.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        assertFalse(files.isEmpty(), "Expected bundled bytecode contract JSON resources");
        for (final Path file : files) {
            final String fileName = file.getFileName().toString();
            final String contractId = fileName.substring(0, fileName.length() - ".json".length());
            final JsonNode root = MAPPER.readTree(file.toFile());
            final List<SchemaValidationError> errors = validator.validate(root, file.toString());
            assertTrue(errors.isEmpty(), "Schema validation failed for " + fileName + ": " + errors);
            final String declaredStatus = root.path("status").asText("");
            assertEquals(
                    BytecodeContractTable.VERIFIED_STATUS,
                    declaredStatus,
                    "Bundled contract " + fileName + " must be VERIFIED (found status=" + declaredStatus + ")");
            final BytecodeContractTable.BytecodeContract loaded = BytecodeContractTable.load(contractId);
            assertEquals(contractId, loaded.contractId());
            assertEquals(BytecodeContractTable.VERIFIED_STATUS, loaded.status());
            assertFalse(loaded.methods().isEmpty());
            final boolean hasConcreteOrConstrained =
                    loaded.methods().values().stream().anyMatch(m -> !BytecodeContractTable.isVacuous(m));
            assertTrue(
                    hasConcreteOrConstrained,
                    "VERIFIED contract " + fileName
                            + " must declare at least one concrete target signature or explicit slot constraint");
        }
    }

    @Test
    void resolvesCatalogAliasAndTargetTableReferencesPerVersionAndFailsClosedOnUnresolved() {
        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "ref-resolve-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "methods": {
                    "target": {
                      "owner": "@cubism.sample.owner",
                      "method": "@targetTable:sample-table#methodName",
                      "descriptor": "@targetTable:sample-table#methodDesc",
                      "overrides": {
                        "5.2.03": {
                          "method": "legacyRun"
                        }
                      }
                    }
                  }
                }
                """;
        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(json, "ref-resolve-test");
        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public Optional<String> resolveCatalogClass(final String alias, final String cubismVersion) {
                if (!"cubism.sample.owner".equals(alias)) {
                    return Optional.empty();
                }
                return Optional.of(
                        "5.2.03".equals(cubismVersion)
                                ? "com/live2d/cubism/LegacyOwner"
                                : "com/live2d/cubism/NewOwner");
            }

            @Override
            public Optional<String> resolveTargetTableValue(
                    final String tableId, final String cubismVersion, final String key) {
                if (!"sample-table".equals(tableId)) {
                    return Optional.empty();
                }
                if ("methodName".equals(key)) {
                    return Optional.of("runNew");
                }
                if ("methodDesc".equals(key)) {
                    return Optional.of("5.2.03".equals(cubismVersion) ? "(I)V" : "(J)V");
                }
                return Optional.empty();
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.2.03", "5.3.00");
            }
        };

        final BytecodeContractTable.MethodContract v5203 =
                contract.method("target").forVersion("5.2.03", resolver);
        assertEquals("com/live2d/cubism/LegacyOwner", v5203.owner());
        assertEquals("legacyRun", v5203.method());
        assertEquals("(I)V", v5203.descriptor());

        final BytecodeContractTable.MethodContract v5300 =
                contract.method("target").forVersion("5.3.00", resolver);
        assertEquals("com/live2d/cubism/NewOwner", v5300.owner());
        assertEquals("runNew", v5300.method());
        assertEquals("(J)V", v5300.descriptor());

        final BytecodeContractTable.ReferenceResolver emptyResolver = new BytecodeContractTable.ReferenceResolver() {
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
                return List.of("5.3.00");
            }
        };
        assertThrows(
                IllegalStateException.class, () -> contract.method("target").forVersion("5.3.00", emptyResolver));
    }

    @Test
    void rejectsUnregisteredAllWildcardVerifiedContractEvenWithSlotsAndAllowsBaselineExempted() {
        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "strict-wildcard-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "default": {
                      "owner": "*",
                      "method": "*",
                      "descriptor": "*",
                      "hostSlots": { "this": 0 },
                      "scratchSlots": { "budget": 4, "safetyMargin": 0 },
                      "expectedShape": ["op:177"]
                    }
                  }
                }
                """;
        assertThrows(IllegalStateException.class, () -> BytecodeContractTable.parse(json, "strict-wildcard-test"));
        final BytecodeContractTable.BytecodeContract exempted =
                BytecodeContractTable.parse(json, "strict-wildcard-test", Set.of("strict-wildcard-test#default"));
        assertEquals("strict-wildcard-test", exempted.contractId());
    }

    @Test
    void allBundledContractReferencesResolveAcrossEveryReviewedCubismVersion() throws Exception {
        final Path contractsDir = Paths.get("src/main/resources/dev/turboism/mapping/bytecode-contracts");
        final List<String> versions = ReviewedResourceTable.reviewedVersions();
        assertFalse(versions.isEmpty(), "Expected reviewed Cubism versions");

        final List<Path> files;
        try (Stream<Path> stream = Files.list(contractsDir)) {
            files = stream.filter(p -> p.toString().endsWith(".json")).sorted().toList();
        }
        int resolvedRefs = 0;
        for (final Path file : files) {
            final String fileName = file.getFileName().toString();
            final String contractId = fileName.substring(0, fileName.length() - ".json".length());
            final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.load(contractId);
            for (final Map.Entry<String, BytecodeContractTable.MethodContract> entry :
                    contract.methods().entrySet()) {
                final BytecodeContractTable.MethodContract base = entry.getValue();
                for (final String version : versions) {
                    if (!contract.supportsVersion(version) || !base.supportsVersion(version)) {
                        continue;
                    }
                    final BytecodeContractTable.MethodContract resolved = base.forVersion(version);
                    assertFalse(
                            BytecodeContractTable.isReference(resolved.owner()),
                            "Unresolved owner ref in " + contractId + "#" + entry.getKey() + " @ " + version);
                    assertFalse(
                            BytecodeContractTable.isReference(resolved.method()),
                            "Unresolved method ref in " + contractId + "#" + entry.getKey() + " @ " + version);
                    assertFalse(
                            BytecodeContractTable.isReference(resolved.descriptor()),
                            "Unresolved descriptor ref in " + contractId + "#" + entry.getKey() + " @ " + version);
                    for (final BytecodeContractTable.FieldReference field : resolved.referencedFields()) {
                        assertFalse(
                                BytecodeContractTable.isReference(field.owner())
                                        || BytecodeContractTable.isReference(field.name())
                                        || BytecodeContractTable.isReference(field.descriptor()),
                                "Unresolved referencedField in " + contractId + "#" + entry.getKey() + " @ " + version);
                    }
                    for (final BytecodeContractTable.CalleeReference callee : resolved.referencedCallees()) {
                        assertFalse(
                                BytecodeContractTable.isReference(callee.owner())
                                        || BytecodeContractTable.isReference(callee.method())
                                        || BytecodeContractTable.isReference(callee.descriptor()),
                                "Unresolved referencedCallee in " + contractId + "#" + entry.getKey() + " @ "
                                        + version);
                    }
                    if (BytecodeContractTable.isReference(base.owner())
                            || BytecodeContractTable.isReference(base.method())
                            || BytecodeContractTable.isReference(base.descriptor())) {
                        resolvedRefs++;
                    }
                }
            }
        }
        assertTrue(resolvedRefs > 0, "Expected migrated bundled contracts to use @-references");
    }

    @Test
    void parsesAccessModifiersAndResolvesReferencedFieldsAndCallees() {
        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "access-ref-table",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "requiredAccess": ["private", "final"],
                      "forbiddenAccess": ["static", "native"],
                      "referencedFields": [
                        {
                          "owner": "@cubism.target.owner",
                          "name": "@targetTable:sample#fieldName",
                          "descriptor": "@targetTable:sample#fieldDesc"
                        }
                      ],
                      "referencedCallees": [
                        {
                          "owner": "@cubism.target.callee",
                          "method": "@targetTable:sample#calleeMethod",
                          "descriptor": "()V"
                        }
                      ]
                    }
                  }
                }
                """;
        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(json, "access-ref-table");
        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public java.util.Optional<String> resolveCatalogClass(final String alias, final String version) {
                return switch (alias) {
                    case "cubism.target.owner" -> java.util.Optional.of("com/live2d/cubism/FieldOwner");
                    case "cubism.target.callee" -> java.util.Optional.of("com/live2d/cubism/CalleeOwner");
                    default -> java.util.Optional.empty();
                };
            }

            @Override
            public java.util.Optional<String> resolveTargetTableValue(
                    final String tableId, final String version, final String key) {
                if (!"sample".equals(tableId)) {
                    return java.util.Optional.empty();
                }
                return switch (key) {
                    case "fieldName" -> java.util.Optional.of("a");
                    case "fieldDesc" -> java.util.Optional.of("Lcom/live2d/ui/window/V;");
                    case "calleeMethod" -> java.util.Optional.of("b");
                    default -> java.util.Optional.empty();
                };
            }

            @Override
            public List<String> reviewedVersions() {
                return List.of("5.3.05");
            }
        };

        final BytecodeContractTable.MethodContract resolved =
                contract.method("target").forVersion("5.3.05", resolver);
        assertEquals(Set.of("private", "final"), resolved.requiredAccess());
        assertEquals(Set.of("static", "native"), resolved.forbiddenAccess());
        assertTrue(resolved.matchesAccess(0x0002 | 0x0010));
        assertFalse(resolved.matchesAccess(0x0001 | 0x0010));
        assertFalse(resolved.matchesAccess(0x0002 | 0x0010 | 0x0008));
        assertEquals(
                List.of(new BytecodeContractTable.FieldReference(
                        "com/live2d/cubism/FieldOwner", "a", "Lcom/live2d/ui/window/V;")),
                resolved.referencedFields());
        assertEquals(
                List.of(new BytecodeContractTable.CalleeReference("com/live2d/cubism/CalleeOwner", "b", "()V")),
                resolved.referencedCallees());
    }

    @Test
    void parsesExpectedShapeSha256OverridesMatchesObservedTokensAndRejectsTampering() {
        final List<String> baseTokens = List.of("access:1", "op:5", "op:172");
        final List<String> legacyTokens = List.of("access:1", "op:4", "op:172");
        final List<String> tamperedTokens = List.of("access:1", "op:6", "op:172");
        final String baseDigest = BytecodeContractTable.digestShape(baseTokens);
        final String legacyDigest = BytecodeContractTable.digestShape(legacyTokens);

        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "digest-table-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.0-5.3",
                  "methods": {
                    "compute": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "compute",
                      "descriptor": "()I",
                      "expectedShapeSha256": "%s",
                      "overrides": {
                        "5.0.00..5.0.06": {
                          "expectedShapeSha256": "%s"
                        }
                      }
                    }
                  }
                }
                """.formatted(baseDigest, legacyDigest);

        final BytecodeContractTable.BytecodeContract contract = BytecodeContractTable.parse(json, "digest-table-test");
        final BytecodeContractTable.MethodContract base = contract.method("compute");
        assertTrue(base.hasExpectedShape());
        assertTrue(base.expectedShape().isEmpty());
        assertEquals(baseDigest, base.expectedShapeSha256());
        assertEquals(baseDigest, base.effectiveExpectedShapeSha256());
        assertTrue(base.matchesExpectedShape(baseTokens));
        assertFalse(base.matchesExpectedShape(legacyTokens));
        assertTrue(base.matchesDeclaredExpectedShape("com/live2d/cubism/Target", "compute", "()I", baseTokens));
        assertTrue(base.matchesDeclaredExpectedShape("com/live2d/cubism/Target", "compute", "()I", legacyTokens));
        assertFalse(base.matchesDeclaredExpectedShape("com/live2d/cubism/Target", "compute", "()I", tamperedTokens));

        final BytecodeContractTable.MethodContract legacy = base.forVersion("5.0.03");
        assertTrue(legacy.hasExpectedShape());
        assertEquals(legacyDigest, legacy.effectiveExpectedShapeSha256());
        assertTrue(legacy.matchesExpectedShape(legacyTokens));
        assertFalse(legacy.matchesExpectedShape(baseTokens));

        final String inconsistentJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "digest-mismatch-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "compute": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "compute",
                      "descriptor": "()I",
                      "expectedShape": ["access:1", "op:5", "op:172"],
                      "expectedShapeSha256": "%s"
                    }
                  }
                }
                """.formatted(legacyDigest);
        assertThrows(
                IllegalStateException.class,
                () -> BytecodeContractTable.parse(inconsistentJson, "digest-mismatch-test"));
    }
}
