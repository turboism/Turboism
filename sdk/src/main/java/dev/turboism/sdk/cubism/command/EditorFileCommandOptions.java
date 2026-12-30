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
                EditorFileCommandOptions.PhysicsSettingsExportOptions,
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

    /**
     * Typed options for {@link EditorFileCommand#EXPORT_PHYSICS_SETTINGS}.
     *
     * @param ignorePhysicsFps whether to omit/ignore physics FPS settings during standalone
     *     {@code .physics3.json} verification and export (matching
     *     {@code CubismMocExportSettings.ignorePhysicsFps()} semantics); defaults to {@code false}
     */
    @CubismEditor
    record PhysicsSettingsExportOptions(boolean ignorePhysicsFps) implements EditorFileCommandOptions {

        /**
         * Returns the default standalone physics export options ({@code ignorePhysicsFps = false}).
         *
         * @return default physics export options
         */
        public static PhysicsSettingsExportOptions defaults() {
            return new PhysicsSettingsExportOptions(false);
        }

        @Override
        public boolean supports(final EditorFileCommand command) {
            return command == EditorFileCommand.EXPORT_PHYSICS_SETTINGS;
        }
    }
}
