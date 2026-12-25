package dev.turboism.sdk.cubism.hook;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;

/**
 * Override-based lifecycle hooks for Cubism model file content.
 *
 * @deprecated Subscribe to {@link dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent} and
 *     {@link dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent} via {@code EventBus}
 *     instead.
 */
@Deprecated(since = "0.70.20", forRemoval = false)
@CubismEditor
public interface ModelFileHooks {

    /**
     * Runs before the host creates a model file; {@code operation} describes the request.
     *
     * @param operation the operation
     */
    default void beforeCreateModel(final ProjectFileOperation operation) {}

    /**
     * Runs when a model file was actually created; {@code model} is its content entry.
     *
     * @param model the model
     */
    default void onModelCreated(final ProjectContentSnapshot model) {}

    /**
     * Runs after the create invocation completed; {@code result} reports how it finished.
     *
     * @param result the result
     */
    default void afterCreateModel(final ProjectFileOperationResult result) {}

    /**
     * Runs before the host opens a model file; {@code operation} describes the request.
     *
     * @param operation the operation
     */
    @CubismEditor(from = "5.0.00")
    default void beforeOpenModel(final ProjectFileOperation operation) {}

    /**
     * Runs when a model file was actually opened; {@code model} is its content entry.
     *
     * @param model the model
     */
    @CubismEditor(from = "5.0.00")
    default void onModelOpened(final ProjectContentSnapshot model) {}

    /**
     * Runs after the open invocation completed; {@code result} reports how it finished.
     *
     * @param result the result
     */
    @CubismEditor(from = "5.0.00")
    default void afterOpenModel(final ProjectFileOperationResult result) {}

    /**
     * Runs before the host saves a model file; {@code operation} describes the request.
     *
     * @param operation the operation
     */
    @CubismEditor(from = "5.0.00")
    default void beforeSaveModel(final ProjectFileOperation operation) {}

    /**
     * Runs when a model file was actually saved; {@code model} is its content entry.
     *
     * @param model the model
     */
    @CubismEditor(from = "5.0.00")
    default void onModelSaved(final ProjectContentSnapshot model) {}

    /**
     * Runs after the save invocation completed; {@code result} reports how it finished.
     *
     * @param result the result
     */
    @CubismEditor(from = "5.0.00")
    default void afterSaveModel(final ProjectFileOperationResult result) {}

    /**
     * Runs before the host closes a model file; {@code operation} describes the request.
     *
     * @param operation the operation
     */
    @CubismEditor(from = "5.0.00")
    default void beforeCloseModel(final ProjectFileOperation operation) {}

    /**
     * Runs when a model file was actually closed; {@code model} is its content entry.
     *
     * @param model the model
     */
    @CubismEditor(from = "5.0.00")
    default void onModelClosed(final ProjectContentSnapshot model) {}

    /**
     * Runs after the close invocation completed; {@code result} reports how it finished.
     *
     * @param result the result
     */
    @CubismEditor(from = "5.0.00")
    default void afterCloseModel(final ProjectFileOperationResult result) {}
}
