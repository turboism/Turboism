package dev.turboism.mapping.verification.selector;

import java.util.Set;

/**
 * Verified selector contract for ArtMesh extensions ({@code CSubdivisionExtension},
 * {@code CEditableMeshExtension#setLocked}, {@code CMeshGeneratorExtension#getMeshGenerateSetting},
 * {@code MeshGenerateSetting}, and {@code MeshGeneratePreset}) across Cubism 5.0.00 through 5.3.05.
 */
public final class EditorArtMeshExtensionsSelectorContract {

    /** Cubism Editor version for the primary reference verification record. */
    public static final String CUBISM_VERSION = "${record:cubism-5.3.02-editor-model.json:cubismVersion}";

    /** Adapter slice identifier owning the ArtMesh extensions verification record. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.2.03-editor-model.json:adapterSliceId}";

    /** Selector aliases required for {@code CSubdivisionExtension} read/write. */
    public static final Set<String> SUBDIVISION_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.parameter-controllable-source.add-extension",
            "cubism.editor-model.subdivision-extension.class",
            "cubism.editor-model.subdivision-extension.create",
            "cubism.editor-model.subdivision-extension.enabled",
            "cubism.editor-model.subdivision-extension.set-enabled",
            "cubism.editor-model.subdivision-extension.subdivide-div",
            "cubism.editor-model.subdivision-extension.set-subdivide-div",
            "cubism.editor-model.subdivision-extension.use-edge-refine",
            "cubism.editor-model.subdivision-extension.set-use-edge-refine");

    /** Selector aliases required for {@code CEditableMeshExtension} lock and snapshot access. */
    public static final Set<String> EDITABLE_MESH_LOCK_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.editable-mesh-extension.class",
            "cubism.editor-model.editable-mesh-extension.locked",
            "cubism.editor-model.editable-mesh-extension.set-locked",
            "cubism.editor-model.editable-mesh-extension.mesh");

    /** Selector aliases required for persisted {@code MeshGenerateSetting} read/write. */
    public static final Set<String> MESH_GENERATOR_SETTING_ALIASES = Set.of(
            "cubism.editor-model.parameter-controllable-source.extensions",
            "cubism.editor-model.mesh-generator-extension.class",
            "cubism.editor-model.mesh-generator-extension.setting",
            "cubism.editor-model.mesh-generate-setting.class",
            "cubism.editor-model.mesh-generate-setting.outer-density",
            "cubism.editor-model.mesh-generate-setting.set-outer-density",
            "cubism.editor-model.mesh-generate-setting.inner-density",
            "cubism.editor-model.mesh-generate-setting.set-inner-density",
            "cubism.editor-model.mesh-generate-setting.margin",
            "cubism.editor-model.mesh-generate-setting.set-margin",
            "cubism.editor-model.mesh-generate-setting.inner-margin",
            "cubism.editor-model.mesh-generate-setting.set-inner-margin",
            "cubism.editor-model.mesh-generate-setting.min-margin",
            "cubism.editor-model.mesh-generate-setting.set-min-margin",
            "cubism.editor-model.mesh-generate-setting.density-scale",
            "cubism.editor-model.mesh-generate-setting.set-density-scale",
            "cubism.editor-model.mesh-generate-setting.min-bounds-pt",
            "cubism.editor-model.mesh-generate-setting.set-min-bounds-pt",
            "cubism.editor-model.mesh-generate-setting.threshold-alpha",
            "cubism.editor-model.mesh-generate-setting.set-threshold-alpha");

    /** Selector aliases required for {@code MeshGeneratePreset} enumeration. */
    public static final Set<String> MESH_GENERATE_PRESET_ALIASES = Set.of(
            "cubism.editor-model.mesh-generate-preset.class",
            "cubism.editor-model.mesh-generate-preset.version",
            "cubism.editor-model.mesh-generate-preset.list",
            "cubism.editor-model.mesh-generate-preset.big-object",
            "cubism.editor-model.mesh-generate-preset.middle-object",
            "cubism.editor-model.mesh-generate-preset.small-object",
            "cubism.editor-model.mesh-generate-preset-setting.class",
            "cubism.editor-model.mesh-generate-preset-setting.setting",
            "cubism.editor-model.mesh-generate-preset-setting.name",
            "cubism.editor-model.mesh-generate-preset-store.instance",
            "cubism.editor-model.mesh-generate-preset-store.file",
            "cubism.editor-model.serialize.instance",
            "cubism.editor-model.serialize.read-xml-file");

    /** Complete set of ArtMesh extension selector aliases verified across Cubism 5.0.00 through 5.3.05. */
    public static final Set<String> REQUIRED_ALIASES = unionAll(
            SUBDIVISION_ALIASES,
            EDITABLE_MESH_LOCK_ALIASES,
            MESH_GENERATOR_SETTING_ALIASES,
            MESH_GENERATE_PRESET_ALIASES);

    private EditorArtMeshExtensionsSelectorContract() {}

    @SafeVarargs
    private static Set<String> unionAll(Set<String>... sets) {
        java.util.LinkedHashSet<String> merged = new java.util.LinkedHashSet<>();
        for (Set<String> set : sets) {
            merged.addAll(set);
        }
        return Set.copyOf(merged);
    }
}
