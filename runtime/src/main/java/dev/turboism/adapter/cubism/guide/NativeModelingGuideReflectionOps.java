package dev.turboism.adapter.cubism.guide;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectAccess;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Cached reflective host access for the native modeling-guide bridge. */
final class NativeModelingGuideReflectionOps {

    private static final String POINT_CLASS = hostSymbol("modelingGuide.pointClass");
    private static final String VECTOR_CLASS = hostSymbol("modelingGuide.vectorClass");
    private static final String COLOR_CLASS = hostSymbol("modelingGuide.colorClass");
    private static final String GUIDE_GUID_GETTER = hostSymbol("modelingGuide.guideGuidGetter");
    private static final String GUIDE_GUID_VALUE_METHOD = hostSymbol("modelingGuide.guideGuidValueMethod");
    private static final String DRAWER_CLASS = hostSymbol("modelingGuide.drawerClass");

    private static final int DRAW_LINE_ARGUMENT_COUNT = 8;
    private static final ConcurrentHashMap<DrawKey, Optional<Method>> DRAW_METHODS = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<Class<?>, Optional<Constructor<?>>> VECTOR_CONSTRUCTORS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ClassLoader, Optional<Constructor<?>>> POINT_CONSTRUCTORS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ClassLoader, Optional<Constructor<?>>> CLASS_LOADER_VECTORS =
            new ConcurrentHashMap<>();

    private record DrawKey(Class<?> drawerType, String methodName) {}

    private NativeModelingGuideReflectionOps() {}

    static Object invoke(final Object target, final String name, final Object... arguments)
            throws ReflectiveOperationException {
        if (target == null) {
            throw new NoSuchMethodException(name);
        }
        for (final Method method : MethodHandleCache.overloads(target.getClass(), name, arguments.length)) {
            try {
                return method.invoke(target, arguments);
            } catch (IllegalArgumentException ignored) {
                // Try the next overload with the same arity.
            }
        }
        throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
    }

    static float floatValue(final Object target, final String name) throws ReflectiveOperationException {
        return ((Number) invoke(target, name)).floatValue();
    }

    static float coordinate(final Object point, final String getter) throws ReflectiveOperationException {
        return ((Number) invoke(point, getter)).floatValue();
    }

    static String text(final Object target, final String name) throws ReflectiveOperationException {
        return (String) invoke(target, name);
    }

    static String guideId(final Object guide) throws ReflectiveOperationException {
        final Object guid = invoke(guide, GUIDE_GUID_GETTER);
        return (String) invoke(guid, GUIDE_GUID_VALUE_METHOD);
    }

    static Object newPoint(final ClassLoader loader, final int x, final int y) throws ReflectiveOperationException {
        final Constructor<?> constructor = POINT_CONSTRUCTORS
                .computeIfAbsent(loader, key -> {
                    try {
                        return Optional.of(ReflectAccess.publicConstructor(
                                Class.forName(POINT_CLASS.replace('/', '.'), false, key), int.class, int.class));
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        return Optional.empty();
                    }
                })
                .orElseThrow(() -> new NoSuchMethodException(POINT_CLASS));
        return constructor.newInstance(x, y);
    }

    static Object newVector(final Object template, final float x, final float y) throws ReflectiveOperationException {
        final Class<?> type = template == null
                ? Class.forName(
                        VECTOR_CLASS.replace('/', '.'), false, NativeModelingGuideReflectionOps.class.getClassLoader())
                : template.getClass();
        final Constructor<?> constructor = VECTOR_CONSTRUCTORS
                .computeIfAbsent(type, key -> {
                    try {
                        final Constructor<?> resolved =
                                ReflectAccess.declaredConstructor(key, float.class, float.class);
                        ReflectAccess.open(resolved);
                        return Optional.of(resolved);
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        return Optional.empty();
                    }
                })
                .orElseThrow(() -> new NoSuchMethodException(type.getName()));
        return constructor.newInstance(x, y);
    }

    static Object newVector(final ClassLoader loader, final float x, final float y)
            throws ReflectiveOperationException {
        final ClassLoader effectiveLoader =
                loader != null ? loader : NativeModelingGuideReflectionOps.class.getClassLoader();
        final Constructor<?> constructor = CLASS_LOADER_VECTORS
                .computeIfAbsent(effectiveLoader, key -> {
                    try {
                        final Constructor<?> resolved = ReflectAccess.declaredConstructor(
                                Class.forName(VECTOR_CLASS, false, key), float.class, float.class);
                        ReflectAccess.open(resolved);
                        return Optional.of(resolved);
                    } catch (ReflectiveOperationException | RuntimeException failure) {
                        return Optional.empty();
                    }
                })
                .orElseThrow(() -> new NoSuchMethodException(VECTOR_CLASS));
        return constructor.newInstance(x, y);
    }

    static void drawLine(
            final Object drawer,
            final Object start,
            final Object end,
            final Object color,
            final float width,
            final float depth,
            final int flags,
            final Object defaults,
            final String methodName)
            throws ReflectiveOperationException {
        if (drawer == null || start == null || end == null) {
            throw new NoSuchMethodException(methodName);
        }
        final Method method = DRAW_METHODS
                .computeIfAbsent(new DrawKey(drawer.getClass(), methodName), key -> resolveDrawMethod(key))
                .orElseThrow(() -> new NoSuchMethodException(drawer.getClass().getName() + "#" + methodName));
        method.invoke(null, drawer, start, end, color, width, depth, flags, defaults);
    }

    private static Optional<Method> resolveDrawMethod(final DrawKey key) {
        if (!DRAWER_CLASS.equals(key.drawerType().getName().replace('.', '/'))) {
            return Optional.empty();
        }
        for (final Method candidate :
                MethodHandleCache.declaredOverloads(key.drawerType(), key.methodName(), DRAW_LINE_ARGUMENT_COUNT)) {
            if (!Modifier.isStatic(candidate.getModifiers())) {
                continue;
            }
            final Class<?>[] parameters = candidate.getParameterTypes();
            final String vectorName = VECTOR_CLASS.replace('/', '.');
            final String colorName = COLOR_CLASS.replace('/', '.');
            if (parameters[0].isAssignableFrom(key.drawerType())
                    && parameters[1].getName().equals(vectorName)
                    && parameters[2].getName().equals(vectorName)
                    && parameters[3].getName().equals(colorName)
                    && parameters[4] == float.class
                    && parameters[5] == float.class
                    && parameters[6] == int.class) {
                try {
                    ReflectAccess.open(candidate);
                    return Optional.of(candidate);
                } catch (RuntimeException ignored) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }
}
