package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Exact additive selector contract for reading Editor-native control label backgrounds
 * (parameter folders, Part labels/folders, Deformer labels/control rows).
 */
public final class EditorNativeControlAppearanceReadSelectorContract {

    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = "cubism.editor-model.native-control-appearance.read";
    /** Selector aliases required by this verification contract. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-model.model-source.root-parameter-group",
            "cubism.editor-model.parameter-group.class",
            "cubism.editor-model.parameter-group.id",
            "cubism.editor-model.parameter-group.children",
            "cubism.editor-model.model-source.parts",
            "cubism.editor-model.part-source.class",
            "cubism.editor-model.part-source.id",
            "cubism.editor-model.part-id.value",
            "cubism.editor-model.model-source.all-deformers",
            "cubism.editor-model.model-source.all-art-meshes",
            "cubism.editor-model.art-mesh-source.class",
            "cubism.editor-model.parameter-controllable-source.id",
            "cubism.editor-model.id.value",
            "cubism.editor-model.parameter-group.label-color",
            "cubism.editor-model.parameter-controllable-source.label-color",
            "cubism.editor-model.deformer-source.class",
            "cubism.editor-model.label-color.class",
            "cubism.editor-model.label-color.label-type",
            "cubism.editor-model.label-color.customized-color",
            "cubism.editor-model.label-color.color",
            "cubism.editor-model.label-color-type.class",
            "cubism.editor-model.label-color-type.undefined",
            "cubism.editor-model.label-color-type.custom",
            "cubism.editor-model.label-color-type.red",
            "cubism.editor-model.label-color-type.orange",
            "cubism.editor-model.label-color-type.yellow",
            "cubism.editor-model.label-color-type.green",
            "cubism.editor-model.label-color-type.blue",
            "cubism.editor-model.label-color-type.purple",
            "cubism.editor-model.label-color-type.gray",
            "cubism.editor-model.color.class",
            "cubism.editor-model.color.red",
            "cubism.editor-model.color.green",
            "cubism.editor-model.color.blue",
            "cubism.editor-model.color.alpha");

    private EditorNativeControlAppearanceReadSelectorContract() {}
}
