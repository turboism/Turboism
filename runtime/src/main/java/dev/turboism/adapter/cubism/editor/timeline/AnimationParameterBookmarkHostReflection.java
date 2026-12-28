package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Public-member reflection with per-owner method and constructor caches for bookmark host access. */
final class AnimationParameterBookmarkHostReflection {

    private final ClassLoader loader;
    private final Map<String, Class<?>> classes = new ConcurrentHashMap<>();
    private final Map<String, List<Method>> methods = new ConcurrentHashMap<>();
    private final Map<String, List<Constructor<?>>> constructors = new ConcurrentHashMap<>();

    AnimationParameterBookmarkHostReflection(final ClassLoader loader) {
        this.loader = loader;
    }

    Class<?> load(final String internalName) {
        final Class<?> cached = classes.get(internalName);
        if (cached != null) {
            return cached;
        }
        try {
            final Class<?> loaded = HostClassCache.load(loader, internalName.replace('/', '.'), false);
            classes.put(internalName, loaded);
            return loaded;
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("Reviewed Cubism host class is missing: " + internalName, missing);
        }
    }

    Object call(final Object target, final String name, final Object... args) {
        final Class<?> owner = target.getClass();
        final String key = owner.getName() + '#' + name + '/' + args.length;
        final List<Method> candidates =
                methods.computeIfAbsent(key, ignored -> selectMethods(owner, name, args.length));
        for (final Method candidate : candidates) {
            if (matches(candidate.getParameterTypes(), args)) {
                return invoke(candidate, target, args);
            }
        }
        throw new IllegalStateException(
                "Reviewed Cubism host signature is missing: " + owner.getName() + '.' + name + '/' + args.length);
    }

    Object callStatic(final Class<?> owner, final String name, final Object... args) {
        final String key = owner.getName() + '#' + name + '/' + args.length;
        final List<Method> candidates =
                methods.computeIfAbsent(key, ignored -> selectMethods(owner, name, args.length));
        for (final Method candidate : candidates) {
            if (matches(candidate.getParameterTypes(), args)) {
                return invoke(candidate, null, args);
            }
        }
        throw new IllegalStateException(
                "Reviewed Cubism host signature is missing: " + owner.getName() + '.' + name + '/' + args.length);
    }

    Object construct(final Class<?> type, final Object... args) {
        final String key = type.getName() + '#' + args.length;
        final List<Constructor<?>> candidates =
                constructors.computeIfAbsent(key, ignored -> List.of(type.getConstructors()));
        for (final Constructor<?> candidate : candidates) {
            if (matches(candidate.getParameterTypes(), args)) {
                try {
                    return HostHandleBinder.newInstance(candidate, args);
                } catch (InvocationTargetException failure) {
                    throw rethrow(failure.getTargetException());
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Cubism rejected " + type.getName() + " construction.", failure);
                }
            }
        }
        throw new IllegalStateException(
                "No reviewed constructor of " + type.getName() + " accepts " + Arrays.toString(args) + '.');
    }

    private static List<Method> selectMethods(final Class<?> owner, final String name, final int arity) {
        final List<Method> selected = new ArrayList<>();
        for (final Method method : owner.getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == arity) {
                selected.add(method);
            }
        }
        selected.sort((left, right) -> left.toString().compareTo(right.toString()));
        if (selected.isEmpty()) {
            throw new IllegalStateException("Reviewed Cubism host member is missing: " + owner.getName() + '.' + name);
        }
        return List.copyOf(selected);
    }

    private static boolean matches(final Class<?>[] parameterTypes, final Object[] args) {
        if (parameterTypes.length != args.length) {
            return false;
        }
        for (int index = 0; index < parameterTypes.length; index++) {
            final Object argument = args[index];
            if (argument == null) {
                if (parameterTypes[index].isPrimitive()) {
                    return false;
                }
                continue;
            }
            if (!boxed(parameterTypes[index]).isAssignableFrom(argument.getClass())) {
                return false;
            }
        }
        return true;
    }

    private static Class<?> boxed(final Class<?> type) {
        if (!type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) {
            return Boolean.class;
        }
        if (type == int.class) {
            return Integer.class;
        }
        if (type == float.class) {
            return Float.class;
        }
        if (type == double.class) {
            return Double.class;
        }
        if (type == long.class) {
            return Long.class;
        }
        if (type == short.class) {
            return Short.class;
        }
        if (type == byte.class) {
            return Byte.class;
        }
        if (type == char.class) {
            return Character.class;
        }
        return Void.class;
    }

    private static Object invoke(final Method method, final Object target, final Object[] args) {
        try {
            return HostHandleBinder.invokeMethod(
                    method, Modifier.isStatic(method.getModifiers()) ? null : target, args);
        } catch (InvocationTargetException failure) {
            throw rethrow(failure.getTargetException());
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Reviewed Cubism host member is not accessible: " + method, failure);
        }
    }

    private static RuntimeException rethrow(final Throwable cause) {
        FatalErrors.rethrowIfFatal(cause);
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return new IllegalStateException("Cubism host call failed.", cause);
    }
}
