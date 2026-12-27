package dev.turboism.adapter.cubism.editor.object;

import java.util.List;

/** Decoupled lookup for all native objects in the current model document. */
@FunctionalInterface
public interface EditorNativeObjectLookup {
    List<EditorNativeObjectSummary> nativeObjects(String identity, Object source, Object model);
}
