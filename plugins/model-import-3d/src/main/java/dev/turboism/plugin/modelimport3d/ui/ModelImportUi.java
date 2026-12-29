package dev.turboism.plugin.modelimport3d.ui;

import dev.turboism.plugin.modelimport3d.generator.NativeModelImport;
import dev.turboism.plugin.modelimport3d.generator.PreparedImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceVertexAuthoring;
import dev.turboism.plugin.modelimport3d.generator.SurfaceWarpLayerAuthoring;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.AtlasSummary;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.OptimizationSummary;
import dev.turboism.plugin.modelimport3d.model.ModelPreset;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import java.util.Optional;
import java.util.function.Function;

/** UI contracts for 3D model import prompts, previews, and notifications. */
public final class ModelImportUi {
    private ModelImportUi() {}

    /** Progress surface shown during asynchronous 3D model preparation before confirmation. */
    public interface PrepareProgress extends AutoCloseable {
        /**
         * Returns or handles show.
         *
         * @param cancelLabel the cancel label
         * @param onCancel the on cancel
         */
        void show(String cancelLabel, Runnable onCancel);

        /**
         * Returns or handles set message.
         *
         * @param message the message
         */
        void setMessage(String message);

        /** Returns or handles focus. */
        void focus();

        @Override
        void close();
    }

    /** UI contract for 3D model import prompts, previews, and notifications. */
    public interface Ui {
        /**
         * Returns or handles appearance.
         *
         * @return the appearance result
         */
        int appearance();

        /**
         * Returns or handles create prepare progress.
         *
         * @param title the title
         * @param initialMessage the initial message
         * @return the create prepare progress result
         */
        default PrepareProgress createPrepareProgress(String title, String initialMessage) {
            final var dialog = new TurboismProgressDialog(title, initialMessage);
            return new PrepareProgress() {
                @Override
                public void show(String cancelLabel, Runnable onCancel) {
                    dialog.show(cancelLabel, onCancel);
                }

                @Override
                public void setMessage(String message) {
                    dialog.setMessage(message);
                }

                @Override
                public void focus() {
                    dialog.focus();
                }

                @Override
                public void close() {
                    dialog.close();
                }
            };
        }

        /**
         * Returns or handles preset.
         *
         * @return the preset result
         */
        default Optional<ModelPreset> preset() {
            return Optional.empty();
        }

        /**
         * Returns or handles describe prepared.
         *
         * @param prepared the prepared
         * @param atlas the atlas
         * @return the describe prepared result
         */
        default String describePrepared(PreparedImport prepared, AtlasSummary atlas) {
            return "";
        }

        /**
         * Returns or handles composes preset preview.
         *
         * @return the composes preset preview result
         */
        default boolean composesPresetPreview() {
            return false;
        }

        /**
         * Returns or handles compose preset import.
         *
         * @param build the build
         * @param describe the describe
         * @return the compose preset import result
         */
        default Optional<PreparedImport> composePresetImport(
                Function<ModelPreset, PreparedImport> build, Function<PreparedImport, String> describe) {
            return Optional.empty();
        }

        /**
         * Returns or handles confirm.
         *
         * @param prepared the prepared
         * @return the confirm result
         */
        boolean confirm(SurfaceImport.Prepared prepared);

        /**
         * Returns or handles confirm.
         *
         * @param prepared the prepared
         * @param atlas the atlas
         * @return the confirm result
         */
        default boolean confirm(SurfaceImport.Prepared prepared, AtlasSummary atlas) {
            return confirm(prepared);
        }

        /**
         * Returns or handles confirm layers.
         *
         * @param prepared the prepared
         * @return the confirm layers result
         */
        boolean confirmLayers(SurfaceWarpLayerAuthoring.Prepared prepared);

        /**
         * Returns or handles confirm layers.
         *
         * @param prepared the prepared
         * @param atlas the atlas
         * @return the confirm layers result
         */
        default boolean confirmLayers(SurfaceWarpLayerAuthoring.Prepared prepared, AtlasSummary atlas) {
            return confirmLayers(prepared);
        }

        /**
         * Returns or handles confirm vertices.
         *
         * @param prepared the prepared
         * @return the confirm vertices result
         */
        default boolean confirmVertices(SurfaceVertexAuthoring.Prepared prepared) {
            return false;
        }

        /**
         * Returns or handles confirm vertices.
         *
         * @param prepared the prepared
         * @param atlas the atlas
         * @return the confirm vertices result
         */
        default boolean confirmVertices(SurfaceVertexAuthoring.Prepared prepared, AtlasSummary atlas) {
            return confirmVertices(prepared);
        }

        /**
         * Returns or handles confirm vertices.
         *
         * @param prepared the prepared
         * @param optimization the optimization
         * @return the confirm vertices result
         */
        default boolean confirmVertices(SurfaceVertexAuthoring.Prepared prepared, OptimizationSummary optimization) {
            return confirmVertices(prepared);
        }

        /**
         * Returns or handles confirm vertices.
         *
         * @param prepared the prepared
         * @param optimization the optimization
         * @param atlas the atlas
         * @return the confirm vertices result
         */
        default boolean confirmVertices(
                SurfaceVertexAuthoring.Prepared prepared, OptimizationSummary optimization, AtlasSummary atlas) {
            return confirmVertices(prepared, optimization);
        }

        /**
         * Returns or handles confirm character.
         *
         * @param prepared the prepared
         * @param atlas the atlas
         * @return the confirm character result
         */
        default boolean confirmCharacter(NativeModelImport.Prepared prepared, AtlasSummary atlas) {
            return false;
        }

        /**
         * Returns or handles confirm import.
         *
         * @param prepared the prepared
         * @param atlas the atlas
         * @return the confirm import result
         */
        default boolean confirmImport(PreparedImport prepared, AtlasSummary atlas) {
            return prepared.character() != null
                    ? confirmCharacter(prepared.character(), atlas)
                    : prepared.simple() != null
                            ? confirm(prepared.simple(), atlas)
                            : prepared.vertices() != null
                                    ? confirmVertices(prepared.vertices(), prepared.optimization(), atlas)
                                    : confirmLayers(prepared.layered(), atlas);
        }

        /**
         * Returns or handles message.
         *
         * @param text the text
         * @param error the error
         */
        void message(String text, boolean error);
    }
}
