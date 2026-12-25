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
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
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

        final String slottedFullWildcardVerifiedJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "slotted-wildcard-verified",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "default": {
                      "owner": "*",
                      "method": "*",
                      "descriptor": "*",
                      "hostSlots": { "self": 0 },
                      "scratchSlots": { "budget": 4, "safetyMargin": 2 },
                      "expectedShape": ["access:1"]
                    }
                  }
                }
                """;
        assertThrows(
                IllegalStateException.class,
                () -> BytecodeContractTable.parse(slottedFullWildcardVerifiedJson, "slotted-wildcard-verified"));
    }

    @Test
    void expandsCatalogAliasAndTargetTableReferencesPerVersionAndFailsClosedOnUnknownReference() {
        final BytecodeContractTable.ReferenceResolver resolver = new BytecodeContractTable.ReferenceResolver() {
            @Override
            public List<String> reviewedVersions() {
                return List.of("5.2.03", "5.3.00");
            }

            @Override
            public java.util.Map<String, String> resolveCatalogAlias(final String alias) {
                if ("demo.host".equals(alias)) {
                    return java.util.Map.of(
                            "5.2.03", "com/live2d/cubism/LegacyHost",
                            "5.3.00", "com/live2d/cubism/NewHost");
                }
                throw new IllegalStateException("Unknown catalog alias: " + alias);
            }

            @Override
            public java.util.Map<String, String> resolveTargetTableValue(final String tableId, final String key) {
                if ("demo-targets".equals(tableId) && "entryMethod".equals(key)) {
                    return java.util.Map.of("5.2.03", "oldRun", "5.3.00", "newRun");
                }
                if ("demo-targets".equals(tableId) && "entryDesc".equals(key)) {
                    return java.util.Map.of("5.2.03", "(I)V", "5.3.00", "(J)V");
                }
                throw new IllegalStateException("Unknown target table ref: " + tableId + "#" + key);
            }
        };

        final String json = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "symbolic-ref-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.2-5.3",
                  "methods": {
                    "entry": {
                      "owner": "@demo.host",
                      "method": "@targetTable:demo-targets#entryMethod",
                      "descriptor": "@targetTable:demo-targets#entryDesc"
                    }
                  }
                }
                """;
        final BytecodeContractTable.BytecodeContract contract =
                BytecodeContractTable.parse(json, "symbolic-ref-test", resolver, java.util.Set.of());
        final BytecodeContractTable.MethodContract v52 = contract.method("entry", "5.2.03");
        assertEquals("com/live2d/cubism/LegacyHost", v52.owner());
        assertEquals("oldRun", v52.method());
        assertEquals("(I)V", v52.descriptor());

        final BytecodeContractTable.MethodContract v53 = contract.method("entry", "5.3.00");
        assertEquals("com/live2d/cubism/NewHost", v53.owner());
        assertEquals("newRun", v53.method());
        assertEquals("(J)V", v53.descriptor());

        final String unknownRefJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "unknown-ref-test",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "methods": {
                    "entry": {
                      "owner": "@does.not.exist",
                      "method": "run",
                      "descriptor": "()V"
                    }
                  }
                }
                """;
        assertThrows(
                IllegalStateException.class,
                () -> BytecodeContractTable.parse(unknownRefJson, "unknown-ref-test", resolver, java.util.Set.of()));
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
        final java.util.Set<String> baselineFullWildcards = BytecodeContractTable.defaultFullWildcardBaseline();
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
            for (final BytecodeContractTable.MethodContract method :
                    loaded.methods().values()) {
                final String entryId = contractId + "#" + method.id();
                assertTrue(
                        !BytecodeContractTable.isVacuous(method) || baselineFullWildcards.contains(entryId),
                        "VERIFIED contract method " + entryId
                                + " must not be a full wildcard unless explicitly registered in ratchet baseline");
            }
        }
    }
}
