package dev.turboism.mapping.verification.resolver;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Function;

/**
 * Builds and caches dynamic proxy metadata for verified host single-abstract-method callback
 * interfaces on the host {@link ClassLoader}.
 */
final class VerifiedFunctionalProxyFactory {

    private final ClassLoader hostClassLoader;
    private final VerifiedMemberBindingSupport binding;
    private final ConcurrentMap<Class<?>, CallbackProxyMetadata> unaryCallbackProxies = new ConcurrentHashMap<>();
    private final ConcurrentMap<Class<?>, CallbackProxyMetadata> binaryCallbackProxies = new ConcurrentHashMap<>();

    VerifiedFunctionalProxyFactory(final ClassLoader hostClassLoader, final VerifiedMemberBindingSupport binding) {
        this.hostClassLoader = Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        this.binding = Objects.requireNonNull(binding, "binding");
    }

    Object invokeFunctionalArgument(
            final String methodAlias,
            final StaticSelector selector,
            final int parameterIndex,
            final Object callbackTarget) {
        if (callbackTarget == null) {
            return null;
        }
        try {
            final MethodType type = binding.resolveDescriptor(selector.descriptor());
            if (parameterIndex < 0 || parameterIndex >= type.parameterCount()) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        methodAlias, "Verified host callback parameter index is out of range.");
            }
            final Class<?> callbackType = type.parameterType(parameterIndex);
            if (!callbackType.isInstance(callbackTarget)) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        methodAlias, "Existing host callback does not match verified parameter type.");
            }
            final CallbackProxyMetadata metadata = resolveCallbackProxyMetadata(methodAlias, callbackType, 1);
            if (metadata.functionalMethod().getParameterCount() != 0) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        methodAlias, "Verified host callback is not zero-argument.");
            }
            final MethodHandle zeroArgHandle = metadata.zeroArgHandle();
            if (zeroArgHandle == null) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        methodAlias, "Chained host callback resolution failed safely.");
            }
            return zeroArgHandle.invokeExact(callbackTarget);
        } catch (InvocationTargetException failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure.getCause());
            if (failure.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    methodAlias, "Chained host callback invocation failed.");
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable exception) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(exception);
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    methodAlias, "Chained host callback resolution failed safely.");
        }
    }

    Object createFunctionalArgumentProxy(
            final String alias,
            final StaticSelector selector,
            final int parameterIndex,
            final Function<Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        try {
            final MethodType type = binding.resolveDescriptor(selector.descriptor());
            if (parameterIndex < 0 || parameterIndex >= type.parameterCount()) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified host callback parameter index is out of range.");
            }
            return createFunctionalProxy(alias, type.parameterType(parameterIndex), callback);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (IllegalArgumentException | LinkageError exception) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host callback parameter resolution failed safely.");
        }
    }

    Object createFunctionalProxy(final String alias, final Class<?> type, final Function<Object, Object> callback) {
        return createCallbackProxy(
                alias,
                type,
                1,
                arguments -> callback.apply(arguments == null || arguments.length == 0 ? null : arguments[0]));
    }

    Object createBiFunctionalListElementProxy(
            final String alias,
            final StaticSelector selector,
            final java.util.function.BiFunction<Object, Object, Object> callback) {
        Objects.requireNonNull(callback, "callback");
        final MethodType descriptor = binding.resolveDescriptor(selector.descriptor());
        final Method getter = binding.resolveInvocationMethod(selector);
        if (!VerifiedMemberBindingSupport.matchesAccess(getter.getModifiers(), selector)
                || descriptor.parameterCount() != 0
                || !java.util.List.class.isAssignableFrom(getter.getReturnType())
                || !(getter.getGenericReturnType() instanceof java.lang.reflect.ParameterizedType listType)
                || listType.getActualTypeArguments().length != 1
                || !(listType.getActualTypeArguments()[0] instanceof java.lang.reflect.ParameterizedType callbackType)
                || !(callbackType.getRawType() instanceof Class<?> type)) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified notification getter has no exact typed callback list.");
        }
        return createCallbackProxy(alias, type, 2, arguments -> callback.apply(arguments[0], arguments[1]));
    }

    private Object createCallbackProxy(
            final String alias, final Class<?> type, final int arity, final Function<Object[], Object> callback) {
        final CallbackProxyMetadata metadata = resolveCallbackProxyMetadata(alias, type, arity);
        final Method functionalMethod = metadata.functionalMethod();
        final InvocationHandler handler = (proxy, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                    case "toString" -> "VerifiedFunctionalProxy[" + alias + ']';
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (arguments == null ? null : arguments[0]);
                    default ->
                        throw VerifiedMemberBindingSupport.resolutionFailure(
                                alias, "Unsupported Object method on verified host callback proxy.");
                };
            }
            if (!method.equals(functionalMethod)) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified host callback invoked an unexpected method.");
            }
            final Object result = callback.apply(arguments);
            return method.getReturnType() == void.class ? null : result;
        };
        final Constructor<?> proxyConstructor = metadata.proxyConstructor();
        if (proxyConstructor != null) {
            try {
                return HostHandleBinder.newInstance(proxyConstructor, handler);
            } catch (InvocationTargetException failure) {
                dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure.getCause());
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified host callback proxy instantiation failed safely.");
            } catch (InstantiationException | IllegalAccessException | IllegalArgumentException failure) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified host callback proxy instantiation failed safely.");
            }
        }
        return Proxy.newProxyInstance(hostClassLoader, new Class<?>[] {type}, handler);
    }

    private CallbackProxyMetadata resolveCallbackProxyMetadata(
            final String alias, final Class<?> type, final int arity) {
        final java.util.concurrent.ConcurrentMap<Class<?>, CallbackProxyMetadata> cache =
                arity == 1 ? unaryCallbackProxies : binaryCallbackProxies;
        final CallbackProxyMetadata cached = cache.get(type);
        if (cached != null) {
            return cached;
        }
        if (arity == 1 && type.getClassLoader() != hostClassLoader) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host classloader attestation no longer matches.");
        }
        try {
            if (HostClassCache.load(hostClassLoader, type.getName(), false) != type) {
                throw VerifiedMemberBindingSupport.resolutionFailure(
                        alias, "Verified host classloader attestation no longer matches.");
            }
        } catch (ClassNotFoundException failure) {
            throw VerifiedMemberBindingSupport.resolutionFailure(alias, "Verified host callback class is unavailable.");
        }
        if (!type.isInterface()) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host callback type is not an interface.");
        }
        final Method[] abstractMethods = Arrays.stream(type.getMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .filter(method -> method.getDeclaringClass() != Object.class)
                .toArray(Method[]::new);
        if (abstractMethods.length != 1) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host callback type is not a single-abstract-method interface.");
        }
        final Method functionalMethod = abstractMethods[0];
        if (functionalMethod.getParameterCount() > arity || (arity == 2 && functionalMethod.getParameterCount() != 2)) {
            throw VerifiedMemberBindingSupport.resolutionFailure(
                    alias, "Verified host callback method accepts too many arguments.");
        }
        final MethodHandle zeroArgHandle =
                functionalMethod.getParameterCount() == 0 ? resolveZeroArgCallbackHandle(functionalMethod) : null;
        final Constructor<?> proxyConstructor = resolveCallbackProxyConstructor(type);
        final CallbackProxyMetadata resolved =
                new CallbackProxyMetadata(functionalMethod, zeroArgHandle, proxyConstructor);
        final CallbackProxyMetadata existing = cache.putIfAbsent(type, resolved);
        return existing == null ? resolved : existing;
    }

    private static MethodHandle resolveZeroArgCallbackHandle(final Method functionalMethod) {
        try {
            Method targetMethod = functionalMethod;
            if (!Modifier.isPublic(functionalMethod.getDeclaringClass().getModifiers())
                    || !Modifier.isPublic(functionalMethod.getModifiers())) {
                // Open a fresh Method copy so the cached Method in CallbackProxyMetadata never has
                // its accessibility state mutated in place.
                targetMethod = VerifiedMethodCallSite.freshDeclaredMethodCopy(functionalMethod);
                if (targetMethod == null || !targetMethod.trySetAccessible()) {
                    return null;
                }
            }
            final MethodHandle unreflected = MethodHandles.lookup().unreflect(targetMethod);
            final MethodHandle guarded = MethodHandles.catchException(
                    unreflected,
                    Throwable.class,
                    VerifiedMethodCallSite.hostFailureWrapperFor(
                            unreflected.type().returnType()));
            return guarded.asType(MethodType.methodType(Object.class, Object.class));
        } catch (IllegalAccessException | LinkageError | RuntimeException unavailable) {
            return null;
        }
    }

    private Constructor<?> resolveCallbackProxyConstructor(final Class<?> type) {
        try {
            final Class<?> proxyClass = Proxy.newProxyInstance(
                            hostClassLoader, new Class<?>[] {type}, (proxy, method, arguments) -> null)
                    .getClass();
            final Constructor<?> constructor = HostHandleBinder.publicConstructor(proxyClass, InvocationHandler.class);
            if (!constructor.canAccess(null) && !constructor.trySetAccessible()) {
                return null;
            }
            return constructor;
        } catch (NoSuchMethodException | SecurityException | IllegalArgumentException unavailable) {
            return null;
        }
    }

    private record CallbackProxyMetadata(
            Method functionalMethod, MethodHandle zeroArgHandle, Constructor<?> proxyConstructor) {}
}
