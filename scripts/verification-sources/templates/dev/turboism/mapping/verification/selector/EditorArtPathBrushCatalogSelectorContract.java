package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact additive selector contract for Cubism 5.0+ ArtPath brush catalog discovery and custom
 * brush CRUD ({@code CModelSource.getArtPathBrushesSetting}, {@code CArtPathBrushSetting},
 * {@code CArtPathBrush}, {@code TextureUvData}, {@code FixWidthData}, and texture input bindings).
 */
public final class EditorArtPathBrushCatalogSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath brush catalog selectors. */
    public static final String ADAPTER_SLICE_ID = EditorArtPathSelectorContract.ADAPTER_SLICE_ID;

    /** Capability identifier required for ArtPath brush catalog discovery and CRUD. */
    public static final String CAPABILITY_ID = EditorArtPathSelectorContract.CAPABILITY_ID;

    /** Exact-version selectors required to enumerate verified Cubism 5.0+ brush presets. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.art-path-brushes-setting",
            "cubism.editor-model.art-path-brush-setting.class",
            "cubism.editor-model.art-path-brush-setting.brushes",
            "cubism.editor-model.art-path-brush.class",
            "cubism.editor-model.art-path-brush.guid",
            "cubism.editor-model.art-path-brush.name",
            "cubism.editor-model.art-path-brush.id",
            "cubism.editor-model.art-path-brush.drawing-curve-type",
            "cubism.editor-model.art-path-brush.width-coefficient",
            "cubism.editor-model.guid.value",
            "cubism.editor-model.id.value");

    /** Additive selectors for detailed brush configuration projection (UV, fix width, texture input). */
    public static final Set<String> DETAIL_READ_ALIASES;

    /** Exact-version selectors required for undoable custom ArtPath brush create, update, and remove. */
    public static final Set<String> WRITE_REQUIRED_ALIASES;

    static {
        final HashSet<String> detail = new HashSet<>(REQUIRED_ALIASES);
        detail.addAll(Set.of(
                "cubism.editor-model.art-path-brush.texture-uv-data",
                "cubism.editor-model.art-path-brush.fix-width-data",
                "cubism.editor-model.art-path-brush.current-texture-input",
                "cubism.editor-model.art-path-texture-uv-data.class",
                "cubism.editor-model.art-path-texture-uv-data.up",
                "cubism.editor-model.art-path-texture-uv-data.up-inter",
                "cubism.editor-model.art-path-texture-uv-data.center",
                "cubism.editor-model.art-path-texture-uv-data.down-inter",
                "cubism.editor-model.art-path-texture-uv-data.down",
                "cubism.editor-model.art-path-texture-uv-data.in-start",
                "cubism.editor-model.art-path-texture-uv-data.repeat-start",
                "cubism.editor-model.art-path-texture-uv-data.repeat-end",
                "cubism.editor-model.art-path-texture-uv-data.out-end",
                "cubism.editor-model.art-path-fix-width-data.class",
                "cubism.editor-model.art-path-fix-width-data.up-fixed-width",
                "cubism.editor-model.art-path-fix-width-data.down-fixed-width",
                "cubism.editor-model.art-path-brush-texture-input.class",
                "cubism.editor-model.texture-input-model-image.class",
                "cubism.editor-model.texture-input-model-image.model-image-guid",
                "cubism.editor-model.texture-input-texture-atlas-region.class",
                "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid",
                "cubism.editor-model.art-path-brush.sprite-data",
                "cubism.editor-model.art-path-sprite-data.class",
                "cubism.editor-model.art-path-sprite-data.density",
                "cubism.editor-model.art-path-sprite-data.atlas-size-info",
                "cubism.editor-model.art-path-sprite-data.atlas-uv-info",
                "cubism.editor-model.art-path-sprite-data.use-texture-magnification"));
        DETAIL_READ_ALIASES = Set.copyOf(detail);

        final HashSet<String> write = new HashSet<>(DETAIL_READ_ALIASES);
        write.addAll(Set.of(
                "cubism.editor-model.app-controller.instance",
                "cubism.editor-model.app-controller.current-document",
                "cubism.editor-model.app-controller.complete-pack",
                "cubism.editor-model.modeling-document.edit-mode",
                "cubism.editor-model.modeling-document.mark-dirty",
                "cubism.editor-model.edit-mode.begin",
                "cubism.editor-model.edit-mode.end",
                "cubism.editor-model.undo.add",
                "cubism.editor-model.undo.add-listener",
                "cubism.editor-model.undo-listener.class",
                "cubism.editor-model.simple-undo.create",
                "cubism.editor-model.model-source.all-art-paths",
                "cubism.editor-model.model-source.texture-manager",
                "cubism.editor-model.model-source.update-instances",
                "cubism.editor-model.model-source.verify",
                "cubism.editor-model.art-path-source.brush-guid",
                "cubism.editor-model.art-path-brush-setting.add-brush",
                "cubism.editor-model.art-path-brush-setting.remove-brush",
                "cubism.editor-model.art-path-brush.create",
                "cubism.editor-model.art-path-brush.set-name",
                "cubism.editor-model.art-path-brush.set-id",
                "cubism.editor-model.art-path-brush.set-drawing-curve-type",
                "cubism.editor-model.art-path-brush.set-width-coefficient",
                "cubism.editor-model.art-path-brush.set-current-texture-input",
                "cubism.editor-model.art-path-brush.add-texture-input",
                "cubism.editor-model.art-path-brush.remove-texture-input",
                "cubism.editor-model.art-path-brush-id.create",
                "cubism.editor-model.art-path-drawing-curve-type.values",
                "cubism.editor-model.art-path-texture-uv-data.set-up",
                "cubism.editor-model.art-path-texture-uv-data.set-up-inter",
                "cubism.editor-model.art-path-texture-uv-data.set-center",
                "cubism.editor-model.art-path-texture-uv-data.set-down-inter",
                "cubism.editor-model.art-path-texture-uv-data.set-down",
                "cubism.editor-model.art-path-texture-uv-data.set-in-start",
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-start",
                "cubism.editor-model.art-path-texture-uv-data.set-repeat-end",
                "cubism.editor-model.art-path-texture-uv-data.set-out-end",
                "cubism.editor-model.art-path-fix-width-data.set-up-fixed-width",
                "cubism.editor-model.art-path-fix-width-data.set-down-fixed-width",
                "cubism.editor-model.art-path-brush.set-sprite-data",
                "cubism.editor-model.art-path-sprite-data.create",
                "cubism.editor-model.art-path-sprite-data.set-density",
                "cubism.editor-model.art-path-sprite-data.set-atlas-size-info",
                "cubism.editor-model.art-path-sprite-data.set-atlas-uv-info",
                "cubism.editor-model.art-path-sprite-data.set-use-texture-magnification",
                "cubism.editor-model.texture-manager.all-model-images",
                "cubism.editor-model.texture-manager.texture-atlases",
                "cubism.editor-model.model-image.guid",
                "cubism.editor-model.texture-atlas.guid",
                "cubism.editor-model.texture-input-model-image.create",
                "cubism.editor-model.texture-input-texture-atlas-region.create",
                "cubism.editor-model.complete-pack.update-part-palette",
                "cubism.editor-model.complete-pack.update-deformer-palette",
                "cubism.editor-model.complete-pack.repaint-canvas"));
        WRITE_REQUIRED_ALIASES = Set.copyOf(write);
    }

    private EditorArtPathBrushCatalogSelectorContract() {}
}
