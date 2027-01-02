package dev.turboism.mapping.schema;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class HostTableValidatorTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Path RESOURCES_ROOT = Path.of("src/main/resources");
    private static final Path TARGET_CLASSES_DIR = RESOURCES_ROOT.resolve("dev/turboism/adapter/cubism/target-classes");
    private static final Path MAPPING_DIR = RESOURCES_ROOT.resolve("dev/turboism/mapping");
    private static final Path BASE_TABLES_DIR = MAPPING_DIR.resolve("base-tables");
    private static final Path HOST_SYMBOLS_DIR = MAPPING_DIR.resolve("host-symbols");
    private static final Path HOST_SYMBOLS_PATH = MAPPING_DIR.resolve("host-symbols.json");
    private static final Path HOST_CATALOG_PATH = MAPPING_DIR.resolve("host-class-catalog.json");

    private static List<String> reviewedVersions() {
        return ReviewedHostArtifacts.all().stream()
                .map(artifact -> ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow())
                .toList();
    }

    @Test
    void validatesAll58HostTablesAndCanonicalCatalog() throws Exception {
        final Set<String> symbolIds = HostTableValidator.loadBundledCatalogSymbolIds();
        assertFalse(symbolIds.isEmpty(), "Expected canonical host-class catalog symbols");

        final HostTableValidator validator = new HostTableValidator(reviewedVersions(), symbolIds);

        final JsonNode catalogNode = MAPPER.readTree(Files.readString(HOST_CATALOG_PATH));
        final List<SchemaValidationError> catalogErrors =
                validator.validateCatalog(catalogNode, HOST_CATALOG_PATH.toString());
        assertTrue(catalogErrors.isEmpty(), "Catalog validation errors: " + catalogErrors);

        final Map<String, JsonNode> allTables = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(TARGET_CLASSES_DIR)) {
            for (final Path file :
                    files.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
                allTables.put(file.getFileName().toString(), MAPPER.readTree(Files.readString(file)));
            }
        }
        allTables.put("host-symbols.json", MAPPER.readTree(Files.readString(HOST_SYMBOLS_PATH)));
        if (Files.isDirectory(BASE_TABLES_DIR)) {
            try (Stream<Path> files = Files.list(BASE_TABLES_DIR)) {
                for (final Path file : files.filter(p -> p.toString().endsWith(".json"))
                        .sorted()
                        .toList()) {
                    allTables.put(
                            "base-tables/" + file.getFileName().toString(), MAPPER.readTree(Files.readString(file)));
                }
            }
        }
        if (Files.isDirectory(HOST_SYMBOLS_DIR)) {
            try (Stream<Path> files = Files.list(HOST_SYMBOLS_DIR)) {
                for (final Path file : files.filter(p -> p.toString().endsWith(".json"))
                        .sorted()
                        .toList()) {
                    allTables.put(
                            "host-symbols/" + file.getFileName().toString(), MAPPER.readTree(Files.readString(file)));
                }
            }
        }
        assertTrue(allTables.size() >= 82, "Expected at least 81 target-classes tables + host-symbols.json");

        final List<SchemaValidationError> errors = validator.validateAll(allTables);
        assertTrue(errors.isEmpty(), "Host table validation errors: " + errors);
    }

    @Test
    void everyRuntimeJsonResourceDeclaresFormatAndSchemaVersion() throws Exception {
        final List<Path> jsonFiles;
        try (Stream<Path> walk = Files.walk(RESOURCES_ROOT)) {
            jsonFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".json"))
                    .sorted()
                    .toList();
        }
        assertTrue(jsonFiles.size() >= 107, "Expected at least 107 runtime JSON resources, got " + jsonFiles.size());
        for (final Path file : jsonFiles) {
            final JsonNode root = MAPPER.readTree(Files.readString(file));
            assertTrue(root.isObject(), "Expected JSON object in " + file);
            assertTrue(
                    root.has("format")
                            && root.get("format").isTextual()
                            && !root.get("format").asText().isBlank(),
                    "Missing format header in " + file);
            assertTrue(
                    root.has("schemaVersion") && root.get("schemaVersion").isIntegralNumber(),
                    "Missing schemaVersion header in " + file);
        }
    }

    @Test
    void rejectsUnknownSymbolId() throws Exception {
        final HostTableValidator validator = new HostTableValidator(reviewedVersions(), Set.of("known.symbol"));
        final JsonNode node = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@unknown.symbol"]
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(node, "bad-symbol.json");
        assertTrue(errors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_UNKNOWN_SYMBOL")), "Errors: " + errors);
    }

    @Test
    void rejectsMalformedAndOverlappingVersionRanges() throws Exception {
        final List<String> versions = reviewedVersions();
        final String oldest = versions.get(0);
        final String mid = versions.get(2);
        final String newer = versions.get(4);
        final HostTableValidator validator = new HostTableValidator(versions, Set.of());

        final JsonNode malformed = MAPPER.readTree(String.format("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/example/A"],
                  "overrides": {
                    "%s..%s": ["com/example/B"],
                    "9.9.99": ["com/example/C"]
                  }
                }
                """, newer, oldest));
        final List<SchemaValidationError> malformedErrors = validator.validate(malformed, "malformed.json");
        assertTrue(
                malformedErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_BAD_VERSION_RANGE")),
                "Errors: " + malformedErrors);

        final JsonNode overlapping = MAPPER.readTree(String.format("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/example/A"],
                  "overrides": {
                    "%s..%s": ["com/example/B"],
                    "%s..%s": ["com/example/C"]
                  }
                }
                """, oldest, mid, mid, newer));
        final List<SchemaValidationError> overlapErrors = validator.validate(overlapping, "overlap.json");
        assertTrue(
                overlapErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_OVERLAPPING_OVERRIDE")),
                "Errors: " + overlapErrors);
    }

    @Test
    void rejectsDuplicateRawObfuscatedClassWithConflictingOverrides() throws Exception {
        final List<String> versions = reviewedVersions();
        final String oldest = versions.get(0);
        final HostTableValidator validator = new HostTableValidator(versions, Set.of());

        final JsonNode tableA = MAPPER.readTree(String.format("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/graphics3d/shader/w"],
                  "overrides": {
                    "%s": ["com/live2d/graphics3d/shader/y"]
                  }
                }
                """, oldest));
        final JsonNode tableB = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/graphics3d/shader/w"]
                }
                """);

        final Map<String, JsonNode> tables = new LinkedHashMap<>();
        tables.put("table-a.json", tableA);
        tables.put("table-b.json", tableB);

        final List<SchemaValidationError> errors = validator.validateAll(tables);
        assertTrue(
                errors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_CONFLICTING_OVERRIDE")), "Errors: " + errors);
    }

    @Test
    void rejectsRawObfuscatedClassInDefaultAndOverridesWhileAllowingCatalogSymbolsAndNonObfuscatedNames()
            throws Exception {
        final List<String> versions = reviewedVersions();
        final String oldest = versions.get(0);
        final HostTableValidator validator = new HostTableValidator(versions, Set.of("cubism.partPackageConstants"));

        final JsonNode rawTable = MAPPER.readTree(String.format("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["com/live2d/cubism/CEAppCtrl", "com/live2d/cubism/h"],
                  "overrides": {
                    "%s": ["com/live2d/cubism/CEAppCtrl", "com/live2d/cubism/g"]
                  }
                }
                """, oldest));
        final List<SchemaValidationError> rawErrors = validator.validate(rawTable, "raw-obf.json");
        assertTrue(
                rawErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("default[0]")),
                "Expected raw com/live2d/* default error, got: " + rawErrors);
        assertTrue(
                rawErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("default[1]")),
                "Expected raw obfuscated default error, got: " + rawErrors);
        assertTrue(
                rawErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("overrides." + oldest + "[0]")),
                "Expected raw com/live2d/* override error, got: " + rawErrors);
        assertTrue(
                rawErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("overrides." + oldest + "[1]")),
                "Expected raw obfuscated override error, got: " + rawErrors);

        final JsonNode validTable = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [
                    "jp/noids/graphics/UtImage",
                    "@cubism.partPackageConstants"
                  ]
                }
                """);
        final List<SchemaValidationError> validErrors = validator.validate(validTable, "valid.json");
        assertTrue(
                validErrors.isEmpty(),
                "Expected no errors for non-live2d non-obfuscated + @catalog entries: " + validErrors);
    }

    @Test
    void rejectsRawObfuscatedClassesAndUnknownSymbolsInValuesBlock() throws Exception {
        final List<String> versions = reviewedVersions();
        final HostTableValidator validator = new HostTableValidator(versions, Set.of("graphics3d.a"));

        final JsonNode badValues = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@graphics3d.a"],
                  "values": {
                    "default": {
                      "rawInternal": "com/live2d/graphics3d/a",
                      "rawBinary": "com.live2d.graphics3d.a",
                      "rawDesc": "(Lcom/live2d/graphics3d/a;)V",
                      "rawClassRes": "com/live2d/graphics3d/a.class",
                      "unknownRef": "@missing.sym",
                      "unknownBinaryRef": "@binary:missing.sym",
                      "unknownEmbedded": "(L@{missing.sym};)V",
                      "validInternal": "@graphics3d.a",
                      "validBinary": "@binary:graphics3d.a",
                      "validDesc": "(L@{graphics3d.a};)V",
                      "validClassRes": "@{graphics3d.a}.class"
                    }
                  }
                }
                """);
        final List<SchemaValidationError> errors = validator.validate(badValues, "bad-values.json");
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("values.default.rawInternal")),
                "Errors: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("values.default.rawBinary")),
                "Errors: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("values.default.rawDesc")),
                "Errors: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_RAW_OBFUSCATED_CLASS")
                                && e.path().equals("values.default.rawClassRes")),
                "Errors: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_UNKNOWN_SYMBOL")
                                && e.path().equals("values.default.unknownRef")),
                "Errors: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_UNKNOWN_SYMBOL")
                                && e.path().equals("values.default.unknownBinaryRef")),
                "Errors: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_UNKNOWN_SYMBOL")
                                && e.path().equals("values.default.unknownEmbedded")),
                "Errors: " + errors);
        assertFalse(
                errors.stream().anyMatch(e -> e.path().contains(".valid")),
                "Valid symbol references in values should not produce errors: " + errors);
    }

    @Test
    void validateCatalogRejectsNestedCyclicAndMalformedSymbolTargets() throws Exception {
        final List<String> versions = reviewedVersions();
        final String oldest = versions.get(0);
        final HostTableValidator validator = new HostTableValidator(versions, Set.of());

        final JsonNode badCatalog = MAPPER.readTree(String.format("""
                {
                  "format": "turboism.host-class-catalog/v1",
                  "schemaVersion": 1,
                  "symbols": {
                    "cycle.a": { "default": "@cycle.b" },
                    "cycle.b": { "default": "@cycle.a" },
                    "dotted.bad": { "default": "com.live2d.cubism.Foo" },
                    "override.bad": {
                      "default": "com/live2d/cubism/ValidHost",
                      "overrides": {
                        "%s": "@nested.target"
                      }
                    },
                    "defaultPkg.valid": { "default": "af" },
                    "nested.valid": { "default": "com/live2d/util/f/g$a" }
                  }
                }
                """, oldest));
        final List<SchemaValidationError> errors = validator.validateCatalog(badCatalog, "bad-catalog.json");
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_CATALOG_BAD_SYMBOL")
                                && e.path().equals("symbols.cycle.a.default")),
                "Expected nested/cyclic symbol error for cycle.a, got: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_CATALOG_BAD_SYMBOL")
                                && e.path().equals("symbols.cycle.b.default")),
                "Expected nested/cyclic symbol error for cycle.b, got: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_CATALOG_BAD_SYMBOL")
                                && e.path().equals("symbols.dotted.bad.default")),
                "Expected dotted internal-name error for dotted.bad, got: " + errors);
        assertTrue(
                errors.stream()
                        .anyMatch(e -> e.code().equals("HOST_CATALOG_BAD_OVERRIDES")
                                && e.path().equals("symbols.override.bad.overrides." + oldest)),
                "Expected nested override error for override.bad, got: " + errors);
        assertFalse(
                errors.stream().anyMatch(e -> e.path().contains("defaultPkg.valid")),
                "Valid single-segment default-package class should pass: " + errors);
        assertFalse(
                errors.stream().anyMatch(e -> e.path().contains("nested.valid")),
                "Valid internal class name with inner '$' should pass: " + errors);
    }

    @Test
    void fallbackVersionComparisonUsesCubismVersionSemanticsWithLeadingZerosAndRejectsMalformed() throws Exception {
        // Empty reviewedVersions exercises the CubismVersion fallback comparator.
        final HostTableValidator validator = new HostTableValidator(List.of(), Set.of("sym.a", "sym.b", "sym.c"));

        final JsonNode valid = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"],
                  "overrides": {
                    "5.0.02..5.0.10": ["@sym.b"],
                    "5.00.0": ["@sym.c"]
                  }
                }
                """);
        final List<SchemaValidationError> validErrors = validator.validate(valid, "valid.json");
        assertTrue(
                validErrors.isEmpty(),
                "Valid non-overlapping leading-zero version selectors should pass: " + validErrors);

        final JsonNode invertedAndInvalid = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"],
                  "overrides": {
                    "5.0.10..5.0.02": ["@sym.b"],
                    "5.0.00.1": ["@sym.c"]
                  }
                }
                """);
        final List<SchemaValidationError> invalidErrors =
                validator.validate(invertedAndInvalid, "inverted-and-invalid.json");
        assertTrue(
                invalidErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_BAD_VERSION_RANGE")
                                && e.path().contains("5.0.10..5.0.02")),
                "Expected inverted range error for 5.0.10..5.0.02, got: " + invalidErrors);
        assertTrue(
                invalidErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_BAD_VERSION_RANGE")
                                && e.path().contains("5.0.00.1")),
                "Expected malformed version error for 5.0.00.1, got: " + invalidErrors);

        final JsonNode overlappingLeadingZero = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"],
                  "overrides": {
                    "5.0.00": ["@sym.b"],
                    "5.00.0": ["@sym.c"]
                  }
                }
                """);
        final List<SchemaValidationError> overlapErrors =
                validator.validate(overlappingLeadingZero, "overlap-leading-zero.json");
        assertTrue(
                overlapErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_OVERLAPPING_OVERRIDE")),
                "Expected leading-zero equivalent versions 5.0.00 and 5.00.0 to overlap, got: " + overlapErrors);
    }

    @Test
    void validatesV3IncludesAndRejectsV2Includes() throws Exception {
        final HostTableValidator validator =
                new HostTableValidator(reviewedVersions(), Set.of("sym.base", "sym.local"));

        final JsonNode base = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.base"],
                  "values": {
                    "default": {
                      "baseKey": "baseVal"
                    }
                  }
                }
                """);
        final JsonNode validV3 = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["base-tables/base.json"],
                  "default": ["@sym.local"],
                  "values": {
                    "default": {
                      "baseKey": "localOverride",
                      "localKey": "localVal"
                    }
                  }
                }
                """);
        final Map<String, JsonNode> tables = new LinkedHashMap<>();
        tables.put("base-tables/base.json", base);
        tables.put("consumer.json", validV3);

        final List<SchemaValidationError> validErrors = validator.validateAll(tables);
        assertTrue(validErrors.isEmpty(), "Expected valid v3 includes graph to pass: " + validErrors);

        final JsonNode invalidV2WithIncludes = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "includes": ["base-tables/base.json"],
                  "default": ["@sym.local"]
                }
                """);
        final List<SchemaValidationError> v2Errors = validator.validate(invalidV2WithIncludes, "v2-includes.json");
        assertTrue(
                v2Errors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_UNKNOWN_FIELD")),
                "Expected v2 table with includes to be rejected, got: " + v2Errors);
    }

    @Test
    void rejectsDirectAndIndirectIncludeCyclesUnknownIncludesDuplicateIncludesAndCrossShardValueConflicts()
            throws Exception {
        final HostTableValidator validator = new HostTableValidator(reviewedVersions(), Set.of("sym.a", "sym.b"));

        // Direct self-cycle
        final Map<String, JsonNode> selfCycle = new LinkedHashMap<>();
        selfCycle.put("base-tables/self.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["base-tables/self.json"],
                  "default": ["@sym.a"]
                }
                """));
        final List<SchemaValidationError> selfCycleErrors = validator.validateAll(selfCycle);
        assertTrue(
                selfCycleErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_CYCLIC_INCLUDE")),
                "Expected direct cycle error, got: " + selfCycleErrors);

        // Indirect cycle A -> B -> A
        final Map<String, JsonNode> indirectCycle = new LinkedHashMap<>();
        indirectCycle.put("base-tables/a.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["base-tables/b.json"],
                  "default": ["@sym.a"]
                }
                """));
        indirectCycle.put("base-tables/b.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["base-tables/a.json"],
                  "default": ["@sym.b"]
                }
                """));
        final List<SchemaValidationError> indirectErrors = validator.validateAll(indirectCycle);
        assertTrue(
                indirectErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_CYCLIC_INCLUDE")),
                "Expected indirect cycle error, got: " + indirectErrors);

        // Unknown include + duplicate include
        final Map<String, JsonNode> badIncludes = new LinkedHashMap<>();
        badIncludes.put("base-tables/ok.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"]
                }
                """));
        badIncludes.put("consumer.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["base-tables/ok.json", "base-tables/ok.json", "base-tables/missing.json"],
                  "default": []
                }
                """));
        final List<SchemaValidationError> badIncludeErrors = validator.validateAll(badIncludes);
        assertTrue(
                badIncludeErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_DUPLICATE_INCLUDE")),
                "Expected duplicate include error, got: " + badIncludeErrors);
        assertTrue(
                badIncludeErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_UNKNOWN_INCLUDE")),
                "Expected unknown include error, got: " + badIncludeErrors);

        // Cross-shard duplicate values key conflict
        final Map<String, JsonNode> conflictTables = new LinkedHashMap<>();
        conflictTables.put("host-symbols/shard-a.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"],
                  "values": {
                    "default": {
                      "sharedKey": "valA"
                    }
                  }
                }
                """));
        conflictTables.put("host-symbols/shard-b.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.b"],
                  "values": {
                    "default": {
                      "sharedKey": "valB"
                    }
                  }
                }
                """));
        conflictTables.put("host-symbols.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["host-symbols/shard-a.json", "host-symbols/shard-b.json"],
                  "default": []
                }
                """));
        final List<SchemaValidationError> conflictErrors = validator.validateAll(conflictTables);
        assertTrue(
                conflictErrors.stream().anyMatch(e -> e.code().equals("HOST_TABLE_CONFLICTING_INCLUDE_VALUE")),
                "Expected cross-shard values key conflict error, got: " + conflictErrors);
    }

    @Test
    void allowEmptyGuardrailRemainsStrictForClassOnlyTablesAndPermitsIncludesOrValuesTables() throws Exception {
        final HostTableValidator validator = new HostTableValidator(reviewedVersions(), Set.of("sym.a"));

        final JsonNode emptyDefaultClassOnly = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": []
                }
                """);
        final List<SchemaValidationError> emptyDefaultErrors =
                validator.validate(emptyDefaultClassOnly, "empty-default.json");
        assertTrue(
                emptyDefaultErrors.stream()
                        .anyMatch(e -> e.code().equals("HOST_TABLE_EMPTY_CLASSES")
                                && e.path().equals("default")),
                "Expected HOST_TABLE_EMPTY_CLASSES for class-only empty default, got: " + emptyDefaultErrors);

        final JsonNode emptyOverrideClassOnly = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"],
                  "overrides": {
                    "5.0.00": []
                  }
                }
                """);
        assertTrue(
                validator
                        .validate(emptyOverrideClassOnly, "empty-override.json")
                        .isEmpty(),
                "Empty override array should be permitted for version ranges where default classes do not exist");

        final JsonNode valuesOnlyTable = MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": [],
                  "overrides": {
                    "5.0.00": []
                  },
                  "values": {
                    "default": {
                      "k": "v"
                    }
                  }
                }
                """);
        assertTrue(
                validator.validate(valuesOnlyTable, "values-only.json").isEmpty(),
                "Values-only table should allow empty default/override arrays");

        final Map<String, JsonNode> includesTables = new LinkedHashMap<>();
        includesTables.put("base-tables/base.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v2",
                  "schemaVersion": 2,
                  "default": ["@sym.a"]
                }
                """));
        includesTables.put("v3-consumer.json", MAPPER.readTree("""
                {
                  "format": "turboism.host-table/v3",
                  "schemaVersion": 3,
                  "includes": ["base-tables/base.json"],
                  "default": [],
                  "overrides": {
                    "5.0.00": []
                  }
                }
                """));
        assertTrue(
                validator.validateAll(includesTables).isEmpty(),
                "v3 table with includes should allow empty local default/override arrays");
    }
}
