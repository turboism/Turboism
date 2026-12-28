package dev.turboism.adapter.cubism.integration;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.ModuleClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.adapter.cubism.optimization.TransformOutcome;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Set;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Injects a {@link Runnable} ingress call at every {@code RETURN} of the host dialog's
 * private build/reuse method {@code com.live2d.cubism.doc.webSocket.y.b(owner)}.
 *
 * <p>The seam is the return of {@code y.b}, not the {@code y.a} show entry: javap evidence
 * shows {@code y.a} ends in {@code aa.a(...)} → {@code JDialog.setVisible(true)} on a
 * non-MODELESS dialog, which blocks the calling thread until the dialog closes. {@code y.b}
 * runs on the EDT immediately before that blocking show on every open path — first build,
 * same-owner reuse, and owner-switch rebuild — so the epilogue is where
 * {@link NativeEditToggleInjector#ensureInjected()} can (re)install the edit checkbox in time
 * for it to be visible when the dialog appears.</p>
 *
 * <p>The epilogue reads a {@link Runnable} from {@code System.getProperties()} under a fixed
 * key and runs it, wrapped in a {@code Throwable} catch: a failing or absent ingress can
 * never disturb the native dialog build. The injected code links against JDK types only, so
 * the transformed host class never references a Turboism type.</p>
 *
 * <p>Matching is exact: one owner internal name, one method name, one descriptor
 * ({@code (Lcom/live2d/ui/window/X;)V} on 5.2.03, {@code (Lcom/live2d/ui/window/V;)V} on
 * 5.3.x), optional single class loader, and the reviewed access-flag mask (private final;
 * a static or public replacement is refused). Anything else is returned untransformed.</p>
 */
public final class NativeEditToggleShowTransformer implements ModuleClassFileTransformer, TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load("native-edit-toggle-show");

    /** What the transformer concluded, for diagnostics and tests. */
    public enum Outcome {
        /** The target class has not been defined yet. */
        NONE,
        /** The exact method was found with the required shape and was patched. */
        PATCHED,
        /**
         * The owner matched but the method was absent, duplicated, or carried flags outside
         * the reviewed mask; the class was returned untouched.
         */
        SHAPE_REJECTED
    }

    private final String ownerInternalName;
    private final String methodName;
    private final String descriptor;
    private final int requiredAccess;
    private final int forbiddenAccess;
    private final ClassLoader expectedClassLoader;
    private final String ingressKey;
    private final TransformOutcome<Outcome> outcome = new TransformOutcome<>(Outcome.NONE);

    /**
     * Creates a transformer for the exact dialog build method.
     *
     * @param ownerInternalName JVM internal name of the declaring class
     * @param methodName        the exact method name
     * @param descriptor        the exact method descriptor; must be {@code (L<ref>;)V}
     * @param expectedClassLoader the only loader whose classes are transformed; null matches any
     * @param ingressKey        system-property key holding the {@link Runnable} ingress
     */
    public NativeEditToggleShowTransformer(
            final String ownerInternalName,
            final String methodName,
            final String descriptor,
            final ClassLoader expectedClassLoader,
            final String ingressKey) {
        this.ownerInternalName = Requirements.text(ownerInternalName, "ownerInternalName");
        this.methodName = Requirements.text(methodName, "methodName");
        this.descriptor = Requirements.text(descriptor, "descriptor");
        if (!descriptor.startsWith("(L") || !descriptor.endsWith(";)V")) {
            throw new IllegalArgumentException("descriptor must be (L<ref>;)V: " + descriptor);
        }
        // The build method is private final (0x0012); a static or public replacement is not
        // the reviewed shape and must be refused rather than patched.
        this.requiredAccess = Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL;
        this.forbiddenAccess = Opcodes.ACC_STATIC;
        this.expectedClassLoader = expectedClassLoader;
        this.ingressKey = Requirements.text(ingressKey, "ingressKey");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(ownerInternalName);
    }

    /**
     * Latest observed outcome; {@code NONE} until the owner class has been offered.
     *
     * @return the outcome
     */
    public Outcome outcome() {
        return outcome.outcome();
    }

    /**
     * Human-readable detail for a non-clean outcome, or the empty string.
     *
     * @return the diagnostic
     */
    public String diagnostic() {
        return outcome.diagnostic();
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
        try {
            return rewrite(classfileBuffer, loader);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            outcome.set(Outcome.SHAPE_REJECTED);
            outcome.setDiagnosticIfEmpty("transform failed: " + failure);
            return null;
        }
    }

    private byte[] rewrite(final byte[] classfileBuffer, final ClassLoader loader) {
        final int[] matches = {0};
        final boolean[] patched = {false};
        final byte[] result = AdapterBytecode.rewriteClass(
                classfileBuffer,
                loader,
                writer -> new ClassVisitor(Opcodes.ASM9, writer) {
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
                            final String methodDescriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, methodDescriptor, signature, exceptions);
                        if (!methodName.equals(name) || !descriptor.equals(methodDescriptor)) {
                            return delegate;
                        }
                        matches[0]++;
                        if ((access & requiredAccess) != requiredAccess || (access & forbiddenAccess) != 0) {
                            return delegate;
                        }
                        patched[0] = true;
                        return new MethodVisitor(Opcodes.ASM9, delegate) {
                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    injectIngress(mv, classVersion);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                () -> matches[0] == 1 && patched[0]);
        if (result == null) {
            outcome.set(Outcome.SHAPE_REJECTED);
            outcome.setDiagnosticIfEmpty(ownerInternalName + "." + methodName + descriptor + " matches=" + matches[0]
                    + " patched=" + patched[0]);
            return null;
        }
        outcome.set(Outcome.PATCHED);
        return result;
    }

    /**
     * Emits the guarded ingress call before a {@code RETURN}:
     *
     * <pre>
     * try {
     *   Object r = System.getProperties().get(key);
     *   if (r instanceof Runnable) ((Runnable) r).run();
     * } catch (Throwable ignored) {
     * FatalErrors.rethrowIfFatal(ignored); }
     * </pre>
     */
    private void injectIngress(final MethodVisitor mv, final int classVersion) {
        final Label start = new Label();
        final Label end = new Label();
        final Label handler = new Label();
        final Label ingress = new Label();
        final Label done = new Label();

        mv.visitTryCatchBlock(start, end, handler, "java/lang/Throwable");
        mv.visitLabel(start);
        SlotBridgeEmitter.emitGetSlot(mv, classVersion, ingressKey);
        mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.INSTANCEOF, "java/lang/Runnable");
        mv.visitJumpInsn(Opcodes.IFNE, ingress);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, end);
        mv.visitLabel(ingress);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Runnable");
        mv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "java/lang/Runnable", "run", "()V", true);
        mv.visitLabel(end);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(handler);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(done);
    }
}
