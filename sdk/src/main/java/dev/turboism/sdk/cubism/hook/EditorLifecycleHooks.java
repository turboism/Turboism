package dev.turboism.sdk.cubism.hook;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.EditorExitResult;
import dev.turboism.sdk.cubism.EditorLifecycleSnapshot;

/**
 * Override-based hooks around the Turboism-visible Cubism editor lifetime.
 *
 * @deprecated Subscribe to {@link dev.turboism.sdk.cubism.event.EditorStartupEvent} and
 *     {@link dev.turboism.sdk.cubism.event.EditorExitEvent} via {@code EventBus} instead.
 */
@Deprecated(since = "0.70.20", forRemoval = false)
@CubismEditor
public interface EditorLifecycleHooks {

    /**
     * Runs after the host exists but before Turboism publishes editor-started.
     *
     * @param editor the editor
     */
    default void beforeEditorStartup(final EditorLifecycleSnapshot editor) {}

    /**
     * Notification that Cubism and the verified Turboism host session are ready.
     *
     * @param editor the editor
     */
    default void onEditorStarted(final EditorLifecycleSnapshot editor) {}

    /**
     * Post-processing phase after editor-started notification.
     *
     * @param editor the editor
     */
    default void afterEditorStartup(final EditorLifecycleSnapshot editor) {}

    /**
     * Runs synchronously at the beginning of Cubism's exit command.
     *
     * @param editor the editor
     */
    @CubismEditor(from = "5.0.00")
    default void beforeEditorExit(final EditorLifecycleSnapshot editor) {}

    /**
     * Runs when Cubism accepts the exit request, before process shutdown.
     *
     * @param editor the editor
     */
    default void onEditorExiting(final EditorLifecycleSnapshot editor) {}

    /**
     * Always receives the exit-command result before shutdown continues.
     *
     * @param result the result
     */
    default void afterEditorExit(final EditorExitResult result) {}
}
