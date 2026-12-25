package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.internal.Requirements;
import java.security.ProtectionDomain;
import java.util.LinkedHashMap;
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
 * Instruments the verified host Swing {@code UndoManager} subclass on normal return paths to
 * report {@code addEdit}, {@code undo}, {@code redo}, {@code undoOrRedo}, {@code discardAllEdits},
 * and group-commit invocations to a loader-neutral {@link BiConsumer} slot.
 *
 * <p>Injected bytecode links only against JDK types and wraps the callback in a
 * {@code try}/{@code catch Throwable} block whose handler discards failures so no instrumentation
 * fault can disturb host undo behaviour. The target owner, method descriptors, and optional
 * recording-enabled field guard are supplied exclusively from verified selectors — no obfuscated
 * host symbol is hardcoded here.</p>
 */
public final class SwingUndoTransformer implements TargetedClassFileTransformer {

    private static final String BI_CONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BI_CONSUMER_ACCEPT = "accept";
    private static final String BI_CONSUMER_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String ADD_EDIT_METHOD = "addEdit";
    private static final String ADD_EDIT_DESCRIPTOR = "(Ljavax/swing/undo/UndoableEdit;)Z";

    /**
     * One verified method target on the Swing {@code UndoManager} owner.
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

    private final String ownerInternalName;

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(ownerInternalName);
    }

    private final Map<String, MethodTarget> targetsByKey;
    private final ClassLoader expectedClassLoader;
    private final String callbackKey;
    private final String recordingEnabledFieldName;
    private final String recordingEnabledFieldDescriptor;
    private final AtomicLong successfulTransformations = new AtomicLong();

    /**
     * Creates a transformer for the verified Swing {@code UndoManager} methods without an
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
     * Creates a transformer for the verified Swing {@code UndoManager} methods with an optional
     * boolean field guard checked before reporting {@code addEdit} returns.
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
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("targets must not be empty");
        }
        final Map<String, MethodTarget> map = new LinkedHashMap<>();
        for (final MethodTarget target : targets) {
            Objects.requireNonNull(target, "target");
            final String key = methodKey(target.methodName(), target.descriptor());
            if (map.put(key, target) != null) {
                throw new IllegalArgumentException("duplicate method target: " + key);
            }
        }
        this.targetsByKey = Map.copyOf(map);
        this.expectedClassLoader = expectedClassLoader;
        this.callbackKey = Requirements.text(callbackKey, "callbackKey");
        if (recordingEnabledFieldName != null || recordingEnabledFieldDescriptor != null) {
            this.recordingEnabledFieldName = Requirements.text(recordingEnabledFieldName, "recordingEnabledFieldName");
            this.recordingEnabledFieldDescriptor =
                    Requirements.text(recordingEnabledFieldDescriptor, "recordingEnabledFieldDescriptor");
            if (!"Z".equals(this.recordingEnabledFieldDescriptor)) {
                throw new IllegalArgumentException(
                        "recordingEnabledFieldDescriptor must be Z: " + this.recordingEnabledFieldDescriptor);
            }
        } else {
            this.recordingEnabledFieldName = null;
            this.recordingEnabledFieldDescriptor = null;
        }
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
        if (!hasAllUninstrumentedTargets(reader)) {
            return null;
        }
        final int[] patched = {0};
        final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        final MethodTarget target = targetsByKey.get(methodKey(name, descriptor));
                        if (target == null) {
                            return delegate;
                        }
                        patched[0]++;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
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
                                if (recordingEnabledFieldName != null) {
                                    visitVarInsn(Opcodes.ALOAD, 0);
                                    visitFieldInsn(
                                            Opcodes.GETFIELD,
                                            ownerInternalName,
                                            recordingEnabledFieldName,
                                            recordingEnabledFieldDescriptor);
                                    visitJumpInsn(Opcodes.IFEQ, done);
                                }
                                final Label fallback = new Label();
                                final Label start = new Label();
                                final Label end = new Label();
                                final Label failure = new Label();
                                visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
                                visitLabel(start);
                                SlotBridgeEmitter.emitTypedConsult(mv, callbackKey, BI_CONSUMER_OWNER, fallback);
                                // arg0 = this (the Swing UndoManager instance), arg1 = edit argument
                                visitVarInsn(Opcodes.ALOAD, 0);
                                visitVarInsn(Opcodes.ALOAD, 1);
                                visitMethodInsn(
                                        Opcodes.INVOKEINTERFACE,
                                        BI_CONSUMER_OWNER,
                                        BI_CONSUMER_ACCEPT,
                                        BI_CONSUMER_DESCRIPTOR,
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
                                SlotBridgeEmitter.emitTypedConsult(mv, callbackKey, BI_CONSUMER_OWNER, fallback);
                                // arg0 = this (the Swing UndoManager instance), arg1 = operation token
                                visitVarInsn(Opcodes.ALOAD, 0);
                                visitLdcInsn(target.operationToken());
                                visitMethodInsn(
                                        Opcodes.INVOKEINTERFACE,
                                        BI_CONSUMER_OWNER,
                                        BI_CONSUMER_ACCEPT,
                                        BI_CONSUMER_DESCRIPTOR,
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

                            @Override
                            public void visitMaxs(final int maxStack, final int maxLocals) {
                                super.visitMaxs(maxStack + 4, maxLocals);
                            }
                        };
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

    private boolean hasAllUninstrumentedTargets(final ClassReader reader) {
        if (!ownerInternalName.equals(reader.getClassName())) {
            return false;
        }
        final Map<String, Integer> matches = new LinkedHashMap<>();
        final boolean[] valid = {true};
        final boolean[] alreadyInstrumented = {false};
        final boolean[] recordingFieldMatched = {recordingEnabledFieldName == null};
        final Map<String, Boolean> hasCode = new LinkedHashMap<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        if (recordingEnabledFieldName != null
                                && recordingEnabledFieldName.equals(name)
                                && recordingEnabledFieldDescriptor.equals(descriptor)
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
                                if (SlotBridgeEmitter.matchesSlotLdc(value, callbackKey)) {
                                    alreadyInstrumented[0] = true;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (!valid[0] || !recordingFieldMatched[0] || alreadyInstrumented[0] || matches.size() != targetsByKey.size()) {
            return false;
        }
        for (final String key : targetsByKey.keySet()) {
            if (!Integer.valueOf(1).equals(matches.get(key)) || !Boolean.TRUE.equals(hasCode.get(key))) {
                return false;
            }
        }
        return true;
    }

    private static String methodKey(final String name, final String descriptor) {
        return name + descriptor;
    }
}
