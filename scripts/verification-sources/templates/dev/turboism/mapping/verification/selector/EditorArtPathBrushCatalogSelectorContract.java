package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for read-only Cubism 5.1+ ArtPath brush catalog discovery
 * ({@code CModelSource.getArtPathBrushesSetting}, {@code CArtPathBrushSetting}, and
 * {@code CArtPathBrush}).
 */
public final class EditorArtPathBrushCatalogSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath brush catalog selectors. */
    public static final String ADAPTER_SLICE_ID = EditorArtPathSelectorContract.ADAPTER_SLICE_ID;

    /** Capability identifier required for ArtPath brush catalog discovery. */
    public static final String CAPABILITY_ID = EditorArtPathSelectorContract.CAPABILITY_ID;

    /** Exact-version selectors required to enumerate verified Cubism 5.1+ brush presets. */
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
        "cubism.editor-model.id.value"
    );

    private EditorArtPathBrushCatalogSelectorContract() {
    }
}
