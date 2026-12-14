package dev.turboism.adapter.cubism.editor;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * Invokes Cubism Editor's native deformer-reparent helper so child keyforms convert into the new parent space.
 */
final class NativeDeformerReparentBridge {

    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HELPER_CLASS_NAME = hostSymbol("helperClassName");

    private static final String MODEL_CLASS_NAME = "com.live2d.cubism.doc.model.CModel";
    private static final String CONTROLLABLE_SOURCE_CLASS_NAME =
            "com.live2d.cubism.doc.model.ACParameterControllableSource";
    private static final String DEFORMER_GUID_CLASS_NAME = "com.live2d.type.CDeformerGuid";
    private static final String GROUP_UNDO_CLASS_NAME = "com.live2d.undo.GroupUndo";
    private static final String SINGLETON_FIELD_NAME = hostSymbol("singletonFieldName");
    private static final String REPARENT_METHOD_NAME = hostSymbol("reparentMethodName");

    private static volatile ResolvedBridge cachedBridge;
    private static volatile boolean resolutionAttempted;

    private NativeDeformerReparentBridge() {}

    static boolean isAvailable(final Object model, final Object childSource, final Object parentGuid) {
        if (model == null || childSource == null || parentGuid == null) {
            return false;
        }
        final ResolvedBridge bridge = resolve(model.getClass().getClassLoader());
        return bridge != null && bridge.accepts(model, childSource, parentGuid);
    }

    static boolean reparentPreservingWorldSpace(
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
            bridge.reparentMethod.invoke(
                    bridge.singleton, model, childSource, parentGuid, undoArg, Boolean.TRUE, Boolean.FALSE);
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
        if (resolutionAttempted) {
            return cachedBridge;
        }
        synchronized (NativeDeformerReparentBridge.class) {
            if (resolutionAttempted) {
                return cachedBridge;
            }
            try {
                final Class<?> helperClass = Class.forName(HELPER_CLASS_NAME, true, loader);
                final Class<?> modelType = Class.forName(MODEL_CLASS_NAME, false, loader);
                final Class<?> controllableType = Class.forName(CONTROLLABLE_SOURCE_CLASS_NAME, false, loader);
                final Class<?> guidType = Class.forName(DEFORMER_GUID_CLASS_NAME, false, loader);
                final Class<?> groupUndoType = Class.forName(GROUP_UNDO_CLASS_NAME, false, loader);
                final Field singletonField = helperClass.getDeclaredField(SINGLETON_FIELD_NAME);
                singletonField.setAccessible(true);
                final Object singleton = singletonField.get(null);
                final Method method = helperClass.getDeclaredMethod(
                        REPARENT_METHOD_NAME,
                        modelType,
                        controllableType,
                        guidType,
                        groupUndoType,
                        boolean.class,
                        boolean.class);
                method.setAccessible(true);
                cachedBridge =
                        new ResolvedBridge(singleton, method, modelType, controllableType, guidType, groupUndoType);
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                cachedBridge = null;
            } finally {
                resolutionAttempted = true;
            }
            return cachedBridge;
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
