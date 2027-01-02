package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Rewrites the host {@code ARenderSystem.traverse} recursive scene-traversal helper in place to
 * avoid iterator/lambda allocations while preserving exact group-renderer and export semantics.
 */
final class RenderPassRecursiveTraverseRewriter extends MethodVisitor {

    private final MethodVisitor downstream;
    private final RenderPassTraversalTarget target;
    private final int[] appliedSites;
    private final int paramEntity;
    private final int paramInGroup;
    private final int paramIgnored;
    private final int paramExport;
    private final int paramOut;
    private final int localIgnored;
    private final int localShouldDraw;
    private final int localRenderer;
    private final int localNextInGroup;
    private final int localChildren;
    private final int localCount;
    private final int localIndex;

    RenderPassRecursiveTraverseRewriter(
            final MethodVisitor downstream,
            final RenderPassTraversalTarget target,
            final BytecodeContractTable.MethodContract contract,
            final int hostMaxLocals,
            final int[] appliedSites) {
        super(Opcodes.ASM9, null);
        this.downstream = downstream;
        this.target = target;
        this.appliedSites = appliedSites;
        this.paramEntity = contract.hostSlot("entity");
        this.paramInGroup = contract.hostSlot("inGroup");
        this.paramIgnored = contract.hostSlot("ignored");
        this.paramExport = contract.hostSlot("export");
        this.paramOut = contract.hostSlot("out");
        final DynamicLocalAllocator allocator = DynamicLocalAllocator.above(hostMaxLocals, contract.scratchSlots());
        this.localIgnored = allocator.allocateInt();
        this.localShouldDraw = allocator.allocateInt();
        this.localRenderer = allocator.allocateRef();
        this.localNextInGroup = allocator.allocateInt();
        this.localChildren = allocator.allocateRef();
        this.localCount = allocator.allocateInt();
        this.localIndex = allocator.allocateInt();
    }

    @Override
    public void visitCode() {
        downstream.visitCode();
        emitBody();
        appliedSites[0]++;
    }

    @Override
    public void visitMaxs(final int maxStack, final int maxLocals) {
        downstream.visitMaxs(0, 0);
    }

    @Override
    public void visitEnd() {
        downstream.visitEnd();
    }

    private void emitBody() {
        final Label enabled = new Label();
        final Label ignoredTrue = new Label();
        final Label ignoredStore = new Label();
        final Label checkInGroup = new Label();
        final Label drawFalse = new Label();
        final Label drawStore = new Label();
        final Label checkGroup = new Label();
        final Label checkRenderer = new Label();
        final Label testInstanceOf = new Label();
        final Label storeNextInGroup = new Label();
        final Label traverseChildren = new Label();
        final Label loopCond = new Label();
        final Label doneReturn = new Label();

        downstream.visitVarInsn(Opcodes.ALOAD, paramEntity);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassTraversalTransformer.GET_ENABLED_METHOD,
                "()" + RenderPassTraversalTransformer.BOOLEAN_DESCRIPTOR,
                false);
        downstream.visitJumpInsn(Opcodes.IFNE, enabled);
        downstream.visitInsn(Opcodes.RETURN);

        downstream.visitLabel(enabled);
        downstream.visitVarInsn(Opcodes.ILOAD, paramIgnored);
        downstream.visitJumpInsn(Opcodes.IFNE, ignoredTrue);
        downstream.visitVarInsn(Opcodes.ALOAD, paramEntity);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassTraversalTransformer.GET_IGNORE_GROUP_METHOD,
                "()" + RenderPassTraversalTransformer.BOOLEAN_DESCRIPTOR,
                false);
        downstream.visitJumpInsn(Opcodes.IFNE, ignoredTrue);
        downstream.visitInsn(Opcodes.ICONST_0);
        downstream.visitJumpInsn(Opcodes.GOTO, ignoredStore);
        downstream.visitLabel(ignoredTrue);
        downstream.visitInsn(Opcodes.ICONST_1);
        downstream.visitLabel(ignoredStore);
        downstream.visitVarInsn(Opcodes.ISTORE, localIgnored);

        downstream.visitVarInsn(Opcodes.ILOAD, localIgnored);
        downstream.visitJumpInsn(Opcodes.IFEQ, checkInGroup);
        downstream.visitVarInsn(Opcodes.ILOAD, paramExport);
        downstream.visitJumpInsn(Opcodes.IFNE, drawFalse);
        downstream.visitInsn(Opcodes.ICONST_1);
        downstream.visitJumpInsn(Opcodes.GOTO, drawStore);
        downstream.visitLabel(checkInGroup);
        downstream.visitVarInsn(Opcodes.ILOAD, paramInGroup);
        downstream.visitJumpInsn(Opcodes.IFNE, drawFalse);
        downstream.visitInsn(Opcodes.ICONST_1);
        downstream.visitJumpInsn(Opcodes.GOTO, drawStore);
        downstream.visitLabel(drawFalse);
        downstream.visitInsn(Opcodes.ICONST_0);
        downstream.visitLabel(drawStore);
        downstream.visitVarInsn(Opcodes.ISTORE, localShouldDraw);

        downstream.visitInsn(Opcodes.ACONST_NULL);
        downstream.visitVarInsn(Opcodes.ASTORE, localRenderer);

        downstream.visitVarInsn(Opcodes.ILOAD, localShouldDraw);
        downstream.visitJumpInsn(Opcodes.IFEQ, checkGroup);
        downstream.visitVarInsn(Opcodes.ALOAD, paramEntity);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassTraversalTransformer.GET_RENDERER_METHOD,
                RenderPassTraversalTransformer.GET_RENDERER_DESCRIPTOR,
                false);
        downstream.visitVarInsn(Opcodes.ASTORE, localRenderer);
        downstream.visitVarInsn(Opcodes.ALOAD, localRenderer);
        downstream.visitJumpInsn(Opcodes.IFNULL, checkGroup);
        downstream.visitVarInsn(Opcodes.ALOAD, localRenderer);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.RENDERER_OWNER,
                RenderPassTraversalTransformer.GET_ENABLED_METHOD,
                "()" + RenderPassTraversalTransformer.BOOLEAN_DESCRIPTOR,
                false);
        downstream.visitJumpInsn(Opcodes.IFEQ, checkGroup);
        downstream.visitVarInsn(Opcodes.ALOAD, paramOut);
        downstream.visitVarInsn(Opcodes.ALOAD, localRenderer);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTransformer.ARRAY_LIST_OWNER,
                RenderPassTraversalTransformer.COLLECTION_ADD_METHOD,
                RenderPassTraversalTransformer.COLLECTION_ADD_DESCRIPTOR,
                false);
        downstream.visitInsn(Opcodes.POP);

        downstream.visitLabel(checkGroup);
        downstream.visitVarInsn(Opcodes.ILOAD, paramInGroup);
        downstream.visitJumpInsn(Opcodes.IFEQ, checkRenderer);
        downstream.visitInsn(Opcodes.ICONST_1);
        downstream.visitJumpInsn(Opcodes.GOTO, storeNextInGroup);
        downstream.visitLabel(checkRenderer);
        downstream.visitVarInsn(Opcodes.ILOAD, localShouldDraw);
        downstream.visitJumpInsn(Opcodes.IFNE, testInstanceOf);
        downstream.visitVarInsn(Opcodes.ALOAD, paramEntity);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassTraversalTransformer.GET_RENDERER_METHOD,
                RenderPassTraversalTransformer.GET_RENDERER_DESCRIPTOR,
                false);
        downstream.visitVarInsn(Opcodes.ASTORE, localRenderer);
        downstream.visitLabel(testInstanceOf);
        downstream.visitVarInsn(Opcodes.ALOAD, localRenderer);
        downstream.visitTypeInsn(Opcodes.INSTANCEOF, RenderPassTraversalTarget.GROUP_RENDERER_OWNER);
        downstream.visitLabel(storeNextInGroup);
        downstream.visitVarInsn(Opcodes.ISTORE, localNextInGroup);

        downstream.visitVarInsn(Opcodes.ILOAD, localNextInGroup);
        downstream.visitJumpInsn(Opcodes.IFEQ, traverseChildren);
        downstream.visitVarInsn(Opcodes.ILOAD, paramExport);
        downstream.visitJumpInsn(Opcodes.IFNE, doneReturn);

        downstream.visitLabel(traverseChildren);
        downstream.visitVarInsn(Opcodes.ALOAD, paramEntity);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassTraversalTransformer.GET_CHILDREN_METHOD,
                RenderPassTraversalTransformer.GET_CHILDREN_DESCRIPTOR,
                false);
        downstream.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITIES_OWNER,
                RenderPassTraversalTransformer.GET_LIST_METHOD,
                RenderPassTraversalTransformer.GET_LIST_DESCRIPTOR,
                false);
        downstream.visitVarInsn(Opcodes.ASTORE, localChildren);
        downstream.visitVarInsn(Opcodes.ALOAD, localChildren);
        downstream.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                RenderPassTraversalTransformer.LIST_OWNER,
                RenderPassTraversalTransformer.LIST_SIZE_METHOD,
                RenderPassTraversalTransformer.LIST_SIZE_DESCRIPTOR,
                true);
        downstream.visitVarInsn(Opcodes.ISTORE, localCount);
        downstream.visitInsn(Opcodes.ICONST_0);
        downstream.visitVarInsn(Opcodes.ISTORE, localIndex);

        downstream.visitLabel(loopCond);
        downstream.visitVarInsn(Opcodes.ILOAD, localIndex);
        downstream.visitVarInsn(Opcodes.ILOAD, localCount);
        downstream.visitJumpInsn(Opcodes.IF_ICMPGE, doneReturn);
        downstream.visitVarInsn(Opcodes.ALOAD, 0);
        downstream.visitVarInsn(Opcodes.ALOAD, localChildren);
        downstream.visitVarInsn(Opcodes.ILOAD, localIndex);
        downstream.visitMethodInsn(
                Opcodes.INVOKEINTERFACE,
                RenderPassTraversalTransformer.LIST_OWNER,
                RenderPassTraversalTransformer.LIST_GET_METHOD,
                RenderPassTraversalTransformer.LIST_GET_DESCRIPTOR,
                true);
        downstream.visitTypeInsn(Opcodes.CHECKCAST, RenderPassTraversalTarget.ENTITY_OWNER);
        downstream.visitVarInsn(Opcodes.ILOAD, localNextInGroup);
        downstream.visitVarInsn(Opcodes.ILOAD, localIgnored);
        downstream.visitVarInsn(Opcodes.ILOAD, paramExport);
        downstream.visitVarInsn(Opcodes.ALOAD, paramOut);
        downstream.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                target.renderSystemOwner(),
                RenderPassTraversalTarget.TRAVERSE_METHOD,
                RenderPassTraversalTarget.TRAVERSE_DESCRIPTOR,
                false);
        downstream.visitIincInsn(localIndex, 1);
        downstream.visitJumpInsn(Opcodes.GOTO, loopCond);

        downstream.visitLabel(doneReturn);
        downstream.visitInsn(Opcodes.RETURN);
    }
}
