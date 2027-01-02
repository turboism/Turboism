package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private transform guard and instance-method ASM rewrite support shared by
 * {@link ObjectContextMenuNativeMethodTransformer} and
 * {@link ObjectContextMenuAppendNativeMethodTransformer}.
 */
final class ObjectContextMenuTransformerSupport {

    private static final String DIAGNOSTICS_CHANNEL = "context-menu";

    private ObjectContextMenuTransformerSupport() {}

    @FunctionalInterface
    interface MethodVisitorFactory {
        MethodVisitor wrap(MethodVisitor delegate, int classVersion);
    }

    static byte[] transform(
            final String ownerInternalName,
            final ClassLoader expectedClassLoader,
            final ClassLoader loader,
            final String className,
            final byte[] classfileBuffer,
            final BiFunction<String, byte[], byte[]> transformMatched) {
        if (!ownerInternalName.equals(className) || classfileBuffer == null) {
            return null;
        }
        if (loader != expectedClassLoader) {
            RuntimeDiagnostics.warn(
                    DIAGNOSTICS_CHANNEL,
                    "Context-menu transform skipped for " + className + " under loader " + loader + " (expected "
                            + expectedClassLoader + ")");
            return null;
        }
        try {
            return transformMatched.apply(className, classfileBuffer);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            // A throwing transformer must fail the weave, not the host class load.
            RuntimeDiagnostics.error(
                    DIAGNOSTICS_CHANNEL,
                    "Context-menu transform failed for " + className + " ("
                            + failure.getClass().getName() + ": " + failure.getMessage() + ")",
                    null);
            return null;
        }
    }

    static byte[] rewriteInstanceMethod(
            final byte[] classfileBuffer,
            final ClassLoader expectedClassLoader,
            final String methodName,
            final String descriptor,
            final MethodVisitorFactory methodVisitorFactory,
            final BooleanSupplier shouldEmit) {
        return AdapterBytecode.rewriteClass(
                classfileBuffer,
                expectedClassLoader,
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
                        if ((access & Opcodes.ACC_STATIC) != 0
                                || !methodName.equals(name)
                                || !descriptor.equals(methodDescriptor)) {
                            return delegate;
                        }
                        return methodVisitorFactory.wrap(delegate, classVersion);
                    }
                },
                shouldEmit);
    }
}
