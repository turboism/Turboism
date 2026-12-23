package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.internal.Requirements;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.concurrent.atomic.AtomicLong;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Instruments the two verified {@code CEUpdateManager} selection-mutation methods
 * ({@code setSelection} and {@code updateSelectionBySelectorSelected}) to invoke a loader-neutral
 * {@link Runnable} callback stored in {@link System#getProperties()} on normal return.
 *
 * <p>Fail-closed admission: both exact public instance methods with their exact descriptors must
 * exist on the target class in the expected class loader, and neither may already be instrumented.
 * The injected callback sits inside a {@code try}/{@code catch Throwable} block immediately before
 * each {@code RETURN} instruction, so exceptions thrown by the host method do not trigger a
 * notification and no hook fault can escape back into Cubism.</p>
 */
public final class NativeSelectionChangeTransformer implements ClassFileTransformer {

    /** Internal JVM name of Cubism's {@code CEUpdateManager} class. */
    public static final String OWNER_INTERNAL_NAME = "com/live2d/cubism/CEUpdateManager";

    /** Verified method name for explicit selection updates on {@code CEUpdateManager}. */
    public static final String SET_SELECTION_NAME = "setSelection";

    /** Verified JVM method descriptor for {@link #SET_SELECTION_NAME}. */
    public static final String SET_SELECTION_DESCRIPTOR = "(Ljava/lang/Object;Ljava/util/List;ZZ)V";

    /** Verified method name for selector-driven selection refreshes on {@code CEUpdateManager}. */
    public static final String REFRESH_SELECTION_NAME = "updateSelectionBySelectorSelected";

    /** Verified JVM method descriptor for {@link #REFRESH_SELECTION_NAME}. */
    public static final String REFRESH_SELECTION_DESCRIPTOR = "(Ljava/lang/Object;ZZZ)V";

    private static final String RUNNABLE_INTERNAL = "java/lang/Runnable";
    private static final String THROWABLE_INTERNAL = "java/lang/Throwable";

    private final String ownerInternalName;
    private final String setSelectionName;
    private final String setSelectionDescriptor;
    private final String refreshSelectionName;
    private final String refreshSelectionDescriptor;
    private final ClassLoader expectedClassLoader;
    private final String callbackKey;
    private final AtomicLong successfulTransformations = new AtomicLong();

    /**
     * Creates a fail-closed transformer for the two verified selection-mutation methods.
     *
     * @param ownerInternalName JVM internal name of the target owner class
     * @param setSelectionName verified method name for explicit selection updates
     * @param setSelectionDescriptor verified void JVM method descriptor for {@code setSelectionName}
     * @param refreshSelectionName verified method name for selector-driven selection refreshes
     * @param refreshSelectionDescriptor verified void JVM method descriptor for {@code refreshSelectionName}
     * @param expectedClassLoader expected host class loader, or {@code null} to accept any loader
     * @param callbackKey system-property key storing the loader-neutral {@link Runnable} callback
     */
    public NativeSelectionChangeTransformer(
            final String ownerInternalName,
            final String setSelectionName,
            final String setSelectionDescriptor,
            final String refreshSelectionName,
            final String refreshSelectionDescriptor,
            final ClassLoader expectedClassLoader,
            final String callbackKey) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.setSelectionName = Requirements.text(setSelectionName, "setSelectionName");
        this.setSelectionDescriptor = Requirements.text(setSelectionDescriptor, "setSelectionDescriptor");
        this.refreshSelectionName = Requirements.text(refreshSelectionName, "refreshSelectionName");
        this.refreshSelectionDescriptor = Requirements.text(refreshSelectionDescriptor, "refreshSelectionDescriptor");
        if (!this.setSelectionDescriptor.endsWith(")V") || !this.refreshSelectionDescriptor.endsWith(")V")) {
            throw new IllegalArgumentException("Selection hooks must target void methods.");
        }
        this.expectedClassLoader = expectedClassLoader;
        this.callbackKey = Requirements.text(callbackKey, "callbackKey");
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (!HostClassWriters.matchesOptionalLoaderTarget(
                ownerInternalName, className, expectedClassLoader, loader, classfileBuffer)) {
            return null;
        }
        final ClassReader reader = HostClassWriters.newClassReader(classfileBuffer);
        if (!hasBothUninstrumentedMethods(reader)) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final int[] patchedMethods = {0};
        final ClassVisitor visitor =
                HostClassWriters.preservingClassVersion(classfileBuffer, new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (!isTargetMethod(name, descriptor)) {
                            return delegate;
                        }
                        patchedMethods[0]++;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    emitFailOpenCallback(mv, callbackKey);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                });
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        if (patchedMethods[0] != 2) {
            return null;
        }
        successfulTransformations.incrementAndGet();
        return writer.toByteArray();
    }

    /**
     * Counts emitted patches so tests and installers can verify instrumentation ran.
     *
     * @return number of successful bytecode transformations emitted by this instance
     */
    public long successfulTransformationCount() {
        return successfulTransformations.get();
    }

    private boolean isTargetMethod(final String name, final String descriptor) {
        return (setSelectionName.equals(name) && setSelectionDescriptor.equals(descriptor))
                || (refreshSelectionName.equals(name) && refreshSelectionDescriptor.equals(descriptor));
    }

    private boolean hasBothUninstrumentedMethods(final ClassReader reader) {
        if (!ownerInternalName.equals(reader.getClassName())) {
            return false;
        }
        final int[] setMatches = {0};
        final int[] refreshMatches = {0};
        final boolean[] valid = {true};
        final boolean[] setHasCode = {false};
        final boolean[] refreshHasCode = {false};
        final boolean[] alreadyInstrumented = {false};
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final boolean isSet =
                                setSelectionName.equals(name) && setSelectionDescriptor.equals(descriptor);
                        final boolean isRefresh =
                                refreshSelectionName.equals(name) && refreshSelectionDescriptor.equals(descriptor);
                        if (!isSet && !isRefresh) {
                            return null;
                        }
                        if (isSet) {
                            setMatches[0]++;
                        } else {
                            refreshMatches[0]++;
                        }
                        valid[0] &= (access & Opcodes.ACC_PUBLIC) != 0
                                && (access & Opcodes.ACC_STATIC) == 0
                                && (access & Opcodes.ACC_ABSTRACT) == 0
                                && (access & Opcodes.ACC_NATIVE) == 0;
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitCode() {
                                if (isSet) {
                                    setHasCode[0] = true;
                                } else {
                                    refreshHasCode[0] = true;
                                }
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
        return valid[0]
                && setMatches[0] == 1
                && refreshMatches[0] == 1
                && setHasCode[0]
                && refreshHasCode[0]
                && !alreadyInstrumented[0];
    }

    private static void emitFailOpenCallback(final MethodVisitor mv, final String callbackKey) {
        final Label receiver = new Label();
        final Label start = new Label();
        final Label end = new Label();
        final Label failure = new Label();
        final Label done = new Label();
        mv.visitTryCatchBlock(start, end, failure, THROWABLE_INTERNAL);
        mv.visitLabel(start);
        SlotBridgeEmitter.emitGetSystemProperties(mv);
        mv.visitLdcInsn(callbackKey);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, "java/util/Properties", "get", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, RUNNABLE_INTERNAL);
        mv.visitJumpInsn(Opcodes.IFNE, receiver);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, end);
        mv.visitLabel(receiver);
        mv.visitTypeInsn(Opcodes.CHECKCAST, RUNNABLE_INTERNAL);
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, RUNNABLE_INTERNAL, "run", "()V", true);
        mv.visitLabel(end);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(failure);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }
}
