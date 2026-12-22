package dev.turboism.mapping.schema;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.schema.SchemaValidationError;
import java.util.List;
import org.junit.jupiter.api.Test;

class MappingPackValidatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final MappingPackValidator validator = new MappingPackValidator();

    @Test
    void admitsVerifiedPackWithValidProvenanceAndContracts() throws Exception {
        final JsonNode root = MAPPER.readTree("""
                {
                  "format": "turboism.mapping.pack",
                  "schemaVersion": 1,
                  "status": "VERIFIED",
                  "source": "static-verifier",
                  "cubismVersion": "5.3.02",
                  "provenance": {
                    "verifiedBy": "ci-verifier",
                    "verifiedAt": "2026-04-01T12:00:00Z",
                    "artifactSha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                  },
                  "bytecodeContracts": ["render-pass-traversal", "animation-acceleration"],
                  "entries": [
                    {
                      "kind": "method",
                      "runtime": "a.b.c",
                      "named": "Project.activeModel",
                      "confidence": "high",
                      "status": "VERIFIED"
                    }
                  ]
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(root, "verified.json");
        assertTrue(errors.isEmpty(), "Expected no errors but got: " + errors);
    }

    @Test
    void rejectsVerifiedPackMissingProvenanceOrContracts() throws Exception {
        final JsonNode root = MAPPER.readTree("""
                {
                  "format": "turboism.mapping.pack",
                  "schemaVersion": 1,
                  "status": "VERIFIED",
                  "source": "static-verifier",
                  "cubismVersion": "5.3.02",
                  "entries": [
                    {
                      "kind": "method",
                      "runtime": "a.b.c",
                      "confidence": "high"
                    }
                  ]
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(root, "missing.json");
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("MAPPING_PACK_VERIFIED_MISSING_PROVENANCE")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("MAPPING_PACK_VERIFIED_MISSING_CONTRACTS")));
    }

    @Test
    void rejectsVerifiedPackWithLowConfidenceOrUnverifiedEntry() throws Exception {
        final JsonNode root = MAPPER.readTree("""
                {
                  "format": "turboism.mapping.pack",
                  "schemaVersion": 1,
                  "status": "VERIFIED",
                  "source": "static-verifier",
                  "cubismVersion": "5.3.02",
                  "provenance": {
                    "verifiedBy": "ci-verifier",
                    "verifiedAt": "not-a-timestamp",
                    "artifactSha256": "bad-sha"
                  },
                  "bytecodeContracts": ["INVALID ID"],
                  "entries": [
                    {
                      "kind": "method",
                      "runtime": "a.b.c",
                      "confidence": "inferred",
                      "status": "DRAFT"
                    }
                  ]
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(root, "bad-verified.json");
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("MAPPING_PACK_VERIFIED_BAD_PROVENANCE")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("MAPPING_PACK_VERIFIED_BAD_CONTRACT_REF")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("MAPPING_PACK_VERIFIED_ENTRY_LOW_CONFIDENCE")));
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("MAPPING_PACK_VERIFIED_ENTRY_BAD_STATUS")));
    }

    @Test
    void continuesToAcceptDraftAndQuarantinePacks() throws Exception {
        final JsonNode draft = MAPPER.readTree("""
                {
                  "format": "turboism.mapping.pack",
                  "schemaVersion": 1,
                  "status": "DRAFT",
                  "source": "legacy-readonly",
                  "cubismVersion": "5.3.02",
                  "entries": [
                    { "kind": "method", "runtime": "a.b.c", "confidence": "inferred" }
                  ]
                }
                """);
        assertTrue(validator.validate(draft, "draft.json").isEmpty());
    }
}
