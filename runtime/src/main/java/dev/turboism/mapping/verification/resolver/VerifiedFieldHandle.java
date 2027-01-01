package dev.turboism.mapping.verification.resolver;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Objects;

/**
 * Pre-resolved host field handle guarded by one verified selector.
 *
 * <p>Supports instance field reads, writable instance field writes (restricted to fields pinned
 * non-static and non-final), and static field reads. Exposes no reflection object and can be
 * closed to release its defining-class and {@link MethodHandle} references.</p>
 */
public final class VerifiedFieldHandle implements AutoCloseable {

    private static final String CLOSED_MESSAGE = "Verified field handle is closed.";
    private static final String RESOLUTION_FAILURE_MESSAGE = "Verified host field resolution failed safely.";
    private static final String TARGET_MISMATCH_MESSAGE = "Verified instance field target type does not match.";
    private static final String INACCESSIBLE_MESSAGE = "Verified host field is not accessible.";

    private final String alias;
    private final boolean staticField;
    private final boolean writable;
    private final boolean primitiveField;
    private volatile Field field;
    private volatile Class<?> owner;
    private volatile Field accessibleField;
    private volatile MethodHandle getterHandle;
    private volatile MethodHandle setterHandle;

    VerifiedFieldHandle(final StaticSelector selector, final Field field, final boolean writable) {
        this.alias = Objects.requireNonNull(selector, "selector").alias();
        this.field = Objects.requireNonNull(field, "field");
        this.owner = field.getDeclaringClass();
        this.staticField = Modifier.isStatic(field.getModifiers());
        this.writable = writable;
        this.primitiveField = field.getType().isPrimitive();
    }

    /**
     * Reads the verified static field.
     *
     * @return the field's current value
     * @throws VerifiedAccessException if this handle is not static, has been closed, or the read fails
     */
    public Object readStatic() {
        if (!staticField) {
            throw resolutionFailure("Verified field handle is not static.");
        }
        final Field resolved = field;
        if (resolved == null) {
            throw resolutionFailure(CLOSED_MESSAGE);
        }
        final MethodHandle getter = staticGetterHandle(resolved);
        try {
            return getter.invokeExact();
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
        }
    }

    /**
     * Reads the verified instance field from the given target object.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @return the field's current value
     * @throws VerifiedAccessException if this handle is static, the target is null or of the wrong
     *     type, the handle is closed, or the read fails
     */
    public Object read(final Object target) {
        requireInstanceTarget(target);
        final Field resolved = field;
        final Class<?> declaringClass = owner;
        if (resolved == null || declaringClass == null) {
            throw resolutionFailure(CLOSED_MESSAGE);
        }
        if (!declaringClass.isInstance(target)) {
            throw resolutionFailure(TARGET_MISMATCH_MESSAGE);
        }
        final MethodHandle getter = instanceGetterHandle(resolved, target);
        try {
            return getter.invokeExact(target);
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
        }
    }

    /**
     * Writes the verified instance field on the given target object.
     *
     * @param target receiver; must be non-null and an instance of the verified declaring class
     * @param value new field value
     * @throws VerifiedAccessException if this handle is static, not writable, closed, the target is
     *     null or of the wrong type, or the write fails
     */
    public void write(final Object target, final Object value) {
        requireInstanceTarget(target);
        if (!writable) {
            throw resolutionFailure("Verified instance field handle is not writable.");
        }
        final Field resolved = field;
        final Class<?> declaringClass = owner;
        if (resolved == null || declaringClass == null) {
            throw resolutionFailure(CLOSED_MESSAGE);
        }
        if (!declaringClass.isInstance(target)) {
            throw resolutionFailure(TARGET_MISMATCH_MESSAGE);
        }
        if (primitiveField && value == null) {
            throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
        }
        final MethodHandle setter = instanceSetterHandle(resolved, target);
        try {
            try {
                setter.invokeExact(target, value);
            } catch (ClassCastException wideningCandidate) {
                if (!primitiveField) {
                    throw wideningCandidate;
                }
                final Field fallbackField = accessibleField;
                if (fallbackField == null) {
                    throw resolutionFailure(CLOSED_MESSAGE);
                }
                fallbackField.set(target, value);
            }
        } catch (VerifiedAccessException exception) {
            throw exception;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
        }
    }

    /** @return whether this handle targets a static field */
    public boolean isStatic() {
        return staticField;
    }

    /** @return whether this handle was bound for writing */
    public boolean isWritable() {
        return writable;
    }

    /**
     * Checks whether the given target is a valid receiver for this instance field handle.
     *
     * @param target candidate receiver object
     * @return whether {@code target} is a non-null instance of the verified declaring class on an
     *     open instance field handle
     */
    public boolean acceptsReceiver(final Object target) {
        final Class<?> declaringClass = owner;
        return declaringClass != null && !staticField && target != null && declaringClass.isInstance(target);
    }

    /** @return whether {@link #close()} has released the underlying field and handle references */
    public boolean isClosed() {
        return field == null;
    }

    @Override
    public synchronized void close() {
        field = null;
        owner = null;
        accessibleField = null;
        getterHandle = null;
        setterHandle = null;
    }

    private void requireInstanceTarget(final Object target) {
        if (staticField) {
            throw resolutionFailure("Verified field handle is not an instance field.");
        }
        if (target == null) {
            throw resolutionFailure("Verified instance field target is unavailable.");
        }
    }

    private MethodHandle staticGetterHandle(final Field resolved) {
        MethodHandle handle = getterHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (field == null) {
                throw resolutionFailure(CLOSED_MESSAGE);
            }
            handle = getterHandle;
            if (handle == null) {
                final Field targetField = openAccessibleField(resolved, null);
                try {
                    handle = MethodHandles.lookup()
                            .unreflectGetter(targetField)
                            .asType(MethodType.methodType(Object.class));
                    getterHandle = handle;
                } catch (IllegalAccessException | LinkageError | SecurityException failure) {
                    throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
                }
            }
            return handle;
        }
    }

    private MethodHandle instanceGetterHandle(final Field resolved, final Object target) {
        MethodHandle handle = getterHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (field == null) {
                throw resolutionFailure(CLOSED_MESSAGE);
            }
            handle = getterHandle;
            if (handle == null) {
                final Field targetField = openAccessibleField(resolved, target);
                try {
                    handle = MethodHandles.lookup()
                            .unreflectGetter(targetField)
                            .asType(MethodType.methodType(Object.class, Object.class));
                    getterHandle = handle;
                } catch (IllegalAccessException | LinkageError | SecurityException failure) {
                    throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
                }
            }
            return handle;
        }
    }

    private MethodHandle instanceSetterHandle(final Field resolved, final Object target) {
        MethodHandle handle = setterHandle;
        if (handle != null) {
            return handle;
        }
        synchronized (this) {
            if (field == null) {
                throw resolutionFailure(CLOSED_MESSAGE);
            }
            handle = setterHandle;
            if (handle == null) {
                if (Modifier.isFinal(resolved.getModifiers())) {
                    throw resolutionFailure("Verified host field is final.");
                }
                final Field targetField = openAccessibleField(resolved, target);
                try {
                    handle = MethodHandles.lookup()
                            .unreflectSetter(targetField)
                            .asType(MethodType.methodType(void.class, Object.class, Object.class));
                    setterHandle = handle;
                } catch (IllegalAccessException | LinkageError | SecurityException failure) {
                    throw resolutionFailure(RESOLUTION_FAILURE_MESSAGE);
                }
            }
            return handle;
        }
    }

    private Field openAccessibleField(final Field resolved, final Object target) {
        Field opened = accessibleField;
        if (opened != null) {
            return opened;
        }
        if (resolved.canAccess(target)) {
            accessibleField = resolved;
            return resolved;
        }
        final Field freshCopy = freshDeclaredFieldCopy(resolved);
        if (freshCopy == null || !freshCopy.trySetAccessible()) {
            throw resolutionFailure(INACCESSIBLE_MESSAGE);
        }
        accessibleField = freshCopy;
        return freshCopy;
    }

    private static Field freshDeclaredFieldCopy(final Field resolved) {
        for (final Field candidate : HostHandleBinder.declaredFields(resolved.getDeclaringClass())) {
            if (candidate.getName().equals(resolved.getName())
                    && candidate.getType().equals(resolved.getType())) {
                return candidate;
            }
        }
        return null;
    }

    private VerifiedAccessException resolutionFailure(final String message) {
        return new VerifiedAccessException(alias, VerifiedAccessException.FailureKind.RESOLUTION, message, null);
    }
}
