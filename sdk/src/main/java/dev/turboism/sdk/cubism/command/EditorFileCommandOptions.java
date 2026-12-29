package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;

/**
 * Closed marker for typed command-specific options attached to an {@link EditorFileCommandRequest}.
 *
 * <p>No generic key-value option maps are permitted across the SDK boundary; every configurable
 * file command declares an explicit record in this sealed hierarchy.</p>
 */
@CubismEditor
public sealed interface EditorFileCommandOptions
        permits EditorEmbeddedModelExportOptions,
                EditorMotionExportOptions,
                EditorMotionImportOptions,
                EditorModelTrackSelectionOptions,
                EditorPsdImportOptions,
                EditorPsdReimportOptions,
                EditorVideoExportOptions,
                EditorAnimatedGifExportOptions,
                EditorPngSequenceExportOptions,
                EditorCollectedAnimationExportOptions,
                EditorModelPartPackageExportOptions,
                EditorModelPartPackageImportOptions,
                EditorSceneImportOptions,
                EditorCsvModelIdsExportOptions,
                EditorCsvModelIdsImportOptions,
                EditorCsvParameterExportOptions,
                EditorCsvParameterImportOptions {

    /**
     * Reports whether this option payload is valid for {@code command}.
     *
     * @param command the target file command
     * @return {@code true} if these options apply to {@code command}
     */
    boolean supports(EditorFileCommand command);
}
