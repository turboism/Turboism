package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * ASM9 bytecode auditor that scans compiled {@code runtime} optimization classes for references to
 * {@code Optimization*HostNames.*} constants and cross-checks observed call sites
 * ({@code visitFieldInsn}, {@code visitMethodInsn}, {@code visitField}, {@code visitMethod},
 * {@code MethodHandles.Lookup}, {@code Class.getDeclared*}, {@code ReflectAccess}, and
 * {@code HostHandles}) against {@code scripts/verification-sources/host-table-member-bindings.json}.
 */
final class OptimizationSidecarCallSiteAuditor {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String OPTIMIZATION_PACKAGE_PREFIX = "dev/turboism/adapter/cubism/optimization/";
    private static final String HOST_NAMES_CLASS_PREFIX = OPTIMIZATION_PACKAGE_PREFIX + "Optimization";
    private static final String HOST_NAMES_CLASS_SUFFIX = "HostNames";
    private static final String METHOD_VISITOR_OWNER = "org/objectweb/asm/MethodVisitor";
    private static final String CLASS_VISITOR_OWNER = "org/objectweb/asm/ClassVisitor";
    private static final String LOOKUP_OWNER = "java/lang/invoke/MethodHandles$Lookup";
    private static final String CLASS_OWNER = "java/lang/Class";
    private static final String REFLECT_ACCESS_SUFFIX = "/ReflectAccess";
    private static final String HOST_HANDLES_SUFFIX = "/HostHandles";
    private static final String VALUE_REF_PREFIX = "@value:";
    private static final String HOST_SYMBOL_REF_PREFIX = "@hostSymbol:";
    private static final String CATALOG_REF_PREFIX = "@";
    private static final String STRING_DESC = "Ljava/lang/String;";
    private static final String CLINIT_METHOD = "<clinit>";
    private static final String MEMBER_KIND_FIELD = "field";
    private static final String MEMBER_KIND_METHOD = "method";
    private static final int MAX_ALIAS_PASSES = 3;

    private static final List<String> HOST_NAME_CLASS_SIMPLE_NAMES = List.of(
            "OptimizationAnimationHostNames",
            "OptimizationAtlasHostNames",
            "OptimizationCommonHostNames",
            "OptimizationDeformHostNames",
            "OptimizationMeshHostNames",
            "OptimizationModelHostNames",
            "OptimizationPersistenceHostNames",
            "OptimizationRenderHostNames");

    private static final Set<String> LOOKUP_FIELD_METHODS = Set.of(
            "findGetter", "findSetter", "findStaticGetter", "findStaticSetter", "findVarHandle", "findStaticVarHandle");
    private static final Set<String> LOOKUP_METHOD_METHODS = Set.of("findVirtual", "findStatic", "findSpecial");
    private static final Set<String> CLASS_FIELD_METHODS = Set.of("getDeclaredField", "getField");
    private static final Set<String> CLASS_METHOD_METHODS = Set.of("getDeclaredMethod", "getMethod");

    private OptimizationSidecarCallSiteAuditor() {}

    /** One cross-consistency mismatch between a compiled optimization call site and the sidecar. */
    record AuditViolation(String callerClass, String callerMethod, String tableName, String key, String detail) {

        String format() {
            return callerClass + "#" + callerMethod + " -> " + tableName + "#" + key + ": " + detail;
        }
    }

    /** Result of auditing compiled optimization classes against the sidecar. */
    record AuditResult(int classesScanned, int callSitesChecked, List<AuditViolation> violations) {

        boolean isSuccess() {
            return violations.isEmpty();
        }

        String formatFailureSummary() {
            final StringBuilder sb = new StringBuilder();
            sb.append("Optimization sidecar call-site audit failed with ")
                    .append(violations.size())
                    .append(" violation(s) across ")
                    .append(classesScanned)
                    .append(" class(es) and ")
                    .append(callSitesChecked)
                    .append(" call site(s):");
            for (final AuditViolation violation : violations) {
                sb.append('\n').append("  - ").append(violation.format());
            }
            return sb.toString();
        }
    }

    private record HostKeyRef(String tableName, String key) {}

    private sealed interface SymVal {
        record HostRef(HostKeyRef ref) implements SymVal {}

        record StrLit(String value) implements SymVal {}

        record Unknown() implements SymVal {}
    }

    private static final SymVal UNKNOWN = new SymVal.Unknown();

    private record ObservedCallSite(
            String callerClass,
            String callerMethod,
            HostKeyRef hostKeyRef,
            String expectedMemberKind,
            String observedOwner,
            String observedDescriptor,
            boolean strictOwnerCheck) {}

    private record SidecarSummary(
            Set<String> kinds,
            Set<String> memberKinds,
            Set<String> owners,
            Set<String> descriptors,
            Set<String> resolvedValues) {}

    /**
     * Audits every {@code .class} file under {@code classesRoot} against the resolved sidecar
     * bindings across {@code reviewedVersions}.
     */
    static AuditResult audit(
            final Path classesRoot,
            final Collection<String> reviewedVersions,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final Path targetClassesDir,
            final Path memberBindingsPath)
            throws IOException {
        final Map<HostKeyRef, SidecarSummary> sidecarSummaries = loadSidecarSummaries(
                reviewedVersions, catalogPath, hostSymbolsPath, targetClassesDir, memberBindingsPath);

        final List<byte[]> classBytesList = loadClassFiles(classesRoot);
        final Map<String, HostKeyRef> hostConstantRefs = new HashMap<>();
        for (final byte[] bytes : classBytesList) {
            extractHostNameConstants(bytes, hostConstantRefs);
        }
        if (hostConstantRefs.isEmpty()) {
            loadClasspathHostNameConstants(hostConstantRefs);
        }

        final Map<String, HostKeyRef> aliasHostRefs = new HashMap<>(hostConstantRefs);
        final Map<String, String> aliasStrings = new HashMap<>();
        collectStaticAliases(classBytesList, aliasHostRefs, aliasStrings);

        final List<ObservedCallSite> callSites = new ArrayList<>();
        for (final byte[] bytes : classBytesList) {
            scanClassCallSites(bytes, aliasHostRefs, aliasStrings, callSites);
        }

        final List<AuditViolation> violations = new ArrayList<>();
        for (final ObservedCallSite site : callSites) {
            validateCallSite(site, sidecarSummaries, violations);
        }
        return new AuditResult(classBytesList.size(), callSites.size(), List.copyOf(violations));
    }

    private static void validateCallSite(
            final ObservedCallSite site,
            final Map<HostKeyRef, SidecarSummary> sidecarSummaries,
            final List<AuditViolation> violations) {
        final SidecarSummary summary = sidecarSummaries.get(site.hostKeyRef());
        if (summary == null) {
            violations.add(new AuditViolation(
                    site.callerClass(),
                    site.callerMethod(),
                    site.hostKeyRef().tableName(),
                    site.hostKeyRef().key(),
                    "referenced Optimization*HostNames key has no sidecar binding"));
            return;
        }
        if (!summary.kinds().contains("member")) {
            violations.add(new AuditViolation(
                    site.callerClass(),
                    site.callerMethod(),
                    site.hostKeyRef().tableName(),
                    site.hostKeyRef().key(),
                    "used as " + site.expectedMemberKind() + " call site but sidecar kind is " + summary.kinds()));
            return;
        }
        if (!summary.memberKinds().contains(site.expectedMemberKind())) {
            violations.add(new AuditViolation(
                    site.callerClass(),
                    site.callerMethod(),
                    site.hostKeyRef().tableName(),
                    site.hostKeyRef().key(),
                    "call site accesses "
                            + site.expectedMemberKind()
                            + " but sidecar declares memberKind "
                            + summary.memberKinds()));
            return;
        }
        if (site.observedDescriptor() != null
                && isConcreteDescriptor(site.observedDescriptor(), site.expectedMemberKind())
                && !summary.descriptors().contains(site.observedDescriptor())) {
            violations.add(new AuditViolation(
                    site.callerClass(),
                    site.callerMethod(),
                    site.hostKeyRef().tableName(),
                    site.hostKeyRef().key(),
                    "call site descriptor '"
                            + site.observedDescriptor()
                            + "' does not match sidecar descriptors "
                            + summary.descriptors()));
        }
        if (site.strictOwnerCheck()
                && site.observedOwner() != null
                && isHostInternalClassName(site.observedOwner())
                && !summary.owners().contains(site.observedOwner())) {
            violations.add(new AuditViolation(
                    site.callerClass(),
                    site.callerMethod(),
                    site.hostKeyRef().tableName(),
                    site.hostKeyRef().key(),
                    "call site owner '"
                            + site.observedOwner()
                            + "' does not match sidecar owners "
                            + summary.owners()));
        }
    }

    private static boolean isConcreteDescriptor(final String desc, final String memberKind) {
        if (desc == null || desc.isBlank()) {
            return false;
        }
        return MEMBER_KIND_METHOD.equals(memberKind)
                ? desc.startsWith("(") && desc.contains(")")
                : !desc.startsWith("(");
    }

    private static boolean isHostInternalClassName(final String owner) {
        return owner.startsWith("com/live2d/") || owner.startsWith("jp/live2d/") || owner.startsWith("jp/noids/");
    }

    private static List<byte[]> loadClassFiles(final Path classesRoot) throws IOException {
        if (!Files.isDirectory(classesRoot)) {
            return List.of();
        }
        final List<Path> classFiles;
        try (Stream<Path> walk = Files.walk(classesRoot)) {
            classFiles = walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".class"))
                    .sorted()
                    .toList();
        }
        final List<byte[]> result = new ArrayList<>(classFiles.size());
        for (final Path classFile : classFiles) {
            result.add(Files.readAllBytes(classFile));
        }
        return result;
    }

    private static void loadClasspathHostNameConstants(final Map<String, HostKeyRef> target) throws IOException {
        final ClassLoader loader = OptimizationSidecarCallSiteAuditor.class.getClassLoader();
        for (final String simpleName : HOST_NAME_CLASS_SIMPLE_NAMES) {
            final String resource = OPTIMIZATION_PACKAGE_PREFIX + simpleName + ".class";
            try (InputStream in = loader.getResourceAsStream(resource)) {
                if (in != null) {
                    extractHostNameConstants(in.readAllBytes(), target);
                }
            }
        }
    }

    private static void extractHostNameConstants(final byte[] classBytes, final Map<String, HostKeyRef> target) {
        final ClassReader reader = new ClassReader(classBytes);
        final String internalName = reader.getClassName();
        if (!internalName.startsWith(HOST_NAMES_CLASS_PREFIX) || !internalName.endsWith(HOST_NAMES_CLASS_SUFFIX)) {
            return;
        }
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!CLINIT_METHOD.equals(name)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            private String prevStringLdc;
                            private String lastStringLdc;

                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (value instanceof String s) {
                                    prevStringLdc = lastStringLdc;
                                    lastStringLdc = s;
                                }
                            }

                            @Override
                            public void visitFieldInsn(
                                    final int opcode,
                                    final String owner,
                                    final String fieldName,
                                    final String fieldDesc) {
                                if (opcode == Opcodes.PUTSTATIC
                                        && internalName.equals(owner)
                                        && STRING_DESC.equals(fieldDesc)
                                        && prevStringLdc != null
                                        && lastStringLdc != null) {
                                    target.put(
                                            internalName + "#" + fieldName,
                                            new HostKeyRef(prevStringLdc + ".json", lastStringLdc));
                                    prevStringLdc = null;
                                    lastStringLdc = null;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void collectStaticAliases(
            final List<byte[]> classBytesList,
            final Map<String, HostKeyRef> aliasHostRefs,
            final Map<String, String> aliasStrings) {
        for (int pass = 0; pass < MAX_ALIAS_PASSES; pass++) {
            final int beforeSize = aliasHostRefs.size() + aliasStrings.size();
            for (final byte[] classBytes : classBytesList) {
                final ClassReader reader = new ClassReader(classBytes);
                final String internalName = reader.getClassName();
                if (internalName.startsWith(HOST_NAMES_CLASS_PREFIX)
                        && internalName.endsWith(HOST_NAMES_CLASS_SUFFIX)) {
                    continue;
                }
                reader.accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!CLINIT_METHOD.equals(name)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private SymVal top = UNKNOWN;

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        top = value instanceof String s ? new SymVal.StrLit(s) : UNKNOWN;
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fieldName,
                                            final String fieldDesc) {
                                        final String fieldKey = owner + "#" + fieldName;
                                        if (opcode == Opcodes.GETSTATIC && STRING_DESC.equals(fieldDesc)) {
                                            final HostKeyRef ref = aliasHostRefs.get(fieldKey);
                                            if (ref != null) {
                                                top = new SymVal.HostRef(ref);
                                                return;
                                            }
                                            final String lit = aliasStrings.get(fieldKey);
                                            top = lit != null ? new SymVal.StrLit(lit) : UNKNOWN;
                                            return;
                                        }
                                        if (opcode == Opcodes.PUTSTATIC
                                                && internalName.equals(owner)
                                                && STRING_DESC.equals(fieldDesc)) {
                                            if (top instanceof SymVal.HostRef hr) {
                                                aliasHostRefs.put(fieldKey, hr.ref());
                                            } else if (top instanceof SymVal.StrLit sl) {
                                                aliasStrings.put(fieldKey, sl.value());
                                            }
                                            top = UNKNOWN;
                                            return;
                                        }
                                        top = UNKNOWN;
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        top = UNKNOWN;
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        top = UNKNOWN;
                                    }

                                    @Override
                                    public void visitInvokeDynamicInsn(
                                            final String mName,
                                            final String mDesc,
                                            final Handle bsm,
                                            final Object... bsmArgs) {
                                        top = UNKNOWN;
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            }
            if (aliasHostRefs.size() + aliasStrings.size() == beforeSize) {
                break;
            }
        }
    }

    private static void scanClassCallSites(
            final byte[] classBytes,
            final Map<String, HostKeyRef> aliasHostRefs,
            final Map<String, String> aliasStrings,
            final List<ObservedCallSite> callSites) {
        final ClassReader reader = new ClassReader(classBytes);
        final String className = reader.getClassName();
        if (className.startsWith(HOST_NAMES_CLASS_PREFIX) && className.endsWith(HOST_NAMES_CLASS_SUFFIX)) {
            return;
        }
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String methodName,
                            final String methodDesc,
                            final String signature,
                            final String[] exceptions) {
                        return new CallSiteMethodVisitor(className, methodName, aliasHostRefs, aliasStrings, callSites);
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static final class CallSiteMethodVisitor extends MethodVisitor {

        private final String className;
        private final String methodName;
        private final Map<String, HostKeyRef> aliasHostRefs;
        private final Map<String, String> aliasStrings;
        private final List<ObservedCallSite> callSites;
        private final Deque<SymVal> stack = new ArrayDeque<>();
        private final Map<Integer, SymVal> locals = new HashMap<>();

        CallSiteMethodVisitor(
                final String className,
                final String methodName,
                final Map<String, HostKeyRef> aliasHostRefs,
                final Map<String, String> aliasStrings,
                final List<ObservedCallSite> callSites) {
            super(Opcodes.ASM9);
            this.className = className;
            this.methodName = methodName;
            this.aliasHostRefs = aliasHostRefs;
            this.aliasStrings = aliasStrings;
            this.callSites = callSites;
        }

        private void push(final SymVal val) {
            stack.push(val);
        }

        private SymVal pop() {
            return stack.isEmpty() ? UNKNOWN : stack.pop();
        }

        @Override
        public void visitLabel(final Label label) {
            stack.clear();
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            stack.clear();
        }

        @Override
        public void visitLdcInsn(final Object value) {
            push(value instanceof String s ? new SymVal.StrLit(s) : UNKNOWN);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            if (opcode == Opcodes.BIPUSH || opcode == Opcodes.SIPUSH) {
                push(UNKNOWN);
            } else if (opcode == Opcodes.NEWARRAY) {
                pop();
                push(UNKNOWN);
            }
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (opcode == Opcodes.NEW) {
                push(UNKNOWN);
            } else if (opcode == Opcodes.ANEWARRAY || opcode == Opcodes.INSTANCEOF) {
                pop();
                push(UNKNOWN);
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            if (opcode >= Opcodes.ILOAD && opcode <= Opcodes.ALOAD) {
                push(opcode == Opcodes.ALOAD ? locals.getOrDefault(varIndex, UNKNOWN) : UNKNOWN);
            } else if (opcode >= Opcodes.ISTORE && opcode <= Opcodes.ASTORE) {
                final SymVal val = pop();
                if (opcode == Opcodes.ASTORE) {
                    locals.put(varIndex, val);
                } else {
                    locals.remove(varIndex);
                }
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode >= Opcodes.ACONST_NULL && opcode <= Opcodes.DCONST_1) {
                push(UNKNOWN);
            } else if (opcode == Opcodes.DUP) {
                final SymVal top = pop();
                push(top);
                push(top);
            } else if (opcode == Opcodes.POP) {
                pop();
            } else if (opcode == Opcodes.POP2) {
                pop();
                pop();
            } else if (opcode == Opcodes.SWAP) {
                final SymVal a = pop();
                final SymVal b = pop();
                push(a);
                push(b);
            } else if (opcode >= Opcodes.IALOAD && opcode <= Opcodes.SALOAD) {
                pop();
                pop();
                push(UNKNOWN);
            } else if (opcode >= Opcodes.IASTORE && opcode <= Opcodes.SASTORE) {
                pop();
                pop();
                pop();
            } else if (opcode == Opcodes.ARRAYLENGTH || (opcode >= Opcodes.I2L && opcode <= Opcodes.I2S)) {
                pop();
                push(UNKNOWN);
            } else if ((opcode >= Opcodes.IADD && opcode <= Opcodes.LXOR)
                    || (opcode >= Opcodes.LCMP && opcode <= Opcodes.DCMPG)) {
                pop();
                pop();
                push(UNKNOWN);
            } else if (opcode >= Opcodes.IRETURN && opcode <= Opcodes.ATHROW) {
                stack.clear();
            }
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (opcode == Opcodes.GETSTATIC) {
                final String key = owner + "#" + name;
                final HostKeyRef ref = aliasHostRefs.get(key);
                if (ref != null) {
                    push(new SymVal.HostRef(ref));
                } else {
                    final String lit = aliasStrings.get(key);
                    push(lit != null ? new SymVal.StrLit(lit) : UNKNOWN);
                }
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
            for (int i = 0; i < methodType.getArgumentTypes().length; i++) {
                pop();
            }
            if (methodType.getReturnType().getSort() != Type.VOID) {
                push(UNKNOWN);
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
            final int argCount = methodType.getArgumentTypes().length;
            final SymVal[] args = new SymVal[argCount];
            for (int i = argCount - 1; i >= 0; i--) {
                args[i] = pop();
            }
            if (opcode != Opcodes.INVOKESTATIC) {
                pop();
            }

            inspectInvocation(owner, name, descriptor, args);

            if (methodType.getReturnType().getSort() != Type.VOID) {
                push(UNKNOWN);
            }
        }

        private void inspectInvocation(
                final String owner, final String name, final String descriptor, final SymVal[] args) {
            if (METHOD_VISITOR_OWNER.equals(owner) && "visitFieldInsn".equals(name) && args.length == 4) {
                recordIfHostRef(args[2], MEMBER_KIND_FIELD, resolveLiteral(args[1]), resolveLiteral(args[3]), false);
                return;
            }
            if (METHOD_VISITOR_OWNER.equals(owner) && "visitMethodInsn".equals(name) && args.length >= 4) {
                recordIfHostRef(args[2], MEMBER_KIND_METHOD, resolveLiteral(args[1]), resolveLiteral(args[3]), false);
                return;
            }
            if (CLASS_VISITOR_OWNER.equals(owner) && "visitField".equals(name) && args.length == 5) {
                recordIfHostRef(args[1], MEMBER_KIND_FIELD, null, resolveLiteral(args[2]), false);
                return;
            }
            if (CLASS_VISITOR_OWNER.equals(owner) && "visitMethod".equals(name) && args.length == 5) {
                recordIfHostRef(args[1], MEMBER_KIND_METHOD, null, resolveLiteral(args[2]), false);
                return;
            }
            if (CLASS_OWNER.equals(owner) && CLASS_FIELD_METHODS.contains(name) && args.length >= 1) {
                recordIfHostRef(args[0], MEMBER_KIND_FIELD, null, null, false);
                return;
            }
            if (CLASS_OWNER.equals(owner) && CLASS_METHOD_METHODS.contains(name) && args.length >= 1) {
                recordIfHostRef(args[0], MEMBER_KIND_METHOD, null, null, false);
                return;
            }
            if (LOOKUP_OWNER.equals(owner) && args.length >= 2) {
                if (LOOKUP_FIELD_METHODS.contains(name)) {
                    recordIfHostRef(args[1], MEMBER_KIND_FIELD, null, null, false);
                } else if (LOOKUP_METHOD_METHODS.contains(name)) {
                    recordIfHostRef(args[1], MEMBER_KIND_METHOD, null, null, false);
                }
                return;
            }
            if ((owner.endsWith(REFLECT_ACCESS_SUFFIX) || owner.endsWith(HOST_HANDLES_SUFFIX)) && args.length >= 2) {
                final String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains(MEMBER_KIND_FIELD) || lower.contains("getter") || lower.contains("setter")) {
                    recordIfHostRef(args[1], MEMBER_KIND_FIELD, null, null, false);
                } else if (lower.contains(MEMBER_KIND_METHOD)
                        || lower.contains("virtual")
                        || lower.contains("static")) {
                    recordIfHostRef(args[1], MEMBER_KIND_METHOD, null, null, false);
                }
            }
        }

        private void recordIfHostRef(
                final SymVal nameVal,
                final String expectedMemberKind,
                final String observedOwner,
                final String observedDescriptor,
                final boolean strictOwnerCheck) {
            if (nameVal instanceof SymVal.HostRef hr) {
                callSites.add(new ObservedCallSite(
                        className,
                        methodName,
                        hr.ref(),
                        expectedMemberKind,
                        observedOwner,
                        observedDescriptor,
                        strictOwnerCheck));
            }
        }

        private static String resolveLiteral(final SymVal val) {
            return val instanceof SymVal.StrLit sl ? sl.value() : null;
        }
    }

    private static Map<HostKeyRef, SidecarSummary> loadSidecarSummaries(
            final Collection<String> reviewedVersions,
            final Path catalogPath,
            final Path hostSymbolsPath,
            final Path targetClassesDir,
            final Path memberBindingsPath)
            throws IOException {
        final JsonNode catalogSymbols = MAPPER.readTree(catalogPath.toFile()).path("symbols");
        final JsonNode hostSymbolsTable = hostSymbolsPath != null ? MAPPER.readTree(hostSymbolsPath.toFile()) : null;
        final JsonNode sidecarTables =
                MAPPER.readTree(memberBindingsPath.toFile()).path("tables");

        final Map<HostKeyRef, SidecarSummary> result = new LinkedHashMap<>();
        final List<Path> optTables;
        try (Stream<Path> stream = Files.list(targetClassesDir)) {
            optTables = stream.filter(p -> {
                        final String fn = p.getFileName().toString();
                        return fn.startsWith("optimization-") && fn.endsWith("-host-names.json");
                    })
                    .sorted()
                    .toList();
        }
        for (final Path tablePath : optTables) {
            final String tableName = tablePath.getFileName().toString();
            final JsonNode tableRoot = MAPPER.readTree(tablePath.toFile());
            final JsonNode sidecarTable = sidecarTables.path(tableName);
            if (!sidecarTable.isObject()) {
                continue;
            }
            final Iterator<Map.Entry<String, JsonNode>> keyIt = sidecarTable.fields();
            while (keyIt.hasNext()) {
                final Map.Entry<String, JsonNode> entry = keyIt.next();
                final String key = entry.getKey();
                final JsonNode spec = entry.getValue();
                final Set<String> kinds = new LinkedHashSet<>();
                final Set<String> memberKinds = new LinkedHashSet<>();
                final Set<String> owners = new LinkedHashSet<>();
                final Set<String> descriptors = new LinkedHashSet<>();
                final Set<String> resolvedVals = new LinkedHashSet<>();

                for (final String version : reviewedVersions) {
                    final Map<String, String> values = resolveTableValues(tableRoot.get("values"), version);
                    final Map<String, String> hostSymbols = hostSymbolsTable != null
                            ? resolveTableValues(hostSymbolsTable.get("values"), version)
                            : Map.of();
                    final String val = values.get(key);
                    if (val != null) {
                        resolvedVals.add(val);
                    }
                    collectResolvedSpec(
                            spec,
                            version,
                            values,
                            hostSymbols,
                            catalogSymbols,
                            kinds,
                            memberKinds,
                            owners,
                            descriptors);
                }
                result.put(
                        new HostKeyRef(tableName, key),
                        new SidecarSummary(
                                Collections.unmodifiableSet(kinds),
                                Collections.unmodifiableSet(memberKinds),
                                Collections.unmodifiableSet(owners),
                                Collections.unmodifiableSet(descriptors),
                                Collections.unmodifiableSet(resolvedVals)));
            }
        }
        return result;
    }

    private static void collectResolvedSpec(
            final JsonNode spec,
            final String version,
            final Map<String, String> values,
            final Map<String, String> hostSymbols,
            final JsonNode catalogSymbols,
            final Set<String> kinds,
            final Set<String> memberKinds,
            final Set<String> owners,
            final Set<String> descriptors) {
        String kind = textOrNull(spec.get("kind"));
        List<String> rawOwners = readOwners(spec);
        String memberKind = textOrNull(spec.get("memberKind"));
        String rawDescriptor = textOrNull(spec.get("descriptor"));

        final JsonNode overrides = spec.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> ov = it.next();
                if (!matchesVersionSpec(version, ov.getKey())) {
                    continue;
                }
                final JsonNode patch = ov.getValue();
                if (patch == null || patch.isNull()) {
                    return;
                }
                if (patch.isTextual()) {
                    rawOwners = List.of(patch.asText());
                } else if (patch.isObject()) {
                    if (patch.has("kind")) {
                        kind = textOrNull(patch.get("kind"));
                    }
                    if (patch.has("owner") || patch.has("owners")) {
                        rawOwners = readOwners(patch);
                    }
                    if (patch.has("memberKind")) {
                        memberKind = textOrNull(patch.get("memberKind"));
                    }
                    if (patch.has("descriptor")) {
                        rawDescriptor = textOrNull(patch.get("descriptor"));
                    }
                }
            }
        }
        if (kind == null && (!rawOwners.isEmpty() || memberKind != null)) {
            kind = "member";
        }
        if (kind != null) {
            kinds.add(kind);
        }
        if (memberKind != null) {
            memberKinds.add(memberKind);
        }
        for (final String rawOwner : rawOwners) {
            final String resolved = resolveOwner(rawOwner, values, hostSymbols, catalogSymbols, version);
            if (resolved != null && !resolved.isBlank()) {
                owners.add(resolved);
            }
        }
        if (rawDescriptor != null && !rawDescriptor.isBlank()) {
            final String resolvedDesc = rawDescriptor.startsWith(VALUE_REF_PREFIX)
                    ? values.get(rawDescriptor.substring(VALUE_REF_PREFIX.length()))
                    : rawDescriptor;
            if (resolvedDesc != null && !resolvedDesc.isBlank()) {
                descriptors.add(resolvedDesc);
            }
        }
        final JsonNode extraDescs = spec.get("additionalDescriptors");
        if (extraDescs != null && extraDescs.isArray()) {
            for (final JsonNode item : extraDescs) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    descriptors.add(item.asText());
                }
            }
        }
        final JsonNode extraKinds = spec.get("additionalMemberKinds");
        if (extraKinds != null && extraKinds.isArray()) {
            for (final JsonNode item : extraKinds) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    memberKinds.add(item.asText());
                }
            }
        }
    }

    private static List<String> readOwners(final JsonNode node) {
        final List<String> owners = new ArrayList<>();
        final String single = textOrNull(node.get("owner"));
        if (single != null && !single.isBlank()) {
            owners.add(single);
        }
        final JsonNode multi = node.get("owners");
        if (multi != null && multi.isArray()) {
            for (final JsonNode item : multi) {
                if (item.isTextual() && !item.asText().isBlank()) {
                    owners.add(item.asText());
                }
            }
        }
        return owners;
    }

    private static String resolveOwner(
            final String rawOwner,
            final Map<String, String> values,
            final Map<String, String> hostSymbols,
            final JsonNode catalogSymbols,
            final String version) {
        if (rawOwner == null || rawOwner.isBlank()) {
            return null;
        }
        if (rawOwner.startsWith(VALUE_REF_PREFIX)) {
            final String val = values.get(rawOwner.substring(VALUE_REF_PREFIX.length()));
            return val == null ? null : normalizeClassName(val);
        }
        if (rawOwner.startsWith(HOST_SYMBOL_REF_PREFIX)) {
            final String val = hostSymbols.get(rawOwner.substring(HOST_SYMBOL_REF_PREFIX.length()));
            return val == null ? null : normalizeClassName(val);
        }
        if (rawOwner.startsWith(CATALOG_REF_PREFIX)) {
            final JsonNode sym = catalogSymbols.get(rawOwner.substring(CATALOG_REF_PREFIX.length()));
            if (sym == null || !sym.isObject()) {
                return null;
            }
            String resolved = textOrNull(sym.get("default"));
            final JsonNode overrides = sym.get("overrides");
            if (overrides != null && overrides.isObject()) {
                final Iterator<Map.Entry<String, JsonNode>> it = overrides.fields();
                while (it.hasNext()) {
                    final Map.Entry<String, JsonNode> ov = it.next();
                    if (matchesVersionSpec(version, ov.getKey())) {
                        resolved = textOrNull(ov.getValue());
                    }
                }
            }
            return resolved == null ? null : normalizeClassName(resolved);
        }
        return normalizeClassName(rawOwner);
    }

    private static String normalizeClassName(final String raw) {
        String s = raw.trim();
        if (s.endsWith(".class")) {
            s = s.substring(0, s.length() - ".class".length());
        }
        if (s.startsWith("L") && s.endsWith(";") && s.length() > 2) {
            s = s.substring(1, s.length() - 1);
        }
        return s.replace('.', '/');
    }

    private static Map<String, String> resolveTableValues(final JsonNode valuesNode, final String version) {
        final Map<String, String> resolved = new LinkedHashMap<>();
        if (valuesNode == null || !valuesNode.isObject()) {
            return resolved;
        }
        final JsonNode defaultNode = valuesNode.get("default");
        if (defaultNode != null && defaultNode.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = defaultNode.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> e = it.next();
                if (e.getValue().isTextual()) {
                    resolved.put(e.getKey(), e.getValue().asText());
                }
            }
        }
        final JsonNode overridesNode = valuesNode.get("overrides");
        if (overridesNode != null && overridesNode.isObject()) {
            final Iterator<Map.Entry<String, JsonNode>> it = overridesNode.fields();
            while (it.hasNext()) {
                final Map.Entry<String, JsonNode> ov = it.next();
                if (!matchesVersionSpec(version, ov.getKey()) || !ov.getValue().isObject()) {
                    continue;
                }
                final Iterator<Map.Entry<String, JsonNode>> fieldIt =
                        ov.getValue().fields();
                while (fieldIt.hasNext()) {
                    final Map.Entry<String, JsonNode> fe = fieldIt.next();
                    if (fe.getValue().isNull()) {
                        resolved.remove(fe.getKey());
                    } else if (fe.getValue().isTextual()) {
                        resolved.put(fe.getKey(), fe.getValue().asText());
                    }
                }
            }
        }
        return resolved;
    }

    private static boolean matchesVersionSpec(final String version, final String spec) {
        final int rangeIdx = spec.indexOf("..");
        if (rangeIdx < 0) {
            return version.equals(spec);
        }
        final String start = spec.substring(0, rangeIdx);
        final String end = spec.substring(rangeIdx + 2);
        return compareVersions(version, start) >= 0 && compareVersions(version, end) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] l = left.split("\\.");
        final String[] r = right.split("\\.");
        final int max = Math.max(l.length, r.length);
        for (int i = 0; i < max; i++) {
            final int lv = i < l.length ? Integer.parseInt(l[i]) : 0;
            final int rv = i < r.length ? Integer.parseInt(r[i]) : 0;
            if (lv != rv) {
                return Integer.compare(lv, rv);
            }
        }
        return 0;
    }

    private static String textOrNull(final JsonNode node) {
        return node == null || node.isNull() || !node.isTextual() ? null : node.asText();
    }
}
