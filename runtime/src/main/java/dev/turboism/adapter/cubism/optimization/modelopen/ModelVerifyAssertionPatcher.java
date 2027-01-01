package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.GOTO;
import static org.objectweb.asm.Opcodes.ICONST_1;
import static org.objectweb.asm.Opcodes.IFNE;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.ISTORE;
import static org.objectweb.asm.Opcodes.POP2;

import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.BitSet;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Eliminates O(N^2) Kotlin assertion scans inside {@code CModelSource.verify_exe$local_rec_verify}.
 *
 * <p>Kotlin compiles {@code assert(sourceSet.contains(child))} by evaluating
 * {@code CollectionsKt.contains} unconditionally before testing {@code kotlin._Assertions.ENABLED}.
 * On large models this turns every {@code CModelSource.verify()} pass during open, save, and
 * export into quadratic linear scans whose boolean results are discarded in production.</p>
 *
 * <p>This patcher guards each verified assertion-only {@code CollectionsKt.contains} call behind
 * {@code kotlin._Assertions.ENABLED}, popping its arguments and pushing {@code true} in O(1) when
 * assertions are disabled while preserving exact assertion semantics under {@code -ea}.</p>
 */
public final class ModelVerifyAssertionPatcher {

    private static final String CONTRACT_ID = "modelopen-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    /** Internal JVM name of Cubism's {@code CModelSource}. */
    public static final String TARGET = "com/live2d/cubism/doc/model/CModelSource";

    private static final String VERIFY_REC_METHOD = "verify_exe$local_rec_verify";
    private static final String VERIFY_REC_DESC = "(Lcom/live2d/cubism/doc/model/CModelSource;Ljava/util/HashMap;"
            + "Lcom/live2d/cubism/doc/model/parts/CPartSource;)V";
    private static final String COLLECTIONS_KT_OWNER = "kotlin/collections/CollectionsKt";
    private static final String CONTAINS_METHOD = "contains";
    private static final String CONTAINS_DESC = "(Ljava/lang/Iterable;Ljava/lang/Object;)Z";
    private static final String ASSERTIONS_OWNER = "kotlin/_Assertions";
    private static final String ASSERTIONS_ENABLED_FIELD = "ENABLED";
    private static final String BOOLEAN_DESC = "Z";

    private static final int STATE_NONE = 0;
    private static final int STATE_SAW_CONTAINS = 1;
    private static final int STATE_SAW_ISTORE = 2;

    private ModelVerifyAssertionPatcher() {}

    /**
     * Guards assertion-only {@code CollectionsKt.contains} calls in
     * {@code CModelSource.verify_exe$local_rec_verify}.
     *
     * @param internalName JVM internal name of the class being loaded
     * @param loader host class loader for frame computation
     * @param classfileBuffer original or previously transformed classfile bytes
     * @return patched bytes when at least one unguarded site was rewritten, or {@code null}
     */
    public static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (!TARGET.equals(internalName) || classfileBuffer == null) {
            return null;
        }
        return tryPatch(loader, classfileBuffer);
    }

    /**
     * Guards assertion-only {@code CollectionsKt.contains} calls in
     * {@code CModelSource.verify_exe$local_rec_verify}.
     *
     * @param loader host class loader for frame computation
     * @param classfileBuffer original or previously transformed classfile bytes
     * @return patched bytes when at least one unguarded site was rewritten, or {@code null}
     */
    public static byte[] tryPatch(final ClassLoader loader, final byte[] classfileBuffer) {
        if (classfileBuffer == null) {
            return null;
        }
        final ClassReader reader = HostClassWriters.newClassReader(classfileBuffer);
        if (!TARGET.equals(reader.getClassName())) {
            return null;
        }
        final VerifyScan scan = new VerifyScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.targetCalls.isEmpty()) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newFrameWriter(reader, loader);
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
                        if (!VERIFY_REC_METHOD.equals(name) || !VERIFY_REC_DESC.equals(desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            private int containsOrdinal;

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if (isContainsCall(opcode, owner, mName, mDesc)) {
                                    final int ordinal = containsOrdinal++;
                                    if (scan.targetCalls.get(ordinal)) {
                                        final Label checkReal = new Label();
                                        final Label done = new Label();
                                        super.visitFieldInsn(
                                                GETSTATIC, ASSERTIONS_OWNER, ASSERTIONS_ENABLED_FIELD, BOOLEAN_DESC);
                                        super.visitJumpInsn(IFNE, checkReal);
                                        super.visitInsn(POP2);
                                        super.visitInsn(ICONST_1);
                                        super.visitJumpInsn(GOTO, done);
                                        super.visitLabel(checkReal);
                                        super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
                                        super.visitLabel(done);
                                        return;
                                    }
                                }
                                super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
                            }
                        };
                    }
                };
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static boolean isContainsCall(final int opcode, final String owner, final String name, final String desc) {
        return opcode == INVOKESTATIC
                && COLLECTIONS_KT_OWNER.equals(owner)
                && CONTAINS_METHOD.equals(name)
                && CONTAINS_DESC.equals(desc);
    }

    private static final class VerifyScan extends ClassVisitor {

        private final BitSet targetCalls = new BitSet();

        private VerifyScan() {
            super(ASM9);
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String desc,
                final String signature,
                final String[] exceptions) {
            if (!VERIFY_REC_METHOD.equals(name) || !VERIFY_REC_DESC.equals(desc)) {
                return null;
            }
            return new MethodVisitor(ASM9) {
                private int containsOrdinal;
                private int state = STATE_NONE;
                private int pendingOrdinal = -1;
                private boolean prevWasGoto;

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean isInterface) {
                    if (isContainsCall(opcode, owner, mName, mDesc)) {
                        final int ordinal = containsOrdinal++;
                        if (!prevWasGoto) {
                            state = STATE_SAW_CONTAINS;
                            pendingOrdinal = ordinal;
                        } else {
                            state = STATE_NONE;
                        }
                    } else {
                        state = STATE_NONE;
                    }
                    prevWasGoto = false;
                }

                @Override
                public void visitVarInsn(final int opcode, final int varIndex) {
                    if (state == STATE_SAW_CONTAINS && opcode == ISTORE) {
                        state = STATE_SAW_ISTORE;
                    } else {
                        state = STATE_NONE;
                    }
                    prevWasGoto = false;
                }

                @Override
                public void visitFieldInsn(
                        final int opcode, final String owner, final String fName, final String fDesc) {
                    if (state == STATE_SAW_ISTORE
                            && opcode == GETSTATIC
                            && ASSERTIONS_OWNER.equals(owner)
                            && ASSERTIONS_ENABLED_FIELD.equals(fName)
                            && BOOLEAN_DESC.equals(fDesc)) {
                        targetCalls.set(pendingOrdinal);
                    }
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitJumpInsn(final int opcode, final Label label) {
                    state = STATE_NONE;
                    prevWasGoto = opcode == GOTO;
                }

                @Override
                public void visitInsn(final int opcode) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitIntInsn(final int opcode, final int operand) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitTypeInsn(final int opcode, final String type) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitInvokeDynamicInsn(
                        final String iName, final String iDesc, final Handle bsm, final Object... bsmArgs) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitLdcInsn(final Object value) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitIincInsn(final int varIndex, final int increment) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitTableSwitchInsn(
                        final int min, final int max, final Label dflt, final Label... labels) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }

                @Override
                public void visitMultiANewArrayInsn(final String aDesc, final int numDimensions) {
                    state = STATE_NONE;
                    prevWasGoto = false;
                }
            };
        }
    }
}
