package dev.turboism.adapter.cubism.editor;

import java.util.function.BooleanSupplier;

/** Shared transactional write contract for ordinary keyform access classes. */
@FunctionalInterface
interface EditorKeyformWriter {
    void write(
            Object form,
            String property,
            String label,
            Runnable mutation,
            BooleanSupplier applied,
            Runnable compensation,
            BooleanSupplier restored);

    default boolean ownsParentRecovery() {
        return false;
    }
}
