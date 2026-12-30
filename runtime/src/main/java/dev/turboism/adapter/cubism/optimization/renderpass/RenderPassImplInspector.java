package dev.turboism.adapter.cubism.optimization.renderpass;

import static dev.turboism.adapter.cubism.optimization.renderpass.RenderPassTraversalTransformer.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.objectweb.asm.Handle;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private ASM inspector and plan records for {@code RenderSystem.renderImpl} extracted
 * from {@link RenderPassTraversalTransformer}.
 */
final class RenderPassImplInspector {

    private RenderPassImplInspector() {}

    record DrawLoopSpec(
            int headerStartPos,
            int headerEndPos,
            int backEdgePos,
            int loopEndPos,
            int sortedListLocal,
            int rendererLocal,
            int drawIdxLocal) {}

    record LabelSite(int pos, boolean preDraw) {}

    record RenderImplPlan(
            int maxLocals,
            int travStartPos,
            int travEndPos,
            int rootEntityLocal,
            int sortStartPos,
            int sortEndPos,
            int cameraLocal,
            List<DrawLoopSpec> drawLoops,
            List<LabelSite> labelSites) {}

    record InsnEvent(int pos, int kind, int opcode, int varIndex, String owner, String name, String desc, Label label) {
        static final int KIND_OTHER = 0;
        static final int KIND_LABEL = 1;
        static final int KIND_VAR = 2;
        static final int KIND_FIELD = 3;
        static final int KIND_METHOD = 4;
        static final int KIND_JUMP = 5;
        static final int KIND_TYPE = 6;
        static final int KIND_INSN = 7;
        static final int KIND_IINC = 8;
    }

    static final class RenderImplInspector extends MethodVisitor {

        private final RenderPassTraversalTarget target;
        private final int minRenderImplLocals;
        private final List<InsnEvent> events = new ArrayList<>();
        private final Map<Label, Integer> labelPositions = new HashMap<>();
        private final List<LabelSite> labelSites = new ArrayList<>();
        private int pos;
        private int maxLocals;

        private int travStartPos = -1;
        private Label travElseLabel;
        private int rootEntityLocal = -1;
        private boolean sawListOfInTrav;
        private boolean sawClearInTrav;
        private Label travEndLabel;
        private int travEndPos = -1;
        private boolean sawTravBodyCall;

        private int candSortStart = -1;
        private Label candSortEndLabel;
        private int sortStartPos = -1;
        private int sortEndPos = -1;
        private int cameraLocal = -1;

        private final List<PendingDrawLoop> pendingDrawLoops = new ArrayList<>();

        private static final class PendingDrawLoop {
            int headerStartPos = -1;
            int headerEndPos = -1;
            int sortedListLocal = -1;
            int rendererLocal = -1;
            int drawIdxLocal = -1;
            Label loopStartLabel;
            Label loopEndLabel;
            int backEdgePos = -1;
            int loopEndPos = -1;
        }

        RenderImplInspector(final RenderPassTraversalTarget target, final int minRenderImplLocals) {
            super(Opcodes.ASM9);
            this.target = target;
            this.minRenderImplLocals = minRenderImplLocals;
        }

        private InsnEvent recent(final int offsetBack) {
            final int idx = events.size() - 1 - offsetBack;
            return idx >= 0 ? events.get(idx) : null;
        }

        @Override
        public void visitLabel(final Label label) {
            labelPositions.put(label, pos);
            events.add(new InsnEvent(pos, InsnEvent.KIND_LABEL, 0, -1, null, null, null, label));
            if (travStartPos >= 0 && travEndPos < 0 && label == travEndLabel) {
                travEndPos = pos;
            }
            if (sortStartPos >= 0 && sortEndPos < 0 && label == candSortEndLabel) {
                sortEndPos = pos;
            }
            for (final PendingDrawLoop loop : pendingDrawLoops) {
                if (loop.loopEndPos < 0 && loop.backEdgePos >= 0 && label == loop.loopEndLabel) {
                    loop.loopEndPos = pos;
                }
            }
            pos++;
        }

        @Override
        public void visitInsn(final int opcode) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_INSN, opcode, -1, null, null, null, null));
            pos++;
        }

        @Override
        public void visitIntInsn(final int opcode, final int operand) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_OTHER, opcode, operand, null, null, null, null));
            pos++;
        }

        @Override
        public void visitVarInsn(final int opcode, final int varIndex) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_VAR, opcode, varIndex, null, null, null, null));
            for (final PendingDrawLoop loop : pendingDrawLoops) {
                if (loop.headerEndPos < 0 && opcode == Opcodes.ISTORE) {
                    final InsnEvent prev1 = recent(1);
                    final InsnEvent prev2 = recent(2);
                    if (prev1 != null
                            && prev1.kind() == InsnEvent.KIND_VAR
                            && prev1.opcode() == Opcodes.ASTORE
                            && prev2 != null
                            && prev2.kind() == InsnEvent.KIND_TYPE
                            && prev2.opcode() == Opcodes.CHECKCAST
                            && RenderPassTraversalTarget.RENDERER_OWNER.equals(prev2.owner())) {
                        loop.rendererLocal = prev1.varIndex();
                        loop.drawIdxLocal = varIndex;
                        loop.headerEndPos = pos;
                    }
                }
            }
            pos++;
        }

        @Override
        public void visitTypeInsn(final int opcode, final String type) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_TYPE, opcode, -1, type, null, null, null));
            if (opcode == Opcodes.CHECKCAST && ITERABLE_OWNER.equals(type)) {
                final InsnEvent p1 = recent(1);
                final InsnEvent p2 = recent(2);
                if (p2 != null
                        && p2.kind() == InsnEvent.KIND_VAR
                        && p2.opcode() == Opcodes.ALOAD
                        && p2.varIndex() == 0
                        && p1 != null
                        && p1.kind() == InsnEvent.KIND_FIELD
                        && p1.opcode() == Opcodes.GETFIELD
                        && target.renderSystemOwner().equals(p1.owner())
                        && FIELD_RENDERERS_H.equals(p1.name())
                        && CARRAY_LIST_DESCRIPTOR.equals(p1.desc())
                        && sortStartPos < 0) {
                    candSortStart = p2.pos();
                    candSortEndLabel = null;
                }
            }
            pos++;
        }

        @Override
        public void visitFieldInsn(final int opcode, final String owner, final String name, final String descriptor) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_FIELD, opcode, -1, owner, name, descriptor, null));
            pos++;
        }

        @Override
        public void visitMethodInsn(
                final int opcode,
                final String owner,
                final String name,
                final String descriptor,
                final boolean isInterface) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_METHOD, opcode, -1, owner, name, descriptor, null));
            if (travStartPos >= 0 && travEndPos < 0) {
                if (opcode == Opcodes.INVOKESTATIC
                        && COLLECTIONS_KT_OWNER.equals(owner)
                        && LIST_OF_METHOD.equals(name)
                        && LIST_OF_DESCRIPTOR.equals(descriptor)) {
                    sawListOfInTrav = true;
                } else if (opcode == Opcodes.INVOKEVIRTUAL
                        && RenderPassTraversalTarget.ENTITY_OWNER.equals(owner)
                        && GET_CHILDREN_METHOD.equals(name)
                        && GET_CHILDREN_DESCRIPTOR.equals(descriptor)
                        && rootEntityLocal < 0) {
                    final InsnEvent prev = recent(1);
                    if (prev != null && prev.kind() == InsnEvent.KIND_VAR && prev.opcode() == Opcodes.ALOAD) {
                        rootEntityLocal = prev.varIndex();
                    }
                } else if (opcode == Opcodes.INVOKEVIRTUAL
                        && RenderPassTraversalTarget.CARRAY_LIST_OWNER.equals(owner)
                        && CLEAR_METHOD.equals(name)
                        && VOID_DESCRIPTOR.equals(descriptor)) {
                    sawClearInTrav = true;
                } else if (target.hasRecursiveTraverseMethod()
                        && opcode == Opcodes.INVOKESPECIAL
                        && target.renderSystemOwner().equals(owner)
                        && RenderPassTraversalTarget.TRAVERSE_METHOD.equals(name)
                        && RenderPassTraversalTarget.TRAVERSE_DESCRIPTOR.equals(descriptor)) {
                    sawTravBodyCall = true;
                } else if (!target.hasRecursiveTraverseMethod()
                        && opcode == Opcodes.INVOKEVIRTUAL
                        && RenderPassTraversalTarget.ENTITY_OWNER.equals(owner)
                        && TRAVERSE_OLD_METHOD.equals(name)
                        && TRAVERSE_OLD_DESCRIPTOR.equals(descriptor)) {
                    sawTravBodyCall = true;
                }
            }
            if (sortStartPos < 0
                    && candSortStart >= 0
                    && opcode == Opcodes.INVOKEVIRTUAL
                    && RenderPassTraversalTarget.RENDERER_OWNER.equals(owner)
                    && GET_SORTING_INFO_METHOD.equals(name)
                    && GET_SORTING_INFO_DESCRIPTOR.equals(descriptor)) {
                final InsnEvent prev = recent(1);
                if (prev != null && prev.kind() == InsnEvent.KIND_VAR && prev.opcode() == Opcodes.ALOAD) {
                    sortStartPos = candSortStart;
                    cameraLocal = prev.varIndex();
                }
            }
            if (opcode == Opcodes.INVOKESTATIC
                    && COLLECTIONS_KT_OWNER.equals(owner)
                    && THROW_INDEX_OVERFLOW_METHOD.equals(name)
                    && THROW_INDEX_OVERFLOW_DESCRIPTOR.equals(descriptor)) {
                pendingDrawLoops.add(matchDrawLoopHeader());
            }
            pos++;
        }

        private PendingDrawLoop matchDrawLoopHeader() {
            final int searchLimit = Math.min(events.size(), RING_BUFFER_SIZE);
            int headerStart = -1;
            int sortedLocal = -1;
            Label loopStart = null;
            Label loopEnd = null;
            for (int offset = 1; offset < searchLimit; offset++) {
                final InsnEvent ev = recent(offset);
                if (ev == null) {
                    break;
                }
                if (ev.kind() == InsnEvent.KIND_JUMP && ev.opcode() == Opcodes.IFEQ && loopEnd == null) {
                    final InsnEvent prev = recent(offset + 1);
                    if (prev != null
                            && prev.kind() == InsnEvent.KIND_METHOD
                            && ITERATOR_OWNER.equals(prev.owner())
                            && HAS_NEXT_METHOD.equals(prev.name())) {
                        loopEnd = ev.label();
                        final InsnEvent labelEv = recent(offset + 3);
                        if (labelEv != null && labelEv.kind() == InsnEvent.KIND_LABEL) {
                            loopStart = labelEv.label();
                        }
                    }
                }
                if (ev.kind() == InsnEvent.KIND_TYPE
                        && ev.opcode() == Opcodes.CHECKCAST
                        && ITERABLE_OWNER.equals(ev.owner())) {
                    final InsnEvent prev = recent(offset + 1);
                    if (prev != null && prev.kind() == InsnEvent.KIND_VAR && prev.opcode() == Opcodes.ALOAD) {
                        headerStart = prev.pos();
                        sortedLocal = prev.varIndex();
                        break;
                    }
                }
            }
            if (headerStart < 0 || sortedLocal < 0 || loopStart == null || loopEnd == null) {
                throw new IllegalArgumentException(ERROR_DRAW_HEADER);
            }
            final PendingDrawLoop loop = new PendingDrawLoop();
            loop.headerStartPos = headerStart;
            loop.sortedListLocal = sortedLocal;
            loop.loopStartLabel = loopStart;
            loop.loopEndLabel = loopEnd;
            return loop;
        }

        @Override
        public void visitInvokeDynamicInsn(
                final String name,
                final String descriptor,
                final Handle bootstrapMethodHandle,
                final Object... bootstrapMethodArguments) {
            events.add(
                    new InsnEvent(pos, InsnEvent.KIND_OTHER, Opcodes.INVOKEDYNAMIC, -1, null, name, descriptor, null));
            if (STRING_CONCAT_FACTORY_OWNER.equals(bootstrapMethodHandle.getOwner())
                    && MAKE_CONCAT_WITH_CONSTANTS_METHOD.equals(bootstrapMethodHandle.getName())
                    && INT_TO_STRING_DESCRIPTOR.equals(descriptor)
                    && bootstrapMethodArguments.length == 1
                    && bootstrapMethodArguments[0] instanceof String template) {
                if (PRE_DRAW_TEMPLATE.equals(template)) {
                    labelSites.add(new LabelSite(pos, true));
                } else if (POST_DRAW_TEMPLATE.equals(template)) {
                    labelSites.add(new LabelSite(pos, false));
                }
            }
            pos++;
        }

        @Override
        public void visitJumpInsn(final int opcode, final Label label) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_JUMP, opcode, -1, null, null, null, label));
            if (opcode == Opcodes.IFEQ) {
                final InsnEvent p1 = recent(1);
                final InsnEvent p2 = recent(2);
                if (travStartPos < 0
                        && p2 != null
                        && p2.kind() == InsnEvent.KIND_VAR
                        && p2.opcode() == Opcodes.ALOAD
                        && p2.varIndex() == 0
                        && p1 != null
                        && p1.kind() == InsnEvent.KIND_FIELD
                        && p1.opcode() == Opcodes.GETFIELD
                        && target.renderSystemOwner().equals(p1.owner())
                        && FIELD_DEBUG_FLAG_D.equals(p1.name())
                        && BOOLEAN_DESCRIPTOR.equals(p1.desc())) {
                    travStartPos = p2.pos();
                    travElseLabel = label;
                } else if (travStartPos >= 0
                        && travEndPos < 0
                        && travEndLabel == null
                        && sawClearInTrav
                        && p1 != null
                        && p1.kind() == InsnEvent.KIND_METHOD
                        && ITERATOR_OWNER.equals(p1.owner())
                        && HAS_NEXT_METHOD.equals(p1.name())) {
                    travEndLabel = label;
                } else if (candSortStart >= 0
                        && sortStartPos < 0
                        && candSortEndLabel == null
                        && p1 != null
                        && p1.kind() == InsnEvent.KIND_METHOD
                        && ITERATOR_OWNER.equals(p1.owner())
                        && HAS_NEXT_METHOD.equals(p1.name())) {
                    candSortEndLabel = label;
                }
            } else if (opcode == Opcodes.GOTO) {
                for (final PendingDrawLoop loop : pendingDrawLoops) {
                    if (loop.backEdgePos < 0 && label == loop.loopStartLabel) {
                        loop.backEdgePos = pos;
                    }
                }
            }
            pos++;
        }

        @Override
        public void visitLdcInsn(final Object value) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_OTHER, Opcodes.LDC, -1, null, null, null, null));
            pos++;
        }

        @Override
        public void visitIincInsn(final int varIndex, final int increment) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_IINC, Opcodes.IINC, varIndex, null, null, null, null));
            pos++;
        }

        @Override
        public void visitTableSwitchInsn(final int min, final int max, final Label dflt, final Label... labels) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_OTHER, Opcodes.TABLESWITCH, -1, null, null, null, null));
            pos++;
        }

        @Override
        public void visitLookupSwitchInsn(final Label dflt, final int[] keys, final Label[] labels) {
            events.add(new InsnEvent(pos, InsnEvent.KIND_OTHER, Opcodes.LOOKUPSWITCH, -1, null, null, null, null));
            pos++;
        }

        @Override
        public void visitMultiANewArrayInsn(final String descriptor, final int numDimensions) {
            events.add(new InsnEvent(
                    pos, InsnEvent.KIND_OTHER, Opcodes.MULTIANEWARRAY, numDimensions, descriptor, null, null, null));
            pos++;
        }

        @Override
        public void visitMaxs(final int maxStack, final int maxLocals) {
            this.maxLocals = maxLocals;
        }

        RenderImplPlan buildPlan() {
            if (maxLocals < minRenderImplLocals) {
                throw new IllegalArgumentException(ERROR_LOCALS + maxLocals);
            }
            if (travStartPos < 0
                    || travEndPos <= travStartPos
                    || rootEntityLocal < 0
                    || !sawListOfInTrav
                    || !sawClearInTrav
                    || !sawTravBodyCall
                    || travElseLabel == null) {
                throw new IllegalArgumentException(ERROR_TRAV_ABSENT);
            }
            if (sortStartPos < 0 || sortEndPos <= sortStartPos || cameraLocal < 0) {
                throw new IllegalArgumentException(ERROR_SORT_ABSENT);
            }
            if (pendingDrawLoops.size() != EXPECTED_DRAW_LOOPS) {
                throw new IllegalArgumentException(ERROR_DRAW_COUNT + EXPECTED_DRAW_LOOPS);
            }
            final List<DrawLoopSpec> drawLoops = new ArrayList<>(EXPECTED_DRAW_LOOPS);
            for (final PendingDrawLoop loop : pendingDrawLoops) {
                if (loop.headerEndPos <= loop.headerStartPos
                        || loop.backEdgePos <= loop.headerEndPos
                        || loop.loopEndPos <= loop.backEdgePos
                        || loop.rendererLocal < 0
                        || loop.drawIdxLocal < 0) {
                    throw new IllegalArgumentException(ERROR_DRAW_BOUNDS);
                }
                drawLoops.add(new DrawLoopSpec(
                        loop.headerStartPos,
                        loop.headerEndPos,
                        loop.backEdgePos,
                        loop.loopEndPos,
                        loop.sortedListLocal,
                        loop.rendererLocal,
                        loop.drawIdxLocal));
            }
            final long preCount = labelSites.stream().filter(LabelSite::preDraw).count();
            final long postCount =
                    labelSites.stream().filter(site -> !site.preDraw()).count();
            if (labelSites.size() != EXPECTED_LABEL_SITES
                    || preCount != EXPECTED_DRAW_LOOPS
                    || postCount != EXPECTED_DRAW_LOOPS) {
                throw new IllegalArgumentException(ERROR_LABEL_COUNT + labelSites.size());
            }
            return new RenderImplPlan(
                    maxLocals,
                    travStartPos,
                    travEndPos,
                    rootEntityLocal,
                    sortStartPos,
                    sortEndPos,
                    cameraLocal,
                    List.copyOf(drawLoops),
                    List.copyOf(labelSites));
        }
    }
}
