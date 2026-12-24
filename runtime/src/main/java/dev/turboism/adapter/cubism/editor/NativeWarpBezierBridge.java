package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.warpalt.NativeWarpAltMirrorBridge;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.WarpDeformer.BezierEditType;
import dev.turboism.sdk.cubism.model.WarpDeformer.BezierGrid;
import java.lang.ref.SoftReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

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

    private static final Map<ClassLoader, SoftReference<Optional<ResolvedBridge>>> CACHE = new WeakHashMap<>();

    private NativeWarpBezierBridge() {}

    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String TYPE = "cubism.editor-model.warp-bezier-extension.class";
    private static final String LEVEL = "cubism.editor-model.warp-bezier-extension.edit-level";
    private static final String COLUMNS = "cubism.editor-model.warp-bezier-extension.bezier-col";
    private static final String ROWS = "cubism.editor-model.warp-bezier-extension.bezier-row";
    private static final String SET_COLUMNS = "setBezierCol";
    private static final String SET_ROWS = "setBezierRow";
    private static final String INVALID_EXTENSION = "Cannot identify a unique native Bezier edit level";

    private static final String GET_EDIT_TYPE = "getCurrentWarpEditType";
    private static final String SET_EDIT_TYPE = "setCurrentWarpEditType";
    private static final String UNAVAILABLE = "Cubism cannot access the global Warp edit type";

    static BezierEditType editType(Object source) {
        try {
            Object settings =
                    NativeWarpAltMirrorBridge.warpSettings(source.getClass().getClassLoader());
            Enum<?> value = (Enum<?>)
                    MethodHandleCache.method(settings.getClass(), GET_EDIT_TYPE).invoke(settings);
            return BezierEditType.valueOf(value.name());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(UNAVAILABLE, failure);
        }
    }

    static void setEditType(Object source, BezierEditType type) {
        try {
            Object settings =
                    NativeWarpAltMirrorBridge.warpSettings(source.getClass().getClassLoader());
            Class<?> hostType =
                    MethodHandleCache.method(settings.getClass(), GET_EDIT_TYPE).getReturnType();
            final Field valueField = ReflectAccess.findField(hostType, type.name());
            if (valueField == null) {
                throw new NoSuchFieldException(type.name());
            }
            Object value = valueField.get(null);
            MethodHandleCache.method(settings.getClass(), SET_EDIT_TYPE, hostType)
                    .invoke(settings, value);
            if (editType(source) != type) throw new IllegalStateException(UNAVAILABLE);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(UNAVAILABLE, failure);
        }
    }

    static Optional<Object> extension(VerifiedMemberResolver resolver, Object source, int level) {
        Object match = null;
        for (Object entry : (Iterable<?>) resolver.invoke(EXTENSIONS, source)) {
            if (resolver.isInstance(TYPE, entry) && Integer.valueOf(level).equals(resolver.invoke(LEVEL, entry))) {
                if (match != null) throw new IllegalStateException(INVALID_EXTENSION);
                match = entry;
            }
        }
        return Optional.ofNullable(match);
    }

    static Optional<BezierGrid> read(VerifiedMemberResolver resolver, Object source, int level) {
        return extension(resolver, source, level)
                .map(entry -> new BezierGrid(
                        level, (int) resolver.invoke(COLUMNS, entry), (int) resolver.invoke(ROWS, entry)));
    }

    static void update(VerifiedMemberResolver resolver, Object source, BezierGrid grid) {
        Object entry = extension(resolver, source, grid.level()).orElseThrow();
        try {
            Method columns = MethodHandleCache.method(entry.getClass(), SET_COLUMNS, int.class);
            Method rows = MethodHandleCache.method(entry.getClass(), SET_ROWS, int.class);
            columns.invoke(entry, grid.columns());
            rows.invoke(entry, grid.rows());
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException(INVALID_EXTENSION, failure);
        }
    }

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
                    null, warpSource, levelTwo, Integer.valueOf(0), Integer.valueOf(ADD_EXTENSION_DEFAULT_MASK), null);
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
                    "Native WarpDeformer Bezier extension initialization failed", cause == null ? failure : cause);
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
        synchronized (CACHE) {
            final SoftReference<Optional<ResolvedBridge>> ref = CACHE.get(loader);
            final Optional<ResolvedBridge> cached = ref == null ? null : ref.get();
            if (cached != null) {
                return cached.orElse(null);
            }
        }
        final ResolvedBridge resolved = resolveUncached(loader);
        final Optional<ResolvedBridge> entry = Optional.ofNullable(resolved);
        synchronized (CACHE) {
            final SoftReference<Optional<ResolvedBridge>> existingRef = CACHE.get(loader);
            final Optional<ResolvedBridge> existing = existingRef == null ? null : existingRef.get();
            if (existing != null) {
                return existing.orElse(null);
            }
            CACHE.put(loader, new SoftReference<>(entry));
        }
        return resolved;
    }

    private static ResolvedBridge resolveUncached(final ClassLoader loader) {
        try {
            final Class<?> bezierExtType = Class.forName(BEZIER_EXT_CLASS_NAME, false, loader);
            final Class<?> warpSourceType = Class.forName(WARP_SOURCE_CLASS_NAME, false, loader);
            final Class<?> controllableType = Class.forName(CONTROLLABLE_SOURCE_CLASS_NAME, false, loader);
            final Class<?> extensionBaseType = Class.forName(EXTENSION_BASE_CLASS_NAME, false, loader);
            final Constructor<?> ctor = ReflectAccess.open(
                    bezierExtType.getDeclaredConstructor(warpSourceType, int.class, int.class, int.class));
            final Method addExt = ReflectAccess.open(controllableType.getDeclaredMethod(
                    ADD_EXTENSION_DEFAULT_METHOD,
                    controllableType,
                    extensionBaseType,
                    int.class,
                    int.class,
                    Object.class));
            return new ResolvedBridge(warpSourceType, ctor, addExt);
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return null;
        }
    }

    private record ResolvedBridge(Class<?> warpSourceType, Constructor<?> bezierCtor, Method addExtensionMethod) {}
}
