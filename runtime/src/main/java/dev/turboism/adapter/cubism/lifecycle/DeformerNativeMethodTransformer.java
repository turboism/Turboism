package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.adapter.cubism.optimization.HostClassWriters;
import dev.turboism.internal.Requirements;
import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/** Exact-selector ASM transformer for verified native deformer mutation entry points. */
public final class DeformerNativeMethodTransformer implements ClassFileTransformer {

    private static final String BRIDGE = "dev/turboism/adapter/cubism/lifecycle/NativeDeformerLifecycleBridge";

    private final String formOwner;
    private final String opacityMethod;
    private final String opacityDescriptor;
    private final String sourceOwner;
    private final String visibleMethod;
    private final String visibleDescriptor;
    private final String lockedMethod;
    private final String lockedDescriptor;
    private final String rotationSourceOwner;
    private final String baseAngleMethod;
    private final String baseAngleDescriptor;
    private final ClassLoader expectedClassLoader;

    public DeformerNativeMethodTransformer(
            final String formOwner,
            final String opacityMethod,
            final String opacityDescriptor,
            final String sourceOwner,
            final String visibleMethod,
            final String visibleDescriptor,
            final String lockedMethod,
            final String lockedDescriptor,
            final String rotationSourceOwner,
            final String baseAngleMethod,
            final String baseAngleDescriptor,
            final ClassLoader expectedClassLoader) {
        this.formOwner = Requirements.text(formOwner, "formOwner");
        this.opacityMethod = Requirements.text(opacityMethod, "opacityMethod");
        this.opacityDescriptor = Requirements.text(opacityDescriptor, "opacityDescriptor");
        this.sourceOwner = Requirements.text(sourceOwner, "sourceOwner");
        this.visibleMethod = Requirements.text(visibleMethod, "visibleMethod");
        this.visibleDescriptor = Requirements.text(visibleDescriptor, "visibleDescriptor");
        this.lockedMethod = Requirements.text(lockedMethod, "lockedMethod");
        this.lockedDescriptor = Requirements.text(lockedDescriptor, "lockedDescriptor");
        this.rotationSourceOwner = Requirements.text(rotationSourceOwner, "rotationSourceOwner");
        this.baseAngleMethod = Requirements.text(baseAngleMethod, "baseAngleMethod");
        this.baseAngleDescriptor = Requirements.text(baseAngleDescriptor, "baseAngleDescriptor");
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
        final boolean matchesForm = HostClassWriters.matchesOptionalLoaderTarget(
                formOwner, className, expectedClassLoader, loader, classfileBuffer);
        final boolean matchesSource = HostClassWriters.matchesOptionalLoaderTarget(
                sourceOwner, className, expectedClassLoader, loader, classfileBuffer);
        final boolean matchesRotation = HostClassWriters.matchesOptionalLoaderTarget(
                rotationSourceOwner, className, expectedClassLoader, loader, classfileBuffer);
        if (!matchesForm && !matchesSource && !matchesRotation) {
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
                        if (matchesForm && opacityMethod.equals(name) && opacityDescriptor.equals(descriptor)) {
                            transformed[0] = true;
                            return instrumentFloat(delegate, "beforeNativeOpacity");
                        }
                        if (matchesSource && visibleMethod.equals(name) && visibleDescriptor.equals(descriptor)) {
                            transformed[0] = true;
                            return instrumentBoolean(delegate, "beforeNativeVisible");
                        }
                        if (matchesSource && lockedMethod.equals(name) && lockedDescriptor.equals(descriptor)) {
                            transformed[0] = true;
                            return instrumentBoolean(delegate, "beforeNativeLocked");
                        }
                        if (matchesRotation && baseAngleMethod.equals(name) && baseAngleDescriptor.equals(descriptor)) {
                            transformed[0] = true;
                            return instrumentFloat(delegate, "beforeNativeBaseAngle");
                        }
                        return delegate;
                    }
                },
                () -> transformed[0]);
    }

    private static MethodVisitor instrumentFloat(final MethodVisitor delegate, final String beforeMethod) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private final Label start = new Label();
            private final Label end = new Label();
            private final Label handler = new Label();

            @Override
            public void visitCode() {
                super.visitCode();
                visitVarInsn(Opcodes.ALOAD, 0);
                visitVarInsn(Opcodes.FLOAD, 1);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, beforeMethod, "(Ljava/lang/Object;F)F", false);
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

    private static MethodVisitor instrumentBoolean(final MethodVisitor delegate, final String beforeMethod) {
        return new MethodVisitor(Opcodes.ASM9, delegate) {
            private final Label start = new Label();
            private final Label end = new Label();
            private final Label handler = new Label();

            @Override
            public void visitCode() {
                super.visitCode();
                visitVarInsn(Opcodes.ALOAD, 0);
                visitVarInsn(Opcodes.ILOAD, 1);
                visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, beforeMethod, "(Ljava/lang/Object;Z)Z", false);
                visitVarInsn(Opcodes.ISTORE, 1);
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
