package dev.turboism.mapping.schema;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.schema.SchemaValidationError;
import java.util.List;
import org.junit.jupiter.api.Test;

class BytecodeContractValidatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final BytecodeContractValidator validator = new BytecodeContractValidator();

    @Test
    void acceptsValidContractWithOverridesAndSlots() throws Exception {
        final JsonNode root = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "sample-contract",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "target": {
                      "owner": "com/example/Target",
                      "method": "run",
                      "descriptor": "(I)V",
                      "hostSlots": { "self": 0, "arg": 1 },
                      "scratchSlots": {
                        "budget": 6,
                        "safetyMargin": 2,
                        "names": ["tmpA", "tmpB"],
                        "slotGroups": { "pair": [0, 1] }
                      },
                      "expectedShape": ["access:1", "op:177"],
                      "overrides": {
                        "5.3.04": {
                          "hostSlots": { "self": 0, "arg": 2 }
                        }
                      }
                    }
                  },
                  "metadata": { "note": "ok" }
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(root, "sample.json");
        assertTrue(errors.isEmpty(), "Expected no errors but got: " + errors);
    }

    @Test
    void rejectsWrongSchemaVersionAndUnknownFields() throws Exception {
        final JsonNode root = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 2,
                  "contractId": "sample-contract",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "extra": 123,
                  "methods": {
                    "target": { "method": "run", "descriptor": "()V" }
                  }
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(root, "bad.json");
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_SCHEMA_VERSION")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_UNKNOWN_FIELD")));
    }

    @Test
    void rejectsInvalidStatusAndNegativeHostAndScratchSlots() throws Exception {
        final JsonNode root = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "INVALID_ID",
                  "status": "UNKNOWN",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "target": {
                      "method": "run",
                      "descriptor": "()V",
                      "hostSlots": { "self": -1 },
                      "scratchSlots": { "budget": -2, "safetyMargin": -1 },
                      "expectedShape": []
                    }
                  }
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(root, "invalid.json");
        assertFalse(errors.isEmpty());
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_ID")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_STATUS")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_HOST_SLOTS")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_SHAPE")));
    }

    @Test
    void rejectsVacuousVerifiedWildcardStubButAllowsDraftStub() throws Exception {
        final JsonNode verifiedStub = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "vacuous-stub",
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
                """);
        final List<SchemaValidationError> verifiedErrors = validator.validate(verifiedStub, "vacuous.json");
        assertTrue(
                verifiedErrors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_VACUOUS")),
                "Expected BYTECODE_CONTRACT_VACUOUS but got: " + verifiedErrors);

        final JsonNode draftStub = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "draft-stub",
                  "status": "DRAFT",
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
                """);
        final List<SchemaValidationError> draftErrors = validator.validate(draftStub, "draft.json");
        assertTrue(draftErrors.isEmpty(), "Expected DRAFT stub to validate cleanly but got: " + draftErrors);
    }
}
