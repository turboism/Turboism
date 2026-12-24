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
}
