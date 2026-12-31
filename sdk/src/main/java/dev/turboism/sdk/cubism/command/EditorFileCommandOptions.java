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
     * Typed options for {@link EditorFileCommand#EXPORT_PHYSICS_SETTINGS}, controlling whether
     * model physics FPS settings are omitted from the exported {@code .physics3.json}.
     *
     * @param ignorePhysicsFps whether {@code .physics3.json} export omits model physics FPS
     *     settings (defaults to {@code false}, retaining FPS settings)
     */
    @CubismEditor
    record PhysicsSettingsExportOptions(boolean ignorePhysicsFps) implements EditorFileCommandOptions {

        /**
         * Returns default physics settings export options ({@code ignorePhysicsFps = false}).
         *
         * @return default physics settings export options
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
