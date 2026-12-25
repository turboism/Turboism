package dev.turboism.mapping.verification.selector;

import java.util.HashSet;
import java.util.Set;

/**
 * Exact independent selector contract for Cubism 5.0–5.3 ArtPath default brush settings
 * ({@code CArtPathDefaultBrushSetting} accessed via the externalized host singleton).
 */
public final class EditorArtPathDefaultBrushSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath default brush selectors. */
    public static final String ADAPTER_SLICE_ID = EditorArtPathSelectorContract.ADAPTER_SLICE_ID;

    /** Independent capability identifier for reading and writing ArtPath default brush settings. */
    public static final String CAPABILITY_ID = "cubism.editor-model.art-path.default-brush.write";

    /** Exact-version selectors required to read the active default brush settings. */
    public static final Set<String> READ_REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.art-path-default-brush-holder.class",
            "cubism.editor-model.art-path-default-brush-holder.instance",
            "cubism.editor-model.art-path-default-brush-holder.setting",
            "cubism.editor-model.art-path-default-brush-setting.class",
            "cubism.editor-model.art-path-default-brush-setting.width",
            "cubism.editor-model.art-path-default-brush-setting.opacity",
            "cubism.editor-model.art-path-default-brush-setting.color",
            "cubism.editor-model.art-path-default-brush-setting.brush-guid",
            "cubism.editor-model.color.red",
            "cubism.editor-model.color.green",
            "cubism.editor-model.color.blue",
            "cubism.editor-model.color.alpha",
            "cubism.editor-model.guid.value");

    /** Exact-version selectors required to update the active default brush settings inside native Undo. */
    public static final Set<String> WRITE_REQUIRED_ALIASES;

    static {
        final HashSet<String> write = new HashSet<>(READ_REQUIRED_ALIASES);
        write.addAll(Set.of(
                "cubism.editor-model.art-path-default-brush-setting.set-width",
                "cubism.editor-model.art-path-default-brush-setting.set-opacity",
                "cubism.editor-model.art-path-default-brush-setting.set-color",
                "cubism.editor-model.art-path-default-brush-setting.set-brush-guid",
                "cubism.editor-model.color.create",
                "cubism.editor-model.art-path-brush-guid.create",
                "cubism.editor-model.app-controller.instance",
                "cubism.editor-model.app-controller.current-document",
                "cubism.editor-model.app-controller.complete-pack",
                "cubism.editor-model.modeling-document.edit-mode",
                "cubism.editor-model.modeling-document.mark-dirty",
                "cubism.editor-model.edit-mode.begin",
                "cubism.editor-model.edit-mode.end",
                "cubism.editor-model.lambda-undo.create",
                "cubism.editor-model.undo.add",
                "cubism.editor-model.undo.add-listener",
                "cubism.editor-model.undo-listener.class",
                "cubism.editor-model.complete-pack.update-inspector",
                "cubism.editor-model.complete-pack.repaint-canvas"));
        WRITE_REQUIRED_ALIASES = Set.copyOf(write);
    }

    private EditorArtPathDefaultBrushSelectorContract() {}
}
