package dev.turboism.mapping.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
 * {@code dev/turboism/adapter/cubism} classes, resolves constant string operands across classes
 * (including {@code TargetClassTable.baselineValue} and {@code StringConcatFactory}), and matches
 * {@code com/live2d/*} / {@code jp/noids/*} targets against the {@code referencedCallees} and
 * {@code referencedFields} declared in each unit's bound {@link BytecodeContractTable.BytecodeContract}.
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
    private static final String HOST_ACCESSOR_FACTORY_OWNER = "dev/turboism/core/reflect/HostAccessorFactory";
    private static final String HIDDEN_CLASS_NAME_METHOD = "hiddenClassName";
    private static final String BASELINE_VALUE_METHOD = "baselineValue";
    private static final String UNIQUE_VALUE_METHOD = "uniqueValue";
    private static final String BASELINE_VALUE_DESC = "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";
    private static final String STRING_CONCAT_FACTORY = "java/lang/invoke/StringConcatFactory";
    private static final String MAKE_CONCAT_WITH_CONSTANTS = "makeConcatWithConstants";
    private static final String VISIT_METHOD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V";
    private static final String VISIT_FIELD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V";
    private static final String TURBOISM_SYNTHETIC_PREFIX = "turboism$";
    private static final int CONSTANT_FIXPOINT_PASSES = 6;
    private static final int HELPER_CALL_SITE_FIXPOINT_PASSES = 3;

    private static final List<String> HOST_OWNER_PREFIXES = List.of("com/live2d/", "jp/noids/");
    private static final List<String> NON_HOST_OWNER_PREFIXES = List.of(
            "java/", "javax/", "jdk/", "sun/", "com/sun/", "dev/turboism/", "org/objectweb/asm/", "kotlin/", "[");

    private static final Object UNKNOWN = new Object();
    private static final int MAX_CALL_SITE_TUPLES = 32;

    /** Sentinel for a dynamically-suffixed string whose literal prefix is provably a non-host owner (e.g. {@code dev/turboism/}). */
    private record NonHostPrefix(String prefix) {}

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
        final Map<String, String> staticStrings = new HashMap<>();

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
                                staticStrings.put(internalName + "#" + name, str);
                            }
                            return null;
                        }
                    },
                    ClassReader.SKIP_CODE | ClassReader.SKIP_FRAMES);

            sourceUnits.put(internalName, resolveSourceUnitPath(classesRoot, classFile, sourceHolder[0]));
        }

        // Propagate <clinit> static final String constants across classes (including TargetClassTable.baselineValue
        // and StringConcatFactory.makeConcatWithConstants).
        for (int pass = 0; pass < CONSTANT_FIXPOINT_PASSES; pass++) {
            final int before = staticStrings.size();
            for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
                collectClinitConstants(entry.getKey(), entry.getValue(), staticStrings, resolver);
            }
            if (staticStrings.size() == before) {
                break;
            }
        }

        // Collect instance final String fields assigned a single constant value in <init>.
        final Map<String, Object> instanceStrings = new HashMap<>();
        for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
            collectInitInstanceStrings(entry.getKey(), entry.getValue(), staticStrings, instanceStrings, resolver);
        }

        // Collect constant String/NonHostPrefix argument tuples passed to private helper methods in scanned classes
        // using a bounded multi-hop fixpoint (e.g. compile -> buildAccessorClass -> emitReadNodeMethod).
        final Map<String, Set<List<Object>>> helperCallSites = new HashMap<>();
        for (int pass = 0; pass < HELPER_CALL_SITE_FIXPOINT_PASSES; pass++) {
            final int beforeCount = countTuples(helperCallSites);
            for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
                collectHelperCallSites(
                        entry.getKey(),
                        entry.getValue(),
                        classBytesByName.keySet(),
                        staticStrings,
                        instanceStrings,
                        helperCallSites,
                        resolver);
            }
            if (countTuples(helperCallSites) == beforeCount) {
                break;
            }
        }

        final Map<String, UnitAccumulator> units = new TreeMap<>();
        for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
            final String internalName = entry.getKey();
            final String unitPath = sourceUnits.get(internalName);
            final UnitAccumulator acc = units.computeIfAbsent(unitPath, ignored -> new UnitAccumulator());
            if (isAsmVisitorSubclass(internalName, superNames)) {
                acc.hasAsmVisitor = true;
            }
            inspectClassMethods(
                    internalName,
                    superNames.get(internalName),
                    unitPath,
                    entry.getValue(),
                    staticStrings,
                    instanceStrings,
                    helperCallSites,
                    resolver,
                    acc);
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

    private static void collectClinitConstants(
            final String internalName,
            final byte[] bytes,
            final Map<String, String> staticStrings,
            final BytecodeContractTable.ReferenceResolver resolver) {
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!"<clinit>".equals(name)) {
                                    return null;
                                }
                                return new StackTrackingMethodVisitor(staticStrings, Map.of(), Map.of(), resolver) {
                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fieldName,
                                            final String fieldDesc) {
                                        if (opcode == Opcodes.PUTSTATIC
                                                && "Ljava/lang/String;".equals(fieldDesc)
                                                && internalName.equals(owner)) {
                                            final Object val = pop();
                                            if (val instanceof String str) {
                                                staticStrings.putIfAbsent(owner + "#" + fieldName, str);
                                            }
                                            return;
                                        }
                                        super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void collectInitInstanceStrings(
            final String internalName,
            final byte[] bytes,
            final Map<String, String> staticStrings,
            final Map<String, Object> instanceStrings,
            final BytecodeContractTable.ReferenceResolver resolver) {
        final Map<String, Object> candidates = new HashMap<>();
        final Set<String> poisoned = new LinkedHashSet<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!"<init>".equals(name)) {
                                    return null;
                                }
                                return new StackTrackingMethodVisitor(staticStrings, Map.of(), Map.of(), resolver) {
                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fieldName,
                                            final String fieldDesc) {
                                        if (opcode == Opcodes.PUTFIELD
                                                && "Ljava/lang/String;".equals(fieldDesc)
                                                && internalName.equals(owner)) {
                                            final Object val = pop();
                                            pop(); // receiver
                                            final String key = owner + "#" + fieldName;
                                            if (val instanceof String || val instanceof NonHostPrefix) {
                                                final Object prev = candidates.putIfAbsent(key, val);
                                                if (prev != null && !prev.equals(val)) {
                                                    poisoned.add(key);
                                                }
                                            } else {
                                                poisoned.add(key);
                                            }
                                            return;
                                        }
                                        super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        for (final Map.Entry<String, Object> entry : candidates.entrySet()) {
            if (!poisoned.contains(entry.getKey())) {
                instanceStrings.put(entry.getKey(), entry.getValue());
            }
        }
    }

    private static int countTuples(final Map<String, Set<List<Object>>> helperCallSites) {
        int total = 0;
        for (final Set<List<Object>> tuples : helperCallSites.values()) {
            total += tuples.size();
        }
        return total;
    }

    private static void collectHelperCallSites(
            final String internalName,
            final byte[] bytes,
            final Set<String> scannedClasses,
            final Map<String, String> staticStrings,
            final Map<String, Object> instanceStrings,
            final Map<String, Set<List<Object>>> helperCallSites,
            final BytecodeContractTable.ReferenceResolver resolver) {
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final boolean isPrivate = (access & Opcodes.ACC_PRIVATE) != 0;
                                final String callerKey = internalName + "#" + name + descriptor;
                                final Set<List<Object>> existingTuples =
                                        isPrivate ? helperCallSites.get(callerKey) : null;
                                if (existingTuples != null && !existingTuples.isEmpty()) {
                                    final List<MethodVisitor> delegates = new ArrayList<>(existingTuples.size());
                                    for (final List<Object> tuple : List.copyOf(existingTuples)) {
                                        delegates.add(createCallSiteCollector(
                                                scannedClasses,
                                                staticStrings,
                                                instanceStrings,
                                                buildParamLocals(access, descriptor, tuple),
                                                helperCallSites,
                                                resolver));
                                    }
                                    return new FanOutMethodVisitor(delegates);
                                }
                                return createCallSiteCollector(
                                        scannedClasses,
                                        staticStrings,
                                        instanceStrings,
                                        Map.of(),
                                        helperCallSites,
                                        resolver);
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static MethodVisitor createCallSiteCollector(
            final Set<String> scannedClasses,
            final Map<String, String> staticStrings,
            final Map<String, Object> instanceStrings,
            final Map<Integer, Object> initialLocals,
            final Map<String, Set<List<Object>>> helperCallSites,
            final BytecodeContractTable.ReferenceResolver resolver) {
        return new StackTrackingMethodVisitor(staticStrings, instanceStrings, initialLocals, resolver) {
            @Override
            protected void onMethodCall(
                    final int opcode,
                    final String owner,
                    final String targetName,
                    final String targetDesc,
                    final Object[] callArgs) {
                if (!scannedClasses.contains(owner) || "<init>".equals(targetName)) {
                    return;
                }
                boolean hasKnownArg = false;
                final List<Object> tuple = new ArrayList<>(callArgs.length);
                for (final Object arg : callArgs) {
                    if (arg instanceof String || arg instanceof NonHostPrefix) {
                        hasKnownArg = true;
                        tuple.add(arg);
                    } else {
                        tuple.add(UNKNOWN);
                    }
                }
                if (!hasKnownArg) {
                    return;
                }
                final String key = owner + "#" + targetName + targetDesc;
                final Set<List<Object>> tuples = helperCallSites.computeIfAbsent(key, ignored -> new LinkedHashSet<>());
                if (tuples.size() < MAX_CALL_SITE_TUPLES) {
                    tuples.add(Collections.unmodifiableList(tuple));
                }
            }
        };
    }

    private static Map<Integer, Object> buildParamLocals(
            final int methodAccess, final String descriptor, final List<Object> argTuple) {
        final Map<Integer, Object> seeded = new HashMap<>();
        int slot = (methodAccess & Opcodes.ACC_STATIC) != 0 ? 0 : 1;
        final Type[] argTypes = Type.getArgumentTypes(descriptor);
        for (int i = 0; i < argTypes.length && i < argTuple.size(); i++) {
            final Object val = argTuple.get(i);
            if (val != UNKNOWN) {
                seeded.put(slot, val);
            }
            slot += argTypes[i].getSize();
        }
        return seeded;
    }

    private static void inspectClassMethods(
            final String internalName,
            final String superName,
            final String unitPath,
            final byte[] bytes,
            final Map<String, String> staticStrings,
            final Map<String, Object> instanceStrings,
            final Map<String, Set<List<Object>>> helperCallSites,
            final BytecodeContractTable.ReferenceResolver resolver,
            final UnitAccumulator acc) {
        final String simpleClassName = simpleName(internalName);
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String methodName,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final boolean isPrivate = (access & Opcodes.ACC_PRIVATE) != 0;
                                final String methodKey = internalName + "#" + methodName + descriptor;
                                final Set<List<Object>> callTuples = isPrivate ? helperCallSites.get(methodKey) : null;
                                if (callTuples != null && !callTuples.isEmpty()) {
                                    // Compare fan-out vs single-pass in scratch accumulators so we never split
                                    // an unresolvable site into multiple unresolvable sites.
                                    final UnitAccumulator fanAcc = new UnitAccumulator();
                                    final UnitAccumulator baseAcc = new UnitAccumulator();
                                    final List<MethodVisitor> delegates = new ArrayList<>(callTuples.size() + 1);
                                    for (final List<Object> tuple : callTuples) {
                                        delegates.add(createInspectionVisitor(
                                                superName,
                                                unitPath,
                                                simpleClassName,
                                                methodName,
                                                staticStrings,
                                                instanceStrings,
                                                buildParamLocals(access, descriptor, tuple),
                                                resolver,
                                                fanAcc));
                                    }
                                    delegates.add(createInspectionVisitor(
                                            superName,
                                            unitPath,
                                            simpleClassName,
                                            methodName,
                                            staticStrings,
                                            instanceStrings,
                                            Map.of(),
                                            resolver,
                                            baseAcc));
                                    return new FanOutMethodVisitor(delegates) {
                                        @Override
                                        public void visitEnd() {
                                            final boolean adoptFanOut = fanAcc.unresolvableSiteCounts.size()
                                                            <= baseAcc.unresolvableSiteCounts.size()
                                                    && (fanAcc.unresolvableSiteCounts.size()
                                                                    < baseAcc.unresolvableSiteCounts.size()
                                                            || fanAcc.resolvedHostMembers.size()
                                                                    > baseAcc.resolvedHostMembers.size());
                                            acc.mergeFrom(adoptFanOut ? fanAcc : baseAcc);
                                        }
                                    };
                                }
                                return createInspectionVisitor(
                                        superName,
                                        unitPath,
                                        simpleClassName,
                                        methodName,
                                        staticStrings,
                                        instanceStrings,
                                        Map.of(),
                                        resolver,
                                        acc);
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static MethodVisitor createInspectionVisitor(
            final String superName,
            final String unitPath,
            final String simpleClassName,
            final String methodName,
            final Map<String, String> staticStrings,
            final Map<String, Object> instanceStrings,
            final Map<Integer, Object> initialLocals,
            final BytecodeContractTable.ReferenceResolver resolver,
            final UnitAccumulator acc) {
        return new StackTrackingMethodVisitor(staticStrings, instanceStrings, initialLocals, resolver) {
            @Override
            protected void onMethodCall(
                    final int opcode,
                    final String owner,
                    final String name,
                    final String desc,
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
                        && (("visitMethodInsn".equals(name) && "visitMethodInsn".equals(methodName))
                                || ("visitFieldInsn".equals(name) && "visitFieldInsn".equals(methodName)));
                if (isSuperPassthrough) {
                    return;
                }

                final boolean isEmitMethod =
                        "visitMethodInsn".equals(name) && VISIT_METHOD_INSN_DESC.equals(desc) && callArgs.length == 5;
                final boolean isEmitField =
                        "visitFieldInsn".equals(name) && VISIT_FIELD_INSN_DESC.equals(desc) && callArgs.length == 4;
                if (!isEmitMethod && !isEmitField) {
                    return;
                }

                if (callArgs[1] instanceof NonHostPrefix) {
                    return;
                }
                final String targetOwner = callArgs[1] instanceof String s ? s : null;
                final String targetName = callArgs[2] instanceof String s ? s : null;
                final String targetDesc = callArgs[3] instanceof String s ? s : null;

                if (targetOwner != null && isNonHostOwner(targetOwner)) {
                    return;
                }
                if (targetName != null && targetName.startsWith(TURBOISM_SYNTHETIC_PREFIX)) {
                    return;
                }
                final String kind = isEmitMethod ? "METHOD" : "FIELD";
                if (targetOwner != null && targetName != null && targetDesc != null) {
                    if (isHostOwner(targetOwner)) {
                        acc.hasEmittedMemberInsn = true;
                        acc.resolvedHostMembers.add(new EmittedMember(kind, targetOwner, targetName, targetDesc));
                    }
                } else {
                    acc.hasEmittedMemberInsn = true;
                    final String siteKey = unitPath
                            + "#"
                            + simpleClassName
                            + "."
                            + methodName
                            + " ["
                            + kind
                            + " owner="
                            + (targetOwner != null ? targetOwner : "?")
                            + " name="
                            + (targetName != null ? targetName : "?")
                            + " desc="
                            + (targetDesc != null ? targetDesc : "?")
                            + "]";
                    acc.unresolvableSiteCounts.merge(siteKey, 1, Integer::sum);
                }
            }
        };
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

    private static String resolveBaselineTableValue(
            final String tableId, final String key, final BytecodeContractTable.ReferenceResolver resolver) {
        final List<String> versions = resolver.reviewedVersions();
        for (int i = versions.size() - 1; i >= 0; i--) {
            final Optional<String> value = resolver.resolveTargetTableValue(tableId, versions.get(i), key);
            if (value.isPresent()) {
                return value.get();
            }
        }
        return null;
    }

    private static Object evaluateConcatRecipe(final String recipe, final Object[] dynamicArgs) {
        final StringBuilder sb = new StringBuilder();
        int argIdx = 0;
        boolean partial = false;
        for (int i = 0; i < recipe.length(); i++) {
            final char c = recipe.charAt(i);
            if (c == '\u0001') {
                if (argIdx < dynamicArgs.length && dynamicArgs[argIdx] instanceof String s) {
                    if (!partial) {
                        sb.append(s);
                    }
                } else {
                    partial = true;
                }
                argIdx++;
            } else if (c == '\u0002') {
                partial = true;
            } else if (!partial) {
                sb.append(c);
            }
        }
        if (!partial) {
            return sb.toString();
        }
        final String prefix = sb.toString();
        if (isNonHostOwner(prefix)) {
            return new NonHostPrefix(prefix);
        }
        return null;
    }

    /** Dispatches every ASM MethodVisitor callback to a list of delegate visitors. */
    private static class FanOutMethodVisitor extends MethodVisitor {
        private final List<MethodVisitor> delegates;

        FanOutMethodVisitor(final List<MethodVisitor> delegates) {
            super(Opcodes.ASM9);
            this.delegates = delegates;
        }

        @Override
        public void visitInsn(final int opcode) {
            for (final MethodVisitor mv : delegates) {
                mv.visitInsn(opcode);
            }
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            for (final MethodVisitor mv : delegates) {
                mv.visitIntInsn(opcode, operand);
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            for (final MethodVisitor mv : delegates) {
                mv.visitVarInsn(opcode, varIndex);
            }
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            for (final MethodVisitor mv : delegates) {
                mv.visitTypeInsn(opcode, type);
            }
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            for (final MethodVisitor mv : delegates) {
                mv.visitFieldInsn(opcode, owner, name, descriptor);
            }
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            for (final MethodVisitor mv : delegates) {
                mv.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            }
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            for (final MethodVisitor mv : delegates) {
                mv.visitInvokeDynamicInsn(name, descriptor, bootstrapMethodHandle, bootstrapMethodArguments);
            }
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            for (final MethodVisitor mv : delegates) {
                mv.visitJumpInsn(opcode, label);
            }
        }

        @Override
        public void visitLdcInsn(final Object value) {
            for (final MethodVisitor mv : delegates) {
                mv.visitLdcInsn(value);
            }
        }
    }

    private static final class UnitAccumulator {
        boolean hasAsmVisitor;
        boolean hasEmittedMemberInsn;
        boolean callsContractLoad;
        boolean callsReviewedShape;
        final Set<String> contractIds = new TreeSet<>();
        final Set<EmittedMember> resolvedHostMembers = new LinkedHashSet<>();
        final Map<String, Integer> unresolvableSiteCounts = new TreeMap<>();

        void mergeFrom(final UnitAccumulator other) {
            hasAsmVisitor |= other.hasAsmVisitor;
            hasEmittedMemberInsn |= other.hasEmittedMemberInsn;
            callsContractLoad |= other.callsContractLoad;
            callsReviewedShape |= other.callsReviewedShape;
            contractIds.addAll(other.contractIds);
            resolvedHostMembers.addAll(other.resolvedHostMembers);
            for (final Map.Entry<String, Integer> e : other.unresolvableSiteCounts.entrySet()) {
                unresolvableSiteCounts.merge(e.getKey(), e.getValue(), Integer::sum);
            }
        }
    }

    /** Lightweight operand-stack and local-slot string constant propagator for ASM9 bytecode inspection. */
    private static class StackTrackingMethodVisitor extends MethodVisitor {

        private final Map<String, String> staticStrings;
        private final Map<String, Object> instanceStrings;
        private final BytecodeContractTable.ReferenceResolver resolver;
        private final Deque<Object> stack = new ArrayDeque<>();
        private final Map<Integer, Object> locals = new HashMap<>();

        StackTrackingMethodVisitor(
                final Map<String, String> staticStrings,
                final Map<String, Object> instanceStrings,
                final Map<Integer, Object> initialLocals,
                final BytecodeContractTable.ReferenceResolver resolver) {
            super(Opcodes.ASM9);
            this.staticStrings = staticStrings;
            this.instanceStrings = instanceStrings;
            this.locals.putAll(initialLocals);
            this.resolver = resolver;
        }

        protected void onMethodCall(
                final int opcode, final String owner, final String name, final String desc, final Object[] callArgs) {}

        protected final void push(final Object value) {
            stack.push(value == null ? UNKNOWN : value);
        }

        protected final Object pop() {
            return stack.isEmpty() ? UNKNOWN : stack.pop();
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            if (opcode == Opcodes.GOTO) {
                stack.clear();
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
            } else {
                pop();
            }
        }

        @Override
        public void visitLdcInsn(final Object value) {
            push(value instanceof String || value instanceof Type || value instanceof Integer ? value : UNKNOWN);
        }

        @Override
        public void visitInsn(final int opcode) {
            switch (opcode) {
                case Opcodes.ICONST_M1 -> push(-1);
                case Opcodes.ICONST_0 -> push(0);
                case Opcodes.ICONST_1 -> push(1);
                case Opcodes.ICONST_2 -> push(2);
                case Opcodes.ICONST_3 -> push(3);
                case Opcodes.ICONST_4 -> push(4);
                case Opcodes.ICONST_5 -> push(5);
                case Opcodes.ACONST_NULL,
                        Opcodes.LCONST_0,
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
                        Opcodes.ATHROW -> stack.clear();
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
                case Opcodes.ALOAD -> push(locals.getOrDefault(varIndex, UNKNOWN));
                case Opcodes.ILOAD, Opcodes.LLOAD, Opcodes.FLOAD, Opcodes.DLOAD -> push(UNKNOWN);
                case Opcodes.ASTORE -> locals.put(varIndex, pop());
                case Opcodes.ISTORE, Opcodes.LSTORE, Opcodes.FSTORE, Opcodes.DSTORE -> pop();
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
                final String val =
                        "Ljava/lang/String;".equals(descriptor) ? staticStrings.get(owner + "#" + name) : null;
                push(val != null ? val : UNKNOWN);
            } else if (opcode == Opcodes.GETFIELD) {
                pop();
                final Object val =
                        "Ljava/lang/String;".equals(descriptor) ? instanceStrings.get(owner + "#" + name) : null;
                push(val != null ? val : UNKNOWN);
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
                final Object folded = evaluateConcatRecipe(recipe, args);
                if (folded != null) {
                    result = folded;
                }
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
            final Object receiver = opcode != Opcodes.INVOKESTATIC ? pop() : UNKNOWN;

            onMethodCall(opcode, owner, name, descriptor, callArgs);

            Object returnValue = UNKNOWN;
            if (opcode == Opcodes.INVOKESTATIC
                    && (TARGET_CLASS_TABLE_OWNER.equals(owner) || REVIEWED_RESOURCE_TABLE_OWNER.equals(owner))
                    && (BASELINE_VALUE_METHOD.equals(name) || UNIQUE_VALUE_METHOD.equals(name))
                    && BASELINE_VALUE_DESC.equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] instanceof String tableId
                    && callArgs[1] instanceof String key) {
                final String resolved = resolveBaselineTableValue(tableId, key, resolver);
                if (resolved != null) {
                    returnValue = resolved;
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && HOST_ACCESSOR_FACTORY_OWNER.equals(owner)
                    && HIDDEN_CLASS_NAME_METHOD.equals(name)) {
                returnValue = new NonHostPrefix("dev/turboism/hidden/");
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getInternalName".equals(name)
                    && "(Ljava/lang/Class;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof Type type
                    && type.getSort() == Type.OBJECT) {
                returnValue = type.getInternalName();
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getDescriptor".equals(name)
                    && "(Ljava/lang/Class;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof Type type) {
                returnValue = type.getDescriptor();
            } else if ("java/lang/String".equals(owner)) {
                if ("substring".equals(name)
                        && "(I)Ljava/lang/String;".equals(descriptor)
                        && receiver instanceof String s
                        && callArgs.length == 1
                        && callArgs[0] instanceof Integer begin
                        && begin >= 0
                        && begin <= s.length()) {
                    returnValue = s.substring(begin);
                } else if ("substring".equals(name)
                        && "(II)Ljava/lang/String;".equals(descriptor)
                        && receiver instanceof String s
                        && callArgs.length == 2
                        && callArgs[0] instanceof Integer begin
                        && callArgs[1] instanceof Integer end
                        && begin >= 0
                        && end >= begin
                        && end <= s.length()) {
                    returnValue = s.substring(begin, end);
                } else if ("replace".equals(name)
                        && "(CC)Ljava/lang/String;".equals(descriptor)
                        && callArgs.length == 2
                        && callArgs[0] instanceof Integer oldChar
                        && callArgs[1] instanceof Integer newChar) {
                    if (receiver instanceof String s) {
                        returnValue = s.replace((char) oldChar.intValue(), (char) newChar.intValue());
                    } else if (receiver instanceof NonHostPrefix nhp) {
                        final String replaced =
                                nhp.prefix().replace((char) oldChar.intValue(), (char) newChar.intValue());
                        if (isNonHostOwner(replaced)) {
                            returnValue = new NonHostPrefix(replaced);
                        }
                    }
                } else if ("replace".equals(name)
                        && "(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Ljava/lang/String;".equals(descriptor)
                        && receiver instanceof String s
                        && callArgs.length == 2
                        && callArgs[0] instanceof String target
                        && callArgs[1] instanceof String replacement) {
                    returnValue = s.replace(target, replacement);
                } else if ("concat".equals(name)
                        && "(Ljava/lang/String;)Ljava/lang/String;".equals(descriptor)
                        && receiver instanceof String s
                        && callArgs.length == 1
                        && callArgs[0] instanceof String suffix) {
                    returnValue = s.concat(suffix);
                }
            }
            if (methodType.getReturnType() != Type.VOID_TYPE) {
                push(returnValue);
            }
        }
    }
}
