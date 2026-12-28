package dev.turboism.mapping.verification;

import dev.turboism.core.io.Sha256;
import dev.turboism.runtime.json.RuntimeJsonFields;
import dev.turboism.sdk.json.Json;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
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

    /** JVMS §4.6 method access flag bits keyed by lowercase contract modifier name. */
    private static final Map<String, Integer> ACCESS_FLAG_BITS = Map.of(
            "public", 0x0001,
            "private", 0x0002,
            "protected", 0x0004,
            "static", 0x0008,
            "final", 0x0010,
            "synchronized", 0x0020,
            "bridge", 0x0040,
            "native", 0x0100,
            "abstract", 0x0400,
            "synthetic", 0x1000);

    /**
     * Returns the JVMS access-flag bit for a contract modifier token, or throws if unknown.
     *
     * @param flagName lowercase JVM access-modifier token
     * @return corresponding JVMS method access flag bit
     */
    public static int accessFlagBit(final String flagName) {
        Objects.requireNonNull(flagName, "flagName");
        final Integer bit = ACCESS_FLAG_BITS.get(flagName);
        if (bit == null) {
            throw new IllegalArgumentException("unsupported JVM access flag: " + flagName);
        }
        return bit;
    }

    /**
     * Computes the bitwise OR mask for a set of contract modifier tokens.
     *
     * @param flagNames set of lowercase JVM access-modifier tokens
     * @return bitwise OR of the corresponding JVMS access flag bits
     */
    public static int accessMask(final Set<String> flagNames) {
        Objects.requireNonNull(flagNames, "flagNames");
        int mask = 0;
        for (final String flag : flagNames) {
            mask |= accessFlagBit(flag);
        }
        return mask;
    }

    /** Strict {@code MAJOR.MINOR.PATCH} pattern for machine-verifiable version boundaries. */
    private static final Pattern VERSION_PATTERN = Pattern.compile("\\d+\\.\\d+\\.\\d+");

    /** Allowed pattern for target-class table ids inside {@code @targetTable:<tableId>#<key>}. */
    private static final Pattern TABLE_ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._-]*");

    /** Allowed pattern for catalog aliases and target-table value keys. */
    private static final Pattern REF_TOKEN_PATTERN = Pattern.compile("[A-Za-z0-9_.$][A-Za-z0-9_.$-]*");

    /**
     * Returns whether {@code value} is a valid 64-character lowercase SHA-256 hex string.
     *
     * @param value candidate digest string
     * @return {@code true} when {@code value} matches {@code [0-9a-f]{64}}
     */
    public static boolean isValidShapeSha256(final String value) {
        return Sha256.isHex(value);
    }

    /**
     * Computes the canonical length-prefixed SHA-256 hex digest of an instruction-shape token list.
     *
     * <p>Encodes the 4-byte big-endian token count followed by each token's 4-byte big-endian UTF-8
     * byte length and UTF-8 bytes so no token boundary or delimiter collision is possible.</p>
     *
     * @param tokens immutable or ordered instruction shape tokens
     * @return 64-character lowercase hexadecimal SHA-256 digest
     */
    public static String digestShape(final List<String> tokens) {
        Objects.requireNonNull(tokens, "tokens");
        final MessageDigest digest = Sha256.digest();
        final byte[] intBuf = new byte[4];
        updateIntBigEndian(digest, intBuf, tokens.size());
        for (final String token : tokens) {
            Objects.requireNonNull(token, "token");
            final byte[] utf8 = token.getBytes(StandardCharsets.UTF_8);
            updateIntBigEndian(digest, intBuf, utf8.length);
            digest.update(utf8);
        }
        return Sha256.hex(digest);
    }

    private static void updateIntBigEndian(final MessageDigest digest, final byte[] buf, final int value) {
        buf[0] = (byte) (value >>> 24);
        buf[1] = (byte) (value >>> 16);
        buf[2] = (byte) (value >>> 8);
        buf[3] = (byte) value;
        digest.update(buf, 0, 4);
    }

    /** Prefix marking a {@code target-classes/*.json} named-value reference. */
    public static final String TARGET_TABLE_REF_PREFIX = "@targetTable:";

    /** Prefix marking a host catalog alias or target-table reference. */
    private static final char REFERENCE_PREFIX = '@';

    /** Inclusive version-range separator. */
    private static final String RANGE_SEPARATOR = "..";

    /** Classpath directory holding every versioned bytecode contract resource. */
    private static final String RESOURCE_PREFIX = "dev/turboism/mapping/bytecode-contracts/";

    /** File extension of a bytecode contract resource. */
    private static final String RESOURCE_SUFFIX = ".json";

    /** Bundled transition baseline resource for legacy all-wildcard VERIFIED entries. */
    private static final String BASELINE_RESOURCE = "META-INF/turboism/bytecode-contract-coverage-baseline.json";

    /** Parsed contracts keyed by contract id; all values are deeply immutable. */
    private static final Map<String, BytecodeContract> CACHE = new ConcurrentHashMap<>();

    /** Lazily loaded immutable set of legacy {@code contractId#methodKey} all-wildcard exemptions. */
    private static volatile Set<String> bundledAllowedWildcardKeys;

    /** Strategy for resolving {@code @<catalogAlias>} and {@code @targetTable:<tableId>#<key>} references. */
    interface ReferenceResolver {
        Optional<String> resolveCatalogClass(String alias, String version);

        Optional<String> resolveTargetTableValue(String tableId, String version, String key);

        List<String> reviewedVersions();
    }

    /** Production resolver backed by {@link ReviewedResourceTable}'s immutable caches. */
    static final ReferenceResolver DEFAULT_RESOLVER = new ReferenceResolver() {
        @Override
        public Optional<String> resolveCatalogClass(final String alias, final String version) {
            return ReviewedResourceTable.catalogClass(alias, version);
        }

        @Override
        public Optional<String> resolveTargetTableValue(final String tableId, final String version, final String key) {
            return ReviewedResourceTable.optionalValue(tableId, version, key);
        }

        @Override
        public List<String> reviewedVersions() {
            return ReviewedResourceTable.reviewedVersions();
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
        return parse(json, source, loadBundledAllowedWildcardKeys());
    }

    static BytecodeContract parse(final String json, final String source, final Set<String> allowedAllWildcardKeys) {
        Objects.requireNonNull(json, "json");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(allowedAllWildcardKeys, "allowedAllWildcardKeys");
        final Map<String, Object> root = parseJsonObject(json, source);
        return toContract(root, source, allowedAllWildcardKeys);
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

    /**
     * One parsed, verified {@code turboism.bytecode.contract} v1 document.
     *
     * @param contractId the contract id
     * @param schemaVersion the schema version
     * @param status the status
     * @param cubismVersion the cubism version
     * @param supportedSince the supported since
     * @param supportedRange the supported range
     * @param methods the methods
     * @param metadata the metadata
     */
    public record BytecodeContract(
            String contractId,
            int schemaVersion,
            String status,
            String cubismVersion,
            String supportedSince,
            String supportedRange,
            Map<String, MethodContract> methods,
            Map<String, String> metadata) {

        /**
         * Creates a new {@code BytecodeContract} instance.
         *
         * @param contractId the contract id
         * @param schemaVersion the schema version
         * @param status the status
         * @param cubismVersion the cubism version
         * @param supportedSince the supported since
         * @param supportedRange the supported range
         * @param methods the methods
         * @param metadata the metadata
         */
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

        /**
         * Returns the base method contract for {@code methodKey}, failing closed if absent.
         *
         * @param methodKey the method key
         * @return the method
         */
        public MethodContract method(final String methodKey) {
            Objects.requireNonNull(methodKey, "methodKey");
            final MethodContract entry = methods.get(methodKey);
            if (entry == null) {
                throw new IllegalStateException(
                        "bytecode contract '" + contractId + "' declares no method '" + methodKey + "'");
            }
            return entry;
        }

        /**
         * Returns the version-resolved method contract for {@code methodKey}.
         *
         * @param methodKey the method key
         * @param version the version
         * @return the method
         */
        public MethodContract method(final String methodKey, final String version) {
            final MethodContract base = method(methodKey);
            return version == null ? base : base.forVersion(version);
        }
    }

    /**
     * Scratch local-variable allocation budget and optional named slot groups.
     *
     * @param budget the budget
     * @param safetyMargin the safety margin
     * @param names the names
     * @param slotGroups the slot groups
     */
    public record ScratchSlotSpec(
            int budget, int safetyMargin, List<String> names, Map<String, List<Integer>> slotGroups) {

        /** Empty scratch specification for methods requiring zero injected locals. */
        public static final ScratchSlotSpec EMPTY = new ScratchSlotSpec(0, 0, List.of(), Map.of());

        /**
         * Creates a new {@code ScratchSlotSpec} instance.
         *
         * @param budget the budget
         * @param safetyMargin the safety margin
         * @param names the names
         * @param slotGroups the slot groups
         */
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

        /**
         * Returns a defensive {@code int[]} copy of the named relative scratch-slot group.
         *
         * @param groupName the group name
         * @return the slot group
         */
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

    /**
     * One referenced host field verified alongside a bytecode method contract.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record FieldReference(String owner, String name, String descriptor) {
        /**
         * Validates that owner, name, and descriptor are non-null.
         *
         * @param owner internal class name or reference token of the field owner
         * @param name field name or reference token
         * @param descriptor JVM field descriptor or reference token
         */
        public FieldReference {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * One referenced host callee verified alongside a bytecode method contract.
     *
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     */
    public record CalleeReference(String owner, String method, String descriptor) {
        /**
         * Validates that owner, method, and descriptor are non-null.
         *
         * @param owner internal class name or reference token of the callee owner
         * @param method callee method name or reference token
         * @param descriptor JVM method descriptor or reference token
         */
        public CalleeReference {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * Per-version partial override of a method contract.
     *
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     * @param requiredAccess the required access
     * @param forbiddenAccess the forbidden access
     * @param referencedFields the referenced fields
     * @param referencedCallees the referenced callees
     * @param hostSlots the host slots
     * @param scratchSlots the scratch slots
     * @param expectedShape the expected shape
     */
    public record MethodOverride(
            String owner,
            String method,
            String descriptor,
            Set<String> requiredAccess,
            Set<String> forbiddenAccess,
            List<FieldReference> referencedFields,
            List<CalleeReference> referencedCallees,
            Map<String, Integer> hostSlots,
            ScratchSlotSpec scratchSlots,
            List<String> expectedShape,
            String expectedShapeSha256) {

        /**
         * Creates a new {@code MethodOverride} instance.
         *
         * @param owner the owner
         * @param method the method
         * @param descriptor the descriptor
         * @param requiredAccess the required access
         * @param forbiddenAccess the forbidden access
         * @param referencedFields the referenced fields
         * @param referencedCallees the referenced callees
         * @param hostSlots the host slots
         * @param scratchSlots the scratch slots
         * @param expectedShape the expected shape
         * @param expectedShapeSha256 optional 64-character lowercase SHA-256 hex digest of the expected shape
         */
        public MethodOverride {
            requiredAccess =
                    requiredAccess == null ? null : Collections.unmodifiableSet(new LinkedHashSet<>(requiredAccess));
            forbiddenAccess =
                    forbiddenAccess == null ? null : Collections.unmodifiableSet(new LinkedHashSet<>(forbiddenAccess));
            referencedFields = referencedFields == null ? null : List.copyOf(referencedFields);
            referencedCallees = referencedCallees == null ? null : List.copyOf(referencedCallees);
            hostSlots = hostSlots == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(hostSlots));
            expectedShape = expectedShape == null ? null : List.copyOf(expectedShape);
            if (expectedShapeSha256 != null && !isValidShapeSha256(expectedShapeSha256)) {
                throw new IllegalArgumentException(
                        "expectedShapeSha256 must be a 64-character lowercase hex string: " + expectedShapeSha256);
            }
        }

        /**
         * Creates a partial method override without an explicit {@code expectedShapeSha256} digest.
         *
         * @param owner optional owner override
         * @param method optional method-name override
         * @param descriptor optional JVM descriptor override
         * @param requiredAccess optional required access flags override
         * @param forbiddenAccess optional forbidden access flags override
         * @param referencedFields optional referenced fields override
         * @param referencedCallees optional referenced callees override
         * @param hostSlots optional host local-slot overrides
         * @param scratchSlots optional scratch-slot override
         * @param expectedShape optional expected-shape override
         */
        public MethodOverride(
                final String owner,
                final String method,
                final String descriptor,
                final Set<String> requiredAccess,
                final Set<String> forbiddenAccess,
                final List<FieldReference> referencedFields,
                final List<CalleeReference> referencedCallees,
                final Map<String, Integer> hostSlots,
                final ScratchSlotSpec scratchSlots,
                final List<String> expectedShape) {
            this(
                    owner,
                    method,
                    descriptor,
                    requiredAccess,
                    forbiddenAccess,
                    referencedFields,
                    referencedCallees,
                    hostSlots,
                    scratchSlots,
                    expectedShape,
                    null);
        }

        /**
         * Creates a partial method override without access-flag or referenced-member overrides.
         *
         * @param owner optional owner override
         * @param method optional method-name override
         * @param descriptor optional JVM descriptor override
         * @param hostSlots optional host local-slot overrides
         * @param scratchSlots optional scratch-slot override
         * @param expectedShape optional expected-shape override
         */
        public MethodOverride(
                final String owner,
                final String method,
                final String descriptor,
                final Map<String, Integer> hostSlots,
                final ScratchSlotSpec scratchSlots,
                final List<String> expectedShape) {
            this(owner, method, descriptor, null, null, null, null, hostSlots, scratchSlots, expectedShape, null);
        }
    }

    /**
     * One method entry inside a versioned bytecode contract.
     *
     * @param id the id
     * @param owner the owner
     * @param method the method
     * @param descriptor the descriptor
     * @param supportedSince the supported since
     * @param supportedRange the supported range
     * @param requiredAccess the required access
     * @param forbiddenAccess the forbidden access
     * @param referencedFields the referenced fields
     * @param referencedCallees the referenced callees
     * @param hostSlots the host slots
     * @param scratchSlots the scratch slots
     * @param expectedShape the expected shape
     * @param overrides the overrides
     * @param unsupportedVersions the unsupported versions
     */
    public record MethodContract(
            String id,
            String owner,
            String method,
            String descriptor,
            String supportedSince,
            String supportedRange,
            Set<String> requiredAccess,
            Set<String> forbiddenAccess,
            List<FieldReference> referencedFields,
            List<CalleeReference> referencedCallees,
            Map<String, Integer> hostSlots,
            ScratchSlotSpec scratchSlots,
            List<String> expectedShape,
            String expectedShapeSha256,
            Map<String, MethodOverride> overrides,
            Set<String> unsupportedVersions) {

        /**
         * Creates a new {@code MethodContract} instance.
         *
         * @param id the id
         * @param owner the owner
         * @param method the method
         * @param descriptor the descriptor
         * @param supportedSince the supported since
         * @param supportedRange the supported range
         * @param requiredAccess the required access
         * @param forbiddenAccess the forbidden access
         * @param referencedFields the referenced fields
         * @param referencedCallees the referenced callees
         * @param hostSlots the host slots
         * @param scratchSlots the scratch slots
         * @param expectedShape the expected shape
         * @param expectedShapeSha256 optional 64-character lowercase SHA-256 hex digest of the expected shape
         * @param overrides the overrides
         * @param unsupportedVersions the unsupported versions
         */
        public MethodContract {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(method, "method");
            Objects.requireNonNull(descriptor, "descriptor");
            requiredAccess = Collections.unmodifiableSet(
                    new LinkedHashSet<>(Objects.requireNonNull(requiredAccess, "requiredAccess")));
            forbiddenAccess = Collections.unmodifiableSet(
                    new LinkedHashSet<>(Objects.requireNonNull(forbiddenAccess, "forbiddenAccess")));
            referencedFields = List.copyOf(Objects.requireNonNull(referencedFields, "referencedFields"));
            referencedCallees = List.copyOf(Objects.requireNonNull(referencedCallees, "referencedCallees"));
            hostSlots =
                    Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(hostSlots, "hostSlots")));
            scratchSlots = Objects.requireNonNull(scratchSlots, "scratchSlots");
            expectedShape = List.copyOf(Objects.requireNonNull(expectedShape, "expectedShape"));
            if (expectedShapeSha256 != null && !isValidShapeSha256(expectedShapeSha256)) {
                throw new IllegalArgumentException(
                        "expectedShapeSha256 must be a 64-character lowercase hex string: " + expectedShapeSha256);
            }
            overrides =
                    Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(overrides, "overrides")));
            unsupportedVersions = Collections.unmodifiableSet(
                    new LinkedHashSet<>(Objects.requireNonNull(unsupportedVersions, "unsupportedVersions")));
        }

        /**
         * Creates a method contract without an explicit {@code expectedShapeSha256} digest.
         *
         * @param id contract-local method identifier
         * @param owner owner class or reference token
         * @param method method name or reference token
         * @param descriptor JVM method descriptor or reference token
         * @param supportedSince optional minimum supported Cubism version
         * @param supportedRange optional inclusive supported Cubism version range
         * @param requiredAccess required JVM access modifiers
         * @param forbiddenAccess forbidden JVM access modifiers
         * @param referencedFields referenced host fields
         * @param referencedCallees referenced host callees
         * @param hostSlots declared host local-variable slots
         * @param scratchSlots declared scratch-slot allocation spec
         * @param expectedShape declared expected bytecode shape assertions
         * @param overrides per-version partial overrides
         * @param unsupportedVersions explicitly unsupported Cubism versions or ranges
         */
        public MethodContract(
                final String id,
                final String owner,
                final String method,
                final String descriptor,
                final String supportedSince,
                final String supportedRange,
                final Set<String> requiredAccess,
                final Set<String> forbiddenAccess,
                final List<FieldReference> referencedFields,
                final List<CalleeReference> referencedCallees,
                final Map<String, Integer> hostSlots,
                final ScratchSlotSpec scratchSlots,
                final List<String> expectedShape,
                final Map<String, MethodOverride> overrides,
                final Set<String> unsupportedVersions) {
            this(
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
                    null,
                    overrides,
                    unsupportedVersions);
        }

        /**
         * Creates a method contract without access-flag or referenced-member constraints.
         *
         * @param id contract-local method identifier
         * @param owner owner class or reference token
         * @param method method name or reference token
         * @param descriptor JVM method descriptor or reference token
         * @param supportedSince optional minimum supported Cubism version
         * @param supportedRange optional inclusive supported Cubism version range
         * @param hostSlots declared host local-variable slots
         * @param scratchSlots declared scratch-slot allocation spec
         * @param expectedShape declared expected bytecode shape assertions
         * @param overrides per-version partial overrides
         * @param unsupportedVersions explicitly unsupported Cubism versions or ranges
         */
        public MethodContract(
                final String id,
                final String owner,
                final String method,
                final String descriptor,
                final String supportedSince,
                final String supportedRange,
                final Map<String, Integer> hostSlots,
                final ScratchSlotSpec scratchSlots,
                final List<String> expectedShape,
                final Map<String, MethodOverride> overrides,
                final Set<String> unsupportedVersions) {
            this(
                    id,
                    owner,
                    method,
                    descriptor,
                    supportedSince,
                    supportedRange,
                    Set.of(),
                    Set.of(),
                    List.of(),
                    List.of(),
                    hostSlots,
                    scratchSlots,
                    expectedShape,
                    null,
                    overrides,
                    unsupportedVersions);
        }

        /**
         * Returns whether the given JVM method {@code access} bitmask satisfies {@code requiredAccess} and
         * {@code forbiddenAccess}.
         *
         * @param access JVM method access flag bitmask
         * @return {@code true} if all required flags are set and no forbidden flags are set
         */
        public boolean matchesAccess(final int access) {
            final int requiredMask = accessMask(requiredAccess);
            final int forbiddenMask = accessMask(forbiddenAccess);
            return (access & requiredMask) == requiredMask && (access & forbiddenMask) == 0;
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

        /**
         * Returns the declared host local-variable slot index for {@code slotName}, failing closed if absent.
         *
         * @param slotName the slot name
         * @return the host slot
         */
        public int hostSlot(final String slotName) {
            Objects.requireNonNull(slotName, "slotName");
            final Integer slot = hostSlots.get(slotName);
            if (slot == null) {
                throw new IllegalStateException(
                        "method contract '" + id + "' declares no host slot '" + slotName + "'");
            }
            return slot;
        }

        /**
         * Returns whether this method contract declares an explicit expected instruction shape or SHA-256 digest.
         *
         * @return {@code true} when an expected shape or SHA-256 digest is declared
         */
        public boolean hasExpectedShape() {
            return !expectedShape.isEmpty() || expectedShapeSha256 != null;
        }

        /**
         * Returns the effective SHA-256 digest of this contract's expected shape, or {@code null} when
         * neither {@code expectedShapeSha256} nor {@code expectedShape} is declared.
         *
         * @return 64-character lowercase SHA-256 digest, or {@code null}
         */
        public String effectiveExpectedShapeSha256() {
            if (expectedShapeSha256 != null) {
                return expectedShapeSha256;
            }
            return expectedShape.isEmpty() ? null : digestShape(expectedShape);
        }

        /**
         * Returns whether {@code observedShape} matches this method contract's declared shape
         * (preferring {@code expectedShapeSha256} when present, else exact {@code expectedShape} equality).
         *
         * @param observedShape observed instruction shape tokens
         * @return {@code true} when this contract declares a shape and {@code observedShape} matches it
         */
        public boolean matchesExpectedShape(final List<String> observedShape) {
            Objects.requireNonNull(observedShape, "observedShape");
            if (expectedShapeSha256 != null) {
                return expectedShapeSha256.equals(digestShape(observedShape));
            }
            return !expectedShape.isEmpty() && expectedShape.equals(observedShape);
        }

        private boolean matchesExpectedShapeWithDigest(
                final List<String> observedShape, final String[] observedDigestCache) {
            if (expectedShapeSha256 != null) {
                if (observedDigestCache[0] == null) {
                    observedDigestCache[0] = digestShape(observedShape);
                }
                return expectedShapeSha256.equals(observedDigestCache[0]);
            }
            return !expectedShape.isEmpty() && expectedShape.equals(observedShape);
        }

        /**
         * Applies any version-specific override and expands host references, returning an immutable {@link MethodContract}.
         *
         * @param version the version
         * @return the for version
         */
        public MethodContract forVersion(final String version) {
            return forVersion(version, DEFAULT_RESOLVER);
        }

        MethodContract forVersion(final String version, final ReferenceResolver resolver) {
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(resolver, "resolver");
            MethodOverride override = overrides.get(version);
            if (override == null) {
                for (final Map.Entry<String, MethodOverride> entry : overrides.entrySet()) {
                    if (entry.getKey().contains(RANGE_SEPARATOR) && matchesVersionSpec(version, entry.getKey())) {
                        override = entry.getValue();
                        break;
                    }
                }
            }
            final String rawOwner = override != null && override.owner() != null ? override.owner() : owner;
            final String rawMethod = override != null && override.method() != null ? override.method() : method;
            final String rawDescriptor =
                    override != null && override.descriptor() != null ? override.descriptor() : descriptor;
            final Set<String> mergedRequiredAccess =
                    override != null && override.requiredAccess() != null ? override.requiredAccess() : requiredAccess;
            final Set<String> mergedForbiddenAccess = override != null && override.forbiddenAccess() != null
                    ? override.forbiddenAccess()
                    : forbiddenAccess;
            final List<FieldReference> rawFields = override != null && override.referencedFields() != null
                    ? override.referencedFields()
                    : referencedFields;
            final List<CalleeReference> rawCallees = override != null && override.referencedCallees() != null
                    ? override.referencedCallees()
                    : referencedCallees;
            final boolean hasRefs = isReference(rawOwner)
                    || isReference(rawMethod)
                    || isReference(rawDescriptor)
                    || hasFieldRef(rawFields)
                    || hasCalleeRef(rawCallees);
            if (override == null && !hasRefs) {
                return this;
            }
            final String resolvedOwner = resolveReference(rawOwner, version, resolver, id + ".owner");
            final String resolvedMethod = resolveReference(rawMethod, version, resolver, id + ".method");
            final String resolvedDescriptor = resolveReference(rawDescriptor, version, resolver, id + ".descriptor");
            final List<FieldReference> resolvedFields = resolveFieldReferences(rawFields, version, resolver, id);
            final List<CalleeReference> resolvedCallees = resolveCalleeReferences(rawCallees, version, resolver, id);
            final Map<String, Integer> mergedSlots;
            if (override == null || override.hostSlots() == null) {
                mergedSlots = hostSlots;
            } else {
                final Map<String, Integer> combined = new LinkedHashMap<>(hostSlots);
                combined.putAll(override.hostSlots());
                mergedSlots = combined;
            }
            final boolean overrideHasShape =
                    override != null && (override.expectedShape() != null || override.expectedShapeSha256() != null);
            final List<String> resolvedShape = overrideHasShape
                    ? (override.expectedShape() != null ? override.expectedShape() : List.of())
                    : expectedShape;
            final String resolvedShapeSha256 = overrideHasShape ? override.expectedShapeSha256() : expectedShapeSha256;
            return new MethodContract(
                    id,
                    resolvedOwner,
                    resolvedMethod,
                    resolvedDescriptor,
                    supportedSince,
                    supportedRange,
                    mergedRequiredAccess,
                    mergedForbiddenAccess,
                    resolvedFields,
                    resolvedCallees,
                    mergedSlots,
                    override != null && override.scratchSlots() != null ? override.scratchSlots() : scratchSlots,
                    resolvedShape,
                    resolvedShapeSha256,
                    Map.of(),
                    unsupportedVersions);
        }

        /**
         * Returns whether this contract's owner/method/descriptor pattern admits the given target triple.
         *
         * @param targetOwner the target owner
         * @param targetMethod the target method
         * @param targetDesc the target desc
         * @return {@code true} if matches signature
         */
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
            return matchVersioned(targetOwner, targetMethod, targetDesc, DEFAULT_RESOLVER);
        }

        MethodContract matchVersioned(
                final String targetOwner,
                final String targetMethod,
                final String targetDesc,
                final ReferenceResolver resolver) {
            if (!isReference(owner)
                    && !isReference(method)
                    && !isReference(descriptor)
                    && matchesSignature(targetOwner, targetMethod, targetDesc)) {
                return this;
            }
            boolean hasRangeOverride = false;
            for (final String version : overrides.keySet()) {
                if (version.contains(RANGE_SEPARATOR)) {
                    hasRangeOverride = true;
                    continue;
                }
                if (supportsVersion(version)) {
                    final MethodContract resolved = forVersion(version, resolver);
                    if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)) {
                        return resolved;
                    }
                }
            }
            if (hasAnyReference() || hasRangeOverride) {
                for (final String version : resolver.reviewedVersions()) {
                    if (!supportsVersion(version)) {
                        continue;
                    }
                    final MethodContract resolved = forVersion(version, resolver);
                    if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)) {
                        return resolved;
                    }
                }
            }
            return null;
        }

        /**
         * Returns whether this contract or any matching version override declares an explicit {@code expectedShape}.
         *
         * @param targetOwner internal class name
         * @param targetMethod exact method name
         * @param targetDesc exact JVM method descriptor
         * @return {@code true} when at least one matching base or version override declares {@code expectedShape}
         */
        public boolean hasDeclaredExpectedShapeFor(
                final String targetOwner, final String targetMethod, final String targetDesc) {
            return hasDeclaredExpectedShapeFor(targetOwner, targetMethod, targetDesc, DEFAULT_RESOLVER);
        }

        boolean hasDeclaredExpectedShapeFor(
                final String targetOwner,
                final String targetMethod,
                final String targetDesc,
                final ReferenceResolver resolver) {
            if (!isReference(owner)
                    && !isReference(method)
                    && !isReference(descriptor)
                    && matchesSignature(targetOwner, targetMethod, targetDesc)
                    && hasExpectedShape()) {
                return true;
            }
            boolean hasRangeOverride = false;
            for (final String version : overrides.keySet()) {
                if (version.contains(RANGE_SEPARATOR)) {
                    hasRangeOverride = true;
                    continue;
                }
                if (supportsVersion(version)) {
                    final MethodContract resolved = forVersion(version, resolver);
                    if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)
                            && resolved.hasExpectedShape()) {
                        return true;
                    }
                }
            }
            if (hasAnyReference() || hasRangeOverride) {
                for (final String version : resolver.reviewedVersions()) {
                    if (!supportsVersion(version)) {
                        continue;
                    }
                    final MethodContract resolved = forVersion(version, resolver);
                    if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)
                            && resolved.hasExpectedShape()) {
                        return true;
                    }
                }
            }
            return false;
        }

        /**
         * Returns whether {@code observedShape} equals a declared {@code expectedShape} for a matching version.
         *
         * @param targetOwner internal class name
         * @param targetMethod exact method name
         * @param targetDesc exact JVM method descriptor
         * @param observedShape instruction shape read from reference bytecode
         * @return {@code true} when {@code observedShape} equals the base or a matching override {@code expectedShape}
         */
        public boolean matchesDeclaredExpectedShape(
                final String targetOwner,
                final String targetMethod,
                final String targetDesc,
                final List<String> observedShape) {
            return matchesDeclaredExpectedShape(targetOwner, targetMethod, targetDesc, observedShape, DEFAULT_RESOLVER);
        }

        boolean matchesDeclaredExpectedShape(
                final String targetOwner,
                final String targetMethod,
                final String targetDesc,
                final List<String> observedShape,
                final ReferenceResolver resolver) {
            Objects.requireNonNull(observedShape, "observedShape");
            final String[] observedDigestCache = new String[1];
            if (!isReference(owner)
                    && !isReference(method)
                    && !isReference(descriptor)
                    && matchesSignature(targetOwner, targetMethod, targetDesc)
                    && hasExpectedShape()
                    && matchesExpectedShapeWithDigest(observedShape, observedDigestCache)) {
                return true;
            }
            boolean hasRangeOverride = false;
            for (final String version : overrides.keySet()) {
                if (version.contains(RANGE_SEPARATOR)) {
                    hasRangeOverride = true;
                    continue;
                }
                if (supportsVersion(version)) {
                    final MethodContract resolved = forVersion(version, resolver);
                    if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)
                            && resolved.hasExpectedShape()
                            && resolved.matchesExpectedShapeWithDigest(observedShape, observedDigestCache)) {
                        return true;
                    }
                }
            }
            if (hasAnyReference() || hasRangeOverride) {
                for (final String version : resolver.reviewedVersions()) {
                    if (!supportsVersion(version)) {
                        continue;
                    }
                    final MethodContract resolved = forVersion(version, resolver);
                    if (resolved.matchesSignature(targetOwner, targetMethod, targetDesc)
                            && resolved.hasExpectedShape()
                            && resolved.matchesExpectedShapeWithDigest(observedShape, observedDigestCache)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean hasAnyReference() {
            if (isReference(owner)
                    || isReference(method)
                    || isReference(descriptor)
                    || hasFieldRef(referencedFields)
                    || hasCalleeRef(referencedCallees)) {
                return true;
            }
            for (final MethodOverride override : overrides.values()) {
                if (isReference(override.owner())
                        || isReference(override.method())
                        || isReference(override.descriptor())
                        || (override.referencedFields() != null && hasFieldRef(override.referencedFields()))
                        || (override.referencedCallees() != null && hasCalleeRef(override.referencedCallees()))) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasFieldRef(final List<FieldReference> refs) {
            for (final FieldReference ref : refs) {
                if (isReference(ref.owner()) || isReference(ref.name()) || isReference(ref.descriptor())) {
                    return true;
                }
            }
            return false;
        }

        private static boolean hasCalleeRef(final List<CalleeReference> refs) {
            for (final CalleeReference ref : refs) {
                if (isReference(ref.owner()) || isReference(ref.method()) || isReference(ref.descriptor())) {
                    return true;
                }
            }
            return false;
        }

        private static List<FieldReference> resolveFieldReferences(
                final List<FieldReference> refs,
                final String version,
                final ReferenceResolver resolver,
                final String id) {
            if (refs.isEmpty() || !hasFieldRef(refs)) {
                return refs;
            }
            final List<FieldReference> resolved = new ArrayList<>(refs.size());
            for (int i = 0; i < refs.size(); i++) {
                final FieldReference ref = refs.get(i);
                final String ctx = id + ".referencedFields[" + i + "]";
                resolved.add(new FieldReference(
                        resolveReference(ref.owner(), version, resolver, ctx + ".owner"),
                        resolveReference(ref.name(), version, resolver, ctx + ".name"),
                        resolveReference(ref.descriptor(), version, resolver, ctx + ".descriptor")));
            }
            return resolved;
        }

        private static List<CalleeReference> resolveCalleeReferences(
                final List<CalleeReference> refs,
                final String version,
                final ReferenceResolver resolver,
                final String id) {
            if (refs.isEmpty() || !hasCalleeRef(refs)) {
                return refs;
            }
            final List<CalleeReference> resolved = new ArrayList<>(refs.size());
            for (int i = 0; i < refs.size(); i++) {
                final CalleeReference ref = refs.get(i);
                final String ctx = id + ".referencedCallees[" + i + "]";
                resolved.add(new CalleeReference(
                        resolveReference(ref.owner(), version, resolver, ctx + ".owner"),
                        resolveReference(ref.method(), version, resolver, ctx + ".method"),
                        resolveReference(ref.descriptor(), version, resolver, ctx + ".descriptor")));
            }
            return resolved;
        }
    }

    // ---- schema conversion and fail-closed validation ----

    private static BytecodeContract toContract(
            final Map<String, Object> root, final String source, final Set<String> allowedAllWildcardKeys) {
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
        boolean hasNonVacuousMethod = false;
        for (final Map.Entry<String, Object> entry : methodsRaw.entrySet()) {
            if (entry.getKey().isBlank()) {
                throw new IllegalStateException("blank method key in " + source);
            }
            final Map<String, Object> methodObj = asObject(entry.getValue(), "methods." + entry.getKey(), source);
            final MethodContract methodContract = toMethodContract(entry.getKey(), methodObj, source);
            if (!isVacuous(methodContract)) {
                hasNonVacuousMethod = true;
            }
            if (hasNoConcreteTargetSignature(methodContract)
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

    static boolean isVacuous(final MethodContract method) {
        if (!isWildcardOrNull(method.owner())
                || !isWildcardOrNull(method.method())
                || !isWildcardOrNull(method.descriptor())
                || !method.hostSlots().isEmpty()
                || method.scratchSlots().budget() > 0
                || !method.scratchSlots().slotGroups().isEmpty()
                || method.hasExpectedShape()) {
            return false;
        }
        for (final MethodOverride override : method.overrides().values()) {
            if (!isWildcardOrNull(override.owner())
                    || !isWildcardOrNull(override.method())
                    || !isWildcardOrNull(override.descriptor())
                    || (override.hostSlots() != null && !override.hostSlots().isEmpty())
                    || (override.scratchSlots() != null
                            && (override.scratchSlots().budget() > 0
                                    || !override.scratchSlots().slotGroups().isEmpty()))
                    || (override.expectedShape() != null
                            && !override.expectedShape().isEmpty())
                    || override.expectedShapeSha256() != null) {
                return false;
            }
        }
        return true;
    }

    static boolean hasNoConcreteTargetSignature(final MethodContract method) {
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

    static boolean isReference(final String value) {
        return value != null && !value.isEmpty() && value.charAt(0) == REFERENCE_PREFIX;
    }

    private static String validateReferenceSyntax(final String value, final String path, final String source) {
        if (!isReference(value)) {
            return value;
        }
        if (value.startsWith(TARGET_TABLE_REF_PREFIX)) {
            final String rest = value.substring(TARGET_TABLE_REF_PREFIX.length());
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

    private static String resolveReference(
            final String value, final String version, final ReferenceResolver resolver, final String context) {
        if (!isReference(value)) {
            return value;
        }
        if (value.startsWith(TARGET_TABLE_REF_PREFIX)) {
            final String rest = value.substring(TARGET_TABLE_REF_PREFIX.length());
            final int hash = rest.indexOf('#');
            final String tableId = rest.substring(0, hash);
            final String key = rest.substring(hash + 1);
            return resolver.resolveTargetTableValue(tableId, version, key)
                    .orElseThrow(() -> new IllegalStateException("unresolved bytecode contract reference '" + value
                            + "' for version " + version + " at " + context));
        }
        final String alias = value.substring(1);
        return resolver.resolveCatalogClass(alias, version)
                .orElseThrow(() -> new IllegalStateException(
                        "unresolved host catalog reference '" + value + "' for version " + version + " at " + context));
    }

    private static boolean isWildcardOrNull(final String value) {
        return value == null || WILDCARD.equals(value);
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
            if (!ACCESS_FLAG_BITS.containsKey(flag)) {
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
        if (!isValidShapeSha256(digest)) {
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
            final String computed = digestShape(expectedShape);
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
