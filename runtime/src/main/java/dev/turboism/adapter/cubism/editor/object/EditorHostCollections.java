package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.core.reflect.ReflectAccess;
import java.util.Collection;
import java.util.List;

/** Package-private helpers for mutating verified host collections without scattered unchecked casts. */
public final class EditorHostCollections {
    private EditorHostCollections() {}

    /**
     * Performs as mutable collection on the active editor adapter.
     *
     * @return as mutable collection result
     * @param value value
     * @param unavailableMessage unavailable message
     */
    public static Collection<Object> asMutableCollection(final Object value, final String unavailableMessage) {
        return ReflectAccess.asMutableCollection(value, unavailableMessage);
    }

    /**
     * Performs append to list on the active editor adapter.
     *
     * @param value value
     * @param entry entry
     * @param unavailableMessage unavailable message
     */
    public static void appendToList(final Object value, final Object entry, final String unavailableMessage) {
        if (!(value instanceof List<?>)) {
            throw new IllegalStateException(unavailableMessage);
        }
        asMutableCollection(value, unavailableMessage).add(entry);
    }
}
