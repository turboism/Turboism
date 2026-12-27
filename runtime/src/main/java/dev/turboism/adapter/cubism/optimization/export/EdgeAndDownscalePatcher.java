package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.cubism.optimization.DownscaleFastOp;
import dev.turboism.adapter.cubism.optimization.EdgeCleanFastOp;
import dev.turboism.adapter.cubism.optimization.ExportPersistenceBindings;
import dev.turboism.adapter.cubism.optimization.SingleTargetPatchTracker;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Patches pixel-level edge extension, edge cleaning, and box downscaling across Cubism versions.
 */
final class EdgeAndDownscalePatcher {

    static final String EDGE_EXTEND_TARGET = ExportPersistenceBindings.CLASS_EDGE_EXTEND_TARGET;
    static final String EDGE_CLEAN_TARGET = ExportPersistenceBindings.CLASS_EDGE_CLEAN_TARGET;
    static final String EDGE_CLEAN_UTIL_C = ExportPersistenceBindings.CLASS_EDGE_CLEAN_UTIL_C;
    static final String EDGE_CLEAN_UTIL_D = ExportPersistenceBindings.CLASS_EDGE_CLEAN_UTIL_D;
    static final String UTIL_PACKAGE_PREFIX = "com/live2d/util/";

    private static final String EXTEND_PUBLIC_METHOD =
            ExportPersistenceBindings.extendPublicDefault().member();
    private static final String EXTEND_PUBLIC_DESC =
            "(Ljava/awt/image/BufferedImage;ILkotlin/jvm/functions/Function2;)V";
    private static final String EXTEND_IMPL_METHOD =
            ExportPersistenceBindings.extendImplDefault().member();
    private static final String EXTEND_IMPL_DESC = "(Ljava/awt/image/BufferedImage;ILkotlin/jvm/functions/Function2;)V";

    private static final String CLEAN_METHOD = ExportPersistenceBindings.EDGE_CLEAN.member();
    private static final String CLEAN_DESC = "(Ljava/awt/image/BufferedImage;IZ)Ljava/awt/image/BufferedImage;";
    private static final String UTIL_CLEAN_DESC = "(Ljava/awt/image/BufferedImage;)Ljava/awt/image/BufferedImage;";

    private static final String DOWNSCALE_METHOD =
            ExportPersistenceBindings.downscaleDefault().member();
    private static final String DOWNSCALE_DESC = "(I[III[IIII)V";

    private static final String EXTEND_HELPER = Type.getInternalName(EdgeExtendFastOp.class);
    private static final String EXTEND_HELPER_METHOD = "tryExtendEdgeColor";
    private static final String EXTEND_HELPER_DESC = "(Ljava/awt/image/BufferedImage;ILjava/lang/Object;)Z";

    private static final String CLEAN_HELPER = Type.getInternalName(EdgeCleanFastOp.class);
    private static final String CLEAN_HELPER_METHOD = "fastCleanEdges";
    private static final String CLEAN_HELPER_DESC = "(Ljava/awt/image/BufferedImage;IZ)Ljava/awt/image/BufferedImage;";

    private static final String DOWNSCALE_HELPER = Type.getInternalName(DownscaleFastOp.class);
    private static final String DOWNSCALE_HELPER_METHOD = "downscaleBox";

    private static final String EXPORTER_HELPER = Type.getInternalName(FastPngExporter.class);
    private static final String SKIP_CHECK_METHOD = "isCurrentPagePrepared";
    private static final String SKIP_CHECK_DESC = "()Z";
    private static final SingleTargetPatchTracker DOWNSCALE_COMPLETION = new SingleTargetPatchTracker();

    private EdgeAndDownscalePatcher() {}

    static boolean isDownscaleCompletedFor(final ClassLoader loader) {
        return DOWNSCALE_COMPLETION.isCompleted(loader);
    }

    static boolean isSupportedTarget(final String internalName) {
        return EDGE_EXTEND_TARGET.equals(internalName)
                || EDGE_CLEAN_TARGET.equals(internalName)
                || EDGE_CLEAN_UTIL_C.equals(internalName)
                || EDGE_CLEAN_UTIL_D.equals(internalName)
                || isDownscaleCandidate(internalName);
    }

    static byte[] patch(final String internalName, final byte[] classBytes) {
        return patch(internalName, null, classBytes);
    }

    static byte[] patch(final String internalName, final ClassLoader loader, final byte[] classBytes) {
        if (EDGE_EXTEND_TARGET.equals(internalName)) {
            return patchEdgeExtend(classBytes);
        }
        if (EDGE_CLEAN_TARGET.equals(internalName)) {
            return patchEdgeClean(classBytes);
        }
        if (EDGE_CLEAN_UTIL_C.equals(internalName) || EDGE_CLEAN_UTIL_D.equals(internalName)) {
            return patchEdgeCleanUtilWrapper(internalName, classBytes);
        }
        if (isDownscaleCandidate(internalName)) {
            return patchDownscale(internalName, loader, classBytes);
        }
        return null;
    }

    static boolean isDownscaleCandidate(final String internalName) {
        return internalName != null
                && internalName.length()
                        == ExportPersistenceBindings.classDownscaleTargetDefault()
                                .length()
                && internalName.startsWith("com/live2d/util/")
                && internalName.endsWith("/g");
    }

    private static byte[] patchEdgeExtend(final byte[] classBytes) {
        return ExportPatchSupport.patchIfMatched(
                classBytes,
                EDGE_EXTEND_TARGET,
                ExtendScan::new,
                BaseScan::shouldPatch,
                (writer, ignoredScan) -> new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        if (EXTEND_PUBLIC_METHOD.equals(name) && EXTEND_PUBLIC_DESC.equals(desc)) {
                            return new MethodVisitor(ASM9, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label proceed = new Label();
                                    super.visitMethodInsn(
                                            INVOKESTATIC, EXPORTER_HELPER, SKIP_CHECK_METHOD, SKIP_CHECK_DESC, false);
                                    super.visitJumpInsn(IFEQ, proceed);
                                    super.visitInsn(RETURN);
                                    super.visitLabel(proceed);
                                    super.visitFrame(
                                            F_NEW,
                                            4,
                                            new Object[] {
                                                EDGE_EXTEND_TARGET,
                                                "java/awt/image/BufferedImage",
                                                INTEGER,
                                                "kotlin/jvm/functions/Function2"
                                            },
                                            0,
                                            new Object[0]);
                                }
                            };
                        }
                        if (EXTEND_IMPL_METHOD.equals(name) && EXTEND_IMPL_DESC.equals(desc)) {
                            return new MethodVisitor(ASM9, mv) {
                                @Override
                                public void visitCode() {
                                    super.visitCode();
                                    final Label fallback = new Label();
                                    super.visitVarInsn(ALOAD, 1);
                                    super.visitVarInsn(ILOAD, 2);
                                    super.visitVarInsn(ALOAD, 3);
                                    super.visitMethodInsn(
                                            INVOKESTATIC,
                                            EXTEND_HELPER,
                                            EXTEND_HELPER_METHOD,
                                            EXTEND_HELPER_DESC,
                                            false);
                                    super.visitJumpInsn(IFEQ, fallback);
                                    super.visitInsn(RETURN);
                                    super.visitLabel(fallback);
                                    super.visitFrame(
                                            F_NEW,
                                            4,
                                            new Object[] {
                                                EDGE_EXTEND_TARGET,
                                                "java/awt/image/BufferedImage",
                                                INTEGER,
                                                "kotlin/jvm/functions/Function2"
                                            },
                                            0,
                                            new Object[0]);
                                }
                            };
                        }
                        return mv;
                    }
                });
    }

    private static byte[] patchEdgeClean(final byte[] classBytes) {
        return ExportPatchSupport.patchIfMatched(
                classBytes,
                EDGE_CLEAN_TARGET,
                CleanScan::new,
                BaseScan::shouldPatch,
                (writer, ignoredScan) -> new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        if ((access & ACC_STATIC) == 0 || !CLEAN_METHOD.equals(name) || !CLEAN_DESC.equals(desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                super.visitVarInsn(ALOAD, 0);
                                super.visitVarInsn(ILOAD, 1);
                                super.visitVarInsn(ILOAD, 2);
                                super.visitMethodInsn(
                                        INVOKESTATIC, CLEAN_HELPER, CLEAN_HELPER_METHOD, CLEAN_HELPER_DESC, false);
                                ExportPatchSupport.emitReturnIfNonNull(
                                        mv,
                                        new Object[] {"java/awt/image/BufferedImage", INTEGER, INTEGER},
                                        "java/awt/image/BufferedImage");
                            }
                        };
                    }
                });
    }

    private static byte[] patchEdgeCleanUtilWrapper(final String internalName, final byte[] classBytes) {
        return ExportPatchSupport.patchIfMatched(
                classBytes,
                internalName,
                WrapperScan::new,
                BaseScan::shouldPatch,
                (writer, ignoredScan) -> new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        if (!CLEAN_METHOD.equals(name) || !UTIL_CLEAN_DESC.equals(desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                final Label proceed = new Label();
                                super.visitMethodInsn(
                                        INVOKESTATIC, EXPORTER_HELPER, SKIP_CHECK_METHOD, SKIP_CHECK_DESC, false);
                                super.visitJumpInsn(IFEQ, proceed);
                                super.visitVarInsn(ALOAD, 1);
                                super.visitInsn(ARETURN);
                                super.visitLabel(proceed);
                                super.visitFrame(
                                        F_NEW,
                                        2,
                                        new Object[] {internalName, "java/awt/image/BufferedImage"},
                                        0,
                                        new Object[0]);
                            }
                        };
                    }
                });
    }

    static byte[] patchDownscale(final String internalName, final ClassLoader loader, final byte[] classBytes) {
        if (classBytes == null || DOWNSCALE_COMPLETION.shouldSkip(loader, internalName)) {
            return null;
        }
        final byte[] patched = ExportPatchSupport.patchIfMatched(
                classBytes,
                internalName,
                DownscaleScan::new,
                BaseScan::shouldPatch,
                ClassReader.SKIP_FRAMES,
                (writer, ignoredScan) -> new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        if (!DOWNSCALE_METHOD.equals(name) || !DOWNSCALE_DESC.equals(desc)) {
                            return mv;
                        }
                        final BytecodeContractTable.MethodContract contract =
                                BytecodeContractTable.load("edge-and-downscale").method("downscale");
                        mv.visitCode();
                        mv.visitVarInsn(ILOAD, 1);
                        mv.visitVarInsn(ALOAD, 2);
                        mv.visitVarInsn(ILOAD, 3);
                        mv.visitVarInsn(ILOAD, contract.hostSlot("arg4"));
                        mv.visitVarInsn(ALOAD, contract.hostSlot("arg5"));
                        mv.visitVarInsn(ILOAD, contract.hostSlot("arg6"));
                        mv.visitVarInsn(ILOAD, contract.hostSlot("arg7"));
                        mv.visitVarInsn(ILOAD, contract.hostSlot("arg8"));
                        mv.visitMethodInsn(
                                INVOKESTATIC, DOWNSCALE_HELPER, DOWNSCALE_HELPER_METHOD, DOWNSCALE_DESC, false);
                        mv.visitInsn(RETURN);
                        mv.visitMaxs(8, 9);
                        mv.visitEnd();
                        return null;
                    }
                });
        if (patched != null) {
            DOWNSCALE_COMPLETION.markPatched(loader, internalName);
        }
        return patched;
    }

    private abstract static class BaseScan extends ClassVisitor {
        private boolean alreadyPatched;

        BaseScan() {
            super(ASM9);
        }

        final void markAlreadyPatched() {
            alreadyPatched = true;
        }

        final boolean shouldPatch() {
            return !alreadyPatched && matches();
        }

        abstract boolean matches();
    }

    private static final class ExtendScan extends BaseScan {
        private boolean hasPublicMethod;
        private boolean hasImplMethod;
        private boolean usesRasterGetPixels;

        @Override
        boolean matches() {
            return hasPublicMethod && hasImplMethod && usesRasterGetPixels;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (EXTEND_PUBLIC_METHOD.equals(name) && EXTEND_PUBLIC_DESC.equals(desc)) {
                hasPublicMethod = true;
            }
            if (!EXTEND_IMPL_METHOD.equals(name) || !EXTEND_IMPL_DESC.equals(desc)) {
                return null;
            }
            hasImplMethod = true;
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if ("java/awt/image/WritableRaster".equals(owner) && "getPixels".equals(mName)) {
                        usesRasterGetPixels = true;
                    }
                    if (ExportPatchSupport.isStaticCall(opcode, owner, mName, EXTEND_HELPER, EXTEND_HELPER_METHOD)) {
                        markAlreadyPatched();
                    }
                }
            };
        }
    }

    private static final class CleanScan extends BaseScan {
        private boolean hasTargetMethod;
        private boolean callsSpiralHelper;

        @Override
        boolean matches() {
            return hasTargetMethod && callsSpiralHelper;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if ((access & ACC_STATIC) == 0 || !CLEAN_METHOD.equals(name) || !CLEAN_DESC.equals(desc)) {
                return null;
            }
            hasTargetMethod = true;
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (ExportPatchSupport.isStaticCall(
                            opcode,
                            owner,
                            mName,
                            mDesc,
                            EDGE_CLEAN_TARGET,
                            ExportPersistenceBindings.EDGE_CLEAN_SPIRAL.member(),
                            "(Ljava/awt/image/BufferedImage;IZ)Ljava/awt/image/BufferedImage;")) {
                        callsSpiralHelper = true;
                    }
                    if (ExportPatchSupport.isStaticCall(opcode, owner, mName, CLEAN_HELPER, CLEAN_HELPER_METHOD)) {
                        markAlreadyPatched();
                    }
                }
            };
        }
    }

    private static final class WrapperScan extends BaseScan {
        private boolean hasMethod;
        private boolean callsEdgeCleanDelegate;

        @Override
        boolean matches() {
            return hasMethod && callsEdgeCleanDelegate;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (!CLEAN_METHOD.equals(name) || !UTIL_CLEAN_DESC.equals(desc)) {
                return null;
            }
            hasMethod = true;
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (ExportPatchSupport.isStaticCall(
                            opcode,
                            owner,
                            mName,
                            mDesc,
                            ExportPersistenceBindings.CLASS_EDGE_CLEAN_ALT_TARGET,
                            CLEAN_METHOD,
                            CLEAN_DESC)) {
                        callsEdgeCleanDelegate = true;
                    }
                    if (ExportPatchSupport.isStaticCall(opcode, owner, mName, EXPORTER_HELPER, SKIP_CHECK_METHOD)) {
                        markAlreadyPatched();
                    }
                }
            };
        }
    }

    private static final class DownscaleScan extends BaseScan {
        private boolean hasTargetMethod;
        private boolean referencesCWritableImage;

        @Override
        boolean matches() {
            return hasTargetMethod && referencesCWritableImage;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (DOWNSCALE_DESC.equals(desc) && DOWNSCALE_METHOD.equals(name)) {
                hasTargetMethod = true;
                return new MethodVisitor(ASM9) {
                    @Override
                    public void visitMethodInsn(
                            final int opcode,
                            final String owner,
                            final String mName,
                            final String mDesc,
                            final boolean itf) {
                        if (ExportPatchSupport.isStaticCall(
                                opcode, owner, mName, DOWNSCALE_HELPER, DOWNSCALE_HELPER_METHOD)) {
                            markAlreadyPatched();
                        }
                    }
                };
            }
            if (desc.contains("Lcom/live2d/graphics/CWritableImage;")) {
                referencesCWritableImage = true;
            }
            return null;
        }
    }
}
