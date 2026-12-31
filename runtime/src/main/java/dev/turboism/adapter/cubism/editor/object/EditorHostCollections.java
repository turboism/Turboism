package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.core.reflect.HostHandles;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Package-private helpers for mutating verified host collections without scattered unchecked casts. */
public final class EditorHostCollections {
    private EditorHostCollections() {}

    static <E, K, V> Map<K, V> indexFirst(
            final List<E> items, final Function<E, K> keyFn, final Function<E, V> valueFn) {
        final HashMap<K, V> map = new HashMap<>(Math.max(16, (int) (items.size() / 0.75F) + 1));
        for (E item : items) {
            map.putIfAbsent(keyFn.apply(item), valueFn.apply(item));
        }
        return map;
    }

    static <E> IdentityHashMap<Object, E> identityIndex(
            final List<E> items, final Function<E, Object> keyFn, final boolean keepFirst) {
        final IdentityHashMap<Object, E> map = new IdentityHashMap<>(Math.max(16, items.size()));
        for (E item : items) {
            if (keepFirst) {
                map.putIfAbsent(keyFn.apply(item), item);
            } else {
                map.put(keyFn.apply(item), item);
            }
        }
        return map;
    }

    static <E> IdentityHashMap<Object, Integer> identityPositions(
            final List<E> items, final Function<E, Object> keyFn) {
        final IdentityHashMap<Object, Integer> map = new IdentityHashMap<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            map.put(keyFn.apply(items.get(index)), index);
        }
        return map;
    }

    /**
     * Performs as mutable collection on the active editor adapter.
     *
     * @return as mutable collection result
     * @param value value
     * @param unavailableMessage unavailable message
     */
    public static Collection<Object> asMutableCollection(final Object value, final String unavailableMessage) {
        return HostHandles.asMutableCollection(value, unavailableMessage);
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
