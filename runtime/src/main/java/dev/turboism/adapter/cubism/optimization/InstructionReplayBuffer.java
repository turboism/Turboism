package dev.turboism.adapter.cubism.optimization;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

/**
 * Shared internal instruction buffer for pattern-matching ASM {@link MethodVisitor}s that must
 * delay emitting original host bytecode until a rewrite stencil either matches or aborts.
 *
 * <p>Callers record incoming instructions verbatim via the {@code record*Insn} methods and either
 * {@link #clear()} the buffer when a rewrite replaces the matched sequence or replay the buffered
 * instructions unmodified via {@link #replayAll(MethodVisitor)}, {@link #replayAndClear(MethodVisitor)},
 * {@link #replayRange(int, int, MethodVisitor)}, {@link #replayFirst(MethodVisitor)}, or
 * {@link Entry#replay(MethodVisitor)}.
 *
 * <p>Security / contract invariant: {@code recordMethodInsn} and {@code recordFieldInsn} are ONLY
 * permitted for unmodified passthrough of the enclosing {@code MethodVisitor.visitMethodInsn} /
 * {@code visitFieldInsn} arguments. {@code AsmEmissionContractScanner} enforces this statically and
 * rejects any forged or mutated host member operands.
 */
public final class InstructionReplayBuffer {

    /** Immutable recorded ASM visitor event that can be inspected and replayed unmodified. */
    public static final class Entry {

        private enum Kind {
            INSN,
            INT_INSN,
            VAR_INSN,
            TYPE_INSN,
            FIELD_INSN,
            METHOD_INSN,
            INVOKE_DYNAMIC,
            JUMP_INSN,
            LABEL,
            FRAME,
            LDC_INSN,
            IINC_INSN,
            TABLE_SWITCH,
            LOOKUP_SWITCH,
            MULTI_ANEW_ARRAY,
            TRY_CATCH_BLOCK,
            LINE_NUMBER,
            LOCAL_VARIABLE,
            MAXS
        }

        private final Kind kind;
        private final int opcode;
        private final int intArg1;
        private final int intArg2;
        private final int intArg3;
        private final String strArg1;
        private final String strArg2;
        private final String strArg3;
        private final boolean boolArg;
        private final Object objArg;
        private final Label labelArg1;
        private final Label labelArg2;
        private final Label labelArg3;
        private final Object[] objArray1;
        private final Object[] objArray2;
        private final Label[] labelArray;
        private final int[] intArray;

        private Entry(
                final Kind kind,
                final int opcode,
                final int intArg1,
                final int intArg2,
                final String strArg1,
                final String strArg2,
                final String strArg3,
                final boolean boolArg,
                final Object objArg,
                final Label labelArg1,
                final Label labelArg2,
                final Object[] objArray1,
                final Object[] objArray2,
                final Label[] labelArray,
                final int[] intArray) {
            this(
                    kind,
                    opcode,
                    intArg1,
                    intArg2,
                    0,
                    strArg1,
                    strArg2,
                    strArg3,
                    boolArg,
                    objArg,
                    labelArg1,
                    labelArg2,
                    null,
                    objArray1,
                    objArray2,
                    labelArray,
                    intArray);
        }

        private Entry(
                final Kind kind,
                final int opcode,
                final int intArg1,
                final int intArg2,
                final int intArg3,
                final String strArg1,
                final String strArg2,
                final String strArg3,
                final boolean boolArg,
                final Object objArg,
                final Label labelArg1,
                final Label labelArg2,
                final Label labelArg3,
                final Object[] objArray1,
                final Object[] objArray2,
                final Label[] labelArray,
                final int[] intArray) {
            this.kind = kind;
            this.opcode = opcode;
            this.intArg1 = intArg1;
            this.intArg2 = intArg2;
            this.intArg3 = intArg3;
            this.strArg1 = strArg1;
            this.strArg2 = strArg2;
            this.strArg3 = strArg3;
            this.boolArg = boolArg;
            this.objArg = objArg;
            this.labelArg1 = labelArg1;
            this.labelArg2 = labelArg2;
            this.labelArg3 = labelArg3;
            this.objArray1 = objArray1;
            this.objArray2 = objArray2;
            this.labelArray = labelArray;
            this.intArray = intArray;
        }

        /** @return recorded JVM opcode, or {@code -1} for non-instruction events (labels, frames, debug) */
        public int opcode() {
            return opcode;
        }

        /** @return true when this entry represents a real bytecode instruction (opcode >= 0) */
        public boolean isInstruction() {
            return opcode >= 0;
        }

        /** @return true when this entry is a {@code visitVarInsn} instruction */
        public boolean isVarInsn() {
            return kind == Kind.VAR_INSN;
        }

        /** @return true when this entry is a zero-operand {@code visitInsn} instruction */
        public boolean isInsn() {
            return kind == Kind.INSN;
        }

        /** @return true when this entry is a {@code visitTypeInsn} instruction */
        public boolean isTypeInsn() {
            return kind == Kind.TYPE_INSN;
        }

        /** @return true when this entry is a {@code visitMethodInsn} instruction */
        public boolean isMethodInsn() {
            return kind == Kind.METHOD_INSN;
        }

        /** @return true when this entry is a {@code visitFieldInsn} instruction */
        public boolean isFieldInsn() {
            return kind == Kind.FIELD_INSN;
        }

        /** @return true when this entry is a {@code visitLabel} event */
        public boolean isLabel() {
            return kind == Kind.LABEL;
        }

        /** @return true when this entry is a {@code visitFrame} event */
        public boolean isFrame() {
            return kind == Kind.FRAME;
        }

        /** @return primary integer operand (varIndex, int operand, frame stack count, etc.) */
        public int operand() {
            return intArg1;
        }

        /** @return owner internal name (for field/method/type instructions), or {@code null} */
        public String owner() {
            return strArg1;
        }

        /** @return member name (for field/method instructions), or {@code null} */
        public String name() {
            return strArg2;
        }

        /** @return member descriptor (for field/method instructions), or {@code null} */
        public String descriptor() {
            return strArg3;
        }

        /** @return {@code isInterface} flag for {@code visitMethodInsn}, otherwise {@code false} */
        public boolean isInterface() {
            return boolArg;
        }

        /** @return primary label (for label/jump/line-number events), or {@code null} */
        public Label label() {
            return labelArg1;
        }

        /** @return defensive copy of frame local types when {@link #isFrame()}, otherwise {@code null} */
        public Object[] frameLocals() {
            return objArray1 == null ? null : objArray1.clone();
        }

        /** @return frame stack entry count when {@link #isFrame()}, otherwise {@code 0} */
        public int frameStackCount() {
            return kind == Kind.FRAME ? intArg2 : 0;
        }

        /**
         * Replays this recorded event unmodified onto {@code target}.
         *
         * @param target downstream ASM {@link MethodVisitor}
         */
        public void replay(final MethodVisitor target) {
            Objects.requireNonNull(target, "target");
            switch (kind) {
                case INSN -> target.visitInsn(opcode);
                case INT_INSN -> target.visitIntInsn(opcode, intArg1);
                case VAR_INSN -> target.visitVarInsn(opcode, intArg1);
                case TYPE_INSN -> target.visitTypeInsn(opcode, strArg1);
                case FIELD_INSN -> target.visitFieldInsn(opcode, strArg1, strArg2, strArg3);
                case METHOD_INSN -> target.visitMethodInsn(opcode, strArg1, strArg2, strArg3, boolArg);
                case INVOKE_DYNAMIC ->
                    target.visitInvokeDynamicInsn(strArg2, strArg3, (Handle) objArg, objArray1.clone());
                case JUMP_INSN -> target.visitJumpInsn(opcode, labelArg1);
                case LABEL -> target.visitLabel(labelArg1);
                case FRAME ->
                    target.visitFrame(
                            intArg1,
                            intArg3,
                            objArray1 == null ? null : objArray1.clone(),
                            intArg2,
                            objArray2 == null ? null : objArray2.clone());
                case LDC_INSN -> target.visitLdcInsn(objArg);
                case IINC_INSN -> target.visitIincInsn(intArg1, intArg2);
                case TABLE_SWITCH -> target.visitTableSwitchInsn(intArg1, intArg2, labelArg1, labelArray.clone());
                case LOOKUP_SWITCH -> target.visitLookupSwitchInsn(labelArg1, intArray.clone(), labelArray.clone());
                case MULTI_ANEW_ARRAY -> target.visitMultiANewArrayInsn(strArg3, intArg1);
                case TRY_CATCH_BLOCK -> target.visitTryCatchBlock(labelArg1, labelArg2, labelArg3, strArg1);
                case LINE_NUMBER -> target.visitLineNumber(intArg1, labelArg1);
                case LOCAL_VARIABLE ->
                    target.visitLocalVariable(strArg2, strArg3, strArg1, labelArg1, labelArg2, intArg1);
                case MAXS -> target.visitMaxs(intArg1, intArg2);
            }
        }
    }

    private final List<Entry> entries;
    private int head;

    /** Creates an empty buffer with default capacity. */
    public InstructionReplayBuffer() {
        this(16);
    }

    /**
     * Creates an empty buffer with the requested initial capacity.
     *
     * @param initialCapacity initial backing list capacity
     */
    public InstructionReplayBuffer(final int initialCapacity) {
        this.entries = new ArrayList<>(Math.max(0, initialCapacity));
    }

    /** @return number of currently buffered entries */
    public int size() {
        return entries.size() - head;
    }

    /** @return true when no entries are buffered */
    public boolean isEmpty() {
        return head >= entries.size();
    }

    /**
     * Returns the buffered entry at logical index {@code index}.
     *
     * @param index 0-based index from the front of the buffer
     * @return recorded entry
     */
    public Entry get(final int index) {
        if (index < 0 || index >= size()) {
            throw new IndexOutOfBoundsException("Index " + index + " out of bounds for size " + size());
        }
        return entries.get(head + index);
    }

    /**
     * Returns the first buffered entry without removing it, or {@code null} if empty.
     *
     * @return front entry or {@code null}
     */
    public Entry peekFirst() {
        return isEmpty() ? null : entries.get(head);
    }

    /** Discards all buffered entries. */
    public void clear() {
        entries.clear();
        head = 0;
    }

    /**
     * Replays all currently buffered entries in order without clearing the buffer.
     *
     * @param target downstream ASM {@link MethodVisitor}
     */
    public void replayAll(final MethodVisitor target) {
        Objects.requireNonNull(target, "target");
        for (int i = head; i < entries.size(); i++) {
            entries.get(i).replay(target);
        }
    }

    /**
     * Replays all currently buffered entries in order and clears the buffer.
     *
     * @param target downstream ASM {@link MethodVisitor}
     */
    public void replayAndClear(final MethodVisitor target) {
        Objects.requireNonNull(target, "target");
        try {
            replayAll(target);
        } finally {
            clear();
        }
    }

    /**
     * Replays buffered entries in {@code [fromInclusive, toExclusive)} without clearing the buffer.
     *
     * @param fromInclusive inclusive start logical index
     * @param toExclusive exclusive end logical index
     * @param target downstream ASM {@link MethodVisitor}
     */
    public void replayRange(final int fromInclusive, final int toExclusive, final MethodVisitor target) {
        Objects.requireNonNull(target, "target");
        final int len = size();
        if (fromInclusive < 0 || toExclusive > len || fromInclusive > toExclusive) {
            throw new IndexOutOfBoundsException(
                    "Invalid range [" + fromInclusive + ", " + toExclusive + ") for size " + len);
        }
        for (int i = fromInclusive; i < toExclusive; i++) {
            entries.get(head + i).replay(target);
        }
    }

    /**
     * Removes and replays the front entry onto {@code target}.
     *
     * @param target downstream ASM {@link MethodVisitor}
     * @throws IllegalStateException when the buffer is empty
     */
    public void replayFirst(final MethodVisitor target) {
        Objects.requireNonNull(target, "target");
        if (isEmpty()) {
            throw new IllegalStateException("Cannot replayFirst from an empty InstructionReplayBuffer");
        }
        final Entry first = entries.get(head++);
        if (head == entries.size()) {
            entries.clear();
            head = 0;
        } else if (head >= 32 && head * 2 >= entries.size()) {
            entries.subList(0, head).clear();
            head = 0;
        }
        first.replay(target);
    }

    /**
     * Returns an unmodifiable snapshot list of all currently buffered entries.
     *
     * @return list of entries in recorded order
     */
    public List<Entry> entries() {
        return List.copyOf(entries.subList(head, entries.size()));
    }

    private Entry append(final Entry entry) {
        entries.add(entry);
        return entry;
    }

    /**
     * Records {@link MethodVisitor#visitInsn(int)}.
     *
     * @param opcode JVM opcode
     * @return recorded entry
     */
    public Entry recordInsn(final int opcode) {
        return append(new Entry(
                Entry.Kind.INSN, opcode, 0, 0, null, null, null, false, null, null, null, null, null, null, null));
    }

    /**
     * Records {@link MethodVisitor#visitIntInsn(int, int)}.
     *
     * @param opcode JVM opcode
     * @param operand integer operand
     * @return recorded entry
     */
    public Entry recordIntInsn(final int opcode, final int operand) {
        return append(new Entry(
                Entry.Kind.INT_INSN,
                opcode,
                operand,
                0,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitVarInsn(int, int)}.
     *
     * @param opcode JVM opcode
     * @param varIndex local variable slot index
     * @return recorded entry
     */
    public Entry recordVarInsn(final int opcode, final int varIndex) {
        return append(new Entry(
                Entry.Kind.VAR_INSN,
                opcode,
                varIndex,
                0,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitTypeInsn(int, String)}.
     *
     * @param opcode JVM opcode
     * @param type internal name of the object or array class
     * @return recorded entry
     */
    public Entry recordTypeInsn(final int opcode, final String type) {
        return append(new Entry(
                Entry.Kind.TYPE_INSN, opcode, 0, 0, type, null, null, false, null, null, null, null, null, null, null));
    }

    /**
     * Records {@link MethodVisitor#visitFieldInsn(int, String, String, String)} for unmodified
     * original-instruction passthrough.
     *
     * @param opcode field instruction opcode
     * @param owner internal name of the field's owner class
     * @param name field name
     * @param descriptor field type descriptor
     * @return recorded entry
     */
    public Entry recordFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
        return append(new Entry(
                Entry.Kind.FIELD_INSN,
                opcode,
                0,
                0,
                owner,
                name,
                descriptor,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitMethodInsn(int, String, String, String, boolean)} for
     * unmodified original-instruction passthrough.
     *
     * @param opcode method invocation opcode
     * @param owner internal name of the method's owner class
     * @param name method name
     * @param descriptor method descriptor
     * @param isInterface whether the owner class is an interface
     * @return recorded entry
     */
    public Entry recordMethodInsn(
            final int opcode,
            final String owner,
            final String name,
            final String descriptor,
            final boolean isInterface) {
        return append(new Entry(
                Entry.Kind.METHOD_INSN,
                opcode,
                0,
                0,
                owner,
                name,
                descriptor,
                isInterface,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitInvokeDynamicInsn(String, String, Handle, Object...)}.
     *
     * @param name invokedynamic method name
     * @param descriptor invokedynamic method descriptor
     * @param bootstrapMethodHandle bootstrap method handle
     * @param bootstrapMethodArguments bootstrap method constant arguments
     * @return recorded entry
     */
    public Entry recordInvokeDynamicInsn(
            final String name,
            final String descriptor,
            final Handle bootstrapMethodHandle,
            final Object... bootstrapMethodArguments) {
        final Object[] copied = bootstrapMethodArguments == null ? new Object[0] : bootstrapMethodArguments.clone();
        return append(new Entry(
                Entry.Kind.INVOKE_DYNAMIC,
                org.objectweb.asm.Opcodes.INVOKEDYNAMIC,
                0,
                0,
                null,
                name,
                descriptor,
                false,
                bootstrapMethodHandle,
                null,
                null,
                copied,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitJumpInsn(int, Label)}.
     *
     * @param opcode jump opcode
     * @param label target branch label
     * @return recorded entry
     */
    public Entry recordJumpInsn(final int opcode, final Label label) {
        return append(new Entry(
                Entry.Kind.JUMP_INSN,
                opcode,
                0,
                0,
                null,
                null,
                null,
                false,
                null,
                label,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitLabel(Label)}.
     *
     * @param label visited bytecode label
     * @return recorded entry
     */
    public Entry recordLabel(final Label label) {
        return append(new Entry(
                Entry.Kind.LABEL, -1, 0, 0, null, null, null, false, null, label, null, null, null, null, null));
    }

    /**
     * Records {@link MethodVisitor#visitFrame(int, int, Object[], int, Object[])}.
     *
     * @param type stack map frame type
     * @param numLocal number of local variables in the frame
     * @param local local variable types array
     * @param numStack number of operand stack elements in the frame
     * @param stack operand stack types array
     * @return recorded entry
     */
    public Entry recordFrame(
            final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
        final Object[] localCopy = local == null ? null : local.clone();
        final Object[] stackCopy = stack == null ? null : stack.clone();
        return append(new Entry(
                Entry.Kind.FRAME,
                -1,
                type,
                numStack,
                numLocal,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                localCopy,
                stackCopy,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitLdcInsn(Object)}.
     *
     * @param value constant pool value to load
     * @return recorded entry
     */
    public Entry recordLdcInsn(final Object value) {
        return append(new Entry(
                Entry.Kind.LDC_INSN,
                org.objectweb.asm.Opcodes.LDC,
                0,
                0,
                null,
                null,
                null,
                false,
                value,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitIincInsn(int, int)}.
     *
     * @param varIndex local variable slot index
     * @param increment signed constant increment
     * @return recorded entry
     */
    public Entry recordIincInsn(final int varIndex, final int increment) {
        return append(new Entry(
                Entry.Kind.IINC_INSN,
                org.objectweb.asm.Opcodes.IINC,
                varIndex,
                increment,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitTableSwitchInsn(int, int, Label, Label...)}.
     *
     * @param min minimum key value
     * @param max maximum key value
     * @param dflt default handler label
     * @param labels handler labels for keys in {@code [min, max]}
     * @return recorded entry
     */
    public Entry recordTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
        final Label[] copied = labels == null ? new Label[0] : labels.clone();
        return append(new Entry(
                Entry.Kind.TABLE_SWITCH,
                org.objectweb.asm.Opcodes.TABLESWITCH,
                min,
                max,
                null,
                null,
                null,
                false,
                null,
                dflt,
                null,
                null,
                null,
                copied,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitLookupSwitchInsn(Label, int[], Label[])}.
     *
     * @param dflt default handler label
     * @param keys sorted switch key values
     * @param labels handler labels corresponding to {@code keys}
     * @return recorded entry
     */
    public Entry recordLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
        final int[] copiedKeys = keys == null ? new int[0] : keys.clone();
        final Label[] copiedLabels = labels == null ? new Label[0] : labels.clone();
        return append(new Entry(
                Entry.Kind.LOOKUP_SWITCH,
                org.objectweb.asm.Opcodes.LOOKUPSWITCH,
                0,
                0,
                null,
                null,
                null,
                false,
                null,
                dflt,
                null,
                null,
                null,
                copiedLabels,
                copiedKeys));
    }

    /**
     * Records {@link MethodVisitor#visitMultiANewArrayInsn(String, int)}.
     *
     * @param descriptor array type descriptor
     * @param numDimensions number of array dimensions to allocate
     * @return recorded entry
     */
    public Entry recordMultiANewArrayInsn(final String descriptor, final int numDimensions) {
        return append(new Entry(
                Entry.Kind.MULTI_ANEW_ARRAY,
                org.objectweb.asm.Opcodes.MULTIANEWARRAY,
                numDimensions,
                0,
                null,
                null,
                descriptor,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitTryCatchBlock(Label, Label, Label, String)}.
     *
     * @param start beginning of the exception handler's scope (inclusive)
     * @param end end of the exception handler's scope (exclusive)
     * @param handler beginning of the exception handler's code
     * @param type internal name of the exception type handled, or {@code null} for {@code finally}
     * @return recorded entry
     */
    public Entry recordTryCatchBlock(final Label start, final Label end, final Label handler, final String type) {
        return append(new Entry(
                Entry.Kind.TRY_CATCH_BLOCK,
                -1,
                0,
                0,
                0,
                type,
                null,
                null,
                false,
                null,
                start,
                end,
                handler,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitLineNumber(int, Label)}.
     *
     * @param line source line number
     * @param start first instruction label for the line
     * @return recorded entry
     */
    public Entry recordLineNumber(final int line, final Label start) {
        return append(new Entry(
                Entry.Kind.LINE_NUMBER,
                -1,
                line,
                0,
                null,
                null,
                null,
                false,
                null,
                start,
                null,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitLocalVariable(String, String, String, Label, Label, int)}.
     *
     * @param name local variable name
     * @param descriptor local variable type descriptor
     * @param signature generic type signature, or {@code null}
     * @param start scope start label
     * @param end scope end label
     * @param index local variable slot index
     * @return recorded entry
     */
    public Entry recordLocalVariable(
            final String name,
            final String descriptor,
            final String signature,
            final Label start,
            final Label end,
            final int index) {
        return append(new Entry(
                Entry.Kind.LOCAL_VARIABLE,
                -1,
                index,
                0,
                signature,
                name,
                descriptor,
                false,
                null,
                start,
                end,
                null,
                null,
                null,
                null));
    }

    /**
     * Records {@link MethodVisitor#visitMaxs(int, int)}.
     *
     * @param maxStack maximum operand stack size
     * @param maxLocals maximum number of local variable slots
     * @return recorded entry
     */
    public Entry recordMaxs(final int maxStack, final int maxLocals) {
        return append(new Entry(
                Entry.Kind.MAXS,
                -1,
                maxStack,
                maxLocals,
                null,
                null,
                null,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null));
    }
}
