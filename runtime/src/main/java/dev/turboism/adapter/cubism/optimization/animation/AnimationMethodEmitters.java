package dev.turboism.adapter.cubism.optimization.animation;

import static dev.turboism.adapter.cubism.optimization.animation.AnimationGraphCurveDrawEmitters.*;

import dev.turboism.adapter.cubism.optimization.DynamicLocalAllocator;
import dev.turboism.adapter.cubism.optimization.OptimizationAnimationHostNames;
import dev.turboism.adapter.cubism.optimization.SlotBridgeEmitter;
import dev.turboism.adapter.cubism.optimization.animation.AnimationGraphCurveDrawEmitters.DrawCurveHostSlots;
import dev.turboism.mapping.verification.BytecodeContractTable;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Emits allocation-free bytecode fast paths for Cubism animation evaluation and EDT painting.
 *
 * <p>Every emitter consults {@link AnimationAccelerationBridge} slots before choosing a fast path
 * and falls back cleanly to unmodified Cubism bytecode when disabled or unbound.</p>
 */
final class AnimationMethodEmitters {

    static final String METHOD_HANDLE_OWNER = "java/lang/invoke/MethodHandle";
    static final String INVOKE_EXACT = "invokeExact";
    static final String THROWABLE_OWNER = "java/lang/Throwable";
    static final String INTRINSICS_OWNER = "kotlin/jvm/internal/Intrinsics";
    static final String CHECK_NOT_NULL_METHOD = "checkNotNull";
    static final String CHECK_NOT_NULL_OBJ_DESC = "(Ljava/lang/Object;)V";
    static final String ARRAYS_KT_OWNER = "kotlin/collections/ArraysKt";
    static final String GET_OR_NULL_METHOD = "getOrNull";
    static final String GET_OR_NULL_DESC = "([Ljava/lang/Object;I)Ljava/lang/Object;";
    static final String LAST_OR_NULL_METHOD = "lastOrNull";
    static final String LAST_OR_NULL_DESC = "([Ljava/lang/Object;)Ljava/lang/Object;";
    static final String FLOAT_BOX_OWNER = "java/lang/Float";
    static final String FLOAT_VALUE_OF_METHOD = "valueOf";
    static final String FLOAT_VALUE_OF_DESC = "(F)Ljava/lang/Float;";
    static final String INT_RANGE_OWNER = "kotlin/ranges/IntRange";
    static final String INT_RANGE_GET_FIRST = "getFirst";
    static final String INT_RANGE_GET_LAST = "getLast";
    static final String INT_RANGE_GET_START = "getStart";
    static final String INT_RANGE_CONTAINS = "contains";
    static final String INTEGER_OWNER = "java/lang/Integer";
    static final String INT_VALUE_METHOD = "intValue";
    static final String PATH2D_FLOAT_OWNER = "java/awt/geom/Path2D$Float";
    static final String BASIC_STROKE_OWNER = "java/awt/BasicStroke";
    static final String STROKE_OWNER = "java/awt/Stroke";
    static final String SHAPE_OWNER = "java/awt/Shape";
    static final String GRAPHICS_WRAPPER_OWNER = OptimizationAnimationHostNames.GRAPHICS_WRAPPER_OWNER;
    static final String CCOLOR_OWNER = "com/live2d/type/CColor";
    static final String CFONT_OWNER = "com/live2d/type/CFont";
    static final String AWT_POINT_OWNER = "java/awt/Point";
    static final String CUSTOM_PAINT_COMP_OWNER = "com/live2d/ui/control/CCustomPaintComponent";
    static final String TRACK_INSTANCE_BASE_OWNER = "com/live2d/cubism/doc/animation/movie/track/ICMvTrack_Instance";
    static final String MODEL_OWNER = "com/live2d/cubism/doc/model/CModel";
    static final String PARAM_SET_OWNER = "com/live2d/cubism/doc/model/param/CParameterSet";
    static final String CURVE_TYPE_OWNER = AnimationAccelerationTarget.CURVE_TYPE_OWNER;
    static final String CURVE_TYPE_ARRAY_LIST_METHOD = "get";
    static final String FUNCTION1_OWNER = "kotlin/jvm/functions/Function1";
    static final String BOOLEAN_BOX_OWNER = "java/lang/Boolean";
    static final String BOOLEAN_VALUE_METHOD = "booleanValue";
    static final String SCENE_SOURCE_OWNER = "com/live2d/cubism/doc/animation/CSceneSource";
    static final String CORE_TIMELINE_INFO_OWNER = OptimizationAnimationHostNames.CORE_TIMELINE_INFO_OWNER;

    static final String DECIMAL_FORMAT_OWNER = "java/text/DecimalFormat";
    static final String DECIMAL_FORMAT_METHOD = "format";
    static final String DECIMAL_FORMAT_DESC = "(D)Ljava/lang/String;";
    static final String SUBFRAME_MH_DESC = "(IIZ)Ljava/lang/String;";
    static final String TIMECODE_MH_DESC = "(IZLjava/lang/String;)Ljava/lang/String;";
    static final String FRAME_PAD_MH_DESC = "(IZ)Ljava/lang/String;";
    static final String RULER_TIMECODE_MH_DESC = "(IIZLjava/lang/String;)Ljava/lang/String;";
    static final String RULER_FRAME_MH_DESC = "(I)Ljava/lang/String;";
    static final String DECIMAL_MH_DESC = "(Ljava/text/DecimalFormat;D)Ljava/lang/String;";

    static final int DRAW_CURVE_ARRAY_LEN = 8;
    static final int HANDLE_BOX_SIZE = 6;
    static final int LABEL_OFFSET_X = 5;
    static final float CURVE_STROKE_WIDTH = 2.0f;
    static final float TEXT_Y_OFFSET_POS = 4.0f;
    static final float TEXT_Y_OFFSET_NEG = -4.0f;
    static final int DEFAULT_HANDLE_BITMASK = 64;
    static final String EMPTY_STRING = "";
    static final String SINGLE_SPACE = " ";
    static final String CONSTRUCTOR_NAME = "<init>";
    static final String BOOL_DESC = "Z";
    static final String VOID_II_DESC = "(II)V";
    static final String VOID_STRING_FF_DESC = "(Ljava/lang/String;FF)V";
    static final String INT_VOID_DESC = "()I";
    static final String BOOL_VOID_DESC = "()Z";
    static final String STRING_STRING_DESC = "(Ljava/lang/String;)Ljava/lang/String;";
    static final String FIELD_SINGLETON_A = OptimizationAnimationHostNames.FIELD_SINGLETON_A;
    static final String FIELD_SHOW_KF_VALUE = "enableShowKeyframesValue";
    static final String FIELD_SHOW_ATTR_NAME = "enableDisplayAttributeName";
    static final String METHOD_IS_EMPTY = "isEmpty";
    static final String METHOD_CONCAT = "concat";
    static final String STRING_OWNER = "java/lang/String";
    static final String COMPARE_STUB_A = OptimizationAnimationHostNames.COMPARE_STUB_A;
    static final String DRAW_LINE_METHOD = OptimizationAnimationHostNames.DRAW_LINE_METHOD;
    static final String DRAW_TEXT_METHOD = OptimizationAnimationHostNames.DRAW_TEXT_METHOD;
    static final String DRAW_COLOR_METHOD = OptimizationAnimationHostNames.DRAW_COLOR_METHOD;
    static final String DRAW_SHAPE_METHOD = OptimizationAnimationHostNames.DRAW_SHAPE_METHOD;
    static final String DRAW_STROKE_METHOD = OptimizationAnimationHostNames.DRAW_STROKE_METHOD;
    static final String DRAW_FILL_RECT_METHOD = OptimizationAnimationHostNames.DRAW_FILL_RECT_METHOD;
    static final String DRAW_RECT_METHOD = OptimizationAnimationHostNames.DRAW_RECT_METHOD;
    static final String FONT_QUERY_METHOD = OptimizationAnimationHostNames.FONT_QUERY_METHOD;

    private AnimationMethodEmitters() {}

    /** Emits active-gate check targeting {@code fallback} when disabled or unbridged. */
    static void emitActiveGate(final MethodVisitor mv, final int classVersion, final Label fallback) {
        final Label popAndFallback = new Label();
        final Label active = new Label();
        SlotBridgeEmitter.emitPredicateConsult(
                mv, classVersion, AnimationAccelerationBridge.ACTIVE_PROPERTY, popAndFallback);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        SlotBridgeEmitter.emitTest(mv);
        mv.visitJumpInsn(Opcodes.IFNE, active);
        mv.visitJumpInsn(Opcodes.GOTO, fallback);
        mv.visitLabel(popAndFallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, fallback);
        mv.visitLabel(active);
    }

    /** Emits guarded {@link MethodHandle} invocation returning a {@code String} with fallback label. */
    static void emitSubframeFastPath(
            final MethodVisitor mv, final int classVersion, final boolean negateNegative, final Label fallback) {
        final Label popAndFallback = new Label();
        emitActiveGate(mv, classVersion, fallback);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.SUBFRAME_FORMAT_PROPERTY, popAndFallback);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                "getDisplayTimeSubFrame",
                "(I)I",
                false);
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.MOVIE_INFO_OWNER, "getFpsInt", "()I", false);
        mv.visitInsn(negateNegative ? Opcodes.ICONST_1 : Opcodes.ICONST_0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, SUBFRAME_MH_DESC, false);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitLabel(popAndFallback);
        mv.visitInsn(Opcodes.POP);
    }

    /** Emits fast path replacing {@code DecimalFormat.format(D)} using thread-local cache. */
    static void emitDecimalFormatCall(
            final MethodVisitor mv, final int classVersion, final int tmpDfLocal, final int tmpDoubleLocal) {
        final Label fallback = new Label();
        final Label popFallback = new Label();
        final Label done = new Label();
        mv.visitVarInsn(Opcodes.DSTORE, tmpDoubleLocal);
        mv.visitVarInsn(Opcodes.ASTORE, tmpDfLocal);
        emitActiveGate(mv, classVersion, fallback);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.DECIMAL_FORMAT_PROPERTY, popFallback);
        mv.visitVarInsn(Opcodes.ALOAD, tmpDfLocal);
        mv.visitVarInsn(Opcodes.DLOAD, tmpDoubleLocal);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, DECIMAL_MH_DESC, false);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(popFallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(fallback);
        mv.visitVarInsn(Opcodes.ALOAD, tmpDfLocal);
        mv.visitVarInsn(Opcodes.DLOAD, tmpDoubleLocal);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, DECIMAL_FORMAT_OWNER, DECIMAL_FORMAT_METHOD, DECIMAL_FORMAT_DESC, false);
        mv.visitLabel(done);
    }

    /** Emits fast path for timeline status bar timecode + zero-padded frame formatting. */
    static void emitTimelineStatusTimecodeFastPath(
            final MethodVisitor mv,
            final int classVersion,
            final UtilsTimecodeShape shape,
            final DynamicLocalAllocator locals,
            final Label fallback) {
        final Label popTc = new Label();
        final Label popPad = new Label();
        final Label nullScene = new Label();
        final int locScene = locals.allocateRef();
        final int locMovie = locals.allocateRef();
        final int locFrame = locals.allocateInt();
        final int locSec = locals.allocateInt();
        final int locSub = locals.allocateRef();
        final int locIsNeg = locals.allocateInt();
        final int locTcHandle = locals.allocateRef();
        final int locPadHandle = locals.allocateRef();
        final int locTimeStr = locals.allocateRef();
        final int locFrameStr = locals.allocateRef();

        emitActiveGate(mv, classVersion, fallback);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.TIMECODE_PREFIX_PROPERTY, popTc);
        mv.visitVarInsn(Opcodes.ASTORE, locTcHandle);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.FRAME_PAD_PROPERTY, popPad);
        mv.visitVarInsn(Opcodes.ASTORE, locPadHandle);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                shape.utilsOwner(),
                shape.sceneMethod(),
                "()L" + SCENE_SOURCE_OWNER + ";",
                false);
        mv.visitInsn(Opcodes.DUP);
        mv.visitJumpInsn(Opcodes.IFNULL, nullScene);
        mv.visitVarInsn(Opcodes.ASTORE, locScene);

        mv.visitVarInsn(Opcodes.ALOAD, locScene);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                SCENE_SOURCE_OWNER,
                "getMovieInfo",
                "()L" + AnimationAccelerationTarget.MOVIE_INFO_OWNER + ";",
                false);
        mv.visitVarInsn(Opcodes.ASTORE, locMovie);

        mv.visitVarInsn(Opcodes.ALOAD, locScene);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                SCENE_SOURCE_OWNER,
                "getTimelineInfo",
                "()L" + CORE_TIMELINE_INFO_OWNER + ";",
                false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, CORE_TIMELINE_INFO_OWNER, shape.timelineFrameMethod(), "()I", false);
        mv.visitVarInsn(Opcodes.ISTORE, locFrame);

        mv.visitVarInsn(Opcodes.ALOAD, locMovie);
        mv.visitVarInsn(Opcodes.ILOAD, locFrame);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                "getDisplayTimeSec",
                "(I)I",
                false);
        mv.visitVarInsn(Opcodes.ISTORE, locSec);

        mv.visitVarInsn(Opcodes.ALOAD, locMovie);
        mv.visitVarInsn(Opcodes.ILOAD, locFrame);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.MOVIE_INFO_OWNER,
                AnimationAccelerationTarget.getDisplaySubframeMethod(),
                AnimationAccelerationTarget.getDisplaySubframeDescriptor(),
                false);
        mv.visitVarInsn(Opcodes.ASTORE, locSub);

        if (shape.supportsNegative()) {
            final Label notNeg = new Label();
            final Label negReady = new Label();
            mv.visitVarInsn(Opcodes.ILOAD, locFrame);
            mv.visitJumpInsn(Opcodes.IFGE, notNeg);
            mv.visitInsn(Opcodes.ICONST_1);
            mv.visitJumpInsn(Opcodes.GOTO, negReady);
            mv.visitLabel(notNeg);
            mv.visitInsn(Opcodes.ICONST_0);
            mv.visitLabel(negReady);
        } else {
            mv.visitInsn(Opcodes.ICONST_0);
        }
        mv.visitVarInsn(Opcodes.ISTORE, locIsNeg);

        mv.visitVarInsn(Opcodes.ALOAD, locTcHandle);
        mv.visitVarInsn(Opcodes.ILOAD, locSec);
        mv.visitVarInsn(Opcodes.ILOAD, locIsNeg);
        mv.visitVarInsn(Opcodes.ALOAD, locSub);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, TIMECODE_MH_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, locTimeStr);

        mv.visitVarInsn(Opcodes.ALOAD, locPadHandle);
        mv.visitVarInsn(Opcodes.ALOAD, locMovie);
        mv.visitVarInsn(Opcodes.ILOAD, locFrame);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.MOVIE_INFO_OWNER, "getDisplayFrame", "(I)I", false);
        mv.visitVarInsn(Opcodes.ILOAD, locIsNeg);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, FRAME_PAD_MH_DESC, false);
        mv.visitVarInsn(Opcodes.ASTORE, locFrameStr);

        mv.visitFieldInsn(
                Opcodes.GETSTATIC,
                shape.logOwner(),
                OptimizationAnimationHostNames.LOG_FIELD_A,
                "L" + shape.logOwner() + ";");
        mv.visitTypeInsn(Opcodes.NEW, shape.lambdaOwner());
        mv.visitInsn(Opcodes.DUP);
        mv.visitVarInsn(Opcodes.ALOAD, locTimeStr);
        mv.visitVarInsn(Opcodes.ALOAD, locFrameStr);
        mv.visitMethodInsn(
                Opcodes.INVOKESPECIAL, shape.lambdaOwner(), "<init>", "(Ljava/lang/String;Ljava/lang/String;)V", false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, "kotlin/jvm/functions/Function0");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                shape.logOwner(),
                OptimizationAnimationHostNames.LOG_METHOD_C,
                "(Lkotlin/jvm/functions/Function0;)V",
                false);
        mv.visitInsn(Opcodes.RETURN);

        mv.visitLabel(nullScene);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);

        mv.visitLabel(popPad);
        mv.visitInsn(Opcodes.POP);
        mv.visitJumpInsn(Opcodes.GOTO, fallback);

        mv.visitLabel(popTc);
        mv.visitInsn(Opcodes.POP);
    }

    /** Emits indexed {@code CArrayList} loop replacing iterator allocation in {@code CMvTrack_Group_Instance}. */
    static void emitGroupIndexedLoop(
            final MethodVisitor mv,
            final int classVersion,
            final AnimationAccelerationTarget target,
            final boolean forFa,
            final DynamicLocalAllocator locals,
            final Label exitLabel) {
        final int locList = locals.allocateRef();
        final int locIdx = locals.allocateInt();
        final int locSize = locals.allocateInt();
        final int locChild = locals.allocateRef();
        final Label fallback = new Label();
        final Label loopHead = new Label();
        final Label nextItem = new Label();

        mv.visitVarInsn(Opcodes.ASTORE, locList);
        emitActiveGate(mv, classVersion, fallback);

        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, locIdx);
        mv.visitVarInsn(Opcodes.ALOAD, locList);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.ARRAY_LIST_OWNER, "size", "()I", false);
        mv.visitVarInsn(Opcodes.ISTORE, locSize);

        mv.visitLabel(loopHead);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSize);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, exitLabel);

        mv.visitVarInsn(Opcodes.ALOAD, locList);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                AnimationAccelerationTarget.ARRAY_LIST_OWNER,
                "get",
                "(I)Ljava/lang/Object;",
                false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, TRACK_INSTANCE_BASE_OWNER);
        mv.visitVarInsn(Opcodes.ASTORE, locChild);

        if (forFa) {
            final BytecodeContractTable.MethodContract groupContract =
                    BytecodeContractTable.load("animation-acceleration").method("groupTrack");
            final int faPredicateSlot = groupContract.hostSlot("faPredicate");
            final int faEnabledPredicateSlot = groupContract.hostSlot("faEnabledPredicate");

            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitVarInsn(Opcodes.ALOAD, faEnabledPredicateSlot);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, FUNCTION1_OWNER, "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            mv.visitTypeInsn(Opcodes.CHECKCAST, BOOLEAN_BOX_OWNER);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BOOLEAN_BOX_OWNER, BOOLEAN_VALUE_METHOD, "()Z", false);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TRACK_INSTANCE_BASE_OWNER, "setEnabled", "(Z)V", false);

            mv.visitVarInsn(Opcodes.ALOAD, faPredicateSlot);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE, FUNCTION1_OWNER, "invoke", "(Ljava/lang/Object;)Ljava/lang/Object;", true);
            mv.visitTypeInsn(Opcodes.CHECKCAST, BOOLEAN_BOX_OWNER);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BOOLEAN_BOX_OWNER, BOOLEAN_VALUE_METHOD, "()Z", false);
            mv.visitJumpInsn(Opcodes.IFEQ, nextItem);

            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL,
                    AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                    "setupTransform__testImpl",
                    "(L" + AnimationAccelerationTarget.FRAME_TIME_OWNER + ";L" + TRACK_INSTANCE_BASE_OWNER + ";L"
                            + target.trackContextOwner() + ";)V",
                    false);

            final Label notGroup = new Label();
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER);
            mv.visitJumpInsn(Opcodes.IFEQ, notGroup);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitTypeInsn(Opcodes.CHECKCAST, AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitVarInsn(Opcodes.ALOAD, faPredicateSlot);
            mv.visitVarInsn(Opcodes.ALOAD, faEnabledPredicateSlot);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                    AnimationAccelerationTarget.updateTrackInstanceForFaMethod(),
                    target.updateTrackInstanceForFaDescriptor(),
                    false);
            mv.visitJumpInsn(Opcodes.GOTO, nextItem);

            mv.visitLabel(notGroup);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    TRACK_INSTANCE_BASE_OWNER,
                    AnimationAccelerationTarget.updateTrackInstanceTestImplMethod(),
                    target.updateTrackInstanceTestImplDescriptor(),
                    false);
        } else {
            final Label doProcess = new Label();
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    target.trackContextOwner(),
                    AnimationAccelerationTarget.TRACK_CONTEXT_ENABLED_METHOD,
                    "()Z",
                    false);
            mv.visitJumpInsn(Opcodes.IFEQ, doProcess);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitTypeInsn(Opcodes.INSTANCEOF, AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER);
            mv.visitJumpInsn(Opcodes.IFNE, doProcess);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, TRACK_INSTANCE_BASE_OWNER, "getEnabled", "()Z", false);
            mv.visitJumpInsn(Opcodes.IFEQ, nextItem);

            mv.visitLabel(doProcess);
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitMethodInsn(
                    Opcodes.INVOKESPECIAL,
                    AnimationAccelerationTarget.TRACK_GROUP_INSTANCE_OWNER,
                    "setupTransform__testImpl",
                    "(L" + AnimationAccelerationTarget.FRAME_TIME_OWNER + ";L" + TRACK_INSTANCE_BASE_OWNER + ";L"
                            + target.trackContextOwner() + ";)V",
                    false);
            mv.visitVarInsn(Opcodes.ALOAD, locChild);
            mv.visitVarInsn(Opcodes.ALOAD, 1);
            mv.visitVarInsn(Opcodes.ALOAD, 2);
            mv.visitVarInsn(Opcodes.ALOAD, 3);
            mv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    TRACK_INSTANCE_BASE_OWNER,
                    AnimationAccelerationTarget.updateTrackInstanceTestImplMethod(),
                    target.updateTrackInstanceTestImplDescriptor(),
                    false);
        }

        mv.visitLabel(nextItem);
        mv.visitIincInsn(locIdx, 1);
        mv.visitJumpInsn(Opcodes.GOTO, loopHead);

        mv.visitLabel(fallback);
        mv.visitVarInsn(Opcodes.ALOAD, locList);
    }

    /** Emits binary-searched horizontal viewport culling for {@code GraphEditor.drawCurve}. */
    static void emitGraphCurveCulledFastPath(
            final MethodVisitor mv,
            final int classVersion,
            final AnimationAccelerationTarget target,
            final GraphDrawCurveShape shape,
            final BytecodeContractTable.MethodContract drawCurveContract,
            final DynamicLocalAllocator locals,
            final Label dotExitBridge) {
        final DrawCurveHostSlots host = DrawCurveHostSlots.from(drawCurveContract);
        final int locN = locals.allocateInt();
        final int locFirst = locals.allocateInt();
        final int locLast = locals.allocateInt();
        final int locSegStart = locals.allocateInt();
        final int locSegEnd = locals.allocateInt();
        final int locLo = locals.allocateInt();
        final int locHi = locals.allocateInt();
        final int locMid = locals.allocateInt();
        final int locPts8 = locals.allocateRef();
        final int locH0 = locals.allocateRef();
        final int locH1 = locals.allocateRef();
        final int locH2 = locals.allocateRef();
        final int locH3 = locals.allocateRef();
        final int locIdx = locals.allocateInt();
        final int locP0 = locals.allocateRef();
        final int locP1 = locals.allocateRef();
        final int locX0 = locals.allocateFloat();
        final int locY0 = locals.allocateFloat();
        final int locX1 = locals.allocateFloat();
        final int locY1 = locals.allocateFloat();
        final int locInView = locals.allocateInt();
        final int locC1X = locals.allocateFloat();
        final int locC1Y = locals.allocateFloat();
        final int locC2X = locals.allocateFloat();
        final int locC2Y = locals.allocateFloat();
        final int locDx = locals.allocateFloat();
        final int locPx = locals.allocateInt();
        final int locPy = locals.allocateInt();
        final int locTextY = locals.allocateFloat();
        final int locVal = locals.allocateDouble();
        final int locDispVal = locals.allocateDouble();
        final int locFmtStr = locals.allocateRef();
        final int locLblStr = locals.allocateRef();
        final int locTx = locals.allocateInt();
        final int locTy = locals.allocateInt();
        final int locSel = locals.allocateInt();
        final int locDfTmp = locals.allocateRef();
        final int locDfValTmp = locals.allocateDouble();
        final int locMonotonic = locals.allocateInt();

        final Label finishAndJump = new Label();
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitInsn(Opcodes.ARRAYLENGTH);
        mv.visitVarInsn(Opcodes.ISTORE, locN);

        mv.visitVarInsn(Opcodes.ALOAD, host.visibleRange());
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, INT_RANGE_OWNER, INT_RANGE_GET_FIRST, INT_VOID_DESC, false);
        mv.visitVarInsn(Opcodes.ISTORE, locFirst);
        mv.visitVarInsn(Opcodes.ALOAD, host.visibleRange());
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, INT_RANGE_OWNER, INT_RANGE_GET_LAST, INT_VOID_DESC, false);
        mv.visitVarInsn(Opcodes.ISTORE, locLast);

        // Determine monotonic screen X ordering before enabling binary search.
        final Label nonMonotonic = new Label();
        final Label segBoundsReady = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locFirst);
        mv.visitVarInsn(Opcodes.ILOAD, locLast);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, nonMonotonic);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitJumpInsn(Opcodes.IF_ICMPLT, nonMonotonic);
        emitTimelineXOfPoint(mv, host, 0);
        emitTimelineXOfLastPoint(mv, host, locN);
        mv.visitInsn(Opcodes.FCMPL);
        mv.visitJumpInsn(Opcodes.IFGT, nonMonotonic);

        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitVarInsn(Opcodes.ISTORE, locMonotonic);
        emitBinarySearchSegStart(mv, host, locN, locFirst, locLo, locHi, locMid, locSegStart);
        emitBinarySearchSegEnd(mv, host, locN, locLast, locLo, locHi, locMid, locSegEnd);
        mv.visitJumpInsn(Opcodes.GOTO, segBoundsReady);

        mv.visitLabel(nonMonotonic);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, locMonotonic);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, locSegStart);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locSegEnd);

        mv.visitLabel(segBoundsReady);
        mv.visitIntInsn(Opcodes.BIPUSH, DRAW_CURVE_ARRAY_LEN);
        mv.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_FLOAT);
        mv.visitVarInsn(Opcodes.ASTORE, locPts8);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, locH0);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, locH1);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, locH2);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, locH3);

        final Label segLoop = new Label();
        final Label segDone = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locSegStart);
        mv.visitVarInsn(Opcodes.ISTORE, locIdx);
        mv.visitLabel(segLoop);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSegEnd);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, segDone);

        emitProcessSegment(
                mv, host, true, locIdx, locPts8, locP0, locP1, locX0, locY0, locX1, locY1, locInView, locC1X, locC1Y,
                locC2X, locC2Y, locDx, locH0, locH1, locH2, locH3);
        mv.visitIincInsn(locIdx, 1);
        mv.visitJumpInsn(Opcodes.GOTO, segLoop);

        mv.visitLabel(segDone);
        // Preserve Bezier control handles when selected keyframe lies offscreen outside [segStart, segEnd].
        final Label skipOffscreenSel = new Label();
        final Label checkK2 = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, host.editable());
        mv.visitJumpInsn(Opcodes.IFEQ, skipOffscreenSel);
        mv.visitVarInsn(Opcodes.ILOAD, host.selectedIndex());
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitJumpInsn(Opcodes.IF_ICMPEQ, skipOffscreenSel);

        mv.visitVarInsn(Opcodes.ILOAD, host.selectedIndex());
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitJumpInsn(Opcodes.IFLT, checkK2);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, checkK2);
        final Label evalK1 = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSegStart);
        mv.visitJumpInsn(Opcodes.IF_ICMPLT, evalK1);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSegEnd);
        mv.visitJumpInsn(Opcodes.IF_ICMPLE, checkK2);
        mv.visitLabel(evalK1);
        emitProcessSegment(
                mv, host, false, locIdx, locPts8, locP0, locP1, locX0, locY0, locX1, locY1, locInView, locC1X, locC1Y,
                locC2X, locC2Y, locDx, locH0, locH1, locH2, locH3);

        mv.visitLabel(checkK2);
        mv.visitVarInsn(Opcodes.ILOAD, host.selectedIndex());
        mv.visitVarInsn(Opcodes.ISTORE, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitJumpInsn(Opcodes.IFLT, skipOffscreenSel);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, skipOffscreenSel);
        final Label evalK2 = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSegStart);
        mv.visitJumpInsn(Opcodes.IF_ICMPLT, evalK2);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSegEnd);
        mv.visitJumpInsn(Opcodes.IF_ICMPLE, skipOffscreenSel);
        mv.visitLabel(evalK2);
        emitProcessSegment(
                mv, host, false, locIdx, locPts8, locP0, locP1, locX0, locY0, locX1, locY1, locInView, locC1X, locC1Y,
                locC2X, locC2Y, locDx, locH0, locH1, locH2, locH3);
        mv.visitLabel(skipOffscreenSel);

        // Draw accumulated curve path and infinite last-keyframe horizontal tail.
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ALOAD, host.curveColor());
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_COLOR_METHOD_B,
                "(L" + CCOLOR_OWNER + ";)V",
                false);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitVarInsn(Opcodes.ALOAD, host.path());
        mv.visitTypeInsn(Opcodes.CHECKCAST, SHAPE_OWNER);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_SHAPE_METHOD_B,
                "(L" + SHAPE_OWNER + ";)V",
                false);

        emitLastPointTail(mv, host, locP0, locIdx, locX0, locY0);

        // Draw Bezier handles and keyframe dots only when editable.
        final Label notEditable = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, host.editable());
        mv.visitJumpInsn(Opcodes.IFEQ, notEditable);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitFieldInsn(
                Opcodes.GETSTATIC,
                AnimationAccelerationTarget.GRAPH_EDITOR_OWNER,
                "color_BezierHandle",
                "L" + CCOLOR_OWNER + ";");
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_COLOR_METHOD_B,
                "(L" + CCOLOR_OWNER + ";)V",
                false);
        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitTypeInsn(Opcodes.NEW, BASIC_STROKE_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitLdcInsn(CURVE_STROKE_WIDTH);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, BASIC_STROKE_OWNER, "<init>", "(F)V", false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, STROKE_OWNER);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_STROKE_METHOD_A,
                "(L" + STROKE_OWNER + ";)V",
                false);

        emitDrawSingleHandle(mv, host, locH0, locPx, locPy, locTx, locTy);
        emitDrawSingleHandle(mv, host, locH1, locPx, locPy, locTx, locTy);
        emitDrawSingleHandle(mv, host, locH2, locPx, locPy, locTx, locTy);
        emitDrawSingleHandle(mv, host, locH3, locPx, locPy, locTx, locTy);

        mv.visitVarInsn(Opcodes.ALOAD, host.graphicsWrapper());
        mv.visitTypeInsn(Opcodes.NEW, BASIC_STROKE_OWNER);
        mv.visitInsn(Opcodes.DUP);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, BASIC_STROKE_OWNER, "<init>", "()V", false);
        mv.visitTypeInsn(Opcodes.CHECKCAST, STROKE_OWNER);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL,
                GRAPHICS_WRAPPER_OWNER,
                OptimizationAnimationHostNames.GRAPHICS_WRAPPER_STROKE_METHOD_A,
                "(L" + STROKE_OWNER + ";)V",
                false);

        // Initialize selected dot/label slots cleanly before visible keyframe loop.
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedLabelPoint());
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedLabelText());
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedDotPoint());

        final Label dotsAllRange = new Label();
        final Label dotBoundsReady = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locMonotonic);
        mv.visitJumpInsn(Opcodes.IFEQ, dotsAllRange);
        emitBinarySearchDotStart(mv, host, locN, locFirst, locLo, locHi, locMid, locSegStart);
        emitBinarySearchDotEnd(mv, host, locN, locLast, locLo, locHi, locMid, locSegEnd);
        mv.visitJumpInsn(Opcodes.GOTO, dotBoundsReady);

        mv.visitLabel(dotsAllRange);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, locSegStart);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locSegEnd);

        mv.visitLabel(dotBoundsReady);
        final Label dotLoop = new Label();
        final Label dotNext = new Label();
        mv.visitVarInsn(Opcodes.ILOAD, locSegStart);
        mv.visitVarInsn(Opcodes.ISTORE, locIdx);
        mv.visitLabel(dotLoop);
        mv.visitVarInsn(Opcodes.ILOAD, locIdx);
        mv.visitVarInsn(Opcodes.ILOAD, locSegEnd);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, dotExitBridge);

        emitDrawVisibleDot(
                mv,
                classVersion,
                host,
                shape,
                locIdx,
                locFirst,
                locLast,
                locP0,
                locPx,
                locPy,
                locTx,
                locTy,
                locSel,
                locVal,
                locTextY,
                locDispVal,
                locFmtStr,
                locLblStr,
                locDfTmp,
                locDfValTmp,
                dotNext);
        mv.visitLabel(dotNext);
        mv.visitIincInsn(locIdx, 1);
        mv.visitJumpInsn(Opcodes.GOTO, dotLoop);

        mv.visitLabel(notEditable);
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedLabelPoint());
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedLabelText());
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitVarInsn(Opcodes.ASTORE, host.selectedDotPoint());
        mv.visitLabel(finishAndJump);
        mv.visitJumpInsn(Opcodes.GOTO, dotExitBridge);
    }

    private static void emitTimelineXOfPoint(
            final MethodVisitor mv, final DrawCurveHostSlots host, final int constIndex) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitIntInsn(Opcodes.BIPUSH, constIndex);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
    }

    private static void emitTimelineXOfLastPoint(
            final MethodVisitor mv, final DrawCurveHostSlots host, final int locN) {
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
    }

    private static void emitBinarySearchSegStart(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final int locN,
            final int locFirst,
            final int locLo,
            final int locHi,
            final int locMid,
            final int locOut) {
        final Label loop = new Label();
        final Label elseBr = new Label();
        final Label done = new Label();
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);

        mv.visitLabel(loop);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IUSHR);
        mv.visitVarInsn(Opcodes.ISTORE, locMid);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ILOAD, locFirst);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ISTORE, locOut);
    }

    private static void emitBinarySearchSegEnd(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final int locN,
            final int locLast,
            final int locLo,
            final int locHi,
            final int locMid,
            final int locOut) {
        final Label loop = new Label();
        final Label elseBr = new Label();
        final Label done = new Label();
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_2);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);

        mv.visitLabel(loop);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IUSHR);
        mv.visitVarInsn(Opcodes.ISTORE, locMid);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ILOAD, locLast);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ISTORE, locOut);
    }

    private static void emitBinarySearchDotStart(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final int locN,
            final int locFirst,
            final int locLo,
            final int locHi,
            final int locMid,
            final int locOut) {
        final Label loop = new Label();
        final Label elseBr = new Label();
        final Label done = new Label();
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);

        mv.visitLabel(loop);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IUSHR);
        mv.visitVarInsn(Opcodes.ISTORE, locMid);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ILOAD, locFirst);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ISTORE, locOut);
    }

    private static void emitBinarySearchDotEnd(
            final MethodVisitor mv,
            final DrawCurveHostSlots host,
            final int locN,
            final int locLast,
            final int locLo,
            final int locHi,
            final int locMid,
            final int locOut) {
        final Label loop = new Label();
        final Label elseBr = new Label();
        final Label done = new Label();
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locN);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);

        mv.visitLabel(loop);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitJumpInsn(Opcodes.IF_ICMPGE, done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ILOAD, locHi);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IADD);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.IUSHR);
        mv.visitVarInsn(Opcodes.ISTORE, locMid);

        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ALOAD, host.points());
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.AALOAD);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.BEZIER_PT_OWNER, "getPos", "()I", false);
        mv.visitMethodInsn(
                Opcodes.INVOKEVIRTUAL, AnimationAccelerationTarget.GRAPH_EDITOR_OWNER, "getTimelineX", "(I)F", false);
        mv.visitInsn(Opcodes.F2I);
        mv.visitVarInsn(Opcodes.ILOAD, locLast);
        mv.visitJumpInsn(Opcodes.IF_ICMPGT, elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitVarInsn(Opcodes.ISTORE, locLo);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(elseBr);
        mv.visitVarInsn(Opcodes.ILOAD, locMid);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitInsn(Opcodes.ISUB);
        mv.visitVarInsn(Opcodes.ISTORE, locHi);
        mv.visitJumpInsn(Opcodes.GOTO, loop);

        mv.visitLabel(done);
        mv.visitVarInsn(Opcodes.ILOAD, locLo);
        mv.visitVarInsn(Opcodes.ISTORE, locOut);
    }

    /**
     * Replaces {@code "-0:" + sub} string concatenation inside {@code HeaderRowEditPanel.paint_exe}.
     *
     * @param mv downstream method visitor
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param strLocal temp slot holding the sub-frame string
     * @param origFallback runnable emitting original invokedynamic instruction on fallback
     */
    static void emitRulerNegZeroConcat(
            final MethodVisitor mv, final int classVersion, final int strLocal, final Runnable origFallback) {
        final Label fallback = new Label();
        final Label popFallback = new Label();
        final Label done = new Label();
        mv.visitVarInsn(Opcodes.ASTORE, strLocal);
        emitActiveGate(mv, classVersion, fallback);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.RULER_TIMECODE_PROPERTY, popFallback);
        mv.visitInsn(Opcodes.ICONST_M1);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.ICONST_1);
        mv.visitVarInsn(Opcodes.ALOAD, strLocal);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, RULER_TIMECODE_MH_DESC, false);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(popFallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(fallback);
        mv.visitVarInsn(Opcodes.ALOAD, strLocal);
        origFallback.run();
        mv.visitLabel(done);
    }

    /**
     * Replaces {@code sec + ":" + sub} string concatenation inside {@code HeaderRowEditPanel.paint_exe}.
     *
     * @param mv downstream method visitor
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param secLocal temp slot holding display seconds
     * @param strLocal temp slot holding sub-frame string
     * @param origFallback runnable emitting original invokedynamic instruction on fallback
     */
    static void emitRulerSecSubConcat(
            final MethodVisitor mv,
            final int classVersion,
            final int secLocal,
            final int strLocal,
            final Runnable origFallback) {
        final Label fallback = new Label();
        final Label popFallback = new Label();
        final Label done = new Label();
        mv.visitVarInsn(Opcodes.ASTORE, strLocal);
        mv.visitVarInsn(Opcodes.ISTORE, secLocal);
        emitActiveGate(mv, classVersion, fallback);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.RULER_TIMECODE_PROPERTY, popFallback);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ILOAD, secLocal);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitVarInsn(Opcodes.ALOAD, strLocal);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, RULER_TIMECODE_MH_DESC, false);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(popFallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(fallback);
        mv.visitVarInsn(Opcodes.ILOAD, secLocal);
        mv.visitVarInsn(Opcodes.ALOAD, strLocal);
        origFallback.run();
        mv.visitLabel(done);
    }

    /**
     * Replaces integer display-frame stringification inside {@code HeaderRowEditPanel.paint_exe}.
     *
     * @param mv downstream method visitor
     * @param classVersion classfile version reported to {@link org.objectweb.asm.ClassVisitor#visit}
     * @param frameLocal temp slot holding display frame number
     * @param origFallback runnable emitting original invokedynamic instruction on fallback
     */
    static void emitRulerFrameConcat(
            final MethodVisitor mv, final int classVersion, final int frameLocal, final Runnable origFallback) {
        final Label fallback = new Label();
        final Label popFallback = new Label();
        final Label done = new Label();
        mv.visitVarInsn(Opcodes.ISTORE, frameLocal);
        emitActiveGate(mv, classVersion, fallback);
        SlotBridgeEmitter.emitMethodHandleConsult(
                mv, classVersion, AnimationAccelerationBridge.RULER_FRAME_PROPERTY, popFallback);
        mv.visitVarInsn(Opcodes.ILOAD, frameLocal);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, METHOD_HANDLE_OWNER, INVOKE_EXACT, RULER_FRAME_MH_DESC, false);
        mv.visitJumpInsn(Opcodes.GOTO, done);
        mv.visitLabel(popFallback);
        mv.visitInsn(Opcodes.POP);
        mv.visitLabel(fallback);
        mv.visitVarInsn(Opcodes.ILOAD, frameLocal);
        origFallback.run();
        mv.visitLabel(done);
    }

    /** Metadata describing {@code Utils.{s,v}} frame-time formatter resolved from bytecode. */
    record UtilsTimecodeShape(
            String utilsOwner,
            String methodName,
            String sceneMethod,
            String timelineFrameMethod,
            boolean supportsNegative,
            String logOwner,
            String lambdaOwner) {}

    /** Metadata describing {@code GraphEditor.drawCurve} helper descriptors resolved from bytecode. */
    record GraphDrawCurveShape(String getPointColorDescriptor, String getPointTextColorDescriptor) {}
}
