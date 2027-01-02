package dev.turboism.tests.schema;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.config.RuntimeConfigValidator;
import dev.turboism.core.descriptor.validation.PluginMetaValidator;
import dev.turboism.core.schema.JsonSchemaValidator;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.core.schema.dependency.DependencyValidator;
import dev.turboism.core.schema.diagnostic.DiagnosticReportValidator;
import dev.turboism.core.schema.permission.PermissionValidator;
import dev.turboism.core.schema.version.VersionRangeValidator;
import dev.turboism.mapping.draft.DraftMappingException;
import dev.turboism.mapping.draft.MappingReviewValidator;
import dev.turboism.mapping.draft.MappingUpdateCandidateValidator;
import dev.turboism.mapping.draft.MappingUpdateDiffValidator;
import dev.turboism.mapping.draft.StrictJson;
import dev.turboism.mapping.schema.BytecodeContractValidator;
import dev.turboism.mapping.schema.MappingPackValidator;
import dev.turboism.mapping.schema.ProfileValidator;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordValidator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Validates all schema fixtures against the runtime validators.
 */
class SchemaFixtureValidationTest {

    private static final Path FIXTURES = Paths.get(System.getProperty("projectRoot", System.getProperty("user.dir")))
            .resolve("testing/test-support/src/main/resources/fixtures/schema");

    private final ObjectMapper mapper = new ObjectMapper();

    @ParameterizedTest(name = "valid fixture: {0} ({1})")
    @CsvSource({
        "minimal.json, plugin-meta-v2, plugin-meta",
        "with-required-dependency.json, plugin-meta-v2, plugin-meta",
        "host-unsafe-permission.json, plugin-meta-v2, plugin-meta",
        "dialog-automate-permission.json, plugin-meta-v2, plugin-meta",
        "minimal.json, plugin-meta-v3, plugin-meta-v3",
        "with-tags.json, plugin-meta-v3, plugin-meta-v3",
        "empty-tags.json, plugin-meta-v3, plugin-meta-v3",
        "minimal.json, plugin-meta-v4, plugin-meta-v4",
        "empty-events.json, plugin-meta-v4, plugin-meta-v4",
        "legacy-event-abi.json, plugin-meta-v4, plugin-meta-v4",
        "minimal.json, plugin-meta-v5, plugin-meta-v5",
        "without-contracts.json, plugin-meta-v5, plugin-meta-v5",
        "required.json, dependency-v1, dependency",
        "half-open.json, version-range-v1, version-range",
        "context-menu-contribute.json, permission-v1, permission",
        "recent-file-read.json, permission-v1, permission",
        "recent-preview-contribute.json, permission-v1, permission",
        "menu.json, permission-v1, permission",
        "parameter-read.json, permission-v1, permission",
        "mesh-read.json, permission-v1, permission",
        "dialog-automate.json, permission-v1, permission",
        "cubism-edit.json, permission-v1, permission",
        "default.json, runtime-config-v1, runtime-config",
        "minimal.json, diagnostic-report-v1, diagnostic-report",
        "draft.json, mapping-pack-v1, mapping-pack",
        "verified.json, mapping-pack-v1, mapping-pack",
        "verified.json, bytecode-contract-v1, bytecode-contract",
        "cubism-5-3-02.json, profile-v1, profile",
        "cubism-5-3-02-low-risk.json, static-verification-record-v1, static-verification-record",
        "minimal.json, mapping-update-candidate-v1, mapping-update-candidate",
        "minimal.json, mapping-update-review-v1, mapping-update-review",
        "minimal.json, mapping-update-diff-v1, mapping-update-diff"
    })
    void validFixturesPass(String file, String dir, String type) throws Exception {
        Path path = FIXTURES.resolve(dir).resolve("valid").resolve(file);
        JsonNode root = parseFixture(type, path, "VALID_FIXTURE_INVALID_JSON");
        JsonSchemaValidator validator = validatorFor(type);
        List<SchemaValidationError> errors = validator.validate(root, path.toString());
        assertTrue(
                errors.isEmpty(),
                "Expected no errors for valid fixture " + dir + "/valid/" + file + " but got: " + errors);
    }

    @ParameterizedTest(name = "invalid fixture: {0} ({1})")
    @CsvSource({
        "unknown-field.json, plugin-meta-v2, plugin-meta, PLUGIN_META_UNKNOWN_FIELD",
        "v3-fields-in-v2.json, plugin-meta-v2, plugin-meta, PLUGIN_META_UNKNOWN_FIELD",
        "missing-category.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_MISSING",
        "malformed-category.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_CATEGORY",
        "short-category.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_CATEGORY",
        "malformed-tag.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_TAGS",
        "duplicate-tags.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_TAGS",
        "tag-overflow.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_TAGS",
        "wrong-type-category.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_CATEGORY",
        "non-array-tags.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_TAGS",
        "unknown-field.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_UNKNOWN_FIELD",
        "unsupported-schema-version.json, plugin-meta-v3, plugin-meta-v3, PLUGIN_META_BAD_SCHEMA_VERSION",
        "duplicate-event-export.json, plugin-meta-v4, plugin-meta-v4, PLUGIN_META_DUPLICATE_EVENT_EXPORT",
        "non-array-event-imports.json, plugin-meta-v4, plugin-meta-v4, PLUGIN_META_BAD_EVENT_IMPORTS",
        "v5-contracts-in-v4.json, plugin-meta-v4, plugin-meta-v4, PLUGIN_META_UNKNOWN_FIELD",
        "duplicate-event-contract.json, plugin-meta-v5, plugin-meta-v5, PLUGIN_META_DUPLICATE_EVENT_CONTRACT",
        "artifact-outside-contracts.json, plugin-meta-v5, plugin-meta-v5, PLUGIN_META_BAD_EVENT_CONTRACT_ARTIFACT",
        "contract-bad-sha256.json, plugin-meta-v5, plugin-meta-v5, PLUGIN_META_BAD_EVENT_ABI",
        "unknown-contract-field.json, plugin-meta-v5, plugin-meta-v5, PLUGIN_META_UNKNOWN_EVENT_CONTRACT_FIELD",
        "missing-entrypoints.json, plugin-meta-v2, plugin-meta, PLUGIN_META_MISSING",
        "bad-schema-version.json, plugin-meta-v2, plugin-meta, PLUGIN_META_BAD_SCHEMA_VERSION",
        "dependency-missing-version.json, plugin-meta-v2, plugin-meta, DEPENDENCY_MISSING_VERSION",
        "dependency-bad-type.json, plugin-meta-v2, plugin-meta, DEPENDENCY_BAD_TYPE",
        "dependency-bad-ordering.json, plugin-meta-v2, plugin-meta, DEPENDENCY_BAD_ORDERING",
        "unknown-field.json, dependency-v1, dependency, DEPENDENCY_UNKNOWN_FIELD",
        "missing-id.json, dependency-v1, dependency, DEPENDENCY_MISSING_ID",
        "bad-schema-version.json, dependency-v1, dependency, DEPENDENCY_BAD_SCHEMA_VERSION",
        "missing-range.json, version-range-v1, version-range, VERSION_RANGE_EMPTY",
        "unsupported-latest.json, version-range-v1, version-range, VERSION_RANGE_UNSUPPORTED",
        "closed-upper.json, version-range-v1, version-range, VERSION_RANGE_UNSUPPORTED",
        "unknown-field.json, permission-v1, permission, PERMISSION_UNKNOWN_FIELD",
        "missing-id.json, permission-v1, permission, PERMISSION_MISSING_ID",
        "bad-schema-version.json, permission-v1, permission, PERMISSION_BAD_SCHEMA_VERSION",
        "unknown-id.json, permission-v1, permission, PERMISSION_UNKNOWN_ID",
        "unknown-field.json, runtime-config-v1, runtime-config, RUNTIME_CONFIG_UNKNOWN_FIELD",
        "missing-worktreeId.json, runtime-config-v1, runtime-config, RUNTIME_CONFIG_MISSING",
        "bad-schema-version.json, runtime-config-v1, runtime-config, RUNTIME_CONFIG_BAD_SCHEMA_VERSION",
        "bad-max-log-storage-mib.json, runtime-config-v1, runtime-config, RUNTIME_CONFIG_BAD_LOG_STORAGE_LIMIT",
        "unknown-field.json, diagnostic-report-v1, diagnostic-report, DIAGNOSTIC_REPORT_UNKNOWN_FIELD",
        "missing-problems.json, diagnostic-report-v1, diagnostic-report, DIAGNOSTIC_REPORT_MISSING",
        "bad-schema-version.json, diagnostic-report-v1, diagnostic-report, DIAGNOSTIC_REPORT_BAD_SCHEMA_VERSION",
        "unknown-field.json, mapping-pack-v1, mapping-pack, MAPPING_PACK_UNKNOWN_FIELD",
        "missing-entries.json, mapping-pack-v1, mapping-pack, MAPPING_PACK_MISSING",
        "bad-schema-version.json, mapping-pack-v1, mapping-pack, MAPPING_PACK_BAD_SCHEMA_VERSION",
        "verified-missing-provenance.json, mapping-pack-v1, mapping-pack, MAPPING_PACK_VERIFIED_MISSING_PROVENANCE",
        "verified-missing-contracts.json, mapping-pack-v1, mapping-pack, MAPPING_PACK_VERIFIED_MISSING_CONTRACTS",
        "verified-bad-provenance.json, mapping-pack-v1, mapping-pack, MAPPING_PACK_VERIFIED_BAD_PROVENANCE",
        "bad-schema-version.json, bytecode-contract-v1, bytecode-contract, BYTECODE_CONTRACT_BAD_SCHEMA_VERSION",
        "empty-methods.json, bytecode-contract-v1, bytecode-contract, BYTECODE_CONTRACT_EMPTY_METHODS",
        "negative-budget.json, bytecode-contract-v1, bytecode-contract, BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
        "unknown-field.json, bytecode-contract-v1, bytecode-contract, BYTECODE_CONTRACT_UNKNOWN_FIELD",
        "unknown-field.json, profile-v1, profile, PROFILE_UNKNOWN_FIELD",
        "empty-mapping-refs.json, profile-v1, profile, PROFILE_EMPTY_MAPPING_REFS",
        "bad-schema-version.json, profile-v1, profile, PROFILE_BAD_SCHEMA_VERSION",
        "unknown-field.json, static-verification-record-v1, static-verification-record, STATIC_VERIFICATION_RECORD_UNKNOWN_FIELD",
        "bad-status.json, static-verification-record-v1, static-verification-record, STATIC_VERIFICATION_RECORD_BAD_STATUS",
        "absolute-path.json, static-verification-record-v1, static-verification-record, STATIC_VERIFICATION_RECORD_ABSOLUTE_PATH",
        "unknown-field.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_UNKNOWN_FIELD",
        "unknown-nested-field.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_UNKNOWN_FIELD",
        "bad-format.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_BAD_FORMAT",
        "bad-schema-version.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_BAD_SCHEMA_VERSION",
        "bad-hash.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_BAD_HASH",
        "bad-path.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_BAD_TARGET",
        "missing-required.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_MISSING",
        "forbidden-selector.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_FORBIDDEN_SELECTOR",
        "duplicate-key.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_INVALID_JSON",
        "bom.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_INVALID_JSON",
        "trailing-token.json, mapping-update-candidate-v1, mapping-update-candidate, MAPPING_UPDATE_CANDIDATE_INVALID_JSON",
        "unknown-field.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_UNKNOWN_FIELD",
        "bad-format.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_BAD_FORMAT",
        "bad-schema-version.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_BAD_SCHEMA_VERSION",
        "bad-hash.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_BAD_HASH",
        "bad-timestamp.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_BAD_TIME",
        "bad-status.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_BAD_DECISION",
        "missing-required.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_PENDING_FIELDS",
        "duplicate-key.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_INVALID_JSON",
        "bom.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_INVALID_JSON",
        "trailing-token.json, mapping-update-review-v1, mapping-update-review, MAPPING_UPDATE_REVIEW_INVALID_JSON",
        "unknown-field.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_UNKNOWN_FIELD",
        "unknown-nested-field.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_UNKNOWN_FIELD",
        "bad-format.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_BAD_FORMAT",
        "bad-schema-version.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_BAD_SCHEMA_VERSION",
        "bad-hash.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_BAD_HASH",
        "bad-path.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_BAD_CHANGES",
        "missing-required.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_BAD_CHANGES",
        "duplicate-key.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_INVALID_JSON",
        "bom.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_INVALID_JSON",
        "trailing-token.json, mapping-update-diff-v1, mapping-update-diff, MAPPING_UPDATE_DIFF_INVALID_JSON"
    })
    void invalidFixturesFail(String file, String dir, String type, String expectedCode) throws Exception {
        Path path = FIXTURES.resolve(dir).resolve("invalid").resolve(file);
        JsonNode root;
        try {
            root = parseFixture(type, path, expectedCode);
        } catch (DraftMappingException exception) {
            assertEquals(expectedCode, exception.code());
            return;
        }
        JsonSchemaValidator validator = validatorFor(type);
        List<SchemaValidationError> errors = validator.validate(root, path.toString());
        assertFalse(errors.isEmpty(), "Expected errors for invalid fixture " + dir + "/invalid/" + file);
        assertTrue(
                errors.stream().anyMatch(e -> e.code().equals(expectedCode)),
                "Expected error code " + expectedCode + " in " + errors);
    }

    @Test
    void allSchemasHaveAtLeastOneValidAndThreeInvalid() throws Exception {
        try (Stream<Path> schemas = Files.list(FIXTURES)) {
            schemas.filter(Files::isDirectory).forEach(schemaDir -> {
                Path validDir = schemaDir.resolve("valid");
                Path invalidDir = schemaDir.resolve("invalid");
                assertTrue(Files.exists(validDir), "valid directory must exist for " + schemaDir.getFileName());
                assertTrue(Files.exists(invalidDir), "invalid directory must exist for " + schemaDir.getFileName());
                try (Stream<Path> valid = Files.list(validDir)) {
                    assertTrue(valid.count() >= 1, "at least one valid fixture for " + schemaDir.getFileName());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
                try (Stream<Path> invalid = Files.list(invalidDir)) {
                    assertTrue(invalid.count() >= 3, "at least three invalid fixtures for " + schemaDir.getFileName());
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
        }
    }

    private JsonNode parseFixture(String type, Path path, String invalidJsonCode) throws Exception {
        if (type.startsWith("mapping-update-")) {
            return StrictJson.read(Files.readAllBytes(path), invalidJsonCode);
        }
        return mapper.readTree(path.toFile());
    }

    private JsonSchemaValidator validatorFor(String type) {
        return switch (type) {
            case "plugin-meta" -> new PluginMetaValidator();
            case "plugin-meta-v3" -> PluginMetaValidator.v3();
            case "plugin-meta-v4" -> PluginMetaValidator.v4();
            case "plugin-meta-v5" -> PluginMetaValidator.v5();
            case "dependency" -> new DependencyValidator();
            case "version-range" -> new VersionRangeValidator();
            case "permission" -> new PermissionValidator();
            case "runtime-config" -> new RuntimeConfigValidator();
            case "diagnostic-report" -> new DiagnosticReportValidator();
            case "mapping-pack" -> new MappingPackValidator();
            case "bytecode-contract" -> new BytecodeContractValidator();
            case "profile" -> new ProfileValidator();
            case "static-verification-record" -> new StaticVerificationRecordValidator();
            case "mapping-update-candidate" -> new MappingUpdateCandidateValidator();
            case "mapping-update-review" -> new MappingReviewValidator();
            case "mapping-update-diff" -> new MappingUpdateDiffValidator();
            default -> throw new IllegalArgumentException("Unknown schema type: " + type);
        };
    }
}
