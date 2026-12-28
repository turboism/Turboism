package dev.turboism.mapping.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Offline ASM9 bytecode scanner that extracts emitted host member instructions
 * ({@code MethodVisitor.visitMethodInsn} and {@code MethodVisitor.visitFieldInsn}) from compiled
 * {@code dev/turboism/adapter/cubism} classes, resolves constant and multi-version string operands
 * across classes, fields, records, and helper parameters (including {@code TargetClassTable},
 * {@code ReviewedResourceTable}, {@code HostHandleBinder}, and {@code StringConcatFactory}), and
 * matches {@code com/live2d/*} / {@code jp/noids/*} targets against the {@code referencedCallees}
 * and {@code referencedFields} declared in each unit's bound {@link BytecodeContractTable.BytecodeContract}.
 */
final class AsmEmissionContractScanner {

    static final Set<String> ASM_VISITOR_BASE_CLASSES = Set.of(
            "org/objectweb/asm/ClassVisitor",
            "org/objectweb/asm/MethodVisitor",
            "org/objectweb/asm/commons/AdviceAdapter",
            "org/objectweb/asm/commons/GeneratorAdapter",
            "org/objectweb/asm/commons/LocalVariablesSorter");

    static final String CONTRACT_TABLE_OWNER = "dev/turboism/mapping/verification/BytecodeContractTable";
    static final String CONTRACT_LOAD_METHOD = "load";
    static final String CONTRACT_LOAD_DESC =
            "(Ljava/lang/String;)Ldev/turboism/mapping/verification/BytecodeContractTable$BytecodeContract;";

    static final String REVIEWED_SHAPE_OWNER = "dev/turboism/adapter/cubism/optimization/ReviewedMethodShape";
    static final Set<String> REVIEWED_SHAPE_METHODS =
            Set.of("resolveExpected", "readObserved", "matches", "methodShapeSpecs");

    private static final String TARGET_CLASS_TABLE_OWNER = "dev/turboism/adapter/cubism/optimization/TargetClassTable";
    private static final String REVIEWED_RESOURCE_TABLE_OWNER =
            "dev/turboism/mapping/verification/ReviewedResourceTable";
    private static final String HOST_HANDLE_BINDER_OWNER = "dev/turboism/mapping/verification/HostHandleBinder";
    private static final String HOST_ACCESSOR_FACTORY_OWNER = "dev/turboism/core/reflect/HostAccessorFactory";
    private static final String BASELINE_VALUE_METHOD = "baselineValue";
    private static final String UNIQUE_VALUE_METHOD = "uniqueValue";
    private static final String VALUE_METHOD = "value";
    private static final String OPTIONAL_VALUE_METHOD = "optionalValue";
    private static final String BASELINE_VALUE_DESC = "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";
    private static final String VERSIONED_VALUE_DESC =
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";
    private static final String VERSIONED_OPTIONAL_VALUE_DESC =
            "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/util/Optional;";
    private static final String STRING_CONCAT_FACTORY = "java/lang/invoke/StringConcatFactory";
    private static final String MAKE_CONCAT_WITH_CONSTANTS = "makeConcatWithConstants";
    private static final String VISIT_METHOD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V";
    private static final String VISIT_FIELD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V";
    private static final String TURBOISM_SYNTHETIC_PREFIX = "turboism$";
    private static final String LAMBDA_METAFACTORY = "java/lang/invoke/LambdaMetafactory";
    private static final String TRANSFORM_METHOD_DESC =
            "(Ljava/lang/ClassLoader;Ljava/lang/String;Ljava/lang/Class;Ljava/security/ProtectionDomain;[B)[B";
    private static final String MODULE_TRANSFORM_METHOD_DESC =
            "(Ljava/lang/Module;Ljava/lang/ClassLoader;Ljava/lang/String;Ljava/lang/Class;Ljava/security/ProtectionDomain;[B)[B";
    private static final String CLASS_VISITOR_VISIT_DESC =
            "(IILjava/lang/String;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/String;)V";
    private static final String VISIT_TYPE_INSN_DESC = "(ILjava/lang/String;)V";
    private static final String VISIT_FIELD_DESC =
            "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;)Lorg/objectweb/asm/FieldVisitor;";
    private static final int CONSTANT_FIXPOINT_PASSES = 16;
    private static final int MAX_DOMAIN_SIZE = 64;
    private static final int MAX_CALL_CONTEXTS_PER_METHOD = 128;
    private static final int MAX_ARRAY_LEN = 32;
    private static final int MAX_STRING_REPEAT = 16;

    private static final List<String> HOST_OWNER_PREFIXES = List.of("com/live2d/", "jp/noids/");
    private static final List<String> NON_HOST_OWNER_PREFIXES = List.of(
            "java/", "javax/", "jdk/", "sun/", "com/sun/", "dev/turboism/", "org/objectweb/asm/", "kotlin/", "[");

    private static final Object UNKNOWN = new Object();
    private static final Object UNSET = new Object();
    private static final Object NULL_VALUE = new Object();
    private static final Object NON_HOST_GENERATED_OWNER = new Object();
    private static final Object CAPTURED_HOST_OPERAND = new Object();
    private static final Object CAPTURED_CLASS_OWNER = new Object();

    private AsmEmissionContractScanner() {}

    record EmittedMember(String kind, String owner, String name, String descriptor) {
        String signature() {
            return "FIELD".equals(kind) ? owner + "." + name + ":" + descriptor : owner + "." + name + descriptor;
        }
    }

    record ContractMemberDeclarations(Set<String> callees, Set<String> fields) {
        static final ContractMemberDeclarations EMPTY = new ContractMemberDeclarations(Set.of(), Set.of());
    }

    record ScanReport(
            int totalEmitterUnits,
            int directlyCoveredUnits,
            Set<String> uncoveredUnits,
            Map<String, Set<String>> invalidContractReferences,
            Map<String, Set<String>> unitContracts,
            int resolvedHostCallees,
            int resolvedHostFields,
            Set<String> undeclaredEmittedCallees,
            Set<String> undeclaredEmittedFields,
            Set<String> unresolvableEmittedMembers) {}

    /** Reference to a TargetClassTable.values(...) map for a given table id. */
    private record TargetValuesMapRef(String tableName) {}

    /** Multi-version boolean flag keyed by reviewed Cubism version (from TargetClassTable.flag). */
    private record VersionedBoolean(Map<String, Boolean> byVersion) {
        Set<String> versionsMatching(final boolean expected) {
            final Set<String> out = new LinkedHashSet<>();
            for (final Map.Entry<String, Boolean> e : byVersion.entrySet()) {
                if (e.getValue() == expected) {
                    out.add(e.getKey());
                }
            }
            return Collections.unmodifiableSet(out);
        }
    }

    /** Multi-version correlated string domain keyed by reviewed Cubism version. */
    private record VersionedString(Map<String, String> byVersion) {
        Object simplified() {
            final Set<String> distinct = new LinkedHashSet<>(byVersion.values());
            if (distinct.isEmpty()) {
                return UNKNOWN;
            }
            if (distinct.size() == 1) {
                return distinct.iterator().next();
            }
            return this;
        }
    }

    /** Multi-version string-set domain keyed by reviewed Cubism version (e.g. version-gated contract methods). */
    private record VersionedStringDomain(Map<String, List<String>> byVersion) {}

    /** Finite set of concrete string candidates, optionally correlated via an origin tag. */
    private record StringDomain(Object originId, List<String> values) {
        Object simplified() {
            if (values.isEmpty()) {
                return UNKNOWN;
            }
            if (values.size() == 1) {
                return values.get(0);
            }
            return this;
        }
    }

    /** Tracks a {@link HostHandleBinder} bound to a declarative host-binding table id. */
    private record HostBinderRef(String tableName) {}

    /** Tracks a {@code Class<?>} value whose internal name is represented by {@code ownerValue}. */
    private record ClassTypeValue(Object ownerValue) {}

    /** Tracks a {@code String.equals}/{@code Objects.equals} check on a local slot for branch narrowing. */
    private record LocalEqualsPredicate(int localSlot, Object expectedValue) {}

    /** Tracks a {@code String.equals}/{@code Objects.equals} check on an instance field (e.g. {@code val$owner}). */
    private record FieldEqualsPredicate(String fieldKey, Object expectedValue) {}

    /**
     * Concrete string value produced by narrowing a {@link #CAPTURED_HOST_OPERAND} local via an
     * equality branch (never via {@code ASTORE}). Merging back with {@link #CAPTURED_HOST_OPERAND}
     * at a join point safely widens back to {@link #CAPTURED_HOST_OPERAND}.
     */
    private record NarrowedCapturedString(Object baseSentinel, Object concreteValue) {}

    /** Tracks a small fixed-element {@code List}/{@code Iterator} produced by {@code List.of(...)}. */
    private record TrackedCollection(Object mergedElement) {}

    /** Tracks a version-indexed {@code Type[]} produced by {@code Type.getArgumentTypes(VersionedString)}. */
    private record VersionedTypeArray(Map<String, Type[]> byVersion) {}

    /** Tracks a version-indexed {@code Type} read from a {@link VersionedTypeArray}. */
    private record VersionedType(Map<String, Type> byVersion) {}

    /** Tracks a correlated domain of {@code Type[]} produced by {@code Type.getArgumentTypes(StringDomain)}. */
    private record DomainTypeArray(Object originId, List<Type[]> values) {}

    /** Tracks a correlated domain of {@code Type} read from a {@link DomainTypeArray}. */
    private record DomainType(Object originId, List<Type> values) {}

    /** Tracks a small fixed-length array (e.g. {@code String[]}, {@code String[][]}, {@code Type[]}). */
    private static final class TrackedArray {
        private final String allocId;
        private final Object[] elements;
        private boolean tainted;

        TrackedArray(final int length) {
            this(null, new Object[length], false);
        }

        TrackedArray(final String allocId, final int length) {
            this(allocId, new Object[length], false);
        }

        TrackedArray(final Object[] elements, final boolean tainted) {
            this(null, elements, tainted);
        }

        TrackedArray(final String allocId, final Object[] elements, final boolean tainted) {
            this.allocId = allocId;
            this.elements = elements.clone();
            this.tainted = tainted;
        }

        String allocId() {
            return allocId;
        }

        int length() {
            return elements.length;
        }

        void set(final Object indexVal, final Object value) {
            if (indexVal instanceof Integer idx && idx >= 0 && idx < elements.length) {
                elements[idx] = elements[idx] == null ? value : joinValues(elements[idx], value);
            } else {
                tainted = true;
            }
        }

        void mergeFrom(final TrackedArray other) {
            if (other == null || other.length() != elements.length) {
                return;
            }
            if (other.tainted) {
                tainted = true;
                return;
            }
            for (int i = 0; i < elements.length; i++) {
                if (other.elements[i] != null) {
                    elements[i] = elements[i] == null ? other.elements[i] : joinValues(elements[i], other.elements[i]);
                }
            }
        }

        Object get(final Object indexVal, final boolean fixpointActive) {
            if (tainted) {
                return UNKNOWN;
            }
            if (indexVal instanceof Integer idx && idx >= 0 && idx < elements.length) {
                if (elements[idx] != null) {
                    return elements[idx];
                }
                return (fixpointActive && allocId != null) ? UNSET : UNKNOWN;
            }
            return mergedElements();
        }

        Object mergedElements() {
            if (tainted || elements.length == 0) {
                return UNKNOWN;
            }
            // If all elements are equal-length TrackedArrays (e.g. String[][]), merge column-wise
            // with a shared origin id so pair[0] and pair[1] remain correlated.
            if (elements[0] instanceof TrackedArray firstRow && !firstRow.tainted) {
                final int cols = firstRow.length();
                boolean allMatchingRows = true;
                for (final Object elem : elements) {
                    if (!(elem instanceof TrackedArray row) || row.tainted || row.length() != cols) {
                        allMatchingRows = false;
                        break;
                    }
                }
                if (allMatchingRows) {
                    final Object rowOrigin = "array2d:" + Arrays.deepHashCode(elements);
                    final TrackedArray mergedRow = new TrackedArray(cols);
                    for (int c = 0; c < cols; c++) {
                        final List<String> colStrings = new ArrayList<>(elements.length);
                        boolean allStrings = true;
                        for (final Object elem : elements) {
                            final Object cell = ((TrackedArray) elem).elements[c];
                            if (cell instanceof String s) {
                                colStrings.add(s);
                            } else {
                                allStrings = false;
                                break;
                            }
                        }
                        if (allStrings && colStrings.size() == elements.length) {
                            mergedRow.elements[c] = new StringDomain(rowOrigin, List.copyOf(colStrings)).simplified();
                        } else {
                            Object acc = null;
                            for (final Object elem : elements) {
                                final Object cell = ((TrackedArray) elem).elements[c];
                                acc = acc == null ? cell : joinValues(acc, cell);
                            }
                            mergedRow.elements[c] = acc != null ? acc : UNKNOWN;
                        }
                    }
                    return mergedRow;
                }
            }
            Object acc = null;
            for (final Object elem : elements) {
                if (elem == null) {
                    return UNKNOWN;
                }
                acc = acc == null ? elem : joinValues(acc, elem);
                if (acc == UNKNOWN) {
                    return UNKNOWN;
                }
            }
            return acc != null ? acc : UNKNOWN;
        }

        TrackedArray copy() {
            final Object[] cloned = new Object[elements.length];
            for (int i = 0; i < elements.length; i++) {
                cloned[i] = elements[i] instanceof TrackedArray sub ? sub.copy() : elements[i];
            }
            return new TrackedArray(allocId, cloned, tainted);
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof TrackedArray that
                    && Objects.equals(this.allocId, that.allocId)
                    && this.tainted == that.tainted
                    && Arrays.equals(this.elements, that.elements);
        }

        @Override
        public int hashCode() {
            return 31 * (31 * Objects.hashCode(allocId) + Boolean.hashCode(tainted)) + Arrays.hashCode(elements);
        }
    }

    /** Method identity key across compiled classes. */
    private record MethodKey(String owner, String name, String descriptor) {}

    /** Deduplicated call-site argument tuple for context-sensitive helper propagation. */
    private static final class ArgTuple {
        private final Object[] args;
        private final int hash;

        ArgTuple(final Object[] args) {
            this.args = args;
            this.hash = Arrays.hashCode(args);
        }

        Object[] args() {
            return args;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof ArgTuple that && Arrays.equals(this.args, that.args);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /** Tracks merged values flowing into a field or method return slot across passes. */
    private static final class ValueAccumulator {
        private Object value;
        private boolean sawNull;
        private boolean tainted;

        boolean add(final Object candidate) {
            if (candidate == null || candidate == UNSET) {
                return false;
            }
            if (candidate == NULL_VALUE) {
                if (!sawNull) {
                    sawNull = true;
                    return true;
                }
                return false;
            }
            if (tainted) {
                return false;
            }
            if (candidate == UNKNOWN) {
                tainted = true;
                value = null;
                return true;
            }
            if (value == null) {
                value = candidate;
                return true;
            }
            final Object merged = joinValues(value, candidate);
            if (merged == UNKNOWN) {
                tainted = true;
                value = null;
                return true;
            }
            if (!Objects.equals(value, merged)) {
                value = merged;
                return true;
            }
            return false;
        }

        Object resolvedOrUnknown() {
            return resolvedOrUnknown(false);
        }

        Object resolvedOrUnknown(final boolean fixpointActive) {
            if (tainted) {
                return UNKNOWN;
            }
            if (value != null) {
                return value;
            }
            if (sawNull) {
                return NULL_VALUE;
            }
            return fixpointActive ? UNSET : UNKNOWN;
        }
    }

    /** Shared interprocedural analysis state populated by fixpoint passes. */
    private static final class AnalysisState {
        final Map<String, Object> staticFields = new HashMap<>();
        final Map<String, ValueAccumulator> instanceFields = new HashMap<>();
        final Map<String, TrackedArray> arraySummaries = new HashMap<>();
        final Map<MethodKey, ValueAccumulator> methodReturns = new HashMap<>();
        final Map<MethodKey, Set<ArgTuple>> callSiteContexts = new HashMap<>();
        final Map<MethodKey, Set<String>> callSiteVersions = new HashMap<>();
        final Map<String, Set<String>> classActiveVersions = new HashMap<>();
        final Set<String> knownClasses;
        final Map<String, Integer> methodAccess = new HashMap<>();
        final BytecodeContractTable.ReferenceResolver resolver;
        boolean fixpointActive = true;

        AnalysisState(final Set<String> knownClasses, final BytecodeContractTable.ReferenceResolver resolver) {
            this.knownClasses = knownClasses;
            this.resolver = resolver;
        }

        Object getStaticField(final String owner, final String name) {
            return staticFields.getOrDefault(owner + "#" + name, UNKNOWN);
        }

        boolean putStaticField(final String owner, final String name, final Object val) {
            if (val == null || val == UNKNOWN || val == NULL_VALUE) {
                return false;
            }
            final String key = owner + "#" + name;
            final Object prev = staticFields.get(key);
            if (prev == null) {
                staticFields.put(key, val);
                return true;
            }
            final Object merged = joinValues(prev, val);
            if (merged != UNKNOWN && !Objects.equals(prev, merged)) {
                staticFields.put(key, merged);
                return true;
            }
            return false;
        }

        Object getInstanceField(final String owner, final String name) {
            final ValueAccumulator acc = instanceFields.get(owner + "#" + name);
            if (acc == null) {
                return fixpointActive ? UNSET : UNKNOWN;
            }
            final Object resolved = acc.resolvedOrUnknown(fixpointActive);
            if (resolved instanceof StringDomain domain && domain.originId() == null) {
                return new StringDomain(owner + "#" + name, domain.values());
            }
            return resolved;
        }

        boolean putInstanceField(final String owner, final String name, final Object val) {
            return instanceFields
                    .computeIfAbsent(owner + "#" + name, ignored -> new ValueAccumulator())
                    .add(val);
        }

        Object getMethodReturn(final String owner, final String name, final String desc) {
            final ValueAccumulator acc = methodReturns.get(new MethodKey(owner, name, desc));
            return acc == null ? (fixpointActive ? UNSET : UNKNOWN) : acc.resolvedOrUnknown(fixpointActive);
        }

        boolean recordMethodReturn(final String owner, final String name, final String desc, final Object val) {
            return methodReturns
                    .computeIfAbsent(new MethodKey(owner, name, desc), ignored -> new ValueAccumulator())
                    .add(val);
        }

        boolean recordCallSite(final String owner, final String name, final String desc, final Object[] rawArgs) {
            if (!knownClasses.contains(owner)) {
                return false;
            }
            if (rawArgs.length == 0) {
                return false;
            }
            final MethodKey key = new MethodKey(owner, name, desc);
            final Set<ArgTuple> contexts = callSiteContexts.computeIfAbsent(key, ignored -> new LinkedHashSet<>());
            if (contexts.size() >= MAX_CALL_CONTEXTS_PER_METHOD) {
                return false;
            }
            final Object[] normalized = new Object[rawArgs.length];
            for (int i = 0; i < rawArgs.length; i++) {
                normalized[i] = normalizeArgForContext(rawArgs[i]);
            }
            return contexts.add(new ArgTuple(normalized));
        }

        boolean updateInterproceduralState(
                final Map<String, ValueAccumulator> nextInstanceFields,
                final Map<String, TrackedArray> nextArraySummaries,
                final Map<MethodKey, ValueAccumulator> nextMethodReturns,
                final Map<MethodKey, Set<ArgTuple>> nextCallSiteContexts,
                final Map<MethodKey, Set<String>> nextCallSiteVersions,
                final Map<String, Set<String>> nextClassActiveVersions) {
            final Map<String, Object> prevFields = snapshotResolved(instanceFields);
            final Map<MethodKey, Object> prevReturns = snapshotResolved(methodReturns);
            final boolean contextsEqual = callSiteContexts.equals(nextCallSiteContexts)
                    && callSiteVersions.equals(nextCallSiteVersions)
                    && classActiveVersions.equals(nextClassActiveVersions)
                    && arraySummaries.equals(nextArraySummaries);

            instanceFields.clear();
            instanceFields.putAll(nextInstanceFields);
            arraySummaries.clear();
            arraySummaries.putAll(nextArraySummaries);
            methodReturns.clear();
            methodReturns.putAll(nextMethodReturns);
            callSiteContexts.clear();
            callSiteContexts.putAll(nextCallSiteContexts);
            callSiteVersions.clear();
            callSiteVersions.putAll(nextCallSiteVersions);
            classActiveVersions.clear();
            classActiveVersions.putAll(nextClassActiveVersions);

            return contextsEqual
                    && prevFields.equals(snapshotResolved(instanceFields))
                    && prevReturns.equals(snapshotResolved(methodReturns));
        }

        Set<String> effectiveActiveVersions(final MethodKey key, final int access) {
            final Set<String> methodVersions = callSiteVersions.get(key);
            final boolean isPrivateOrPackage = (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0;
            if (methodVersions != null
                    && !methodVersions.isEmpty()
                    && (isPrivateOrPackage || "<init>".equals(key.name()))) {
                return methodVersions;
            }
            if ((access & Opcodes.ACC_STATIC) == 0) {
                final Set<String> classVersions = classActiveVersions.get(key.owner());
                if (classVersions != null && !classVersions.isEmpty()) {
                    return classVersions;
                }
            }
            return null;
        }

        private static <K> Map<K, Object> snapshotResolved(final Map<K, ValueAccumulator> map) {
            final Map<K, Object> out = new HashMap<>(map.size());
            for (final Map.Entry<K, ValueAccumulator> e : map.entrySet()) {
                out.put(e.getKey(), e.getValue().resolvedOrUnknown());
            }
            return out;
        }

        boolean shouldSpecializeMethod(final MethodKey key, final int access) {
            final Set<ArgTuple> contexts = callSiteContexts.get(key);
            if (contexts == null || contexts.isEmpty()) {
                return false;
            }
            if ("<init>".equals(key.name())) {
                return true;
            }
            // Specialize private and package-private helpers (all callers live within scanned classes).
            return (access & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0;
        }
    }

    /** Loads all bytecode contract JSON files under {@code contractsDir} keyed by contract id. */
    static Map<String, BytecodeContractTable.BytecodeContract> loadContracts(final Path contractsDir)
            throws IOException {
        final Map<String, BytecodeContractTable.BytecodeContract> contracts = new TreeMap<>();
        try (Stream<Path> stream = Files.list(contractsDir)) {
            final List<Path> files = stream.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .toList();
            for (final Path file : files) {
                final String fileName = file.getFileName().toString();
                final String contractId = fileName.substring(0, fileName.length() - ".json".length());
                final String json = Files.readString(file, StandardCharsets.UTF_8);
                contracts.put(contractId, BytecodeContractTable.parse(json, fileName));
            }
        }
        return Collections.unmodifiableMap(contracts);
    }

    /** Resolves all declared {@code referencedCallees} and {@code referencedFields} across reviewed versions. */
    static Map<String, ContractMemberDeclarations> resolveContractDeclarations(
            final Map<String, BytecodeContractTable.BytecodeContract> contracts,
            final BytecodeContractTable.ReferenceResolver resolver) {
        final List<String> versions = resolver.reviewedVersions();
        final Map<String, ContractMemberDeclarations> declarations = new TreeMap<>();
        for (final Map.Entry<String, BytecodeContractTable.BytecodeContract> entry : contracts.entrySet()) {
            final BytecodeContractTable.BytecodeContract contract = entry.getValue();
            final Set<String> callees = new TreeSet<>();
            final Set<String> fields = new TreeSet<>();
            for (final BytecodeContractTable.MethodContract method :
                    contract.methods().values()) {
                collectLiteralReferences(method, callees, fields);
                for (final String version : versions) {
                    if (!contract.supportsVersion(version) || !method.supportsVersion(version)) {
                        continue;
                    }
                    try {
                        final BytecodeContractTable.MethodContract resolved = method.forVersion(version, resolver);
                        collectLiteralReferences(resolved, callees, fields);
                    } catch (final IllegalStateException ignored) {
                        // Missing version-specific table entries are validated by BytecodeContractJarVerifier.
                    }
                }
            }
            declarations.put(
                    entry.getKey(),
                    new ContractMemberDeclarations(
                            Collections.unmodifiableSet(callees), Collections.unmodifiableSet(fields)));
        }
        return Collections.unmodifiableMap(declarations);
    }

    static ScanReport scan(
            final Path classesRoot,
            final Set<String> infrastructureUnits,
            final Set<String> validContractIds,
            final Map<String, ContractMemberDeclarations> contractDeclarations,
            final BytecodeContractTable.ReferenceResolver resolver)
            throws IOException {
        return scan(classesRoot, infrastructureUnits, Map.of(), validContractIds, contractDeclarations, resolver);
    }

    static ScanReport scan(
            final Path classesRoot,
            final Set<String> infrastructureUnits,
            final Map<String, Set<String>> companionUnitContracts,
            final Set<String> validContractIds,
            final Map<String, ContractMemberDeclarations> contractDeclarations,
            final BytecodeContractTable.ReferenceResolver resolver)
            throws IOException {
        final List<Path> classFiles;
        try (Stream<Path> walk = Files.walk(classesRoot)) {
            classFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".class"))
                    .sorted()
                    .toList();
        }

        final Map<String, byte[]> classBytesByName = new LinkedHashMap<>();
        final Map<String, String> superNames = new HashMap<>();
        final Map<String, String> sourceUnits = new HashMap<>();
        final AnalysisState state = new AnalysisState(classBytesByName.keySet(), resolver);

        for (final Path classFile : classFiles) {
            final byte[] bytes = Files.readAllBytes(classFile);
            final ClassReader reader = new ClassReader(bytes);
            final String internalName = reader.getClassName();
            classBytesByName.put(internalName, bytes);
            superNames.put(internalName, reader.getSuperName());

            final String[] sourceHolder = new String[1];
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public void visitSource(final String source, final String debug) {
                            sourceHolder[0] = source;
                        }

                        @Override
                        public FieldVisitor visitField(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final Object value) {
                            if ("Ljava/lang/String;".equals(descriptor) && value instanceof String str) {
                                state.putStaticField(internalName, name, str);
                            }
                            return null;
                        }

                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            state.methodAccess.put(internalName + "#" + name + descriptor, access);
                            return null;
                        }
                    },
                    ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);

            sourceUnits.put(internalName, resolveSourceUnitPath(classesRoot, classFile, sourceHolder[0]));
        }

        // Phase 1: Propagate <clinit> static final String constants across classes to fixpoint
        // before collecting any interprocedural call sites or instance field values.
        for (int pass = 0; pass < CONSTANT_FIXPOINT_PASSES; pass++) {
            final boolean[] changed = new boolean[1];
            for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
                propagateClinitStaticFields(entry.getKey(), entry.getValue(), state, changed);
            }
            if (!changed[0]) {
                break;
            }
        }

        // Phase 2: Multi-pass interprocedural fixpoint for <clinit> static fields, call-site
        // argument tuples, instance fields (including record components), and method returns.
        // Each pass computes fresh call-site contexts and field/return summaries from the previous
        // pass's converged state so early UNKNOWN contexts never permanently taint resolved fields
        // or helper call sites.
        for (int pass = 0; pass < CONSTANT_FIXPOINT_PASSES; pass++) {
            final boolean[] staticChanged = new boolean[1];
            final Map<String, ValueAccumulator> nextInstanceFields = new HashMap<>();
            final Map<String, TrackedArray> nextArraySummaries = new HashMap<>();
            final Map<MethodKey, ValueAccumulator> nextMethodReturns = new HashMap<>();
            final Map<MethodKey, Set<ArgTuple>> nextCallSiteContexts = new HashMap<>();
            final Map<MethodKey, Set<String>> nextCallSiteVersions = new HashMap<>();
            final Map<String, Set<String>> nextClassActiveVersions = new HashMap<>();
            for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
                propagateClassDataflow(
                        entry.getKey(),
                        entry.getValue(),
                        superNames,
                        state,
                        staticChanged,
                        nextInstanceFields,
                        nextArraySummaries,
                        nextMethodReturns,
                        nextCallSiteContexts,
                        nextCallSiteVersions,
                        nextClassActiveVersions);
            }
            final boolean converged = state.updateInterproceduralState(
                            nextInstanceFields,
                            nextArraySummaries,
                            nextMethodReturns,
                            nextCallSiteContexts,
                            nextCallSiteVersions,
                            nextClassActiveVersions)
                    && !staticChanged[0];
            if (converged) {
                break;
            }
        }
        state.fixpointActive = false;

        final Map<String, UnitAccumulator> units = new TreeMap<>();
        for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
            final String internalName = entry.getKey();
            final String unitPath = sourceUnits.get(internalName);
            final UnitAccumulator acc = units.computeIfAbsent(unitPath, ignored -> new UnitAccumulator());
            if (isAsmVisitorSubclass(internalName, superNames)) {
                acc.hasAsmVisitor = true;
            }
            inspectClassMethods(
                    internalName, superNames.get(internalName), superNames, unitPath, entry.getValue(), state, acc);
        }

        int totalUnits = 0;
        int directlyCovered = 0;
        final Set<String> uncovered = new TreeSet<>();
        final Map<String, Set<String>> invalidRefs = new TreeMap<>();
        final Map<String, Set<String>> unitContracts = new TreeMap<>();
        int resolvedHostCallees = 0;
        int resolvedHostFields = 0;
        final Set<String> undeclaredCallees = new TreeSet<>();
        final Set<String> undeclaredFields = new TreeSet<>();
        final Set<String> unresolvableMembers = new TreeSet<>();

        for (final Map.Entry<String, UnitAccumulator> entry : units.entrySet()) {
            final String unitPath = entry.getKey();
            final UnitAccumulator acc = entry.getValue();
            if ((!acc.hasAsmVisitor && !acc.hasEmittedMemberInsn) || infrastructureUnits.contains(unitPath)) {
                continue;
            }
            totalUnits++;

            final Set<String> boundCompanionContracts = companionUnitContracts.getOrDefault(unitPath, Set.of());
            final Set<String> effectiveContractIds = new TreeSet<>(acc.contractIds);
            effectiveContractIds.addAll(boundCompanionContracts);

            final Set<String> missingIds = new TreeSet<>();
            for (final String contractId : effectiveContractIds) {
                if (!validContractIds.contains(contractId)) {
                    missingIds.add(contractId);
                }
            }
            if (!missingIds.isEmpty()) {
                invalidRefs.put(unitPath, Collections.unmodifiableSet(missingIds));
                uncovered.add(unitPath);
            } else if (acc.callsContractLoad || acc.callsReviewedShape || !boundCompanionContracts.isEmpty()) {
                directlyCovered++;
            } else {
                uncovered.add(unitPath);
            }

            unitContracts.put(unitPath, Collections.unmodifiableSet(effectiveContractIds));

            final Set<String> declaredCallees = new TreeSet<>();
            final Set<String> declaredFields = new TreeSet<>();
            for (final String contractId : effectiveContractIds) {
                final ContractMemberDeclarations decls =
                        contractDeclarations.getOrDefault(contractId, ContractMemberDeclarations.EMPTY);
                declaredCallees.addAll(decls.callees());
                declaredFields.addAll(decls.fields());
            }

            for (final EmittedMember emitted : acc.resolvedHostMembers) {
                final String sig = emitted.signature();
                if ("FIELD".equals(emitted.kind())) {
                    resolvedHostFields++;
                    if (!declaredFields.contains(sig)) {
                        undeclaredFields.add(unitPath + " -> " + sig);
                    }
                } else {
                    resolvedHostCallees++;
                    if (!declaredCallees.contains(sig)) {
                        undeclaredCallees.add(unitPath + " -> " + sig);
                    }
                }
            }
            for (final Map.Entry<String, Integer> site : acc.unresolvableSiteCounts.entrySet()) {
                unresolvableMembers.add(site.getKey() + " x" + site.getValue());
            }
        }

        return new ScanReport(
                totalUnits,
                directlyCovered,
                Collections.unmodifiableSet(uncovered),
                Collections.unmodifiableMap(invalidRefs),
                Collections.unmodifiableMap(unitContracts),
                resolvedHostCallees,
                resolvedHostFields,
                Collections.unmodifiableSet(undeclaredCallees),
                Collections.unmodifiableSet(undeclaredFields),
                Collections.unmodifiableSet(unresolvableMembers));
    }

    private static boolean isTrackedStaticFieldDesc(final String fieldDesc) {
        return "Ljava/lang/String;".equals(fieldDesc)
                || "[Ljava/lang/String;".equals(fieldDesc)
                || "[[Ljava/lang/String;".equals(fieldDesc)
                || "Ljava/lang/Class;".equals(fieldDesc)
                || "Z".equals(fieldDesc);
    }

    private static boolean isTrackedInstanceFieldDesc(final String fieldDesc) {
        return "Ljava/lang/String;".equals(fieldDesc)
                || "[Ljava/lang/String;".equals(fieldDesc)
                || "Ljava/util/List;".equals(fieldDesc)
                || "Ljava/lang/Class;".equals(fieldDesc)
                || "Z".equals(fieldDesc);
    }

    private static void propagateClinitStaticFields(
            final String internalName, final byte[] bytes, final AnalysisState state, final boolean[] changed) {
        final ClassReader reader = new ClassReader(bytes);
        runSingleMethodVisitor(reader, "<clinit>", "()V", new StackTrackingMethodVisitor(state, Map.of()) {
            @Override
            public void visitFieldInsn(
                    final int opcode, final String owner, final String fieldName, final String fieldDesc) {
                if (opcode == Opcodes.PUTSTATIC && internalName.equals(owner) && isTrackedStaticFieldDesc(fieldDesc)) {
                    final Object val = pop();
                    final Object stored = val instanceof TrackedArray arr ? arr.copy() : val;
                    if (state.putStaticField(owner, fieldName, stored)) {
                        changed[0] = true;
                    }
                    return;
                }
                super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
            }
        });
    }

    private static void propagateClassDataflow(
            final String internalName,
            final byte[] bytes,
            final Map<String, String> superNames,
            final AnalysisState state,
            final boolean[] staticChanged,
            final Map<String, ValueAccumulator> nextInstanceFields,
            final Map<String, TrackedArray> nextArraySummaries,
            final Map<MethodKey, ValueAccumulator> nextMethodReturns,
            final Map<MethodKey, Set<ArgTuple>> nextCallSiteContexts,
            final Map<MethodKey, Set<String>> nextCallSiteVersions,
            final Map<String, Set<String>> nextClassActiveVersions) {
        final ClassReader reader = new ClassReader(bytes);
        final List<MethodHeader> methods = new ArrayList<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        methods.add(new MethodHeader(access, name, descriptor));
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);

        final boolean isVisitorClass = isAsmVisitorSubclass(internalName, superNames);
        for (final MethodHeader mh : methods) {
            final MethodKey key = new MethodKey(internalName, mh.name(), mh.descriptor());
            final Set<String> initialActiveVersions = state.effectiveActiveVersions(key, mh.access());
            final List<Map<Integer, Object>> initialContexts =
                    buildInitialLocalContexts(key, mh.access(), isVisitorClass, state);
            final boolean trackCorrelatedCtorFields = "<init>".equals(mh.name()) && initialContexts.size() > 1;
            final List<Map<String, Object>> ctorContextFields =
                    trackCorrelatedCtorFields ? new ArrayList<>(initialContexts.size()) : List.of();
            for (final Map<Integer, Object> initLocals : initialContexts) {
                final Map<String, Object> currentCtorFields = trackCorrelatedCtorFields ? new HashMap<>() : null;
                final String methodAllocPrefix = internalName + "#" + mh.name() + mh.descriptor();
                Map<Integer, Map<Integer, Object>> backEdgeSeed = Map.of();
                for (int loopPass = 0; loopPass < 2; loopPass++) {
                    final StackTrackingMethodVisitor visitor =
                            new StackTrackingMethodVisitor(
                                    state,
                                    initLocals,
                                    initialActiveVersions,
                                    methodAllocPrefix,
                                    nextArraySummaries,
                                    backEdgeSeed) {
                                @Override
                                public void visitFieldInsn(
                                        final int opcode,
                                        final String owner,
                                        final String fieldName,
                                        final String fieldDesc) {
                                    if (opcode == Opcodes.PUTSTATIC
                                            && internalName.equals(owner)
                                            && isTrackedStaticFieldDesc(fieldDesc)) {
                                        final Object val = pop();
                                        final Object stored = val instanceof TrackedArray arr ? arr.copy() : val;
                                        if (state.putStaticField(owner, fieldName, stored)) {
                                            staticChanged[0] = true;
                                        }
                                        return;
                                    }
                                    if (opcode == Opcodes.PUTFIELD
                                            && internalName.equals(owner)
                                            && isTrackedInstanceFieldDesc(fieldDesc)) {
                                        final Object val = pop();
                                        pop();
                                        if ("Ljava/util/List;".equals(fieldDesc) && val == UNKNOWN) {
                                            return;
                                        }
                                        final Object stored = val instanceof TrackedArray arr ? arr.copy() : val;
                                        if (currentCtorFields != null) {
                                            currentCtorFields.merge(
                                                    fieldName, stored, AsmEmissionContractScanner::joinValues);
                                        } else {
                                            nextInstanceFields
                                                    .computeIfAbsent(
                                                            owner + "#" + fieldName, ignored -> new ValueAccumulator())
                                                    .add(stored);
                                        }
                                        return;
                                    }
                                    super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
                                }

                                @Override
                                protected void onListFieldAdd(final String fieldKey, final Object element) {
                                    if (fieldKey != null && element != null && element != UNKNOWN) {
                                        nextInstanceFields
                                                .computeIfAbsent(fieldKey, ignored -> new ValueAccumulator())
                                                .add(new TrackedCollection(element));
                                    }
                                }

                                @Override
                                public void visitInsn(final int opcode) {
                                    if (opcode == Opcodes.ARETURN
                                            && (mh.descriptor().endsWith(")Ljava/lang/String;")
                                                    || mh.descriptor().endsWith(")Ljava/lang/Class;"))) {
                                        final Object retVal = peek();
                                        nextMethodReturns
                                                .computeIfAbsent(key, ignored -> new ValueAccumulator())
                                                .add(retVal);
                                    } else if (opcode == Opcodes.IRETURN
                                            && mh.descriptor().endsWith(")Z")) {
                                        final Object retVal = peek();
                                        if (retVal instanceof VersionedBoolean) {
                                            nextMethodReturns
                                                    .computeIfAbsent(key, ignored -> new ValueAccumulator())
                                                    .add(retVal);
                                        }
                                    }
                                    super.visitInsn(opcode);
                                }

                                @Override
                                protected void onMethodCall(
                                        final int opcode,
                                        final String owner,
                                        final String name,
                                        final String desc,
                                        final Object receiver,
                                        final Object[] callArgs) {
                                    if (!state.knownClasses.contains(owner)) {
                                        return;
                                    }
                                    final MethodKey calleeKey = new MethodKey(owner, name, desc);
                                    final Set<String> active = currentActiveVersions();
                                    if (active != null && !active.isEmpty()) {
                                        nextCallSiteVersions
                                                .computeIfAbsent(calleeKey, ignored -> new LinkedHashSet<>())
                                                .addAll(active);
                                        if ("<init>".equals(name)) {
                                            nextClassActiveVersions
                                                    .computeIfAbsent(owner, ignored -> new LinkedHashSet<>())
                                                    .addAll(active);
                                        }
                                    }
                                    if (callArgs.length == 0) {
                                        return;
                                    }
                                    final Set<ArgTuple> contexts = nextCallSiteContexts.computeIfAbsent(
                                            calleeKey, ignored -> new LinkedHashSet<>());
                                    if (contexts.size() < MAX_CALL_CONTEXTS_PER_METHOD) {
                                        final Object[] normalized = new Object[callArgs.length];
                                        for (int i = 0; i < callArgs.length; i++) {
                                            normalized[i] = normalizeArgForContext(callArgs[i]);
                                        }
                                        contexts.add(new ArgTuple(normalized));
                                    }
                                }
                            };
                    runSingleMethodVisitor(reader, mh.name(), mh.descriptor(), visitor);
                    if (!visitor.hasBackEdgeUpdate()) {
                        break;
                    }
                    backEdgeSeed = visitor.backEdgeLocals();
                }
                if (currentCtorFields != null) {
                    ctorContextFields.add(currentCtorFields);
                }
            }
            if (trackCorrelatedCtorFields && !ctorContextFields.isEmpty()) {
                final Set<String> allFields = new LinkedHashSet<>();
                for (final Map<String, Object> ctxFields : ctorContextFields) {
                    allFields.addAll(ctxFields.keySet());
                }
                final Object ctorOrigin = "ctor:" + internalName + ":" + mh.descriptor();
                for (final String fieldName : allFields) {
                    final List<String> parallelStrings = new ArrayList<>(ctorContextFields.size());
                    boolean allStrings = true;
                    for (final Map<String, Object> ctxFields : ctorContextFields) {
                        final Object v = ctxFields.get(fieldName);
                        if (v instanceof String s) {
                            parallelStrings.add(s);
                        } else {
                            allStrings = false;
                            break;
                        }
                    }
                    final ValueAccumulator fieldAcc = nextInstanceFields.computeIfAbsent(
                            internalName + "#" + fieldName, ignored -> new ValueAccumulator());
                    if (allStrings && parallelStrings.size() == ctorContextFields.size()) {
                        final Set<String> distinct = new LinkedHashSet<>(parallelStrings);
                        if (distinct.size() == 1) {
                            fieldAcc.add(distinct.iterator().next());
                        } else {
                            fieldAcc.add(new StringDomain(ctorOrigin, List.copyOf(parallelStrings)));
                        }
                    } else {
                        for (final Map<String, Object> ctxFields : ctorContextFields) {
                            final Object v = ctxFields.get(fieldName);
                            if (v != null) {
                                fieldAcc.add(v);
                            }
                        }
                    }
                }
            }
        }
    }

    private static void inspectClassMethods(
            final String internalName,
            final String superName,
            final Map<String, String> superNames,
            final String unitPath,
            final byte[] bytes,
            final AnalysisState state,
            final UnitAccumulator acc) {
        final String simpleClassName = simpleName(internalName);
        final ClassReader reader = new ClassReader(bytes);
        final List<MethodHeader> methods = new ArrayList<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        methods.add(new MethodHeader(access, name, descriptor));
                        return null;
                    }
                },
                ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);

        final boolean isVisitorClass = isAsmVisitorSubclass(internalName, superNames);
        for (final MethodHeader mh : methods) {
            final MethodKey key = new MethodKey(internalName, mh.name(), mh.descriptor());
            if (isPurePassthroughLambda(reader, internalName, mh.access(), mh.name(), mh.descriptor(), superName)
                    && !hasConcreteCapturedLambdaArgs(key, mh.access(), state)) {
                continue;
            }
            final Set<String> initialActiveVersions = state.effectiveActiveVersions(key, mh.access());
            final List<Map<Integer, Object>> initialContexts =
                    buildInitialLocalContexts(key, mh.access(), isVisitorClass, state);
            // Track unresolvable site keys per call-site index within this method so specializing
            // across N call contexts does not artificially multiply an unresolvable site count by N.
            final Map<String, Integer> maxUnresolvableInMethod = new TreeMap<>();
            final String methodAllocPrefix = internalName + "#" + mh.name() + mh.descriptor();
            for (final Map<Integer, Object> initLocals : initialContexts) {
                final Map<String, Integer> contextUnresolvable = new TreeMap<>();
                runSingleMethodVisitor(
                        reader,
                        mh.name(),
                        mh.descriptor(),
                        new StackTrackingMethodVisitor(
                                state, initLocals, initialActiveVersions, methodAllocPrefix, null) {
                            @Override
                            protected void onMethodCall(
                                    final int opcode,
                                    final String owner,
                                    final String name,
                                    final String desc,
                                    final Object receiver,
                                    final Object[] callArgs) {
                                if (opcode == Opcodes.INVOKESTATIC
                                        && CONTRACT_TABLE_OWNER.equals(owner)
                                        && CONTRACT_LOAD_METHOD.equals(name)
                                        && CONTRACT_LOAD_DESC.equals(desc)) {
                                    acc.callsContractLoad = true;
                                    if (callArgs.length == 1 && callArgs[0] instanceof String contractId) {
                                        acc.contractIds.add(contractId);
                                    }
                                    return;
                                }
                                if (opcode == Opcodes.INVOKESTATIC
                                        && REVIEWED_SHAPE_OWNER.equals(owner)
                                        && REVIEWED_SHAPE_METHODS.contains(name)) {
                                    acc.callsReviewedShape = true;
                                    if (callArgs.length > 0 && callArgs[0] instanceof String contractId) {
                                        acc.contractIds.add(contractId);
                                    }
                                    return;
                                }

                                final boolean isSuperPassthrough = opcode == Opcodes.INVOKESPECIAL
                                        && (owner.equals(superName) || ASM_VISITOR_BASE_CLASSES.contains(owner))
                                        && (("visitMethodInsn".equals(name) && "visitMethodInsn".equals(mh.name()))
                                                || ("visitFieldInsn".equals(name)
                                                        && "visitFieldInsn".equals(mh.name())));
                                if (isSuperPassthrough) {
                                    return;
                                }

                                final boolean isEmitMethod = "visitMethodInsn".equals(name)
                                        && VISIT_METHOD_INSN_DESC.equals(desc)
                                        && callArgs.length == 5;
                                final boolean isEmitField = "visitFieldInsn".equals(name)
                                        && VISIT_FIELD_INSN_DESC.equals(desc)
                                        && callArgs.length == 4;
                                if (!isEmitMethod && !isEmitField) {
                                    return;
                                }

                                final Object ownerVal = callArgs[1];
                                final Object nameVal = callArgs[2];
                                final Object descVal = callArgs[3];

                                if (ownerVal == NON_HOST_GENERATED_OWNER) {
                                    acc.hasEmittedMemberInsn = true;
                                    return;
                                }
                                if (isNonHostValue(ownerVal)) {
                                    return;
                                }
                                if (isSyntheticTurboismName(nameVal)) {
                                    return;
                                }
                                if (isVerifiedHostBytecodeReplay(ownerVal, nameVal, descVal)) {
                                    return;
                                }

                                final String kind = isEmitMethod ? "METHOD" : "FIELD";
                                final List<EmittedMember> expanded =
                                        expandEmittedMembers(kind, ownerVal, nameVal, descVal, currentActiveVersions());
                                if (expanded != null) {
                                    for (final EmittedMember member : expanded) {
                                        if (isNonHostOwner(member.owner())
                                                || member.name().startsWith(TURBOISM_SYNTHETIC_PREFIX)) {
                                            continue;
                                        }
                                        if (isHostOwner(member.owner())) {
                                            acc.hasEmittedMemberInsn = true;
                                            acc.resolvedHostMembers.add(member);
                                        }
                                    }
                                } else {
                                    acc.hasEmittedMemberInsn = true;
                                    final String siteKey = unitPath
                                            + "#"
                                            + simpleClassName
                                            + "."
                                            + mh.name()
                                            + " ["
                                            + kind
                                            + " owner="
                                            + formatSiteOperand(ownerVal)
                                            + " name="
                                            + formatSiteOperand(nameVal)
                                            + " desc="
                                            + formatSiteOperand(descVal)
                                            + "]";
                                    contextUnresolvable.merge(siteKey, 1, Integer::sum);
                                }
                            }
                        });
                for (final Map.Entry<String, Integer> entry : contextUnresolvable.entrySet()) {
                    maxUnresolvableInMethod.merge(entry.getKey(), entry.getValue(), Integer::max);
                }
            }
            for (final Map.Entry<String, Integer> entry : maxUnresolvableInMethod.entrySet()) {
                acc.unresolvableSiteCounts.merge(entry.getKey(), entry.getValue(), Integer::sum);
            }
        }
    }

    /**
     * Returns true when an emitted {@code visitMethodInsn}/{@code visitFieldInsn} replays operands
     * captured directly from the host class's own bytecode (via {@code MethodVisitor.visit*Insn}),
     * with no unresolvable ({@code UNKNOWN}) operand.
     */
    private static boolean isVerifiedHostBytecodeReplay(
            final Object ownerVal, final Object nameVal, final Object descVal) {
        if (ownerVal == CAPTURED_CLASS_OWNER && nameVal == CAPTURED_HOST_OPERAND && descVal == CAPTURED_HOST_OPERAND) {
            return true;
        }
        final boolean ownerOk = ownerVal == CAPTURED_HOST_OPERAND || isConcreteStringValue(ownerVal);
        final boolean nameOk = nameVal == CAPTURED_HOST_OPERAND || isConcreteStringValue(nameVal);
        final boolean descOk = descVal == CAPTURED_HOST_OPERAND || isConcreteStringValue(descVal);
        final boolean anyCaptured = ownerVal == CAPTURED_HOST_OPERAND
                || nameVal == CAPTURED_HOST_OPERAND
                || descVal == CAPTURED_HOST_OPERAND;
        return ownerOk && nameOk && descOk && anyCaptured;
    }

    /**
     * Checks whether any recorded {@code INVOKEDYNAMIC} capture site for a passthrough lambda
     * supplied a concrete string constant (e.g. a forged constant host owner/name/descriptor)
     * instead of forwarding captured host operands.
     */
    private static boolean hasConcreteCapturedLambdaArgs(
            final MethodKey key, final int access, final AnalysisState state) {
        final Set<ArgTuple> contexts = state.callSiteContexts.get(key);
        if (contexts == null || contexts.isEmpty()) {
            return false;
        }
        for (final ArgTuple tuple : contexts) {
            for (final Object arg : tuple.args()) {
                if (isConcreteStringValue(arg) && !(arg instanceof NarrowedCapturedString)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static final String STATIC_METHOD_REPLAY_DESC =
            "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;ZLorg/objectweb/asm/MethodVisitor;)V";
    private static final String STATIC_FIELD_REPLAY_DESC =
            "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Lorg/objectweb/asm/MethodVisitor;)V";

    /**
     * Strictly verifies whether a compiler-generated synthetic replay lambda method only forwards
     * its exact captured parameters unmodified to {@code super.visitMethodInsn},
     * {@code super.visitFieldInsn}, {@code this.mv.visit*Insn}, or a parameter
     * {@code MethodVisitor.visit*Insn}. Any constant injection, argument replacement, or call to
     * another target fails this check and is scanned strictly.
     */
    private static boolean isPurePassthroughLambda(
            final ClassReader reader,
            final String internalName,
            final int access,
            final String methodName,
            final String descriptor,
            final String superName) {
        if ((access & Opcodes.ACC_SYNTHETIC) == 0) {
            return false;
        }
        final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
        final boolean isMethodReplay;
        if (isStatic) {
            final boolean isStaticMethod =
                    methodName.startsWith("lambda$visitMethodInsn$") && STATIC_METHOD_REPLAY_DESC.equals(descriptor);
            final boolean isStaticField =
                    methodName.startsWith("lambda$visitFieldInsn$") && STATIC_FIELD_REPLAY_DESC.equals(descriptor);
            if (!isStaticMethod && !isStaticField) {
                return false;
            }
            isMethodReplay = isStaticMethod;
        } else {
            final boolean isInstMethod =
                    methodName.startsWith("lambda$visitMethodInsn$") && VISIT_METHOD_INSN_DESC.equals(descriptor);
            final boolean isInstField =
                    methodName.startsWith("lambda$visitFieldInsn$") && VISIT_FIELD_INSN_DESC.equals(descriptor);
            if (!isInstMethod && !isInstField) {
                return false;
            }
            isMethodReplay = isInstMethod;
        }
        final PurePassthroughVerifier verifier =
                new PurePassthroughVerifier(isStatic, isMethodReplay, internalName, superName);
        runSingleMethodVisitor(reader, methodName, descriptor, verifier);
        return verifier.isPurePassthrough();
    }

    private static final class PurePassthroughVerifier extends MethodVisitor {
        private final boolean isStatic;
        private final boolean isMethodReplay;
        private final String ownerName;
        private final String superName;
        private final String expectedDesc;
        private int step;
        private boolean usesDelegateField;
        private boolean invalid;

        PurePassthroughVerifier(
                final boolean isStatic, final boolean isMethodReplay, final String ownerName, final String superName) {
            super(Opcodes.ASM9);
            this.isStatic = isStatic;
            this.isMethodReplay = isMethodReplay;
            this.ownerName = ownerName;
            this.superName = superName;
            this.expectedDesc = isMethodReplay ? VISIT_METHOD_INSN_DESC : VISIT_FIELD_INSN_DESC;
        }

        boolean isPurePassthrough() {
            final int expectedSteps = isMethodReplay ? 8 : 7;
            return !invalid && step == expectedSteps;
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            if (invalid) {
                return;
            }
            final boolean ok;
            if (isStatic) {
                final int mvSlot = isMethodReplay ? 5 : 4;
                ok = switch (step) {
                    case 0 -> opcode == Opcodes.ALOAD && varIndex == mvSlot;
                    case 1 -> opcode == Opcodes.ILOAD && varIndex == 0;
                    case 2 -> opcode == Opcodes.ALOAD && varIndex == 1;
                    case 3 -> opcode == Opcodes.ALOAD && varIndex == 2;
                    case 4 -> opcode == Opcodes.ALOAD && varIndex == 3;
                    case 5 -> isMethodReplay && opcode == Opcodes.ILOAD && varIndex == 4;
                    default -> false;
                };
            } else {
                ok = switch (step) {
                    case 0 -> opcode == Opcodes.ALOAD && varIndex == 0;
                    case 1 -> opcode == Opcodes.ILOAD && varIndex == 1;
                    case 2 -> opcode == Opcodes.ALOAD && varIndex == 2;
                    case 3 -> opcode == Opcodes.ALOAD && varIndex == 3;
                    case 4 -> opcode == Opcodes.ALOAD && varIndex == 4;
                    case 5 -> isMethodReplay && opcode == Opcodes.ILOAD && varIndex == 5;
                    default -> false;
                };
            }
            if (!ok) {
                invalid = true;
            } else {
                step++;
            }
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (!invalid
                    && !isStatic
                    && !usesDelegateField
                    && step == 1
                    && opcode == Opcodes.GETFIELD
                    && "mv".equals(name)
                    && "Lorg/objectweb/asm/MethodVisitor;".equals(descriptor)
                    && (Objects.equals(owner, ownerName)
                            || Objects.equals(owner, superName)
                            || ASM_VISITOR_BASE_CLASSES.contains(owner))) {
                usesDelegateField = true;
            } else {
                invalid = true;
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            final int callStep = isMethodReplay ? 6 : 5;
            final String expectedName = isMethodReplay ? "visitMethodInsn" : "visitFieldInsn";
            final boolean validInvoke;
            if (isStatic || usesDelegateField) {
                validInvoke =
                        opcode == Opcodes.INVOKEVIRTUAL && !isInterface && ASM_VISITOR_BASE_CLASSES.contains(owner);
            } else {
                final boolean validSuperOwner =
                        Objects.equals(owner, superName) || ASM_VISITOR_BASE_CLASSES.contains(owner);
                validInvoke = opcode == Opcodes.INVOKESPECIAL && !isInterface && validSuperOwner;
            }
            if (!invalid
                    && step == callStep
                    && validInvoke
                    && expectedName.equals(name)
                    && expectedDesc.equals(descriptor)) {
                step++;
            } else {
                invalid = true;
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            final int retStep = isMethodReplay ? 7 : 6;
            if (!invalid && step == retStep && opcode == Opcodes.RETURN) {
                step++;
            } else {
                invalid = true;
            }
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            invalid = true;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            invalid = true;
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            invalid = true;
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            invalid = true;
        }

        @Override
        public void visitLdcInsn(final Object value) {
            invalid = true;
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            invalid = true;
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            invalid = true;
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            invalid = true;
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            invalid = true;
        }
    }

    private static List<Map<Integer, Object>> buildInitialLocalContexts(
            final MethodKey key, final int access, final boolean isVisitorClass, final AnalysisState state) {
        final Map<Integer, Object> seeded = seedHostCallbackLocals(key, access, isVisitorClass);
        if (!state.shouldSpecializeMethod(key, access)) {
            return List.of(seeded);
        }
        final Set<ArgTuple> contexts = state.callSiteContexts.get(key);
        if (contexts == null || contexts.isEmpty()) {
            return List.of(seeded);
        }
        final Type[] argTypes = Type.getArgumentTypes(key.descriptor());
        final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
        final List<Map<Integer, Object>> result = new ArrayList<>(contexts.size());
        for (final ArgTuple tuple : contexts) {
            final Map<Integer, Object> locals = new HashMap<>(seeded);
            int slot = isStatic ? 0 : 1;
            final Object[] args = tuple.args();
            for (int i = 0; i < argTypes.length && i < args.length; i++) {
                if (args[i] != null && args[i] != UNKNOWN) {
                    locals.put(slot, args[i]);
                }
                slot += argTypes[i].getSize();
            }
            result.add(locals);
        }
        return result;
    }

    private static Map<Integer, Object> seedHostCallbackLocals(
            final MethodKey key, final int access, final boolean isVisitorClass) {
        if ((access & Opcodes.ACC_STATIC) != 0) {
            return Map.of();
        }
        if (isVisitorClass) {
            if ("visitMethodInsn".equals(key.name()) && VISIT_METHOD_INSN_DESC.equals(key.descriptor())) {
                return Map.of(
                        2, CAPTURED_HOST_OPERAND,
                        3, CAPTURED_HOST_OPERAND,
                        4, CAPTURED_HOST_OPERAND);
            }
            if ("visitFieldInsn".equals(key.name()) && VISIT_FIELD_INSN_DESC.equals(key.descriptor())) {
                return Map.of(
                        2, CAPTURED_HOST_OPERAND,
                        3, CAPTURED_HOST_OPERAND,
                        4, CAPTURED_HOST_OPERAND);
            }
            if ("visitTypeInsn".equals(key.name()) && VISIT_TYPE_INSN_DESC.equals(key.descriptor())) {
                return Map.of(2, CAPTURED_HOST_OPERAND);
            }
            if ("visit".equals(key.name()) && CLASS_VISITOR_VISIT_DESC.equals(key.descriptor())) {
                return Map.of(3, CAPTURED_CLASS_OWNER);
            }
            if ("visitField".equals(key.name()) && VISIT_FIELD_DESC.equals(key.descriptor())) {
                return Map.of(2, CAPTURED_HOST_OPERAND, 3, CAPTURED_HOST_OPERAND);
            }
        }
        if ("transform".equals(key.name()) && TRANSFORM_METHOD_DESC.equals(key.descriptor())) {
            return Map.of(2, CAPTURED_CLASS_OWNER);
        }
        if ("transform".equals(key.name()) && MODULE_TRANSFORM_METHOD_DESC.equals(key.descriptor())) {
            return Map.of(3, CAPTURED_CLASS_OWNER);
        }
        return Map.of();
    }

    private static void runSingleMethodVisitor(
            final ClassReader reader, final String targetName, final String targetDesc, final MethodVisitor mv) {
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (targetName.equals(name) && targetDesc.equals(descriptor)) {
                            return mv;
                        }
                        return null;
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static List<EmittedMember> expandEmittedMembers(
            final String kind,
            final Object rawOwnerVal,
            final Object rawNameVal,
            final Object rawDescVal,
            final Set<String> activeVersions) {
        final Object ownerVal = unwrapNarrowed(rawOwnerVal);
        final Object nameVal = unwrapNarrowed(rawNameVal);
        final Object descVal = unwrapNarrowed(rawDescVal);
        if (!isConcreteStringValue(ownerVal) || !isConcreteStringValue(nameVal) || !isConcreteStringValue(descVal)) {
            return null;
        }
        // Fast path: all three operands are single Strings.
        if (ownerVal instanceof String o && nameVal instanceof String n && descVal instanceof String d) {
            return List.of(new EmittedMember(kind, o, n, d));
        }

        // If any operand is a VersionedString or VersionedStringDomain, evaluate version-by-version.
        if (ownerVal instanceof VersionedString
                || nameVal instanceof VersionedString
                || descVal instanceof VersionedString
                || ownerVal instanceof VersionedStringDomain
                || nameVal instanceof VersionedStringDomain
                || descVal instanceof VersionedStringDomain) {
            final Set<String> versions = collectCommonVersions(ownerVal, nameVal, descVal);
            if (activeVersions != null) {
                versions.retainAll(activeVersions);
            }
            if (versions.isEmpty()) {
                return null;
            }
            final List<EmittedMember> out = new ArrayList<>();
            for (final String v : versions) {
                final Object o = projectVersion(ownerVal, v);
                final Object n = projectVersion(nameVal, v);
                final Object d = projectVersion(descVal, v);
                final List<EmittedMember> sub = expandCorrelatedDomains(kind, o, n, d);
                if (sub == null) {
                    return null;
                }
                out.addAll(sub);
            }
            return out;
        }

        return expandCorrelatedDomains(kind, ownerVal, nameVal, descVal);
    }

    private static List<EmittedMember> expandCorrelatedDomains(
            final String kind, final Object ownerVal, final Object nameVal, final Object descVal) {
        final List<String> owners = toStringList(ownerVal);
        final List<String> names = toStringList(nameVal);
        final List<String> descs = toStringList(descVal);
        if (owners == null || names == null || descs == null) {
            return null;
        }
        final Object ownerOrigin = originOf(ownerVal);
        final Object nameOrigin = originOf(nameVal);
        final Object descOrigin = originOf(descVal);

        final List<EmittedMember> out = new ArrayList<>();
        // Correlated zip when two operands share the same origin and size (e.g. mathOwner + "L" + mathOwner + ";").
        final boolean zipOwnerDesc =
                ownerOrigin != null && ownerOrigin.equals(descOrigin) && owners.size() == descs.size();
        final boolean zipOwnerName =
                ownerOrigin != null && ownerOrigin.equals(nameOrigin) && owners.size() == names.size();
        final boolean zipNameDesc = nameOrigin != null && nameOrigin.equals(descOrigin) && names.size() == descs.size();

        for (int oi = 0; oi < owners.size(); oi++) {
            final int nStart = zipOwnerName ? oi : 0;
            final int nEnd = zipOwnerName ? oi + 1 : names.size();
            for (int ni = nStart; ni < nEnd; ni++) {
                final int dStart = zipOwnerDesc ? oi : (zipNameDesc ? ni : 0);
                final int dEnd = zipOwnerDesc ? oi + 1 : (zipNameDesc ? ni + 1 : descs.size());
                for (int di = dStart; di < dEnd; di++) {
                    out.add(new EmittedMember(kind, owners.get(oi), names.get(ni), descs.get(di)));
                    if (out.size() > MAX_DOMAIN_SIZE) {
                        return null;
                    }
                }
            }
        }
        return out;
    }

    private static Set<String> collectCommonVersions(final Object... vals) {
        Set<String> common = null;
        for (final Object v : vals) {
            if (v instanceof VersionedString vs) {
                if (common == null) {
                    common = new LinkedHashSet<>(vs.byVersion().keySet());
                } else {
                    common.retainAll(vs.byVersion().keySet());
                }
            } else if (v instanceof VersionedStringDomain vsd) {
                if (common == null) {
                    common = new LinkedHashSet<>(vsd.byVersion().keySet());
                } else {
                    common.retainAll(vsd.byVersion().keySet());
                }
            }
        }
        return common == null ? Set.of() : common;
    }

    private static Object projectVersion(final Object val, final String version) {
        if (val instanceof VersionedString vs) {
            final String s = vs.byVersion().get(version);
            return s != null ? s : UNKNOWN;
        }
        if (val instanceof VersionedStringDomain vsd) {
            final List<String> vals = vsd.byVersion().get(version);
            if (vals == null || vals.isEmpty()) {
                return UNKNOWN;
            }
            return vals.size() == 1 ? vals.get(0) : new StringDomain(null, vals);
        }
        return val;
    }

    private static List<String> toStringList(final Object val) {
        if (val instanceof String s) {
            return List.of(s);
        }
        if (val instanceof StringDomain domain) {
            return domain.values();
        }
        return null;
    }

    private static Object originOf(final Object val) {
        return val instanceof StringDomain domain ? domain.originId() : null;
    }

    private static Object unwrapNarrowed(final Object val) {
        return val instanceof NarrowedCapturedString ncs ? ncs.concreteValue() : val;
    }

    private static boolean isConcreteStringValue(final Object val) {
        final Object unwrapped = unwrapNarrowed(val);
        return unwrapped instanceof String
                || unwrapped instanceof VersionedString
                || unwrapped instanceof VersionedStringDomain
                || unwrapped instanceof StringDomain;
    }

    private static boolean isNonHostValue(final Object val) {
        final Object unwrapped = unwrapNarrowed(val);
        if (unwrapped == NON_HOST_GENERATED_OWNER) {
            return true;
        }
        if (unwrapped instanceof String s) {
            return isNonHostOwner(s);
        }
        if (unwrapped instanceof VersionedString vs) {
            return !vs.byVersion().isEmpty()
                    && vs.byVersion().values().stream().allMatch(AsmEmissionContractScanner::isNonHostOwner);
        }
        if (unwrapped instanceof StringDomain domain) {
            return !domain.values().isEmpty()
                    && domain.values().stream().allMatch(AsmEmissionContractScanner::isNonHostOwner);
        }
        return false;
    }

    private static boolean isSyntheticTurboismName(final Object val) {
        final Object unwrapped = unwrapNarrowed(val);
        if (unwrapped instanceof String s) {
            return s.startsWith(TURBOISM_SYNTHETIC_PREFIX);
        }
        if (unwrapped instanceof StringDomain domain) {
            return !domain.values().isEmpty()
                    && domain.values().stream().allMatch(s -> s.startsWith(TURBOISM_SYNTHETIC_PREFIX));
        }
        return false;
    }

    private static String formatSiteOperand(final Object val) {
        final Object unwrapped = unwrapNarrowed(val);
        return unwrapped instanceof String s ? s : "?";
    }

    private static Object normalizeArgForContext(final Object val) {
        if (val == null) {
            return UNKNOWN;
        }
        if (val == NULL_VALUE || val == UNSET) {
            return val;
        }
        if (val instanceof String
                || val instanceof VersionedString
                || val instanceof VersionedStringDomain
                || val instanceof VersionedBoolean
                || val instanceof StringDomain
                || val instanceof NarrowedCapturedString
                || val == NON_HOST_GENERATED_OWNER
                || val == CAPTURED_HOST_OPERAND
                || val == CAPTURED_CLASS_OWNER
                || val instanceof Type
                || val instanceof VersionedType
                || val instanceof VersionedTypeArray
                || val instanceof DomainType
                || val instanceof DomainTypeArray
                || val instanceof ClassTypeValue
                || val instanceof HostBinderRef) {
            return val;
        }
        if (val instanceof TrackedArray arr) {
            return arr.copy();
        }
        return UNKNOWN;
    }

    private static Object joinValues(final Object a, final Object b) {
        if (a == null || a == UNSET || a == NULL_VALUE) {
            return b == null ? UNKNOWN : b;
        }
        if (b == null || b == UNSET || b == NULL_VALUE) {
            return a;
        }
        if (Objects.equals(a, b)) {
            return a;
        }
        if (a == UNKNOWN || b == UNKNOWN) {
            return UNKNOWN;
        }
        if (a instanceof NarrowedCapturedString na && na.baseSentinel() == b) {
            return b;
        }
        if (b instanceof NarrowedCapturedString nb && nb.baseSentinel() == a) {
            return a;
        }
        if (a instanceof NarrowedCapturedString na && b instanceof NarrowedCapturedString nb) {
            if (na.baseSentinel() != nb.baseSentinel()) {
                return UNKNOWN;
            }
            final Object merged = joinValues(na.concreteValue(), nb.concreteValue());
            return merged == UNKNOWN ? UNKNOWN : new NarrowedCapturedString(na.baseSentinel(), merged);
        }
        if (a == CAPTURED_HOST_OPERAND || b == CAPTURED_HOST_OPERAND) {
            return UNKNOWN;
        }
        if (a == CAPTURED_CLASS_OWNER || b == CAPTURED_CLASS_OWNER) {
            return UNKNOWN;
        }
        if (a == NON_HOST_GENERATED_OWNER && b == NON_HOST_GENERATED_OWNER) {
            return NON_HOST_GENERATED_OWNER;
        }
        if (a instanceof ClassTypeValue ca && b instanceof ClassTypeValue cb) {
            final Object merged = joinValues(ca.ownerValue(), cb.ownerValue());
            return merged == UNKNOWN ? UNKNOWN : new ClassTypeValue(merged);
        }
        if (a instanceof TrackedArray ta && b instanceof TrackedArray tb) {
            if (ta.tainted || tb.tainted || ta.length() != tb.length()) {
                return UNKNOWN;
            }
            final String mergedAllocId = Objects.equals(ta.allocId, tb.allocId) ? ta.allocId : null;
            final TrackedArray merged = new TrackedArray(mergedAllocId, ta.length());
            for (int i = 0; i < ta.length(); i++) {
                merged.elements[i] = joinValues(ta.elements[i], tb.elements[i]);
            }
            return merged;
        }
        if (a instanceof TrackedCollection ca && b instanceof TrackedCollection cb) {
            final Object merged = joinValues(ca.mergedElement(), cb.mergedElement());
            return merged == UNKNOWN ? UNKNOWN : new TrackedCollection(merged);
        }
        final List<String> aStrings = extractAllStrings(unwrapNarrowed(a));
        final List<String> bStrings = extractAllStrings(unwrapNarrowed(b));
        if (aStrings != null && bStrings != null) {
            final Set<String> union = new LinkedHashSet<>(aStrings);
            union.addAll(bStrings);
            if (union.size() > MAX_DOMAIN_SIZE) {
                return UNKNOWN;
            }
            return new StringDomain(null, List.copyOf(union)).simplified();
        }
        return UNKNOWN;
    }

    private static List<String> extractAllStrings(final Object val) {
        if (val instanceof String s) {
            return List.of(s);
        }
        if (val instanceof StringDomain domain) {
            return domain.values();
        }
        if (val instanceof VersionedString vs) {
            return List.copyOf(new LinkedHashSet<>(vs.byVersion().values()));
        }
        return null;
    }

    private static void collectLiteralReferences(
            final BytecodeContractTable.MethodContract contract, final Set<String> callees, final Set<String> fields) {
        for (final BytecodeContractTable.CalleeReference callee : contract.referencedCallees()) {
            if (!isUnresolvedRef(callee.owner())
                    && !isUnresolvedRef(callee.method())
                    && !isUnresolvedRef(callee.descriptor())) {
                callees.add(callee.owner().replace('.', '/') + "." + callee.method() + callee.descriptor());
            }
        }
        for (final BytecodeContractTable.FieldReference field : contract.referencedFields()) {
            if (!isUnresolvedRef(field.owner())
                    && !isUnresolvedRef(field.name())
                    && !isUnresolvedRef(field.descriptor())) {
                fields.add(field.owner().replace('.', '/') + "." + field.name() + ":" + field.descriptor());
            }
        }
    }

    private static boolean isUnresolvedRef(final String value) {
        return value == null || value.isEmpty() || value.charAt(0) == '@';
    }

    private static boolean isAsmVisitorSubclass(final String internalName, final Map<String, String> superNames) {
        String current = internalName;
        final Set<String> visited = new LinkedHashSet<>();
        while (current != null && visited.add(current)) {
            final String superName = superNames.get(current);
            if (superName == null) {
                return false;
            }
            if (ASM_VISITOR_BASE_CLASSES.contains(superName)) {
                return true;
            }
            current = superName;
        }
        return false;
    }

    private static boolean isHostOwner(final String owner) {
        for (final String prefix : HOST_OWNER_PREFIXES) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNonHostOwner(final String owner) {
        for (final String prefix : NON_HOST_OWNER_PREFIXES) {
            if (owner.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String simpleName(final String internalName) {
        final int slash = internalName.lastIndexOf('/');
        return slash >= 0 ? internalName.substring(slash + 1) : internalName;
    }

    private static String resolveSourceUnitPath(final Path classesRoot, final Path classFile, final String sourceAttr) {
        final Path relativeClassPath = classesRoot.relativize(classFile);
        final Path parentDir = relativeClassPath.getParent();
        final String sourceFileName;
        if (sourceAttr != null && !sourceAttr.isBlank()) {
            sourceFileName = sourceAttr;
        } else {
            final String fileName = relativeClassPath.getFileName().toString();
            final String base = fileName.substring(0, fileName.length() - ".class".length());
            final int dollar = base.indexOf('$');
            sourceFileName = (dollar >= 0 ? base.substring(0, dollar) : base) + ".java";
        }
        return parentDir == null
                ? sourceFileName
                : parentDir.resolve(sourceFileName).toString().replace('\\', '/');
    }

    private static Object resolveTableFlags(
            final String tableId, final String key, final BytecodeContractTable.ReferenceResolver resolver) {
        final Map<String, Boolean> byVersion = new LinkedHashMap<>();
        for (final String version : resolver.reviewedVersions()) {
            final Optional<String> value = resolver.resolveTargetTableValue(tableId, version, key);
            value.ifPresent(s -> byVersion.put(version, Boolean.parseBoolean(s)));
        }
        return byVersion.isEmpty() ? UNKNOWN : new VersionedBoolean(Collections.unmodifiableMap(byVersion));
    }

    private static Object resolveBaselineTableValue(
            final String tableId, final String key, final BytecodeContractTable.ReferenceResolver resolver) {
        for (final String version : resolver.reviewedVersions()) {
            final Optional<String> value = resolver.resolveTargetTableValue(tableId, version, key);
            if (value.isPresent()) {
                return value.get();
            }
        }
        return UNKNOWN;
    }

    private static Object resolveUniqueTableValue(
            final String tableId, final String key, final BytecodeContractTable.ReferenceResolver resolver) {
        String unique = null;
        for (final String version : resolver.reviewedVersions()) {
            final Optional<String> value = resolver.resolveTargetTableValue(tableId, version, key);
            if (value.isEmpty()) {
                continue;
            }
            final String candidate = value.get();
            if (unique == null) {
                unique = candidate;
            } else if (!unique.equals(candidate)) {
                return UNKNOWN;
            }
        }
        return unique != null ? unique : UNKNOWN;
    }

    private static Object resolveTableValues(
            final String tableId, final String key, final BytecodeContractTable.ReferenceResolver resolver) {
        final Map<String, String> byVersion = new LinkedHashMap<>();
        for (final String version : resolver.reviewedVersions()) {
            final Optional<String> value = resolver.resolveTargetTableValue(tableId, version, key);
            value.ifPresent(s -> byVersion.put(version, s));
        }
        if (byVersion.isEmpty()) {
            return UNKNOWN;
        }
        return new VersionedString(Collections.unmodifiableMap(byVersion)).simplified();
    }

    private static Object resolveHostBindingClass(
            final String tableName, final String alias, final BytecodeContractTable.ReferenceResolver resolver) {
        try {
            final HostBindingTable.Table table = HostBindingTable.load(tableName);
            final Map<String, String> byVersion = new LinkedHashMap<>();
            for (final String version : resolver.reviewedVersions()) {
                final Optional<HostBindingTable.ClassSpec> spec = table.optionalClass(version, alias);
                spec.ifPresent(s -> byVersion.put(version, s.internalName()));
            }
            if (!byVersion.isEmpty()) {
                return new ClassTypeValue(new VersionedString(Collections.unmodifiableMap(byVersion)).simplified());
            }
            final List<HostBindingTable.ClassSpec> candidates = table.classCandidates(alias);
            if (!candidates.isEmpty()) {
                final List<String> owners = candidates.stream()
                        .map(HostBindingTable.ClassSpec::internalName)
                        .distinct()
                        .toList();
                return new ClassTypeValue(new StringDomain(tableName + "#" + alias, owners).simplified());
            }
        } catch (final RuntimeException ignored) {
            // Table may not exist in isolated synthetic unit tests.
        }
        return UNKNOWN;
    }

    private static Object narrowNameByContractVersions(
            final String contractId,
            final Object methodKeyVal,
            final StringDomain nameDomain,
            final BytecodeContractTable.ReferenceResolver resolver) {
        final List<String> methodKeys = toStringList(unwrapNarrowed(methodKeyVal));
        if (methodKeys == null || methodKeys.isEmpty()) {
            return null;
        }
        final BytecodeContractTable.BytecodeContract contract;
        try {
            contract = BytecodeContractTable.load(contractId);
        } catch (final RuntimeException ignored) {
            return null;
        }
        final Map<String, List<String>> byVersion = new LinkedHashMap<>();
        for (final String version : resolver.reviewedVersions()) {
            if (!contract.supportsVersion(version)) {
                continue;
            }
            final Set<String> allowed = new LinkedHashSet<>();
            for (final String mk : methodKeys) {
                final BytecodeContractTable.MethodContract mc =
                        contract.methods().get(mk);
                if (mc == null || !mc.supportsVersion(version)) {
                    continue;
                }
                try {
                    final String resolvedName = mc.forVersion(version, resolver).method();
                    if (nameDomain.values().contains(resolvedName)) {
                        allowed.add(resolvedName);
                    }
                } catch (final RuntimeException ignored) {
                    // Ignore unresolved version-specific entries.
                }
            }
            if (!allowed.isEmpty()) {
                byVersion.put(version, List.copyOf(allowed));
            }
        }
        return byVersion.isEmpty() ? null : new VersionedStringDomain(Collections.unmodifiableMap(byVersion));
    }

    private static Object resolveModelUpdateTargetTableField(final String getterName) {
        try {
            final Map<String, String> byVersion = new LinkedHashMap<>();
            for (final ModelUpdateTargetTable.Row row : ModelUpdateTargetTable.all()) {
                final String value =
                        switch (getterName) {
                            case "version" -> row.version();
                            case "updater" -> row.updater();
                            case "entryDescriptor" -> row.entryDescriptor();
                            case "updateContext" -> row.updateContext();
                            case "developSetting" -> row.developSetting();
                            case "appearanceSetting" -> row.appearanceSetting();
                            default -> null;
                        };
                if (value == null) {
                    return UNKNOWN;
                }
                byVersion.put(row.version(), value);
            }
            return byVersion.isEmpty()
                    ? UNKNOWN
                    : new VersionedString(Collections.unmodifiableMap(byVersion)).simplified();
        } catch (final RuntimeException ignored) {
            return UNKNOWN;
        }
    }

    private static Object evaluateConcatRecipe(final String recipe, final Object[] rawDynamicArgs) {
        final Object[] dynamicArgs = new Object[rawDynamicArgs.length];
        for (int i = 0; i < rawDynamicArgs.length; i++) {
            dynamicArgs[i] = unwrapNarrowed(rawDynamicArgs[i]);
        }
        // First check if all dynamic arguments are concrete; if not, check for a known non-host prefix.
        boolean allConcrete = true;
        boolean hasVersioned = false;
        boolean hasDomain = false;
        for (int i = 0, argIdx = 0; i < recipe.length(); i++) {
            final char c = recipe.charAt(i);
            if (c == '\u0001') {
                if (argIdx >= dynamicArgs.length || !isConcreteStringValue(dynamicArgs[argIdx])) {
                    allConcrete = false;
                    break;
                }
                if (dynamicArgs[argIdx] instanceof VersionedString) {
                    hasVersioned = true;
                } else if (dynamicArgs[argIdx] instanceof StringDomain) {
                    hasDomain = true;
                }
                argIdx++;
            } else if (c == '\u0002') {
                allConcrete = false;
                break;
            }
        }

        if (!allConcrete) {
            // If every dynamic arg is either CAPTURED_HOST_OPERAND or concrete (none UNKNOWN),
            // propagate CAPTURED_HOST_OPERAND (e.g. "L" + capturedOwner + ";").
            boolean allCapturedOrConcrete = true;
            boolean anyCaptured = false;
            for (int i = 0, argIdx = 0; i < recipe.length(); i++) {
                final char c = recipe.charAt(i);
                if (c == '\u0001') {
                    if (argIdx >= dynamicArgs.length) {
                        allCapturedOrConcrete = false;
                        break;
                    }
                    final Object arg = dynamicArgs[argIdx++];
                    if (arg == CAPTURED_HOST_OPERAND) {
                        anyCaptured = true;
                    } else if (!isConcreteStringValue(arg)) {
                        allCapturedOrConcrete = false;
                        break;
                    }
                } else if (c == '\u0002') {
                    allCapturedOrConcrete = false;
                    break;
                }
            }
            if (allCapturedOrConcrete && anyCaptured) {
                return CAPTURED_HOST_OPERAND;
            }

            // Check whether the leading concrete prefix is already a known non-host prefix (e.g. "dev/turboism/").
            final StringBuilder prefix = new StringBuilder();
            for (int i = 0, argIdx = 0; i < recipe.length(); i++) {
                final char c = recipe.charAt(i);
                if (c == '\u0001') {
                    if (argIdx < dynamicArgs.length && dynamicArgs[argIdx] instanceof String s) {
                        prefix.append(s);
                        argIdx++;
                    } else {
                        break;
                    }
                } else if (c == '\u0002') {
                    break;
                } else {
                    prefix.append(c);
                }
            }
            if (prefix.length() > 0 && isNonHostOwner(prefix.toString())) {
                return NON_HOST_GENERATED_OWNER;
            }
            return UNKNOWN;
        }

        if (!hasVersioned && !hasDomain) {
            return evalSingleConcat(recipe, dynamicArgs);
        }

        if (hasVersioned) {
            final Set<String> commonVersions = collectCommonVersions(dynamicArgs);
            if (commonVersions.isEmpty()) {
                return UNKNOWN;
            }
            final Map<String, String> byVersion = new LinkedHashMap<>();
            for (final String v : commonVersions) {
                final Object[] projected = new Object[dynamicArgs.length];
                for (int i = 0; i < dynamicArgs.length; i++) {
                    projected[i] = projectVersion(dynamicArgs[i], v);
                }
                final Object val = evalDomainConcat(recipe, projected);
                if (val instanceof String s) {
                    byVersion.put(v, s);
                } else {
                    return UNKNOWN;
                }
            }
            return new VersionedString(Collections.unmodifiableMap(byVersion)).simplified();
        }

        return evalDomainConcat(recipe, dynamicArgs);
    }

    private static Object evalDomainConcat(final String recipe, final Object[] dynamicArgs) {
        // Identify if all StringDomain args share a single origin (correlated zip).
        Object sharedOrigin = null;
        int domainCount = 0;
        int sharedSize = -1;
        boolean correlated = true;
        for (int i = 0, argIdx = 0; i < recipe.length(); i++) {
            if (recipe.charAt(i) == '\u0001') {
                final Object arg = dynamicArgs[argIdx++];
                if (arg instanceof StringDomain d) {
                    domainCount++;
                    if (sharedOrigin == null && domainCount == 1) {
                        sharedOrigin = d.originId();
                        sharedSize = d.values().size();
                    } else if (sharedOrigin == null
                            || !sharedOrigin.equals(d.originId())
                            || sharedSize != d.values().size()) {
                        correlated = false;
                    }
                }
            }
        }
        if (domainCount == 0) {
            return evalSingleConcat(recipe, dynamicArgs);
        }
        if (correlated && sharedOrigin != null) {
            final List<String> results = new ArrayList<>(sharedSize);
            for (int idx = 0; idx < sharedSize; idx++) {
                final StringBuilder sb = new StringBuilder();
                int argIdx = 0;
                for (int i = 0; i < recipe.length(); i++) {
                    final char c = recipe.charAt(i);
                    if (c == '\u0001') {
                        final Object arg = dynamicArgs[argIdx++];
                        sb.append(arg instanceof StringDomain d ? d.values().get(idx) : (String) arg);
                    } else {
                        sb.append(c);
                    }
                }
                results.add(sb.toString());
            }
            return new StringDomain(sharedOrigin, List.copyOf(results)).simplified();
        }
        // Uncorrelated Cartesian product capped at MAX_DOMAIN_SIZE.
        List<StringBuilder> acc = new ArrayList<>();
        acc.add(new StringBuilder());
        int argIdx = 0;
        for (int i = 0; i < recipe.length(); i++) {
            final char c = recipe.charAt(i);
            if (c == '\u0001') {
                final List<String> options = toStringList(dynamicArgs[argIdx++]);
                if (options == null || acc.size() * options.size() > MAX_DOMAIN_SIZE) {
                    return UNKNOWN;
                }
                final List<StringBuilder> next = new ArrayList<>(acc.size() * options.size());
                for (final StringBuilder sb : acc) {
                    for (final String opt : options) {
                        next.add(new StringBuilder(sb).append(opt));
                    }
                }
                acc = next;
            } else {
                for (final StringBuilder sb : acc) {
                    sb.append(c);
                }
            }
        }
        final List<String> out = new ArrayList<>(acc.size());
        for (final StringBuilder sb : acc) {
            out.add(sb.toString());
        }
        return new StringDomain(null, List.copyOf(out)).simplified();
    }

    private static String evalSingleConcat(final String recipe, final Object[] dynamicArgs) {
        final StringBuilder sb = new StringBuilder();
        int argIdx = 0;
        for (int i = 0; i < recipe.length(); i++) {
            final char c = recipe.charAt(i);
            if (c == '\u0001') {
                sb.append((String) dynamicArgs[argIdx++]);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static Object evaluateSubstring(final Object receiver, final int begin, final Integer end) {
        if (receiver instanceof String s) {
            final int e = end == null ? s.length() : end;
            return (begin >= 0 && e >= begin && e <= s.length()) ? s.substring(begin, e) : UNKNOWN;
        }
        if (receiver instanceof VersionedString vs) {
            final Map<String, String> out = new LinkedHashMap<>();
            for (final Map.Entry<String, String> entry : vs.byVersion().entrySet()) {
                final String s = entry.getValue();
                final int e = end == null ? s.length() : end;
                if (begin < 0 || e < begin || e > s.length()) {
                    return UNKNOWN;
                }
                out.put(entry.getKey(), s.substring(begin, e));
            }
            return new VersionedString(Collections.unmodifiableMap(out)).simplified();
        }
        if (receiver instanceof StringDomain d) {
            final List<String> out = new ArrayList<>(d.values().size());
            for (final String s : d.values()) {
                final int e = end == null ? s.length() : end;
                if (begin < 0 || e < begin || e > s.length()) {
                    return UNKNOWN;
                }
                out.add(s.substring(begin, e));
            }
            return new StringDomain(d.originId(), List.copyOf(out)).simplified();
        }
        return UNKNOWN;
    }

    private static Object evaluateRepeat(final Object receiver, final int count) {
        if (count < 0 || count > MAX_STRING_REPEAT) {
            return UNKNOWN;
        }
        if (receiver instanceof String s) {
            return s.repeat(count);
        }
        if (receiver instanceof VersionedString vs) {
            final Map<String, String> out = new LinkedHashMap<>();
            for (final Map.Entry<String, String> entry : vs.byVersion().entrySet()) {
                out.put(entry.getKey(), entry.getValue().repeat(count));
            }
            return new VersionedString(Collections.unmodifiableMap(out)).simplified();
        }
        if (receiver instanceof StringDomain d) {
            final List<String> out = new ArrayList<>(d.values().size());
            for (final String s : d.values()) {
                out.add(s.repeat(count));
            }
            return new StringDomain(d.originId(), List.copyOf(out)).simplified();
        }
        return UNKNOWN;
    }

    private static Object evaluateGetArgumentTypes(final Object descVal) {
        final Object unwrapped = unwrapNarrowed(descVal);
        if (unwrapped instanceof String s) {
            try {
                final Type[] args = Type.getArgumentTypes(s);
                return new TrackedArray(args, false);
            } catch (final RuntimeException ignored) {
                return UNKNOWN;
            }
        }
        if (unwrapped instanceof VersionedString vs) {
            final Map<String, Type[]> byVersion = new LinkedHashMap<>();
            for (final Map.Entry<String, String> entry : vs.byVersion().entrySet()) {
                try {
                    byVersion.put(entry.getKey(), Type.getArgumentTypes(entry.getValue()));
                } catch (final RuntimeException ignored) {
                    return UNKNOWN;
                }
            }
            return byVersion.isEmpty() ? UNKNOWN : new VersionedTypeArray(Collections.unmodifiableMap(byVersion));
        }
        if (unwrapped instanceof StringDomain domain) {
            final List<Type[]> values = new ArrayList<>(domain.values().size());
            for (final String s : domain.values()) {
                try {
                    values.add(Type.getArgumentTypes(s));
                } catch (final RuntimeException ignored) {
                    return UNKNOWN;
                }
            }
            return values.isEmpty() ? UNKNOWN : new DomainTypeArray(domain.originId(), List.copyOf(values));
        }
        return UNKNOWN;
    }

    private static Object evaluateGetMethodDescriptor(final Object returnTypeVal, final Object argTypesVal) {
        if (!(returnTypeVal instanceof Type retType) || !(argTypesVal instanceof TrackedArray arr) || arr.tainted) {
            return UNKNOWN;
        }
        boolean hasVersioned = false;
        boolean hasDomain = false;
        Object domainOrigin = null;
        int domainSize = -1;
        Set<String> commonVersions = null;
        for (final Object elem : arr.elements) {
            if (elem instanceof VersionedType vt) {
                hasVersioned = true;
                if (commonVersions == null) {
                    commonVersions = new LinkedHashSet<>(vt.byVersion().keySet());
                } else {
                    commonVersions.retainAll(vt.byVersion().keySet());
                }
            } else if (elem instanceof DomainType dt) {
                hasDomain = true;
                if (domainSize < 0) {
                    domainOrigin = dt.originId();
                    domainSize = dt.values().size();
                } else if (!Objects.equals(domainOrigin, dt.originId())
                        || domainSize != dt.values().size()) {
                    return UNKNOWN;
                }
            } else if (!(elem instanceof Type)) {
                return UNKNOWN;
            }
        }
        if (hasVersioned && hasDomain) {
            return UNKNOWN;
        }
        if (!hasVersioned && !hasDomain) {
            final Type[] types = new Type[arr.elements.length];
            for (int i = 0; i < arr.elements.length; i++) {
                types[i] = (Type) arr.elements[i];
            }
            return Type.getMethodDescriptor(retType, types);
        }
        if (hasDomain) {
            final List<String> out = new ArrayList<>(domainSize);
            for (int idx = 0; idx < domainSize; idx++) {
                final Type[] types = new Type[arr.elements.length];
                for (int i = 0; i < arr.elements.length; i++) {
                    final Object elem = arr.elements[i];
                    types[i] = elem instanceof DomainType dt ? dt.values().get(idx) : (Type) elem;
                }
                out.add(Type.getMethodDescriptor(retType, types));
            }
            return new StringDomain(domainOrigin, List.copyOf(out)).simplified();
        }
        if (commonVersions == null || commonVersions.isEmpty()) {
            return UNKNOWN;
        }
        final Map<String, String> byVersion = new LinkedHashMap<>();
        for (final String v : commonVersions) {
            final Type[] types = new Type[arr.elements.length];
            for (int i = 0; i < arr.elements.length; i++) {
                final Object elem = arr.elements[i];
                final Type t = elem instanceof VersionedType vt ? vt.byVersion().get(v) : (Type) elem;
                if (t == null) {
                    return UNKNOWN;
                }
                types[i] = t;
            }
            byVersion.put(v, Type.getMethodDescriptor(retType, types));
        }
        return new VersionedString(Collections.unmodifiableMap(byVersion)).simplified();
    }

    private static Type asmStaticTypeConstant(final String name) {
        return switch (name) {
            case "VOID_TYPE" -> Type.VOID_TYPE;
            case "BOOLEAN_TYPE" -> Type.BOOLEAN_TYPE;
            case "CHAR_TYPE" -> Type.CHAR_TYPE;
            case "BYTE_TYPE" -> Type.BYTE_TYPE;
            case "SHORT_TYPE" -> Type.SHORT_TYPE;
            case "INT_TYPE" -> Type.INT_TYPE;
            case "FLOAT_TYPE" -> Type.FLOAT_TYPE;
            case "LONG_TYPE" -> Type.LONG_TYPE;
            case "DOUBLE_TYPE" -> Type.DOUBLE_TYPE;
            default -> null;
        };
    }

    private record MethodHeader(int access, String name, String descriptor) {}

    private static final class UnitAccumulator {
        boolean hasAsmVisitor;
        boolean hasEmittedMemberInsn;
        boolean callsContractLoad;
        boolean callsReviewedShape;
        final Set<String> contractIds = new TreeSet<>();
        final Set<EmittedMember> resolvedHostMembers = new LinkedHashSet<>();
        final Map<String, Integer> unresolvableSiteCounts = new TreeMap<>();
    }

    /** Lightweight operand-stack, local-slot, and branch-merging symbolic string propagator for ASM9 bytecode. */
    private static class StackTrackingMethodVisitor extends MethodVisitor {

        private final AnalysisState state;
        private final String methodAllocPrefix;
        private final Map<String, TrackedArray> nextArraySummaries;
        private int arrayAllocCounter;
        private Deque<Object> stack = new ArrayDeque<>();
        private Deque<Integer> stackSlots = new ArrayDeque<>();
        private Deque<String> stackFieldKeys = new ArrayDeque<>();
        private Map<Integer, Object> locals;
        private Map<String, Object> narrowedFields = new HashMap<>();
        private Set<String> activeVersions;
        private final Map<Label, Deque<Object>> labelStacks = new HashMap<>();
        private final Map<Label, Map<Integer, Object>> labelLocals = new HashMap<>();
        private final Map<Label, Map<String, Object>> labelNarrowedFields = new HashMap<>();
        private final Map<Label, Set<String>> labelVersions = new HashMap<>();
        private final Map<Label, Integer> visitedLabelOrdinals = new HashMap<>();
        private final Map<Integer, Map<Integer, Object>> seededBackEdgeLocals;
        private final Map<Integer, Map<Integer, Object>> nextBackEdgeLocals = new HashMap<>();
        private int labelOrdinalCounter;
        private boolean backEdgeUpdated;
        private boolean afterUnconditionalTerminator;

        StackTrackingMethodVisitor(final AnalysisState state, final Map<Integer, Object> initialLocals) {
            this(state, initialLocals, null, null, null, Map.of());
        }

        StackTrackingMethodVisitor(
                final AnalysisState state,
                final Map<Integer, Object> initialLocals,
                final Set<String> initialActiveVersions) {
            this(state, initialLocals, initialActiveVersions, null, null, Map.of());
        }

        StackTrackingMethodVisitor(
                final AnalysisState state,
                final Map<Integer, Object> initialLocals,
                final Set<String> initialActiveVersions,
                final String methodAllocPrefix,
                final Map<String, TrackedArray> nextArraySummaries) {
            this(state, initialLocals, initialActiveVersions, methodAllocPrefix, nextArraySummaries, Map.of());
        }

        StackTrackingMethodVisitor(
                final AnalysisState state,
                final Map<Integer, Object> initialLocals,
                final Set<String> initialActiveVersions,
                final String methodAllocPrefix,
                final Map<String, TrackedArray> nextArraySummaries,
                final Map<Integer, Map<Integer, Object>> seededBackEdgeLocals) {
            super(Opcodes.ASM9);
            this.state = state;
            this.methodAllocPrefix = methodAllocPrefix;
            this.nextArraySummaries = nextArraySummaries;
            this.seededBackEdgeLocals = seededBackEdgeLocals == null ? Map.of() : seededBackEdgeLocals;
            this.locals = new HashMap<>(initialLocals);
            this.activeVersions = initialActiveVersions == null ? null : new LinkedHashSet<>(initialActiveVersions);
        }

        boolean hasBackEdgeUpdate() {
            return backEdgeUpdated;
        }

        Map<Integer, Map<Integer, Object>> backEdgeLocals() {
            return nextBackEdgeLocals;
        }

        protected final Set<String> currentActiveVersions() {
            return activeVersions;
        }

        protected void onListFieldAdd(final String fieldKey, final Object element) {}

        protected void onMethodCall(
                final int opcode,
                final String owner,
                final String name,
                final String desc,
                final Object receiver,
                final Object[] callArgs) {}

        protected final void push(final Object value) {
            pushWithOrigin(value, -1, null);
        }

        protected final void pushWithSlot(final Object value, final int localSlot) {
            pushWithOrigin(value, localSlot, null);
        }

        protected final void pushWithOrigin(final Object value, final int localSlot, final String fieldKey) {
            stack.push(value == null ? UNKNOWN : value);
            stackSlots.push(localSlot);
            stackFieldKeys.push(fieldKey != null ? fieldKey : "");
        }

        protected final Object pop() {
            if (!stackSlots.isEmpty()) {
                stackSlots.pop();
            }
            if (!stackFieldKeys.isEmpty()) {
                stackFieldKeys.pop();
            }
            return stack.isEmpty() ? UNKNOWN : stack.pop();
        }

        protected final int peekSlot() {
            return stackSlots.isEmpty() ? -1 : stackSlots.peek();
        }

        protected final String peekFieldKey() {
            if (stackFieldKeys.isEmpty()) {
                return null;
            }
            final String key = stackFieldKeys.peek();
            return key.isEmpty() ? null : key;
        }

        protected final Object peek() {
            return stack.isEmpty() ? UNKNOWN : stack.peek();
        }

        private void clearStack() {
            stack.clear();
            stackSlots.clear();
            stackFieldKeys.clear();
        }

        private void resetStackSlots() {
            stackSlots.clear();
            stackFieldKeys.clear();
            for (int i = 0; i < stack.size(); i++) {
                stackSlots.push(-1);
                stackFieldKeys.push("");
            }
        }

        private void recordBranchState(final Label target, final Set<String> branchVersions) {
            recordBranchState(target, branchVersions, locals, narrowedFields);
        }

        private void recordBranchState(
                final Label target, final Set<String> branchVersions, final Map<Integer, Object> branchLocals) {
            recordBranchState(target, branchVersions, branchLocals, narrowedFields);
        }

        private void recordBranchState(
                final Label target,
                final Set<String> branchVersions,
                final Map<Integer, Object> branchLocals,
                final Map<String, Object> branchFields) {
            final Deque<Object> existingStack = labelStacks.get(target);
            if (existingStack == null) {
                labelStacks.put(target, new ArrayDeque<>(stack));
            } else if (existingStack.size() == stack.size()) {
                labelStacks.put(target, mergeStacks(existingStack, stack));
            } else {
                labelStacks.put(target, new ArrayDeque<>());
            }

            final Map<Integer, Object> existingLocals = labelLocals.get(target);
            if (existingLocals == null) {
                labelLocals.put(target, new HashMap<>(branchLocals));
            } else {
                labelLocals.put(target, mergeLocals(existingLocals, branchLocals));
            }
            final Integer visitedOrdinal = visitedLabelOrdinals.get(target);
            if (visitedOrdinal != null) {
                final Map<Integer, Object> prevBack = nextBackEdgeLocals.get(visitedOrdinal);
                final Map<Integer, Object> mergedBack =
                        prevBack == null ? new HashMap<>(branchLocals) : mergeLocals(prevBack, branchLocals);
                nextBackEdgeLocals.put(visitedOrdinal, mergedBack);
                final Map<Integer, Object> seeded = seededBackEdgeLocals.get(visitedOrdinal);
                if (seeded == null || !seeded.equals(mergedBack)) {
                    backEdgeUpdated = true;
                }
            }

            final Map<String, Object> existingFields = labelNarrowedFields.get(target);
            if (existingFields == null) {
                labelNarrowedFields.put(target, new HashMap<>(branchFields));
            } else {
                labelNarrowedFields.put(target, mergeNarrowedFields(existingFields, branchFields));
            }

            if (branchVersions == null) {
                labelVersions.remove(target);
            } else if (!labelVersions.containsKey(target)) {
                labelVersions.put(target, new LinkedHashSet<>(branchVersions));
            } else {
                labelVersions.get(target).addAll(branchVersions);
            }
        }

        private static Map<String, Object> mergeNarrowedFields(
                final Map<String, Object> a, final Map<String, Object> b) {
            final Map<String, Object> merged = new HashMap<>();
            for (final Map.Entry<String, Object> e : a.entrySet()) {
                final Object vb = b.get(e.getKey());
                if (vb != null) {
                    final Object m = joinValues(e.getValue(), vb);
                    if (m != UNKNOWN) {
                        merged.put(e.getKey(), m);
                    }
                }
            }
            return merged;
        }

        private static Set<String> intersectVersions(final Set<String> current, final Set<String> allowed) {
            if (current == null) {
                return new LinkedHashSet<>(allowed);
            }
            final Set<String> next = new LinkedHashSet<>(current);
            next.retainAll(allowed);
            return next;
        }

        private static Deque<Object> mergeStacks(final Deque<Object> a, final Deque<Object> b) {
            final List<Object> la = new ArrayList<>(a);
            final List<Object> lb = new ArrayList<>(b);
            final Deque<Object> merged = new ArrayDeque<>(la.size());
            for (int i = 0; i < la.size(); i++) {
                merged.addLast(joinValues(la.get(i), lb.get(i)));
            }
            return merged;
        }

        private static Map<Integer, Object> mergeLocals(final Map<Integer, Object> a, final Map<Integer, Object> b) {
            final Map<Integer, Object> merged = new HashMap<>();
            final Set<Integer> keys = new LinkedHashSet<>(a.keySet());
            keys.addAll(b.keySet());
            for (final Integer key : keys) {
                final Object va = a.get(key);
                final Object vb = b.get(key);
                if (va == null || vb == null) {
                    merged.put(key, va != null ? va : vb);
                } else {
                    merged.put(key, joinValues(va, vb));
                }
            }
            return merged;
        }

        @Override
        public void visitLabel(final Label label) {
            final int ordinal = labelOrdinalCounter++;
            visitedLabelOrdinals.put(label, ordinal);
            final Deque<Object> incomingStack = labelStacks.get(label);
            final Map<Integer, Object> incomingLocals = labelLocals.get(label);
            final Map<Integer, Object> backEdgeSeed = seededBackEdgeLocals.get(ordinal);
            final Map<String, Object> incomingFields = labelNarrowedFields.get(label);
            final Set<String> incomingVersions = labelVersions.get(label);
            if (afterUnconditionalTerminator) {
                stack = incomingStack != null ? new ArrayDeque<>(incomingStack) : new ArrayDeque<>();
                resetStackSlots();
                if (incomingLocals != null) {
                    locals = new HashMap<>(incomingLocals);
                }
                if (backEdgeSeed != null) {
                    locals = mergeLocals(locals, backEdgeSeed);
                }
                narrowedFields = incomingFields != null ? new HashMap<>(incomingFields) : new HashMap<>();
                activeVersions = incomingVersions != null ? new LinkedHashSet<>(incomingVersions) : null;
                afterUnconditionalTerminator = false;
            } else {
                if (incomingStack != null && incomingStack.size() == stack.size()) {
                    stack = mergeStacks(stack, incomingStack);
                    resetStackSlots();
                }
                if (incomingLocals != null) {
                    locals = mergeLocals(locals, incomingLocals);
                }
                if (backEdgeSeed != null) {
                    locals = mergeLocals(locals, backEdgeSeed);
                }
                if (incomingFields != null) {
                    narrowedFields = mergeNarrowedFields(narrowedFields, incomingFields);
                }
                if (incomingVersions != null && activeVersions != null) {
                    activeVersions.addAll(incomingVersions);
                } else if (incomingStack != null) {
                    activeVersions = null;
                }
            }
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (opcode == Opcodes.GOTO) {
                recordBranchState(label, activeVersions);
                clearStack();
                afterUnconditionalTerminator = true;
            } else if (opcode == Opcodes.IF_ICMPEQ
                    || opcode == Opcodes.IF_ICMPNE
                    || opcode == Opcodes.IF_ICMPLT
                    || opcode == Opcodes.IF_ICMPGE
                    || opcode == Opcodes.IF_ICMPGT
                    || opcode == Opcodes.IF_ICMPLE
                    || opcode == Opcodes.IF_ACMPEQ
                    || opcode == Opcodes.IF_ACMPNE) {
                pop();
                pop();
                recordBranchState(label, activeVersions);
            } else if ((opcode == Opcodes.IFEQ || opcode == Opcodes.IFNE) && peek() instanceof VersionedBoolean vb) {
                pop();
                final boolean jumpOnTrue = opcode == Opcodes.IFNE;
                final Set<String> jumpVersions = intersectVersions(activeVersions, vb.versionsMatching(jumpOnTrue));
                final Set<String> fallVersions = intersectVersions(activeVersions, vb.versionsMatching(!jumpOnTrue));
                recordBranchState(label, jumpVersions);
                activeVersions = fallVersions;
            } else if ((opcode == Opcodes.IFEQ || opcode == Opcodes.IFNE)
                    && peek() instanceof LocalEqualsPredicate pred) {
                pop();
                final Object prevLocal = locals.get(pred.localSlot());
                final Object narrowedValue;
                if (prevLocal == CAPTURED_HOST_OPERAND || prevLocal == CAPTURED_CLASS_OWNER) {
                    narrowedValue = new NarrowedCapturedString(prevLocal, unwrapNarrowed(pred.expectedValue()));
                } else if (prevLocal instanceof NarrowedCapturedString ncs) {
                    narrowedValue =
                            new NarrowedCapturedString(ncs.baseSentinel(), unwrapNarrowed(pred.expectedValue()));
                } else {
                    narrowedValue = pred.expectedValue();
                }
                if (opcode == Opcodes.IFEQ) {
                    recordBranchState(label, activeVersions);
                    locals.put(pred.localSlot(), narrowedValue);
                } else {
                    final Map<Integer, Object> narrowed = new HashMap<>(locals);
                    narrowed.put(pred.localSlot(), narrowedValue);
                    recordBranchState(label, activeVersions, narrowed);
                }
            } else if ((opcode == Opcodes.IFEQ || opcode == Opcodes.IFNE)
                    && peek() instanceof FieldEqualsPredicate fpred) {
                pop();
                if (opcode == Opcodes.IFEQ) {
                    recordBranchState(label, activeVersions);
                    narrowedFields.put(fpred.fieldKey(), fpred.expectedValue());
                } else {
                    final Map<String, Object> narrowed = new HashMap<>(narrowedFields);
                    narrowed.put(fpred.fieldKey(), fpred.expectedValue());
                    recordBranchState(label, activeVersions, locals, narrowed);
                }
            } else {
                pop();
                recordBranchState(label, activeVersions);
            }
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            pop();
            recordBranchState(dflt, activeVersions);
            for (final Label l : labels) {
                recordBranchState(l, activeVersions);
            }
            clearStack();
            afterUnconditionalTerminator = true;
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            pop();
            recordBranchState(dflt, activeVersions);
            for (final Label l : labels) {
                recordBranchState(l, activeVersions);
            }
            clearStack();
            afterUnconditionalTerminator = true;
        }

        @Override
        public void visitLdcInsn(final Object value) {
            push(value instanceof String || value instanceof Type || value instanceof Integer ? value : UNKNOWN);
        }

        @Override
        public void visitInsn(final int opcode) {
            switch (opcode) {
                case Opcodes.ACONST_NULL -> push(NULL_VALUE);
                case Opcodes.ICONST_M1 -> push(-1);
                case Opcodes.ICONST_0 -> push(0);
                case Opcodes.ICONST_1 -> push(1);
                case Opcodes.ICONST_2 -> push(2);
                case Opcodes.ICONST_3 -> push(3);
                case Opcodes.ICONST_4 -> push(4);
                case Opcodes.ICONST_5 -> push(5);
                case Opcodes.LCONST_0,
                        Opcodes.LCONST_1,
                        Opcodes.FCONST_0,
                        Opcodes.FCONST_1,
                        Opcodes.FCONST_2,
                        Opcodes.DCONST_0,
                        Opcodes.DCONST_1 -> push(UNKNOWN);
                case Opcodes.POP -> pop();
                case Opcodes.POP2 -> {
                    pop();
                    pop();
                }
                case Opcodes.DUP -> {
                    final int topSlot = peekSlot();
                    final Object top = pop();
                    pushWithSlot(top, topSlot);
                    pushWithSlot(top, topSlot);
                }
                case Opcodes.SWAP -> {
                    final int topSlot = peekSlot();
                    final Object top = pop();
                    final int secondSlot = peekSlot();
                    final Object second = pop();
                    pushWithSlot(top, topSlot);
                    pushWithSlot(second, secondSlot);
                }
                case Opcodes.AASTORE -> {
                    final Object val = pop();
                    final Object idx = pop();
                    final Object arr = pop();
                    if (arr instanceof TrackedArray ta) {
                        ta.set(idx, val);
                        if (nextArraySummaries != null && ta.allocId() != null) {
                            final TrackedArray summary = nextArraySummaries.computeIfAbsent(
                                    ta.allocId(), ignored -> new TrackedArray(ta.allocId(), ta.length()));
                            summary.set(idx, val);
                        }
                    }
                }
                case Opcodes.AALOAD -> {
                    final Object idx = pop();
                    final Object arr = pop();
                    if (arr instanceof TrackedArray ta) {
                        push(ta.get(idx, state.fixpointActive));
                    } else if (arr instanceof VersionedTypeArray vta && idx instanceof Integer i && i >= 0) {
                        final Map<String, Type> byVersion = new LinkedHashMap<>();
                        boolean ok = true;
                        for (final Map.Entry<String, Type[]> entry :
                                vta.byVersion().entrySet()) {
                            if (i < entry.getValue().length) {
                                byVersion.put(entry.getKey(), entry.getValue()[i]);
                            } else {
                                ok = false;
                                break;
                            }
                        }
                        if (ok && !byVersion.isEmpty()) {
                            final Set<Type> distinct = new LinkedHashSet<>(byVersion.values());
                            push(
                                    distinct.size() == 1
                                            ? distinct.iterator().next()
                                            : new VersionedType(Collections.unmodifiableMap(byVersion)));
                        } else {
                            push(UNKNOWN);
                        }
                    } else if (arr instanceof DomainTypeArray dta && idx instanceof Integer i && i >= 0) {
                        final List<Type> col = new ArrayList<>(dta.values().size());
                        boolean ok = true;
                        for (final Type[] row : dta.values()) {
                            if (i < row.length) {
                                col.add(row[i]);
                            } else {
                                ok = false;
                                break;
                            }
                        }
                        if (ok && !col.isEmpty()) {
                            final Set<Type> distinct = new LinkedHashSet<>(col);
                            push(
                                    distinct.size() == 1
                                            ? distinct.iterator().next()
                                            : new DomainType(dta.originId(), List.copyOf(col)));
                        } else {
                            push(UNKNOWN);
                        }
                    } else {
                        push(UNKNOWN);
                    }
                }
                case Opcodes.ARRAYLENGTH -> {
                    final Object arr = pop();
                    push(arr instanceof TrackedArray ta ? ta.length() : UNKNOWN);
                }
                case Opcodes.RETURN,
                        Opcodes.IRETURN,
                        Opcodes.LRETURN,
                        Opcodes.FRETURN,
                        Opcodes.DRETURN,
                        Opcodes.ARETURN,
                        Opcodes.ATHROW -> {
                    clearStack();
                    afterUnconditionalTerminator = true;
                }
                default -> {}
            }
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) {
                push(operand);
            } else if (opcode == Opcodes.NEWARRAY) {
                pop();
                push(UNKNOWN);
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            switch (opcode) {
                case Opcodes.ALOAD, Opcodes.ILOAD -> pushWithSlot(locals.getOrDefault(varIndex, UNKNOWN), varIndex);
                case Opcodes.LLOAD, Opcodes.FLOAD, Opcodes.DLOAD -> push(UNKNOWN);
                case Opcodes.ASTORE, Opcodes.ISTORE -> locals.put(varIndex, pop());
                case Opcodes.LSTORE, Opcodes.FSTORE, Opcodes.DSTORE -> pop();
                default -> {}
            }
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (opcode == Opcodes.NEW) {
                push(UNKNOWN);
            } else if (opcode == Opcodes.ANEWARRAY) {
                final Object len = pop();
                if (len instanceof Integer n && n >= 0 && n <= MAX_ARRAY_LEN) {
                    final String allocId =
                            methodAllocPrefix != null ? methodAllocPrefix + "#arr" + (arrayAllocCounter++) : null;
                    final TrackedArray created = new TrackedArray(allocId, n);
                    if (allocId != null) {
                        created.mergeFrom(state.arraySummaries.get(allocId));
                    }
                    push(created);
                } else {
                    push(UNKNOWN);
                }
            }
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (opcode == Opcodes.GETSTATIC) {
                if ("org/objectweb/asm/Type".equals(owner) && "Lorg/objectweb/asm/Type;".equals(descriptor)) {
                    final Type t = asmStaticTypeConstant(name);
                    push(t != null ? t : UNKNOWN);
                    return;
                }
                final Object val = isTrackedStaticFieldDesc(descriptor) ? state.getStaticField(owner, name) : UNKNOWN;
                push(val);
            } else if (opcode == Opcodes.GETFIELD) {
                pop();
                final String fieldKey = owner + "#" + name;
                final Object narrowed = narrowedFields.get(fieldKey);
                final Object val = narrowed != null
                        ? narrowed
                        : (isTrackedInstanceFieldDesc(descriptor) ? state.getInstanceField(owner, name) : UNKNOWN);
                pushWithOrigin(val, -1, fieldKey);
            } else if (opcode == Opcodes.PUTSTATIC) {
                pop();
            } else if (opcode == Opcodes.PUTFIELD) {
                pop();
                pop();
            }
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            final Type methodType = Type.getMethodType(descriptor);
            final int argc = methodType.getArgumentTypes().length;
            final Object[] args = new Object[argc];
            for (int i = argc - 1; i >= 0; i--) {
                args[i] = pop();
            }
            Object result = UNKNOWN;
            if (STRING_CONCAT_FACTORY.equals(bootstrapMethodHandle.getOwner())
                    && MAKE_CONCAT_WITH_CONSTANTS.equals(bootstrapMethodHandle.getName())
                    && bootstrapMethodArguments.length > 0
                    && bootstrapMethodArguments[0] instanceof String recipe) {
                result = evaluateConcatRecipe(recipe, args);
            } else if (LAMBDA_METAFACTORY.equals(bootstrapMethodHandle.getOwner())
                    && bootstrapMethodArguments.length >= 2
                    && bootstrapMethodArguments[1] instanceof Handle implHandle
                    && state.knownClasses.contains(implHandle.getOwner())) {
                final boolean isStaticImpl = implHandle.getTag() == Opcodes.H_INVOKESTATIC;
                final Object[] capturedArgs;
                if (!isStaticImpl && args.length > 0) {
                    capturedArgs = Arrays.copyOfRange(args, 1, args.length);
                } else {
                    capturedArgs = args;
                }
                onMethodCall(
                        isStaticImpl ? Opcodes.INVOKESTATIC : Opcodes.INVOKESPECIAL,
                        implHandle.getOwner(),
                        implHandle.getName(),
                        implHandle.getDesc(),
                        !isStaticImpl && args.length > 0 ? args[0] : null,
                        capturedArgs);
            }
            if (methodType.getReturnType() != Type.VOID_TYPE) {
                push(result);
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            final Type methodType = Type.getMethodType(descriptor);
            final int argc = methodType.getArgumentTypes().length;
            final Object[] callArgs = new Object[argc];
            final int[] callArgSlots = new int[argc];
            final String[] callArgFieldKeys = new String[argc];
            for (int i = argc - 1; i >= 0; i--) {
                callArgSlots[i] = peekSlot();
                callArgFieldKeys[i] = peekFieldKey();
                callArgs[i] = pop();
            }
            final int receiverSlot = opcode != Opcodes.INVOKESTATIC ? peekSlot() : -1;
            final String receiverFieldKey = opcode != Opcodes.INVOKESTATIC ? peekFieldKey() : null;
            final Object receiver = opcode != Opcodes.INVOKESTATIC ? pop() : null;

            if (("java/util/List".equals(owner) || "java/util/ArrayList".equals(owner))
                    && "add".equals(name)
                    && "(Ljava/lang/Object;)Z".equals(descriptor)
                    && receiverFieldKey != null
                    && callArgs.length == 1) {
                onListFieldAdd(receiverFieldKey, callArgs[0]);
            }

            onMethodCall(opcode, owner, name, descriptor, receiver, callArgs);

            Object returnValue = UNKNOWN;
            if (opcode == Opcodes.INVOKESTATIC
                    && (TARGET_CLASS_TABLE_OWNER.equals(owner) || REVIEWED_RESOURCE_TABLE_OWNER.equals(owner))) {
                if (BASELINE_VALUE_METHOD.equals(name)
                        && BASELINE_VALUE_DESC.equals(descriptor)
                        && callArgs.length == 2
                        && callArgs[0] instanceof String tableId
                        && callArgs[1] instanceof String key) {
                    returnValue = resolveBaselineTableValue(tableId, key, state.resolver);
                } else if (UNIQUE_VALUE_METHOD.equals(name)
                        && BASELINE_VALUE_DESC.equals(descriptor)
                        && callArgs.length == 2
                        && callArgs[0] instanceof String tableId
                        && callArgs[1] instanceof String key) {
                    returnValue = resolveUniqueTableValue(tableId, key, state.resolver);
                } else if (VALUE_METHOD.equals(name)
                        && VERSIONED_VALUE_DESC.equals(descriptor)
                        && callArgs.length == 3
                        && callArgs[0] instanceof String tableId
                        && callArgs[2] instanceof String key) {
                    returnValue = resolveTableValues(tableId, key, state.resolver);
                } else if (OPTIONAL_VALUE_METHOD.equals(name)
                        && VERSIONED_OPTIONAL_VALUE_DESC.equals(descriptor)
                        && callArgs.length == 3
                        && callArgs[0] instanceof String tableId
                        && callArgs[2] instanceof String key) {
                    returnValue = resolveTableValues(tableId, key, state.resolver);
                } else if ("values".equals(name)
                        && "(Ljava/lang/String;Ljava/lang/String;)Ljava/util/Map;".equals(descriptor)
                        && callArgs.length == 2
                        && callArgs[0] instanceof String tableId) {
                    returnValue = new TargetValuesMapRef(tableId);
                } else if ("flag".equals(name)
                        && "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Z".equals(descriptor)
                        && callArgs.length == 3
                        && callArgs[0] instanceof String tableId
                        && callArgs[2] instanceof String key) {
                    returnValue = resolveTableFlags(tableId, key, state.resolver);
                }
            } else if ("java/util/Map".equals(owner)
                    && "get".equals(name)
                    && "(Ljava/lang/Object;)Ljava/lang/Object;".equals(descriptor)
                    && receiver instanceof TargetValuesMapRef mapRef
                    && callArgs.length == 1
                    && callArgs[0] instanceof String key) {
                returnValue = resolveTableValues(mapRef.tableName(), key, state.resolver);
            } else if (opcode == Opcodes.INVOKESTATIC
                    && HOST_HANDLE_BINDER_OWNER.equals(owner)
                    && ("forLoader".equals(name) || "forVersion".equals(name))
                    && callArgs.length >= 1
                    && callArgs[0] instanceof String tableName) {
                returnValue = new HostBinderRef(tableName);
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && HOST_HANDLE_BINDER_OWNER.equals(owner)
                    && ("loadClass".equals(name) || "optionalClass".equals(name))
                    && "(Ljava/lang/String;)Ljava/lang/Class;".equals(descriptor)
                    && receiver instanceof HostBinderRef binder
                    && callArgs.length == 1
                    && callArgs[0] instanceof String alias) {
                returnValue = resolveHostBindingClass(binder.tableName(), alias, state.resolver);
            } else if (opcode == Opcodes.INVOKESTATIC
                    && HOST_ACCESSOR_FACTORY_OWNER.equals(owner)
                    && "hiddenClassName".equals(name)) {
                returnValue = NON_HOST_GENERATED_OWNER;
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "java/lang/Class".equals(owner)
                    && "forName".equals(name)
                    && callArgs.length >= 1
                    && callArgs[0] instanceof String dotName) {
                returnValue = new ClassTypeValue(dotName.replace('.', '/'));
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getType".equals(name)
                    && "(Ljava/lang/String;)Lorg/objectweb/asm/Type;".equals(descriptor)
                    && callArgs.length == 1) {
                if (callArgs[0] == CAPTURED_HOST_OPERAND) {
                    returnValue = CAPTURED_HOST_OPERAND;
                } else if (unwrapNarrowed(callArgs[0]) instanceof String typeDesc) {
                    try {
                        returnValue = Type.getType(typeDesc);
                    } catch (final RuntimeException ignored) {
                        returnValue = UNKNOWN;
                    }
                }
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getInternalName".equals(name)
                    && "()Ljava/lang/String;".equals(descriptor)) {
                if (receiver == CAPTURED_HOST_OPERAND) {
                    returnValue = CAPTURED_HOST_OPERAND;
                } else if (receiver instanceof Type type && type.getSort() == Type.OBJECT) {
                    returnValue = type.getInternalName();
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "java/util/Objects".equals(owner)
                    && "requireNonNull".equals(name)
                    && callArgs.length >= 1) {
                returnValue = callArgs[0];
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getInternalName".equals(name)
                    && "(Ljava/lang/Class;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1) {
                if (callArgs[0] instanceof Type type && type.getSort() == Type.OBJECT) {
                    returnValue = type.getInternalName();
                } else if (callArgs[0] instanceof ClassTypeValue ctv) {
                    returnValue = ctv.ownerValue();
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getDescriptor".equals(name)
                    && "(Ljava/lang/Class;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof Type type) {
                returnValue = type.getDescriptor();
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getArgumentTypes".equals(name)
                    && "(Ljava/lang/String;)[Lorg/objectweb/asm/Type;".equals(descriptor)
                    && callArgs.length == 1) {
                returnValue = evaluateGetArgumentTypes(callArgs[0]);
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getMethodDescriptor".equals(name)
                    && "(Lorg/objectweb/asm/Type;[Lorg/objectweb/asm/Type;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 2) {
                returnValue = evaluateGetMethodDescriptor(callArgs[0], callArgs[1]);
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "equals".equals(name)
                    && "(Ljava/lang/Object;)Z".equals(descriptor)
                    && callArgs.length == 1) {
                if (receiverSlot >= 0 && isConcreteStringValue(callArgs[0])) {
                    returnValue = new LocalEqualsPredicate(receiverSlot, callArgs[0]);
                } else if (callArgSlots[0] >= 0 && isConcreteStringValue(receiver)) {
                    returnValue = new LocalEqualsPredicate(callArgSlots[0], receiver);
                } else if (receiverFieldKey != null && isConcreteStringValue(callArgs[0])) {
                    returnValue = new FieldEqualsPredicate(receiverFieldKey, callArgs[0]);
                } else if (callArgFieldKeys[0] != null && isConcreteStringValue(receiver)) {
                    returnValue = new FieldEqualsPredicate(callArgFieldKeys[0], receiver);
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "java/util/Objects".equals(owner)
                    && "equals".equals(name)
                    && "(Ljava/lang/Object;Ljava/lang/Object;)Z".equals(descriptor)
                    && callArgs.length == 2) {
                if (callArgSlots[0] >= 0 && isConcreteStringValue(callArgs[1])) {
                    returnValue = new LocalEqualsPredicate(callArgSlots[0], callArgs[1]);
                } else if (callArgSlots[1] >= 0 && isConcreteStringValue(callArgs[0])) {
                    returnValue = new LocalEqualsPredicate(callArgSlots[1], callArgs[0]);
                } else if (callArgFieldKeys[0] != null && isConcreteStringValue(callArgs[1])) {
                    returnValue = new FieldEqualsPredicate(callArgFieldKeys[0], callArgs[1]);
                } else if (callArgFieldKeys[1] != null && isConcreteStringValue(callArgs[0])) {
                    returnValue = new FieldEqualsPredicate(callArgFieldKeys[1], callArgs[0]);
                }
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "repeat".equals(name)
                    && "(I)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof Integer count) {
                returnValue = evaluateRepeat(receiver, count);
            } else if (opcode == Opcodes.INVOKESTATIC
                    && ("java/util/List".equals(owner) || "java/util/Set".equals(owner))
                    && "of".equals(name)
                    && callArgs.length > 0) {
                Object merged = null;
                if (callArgs.length == 1 && callArgs[0] instanceof TrackedArray ta) {
                    merged = ta.mergedElements();
                } else {
                    for (final Object arg : callArgs) {
                        merged = merged == null ? arg : joinValues(merged, arg);
                    }
                }
                if (merged != null && merged != UNKNOWN) {
                    returnValue = new TrackedCollection(merged);
                }
            } else if (("java/util/List".equals(owner)
                            || "java/util/Set".equals(owner)
                            || "java/util/Collection".equals(owner)
                            || "java/lang/Iterable".equals(owner))
                    && "iterator".equals(name)
                    && "()Ljava/util/Iterator;".equals(descriptor)
                    && receiver instanceof TrackedCollection) {
                returnValue = receiver;
            } else if ("java/util/Iterator".equals(owner)
                    && "next".equals(name)
                    && "()Ljava/lang/Object;".equals(descriptor)
                    && receiver instanceof TrackedCollection tc) {
                returnValue = tc.mergedElement();
            } else if ("java/util/List".equals(owner)
                    && "get".equals(name)
                    && "(I)Ljava/lang/Object;".equals(descriptor)
                    && receiver instanceof TrackedCollection tc) {
                returnValue = tc.mergedElement();
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "concat".equals(name)
                    && "(Ljava/lang/String;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1) {
                returnValue = evaluateConcatRecipe("\u0001\u0001", new Object[] {receiver, callArgs[0]});
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "replace".equals(name)
                    && "(CC)Ljava/lang/String;".equals(descriptor)
                    && receiver instanceof String s
                    && callArgs.length == 2
                    && callArgs[0] instanceof Integer oldChar
                    && callArgs[1] instanceof Integer newChar) {
                returnValue = s.replace((char) oldChar.intValue(), (char) newChar.intValue());
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "replace".equals(name)
                    && "(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Ljava/lang/String;".equals(descriptor)
                    && receiver instanceof String s
                    && callArgs.length == 2
                    && callArgs[0] instanceof String target
                    && callArgs[1] instanceof String replacement) {
                returnValue = s.replace(target, replacement);
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "substring".equals(name)
                    && "(I)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof Integer begin) {
                returnValue = evaluateSubstring(receiver, begin, null);
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/lang/String".equals(owner)
                    && "substring".equals(name)
                    && "(II)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] instanceof Integer begin
                    && callArgs[1] instanceof Integer end) {
                returnValue = evaluateSubstring(receiver, begin, end);
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && "java/util/Optional".equals(owner)
                    && ("orElseThrow".equals(name) || "get".equals(name))
                    && receiver != null
                    && receiver != UNKNOWN) {
                returnValue = receiver;
            } else if (opcode == Opcodes.INVOKESTATIC
                    && REVIEWED_SHAPE_OWNER.equals(owner)
                    && "resolveExpected".equals(name)
                    && callArgs.length == 6
                    && callArgs[0] instanceof String contractId
                    && callArgSlots[4] >= 0
                    && callArgs[4] instanceof StringDomain nameDomain) {
                final Object narrowed =
                        narrowNameByContractVersions(contractId, callArgs[1], nameDomain, state.resolver);
                if (narrowed != null) {
                    locals.put(callArgSlots[4], narrowed);
                }
            } else if ("dev/turboism/mapping/verification/ModelUpdateTargetTable$Row".equals(owner)
                    && "()Ljava/lang/String;".equals(descriptor)) {
                returnValue = resolveModelUpdateTargetTableField(name);
            } else if (opcode == Opcodes.INVOKESTATIC
                    && state.knownClasses.contains(owner)
                    && "distinctValues".equals(name)
                    && "(Ljava/lang/String;)Ljava/util/Set;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof String key
                    && state.getStaticField(owner, "TABLE") instanceof String tableId) {
                final Object resolved = resolveTableValues(tableId, key, state.resolver);
                if (resolved != UNKNOWN) {
                    returnValue = new TrackedCollection(resolved);
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && state.knownClasses.contains(owner)
                    && "owner".equals(name)
                    && "(Ljava/lang/String;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof String key
                    && state.getStaticField(owner, "TABLE") instanceof String tableId) {
                returnValue = resolveBaselineTableValue(tableId, key, state.resolver);
            } else if (state.knownClasses.contains(owner)
                    && (descriptor.endsWith(")Ljava/lang/String;")
                            || descriptor.endsWith(")Ljava/lang/Class;")
                            || descriptor.endsWith(")Z"))) {
                returnValue = state.getMethodReturn(owner, name, descriptor);
            }
            if (methodType.getReturnType() != Type.VOID_TYPE) {
                push(returnValue);
            }
        }
    }
}
