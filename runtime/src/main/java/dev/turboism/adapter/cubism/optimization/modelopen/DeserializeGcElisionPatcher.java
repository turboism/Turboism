package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.optimization.SingleTargetPatchTracker;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/**
 * Removes unconditional {@link System#gc()} pauses from Cubism's {@code UUSerialize}
 * deserialization entry points and modeling document open controllers.
 */
final class DeserializeGcElisionPatcher {

    private static final String CONTRACT_ID = "modelopen-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String TARGET_INTERNAL_NAME = "com/live2d/serialize/UUSerialize";
    static final String APP_CTRL_IMPL_PREFIX = "com/live2d/cubism/appCtrlImpl/";
    static final String MODELING_DOC_OPEN_METHOD_NAME = OptimizationCommonHostNames.MODELING_DOC_OPEN_METHOD_NAME;
    static final String MODELING_DOC_OPEN_METHOD_DESC =
            "(Lcom/live2d/cubism/CEAppCtrl;Ljava/lang/String;Lcom/live2d/cubism/doc/model/CModelSource;"
                    + OptimizationModelHostNames.MODELING_DOC_OPEN_METHOD_DESC;

    private static final String DESERIALIZE_FROM_FILE = "deserializeFromFile";
    private static final String DESERIALIZE_FROM_BYTES = "deserializeFromBytes";
    private static final String SYSTEM_OWNER = "java/lang/System";
    private static final String GC_METHOD_NAME = "gc";
    private static final String VOID_NO_ARG_DESC = "()V";
    private static final char INNER_CLASS_SEPARATOR = '$';
    private static final SingleTargetPatchTracker APP_CTRL_COMPLETION = new SingleTargetPatchTracker();

    private DeserializeGcElisionPatcher() {}

    static boolean isAppCtrlCompletedFor(final ClassLoader loader) {
        return APP_CTRL_COMPLETION.isCompleted(loader);
    }

    /**
     * Checks whether a class internal name is eligible for explicit GC elision.
     *
     * @param internalName JVM internal name of the class under inspection
     * @return {@code true} for {@code UUSerialize} or top-level {@code appCtrlImpl} classes
     */
    static boolean isCandidateTarget(final String internalName) {
        if (internalName == null) {
            return false;
        }
        return TARGET_INTERNAL_NAME.equals(internalName) || isAppCtrlImplTopLevel(internalName);
    }

    /**
     * Patches {@code UUSerialize} deserialization methods or the {@code appCtrlImpl} modeling
     * document open controller to elide explicit {@code System.gc()} pauses.
     *
     * @param internalName JVM internal name of the class under transformation
     * @param loader class loader defining the target class
     * @param classfileBuffer original class bytecode
     * @return patched bytecode, or {@code null} when the class does not match or is already patched
     */
    static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (classfileBuffer == null || !isCandidateTarget(internalName)) {
            return null;
        }
        final boolean serializeTarget = TARGET_INTERNAL_NAME.equals(internalName);
        if (!serializeTarget && APP_CTRL_COMPLETION.shouldSkip(loader, internalName)) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        final GcCallScan scan = new GcCallScan(serializeTarget);
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.gcCallCount == 0) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final boolean[] patched = new boolean[1];
        reader.accept(
                new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String signature,
                            final String[] exceptions) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                        if (!isTargetMethod(serializeTarget, name, desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String methodName,
                                    final String methodDesc,
                                    final boolean isInterface) {
                                if (isSystemGcCall(opcode, owner, methodName, methodDesc)) {
                                    patched[0] = true;
                                    return;
                                }
                                super.visitMethodInsn(opcode, owner, methodName, methodDesc, isInterface);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        if (!patched[0]) {
            return null;
        }
        if (!serializeTarget) {
            APP_CTRL_COMPLETION.markPatched(loader, internalName);
        }
        return writer.toByteArray();
    }

    private static boolean isAppCtrlImplTopLevel(final String internalName) {
        return internalName.startsWith(APP_CTRL_IMPL_PREFIX) && internalName.indexOf(INNER_CLASS_SEPARATOR) < 0;
    }

    private static boolean isTargetMethod(
            final boolean serializeTarget, final String methodName, final String methodDesc) {
        if (serializeTarget) {
            return DESERIALIZE_FROM_FILE.equals(methodName) || DESERIALIZE_FROM_BYTES.equals(methodName);
        }
        return MODELING_DOC_OPEN_METHOD_NAME.equals(methodName) && MODELING_DOC_OPEN_METHOD_DESC.equals(methodDesc);
    }

    private static boolean isSystemGcCall(
            final int opcode, final String owner, final String methodName, final String methodDesc) {
        return opcode == INVOKESTATIC
                && SYSTEM_OWNER.equals(owner)
                && GC_METHOD_NAME.equals(methodName)
                && VOID_NO_ARG_DESC.equals(methodDesc);
    }

    private static final class GcCallScan extends ClassVisitor {

        private final boolean serializeTarget;
        private int gcCallCount;

        GcCallScan(final boolean serializeTarget) {
            super(ASM9);
            this.serializeTarget = serializeTarget;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String desc,
                final String signature,
                final String[] exceptions) {
            if (!isTargetMethod(this.serializeTarget, name, desc)) {
                return null;
            }
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String methodName,
                        final String methodDesc,
                        final boolean isInterface) {
                    if (isSystemGcCall(opcode, owner, methodName, methodDesc)) {
                        gcCallCount++;
                    }
                }
            };
        }
    }
}
