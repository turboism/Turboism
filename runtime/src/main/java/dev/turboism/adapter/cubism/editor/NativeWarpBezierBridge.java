package dev.turboism.adapter.cubism.editor;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Objects;

/**
 * Attaches Cubism's native Level-2 and Level-3 Bezier extensions to newly created WarpDeformer sources.
 */
final class NativeWarpBezierBridge {

    private static final String BEZIER_EXT_CLASS_NAME =
            "com.live2d.cubism.doc.model.extension.warpBezier.CWarpDeformerBezierExtension";
    private static final String WARP_SOURCE_CLASS_NAME =
            "com.live2d.cubism.doc.model.deformer.warp.CWarpDeformerSource";
    private static final String CONTROLLABLE_SOURCE_CLASS_NAME =
            "com.live2d.cubism.doc.model.ACParameterControllableSource";
    private static final String EXTENSION_BASE_CLASS_NAME = "com.live2d.cubism.doc.model.extension.ACExtension";
    private static final String ADD_EXTENSION_DEFAULT_METHOD = "addExtension$default";
    private static final int EDIT_LEVEL_TWO = 2;
    private static final int EDIT_LEVEL_THREE = 3;
    private static final int HIGH_DETAIL_DIVISION_THRESHOLD = 6;
    private static final int HIGH_DETAIL_BEZIER_DIVISIONS = 3;
    private static final int DEFAULT_LEVEL_TWO_BEZIER_DIVISIONS = 2;
    private static final int DEFAULT_LEVEL_THREE_BEZIER_DIVISIONS = 1;
    private static final int ADD_EXTENSION_DEFAULT_MASK = 2;

    private static volatile ResolvedBridge cachedBridge;
    private static volatile boolean resolutionAttempted;

    private NativeWarpBezierBridge() {}

    static void attachDefaultBezierExtensions(final Object warpSource, final int columns, final int rows) {
        Objects.requireNonNull(warpSource, "warpSource");
        final ResolvedBridge bridge = resolve(warpSource.getClass().getClassLoader());
        if (bridge == null || !bridge.warpSourceType.isInstance(warpSource)) {
            return;
        }
        final int levelTwoCols = defaultLevelTwoDivisions(columns);
        final int levelTwoRows = defaultLevelTwoDivisions(rows);
        try {
            final Object levelTwo = bridge.bezierCtor.newInstance(
                    warpSource,
                    Integer.valueOf(levelTwoCols),
                    Integer.valueOf(levelTwoRows),
                    Integer.valueOf(EDIT_LEVEL_TWO));
            bridge.addExtensionMethod.invoke(
                    null,
                    warpSource,
                    levelTwo,
                    Integer.valueOf(0),
                    Integer.valueOf(ADD_EXTENSION_DEFAULT_MASK),
                    null);
            final Object levelThree = bridge.bezierCtor.newInstance(
                    warpSource,
                    Integer.valueOf(DEFAULT_LEVEL_THREE_BEZIER_DIVISIONS),
                    Integer.valueOf(DEFAULT_LEVEL_THREE_BEZIER_DIVISIONS),
                    Integer.valueOf(EDIT_LEVEL_THREE));
            bridge.addExtensionMethod.invoke(
                    null,
                    warpSource,
                    levelThree,
                    Integer.valueOf(0),
                    Integer.valueOf(ADD_EXTENSION_DEFAULT_MASK),
                    null);
        } catch (IllegalAccessException | InstantiationException failure) {
            throw new IllegalStateException("Native WarpDeformer Bezier extension is inaccessible", failure);
        } catch (InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException(
                    "Native WarpDeformer Bezier extension initialization failed",
                    cause == null ? failure : cause);
        }
    }

    private static int defaultLevelTwoDivisions(final int conversionDivisions) {
        if (conversionDivisions >= HIGH_DETAIL_DIVISION_THRESHOLD) {
            return HIGH_DETAIL_BEZIER_DIVISIONS;
        }
        return Math.max(1, Math.min(conversionDivisions, DEFAULT_LEVEL_TWO_BEZIER_DIVISIONS));
    }

    private static ResolvedBridge resolve(final ClassLoader loader) {
        if (loader == null) {
            return null;
        }
        if (resolutionAttempted) {
            return cachedBridge;
        }
        synchronized (NativeWarpBezierBridge.class) {
            if (resolutionAttempted) {
                return cachedBridge;
            }
            try {
                final Class<?> bezierExtType = Class.forName(BEZIER_EXT_CLASS_NAME, false, loader);
                final Class<?> warpSourceType = Class.forName(WARP_SOURCE_CLASS_NAME, false, loader);
                final Class<?> controllableType = Class.forName(CONTROLLABLE_SOURCE_CLASS_NAME, false, loader);
                final Class<?> extensionBaseType = Class.forName(EXTENSION_BASE_CLASS_NAME, false, loader);
                final Constructor<?> ctor =
                        bezierExtType.getDeclaredConstructor(warpSourceType, int.class, int.class, int.class);
                ctor.setAccessible(true);
                final Method addExt = controllableType.getDeclaredMethod(
                        ADD_EXTENSION_DEFAULT_METHOD,
                        controllableType,
                        extensionBaseType,
                        int.class,
                        int.class,
                        Object.class);
                addExt.setAccessible(true);
                cachedBridge = new ResolvedBridge(warpSourceType, ctor, addExt);
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                cachedBridge = null;
            } finally {
                resolutionAttempted = true;
            }
            return cachedBridge;
        }
    }

    private record ResolvedBridge(
            Class<?> warpSourceType, Constructor<?> bezierCtor, Method addExtensionMethod) {}
}
