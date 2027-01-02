package dev.turboism.mapping.schema;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.schema.SchemaValidationError;
import java.util.List;
import java.util.Set;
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

    @Test
    void acceptsValidVersionBoundariesAndNullOverridesAndRejectsMalformedBoundaries() throws Exception {
        final JsonNode valid = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "bounded-contract",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "supportedSince": "5.3.00",
                  "supportedRange": "5.3.00..5.3.05",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/example/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "supportedSince": "5.3.00",
                      "overrides": {
                        "5.0.00..5.2.03": null,
                        "5.3.01": { "descriptor": "(I)V" }
                      }
                    }
                  }
                }
                """);
        final List<SchemaValidationError> validErrors = validator.validate(valid, "bounded.json");
        assertTrue(validErrors.isEmpty(), "Expected no errors but got: " + validErrors);

        final JsonNode invalid = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "bad-bounds",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3",
                  "supportedSince": "5.3",
                  "supportedRange": "5.3.05..5.3.00",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/example/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "supportedRange": "not-a-range",
                      "overrides": {
                        "bad-key": null
                      }
                    }
                  }
                }
                """);
        final List<SchemaValidationError> invalidErrors = validator.validate(invalid, "bad-bounds.json");
        assertTrue(
                invalidErrors.stream()
                                .filter(e -> e.code().equals("BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY"))
                                .count()
                        >= 4,
                "Expected 4+ BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY errors but got: " + invalidErrors);
    }

    @Test
    void acceptsCatalogAliasAndTargetTableReferencesAndRejectsMalformedSyntax() throws Exception {
        final JsonNode valid = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "ref-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "target": {
                      "owner": "@cubism.view.updater",
                      "method": "@targetTable:render-pass-traversal#drawMethod",
                      "descriptor": "@targetTable:render-pass-traversal#drawDesc",
                      "overrides": {
                        "5.0.00..5.0.06": {
                          "owner": "@targetTable:render-pass-traversal#legacyOwner"
                        }
                      }
                    }
                  }
                }
                """);
        final List<SchemaValidationError> validErrors = validator.validate(valid, "ref-valid.json");
        assertTrue(validErrors.isEmpty(), "Expected no errors but got: " + validErrors);

        final JsonNode malformed = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "ref-bad",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.02",
                  "methods": {
                    "target": {
                      "owner": "@bad alias",
                      "method": "@targetTable:missing-hash",
                      "descriptor": "@targetTable:table#"
                    }
                  }
                }
                """);
        final List<SchemaValidationError> badErrors = validator.validate(malformed, "ref-bad.json");
        assertTrue(
                badErrors.stream()
                                .filter(e -> e.code().equals("BYTECODE_CONTRACT_BAD_REFERENCE"))
                                .count()
                        == 3,
                "Expected 3 BYTECODE_CONTRACT_BAD_REFERENCE errors but got: " + badErrors);
    }

    @Test
    void rejectsUnregisteredAllWildcardVerifiedEntryEvenWithSlotsOrShapeButAllowsBaselineExempted() throws Exception {
        final JsonNode unregistered = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "new-wildcard-contract",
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
                """);
        final List<SchemaValidationError> errors = validator.validate(unregistered, "unregistered.json");
        assertTrue(
                errors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_WILDCARD_UNREGISTERED")),
                "Expected BYTECODE_CONTRACT_WILDCARD_UNREGISTERED but got: " + errors);

        final BytecodeContractValidator baselineValidator =
                new BytecodeContractValidator(Set.of("new-wildcard-contract#default"));
        final List<SchemaValidationError> exemptedErrors = baselineValidator.validate(unregistered, "exempted.json");
        assertTrue(exemptedErrors.isEmpty(), "Expected baseline-registered entry to pass: " + exemptedErrors);
    }

    @Test
    void validatesAccessModifiersAndReferencedFieldsAndCalleesAndRejectsMalformedEntries() throws Exception {
        final JsonNode valid = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "access-and-refs-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "dispatch": {
                      "owner": "com/live2d/cubism/doc/webSocket/l",
                      "method": "a",
                      "descriptor": "(Ljava/lang/String;Lorg/java_websocket/WebSocket;)V",
                      "requiredAccess": ["private", "final"],
                      "forbiddenAccess": ["static", "abstract", "native"],
                      "referencedFields": [
                        {
                          "owner": "com/live2d/cubism/Example",
                          "name": "window",
                          "descriptor": "Lcom/live2d/ui/window/V;"
                        }
                      ],
                      "referencedCallees": [
                        {
                          "owner": "@cubism.example.callee",
                          "method": "@targetTable:example#helper",
                          "descriptor": "()V"
                        }
                      ]
                    }
                  }
                }
                """);
        final List<SchemaValidationError> validErrors = validator.validate(valid, "access-valid.json");
        assertTrue(validErrors.isEmpty(), "Expected valid access/ref contract to pass: " + validErrors);

        final JsonNode invalid = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "access-and-refs-bad",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "dispatch": {
                      "owner": "com/live2d/cubism/doc/webSocket/l",
                      "method": "a",
                      "descriptor": "()V",
                      "requiredAccess": ["private", "bogus"],
                      "forbiddenAccess": ["private"],
                      "referencedFields": [
                        {
                          "owner": "com/live2d/cubism/Example",
                          "name": "",
                          "extra": "nope"
                        }
                      ],
                      "referencedCallees": "not-an-array"
                    }
                  }
                }
                """);
        final List<SchemaValidationError> badErrors = validator.validate(invalid, "access-bad.json");
        assertTrue(
                badErrors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_ACCESS")),
                "Expected BYTECODE_CONTRACT_BAD_ACCESS: " + badErrors);
        assertTrue(
                badErrors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_MEMBER_REF")),
                "Expected BYTECODE_CONTRACT_BAD_MEMBER_REF: " + badErrors);
        assertTrue(
                badErrors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_UNKNOWN_FIELD")),
                "Expected BYTECODE_CONTRACT_UNKNOWN_FIELD: " + badErrors);
    }

    @Test
    void validatesExpectedShapeSha256FormatOverridesAndConsistencyWithExpectedShape() throws Exception {
        final String validDigest = dev.turboism.mapping.verification.contract.BytecodeContractTable.digestShape(
                List.of("access:1", "op:177"));
        final String overrideDigest = dev.turboism.mapping.verification.contract.BytecodeContractTable.digestShape(
                List.of("access:1", "op:4", "op:172"));

        final JsonNode validDigestOnly = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "digest-only-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "expectedShapeSha256": "%s",
                      "overrides": {
                        "5.0.00..5.0.06": {
                          "expectedShapeSha256": "%s"
                        }
                      }
                    }
                  }
                }
                """.formatted(validDigest, overrideDigest));
        final List<SchemaValidationError> validErrors = validator.validate(validDigestOnly, "digest-valid.json");
        assertTrue(validErrors.isEmpty(), "Expected digest-only contract to pass: " + validErrors);

        final JsonNode validBothConsistent = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "digest-both-valid",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "expectedShape": ["access:1", "op:177"],
                      "expectedShapeSha256": "%s"
                    }
                  }
                }
                """.formatted(validDigest));
        final List<SchemaValidationError> bothErrors = validator.validate(validBothConsistent, "digest-both.json");
        assertTrue(
                bothErrors.isEmpty(), "Expected consistent expectedShape + expectedShapeSha256 to pass: " + bothErrors);

        final JsonNode invalidFormat = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "digest-bad-format",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "expectedShapeSha256": "NOT_A_VALID_SHA256"
                    }
                  }
                }
                """);
        final List<SchemaValidationError> formatErrors = validator.validate(invalidFormat, "digest-bad.json");
        assertTrue(
                formatErrors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_SHAPE")),
                "Expected BYTECODE_CONTRACT_BAD_SHAPE for malformed digest: " + formatErrors);

        final JsonNode inconsistent = MAPPER.readTree("""
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "digest-inconsistent",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.05",
                  "methods": {
                    "target": {
                      "owner": "com/live2d/cubism/Target",
                      "method": "run",
                      "descriptor": "()V",
                      "expectedShape": ["access:1", "op:177"],
                      "expectedShapeSha256": "%s"
                    }
                  }
                }
                """.formatted(overrideDigest));
        final List<SchemaValidationError> mismatchErrors = validator.validate(inconsistent, "digest-mismatch.json");
        assertTrue(
                mismatchErrors.stream().anyMatch(e -> e.code().equals("BYTECODE_CONTRACT_BAD_SHAPE")),
                "Expected BYTECODE_CONTRACT_BAD_SHAPE for inconsistent digest: " + mismatchErrors);
    }
}
