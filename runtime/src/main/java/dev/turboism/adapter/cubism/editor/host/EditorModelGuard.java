package dev.turboism.adapter.cubism.editor.host;

/** Guard verifying that an authoring mutation still targets the currently active model. */
@FunctionalInterface
public interface EditorModelGuard {
    /**
     * Asserts that {@code expectedModel} is still the active model for {@code expectedIdentity}.
     *
     * @param expectedIdentity expected model identity
     * @param expectedModel expected native model instance
     */
    void requireCurrent(String expectedIdentity, Object expectedModel);
}
