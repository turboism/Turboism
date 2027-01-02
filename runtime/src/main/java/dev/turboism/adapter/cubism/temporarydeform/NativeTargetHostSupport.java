package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.model.Point2;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Shared package-private host reflection and coordinate read/write helpers for native
 * temporary-deform target adapters.
 */
final class NativeTargetHostSupport {

    private static final String HOST_CANVAS_POS_METHOD = hostSymbol("canvasPosMethod");
    private static final String HOST_EDITABLE_FORM = hostSymbol("editableForm");
    private static final String HOST_MOVE_CANVAS_METHOD = hostSymbol("moveCanvasMethod");
    private static final String CONTROLLABLE_SOURCE_GET_GUID = hostSymbol("controllableSource.getGuid");
    private static final String MODEL_UPDATE_METHOD = hostSymbol("cImageResource.update");
    private static final String SET_UPDATED_FLAG_METHOD = hostSymbol("aCDeformerSource.setUpdatedFlag");
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final float FULL_WEIGHT = 1.0F;
    private static final int STRIDE_2D = 2;

    private NativeTargetHostSupport() {}

    @FunctionalInterface
    interface FormPointRefReader {
        List<?> read(Object editableForm) throws ReflectiveOperationException;
    }

    static void setPointRefPositions(
            final TemporaryDeformHostBindings bindings,
            final HostClassCache classes,
            final List<?> refs,
            final List<Point2> baseline,
            final Map<Integer, Point2> deltaByIndex)
            throws ReflectiveOperationException {
        final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
        final TemporaryDeformHostBindings.Vec2Factory vec2Factory = bindings.resolveVec2Factory(vecClass);
        Class<?> cachedRefClass = null;
        MethodHandle boundMove = null;
        Method fallbackMove = null;
        for (final Map.Entry<Integer, Point2> entry : deltaByIndex.entrySet()) {
            final int index = entry.getKey();
            if (index < 0 || index >= refs.size()) {
                continue;
            }
            final Point2 base = baseline.get(index);
            final Point2 delta = entry.getValue();
            final Object ref = refs.get(index);
            final Class<?> refClass = ref.getClass();
            if (refClass != cachedRefClass) {
                cachedRefClass = refClass;
                boundMove = bindings.resolveVirtualFor(
                        ref, "pointRefEx", "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID);
                fallbackMove = boundMove == null ? resolveFallbackMoveMethod(refClass, vecClass) : null;
            }
            final Object targetVec = vec2Factory.create(base.x() + delta.x(), base.y() + delta.y());
            invokePointRefSetPosition(ref, targetVec, boundMove, fallbackMove);
        }
    }

    static void setPointRefCanvasPositions(
            final TemporaryDeformHostBindings bindings,
            final HostClassCache classes,
            final List<?> refs,
            final float[] projectedCanvas)
            throws ReflectiveOperationException {
        final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
        final TemporaryDeformHostBindings.Vec2Factory vec2Factory = bindings.resolveVec2Factory(vecClass);
        Class<?> cachedRefClass = null;
        MethodHandle boundMove = null;
        Method fallbackMove = null;
        final int count = refs.size();
        for (int i = 0; i < count; i++) {
            final Object ref = refs.get(i);
            final Class<?> refClass = ref.getClass();
            if (refClass != cachedRefClass) {
                cachedRefClass = refClass;
                boundMove = bindings.resolveVirtualFor(
                        ref, "pointRefEx", "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID);
                fallbackMove = boundMove == null ? resolveFallbackMoveMethod(refClass, vecClass) : null;
            }
            final Object canvasVec =
                    vec2Factory.create(projectedCanvas[i * STRIDE_2D], projectedCanvas[i * STRIDE_2D + 1]);
            invokePointRefSetPosition(ref, canvasVec, boundMove, fallbackMove);
        }
    }

    private static Method resolveFallbackMoveMethod(final Class<?> refClass, final Class<?> vecClass)
            throws ReflectiveOperationException {
        return TemporaryDeformHostBindings.publicMethod(refClass, HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
    }

    private static void invokePointRefSetPosition(
            final Object ref, final Object targetVec, final MethodHandle boundMove, final Method fallbackMove)
            throws ReflectiveOperationException {
        if (boundMove != null) {
            try {
                boundMove.invokeExact(ref, targetVec, FULL_WEIGHT);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
            return;
        }
        TemporaryDeformHostBindings.invokeMethod(fallbackMove, ref, targetVec, FULL_WEIGHT);
    }

    static Method setSinglePointRefPosition(
            final TemporaryDeformHostBindings bindings,
            final Object ref,
            final Class<?> vecClass,
            final Object targetVec,
            final Method cachedFallbackMove)
            throws ReflectiveOperationException {
        final MethodHandle boundMove = bindings.resolveVirtualFor(
                ref, "pointRefEx", "pointRefSetPosition", TemporaryDeformHostBindings.MT_OBJ_OBJ_FLOAT_TO_VOID);
        if (boundMove != null) {
            try {
                boundMove.invokeExact(ref, targetVec, FULL_WEIGHT);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
            return cachedFallbackMove;
        }
        final Method move =
                cachedFallbackMove != null ? cachedFallbackMove : resolveFallbackMoveMethod(ref.getClass(), vecClass);
        TemporaryDeformHostBindings.invokeMethod(move, ref, targetVec, FULL_WEIGHT);
        return move;
    }

    static List<Point2> captureCanvasPoints(final TemporaryDeformHostBindings bindings, final List<?> refs)
            throws ReflectiveOperationException {
        if (refs == null) {
            return List.of();
        }
        final List<Point2> result = new ArrayList<>(refs.size());
        Class<?> cachedRefClass = null;
        MethodHandle boundPos = null;
        Method fallbackPos = null;
        Class<?> cachedVecClass = null;
        MethodHandle boundVecX = null;
        MethodHandle boundVecY = null;
        for (final Object ref : refs) {
            final Class<?> refClass = ref.getClass();
            if (refClass != cachedRefClass) {
                cachedRefClass = refClass;
                boundPos = bindings.resolveVirtualFor(
                        ref, "pointRefEx", "pointRefGetPosition", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
                fallbackPos = boundPos == null
                        ? TemporaryDeformHostBindings.publicMethod(refClass, HOST_CANVAS_POS_METHOD)
                        : null;
            }
            final Object vec = boundPos != null
                    ? TemporaryDeformHostBindings.invokeHandle(boundPos, ref)
                    : TemporaryDeformHostBindings.invokeMethod(fallbackPos, ref);
            final Class<?> vecClass = vec.getClass();
            if (vecClass != cachedVecClass) {
                cachedVecClass = vecClass;
                boundVecX = bindings.resolveVirtualFor(
                        vec, "vec2", "vec2GetX", TemporaryDeformHostBindings.MT_OBJ_TO_FLOAT);
                boundVecY = bindings.resolveVirtualFor(
                        vec, "vec2", "vec2GetY", TemporaryDeformHostBindings.MT_OBJ_TO_FLOAT);
            }
            final float x = boundVecX != null ? readFloatCoord(vec, boundVecX) : bindings.readVecX(vec);
            final float y = boundVecY != null ? readFloatCoord(vec, boundVecY) : bindings.readVecY(vec);
            result.add(new Point2(x, y));
        }
        return result;
    }

    private static float readFloatCoord(final Object vec, final MethodHandle bound)
            throws ReflectiveOperationException {
        try {
            return (float) bound.invokeExact(vec);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw TemporaryDeformHostBindings.wrapThrowable(failure);
        }
    }

    static Object readSourceGuid(
            final TemporaryDeformHostBindings bindings,
            final Object source,
            final String ownerAlias,
            final String bindingId)
            throws ReflectiveOperationException {
        final MethodHandle mh =
                bindings.resolveVirtualFor(source, ownerAlias, bindingId, TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
        if (mh != null) {
            return TemporaryDeformHostBindings.invokeHandle(mh, source);
        }
        final Method getGuid =
                TemporaryDeformHostBindings.optionalPublicMethod(source.getClass(), CONTROLLABLE_SOURCE_GET_GUID);
        return getGuid != null ? TemporaryDeformHostBindings.invokeMethod(getGuid, source) : null;
    }

    static Object resolveEditableForm(
            final TemporaryDeformHostBindings bindings,
            final HostClassCache classes,
            final Object actionContext,
            final Object guid,
            final boolean initializeGuidClass)
            throws ReflectiveOperationException {
        final MethodHandle mh = bindings.resolveVirtualFor(
                actionContext,
                "actionManagerBase",
                "actionManagerBaseResolveForm",
                TemporaryDeformHostBindings.MT_OBJ_OBJ_BOOL_TO_OBJ);
        if (mh != null) {
            try {
                return mh.invokeExact(actionContext, guid, false);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw TemporaryDeformHostBindings.wrapThrowable(failure);
            }
        }
        final Optional<Class<?>> guidClass = classes.optionalLoad(GUID_CLASS, initializeGuidClass);
        if (guidClass.isEmpty()) {
            return null;
        }
        final Method editableFormMethod = TemporaryDeformHostBindings.optionalPublicMethod(
                actionContext.getClass(), HOST_EDITABLE_FORM, guidClass.get(), boolean.class);
        return editableFormMethod != null
                ? TemporaryDeformHostBindings.invokeMethod(editableFormMethod, actionContext, guid, false)
                : null;
    }

    static List<?> resolveEditablePointRefExList(
            final TemporaryDeformHostBindings bindings,
            final HostClassCache classes,
            final Object actionContext,
            final Object source,
            final String sourceOwnerAlias,
            final String sourceGuidBindingId,
            final boolean initializeGuidClass,
            final FormPointRefReader formPointRefReader,
            final Object target,
            final String targetOwnerAlias,
            final String targetAllPointRefExBindingId)
            throws ReflectiveOperationException {
        if (actionContext != null) {
            final Object guid = readSourceGuid(bindings, source, sourceOwnerAlias, sourceGuidBindingId);
            if (guid != null) {
                final Object editableForm =
                        resolveEditableForm(bindings, classes, actionContext, guid, initializeGuidClass);
                if (editableForm != null) {
                    final List<?> editableRefs = formPointRefReader.read(editableForm);
                    if (editableRefs != null) {
                        return editableRefs;
                    }
                }
            }
        }
        return (List<?>) bindings.invoke0(targetOwnerAlias, targetAllPointRefExBindingId, target, "getAllPointRefEx");
    }

    static Iterable<?> readParentDeformers(final TemporaryDeformHostBindings bindings, final Object source) {
        if (source == null) {
            return null;
        }
        try {
            final Object result = bindings.invokeOptional0(
                            "controllableSource",
                            "controllableSourceGetAllParentDeformers",
                            source,
                            "getAllParentDeformers")
                    .orElse(null);
            return result instanceof Iterable<?> iterable ? iterable : null;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
        return null;
    }

    static void propagateModelChanges(final Object model) throws ReflectiveOperationException {
        if (model == null) {
            return;
        }
        final Method update = TemporaryDeformHostBindings.optionalPublicMethod(model.getClass(), MODEL_UPDATE_METHOD);
        if (update != null) {
            TemporaryDeformHostBindings.invokeMethod(update, model);
        }
    }

    /**
     * Marks the edited deformer or drawable source after a stroke write via
     * {@code ACDeformerSource.setUpdatedFlag}, invalidating host caches such as the Bezier
     * controller grid.
     */
    static void notifySourceUpdated(final TemporaryDeformHostBindings bindings, final Object source) {
        if (source == null) {
            return;
        }
        try {
            if (bindings.isHostInstance("deformerSource", source)) {
                bindings.invokeVoid0("deformerSource", "deformerSourceSetUpdatedFlag", source, SET_UPDATED_FLAG_METHOD);
                return;
            }
            final Method setUpdated =
                    TemporaryDeformHostBindings.optionalPublicMethod(source.getClass(), SET_UPDATED_FLAG_METHOD);
            if (setUpdated != null) {
                TemporaryDeformHostBindings.invokeMethod(setUpdated, source);
            }
        } catch (ReflectiveOperationException ignored) {
            // Not all host stubs declare setUpdatedFlag on deformer/drawable sources.
        }
    }

    static final class LineScratch {
        private final ArrayList<ArrayList<Object>> lines = new ArrayList<>();
        private final List<ArrayList<Object>> pool = new ArrayList<>();

        ArrayList<ArrayList<Object>> populate(
                final TemporaryDeformHostBindings bindings,
                final HostClassCache classes,
                final List<List<Point2>> polylines)
                throws ReflectiveOperationException {
            final Class<?> vecClass = classes.load(GVECTOR2_CLASS);
            final TemporaryDeformHostBindings.Vec2Factory vec2Factory = bindings.resolveVec2Factory(vecClass);
            lines.clear();
            lines.ensureCapacity(polylines.size());
            for (int i = 0; i < polylines.size(); i++) {
                final List<Point2> polyline = polylines.get(i);
                final ArrayList<Object> nativeLine;
                if (i < pool.size()) {
                    nativeLine = pool.get(i);
                    nativeLine.clear();
                    nativeLine.ensureCapacity(polyline.size());
                } else {
                    nativeLine = new ArrayList<>(polyline.size());
                    pool.add(nativeLine);
                }
                for (final Point2 p : polyline) {
                    nativeLine.add(vec2Factory.create(p.x(), p.y()));
                }
                lines.add(nativeLine);
            }
            return lines;
        }

        void releaseFrame() {
            for (final ArrayList<Object> line : lines) {
                line.clear();
            }
            lines.clear();
        }

        void clearAll() {
            releaseFrame();
            pool.clear();
        }
    }

    static String formatFailureSummary(final Throwable failure) {
        final Throwable cause = failure.getCause();
        if (cause == null || cause == failure) {
            return failure.getClass().getSimpleName();
        }
        final String causeType = cause.getClass().getSimpleName();
        final String causeMessage = cause.getMessage();
        return failure.getClass().getSimpleName()
                + " <- "
                + (causeMessage != null && !causeMessage.isBlank() ? causeType + ": " + causeMessage : causeType);
    }
}
