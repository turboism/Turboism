package dev.turboism.plugin.modelimport3d.ui;

import dev.turboism.plugin.modelimport3d.generator.NativeModelImport;
import dev.turboism.plugin.modelimport3d.generator.PreparedImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceImport;
import dev.turboism.plugin.modelimport3d.generator.SurfaceVertexAuthoring;
import dev.turboism.plugin.modelimport3d.generator.SurfaceWarpLayerAuthoring;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.AtlasSummary;
import dev.turboism.plugin.modelimport3d.model.ModelImportContracts.OptimizationSummary;
import dev.turboism.plugin.modelimport3d.model.ModelPreset;
import dev.turboism.plugin.modelimport3d.ui.ModelImportUi.Ui;
import dev.turboism.plugin.modelimport3d.viewer.ModelPreviewPanel;
import dev.turboism.plugin.modelimport3d.viewer.ViewerScene;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JTextPane;
import javax.swing.UIManager;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;

/** Swing implementation of {@link Ui} dialogs and preview confirmation windows. */
public final class ModelImportSwingUi implements Ui {

    private static final int DIALOG_DESCRIPTION_EM_WIDTH = 32;
    private static final int DIALOG_CONTENT_GAP = 12;
    private static final int DEFORMER_COUNT_XYZ = 3;
    private static final int DEFORMER_COUNT_XY = 2;

    private final Supplier<PluginLocalization> i18nSupplier;
    private final Consumer<Throwable> log;
    private ViewerScene previewScene;

    /**
     * Creates a new Swing UI adapter for 3D model import dialogs.
     *
     * @param i18nSupplier localization provider
     * @param log preview failure logger
     */
    public ModelImportSwingUi(final Supplier<PluginLocalization> i18nSupplier, final Consumer<Throwable> log) {
        this.i18nSupplier = Objects.requireNonNull(i18nSupplier);
        this.log = Objects.requireNonNull(log);
    }

    @Override
    public boolean confirmImport(final PreparedImport prepared, final AtlasSummary atlas) {
        previewScene = prepared.previewScene();
        try {
            return Ui.super.confirmImport(prepared, atlas);
        } finally {
            previewScene = null;
        }
    }

    private boolean confirmDialog(final String message) {
        if (previewScene == null) {
            return JOptionPane.showConfirmDialog(
                            TurboismWindowFactory.editorOwner(),
                            message,
                            text("dialog.confirm.title", "Confirm Import"),
                            JOptionPane.OK_CANCEL_OPTION)
                    == JOptionPane.OK_OPTION;
        }
        try (var preview = new ModelPreviewPanel(previewScene, key -> text(key, key), log)) {
            var content = new JPanel(new BorderLayout(0, DIALOG_CONTENT_GAP));
            var description = new JTextPane();
            description.setEditable(false);
            description.setFocusable(false);
            description.setOpaque(false);
            description.setBorder(null);
            description.setFont(UIManager.getFont("Label.font"));
            description.setText(message);
            var alignment = new SimpleAttributeSet();
            StyleConstants.setAlignment(alignment, StyleConstants.ALIGN_CENTER);
            description.getStyledDocument().setParagraphAttributes(0, message.length(), alignment, false);
            int width = description.getFontMetrics(description.getFont()).charWidth('m') * DIALOG_DESCRIPTION_EM_WIDTH;
            description.setSize(width, Short.MAX_VALUE);
            description.setPreferredSize(new Dimension(width, description.getPreferredSize().height));
            content.add(preview, BorderLayout.CENTER);
            content.add(description, BorderLayout.SOUTH);
            return JOptionPane.showConfirmDialog(
                            TurboismWindowFactory.editorOwner(),
                            content,
                            text("dialog.confirm.title", "Confirm Import"),
                            JOptionPane.OK_CANCEL_OPTION,
                            JOptionPane.PLAIN_MESSAGE)
                    == JOptionPane.OK_OPTION;
        }
    }

    private String text(final String key, final String fallback) {
        var loc = i18nSupplier.get();
        if (loc == null) return fallback;
        try {
            String val = loc.text(key);
            return key.equals(val) ? fallback : val;
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private String format(final String key, final String fallback, final Object... args) {
        var loc = i18nSupplier.get();
        if (loc == null) return MessageFormat.format(fallback, args);
        try {
            String pattern = loc.text(key);
            if (key.equals(pattern)) return MessageFormat.format(fallback, args);
            return loc.format(key, args);
        } catch (Exception ignored) {
            return MessageFormat.format(fallback, args);
        }
    }

    @Override
    public String describePrepared(final PreparedImport prepared, final AtlasSummary atlas) {
        return prepared.character() == null
                ? text("dialog.preset.prepared", "Ready to import.")
                : describeCharacter(prepared.character(), atlas);
    }

    @Override
    public boolean confirmCharacter(final NativeModelImport.Prepared p, final AtlasSummary atlas) {
        return confirmDialog(describeCharacter(p, atlas));
    }

    private String atlasInfo(final AtlasSummary atlas) {
        return format(
                "dialog.confirm.atlas-info",
                "Texture atlas: Will create {0} atlas page(s) ({1}×{2}).",
                atlas.pageCount(),
                atlas.width(),
                atlas.height());
    }

    private String describeCharacter(final NativeModelImport.Prepared p, final AtlasSummary atlas) {
        var geometry = p.geometry();
        String atlasInfo = atlasInfo(atlas);
        long partCount = p.materials().scene().meshes().stream()
                .filter(m -> m.visible())
                .map(m -> m.bodyPart().isBlank() ? m.appearanceGroup() : m.bodyPart())
                .distinct()
                .count();
        String sourceControls = format(
                "dialog.confirm.character-controls",
                "Source shapes and visibility: {0} Blend Shape parameters; {1} source parts.",
                p.controls().controls().size(),
                partCount);
        return format(
                "dialog.confirm.character",
                "Will create {0} native meshes, preserving {1} triangles.\nX / Y have {2} binding points each; Z supports full-circle rotation.\nOcclusion uses grouped sorting; complex intersections can show deviations.\n{3}\nThe import can be undone in one step. Continue?",
                geometry.partitions().size(),
                geometry.totalTriangles(),
                geometry.keys().size(),
                atlasInfo + "\n" + sourceControls);
    }

    @Override
    public boolean composesPresetPreview() {
        return true;
    }

    @Override
    public Optional<PreparedImport> composePresetImport(
            final Function<ModelPreset, PreparedImport> build, final Function<PreparedImport, String> describe) {
        final ModelPreset[] presets = ModelPreset.values();
        try (var dialog = new PresetImportDialog(
                TurboismWindowFactory.editorOwner(),
                List.of(presets),
                presets[0],
                build::apply,
                describe::apply,
                key -> text(key, key),
                log)) {
            return dialog.show();
        }
    }

    @Override
    public Optional<ModelPreset> preset() {
        var presets = ModelPreset.values();
        String[] labels = Arrays.stream(presets)
                .map(preset -> text(preset.labelKey(), preset.fallbackLabel()))
                .toArray(String[]::new);
        Object selected = JOptionPane.showInputDialog(
                TurboismWindowFactory.editorOwner(),
                text(
                        "dialog.preset.message",
                        "Choose a shape. Replace the model image after importing to change its texture; keep the image dimensions and UV layout."),
                text("action.preset.label", "Import preset…"),
                JOptionPane.QUESTION_MESSAGE,
                null,
                labels,
                labels[0]);
        if (selected == null) return Optional.empty();
        for (int i = 0; i < labels.length; i++) {
            if (labels[i].equals(selected)) return Optional.of(presets[i]);
        }
        return Optional.empty();
    }

    @Override
    public int appearance() {
        Object[] choices = {
            text("dialog.appearance.option.source-material", "Keep Original Materials"),
            text("dialog.appearance.option.face-colors", "Distinct Face Colors"),
            text("dialog.appearance.option.cancel", "Cancel")
        };
        return JOptionPane.showOptionDialog(
                TurboismWindowFactory.editorOwner(),
                text(
                        "dialog.appearance.message",
                        "Select source materials to import large GLB characters in their default skin and morph pose.\nNative meshes use base color, emissive and alpha textures; normal maps and source lighting are not reproduced.\nStatic glTF, OBJ and ZIP packages retain their existing size and material limits.\nBoth color modes support full-circle X / Y / Z rotation (±180° each).\nLarge models can take several minutes and can still fail; keep the document open until the import finishes.\nColor mode:"),
                text("dialog.appearance.title", "Import 3D Model"),
                JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                choices,
                choices[0]);
    }

    @Override
    public boolean confirm(final SurfaceImport.Prepared p) {
        return confirm(p, null);
    }

    @Override
    public boolean confirm(final SurfaceImport.Prepared p, final AtlasSummary atlas) {
        int faces = p.geometry.patches().size(), keys = p.geometry.keys().size();
        String atlasInfo = atlas != null ? atlasInfo(atlas) : "";
        return confirmDialog(format(
                "dialog.confirm.simple",
                "Will create {0} meshes with {1} total keys.\nHorizontal / vertical binding points: {2} / {3}.\n{4}\nCan be undone in a single undo step. Continue?",
                faces,
                faces * keys,
                p.geometry.grid().yawKeys().size(),
                p.geometry.grid().pitchKeys().size(),
                atlasInfo));
    }

    @Override
    public boolean confirmLayers(final SurfaceWarpLayerAuthoring.Prepared layered) {
        return confirmLayers(layered, null);
    }

    @Override
    public boolean confirmLayers(final SurfaceWarpLayerAuthoring.Prepared layered, final AtlasSummary atlas) {
        var p = layered.surface();
        int meshes = p.geometry.meshes().size();
        String rollNote = p.request.roll().isPresent()
                ? text("dialog.confirm.layers.roll-note", " Z rotation: 5 points, ±180° on all three axes.")
                : "";
        String atlasInfo = atlas != null ? atlasInfo(atlas) : "";
        return confirmDialog(format(
                "dialog.confirm.layers",
                "Will create {0} curved meshes and {1} deformers, preserving source model geometry and textures.\nHorizontal / vertical binding points: {2} / {3}.{4}\nOcclusion layer sampling points: {5} / {6}.\n{7}\nComplex overlapping might still show deviations during rotation. Can be undone in a single undo step. Continue?",
                meshes,
                (p.request.roll().isPresent() ? DEFORMER_COUNT_XYZ : DEFORMER_COUNT_XY),
                p.yawKeys.size(),
                p.pitchKeys.size(),
                rollNote,
                layered.layerYawKeys().size(),
                layered.layerPitchKeys().size(),
                atlasInfo));
    }

    @Override
    public boolean confirmVertices(final SurfaceVertexAuthoring.Prepared p) {
        return confirmVertices(p, (OptimizationSummary) null, null);
    }

    @Override
    public boolean confirmVertices(final SurfaceVertexAuthoring.Prepared p, final AtlasSummary atlas) {
        return confirmVertices(p, (OptimizationSummary) null, atlas);
    }

    @Override
    public boolean confirmVertices(final SurfaceVertexAuthoring.Prepared p, final OptimizationSummary optimization) {
        return confirmVertices(p, optimization, null);
    }

    @Override
    public boolean confirmVertices(
            final SurfaceVertexAuthoring.Prepared p, final OptimizationSummary optimization, final AtlasSummary atlas) {
        String atlasInfo = atlas != null ? atlasInfo(atlas) : "";
        if (optimization == null) {
            int meshes = p.geometry().meshes().size();
            long triangles = p.geometry().meshes().stream()
                    .mapToLong(m -> m.triangles().size())
                    .sum();
            return confirmDialog(format(
                    "dialog.confirm.vertices",
                    "Will create {0} curved meshes, preserving original {1} triangles, UVs, and textures.\n{2}\n9 binding points each for X / Y using elliptical interpolation; Z rotation: 5 points, ±180° on all three axes.\nOcclusion uses grouped approximation; complex overlapping might still show minor deviations.\nCan be undone in a single undo step. Select the \"Overall Positioning\" deformer to move or scale. Continue?",
                    meshes,
                    triangles,
                    atlasInfo));
        }
        String bound = String.format(Locale.ROOT, "%.2f", optimization.combinedErrorBoundPixels());
        return confirmDialog(format(
                "dialog.confirm.vertices-optimized",
                "Will create {0} curved meshes.\nSource model: {1} faces -> imported {2} faces, preserving material boundaries and UV seams.\n{4}\nCombined error bound for surface geometry and parameter interpolation: {3} pixels (excluding occlusion grouping approximation).\n9-point elliptical interpolation for X / Y; 5 points for Z; ±180° on all three axes.\nSelect the \"Overall Positioning\" deformer to move or scale. Can be undone in a single undo step. Continue?",
                p.geometry().meshes().size(),
                optimization.sourceTriangles(),
                optimization.outputTriangles(),
                bound,
                atlasInfo));
    }

    @Override
    public void message(final String text, final boolean error) {
        JOptionPane.showMessageDialog(
                TurboismWindowFactory.editorOwner(),
                text,
                error
                        ? text("dialog.message.error.title", "Cannot Import 3D Model")
                        : text("dialog.message.info.title", "3D Model"),
                error ? JOptionPane.ERROR_MESSAGE : JOptionPane.INFORMATION_MESSAGE);
    }
}
