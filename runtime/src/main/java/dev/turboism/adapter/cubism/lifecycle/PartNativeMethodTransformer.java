package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.internal.Requirements;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-selector ASM transformer for verified native part mutation entry points. */
public final class PartNativeMethodTransformer implements ClassFileTransformer {

    private static final String BRIDGE = "dev/turboism/adapter/cubism/lifecycle/NativePartLifecycleBridge";

    private final String sourceOwner;
    private final String nameMethod;
    private final String nameDescriptor;
    private final String formOwner;
    private final String opacityMethod;
    private final String opacityDescriptor;
    private final ClassLoader expectedClassLoader;

    public PartNativeMethodTransformer(
            final String sourceOwner,
            final String nameMethod,
            final String nameDescriptor,
            final String formOwner,
            final String opacityMethod,
            final String opacityDescriptor,
            final ClassLoader expectedClassLoader) {
        this.sourceOwner = Requirements.text(sourceOwner, "sourceOwner");
        this.nameMethod = Requirements.text(nameMethod, "nameMethod");
        this.nameDescriptor = Requirements.text(nameDescriptor, "nameDescriptor");
        this.formOwner = formOwner;
        this.opacityMethod = opacityMethod;
        this.opacityDescriptor = opacityDescriptor;
        this.expectedClassLoader = expectedClassLoader;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader loader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        final boolean matchesSource = HostClassWriters.matchesOptionalLoaderTarget(
                sourceOwner, className, expectedClassLoader, loader, classfileBuffer);
        final boolean matchesForm = formOwner != null
                && HostClassWriters.matchesOptionalLoaderTarget(
                        formOwner, className, expectedClassLoader, loader, classfileBuffer);
        if (!matchesSource && !matchesForm) {
            return null;
        }
        final boolean[] transformed = {false};
        return HostClassWriters.rewriteClass(
                classfileBuffer,
                loader,
                writer -> new ClassVisitor(Opcodes.ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        if (matchesSource && nameMethod.equals(name) && nameDescriptor.equals(descriptor)) {
                            transformed[0] = true;
                            return instrumentString(delegate);
                        }
                        if (matchesForm
                                && opacityMethod != null
                                && opacityDescriptor != null
                                && opacityMethod.equals(name)
                                && opacityDescriptor.equals(descriptor)) {
                            transformed[0] = true;
                            return instrumentFloat(delegate);
                        }
                        return delegate;
                    }
                },
                () -> transformed[0]);
    }

    private static MethodVisitor instrumentString(final MethodVisitor delegate) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private final Label start = new Label();
            private final Label end = new Label();
            private final Label handler = new Label();

            @Override
            public void visitCode() {
                super.visitCode();
                visitVarInsn(Opcodes.ALOAD, 0);
                visitVarInsn(Opcodes.ALOAD, 1);
                visitMethodInsn(
                        Opcodes.INVOKESTATIC,
                        BRIDGE,
                        "beforeNativeName",
                        "(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;",
                        false);
                visitVarInsn(Opcodes.ASTORE, 1);
                visitLabel(start);
            }

            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "afterNative", "()V", false);
                }
                super.visitInsn(opcode);
            }

            @Override
            public void visitMaxs(final int maxStack, final int maxLocals) {
                visitLabel(end);
                visitTryCatchBlock(start, end, handler, null);
                visitLabel(handler);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "failedNative", "()V", false);
                visitInsn(Opcodes.ATHROW);
                super.visitMaxs(maxStack, maxLocals);
            }
        };
    }

    private static MethodVisitor instrumentFloat(final MethodVisitor delegate) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private final Label start = new Label();
            private final Label end = new Label();
            private final Label handler = new Label();

            @Override
            public void visitCode() {
                super.visitCode();
                visitVarInsn(Opcodes.ALOAD, 0);
                visitVarInsn(Opcodes.FLOAD, 1);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "beforeNativeOpacity", "(Ljava/lang/Object;F)F", false);
                visitVarInsn(Opcodes.FSTORE, 1);
                visitLabel(start);
            }

            @Override
            public void visitInsn(final int opcode) {
                if (opcode == Opcodes.RETURN) {
                    visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "afterNative", "()V", false);
                }
                super.visitInsn(opcode);
            }

            @Override
            public void visitMaxs(final int maxStack, final int maxLocals) {
                visitLabel(end);
                visitTryCatchBlock(start, end, handler, null);
                visitLabel(handler);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "failedNative", "()V", false);
                visitInsn(Opcodes.ATHROW);
                super.visitMaxs(maxStack, maxLocals);
            }
        };
    }
}
