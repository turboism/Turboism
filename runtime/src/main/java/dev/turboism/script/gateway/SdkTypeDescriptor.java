package dev.turboism.script.gateway;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Immutable generic type descriptor passed to {@link SdkValueBridge#fromWire(Object, SdkTypeDescriptor)}
 * for recursive coercion of parameterized containers ({@code Optional}, {@code List}, {@code Set},
 * {@code Collection}, {@code Iterable}, and {@code Map}), parameterized callback interfaces, and
 * resolved callback or hook return types.
 */
public final class SdkTypeDescriptor {

    private static final SdkTypeDescriptor[] EMPTY_ARGS = new SdkTypeDescriptor[0];

    private final Class<?> rawType;
    private final SdkTypeDescriptor[] typeArguments;

    private SdkTypeDescriptor(final Class<?> rawType, final SdkTypeDescriptor[] typeArguments) {
        this.rawType = Objects.requireNonNull(rawType, "rawType");
        this.typeArguments = typeArguments;
    }

    /**
     * Creates a non-parameterized type descriptor for {@code rawType}.
     *
     * @param rawType raw Java {@link Class}
     * @return immutable type descriptor
     */
    public static SdkTypeDescriptor of(final Class<?> rawType) {
        return new SdkTypeDescriptor(rawType, EMPTY_ARGS);
    }

    /**
     * Creates a type descriptor for {@code rawType} with zero or more generic type arguments.
     *
     * @param rawType raw Java {@link Class}
     * @param typeArguments ordered generic type argument descriptors
     * @return immutable type descriptor
     */
    public static SdkTypeDescriptor of(final Class<?> rawType, final SdkTypeDescriptor... typeArguments) {
        Objects.requireNonNull(typeArguments, "typeArguments");
        if (typeArguments.length == 0) {
            return of(rawType);
        }
        final SdkTypeDescriptor[] copy = new SdkTypeDescriptor[typeArguments.length];
        for (int i = 0; i < typeArguments.length; i++) {
            copy[i] = Objects.requireNonNull(typeArguments[i], "typeArguments[" + i + "]");
        }
        return new SdkTypeDescriptor(rawType, copy);
    }

    /**
     * Returns the erased raw Java {@link Class}.
     *
     * @return erased raw Java {@link Class}
     */
    public Class<?> rawType() {
        return rawType;
    }

    /**
     * Returns an unmodifiable list of the generic type arguments.
     *
     * @return unmodifiable list of generic type argument descriptors
     */
    public List<SdkTypeDescriptor> typeArguments() {
        return List.of(typeArguments);
    }

    /**
     * Returns the number of generic type arguments.
     *
     * @return number of generic type arguments
     */
    public int typeArgumentCount() {
        return typeArguments.length;
    }

    /**
     * Returns the generic type argument at {@code index}.
     *
     * @param index zero-based type argument index
     * @return type argument descriptor
     */
    public SdkTypeDescriptor typeArgument(final int index) {
        return typeArguments[index];
    }

    /**
     * Returns {@code true} if this descriptor carries at least one generic type argument.
     *
     * @return {@code true} when parameterized, {@code false} otherwise
     */
    public boolean isParameterized() {
        return typeArguments.length > 0;
    }

    @Override
    public boolean equals(final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SdkTypeDescriptor that)) {
            return false;
        }
        return rawType == that.rawType && Arrays.equals(typeArguments, that.typeArguments);
    }

    @Override
    public int hashCode() {
        return 31 * rawType.hashCode() + Arrays.hashCode(typeArguments);
    }

    @Override
    public String toString() {
        if (typeArguments.length == 0) {
            return rawType.getTypeName();
        }
        final StringBuilder sb = new StringBuilder(rawType.getTypeName()).append('<');
        for (int i = 0; i < typeArguments.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(typeArguments[i]);
        }
        return sb.append('>').toString();
    }
}
