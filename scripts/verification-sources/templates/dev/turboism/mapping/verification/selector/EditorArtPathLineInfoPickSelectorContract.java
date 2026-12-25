package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact independent selector contract for headless Cubism 5.0–5.3 ArtPath line-info picking
 * ({@code ArtMeshHandler} sampling with {@code LineInfoPickParam}).
 */
public final class EditorArtPathLineInfoPickSelectorContract {

    /** Adapter slice identifier owning the editor-model ArtPath line-info pick selectors. */
    public static final String ADAPTER_SLICE_ID = EditorArtPathSelectorContract.ADAPTER_SLICE_ID;

    /** Independent capability identifier for headless ArtPath line-info sampling. */
    public static final String CAPABILITY_ID = "cubism.editor-model.art-path.line-info-pick.read";

    /** Exact-version selectors required for headless ArtMesh line-width and line-center sampling. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.app-controller.instance",
            "cubism.editor-model.app-controller.complete-pack",
            "cubism.editor-model.complete-pack.current-view-context",
            "cubism.editor-model.view-context.last-action-pack",
            "cubism.editor-model.modeling-action-pack.class",
            "cubism.editor-model.art-mesh-source.handler",
            "cubism.editor-model.art-mesh-handler.class",
            "cubism.editor-model.art-mesh-handler.pick-line-width",
            "cubism.editor-model.art-mesh-handler.pick-line-center",
            "cubism.editor-model.line-info-pick-param.class",
            "cubism.editor-model.line-info-pick-param.create",
            "cubism.editor-model.line-info-pick-param.set-color-diff-threshold",
            "cubism.editor-model.line-info-pick-param.set-max-line-width",
            "cubism.editor-model.line-info-pick-param.set-line-step",
            "cubism.editor-model.line-info-pick-param.set-alpha-threshold",
            "cubism.editor-model.line-info-pick-param.set-search-range",
            "cubism.editor-model.line-info-pick-param.set-ignore-invisible-point",
            "cubism.editor-model.vector.create",
            "cubism.editor-model.vector.x",
            "cubism.editor-model.vector.y");

    private EditorArtPathLineInfoPickSelectorContract() {}
}
