package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Patches the export page loop and the MOC3 export entry of {@code com.live2d.cubism.doc.model.exporter}.
 *
 * <p>{@code exporter/b$a} pre-renders and PNG-encodes atlas pages concurrently, then hands every page
 * to the host as one byte array instead of a stream buffer copy. {@code exporter/b} starts that page
 * work before the MOC3 build, so texture encoding and MOC3 serialization run at the same time.</p>
 *
 * <p>The page loop rewrites replace one invocation each with a static call of identical operand
 * shape, and the MOC3 entry rewrite prepends one static call. Operand stacks, exception tables, and
 * stack-map frames therefore stay valid on every reviewed release.</p>
 */
final class PngExportPatcher {

    private static final String CONTRACT_ID = "export-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String TARGET = OptimizationPersistenceHostNames.PNG_EXPORT_TARGET;
    static final String MODEL_EXPORTER_TARGET = OptimizationPersistenceHostNames.MODEL_EXPORTER_TARGET;

    private static final String METHOD_NAME = OptimizationPersistenceHostNames.METHOD_NAME2;
    private static final String RETURN_LIST_SUFFIX = ")Ljava/util/List;";
    private static final String MODEL_SOURCE_INTERNAL = "com/live2d/cubism/doc/model/CModelSource";
    private static final String PROGRESS_INTERNAL = OptimizationPersistenceHostNames.PROGRESS_INTERNAL2;
    private static final String MODEL_SOURCE_EXPORT_DESC_PREFIX =
            "(L" + MODEL_SOURCE_INTERNAL + ";L" + PROGRESS_INTERNAL + ";)L";
    private static final String TO_MOC_SETTING_METHOD = "toMocSetting";
    private static final String MOC_SETTING_DESC = "()Lcom/live2d/cubism/doc/model/exporter/CMocExportSetting;";

    private static final String WRITE_PNG_METHOD = "writeImageAsPng";
    private static final String WRITE_PNG_DESC = "(Ljava/io/OutputStream;)V";
    private static final String WRITABLE_IMAGE_INTERNAL = "com/live2d/graphics/CWritableImage";
    private static final String TO_BYTE_ARRAY_METHOD = "toByteArray";
    private static final String TO_BYTE_ARRAY_DESC = "()[B";
    private static final String BYTE_ARRAY_STREAM_INTERNAL = "java/io/ByteArrayOutputStream";

    private static final String HELPER_INTERNAL = Type.getInternalName(FastPngExporter.class);
    private static final String ENTER_METHOD = "enterAndPrepare";
    private static final String ENTER_DESC = "(Ljava/lang/Object;IZ)V";
    private static final String EXIT_METHOD = "exit";
    private static final String EXIT_DESC = "()V";
    private static final String PAGE_PNG_METHOD = "writeExportPagePng";
    private static final String PAGE_PNG_DESC = "(Ljava/lang/Object;Ljava/io/OutputStream;)V";
    private static final String FINISH_BYTES_METHOD = "finishPngByteArray";
    private static final String FINISH_BYTES_DESC = "(Ljava/io/ByteArrayOutputStream;)[B";
    private static final String PRESTART_METHOD = "prestartFromSourceModel";
    private static final String PRESTART_DESC = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String CANCEL_SPECULATIVE_METHOD = "cancelSpeculative";
    private static final String CANCEL_SPECULATIVE_DESC = "()V";
    private static final String THROWABLE_INTERNAL = "java/lang/Throwable";
    private static final int MIN_EXPORT_PARAM_COUNT = 13;
    private static final int BUNDLE_ARG_INDEX = 2;
    private static final int SCALE_ARG_INDEX = 4;
    private static final int MODEL_SOURCE_ARG_INDEX = 0;
    private static final int RECEIVER_SLOT = 0;

    private PngExportPatcher() {}

    /**
     * Patches the {@code exporter/b$a} page loop of the atlas PNG export.
     *
     * @param classBytes host class bytes
     * @return patched bytes, or {@code null} when the class is not the export page loop
     */
    static byte[] patch(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!TARGET.equals(reader.getClassName())) {
            return null;
        }
        final ExportMethodScan scan = new ExportMethodScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.matches()) {
            return null;
        }
        final Type[] argTypes = Type.getArgumentTypes(scan.matchedDesc);
        final int bundleSlot = computeArgSlot(scan.matchedAccess, argTypes, BUNDLE_ARG_INDEX);
        final int scaleSlot = computeArgSlot(scan.matchedAccess, argTypes, SCALE_ARG_INDEX);

        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(
                new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        if (!METHOD_NAME.equals(name) || !scan.matchedDesc.equals(desc)) {
                            return mv;
                        }
                        return new ExportScopeMethodVisitor(mv, bundleSlot, scaleSlot, scan.rewriteZeroCopyHandoff);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    /**
     * Patches the {@code exporter/b} MOC3 export entry to start clean-atlas PNG work early.
     *
     * @param classBytes host class bytes
     * @return patched bytes, or {@code null} when the class is not the MOC3 export entry
     */
    static byte[] patchModelExporter(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!MODEL_EXPORTER_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final ModelExporterScan scan = new ModelExporterScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.matches()) {
            return null;
        }
        final Type[] argTypes = Type.getArgumentTypes(scan.matchedDesc);
        final int modelSourceSlot = computeArgSlot(scan.matchedAccess, argTypes, MODEL_SOURCE_ARG_INDEX);
        final int managerSlot = RECEIVER_SLOT;

        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(
                new ClassVisitor(ASM9, writer) {
                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String desc,
                            final String sig,
                            final String[] ex) {
                        final MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
                        if (!scan.matchedName.equals(name) || !scan.matchedDesc.equals(desc)) {
                            return mv;
                        }
                        return new ModelExporterMethodVisitor(mv, modelSourceSlot, managerSlot);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static int computeParamSlotCount(final int access, final Type[] argTypes) {
        int slots = (access & ACC_STATIC) == 0 ? 1 : 0;
        for (final Type type : argTypes) {
            slots += type.getSize();
        }
        return slots;
    }

    private static int computeArgSlot(final int access, final Type[] argTypes, final int argIndex) {
        int slot = (access & ACC_STATIC) == 0 ? 1 : 0;
        for (int i = 0; i < argIndex; i++) {
            slot += argTypes[i].getSize();
        }
        return slot;
    }

    private static final class ExportMethodScan extends ClassVisitor {
        private String matchedDesc;
        private int matchedAccess;
        private boolean alreadyPatched;
        private boolean overwritesParams;
        private boolean rewriteZeroCopyHandoff;

        ExportMethodScan() {
            super(ASM9);
        }

        /**
         * Reports whether the page loop carries both rewritable call sites and no applied patch.
         *
         * @return {@code true} when {@link #patch(byte[])} can rewrite the page loop safely
         */
        boolean matches() {
            return matchedDesc != null && !alreadyPatched && !overwritesParams;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (!METHOD_NAME.equals(name) || !desc.endsWith(RETURN_LIST_SUFFIX)) {
                return null;
            }
            final Type[] args = Type.getArgumentTypes(desc);
            if (args.length < MIN_EXPORT_PARAM_COUNT || args[SCALE_ARG_INDEX].getSort() != Type.INT) {
                return null;
            }
            final int slotLimit = computeParamSlotCount(access, args);
            return new MethodVisitor(ASM9) {
                private boolean callsWritePng;
                private boolean hasHelperCall;
                private boolean writesParamSlot;
                private int pageWrites;
                private int pageHandoffs;

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (WRITE_PNG_METHOD.equals(mName)) {
                        callsWritePng = true;
                    }
                    if (opcode == INVOKEVIRTUAL
                            && WRITABLE_IMAGE_INTERNAL.equals(owner)
                            && WRITE_PNG_METHOD.equals(mName)
                            && WRITE_PNG_DESC.equals(mDesc)) {
                        pageWrites++;
                    }
                    if (opcode == INVOKEVIRTUAL
                            && BYTE_ARRAY_STREAM_INTERNAL.equals(owner)
                            && TO_BYTE_ARRAY_METHOD.equals(mName)
                            && TO_BYTE_ARRAY_DESC.equals(mDesc)) {
                        pageHandoffs++;
                    }
                    if (HELPER_INTERNAL.equals(owner)) {
                        hasHelperCall = true;
                    }
                }

                @Override
                public void visitVarInsn(final int opcode, final int var) {
                    if (var < slotLimit && opcode >= ISTORE && opcode <= ASTORE) {
                        writesParamSlot = true;
                    }
                }

                @Override
                public void visitEnd() {
                    if (callsWritePng) {
                        matchedDesc = desc;
                        matchedAccess = access;
                        alreadyPatched = hasHelperCall;
                        overwritesParams = writesParamSlot;
                        rewriteZeroCopyHandoff = pageWrites > 0 && pageWrites == pageHandoffs;
                    }
                }
            };
        }
    }

    private static final class ModelExporterScan extends ClassVisitor {
        private String matchedName;
        private String matchedDesc;
        private int matchedAccess;
        private boolean alreadyPatched;

        ModelExporterScan() {
            super(ASM9);
        }

        /**
         * Reports whether the MOC3 export entry is unpatched, instance-bound, and recognizable.
         *
         * @return {@code true} when {@link #patchModelExporter(byte[])} can rewrite the entry
         */
        boolean matches() {
            return matchedDesc != null && !alreadyPatched && (matchedAccess & ACC_STATIC) == 0;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (!METHOD_NAME.equals(name) || !desc.startsWith(MODEL_SOURCE_EXPORT_DESC_PREFIX)) {
                return null;
            }
            return new MethodVisitor(ASM9) {
                private boolean convertsSetting;
                private boolean hasHelperCall;

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (TO_MOC_SETTING_METHOD.equals(mName) && MOC_SETTING_DESC.equals(mDesc)) {
                        convertsSetting = true;
                    }
                    if (HELPER_INTERNAL.equals(owner) && PRESTART_METHOD.equals(mName)) {
                        hasHelperCall = true;
                    }
                }

                @Override
                public void visitEnd() {
                    if (convertsSetting) {
                        matchedName = name;
                        matchedDesc = desc;
                        matchedAccess = access;
                        alreadyPatched = hasHelperCall;
                    }
                }
            };
        }
    }

    private static final class ExportScopeMethodVisitor extends MethodVisitor {
        private final int bundleSlot;
        private final int scaleSlot;
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private final boolean rewriteZeroCopyHandoff;
        private boolean codeVisited;

        ExportScopeMethodVisitor(
                final MethodVisitor delegate,
                final int bundleSlot,
                final int scaleSlot,
                final boolean rewriteZeroCopyHandoff) {
            super(ASM9, delegate);
            this.bundleSlot = bundleSlot;
            this.scaleSlot = scaleSlot;
            this.rewriteZeroCopyHandoff = rewriteZeroCopyHandoff;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeVisited = true;
            super.visitVarInsn(ALOAD, bundleSlot);
            super.visitVarInsn(ILOAD, scaleSlot);
            super.visitInsn(ICONST_1);
            super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, ENTER_METHOD, ENTER_DESC, false);
            super.visitLabel(tryStart);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (rewriteZeroCopyHandoff
                    && opcode == INVOKEVIRTUAL
                    && WRITABLE_IMAGE_INTERNAL.equals(owner)
                    && WRITE_PNG_METHOD.equals(name)
                    && WRITE_PNG_DESC.equals(desc)) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, PAGE_PNG_METHOD, PAGE_PNG_DESC, false);
                return;
            }
            if (rewriteZeroCopyHandoff
                    && opcode == INVOKEVIRTUAL
                    && BYTE_ARRAY_STREAM_INTERNAL.equals(owner)
                    && TO_BYTE_ARRAY_METHOD.equals(name)
                    && TO_BYTE_ARRAY_DESC.equals(desc)) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, FINISH_BYTES_METHOD, FINISH_BYTES_DESC, false);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == ARETURN) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, EXIT_METHOD, EXIT_DESC, false);
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (codeVisited) {
                super.visitLabel(tryEnd);
                super.visitLabel(catchHandler);
                super.visitFrame(F_NEW, 0, new Object[0], 1, new Object[] {THROWABLE_INTERNAL});
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, EXIT_METHOD, EXIT_DESC, false);
                super.visitInsn(ATHROW);
                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
            }
            super.visitMaxs(maxStack, maxLocals);
        }
    }

    private static final class ModelExporterMethodVisitor extends MethodVisitor {
        private final int modelSourceSlot;
        private final int managerSlot;
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private boolean codeVisited;

        ModelExporterMethodVisitor(final MethodVisitor delegate, final int modelSourceSlot, final int managerSlot) {
            super(ASM9, delegate);
            this.modelSourceSlot = modelSourceSlot;
            this.managerSlot = managerSlot;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeVisited = true;
            super.visitVarInsn(ALOAD, modelSourceSlot);
            super.visitVarInsn(ALOAD, managerSlot);
            super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, PRESTART_METHOD, PRESTART_DESC, false);
            super.visitLabel(tryStart);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == ARETURN) {
                super.visitMethodInsn(
                        INVOKESTATIC, HELPER_INTERNAL, CANCEL_SPECULATIVE_METHOD, CANCEL_SPECULATIVE_DESC, false);
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (codeVisited) {
                super.visitLabel(tryEnd);
                super.visitLabel(catchHandler);
                super.visitFrame(F_NEW, 0, new Object[0], 1, new Object[] {THROWABLE_INTERNAL});
                super.visitMethodInsn(
                        INVOKESTATIC, HELPER_INTERNAL, CANCEL_SPECULATIVE_METHOD, CANCEL_SPECULATIVE_DESC, false);
                super.visitInsn(ATHROW);
                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
            }
            super.visitMaxs(maxStack, maxLocals);
        }
    }
}
