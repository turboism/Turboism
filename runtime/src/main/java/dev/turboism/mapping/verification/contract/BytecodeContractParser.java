package dev.turboism.mapping.verification.contract;

import dev.turboism.mapping.verification.contract.BytecodeContractTable.BytecodeContract;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.CalleeReference;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.FieldReference;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.MethodContract;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.MethodOverride;
import dev.turboism.mapping.verification.contract.BytecodeContractTable.ScratchSlotSpec;
import dev.turboism.runtime.json.RuntimeJsonFields;
import dev.turboism.sdk.json.Json;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Classpath loader, JSON parser, and fail-closed schema validator for {@link BytecodeContractTable}.
 */
final class BytecodeContractParser {

    /** Allowed pattern for target-class table ids inside {@code @targetTable:<tableId>#<key>}. */
    private static final Pattern TABLE_ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]*");

    /** Allowed pattern for catalog aliases and target-table value keys. */
    private static final Pattern REF_TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_.$][A-Za-z0-9_.$-]*");

    /** Classpath directory holding every versioned bytecode contract resource. */
    private static final String RESOURCE_PREFIX = "dev/turboism/mapping/bytecode-contracts/";

    /** File extension of a bytecode contract resource. */
    private static final String RESOURCE_SUFFIX = ".json";

    /** Bundled transition baseline resource for legacy all-wildcard VERIFIED entries. */
    private static final String BASELINE_RESOURCE = "META-INF/turboism/bytecode-contract-coverage-baseline.json";

    /** Lazily loaded immutable set of legacy {@code contractId#methodKey} all-wildcard exemptions. */
    private static volatile Set<String> bundledAllowedWildcardKeys;

    private BytecodeContractParser() {}

    static BytecodeContract parse(final String json, final String source) {
        return parse(json, source, loadBundledAllowedWildcardKeys());
    }

    static BytecodeContract parse(final String json, final String source, final Set<String> allowedAllWildcardKeys) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(allowedAllWildcardKeys, "allowedAllWildcardKeys");
        final Map<String, Object> root = parseJsonObject(json, source);
        return toContract(root, source, allowedAllWildcardKeys);
    }

    static BytecodeContract loadUncached(final String contractId) {
        if (contractId.isBlank()
                || contractId.contains("..")
                || contractId.contains("/")
                || contractId.contains("\\")) {
            throw new IllegalStateException("invalid bytecode contract id: " + contractId);
        }
        final String path = RESOURCE_PREFIX + contractId + RESOURCE_SUFFIX;
        final ClassLoader loader = BytecodeContractTable.class.getClassLoader();
        try (InputStream input =
                loader != null ? loader.getResourceAsStream(path) : ClassLoader.getSystemResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("bytecode contract resource not found: " + path);
            }
            final BytecodeContract contract = parse(readFully(input), path);
            if (!contractId.equals(contract.contractId())) {
                throw new IllegalStateException("bytecode contractId '" + contract.contractId()
                        + "' does not match resource '" + contractId + "' in " + path);
            }
            return contract;
        } catch (final IOException failure) {
            throw new IllegalStateException("bytecode contract could not be loaded: " + path, failure);
        }
    }

    private static Set<String> loadBundledAllowedWildcardKeys() {
        final Set<String> cached = bundledAllowedWildcardKeys;
        if (cached != null) {
            return cached;
        }
        final ClassLoader loader = BytecodeContractTable.class.getClassLoader();
        try (InputStream input = loader != null
                ? loader.getResourceAsStream(BASELINE_RESOURCE)
                : ClassLoader.getSystemResourceAsStream(BASELINE_RESOURCE)) {
            if (input == null) {
                bundledAllowedWildcardKeys = Set.of();
                return Set.of();
            }
            final Map<String, Object> root = parseJsonObject(readFully(input), BASELINE_RESOURCE);
            final Set<String> keys = new LinkedHashSet<>();
            final Object raw = root.get("wildcardOwnerEntries");
            if (raw instanceof List<?> list) {
                for (final Object item : list) {
                    if (item instanceof String text && !text.isBlank()) {
                        keys.add(text);
                    }
                }
            }
            final Set<String> immutable = Collections.unmodifiableSet(keys);
            bundledAllowedWildcardKeys = immutable;
            return immutable;
        } catch (final IOException ignored) {
            bundledAllowedWildcardKeys = Set.of();
            return Set.of();
        }
    }

    private static String readFully(final InputStream input) throws IOException {
        final StringBuilder buffer = new StringBuilder(4096);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8))) {
            final char[] chunk = new char[4096];
            for (int read; (read = reader.read(chunk)) >= 0; ) {
                buffer.append(chunk, 0, read);
            }
        }
        return buffer.toString();
    }

    private static BytecodeContract toContract(
            final Map<String, Object> root, final String source, final Set<String> allowedAllWildcardKeys) {
        final String format = requireString(root, "format", source);
        if (!BytecodeContractTable.FORMAT.equals(format)) {
            throw new IllegalStateException(
                    "bytecode contract format must be " + BytecodeContractTable.FORMAT + " in " + source);
        }
        final int schemaVersion = requireNonNegativeInt(root, "schemaVersion", source);
        if (schemaVersion != BytecodeContractTable.SCHEMA_VERSION) {
            throw new IllegalStateException(
                    "unsupported bytecode contract schemaVersion " + schemaVersion + " in " + source);
        }
        final String contractId = requireString(root, "contractId", source);
        final String status = requireString(root, "status", source);
        if (!BytecodeContractTable.VERIFIED_STATUS.equals(status)) {
            throw new IllegalStateException("bytecode contract status must be " + BytecodeContractTable.VERIFIED_STATUS
                    + " (got " + status + ") in " + source);
        }
        final String cubismVersion = requireString(root, "cubismVersion", source);
        final String supportedSince = optionalVersion(root, "supportedSince", "supportedSince", source);
        final String supportedRange = optionalVersionRange(root, "supportedRange", "supportedRange", source);
        final Map<String, Object> methodsRaw = requireObject(root, "methods", source);
        if (methodsRaw.isEmpty()) {
            throw new IllegalStateException("bytecode contract methods must not be empty in " + source);
        }
        final Map<String, MethodContract> methods = new LinkedHashMap<>();
        boolean hasNonVacuousMethod = false;
        for (final Map.Entry<String, Object> entry : methodsRaw.entrySet()) {
            if (entry.getKey().isBlank()) {
                throw new IllegalStateException("blank method key in " + source);
            }
            final Map<String, Object> methodObj = asObject(entry.getValue(), "methods." + entry.getKey(), source);
            final MethodContract methodContract = toMethodContract(entry.getKey(), methodObj, source);
            if (!BytecodeContractModel.isVacuous(methodContract)) {
                hasNonVacuousMethod = true;
            }
            if (BytecodeContractModel.hasNoConcreteTargetSignature(methodContract)
                    && !allowedAllWildcardKeys.contains(contractId + "#" + entry.getKey())) {
                throw new IllegalStateException("verified bytecode contract '" + contractId + "' method '"
                        + entry.getKey()
                        + "' uses all-wildcard signature without transition baseline registration in " + source);
            }
            methods.put(entry.getKey(), methodContract);
        }
        if (!hasNonVacuousMethod) {
            throw new IllegalStateException(
                    "verified bytecode contract must not consist solely of vacuous wildcard methods in " + source);
        }
        final Map<String, String> metadata = new LinkedHashMap<>();
        if (root.containsKey("metadata") && root.get("metadata") != null) {
            final Map<String, Object> metaObj = asObject(root.get("metadata"), "metadata", source);
            for (final Map.Entry<String, Object> entry : metaObj.entrySet()) {
                if (entry.getValue() != null) {
                    metadata.put(entry.getKey(), String.valueOf(entry.getValue()));
                }
            }
        }
        return new BytecodeContract(
                contractId, schemaVersion, status, cubismVersion, supportedSince, supportedRange, methods, metadata);
    }

    private static MethodContract toMethodContract(
            final String id, final Map<String, Object> obj, final String source) {
        final String owner =
                validateReferenceSyntax(optionalString(obj, "owner", source), "methods." + id + ".owner", source);
        final String method =
                validateReferenceSyntax(requireString(obj, "method", source), "methods." + id + ".method", source);
        final String descriptor = validateReferenceSyntax(
                requireString(obj, "descriptor", source), "methods." + id + ".descriptor", source);
        final String supportedSince =
                optionalVersion(obj, "supportedSince", "methods." + id + ".supportedSince", source);
        final String supportedRange =
                optionalVersionRange(obj, "supportedRange", "methods." + id + ".supportedRange", source);
        final Set<String> requiredAccess =
                parseAccessFlags(obj.get("requiredAccess"), "methods." + id + ".requiredAccess", source);
        final Set<String> forbiddenAccess =
                parseAccessFlags(obj.get("forbiddenAccess"), "methods." + id + ".forbiddenAccess", source);
        validateDisjointAccessFlags(requiredAccess, forbiddenAccess, "methods." + id, source);
        final List<FieldReference> referencedFields =
                parseReferencedFields(obj.get("referencedFields"), "methods." + id, source);
        final List<CalleeReference> referencedCallees =
                parseReferencedCallees(obj.get("referencedCallees"), "methods." + id, source);
        final Map<String, Integer> hostSlots = parseHostSlots(obj.get("hostSlots"), "methods." + id, source);
        final ScratchSlotSpec scratchSlots = parseScratchSlots(obj.get("scratchSlots"), "methods." + id, source);
        final List<String> expectedShape = parseExpectedShape(obj.get("expectedShape"), "methods." + id, source);
        final String expectedShapeSha256 =
                parseExpectedShapeSha256(obj.get("expectedShapeSha256"), "methods." + id, source);
        validateShapeAndDigestConsistency(expectedShape, expectedShapeSha256, "methods." + id, source);
        final Map<String, MethodOverride> overrides = new LinkedHashMap<>();
        final Set<String> unsupportedVersions = new LinkedHashSet<>();
        if (obj.containsKey("overrides") && obj.get("overrides") != null) {
            final Map<String, Object> rawOverrides =
                    asObject(obj.get("overrides"), "methods." + id + ".overrides", source);
            for (final Map.Entry<String, Object> entry : rawOverrides.entrySet()) {
                validateVersionSpec(entry.getKey(), "methods." + id + ".overrides." + entry.getKey(), source);
                if (entry.getValue() == null) {
                    unsupportedVersions.add(entry.getKey());
                    continue;
                }
                final Map<String, Object> ovObj =
                        asObject(entry.getValue(), "methods." + id + ".overrides." + entry.getKey(), source);
                final String ovCtx = "methods." + id + ".overrides." + entry.getKey();
                final Set<String> ovRequiredAccess = ovObj.containsKey("requiredAccess")
                        ? parseAccessFlags(ovObj.get("requiredAccess"), ovCtx + ".requiredAccess", source)
                        : null;
                final Set<String> ovForbiddenAccess = ovObj.containsKey("forbiddenAccess")
                        ? parseAccessFlags(ovObj.get("forbiddenAccess"), ovCtx + ".forbiddenAccess", source)
                        : null;
                if (ovRequiredAccess != null && ovForbiddenAccess != null) {
                    validateDisjointAccessFlags(ovRequiredAccess, ovForbiddenAccess, ovCtx, source);
                }
                final List<String> ovExpectedShape = ovObj.containsKey("expectedShape")
                        ? parseExpectedShape(ovObj.get("expectedShape"), entry.getKey(), source)
                        : null;
                final String ovExpectedShapeSha256 = ovObj.containsKey("expectedShapeSha256")
                        ? parseExpectedShapeSha256(ovObj.get("expectedShapeSha256"), ovCtx, source)
                        : null;
                validateShapeAndDigestConsistency(ovExpectedShape, ovExpectedShapeSha256, ovCtx, source);
                overrides.put(
                        entry.getKey(),
                        new MethodOverride(
                                validateReferenceSyntax(
                                        optionalString(ovObj, "owner", source), ovCtx + ".owner", source),
                                validateReferenceSyntax(
                                        optionalString(ovObj, "method", source), ovCtx + ".method", source),
                                validateReferenceSyntax(
                                        optionalString(ovObj, "descriptor", source), ovCtx + ".descriptor", source),
                                ovRequiredAccess,
                                ovForbiddenAccess,
                                ovObj.containsKey("referencedFields")
                                        ? parseReferencedFields(ovObj.get("referencedFields"), ovCtx, source)
                                        : null,
                                ovObj.containsKey("referencedCallees")
                                        ? parseReferencedCallees(ovObj.get("referencedCallees"), ovCtx, source)
                                        : null,
                                ovObj.containsKey("hostSlots")
                                        ? parseHostSlots(ovObj.get("hostSlots"), entry.getKey(), source)
                                        : null,
                                ovObj.containsKey("scratchSlots")
                                        ? parseScratchSlots(ovObj.get("scratchSlots"), entry.getKey(), source)
                                        : null,
                                ovExpectedShape,
                                ovExpectedShapeSha256));
            }
        }
        return new MethodContract(
                id,
                owner,
                method,
                descriptor,
                supportedSince,
                supportedRange,
                requiredAccess,
                forbiddenAccess,
                referencedFields,
                referencedCallees,
                hostSlots,
                scratchSlots,
                expectedShape,
                expectedShapeSha256,
                overrides,
                unsupportedVersions);
    }

    private static String validateReferenceSyntax(final String value, final String path, final String source) {
        if (!BytecodeContractModel.isReference(value)) {
            return value;
        }
        if (value.startsWith(BytecodeContractTable.TARGET_TABLE_REF_PREFIX)) {
            final String rest = value.substring(BytecodeContractTable.TARGET_TABLE_REF_PREFIX.length());
            final int hash = rest.indexOf('#');
            if (hash <= 0 || hash != rest.lastIndexOf('#') || hash == rest.length() - 1) {
                throw new IllegalStateException(
                        "malformed targetTable reference '" + value + "' at " + path + " in " + source);
            }
            final String tableId = rest.substring(0, hash);
            final String key = rest.substring(hash + 1);
            if (!TABLE_ID_PATTERN.matcher(tableId).matches()
                    || !REF_TOKEN_PATTERN.matcher(key).matches()) {
                throw new IllegalStateException(
                        "invalid targetTable reference '" + value + "' at " + path + " in " + source);
            }
            return value;
        }
        final String alias = value.substring(1);
        if (!REF_TOKEN_PATTERN.matcher(alias).matches()) {
            throw new IllegalStateException(
                    "invalid host catalog reference '" + value + "' at " + path + " in " + source);
        }
        return value;
    }

    private static Set<String> parseAccessFlags(final Object value, final String context, final String source) {
        if (value == null) {
            return Set.of();
        }
        final List<Object> raw = asList(value, context, source);
        if (raw.isEmpty()) {
            throw new IllegalStateException(context + " must not be empty in " + source);
        }
        final Set<String> flags = new LinkedHashSet<>(raw.size());
        for (final Object item : raw) {
            final String flag = asNonBlankString(item, context, source);
            if (!BytecodeContractModel.isSupportedAccessFlag(flag)) {
                throw new IllegalStateException(
                        "unsupported JVM access flag '" + flag + "' at " + context + " in " + source);
            }
            if (!flags.add(flag)) {
                throw new IllegalStateException(
                        "duplicate JVM access flag '" + flag + "' at " + context + " in " + source);
            }
        }
        return flags;
    }

    private static void validateDisjointAccessFlags(
            final Set<String> requiredAccess,
            final Set<String> forbiddenAccess,
            final String context,
            final String source) {
        for (final String flag : requiredAccess) {
            if (forbiddenAccess.contains(flag)) {
                throw new IllegalStateException("access flag '" + flag + "' cannot be both required and forbidden at "
                        + context + " in " + source);
            }
        }
    }

    private static List<FieldReference> parseReferencedFields(
            final Object value, final String context, final String source) {
        if (value == null) {
            return List.of();
        }
        final List<Object> raw = asList(value, context + ".referencedFields", source);
        final List<FieldReference> refs = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            final String itemPath = context + ".referencedFields[" + i + "]";
            final Map<String, Object> obj = asObject(raw.get(i), itemPath, source);
            final String owner =
                    validateReferenceSyntax(requireString(obj, "owner", source), itemPath + ".owner", source);
            final String name = validateReferenceSyntax(requireString(obj, "name", source), itemPath + ".name", source);
            final String descriptor =
                    validateReferenceSyntax(requireString(obj, "descriptor", source), itemPath + ".descriptor", source);
            refs.add(new FieldReference(owner, name, descriptor));
        }
        return refs;
    }

    private static List<CalleeReference> parseReferencedCallees(
            final Object value, final String context, final String source) {
        if (value == null) {
            return List.of();
        }
        final List<Object> raw = asList(value, context + ".referencedCallees", source);
        final List<CalleeReference> refs = new ArrayList<>(raw.size());
        for (int i = 0; i < raw.size(); i++) {
            final String itemPath = context + ".referencedCallees[" + i + "]";
            final Map<String, Object> obj = asObject(raw.get(i), itemPath, source);
            final String owner =
                    validateReferenceSyntax(requireString(obj, "owner", source), itemPath + ".owner", source);
            final String method =
                    validateReferenceSyntax(requireString(obj, "method", source), itemPath + ".method", source);
            final String descriptor =
                    validateReferenceSyntax(requireString(obj, "descriptor", source), itemPath + ".descriptor", source);
            refs.add(new CalleeReference(owner, method, descriptor));
        }
        return refs;
    }

    private static Map<String, Integer> parseHostSlots(final Object value, final String context, final String source) {
        if (value == null) {
            return Map.of();
        }
        final Map<String, Object> raw = asObject(value, context + ".hostSlots", source);
        final Map<String, Integer> slots = new LinkedHashMap<>();
        for (final Map.Entry<String, Object> entry : raw.entrySet()) {
            if (entry.getKey().isBlank()) {
                throw new IllegalStateException("blank hostSlot name in " + context + " of " + source);
            }
            slots.put(
                    entry.getKey(),
                    asNonNegativeInt(entry.getValue(), context + ".hostSlots." + entry.getKey(), source));
        }
        return slots;
    }

    private static ScratchSlotSpec parseScratchSlots(final Object value, final String context, final String source) {
        if (value == null) {
            return ScratchSlotSpec.EMPTY;
        }
        final Map<String, Object> raw = asObject(value, context + ".scratchSlots", source);
        final int budget = requireNonNegativeInt(raw, "budget", source);
        final int safetyMargin = raw.containsKey("safetyMargin") && raw.get("safetyMargin") != null
                ? asNonNegativeInt(raw.get("safetyMargin"), context + ".scratchSlots.safetyMargin", source)
                : 0;
        final List<String> names = new ArrayList<>();
        if (raw.containsKey("names") && raw.get("names") != null) {
            for (final Object item : asList(raw.get("names"), context + ".scratchSlots.names", source)) {
                final String name = asNonBlankString(item, context + ".scratchSlots.names", source);
                if (names.contains(name)) {
                    throw new IllegalStateException("duplicate scratch slot name '" + name + "' in " + source);
                }
                names.add(name);
            }
        }
        final Map<String, List<Integer>> slotGroups = new LinkedHashMap<>();
        if (raw.containsKey("slotGroups") && raw.get("slotGroups") != null) {
            final Map<String, Object> rawGroups =
                    asObject(raw.get("slotGroups"), context + ".scratchSlots.slotGroups", source);
            for (final Map.Entry<String, Object> entry : rawGroups.entrySet()) {
                final List<Object> items =
                        asList(entry.getValue(), context + ".scratchSlots.slotGroups." + entry.getKey(), source);
                if (items.isEmpty()) {
                    throw new IllegalStateException("empty slotGroup '" + entry.getKey() + "' in " + source);
                }
                final List<Integer> indices = new ArrayList<>(items.size());
                for (final Object item : items) {
                    indices.add(asNonNegativeInt(item, context + ".scratchSlots.slotGroups." + entry.getKey(), source));
                }
                slotGroups.put(entry.getKey(), indices);
            }
        }
        return new ScratchSlotSpec(budget, safetyMargin, names, slotGroups);
    }

    private static List<String> parseExpectedShape(final Object value, final String context, final String source) {
        if (value == null) {
            return List.of();
        }
        final List<Object> raw = asList(value, context + ".expectedShape", source);
        if (raw.isEmpty()) {
            throw new IllegalStateException("expectedShape must not be empty in " + context + " of " + source);
        }
        final List<String> tokens = new ArrayList<>(raw.size());
        for (final Object item : raw) {
            tokens.add(asNonBlankString(item, context + ".expectedShape", source));
        }
        return tokens;
    }

    private static String parseExpectedShapeSha256(final Object value, final String context, final String source) {
        if (value == null) {
            return null;
        }
        final String digest = asNonBlankString(value, context + ".expectedShapeSha256", source);
        if (!BytecodeContractModel.isValidShapeSha256(digest)) {
            throw new IllegalStateException("expectedShapeSha256 must be a 64-character lowercase hex string at "
                    + context + ".expectedShapeSha256 in " + source + ": " + digest);
        }
        return digest;
    }

    private static void validateShapeAndDigestConsistency(
            final List<String> expectedShape,
            final String expectedShapeSha256,
            final String context,
            final String source) {
        if (expectedShape != null && !expectedShape.isEmpty() && expectedShapeSha256 != null) {
            final String computed = BytecodeContractModel.digestShape(expectedShape);
            if (!computed.equals(expectedShapeSha256)) {
                throw new IllegalStateException("expectedShapeSha256 mismatch at " + context + " in " + source
                        + " (declared=" + expectedShapeSha256 + ", computed=" + computed + ")");
            }
        }
    }

    private static String requireString(final Map<String, Object> obj, final String key, final String source) {
        return RuntimeJsonFields.requireNonBlankString(
                obj, key, msg -> new IllegalStateException(msg + " in " + source));
    }

    private static String optionalString(final Map<String, Object> obj, final String key, final String source) {
        return RuntimeJsonFields.optionalNonBlankString(
                obj, key, msg -> new IllegalStateException(msg + " in " + source));
    }

    private static String optionalVersion(
            final Map<String, Object> obj, final String key, final String path, final String source) {
        final String value = optionalString(obj, key, source);
        if (value == null) {
            return null;
        }
        if (!BytecodeContractMatcher.isValidVersion(value)) {
            throw new IllegalStateException("invalid version '" + value + "' at " + path + " in " + source);
        }
        return value;
    }

    private static String optionalVersionRange(
            final Map<String, Object> obj, final String key, final String path, final String source) {
        final String value = optionalString(obj, key, source);
        if (value == null) {
            return null;
        }
        if (!BytecodeContractMatcher.isValidVersionRange(value)) {
            throw new IllegalStateException("invalid version range '" + value + "' at " + path + " in " + source);
        }
        return value;
    }

    private static void validateVersionSpec(final String spec, final String path, final String source) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalStateException("blank override version key at " + path + " in " + source);
        }
        if (spec.contains(BytecodeContractMatcher.RANGE_SEPARATOR)) {
            if (!BytecodeContractMatcher.isValidVersionRange(spec)) {
                throw new IllegalStateException(
                        "invalid override version range '" + spec + "' at " + path + " in " + source);
            }
        } else if (!BytecodeContractMatcher.isValidVersion(spec)) {
            throw new IllegalStateException("invalid override version '" + spec + "' at " + path + " in " + source);
        }
    }

    private static int requireNonNegativeInt(final Map<String, Object> obj, final String key, final String source) {
        return RuntimeJsonFields.requireNonNegativeInt(
                obj, key, msg -> new IllegalStateException(msg + " in " + source));
    }

    private static Map<String, Object> requireObject(
            final Map<String, Object> obj, final String key, final String source) {
        return RuntimeJsonFields.requireObject(obj, key, msg -> new IllegalStateException(msg + " in " + source));
    }

    // JSON object maps parsed by Json.parse always use String keys.
    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(final Object value, final String path, final String source) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalStateException("expected JSON object at " + path + " in " + source);
    }

    // instanceof List<?> verifies the JSON array before narrowing to List<Object>.
    @SuppressWarnings("unchecked")
    private static List<Object> asList(final Object value, final String path, final String source) {
        if (value instanceof List<?> list) {
            return (List<Object>) list;
        }
        throw new IllegalStateException("expected JSON array at " + path + " in " + source);
    }

    private static String asNonBlankString(final Object value, final String path, final String source) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw new IllegalStateException("expected non-blank string at " + path + " in " + source);
    }

    private static int asNonNegativeInt(final Object value, final String path, final String source) {
        if (value instanceof Long number && number >= 0 && number <= Integer.MAX_VALUE) {
            return number.intValue();
        }
        throw new IllegalStateException("expected non-negative integer at " + path + " in " + source);
    }

    private static Map<String, Object> parseJsonObject(final String json, final String source) {
        try {
            return asObject(Json.parseObject(json), "root", source);
        } catch (final IllegalArgumentException failure) {
            throw new IllegalStateException(failure.getMessage() + " in " + source, failure);
        }
    }
}
