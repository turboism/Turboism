package dev.turboism.adapter.cubism.optimization.atlas.image;

import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import java.util.LinkedHashMap;
import java.util.Map;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

/**
 * Rewrites the body of the host's private alpha workaround — {@code g.a(BufferedImage,
 * Graphics2D, BufferedImage, int, int)} under {@code com/live2d/util/f} on 5.3.x and
 * {@code com/live2d/util/e} on 5.2.03 — into a single {@code invokestatic
 * AtlasTileBboxDelegate.draw} call.
 *
 * <p>The host original performs page-sized scratch work per model image: two page-sized pool
 * buffers, a page-sized alpha merge loop and a page-sized SrcOver composite. The delegate runs the
 * identical algorithm with the scratch and merge bounds shrunk to the transformed-tile bounding box
 * clipped to the page, which was proven pixel-identical on the real 5.3.03 host on both the
 * editor-open and export paths.</p>
 *
 * <p>Fail-closed in two layers:</p>
 * <ol>
 *   <li><b>Shape gate</b> — the method must contain every verified anchor with its exact count;
 *       any deviation leaves the class unmodified.</li>
 *   <li><b>Rewrite</b> — emits only the delegate call and {@code return}; the original
 *       instructions, exception table and locals are dropped. Frames are preserved on the rest of
 *       the class — stripping them was proven to break verification.</li>
 * </ol>
 */
public final class AtlasTileBboxPatcher {

    static final String METHOD_NAME = OptimizationHostNames.METHOD_NAME;
    static final String METHOD_DESC =
            "(Ljava/awt/image/BufferedImage;Ljava/awt/Graphics2D;Ljava/awt/image/BufferedImage;II)V";
    /** Internal name of the delegate shipped in the agent jar. */
    static final String DELEGATE = "dev/turboism/adapter/cubism/optimization/atlas/image/AtlasTileBboxDelegate";

    static final String DELEGATE_METHOD = "draw";
    /**
     * The delegate signature carries the patched class object first: the {@code ldc} resolves
     * it in the host class's own loader context, which hands the bootstrap-loaded delegate the
     * one loader that can see the {@code jp.noids.*} helpers it invokes reflectively.
     */
    static final String DELEGATE_DESC = "(Ljava/lang/Class;" + METHOD_DESC.substring(1);

    /** Reviewed table that names the obfuscated host helpers this patch calls. */
    static final String HOST_TABLE = "atlas-tile-bbox";

    /** Separator between an internal owner name and its member name in a call site. */
    private static final String CALL_SEPARATOR = ".";

    // Table value ids; each names one host helper fact the patch reads.
    private static final String POOL_OWNER_ID = "poolOwner";
    private static final String POOL_GET_MEMBER_ID = "poolGetMember";
    private static final String POOL_RELEASE_MEMBER_ID = "poolReleaseMember";
    private static final String RASTER_OWNER_ID = "rasterOwner";
    private static final String RASTER_COPY_MEMBER_ID = "rasterCopyMember";
    private static final String RASTER_FILL_MEMBER_ID = "rasterFillMember";
    private static final String RASTER_INT_MEMBER_ID = "rasterIntMember";
    private static final String RASTER_BYTE_MEMBER_ID = "rasterByteMember";
    private static final String EDGE_OWNER_ID = "edgeOwner";
    private static final String EDGE_FILL_MEMBER_ID = "edgeFillMember";
    private static final String HINTS_OWNER_ID = "hintsOwner";
    private static final String HINTS_QUALITY_MEMBER_ID = "hintsQualityMember";
    private static final String HINTS_SPEED_MEMBER_ID = "hintsSpeedMember";
    private static final String HINTS_MASK_MEMBER_ID = "hintsMaskMember";

    /** Internal name of the host's pooled-image cache. */
    static final String POOL_OWNER = host(POOL_OWNER_ID);

    /** Member of the pooled-image cache that borrows a scratch image. */
    static final String POOL_GET_MEMBER = host(POOL_GET_MEMBER_ID);

    /** Member of the pooled-image cache that returns a scratch image. */
    static final String POOL_RELEASE_MEMBER = host(POOL_RELEASE_MEMBER_ID);

    /** Internal name of the host raster helper class. */
    static final String RASTER_OWNER = host(RASTER_OWNER_ID);

    /** Raster helper that copies one image into another at an offset. */
    static final String RASTER_COPY_MEMBER = host(RASTER_COPY_MEMBER_ID);

    /** Raster helper that fills an image with one colour. */
    static final String RASTER_FILL_MEMBER = host(RASTER_FILL_MEMBER_ID);

    /** Raster helper that exposes the int raster of an image. */
    static final String RASTER_INT_MEMBER = host(RASTER_INT_MEMBER_ID);

    /** Raster helper that exposes the byte raster of an image. */
    static final String RASTER_BYTE_MEMBER = host(RASTER_BYTE_MEMBER_ID);

    /** Internal name of the host edge-fill helper class. */
    static final String EDGE_OWNER = host(EDGE_OWNER_ID);

    /** Edge helper that fills the transparent rim of an image. */
    static final String EDGE_FILL_MEMBER = host(EDGE_FILL_MEMBER_ID);

    /** Internal name of the host rendering-hint helper class. */
    static final String HINTS_OWNER = host(HINTS_OWNER_ID);

    /** Hint helper that selects the quality interpolation. */
    static final String HINTS_QUALITY_MEMBER = host(HINTS_QUALITY_MEMBER_ID);

    /** Hint helper that selects the fastest interpolation. */
    static final String HINTS_SPEED_MEMBER = host(HINTS_SPEED_MEMBER_ID);

    /** Hint helper that selects the mask interpolation. */
    static final String HINTS_MASK_MEMBER = host(HINTS_MASK_MEMBER_ID);

    /** Descriptor of the pooled-image borrow member. */
    static final String POOL_GET_DESC = "(III)Ljava/awt/image/BufferedImage;";

    /** Descriptor of the pooled-image return member. */
    static final String POOL_RELEASE_DESC = "(Ljava/lang/Object;)V";

    /** Descriptor of the raster copy helper. */
    static final String RASTER_COPY_DESC = "(Ljava/awt/image/BufferedImage;Ljava/awt/image/BufferedImage;I)V";

    /** Descriptor of the raster fill helper. */
    static final String RASTER_FILL_DESC = "(Ljava/awt/image/BufferedImage;I)V";

    /** Descriptor of the int-raster accessor. */
    static final String RASTER_INT_DESC = "(Ljava/awt/image/BufferedImage;)[I";

    /** Descriptor of the byte-raster accessor. */
    static final String RASTER_BYTE_DESC = "(Ljava/awt/image/BufferedImage;)[B";

    /** Descriptor of the edge-fill helper. */
    static final String EDGE_FILL_DESC = "(Ljava/awt/image/BufferedImage;I)V";

    /** Descriptor shared by the three rendering-hint helpers. */
    static final String HINT_DESC = "(Ljava/awt/Graphics;)V";

    /** Fully qualified {@code Graphics2D.drawImage} anchor. */
    private static final String DRAW_IMAGE_CALL = "java/awt/Graphics2D.drawImage";

    /** Fully qualified {@code Arrays.fill} anchor. */
    private static final String ARRAYS_FILL_CALL = "java/util/Arrays.fill";

    private static final String POOL_GET_CALL = call(POOL_OWNER, POOL_GET_MEMBER);
    private static final String POOL_RELEASE_CALL = call(POOL_OWNER, POOL_RELEASE_MEMBER);
    private static final String RASTER_COPY_CALL = call(RASTER_OWNER, RASTER_COPY_MEMBER);
    private static final String RASTER_FILL_CALL = call(RASTER_OWNER, RASTER_FILL_MEMBER);
    private static final String RASTER_INT_CALL = call(RASTER_OWNER, RASTER_INT_MEMBER);
    private static final String RASTER_BYTE_CALL = call(RASTER_OWNER, RASTER_BYTE_MEMBER);
    private static final String EDGE_FILL_CALL = call(EDGE_OWNER, EDGE_FILL_MEMBER);
    private static final String HINTS_QUALITY_CALL = call(HINTS_OWNER, HINTS_QUALITY_MEMBER);
    private static final String HINTS_SPEED_CALL = call(HINTS_OWNER, HINTS_SPEED_MEMBER);
    private static final String HINTS_MASK_CALL = call(HINTS_OWNER, HINTS_MASK_MEMBER);

    private AtlasTileBboxPatcher() {}

    /** @return the helper owner or member the reviewed table declares */
    private static String host(final String id) {
        return TargetClassTable.baselineValue(HOST_TABLE, id);
    }

    private static String call(final String owner, final String member) {
        return owner + CALL_SEPARATOR + member;
    }

    /** Thrown when the observed method shape differs from the reviewed 5.3.03 structure. */
    public static final class NotApplicable extends Exception {
        NotApplicable(final String detail) {
            super(detail);
        }
    }

    /** Anchors observed in the target method, for diagnostics. */
    public record Anchors(Map<String, Integer> counts) {}

    /**
     * Returns the patched class bytes, or throws {@link NotApplicable} when the target method does
     * not match the reviewed shape.
     *
     * @param ownerInternalName the patched class's own internal name; the rewritten body loads it
     *                          with {@code ldc} so the delegate can resolve host helpers through
     *                          the patched class's loader
     */
    public static byte[] patch(final byte[] original, final String ownerInternalName) throws NotApplicable {
        final Map<String, Integer> anchors = scan(original);
        if (!shapeOk(anchors)) {
            throw new NotApplicable("anchor mismatch: " + anchors);
        }
        return rewrite(original, ownerInternalName);
    }

    /** Runs only the shape gate; the counts are returned for diagnostics. */
    public static Anchors inspect(final byte[] original) {
        return new Anchors(scan(original));
    }

    private static Map<String, Integer> scan(final byte[] original) {
        final Map<String, Integer> anchors = new LinkedHashMap<>();
        new ClassReader(original)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!METHOD_NAME.equals(name)
                                        || !METHOD_DESC.equals(descriptor)
                                        || (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                                    return null;
                                }
                                anchors.merge("method", 1, Integer::sum);
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String nm,
                                            final String desc,
                                            final boolean isInterface) {
                                        // The host helper names come from the reviewed
                                        // table, so they are not compile-time constants.
                                        final String callSite = owner + CALL_SEPARATOR + nm;
                                        if (POOL_GET_CALL.equals(callSite)) {
                                            anchors.merge("pool.get", 1, Integer::sum);
                                        } else if (POOL_RELEASE_CALL.equals(callSite)) {
                                            anchors.merge("pool.release", 1, Integer::sum);
                                        } else if (EDGE_FILL_CALL.equals(callSite)) {
                                            anchors.merge("h.edgefill", 1, Integer::sum);
                                        } else if (HINTS_QUALITY_CALL.equals(callSite)) {
                                            anchors.merge("i.a", 1, Integer::sum);
                                        } else if (HINTS_SPEED_CALL.equals(callSite)) {
                                            anchors.merge("i.b", 1, Integer::sum);
                                        } else if (HINTS_MASK_CALL.equals(callSite)) {
                                            anchors.merge("i.c", 1, Integer::sum);
                                        } else if (DRAW_IMAGE_CALL.equals(callSite)) {
                                            anchors.merge("drawImage", 1, Integer::sum);
                                        } else if (ARRAYS_FILL_CALL.equals(callSite)) {
                                            anchors.merge("arraysFill", 1, Integer::sum);
                                        } else if (RASTER_INT_CALL.equals(callSite)) {
                                            anchors.merge("f.c", 1, Integer::sum);
                                        } else if (RASTER_BYTE_CALL.equals(callSite)) {
                                            anchors.merge("f.f", 1, Integer::sum);
                                        } else if (RASTER_COPY_CALL.equals(callSite)
                                                || RASTER_FILL_CALL.equals(callSite)) {
                                            if (desc.equals(RASTER_COPY_DESC)) {
                                                anchors.merge("f.copy", 1, Integer::sum);
                                            } else if (desc.equals(RASTER_FILL_DESC)) {
                                                anchors.merge("f.fill", 1, Integer::sum);
                                            }
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return anchors;
    }

    private static boolean shapeOk(final Map<String, Integer> a) {
        return a.getOrDefault("method", 0) == 1
                && a.getOrDefault("pool.get", 0) == 4
                && a.getOrDefault("pool.release", 0) == 8
                && a.getOrDefault("h.edgefill", 0) == 1
                && a.getOrDefault("f.copy", 0) == 1
                && a.getOrDefault("f.fill", 0) == 1
                && a.getOrDefault("f.c", 0) == 2
                && a.getOrDefault("f.f", 0) == 3
                && a.getOrDefault("i.a", 0) == 1
                && a.getOrDefault("i.b", 0) == 1
                && a.getOrDefault("i.c", 0) == 1
                && a.getOrDefault("drawImage", 0) == 3
                && a.getOrDefault("arraysFill", 0) == 2;
    }

    private static byte[] rewrite(final byte[] original, final String ownerInternalName) {
        final ClassWriter writer = new ClassWriter(new ClassReader(original), ClassWriter.COMPUTE_MAXS);
        new ClassReader(original)
                .accept(
                        new ClassVisitor(Opcodes.ASM9, writer) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                final MethodVisitor delegate =
                                        super.visitMethod(access, name, descriptor, signature, exceptions);
                                if (!METHOD_NAME.equals(name)
                                        || !METHOD_DESC.equals(descriptor)
                                        || (access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                                    return delegate;
                                }
                                // Swallow the entire original body (instructions, frames, try/catch,
                                // locals); emit only the delegate call. Forward visitMaxs/visitEnd
                                // so the writer finalizes the method correctly.
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitCode() {
                                        delegate.visitCode();
                                        delegate.visitLdcInsn(Type.getObjectType(ownerInternalName));
                                        delegate.visitVarInsn(Opcodes.ALOAD, 1);
                                        delegate.visitVarInsn(Opcodes.ALOAD, 2);
                                        delegate.visitVarInsn(Opcodes.ALOAD, 3);
                                        delegate.visitVarInsn(Opcodes.ILOAD, 4);
                                        delegate.visitVarInsn(Opcodes.ILOAD, 5);
                                        delegate.visitMethodInsn(
                                                Opcodes.INVOKESTATIC, DELEGATE, DELEGATE_METHOD, DELEGATE_DESC, false);
                                        delegate.visitInsn(Opcodes.RETURN);
                                    }

                                    @Override
                                    public void visitMaxs(final int maxStack, final int maxLocals) {
                                        delegate.visitMaxs(maxStack, maxLocals);
                                    }

                                    @Override
                                    public void visitEnd() {
                                        delegate.visitEnd();
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG);
        return writer.toByteArray();
    }
}
