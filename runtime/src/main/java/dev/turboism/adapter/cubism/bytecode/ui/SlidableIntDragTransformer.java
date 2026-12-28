package dev.turboism.adapter.cubism.bytecode.ui;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.adapter.cubism.optimization.TargetedClassFileTransformer;
import dev.turboism.mapping.verification.BytecodeContractTable;
import java.security.ProtectionDomain;
import java.util.Objects;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Repairs {@code CSlidableInt} drag truncation and live preview repainting in Cubism's slidable
 * number-field {@code MouseMotionListener}.
 *
 * <p>Cubism accumulates drag ticks until {@code mouseSpeed} events arrive, divides the pixel delta
 * by {@code mouseSpeed}, truncates the result to an integer in {@code CSlidableInt}, and then
 * unconditionally resets the drag baseline. When {@code mouseSpeed > 1} (such as Warp Deformer
 * division fields using {@code mouseSpeed = 13}), smooth drags accumulate fewer than 13 pixels per
 * batch, truncate to {@code 0}, and discard the motion. This transformer keeps the drag counter
 * armed and preserves the baseline whenever an integer slidable field truncates to {@code 0}, and
 * repaints the label immediately after a real integer step so heavy models still preview live.</p>
 */
public final class SlidableIntDragTransformer implements TargetedClassFileTransformer {

    private static final BytecodeContractTable.BytecodeContract CONTRACT =
            BytecodeContractTable.load("slidable-int-drag");

    private static final String TABLE = "palette-host";
    static final String BASE_FIELD_OWNER = TargetClassTable.baselineValue(TABLE, "slidableBaseFieldOwner");

    static final String BASE_FIELD_DESCRIPTOR = "L" + BASE_FIELD_OWNER + ";";
    static final String LISTENER_FIELD_NAME = TargetClassTable.baselineValue(TABLE, "slidableListenerFieldName");
    private static final String LISTENER_OWNER_BASELINE = TargetClassTable.uniqueValue(TABLE, "slidableListenerOwner");
    private static final String LISTENER_OWNER_LEGACY =
            TargetClassTable.uniqueValue(TABLE, "slidableLegacyListenerOwner");
    static final String MOUSE_DRAGGED_METHOD = "mouseDragged";
    static final String MOUSE_DRAGGED_DESCRIPTOR = "(Ljava/awt/event/MouseEvent;)V";
    static final String ADJUST_DELTA_METHOD = TargetClassTable.baselineValue(TABLE, "slidableAdjustDeltaMethod");
    static final String ADJUST_DELTA_DESCRIPTOR = "(F)F";
    static final String FIRE_CHANGE_METHOD = TargetClassTable.baselineValue(TABLE, "slidableFireChangeMethod");
    static final String FIRE_CHANGE_DESCRIPTOR = "(FZZ)V";
    static final String GET_MOUSE_SPEED_METHOD = TargetClassTable.baselineValue(TABLE, "slidableGetMouseSpeedMethod");
    static final String GET_MOUSE_SPEED_DESCRIPTOR = "()I";
    static final String SET_DRAG_COUNT_METHOD = TargetClassTable.baselineValue(TABLE, "slidableSetDragCountMethod");
    static final String SET_DRAG_COUNT_DESCRIPTOR = "(I)V";
    static final String GET_LABEL_METHOD = TargetClassTable.baselineValue(TABLE, "slidableGetLabelMethod");
    static final String GET_LABEL_DESCRIPTOR = "()Ljavax/swing/JLabel;";

    private static final String JLABEL_OWNER = "javax/swing/JLabel";
    private static final String IS_SHOWING_METHOD = "isShowing";
    private static final String IS_SHOWING_DESCRIPTOR = "()Z";
    private static final String GET_VISIBLE_RECT_METHOD = "getVisibleRect";
    private static final String GET_VISIBLE_RECT_DESCRIPTOR = "()Ljava/awt/Rectangle;";
    private static final String PAINT_IMMEDIATELY_METHOD = "paintImmediately";
    private static final String PAINT_IMMEDIATELY_DESCRIPTOR = "(Ljava/awt/Rectangle;)V";
    private static final int THIS_SLOT = 0;
    private static final int EXPECTED_SITE_COUNT = 1;

    private final String listenerOwner;
    private final String intFieldOwner;
    private final ClassLoader loader;
    private volatile int guardSites;
    private volatile int repaintSites;
    private volatile String failure;

    /**
     * Creates a transformer targeting the resolved slidable drag listener and integer field base.
     *
     * @param listenerOwner internal name of the host {@code MouseMotionListener} class
     * @param intFieldOwner internal name of the integer slidable field base class
     * @param loader admitted host class loader
     */
    public SlidableIntDragTransformer(
            final String listenerOwner, final String intFieldOwner, final ClassLoader loader) {
        this.listenerOwner = Objects.requireNonNull(listenerOwner, "listenerOwner");
        this.intFieldOwner = Objects.requireNonNull(intFieldOwner, "intFieldOwner");
        this.loader = Objects.requireNonNull(loader, "loader");
    }

    @Override
    public Set<String> targetInternalNames() {
        return Set.of(listenerOwner);
    }

    /**
     * Returns the number of sub-integer truncation guard sites injected.
     *
     * @return the guard sites
     */
    public int guardSites() {
        return guardSites;
    }

    /**
     * Returns the number of live label repaint sites injected.
     *
     * @return the repaint sites
     */
    public int repaintSites() {
        return repaintSites;
    }

    /**
     * Returns the latest fail-closed rejection reason, or {@code null}.
     *
     * @return the failure
     */
    public String failure() {
        return failure;
    }

    @Override
    public byte[] transform(
            final Module module,
            final ClassLoader actualLoader,
            final String className,
            final Class<?> classBeingRedefined,
            final ProtectionDomain protectionDomain,
            final byte[] classfileBuffer) {
        if (actualLoader != loader || classfileBuffer == null || !listenerOwner.equals(className)) {
            return null;
        }
        if (!LISTENER_OWNER_LEGACY.equals(listenerOwner) && !LISTENER_OWNER_BASELINE.equals(listenerOwner)) {
            failure = "Unsupported slidable listener owner: " + listenerOwner;
            return null;
        }
        try {
            final ClassReader reader = AdapterBytecode.newClassReader(classfileBuffer);
            final ClassWriter writer = AdapterBytecode.newFrameWriter(reader, loader);
            final int[] localGuardSites = {0};
            final int[] localRepaintSites = {0};
            reader.accept(
                    new ClassVisitor(Opcodes.ASM9, writer) {
                        @Override
                        public MethodVisitor visitMethod(
                                final int access,
                                final String name,
                                final String descriptor,
                                final String signature,
                                final String[] exceptions) {
                            final MethodVisitor downstream =
                                    super.visitMethod(access, name, descriptor, signature, exceptions);
                            if (!MOUSE_DRAGGED_METHOD.equals(name) || !MOUSE_DRAGGED_DESCRIPTOR.equals(descriptor)) {
                                return downstream;
                            }
                            return new MouseDraggedVisitor(downstream, localGuardSites, localRepaintSites);
                        }
                    },
                    ClassReader.EXPAND_FRAMES);
            if (localGuardSites[0] != EXPECTED_SITE_COUNT || localRepaintSites[0] != EXPECTED_SITE_COUNT) {
                failure = "SlidableInt drag anchor mismatch: guardSites=" + localGuardSites[0] + ", repaintSites="
                        + localRepaintSites[0];
                return null;
            }
            guardSites = localGuardSites[0];
            repaintSites = localRepaintSites[0];
            failure = null;
            return writer.toByteArray();
        } catch (final Exception | LinkageError rejected) {
            failure = rejected.toString();
            return null;
        }
    }

    private final class MouseDraggedVisitor extends MethodVisitor {

        private final int[] localGuardSites;
        private final int[] localRepaintSites;
        private boolean expectAdjustedStore;

        MouseDraggedVisitor(
                final MethodVisitor downstream, final int[] localGuardSites, final int[] localRepaintSites) {
            super(Opcodes.ASM9, downstream);
            this.localGuardSites = localGuardSites;
            this.localRepaintSites = localRepaintSites;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            expectAdjustedStore = false;
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && BASE_FIELD_OWNER.equals(owner)
                    && ADJUST_DELTA_METHOD.equals(name)
                    && ADJUST_DELTA_DESCRIPTOR.equals(descriptor)) {
                expectAdjustedStore = true;
                return;
            }
            if (opcode == Opcodes.INVOKEVIRTUAL
                    && BASE_FIELD_OWNER.equals(owner)
                    && FIRE_CHANGE_METHOD.equals(name)
                    && FIRE_CHANGE_DESCRIPTOR.equals(descriptor)) {
                emitLiveLabelRepaint();
                localRepaintSites[0]++;
            }
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            super.visitVarInsn(opcode, varIndex);
            if (expectAdjustedStore && opcode == Opcodes.FSTORE) {
                expectAdjustedStore = false;
                emitSubIntegerGuard(varIndex);
                localGuardSites[0]++;
                return;
            }
            expectAdjustedStore = false;
        }

        @Override
        public void visitInsn(final int opcode) {
            expectAdjustedStore = false;
            super.visitInsn(opcode);
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            expectAdjustedStore = false;
            super.visitFieldInsn(opcode, owner, name, descriptor);
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            expectAdjustedStore = false;
            super.visitJumpInsn(opcode, label);
        }

        private void emitGetListenerBaseField() {
            if (LISTENER_OWNER_LEGACY.equals(listenerOwner)) {
                super.visitFieldInsn(
                        Opcodes.GETFIELD, LISTENER_OWNER_LEGACY, LISTENER_FIELD_NAME, BASE_FIELD_DESCRIPTOR);
            } else if (LISTENER_OWNER_BASELINE.equals(listenerOwner)) {
                super.visitFieldInsn(
                        Opcodes.GETFIELD, LISTENER_OWNER_BASELINE, LISTENER_FIELD_NAME, BASE_FIELD_DESCRIPTOR);
            } else {
                throw new IllegalStateException("Unsupported slidable listener owner: " + listenerOwner);
            }
        }

        private void emitSubIntegerGuard(final int adjustedSlot) {
            final Label continueDrag = new Label();
            super.visitVarInsn(Opcodes.FLOAD, adjustedSlot);
            super.visitInsn(Opcodes.F2I);
            super.visitJumpInsn(Opcodes.IFNE, continueDrag);
            super.visitVarInsn(Opcodes.ALOAD, THIS_SLOT);
            emitGetListenerBaseField();
            super.visitTypeInsn(Opcodes.INSTANCEOF, intFieldOwner);
            super.visitJumpInsn(Opcodes.IFEQ, continueDrag);
            // Keep the drag counter armed so the next pixel event that reaches +/-1 steps immediately.
            super.visitVarInsn(Opcodes.ALOAD, THIS_SLOT);
            emitGetListenerBaseField();
            super.visitInsn(Opcodes.DUP);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, BASE_FIELD_OWNER, GET_MOUSE_SPEED_METHOD, GET_MOUSE_SPEED_DESCRIPTOR, false);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, BASE_FIELD_OWNER, SET_DRAG_COUNT_METHOD, SET_DRAG_COUNT_DESCRIPTOR, false);
            super.visitInsn(Opcodes.RETURN);
            super.visitLabel(continueDrag);
        }

        private void emitLiveLabelRepaint() {
            final Label skipRepaint = new Label();
            final Label popLabel = new Label();
            super.visitVarInsn(Opcodes.ALOAD, THIS_SLOT);
            emitGetListenerBaseField();
            super.visitTypeInsn(Opcodes.INSTANCEOF, intFieldOwner);
            super.visitJumpInsn(Opcodes.IFEQ, skipRepaint);
            super.visitVarInsn(Opcodes.ALOAD, THIS_SLOT);
            emitGetListenerBaseField();
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, BASE_FIELD_OWNER, GET_LABEL_METHOD, GET_LABEL_DESCRIPTOR, false);
            super.visitInsn(Opcodes.DUP);
            super.visitJumpInsn(Opcodes.IFNULL, popLabel);
            super.visitInsn(Opcodes.DUP);
            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, JLABEL_OWNER, IS_SHOWING_METHOD, IS_SHOWING_DESCRIPTOR, false);
            super.visitJumpInsn(Opcodes.IFEQ, popLabel);
            super.visitInsn(Opcodes.DUP);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, JLABEL_OWNER, GET_VISIBLE_RECT_METHOD, GET_VISIBLE_RECT_DESCRIPTOR, false);
            super.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, JLABEL_OWNER, PAINT_IMMEDIATELY_METHOD, PAINT_IMMEDIATELY_DESCRIPTOR, false);
            super.visitJumpInsn(Opcodes.GOTO, skipRepaint);
            super.visitLabel(popLabel);
            super.visitInsn(Opcodes.POP);
            super.visitLabel(skipRepaint);
        }
    }
}
