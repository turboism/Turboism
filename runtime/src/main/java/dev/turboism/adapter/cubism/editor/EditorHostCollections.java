package dev.turboism.adapter.cubism.editor;

import java.util.Collection;
import java.util.List;

/** Package-private helpers for mutating verified host collections without scattered unchecked casts. */
final class EditorHostCollections {
    private EditorHostCollections() {}

    // VerifiedMemberResolver returns native Cubism collections as erased Object values.
    @SuppressWarnings("unchecked")
    static Collection<Object> asMutableCollection(final Object value, final String unavailableMessage) {
        if (!(value instanceof Collection<?> collection)) {
            throw new IllegalStateException(unavailableMessage);
        }
        return (Collection<Object>) collection;
    }

    static void appendToList(final Object value, final Object entry, final String unavailableMessage) {
        if (!(value instanceof List<?>)) {
            throw new IllegalStateException(unavailableMessage);
        }
        asMutableCollection(value, unavailableMessage).add(entry);
    }
}
