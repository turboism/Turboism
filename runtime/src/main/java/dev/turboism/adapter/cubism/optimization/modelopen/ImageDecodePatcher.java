package dev.turboism.adapter.cubism.optimization.modelopen;

import static org.objectweb.asm.Opcodes.ACC_FINAL;
import static org.objectweb.asm.Opcodes.ACC_PRIVATE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ACC_STATIC;
import static org.objectweb.asm.Opcodes.ACC_SYNCHRONIZED;
import static org.objectweb.asm.Opcodes.ACC_SYNTHETIC;
import static org.objectweb.asm.Opcodes.ACC_TRANSIENT;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ASM9;
import static org.objectweb.asm.Opcodes.CHECKCAST;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.GETSTATIC;
import static org.objectweb.asm.Opcodes.IADD;
import static org.objectweb.asm.Opcodes.ICONST_0;
import static org.objectweb.asm.Opcodes.ICONST_1;
import static org.objectweb.asm.Opcodes.ICONST_4;
import static org.objectweb.asm.Opcodes.ICONST_M1;
import static org.objectweb.asm.Opcodes.IFNE;
import static org.objectweb.asm.Opcodes.IFNONNULL;
import static org.objectweb.asm.Opcodes.IFNULL;
import static org.objectweb.asm.Opcodes.ILOAD;
import static org.objectweb.asm.Opcodes.IMUL;
import static org.objectweb.asm.Opcodes.INEG;
import static org.objectweb.asm.Opcodes.INVOKEINTERFACE;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.INVOKESTATIC;
import static org.objectweb.asm.Opcodes.INVOKEVIRTUAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.ISTORE;
import static org.objectweb.asm.Opcodes.ISUB;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.POP;
import static org.objectweb.asm.Opcodes.PUTFIELD;
import static org.objectweb.asm.Opcodes.PUTSTATIC;
import static org.objectweb.asm.Opcodes.RETURN;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.weaving.HostClassWriters;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import java.util.ArrayDeque;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Patches {@code jp/noids/graphics/UtImage} for memory-cached PNG decode and fast ABGR-to-ARGB
 * conversion, hardens static loaded counters on {@code com/live2d/graphics/CImageResource}, and
 * accelerates {@code CImageResource.cacheList} registration and removal to amortized O(1).
 */
final class ImageDecodePatcher {

    private static final String CONTRACT_ID = "modelopen-optimization";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    static final String UT_IMAGE = OptimizationModelHostNames.UT_IMAGE;
    static final String IMAGE_RESOURCE = "com/live2d/graphics/CImageResource";

    private static final String BRIDGE_OWNER = "dev/turboism/adapter/cubism/optimization/modelopen/ImageDecodeBridge";
    private static final String READ_BUFFERED_IMAGE_NAME = "readBufferedImage";
    private static final String READ_BUFFERED_IMAGE_DESC =
            "(Ljava/io/InputStream;Ljava/io/InputStream;I)Ljava/awt/image/BufferedImage;";
    private static final String TRY_CONVERT_NAME = "tryConvertToIntArgb";
    private static final String TRY_CONVERT_DESC = "(Ljava/awt/image/BufferedImage;I)Ljava/awt/image/BufferedImage;";
    private static final String WRAP_IMMUTABLE_BYTES_NAME = "wrapImmutableImageBytes";
    private static final String WRAP_IMMUTABLE_BYTES_DESC = "([B)Ljava/io/ByteArrayInputStream;";

    private static final String GET_BUFFERED_IMAGE_NAME = "getBufferedImage";
    private static final String GET_BUFFERED_IMAGE_DESC = OptimizationModelHostNames.GET_BUFFERED_IMAGE_DESC;
    private static final String CREATE_SAME_TYPE_NAME = "createSameTypeImage";
    private static final String CREATE_SAME_TYPE_DESC =
            "(Ljava/awt/image/BufferedImage;I)Ljava/awt/image/BufferedImage;";
    private static final String NATIVE_CREATE_SAME_TYPE_NAME = "turboism$nativeCreateSameTypeImage";

    private static final String IMAGEIO_OWNER = "javax/imageio/ImageIO";
    private static final String IMAGEIO_READ_NAME = "read";
    private static final String IMAGEIO_READ_STREAM_DESC = "(Ljava/io/InputStream;)Ljava/awt/image/BufferedImage;";

    private static final String BYTE_ARRAY_INPUT_STREAM = "java/io/ByteArrayInputStream";
    private static final String CTOR_NAME = "<init>";
    private static final String BYTE_ARRAY_CTOR_DESC = "([B)V";
    private static final String GET_IMAGE_EXE_NAME = "getImage_exe";
    private static final String GET_IMAGE_EXE_DESC = "()Lcom/live2d/graphics/CWritableImage;";

    private static final String FIELD_LOADED_COUNT = "loadedCount";
    private static final String FIELD_LOADED_BYTES = "loadedBytes";
    private static final String FIELD_WIDTH = "width";
    private static final String FIELD_HEIGHT = "height";
    private static final String FIELD_IS_DISPOSED = "isDisposed";
    private static final String FIELD_IMAGE = "image";
    private static final String FIELD_IMAGE_FILE_BUF = "imageFileBuf";
    private static final String FIELD_CACHE_LIST = "cacheList";
    private static final String FIELD_CACHE_SLOT_PLUS_ONE = "turboism$cacheSlotPlusOne";
    private static final String CACHE_LIST_DESC = "Lcom/live2d/type/CArrayList;";
    private static final String CARRAY_LIST_OWNER = "com/live2d/type/CArrayList";
    private static final String CACHE_ENTRY_OWNER = OptimizationModelHostNames.CACHE_ENTRY_OWNER;
    private static final String CACHE_ENTRY_CTOR_DESC = "(Lcom/live2d/graphics/CImageResource;)V";
    private static final String CACHE_ENTRY_REF_METHOD = OptimizationModelHostNames.CACHE_ENTRY_REF_METHOD;
    private static final String CACHE_ENTRY_REF_DESC = "()Ljava/lang/ref/SoftReference;";
    private static final String SOFT_REFERENCE_OWNER = "java/lang/ref/SoftReference";
    private static final String SOFT_REFERENCE_GET_NAME = "get";
    private static final String SOFT_REFERENCE_GET_DESC = "()Ljava/lang/Object;";
    private static final String ITERATOR_OWNER = "java/util/Iterator";
    private static final String ITERATOR_METHOD_NAME = "iterator";
    private static final String ITERATOR_METHOD_DESC = "()Ljava/util/Iterator;";
    private static final String ITERATOR_HAS_NEXT_NAME = "hasNext";
    private static final String ITERATOR_HAS_NEXT_DESC = "()Z";
    private static final String ITERATOR_NEXT_NAME = "next";
    private static final String ITERATOR_NEXT_DESC = "()Ljava/lang/Object;";
    private static final String ITERATOR_REMOVE_NAME = "remove";
    private static final String VOID_DESC = "()V";
    private static final String LIST_ADD_NAME = "add";
    private static final String LIST_ADD_DESC = "(Ljava/lang/Object;)Z";
    private static final String KOTLIN_INTRINSICS_OWNER = "kotlin/jvm/internal/Intrinsics";
    private static final String CHECK_NOT_NULL_NAME = "checkNotNull";
    private static final String CHECK_NOT_NULL_DESC = "(Ljava/lang/Object;)V";
    private static final String REMOVE_FROM_CACHE_LIST_NAME = "removeFromCacheList";
    private static final String CACHE_BRIDGE_OWNER =
            "dev/turboism/adapter/cubism/optimization/modelopen/ImageCacheListFastBridge";
    private static final String CACHE_BRIDGE_ADD_NAME = "addToCacheList";
    private static final String CACHE_BRIDGE_ADD_DESC = "(Ljava/util/List;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String CACHE_BRIDGE_REMOVE_NAME = "removeFromCacheList";
    private static final String CACHE_BRIDGE_REMOVE_DESC = "(Ljava/util/List;Ljava/lang/Object;)V";
    private static final String OBJ_TO_INT_DESC = "(Ljava/lang/Object;)I";
    private static final String OBJ_INT_TO_VOID_DESC = "(Ljava/lang/Object;I)V";
    private static final String OBJ_TO_SOFT_REF_DESC = "(Ljava/lang/Object;)Ljava/lang/ref/SoftReference;";
    private static final String ADD_LOADED_COUNT_NAME = "turboism$addLoadedCount";
    private static final String ADD_LOADED_BYTES_NAME = "turboism$addLoadedBytes";
    private static final String NEEDS_PREDECODE_NAME = "turboism$needsPredecode";
    private static final String INT_VOID_DESC = "(I)V";
    private static final String NEEDS_PREDECODE_DESC = "()Z";
    private static final int REQUIRED_STATS_REWRITE_SITES = 10;
    private static final int REQUIRED_ZERO_COPY_REWRITE_SITES = 1;
    private static final int REQUIRED_CACHE_ADD_REWRITE_SITES = 1;
    private static final int REQUIRED_CACHE_REMOVE_REWRITE_SITES = 1;

    private ImageDecodePatcher() {}

    static byte[] tryPatch(final String internalName, final ClassLoader loader, final byte[] classfileBuffer) {
        if (UT_IMAGE.equals(internalName)) {
            return patchUtImage(loader, classfileBuffer);
        }
        if (IMAGE_RESOURCE.equals(internalName)) {
            return patchImageResource(loader, classfileBuffer);
        }
        return null;
    }

    private static byte[] patchUtImage(final ClassLoader loader, final byte[] classfileBuffer) {
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        if (HostClassWriters.hasDeclaredMethod(reader, NATIVE_CREATE_SAME_TYPE_NAME, CREATE_SAME_TYPE_DESC)
                || HostClassWriters.callsOwner(reader, BRIDGE_OWNER)) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final boolean[] patchedStreamRead = new boolean[1];
        final boolean[] patchedSameType = new boolean[1];
        final ClassVisitor visitor = new ClassVisitor(ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String desc,
                    final String signature,
                    final String[] exceptions) {
                if (GET_BUFFERED_IMAGE_NAME.equals(name) && GET_BUFFERED_IMAGE_DESC.equals(desc)) {
                    final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                    return new MethodVisitor(ASM9, mv) {
                        @Override
                        public void visitMethodInsn(
                                final int opcode,
                                final String owner,
                                final String mName,
                                final String mDesc,
                                final boolean isInterface) {
                            if (opcode == INVOKESTATIC
                                    && IMAGEIO_OWNER.equals(owner)
                                    && IMAGEIO_READ_NAME.equals(mName)
                                    && IMAGEIO_READ_STREAM_DESC.equals(mDesc)) {
                                patchedStreamRead[0] = true;
                                super.visitVarInsn(ALOAD, 0);
                                super.visitVarInsn(ILOAD, 1);
                                super.visitMethodInsn(
                                        INVOKESTATIC,
                                        BRIDGE_OWNER,
                                        READ_BUFFERED_IMAGE_NAME,
                                        READ_BUFFERED_IMAGE_DESC,
                                        false);
                                return;
                            }
                            super.visitMethodInsn(opcode, owner, mName, mDesc, isInterface);
                        }
                    };
                }
                if (CREATE_SAME_TYPE_NAME.equals(name) && CREATE_SAME_TYPE_DESC.equals(desc)) {
                    patchedSameType[0] = true;
                    emitFastCreateSameTypeWrapper(super.visitMethod(access, name, desc, signature, exceptions));
                    return super.visitMethod(
                            ACC_PRIVATE | ACC_STATIC, NATIVE_CREATE_SAME_TYPE_NAME, desc, signature, exceptions);
                }
                return super.visitMethod(access, name, desc, signature, exceptions);
            }
        };
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        if (!patchedStreamRead[0] || !patchedSameType[0]) {
            return null;
        }
        return writer.toByteArray();
    }

    private static void emitFastCreateSameTypeWrapper(final MethodVisitor mv) {
        final Label fallback = new Label();
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, BRIDGE_OWNER, TRY_CONVERT_NAME, TRY_CONVERT_DESC, false);
        mv.visitInsn(DUP);
        mv.visitJumpInsn(IFNULL, fallback);
        mv.visitInsn(ARETURN);

        mv.visitLabel(fallback);
        mv.visitInsn(org.objectweb.asm.Opcodes.POP);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitMethodInsn(INVOKESTATIC, UT_IMAGE, NATIVE_CREATE_SAME_TYPE_NAME, CREATE_SAME_TYPE_DESC, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static byte[] patchImageResource(final ClassLoader loader, final byte[] classfileBuffer) {
        final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
        if (HostClassWriters.hasDeclaredMethod(reader, ADD_LOADED_COUNT_NAME, INT_VOID_DESC)
                || HostClassWriters.callsOwner(reader, CACHE_BRIDGE_OWNER)) {
            return null;
        }
        if (!hasExpectedCacheListShape(reader)) {
            return null;
        }
        final ClassWriter writer = HostClassWriters.newResourceFrameWriter(reader, loader);
        final int[] statsRewrites = new int[1];
        final int[] zeroCopyRewrites = new int[1];
        final int[] cacheAddRewrites = new int[1];
        final int[] cacheRemoveRewrites = new int[1];
        final ClassVisitor visitor = new ClassVisitor(ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(
                    final int access,
                    final String name,
                    final String desc,
                    final String signature,
                    final String[] exceptions) {
                if (REMOVE_FROM_CACHE_LIST_NAME.equals(name) && VOID_DESC.equals(desc)) {
                    cacheRemoveRewrites[0]++;
                    emitFastRemoveFromCacheList(super.visitMethod(access, name, desc, signature, exceptions));
                    return null;
                }
                final MethodVisitor mv = super.visitMethod(access, name, desc, signature, exceptions);
                MethodVisitor chained = new ImageResourceStatsMethodVisitor(mv, statsRewrites);
                if (GET_IMAGE_EXE_NAME.equals(name) && GET_IMAGE_EXE_DESC.equals(desc)) {
                    chained = new ImageResourceZeroCopyStreamVisitor(chained, zeroCopyRewrites);
                } else if (CTOR_NAME.equals(name) && VOID_DESC.equals(desc)) {
                    chained = new ImageResourceCacheAddVisitor(chained, cacheAddRewrites);
                }
                return chained;
            }

            @Override
            public void visitEnd() {
                final FieldVisitor slotField = super.visitField(
                        ACC_PRIVATE | ACC_TRANSIENT | ACC_SYNTHETIC, FIELD_CACHE_SLOT_PLUS_ONE, "I", null, null);
                if (slotField != null) {
                    slotField.visitEnd();
                }
                emitAtomicAddHelper(
                        super.visitMethod(
                                ACC_PRIVATE | ACC_STATIC | ACC_SYNCHRONIZED,
                                ADD_LOADED_COUNT_NAME,
                                INT_VOID_DESC,
                                null,
                                null),
                        FIELD_LOADED_COUNT);
                emitAtomicAddHelper(
                        super.visitMethod(
                                ACC_PRIVATE | ACC_STATIC | ACC_SYNCHRONIZED,
                                ADD_LOADED_BYTES_NAME,
                                INT_VOID_DESC,
                                null,
                                null),
                        FIELD_LOADED_BYTES);
                emitNeedsPredecodeHelper(super.visitMethod(
                        ACC_PUBLIC | ACC_FINAL | ACC_SYNCHRONIZED,
                        NEEDS_PREDECODE_NAME,
                        NEEDS_PREDECODE_DESC,
                        null,
                        null));
                emitGetCacheSlotHelper(super.visitMethod(
                        ACC_PUBLIC | ACC_STATIC | ACC_SYNTHETIC,
                        ImageCacheListFastBridge.GET_CACHE_SLOT_METHOD,
                        OBJ_TO_INT_DESC,
                        null,
                        null));
                emitSetCacheSlotHelper(super.visitMethod(
                        ACC_PUBLIC | ACC_STATIC | ACC_SYNTHETIC,
                        ImageCacheListFastBridge.SET_CACHE_SLOT_METHOD,
                        OBJ_INT_TO_VOID_DESC,
                        null,
                        null));
                emitEntryRefHelper(super.visitMethod(
                        ACC_PUBLIC | ACC_STATIC | ACC_SYNTHETIC,
                        ImageCacheListFastBridge.ENTRY_REF_METHOD,
                        OBJ_TO_SOFT_REF_DESC,
                        null,
                        null));
                super.visitEnd();
            }
        };
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        if (statsRewrites[0] != REQUIRED_STATS_REWRITE_SITES
                || zeroCopyRewrites[0] != REQUIRED_ZERO_COPY_REWRITE_SITES
                || cacheAddRewrites[0] != REQUIRED_CACHE_ADD_REWRITE_SITES
                || cacheRemoveRewrites[0] != REQUIRED_CACHE_REMOVE_REWRITE_SITES) {
            return null;
        }
        return writer.toByteArray();
    }

    /** Verifies {@code cacheList} field and {@code removeFromCacheList()} shape before rewriting. */
    private static boolean hasExpectedCacheListShape(final ClassReader reader) {
        final boolean[] hasField = new boolean[1];
        final boolean[] sawRemoveMethod = new boolean[1];
        final boolean[] sawCacheListGet = new boolean[1];
        final boolean[] sawIterator = new boolean[1];
        final boolean[] sawEntryRef = new boolean[1];
        final boolean[] sawSoftRefGet = new boolean[1];
        final boolean[] sawIteratorRemove = new boolean[1];
        final boolean[] sawUnexpected = new boolean[1];

        reader.accept(
                new ClassVisitor(ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        if ((access & ACC_STATIC) != 0
                                && FIELD_CACHE_LIST.equals(name)
                                && CACHE_LIST_DESC.equals(descriptor)) {
                            hasField[0] = true;
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!REMOVE_FROM_CACHE_LIST_NAME.equals(name) || !VOID_DESC.equals(descriptor)) {
                            return null;
                        }
                        sawRemoveMethod[0] = true;
                        return new MethodVisitor(ASM9) {
                            @Override
                            public void visitFieldInsn(
                                    final int opcode, final String owner, final String fName, final String fDesc) {
                                if (opcode == GETSTATIC
                                        && IMAGE_RESOURCE.equals(owner)
                                        && FIELD_CACHE_LIST.equals(fName)
                                        && CACHE_LIST_DESC.equals(fDesc)) {
                                    sawCacheListGet[0] = true;
                                } else {
                                    sawUnexpected[0] = true;
                                }
                            }

                            @Override
                            public void visitMethodInsn(
                                    final int opcode,
                                    final String owner,
                                    final String mName,
                                    final String mDesc,
                                    final boolean isInterface) {
                                if (opcode == INVOKEVIRTUAL
                                        && CARRAY_LIST_OWNER.equals(owner)
                                        && ITERATOR_METHOD_NAME.equals(mName)
                                        && ITERATOR_METHOD_DESC.equals(mDesc)) {
                                    sawIterator[0] = true;
                                } else if (opcode == INVOKEVIRTUAL
                                        && CACHE_ENTRY_OWNER.equals(owner)
                                        && CACHE_ENTRY_REF_METHOD.equals(mName)
                                        && CACHE_ENTRY_REF_DESC.equals(mDesc)) {
                                    sawEntryRef[0] = true;
                                } else if (opcode == INVOKEVIRTUAL
                                        && SOFT_REFERENCE_OWNER.equals(owner)
                                        && SOFT_REFERENCE_GET_NAME.equals(mName)
                                        && SOFT_REFERENCE_GET_DESC.equals(mDesc)) {
                                    sawSoftRefGet[0] = true;
                                } else if (opcode == INVOKEINTERFACE
                                        && ITERATOR_OWNER.equals(owner)
                                        && ITERATOR_REMOVE_NAME.equals(mName)
                                        && VOID_DESC.equals(mDesc)) {
                                    sawIteratorRemove[0] = true;
                                } else if (!isExpectedIteratorOrNullCheck(opcode, owner, mName, mDesc)) {
                                    sawUnexpected[0] = true;
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        return hasField[0]
                && sawRemoveMethod[0]
                && sawCacheListGet[0]
                && sawIterator[0]
                && sawEntryRef[0]
                && sawSoftRefGet[0]
                && sawIteratorRemove[0]
                && !sawUnexpected[0];
    }

    private static boolean isExpectedIteratorOrNullCheck(
            final int opcode, final String owner, final String name, final String desc) {
        if (opcode == INVOKEINTERFACE && ITERATOR_OWNER.equals(owner)) {
            return (ITERATOR_HAS_NEXT_NAME.equals(name) && ITERATOR_HAS_NEXT_DESC.equals(desc))
                    || (ITERATOR_NEXT_NAME.equals(name) && ITERATOR_NEXT_DESC.equals(desc));
        }
        return opcode == INVOKESTATIC
                && KOTLIN_INTRINSICS_OWNER.equals(owner)
                && CHECK_NOT_NULL_NAME.equals(name)
                && CHECK_NOT_NULL_DESC.equals(desc);
    }

    private static void emitFastRemoveFromCacheList(final MethodVisitor mv) {
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, IMAGE_RESOURCE, FIELD_CACHE_LIST, CACHE_LIST_DESC);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitMethodInsn(INVOKESTATIC, CACHE_BRIDGE_OWNER, CACHE_BRIDGE_REMOVE_NAME, CACHE_BRIDGE_REMOVE_DESC, false);
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitGetCacheSlotHelper(final MethodVisitor mv) {
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, IMAGE_RESOURCE);
        mv.visitFieldInsn(GETFIELD, IMAGE_RESOURCE, FIELD_CACHE_SLOT_PLUS_ONE, "I");
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitSetCacheSlotHelper(final MethodVisitor mv) {
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, IMAGE_RESOURCE);
        mv.visitVarInsn(ILOAD, 1);
        mv.visitFieldInsn(PUTFIELD, IMAGE_RESOURCE, FIELD_CACHE_SLOT_PLUS_ONE, "I");
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitEntryRefHelper(final MethodVisitor mv) {
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitTypeInsn(CHECKCAST, CACHE_ENTRY_OWNER);
        mv.visitMethodInsn(INVOKEVIRTUAL, CACHE_ENTRY_OWNER, CACHE_ENTRY_REF_METHOD, CACHE_ENTRY_REF_DESC, false);
        mv.visitInsn(ARETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitAtomicAddHelper(final MethodVisitor mv, final String fieldName) {
        mv.visitCode();
        mv.visitFieldInsn(GETSTATIC, IMAGE_RESOURCE, fieldName, "I");
        mv.visitVarInsn(ILOAD, 0);
        mv.visitInsn(IADD);
        mv.visitFieldInsn(PUTSTATIC, IMAGE_RESOURCE, fieldName, "I");
        mv.visitInsn(RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitNeedsPredecodeHelper(final MethodVisitor mv) {
        final Label no = new Label();
        mv.visitCode();
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, IMAGE_RESOURCE, FIELD_IS_DISPOSED, "Z");
        mv.visitJumpInsn(IFNE, no);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, IMAGE_RESOURCE, FIELD_IMAGE, "Lcom/live2d/graphics/CWritableImage;");
        mv.visitJumpInsn(IFNONNULL, no);
        mv.visitVarInsn(ALOAD, 0);
        mv.visitFieldInsn(GETFIELD, IMAGE_RESOURCE, FIELD_IMAGE_FILE_BUF, "[B");
        mv.visitJumpInsn(IFNULL, no);
        mv.visitInsn(ICONST_1);
        mv.visitInsn(IRETURN);

        mv.visitLabel(no);
        mv.visitInsn(ICONST_0);
        mv.visitInsn(IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static final class ImageResourceStatsMethodVisitor extends MethodVisitor {

        private final int[] rewriteCount;
        private final ArrayDeque<Runnable> buffer = new ArrayDeque<>();
        private boolean capturingCount;
        private boolean capturingBytes;
        private int countStage;
        private int countTempSlot;
        private int countDeltaOpcode;
        private int bytesStage;
        private int bytesOpOpcode;

        private ImageResourceStatsMethodVisitor(final MethodVisitor delegate, final int[] rewriteCount) {
            super(ASM9, delegate);
            this.rewriteCount = rewriteCount;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (!this.capturingCount
                    && !this.capturingBytes
                    && opcode == GETSTATIC
                    && IMAGE_RESOURCE.equals(owner)
                    && FIELD_LOADED_COUNT.equals(name)
                    && "I".equals(descriptor)) {
                this.capturingCount = true;
                this.countStage = 1;
                this.buffer.addLast(() -> super.visitFieldInsn(opcode, owner, name, descriptor));
                return;
            }
            if (this.capturingCount
                    && this.countStage == 5
                    && opcode == PUTSTATIC
                    && IMAGE_RESOURCE.equals(owner)
                    && FIELD_LOADED_COUNT.equals(name)
                    && "I".equals(descriptor)) {
                super.visitInsn(this.countDeltaOpcode);
                super.visitMethodInsn(INVOKESTATIC, IMAGE_RESOURCE, ADD_LOADED_COUNT_NAME, INT_VOID_DESC, false);
                this.buffer.clear();
                this.capturingCount = false;
                this.rewriteCount[0]++;
                return;
            }
            if (!this.capturingCount
                    && !this.capturingBytes
                    && opcode == GETSTATIC
                    && IMAGE_RESOURCE.equals(owner)
                    && FIELD_LOADED_BYTES.equals(name)
                    && "I".equals(descriptor)) {
                this.capturingBytes = true;
                this.bytesStage = 1;
                this.buffer.addLast(() -> super.visitFieldInsn(opcode, owner, name, descriptor));
                return;
            }
            if (this.capturingBytes && opcode == GETFIELD && IMAGE_RESOURCE.equals(owner)) {
                if (this.bytesStage == 2 && FIELD_WIDTH.equals(name)) {
                    this.bytesStage = 3;
                    this.buffer.addLast(() -> super.visitFieldInsn(opcode, owner, name, descriptor));
                    return;
                }
                if (this.bytesStage == 4 && FIELD_HEIGHT.equals(name)) {
                    this.bytesStage = 5;
                    this.buffer.addLast(() -> super.visitFieldInsn(opcode, owner, name, descriptor));
                    return;
                }
            }
            if (this.capturingBytes
                    && this.bytesStage == 9
                    && opcode == PUTSTATIC
                    && IMAGE_RESOURCE.equals(owner)
                    && FIELD_LOADED_BYTES.equals(name)
                    && "I".equals(descriptor)) {
                super.visitVarInsn(ALOAD, 0);
                super.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, IMAGE_RESOURCE, FIELD_WIDTH, "I");
                super.visitVarInsn(ALOAD, 0);
                super.visitFieldInsn(org.objectweb.asm.Opcodes.GETFIELD, IMAGE_RESOURCE, FIELD_HEIGHT, "I");
                super.visitInsn(IMUL);
                super.visitInsn(ICONST_4);
                super.visitInsn(IMUL);
                if (this.bytesOpOpcode == ISUB) {
                    super.visitInsn(INEG);
                }
                super.visitMethodInsn(INVOKESTATIC, IMAGE_RESOURCE, ADD_LOADED_BYTES_NAME, INT_VOID_DESC, false);
                this.buffer.clear();
                this.capturingBytes = false;
                this.rewriteCount[0]++;
                return;
            }
            flushBuffer();
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            if (this.capturingCount) {
                if (this.countStage == 1 && opcode == ISTORE) {
                    this.countStage = 2;
                    this.countTempSlot = varIndex;
                    this.buffer.addLast(() -> super.visitVarInsn(opcode, varIndex));
                    return;
                }
                if (this.countStage == 2 && opcode == ILOAD && varIndex == this.countTempSlot) {
                    this.countStage = 3;
                    this.buffer.addLast(() -> super.visitVarInsn(opcode, varIndex));
                    return;
                }
            } else if (this.capturingBytes && opcode == ALOAD && varIndex == 0) {
                if (this.bytesStage == 1) {
                    this.bytesStage = 2;
                    this.buffer.addLast(() -> super.visitVarInsn(opcode, varIndex));
                    return;
                }
                if (this.bytesStage == 3) {
                    this.bytesStage = 4;
                    this.buffer.addLast(() -> super.visitVarInsn(opcode, varIndex));
                    return;
                }
            }
            flushBuffer();
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (this.capturingCount) {
                if (this.countStage == 3 && (opcode == ICONST_1 || opcode == ICONST_M1)) {
                    this.countStage = 4;
                    this.countDeltaOpcode = opcode;
                    this.buffer.addLast(() -> super.visitInsn(opcode));
                    return;
                }
                if (this.countStage == 4 && opcode == IADD) {
                    this.countStage = 5;
                    this.buffer.addLast(() -> super.visitInsn(opcode));
                    return;
                }
            } else if (this.capturingBytes) {
                if (this.bytesStage == 5 && opcode == IMUL) {
                    this.bytesStage = 6;
                    this.buffer.addLast(() -> super.visitInsn(opcode));
                    return;
                }
                if (this.bytesStage == 6 && opcode == ICONST_4) {
                    this.bytesStage = 7;
                    this.buffer.addLast(() -> super.visitInsn(opcode));
                    return;
                }
                if (this.bytesStage == 7 && opcode == IMUL) {
                    this.bytesStage = 8;
                    this.buffer.addLast(() -> super.visitInsn(opcode));
                    return;
                }
                if (this.bytesStage == 8 && (opcode == IADD || opcode == ISUB)) {
                    this.bytesStage = 9;
                    this.bytesOpOpcode = opcode;
                    this.buffer.addLast(() -> super.visitInsn(opcode));
                    return;
                }
            }
            flushBuffer();
            super.visitInsn(opcode);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            flushBuffer();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            flushBuffer();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            flushBuffer();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushBuffer();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushBuffer();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushBuffer();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            flushBuffer();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitEnd() {
            flushBuffer();
            super.visitEnd();
        }

        private void flushBuffer() {
            this.capturingCount = false;
            this.capturingBytes = false;
            while (!this.buffer.isEmpty()) {
                this.buffer.removeFirst().run();
            }
        }
    }

    /**
     * Replaces {@code new ByteArrayInputStream(imageFileBuf)} in {@code getImage_exe()} with
     * {@link ImageDecodeBridge#wrapImmutableImageBytes(byte[])} so PNG decoding avoids copying the
     * image buffer while preserving {@link java.io.ByteArrayInputStream} static typing.
     */
    private static final class ImageResourceZeroCopyStreamVisitor extends MethodVisitor {

        private static final int STAGE_NONE = 0;
        private static final int STAGE_AFTER_NEW = 1;
        private static final int STAGE_AFTER_DUP = 2;
        private static final int STAGE_AFTER_ALOAD = 3;

        private final int[] rewriteCount;
        private final ArrayDeque<Runnable> buffer = new ArrayDeque<>();
        private int stage = STAGE_NONE;
        private int arrayVarSlot;

        private ImageResourceZeroCopyStreamVisitor(final MethodVisitor delegate, final int[] rewriteCount) {
            super(ASM9, delegate);
            this.rewriteCount = rewriteCount;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (this.stage == STAGE_NONE && opcode == NEW && BYTE_ARRAY_INPUT_STREAM.equals(type)) {
                this.stage = STAGE_AFTER_NEW;
                this.buffer.addLast(() -> super.visitTypeInsn(opcode, type));
                return;
            }
            flushBuffer();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (this.stage == STAGE_AFTER_NEW && opcode == DUP) {
                this.stage = STAGE_AFTER_DUP;
                this.buffer.addLast(() -> super.visitInsn(opcode));
                return;
            }
            flushBuffer();
            super.visitInsn(opcode);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            if (this.stage == STAGE_AFTER_DUP && opcode == ALOAD) {
                this.stage = STAGE_AFTER_ALOAD;
                this.arrayVarSlot = varIndex;
                this.buffer.addLast(() -> super.visitVarInsn(opcode, varIndex));
                return;
            }
            flushBuffer();
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (this.stage == STAGE_AFTER_ALOAD
                    && opcode == INVOKESPECIAL
                    && BYTE_ARRAY_INPUT_STREAM.equals(owner)
                    && CTOR_NAME.equals(name)
                    && BYTE_ARRAY_CTOR_DESC.equals(descriptor)) {
                super.visitVarInsn(ALOAD, this.arrayVarSlot);
                super.visitMethodInsn(
                        INVOKESTATIC, BRIDGE_OWNER, WRAP_IMMUTABLE_BYTES_NAME, WRAP_IMMUTABLE_BYTES_DESC, false);
                this.buffer.clear();
                this.stage = STAGE_NONE;
                this.rewriteCount[0]++;
                return;
            }
            flushBuffer();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            flushBuffer();
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            flushBuffer();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushBuffer();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushBuffer();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushBuffer();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            flushBuffer();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            flushBuffer();
            super.visitFrame(type, numLocal, local, numStack, stack);
        }

        @Override
        public void visitEnd() {
            flushBuffer();
            super.visitEnd();
        }

        private void flushBuffer() {
            this.stage = STAGE_NONE;
            while (!this.buffer.isEmpty()) {
                this.buffer.removeFirst().run();
            }
        }
    }

    /**
     * Replaces {@code cacheList.add(new CImageResource$b(this))} in {@code CImageResource.<init>()}
     * with {@link ImageCacheListFastBridge#addToCacheList(java.util.List, Object, Object)} so each
     * resource records its slot index under the {@code cacheList} monitor.
     */
    private static final class ImageResourceCacheAddVisitor extends MethodVisitor {

        private static final int STAGE_NONE = 0;
        private static final int STAGE_AFTER_GETSTATIC = 1;
        private static final int STAGE_AFTER_NEW = 2;
        private static final int STAGE_AFTER_DUP = 3;
        private static final int STAGE_AFTER_ALOAD_THIS = 4;
        private static final int STAGE_AFTER_ENTRY_CTOR = 5;
        private static final int STAGE_AFTER_LIST_ADD = 6;

        private final int[] rewriteCount;
        private final ArrayDeque<Runnable> buffer = new ArrayDeque<>();
        private int stage = STAGE_NONE;

        private ImageResourceCacheAddVisitor(final MethodVisitor delegate, final int[] rewriteCount) {
            super(ASM9, delegate);
            this.rewriteCount = rewriteCount;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            if (this.stage == STAGE_NONE
                    && opcode == GETSTATIC
                    && IMAGE_RESOURCE.equals(owner)
                    && FIELD_CACHE_LIST.equals(name)
                    && CACHE_LIST_DESC.equals(descriptor)) {
                this.stage = STAGE_AFTER_GETSTATIC;
                this.buffer.addLast(() -> super.visitFieldInsn(opcode, owner, name, descriptor));
                return;
            }
            flushBuffer();
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            if (this.stage == STAGE_AFTER_GETSTATIC && opcode == NEW && CACHE_ENTRY_OWNER.equals(type)) {
                this.stage = STAGE_AFTER_NEW;
                this.buffer.addLast(() -> super.visitTypeInsn(opcode, type));
                return;
            }
            flushBuffer();
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitInsn(final int opcode) {
            if (this.stage == STAGE_AFTER_NEW && opcode == DUP) {
                this.stage = STAGE_AFTER_DUP;
                this.buffer.addLast(() -> super.visitInsn(opcode));
                return;
            }
            if (this.stage == STAGE_AFTER_LIST_ADD && opcode == POP) {
                // Emit the 5 setup instructions (cacheList + new CImageResource$b(this)), drop CArrayList.add + POP.
                this.buffer.removeLast();
                while (!this.buffer.isEmpty()) {
                    this.buffer.removeFirst().run();
                }
                super.visitVarInsn(ALOAD, 0);
                super.visitMethodInsn(
                        INVOKESTATIC, CACHE_BRIDGE_OWNER, CACHE_BRIDGE_ADD_NAME, CACHE_BRIDGE_ADD_DESC, false);
                this.stage = STAGE_NONE;
                this.rewriteCount[0]++;
                return;
            }
            flushBuffer();
            super.visitInsn(opcode);
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            if (this.stage == STAGE_AFTER_DUP && opcode == ALOAD && varIndex == 0) {
                this.stage = STAGE_AFTER_ALOAD_THIS;
                this.buffer.addLast(() -> super.visitVarInsn(opcode, varIndex));
                return;
            }
            flushBuffer();
            super.visitVarInsn(opcode, varIndex);
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            if (this.stage == STAGE_AFTER_ALOAD_THIS
                    && opcode == INVOKESPECIAL
                    && CACHE_ENTRY_OWNER.equals(owner)
                    && CTOR_NAME.equals(name)
                    && CACHE_ENTRY_CTOR_DESC.equals(descriptor)) {
                this.stage = STAGE_AFTER_ENTRY_CTOR;
                this.buffer.addLast(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
                return;
            }
            if (this.stage == STAGE_AFTER_ENTRY_CTOR
                    && opcode == INVOKEVIRTUAL
                    && CARRAY_LIST_OWNER.equals(owner)
                    && LIST_ADD_NAME.equals(name)
                    && LIST_ADD_DESC.equals(descriptor)) {
                this.stage = STAGE_AFTER_LIST_ADD;
                this.buffer.addLast(() -> super.visitMethodInsn(opcode, owner, name, descriptor, isInterface));
                return;
            }
            flushBuffer();
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            flushBuffer();
            super.visitIntInsn(opcode, operand);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            flushBuffer();
            super.visitJumpInsn(opcode, label);
        }

        @Override
        public void visitLabel(final Label label) {
            flushBuffer();
            super.visitLabel(label);
        }

        @Override
        public void visitLdcInsn(final Object value) {
            flushBuffer();
            super.visitLdcInsn(value);
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            flushBuffer();
            super.visitIincInsn(varIndex, increment);
        }

        @Override
        public void visitFrame(
                final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
            flushBuffer();
            super.visitFrame(type, numLocal, local, numStack, stack);
        }

        @Override
        public void visitEnd() {
            flushBuffer();
            super.visitEnd();
        }

        private void flushBuffer() {
            this.stage = STAGE_NONE;
            while (!this.buffer.isEmpty()) {
                this.buffer.removeFirst().run();
            }
        }
    }
}
