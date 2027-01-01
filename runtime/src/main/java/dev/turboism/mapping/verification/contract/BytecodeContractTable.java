package dev.turboism.mapping.verification.contract;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads and caches versioned {@code turboism.bytecode.contract} v1 JSON resources.
 *
 * <p>Lives alongside {@link ReviewedResourceTable} so adapter transformers, verification gates, and
 * agent bootstrap code share one zero-dependency, immutable cache without cross-module coupling or
 * reflection overhead.</p>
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

    /** Prefix marking a {@code target-classes/*.json} named-value reference. */
    public static final String TARGET_TABLE_REF_PREFIX = "@targetTable:";

    /** Parsed contracts keyed by contract id; all values are deeply immutable. */
    private static final Map<String, BytecodeContract> CACHE = new ConcurrentHashMap<>();

    /** Strategy for resolving {@code @<catalogAlias>} and {@code @targetTable:<tableId>#<key>} references. */
    public interface ReferenceResolver {
        /**
         * Resolves a catalog class alias for the given Cubism version.
         *
         * @param alias catalog class alias
         * @param version reviewed Cubism Editor version
         * @return resolved internal class name, if declared
         */
        Optional<String> resolveCatalogClass(String alias, String version);

        /**
         * Resolves a named target-table value for the given Cubism version.
         *
         * @param tableId target-class table identifier
         * @param version reviewed Cubism Editor version
         * @param key named value key within the table
         * @return resolved value, if declared
         */
        Optional<String> resolveTargetTableValue(String tableId, String version, String key);

        /**
         * Returns all reviewed Cubism versions in canonical order.
         *
         * @return ordered list of reviewed Cubism versions
         */
        List<String> reviewedVersions();
    }

    /** Production resolver backed by {@link ReviewedResourceTable}'s immutable caches. */
    public static final ReferenceResolver DEFAULT_RESOLVER = new ReferenceResolver() {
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
     * Returns the JVMS access-flag bit for a contract modifier token, or throws if unknown.
     *
     * @param flagName lowercase JVM access-modifier token
     * @return corresponding JVMS method access flag bit
     */
    public static int accessFlagBit(final String flagName) {
        return BytecodeContractModel.accessFlagBit(flagName);
    }

    /**
     * Computes the bitwise OR mask for a set of contract modifier tokens.
     *
     * @param flagNames set of lowercase JVM access-modifier tokens
     * @return bitwise OR of the corresponding JVMS access flag bits
     */
    public static int accessMask(final Set<String> flagNames) {
        return BytecodeContractModel.accessMask(flagNames);
    }

    /**
     * Returns whether {@code value} is a valid 64-character lowercase SHA-256 hex string.
     *
     * @param value candidate digest string
     * @return {@code true} when {@code value} matches {@code [0-9a-f]{64}}
     */
    public static boolean isValidShapeSha256(final String value) {
        return BytecodeContractModel.isValidShapeSha256(value);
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
        return BytecodeContractModel.digestShape(tokens);
    }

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
        final BytecodeContract parsed = BytecodeContractParser.loadUncached(contractId);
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
        return BytecodeContractParser.parse(json, source);
    }

    /**
     * Parses a verified bytecode contract JSON document with explicit wildcard-key allowances.
     *
     * @param json JSON document text
     * @param source diagnostic source name
     * @param allowedAllWildcardKeys method keys permitted to use wildcard matchers
     * @return the deeply immutable {@link BytecodeContract}
     * @throws IllegalStateException if malformed or not {@code VERIFIED}
     */
    public static BytecodeContract parse(
            final String json, final String source, final Set<String> allowedAllWildcardKeys) {
        return BytecodeContractParser.parse(json, source, allowedAllWildcardKeys);
    }

    /**
     * Returns whether a method contract imposes no concrete bytecode constraints.
     *
     * @param method method contract to inspect
     * @return {@code true} when the contract is vacuous
     */
    public static boolean isVacuous(final MethodContract method) {
        return BytecodeContractModel.isVacuous(method);
    }

    /**
     * Returns whether a method contract omits a concrete target signature.
     *
     * @param method method contract to inspect
     * @return {@code true} when no concrete target owner, method, or descriptor is pinned
     */
    public static boolean hasNoConcreteTargetSignature(final MethodContract method) {
        return BytecodeContractModel.hasNoConcreteTargetSignature(method);
    }

    /**
     * Returns whether a contract string is a host-catalog or target-table reference token.
     *
     * @param value candidate contract string
     * @return {@code true} when {@code value} starts with a reference prefix
     */
    public static boolean isReference(final String value) {
        return BytecodeContractModel.isReference(value);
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
            return BytecodeContractMatcher.matchesBoundaries(version, supportedSince, supportedRange);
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
     * @param expectedShapeSha256 optional 64-character lowercase SHA-256 hex digest of the expected shape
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
     * @param expectedShapeSha256 optional 64-character lowercase SHA-256 hex digest of the expected shape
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
            if (!BytecodeContractMatcher.matchesBoundaries(version, supportedSince, supportedRange)) {
                return false;
            }
            for (final String unsupportedSpec : unsupportedVersions) {
                if (BytecodeContractMatcher.matchesVersionSpec(version, unsupportedSpec)) {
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

        /**
         * Applies any version-specific override and expands host references, returning an immutable {@link MethodContract}.
         *
         * @param version the version
         * @return the for version
         */
        public MethodContract forVersion(final String version) {
            return forVersion(version, DEFAULT_RESOLVER);
        }

        /**
         * Applies any version-specific override and expands host references using a custom resolver.
         *
         * @param version reviewed Cubism Editor version
         * @param resolver strategy used to expand catalog and target-table references
         * @return an immutable {@link MethodContract} resolved for {@code version}
         */
        public MethodContract forVersion(final String version, final ReferenceResolver resolver) {
            return BytecodeContractMatcher.forVersion(this, version, resolver);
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
            return BytecodeContractMatcher.matchVersioned(this, targetOwner, targetMethod, targetDesc, resolver);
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
            return BytecodeContractMatcher.hasDeclaredExpectedShapeFor(
                    this, targetOwner, targetMethod, targetDesc, resolver);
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
            return BytecodeContractMatcher.matchesDeclaredExpectedShape(
                    this, targetOwner, targetMethod, targetDesc, observedShape, resolver);
        }
    }
}
