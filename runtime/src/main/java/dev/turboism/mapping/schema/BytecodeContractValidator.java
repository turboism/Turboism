package dev.turboism.mapping.schema;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.core.schema.AbstractJsonValidator;
import dev.turboism.core.schema.SchemaValidationError;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Validator for {@code turboism.bytecode.contract} v1.
 *
 * <p>Validates versioned bytecode method-shape contracts, host local-variable slot bindings,
 * scratch local-variable budgets, and per-version overrides.</p>
 */
public final class BytecodeContractValidator extends AbstractJsonValidator {

    private static final Set<String> ALLOWED_FIELDS =
            Set.of("contractId", "status", "cubismVersion", "supportedSince", "supportedRange", "methods", "metadata");
    private static final Set<String> ALLOWED_STATUSES = Set.of("VERIFIED", "DRAFT", "QUARANTINE");
    private static final Set<String> ALLOWED_METHOD_FIELDS = Set.of(
            "owner",
            "method",
            "descriptor",
            "supportedSince",
            "supportedRange",
            "hostSlots",
            "scratchSlots",
            "expectedShape",
            "overrides");
    private static final Set<String> ALLOWED_OVERRIDE_FIELDS =
            Set.of("owner", "method", "descriptor", "hostSlots", "scratchSlots", "expectedShape");
    private static final Set<String> ALLOWED_SCRATCH_FIELDS = Set.of("budget", "safetyMargin", "names", "slotGroups");
    private static final Pattern CONTRACT_ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]*");
    private static final Pattern VERSION_PATTERN = Pattern.compile("\\d+\\.\\d+\\.\\d+");
    private static final Pattern CATALOG_ALIAS_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Pattern TARGET_TABLE_KEY_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final String TARGET_TABLE_REF_PREFIX = "@targetTable:";
    private static final String RANGE_SEPARATOR = "..";
    private static final String BASELINE_RESOURCE = "dev/turboism/mapping/bytecode-contract-coverage-baseline.json";
    private static volatile Set<String> cachedDefaultFullWildcardBaseline;

    private final Set<String> allowedFullWildcardEntries;

    public BytecodeContractValidator() {
        this(defaultFullWildcardBaseline());
    }

    /**
     * Creates a validator with an explicit set of transitional full-wildcard contract entries.
     *
     * @param allowedFullWildcardEntries allowed {@code contractId#methodKey} entries
     */
    public BytecodeContractValidator(final Set<String> allowedFullWildcardEntries) {
        super("turboism.bytecode.contract", "BYTECODE_CONTRACT", 1, ALLOWED_FIELDS);
        this.allowedFullWildcardEntries =
                Set.copyOf(Objects.requireNonNull(allowedFullWildcardEntries, "allowedFullWildcardEntries"));
    }

    private static Set<String> defaultFullWildcardBaseline() {
        final Set<String> cached = cachedDefaultFullWildcardBaseline;
        if (cached != null) {
            return cached;
        }
        final ClassLoader loader = BytecodeContractValidator.class.getClassLoader();
        try (InputStream input = loader != null
                ? loader.getResourceAsStream(BASELINE_RESOURCE)
                : ClassLoader.getSystemResourceAsStream(BASELINE_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException(
                        "bytecode contract coverage baseline resource not found: " + BASELINE_RESOURCE);
            }
            final JsonNode root = RuntimeJson.strict().readTree(input);
            final JsonNode fullWildcard = root.path("wildcardContractMethods").path("fullWildcard");
            final Set<String> entries = new LinkedHashSet<>();
            if (fullWildcard.isArray()) {
                for (final JsonNode item : fullWildcard) {
                    if (item.isTextual() && !item.asText().isBlank()) {
                        entries.add(item.asText());
                    }
                }
            }
            final Set<String> immutable = Collections.unmodifiableSet(entries);
            cachedDefaultFullWildcardBaseline = immutable;
            return immutable;
        } catch (final IOException failure) {
            throw new IllegalStateException(
                    "failed to load bytecode contract coverage baseline: " + BASELINE_RESOURCE, failure);
        }
    }

    @Override
    public List<SchemaValidationError> validate(final JsonNode node) {
        return validate(node, "");
    }

    @Override
    public List<SchemaValidationError> validate(final JsonNode node, final String source) {
        final List<SchemaValidationError> errors = new ArrayList<>(validateRoot(node, source));
        if (node == null || !node.isObject()) {
            return errors;
        }
        requireStringField(node, "contractId", "BYTECODE_CONTRACT_MISSING", errors, source);
        requireStringField(node, "status", "BYTECODE_CONTRACT_MISSING", errors, source);
        requireStringField(node, "cubismVersion", "BYTECODE_CONTRACT_MISSING", errors, source);
        requireObjectField(node, "methods", "BYTECODE_CONTRACT_MISSING", errors, source);

        optionalText(node, "contractId").ifPresent(contractId -> {
            if (!CONTRACT_ID_PATTERN.matcher(contractId).matches()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_ID",
                        "contractId must match [a-z0-9][a-z0-9._-]*: " + contractId,
                        "contractId",
                        source));
            }
        });

        final String status = (node.has("status") && !node.get("status").isNull())
                ? node.get("status").asText("")
                : "";
        if (node.has("status") && !node.get("status").isNull()) {
            if (!ALLOWED_STATUSES.contains(status)) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_STATUS",
                        "status must be VERIFIED, DRAFT, or QUARANTINE: " + status,
                        "status",
                        source));
            }
        }

        validateOptionalVersionBoundaries(node, "", errors, source);

        if (node.has("metadata")
                && !node.get("metadata").isNull()
                && !node.get("metadata").isObject()) {
            errors.add(error("BYTECODE_CONTRACT_BAD_METADATA", "metadata must be a JSON object", "metadata", source));
        }

        if (node.has("methods") && node.get("methods").isObject()) {
            final JsonNode methods = node.get("methods");
            if (methods.isEmpty()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_EMPTY_METHODS",
                        "methods must declare at least one method entry",
                        "methods",
                        source));
            }
            final String contractId = optionalText(node, "contractId").orElse("");
            final Iterator<Map.Entry<String, JsonNode>> entries = methods.fields();
            while (entries.hasNext()) {
                final Map.Entry<String, JsonNode> entry = entries.next();
                final String methodKey = entry.getKey();
                final String methodPath = "methods." + methodKey;
                validateMethod(methodKey, entry.getValue(), methodPath, false, errors, source);
                if ("VERIFIED".equals(status) && isFullWildcardMethod(entry.getValue())) {
                    final String baselineKey = contractId + "#" + methodKey;
                    if (!allowedFullWildcardEntries.contains(baselineKey)) {
                        errors.add(error(
                                "BYTECODE_CONTRACT_VACUOUS",
                                "VERIFIED method '" + baselineKey
                                        + "' cannot use full wildcards (owner/method/descriptor all '*') without a"
                                        + " concrete target signature or explicit transitional baseline registration",
                                methodPath,
                                source));
                    }
                }
            }
        }

        return errors;
    }

    private static boolean isFullWildcardMethod(final JsonNode node) {
        if (node == null || !node.isObject()) {
            return true;
        }
        if (!isFullWildcardEntry(node)) {
            return false;
        }
        if (node.has("overrides") && node.get("overrides").isObject()) {
            final Iterator<JsonNode> overrides = node.get("overrides").elements();
            while (overrides.hasNext()) {
                final JsonNode override = overrides.next();
                if (override != null && !override.isNull() && !isFullWildcardEntry(override)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isFullWildcardEntry(final JsonNode node) {
        if (node == null || !node.isObject()) {
            return true;
        }
        return isWildcardOrAbsent(node.get("owner"))
                && isWildcardOrAbsent(node.get("method"))
                && isWildcardOrAbsent(node.get("descriptor"));
    }

    private static boolean isWildcardOrAbsent(final JsonNode field) {
        return field == null || field.isNull() || (field.isTextual() && "*".equals(field.asText()));
    }

    private void validateMethod(
            final String methodKey,
            final JsonNode node,
            final String path,
            final boolean isOverride,
            final List<SchemaValidationError> errors,
            final String source) {
        if (methodKey == null || methodKey.isBlank()) {
            errors.add(error("BYTECODE_CONTRACT_BAD_METHOD", "Method key must not be blank", path, source));
        }
        if (node == null || !node.isObject()) {
            errors.add(error("BYTECODE_CONTRACT_BAD_METHOD", "Method entry must be a JSON object", path, source));
            return;
        }
        final Set<String> allowed = isOverride ? ALLOWED_OVERRIDE_FIELDS : ALLOWED_METHOD_FIELDS;
        final Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> field = fields.next();
            if (!allowed.contains(field.getKey())) {
                errors.add(error(
                        "BYTECODE_CONTRACT_UNKNOWN_FIELD",
                        "Unknown method field: " + field.getKey(),
                        path + "." + field.getKey(),
                        source));
            }
        }

        if (!isOverride) {
            requireNonBlankMethodString(node, "method", path, errors, source);
            requireNonBlankMethodString(node, "descriptor", path, errors, source);
        } else {
            validateOptionalNonBlankString(node, "method", path, errors, source);
            validateOptionalNonBlankString(node, "descriptor", path, errors, source);
        }
        validateOptionalNonBlankString(node, "owner", path, errors, source);
        validateSymbolicReferenceIfPresent(node, "owner", path, errors, source);
        validateSymbolicReferenceIfPresent(node, "method", path, errors, source);
        validateSymbolicReferenceIfPresent(node, "descriptor", path, errors, source);
        if (!isOverride) {
            validateOptionalVersionBoundaries(node, path, errors, source);
        }

        if (node.has("hostSlots") && !node.get("hostSlots").isNull()) {
            validateHostSlots(node.get("hostSlots"), path + ".hostSlots", errors, source);
        }
        if (node.has("scratchSlots") && !node.get("scratchSlots").isNull()) {
            validateScratchSlots(node.get("scratchSlots"), path + ".scratchSlots", errors, source);
        }
        if (node.has("expectedShape") && !node.get("expectedShape").isNull()) {
            validateExpectedShape(node.get("expectedShape"), path + ".expectedShape", errors, source);
        }
        if (!isOverride && node.has("overrides") && !node.get("overrides").isNull()) {
            final JsonNode overrides = node.get("overrides");
            if (!overrides.isObject()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_OVERRIDES",
                        "overrides must be a JSON object",
                        path + ".overrides",
                        source));
            } else {
                final Iterator<Map.Entry<String, JsonNode>> versionEntries = overrides.fields();
                while (versionEntries.hasNext()) {
                    final Map.Entry<String, JsonNode> entry = versionEntries.next();
                    final String overridePath = path + ".overrides." + entry.getKey();
                    validateOverrideVersionKey(entry.getKey(), overridePath, errors, source);
                    if (entry.getValue() == null || entry.getValue().isNull()) {
                        continue;
                    }
                    validateMethod(entry.getKey(), entry.getValue(), overridePath, true, errors, source);
                }
            }
        }
    }

    private void requireNonBlankMethodString(
            final JsonNode node,
            final String field,
            final String path,
            final List<SchemaValidationError> errors,
            final String source) {
        if (!node.has(field)
                || node.get(field).isNull()
                || !node.get(field).isTextual()
                || node.get(field).asText().isBlank()) {
            errors.add(error(
                    "BYTECODE_CONTRACT_MISSING",
                    "Missing required string field: " + field,
                    path + "." + field,
                    source));
        }
    }

    private void validateOptionalNonBlankString(
            final JsonNode node,
            final String field,
            final String path,
            final List<SchemaValidationError> errors,
            final String source) {
        if (!node.has(field) || node.get(field).isNull()) {
            return;
        }
        if (!node.get(field).isTextual() || node.get(field).asText().isBlank()) {
            errors.add(error(
                    "BYTECODE_CONTRACT_BAD_METHOD", field + " must be a non-blank string", path + "." + field, source));
        }
    }

    private void validateSymbolicReferenceIfPresent(
            final JsonNode node,
            final String field,
            final String path,
            final List<SchemaValidationError> errors,
            final String source) {
        if (!node.has(field) || node.get(field).isNull() || !node.get(field).isTextual()) {
            return;
        }
        final String text = node.get(field).asText();
        if (!text.startsWith("@")) {
            return;
        }
        if (text.startsWith(TARGET_TABLE_REF_PREFIX)) {
            final String rest = text.substring(TARGET_TABLE_REF_PREFIX.length());
            final int hash = rest.indexOf('#');
            if (hash <= 0 || hash != rest.lastIndexOf('#') || hash == rest.length() - 1) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_REFERENCE",
                        "targetTable reference must match @targetTable:<tableId>#<key>: " + text,
                        path + "." + field,
                        source));
                return;
            }
            final String tableId = rest.substring(0, hash);
            final String key = rest.substring(hash + 1);
            if (!CONTRACT_ID_PATTERN.matcher(tableId).matches()
                    || !TARGET_TABLE_KEY_PATTERN.matcher(key).matches()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_REFERENCE",
                        "targetTable reference has invalid tableId or key: " + text,
                        path + "." + field,
                        source));
            }
            return;
        }
        final String alias = text.substring(1);
        if (!CATALOG_ALIAS_PATTERN.matcher(alias).matches()) {
            errors.add(error(
                    "BYTECODE_CONTRACT_BAD_REFERENCE",
                    "catalog alias reference must match @<alias> with [A-Za-z0-9_.-]+: " + text,
                    path + "." + field,
                    source));
        }
    }

    private void validateHostSlots(
            final JsonNode node, final String path, final List<SchemaValidationError> errors, final String source) {
        if (!node.isObject()) {
            errors.add(error("BYTECODE_CONTRACT_BAD_HOST_SLOTS", "hostSlots must be a JSON object", path, source));
            return;
        }
        final Iterator<Map.Entry<String, JsonNode>> entries = node.fields();
        while (entries.hasNext()) {
            final Map.Entry<String, JsonNode> entry = entries.next();
            final String slotPath = path + "." + entry.getKey();
            if (entry.getKey().isBlank()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_HOST_SLOTS", "host slot name must not be blank", slotPath, source));
            }
            final JsonNode val = entry.getValue();
            if (val == null || !val.isIntegralNumber() || val.asInt(-1) < 0) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_HOST_SLOTS",
                        "host slot index must be a non-negative integer",
                        slotPath,
                        source));
            }
        }
    }

    private void validateScratchSlots(
            final JsonNode node, final String path, final List<SchemaValidationError> errors, final String source) {
        if (!node.isObject()) {
            errors.add(
                    error("BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS", "scratchSlots must be a JSON object", path, source));
            return;
        }
        final Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext()) {
            final Map.Entry<String, JsonNode> field = fields.next();
            if (!ALLOWED_SCRATCH_FIELDS.contains(field.getKey())) {
                errors.add(error(
                        "BYTECODE_CONTRACT_UNKNOWN_FIELD",
                        "Unknown scratchSlots field: " + field.getKey(),
                        path + "." + field.getKey(),
                        source));
            }
        }
        if (!node.has("budget")
                || !node.get("budget").isIntegralNumber()
                || node.get("budget").asInt(-1) < 0) {
            errors.add(error(
                    "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                    "scratchSlots.budget must be a non-negative integer",
                    path + ".budget",
                    source));
        }
        if (node.has("safetyMargin") && !node.get("safetyMargin").isNull()) {
            final JsonNode margin = node.get("safetyMargin");
            if (!margin.isIntegralNumber() || margin.asInt(-1) < 0) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                        "scratchSlots.safetyMargin must be a non-negative integer",
                        path + ".safetyMargin",
                        source));
            }
        }
        if (node.has("names") && !node.get("names").isNull()) {
            final JsonNode names = node.get("names");
            if (!names.isArray()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                        "scratchSlots.names must be a JSON array",
                        path + ".names",
                        source));
            } else {
                final Set<String> seen = new HashSet<>();
                for (int i = 0; i < names.size(); i++) {
                    final JsonNode item = names.get(i);
                    if (!item.isTextual() || item.asText().isBlank() || !seen.add(item.asText())) {
                        errors.add(error(
                                "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                                "scratchSlots.names entries must be distinct non-blank strings",
                                path + ".names[" + i + "]",
                                source));
                    }
                }
            }
        }
        if (node.has("slotGroups") && !node.get("slotGroups").isNull()) {
            final JsonNode groups = node.get("slotGroups");
            if (!groups.isObject()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                        "scratchSlots.slotGroups must be a JSON object",
                        path + ".slotGroups",
                        source));
            } else {
                final Iterator<Map.Entry<String, JsonNode>> groupEntries = groups.fields();
                while (groupEntries.hasNext()) {
                    final Map.Entry<String, JsonNode> entry = groupEntries.next();
                    final String groupPath = path + ".slotGroups." + entry.getKey();
                    if (!entry.getValue().isArray() || entry.getValue().isEmpty()) {
                        errors.add(error(
                                "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                                "scratchSlots.slotGroups entry must be a non-empty integer array",
                                groupPath,
                                source));
                        continue;
                    }
                    for (int i = 0; i < entry.getValue().size(); i++) {
                        final JsonNode item = entry.getValue().get(i);
                        if (!item.isIntegralNumber() || item.asInt(-1) < 0) {
                            errors.add(error(
                                    "BYTECODE_CONTRACT_BAD_SCRATCH_SLOTS",
                                    "scratch slot group index must be a non-negative integer",
                                    groupPath + "[" + i + "]",
                                    source));
                        }
                    }
                }
            }
        }
    }

    private void validateExpectedShape(
            final JsonNode node, final String path, final List<SchemaValidationError> errors, final String source) {
        if (!node.isArray() || node.isEmpty()) {
            errors.add(error(
                    "BYTECODE_CONTRACT_BAD_SHAPE",
                    "expectedShape must be a non-empty array of instruction tokens",
                    path,
                    source));
            return;
        }
        for (int i = 0; i < node.size(); i++) {
            final JsonNode token = node.get(i);
            if (!token.isTextual() || token.asText().isBlank()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_SHAPE",
                        "expectedShape tokens must be non-blank strings",
                        path + "[" + i + "]",
                        source));
            }
        }
    }

    private void validateOptionalVersionBoundaries(
            final JsonNode node, final String basePath, final List<SchemaValidationError> errors, final String source) {
        final String prefix = basePath.isEmpty() ? "" : basePath + ".";
        if (node.has("supportedSince") && !node.get("supportedSince").isNull()) {
            final JsonNode sinceNode = node.get("supportedSince");
            if (!sinceNode.isTextual()
                    || !VERSION_PATTERN.matcher(sinceNode.asText()).matches()) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY",
                        "supportedSince must match MAJOR.MINOR.PATCH: " + sinceNode,
                        prefix + "supportedSince",
                        source));
            }
        }
        if (node.has("supportedRange") && !node.get("supportedRange").isNull()) {
            final JsonNode rangeNode = node.get("supportedRange");
            if (!rangeNode.isTextual() || !isValidVersionRange(rangeNode.asText())) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY",
                        "supportedRange must match MAJOR.MINOR.PATCH..MAJOR.MINOR.PATCH with start <= end: "
                                + rangeNode,
                        prefix + "supportedRange",
                        source));
            }
        }
    }

    private void validateOverrideVersionKey(
            final String versionKey, final String path, final List<SchemaValidationError> errors, final String source) {
        if (versionKey == null || versionKey.isBlank()) {
            errors.add(error(
                    "BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY", "override version key must not be blank", path, source));
            return;
        }
        if (versionKey.contains(RANGE_SEPARATOR)) {
            if (!isValidVersionRange(versionKey)) {
                errors.add(error(
                        "BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY",
                        "override version range must match MAJOR.MINOR.PATCH..MAJOR.MINOR.PATCH with start <= end: "
                                + versionKey,
                        path,
                        source));
            }
        } else if (!VERSION_PATTERN.matcher(versionKey).matches()) {
            errors.add(error(
                    "BYTECODE_CONTRACT_BAD_VERSION_BOUNDARY",
                    "override version key must match MAJOR.MINOR.PATCH: " + versionKey,
                    path,
                    source));
        }
    }

    private static boolean isValidVersionRange(final String range) {
        final int sep = range.indexOf(RANGE_SEPARATOR);
        if (sep <= 0 || range.indexOf(RANGE_SEPARATOR, sep + RANGE_SEPARATOR.length()) >= 0) {
            return false;
        }
        final String start = range.substring(0, sep);
        final String end = range.substring(sep + RANGE_SEPARATOR.length());
        return VERSION_PATTERN.matcher(start).matches()
                && VERSION_PATTERN.matcher(end).matches()
                && compareVersions(start, end) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] a = left.split("\\.");
        final String[] b = right.split("\\.");
        final int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            final int ai = i < a.length ? Integer.parseInt(a[i]) : 0;
            final int bi = i < b.length ? Integer.parseInt(b[i]) : 0;
            if (ai != bi) {
                return Integer.compare(ai, bi);
            }
        }
        return 0;
    }
}
