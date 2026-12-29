package dev.turboism.adapter.cubism.optimization.renderpass;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private {@link MethodVisitor} that emits guarded scene-graph topology and draw-order
 * invalidation hooks for {@link RenderPassSceneInvalidationTransformer}.
 */
final class RenderPassSceneInvalidationMethodVisitor extends MethodVisitor {

    private static final String ATOMIC_LONG_OWNER = "java/util/concurrent/atomic/AtomicLong";
    private static final String INCREMENT_AND_GET_METHOD = "incrementAndGet";
    private static final String INCREMENT_AND_GET_DESCRIPTOR = "()J";
    private static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    private static final String INVOKE_EXACT_METHOD = "invokeExact";
    private static final String VOID_OBJECT_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;)V";
    private static final String OBJECT_OBJECT_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;)Ljava/lang/Object;";
    private static final String PARENT_CHANGE_INVOKE_DESCRIPTOR =
            "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    private static final String DISPOSE_INVOKE_DESCRIPTOR = "(Ljava/lang/Object;ZLjava/lang/Object;)V";
    private static final String OBJECTS_OWNER = "java/util/Objects";
    private static final String OBJECTS_EQUALS_METHOD = "equals";
    private static final String OBJECTS_EQUALS_DESCRIPTOR = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    private static final String LIST_OWNER = "java/util/List";
    private static final String LIST_SIZE_METHOD = "size";
    private static final String LIST_SIZE_DESCRIPTOR = "()I";
    private static final String LIST_GET_METHOD = "get";
    private static final String LIST_GET_DESCRIPTOR = "(I)Ljava/lang/Object;";

    private final int classVersion;
    private final RenderPassSceneInvalidationTransformer.HookSpec spec;
    private final int baseLocal;
    private Label rendererTryStart;

    RenderPassSceneInvalidationMethodVisitor(
            final MethodVisitor downstream,
            final int classVersion,
            final RenderPassSceneInvalidationTransformer.HookSpec spec,
            final int baseLocal) {
        super(Opcodes.ASM9, downstream);
        this.classVersion = classVersion;
        this.spec = spec;
        this.baseLocal = baseLocal;
    }

    @Override
    public void visitCode() {
        super.visitCode();
        switch (spec.guardTarget()) {
            case NONE -> {
                return;
            }
            case ENTITY_RENDERER -> {
                emitEntityRendererPrologue();
                return;
            }
            case ENTITY_DISPOSE -> {
                // baseLocal = wasEnabled (int), baseLocal + 1 = oldParent (GEntity)
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITY_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_ENABLED_METHOD,
                        RenderPassSceneInvalidationTransformer.BOOL_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITY_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_PARENT_ENTITY_METHOD,
                        RenderPassSceneInvalidationTransformer.ENTITY_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ASTORE, baseLocal + 1);
                return;
            }
            case ENTITIES_REMOVE, ENTITIES_REMOVE_AT -> {
                // baseLocal = beforeSize (int)
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITIES_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_SIZE_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                return;
            }
            case ENTITIES_REMOVE_ALL -> {
                // baseLocal = changed (1 if size > 0, else 0)
                final Label empty = new Label();
                final Label store = new Label();
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITIES_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_SIZE_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitJumpInsn(Opcodes.IFLE, empty);
                super.visitInsn(Opcodes.ICONST_1);
                super.visitJumpInsn(Opcodes.GOTO, store);
                super.visitLabel(empty);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitLabel(store);
                super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                return;
            }
            case ENTITIES_ADD -> {
                emitEntitiesAddPrologue();
                return;
            }
            case ENTITIES_SET_PARENT -> {
                // baseLocal = changed (int), baseLocal + 1 = oldParent (GEntity)
                final Label unchanged = new Label();
                final Label store = new Label();
                super.visitVarInsn(Opcodes.ALOAD, 0);
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITIES_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_PARENT_ENTITY_METHOD,
                        RenderPassSceneInvalidationTransformer.ENTITY_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ASTORE, baseLocal + 1);
                super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
                super.visitVarInsn(Opcodes.ALOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ACMPEQ, unchanged);
                super.visitInsn(Opcodes.ICONST_1);
                super.visitJumpInsn(Opcodes.GOTO, store);
                super.visitLabel(unchanged);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitLabel(store);
                super.visitVarInsn(Opcodes.ISTORE, baseLocal);
                return;
            }
            default -> {}
        }

        final Label unchanged = new Label();
        final Label store = new Label();
        super.visitVarInsn(Opcodes.ALOAD, 0);
        switch (spec.guardTarget()) {
            case ENTITY_ENABLED -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITY_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_ENABLED_METHOD,
                        RenderPassSceneInvalidationTransformer.BOOL_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case ENTITY_IGNORE_GROUP -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ENTITY_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_IGNORE_GROUP_METHOD,
                        RenderPassSceneInvalidationTransformer.BOOL_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case COMPONENT_ENABLED -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.COMPONENT_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_ENABLED_METHOD,
                        RenderPassSceneInvalidationTransformer.BOOL_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case RENDERER_SORTING_LAYER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.RENDERER_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_SORTING_LAYER_METHOD,
                        OptimizationRenderHostNames.GET_SORTING_LAYER_DESCRIPTOR,
                        false);
                super.visitVarInsn(Opcodes.ALOAD, 1);
                super.visitMethodInsn(
                        Opcodes.INVOKESTATIC, OBJECTS_OWNER, OBJECTS_EQUALS_METHOD, OBJECTS_EQUALS_DESCRIPTOR, false);
                super.visitJumpInsn(Opcodes.IFNE, unchanged);
            }
            case RENDERER_ORDER_IN_LAYER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.RENDERER_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_ORDER_IN_LAYER_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case DRAWABLE_RELATIVE_DRAW_ORDER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.DRAWABLE_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_RELATIVE_DRAW_ORDER_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case PART_RELATIVE_DRAW_ORDER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.PART_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_RELATIVE_DRAW_ORDER_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case ALIAS_RELATIVE_DRAW_ORDER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ALIAS_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_RELATIVE_DRAW_ORDER_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case ONION_SKIN_FORM_RELATIVE_DRAW_ORDER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ONION_SKIN_FORM_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_RELATIVE_DRAW_ORDER_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            case ONION_SKIN_MODEL_RELATIVE_DRAW_ORDER -> {
                super.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        RenderPassTraversalTarget.ONION_SKIN_MODEL_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_RELATIVE_DRAW_ORDER_METHOD,
                        RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                        false);
                super.visitVarInsn(Opcodes.ILOAD, 1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, unchanged);
            }
            default -> {}
        }
        super.visitInsn(Opcodes.ICONST_1);
        super.visitJumpInsn(Opcodes.GOTO, store);
        super.visitLabel(unchanged);
        super.visitInsn(Opcodes.ICONST_0);
        super.visitLabel(store);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal);
    }

    private void emitEntityRendererPrologue() {
        // baseLocal = changed (int), baseLocal + 1 = guardActive (int), baseLocal + 2 = guardPrev (Object)
        final Label unchanged = new Label();
        final Label guardFallback = new Label();
        final Label noGuard = new Label();
        rendererTryStart = new Label();

        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassSceneInvalidationTransformer.GET_RENDERER_METHOD,
                RenderPassSceneInvalidationTransformer.RENDERER_GETTER_DESC,
                false);
        super.visitVarInsn(Opcodes.ALOAD, 1);
        super.visitJumpInsn(Opcodes.IF_ACMPEQ, unchanged);

        // Renderer changed: changed = 1, guardActive = 0, guardPrev = null
        super.visitInsn(Opcodes.ICONST_1);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal);
        super.visitInsn(Opcodes.ICONST_0);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
        super.visitInsn(Opcodes.ACONST_NULL);
        super.visitVarInsn(Opcodes.ASTORE, baseLocal + 2);
        super.visitJumpInsn(Opcodes.GOTO, rendererTryStart);

        super.visitLabel(unchanged);
        super.visitInsn(Opcodes.ICONST_0);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal);
        super.visitVarInsn(Opcodes.ALOAD, 1);
        super.visitJumpInsn(Opcodes.IFNULL, noGuard);

        // oldRenderer == newRenderer && newRenderer != null: suppress nested internal_setRendererChanged()
        SlotBridgeEmitter.emitTypedConsult(
                mv,
                classVersion,
                RenderPassTraversalBridge.RENDERER_GUARD_BEGIN_PROPERTY,
                METHOD_HANDLE_OWNER,
                guardFallback);
        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                METHOD_HANDLE_OWNER,
                INVOKE_EXACT_METHOD,
                OBJECT_OBJECT_INVOKE_DESCRIPTOR,
                false);
        super.visitVarInsn(Opcodes.ASTORE, baseLocal + 2);
        super.visitInsn(Opcodes.ICONST_1);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
        super.visitJumpInsn(Opcodes.GOTO, rendererTryStart);

        super.visitLabel(guardFallback);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(noGuard);
        super.visitInsn(Opcodes.ICONST_0);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
        super.visitInsn(Opcodes.ACONST_NULL);
        super.visitVarInsn(Opcodes.ASTORE, baseLocal + 2);

        super.visitLabel(rendererTryStart);
    }

    private void emitEntitiesAddPrologue() {
        // baseLocal = changed (int), baseLocal + 1 = list, baseLocal + 2 = size, baseLocal + 3 = targetIdx
        // No-op when child != null && child.getParentEntity() == this.getOwnerEntity()
        // && size > 0 && targetIdx >= 0 && list.get(targetIdx) == child.
        final Label changed = new Label();
        final Label useEnd = new Label();
        final Label checkSlot = new Label();
        final Label done = new Label();

        super.visitVarInsn(Opcodes.ALOAD, 1);
        super.visitJumpInsn(Opcodes.IFNULL, changed);
        super.visitVarInsn(Opcodes.ALOAD, 1);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITY_OWNER,
                RenderPassSceneInvalidationTransformer.GET_PARENT_ENTITY_METHOD,
                RenderPassSceneInvalidationTransformer.ENTITY_GETTER_DESC,
                false);
        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITIES_OWNER,
                RenderPassSceneInvalidationTransformer.GET_OWNER_ENTITY_METHOD,
                RenderPassSceneInvalidationTransformer.ENTITY_GETTER_DESC,
                false);
        super.visitJumpInsn(Opcodes.IF_ACMPNE, changed);

        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITIES_OWNER,
                RenderPassSceneInvalidationTransformer.GET_LIST_METHOD,
                RenderPassSceneInvalidationTransformer.LIST_GETTER_DESC,
                false);
        super.visitVarInsn(Opcodes.ASTORE, baseLocal + 1);
        super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
        super.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_SIZE_METHOD, LIST_SIZE_DESCRIPTOR, true);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal + 2);
        super.visitVarInsn(Opcodes.ILOAD, baseLocal + 2);
        super.visitJumpInsn(Opcodes.IFLE, changed);

        super.visitVarInsn(Opcodes.ILOAD, 2);
        super.visitInsn(Opcodes.ICONST_M1);
        super.visitJumpInsn(Opcodes.IF_ICMPEQ, useEnd);
        super.visitVarInsn(Opcodes.ILOAD, 2);
        super.visitVarInsn(Opcodes.ILOAD, baseLocal + 2);
        super.visitJumpInsn(Opcodes.IF_ICMPGE, useEnd);
        super.visitVarInsn(Opcodes.ILOAD, 2);
        super.visitJumpInsn(Opcodes.IFLT, changed);
        super.visitVarInsn(Opcodes.ILOAD, 2);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal + 3);
        super.visitJumpInsn(Opcodes.GOTO, checkSlot);

        super.visitLabel(useEnd);
        super.visitVarInsn(Opcodes.ILOAD, baseLocal + 2);
        super.visitInsn(Opcodes.ICONST_1);
        super.visitInsn(Opcodes.ISUB);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal + 3);

        super.visitLabel(checkSlot);
        super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
        super.visitVarInsn(Opcodes.ILOAD, baseLocal + 3);
        super.visitMethodInsn(Opcodes.INVOKEINTERFACE, LIST_OWNER, LIST_GET_METHOD, LIST_GET_DESCRIPTOR, true);
        super.visitVarInsn(Opcodes.ALOAD, 1);
        super.visitJumpInsn(Opcodes.IF_ACMPNE, changed);

        super.visitInsn(Opcodes.ICONST_0);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal);
        super.visitJumpInsn(Opcodes.GOTO, done);

        super.visitLabel(changed);
        super.visitInsn(Opcodes.ICONST_1);
        super.visitVarInsn(Opcodes.ISTORE, baseLocal);

        super.visitLabel(done);
    }

    @Override
    public void visitInsn(final int opcode) {
        if (opcode == Opcodes.RETURN) {
            if (spec.guardTarget() == RenderPassSceneInvalidationTransformer.GuardTarget.ENTITY_RENDERER) {
                final Label afterGuardEnd = new Label();
                super.visitVarInsn(Opcodes.ILOAD, baseLocal + 1);
                super.visitJumpInsn(Opcodes.IFEQ, afterGuardEnd);
                super.visitInsn(Opcodes.ICONST_0);
                super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
                emitEndRendererGuard();
                super.visitLabel(afterGuardEnd);
            }

            switch (spec.guardTarget()) {
                case NONE -> emitInvalidation();
                case ENTITY_DISPOSE -> emitInvalidateDispose();
                case ENTITIES_REMOVE, ENTITIES_REMOVE_AT -> {
                    final Label skip = new Label();
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(
                            Opcodes.INVOKEVIRTUAL,
                            RenderPassTraversalTarget.ENTITIES_OWNER,
                            RenderPassSceneInvalidationTransformer.GET_SIZE_METHOD,
                            RenderPassSceneInvalidationTransformer.INT_GETTER_DESC,
                            false);
                    super.visitVarInsn(Opcodes.ILOAD, baseLocal);
                    super.visitJumpInsn(Opcodes.IF_ICMPEQ, skip);
                    emitInvalidation();
                    super.visitLabel(skip);
                }
                default -> {
                    final Label skip = new Label();
                    super.visitVarInsn(Opcodes.ILOAD, baseLocal);
                    super.visitJumpInsn(Opcodes.IFEQ, skip);
                    emitInvalidation();
                    super.visitLabel(skip);
                }
            }
        }
        super.visitInsn(opcode);
    }

    @Override
    public void visitFrame(
            final int type, final int numLocal, final Object[] local, final int numStack, final Object[] stack) {
        // Recomputed by ClassWriter.COMPUTE_FRAMES.
    }

    @Override
    public void visitMaxs(final int maxStack, final int maxLocals) {
        if (spec.guardTarget() == RenderPassSceneInvalidationTransformer.GuardTarget.ENTITY_RENDERER
                && rendererTryStart != null) {
            final Label tryEnd = new Label();
            final Label tryCatch = new Label();
            final Label rethrow = new Label();
            super.visitLabel(tryEnd);
            super.visitLabel(tryCatch);
            super.visitVarInsn(Opcodes.ASTORE, baseLocal + 3);
            super.visitVarInsn(Opcodes.ILOAD, baseLocal + 1);
            super.visitJumpInsn(Opcodes.IFEQ, rethrow);
            super.visitInsn(Opcodes.ICONST_0);
            super.visitVarInsn(Opcodes.ISTORE, baseLocal + 1);
            emitEndRendererGuard();
            super.visitLabel(rethrow);
            super.visitVarInsn(Opcodes.ALOAD, baseLocal + 3);
            super.visitInsn(Opcodes.ATHROW);
            super.visitTryCatchBlock(rendererTryStart, tryEnd, tryCatch, null);
        }
        super.visitMaxs(0, 0);
    }

    private void emitEndRendererGuard() {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitTypedConsult(
                mv, classVersion, RenderPassTraversalBridge.RENDERER_GUARD_END_PROPERTY, METHOD_HANDLE_OWNER, skip);
        super.visitVarInsn(Opcodes.ALOAD, baseLocal + 2);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, VOID_OBJECT_INVOKE_DESCRIPTOR, false);
        super.visitJumpInsn(Opcodes.GOTO, done);
        super.visitLabel(skip);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(done);
    }

    private void emitInvalidateDispose() {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitTypedConsult(
                mv, classVersion, RenderPassTraversalBridge.INVALIDATE_DISPOSE_PROPERTY, METHOD_HANDLE_OWNER, skip);
        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitVarInsn(Opcodes.ILOAD, baseLocal);
        super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, DISPOSE_INVOKE_DESCRIPTOR, false);
        super.visitJumpInsn(Opcodes.GOTO, done);
        super.visitLabel(skip);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(done);
    }

    private void emitInvalidation() {
        switch (spec.invalidationMode()) {
            case EPOCH_BUMP -> emitEpochBump();
            case ENTITY_THIS -> emitSingleObjectHandle(RenderPassTraversalBridge.INVALIDATE_ENTITY_PROPERTY, 0);
            case ENTITY_RENDERER_CHANGED ->
                emitSingleObjectHandle(RenderPassTraversalBridge.INVALIDATE_RENDERER_CHANGED_PROPERTY, 0);
            case ENTITIES_OWNER ->
                emitOwnerEntityInvalidation(
                        RenderPassTraversalTarget.ENTITIES_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_OWNER_ENTITY_METHOD);
            case COMPONENT_OWNER ->
                emitOwnerEntityInvalidation(
                        RenderPassTraversalTarget.COMPONENT_OWNER,
                        RenderPassSceneInvalidationTransformer.GET_ENTITY_METHOD);
            case ENTITIES_SET_PARENT -> emitParentChangeInvalidation();
            case ENTITY_DISPOSE -> emitInvalidateDispose();
        }
    }

    private void emitSingleObjectHandle(final String property, final int localIndex) {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitTypedConsult(mv, classVersion, property, METHOD_HANDLE_OWNER, skip);
        super.visitVarInsn(Opcodes.ALOAD, localIndex);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, VOID_OBJECT_INVOKE_DESCRIPTOR, false);
        super.visitJumpInsn(Opcodes.GOTO, done);
        super.visitLabel(skip);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(done);
    }

    private void emitOwnerEntityInvalidation(final String owner, final String getterMethod) {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitTypedConsult(
                mv, classVersion, RenderPassTraversalBridge.INVALIDATE_ENTITY_PROPERTY, METHOD_HANDLE_OWNER, skip);
        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                owner,
                getterMethod,
                RenderPassSceneInvalidationTransformer.ENTITY_GETTER_DESC,
                false);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT_METHOD, VOID_OBJECT_INVOKE_DESCRIPTOR, false);
        super.visitJumpInsn(Opcodes.GOTO, done);
        super.visitLabel(skip);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(done);
    }

    private void emitParentChangeInvalidation() {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitTypedConsult(
                mv,
                classVersion,
                RenderPassTraversalBridge.INVALIDATE_PARENT_CHANGE_PROPERTY,
                METHOD_HANDLE_OWNER,
                skip);
        super.visitVarInsn(Opcodes.ALOAD, baseLocal + 1);
        super.visitVarInsn(Opcodes.ALOAD, 1);
        super.visitVarInsn(Opcodes.ALOAD, 0);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                RenderPassTraversalTarget.ENTITIES_OWNER,
                RenderPassSceneInvalidationTransformer.GET_OWNER_ENTITY_METHOD,
                RenderPassSceneInvalidationTransformer.ENTITY_GETTER_DESC,
                false);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                METHOD_HANDLE_OWNER,
                INVOKE_EXACT_METHOD,
                PARENT_CHANGE_INVOKE_DESCRIPTOR,
                false);
        super.visitJumpInsn(Opcodes.GOTO, done);
        super.visitLabel(skip);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(done);
    }

    private void emitEpochBump() {
        final Label skip = new Label();
        final Label done = new Label();
        SlotBridgeEmitter.emitTypedConsult(mv, classVersion, spec.epochProperty(), ATOMIC_LONG_OWNER, skip);
        super.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                ATOMIC_LONG_OWNER,
                INCREMENT_AND_GET_METHOD,
                INCREMENT_AND_GET_DESCRIPTOR,
                false);
        super.visitInsn(Opcodes.POP2);
        super.visitJumpInsn(Opcodes.GOTO, done);
        super.visitLabel(skip);
        super.visitInsn(Opcodes.POP);
        super.visitLabel(done);
    }
}
