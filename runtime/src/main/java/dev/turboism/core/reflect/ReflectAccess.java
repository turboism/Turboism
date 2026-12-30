package dev.turboism.core.reflect;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Single entry point for locating and opening host members that are not public.
 *
 * <p>{@link #open(AccessibleObject)} is the replacement for {@code member.setAccessible(true)}:
 * access that is refused fails with the same {@link InaccessibleObjectException} (and
 * {@link SecurityException} still propagates), but through {@link AccessibleObject#trySetAccessible()}
 * so the refusal carries a message naming the member and call sites stay greppable.</p>
 *
 * <p>The lookup helpers below ({@link #findField(Class, String)}, {@link #readField(Object, String)},
 * {@link #findMethod(Class, String, Class[])}, {@link #tryInvokeZeroArg(Object, String)}) replace the
 * per-class hierarchy walks that used to be copy-pasted across the host adapter and appearance
 * bridges. They resolve through {@link MethodHandleCache}, so a given {@code (kind, class, name,
 * signature)} is walked and opened once per class loader and every later call is a map hit.</p>
 *
 * <p>Two failure policies exist on purpose and are not interchangeable:</p>
 * <ul>
 *   <li>the {@code find*} helpers are <em>fail-closed</em> on access — an unopenable member
 *       surfaces as {@link InaccessibleObjectException}, exactly as {@code setAccessible(true)} did,
 *       so a host contract that silently loses its access cannot degrade into a no-op;</li>
 *   <li>{@link #readField(Object, String)} and {@link #tryInvokeZeroArg(Object, String)} are the
 *       explicitly <em>null-tolerant</em> variants used by best-effort bridges: they report {@code
 *       null} for a missing member, a missing access grant, {@code null} input, or a throwing
 *       target. Call sites that must not swallow a broken contract use {@link #findField(Class,
 *       String)}/{@link #findMethod(Class, String, Class[])} and apply their own policy.</li>
 * </ul>
 *
 * <p>Neither policy produces a {@link java.lang.invoke.MethodHandle}. A hot host path that wants a
 * bound call site — the {@code adapter.cubism.optimization} bridges — uses {@link HostHandles}
 * instead: exact descriptor, private lookup with a public fallback, and a named
 * {@link HostHandles.Refusal} instead of a {@code null}. This class stays the reflective,
 * best-effort API the UI adapters call by member name; the two are not interchangeable.</p>
 */
public final class ReflectAccess {

    private static final Class<?>[] NO_PARAMETER_TYPES = new Class<?>[0];

    private static final ClassValue<List<Class<?>>> HIERARCHY = new ClassValue<>() {
        @Override
        protected List<Class<?>> computeValue(final Class<?> type) {
            final List<Class<?>> chain = new ArrayList<>();
            for (Class<?> current = type; current != null; current = current.getSuperclass()) {
                chain.add(current);
            }
            return List.copyOf(chain);
        }
    };

    private static final ClassValue<List<Field>> DECLARED_FIELDS_UP = new ClassValue<>() {
        @Override
        protected List<Field> computeValue(final Class<?> type) {
            final List<Field> fields = new ArrayList<>();
            for (final Class<?> current : HIERARCHY.get(type)) {
                if (current == Object.class) {
                    continue;
                }
                fields.addAll(Arrays.asList(current.getDeclaredFields()));
            }
            return List.copyOf(fields);
        }
    };

    private static final ClassValue<List<Method>> DECLARED_METHODS_UP = new ClassValue<>() {
        @Override
        protected List<Method> computeValue(final Class<?> type) {
            final List<Method> methods = new ArrayList<>();
            for (final Class<?> current : HIERARCHY.get(type)) {
                methods.addAll(Arrays.asList(current.getDeclaredMethods()));
            }
            return List.copyOf(methods);
        }
    };

    private static final ClassValue<List<Field>> DECLARED_FIELDS = new ClassValue<>() {
        @Override
        protected List<Field> computeValue(final Class<?> type) {
            return List.of(type.getDeclaredFields());
        }
    };

    private static final ClassValue<List<Method>> DECLARED_METHODS = new ClassValue<>() {
        @Override
        protected List<Method> computeValue(final Class<?> type) {
            return List.of(type.getDeclaredMethods());
        }
    };

    private static final ClassValue<List<Method>> PUBLIC_METHODS = new ClassValue<>() {
        @Override
        protected List<Method> computeValue(final Class<?> type) {
            return List.of(type.getMethods());
        }
    };

    private static final ClassValue<List<Constructor<?>>> DECLARED_CONSTRUCTORS = new ClassValue<>() {
        @Override
        protected List<Constructor<?>> computeValue(final Class<?> type) {
            return List.of(type.getDeclaredConstructors());
        }
    };

    private static final ClassValue<List<Constructor<?>>> PUBLIC_CONSTRUCTORS = new ClassValue<>() {
        @Override
        protected List<Constructor<?>> computeValue(final Class<?> type) {
            return List.of(type.getConstructors());
        }
    };

    private static final ClassValue<ConcurrentHashMap<String, Optional<Field>>> PUBLIC_FIELDS = new ClassValue<>() {
        @Override
        protected ConcurrentHashMap<String, Optional<Field>> computeValue(final Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    private static final ClassValue<ConcurrentHashMap<List<Class<?>>, Optional<Constructor<?>>>>
            DECLARED_CTOR_BY_PARAMS = new ClassValue<>() {
                @Override
                protected ConcurrentHashMap<List<Class<?>>, Optional<Constructor<?>>> computeValue(
                        final Class<?> type) {
                    return new ConcurrentHashMap<>();
                }
            };

    private static final ClassValue<ConcurrentHashMap<List<Class<?>>, Optional<Constructor<?>>>> PUBLIC_CTOR_BY_PARAMS =
            new ClassValue<>() {
                @Override
                protected ConcurrentHashMap<List<Class<?>>, Optional<Constructor<?>>> computeValue(
                        final Class<?> type) {
                    return new ConcurrentHashMap<>();
                }
            };

    private ReflectAccess() {}

    /**
     * Returns all fields declared directly on {@code type}.
     *
     * @param type the declaring class; {@code null} yields an empty list
     * @return immutable list of declared fields
     */
    public static List<Field> declaredFields(final Class<?> type) {
        return type == null ? List.of() : DECLARED_FIELDS.get(type);
    }

    /**
     * Returns all methods declared directly on {@code type}.
     *
     * @param type the declaring class; {@code null} yields an empty list
     * @return immutable list of declared methods
     */
    public static List<Method> declaredMethods(final Class<?> type) {
        return type == null ? List.of() : DECLARED_METHODS.get(type);
    }

    /**
     * Returns all public methods on {@code type} (including inherited public methods).
     *
     * @param type the target class; {@code null} yields an empty list
     * @return immutable list of public methods
     */
    public static List<Method> publicMethods(final Class<?> type) {
        return type == null ? List.of() : PUBLIC_METHODS.get(type);
    }

    /**
     * Returns all constructors declared directly on {@code type}.
     *
     * @param type the declaring class; {@code null} yields an empty list
     * @return immutable list of declared constructors
     */
    public static List<Constructor<?>> declaredConstructors(final Class<?> type) {
        return type == null ? List.of() : DECLARED_CONSTRUCTORS.get(type);
    }

    /**
     * Returns all public constructors on {@code type}.
     *
     * @param type the target class; {@code null} yields an empty list
     * @return immutable list of public constructors
     */
    public static List<Constructor<?>> publicConstructors(final Class<?> type) {
        return type == null ? List.of() : PUBLIC_CONSTRUCTORS.get(type);
    }

    /**
     * Finds and opens a field declared directly on {@code type}.
     *
     * @param type the declaring class
     * @param name the exact field name
     * @return the opened declared field
     * @throws NoSuchFieldException when {@code type} declares no such field
     */
    public static Field declaredField(final Class<?> type, final String name) throws NoSuchFieldException {
        if (type == null || name == null) {
            throw new NoSuchFieldException(String.valueOf(name));
        }
        return open(MethodHandleCache.declaredField(type, name));
    }

    /**
     * Finds and opens a field declared directly on {@code type}, or returns {@code null} if absent.
     *
     * @param type the declaring class
     * @param name the exact field name
     * @return the opened declared field, or {@code null} when absent
     */
    public static Field optionalDeclaredField(final Class<?> type, final String name) {
        if (type == null || name == null) {
            return null;
        }
        try {
            return open(MethodHandleCache.declaredField(type, name));
        } catch (NoSuchFieldException absent) {
            return null;
        }
    }

    /**
     * Finds a public field on {@code type} (including inherited public fields).
     *
     * @param type the target class
     * @param name the exact field name
     * @return the public field
     * @throws NoSuchFieldException when no such public field exists
     */
    public static Field publicField(final Class<?> type, final String name) throws NoSuchFieldException {
        final Field found = optionalPublicField(type, name);
        if (found == null) {
            throw new NoSuchFieldException((type == null ? "null" : type.getName()) + "." + name);
        }
        return found;
    }

    /**
     * Finds a public field on {@code type}, or returns {@code null} if absent.
     *
     * @param type the target class
     * @param name the exact field name
     * @return the public field, or {@code null} when absent
     */
    public static Field optionalPublicField(final Class<?> type, final String name) {
        if (type == null || name == null) {
            return null;
        }
        return PUBLIC_FIELDS
                .get(type)
                .computeIfAbsent(name, fieldName -> {
                    try {
                        return Optional.of(type.getField(fieldName));
                    } catch (NoSuchFieldException absent) {
                        return Optional.empty();
                    }
                })
                .orElse(null);
    }

    /**
     * Finds and opens a method declared directly on {@code type}.
     *
     * @param type the declaring class
     * @param name the exact method name
     * @param parameterTypes exact parameter types
     * @return the opened declared method
     * @throws NoSuchMethodException when no matching declared method exists
     */
    public static Method declaredMethod(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        if (type == null || name == null) {
            throw new NoSuchMethodException(String.valueOf(name));
        }
        return MethodHandleCache.declared(type, name, parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes);
    }

    /**
     * Finds and opens a method declared directly on {@code type}, or returns {@code null} if absent.
     *
     * @param type the declaring class
     * @param name the exact method name
     * @param parameterTypes exact parameter types
     * @return the opened declared method, or {@code null} when absent
     */
    public static Method optionalDeclaredMethod(
            final Class<?> type, final String name, final Class<?>... parameterTypes) {
        if (type == null || name == null) {
            return null;
        }
        try {
            return MethodHandleCache.declared(type, name, parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    /**
     * Finds a public method on {@code type} (including inherited public methods).
     *
     * @param type the target class
     * @param name the exact method name
     * @param parameterTypes exact parameter types
     * @return the public method
     * @throws NoSuchMethodException when no matching public method exists
     */
    public static Method publicMethod(final Class<?> type, final String name, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        if (type == null || name == null) {
            throw new NoSuchMethodException(String.valueOf(name));
        }
        return MethodHandleCache.method(type, name, parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes);
    }

    /**
     * Finds a public method on {@code type}, or returns {@code null} if absent.
     *
     * @param type the target class
     * @param name the exact method name
     * @param parameterTypes exact parameter types
     * @return the public method, or {@code null} when absent
     */
    public static Method optionalPublicMethod(
            final Class<?> type, final String name, final Class<?>... parameterTypes) {
        if (type == null || name == null) {
            return null;
        }
        try {
            return MethodHandleCache.method(type, name, parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes);
        } catch (NoSuchMethodException absent) {
            return null;
        }
    }

    /**
     * Finds and opens a constructor declared directly on {@code type}.
     *
     * @param type the declaring class
     * @param parameterTypes exact constructor parameter types
     * @return the opened declared constructor
     * @throws NoSuchMethodException when no matching declared constructor exists
     */
    public static Constructor<?> declaredConstructor(final Class<?> type, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        final Constructor<?> found = optionalDeclaredConstructor(type, parameterTypes);
        if (found == null) {
            throw new NoSuchMethodException((type == null ? "null" : type.getName()) + ".<init>");
        }
        return found;
    }

    /**
     * Finds and opens a constructor declared directly on {@code type}, or returns {@code null} if
     * absent.
     *
     * @param type the declaring class
     * @param parameterTypes exact constructor parameter types
     * @return the opened declared constructor, or {@code null} when absent
     */
    public static Constructor<?> optionalDeclaredConstructor(final Class<?> type, final Class<?>... parameterTypes) {
        if (type == null) {
            return null;
        }
        final Class<?>[] params = parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes;
        final List<Class<?>> key = params.length == 0 ? List.of() : List.of(params);
        final Optional<Constructor<?>> found = DECLARED_CTOR_BY_PARAMS.get(type).computeIfAbsent(key, unused -> {
            try {
                return Optional.of(open(type.getDeclaredConstructor(params)));
            } catch (NoSuchMethodException absent) {
                return Optional.empty();
            }
        });
        return found.orElse(null);
    }

    /**
     * Finds a public constructor on {@code type}.
     *
     * @param type the target class
     * @param parameterTypes exact constructor parameter types
     * @return the public constructor
     * @throws NoSuchMethodException when no matching public constructor exists
     */
    public static Constructor<?> publicConstructor(final Class<?> type, final Class<?>... parameterTypes)
            throws NoSuchMethodException {
        final Constructor<?> found = optionalPublicConstructor(type, parameterTypes);
        if (found == null) {
            throw new NoSuchMethodException((type == null ? "null" : type.getName()) + ".<init>");
        }
        return found;
    }

    /**
     * Finds a public constructor on {@code type}, or returns {@code null} if absent.
     *
     * @param type the target class
     * @param parameterTypes exact constructor parameter types
     * @return the public constructor, or {@code null} when absent
     */
    public static Constructor<?> optionalPublicConstructor(final Class<?> type, final Class<?>... parameterTypes) {
        if (type == null) {
            return null;
        }
        final Class<?>[] params = parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes;
        final List<Class<?>> key = params.length == 0 ? List.of() : List.of(params);
        final Optional<Constructor<?>> found = PUBLIC_CTOR_BY_PARAMS.get(type).computeIfAbsent(key, unused -> {
            try {
                return Optional.of(type.getConstructor(params));
            } catch (NoSuchMethodException absent) {
                return Optional.empty();
            }
        });
        return found.orElse(null);
    }

    /**
     * Returns the immutable superclass chain starting at {@code type} and walking up via
     * {@link Class#getSuperclass()}.
     *
     * <p>The result is cached per class via {@link ClassValue} so unloaded class loaders are never
     * retained.</p>
     *
     * @param type the starting class; {@code null} yields an empty list
     * @return immutable list containing {@code type} followed by each superclass
     */
    public static List<Class<?>> hierarchy(final Class<?> type) {
        return type == null ? List.of() : HIERARCHY.get(type);
    }

    /**
     * Returns all fields declared on {@code type} and its non-{@link Object} superclasses in
     * subclass-first order.
     *
     * <p>No access policy is applied to the returned {@link Field} instances; callers retain their
     * own {@link #open(AccessibleObject)} or {@link Field#trySetAccessible()} handling. The list is
     * cached per class via {@link ClassValue}.</p>
     *
     * @param type the starting class; {@code null} yields an empty list
     * @return immutable list of declared fields across the class hierarchy
     */
    public static List<Field> declaredFieldsUp(final Class<?> type) {
        return type == null ? List.of() : DECLARED_FIELDS_UP.get(type);
    }

    /**
     * Returns all methods declared on {@code type} and its superclasses in subclass-first order.
     *
     * <p>No access policy is applied to the returned {@link Method} instances. The list is cached
     * per class via {@link ClassValue}.</p>
     *
     * @param type the starting class; {@code null} yields an empty list
     * @return immutable list of declared methods across the class hierarchy
     */
    public static List<Method> declaredMethodsUp(final Class<?> type) {
        return type == null ? List.of() : DECLARED_METHODS_UP.get(type);
    }

    /**
     * Makes {@code member} accessible and returns it.
     *
     * @param <T> the element or value type
     * @param member the member
     * @return the open
     * @throws InaccessibleObjectException when the member's module does not open it to the runtime
     */
    public static <T extends AccessibleObject> T open(final T member) {
        if (!member.trySetAccessible()) {
            throw new InaccessibleObjectException("Turboism cannot open host member: " + member);
        }
        return member;
    }

    /**
     * Finds and opens a field declared by {@code type} or by any of its superclasses.
     *
     * <p>The resolved {@link Field} is cached per class loader, and {@link #open(AccessibleObject)} is
     * applied once, so the returned handle is directly readable/writable by every caller.</p>
     *
     * @param type the class to start the walk from; {@code null} yields {@code null}
     * @param name the field name; {@code null} yields {@code null}
     * @return the opened field, or {@code null} when no class in the hierarchy declares it
     * @throws InaccessibleObjectException when the field is found but its module does not open it
     */
    public static Field findField(final Class<?> type, final String name) {
        if (type == null || name == null) {
            return null;
        }
        try {
            return open(MethodHandleCache.declaredFieldUp(type, name));
        } catch (NoSuchFieldException missing) {
            return null;
        }
    }

    /**
     * Reads the value of the field {@code name} on {@code target}, tolerating every ordinary failure.
     *
     * <p>This is the null-tolerant variant of the duplicated {@code field(Object, String)} helpers
     * that the host bridges carried: it returns {@code null} (rather than throwing) when
     * {@code target} or {@code name} is {@code null}, when no class in the target's hierarchy
     * declares the field, when the field cannot be opened, or when the read itself fails.</p>
     *
     * @param target the instance to read from; {@code null} yields {@code null}
     * @param name the field name; {@code null} yields {@code null}
     * @return the field value (which may legitimately be {@code null}), or {@code null} on failure
     */
    public static Object readField(final Object target, final String name) {
        if (target == null || name == null) {
            return null;
        }
        try {
            final Field field = findField(target.getClass(), name);
            return field == null ? null : field.get(target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            // Best-effort contract: a missing/unopenable/failing member is "no value", never an error.
            return null;
        }
    }

    /**
     * Finds and opens a method declared by {@code type}, any superclass, or any implemented interface.
     *
     * <p>The walk is exact-signature: a declared method on the closest class wins, then the remaining
     * superclasses, then the public surface (which is what a legacy {@link Class#getMethod} call
     * resolved, covariantly-bridged overrides included), then non-public interface declarations
     * (default and static methods of package-private contracts). Candidates come from
     * {@link MethodHandleCache}, so the hierarchy scan is paid once per class loader; the returned
     * {@link Method} is already opened.</p>
     *
     * @param type the class to start the walk from; {@code null} yields {@code null}
     * @param name the method name; {@code null} yields {@code null}
     * @param parameterTypes the exact parameter types; {@code null} is treated as no parameters
     * @return the opened method, or {@code null} when nothing in the hierarchy matches
     * @throws InaccessibleObjectException when the method is found but its module does not open it
     */
    public static Method findMethod(final Class<?> type, final String name, final Class<?>... parameterTypes) {
        if (type == null || name == null) {
            return null;
        }
        final Class<?>[] parameters = parameterTypes == null ? NO_PARAMETER_TYPES : parameterTypes;
        for (Method candidate : MethodHandleCache.declaredOverloads(type, name, parameters.length)) {
            if (Arrays.equals(candidate.getParameterTypes(), parameters)) {
                return open(candidate);
            }
        }
        try {
            return open(MethodHandleCache.method(type, name, parameters));
        } catch (NoSuchMethodException notPublic) {
            return findInterfaceMethod(type, name, parameters);
        }
    }

    /**
     * Invokes a zero-argument method named {@code methodName} on {@code target}, tolerating failures.
     *
     * <p>Resolution goes through {@link #findMethod(Class, String, Class[])}, so inherited and
     * interface methods are reachable. Returns {@code null} when {@code target} or {@code methodName}
     * is {@code null}, when the method is missing, over-parameterised, inaccessible, or when the
     * invocation throws.</p>
     *
     * @param target the receiver; {@code null} yields {@code null}
     * @param methodName the zero-argument method name; {@code null} yields {@code null}
     * @return the invocation result (which may legitimately be {@code null}), or {@code null} on failure
     */
    public static Object tryInvokeZeroArg(final Object target, final String methodName) {
        if (target == null || methodName == null) {
            return null;
        }
        try {
            final Method method = findMethod(target.getClass(), methodName);
            if (method == null || method.getParameterCount() != 0) {
                return null;
            }
            return method.invoke(target);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            // Best-effort contract: an absent/refused/throwing member is "no value", never an error.
            return null;
        }
    }

    private static Method findInterfaceMethod(final Class<?> type, final String name, final Class<?>[] parameterTypes) {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            for (Class<?> contract : current.getInterfaces()) {
                final Method found = declaredInterfaceMethod(contract, name, parameterTypes);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Method declaredInterfaceMethod(
            final Class<?> contract, final String name, final Class<?>[] parameterTypes) {
        try {
            return open(contract.getDeclaredMethod(name, parameterTypes));
        } catch (NoSuchMethodException notDeclared) {
            for (Class<?> parent : contract.getInterfaces()) {
                final Method found = declaredInterfaceMethod(parent, name, parameterTypes);
                if (found != null) {
                    return found;
                }
            }
            return null;
        }
    }

    /**
     * Narrows an erased host collection returned from reflective/verified lookup into a mutable
     * {@code Collection<Object>}, failing closed when the value is null or not a collection.
     *
     * @param value host value returned by a verified member lookup
     * @param unavailableMessage message used when {@code value} is not a {@link Collection}
     * @return the narrowed mutable collection view
     */
    // VerifiedMemberResolver returns native Cubism collections as erased Object values.
    @SuppressWarnings("unchecked")
    public static Collection<Object> asMutableCollection(final Object value, final String unavailableMessage) {
        if (!(value instanceof Collection<?> collection)) {
            throw new IllegalStateException(unavailableMessage);
        }
        return (Collection<Object>) collection;
    }
}
