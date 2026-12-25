package dev.turboism.mapping.verification;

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
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Loads and caches versioned {@code turboism.bytecode.contract} v1 JSON resources.
 *
 * <p>Lives in {@code dev.turboism.mapping.verification} alongside {@link ReviewedResourceTable} so
 * adapter transformers, verification gates, and agent bootstrap code share one zero-dependency,
 * immutable cache without cross-module coupling or reflection overhead.</p>
 *
 * <p>Each contract resource is parsed at most once per JVM launch and fails closed if missing,
 * malformed, carrying an unsupported schema version, or not marked {@code VERIFIED}.</p>
 */
public final class BytecodeContractTable {

    /** Expected format identifier for bytecode contract documents. */
    public static final String FORMAT = "turboism.bytecode.contract";

    /** Supported bytecode contract schema version. */
    public static final int SCHEMA_VERSION = 1;

    /** Required status for runtime-admitted bytecode contracts. */
    public static final String VERIFIED_STATUS = "VERIFIED";

    /** Wildcard token indicating a version-resolved or caller-scoped value. */
    public static final String WILDCARD = "*";

    /** Strict {@code MAJOR.MINOR.PATCH} pattern for machine-verifiable version boundaries. */
    private static final Pattern VERSION_PATTERN = Pattern.compile("\\d+\\.\\d+\\.\\d+");

    /** Pattern for valid target-table identifiers inside {@code @targetTable:<tableId>#<key>}. */
    private static final Pattern TABLE_ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]*");

    /** Pattern for valid catalog aliases and target-table value keys. */
    private static final Pattern SYMBOL_NAME_PATTERN = Pattern.compile("[A-Za-z0-9_.-]+");

    /** Prefix for target-class table value references. */
    private static final String TARGET_TABLE_REF_PREFIX = "@targetTable:";

    /** Inclusive version-range separator. */
    private static final String RANGE_SEPARATOR = "..";

    /** Classpath directory holding every versioned bytecode contract resource. */
    private static final String RESOURCE_PREFIX = "dev/turboism/mapping/bytecode-contracts/";

    /** File extension of a bytecode contract resource. */
    private static final String RESOURCE_SUFFIX = ".json";

    /** Classpath path of the versioned wildcard/ASM coverage ratchet baseline. */
    private static final String COVERAGE_BASELINE_RESOURCE =
            "dev/turboism/mapping/bytecode-contract-coverage-baseline.json";

    /** Parsed contracts keyed by contract id; all values are deeply immutable. */
    private static final Map<String, BytecodeContract> CACHE = new ConcurrentHashMap<>();

    /** Lazily cached transitional baseline of allowed full-wildcard {@code contractId#methodKey} entries. */
    private static volatile Set<String> cachedFullWildcardBaseline;

    /** Resolution provider for {@code @<alias>} and {@code @targetTable:<tableId>#<key>} references. */
    interface ReferenceResolver {
        List<String> reviewedVersions();

        Map<String, String> resolveCatalogAlias(String alias);

        Map<String, String> resolveTargetTableValue(String tableId, String key);
    }

    private static final ReferenceResolver DEFAULT_REFERENCE_RESOLVER = new ReferenceResolver() {
        @Override
        public List<String> reviewedVersions() {
            return ReviewedResourceTable.reviewedVersions();
        }

        @Override
        public Map<String, String> resolveCatalogAlias(final String alias) {
            return ReviewedResourceTable.catalogSymbolByVersion(alias);
        }

        @Override
        public Map<String, String> resolveTargetTableValue(final String tableId, final String key) {
            return ReviewedResourceTable.targetTableValueByVersion(tableId, key);
        }
    };

    private BytecodeContractTable() {}

    /**
     * Loads and caches a verified bytecode contract from classpath JSON.
     *
     * @param contractId contract resource base name (e.g. {@code "render-pass-traversal"})
     * @return the deeply immutable {@link BytecodeContract}
     * @throws IllegalStateException if the resource is missing, malformed, or not {@code VERIFIED}
     */
    public static BytecodeContract load(final String contractId) {
        Objects.requireNonNull(contractId, "contractId");
        final BytecodeContract cached = CACHE.get(contractId);
        if (cached != null) {
            return cached;
        }
        final BytecodeContract parsed = loadUncached(contractId);
        final BytecodeContract previous = CACHE.putIfAbsent(contractId, parsed);
        return previous != null ? previous : parsed;
    }

    /**
     * Parses a verified bytecode contract JSON document directly (primarily for offline tests).
     *
     * @param json JSON document text
     * @param source diagnostic source name
     * @return the deeply immutable {@link BytecodeContract}
     * @throws IllegalStateException if malformed or not {@code VERIFIED}
     */
    public static BytecodeContract parse(final String json, final String source) {
        return parse(json, source, DEFAULT_REFERENCE_RESOLVER, defaultFullWildcardBaseline());
    }

    /**
     * Parses a verified bytecode contract JSON document using an explicit reference resolver and
     * transitional full-wildcard allowlist (for offline unit and verifier tests).
     */
    static BytecodeContract parse(
            final String json,
            final String source,
            final ReferenceResolver resolver,
            final Set<String> allowedFullWildcardEntries) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(allowedFullWildcardEntries, "allowedFullWildcardEntries");
        final JsonReader reader = new JsonReader(json, source);
        final Map<String, Object> root = reader.readObject();
        reader.expectEnd();
        return toContract(root, source, resolver, allowedFullWildcardEntries);
    }

    static Set<String> defaultFullWildcardBaseline() {
        final Set<String> cached = cachedFullWildcardBaseline;
        if (cached != null) {
            return cached;
        }
        final ClassLoader loader = BytecodeContractTable.class.getClassLoader();
        try (InputStream input = loader != null
                ? loader.getResourceAsStream(COVERAGE_BASELINE_RESOURCE)
                : ClassLoader.getSystemResourceAsStream(COVERAGE_BASELINE_RESOURCE)) {
            if (input == null) {
                throw new IllegalStateException(
                        "bytecode contract coverage baseline resource not found: " + COVERAGE_BASELINE_RESOURCE);
            }
            final String json = readFully(input);
            final JsonReader reader = new JsonReader(json, COVERAGE_BASELINE_RESOURCE);
            final Map<String, Object> root = reader.readObject();
            reader.expectEnd();
            final Set<String> entries = new LinkedHashSet<>();
            final Object wildcardObj = root.get("wildcardContractMethods");
            if (wildcardObj instanceof Map<?, ?> wildcardMap) {
                final Object fullWildcard = wildcardMap.get("fullWildcard");
                if (fullWildcard instanceof List<?> list) {
                    for (final Object item : list) {
                        if (item instanceof String text && !text.isBlank()) {
                            entries.add(text);
                        }
                    }
                }
            }
            final Set<String> immutable = Collections.unmodifiableSet(entries);
            cachedFullWildcardBaseline = immutable;
            return immutable;
        } catch (final IOException failure) {
            throw new IllegalStateException(
                    "failed to load bytecode contract coverage baseline: " + COVERAGE_BASELINE_RESOURCE, failure);
        }
    }

    private static BytecodeContract loadUncached(final String contractId) {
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

    /** One parsed, verified {@code turboism.bytecode.contract} v1 document. */
    public record BytecodeContract(
            String contractId,
            int schemaVersion,
            String status,
            String cubismVersion,
            String supportedSince,
            String supportedRange,
            Map<String, MethodContract> methods,
            Map<String, String> metadata) {

        public BytecodeContract {
            Objects.requireNonNull(contractId, "contractId");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(cubismVersion, "cubismVersion");
            methods = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(methods, "methods")));
            metadata = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(metadata, "metadata")));
        }

        /**
         * Returns whether this contract applies to the given Cubism {@code version}.
         *
         * @param version Cubism release version string
         * @return {@code true} when {@code version} satisfies the declared version boundaries
         */
        public boolean supportsVersion(final String version) {
            Objects.requireNonNull(version, "version");
            return matchesBoundaries(version, supportedSince, supportedRange);
        }

        /** Returns the base method contract for {@code methodKey}, failing closed if absent. */
        public MethodContract method(final String methodKey) {
            Objects.requireNonNull(methodKey, "methodKey");
            final MethodContract entry = methods.get(methodKey);
            if (entry == null) {
                throw new IllegalStateException(
                        "bytecode contract '" + contractId + "' declares no method '" + methodKey + "'");
            }
            return entry;
        }

        /** Returns the version-resolved method contract for {@code methodKey}. */
        public MethodContract method(final String methodKey, final String version) {
            final MethodContract base = method(methodKey);
            return version == null ? base : base.forVersion(version);
        }
    }

    /** Scratch local-variable allocation budget and optional named slot groups. */
    public record ScratchSlotSpec(
            int budget, int safetyMargin, List<String> names, Map<String, List<Integer>> slotGroups) {

        /** Empty scratch specification for methods requiring zero injected locals. */
        public static final ScratchSlotSpec EMPTY = new ScratchSlotSpec(0, 0, List.of(), Map.of());

        public ScratchSlotSpec {
            if (budget < 0) {
                throw new IllegalArgumentException("scratch budget must be non-negative: " + budget);
            }
            if (safetyMargin < 0) {
                throw new IllegalArgumentException("scratch safetyMargin must be non-negative: " + safetyMargin);
            }
            names = List.copyOf(Objects.requireNonNull(names, "names"));
            final Map<String, List<Integer>> copy = new LinkedHashMap<>();
            for (final Map.Entry<String, List<Integer>> entry :
                    Objects.requireNonNull(slotGroups, "slotGroups").entrySet()) {
                copy.put(entry.getKey(), List.copyOf(entry.getValue()));
            }
            slotGroups = Collections.unmodifiableMap(copy);
        }

        /** Returns a defensive {@code int[]} copy of the named relative scratch-slot group. */
        public int[] slotGroup(final String groupName) {
            Objects.requireNonNull(groupName, "groupName");
            final List<Integer> values = slotGroups.get(groupName);
            if (values == null) {
                throw new IllegalStateException("scratch slot group '" + groupName + "' not declared");
            }
            final int[] result = new int[values.size()];
            for (int i = 0; i < values.size(); i++) {
                result[i] = values.get(i);
            }
            return result;
        }
    }

    /** Per-version partial override of a method contract. */
    public record MethodOverride(
            String owner,
            String method,
            String descriptor,
            Map<String, Integer> hostSlots,
            ScratchSlotSpec scratchSlots,
            List<String> expectedShape) {

        public MethodOverride {
            hostSlots = hostSlots == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(hostSlots));
            expectedShape = expectedShape == null ? null : List.copyOf(expectedShape);
        }
    }

    /** One method entry inside a versioned bytecode contract. */
    public record MethodContract(
            String id,
            String owner,
            String method,
            String descriptor,
            String supportedSince,
            String supportedRange,
            Map<String, Integer> hostSlots,
            ScratchSlotSpec scratchSlots,
            List<String> expectedShape,
            Map<String, MethodOverride> overrides,
            Set<String> unsupportedVersions) {

        public MethodContract {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(descriptor, "descriptor");
            hostSlots =
                    Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(hostSlots, "hostSlots")));
            scratchSlots = Objects.requireNonNull(scratchSlots, "scratchSlots");
            expectedShape = List.copyOf(Objects.requireNonNull(expectedShape, "expectedShape"));
            overrides =
                    Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(overrides, "overrides")));
            unsupportedVersions = Collections.unmodifiableSet(
                    new LinkedHashSet<>(Objects.requireNonNull(unsupportedVersions, "unsupportedVersions")));
        }

        /**
         * Returns whether this method contract applies to the given Cubism {@code version}.
         *
         * @param version Cubism release version string
         * @return {@code true} when {@code version} satisfies the declared boundaries and is not marked unsupported
         */
        public boolean supportsVersion(final String version) {
            Objects.requireNonNull(version, "version");
            if (!matchesBoundaries(version, supportedSince, supportedRange)) {
                return false;
            }
            for (final String unsupportedSpec : unsupportedVersions) {
                if (matchesVersionSpec(version, unsupportedSpec)) {
                    return false;
                }
            }
            return true;
        }

        /** Returns the declared host local-variable slot index for {@code slotName}, failing closed if absent. */
        public int hostSlot(final String slotName) {
            Objects.requireNonNull(slotName, "slotName");
            final Integer slot = hostSlots.get(slotName);
            if (slot == null) {
                throw new IllegalStateException(
                        "method contract '" + id + "' declares no host slot '" + slotName + "'");
            }
            return slot;
        }

        /** Returns whether this method contract declares an explicit expected instruction shape. */
        public boolean hasExpectedShape() {
            return !expectedShape.isEmpty();
        }

        /** Applies any version-specific override, returning an immutable resolved {@link MethodContract}. */
        public MethodContract forVersion(final String version) {
            Objects.requireNonNull(version, "version");
            MethodOverride override = overrides.get(version);
            if (override == null) {
                for (final Map.Entry<String, MethodOverride> entry : overrides.entrySet()) {
                    if (entry.getKey().contains(RANGE_SEPARATOR) && matchesVersionSpec(version, entry.getKey())) {
                        override = entry.getValue();
                        break;
                    }
                }
            }
            if (override == null) {
                return this;
            }
            final Map<String, Integer> mergedSlots;
            if (override.hostSlots() == null) {
                mergedSlots = hostSlots;
            } else {
                final Map<String, Integer> combined = new LinkedHashMap<>(hostSlots);
                combined.putAll(override.hostSlots());
                mergedSlots = combined;
            }
            return new MethodContract(
                    id,
                    override.owner() != null ? override.owner() : owner,
                    override.method() != null ? override.method() : method,
                    override.descriptor() != null ? override.descriptor() : descriptor,
                    supportedSince,
                    supportedRange,
                    mergedSlots,
                    override.scratchSlots() != null ? override.scratchSlots() : scratchSlots,
                    override.expectedShape() != null ? override.expectedShape() : expectedShape,
                    Map.of(),
                    unsupportedVersions);
        }

        /** Returns whether this contract's owner/method/descriptor pattern admits the given target triple. */
        public boolean matchesSignature(final String targetOwner, final String targetMethod, final String targetDesc) {
            final boolean ownerOk = owner == null || WILDCARD.equals(owner) || owner.equals(targetOwner);
            final boolean methodOk = WILDCARD.equals(method) || method.equals(targetMethod);
            final boolean descOk = WILDCARD.equals(descriptor) || descriptor.equals(targetDesc);
            return ownerOk && methodOk && descOk;
        }

        /**
         * Resolves this contract or a declared per-version override whose signature admits
         * {@code (targetOwner, targetMethod, targetDesc)}, or {@code null} when none matches.
         *
         * @param targetOwner internal class name
         * @param targetMethod exact method name
         * @param targetDesc exact JVM method descriptor
         * @return matching resolved {@link MethodContract}, or {@code null}
         */
        public MethodContract matchVersioned(
                final String targetOwner, final String targetMethod, final String targetDesc) {
            if (matchesSignature(targetOwner, targetMethod, targetDesc)) {
                return this;
            }
            for (final String version : overrides.keySet()) {
                final MethodContract resolved = forVersion(version);
                if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)) {
                    return resolved;
                }
            }
            return null;
        }
    }

    // ---- schema conversion and fail-closed validation ----

    private static BytecodeContract toContract(
            final Map<String, Object> root,
            final String source,
            final ReferenceResolver resolver,
            final Set<String> allowedFullWildcardEntries) {
        final String format = requireString(root, "format", source);
        if (!FORMAT.equals(format)) {
            throw new IllegalStateException("bytecode contract format must be " + FORMAT + " in " + source);
        }
        final int schemaVersion = requireNonNegativeInt(root, "schemaVersion", source);
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalStateException(
                    "unsupported bytecode contract schemaVersion " + schemaVersion + " in " + source);
        }
        final String contractId = requireString(root, "contractId", source);
        final String status = requireString(root, "status", source);
        if (!VERIFIED_STATUS.equals(status)) {
            throw new IllegalStateException(
                    "bytecode contract status must be " + VERIFIED_STATUS + " (got " + status + ") in " + source);
        }
        final String cubismVersion = requireString(root, "cubismVersion", source);
        final String supportedSince = optionalVersion(root, "supportedSince", "supportedSince", source);
        final String supportedRange = optionalVersionRange(root, "supportedRange", "supportedRange", source);
        final Map<String, Object> methodsRaw = requireObject(root, "methods", source);
        if (methodsRaw.isEmpty()) {
            throw new IllegalStateException("bytecode contract methods must not be empty in " + source);
        }
        final Map<String, MethodContract> methods = new LinkedHashMap<>();
        for (final Map.Entry<String, Object> entry : methodsRaw.entrySet()) {
            if (entry.getKey().isBlank()) {
                throw new IllegalStateException("blank method key in " + source);
            }
            final Map<String, Object> methodObj = asObject(entry.getValue(), "methods." + entry.getKey(), source);
            final MethodContract methodContract = toMethodContract(
                    contractId, entry.getKey(), methodObj, supportedSince, supportedRange, source, resolver);
            if (isVacuous(methodContract)) {
                final String baselineKey = contractId + "#" + entry.getKey();
                if (!allowedFullWildcardEntries.contains(baselineKey)) {
                    throw new IllegalStateException("verified bytecode contract method '" + baselineKey
                            + "' cannot use full wildcards without a concrete signature or transitional baseline"
                            + " registration in " + source);
                }
            }
            methods.put(entry.getKey(), methodContract);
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
            final String contractId,
            final String id,
            final Map<String, Object> obj,
            final String contractSupportedSince,
            final String contractSupportedRange,
            final String source,
            final ReferenceResolver resolver) {
        final String owner = optionalString(obj, "owner", source);
        final String method = requireString(obj, "method", source);
        final String descriptor = requireString(obj, "descriptor", source);
        validateSymbolicReferenceSyntax(owner, "methods." + id + ".owner", source);
        validateSymbolicReferenceSyntax(method, "methods." + id + ".method", source);
        validateSymbolicReferenceSyntax(descriptor, "methods." + id + ".descriptor", source);
        final String supportedSince =
                optionalVersion(obj, "supportedSince", "methods." + id + ".supportedSince", source);
        final String supportedRange =
                optionalVersionRange(obj, "supportedRange", "methods." + id + ".supportedRange", source);
        final Map<String, Integer> hostSlots = parseHostSlots(obj.get("hostSlots"), "methods." + id, source);
        final ScratchSlotSpec scratchSlots = parseScratchSlots(obj.get("scratchSlots"), "methods." + id, source);
        final List<String> expectedShape = parseExpectedShape(obj.get("expectedShape"), "methods." + id, source);
        final Map<String, MethodOverride> overrides = new LinkedHashMap<>();
        final Set<String> unsupportedVersions = new LinkedHashSet<>();
        boolean hasSymbolicRef =
                isSymbolicReference(owner) || isSymbolicReference(method) || isSymbolicReference(descriptor);
        if (obj.containsKey("overrides") && obj.get("overrides") != null) {
            final Map<String, Object> rawOverrides =
                    asObject(obj.get("overrides"), "methods." + id + ".overrides", source);
            for (final Map.Entry<String, Object> entry : rawOverrides.entrySet()) {
                final String overridePath = "methods." + id + ".overrides." + entry.getKey();
                validateVersionSpec(entry.getKey(), overridePath, source);
                if (entry.getValue() == null) {
                    unsupportedVersions.add(entry.getKey());
                    continue;
                }
                final Map<String, Object> ovObj = asObject(entry.getValue(), overridePath, source);
                final String ovOwner = optionalString(ovObj, "owner", source);
                final String ovMethod = optionalString(ovObj, "method", source);
                final String ovDesc = optionalString(ovObj, "descriptor", source);
                validateSymbolicReferenceSyntax(ovOwner, overridePath + ".owner", source);
                validateSymbolicReferenceSyntax(ovMethod, overridePath + ".method", source);
                validateSymbolicReferenceSyntax(ovDesc, overridePath + ".descriptor", source);
                if (isSymbolicReference(ovOwner) || isSymbolicReference(ovMethod) || isSymbolicReference(ovDesc)) {
                    hasSymbolicRef = true;
                }
                overrides.put(
                        entry.getKey(),
                        new MethodOverride(
                                ovOwner,
                                ovMethod,
                                ovDesc,
                                ovObj.containsKey("hostSlots")
                                        ? parseHostSlots(ovObj.get("hostSlots"), entry.getKey(), source)
                                        : null,
                                ovObj.containsKey("scratchSlots")
                                        ? parseScratchSlots(ovObj.get("scratchSlots"), entry.getKey(), source)
                                        : null,
                                ovObj.containsKey("expectedShape")
                                        ? parseExpectedShape(ovObj.get("expectedShape"), entry.getKey(), source)
                                        : null));
            }
        }
        final MethodContract rawContract = new MethodContract(
                id,
                owner,
                method,
                descriptor,
                supportedSince,
                supportedRange,
                hostSlots,
                scratchSlots,
                expectedShape,
                overrides,
                unsupportedVersions);
        if (!hasSymbolicRef) {
            return rawContract;
        }
        return expandSymbolicReferences(
                contractId, rawContract, contractSupportedSince, contractSupportedRange, source, resolver);
    }

    private static MethodContract expandSymbolicReferences(
            final String contractId,
            final MethodContract raw,
            final String contractSupportedSince,
            final String contractSupportedRange,
            final String source,
            final ReferenceResolver resolver) {
        final Map<String, Map<String, String>> refCache = new LinkedHashMap<>();
        final List<String> reviewedVersions = resolver.reviewedVersions();
        final Set<String> expandedUnsupported = new LinkedHashSet<>(raw.unsupportedVersions());
        record ResolvedVersion(
                String owner,
                String method,
                String descriptor,
                Map<String, Integer> overrideHostSlots,
                ScratchSlotSpec overrideScratchSlots,
                List<String> overrideExpectedShape) {}
        final Map<String, ResolvedVersion> resolvedByVersion = new LinkedHashMap<>();

        for (final String version : reviewedVersions) {
            if (!matchesBoundaries(version, contractSupportedSince, contractSupportedRange)
                    || !raw.supportsVersion(version)) {
                continue;
            }
            final MethodOverride explicitOverride = findOverrideForVersion(raw.overrides(), version);
            final String rawOwner = (explicitOverride != null && explicitOverride.owner() != null)
                    ? explicitOverride.owner()
                    : raw.owner();
            final String rawMethod = (explicitOverride != null && explicitOverride.method() != null)
                    ? explicitOverride.method()
                    : raw.method();
            final String rawDesc = (explicitOverride != null && explicitOverride.descriptor() != null)
                    ? explicitOverride.descriptor()
                    : raw.descriptor();

            final String resolvedOwner = resolveFieldForVersion(rawOwner, version, refCache, resolver, source);
            final String resolvedMethod = resolveFieldForVersion(rawMethod, version, refCache, resolver, source);
            final String resolvedDesc = resolveFieldForVersion(rawDesc, version, refCache, resolver, source);
            if ((isSymbolicReference(rawOwner) && resolvedOwner == null)
                    || (isSymbolicReference(rawMethod) && resolvedMethod == null)
                    || (isSymbolicReference(rawDesc) && resolvedDesc == null)) {
                expandedUnsupported.add(version);
                continue;
            }
            if (resolvedMethod == null || resolvedDesc == null) {
                throw new IllegalStateException("resolved method or descriptor was null for '" + contractId + "#"
                        + raw.id() + "' at version " + version + " in " + source);
            }
            resolvedByVersion.put(
                    version,
                    new ResolvedVersion(
                            resolvedOwner,
                            resolvedMethod,
                            resolvedDesc,
                            explicitOverride != null ? explicitOverride.hostSlots() : null,
                            explicitOverride != null ? explicitOverride.scratchSlots() : null,
                            explicitOverride != null ? explicitOverride.expectedShape() : null));
        }

        if (resolvedByVersion.isEmpty()) {
            throw new IllegalStateException("symbolic references in '" + contractId + "#" + raw.id()
                    + "' resolved for zero reviewed versions in " + source);
        }

        ResolvedVersion base = null;
        for (final ResolvedVersion candidate : resolvedByVersion.values()) {
            base = candidate;
        }
        final Map<String, MethodOverride> expandedOverrides = new LinkedHashMap<>();
        for (final Map.Entry<String, ResolvedVersion> entry : resolvedByVersion.entrySet()) {
            final ResolvedVersion rv = entry.getValue();
            final boolean sameSignature = Objects.equals(rv.owner(), base.owner())
                    && Objects.equals(rv.method(), base.method())
                    && Objects.equals(rv.descriptor(), base.descriptor());
            final boolean hasExtraOverride = rv.overrideHostSlots() != null
                    || rv.overrideScratchSlots() != null
                    || rv.overrideExpectedShape() != null;
            if (!sameSignature || hasExtraOverride) {
                expandedOverrides.put(
                        entry.getKey(),
                        new MethodOverride(
                                rv.owner(),
                                rv.method(),
                                rv.descriptor(),
                                rv.overrideHostSlots(),
                                rv.overrideScratchSlots(),
                                rv.overrideExpectedShape()));
            }
        }
        return new MethodContract(
                raw.id(),
                base.owner(),
                base.method(),
                base.descriptor(),
                raw.supportedSince(),
                raw.supportedRange(),
                raw.hostSlots(),
                raw.scratchSlots(),
                raw.expectedShape(),
                expandedOverrides,
                expandedUnsupported);
    }

    private static MethodOverride findOverrideForVersion(
            final Map<String, MethodOverride> overrides, final String version) {
        final MethodOverride exact = overrides.get(version);
        if (exact != null) {
            return exact;
        }
        for (final Map.Entry<String, MethodOverride> entry : overrides.entrySet()) {
            if (entry.getKey().contains(RANGE_SEPARATOR) && matchesVersionSpec(version, entry.getKey())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private static String resolveFieldForVersion(
            final String value,
            final String version,
            final Map<String, Map<String, String>> refCache,
            final ReferenceResolver resolver,
            final String source) {
        if (!isSymbolicReference(value)) {
            return value;
        }
        final Map<String, String> byVersion = refCache.computeIfAbsent(value, ref -> {
            if (ref.startsWith(TARGET_TABLE_REF_PREFIX)) {
                final String rest = ref.substring(TARGET_TABLE_REF_PREFIX.length());
                final int hash = rest.indexOf('#');
                final String tableId = rest.substring(0, hash);
                final String key = rest.substring(hash + 1);
                return resolver.resolveTargetTableValue(tableId, key);
            }
            final String alias = ref.substring(1);
            return resolver.resolveCatalogAlias(alias);
        });
        if (byVersion == null) {
            throw new IllegalStateException("unresolvable symbolic reference '" + value + "' in " + source);
        }
        return byVersion.get(version);
    }

    static boolean isSymbolicReference(final String value) {
        return value != null && !value.isEmpty() && value.charAt(0) == '@';
    }

    private static void validateSymbolicReferenceSyntax(final String value, final String path, final String source) {
        if (!isSymbolicReference(value)) {
            return;
        }
        if (value.startsWith(TARGET_TABLE_REF_PREFIX)) {
            final String rest = value.substring(TARGET_TABLE_REF_PREFIX.length());
            final int hash = rest.indexOf('#');
            if (hash <= 0 || hash != rest.lastIndexOf('#') || hash == rest.length() - 1) {
                throw new IllegalStateException("invalid targetTable reference '" + value + "' at " + path + " in "
                        + source + " (expected @targetTable:<tableId>#<key>)");
            }
            final String tableId = rest.substring(0, hash);
            final String key = rest.substring(hash + 1);
            if (!TABLE_ID_PATTERN.matcher(tableId).matches()
                    || !SYMBOL_NAME_PATTERN.matcher(key).matches()) {
                throw new IllegalStateException(
                        "invalid targetTable reference '" + value + "' at " + path + " in " + source);
            }
            return;
        }
        final String alias = value.substring(1);
        if (!SYMBOL_NAME_PATTERN.matcher(alias).matches()) {
            throw new IllegalStateException(
                    "invalid catalog alias reference '" + value + "' at " + path + " in " + source);
        }
    }

    static boolean isVacuous(final MethodContract method) {
        if (!isWildcardOrNull(method.owner())
                || !isWildcardOrNull(method.method())
                || !isWildcardOrNull(method.descriptor())) {
            return false;
        }
        for (final MethodOverride override : method.overrides().values()) {
            if (!isWildcardOrNull(override.owner())
                    || !isWildcardOrNull(override.method())
                    || !isWildcardOrNull(override.descriptor())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isWildcardOrNull(final String value) {
        return value == null || WILDCARD.equals(value);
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

    private static String requireString(final Map<String, Object> obj, final String key, final String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw new IllegalStateException("missing required string field '" + key + "' in " + source);
        }
        return asNonBlankString(obj.get(key), key, source);
    }

    private static String optionalString(final Map<String, Object> obj, final String key, final String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            return null;
        }
        return asNonBlankString(obj.get(key), key, source);
    }

    private static String optionalVersion(
            final Map<String, Object> obj, final String key, final String path, final String source) {
        final String value = optionalString(obj, key, source);
        if (value == null) {
            return null;
        }
        if (!VERSION_PATTERN.matcher(value).matches()) {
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
        if (!isValidVersionRange(value)) {
            throw new IllegalStateException("invalid version range '" + value + "' at " + path + " in " + source);
        }
        return value;
    }

    private static void validateVersionSpec(final String spec, final String path, final String source) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalStateException("blank override version key at " + path + " in " + source);
        }
        if (spec.contains(RANGE_SEPARATOR)) {
            if (!isValidVersionRange(spec)) {
                throw new IllegalStateException(
                        "invalid override version range '" + spec + "' at " + path + " in " + source);
            }
        } else if (!VERSION_PATTERN.matcher(spec).matches()) {
            throw new IllegalStateException("invalid override version '" + spec + "' at " + path + " in " + source);
        }
    }

    private static boolean matchesBoundaries(
            final String version, final String supportedSince, final String supportedRange) {
        if (supportedSince != null && compareVersions(version, supportedSince) < 0) {
            return false;
        }
        if (supportedRange != null && !matchesVersionSpec(version, supportedRange)) {
            return false;
        }
        return true;
    }

    private static boolean matchesVersionSpec(final String version, final String spec) {
        final int sep = spec.indexOf(RANGE_SEPARATOR);
        if (sep < 0) {
            return version.equals(spec);
        }
        final String start = spec.substring(0, sep);
        final String end = spec.substring(sep + RANGE_SEPARATOR.length());
        return compareVersions(version, start) >= 0 && compareVersions(version, end) <= 0;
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

    private static int requireNonNegativeInt(final Map<String, Object> obj, final String key, final String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw new IllegalStateException("missing required integer field '" + key + "' in " + source);
        }
        return asNonNegativeInt(obj.get(key), key, source);
    }

    private static Map<String, Object> requireObject(
            final Map<String, Object> obj, final String key, final String source) {
        if (!obj.containsKey(key) || obj.get(key) == null) {
            throw new IllegalStateException("missing required object field '" + key + "' in " + source);
        }
        return asObject(obj.get(key), key, source);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(final Object value, final String path, final String source) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        throw new IllegalStateException("expected JSON object at " + path + " in " + source);
    }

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

    // ---- minimal zero-dependency strict JSON reader ----

    private static final class JsonReader {

        private final String json;
        private final String source;
        private int pos;

        private JsonReader(final String json, final String source) {
            this.json = json;
            this.source = source;
        }

        private Map<String, Object> readObject() {
            skipWhitespace();
            expect('{');
            final Map<String, Object> result = new LinkedHashMap<>();
            skipWhitespace();
            if (pos < json.length() && json.charAt(pos) == '}') {
                pos++;
                return result;
            }
            while (true) {
                skipWhitespace();
                final String key = readString();
                skipWhitespace();
                expect(':');
                skipWhitespace();
                final Object value = readValue();
                if (result.containsKey(key)) {
                    throw new IllegalStateException("duplicate JSON key '" + key + "' in " + source);
                }
                result.put(key, value);
                skipWhitespace();
                if (pos >= json.length()) {
                    throw new IllegalStateException("unexpected end of JSON in " + source);
                }
                if (json.charAt(pos) == '}') {
                    pos++;
                    return result;
                }
                expect(',');
            }
        }

        private List<Object> readArray() {
            expect('[');
            final List<Object> items = new ArrayList<>();
            skipWhitespace();
            if (pos < json.length() && json.charAt(pos) == ']') {
                pos++;
                return items;
            }
            while (true) {
                skipWhitespace();
                items.add(readValue());
                skipWhitespace();
                if (pos >= json.length()) {
                    throw new IllegalStateException("unexpected end of JSON in " + source);
                }
                if (json.charAt(pos) == ']') {
                    pos++;
                    return items;
                }
                expect(',');
            }
        }

        private Object readValue() {
            skipWhitespace();
            if (pos >= json.length()) {
                throw new IllegalStateException("unexpected end of JSON in " + source);
            }
            final char ch = json.charAt(pos);
            return switch (ch) {
                case '{' -> readObject();
                case '[' -> readArray();
                case '"' -> readString();
                case 't' -> readLiteral("true", Boolean.TRUE);
                case 'f' -> readLiteral("false", Boolean.FALSE);
                case 'n' -> readLiteral("null", null);
                default -> {
                    if (ch == '-' || (ch >= '0' && ch <= '9')) {
                        yield readInteger();
                    }
                    throw new IllegalStateException("unexpected token '" + ch + "' at " + pos + " in " + source);
                }
            };
        }

        private Object readLiteral(final String literal, final Object value) {
            if (json.startsWith(literal, pos)) {
                pos += literal.length();
                return value;
            }
            throw new IllegalStateException("invalid literal at " + pos + " in " + source);
        }

        private Long readInteger() {
            final int start = pos;
            if (json.charAt(pos) == '-') {
                pos++;
            }
            if (pos >= json.length() || json.charAt(pos) < '0' || json.charAt(pos) > '9') {
                throw new IllegalStateException("invalid number at " + start + " in " + source);
            }
            while (pos < json.length() && json.charAt(pos) >= '0' && json.charAt(pos) <= '9') {
                pos++;
            }
            try {
                return Long.parseLong(json.substring(start, pos));
            } catch (final NumberFormatException failure) {
                throw new IllegalStateException("integer out of range at " + start + " in " + source, failure);
            }
        }

        private String readString() {
            expect('"');
            final StringBuilder out = new StringBuilder();
            while (pos < json.length()) {
                final char ch = json.charAt(pos++);
                if (ch == '"') {
                    return out.toString();
                }
                if (ch == '\\') {
                    if (pos >= json.length()) {
                        throw new IllegalStateException("unterminated escape in " + source);
                    }
                    final char esc = json.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> out.append(esc);
                        case 'b' -> out.append('\b');
                        case 'f' -> out.append('\f');
                        case 'n' -> out.append('\n');
                        case 'r' -> out.append('\r');
                        case 't' -> out.append('\t');
                        case 'u' -> {
                            if (pos + 4 > json.length()) {
                                throw new IllegalStateException("unterminated unicode escape in " + source);
                            }
                            final String hex = json.substring(pos, pos + 4);
                            pos += 4;
                            try {
                                out.append((char) Integer.parseInt(hex, 16));
                            } catch (final NumberFormatException failure) {
                                throw new IllegalStateException("invalid unicode escape in " + source, failure);
                            }
                        }
                        default -> throw new IllegalStateException("invalid escape '\\" + esc + "' in " + source);
                    }
                } else {
                    out.append(ch);
                }
            }
            throw new IllegalStateException("unterminated string in " + source);
        }

        private void expect(final char expected) {
            if (pos >= json.length() || json.charAt(pos) != expected) {
                final String actual = pos < json.length() ? "'" + json.charAt(pos) + "'" : "end of input";
                throw new IllegalStateException(
                        "expected '" + expected + "' but found " + actual + " at " + pos + " in " + source);
            }
            pos++;
        }

        private void expectEnd() {
            skipWhitespace();
            if (pos != json.length()) {
                throw new IllegalStateException("trailing content at " + pos + " in " + source);
            }
        }

        private void skipWhitespace() {
            while (pos < json.length()) {
                final char ch = json.charAt(pos);
                if (ch != ' ' && ch != '\t' && ch != '\n' && ch != '\r') {
                    break;
                }
                pos++;
            }
        }
    }
}
