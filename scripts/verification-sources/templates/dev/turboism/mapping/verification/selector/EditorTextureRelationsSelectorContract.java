package dev.turboism.mapping.verification.selector;

import dev.turboism.internal.ReviewedVersions;
import java.util.HashSet;
import java.util.Set;

/**
 * Exact read-only selector contract for reviewed Cubism texture relation graphs.
 *
 * <p>This is separate from the legacy texture-library contract because the
 * relation graph consumes additional selectors. Every listed generation must
 * carry the complete relation contract; static admission does not establish
 * real-host readiness. The capability remains the existing model texture read
 * capability; no write selector is admitted here.</p>
 *
 * <p>The relation projection uses the typed {@code CLayeredImage.getPsdDoc()} result for the
 * positive PSD signal. {@code getPsdFile()} is deliberately not a type discriminator: the
 * ordinary image constructor also populates that field. A missing PSD document therefore stays
 * {@code UNKNOWN}; source-file contents are never read.</p>
 */
public final class EditorTextureRelationsSelectorContract {
    /** Adapter slice identifier for this verification contract. */
    public static final String ADAPTER_SLICE_ID = EditorTextureSelectorContract.ADAPTER_SLICE_ID;
    /** Capability identifier governed by this verification contract. */
    public static final String CAPABILITY_ID = EditorTextureSelectorContract.READ_CAPABILITY_ID;
    /** Reviewed generations carrying the complete relation selector contract. */
    public static final Set<String> SUPPORTED_CUBISM_VERSIONS = ReviewedVersions.since("5.0.00");

    /** Exact aliases consumed by {@code EditorTextureRelationsAccess}. */
    public static final Set<String> REQUIRED_ALIASES = relationAliases();

    private static Set<String> relationAliases() {
        final HashSet<String> aliases = new HashSet<>(EditorTextureSelectorContract.READ_REQUIRED_ALIASES);
        aliases.addAll(Set.of(
                "cubism.editor-model.texture-manager.art-mesh-usable-model-image-groups",
                "cubism.editor-model.layered-image-wrapper.import-time",
                "cubism.editor-model.layered-image-wrapper.modified-time",
                "cubism.editor-model.layered-image-wrapper.replaced",
                "cubism.editor-model.layered-image.psd-doc",
                "cubism.editor-model.layered-image.children",
                "cubism.editor-model.layer-entry.class",
                "cubism.editor-model.layer-entry.guid",
                "cubism.editor-model.layer-entry.name",
                "cubism.editor-model.layer-group.class",
                "cubism.editor-model.layer-group.children",
                "cubism.editor-model.model-image.linked-raw-image-guids",
                "cubism.editor-model.model-image.input-filter-env",
                "cubism.editor-model.model-image-filter-env.class",
                "cubism.editor-model.model-image-filter-env.has-layer-input-data",
                "cubism.editor-model.model-image-filter-env.layer-input-data",
                "cubism.editor-model.model-image-filter-env.has-current-image-guid",
                "cubism.editor-model.model-image-filter-env.current-image-guid",
                "cubism.editor-model.layer-selector-map.class",
                "cubism.editor-model.layer-selector-map.image-to-layer-input",
                "cubism.editor-model.layer-input-data.class",
                "cubism.editor-model.layer-input-data.layer",
                "cubism.editor-model.layer-input-data.affine",
                "cubism.editor-model.layer-input-data.clipping-on-texture-px",
                "cubism.editor-model.model-image-group.linked-raw-image-guids",
                "cubism.editor-model.texture-input-extension.class",
                "cubism.editor-model.texture-input-extension.texture-inputs",
                "cubism.editor-model.texture-input-extension.current-texture-input-data",
                "cubism.editor-model.texture-input-model-image.class",
                "cubism.editor-model.texture-input-model-image.model-image-guid",
                "cubism.editor-model.texture-input-texture-atlas-region.class",
                "cubism.editor-model.texture-input-texture-atlas-region.texture-atlas-guid",
                "cubism.editor-model.model-source.all-art-meshes",
                "cubism.editor-model.art-mesh-source.texture-input-extension",
                "cubism.editor-model.model.all-art-meshes",
                "cubism.editor-model.art-mesh-source.class",
                "cubism.editor-model.art-mesh.class",
                "cubism.editor-model.art-mesh.source",
                "cubism.editor-model.id.value",
                "cubism.editor-model.parameter-controllable-source.id"));
        return Set.copyOf(aliases);
    }

    private EditorTextureRelationsSelectorContract() {}
}
