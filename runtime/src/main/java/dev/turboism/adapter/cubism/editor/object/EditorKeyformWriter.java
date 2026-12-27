package dev.turboism.adapter.cubism.editor.object;

import java.util.function.BooleanSupplier;

/** Shared transactional write contract for ordinary keyform access classes. */
@FunctionalInterface
public interface EditorKeyformWriter {
    /**
     * Performs write on the active editor adapter.
     *
     * @param form form
     * @param property property
     * @param label label
     * @param mutation mutation
     * @param applied applied
     * @param compensation compensation
     * @param restored restored
     */
    public void write(
            Object form,
            String property,
            String label,
            Runnable mutation,
            BooleanSupplier applied,
            Runnable compensation,
            BooleanSupplier restored);

    /**
     * Performs owns parent recovery on the active editor adapter.
     *
     * @return owns parent recovery result
     */
    public default boolean ownsParentRecovery() {
        return false;
    }
}
