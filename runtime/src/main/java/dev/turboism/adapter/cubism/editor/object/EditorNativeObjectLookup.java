package dev.turboism.adapter.cubism.editor.object;

import java.util.List;

/** Decoupled lookup for all native objects in the current model document. */
@FunctionalInterface
public interface EditorNativeObjectLookup {
    /**
     * Performs native objects on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return native objects result
     */
    List<EditorNativeObjectSummary> nativeObjects(String identity, Object source, Object model);
}
