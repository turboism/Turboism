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
        void show(String cancelLabel, Runnable onCancel);

        void setMessage(String message);

        void focus();

        @Override
        void close();
    }

    /** UI contract for 3D model import prompts, previews, and notifications. */
    public interface Ui {
        int appearance();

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

        default Optional<ModelPreset> preset() {
            return Optional.empty();
        }

        default String describePrepared(PreparedImport prepared, AtlasSummary atlas) {
            return "";
        }

        default boolean composesPresetPreview() {
            return false;
        }

        default Optional<PreparedImport> composePresetImport(
                Function<ModelPreset, PreparedImport> build, Function<PreparedImport, String> describe) {
            return Optional.empty();
        }

        boolean confirm(SurfaceImport.Prepared prepared);

        default boolean confirm(SurfaceImport.Prepared prepared, AtlasSummary atlas) {
            return confirm(prepared);
        }

        boolean confirmLayers(SurfaceWarpLayerAuthoring.Prepared prepared);

        default boolean confirmLayers(SurfaceWarpLayerAuthoring.Prepared prepared, AtlasSummary atlas) {
            return confirmLayers(prepared);
        }

        default boolean confirmVertices(SurfaceVertexAuthoring.Prepared prepared) {
            return false;
        }

        default boolean confirmVertices(SurfaceVertexAuthoring.Prepared prepared, AtlasSummary atlas) {
            return confirmVertices(prepared);
        }

        default boolean confirmVertices(SurfaceVertexAuthoring.Prepared prepared, OptimizationSummary optimization) {
            return confirmVertices(prepared);
        }

        default boolean confirmVertices(
                SurfaceVertexAuthoring.Prepared prepared, OptimizationSummary optimization, AtlasSummary atlas) {
            return confirmVertices(prepared, optimization);
        }

        default boolean confirmCharacter(NativeModelImport.Prepared prepared, AtlasSummary atlas) {
            return false;
        }

        default boolean confirmImport(PreparedImport prepared, AtlasSummary atlas) {
            return prepared.character() != null
                    ? confirmCharacter(prepared.character(), atlas)
                    : prepared.simple() != null
                            ? confirm(prepared.simple(), atlas)
                            : prepared.vertices() != null
                                    ? confirmVertices(prepared.vertices(), prepared.optimization(), atlas)
                                    : confirmLayers(prepared.layered(), atlas);
        }

        void message(String text, boolean error);
    }
}
