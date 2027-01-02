package dev.turboism.adapter.cubism.editor.bridge;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;
import java.util.Optional;

/**
 * Invokes Cubism Editor's native deformer-reparent helper so child keyforms convert into the new parent space.
 */
public final class NativeDeformerReparentBridge {

    private static final String HELPER_CLASS_NAME = hostSymbol("helperClassName");

    private static final String MODEL_CLASS_NAME = "com.live2d.cubism.doc.model.CModel";
    private static final String CONTROLLABLE_SOURCE_CLASS_NAME =
            "com.live2d.cubism.doc.model.ACParameterControllableSource";
    private static final String DEFORMER_GUID_CLASS_NAME = "com.live2d.type.CDeformerGuid";
    private static final String GROUP_UNDO_CLASS_NAME = "com.live2d.undo.GroupUndo";
    private static final String SINGLETON_FIELD_NAME = hostSymbol("singletonFieldName");
    private static final String REPARENT_METHOD_NAME = hostSymbol("reparentMethodName");

    private static final ReflectCaches.PerClassLoaderCache<Optional<ResolvedBridge>> CACHE =
            ReflectCaches.perClassLoader(loader -> Optional.ofNullable(resolveUncached(loader)));

    private NativeDeformerReparentBridge() {}

    /**
     * Performs is available on the active editor adapter.
     *
     * @param model model
     * @param childSource child source
     * @param parentGuid parent guid
     * @return is available result
     */
    public static boolean isAvailable(final Object model, final Object childSource, final Object parentGuid) {
        if (model == null || childSource == null || parentGuid == null) {
            return false;
        }
        final ResolvedBridge bridge = resolve(model.getClass().getClassLoader());
        return bridge != null && bridge.accepts(model, childSource, parentGuid);
    }

    /**
     * Performs reparent preserving world space on the active editor adapter.
     *
     * @param model model
     * @param childSource child source
     * @param parentGuid parent guid
     * @param groupUndo group undo
     * @return reparent preserving world space result
     */
    public static boolean reparentPreservingWorldSpace(
            final Object model, final Object childSource, final Object parentGuid, final Object groupUndo) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(childSource, "childSource");
        Objects.requireNonNull(parentGuid, "parentGuid");
        final ResolvedBridge bridge = resolve(model.getClass().getClassLoader());
        if (bridge == null || !bridge.accepts(model, childSource, parentGuid)) {
            return false;
        }
        final Object undoArg = bridge.groupUndoType.isInstance(groupUndo) ? groupUndo : null;
        try {
            HostHandleBinder.invokeMethod(
                    bridge.reparentMethod,
                    bridge.singleton,
                    model,
                    childSource,
                    parentGuid,
                    undoArg,
                    Boolean.TRUE,
                    Boolean.FALSE);
            return true;
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Native deformer reparent helper is inaccessible", failure);
        } catch (InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Native deformer reparent failed", cause == null ? failure : cause);
        }
    }

    private static ResolvedBridge resolve(final ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        final Optional<ResolvedBridge> entry = CACHE.get(loader);
        return entry == null ? null : entry.orElse(null);
    }

    private static ResolvedBridge resolveUncached(final ClassLoader loader) {
        try {
            final Class<?> helperClass = HostClassCache.load(loader, HELPER_CLASS_NAME, true);
            final Class<?> modelType = HostClassCache.load(loader, MODEL_CLASS_NAME, false);
            final Class<?> controllableType = HostClassCache.load(loader, CONTROLLABLE_SOURCE_CLASS_NAME, false);
            final Class<?> guidType = HostClassCache.load(loader, DEFORMER_GUID_CLASS_NAME, false);
            final Class<?> groupUndoType = HostClassCache.load(loader, GROUP_UNDO_CLASS_NAME, false);
            final Field singletonField =
                    HostHandleBinder.open(HostHandleBinder.declaredField(helperClass, SINGLETON_FIELD_NAME));
            final Object singleton = singletonField.get(null);
            final Method method = HostHandleBinder.open(HostHandleBinder.declaredMethodMember(
                    helperClass,
                    REPARENT_METHOD_NAME,
                    modelType,
                    controllableType,
                    guidType,
                    groupUndoType,
                    boolean.class,
                    boolean.class));
            return new ResolvedBridge(singleton, method, modelType, controllableType, guidType, groupUndoType);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private record ResolvedBridge(
            Object singleton,
            Method reparentMethod,
            Class<?> modelType,
            Class<?> controllableType,
            Class<?> guidType,
            Class<?> groupUndoType) {

        boolean accepts(final Object model, final Object childSource, final Object parentGuid) {
            return singleton != null
                    && modelType.isInstance(model)
                    && controllableType.isInstance(childSource)
                    && guidType.isInstance(parentGuid);
        }
    }
}
