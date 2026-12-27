package dev.turboism.mapping.verification;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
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
    private static final String HOST_BINDING_TABLE_OWNER = "dev/turboism/mapping/verification/HostBindingTable";
    private static final String BINDING_SPEC_OWNER = "dev/turboism/mapping/verification/HostBindingTable$BindingSpec";
    private static final String BINDING_SPEC_DESC = "Ldev/turboism/mapping/verification/HostBindingTable$BindingSpec;";
    private static final String BASELINE_VALUE_METHOD = "baselineValue";
    private static final String UNIQUE_VALUE_METHOD = "uniqueValue";
    private static final String BASELINE_CLASS_NAME_METHOD = "baselineClassName";
    private static final String CLASS_NAME_METHOD = "className";
    private static final String DESCRIPTOR_METHOD = "descriptor";
    private static final String BASELINE_BINDING_METHOD = "baselineBinding";
    private static final String BINDING_CANDIDATES_METHOD = "bindingCandidates";
    private static final String BASELINE_VALUE_DESC = "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;";
    private static final String BASELINE_BINDING_DESC =
            "(Ljava/lang/String;Ljava/lang/String;)Ldev/turboism/mapping/verification/HostBindingTable$BindingSpec;";
    private static final String BINDING_CANDIDATES_DESC = "(Ljava/lang/String;Ljava/lang/String;)Ljava/util/List;";
    private static final String STRING_CONCAT_FACTORY = "java/lang/invoke/StringConcatFactory";
    private static final String MAKE_CONCAT_WITH_CONSTANTS = "makeConcatWithConstants";
    private static final String VISIT_METHOD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Z)V";
    private static final String VISIT_FIELD_INSN_DESC = "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V";
    private static final String TURBOISM_SYNTHETIC_PREFIX = "turboism$";
    private static final int CONSTANT_FIXPOINT_PASSES = 6;

    private static final List<String> HOST_OWNER_PREFIXES = List.of("com/live2d/", "jp/noids/");
    private static final List<String> NON_HOST_OWNER_PREFIXES = List.of(
            "java/", "javax/", "jdk/", "sun/", "com/sun/", "dev/turboism/", "org/objectweb/asm/", "kotlin/", "[");

    private static final Object UNKNOWN = new Object();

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
        final Map<String, HostBindingTable.BindingSpec> staticBindings = new HashMap<>();
        final Map<String, Object> staticMethodReturns = new HashMap<>();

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

        // Propagate <clinit> static final String and HostBindingTable.BindingSpec constants across classes
        // (including TargetClassTable.baselineValue, HostBindingTable.*, 0-arg *Default() accessors,
        // and StringConcatFactory).
        for (int pass = 0; pass < CONSTANT_FIXPOINT_PASSES; pass++) {
            final int before = staticStrings.size() + staticBindings.size() + staticMethodReturns.size();
            for (final Map.Entry<String, byte[]> entry : classBytesByName.entrySet()) {
                collectClinitConstants(
                        entry.getKey(), entry.getValue(), staticStrings, staticBindings, staticMethodReturns, resolver);
            }
            if (staticStrings.size() + staticBindings.size() + staticMethodReturns.size() == before) {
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
                    staticBindings,
                    staticMethodReturns,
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
            final Map<String, HostBindingTable.BindingSpec> staticBindings,
            final Map<String, Object> staticMethodReturns,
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
                                if ("<clinit>".equals(name)) {
                                    return new StackTrackingMethodVisitor(
                                            staticStrings, staticBindings, staticMethodReturns, resolver) {
                                        @Override
                                        public void visitFieldInsn(
                                                final int opcode,
                                                final String owner,
                                                final String fieldName,
                                                final String fieldDesc) {
                                            if (opcode == Opcodes.PUTSTATIC && internalName.equals(owner)) {
                                                if ("Ljava/lang/String;".equals(fieldDesc)) {
                                                    final Object val = pop();
                                                    if (val instanceof String str) {
                                                        staticStrings.putIfAbsent(owner + "#" + fieldName, str);
                                                    }
                                                    return;
                                                }
                                                if (BINDING_SPEC_DESC.equals(fieldDesc)) {
                                                    final Object val = pop();
                                                    if (val instanceof HostBindingTable.BindingSpec spec) {
                                                        staticBindings.putIfAbsent(owner + "#" + fieldName, spec);
                                                    }
                                                    return;
                                                }
                                            }
                                            super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
                                        }
                                    };
                                }
                                if ((access & Opcodes.ACC_STATIC) != 0
                                        && name.endsWith("Default")
                                        && ("()Ljava/lang/String;".equals(descriptor)
                                                || ("()" + BINDING_SPEC_DESC).equals(descriptor))) {
                                    return new StackTrackingMethodVisitor(
                                            staticStrings, staticBindings, staticMethodReturns, resolver) {
                                        @Override
                                        public void visitInsn(final int opcode) {
                                            if (opcode == Opcodes.ARETURN) {
                                                final Object val = pop();
                                                if (val instanceof String
                                                        || val instanceof HostBindingTable.BindingSpec) {
                                                    staticMethodReturns.putIfAbsent(internalName + "#" + name, val);
                                                }
                                            }
                                            super.visitInsn(opcode);
                                        }
                                    };
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void inspectClassMethods(
            final String internalName,
            final String superName,
            final String unitPath,
            final byte[] bytes,
            final Map<String, String> staticStrings,
            final Map<String, HostBindingTable.BindingSpec> staticBindings,
            final Map<String, Object> staticMethodReturns,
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
                                return new StackTrackingMethodVisitor(
                                        staticStrings, staticBindings, staticMethodReturns, resolver) {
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
                                                && (("visitMethodInsn".equals(name)
                                                                && "visitMethodInsn".equals(methodName))
                                                        || ("visitFieldInsn".equals(name)
                                                                && "visitFieldInsn".equals(methodName)));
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
                                                acc.resolvedHostMembers.add(
                                                        new EmittedMember(kind, targetOwner, targetName, targetDesc));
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
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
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

    private static String evaluateConcatRecipe(final String recipe, final Object[] dynamicArgs) {
        final StringBuilder sb = new StringBuilder();
        int argIdx = 0;
        for (int i = 0; i < recipe.length(); i++) {
            final char c = recipe.charAt(i);
            if (c == '\u0001') {
                if (argIdx >= dynamicArgs.length || !(dynamicArgs[argIdx] instanceof String s)) {
                    return null;
                }
                sb.append(s);
                argIdx++;
            } else if (c == '\u0002') {
                return null;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String resolveHostBindingClassName(final String tableName, final String alias) {
        try {
            return HostBindingTable.className(tableName, alias);
        } catch (final IllegalStateException ignored) {
            return null;
        }
    }

    private static String resolveHostBindingDescriptor(final String tableName, final String id) {
        try {
            return HostBindingTable.descriptor(tableName, id);
        } catch (final IllegalStateException ignored) {
            return null;
        }
    }

    private static HostBindingTable.BindingSpec resolveHostBindingSpec(final String tableName, final String id) {
        try {
            return HostBindingTable.baselineBinding(tableName, id);
        } catch (final IllegalStateException ignored) {
            return null;
        }
    }

    private static List<HostBindingTable.BindingSpec> resolveHostBindingCandidates(
            final String tableName, final String id) {
        try {
            return HostBindingTable.bindingCandidates(tableName, id);
        } catch (final IllegalStateException ignored) {
            return null;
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
    }

    /** Lightweight operand-stack and local-slot string constant propagator for ASM9 bytecode inspection. */
    private static class StackTrackingMethodVisitor extends MethodVisitor {

        private final Map<String, String> staticStrings;
        private final Map<String, HostBindingTable.BindingSpec> staticBindings;
        private final Map<String, Object> staticMethodReturns;
        private final BytecodeContractTable.ReferenceResolver resolver;
        private final Deque<Object> stack = new ArrayDeque<>();
        private final Map<Integer, Object> locals = new HashMap<>();

        StackTrackingMethodVisitor(
                final Map<String, String> staticStrings,
                final Map<String, HostBindingTable.BindingSpec> staticBindings,
                final Map<String, Object> staticMethodReturns,
                final BytecodeContractTable.ReferenceResolver resolver) {
            super(Opcodes.ASM9);
            this.staticStrings = staticStrings;
            this.staticBindings = staticBindings;
            this.staticMethodReturns = staticMethodReturns;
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
            push(value instanceof String || value instanceof Type ? value : UNKNOWN);
        }

        @Override
        public void visitInsn(final int opcode) {
            switch (opcode) {
                case Opcodes.ACONST_NULL,
                        Opcodes.ICONST_M1,
                        Opcodes.ICONST_0,
                        Opcodes.ICONST_1,
                        Opcodes.ICONST_2,
                        Opcodes.ICONST_3,
                        Opcodes.ICONST_4,
                        Opcodes.ICONST_5,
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
                push(UNKNOWN);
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
                final Object val;
                if ("Ljava/lang/String;".equals(descriptor)) {
                    val = staticStrings.get(owner + "#" + name);
                } else if (BINDING_SPEC_DESC.equals(descriptor)) {
                    val = staticBindings.get(owner + "#" + name);
                } else {
                    val = null;
                }
                push(val != null ? val : UNKNOWN);
            } else if (opcode == Opcodes.GETFIELD) {
                pop();
                push(UNKNOWN);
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
                final String folded = evaluateConcatRecipe(recipe, args);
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
                    && HOST_BINDING_TABLE_OWNER.equals(owner)
                    && (BASELINE_CLASS_NAME_METHOD.equals(name) || CLASS_NAME_METHOD.equals(name))
                    && BASELINE_VALUE_DESC.equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] instanceof String tableId
                    && callArgs[1] instanceof String alias) {
                final String resolved = resolveHostBindingClassName(tableId, alias);
                if (resolved != null) {
                    returnValue = resolved;
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && HOST_BINDING_TABLE_OWNER.equals(owner)
                    && DESCRIPTOR_METHOD.equals(name)
                    && BASELINE_VALUE_DESC.equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] instanceof String tableId
                    && callArgs[1] instanceof String id) {
                final String resolved = resolveHostBindingDescriptor(tableId, id);
                if (resolved != null) {
                    returnValue = resolved;
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && HOST_BINDING_TABLE_OWNER.equals(owner)
                    && BASELINE_BINDING_METHOD.equals(name)
                    && BASELINE_BINDING_DESC.equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] instanceof String tableId
                    && callArgs[1] instanceof String id) {
                final HostBindingTable.BindingSpec resolved = resolveHostBindingSpec(tableId, id);
                if (resolved != null) {
                    returnValue = resolved;
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && HOST_BINDING_TABLE_OWNER.equals(owner)
                    && BINDING_CANDIDATES_METHOD.equals(name)
                    && BINDING_CANDIDATES_DESC.equals(descriptor)
                    && callArgs.length == 2
                    && callArgs[0] instanceof String tableId
                    && callArgs[1] instanceof String id) {
                final List<HostBindingTable.BindingSpec> resolved = resolveHostBindingCandidates(tableId, id);
                if (resolved != null) {
                    returnValue = resolved;
                }
            } else if (opcode == Opcodes.INVOKEINTERFACE
                    && "java/util/List".equals(owner)
                    && "get".equals(name)
                    && "(I)Ljava/lang/Object;".equals(descriptor)
                    && receiver instanceof List<?> list
                    && !list.isEmpty()) {
                returnValue = list.get(0);
            } else if (opcode == Opcodes.INVOKESTATIC && callArgs.length == 0) {
                final Object folded = staticMethodReturns.get(owner + "#" + name);
                if (folded != null) {
                    returnValue = folded;
                }
            } else if (opcode == Opcodes.INVOKEVIRTUAL
                    && BINDING_SPEC_OWNER.equals(owner)
                    && "()Ljava/lang/String;".equals(descriptor)
                    && receiver instanceof HostBindingTable.BindingSpec spec) {
                if ("owner".equals(name)) {
                    returnValue = spec.owner();
                } else if ("member".equals(name)) {
                    returnValue = spec.member();
                } else if ("descriptor".equals(name) && spec.descriptor() != null) {
                    returnValue = spec.descriptor();
                }
            } else if (opcode == Opcodes.INVOKESTATIC
                    && "org/objectweb/asm/Type".equals(owner)
                    && "getInternalName".equals(name)
                    && "(Ljava/lang/Class;)Ljava/lang/String;".equals(descriptor)
                    && callArgs.length == 1
                    && callArgs[0] instanceof Type type
                    && type.getSort() == Type.OBJECT) {
                returnValue = type.getInternalName();
            }
            if (methodType.getReturnType() != Type.VOID_TYPE) {
                push(returnValue);
            }
        }
    }
}
