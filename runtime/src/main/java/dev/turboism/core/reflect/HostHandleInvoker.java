package dev.turboism.core.reflect;

import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Optional;

/**
 * Package-private collaborator for {@link HostHandleBinder} containing typed {@link MethodHandle}
 * invocation wrappers and fault-tolerant field/zero-arg invocation helpers.
 */
final class HostHandleInvoker {

    private HostHandleInvoker() {}

    static Object readField(final Object target, final String name) {
        if (target == null || name == null) {
            return null;
        }
        final Optional<MethodHandle> getter = HostHandleBinder.optionalDeclaredFieldGetterUp(target.getClass(), name);
        if (getter.isPresent()) {
            try {
                return getter.get().invoke(target);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return null;
            }
        }
        return ReflectAccess.readField(target, name);
    }

    static Object tryInvokeZeroArg(final Object target, final String methodName) {
        if (target == null || methodName == null) {
            return null;
        }
        try {
            final Method method = HostHandleBinder.findMethod(target.getClass(), methodName);
            if (method == null || method.getParameterCount() != 0) {
                return null;
            }
            return HostExecutableInvoker.invokeMethod(method, target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            return null;
        }
    }

    static Object readStaticField(final Class<?> owner, final String name) throws ReflectiveOperationException {
        final MethodHandle getter = HostHandleBinder.optionalDeclaredFieldGetter(owner, name)
                .or(() -> HostHandleBinder.optionalStaticFieldGetter(owner, name))
                .orElseThrow(() -> new NoSuchFieldException(owner.getName() + "." + name));
        return invoke0(getter);
    }

    static Optional<Object> optionalReadStaticField(final Class<?> owner, final String name) {
        final Optional<MethodHandle> getter = HostHandleBinder.optionalDeclaredFieldGetter(owner, name)
                .or(() -> HostHandleBinder.optionalStaticFieldGetter(owner, name));
        if (getter.isEmpty()) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(invoke0(getter.get()));
        } catch (ReflectiveOperationException failure) {
            return Optional.empty();
        }
    }

    static Object invoke0(final MethodHandle handle) throws ReflectiveOperationException {
        try {
            return handle.invoke();
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invoke1(final MethodHandle handle, final Object arg0) throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invoke2(final MethodHandle handle, final Object arg0, final Object arg1)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invoke3(final MethodHandle handle, final Object arg0, final Object arg1, final Object arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1, arg2);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invokeObjFloat(final MethodHandle handle, final Object receiver, final float value)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, value);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invokeObjBool(final MethodHandle handle, final Object receiver, final boolean value)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, value);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invokeObjObjFloat(
            final MethodHandle handle, final Object receiver, final Object arg1, final float arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, arg1, arg2);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invokeObjObjBool(
            final MethodHandle handle, final Object receiver, final Object arg1, final boolean arg2)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(receiver, arg1, arg2);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invokeFloat2(final MethodHandle handle, final float arg0, final float arg1)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invokeFloat4(
            final MethodHandle handle, final float arg0, final float arg1, final float arg2, final float arg3)
            throws ReflectiveOperationException {
        try {
            return handle.invoke(arg0, arg1, arg2, arg3);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }

    static Object invoke(final MethodHandle handle, final Object... args) throws ReflectiveOperationException {
        try {
            return handle.invokeWithArguments(args);
        } catch (Error error) {
            throw error;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw new InvocationTargetException(failure);
        }
    }
}
