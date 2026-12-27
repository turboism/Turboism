package dev.turboism.adapter.cubism.editor.object;

/** Guards that an editor model handle is still bound to the current document generation. */
@FunctionalInterface
public interface EditorCurrentGuard {
    /**
     * Performs require current on the active editor adapter.
     *
     * @param identity identity
     * @param model model
     */
    void requireCurrent(String identity, Object model);
}
