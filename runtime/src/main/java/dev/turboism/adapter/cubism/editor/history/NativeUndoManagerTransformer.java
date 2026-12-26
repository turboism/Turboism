package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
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
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Instruments the verified host {@code CUndoManager} class to report {@code addEdit}, {@code undo},
 * {@code redo}, {@code clear}, {@code revert}, and {@code undoRedoTo} invocations to a
 * loader-neutral {@link BiConsumer} slot.
 *
 * <p>Injected bytecode links only against JDK types and wraps the callback in a
 * {@code try}/{@code catch Throwable} block whose handler discards failures so no instrumentation
 * fault can disturb host undo behaviour.</p>
 */
public final class NativeUndoManagerTransformer implements TargetedClassFileTransformer {

    private static final String CONTRACT_ID = "native-undo-manager";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final String BI_CONSUMER_OWNER = "java/util/function/BiConsumer";
    private static final String BI_CONSUMER_ACCEPT = "accept";
    private static final String BI_CONSUMER_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";

    /**
     * One verified state-mutation method target on {@code CUndoManager}.
     *
     * @param methodName verified JVM method name
     * @param descriptor verified JVM method descriptor
     * @param operationToken operation token emitted to the bridge callback
     * @param passesFirstObjectArg whether to pass local slot 1 (the edit) instead of {@code operationToken}
     */
    public record MethodTarget(
            String methodName, String descriptor, String operationToken, boolean passesFirstObjectArg) {
        /**
         * Validates non-blank method target components.
         *
         * @param methodName verified JVM method name
         * @param descriptor verified JVM method descriptor
         * @param operationToken operation token emitted to the bridge callback
         * @param passesFirstObjectArg whether to pass local slot 1 instead of {@code operationToken}
         */
        public MethodTarget {
            methodName = Requirements.text(methodName, "methodName");
            descriptor = Requirements.text(descriptor, "descriptor");
            operationToken = Requirements.text(operationToken, "operationToken");
        }
    }

    private final String ownerInternalName;
    private final Map<String, MethodTarget> targetsByKey;
    private final ClassLoader expectedClassLoader;
    private final String callbackKey;
    private final AtomicLong successfulTransformations = new AtomicLong();

    /**
     * Creates a transformer for verified {@code CUndoManager} state-mutation methods.
     *
     * @param ownerInternalName JVM internal name of the verified {@code CUndoManager} class
     * @param targets exact method targets to instrument on {@code ownerInternalName}
     * @param expectedClassLoader defining loader to match, or {@code null} to match any loader
     * @param callbackKey system-property key holding the loader-neutral {@link BiConsumer}
     */
    public NativeUndoManagerTransformer(
            final String ownerInternalName,
            final List<MethodTarget> targets,
            final ClassLoader expectedClassLoader,
            final String callbackKey) {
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
        if (!hasAllUninstrumentedTargets(reader)) {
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
                        final MethodTarget target = targetsByKey.get(methodKey(name, descriptor));
                        if (target == null) {
                            return delegate;
                        }
                        patched[0]++;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                final Label fallback = new Label();
                                final Label done = new Label();
                                final Label start = new Label();
                                final Label end = new Label();
                                final Label failure = new Label();
                                visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
                                visitLabel(start);
                                SlotBridgeEmitter.emitTypedConsult(
                                        mv, classVersion, callbackKey, BI_CONSUMER_OWNER, fallback);
                                visitVarInsn(Opcodes.ALOAD, 0);
                                if (target.passesFirstObjectArg()) {
                                    visitVarInsn(Opcodes.ALOAD, 1);
                                } else {
                                    visitLdcInsn(target.operationToken());
                                }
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
        final Map<String, Boolean> hasCode = new LinkedHashMap<>();
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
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
        if (!valid[0] || alreadyInstrumented[0] || matches.size() != targetsByKey.size()) {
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
