package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Instruments verified host Swing/non-Swing undo managers on normal return paths and table
 * call-site owners to report {@code addEdit}, {@code undo}, {@code redo}, {@code undoOrRedo},
 * {@code discardAllEdits}, and group-commit invocations to a loader-neutral {@link BiConsumer}
 * slot.
 *
 * <p>Supports two host-class-boundary instrumentation modes without touching any JDK bootstrap
 * class:</p>
 * <ul>
 *   <li><strong>Normal-return hooks</strong> ({@link MethodTarget}) on host undo manager classes
 *       (e.g. {@code jp/noids/ui/l/n} with optional recording-enabled field guard and parallel
 *       non-Swing {@code jp/noids/ui/l/g}).</li>
 *   <li><strong>Call-site hooks</strong> ({@link CallSiteTarget}) inside verified host callers
 *       (e.g. {@code com/live2d/ui/swingImpl/E} and {@code E$d}) that invoke standard
 *       {@link javax.swing.undo.UndoManager} methods directly.</li>
 * </ul>
 *
 * <p>Injected bytecode links only against JDK types and wraps the callback in a
 * {@code try}/{@code catch Throwable} block whose handler discards failures so no instrumentation
 * fault can disturb host undo behaviour. All target owners, method descriptors, and optional
 * recording-enabled field guards are supplied exclusively from verified selectors — no obfuscated
 * host symbol is hardcoded here.</p>
 */
public final class SwingUndoTransformer implements TargetedClassFileTransformer {

    /** Reviewed bytecode contract covering the Swing undo transformer. */
    public static final String CONTRACT_ID = "swing-undo";

    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String BI_CONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BI_CONSUMER_ACCEPT = "accept";
    private static final String BI_CONSUMER_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String PALETTE_HOST_TABLE = "palette-host";
    private static final String PRIMARY_UNDO_MANAGER_OWNER =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "primaryUndoManagerOwner");
    private static final String PRIMARY_UNDO_RECORDING_FIELD =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "primaryUndoRecordingField");
    private static final String PRIMARY_UNDO_RECORDING_FIELD_DESCRIPTOR =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "primaryUndoRecordingFieldDescriptor");
    private static final String ADD_EDIT_METHOD = "addEdit";
    private static final String ADD_EDIT_DESCRIPTOR = "(Ljavax/swing/undo/UndoableEdit;)Z";

    /**
     * One verified method-entry target on a host undo manager class.
     *
     * @param methodName verified JVM method name
     * @param descriptor verified JVM method descriptor
     * @param operationToken operation token emitted to the bridge callback
     */
    public record MethodTarget(String methodName, String descriptor, String operationToken) {
        /**
         * Validates non-blank method target components.
         *
         * @param methodName verified JVM method name
         * @param descriptor verified JVM method descriptor
         * @param operationToken operation token emitted to the bridge callback
         */
        public MethodTarget {
            methodName = Requirements.text(methodName, "methodName");
            descriptor = Requirements.text(descriptor, "descriptor");
            operationToken = Requirements.text(operationToken, "operationToken");
        }

        boolean passesEditArgument() {
            return ADD_EDIT_METHOD.equals(methodName) && ADD_EDIT_DESCRIPTOR.equals(descriptor);
        }
    }

    /**
     * One verified call-site interception target inside a host method that invokes a standard
     * {@link javax.swing.undo.UndoManager} method directly.
     *
     * @param enclosingMethodName verified enclosing host method name
     * @param enclosingMethodDescriptor verified enclosing host method descriptor
     * @param targetOwnerInternalName JVM internal name of the invoked target class
     * @param targetMethodName invoked method name (e.g. {@code addEdit}, {@code undo}, {@code redo})
     * @param targetMethodDescriptor invoked method descriptor
     * @param operationToken operation token emitted to the bridge callback
     * @param passesEditArgument {@code true} for {@code addEdit(UndoableEdit)Z}, {@code false} for
     *     no-arg void operations such as {@code undo()V} or {@code redo()V}
     */
    public record CallSiteTarget(
            String enclosingMethodName,
            String enclosingMethodDescriptor,
            String targetOwnerInternalName,
            String targetMethodName,
            String targetMethodDescriptor,
            String operationToken,
            boolean passesEditArgument) {
        /**
         * Validates non-blank call-site target components.
         *
         * @param enclosingMethodName verified enclosing host method name
         * @param enclosingMethodDescriptor verified enclosing host method descriptor
         * @param targetOwnerInternalName JVM internal name of the invoked target class
         * @param targetMethodName invoked method name
         * @param targetMethodDescriptor invoked method descriptor
         * @param operationToken operation token emitted to the bridge callback
         * @param passesEditArgument whether the invoked method takes an edit argument and returns boolean
         */
        public CallSiteTarget {
            enclosingMethodName = Requirements.text(enclosingMethodName, "enclosingMethodName");
            enclosingMethodDescriptor = Requirements.text(enclosingMethodDescriptor, "enclosingMethodDescriptor");
            targetOwnerInternalName = Requirements.text(targetOwnerInternalName, "targetOwnerInternalName");
            targetMethodName = Requirements.text(targetMethodName, "targetMethodName");
            targetMethodDescriptor = Requirements.text(targetMethodDescriptor, "targetMethodDescriptor");
            operationToken = Requirements.text(operationToken, "operationToken");
        }

        String enclosingKey() {
            return methodKey(enclosingMethodName, enclosingMethodDescriptor);
        }

        String callKey() {
            return targetOwnerInternalName + '#' + targetMethodName + targetMethodDescriptor;
        }
    }

    /**
     * All verified normal-return and/or call-site targets belonging to one host class.
     *
     * @param ownerInternalName JVM internal name of the host class
     * @param methodTargets normal-return method targets on {@code ownerInternalName}
     * @param callSiteTargets call-site targets inside methods of {@code ownerInternalName}
     * @param recordingEnabledFieldName optional verified boolean field name guarding {@code addEdit}
     * @param recordingEnabledFieldDescriptor optional verified field descriptor ({@code "Z"})
     */
    public record ClassTarget(
            String ownerInternalName,
            List<MethodTarget> methodTargets,
            List<CallSiteTarget> callSiteTargets,
            String recordingEnabledFieldName,
            String recordingEnabledFieldDescriptor) {
        /**
         * Creates a class target without a recording-enabled field guard.
         *
         * @param ownerInternalName JVM internal name of the host class
         * @param methodTargets normal-return method targets
         * @param callSiteTargets call-site targets
         */
        public ClassTarget(
                final String ownerInternalName,
                final List<MethodTarget> methodTargets,
                final List<CallSiteTarget> callSiteTargets) {
            this(ownerInternalName, methodTargets, callSiteTargets, null, null);
        }

        /**
         * Validates non-blank owner, non-empty target list, and optional boolean field guard.
         *
         * @param ownerInternalName JVM internal name of the host class
         * @param methodTargets normal-return method targets
         * @param callSiteTargets call-site targets
         * @param recordingEnabledFieldName optional verified boolean field name guarding {@code addEdit}
         * @param recordingEnabledFieldDescriptor optional verified field descriptor ({@code "Z"})
         */
        public ClassTarget {
            ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
            methodTargets = List.copyOf(Objects.requireNonNull(methodTargets, "methodTargets"));
            callSiteTargets = List.copyOf(Objects.requireNonNull(callSiteTargets, "callSiteTargets"));
            if (methodTargets.isEmpty() && callSiteTargets.isEmpty()) {
                throw new IllegalArgumentException(
                        "ClassTarget must declare at least one method or call-site target: " + ownerInternalName);
            }
            if (recordingEnabledFieldName != null || recordingEnabledFieldDescriptor != null) {
                recordingEnabledFieldName = Requirements.text(recordingEnabledFieldName, "recordingEnabledFieldName");
                recordingEnabledFieldDescriptor =
                        Requirements.text(recordingEnabledFieldDescriptor, "recordingEnabledFieldDescriptor");
                if (!"Z".equals(recordingEnabledFieldDescriptor)) {
                    throw new IllegalArgumentException(
                            "recordingEnabledFieldDescriptor must be Z: " + recordingEnabledFieldDescriptor);
                }
            }
        }
    }

    private record CompiledClassTarget(
            String ownerInternalName,
            Map<String, MethodTarget> methodTargetsByKey,
            Map<String, Map<String, CallSiteTarget>> callSiteTargetsByEnclosingKey,
            String recordingEnabledFieldName,
            String recordingEnabledFieldDescriptor) {
        int totalCallSiteSpecs() {
            int total = 0;
            for (final Map<String, CallSiteTarget> calls : callSiteTargetsByEnclosingKey.values()) {
                total += calls.size();
            }
            return total;
        }
    }

    private record ScanResult(boolean valid, Map<String, Integer> maxLocalsByEnclosingKey) {}

    private final Map<String, CompiledClassTarget> targetsByOwner;
    private final Map<String, AtomicLong> successfulTransformationsByOwner;
    private final ClassLoader expectedClassLoader;
    private final String callbackKey;
    private final AtomicLong successfulTransformations = new AtomicLong();

    /**
     * Creates a single-owner transformer for verified Swing {@code UndoManager} methods without an
     * additional recording-enabled field guard.
     *
     * @param ownerInternalName JVM internal name of the verified host {@code UndoManager} class
     * @param targets exact method targets to instrument on {@code ownerInternalName}
     * @param expectedClassLoader defining loader to match, or {@code null} to match any loader
     * @param callbackKey system-property key holding the loader-neutral {@link BiConsumer}
     */
    public SwingUndoTransformer(
            final String ownerInternalName,
            final List<MethodTarget> targets,
            final ClassLoader expectedClassLoader,
            final String callbackKey) {
        this(ownerInternalName, targets, expectedClassLoader, callbackKey, null, null);
    }

    /**
     * Creates a single-owner transformer for verified Swing {@code UndoManager} methods with an
     * optional boolean field guard checked before reporting {@code addEdit} returns.
     *
     * @param ownerInternalName JVM internal name of the verified host {@code UndoManager} class
     * @param targets exact method targets to instrument on {@code ownerInternalName}
     * @param expectedClassLoader defining loader to match, or {@code null} to match any loader
     * @param callbackKey system-property key holding the loader-neutral {@link BiConsumer}
     * @param recordingEnabledFieldName optional verified boolean field name guarding {@code addEdit}
     * @param recordingEnabledFieldDescriptor optional verified field descriptor ({@code "Z"})
     */
    public SwingUndoTransformer(
            final String ownerInternalName,
            final List<MethodTarget> targets,
            final ClassLoader expectedClassLoader,
            final String callbackKey,
            final String recordingEnabledFieldName,
            final String recordingEnabledFieldDescriptor) {
        this(
                List.of(new ClassTarget(
                        Requirements.text(ownerInternalName, "ownerInternalName"),
                        Objects.requireNonNull(targets, "targets"),
                        List.of(),
                        recordingEnabledFieldName,
                        recordingEnabledFieldDescriptor)),
                expectedClassLoader,
                callbackKey);
    }

    /**
     * Creates a multi-target transformer covering one or more verified host classes.
     *
     * @param classTargets verified per-class normal-return and/or call-site targets
     * @param expectedClassLoader defining loader to match, or {@code null} to match any loader
     * @param callbackKey system-property key holding the loader-neutral {@link BiConsumer}
     */
    public SwingUndoTransformer(
            final List<ClassTarget> classTargets, final ClassLoader expectedClassLoader, final String callbackKey) {
        Objects.requireNonNull(classTargets, "classTargets");
        if (classTargets.isEmpty()) {
            throw new IllegalArgumentException("classTargets must not be empty");
        }
        final Map<String, CompiledClassTarget> ownerMap = new LinkedHashMap<>();
        final Map<String, AtomicLong> counters = new LinkedHashMap<>();
        for (final ClassTarget classTarget : classTargets) {
            Objects.requireNonNull(classTarget, "classTarget");
            final Map<String, MethodTarget> methodMap = new LinkedHashMap<>();
            for (final MethodTarget target : classTarget.methodTargets()) {
                Objects.requireNonNull(target, "target");
                final String key = methodKey(target.methodName(), target.descriptor());
                if (methodMap.put(key, target) != null) {
                    throw new IllegalArgumentException("duplicate method target: " + key);
                }
            }
            final Map<String, Map<String, CallSiteTarget>> callSiteMap = new LinkedHashMap<>();
            for (final CallSiteTarget callSite : classTarget.callSiteTargets()) {
                Objects.requireNonNull(callSite, "callSite");
                final Map<String, CallSiteTarget> perMethod =
                        callSiteMap.computeIfAbsent(callSite.enclosingKey(), ignored -> new LinkedHashMap<>());
                if (perMethod.put(callSite.callKey(), callSite) != null) {
                    throw new IllegalArgumentException(
                            "duplicate call-site target: " + callSite.enclosingKey() + " -> " + callSite.callKey());
                }
            }
            final Map<String, Map<String, CallSiteTarget>> immutableCallSiteMap = new LinkedHashMap<>();
            for (final Map.Entry<String, Map<String, CallSiteTarget>> entry : callSiteMap.entrySet()) {
                immutableCallSiteMap.put(entry.getKey(), Map.copyOf(entry.getValue()));
            }
            final CompiledClassTarget compiled = new CompiledClassTarget(
                    classTarget.ownerInternalName(),
                    Map.copyOf(methodMap),
                    Map.copyOf(immutableCallSiteMap),
                    classTarget.recordingEnabledFieldName(),
                    classTarget.recordingEnabledFieldDescriptor());
            if (ownerMap.put(compiled.ownerInternalName(), compiled) != null) {
                throw new IllegalArgumentException("duplicate class target: " + compiled.ownerInternalName());
            }
            counters.put(compiled.ownerInternalName(), new AtomicLong());
        }
        this.targetsByOwner = Map.copyOf(ownerMap);
        this.successfulTransformationsByOwner = Map.copyOf(counters);
        this.expectedClassLoader = expectedClassLoader;
        this.callbackKey = Requirements.text(callbackKey, "callbackKey");
    }

    @Override
    public Set<String> targetInternalNames() {
        return targetsByOwner.keySet();
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (className == null || classfileBuffer == null) {
            return null;
        }
        final CompiledClassTarget classTarget = targetsByOwner.get(className);
        if (classTarget == null) {
            return null;
        }
        if (!AdapterBytecode.matchesOptionalLoaderTarget(
                classTarget.ownerInternalName(), className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        final ScanResult scan = scanUninstrumentedTargets(reader, classTarget);
        if (!scan.valid()) {
            return null;
        }
        final int[] patchedMethodEntries = {0};
        final Set<String> patchedCallSites = new LinkedHashSet<>();
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    private int classVersion;

                    @Override
                    public void visit(
                            final int version,
                            final int access,
                            final String name,
                            final String signature,
                            final String superName,
                            final String[] interfaces) {
                        this.classVersion = version;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
                        final String key = methodKey(name, descriptor);
                        final MethodTarget methodTarget =
                                classTarget.methodTargetsByKey().get(key);
                        final Map<String, CallSiteTarget> callSiteTargets =
                                classTarget.callSiteTargetsByEnclosingKey().get(key);
                        if (methodTarget == null && callSiteTargets == null) {
                            return mv;
                        }
                        if (methodTarget != null) {
                            patchedMethodEntries[0]++;
                            mv = new MethodReturnVisitor(mv, classVersion, classTarget, methodTarget);
                        }
                        if (callSiteTargets != null) {
                            final int baseLocal = scan.maxLocalsByEnclosingKey().getOrDefault(key, 0);
                            mv = new CallSiteVisitor(
                                    mv, classVersion, key, callSiteTargets, baseLocal, patchedCallSites);
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (patchedMethodEntries[0] != classTarget.methodTargetsByKey().size()
                || patchedCallSites.size() != classTarget.totalCallSiteSpecs()) {
            return null;
        }
        successfulTransformations.incrementAndGet();
        successfulTransformationsByOwner.get(classTarget.ownerInternalName()).incrementAndGet();
        return writer.toByteArray();
    }

    /** Counts emitted patches across all target classes so installers verify retransformation applied. */
    long successfulTransformationCount() {
        return successfulTransformations.get();
    }

    /** Counts emitted patches for a specific target class internal name. */
    long successfulTransformationCount(final String ownerInternalName) {
        final AtomicLong counter = successfulTransformationsByOwner.get(ownerInternalName);
        return counter == null ? 0L : counter.get();
    }

    private ScanResult scanUninstrumentedTargets(final ClassReader reader, final CompiledClassTarget classTarget) {
        if (!classTarget.ownerInternalName().equals(reader.getClassName())) {
            return new ScanResult(false, Map.of());
        }
        if (classTarget.recordingEnabledFieldName() != null
                && (!PRIMARY_UNDO_MANAGER_OWNER.equals(classTarget.ownerInternalName())
                        || !PRIMARY_UNDO_RECORDING_FIELD.equals(classTarget.recordingEnabledFieldName())
                        || !PRIMARY_UNDO_RECORDING_FIELD_DESCRIPTOR.equals(
                                classTarget.recordingEnabledFieldDescriptor()))) {
            return new ScanResult(false, Map.of());
        }
        final Map<String, Integer> methodEntryMatches = new LinkedHashMap<>();
        final Map<String, Boolean> methodHasCode = new LinkedHashMap<>();
        final Map<String, Set<String>> matchedCallSites = new LinkedHashMap<>();
        final Map<String, Integer> maxLocalsByEnclosingKey = new LinkedHashMap<>();
        final boolean[] valid = {true};
        final boolean[] alreadyInstrumented = {false};
        final boolean[] recordingFieldMatched = {classTarget.recordingEnabledFieldName() == null};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        if (classTarget.recordingEnabledFieldName() != null
                                && classTarget.recordingEnabledFieldName().equals(name)
                                && classTarget.recordingEnabledFieldDescriptor().equals(descriptor)
                                && (access & Opcodes.ACC_STATIC) == 0) {
                            recordingFieldMatched[0] = true;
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
                        final String key = methodKey(name, descriptor);
                        final boolean isEntryTarget =
                                classTarget.methodTargetsByKey().containsKey(key);
                        final Map<String, CallSiteTarget> callTargets =
                                classTarget.callSiteTargetsByEnclosingKey().get(key);
                        if (!isEntryTarget && callTargets == null) {
                            return null;
                        }
                        if (isEntryTarget) {
                            methodEntryMatches.merge(key, 1, Integer::sum);
                            valid[0] &=
                                    (access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0;
                        }
                        if (callTargets != null) {
                            valid[0] &= (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitCode() {
                                methodHasCode.put(key, Boolean.TRUE);
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (SlotBridgeEmitter.matchesSlotLdc(value, callbackKey)) {
                                    alreadyInstrumented[0] = true;
                                }
                            }

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String invokedName,
                                    final String invokedDescriptor,
                                    final boolean isInterface) {
                                if (callTargets != null
                                        && (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE)) {
                                    final String callKey = owner + '#' + invokedName + invokedDescriptor;
                                    if (callTargets.containsKey(callKey)) {
                                        matchedCallSites
                                                .computeIfAbsent(key, ignored -> new LinkedHashSet<>())
                                                .add(callKey);
                                    }
                                }
                            }

                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                if (callTargets != null) {
                                    maxLocalsByEnclosingKey.put(key, maxLocals);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!valid[0] || !recordingFieldMatched[0] || alreadyInstrumented[0]) {
            return new ScanResult(false, Map.of());
        }
        if (methodEntryMatches.size() != classTarget.methodTargetsByKey().size()) {
            return new ScanResult(false, Map.of());
        }
        for (final String key : classTarget.methodTargetsByKey().keySet()) {
            if (!Integer.valueOf(1).equals(methodEntryMatches.get(key))
                    || !Boolean.TRUE.equals(methodHasCode.get(key))) {
                return new ScanResult(false, Map.of());
            }
        }
        for (final Map.Entry<String, Map<String, CallSiteTarget>> entry :
                classTarget.callSiteTargetsByEnclosingKey().entrySet()) {
            final String enclosingKey = entry.getKey();
            if (!Boolean.TRUE.equals(methodHasCode.get(enclosingKey))) {
                return new ScanResult(false, Map.of());
            }
            final Set<String> foundCalls = matchedCallSites.get(enclosingKey);
            if (foundCalls == null || !foundCalls.containsAll(entry.getValue().keySet())) {
                return new ScanResult(false, Map.of());
            }
        }
        return new ScanResult(true, Map.copyOf(maxLocalsByEnclosingKey));
    }

    private final class MethodReturnVisitor extends MethodVisitor {

        private final int classVersion;
        private final CompiledClassTarget classTarget;
        private final MethodTarget target;

        private MethodReturnVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final CompiledClassTarget classTarget,
                final MethodTarget target) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.classTarget = classTarget;
            this.target = target;
        }

        @Override
        public void visitInsn(final int opcode) {
            if (target.passesEditArgument() && opcode == Opcodes.IRETURN) {
                emitAddEditReturnHook();
            } else if (!target.passesEditArgument() && opcode == Opcodes.RETURN) {
                emitVoidReturnHook();
            }
            super.visitInsn(opcode);
        }

        private void emitAddEditReturnHook() {
            final Label done = new Label();
            // Stack on entry: [boolean return value]
            visitInsn(Opcodes.DUP);
            visitJumpInsn(Opcodes.IFEQ, done);
            if (classTarget.recordingEnabledFieldName() != null) {
                if (!PRIMARY_UNDO_MANAGER_OWNER.equals(classTarget.ownerInternalName())
                        || !PRIMARY_UNDO_RECORDING_FIELD.equals(classTarget.recordingEnabledFieldName())
                        || !PRIMARY_UNDO_RECORDING_FIELD_DESCRIPTOR.equals(
                                classTarget.recordingEnabledFieldDescriptor())) {
                    throw new IllegalStateException(
                            "Unsupported recording-enabled field selector for " + classTarget.ownerInternalName());
                }
                visitVarInsn(Opcodes.ALOAD, 0);
                visitFieldInsn(
                        Opcodes.GETFIELD,
                        PRIMARY_UNDO_MANAGER_OWNER,
                        PRIMARY_UNDO_RECORDING_FIELD,
                        PRIMARY_UNDO_RECORDING_FIELD_DESCRIPTOR);
                visitJumpInsn(Opcodes.IFEQ, done);
            }
            final Label fallback = new Label();
            final Label start = new Label();
            final Label end = new Label();
            final Label failure = new Label();
            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            visitLabel(start);
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, callbackKey, BI_CONSUMER_OWNER, fallback);
            // arg0 = this (the host undo manager instance), arg1 = edit argument
            visitVarInsn(Opcodes.ALOAD, 0);
            visitVarInsn(Opcodes.ALOAD, 1);
            visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, BI_CONSUMER_OWNER, BI_CONSUMER_ACCEPT, BI_CONSUMER_DESCRIPTOR, true);
            visitJumpInsn(Opcodes.GOTO, end);
            visitLabel(fallback);
            visitInsn(Opcodes.POP);
            visitLabel(end);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(failure);
            // Exception handler clears operand stack; restore the verified true return value.
            visitInsn(Opcodes.POP);
            visitInsn(Opcodes.ICONST_1);
            visitLabel(done);
        }

        private void emitVoidReturnHook() {
            final Label fallback = new Label();
            final Label done = new Label();
            final Label start = new Label();
            final Label end = new Label();
            final Label failure = new Label();
            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            visitLabel(start);
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, callbackKey, BI_CONSUMER_OWNER, fallback);
            // arg0 = this (the host undo manager instance), arg1 = operation token
            visitVarInsn(Opcodes.ALOAD, 0);
            visitLdcInsn(target.operationToken());
            visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, BI_CONSUMER_OWNER, BI_CONSUMER_ACCEPT, BI_CONSUMER_DESCRIPTOR, true);
            visitJumpInsn(Opcodes.GOTO, end);
            visitLabel(fallback);
            visitInsn(Opcodes.POP);
            visitLabel(end);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(failure);
            visitInsn(Opcodes.POP);
            visitLabel(done);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack + 4, maxLocals);
        }
    }

    private final class CallSiteVisitor extends MethodVisitor {

        private final int classVersion;
        private final String enclosingKey;
        private final Map<String, CallSiteTarget> callSiteTargets;
        private final int baseLocal;
        private final Set<String> patchedCallSites;

        private CallSiteVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final String enclosingKey,
                final Map<String, CallSiteTarget> callSiteTargets,
                final int baseLocal,
                final Set<String> patchedCallSites) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.enclosingKey = enclosingKey;
            this.callSiteTargets = callSiteTargets;
            this.baseLocal = baseLocal;
            this.patchedCallSites = patchedCallSites;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE) {
                final String callKey = owner + '#' + name + descriptor;
                final CallSiteTarget target = callSiteTargets.get(callKey);
                if (target != null) {
                    patchedCallSites.add(enclosingKey + "->" + callKey);
                    if (target.passesEditArgument()) {
                        emitAddEditCallSiteBefore();
                        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                        emitAddEditCallSiteAfter();
                    } else {
                        emitVoidOpCallSiteBefore();
                        super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
                        emitVoidOpCallSiteAfter(target.operationToken());
                    }
                    return;
                }
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        private void emitAddEditCallSiteBefore() {
            final int localEdit = baseLocal;
            final int localMgr = baseLocal + 1;
            visitVarInsn(Opcodes.ASTORE, localEdit);
            visitVarInsn(Opcodes.ASTORE, localMgr);
            visitVarInsn(Opcodes.ALOAD, localMgr);
            visitVarInsn(Opcodes.ALOAD, localEdit);
        }

        private void emitAddEditCallSiteAfter() {
            final int localEdit = baseLocal;
            final int localMgr = baseLocal + 1;
            final int localResult = baseLocal + 2;
            visitVarInsn(Opcodes.ISTORE, localResult);

            final Label done = new Label();
            visitVarInsn(Opcodes.ILOAD, localResult);
            visitJumpInsn(Opcodes.IFEQ, done);

            final Label fallback = new Label();
            final Label start = new Label();
            final Label end = new Label();
            final Label failure = new Label();
            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            visitLabel(start);
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, callbackKey, BI_CONSUMER_OWNER, fallback);
            visitVarInsn(Opcodes.ALOAD, localMgr);
            visitVarInsn(Opcodes.ALOAD, localEdit);
            visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, BI_CONSUMER_OWNER, BI_CONSUMER_ACCEPT, BI_CONSUMER_DESCRIPTOR, true);
            visitJumpInsn(Opcodes.GOTO, end);
            visitLabel(fallback);
            visitInsn(Opcodes.POP);
            visitLabel(end);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(failure);
            visitInsn(Opcodes.POP);
            visitLabel(done);

            visitVarInsn(Opcodes.ILOAD, localResult);
        }

        private void emitVoidOpCallSiteBefore() {
            final int localMgr = baseLocal;
            visitVarInsn(Opcodes.ASTORE, localMgr);
            visitVarInsn(Opcodes.ALOAD, localMgr);
        }

        private void emitVoidOpCallSiteAfter(final String operationToken) {
            final int localMgr = baseLocal;
            final Label fallback = new Label();
            final Label done = new Label();
            final Label start = new Label();
            final Label end = new Label();
            final Label failure = new Label();
            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            visitLabel(start);
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, callbackKey, BI_CONSUMER_OWNER, fallback);
            visitVarInsn(Opcodes.ALOAD, localMgr);
            visitLdcInsn(operationToken);
            visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, BI_CONSUMER_OWNER, BI_CONSUMER_ACCEPT, BI_CONSUMER_DESCRIPTOR, true);
            visitJumpInsn(Opcodes.GOTO, end);
            visitLabel(fallback);
            visitInsn(Opcodes.POP);
            visitLabel(end);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(failure);
            visitInsn(Opcodes.POP);
            visitLabel(done);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            super.visitMaxs(maxStack + 4, Math.max(maxLocals, baseLocal + 3));
        }
    }

    private static String methodKey(final String name, final String descriptor) {
        return name + descriptor;
    }
}
