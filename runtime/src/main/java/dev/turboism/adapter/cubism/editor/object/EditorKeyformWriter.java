package dev.turboism.adapter.cubism.editor.object;

import java.util.function.BooleanSupplier;

/** Shared transactional write contract for ordinary keyform access classes. */
@FunctionalInterface
public interface EditorKeyformWriter {
    public void write(
            Object form,
            String property,
            String label,
            Runnable mutation,
            BooleanSupplier applied,
            Runnable compensation,
            BooleanSupplier restored);

    public default boolean ownsParentRecovery() {
        return false;
    }
}
