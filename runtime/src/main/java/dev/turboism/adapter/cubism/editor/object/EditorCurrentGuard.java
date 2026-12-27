package dev.turboism.adapter.cubism.editor.object;

/** Guards that an editor model handle is still bound to the current document generation. */
@FunctionalInterface
public interface EditorCurrentGuard {
    void requireCurrent(String identity, Object model);
}
