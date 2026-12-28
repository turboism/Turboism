package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Instruments the verified host {@code CUndoManager} class with decoupled entry veto and
 * post-return observation callbacks.
 *
 * <p>At method entry ({@code visitCode}), methods with {@link MethodTarget#vetoOnEntry()} enabled
 * consult the loader-neutral {@link BiPredicate} veto slot; a {@code true} decision short-circuits
 * before the host body runs. At normal method returns ({@code IRETURN}, {@code RETURN},
 * {@code ARETURN}), the transformer emits a {@link BiConsumer} observation callback only when the
 * method completed normally and verified host state actually changed (checking {@code enabled} for
 * {@code addEdit}, comparing {@code currentPos} before/after for {@code undoRedoTo}, and preserving
 * the top-of-stack return value across normal and exception paths for {@code IRETURN}/{@code ARETURN}).</p>
 *
 * <p>Injected bytecode links only against JDK types and wraps every callback consult in a
 * {@code try}/{@code catch Throwable} block so absent or failing callbacks never interfere with the
 * host undo manager.</p>
 */
public final class NativeUndoManagerTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "native-undo-manager";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Metadata key naming the loader-neutral veto callback interface. */
    static final String CALLBACK_TYPE_METADATA = "callbackType";

    /** Metadata key naming the boolean-returning veto decision method. */
    static final String CALLBACK_METHOD_METADATA = "callbackMethod";

    /** Metadata key naming the JVM descriptor of the veto decision method. */
    static final String CALLBACK_DESCRIPTOR_METADATA = "callbackDescriptor";

    /** Metadata key naming the loader-neutral post-return observation callback interface. */
    static final String OBSERVE_CALLBACK_TYPE_METADATA = "observeCallbackType";

    /** Metadata key naming the post-return observation method. */
    static final String OBSERVE_CALLBACK_METHOD_METADATA = "observeCallbackMethod";

    /** Metadata key naming the JVM descriptor of the post-return observation method. */
    static final String OBSERVE_CALLBACK_DESCRIPTOR_METADATA = "observeCallbackDescriptor";

    private static final String CALLBACK_OWNER = "java/util/function/BiPredicate";
    private static final String CALLBACK_METHOD = "test";
    private static final String CALLBACK_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Z";

    private static final String OBSERVE_CALLBACK_OWNER = "java/util/function/BiConsumer";
    private static final String OBSERVE_CALLBACK_METHOD = "accept";
    private static final String OBSERVE_CALLBACK_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";

    private static final String PALETTE_HOST_TABLE = "palette-host";
    private static final String NATIVE_UNDO_MANAGER_OWNER =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "nativeUndoManagerOwner");
    private static final String NATIVE_UNDO_ENABLED_FIELD =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "nativeUndoEnabledField");
    private static final String NATIVE_UNDO_ENABLED_FIELD_DESCRIPTOR =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "nativeUndoEnabledFieldDescriptor");
    private static final String NATIVE_UNDO_CURRENT_POS_FIELD =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "nativeUndoCurrentPosField");
    private static final String NATIVE_UNDO_CURRENT_POS_FIELD_DESCRIPTOR =
            TargetClassTable.baselineValue(PALETTE_HOST_TABLE, "nativeUndoCurrentPosFieldDescriptor");

    static {
        verifyCallbackMetadata(CALLBACK_TYPE_METADATA, CALLBACK_OWNER);
        verifyCallbackMetadata(CALLBACK_METHOD_METADATA, CALLBACK_METHOD);
        verifyCallbackMetadata(CALLBACK_DESCRIPTOR_METADATA, CALLBACK_DESCRIPTOR);
        verifyCallbackMetadata(OBSERVE_CALLBACK_TYPE_METADATA, OBSERVE_CALLBACK_OWNER);
        verifyCallbackMetadata(OBSERVE_CALLBACK_METHOD_METADATA, OBSERVE_CALLBACK_METHOD);
        verifyCallbackMetadata(OBSERVE_CALLBACK_DESCRIPTOR_METADATA, OBSERVE_CALLBACK_DESCRIPTOR);
    }

    /** Return-point observation mode for one instrumented {@code CUndoManager} method. */
    public enum ReturnMode {
        /** {@code addEdit(ACUndoable)Z}: observe before {@code IRETURN} only when return is {@code true} and {@code enabled} is {@code true}. */
        BOOLEAN_ADD_EDIT,
        /** {@code undo}/{@code redo}/{@code clear}/{@code revert}: observe before normal {@code RETURN}. */
        VOID_RETURN,
        /** {@code undoRedoTo(I)V}: observe before normal {@code RETURN} only when {@code currentPos} changed. */
        VOID_POSITION_CHANGED,
        /** {@code createGroupUndoForAllHistory(String, boolean)}: observe before {@code ARETURN} while preserving the return reference. */
        OBJECT_RETURN
    }

    /**
     * One verified instance field selector on {@code CUndoManager} read by injected bytecode.
     *
     * @param fieldName verified JVM field name
     * @param descriptor verified JVM field descriptor
     */
    public record FieldTarget(String fieldName, String descriptor) {
        /**
         * Validates non-blank field target components.
         *
         * @param fieldName verified JVM field name
         * @param descriptor verified JVM field descriptor
         */
        public FieldTarget {
            fieldName = Requirements.text(fieldName, "fieldName");
            descriptor = Requirements.text(descriptor, "descriptor");
        }
    }

    /**
     * One verified state-mutation method target on {@code CUndoManager}.
     *
     * @param methodName verified JVM method name
     * @param descriptor verified JVM method descriptor
     * @param operationToken operation token emitted to the bridge callbacks
     * @param passesFirstObjectArg whether to pass local slot 1 (the edit) instead of {@code operationToken}
     * @param vetoOnEntry whether to consult the synchronous entry veto before the host body runs
     * @param returnMode post-return observation mode
     */
    public record MethodTarget(
            String methodName,
            String descriptor,
            String operationToken,
            boolean passesFirstObjectArg,
            boolean vetoOnEntry,
            ReturnMode returnMode) {
        /**
         * Validates non-blank method target components.
         *
         * @param methodName verified JVM method name
         * @param descriptor verified JVM method descriptor
         * @param operationToken operation token emitted to the bridge callbacks
         * @param passesFirstObjectArg whether to pass local slot 1 instead of {@code operationToken}
         * @param vetoOnEntry whether to consult the synchronous entry veto before the host body runs
         * @param returnMode post-return observation mode
         */
        public MethodTarget {
            methodName = Requirements.text(methodName, "methodName");
            descriptor = Requirements.text(descriptor, "descriptor");
            operationToken = Requirements.text(operationToken, "operationToken");
            Objects.requireNonNull(returnMode, "returnMode");
        }

        /**
         * Convenience constructor inferring {@code vetoOnEntry = true} and {@link ReturnMode} from
         * the descriptor.
         *
         * @param methodName verified JVM method name
         * @param descriptor verified JVM method descriptor
         * @param operationToken operation token emitted to the bridge callbacks
         * @param passesFirstObjectArg whether to pass local slot 1 instead of {@code operationToken}
         */
        public MethodTarget(
                final String methodName,
                final String descriptor,
                final String operationToken,
                final boolean passesFirstObjectArg) {
            this(
                    methodName,
                    descriptor,
                    operationToken,
                    passesFirstObjectArg,
                    true,
                    passesFirstObjectArg ? ReturnMode.BOOLEAN_ADD_EDIT : ReturnMode.VOID_RETURN);
        }

        /**
         * Returns whether the verified method returns a boolean.
         *
         * @return {@code true} when the descriptor's return type is {@code Z}
         */
        boolean returnsBoolean() {
            return descriptor.endsWith(")Z");
        }

        /**
         * Returns whether this target requires a scratch local slot.
         *
         * @return {@code true} for {@link ReturnMode#VOID_POSITION_CHANGED} and {@link ReturnMode#OBJECT_RETURN}
         */
        boolean needsScratchLocal() {
            return returnMode == ReturnMode.VOID_POSITION_CHANGED || returnMode == ReturnMode.OBJECT_RETURN;
        }
    }

    private record ScanResult(boolean valid, Map<String, Integer> maxLocalsByKey) {}

    private final String ownerInternalName;
    private final Map<String, MethodTarget> targetsByKey;
    private final FieldTarget enabledField;
    private final FieldTarget currentPosField;
    private final ClassLoader expectedClassLoader;
    private final String callbackKey;
    private final String observeCallbackKey;
    private final AtomicLong successfulTransformations = new AtomicLong();

    /**
     * Creates a transformer for verified {@code CUndoManager} state-mutation methods.
     *
     * @param ownerInternalName JVM internal name of the verified {@code CUndoManager} class
     * @param targets exact method targets to instrument on {@code ownerInternalName}
     * @param enabledField optional verified {@code enabled} boolean field selector for {@code addEdit}
     * @param currentPosField optional verified {@code currentPos} int field selector for {@code undoRedoTo}
     * @param expectedClassLoader defining loader to match, or {@code null} to match any loader
     * @param callbackKey system-property key holding the loader-neutral {@link BiPredicate} entry veto
     * @param observeCallbackKey system-property key holding the loader-neutral {@link BiConsumer} post-return observer
     */
    public NativeUndoManagerTransformer(
            final String ownerInternalName,
            final List<MethodTarget> targets,
            final FieldTarget enabledField,
            final FieldTarget currentPosField,
            final ClassLoader expectedClassLoader,
            final String callbackKey,
            final String observeCallbackKey) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("targets must not be empty");
        }
        final Map<String, MethodTarget> map = new LinkedHashMap<>();
        boolean needsCurrentPos = false;
        for (final MethodTarget target : targets) {
            Objects.requireNonNull(target, "target");
            final String key = methodKey(target.methodName(), target.descriptor());
            if (map.put(key, target) != null) {
                throw new IllegalArgumentException("duplicate method target: " + key);
            }
            if (target.returnMode() == ReturnMode.VOID_POSITION_CHANGED) {
                needsCurrentPos = true;
            }
        }
        if (needsCurrentPos && currentPosField == null) {
            throw new IllegalArgumentException("currentPosField is required when using VOID_POSITION_CHANGED");
        }
        this.targetsByKey = Map.copyOf(map);
        this.enabledField = enabledField;
        this.currentPosField = currentPosField;
        this.expectedClassLoader = expectedClassLoader;
        this.callbackKey = Requirements.text(callbackKey, "callbackKey");
        this.observeCallbackKey = Requirements.text(observeCallbackKey, "observeCallbackKey");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(ownerInternalName);
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!AdapterBytecode.matchesOptionalLoaderTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        final ScanResult scan = scanUninstrumentedTargets(reader);
        if (!scan.valid()) {
            return null;
        }
        final int[] patched = {0};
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
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        final String key = methodKey(name, descriptor);
                        final MethodTarget target = targetsByKey.get(key);
                        if (target == null) {
                            return delegate;
                        }
                        patched[0]++;
                        final int scratchLocal = scan.maxLocalsByKey().getOrDefault(key, 0);
                        return new HookedMethodVisitor(delegate, classVersion, target, scratchLocal);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (patched[0] != targetsByKey.size()) {
            return null;
        }
        successfulTransformations.incrementAndGet();
        return writer.toByteArray();
    }

    /** Counts emitted patches so installers verify retransformation actually applied. */
    long successfulTransformationCount() {
        return successfulTransformations.get();
    }

    private ScanResult scanUninstrumentedTargets(final ClassReader reader) {
        if (!ownerInternalName.equals(reader.getClassName())) {
            return new ScanResult(false, Map.of());
        }
        final Map<String, Integer> matches = new LinkedHashMap<>();
        final boolean[] valid = {true};
        final boolean[] alreadyInstrumented = {false};
        final boolean[] enabledFieldFound = {enabledField == null};
        final boolean[] currentPosFieldFound = {currentPosField == null};
        final Map<String, Boolean> hasCode = new LinkedHashMap<>();
        final Map<String, Integer> maxLocalsByKey = new LinkedHashMap<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        if ((access & Opcodes.ACC_STATIC) == 0) {
                            if (enabledField != null
                                    && enabledField.fieldName().equals(name)
                                    && enabledField.descriptor().equals(descriptor)) {
                                enabledFieldFound[0] = true;
                            }
                            if (currentPosField != null
                                    && currentPosField.fieldName().equals(name)
                                    && currentPosField.descriptor().equals(descriptor)) {
                                currentPosFieldFound[0] = true;
                            }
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
                        if (!targetsByKey.containsKey(key)) {
                            return null;
                        }
                        matches.merge(key, 1, Integer::sum);
                        valid[0] &= (access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) == 0;
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitCode() {
                                hasCode.put(key, Boolean.TRUE);
                            }

                            @Override
                            public void visitLdcInsn(final Object value) {
                                if (SlotBridgeEmitter.matchesSlotLdc(value, callbackKey)
                                        || SlotBridgeEmitter.matchesSlotLdc(value, observeCallbackKey)) {
                                    alreadyInstrumented[0] = true;
                                }
                            }

                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                maxLocalsByKey.put(key, maxLocals);
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!valid[0]
                || !enabledFieldFound[0]
                || !currentPosFieldFound[0]
                || alreadyInstrumented[0]
                || matches.size() != targetsByKey.size()) {
            return new ScanResult(false, Map.of());
        }
        for (final String key : targetsByKey.keySet()) {
            if (!Integer.valueOf(1).equals(matches.get(key)) || !Boolean.TRUE.equals(hasCode.get(key))) {
                return new ScanResult(false, Map.of());
            }
        }
        return new ScanResult(true, Map.copyOf(maxLocalsByKey));
    }

    private final class HookedMethodVisitor extends MethodVisitor {

        private final int classVersion;
        private final MethodTarget target;
        private final int scratchLocal;

        private HookedMethodVisitor(
                final MethodVisitor delegate,
                final int classVersion,
                final MethodTarget target,
                final int scratchLocal) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.target = target;
            this.scratchLocal = scratchLocal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (target.vetoOnEntry()) {
                emitEntryVeto();
            }
            if (target.returnMode() == ReturnMode.VOID_POSITION_CHANGED) {
                if (!NATIVE_UNDO_MANAGER_OWNER.equals(ownerInternalName)
                        || !NATIVE_UNDO_CURRENT_POS_FIELD.equals(currentPosField.fieldName())
                        || !NATIVE_UNDO_CURRENT_POS_FIELD_DESCRIPTOR.equals(currentPosField.descriptor())) {
                    throw new IllegalStateException("Unsupported currentPos field selector for " + ownerInternalName);
                }
                visitVarInsn(Opcodes.ALOAD, 0);
                visitFieldInsn(
                        Opcodes.GETFIELD,
                        NATIVE_UNDO_MANAGER_OWNER,
                        NATIVE_UNDO_CURRENT_POS_FIELD,
                        NATIVE_UNDO_CURRENT_POS_FIELD_DESCRIPTOR);
                visitVarInsn(Opcodes.ISTORE, scratchLocal);
            }
        }

        @Override
        public void visitInsn(final int opcode) {
            switch (target.returnMode()) {
                case BOOLEAN_ADD_EDIT -> {
                    if (opcode == Opcodes.IRETURN) {
                        emitAddEditReturnHook();
                    }
                }
                case VOID_RETURN -> {
                    if (opcode == Opcodes.RETURN) {
                        emitVoidReturnHook();
                    }
                }
                case VOID_POSITION_CHANGED -> {
                    if (opcode == Opcodes.RETURN) {
                        emitPositionChangedReturnHook();
                    }
                }
                case OBJECT_RETURN -> {
                    if (opcode == Opcodes.ARETURN) {
                        emitObjectReturnHook();
                    }
                }
            }
            super.visitInsn(opcode);
        }

        private void emitEntryVeto() {
            final Label fallback = new Label();
            final Label allowed = new Label();
            final Label done = new Label();
            final Label start = new Label();
            final Label end = new Label();
            final Label failure = new Label();
            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            visitLabel(start);
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, callbackKey, CALLBACK_OWNER, fallback);
            visitVarInsn(Opcodes.ALOAD, 0);
            if (target.passesFirstObjectArg()) {
                visitVarInsn(Opcodes.ALOAD, 1);
            } else {
                visitLdcInsn(target.operationToken());
            }
            visitMethodInsn(Opcodes.INVOKEINTERFACE, CALLBACK_OWNER, CALLBACK_METHOD, CALLBACK_DESCRIPTOR, true);
            visitJumpInsn(Opcodes.IFEQ, allowed);
            if (target.returnsBoolean()) {
                visitInsn(Opcodes.ICONST_0);
                super.visitInsn(Opcodes.IRETURN);
            } else {
                super.visitInsn(Opcodes.RETURN);
            }
            visitLabel(allowed);
            visitLabel(end);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(failure);
            visitInsn(Opcodes.POP);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(fallback);
            visitInsn(Opcodes.POP);
            visitLabel(done);
        }

        private void emitAddEditReturnHook() {
            final Label done = new Label();
            // Stack on entry: [boolean return value]
            visitInsn(Opcodes.DUP);
            visitJumpInsn(Opcodes.IFEQ, done);
            if (enabledField != null) {
                if (!NATIVE_UNDO_MANAGER_OWNER.equals(ownerInternalName)
                        || !NATIVE_UNDO_ENABLED_FIELD.equals(enabledField.fieldName())
                        || !NATIVE_UNDO_ENABLED_FIELD_DESCRIPTOR.equals(enabledField.descriptor())) {
                    throw new IllegalStateException("Unsupported enabled field selector for " + ownerInternalName);
                }
                visitVarInsn(Opcodes.ALOAD, 0);
                visitFieldInsn(
                        Opcodes.GETFIELD,
                        NATIVE_UNDO_MANAGER_OWNER,
                        NATIVE_UNDO_ENABLED_FIELD,
                        NATIVE_UNDO_ENABLED_FIELD_DESCRIPTOR);
                visitJumpInsn(Opcodes.IFEQ, done);
            }
            final Label fallback = new Label();
            final Label start = new Label();
            final Label end = new Label();
            final Label failure = new Label();
            visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
            visitLabel(start);
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, observeCallbackKey, OBSERVE_CALLBACK_OWNER, fallback);
            visitVarInsn(Opcodes.ALOAD, 0);
            visitVarInsn(Opcodes.ALOAD, 1);
            visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    OBSERVE_CALLBACK_OWNER,
                    OBSERVE_CALLBACK_METHOD,
                    OBSERVE_CALLBACK_DESCRIPTOR,
                    true);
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
            SlotBridgeEmitter.emitTypedConsult(mv, classVersion, observeCallbackKey, OBSERVE_CALLBACK_OWNER, fallback);
            visitVarInsn(Opcodes.ALOAD, 0);
            visitLdcInsn(target.operationToken());
            visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    OBSERVE_CALLBACK_OWNER,
                    OBSERVE_CALLBACK_METHOD,
                    OBSERVE_CALLBACK_DESCRIPTOR,
                    true);
            visitJumpInsn(Opcodes.GOTO, end);
            visitLabel(fallback);
            visitInsn(Opcodes.POP);
            visitLabel(end);
            visitJumpInsn(Opcodes.GOTO, done);
            visitLabel(failure);
            visitInsn(Opcodes.POP);
            visitLabel(done);
        }

        private void emitPositionChangedReturnHook() {
            if (!NATIVE_UNDO_MANAGER_OWNER.equals(ownerInternalName)
                    || !NATIVE_UNDO_CURRENT_POS_FIELD.equals(currentPosField.fieldName())
                    || !NATIVE_UNDO_CURRENT_POS_FIELD_DESCRIPTOR.equals(currentPosField.descriptor())) {
                throw new IllegalStateException("Unsupported currentPos field selector for " + ownerInternalName);
            }
            final Label done = new Label();
            visitVarInsn(Opcodes.ALOAD, 0);
            visitFieldInsn(
                    Opcodes.GETFIELD,
                    NATIVE_UNDO_MANAGER_OWNER,
                    NATIVE_UNDO_CURRENT_POS_FIELD,
                    NATIVE_UNDO_CURRENT_POS_FIELD_DESCRIPTOR);
            visitVarInsn(Opcodes.ILOAD, scratchLocal);
            visitJumpInsn(Opcodes.IF_ICMPEQ, done);
            emitVoidReturnHook();
            visitLabel(done);
        }

        private void emitObjectReturnHook() {
            // Preserve the return reference across the try/catch block in a scratch local slot.
            visitVarInsn(Opcodes.ASTORE, scratchLocal);
            emitVoidReturnHook();
            visitVarInsn(Opcodes.ALOAD, scratchLocal);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            final int updatedLocals = target.needsScratchLocal() ? Math.max(maxLocals, scratchLocal + 1) : maxLocals;
            super.visitMaxs(maxStack + 4, updatedLocals);
        }
    }

    private static void verifyCallbackMetadata(final String key, final String expected) {
        final String value = CONTRACT.metadata().get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("bytecode contract '" + CONTRACT_ID + "' declares no metadata." + key);
        }
        if (!expected.equals(value)) {
            throw new IllegalStateException(
                    "bytecode contract '" + CONTRACT_ID + "' metadata." + key + " mismatch: " + value);
        }
    }

    private static String methodKey(final String name, final String descriptor) {
        return name + descriptor;
    }
}
