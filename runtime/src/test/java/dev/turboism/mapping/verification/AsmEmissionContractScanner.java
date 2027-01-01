package dev.turboism.mapping.verification;

import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.contract.HostBindingTable;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationRecordLoader;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedSliceLoaderSupport;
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
 * {@code ReviewedResourceTable}, {@code HostTableHandleBinder}, and {@code StringConcatFactory}), and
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

    static final String CONTRACT_TABLE_OWNER = "dev/turboism/mapping/verification/contract/BytecodeContractTable";
    static final String CONTRACT_LOAD_METHOD = "load";
    static final String CONTRACT_LOAD_DESC =
            "(Ljava/lang/String;)Ldev/turboism/mapping/verification/contract/BytecodeContractTable$BytecodeContract;";

    static final String REVIEWED_SHAPE_OWNER = "dev/turboism/adapter/cubism/weaving/ReviewedMethodShape";
    static final Set<String> REVIEWED_SHAPE_METHODS =
            Set.of("resolveExpected", "readObserved", "matches", "methodShapeSpecs");

    private static final String TARGET_CLASS_TABLE_OWNER = "dev/turboism/adapter/cubism/weaving/TargetClassTable";
    private static final String REVIEWED_RESOURCE_TABLE_OWNER =
            "dev/turboism/mapping/verification/contract/ReviewedResourceTable";
    private static final String HOST_HANDLE_BINDER_OWNER =
            "dev/turboism/mapping/verification/resolver/HostTableHandleBinder";
    private static final String VERIFIED_MEMBER_RESOLVER_OWNER =
            "dev/turboism/mapping/verification/resolver/VerifiedMemberResolver";
    private static final String STATIC_SELECTOR_OWNER = "dev/turboism/mapping/verification/contract/StaticSelector";
    private static final String STATIC_SELECTOR_DESC = "Ldev/turboism/mapping/verification/contract/StaticSelector;";
    private static final String VERIFIED_SELECTOR_DESC = "(Ljava/lang/String;)" + STATIC_SELECTOR_DESC;
    private static final String VERIFIED_SELECTOR_ALIAS_PREFIX = "cubism.";
    private static final String REQUIREMENTS_OWNER = "dev/turboism/internal/Requirements";
    private static final StaticVerificationRecordLoader VERIFICATION_RECORD_LOADER =
            new StaticVerificationRecordLoader();
    private static final String HOST_ACCESSOR_FACTORY_OWNER = "dev/turboism/core/reflect/HostAccessorFactory";
    private static final String REPLAY_BUFFER_OWNER =
            "dev/turboism/adapter/cubism/optimization/InstructionReplayBuffer";
    private static final String RECORD_METHOD_INSN_METHOD = "recordMethodInsn";
    private static final String RECORD_METHOD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)"
            + "Ldev/turboism/adapter/cubism/optimization/InstructionReplayBuffer$Entry;";
    private static final String RECORD_FIELD_INSN_METHOD = "recordFieldInsn";
    private static final String RECORD_FIELD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)"
            + "Ldev/turboism/adapter/cubism/optimization/InstructionReplayBuffer$Entry;";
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
    private static final int CONSTANT_FIXPOINT_PASSES = 8;
    private static final int MAX_DOMAIN_SIZE = 64;
    private static final int MAX_CALL_CONTEXTS_PER_METHOD = 128;

    private static final Object UNKNOWN = new Object();
    private static final Object NULL_VALUE = new Object();
    private static final Object NON_HOST_GENERATED_OWNER = new Object();
    private static final Object INCOMING_VISIT_OPCODE = new Object();
    private static final Object INCOMING_VISIT_OWNER = new Object();
    private static final Object INCOMING_VISIT_NAME = new Object();
    private static final Object INCOMING_VISIT_DESC = new Object();
    private static final Object INCOMING_VISIT_ITF = new Object();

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

    /** Tracks a {@link HostTableHandleBinder} bound to a declarative host-binding table id. */
    private record HostBinderRef(String tableName) {}

    /** Tracks a {@code Class<?>} value whose internal name is represented by {@code ownerValue}. */
    private record ClassTypeValue(Object ownerValue) {}

    /** Tracks a resolved {@link StaticSelector} across reviewed Cubism versions. */
    private record ResolvedSelectorValue(Object ownerValue, Object memberNameValue, Object descriptorValue) {}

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
        private boolean tainted;

        boolean add(final Object candidate) {
            if (candidate == null || candidate == NULL_VALUE) {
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
            return !tainted && value != null ? value : UNKNOWN;
        }
    }

    /** Shared interprocedural analysis state populated by fixpoint passes. */
    private static final class AnalysisState {
        final Map<String, Object> staticFields = new HashMap<>();
        final Map<String, ValueAccumulator> instanceFields = new HashMap<>();
        final Map<MethodKey, ValueAccumulator> methodReturns = new HashMap<>();
        final Map<MethodKey, Set<ArgTuple>> callSiteContexts = new HashMap<>();
        final Map<MethodKey, Set<String>> callSiteVersions = new HashMap<>();
        final Map<String, Set<String>> classActiveVersions = new HashMap<>();
        final Set<String> knownClasses;
        final Map<String, Integer> methodAccess = new HashMap<>();
        final Map<String, Optional<StaticVerificationRecord>> verificationRecordCache = new HashMap<>();
        final BytecodeContractTable.ReferenceResolver resolver;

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
                return UNKNOWN;
            }
            final Object resolved = acc.resolvedOrUnknown();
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
            return acc == null ? UNKNOWN : acc.resolvedOrUnknown();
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
                final Map<MethodKey, ValueAccumulator> nextMethodReturns,
                final Map<MethodKey, Set<ArgTuple>> nextCallSiteContexts,
                final Map<MethodKey, Set<String>> nextCallSiteVersions,
                final Map<String, Set<String>> nextClassActiveVersions) {
            final Map<String, Object> prevFields = snapshotResolved(instanceFields);
            final Map<MethodKey, Object> prevReturns = snapshotResolved(methodReturns);
            final boolean contextsEqual = callSiteContexts.equals(nextCallSiteContexts)
                    && callSiteVersions.equals(nextCallSiteVersions)
                    && classActiveVersions.equals(nextClassActiveVersions);

            instanceFields.clear();
            instanceFields.putAll(nextInstanceFields);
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

        // Phase 2: Multi-pass interprocedural fixpoint for call-site argument tuples, instance fields
        // (including record components), and method returns. Each pass computes fresh call-site
        // contexts and field/return summaries from the previous pass's converged state so early
        // UNKNOWN contexts never permanently taint resolved fields or helper call sites.
        for (int pass = 0; pass < CONSTANT_FIXPOINT_PASSES; pass++) {
            final Map<String, ValueAccumulator> nextInstanceFields = new HashMap<>();
            final Map<MethodKey, ValueAccumulator> nextMethodReturns = new HashMap<>();
            final Map<MethodKey, Set<ArgTuple>> nextCallSiteContexts = new HashMap<>();
            final Map<MethodKey, Set<String>> nextCallSiteVersions = new HashMap<>();
            final Map<String, Set<String>> nextClassActiveVersions = new HashMap<>();
            for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
                propagateClassDataflow(
                        entry.getKey(),
                        entry.getValue(),
                        state,
                        nextInstanceFields,
                        nextMethodReturns,
                        nextCallSiteContexts,
                        nextCallSiteVersions,
                        nextClassActiveVersions);
            }
            final boolean converged = state.updateInterproceduralState(
                    nextInstanceFields,
                    nextMethodReturns,
                    nextCallSiteContexts,
                    nextCallSiteVersions,
                    nextClassActiveVersions);
            if (converged) {
                break;
            }
        }

        final Map<String, UnitAccumulator> units = new TreeMap<>();
        for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
            final String internalName = entry.getKey();
            final String unitPath = sourceUnits.get(internalName);
            final UnitAccumulator acc = units.computeIfAbsent(unitPath, ignored -> new UnitAccumulator());
            final boolean isAsmVisitor = isAsmVisitorSubclass(internalName, superNames);
            if (isAsmVisitor) {
                acc.hasAsmVisitor = true;
            }
            inspectClassMethods(
                    internalName, superNames.get(internalName), isAsmVisitor, unitPath, entry.getValue(), state, acc);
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

    private static void propagateClinitStaticFields(
            final String internalName, final byte[] bytes, final AnalysisState state, final boolean[] changed) {
        final ClassReader reader = new ClassReader(bytes);
        runSingleMethodVisitor(reader, "<clinit>", "()V", new StackTrackingMethodVisitor(state, Map.of()) {
            @Override
            public void visitFieldInsn(
                    final int opcode, final String owner, final String fieldName, final String fieldDesc) {
                if (opcode == Opcodes.PUTSTATIC
                        && internalName.equals(owner)
                        && "Ljava/lang/String;".equals(fieldDesc)) {
                    final Object val = pop();
                    if (state.putStaticField(owner, fieldName, val)) {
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
            final AnalysisState state,
            final Map<String, ValueAccumulator> nextInstanceFields,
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

        for (final MethodHeader mh : methods) {
            if ("<clinit>".equals(mh.name())) {
                continue;
            }
            final MethodKey key = new MethodKey(internalName, mh.name(), mh.descriptor());
            final Set<String> initialActiveVersions = state.effectiveActiveVersions(key, mh.access());
            final List<Map<Integer, Object>> initialContexts = buildInitialLocalContexts(key, mh.access(), state);
            final boolean trackCorrelatedCtorFields = "<init>".equals(mh.name()) && initialContexts.size() > 1;
            final List<Map<String, Object>> ctorContextFields =
                    trackCorrelatedCtorFields ? new ArrayList<>(initialContexts.size()) : List.of();
            for (final Map<Integer, Object> initLocals : initialContexts) {
                final Map<String, Object> currentCtorFields = trackCorrelatedCtorFields ? new HashMap<>() : null;
                runSingleMethodVisitor(
                        reader,
                        mh.name(),
                        mh.descriptor(),
                        new StackTrackingMethodVisitor(state, initLocals, initialActiveVersions) {
                            @Override
                            public void visitFieldInsn(
                                    final int opcode,
                                    final String owner,
                                    final String fieldName,
                                    final String fieldDesc) {
                                if (opcode == Opcodes.PUTFIELD
                                        && internalName.equals(owner)
                                        && ("Ljava/lang/String;".equals(fieldDesc)
                                                || "Ljava/lang/Class;".equals(fieldDesc)
                                                || STATIC_SELECTOR_DESC.equals(fieldDesc)
                                                || "Z".equals(fieldDesc))) {
                                    final Object val = pop();
                                    pop();
                                    if (currentCtorFields != null) {
                                        currentCtorFields.merge(fieldName, val, AsmEmissionContractScanner::joinValues);
                                    } else {
                                        nextInstanceFields
                                                .computeIfAbsent(
                                                        owner + "#" + fieldName, ignored -> new ValueAccumulator())
                                                .add(val);
                                    }
                                    return;
                                }
                                super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
                            }

                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.ARETURN
                                        && (mh.descriptor().endsWith(")Ljava/lang/String;")
                                                || mh.descriptor().endsWith(")Ljava/lang/Class;")
                                                || mh.descriptor().endsWith(")" + STATIC_SELECTOR_DESC))) {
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
                        });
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
            final boolean isAsmVisitor,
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

        for (final MethodHeader mh : methods) {
            if (isPureSuperPassthroughLambda(reader, mh.access(), mh.name(), mh.descriptor(), superName)) {
                continue;
            }
            final MethodKey key = new MethodKey(internalName, mh.name(), mh.descriptor());
            final Set<String> initialActiveVersions = state.effectiveActiveVersions(key, mh.access());
            final List<Map<Integer, Object>> initialContexts = buildInitialLocalContexts(key, mh.access(), state);
            final boolean isVisitMethodOverride = isAsmVisitor
                    && (mh.access() & Opcodes.ACC_STATIC) == 0
                    && "visitMethodInsn".equals(mh.name())
                    && VISIT_METHOD_INSN_DESC.equals(mh.descriptor());
            final boolean isVisitFieldOverride = isAsmVisitor
                    && (mh.access() & Opcodes.ACC_STATIC) == 0
                    && "visitFieldInsn".equals(mh.name())
                    && VISIT_FIELD_INSN_DESC.equals(mh.descriptor());
            // Track unresolvable site keys per call-site index within this method so specializing
            // across N call contexts does not artificially multiply an unresolvable site count by N.
            final Map<String, Integer> maxUnresolvableInMethod = new TreeMap<>();
            for (final Map<Integer, Object> baseLocals : initialContexts) {
                final Map<Integer, Object> initLocals;
                if (isVisitMethodOverride || isVisitFieldOverride) {
                    initLocals = new HashMap<>(baseLocals);
                    initLocals.put(1, INCOMING_VISIT_OPCODE);
                    initLocals.put(2, INCOMING_VISIT_OWNER);
                    initLocals.put(3, INCOMING_VISIT_NAME);
                    initLocals.put(4, INCOMING_VISIT_DESC);
                    if (isVisitMethodOverride) {
                        initLocals.put(5, INCOMING_VISIT_ITF);
                    }
                } else {
                    initLocals = baseLocals;
                }
                final Map<String, Integer> contextUnresolvable = new TreeMap<>();
                runSingleMethodVisitor(
                        reader,
                        mh.name(),
                        mh.descriptor(),
                        new StackTrackingMethodVisitor(state, initLocals, initialActiveVersions) {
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

                                final boolean isReplayRecordMethod = REPLAY_BUFFER_OWNER.equals(owner)
                                        && RECORD_METHOD_INSN_METHOD.equals(name)
                                        && RECORD_METHOD_INSN_DESC.equals(desc)
                                        && callArgs.length == 5;
                                final boolean isReplayRecordField = REPLAY_BUFFER_OWNER.equals(owner)
                                        && RECORD_FIELD_INSN_METHOD.equals(name)
                                        && RECORD_FIELD_INSN_DESC.equals(desc)
                                        && callArgs.length == 4;
                                if (isReplayRecordMethod
                                        && isVisitMethodOverride
                                        && callArgs[0] == INCOMING_VISIT_OPCODE
                                        && callArgs[1] == INCOMING_VISIT_OWNER
                                        && callArgs[2] == INCOMING_VISIT_NAME
                                        && callArgs[3] == INCOMING_VISIT_DESC
                                        && callArgs[4] == INCOMING_VISIT_ITF) {
                                    return;
                                }
                                if (isReplayRecordField
                                        && isVisitFieldOverride
                                        && callArgs[0] == INCOMING_VISIT_OPCODE
                                        && callArgs[1] == INCOMING_VISIT_OWNER
                                        && callArgs[2] == INCOMING_VISIT_NAME
                                        && callArgs[3] == INCOMING_VISIT_DESC) {
                                    return;
                                }

                                final boolean isEmitMethod = ("visitMethodInsn".equals(name)
                                                && VISIT_METHOD_INSN_DESC.equals(desc)
                                                && callArgs.length == 5)
                                        || isReplayRecordMethod;
                                final boolean isEmitField = ("visitFieldInsn".equals(name)
                                                && VISIT_FIELD_INSN_DESC.equals(desc)
                                                && callArgs.length == 4)
                                        || isReplayRecordField;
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
     * Strictly verifies whether a compiler-generated synthetic replay lambda method only forwards
     * its exact captured parameters unmodified to {@code super.visitMethodInsn} or
     * {@code super.visitFieldInsn}. Any constant injection, argument replacement, or call to a
     * non-super owner fails this check and is scanned strictly.
     */
    private static boolean isPureSuperPassthroughLambda(
            final ClassReader reader,
            final int access,
            final String methodName,
            final String descriptor,
            final String superName) {
        if ((access & Opcodes.ACC_SYNTHETIC) == 0 || (access & Opcodes.ACC_STATIC) != 0) {
            return false;
        }
        final boolean isMethodReplay =
                methodName.startsWith("lambda$visitMethodInsn$") && VISIT_METHOD_INSN_DESC.equals(descriptor);
        final boolean isFieldReplay =
                methodName.startsWith("lambda$visitFieldInsn$") && VISIT_FIELD_INSN_DESC.equals(descriptor);
        if (!isMethodReplay && !isFieldReplay) {
            return false;
        }
        final PurePassthroughVerifier verifier = new PurePassthroughVerifier(isMethodReplay, superName, descriptor);
        runSingleMethodVisitor(reader, methodName, descriptor, verifier);
        return verifier.isPurePassthrough();
    }

    private static final class PurePassthroughVerifier extends MethodVisitor {
        private final boolean isMethodReplay;
        private final String superName;
        private final String expectedDesc;
        private int step;
        private boolean invalid;

        PurePassthroughVerifier(final boolean isMethodReplay, final String superName, final String expectedDesc) {
            super(Opcodes.ASM9);
            this.isMethodReplay = isMethodReplay;
            this.superName = superName;
            this.expectedDesc = expectedDesc;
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
            final boolean ok =
                    switch (step) {
                        case 0 -> opcode == Opcodes.ALOAD && varIndex == 0;
                        case 1 -> opcode == Opcodes.ILOAD && varIndex == 1;
                        case 2 -> opcode == Opcodes.ALOAD && varIndex == 2;
                        case 3 -> opcode == Opcodes.ALOAD && varIndex == 3;
                        case 4 -> opcode == Opcodes.ALOAD && varIndex == 4;
                        case 5 -> isMethodReplay && opcode == Opcodes.ILOAD && varIndex == 5;
                        default -> false;
                    };
            if (!ok) {
                invalid = true;
            } else {
                step++;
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
            final boolean validSuperOwner =
                    Objects.equals(owner, superName) || ASM_VISITOR_BASE_CLASSES.contains(owner);
            if (!invalid
                    && step == callStep
                    && opcode == Opcodes.INVOKESPECIAL
                    && !isInterface
                    && validSuperOwner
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
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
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
            final MethodKey key, final int access, final AnalysisState state) {
        if (!state.shouldSpecializeMethod(key, access)) {
            return List.of(Map.of());
        }
        final Set<ArgTuple> contexts = state.callSiteContexts.get(key);
        if (contexts == null || contexts.isEmpty()) {
            return List.of(Map.of());
        }
        final Type[] argTypes = Type.getArgumentTypes(key.descriptor());
        final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
        final List<Map<Integer, Object>> result = new ArrayList<>(contexts.size());
        for (final ArgTuple tuple : contexts) {
            final Map<Integer, Object> locals = new HashMap<>();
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
            final Object ownerVal,
            final Object nameVal,
            final Object descVal,
            final Set<String> activeVersions) {
        if (!isConcreteStringValue(ownerVal) || !isConcreteStringValue(nameVal) || !isConcreteStringValue(descVal)) {
            return null;
        }
        // Fast path: all three operands are single Strings.
        if (ownerVal instanceof String o && nameVal instanceof String n && descVal instanceof String d) {
            return List.of(new EmittedMember(kind, o, n, d));
        }

        // If any operand is a VersionedString, evaluate version-by-version to preserve correlation.
        if (ownerVal instanceof VersionedString
                || nameVal instanceof VersionedString
                || descVal instanceof VersionedString) {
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
            }
        }
        return common == null ? Set.of() : common;
    }

    private static Object projectVersion(final Object val, final String version) {
        if (val instanceof VersionedString vs) {
            final String s = vs.byVersion().get(version);
            return s != null ? s : UNKNOWN;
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

    private static boolean isConcreteStringValue(final Object val) {
        return val instanceof String || val instanceof VersionedString || val instanceof StringDomain;
    }

    private static boolean isNonHostValue(final Object val) {
        if (val == NON_HOST_GENERATED_OWNER) {
            return true;
        }
        if (val instanceof String s) {
            return isNonHostOwner(s);
        }
        if (val instanceof VersionedString vs) {
            return !vs.byVersion().isEmpty()
                    && vs.byVersion().values().stream().allMatch(AsmEmissionContractScanner::isNonHostOwner);
        }
        if (val instanceof StringDomain domain) {
            return !domain.values().isEmpty()
                    && domain.values().stream().allMatch(AsmEmissionContractScanner::isNonHostOwner);
        }
        return false;
    }

    private static boolean isSyntheticTurboismName(final Object val) {
        if (val instanceof String s) {
            return s.startsWith(TURBOISM_SYNTHETIC_PREFIX);
        }
        if (val instanceof StringDomain domain) {
            return !domain.values().isEmpty()
                    && domain.values().stream().allMatch(s -> s.startsWith(TURBOISM_SYNTHETIC_PREFIX));
        }
        return false;
    }

    private static String formatSiteOperand(final Object val) {
        return val instanceof String s ? s : "?";
    }

    private static Object normalizeArgForContext(final Object val) {
        if (val == null || val == NULL_VALUE) {
            return UNKNOWN;
        }
        if (val instanceof String
                || val instanceof VersionedString
                || val instanceof VersionedBoolean
                || val instanceof StringDomain
                || val == NON_HOST_GENERATED_OWNER
                || val instanceof Type
                || val instanceof ClassTypeValue
                || val instanceof HostBinderRef
                || val instanceof ResolvedSelectorValue) {
            return val;
        }
        return UNKNOWN;
    }

    private static Object joinValues(final Object a, final Object b) {
        if (a == null || a == NULL_VALUE) {
            return b == null ? UNKNOWN : b;
        }
        if (b == null || b == NULL_VALUE) {
            return a;
        }
        if (Objects.equals(a, b)) {
            return a;
        }
        if (a == UNKNOWN || b == UNKNOWN) {
            return UNKNOWN;
        }
        if (a == NON_HOST_GENERATED_OWNER && b == NON_HOST_GENERATED_OWNER) {
            return NON_HOST_GENERATED_OWNER;
        }
        if (a instanceof ClassTypeValue ca && b instanceof ClassTypeValue cb) {
            final Object merged = joinValues(ca.ownerValue(), cb.ownerValue());
            return merged == UNKNOWN ? UNKNOWN : new ClassTypeValue(merged);
        }
        if (a instanceof ResolvedSelectorValue sa && b instanceof ResolvedSelectorValue sb) {
            final Object mergedOwner = joinValues(sa.ownerValue(), sb.ownerValue());
            final Object mergedName = joinValues(sa.memberNameValue(), sb.memberNameValue());
            final Object mergedDesc = joinValues(sa.descriptorValue(), sb.descriptorValue());
            return mergedOwner == UNKNOWN && mergedName == UNKNOWN && mergedDesc == UNKNOWN
                    ? UNKNOWN
                    : new ResolvedSelectorValue(mergedOwner, mergedName, mergedDesc);
        }
        final List<String> aStrings = extractAllStrings(a);
        final List<String> bStrings = extractAllStrings(b);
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
        return HostClassClassifier.defaultPolicy().isHostOwner(owner);
    }

    private static boolean isNonHostOwner(final String owner) {
        return HostClassClassifier.defaultPolicy().isNonHostOwner(owner);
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

    private static Object resolveVerifiedSelector(final String alias, final AnalysisState state) {
        if (!alias.startsWith(VERIFIED_SELECTOR_ALIAS_PREFIX)) {
            return UNKNOWN;
        }
        final int familyEnd = alias.indexOf('.', VERIFIED_SELECTOR_ALIAS_PREFIX.length());
        if (familyEnd <= VERIFIED_SELECTOR_ALIAS_PREFIX.length()) {
            return UNKNOWN;
        }
        final String family = alias.substring(VERIFIED_SELECTOR_ALIAS_PREFIX.length(), familyEnd);
        final Map<String, String> ownerByVersion = new LinkedHashMap<>();
        final Map<String, String> nameByVersion = new LinkedHashMap<>();
        final Map<String, String> descByVersion = new LinkedHashMap<>();
        for (final String version : state.resolver.reviewedVersions()) {
            final Optional<StaticVerificationRecord> recordOpt = loadVerificationRecord(version, family, state);
            if (recordOpt.isEmpty()) {
                continue;
            }
            for (final StaticSelector selector : recordOpt.get().selectors()) {
                if (alias.equals(selector.alias())) {
                    ownerByVersion.put(version, selector.ownerInternalName());
                    nameByVersion.put(version, selector.memberName());
                    descByVersion.put(version, selector.descriptor());
                    break;
                }
            }
        }
        if (ownerByVersion.isEmpty()) {
            return UNKNOWN;
        }
        return new ResolvedSelectorValue(
                new VersionedString(Collections.unmodifiableMap(ownerByVersion)).simplified(),
                new VersionedString(Collections.unmodifiableMap(nameByVersion)).simplified(),
                new VersionedString(Collections.unmodifiableMap(descByVersion)).simplified());
    }

    private static Optional<StaticVerificationRecord> loadVerificationRecord(
            final String version, final String family, final AnalysisState state) {
        final String fileName = "cubism-" + version + "-" + family + ".json";
        final String resourcePath = "META-INF/turboism/verification/" + fileName;
        return state.verificationRecordCache.computeIfAbsent(resourcePath, path -> {
            final byte[] bytes = VerifiedSliceLoaderSupport.readVerificationRecordBytes(path, fileName);
            if (bytes == null) {
                return Optional.empty();
            }
            try {
                return Optional.of(VERIFICATION_RECORD_LOADER.load(bytes, path).record());
            } catch (final IOException | RuntimeException ignored) {
                return Optional.empty();
            }
        });
    }

    private static Object evaluateConcatRecipe(final String recipe, final Object[] dynamicArgs) {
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
        private Deque<Object> stack = new ArrayDeque<>();
        private Map<Integer, Object> locals;
        private Set<String> activeVersions;
        private final Map<Label, Deque<Object>> labelStacks = new HashMap<>();
        private final Map<Label, Map<Integer, Object>> labelLocals = new HashMap<>();
        private final Map<Label, Set<String>> labelVersions = new HashMap<>();
        private boolean afterUnconditionalTerminator;

        StackTrackingMethodVisitor(final AnalysisState state, final Map<Integer, Object> initialLocals) {
            this(state, initialLocals, null);
        }

        StackTrackingMethodVisitor(
                final AnalysisState state,
                final Map<Integer, Object> initialLocals,
                final Set<String> initialActiveVersions) {
            super(Opcodes.ASM9);
            this.state = state;
            this.locals = new HashMap<>(initialLocals);
            this.activeVersions = initialActiveVersions == null ? null : new LinkedHashSet<>(initialActiveVersions);
        }

        protected final Set<String> currentActiveVersions() {
            return activeVersions;
        }

        protected void onMethodCall(
                final int opcode,
                final String owner,
                final String name,
                final String desc,
                final Object receiver,
                final Object[] callArgs) {}

        protected final void push(final Object value) {
            stack.push(value == null ? UNKNOWN : value);
        }

        protected final Object pop() {
            return stack.isEmpty() ? UNKNOWN : stack.pop();
        }

        protected final Object peek() {
            return stack.isEmpty() ? UNKNOWN : stack.peek();
        }

        private void recordBranchState(final Label target, final Set<String> branchVersions) {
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
                labelLocals.put(target, new HashMap<>(locals));
            } else {
                labelLocals.put(target, mergeLocals(existingLocals, locals));
            }

            if (branchVersions == null) {
                labelVersions.remove(target);
            } else if (!labelVersions.containsKey(target)) {
                labelVersions.put(target, new LinkedHashSet<>(branchVersions));
            } else {
                labelVersions.get(target).addAll(branchVersions);
            }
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
            final Deque<Object> incomingStack = labelStacks.get(label);
            final Map<Integer, Object> incomingLocals = labelLocals.get(label);
            final Set<String> incomingVersions = labelVersions.get(label);
            if (afterUnconditionalTerminator) {
                stack = incomingStack != null ? new ArrayDeque<>(incomingStack) : new ArrayDeque<>();
                if (incomingLocals != null) {
                    locals = new HashMap<>(incomingLocals);
                }
                activeVersions = incomingVersions != null ? new LinkedHashSet<>(incomingVersions) : null;
                afterUnconditionalTerminator = false;
            } else {
                if (incomingStack != null && incomingStack.size() == stack.size()) {
                    stack = mergeStacks(stack, incomingStack);
                }
                if (incomingLocals != null) {
                    locals = mergeLocals(locals, incomingLocals);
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
                stack.clear();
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
            stack.clear();
            afterUnconditionalTerminator = true;
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            pop();
            recordBranchState(dflt, activeVersions);
            for (final Label l : labels) {
                recordBranchState(l, activeVersions);
            }
            stack.clear();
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
                    final Object top = pop();
                    push(top);
                    push(top);
                }
                case Opcodes.SWAP -> {
                    final Object top = pop();
                    final Object second = pop();
                    push(top);
                    push(second);
                }
                case Opcodes.RETURN,
                        Opcodes.IRETURN,
                        Opcodes.LRETURN,
                        Opcodes.FRETURN,
                        Opcodes.DRETURN,
                        Opcodes.ARETURN,
                        Opcodes.ATHROW -> {
                    stack.clear();
                    afterUnconditionalTerminator = true;
                }
                default -> {}
            }
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) {
                push(operand);
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            switch (opcode) {
                case Opcodes.ALOAD, Opcodes.ILOAD -> push(locals.getOrDefault(varIndex, UNKNOWN));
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
            }
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (opcode == Opcodes.GETSTATIC) {
                final Object val =
                        "Ljava/lang/String;".equals(descriptor) ? state.getStaticField(owner, name) : UNKNOWN;
                push(val);
            } else if (opcode == Opcodes.GETFIELD) {
                pop();
                final Object val = ("Ljava/lang/String;".equals(descriptor)
                                || "Ljava/lang/Class;".equals(descriptor)
                                || "Z".equals(descriptor))
                        ? state.getInstanceField(owner, name)
                        : UNKNOWN;
                push(val);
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
            for (int i = argc - 1; i >= 0; i--) {
                callArgs[i] = pop();
            }
            final Object receiver = opcode != Opcodes.INVOKESTATIC ? pop() : null;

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
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && VERIFIED_MEMBER_RESOLVER_OWNER.equals(owner)
                    && "verifiedSelector".equals(name)
                    && VERIFIED_SELECTOR_DESC.equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof String alias) {
                returnValue = resolveVerifiedSelector(alias, state);
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && STATIC_SELECTOR_OWNER.equals(owner)
                    && "()Ljava/lang/String;".equals(descriptor)
                    && receiver instanceof ResolvedSelectorValue selector) {
                if ("ownerInternalName".equals(name)) {
                    returnValue = selector.ownerValue();
                } else if ("memberName".equals(name)) {
                    returnValue = selector.memberNameValue();
                } else if ("descriptor".equals(name)) {
                    returnValue = selector.descriptorValue();
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && REQUIREMENTS_OWNER.equals(owner)
                    && "text".equals(name)
                    && "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] != null) {
                returnValue = callArgs[0];
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "java/util/Objects".equals(owner)
                    && "requireNonNull".equals(name)
                    && callArgs.length >= 1
                    && callArgs[0] != null) {
                returnValue = callArgs[0];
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
            } else if (state.knownClasses.contains(owner)
                    && (descriptor.endsWith(")Ljava/lang/String;")
                            || descriptor.endsWith(")Ljava/lang/Class;")
                            || descriptor.endsWith(")" + STATIC_SELECTOR_DESC)
                            || descriptor.endsWith(")Z"))) {
                returnValue = state.getMethodReturn(owner, name, descriptor);
            }
            if (methodType.getReturnType() != Type.VOID_TYPE) {
                push(returnValue);
            }
        }
    }
}
