package dev.turboism.script.gateway;

import java.lang.reflect.Array;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves and caches generic callback and hook return types as immutable {@link SdkTypeDescriptor}
 * trees for wire return decoding.
 */
final class CallbackReturnTypeResolver {

    private static final SdkTypeDescriptor OBJECT_DESCRIPTOR = SdkTypeDescriptor.of(Object.class);

    private static final ConcurrentHashMap<Method, SdkTypeDescriptor> METHOD_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<CacheKey, SdkTypeDescriptor> PROXY_CACHE = new ConcurrentHashMap<>();

    private record CacheKey(SdkTypeDescriptor interfaceDescriptor, Method method) {}

    private CallbackReturnTypeResolver() {}

    static SdkTypeDescriptor resolve(final Method method) {
        Objects.requireNonNull(method, "method");
        final SdkTypeDescriptor cached = METHOD_CACHE.get(method);
        if (cached != null) {
            return cached;
        }
        return METHOD_CACHE.computeIfAbsent(method, CallbackReturnTypeResolver::computeForMethod);
    }

    static SdkTypeDescriptor resolve(final SdkTypeDescriptor interfaceDescriptor, final Method method) {
        Objects.requireNonNull(interfaceDescriptor, "interfaceDescriptor");
        Objects.requireNonNull(method, "method");
        if (!interfaceDescriptor.isParameterized() && interfaceDescriptor.rawType() == method.getDeclaringClass()) {
            return resolve(method);
        }
        final CacheKey key = new CacheKey(interfaceDescriptor, method);
        final SdkTypeDescriptor cached = PROXY_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        return PROXY_CACHE.computeIfAbsent(key, CallbackReturnTypeResolver::computeForProxy);
    }

    private static SdkTypeDescriptor computeForMethod(final Method method) {
        return resolveJavaType(method.getGenericReturnType(), Map.of(), new HashSet<>());
    }

    private static SdkTypeDescriptor computeForProxy(final CacheKey key) {
        final Map<TypeVariable<?>, SdkTypeDescriptor> bindings = new HashMap<>();
        collectTypeBindings(key.interfaceDescriptor(), bindings, new HashSet<>());
        return resolveJavaType(key.method().getGenericReturnType(), bindings, new HashSet<>());
    }

    private static void collectTypeBindings(
            final SdkTypeDescriptor descriptor,
            final Map<TypeVariable<?>, SdkTypeDescriptor> bindings,
            final Set<Class<?>> visited) {
        final Class<?> rawType = descriptor.rawType();
        if (!visited.add(rawType)) {
            return;
        }
        final TypeVariable<?>[] typeParams = rawType.getTypeParameters();
        if (descriptor.typeArgumentCount() == typeParams.length) {
            for (int i = 0; i < typeParams.length; i++) {
                bindings.putIfAbsent(typeParams[i], descriptor.typeArgument(i));
            }
        }
        for (Type superInterface : rawType.getGenericInterfaces()) {
            collectSuperTypeBindings(superInterface, bindings, visited);
        }
        final Type superClass = rawType.getGenericSuperclass();
        if (superClass != null) {
            collectSuperTypeBindings(superClass, bindings, visited);
        }
    }

    private static void collectSuperTypeBindings(
            final Type superType, final Map<TypeVariable<?>, SdkTypeDescriptor> bindings, final Set<Class<?>> visited) {
        if (superType instanceof ParameterizedType pt && pt.getRawType() instanceof Class<?> superClass) {
            final Type[] rawArgs = pt.getActualTypeArguments();
            final SdkTypeDescriptor[] resolvedArgs = new SdkTypeDescriptor[rawArgs.length];
            for (int i = 0; i < rawArgs.length; i++) {
                resolvedArgs[i] = resolveJavaType(rawArgs[i], bindings, new HashSet<>());
            }
            final SdkTypeDescriptor superDesc = resolvedArgs.length == 0
                    ? SdkTypeDescriptor.of(superClass)
                    : SdkTypeDescriptor.of(superClass, resolvedArgs);
            collectTypeBindings(superDesc, bindings, visited);
        } else if (superType instanceof Class<?> superClass) {
            collectTypeBindings(SdkTypeDescriptor.of(superClass), bindings, visited);
        }
    }

    private static SdkTypeDescriptor resolveJavaType(
            final Type type,
            final Map<TypeVariable<?>, SdkTypeDescriptor> bindings,
            final Set<TypeVariable<?>> resolving) {
        if (type instanceof Class<?> cls) {
            return SdkTypeDescriptor.of(cls);
        }
        if (type instanceof ParameterizedType pt) {
            if (!(pt.getRawType() instanceof Class<?> rawClass)) {
                return OBJECT_DESCRIPTOR;
            }
            final Type[] rawArgs = pt.getActualTypeArguments();
            if (rawArgs.length == 0 || !shouldPreserveTypeArguments(rawClass, rawArgs.length)) {
                return SdkTypeDescriptor.of(rawClass);
            }
            final SdkTypeDescriptor[] resolvedArgs = new SdkTypeDescriptor[rawArgs.length];
            for (int i = 0; i < rawArgs.length; i++) {
                resolvedArgs[i] = resolveJavaType(rawArgs[i], bindings, resolving);
            }
            return SdkTypeDescriptor.of(rawClass, resolvedArgs);
        }
        if (type instanceof TypeVariable<?> tv) {
            final SdkTypeDescriptor bound = bindings.get(tv);
            if (bound != null) {
                return bound;
            }
            if (!resolving.add(tv)) {
                return OBJECT_DESCRIPTOR;
            }
            try {
                final Type[] bounds = tv.getBounds();
                if (bounds.length == 0) {
                    return OBJECT_DESCRIPTOR;
                }
                return resolveJavaType(bounds[0], bindings, resolving);
            } finally {
                resolving.remove(tv);
            }
        }
        if (type instanceof WildcardType wt) {
            if (wt.getLowerBounds().length > 0) {
                return OBJECT_DESCRIPTOR;
            }
            final Type[] upperBounds = wt.getUpperBounds();
            if (upperBounds.length == 0) {
                return OBJECT_DESCRIPTOR;
            }
            return resolveJavaType(upperBounds[0], bindings, resolving);
        }
        if (type instanceof GenericArrayType gat) {
            int dims = 0;
            Type current = gat;
            while (current instanceof GenericArrayType arr) {
                dims++;
                current = arr.getGenericComponentType();
            }
            final Class<?> leafRaw =
                    resolveJavaType(current, bindings, resolving).rawType();
            if (leafRaw == void.class) {
                return OBJECT_DESCRIPTOR;
            }
            Class<?> arrayClass = leafRaw;
            for (int i = 0; i < dims; i++) {
                arrayClass = Array.newInstance(arrayClass, 0).getClass();
            }
            return SdkTypeDescriptor.of(arrayClass);
        }
        return OBJECT_DESCRIPTOR;
    }

    private static boolean shouldPreserveTypeArguments(final Class<?> rawClass, final int argCount) {
        if (rawClass == Optional.class) {
            return argCount == 1;
        }
        if (Map.class.isAssignableFrom(rawClass)) {
            return argCount == 2;
        }
        if (Set.class.isAssignableFrom(rawClass)
                || Collection.class.isAssignableFrom(rawClass)
                || Iterable.class.isAssignableFrom(rawClass)) {
            return argCount == 1;
        }
        return rawClass.isInterface();
    }
}
