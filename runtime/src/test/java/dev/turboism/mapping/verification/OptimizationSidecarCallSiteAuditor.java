package dev.turboism.mapping.verification;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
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
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * ASM bytecode auditor that cross-checks compiled optimization classes' usage of
 * {@code Optimization*HostNames} constants against {@code host-table-member-bindings.json}.
 *
 * <p>Tracks {@code GETSTATIC Optimization*HostNames.<FIELD>}, generated accessor methods, and
 * {@code <clinit>} static-field aliases into ASM {@code visitFieldInsn}/{@code visitMethodInsn}
 * calls and {@code HostHandles}/{@code ReflectAccess}/{@code MethodHandles.Lookup}/{@code Class}
 * reflection lookups, verifying that observed {@code memberKind} and statically-known descriptors
 * match the sidecar declarations.</p>
 */
final class OptimizationSidecarCallSiteAuditor {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String OPTIMIZATION_PREFIX = "dev/turboism/adapter/cubism/optimization/";
    private static final String TARGET_CLASS_TABLE = "dev/turboism/adapter/cubism/optimization/TargetClassTable";

    private OptimizationSidecarCallSiteAuditor() {}

    record SidecarKey(String tableName, String key) {
        String id() {
            return tableName + "#" + key;
        }
    }

    record SidecarMemberSpec(Set<String> memberKinds, Set<String> descriptors, boolean isMember) {}

    record CallSiteMismatch(String callerClass, String callerMethod, String entryId, String detail) {
        String format() {
            return callerClass + "." + callerMethod + " [" + entryId + "]: " + detail;
        }
    }

    record AuditResult(int classesScanned, int callSitesChecked, List<CallSiteMismatch> mismatches) {
        boolean isSuccess() {
            return mismatches.isEmpty();
        }

        String formatFailureSummary() {
            if (isSuccess()) {
                return "Optimization sidecar call-site audit passed ("
                        + classesScanned
                        + " classes, "
                        + callSitesChecked
                        + " call sites checked).";
            }
            final StringBuilder sb = new StringBuilder();
            sb.append("Optimization sidecar call-site audit failed with ")
                    .append(mismatches.size())
                    .append(" mismatch(es) across ")
                    .append(classesScanned)
                    .append(" class(es) and ")
                    .append(callSitesChecked)
                    .append(" call site(s):");
            for (final CallSiteMismatch mismatch : mismatches) {
                sb.append("\n  - ").append(mismatch.format());
            }
            return sb.toString();
        }
    }

    /**
     * Audits compiled optimization classes under {@code classesRoot} against the sidecar manifest
     * and target-class JSON tables under {@code targetClassesDir}.
     */
    static AuditResult auditCompiledClasses(
            final Path classesRoot, final Path memberBindingsPath, final Path targetClassesDir) throws IOException {
        final Map<String, byte[]> classBytes = new LinkedHashMap<>();
        final Path optDir = classesRoot.resolve(OPTIMIZATION_PREFIX);
        if (Files.isDirectory(optDir)) {
            try (Stream<Path> walk = Files.walk(optDir)) {
                final List<Path> classFiles = walk.filter(p -> Files.isRegularFile(p)
                                && p.getFileName().toString().endsWith(".class"))
                        .sorted()
                        .toList();
                for (final Path classFile : classFiles) {
                    final String rel =
                            classesRoot.relativize(classFile).toString().replace('\\', '/');
                    final String internalName = rel.substring(0, rel.length() - ".class".length());
                    classBytes.put(internalName, Files.readAllBytes(classFile));
                }
            }
        }
        return auditClassBytes(classBytes, memberBindingsPath, targetClassesDir);
    }

    /**
     * Audits an in-memory map of internal class names to class bytecode against the sidecar
     * manifest and optional target-class JSON tables.
     */
    static AuditResult auditClassBytes(
            final Map<String, byte[]> classBytes, final Path memberBindingsPath, final Path targetClassesDir)
            throws IOException {
        final Map<SidecarKey, SidecarMemberSpec> sidecarSpecs = loadSidecarSpecs(memberBindingsPath, targetClassesDir);

        // Phase 1: Discover generated Optimization*HostNames static fields and accessor methods.
        final Map<String, SidecarKey> fieldToKey = new HashMap<>();
        final Map<String, SidecarKey> methodToKey = new HashMap<>();
        for (final Map.Entry<String, byte[]> entry : classBytes.entrySet()) {
            if (isGeneratedHostNamesClass(entry.getKey())) {
                discoverHostNameBindings(entry.getValue(), fieldToKey, methodToKey);
            }
        }

        // Phase 2: Propagate <clinit> static-field aliases across classes (2 passes for chained aliases).
        for (int pass = 0; pass < 2; pass++) {
            for (final byte[] bytes : classBytes.values()) {
                propagateStaticAliases(bytes, fieldToKey, methodToKey);
            }
        }

        // Phase 3: Scan methods for field/method bytecode emitters and reflection/handle lookups.
        final List<CallSiteMismatch> mismatches = new ArrayList<>();
        final int[] callSitesChecked = {0};
        for (final Map.Entry<String, byte[]> entry : classBytes.entrySet()) {
            if (isGeneratedHostNamesClass(entry.getKey())) {
                continue;
            }
            callSitesChecked[0] += auditClass(entry.getValue(), fieldToKey, methodToKey, sidecarSpecs, mismatches);
        }
        return new AuditResult(classBytes.size(), callSitesChecked[0], List.copyOf(mismatches));
    }

    private static boolean isGeneratedHostNamesClass(final String internalName) {
        return internalName.endsWith("HostNames");
    }

    private record PendingMethodAccessor(String methodKey, String valueKey) {}

    private static void discoverHostNameBindings(
            final byte[] classBytes,
            final Map<String, SidecarKey> fieldToKey,
            final Map<String, SidecarKey> methodToKey) {
        final String[] classNameHolder = {null};
        final String[] tableNameHolder = {null};
        final List<PendingMethodAccessor> pendingMethods = new ArrayList<>();

        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(
                                    final int version,
                                    final int access,
                                    final String name,
                                    final String signature,
                                    final String superName,
                                    final String[] interfaces) {
                                classNameHolder[0] = name;
                            }

                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final String className = classNameHolder[0];
                                if ("<clinit>".equals(name)) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        private final Deque<String> strings = new ArrayDeque<>();
                                        private SidecarKey pending;

                                        @Override
                                        public void visitLdcInsn(final Object value) {
                                            if (value instanceof String s) {
                                                strings.push(s);
                                                if (tableNameHolder[0] == null
                                                        && s.startsWith("optimization-")
                                                        && s.endsWith("-host-names")) {
                                                    tableNameHolder[0] = s;
                                                }
                                            }
                                        }

                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String owner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean isInterface) {
                                            if (TARGET_CLASS_TABLE.equals(owner)
                                                    && ("baselineValue".equals(mName) || "value".equals(mName))) {
                                                final String key = strings.isEmpty() ? null : strings.pop();
                                                final String table = strings.isEmpty() ? null : strings.pop();
                                                if (table != null && key != null) {
                                                    pending = new SidecarKey(table + ".json", key);
                                                }
                                            }
                                        }

                                        @Override
                                        public void visitFieldInsn(
                                                final int opcode,
                                                final String owner,
                                                final String fName,
                                                final String fDesc) {
                                            if (opcode == Opcodes.PUTSTATIC
                                                    && owner.equals(className)
                                                    && pending != null) {
                                                fieldToKey.put(owner + "." + fName, pending);
                                                pending = null;
                                            }
                                        }
                                    };
                                }
                                if ("distinctValues".equals(name)) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitLdcInsn(final Object value) {
                                            if (tableNameHolder[0] == null
                                                    && value instanceof String s
                                                    && s.startsWith("optimization-")
                                                    && s.endsWith("-host-names")) {
                                                tableNameHolder[0] = s;
                                            }
                                        }
                                    };
                                }
                                if ((access & Opcodes.ACC_STATIC) != 0
                                        && "Ljava/lang/String;"
                                                .equals(Type.getReturnType(descriptor)
                                                        .getDescriptor())) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        private final List<String> ldcStrings = new ArrayList<>();
                                        private boolean callsTable;

                                        @Override
                                        public void visitLdcInsn(final Object value) {
                                            if (value instanceof String s) {
                                                ldcStrings.add(s);
                                            }
                                        }

                                        @Override
                                        public void visitMethodInsn(
                                                final int opcode,
                                                final String owner,
                                                final String mName,
                                                final String mDesc,
                                                final boolean isInterface) {
                                            if (TARGET_CLASS_TABLE.equals(owner)
                                                    || (owner.equals(className) && "distinctValues".equals(mName))) {
                                                callsTable = true;
                                            }
                                        }

                                        @Override
                                        public void visitEnd() {
                                            if (callsTable && !ldcStrings.isEmpty()) {
                                                final String key = ldcStrings.get(ldcStrings.size() - 1);
                                                if (key != null) {
                                                    pendingMethods.add(new PendingMethodAccessor(
                                                            className + "." + name + descriptor, key));
                                                }
                                            }
                                        }
                                    };
                                }
                                return null;
                            }

                            @Override
                            public void visitEnd() {
                                final String tableName = tableNameHolder[0];
                                if (tableName == null) {
                                    return;
                                }
                                for (final PendingMethodAccessor accessor : pendingMethods) {
                                    if (!accessor.valueKey().equals(tableName)) {
                                        methodToKey.put(
                                                accessor.methodKey(),
                                                new SidecarKey(tableName + ".json", accessor.valueKey()));
                                    }
                                }
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static void propagateStaticAliases(
            final byte[] classBytes,
            final Map<String, SidecarKey> fieldToKey,
            final Map<String, SidecarKey> methodToKey) {
        final String[] classNameHolder = {null};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(
                                    final int version,
                                    final int access,
                                    final String name,
                                    final String signature,
                                    final String superName,
                                    final String[] interfaces) {
                                classNameHolder[0] = name;
                            }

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
                                final String className = classNameHolder[0];
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private SidecarKey lastRef;

                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fName,
                                            final String fDesc) {
                                        if (opcode == Opcodes.GETSTATIC) {
                                            lastRef = fieldToKey.get(owner + "." + fName);
                                        } else if (opcode == Opcodes.PUTSTATIC && owner.equals(className)) {
                                            if (lastRef != null) {
                                                fieldToKey.putIfAbsent(owner + "." + fName, lastRef);
                                            }
                                            lastRef = null;
                                        } else {
                                            lastRef = null;
                                        }
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String mName,
                                            final String mDesc,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC) {
                                            final SidecarKey fromMethod = methodToKey.get(owner + "." + mName + mDesc);
                                            if (fromMethod != null) {
                                                lastRef = fromMethod;
                                            }
                                        } else {
                                            lastRef = null;
                                        }
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode != Opcodes.DUP) {
                                            lastRef = null;
                                        }
                                    }

                                    @Override
                                    public void visitIntInsn(final int opcode, final int operand) {
                                        lastRef = null;
                                    }

                                    @Override
                                    public void visitVarInsn(final int opcode, final int varIndex) {
                                        lastRef = null;
                                    }

                                    @Override
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        lastRef = null;
                                    }

                                    @Override
                                    public void visitJumpInsn(final int opcode, final Label label) {
                                        lastRef = null;
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private record TrackedValue(SidecarKey sidecarKey, String literal) {
        static final TrackedValue UNKNOWN = new TrackedValue(null, null);

        static TrackedValue ofKey(final SidecarKey key) {
            return new TrackedValue(key, null);
        }

        static TrackedValue ofLiteral(final String literal) {
            return new TrackedValue(null, literal);
        }
    }

    private static int auditClass(
            final byte[] classBytes,
            final Map<String, SidecarKey> fieldToKey,
            final Map<String, SidecarKey> methodToKey,
            final Map<SidecarKey, SidecarMemberSpec> sidecarSpecs,
            final List<CallSiteMismatch> mismatches) {
        final String[] classNameHolder = {null};
        final int[] checked = {0};
        new ClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public void visit(
                                    final int version,
                                    final int access,
                                    final String name,
                                    final String signature,
                                    final String superName,
                                    final String[] interfaces) {
                                classNameHolder[0] = name;
                            }

                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String methodName,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final String className = classNameHolder[0];
                                return new MethodVisitor(Opcodes.ASM9) {
                                    private final Deque<TrackedValue> stack = new ArrayDeque<>();
                                    private final Map<Integer, TrackedValue> locals = new HashMap<>();

                                    @Override
                                    public void visitLabel(final Label label) {
                                        // Conservative reset of operand stack at basic block boundaries.
                                        stack.clear();
                                    }

                                    @Override
                                    public void visitLdcInsn(final Object value) {
                                        stack.push(
                                                value instanceof String s
                                                        ? TrackedValue.ofLiteral(s)
                                                        : TrackedValue.UNKNOWN);
                                    }

                                    @Override
                                    public void visitFieldInsn(
                                            final int op, final String owner, final String name, final String desc) {
                                        if (op == Opcodes.GETSTATIC) {
                                            final SidecarKey ref = fieldToKey.get(owner + "." + name);
                                            stack.push(ref != null ? TrackedValue.ofKey(ref) : TrackedValue.UNKNOWN);
                                        } else if (op == Opcodes.GETFIELD) {
                                            popSafe(stack);
                                            stack.push(TrackedValue.UNKNOWN);
                                        } else if (op == Opcodes.PUTSTATIC) {
                                            popSafe(stack);
                                        } else if (op == Opcodes.PUTFIELD) {
                                            popSafe(stack);
                                            popSafe(stack);
                                        }
                                    }

                                    @Override
                                    public void visitVarInsn(final int op, final int varIndex) {
                                        if (op == Opcodes.ALOAD) {
                                            stack.push(locals.getOrDefault(varIndex, TrackedValue.UNKNOWN));
                                        } else if (op == Opcodes.ASTORE) {
                                            locals.put(varIndex, popSafe(stack));
                                        } else if (op >= Opcodes.ILOAD && op <= Opcodes.DLOAD) {
                                            stack.push(TrackedValue.UNKNOWN);
                                        } else if (op >= Opcodes.ISTORE && op <= Opcodes.DSTORE) {
                                            popSafe(stack);
                                            locals.remove(varIndex);
                                        }
                                    }

                                    @Override
                                    public void visitInsn(final int op) {
                                        if (op == Opcodes.DUP) {
                                            final TrackedValue top =
                                                    stack.isEmpty() ? TrackedValue.UNKNOWN : stack.peek();
                                            stack.push(top);
                                        } else if (op == Opcodes.POP) {
                                            popSafe(stack);
                                        } else if (op == Opcodes.ACONST_NULL
                                                || (op >= Opcodes.ICONST_M1 && op <= Opcodes.DCONST_1)) {
                                            stack.push(TrackedValue.UNKNOWN);
                                        } else if (op == Opcodes.ATHROW
                                                || (op >= Opcodes.IRETURN && op <= Opcodes.RETURN)) {
                                            stack.clear();
                                        }
                                    }

                                    @Override
                                    public void visitIntInsn(final int op, final int operand) {
                                        if (op == Opcodes.BIPUSH || op == Opcodes.SIPUSH) {
                                            stack.push(TrackedValue.UNKNOWN);
                                        }
                                    }

                                    @Override
                                    public void visitTypeInsn(final int op, final String type) {
                                        if (op == Opcodes.NEW) {
                                            stack.push(TrackedValue.UNKNOWN);
                                        }
                                    }

                                    @Override
                                    public void visitJumpInsn(final int op, final Label label) {
                                        stack.clear();
                                    }

                                    @Override
                                    public void visitTableSwitchInsn(
                                            final int min, final int max, final Label dflt, final Label... labels) {
                                        stack.clear();
                                    }

                                    @Override
                                    public void visitLookupSwitchInsn(
                                            final Label dflt, final int[] keys, final Label[] labels) {
                                        stack.clear();
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int op,
                                            final String owner,
                                            final String name,
                                            final String desc,
                                            final boolean isInterface) {
                                        final Type[] argTypes = Type.getArgumentTypes(desc);
                                        final TrackedValue[] args = new TrackedValue[argTypes.length];
                                        for (int i = argTypes.length - 1; i >= 0; i--) {
                                            args[i] = popSafe(stack);
                                        }
                                        if (op != Opcodes.INVOKESTATIC) {
                                            popSafe(stack); // receiver
                                        }

                                        checked[0] += checkCallSite(
                                                className, methodName, owner, name, args, sidecarSpecs, mismatches);

                                        final Type ret = Type.getReturnType(desc);
                                        if (ret.getSort() != Type.VOID) {
                                            final SidecarKey fromMethod = op == Opcodes.INVOKESTATIC
                                                    ? methodToKey.get(owner + "." + name + desc)
                                                    : null;
                                            stack.push(
                                                    fromMethod != null
                                                            ? TrackedValue.ofKey(fromMethod)
                                                            : TrackedValue.UNKNOWN);
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return checked[0];
    }

    private static int checkCallSite(
            final String callerClass,
            final String callerMethod,
            final String callOwner,
            final String callName,
            final TrackedValue[] args,
            final Map<SidecarKey, SidecarMemberSpec> sidecarSpecs,
            final List<CallSiteMismatch> mismatches) {
        // 1. ASM MethodVisitor.visitFieldInsn(opcode, owner, name, descriptor)
        if ("visitFieldInsn".equals(callName) && args.length == 4) {
            return verifyObservedCall(
                    callerClass,
                    callerMethod,
                    args[2].sidecarKey(),
                    "field",
                    args[3].literal(),
                    sidecarSpecs,
                    mismatches);
        }
        // 2. ASM MethodVisitor.visitMethodInsn(opcode, owner, name, descriptor[, isInterface])
        if ("visitMethodInsn".equals(callName) && (args.length == 4 || args.length == 5)) {
            return verifyObservedCall(
                    callerClass,
                    callerMethod,
                    args[2].sidecarKey(),
                    "method",
                    args[3].literal(),
                    sidecarSpecs,
                    mismatches);
        }
        // 3. Reflection & MethodHandle lookups
        final String observedKind = classifyReflectionLookup(callOwner, callName, args.length);
        if (observedKind != null) {
            final int nameArgIndex = reflectionNameArgIndex(callOwner, callName);
            if (nameArgIndex >= 0 && nameArgIndex < args.length) {
                return verifyObservedCall(
                        callerClass,
                        callerMethod,
                        args[nameArgIndex].sidecarKey(),
                        observedKind,
                        null,
                        sidecarSpecs,
                        mismatches);
            }
        }
        return 0;
    }

    private static String classifyReflectionLookup(final String owner, final String name, final int argCount) {
        if (owner.endsWith("/HostHandles")) {
            if ("field".equals(name) || "staticField".equals(name) || "optionalField".equals(name)) {
                return "field";
            }
            if ("virtual".equals(name)
                    || "staticMethod".equals(name)
                    || "method".equals(name)
                    || "optionalMethod".equals(name)) {
                return "method";
            }
        }
        if (owner.endsWith("/ReflectAccess")) {
            if ("declaredField".equals(name) || "publicField".equals(name)) {
                return "field";
            }
            if ("declaredMethod".equals(name) || "publicMethod".equals(name)) {
                return "method";
            }
        }
        if ("java/lang/Class".equals(owner)) {
            if (("getDeclaredField".equals(name) || "getField".equals(name)) && argCount == 1) {
                return "field";
            }
            if (("getDeclaredMethod".equals(name) || "getMethod".equals(name)) && argCount == 2) {
                return "method";
            }
        }
        if ("java/lang/invoke/MethodHandles$Lookup".equals(owner)) {
            if ("findGetter".equals(name)
                    || "findStaticGetter".equals(name)
                    || "findSetter".equals(name)
                    || "findStaticSetter".equals(name)) {
                return "field";
            }
            if ("findVirtual".equals(name) || "findStatic".equals(name)) {
                return "method";
            }
        }
        return null;
    }

    private static int reflectionNameArgIndex(final String owner, final String name) {
        if ("java/lang/Class".equals(owner)) {
            return 0;
        }
        return 1;
    }

    private static int verifyObservedCall(
            final String callerClass,
            final String callerMethod,
            final SidecarKey sidecarKey,
            final String observedKind,
            final String observedDescriptor,
            final Map<SidecarKey, SidecarMemberSpec> sidecarSpecs,
            final List<CallSiteMismatch> mismatches) {
        if (sidecarKey == null) {
            return 0;
        }
        final SidecarMemberSpec spec = sidecarSpecs.get(sidecarKey);
        if (spec == null || !spec.isMember()) {
            return 0;
        }
        if (!spec.memberKinds().isEmpty() && !spec.memberKinds().contains(observedKind)) {
            mismatches.add(new CallSiteMismatch(
                    callerClass,
                    callerMethod,
                    sidecarKey.id(),
                    "call site uses constant as '" + observedKind + "' but sidecar declares " + spec.memberKinds()));
        }
        if (observedDescriptor != null
                && !observedDescriptor.isBlank()
                && (HostTableJarVerifier.isValidMethodDescriptor(observedDescriptor)
                        || HostTableJarVerifier.isValidFieldDescriptor(observedDescriptor))
                && !spec.descriptors().isEmpty()
                && !spec.descriptors().contains(observedDescriptor)) {
            mismatches.add(new CallSiteMismatch(
                    callerClass,
                    callerMethod,
                    sidecarKey.id(),
                    "call site passes descriptor '"
                            + observedDescriptor
                            + "' which is not in sidecar descriptors "
                            + spec.descriptors()));
        }
        return 1;
    }

    private static TrackedValue popSafe(final Deque<TrackedValue> stack) {
        return stack.isEmpty() ? TrackedValue.UNKNOWN : stack.pop();
    }

    private static Map<SidecarKey, SidecarMemberSpec> loadSidecarSpecs(
            final Path memberBindingsPath, final Path targetClassesDir) throws IOException {
        final JsonNode root = MAPPER.readTree(memberBindingsPath.toFile());
        final JsonNode tables = root.path("tables");
        final Map<SidecarKey, SidecarMemberSpec> specs = new LinkedHashMap<>();
        if (!tables.isObject()) {
            return specs;
        }
        final Iterator<Map.Entry<String, JsonNode>> tableIt = tables.fields();
        while (tableIt.hasNext()) {
            final Map.Entry<String, JsonNode> tableEntry = tableIt.next();
            final String tableName = tableEntry.getKey();
            final JsonNode tableSpec = tableEntry.getValue();
            if (!tableSpec.isObject()) {
                continue;
            }
            final Map<String, Set<String>> tableValuesByKey = loadTableValues(targetClassesDir, tableName);
            final Iterator<Map.Entry<String, JsonNode>> entryIt = tableSpec.fields();
            while (entryIt.hasNext()) {
                final Map.Entry<String, JsonNode> entry = entryIt.next();
                final String key = entry.getKey();
                final JsonNode binding = entry.getValue();
                if (!binding.isObject()) {
                    continue;
                }
                final Set<String> memberKinds = new LinkedHashSet<>();
                final Set<String> descriptors = new LinkedHashSet<>();
                final boolean[] isMember = {false};
                collectMemberSpec(binding, tableValuesByKey, memberKinds, descriptors, isMember);
                final JsonNode overrides = binding.get("overrides");
                if (overrides != null && overrides.isObject()) {
                    final Iterator<JsonNode> ovIt = overrides.elements();
                    while (ovIt.hasNext()) {
                        final JsonNode ov = ovIt.next();
                        if (ov != null && ov.isObject()) {
                            collectMemberSpec(ov, tableValuesByKey, memberKinds, descriptors, isMember);
                        }
                    }
                }
                final JsonNode additionalBindings = binding.get("additionalBindings");
                if (additionalBindings != null && additionalBindings.isArray()) {
                    for (final JsonNode extra : additionalBindings) {
                        if (extra != null && extra.isObject()) {
                            collectMemberSpec(extra, tableValuesByKey, memberKinds, descriptors, isMember);
                            final JsonNode extraOverrides = extra.get("overrides");
                            if (extraOverrides != null && extraOverrides.isObject()) {
                                final Iterator<JsonNode> extraOvIt = extraOverrides.elements();
                                while (extraOvIt.hasNext()) {
                                    final JsonNode ov = extraOvIt.next();
                                    if (ov != null && ov.isObject()) {
                                        collectMemberSpec(ov, tableValuesByKey, memberKinds, descriptors, isMember);
                                    }
                                }
                            }
                        }
                    }
                }
                specs.put(
                        new SidecarKey(tableName, key),
                        new SidecarMemberSpec(
                                Collections.unmodifiableSet(memberKinds),
                                Collections.unmodifiableSet(descriptors),
                                isMember[0]));
            }
        }
        return specs;
    }

    private static void collectMemberSpec(
            final JsonNode node,
            final Map<String, Set<String>> tableValuesByKey,
            final Set<String> memberKinds,
            final Set<String> descriptors,
            final boolean[] isMember) {
        final String kind = node.has("kind") && node.get("kind").isTextual()
                ? node.get("kind").asText()
                : null;
        if ("member".equals(kind)
                || (kind == null && (node.has("owner") || node.has("owners") || node.has("memberKind")))) {
            isMember[0] = true;
        }
        if (node.has("memberKind") && node.get("memberKind").isTextual()) {
            memberKinds.add(node.get("memberKind").asText());
        }
        if (node.has("descriptor") && node.get("descriptor").isTextual()) {
            final String rawDesc = node.get("descriptor").asText();
            if (rawDesc.startsWith("@value:")) {
                final String refKey = rawDesc.substring("@value:".length());
                descriptors.addAll(tableValuesByKey.getOrDefault(refKey, Set.of()));
            } else {
                descriptors.add(rawDesc);
            }
        }
    }

    private static Map<String, Set<String>> loadTableValues(final Path targetClassesDir, final String tableName)
            throws IOException {
        if (targetClassesDir == null) {
            return Map.of();
        }
        final Path tablePath = targetClassesDir.resolve(tableName);
        if (!Files.isRegularFile(tablePath)) {
            return Map.of();
        }
        final JsonNode root = MAPPER.readTree(tablePath.toFile());
        final JsonNode values = root.get("values");
        if (values == null || !values.isObject()) {
            return Map.of();
        }
        final Map<String, Set<String>> all = new HashMap<>();
        collectValuesObject(values.get("default"), all);
        final JsonNode overrides = values.get("overrides");
        if (overrides != null && overrides.isObject()) {
            final Iterator<JsonNode> it = overrides.elements();
            while (it.hasNext()) {
                collectValuesObject(it.next(), all);
            }
        }
        return all;
    }

    private static void collectValuesObject(final JsonNode obj, final Map<String, Set<String>> target) {
        if (obj == null || !obj.isObject()) {
            return;
        }
        final Iterator<Map.Entry<String, JsonNode>> it = obj.fields();
        while (it.hasNext()) {
            final Map.Entry<String, JsonNode> e = it.next();
            if (e.getValue().isTextual()) {
                target.computeIfAbsent(e.getKey(), ignored -> new LinkedHashSet<>())
                        .add(e.getValue().asText());
            }
        }
    }
}
