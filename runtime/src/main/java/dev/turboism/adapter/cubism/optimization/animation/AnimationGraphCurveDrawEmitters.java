package dev.turboism.adapter.cubism.optimization.animation;

import static dev.turboism.adapter.cubism.optimization.animation.AnimationMethodEmitters.*;

import dev.turboism.adapter.cubism.optimization.OptimizationAnimationHostNames;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Package-private ASM bytecode emitters for {@code GraphEditor.drawCurve} segment, handle, and
 * visible-dot rendering extracted from {@link AnimationMethodEmitters}.
 */
final class AnimationGraphCurveDrawEmitters {

    private AnimationGraphCurveDrawEmitters() {}

    static void emitProcessSegment(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final boolean drawPath,
            final int locIdx,
            final int locPts8,
            final int locP0,
            final int locP1,
            final int locX0,
            final int locY0,
            final int locX1,
            final int locY1,
            final int locInView,
            final int locC1X,
            final int locC1Y,
            final int locC2X,
            final int locC2Y,
            final int locDx,
            final int locH0,
            final int locH1,
            final int locH2,
            final int locH3) {
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitVarInsn(Opcodes.ASTORE, locP0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitVarInsn(Opcodes.ASTORE, locP1);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, locPts8);
        mv.visitVarInsn(Opcodes.ALOAD, locP0);
        mv.visitVarInsn(Opcodes.ALOAD, locP1);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "calcBezierController",
                "([FL" + AnimationAccelerationTarget.BEZIER_PT_OWNER + ";L"
                        + AnimationAccelerationTarget.BEZIER_PT_OWNER + ";)V",
                false);

        loadFloatAt(mv, locPts8, 0, locX0);
        loadFloatAt(mv, locPts8, 1, locY0);
        loadFloatAt(mv, locPts8, 6, locX1);
        loadFloatAt(mv, locPts8, 7, locY1);

        final Label segDone = new Label();
        if (drawPath) {
            final Label checkStraddle = new Label();
            final Label inViewTrue = new Label();
            final Label inViewReady = new Label();
            final Label afterMoveTo = new Label();

            mv.visitVarInsn(Opcodes.ALOAD, host.visibleRange());
            mv.visitVarInsn(Opcodes.FLOAD, locX0);
            mv.visitInsn(Opcodes.F2I);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, INT_RANGE_OWNER, INT_RANGE_CONTAINS, "(I)Z", false);
            mv.visitJumpInsn(Opcodes.IFNE, inViewTrue);
            mv.visitVarInsn(Opcodes.ALOAD, host.visibleRange());
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitInsn(Opcodes.F2I);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, INT_RANGE_OWNER, INT_RANGE_CONTAINS, "(I)Z", false);
            mv.visitJumpInsn(Opcodes.IFNE, inViewTrue);

            mv.visitVarInsn(Opcodes.FLOAD, locX0);
            mv.visitInsn(Opcodes.F2I);
            mv.visitVarInsn(Opcodes.ALOAD, host.visibleRange());
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL, INT_RANGE_OWNER, INT_RANGE_GET_START, "()Ljava/lang/Integer;", false);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, INTEGER_OWNER, INT_VALUE_METHOD, "()I", false);
            mv.visitJumpInsn(Opcodes.IF_ICMPGE, checkStraddle);
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitInsn(Opcodes.F2I);
            mv.visitVarInsn(Opcodes.ALOAD, host.visibleRange());
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, INT_RANGE_OWNER, INT_RANGE_GET_LAST, "()I", false);
            mv.visitJumpInsn(Opcodes.IF_ICMPGT, inViewTrue);

            mv.visitLabel(checkStraddle);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitJumpInsn(Opcodes.GOTO, inViewReady);
            mv.visitLabel(inViewTrue);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitLabel(inViewReady);
            mv.visitVarInsn(Opcodes.ISTORE, locInView);

            mv.visitVarInsn(Opcodes.ILOAD, locInView);
            mv.visitJumpInsn(Opcodes.IFEQ, afterMoveTo);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locX0);
            mv.visitVarInsn(Opcodes.FLOAD, locY0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "moveTo", "(FF)V", false);
            mv.visitLabel(afterMoveTo);
        } else {
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitVarInsn(Opcodes.ISTORE, locInView);
        }

        // Switch on curveType via GraphEditor$m.a[curveType.ordinal()].
        mv.visitVarInsn(Opcodes.ALOAD, host.sequence());
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.MUTABLE_SEQUENCE_OWNER,
                "getCurveTypes",
                "()L" + AnimationAccelerationTarget.ARRAY_LIST_OWNER + ";",
                false);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.ARRAY_LIST_OWNER,
                CURVE_TYPE_ARRAY_LIST_METHOD,
                "(I)Ljava/lang/Object;",
                false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, CURVE_TYPE_OWNER);
        mv.visitFieldInsn(
                Opcodes.GETSTATIC,
                AnimationAccelerationTarget.GRAPH_SWITCH_MAP_OWNER,
                AnimationAccelerationTarget.GRAPH_SWITCH_MAP_FIELD,
                "[I");
        mv.visitInsn(Opcodes.SWAP);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CURVE_TYPE_OWNER, "ordinal", "()I", false);
        mv.visitInsn(Opcodes.IALOAD);

        final Label caseBezier = new Label();
        final Label caseSmooth = new Label();
        final Label caseLinear = new Label();
        final Label caseStep = new Label();
        final Label caseInverseStep = new Label();
        mv.visitTableSwitchInsn(1, 5, segDone, caseBezier, caseSmooth, caseLinear, caseStep, caseInverseStep);

        // Case 1: BEZIER (path curve + optional selected handles)
        mv.visitLabel(caseBezier);
        loadFloatAt(mv, locPts8, 2, locC1X);
        loadFloatAt(mv, locPts8, 3, locC1Y);
        loadFloatAt(mv, locPts8, 4, locC2X);
        loadFloatAt(mv, locPts8, 5, locC2Y);
        if (drawPath) {
            final Label skipCurveTo = new Label();
            mv.visitVarInsn(Opcodes.ILOAD, locInView);
            mv.visitJumpInsn(Opcodes.IFEQ, skipCurveTo);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locC1X);
            mv.visitVarInsn(Opcodes.FLOAD, locC1Y);
            mv.visitVarInsn(Opcodes.FLOAD, locC2X);
            mv.visitVarInsn(Opcodes.FLOAD, locC2Y);
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitVarInsn(Opcodes.FLOAD, locY1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "curveTo", "(FFFFFF)V", false);
            mv.visitLabel(skipCurveTo);
        }
        // Record Bezier handles when editable and segment touches selected index (d == -1 or d == 0).
        mv.visitVarInsn(Opcodes.ILOAD, host.editable());
        mv.visitJumpInsn(Opcodes.IFEQ, segDone);
        mv.visitVarInsn(Opcodes.ILOAD, host.selectedIndex());
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitJumpInsn(Opcodes.IF_ICMPEQ, segDone);
        final Label tryZero = new Label();
        final Label storePair = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, host.selectedIndex());
        mv.visitInsn(Opcodes.ISUB);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, tryZero);
        mv.visitInsn(Opcodes.POP);
        mv.visitVarInsn(Opcodes.FLOAD, locX1);
        mv.visitVarInsn(Opcodes.FLOAD, locX0);
        mv.visitInsn(Opcodes.FSUB);
        mv.visitVarInsn(Opcodes.FSTORE, locDx);
        emitNewGraphHandle(mv, false, locX0, locY0, locC1X, locC1Y, locDx);
        mv.visitVarInsn(Opcodes.ASTORE, locH0);
        emitNewGraphHandle(mv, true, locX1, locY1, locC2X, locC2Y, locDx);
        mv.visitVarInsn(Opcodes.ASTORE, locH1);
        mv.visitJumpInsn(Opcodes.GOTO, segDone);

        mv.visitLabel(tryZero);
        mv.visitJumpInsn(Opcodes.IFNE, segDone);
        mv.visitLabel(storePair);
        mv.visitVarInsn(Opcodes.FLOAD, locX1);
        mv.visitVarInsn(Opcodes.FLOAD, locX0);
        mv.visitInsn(Opcodes.FSUB);
        mv.visitVarInsn(Opcodes.FSTORE, locDx);
        emitNewGraphHandle(mv, false, locX0, locY0, locC1X, locC1Y, locDx);
        mv.visitVarInsn(Opcodes.ASTORE, locH2);
        emitNewGraphHandle(mv, true, locX1, locY1, locC2X, locC2Y, locDx);
        mv.visitVarInsn(Opcodes.ASTORE, locH3);
        mv.visitJumpInsn(Opcodes.GOTO, segDone);

        // Case 2: SMOOTH
        mv.visitLabel(caseSmooth);
        if (drawPath) {
            loadFloatAt(mv, locPts8, 2, locC1X);
            loadFloatAt(mv, locPts8, 3, locC1Y);
            loadFloatAt(mv, locPts8, 4, locC2X);
            loadFloatAt(mv, locPts8, 5, locC2Y);
            mv.visitVarInsn(Opcodes.ILOAD, locInView);
            mv.visitJumpInsn(Opcodes.IFEQ, segDone);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locC1X);
            mv.visitVarInsn(Opcodes.FLOAD, locC1Y);
            mv.visitVarInsn(Opcodes.FLOAD, locC2X);
            mv.visitVarInsn(Opcodes.FLOAD, locC2Y);
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitVarInsn(Opcodes.FLOAD, locY1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "curveTo", "(FFFFFF)V", false);
        }
        mv.visitJumpInsn(Opcodes.GOTO, segDone);

        // Case 3: LINEAR
        mv.visitLabel(caseLinear);
        if (drawPath) {
            mv.visitVarInsn(Opcodes.ILOAD, locInView);
            mv.visitJumpInsn(Opcodes.IFEQ, segDone);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitVarInsn(Opcodes.FLOAD, locY1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "lineTo", "(FF)V", false);
        }
        mv.visitJumpInsn(Opcodes.GOTO, segDone);

        // Case 4: STEP
        mv.visitLabel(caseStep);
        if (drawPath) {
            mv.visitVarInsn(Opcodes.ILOAD, locInView);
            mv.visitJumpInsn(Opcodes.IFEQ, segDone);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitVarInsn(Opcodes.FLOAD, locY0);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "lineTo", "(FF)V", false);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitVarInsn(Opcodes.FLOAD, locY1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "lineTo", "(FF)V", false);
        }
        mv.visitJumpInsn(Opcodes.GOTO, segDone);

        // Case 5: INVERSE_STEP
        mv.visitLabel(caseInverseStep);
        if (drawPath) {
            mv.visitVarInsn(Opcodes.ILOAD, locInView);
            mv.visitJumpInsn(Opcodes.IFEQ, segDone);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locX0);
            mv.visitVarInsn(Opcodes.FLOAD, locY1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "lineTo", "(FF)V", false);
            mv.visitVarInsn(Opcodes.ALOAD, host.path());
            mv.visitVarInsn(Opcodes.FLOAD, locX1);
            mv.visitVarInsn(Opcodes.FLOAD, locY1);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, PATH2D_FLOAT_OWNER, "lineTo", "(FF)V", false);
        }

        mv.visitLabel(segDone);
    }

    private static void loadFloatAt(final MethodVisitor mv, final int arrLocal, final int index, final int outLocal) {
        mv.visitVarInsn(Opcodes.ALOAD, arrLocal);
        mv.visitIntInsn(Opcodes.BIPUSH, index);
        mv.visitInsn(Opcodes.FALOAD);
        mv.visitVarInsn(Opcodes.FSTORE, outLocal);
    }

    private static void emitNewGraphHandle(
            final MethodVisitor mv,
            final boolean isEnd,
            final int locX,
            final int locY,
            final int locCX,
            final int locCY,
            final int locDx) {
        mv.visitTypeInsn(Opcodes.NEW, AnimationAccelerationTarget.GRAPH_HANDLE_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitInsn(isEnd ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.FLOAD, locX);
        mv.visitVarInsn(Opcodes.FLOAD, locY);
        mv.visitVarInsn(Opcodes.FLOAD, locCX);
        mv.visitVarInsn(Opcodes.FLOAD, locCY);
        mv.visitVarInsn(Opcodes.FLOAD, locDx);
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, FLOAT_BOX_OWNER, FLOAT_VALUE_OF_METHOD, FLOAT_VALUE_OF_DESC, false);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitIntInsn(Opcodes.BIPUSH, DEFAULT_HANDLE_BITMASK);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL,
                AnimationAccelerationTarget.GRAPH_HANDLE_OWNER,
                "<init>",
                "(ZFFFFLjava/lang/Float;Ljava/lang/Float;ILkotlin/jvm/internal/DefaultConstructorMarker;)V",
                false);
    }

    static void emitLastPointTail(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final int locLastPt,
            final int locWidth,
            final int locX,
            final int locY) {
        final Label done = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitMethodInsn(Opcodes.INVOKESTATIC, ARRAYS_KT_OWNER, LAST_OR_NULL_METHOD, LAST_OR_NULL_DESC, false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, AnimationAccelerationTarget.BEZIER_PT_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitJumpInsn(Opcodes.IFNULL, done);
        mv.visitVarInsn(Opcodes.ASTORE, locLastPt);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(
                Opcodes.GETFIELD,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "paintComp",
                "L" + CUSTOM_PAINT_COMP_OWNER + ";");
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CUSTOM_PAINT_COMP_OWNER, "getWidth", "()I", false);
        mv.visitVarInsn(Opcodes.ISTORE, locWidth);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, locLastPt);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
        mv.visitVarInsn(Opcodes.FSTORE, locX);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, locLastPt);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.BEZIER_PT_OWNER,
                "getAnchor$cubism",
                "()L" + AnimationAccelerationTarget.SEQ_PT_OWNER + ";",
                false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.SEQ_PT_OWNER, "getDoubleValue", "()D", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineY", "(D)F", false);
        mv.visitVarInsn(Opcodes.FSTORE, locY);

        // Preserve exact original host check: y < width draws tail across remaining graph width.
        mv.visitVarInsn(Opcodes.FLOAD, locY);
        mv.visitVarInsn(Opcodes.ILOAD, locWidth);
        mv.visitInsn(Opcodes.I2F);
        mv.visitInsn(Opcodes.FCMPL);
        final Label skipDraw = new Label();
        mv.visitJumpInsn(Opcodes.IFGE, skipDraw);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.FLOAD, locX);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.FLOAD, locY);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ILOAD, locWidth);
        mv.visitVarInsn(Opcodes.FLOAD, locY);
        mv.visitInsn(Opcodes.F2I);
        mv.visitLdcInsn(CURVE_STROKE_WIDTH);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_INT4_FLOAT_VOID_METHOD_A,
                "(IIIIF)V",
                false);
        mv.visitJumpInsn(Opcodes.GOTO, skipDraw);

        mv.visitLabel(done);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(skipDraw);
    }

    static void emitDrawSingleHandle(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final int locHandle,
            final int locAx,
            final int locAy,
            final int locHx,
            final int locHy) {
        final Label skip = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, locHandle);
        mv.visitJumpInsn(Opcodes.IFNULL, skip);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, locHandle);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "overlappingPointsGuard",
                "(L" + AnimationAccelerationTarget.GRAPH_HANDLE_OWNER + ";)L"
                        + AnimationAccelerationTarget.GRAPH_HANDLE_OWNER + ";",
                false);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.GRAPH_HANDLE_OWNER,
                AnimationAccelerationTarget.GRAPH_HANDLE_ANCHOR_X_METHOD,
                "()F",
                false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locAx);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.GRAPH_HANDLE_OWNER,
                AnimationAccelerationTarget.GRAPH_HANDLE_ANCHOR_Y_METHOD,
                "()F",
                false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locAy);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.GRAPH_HANDLE_OWNER,
                AnimationAccelerationTarget.GRAPH_HANDLE_POSITION_X_METHOD,
                "()F",
                false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locHx);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.GRAPH_HANDLE_OWNER,
                AnimationAccelerationTarget.GRAPH_HANDLE_POSITION_Y_METHOD,
                "()F",
                false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locHy);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ILOAD, locAx);
        mv.visitVarInsn(Opcodes.ILOAD, locAy);
        mv.visitVarInsn(Opcodes.ILOAD, locHx);
        mv.visitVarInsn(Opcodes.ILOAD, locHy);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_INT4_VOID_METHOD_A,
                "(IIII)V",
                false);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ILOAD, locHx);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ILOAD, locHy);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitIntInsn(Opcodes.BIPUSH, HANDLE_BOX_SIZE);
        mv.visitIntInsn(Opcodes.BIPUSH, HANDLE_BOX_SIZE);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_INT4_VOID_METHOD_F,
                "(IIII)V",
                false);
        mv.visitLabel(skip);
    }

    static void emitDrawVisibleDot(
            final MethodVisitor mv,
            final int classVersion,
            final DrawCurveHostSlots host,
            final GraphDrawCurveShape shape,
            final int locIdx,
            final int locFirst,
            final int locLast,
            final int locPt,
            final int locPx,
            final int locPy,
            final int locTx,
            final int locTy,
            final int locSel,
            final int locVal,
            final int locTextY,
            final int locDispVal,
            final int locFmtStr,
            final int locLblStr,
            final int locDfTmp,
            final int locDfValTmp,
            final Label dotNext) {
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitVarInsn(Opcodes.ASTORE, locPt);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, locPt);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locPx);

        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitVarInsn(Opcodes.ILOAD, locFirst);
        mv.visitJumpInsn(Opcodes.IF_ICMPLT, dotNext);
        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitVarInsn(Opcodes.ILOAD, locLast);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, dotNext);

        mv.visitVarInsn(Opcodes.ALOAD, locPt);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.BEZIER_PT_OWNER,
                "getAnchor$cubism",
                "()L" + AnimationAccelerationTarget.SEQ_PT_OWNER + ";",
                false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.SEQ_PT_OWNER, "getDoubleValue", "()D", false);
        mv.visitVarInsn(Opcodes.DSTORE, locVal);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.DLOAD, locVal);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineY", "(D)F", false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locPy);

        final Label notSel = new Label();
        final Label selReady = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, host.selectedIndex());
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitJumpInsn(Opcodes.IF_ICMPNE, notSel);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitJumpInsn(Opcodes.GOTO, selReady);
        mv.visitLabel(notSel);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitLabel(selReady);
        mv.visitVarInsn(Opcodes.ISTORE, locSel);

        final Label dotUnselected = new Label();
        final Label afterDot = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locSel);
        mv.visitJumpInsn(Opcodes.IFEQ, dotUnselected);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitFieldInsn(
                Opcodes.GETSTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "color_selectedDot",
                "L" + CCOLOR_OWNER + ";");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_COLOR_METHOD_B,
                "(L" + CCOLOR_OWNER + ";)V",
                false);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ILOAD, locPy);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitIntInsn(Opcodes.BIPUSH, HANDLE_BOX_SIZE);
        mv.visitIntInsn(Opcodes.BIPUSH, HANDLE_BOX_SIZE);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_INT4_VOID_METHOD_C,
                "(IIII)V",
                false);

        mv.visitTypeInsn(Opcodes.NEW, AWT_POINT_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitVarInsn(Opcodes.ILOAD, locPy);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, AWT_POINT_OWNER, "<init>", "(II)V", false);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedDotPoint());
        mv.visitJumpInsn(Opcodes.GOTO, afterDot);

        mv.visitLabel(dotUnselected);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ALOAD, host.pointColorReceiver());
        mv.visitVarInsn(Opcodes.ALOAD, host.pointColorArg());
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.pointHelperArg());
        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitVarInsn(Opcodes.ILOAD, locPy);
        mv.visitVarInsn(Opcodes.ALOAD, locPt);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "drawCurve$getPointColor",
                shape.getPointColorDescriptor(),
                false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_COLOR_METHOD_B,
                "(L" + CCOLOR_OWNER + ";)V",
                false);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ILOAD, locPy);
        mv.visitInsn(Opcodes.ICONST_3);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitIntInsn(Opcodes.BIPUSH, HANDLE_BOX_SIZE);
        mv.visitIntInsn(Opcodes.BIPUSH, HANDLE_BOX_SIZE);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_INT4_VOID_METHOD_F,
                "(IIII)V",
                false);

        mv.visitLabel(afterDot);
        final Label drawText = new Label();
        mv.visitFieldInsn(
                Opcodes.GETSTATIC, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "enableShowKeyframesValue", "Z");
        mv.visitJumpInsn(Opcodes.IFNE, drawText);
        mv.visitFieldInsn(
                Opcodes.GETSTATIC, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "enableDisplayAttributeName", "Z");
        mv.visitJumpInsn(Opcodes.IFEQ, dotNext);

        mv.visitLabel(drawText);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ALOAD, host.textColorArg());
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.pointHelperArg());
        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitVarInsn(Opcodes.ILOAD, locPy);
        mv.visitVarInsn(Opcodes.ALOAD, locPt);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitVarInsn(Opcodes.ILOAD, locSel);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "drawCurve$getPointTextColor",
                shape.getPointTextColorDescriptor(),
                false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_COLOR_METHOD_B,
                "(L" + CCOLOR_OWNER + ";)V",
                false);

        final Label aboveText = new Label();
        final Label textYReady = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, host.sequence());
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "drawCurve$getValueTextVerticalPosition",
                "(L" + AnimationAccelerationTarget.MUTABLE_SEQUENCE_OWNER + ";I)I",
                false);
        mv.visitJumpInsn(Opcodes.IFGE, aboveText);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_FONT_METHOD_J,
                "()L" + CFONT_OWNER + ";",
                false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CFONT_OWNER, "getSize", "()F", false);
        mv.visitLdcInsn(TEXT_Y_OFFSET_POS);
        mv.visitInsn(Opcodes.FADD);
        mv.visitJumpInsn(Opcodes.GOTO, textYReady);
        mv.visitLabel(aboveText);
        mv.visitLdcInsn(TEXT_Y_OFFSET_NEG);
        mv.visitLabel(textYReady);
        mv.visitVarInsn(Opcodes.FSTORE, locTextY);

        mv.visitFieldInsn(
                Opcodes.GETSTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "Companion",
                "L" + AnimationAccelerationTarget.GRAPH_EDITOR_OWNER
                        + OptimizationAnimationHostNames.GRAPH_EDITOR_CLASS_DESCRIPTOR_SUFFIX);
        mv.visitVarInsn(Opcodes.ALOAD, host.movieInfo());
        mv.visitVarInsn(Opcodes.DLOAD, locVal);
        mv.visitVarInsn(Opcodes.FLOAD, host.scaleFactor());
        mv.visitInsn(Opcodes.F2D);
        mv.visitInsn(Opcodes.DMUL);
        mv.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER
                        + OptimizationAnimationHostNames.GRAPH_EDITOR_MOVIE_INFO_CLASS_SUFFIX,
                OptimizationAnimationHostNames.GRAPH_EDITOR_MOVIE_INFO_METHOD_A,
                "(L" + AnimationAccelerationTarget.GRAPH_EDITOR_OWNER
                        + OptimizationAnimationHostNames.GRAPH_EDITOR_MOVIE_INFO_CLASS_DESCRIPTOR_CONTINUATION
                        + AnimationAccelerationTarget.MOVIE_INFO_OWNER + ";D)D",
                false);
        mv.visitVarInsn(Opcodes.DSTORE, locDispVal);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(
                Opcodes.GETFIELD,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                AnimationAccelerationTarget.GRAPH_DECIMAL_FORMAT_FIELD,
                "L" + DECIMAL_FORMAT_OWNER + ";");
        mv.visitVarInsn(Opcodes.DLOAD, locDispVal);
        emitDecimalFormatCall(mv, classVersion, locDfTmp, locDfValTmp);
        mv.visitVarInsn(Opcodes.ASTORE, locFmtStr);

        mv.visitLdcInsn(EMPTY_STRING);
        mv.visitVarInsn(Opcodes.ASTORE, locLblStr);
        final Label skipAttrName = new Label();
        mv.visitFieldInsn(
                Opcodes.GETSTATIC, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, FIELD_SHOW_ATTR_NAME, BOOL_DESC);
        mv.visitJumpInsn(Opcodes.IFEQ, skipAttrName);
        mv.visitVarInsn(Opcodes.ALOAD, locLblStr);
        mv.visitVarInsn(Opcodes.ALOAD, host.attrName());
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STRING_OWNER, METHOD_CONCAT, STRING_STRING_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, locLblStr);
        mv.visitLabel(skipAttrName);

        final Label skipKeyVal = new Label();
        final Label skipSpace = new Label();
        mv.visitFieldInsn(
                Opcodes.GETSTATIC, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, FIELD_SHOW_KF_VALUE, BOOL_DESC);
        mv.visitJumpInsn(Opcodes.IFEQ, skipKeyVal);
        mv.visitVarInsn(Opcodes.ALOAD, locLblStr);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STRING_OWNER, METHOD_IS_EMPTY, BOOL_VOID_DESC, false);
        mv.visitJumpInsn(Opcodes.IFNE, skipSpace);
        mv.visitVarInsn(Opcodes.ALOAD, locLblStr);
        mv.visitLdcInsn(SINGLE_SPACE);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STRING_OWNER, METHOD_CONCAT, STRING_STRING_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, locLblStr);
        mv.visitLabel(skipSpace);
        mv.visitVarInsn(Opcodes.ALOAD, locLblStr);
        mv.visitVarInsn(Opcodes.ALOAD, locFmtStr);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, STRING_OWNER, METHOD_CONCAT, STRING_STRING_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, locLblStr);
        mv.visitLabel(skipKeyVal);

        mv.visitVarInsn(Opcodes.ILOAD, locPx);
        mv.visitIntInsn(Opcodes.BIPUSH, LABEL_OFFSET_X);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locTx);
        mv.visitVarInsn(Opcodes.ILOAD, locPy);
        mv.visitInsn(Opcodes.I2F);
        mv.visitVarInsn(Opcodes.FLOAD, locTextY);
        mv.visitInsn(Opcodes.FADD);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ISTORE, locTy);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ALOAD, locLblStr);
        mv.visitVarInsn(Opcodes.ILOAD, locTx);
        mv.visitInsn(Opcodes.I2F);
        mv.visitVarInsn(Opcodes.ILOAD, locTy);
        mv.visitInsn(Opcodes.I2F);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, GRAPHICS_WRAPPER_OWNER, DRAW_TEXT_METHOD, VOID_STRING_FF_DESC, false);

        mv.visitVarInsn(Opcodes.ILOAD, locSel);
        mv.visitJumpInsn(Opcodes.IFEQ, dotNext);
        mv.visitVarInsn(Opcodes.ALOAD, locLblStr);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedLabelText());
        mv.visitTypeInsn(Opcodes.NEW, AWT_POINT_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ILOAD, locTx);
        mv.visitVarInsn(Opcodes.ILOAD, locTy);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, AWT_POINT_OWNER, CONSTRUCTOR_NAME, VOID_II_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedLabelPoint());
    }

    record DrawCurveHostSlots(
            int graphicsWrapper,
            int sequence,
            int path,
            int points,
            int visibleRange,
            int editable,
            int scaleFactor,
            int curveColor,
            int pointColorArg,
            int textColorArg,
            int attrName,
            int movieInfo,
            int pointHelperArg,
            int pointColorReceiver,
            int selectedIndex,
            int selectedLabelPoint,
            int selectedLabelText,
            int selectedDotPoint) {

        static DrawCurveHostSlots from(final BytecodeContractTable.MethodContract contract) {
            return new DrawCurveHostSlots(
                    contract.hostSlot("graphicsWrapper"),
                    contract.hostSlot("sequence"),
                    contract.hostSlot("path"),
                    contract.hostSlot("points"),
                    contract.hostSlot("visibleRange"),
                    contract.hostSlot("editable"),
                    contract.hostSlot("scaleFactor"),
                    contract.hostSlot("curveColor"),
                    contract.hostSlot("pointColorArg"),
                    contract.hostSlot("textColorArg"),
                    contract.hostSlot("attrName"),
                    contract.hostSlot("movieInfo"),
                    contract.hostSlot("pointHelperArg"),
                    contract.hostSlot("pointColorReceiver"),
                    contract.hostSlot("selectedIndex"),
                    contract.hostSlot("selectedLabelPoint"),
                    contract.hostSlot("selectedLabelText"),
                    contract.hostSlot("selectedDotPoint"));
        }
    }
}
