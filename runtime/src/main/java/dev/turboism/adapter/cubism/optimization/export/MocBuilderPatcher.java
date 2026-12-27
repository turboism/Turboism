package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.ExportPersistenceBindings;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Patches MOC3 assembly tables, cloner lookup scans, {@code util.c.b} binary serialization, and
 * {@code exporter/b$a} byte-array handoff across all supported Cubism versions.
 */
final class MocBuilderPatcher {

    private static final String CONTRACT_ID = "export-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String UTIL_BYTE_STREAM_TARGET = ExportPersistenceBindings.CLASS_UTIL_BYTE_STREAM_TARGET;
    private static final String EXPORTER_PKG_PREFIX = "com/live2d/cubism/doc/model/exporter/";
    private static final String HELPER_INTERNAL = Type.getInternalName(MocExportIndexAccelerator.class);
    private static final String BINARY_HELPER_INTERNAL = Type.getInternalName(MocBinaryWriterSupport.class);
    private static final String UTIL_L_OWNER = ExportPersistenceBindings.CLASS_UTIL_L_OWNER;
    private static final String UTIL_K_OWNER = ExportPersistenceBindings.CLASS_UTIL_K_OWNER;
    private static final String BYTE_ARRAY_OUT_INTERNAL = "java/io/ByteArrayOutputStream";
    private static final String BYTE_ARRAY_OUT_DESC = "Ljava/io/ByteArrayOutputStream;";
    private static final String INTRINSICS_OWNER = "kotlin/jvm/internal/Intrinsics";
    private static final String CHECK_NOT_NULL_PARAM = "checkNotNullParameter";
    private static final String CHECK_NOT_NULL_DESC = "(Ljava/lang/Object;Ljava/lang/String;)V";
    private static final String EMPTY_PARAM_NAME = "";
    private static final String COLLECTIONS_KT_OWNER = "kotlin/collections/CollectionsKt";
    private static final String METHOD_TO_BYTE_ARRAY = "toByteArray";
    private static final String DESC_TO_BYTE_ARRAY = "(Ljava/util/Collection;)[B";
    private static final String MODEL_SOURCE_OWNER = "com/live2d/cubism/doc/model/CModelSource";
    private static final String METHOD_GET_ALL_ART_MESHES = "getAllArtMeshes";
    private static final String DESC_GET_ALL_ART_MESHES = "()Ljava/util/List;";
    private static final String DESC_HELPER_GET_ALL_ART_MESHES = "(Ljava/lang/Object;)Ljava/util/List;";
    private static final String LIST_INTERNAL = "java/util/List";
    private static final String ITERATOR_INTERNAL = "java/util/Iterator";
    private static final String ASSERTIONS_OWNER = "kotlin/_Assertions";
    private static final String ASSERTIONS_FIELD = "ENABLED";
    private static final String ROOT_DEFORMER_ANCHOR = "__root_deformer_for_model_export__";
    private static final String EXPORT_FORMAT_DESC = "(Lcom/live2d/cubism/doc/model/exporter/CMocExportFormat;)V";
    private static final String ARRAYLIST_DESC = "Ljava/util/ArrayList;";
    private static final String MAP_DESC = "Ljava/util/Map;";
    private static final String RETURN_LIST_SUFFIX = ")Ljava/util/List;";
    private static final String THROWABLE_INTERNAL = "java/lang/Throwable";
    private static final String FIELD_STREAM = ExportPersistenceBindings.FIELD_STREAM.member();
    private static final String FIELD_LITTLE_ENDIAN = ExportPersistenceBindings.FIELD_LITTLE_ENDIAN.member();
    private static final String DESC_BOOLEAN = "Z";
    private static final String DESC_WRITE_BYTE = "(Ljava/io/ByteArrayOutputStream;B)V";
    private static final String DESC_WRITE_SHORT = "(Ljava/io/ByteArrayOutputStream;ZS)V";
    private static final String DESC_WRITE_INT = "(Ljava/io/ByteArrayOutputStream;ZI)V";
    private static final String DESC_WRITE_FLOAT = "(Ljava/io/ByteArrayOutputStream;ZF)V";
    private static final String DESC_WRITE_LONG = "(Ljava/io/ByteArrayOutputStream;ZJ)V";
    private static final String DESC_WRITE_BYTES = "(Ljava/io/ByteArrayOutputStream;[B)V";
    private static final String DESC_WRITE_FILL = "(Ljava/io/ByteArrayOutputStream;BI)V";
    private static final String DESC_WRITE_STRING = "(Ljava/io/ByteArrayOutputStream;ZLjava/lang/String;Z)V";
    private static final String DESC_WRITE_LIST_FAST = "(Ljava/io/ByteArrayOutputStream;ZLjava/util/List;)I";
    private static final String DESC_TO_BYTE_LIST = "(Ljava/io/ByteArrayOutputStream;)Ljava/util/List;";
    private static final String DESC_NEW_OUTPUT_STREAM = "()Ljava/io/ByteArrayOutputStream;";
    private static final String DESC_VOID = "()V";
    private static final String METHOD_ENTER_MOC_BUFFER_SCOPE = "enterMocBufferScope";
    private static final String METHOD_EXIT_MOC_BUFFER_SCOPE = "exitMocBufferScope";
    private static final String METHOD_ENTER_EXPORT_CACHE_SCOPE = "enterExportCacheScope";
    private static final String METHOD_EXIT_EXPORT_CACHE_SCOPE = "exitExportCacheScope";
    private static final int MAX_EXPORTER_SIMPLE_NAME_LENGTH = 4;
    private static final int MAP_FOREACH_PROBE_WINDOW = 12;

    private MocBuilderPatcher() {}

    static boolean isSupportedTarget(final String internalName) {
        return UTIL_BYTE_STREAM_TARGET.equals(internalName)
                || (internalName != null && internalName.startsWith(EXPORTER_PKG_PREFIX));
    }

    static byte[] patch(final String internalName, final byte[] classBytes) {
        if (UTIL_BYTE_STREAM_TARGET.equals(internalName)) {
            return patchUtilByteStream(classBytes);
        }
        if (internalName == null || !internalName.startsWith(EXPORTER_PKG_PREFIX)) {
            return null;
        }
        final String simpleName = internalName.substring(EXPORTER_PKG_PREFIX.length());
        if (simpleName.length() > MAX_EXPORTER_SIMPLE_NAME_LENGTH) {
            return null;
        }
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        final ExporterScan scan = new ExporterScan(reader.getClassName());
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.needsTransform()) {
            return null;
        }

        final ClassWriter writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(new ExporterTransformVisitor(writer, reader.getClassName(), scan), ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static byte[] patchUtilByteStream(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!UTIL_BYTE_STREAM_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final ByteStreamScan scan = new ByteStreamScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.canPatch()) {
            return null;
        }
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
                        if ("<init>".equals(name) && "()V".equals(desc) && scan.hasNewBaosPattern) {
                            return new ByteStreamInitVisitor(mv);
                        }
                        if (ExportPersistenceBindings.BYTE_STREAM_WRITE_BYTE
                                .member()
                                .equals(name)) {
                            if ("(B)V".equals(desc)) {
                                writeSingleArgStreamDelegation(mv, ILOAD, "writeByte", DESC_WRITE_BYTE, 2, 2);
                                return null;
                            }
                            if ("(S)V".equals(desc)) {
                                writeEndianPrimitiveDelegation(mv, ILOAD, "writeShort", DESC_WRITE_SHORT, 3, 2);
                                return null;
                            }
                            if ("(I)V".equals(desc)) {
                                writeEndianPrimitiveDelegation(mv, ILOAD, "writeInt", DESC_WRITE_INT, 3, 2);
                                return null;
                            }
                            if ("(F)V".equals(desc)) {
                                writeEndianPrimitiveDelegation(mv, FLOAD, "writeFloat", DESC_WRITE_FLOAT, 3, 2);
                                return null;
                            }
                            if ("(J)V".equals(desc)) {
                                writeEndianPrimitiveDelegation(mv, LLOAD, "writeLong", DESC_WRITE_LONG, 4, 3);
                                return null;
                            }
                            if ("([B)V".equals(desc)) {
                                writeBulkByteArrayBody(mv);
                                return null;
                            }
                            if ("(BI)V".equals(desc)) {
                                writeFillBody(mv);
                                return null;
                            }
                            if ("(Ljava/lang/String;Z)V".equals(desc)) {
                                writeStringBody(mv);
                                return null;
                            }
                            if ("(Ljava/util/List;)V".equals(desc)) {
                                writeListBody(mv);
                                return null;
                            }
                        }
                        if (ExportPersistenceBindings.BYTE_STREAM_TO_BYTE_LIST
                                        .member()
                                        .equals(name)
                                && "()Ljava/util/List;".equals(desc)) {
                            writeToByteListBody(mv);
                            return null;
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static void writeSingleArgStreamDelegation(
            final MethodVisitor mv,
            final int loadOpcode,
            final String helperMethod,
            final String helperDesc,
            final int maxStack,
            final int maxLocals) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitVarInsn(loadOpcode, 1);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, helperMethod, helperDesc, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(maxStack, maxLocals);
        mv.visitEnd();
    }

    private static void writeEndianPrimitiveDelegation(
            final MethodVisitor mv,
            final int loadOpcode,
            final String helperMethod,
            final String helperDesc,
            final int maxStack,
            final int maxLocals) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_LITTLE_ENDIAN, DESC_BOOLEAN);
        mv.visitVarInsn(loadOpcode, 1);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, helperMethod, helperDesc, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(maxStack, maxLocals);
        mv.visitEnd();
    }

    private static void writeBulkByteArrayBody(final MethodVisitor mv) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        emitCheckNotNullParam(mv, 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, "writeBytes", DESC_WRITE_BYTES, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(2, 2);
        mv.visitEnd();
    }

    private static void writeFillBody(final MethodVisitor mv) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, "writeFill", DESC_WRITE_FILL, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(3, 3);
        mv.visitEnd();
    }

    private static void writeStringBody(final MethodVisitor mv) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        emitCheckNotNullParam(mv, 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_LITTLE_ENDIAN, DESC_BOOLEAN);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, "writeString", DESC_WRITE_STRING, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(4, 3);
        mv.visitEnd();
    }

    private static void writeListBody(final MethodVisitor mv) {
        if (mv == null) {
            return;
        }
        final Label randomAccessLoop = new Label();
        final Label iteratorFallback = new Label();
        final Label iteratorLoop = new Label();
        final Label done = new Label();

        mv.visitCode();
        emitCheckNotNullParam(mv, 1);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_LITTLE_ENDIAN, DESC_BOOLEAN);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, "writeListFast", DESC_WRITE_LIST_FAST, false);
        mv.visitVarInsn(ISTORE, 2);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitJumpInsn(IFLT, iteratorFallback);

        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEINTERFACE, LIST_INTERNAL, "size", "()I", true);
        mv.visitVarInsn(ISTORE, 3);

        mv.visitLabel(randomAccessLoop);
        mv.visitFrame(
                F_NEW, 4, new Object[] {UTIL_BYTE_STREAM_TARGET, LIST_INTERNAL, INTEGER, INTEGER}, 0, new Object[0]);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitVarInsn(ILOAD, 3);
        mv.visitJumpInsn(IF_ICMPGE, done);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitVarInsn(ILOAD, 2);
        mv.visitMethodInsn(INVOKEINTERFACE, LIST_INTERNAL, "get", "(I)Ljava/lang/Object;", true);
        mv.visitMethodInsn(
                INVOKEVIRTUAL,
                UTIL_BYTE_STREAM_TARGET,
                ExportPersistenceBindings.BYTE_STREAM_WRITE_OBJECT.member(),
                "(Ljava/lang/Object;)V",
                false);
        mv.visitIincInsn(2, 1);
        mv.visitJumpInsn(GOTO, randomAccessLoop);

        mv.visitLabel(iteratorFallback);
        mv.visitFrame(F_NEW, 3, new Object[] {UTIL_BYTE_STREAM_TARGET, LIST_INTERNAL, INTEGER}, 0, new Object[0]);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEINTERFACE, LIST_INTERNAL, "iterator", "()Ljava/util/Iterator;", true);
        mv.visitVarInsn(ASTORE, 3);

        mv.visitLabel(iteratorLoop);
        mv.visitFrame(
                F_NEW,
                4,
                new Object[] {UTIL_BYTE_STREAM_TARGET, LIST_INTERNAL, INTEGER, ITERATOR_INTERNAL},
                0,
                new Object[0]);
        mv.visitVarInsn(ALOAD, 3);
        mv.visitMethodInsn(INVOKEINTERFACE, ITERATOR_INTERNAL, "hasNext", "()Z", true);
        mv.visitJumpInsn(IFEQ, done);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 3);
        mv.visitMethodInsn(INVOKEINTERFACE, ITERATOR_INTERNAL, "next", "()Ljava/lang/Object;", true);
        mv.visitMethodInsn(
                INVOKEVIRTUAL,
                UTIL_BYTE_STREAM_TARGET,
                ExportPersistenceBindings.BYTE_STREAM_WRITE_OBJECT.member(),
                "(Ljava/lang/Object;)V",
                false);
        mv.visitJumpInsn(GOTO, iteratorLoop);

        mv.visitLabel(done);
        mv.visitFrame(F_NEW, 2, new Object[] {UTIL_BYTE_STREAM_TARGET, LIST_INTERNAL}, 0, new Object[0]);
        mv.visitInsn(RETURN);
        mv.visitMaxs(3, 4);
        mv.visitEnd();
    }

    private static void writeToByteListBody(final MethodVisitor mv) {
        if (mv == null) {
            return;
        }
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, UTIL_BYTE_STREAM_TARGET, FIELD_STREAM, BYTE_ARRAY_OUT_DESC);
        mv.visitMethodInsn(INVOKESTATIC, BINARY_HELPER_INTERNAL, "toByteList", DESC_TO_BYTE_LIST, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
    }

    private static void emitCheckNotNullParam(final MethodVisitor mv, final int varIndex) {
        mv.visitVarInsn(ALOAD, varIndex);
        mv.visitLdcInsn(EMPTY_PARAM_NAME);
        mv.visitMethodInsn(INVOKESTATIC, INTRINSICS_OWNER, CHECK_NOT_NULL_PARAM, CHECK_NOT_NULL_DESC, false);
    }

    private static final class ByteStreamScan extends ClassVisitor {
        private boolean alreadyPatched;
        private boolean hasStreamField;
        private boolean hasEndianField;
        private boolean hasInit;
        private boolean hasWriteBytes;
        private boolean hasNewBaosPattern;

        ByteStreamScan() {
            super(ASM9);
        }

        boolean canPatch() {
            return !alreadyPatched && hasStreamField && hasEndianField && hasInit && hasWriteBytes;
        }

        @Override
        public FieldVisitor visitField(
                final int access, final String name, final String desc, final String sig, final Object val) {
            if (FIELD_STREAM.equals(name) && BYTE_ARRAY_OUT_DESC.equals(desc)) {
                hasStreamField = true;
            } else if (FIELD_LITTLE_ENDIAN.equals(name) && DESC_BOOLEAN.equals(desc)) {
                hasEndianField = true;
            }
            return null;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            final boolean isInit = "<init>".equals(name) && "()V".equals(desc);
            final boolean isWriteBytes =
                    ExportPersistenceBindings.BYTE_STREAM_WRITE_BYTES.member().equals(name) && "([B)V".equals(desc);
            if (isInit) {
                hasInit = true;
            }
            if (isWriteBytes) {
                hasWriteBytes = true;
            }
            return new MethodVisitor(ASM9) {
                private int patternState;

                @Override
                public void visitTypeInsn(final int opcode, final String type) {
                    if (isInit && opcode == NEW && BYTE_ARRAY_OUT_INTERNAL.equals(type)) {
                        patternState = 1;
                    } else {
                        patternState = 0;
                    }
                }

                @Override
                public void visitInsn(final int opcode) {
                    if (isInit && patternState == 1 && opcode == DUP) {
                        patternState = 2;
                    } else {
                        patternState = 0;
                    }
                }

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (HELPER_INTERNAL.equals(owner) || BINARY_HELPER_INTERNAL.equals(owner)) {
                        alreadyPatched = true;
                    }
                    if (isInit
                            && patternState == 2
                            && opcode == INVOKESPECIAL
                            && BYTE_ARRAY_OUT_INTERNAL.equals(owner)
                            && "<init>".equals(mName)
                            && "()V".equals(mDesc)) {
                        hasNewBaosPattern = true;
                    }
                    patternState = 0;
                }
            };
        }
    }

    private static final class ByteStreamInitVisitor extends MethodVisitor {
        private int state;

        ByteStreamInitVisitor(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (state == 0 && opcode == NEW && BYTE_ARRAY_OUT_INTERNAL.equals(type)) {
                state = 1;
                return;
            }
            flushBuffered();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (state == 1 && opcode == DUP) {
                state = 2;
                return;
            }
            flushBuffered();
            super.visitInsn(opcode);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (state == 2
                    && opcode == INVOKESPECIAL
                    && BYTE_ARRAY_OUT_INTERNAL.equals(owner)
                    && "<init>".equals(name)
                    && "()V".equals(desc)) {
                state = 0;
                super.visitMethodInsn(
                        INVOKESTATIC, BINARY_HELPER_INTERNAL, "newOutputStream", DESC_NEW_OUTPUT_STREAM, false);
                return;
            }
            flushBuffered();
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String desc) {
            flushBuffered();
            super.visitFieldInsn(opcode, owner, name, desc);
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            flushBuffered();
            super.visitVarInsn(opcode, var);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushBuffered();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushBuffered();
            super.visitLdcInsn(value);
        }

        private void flushBuffered() {
            if (state >= 1) {
                super.visitTypeInsn(NEW, BYTE_ARRAY_OUT_INTERNAL);
            }
            if (state >= 2) {
                super.visitInsn(DUP);
            }
            state = 0;
        }
    }

    private static final class ExporterScan extends ClassVisitor {
        private final String className;
        private boolean hasArrayListField;
        private boolean hasExportFormatMethod;
        private boolean usesUtilByteStreamInListMethod;
        private String mocTopMethodDesc;
        private boolean alreadyScopedMoc;
        private boolean alreadyScopedExportCache;
        private final Set<String> clonerRewrittenMethods = new HashSet<>();
        private final Set<String> tableRewrittenMethods = new HashSet<>();
        private boolean hasKeyformBinding;
        private boolean hasKeyformMorph;
        private boolean hasBlendConstraint;
        private boolean hasAssertionError;
        private boolean hasAnchorString;
        private boolean hasLinearScanCall;
        private boolean hasGetAllArtMeshesCall;
        private boolean hasInlineIndexOfLoop;
        private boolean hasToByteArrayCall;
        private boolean hasAssertDMethod;
        private boolean alreadyGuardedAssertions;
        private int tailMapAloadOrdinal = -1;

        ExporterScan(final String className) {
            super(ASM9);
            this.className = className;
        }

        boolean needsTransform() {
            if (hasToByteArrayCall) {
                return true;
            }
            if (isMocTopSerializer() && !alreadyScopedMoc) {
                return true;
            }
            final TableKind kind = tableKind();
            if ((kind != TableKind.NONE || isClonerWithLinearScans()) && hasLinearScanCall) {
                return true;
            }
            if (isClonerWithLinearScans() && (hasGetAllArtMeshesCall || hasInlineIndexOfLoop)) {
                return true;
            }
            return (kind == TableKind.KEYFORM_BINDING || kind == TableKind.KEYFORM_MORPH)
                    && hasAssertDMethod
                    && !alreadyGuardedAssertions;
        }

        boolean isMocTopSerializer() {
            return !className.contains("$")
                    && usesUtilByteStreamInListMethod
                    && hasExportFormatMethod
                    && mocTopMethodDesc != null;
        }

        boolean isClonerWithLinearScans() {
            return className.endsWith("$a") && hasAnchorString;
        }

        boolean isClonerRewrittenMethod(final String name, final String desc) {
            return clonerRewrittenMethods.contains(name + desc);
        }

        boolean isTableRewrittenMethod(final String name, final String desc) {
            return tableRewrittenMethods.contains(name + desc);
        }

        TableKind tableKind() {
            if (className.contains("$") || !hasArrayListField) {
                return TableKind.NONE;
            }
            if (hasKeyformBinding && hasAssertionError) {
                return TableKind.KEYFORM_BINDING;
            }
            if (hasKeyformMorph && hasAssertionError) {
                return TableKind.KEYFORM_MORPH;
            }
            if (hasBlendConstraint) {
                return TableKind.BLEND_CONSTRAINT;
            }
            return TableKind.NONE;
        }

        @Override
        public FieldVisitor visitField(
                final int access, final String name, final String desc, final String sig, final Object val) {
            if (ARRAYLIST_DESC.equals(desc)) {
                hasArrayListField = true;
            }
            return null;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (ExportPersistenceBindings.exportFormatMethodDefault().member().equals(name)
                    && EXPORT_FORMAT_DESC.equals(desc)) {
                hasExportFormatMethod = true;
            }
            final boolean isCandidateMocMethod =
                    ExportPersistenceBindings.modelExporterRunDefault().member().equals(name)
                            && desc.startsWith("(" + "L" + EXPORTER_PKG_PREFIX)
                            && desc.endsWith(RETURN_LIST_SUFFIX)
                            && Type.getArgumentTypes(desc).length == 1
                            && Type.getArgumentTypes(desc)[0].getSort() == Type.OBJECT;
            final boolean isAssertMethod =
                    ExportPersistenceBindings.mocBuilderAssertDefault().member().equals(name) && "()V".equals(desc);
            final boolean scanLinear = !"<clinit>".equals(name) && !isAssertMethod;
            final boolean isNonConstructorMethod =
                    !"<clinit>".equals(name) && !"<init>".equals(name) && (access & (ACC_ABSTRACT | ACC_NATIVE)) == 0;
            if (isAssertMethod) {
                hasAssertDMethod = true;
            }
            final MocInlineIndexOfRewriter inlineProbe =
                    (className.endsWith("$a") && !"<clinit>".equals(name)) ? new MocInlineIndexOfRewriter(null) : null;

            return new MethodVisitor(ASM9, inlineProbe) {
                private boolean firstInsnSeen;
                private int aload0Count;
                private int justAload0Ordinal = -1;
                private int verifiedMapAloadOrdinal = -1;
                private int verifiedStepsRemaining;
                private boolean callsByteStream;
                private boolean callsHelper;
                private boolean methodHasClonerRewrite;
                private boolean methodHasTableRewrite;

                private void stepProbe() {
                    if (verifiedMapAloadOrdinal >= 0) {
                        verifiedStepsRemaining--;
                        if (verifiedStepsRemaining <= 0) {
                            verifiedMapAloadOrdinal = -1;
                        }
                    }
                }

                @Override
                public void visitLdcInsn(final Object value) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    stepProbe();
                    if (ROOT_DEFORMER_ANCHOR.equals(value)) {
                        hasAnchorString = true;
                    }
                    super.visitLdcInsn(value);
                }

                @Override
                public void visitVarInsn(final int opcode, final int var) {
                    firstInsnSeen = true;
                    stepProbe();
                    if (isAssertMethod && opcode == ALOAD && var == 0) {
                        justAload0Ordinal = aload0Count++;
                    } else {
                        justAload0Ordinal = -1;
                    }
                    super.visitVarInsn(opcode, var);
                }

                @Override
                public void visitFieldInsn(
                        final int opcode, final String owner, final String fName, final String fDesc) {
                    if (isAssertMethod && !firstInsnSeen && opcode == GETSTATIC && ASSERTIONS_OWNER.equals(owner)) {
                        alreadyGuardedAssertions = true;
                    }
                    firstInsnSeen = true;
                    if (justAload0Ordinal >= 0
                            && opcode == GETFIELD
                            && className.equals(owner)
                            && MAP_DESC.equals(fDesc)) {
                        verifiedMapAloadOrdinal = justAload0Ordinal;
                        verifiedStepsRemaining = MAP_FOREACH_PROBE_WINDOW;
                    } else {
                        stepProbe();
                    }
                    justAload0Ordinal = -1;
                    super.visitFieldInsn(opcode, owner, fName, fDesc);
                }

                @Override
                public void visitTypeInsn(final int opcode, final String type) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    stepProbe();
                    if ("java/lang/AssertionError".equals(type)) {
                        hasAssertionError = true;
                    } else if (type.endsWith("/KeyformBindingSource")) {
                        hasKeyformBinding = true;
                    } else if (type.endsWith("/KeyFormMorphTarget$a") || type.endsWith("/KeyFormMorphTarget")) {
                        hasKeyformMorph = true;
                    }
                    super.visitTypeInsn(opcode, type);
                }

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    if (isAssertMethod
                            && verifiedMapAloadOrdinal >= 0
                            && "java/util/Map".equals(owner)
                            && "forEach".equals(mName)) {
                        tailMapAloadOrdinal = verifiedMapAloadOrdinal;
                        verifiedMapAloadOrdinal = -1;
                    } else {
                        stepProbe();
                    }
                    if (UTIL_BYTE_STREAM_TARGET.equals(owner)) {
                        callsByteStream = true;
                    }
                    if (HELPER_INTERNAL.equals(owner)) {
                        callsHelper = true;
                        if (METHOD_ENTER_EXPORT_CACHE_SCOPE.equals(mName) && DESC_VOID.equals(mDesc)) {
                            alreadyScopedExportCache = true;
                        }
                    }
                    if (owner.endsWith("/KeyformBindingSource") || mDesc.contains("/KeyformBindingSource;")) {
                        hasKeyformBinding = true;
                    } else if (owner.endsWith("/KeyFormMorphTarget$a")
                            || owner.endsWith("/KeyFormMorphTarget")
                            || mDesc.contains("/KeyFormMorphTarget;")) {
                        hasKeyformMorph = true;
                    } else if (owner.endsWith("/MorphTargetBlendWeightConstraintSet")
                            && "getConstraints".equals(mName)) {
                        hasBlendConstraint = true;
                    }
                    if (scanLinear && isLinearScanCall(opcode, owner, mName, mDesc)) {
                        hasLinearScanCall = true;
                        methodHasClonerRewrite = true;
                        methodHasTableRewrite = true;
                    }
                    if (isToByteArrayCall(opcode, owner, mName, mDesc)) {
                        hasToByteArrayCall = true;
                    }
                    if (!"<clinit>".equals(name) && isGetAllArtMeshesCall(opcode, owner, mName, mDesc)) {
                        hasGetAllArtMeshesCall = true;
                        methodHasClonerRewrite = true;
                    }
                    super.visitMethodInsn(opcode, owner, mName, mDesc, itf);
                }

                @Override
                public void visitInsn(final int opcode) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    stepProbe();
                    super.visitInsn(opcode);
                }

                @Override
                public void visitIntInsn(final int opcode, final int operand) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    stepProbe();
                    super.visitIntInsn(opcode, operand);
                }

                @Override
                public void visitJumpInsn(final int opcode, final Label label) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    stepProbe();
                    super.visitJumpInsn(opcode, label);
                }

                @Override
                public void visitInvokeDynamicInsn(
                        final String dName,
                        final String dDesc,
                        final org.objectweb.asm.Handle bsm,
                        final Object... bsmArgs) {
                    firstInsnSeen = true;
                    justAload0Ordinal = -1;
                    stepProbe();
                    super.visitInvokeDynamicInsn(dName, dDesc, bsm, bsmArgs);
                }

                @Override
                public void visitEnd() {
                    super.visitEnd();
                    if (inlineProbe != null && inlineProbe.matchCount() > 0) {
                        hasInlineIndexOfLoop = true;
                        methodHasClonerRewrite = true;
                    }
                    if (isNonConstructorMethod && methodHasClonerRewrite) {
                        clonerRewrittenMethods.add(name + desc);
                    }
                    if (isNonConstructorMethod && !isAssertMethod && methodHasTableRewrite) {
                        tableRewrittenMethods.add(name + desc);
                    }
                    if (isCandidateMocMethod && callsByteStream) {
                        usesUtilByteStreamInListMethod = true;
                        mocTopMethodDesc = desc;
                        alreadyScopedMoc = callsHelper;
                    }
                }
            };
        }
    }

    private static final class ExporterTransformVisitor extends ClassVisitor {
        private final String className;
        private final ExporterScan scan;

        ExporterTransformVisitor(final ClassVisitor cv, final String className, final ExporterScan scan) {
            super(ASM9, cv);
            this.className = className;
            this.scan = scan;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            MethodVisitor mv = super.visitMethod(access, name, desc, sig, ex);
            if (scan.hasToByteArrayCall) {
                mv = new ToByteArrayRewriter(mv);
            }
            if (scan.isMocTopSerializer()
                    && !scan.alreadyScopedMoc
                    && ExportPersistenceBindings.modelExporterRunDefault()
                            .member()
                            .equals(name)
                    && scan.mocTopMethodDesc.equals(desc)) {
                mv = new MocBufferScopeVisitor(mv, METHOD_ENTER_MOC_BUFFER_SCOPE, METHOD_EXIT_MOC_BUFFER_SCOPE);
            }
            final TableKind kind = scan.tableKind();
            final boolean isAssertMethod =
                    ExportPersistenceBindings.mocBuilderAssertDefault().member().equals(name) && "()V".equals(desc);
            final boolean isNonConstructorMethod =
                    !"<clinit>".equals(name) && !"<init>".equals(name) && (access & (ACC_ABSTRACT | ACC_NATIVE)) == 0;
            final boolean scopeClonerMethod = scan.isClonerWithLinearScans()
                    && isNonConstructorMethod
                    && scan.isClonerRewrittenMethod(name, desc);
            final boolean scopeTableMethod = kind != TableKind.NONE
                    && isNonConstructorMethod
                    && !isAssertMethod
                    && scan.isTableRewrittenMethod(name, desc);
            if (!scan.alreadyScopedExportCache && (scopeClonerMethod || scopeTableMethod)) {
                mv = new MocBufferScopeVisitor(mv, METHOD_ENTER_EXPORT_CACHE_SCOPE, METHOD_EXIT_EXPORT_CACHE_SCOPE);
            }
            if ((kind != TableKind.NONE || scan.isClonerWithLinearScans())
                    && scan.hasLinearScanCall
                    && !"<clinit>".equals(name)
                    && !isAssertMethod) {
                mv = new LinearScanRewriter(mv);
            }
            if (scan.isClonerWithLinearScans() && !"<clinit>".equals(name)) {
                if (scan.hasGetAllArtMeshesCall) {
                    mv = new ArtMeshCacheRewriter(mv);
                }
                if (scan.hasInlineIndexOfLoop) {
                    mv = new MocInlineIndexOfRewriter(mv);
                }
            }
            if ((kind == TableKind.KEYFORM_BINDING || kind == TableKind.KEYFORM_MORPH)
                    && isAssertMethod
                    && !scan.alreadyGuardedAssertions) {
                mv = new AssertionGuardVisitor(mv, className, scan.tailMapAloadOrdinal);
            }
            return mv;
        }
    }

    private static final class ToByteArrayRewriter extends MethodVisitor {
        ToByteArrayRewriter(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (isToByteArrayCall(opcode, owner, name, desc)) {
                super.visitMethodInsn(
                        INVOKESTATIC, BINARY_HELPER_INTERNAL, METHOD_TO_BYTE_ARRAY, DESC_TO_BYTE_ARRAY, false);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }
    }

    private static final class ArtMeshCacheRewriter extends MethodVisitor {
        ArtMeshCacheRewriter(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (isGetAllArtMeshesCall(opcode, owner, name, desc)) {
                super.visitMethodInsn(
                        INVOKESTATIC,
                        HELPER_INTERNAL,
                        METHOD_GET_ALL_ART_MESHES,
                        DESC_HELPER_GET_ALL_ART_MESHES,
                        false);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }
    }

    private static final class MocBufferScopeVisitor extends MethodVisitor {
        private final String enterMethod;
        private final String exitMethod;
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private boolean codeVisited;

        MocBufferScopeVisitor(final MethodVisitor delegate, final String enterMethod, final String exitMethod) {
            super(ASM9, delegate);
            this.enterMethod = enterMethod;
            this.exitMethod = exitMethod;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeVisited = true;
            super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, enterMethod, DESC_VOID, false);
            super.visitLabel(tryStart);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (isReturnOpcode(opcode)) {
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, exitMethod, DESC_VOID, false);
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (codeVisited) {
                super.visitLabel(tryEnd);
                super.visitLabel(catchHandler);
                super.visitFrame(F_NEW, 0, new Object[0], 1, new Object[] {THROWABLE_INTERNAL});
                super.visitMethodInsn(INVOKESTATIC, HELPER_INTERNAL, exitMethod, DESC_VOID, false);
                super.visitInsn(ATHROW);
                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
            }
            super.visitMaxs(maxStack, maxLocals);
        }

        private static boolean isReturnOpcode(final int opcode) {
            return opcode == RETURN
                    || opcode == IRETURN
                    || opcode == LRETURN
                    || opcode == FRETURN
                    || opcode == DRETURN
                    || opcode == ARETURN;
        }
    }

    private static final class LinearScanRewriter extends MethodVisitor {
        LinearScanRewriter(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            if (isIndexOfCall(opcode, owner, name, desc)) {
                super.visitMethodInsn(
                        INVOKESTATIC, HELPER_INTERNAL, "indexOf", "(Ljava/util/List;Ljava/lang/Object;)I", false);
                return;
            }
            if (isInternCall(opcode, owner, name, desc)) {
                super.visitMethodInsn(
                        INVOKESTATIC,
                        HELPER_INTERNAL,
                        "intern",
                        "(Ljava/util/Collection;Ljava/lang/Object;)Ljava/lang/Object;",
                        false);
                return;
            }
            super.visitMethodInsn(opcode, owner, name, desc, itf);
        }
    }

    private static final class AssertionGuardVisitor extends MethodVisitor {
        private final String ownerInternal;
        private final int tailMapAloadOrdinal;
        private final Label branchTarget = new Label();
        private int aload0Count;

        AssertionGuardVisitor(final MethodVisitor delegate, final String ownerInternal, final int tailMapAloadOrdinal) {
            super(ASM9, delegate);
            this.ownerInternal = ownerInternal;
            this.tailMapAloadOrdinal = tailMapAloadOrdinal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            super.visitFieldInsn(GETSTATIC, ASSERTIONS_OWNER, ASSERTIONS_FIELD, DESC_BOOLEAN);
            if (tailMapAloadOrdinal < 0) {
                super.visitJumpInsn(IFNE, branchTarget);
                super.visitInsn(RETURN);
                super.visitLabel(branchTarget);
                super.visitFrame(F_NEW, 1, new Object[] {ownerInternal}, 0, new Object[0]);
            } else {
                super.visitJumpInsn(IFEQ, branchTarget);
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int var) {
            if (tailMapAloadOrdinal >= 0 && opcode == ALOAD && var == 0) {
                final int ordinal = aload0Count++;
                if (ordinal == tailMapAloadOrdinal) {
                    super.visitInsn(NOP);
                    super.visitLabel(branchTarget);
                    super.visitFrame(F_NEW, 1, new Object[] {ownerInternal}, 0, new Object[0]);
                }
            }
            super.visitVarInsn(opcode, var);
        }
    }

    private static boolean isToByteArrayCall(
            final int opcode, final String owner, final String name, final String desc) {
        return opcode == INVOKESTATIC
                && COLLECTIONS_KT_OWNER.equals(owner)
                && METHOD_TO_BYTE_ARRAY.equals(name)
                && DESC_TO_BYTE_ARRAY.equals(desc);
    }

    private static boolean isGetAllArtMeshesCall(
            final int opcode, final String owner, final String name, final String desc) {
        return opcode == INVOKEVIRTUAL
                && MODEL_SOURCE_OWNER.equals(owner)
                && METHOD_GET_ALL_ART_MESHES.equals(name)
                && DESC_GET_ALL_ART_MESHES.equals(desc);
    }

    private static boolean isLinearScanCall(
            final int opcode, final String owner, final String name, final String desc) {
        return isIndexOfCall(opcode, owner, name, desc) || isInternCall(opcode, owner, name, desc);
    }

    private static boolean isIndexOfCall(final int opcode, final String owner, final String name, final String desc) {
        return (opcode == INVOKEVIRTUAL
                        && "java/util/ArrayList".equals(owner)
                        && "indexOf".equals(name)
                        && "(Ljava/lang/Object;)I".equals(desc))
                || (opcode == INVOKEINTERFACE
                        && LIST_INTERNAL.equals(owner)
                        && "indexOf".equals(name)
                        && "(Ljava/lang/Object;)I".equals(desc))
                || (opcode == INVOKESTATIC
                        && COLLECTIONS_KT_OWNER.equals(owner)
                        && "indexOf".equals(name)
                        && "(Ljava/util/List;Ljava/lang/Object;)I".equals(desc));
    }

    private static boolean isInternCall(final int opcode, final String owner, final String name, final String desc) {
        return opcode == INVOKESTATIC
                && (UTIL_L_OWNER.equals(owner) || UTIL_K_OWNER.equals(owner))
                && ExportPersistenceBindings.utilLInternDefault().member().equals(name)
                && "(Ljava/util/Collection;Ljava/lang/Object;)Ljava/lang/Object;".equals(desc);
    }

    private enum TableKind {
        NONE,
        KEYFORM_BINDING,
        KEYFORM_MORPH,
        BLEND_CONSTRAINT
    }
}
