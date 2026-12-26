package dev.turboism.adapter.cubism.deformer;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.sdk.appearance.DeformerPart;
import java.awt.Color;
import java.security.ProtectionDomain;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class DeformerColorTransformer implements TargetedClassFileTransformer {
    private static final String ROOT = "com/live2d/cubism/doc/model/deformer/";
    private static final String WARP = ROOT + "warp/WarpDeformer_Draw";
    private static final String NORMAL = ROOT + "rotation/RotationDeformer_DrawNormal";
    private static final String BONE = ROOT + "rotation/RotationDeformer_DrawBone";
    static final Set<String> OWNERS = Set.of(WARP, NORMAL, BONE);
    private static final String COLOR = "com/live2d/type/CColor";
    private static final String COLOR_TYPE = "L" + COLOR + ";";
    private static final String INIT = "<init>";
    private static final String RGBA = "(FFFF)V";
    private static final String PREMULTIPLY = "toPremultiplied$default";
    private static final String BONE_COLOR = "update_exe$getColor";
    private static final String POINT_METHOD = "drawNormalPoint";
    private static final String POINT_DESCRIPTOR = "(ZZ[F" + COLOR_TYPE + ")V";
    private static final String LINE_DESCRIPTOR = "([FII" + COLOR_TYPE + "Z)V";
    private static final int WARP_COLOR_SLOT = 4;
    private static final String CORNER_METHOD = "drawCornerTriangle";
    private static final String SELECTED_METHOD = "drawSelectedPoint$";
    private static final String SELECTED_DESCRIPTOR = "([FIFFFF)V";
    private static final int RED_SLOT = 2;
    private static final int WEIGHT_SLOT = 5;
    private static final int CHANNEL_COUNT = 4;
    private static final String SLOT = "turboism.canvas.";
    private static final String REFERENCE = "java/util/concurrent/atomic/AtomicReference";
    private static final String GET = "get";
    private static final String READ = "()Ljava/lang/Object;";
    private static final String FLOATS = "[F";
    private static final Set<DeformerPart> STRAIGHT =
            Set.of(DeformerPart.EDGE, DeformerPart.DETAIL, DeformerPart.ANCHOR, DeformerPart.ARM, DeformerPart.TIP);
    private final Map<DeformerPart, AtomicReference<float[]>> slots = new EnumMap<>(DeformerPart.class);
    private static final String BEZIER = "drawBezier";
    private static final String BEZIER_POINT = "(FFF" + COLOR_TYPE + "F)V";
    private static final String VECTOR = "Lcom/live2d/graphics3d/type/GVector2;";
    private static final String BEZIER_LINE = "(" + VECTOR + VECTOR + COLOR_TYPE + "FF)V";
    private static final Map<String, DeformerPart> GRID_LINES =
            Map.of("drawMajorLines", DeformerPart.EDGE, "drawDetailLines", DeformerPart.DETAIL);
    private static final Map<String, DeformerPart> ENTITIES = Map.ofEntries(
            Map.entry("circle", DeformerPart.RING),
            Map.entry("line", DeformerPart.AXIS),
            Map.entry("eCircle", DeformerPart.RING),
            Map.entry("eCenterLine", DeformerPart.AXIS),
            Map.entry("eCrossLineHorizon", DeformerPart.AXIS),
            Map.entry("eCrossLineVertical", DeformerPart.AXIS),
            Map.entry("eSphere", DeformerPart.HANDLE),
            Map.entry("eHandleSphere", DeformerPart.HANDLE),
            Map.entry("eCone", DeformerPart.BONE),
            Map.entry("eConeBottomSphere", DeformerPart.BONE),
            Map.entry("eInnerCone", DeformerPart.BONE),
            Map.entry("eInnerConeBottomSphere", DeformerPart.BONE));

    private final ClassLoader loader;
    volatile Map<DeformerPart, Integer> colors = Map.of();
    final Set<DeformerPart> matched = ConcurrentHashMap.newKeySet();

    DeformerColorTransformer(final ClassLoader loader) {
        this.loader = loader;
    }

    @Override
    public Set<String> targetInternalNames() {
        return OWNERS;
    }

    // Each draw reads one immutable RGBA snapshot. Slider motion does not require class retransformation.
    void publish(Map<DeformerPart, Integer> palette) {
        palette.forEach((part, argb) -> {
            final float[] rgba = new Color(argb, true).getRGBComponents(null);
            if (!STRAIGHT.contains(part)) {
                final int alpha = rgba.length - 1;
                for (int channel = 0; channel < alpha; channel++) rgba[channel] *= rgba[alpha];
            }
            slots.computeIfAbsent(part, key -> {
                        final var reference = new AtomicReference<float[]>();
                        HostSlotRegistry.put(SLOT + key.key(), reference);
                        return reference;
                    })
                    .set(rgba);
        });
        colors = palette;
    }

    void release() {
        slots.forEach((part, reference) -> HostSlotRegistry.remove(SLOT + part.key(), reference));
    }

    @Override
    public byte[] transform(
            final ClassLoader source,
            final String owner,
            final Class<?> type,
            final ProtectionDomain domain,
            final byte[] bytes) {
        final var palette = colors;
        if (source != loader || palette.isEmpty() || owner == null || !OWNERS.contains(owner)) return null;
        final var reader = AdapterBytecode.newClassReader(bytes);
        final var writer = AdapterBytecode.newMaxsWriter(reader);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9, writer) {
                    private int classVersion;

                    @Override
                    public void visit(
                            int version,
                            int access,
                            String name,
                            String signature,
                            String superName,
                            String[] interfaces) {
                        this.classVersion = version;
                        super.visit(version, access, name, signature, superName, interfaces);
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            int access, String name, String desc, String signature, String[] exceptions) {
                        final var delegate = super.visitMethod(access, name, desc, signature, exceptions);
                        return new PaintVisitor(delegate, classVersion, owner, name, desc, palette);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private final class PaintVisitor extends MethodVisitor {
        private final int classVersion;
        private final String owner;
        private final String method;
        private final String descriptor;
        private final Map<DeformerPart, Integer> palette;
        private DeformerPart entity;

        PaintVisitor(
                MethodVisitor delegate,
                int classVersion,
                String owner,
                String method,
                String descriptor,
                Map<DeformerPart, Integer> palette) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.owner = owner;
            this.method = method;
            this.descriptor = descriptor;
            this.palette = palette;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (!WARP.equals(owner)) return;
            if (LINE_DESCRIPTOR.equals(descriptor)) {
                replaceWarpColor(GRID_LINES.get(method));
            } else if (POINT_METHOD.equals(method) && POINT_DESCRIPTOR.equals(descriptor)) {
                replaceWarpColor(DeformerPart.POINT);
            }
            if (method.startsWith(SELECTED_METHOD)
                    && SELECTED_DESCRIPTOR.equals(descriptor)
                    && palette.containsKey(DeformerPart.SELECTED)) {
                matched.add(DeformerPart.SELECTED);
                snapshot(DeformerPart.SELECTED);
                for (int channel = 0; channel < CHANNEL_COUNT; channel++) {
                    readChannel(channel);
                    mv.visitVarInsn(Opcodes.FLOAD, WEIGHT_SLOT);
                    mv.visitInsn(Opcodes.FMUL);
                    mv.visitVarInsn(Opcodes.FSTORE, RED_SLOT + channel);
                }
                mv.visitInsn(Opcodes.POP);
            }
        }

        // The accelerated overlay can return before Cubism sets the material. Both line paths premultiply their input.
        private void replaceWarpColor(DeformerPart part) {
            if (part == null || !palette.containsKey(part)) return;
            emit(part);
            mv.visitVarInsn(Opcodes.ASTORE, WARP_COLOR_SLOT);
        }

        @Override
        public void visitFieldInsn(int opcode, String target, String name, String desc) {
            super.visitFieldInsn(opcode, target, name, desc);
            if (opcode == Opcodes.GETFIELD && owner.equals(target)) entity = ENTITIES.get(name);
        }

        @Override
        public void visitMethodInsn(int opcode, String target, String name, String desc, boolean itf) {
            if (WARP.equals(owner) && method.startsWith(BEZIER)) {
                if (BEZIER_POINT.equals(desc)) {
                    replaceBezier(method.equals(BEZIER) ? DeformerPart.ANCHOR : DeformerPart.TIP, false);
                } else if (BEZIER_LINE.equals(desc)) {
                    replaceBezier(DeformerPart.ARM, true);
                }
            }
            super.visitMethodInsn(opcode, target, name, desc, itf);
            if (!desc.endsWith(COLOR_TYPE)) return;
            if (COLOR.equals(target) && PREMULTIPLY.equals(name)) {
                if (WARP.equals(owner) && CORNER_METHOD.equals(method)) replace(DeformerPart.CORNER);
                else if (NORMAL.equals(owner)) replace(entity);
            } else if (BONE.equals(owner) && owner.equals(target) && BONE_COLOR.equals(name)) {
                replace(entity);
            }
        }

        private void replace(DeformerPart part) {
            if (part == null || !palette.containsKey(part)) return;
            mv.visitInsn(Opcodes.POP);
            emit(part);
        }

        // Cubism expects one size or two line parameters above the straight RGBA color.
        private void replaceBezier(DeformerPart part, boolean line) {
            if (!palette.containsKey(part)) return;
            mv.visitInsn(line ? Opcodes.DUP2_X1 : Opcodes.SWAP);
            if (line) mv.visitInsn(Opcodes.POP2);
            mv.visitInsn(Opcodes.POP);
            emit(part);
            mv.visitInsn(line ? Opcodes.DUP_X2 : Opcodes.SWAP);
            if (line) mv.visitInsn(Opcodes.POP);
        }

        private void snapshot(DeformerPart part) {
            SlotBridgeEmitter.emitGetSlot(mv, classVersion, SLOT + part.key());
            mv.visitTypeInsn(Opcodes.CHECKCAST, REFERENCE);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, REFERENCE, GET, READ, false);
            mv.visitTypeInsn(Opcodes.CHECKCAST, FLOATS);
        }

        private void readChannel(int channel) {
            mv.visitInsn(Opcodes.DUP);
            mv.visitLdcInsn(channel);
            mv.visitInsn(Opcodes.FALOAD);
        }

        private void emit(DeformerPart part) {
            matched.add(part);
            mv.visitTypeInsn(Opcodes.NEW, COLOR);
            mv.visitInsn(Opcodes.DUP);
            snapshot(part);
            for (int channel = 0; channel < CHANNEL_COUNT; channel++) {
                readChannel(channel);
                mv.visitInsn(Opcodes.SWAP);
            }
            mv.visitInsn(Opcodes.POP);
            mv.visitMethodInsn(Opcodes.INVOKESPECIAL, COLOR, INIT, RGBA, false);
        }
    }
}
