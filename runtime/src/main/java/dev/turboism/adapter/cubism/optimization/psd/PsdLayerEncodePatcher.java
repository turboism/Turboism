package dev.turboism.adapter.cubism.optimization.psd;

import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.IFNULL;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.POP;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.RETURN;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Patches {@code com.live2d.graphics.psd.layer.b} to route RGB/RGBA channel extraction and RLE
 * packet serialization through {@link PsdExportEncodeBridge}.
 *
 * <p>Preserves full fallback into the original constructor and packet writer whenever the bridge
 * declines.</p>
 */
final class PsdLayerEncodePatcher {

    private static final String CONTRACT_ID = "psd-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String TARGET_INTERNAL_NAME = OptimizationAtlasHostNames.TARGET_INTERNAL_NAME3;

    private static final String BRIDGE_OWNER = "dev/turboism/adapter/cubism/optimization/psd/PsdExportEncodeBridge";
    private static final String CTOR_NAME = "<init>";
    private static final String CTOR_DESC = "(Ljava/awt/image/BufferedImage;I)V";
    private static final String FIELD_F_NAME = OptimizationAtlasHostNames.FIELD_F_NAME;
    private static final String FIELD_F_DESC = OptimizationAtlasHostNames.FIELD_F_DESC;
    private static final String WRITE_METHOD_NAME = OptimizationCommonHostNames.WRITE_METHOD_NAME;
    private static final String WRITE_METHOD_DESC = OptimizationAtlasHostNames.WRITE_METHOD_DESC;
    private static final String SERIALIZE_METHOD_NAME = OptimizationAtlasHostNames.SERIALIZE_METHOD_NAME;
    private static final String SERIALIZE_METHOD_DESC = "()[B";
    private static final String BRIDGE_INIT_METHOD = "tryInitializeLayerChannels";
    private static final String BRIDGE_INIT_DESC = "(Ljava/lang/Object;Ljava/awt/image/BufferedImage;I)Z";
    private static final String BRIDGE_WRITE_METHOD = "tryWriteRleChannel";
    private static final String BRIDGE_WRITE_DESC = "(Ljava/lang/Object;[BILjava/lang/Object;)Z";
    private static final String BRIDGE_SERIALIZE_METHOD = "trySerializeLayer";
    private static final String BRIDGE_SERIALIZE_DESC = "(Ljava/lang/Object;)[B";

    private static final int ARG_THIS = 0;
    private static final int ARG_FIRST = 1;
    private static final int ARG_SECOND = 2;
    private static final int ARG_THIRD = 3;

    private PsdLayerEncodePatcher() {}

    static byte[] tryPatch(final ClassLoader loader, final byte[] classfileBuffer) {
        final ClassReader reader = HostClassWriters.newClassReader(classfileBuffer);
        if (!TARGET_INTERNAL_NAME.equals(reader.getClassName())) {
            return null;
        }
        final LayerScan scan = new LayerScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.hasAllTargets()) {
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
                        if (CTOR_NAME.equals(name) && CTOR_DESC.equals(desc)) {
                            return new MethodVisitor(ASM9, mv) {
                                private boolean injected;

                                @Override
                                public void visitFieldInsn(
                                        final int opcode,
                                        final String owner,
                                        final String fieldName,
                                        final String fieldDesc) {
                                    super.visitFieldInsn(opcode, owner, fieldName, fieldDesc);
                                    if (!injected
                                            && opcode == PUTFIELD
                                            && TARGET_INTERNAL_NAME.equals(owner)
                                            && FIELD_F_NAME.equals(fieldName)
                                            && FIELD_F_DESC.equals(fieldDesc)) {
                                        injected = true;
                                        final Label fallback = new Label();
                                        super.visitVarInsn(ALOAD, ARG_THIS);
                                        super.visitVarInsn(ALOAD, ARG_FIRST);
                                        super.visitVarInsn(ILOAD, ARG_SECOND);
                                        super.visitMethodInsn(
                                                INVOKESTATIC,
                                                BRIDGE_OWNER,
                                                BRIDGE_INIT_METHOD,
                                                BRIDGE_INIT_DESC,
                                                false);
                                        super.visitJumpInsn(IFEQ, fallback);
                                        super.visitInsn(RETURN);
                                        super.visitLabel(fallback);
                                    }
                                }
                            };
                        }
                        if (WRITE_METHOD_NAME.equals(name) && WRITE_METHOD_DESC.equals(desc)) {
                            return new MethodVisitor(ASM9, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(ALOAD, ARG_THIS);
                                    super.visitVarInsn(ALOAD, ARG_FIRST);
                                    super.visitVarInsn(ILOAD, ARG_SECOND);
                                    super.visitVarInsn(ALOAD, ARG_THIRD);
                                    super.visitMethodInsn(
                                            INVOKESTATIC, BRIDGE_OWNER, BRIDGE_WRITE_METHOD, BRIDGE_WRITE_DESC, false);
                                    super.visitJumpInsn(IFEQ, fallback);
                                    super.visitInsn(RETURN);
                                    super.visitLabel(fallback);
                                }
                            };
                        }
                        if (SERIALIZE_METHOD_NAME.equals(name) && SERIALIZE_METHOD_DESC.equals(desc)) {
                            return new MethodVisitor(ASM9, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(ALOAD, ARG_THIS);
                                    super.visitMethodInsn(
                                            INVOKESTATIC,
                                            BRIDGE_OWNER,
                                            BRIDGE_SERIALIZE_METHOD,
                                            BRIDGE_SERIALIZE_DESC,
                                            false);
                                    super.visitInsn(DUP);
                                    super.visitJumpInsn(IFNULL, fallback);
                                    super.visitInsn(ARETURN);
                                    super.visitLabel(fallback);
                                    super.visitInsn(POP);
                                }
                            };
                        }
                        return mv;
                    }
                };
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static final class LayerScan extends ClassVisitor {

        private boolean hasImageCtor;
        private boolean hasFieldFInit;
        private boolean hasWriteMethod;
        private boolean hasSerializeMethod;
        private boolean alreadyPatched;

        LayerScan() {
            super(ASM9);
        }

        boolean hasAllTargets() {
            return hasImageCtor && hasFieldFInit && hasWriteMethod && hasSerializeMethod;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access,
                final String name,
                final String desc,
                final String signature,
                final String[] exceptions) {
            if (CTOR_NAME.equals(name) && CTOR_DESC.equals(desc)) {
                hasImageCtor = true;
                return new MethodVisitor(ASM9) {
                    @Override
                    public void visitFieldInsn(
                            final int opcode, final String owner, final String fieldName, final String fieldDesc) {
                        if (opcode == PUTFIELD
                                && TARGET_INTERNAL_NAME.equals(owner)
                                && FIELD_F_NAME.equals(fieldName)
                                && FIELD_F_DESC.equals(fieldDesc)) {
                            hasFieldFInit = true;
                        }
                    }

                    @Override
                    public void visitMethodInsn(
                            final int opcode,
                            final String owner,
                            final String mName,
                            final String mDesc,
                            final boolean isInterface) {
                        if (BRIDGE_OWNER.equals(owner)) {
                            alreadyPatched = true;
                        }
                    }
                };
            }
            if (WRITE_METHOD_NAME.equals(name) && WRITE_METHOD_DESC.equals(desc)) {
                hasWriteMethod = true;
                return new BridgeReferenceScanner();
            }
            if (SERIALIZE_METHOD_NAME.equals(name) && SERIALIZE_METHOD_DESC.equals(desc)) {
                hasSerializeMethod = true;
                return new BridgeReferenceScanner();
            }
            return null;
        }

        private final class BridgeReferenceScanner extends MethodVisitor {

            BridgeReferenceScanner() {
                super(ASM9);
            }

            @Override
            public void visitMethodInsn(
                    final int opcode,
                    final String owner,
                    final String mName,
                    final String mDesc,
                    final boolean isInterface) {
                if (BRIDGE_OWNER.equals(owner)) {
                    alreadyPatched = true;
                }
            }
        }
    }
}
