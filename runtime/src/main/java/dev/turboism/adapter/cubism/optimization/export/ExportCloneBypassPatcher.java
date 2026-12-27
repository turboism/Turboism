package dev.turboism.adapter.cubism.optimization.export;

import static org.objectweb.asm.Opcodes.*;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.FastPngEncoder;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Type;

/**
 * Patches export-cloner scope boundaries, image and primitive-array token transfer, throwaway
 * export Undo elision, fast {@code forceCopy}, fast PNG encode, and clean atlas state propagation.
 *
 * <p>The export clone also takes a fast path here. The host clones a model for export by writing it to
 * an XML document and reading it back, and that round trip costs far more than the copy the host
 * performs for its own in-memory edits. The patched clone method therefore asks
 * {@link ExportDeepCopySupport} for a copy-engine clone first and returns it, and it keeps the
 * untouched host serialization clone as the fallback for every model the copy engine cannot
 * deliver.</p>
 */
final class ExportCloneBypassPatcher {

    /** Reviewed table that names the obfuscated host owners this patcher rewrites. */
    private static final String TABLE = "export-clone-bypass";

    /** Table value naming the float-array serializer. */
    private static final String FLOAT_ARRAY_SERIALIZER_OWNER_ID = "floatArraySerializerOwner";

    /** Table value naming the int-array serializer. */
    private static final String INT_ARRAY_SERIALIZER_OWNER_ID = "intArraySerializerOwner";

    /** Table value naming the double-array serializer. */
    private static final String DOUBLE_ARRAY_SERIALIZER_OWNER_ID = "doubleArraySerializerOwner";

    /** Table value naming the boolean-array serializer. */
    private static final String BOOLEAN_ARRAY_SERIALIZER_OWNER_ID = "booleanArraySerializerOwner";

    /** Table value naming the deformer re-parent target. */
    private static final String DEFORMER_REPARENT_OWNER_ID = "deformerReparentOwner";

    /** Table value naming the export progress callback type. */
    private static final String PROGRESS_OWNER_ID = "progressOwner";

    /** Prefix of a JVM object type descriptor. */
    private static final String OBJECT_TYPE_PREFIX = "L";

    /** Suffix of a JVM object type descriptor. */
    private static final String OBJECT_TYPE_SUFFIX = ";";

    static final String IMAGE_RESOURCE_TARGET = "com/live2d/graphics/CImageResource";
    static final String WRITABLE_IMAGE_TARGET = "com/live2d/graphics/CWritableImage";
    static final String TEXTURE_ATLAS_TARGET = "com/live2d/cubism/doc/model/texture/textureAtlas/CTextureAtlas";
    static final String UU_SERIALIZE_TARGET = "com/live2d/serialize/UUSerialize";
    static final String FLOAT_ARRAY_SERIALIZER_TARGET = owner(FLOAT_ARRAY_SERIALIZER_OWNER_ID);
    static final String INT_ARRAY_SERIALIZER_TARGET = owner(INT_ARRAY_SERIALIZER_OWNER_ID);
    static final String DOUBLE_ARRAY_SERIALIZER_TARGET = owner(DOUBLE_ARRAY_SERIALIZER_OWNER_ID);
    static final String BOOLEAN_ARRAY_SERIALIZER_TARGET = owner(BOOLEAN_ARRAY_SERIALIZER_OWNER_ID);
    static final String DEFORMER_REPARENT_TARGET = owner(DEFORMER_REPARENT_OWNER_ID);

    private static final String EXPORTER_PKG_PREFIX = "com/live2d/cubism/doc/model/exporter/";
    private static final String MODEL_SOURCE_NAME = "com/live2d/cubism/doc/model/CModelSource";
    private static final String CLONER_METHOD = OptimizationCommonHostNames.CLONER_METHOD;
    private static final String PROGRESS_INTERNAL = owner(PROGRESS_OWNER_ID);
    private static final String CLONER_DESC = "(" + typeDescriptor(MODEL_SOURCE_NAME)
            + typeDescriptor(PROGRESS_INTERNAL) + ")" + typeDescriptor(MODEL_SOURCE_NAME);
    private static final String PROGRESS_SETTER_NAME = OptimizationCommonHostNames.PROGRESS_SETTER_NAME;
    private static final String PROGRESS_SETTER_DESC = "(Z)V";
    private static final String ORIGIN_REPARENT_METHOD = OptimizationCommonHostNames.ORIGIN_REPARENT_METHOD;
    private static final String ORIGIN_REPARENT_DESC =
            "(Lcom/live2d/cubism/doc/model/CModel;Lcom/live2d/cubism/doc/model/exporter/CMocExportSetting;)V";
    private static final String DEFORMER_REPARENT_METHOD = OptimizationCommonHostNames.DEFORMER_REPARENT_METHOD;
    private static final String DEFORMER_REPARENT_DESC =
            "(Lcom/live2d/cubism/doc/model/CModel;Lcom/live2d/cubism/doc/model/ACParameterControllableSource;"
                    + "Lcom/live2d/type/CDeformerGuid;Lcom/live2d/undo/GroupUndo;ZZ)V";
    private static final String CONTROLLABLE_HANDLER_INTERNAL =
            "com/live2d/cubism/doc/model/ACParameterControllableHandler";
    private static final String ROTATION_DEFORMER_HANDLER_INTERNAL =
            "com/live2d/cubism/doc/model/deformer/rotation/RotationDeformerHandler";
    private static final String CREATE_UNDO_BASIC_METHOD = "createUndo_forBasicSetting";
    private static final String CREATE_UNDO_KEYFORM_METHOD = "createUndo_forKeyformEdit";
    private static final String CREATE_UNDO_DESC = "(Ljava/lang/String;)Lcom/live2d/undo/ACUndoable;";
    private static final String SYNTH_BASIC_UNDO_METHOD = "turboism$createBasicUndo";
    private static final String SYNTH_KEYFORM_UNDO_METHOD = "turboism$createKeyformUndo";
    private static final String SYNTH_UNDO_HELPER_DESC =
            "(Lcom/live2d/cubism/doc/model/ACParameterControllableHandler;Ljava/lang/String;)"
                    + "Lcom/live2d/undo/ACUndoable;";
    private static final String ENTER_THROWAWAY_EDIT_METHOD = "enterThrowawayExportEdit";
    private static final String EXIT_THROWAWAY_EDIT_METHOD = "exitThrowawayExportEdit";
    private static final String IS_THROWAWAY_EDIT_ACTIVE_METHOD = "isThrowawayExportEditActive";
    private static final String VOID_NO_ARG_DESC = "()V";
    private static final String BOOL_NO_ARG_DESC = "()Z";
    private static final String STRING_INTERNAL = "java/lang/String";
    private static final String OBJECT_INTERNAL = "java/lang/Object";
    private static final String LIST_INTERNAL = "java/util/List";
    private static final String STORE_ARRAY_DESC = "(Ljava/lang/Object;)Ljava/lang/String;";
    private static final String CREATE_ELEMENT_HELPER_NAME = OptimizationCommonHostNames.CREATE_ELEMENT_HELPER_NAME;
    private static final String MODEL_SOURCE_INTERNAL = "com/live2d/cubism/doc/model/CModelSource";
    private static final String SERIALIZE_DESC = "(Lorg/jdom/Element;Lcom/live2d/serialize/XmlWriter;)V";
    private static final String DESERIALIZE_DESC = "(Lorg/jdom/Element;Lcom/live2d/serialize/XmlReader;)V";
    private static final String FORCE_COPY_DESC = "(Ljava/awt/image/BufferedImage;I)Ljava/awt/image/BufferedImage;";
    private static final String CREATE_REDUCED_DESC = "(II)Lcom/live2d/graphics/CWritableImage;";
    private static final String WRITE_PNG_DESC = "(Ljava/io/OutputStream;)V";
    private static final String SERIALIZE_TO_BYTES_NAME = "serializeToBytes";
    private static final String SERIALIZE_TO_BYTES_DESC =
            "(Ljava/lang/Object;ZLcom/live2d/serialize/CompressOption;Lcom/live2d/graphics/CWritableImage;"
                    + "Ljava/util/HashMap;ZI)[B";
    private static final String DESERIALIZE_FROM_BYTES_NAME = "deserializeFromBytes";
    private static final String DESERIALIZE_FROM_BYTES_DESC = "([BLjava/util/HashMap;IZ)Ljava/lang/Object;";
    private static final String SERIALIZE_TO_DOC_NAME = "serializeToDoc_exe";
    private static final String SERIALIZE_TO_DOC_DESC =
            "(Ljava/lang/Object;Lcom/live2d/serialize/XmlWriter;)Lorg/jdom/Document;";
    private static final String DESERIALIZE_DOC_NAME = "deserializeDoc_exe";
    private static final String DESERIALIZE_DOC_DESC =
            "(Lorg/jdom/Document;Lcom/live2d/serialize/XmlReader;)Ljava/lang/Object;";
    private static final String XML_WRITER_INTERNAL = "com/live2d/serialize/XmlWriter";
    private static final String XML_WRITER_DEFAULT_CTOR_DESC =
            "(Z[C[ILjava/util/HashMap;ILkotlin/jvm/internal/DefaultConstructorMarker;)V";
    private static final String XML_READER_INTERNAL = "com/live2d/serialize/XmlReader";
    private static final String XML_READER_CTOR_DESC =
            "(Lcom/live2d/serialize/archiver/ArchiveReader;Ljava/util/HashMap;)V";
    private static final String JDOM_DOCUMENT_INTERNAL = "org/jdom/Document";
    private static final int XML_WRITER_DEFAULT_MASK = 6;
    private static final String CREATE_ELEMENT_NAME = "createElement";
    private static final String CREATE_ELEMENT_DESC =
            "(Ljava/lang/String;Ljava/lang/Object;Lcom/live2d/serialize/XmlWriter;)Lorg/jdom/Element;";
    private static final String CREATE_ELEMENT_HELPER_DESC =
            "(Ljava/lang/String;Ljava/lang/Object;ILjava/lang/String;Lcom/live2d/serialize/XmlWriter;)Lorg/jdom/Element;";
    private static final String FLOAT_LIST_DECODE_NAME = OptimizationCommonHostNames.FLOAT_LIST_DECODE_NAME;
    private static final String FLOAT_LIST_DECODE_DESC = "(ILjava/util/List;)Ljava/lang/Object;";

    private static final String SCOPE_HELPER = Type.getInternalName(RuntimeExportScope.class);
    private static final String PNG_EXPORTER_HELPER = Type.getInternalName(FastPngExporter.class);
    private static final String PNG_ENCODER_HELPER = Type.getInternalName(FastPngEncoder.class);
    private static final String DEEP_COPY_HELPER = Type.getInternalName(ExportDeepCopySupport.class);
    private static final String DEEP_COPY_TRY_NAME = "tryDeepCopyClone";
    private static final String DEEP_COPY_TRY_DESC = "(Ljava/lang/Object;Ljava/lang/Object;I)Ljava/lang/Object;";
    private static final String ROOT_DEFORMER_ANCHOR = "__root_deformer_for_model_export__";
    private static final String THROWABLE_INTERNAL = "java/lang/Throwable";
    private static final int CLONER_PARAM_SLOTS = 3;

    private ExportCloneBypassPatcher() {}

    /** @return the host owner the reviewed table declares for {@code id} */
    private static String owner(final String id) {
        return TargetClassTable.baselineValue(TABLE, id);
    }

    private static String typeDescriptor(final String internalName) {
        return OBJECT_TYPE_PREFIX + internalName + OBJECT_TYPE_SUFFIX;
    }

    static boolean isSupportedTarget(final String internalName) {
        return IMAGE_RESOURCE_TARGET.equals(internalName)
                || WRITABLE_IMAGE_TARGET.equals(internalName)
                || TEXTURE_ATLAS_TARGET.equals(internalName)
                || UU_SERIALIZE_TARGET.equals(internalName)
                || PrimitiveArraySpec.forTarget(internalName) != null
                || DEFORMER_REPARENT_TARGET.equals(internalName)
                || isClonerCandidate(internalName);
    }

    static byte[] patch(final String internalName, final byte[] classBytes) {
        if (IMAGE_RESOURCE_TARGET.equals(internalName)) {
            return patchImageResource(classBytes);
        }
        if (WRITABLE_IMAGE_TARGET.equals(internalName)) {
            return patchWritableImage(classBytes);
        }
        if (TEXTURE_ATLAS_TARGET.equals(internalName)) {
            return patchTextureAtlas(classBytes);
        }
        if (UU_SERIALIZE_TARGET.equals(internalName)) {
            return patchUuSerialize(classBytes);
        }
        final PrimitiveArraySpec arraySpec = PrimitiveArraySpec.forTarget(internalName);
        if (arraySpec != null) {
            return patchPrimitiveArraySerializer(classBytes, arraySpec);
        }
        if (DEFORMER_REPARENT_TARGET.equals(internalName)) {
            return patchDeformerReparent(classBytes);
        }
        if (isClonerCandidate(internalName)) {
            return patchExporterCloner(internalName, classBytes);
        }
        return null;
    }

    static boolean isClonerCandidate(final String internalName) {
        return internalName != null
                && internalName.startsWith(EXPORTER_PKG_PREFIX)
                && internalName.endsWith(OptimizationPersistenceHostNames.IS_CLONER_CANDIDATE_CLASS_SUFFIX)
                && internalName.length() == EXPORTER_PKG_PREFIX.length() + 3;
    }

    private static byte[] patchImageResource(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!IMAGE_RESOURCE_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final ResourceScan scan = new ResourceScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.matches()) {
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
                        if ("serialize".equals(name) && SERIALIZE_DESC.equals(desc)) {
                            return wrapTokenShortCircuit(
                                    mv,
                                    IMAGE_RESOURCE_TARGET,
                                    "com/live2d/serialize/XmlWriter",
                                    "trySerializeImageResource");
                        }
                        if ("deserialize".equals(name) && DESERIALIZE_DESC.equals(desc)) {
                            return wrapTokenShortCircuit(
                                    mv,
                                    IMAGE_RESOURCE_TARGET,
                                    "com/live2d/serialize/XmlReader",
                                    "tryDeserializeImageResource");
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static byte[] patchWritableImage(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!WRITABLE_IMAGE_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final WritableScan scan = new WritableScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.matches()) {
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
                        if ("serialize".equals(name) && SERIALIZE_DESC.equals(desc)) {
                            return wrapTokenShortCircuit(
                                    mv,
                                    WRITABLE_IMAGE_TARGET,
                                    "com/live2d/serialize/XmlWriter",
                                    "trySerializeWritableImage");
                        }
                        if ("deserialize".equals(name) && DESERIALIZE_DESC.equals(desc)) {
                            return wrapTokenShortCircuit(
                                    mv,
                                    WRITABLE_IMAGE_TARGET,
                                    "com/live2d/serialize/XmlReader",
                                    "tryDeserializeWritableImage");
                        }
                        if ("forceCopy".equals(name) && FORCE_COPY_DESC.equals(desc)) {
                            return wrapFastForceCopy(mv);
                        }
                        if ("createReduced".equals(name) && CREATE_REDUCED_DESC.equals(desc)) {
                            return wrapFastCreateReducedSkip(mv);
                        }
                        if ("writeImageAsPng".equals(name) && WRITE_PNG_DESC.equals(desc)) {
                            return wrapWritePng(mv);
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static byte[] patchTextureAtlas(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!TEXTURE_ATLAS_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final AtlasScan scan = new AtlasScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.hasOnDeserialized) {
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
                        if (!"onDeserialized".equals(name) || !DESERIALIZE_DESC.equals(desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            @Override
                            public void visitCode() {
                                super.visitCode();
                                super.visitVarInsn(ALOAD, 0);
                                super.visitMethodInsn(
                                        INVOKESTATIC,
                                        SCOPE_HELPER,
                                        "beginAtlasDeserialized",
                                        "(Ljava/lang/Object;)V",
                                        false);
                            }

                            @Override
                            public void visitInsn(final int opcode) {
                                if (opcode == RETURN) {
                                    super.visitMethodInsn(
                                            INVOKESTATIC, SCOPE_HELPER, "endAtlasDeserialized", "()V", false);
                                }
                                super.visitInsn(opcode);
                            }
                        };
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static byte[] patchUuSerialize(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!UU_SERIALIZE_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final UuSerializeScan scan = new UuSerializeScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.matches()) {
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
                        if (SERIALIZE_TO_BYTES_NAME.equals(name) && SERIALIZE_TO_BYTES_DESC.equals(desc)) {
                            return wrapFastSerializeToBytes(mv);
                        }
                        if (DESERIALIZE_FROM_BYTES_NAME.equals(name) && DESERIALIZE_FROM_BYTES_DESC.equals(desc)) {
                            return wrapFastDeserializeFromBytes(mv);
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static byte[] patchPrimitiveArraySerializer(final byte[] classBytes, final PrimitiveArraySpec spec) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!spec.targetInternal.equals(reader.getClassName())) {
            return null;
        }
        final PrimitiveArrayScan scan = new PrimitiveArrayScan(spec.arrayDescriptor);
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.matches()) {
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
                        if (CREATE_ELEMENT_NAME.equals(name) && CREATE_ELEMENT_DESC.equals(desc)) {
                            return wrapFastPrimitiveCreateElement(mv, spec);
                        }
                        if (FLOAT_LIST_DECODE_NAME.equals(name) && FLOAT_LIST_DECODE_DESC.equals(desc)) {
                            return wrapFastPrimitiveDecodeList(mv, spec);
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static byte[] patchDeformerReparent(final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        if (!DEFORMER_REPARENT_TARGET.equals(reader.getClassName())) {
            return null;
        }
        final DeformerReparentScan scan = new DeformerReparentScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (scan.alreadyPatched || !scan.matches()) {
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
                        if (!DEFORMER_REPARENT_METHOD.equals(name) || !DEFORMER_REPARENT_DESC.equals(desc)) {
                            return mv;
                        }
                        return new MethodVisitor(ASM9, mv) {
                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean itf) {
                                if (opcode == INVOKEVIRTUAL
                                        && CREATE_UNDO_DESC.equals(mDesc)
                                        && isDeformerUndoHandlerOwner(owner)) {
                                    if (CREATE_UNDO_BASIC_METHOD.equals(mName)) {
                                        super.visitMethodInsn(
                                                INVOKESTATIC,
                                                DEFORMER_REPARENT_TARGET,
                                                SYNTH_BASIC_UNDO_METHOD,
                                                SYNTH_UNDO_HELPER_DESC,
                                                false);
                                        return;
                                    }
                                    if (CREATE_UNDO_KEYFORM_METHOD.equals(mName)) {
                                        super.visitMethodInsn(
                                                INVOKESTATIC,
                                                DEFORMER_REPARENT_TARGET,
                                                SYNTH_KEYFORM_UNDO_METHOD,
                                                SYNTH_UNDO_HELPER_DESC,
                                                false);
                                        return;
                                    }
                                }
                                super.visitMethodInsn(opcode, owner, mName, mDesc, itf);
                            }
                        };
                    }

                    @Override
                    public void visitEnd() {
                        emitDeformerUndoHelper(writer, SYNTH_BASIC_UNDO_METHOD, CREATE_UNDO_BASIC_METHOD);
                        emitDeformerUndoHelper(writer, SYNTH_KEYFORM_UNDO_METHOD, CREATE_UNDO_KEYFORM_METHOD);
                        super.visitEnd();
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static boolean isDeformerUndoHandlerOwner(final String owner) {
        return CONTROLLABLE_HANDLER_INTERNAL.equals(owner) || ROTATION_DEFORMER_HANDLER_INTERNAL.equals(owner);
    }

    private static void emitDeformerUndoHelper(
            final ClassWriter writer, final String helperName, final String targetMethod) {
        final MethodVisitor mv = writer.visitMethod(
                ACC_PRIVATE | ACC_STATIC | ACC_SYNTHETIC, helperName, SYNTH_UNDO_HELPER_DESC, null, null);
        mv.visitCode();
        final Label delegate = new Label();
        mv.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, IS_THROWAWAY_EDIT_ACTIVE_METHOD, BOOL_NO_ARG_DESC, false);
        mv.visitJumpInsn(IFEQ, delegate);
        mv.visitInsn(ACONST_NULL);
        mv.visitInsn(ARETURN);
        mv.visitLabel(delegate);
        mv.visitFrame(F_NEW, 2, new Object[] {CONTROLLABLE_HANDLER_INTERNAL, STRING_INTERNAL}, 0, new Object[0]);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ALOAD, 1);
        mv.visitMethodInsn(INVOKEVIRTUAL, CONTROLLABLE_HANDLER_INTERNAL, targetMethod, CREATE_UNDO_DESC, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static MethodVisitor wrapFastSerializeToBytes(final MethodVisitor delegate) {
        final BytecodeContractTable.MethodContract contract =
                BytecodeContractTable.load("export-clone-bypass").method("serializeToBytes");
        final int writableImageSlot = contract.hostSlot("writableImage");
        final int mapSlot = contract.hostSlot("map");
        final int flagASlot = contract.hostSlot("flagA");
        final int flagBSlot = contract.hostSlot("flagB");
        final Object[] entryLocals = new Object[] {
            UU_SERIALIZE_TARGET,
            "java/lang/Object",
            INTEGER,
            "com/live2d/serialize/CompressOption",
            WRITABLE_IMAGE_TARGET,
            "java/util/HashMap",
            INTEGER,
            INTEGER
        };
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label popFallback = new Label();
                final Label fallback = new Label();
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "isActive", "()Z", false);
                super.visitJumpInsn(IFEQ, fallback);
                super.visitVarInsn(ALOAD, 1);
                super.visitJumpInsn(IFNULL, fallback);
                super.visitVarInsn(ALOAD, writableImageSlot);
                super.visitJumpInsn(IFNONNULL, fallback);
                super.visitVarInsn(ALOAD, mapSlot);
                super.visitJumpInsn(IFNULL, fallback);
                super.visitVarInsn(ILOAD, flagASlot);
                super.visitJumpInsn(IFNE, fallback);
                super.visitVarInsn(ILOAD, flagBSlot);
                super.visitJumpInsn(IFGE, fallback);

                super.visitTypeInsn(NEW, XML_WRITER_INTERNAL);
                super.visitInsn(DUP);
                super.visitVarInsn(ILOAD, 2);
                super.visitInsn(ACONST_NULL);
                super.visitInsn(ACONST_NULL);
                super.visitVarInsn(ALOAD, mapSlot);
                super.visitIntInsn(BIPUSH, XML_WRITER_DEFAULT_MASK);
                super.visitInsn(ACONST_NULL);
                super.visitMethodInsn(
                        INVOKESPECIAL, XML_WRITER_INTERNAL, "<init>", XML_WRITER_DEFAULT_CTOR_DESC, false);
                super.visitInsn(DUP);
                super.visitVarInsn(ALOAD, 0);
                super.visitInsn(SWAP);
                super.visitVarInsn(ALOAD, 1);
                super.visitInsn(SWAP);
                super.visitMethodInsn(
                        INVOKESPECIAL, UU_SERIALIZE_TARGET, SERIALIZE_TO_DOC_NAME, SERIALIZE_TO_DOC_DESC, false);
                super.visitMethodInsn(
                        INVOKESTATIC,
                        SCOPE_HELPER,
                        "tryStashClonedDocument",
                        "(Ljava/lang/Object;Ljava/lang/Object;)[B",
                        false);
                super.visitInsn(DUP);
                super.visitJumpInsn(IFNULL, popFallback);
                super.visitInsn(ARETURN);

                super.visitLabel(popFallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 1, new Object[] {"[B"});
                super.visitInsn(POP);

                super.visitLabel(fallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 0, new Object[0]);
            }
        };
    }

    private static MethodVisitor wrapFastDeserializeFromBytes(final MethodVisitor delegate) {
        final Object[] entryLocals = new Object[] {UU_SERIALIZE_TARGET, "[B", "java/util/HashMap", INTEGER, INTEGER};
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label popFallback = new Label();
                final Label fallback = new Label();
                super.visitVarInsn(ALOAD, 2);
                super.visitJumpInsn(IFNULL, fallback);
                super.visitVarInsn(ALOAD, 1);
                super.visitMethodInsn(
                        INVOKESTATIC, SCOPE_HELPER, "tryTakeClonedDocument", "([B)Ljava/lang/Object;", false);
                super.visitInsn(DUP);
                super.visitJumpInsn(IFNULL, popFallback);
                super.visitTypeInsn(CHECKCAST, JDOM_DOCUMENT_INTERNAL);
                super.visitVarInsn(ALOAD, 0);
                super.visitInsn(SWAP);
                super.visitTypeInsn(NEW, XML_READER_INTERNAL);
                super.visitInsn(DUP);
                super.visitInsn(ACONST_NULL);
                super.visitVarInsn(ALOAD, 2);
                super.visitMethodInsn(INVOKESPECIAL, XML_READER_INTERNAL, "<init>", XML_READER_CTOR_DESC, false);
                super.visitMethodInsn(
                        INVOKESPECIAL, UU_SERIALIZE_TARGET, DESERIALIZE_DOC_NAME, DESERIALIZE_DOC_DESC, false);
                super.visitInsn(ARETURN);

                super.visitLabel(popFallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 1, new Object[] {"java/lang/Object"});
                super.visitInsn(POP);

                super.visitLabel(fallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 0, new Object[0]);
            }
        };
    }

    private static MethodVisitor wrapFastPrimitiveCreateElement(
            final MethodVisitor delegate, final PrimitiveArraySpec spec) {
        final Object[] entryLocals =
                new Object[] {spec.targetInternal, STRING_INTERNAL, OBJECT_INTERNAL, XML_WRITER_INTERNAL};
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label fallback = new Label();
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "isActive", BOOL_NO_ARG_DESC, false);
                super.visitJumpInsn(IFEQ, fallback);
                super.visitVarInsn(ALOAD, 3);
                super.visitJumpInsn(IFNULL, fallback);
                super.visitVarInsn(ALOAD, 2);
                super.visitTypeInsn(INSTANCEOF, spec.arrayDescriptor);
                super.visitJumpInsn(IFEQ, fallback);
                super.visitVarInsn(ALOAD, 2);
                super.visitTypeInsn(CHECKCAST, spec.arrayDescriptor);
                super.visitInsn(ARRAYLENGTH);
                super.visitJumpInsn(IFEQ, fallback);

                super.visitVarInsn(ALOAD, 0);
                super.visitVarInsn(ALOAD, 1);
                super.visitVarInsn(ALOAD, 2);
                super.visitVarInsn(ALOAD, 2);
                super.visitTypeInsn(CHECKCAST, spec.arrayDescriptor);
                super.visitInsn(ARRAYLENGTH);
                super.visitVarInsn(ALOAD, 2);
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, spec.storeMethodName, STORE_ARRAY_DESC, false);
                super.visitVarInsn(ALOAD, 3);
                super.visitMethodInsn(
                        INVOKEVIRTUAL,
                        spec.targetInternal,
                        CREATE_ELEMENT_HELPER_NAME,
                        CREATE_ELEMENT_HELPER_DESC,
                        false);
                super.visitInsn(ARETURN);

                super.visitLabel(fallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 0, new Object[0]);
            }
        };
    }

    private static MethodVisitor wrapFastPrimitiveDecodeList(
            final MethodVisitor delegate, final PrimitiveArraySpec spec) {
        final Object[] entryLocals = new Object[] {spec.targetInternal, INTEGER, LIST_INTERNAL};
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label popFallback = new Label();
                final Label fallback = new Label();
                super.visitVarInsn(ALOAD, 2);
                super.visitMethodInsn(
                        INVOKESTATIC, SCOPE_HELPER, spec.takeFromListMethodName, spec.takeFromListDescriptor, false);
                super.visitInsn(DUP);
                super.visitJumpInsn(IFNULL, popFallback);
                super.visitInsn(ARETURN);

                super.visitLabel(popFallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 1, new Object[] {spec.arrayDescriptor});
                super.visitInsn(POP);

                super.visitLabel(fallback);
                super.visitFrame(F_NEW, entryLocals.length, entryLocals, 0, new Object[0]);
            }
        };
    }

    private static byte[] patchExporterCloner(final String internalName, final byte[] classBytes) {
        final ClassReader reader = AdapterBytecode.newClassReader(classBytes);
        final ClonerScan scan = new ClonerScan();
        reader.accept(scan, ClassReader.SKIP_FRAMES | ClassReader.SKIP_DEBUG);
        if (!scan.hookFastClone() && !scan.scopeOriginReparent()) {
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
                        if (scan.hookFastClone() && CLONER_METHOD.equals(name) && CLONER_DESC.equals(desc)) {
                            return new ClonerMethodVisitor(mv, scan.progressSetterOrdinal);
                        }
                        if (scan.scopeOriginReparent()
                                && ORIGIN_REPARENT_METHOD.equals(name)
                                && ORIGIN_REPARENT_DESC.equals(desc)) {
                            return new ThrowawayEditScopeMethodVisitor(mv);
                        }
                        return mv;
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private static MethodVisitor wrapTokenShortCircuit(
            final MethodVisitor delegate,
            final String ownerInternal,
            final String secondArgInternal,
            final String helperMethod) {
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label fallback = new Label();
                super.visitVarInsn(ALOAD, 0);
                super.visitVarInsn(ALOAD, 1);
                super.visitMethodInsn(
                        INVOKESTATIC, SCOPE_HELPER, helperMethod, "(Ljava/lang/Object;Ljava/lang/Object;)Z", false);
                super.visitJumpInsn(IFEQ, fallback);
                super.visitInsn(RETURN);
                super.visitLabel(fallback);
                super.visitFrame(
                        F_NEW,
                        3,
                        new Object[] {ownerInternal, "org/jdom/Element", secondArgInternal},
                        0,
                        new Object[0]);
            }
        };
    }

    private static MethodVisitor wrapFastForceCopy(final MethodVisitor delegate) {
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label fallback = new Label();
                super.visitVarInsn(ALOAD, 1);
                super.visitVarInsn(ILOAD, 2);
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "fastForceCopy", FORCE_COPY_DESC, false);
                super.visitInsn(DUP);
                super.visitJumpInsn(IFNULL, fallback);
                super.visitInsn(ARETURN);
                super.visitLabel(fallback);
                super.visitFrame(
                        F_NEW,
                        3,
                        new Object[] {WRITABLE_IMAGE_TARGET, "java/awt/image/BufferedImage", INTEGER},
                        1,
                        new Object[] {"java/awt/image/BufferedImage"});
                super.visitInsn(POP);
            }
        };
    }

    private static MethodVisitor wrapFastCreateReducedSkip(final MethodVisitor delegate) {
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label proceed = new Label();
                super.visitMethodInsn(INVOKESTATIC, PNG_EXPORTER_HELPER, "isCurrentPagePrepared", "()Z", false);
                super.visitJumpInsn(IFEQ, proceed);
                super.visitVarInsn(ALOAD, 0);
                super.visitInsn(ARETURN);
                super.visitLabel(proceed);
                super.visitFrame(F_NEW, 3, new Object[] {WRITABLE_IMAGE_TARGET, INTEGER, INTEGER}, 0, new Object[0]);
            }
        };
    }

    private static MethodVisitor wrapWritePng(final MethodVisitor delegate) {
        return new MethodVisitor(ASM9, delegate) {
            @Override
            public void visitCode() {
                super.visitCode();
                final Label checkDirect = new Label();
                final Label fallback = new Label();
                super.visitVarInsn(ALOAD, 1);
                super.visitMethodInsn(
                        INVOKESTATIC, PNG_EXPORTER_HELPER, "tryConsumePreparedPng", "(Ljava/io/OutputStream;)Z", false);
                super.visitJumpInsn(IFEQ, checkDirect);
                super.visitInsn(RETURN);
                super.visitLabel(checkDirect);
                super.visitFrame(
                        F_NEW, 2, new Object[] {WRITABLE_IMAGE_TARGET, "java/io/OutputStream"}, 0, new Object[0]);
                super.visitVarInsn(ALOAD, 0);
                super.visitMethodInsn(
                        INVOKEVIRTUAL,
                        WRITABLE_IMAGE_TARGET,
                        "getJBufferedImage",
                        "()Ljava/awt/image/BufferedImage;",
                        false);
                super.visitVarInsn(ALOAD, 1);
                super.visitMethodInsn(
                        INVOKESTATIC,
                        PNG_ENCODER_HELPER,
                        "writeIfSupported",
                        "(Ljava/awt/image/BufferedImage;Ljava/io/OutputStream;)Z",
                        false);
                super.visitJumpInsn(IFEQ, fallback);
                super.visitInsn(RETURN);
                super.visitLabel(fallback);
                super.visitFrame(
                        F_NEW, 2, new Object[] {WRITABLE_IMAGE_TARGET, "java/io/OutputStream"}, 0, new Object[0]);
            }
        };
    }

    private static final class ClonerScan extends ClassVisitor {
        private boolean hasAnchorString;
        private boolean hasCloneMethod;
        private boolean hasOriginReparentMethod;
        private boolean cloneAlreadyPatched;
        private boolean originAlreadyScoped;
        private boolean overwritesParams;
        private int progressSetterOrdinal = -1;

        ClonerScan() {
            super(ASM9);
        }

        /** @return {@code true} when the clone method can take the host copy-engine fast path */
        boolean hookFastClone() {
            return hasAnchorString
                    && hasCloneMethod
                    && !cloneAlreadyPatched
                    && !overwritesParams
                    && progressSetterOrdinal >= 0;
        }

        /** @return {@code true} when the origin re-parent method still needs its throwaway scope */
        boolean scopeOriginReparent() {
            return hasOriginReparentMethod && !originAlreadyScoped;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            final boolean isCloneTarget = CLONER_METHOD.equals(name) && CLONER_DESC.equals(desc);
            final boolean isOriginReparentTarget =
                    ORIGIN_REPARENT_METHOD.equals(name) && ORIGIN_REPARENT_DESC.equals(desc);
            if (isCloneTarget) {
                hasCloneMethod = true;
            }
            if (isOriginReparentTarget) {
                hasOriginReparentMethod = true;
            }
            return new MethodVisitor(ASM9) {
                private int methodCallOrdinal;

                @Override
                public void visitLdcInsn(final Object value) {
                    if (ROOT_DEFORMER_ANCHOR.equals(value)) {
                        hasAnchorString = true;
                    }
                }

                @Override
                public void visitVarInsn(final int opcode, final int var) {
                    if (isCloneTarget && var < CLONER_PARAM_SLOTS && opcode >= ISTORE && opcode <= ASTORE) {
                        overwritesParams = true;
                    }
                }

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (isOriginReparentTarget && SCOPE_HELPER.equals(owner)) {
                        originAlreadyScoped = true;
                    }
                    if (isCloneTarget) {
                        if (SCOPE_HELPER.equals(owner)
                                || (DEEP_COPY_HELPER.equals(owner) && DEEP_COPY_TRY_NAME.equals(mName))) {
                            cloneAlreadyPatched = true;
                        }
                        final int currentOrdinal = methodCallOrdinal++;
                        if (progressSetterOrdinal < 0
                                && opcode == INVOKEVIRTUAL
                                && PROGRESS_INTERNAL.equals(owner)
                                && PROGRESS_SETTER_NAME.equals(mName)
                                && PROGRESS_SETTER_DESC.equals(mDesc)) {
                            progressSetterOrdinal = currentOrdinal;
                        }
                    }
                }
            };
        }
    }

    /**
     * Tries the host copy engine before the host serialization clone, and scopes the whole method in
     * the export clone scope with exit-on-throw coverage.
     */
    private static final class ClonerMethodVisitor extends MethodVisitor {
        private final int progressSetterOrdinal;
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private int methodCallOrdinal;
        private boolean codeVisited;

        ClonerMethodVisitor(final MethodVisitor delegate, final int progressSetterOrdinal) {
            super(ASM9, delegate);
            this.progressSetterOrdinal = progressSetterOrdinal;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeVisited = true;
            super.visitVarInsn(ALOAD, 1);
            super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "enter", "(Ljava/lang/Object;)V", false);
            super.visitLabel(tryStart);
        }

        @Override
        public void visitMethodInsn(
                final int opcode, final String owner, final String name, final String desc, final boolean itf) {
            super.visitMethodInsn(opcode, owner, name, desc, itf);
            final int current = methodCallOrdinal++;
            if (current == progressSetterOrdinal) {
                emitFastClone();
            }
        }

        /**
         * Returns the host copy-engine clone when the copy engine delivered a verified one, and
         * otherwise falls through to the host serialization clone with unchanged state.
         */
        private void emitFastClone() {
            final Label fallback = new Label();
            super.visitVarInsn(ALOAD, 1);
            super.visitVarInsn(ALOAD, 2);
            super.visitVarInsn(ILOAD, 3);
            super.visitMethodInsn(INVOKESTATIC, DEEP_COPY_HELPER, DEEP_COPY_TRY_NAME, DEEP_COPY_TRY_DESC, false);
            super.visitInsn(DUP);
            super.visitJumpInsn(IFNULL, fallback);
            super.visitTypeInsn(CHECKCAST, MODEL_SOURCE_INTERNAL);
            super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "exit", "()V", false);
            super.visitInsn(ARETURN);

            super.visitLabel(fallback);
            super.visitFrame(
                    F_NEW, 4, new Object[] {TOP, MODEL_SOURCE_INTERNAL, PROGRESS_INTERNAL, INTEGER}, 1, new Object[] {
                        OBJECT_INTERNAL
                    });
            super.visitInsn(POP);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == ARETURN) {
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "exit", "()V", false);
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (codeVisited) {
                super.visitLabel(tryEnd);
                super.visitLabel(catchHandler);
                super.visitFrame(F_NEW, 0, new Object[0], 1, new Object[] {THROWABLE_INTERNAL});
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, "exit", "()V", false);
                super.visitInsn(ATHROW);
                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
            }
            super.visitMaxs(maxStack, maxLocals);
        }
    }

    private static final class ResourceScan extends ClassVisitor {
        private boolean hasSerialize;
        private boolean hasDeserialize;
        private boolean alreadyPatched;

        ResourceScan() {
            super(ASM9);
        }

        boolean matches() {
            return hasSerialize && hasDeserialize;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if ("serialize".equals(name) && SERIALIZE_DESC.equals(desc)) {
                hasSerialize = true;
            } else if ("deserialize".equals(name) && DESERIALIZE_DESC.equals(desc)) {
                hasDeserialize = true;
            } else {
                return null;
            }
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC && SCOPE_HELPER.equals(owner)) {
                        alreadyPatched = true;
                    }
                }
            };
        }
    }

    private static final class WritableScan extends ClassVisitor {
        private boolean hasSerialize;
        private boolean hasDeserialize;
        private boolean hasForceCopy;
        private boolean hasCreateReduced;
        private boolean hasWritePng;
        private boolean alreadyPatched;

        WritableScan() {
            super(ASM9);
        }

        boolean matches() {
            return hasSerialize && hasDeserialize && hasForceCopy && hasCreateReduced && hasWritePng;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if ("serialize".equals(name) && SERIALIZE_DESC.equals(desc)) {
                hasSerialize = true;
            } else if ("deserialize".equals(name) && DESERIALIZE_DESC.equals(desc)) {
                hasDeserialize = true;
            } else if ("forceCopy".equals(name) && FORCE_COPY_DESC.equals(desc)) {
                hasForceCopy = true;
            } else if ("createReduced".equals(name) && CREATE_REDUCED_DESC.equals(desc)) {
                hasCreateReduced = true;
            } else if ("writeImageAsPng".equals(name) && WRITE_PNG_DESC.equals(desc)) {
                hasWritePng = true;
            } else {
                return null;
            }
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC
                            && (SCOPE_HELPER.equals(owner)
                                    || PNG_EXPORTER_HELPER.equals(owner)
                                    || PNG_ENCODER_HELPER.equals(owner))) {
                        alreadyPatched = true;
                    }
                }
            };
        }
    }

    private static final class AtlasScan extends ClassVisitor {
        private boolean hasOnDeserialized;
        private boolean alreadyPatched;

        AtlasScan() {
            super(ASM9);
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (!"onDeserialized".equals(name) || !DESERIALIZE_DESC.equals(desc)) {
                return null;
            }
            hasOnDeserialized = true;
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC && SCOPE_HELPER.equals(owner)) {
                        alreadyPatched = true;
                    }
                }
            };
        }
    }

    private static final class UuSerializeScan extends ClassVisitor {
        private boolean hasSerializeToBytes;
        private boolean hasDeserializeFromBytes;
        private boolean hasSerializeToDoc;
        private boolean hasDeserializeDoc;
        private boolean alreadyPatched;

        UuSerializeScan() {
            super(ASM9);
        }

        boolean matches() {
            return hasSerializeToBytes && hasDeserializeFromBytes && hasSerializeToDoc && hasDeserializeDoc;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (SERIALIZE_TO_BYTES_NAME.equals(name) && SERIALIZE_TO_BYTES_DESC.equals(desc)) {
                hasSerializeToBytes = true;
            } else if (DESERIALIZE_FROM_BYTES_NAME.equals(name) && DESERIALIZE_FROM_BYTES_DESC.equals(desc)) {
                hasDeserializeFromBytes = true;
            } else if (SERIALIZE_TO_DOC_NAME.equals(name) && SERIALIZE_TO_DOC_DESC.equals(desc)) {
                hasSerializeToDoc = true;
                return null;
            } else if (DESERIALIZE_DOC_NAME.equals(name) && DESERIALIZE_DOC_DESC.equals(desc)) {
                hasDeserializeDoc = true;
                return null;
            } else {
                return null;
            }
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC && SCOPE_HELPER.equals(owner)) {
                        alreadyPatched = true;
                    }
                }
            };
        }
    }

    private static final class ThrowawayEditScopeMethodVisitor extends MethodVisitor {
        private final Label tryStart = new Label();
        private final Label tryEnd = new Label();
        private final Label catchHandler = new Label();
        private boolean codeVisited;

        ThrowawayEditScopeMethodVisitor(final MethodVisitor delegate) {
            super(ASM9, delegate);
        }

        @Override
        public void visitCode() {
            super.visitCode();
            codeVisited = true;
            super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, ENTER_THROWAWAY_EDIT_METHOD, VOID_NO_ARG_DESC, false);
            super.visitLabel(tryStart);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (opcode == RETURN) {
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, EXIT_THROWAWAY_EDIT_METHOD, VOID_NO_ARG_DESC, false);
            }
            super.visitInsn(opcode);
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            if (codeVisited) {
                super.visitLabel(tryEnd);
                super.visitLabel(catchHandler);
                super.visitFrame(F_NEW, 0, new Object[0], 1, new Object[] {THROWABLE_INTERNAL});
                super.visitMethodInsn(INVOKESTATIC, SCOPE_HELPER, EXIT_THROWAWAY_EDIT_METHOD, VOID_NO_ARG_DESC, false);
                super.visitInsn(ATHROW);
                super.visitTryCatchBlock(tryStart, tryEnd, catchHandler, null);
            }
            super.visitMaxs(maxStack, maxLocals);
        }
    }

    private enum PrimitiveArraySpec {
        FLOAT(
                FLOAT_ARRAY_SERIALIZER_TARGET,
                "[F",
                "storeFloatArray",
                "tryTakeFloatArrayFromList",
                "(Ljava/util/List;)[F"),
        INT(INT_ARRAY_SERIALIZER_TARGET, "[I", "storeIntArray", "tryTakeIntArrayFromList", "(Ljava/util/List;)[I"),
        DOUBLE(
                DOUBLE_ARRAY_SERIALIZER_TARGET,
                "[D",
                "storeDoubleArray",
                "tryTakeDoubleArrayFromList",
                "(Ljava/util/List;)[D"),
        BOOLEAN(
                BOOLEAN_ARRAY_SERIALIZER_TARGET,
                "[Z",
                "storeBooleanArray",
                "tryTakeBooleanArrayFromList",
                "(Ljava/util/List;)[Z");

        private final String targetInternal;
        private final String arrayDescriptor;
        private final String storeMethodName;
        private final String takeFromListMethodName;
        private final String takeFromListDescriptor;

        PrimitiveArraySpec(
                final String targetInternal,
                final String arrayDescriptor,
                final String storeMethodName,
                final String takeFromListMethodName,
                final String takeFromListDescriptor) {
            this.targetInternal = targetInternal;
            this.arrayDescriptor = arrayDescriptor;
            this.storeMethodName = storeMethodName;
            this.takeFromListMethodName = takeFromListMethodName;
            this.takeFromListDescriptor = takeFromListDescriptor;
        }

        static PrimitiveArraySpec forTarget(final String internalName) {
            if (FLOAT_ARRAY_SERIALIZER_TARGET.equals(internalName)) {
                return FLOAT;
            }
            if (INT_ARRAY_SERIALIZER_TARGET.equals(internalName)) {
                return INT;
            }
            if (DOUBLE_ARRAY_SERIALIZER_TARGET.equals(internalName)) {
                return DOUBLE;
            }
            if (BOOLEAN_ARRAY_SERIALIZER_TARGET.equals(internalName)) {
                return BOOLEAN;
            }
            return null;
        }
    }

    private static final class PrimitiveArrayScan extends ClassVisitor {
        private final String expectedArrayDescriptor;
        private boolean hasCreateElement;
        private boolean hasExpectedArrayCast;
        private boolean hasDecodeList;
        private boolean alreadyPatched;

        PrimitiveArrayScan(final String expectedArrayDescriptor) {
            super(ASM9);
            this.expectedArrayDescriptor = expectedArrayDescriptor;
        }

        boolean matches() {
            return hasCreateElement && hasExpectedArrayCast && hasDecodeList;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            final boolean isCreate = CREATE_ELEMENT_NAME.equals(name) && CREATE_ELEMENT_DESC.equals(desc);
            final boolean isDecode = FLOAT_LIST_DECODE_NAME.equals(name) && FLOAT_LIST_DECODE_DESC.equals(desc);
            if (isCreate) {
                hasCreateElement = true;
            } else if (isDecode) {
                hasDecodeList = true;
            } else {
                return null;
            }
            return new MethodVisitor(ASM9) {
                @Override
                public void visitTypeInsn(final int opcode, final String type) {
                    if (isCreate && opcode == CHECKCAST && expectedArrayDescriptor.equals(type)) {
                        hasExpectedArrayCast = true;
                    }
                }

                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC && SCOPE_HELPER.equals(owner)) {
                        alreadyPatched = true;
                    }
                }
            };
        }
    }

    private static final class DeformerReparentScan extends ClassVisitor {
        private boolean hasTargetMethod;
        private boolean hasUndoCall;
        private boolean alreadyPatched;

        DeformerReparentScan() {
            super(ASM9);
        }

        boolean matches() {
            return hasTargetMethod && hasUndoCall;
        }

        @Override
        public MethodVisitor visitMethod(
                final int access, final String name, final String desc, final String sig, final String[] ex) {
            if (SYNTH_BASIC_UNDO_METHOD.equals(name) || SYNTH_KEYFORM_UNDO_METHOD.equals(name)) {
                alreadyPatched = true;
                return null;
            }
            final boolean isTarget = DEFORMER_REPARENT_METHOD.equals(name) && DEFORMER_REPARENT_DESC.equals(desc);
            if (isTarget) {
                hasTargetMethod = true;
            }
            return new MethodVisitor(ASM9) {
                @Override
                public void visitMethodInsn(
                        final int opcode,
                        final String owner,
                        final String mName,
                        final String mDesc,
                        final boolean itf) {
                    if (opcode == INVOKESTATIC && SCOPE_HELPER.equals(owner)) {
                        alreadyPatched = true;
                    }
                    if (isTarget
                            && opcode == INVOKEVIRTUAL
                            && CREATE_UNDO_DESC.equals(mDesc)
                            && isDeformerUndoHandlerOwner(owner)
                            && (CREATE_UNDO_BASIC_METHOD.equals(mName) || CREATE_UNDO_KEYFORM_METHOD.equals(mName))) {
                        hasUndoCall = true;
                    }
                }
            };
        }
    }
}
