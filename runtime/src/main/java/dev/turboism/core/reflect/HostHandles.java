package dev.turboism.core.reflect;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * The one host-member lookup policy for optimized host bridges.
 *
 * <p>Policy, and only this policy: the member is found by <em>exact JVM descriptor</em> on the
 * owner, its superclasses and then its public surface; unreflected through
 * {@link MethodHandles#privateLookupIn(Class, MethodHandles.Lookup)}, falling back to
 * {@link MethodHandles#publicLookup()} only when the declaring class and the member are both
 * public; adapted to the requested {@link MethodType}; and otherwise refused with a named
 * {@link Refusal}. There is no third path and no silent {@code null}.</p>
 *
 * <p>The host artifact lives in the unnamed module and is therefore open, so the private lookup is
 * the normal case rather than the exotic one: a bridge on an {@code --add-opens}-free launch
 * resolves exactly like one on an opened launch. A member that is genuinely not open is refused
 * with {@link Refusal#MODULE_CLOSED} instead of degrading into a no-op.</p>
 *
 * <p>Finding goes through {@link MethodHandleCache}, so a {@code (class, name, arity)} hierarchy
 * walk is paid once per class loader. Opening is deliberately not {@link ReflectAccess}: that helper
 * keeps its documented best-effort, null-tolerant contract for UI adapters, while a bridge that
 * cannot open a reviewed member must fail with a reason.</p>
 *
 * <p>Every entry point either returns a handle of exactly the requested shape or throws
 * {@link HostMemberRefused}, so callers keep one {@code ReflectiveOperationException} path.</p>
 *
 * <p>{@link #virtual(Method, MethodType)} and {@link #unreflect(Method)} expose the same opening
 * policy for a member the caller had to discover by shape rather than by descriptor (a getter whose
 * wrapper type the host may narrow, a helper declared with two overloads across the reviewed
 * families). The member is bound exactly as discovered; only the unreflection is shared.</p>
 *
 * <p>{@link #field(Class, String)} and {@link #field(Class, String, String)} are the field half of
 * the policy and, on purpose, the one tolerant corner: a field is not a method. Its getter and
 * setter resolve independently because the JVM refuses a setter for a {@code final} field while its
 * getter stays usable, an untyped lookup discovers the field type after lookup, and a field whose
 * module does not open it keeps the reflective read/write path through
 * {@link ReflectAccess#open(java.lang.reflect.AccessibleObject)} — that is the behaviour both
 * clipping-mask bridges already ship. Its refusals are {@link Refusal#MEMBER_ABSENT},
 * {@link Refusal#SHAPE_MISMATCH} (when a typed lookup finds a same-named field with a different
 * descriptor), and {@link Refusal#OWNER_UNLOADABLE}.</p>
 */
public final class HostHandles {

    /** Why a host member could not be turned into a handle; one value per failure mode. */
    public enum Refusal {
        /** No member with the requested name and descriptor exists on the owner or its hierarchy. */
        MEMBER_ABSENT,
        /** The member exists but its module does not open it to the private lookup. */
        MODULE_CLOSED,
        /** The member exists but cannot be adapted to the requested {@link MethodType}. */
        SHAPE_MISMATCH,
        /** The owning class itself could not be loaded by the host loader. */
        OWNER_UNLOADABLE
    }

    /** A refused host member, carrying the failure reason and the declaration that was refused. */
    public static final class HostMemberRefused extends ReflectiveOperationException {

        /** Reason. */
        private final Refusal reason;
        /** Declaration. */
        private final String declaration;

        HostMemberRefused(final Refusal reason, final String declaration, final Throwable cause) {
            super(reason + " " + declaration, cause);
            this.reason = Objects.requireNonNull(reason, "reason");
            this.declaration = Objects.requireNonNull(declaration, "declaration");
        }

        /**
         * Which of the four failure modes applies.
         *
         * @return the reason
         */
        public Refusal reason() {
            return reason;
        }

        /**
         * What was refused: {@code owner.name+descriptor} for a member, {@code owner.<init>+descriptor}
         * for a constructor, and the internal name for {@link HostHandles#load(ClassLoader, String)}.
         *
         * @return the declaration
         */
        public String declaration() {
            return declaration;
        }
    }

    /**
     * Opens one declaring class for member unreflection.
     *
     * @see #PRIVATE
     */
    @FunctionalInterface
    interface LookupFactory {

        /** The production policy: {@code privateLookupIn} through this class's own lookup. */
        LookupFactory PRIVATE = declaring -> MethodHandles.privateLookupIn(declaring, MethodHandles.lookup());

        /**
         * Returns a lookup that can unreflect members declared by {@code declaring}.
         *
         * @param declaring the class declaring the already-found member
         * @return a lookup with private access to that class
         * @throws IllegalAccessException when the declaring class's module is not open
         */
        MethodHandles.Lookup lookup(Class<?> declaring) throws IllegalAccessException;
    }

    /** Erased receiver-first shape of a field read. */
    private static final MethodType FIELD_READ = MethodType.methodType(Object.class, Object.class);

    /** Erased receiver-first shape of a field write. */
    private static final MethodType FIELD_WRITE = MethodType.methodType(void.class, Object.class, Object.class);

    private HostHandles() {}

    /**
     * Converts a JVM internal class name to the binary name a class loader resolves.
     *
     * <p>Every selector, catalogue entry and hook profile publishes an internal name, while
     * {@link Class#forName} takes a binary name, so this is the one conversion the framework applies.</p>
     *
     * @param internalName the internal name, e.g. {@code com/live2d/cubism/doc/model/CModelSource}
     * @return the binary name, e.g. {@code com.live2d.cubism.doc.model.CModelSource}
     * @throws NullPointerException if {@code internalName} is {@code null}
     */
    public static String toBinaryName(final String internalName) {
        return Objects.requireNonNull(internalName, "internalName").replace('/', '.');
    }

    /**
     * Loads a host class by internal name without initialising it.
     *
     * @param hostLoader the admitted host loader; {@code null} means the bootstrap loader
     * @param internalName the internal name, e.g. {@code com/live2d/cubism/doc/model/CModelSource}
     * @return the loaded, not initialised class
     * @throws HostMemberRefused with {@link Refusal#OWNER_UNLOADABLE} when the loader cannot define it
     */
    public static Class<?> load(final ClassLoader hostLoader, final String internalName) throws HostMemberRefused {
        try {
            return Class.forName(toBinaryName(internalName), false, hostLoader);
        } catch (ClassNotFoundException | LinkageError unloadable) {
            throw new HostMemberRefused(Refusal.OWNER_UNLOADABLE, internalName, unloadable);
        }
    }

    /**
     * Opens an already-discovered instance method under the opening half of this policy.
     *
     * <p>For a member whose reviewed return type is checked by shape rather than by descriptor — a
     * getter whose wrapper the host may narrow, a helper that the reviewed families declare with
     * different overload sets — the caller discovers the member (by name, or by name and exact
     * parameter types) and hands it here, so the bound overload is the one it found while the opening
     * and the adaptation stay this one policy.</p>
     *
     * @param method the already-found instance method
     * @param shape the invocation type to adapt the handle to, receiver first
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the declaring class is closed or the shape cannot be produced
     */
    public static MethodHandle virtual(final Method method, final MethodType shape) throws HostMemberRefused {
        final String declaration = HostHandleIntrospection.declaration(Objects.requireNonNull(method, "method"));
        return HostHandleIntrospection.adapt(unreflect(method), shape, declaration);
    }

    /**
     * Opens an already-discovered method in its declared shape.
     *
     * <p>For a caller that must reshape the handle itself ({@link MethodHandles#dropArguments}) before
     * it has the call shape it needs; prefer {@link #virtual(Method, MethodType)} otherwise, because
     * only that one refuses an unadaptable shape with a reason.</p>
     *
     * @param method the already-found instance or static method
     * @return the handle in the declared shape, receiver first
     * @throws HostMemberRefused when the declaring class is closed
     */
    public static MethodHandle unreflect(final Method method) throws HostMemberRefused {
        Objects.requireNonNull(method, "method");
        return HostHandleIntrospection.open(
                method,
                LookupFactory.PRIVATE,
                lookup -> lookup.unreflect(method),
                HostHandleIntrospection.declaration(method));
    }

    /**
     * Verifies that {@code owner.name+descriptor} exists as a method and can be opened under this
     * lookup policy.
     *
     * @param owner the declaring or inheriting owner class
     * @param name exact method name
     * @param descriptor exact JVM method descriptor
     * @throws NoSuchMethodException when no member of {@code owner} carries that exact descriptor
     * @throws HostMemberRefused when the member exists but its module is closed
     */
    public static void requireMethod(final Class<?> owner, final String name, final String descriptor)
            throws ReflectiveOperationException {
        HostHandleIntrospection.requireMethod(owner, name, descriptor);
    }

    /**
     * Returns whether {@code owner} exposes an accessible public instance method matching
     * {@code name} and exact JVM {@code descriptor}.
     *
     * @param owner host class to inspect
     * @param name exact method name
     * @param descriptor exact JVM method descriptor
     * @return {@code true} when a matching public instance method on an accessible public declaring
     *     class exists
     */
    public static boolean isPublicVirtual(final Class<?> owner, final String name, final String descriptor) {
        return HostHandleIntrospection.isPublicVirtual(owner, name, descriptor);
    }

    /**
     * Returns whether {@code owner} declares or inherits a {@code public} instance method
     * matching {@code name} and exact JVM {@code descriptor}, regardless of whether {@code owner}
     * itself is publicly accessible to generated bytecode.
     *
     * @param owner host class to inspect
     * @param name exact method name
     * @param descriptor exact JVM method descriptor
     * @return {@code true} when a matching {@code public} instance method exists on {@code owner}
     */
    public static boolean hasPublicVirtualMethod(final Class<?> owner, final String name, final String descriptor) {
        return HostHandleIntrospection.hasPublicVirtualMethod(owner, name, descriptor);
    }

    /**
     * Resolves the unique zero-argument instance method on {@code owner} whose exact return type
     * is {@code returnType}, returning {@code null} if zero or multiple candidates exist.
     *
     * @param owner host class to inspect
     * @param returnType exact return type to match
     * @param shape desired adapted {@link MethodType}
     * @return adapted {@link MethodHandle}, or {@code null} when not uniquely matched
     * @throws HostMemberRefused if the unique match cannot be unreflected
     */
    public static MethodHandle optionalSingleNoArgVirtualByReturn(
            final Class<?> owner, final Class<?> returnType, final MethodType shape) throws HostMemberRefused {
        return HostHandleIntrospection.optionalSingleNoArgVirtualByReturn(owner, returnType, shape);
    }

    /**
     * Returns whether {@code owner} declares or inherits an abstract public instance method
     * matching {@code name} and exact JVM {@code descriptor}.
     *
     * @param owner host class to inspect
     * @param name exact method name
     * @param descriptor exact JVM method descriptor
     * @return {@code true} when a matching abstract public instance method exists on {@code owner}
     */
    public static boolean isAbstractVirtual(final Class<?> owner, final String name, final String descriptor) {
        return HostHandleIntrospection.isAbstractVirtual(owner, name, descriptor);
    }

    /**
     * Returns whether {@code owner} declares a method directly with {@code name} and exact
     * {@code parameterTypes}.
     *
     * @param owner host class to inspect
     * @param name exact method name
     * @param parameterTypes exact parameter types
     * @return {@code true} when a matching method is declared directly on {@code owner}
     */
    public static boolean hasDeclaredMethod(
            final Class<?> owner, final String name, final Class<?>... parameterTypes) {
        return HostHandleIntrospection.hasDeclaredMethod(owner, name, parameterTypes);
    }

    /**
     * Forces JVM metadata and verifier link resolution for all declared members of {@code owner}
     * without initializing the class.
     *
     * @param owner class whose declared member metadata should be resolved
     */
    public static void resolveDeclaredMetadata(final Class<?> owner) {
        HostHandleIntrospection.resolveDeclaredMetadata(owner);
    }

    /**
     * Returns whether {@code owner} directly declares a method matching {@code name}, exact
     * {@code parameterTypes}, exact {@code returnType}, and required modifier bits.
     *
     * @param owner declaring class
     * @param name method name
     * @param returnType expected return type
     * @param requiredModifiers bitmask of required {@link Modifier} bits
     * @param parameterTypes exact parameter types
     * @return {@code true} when a matching declared method exists
     */
    public static boolean hasDeclaredMethod(
            final Class<?> owner,
            final String name,
            final Class<?> returnType,
            final int requiredModifiers,
            final Class<?>... parameterTypes) {
        return HostHandleIntrospection.hasDeclaredMethod(owner, name, returnType, requiredModifiers, parameterTypes);
    }

    /**
     * Returns whether {@code owner} directly declares a field matching {@code name}, exact
     * {@code fieldType}, and required modifier bits.
     *
     * @param owner declaring class
     * @param name field name
     * @param fieldType expected field type
     * @param requiredModifiers bitmask of required {@link Modifier} bits
     * @return {@code true} when a matching declared field exists
     */
    public static boolean hasDeclaredField(
            final Class<?> owner, final String name, final Class<?> fieldType, final int requiredModifiers) {
        return HostHandleIntrospection.hasDeclaredField(owner, name, fieldType, requiredModifiers);
    }

    /**
     * Returns whether {@code owner} directly declares a constructor with exact {@code parameterTypes}.
     *
     * @param owner declaring class
     * @param parameterTypes exact constructor parameter types
     * @return {@code true} when a matching declared constructor exists
     */
    public static boolean hasDeclaredConstructor(final Class<?> owner, final Class<?>... parameterTypes) {
        return HostHandleIntrospection.hasDeclaredConstructor(owner, parameterTypes);
    }

    /**
     * Returns whether {@code owner} declares a public constructor with exact JVM {@code descriptor},
     * without requiring enclosing classes to be public.
     *
     * @param owner host class to inspect
     * @param descriptor exact JVM constructor descriptor (e.g. {@code "()V"})
     * @return {@code true} when a matching public constructor is declared directly on {@code owner}
     */
    public static boolean hasPublicDeclaredConstructor(final Class<?> owner, final String descriptor) {
        return HostHandleIntrospection.hasPublicDeclaredConstructor(owner, descriptor);
    }

    /**
     * Returns whether {@code owner} is accessible-public and declares a public constructor with
     * exact JVM {@code descriptor}.
     *
     * @param owner host class to inspect
     * @param descriptor exact JVM constructor descriptor (e.g. {@code "(Ljava/lang/Object;)V"})
     * @return {@code true} when {@code owner} and the matching constructor are public
     */
    public static boolean isPublicConstructor(final Class<?> owner, final String descriptor) {
        return HostHandleIntrospection.isPublicConstructor(owner, descriptor);
    }

    /**
     * Resolves a single-argument instance method by declared return and parameter types without
     * requiring a string descriptor.
     *
     * @param owner the class the receiver is typed as
     * @param name exact method name
     * @param returnType exact declared return type
     * @param paramType exact declared parameter type
     * @param shape adapted invocation shape
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the member is absent, closed, or of an incompatible shape
     */
    public static MethodHandle virtual(
            final Class<?> owner,
            final String name,
            final Class<?> returnType,
            final Class<?> paramType,
            final MethodType shape)
            throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(returnType, "returnType");
        Objects.requireNonNull(paramType, "paramType");
        final String descriptor = MethodType.methodType(returnType, paramType).descriptorString();
        return virtual(LookupFactory.PRIVATE, owner, name, descriptor, shape);
    }

    /**
     * Resolves an instance method that {@code owner} answers as a receiver of {@code shape}.
     *
     * <p>{@code shape} is the caller's invocation type: its first parameter type is the receiver, so
     * {@code (Object)Object} adapts any reference-returning instance method.</p>
     *
     * @param owner the class the receiver is typed as
     * @param name the exact method name
     * @param descriptor the exact JVM method descriptor, e.g. {@code ()Lcom/live2d/x/A;}
     * @param shape the invocation type to adapt the handle to
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the member is absent, closed or of an incompatible shape
     */
    public static MethodHandle virtual(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        return virtual(LookupFactory.PRIVATE, owner, name, descriptor, shape);
    }

    static MethodHandle virtual(
            final LookupFactory lookups,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape)
            throws HostMemberRefused {
        return HostHandleIntrospection.bindMethod(lookups, owner, name, descriptor, shape);
    }

    /**
     * Bound method handle paired with the discovered method's declared return type.
     *
     * @param handle bound and adapted {@link MethodHandle}
     * @param returnType declared return type of the underlying method
     */
    public record ResolvedMethod(MethodHandle handle, Class<?> returnType) {
        /**
         * Validates non-null fields.
         *
         * @param handle bound and adapted {@link MethodHandle}
         * @param returnType declared return type of the underlying method
         */
        public ResolvedMethod {
            Objects.requireNonNull(handle, "handle");
            Objects.requireNonNull(returnType, "returnType");
        }
    }

    /**
     * Resolves a zero-argument reference-returning instance method, trying the exact JVM
     * {@code descriptor} first and falling back to a same-named zero-argument reference overload
     * (excluding {@link java.util.List} when {@code excludeList} is {@code true}) for external or
     * narrowed return types.
     *
     * @param owner the class the receiver is typed as
     * @param name exact method name
     * @param descriptor expected JVM method descriptor
     * @param shape invocation type to adapt the handle to
     * @param excludeList whether to skip overloads returning {@link java.util.List}
     * @return bound handle and declared return type
     * @throws HostMemberRefused when no matching method exists or access is refused
     */
    public static ResolvedMethod virtualZeroArgReference(
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape,
            final boolean excludeList)
            throws HostMemberRefused {
        return HostHandleIntrospection.resolveZeroArgReference(owner, name, descriptor, shape, false, excludeList);
    }

    /**
     * Resolves a zero-argument reference-returning static method, trying the exact JVM
     * {@code descriptor} first and falling back to a same-named zero-argument static reference
     * overload for external return types.
     *
     * @param owner the class declaring the static method
     * @param name exact method name
     * @param descriptor expected JVM method descriptor
     * @param shape invocation type to adapt the handle to
     * @return bound handle and declared return type
     * @throws HostMemberRefused when no matching method exists or access is refused
     */
    public static ResolvedMethod staticZeroArgReference(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        return HostHandleIntrospection.resolveZeroArgReference(owner, name, descriptor, shape, true, false);
    }

    /**
     * Resolves a static method of {@code owner}.
     *
     * @param owner the class declaring the static method
     * @param name the exact method name
     * @param descriptor the exact JVM method descriptor
     * @param shape the invocation type to adapt the handle to; it carries no receiver
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the member is absent, closed or of an incompatible shape
     */
    public static MethodHandle staticCall(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        return staticCall(LookupFactory.PRIVATE, owner, name, descriptor, shape);
    }

    static MethodHandle staticCall(
            final LookupFactory lookups,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape)
            throws HostMemberRefused {
        return HostHandleIntrospection.bindMethod(lookups, owner, name, descriptor, shape);
    }

    /**
     * Resolves a field getter.
     *
     * @param owner the class the receiver is typed as
     * @param name the exact field name
     * @param descriptor the field type descriptor, e.g. {@code Ljava/util/Map;}
     * @param shape the invocation type to adapt the handle to, receiver first, e.g. {@code (Object)Object}
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the field is absent, closed or of an incompatible shape
     */
    public static MethodHandle getter(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        return getter(LookupFactory.PRIVATE, owner, name, descriptor, shape);
    }

    /**
     * Opens an already-discovered field getter under the shared host lookup policy.
     *
     * @param field the already-discovered field
     * @param shape the invocation type to adapt the handle to, receiver first for instance fields
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the declaring class is closed or the shape cannot be produced
     */
    public static MethodHandle getter(final Field field, final MethodType shape) throws HostMemberRefused {
        Objects.requireNonNull(field, "field");
        final String declaration = HostHandleIntrospection.declaration(
                field.getDeclaringClass(), field.getName(), field.getType().descriptorString());
        return HostHandleIntrospection.adapt(
                HostHandleIntrospection.open(
                        field, LookupFactory.PRIVATE, lookup -> lookup.unreflectGetter(field), declaration),
                shape,
                declaration);
    }

    static MethodHandle getter(
            final LookupFactory lookups,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape)
            throws HostMemberRefused {
        final Field member = HostHandleIntrospection.findField(owner, name, descriptor);
        final String declaration = HostHandleIntrospection.declaration(owner, name, descriptor);
        return HostHandleIntrospection.adapt(
                HostHandleIntrospection.open(member, lookups, lookup -> lookup.unreflectGetter(member), declaration),
                shape,
                declaration);
    }

    /**
     * Resolves a field setter.
     *
     * @param owner the class the receiver is typed as
     * @param name the exact field name
     * @param descriptor the field type descriptor, e.g. {@code Ljava/util/Map;}
     * @param shape the invocation type to adapt the handle to, receiver first, e.g. {@code (Object,Object)void}
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the field is absent, closed, final or of an incompatible shape
     */
    public static MethodHandle setter(
            final Class<?> owner, final String name, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        return setter(LookupFactory.PRIVATE, owner, name, descriptor, shape);
    }

    /**
     * Opens an already-discovered field setter under the shared host lookup policy.
     *
     * @param field the already-discovered non-final field
     * @param shape the invocation type to adapt the handle to, receiver first for instance fields
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the declaring class is closed, the field is final, or the shape cannot be produced
     */
    public static MethodHandle setter(final Field field, final MethodType shape) throws HostMemberRefused {
        Objects.requireNonNull(field, "field");
        final String declaration = HostHandleIntrospection.declaration(
                field.getDeclaringClass(), field.getName(), field.getType().descriptorString());
        return HostHandleIntrospection.adapt(
                HostHandleIntrospection.open(
                        field, LookupFactory.PRIVATE, lookup -> lookup.unreflectSetter(field), declaration),
                shape,
                declaration);
    }

    static MethodHandle setter(
            final LookupFactory lookups,
            final Class<?> owner,
            final String name,
            final String descriptor,
            final MethodType shape)
            throws HostMemberRefused {
        final Field member = HostHandleIntrospection.findField(owner, name, descriptor);
        final String declaration = HostHandleIntrospection.declaration(owner, name, descriptor);
        return HostHandleIntrospection.adapt(
                HostHandleIntrospection.open(member, lookups, lookup -> lookup.unreflectSetter(member), declaration),
                shape,
                declaration);
    }

    /**
     * Resolves a constructor.
     *
     * @param owner the class to construct
     * @param descriptor the exact constructor descriptor, e.g. {@code (I)V}
     * @param shape the invocation type to adapt the handle to; it carries no receiver
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the constructor is absent, closed or of an incompatible shape
     */
    public static MethodHandle construct(final Class<?> owner, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        return construct(LookupFactory.PRIVATE, owner, descriptor, shape);
    }

    /**
     * Resolves a {@code public} declared constructor on {@code owner} matching exact
     * {@code parameterTypes} without requiring a string descriptor.
     *
     * @param owner the class to construct
     * @param shape the invocation type to adapt the handle to; carries no receiver
     * @param parameterTypes exact constructor parameter types
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when no public constructor matches, the module is closed, or the shape mismatches
     */
    public static MethodHandle publicDeclaredConstructor(
            final Class<?> owner, final MethodType shape, final Class<?>... parameterTypes)
            throws HostMemberRefused {
        return HostHandleIntrospection.publicDeclaredConstructor(owner, shape, parameterTypes);
    }

    /**
     * Resolves a Turboism-injected synthetic static bridge method (name prefixed with
     * {@code turboism$}) whose JVM descriptor matches {@code shape}.
     *
     * @param owner host class instrumented with the synthetic helper
     * @param name synthetic method name starting with {@code turboism$}
     * @param shape exact static method signature and invocation shape
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the synthetic method is absent or cannot be opened
     */
    public static MethodHandle turboismInjectedStatic(
            final Class<?> owner, final String name, final MethodType shape) throws HostMemberRefused {
        return HostHandleIntrospection.turboismInjectedStatic(owner, name, shape);
    }

    /**
     * Resolves a Turboism-injected synthetic instance bridge method (name prefixed with
     * {@code turboism$}) whose JVM descriptor matches {@code shape} minus its leading receiver.
     *
     * @param owner host class instrumented with the synthetic helper
     * @param name synthetic method name starting with {@code turboism$}
     * @param shape receiver-first invocation shape
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the synthetic method is absent or cannot be opened
     */
    public static MethodHandle turboismInjectedVirtual(
            final Class<?> owner, final String name, final MethodType shape) throws HostMemberRefused {
        return HostHandleIntrospection.turboismInjectedVirtual(owner, name, shape);
    }

    /**
     * Resolves a static {@code (String) -> EnumType} factory method on an enum class, trying
     * {@code customFactoryName} first when non-null and falling back to standard {@code valueOf}.
     *
     * @param enumType target enum class
     * @param customFactoryName optional custom static factory method name, or {@code null}
     * @param shape adapted invocation shape (e.g. {@code (String)Object})
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when {@code enumType} is not an enum or neither factory exists
     */
    public static MethodHandle enumValueOf(
            final Class<?> enumType, final String customFactoryName, final MethodType shape)
            throws HostMemberRefused {
        return HostHandleIntrospection.enumValueOf(enumType, customFactoryName, shape);
    }

    /**
     * Opens an already-discovered constructor under the shared host lookup policy.
     *
     * @param constructor the already-discovered constructor
     * @param shape the invocation type to adapt the handle to; it carries no receiver
     * @return a handle of exactly {@code shape}
     * @throws HostMemberRefused when the declaring class is closed or the shape cannot be produced
     */
    public static MethodHandle construct(final Constructor<?> constructor, final MethodType shape)
            throws HostMemberRefused {
        Objects.requireNonNull(constructor, "constructor");
        final String descriptor = MethodType.methodType(void.class, constructor.getParameterTypes())
                .descriptorString();
        final String declaration = constructor.getDeclaringClass().getName() + ".<init>" + descriptor;
        return HostHandleIntrospection.adapt(
                HostHandleIntrospection.open(
                        constructor,
                        LookupFactory.PRIVATE,
                        lookup -> lookup.unreflectConstructor(constructor),
                        declaration),
                shape,
                declaration);
    }

    static MethodHandle construct(
            final LookupFactory lookups, final Class<?> owner, final String descriptor, final MethodType shape)
            throws HostMemberRefused {
        final String declaration = owner.getName() + ".<init>" + descriptor;
        for (final Constructor<?> candidate : owner.getDeclaredConstructors()) {
            if (MethodType.methodType(void.class, candidate.getParameterTypes())
                    .descriptorString()
                    .equals(descriptor)) {
                return HostHandleIntrospection.adapt(
                        HostHandleIntrospection.open(
                                candidate, lookups, lookup -> lookup.unreflectConstructor(candidate), declaration),
                        shape,
                        declaration);
            }
        }
        throw new HostMemberRefused(Refusal.MEMBER_ABSENT, declaration, null);
    }

    /**
     * Resolves one host field into independent getter and setter accessors.
     *
     * <p>The two accessors resolve separately on purpose: the JVM refuses a setter for a
     * {@code final} field while its getter stays usable, and the reviewed hosts carry both a static
     * singleton and a mutable lease slot. When the private lookup is refused the accessor keeps the
     * reflective path through {@link ReflectAccess#open(java.lang.reflect.AccessibleObject)}, which
     * then fails loudly at use exactly as it does today.</p>
     *
     * @param owner the class declaring the field, without a superclass walk
     * @param name the exact field name
     * @return the accessor pair
     * @throws HostMemberRefused with {@link Refusal#MEMBER_ABSENT} when {@code owner} declares no such field
     */
    public static HostField field(final Class<?> owner, final String name) throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        final String declaration = owner.getName() + "." + name;
        final Field declared;
        try {
            declared = owner.getDeclaredField(name);
        } catch (NoSuchFieldException absent) {
            throw new HostMemberRefused(Refusal.MEMBER_ABSENT, declaration, absent);
        }
        return field(declared);
    }

    /**
     * Resolves a field by name and exact JVM descriptor, turning it into independent getter and
     * setter accessors.
     *
     * <p>When {@code descriptor} is non-null, the resolved field's declared type must match
     * {@code descriptor} exactly; a same-named field with a different type is refused with
     * {@link Refusal#SHAPE_MISMATCH}.</p>
     *
     * @param owner the class that declares or inherits the field
     * @param name the exact field name
     * @param descriptor the exact JVM field descriptor, or {@code null} when untyped
     * @return the accessor pair
     * @throws HostMemberRefused when the field is absent or its type descriptor does not match
     */
    public static HostField field(final Class<?> owner, final String name, final String descriptor)
            throws HostMemberRefused {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        if (descriptor == null) {
            return field(owner, name);
        }
        try {
            return field(HostHandleIntrospection.findField(owner, name, descriptor));
        } catch (final HostMemberRefused absent) {
            try {
                final Field declared = MethodHandleCache.declaredFieldUp(owner, name);
                throw new HostMemberRefused(
                        Refusal.SHAPE_MISMATCH,
                        HostHandleIntrospection.declaration(owner, name, descriptor)
                                + " (actual "
                                + declared.getType().descriptorString()
                                + ")",
                        absent);
            } catch (final NoSuchFieldException reallyAbsent) {
                throw absent;
            }
        }
    }

    /**
     * Returns all static fields declared directly on {@code owner} wrapped as {@link HostField}
     * handles.
     *
     * @param owner class whose declared static fields are enumerated
     * @return immutable list of declared static {@link HostField}s
     */
    public static List<HostField> declaredStaticFields(final Class<?> owner) {
        return HostHandleIntrospection.declaredStaticFields(owner);
    }

    /**
     * Returns all non-static fields declared directly on {@code owner} wrapped as {@link HostField}
     * handles.
     *
     * <p>Intended for controlled structural introspection boundaries (such as generic settings-object
     * digesting or UI panel filter discovery) without exposing raw {@link Field} reflection to
     * adapters.</p>
     *
     * @param owner class whose declared instance fields are enumerated
     * @return immutable list of declared instance {@link HostField}s
     */
    public static List<HostField> declaredInstanceFields(final Class<?> owner) {
        return HostHandleIntrospection.declaredInstanceFields(owner);
    }

    /**
     * Returns all non-static fields declared on {@code owner} and its superclasses (up to
     * {@link Object}) wrapped as {@link HostField} handles.
     *
     * @param owner starting class
     * @return immutable list of instance {@link HostField}s across the class hierarchy
     */
    public static List<HostField> declaredInstanceFieldsUp(final Class<?> owner) {
        return HostHandleIntrospection.declaredInstanceFieldsUp(owner);
    }

    /**
     * Wraps an already-discovered {@link Field} into independent getter and setter accessors.
     *
     * <p>Intended for reflective type-based field scans (e.g. clearing dynamically discovered filter
     * or listener fields) where the field cannot be named statically in a declarative host-binding
     * table.</p>
     *
     * @param declared the already-discovered field
     * @return the accessor pair
     */
    public static HostField field(final Field declared) {
        return HostHandleIntrospection.createField(declared, FIELD_READ, FIELD_WRITE);
    }

    /** One host field: handle-backed when the module opens it, reflective otherwise. */
    public static final class HostField {

        private final Field field;
        private final MethodHandle getter;
        private final MethodHandle setter;
        private boolean opened;

        HostField(final Field field, final MethodHandle getter, final MethodHandle setter) {
            this.field = field;
            this.getter = getter;
            this.setter = setter;
        }

        /** @return the declared name of this field */
        public String name() {
            return field.getName();
        }

        /** @return {@code true} if this field is declared {@code final} */
        public boolean isFinal() {
            return Modifier.isFinal(field.getModifiers());
        }

        /**
         * Unreflects a typed getter handle for this field adapted to {@code shape}.
         *
         * @param shape caller invocation shape (receiver first for instance fields)
         * @return adapted getter {@link MethodHandle}
         * @throws HostMemberRefused when the declaring class is closed or the shape mismatches
         */
        public MethodHandle unreflectGetter(final MethodType shape) throws HostMemberRefused {
            final String declaration = HostHandleIntrospection.declaration(
                    field.getDeclaringClass(), field.getName(), field.getType().descriptorString());
            return HostHandleIntrospection.adapt(
                    HostHandleIntrospection.open(
                            field, LookupFactory.PRIVATE, lookup -> lookup.unreflectGetter(field), declaration),
                    shape,
                    declaration);
        }

        /** @return the declared host type of this field */
        public Class<?> type() {
            return field.getType();
        }

        /** @return the class that declares this field */
        public Class<?> declaringClass() {
            return field.getDeclaringClass();
        }

        /**
         * Opens a {@link VarHandle} for this field using the shared lookup policy, or returns
         * {@code null} when the declaring module keeps it closed.
         *
         * @return a {@link VarHandle} for this field, or {@code null} when unavailable
         */
        public VarHandle varHandle() {
            final Class<?> owner = field.getDeclaringClass();
            try {
                return LookupFactory.PRIVATE.lookup(owner).unreflectVarHandle(field);
            } catch (final IllegalAccessException refused) {
                if (HostHandleIntrospection.publiclyOpen(field)) {
                    try {
                        return MethodHandles.publicLookup().unreflectVarHandle(field);
                    } catch (final IllegalAccessException ignored) {
                        // Fall through to null.
                    }
                }
                return null;
            }
        }

        /**
         * Reads the field.
         *
         * @param owner the receiver, {@code null} for a static field
         * @return the field value
         * @throws Throwable from the reflective fallback when the module keeps the field closed
         */
        public Object get(final Object owner) throws Throwable {
            if (getter != null) return (Object) getter.invokeExact(owner);
            return open().get(owner);
        }

        /**
         * Writes the field.
         *
         * @param owner the receiver, {@code null} for a static field
         * @param value the new value
         * @throws Throwable from the reflective fallback, which is the path a final field takes
         */
        public void set(final Object owner, final Object value) throws Throwable {
            if (setter != null) {
                setter.invokeExact(owner, value);
                return;
            }
            open().set(owner, value);
        }

        private Field open() {
            if (!opened) {
                ReflectAccess.open(field);
                opened = true;
            }
            return field;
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
