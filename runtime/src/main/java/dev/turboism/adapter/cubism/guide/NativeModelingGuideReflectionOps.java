package dev.turboism.adapter.cubism.guide;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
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
    private static final String DRAW_LINE_METHOD = hostSymbol("modelingGuide.drawLineMethod");

    private static final int DRAW_LINE_ARGUMENT_COUNT = 8;
    private static final Object[] EMPTY_ARGS = new Object[0];
    private static final MethodType ZERO_ARG_TYPE = MethodType.methodType(Object.class, Object.class);
    private static final MethodType FLOAT_GETTER_TYPE = MethodType.methodType(float.class, Object.class);
    private static final MethodType DRAW_LINE_TYPE = MethodType.methodType(
            void.class,
            Object.class,
            Object.class,
            Object.class,
            Object.class,
            float.class,
            float.class,
            int.class,
            Object.class);

    private static final ConcurrentHashMap<Class<?>, Optional<MethodHandle>> DRAW_LINE_HANDLES =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<DrawKey, Optional<MethodHandle>> NAMED_DRAW_HANDLES =
            new ConcurrentHashMap<>();
    private static final ClassValue<ConcurrentHashMap<String, Optional<MethodHandle>>> ZERO_ARG_HANDLES =
            new ClassValue<>() {
                @Override
                protected ConcurrentHashMap<String, Optional<MethodHandle>> computeValue(final Class<?> type) {
                    return new ConcurrentHashMap<>();
                }
            };
    private static final ClassValue<ConcurrentHashMap<String, Optional<MethodHandle>>> FLOAT_GETTER_HANDLES =
            new ClassValue<>() {
                @Override
                protected ConcurrentHashMap<String, Optional<MethodHandle>> computeValue(final Class<?> type) {
                    return new ConcurrentHashMap<>();
                }
            };
    private static final ConcurrentHashMap<Class<?>, Optional<Constructor<?>>> VECTOR_CONSTRUCTORS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ClassLoader, Optional<Constructor<?>>> POINT_CONSTRUCTORS =
            new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<ClassLoader, Optional<Constructor<?>>> CLASS_LOADER_VECTORS =
            new ConcurrentHashMap<>();

    private record DrawKey(Class<?> drawerType, String methodName) {}

    private NativeModelingGuideReflectionOps() {}

    static Object invoke(final Object target, final String name) throws ReflectiveOperationException {
        if (target == null) {
            throw new NoSuchMethodException(name);
        }
        final Class<?> type = target.getClass();
        final ConcurrentHashMap<String, Optional<MethodHandle>> byName = ZERO_ARG_HANDLES.get(type);
        Optional<MethodHandle> cached = byName.get(name);
        if (cached == null) {
            cached = byName.computeIfAbsent(name, key -> resolveZeroArgHandle(type, key));
        }
        if (cached.isPresent()) {
            try {
                return cached.get().invokeExact(target);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                throw failure;
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new InvocationTargetException(failure);
            }
        }
        return invoke(target, name, EMPTY_ARGS);
    }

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
        if (target == null) {
            throw new NoSuchMethodException(name);
        }
        final Class<?> type = target.getClass();
        final ConcurrentHashMap<String, Optional<MethodHandle>> byName = FLOAT_GETTER_HANDLES.get(type);
        Optional<MethodHandle> cached = byName.get(name);
        if (cached == null) {
            cached = byName.computeIfAbsent(name, key -> resolveFloatGetterHandle(type, key));
        }
        if (cached.isPresent()) {
            try {
                return (float) cached.get().invokeExact(target);
            } catch (ReflectiveOperationException | RuntimeException failure) {
                throw failure;
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new InvocationTargetException(failure);
            }
        }
        return ((Number) invoke(target, name)).floatValue();
    }

    static float coordinate(final Object point, final String getter) throws ReflectiveOperationException {
        return floatValue(point, getter);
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
        final Class<?> drawerType = drawer.getClass();
        final MethodHandle handle = resolveDrawHandleCached(drawerType, methodName)
                .orElseThrow(() -> new NoSuchMethodException(drawerType.getName() + "#" + methodName));
        try {
            handle.invokeExact(drawer, start, end, color, width, depth, flags, defaults);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw failure;
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    private static Optional<MethodHandle> resolveDrawHandleCached(final Class<?> drawerType, final String methodName) {
        if (DRAW_LINE_METHOD.equals(methodName)) {
            final Optional<MethodHandle> cached = DRAW_LINE_HANDLES.get(drawerType);
            if (cached != null) {
                return cached;
            }
            return DRAW_LINE_HANDLES.computeIfAbsent(drawerType, type -> resolveDrawHandle(type, DRAW_LINE_METHOD));
        }
        return NAMED_DRAW_HANDLES.computeIfAbsent(
                new DrawKey(drawerType, methodName), key -> resolveDrawHandle(key.drawerType(), key.methodName()));
    }

    private static Optional<MethodHandle> resolveZeroArgHandle(final Class<?> type, final String name) {
        for (final Method candidate : MethodHandleCache.overloads(type, name, 0)) {
            if (Modifier.isStatic(candidate.getModifiers())) {
                continue;
            }
            try {
                return Optional.of(HostHandles.virtual(candidate, ZERO_ARG_TYPE));
            } catch (HostHandles.HostMemberRefused ignored) {
                // Try the next overload or fall back to reflective invocation.
            }
        }
        return Optional.empty();
    }

    private static Optional<MethodHandle> resolveFloatGetterHandle(final Class<?> type, final String name) {
        for (final Method candidate : MethodHandleCache.overloads(type, name, 0)) {
            if (Modifier.isStatic(candidate.getModifiers()) || candidate.getReturnType() != float.class) {
                continue;
            }
            try {
                return Optional.of(HostHandles.virtual(candidate, FLOAT_GETTER_TYPE));
            } catch (HostHandles.HostMemberRefused ignored) {
                // Fall back to the boxed Number path.
            }
        }
        return Optional.empty();
    }

    private static Optional<MethodHandle> resolveDrawHandle(final Class<?> drawerType, final String methodName) {
        if (!DRAWER_CLASS.equals(drawerType.getName().replace('.', '/'))) {
            return Optional.empty();
        }
        final String vectorName = VECTOR_CLASS.replace('/', '.');
        final String colorName = COLOR_CLASS.replace('/', '.');
        for (final Method candidate :
                MethodHandleCache.declaredOverloads(drawerType, methodName, DRAW_LINE_ARGUMENT_COUNT)) {
            if (!Modifier.isStatic(candidate.getModifiers())) {
                continue;
            }
            final Class<?>[] parameters = candidate.getParameterTypes();
            if (parameters[0].isAssignableFrom(drawerType)
                    && parameters[1].getName().equals(vectorName)
                    && parameters[2].getName().equals(vectorName)
                    && parameters[3].getName().equals(colorName)
                    && parameters[4] == float.class
                    && parameters[5] == float.class
                    && parameters[6] == int.class) {
                try {
                    return Optional.of(HostHandles.unreflect(candidate).asType(DRAW_LINE_TYPE));
                } catch (HostHandles.HostMemberRefused | RuntimeException ignored) {
                    return Optional.empty();
                }
            }
        }
        return Optional.empty();
    }
}
