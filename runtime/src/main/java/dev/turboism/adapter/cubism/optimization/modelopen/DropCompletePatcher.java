package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Completes accepted OS drag-and-drop sessions in {@code com/live2d/ui/event/a/a} immediately
 * after {@code Transferable.getTransferData} copies the payload.
 */
public final class DropCompletePatcher {

    private static final String CONTRACT_ID = "modelopen-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Internal JVM name of Cubism's shared drop-payload helper class. */
    public static final String EVENT_DROP_HELPER = OptimizationModelHostNames.EVENT_DROP_HELPER;

    private static final String DROP_EVENT_PARAM_PREFIX = "(Ljava/awt/dnd/DropTargetDropEvent;)";
    private static final String DROP_EVENT_OWNER = "java/awt/dnd/DropTargetDropEvent";
    private static final String ACCEPT_DROP_NAME = "acceptDrop";
    private static final String ACCEPT_DROP_DESC = "(I)V";
    private static final String DROP_COMPLETE_NAME = "dropComplete";
    private static final String DROP_COMPLETE_DESC = "(Z)V";
    private static final String TRANSFERABLE_OWNER = "java/awt/datatransfer/Transferable";
    private static final String GET_TRANSFER_DATA_NAME = "getTransferData";
    private static final String GET_TRANSFER_DATA_DESC = "(Ljava/awt/datatransfer/DataFlavor;)Ljava/lang/Object;";
    private static final String BRIDGE_OWNER = "dev/turboism/adapter/cubism/optimization/modelopen/DropCompleteBridge";
    private static final String COMPLETE_DROP_NAME = "completeDrop";
    private static final String COMPLETE_DROP_DESC = "(Ljava/awt/dnd/DropTargetDropEvent;)V";
    private static final int STATIC_EVENT_PARAM_SLOT = 0;

    private DropCompletePatcher() {}

    /**
     * Rewrites {@code com/live2d/ui/event/a/a} static drop-extraction methods to invoke
     * {@link DropCompleteBridge#completeDrop(java.awt.dnd.DropTargetDropEvent)} immediately after
     * reading transfer data.
     *
     * @param internalName JVM internal name of the class being loaded
     * @param loader host class loader for frame computation
     * @param classfileBuffer original or previously transformed classfile bytes
     * @return patched classfile bytes when at least one drop extraction site was rewritten, or {@code null}
     */
    public static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (!EVENT_DROP_HELPER.equals(internalName) || classfileBuffer == null) {
            return null;
        }
        return tryPatch(loader, classfileBuffer);
    }

    /**
     * Rewrites {@code com/live2d/ui/event/a/a} static drop-extraction methods when they accept a
     * drop without completing it.
     *
     * @param loader host class loader for frame computation
     * @param classfileBuffer original or previously transformed classfile bytes
     * @return patched classfile bytes when at least one drop extraction site was rewritten, or {@code null}
     */
    public static byte[] tryPatch(final ClassLoader loader, final byte[] classfileBuffer) {
        if (classfileBuffer == null) {
            return null;
        }
        final ClassReader reader = HostClassWriters.newClassReader(classfileBuffer);
        if (!EVENT_DROP_HELPER.equals(reader.getClassName()) || HostClassWriters.callsOwner(reader, BRIDGE_OWNER)) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final boolean[] patched = new boolean[1];
        final ClassVisitor visitor =
                new ClassVisitor(ASM9, HostClassWriters.preservingClassVersion(classfileBuffer, writer)) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if ((access & org.objectweb.asm.Opcodes.ACC_STATIC) == 0
                                || !desc.startsWith(DROP_EVENT_PARAM_PREFIX)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            private boolean sawAcceptDrop;
                            private boolean sawDropComplete;

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if (opcode == INVOKEVIRTUAL
                                        && DROP_EVENT_OWNER.equals(owner)
                                        && ACCEPT_DROP_NAME.equals(mName)
                                        && ACCEPT_DROP_DESC.equals(mDesc)) {
                                    sawAcceptDrop = true;
                                } else if (opcode == INVOKEVIRTUAL
                                        && DROP_EVENT_OWNER.equals(owner)
                                        && DROP_COMPLETE_NAME.equals(mName)
                                        && DROP_COMPLETE_DESC.equals(mDesc)) {
                                    sawDropComplete = true;
                                }
                                super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
                                if (sawAcceptDrop
                                        && !sawDropComplete
                                        && opcode == INVOKEINTERFACE
                                        && TRANSFERABLE_OWNER.equals(owner)
                                        && GET_TRANSFER_DATA_NAME.equals(mName)
                                        && GET_TRANSFER_DATA_DESC.equals(mDesc)) {
                                    patched[0] = true;
                                    super.visitVarInsn(ALOAD, STATIC_EVENT_PARAM_SLOT);
                                    super.visitMethodInsn(
                                            INVOKESTATIC, BRIDGE_OWNER, COMPLETE_DROP_NAME, COMPLETE_DROP_DESC, false);
                                }
                            }
                        };
                    }
                };
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        return patched[0] ? writer.toByteArray() : null;
    }
}
