package dev.turboism.adapter.cubism.deformer;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.sdk.appearance.DeformerPart;
import java.awt.Color;
import java.security.ProtectionDomain;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class DeformerColorTransformer implements TargetedClassFileTransformer {
    private static final String TABLE = "deformer-color";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(TABLE);
    private static final String WARP = TargetClassTable.baselineValue(TABLE, "warpOwner");
    private static final String NORMAL = TargetClassTable.baselineValue(TABLE, "normalOwner");
    private static final String BONE = TargetClassTable.baselineValue(TABLE, "boneOwner");
    static final Set<String> OWNERS = Set.of(WARP, NORMAL, BONE);
    private static final String COLOR = TargetClassTable.baselineValue(TABLE, "colorOwner");
    private static final String COLOR_TYPE = TargetClassTable.baselineValue(TABLE, "colorType");
    private static final String INIT = "<init>";
    private static final String RGBA = TargetClassTable.baselineValue(TABLE, "rgbaDesc");
    private static final String PREMULTIPLY = TargetClassTable.baselineValue(TABLE, "premultiplyMethod");
    private static final String BONE_COLOR = TargetClassTable.baselineValue(TABLE, "boneColorMethod");
    private static final int WARP_COLOR_SLOT = 4;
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
    private static final String BEZIER_POINT = TargetClassTable.baselineValue(TABLE, "bezierPointDesc");
    private static final String BEZIER_LINE = TargetClassTable.baselineValue(TABLE, "bezierLineDesc");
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

    private enum HookKind {
        WARP_MAJOR_LINES,
        WARP_DETAIL_LINES,
        WARP_NORMAL_POINT,
        WARP_CORNER_TRIANGLE,
        WARP_SELECTED_POINT,
        WARP_BEZIER,
        WARP_BEZIER_CTRL,
        NORMAL_UPDATE,
        BONE_UPDATE
    }

    private record MethodKey(String owner, String method, String descriptor) {}

    private static final Map<String, HookKind> ENTRY_KINDS = Map.of(
            "warpMajorLines", HookKind.WARP_MAJOR_LINES,
            "warpDetailLines", HookKind.WARP_DETAIL_LINES,
            "warpNormalPoint", HookKind.WARP_NORMAL_POINT,
            "warpCornerTriangle", HookKind.WARP_CORNER_TRIANGLE,
            "warpSelectedPoint", HookKind.WARP_SELECTED_POINT,
            "warpBezier", HookKind.WARP_BEZIER,
            "warpBezierCtrl", HookKind.WARP_BEZIER_CTRL,
            "normalUpdate", HookKind.NORMAL_UPDATE,
            "boneUpdate", HookKind.BONE_UPDATE);

    private static final Map<MethodKey, HookKind> TARGET_METHODS = buildTargetMethods();

    private static Map<MethodKey, HookKind> buildTargetMethods() {
        final Map<MethodKey, HookKind> targets = new HashMap<>();
        for (final String version : TargetClassTable.load(TABLE).keySet()) {
            for (final Map.Entry<String, HookKind> entry : ENTRY_KINDS.entrySet()) {
                final BytecodeContractTable.MethodContract contract = CONTRACT.method(entry.getKey());
                if (contract.supportsVersion(version)) {
                    final BytecodeContractTable.MethodContract resolved = contract.forVersion(version);
                    targets.put(
                            new MethodKey(resolved.owner(), resolved.method(), resolved.descriptor()),
                            entry.getValue());
                }
            }
        }
        return Map.copyOf(targets);
    }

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
                        final HookKind hookKind = TARGET_METHODS.get(new MethodKey(owner, name, desc));
                        if (hookKind == null) {
                            return delegate;
                        }
                        return new PaintVisitor(delegate, classVersion, owner, hookKind, palette);
                    }
                },
                ClassReader.EXPAND_FRAMES);
        return writer.toByteArray();
    }

    private final class PaintVisitor extends MethodVisitor {
        private final int classVersion;
        private final String owner;
        private final HookKind hookKind;
        private final Map<DeformerPart, Integer> palette;
        private DeformerPart entity;

        PaintVisitor(
                MethodVisitor delegate,
                int classVersion,
                String owner,
                HookKind hookKind,
                Map<DeformerPart, Integer> palette) {
            super(Opcodes.ASM9, delegate);
            this.classVersion = classVersion;
            this.owner = owner;
            this.hookKind = hookKind;
            this.palette = palette;
        }

        @Override
        public void visitCode() {
            super.visitCode();
            if (hookKind == HookKind.WARP_MAJOR_LINES) {
                replaceWarpColor(DeformerPart.EDGE);
            } else if (hookKind == HookKind.WARP_DETAIL_LINES) {
                replaceWarpColor(DeformerPart.DETAIL);
            } else if (hookKind == HookKind.WARP_NORMAL_POINT) {
                replaceWarpColor(DeformerPart.POINT);
            } else if (hookKind == HookKind.WARP_SELECTED_POINT && palette.containsKey(DeformerPart.SELECTED)) {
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
            if (hookKind == HookKind.WARP_BEZIER || hookKind == HookKind.WARP_BEZIER_CTRL) {
                if (BEZIER_POINT.equals(desc)) {
                    replaceBezier(hookKind == HookKind.WARP_BEZIER ? DeformerPart.ANCHOR : DeformerPart.TIP, false);
                } else if (BEZIER_LINE.equals(desc)) {
                    replaceBezier(DeformerPart.ARM, true);
                }
            }
            super.visitMethodInsn(opcode, target, name, desc, itf);
            if (!desc.endsWith(COLOR_TYPE)) return;
            if (COLOR.equals(target) && PREMULTIPLY.equals(name)) {
                if (hookKind == HookKind.WARP_CORNER_TRIANGLE) replace(DeformerPart.CORNER);
                else if (hookKind == HookKind.NORMAL_UPDATE) replace(entity);
            } else if (hookKind == HookKind.BONE_UPDATE && owner.equals(target) && BONE_COLOR.equals(name)) {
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
