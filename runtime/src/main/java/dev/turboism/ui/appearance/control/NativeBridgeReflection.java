package dev.turboism.ui.appearance.control;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Reflection primitives shared by the native appearance bridges. */
final class NativeBridgeReflection {

    /**
     * Invokes a no-argument method and returns {@code null} when the method stays inaccessible.
     *
     * @param target the receiver
     * @param name the method name
     * @return the invocation result, or {@code null} when the method cannot be opened
     * @throws ReflectiveOperationException when the invocation itself fails
     */
    static Object invoke(final Object target, final String name) throws ReflectiveOperationException {
        final Method method = MethodHandleCache.method(target.getClass(), name);
        if (!method.canAccess(target) && !method.trySetAccessible()) {
            return null;
        }
        return HostHandleBinder.invokeMethod(method, target);
    }

    /**
     * Reports whether {@code type} or one of its superclasses carries the expected binary name.
     *
     * @param type the class to inspect
     * @param expected the fully qualified class name to match
     * @return {@code true} when the type or a superclass matches
     */
    static boolean isTypeOrSuper(final Class<?> type, final String expected) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current.getName().equals(expected)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether {@code type} or one of its superclasses is {@code expected}.
     *
     * <p>The identity walk answers the same question as the binary-name walk above without rebuilding
     * a name per cell: a class's name maps to exactly one class per class loader, and every caller
     * checks the loader separately.</p>
     *
     * @param type the class to inspect
     * @param expected the class a supertype must be
     * @return {@code true} when the type or a superclass is {@code expected}
     */
    static boolean isTypeOrSuper(final Class<?> type, final Class<?> expected) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            if (current == expected) {
                return true;
            }
        }
        return false;
    }

    private NativeBridgeReflection() {}

    /**
     * Per-installation host coordinates: the selector names converted to binary names once, plus the
     * {@link HostClassCache} that resolves those names through the admitted host loader.
     *
     * <p>Built when a bridge is installed, so a paint no longer calls {@code Class.forName} or
     * {@code replace('/', '.')}. Host classes that the Editor has not loaded yet stay resolvable
     * because the class lookup is performed on first use and its result is cached per installation,
     * while the member handles themselves are cached per host {@link Class} by
     * {@link NativeBridgeMemberCache}.</p>
     *
     * <p>Every lookup is fail-closed against a foreign look-alike: an object only matches when it was
     * loaded by the admitted host loader, exactly like the selector contracts these bridges used to
     * evaluate per cell.</p>
     */
    static final class HostTypes {

        private final ClassLoader hostLoader;
        private final HostClassCache classes;
        private final Map<String, String> binaryNames;

        /**
         * @param hostLoader the admitted host loader host classes must come from
         * @param internalNames every internal name this installation resolves
         */
        HostTypes(final ClassLoader hostLoader, final String... internalNames) {
            this.hostLoader = Objects.requireNonNull(hostLoader, "hostLoader");
            this.classes = new HostClassCache(hostLoader);
            final Map<String, String> names = new HashMap<>(internalNames.length * 2);
            for (final String internalName : internalNames) {
                names.put(internalName, internalName.replace('/', '.'));
            }
            this.binaryNames = Map.copyOf(names);
        }

        /**
         * Resolves one of this installation's host classes.
         *
         * @param internalName the selector's internal name
         * @return the loaded class, or {@code null} when the name is unknown or the loader cannot
         *     resolve it
         */
        Class<?> type(final String internalName) {
            final String binaryName = binaryNames.get(internalName);
            return binaryName == null ? null : classes.optionalLoad(binaryName).orElse(null);
        }

        /**
         * Reports whether {@code value} is exactly the host class named by {@code internalName}.
         *
         * @param value the object to classify
         * @param internalName the selector's internal name
         * @return {@code true} when the object's class is that host class from the host loader
         */
        boolean exact(final Object value, final String internalName) {
            if (value == null) {
                return false;
            }
            final Class<?> expected = type(internalName);
            return expected != null
                    && value.getClass() == expected
                    && value.getClass().getClassLoader() == hostLoader;
        }

        /**
         * Reports whether {@code value} is the host class named by {@code internalName} or a subclass of
         * it, and was loaded by the host loader.
         *
         * @param value the object to classify
         * @param internalName the selector's internal name
         * @return {@code true} when the object matches that host type or one of its subclasses
         */
        boolean isTypeOrSuper(final Object value, final String internalName) {
            if (value == null) {
                return false;
            }
            final Class<?> expected = type(internalName);
            return expected != null
                    && value.getClass().getClassLoader() == hostLoader
                    && NativeBridgeReflection.isTypeOrSuper(value.getClass(), expected);
        }

        /**
         * Reads an instance field, tolerating every ordinary failure.
         *
         * @param target the receiver; {@code null} yields {@code null}
         * @param name the field name
         * @return the field value, or {@code null} when absent, unopenable or failing
         */
        Object field(final Object target, final String name) {
            if (target == null) {
                return null;
            }
            final Optional<MethodHandle> reader = NativeBridgeMemberCache.fieldReader(target.getClass(), name);
            if (reader.isEmpty()) {
                return null;
            }
            try {
                return invokeMember(reader.orElseThrow(), target);
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                return null;
            }
        }

        /**
         * Invokes a host member taking no arguments.
         *
         * @param target the receiver; {@code null} yields {@code null}
         * @param name the method name
         * @return the invocation result, or {@code null} when the member is absent or unopenable
         * @throws ReflectiveOperationException when the invocation itself fails
         */
        Object zeroArg(final Object target, final String name) throws ReflectiveOperationException {
            if (target == null) {
                return null;
            }
            final Optional<MethodHandle> member = NativeBridgeMemberCache.zeroArg(target.getClass(), name);
            return member.isEmpty() ? null : invokeMember(member.orElseThrow(), target);
        }

        /**
         * Invokes the method declared on the receiver's exact class taking no arguments.
         *
         * @param target the receiver; {@code null} yields {@code null}
         * @param name the method name
         * @return the invocation result, or {@code null} when the member is absent or unopenable
         * @throws ReflectiveOperationException when the invocation itself fails
         */
        Object declaredZeroArg(final Object target, final String name) throws ReflectiveOperationException {
            if (target == null) {
                return null;
            }
            final Optional<MethodHandle> member = NativeBridgeMemberCache.declaredZeroArg(target.getClass(), name);
            return member.isEmpty() ? null : invokeMember(member.orElseThrow(), target);
        }

        /**
         * Invokes the static host accessor on {@code owner} that takes the panel itself.
         *
         * @param owner the class declaring the static accessor
         * @param name the method name
         * @param argument the panel to pass as the only argument
         * @return the invocation result, or {@code null} when the member is absent or unopenable
         * @throws ReflectiveOperationException when the invocation itself fails
         */
        Object staticOneArg(final Class<?> owner, final String name, final Object argument)
                throws ReflectiveOperationException {
            final Optional<MethodHandle> member = NativeBridgeMemberCache.staticOneArg(owner, name);
            return member.isEmpty() ? null : invokeMember(member.orElseThrow(), argument);
        }

        /**
         * Invokes the host member taking one {@code int}, without boxing it.
         *
         * @param target the receiver
         * @param name the method name
         * @param value the argument
         * @return the invocation result, or {@code null} when the member is absent or unopenable
         * @throws ReflectiveOperationException when the invocation itself fails
         */
        Object intArg(final Object target, final String name, final int value) throws ReflectiveOperationException {
            final Optional<MethodHandle> member = NativeBridgeMemberCache.intArg(target.getClass(), name);
            return member.isEmpty() ? null : invokeMember(member.orElseThrow(), target, value);
        }

        /**
         * Resolves a host id object's string value through the installation's verified accessors.
         *
         * @param source the host object carrying the id
         * @param idMethod the method returning the id object
         * @param idStringMethod the method returning the id as a string
         * @return the non-blank id, or {@code null} when it cannot be read
         * @throws ReflectiveOperationException when an invocation itself fails
         */
        String idString(final Object source, final String idMethod, final String idStringMethod)
                throws ReflectiveOperationException {
            final Object id = zeroArg(source, idMethod);
            final Object value = id == null ? null : zeroArg(id, idStringMethod);
            return value instanceof String text && !text.isBlank() ? text : null;
        }

        private static Object invokeMember(final MethodHandle member, final Object receiver)
                throws ReflectiveOperationException {
            try {
                return member.invoke(receiver);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new InvocationTargetException(failure);
            }
        }

        private static Object invokeMember(final MethodHandle member, final Object receiver, final int value)
                throws ReflectiveOperationException {
            try {
                return member.invoke(receiver, value);
            } catch (Error error) {
                throw error;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new InvocationTargetException(failure);
            }
        }
    }
}
