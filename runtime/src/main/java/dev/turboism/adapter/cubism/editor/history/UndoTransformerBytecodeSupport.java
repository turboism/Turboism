package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import java.util.function.BooleanSupplier;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private ASM rewrite and {@code BiConsumer} observe-callback emission support shared by
 * {@link NativeUndoManagerTransformer} and {@link SwingUndoTransformer}.
 */
final class UndoTransformerBytecodeSupport {

    static final String BI_CONSUMER_OWNER = "java/util/function/BiConsumer";
    static final String BI_CONSUMER_ACCEPT = "accept";
    static final String BI_CONSUMER_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)V";

    private UndoTransformerBytecodeSupport() {}

    @FunctionalInterface
    interface MethodVisitorFactory {
        MethodVisitor wrap(MethodVisitor delegate, int classVersion, String methodKey);
    }

    static String methodKey(final String name, final String descriptor) {
        return name + descriptor;
    }

    static byte[] rewriteMethods(
            final ClassReader reader,
            final ClassLoader loader,
            final MethodVisitorFactory methodVisitorFactory,
            final BooleanSupplier shouldEmit) {
        return AdapterBytecode.rewriteClass(
                reader,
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
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor delegate =
                                super.visitMethod(access, name, descriptor, signature, exceptions);
                        return methodVisitorFactory.wrap(delegate, classVersion, methodKey(name, descriptor));
                    }
                },
                shouldEmit);
    }

    static void emitBiConsumerLocalArgsCallback(
            final MethodVisitor mv,
            final int classVersion,
            final String callbackKey,
            final int receiverLocal,
            final int argLocal,
            final boolean restoreBooleanTrueOnFailure) {
        emitBiConsumerCallback(
                mv,
                classVersion,
                callbackKey,
                receiverLocal,
                () -> mv.visitVarInsn(Opcodes.ALOAD, argLocal),
                restoreBooleanTrueOnFailure);
    }

    static void emitBiConsumerTokenCallback(
            final MethodVisitor mv,
            final int classVersion,
            final String callbackKey,
            final int receiverLocal,
            final String operationToken) {
        emitBiConsumerCallback(
                mv, classVersion, callbackKey, receiverLocal, () -> mv.visitLdcInsn(operationToken), false);
    }

    private static void emitBiConsumerCallback(
            final MethodVisitor mv,
            final int classVersion,
            final String callbackKey,
            final int receiverLocal,
            final Runnable emitSecondArg,
            final boolean restoreBooleanTrueOnFailure) {
        final Label fallback = new Label();
        final Label start = new Label();
        final Label end = new Label();
        final Label failure = new Label();
        final Label done = new Label();
        mv.visitTryCatchBlock(start, end, failure, "java/lang/Throwable");
        mv.visitLabel(start);
        SlotBridgeEmitter.emitTypedConsult(mv, classVersion, callbackKey, BI_CONSUMER_OWNER, fallback);
        mv.visitVarInsn(Opcodes.ALOAD, receiverLocal);
        emitSecondArg.run();
        mv.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, BI_CONSUMER_OWNER, BI_CONSUMER_ACCEPT, BI_CONSUMER_DESCRIPTOR, true);
        mv.visitJumpInsn(Opcodes.GOTO, end);
        mv.visitLabel(fallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(end);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(failure);
        mv.visitInsn(Opcodes.POP);
        if (restoreBooleanTrueOnFailure) {
            // Exception handler clears operand stack; restore the verified true return value.
            mv.visitInsn(Opcodes.ICONST_1);
        }
        mv.visitLabel(done);
    }
}
