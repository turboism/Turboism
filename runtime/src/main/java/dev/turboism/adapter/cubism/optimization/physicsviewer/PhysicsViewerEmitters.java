package dev.turboism.adapter.cubism.optimization.physicsviewer;

import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Emits the two reviewed physics-viewer rewrites.
 *
 * <p>The render-rate cap inserts a {@code Math.min} directly below the frames-per-second argument of
 * the OpenGL panel setter, so the host keeps its own value everywhere else. The cap arrives from the
 * bridge as a live {@link java.util.function.IntSupplier}, which reports
 * {@link Integer#MAX_VALUE} while the hook is inactive so the minimum becomes the identity, and an
 * absent slot reads the same identity. A live supplier, rather than a published value, keeps the
 * cap and the rollback consistent for a class that is already woven.</p>
 *
 * <p>The attribute-panel gate replaces the unconditional value assignment and trailing repaint with
 * a change-detecting loop that reaches the same end state. The loop assigns a row value only when the
 * incoming value differs from the value the row already displays, calls the host sync hook only when
 * it assigned something, and repaints the pane only then. The original body stays intact as the
 * fallback for every input the fast path does not own.</p>
 */
final class PhysicsViewerEmitters {

    private static final String CONTRACT_ID = "physics-viewer";

    static {
        BytecodeContractTable.load(CONTRACT_ID);
    }

    private static final String MATH_OWNER = "java/lang/Math";
    private static final String MATH_MIN_METHOD = "min";
    private static final String MATH_MIN_DESCRIPTOR = "(II)I";
    private static final String INT_SUPPLIER_OWNER = "java/util/function/IntSupplier";
    private static final String INT_SUPPLIER_GET_METHOD = "getAsInt";
    private static final String INT_SUPPLIER_DESCRIPTOR = "()I";
    private static final String LIST_OWNER = "java/util/List";
    private static final String LIST_ITERATOR_METHOD = "iterator";
    private static final String LIST_ITERATOR_DESCRIPTOR = "()Ljava/util/Iterator;";
    private static final String ITERATOR_OWNER = "java/util/Iterator";
    private static final String ITERATOR_NEXT_METHOD = "next";
    private static final String ITERATOR_NEXT_DESCRIPTOR = "()Ljava/lang/Object;";
    private static final String ITERATOR_HAS_NEXT_METHOD = "hasNext";
    private static final String ITERATOR_HAS_NEXT_DESCRIPTOR = "()Z";
    private static final String MAP_OWNER = "java/util/Map";
    private static final String MAP_IS_EMPTY_METHOD = "isEmpty";
    private static final String MAP_IS_EMPTY_DESCRIPTOR = "()Z";
    private static final String MAP_CONTAINS_KEY_METHOD = "containsKey";
    private static final String MAP_CONTAINS_KEY_DESCRIPTOR = "(Ljava/lang/Object;)Z";
    private static final String MAP_GET_METHOD = "get";
    private static final String MAP_GET_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String FLOAT_OWNER = "java/lang/Float";
    private static final String FLOAT_VALUE_METHOD = "floatValue";
    private static final String FLOAT_VALUE_DESCRIPTOR = "()F";

    /** First appended local: the reviewed row list. */
    private static final int LOCAL_ROWS = 0;

    /** Second appended local: the list iterator. */
    private static final int LOCAL_ITERATOR = 1;

    /** Third appended local: the visited row widget. */
    private static final int LOCAL_ROW = 2;

    /** Fourth appended local: the visited row parameter identity. */
    private static final int LOCAL_ID = 3;

    /** Fifth appended local: the incoming parameter value. */
    private static final int LOCAL_VALUE = 4;

    /** Sixth appended local: the change flag the trailing repaint consults. */
    private static final int LOCAL_CHANGED = 5;

    /** Number of local slots the attribute-panel fast path appends to the reviewed method. */
    static final int APPENDED_LOCALS = 6;

    /** Parameter slot of the applied value map. */
    private static final int PARAMETER_MAP_SLOT = 1;

    private PhysicsViewerEmitters() {}

    /**
     * Inserts the effective render-rate cap below the frames-per-second argument of the panel setter.
     *
     * <p>Emitted at a call site whose operand stack already holds the panel and its rate, so the
     * minimum replaces the rate and leaves the call shape unchanged.</p>
     *
     * @param visitor method visitor positioned immediately before the panel setter call
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     */
    static void emitGlFpsCap(final MethodVisitor visitor, final int classVersion) {
        final Label missingSlot = new Label();
        final Label capReady = new Label();
        SlotBridgeEmitter.emitGetSlot(visitor, classVersion, PhysicsViewerBridge.GL_FPS_CAP_PROPERTY);
        visitor.visitInsn(Opcodes.DUP);
        visitor.visitJumpInsn(Opcodes.IFNULL, missingSlot);
        visitor.visitTypeInsn(Opcodes.CHECKCAST, INT_SUPPLIER_OWNER);
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, INT_SUPPLIER_OWNER, INT_SUPPLIER_GET_METHOD, INT_SUPPLIER_DESCRIPTOR, true);
        visitor.visitJumpInsn(Opcodes.GOTO, capReady);
        visitor.visitLabel(missingSlot);
        visitor.visitInsn(Opcodes.POP);
        pushInt(visitor, Integer.MAX_VALUE);
        visitor.visitLabel(capReady);
        visitor.visitMethodInsn(Opcodes.INVOKESTATIC, MATH_OWNER, MATH_MIN_METHOD, MATH_MIN_DESCRIPTOR, false);
    }

    /**
     * Emits the attribute-panel change-detecting value loop and its trailing repaint gate.
     *
     * <p>The fast path returns before the host body runs. Every input it does not own — an absent
     * gate, a null map, a null row list — jumps to {@code fallback}, where the original body keeps
     * the host behaviour including its own null handling.</p>
     *
     * @param visitor method visitor of the reviewed attribute-panel value method
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param target reviewed physics-viewer contract
     * @param localBase first appended local slot, past every local the host body uses
     * @param fallback label placed at the original body
     */
    static void emitParameterMapFastPath(
            final MethodVisitor visitor,
            final int classVersion,
            final PhysicsViewerTarget target,
            final int localBase,
            final Label fallback) {
        final int rowsSlot = localBase + LOCAL_ROWS;
        final int iteratorSlot = localBase + LOCAL_ITERATOR;
        final int rowSlot = localBase + LOCAL_ROW;
        final int idSlot = localBase + LOCAL_ID;
        final int valueSlot = localBase + LOCAL_VALUE;
        final int changedSlot = localBase + LOCAL_CHANGED;

        emitActiveGate(visitor, classVersion, fallback);

        visitor.visitVarInsn(Opcodes.ALOAD, PARAMETER_MAP_SLOT);
        visitor.visitJumpInsn(Opcodes.IFNULL, fallback);

        final Label mapNotEmpty = new Label();
        visitor.visitVarInsn(Opcodes.ALOAD, PARAMETER_MAP_SLOT);
        visitor.visitMethodInsn(Opcodes.INVOKEINTERFACE, MAP_OWNER, MAP_IS_EMPTY_METHOD, MAP_IS_EMPTY_DESCRIPTOR, true);
        visitor.visitJumpInsn(Opcodes.IFEQ, mapNotEmpty);
        visitor.visitInsn(Opcodes.RETURN);
        visitor.visitLabel(mapNotEmpty);

        visitor.visitVarInsn(Opcodes.ALOAD, 0);
        visitor.visitFieldInsn(
                Opcodes.GETFIELD,
                target.attributePanelOwner(),
                target.parameterRowsField(),
                PhysicsViewerTarget.PARAMETER_ROWS_DESCRIPTOR);
        visitor.visitInsn(Opcodes.DUP);
        final Label rowsPresent = new Label();
        visitor.visitJumpInsn(Opcodes.IFNONNULL, rowsPresent);
        visitor.visitInsn(Opcodes.POP);
        visitor.visitJumpInsn(Opcodes.GOTO, fallback);
        visitor.visitLabel(rowsPresent);
        visitor.visitVarInsn(Opcodes.ASTORE, rowsSlot);

        pushInt(visitor, 0);
        visitor.visitVarInsn(Opcodes.ISTORE, changedSlot);

        visitor.visitVarInsn(Opcodes.ALOAD, rowsSlot);
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_ITERATOR_METHOD, LIST_ITERATOR_DESCRIPTOR, true);
        visitor.visitVarInsn(Opcodes.ASTORE, iteratorSlot);

        final Label loop = new Label();
        final Label afterLoop = new Label();
        final Label valuePresent = new Label();
        final Label done = new Label();
        visitor.visitLabel(loop);
        visitor.visitVarInsn(Opcodes.ALOAD, iteratorSlot);
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, ITERATOR_OWNER, ITERATOR_HAS_NEXT_METHOD, ITERATOR_HAS_NEXT_DESCRIPTOR, true);
        visitor.visitJumpInsn(Opcodes.IFEQ, afterLoop);

        visitor.visitVarInsn(Opcodes.ALOAD, iteratorSlot);
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, ITERATOR_OWNER, ITERATOR_NEXT_METHOD, ITERATOR_NEXT_DESCRIPTOR, true);
        visitor.visitTypeInsn(Opcodes.CHECKCAST, target.parameterRowOwner());
        visitor.visitVarInsn(Opcodes.ASTORE, rowSlot);

        visitor.visitVarInsn(Opcodes.ALOAD, rowSlot);
        visitor.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                target.parameterRowOwner(),
                target.rowIdMethod(),
                PhysicsViewerTarget.ROW_ID_DESCRIPTOR,
                false);
        visitor.visitVarInsn(Opcodes.ASTORE, idSlot);

        visitor.visitVarInsn(Opcodes.ALOAD, PARAMETER_MAP_SLOT);
        visitor.visitVarInsn(Opcodes.ALOAD, idSlot);
        visitor.visitMethodInsn(
                Opcodes.INVOKEINTERFACE, MAP_OWNER, MAP_CONTAINS_KEY_METHOD, MAP_CONTAINS_KEY_DESCRIPTOR, true);
        visitor.visitJumpInsn(Opcodes.IFEQ, loop);

        visitor.visitVarInsn(Opcodes.ALOAD, PARAMETER_MAP_SLOT);
        visitor.visitVarInsn(Opcodes.ALOAD, idSlot);
        visitor.visitMethodInsn(Opcodes.INVOKEINTERFACE, MAP_OWNER, MAP_GET_METHOD, MAP_GET_DESCRIPTOR, true);
        visitor.visitTypeInsn(Opcodes.CHECKCAST, FLOAT_OWNER);
        visitor.visitInsn(Opcodes.DUP);
        visitor.visitJumpInsn(Opcodes.IFNONNULL, valuePresent);
        visitor.visitInsn(Opcodes.POP);
        visitor.visitJumpInsn(Opcodes.GOTO, loop);
        visitor.visitLabel(valuePresent);
        visitor.visitVarInsn(Opcodes.ASTORE, valueSlot);

        visitor.visitVarInsn(Opcodes.ALOAD, valueSlot);
        visitor.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FLOAT_OWNER, FLOAT_VALUE_METHOD, FLOAT_VALUE_DESCRIPTOR, false);
        visitor.visitVarInsn(Opcodes.ALOAD, rowSlot);
        visitor.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                target.parameterRowOwner(),
                target.rowValueGetter(),
                PhysicsViewerTarget.ROW_VALUE_DESCRIPTOR,
                false);
        visitor.visitInsn(Opcodes.FCMPG);
        visitor.visitJumpInsn(Opcodes.IFEQ, loop);

        visitor.visitVarInsn(Opcodes.ALOAD, rowSlot);
        visitor.visitVarInsn(Opcodes.ALOAD, valueSlot);
        visitor.visitMethodInsn(Opcodes.INVOKEVIRTUAL, FLOAT_OWNER, FLOAT_VALUE_METHOD, FLOAT_VALUE_DESCRIPTOR, false);
        visitor.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                target.parameterRowOwner(),
                target.rowValueSetter(),
                PhysicsViewerTarget.ROW_VALUE_SETTER_DESCRIPTOR,
                false);
        pushInt(visitor, 1);
        visitor.visitVarInsn(Opcodes.ISTORE, changedSlot);
        visitor.visitJumpInsn(Opcodes.GOTO, loop);

        visitor.visitLabel(afterLoop);
        visitor.visitVarInsn(Opcodes.ILOAD, changedSlot);
        visitor.visitJumpInsn(Opcodes.IFEQ, done);
        visitor.visitVarInsn(Opcodes.ALOAD, 0);
        visitor.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                target.attributePanelOwner(),
                target.parameterSyncMethod(),
                PhysicsViewerTarget.PARAMETER_SYNC_DESCRIPTOR,
                false);
        visitor.visitVarInsn(Opcodes.ALOAD, 0);
        visitor.visitFieldInsn(
                Opcodes.GETFIELD,
                target.attributePanelOwner(),
                target.borderPaneField(),
                PhysicsViewerTarget.BORDER_PANE_DESCRIPTOR);
        visitor.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                PhysicsViewerTarget.BORDER_PANE_OWNER,
                PhysicsViewerTarget.REPAINT_METHOD,
                PhysicsViewerTarget.REPAINT_DESCRIPTOR,
                false);
        visitor.visitLabel(done);
        visitor.visitInsn(Opcodes.RETURN);
    }

    /**
     * Emits the bridge activation consult, jumping to {@code fallback} while the gate is unavailable or
     * inactive.
     *
     * @param visitor method visitor receiving the emitted instructions
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param fallback label placed at the original body
     */
    static void emitActiveGate(final MethodVisitor visitor, final int classVersion, final Label fallback) {
        final Label missingSlot = new Label();
        final Label active = new Label();
        SlotBridgeEmitter.emitPredicateConsult(visitor, classVersion, PhysicsViewerBridge.ACTIVE_PROPERTY, missingSlot);
        visitor.visitVarInsn(Opcodes.ALOAD, 0);
        SlotBridgeEmitter.emitTest(visitor);
        visitor.visitJumpInsn(Opcodes.IFNE, active);
        visitor.visitJumpInsn(Opcodes.GOTO, fallback);
        visitor.visitLabel(missingSlot);
        visitor.visitInsn(Opcodes.POP);
        visitor.visitJumpInsn(Opcodes.GOTO, fallback);
        visitor.visitLabel(active);
    }

    private static void pushInt(final MethodVisitor visitor, final int value) {
        if (value >= -1 && value <= 5) {
            visitor.visitInsn(Opcodes.ICONST_0 + value);
            return;
        }
        if (value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) {
            visitor.visitIntInsn(Opcodes.BIPUSH, value);
            return;
        }
        if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
            visitor.visitIntInsn(Opcodes.SIPUSH, value);
            return;
        }
        visitor.visitLdcInsn(Integer.valueOf(value));
    }
}
