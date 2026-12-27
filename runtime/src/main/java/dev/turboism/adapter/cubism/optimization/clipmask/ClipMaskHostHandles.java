package dev.turboism.adapter.cubism.optimization.clipmask;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Objects;

/** Package-private reflection helpers shared by clip-mask optimization bridges. */
final class ClipMaskHostHandles {

    private ClipMaskHostHandles() {}

    /**
     * Resolves the zero-argument {@code getComponents()} overload on host {@code GEntity} that
     * returns the non-{@link List} components container.
     *
     * @param entityType loaded host {@code GEntity} class
     * @return matching {@code getComponents} method
     * @throws NoSuchMethodException when no matching overload exists on {@code entityType}
     */
    static Method findComponentsGetter(final Class<?> entityType) throws NoSuchMethodException {
        Objects.requireNonNull(entityType, "entityType");
        for (final Method method : entityType.getMethods()) {
            if (method.getName().equals("getComponents")
                    && method.getParameterCount() == 0
                    && !method.getReturnType().equals(List.class)) {
                return method;
            }
        }
        throw new NoSuchMethodException("getComponents returning non-List Components on GEntity");
    }
}
