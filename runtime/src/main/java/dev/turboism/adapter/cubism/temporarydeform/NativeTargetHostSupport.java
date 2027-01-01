package dev.turboism.adapter.cubism.temporarydeform;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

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
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String GVECTOR2_CLASS = "com.live2d.graphics3d.type.GVector2";
    private static final float FULL_WEIGHT = 1.0F;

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
        Method fallbackMove = null;
        for (final Map.Entry<Integer, Point2> entry : deltaByIndex.entrySet()) {
            final int index = entry.getKey();
            if (index < 0 || index >= refs.size()) {
                continue;
            }
            final Point2 base = baseline.get(index);
            final Point2 delta = entry.getValue();
            final Object ref = refs.get(index);
            final Object targetVec = bindings.newVec2(vecClass, base.x() + delta.x(), base.y() + delta.y());
            fallbackMove = setSinglePointRefPosition(bindings, ref, vecClass, targetVec, fallbackMove);
        }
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
        final Method move = cachedFallbackMove != null
                ? cachedFallbackMove
                : TemporaryDeformHostBindings.publicMethod(
                        ref.getClass(), HOST_MOVE_CANVAS_METHOD, vecClass, float.class);
        TemporaryDeformHostBindings.invokeMethod(move, ref, targetVec, FULL_WEIGHT);
        return move;
    }

    static List<Point2> captureCanvasPoints(final TemporaryDeformHostBindings bindings, final List<?> refs)
            throws ReflectiveOperationException {
        if (refs == null) {
            return List.of();
        }
        final List<Point2> result = new ArrayList<>(refs.size());
        Method fallbackPos = null;
        for (final Object ref : refs) {
            final Object vec;
            final MethodHandle boundPos = bindings.resolveVirtualFor(
                    ref, "pointRefEx", "pointRefGetPosition", TemporaryDeformHostBindings.MT_OBJ_TO_OBJ);
            if (boundPos != null) {
                vec = TemporaryDeformHostBindings.invokeHandle(boundPos, ref);
            } else {
                if (fallbackPos == null) {
                    fallbackPos = TemporaryDeformHostBindings.publicMethod(ref.getClass(), HOST_CANVAS_POS_METHOD);
                }
                vec = TemporaryDeformHostBindings.invokeMethod(fallbackPos, ref);
            }
            result.add(new Point2(bindings.readVecX(vec), bindings.readVecY(vec)));
        }
        return result;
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

    static void propagateModelChanges(final Object model) throws ReflectiveOperationException {
        final Method update = TemporaryDeformHostBindings.optionalPublicMethod(model.getClass(), MODEL_UPDATE_METHOD);
        if (update != null) {
            TemporaryDeformHostBindings.invokeMethod(update, model);
        }
    }
}
